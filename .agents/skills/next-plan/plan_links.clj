;; Pins the links to plans/ in src/, test/ and dev/ to a commit, as
;; <path>@<sha>, so they still lead somewhere once the plan is deleted
;; (rule 11 of .agents/rules/planning-guide.md). Run it from the repo root:
;;
;;   clj -M .agents/skills/next-plan/plan_links.clj --check
;;   clj -M .agents/skills/next-plan/plan_links.clj plans/2026-11-16-output-runtime
;;   clj -M .agents/skills/next-plan/plan_links.clj
;;
;; With folder or file arguments it pins every link into them at HEAD's
;; commit: run it before deleting a plan, with the plan committed. With no
;; arguments it pins every link whose target is gone, at the commit before the
;; one that deleted it. --check lists the links and changes nothing.
;;
;; A pin keeps any § or text after the path: `plans/x/04 §7` becomes
;; `plans/x/04@1a2b3c4d §7`. Long (`plans/x/04-name.md`) and short
;; (`plans/x/04`) doc links both work. Links that already carry @ are left
;; alone. Listed to fix by hand: links git never had, and links broken across
;; lines (ending in - or /) that point at a deleted plan or into an argument;
;; put each on one line and run this again. Read a pinned plan with
;; `git show <sha>:<path>`. It exits 0 unless an argument is wrong or git fails.
(require '[clojure.java.io :as io]
         '[clojure.java.shell :as shell]
         '[clojure.string :as str])

(defn- git-result [& args]
  (apply shell/sh "git" args))

(defn- git [& args]
  (let [{:keys [exit out err]} (apply git-result args)]
    (when-not (zero? exit)
      (throw (ex-info (str "git " (str/join " " args) " failed: " (str/trim err)) {})))
    out))

(defn- short-sha [rev]
  (str/trim (git "rev-parse" "--short=8" rev)))

;; Not preceded by a path character, so `xplans/` and `.agents/plans/` aren't links.
(def ^:private link-re #"(?<![A-Za-z0-9_./-])plans/[A-Za-z0-9_./-]*")

(defn- line-of [^String s offset]
  (inc (count (filter #(= \newline %) (subs s 0 offset)))))

(defn- links-in
  "Every plans/ link in the text s: its offsets, the link without trailing
   dots (they end the sentence), and whether it is pinned or broken. A broken
   link ends its line with - or /; :joined adds the next line's first word."
  [^String s]
  (let [m (re-matcher link-re s)]
    (loop [acc []]
      (if-not (.find m)
        acc
        (let [raw (.group m)
              link (str/replace raw #"\.+$" "")
              start (.start m)
              end (+ start (count link))
              after (when (< (.end m) (count s)) (.charAt s (.end m)))
              eol? (or (nil? after) (= \newline after) (= \return after))
              broken? (or (str/ends-with? link "-") (and eol? (str/ends-with? link "/")))
              next-line (when eol? (first (str/split-lines (str/replace (subs s (.end m)) #"^\r?\n" ""))))
              more (when broken?
                     (re-find #"^[A-Za-z0-9_./-]*@?" (str/replace (or next-line "") #"^[\s;\"]+" "")))]
          (recur (conj acc {:start start
                            :end end
                            :line (line-of s start)
                            :link link
                            :path (str/replace link #"/$" "")
                            :pinned? (if broken?
                                       (str/ends-with? more "@")
                                       (and (< end (count s)) (= \@ (.charAt s end))))
                            :broken? broken?
                            :joined (when broken?
                                      (str/replace (str link more) #"[./@]+$" ""))})))))))

(defn- parent-dir [path]
  (let [i (str/last-index-of path "/")]
    (when (and i (pos? i)) (subs path 0 i))))

(defn- base-name [path]
  (subs path (inc (or (str/last-index-of path "/") -1))))

(defn- names-doc?
  "Whether file is the doc a short link (plans/x/04) points at:
   plans/x/04-name.md."
  [path file]
  (and (some? (parent-dir path))
       (= (parent-dir path) (parent-dir file))
       (let [n (base-name path) f (base-name file)]
         (or (str/starts-with? f (str n "-"))
             (str/starts-with? f (str n "."))))))

(defn- exists-now? [path]
  (let [f (io/file path)
        dir (parent-dir path)]
    (or (.exists f)
        (boolean (and dir (some #(names-doc? path (str dir "/" %)) (.list (io/file dir))))))))

(def ^:private tree-names
  (memoize (fn [rev dir]
             (str/split-lines (:out (git-result "ls-tree" "--name-only" rev "--" (str dir "/")))))))

(defn- exists-at? [rev path]
  (or (zero? (:exit (git-result "cat-file" "-e" (str rev ":" path))))
      (boolean (when-let [dir (parent-dir path)]
                 (some #(names-doc? path %) (tree-names rev dir))))))

(defn- deletions
  "[commit file] for every file git deleted under plans/, newest first."
  []
  (let [out (git "log" "--no-renames" "--diff-filter=D" "--name-only" "--format=@%h" "--" "plans")]
    (loop [[line & more] (str/split-lines out) commit nil acc []]
      (cond
        (nil? line) acc
        (str/starts-with? line "@") (recur more (subs line 1) acc)
        (str/blank? line) (recur more commit acc)
        :else (recur more commit (conj acc [commit line]))))))

(defn- deleted-by
  "The newest commit that deleted path, a file under it, or the doc a short
   link names."
  [deleted path]
  (some (fn [[commit file]]
          (when (or (= file path)
                    (str/starts-with? file (str path "/"))
                    (names-doc? path file))
            commit))
        deleted))

(defn- into-target?
  "Whether a link's path points into target, a plans/ folder or file."
  [path target]
  (or (= path target)
      (str/starts-with? path (str target "/"))
      (names-doc? path target)))

(defn- source-files []
  (->> ["src" "test" "dev"]
       (map io/file)
       (filter #(.isDirectory ^java.io.File %))
       (mapcat file-seq)
       (filter #(and (.isFile ^java.io.File %)
                     (re-find #"\.(clj|cljc|cljs|edn)$" (.getName ^java.io.File %))))
       (map #(str/replace (str %) "\\" "/"))
       sort))

(defn- pin-for
  "{:sha s} for a link to pin, or {:skip reason} for one to fix by hand."
  [{:keys [path]} targets deleted head]
  (let [from-deletion #(if-let [c (deleted-by deleted path)]
                         (let [sha (short-sha (str c "^"))]
                           (if (exists-at? sha path)
                             {:sha sha :why (str "deleted in " c)}
                             {:skip (str "git deleted it in " c ", but " sha " doesn't have it")}))
                         {:skip "never in git"})]
    (if (seq targets)
      (when (some #(into-target? path %) targets)
        (if (exists-at? head path)
          {:sha head :why "at HEAD"}
          (let [r (from-deletion)]
            (if (= "never in git" (:skip r))
              {:skip "not committed at HEAD: commit the plan first"}
              r))))
      (when-not (exists-now? path)
        (from-deletion)))))

(defn- pin [^String s links]
  (reduce (fn [^String acc {:keys [end sha]}]
            (str (subs acc 0 end) "@" sha (subs acc end)))
          s
          (sort-by :end > links)))

(defn- print-links [title links]
  (when (seq links)
    (println)
    (println (str title " (" (count links) "):"))
    (doseq [{:keys [file line link joined sha why skip]} links]
      (println (str "  " file ":" line "  " (or joined link)
                    (cond sha (str "  → @" sha " (" why ")")
                          skip (str "  (" skip ")")))))))

(let [args *command-line-args*
      check? (some #{"--check"} args)
      targets (->> args
                   (remove #{"--check"})
                   (map #(str/replace (str/replace % "\\" "/") #"/$" "")))
      bad (remove #(str/starts-with? % "plans/") targets)]
  (when (seq bad)
    (binding [*out* *err*]
      (println "Arguments are plans/ folders or files, e.g. plans/2026-11-16-output-runtime:"
               (str/join ", " bad)))
    (shutdown-agents)
    (System/exit 1))
  (let [head (short-sha "HEAD")
        deleted (deletions)
        found (for [file (source-files)
                    :let [text (slurp file)]
                    l (links-in text)
                    ;; A bare plans/ mid-line names the folder, not a plan.
                    :when (or (:broken? l) (not= "plans" (:path l)))]
                (assoc l :file file))
        pinned (filter :pinned? found)
        broken (remove :pinned? (filter :broken? found))
        live (remove #(or (:pinned? %) (:broken? %)) found)
        decided (keep (fn [l] (when-let [r (pin-for l targets deleted head)] (merge l r))) live)
        to-pin (filter :sha decided)
        by-hand (filter :skip decided)
        ;; Joined, a broken link reads as one; list it when it would need a pin.
        broken-here (filter (fn [{:keys [joined]}]
                              (if (seq targets)
                                (some #(into-target? joined %) targets)
                                (not (exists-now? joined))))
                            broken)]
    (println (str "plan_links at " head ": " (count found) " links to plans/ in src, test and dev, "
                  (count pinned) " already pinned, " (count broken) " broken across lines."))
    (println (str (if check? "Would pin " "Pinning ") (count to-pin) " link(s) in "
                  (count (distinct (map :file to-pin))) " file(s)"
                  (if (seq targets)
                    (str " into " (str/join ", " targets))
                    " whose target is gone")
                  "; " (+ (count by-hand) (count broken-here)) " to fix by hand."))
    (doseq [[folder n] (->> to-pin
                            (map #(let [[_ f] (re-find #"^(plans/[^/]+)" (:path %))] f))
                            frequencies
                            (sort-by key))]
      (println (str "  " folder ": " n)))
    (print-links (if check? "Would pin" "Pinned") to-pin)
    (print-links "Fix by hand" by-hand)
    (print-links "Broken across lines (put each on one line, then run this again)" broken-here)
    (when-not check?
      (doseq [[file links] (group-by :file to-pin)]
        (spit file (pin (slurp file) links))))
    (flush)
    (shutdown-agents)
    (System/exit 0)))
