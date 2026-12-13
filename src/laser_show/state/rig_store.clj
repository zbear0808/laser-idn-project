(ns laser-show.state.rig-store
  "The rig file on disk; state.rig-file is the pure side. read! always
   starts the app (an unreadable file kept aside, the backup or an empty rig
   used); write! never leaves half a file; lock! lets one window write; one
   rig-writer thread writes the newest submitted rig write-delay-ms after the
   last submit, and flush! now (Exit, stop!, a shutdown hook)."
  (:require [clojure.edn :as edn]
            [clojure.java.io :as io]
            [clojure.string :as str]
            [clojure.tools.logging :as log]
            [laser-show.common.worker :as worker]
            [laser-show.state.rig-file :as rig-file]
            [laser-show.state.serialization :as ser])
  (:import [java.io File]
           [java.nio ByteBuffer]
           [java.nio.channels FileChannel FileLock OverlappingFileLockException]
           [java.nio.file AccessDeniedException AtomicMoveNotSupportedException CopyOption FileSystemException
            Files NoSuchFileException OpenOption StandardCopyOption StandardOpenOption]
           [java.time Instant ZoneId]
           [java.time.format DateTimeFormatter]
           [java.util Locale]
           [java.util.concurrent ExecutorService Future ScheduledExecutorService ScheduledFuture
            TimeUnit TimeoutException]))

(defn- sibling
  ^File [path suffix]
  (io/file (str path suffix)))

(def header
  "The two lines on top of every rig file."
  (str ";; Laser Show rig: your projectors, their order, safety zones and calibration.\n"
       ";; Saved automatically. Delete this file to start with an empty rig.\n"))

(defn- parse
  [^File file]
  (try
    (let [doc (edn/read-string (slurp file))]
      (when (rig-file/valid-rig-document? doc)
        doc))
    (catch Exception e
      (log/warn "The rig file" (str file) "can't be read:" (.getMessage e))
      nil)))

