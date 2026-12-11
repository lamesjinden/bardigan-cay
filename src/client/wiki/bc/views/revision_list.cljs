(ns wiki.bc.views.revision-list
  (:require [reagent.core :as r]
            [wiki.bc.revision :as revision]
            [wiki.bc.temporal :as temporal]
            [wiki.bc.views.skeleton :refer [skeleton]]))

(defn- revision-item [db page-name current-sha entry]
  (let [sha (revision/->sha entry)
        former-name (revision/former-name entry page-name)]
    [:li.revision-item
     {:class    (when (= sha current-sha) "current")
      :title    sha
      :on-click (fn [] (revision/<view-revision! db sha))}
     [:span.revision-sha (revision/->short-sha entry)]
     [:span.revision-date (temporal/format-locale (revision/->date entry))]
     [:span.revision-author (revision/->author entry)]
     [:span.revision-message (revision/->message entry)]
     [:span.revision-tags
      (when former-name
        [:span.revision-former-name {:title (str "Then named " former-name)}
         (str "(" former-name ")")])
      (when (revision/->head? entry)
        [:span.revision-tag "HEAD"])]]))

;; placeholder rows in the columns of real rows, shown while the first
;; request for the list is in flight; main.css sizes the bars
(def ^:private skeleton-item-count 5)

(defn- skeleton-item []
  [:li.revision-skeleton-item {:aria-hidden true}
   [skeleton {:class "revision-skeleton-sha"}]
   [skeleton {:class "revision-skeleton-date"}]
   [skeleton {:class "revision-skeleton-author"}]
   [skeleton {:class "revision-skeleton-message"}]])

(defn- failed-status [db]
  [:li.revision-list-status
   "Could not load the revisions of this page. "
   [:button.revision-list-retry {:type     "button"
                                 :on-click (fn [] (revision/<load-revisions! db))}
    "Retry"]])

;; the list is the styled tray, so a status (no history, a failed
;; request) shows as its only entry
(defn- revision-entries [db page-name revisions current-sha]
  (let [state (revision/list-state revisions)]
    [:ul.revision-list {:aria-busy (= :loading state)}
     (case state
       :loading
       (for [index (range skeleton-item-count)]
         ^{:key index}
         [skeleton-item])

       :failed
       [failed-status db]

       :empty
       [:li.revision-list-status "No committed revisions of this page."]

       :entries
       (for [entry (:entries revisions)]
         ^{:key (revision/->sha entry)}
         [revision-item db page-name current-sha entry]))]))

(defn- reveal-current!
  "Scrolls the list just far enough to show the revision being viewed.
   Only the list scrolls (so not scrollIntoView, which would also drag
   the window back up to a list that is out of view)."
  [container]
  (let [list-element (some-> container (.querySelector ".revision-list"))
        item (some-> list-element (.querySelector ".revision-item.current"))]
    (when item
      (let [list-rect (.getBoundingClientRect list-element)
            item-rect (.getBoundingClientRect item)
            above (- (.-top item-rect) (.-top list-rect))
            below (- (.-bottom item-rect) (.-bottom list-rect))]
        (cond
          (neg? above)
          (set! (.-scrollTop list-element) (+ (.-scrollTop list-element) above))

          (pos? below)
          (set! (.-scrollTop list-element) (+ (.-scrollTop list-element) below)))))))

(defn revision-list [db _db-revisions _db-revision]
  (let [!container (clojure.core/atom nil)]
    (r/create-class
     {:component-did-mount    (fn [] (reveal-current! @!container))
      ;; the viewed revision may change from outside the list (the
      ;; banner's step buttons, browser history)
      :component-did-update   (fn [] (reveal-current! @!container))
      :reagent-render
      (fn [db db-revisions db-revision]
        (let [current-sha (revision/->sha @db-revision)]
          [:div.revision-list-container {:ref (fn [element] (reset! !container element))}
           [revision-entries db (:current-page @db) @db-revisions current-sha]]))})))
