(ns laser-show.state.recovery-store
  "The show's recovery copy on disk, beside the rig file (recovery-dir): while
   the show has unsaved changes one recovery-writer thread writes show.edn
   ({:source}) then show.zip (a show zip, persistent/write-project!), quiet-ms
   after the last submit and never more than max-wait-ms after the first one
   not yet written. clear!, set-aside! and discard! run on the same thread, so
   they come after any write in flight. offer reads the copy at start.
   plans/2026-12-13-show-recovery/01-contract.md § 2."
  (:require [clojure.edn :as edn]
            [clojure.java.io :as io]
            [clojure.tools.logging :as log]
            [laser-show.common.worker :as worker]
            [laser-show.state.persistent :as persistent]
            [laser-show.state.rig-store :as rig-store])
  (:import [java.io File]
           [java.nio.file CopyOption Files]
           [java.time Instant ZoneId]
           [java.time.format DateTimeFormatter]
           [java.util Locale]
           [java.util.concurrent Callable ExecutorService Future ScheduledExecutorService ScheduledFuture
            ThreadFactory TimeUnit TimeoutException]))

(def quiet-ms
  "How long after the last edit the copy is written (Q1 A)."
  5000)

(def max-wait-ms
  "The longest the copy is behind a steady stretch of edits (Q1 A)."
  30000)

(def flush-ms
  "How long Exit waits for the recovery writer (discard!)."
  2000)

(def declined-kept
  "How many declined copies the recovery folder keeps (Q2 A)."
  5)

(defn recovery-dir
  "The recovery folder of the rig file at rig-path: recovery/ beside it, so in
   the app folder with this machine's rig (persistent/default-rig-file)."
  ^File [rig-path]
  (io/file (.getParentFile (.getAbsoluteFile (io/file rig-path))) "recovery"))

(defn- zip-file ^File [rig-path] (io/file (recovery-dir rig-path) "show.zip"))

(defn- edn-file ^File [rig-path] (io/file (recovery-dir rig-path) "show.edn"))

(defonce ^{:private true}
  !writer
  (delay (java.util.concurrent.Executors/newSingleThreadScheduledExecutor
          (let [factory (worker/daemon-factory "recovery-writer")]
            (reify ThreadFactory
              (newThread [_ r]
                (doto (.newThread factory r)
                  (.setPriority Thread/MIN_PRIORITY))))))))

(defonce ^{:private true}
  !pending
  (atom nil))

(defonce ^{:private true}
  !last-rig-path
  (atom nil))

(defonce ^{:private true}
  !logged-reason
  (atom nil))

(defn- log-once!
  [reason]
  (when-not (= reason (first (reset-vals! !logged-reason reason)))
    (log/warn "The recovery copy isn't written:" reason)))

(defn- write-copy!
  [{:keys [rig-path files source]}]
  (if-let [problem (persistent/save-problem files)]
    (log-once! problem)
    (let [edn (edn-file rig-path)]
      (try
        (rig-store/write-text! edn (io/file (str edn ".tmp")) (pr-str {:source source}) (fn []))
        (let [{:keys [saved? reason]} (persistent/write-project! (str (zip-file rig-path)) files)]
          (if saved?
            (reset! !logged-reason nil)
            (log-once! reason)))
        (catch Exception e
          (log-once! (ex-message e)))))))

(defn- write-pending!
  []
  (when-let [pending (first (swap-vals! !pending (constantly nil)))]
    (write-copy! pending)))

(defn- cancel-pending!
  []
  (when-let [^ScheduledFuture task (:task (first (reset-vals! !pending nil)))]
    (.cancel task false)))

(defn- write-delay
  [first-at now]
  (max 0 (min quiet-ms (- (+ first-at max-wait-ms) now))))

