(ns wiki.bc.views.confirmation-dialog
  (:require [cljs.core.async :as a]
            [reagent.core :as r]))

;; what the dialog asks when a request brings no content of its own
(def ^:private unsaved-changes-content
  {:description ["You have unsaved changes."
                 "Do you want to discard them?"]
   :ok-label    "OK"})

(defn confirmation-dialog [confirmation-request$]
  (let [!dialog (clojure.core/atom nil)
        rx-content (r/atom unsaved-changes-content)
        modal-closed$ (a/chan)]

    (a/go-loop []
      (when-let [{answer$ :out-chan content :content} (a/<! confirmation-request$)]
        ;; A queued request may already have been withdrawn.
        (let [[_ port] (a/alts! [answer$] :default nil)]
          (when (= :default port)
            (let [element @!dialog]
              (reset! rx-content (or content unsaved-changes-content))
              (set! (.-returnValue element) "")
              (.showModal element)
              (let [[answer port] (a/alts! [answer$ modal-closed$] :priority true)]
                (if (= port modal-closed$)
                  (a/put! answer$ answer)
                  (do
                    (when (.-open element)
                      (.close element))
                    ;; Drain this dialog's native close event before showing the next.
                    (a/<! modal-closed$)))))))
        (recur)))

    (fn [_confirmation-request$]
      [:dialog#confirmation-dialog {:ref      (fn [element] (reset! !dialog element))
                                    :on-close (fn []
                                                (let [dialog-element @!dialog
                                                      return-value (if (= "default" (.-returnValue dialog-element))
                                                                     :ok
                                                                     :cancel)]
                                                  (a/put! modal-closed$ return-value)))}
       [:form
        (into [:div.dialog-description-container]
              (map (fn [line] [:div line]))
              (:description @rx-content))
        [:div.dialog-actions-container
         [:button.big-btn.big-btn-left {:value       "cancel"
                                        :form-method "dialog"
                                        :on-click    (fn [_] (.close @!dialog))}
          "Cancel"]
         [:button.big-btn.big-btn-right {:value    "default"
                                         :on-click (fn [e]
                                                     (.preventDefault e)
                                                     (.close @!dialog "default"))}
          (:ok-label @rx-content)]]]])))