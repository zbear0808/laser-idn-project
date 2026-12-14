(ns laser-show.state.persistent
  "What of app state is saved, and whose (:owner): Open and New replace the
   show only; the rig has its own file (state.rig-file, rig-store) and the zip
   keeps a copy; the machine's settings are settings.edn's (state.settings-file),
   never a zip's. Each ILDA file a clip plays rides in the zip as
   ilda/<sha-256>.ild (referenced-ilda)."
  (:require [clojure.java.io :as io]
            [clojure.string :as str]
            [clojure.tools.logging :as log]
            [clojure.walk :as cwalk]
            [laser-show.animation.cue-timing :as cue-timing]
            [laser-show.animation.ilda :as ilda]
            [laser-show.animation.ilda-store :as ilda-store]
            [laser-show.animation.keyframes :as kf]
            [laser-show.common.app-dirs :as app-dirs]
            [laser-show.state.ilda-files :as ilda-files]
            [laser-show.common.util :as u]
            [laser-show.state.domains :as domains]
            [laser-show.state.grid :as grid]
            [laser-show.state.history :as history]
            [laser-show.state.rig-file :as rig-file]
            [laser-show.state.serialization :as ser]
            [laser-show.timeline.model :as model]
            [laser-show.vibes.library :as library])
  (:import [java.nio.file CopyOption Files Path StandardCopyOption]
           [java.nio.file.attribute FileAttribute]))

(def default-projects-dir
  "The folder the Open and Save As choosers start in (app-dirs/shows-dir)."
  (app-dirs/shows-dir))

(defn default-rig-file
  "This machine's rig file: the JVM property laser-show.rig-file when set
   (the test runner points it at a temp folder), else rig.edn in the app
   folder (app-dirs/app-dir)."
  []
  (let [property (System/getProperty "laser-show.rig-file")]
    (if (str/blank? property)
      (app-dirs/app-file "rig.edn")
      property)))

(def zip-filenames
  "Filenames used inside the project zip file."
  {:project-metadata "project-metadata.edn"
   :hardware        "hardware.edn"
   :content         "content.edn"})

(def persistent-state-mapping
  "{file-key {:paths [{:path :owner :keys :merge-defaults?}]}}, from
   domains/document-paths. A load replaces each :path's value (missing: its
   default); a save writes it whole, or only :keys."
  (reduce (fn [mapping {:keys [file] :as row}]
            (update-in mapping [file :paths] (fnil conj [])
                       (select-keys row [:path :owner :keys :merge-defaults?])))
          {}
          domains/document-paths))

(def ^:private member-names
  (set (vals zip-filenames)))

(defn- format-error
  [member path problem]
  (ex-info (str member (when (seq path) (str " at " path)) " " problem)
           {:member member :path path}))

(defn- grid-cell? [k]
  (and (vector? k) (= 2 (count k)) (every? integer? k)))

(defn- check-chain!
  [member at chain]
  (when-not (map? chain)
    (throw (format-error member at "is not a map")))
  (when-not (u/maps-or-nil? (:items chain))
    (throw (format-error member (conj at :items) "is not a sequence of maps"))))

(defn- check-grid!
  [member data path]
  (let [cells (get-in data path)]
    (when-not (map? cells)
      (throw (format-error member path "is not a map")))
    (doseq [[k cell] cells
            :let [at (conj path k)]]
      (when-not (grid-cell? k)
        (throw (format-error member at "is not a [col row] cell")))
      (check-chain! member at cell))))

(defn- check-cues!
  [content-member content metadata-member metadata]
  (let [chains-path (grid/chains-path :cues)
        layout-path (grid/layout-path :cues)
        cues (get-in content chains-path)
        layout (get-in metadata layout-path)]
    (when-not (map? cues)
      (throw (format-error content-member chains-path "is not a map")))
    (doseq [[id cue] cues
            :let [at (conj chains-path id)]]
      (when-not (uuid? id)
        (throw (format-error content-member at "is not a cue id (a uuid)")))
      (check-chain! content-member at cue))
    (when-not (or (nil? layout) (map? layout))
      (throw (format-error metadata-member layout-path "is not a map")))
    (reduce-kv (fn [seen slot id]
                 (let [at (conj layout-path slot)]
                   (when-not (grid/slot? slot)
                     (throw (format-error metadata-member at "is not a [col row] slot")))
                   (when-not (contains? cues id)
                     (throw (format-error metadata-member at "names no cue")))
                   (when (contains? seen id)
                     (throw (format-error metadata-member layout-path (str "places cue " id " twice"))))
                   (conj seen id)))
               #{}
               (or layout {}))
    (let [placed (set (vals layout))]
      (doseq [[id cue] (sort-by (comp str key) cues)
              :when (and (seq (:items cue)) (not (contains? placed id)))]
        (throw (format-error content-member (conj chains-path id) "is not on the grid"))))))

