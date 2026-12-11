(ns wiki.bc.events.view
  (:require [cljs.core.async :as a]))

;; One ordered input for editor, history and view events. Ace publishes here
;; directly from its change handler, including later changes to a dirty draft.
(defonce ^:private view$ (a/chan 32))

(defn create-view$ []
  view$)

(defn notify-draft-changed [id]
  (a/put! view$ {:action :changed :id id}))

(defn notify-draft-clean [id]
  (a/put! view$ {:action :clean :id id}))

(defn- <notify [event]
  (let [out-chan (a/promise-chan)]
    (a/put! view$ (assoc event :out-chan out-chan))
    out-chan))

(defn notify-request-effects
  "Captures the current navigation in event order. Call the returned function
   with an effect when it is ready to run. Superseding the navigation retires
   its channel, including for callbacks still waiting on a render."
  []
  (let [port$ (<notify {:action :effects})]
    (fn [effect!]
      (a/take! port$ (fn [effects$] (a/put! effects$ effect!))))))

(defn <notify-discard [scope activate!]
  (<notify {:action :discard :scope scope :activate! activate!}))

(defn <notify-enter-view [available? activate!]
  (<notify {:action :view :scope :all :available? available? :activate! activate!}))

(defn <notify-load-page [page-name rev install!]
  (<notify {:action :load :scope :all :page-name page-name :rev rev
            :install! install!}))

(defn notify-supersede-navigation []
  (a/put! view$ {:action :supersede}))
