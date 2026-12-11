(ns wiki.bc.view-process-test
  (:require [cljs.core.async :as a]
            [cljs.test :refer [async deftest is use-fixtures]]
            [wiki.bc.view-fixture :as view-fixture]
            [wiki.bc.events.view :as e-view]
            [wiki.bc.events.confirmation :as e-confirm]))

(use-fixtures :once view-fixture/fixture)

(deftest only-the-current-request-can-act
  (async done
    (a/go
      (let [dialogs$ (e-confirm/create-confirmation-request$)
            actions (atom [])
            request (fn [scope] (e-view/<notify-discard scope #(swap! actions conj scope)))]
        (e-view/notify-draft-changed ::first)
        (is (= :ok (a/<! (request ::second))))
        (e-view/notify-draft-changed ::second)
        (let [one$ (request ::first)
              obsolete (:out-chan (a/<! dialogs$))
              all$ (request :all)
              current (:out-chan (a/<! dialogs$))]
          (is (= :canceled (a/<! one$)))
          (is (nil? (a/<! obsolete)))
          (a/put! current :cancel)
          (is (= :declined (a/<! all$))))
        (let [one$ (request ::first)]
          (a/put! (:out-chan (a/<! dialogs$)) :ok)
          (is (= :ok (a/<! one$))))
        ;; Approval alone leaves both drafts dirty.
        (let [all$ (request :all)]
          (a/put! (:out-chan (a/<! dialogs$)) :ok)
          (is (= :ok (a/<! all$))))
        (is (= [::second ::first :all] @actions))
        (let [all$ (request :all)
              question (:out-chan (a/<! dialogs$))]
          (e-view/notify-draft-clean ::first)
          (is (= :waiting (first (a/alts! [all$] :default :waiting))))
          (e-view/notify-draft-clean ::second)
          (is (= :ok (a/<! all$)))
          (is (nil? (a/<! question))))
        (a/close! dialogs$)
        (done)))))

(deftest supersession-drops-ready-effects-and-late-callbacks
  (async done
    (a/go
      (let [old! (e-view/notify-request-effects)
            started$ (a/promise-chan)
            seen (atom [])]
        (old! #(a/put! started$ true))
        (is (true? (first (a/alts! [started$ (a/timeout 1000)]))))
        (old! #(swap! seen conj :ready))
        (e-view/notify-supersede-navigation)
        (let [current! (e-view/notify-request-effects)
              finished$ (a/promise-chan)]
          (old! #(swap! seen conj :late))
          (current! #(a/put! finished$ (swap! seen conj :current)))
          (is (= [:current] (first (a/alts! [finished$ (a/timeout 1000)])))))
        (done)))))

(deftest only-an-accepted-view-change-retires-the-current-effects
  (async done
    (a/go
      (let [dialogs$ (e-confirm/create-confirmation-request$)]
        (e-view/notify-draft-changed ::draft)
        (doseq [answer [:cancel :ok]]
          (let [submit! (e-view/notify-request-effects)
                view$ (e-view/<notify-enter-view (constantly true) (fn []))
                seen (atom [])]
            (a/put! (:out-chan (a/<! dialogs$)) answer)
            (is (= (if (= :ok answer) :ok :declined) (a/<! view$)))
            (submit! #(swap! seen conj :previous))
            (let [finished$ (a/promise-chan)]
              ((e-view/notify-request-effects) #(a/put! finished$ (swap! seen conj :current)))
              (is (= (if (= :ok answer) [:current] [:previous :current])
                     (first (a/alts! [finished$ (a/timeout 1000)])))))))
        (e-view/notify-draft-clean ::draft)
        (a/close! dialogs$)
        (done)))))
