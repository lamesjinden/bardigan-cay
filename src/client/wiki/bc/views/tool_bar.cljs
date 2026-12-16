(ns wiki.bc.views.tool-bar
  (:require [clojure.string :as s]
            [cljs.core.async :as a]
            [reagent.core :as r]
            [wiki.bc.navigation :as nav]
            [wiki.bc.jobs :as jobs]
            [wiki.bc.mode :as mode]
            [wiki.bc.page :as page]
            [wiki.bc.revision :as revision]
            [wiki.bc.transcript :as transcript]
            [wiki.bc.views.page-menu :refer [page-menu]]))

(defn- on-edit-click [db]
  (nav/<enter-view! #(and (mode/viewing? db) (not (revision/snapshot? db)))
                    #(page/enter-edit-mode! db)))

(defn- on-send-transcript-click [db page-name]
  (when (and (not (s/blank? page-name)) (seq (:transcript @db)))
    (a/go
      (a/<! (page/<append-page! db page-name (transcript/transcript->html (:transcript @db))))
      (transcript/clear-transcript! db))))

(defn tool-bar [db db-mode db-current-page]
  (let [value (r/atom nil)
        on-clear-clicked (fn [] (reset! value nil))
        rx-git-enabled? (r/cursor db [:git-enabled?])
        rx-revision (r/cursor db [:revision])
        rx-revisions-open? (r/cursor db [:revisions :open?])
        rx-source? (r/cursor db [:revisions :source?])]
    (fn []
      (let [mode @db-mode]
        [:div.toolbar-container
         (condp = mode

           :editing
           [:div
            [:span.button-container
             [:button.big-btn.big-btn-left
              {:on-click (fn [] (nav/<enter-view! #(page/cancel-editing! db)))}
              [:span {:class [:material-symbols-sharp :clickable]} "close"]]
             ;; the editor stays open until the save succeeds (the loaded
             ;; response then ends edit mode): a refused save must leave
             ;; the text in place
             [:button.big-btn.big-btn-right
              {:on-click (fn [] (page/<save-page! db))}
              [:span {:class [:material-symbols-sharp :clickable]} "save"]]]]

           :viewing
           (let [git-enabled? @rx-git-enabled?
                 snapshot? (some? @rx-revision)
                 revisions-open? @rx-revisions-open?]
             ;; the live page has its main action, Edit, and the menu of the
             ;; other page actions; a snapshot has its own three buttons
             [:span.button-container
              (when-not snapshot?
                [:button.big-btn.big-btn-left
                 {:title    "Edit"
                  :on-click (fn [] (on-edit-click db))}
                 [:span {:class [:material-symbols-sharp :clickable]} "edit"]])
              (when-not snapshot?
                [page-menu db])
              (when (and git-enabled? snapshot?)
                [:button.big-btn
                 {:class    ["big-btn-left"
                             (when revisions-open? "pressed")]
                  :title    "Revisions"
                  :on-click (fn [] (revision/toggle-revision-list! db))}
                 [:span {:class [:material-symbols-sharp :clickable]} "history"]])
              (when snapshot?
                [:button.big-btn.big-btn-middle
                 {:class    (when @rx-source? "pressed")
                  :title    "Page source"
                  :on-click (fn [] (revision/toggle-source! db))}
                 [:span {:class [:material-symbols-sharp :clickable]} "code"]])
              (when snapshot?
                [:button.big-btn.big-btn-right
                 {:title    "Back to the current page"
                  :on-click (fn [] (revision/<exit-snapshot! db))}
                 [:span {:class [:material-symbols-sharp :clickable]} "close"]])])

           :transcript
           [:span.button-container
            [:div#send-transcript-menu
             [:div.menu-outer
              [:div.menu-container
               [:input {:type        "text"
                        :placeholder "Send to another page"
                        :value       @value
                        :on-change   (fn [e] (reset! value (-> e .-target .-value)))}]
               [:div.send-transcript-input-actions
                [:button {:style {:visibility (if-not (s/blank? @value) "visible" "hidden")}
                          :on-click (fn [] (on-clear-clicked))}
                 [:span {:class [:material-symbols-sharp :clickable]} "close"]]
                [:div.input-separator {:style {:visibility (if-not (s/blank? @value) "visible" "hidden")}}]
                [:button
                 {:on-click (fn [] (on-send-transcript-click db @value))}
                 [:span {:class [:material-symbols-sharp :clickable]} "navigate_next"]]]]]]
            [:button.big-btn.big-btn-left
             {:on-click #(transcript/clear-transcript! db)}
             [:span {:class [:material-symbols-sharp :clickable]} "clear_all"]]
            [:button.big-btn.big-btn-right
             {:on-click #(transcript/exit-transcript! db)}
             [:span {:class [:material-symbols-sharp :clickable]} "close"]]]

           :jobs
           [:span.button-container
            [:button.big-btn
             {:on-click #(jobs/exit-jobs-view! db)}
             [:span {:class [:material-symbols-sharp :clickable]} "close"]]])]))))
