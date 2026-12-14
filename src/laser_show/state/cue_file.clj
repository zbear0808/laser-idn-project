(ns laser-show.state.cue-file
  "One cue saved as a plain EDN file (plans/2026-12-13-cue-browser/00-plan.md P2): the
   clip a copy makes, with the cue's :name, and :ilda-files {sha file-name} naming the
   .ild files it plays, which sit beside it in its folder. A read runs the clipboard's
   checks (clipboard/<-system-text, payload) and reads each .ild, which must have the
   sha the cue names. A save never writes over a file: a taken name gets the next free."
  (:require [clojure.java.io :as io]
            [clojure.string :as str]
            [clojure.tools.logging :as log]
            [laser-show.animation.cue-chains :as cue-chains]
            [laser-show.animation.ilda :as ilda]
            [laser-show.animation.ilda-store :as ilda-store]
            [laser-show.common.util :as u]
            [laser-show.state.clipboard :as clipboard]
            [laser-show.state.ilda-files :as ilda-files]
            [laser-show.state.rig-store :as rig-store]
            [laser-show.state.serialization :as ser])
  (:import [java.io File]
           [java.nio.file Files OpenOption StandardOpenOption]))

(set! *warn-on-reflection* true)

(def extension
  "A cue file's extension."
  ".edn")

(defn cue-name
  "What a cue is called in its file and its file's name: its :name, else the text its
   cell shows (cue-chains/label), else \"Cue\"."
  [cell]
  (let [text (cue-chains/label (assoc (cue-chains/grid-content cell) :name (:name cell)))]
    (if (str/blank? text) "Cue" text)))

