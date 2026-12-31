(ns laser-show.state.serialization
  "EDN text and the project zip: serialize, deserialize (the clipboard),
   write-file! (the rig, settings and recent files), save-to-zip!, load-from-zip,
   member-bytes and read-edn-member (projects)."
  (:require [clojure.edn :as edn]
            [clojure.java.io :as io]
            [clojure.pprint :as pprint]
            [clojure.tools.logging :as log]
            [laser-show.common.files :as files]
            [laser-show.common.util :as u])
  (:import [java.util.zip CRC32 Deflater ZipEntry ZipFile ZipOutputStream]
           [java.io OutputStream PushbackReader StringReader]
           [java.nio ByteBuffer]
           [java.nio.charset CharacterCodingException CodingErrorAction StandardCharsets]))

(defn serialize
  "data as an EDN string, printed in full (no length, level or meta);
   pprinted with :pretty?."
  [data & {:keys [pretty?]}]
  (binding [*print-length* nil *print-level* nil *print-meta* false]
    (if pretty?
      (with-out-str (pprint/pprint data))
      (pr-str data))))

(defn write-file!
  "Writes header, then doc as pretty EDN, to path (files/replace! with opts). {:at ms}, or {:error reason}
   (logged) with path as it was."
  [path header doc opts]
  (try
    (files/replace! path (files/text-writer (str header (serialize doc :pretty? true))) opts)
    {:at (System/currentTimeMillis)}
    (catch Exception e
      (log/error e "Could not write" (str path))
      {:error (files/reason :write (.getName (io/file path)) e)})))

(defn deserialize
  "The first EDN form in edn-str, ::eof for none; throws on text that
   isn't EDN."
  [edn-str]
  (edn/read-string {:eof ::eof} edn-str))

(defn save-to-zip!
  "Writes a zip to the OutputStream out, left open: files {name data} as EDN
   on one line each, binaries {name bytes} as they are. nil; a failure throws,
   for the caller to word."
  [^OutputStream out files binaries]
  (let [zip-out (ZipOutputStream. out)]
    (doseq [[filename data] files]
      (let [entry (ZipEntry. ^String filename)
            edn-str (serialize data)]
        (.putNextEntry zip-out entry)
        (.write zip-out (.getBytes edn-str "UTF-8"))
        (.closeEntry zip-out)))
    (.setLevel zip-out Deflater/BEST_SPEED)
    (doseq [[filename ^bytes data] binaries]
      (.putNextEntry zip-out (ZipEntry. ^String filename))
      (.write zip-out data)
      (.closeEntry zip-out))
    (.finish zip-out)
    (.flush zip-out))
  nil)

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
  "The one EDN form a member's bytes hold (UTF-8, then only whitespace and
   comments; #inst and #uuid read); any other tag, an empty member, a cut form
   or a second one throws, naming entry-name."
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
      (throw (ex-info (files/reason :read (.getName (io/file zip-path)) t)
                      (merge (select-keys (ex-data t) [:entry]) {:zip-path (str zip-path)})
                      t)))))

(defn member-bytes
  "{name bytes} of the zip's members in names (one it lacks left out), each
   read whole against its recorded size and CRC-32; throws ex-info {:entry}
   for one that can't be, or that is (or may be) over max-bytes."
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
  "A project zip's {name form}, each member of :filenames (nil: all) read
   whole with its size and CRC-32 as one EDN form (read-edn-member). Anything
   else throws ex-info {:zip-path :entry}; never a partial map."
  [zip-path & {:keys [filenames]}]
  (load-strict zip-path filenames))
