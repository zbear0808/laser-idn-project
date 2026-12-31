(ns laser-show.state.cell-file
  "A grid cell saved as a plain EDN file: a cue,
   the clip a copy makes with :ilda-files {sha file-name} naming the .ild files beside it
   it plays (each read must have that sha), or an effects cell, {:type :effects-cell :name
   :data}, saved and loaded off. A read runs the clipboard's checks (clipboard/<-system-text,
   payload); a save never writes over a file, whatever the case of its name."
  (:require [clojure.java.io :as io]
            [clojure.string :as str]
            [clojure.tools.logging :as log]
            [laser-show.animation.chains :as chains]
            [laser-show.animation.cue-chains :as cue-chains]
            [laser-show.animation.ilda :as ilda]
            [laser-show.animation.ilda-store :as ilda-store]
            [laser-show.common.files :as files]
            [laser-show.state.clipboard :as clipboard]
            [laser-show.state.ilda-files :as ilda-files]
            [laser-show.state.persistent :as persistent]
            [laser-show.state.serialization :as ser])
  (:import [java.io File]
           [java.nio.file CopyOption FileAlreadyExistsException Files OpenOption StandardOpenOption]))

(set! *warn-on-reflection* true)

(def ^:private extension ".edn")

(def ^:private ilda-extension ".ild")

(def ^:private fallback-name "Cue")

(def ^:private effects-fallback-name "Effects")

(defn cue-name
  "A cue's name for a file or a list: its cell's label (cue-chains/label), \"Cue\" when blank."
  [cell]
  (let [text (cue-chains/label (assoc (cue-chains/grid-content cell) :name (:name cell)))]
    (if (str/blank? text) fallback-name text)))

(defn effects-name
  "An effects cell's name for a file or a list: its :name, else its first effect's id as
   words, \"Effects\" when it has neither."
  [cell]
  (let [named (:name cell)
        first-id (some :effect-id (:leaves (chains/stored-effect-content (:items cell))))]
    (cond
      (and (string? named) (not (str/blank? named))) named
      (keyword? first-id) (str/replace (name first-id) "-" " ")
      :else effects-fallback-name)))

