(ns wiki.bc.navigation
  (:require [cljs.core.async :as a]
            [clojure.string :as str]
            [wiki.bc.events.view :as e-view]
            [wiki.bc.http :as http]
            [wiki.bc.jobs :as jobs]
            [wiki.bc.mode :as mode]))

;; region load page

(def default-revisions
  "The per-page revision list, closed and not yet loaded, and whether a
   snapshot shows its page source in place of the rendered cards.
   :entries is nil until the list arrives; :loading? and :failed? tell
   how the request for it stands (see wiki.bc.revision)."
  {:open?    false
   :source?  false
   :entries  nil
   :loading? false
   :failed?  false})

(defn- loaded-revisions
  "The [:revisions] value after a page load. A snapshot carries the
   list of its page, so it replaces what is held. The live page carries
   no list: the list of the same page stays as it is (a request in
   flight included), and the list of another page goes."
  [held same-page? snapshot? served-entries]
  (cond
    snapshot?
    (assoc default-revisions
           :open? (boolean (and same-page? (:open? held)))
           :source? (boolean (and same-page? (:source? held)))
           :entries (vec served-entries))

    same-page?
    (assoc held :source? false)

    :else
    default-revisions))

(defn load-page!
  "Loads a page response body into the app-db.

   :revision is the commit (string-keyed, as served) the loaded page is
   a read-only snapshot of, nil for the live page; :revisions holds
   the page's commits, which a snapshot brings with it and the live
   page leaves to a request of their own (see loaded-revisions) -- an
   open list stays open while the page stays the same (stepping between
   its revisions) and closes on leaving the page, and likewise the
   source view stays on from snapshot to snapshot;
   :git-enabled? is whether the server offers revisions at all;
   :version is the version of the :raw body (nil for a page that does
   not exist yet, and for a snapshot), sent back with a page save."
  [db body]
  (let [edn (js->clj body)
        source-page (get edn "source_page")
        server-prepared-page (get edn "server_prepared_page")
        raw (get source-page "body")
        version (get source-page "version")
        page-name (get source-page "page_name")
        cards (get server-prepared-page "cards")
        system-cards (get server-prepared-page "system_cards")
        site-url (get server-prepared-page "site_url")
        wiki-name (get server-prepared-page "wiki_name")
        start-page-name (get server-prepared-page "start_page_name")
        nav-links (get server-prepared-page "nav-links")
        revision (get server-prepared-page "revision")
        revisions (get server-prepared-page "revisions")
        git-enabled? (boolean (get server-prepared-page "git_enabled"))]
    (swap! db (fn [state]
                (let [same-page? (= page-name (:current-page state))]
                  (assoc state
                         :current-page page-name
                         :site-url site-url
                         :wiki-name wiki-name
                         :start-page-name start-page-name
                         :raw raw
                         :version version
                         :cards cards
                         :system-cards system-cards
                         :nav-links nav-links
                         :revision revision
                         :git-enabled? git-enabled?
                         :revisions (loaded-revisions (:revisions state)
                                                      same-page?
                                                      (some? revision)
                                                      revisions)
                         :mode :viewing
                         ;; a page load ends presentation mode
                         :deck nil))))))

(defn- revision-change?
  "Whether going from app-db value before to after moved between
   revisions of one page (entering or leaving a snapshot included),
   rather than to another page or a reload of the live one."
  [before after]
  (and (= (:current-page before) (:current-page after))
       (or (some? (:revision before))
           (some? (:revision after)))))

;; a new page starts at the top; another revision of the same page keeps
;; the scroll position, so the reader can compare revisions in place
(defn- load-page-response [db response on-loaded]
  (let [body (js/JSON.parse (:body response))
        before @db]
    (load-page! db body)
    ;; Record the destination while the outgoing page is still at its
    ;; reading position. The browser can then restore it on traversal.
    (on-loaded)
    (when-not (revision-change? before @db)
      (js/window.scroll 0 0))))

(defn <get-init []
  (a/go
    (when-let [result (a/<! (http/<http-get "/api/init"))]
      (let [{body-text :body} result
            body (.parse js/JSON body-text)]
        body))))

(defn- <load-page! [db page-name rev on-loaded]
  (e-view/<notify-load-page
   page-name rev
   (fn [response]
     (load-page-response db response
       (fn []
         (swap! db update :page-load (fnil inc 0))
         (when on-loaded (on-loaded)))))))

