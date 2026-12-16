(ns wiki.bc.page
  (:require [cljs.core.async :as a]
            [wiki.bc.events.confirmation :as e-confirm]
            [wiki.bc.events.saving :as e-saving]
            [wiki.bc.navigation :as nav]))

(defn enter-view-mode! [db]
  (swap! db assoc :mode :viewing))

(defn enter-edit-mode! [db]
  (swap! db assoc :mode :editing))

(defn enter-transcript-mode! [db]
  (swap! db assoc :mode :transcript))

(defn cancel-editing! [db]
  (enter-view-mode! db))

(def ^:private save-conflict-status 409)

(def ^:private save-conflict-content
  {:description ["This page changed after you opened it."
                 "Do you want to overwrite those changes?"]
   :ok-label    "Overwrite"})

(defn- response->version
  "The page version in a save response: the saved body's version on
   success, the page's current version on a conflict."
  [{body-text :body :keys [isSuccess]}]
  (let [body (js->clj (js/JSON.parse body-text))]
    (if isSuccess
      (get-in body ["source_page" "version"])
      (get body "version"))))

(defn <save-page!
  "Saves the editor's text as the current page. The save carries the
   version of the body the edit started from; when the page has changed
   since (409), nothing is saved and the user is asked whether to
   overwrite. Overwrite saves again over the version the server
   reported; Cancel leaves the editor and its text as they are.

   callback gets the final response of a save that was not refused."
  ([db callback]
   (let [page-name (-> @db :current-page)
         editor (:editor @db)
         new-data ^string (.getValue editor)]
     (a/go-loop [version (:version @db)]
       (when-let [result (a/<! (e-saving/<notify-save-page page-name new-data version))]
         (if (= save-conflict-status (:status result))
           (when (= :ok (a/<! (e-confirm/<notify-confirm save-conflict-content)))
             (recur (response->version result)))
           (do
             ;; the editor can stay open after a save: its next save
             ;; starts from the body just saved
             (when (and (:isSuccess result)
                        (= page-name (:current-page @db)))
               (swap! db assoc :version (response->version result)))
             (callback result)))))))
  ([db]
   (let [callback (fn [{body-text :body :keys [isSuccess]}]
                    (if isSuccess
                      (nav/load-page! db (js/JSON.parse body-text))
                      (nav/<reload-page! db)))]
     (<save-page! db callback))))

(defn <append-page!
  ([db destination body]
   (a/go
     (when-let [_ (a/<! (e-saving/<notify-append-page destination body))]
       (nav/<navigate! db destination)))))

(defn <save-card!
  [page-name hash new-val]
  (a/go
    (when-let [result (a/<! (e-saving/<notify-save-card page-name hash new-val))]
      (let [{body-text :body} result]
        (js/JSON.parse body-text)))))
