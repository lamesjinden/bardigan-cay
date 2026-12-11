(ns wiki.bc.views.deck
  (:require [clojure.string :as str]
            [reagent.core :as r]
            [wiki.bc.card :as cards]
            [wiki.bc.deck :as deck]
            [wiki.bc.keyboard :as keyboard]
            [wiki.bc.location :as location]
            [wiki.bc.views.card-list :refer [card->component error-boundary]]))

;; region content size

;; the slide has a fixed width in CSS pixels (see .deck-frame and
;; .deck-slide), and a transform scales it so that it takes the same share
;; of each viewport; a transform, unlike the zoom property, keeps the pointer
;; position correct in Plotly
(def ^:private zoom-reference-width-px 1200)
(def ^:private min-zoom 1)
(def ^:private max-zoom 3)

(defn- ->zoom [viewport-width-px]
  (-> (/ viewport-width-px zoom-reference-width-px)
      (max min-zoom)
      (min max-zoom)))

;; a transform does not change the layout size of the slide, so the frame
;; takes the scaled height and the stage scrolls by that height
(defn- sync-frame-height! [frame slide zoom]
  (when (and frame slide)
    (set! (.. frame -style -height) (str (* zoom (.-offsetHeight slide)) "px"))))

;; Ace computes the pointer position from the layout size unless it knows
;; that a transform applies
(defn- configure-editors! [slide]
  (doseq [element (array-seq (.querySelectorAll slide ".ace_editor"))]
    (when-let [editor (some-> element .-env .-editor)]
      (.setOption (.-renderer editor) "hasCssTransforms" true))))

;; endregion

;; region scroll

(def ^:private scroll-screen-fraction 0.9)
(def ^:private scroll-step-fraction 0.1)

(defn- at-top? [stage]
  (<= (.-scrollTop stage) 1))

(defn- at-bottom? [stage]
  (>= (+ (.-scrollTop stage) (.-clientHeight stage))
      (dec (.-scrollHeight stage))))

(defn- scroll-by! [stage screen-fraction]
  (.scrollBy stage #js {:top      (* screen-fraction (.-clientHeight stage))
                        :behavior "instant"}))

(defn- scroll-screen! [stage direction]
  (scroll-by! stage (* direction scroll-screen-fraction)))

(defn- scroll-step! [stage direction]
  (scroll-by! stage (* direction scroll-step-fraction)))

(defn- scroll-to-top! [stage]
  (set! (.-scrollTop stage) 0))

;; endregion

;; region fullscreen

(defn- fullscreen? []
  (some? js/document.fullscreenElement))

(defn- exit-fullscreen! []
  (when (fullscreen?)
    (-> (.exitFullscreen js/document)
        (.catch (fn [_])))))

(defn- toggle-fullscreen! []
  (if (fullscreen?)
    (exit-fullscreen!)
    (-> (.requestFullscreen js/document.documentElement)
        (.catch (fn [error] (js/console.warn "unable to enter fullscreen" error))))))

;; endregion

;; region keys

;; one key press is one slide change, and one history entry. A held key
;; repeats a scroll, but it does not repeat a slide change
(defn- once [e action]
  (fn []
    (when-not (.-repeat e)
      (action))))

(defn- page-down! [db stage e]
  (if (at-bottom? stage)
    ((once e (fn [] (location/next! db))))
    (scroll-screen! stage 1)))

(defn- page-up! [db stage e]
  (if (at-top? stage)
    ((once e (fn [] (location/previous! db))))
    (scroll-screen! stage -1)))

(defn- ->key-action
  "The action for a key press, or nil when the key has no meaning in
   presentation mode."
  [db stage e]
  (case (.-key e)
    "ArrowRight" (once e (fn [] (location/next! db)))
    "ArrowLeft"  (once e (fn [] (location/previous! db)))
    " "          (if (.-shiftKey e)
                   (fn [] (page-up! db stage e))
                   (fn [] (page-down! db stage e)))
    "PageDown"   (fn [] (page-down! db stage e))
    "PageUp"     (fn [] (page-up! db stage e))
    "ArrowDown"  (fn [] (scroll-step! stage 1))
    "ArrowUp"    (fn [] (scroll-step! stage -1))
    "Home"       (once e (fn [] (location/first! db)))
    "End"        (once e (fn [] (location/last! db)))
    ("f" "F")    (once e toggle-fullscreen!)
    "Escape"     (once e (fn [] (location/exit! db)))
    "Backspace"  (once e (fn [] (location/pop-level! db)))
    nil))

(defn- on-key-down [db !stage e]
  (when-let [stage @!stage]
    (when-not (or (.-ctrlKey e)
                  (.-altKey e)
                  (.-metaKey e)
                  (keyboard/editable-target? (.-target e)))
      (when-let [action (->key-action db stage e)]
        (.preventDefault e)
        (action)))))

