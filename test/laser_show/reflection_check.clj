(ns laser-show.reflection-check
  "Loads every src/ namespace with *warn-on-reflection* on, and fails on:

   - any reflection or case performance warning in the output path (hot);
   - any boxed-math warning (only files that opt in to *unchecked-math*
     :warn-on-boxed print them);
   - any other file with more warnings than its count in baseline-file;
   - any file with fewer: the commit that hinted it lowers its count, and a
     file with none has no entry (an entry of 0 fails too);
   - a namespace that doesn't load (then its file's count isn't checked).

   Counts only go down. Run it with a platform alias, e.g.
   clj -M:mac-arm:reflection (agent practices 04 §5). It is not a test: the
   test runner skips it."
  (:require [clojure.edn :as edn]
            [clojure.java.io :as io]
            [clojure.string :as str]))

(def hot
  "The output path, where no call may reflect: the 60 Hz show clock, the
   engines and the drivers run it on every frame or packet."
  #"laser_show/(idn|backend|output|animation|routing|services)/.*|laser_show/views/components/preview\.clj")

(def warning
  "A compiler warning about a file of this app: [line kind file]."
  #"(Reflection|Boxed math|Performance) warning, (laser_show/[^:]+):\d+:\d+ - .*")

(def baseline-file "test-resources/reflection-baseline.edn")

(def dev-only
  "Namespaces that need tools.namespace, which only the :dev alias has (the
   app requiring-resolves them, events/core.clj effect-dev-reload)."
  '#{laser-show.css.reload laser-show.dev.reload})

(defn- src-nses []
  (sort (for [^java.io.File f (file-seq (io/file "src"))
              :when (str/ends-with? (.getName f) ".clj")
              :let [n (-> (subs (.getPath f) 4) (str/replace #"\.clj$" "")
                          (str/replace #"[/\\]" ".") (str/replace "_" "-") symbol)]
              :when (not (dev-only n))]
          n)))

(defn- load-all
  "Requires each namespace with *warn-on-reflection* on: {:lines, the
   compiler's warnings, :failed [[ns exception] …]}."
  [nses]
  (let [err (java.io.StringWriter.)
        failed (binding [*warn-on-reflection* true
                         *err* (java.io.PrintWriter. err true)]
                 (into [] (keep #(try (require %) nil (catch Throwable t [% t]))) nses))]
    {:lines (distinct (str/split-lines (str err))) :failed failed}))

(defn- ns-file
  "The resource path of namespace ns's source, as warnings name it."
  [ns]
  (str (-> (name ns) (str/replace "-" "_") (str/replace "." "/")) ".clj"))

(defn- report
  "What failed, as lines to print."
  [found failed base]
  (let [hot? #(re-matches hot %)
        counted (remove (fn [[_ kind file]] (or (hot? file) (= kind "Boxed math"))) found)
        counts (frequencies (map #(nth % 2) counted))
        over (sort (for [[file n] counts :when (> n (get base file 0))] file))
        unloaded (set (map (comp ns-file first) failed))]
    {:errors
     (concat
      (for [[n ^Throwable t] failed
            :let [root (last (take-while some? (iterate ex-cause t)))]]
        (str "Didn't load " n ": " (.getMessage t)
             (when-not (identical? root t) (str " " (ex-message root)))))
      (when-let [lines (seq (for [[line _ file] found :when (hot? file)] line))]
        (cons "Reflection in the output path: type-hint the call." lines))
      (when-let [lines (seq (for [[line kind file] found :when (and (= kind "Boxed math") (not (hot? file)))] line))]
        (cons "Boxed math in a file that opts in to it: hint or coerce the operands." lines))
      (mapcat (fn [file]
                (cons (str file " has " (counts file) " warnings, its baseline " (get base file 0)
                           ": type-hint the new call, don't raise the baseline.")
                      (for [[line _ f] counted :when (= f file)] line)))
              over)
      (sort (for [[file n] base
                  :let [now (get counts file 0)]
                  :when (and (not (unloaded file)) (or (zero? now) (< now n)))]
              (if (zero? now)
                (str "Lower the baseline: " file " now has none: delete its entry (" baseline-file ")")
                (str "Lower the baseline: " file " now has " now " (" baseline-file ")")))))
     :total (count counted)}))

(defn -main [& _]
  (let [{:keys [lines failed]} (load-all (src-nses))
        found (keep #(re-matches warning %) lines)
        base (edn/read-string (slurp baseline-file))
        {:keys [errors total]} (report found failed base)]
    (run! println errors)
    (println (if (seq errors)
               "Reflection check failed."
               (str "Reflection check passed: " total " warnings outside the output path, each file at its count in "
                    baseline-file ".")))
    (flush)
    (shutdown-agents)
    (System/exit (if (seq errors) 1 0))))
