(ns laser-show.state.persistent
  "Persistence layer for application state.
   
   This namespace is responsible for:
   - Defining WHICH state is persistent (the mapping lives here), and which
     of it is the show's and which this machine's rig's (:owner): Open and
     New replace the show only, and the rig has a file of its own
     (state.rig-file, state.rig-store), the zip keeping a copy of it
   - Loading persistent state from disk on app startup
   - Saving persistent state to disk on user request
   - The ILDA files a show's clips play: each one's bytes in the zip as
     ilda/<sha-256>.ild, beside the three EDN members (referenced-ilda)
   
   The state.core namespace is agnostic about persistence - it just holds state.
   This namespace decides what gets saved and loaded."
  (:require [clojure.java.io :as io]
            [clojure.string :as str]
            [clojure.tools.logging :as log]
            [laser-show.animation.cue-timing :as cue-timing]
            [laser-show.animation.ilda :as ilda]
            [laser-show.animation.ilda-store :as ilda-store]
            [laser-show.state.ilda-files :as ilda-files]
            [laser-show.common.util :as u]
            [laser-show.state.domains :as domains]
            [laser-show.state.history :as history]
            [laser-show.state.migration :as migration]
            [laser-show.state.rig-file :as rig-file]
            [laser-show.state.serialization :as ser]
            [laser-show.timeline.model :as model])
  (:import [java.nio.file CopyOption Files Path StandardCopyOption]
           [java.nio.file.attribute FileAttribute]))

(def default-projects-dir
  "Default directory for saving projects."
  (str (System/getProperty "user.home") "/LaserShowProjects"))

(defn default-rig-file
  "Where this machine's rig file lives (Q-ZR-1): the JVM property
   laser-show.rig-file when it is set, else rig.edn beside the shows in
   default-projects-dir. The test runner sets the property to a temp folder,
   so no test reaches the user's rig."
  []
  (let [property (System/getProperty "laser-show.rig-file")]
    (if (str/blank? property)
      (str default-projects-dir "/rig.edn")
      property)))

(def zip-filenames
  "Filenames used inside the project zip file."
  {:project-metadata "project-metadata.edn"
   :hardware        "hardware.edn"
   :content         "content.edn"})

(def persistent-state-mapping
  "Defines the mapping between file keys and state paths.
   
   Format: {:file-key {:paths [{:path [:domain :field]-or-vector}]}}
   
   - :paths - Vector of path specs to save/load for this file
   - :path - Path into the unified state map
   - :owner - :show (the show: its cues, effects, groups and settings) or
              :rig (the machine's rig: the projectors, their order and
              calibration, D-30; the same paths state.rig-file/rig-paths
              names)
   - :keys - nil means save whole domain, vector means select-keys for partial save
   - :merge-defaults? - when loading, merge the file data over the domain defaults
                        (for settings maps, so keys added after the file was saved
                        get their default value), a map in it over its default
                        map too ([:config :preview] without :grid-layout gets it)
   
   When loading: the value at each :path is REPLACED by the file data. Paths
                 missing from the file are reset to their initial value.
   When saving: if :keys is nil, save full domain; if :keys is a vector, save (select-keys)"
  {:project-metadata
   {:paths [{:path [:config] :owner :show :merge-defaults? true}
            {:path [:timing] :owner :show :keys [:bpm]}
            {:path [:grid] :owner :show :keys [:size :column-targets]}
            {:path [:zone-map] :owner :show :keys [:active]}]}
   
   :hardware
   {:paths [{:path [:projectors] :owner :rig}
            {:path [:virtual-projectors] :owner :rig}
            {:path [:zone-groups] :owner :show}
            {:path [:rig] :owner :rig :merge-defaults? true}]}
   
   :content
   {:paths [{:path [:chains :cue-chains] :owner :show}
            {:path [:chains :shows] :owner :show}
            {:path [:chains :effect-chains] :owner :show}
            {:path [:chains :projector-effects] :owner :rig}
            {:path [:zone-maps] :owner :show}
            {:path [:zones] :owner :show :merge-defaults? true}]}})

