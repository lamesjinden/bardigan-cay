(ns wiki.bc.events.revision
  (:require [cljs.core.async :as a]))

(defonce ^:private loading-revisions$ (a/chan))
(defonce ^:private loading-revisions-mult$ (a/mult loading-revisions$))

(defn <notify-load-revisions
  "Requests the revision list of page-name; the returned promise-chan
   delivers the transport result, or closes when a later request
   supersedes this one."
  [page-name]
  (let [out-chan (a/promise-chan)]
    (a/put! loading-revisions$ {:page-name page-name
                                :out-chan  out-chan})
    out-chan))

(defn create-loading-revisions$
  ([to-chan]
   (a/tap loading-revisions-mult$ to-chan)
   to-chan)
  ([] (create-loading-revisions$ (a/chan))))
