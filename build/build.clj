(ns build
  (:require [babashka.process :as p]
            [clojure.java.io :as io]
            [clojure.string :as str]
            [clojure.tools.build.api :as b]
            [inline]))

(def artifact-name "bardigan-cay")
(def base-version "2.2.0")

(defn git-short-hash []
  (-> (p/process ["git" "rev-parse" "--short" "HEAD"] {:out :string})
      deref
      :out
      str/trim))

;; git-describe-style labeling: CI builds (Jenkins exports BUILD_NUMBER) are
;; "<base>-<build>-g<sha>"; interactive builds are "<base>-SNAPSHOT".
(def version
  (if-let [build-number (System/getenv "BUILD_NUMBER")]
    (format "%s-%s-g%s" base-version build-number (git-short-hash))
    (str base-version "-SNAPSHOT")))

(def class-dir "target/classes")
(def basis (b/create-basis {:project "deps.edn"
                            :aliases [:server]}))
(def uber-file (format "target/%s-%s.jar" artifact-name version))

(def ^:private native-exclusions
  ;; Match the architecture component in each dependency's native resource layout.
  ;; Keep x86-64 on every OS, including when the build runs on a different host.
  (let [other-arch "(?!(?:amd64|x86[-_]64)/)[^/]+"]
    [(str "datalevin/dtlvnative/[a-z0-9]+-" other-arch "/.*")
     (str "com/sun/jna/[a-z0-9]+-" other-arch "/(?:lib)?jnidispatch\\..+")
     (str "[^/]+/" other-arch "/libzstd-jni-.*")]))

(defn uber [_]
  (b/copy-dir {:src-dirs   ["src" "resources"]
               :target-dir class-dir})
  (inline/inline-assets class-dir)
  ;; inline-assets embeds the fonts into main.css and main.css into index.html,
  ;; so the standalone copies would ship the same bytes a second (and third) time
  (doseq [redundant ["public/css/main.css" "public/css/vendor"]]
    (b/delete {:path (str class-dir "/" redundant)}))
  ;; shadow-cljs emits source maps even for release builds; they only serve
  ;; browser devtools and have no place in the shipped artifact
  (doseq [file (.listFiles (io/file class-dir "public/js"))
          :when (str/ends-with? (.getName file) ".js.map")]
    (b/delete {:path (.getPath file)}))
  (b/compile-clj {:basis     basis
                  :src-dirs  ["src"]
                  :class-dir class-dir})
  (b/uber {:class-dir class-dir
           :uber-file uber-file
           :basis     basis
           :exclude   native-exclusions
           :main      'wiki.bc.app
           :manifest  {"Implementation-Title"   artifact-name
                       "Implementation-Version" version
                       "Git-Commit"             (git-short-hash)
                       "Build-Timestamp"        (str (java.time.Instant/now))
                       ;; datalevin's LMDB layer needs reflective access to
                       ;; java.nio internals; mirrors :jvm-opts in deps.edn
                       ;; so plain `java -jar` needs no extra flags
                       "Add-Opens"              "java.base/java.nio java.base/sun.nio.ch"
                       "Enable-Native-Access"   "ALL-UNNAMED"}}))