(def ^:private member-names
  (set (vals zip-filenames)))

(defn- format-error
  [member path problem]
  (ex-info (str member (when (seq path) (str " at " path)) " " problem)
           {:member member :path path}))

(defn- grid-cell? [k]
  (and (vector? k) (= 2 (count k)) (every? integer? k)))

(defn- check-grid!
  [member data path]
  (let [cells (get-in data path)]
    (when-not (map? cells)
      (throw (format-error member path "is not a map")))
    (doseq [[k cell] cells
            :let [at (conj path k)]]
      (when-not (grid-cell? k)
        (throw (format-error member at "is not a [col row] cell")))
      (when-not (map? cell)
        (throw (format-error member at "is not a map")))
      (let [items (:items cell)]
        (when-not (or (nil? items) (and (sequential? items) (every? map? items)))
          (throw (format-error member (conj at :items) "is not a sequence of maps")))))))

(defn- maps-or-nil? [v]
  (or (nil? v) (and (sequential? v) (every? map? v))))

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
        (when-not (maps-or-nil? (get show field))
          (throw (format-error member (conj at field) "is not a sequence of maps"))))
      (let [info (:show/info show)]
        (when-not (or (nil? info) (and (map? info) (every? string? (vals info))))
          (throw (format-error member (conj at :show/info) "is not a map of text")))))))

