(ns laser-show.state.ilda-files
  "ILDA files (.ild) on disk: one the user imports (read-file; an .svg is drawn
   into a one-frame .ild, svg-imported), a test pattern the app ships
   (read-resource), those a show's zip carries (zip-member, read-members),
   each indexed into the ILDA store (admit!) and at most max-bytes; and the
   one an export writes whole or not at all (write-file!)."
  (:require [clojure.java.io :as io]
            [clojure.string :as str]
            [clojure.tools.logging :as log]
            [laser-show.animation.ilda :as ilda]
            [laser-show.animation.ilda-store :as store]
            [laser-show.animation.svg :as svg]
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
  "Writes path from (write-pieces write!), the pieces through a temp file
   beside it that replaces path only once all are written: a throw is thrown
   again, path as it was, no temp left. Returns path."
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

(defn svg-imported
  "Admits the SVG file-name, its bytes data, as the .ild of the one frame
   svg/frame-of draws of it (ILDA format 5, named by the file's stem):
   read-file's map plus :notes, or {:error text} for one svg refuses."
  [^String file-name ^bytes data]
  (try
    (when (> (alength data) (long svg/max-bytes))
      (throw (ex-info "SVG too big" {:reason :too-big})))
    (let [{:keys [frame notes]} (svg/frame-of data)
          stem (str/replace file-name #"(?i)\.svg$" "")]
      (assoc (imported file-name (ilda/encode [frame] {:format 5 :name stem})) :notes notes))
    (catch clojure.lang.ExceptionInfo e
      {:error (svg/refusal-text file-name (ex-data e))})))

(defn- svg-path? [^String path]
  (str/ends-with? (str/lower-case path) ".svg"))

(defn read-file
  "Imports the .ild or .svg (svg-imported) at path: {:file {:sha :name
   :frames} :projector :skipped-projectors} (the lowest projector's frames),
   with :notes for an SVG, or {:error text}."
  [^String path]
  (let [file (File. path)
        file-name (file-name path)
        svg? (svg-path? path)]
    (try
      (cond
        (and svg? (> (.length file) (long svg/max-bytes))) {:error (svg/refusal-text file-name {:reason :too-big})}
        svg? (svg-imported file-name (Files/readAllBytes (.toPath file)))
        (> (.length file) (long max-bytes)) {:error (str file-name " is larger than " (max-text) ", more than an ILDA file this app reads.")}
        :else (imported file-name (Files/readAllBytes (.toPath file))))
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
  "Imports a shipped test pattern by its :resource, as read-file does,
   named by its :name; {:error text} for one this build doesn't have."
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

(defn- checked-members
  [found refs]
  (into {}
        (map (fn [[sha file-name]]
               (let [^bytes data (get found (zip-member sha))]
                 (when-not data
                   (throw (ex-info (str "the ILDA file " file-name " isn't in it") {:entry (zip-member sha)})))
                 (when-not (= sha (store/sha-256 data))
                   (throw (ex-info (str "the ILDA file " file-name " isn't the one its show names") {:entry (zip-member sha)})))
                 [sha data])))
        refs))

(defn read-members
  "{sha bytes} of the ILDA files refs ({sha name}) names, from the zip at
   zip-path. Throws ex-info naming the file when one isn't in it, is longer
   than max-bytes, can't be read whole, or hasn't the hash it is named by."
  [zip-path refs]
  (checked-members (ser/member-bytes zip-path (map zip-member (keys refs)) max-bytes) refs))

(defn read-resources
  "read-members for a show shipped on the classpath: each file under folder,
   found with resource-fn."
  [folder resource-fn refs]
  (checked-members (into {}
                         (keep (fn [member]
                                 (when-let [url (resource-fn (str folder member))]
                                   [member (with-open [in (io/input-stream url)] (.readAllBytes in))])))
                         (map zip-member (keys refs)))
                   refs))
