(ns laser-show.state.ilda-files
  "ILDA files (.ild) read from disk: one the user imports (read-file) or a
   test pattern the app ships (read-resource), and the ones a show's zip
   carries (zip-member, read-members). A file read is
   indexed and put in the ILDA store (admit!), so the clips that name it
   play; a file is never more than max-bytes long."
  (:require [clojure.java.io :as io]
            [clojure.tools.logging :as log]
            [laser-show.animation.ilda :as ilda]
            [laser-show.animation.ilda-store :as store]
            [laser-show.common.util :as u]
            [laser-show.state.serialization :as ser])
  (:import [java.io File]
           [java.nio.file Files]))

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
        file-name (.getName file)]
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
    (.getName (File. ^String path))))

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
