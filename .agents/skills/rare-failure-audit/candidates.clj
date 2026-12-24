(require '[clojure.java.io :as io]
         '[clojure.string :as str])

(def signals
  "What a test does to stage a coincidence: each kind's pattern and its weight."
  [[:interrupt 3 #"\.interrupt\b|on-interrupted-thread|InterruptedException"]
   [:throw 2 #"\(throw\b|:fail\b|:error-with|-throws\b|failing-"]
   [:gate 2 #"\(promise\)|\bgated\b|CountDownLatch|:hold-until|\bhold!|:gate\b"]
   [:redef 1 #"with-redefs"]
   [:private 1 #"@#'|\(#'"]
   [:thread 1 #"\(future\b|\(Thread\.|Thread/start"]
   [:late 1 #"(?i)\b(late|stale|retired|orphan\w*|outlast\w*|gave up|gives up|under way|in flight|meanwhile|too late|superseded)\b"]])

(def name-words
  "Words in a test's name or testing strings that join one condition to another."
  #"(?i)\b(while|during|mid|before|after|again|twice|until|then|late|stale|races?|interrupted|retired|outlasts?)\b")

(def dont-flag
  "File patterns the audit never proposes to cut, with the reason."
  [[#"/animation/safety|/idn/frame_rules|/events/safety_guard|calibration_dark|not_a_frame_dark|dark_contract|/animation/test_pattern" "safety stage"]
   [#"/idn/reference_test" "IDN oracle"]
   [#"_walk_test|_fuzz_test|_property_test" "seeded walk"]
   [#"/perf/" "scorecard"]])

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

(defn- kinds [text]
  (set (for [[kind _ re] signals :when (re-find re text)] kind)))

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
  (->> (for [^java.io.File f (file-seq (io/file "test"))
             :when (str/ends-with? (.getName f) ".clj")
             :let [path (str/replace (.getPath f) "\\" "/")
                   forms (top-forms f)
                   nspace (some #(when (= "ns" (:definer %)) (:name %)) forms)
                   by-name (into {} (map (juxt :name identity))
                                 (filter #(some-> (:definer %) (str/starts-with? "def")) forms))]
             {:keys [definer name line body lines] :as form} forms
             :when (= "deftest" definer)
             :let [own (kinds body)
                   helped (kinds (str/join "\n" (map :body (helpers-of (into {} (remove #(= "deftest" (:definer (val %)))) by-name) form))))
                   said (words form)]]
         {:score (score own helped said) :file path :line line :test (str nspace "/" name)
          :lines lines :secs (get times (str nspace "/" name) 0.0)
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
