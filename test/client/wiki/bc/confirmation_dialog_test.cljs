(ns wiki.bc.confirmation-dialog-test
  (:require [cljs.core.async :as a]
            [cljs.test :refer [async deftest is]]
            [wiki.bc.views.confirmation-dialog :refer [confirmation-dialog]]))

(deftest withdrawal-drains-the-native-close-before-showing-the-next-request
  (async done
    (a/go
      (let [requests$ (a/chan 3)
            native$ (a/chan 3)
            render (confirmation-dialog requests$)
            [_ {:keys [ref on-close]}] (render requests$)
            element #js {:showModal #(a/put! native$ :open)
                         :close #(a/put! native$ :close)
                         :open true}
            first$ (a/promise-chan)
            skipped$ (a/promise-chan)
            last$ (a/promise-chan)]
        (ref element)
        (a/>! requests$ {:out-chan first$})
        (is (= :open (first (a/alts! [native$ (a/timeout 1000)]))))
        (a/>! requests$ {:out-chan skipped$})
        (a/>! requests$ {:out-chan last$})
        (a/close! skipped$)
        (a/close! first$)
        (is (= :close (first (a/alts! [native$ (a/timeout 1000)]))))
        ;; A native close arrives later, possibly carrying the value of a
        ;; button that was clicked just as its request was withdrawn.
        (set! (.-returnValue element) "default")
        (on-close)
        (is (= :open (first (a/alts! [native$ (a/timeout 1000)]))))
        (is (nil? (a/poll! last$)))
        (on-close)
        (is (= :cancel (first (a/alts! [last$ (a/timeout 1000)]))))
        (a/close! requests$)
        (done)))))
