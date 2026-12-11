(ns wiki.bc.view-fixture
  (:require [wiki.bc.view.view-process :as view-process]
            [wiki.bc.events.view :as e-view]))

(defonce ^:private process
  (delay (view-process/<create-view-process (e-view/create-view$) {:notify-dirty! (fn [_])})))

(def fixture {:before #(force process)})
