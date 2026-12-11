(ns wiki.bc.views.card-gutter
  (:require [cljs.core.async :as a]
            [clojure.string :as str]
            [reagent.core :as r]
            [wiki.bc.card :as cards]
            [wiki.bc.deck :as deck]
            [wiki.bc.events.cards :as e-cards]
            [wiki.bc.events.view :as e-view]
            [wiki.bc.events.rendering :as e-rendering]
            [wiki.bc.location :as location]
            [wiki.bc.mode :as mode]
            [wiki.bc.navigation :as nav]
            [wiki.bc.revision :as revision]
            [wiki.bc.view :as view]
            [wiki.bc.views.autocomplete-input :refer [autocomplete-input]]))

(defn- <card-send-to-page! [db card new-page-name]
  (let [page-name (-> @db :current-page)
        hash (if-let [transcluded (get card "transcluded")]
               (get transcluded "hash")
               (get card "hash"))]
    (a/go
      (when-let [_ (a/<! (e-cards/<notify-move-card page-name new-page-name hash))]
        (nav/<navigate! db new-page-name)))))

(defn- <card-reorder! [db card direction]
  (let [page-name (:current-page @db)
        submit! (e-view/notify-request-effects)
        page-load (:page-load @db)
        hash (if-let [transcluded (get card "transcluded")]
               (get transcluded "hash")
               (get card "hash"))]
    (a/go
      (let [response (a/<! (e-cards/<notify-reorder-card page-name hash direction))]
        ;; A fragment move or declined navigation can keep this card list
        ;; alive. Apply its reorder without replacing a newer page or view.
        (when (and (:isSuccess response)
                   (= page-load (:page-load @db))
                   (= page-name (:current-page @db))
                   (mode/viewing? db)
                   (not (deck/presenting? db)))
          (nav/load-page! db (js/JSON.parse (:body response)))
          (a/<! (e-rendering/<notify-scroll-into-view page-name hash))
          (submit! #(cards/scroll-card-into-view card page-name)))))))

(defn- toggle! [local-db]
  (if (= (-> @local-db :toggle) "none")
    (swap! local-db assoc :toggle "block")
    (swap! local-db assoc :toggle "none")))

(defn- clear-input! [local-db]
  (swap! local-db assoc :input-value nil))

(defn- on-clear-clicked [local-db]
  (clear-input! local-db))

(defn- on-navigate-clicked [db local-db card]
  (let [input-value (-> (or (:input-value @local-db) "")
                        (str/trim))]
    (when (not (str/blank? input-value))
      (<card-send-to-page! db card input-value))))

(defn- card-on-submit [card]
  (fn [db _local-db _e input-value]
    (<card-send-to-page! db card input-value)))

(defn- card-on-clicked [card]
  (fn [db _local-db _e name]
    (<card-send-to-page! db card name)))

(defn- card-on-key-up-enter [card]
  (fn [db _local-db _e name]
    (<card-send-to-page! db card name)))

(defn send-elsewhere-input [db local-db card]
  [:div.send-elsewhere-container
   [autocomplete-input {:db db
                        :local-db local-db
                        :placeholder "Send to another page"
                        :on-submit (card-on-submit card)
                        :on-clicked (card-on-clicked card)
                        :on-key-up-enter (card-on-key-up-enter card)
                        :class-name "send-elsewhere-input"
                        :container-class "send-elsewhere-input-container"}]
   [:div.send-elsewhere-input-actions
    (when (not (nil? (:input-value @local-db)))
      [:button
       {:on-click (fn [] (on-clear-clicked local-db))}
       [:span {:class [:material-symbols-sharp :clickable]} "close"]])
    (when (not (nil? (:input-value @local-db)))
      [:div.input-separator])
    [:button
     {:on-click (fn [] (on-navigate-clicked db local-db card))}
     [:span {:class [:material-symbols-sharp :clickable]} "navigate_next"]]]])

;; region card details

;; the browser shows the title of the button as its tooltip
(defn- ->details-text [card]
  (->> [["id" (get card "id")]
        ["source" (get card "source_type")]
        ["render" (get card "render_type")]
        (when-let [source-page (get-in card ["transcluded" "source-page"])]
          ["page" source-page])
        ["hash" (get card "hash")]]
       (remove nil?)
       (map (fn [[label value]] (str label ": " value)))
       (str/join "\n")))

(defn- info-button
  "Shows the details of the card as its tooltip. A click copies the hash of
   the card."
  [card]
  [:button.big-btn.info-button
   {:title    (->details-text card)
    :on-click (fn [] (view/send-to-clipboard (cards/->hash card)))}
   [:span {:class [:material-symbols-sharp :clickable]} "info"]])

;; endregion

(defn card-gutter [_db _card]
  (let [local-db (r/atom {:toggle "none"
                          :input-value nil
                          :suggestions []
                          :autocomplete-visible? false})]
    (fn [db card]
      (let [snapshot? (revision/snapshot? db)]
        [:div.card-gutter
         [:div.actions-container
          (when-not snapshot?
            [:div {:class    [:material-symbols-sharp :clickable]
                   :on-click (fn [] (<card-reorder! db card "up"))}
             "expand_less"])
          (when-not snapshot?
            [:div {:class    [:material-symbols-sharp :clickable]
                   :on-click (fn [] (<card-reorder! db card "down"))}
             "expand_more"])
          [:span.expansion-toggle {:on-click (fn [] (toggle! local-db))}
           (if (= (-> @local-db :toggle) "none")
             [:span {:class [:material-symbols-sharp :clickable]} "expand_circle_down"]
             [:span {:class [:material-symbols-sharp :clickable]} "expand_circle_up"])]]
         ;; the open gutter is one row. A card that the user can change has
         ;; the actions: send it to a page, move it to the top or the bottom
         ;; of the page (one group), and start the deck of the page that
         ;; shows at this card. Each card has the details button at the end
         (when-not (= "none" (:toggle @local-db))
           [:div.card-gutter-inner
            [:div.card-gutter-toolbar
             (when (and (get card "user_authored?")
                        (not snapshot?))
               [:<>
                [send-elsewhere-input db local-db card]
                [:span.button-container
                 [:button.big-btn.big-btn-left.reorder-top-button
                  {:title    "Move to the top"
                   :on-click (fn [] (<card-reorder! db card "start"))}
                  [:span {:class [:material-symbols-sharp :clickable]} "low_priority"]]
                 [:button.big-btn.big-btn-right.reorder-bottom-button
                  {:title    "Move to the bottom"
                   :on-click (fn [] (<card-reorder! db card "end"))}
                  [:span {:class [:material-symbols-sharp :clickable]} "low_priority"]]]
                (when (and (deck/available? db)
                           (some? (deck/card->index db card)))
                  [:button.big-btn.present-button
                   {:title    "Present from this card"
                    :on-click (fn [] (location/<present-from! db card))}
                   [:span {:class [:material-symbols-sharp :clickable]} "slideshow"]])])
             [info-button card]]])]))))