(defn- check-shows!
  [member data]
  (let [path [:chains :shows]]
    (doseq [[k show] (get-in data path)
            :let [at (conj path k)]]
      (when-not (uuid? k)
        (throw (format-error member at "is not a show id (a uuid)")))
      (when-not (map? show)
        (throw (format-error member at "is not a map")))
      (when-not (= :timeline (:editor-type show))
        (throw (format-error member (conj at :editor-type) "is not :timeline")))
      (doseq [field [:items :tracks]]
        (when-not (u/maps-or-nil? (get show field))
          (throw (format-error member (conj at field) "is not a sequence of maps"))))
      (let [info (:show/info show)]
        (when-not (or (nil? info) (and (map? info) (every? string? (vals info))))
          (throw (format-error member (conj at :show/info) "is not a map of text")))))))

(defn checked-project-files
  "files ({filename data}) when they hold a show, else throws ex-info
   {:member :path}: :cue-chains {id cue}, each cue with items placed once by
   [:grid :cues] {[col row] id}, :effect-chains by slot, each path a map."
  [files]
  (let [content (:content zip-filenames)]
    (when-not (map? files)
      (throw (format-error "the project" [] "is not a map of members")))
    (when-not (contains? files content)
      (throw (format-error content [] "is missing")))
    (doseq [[file-key member] zip-filenames
            :when (contains? files member)
            :let [data (get files member)]]
      (when-not (map? data)
        (throw (format-error member [] "is not a map")))
      (doseq [{:keys [path]} (get-in persistent-state-mapping [file-key :paths])
              :let [v (get-in data path)]]
        (when-not (or (nil? v) (map? v))
          (throw (format-error member path "is not a map")))))
    (when-not (map? (get-in files [content :chains]))
      (throw (format-error content [:chains] "is not a map")))
    (check-cues! content (get files content) (:project-metadata zip-filenames)
                 (get files (:project-metadata zip-filenames)))
    (check-grid! content (get files content) [:chains :effect-chains])
    (check-shows! content (get files content))
    files))

(def ^:private all-path-specs
  (u/mapcatv :paths (vals persistent-state-mapping)))

(defn- collect-data-for-paths
  [state path-specs]
  (reduce
    (fn [acc {:keys [path keys]}]
      (if path
        (let [domain-data (get-in state path)
              data (if keys
                     (select-keys domain-data keys)
                     domain-data)]
          (assoc-in acc path data))
        acc))
    {}
    path-specs))

(defn- vibe-switches-off
  [state]
  (let [{:keys [fx-on voices]} (:vibe-runtime state)]
    (reduce (fn [s cell]
              (cond-> s
                (get-in s [:chains :effect-chains cell])
                (assoc-in [:chains :effect-chains cell :active?] false)))
            state
            (concat fx-on (get-in voices [:flash :fx-on])))))

(defn project-files
  "Build the {filename data} map written into the project zip from state.
   Effect cells vibe mode switched on are written off (vibe-switches-off);
   a cell holding nothing that nothing names isn't written (grid/prune-empty)."
  [state]
  (let [state (grid/prune-empty (vibe-switches-off state))]
    (into {}
          (keep (fn [[file-key filename]]
                  (when-let [{:keys [paths]} (get persistent-state-mapping file-key)]
                    [filename (collect-data-for-paths state paths)])))
          zip-filenames)))

(defn mark-saved
  "Record that the project was saved to zip-path at time now.
   The current document becomes the saved baseline (clean)."
  [state zip-path now]
  (-> state
      history/mark-clean
      (assoc-in [:project :current-file] zip-path)
      (assoc-in [:project :last-saved] now)))

(defn- loaded-key
  [{:keys [merge-defaults?]} default loaded]
  (cond
    (not merge-defaults?) loaded
    (not (map? default)) loaded
    (map? loaded) (merge default loaded)
    :else default))

