(ns tlc
  "The one TLC runner every verify skill uses: clj -M:tlc <skill dir> checks
  each spec in the folder that has a .cfg of the same name, prints each
  invariant's result with its trace in the step table's words, and the covered
  files changed since the skill's sync commit. Exit 0 when every invariant
  held, 1 when one breaks, 2 on a tool error. clj -M:tlc --jar prints the
  pinned jar's path. The record it reads: the
  create-formal-verification-skill skill."
  (:require [clojure.java.io :as io]
            [clojure.java.shell :as sh]
            [clojure.string :as str])
  (:import [java.io File]
           [java.net URI]
           [java.net.http HttpClient HttpClient$Redirect HttpRequest HttpResponse HttpResponse$BodyHandlers]
           [java.nio.file CopyOption Files StandardCopyOption]
           [java.nio.file.attribute FileAttribute]
           [java.security MessageDigest]
           [java.util HexFormat Locale]))

(def jar-version
  "The tla2tools release every verify skill runs."
  "1.7.4")

(def jar-url
  "Where the pinned jar comes from: it isn't on Maven Central."
  (str "https://github.com/tlaplus/tlaplus/releases/download/v" jar-version "/tla2tools.jar"))

(def jar-sha256
  "The pinned jar's sha256, checked on every run."
  "936a262061c914694dfd669a543be24573c45d5aa0ff20a8b96b23d01e050e88")

(defn- cache-dir []
  (io/file (System/getProperty "user.home") ".cache" "laser-show"))

(defn- sha256 [^File f]
  (.formatHex (HexFormat/of)
              (.digest (MessageDigest/getInstance "SHA-256") (Files/readAllBytes (.toPath f)))))

(defn- download! [^File target]
  (io/make-parents target)
  (let [part (io/file (str (.getPath target) ".part"))
        client (-> (HttpClient/newBuilder) (.followRedirects HttpClient$Redirect/NORMAL) .build)
        request (.build (HttpRequest/newBuilder (URI/create jar-url)))
        response (.send ^HttpClient client request (HttpResponse$BodyHandlers/ofFile (.toPath part)))]
    (when-not (= 200 (.statusCode ^HttpResponse response))
      (.delete part)
      (throw (ex-info (str "downloading " jar-url " gave HTTP " (.statusCode ^HttpResponse response)) {})))
    (Files/move (.toPath part) (.toPath target)
                (into-array CopyOption [StandardCopyOption/REPLACE_EXISTING]))))

(defn jar-file
  "The pinned tla2tools jar in dir (~/.cache/laser-show/ with no argument),
  downloaded when missing. Its sha256 is checked every time: a jar that
  doesn't match is deleted and this throws, before any Java starts."
  ([] (jar-file (cache-dir)))
  ([dir]
   (let [f (io/file dir (str "tla2tools-" jar-version ".jar"))]
     (when-not (.isFile f)
       (download! f))
     (let [got (sha256 f)]
       (when-not (= jar-sha256 got)
         (.delete f)
         (throw (ex-info (str (.getPath f) " has sha256 " got ", not the pinned " jar-sha256 ": deleted it")
                         {:file (.getPath f) :sha256 got}))))
     f)))

