(ns laser-show.state.serialization
  "EDN text and the project zip: serialize (the clipboard, the rig and
   recent files), deserialize (the clipboard), save-to-zip!, load-from-zip,
   member-bytes and read-edn-member (projects)."
  (:require [clojure.edn :as edn]
            [clojure.java.io :as io]
            [clojure.pprint :as pprint]
            [clojure.tools.logging :as log]
            [laser-show.common.util :as u])
  (:import [java.util.zip CRC32 Deflater ZipEntry ZipFile ZipOutputStream]
           [java.io PushbackReader StringReader]
           [java.nio ByteBuffer]
           [java.nio.charset CharacterCodingException CodingErrorAction StandardCharsets]))

(defn serialize
  "Serialize Clojure data to EDN string.
   
   Options:
   - :pretty? - Pretty print with newlines
   
   Returns: EDN string
   
   Example:
   (serialize {:type :cue :data {:name \"test\"}})
   => \"{:type :cue, :data {:name \\\"test\\\"}}\""
  [data & {:keys [pretty?]}]
  (if pretty?
    (with-out-str (pprint/pprint data))
    (pr-str data)))

(defn deserialize
  "The first EDN form in edn-str, ::eof when there is none. Throws on text
   that isn't EDN.

   Example:
   (deserialize \"{:type :cue}\")
   => {:type :cue}"
  [edn-str]
  (edn/read-string {:eof ::eof} edn-str))

(defn save-to-zip!
  "Save multiple files to a zip archive, in a folder that exists.
   
   Parameters:
   - zip-path: Path to the zip file to create
   - files: Map of {filename data}, each data written as pretty-printed EDN
   - binaries: Map of {filename bytes}, each written as it is
   
   Returns: true on success, false on failure (logged)
   
   Example:
   (save-to-zip! \"project.zip\"
                 {\"metadata.edn\" {:config {...}}
                  \"hardware.edn\" {:projectors {...}}}
                 {})"
  [zip-path files binaries]
  (try
    (with-open [file-out (io/output-stream zip-path)
                zip-out (ZipOutputStream. file-out)]
      (doseq [[filename data] files]
        (let [entry (ZipEntry. ^String filename)
              edn-str (serialize data :pretty? true)]
          (.putNextEntry zip-out entry)
          (.write zip-out (.getBytes edn-str "UTF-8"))
          (.closeEntry zip-out)))
      (.setLevel zip-out Deflater/BEST_SPEED)
      (doseq [[filename ^bytes data] binaries]
        (.putNextEntry zip-out (ZipEntry. ^String filename))
        (.write zip-out data)
        (.closeEntry zip-out)))
    true
    (catch Exception e
      (log/error "Error saving to zip" zip-path ":" (.getMessage e))
      false)))

(defn- utf-8-text
  ^String [^bytes bytes]
  (try
    (str (.decode (doto (.newDecoder StandardCharsets/UTF_8)
                    (.onMalformedInput CodingErrorAction/REPORT)
                    (.onUnmappableCharacter CodingErrorAction/REPORT))
                  (ByteBuffer/wrap bytes)))
    (catch CharacterCodingException _
      (throw (ex-info "it isn't UTF-8 text" {})))))

(def ^:private end-of-text
  (Object.))

(defn read-edn-member
  "The EDN form that the member entry-name's bytes are: UTF-8 text with
   exactly one form, then nothing but whitespace and comments. The standard
   tags (#inst, #uuid) read; any other tag, an empty member, a form cut short
   or a second form throws, naming entry-name."
  [entry-name bytes]
  (let [reader (PushbackReader. (StringReader. (utf-8-text bytes)))
        read-next #(edn/read {:eof end-of-text} reader)
        form (read-next)]
    (cond
      (identical? end-of-text form)
      (throw (ex-info (str entry-name " is empty") {:entry entry-name}))

      (not (identical? end-of-text (read-next)))
      (throw (ex-info (str entry-name " has more than one form") {:entry entry-name}))

      :else form)))

(defn- entry-bytes
  ^bytes [^ZipFile zip ^ZipEntry entry]
  (let [bytes (with-open [in (.getInputStream zip entry)]
                (.readAllBytes in))]
    (cond
      (not= (.getSize entry) (alength bytes))
      (throw (ex-info (str "it is " (alength bytes) " bytes, its zip says " (.getSize entry)) {}))

      (not= (.getCrc entry) (.getValue (doto (CRC32.) (.update bytes))))
      (throw (ex-info "its CRC-32 isn't the one its zip records" {}))

      :else bytes)))

(defn- load-strict
  [zip-path filenames]
  (try
    (with-open [zip (ZipFile. (io/file zip-path))]
      (let [entries (filterv (fn [^ZipEntry e]
                               (and (not (.isDirectory e))
                                    (or (nil? filenames) (contains? filenames (.getName e)))))
                             (enumeration-seq (.entries zip)))]
        (when-let [twice (some (fn [[entry-name n]] (when (> n 1) entry-name))
                               (frequencies (map #(.getName ^ZipEntry %) entries)))]
          (throw (ex-info (str twice " is in the zip more than once") {:entry twice})))
        (into {}
              (map (fn [^ZipEntry e]
                     (let [entry-name (.getName e)]
                       (try
                         [entry-name (read-edn-member entry-name (entry-bytes zip e))]
                         (catch Exception t
                           (throw (ex-info (if (= entry-name (:entry (ex-data t)))
                                             (u/error-text t)
                                             (str entry-name ": " (u/error-text t)))
                                           {:entry entry-name}
                                           t)))))))
              entries)))
    (catch Exception t
      (throw (ex-info (u/error-text t)
                      (merge (select-keys (ex-data t) [:entry]) {:zip-path (str zip-path)})
                      t)))))

(defn member-bytes
  "{name bytes} of the members of the zip at zip-path named in names, each
   read to its end with the size and CRC-32 the zip records. A name the zip
   doesn't hold is left out. Throws ex-info naming the :entry when a member
   can't be read whole, or its zip says it is more than max-bytes long (or
   doesn't say), before it is read."
  [zip-path names max-bytes]
  (with-open [zip (ZipFile. (io/file zip-path))]
    (into {}
          (keep (fn [entry-name]
                  (when-let [^ZipEntry e (.getEntry zip ^String entry-name)]
                    (try
                      (when-not (<= 0 (.getSize e) (long max-bytes))
                        (throw (ex-info (str "its zip says it is " (.getSize e) " bytes, more than " max-bytes) {})))
                      [entry-name (entry-bytes zip e)]
                      (catch Exception t
                        (throw (ex-info (str entry-name ": " (u/error-text t)) {:entry entry-name} t)))))))
          names)))

(defn load-from-zip
  "Read a project zip (state.persistent/read-project): the zip by its
   central directory, and each member named in :filenames (every member
   when it is nil) read to its end, with the size and CRC-32 the zip
   records, as exactly one EDN form (read-edn-member). A member that isn't,
   a name the zip holds twice, or a file that isn't a whole zip throws
   ex-info: its :zip-path, and its :entry when one member is the reason.
   Never a partial map, and nothing in place of a member that can't be
   read. Other members (folders, a thumbnail) aren't read at all.

   Returns: Map of {filename data}

   Example:
   (load-from-zip \"project.zip\")
   => {\"metadata.edn\" {:config {...}}, \"hardware.edn\" {:projectors {...}}}"
  [zip-path & {:keys [filenames]}]
  (load-strict zip-path filenames))
