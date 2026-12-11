(ns wiki.bc.views.paste-bar-single
  (:require [wiki.bc.card :as cards]))

(defn- on-save-clicked [db parent-db local-db]
  (let [card (:card @parent-db)
        new-body (->> @local-db :editor (.getValue))]
    (cards/replace-async! db card new-body)))

(defn paste-bar-single
  [db parent-db local-db close!]
  [:div.pastebar
   [:div.edit-actions
    [:span.button-container
     [:button.big-btn.big-btn-left
      {:on-click (fn [] (close!))}
      [:span {:class [:material-symbols-sharp :clickable]} "close"]]
     [:button.big-btn.big-btn-right
      {:on-click (fn [] (on-save-clicked db parent-db local-db))}
      [:span {:class [:material-symbols-sharp :clickable]} "save"]]]]])
