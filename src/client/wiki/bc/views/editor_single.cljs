(ns wiki.bc.views.editor-single
  (:require [clojure.core.async :as a]
            [reagent.core :as r]
            [wiki.bc.ace :as ace]
            [wiki.bc.card :as cards]
            [wiki.bc.keyboard :as keyboard]
            [wiki.bc.events.view :as e-view]
            [wiki.bc.views.paste-bar-single :refer [paste-bar-single]]))

(defn- single-editor-on-key-s-press [db parent-db local-db e]
  (.preventDefault e)
  (let [card (:card @parent-db)
        new-body (->> @local-db :editor (.getValue))]
    (cards/replace-async! db card new-body)))

(defn- single-editor-on-key-down [db parent-db local-db e]
  (let [key-code (.-keyCode e)
        control? (.-ctrlKey e)]
    (when (and (= key-code keyboard/key-s-code)
               control?)
      (single-editor-on-key-s-press db parent-db local-db e))))

(defn- theme-tracker [db-theme local-db]
  (ace/set-theme! (:editor @local-db) (ace/pick-ace-theme @db-theme)))

(defn- destroy-editor [local-db]
  (let [editor (:editor @local-db)]
    (when editor
      (.destroy editor))))

(defn single-editor [db db-theme parent-db !editor-element]
  (let [local-db (r/atom {:editor nil
                          :editor-configured? false})
        !edit-box-container (clojure.core/atom nil)
        track-theme (r/track! (partial theme-tracker db-theme local-db))
        id (random-uuid)
        close! (fn []
                 (e-view/<notify-discard id
                   (fn []
                     (swap! parent-db dissoc :edit-generation)
                     (e-view/notify-draft-clean id))))
        saved$ (a/chan)]
    (r/create-class
     {:component-did-mount    (fn []
                                (a/go
                                  (let [theme             @db-theme
                                        source-data       (get-in @parent-db [:card "source_data"])
                                        setup-editor-chan (ace/<setup-editor theme source-data id saved$ @!editor-element @!edit-box-container)
                                        ace-instance      (a/<! setup-editor-chan)]
                                    (swap! local-db assoc :editor ace-instance :editor-configured? true))))
      :component-will-unmount (fn []
                                (destroy-editor local-db)
                                (r/dispose! track-theme)
                                (a/close! saved$)
                                (e-view/notify-draft-clean id))
      :reagent-render         (fn []
                                [:div.editor-container {:ref   (fn [element] (reset! !edit-box-container element))
                                                        :class (when (:editor-configured? @local-db) "configured")}
                                 [paste-bar-single db parent-db local-db close!]
                                 [:div.edit-box-single {:ref         (fn [element] (reset! !editor-element element))
                                                        :on-key-down (fn [e] (single-editor-on-key-down db parent-db local-db e))
                                                        :on-key-up   (fn [e]
                                                                       (when (= (.-keyCode e) keyboard/key-escape-code)
                                                                         (close!)))}
                                  (get-in @parent-db [:card "source_data"])]])})))

(defn single-editor-component [{:keys [db dbTheme parentDb editorElement] :as _args}]
  (single-editor db dbTheme parentDb editorElement))