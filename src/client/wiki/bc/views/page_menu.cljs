(ns wiki.bc.views.page-menu
  "The menu of page actions, behind the 'more' button of the tool bar. It
   closes as the app menu does: after an action, and on a click outside.

   Each item is a button, so the keyboard reaches it with Tab and selects
   it with Enter or Space, and a disabled item says so to the browser."
  (:require [reagent.core :as r]
            [wiki.bc.deck :as deck]
            [wiki.bc.location :as location]
            [wiki.bc.revision :as revision]))

(defn- menu-item [{:keys [label icon disabled? on-select]}]
  [:li.menu-item
   {:class (when disabled? "disabled")}
   [:button.container.label.clickable {:type     "button"
                                       :disabled disabled?
                                       :on-click (fn [] (on-select))}
    [:span {:class [:material-symbols-sharp] :aria-hidden true} icon]
    label]])

(defn page-menu [db]
  (let [local-db (r/atom {:expanded? false})
        !root-element (clojure.core/atom nil)
        !toggle-element (clojure.core/atom nil)
        rx-git-enabled? (r/cursor db [:git-enabled?])
        ;; the selected item leaves the document with the menu, so the
        ;; focus returns to the button that opened the menu
        collapse! (fn []
                    (swap! local-db assoc :expanded? false)
                    (when-let [toggle-element @!toggle-element]
                      (when (some-> @!root-element (.contains js/document.activeElement))
                        (.focus toggle-element))))
        toggle! (fn [] (swap! local-db update :expanded? not))
        on-document-click (fn [e]
                            (when-let [root-element @!root-element]
                              (when-not (.contains root-element (.-target e))
                                (collapse!))))]
    (r/create-class
     {:display-name "PageMenu"

      ;; the capture phase sees each click, also one whose handler stops
      ;; the event (the toggle of the app menu does)
      :component-did-mount
      (fn [_]
        (js/document.addEventListener "click" on-document-click true))

      :component-will-unmount
      (fn [_]
        (js/document.removeEventListener "click" on-document-click true))

      :reagent-render
      (fn [db]
        (let [expanded? (:expanded? @local-db)]
          [:div.page-menu {:ref (fn [element] (reset! !root-element element))}
           [:button.big-btn.big-btn-right
            {:class         (when expanded? "pressed")
             :title         "Page actions"
             :aria-expanded expanded?
             :ref           (fn [element] (reset! !toggle-element element))
             :on-click      toggle!}
            [:span {:class [:material-symbols-sharp :clickable]} "more_vert"]]
           (when expanded?
             [:div.app-menu-container.page-menu-container
              [:ul.menu-list
               (when @rx-git-enabled?
                 [menu-item {:label     "Revisions"
                             :icon      "history"
                             :on-select (fn []
                                          (collapse!)
                                          (revision/toggle-revision-list! db))}])
               [menu-item {:label     "Present"
                           :icon      "slideshow"
                           :disabled? (not (deck/available? db))
                           :on-select (fn []
                                        (collapse!)
                                        (location/<present! db))}]]])]))})))