(defn <reload-page! [db]
  (<load-page! db (:current-page @db) nil nil))

(defn <load!
  "Loads the live page `page-name` and makes no history entry; the caller
   records the navigation. See <load-page! for `on-loaded`."
  [db page-name on-loaded]
  (<load-page! db page-name nil on-loaded))

(defn- rev-query [rev]
  (when rev
    (str "?rev=" (js/encodeURIComponent rev))))

(defn- fragment-suffix [fragment]
  (when fragment
    (str "#" (js/encodeURIComponent fragment))))

(defn page-name->url
  "The url of a page; `fragment` is the address of a card on it, as the
   author wrote it."
  ([page-name]
   (page-name->url page-name nil))
  ([page-name rev]
   (page-name->url page-name rev nil))
  ([page-name rev fragment]
   (if (= "/" page-name)
     (str "/" (fragment-suffix fragment))
     (str "/pages/" page-name (rev-query rev) (fragment-suffix fragment)))))

(defn page-state [page-name rev]
  (cond-> {:page-name page-name}
    rev (assoc :rev rev)))

;; a url with no change of the location ("" too) resolves to the location
(defn- current-location? [url]
  (let [href (-> js/window .-location .-href)]
    (= href (.-href (js/URL. url href)))))

(def ^:private scroll-y-key "scroll-y")

(defn push-state
  "Adds a history entry, unless the current entry already is that entry:
   the same state and the same url. The state alone does not tell: it does
   not hold the fragment, so two urls of one page have equal states. The
   saved scroll position is not part of the comparison."
  ([state-map url]
   (let [state-map-js (clj->js state-map)
         history-state-js (.-state js/history)]
     (when-not (and (some? history-state-js)
                    (= (dissoc (js->clj history-state-js) scroll-y-key)
                       (dissoc (js->clj state-map-js) scroll-y-key))
                    (current-location? url))
       (js/history.pushState state-map-js "" url))))
  ([state-map]
   (push-state state-map "")))

(defn <enter-view!
  "Asks to discard open edits. An accepted view change cancels a pending
   page load immediately before activation. Returns true on entry."
  ([activate!]
   (<enter-view! (constantly true) activate!))
  ([available? activate!]
   (let [result$ (e-view/<notify-enter-view available? activate!)]
     (a/go (when (= :ok (a/<! result$)) true)))))

(defn <enter-transcript! [db]
  (<enter-view! (fn []
                  (push-state {:mode "transcript"} "/#transcript")
                  (mode/set-transcript-mode! db))))

(defn <enter-jobs! [db]
  (<enter-view! (fn []
                  (push-state {:mode "jobs"} "/#jobs")
                  (jobs/enter-jobs-view! db))))

(defn navigate-to
  ([page-name rev fragment]
   (push-state
    (page-state page-name rev)
    (page-name->url page-name rev fragment)))
  ([page-name rev]
   (navigate-to page-name rev nil))
  ([page-name]
   (navigate-to page-name nil)))

(defn- <navigate-to! [db page-name rev fragment]
  (<load-page! db page-name rev (fn [] (navigate-to page-name rev fragment))))

;; the live page -- links always lead to the present, even from a snapshot.
;; The url gets `fragment`, the address of a card; wiki.bc.location goes to
;; that card
(defn <navigate!
  ([db page-name]
   (<navigate! db page-name nil))
  ([db page-name fragment]
   (<navigate-to! db page-name nil fragment)))

;; the read-only snapshot of page-name as committed at rev
(defn <navigate-revision! [db page-name rev]
  (<navigate-to! db page-name rev nil))

(defn <on-link-clicked [db e target aux-clicked?]
  (.preventDefault e)
  (cond
    (or (.-ctrlKey e) aux-clicked?)
    (do
      (js/window.open (page-name->url target))
      (doto (a/promise-chan) (a/put! :open)))

    :else
    (<navigate! db target)))

;; endregion

;; region history

(defn- get-pathname [] (-> js/window .-location .-pathname))

(defn- get-rev []
  (-> (js/URLSearchParams. (-> js/window .-location .-search))
      (.get "rev")))

