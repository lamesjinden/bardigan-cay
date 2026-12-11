(ns wiki.bc.view.view-process
  "Coordinates source editors, view changes and page loads. The loop owns
   draft versions, the pending decision, the page request and deferred effects."
  (:require [cljs.core.async :as a]
            [wiki.bc.events.confirmation :as e-confirm]
            [wiki.bc.events.navigation :as e-nav]))

(defn- resolve! [request outcome]
  (a/put! (:out-chan request) outcome))

(defn- withdraw [state]
  (when-let [{:keys [action dialog$] :as question} (:question state)]
    (when dialog$ (a/close! dialog$))
    ;; A ready page stays eligible while a later view asks for permission.
    (when-not (= :install action)
      (resolve! question :canceled)))
  (dissoc state :question))

(defn- supersede [state]
  (e-nav/notify-cancel-load)
  (when-let [page (:page state)]
    (resolve! page :canceled))
  (a/close! (:effects$ state))
  (-> state (dissoc :page :effect!) (assoc :effects$ (a/chan))))

(defn- receive [state {:keys [action id available?] :as event}]
  (case action
    :effects (do (resolve! event (:effects$ state)) state)
    :changed (assoc-in state [:drafts id] (js-obj))
    :clean (update state :drafts dissoc id)
    :supersede (-> state withdraw supersede)
    :load (assoc (-> state withdraw supersede) :question event)
    :discard (assoc (withdraw state) :question event)
    :view (if (available?)
            (assoc (withdraw state) :question event)
            (do (resolve! event :canceled) state))))

(defn- commit! [request outcome apply!]
  (try
    (apply!)
    (resolve! request outcome)
    (catch :default e
      (js/console.error "Unable to apply view action" (name (:action request)) e)
      (resolve! request :failed))))

(defn- install [state]
  (let [{:keys [install! response] :as page} (:page state)]
    (commit! page :loaded #(install! response)))
  (dissoc state :page))

(defn- approve [state {:keys [action activate! available? page-name rev] :as request}]
  (case action
    :load (assoc state :page (assoc request
                               :approved (:drafts state)
                               :response$ (e-nav/<notify-navigating page-name rev)))
    :install (install state)
    :discard (do (commit! request :ok activate!) state)
    :view (if (available?)
            (let [state (supersede state)]
              (commit! request :ok activate!)
              state)
            (do (resolve! request :canceled) state))))

(defn- decide [state {:keys [scope answer dialog$] :as question}]
  (let [drafts (:drafts state)
        dirty? (if (= scope :all) (seq drafts) (contains? drafts scope))]
    (cond
      (or answer (not dirty?))
      (let [state (dissoc state :question)]
        (when dialog$ (a/close! dialog$))
        (if (or (nil? answer) (= :ok answer))
          (approve state question)
          (do
            (resolve! question :declined)
            (if (= :install (:action question)) (dissoc state :page) state))))

      (nil? dialog$)
      (assoc-in state [:question :dialog$] (e-confirm/<notify-confirm)))))

(defn- page-ready [state {:keys [response approved] :as page}]
  (cond
    (= :canceled response)
    (do (resolve! page :canceled) (dissoc state :page))

    (not (:isSuccess response))
    (do (resolve! page :failed) (dissoc state :page))

    (every? (fn [[id version]] (identical? version (get approved id))) (:drafts state))
    (install state)

    :else
    (assoc state :question {:action :install :scope :all :out-chan (:out-chan page)})))

(defn- run-effect [state]
  (when-let [effect! (:effect! state)]
    (try
      (effect!)
      (catch :default e
        (js/console.error "Unable to apply deferred navigation effect" e)))
    (dissoc state :effect!)))

(defn- set-unload-warning! [dirty?]
  (set! (.-onbeforeunload js/window) (when dirty? (fn [] true))))

(defn <create-view-process
  ([view$] (<create-view-process view$ {}))
  ([view$ {:keys [notify-dirty!] :or {notify-dirty! #'set-unload-warning!}}]
   (a/go-loop [state {:drafts {} :effects$ (a/chan)} input nil]
     ;; A take can resume after more browser input has arrived. Consume that
     ;; input before applying a response, dialog answer or ready effect.
     (if-let [event (or input (a/poll! view$))]
       (let [next-state (receive state event)]
         (when (not= (empty? (:drafts state)) (empty? (:drafts next-state)))
           (notify-dirty! (boolean (seq (:drafts next-state)))))
         (recur next-state nil))
       (let [{:keys [question page effects$]} state
             next-state (or (if question
                              (decide state question)
                              (when (:response page) (page-ready state page)))
                            (run-effect state))]
         (if next-state
           (recur next-state nil)
           (let [dialog$ (:dialog$ question)
                 response$ (:response$ page)
                 ports (cond-> [view$]
                         dialog$ (conj dialog$)
                         (and response$ (nil? question)) (conj response$))
                 [value port] (a/alts! (conj ports effects$) :priority true)]
             (condp identical? port
               view$ (if value
                       (recur state value)
                       (do (withdraw state)
                           (a/close! effects$)
                           (when page
                             (e-nav/notify-cancel-load)
                             (resolve! page :canceled))
                           (when (seq (:drafts state)) (notify-dirty! false))))
               effects$ (recur (assoc state :effect! value) nil)
               dialog$ (recur (assoc-in state [:question :answer] (or value :cancel)) nil)
               response$ (recur (assoc state :page (-> page
                                                       (dissoc :response$)
                                                       (assoc :response (or value :canceled)))) nil)))))))))