(defn- replace-at-path
  [state initial file-data {:keys [path keys] :as row}]
  (let [loaded (get-in file-data path)
        loaded (if (and keys (not (map? loaded))) {} loaded)
        default (get-in initial path)]
    (if keys
      (reduce (fn [s k]
                (assoc-in s (conj path k)
                          (if (contains? loaded k) (loaded-key row (get default k) (get loaded k)) (get default k))))
              state
              keys)
      (assoc-in state path (domains/loaded-value row default loaded)))))

(defn- replace-document
  [state initial file-data owners]
  (reduce #(replace-at-path %1 initial file-data %2)
          state
          (filter #(contains? owners (:owner %)) all-path-specs)))

(defn- clear-input-holds
  [runtime]
  (assoc runtime :activations {} :held-inputs #{}))

(defn begin-document
  "state with a fresh [:project :document-id], so work coming back for a
   show that went (events.helpers/same-document?) can tell. Start, New and Open
   each begin one."
  [state]
  (assoc-in state [:project :document-id] (random-uuid)))

(defn- reset-session
  [state initial]
  (-> state
      (assoc :playback (:playback initial))
      (update :trigger-runtime clear-input-holds)
      (assoc :vibe-runtime (assoc (:vibe-runtime initial) :blackout? (true? (get-in state [:vibe-runtime :blackout?]))))
      (assoc :recording (assoc (:recording initial)
                               :settings (get-in state [:recording :settings] (get-in initial [:recording :settings]))
                               :next-seq (get-in state [:recording :next-seq] (get-in initial [:recording :next-seq]))))
      (assoc :list-ui (:list-ui initial))
      (assoc :history (:history initial))
      (assoc :project (:project initial))
      (begin-document)
      (assoc-in [:ui :input-learn] (get-in initial [:ui :input-learn]))
      (assoc :zone-group-ui (:zone-group-ui initial))
      (assoc-in [:ui :dialogs] (get-in initial [:ui :dialogs]))
      (assoc-in [:ui :notice] (get-in initial [:ui :notice]))
      (assoc-in [:ui :vibes] (get-in initial [:ui :vibes]))
      (assoc-in [:ui :shows] (merge (get-in initial [:ui :shows])
                                    (select-keys (get-in state [:ui :shows]) [:query :scope :sort])))
      (assoc-in [:ui :timeline-editor] (get-in initial [:ui :timeline-editor]))
      (assoc-in [:grid :selected-cell] nil)
      (assoc :pattern-pads (:pattern-pads initial))
      (update :projector-ui merge (select-keys (:projector-ui initial)
                                               [:active-projector :active-virtual-projector
                                                :calibrating-projector-id :identify]))
      (cond-> (contains? state :effects) (assoc-in [:effects :selected-cell] nil))))

(defn- zip-contents->file-data
  [zip-contents]
  (reduce (fn [acc [_file-key filename]]
            (merge-with merge acc (get zip-contents filename)))
          {}
          zip-filenames))

(defn- opened-bpm
  [bpm]
  (or (cue-timing/tempo bpm) cue-timing/default-bpm))

(defn- grown-to-layout
  [state]
  (let [size (get-in state [:grid :size])
        [cols rows] (if (grid/size? size) size [domains/default-grid-cols domains/default-grid-rows])
        [c r] (grid/extent state)]
    (assoc-in state [:grid :size] [(max (long cols) (long c)) (max (long rows) (long r))])))

(defn apply-loaded-project
  "state with the show replaced by zip-contents (read-project's; not a show
   throws), clean, with a new identity, on this machine's rig (D-30): see
   docs/CLJFX_STATE_MANAGEMENT.md § Opening a show."
  [state zip-contents zip-path]
  (let [initial (domains/build-initial-state)
        zip-contents (checked-project-files zip-contents)
        file-data (zip-contents->file-data zip-contents)
        hardware (get zip-contents (:hardware zip-filenames))
        outgoing-copy (rig-file/group-copy state)]
    (-> state
        (replace-document initial file-data #{:show})
        (reset-session initial)
        (update-in [:chains :cue-chains] model/normalize-timeline-cues)
        (update-in [:chains :shows] model/normalize-timeline-cues)
        (update-in [:timing :bpm] opened-bpm)
        (grown-to-layout)
        (u/update-same :chains kf/filled)
        (library/vibe-role-defaults)
        (rig-file/rename-pins hardware)
        (rig-file/with-group-copy outgoing-copy)
        history/mark-clean
        (assoc-in [:project :current-file] zip-path))))

(def default-show-resource
  "The classpath folder of the default show's members (zip-filenames):
   resources/default-show/ in a checkout, default-show/ in the jar."
  "default-show/")

(defn read-default-show
  "The default show as read-project gives a zip, each member found under
   default-show-resource with resource-fn (io/resource: a checkout's file or
   the jar's), read strictly and checked. nil when it doesn't read (logged)."
  ([] (read-default-show io/resource))
  ([resource-fn]
   (try
     (checked-project-files
      (into {}
            (keep (fn [member]
                    (when-let [^java.net.URL url (resource-fn (str default-show-resource member))]
                      [member (ser/read-edn-member member (with-open [in (.openStream url)]
                                                            (.readAllBytes in)))])))
            (sort member-names)))
     (catch Exception e
       (log/error "Could not read the default show from" default-show-resource "-" (ex-message e))
       nil))))

(def default-show
  "The default show's contents (read-default-show), read once: app start
   forces it, so File > New reads no file. nil when unreadable."
  (delay (read-default-show)))

(def default-show-unreadable-text
  "The notice when the default show couldn't be read (a broken install)."
  "The default show couldn't be read: starting with an empty show.")

(defn default-show-state
  "state with the show replaced by contents (default-show's), as Open
   opens one, with no file and the rig's groups brought in, clean and with a
   new identity; no contents, an empty show. Runtime state is kept."
  ([state] (default-show-state state @default-show))
  ([state contents]
   (let [initial (domains/build-initial-state)
         rig-groups (rig-file/group-copy state)]
     (-> (if contents
           (apply-loaded-project state contents nil)
           (-> state
               (replace-document initial {} #{:show})
               (reset-session initial)))
         (update :zone-groups merge rig-groups)
         history/mark-clean))))

(def ^:private smallest-window
  {:width 400.0 :height 300.0})

(defn- with-saved-window-size
  [state saved]
  (let [size (when (map? saved)
               (into {} (keep (fn [k] (when-let [v (cue-timing/finite (get saved k))]
                                        (when (pos? v) [k (max v (get smallest-window k))]))))
                     [:width :height]))]
    (update-in state [:config :window] merge size)))

(defn default-show-files
  "What default-show/export! writes: state's project files on an empty rig."
  [state]
  (project-files (replace-document state (domains/build-initial-state) {} #{:rig})))

(def ^:private machine-path-specs
  (filter #(= :machine (:owner %)) all-path-specs))

(defn machine-settings
  "This machine's settings in state, as they are: [:config]'s machine keys
   (domains/machine-config-keys)."
  [state]
  (:config (collect-data-for-paths state machine-path-specs)))

(defn settings-document
  "What settings.edn holds for state: machine-settings, :window with the
   window's size now ([:ui :window-size])."
  [state]
  (update (machine-settings state) :window merge (get-in state [:ui :window-size])))

(defn- saved-split
  [window]
  (when-let [split (cue-timing/finite (:grid-split window))]
    (when (<= 0.0 split 1.0)
      {:grid-split split})))

(defn apply-settings
  "state with this machine's settings from doc (settings-file/read-file's): each
   machine key doc holds merged over its default, the others their defaults,
   the window's size and divider only when each is one."
  [state doc]
  (let [window (:window doc)
        window (when (map? window) window)]
    (-> state
        (replace-document (domains/build-initial-state)
                          {:config (assoc doc :window (saved-split window))}
                          #{:machine})
        (with-saved-window-size window))))

(defn referenced-ilda
  "{sha name} of every ILDA file data names (ilda/files-in)."
  [data]
  (update-vals (ilda/files-in data) #(str (:name %))))

(defn- read-reason
  [^Exception e]
  (if (instance? java.util.zip.ZipException (ex-cause e))
    "it isn't a show file (not a zip)"
    (u/error-text e)))

(defn- read-project-and-ilda
  [zip-path]
  (try
    (if-not (.exists (java.io.File. ^String zip-path))
      (do (log/warn "Project file does not exist:" zip-path)
          {:reason "it isn't there"})
      (let [files (checked-project-files (ser/load-from-zip zip-path :filenames member-names))
            refs (referenced-ilda files)]
        {:files files
         :ilda (merge-with (fn [file-name data] {:name file-name :bytes data})
                           refs (ilda-files/read-members zip-path refs))}))
    (catch Exception e
      (log/error "Could not read project" zip-path "-" (ex-message e))
      {:reason (read-reason e)})))

(defn read-project
  "A project zip's {filename data}, each member read strictly and checked,
   with every ILDA file its clips name whole and with its hash. nil when it
   can't (logged once). Changes nothing: opening is open-project."
  [zip-path]
  (:files (read-project-and-ilda zip-path)))

(defn open-project
  "read-project, then each ILDA file the clips name put in the ILDA store:
   {:files {filename data}}, else {:reason} (logged) in the notice's words: \"it
   isn't there\", \"it isn't a show file (not a zip)\", or what was refused."
  [zip-path]
  (let [{:keys [files ilda reason]} (read-project-and-ilda zip-path)]
    (if reason
      {:reason reason}
      (try
        (doseq [[_ {file-name :name data :bytes}] ilda]
          (ilda-files/admit! file-name data))
        {:files files}
        (catch Exception e
          (log/error "Could not open project" zip-path "-" (ex-message e))
          {:reason (u/error-text e)})))))

(defn save-problem
  "Why files can't be saved, as the notice says it, or nil: an ILDA file
   its clips name that this session hasn't read, whose bytes the zip can't
   carry."
  [files]
  (let [refs (when (map? files) (referenced-ilda files))
        have (ilda-store/bytes-of (keys refs))
        missing (sort (keep (fn [[sha file-name]] (when-not (contains? have sha) file-name)) refs))]
    (when (seq missing)
      (str "its clips play " (str/join ", " missing)
           ", not read in this session; import " (if (next missing) "them" "it") " again, or delete those clips"))))

(defn- staging-file
  ^Path [^Path target]
  (Files/createFile (.resolveSibling target (str (.getFileName target) "." (random-uuid) ".tmp"))
                    (make-array FileAttribute 0)))

(defn- publish-project!
  [^Path staged ^Path target]
  (Files/move staged target (into-array CopyOption [StandardCopyOption/ATOMIC_MOVE])))

(defn- nan?
  [x]
  (and (double? x) (Double/isNaN x)))

(defn- comparable
  [data]
  (cwalk/postwalk #(if (nan? %) ::nan %) data))

(defn write-project!
  "Write files (project-files) to zip-path, never half: staged beside it, read
   back equal (a NaN equal to a NaN), then moved on in one step. {:saved? true}, else {:saved? false
   :reason} (logged once, in the notice's words) with zip-path as it was."
  [zip-path files]
  (let [staged (volatile! nil)
        show-name (.getName (io/file zip-path))
        refuse (fn [why]
                 (log/error "Not saving" zip-path "-" why)
                 {:saved? false :reason why})]
    (try
      (cond
        (not (and (map? files) (every? #(contains? files %) member-names)))
        (refuse (str "a save needs all of " (str/join ", " (sort member-names))))

        (some? (save-problem files))
        (refuse (save-problem files))

        :else
        (let [target (.toAbsolutePath (.toPath (io/file zip-path)))
              binaries (ilda-store/bytes-of (keys (referenced-ilda files)))]
          (Files/createDirectories (.getParent target) (make-array FileAttribute 0))
          (vreset! staged (staging-file target))
          (ser/save-to-zip! (str @staged) files (update-keys binaries ilda-files/zip-member))
          (if (not= (comparable files) (comparable (read-project (str @staged))))
            (refuse "what was written didn't read back the same, so the old file was kept")
            (do (publish-project! @staged target)
                {:saved? true}))))
      (catch Exception e
        (log/error e "Could not save project" zip-path)
        {:saved? false :reason (u/file-error-text e show-name)})
      (finally
        (when-let [^Path p @staged]
          (try
            (Files/deleteIfExists p)
            (catch Exception e
              (log/error "Could not remove the temporary file" (str p) "-" (ex-message e)))))))))

(defn get-default-project-filename
  "A default project file name, with no folder: project-yyyy-MM-dd-HHmmss.zip."
  []
  (let [timestamp (.format (java.text.SimpleDateFormat. "yyyy-MM-dd-HHmmss")
                           (java.util.Date.))]
    (str "project-" timestamp ".zip")))