(defn file-stem
  "text as a file's name without its extension: characters a file system refuses become
   spaces, \"Cue\" when nothing is left."
  [text]
  (let [stem (str/trim (str/replace text #"[/\\:*?\"<>|\p{Cntrl}]" " "))]
    (if (or (str/blank? stem) (str/starts-with? stem ".")) fallback-name stem)))

(defn- split-ext
  [file-name]
  (let [i (str/last-index-of file-name ".")]
    (if (and i (pos? i)) [(subs file-name 0 i) (subs file-name i)] [file-name ""])))

(defn- ilda-stem
  [file-name]
  (let [[stem ext] (split-ext (file-stem (str file-name)))]
    (if (= ilda-extension (str/lower-case ext)) [stem ext] [(file-stem (str file-name)) ilda-extension])))

(defn unique-name
  "stem + ext when taken (a set of file names) hasn't it in any case, else \"stem 2\" +
   ext, then 3 and on: the first free on a file system that ignores case too."
  [taken stem ext]
  (let [taken (set (map str/lower-case taken))]
    (first (remove #(contains? taken (str/lower-case %))
                   (cons (str stem ext) (map #(str stem " " % ext) (iterate inc 2)))))))

(defn cue-doc
  "The map a cue file holds: {:type :cue-chain :name :data cell :ilda-files}."
  [cell name ilda-files]
  {:type :cue-chain :name name :data cell :ilda-files ilda-files})

(defn effects-doc
  "The map an effect file holds: {:type :effects-cell :name :data cell}, the cell off."
  [cell name]
  {:type :effects-cell :name name :data (dissoc cell :active?)})

(defn- bare-file-name? [n]
  (and (string? n)
       (not (str/blank? n))
       (not (contains? #{"." ".."} n))
       (not (re-find #"[/\\]" n))))

(defn- string-map? [m]
  (and (map? m) (every? string? (keys m)) (every? bare-file-name? (vals m))))

(defn cue-of
  "{:cell :name :ilda-files} of a cue file's text, or {:error text}: the clip a copy makes
   (clipboard/<-system-text), no timeline, and :ilda-files bare file names for every ILDA
   file its clips play (only those kept). file-name is the file's, for the errors."
  [text file-name]
  (let [clip (clipboard/<-system-text text)
        cell (some-> clip (clipboard/payload :cue-chain))
        ilda-names (:ilda-files clip)
        played (some-> cell ilda/files-in)]
    (cond
      (nil? clip) {:error (str file-name " isn't a cue.")}
      (clipboard/timeline-clip? clip) {:error (str file-name " holds a timeline. Timeline shows live in the Shows tab.")}
      (= :effects-cell (:type clip)) {:error (str file-name " holds effects: drop it on the effects grid.")}
      (nil? cell) {:error (str file-name " holds no cue.")}
      (not (string-map? ilda-names)) {:error (str file-name " doesn't say which .ild files beside it it plays.")}
      :else (if-let [missing (seq (remove (set (keys ilda-names)) (keys played)))]
              {:error (str file-name " plays " (str/join ", " (map #(:name (get played %)) missing))
                           " but doesn't say where " (if (next missing) "they are." "it is."))}
              {:cell cell
               :name (if (string? (:name clip)) (:name clip) (cue-name cell))
               :ilda-files (select-keys ilda-names (keys played))}))))

(defn effects-of
  "{:cell :name} of an effect file's text, the cell off, or {:error text}: the clip an
   effects cell's copy makes (clipboard/<-system-text). file-name is the file's, for
   the errors."
  [text file-name]
  (let [clip (clipboard/<-system-text text)
        cell (some-> clip (clipboard/payload :effects-cell))]
    (cond
      (nil? clip) {:error (str file-name " isn't an effects cell.")}
      (= :cue-chain (:type clip)) {:error (str file-name " holds a cue: drop it on the cue grid.")}
      (nil? cell) {:error (str file-name " holds no effects.")}
      :else {:cell (assoc cell :active? false)
             :name (if (string? (:name clip)) (:name clip) (effects-name cell))})))

(defn- names-in [^File folder]
  (set (some->> (.list folder) seq)))

(defn- same-bytes? [^File file sha]
  (and (.isFile file)
       (<= (.length file) (long ilda-files/max-bytes))
       (= sha (ilda-store/sha-256 (Files/readAllBytes (.toPath file))))))

(defn- write-new! [^File file ^bytes data]
  (Files/write (.toPath file) data
               ^"[Ljava.nio.file.OpenOption;" (into-array OpenOption [StandardOpenOption/CREATE_NEW StandardOpenOption/WRITE])))

(defn- move-new! [^File from ^File to]
  (Files/move (.toPath from) (.toPath to) (make-array CopyOption 0)))

(defn- claim!
  [^File dir taken stem ext put!]
  (loop [taken taken]
    (let [free (unique-name taken stem ext)
          placed (try (put! (io/file dir free)) free
                      (catch FileAlreadyExistsException _ nil))]
      (if placed
        [(conj taken placed) placed]
        (recur (conj taken free))))))

(defn- place-ilda!
  [^File dir taken [sha {:keys [name]}] ^bytes data]
  (let [[stem ext] (ilda-stem name)
        wanted (io/file dir (str stem ext))]
    (if (same-bytes? wanted sha)
      [taken (.getName wanted) nil]
      (let [[taken placed] (claim! dir taken stem ext #(write-new! % data))]
        [taken placed (io/file dir placed)]))))

(defn- write-edn!
  [^File dir taken stem text]
  (let [tmp (io/file dir (str "." stem "." (random-uuid) ".tmp"))]
    (try
      (write-new! tmp (.getBytes ^String text "UTF-8"))
      (second (claim! dir taken stem extension #(move-new! tmp %)))
      (finally
        (Files/deleteIfExists (.toPath tmp))))))

(defn- write-cue!
  [folder cell]
  (let [dir (io/file folder)
        name (cue-name cell)
        files (ilda/files-in cell)
        problem (persistent/save-problem cell)
        !copied (atom [])]
    (if problem
      {:error (str "Couldn't save " name ": " problem ".")}
      (try
        (.mkdirs dir)
        (let [have (ilda-store/bytes-of (keys files))
              [taken ilda-names] (reduce (fn [[taken names] [sha :as entry]]
                                           (let [[taken file-name copied] (place-ilda! dir taken entry (get have sha))]
                                             (some->> copied (swap! !copied conj))
                                             [taken (assoc names sha file-name)]))
                                         [(names-in dir) {}]
                                         (sort-by key files))
              placed (write-edn! dir taken (file-stem name)
                                 (ser/serialize (cue-doc cell name ilda-names) :pretty? true))]
          {:path (str (io/file dir placed)) :name name})
        (catch Exception e
          (log/warn e "Couldn't save the cue" name "in" folder)
          (doseq [^File f @!copied] (Files/deleteIfExists (.toPath f)))
          {:error (str "Couldn't save " name " in " (.getName dir) ": " (files/reason :write (.getName dir) e) ".")})))))

(defn- write-effects!
  [folder cell]
  (let [dir (io/file folder)
        name (effects-name cell)]
    (try
      (.mkdirs dir)
      (let [placed (write-edn! dir (names-in dir) (file-stem name)
                               (ser/serialize (effects-doc cell name) :pretty? true))]
        {:path (str (io/file dir placed)) :name name})
      (catch Exception e
        (log/warn e "Couldn't save the effects" name "in" folder)
        {:error (str "Couldn't save " name " in " (.getName dir) ": " (files/reason :write (.getName dir) e) ".")}))))

(defn write!
  "Save cell (:kind :cue, or :effect for an effects cell) into folder as <its name>.edn, a cue's
   ILDA files beside it (the same bytes there are used). {:path :name}, or {:error text}: the
   store lacks some file's bytes (persistent/save-problem), or the folder can't be written."
  [kind folder cell]
  (case kind
    :cue (write-cue! folder cell)
    :effect (write-effects! folder cell)))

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

(defn- cell-text
  [^File file]
  (when (and (.isFile file) (<= (.length file) (long clipboard/max-system-text-length)))
    (slurp file)))

(defn- read-cue
  [^File file text]
  (let [file-name (.getName file)
        {:keys [error ilda-files] :as cue} (cue-of text file-name)]
    (or (when error cue)
        (some (fn [[sha ild]]
                (when-let [{e :error} (read-ilda (.getParentFile (.getAbsoluteFile file)) sha ild)]
                  {:error (str "Couldn't load " file-name ": " e)}))
              ilda-files)
        (select-keys cue [:cell :name]))))

(defn read-file
  "The cell in the file at path, of kind :cue or :effect: {:cell :name}, a cue's ILDA
   files read into the store, or {:error text} saying why not (cue-of or effects-of, a
   .ild missing or changed, unreadable or too long)."
  [kind path]
  (let [file (io/file path)
        file-name (.getName file)]
    (try
      (if-let [text (cell-text file)]
        (case kind
          :cue (read-cue file text)
          :effect (effects-of text file-name))
        {:error (str file-name " is too long to be a " (if (= :cue kind) "cue" "cell") ", or isn't a file.")})
      (catch Exception e
        (log/warn e "Couldn't read the file" path)
        {:error (files/failure :read file-name e)}))))

(defn- edn-kind
  [^File file]
  (try
    (when-let [text (cell-text file)]
      (cond
        (nil? (:error (cue-of text (.getName file)))) :cue
        (nil? (:error (effects-of text (.getName file)))) :effect))
    (catch Exception _ nil)))

(defn- kind-of
  [^File file]
  (let [n (str/lower-case (.getName file))]
    (cond
      (.isDirectory file) :folder
      (not (.isFile file)) nil
      (str/ends-with? n ilda-extension) :ilda
      (str/ends-with? n ".svg") :svg
      (str/ends-with? n ".zip") :show
      (str/ends-with? n extension) (edn-kind file))))

(defn list-folder
  "{:entries [{:name :kind :path :modified}]} of folder's folders, cue and effect .edns (cue-of,
   effects-of: :cue, :effect), .ilds, .svgs and show .zips, folders first, then by name,
   hidden and other files left out; {:error text} when it isn't there or can't be read."
  [folder]
  (let [dir (io/file folder)
        files (when (.isDirectory dir) (.listFiles dir))]
    (cond
      (not (.isDirectory dir)) {:error (str (.getName dir) " isn't there.")}
      (nil? files) {:error (str (.getName dir) " can't be read.")}
      :else {:entries (->> files
                           (remove #(str/starts-with? (.getName ^File %) "."))
                           (keep (fn [^File f]
                                   (when-let [kind (kind-of f)]
                                     {:name (.getName f) :kind kind :path (str f) :modified (.lastModified f)})))
                           (sort-by (juxt #(if (= :folder (:kind %)) 0 1) #(str/lower-case (:name %))))
                           vec)})))
