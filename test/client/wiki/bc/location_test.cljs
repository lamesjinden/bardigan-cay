(ns wiki.bc.location-test
  (:require [cljs.core.async :as a]
            [cljs.test :refer [async deftest is use-fixtures]]
            [wiki.bc.view-fixture :as view-fixture]
            [reagent.core :as r]
            [wiki.bc.navigation.page-load-process :as page-load]
            [wiki.bc.events.view :as e-view]
            [wiki.bc.events.navigation :as e-nav]
            [wiki.bc.location :as location]
            [wiki.bc.navigation :as nav]))

(use-fixtures :once view-fixture/fixture)

(deftest back-restores-the-latest-reading-position
  (async done
    (a/go
      (let [db (atom {:mode :viewing :current-page "RepeatSlides"})
            window (js/EventTarget.)
            history #js {}
            url (js/URL. "https://example.test/pages/RepeatSlides")
            traverse! (fn [state hash browser-y]
                        (set! (.-hash url) hash)
                        (set! (.-state history) state)
                        (.dispatchEvent window (doto (js/Event. "popstate")
                                                 (aset "state" state)))
                        ;; The browser restores its offset after popstate. The app
                        ;; can override it once the page has rendered.
                        (set! (.-scrollY window) browser-y)
                        (r/flush))
            scrolled$ (a/chan 4)
            previous-window (.-window js/globalThis)
            previous-history (.-history js/globalThis)]
        (try
          (set! (.-window js/globalThis) window)
          (set! (.-history js/globalThis) history)
          (set! (.-location window) url)
          (set! (.-scrollTo window)
                (fn [_x y]
                  (set! (.-scrollY window) y)
                  (a/put! scrolled$ y)))
          (set! (.-replaceState history) (fn [state _title _url] (set! (.-state history) state)))
          (location/hook! db)
          (traverse! #js {"page-name" "RepeatSlides" "scroll-y" 2656} "#3" 0)
          (is (= 2656 (first (a/alts! [scrolled$ (a/timeout 1000)]))))
          (let [entry (.-state history)]
            (traverse! #js {"page-name" "RepeatSlides"} "" 0)
            ;; On this return the browser has the offset from the later visit.
            (traverse! entry "#3" 900)
            ;; A pending restore from an older traversal must also expire.
            (traverse! #js {"page-name" "RepeatSlides" "scroll-y" 3100} "#2" 0)
            (traverse! entry "#3" 900)
            (let [checked$ (a/promise-chan)]
              ((e-view/notify-request-effects) #(a/put! checked$ (.-scrollY window)))
              (is (= 900 (first (a/alts! [checked$ (a/timeout 1000)]))))
              (is (nil? (a/poll! scrolled$)))))
          (finally
            (if (undefined? previous-history)
              (js-delete js/globalThis "history")
              (set! (.-history js/globalThis) previous-history))
            (if (undefined? previous-window)
              (js-delete js/globalThis "window")
              (set! (.-window js/globalThis) previous-window))
            (done)))))))

(deftest forward-to-a-mode-supersedes-a-page-load
  (async done
    (a/go
      (let [events$ (e-nav/create-navigating$)
            started$ (a/chan)
            fetch-page (fn [_request]
                         (let [response$ (a/promise-chan)
                               aborted$ (a/promise-chan)]
                           (a/put! started$ [response$ aborted$])
                           {:response$ response$ :abort! #(a/put! aborted$ true)}))
            db (atom nil)
            window (js/EventTarget.)
            previous-window (.-window js/globalThis)]
        (page-load/<create-page-load-process events$ {:start-request fetch-page})
        (try
          (set! (.-window js/globalThis) window)
          (set! (.-scroll window) (fn [_x _y]))
          (location/hook! db)
          (doseq [mode [:transcript :jobs]]
            (reset! db {:mode :viewing :current-page "HelloWorld" :deck {:index 0}})
            (let [load$ (nav/<load! db "CardTypes" nil)
                  [response$ aborted$] (a/<! started$)
                  entered$ (a/promise-chan)]
              (add-watch db ::entered
                         (fn [_ _ _ state]
                           (when (= mode (:mode state))
                             (a/put! entered$ true))))
              (.dispatchEvent window (doto (js/Event. "popstate")
                                       (aset "state" #js {:mode (name mode)})))
              (is (first (a/alts! [entered$ (a/timeout 1000)])) "The history destination was shown")
              (remove-watch db ::entered)
              (is (first (a/alts! [aborted$ (a/timeout 1000)])) "The pending transport is aborted")
              ;; Model a transport that still completes after the abort.
              (a/put! response$ {:isSuccess true :body "{\"source_page\":{\"page_name\":\"CardTypes\"}}"})
              (is (= :canceled (a/<! load$)))
              (is (= mode (:mode @db)))
              (is (= "HelloWorld" (:current-page @db)))))
          (finally
            (if (undefined? previous-window)
              (js-delete js/globalThis "window")
              (set! (.-window js/globalThis) previous-window))
            (a/close! events$)
            (done)))))))

(deftest history-traversal-supersedes-a-page-load-on-either-side-of-delivery
  (async done
    (a/go
      (let [requests$ (e-nav/create-navigating$ (a/chan 1 (filter :page-name)))
            db (atom nil)
            window (js/EventTarget.)
            entered$ (a/chan 1)
            traverse! #(.dispatchEvent window (doto (js/Event. "popstate")
                                                (aset "state" #js {:mode "transcript"})))
            previous-window (.-window js/globalThis)]
        (try
          (set! (.-window js/globalThis) window)
          (set! (.-scroll window) (fn [_x _y]))
          (location/hook! db)
          (add-watch db ::entered (fn [_ _ _ state]
                                    (when (= :transcript (:mode state))
                                      (a/put! entered$ true))))
          (doseq [after-delivery? [false true]]
            (reset! db {:mode :viewing :current-page "HelloWorld"})
            (let [installed? (atom false)
                  load$ (nav/<load! db "CardTypes" #(reset! installed? true))]
              (let [request (a/<! requests$)]
                (when-not after-delivery? (traverse!))
                (a/put! (:out-chan request) {:isSuccess true :body "{\"source_page\":{\"page_name\":\"CardTypes\"}}"})
                (when after-delivery? (traverse!)))
              (is (= :canceled (a/<! load$)))
              (is (false? @installed?))
              (is (= "HelloWorld" (:current-page @db)))
              (is (true? (first (a/alts! [entered$ (a/timeout 1000)]))))
              (is (= :transcript (:mode @db)))))
          (finally
            (if (undefined? previous-window)
              (js-delete js/globalThis "window")
              (set! (.-window js/globalThis) previous-window))
            (a/close! requests$)
            (done)))))))
