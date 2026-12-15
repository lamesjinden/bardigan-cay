(ns wiki.bc.views.mermaid-diagram
  (:require [reagent.core :as r]
            [shadow.lazy :as lazy]))

(def ^:private mount-source-loadable (lazy/loadable wiki.bc.mermaid/mount-source!))

(defn- diagram [rx-theme source]
  (let [!container (atom nil)
        !dispose (atom nil)
        !unmounted? (atom false)]
    (r/create-class
     {:component-did-mount (fn [_this]
                             (let [container @!container]
                               (-> (lazy/load mount-source-loadable)
                                   (.then (fn [_]
                                            ;; skip if the diagram unmounted while the module was loading
                                            (when-not @!unmounted?
                                              (let [mount-source! @mount-source-loadable]
                                                (reset! !dispose (mount-source! rx-theme container source)))))))))
      :component-will-unmount (fn [_this]
                                (reset! !unmounted? true)
                                (when-let [dispose @!dispose]
                                  (dispose)))
      :reagent-render (fn [_rx-theme _source]
                        ;; mermaid owns the children of this element
                        [:div.mermaid-diagram {:ref (fn [element]
                                                      (when element
                                                        (reset! !container element)))}])})))

(defn mermaid-diagram
  "Render mermaid diagram source as a diagram. The diagram follows the
  theme cursor. A change of source replaces the diagram."
  [rx-theme source]
  (let [source (str source)]
    ;; the key remounts the diagram when the source changes
    ^{:key source} [diagram rx-theme source]))
