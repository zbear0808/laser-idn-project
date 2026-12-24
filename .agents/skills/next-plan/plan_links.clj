(ns plan-links
  "Pins the links to deleted plans to the last commit that had them. Run as a
   script, from the repo's root."
  (:require [clojure.java.io :as io]
            [clojure.java.shell :as shell]
            [clojure.string :as str]))

(defn- git-result [& args]
  (apply shell/sh "git" args))

(defn- git [& args]
  (let [{:keys [exit out err]} (apply git-result args)]
    (when-not (zero? exit)
      (throw (ex-info (str "git " (str/join " " args) " failed: " (str/trim err)) {})))
    out))

(defn- short-sha [rev]
  (str/trim (git "rev-parse" "--short=8" rev)))

(def ^:private link-re #"(?<![A-Za-z0-9_./-])plans/[A-Za-z0-9_./-]*")

(defn- line-of [^String s offset]
  (inc (count (filter #(= \newline %) (subs s 0 offset)))))

(defn- links-in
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
  []
  (let [out (git "log" "--no-renames" "--diff-filter=D" "--name-only" "--format=@%h" "--" "plans")]
    (loop [[line & more] (str/split-lines out) commit nil acc []]
      (cond
        (nil? line) acc
        (str/starts-with? line "@") (recur more (subs line 1) acc)
        (str/blank? line) (recur more commit acc)
        :else (recur more commit (conj acc [commit line]))))))

(defn- deleted-by
  [deleted path]
  (some (fn [[commit file]]
          (when (or (= file path)
                    (str/starts-with? file (str path "/"))
                    (names-doc? path file))
            commit))
        deleted))

(defn- into-target?
  [path target]
  (or (= path target)
      (str/starts-with? path (str target "/"))
      (names-doc? path target)))

(defn- source-files []
  (->> ["dev" "plans" "docs" ".github"]
       (map io/file)
       (filter #(.isDirectory ^java.io.File %))
       (mapcat file-seq)
       (filter #(and (.isFile ^java.io.File %)
                     (re-find #"\.(clj|cljc|cljs|edn|md|yml|yaml)$" (.getName ^java.io.File %))))
       (map #(str/replace (str %) "\\" "/"))
       sort))

(defn- pin-for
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
                    :when (or (:broken? l) (not= "plans" (:path l)))]
                (assoc l :file file))
        pinned (filter :pinned? found)
        broken (remove :pinned? (filter :broken? found))
        live (remove #(or (:pinned? %) (:broken? %)) found)
        decided (keep (fn [l] (when-let [r (pin-for l targets deleted head)] (merge l r))) live)
        to-pin (filter :sha decided)
        by-hand (filter :skip decided)
        broken-here (filter (fn [{:keys [joined]}]
                              (if (seq targets)
                                (some #(into-target? joined %) targets)
                                (not (exists-now? joined))))
                            broken)]
    (println (str "plan_links at " head ": " (count found) " links to plans/ in dev, plans, docs and .github, "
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