(defn- reason
  [^Throwable e]
  (let [file-name #(or (some-> (.getFile ^FileSystemException e) io/file .getName) "the rig file")]
    (cond
      (instance? AccessDeniedException e) (str "no permission to write " (file-name))
      (instance? NoSuchFileException e) (str (file-name) " doesn't exist")
      (and (instance? FileSystemException e) (.getReason ^FileSystemException e)) (.getReason ^FileSystemException e)
      (not (str/blank? (.getMessage e))) (.getMessage e)
      :else (.getSimpleName (class e)))))

(defn- time-text [pattern ms ^ZoneId zone]
  (.format (DateTimeFormatter/ofPattern pattern Locale/ENGLISH) (.atZone (Instant/ofEpochMilli ms) zone)))

(defn- keep-aside!
  [^File file now zone]
  (let [base (str "rig-unreadable-" (time-text "yyyy-MM-dd-HHmmss" now zone))
        target (->> (cons base (map #(str base "-" %) (iterate inc 2)))
                    (map #(io/file (.getParentFile (.getAbsoluteFile file)) (str % ".edn")))
                    (remove #(.exists ^File %))
                    first)]
    (try
      (Files/move (.toPath file) (.toPath ^File target) (make-array CopyOption 0))
      (.getName ^File target)
      (catch Exception e
        (log/error e "Could not keep the unreadable rig file aside")
        nil))))

(defn- unreadable-notice [kept backup-ms zone]
  (let [kept-text (when kept (str "kept as " kept))]
    (if backup-ms
      (str "Your rig file couldn't be read, so its backup from " (time-text "d MMM HH:mm" backup-ms zone) " is in use."
           (when kept-text (str " The broken file was " kept-text ".")))
      (str "Your rig file couldn't be read."
           (when kept-text (str " It was " kept-text ","))
           (if kept-text " and the rig starts empty." " The rig starts empty.")))))

(defn read!
  "The rig file at path: {:status :doc :notice}, :status :missing, :ok,
   :recovered (unreadable: kept aside, rig.edn.bak used) or :reset (no backup
   reads). opts :read-only? leaves an unreadable file; :now and :zone for tests."
  ([path] (read! path {}))
  ([path {:keys [now zone read-only?] :or {now (System/currentTimeMillis) zone (ZoneId/systemDefault)}}]
   (let [file (io/file path)]
     (if-not (.exists file)
       {:status :missing}
       (if-let [doc (parse file)]
         {:status :ok :doc doc}
         (let [kept (when-not read-only? (keep-aside! file now zone))
               backup (sibling path ".bak")
               backup-doc (when (.exists backup) (parse backup))]
           (if backup-doc
             {:status :recovered
              :doc backup-doc
              :notice (unreadable-notice kept (.lastModified backup) zone)}
             {:status :reset
              :notice (unreadable-notice kept nil zone)})))))))

(defn- force-write!
  [^File file ^String text]
  (with-open [channel (FileChannel/open (.toPath file)
                                        (into-array OpenOption [StandardOpenOption/CREATE
                                                                StandardOpenOption/TRUNCATE_EXISTING
                                                                StandardOpenOption/WRITE]))]
    (let [buffer (ByteBuffer/wrap (.getBytes text "UTF-8"))]
      (while (.hasRemaining buffer)
        (.write channel buffer))
      (.force channel true))))

(defn- move-into-place!
  [^File from ^File to]
  (try
    (Files/move (.toPath from) (.toPath to) (into-array CopyOption [StandardCopyOption/ATOMIC_MOVE]))
    (catch AtomicMoveNotSupportedException _
      (Files/move (.toPath from) (.toPath to) (into-array CopyOption [StandardCopyOption/REPLACE_EXISTING])))))

(defn write-text!
  "Write text to file through tmp: forced to disk, then (before-move!), then
   moved onto file in one step where the file system can; the folder is made
   when missing. A throw deletes tmp and is thrown again, file as it was."
  [^File file ^File tmp text before-move!]
  (try
    (some-> (.getParentFile (.getAbsoluteFile file)) .toPath (Files/createDirectories (make-array java.nio.file.attribute.FileAttribute 0)))
    (force-write! tmp text)
    (before-move!)
    (move-into-place! tmp file)
    (catch Exception e
      (try (Files/deleteIfExists (.toPath tmp)) (catch Exception _))
      (throw e))))

(defn write!
  "Writes doc to path through rig.edn.tmp (write-text!), a file that reads
   copied to rig.edn.bak first. {:at ms}, or {:error reason} with the file and
   backup as they were."
  [path doc]
  (let [file (io/file path)
        tmp (sibling path ".tmp")]
    (try
      (write-text! file tmp (str header (ser/serialize doc :pretty? true))
                   #(when (and (.exists file) (parse file))
                      (Files/copy (.toPath file) (.toPath (sibling path ".bak")) (into-array CopyOption [StandardCopyOption/REPLACE_EXISTING]))))
      {:at (System/currentTimeMillis)}
      (catch Exception e
        (log/error e "Could not write the rig file" (str path))
        {:error (reason e)}))))

(defonce ^{:private true}
  !held
  (atom {}))

(defonce ^{:private true}
  !session
  (atom nil))

(defn- lock-key [path]
  (str (.normalize (.toAbsolutePath (.toPath (sibling path ".lock"))))))

(defn try-lock
  "Takes path's rig.edn.lock: a key for release!, or nil while another
   window holds it; one held in this process is refused without reopening the
   file, so the OS lock is never let go."
  [path]
  (let [k (lock-key path)]
    (locking !held
      (when-not (contains? @!held k)
        (let [file (io/file k)]
          (.mkdirs (.getParentFile file))
          (let [channel (FileChannel/open (.toPath file) (into-array OpenOption [StandardOpenOption/CREATE StandardOpenOption/WRITE]))
                lock (try (.tryLock channel)
                          (catch OverlappingFileLockException _ nil)
                          (catch Exception e (.close channel) (throw e)))]
            (if lock
              (do (swap! !held assoc k {:channel channel :lock lock})
                  k)
              (do (.close channel)
                  nil))))))))

(defn release!
  "Let go of a lock try-lock gave."
  [k]
  (locking !held
    (when-let [{:keys [^FileChannel channel ^FileLock lock]} (get @!held k)]
      (swap! !held dissoc k)
      (try (.release lock) (finally (.close channel))))
    nil))

(defn lock!
  "Takes path's lock for the session: true, or false when another window
   has the rig (read only, Q-ZR-4). A lock file that can't be made doesn't stop
   the app: true."
  [path]
  (try
    (if-let [k (try-lock path)]
      (do (reset! !session k) true)
      false)
    (catch Exception e
      (log/warn "The rig file can't be locked, so this window writes it anyway:" (str path) (.getMessage e))
      true)))

(defn unlock!
  "Let go of the session's lock, if one is held."
  []
  (when-let [k @!session]
    (reset! !session nil)
    (release! k))
  nil)

(def write-delay-ms
  "How long after the last change the rig is written."
  500)

(def flush-ms
  "How long Exit and shutdown wait for the rig writer to finish (flush!)."
  2000)

(defonce ^{:private true}
  !writer
  (delay (java.util.concurrent.Executors/newSingleThreadScheduledExecutor (worker/daemon-factory "rig-writer"))))

(defonce ^{:private true}
  !pending
  (atom nil))

(defonce ^{:private true}
  !submitted
  (atom 0))

(defn- write-pending!
  []
  (when-let [{:keys [path doc on-result then]} (first (swap-vals! !pending (constantly nil)))]
    (let [result (write! path doc)]
      (when on-result
        (try (on-result (cond-> result (some? then) (assoc :then then)))
             (catch Throwable t
               (log/error t "The rig writer's result could not be reported")))))))

(defn submit!
  "Keeps doc as the rig to write to path, replacing one not written, and
   writes it delay-ms after the last submit on rig-writer; on-result gets {:at}
   or {:error} (with then as :then), a superseded rig's never."
  ([path doc on-result] (submit! path doc on-result write-delay-ms))
  ([path doc on-result delay-ms] (submit! path doc on-result delay-ms nil))
  ([path doc on-result delay-ms then]
   (let [^ScheduledExecutorService writer @!writer]
     (locking !pending
       (when-let [^ScheduledFuture task (:task @!pending)]
         (.cancel task false))
       (let [n (swap! !submitted inc)]
         (swap! !pending (fn [superseded]
                           (let [then (if (some? then) then (:then superseded))]
                             (cond-> {:path path :doc doc :on-result on-result :n n}
                               (some? then) (assoc :then then)))))
         (let [task (.schedule writer ^Runnable write-pending! (long delay-ms) TimeUnit/MILLISECONDS)]
           (swap! !pending #(cond-> % (= n (:n %)) (assoc :task task)))))))))

(defn flush!
  "Writes the pending rig now and waits up to timeout-ms for every rig
   submitted before: true when done, false when late (logged) or interrupted
   (flag kept). Not from rig-writer itself."
  [timeout-ms]
  (if-not (realized? !writer)
    true
    (let [^Future done (locking !pending
                         (when-let [^ScheduledFuture task (:task @!pending)]
                           (.cancel task false))
                         (.submit ^ExecutorService @!writer ^Runnable write-pending!))]
      (try
        (.get done (long timeout-ms) TimeUnit/MILLISECONDS)
        true
        (catch TimeoutException _
          (log/warn "The rig file was not written within" timeout-ms "ms")
          false)
        (catch InterruptedException _
          (.interrupt (Thread/currentThread))
          false)))))

(defonce ^:private shutdown-hook
  (delay
    (let [hook (Thread. ^Runnable #(flush! flush-ms) "rig-flush-on-shutdown")]
      (.addShutdownHook (Runtime/getRuntime) hook)
      hook)))

(defn install-shutdown-hook!
  "Register (once) a JVM shutdown hook that writes the pending rig, and
   waits for the write running (flush!), so a change made just before the
   app ends still reaches the file."
  []
  @shutdown-hook)
