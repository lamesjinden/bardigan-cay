(ns wiki.bc.views.app
  (:require
   [reagent.core :as r]
   [wiki.bc.theme :as theme]
   [wiki.bc.views.confirmation-dialog :refer [confirmation-dialog]]
   [wiki.bc.views.app-header :refer [app-header]]
   [wiki.bc.views.app-main :refer [app-main]]
   [wiki.bc.views.app-page-controls :refer [app-page-controls]]
   [wiki.bc.views.app-progress-bar :refer [app-progress-bar]]))

;; The cursors keep the renders of the root few: it renders only when one of
;; these values changes, not on each change of the app-db. The theme
;; reaction starts one time and stops with the component
(defn app [db confirmation-request$ progress$]
  (r/with-let [rx-mode (r/cursor db [:mode])
               rx-quake-mode? (r/cursor db [:quake-mode?])
               rx-revision (r/cursor db [:revision])
               rx-deck (r/cursor db [:deck])
               rx-theme (r/cursor db [:theme])
               theme-tracker (r/track! (partial theme/toggle-app-theme rx-theme))]
    [:div.app-container {:class [(when @rx-quake-mode? "quake-mode")
                                 (when (some? @rx-deck) "deck-mode")]}
     [confirmation-dialog confirmation-request$]
     [app-progress-bar db progress$]
     [app-header db]
     [:div.page-container {:class (when (some? @rx-revision) "snapshot")}
      [app-page-controls db rx-mode]
      [app-main db]]]
    (finally
      (r/dispose! theme-tracker))))
