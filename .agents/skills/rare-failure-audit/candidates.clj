(ns candidates
  "Ranks the tests that stage a coincidence, for the rare-failure-audit skill."
  (:require [clojure.edn :as edn]
            [clojure.java.io :as io]
            [clojure.string :as str]))

(def signals
  "What a test does to stage a coincidence: each kind's pattern and its weight."
  [[:interrupt 3 #"\.interrupt\b|on-interrupted-thread|InterruptedException"]
   [:throw 2 #"\(throw\b|:fail\b|:error-with|-throws\b|failing-"]
   [:gate 2 #"\(promise\)|\bgated\b|CountDownLatch|:hold-until|\bhold!|:gate\b"]
   [:redef 1 #"with-redefs\s+\[(?!events/dispatch!)"]
   [:one-turn 2 nil]
   [:restart 2 #"events/retire!|events/new-instance!|\(app/start-test!|successor"]
   [:private 1 #"@#'|\(#'"]
   [:thread 1 #"\(future\b|\(Thread\.|Thread/start"]
   [:late 1 #"(?i)\b(late|stale|retired|orphan\w*|outlast\w*|gave up|gives up|under way|in flight|meanwhile|too late|superseded|outlives|queued behind|one render|re-?rendered)\b"]])

(def name-words
  "Words in a test's name or testing strings that join one condition to another."
  #"(?i)\b(while|during|mid|before|after|again|twice|until|then|late|stale|races?|interrupted|retired|outlasts?|behind|queued|fences?|old|too|supersed\w+)\b")

(def dont-flag
  "File patterns the audit never proposes to cut, with the reason: test-pyramid's, and its own."
  (into (mapv (fn [[pattern why]] [(re-pattern pattern) why])
              (get-in (edn/read-string (slurp "scripts/test_pyramid.edn")) [:dont-flag :test-files]))
        [[#"/idn/reference_test" "IDN oracle"]
         [#"_walk_test|_fuzz_test|_property_test" "seeded walk"]
         [#"/perf/" "scorecard"]]))

(defn- top-forms [file]
  (let [lines (str/split-lines (slurp file))]
    (->> (map-indexed vector lines)
         (reduce (fn [acc [i line]]
                   (if (str/starts-with? line "(")
                     (conj acc {:line (inc i) :text [line]})
                     (if (seq acc)
                       (update-in acc [(dec (count acc)) :text] conj line)
                       acc)))
                 [])
         (map (fn [{:keys [line text]}]
                (let [body (str/trimr (str/join "\n" text))
                      [_ definer nam] (re-find #"^\((\S+)\s+(?:\^(?:\{[^}]*\}|\S+)\s+)*([^\s\[\]()\"]+)" body)]
                  {:line line :definer definer :name nam :body body
                   :lines (count (str/split-lines body))}))))))

(defn- tokens [body]
  (set (re-seq #"[A-Za-z*!?<>=_+.-][A-Za-z0-9*!?<>=_+.'-]*" body)))

(defn- helpers-of [by-name form]
  (loop [todo [form] seen #{}]
    (if-let [f (peek todo)]
      (let [found (remove seen (filter by-name (tokens (:body f))))]
        (recur (into (pop todo) (map by-name) found) (into seen found)))
      (map by-name (disj seen (:name form))))))

(defn- form-at [text start]
  (loop [i start depth 0]
    (if (>= i (count text))
      (subs text start)
      (let [d (case (.charAt ^String text i) \( (inc depth) \) (dec depth) depth)]
        (if (zero? d) (subs text start (inc i)) (recur (inc i) (long d)))))))

(defn- one-turn? [text]
  (loop [from 0]
    (let [i (str/index-of text "(ui/on-fx-thread" from)]
      (cond (nil? i) false
            (< 1 (count (re-seq #"\(\.fire(?:Event)?\b|events/dispatch!" (form-at text i)))) true
            :else (recur (+ i 1))))))

(defn- kinds [text]
  (cond-> (set (for [[kind _ re] signals :when (and re (re-find re text))] kind))
    (one-turn? text) (conj :one-turn)))

(defn- words [{:keys [name body]}]
  (let [said (str (str/replace name "-" " ") " "
                  (str/join " " (map second (re-seq #"\(testing\s+(?:\(str\s+)?\"([^\"]*)\"" body))))]
    (frequencies (map str/lower-case (map first (re-seq name-words said))))))

(defn- score [own helped words]
  (let [weight (into {} (map (juxt first second)) signals)]
    (+ (reduce + (map weight own))
       (* 0.5 (reduce + (map weight (remove own helped))))
       (min 3 (count words)))))

(defn- read-times [path]
  (reduce (fn [acc [secs t]] (update acc t (fnil max 0.0) secs))
          {}
          (for [f (file-seq (io/file path))
                :when (re-matches #"test-times.*\.tsv" (.getName ^java.io.File f))
                line (str/split-lines (slurp f))
                :let [[s t] (str/split line #"\t")]
                :when (and t (parse-double s))]
            [(parse-double s) t])))

(defn rows
  "Every deftest under test/, highest score first."
  [times]
  (->> (for [root ["test" "scripts"]
             ^java.io.File f (file-seq (io/file root))
             :when (and (str/ends-with? (.getName f) ".clj") (or (= "test" root) (str/ends-with? (.getName f) "_test.clj")))
             :let [path (str/replace (.getPath f) "\\" "/")
                   forms (top-forms f)
                   nspace (some #(when (= "ns" (:definer %)) (:name %)) forms)
                   by-name (into {} (map (juxt :name identity))
                                 (filter #(some-> (:definer %) (str/starts-with? "def")) forms))
                   helpers (into {} (remove #(= "deftest" (:definer (val %)))) by-name)
                   deftests (filter #(= "deftest" (:definer %)) forms)
                   helped-by (into {} (map (juxt :name #(helpers-of helpers %))) deftests)
                   users (frequencies (mapcat #(map :name %) (vals helped-by)))]
             {:keys [definer name line body lines] :as form} forms
             :when (= "deftest" definer)
             :let [own (kinds body)
                   used (helped-by name)
                   helped (kinds (str/join "\n" (map :body used)))
                   said (words form)]]
         {:score (score own helped said) :file path :line line :test (str nspace "/" name)
          :lines (reduce + lines (map :lines (filter #(= 1 (users (:name %))) used))) :secs (get times (str nspace "/" name) 0.0)
          :own (vec (sort own)) :helpers (vec (sort (remove own helped))) :words (vec (sort (keys said)))
          :dont-flag (some (fn [[re why]] (when (re-find re path) why)) dont-flag)})
       (sort-by (juxt (comp - :score) (comp - :lines) :test))))

(defn- print-row [{:keys [score lines secs file line test own helpers words]}]
  (println (format "%4.1f %4d %6.2f  %s:%d  %s  %s%s  \"%s\"" (double score) lines (double secs) file line
                   (last (str/split test #"/")) (str/join "," (map name own))
                   (if (seq helpers) (str " (+" (str/join "," (map name helpers)) ")") "")
                   (str/join " " words))))

(let [opts (apply hash-map *command-line-args*)
      min-score (parse-double (get opts "--min" "5"))
      only (re-pattern (get opts "--files" "."))
      all (rows (read-times (get opts "--times" "test-results/ci-times")))
      listed (filter #(re-find only (:file %)) all)
      shown (filter #(and (>= (:score %) min-score) (not (:dont-flag %))) listed)]
  (println "score lines  secs  file:line  test  own signals (+helpers')  \"joining words\"")
  (run! print-row shown)
  (println (format "%d of %d tests at score %s or more (%d lines, %.0f s); %d more are don't-flag"
                   (count shown) (count listed) min-score
                   (reduce + (map :lines shown)) (double (reduce + (map :secs shown)))
                   (count (filter #(and (>= (:score %) min-score) (:dont-flag %)) listed)))))
