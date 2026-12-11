(ns wiki.bc.location
  "Keeps the app in step with the parts of the location that select what a
   page shows: the view (the 'view' query parameter; \"deck\" is
   presentation mode) and the card (the fragment, see wiki.bc.address).

   The app renders the cards from script, so the browser cannot go to a
   fragment itself. The app does that, and follows what a browser does for
   a static page: a fragment is a location in the document; a load with a
   fragment goes there; a fragment change does not load the page again;
   a fragment with no match does nothing; the page view never writes the
   fragment. The deck does write it, because a slide change is navigation.

   Each action in the deck is a step forward in the history: a slide
   change, a link to another page, the return from that page, and the
   exit. Only the Back button of the browser goes back, and it returns to
   the place that the user left.

   A link to another page in a slide starts a new level: the deck of that
   page. Pop returns to the slide that held the link.

   The url is the source of truth. history.state adds only:
   - :scroll-y, on a page entry: its scroll position when a deck started
     from it. The first return to the same page restores it;
   - :deck-trail, on a deck entry: the slides that held the links to the
     levels of its deck, the first level first. Each one is a page and the
     fragment of a slide."
  (:require [cljs.core.async :as a]
            [reagent.core :as r]
            [wiki.bc.address :as address]
            [wiki.bc.card :as cards]
            [wiki.bc.deck :as deck]
            [wiki.bc.events.view :as e-view]
            [wiki.bc.mode :as mode]
            [wiki.bc.navigation :as nav]
            [wiki.bc.revision :as revision]))

;; region location

(defn- location->index
  "The index of the card that the fragment names, nil for no match."
  [db]
  (address/->index (deck/->slides (:cards @db))
                   (address/parse (nav/get-fragment))))

;; endregion

;; region history state

(defn- ->state-map []
  (some-> js/history .-state (js->clj :keywordize-keys true)))

(defn- ->shown-rev
  "The revision of the snapshot that shows, nil for the live page."
  [db]
  (some-> (:revision @db) (revision/->sha)))

(defn- ->page-state [db]
  (or (some-> (->state-map) (select-keys [:page-name :rev]) (not-empty))
      (nav/page-state (:current-page @db) (->shown-rev db))))

(defn- current-url []
  (let [location (.-location js/window)]
    (str (.-pathname location) (.-search location) (.-hash location))))

;; endregion

;; region card position in the page view

(def ^:private scroll-attempts 120)

;; the card list renders one item for each slide. The position tells two
;; cards with the same content apart; the card id holds the page name, so
;; an item of the page that showed before does not match
(defn- index->element [db index]
  (when-let [card (get (deck/->slides (:cards @db)) index)]
    (js/document.querySelector
     (str ".user-card-list-item"
          "[data-card-position=\"" (inc index) "\"]"
          "[data-card-id=\"" (js/CSS.escape (cards/->key card (:current-page @db))) "\"]"))))

