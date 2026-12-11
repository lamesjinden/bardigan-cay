(ns wiki.bc.revision.revision-list-process
  (:require [wiki.bc.http :as http]
            [wiki.bc.request-process :as request-process]))

(defn- get-revisions [{:keys [page-name]}]
  (http/http-get* (str "/api/pages/" (js/encodeURI page-name) "/revisions")
                  :timeout 30000))

(defn <create-revision-list-process
  ([source$] (<create-revision-list-process source$ {}))
  ([source$ {:keys [start-request] :or {start-request get-revisions}}]
   (request-process/create-request-process source$ start-request)))
