(ns wiki.bc.mode)

(defn set-edit-mode! [db]
  (swap! db assoc :mode :editing))

(defn set-view-mode! [db]
  (swap! db assoc :mode :viewing))

;; the transcript and the jobs view replace the page view, so they end
;; presentation mode: the [:deck] value is for the page view only. A jump
;; in the history can go from a deck to one of them in one step
(defn set-transcript-mode! [db]
  (swap! db assoc :mode :transcript :deck nil))

(defn set-jobs-mode! [db]
  (swap! db assoc :mode :jobs :deck nil))

(defn editing? [db]
  (= :editing (:mode @db)))

(defn viewing? [db-or-mode]
  (let [value @db-or-mode]
    (or (= :viewing value)
        (= :viewing (:mode value)))))