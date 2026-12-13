(ns laser-show.state.ilda-files
  "ILDA files (.ild) read from disk: one the user imports (read-file) or a
   test pattern the app ships (read-resource), and the ones a show's zip
   carries (zip-member, read-members). A file read is
   indexed and put in the ILDA store (admit!), so the clips that name it
   play; a file is never more than max-bytes long. And the one an export
   writes (write-file!), whole or not at all."
  (:require [clojure.java.io :as io]
            [clojure.tools.logging :as log]
            [laser-show.animation.ilda :as ilda]
            [laser-show.animation.ilda-store :as store]
            [laser-show.common.util :as u]
            [laser-show.state.serialization :as ser])
  (:import [java.io BufferedOutputStream File OutputStream]
           [java.nio.file CopyOption Files OpenOption Path StandardCopyOption]
           [java.nio.file.attribute FileAttribute]))

(set! *warn-on-reflection* true)

(def max-bytes
  "The longest ILDA file read, imported or in a zip: 64 MiB, about 8
   million points."
  (* 64 1024 1024))

(defn- max-text []
  (str (quot (long max-bytes) (* 1024 1024)) " MB"))

(defn admit!
  "Index data, the bytes of file-name (ilda/index), put it in the ILDA
   store, and return {:sha :index}. Throws as ilda/index does when data
   isn't a whole ILDA file."
  [file-name ^bytes data]
  (let [index (ilda/index data)
        sha (store/sha-256 data)]
    (store/put! sha file-name data index)
    {:sha sha :index index}))

(defn- imported [file-name data]
  (try
    (let [{:keys [sha index]} (admit! file-name data)]
      {:file {:sha sha :name file-name :frames (count (:frames index))}
       :projector (:projector (first (:frames index)))
       :skipped-projectors (:skipped-projectors index)})
    (catch clojure.lang.ExceptionInfo e
      {:error (ilda/refusal-text file-name (ex-data e))})))

(defn file-name
  "The name of the file at path, without its folder: \"show.ild\"."
  [^String path]
  (.getName (File. path)))

(defn write-file!
  "Write the file at path by calling (write-pieces write!), which calls
   write! with each piece of the file's bytes in order, and return path.
   The pieces go through a buffer into a temporary file in path's folder,
   which replaces path only once write-pieces has returned, so neither a
   failure part way nor a crash leaves half a file: whatever write-pieces
   throws is thrown, with path as it was and no temporary file left."
  [^String path write-pieces]
  (let [target (.toPath (File. path))
        ^Path folder (or (.getParent (.toAbsolutePath target)) (.toAbsolutePath (.toPath (File. "."))))
        temp (Files/createTempFile folder (str "." (file-name path) ".") ".part" (make-array FileAttribute 0))]
    (try
      (with-open [out (BufferedOutputStream. (Files/newOutputStream temp (make-array OpenOption 0)))]
        (write-pieces (fn [^bytes piece] (.write ^OutputStream out piece))))
      (Files/move temp target (into-array CopyOption [StandardCopyOption/REPLACE_EXISTING StandardCopyOption/ATOMIC_MOVE]))
      path
      (catch Throwable t
        (Files/deleteIfExists temp)
        (throw t)))))

(defn write-failure
  "What a write of the file at path that threw t gives back: {:error text},
   the text a notice shows: an ex-info's own sentence (an export's
   refusal), else what failed."
  [path ^Throwable t]
  {:error (if (and (instance? clojure.lang.ExceptionInfo t) (seq (ex-message t)))
            (ex-message t)
            (str "Couldn't write " (file-name path) ": " (u/error-text t) "."))})

(defn read-failure
  "What a read of the file or test pattern named file-name that threw t
   gives back: {:error text}, the text a notice shows."
  [file-name t]
  {:error (str "Couldn't read " file-name ": " (u/error-text t) ".")})

(defn read-file
  "Import the .ild file at path (admit!): {:file {:sha :name :frames}
   :projector :skipped-projectors}, its frames those of :projector, the
   lowest projector number in it; or {:error text} saying why it wasn't
   (longer than max-bytes, not a whole ILDA file, unreadable)."
  [^String path]
  (let [file (File. path)
        file-name (file-name path)]
    (try
      (if (> (.length file) (long max-bytes))
        {:error (str file-name " is larger than " (max-text) ", more than an ILDA file this app reads.")}
        (imported file-name (Files/readAllBytes (.toPath file))))
      (catch Exception e
        (log/warn e "Couldn't read the ILDA file at" path)
        (read-failure file-name e)))))

(defn source-name
  "The name a read of the ILDA file at path, or of the test pattern
   resource, gives its file in a notice."
  [{:keys [path resource]}]
  (if (some? resource)
    (:name (ilda/test-pattern resource) resource)
    (file-name path)))

(defn read-resource
  "Import one of the test patterns the app ships (ilda/test-patterns), by
   its :resource, as read-file imports a file: the same result, the file
   named by its :name; {:error text} for a resource that isn't one, or
   that this build doesn't have."
  [resource]
  (if-let [{file-name :name} (ilda/test-pattern resource)]
    (if-let [url (io/resource resource)]
      (try
        (imported file-name (with-open [in (io/input-stream url)] (.readAllBytes in)))
        (catch Exception e
          (log/warn e "Couldn't read the ILDA test pattern" resource)
          (read-failure file-name e)))
      {:error (str "This build has no " file-name ".")})
    {:error (str resource " isn't a test pattern this app ships.")}))

(defn zip-member
  "The zip member that holds the ILDA file whose SHA-256 is sha."
  [sha]
  (str "ilda/" sha ".ild"))

(defn read-members
  "{sha bytes} of the ILDA files refs ({sha name}) names, from the zip at
   zip-path. Throws ex-info naming the file when one isn't in it, is longer
   than max-bytes, can't be read whole, or hasn't the hash it is named by."
  [zip-path refs]
  (let [found (ser/member-bytes zip-path (map zip-member (keys refs)) max-bytes)]
    (into {}
          (map (fn [[sha file-name]]
                 (let [^bytes data (get found (zip-member sha))]
                   (when-not data
                     (throw (ex-info (str "the ILDA file " file-name " isn't in it") {:entry (zip-member sha)})))
                   (when-not (= sha (store/sha-256 data))
                     (throw (ex-info (str "the ILDA file " file-name " isn't the one its show names") {:entry (zip-member sha)})))
                   [sha data])))
          refs)))
