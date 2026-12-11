(ns wiki.bc.views.card-list
  (:require [reagent.core :as r]
            [wiki.bc.card :as cards]
            [wiki.bc.view :as view]
            [wiki.bc.views.inner-html-card :refer [inner-html]]
            [wiki.bc.views.card-shell :refer [card-shell]]
            [wiki.bc.views.deadline-card :refer [deadline]]
            [wiki.bc.views.lazy-graph :refer [suspended-graph-card-component]]
            [wiki.bc.views.lazy-workspace-card :refer [suspended-workspace-component]]
            [wiki.bc.views.manual-copy-card :refer [manual-copy]]))

(defn error-boundary
  [& _children]
  (let [err-state (r/atom nil)]
    (r/create-class
     {:display-name        "ErrorBoundary"
      :component-did-catch (fn [err info]
                             (reset! err-state [err info]))
      :reagent-render      (fn [& children]
                             (if (nil? @err-state)
                               (into [:<>] children)
                               (let [[_ info] @err-state]
                                 [:pre.error-boundary
                                  [:code (pr-str info)]])))})))

(defn card->component [db card]
  (let [rx-theme (r/cursor db [:theme])
        render-type (get card "render_type")
        data (get card "server_prepared_data")
        inner-component (condp = render-type

                          "markdown"
                          [inner-html rx-theme (view/card->html card)]

                          "manual-copy"
                          [manual-copy rx-theme card]

                          "raw"
                          [inner-html rx-theme (str "<pre>" data "</pre>")]

                          "code"
                          [inner-html rx-theme (str "<code>" data "</code>")]

                          "workspace"
                          (suspended-workspace-component {:db db :card card})

                          "deadline"
                          [deadline db card]

                          "graph"
                          (suspended-graph-card-component {:db db :card card})

                          "html"
                          [inner-html rx-theme data]

                          "hiccup"
                          [data]

                          (str "UNKNOWN TYPE ( " render-type " ) " data))]
    inner-component))

(defn error-card [exception]
  {"render_type"          "hiccup"
   "server_prepared_data" [:div
                           [:h4 "Error"]
                           [:div (str exception)]
                           [:div (.-stack exception)]]})

(defn card-list [db db-cards db-system-cards]
  (fn [_this]
    (let [current-page (:current-page @db)
          key-fn (fn [card] (cards/->key card current-page))]
      [:<>
       [:div.user-card-list
        ;; the items are the slides of the page, in the same order, so the
        ;; position is the position that a card address uses. Two cards
        ;; with the same content have the same data-card-id; the position
        ;; and the React key tell them apart
        (let [cards (filterv view/not-blank? @db-cards)
              keys (mapv key-fn cards)]
          (for [[position card key react-key] (map vector
                                                   (rest (range))
                                                   cards
                                                   keys
                                                   (view/->occurrence-keys keys))]
            [:div.user-card-list-item {:key                react-key
                                       :data-card-id       key
                                       :data-card-position position}
             (try
               [card-shell db card
                [error-boundary
                 [card->component db card]]]
               (catch :default e
                 (let [error-card (error-card e)]
                   [card-shell db error-card
                    [error-boundary
                     [card->component db error-card]]])))]))]
       [:div.system-card-list
        (try
          (let [system-cards @db-system-cards]
            ;; a system card has an id from the server, such as "backlinks";
            ;; the page name keeps the card of one page apart from the card
            ;; of the next
            (for [system-card system-cards
                  :let [key (str current-page "/" (get system-card "id"))]]
              [:div.system-card-list-item {:key key}
               [card-shell db system-card
                [error-boundary
                 [card->component db system-card]]]]))
          (catch :default e
            (let [error-card (error-card e)]
              [card-shell db error-card
               [error-boundary
                [card->component db error-card]]])))]])))