(defn- pathname->url
  ([pathname]
   (let [url (if (= "/" pathname)
               "/"
               (let [split (str/split pathname #"/")]
                 (str "/pages/" (last split))))]
     url))
  ([] (pathname->url (get-pathname))))

(defn- pathname->page-name
  ([pathname]
   (let [page-name (if (= "/" pathname)
                     "/"
                     (let [split (str/split pathname #"/")]
                       (last split)))]
     page-name))
  ([] (pathname->page-name (get-pathname))))

(defn- pathname->decoded-page-name []
  (let [page-name (pathname->page-name)]
    (try
      (js/decodeURIComponent page-name)
      (catch :default _e
        page-name))))

;; an entry that the browser makes for a fragment change has no state; the
;; page name then comes from the location
(defn popstate->page-name [db popstate]
  (let [page-name (or (some-> popstate (aget "page-name"))
                      (pathname->decoded-page-name))
        page-name (if (or (= "/" page-name) (= "index.html" page-name))
                    (:start-page-name @db)
                    page-name)]
    page-name))

(defn popstate->rev [popstate]
  (or (some-> popstate (aget "rev"))
      (get-rev)))

(defn- popstate->mode [popstate]
  (some-> popstate (aget "mode")))

(defn replace-state
  ([state-map url]
   (js/history.replaceState (clj->js state-map) "" url))
  ([state-map]
   (replace-state state-map "")))

;; note - push-state resides above

(defn <pop-state!
  "Shows what the history entry with `state` names: the transcript, the
   jobs view, or a page (fetched from the server). The returned channel
   delivers :loaded, :canceled, :declined or :failed for a page, and :mode
   for the transcript and the jobs view. See <load-page! for `on-loaded`
   and the outcomes."
  ([db state]
   (<pop-state! db state nil))
  ([db state on-loaded]
   (if-let [activate! (case (popstate->mode state)
                        "transcript" mode/set-transcript-mode!
                        "jobs" jobs/enter-jobs-view!
                        nil)]
     (do
       (e-view/notify-supersede-navigation)
       (let [permission$ (e-view/<notify-discard :all #(activate! db))]
         (a/go
           (let [answer (a/<! permission$)]
             (if (= :ok answer) :mode answer)))))
     (<load-page! db (popstate->page-name db state) (popstate->rev state) on-loaded))))

;; endregion

;; region public history api

(def deck-view "deck")

(defn get-view
  "The view that the location selects: \"deck\" for presentation mode, nil
   for the page view. An unknown value selects the page view."
  []
  (let [view (-> (js/URLSearchParams. (-> js/window .-location .-search))
                 (.get "view"))]
    (when (= deck-view view)
      view)))

(defn get-fragment
  "The fragment of the location without the '#', nil when it is empty."
  []
  (let [hash (-> js/window .-location .-hash)]
    (when (< 1 (count hash))
      (subs hash 1))))

(defn deck-url
  "The url of the deck of the live page `page-name`, at the slide that
   `fragment` (already encoded) names."
  [page-name fragment]
  (str "/pages/" (js/encodeURIComponent page-name) "?view=" deck-view "#" fragment))

(defn location->url
  "The url of the current location with `view` and `fragment` in place of
   its own; nil removes the part. The path and the revision stay."
  [{:keys [view fragment]}]
  (let [url (js/URL. (-> js/window .-location .-href))
        search-params (.-searchParams url)]
    (if view
      (.set search-params "view" view)
      (.delete search-params "view"))
    (set! (.-hash url) (if fragment
                         (str "#" fragment)
                         ""))
    (str (.-pathname url) (.-search url) (.-hash url))))

;; the view and the fragment stay, because they select what the page shows;
;; the trail of a deck entry survives a reload
(defn replace-state-initial []
  (let [pathname (get-pathname)]
    (if (= "/index.html" pathname)
      (replace-state {:page-name "index.html"} pathname)
      (let [rev (get-rev)
            view (get-view)
            fragment (get-fragment)
            deck-trail (some-> js/history .-state (aget "deck-trail"))
            url (str (pathname->url pathname)
                     (rev-query rev)
                     (when view
                       (str (if rev "&" "?") "view=" view))
                     (when fragment
                       (str "#" fragment)))
            ;; the state holds the page name as the app knows it, not as
            ;; the url encodes it
            page-name (pathname->decoded-page-name)]
        (replace-state (cond-> (page-state page-name rev)
                         (and view (some? deck-trail)) (assoc :deck-trail deck-trail))
                       url)))))

;; endregion
