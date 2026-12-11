(ns wiki.bc.view-test
  (:require [cljs.test :refer (deftest is)]
            [clojure.string :as str]
            [wiki.bc.view :as view]))

(deftest string->html_renders-standard-markdown-table
  (let [html (view/string->html "| A | B |\n|-------|-------|\n| 1 | 2 |")]
    (is (str/includes? html "<table>"))
    (is (str/includes? html "<th>A</th>"))
    (is (str/includes? html "<td>1</td>"))))

(deftest string->html_renders-double-comma-table
  (let [html (view/string->html "a,,b\nc,,d")]
    (is (str/includes? html "double-comma-table"))
    (is (str/includes? html "<td>a</td>"))
    (is (str/includes? html "<td>d</td>"))))

(deftest string->html_renders-wiki-links
  (is (str/includes? (view/string->html "go to [[HelloWorld]]")
                     "<a class='wikilink' data='HelloWorld' href='/pages/HelloWorld'>HelloWorld</a>"))
  (is (str/includes? (view/string->html "go to [[HelloWorld|hello there]]")
                     "<a class='wikilink' data='HelloWorld' href='/pages/HelloWorld'>hello there</a>")))

(deftest string->html_renders-wiki-links-to-a-card
  (is (str/includes? (view/string->html "see [[Todo#next-steps]]")
                     "<a class='wikilink' data='Todo' data-card='next-steps' href='/pages/Todo#next-steps'>Todo#next-steps</a>"))
  (is (str/includes? (view/string->html "see [[Todo#3|the third card]]")
                     "<a class='wikilink' data='Todo' data-card='3' href='/pages/Todo#3'>the third card</a>"))
  (is (str/includes? (view/string->html "see [[#next-steps]]")
                     "<a class='wikilink cardlink' data-card='next-steps' href='#next-steps'>#next-steps</a>"))
  (is (str/includes? (view/string->html "see [[#3|the third card]]")
                     "<a class='wikilink cardlink' data-card='3' href='#3'>the third card</a>")))

(deftest string->html_leaves-brackets-that-name-nothing
  (is (str/includes? (view/string->html "empty [[]] brackets") "[[]]")))

(deftest occurrence-keys-are-unique-and-keep-the-first-key
  (is (= [] (view/->occurrence-keys [])))
  (is (= ["a" "b" "c"] (view/->occurrence-keys ["a" "b" "c"])))
  (is (= ["a" "b" "a#2" "a#3" "b#2"] (view/->occurrence-keys ["a" "b" "a" "a" "b"]))))
