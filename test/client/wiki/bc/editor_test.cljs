(ns wiki.bc.editor-test
  (:require [cljs.core.async :as a]
            [cljs.test :refer [async deftest is use-fixtures]]
            [wiki.bc.view-fixture :as view-fixture]
            [wiki.bc.events.view :as e-view]
            [wiki.bc.events.confirmation :as e-confirm]
            [wiki.bc.events.navigation :as e-nav]
            [wiki.bc.keyboard :as keyboard]
            [wiki.bc.views.editor :as editor]))

(use-fixtures :once view-fixture/fixture)

(deftest dirty-escape-asks-once-before-reloading
  (async done
    (a/go
      (let [db (atom {:mode :editing :current-page "HelloWorld"})
            requests$ (e-nav/create-navigating$ (a/chan 1 (filter :page-name)))
            dialogs$ (e-confirm/create-confirmation-request$)]
        (e-view/notify-draft-changed ::editor)
        (editor/editor-on-key-up db #js {:keyCode keyboard/key-escape-code})
        (a/put! (:out-chan (a/<! dialogs$)) :ok)
        (let [[request port] (a/alts! [dialogs$ requests$ (a/timeout 1000)])]
          (is (= requests$ port))
          (is (= "HelloWorld" (:page-name request)))
          (when-let [out (:out-chan request)] (a/put! out :canceled)))
        (e-view/notify-draft-clean ::editor)
        (a/close! requests$)
        (a/close! dialogs$)
        (done)))))
