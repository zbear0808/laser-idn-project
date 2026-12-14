(ns laser-show.docs-test
  "Checks the files agents read still match the repo: each fails listing
   file:line: what, for a gone repo path in an instruction file, a clj alias
   not in deps.edn, an alias/fn or laser-show.x/name in a doc that doesn't
   resolve, or an unpinned plans/ link to a deleted plan in src/, test/ or dev/.
   Run from the repo root; it starts nothing."
  (:require [clojure.edn :as edn]
            [clojure.java.io :as io]
            [clojure.string :as str]
            [clojure.test :refer [deftest is]]
            [laser-show.views.dialogs.hazard :as hazard]))

(def ^:private allowed-paths
  #{"v2/" "v3/" "cljfx/coerce.clj"})

(def ^:private generated
  #"^(debug-output|profiling-results|test-output|test-results|target|\.clj-kondo/\.cache)(/|$)")

(def ^:private placeholder
  #"(?:^|/)(?:[A-Z]{2,}-)*[A-Z]{2,}(?:$|/|-[a-z])")

(def ^:private roots
  #{"src" "test" "dev" "docs" "plans" "prompts" "resources" "test-resources" "java"
    ".agents" ".github" ".opencode" ".clj-kondo" ".vscode"})

(def ^:private file-ext
  #"\.(clj|cljc|edn|md|css|java|json|ya?ml|sh|ps1|py|txt|pdf|png|html|js)$")

(defn- in-root? [path]
  (contains? roots (first (str/split path #"/"))))

(defn- rel [f]
  (-> (str f) (str/replace "\\" "/") (str/replace #"^\./" "")))

(defn- files-under [dir re]
  (->> (file-seq (io/file dir))
       (filter #(and (.isFile ^java.io.File %) (re-find re (.getName ^java.io.File %))))
       (map rel)
       sort))

(defn- instruction-files []
  (->> (concat ["AGENTS.md" ".github/copilot-instructions.md" "README.md" "INSTALL.md" "QUICKSTART.md" "CONTRIBUTING.md"]
               (files-under ".agents" #"\.md$")
               (files-under ".opencode/commands" #"\.md$")
               (files-under ".opencode/agent" #"\.md$")
               (files-under "docs" #"\.md$"))
       (filter #(.isFile (io/file %)))
       distinct))

(defn- numbered-lines
  [file]
  (loop [[l & more] (str/split-lines (slurp file)) n 1 fence nil acc []]
    (cond
      (nil? l) acc
      (re-find #"^\s*```" l) (recur more (inc n) (when-not fence (str/trim (str/replace l #"^\s*`+" ""))) acc)
      :else (recur more (inc n) fence (conj acc [n l fence])))))

(def ^:private repo-paths
  (delay (let [skip? #{".git" ".cpcache" "target" "classes" "node_modules"}]
           (->> (tree-seq #(and (.isDirectory ^java.io.File %) (not (skip? (.getName ^java.io.File %))))
                          #(.listFiles ^java.io.File %)
                          (io/file "."))
                (remove #(skip? (.getName ^java.io.File %)))
                (map rel)
                set))))

(defn- path-candidates
  [line]
  (concat
   (for [[_ span] (re-seq #"`([^`]+)`" line)
         :let [words? (re-find #"\s" span)]
         token (if words? (str/split span #"\s+") [span])
         :let [t (-> token
                     (str/replace #"^[\"'(]+|[\"'),;.]+$" "")
                     (str/replace #"^\./" "")
                     (str/replace #":\d+(-\d+)?(,\d+(-\d+)?)*$" ""))]
         :when (and (not (re-find #"[<>{}*$@~…]|\.\.\.|://|^/|^\(" t))
                    (if words?
                      (in-root? t)
                      (or (in-root? t) (re-find file-ext t) (re-matches #"[\w.-]+/([\w.-]+/)*" t))))]
     {:path t})
   (for [[_ target] (re-seq #"\]\(([^)\s]+)\)" line)
         :when (not (re-find #"^(https?|mailto):|^#" target))]
     {:path (str/replace target #"#.*$" "") :link? true})))

(defn- path-exists?
  [doc {:keys [path link?]}]
  (let [t (str/replace path #"/$" "")
        from-doc (rel (.normalize (.toPath (io/file (or (.getParent (io/file doc)) ".") t))))]
    (or (contains? @repo-paths t)
        (contains? @repo-paths from-doc)
        (contains? @repo-paths (str "src/laser_show/" t))
        (and (not link?) (some #(str/ends-with? % (str "/" t)) @repo-paths)))))

(deftest instruction-paths-exist
  (let [problems (for [doc (instruction-files)
                       [n line fence] (numbered-lines doc)
                       :when (nil? fence)
                       path (distinct
                             (for [{:keys [path] :as c} (path-candidates line)
                                   :when (not (or (allowed-paths path)
                                                  (re-find generated path)
                                                  (re-find placeholder path)
                                                  (path-exists? doc c)))]
                               path))]
                   (str doc ":" n ": " path " doesn't exist"))]
    (is (zero? (count problems)) (str/join "\n" problems))))

(deftest instruction-aliases-are-in-deps-edn
  (let [aliases (conj (set (keys (:aliases (edn/read-string (slurp "deps.edn"))))) :deps)
        problems (for [doc (instruction-files)
                       [n line] (numbered-lines doc)
                       [_ opts] (re-seq #"\bclj(?:ure)?\s+-[MTXA]((?::[^\s:`'\"]+)+)" line)
                       a (map #(str/replace % #"[.,;)]+$" "") (rest (str/split opts #":")))
                       :when (and (not (re-find #"[<>…]" a)) (not (aliases (keyword a))))]
                   (str doc ":" n ": alias :" a " isn't in deps.edn"))]
    (is (zero? (count problems)) (str/join "\n" problems))))

(defn- dev-defines?
  [ns sym-name]
  (let [f (io/file "dev" (str (-> ns (str/replace "-" "_") (str/replace "." "/")) ".clj"))]
    (when (.isFile f)
      (boolean (re-find (re-pattern (str "\\(def[\\w-]*\\s+(?:\\^\\S+\\s+)*" (java.util.regex.Pattern/quote sym-name) "[\\s)]"))
                        (slurp f))))))

(defn- unresolved
  [ns sym-name]
  (let [ours? (or (str/starts-with? ns "laser-show.") (= "user" ns))]
    (try
      (when-not (requiring-resolve (symbol ns sym-name))
        (str ns " has no " sym-name))
      (catch java.io.FileNotFoundException _
        (let [in-dev (dev-defines? ns sym-name)]
          (cond
            (true? in-dev) nil
            (false? in-dev) (str ns " (dev/) has no " sym-name)
            ours? (str "there is no namespace " ns))))
      (catch Throwable e
        (str ns " doesn't load: " (ex-message e))))))

(def ^:private require-re #"\[([A-Za-z][\w.-]*)\s+:as\s+([\w.-]+)")

(defn- with-aliases
  [code]
  (let [found (fn [line] (into {} (for [[_ ns a] (re-seq require-re line)] [a ns])))
        anywhere (reduce (fn [m [_ line]] (merge (found line) m)) {} code)]
    (->> code
         (reductions (fn [[_ _ m] [n line]] [n line (merge m (found line))]) [0 "" {}])
         rest
         (map (fn [[n line m]] [n line (merge anywhere m)])))))

(deftest doc-code-names-resolve
  (let [docs (filter #(or (= "AGENTS.md" %) (str/starts-with? % "docs/")) (instruction-files))
        problems (for [doc docs
                       [n line aliases] (with-aliases (filter #(#{"clojure" "clj"} (some-> (nth % 2) str/lower-case))
                                                              (numbered-lines doc)))
                       [form a sym-name] (distinct (re-seq #"\(([\w.-]+)/([^\s()\[\]{}\"',;@^`~]+)" line))
                       :let [ns (or (aliases a) (when (str/starts-with? a "laser-show.") a))
                             why (when ns (unresolved ns sym-name))]
                       :when why]
                   (str doc ":" n ": " (subs form 1) " — " why))]
    (is (zero? (count problems)) (str/join "\n" problems))))

(deftest prose-names-resolve
  (let [problems (for [doc (instruction-files)
                       [n line fence] (numbered-lines doc)
                       :when (nil? fence)
                       [_ ns sym-name] (distinct (re-seq #"`\(?(laser-show\.[\w.-]+)/([^\s()\[\]{}\"',;@^`~]+)" line))
                       :let [why (unresolved ns sym-name)]
                       :when why]
                   (str doc ":" n ": " ns "/" sym-name " — " why))]
    (is (zero? (count problems)) (str/join "\n" problems))))

(defn- plan-target-exists? [path]
  (let [f (io/file path)
        dir (.getParentFile f)
        n (.getName f)]
    (or (.exists f)
        (boolean (and dir (some #(or (str/starts-with? % (str n "-")) (str/starts-with? % (str n ".")))
                                (.list dir)))))))

(defn- plan-links
  [text]
  (let [lines (vec (str/split-lines text))]
    (for [[i line] (map-indexed vector lines)
          :let [m (re-matcher #"(?<![\w./-])plans/[\w./-]*" line)]
          [link end] (loop [acc []] (if (.find m) (recur (conj acc [(.group m) (.end m)])) acc))
          :let [broken? (and (= end (count line)) (boolean (re-find #"[-/]$" link)))
                more (when broken?
                       (re-find #"^[\w./-]*@?" (str/replace (get lines (inc i) "") #"^[\s;\"]+" "")))]]
      {:line (inc i)
       :link (str/replace (str link (some-> more (str/replace #"@$" ""))) #"\.+$" "")
       :pinned? (if broken? (str/ends-with? more "@") (= \@ (get line end)))
       :broken? broken?})))

(deftest plan-links-in-code-lead-somewhere
  (let [problems (for [file (mapcat #(files-under % #"\.(clj|cljc|edn)$") ["src" "test" "dev"])
                       {:keys [line link pinned? broken?]} (plan-links (slurp file))
                       :when (not (or pinned? (plan-target-exists? (str/replace link #"/$" ""))))]
                   (str file ":" line ": " link " is gone"
                        (if broken?
                          " (and broken across lines: join it, then pin it)"
                          ": pin it with clj -M .agents/skills/next-plan/plan_links.clj")))]
    (is (zero? (count problems)) (str/join "\n" problems))))

(defn- safety-lane-doc-section
  [file heading]
  (let [lines (str/split-lines (slurp file))]
    (->> lines
         (drop-while #(not= heading %))
         rest
         (take-while #(not (str/starts-with? % "## ")))
         (str/join "\n")
         str/trim)))

(deftest readme-carries-the-laser-safety-notice-test
  (is (= (str/join "\n\n" hazard/notice) (safety-lane-doc-section "README.md" "## Laser safety"))
      "README § Laser safety is the app's notice, word for word")
  (let [readme (slurp "README.md")]
    (is (str/includes? readme "- [Laser safety](#laser-safety)") "the table of contents names it")
    (doseq [guarantee ["one sure way to dark" "a failure goes dark"]]
      (is (not (str/includes? readme guarantee)) guarantee))))

(deftest install-carries-the-laser-safety-notice-and-known-issues-test
  (is (= (str/join "\n\n" hazard/notice) (safety-lane-doc-section "INSTALL.md" "## Laser safety"))
      "INSTALL.md § Laser safety is the app's notice, word for word")
  (is (re-find #"(?m)^- " (safety-lane-doc-section "INSTALL.md" "## Known issues in this alpha"))
      "INSTALL.md lists the known issues scripts/release-notes copies into each release")
  (is (str/includes? (slurp "README.md") "[`INSTALL.md`](INSTALL.md)") "README's Installation points to it"))
