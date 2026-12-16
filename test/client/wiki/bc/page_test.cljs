(ns wiki.bc.page-test
  (:require [cljs.core.async :as a]
            [cljs.test :refer [async deftest is]]
            [wiki.bc.events.confirmation :as e-confirm]
            [wiki.bc.events.saving :as e-saving]
            [wiki.bc.page :as page]))

(defn- editing-db [text]
  (atom {:mode         :editing
         :current-page "HelloWorld"
         :version      "v-opened"
         :editor       #js {:getValue (fn [] text)}}))

(def ^:private conflict-response
  {:isSuccess false
   :status    409
   :body      "{\"page_name\":\"HelloWorld\",\"version\":\"v-theirs\"}"})

(def ^:private saved-response
  {:isSuccess true
   :status    200
   :body      "{\"source_page\":{\"page_name\":\"HelloWorld\",\"body\":\"my text\",\"version\":\"v-mine\"}}"})

(defn- <next [chan]
  (a/go
    (first (a/alts! [chan (a/timeout 1000)]))))

(deftest a-save-sends-the-version-the-edit-started-from
  (async done
    (a/go
      (let [db (editing-db "my text")
            saves$ (e-saving/create-saving-page$)
            results$ (a/chan 1)]
        (page/<save-page! db (fn [result] (a/put! results$ result)))
        (let [save (a/<! (<next saves$))]
          (is (= {:page-name "HelloWorld" :data "my text" :version "v-opened"}
                 (dissoc save :out-chan)))
          (a/put! (:out-chan save) saved-response))
        (is (= saved-response (a/<! (<next results$))))
        ;; the editor can stay open: its next save starts from the saved body
        (is (= "v-mine" (:version @db)))
        (a/close! saves$)
        (done)))))

(deftest a-refused-save-asks-before-it-overwrites
  (async done
    (a/go
      (let [db (editing-db "my text")
            saves$ (e-saving/create-saving-page$)
            dialogs$ (e-confirm/create-confirmation-request$)
            results$ (a/chan 1)]
        (page/<save-page! db (fn [result] (a/put! results$ result)))
        (a/put! (:out-chan (a/<! (<next saves$))) conflict-response)
        (let [dialog (a/<! (<next dialogs$))]
          (is (= "Overwrite" (-> dialog :content :ok-label)))
          ;; nothing reaches the caller while the question is open
          (is (nil? (a/poll! results$)))
          (a/put! (:out-chan dialog) :ok))
        (let [save (a/<! (<next saves$))]
          ;; the second save starts from the version the server reported
          (is (= {:page-name "HelloWorld" :data "my text" :version "v-theirs"}
                 (dissoc save :out-chan)))
          (a/put! (:out-chan save) saved-response))
        (is (= saved-response (a/<! (<next results$))))
        (is (= "v-mine" (:version @db)))
        (a/close! saves$)
        (a/close! dialogs$)
        (done)))))

(deftest a-declined-overwrite-saves-nothing-and-keeps-the-editor
  (async done
    (a/go
      (let [db (editing-db "my text")
            before @db
            saves$ (e-saving/create-saving-page$)
            dialogs$ (e-confirm/create-confirmation-request$)
            results$ (a/chan 1)]
        (page/<save-page! db (fn [result] (a/put! results$ result)))
        (a/put! (:out-chan (a/<! (<next saves$))) conflict-response)
        (a/put! (:out-chan (a/<! (<next dialogs$))) :cancel)
        (let [[value port] (a/alts! [saves$ results$ (a/timeout 100)])]
          (is (nil? value))
          (is (not (#{saves$ results$} port))))
        (is (= before @db))
        (a/close! saves$)
        (a/close! dialogs$)
        (done)))))