(defn submit!
  "Keeps files (persistent/project-files) as the show to copy for the rig at
   rig-path, replacing one not written, source its [:project :current-file];
   written quiet-ms after this submit, or sooner to stay within max-wait-ms of
   the first submit not yet written."
  [rig-path files source]
  (let [^ScheduledExecutorService writer @!writer
        now (System/currentTimeMillis)]
    (reset! !last-rig-path rig-path)
    (locking !pending
      (let [first-at (or (:first-at @!pending) now)
            delay-ms (write-delay first-at now)]
        (when-let [^ScheduledFuture task (:task @!pending)]
          (.cancel task false))
        (reset! !pending {:rig-path rig-path :files files :source source :first-at first-at})
        (let [task (.schedule writer ^Runnable write-pending! (long delay-ms) TimeUnit/MILLISECONDS)]
          (swap! !pending #(when % (assoc % :task task))))))))

(defn- delete-copy!
  [rig-path]
  (doseq [^File f [(zip-file rig-path) (edn-file rig-path)]]
    (Files/deleteIfExists (.toPath f))))

(defn- on-writer
  ^Future [f]
  (.submit ^ExecutorService @!writer ^Callable f))

(defn clear!
  "Drops the write not yet made and deletes rig-path's copy on the writer
   thread, after any write in flight. The Future of the delete."
  ^Future [rig-path]
  (locking !pending
    (cancel-pending!)
    (on-writer #(delete-copy! rig-path))))

(defn discard!
  "clear! of the last rig path submitted, waiting up to timeout-ms: true when
   done or nothing was ever submitted, false when late (logged) or interrupted
   (flag kept)."
  [timeout-ms]
  (if-let [rig-path @!last-rig-path]
    (try
      (.get (clear! rig-path) (long timeout-ms) TimeUnit/MILLISECONDS)
      true
      (catch TimeoutException _
        (log/warn "The recovery copy was not removed within" timeout-ms "ms")
        false)
      (catch InterruptedException _
        (.interrupt (Thread/currentThread))
        false))
    true))

(defn- read-source
  [^File f]
  (try
    (let [doc (edn/read-string (slurp f))]
      (if (and (map? doc) (contains? doc :source) (or (nil? (:source doc)) (string? (:source doc))))
        doc
        (log/warn "The recovery copy's" (str f) "isn't {:source}:" (pr-str doc))))
    (catch Exception e
      (log/warn "The recovery copy's" (str f) "can't be read:" (ex-message e))
      nil)))

(defn offer
  "The copy at rig-path to offer at start, {:zip :source :written-at}, or
   nil: none, its show.edn unreadable, or its source saved after it (then both
   files are deleted). 01-contract.md § 2."
  [rig-path]
  (let [zip (zip-file rig-path)
        edn (edn-file rig-path)]
    (when (.isFile zip)
      (when-let [{:keys [source]} (if (.isFile edn)
                                    (read-source edn)
                                    (log/warn "The recovery copy" (str zip) "has no show.edn: not offered"))]
        (let [written-at (.lastModified zip)
              ^File source-file (when source (io/file source))]
          (if (and source-file (.isFile source-file) (> (.lastModified source-file) written-at))
            (do (log/info "Removing the recovery copy:" source "was saved after it")
                (delete-copy! rig-path)
                nil)
            {:zip (str zip) :source source :written-at written-at}))))))

(defn declined-name
  "The name a copy declined at now (ms) is kept as: declined-<time>.zip."
  [now]
  (str "declined-"
       (.format (DateTimeFormatter/ofPattern "yyyy-MM-dd-HHmmss" Locale/ENGLISH)
                (.atZone (Instant/ofEpochMilli now) (ZoneId/systemDefault)))
       ".zip"))

(defn- declined-files
  [^File dir]
  (->> (.listFiles dir)
       (filter (fn [^File f] (re-matches #"declined-.*\.zip" (.getName f))))
       (sort-by (fn [^File f] [(.lastModified f) (.getName f)]))))

(defn- unique-target
  ^File [^File dir file-name]
  (let [base (subs file-name 0 (- (count file-name) 4))]
    (->> (cons base (map #(str base "-" %) (iterate inc 2)))
         (map #(io/file dir (str % ".zip")))
         (remove #(.exists ^File %))
         first)))

(defn- set-copy-aside!
  [rig-path now]
  (let [dir (recovery-dir rig-path)
        zip (zip-file rig-path)]
    (try
      (when (.isFile zip)
        (let [target (unique-target dir (declined-name now))]
          (Files/move (.toPath zip) (.toPath target) (make-array CopyOption 0))
          (Files/deleteIfExists (.toPath (edn-file rig-path)))
          (doseq [^File old (drop-last declined-kept (declined-files dir))]
            (Files/deleteIfExists (.toPath old)))
          (.getName target)))
      (catch Exception e
        (log/error e "Could not set the recovery copy aside")
        nil))))

(defn set-aside!
  "On the writer thread: rig-path's show.zip moved to declined-<now>.zip
   (declined-name, made unique), show.edn deleted, and only the newest
   declined-kept declined copies kept (Q2 A). The Future of the name kept,
   or nil."
  ^Future [rig-path now]
  (on-writer #(set-copy-aside! rig-path now)))