(defn checked-project-files
  "files ({filename data}, as a project zip is read) when a show is in it,
   else throws ex-info naming the member and the path in it (:member :path):
   - content.edn must be there: a map whose :chains holds :cue-chains and
     :effect-chains, each a map ({} for an empty grid) of [col row] integer
     cells, each a map whose :items, when there are any, are a sequence of
     maps. Its later paths ([:chains :shows], [:chains :projector-effects],
     :zone-maps, :zones) may be missing. Shows, when there are any, are
     {uuid show} (check-shows!).
   - project-metadata.edn and hardware.edn may be missing (their paths then
     take their defaults, as an old show's do), but one that is there is a
     map. A damaged one isn't a missing one: it fails.
   - Every path persistent-state-mapping reads from a member is a map, or
     isn't there.
   Other members are not looked at. Nothing about the content beyond that
   (how many cues, which ids, what effects) is checked here."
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
    (check-grid! content (get files content) [:chains :cue-chains])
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
   Effect cells vibe mode switched on are written off (vibe-switches-off),
   and [:config :window] has the window's size now ([:ui :window-size])."
  [state]
  (let [state (-> state
                  vibe-switches-off
                  (update-in [:config :window] merge (get-in state [:ui :window-size])))]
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

(defn- replace-at-path
  [state initial file-data {:keys [path keys merge-defaults?]}]
  (let [loaded (get-in file-data path)
        default (get-in initial path)]
    (if keys
      (reduce (fn [s k]
                (assoc-in s (conj path k)
                          (if (contains? loaded k) (get loaded k) (get default k))))
              state
              keys)
      (assoc-in state path
                (cond
                  (nil? loaded) default
                  merge-defaults? (merge-with #(if (and (map? %1) (map? %2)) (merge %1 %2) %2) default loaded)
                  :else loaded)))))

(defn- replace-document
  [state initial file-data owners]
  (reduce #(replace-at-path %1 initial file-data %2)
          state
          (filter #(contains? owners (:owner %)) all-path-specs)))

(def ^:private setup-markers
  {:midi :devices
   :osc :address-mappings})

(defn- with-setup-in-use
  [state outgoing file-data]
  (-> (reduce-kv (fn [s k marker]
                   (let [saved (get-in file-data [:config k])]
                     (if (and (map? saved) (contains? saved marker))
                       s
                       (assoc-in s [:config k] (get-in outgoing [:config k])))))
                 state
                 setup-markers)
      (update-in [:config :window] #(merge (when (map? %) %) (select-keys (get-in outgoing [:config :window]) [:width :height])))))

(defn- clear-input-holds
  [runtime]
  (assoc runtime :activations {} :held-inputs #{} :active-triggers {}))

(defn begin-document
  "state with a new document identity: a fresh random UUID at
   [:project :document-id] (see state.domains). The show start opens gets
   one, and every New and Open (reset-session), so work that comes back
   for the show that went (events.helpers/same-document?) can tell."
  [state]
  (assoc-in state [:project :document-id] (random-uuid)))

(defn- reset-session
  [state initial]
  (-> state
      (assoc :playback (:playback initial))
      (update :trigger-runtime clear-input-holds)
      (assoc :vibe-runtime (:vibe-runtime initial))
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
      (assoc-in [:zone-map :pending] nil)
      (assoc-in [:zone-map :cycle-paused?] false)
      (assoc :pattern-pads (:pattern-pads initial))
      (update :projector-ui merge (select-keys (:projector-ui initial)
                                               [:active-projector :active-virtual-projector
                                                :calibrating-projector-id :identify]))
      (cond-> (contains? state :effects) (assoc-in [:effects :selected-cell] nil))))

(defn zip-contents->file-data
  "Merge the per-file maps of a loaded zip into one state-shaped map."
  [zip-contents]
  (reduce (fn [acc [_file-key filename]]
            (merge-with merge acc (get zip-contents filename)))
          {}
          zip-filenames))

(defn- opened-bpm
  [bpm]
  (or (cue-timing/tempo bpm) cue-timing/default-bpm))

(defn apply-loaded-project
  "Return state with the show replaced by the loaded zip contents. This
   machine's rig (projectors, virtual projectors, [:rig], calibration) stays
   as it is (D-30): the zip's copy of it is only read, to match the show onto
   this rig. The show's pins follow their units to this rig's ids
   (rig-file/rename-pins). The rig's group copy keeps the definitions of the
   groups its lasers are in that the incoming show doesn't define, as the
   outgoing show and copy had them (rig-file/with-group-copy); the incoming
   show's own win, and none goes into the incoming show.
   
   zip-contents is the {filename data} map from read-project. It is checked
   first (checked-project-files): contents that aren't a show throw, and
   replace nothing.
   An old show is converted (state.migration: Z2's rows, its groups judged by
   its own hardware, then Z4's, its routing as :target, then
   keyframe-defaults and vibe-role-defaults, then retired-keys, which
   drops what nothing reads) before the saved baseline is taken, so it
   isn't \"unsaved\" right after loading. A tempo that isn't a finite
   positive number opens as the default (opened-bpm). The show opened has a
   new identity (reset-session).
   The window keeps the size in use, and a show with no MIDI or OSC setup
   of its own ([:config :midi] without :devices, [:config :osc] without
   :address-mappings: every show saved before F-2, and the default show)
   takes the outgoing show's, so opening it changes nothing in the setup
   in use (with-setup-in-use)."
  [state zip-contents zip-path]
  (let [initial (domains/build-initial-state)
        zip-contents (checked-project-files zip-contents)
        file-data (zip-contents->file-data zip-contents)
        hardware (get zip-contents (:hardware zip-filenames))
        outgoing-copy (rig-file/group-copy state)]
    (-> state
        (replace-document initial file-data #{:show})
        (with-setup-in-use state file-data)
        (reset-session initial)
        (update-in [:chains :cue-chains] model/normalize-timeline-cues)
        (update-in [:chains :shows] model/normalize-timeline-cues)
        (update-in [:timing :bpm] opened-bpm)
        (migration/zones-z2-show hardware)
        (migration/zones-z4)
        (migration/keyframe-defaults)
        (migration/vibe-role-defaults)
        (migration/retired-keys)
        (rig-file/rename-pins hardware)
        (rig-file/with-group-copy outgoing-copy)
        history/mark-clean
        (assoc-in [:project :current-file] zip-path))))

(def default-show-resource
  "The classpath folder of the default show's members (zip-filenames):
   resources/default-show/ in a checkout, default-show/ in the jar."
  "default-show/")

(defn read-default-show
  "The default show as read-project gives a zip: {filename data}, each
   member looked up by its name under default-show-resource with
   resource-fn (default io/resource, which finds a checkout's file: URL and
   the jar's jar: one alike; a jar's folder can't be listed, so the names
   are zip-filenames'), read strictly (ser/read-edn-member) and
   then checked (checked-project-files). A member that isn't there is left
   out, as a zip's would be. nil when the show isn't there or doesn't read;
   the reason is logged."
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
  "The default show's contents (read-default-show), read once: the jar
   doesn't change while the app runs. app/starter-state forces it at start,
   before any handler reads it, so File > New reads no file. nil when it
   couldn't be read."
  (delay (read-default-show)))

(def default-show-unreadable-text
  "The notice when the default show couldn't be read (a broken install)."
  "The default show couldn't be read: starting with an empty show.")

(defn default-show-state
  "state with the show replaced by contents (default-show's by default), on
   the same rig: as Open opens a show (apply-loaded-project), with no file,
   so Save asks where, and the groups the rig's lasers are in brought into
   the show (rig-file/group-copy), clean. With no contents, an empty show
   (every show path at its default but the setup in use, as Open keeps
   it). The new show has a new identity
   (reset-session). Runtime/backend state is kept."
  ([state] (default-show-state state @default-show))
  ([state contents]
   (let [initial (domains/build-initial-state)
         rig-groups (rig-file/group-copy state)]
     (-> (if contents
           (apply-loaded-project state contents nil)
           (-> state
               (replace-document initial {} #{:show})
               (with-setup-in-use state {})
               (reset-session initial)))
         (update :zone-groups merge rig-groups)
         history/mark-clean))))

(def ^:private smallest-window
  {:width 400.0 :height 300.0})

(defn with-saved-window-size
  "state with [:config :window]'s :width and :height as contents (a project
   zip's {filename data}) saved them, each one that is a finite positive
   number, and at least smallest-window's: the start opens the window at
   the reopened show's size, which apply-loaded-project then keeps
   (app/startup-show)."
  [state contents]
  (let [saved (get-in contents [(:project-metadata zip-filenames) :config :window])
        size (when (map? saved)
               (into {} (keep (fn [k] (when-let [v (cue-timing/finite (get saved k))]
                                        (when (pos? v) [k (max v (get smallest-window k))]))))
                     [:width :height]))]
    (update-in state [:config :window] merge size)))

(defn new-project-state
  "File > New: state with the default show on the same rig
   (default-show-state)."
  [state]
  (default-show-state state))

(def ^:private machine-config-keys
  [:window :idn :djlink :input])

(defn default-show-files
  "What laser-show.default-show/export! writes as the default show: the
   project files of state (project-files) on an empty rig, so the show
   carries no laser (no set-up question, no pin to rename), and its
   hardware.edn still has a :rig, so it is never read as a show from before
   zones Z2 (migration/old-hardware?). machine-config-keys are at their
   defaults, the window's too, so the exporting machine's devices, controls
   and window size don't ship,
   and it has no MIDI or OSC setup, so New keeps the one in use
   (with-setup-in-use)."
  [state]
  (let [initial (domains/build-initial-state)]
    (project-files (-> (reduce #(assoc-in %1 [:config %2] (get-in initial [:config %2]))
                               (replace-document state initial {} #{:rig})
                               machine-config-keys)
                       (update :config #(apply dissoc % (keys setup-markers)))
                       (assoc-in [:ui :window-size] nil)))))

(defn referenced-ilda
  "{sha name} of every ILDA file data names (ilda/files-in)."
  [data]
  (update-vals (ilda/files-in data) #(str (:name %))))

(defn- read-project-and-ilda
  [zip-path]
  (try
    (if-not (.exists (java.io.File. ^String zip-path))
      (do (log/warn "Project file does not exist:" zip-path)
          nil)
      (let [files (checked-project-files (ser/load-from-zip zip-path :filenames member-names))
            refs (referenced-ilda files)]
        {:files files
         :ilda (merge-with (fn [file-name data] {:name file-name :bytes data})
                           refs (ilda-files/read-members zip-path refs))}))
    (catch Exception e
      (log/error "Could not read project" zip-path "-" (ex-message e))
      nil)))

(defn read-project
  "Read a project zip: the {filename data} of its members (zip-filenames),
   each read strictly (ser/load-from-zip) and then
   checked (checked-project-files). Every ILDA file its clips name
   (referenced-ilda) must be in it, whole and with the hash it is named by
   (ilda-files/read-members). nil when the file is missing, can't be read,
   or holds no show this build can open; the reason is logged, once. It
   changes nothing: opening the show is open-project."
  [zip-path]
  (:files (read-project-and-ilda zip-path)))

(defn open-project
  "read-project, and each ILDA file the show's clips name put in the ILDA
   store (ilda-files/admit!), so they play once it's open. nil, with the
   reason logged, as read-project, or when one of those files isn't a whole
   ILDA file."
  [zip-path]
  (when-let [{:keys [files ilda]} (read-project-and-ilda zip-path)]
    (try
      (doseq [[_ {file-name :name data :bytes}] ilda]
        (ilda-files/admit! file-name data))
      files
      (catch Exception e
        (log/error "Could not open project" zip-path "-" (ex-message e))
        nil))))

(defn save-problem
  "Why files (a project-files map) can't be saved, as the notice says it,
   or nil: an ILDA file its clips name that this session hasn't read (a
   clip pasted from a show opened in another run), whose bytes the zip
   couldn't carry."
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

(defn write-project!
  "Write a project-files map (see project-files) to zip-path, without ever
   leaving zip-path half written or unreadable:
   1. its folder is made when it isn't there, and the zip is written to a
      new file beside it (staging-file), every value printed in full, with
      the bytes of each ILDA file files names (referenced-ilda, from the
      ILDA store: a file the store doesn't have refuses the save,
      save-problem);
   2. that file must read back (read-project, as Open reads it) as files,
      each of the three members equal to its value here and each ILDA file
      with the hash it is named by: a value that doesn't print as EDN, a
      member left out or a writer that wrote something else fails here;
   3. it is moved onto zip-path in one step (publish-project!).
   Returns true when zip-path holds the new show. false when any step
   failed (logged), with zip-path as it was, or still absent. The staged
   file is removed either way."
  [zip-path files]
  (let [staged (volatile! nil)
        refuse (fn [why]
                 (log/error "Not saving" zip-path "-" why)
                 false)]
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
            (cond
              (not (binding [*print-length* nil *print-level* nil *print-meta* false]
                     (ser/save-to-zip! (str @staged) files (update-keys binaries ilda-files/zip-member))))
              (refuse "the zip couldn't be written")

              (not= files (read-project (str @staged)))
              (refuse "what was written doesn't read back as the show")

              :else
              (do (publish-project! @staged target)
                  true))))
      (catch Exception e
        (log/error "Could not save project" zip-path "-" (ex-message e))
        false)
      (finally
        (when-let [^Path p @staged]
          (try
            (Files/deleteIfExists p)
            (catch Exception e
              (log/error "Could not remove the temporary file" (str p) "-" (ex-message e)))))))))

(defn get-default-project-filename
  "Generate a default project filename with timestamp.
   
   Returns: Just the filename (not full path)
   
   Example:
   (get-default-project-filename)
   => \"project-2026-01-28-014509.zip\""
  []
  (let [timestamp (.format (java.text.SimpleDateFormat. "yyyy-MM-dd-HHmmss")
                           (java.util.Date.))]
    (str "project-" timestamp ".zip")))