;; the scroll waits for the render of a change of the app-db, so the page
;; has its new layout. The card list can render still later (the first
;; load, the exit from the deck), so the scroll also waits for the element
(defn- scroll-to-slide!
  "Scrolls the page view to the card of the slide at `index`."
  [db index]
  (let [submit! (e-view/notify-request-effects)]
    (letfn [(attempt [remaining]
              (if-let [element (index->element db index)]
                (.scrollIntoView element)
                (when (pos? remaining)
                  (js/requestAnimationFrame
                   (fn [] (submit! #(attempt (dec remaining))))))))]
      (r/after-render (fn [] (submit! #(attempt scroll-attempts)))))))

(defn- scroll-to! [scroll-y]
  (let [submit! (e-view/notify-request-effects)]
    (r/after-render (fn [] (submit! #(js/window.scrollTo 0 scroll-y))))))

;; endregion

;; region deck entries

(defn- state->trail
  "The trail of a deck entry, nil when the state holds none."
  [state]
  (when (contains? state :deck-trail)
    (mapv (fn [origin] (select-keys origin [:page :fragment]))
          (:deck-trail state))))

(defn- ->slide-fragment
  "The fragment for the current slide. A fragment that already names the
   slide stays as it is, so a link by :card/id keeps its form until the
   slide changes; each other slide gets its position."
  [db]
  (let [index (deck/->index db)]
    (if (= index (location->index db))
      (nav/get-fragment)
      (address/->fragment index))))

(defn- ->deck-url [db]
  (nav/location->url {:view     nav/deck-view
                      :fragment (->slide-fragment db)}))

(defn- ->deck-state [page-state trail]
  (assoc page-state :deck-trail (vec trail)))

(defn- write-deck-url!
  "Makes the current entry name the current slide."
  [db]
  (when (deck/presenting? db)
    (let [url (->deck-url db)]
      (when (not= url (current-url))
        (js/history.replaceState (.-state js/history) "" url)))))

;; browsers limit the rate of pushState calls, and some throw past the
;; limit; the slide still changes then, and the next entry is correct
(defn- push-deck-entry!
  "Adds a history entry for the slide that shows."
  [db]
  (try
    (js/history.pushState (clj->js (->deck-state (->page-state db) (deck/->trail db)))
                          ""
                          (->deck-url db))
    (catch :default e
      (js/console.warn "unable to add a history entry for the slide" e))))

(defn- change-slide!
  "Applies `change!` (a slide change of wiki.bc.deck). Each slide change is
   a history entry."
  [db change!]
  (when (deck/presenting? db)
    (let [index-before (deck/->index db)]
      (change! db)
      (when (not= index-before (deck/->index db))
        (e-view/notify-supersede-navigation)
        (push-deck-entry! db)))))

;; endregion

;; region location -> app

(defn- show-page-view!
  "`loaded?` is whether a page load came before.

   A load or a new fragment entry goes to the addressed card. On a
   return to a seen entry of the same page, the browser restores the
   reading position. A position saved at deck entry overrides that
   restoration once, while the card list remounts."
  [db loaded?]
  (let [state (->state-map)
        new-entry? (nil? state)
        index (location->index db)
        scroll-y (:scroll-y state)]
    (cond
      (or new-entry? (nav/get-view))
      ;; marks the entry as seen, and removes a view that is not available
      (nav/replace-state (->page-state db)
                         (nav/location->url {:view     nil
                                             :fragment (nav/get-fragment)}))

      (some? scroll-y)
      (nav/replace-state (dissoc state :scroll-y) (current-url)))
    (deck/leave! db)
    (cond
      (and (not loaded?) (some? scroll-y))
      (scroll-to! scroll-y)

      (and (some? index) (or loaded? new-entry?))
      (scroll-to-slide! db index))))

(defn- show-deck!
  "A deck entry that the app pushed holds its trail. Two entries do not:
   the entry of a deep link, where a presentation starts, and an entry that
   the browser made for a fragment change in the deck, which has the trail
   of the deck that shows."
  [db]
  (let [state (->state-map)
        trail (or (state->trail state)
                  (if (nil? state)
                    (deck/->trail db)
                    []))]
    (deck/enter! db (or (location->index db) 0) trail)
    (when (nil? (state->trail state))
      (nav/replace-state (->deck-state (->page-state db) trail) (current-url))))
  ;; a deck url always names its slide
  (write-deck-url! db))

(defn- on-declined! [outcome$ repair!]
  (let [submit! (e-view/notify-request-effects)]
    (a/take! outcome$ (fn [answer]
                        (when (= :declined answer)
                          (submit! repair!))))))

;; the card list unmounts when the deck starts, so open card editors first
;; need the confirmation that navigation uses. After a declined
;; confirmation, the page view stays as it is, and the entry becomes a page
;; view entry, so the url and the view agree
(defn- confirm-and-show-deck! [db]
  (let [permission$ (e-view/<notify-discard :all
                      (fn []
                        (if (deck/available? db)
                          (show-deck! db)
                          (show-page-view! db false))))]
    (on-declined! permission$
                  #(nav/replace-state (->page-state db)
                                      (nav/location->url {:view nil :fragment nil})))))

(defn- apply!
  "Shows what the location selects. `loaded?` is whether a page load came
   before; a loaded page has no open editors."
  [db loaded?]
  (cond
    (not (and (nav/get-view) (deck/available? db)))
    (show-page-view! db loaded?)

    (or loaded? (deck/presenting? db))
    (show-deck! db)

    :else
    (confirm-and-show-deck! db)))

(defn- same-page?
  "Whether the history entry with `state` names the page that the page
   view or the deck shows now, at the same revision (the live page, or the
   same snapshot); such an entry needs no page load. A revision that the
   entry names in another form than the full sha counts as different, and
   the page loads."
  [db state]
  (and (mode/viewing? db)
       (nil? (some-> state (aget "mode")))
       (= (->shown-rev db) (nav/popstate->rev state))
       (= (:current-page @db) (nav/popstate->page-name db state))))

;; the browser moves to the entry before the app can ask about open
;; editors. When the user keeps the editors, the page that shows stays, and
;; the entry becomes an entry of that page, so the url and the view agree.
;; The entry that the user wanted is lost; the same holds for a declined
;; deck on the same page (see confirm-and-show-deck!)
(defn- keep-shown-page! [db]
  (let [page-name (:current-page @db)
        rev (->shown-rev db)]
    (nav/replace-state (nav/page-state page-name rev)
                       (nav/page-name->url page-name rev))))

;; The browser has already traversed to this entry. Supersede the previous
;; request even when the new entry needs neither a fetch nor a dialog.
(defn- on-pop-state [db state]
  (if (same-page? db state)
    (do
      (e-view/notify-supersede-navigation)
      (apply! db false))
    (on-declined! (nav/<pop-state! db state #(apply! db true))
                  #(keep-shown-page! db))))

;; endregion

;; region public api

(defn- <start-deck!
  "Starts presentation mode at the slide at `index`."
  [db index]
  (let [page (:current-page @db)
        available? #(and (= page (:current-page @db))
                         (deck/available? db)
                         (not (deck/presenting? db)))]
    (nav/<enter-view! available?
                      (fn []
                        (nav/replace-state (assoc (->page-state db) :scroll-y js/window.scrollY)
                                           (current-url))
                        (deck/enter! db index [])
                        (push-deck-entry! db)))))

(defn <present!
  "Starts presentation mode at the first slide. A fragment of the page view
   url does not select the start: it names where a link led, and the user
   can be at a different card now."
  [db]
  (<start-deck! db 0))

(defn <present-from!
  "Starts presentation mode at the slide of `card`. The deck is the deck of
   the page that shows, also for a card that the page transcludes."
  [db card]
  (when-let [index (deck/card->index db card)]
    (<start-deck! db index)))

(defn next! [db]
  (change-slide! db deck/next!))

(defn previous! [db]
  (change-slide! db deck/previous!))

(defn first! [db]
  (change-slide! db deck/first!))

(defn last! [db]
  (change-slide! db deck/last!))

;; region links in a slide

(defn- go-to-card!
  "A link to a card of the page that shows stays in the level."
  [db fragment]
  (let [slides (deck/->slides (:cards @db))
        index (if (some? fragment)
                (address/->index slides (address/parse fragment))
                0)]
    (when (some? index)
      (change-slide! db (fn [db] (deck/go-to! db index))))))

(defn- <show-level!
  "Loads `page-name` and shows its deck at the card that `fragment` names,
   or at the first slide, with `trail` as the levels below it. The step is
   a history entry. A page with no slides ends the presentation at that
   page."
  [db page-name fragment trail]
  ;; the entry that the app leaves must name its last slide
  (write-deck-url! db)
  (nav/<load! db page-name
              (fn []
                (let [slides (deck/->slides (:cards @db))
                      index (address/->index slides (address/parse fragment))]
                  (deck/enter! db (or index 0) trail)
                  (if (deck/presenting? db)
                    (js/history.pushState
                     (clj->js (->deck-state (nav/page-state page-name nil) trail))
                     ""
                     (nav/deck-url page-name (if (some? index)
                                               fragment
                                               (address/->fragment (deck/->index db)))))
                    (nav/navigate-to page-name))))))

(defn- <enter-level!
  "A link to another page starts a new level: the deck of that page. The
   trail gets the slide that holds the link."
  [db page-name fragment]
  (<show-level! db page-name fragment (conj (deck/->trail db)
                                            {:page     (:current-page @db)
                                             :fragment (->slide-fragment db)})))

(defn pop-level!
  "Returns to the slide that held the link to this deck. It is a step
   forward in the history, as each action in the deck is, so Back returns
   to the slide that the user left. It does nothing in a deck of the first
   level."
  [db]
  (when (deck/presenting? db)
    (let [trail (deck/->trail db)]
      (when-let [{:keys [page fragment]} (peek trail)]
        (<show-level! db page fragment (pop trail))))))

(defn follow-slide-link!
  "Acts on a click on the link `anchor` in a slide. Only a wiki link is an
   action of the deck: a link to another page starts a new level, and a
   link to a card of the page that shows stays in the level. Each other
   link opens in a new tab, so the presentation stays; the page view lets
   the browser follow such a link too. With a modifier key or another
   mouse button, the browser opens the link itself."
  [db e anchor]
  (when-not (or (.-ctrlKey e) (.-metaKey e) (.-shiftKey e) (.-altKey e)
                (not= 0 (.-button e)))
    (let [wiki-link? (.contains (.-classList anchor) "wikilink")
          ;; a link to a card of the same page names no page
          page-name (or (.getAttribute anchor "data") (:current-page @db))
          fragment (some-> (.getAttribute anchor "data-card") (js/encodeURIComponent))
          href (.getAttribute anchor "href")]
      (.preventDefault e)
      (.stopPropagation e)
      (cond
        (and (not wiki-link?) (some? href))
        (js/window.open href "_blank" "noopener")

        (not wiki-link?)
        nil

        (= page-name (:current-page @db))
        (go-to-card! db fragment)

        :else
        (<enter-level! db page-name fragment)))))

;; endregion

(defn exit!
  "Ends presentation mode at this place: the page view of the current page,
   with the card of the current slide in view. Exit is a step forward in
   the history, so Back returns to the slide that the user left.

   The url of the page view has no fragment. The page view does not keep a
   fragment up to date while the user scrolls, so a fragment from the exit
   would soon name a card that the user is no longer at."
  [db]
  (when (deck/presenting? db)
    (let [index (when (deck/->current-slide db)
                  (deck/->index db))]
      (e-view/notify-supersede-navigation)
      (js/history.pushState (clj->js (->page-state db))
                            ""
                            (nav/location->url {:view     nil
                                                :fragment nil}))
      (deck/leave! db)
      (when index
        (scroll-to-slide! db index)))))

;; the browser makes the history entry for a fragment change, and the
;; popstate listener goes to the card. A fragment that the location already
;; has changes nothing, so the app goes to the card itself, as a browser
;; does for a second click on the same link
(defn- go-to-fragment! [db fragment]
  (let [encoded-fragment (js/encodeURIComponent fragment)]
    (e-view/notify-supersede-navigation)
    (if (= encoded-fragment (nav/get-fragment))
      (apply! db true)
      (set! (.-hash (.-location js/window)) encoded-fragment))))

(defn follow-card-link!
  "Goes to the card that `fragment` names on the page that shows. With a
   modifier key, the browser opens the link itself."
  [db e fragment]
  (when-not (or (.-ctrlKey e) (.-metaKey e) (.-shiftKey e))
    (.preventDefault e)
    (go-to-fragment! db fragment)))

(defn <follow-link!
  "Goes to the page `page-name` and, when `fragment` names a card of it, to
   that card. `fragment` is the address as the author wrote it. The
   returned channel delivers the outcome of the navigation."
  [db e page-name fragment aux-clicked?]
  (.preventDefault e)
  (cond
    (or (.-ctrlKey e) aux-clicked?)
    (do
      (js/window.open (nav/page-name->url page-name nil fragment))
      (doto (a/promise-chan) (a/put! :open)))

    ;; a card of the page that shows: a fragment change, with no page load
    (and (some? fragment)
         (mode/viewing? db)
         (nil? (:revision @db))
         (= page-name (:current-page @db)))
    (do
      (go-to-fragment! db fragment)
      (doto (a/promise-chan) (a/put! :fragment)))

    :else
    (nav/<load! db page-name
                (fn []
                  (nav/navigate-to page-name nil fragment)
                  (apply! db true)))))

(defn apply-initial!
  "Shows what the location of the first load selects."
  [db]
  (apply! db true))

(defn hook! [db]
  (js/window.addEventListener "popstate" (fn [e]
                                           (on-pop-state db (.-state e)))))

;; endregion
