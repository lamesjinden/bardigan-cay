(ns wiki.bc.revision
  "Client-side revision domain: the read-only snapshot a page may be
   viewed at (the [:revision] app-db value, nil for the live page) and
   the per-page revision list under [:revisions]. The entries arrive
   with a snapshot, or on request when the user opens the list on the
   live page. A snapshot shows either the rendered page or, with
   [:revisions :source?] on, its source text as committed."
  (:require [cljs.core.async :as a]
            [wiki.bc.events.revision :as e-revision]
            [wiki.bc.navigation :as nav]))

(defn snapshot?
  "Whether the loaded page is a read-only snapshot at a git revision."
  [db]
  (some? (:revision @db)))

;; revisions are string-keyed maps, as served
(defn ->sha [revision] (get revision "sha"))
(defn ->short-sha [revision] (get revision "short_sha"))
(defn ->author [revision] (get revision "author"))
(defn ->date [revision] (get revision "date"))
(defn ->message [revision] (get revision "message"))
(defn ->head? [revision] (boolean (get revision "head?")))
;; the name the page had at the revision; nil when it was not a page then
(defn ->page-name [revision] (get revision "page_name"))

(defn former-name
  "The name the page had at revision when that differs from page-name,
   what it is called now -- the page has been renamed since; nil
   otherwise."
  [revision page-name]
  (let [name-at (->page-name revision)]
    (when (and (some? name-at)
               (not= name-at page-name))
      name-at)))

(defn position
  "Where revision sits in entries, a page's revisions newest first:
   :number counts from the oldest (1) up to :total, and :older / :newer
   are the neighbouring entries (nil at either end). nil when revision
   is not one of entries -- a commit that did not touch the page."
  [entries revision]
  (let [sha (->sha revision)
        index (first (keep-indexed (fn [i entry]
                                     (when (= sha (->sha entry))
                                       i))
                                   entries))]
    (when index
      (let [total (count entries)]
        {:number (- total index)
         :total  total
         :older  (get entries (inc index))
         :newer  (get entries (dec index))}))))

(defn <view-revision!
  "Navigates to the current page as committed at sha."
  [db sha]
  (nav/<navigate-revision! db (:current-page @db) sha))

(defn <exit-snapshot!
  "Navigates back to the live current page."
  [db]
  (nav/<navigate! db (:current-page @db)))

(defn source?
  "Whether the loaded page is a snapshot showing its source text."
  [db]
  (and (snapshot? db)
       (boolean (get-in @db [:revisions :source?]))))

(defn toggle-source! [db]
  (swap! db update-in [:revisions :source?] not))

(defn list-state
  "What the open revision list shows for revisions, the [:revisions]
   value: :entries or :empty when a list is held (a refresh in flight
   does not hide it), :failed when the request for a first list failed,
   :loading otherwise."
  [{:keys [entries failed?]}]
  (cond
    (seq entries) :entries
    (some? entries) :empty
    failed? :failed
    :else :loading))

(defn- response->entries
  "The entries of a revision list response, nil when the request failed."
  [response]
  (when (:isSuccess response)
    (-> (js/JSON.parse (:body response))
        (js->clj)
        (get "revisions")
        (vec))))

(defn requested
  "revisions with a request for the list in flight."
  [revisions]
  (assoc revisions :loading? true :failed? false))

(defn received
  "revisions after the request ended: with entries when it delivered
   them, else failed -- a list already held then stays."
  [revisions entries]
  (if (some? entries)
    (assoc revisions :entries entries :loading? false :failed? false)
    (assoc revisions :loading? false :failed? true)))

(defn <load-revisions!
  "Requests the revision list of the current page. A response for a
   page the user has left since is dropped, and so is one that a later
   request superseded (its channel closes)."
  [db]
  (let [page-name (:current-page @db)]
    (swap! db update :revisions requested)
    (a/go
      (when-some [response (a/<! (e-revision/<notify-load-revisions page-name))]
        (when (= page-name (:current-page @db))
          (swap! db update :revisions received (response->entries response)))))))

(defn toggle-revision-list!
  "Opens or closes the revision list. Each opening requests the list
   again, so the list follows new commits."
  [db]
  (let [open? (not (get-in @db [:revisions :open?]))]
    (swap! db assoc-in [:revisions :open?] open?)
    (when open?
      (<load-revisions! db))))
