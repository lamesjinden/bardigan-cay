(ns wiki.bc.views.workspace-card
  (:require [clojure.string :as str]
            [clojure.math.combinatorics]
            [cljs.math]
            [cljs.pprint :refer [pprint]]
            [cljfmt.core :as format]
            [reagent.core :as r]
            [sci.core :as sci]
            [rewrite-clj.zip :as z]
            [wiki.bc.ace :as ace]
            [wiki.bc.card :as cards]
            [wiki.bc.keyboard :as keyboard]
            [wiki.bc.revision :as revision]
            [wiki.bc.stats :as stats]
            [wiki.bc.view :refer [->display]]
            [wiki.bc.views.graph :refer [graph]]
            [wiki.bc.views.mermaid-diagram :refer [mermaid-diagram]]
            [wiki.bc.date-fns :as date-fns])
  (:import [goog.net XhrIo]))

;; region eval/rewrite

(defn eval-string [s sci-opts]
  (try
    (sci/eval-string* sci-opts s)
    (catch :default e
      (js/console.error e)
      (pr-str s))))

(defn rewrite-src-1 [src symbol-id value]
  (let [zloc (z/of-string src)
        zloc (z/right (z/find-value zloc z/next (symbol symbol-id)))
        zloc-value (z/sexpr zloc)
        next-value (if (and (nil? zloc-value) (z/end? zloc))
                     :not-found
                     value)]
    (if (= next-value :not-found)
      src
      (-> zloc (z/replace value) z/root-string))))

(defn rewrite-src [src replacements]
  (reduce (fn [acc [symbol-id value]]
            (rewrite-src-1 acc symbol-id value)) src replacements))

;; endregion

;; region workspace sandbox

(defn pad2 [x] (-> x (.toString) (.padStart 2 "0")))
(defn pad3 [x] (-> x (.toString) (.padStart 3 "0")))
(defn pad4 [x] (-> x (.toString) (.padStart 4 "0")))

(defn round1 [x] (/ (js/Math.round (* 10 x)) 10))
(defn round2 [x] (/ (js/Math.round (* 100 x)) 100))
(defn round3 [x] (/ (js/Math.round (* 1000 x)) 1000))

(defn set-inner-html [element value] (set! (.-innerHTML element) value))
(defn set-display [element display]
  (-> element
      (.-style)
      (.-display)
      (set! display)))
(defn set-display-none [element] (set-display element "none"))
(defn set-display-block [element] (set-display element "block"))

(defn http-send [{:keys [url callback method body headers timeout with-credentials?]
                  :or {body nil
                       headers #js {}
                       timeout 0
                       with-credentials? false}}]
  (.send XhrIo url callback method body (clj->js headers) timeout with-credentials?))

(defn http-get [request]
  (http-send (merge request {:method "GET"
                             :body nil})))

(defn http-post [request body]
  (http-send (merge request {:method "POST"
                             :body body})))

(defn http-put [request body]
  (http-send (merge request {:method "PUT"
                             :body body})))

(defn http-delete [request body]
  (http-send (merge request {:method "DELETE"
                             :body body})))

(defn bind-ratom [ratom]
  (fn [event]
    (let [value (-> event .-target .-value)]
      (reset! ratom value))))

