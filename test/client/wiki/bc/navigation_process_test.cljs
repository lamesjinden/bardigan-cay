(ns wiki.bc.navigation-process-test
  (:require [cljs.core.async :as a]
            [cljs.test :refer [async deftest is use-fixtures]]
            [wiki.bc.view-fixture :as view-fixture]
            [wiki.bc.events.view :as e-view]
            [wiki.bc.events.confirmation :as e-confirm]
            [wiki.bc.events.navigation :as e-nav]
            [wiki.bc.navigation :as nav]
            [wiki.bc.navigation.page-load-process :as page-load]))

(use-fixtures :once view-fixture/fixture)

(defn- success [page]
  {:isSuccess true :body (js/JSON.stringify #js {:source_page #js {:page_name page}})})

(deftest page-transport-switches-and-survives-cancellation
  (async done
    (a/go
      (let [source$ (a/chan)
            started$ (a/chan 2)
            fetch (fn [{:keys [page-name rev]}]
                    (let [response$ (a/promise-chan)
                          aborted$ (a/promise-chan)]
                      (a/put! started$ [page-name rev response$ aborted$])
                      {:response$ response$ :abort! #(a/put! aborted$ true)}))
            request (fn [page rev]
                      (let [out (a/promise-chan)]
                        (a/put! source$ {:action :load :page-name page :rev rev :out-chan out})
                        out))]
        (page-load/<create-page-load-process source$ {:start-request fetch})
        (a/>! source$ {:action :cancel})
        (let [first$ (request "A" "abc")
              [page rev _ abort-a] (a/<! started$)
              second$ (request "B" nil)
              [_ _ _ abort-b] (a/<! started$)]
          (is (= ["A" "abc"] [page rev]))
          (is (= :canceled (a/<! first$)))
          (is (true? (a/<! abort-a)))
          (a/>! source$ {:action :cancel})
          (is (= :canceled (a/<! second$)))
          (is (true? (a/<! abort-b))))
        (let [last$ (request "C" nil)
              [_ _ response$ _] (a/<! started$)]
          (a/put! response$ (success "C"))
          (is (= (success "C") (a/<! last$))))
        (a/close! source$)
        (done)))))

(deftest failed-reload-keeps-the-draft-and-retry-can-be-declined
  (async done
    (a/go
      (let [requests$ (e-nav/create-navigating$ (a/chan 2 (filter :page-name)))
            dialogs$ (e-confirm/create-confirmation-request$)
            db (atom {:current-page "A" :mode :editing})]
        (e-view/notify-draft-changed ::editor)
        (let [load$ (nav/<reload-page! db)]
          (a/put! (:out-chan (a/<! dialogs$)) :ok)
          (a/put! (:out-chan (a/<! requests$)) {:isSuccess false})
          (is (= :failed (a/<! load$))))
        (let [retry$ (nav/<reload-page! db)]
          (a/put! (:out-chan (a/<! dialogs$)) :cancel)
          (is (= :declined (a/<! retry$)))
          (is (nil? (a/poll! requests$)))
          (is (= :editing (:mode @db))))
        (e-view/notify-draft-clean ::editor)
        (a/close! requests$)
        (a/close! dialogs$)
        (done)))))

(deftest held-page-response-respects-the-view-and-later-edits
  (async done
    (a/go
      (let [requests$ (e-nav/create-navigating$ (a/chan 2 (filter :page-name)))
            dialogs$ (e-confirm/create-confirmation-request$)
            previous-window (.-window js/globalThis)]
        (try
          (set! (.-window js/globalThis) #js {:scroll (fn [_x _y])})
          (doseq [view-answer [:ok :cancel]
                  page-answer [:ok :cancel]]
            (let [db (atom {:current-page "A" :mode :viewing})]
              (e-view/notify-draft-changed ::editor)
              (let [page$ (nav/<load! db "B" nil)
                    _ (a/put! (:out-chan (a/<! dialogs$)) :ok)
                    response$ (:out-chan (a/<! requests$))]
                ;; Same mounted editor, new text after the original approval.
                (e-view/notify-draft-changed ::editor)
                (let [view$ (nav/<enter-view! #(swap! db assoc :mode :transcript))
                      question (:out-chan (a/<! dialogs$))]
                  (a/put! response$ (success "B"))
                  (a/<! (a/timeout 1))
                  (is (= "A" (:current-page @db)))
                  (is (nil? (a/poll! dialogs$)))
                  (a/put! question view-answer)
                  (is (= (= :ok view-answer) (boolean (a/<! view$))))
                  (if (= :ok view-answer)
                    (do
                      (is (= :canceled (a/<! page$)))
                      (is (= :transcript (:mode @db))))
                    (do
                      (a/put! (:out-chan (a/<! dialogs$)) page-answer)
                      (is (= (if (= :ok page-answer) :loaded :declined) (a/<! page$)))
                      (is (= (if (= :ok page-answer) "B" "A") (:current-page @db)))))))))
          (finally
            (e-view/notify-draft-clean ::editor)
            (a/close! requests$)
            (set! (.-window js/globalThis) previous-window)
            (a/close! dialogs$)
            (done)))))))

(deftest newer-navigation-withdraws-the-old-question-and-aborts-before-asking
  (async done
    (a/go
      (let [events$ (e-nav/create-navigating$)
            started$ (a/chan 2)
            dialogs$ (e-confirm/create-confirmation-request$)
            db (atom {:mode :viewing :current-page "A"})
            fetch (fn [{:keys [page-name]}]
                    (let [aborted$ (a/promise-chan)]
                      (a/put! started$ [page-name aborted$])
                      {:response$ (a/promise-chan) :abort! #(a/put! aborted$ true)}))]
        (page-load/<create-page-load-process events$ {:start-request fetch})
        (let [first$ (nav/<load! db "B" nil)
              [page aborted$] (a/<! started$)]
          (is (= "B" page))
          (e-view/notify-draft-changed ::editor)
          (let [second$ (nav/<load! db "C" nil)
                old-question (:out-chan (a/<! dialogs$))]
            (is (= :canceled (a/<! first$)))
            (is (true? (a/<! aborted$)))
            (let [last$ (nav/<load! db "D" nil)
                  current-question (:out-chan (a/<! dialogs$))]
              (is (= :canceled (a/<! second$)))
              (is (nil? (a/<! old-question)))
              (is (nil? (a/poll! started$)))
              (a/put! current-question :cancel)
              (is (= :declined (a/<! last$)))
              (is (nil? (a/poll! started$))))))
        (e-view/notify-draft-clean ::editor)
        (a/close! events$)
        (a/close! dialogs$)
        (done)))))

(deftest declining-a-view-leaves-an-approved-load-eligible-to-install
  (async done
    (a/go
      (let [requests$ (e-nav/create-navigating$ (a/chan 1 (filter :page-name)))
            dialogs$ (e-confirm/create-confirmation-request$)
            db (atom {:current-page "A" :mode :viewing})
            previous-window (.-window js/globalThis)]
        (try
          (set! (.-window js/globalThis) #js {:scroll (fn [_x _y])})
          (e-view/notify-draft-changed ::editor)
          (let [page$ (nav/<load! db "B" nil)
                _ (a/put! (:out-chan (a/<! dialogs$)) :ok)
                response$ (:out-chan (a/<! requests$))
                view$ (nav/<enter-view! #(swap! db assoc :mode :jobs))
                question (:out-chan (a/<! dialogs$))]
            (a/put! response$ (success "B"))
            (a/put! question :cancel)
            (is (nil? (a/<! view$)))
            (is (= :loaded (a/<! page$)))
            (is (= "B" (:current-page @db)))
            (is (nil? (a/poll! dialogs$))))
          (finally
            (e-view/notify-draft-clean ::editor)
            (a/close! requests$)
            (set! (.-window js/globalThis) previous-window)
            (a/close! dialogs$)
            (done)))))))

(deftest an-edit-queued-after-response-delivery-still-needs-permission
  (async done
    (a/go
      (let [requests$ (e-nav/create-navigating$ (a/chan 1 (filter :page-name)))
            dialogs$ (e-confirm/create-confirmation-request$)
            db (atom {:current-page "A"})
            load$ (nav/<load! db "B" nil)
            request (a/<! requests$)]
        (a/put! (:out-chan request) (success "B"))
        (e-view/notify-draft-changed ::late-draft)
        (let [[dialog port] (a/alts! [dialogs$ (a/timeout 1000)])]
          (is (= dialogs$ port))
          (when dialog (a/put! (:out-chan dialog) :cancel)))
        (is (= :declined (first (a/alts! [load$ (a/timeout 1000)]))))
        (is (= "A" (:current-page @db)))
        (e-view/notify-draft-clean ::late-draft)
        (a/close! requests$)
        (a/close! dialogs$)
        (done)))))

(deftest supersession-before-the-first-yield-skips-the-obsolete-fetch
  (async done
    (a/go
      (let [requests$ (e-nav/create-navigating$ (a/chan 1 (filter :page-name)))
            load$ (nav/<load! (atom {:current-page "A"}) "B" nil)]
        (e-view/notify-supersede-navigation)
        (is (= :canceled (a/<! load$)))
        (is (nil? (a/poll! requests$)))
        (a/close! requests$)
        (done)))))
