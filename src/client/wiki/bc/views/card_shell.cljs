(ns wiki.bc.views.card-shell
  (:require [clojure.core.async :as a]
            [reagent.core :as r]
            [wiki.bc.card :as cards]
            [wiki.bc.events.expansion :as e-expansion]
            [wiki.bc.events.rendering :as e-rendering]
            [wiki.bc.location :as location]
            [wiki.bc.navigation :as nav]
            [wiki.bc.revision :as revision]
            [wiki.bc.view :refer [->display]]
            [wiki.bc.views.card-gutter :refer [card-gutter]]
            [wiki.bc.views.lazy-editor-single :refer [suspended-editor-component]]))

(def expanded-states #{:expanded :collapsed})

(def default-initial-expanded-state :expanded)

(defn expanded? [local-db]
  (= :expanded (:expanded-state @local-db)))

(defn collapsed? [local-db]
  (not (expanded? local-db)))

(defn viewing? [db local-db]
  (not= (:edit-generation @local-db) (:page-load @db 0)))

(defn toggle-local-expanded-state! [local-db e]
  (swap! local-db update :expanded-state {:expanded  :collapsed
                                          :collapsed :expanded})
  (.preventDefault e))

(defn enter-edit-mode! [db local-db]
  (swap! local-db assoc :edit-generation (:page-load @db 0)))

(defn- on-link-clicked [db e aux-clicked?]
  (if-let [address (cards/cardlink-address e)]
    (when-not aux-clicked?
      (location/follow-card-link! db e address))
    (when-let [target (cards/wikilink-data e)]
      (location/<follow-link! db e target (cards/wikilink-address e) aux-clicked?))))

(defn- on-transclude-link-clicked [db e {:strs [source-page] :as _transcluded}]
  (nav/<on-link-clicked db e source-page false))

;; expanding is always allowed; editing only when the card is editable?
;; (never in a read-only snapshot)
(defn- on-card-double-clicked [db local-db editable?]
  (cond
    (collapsed? local-db)
    (swap! local-db assoc :expanded-state :expanded)

    editable?
    (enter-edit-mode! db local-db)))

(defn- ->initial-expanded-state [card-configuration]
  (or (-> (get card-configuration :display)
          (expanded-states))
      default-initial-expanded-state))

(defn card-shell [db card _component]
  (let [card-configuration (or (cards/->card-configuration card) {})
        local-db (r/atom {:card           card
                          :editor         nil
                          :editable?      (cards/editable? card)
                          :expanded-state (->initial-expanded-state card-configuration)
                          :hash           (cards/->hash card)})
        !editor-element (clojure.core/atom nil)
        !root-element (clojure.core/atom nil)
        rx-theme (r/cursor db [:theme])
        expanded$ (e-expansion/create-expansion$)]

    (a/go-loop []
      (when-some [expanded-state (a/<! expanded$)]
        (swap! local-db assoc :expanded-state expanded-state)
        (recur)))

    (r/create-class
     {:component-will-unmount (fn [_] (a/close! expanded$))
      :reagent-render
      (fn [db card component]
        (e-rendering/notify-render (-> @db :current-page) (-> @local-db :hash))

        (let [editable? (and (:editable? @local-db)
                             (not (revision/snapshot? db)))
              transcluded-data (cards/->transcluded-data card)
              card-shell-attributes (cond-> {:ref (fn [element] (reset! !root-element element))
                                             :class []}
                                      transcluded-data (update :class conj "transcluded")
                                      editable? (update :class conj "editable"))]
          [:div.card-shell card-shell-attributes
           (if (viewing? db local-db)
             [:article.card-outer {:on-double-click (fn [] (on-card-double-clicked db local-db editable?))}
              [:div.card-meta-parent
               [:div.card-meta
                (when transcluded-data
                  [:span {:class [:material-symbols-sharp :clickable]
                          :on-click (fn [e] (on-transclude-link-clicked db e transcluded-data))} "step_over"])
                [:span.toggle-container {:on-click (fn [e] (toggle-local-expanded-state! local-db e))}
                 (if (collapsed? local-db)
                   [:span {:class [:material-symbols-sharp :clickable]} "unfold_more"]
                   [:span {:class [:material-symbols-sharp :clickable]} "unfold_less"])]]]
              [:div.card
               {:on-click     (fn [e] (on-link-clicked db e false))
                :on-aux-click (fn [e] (on-link-clicked db e true))}
               [:div.card-parent {:class (when (collapsed? local-db) :collapsed)}
                [:div.card-child.container
                 component]
                [:div.card-child.overlay {:style {:display (->display (collapsed? local-db))}}]]]
              [card-gutter db card]]
             (suspended-editor-component db rx-theme local-db !editor-element))]))})))