(ns laser-show.css.controls-test
  "The views' controls keep the class JavaFX gives them, no rule of a stylesheet has an
   empty value, and each view file keeps to its count of inline styles."
  (:require [cljfx.css :as css]
            [clojure.edn :as edn]
            [clojure.java.io :as io]
            [clojure.string :as str]
            [clojure.test :refer [deftest is]]
            [laser-show.css.components :as components]
            [laser-show.css.controls :as controls]
            [laser-show.css.cue-chain-editor :as chain-editor]
            [laser-show.css.forms :as forms]
            [laser-show.css.grid-cells :as grid-cells]
            [laser-show.css.layout :as layout]
            [laser-show.css.list :as list]
            [laser-show.css.rekordbox-import :as rekordbox]
            [laser-show.css.shows :as shows]
            [laser-show.css.theme :as theme]
            [laser-show.css.timeline :as timeline]
            [laser-show.css.title-bar :as title-bar]
            [laser-show.css.typography :as typography]
            [laser-show.css.vibes :as vibes]
            [laser-show.css.visual-editors :as visual-editors]
            [laser-show.css.zones :as zones]))

(def ^:private baseline-file "test-resources/inline-style-baseline.edn")

(def ^:private resolver
  (reify clojure.lang.LispReader$Resolver
    (currentNS [_] 'controls-test)
    (resolveClass [_ sym] sym)
    (resolveAlias [_ sym] sym)
    (resolveVar [_ sym] sym)))

(defn- view-forms
  [^java.io.File file]
  (binding [*read-eval* false
            *reader-resolver* resolver]
    (with-open [in (java.io.PushbackReader. (io/reader file))]
      (doall (take-while #(not= ::eof %) (repeatedly #(read {:eof ::eof :read-cond :allow} in)))))))

(def ^:private view-maps
  (delay
    (vec (for [^java.io.File file (file-seq (io/file "src/laser_show/views"))
               :when (str/ends-with? (.getName file) ".clj")
               form (tree-seq coll? seq (view-forms file))
               :when (map? form)]
           [(str/replace (str/replace (.getPath file) "\\" "/") "src/laser_show/views/" "") form]))))

(def ^:private own-class
  {:button "button"
   :menu-button "menu-button"
   :toggle-button "toggle-button"
   :split-menu-button "split-menu-button"
   :text-field "text-input"
   :check-box "check-box"
   :radio-button "radio-button"})

(def ^:private replaced-on-purpose #{"tab-btn" "group-collapse-btn" "group-ungroup-btn" "list-item-name-input" "group-name-input" "dialog-name-field"})

(defn- strings
  [form]
  (set (filter string? (tree-seq coll? seq form))))

(defn- lost-class
  [{control :fx/type :keys [style-class]}]
  (when-let [own (own-class (if (= 'commit-field/commit-field control) :text-field control))]
    (let [named (strings style-class)]
      (when (and (seq named) (not (some #{'style-class} (tree-seq coll? seq style-class))) (not (named own)) (not-any? replaced-on-purpose named))
        (str control " has " (pr-str style-class) ", without \"" own "\"")))))

(deftest controls-keep-their-javafx-class-test
  (is (= [] (vec (for [[file form] @view-maps
                       :let [problem (lost-class form)]
                       :when problem]
                   (str file ": " problem)))))
  (is (some? (lost-class {:fx/type :button :style-class ["primary"]})))
  (is (nil? (lost-class {:fx/type :button :style-class '(cond-> ["button"] x (conj "on"))})))
  (is (nil? (lost-class {:fx/type :button}))))

(deftest inline-styles-only-shrink-test
  (let [counts (frequencies (for [[file form] @view-maps :when (contains? form :style)] file))
        baseline (edn/read-string (slurp baseline-file))]
    (is (= baseline counts)
        "a style that isn't data is a class in css/; lower a file's count in the commit that removes one")))

(defn- empty-values
  [path style]
  (mapcat (fn [[k v]]
            (cond
              (map? v) (empty-values (conj path k) v)
              (or (nil? v) (and (coll? v) (some nil? v)) (and (string? v) (str/blank? v))) [(conj path k)]))
          style))

(deftest no-rule-has-an-empty-value-test
  (doseq [style [chain-editor/cue-chain-editor components/components controls/controls forms/forms
                 grid-cells/grid-cells layout/layout list/list rekordbox/rekordbox-import shows/shows
                 theme/theme timeline/timeline title-bar/menu-theme typography/typography vibes/vibes
                 visual-editors/visual-editors zones/zones]]
    (is (= [] (vec (empty-values [] (dissoc style ::css/url))))))
  (is (= [[".a" :-fx-text-fill]] (vec (empty-values [] {".a" {:-fx-text-fill nil}})))))
