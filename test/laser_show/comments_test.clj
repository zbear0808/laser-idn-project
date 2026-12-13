(ns laser-show.comments-test
  "AGENTS.md's comment rule: no `;` comment but
   one citing a spec for a value, no docstring on a private var, no docstring
   excusing code as temporary, and `(comment …)` blocks only in dev/user.clj.
   The files are read, never loaded."
  (:require [clojure.string :as str]
            [clojure.test :refer [deftest is testing]]
            [laser-show.test-support.source-comments :as sc]))

(def ^:private strip-examples
  [["full-line comment and the line it leaves"
    "(ns a)\n;; why\n(def x 1)\n"
    "(ns a)\n(def x 1)\n"]
   ["trailing comment and the space before it"
    "(def x 1)   ; one\n(def y 2)\n"
    "(def x 1)\n(def y 2)\n"]
   ["trailing comments inside a vector keep its closing bracket"
    "(def v\n  [a    ; first\n   b])  ; last\n"
    "(def v\n  [a\n   b])\n"]
   ["a comment after an opening bracket joins the next line"
    "(let [;; why\n      a 1]\n  a)\n"
    "(let [a 1]\n  a)\n"]
   ["two comments after an opening bracket"
    "(let [;; one\n      ;; two\n      a 1]\n  a)\n"
    "(let [a 1]\n  a)\n"]
   ["a removed section header leaves one blank line"
    "(def a 1)\n\n;; ---- Section ----\n\n(def b 2)\n"
    "(def a 1)\n\n(def b 2)\n"]
   ["three blank lines become one"
    "(def a 1)\n\n\n\n(def b 2)\n"
    "(def a 1)\n\n(def b 2)\n"]
   ["a file's leading comment and blank lines go"
    ";; header\n\n(ns a)\n"
    "(ns a)\n"]
   ["a semicolon in a string or a character stays"
    "(def s \"a ; b\")\n(def c \\;)\n"
    "(def s \"a ; b\")\n(def c \\;)\n"]
   ["blank lines inside a string stay"
    "(def s \"a\n\n\n\nb\")\n"
    "(def s \"a\n\n\n\nb\")\n"]
   ["a spec citation on a value stays"
    "(def ^:const MAX 0xFF00) ; IDN-Stream §2.1: Total Size SHALL be 0x0008..0xFF00\n"
    "(def ^:const MAX 0xFF00) ; IDN-Stream §2.1: Total Size SHALL be 0x0008..0xFF00\n"]
   ["a spec citation by a section's name stays"
    "(def ctl #{120 123}) ; MIDI 1.0 Channel Mode Messages: All Notes Off 123\n"
    "(def ctl #{120 123}) ; MIDI 1.0 Channel Mode Messages: All Notes Off 123\n"]
   ["a spec citation that excuses code goes"
    "(def x 1) ; IDN-Stream §2.1: TODO, a hack for now\n"
    "(def x 1)\n"]
   ["a plan citation is not a spec citation"
    "(def x 1) ; IDN's discovery (output drivers 01 §5.3)\n"
    "(def x 1)\n"]
   ["linter directives stay"
    "#_:clj-kondo/ignore\n(def x 1)\n#_{:clojure-lsp/ignore [:a]}\n(def y 2)\n"
    "#_:clj-kondo/ignore\n(def x 1)\n#_{:clojure-lsp/ignore [:a]}\n(def y 2)\n"]
   ["defn- loses its docstring"
    "(defn- f\n  \"Does a thing.\"\n  [x]\n  x)\n"
    "(defn- f\n  [x]\n  x)\n"]
   ["^:private defn and def lose theirs"
    "(defn ^:private f \"d\" [x] x)\n(def ^:private v \"d\" 1)\n"
    "(defn ^:private f [x] x)\n(def ^:private v 1)\n"]
   ["{:private true} beside a type hint"
    "(def ^{:private true} ^String v \"d\" \"s\")\n"
    "(def ^{:private true} ^String v \"s\")\n"]
   ["a private def whose value is a string keeps it"
    "(def ^:private v \"value\")\n"
    "(def ^:private v \"value\")\n"]
   ["a multi-arity defn- with an attr-map"
    "(defn- f \"d\" {:arglists '([x])} ([x] x) ([x y] y))\n"
    "(defn- f {:arglists '([x])} ([x] x) ([x y] y))\n"]
   ["a private var's :doc metadata goes, beside another entry"
    "(defonce ^{:private true :doc \"d\"} !a (atom nil))\n(def ^{:doc \"d\" :private true} b 1)\n"
    "(defonce ^{:private true} !a (atom nil))\n(def ^{:private true} b 1)\n"]
   ["a public var's :doc metadata stays"
    "(def ^{:doc \"d\"} b 1)\n"
    "(def ^{:doc \"d\"} b 1)\n"]
   ["a character literal that is an opening bracket isn't joined"
    "(def v [\\( ; open\n        1])\n"
    "(def v [\\(\n        1])\n"]
   ["a blank line left just inside a bracket goes"
    "(def m\n  {\n   ;; one\n\n   :a 1\n   ;; two\n\n   })\n"
    "(def m\n  {\n   :a 1\n   })\n"]
   ["a public docstring stays"
    "(defn f \"Does a thing.\" [x] x)\n"
    "(defn f \"Does a thing.\" [x] x)\n"]
   ["a comment block goes"
    "(defn f [x] x)\n\n(comment\n  (f 1))\n"
    "(defn f [x] x)\n"]
   ["reader conditionals and anonymous fns read the same"
    "(def g #(+ % 1)) ; inc\n#?(:clj (def h 1) ; jvm\n   :cljs (def h 2))\n"
    "(def g #(+ % 1))\n#?(:clj (def h 1)\n   :cljs (def h 2))\n"]])