(def base-sci-opts
  (let [math-ns (sci/create-ns 'cljs.math)
        math-publics (ns-publics 'cljs.math)
        sci-math-ns (update-vals math-publics #(sci/copy-var* % math-ns))
        combo-ns (sci/create-ns 'clojure.math.combinatorics)
        combo-publics (ns-publics 'clojure.math.combinatorics)
        sci-combo-ns (update-vals combo-publics #(sci/copy-var* % combo-ns))
        stats-ns (sci/create-ns 'stats)
        stats-publics (ns-publics 'wiki.bc.stats)
        sci-stats-ns (update-vals stats-publics #(sci/copy-var* % stats-ns))]
    {:classes    {'js js/globalThis :allow :all}
     :js-libs {"date-fns" date-fns/module}
     :namespaces {'clojure.core {'println println
                                 'prn prn
                                 'pr-str pr-str
                                 'pprint pprint
                                 'pprint-str (fn [object] (with-out-str (pprint object)))
                                 'parse-long parse-long
                                 'parse-double parse-double
                                 'parse-boolean parse-boolean
                                 'clj->js clj->js
                                 'js->clj js->clj}
                  'http {'get http-get
                         'post http-post
                         'put http-put
                         'delete http-delete}
                  'math sci-math-ns
                  'combo sci-combo-ns
                  'stats sci-stats-ns
                  'util     {'pad2 pad2
                             'pad3 pad3
                             'pad4 pad4
                             'round1 round1
                             'round2 round2
                             'round3 round3
                             'set-inner-html set-inner-html
                             'set-display set-display
                             'set-display-block set-display-block
                             'set-display-none set-display-none
                             'bind-ratom bind-ratom}
                  'r {'atom r/atom
                      'create-class r/create-class}}}))

(defn create-sci-opts [rx-theme state root-element-ref sci-opts-ref]
  (-> base-sci-opts
      (assoc-in [:namespaces 'util 'get-element-by-id] (fn [id] (.querySelector @root-element-ref (str "#" id))))
      (assoc-in [:namespaces 'view] {})
      (assoc-in [:namespaces 'view 'graph] graph)
      (assoc-in [:namespaces 'view 'mermaid] (fn [source] [mermaid-diagram rx-theme source]))
      (assoc-in [:namespaces 'cb] {})
      (assoc-in [:namespaces 'cb 'update-card] (fn [replacements & {:keys [with-eval]
                                                                    :or   {with-eval true}}]
                                                 (let [ace-editor (:editor @state)
                                                       src-value  (.getValue ace-editor)
                                                       src-value' (rewrite-src src-value replacements)]
                                                   (when (not (= src-value src-value'))
                                                     (.setValue ace-editor src-value')
                                                     (swap! state assoc :dirty? true)
                                                     (when with-eval
                                                       (let [result (eval-string src-value' @sci-opts-ref)]
                                                         (swap! state #(conj % {:calc   result
                                                                                :result result}))
                                                         (.focus @root-element-ref)))))))
      (sci/init)))

;; endregion

(defn eval-from-editor [state sci-opts]
  (let [code (.getValue (:editor @state))
        result (eval-string code sci-opts)]
    (swap! state #(conj % {:calc result :result result}))))

(defn eval-on-load [state sci-opts]
  (let [code (:code @state)
        result (eval-string code sci-opts)]
    (swap! state #(conj % {:calc result :result result}))))

(defn toggle-code! [state]
  (swap! state #(conj % {:code-toggle (-> @state :code-toggle not)})))

(def size->editor-max-lines {:small  25
                             :medium 50
                             :large  "Infinity"})

(def ->next-size {:small  :medium
                  :medium :large
                  :large  :small})

(defn resize-editor! [db state]
  (let [editor (:editor @state)
        next-size (->> (:code-editor-size @state)
                       (get ->next-size))
        editor-max-lines (get size->editor-max-lines next-size)
        editor-options (assoc ace/default-ace-options :maxLines editor-max-lines)
        theme (ace/pick-ace-theme db)]
    (swap! state assoc :code-editor-size next-size)
    (ace/configure-ace-instance! editor ace/ace-mode-clojure theme editor-options)))

(defn toggle-calc! [state]
  (swap! state #(conj % {:calc-toggle (-> @state :calc-toggle not)})))

(defn toggle-result! [state]
  (swap! state #(conj % {:result-toggle (-> @state :result-toggle not)})))

(def layout-transitions {:vertical   :horizontal
                         :horizontal :vertical})

(defn toggle-layout! [state]
  (swap! state update :layout layout-transitions))

(defn format-workspace [state]
  (let [editor (:editor @state)
        code (.getValue editor)
        formatted (format/reformat-string code)]
    (.setValue editor formatted)))

(defn- on-save-clicked [db state]
  (format-workspace state)
  (let [card (-> @state :card)
        new-body (-> @state :editor (.getValue))]
    (cards/replace-async! db card new-body)))

(defn- workspace-editor-on-key-s-press [db local-db e]
  (.preventDefault e)
  (format-workspace local-db)
  ;; a snapshot is read-only: ctrl-s formats but does not save
  (when-not (revision/snapshot? db)
    (let [card (-> @local-db :card)
          new-body (->> @local-db :editor (.getValue))]
      (cards/replace-async! db card new-body))))

(defn- workspace-editor-on-key-down [db local-db e]
  (let [key-code (.-keyCode e)
        control? (.-ctrlKey e)]
    (when (and (= key-code keyboard/key-s-code) control?)
      (workspace-editor-on-key-s-press db local-db e))))

(def default-width-threshold 1400)

(defn- get-default-layout []
  (let [window-width (.-innerWidth js/window)]
    (if (> window-width default-width-threshold)
      :horizontal
      :vertical)))

(defn- theme-tracker [db local-db]
  (ace/set-theme! (:editor @local-db) (ace/pick-ace-theme db)))

(defn- setup-editor [db local-db editor-element-ref]
  (let [editor-element @editor-element-ref
        ace-instance (ace/create-edit editor-element)
        max-lines (->> (:code-editor-size @local-db)
                       (get size->editor-max-lines))
        editor-options (assoc ace/default-ace-options :maxLines max-lines)
        theme (ace/pick-ace-theme db)]
    (ace/configure-ace-instance! ace-instance ace/ace-mode-clojure theme editor-options)
    (swap! local-db assoc :editor ace-instance)))

(defn- destroy-editor [local-db]
  (when-let [editor (:editor @local-db)]
    (.destroy editor)))

(defn workspace [db {:strs [hash source_type source_data] :as card}]
  (let [card-configuration (or (cards/->card-configuration card) {})
        ;; each flag shows or hides one part of the workspace interface
        visibility-buttons-visible? (get card-configuration :visibility-buttons-visibility true)
        workspace-buttons-visible? (get card-configuration :workspace-buttons-visibility true)
        code-heading-visible? (get card-configuration :code-heading-visibility true)
        result-heading-visible? (get card-configuration :result-heading-visibility true)
        raw-heading-visible? (get card-configuration :raw-heading-visibility true)
        local-db (r/atom {:card             card
                          :calc             []
                          :calc-toggle      (get card-configuration :raw-visibility false)
                          :code             source_data
                          :code-editor-size (get card-configuration :editor-size :small)
                          :code-toggle      (get card-configuration :code-visibility true)
                          :dirty?           false
                          :editor           nil
                          :hash             hash
                          :layout           (get card-configuration :layout (get-default-layout))
                          :result           ""
                          :result-toggle    (get card-configuration :result-visibility true)
                          :source_type      source_type
                          :title            (get card-configuration :workspace/title)})

        root-element-ref (clojure.core/atom nil)
        editor-element-ref (clojure.core/atom nil)
        sci-opts-ref (clojure.core/atom nil)
        sci-opts (create-sci-opts (r/cursor db [:theme]) local-db root-element-ref sci-opts-ref)
        track-theme (r/track! (partial theme-tracker db local-db))]

    (reset! sci-opts-ref sci-opts)

    (when (get card-configuration :eval-on-load)
      (eval-on-load local-db sci-opts))

    (reagent.core/create-class

     {:component-did-mount    (fn []
                                (setup-editor db local-db editor-element-ref))
      :component-will-unmount (fn []
                                (destroy-editor local-db)
                                (r/dispose! track-theme))
      :reagent-render         (fn []
                                [:div.workspace {:ref (fn [element] (reset! root-element-ref element))
                                                 :on-key-down     (fn [e] (workspace-editor-on-key-down db local-db e))
                                                 :tab-index -1}
                                 ;; a row is not rendered when everything in the row is hidden
                                 (when (or visibility-buttons-visible?
                                           (:title @local-db))
                                   [:div.workspace-header-container
                                    [:h3 (if-let [title (:title @local-db)] title "")]
                                   (when visibility-buttons-visible?
                                     [:div.workspace-header-button-container
                                      [:div.visibility-buttons
                                       [:button.big-btn.big-btn-left {:class    (when (-> @local-db :code-toggle) "pressed")
                                                                      :on-click (fn [] (toggle-code! local-db))
                                                                      :on-double-click (fn [e] (.stopPropagation e))}
                                        "CODE"]
                                       [:button.big-btn.big-btn-middle {:class    (when (-> @local-db :result-toggle) "pressed")
                                                                        :on-click (fn [] (toggle-result! local-db))
                                                                        :on-double-click (fn [e] (.stopPropagation e))}
                                        "RESULT"]
                                       [:button.big-btn.big-btn-right {:class    (when (-> @local-db :calc-toggle) "pressed")
                                                                       :on-click (fn [] (toggle-calc! local-db))
                                                                       :on-double-click (fn [e] (.stopPropagation e))}
                                        "RAW"]]
   
                                      [:button.rotate-button.big-btn {:on-click (fn [] (toggle-layout! local-db))
                                                                      :on-double-click (fn [e] (.stopPropagation e))}
                                       [:span {:class [:material-symbols-sharp :clickable]} (if (= :vertical (:layout @local-db))
                                                                                              "vertical_split"
                                                                                              "horizontal_split")]]])])
                                 [:div.workspace-section-container {:class (if (= :vertical (:layout @local-db))
                                                                             "vertical"
                                                                             "horizontal")}
                                  ;; visibility controlled by style.display instead of 'when because the editor control needs to be initialized when (re)created
                                  [:div.code-section.workspace-padding {:style {:display (->display (-> @local-db :code-toggle))}}
                                   (when (or code-heading-visible?
                                             workspace-buttons-visible?)
                                     [:div.code-section-header-container
                                      (when code-heading-visible?
                                        [:h4 "Code"])
                                      (when workspace-buttons-visible?
                                        [:div.workspace-buttons
                                         [:button.big-btn.big-btn-left.lambda-button {:on-click (fn [] (eval-from-editor local-db sci-opts))
                                                                                      :on-double-click (fn [e] (.stopPropagation e))}
                                          [:span {:class [:material-symbols-sharp :clickable]} "λ"]]
                                         (when-not (revision/snapshot? db)
                                           [:button.big-btn.big-btn-middle {:on-click (fn [] (on-save-clicked db local-db))
                                                                            :on-double-click (fn [e] (.stopPropagation e))}
                                            [:span {:class [:material-symbols-sharp :clickable]} "save"]])
                                         [:button.big-btn.big-btn-right {:on-click (fn [] (format-workspace local-db))
                                                                         :on-double-click (fn [e] (.stopPropagation e))}
                                          [:span {:class [:material-symbols-sharp :clickable]} "format_align_justify"]]
                                         [:button.big-btn {:on-click (fn [] (resize-editor! db local-db))
                                                           :on-double-click (fn [e] (.stopPropagation e))}
                                          [:span {:class [:material-symbols-sharp :clickable]} "expand"]]])])
                                   [:div.workspace-editor {:ref             (fn [element] (reset! editor-element-ref element))
                                                           :on-double-click (fn [e] (.stopPropagation e))}
                                    (str/trim (-> @local-db :code))]]

                                  (when (:result-toggle @local-db)
                                    [:div.result-section {:on-double-click (fn [e] (.stopPropagation e))}
                                     (let [dirty? (and (:dirty? @local-db)
                                                       (not (revision/snapshot? db)))
                                           dirty-save-visible? (and dirty? workspace-buttons-visible?)]
                                       (when (or result-heading-visible?
                                                 dirty-save-visible?)
                                         [:div.result-section-header-container
                                          (when result-heading-visible?
                                            [:h4 {:class (when dirty? "dirty")} "Result"])
                                          (when dirty-save-visible?
                                            [:div.workspace-buttons
                                             [:button.big-btn {:on-click (fn [] (on-save-clicked db local-db))
                                                               :on-double-click (fn [e] (.stopPropagation e))}
                                              [:span {:class [:material-symbols-sharp :clickable]} "save"]]])]))
                                     [:output
                                      (let [result (-> @local-db :result)]
                                        (cond

                                          (number? result)
                                          (str result)

                                          (string? result)
                                          (if (= (first result) \<)
                                            [:div {:dangerouslySetInnerHTML (r/unsafe-html result)}]
                                            result)

                                          (and (vector? result)
                                               (= (first result) :div))
                                          result

                                          (fn? result)
                                          [result]

                                          :else
                                          (str result)))]])]
                                 (when (:calc-toggle @local-db)
                                   [:div.calculated-section
                                    (when raw-heading-visible?
                                      [:h4 "RAW"])
                                    [:pre {:style {:white-space "pre-wrap"}}
                                     (with-out-str (pprint (str (-> @local-db :calc))))]])])})))

(defn workspace-component [{:keys [db card] :as _args}]
  (workspace db (js->clj card)))