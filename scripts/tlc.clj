(ns tlc
  "The TLC runner every verify skill uses: clj -M:tlc <skill dir> checks each spec with a
  same-named .cfg, tells each trace in the step table's words, compares each result with its
  Recorded cell and lists covered files changed since the sync commit; exit 0 all held, 1
  known breaks only, 3 a result not as recorded, 2 a tool error. clj -M:tlc --jar prints the
  jar. The record it reads, and the codes: the create-formal-verification-skill skill."
  (:require [clojure.java.io :as io]
            [clojure.java.shell :as sh]
            [clojure.string :as str])
  (:import [java.io File]
           [java.net URI]
           [java.net.http HttpClient HttpClient$Redirect HttpRequest HttpResponse HttpResponse$BodyHandlers]
           [java.nio.file AtomicMoveNotSupportedException CopyOption Files OpenOption Path StandardCopyOption StandardOpenOption]
           [java.nio.file.attribute FileAttribute]
           [java.nio.charset StandardCharsets]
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

(defn- hex-sha256 [^bytes b]
  (.formatHex (HexFormat/of) (.digest (MessageDigest/getInstance "SHA-256") b)))

(defn- sha256 [^File f]
  (hex-sha256 (Files/readAllBytes (.toPath f))))

(defn- http-fetch! [^Path to]
  (let [client (-> (HttpClient/newBuilder) (.followRedirects HttpClient$Redirect/NORMAL) .build)
        request (.build (HttpRequest/newBuilder (URI/create jar-url)))
        response (.send ^HttpClient client request (HttpResponse$BodyHandlers/ofFile to (into-array OpenOption [StandardOpenOption/WRITE StandardOpenOption/TRUNCATE_EXISTING])))]
    (when-not (= 200 (.statusCode ^HttpResponse response))
      (throw (ex-info (str "downloading " jar-url " gave HTTP " (.statusCode ^HttpResponse response)) {})))))

(defn- sha-mismatch [^File f got]
  (ex-info (str (.getPath f) " has sha256 " got ", not the pinned " jar-sha256 ": deleted it")
           {:file (.getPath f) :sha256 got}))

(defn- publish! [^Path from ^Path to]
  (try
    (Files/move from to (into-array CopyOption [StandardCopyOption/ATOMIC_MOVE]))
    (catch AtomicMoveNotSupportedException _
      (Files/move from to (into-array CopyOption [StandardCopyOption/REPLACE_EXISTING])))))

(defn- download! [^File target fetch!]
  (io/make-parents target)
  (let [part (Files/createTempFile (.toPath (.getParentFile target)) (str (.getName target) ".")
                                   ".part" (make-array FileAttribute 0))]
    (try
      (fetch! part)
      (let [got (sha256 (.toFile part))]
        (when-not (= jar-sha256 got)
          (throw (sha-mismatch (.toFile part) got))))
      (publish! part (.toPath target))
      (finally
        (Files/deleteIfExists part)))))

(defn jar-file
  "The pinned tla2tools jar in dir (~/.cache/laser-show/ by default); when missing, fetch! (an
  HTTP GET by default) writes a temp file beside it, moved in atomically once its sha256
  matches. A cached jar whose sha256 doesn't match is deleted and this throws."
  ([] (jar-file (cache-dir) http-fetch!))
  ([dir fetch!]
   (let [f (io/file dir (str "tla2tools-" jar-version ".jar"))]
     (if (.isFile f)
       (let [got (sha256 f)]
         (when-not (= jar-sha256 got)
           (.delete f)
           (throw (sha-mismatch f got))))
       (download! f fetch!))
     f)))

(def ^:private cfg-keywords
  #{"CONSTANT" "CONSTANTS" "CONSTRAINT" "CONSTRAINTS" "ACTION_CONSTRAINT" "ACTION_CONSTRAINTS"
    "INIT" "NEXT" "SPECIFICATION" "INVARIANT" "INVARIANTS" "PROPERTY" "PROPERTIES"
    "SYMMETRY" "VIEW" "CHECK_DEADLOCK" "POSTCONDITION" "ALIAS"})

(defn- block-comment-end [^String text start]
  (loop [i (+ start 2) depth 1]
    (cond
      (>= i (count text)) i
      (.startsWith text "*)" i) (if (= 1 depth) (+ i 2) (recur (+ i 2) (dec depth)))
      (.startsWith text "(*" i) (recur (+ i 2) (inc depth))
      :else (recur (inc i) depth))))

