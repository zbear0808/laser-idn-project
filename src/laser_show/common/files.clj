(ns laser-show.common.files
  "Files on disk: what a notice says of one that can't be read or written
   (reason, failure), and the one way to write a file whole or not at all
   (replace!)."
  (:require [clojure.java.io :as io]
            [clojure.tools.logging :as log]
            [laser-show.common.util :as u])
  (:import [java.io BufferedOutputStream File FileNotFoundException FileOutputStream OutputStream]
           [java.nio.file AccessDeniedException AtomicMoveNotSupportedException CopyOption FileAlreadyExistsException
            FileSystemException Files NoSuchFileException Path StandardCopyOption]
           [java.nio.file.attribute FileAttribute]))

(set! *warn-on-reflection* true)
(set! *unchecked-math* :warn-on-boxed)

(defn- after-path
  [message]
  (second (re-matches #"(?s).* \((.+)\)" (str message))))

(defn reason
  "Why throwable t stopped op (:read or :write) of the file the user knows as file-name,
   for the end of a sentence: \"no permission to write friday.zip\", \"A.zip is in the way\",
   a file system's reason, else u/error-text."
  [op file-name ^Throwable t]
  (let [fallback (u/error-text t)]
    (cond
      (instance? AccessDeniedException t) (str "no permission to " (name op) " " file-name)
      (instance? NoSuchFileException t) (if (= :write op) "its folder isn't there" (str file-name " doesn't exist"))
      (instance? FileAlreadyExistsException t) (str (.getName (File. (str (.getFile ^FileSystemException t)))) " is in the way")
      (instance? FileSystemException t) (or (.getReason ^FileSystemException t) fallback)
      (instance? FileNotFoundException t) (or (after-path (ex-message t)) fallback)
      :else fallback)))

(defn failure
  "The sentence for op (:read or :write) of file-name that threw t: an
   ex-info's own message, else \"Couldn't write out.ild: <reason>.\"."
  [op file-name t]
  (if (and (instance? clojure.lang.ExceptionInfo t) (seq (ex-message t)))
    (ex-message t)
    (str "Couldn't " (name op) " " file-name ": " (reason op file-name t) ".")))

(defn- force-to-disk!
  [^FileOutputStream out]
  (.force (.getChannel out) true))

(defn- move-atomically!
  [^Path from ^Path to]
  (Files/move from to (into-array CopyOption [StandardCopyOption/ATOMIC_MOVE])))

(defn- refusal
  [^Path to]
  (str "its disk can't replace a file in one step, so it wasn't saved"
       (when (.exists (.toFile to)) ", and the old file is untouched")))

(defn- move-into-place!
  [^Path from ^Path to no-atomic-move]
  (try
    (move-atomically! from to)
    (catch AtomicMoveNotSupportedException e
      (case no-atomic-move
        :replace (Files/move from to (into-array CopyOption [StandardCopyOption/REPLACE_EXISTING]))
        :refuse (throw (ex-info (refusal to) {} e))))))

(defn- delete-temp!
  [^Path temp]
  (try
    (Files/deleteIfExists temp)
    (catch Exception e
      (log/error "Could not remove the temporary file" (str temp) "-" (ex-message e)))))

(defn replace!
  "Writes path whole, or throws and leaves it as it was: (write! out) to a temp file beside it, forced to
   disk; (before-move! temp), whose throw refuses it; then moved onto path in one step, or where the file
   system can't, by :no-atomic-move, a plain :replace or :refuse (an ex-info that says so)."
  [path write! {:keys [no-atomic-move before-move!]}]
  (let [target (.toAbsolutePath (.toPath (io/file path)))
        temp (.resolveSibling target (str "." (.getFileName target) "." (random-uuid) ".tmp"))]
    (Files/createDirectories (.getParent target) (make-array FileAttribute 0))
    (Files/createFile temp (make-array FileAttribute 0))
    (try
      (with-open [file-out (FileOutputStream. (.toFile temp))
                  out (BufferedOutputStream. file-out)]
        (write! out)
        (.flush out)
        (force-to-disk! file-out))
      (when before-move!
        (before-move! (.toFile temp)))
      (move-into-place! temp target no-atomic-move)
      nil
      (catch Throwable t
        (delete-temp! temp)
        (throw t)))))

(defn text-writer
  "A write! for replace! that writes text in UTF-8."
  [^String text]
  (fn [^OutputStream out]
    (.write out (.getBytes text "UTF-8"))))
