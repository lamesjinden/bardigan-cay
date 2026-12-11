(ns wiki.bc.common
  (:require [clojure.string :as string]))

;; region Rendering / special Markup

;; A wiki link names a page, a card, or both, and can give its own text:
;;
;;   [[Page]]  [[Page#card]]  [[#card]]  [[Page|text]]  [[Page#card|text]]
;;
;; The part after the '#' is a card address (see wiki.bc.address on the
;; client): digits are a position, other text is a :card/id. A link with no
;; page names a card on the page that shows the link.
(def wiki-link-pattern
  #"\[\[([\w\s-:]*?)(?:#([\w\s\-:\.]+?))?(?:\|([\w\s\-:\.]+?))?\]\]")

(defn parse-wiki-link
  "The parts of one match of wiki-link-pattern: {:page :address :text},
   each nil when the link does not give it. nil when the brackets name
   neither a page nor a card."
  [[_whole page address text]]
  (let [page (not-empty page)
        address (not-empty address)]
    (when (or page address)
      {:page    page
       :address address
       :text    (not-empty text)})))

(defn wiki-link->default-text
  "The text of a link that gives none: what the author wrote in the
   brackets. A link to a card on the same page thus starts with '#'."
  [{:keys [page address]}]
  (str page (when address (str "#" address))))

(defn wiki-link-pages
  "The pages that the wiki links in `text` name, in order, one for each
   link. A link to a card on the same page names no page. The matcher is
   the one that renders the links, so text that does not render as a link
   names no page."
  [text]
  (->> (re-seq wiki-link-pattern text)
       (keep (comp :page parse-wiki-link))))

;; a link to a card on the same page moves in the page, and a link to a
;; page leaves it; the 'cardlink' class lets the two look different
(defn- wiki-link->html [match]
  (if-let [{:keys [page address text] :as link} (parse-wiki-link match)]
    (let [text (or text (wiki-link->default-text link))]
      (cond
        (nil? page)
        (str "<a class='wikilink cardlink' data-card='" address "' href='#" address "'>" text "</a>")

        (nil? address)
        (str "<a class='wikilink' data='" page "' href='/pages/" page "'>" text "</a>")

        :else
        (str "<a class='wikilink' data='" page "' data-card='" address
             "' href='/pages/" page "#" address "'>" text "</a>")))
    (first match)))

(defn double-bracket-links [text]
  (string/replace text wiki-link-pattern wiki-link->html))

(defn tag [t s] (str "<" t ">" s "</" t ">"))
(defn td [s] (tag "td" s))
(defn tr [s] (tag "tr" s))
(defn th [s] (tag "th" s))

(defn double-comma-table [raw]
  (loop [lines (string/split-lines raw)
         in-table false
         build []]
    (if (empty? lines)
      (if in-table
        (str (string/join "\n" build)
             "\n</table></div>")
        (string/join "\n" build))
      (let [line (first lines)]
        (if (string/includes? line ",,")
          (let [items (string/split line #",,")
                row (tr (apply str (for [i items] (td i))))]
            (if in-table
              (recur (rest lines) true (conj build row))
              (recur (rest lines) true (conj build "<div class=\"embed_div\"><table class='double-comma-table'>" row))))
          (if in-table
            (recur (rest lines) false (conj build "</table></div>" line))
            (recur (rest lines) false (conj build line))))))))

;; endregion

;; region BOILERPLATE

(defn embed-boilerplate [type]
  (condp = type
    :markdown
    "
----
"

    :youtube
    "
----
{:card/type :embed
 :type :youtube
 :url \"URL GOES HERE\"
 :title \"\"
 :caption \"\"}
"

    :vimeo
    "
----
{:card/type :embed
 :type :vimeo
 :url \"URL GOES HERE\"
 :title \"\"
 :caption \"\"}
"

    :media-img
    "
----
{:card/type :embed
 :type :media-img
 :url \"URL GOES HERE\"
 :title \"\"
 :caption \"\"}
"

    :img
    "
----
{:card/type :embed
 :type :img
 :url \"URL GOES HERE\"
 :title \"\"
 :caption \"\"}
"

    :soundcloud
    "
----
{:card/type :embed
 :type :soundcloud
 :url \"URL GOES HERE\"
 :title \"\"
 :caption \"\"}
"

    :bandcamp
    "
----
{:card/type :embed
 :type :bandcamp
 :id IDHERE
 :url \"URL GOES HERE\"
 :description \"DESCRIPTION GOES HERE\"
 :title \"\"
 :caption \"\"}
"

    :twitter
    "
----
{:card/type :embed
 :type :twitter
 :url \"URL GOES HERE\"
 :title \"\"
 :caption \"\"}
"

    :mastodon
    "
----
{:card/type :embed
 :type :mastodon
 :url \"URL GOES HERE\"
 :title \"\"
 :caption \"\"}
"

    :codepen
    "
----
{:card/type :embed
 :type :codepen
 :url \"URL GOES HERE\"
 :title \"\"
 :caption \"\"}
"

    :rss
    "
----
{:card/type :embed
 :type :rss
 :url \"URL GOES HERE\"
 :caption \"\"
 :title \"\"}
"

    :oembed
    "
----
{:card/type :embed
 :type :oembed
 :url \"URL GOES HERE\"
 :api \"API ENDPOINT
 :title \"\"
 :caption \"\"}
"

    (str "
----

NO BOILERPLATE FOR EMBED TYPE " type
         "
----
")))

;; endregion