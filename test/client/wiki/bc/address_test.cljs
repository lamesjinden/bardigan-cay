(ns wiki.bc.address-test
  (:require [cljs.test :refer (deftest is testing)]
            [wiki.bc.address :as address]))

(defn- card
  ([source]
   {"source_data" source})
  ([id source]
   {"source_data" (str "{:card/id " (pr-str id) "}\n" source)}))

(def ^:private slides
  [(card "one")
   (card "todo" "two")
   (card "three")
   (card "todo" "four")
   (card "42" "five")])

(deftest parse-reads-the-kind-of-address-from-the-text
  (is (nil? (address/parse nil)))
  (is (nil? (address/parse "")))
  (is (= {:position 3} (address/parse "3")))
  (is (= {:position 12} (address/parse "012")))
  (is (= {:id "bardigan-cay-todo"} (address/parse "bardigan-cay-todo")))
  (testing "text that starts with a digit is an id"
    (is (= {:id "3rd"} (address/parse "3rd"))))
  (testing "an encoded fragment"
    (is (= {:id "my card"} (address/parse "my%20card"))))
  (testing "a fragment with a bad escape stays as it is"
    (is (= {:id "100%"} (address/parse "100%")))))

(deftest a-position-names-the-card-at-that-place
  (is (= 0 (address/->index slides {:position 1})))
  (is (= 2 (address/->index slides {:position 3})))
  (testing "a position past the end names the last card"
    (is (= 4 (address/->index slides {:position 99}))))
  (testing "position zero names the first card"
    (is (= 0 (address/->index slides {:position 0})))))

(deftest an-id-names-the-card-that-declares-it
  (is (= 1 (address/->index slides {:id "todo"})))
  (testing "no card declares the id"
    (is (nil? (address/->index slides {:id "missing"}))))
  (testing "an id of only digits is not addressable"
    (is (nil? (address/->index slides {:id "42"})))))

(deftest no-address-and-no-slides-name-no-card
  (is (nil? (address/->index slides nil)))
  (is (nil? (address/->index [] {:position 1})))
  (is (nil? (address/->index [] {:id "todo"}))))

(deftest fragment-is-the-position
  (is (= "1" (address/->fragment 0)))
  (testing "a card with an id gets its position too"
    (is (= "2" (address/->fragment 1)))))

(deftest fragment-and-index-agree
  (doseq [index (range (count slides))]
    (is (= index
           (address/->index slides (address/parse (address/->fragment index)))))))
