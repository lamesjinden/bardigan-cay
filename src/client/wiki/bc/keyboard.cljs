(ns wiki.bc.keyboard)

(def key-enter-code 13)
(def key-escape-code 27)
(def key-s-code 83)
(def key-down-code 40)
(def key-up-code 38)

(defn editable-target?
  "Whether an event target accepts text input, so that a global hotkey
   must not act on the key."
  [target]
  (when target
    (let [tag (.-tagName target)]
      (or (= tag "INPUT")
          (= tag "TEXTAREA")
          (= tag "SELECT")
          (.-isContentEditable target)
          (and (.-closest target) (.closest target ".ace_editor"))))))