;; endregion

;; region links

;; the capture phase takes the click before a card component can act on it.
;; A wiki link is an anchor in card text, and a text element in a network
;; diagram
(defn- on-link-click [db e]
  (when-let [link (.closest (.-target e) ".wikilink, a")]
    (location/follow-slide-link! db e link)))

;; endregion

;; region status

(def ^:private trail-separator " \u2039 ")
(def ^:private trail-ellipsis "\u2026")
(def ^:private max-trail-pages 3)

(defn- ->trail-text
  "The pages of the levels, the page of this deck first and the page where
   the presentation started last; a long trail shows its first pages."
  [pages]
  (let [nearest-first (reverse pages)
        shown (take max-trail-pages nearest-first)]
    (str/join trail-separator
              (if (< (count shown) (count pages))
                (concat shown [trail-ellipsis])
                shown))))

;; the number of the last slide of a deck is bold
(defn- slide-number [db]
  [:div.deck-slide-number
   [:span.deck-slide-current {:class (when (deck/last-slide? db) "last")}
    (inc (deck/->index db))]
   (str " / " (deck/->slide-count db))])

;; the trail always names the page of the deck; in a nested deck, the pages
;; of the levels below follow. It is right-justified, so the page where the
;; presentation started keeps its position
(defn- trail [db]
  [:div.deck-trail (->trail-text (conj (mapv :page (deck/->trail db))
                                       (:current-page @db)))])

;; endregion

(defn deck-view [db]
  (let [!stage (clojure.core/atom nil)
        !frame (clojure.core/atom nil)
        !slide (clojure.core/atom nil)
        !shown-key (clojure.core/atom nil)
        local-db (r/atom {:zoom (->zoom js/window.innerWidth)})
        ;; the position is part of the key: two slides with the same
        ;; content are still two slides
        ->slide-key (fn []
                      (when-let [card (deck/->current-slide db)]
                        (str (cards/->key card (:current-page @db))
                             "#" (deck/->index db))))
        sync-frame! (fn []
                      (sync-frame-height! @!frame @!slide (:zoom @local-db)))
        resize-observer (js/ResizeObserver. (fn [_entries] (sync-frame!)))
        ;; a workspace card adds its editor after the editor module loads
        mutation-observer (js/MutationObserver.
                           (fn [_mutations]
                             (when-let [slide @!slide]
                               (configure-editors! slide))))
        ;; React calls the ref with the element at mount and with nil at
        ;; unmount; each slide is a new element
        slide-ref (fn [element]
                    (.disconnect resize-observer)
                    (.disconnect mutation-observer)
                    (reset! !slide element)
                    (when element
                      (.observe resize-observer element)
                      (.observe mutation-observer element #js {:childList true
                                                               :subtree   true})
                      (configure-editors! element)
                      (sync-frame!)))
        key-down-handler (fn [e] (on-key-down db !stage e))
        resize-handler (fn [_e]
                         (swap! local-db assoc :zoom (->zoom js/window.innerWidth)))]
    (r/create-class
     {:display-name "DeckView"

      :component-did-mount
      (fn [_]
        (reset! !shown-key (->slide-key))
        ;; a focused control of the page view must not receive the keys
        (when-let [active-element js/document.activeElement]
          (.blur active-element))
        (.addEventListener js/document "keydown" key-down-handler)
        (.addEventListener js/window "resize" resize-handler))

      :component-did-update
      (fn [_]
        (sync-frame!)
        ;; each new slide starts at the top
        (let [slide-key (->slide-key)]
          (when (not= slide-key @!shown-key)
            (reset! !shown-key slide-key)
            (when-let [stage @!stage]
              (scroll-to-top! stage)))))

      :component-will-unmount
      (fn [_]
        (.removeEventListener js/document "keydown" key-down-handler)
        (.removeEventListener js/window "resize" resize-handler)
        (.disconnect resize-observer)
        (.disconnect mutation-observer)
        (exit-fullscreen!))

      :reagent-render
      (fn [db]
        (let [card (deck/->current-slide db)]
          [:div.deck {:style {"--deck-zoom" (:zoom @local-db)}}
           [:div.deck-stage {:ref (fn [element] (reset! !stage element))}
            (when card
              [:div.deck-frame {:ref (fn [element] (reset! !frame element))}
               [:div.card.deck-slide {:key              (->slide-key)
                                      :ref              slide-ref
                                      :on-click-capture (fn [e] (on-link-click db e))}
                [error-boundary
                 [card->component db card]]]])]
           [slide-number db]
           [trail db]]))})))
