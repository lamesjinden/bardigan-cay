(ns wiki.bc.view
  (:require [clojure.string :as str]
            [markdown.core :as md]
            [wiki.bc.common :refer [double-comma-table
                                   double-bracket-links]]))

(defn string->html [s]
  (-> s
      (double-comma-table)
      (md/md->html)
      (double-bracket-links)))

(defn card->html [card]
  (-> (get card "server_prepared_data")
      (string->html)))

(defn not-blank? [card]
  (not= "" (str/trim (get card "source_data"))))

(defn ->occurrence-keys
  "A key for each of `keys` that is unique in the sequence: a key stays as
   it is at its first occurrence, and each later occurrence gets its
   number. Two cards with the same content have the same key (their hash),
   and a list needs a different key for each item."
  [keys]
  (loop [remaining keys
         seen {}
         result []]
    (if (empty? remaining)
      result
      (let [key (first remaining)
            occurrence (inc (get seen key 0))]
        (recur (rest remaining)
               (assoc seen key occurrence)
               (conj result (if (= 1 occurrence)
                              key
                              (str key "#" occurrence))))))))

(defn send-to-clipboard [s]
  (-> (js/Promise.resolve (.writeText js/navigator.clipboard s))
      (.then (fn [_] (js/console.log (str "Text copied to clipboard " s))))
      (.catch (fn [error] (js/console.error "Failed to copy text:", error)))))

(defn ->display
  ([x display]
   (if x display :none))
  ([x] (->display x :block)))