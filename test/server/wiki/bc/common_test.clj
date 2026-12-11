(ns wiki.bc.common-test
  (:require [clojure.test :refer [deftest is testing]]
            [wiki.bc.common :as common]))

(deftest a-link-to-a-page
  (is (= "<a class='wikilink' data='HelloWorld' href='/pages/HelloWorld'>HelloWorld</a>"
         (common/double-bracket-links "[[HelloWorld]]")))
  (testing "with its own text"
    (is (= "<a class='wikilink' data='HelloWorld' href='/pages/HelloWorld'>hello there</a>"
           (common/double-bracket-links "[[HelloWorld|hello there]]"))))
  (testing "a page name with a space"
    (is (= "see <a class='wikilink' data='a page' href='/pages/a page'>a page</a> now"
           (common/double-bracket-links "see [[a page]] now")))))

(deftest a-link-to-a-card-on-another-page
  (testing "by :card/id"
    (is (= "<a class='wikilink' data='Todo' data-card='next-steps' href='/pages/Todo#next-steps'>Todo#next-steps</a>"
           (common/double-bracket-links "[[Todo#next-steps]]"))))
  (testing "by position"
    (is (= "<a class='wikilink' data='Todo' data-card='3' href='/pages/Todo#3'>Todo#3</a>"
           (common/double-bracket-links "[[Todo#3]]"))))
  (testing "with its own text"
    (is (= "<a class='wikilink' data='Todo' data-card='next-steps' href='/pages/Todo#next-steps'>the plan</a>"
           (common/double-bracket-links "[[Todo#next-steps|the plan]]")))))

(deftest a-link-to-a-card-on-the-same-page
  (testing "the default text keeps the #"
    (is (= "<a class='wikilink cardlink' data-card='next-steps' href='#next-steps'>#next-steps</a>"
           (common/double-bracket-links "[[#next-steps]]"))))
  (testing "by position"
    (is (= "<a class='wikilink cardlink' data-card='3' href='#3'>#3</a>"
           (common/double-bracket-links "[[#3]]"))))
  (testing "with its own text"
    (is (= "<a class='wikilink cardlink' data-card='3' href='#3'>the third card</a>"
           (common/double-bracket-links "[[#3|the third card]]")))))

(deftest text-that-is-not-a-link-stays
  (is (= "[[]]" (common/double-bracket-links "[[]]")))
  (is (= "[[|text]]" (common/double-bracket-links "[[|text]]")))
  (is (= "[[a/b]]" (common/double-bracket-links "[[a/b]]"))))

(deftest several-links-in-one-text
  (is (= (str "<a class='wikilink' data='A' href='/pages/A'>A</a> and "
              "<a class='wikilink cardlink' data-card='b' href='#b'>#b</a> and "
              "<a class='wikilink' data='C' data-card='2' href='/pages/C#2'>c</a>")
         (common/double-bracket-links "[[A]] and [[#b]] and [[C#2|c]]"))))

(deftest the-pages-that-the-links-in-a-text-name
  (is (= ["Page"] (common/wiki-link-pages "see [[Page]]")))
  (is (= ["Page"] (common/wiki-link-pages "see [[Page|some text]]")))
  (is (= ["Page"] (common/wiki-link-pages "see [[Page#card]]")))
  (is (= ["Page"] (common/wiki-link-pages "see [[Page#card|some text]]")))
  (is (= ["A" "B" "A"] (common/wiki-link-pages "[[A]], [[B#2]] and [[A|again]]")))
  (testing "a link to a card on the same page names no page"
    (is (empty? (common/wiki-link-pages "[[#card]] and [[#card|some text]]"))))
  (testing "text that does not render as a link names no page"
    (is (empty? (common/wiki-link-pages "[[Todo#]]")))
    (is (empty? (common/wiki-link-pages "[[Page|]]")))
    (is (empty? (common/wiki-link-pages "[[a.b]] and [[a/b]]")))
    (is (empty? (common/wiki-link-pages "[[-1 -1] [1 -1] [-1 1]]")))
    (is (empty? (common/wiki-link-pages "no links here")))))
