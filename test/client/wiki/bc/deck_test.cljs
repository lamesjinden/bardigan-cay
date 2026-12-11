(ns wiki.bc.deck-test
  (:require [cljs.test :refer (deftest is testing)]
            [wiki.bc.deck :as deck]
            [wiki.bc.mode :as mode]))

(defn- card [source]
  {"source_data" source})

(defn- ->db [cards deck-state]
  (atom {:mode   :viewing
         :cards  cards
         :deck   deck-state}))

(deftest slides-are-the-cards-in-page-order-without-blank-cards
  (let [cards [(card "one") (card "  \n") (card "two") (card "")]]
    (is (= [(card "one") (card "two")]
           (deck/->slides cards)))))

(deftest slides-of-a-page-without-cards-are-empty
  (is (= [] (deck/->slides [])))
  (is (= [] (deck/->slides nil))))

(deftest clamp-index-limits-the-index-to-the-sequence
  (is (= 0 (deck/clamp-index -1 3)))
  (is (= 1 (deck/clamp-index 1 3)))
  (is (= 2 (deck/clamp-index 5 3)))
  (testing "an empty sequence"
    (is (= 0 (deck/clamp-index 0 0)))))

(deftest step-index-does-not-wrap
  (is (= 1 (deck/step-index 0 1 3)))
  (is (= 2 (deck/step-index 2 1 3)))
  (is (= 0 (deck/step-index 0 -1 3))))

(deftest slide-changes-stay-in-the-sequence
  (let [db (->db [(card "one") (card "") (card "two") (card "three")]
                 {:index 0})]
    (deck/previous! db)
    (is (= 0 (deck/->index db)))
    (is (deck/first-slide? db))
    (deck/next! db)
    (is (= (card "two") (deck/->current-slide db)))
    (deck/last! db)
    (is (= 2 (deck/->index db)))
    (is (deck/last-slide? db))
    (deck/next! db)
    (is (= 2 (deck/->index db)))
    (deck/first! db)
    (is (= 0 (deck/->index db)))))

(deftest slide-changes-do-nothing-when-not-presenting
  (let [db (->db [(card "one") (card "two")] nil)]
    (deck/next! db)
    (is (nil? (:deck @db)))))

(deftest current-slide-survives-a-shorter-sequence
  (let [db (->db [(card "one") (card "two")] {:index 5})]
    (is (= 1 (deck/->index db)))
    (is (= (card "two") (deck/->current-slide db)))))

(deftest availability
  (testing "a live page with a slide"
    (is (deck/available? (->db [(card "one")] nil))))
  (testing "a page without slides"
    (is (not (deck/available? (->db [(card " ")] nil)))))
  (testing "a snapshot page"
    (let [db (->db [(card "one")] nil)]
      (swap! db assoc :revision {"sha" "abc"})
      (is (not (deck/available? db)))))
  (testing "a mode other than viewing"
    (let [db (->db [(card "one")] nil)]
      (swap! db assoc :mode :editing)
      (is (not (deck/available? db))))))

(deftest enter-shows-a-slide-and-leave-ends-presentation-mode
  (let [db (->db [(card "one") (card "two")] nil)]
    (deck/enter! db 1)
    (is (deck/presenting? db))
    (is (= 1 (deck/->index db)))
    (testing "an index past the end"
      (deck/enter! db 7)
      (is (= 1 (deck/->index db))))
    (deck/leave! db)
    (is (not (deck/presenting? db)))))

(deftest enter-does-nothing-when-the-deck-is-not-available
  (let [db (->db [(card " ")] nil)]
    (deck/enter! db 0)
    (is (not (deck/presenting? db)))))

(deftest go-to-shows-a-slide-in-the-sequence
  (let [db (->db [(card "one") (card "two") (card "three")] {:index 0})]
    (deck/go-to! db 2)
    (is (= 2 (deck/->index db)))
    (testing "an index past the end"
      (deck/go-to! db 9)
      (is (= 2 (deck/->index db))))))

(deftest the-trail-is-the-slides-that-held-the-links
  (let [db (->db [(card "one") (card "two")] nil)]
    (testing "a deck of the first level has an empty trail"
      (deck/enter! db 0 [])
      (is (= [] (deck/->trail db))))
    (testing "a slide change keeps the trail"
      (deck/enter! db 0 [{:page "Start" :fragment "3"} {:page "Middle" :fragment "todo"}])
      (deck/next! db)
      (is (= [{:page "Start" :fragment "3"} {:page "Middle" :fragment "todo"}]
             (deck/->trail db))))
    (testing "enter with no trail keeps the trail"
      (deck/enter! db 0)
      (is (= [{:page "Start" :fragment "3"} {:page "Middle" :fragment "todo"}]
             (deck/->trail db))))))

(deftest card->index-finds-a-card-in-the-slide-sequence
  (let [one (card "one")
        blank (card "  ")
        two (card "two")
        db (->db [one blank two] nil)]
    (is (= 0 (deck/card->index db one)))
    (testing "blank cards are not slides, so the index counts without them"
      (is (= 1 (deck/card->index db two)))
      (is (nil? (deck/card->index db blank))))
    (testing "a card that is not on the page"
      (is (nil? (deck/card->index db (card "other")))))))

(deftest the-transcript-and-the-jobs-view-end-presentation-mode
  (let [db (->db [(card "one") (card "two")] nil)]
    (deck/enter! db 1)
    (mode/set-transcript-mode! db)
    (is (not (deck/presenting? db)))
    (mode/set-view-mode! db)
    (testing "the return to the page view does not start the deck again"
      (is (not (deck/presenting? db))))
    (deck/enter! db 1)
    (mode/set-jobs-mode! db)
    (is (not (deck/presenting? db)))))