(defn- string-end [^String text start]
  (loop [i (inc start)]
    (cond
      (>= i (count text)) i
      (= \\ (.charAt text i)) (recur (+ i 2))
      (= \" (.charAt text i)) (inc i)
      :else (recur (inc i)))))

(defn- word-char? [c]
  (or (Character/isLetterOrDigit (char c)) (= \_ c)))

(defn- word-end [^String text start]
  (loop [i start]
    (if (and (< i (count text)) (word-char? (.charAt text i))) (recur (inc i)) i)))

(defn- cfg-words [^String text]
  (loop [i 0 words []]
    (if (>= i (count text))
      words
      (let [c (.charAt text i)]
        (cond
          (.startsWith text "\\*" i) (recur (let [j (.indexOf text "\n" (int i))] (if (neg? j) (count text) j)) words)
          (.startsWith text "(*" i) (recur (block-comment-end text i) words)
          (= \" c) (recur (string-end text i) words)
          (word-char? c) (let [j (word-end text i)]
                           (recur j (conj words {:text (subs text i j) :start i :end j})))
          :else (recur (inc i) words))))))

(defn- invariant-clauses [text]
  (->> (cfg-words text)
       (reduce (fn [clauses w]
                 (cond
                   (cfg-keywords (:text w)) (conj clauses {:keyword w :names []})
                   (seq clauses) (update-in clauses [(dec (count clauses)) :names] conj w)
                   :else clauses))
               [])
       (filter #(#{"INVARIANT" "INVARIANTS"} (get-in % [:keyword :text])))))

(defn cfg-invariants
  "The invariants a TLC config's INVARIANT and INVARIANTS clauses name, in order, each once."
  [text]
  (vec (distinct (map :text (mapcat :names (invariant-clauses text))))))

(defn without-invariants
  "The TLC config text with each named invariant cut out of its clause, and a clause left
  empty cut too: strings, comments and other clauses stay as written."
  [text dropped]
  (let [dropped (set dropped)
        spans (mapcat (fn [{:keys [keyword names]}]
                        (let [gone (filter #(dropped (:text %)) names)]
                          (if (and (seq gone) (= (count gone) (count names))) (cons keyword gone) gone)))
                      (invariant-clauses text))]
    (reduce (fn [t {:keys [start end]}] (str (subs t 0 start) (subs t end)))
            text
            (sort-by :start > spans))))

(defn- parse-long-commas [s]
  (parse-long (str/replace s "," "")))

(defn- joined-lines [lines]
  (reduce (fn [acc ^String l]
            (if (and (seq acc) (re-find #"^\s" l))
              (conj (pop acc) (str (peek acc) " " (str/trim l)))
              (conj acc l)))
          [] lines))

(defn- state-vars [lines]
  (let [pairs (for [l (joined-lines lines)]
                (when-let [[_ k v] (re-matches #"(?s)(?:/\\ )?(\S+) = (.*)" l)] [k v]))]
    (when (and (seq pairs) (every? some? pairs))
      (into (array-map) pairs))))

(defn- blocks [lines]
  (->> lines
       (partition-by str/blank?)
       (remove #(str/blank? (first %)))))

(defn- trace-steps [lines]
  (let [steps (vec (for [[header & body] (blocks lines)]
                     (let [[_ n action line] (re-matches #"State (\d+): <(Initial predicate|\S+)(?: line (\d+).*)?>" header)]
                       {:n (some-> n parse-long) :action action :line (some-> line parse-long) :vars (state-vars body)
                        :header header})))
        problem (if (empty? steps)
                  "the trace has no states"
                  (some (fn [[i {:keys [n action vars header]}]]
                          (cond
                            (nil? n) (str "the state header \"" header "\" isn't TLC's")
                            (not= n (inc i)) (str "the trace jumps to state " n " after " i)
                            (not= (zero? i) (= "Initial predicate" action)) (str "state " n " is " action)
                            (nil? vars) (str "state " n " has no variables TLC's way")))
                        (map-indexed vector steps)))]
    (if problem
      {:problem problem}
      {:steps (mapv #(dissoc % :n :header) steps)})))

(defn- tlc-lines [lines]
  (let [from-error (drop-while #(not (re-find #"^(?:Error:|\*\*\*)" %)) lines)]
    (->> (if (seq from-error) from-error (take-last 20 lines))
         (remove #(re-find #"^(?:Finished in|Starting\.\.\.)" %))
         (remove str/blank?)
         (take 20))))

(defn- tool-error [why {:keys [exit out err]}]
  (vec (concat (when why [why])
               (tlc-lines (str/split-lines out))
               (take-last 10 (remove str/blank? (str/split-lines err)))
               [(str "TLC exited " exit)])))

(def ^:private violation-safety-exit 12)

(defn- read-violation [lines]
  (let [[_ [header & after]] (split-with #(not (re-find #"^Error: Invariant \S+ is violated" %)) lines)
        [_ invariant initial?] (re-matches #"Error: Invariant (\S+) is violated(?:( by the initial state:)|\.)" header)
        ends? #(re-find #"^(?:[\d,]+ states generated|Finished in)" %)]
    (cond
      (nil? invariant) {:why (str "TLC's violation line \"" header "\" isn't one it prints")}
      initial? (let [[state rest-lines] (split-with (complement str/blank?) after)
                     vars (state-vars state)]
                 (if (and vars (some ends? rest-lines))
                   {:invariant invariant :trace [{:action "Initial predicate" :line nil :vars vars}]}
                   {:why "the initial state's trace is cut short"}))
      :else (let [[_ & trace-on] (drop-while #(not= "Error: The behavior up to this point is:" %) after)
                  [trace tail] (split-with (complement ends?) trace-on)
                  {:keys [problem steps]} (when (seq tail) (trace-steps trace))]
              (cond
                (empty? tail) {:why "the trace is cut short: no line ends it"}
                problem {:why (str "the trace is malformed: " problem)}
                :else {:invariant invariant :trace steps})))))

(defn read-output
  "TLC 2.19's {:exit :out :err} as {:version :states}, plus :violation {:invariant :trace
  [{:action :line :vars}]} for exit 12 and a whole trace, :passed? for exit 0 and TLC's
  completion banner, else :error, the lines that say why."
  [{:keys [exit out] :as result}]
  (let [lines (str/split-lines out)
        version (some #(second (re-find #"^TLC2 Version (\S+)" %)) lines)
        states (or (last (keep #(some-> (re-find #"([\d,]+) distinct states? found" %) second parse-long-commas) lines))
                   (some #(some-> (re-find #"initial states: ([\d,]+) distinct" %) second parse-long-commas) lines))
        violated? (some #(re-find #"^Error: Invariant \S+ is violated" %) lines)
        violation (when (and violated? (= violation-safety-exit exit)) (read-violation lines))
        passed? (and (= 0 exit) (not violated?)
                     (some #(str/starts-with? % "Model checking completed. No error has been found.") lines))]
    (merge {:version version :states states}
           (cond
             (:invariant violation) {:violation violation}
             passed? {:passed? true}
             :else {:error (tool-error (:why violation) result)}))))

(defn java-bin
  "The java launcher under java-home: bin/java, or bin\\java.exe when os-name is Windows."
  [java-home os-name]
  (str (io/file java-home "bin" (if (str/starts-with? (str/lower-case os-name) "windows") "java.exe" "java"))))

(defn- delete-tree! [^File f]
  (doseq [^File x (reverse (file-seq f))]
    (.delete x)))

(defn- tlc! [^File jar ^File run-dir spec-name cfg-name meta-name]
  (sh/sh (java-bin (System/getProperty "java.home") (System/getProperty "os.name"))
         "-XX:+UseParallelGC" "-cp" (.getPath jar) "tlc2.TLC"
         "-workers" "1" "-deadlock" "-config" cfg-name
         "-metadir" (.getPath (io/file run-dir meta-name))
         (str spec-name ".tla")
         :dir run-dir))

(defn- copy-specs! [^File from ^File to]
  (doseq [^File f (.listFiles from)
          :when (re-find #"\.(?:tla|cfg)$" (.getName f))]
    (io/copy f (io/file to (.getName f)))))

(defn- spec-name [^File tla]
  (str/replace (.getName tla) #"\.tla$" ""))

(defn check-spec
  "spec checked by (run-tlc! cfg-text n), TLC's {:exit :out :err}, rerun without each
  invariant that breaks: {:spec :version :states :complete? :results [{:invariant :holds?
  :trace}]}, :error when TLC stopped on anything but an unchecked configured invariant."
  [spec cfg-text run-tlc!]
  (let [configured (cfg-invariants cfg-text)]
    (loop [cfg cfg-text broken [] runs []]
      (let [raw (run-tlc! cfg (count runs))
            out (read-output raw)
            runs (conj runs out)
            {:keys [invariant] :as violation} (:violation out)
            unchecked (remove (set (map :invariant broken)) configured)
            known? (some #{invariant} unchecked)
            broken (cond-> broken known? (conj (assoc violation :holds? false)))
            error (cond
                    (:error out) (:error out)
                    (and violation (not known?))
                    (tool-error (str "TLC says " invariant " broke, which the .cfg doesn't name as an INVARIANT"
                                     " still unchecked (a PROPERTY, or one reported already)")
                                raw))]
        (if (and known? (not error) (next unchecked))
          (recur (without-invariants cfg [invariant]) broken runs)
          (cond-> {:spec spec
                   :version (:version out)
                   :complete? (boolean (:passed? out))
                   :states (when-let [counts (seq (keep :states runs))] (apply max counts))
                   :results (let [by-name (into {} (map (juxt :invariant identity) broken))]
                              (vec (for [i configured]
                                     (or (by-name i) {:invariant i :holds? (:passed? out)}))))}
            error (assoc :error error)))))))

(defn run-spec
  "check-spec on tla-file and its same-named .cfg, by TLC in a temp copy of its folder, with
  the :seconds it took."
  [tla-file]
  (let [tla (io/file tla-file)
        dir (.getParentFile (.getAbsoluteFile tla))
        jar (jar-file)
        spec (spec-name tla)
        cfg-text (slurp (io/file dir (str spec ".cfg")))
        run-dir (.toFile (Files/createTempDirectory "tlc-" (make-array FileAttribute 0)))
        start (System/nanoTime)]
    (try
      (copy-specs! dir run-dir)
      (assoc (check-spec spec cfg-text
                         (fn [text n]
                           (let [cfg-name (if (zero? n) (str spec ".cfg") (str "rerun-" n ".cfg"))]
                             (when (pos? n)
                               (spit (io/file run-dir cfg-name) text))
                             (tlc! jar run-dir spec cfg-name (str "meta-" n)))))
             :seconds (/ (- (System/nanoTime) start) 1e9))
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
  "The step table in skill-dir/SKILL.md (header | Action | Step in the code |) as {action
  step}: each name in a row's first cell mapped to its second cell, backticks dropped; nil
  with no table."
  [skill-dir]
  (when-let [text (skill-text skill-dir)]
    (let [rows (table-rows text #"^\s*\|\s*Action\s*\|\s*Step in the code\s*\|")]
      (when (seq rows)
        (into {} (for [[actions step] rows
                       :let [ticked (map second (re-seq #"`([^`]+)`" actions))]
                       a (if (seq ticked) ticked (map str/trim (str/split actions #"/")))
                       :when (seq a)]
                   [a (unticked step)]))))))

(defn invariant-rows
  "The invariant table in skill-dir/SKILL.md (header | Invariant | Property | Recorded |) as
  {invariant {:property :recorded}}, :recorded nil with no Recorded column; a first cell
  Spec.Invariant is that spec's row, a bare name every spec's."
  [skill-dir]
  (when-let [text (skill-text skill-dir)]
    (let [header-re #"^\s*\|\s*Invariant\s*\|\s*Property\s*\|"
          header (some #(when (re-find header-re %) %) (str/split-lines text))
          recorded-at (when header
                        (first (keep-indexed #(when (= "Recorded" (str/trim %2)) %1)
                                             (str/split (subs (str/trim header) 1) #"\|"))))]
      (into {} (for [row (table-rows text header-re)]
                 [(unticked (first row))
                  {:property (unticked (get row 1 ""))
                   :recorded (when recorded-at (not-empty (get row recorded-at)))}])))))

(defn coverage
  "The Sync: commit and the Covers: paths in skill-dir/SKILL.md, as {:sync :covers}: each
  comma-separated item's first word, on the Covers: line and the indented lines under it,
  when it has a / or an extension."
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

(defn- sh-git [& args]
  (apply sh/sh "git" args))

(defn stale
  "Covered code changed since the sync commit, by git (fn [& args], git here by default):
  {:sync :commits :files :gone}, :files the working tree's, untracked ones too; {:sync :error}
  for an unknown commit or a failed git; nil with no Sync: line."
  ([skill-dir] (stale skill-dir sh-git))
  ([skill-dir git]
   (let [{:keys [sync covers]} (coverage skill-dir)]
     (when sync
       (let [check (git "rev-parse" "--verify" "--quiet" (str sync "^{commit}"))
             queries {:commits ["log" "--oneline" (str sync "..HEAD") "--"]
                      :diff ["diff" "--name-only" sync "--"]
                      :untracked ["ls-files" "--others" "--exclude-standard" "--"]}
             answers (when (zero? (:exit check))
                       (into {} (for [[k args] queries] [k (apply git (concat args covers))])))
             failed (when answers
                      (some (fn [[k args]]
                              (let [{:keys [exit err]} (answers k)]
                                (when-not (zero? exit)
                                  (str "git " (str/join " " (take 2 args)) " failed (exit " exit "): " (str/trim err)))))
                            queries))
             lines (fn [k] (vec (remove str/blank? (str/split-lines (:out (answers k))))))]
         (cond
           (not (zero? (:exit check))) {:sync sync :error (str "the sync commit " sync " isn't a commit here")}
           failed {:sync sync :error failed}
           :else {:sync sync
                  :commits (lines :commits)
                  :files (vec (distinct (concat (lines :diff) (lines :untracked))))
                  :gone (vec (remove #(.exists (io/file %)) covers))}))))))

(defn- stale-warning [skill-dir {:keys [sync commits files gone error] :as stale-result}]
  (let [model (.getName (io/file skill-dir))
        n (count commits)]
    (cond
      (nil? stale-result) (str "warning: Model not checked: " model ": no Sync: line in its SKILL.md")
      error (str "warning: Model not checked: " model ": " error)
      (or (seq files) (seq gone))
      (str "warning: Model behind its code: " model ": " (str/join ", " (distinct (concat files gone)))
           " changed since its sync commit " sync " (" n (if (= 1 n) " commit" " commits") "). "
           "Read the changes against its step table, run clj -M:tlc " skill-dir
           ", then move its Sync: line (the maintain-formal-verification-skill skill)"))))

(defn stale-warnings
  "One line for each of skill-dirs whose covered code differs from its sync commit's, or
  can't be compared with one, by git as stale takes it."
  ([skill-dirs] (stale-warnings skill-dirs sh-git))
  ([skill-dirs git]
   (vec (keep #(stale-warning % (stale % git)) skill-dirs))))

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

(defn trace-id
  "The first 8 hex digits of the SHA-256 of the trace's action names for steps 1..N, joined
  by a space."
  [trace]
  (subs (hex-sha256 (.getBytes ^String (str/join " " (map :action (rest trace))) StandardCharsets/UTF_8)) 0 8))

(defn record
  "An invariant's result as the Recorded column writes it: holds, or BREAKS in N steps, trace
  XXXXXXXX; nil when it went unchecked."
  [{:keys [holds? trace]}]
  (cond
    holds? "holds"
    trace (str "BREAKS in " (dec (count trace)) " steps, trace " (trace-id trace))))

(defn- row-key [rows spec invariant]
  (some #(when (contains? rows %) %) [(str spec "." invariant) invariant]))

(defn- verdict [rows spec result]
  (when-let [got (record result)]
    (let [k (row-key rows spec (:invariant result))
          recorded (:recorded (get rows k))]
      (cond
        (nil? k) {:changed? true :text "CHANGED (no row in the invariant table)"}
        (nil? recorded) {:changed? true :text "CHANGED (no Recorded cell)"}
        (= got recorded) {:changed? false :text "as recorded"}
        (re-matches #"holds|BREAKS in \d+ steps, trace [0-9a-f]{8}" recorded)
        {:changed? true :text (str "CHANGED (recorded: " recorded ")")}
        :else {:changed? true
               :text (str "CHANGED (recorded: " recorded ", which isn't a record: holds, or BREAKS in N steps, trace XXXXXXXX)")}))))

(defn- orphan-rows [runs rows]
  (let [used (set (for [{:keys [spec results]} runs
                        {:keys [invariant]} results]
                    (row-key rows spec invariant)))]
    (sort (remove used (keys rows)))))

(defn- changed-count [runs rows]
  (+ (count (for [{:keys [spec results]} runs
                  r results
                  :when (:changed? (verdict rows spec r))]
              r))
     (count (orphan-rows runs rows))))

(defn- result-name [invariant property]
  (if (seq property) (str invariant " (" property ")") invariant))

(defn- spec-lines [{:keys [spec states complete? seconds results error]} step-labels rows]
  (let [named (fn [{:keys [invariant]}]
                (result-name invariant (:property (get rows (row-key rows spec invariant)))))
        width (+ 2 (apply max 0 (map (comp count named) results)))]
    (concat
     [(str spec ": " (if states (str (fmt-states states) " states") "states not counted")
           (when (and states (not complete?)) (if error " before TLC stopped" " to the last break"))
           ", " (String/format Locale/ROOT "%.1f s" (object-array [seconds])))]
     (mapcat (fn [{:keys [trace] :as result}]
               (let [got (record result)
                     head (str "  " (pad (named result) width))]
                 (if got
                   (cons (str head got (when (= 1 (count trace)) " (in the initial state)")
                              ": " (:text (verdict rows spec result)))
                         (when trace (trace-lines trace step-labels)))
                   [(str head "not checked")])))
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
  "2 when a spec stopped on an error or git failed (some invariant went unchecked), else 3
  when a result differs from its Recorded cell, has none, or a row has no result, else 1
  when an invariant broke, else 0."
  [runs rows stale-result]
  (cond
    (or (empty? runs) (some :error runs) (:error stale-result)) 2
    (pos? (changed-count runs rows)) 3
    (some #(false? (:holds? %)) (mapcat :results runs)) 1
    :else 0))

(defn- record-lines [runs rows]
  (let [n (changed-count runs rows)]
    (concat
     (map #(str "  " % ": a row in the invariant table no .cfg checks: CHANGED") (orphan-rows runs rows))
     [(case n
        0 "Every result as recorded in the invariant table"
        1 "1 result CHANGED from the invariant table's Recorded column: read it against the diff"
        (str n " results CHANGED from the invariant table's Recorded column: read each against the diff"))])))

(defn report
  "The text clj -M:tlc prints for runs (run-spec's results), the step table's labels, the
  invariant table's rows and stale's result."
  [runs step-labels rows stale-result]
  (str/join "\n"
            (concat
             [(str "TLC " (some :version runs) " (tla2tools " jar-version ", sha256 " (subs jar-sha256 0 8) "…), 1 worker")]
             (when-not step-labels ["No step table in the skill: traces show TLA+ names only"])
             (mapcat #(spec-lines % step-labels rows) runs)
             (record-lines runs rows)
             (stale-lines stale-result)
             [""])))

(defn- specs-in [skill-dir]
  (sort-by #(.getName ^File %)
           (for [^File f (.listFiles (io/file skill-dir))
                 :when (and (str/ends-with? (.getName f) ".tla")
                            (.isFile (io/file skill-dir (str (spec-name f) ".cfg"))))]
             f)))

(defn- run-skill [skill-dir]
  (let [specs (specs-in skill-dir)]
    (if (empty? specs)
      (do (println (str "No spec with a .cfg of the same name in " skill-dir)) 2)
      (let [runs (mapv run-spec specs)
            rows (invariant-rows skill-dir)
            stale-result (stale skill-dir)]
        (print (report runs (labels skill-dir) rows stale-result))
        (exit-code runs rows stale-result)))))

(defn- verify-skills []
  (sort (for [^File d (.listFiles (io/file ".agents" "skills"))
              :when (str/starts-with? (.getName d) "verify-")]
          (.getPath d))))

(defn main-code
  "What clj -M:tlc args prints, and the exit code it ends with."
  [args]
  (try
    (case (first args)
      nil (do (println "Use: clj -M:tlc <skill dir> | --stale | --jar") 2)
      "--jar" (do (println (.getPath ^File (jar-file))) 0)
      "--stale" (do (run! println (stale-warnings (verify-skills))) 0)
      (run-skill (first args)))
    (catch clojure.lang.ExceptionInfo e
      (println (ex-message e))
      2)
    (catch InterruptedException e
      (.interrupt (Thread/currentThread))
      (println (str "Interrupted: " (ex-message e)))
      2)
    (catch Exception e
      (println (str "Tool error: "
                    (str/join "; caused by " (for [^Throwable t (take-while some? (iterate ex-cause e))]
                                                (str (.getSimpleName (class t)) ": " (ex-message t))))))
      2)))

(defn -main
  "clj -M:tlc <skill dir> runs every spec there and prints the report;
  clj -M:tlc --stale warns of each verify skill whose covered code changed since its sync
  commit, by git alone, and exits 0; clj -M:tlc --jar prints the pinned jar's path."
  [& args]
  (let [code (main-code args)]
    (flush)
    (shutdown-agents)
    (System/exit code)))
