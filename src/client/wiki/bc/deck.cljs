(ns wiki.bc.deck
  "Presentation mode: the cards of the current page shown as a sequence
   of slides. The [:deck] app-db value is nil when presentation mode is
   off; when on, it holds :index, the zero-based position in the slide
   sequence, and :trail, the slides that held the links to the levels of
   this deck, the first level first (empty at the first level). Each one
   is a map with :page and :fragment.

   This namespace holds the state only. The url selects the view and the
   slide; wiki.bc.location keeps the two in step."
  (:require [wiki.bc.mode :as mode]
            [wiki.bc.revision :as revision]
            [wiki.bc.view :as view]))

;; region slide sequence

(defn ->slides
  "The slides of a page: its cards in page order, blank cards removed
   (the card list hides the same cards)."
  [cards]
  (filterv view/not-blank? cards))

(defn clamp-index
  "The index limited to a sequence of slide-count slides. A card save can
   change the number of cards while the presentation shows."
  [index slide-count]
  (-> index
      (min (dec slide-count))
      (max 0)))

(defn step-index
  "The index moved by delta slides. The sequence does not wrap."
  [index delta slide-count]
  (clamp-index (+ index delta) slide-count))

;; endregion

;; region state

(defn presenting? [db]
  (some? (:deck @db)))

(defn ->slide-count [db]
  (count (->slides (:cards @db))))

(defn ->index [db]
  (clamp-index (get-in @db [:deck :index] 0) (->slide-count db)))

(defn ->current-slide [db]
  (get (->slides (:cards @db)) (->index db)))

(defn ->trail [db]
  (get-in @db [:deck :trail] []))

(defn card->index
  "The index of `card` in the slide sequence, nil when it is not a slide."
  [db card]
  (->> (->slides (:cards @db))
       (keep-indexed (fn [index slide]
                       (when (identical? slide card)
                         index)))
       (first)))

(defn first-slide? [db]
  (zero? (->index db)))

(defn last-slide? [db]
  (= (->index db) (dec (->slide-count db))))

(defn available?
  "Whether presentation mode can start: the live page shows its cards,
   and the page has one slide or more."
  [db]
  (and (mode/viewing? db)
       (not (revision/snapshot? db))
       (pos? (->slide-count db))))

;; endregion

;; region slide changes

(defn- go! [db ->new-index]
  (when (presenting? db)
    (let [slide-count (->slide-count db)
          new-index (clamp-index (->new-index (->index db) slide-count) slide-count)]
      (swap! db assoc-in [:deck :index] new-index))))

(defn next! [db]
  (go! db (fn [index slide-count] (step-index index 1 slide-count))))

(defn previous! [db]
  (go! db (fn [index slide-count] (step-index index -1 slide-count))))

(defn go-to! [db index]
  (go! db (fn [_index _slide-count] index)))

(defn first! [db]
  (go! db (fn [_index _slide-count] 0)))

(defn last! [db]
  (go! db (fn [_index slide-count] (dec slide-count))))

;; endregion

;; region entry and exit

(defn enter!
  "Shows the slide at `index`; starts presentation mode when it is off.
   `trail` is the slides that held the links to the levels of this deck."
  ([db index]
   (enter! db index (->trail db)))
  ([db index trail]
   (when (available? db)
     (swap! db assoc :deck {:index (clamp-index index (->slide-count db))
                            :trail (vec trail)}))))

(defn leave! [db]
  (when (presenting? db)
    (swap! db assoc :deck nil)))

;; endregion
