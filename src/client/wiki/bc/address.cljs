(ns wiki.bc.address
  "Card addresses: the fragment of a url names a card of the page, with the
   same meaning in each view.

   An address of only digits is a position: 1 is the first card. A position
   is not an identity; a reorder of the cards changes what it names. Each
   other address is an identity: the :card/id that the card declares.

   Positions count the cards that show: the page's cards in order, blank
   cards removed (see wiki.bc.deck/->slides)."
  (:require [clojure.string :as str]
            [wiki.bc.card :as cards]))

(defn- decode [fragment]
  (try
    (js/decodeURIComponent fragment)
    (catch :default _e
      fragment)))

(defn- position-text? [text]
  (some? (re-matches #"\d+" text)))

(defn parse
  "The address that `fragment` (without the '#') holds: {:position n},
   {:id text}, or nil for no fragment."
  [fragment]
  (let [text (some-> fragment decode)]
    (cond
      (str/blank? text) nil
      (position-text? text) {:position (js/parseInt text 10)}
      :else {:id text})))

(defn- ->id
  "The :card/id of `card` as address text, nil when the card declares no
   id or declares one that an address cannot hold."
  [card]
  (let [id (some-> (cards/->card-id card) str)]
    (when-not (or (str/blank? id)
                  (position-text? id))
      id)))

(defn- id->index [slides id]
  (->> slides
       (keep-indexed (fn [index card]
                       (when (= id (->id card))
                         index)))
       (first)))

(defn ->index
  "The zero-based index in `slides` of the card that `address` names, nil
   when it names no card. A position past the end names the last card; of
   two cards with the same id, the address names the first."
  [slides address]
  (let [{:keys [position id]} address]
    (cond
      (empty? slides) nil
      position (-> (dec position)
                   (min (dec (count slides)))
                   (max 0))
      id (id->index slides id)
      :else nil)))

(defn ->fragment
  "The fragment (without the '#') that the app writes for the card at
   `index`: its position. The app reads an id, but it does not write one;
   the urls of a walk through the cards then have one form."
  [index]
  (str (inc index)))
