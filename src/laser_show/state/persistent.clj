(ns laser-show.state.persistent
  "Persistence layer for application state.
   
   This namespace is responsible for:
   - Defining WHICH state is persistent (the mapping lives here), and which
     of it is the show's and which this machine's rig's (:owner): Open and
     New replace the show only, and the rig has a file of its own
     (state.rig-file, state.rig-store), the zip keeping a copy of it
   - Loading persistent state from disk on app startup
   - Saving persistent state to disk on user request
   
   The state.core namespace is agnostic about persistence - it just holds state.
   This namespace decides what gets saved and loaded."
  (:require [clojure.java.io :as io]
            [clojure.string :as str]
            [clojure.tools.logging :as log]
            [laser-show.animation.cue-timing :as cue-timing]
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
                        get their default value)
   
   When loading: the value at each :path is REPLACED by the file data. Paths
                 missing from the file are reset to their initial value.
   When saving: if :keys is nil, save full domain; if :keys is a vector, save (select-keys)"
  {:project-metadata
   {:paths [{:path [:config] :owner :show :merge-defaults? true}
            {:path [:timing] :owner :show :keys [:bpm]}
            {:path [:grid] :owner :show :keys [:size :column-targets]}
            ;; The map in use: live, but the show reopens on it (zones plan Z4 §5, D-14)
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
  "The names of a project zip's members (zip-filenames)."
  (set (vals zip-filenames)))

(defn- format-error
  "The error for a member that isn't what a show's is: problem at path in it."
  [member path problem]
  (ex-info (str member (when (seq path) (str " at " path)) " " problem)
           {:member member :path path}))

(defn- grid-cell? [k]
  (and (vector? k) (= 2 (count k)) (every? integer? k)))

(defn- check-grid!
  "Throw unless the cells at path in content.edn's data are {[col row] cell}
   with map cells, whose :items, when there are any, are a sequence of maps."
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
  "Throw unless the shows in content.edn's data, when there are any, are
   {uuid show} with map shows whose :editor-type is :timeline, whose :items
   and :tracks, when there are any, are sequences of maps, and whose
   :show/info, when there is one, is a map of strings. The generic loop of
   checked-project-files has already refused a [:chains :shows] that isn't
   a map. Clip timing, tempo and timecode are normalize-timeline-cue's."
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


;; Pure Document Functions
;;
;; These work on a state map passed in, so event handlers can stay pure and
;; return the new state from their :state effect.


(def ^:private all-path-specs
  (u/mapcatv :paths (vals persistent-state-mapping)))

(defn owned-paths
  "The saved paths owner (:show or :rig) owns."
  [owner]
  (into [] (comp (filter #(= owner (:owner %))) (map :path)) all-path-specs))

(defn- collect-data-for-paths
  "Collect data from state for multiple paths into a single map.
   
   Parameters:
   - state: Application state map
   - path-specs: Vector of {:path [:domain :field] :keys nil-or-vector}
   
   Returns: Map with data organized by top-level domain keys"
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
  "state with the effect cells vibe mode switched on ([:vibe-runtime :fx-on],
   and the held flash's) as off. Those switches are the session's: after a
   load or New the vibe runtime starts empty, and nothing would switch them
   off again."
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
   Effect cells vibe mode switched on are written off (vibe-switches-off)."
  [state]
  (let [state (vibe-switches-off state)]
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
  "Replace the value at one path spec with file data, falling back to defaults."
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
                  merge-defaults? (merge default loaded)
                  :else loaded)))))

(defn- replace-document
  "Replace every persisted path of owners (a set of :show and :rig) in state
   with file-data (a map shaped like state). Paths missing from file-data
   are reset to their initial value."
  [state initial file-data owners]
  (reduce #(replace-at-path %1 initial file-data %2)
          state
          (filter #(contains? owners (:owner %)) all-path-specs)))

(defn- clear-input-holds
  "trigger-runtime without what any key holds: the old show's actions must
   not get a key's release in the new show, whatever its source
   (handlers/triggers.clj: a release with no activation ends nothing), and
   the new show starts with nothing held."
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
  "Reset state that refers to the previous document (playback, what vibe
   mode is doing, recording's arm, session and logs (its options and
   its next seq are kept),
   what the keys hold, selection, list UI, dialogs, the
   status bar's notice, the Vibes tab's selection, the Shows tab's
   selection, edit and banner (its search and sort are kept), the timeline
   editor's views, a pending zone map
   switch and the Map cycle's pause, the pattern pads' style, learning an
   input, undo history, project metadata), and give the new document its
   own identity (begin-document). Learning starts afresh ([:ui
   :input-learn]): what a learn binds goes into the show, so its capture,
   should one still come, finds no attempt and binds nothing into the next
   show, and the pipeline retires its listener in the same turn
   (handlers.input/wrap-learn-lifetime). Backend/runtime state (streaming,
   Link, MIDI/OSC, discovered devices) is kept."
  [state initial]
  (-> state
      (assoc :playback (:playback initial))
      (update :trigger-runtime clear-input-holds)
      (assoc :vibe-runtime (:vibe-runtime initial))
      ;; Recording's arm, session and logs belong to the show that went;
      ;; its options are the performer's, as the timeline prefs are, and
      ;; its seqs keep counting, so the show clock's stamps (keyed by seq)
      ;; never meet a seq twice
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
      ;; The Shows tab's search and sort are how the user browses, so they
      ;; survive; its selection, edit, manual show and migration banner
      ;; belong to the show that was open, as do the editor's views
      (assoc-in [:ui :shows] (merge (get-in initial [:ui :shows])
                                    (select-keys (get-in state [:ui :shows]) [:query :scope :sort])))
      (assoc-in [:ui :timeline-editor] (get-in initial [:ui :timeline-editor]))
      (assoc-in [:grid :selected-cell] nil)
      ;; A switch waiting for a beat of the show that was open, the Map
      ;; cycle's pause and the pattern pads' style (zones plan Z5): a show
      ;; opens As set
      (assoc-in [:zone-map :pending] nil)
      (assoc-in [:zone-map :cycle-paused?] false)
      (assoc :pattern-pads (:pattern-pads initial))
      ;; The test pattern and Identify belong to the show that was open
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
  "A saved tempo as the show opens with it: cue-timing/default-bpm unless it
   is a usable one (cue-timing/tempo). The show clock reads it as a double every
   tick: text there would throw in show time's step and stop every laser,
   and ##NaN or ##Inf in its status step (laser-show.services.open-sweep-test)."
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
   its own hardware, then Z4's, its routing as :target, then retired-keys,
   which drops what nothing reads) before the saved baseline is taken, so it
   isn't \"unsaved\" right after loading. A tempo that isn't a finite
   positive number opens as the default (opened-bpm). The show opened has a
   new identity (reset-session)."
  [state zip-contents zip-path]
  (let [initial (domains/build-initial-state)
        zip-contents (checked-project-files zip-contents)
        hardware (get zip-contents (:hardware zip-filenames))
        outgoing-copy (rig-file/group-copy state)]
    (-> state
        (replace-document initial (zip-contents->file-data zip-contents) #{:show})
        (reset-session initial)
        ;; Before mark-clean, so an old project isn't "unsaved" right after loading
        (update-in [:chains :cue-chains] model/normalize-timeline-cues)
        (update-in [:chains :shows] model/normalize-timeline-cues)
        (update-in [:timing :bpm] opened-bpm)
        (migration/zones-z2-show hardware)
        (migration/zones-z4)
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
   are zip-filenames'), read strictly (serialization/read-edn-member) and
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
   (every show path at its default). The new show has a new identity
   (reset-session). Runtime/backend state is kept."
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

(defn new-project-state
  "File > New: state with the default show on the same rig
   (default-show-state)."
  [state]
  (default-show-state state))

(def ^:private machine-config-keys
  "[:config] entries that are the machine's or the performer's, not a show
   anyone else should start with: the window, the devices (IDN host, OSC,
   MIDI, CDJs) and the controls learned (:input)."
  [:window :idn :osc :midi :djlink :input])

(defn default-show-files
  "What laser-show.default-show/export! writes as the default show: the
   project files of state (project-files) on an empty rig, so the show
   carries no laser (no set-up question, no pin to rename), and its
   hardware.edn still has a :rig, so it is never read as a show from before
   zones Z2 (migration/old-hardware?). machine-config-keys are at their
   defaults, so the exporting machine's devices and controls don't ship."
  [state]
  (let [initial (domains/build-initial-state)]
    (project-files (reduce #(assoc-in %1 [:config %2] (get-in initial [:config %2]))
                           (replace-document state initial {} #{:rig})
                           machine-config-keys))))


;; I/O Functions


(defn read-project
  "Read a project zip: the {filename data} of its members (zip-filenames),
   each read strictly (serialization/load-from-zip :strict?) and then
   checked (checked-project-files). nil when the file is missing, can't be
   read, or holds no show this build can open; the reason is logged, once."
  [zip-path]
  (try
    (if-not (.exists (java.io.File. ^String zip-path))
      (do (log/warn "Project file does not exist:" zip-path)
          nil)
      (checked-project-files (ser/load-from-zip zip-path :strict? true :filenames member-names)))
    (catch Exception e
      (log/error "Could not read project" zip-path "-" (ex-message e))
      nil)))

(defn- staging-file
  "A new, empty file beside target, named after it (<name>.<uuid>.tmp):
   in the same folder, so on the same file system."
  ^Path [^Path target]
  (Files/createFile (.resolveSibling target (str (.getFileName target) "." (random-uuid) ".tmp"))
                    (make-array FileAttribute 0)))

(defn- publish-project!
  "Move the checked staged file onto target, replacing the file there, in
   one step: the one moment a save changes what target holds. Where the file
   system can't replace a file in one step this throws
   (AtomicMoveNotSupportedException), and target is left as it was: the
   last good show is never deleted or cut short to make room."
  [^Path staged ^Path target]
  (Files/move staged target (into-array CopyOption [StandardCopyOption/ATOMIC_MOVE])))

(defn write-project!
  "Write a project-files map (see project-files) to zip-path, without ever
   leaving zip-path half written or unreadable:
   1. its folder is made when it isn't there, and the zip is written to a
      new file beside it (staging-file), every value printed in full;
   2. that file must read back (read-project, as Open reads it) as files,
      each of the three members equal to its value here: a value that
      doesn't print as EDN, a member left out or a writer that wrote
      something else fails here;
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
      (if-not (and (map? files) (every? #(contains? files %) member-names))
        (refuse (str "a save needs all of " (str/join ", " (sort member-names))))
        (let [target (.toAbsolutePath (.toPath (io/file zip-path)))]
          (Files/createDirectories (.getParent target) (make-array FileAttribute 0))
          (vreset! staged (staging-file target))
          (cond
            (not (binding [*print-length* nil *print-level* nil *print-meta* false]
                   (ser/save-to-zip! (str @staged) files)))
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