(deftest keep-rule-examples
  (doseq [[what in out] strip-examples]
    (testing what
      (is (= out (sc/strip in false)))
      (is (sc/same-code? in (sc/strip in false) false))
      (is (empty? (remove #(= :excuse-docstring (:kind %)) (sc/findings out false)))))))

(deftest comment-blocks-stay-where-allowed
  (is (= "(defn f [x] x)\n\n(comment\n  (f 1))\n"
         (sc/strip "(defn f [x] x)\n\n(comment\n  ;; try it\n  (f 1))\n" true))))

(deftest a-rewrite-that-changes-code-is-caught
  (is (not (sc/same-code? "(def x 1)\n" "(def x 2)\n" false)))
  (is (not (sc/same-code? "(defn ^:private f [x] x)\n" "(defn f [x] x)\n" false)) "metadata counts")
  (is (not (sc/same-code? "(defn f [^String x] x)\n" "(defn f [x] x)\n" false)) "a type hint counts")
  (is (not (sc/same-code? "(def v [1 2])\n" "(def v (1 2))\n" false)) "a vector isn't a list")
  (is (not (sc/same-code? "(defn f \"public\" [x] x)\n" "(defn f [x] x)\n" false))))

(deftest excuse-docstrings-are-found
  (is (= [:excuse-docstring]
         (map :kind (sc/findings "(defn f \"Sleeps, a workaround for a race.\" [] nil)\n" false))))
  (is (empty? (sc/findings "(defn f \"Waits for the frame.\" [] nil)\n" false))))

(deftest nested-comment-blocks-are-found
  (is (= [{:kind :comment-block :line 3 :text "(comment"}]
         (sc/findings "(defn f [x]\n  (println x)\n  (comment\n    (f 1))\n  x)\n" false))
      "a (comment …) inside a fn breaks the rule too")
  (is (empty? (sc/findings "(defn f [x]\n  (comment\n    (f 1))\n  x)\n" true))))

(deftest long-docstrings-are-found
  (is (= [:long-docstring]
         (map :kind (sc/findings "(defn f\n  \"a\n   b\n\n   c\n   d\"\n  [] nil)\n" false))))
  (is (empty? (sc/findings "(defn f\n  \"a\n   b\n\n   c\"\n  [] nil)\n" false)) "three non-blank lines fit")
  (is (empty? (sc/findings "(ns a\n  \"1\n   2\n   3\n   4\n   5\")\n" false)) "a namespace gets five")
  (is (empty? (sc/findings "(def s\n  \"1\n2\n3\n4\")\n" false)) "a def's string value is no docstring")
  (is (empty? (sc/findings "(defn f\n  \"a\n   b\n   c\n   d\"\n  [] nil)\n" false "src/laser_show/animation/safety.clj"))
      "the safety stage's docstrings change only with the owner's yes")
  (is (empty? (sc/findings "(defn guard-safety\n  \"a\n   b\n   c\n   d\"\n  [] nil)\n" false "src/laser_show/backend/multi_engine.clj"))))

(def ^:private repo-findings
  (delay (vec (for [path (sc/source-files sc/roots)
                    finding (sc/findings (slurp path) (contains? sc/comment-blocks-allowed path) path)]
                (assoc finding :path path)))))

(defn- breaks [kind]
  (for [{:keys [path line text] found :kind} @repo-findings
        :when (= kind found)]
    (str path ":" line ": " (first (str/split-lines (str text))))))

(deftest only-spec-citations
  (is (empty? (breaks :comment))
      "A `;` comment stays only when it cites a spec for a value, as in `; IDN-Stream §2.1: …`."))

(deftest no-private-docstrings
  (is (empty? (breaks :private-docstring))
      "Docstrings belong to public vars only."))

(deftest comment-blocks-only-in-user
  (is (empty? (breaks :comment-block))
      "(comment …) blocks live only in dev/user.clj."))

(deftest no-workaround-text
  (is (empty? (breaks :excuse-docstring))
      "No docstring excuses code as temporary: fix the cause instead."))

(deftest short-docstrings
  (is (empty? (breaks :long-docstring))
      "A namespace docstring takes at most 5 non-blank lines and a var's 3; a longer contract goes to docs/."))
