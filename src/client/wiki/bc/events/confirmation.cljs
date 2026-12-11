(ns wiki.bc.events.confirmation
  (:require [cljs.core.async :as a]))

(defonce ^:private confirmation-request$ (a/chan))

;; Keep requests queued until the first dialog subscribes.
(defonce ^:private confirmation-request-mult$ (delay (a/mult confirmation-request$)))

(defn <notify-confirm
  "Returns the answer channel for this dialog. Closing it withdraws the
   request, including one still waiting to be shown."
  []
  (let [out-chan (a/promise-chan)]
    (a/put! confirmation-request$ {:action   :confirmation-requested
                                  :out-chan out-chan})
    out-chan))

(defn create-confirmation-request$
  ([to-chan]
   (a/tap @confirmation-request-mult$ to-chan))
  ([] (create-confirmation-request$ (a/chan))))