(def ^:private invariant-section
  #"(?s)\bINVARIANTS?\b(.*?)(?=\b(?:INIT|NEXT|SPECIFICATION|INVARIANTS?|PROPERT(?:Y|IES)|CONSTANTS?|CONSTRAINTS?|ACTION_CONSTRAINTS?|SYMMETRY|VIEW|CHECK_DEADLOCK|POSTCONDITION|ALIAS)\b|\z)")

(defn- strip-cfg-comments [text]
  (-> text
      (str/replace #"(?s)\(\*.*?\*\)" " ")
      (str/replace #"\\\*[^\n]*" "")))

(defn cfg-invariants
  "The invariants a TLC config names, in order."
  [text]
  (vec (mapcat (fn [[_ names]] (str/split (str/trim names) #"[\s,]+"))
               (remove #(str/blank? (second %)) (re-seq invariant-section (strip-cfg-comments text))))))

(defn without-invariants
  "The TLC config text with the named invariants dropped, the rest kept."
  [text dropped]
  (let [kept (remove (set dropped) (cfg-invariants text))
        others (str/replace (strip-cfg-comments text) invariant-section "")]
    (str (str/trimr others) "\n" (when (seq kept) (str "INVARIANT " (str/join " " kept) "\n")))))

(defn- parse-long-commas [s]
  (parse-long (str/replace s "," "")))

(defn- state-vars [lines]
  (let [joined (reduce (fn [acc ^String l]
                         (if (and (seq acc) (re-find #"^\s" l))
                           (conj (pop acc) (str (peek acc) " " (str/trim l)))
                           (conj acc l)))
                       [] lines)]
    (into (array-map)
          (for [l joined
                :let [[_ k v] (re-matches #"(?s)(?:/\\ )?(\S+) = (.*)" l)]
                :when k]
            [k v]))))

(defn- blocks [lines]
  (->> lines
       (partition-by str/blank?)
       (remove #(str/blank? (first %)))))

(defn- trace-steps [lines]
  (vec (for [[header & body] (blocks lines)
             :let [[_ action line] (re-matches #"State \d+: <(Initial predicate|\S+)(?: line (\d+).*)?>" header)]
             :when action]
         {:action action
          :line (some-> line parse-long)
          :vars (state-vars body)})))

(defn- error-lines [lines]
  (->> lines
       (drop-while #(not (re-find #"^(?:Error:|\*\*\*)" %)))
       (remove #(re-find #"^(?:Finished in|Starting\.\.\.)" %))
       (remove str/blank?)
       (take 20)
       vec))

(defn read-output
  "TLC 2.19's text output, read: {:version, :states (distinct states found),
  :violation {:invariant :trace [{:action :line :vars}]} when an invariant
  broke, :passed? when TLC found no error, :error (TLC's error lines) for
  anything else."
  [text]
  (let [lines (str/split-lines text)
        version (some #(second (re-find #"^TLC2 Version (\S+)" %)) lines)
        states (or (some #(some-> (re-find #"([\d,]+) distinct states? found" %) second parse-long-commas) lines)
                   (some #(some-> (re-find #"initial states: ([\d,]+) distinct" %) second parse-long-commas) lines))
        [_ invariant initial?] (some #(re-find #"^Error: Invariant (\S+) is violated( by the initial state)?" %) lines)
        after (fn [re] (rest (drop-while #(not (re-find re %)) lines)))
        passed? (some #(str/starts-with? % "Model checking completed. No error has been found.") lines)]
    (cond-> {:version version :states states}
      (and invariant initial?)
      (assoc :violation {:invariant invariant
                         :trace [{:action "Initial predicate" :line nil
                                  :vars (state-vars (take-while (complement str/blank?)
                                                                (after #"^Error: Invariant \S+ is violated by")))}]})
      (and invariant (not initial?))
      (assoc :violation {:invariant invariant :trace (trace-steps (after #"^Error: The behavior up to this point is"))})
      (and (not invariant) passed?) (assoc :passed? true)
      (and (not invariant) (not passed?)) (assoc :error (error-lines lines)))))

(defn- java-bin []
  (str (System/getProperty "java.home") File/separator "bin" File/separator "java"))

(defn- delete-tree! [^File f]
  (doseq [^File x (reverse (file-seq f))]
    (.delete x)))

(defn- tlc! [^File jar ^File run-dir spec-name cfg-name]
  (let [{:keys [out err]} (sh/sh (java-bin) "-XX:+UseParallelGC" "-cp" (.getPath jar) "tlc2.TLC"
                                 "-workers" "1" "-deadlock" "-config" cfg-name
                                 "-metadir" (.getPath (io/file run-dir "meta"))
                                 (str spec-name ".tla")
                                 :dir run-dir)]
    (read-output (str out err))))

(defn- copy-specs! [^File from ^File to]
  (doseq [^File f (.listFiles from)
          :when (str/ends-with? (.getName f) ".tla")]
    (io/copy f (io/file to (.getName f)))))

(defn- spec-name [^File tla]
  (str/replace (.getName tla) #"\.tla$" ""))

(defn run-spec
  "TLC on tla-file with its same-named .cfg, one worker, no deadlock check, in
  a temp folder (the specs beside it copied in), so nothing is written beside
  it. Each invariant that breaks is dropped and TLC runs again, so every
  invariant gets a result: {:spec :version :states :seconds :results
  [{:invariant :holds? :trace}]}, with :error when TLC stopped on anything
  but a broken invariant."
  [tla-file]
  (let [tla (io/file tla-file)
        jar (jar-file)
        cfg-text (slurp (io/file (.getParentFile (.getAbsoluteFile tla)) (str (spec-name tla) ".cfg")))
        run-dir (.toFile (Files/createTempDirectory "tlc-" (make-array FileAttribute 0)))
        start (System/nanoTime)]
    (try
      (copy-specs! (.getParentFile (.getAbsoluteFile tla)) run-dir)
      (loop [broken [] runs []]
        (spit (io/file run-dir "run.cfg") (without-invariants cfg-text (map :invariant broken)))
        (let [out (tlc! jar run-dir (spec-name tla) "run.cfg")
              runs (conj runs out)
              broken (cond-> broken
                       (:violation out) (conj {:invariant (get-in out [:violation :invariant])
                                               :holds? false
                                               :trace (get-in out [:violation :trace])}))
              left (remove (set (map :invariant broken)) (cfg-invariants cfg-text))]
          (if (and (:violation out) (seq left))
            (recur broken runs)
            (cond-> {:spec (spec-name tla)
                     :version (:version out)
                     :complete? (boolean (:passed? out))
                     :states (when-let [counts (seq (keep :states runs))] (apply max counts))
                     :seconds (/ (- (System/nanoTime) start) 1e9)
                     :results (let [by-name (into {} (map (juxt :invariant identity) broken))]
                                (vec (for [i (cfg-invariants cfg-text)]
                                       (or (by-name i) {:invariant i :holds? (boolean (:passed? out))}))))}
              (:error out) (assoc :error (:error out))))))
      (finally
        (delete-tree! run-dir)))))

(defn- table-rows [text header-re]
  (let [lines (str/split-lines text)]
    (->> lines
         (drop-while #(not (re-find header-re %)))
         (drop 2)
         (take-while #(str/starts-with? (str/trim %) "|"))
         (map (fn [l] (mapv str/trim (-> (str/trim l) (subs 1) (str/replace #"\|\s*$" "") (str/split #"\|"))))))))

(defn- unticked [s]
  (str/trim (str/replace s "`" "")))

(defn- skill-text [skill-dir]
  (let [f (io/file skill-dir "SKILL.md")]
    (when (.isFile f) (slurp f))))

(defn labels
  "The skill's step table as {action-name step}: each row of the table in
  skill-dir/SKILL.md whose header starts | Action | Step in the code |, every
  backticked name in its first cell (or each / separated name when none is
  backticked) mapped to its second cell with the backticks dropped. nil when
  the skill has no step table."
  [skill-dir]
  (when-let [text (skill-text skill-dir)]
    (let [rows (table-rows text #"^\s*\|\s*Action\s*\|\s*Step in the code\s*\|")]
      (when (seq rows)
        (into {} (for [[actions step] rows
                       :let [ticked (map second (re-seq #"`([^`]+)`" actions))]
                       a (if (seq ticked) ticked (map str/trim (str/split actions #"/")))
                       :when (seq a)]
                   [a (unticked step)]))))))

(defn properties
  "The skill's invariant table as {invariant property}: the rows of the table
  whose header starts | Invariant | Property |, each name in the first cell
  mapped to the second cell with the backticks dropped."
  [skill-dir]
  (when-let [text (skill-text skill-dir)]
    (into {} (for [[invariant property] (table-rows text #"^\s*\|\s*Invariant\s*\|\s*Property\s*\|")]
               [(unticked invariant) (unticked property)]))))

(defn coverage
  "The skill's sync commit and covered paths: {:sync sha :covers [path]}. The
  Sync: line's first word is the commit; the Covers: line and the indented
  lines under it are comma-separated items, each one's first word a path (an
  item with no / and no extension, such as a section mark, is skipped)."
  [skill-dir]
  (when-let [text (skill-text skill-dir)]
    (let [lines (str/split-lines text)
          sync (some #(second (re-find #"^\s*Sync:\s*`?([0-9a-f]{7,40})" %)) lines)
          [covers-line & more] (drop-while #(not (re-find #"^\s*Covers:" %)) lines)
          covers (when covers-line
                   (str/join " " (cons (str/replace covers-line #"^\s*Covers:" "")
                                       (take-while #(re-find #"^\s+\S" %) more))))]
      {:sync sync
       :covers (vec (for [item (some-> covers (str/split #","))
                          :let [path (first (str/split (unticked item) #"\s+"))]
                          :when (and (seq path) (re-find #"/|\.\w+$" path))]
                      path))})))

(defn stale
  "The covered code changed since the skill's sync commit, from git in the
  current folder: {:sync :commits [oneline] :files [path] :gone [path]}
  (files compares the working tree, so an edit not yet committed shows),
  {:error why} when the sync commit isn't one here, nil when the skill has
  no Sync: line."
  [skill-dir]
  (let [{:keys [sync covers]} (coverage skill-dir)]
    (when sync
      (let [git (fn [& args] (apply sh/sh "git" args))
            check (git "rev-parse" "--verify" "--quiet" (str sync "^{commit}"))]
        (if-not (zero? (:exit check))
          {:sync sync :error (str "the sync commit " sync " isn't a commit here")}
          {:sync sync
           :commits (vec (remove str/blank? (str/split-lines (:out (apply git "log" "--oneline" (str sync "..HEAD") "--" covers)))))
           :files (vec (remove str/blank? (str/split-lines (:out (apply git "diff" "--name-only" sync "--" covers)))))
           :gone (vec (remove #(.exists (io/file %)) covers))})))))

(defn- fmt-states [n]
  (String/format Locale/ROOT "%,d" (object-array [n])))

(defn- pad [s n]
  (let [s (str s)]
    (str s (apply str (repeat (- n (count s)) " ")))))

(defn- changed-vars [before after]
  (str/join ", " (for [[k v] after :when (not= v (get before k))] (str k " = " v))))

(defn- trace-lines [trace step-labels]
  (let [steps (rest trace)
        width (+ 2 (apply max 0 (map (comp count :action) steps)))
        indent (apply str (repeat (+ 9 width) " "))]
    (concat
     [(str "     start " (changed-vars {} (:vars (first trace))))]
     (mapcat (fn [i {:keys [action vars]} before]
               (let [label (get step-labels action)]
                 (cons (str "     " (pad (str (inc i) ".") 4) (pad action width)
                            (cond label label
                                  step-labels "(no row in the step table: a modelling error)"
                                  :else ""))
                       (let [c (changed-vars (:vars before) vars)]
                         (when (seq c) [(str indent c)])))))
             (range) steps trace))))

(defn- result-name [invariant props]
  (if-let [p (get props invariant)] (str invariant " (" p ")") invariant))

(defn- spec-lines [{:keys [spec states complete? seconds results error]} step-labels props]
  (let [width (+ 2 (apply max 0 (map #(count (result-name (:invariant %) props)) results)))]
    (concat
     [(str spec ": " (if states (str (fmt-states states) " states") "states not counted")
           (when (and states (not complete?)) " to the last break") ", " (String/format Locale/ROOT "%.1f s" (object-array [seconds])))]
     (mapcat (fn [{:keys [invariant holds? trace]}]
               (cond
                 holds? [(str "  " (pad (result-name invariant props) width) "holds")]
                 trace (cons (str "  " (pad (result-name invariant props) width)
                                  (if (= 1 (count trace))
                                    "BREAKS in the initial state:"
                                    (str "BREAKS in " (dec (count trace)) " steps:")))
                             (trace-lines trace step-labels))
                 :else [(str "  " (pad (result-name invariant props) width) "not checked")]))
             results)
     (when error
       (cons "  TLC stopped on an error:" (map #(str "    " %) error))))))

(defn- stale-lines [stale-result]
  (cond
    (nil? stale-result) ["No Sync: line in the skill: covered code can't be checked for changes"]
    (:error stale-result) [(str "Covered code: " (:error stale-result))]
    (every? empty? (map stale-result [:commits :files :gone]))
    [(str "Covered code changed since sync " (:sync stale-result) ": none")]
    :else (concat [(str/trimr (str "Covered code changed since sync " (:sync stale-result) ": "
                                   (str/join ", " (:files stale-result))))]
                  (map #(str "  " %) (:commits stale-result))
                  (map #(str "  gone: " %) (:gone stale-result)))))

(defn exit-code
  "0 when every invariant of every spec held, 2 when a spec stopped on an
  error or the sync commit is unknown (some invariant went unchecked), 1 when
  an invariant broke."
  [runs stale-result]
  (cond
    (or (empty? runs) (some :error runs) (:error stale-result)) 2
    (some #(not (:holds? %)) (mapcat :results runs)) 1
    :else 0))

(defn report
  "The text clj -M:tlc prints for runs (run-spec's results), the step table's
  labels, the invariant table's properties and stale's result."
  [runs step-labels props stale-result]
  (str/join "\n"
            (concat
             [(str "TLC " (some :version runs) " (tla2tools " jar-version ", sha256 " (subs jar-sha256 0 8) "…), 1 worker")]
             (when-not step-labels ["No step table in the skill: traces show TLA+ names only"])
             (mapcat #(spec-lines % step-labels props) runs)
             (stale-lines stale-result)
             [""])))

(defn- specs-in [skill-dir]
  (sort-by #(.getName ^File %)
           (for [^File f (.listFiles (io/file skill-dir))
                 :when (and (str/ends-with? (.getName f) ".tla")
                            (.isFile (io/file skill-dir (str (spec-name f) ".cfg"))))]
             f)))

(defn- run [skill-dir]
  (let [specs (specs-in skill-dir)]
    (if (empty? specs)
      (do (println (str "No spec with a .cfg of the same name in " skill-dir)) 2)
      (let [runs (mapv run-spec specs)
            stale-result (stale skill-dir)]
        (print (report runs (labels skill-dir) (properties skill-dir) stale-result))
        (exit-code runs stale-result)))))

(defn -main
  "clj -M:tlc <skill dir> runs every spec there and prints the report;
  clj -M:tlc --jar prints the pinned jar's path."
  [& args]
  (let [code (try
               (case (first args)
                 nil (do (println "Use: clj -M:tlc <skill dir> | --jar") 2)
                 "--jar" (do (println (.getPath ^File (jar-file))) 0)
                 (run (first args)))
               (catch clojure.lang.ExceptionInfo e
                 (println (ex-message e))
                 2))]
    (flush)
    (shutdown-agents)
    (System/exit code)))
