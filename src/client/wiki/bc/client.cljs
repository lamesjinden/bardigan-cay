(ns wiki.bc.client
  (:require
   [cljs.core.async :as a]
   [reagent.core :as r]
   [reagent.dom.client :as dom-client]
   [wiki.bc.view.view-process :as view-process]
   [wiki.bc.events.view :as e-view]
   [wiki.bc.navigation.page-load-process :as page-load]
   [wiki.bc.cards.move-card-process :as move-card-process]
   [wiki.bc.cards.reorder-card-process :as reorder-card-process]
   [wiki.bc.events.cards :as e-cards]
   [wiki.bc.events.confirmation :as e-confirm]
   [wiki.bc.events.jobs :as e-jobs]
   [wiki.bc.events.navigation :as e-nav]
   [wiki.bc.events.progression :as e-progress]
   [wiki.bc.events.rendering :as e-rendering]
   [wiki.bc.events.revision :as e-revision]
   [wiki.bc.events.saving :as e-saving]
   [wiki.bc.events.searching :as e-searching]
   [wiki.bc.jobs.jobs-process :as jobs-process]
   [wiki.bc.location :as location]
   [wiki.bc.mode :as mode]
   [wiki.bc.navigation :as nav]
   [wiki.bc.rendering.render-process :as rendering-render]
   [wiki.bc.revision.revision-list-process :as revision-list-process]
   [wiki.bc.saving.append-page-process :as append-page-process]
   [wiki.bc.saving.save-card-process :as save-card-process]
   [wiki.bc.saving.save-page-process :as save-page-process]
   [wiki.bc.searching.search-process :as search-process]
   [wiki.bc.theme :as theme]
   [wiki.bc.views.app :refer [app]]
   [wiki.bc.transcript :as transcript]))

;; region top-level ratom

(defonce db (r/atom
             {:current-page "HelloWorld"
              :raw          ""
              :transcript   (transcript/get-initial-transcript)
              :cards        []
              :wiki-name    "Wiki Name"
              :site-url     "Site URL"
              :initialized? false
              :git-enabled? false
              :revision     nil
              :revisions    nav/default-revisions
              :mode         :viewing
              :theme        (theme/get-initial-theme :light)
              :env-port     4545
              :quake-mode?  false
              :deck         nil
              :jobs         {:entries []
                             :local-failures []
                             :hydrated? false
                             :attention? false}}))

;; endregion

;; region client startup

(defonce !app-root (delay (dom-client/create-root (js/document.getElementById "app"))))

;; A development reload reuses the running processes.
(defonce ^:private processes
  (delay
    (page-load/<create-page-load-process (e-nav/create-navigating$))
    (view-process/<create-view-process (e-view/create-view$))
    (rendering-render/<create-render-process (e-rendering/create-rendering$))
    (jobs-process/<create-jobs-process db (e-jobs/create-jobs$))
    (save-page-process/<create-save-page-process (e-saving/create-saving-page$))
    (save-card-process/<create-save-card-process (e-saving/create-saving-card$))
    (append-page-process/<create-append-page-process (e-saving/create-appending-page$))
    (search-process/<create-search-process (e-searching/create-searching$))
    (revision-list-process/<create-revision-list-process (e-revision/create-loading-revisions$))
    (move-card-process/<create-move-card-process (e-cards/create-moving-card$))
    (reorder-card-process/<create-reorder-card-process (e-cards/create-reordering-card$))))

(defn- root-view []
  (r/with-let [requests$ (e-confirm/create-confirmation-request$)
               progress$ (e-progress/create-progress$)]
    [app db requests$ progress$]
    (finally
      (a/close! requests$)
      (a/close! progress$))))

(defn render-app []
  (dom-client/render @!app-root [root-view]))

(defn ^:dev/after-load start []
  (force processes)
  (render-app))

(defn ^:export init []
  (let [render$ (cond
                  (:initialized? @db)
                  (doto (a/promise-chan) (a/put! 0))

                  :else (let [init-config (first (.-init js/window))
                              init-body$ (if (object? init-config)
                                           (doto (a/promise-chan) (a/put! init-config))
                                           (nav/<get-init))]
                          (a/go
                            (let [init (a/<! init-body$)]
                              (nav/load-page! db init)
                              (mode/set-view-mode! db)
                              (swap! db assoc :initialized? true)
                              (nav/replace-state-initial)
                              (js/window.scroll 0 0)
                              (location/hook! db)
                              (location/apply-initial! db)))))]
    (a/go
      (let [_ (a/<! render$)]
        (start)))))

;; endregion