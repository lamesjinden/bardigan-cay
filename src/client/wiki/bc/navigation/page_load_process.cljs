(ns wiki.bc.navigation.page-load-process
  (:require [cljs.core.async :as a]
            [wiki.bc.http :as http]
            [wiki.bc.request-process :as request-process]))

(defn- get-page [{:keys [page-name rev]}]
  (http/http-get* (str "/api/page/" (js/encodeURI page-name)
                       (when rev (str "?rev=" (js/encodeURIComponent rev))))
                  :timeout 30000))

(defn <create-page-load-process
  ([source$] (<create-page-load-process source$ {}))
  ([source$ {:keys [start-request] :or {start-request get-page}}]
   (request-process/create-request-process source$ start-request
     :cancel? #(= :cancel (:action %))
     :on-supersede! #(a/put! (:out-chan %) :canceled))))
