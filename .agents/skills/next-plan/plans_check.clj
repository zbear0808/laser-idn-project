;; Checks each plan's header against git, so next-plan can read one table
;; before it reads any plan's prose. Run it from the repo root:
;;
;;   clj -M .agents/skills/next-plan/plans_check.clj
;;
;; For each doc in plans/ with a **Status:** line, and each entry doc or
;; top-level plan file without one, it prints:
;; - the status word, with ✗ when the line starts with a word not in
;;   status-words;
;; - how many commits HEAD is past its **Last verified against:** commit;
;; - each **Depends on:** target (<folder-slug>/<id> or a plans/ path):
;;   present, with the target's own status; deleted, which means done
;;   (git show <sha>^:<path> reads it); or missing;
;; - Superseded-by and needed-by, worked out from the one direction a header
;;   stores (Supersedes, Depends on).
;; Then, per plan, the unmerged branches named after it (its slug: the folder
;; name without the date) and its untracked or changed files, and a list of
;; warnings: missing targets, a Supersedes whose target isn't marked
;; Superseded, unknown commits, untracked plan files.
;; It only warns: the exit status is 0 unless git fails.
(require '[clojure.java.io :as io]
         '[clojure.java.shell :as shell]
         '[clojure.string :as str])

(def status-words
  "The states of next-plan's step 2 (SKILL.md), which the planning guide's
   template asks a Status line to start with."
  ["In progress" "Design only" "Hardware-only" "Proposed" "Ready" "Blocked"
   "Done" "Superseded" "Future" "Review"])

(defn- git-result [& args]
  (apply shell/sh "git" args))

(defn- git [& args]
  (let [{:keys [exit out err]} (apply git-result args)]
    (when-not (zero? exit)
      (throw (ex-info (str "git " (str/join " " args) " failed: " (str/trim err)) {})))
    out))

(defn- git-lines [& args]
  (remove str/blank? (str/split-lines (apply git args))))

(defn- git-ok? [& args]
  (zero? (:exit (apply git-result args))))

(defn- quote-re [s]
  (java.util.regex.Pattern/quote s))

;; ---------------------------------------------------------------------------
;; Headers

(def ^:private field-re #"\*\*([A-Z][A-Za-z /-]{1,40}):\*\*")

(def ^:private sha-re #"\b[0-9a-f]{7,40}\b")

(defn- fields-in-line
  "[label {:value :line}] for each **Label:** in line. A value runs to the
   next label on the same line."
  [^String line n]
  (let [m (re-matcher field-re line)
        found (loop [acc []]
                (if (.find m)
                  (recur (conj acc [(.group m 1) (.start m) (.end m)]))
                  acc))]
    (map-indexed (fn [i [label _ end]]
                   (let [next-start (if-let [[_ s] (get found (inc i))] s (count line))]
                     [label {:value (str/trim (subs line end next-start)) :line n}]))
                 found)))

(defn- header
  "{label {:value :line}} from a doc's header: the lines before its first
   ## heading, at most the first 12."
  [lines]
  (->> lines
       (take 12)
       (take-while #(not (str/starts-with? % "## ")))
       (map-indexed (fn [i l] (fields-in-line l (inc i))))
       (apply concat)
       (reduce (fn [m [label v]] (if (contains? m label) m (assoc m label v))) {})))

(defn- strip-marks [s]
  (str/replace s #"^[\s*_`]+" ""))

(defn- status-word
  "The status word value starts with, or nil when it starts with another word."
  [value]
  (let [v (strip-marks value)]
    (some #(when (re-find (re-pattern (str "(?i)^" (quote-re %) "(?![A-Za-z-])")) v) %)
          status-words)))

(defn- first-word [value]
  (first (str/split (strip-marks value) #"[\s.,;:(*`]+")))

;; ---------------------------------------------------------------------------
;; Plans in the tree and in git

(defn- rel [path]
  (str/replace (str path) "\\" "/"))

(defn- md-files [dir]
  (->> (file-seq (io/file dir))
       (filter #(and (.isFile ^java.io.File %) (str/ends-with? (.getName ^java.io.File %) ".md")))
       (map rel)
       sort))

(defn- top-entry
  "plans/<folder> or plans/<file>.md: the plan a path under plans/ belongs to."
  [path]
  (second (re-find #"^(plans/[^/]+)" path)))

(defn- slug [entry]
  (-> entry
      (str/replace #"^plans/" "")
      (str/replace #"\.md$" "")
      (str/replace #"^\d{4}-\d{2}-\d{2}-" "")))

(defn- deletions
  "[commit file] for every file git deleted under plans/, newest first."
  []
  (loop [[line & more] (str/split-lines (git "log" "--no-renames" "--diff-filter=D" "--name-only"
                                             "--format=@%h" "--" "plans"))
         commit nil
         acc []]
    (cond
      (nil? line) acc
      (str/starts-with? line "@") (recur more (subs line 1) acc)
      (str/blank? line) (recur more commit acc)
      :else (recur more commit (conj acc [commit line])))))

(defn- names-doc?
  "Whether file is the doc a short link names: plans/x/04 names
   plans/x/04-name.md."
  [path file]
  (let [i (str/last-index-of path "/")]
    (boolean
     (and i
          (str/starts-with? file (subs path 0 (inc i)))
          (not (str/includes? (subs file (inc i)) "/"))
          (let [n (subs path (inc i)) f (subs file (inc i))]
            (or (str/starts-with? f (str n "-")) (str/starts-with? f (str n "."))))))))

(defn- deleted-in
  "The newest commit that deleted path, a file under it or the doc a short
   link names, when path is gone."
  [deleted path]
  (when-not (.exists (io/file path))
    (some (fn [[commit file]]
            (when (or (= file path) (str/starts-with? file (str path "/")) (names-doc? path file))
              commit))
          deleted)))

(defn- entry-doc
  "The doc that opens a plan: plans/<file>.md itself, or a folder's
   00-*.md or README.md."
  [entry]
  (if (str/ends-with? entry ".md")
    entry
    (let [names (->> (.listFiles (io/file entry))
                     (filter #(.isFile ^java.io.File %))
                     (map #(.getName ^java.io.File %))
                     sort)]
      (some->> (or (first (filter #(re-matches #"00-.*\.md" %) names))
                   (first (filter #{"README.md"} names)))
               (str entry "/")))))

(defn- read-docs
  "{:path :header} for each doc with a Status line, and each entry doc."
  []
  (vec (for [path (md-files "plans")
             :let [h (header (str/split-lines (slurp path)))]
             :when (or (contains? h "Status") (= path (entry-doc (top-entry path))))]
         {:path path :header h})))

;; ---------------------------------------------------------------------------
;; Depends on and Supersedes

(def ^:private target-re
  #"(?<![A-Za-z0-9_./-])(plans/[A-Za-z0-9_./-]+|\d{4}-\d{2}-\d{2}-[a-z0-9-]+(?:\.md)?(?:/[A-Za-z0-9_.-]+)?|[a-z][a-z0-9-]*/[A-Za-z0-9][A-Za-z0-9_.-]*)")

(defn- split-target [token]
  (let [t (-> token (str/replace #"^plans/" "") (str/replace #"[./]+$" ""))
        [folder id] (str/split t #"/" 2)]
    {:token token
     :folder folder
     :id id
     :explicit? (boolean (or (str/starts-with? token "plans/") (re-find #"^\d{4}-" token)))}))

(defn- find-entry
  "plans/<name> for a folder or top-level file, present or deleted, by its
   name or slug. The newest wins when two share a slug."
  [entries name]
  (or (some #{(str "plans/" name) (str "plans/" name ".md")} entries)
      (->> entries (filter #(= name (slug %))) sort last)))

(defn- base-name [path]
  (subs path (inc (str/last-index-of path "/"))))

(defn- doc-for-id
  "The doc in a present folder an id names: a doc number or file name (04,
   04-phase4.md), a doc whose file name holds the id (z3 in
   05-phase-z3-routing-core.md), or the first doc whose text has it."
  [entry id]
  (let [docs (md-files entry)
        in-name (re-pattern (str "(?i)(?:^|[-.])" (quote-re id) "(?:[-.]|$)"))
        in-text (re-pattern (str "(?<![A-Za-z0-9-])" (quote-re id) "(?![A-Za-z0-9])"))]
    (or (some #(when (names-doc? (str entry "/" id) %) %) docs)
        (some #(when (= id (base-name %)) %) docs)
        (some #(when (re-find in-name (base-name %)) %) docs)
        (some #(when (re-find in-text (slurp %)) %) docs))))

(defn- resolve-target
  "A Depends on target with its :state (:present, :deleted, :no-id or
   :missing), or nil for a token that names no plan and needn't (strict?
   is false: the line is prose, not the template's list)."
  [{:keys [entries deleted]} strict? {:keys [folder id explicit?] :as t}]
  (let [entry (find-entry entries folder)]
    (cond
      (nil? entry) (when (or explicit? strict?) (assoc t :state :missing))
      (not (.exists (io/file entry))) (assoc t :state :deleted :entry entry
                                             :commit (or (when id (deleted-in deleted (str entry "/" id)))
                                                         (deleted-in deleted entry)))
      (str/ends-with? entry ".md") (assoc t :state :present :entry entry :doc entry)
      (nil? id) (assoc t :state :present :entry entry :doc (entry-doc entry))
      :else (if-let [d (doc-for-id entry id)]
              (assoc t :state :present :entry entry :doc d)
              (assoc t :state :no-id :entry entry)))))

(defn- depends-on
  "{doc :none or [target …]} for each doc with a Depends on line. A line in
   the template's form (a comma-separated list of ids) is read strictly:
   every id must name a plan. In a prose line only plans/ paths, dated
   folder names and known slugs count."
  [{:keys [docs] :as ctx}]
  (into {}
        (for [{:keys [path header]} docs
              :let [{:keys [value]} (get header "Depends on")]
              :when value
              :let [plain (str/replace value "`" "")
                    strict? (every? #(re-matches #"[A-Za-z0-9_./-]+" (str/trim %))
                                    (str/split plain #"[,;]"))]]
          [path (if (re-find #"(?i)^\W*(none|nothing)\b" value)
                  :none
                  (->> (re-seq target-re (str/replace value "`" " "))
                       (map first)
                       distinct
                       (keep #(resolve-target ctx strict? (split-target %)))
                       vec))])))

(defn- path-state [{:keys [deleted]} p]
  (let [p (str/replace p #"[./]+$" "")
        f (io/file p)]
    (cond
      (.exists f) {:path p :state :present :doc (if (.isDirectory f) (entry-doc p) p)}
      (deleted-in deleted p) {:path p :state :deleted :commit (deleted-in deleted p)}
      :else {:path p :state :missing})))

(defn- supersession
  "{:from doc :path :state :by?} for each plans/ path in a Supersedes field,
   or in a Superseded status. :by? is the other direction: from is the old
   doc."
  [{:keys [docs] :as ctx}]
  (concat
   (for [{:keys [path header]} docs
         [label {:keys [value line]}] header
         :when (and (str/starts-with? label "Supersede")
                    (not (re-find #"(?i)^\W*(none|nothing)\b" value)))
         :let [by? (boolean (or (= label "Superseded by")
                                (re-find #"(?i)^\W*superseded by" value)))]
         p (re-seq #"plans/[A-Za-z0-9_./-]+" value)
         :when (not= (str/replace p #"[./]+$" "") (str/replace path #"\.md$" ""))]
     (assoc (path-state ctx p) :from path :line line :by? by?))
   (for [{:keys [path header]} docs
         :let [{:keys [value line]} (get header "Status")]
         :when (and value (= "Superseded" (status-word value)))
         p (re-seq #"plans/[A-Za-z0-9_./-]+" value)]
     (assoc (path-state ctx p) :from path :line line :by? true))))

(defn- reverse-edges
  "{doc [from …]}: the docs whose edges reach doc."
  [edges]
  (reduce (fn [m {:keys [from doc]}] (update m doc (fnil conj []) from)) {} edges))

;; ---------------------------------------------------------------------------
;; Commits, branches and local files

(defn- verified-sha [{:keys [header]}]
  (some->> (get-in header ["Last verified against" :value]) (re-find sha-re)))

(defn- drift
  "{sha {:behind n :ancestor? b}, or {:unknown? true} when git doesn't know it}."
  [docs]
  (into {}
        (for [sha (distinct (keep verified-sha docs))]
          [sha (if (git-ok? "rev-parse" "--verify" "-q" (str sha "^{commit}"))
                 {:behind (parse-long (str/trim (git "rev-list" "--count" (str sha "..HEAD"))))
                  :ancestor? (git-ok? "merge-base" "--is-ancestor" sha "HEAD")}
                 {:unknown? true})])))

(defn- unmerged-branches
  "{branch [plan …]}: each branch not merged into base, with the plans whose
   slug its name holds as whole words (the longest slug wins)."
  [present base]
  (into (sorted-map)
        (for [b (git-lines "branch" "--no-merged" base "--format=%(refname:short)")
              :let [hits (filter #(re-find (re-pattern (str "(?:^|[/_-])" (quote-re (slug %)) "(?:$|[/_-])")) b)
                                 present)
                    longest (apply max 0 (map (comp count slug) hits))]]
          [b (filterv #(= longest (count (slug %))) hits)])))

(defn- local-files
  "{:path :untracked? :plan} for each untracked or changed file under plans/."
  []
  (for [l (git-lines "status" "--porcelain=v1" "--untracked-files=all" "--" "plans")
        :let [p (str/replace (subs l 3) #"^\"|\"$" "")]]
    {:path p :untracked? (= "??" (subs l 0 2)) :plan (top-entry p)}))

;; ---------------------------------------------------------------------------
;; Report

(defn- short-doc [path]
  (str/replace path #"^plans/" ""))

(defn- shown-status [by-path path]
  (if-let [v (get-in by-path [path :header "Status" :value])]
    (or (status-word v) (str (first-word v) " ✗"))
    "–"))

(defn- warnings
  [{:keys [docs by-path deps edges drift local branch]}]
  (let [status-of #(some-> (get-in by-path [% :header "Status" :value]) status-word)
        at (fn [path line] (str (short-doc path) (when line (str ":" line))))]
    (concat
     (for [{:keys [path header]} docs
           :when (not (contains? header "Status"))]
       (str (at path nil) ": no **Status:** line"))
     (for [{:keys [path header] :as doc} docs
           :let [{v :value l :line} (get header "Last verified against")
                 sha (verified-sha doc)
                 msg (cond
                       (nil? v) nil
                       (nil? sha) "Last verified against names no commit"
                       (:unknown? (drift sha)) (str "Last verified against " sha ": git doesn't know it")
                       (not (:ancestor? (drift sha))) (str "Last verified against " sha ": not in HEAD's history"))]
           :when msg]
       (str (at path l) ": " msg))
     (for [[path ts] deps
           :when (not= :none ts)
           :let [line (get-in by-path [path :header "Depends on" :line])]
           msg (if (empty? ts)
                 ["Depends on names no <folder-slug>/<id> or plans/ path"]
                 (for [{:keys [token state entry id]} ts
                       :when (#{:missing :no-id} state)]
                   (if (= :missing state)
                     (str "Depends on " token ": no such plan, here or in git")
                     (str "Depends on " token ": " (short-doc entry) " doesn't name " id))))]
       (str (at path line) ": " msg))
     (for [{:keys [from line path state doc by?]} edges
           :let [msg (cond
                       (= :missing state)
                       (str (if by? "Superseded by " "Supersedes ") path ": no such plan, here or in git")

                       (and (not by?) (= :present state) doc (not= "Superseded" (status-of doc)))
                       (str "Supersedes " path ", but " (short-doc doc) " has Status "
                            (shown-status by-path doc) ", not Superseded")

                       (and by? (not= "Superseded" (status-of from)))
                       (str "Superseded by " path ", but its own Status is " (shown-status by-path from)))]
           :when msg]
       (str (at from line) ": " msg))
     (for [{:keys [path untracked?]} local
           :when untracked?
           :let [elsewhere (first (git-lines "log" "--branches" "-1" "--format=%h" "--" path))]]
       (str (at path nil) ": untracked"
            (when (= "master" branch) " on master (a plan's live copy lives on its branch)")
            (when elsewhere
              (str "; committed at " elsewhere " on "
                   (str/join ", " (git-lines "branch" "--contains" elsewhere "--format=%(refname:short)")))))))))

(defn- cell [s]
  (str/replace (str s) "|" "\\|"))

(defn- target-text [by-path {:keys [token state commit doc]}]
  (str token ": " (case state
                    :present (str "present, " (shown-status by-path doc))
                    :deleted (str "done, deleted in " commit)
                    :no-id "id not found"
                    :missing "missing")))

(defn- print-report
  [{:keys [head branch base docs by-path deps edges drift present local branches] :as ctx}]
  (let [superseded-by (reverse-edges (filter #(and (not (:by? %)) (= :present (:state %))) edges))
        needed-by (reverse-edges (for [[from ts] deps :when (not= :none ts) t ts :when (= :present (:state t))]
                                   (assoc t :from from)))
        off (count (remove #(status-word (get-in % [:header "Status" :value] "")) docs))
        ws (warnings ctx)]
    (println (str "# plans_check at " head " (" branch ")"))
    (println)
    (println (str (count docs) " docs; " off " don't start Status with a status word (✗): "
                  (str/join ", " status-words) ". Behind: commits since Last verified against."))
    (println)
    (println "| Doc | Status | Behind | Depends on | Notes |")
    (println "|---|---|---|---|---|")
    (doseq [{:keys [path] :as doc} docs
            :let [sha (verified-sha doc)
                  {:keys [behind unknown?]} (drift sha)
                  ts (deps path)
                  notes (concat
                         (when-let [s (seq (superseded-by path))]
                           [(str "superseded by " (str/join ", " (map short-doc (distinct s))))])
                         (when-let [s (seq (needed-by path))]
                           [(str "needed by " (str/join ", " (map short-doc (distinct s))))]))]]
      (println (str "| " (cell (short-doc path))
                    " | " (cell (shown-status by-path path))
                    " | " (cond (nil? sha) "–" unknown? (str "? " sha) :else (str behind " since " sha))
                    " | " (cell (cond (nil? ts) "–"
                                      (= :none ts) "none"
                                      (empty? ts) "?"
                                      :else (str/join "; " (map #(target-text by-path %) ts))))
                    " | " (cell (str/join "; " notes)) " |")))
    (println)
    (println (str "## Plans: branches not merged into " base ", untracked or changed files"))
    (println)
    (println "| Plan | Entry doc's status | Unmerged branches | Local files |")
    (println "|---|---|---|---|")
    (doseq [plan present
            :let [bs (keep (fn [[b ps]] (when (some #{plan} ps) b)) branches)
                  files (filter #(= plan (:plan %)) local)
                  untracked (count (filter :untracked? files))
                  changed (- (count files) untracked)]]
      (println (str "| " (cell (short-doc plan))
                    " | " (cell (if-let [d (entry-doc plan)] (shown-status by-path d) "no entry doc"))
                    " | " (cell (if (seq bs) (str/join ", " bs) "–"))
                    " | " (if (seq files)
                            (str/join ", " (remove nil? [(when (pos? untracked) (str untracked " untracked"))
                                                         (when (pos? changed) (str changed " changed"))]))
                            "–")
                    " |")))
    (when-let [others (seq (keep (fn [[b ps]] (when (empty? ps) b)) branches))]
      (println)
      (println (str "Unmerged branches no plan's slug names: " (str/join ", " others))))
    (println)
    (println (str "## Warnings (" (count ws) ")"))
    (println)
    (if (seq ws)
      (doseq [w ws] (println (str "- " w)))
      (println "None."))))

(let [deleted (deletions)
      present (->> (.listFiles (io/file "plans"))
                   (filter #(or (.isDirectory ^java.io.File %) (str/ends-with? (.getName ^java.io.File %) ".md")))
                   (map rel)
                   sort)
      gone (->> deleted (map second) (keep top-entry) distinct (remove #(.exists (io/file %))))
      docs (read-docs)
      base (if (git-ok? "rev-parse" "--verify" "-q" "refs/heads/master") "master" "HEAD")
      ctx {:head (str/trim (git "rev-parse" "--short=8" "HEAD"))
           :branch (str/trim (git "rev-parse" "--abbrev-ref" "HEAD"))
           :base base
           :deleted deleted
           :present present
           :entries (concat present gone)
           :docs docs
           :by-path (into {} (map (juxt :path identity)) docs)}
      ctx (assoc ctx
                 :deps (depends-on ctx)
                 :edges (supersession ctx)
                 :drift (drift docs)
                 :branches (unmerged-branches present base)
                 :local (local-files))]
  (print-report ctx)
  (flush)
  (shutdown-agents)
  (System/exit 0))
