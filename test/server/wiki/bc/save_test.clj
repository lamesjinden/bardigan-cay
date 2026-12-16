(ns wiki.bc.save-test
  "Versioned page saves: a save carries the version of the body its edit
  started from, and is refused when the page is no longer at that
  version."
  (:require [clojure.data.json :as json]
            [clojure.java.io :as io]
            [clojure.test :refer [deftest is testing use-fixtures]]
            [wiki.bc.card-server :as card-server]
            [wiki.bc.routing :as routing]
            [wiki.bc.storage.page-store :as pagestore]
            [wiki.bc.test-fixtures :refer [temp-wiki-dir write-page!
                                           tracked-index close-tracked-indexes]]
            [wiki.bc.util :as util])
  (:import (org.httpkit BytesInputStream)))

(use-fixtures :each close-tracked-indexes)

(defn- make-server [dir]
  (let [page-store (pagestore/make-page-store (str dir))
        page-index (tracked-index dir)]
    (card-server/create-card-server "TestWiki" "/" 4545 "Home" [] page-index page-store nil)))

(defn- source-page [server page-name]
  (card-server/resolve-source-page @server nil {:page_name page-name} nil))

(defn- file-body [dir page-name]
  (slurp (io/file dir (str page-name ".md"))))

(defn- post-save [server form-body]
  (let [bytes (.getBytes (pr-str form-body) "UTF-8")]
    (routing/handle-api-save {:card-server server
                              :body        (BytesInputStream. bytes (alength bytes))})))

(deftest a-source-page-carries-the-version-of-its-body
  (let [dir (temp-wiki-dir {"Home" "the home page"})
        server (make-server dir)]
    (testing "equal bodies have equal versions"
      (is (= (util/content-version "the home page")
             (:version (source-page server "Home")))))
    (testing "a page that does not exist has no version"
      (is (contains? (source-page server "Nope") :version))
      (is (nil? (:version (source-page server "Nope")))))))

(deftest a-save-from-the-current-version-is-written
  (let [dir (temp-wiki-dir {"Home" "the home page"})
        server (make-server dir)
        version (:version (source-page server "Home"))]
    (is (= {:saved? true} (card-server/save-page! server "Home" "my edit" version)))
    (is (= "my edit" (file-body dir "Home")))
    (testing "the saved body has a new version, and the next save starts from it"
      (let [saved-version (:version (source-page server "Home"))]
        (is (not= version saved-version))
        (is (= {:saved? true} (card-server/save-page! server "Home" "my second edit" saved-version)))))))

(deftest a-save-from-a-stale-version-is-refused
  (let [dir (temp-wiki-dir {"Home" "the home page"})
        server (make-server dir)
        version (:version (source-page server "Home"))]
    (testing "after another save through the server"
      (card-server/write-page-to-file! server "Home" "their edit")
      (is (= {:saved? false :version (util/content-version "their edit")}
             (card-server/save-page! server "Home" "my edit" version)))
      (is (= "their edit" (file-body dir "Home"))))
    (testing "a save from the reported version then succeeds"
      (is (= {:saved? true}
             (card-server/save-page! server "Home" "my edit" (util/content-version "their edit"))))
      (is (= "my edit" (file-body dir "Home"))))))

(deftest a-save-over-an-edit-made-in-the-file-is-refused
  (let [dir (temp-wiki-dir {"Home" "the home page"})
        server (make-server dir)
        version (:version (source-page server "Home"))
        file (io/file dir "Home.md")]
    (write-page! dir "Home" "an edit in the file")
    ;; the server compares mtimes to see the edit: keep it clear of the
    ;; indexed one whatever the clock granularity
    (.setLastModified file (+ (.lastModified file) 2000))
    (is (= {:saved? false :version (util/content-version "an edit in the file")}
           (card-server/save-page! server "Home" "my edit" version)))
    (is (= "an edit in the file" (file-body dir "Home")))))

(deftest a-save-of-a-new-page-is-refused-when-the-page-appeared
  (let [dir (temp-wiki-dir {"Home" "the home page"})
        server (make-server dir)]
    (testing "nil is the version of a page that does not exist"
      (is (= {:saved? true} (card-server/save-page! server "Fresh" "my new page" nil))))
    (testing "created in the file after the editor opened"
      (write-page! dir "Agent" "made by someone else")
      (is (= {:saved? false :version (util/content-version "made by someone else")}
             (card-server/save-page! server "Agent" "my new page" nil)))
      (is (= "made by someone else" (file-body dir "Agent"))))
    (testing "deleted after the editor opened"
      (let [version (:version (source-page server "Home"))]
        (write-page! dir "Home" nil)
        (is (= {:saved? false :version nil}
               (card-server/save-page! server "Home" "my edit" version)))
        (is (not (.exists (io/file dir "Home.md"))))))))

(deftest the-save-route
  (let [dir (temp-wiki-dir {"Home" "the home page"})
        server (make-server dir)
        version (:version (source-page server "Home"))]
    (testing "a current version saves and answers with the page"
      (let [response (post-save server {:page "Home" :data "my edit" :version version})
            body (json/read-str (:body response))]
        (is (= 200 (:status response)))
        (is (= "my edit" (get-in body ["source_page" "body"])))
        (is (= (util/content-version "my edit") (get-in body ["source_page" "version"])))))
    (testing "a stale version answers 409 with the current version, and writes nothing"
      (let [response (post-save server {:page "Home" :data "stale edit" :version version})]
        (is (= 409 (:status response)))
        (is (= {"page_name" "Home" "version" (util/content-version "my edit")}
               (json/read-str (:body response))))
        (is (= "my edit" (file-body dir "Home")))))
    (testing "a request without a version saves unconditionally"
      (let [response (post-save server {:page "Home" :data "forced"})]
        (is (= 200 (:status response)))
        (is (= "forced" (file-body dir "Home")))))))
