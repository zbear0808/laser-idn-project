(ns laser-show.state.persistent
  "What of app state is saved, and whose (:owner): Open and New replace the
   show only; the rig has its own file (state.rig-file, rig-store) and the zip
   keeps a copy; the machine's settings are settings.edn's (state.settings-file),
   never a zip's. Each ILDA file a clip plays rides in the zip as
   ilda/<sha-256>.ild (referenced-ilda)."
  (:require [clojure.java.io :as io]
            [clojure.set :as set]
            [clojure.string :as str]
            [clojure.tools.logging :as log]
            [clojure.walk :as cwalk]
            [laser-show.animation.cue-chains :as cue-chains]
            [laser-show.animation.cue-timing :as cue-timing]
            [laser-show.animation.ilda :as ilda]
            [laser-show.animation.ilda-store :as ilda-store]
            [laser-show.animation.keyframes :as kf]
            [laser-show.common.app-dirs :as app-dirs]
            [laser-show.state.ilda-files :as ilda-files]
            [laser-show.common.util :as u]
            [laser-show.input.status :as input-status]
            [laser-show.state.domains :as domains]
            [laser-show.state.grid :as grid]
            [laser-show.state.history :as history]
            [laser-show.state.panels :as panels]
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

(defn- check-chain!
  [member at chain]
  (when-not (map? chain)
    (throw (format-error member at "is not a map")))
  (when-not (u/maps-or-nil? (:items chain))
    (throw (format-error member (conj at :items) "is not a sequence of maps"))))

(def ^:private cell-nouns
  {:cues "cue" :effects "effect cell"})

(defn- check-cells!
  [grid content-member content metadata-member metadata]
  (let [noun (cell-nouns grid)
        chains-path (grid/chains-path grid)
        layout-path (grid/layout-path grid)
        cells (get-in content chains-path)
        layout (get-in metadata layout-path)]
    (when-not (map? cells)
      (throw (format-error content-member chains-path "is not a map")))
    (doseq [[id cell] cells
            :let [at (conj chains-path id)]]
      (when-not (uuid? id)
        (throw (format-error content-member at (str "is not " (if (= :cues grid) "a" "an") " " noun " id (a uuid)"))))
      (check-chain! content-member at cell))
    (when-not (or (nil? layout) (map? layout))
      (throw (format-error metadata-member layout-path "is not a map")))
    (reduce-kv (fn [seen slot id]
                 (let [at (conj layout-path slot)]
                   (when-not (grid/slot? slot)
                     (throw (format-error metadata-member at "is not a [col row] slot")))
                   (when-not (contains? cells id)
                     (throw (format-error metadata-member at (str "names no " noun))))
                   (when (contains? seen id)
                     (throw (format-error metadata-member layout-path (str "places " noun " " id " twice"))))
                   (conj seen id)))
               #{}
               layout)
    (when (= :cues grid)
      (let [slots (set/map-invert layout)]
        (doseq [[id cell] (sort-by (comp str key) cells)
                :when (cue-chains/timeline-cue? cell)
                :let [[col row] (get slots id)]]
          (throw (format-error content-member (conj chains-path id)
                               (str "is a timeline" (when col (str ", in cell " (u/cell-label col row)))
                                    ": timeline shows live in the Shows tab"))))))
    (let [placed (set (vals layout))]
      (doseq [[id cell] (sort-by (comp str key) cells)
              :when (and (seq (:items cell)) (not (contains? placed id)))]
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
  "files ({filename data}) when they hold a show, else throws ex-info {:member
   :path}: :cue-chains (no timeline) and :effect-chains {id chain}, each with
   items placed once by [:grid :cues] or [:grid :effects] {[col row] id}."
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
    (doseq [grid [:cues :effects]]
      (check-cells! grid content (get files content) (:project-metadata zip-filenames)
                    (get files (:project-metadata zip-filenames))))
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

(defn- held-switches-off
  [state]
  (let [{:keys [fx-on voices]} (:vibe-runtime state)
        by-key (keep (fn [{:keys [switched? target]}] (when switched? target))
                     (vals (get-in state [:trigger-runtime :activations])))]
    (reduce (fn [s k]
              (cond-> s
                (grid/chain s k)
                (assoc-in (grid/path k :active?) false)))
            state
            (concat fx-on (get-in voices [:flash :fx-on]) by-key))))

(defn project-files
  "Build the {filename data} map written into the project zip from state.
   Effect cells vibe mode or a held key switched on are written off (held-switches-off);
   a cell holding nothing that nothing names isn't written (grid/prune-empty)."
  [state]
  (let [state (grid/prune-empty (held-switches-off state))]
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
      (assoc :vibe-runtime (merge (:vibe-runtime initial) (select-keys (:vibe-runtime state) [:estop? :blackout? :latch-gen])))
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
      (assoc-in [:ui :projector-effect-ui-state] (get-in initial [:ui :projector-effect-ui-state]))
      (assoc-in [:ui :notice] (get-in initial [:ui :notice]))
      (update-in [:ui :browser] assoc :playing nil :live nil)
      (assoc-in [:ui :vibes] (get-in initial [:ui :vibes]))
      (assoc-in [:ui :shows] (merge (get-in initial [:ui :shows])
                                    (select-keys (get-in state [:ui :shows]) [:query :scope :sort])))
      (assoc-in [:ui :timeline-editor] (get-in initial [:ui :timeline-editor]))
      (assoc-in [:grid :selected-cell] nil)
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

(defn- opened-columns
  [cols]
  (if (coll? cols) (into #{} (filter nat-int?) cols) #{}))

(defn apply-loaded-project
  "state with the show replaced by zip-contents (read-project's; not a show
   throws), clean, with a new identity, on this machine's rig."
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
        (update-in [:grid :one-at-a-time] opened-columns)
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

(defn referenced-ilda
  "{sha name} of every ILDA file data names (ilda/files-in)."
  [data]
  (update-vals (ilda/files-in data) #(str (:name %))))

(defn read-show-resource
  "The show shipped under folder on the classpath, as read-project gives a zip,
   its ILDA files put in the ILDA store; resource-fn finds each member
   (io/resource). nil when it doesn't read (logged)."
  [folder resource-fn]
  (try
    (let [files (checked-project-files
                 (into {}
                       (keep (fn [member]
                               (when-let [^java.net.URL url (resource-fn (str folder member))]
                                 [member (ser/read-edn-member member (with-open [in (.openStream url)]
                                                                       (.readAllBytes in)))])))
                       (sort member-names)))
          refs (referenced-ilda files)]
      (doseq [[sha data] (ilda-files/read-resources folder resource-fn refs)]
        (ilda-files/admit! (get refs sha) data))
      files)
    (catch Exception e
      (log/error "Could not read the show in" folder "-" (ex-message e))
      nil)))

(defn read-default-show
  "The default show (read-show-resource of default-show-resource)."
  ([] (read-default-show io/resource))
  ([resource-fn] (read-show-resource default-show-resource resource-fn)))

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

(defn- saved-panels
  [window]
  (when-let [saved (not-empty (panels/from-saved (:panels window)))]
    {:panels saved}))

(def ^:private live-switches
  {[:link :auto-connect?] [:backend :link :auto-connect?]
   [:link :sync-enabled?] [:backend :link :sync-enabled?]
   [:link :beat-sync?] [:backend :link :beat-sync?]
   [:gamepad :enabled?] [:backend :input :gamepad :enabled?]
   [:keyboard :enabled?] [:backend :input :keyboard :enabled?]})

(defn- with-live-settings
  [state initial]
  (let [latency (input-status/link-latency (get-in state [:config :link :latency-ms]))]
    (reduce-kv (fn [s saved live]
                 (let [path (into [:config] saved)
                       v (get-in s path)
                       v (if (boolean? v) v (get-in initial path))]
                   (-> s (assoc-in path v) (assoc-in live v))))
               (-> state
                   (assoc-in [:config :link :latency-ms] latency)
                   (assoc-in [:backend :link :latency-ms] latency))
               live-switches)))

(defn apply-settings
  "state with this machine's settings from doc (settings-file/read-file's), each machine key merged
   over its default, the window's size and side panels only when each is one; Link's, the gamepad's and
   the keyboard's become the live ones too, a value that isn't one its default."
  [state doc]
  (let [window (:window doc)
        window (when (map? window) window)
        initial (domains/build-initial-state)]
    (-> state
        (replace-document initial
                          {:config (assoc doc :window (saved-panels window))}
                          #{:machine})
        (with-live-settings initial)
        (with-saved-window-size window))))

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