(defn- file-stem
  [text]
  (let [stem (str/trim (str/replace text #"[/\\:*?\"<>|\p{Cntrl}]" " "))]
    (if (or (str/blank? stem) (str/starts-with? stem ".")) "Cue" stem)))

(defn- split-ext
  [file-name]
  (let [i (str/last-index-of file-name ".")]
    (if (and i (pos? i)) [(subs file-name 0 i) (subs file-name i)] [file-name ""])))

(defn unique-name
  "stem + ext when taken (a set of file names) hasn't it, else \"stem 2\" + ext, then 3
   and on: the first free."
  [taken stem ext]
  (first (remove taken (cons (str stem ext) (map #(str stem " " % ext) (iterate inc 2))))))

(defn cue-doc
  "The map a cue file holds: {:type :cue-chain :name :data cell :ilda-files}."
  [cell name ilda-files]
  {:type :cue-chain :name name :data cell :ilda-files ilda-files})

(defn- string-map? [m]
  (and (map? m) (every? string? (keys m)) (every? string? (vals m))))

(defn cue-of
  "{:cell :name :ilda-files} of a cue file's text, or {:error text}: it must read as the
   clip a copy makes (clipboard/<-system-text), not hold a timeline, and name in
   :ilda-files every ILDA file its clips play. file-name is the file's, for the errors."
  [text file-name]
  (let [clip (clipboard/<-system-text text)
        cell (some-> clip (clipboard/payload :cue-chain))
        ilda-names (:ilda-files clip)]
    (cond
      (nil? clip) {:error (str file-name " isn't a cue.")}
      (clipboard/timeline-clip? clip) {:error (str file-name " holds a timeline. Timeline shows live in the Shows tab.")}
      (nil? cell) {:error (str file-name " holds no cue.")}
      (not (string-map? ilda-names)) {:error (str file-name " doesn't say which .ild files it plays.")}
      :else (if-let [missing (seq (remove (set (keys ilda-names)) (keys (ilda/files-in cell))))]
              {:error (str file-name " plays " (str/join ", " (map #(:name (get (ilda/files-in cell) %)) missing))
                           " but doesn't say where " (if (next missing) "they are." "it is."))}
              {:cell cell
               :name (if (string? (:name clip)) (:name clip) (cue-name cell))
               :ilda-files ilda-names}))))

(defn- names-in [^File folder]
  (set (some->> (.list folder) seq)))

(defn- same-bytes? [^File file sha]
  (and (.isFile file)
       (<= (.length file) (long ilda-files/max-bytes))
       (= sha (ilda-store/sha-256 (Files/readAllBytes (.toPath file))))))

(defn- write-new! [^File file ^bytes data]
  (Files/write (.toPath file) data
               ^"[Ljava.nio.file.OpenOption;" (into-array OpenOption [StandardOpenOption/CREATE_NEW StandardOpenOption/WRITE])))

(defn- place-ilda!
  [^File folder taken [sha {:keys [name]}] ^bytes data]
  (let [[stem ext] (split-ext (file-stem (str name)))
        wanted (io/file folder (str stem ext))]
    (if (same-bytes? wanted sha)
      [taken (.getName wanted)]
      (let [free (unique-name taken stem ext)]
        (write-new! (io/file folder free) data)
        [(conj taken free) free]))))

(defn write!
  "Save cell into folder as <its name>.edn, and beside it each ILDA file it plays (one
   with the same bytes there already is used, not copied). {:path :name}, or {:error
   text}: the store lacks some file's bytes, or the folder can't be written."
  [folder cell]
  (let [dir (io/file folder)
        files (ilda/files-in cell)
        have (ilda-store/bytes-of (keys files))
        missing (sort (keep (fn [[sha file]] (when-not (contains? have sha) (:name file))) files))
        name (cue-name cell)]
    (if (seq missing)
      {:error (str name " plays " (str/join ", " missing) ", not read in this session; import "
                   (if (next missing) "them" "it") " again, or delete those clips.")}
      (try
        (.mkdirs dir)
        (let [[taken ilda-names] (reduce (fn [[taken names] [sha :as entry]]
                                           (let [[taken file-name] (place-ilda! dir taken entry (get have sha))]
                                             [taken (assoc names sha file-name)]))
                                         [(names-in dir) {}]
                                         (sort-by key files))
              file (io/file dir (unique-name taken (file-stem name) extension))]
          (rig-store/write-text! file (io/file (str file "." (random-uuid) ".tmp"))
                                 (ser/serialize (cue-doc cell name ilda-names) :pretty? true)
                                 (constantly nil))
          {:path (str file) :name name})
        (catch Exception e
          (log/warn e "Couldn't save the cue" name "in" folder)
          {:error (str "Couldn't save " name " in " (.getName dir) ": " (u/error-text e) ".")})))))

(defn- read-ilda
  [^File folder sha file-name]
  (let [file (io/file folder file-name)
        result (if (.isFile file)
                 (ilda-files/read-file (str file))
                 {:error (str "it plays " file-name ", which isn't in " (.getName folder) ".")})]
    (cond
      (:error result) result
      (not= sha (get-in result [:file :sha])) {:error (str file-name " in " (.getName folder) " isn't the file it plays.")}
      :else nil)))

(defn read-file
  "The cue in the cue file at path: {:cell :name}, its ILDA files read into the
   store, or {:error text} saying why not (cue-of, a .ild missing or changed, the file
   too long or unreadable)."
  [path]
  (let [file (io/file path)
        file-name (.getName file)]
    (try
      (if (> (.length file) (long clipboard/max-system-text-length))
        {:error (str file-name " is too long to be a cue.")}
        (let [{:keys [error ilda-files] :as cue} (cue-of (slurp file) file-name)]
          (or (when error cue)
              (some (fn [[sha ild]]
                      (when-let [{e :error} (read-ilda (.getParentFile (.getAbsoluteFile file)) sha ild)]
                        {:error (str "Couldn't load " file-name ": " e)}))
                    ilda-files)
              (select-keys cue [:cell :name]))))
      (catch Exception e
        (log/warn e "Couldn't read the cue file" path)
        {:error (str "Couldn't read " file-name ": " (u/error-text e) ".")}))))

(defn- kind-of
  [^File file]
  (let [n (str/lower-case (.getName file))]
    (cond
      (.isDirectory file) :folder
      (str/ends-with? n ".ild") :ilda
      (str/ends-with? n ".zip") :show
      (str/ends-with? n extension) :cue)))

(defn- cue-entry?
  [^File file]
  (try
    (and (<= (.length file) (long clipboard/max-system-text-length))
         (nil? (:error (cue-of (slurp file) (.getName file)))))
    (catch Exception _ false)))

(defn list-folder
  "{:entries [{:name :kind :path}]} of folder, not its subfolders, :kind :folder, :cue (an
   .edn that reads as one, cue-of), :ilda or :show (a .zip), folders first, then by name,
   hidden and other files left out; {:error text} when it isn't a folder it can list."
  [folder]
  (let [dir (io/file folder)
        files (when (.isDirectory dir) (.listFiles dir))]
    (if (nil? files)
      {:error (str (.getName dir) " isn't there.")}
      {:entries (->> files
                     (remove #(str/starts-with? (.getName ^File %) "."))
                     (keep (fn [^File f]
                             (when-let [kind (kind-of f)]
                               (when (or (not= :cue kind) (cue-entry? f))
                                 {:name (.getName f) :kind kind :path (str f)}))))
                     (sort-by (juxt #(if (= :folder (:kind %)) 0 1) #(str/lower-case (:name %))))
                     vec)})))
