(ns wiki.bc.routing
  (:require [clojure.data.json :as json]
            [clojure.edn :as edn]
            [clojure.java.io :as io]
            [clojure.zip :as zip]
            [ring.util.codec :as codec]
            [ring.util.response :as resp]
            [selmer.parser]
            [selmer.util]
            [wiki.bc.util :as util]
            [wiki.bc.render :as render]
            [wiki.bc.card-server :as card-server]
            [wiki.bc.export.artifacts :as artifacts]))

(defn handle-api-system-db [{:keys [card-server] :as _request}]
  (-> @card-server
      (render/raw-db)
      (util/->html-response)))

(defn handle-api-move-card [{:keys [card-server] :as request}]
  (let [form-body (-> request :body .bytes slurp edn/read-string)
        page-name (:from form-body)
        hash (:hash form-body)
        new-page-name (:to form-body)]
    (card-server/move-card! card-server page-name hash new-page-name)
    (util/create-ok)))

(defn get-page-data [server-snapshot arguments]
  (let [source-page (card-server/resolve-source-page server-snapshot nil arguments nil)
        server-prepared-page (card-server/resolve-page server-snapshot nil arguments nil)]
    {:source_page          source-page
     :server_prepared_page server-prepared-page}))

(defn- get-revision-page-data [server-snapshot page-name sha]
  {:source_page          (card-server/resolve-revision-source-page server-snapshot page-name sha)
   :server_prepared_page (card-server/resolve-revision-page server-snapshot page-name sha)})

(defn- page-data-at
  "get-page-data for page-name -- at revision rev when rev is given. nil
  when rev is given but names no commit, or the wiki is not in a git
  repository (the feature is then not offered, so nothing is found)."
  [server-snapshot page-name rev]
  (cond
    (nil? rev)
    (get-page-data server-snapshot {:page_name page-name})

    (not (card-server/git-enabled? server-snapshot))
    nil

    :else
    (when-let [sha (card-server/resolve-commit server-snapshot rev)]
      (get-revision-page-data server-snapshot page-name sha))))

(defn handle-api-replace-card [{:keys [card-server] :as request}]
  (let [form-body (-> request :body .bytes slurp edn/read-string)
        page-name (:page form-body)
        hash (:hash form-body)
        new-val (:data form-body)
        new-card (card-server/replace-card! card-server page-name hash new-val)]
    (if (= :not-found new-card)
      (util/create-not-found (str page-name "/" hash))
      (let [server-snapshot @card-server
            arguments {:page_name page-name}
            page-data (get-page-data server-snapshot arguments)
            response (-> (select-keys page-data [:source_page])
                         (assoc :replaced-hash hash)
                         (assoc :new-card new-card))]
        (-> response
            (json/write-str)
            (util/->json-response))))))

