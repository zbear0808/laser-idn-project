(ns laser-show.css.colour-literals-test
  "No file under src/laser_show/views/ or css/ gains a colour literal: each
   keeps to its count in test-resources/colour-literal-baseline.edn, and a
   count only goes down (plans/2026-12-03-improvement-review/01-views-ui.md
   #9). css/theme.clj, where the colours are defined, isn't counted.

   A colour literal, in code the reader keeps (not a comment, a #_ form, a
   (comment …) form, a docstring or metadata), is:
   - a hex colour in a string: \"#808080\", in (Color/web \"#…\") too;
   - a colour JavaFX knows by name: a string that is one (\"white\"), one
     as a value in a style (\"-fx-text-fill: white;\"), Color/WHITE, or a
     keyword one after a colour key ({:color :white});
   - rgb(…), rgba(…), hsb(…) or hsl(…) of numbers in a string, and
     (Color/rgb 40 40 40) or another Color factory of numbers.
   transparent isn't one, as no theme could own it, and nor is a colour a
   view reads from data, such as a group's :color. palettes lists the
   colours that are data in the code itself.

   The files are read, never loaded."
  (:require [clojure.edn :as edn]
            [clojure.java.io :as io]
            [clojure.string :as str]
            [clojure.test :refer [deftest is testing]])
  (:import [java.lang.reflect Field Modifier]
           [javafx.scene.paint Color]))

(def ^:private baseline-file "test-resources/colour-literal-baseline.edn")

(def ^:private palettes
  "Colours that are data, not styling: a choice the user picks from, or one
   colour per corner, channel or axis that tells them apart. File, then the
   top-level form they are in, then how many of each literal there don't
   count: one more of it in the form counts, and so does styling beside a
   palette (an outline, a fill, a fallback)."
  {"laser_show/views/dialogs/zone_group_editor.clj"
   {'color-presets {"#808080" 1 "#4A90D9" 1 "#D94A4A" 1 "#4AD94A" 1 "#9B59B6" 1
                    "#E67E22" 1 "#1ABC9C" 1 "#F1C40F" 1 "#E91E63" 1 "#009688" 1}}
   "laser_show/views/components/visual_editors/custom_param_renderers.clj"
   {'corner-pin-visual-editor {"#FF5722" 1 "#4CAF50" 1 "#2196F3" 1 "#FFC107" 1}
    'curve-channel-color {"#FF5555" 1 "#55FF55" 1 "#5555FF" 1}}
   "laser_show/views/components/visual_editors/scale_canvas.clj"
   {'draw-handle {"#4CAF50" 1 "#2196F3" 1 "#FFC107" 1}}})

(def ^:private colour-names
  "The colours JavaFX knows by name (Color's constants), in lower case, but
   transparent."
  (disj (into #{}
              (comp (filter (fn [^Field f]
                              (and (Modifier/isStatic (.getModifiers f)) (= Color (.getType f)))))
                    (map #(str/lower-case (.getName ^Field %))))
              (.getFields Color))
        "transparent"))

(def ^:private hex #"#(?:[0-9A-Fa-f]{8}|[0-9A-Fa-f]{6}|[0-9A-Fa-f]{3,4})(?![0-9A-Za-z_])")

(def ^:private style-value
  "A word as a value in a style: after a colon, a comma or a parenthesis."
  #"[:,(]\s*([A-Za-z]+)(?![\w-])")

(def ^:private colour-function
  #"(?i)\b(?:rgba?|hsba?|hsla?)\(\s*[-+]?[\d.]+%?(?:\s*,\s*[-+]?[\d.]+%?)*\s*\)")

(defn- in-string
  "The colour literals in string s."
  [s]
  (concat (re-seq hex s)
          (when (colour-names s) [s])
          (keep (fn [[_ word]] (colour-names (str/lower-case word))) (re-seq style-value s))
          (re-seq colour-function s)))

(defn- color-class? [s]
  (contains? #{"Color" "javafx.scene.paint.Color"} s))

(defn- named-colour-symbol?
  "Color/WHITE, javafx.scene.paint.Color/WHITE."
  [x]
  (and (symbol? x) (color-class? (namespace x)) (contains? colour-names (str/lower-case (name x)))))

(def ^:private colour-factories #{"rgb" "color" "gray" "grayRgb" "hsb"})

(defn- numeric-colour?
  "(Color/rgb 40 40 40), (Color. 0.1 0.2 0.3 1.0): a colour made of numbers."
  [[head & args]]
  (and (symbol? head)
       (or (and (color-class? (namespace head)) (contains? colour-factories (name head)))
           (contains? #{"Color." "javafx.scene.paint.Color."} (str head)))
       (seq args)
       (every? number? args)))

(defn- colour-key? [k]
  (and (keyword? k) (some? (re-matches #"-fx-.*|.*(?:color|fill|stroke)" (name k)))))

(def ^:private def-forms '#{def defn defn- defmacro defmulti defprotocol})

(defn- docstring-index
  "The index of list form's docstring, or nil: ns's string after its name,
   or a def form's when more forms follow it ((def x \"#808080\") has none)."
  [[head _ doc :as form]]
  (when (string? doc)
    (when (or (= 'ns head) (and (contains? def-forms head) (> (count form) 3)))
      2)))

(defn- literals
  "The colour literals in form, as text: \"#808080\", \"white\",
   \"Color/BLACK\", \"(Color/rgb 40 40 40)\"."
  [form]
  (cond
    (string? form) (in-string form)
    (named-colour-symbol? form) [(str form)]
    (seq? form) (let [doc (docstring-index form)]
                  (cond
                    (= 'comment (first form)) nil
                    (numeric-colour? form) [(pr-str form)]
                    :else (mapcat (fn [i x] (when-not (= i doc) (literals x))) (range) form)))
    (map? form) (concat (for [[k v] form
                              :when (and (colour-key? k) (keyword? v) (contains? colour-names (name v)))]
                          (str v))
                        (mapcat literals (apply concat form)))
    (coll? form) (mapcat literals form)
    :else nil))

(def ^:private resolver
  "Resolves ::kw and ::alias/kw to plain keywords, so a file reads without
   loading its namespace."
  (reify clojure.lang.LispReader$Resolver
    (currentNS [_] 'colour-literals)
    (resolveClass [_ sym] sym)
    (resolveAlias [_ sym] sym)
    (resolveVar [_ sym] sym)))

(defn- read-forms
  "The top-level forms read from r, a java.io.Reader."
  [^java.io.Reader r]
  (binding [*read-eval* false
            *reader-resolver* resolver]
    (let [in (java.io.PushbackReader. r)]
      (doall (take-while #(not= ::eof %) (repeatedly #(read {:eof ::eof :read-cond :allow} in)))))))

(defn- file-forms
  "The top-level forms of the file at path, under src/."
  [path]
  (with-open [r (io/reader (io/file "src" path))]
    (read-forms r)))

(defn- form-name
  "What a top-level form is called: (defn name …)'s name, else nil."
  [form]
  (when (and (seq? form) (symbol? (second form)))
    (second form)))

(defn- counted
  "The colour literals that count in forms, the top-level forms of the file
   at path (under src/), each {:file :literal}: a palette's don't, as many
   of each as palettes allows in its form."
  [path forms]
  (for [form forms
        :let [allowed (get-in palettes [path (form-name form)] {})]
        [literal n] (frequencies (literals form))
        _ (range (- n (min n (get allowed literal 0))))]
    {:file path :literal literal}))

(defn- file-literals
  "The colour literals that count in the file at path (under src/)."
  [path]
  (counted path (file-forms path)))

(defn- scanned-files
  "The files the gate counts, as paths under src/."
  []
  (sort (for [dir ["src/laser_show/views" "src/laser_show/css"]
              ^java.io.File f (file-seq (io/file dir))
              :let [path (-> (.getPath f) (str/replace "\\" "/") (str/replace #"^src/" ""))]
              :when (and (.isFile f) (re-find #"\.cljc?$" path) (not= "laser_show/css/theme.clj" path))]
          path)))

(defn- lines-with
  "The numbers of the lines of the file at path (under src/) that have
   text: where a literal is, a docstring's or a palette's too."
  [path text]
  (with-open [r (io/reader (io/file "src" path))]
    (into [] (keep-indexed (fn [i line] (when (str/includes? line text) (inc i)))) (line-seq r))))

(defn- report
  "What fails, as lines to print: a file over its count, then each of its
   literals, how often it counts and the lines with its text ((where file
   literal)); a file under its count, to lower; an entry of a file with
   none, to delete. found: the literals that count; base: the baseline."
  [found base where]
  (let [counts (frequencies (map :file found))
        over (sort (for [[file n] counts :when (> n (get base file 0))] file))]
    (concat
     (mapcat (fn [file]
               (cons (str file " has " (counts file) " colour literal" (when (< 1 (counts file)) "s")
                          ", its baseline " (get base file 0)
                          ": use a theme colour (docs/CSS_COLOR_SYSTEM.md), don't raise the baseline.")
                     (for [[literal n] (sort-by key (frequencies (keep #(when (= file (:file %)) (:literal %)) found)))
                           :let [lines (where file literal)]]
                       (str "  " literal (when (< 1 n) (str " ×" n))
                            (when (seq lines) (str ", text on line" (when (next lines) "s") " " (str/join ", " lines)))))))
             over)
     (sort (for [[file n] base
                 :let [now (get counts file 0)]
                 :when (or (zero? now) (< now n))]
             (if (zero? now)
               (str "Lower the baseline: " file " now has none: delete its entry (" baseline-file ")")
               (str "Lower the baseline: " file " now has " now " (" baseline-file ")")))))))

(defn- baseline []
  (let [f (io/file baseline-file)]
    (if (.isFile f) (edn/read-string (slurp f)) {})))

(deftest no-file-over-its-colour-literal-count-test
  (let [errors (report (mapcat file-literals (scanned-files)) (baseline) lines-with)]
    (is (empty? errors) (str/join "\n" errors))))

(defn- found-in
  "The colour literals source, a string of Clojure, has, in order."
  [source]
  (vec (mapcat literals (read-forms (java.io.StringReader. source)))))

(deftest what-counts-as-a-colour-literal-test
  (doseq [[source expected]
          [["(def grey \"#808080\")" ["#808080"]]
           ["(.setFill gc (Color/web \"#FF000080\" 0.5))" ["#FF000080"]]
           ["{:style \"-fx-background-color: #2D2D2D; -fx-border-color: #3D3D3D;\"}" ["#2D2D2D" "#3D3D3D"]]
           ["(or (:color group) \"#888\")" ["#888"]]
           ["{:style \"-fx-text-fill: white; -fx-font-size: 11;\"}" ["white"]]
           ["{:-fx-text-fill \"white\"}" ["white"]]
           ["(.setFill gc Color/BLACK)" ["Color/BLACK"]]
           ["{:fx/type svg/icon :color :white}" [":white"]]
           ["(def grid (Color/rgb 40 40 40))" ["(Color/rgb 40 40 40)"]]
           ["(Color. 0.1 0.2 0.3 1.0)" ["(Color. 0.1 0.2 0.3 1.0)"]]
           ["{:-fx-effect \"dropshadow(gaussian, rgba(0,0,0,0.5), 8, 0, 0, 2)\"}" ["rgba(0,0,0,0.5)"]]
           ["(def x \"Its doc: #808080.\" \"#121212\")" ["#121212"]]
           ;; Not counted
           ["(defn f \"Draws it #808080 on white.\" [] 1)" []]
           ["(ns x \"Greys: #121212.\" (:require [y]))" []]
           [";; #808080\n(def x 1)" []]
           ["#_(def x \"#808080\") (def y 1)" []]
           ["(comment (.setFill gc Color/WHITE))" []]
           ["^{:doc \"#808080\"} {:a 1}" []]
           ["{:style \"-fx-background-color: transparent;\"} Color/TRANSPARENT" []]
           ["{:tabs [{:id :r :label \"Red\"}] :font-weight \"bold\"}" []]
           ["(.setFill gc (Color/web (:color group))) (Color/rgb r g b)" []]
           ["{:id :red :keys [:green :blue]} (css/red)" []]
           ["(str \"Cue #12 of #1234567\") #\"#[0-9a-f]{6}\"" []]
           ["{::style \"#808080\" :b ::css/x}" ["#808080"]]]]
    (is (= expected (found-in source)) source)))

(def ^:private a-file "laser_show/views/x.clj")

(defn- in-a-file [& literals] (mapv #(hash-map :file a-file :literal %) literals))

(defn- on-no-line [_ _] [])

(deftest report-test
  (testing "each file at its count: nothing"
    (is (= [] (vec (report (in-a-file "#808080" "white") {a-file 2} on-no-line)))))
  (testing "over its count: the file, then each literal, how often it counts and the lines with its text"
    (is (= [(str a-file " has 3 colour literals, its baseline 1: use a theme colour (docs/CSS_COLOR_SYSTEM.md), don't raise the baseline.")
            "  #808080 ×2, text on lines 3, 9"
            "  white, text on line 4"]
           (vec (report (in-a-file "white" "#808080" "#808080") {a-file 1}
                        (fn [_ literal] (if (= "white" literal) [4] [3 9])))))))
  (testing "a file with no entry may have none"
    (is (= [(str a-file " has 1 colour literal, its baseline 0: use a theme colour (docs/CSS_COLOR_SYSTEM.md), don't raise the baseline.")
            "  #808080"]
           (vec (report (in-a-file "#808080") {} on-no-line)))))
  (testing "under its count: lower it"
    (is (= [(str "Lower the baseline: " a-file " now has 1 (test-resources/colour-literal-baseline.edn)")]
           (vec (report (in-a-file "#808080") {a-file 2} on-no-line)))))
  (testing "none left, or an entry of 0: delete the entry"
    (doseq [n [1 0]]
      (is (= [(str "Lower the baseline: " a-file " now has none: delete its entry (test-resources/colour-literal-baseline.edn)")]
             (vec (report [] {a-file n} on-no-line)))
          (str "baseline " n)))))

(deftest palettes-name-what-is-there-test
  ;; An allowance a form no longer uses would let a later literal of that
  ;; value in uncounted
  (doseq [[path forms] palettes
          [form-symbol allowed] forms]
    (let [form (some #(when (= form-symbol (form-name %)) %) (file-forms path))
          found (frequencies (literals form))]
      (is (some? form) (str path " has no top-level " form-symbol ": take it off palettes"))
      (when form
        (doseq [[literal n] allowed]
          (is (<= n (get found literal 0))
              (str form-symbol " in " path " has " (get found literal 0) " " literal
                   ", palettes allows " n ": lower it")))))))

(deftest a-palette-is-exempt-only-as-often-as-it-is-listed-test
  (let [path "laser_show/views/components/visual_editors/scale_canvas.clj"
        counted-in #(mapv :literal (counted path (read-forms (java.io.StringReader. %))))]
    (is (= [] (counted-in "(defn- draw-handle [axis] (case axis :x \"#4CAF50\" :y \"#2196F3\"))")))
    (is (= ["#4CAF50" "#FFFFFF"]
           (counted-in "(defn- draw-handle [axis] [(case axis :x \"#4CAF50\") \"#4CAF50\" \"#FFFFFF\"])"))
        "a second #4CAF50 counts, and so does a colour the palette doesn't list")
    (is (= ["#4CAF50"] (counted-in "(defn- draw-axes [] \"#4CAF50\")")) "in another form it counts")))