(def export-artifact-pattern #"/api/export/artifact/([a-fA-F0-9\-]+)/?")

(defn export-artifact-handler [{:keys [uri] :as _request}]
  (let [artifact-id (second (re-matches export-artifact-pattern uri))
        {:keys [file file-name]} (artifacts/lookup artifact-id)]
    (if (and file (.exists ^java.io.File file))
      ;; a File body is streamed from disk by http-kit; a String body
      ;; would be held in heap in full
      (-> (resp/response file)
          (resp/content-type "text/html; charset=utf-8")
          (util/content-disposition (format "attachment; filename=\"%s\"" file-name)))
      (util/create-not-found uri))))

(def index-local-path "public/index.html")

(def ^:private index-html-content (atom nil))

(defn get-index-content []
  (if-let [content @index-html-content]
    content
    (let [content (slurp (io/resource index-local-path))]
      (reset! index-html-content content)
      @index-html-content)))

(defn render-page-config
  "index.html with page-config (a get-page-data map) injected as the
  client's initial page."
  [index-content page-config]
  (let [page-config-str (json/write-str page-config)
        init-loc (render/find-init-loc index-content)
        init-content-loc (zip/down init-loc)
        init-content (zip/node init-content-loc)
        rendered-content (selmer.util/without-escaping
                          (selmer.parser/render
                           init-content
                           {:page-config page-config-str}))
        updated (zip/replace init-content-loc rendered-content)]
    (render/loc->html-string updated)))

(defn handle-root-request [{:keys [card-server] :as _request}]
  (let [server-snapshot @card-server
        page-config (get-page-data server-snapshot {:page_name (.start-page server-snapshot)})]
    (-> (render-page-config (get-index-content) page-config)
        (util/->html-response))))

(defn handle-api-init [{:keys [card-server] :as _request}]
  (let [server-snapshot @card-server
        init-page-name (.start-page server-snapshot)
        page-config (get-page-data server-snapshot {:page_name init-page-name})
        page-config-str (json/write-str page-config)]
    (util/->json-response page-config-str)))

(defn get-page-body [card-server page-name]
  (let [arguments {:page_name page-name}
        server-snapshot @card-server]
    (json/write-str (get-page-data server-snapshot arguments))))

(defn get-page-response [card-server page-name]
  (-> (get-page-body card-server page-name)
      (util/->json-response)))

(def api-pages-request-pattern #"/api/page/(.+)")

;; ?rev=<commit> serves the page as committed at that revision
(defn handle-api-page [{:keys [card-server uri params] :as _request}]
  (let [match (re-matches api-pages-request-pattern uri)
        page-name (codec/url-decode (get match 1))
        server-snapshot @card-server]
    (if-let [page-data (page-data-at server-snapshot page-name (:rev params))]
      (-> (json/write-str page-data)
          (util/->json-response))
      (util/create-not-found uri))))

(def api-page-revisions-request-pattern #"/api/pages/(.+)/revisions")

;; the commits that touched the page, newest first; the client asks when
;; the user opens the revision list. Not found outside a git repository:
;; the feature is then not offered
(defn handle-api-page-revisions [{:keys [card-server uri] :as _request}]
  (let [match (re-matches api-page-revisions-request-pattern uri)
        page-name (codec/url-decode (get match 1))
        server-snapshot @card-server]
    (if (card-server/git-enabled? server-snapshot)
      (-> {:page_name page-name
           :revisions (card-server/page-revisions server-snapshot page-name)}
          (json/write-str)
          (util/->json-response))
      (util/create-not-found uri))))

(defn handle-api-search [{:keys [card-server] :as request}]
  (let [{{query :q} :params} request
        server-snapshot @card-server]
    (-> (wiki.bc.card-server/resolve-text-search server-snapshot nil {:query_string query} nil)
        (json/write-str)
        (util/->json-response))))

(defn handle-api-search-autocomplete [{:keys [card-server] :as request}]
  (let [{{query :q} :params} request
        server-snapshot @card-server]
    (-> (wiki.bc.card-server/resolve-autocomplete-search server-snapshot nil {:query_string query} nil)
        (json/write-str)
        (util/->json-response))))

(def pages-request-pattern #"/pages/(.+)")

(defn- not-found-page-response [page-name]
  (-> (resp/not-found (str "Page not found " page-name))
      (resp/content-type "text")))

;; ?rev=<commit> renders the page at that revision; a page absent at the
;; commit still renders (as a not-at-this-revision page), only an unknown
;; commit is not found
(defn handle-pages-request [{:keys [card-server uri params] :as _request}]
  (let [match (re-matches pages-request-pattern uri)
        page-name (codec/url-decode (get match 1))
        rev (:rev params)
        server-snapshot @card-server]
    (if (and (nil? rev)
             (not (card-server/page-exists? server-snapshot page-name)))
      (not-found-page-response page-name)
      (if-let [page-data (page-data-at server-snapshot page-name rev)]
        (-> (render-page-config (get-index-content) page-data)
            (util/->html-response))
        (not-found-page-response page-name)))))

(defn- save-conflict-response
  "409: the page is no longer at the version the save started from.
  Carries the version the page has now, so the client can save again
  over it once the user agrees."
  [page-name version]
  (-> (json/write-str {:page_name page-name
                       :version   version})
      (util/->json-response)
      (resp/status 409)))

;; :version is the version of the body the edit started from (nil for a
;; page that did not exist). A request without the key saves
;; unconditionally.
(defn handle-api-save [{:keys [card-server] :as request}]
  (let [form-body (-> request :body .bytes slurp edn/read-string)
        page-name (:page form-body)
        body (:data form-body)
        result (if (contains? form-body :version)
                 (card-server/save-page! card-server page-name body (:version form-body))
                 (do
                   (card-server/write-page-to-file! card-server page-name body)
                   {:saved? true}))]
    (if (:saved? result)
      (get-page-response card-server page-name)
      (save-conflict-response page-name (:version result)))))

(defn handle-api-append [{:keys [card-server] :as request}]
  (let [form-body (-> request :body .bytes slurp edn/read-string)
        page-name (:page form-body)
        body (:data form-body)]
    (card-server/append-page! card-server page-name body)
    (get-page-response card-server page-name)))

(defn handle-api-reorder-card [{:keys [card-server] :as request}]
  (let [form-body (-> request :body .bytes slurp edn/read-string)
        page-name (:page form-body)
        hash (:hash form-body)
        direction (:direction form-body)]
    (card-server/reorder-card! card-server page-name hash direction)
    (get-page-response card-server page-name)))

(defn handle-api-rss-recent-changes [{:keys [card-server] :as _request}]
  (let [server-snapshot @card-server]
    (-> (card-server/rss-recent-changes
         server-snapshot
         (fn [page-name]
           (str (:site-url server-snapshot) "pages/" page-name)))
        (resp/response)
        (resp/content-type "application/rss+xml"))))

(def media-request-pattern #"/media/(\S+)")

(defn handle-media [{:keys [card-server uri] :as _request}]
  (let [file-name (->> uri
                       (re-matches media-request-pattern)
                       second)
        server-snapshot @card-server
        file (card-server/load-media-file server-snapshot file-name)]
    (if (.isFile file)
      {:status 200
       :body   file}
      (util/create-not-found uri))))

(defn handle-not-found [{:keys [uri] :as _request}]
  (util/create-not-found uri))

(def routes {:root                   {:get handle-root-request}
             :api-init               {:get handle-api-init}
             :api-page               {:get handle-api-page}
             :api-page-revisions     {:get handle-api-page-revisions}
             :pages                  {:get handle-pages-request}
             :api-system-db          {:get handle-api-system-db}
             :api-search             {:get handle-api-search}
             :api-search-autocomplete {:get handle-api-search-autocomplete}
             :api-save               {:post handle-api-save}
             :api-append             {:post handle-api-append}
             :api-move-card          {:post handle-api-move-card}
             :api-reorder-card       {:post handle-api-reorder-card}
             :api-replace-card       {:post handle-api-replace-card}
             :api-rss-recent-changes {:get handle-api-rss-recent-changes}
             :api-export-artifact    {:get export-artifact-handler}
             :media                  {:get handle-media}})

(defn router [uri]
  (cond
    (= uri "/") :root
    (= uri "/api/init") :api-init
    (re-matches api-pages-request-pattern uri) :api-page
    (re-matches api-page-revisions-request-pattern uri) :api-page-revisions
    (re-matches pages-request-pattern uri) :pages
    (= uri "/api/system/db") :api-system-db
    (= uri "/api/search") :api-search
    (= uri "/api/search/autocomplete") :api-search-autocomplete
    (= uri "/api/save") :api-save
    (= uri "/api/append") :api-append
    (= uri "/api/movecard") :api-move-card
    (= uri "/api/reordercard") :api-reorder-card
    (= uri "/api/replacecard") :api-replace-card
    (= uri "/api/rss/recentchanges") :api-rss-recent-changes
    (re-matches export-artifact-pattern uri) :api-export-artifact
    (re-matches media-request-pattern uri) :media
    :else :not-found))

(defn request-handler [request]
  (let [uri (:uri request)
        method (:request-method request)
        handler (as-> (router uri) $
                  (get routes $ {})
                  (get $ method handle-not-found))]
    (handler request)))