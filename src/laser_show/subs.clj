(ns laser-show.subs
  "Subscription functions for cljfx components.
   
   ALL subscriptions use fx/sub-val or fx/sub-ctx to integrate with cljfx's
   memoization system. This is the single source of derived state for the UI.
   
   Subscription Levels:
   
   Level 1 (fx/sub-val): Direct domain access
           Fast, always recalculated, use for simple domain lookups
           Example: (fx/sub-val context :timing)
   
   Level 2 (fx/sub-ctx): Composed subscriptions (memoized, dependency-tracked)
           Use for derived values, computations, and data transformations
           These compose from Level 1 or other Level 2 subscriptions
           Example: (fx/sub-ctx context cell-display-data 0 0)
   
   For shared extraction logic, we use laser-show.state.extractors which provides
   pure functions that work on raw state data
   
   Usage in components:
   
   (defn my-component [{:keys [fx/context]}]
     (let [timing (fx/sub-val context :timing)   ; Direct domain access
           cell (fx/sub-ctx context cell-display-data 0 0)]  ; Computed
       ...))"
  (:require [cljfx.api :as fx]
            [clojure.string :as str]
            [laser-show.state.clipboard :as clipboard-rules]
            [laser-show.state.extractors :as ex]
            [laser-show.vibes.faders :as faders]
            [laser-show.vibes.library :as library]
            [laser-show.vibes.reactions :as reactions]
            [laser-show.vibes.rotation :as rotation]
            [laser-show.css.core :as css]
            [laser-show.animation.chain-paths :as chain-paths]
            [laser-show.animation.cue-chains :as cue-chains]
            [laser-show.animation.chains :as chains]
            [laser-show.animation.presets :as presets]
            [laser-show.animation.safety :as safety]
            [laser-show.djlink.decks :as decks]
            [laser-show.input.learn-attempt :as learn-attempt]
            [laser-show.output.driver :as driver]
            [laser-show.rekordbox.apply :as rk-apply]
            [laser-show.routing.refs :as refs]
            [laser-show.routing.rig :as rig]
            [laser-show.routing.step-grid :as step-grid]
            [laser-show.routing.targets :as targets]
            [laser-show.routing.zone-maps :as zone-maps]
            [laser-show.routing.zone-patterns :as zone-patterns]
            [laser-show.timeline.shows :as shows]
            [laser-show.timeline.model :as model]
            [laser-show.timeline.timecode :as tc]
            [laser-show.dev-config :as dev-config]))


;; Level 1: Domain Accessors (fx/sub-val wrappers)
;; These use fx/sub-val for direct domain access.
;; Fast but always recalculated on context change.


;; --- Timing ---

(defn bpm [context]
  (fx/sub-val context ex/bpm))


;; --- Playback ---


(defn playing? [context]
  (fx/sub-val context ex/playing?))

(defn beat-index
  "The beat in the bar, 0-3 (0 is the downbeat), from the show clock's
   global clock, which runs whether or not cues play. It changes on each
   beat only (:show-clock/status)."
  [context]
  (fx/sub-val context ex/beat-index))

;; --- Grid ---


(defn grid-size [context]
  (fx/sub-val context ex/grid-size))

(defn selected-grid-cell
  "Get the currently selected grid cell coordinates [col row] or nil."
  [context]
  (fx/sub-val context get-in [:grid :selected-cell]))

(defn selected-effects-cell
  "Get the currently selected effects cell coordinates [col row] or nil."
  [context]
  (fx/sub-val context get-in [:effects :selected-cell]))


;; --- UI ---


(defn active-tab [context]
  (fx/sub-val context ex/active-tab))

(defn clipboard [context]
  (fx/sub-val context ex/clipboard))

(defn can-paste?
  "Is a Paste into target (a clipboard target: :cue-chain-items,
   :item-effects, :cue-chain, :effects-cell, :step-grid) on? When the
   clipboard holds a clip target takes (state.clipboard/accepts?), and while
   nothing is copied in this app yet: a paste then reads the OS clipboard,
   and says when it finds nothing (keyboard plan D13 B)."
  [context target]
  (let [clip (fx/sub-ctx context clipboard)]
    (or (nil? clip) (clipboard-rules/accepts? clip target))))

(defn notice
  "The status bar's notice, {:id :text :level}, or nil."
  [context]
  (fx/sub-val context get-in [:ui :notice]))



;; --- Project ---

(defn project-file [context]
  (fx/sub-val context ex/project-file))

(defn project-dirty? [context]
  (fx/sub-val context ex/project-dirty?))


;; --- History ---

(defn can-undo?
  "Check if undo is available."
  [context]
  (boolean (seq (fx/sub-val context get-in [:history :undo-stack]))))

(defn can-redo?
  "Check if redo is available."
  [context]
  (boolean (seq (fx/sub-val context get-in [:history :redo-stack]))))

(defn undo-label
  "Get the description of the action that will be undone, or nil."
  [context]
  (:description (peek (fx/sub-val context get-in [:history :undo-stack]))))

(defn redo-label
  "Get the description of the action that will be redone, or nil."
  [context]
  (:description (peek (fx/sub-val context get-in [:history :redo-stack]))))


;; --- Config ---


(defn window-config [context]
  (fx/sub-val context ex/window-config))

(defn grid-split
  "Where the divider between a tab and the preview sits, 0-1: where the
   user left it ([:config :window :grid-split]), or 0.65."
  [context]
  (fx/sub-val context get-in [:config :window :grid-split] 0.65))

(defn preview-visible?
  "Is the preview panel on (View > Show Preview, [:ui :preview-visible?];
   unset means on)? The tabs that never show it still don't (root)."
  [context]
  (not (false? (fx/sub-val context get-in [:ui :preview-visible?]))))

(defn preview-config [context]
  (fx/sub-val context ex/preview-config))

(defn global-trigger-mode
  "Get the global trigger mode setting.
   Returns:
   - :default - Use per-cue trigger mode settings
   - :toggle - Override all cues to toggle mode
   - :retrigger - Override all cues to retrigger mode"
  [context]
  (fx/sub-val context get-in [:config :cue :trigger-mode] :default))


;; Learning an input (reactivity plan 24): every control that can be
;; learned reads the one attempt waiting to bind a control through
;; binding-learn, so only its own result changes when another one's learn
;; starts or ends. Its Start sends the show it is in (document-id); its
;; Cancel the attempt it shows (learn-for-target).

(defn document-id
  "The open show's identity ([:project :document-id]), which a control that
   starts work for the show (a learn) sends with its event."
  [context]
  (fx/sub-val context get-in [:project :document-id]))

(defn- binding-learn
  "The learn waiting to bind a control (learn-attempt/binding-attempt):
   {:target :learn-id :document-id}, or nil."
  [context]
  (fx/sub-val context learn-attempt/binding-attempt))

(defn input-learning-target
  "The target of the learn waiting to bind a control (learn-attempt/
   learn-target: {:type :target}, {:type :role}, {:type :slot}), or nil."
  [context]
  (:target (fx/sub-ctx context binding-learn)))

(defn learn-for-target
  "The learn waiting for target ({:type :trigger-cue :target [0 0]},
   {:type :vibe :role :hit}, ...) as its Cancel names it: {:learn-id
   :document-id}, or nil."
  [context target]
  (let [attempt (fx/sub-ctx context binding-learn)]
    (when (and attempt (= target (:target attempt)))
      (dissoc attempt :target))))

(defn- learning?
  "Is a learn waiting for target?"
  [context target]
  (some? (fx/sub-ctx context learn-for-target target)))


;; Level 2: Computed Subscriptions
;; These compose multiple Level 1 subscriptions or perform computations.
;; Memoized via fx/sub-ctx, only recalculated when dependencies change.

;; Level 2: Computed Grid Cell Subscriptions
;; These compose from simpler subscriptions for better cache reuse.


(defn cell-selected?
  "Is [col row] its grid's selected cell: the cue grid's
   (selected-grid-cell) for action-type :trigger-cue, the effects grid's
   (selected-effects-cell) for :trigger-effect? true or false, false while
   none is. The cells' display data read this, not the selection, so a
   move rebuilds only the old cell's and the new one's."
  [context action-type col row]
  (= [col row] (case action-type
                 :trigger-cue (fx/sub-ctx context selected-grid-cell)
                 :trigger-effect (fx/sub-ctx context selected-effects-cell))))

(defn cue-cell-chain
  "Cue chain stored at [col row], or {:items []} when the cell is empty.
   Only depends on this cell's entry, not the whole :chains domain."
  [context col row]
  (fx/sub-val context get-in [:chains :cue-chains [col row]] {:items []}))

(defn- cue-cells
  "The cue cells there are, as a set of [col row]: only a cue added or taken
   away changes it."
  [context]
  (set (keys (fx/sub-val context get-in [:chains :cue-chains]))))

(defn- show-ids
  "The ids of the shows in the library ([:chains :shows]), as a set: only a
   show added or taken away changes it."
  [context]
  (set (keys (fx/sub-val context get-in [:chains :shows]))))

(defn show-cue
  "The show id (a timeline cue map), or nil when the library has no such
   show: the timeline editor's, which tells a show that went from an empty
   one by it."
  [context id]
  (fx/sub-val context get-in (shows/show-path id)))

(def ^:private timeline-view-defaults
  {:selection #{} :cursor-beat 0.0})

(defn timeline-ui
  "Timeline editor view state for show show-id ({:selection :cursor-beat}),
   with defaults."
  [context show-id]
  (merge timeline-view-defaults
         (fx/sub-val context get-in [:ui :timeline-editor show-id])))

(defn timeline-prefs
  "Timeline editor preferences: {:snap {:enabled? :value} :add-panel {...} :inspector-open?
   :ruler-mode :detail-height :quantize {:grid :amount :starts? :ends? :record}}."
  [context]
  (fx/sub-val context get-in [:ui :timeline-prefs]))

(defn timeline-transport
  "Transport status of show show-id, playing under (shows/play-key
   show-id): :stopped, :playing or :paused. Changes only when that does,
   not on every timing tick."
  [context show-id]
  (let [t (get (fx/sub-val context ex/active-cues) (shows/play-key show-id))]
    (cond
      (nil? t) :stopped
      (:paused? t) :paused
      :else :playing)))

(defn automation-overridden?
  "Has an operator's input handed a playing show's recorded look and bed
   back to the live vibe, or a fader move its curve back to the live fader
   ([:playback :automation], the show clock's copy): Back to show is lit."
  [context]
  (boolean (some seq (vals (fx/sub-val context get-in [:playback :automation])))))

(defn recording-status
  "The recording session for the Record button, ● REC, the readout and
   the track headers: {:state :recording|:stopping :session-id :show-id :name
   :count-in-at}, or nil. :count-in-at is G, the global beat a session
   Record started from a stop starts its show on (nil without one), which
   it keeps after its count-in: whether it counts in now only the show
   clock's tick can say (show-time's snapshot :recording :state;
   recording/counting-in? reads it), as it does the session's :waiting."
  [context]
  (when-let [{:keys [id show-id stop start]} (fx/sub-val context get-in [:recording :session])]
    {:state (if stop :stopping :recording)
     :session-id id
     :show-id show-id
     :count-in-at (:at-global-beat start)
     :name (shows/title (fx/sub-val context get-in [:chains :shows show-id]))}))

(defn armed-tracks
  "The armed track ids of show show-id (session state, [:recording :armed])."
  [context show-id]
  (fx/sub-val context get-in [:recording :armed show-id] #{}))

(defn recording-settings
  "Record ▸'s options for the session."
  [context]
  (merge {:count-in 1 :overdub? false :punch? false} (fx/sub-val context get-in [:recording :settings])))

(defn record-bound?
  "Has Record a learned control ({:type :record} in the trigger map)?"
  [context]
  (boolean (some #(= :record (:type %)) (vals (fx/sub-val context get-in [:config :input :trigger-map])))))

(defn capture-bound?
  "Has Capture a learned control ({:type :capture} in the trigger map)?"
  [context]
  (boolean (some #(= :capture (:type %)) (vals (fx/sub-val context get-in [:config :input :trigger-map])))))

(defn- unguarded-recorded-clips
  "The recorded voice clips among items whose vibe didn't allow the
   audience: the clips Q-R9 may mark."
  [items]
  (filterv #(and (= :group (:type %)) (false? (get-in % [:recorded :allow-audience?]))) items))

(def ^:private audience-keys
  "The parts of app state that say what reaches the audience (vibes.library
   audience-groups, audience-cue?): the rig, its lasers and groups, the
   zones and maps, a column's and the show's default target."
  [:projectors :virtual-projectors :zone-groups :rig :zones :zone-maps :zone-map :grid :config])

(defn- audience-slice [context]
  (into {} (map (fn [k] [k (fx/sub-val context k)])) audience-keys))

(defn audience-clip-ids
  "The ids of the recorded clips of items that reach the audience in
   state, a slice of app state with audience-keys (#{} at once without
   such a clip)."
  [state items]
  (let [clips (unguarded-recorded-clips items)]
    (if (empty? clips)
      #{}
      (let [groups (library/audience-groups state)]
        (into #{}
              (keep #(when (library/audience-cue? state (or (get-in % [:recorded :cell]) [0 0]) {:items [%]} groups) (:id %)))
              clips)))))

(defn recorded-audience-clips
  "The ids of show show-id's recorded voice clips whose vibe didn't allow
   the audience but which now reach it (the rig or a map changed since the
   take, Q-R9): the editor marks them, and they play as any clip does.
   Worked out again only when the show's items or what says who reaches
   the audience change, and at once #{} without such a clip."
  [context show-id]
  (let [items (fx/sub-val context get-in [:chains :shows show-id :items])]
    (if (empty? (unguarded-recorded-clips items))
      #{}
      (audience-clip-ids (audience-slice context) items))))

(defn mtc-status
  "Incoming MIDI timecode for the UI: {:state (:running | :freewheel | :stopped)
   :fps :text}. From the show clock's status, at most 10 times a second."
  [context]
  (select-keys (fx/sub-val context get-in [:backend :input :mtc]) [:state :fps :text]))

(defn zone-groups-by-id
  "Zone groups as {id -> group (with :id)}."
  [context]
  (into {} (map (fn [[id config]] [id (assoc config :id id)])) (fx/sub-val context :zone-groups)))

(defn- active-cue? [state cell]
  (contains? (ex/active-cues state) cell))

(defn cue-cell-active?
  "True if the cue at [col row] is playing.
   Returns a boolean, so changes inside the cues' intents in active-cues (a
   pause, a seek) don't invalidate subscribers."
  [context col row]
  (fx/sub-val context active-cue? [col row]))

(defn cell-display-data
  "Computed display data for a grid cell.
   
   Depends on:
   - cue-cell-chain (this cell's cue chain)
   - cue-cell-active? (whether this cell is playing)
   - cell-selected? (whether this cell is the selected one)
   
   Returns map with:
   - :col, :row - position
   - :name - custom name for the cue chain (nil if not set)
   - :cue-chain - the full cue chain data
   - :preset-count - number of presets in the cue chain
   - :first-preset-id - id of first preset (for display)
   - :active? - is this cell playing?
   - :selected? - is this cell currently selected?
   - :timeline? - is this a timeline cue?
   - :has-content? - does cell have any presets or timeline configuration?
   The presets, :timeline? and :has-content? are cue-chains/grid-content's,
   the rule a press of the cell follows too."
  [context col row]
  (let [cue-chain-data (fx/sub-ctx context cue-cell-chain col row)]
    (merge {:col col
            :row row
            :name (:name cue-chain-data)
            :cue-chain cue-chain-data
            :active? (fx/sub-ctx context cue-cell-active? col row)
            :selected? (fx/sub-ctx context cell-selected? :trigger-cue col row)}
           (cue-chains/grid-content cue-chain-data))))

(defn- held-count [state]
  (if (ex/playing? state) 0 (count (ex/active-cues state))))

(defn held-cue-count
  "How many cues Stop holds. Stop is the blackout (handlers/timing.clj): it
   sets :playing? false and leaves the cues' intents, so they stay in play
   with nothing drawing them, and Play resumes them. 0 while playing, or with
   no cue in play."
  [context]
  (fx/sub-val context held-count))

(defn output-held?
  "True while Stop holds cues (held-cue-count above 0): the output is blacked
   out, and the held cues' cells and the toolbar say so."
  [context]
  (pos? (fx/sub-ctx context held-cue-count)))

(defn cue-label-data
  "What the cue at [col row] shows as its label (views/components/
   grid_cell.clj cell-label's keys, and :has-content?): {:name
   :first-preset-id :preset-count :timeline? :has-content?}, all but :name
   cue-chains/grid-content's. Only that cell's chain: not whether it plays,
   nor the grid's selection."
  [context col row]
  (let [cue (fx/sub-ctx context cue-cell-chain col row)]
    (assoc (cue-chains/grid-content cue) :name (:name cue))))

(defn active-cue-cells
  "The playback keys with an intent ([:playback :active-cues]): grid cells
   and shows' keys (timeline.shows), as a set. A pause,
   a seek or a new run inside an intent leaves it equal."
  [context]
  (set (keys (fx/sub-val context ex/active-cues))))

(defn- cue-cells-in-grid-order
  "The grid cells with an intent (active-cue-cells, without shows' keys),
   row by row as the grid reads: A1, A2 … B1 … Sorted again only when that
   set changes."
  [context]
  (->> (fx/sub-ctx context active-cue-cells)
       (filter shows/grid-cell?)
       (sort-by (fn [[col row]] [row col]))
       vec))

(defn playing-cues
  "The grid cues that play (not shows), in grid order, each as what its cell's label is made
   from (cue-label-data): {:col :row :name :first-preset-id :preset-count
   :timeline?}. None while Stop holds them (output-held?): nothing is drawn
   then."
  [context]
  (if (fx/sub-ctx context playing?)
    (mapv (fn [[col row]]
            (-> (fx/sub-ctx context cue-label-data col row)
                (select-keys [:name :first-preset-id :preset-count :timeline?])
                (assoc :col col :row row)))
          (fx/sub-ctx context cue-cells-in-grid-order))
    []))

;; Level 2: Computed Effect Cell Subscriptions


(defn effect-cell-chain
  "Effect chain stored at [col row], or nil when the cell is empty.
   Only depends on this cell's entry, not the whole :chains domain."
  [context col row]
  (fx/sub-val context get-in [:chains :effect-chains [col row]]))

(defn stored-effect-cell
  "What the effects cell at [col row] stores, on or off
   (chains/stored-effect-content of its saved :items): {:has-content?
   :leaves}. Only depends on that cell's items."
  [context col row]
  (chains/stored-effect-content (fx/sub-val context get-in [:chains :effect-chains [col row] :items])))

;; What the selectors about the whole effects grid read of it (follow-up
;; R3): which cells there are, and each cell's own part, so a cell switched
;; on or off, or an effect's parameter, runs none of them again

(defn- effect-cells
  "The effects cells there are, as a set of [col row]: only a cell added or
   taken away changes it, not what one holds or its switch."
  [context]
  (set (keys (fx/sub-val context get-in [:chains :effect-chains]))))

(defn- effect-cell-stores
  "What the effects cell at [col row] stores, on or off, in disabled groups
   too (stored-effect-cell): {:effect? (an effect, but for a cell whose one
   effect is a Master: effects-grid-empty?) :zone-pattern? :map-cycle?}.
   Only that cell's items."
  [context col row]
  (let [leaves (:leaves (fx/sub-ctx context stored-effect-cell col row))
        ids (into #{} (map :effect-id) leaves)]
    {:effect? (boolean (and (seq leaves)
                            (not (and (= 1 (count leaves))
                                      (faders/master-only?
                                       {:items (fx/sub-val context get-in [:chains :effect-chains [col row] :items])})))))
     :zone-pattern? (contains? ids :zone-pattern)
     :map-cycle? (contains? ids :zone-map-cycle)}))

(defn- some-effect-cell?
  "Does an effects cell store k (a key of effect-cell-stores)?"
  [context k]
  (boolean (some (fn [[col row]] (k (fx/sub-ctx context effect-cell-stores col row)))
                 (fx/sub-ctx context effect-cells))))

(defn effect-cell-display-data
  "Computed display data for an effects grid cell.
   
   Depends on: effect-cell-chain (this cell's effect chain),
   stored-effect-cell (what it stores) and cell-selected? (whether it is
   the selected one)
   
   Returns map with:
   - :col, :row - position
   - :name - custom name for the effect chain (nil if not set)
   - :effect-count - number of effects it stores (in groups too, enabled or not)
   - :first-effect-id - id of first effect (not group)
   - :effect-ids - ids of the effects, in chain order
   - :active? - is effect chain active?
   - :selected? - is effect chain cell selected?
   - :has-effects? - does cell store any effects?
   - :has-content? - does cell hold anything, effects or groups? A cell
     that doesn't is empty: New offers to fill it, and it can't be dragged
   - :display-text - text to display in the cell"
  [context col row]
  (let [cell-data (fx/sub-ctx context effect-cell-chain col row)
        {:keys [has-content? leaves]} (fx/sub-ctx context stored-effect-cell col row)
        first-effect (first leaves)
        effect-count (count leaves)
        selected? (fx/sub-ctx context cell-selected? :trigger-effect col row)]
    {:col col
     :row row
     :name (:name cell-data)
     :effect-count effect-count
     :first-effect-id (:effect-id first-effect)
     :effect-ids (mapv :effect-id leaves)
     :active? (:active? cell-data false)
     :selected? selected?
     :has-effects? (pos? effect-count)
     :has-content? has-content?
     :display-text (when first-effect
                     (str (name (:effect-id first-effect))
                          (when (> effect-count 1)
                            (str " +" (dec effect-count)))))}))

(defn effects-grid-empty?
  "True while no effects cell stores an effect, on or off (groups don't
   count), but for Masters: a cell whose one stored effect is a Master
   (vibes.faders/master-only?) doesn't count, so a new project's grid, which
   has one, still says what effect cells are for. A Master with a disabled
   effect beside it, or disabled itself, counts. Only the Effects tab's
   hint follows it. Each cell's part is its own (effect-cell-stores)."
  [context]
  (not (some-effect-cell? context :effect?)))


;; Level 2: The effect and modulator registries, as data
;; (laser-show.animation.registries, plans/2026-11-23-cljfx-reactivity/17@385b6bac)


(defn effect-descriptors
  "{id descriptor} of every registered effect, its definition without its
   functions, as :registries/published last put them in [:backend
   :registries :effects]: at start and after a code reload."
  [context]
  (fx/sub-val context get-in [:backend :registries :effects] {}))

(defn modulator-descriptors
  "{type descriptor} of every registered modulator type, without its
   evaluator, as :registries/published last put them in [:backend
   :registries :modulators]."
  [context]
  (fx/sub-val context get-in [:backend :registries :modulators] {}))

(defn effect-descriptor
  "effect-id's descriptor in effect-descriptors, nil for an id no effect
   has: what a view shows of an effect's definition (its name, parameters,
   hints), so the view renders again once a re-registered effect is
   published, and not for another effect's."
  [context effect-id]
  (get (fx/sub-ctx context effect-descriptors) effect-id))

(defn calibration-effects
  "The descriptors of the calibration effects (category :calibration, alone
   or with others), in effect-descriptors' order: what a projector's chain
   offers."
  [context]
  (filterv #(let [cat (:category %)]
              (if (set? cat) (contains? cat :calibration) (= :calibration cat)))
           (vals (fx/sub-ctx context effect-descriptors))))

(defn- offered?
  "Does a bank of scope (:item or :global) offer the effect described by d:
   one without a :scope is offered in both, a zone-stage effect (:scope
   #{:global}) only on the effects grid (zones plan Z5)."
  [scope d]
  (let [s (:scope d)]
    (or (nil? s) (contains? s scope))))

(defn effect-bank-categories
  "What an effect bank of scope offers (:item, a cue's items and the
   timeline's; :global, the effects grid's), by tab: {category [descriptor
   …]} from effect-descriptors. An effect is in each of its categories but
   :calibration (projector-only); a :hidden? one (the Zone Selector, zones
   plan Z4) is in none. A re-registered effect shows as it is now once it is
   published."
  [context scope]
  (reduce (fn [acc d]
            (let [cat (:category d)]
              (reduce #(update %1 %2 (fnil conj []) d) acc (disj (if (set? cat) cat #{cat}) :calibration))))
          {}
          (filter #(offered? scope %) (remove :hidden? (vals (fx/sub-ctx context effect-descriptors))))))


;; Level 2: Computed Project Subscriptions


(defn project-status
  "Get current project status.
   
   Depends on: project domain
   
   Returns map with:
   - :has-project? - is a project file set?
   - :file - project file path or nil
   - :dirty? - has unsaved changes?
   - :last-saved - timestamp of last save or nil
   - :title - computed window title"
  [context]
  (let [p (fx/sub-val context ex/project)
        file (:current-file p)
        dirty? (:dirty? p)]
    {:has-project? (some? file)
     :file file
     :dirty? dirty?
     :last-saved (:last-saved p)
     :title (str "Laser Show"
                 (when file (str " - " file))
                 (when dirty? " *"))}))


;; Level 2: Computed Connection Subscriptions


(defn streaming-status
  "The output runtime's last published status ([:backend :streaming :status],
   nil when nothing runs), see backend/output_runtime.clj status."
  [context]
  (fx/sub-val context get-in [:backend :streaming :status]))

(defn projector-output-status
  "{:state :streaming|:starting|:error :fps :error} of one projector, or nil
   when it isn't streaming."
  [context projector-id]
  (get-in (fx/sub-ctx context streaming-status) [:projectors projector-id]))

(defn projector-load
  "What the fit guard made of projector-id's frames, as its card shows it
   (zones plan Z3): {:load {:points-in :points :budget :min-fps :scan-rate
   :est-fps :guard-fps :reduced-pct :dim-pct :regions, and :effect-points
   when its projector effects changed the count} :low? bool}, or nil
   while it isn't streaming a frame that has one (output-runtime/status)."
  [context projector-id]
  (let [{:keys [load low?]} (fx/sub-ctx context projector-output-status projector-id)]
    (when load
      {:load load :low? (boolean low?)})))

(defn low-fps-projectors
  "The lasers still below their minimum fps after the fit guard, the lowest
   first: [{:id :name :fps :min-fps :reduced-pct}], :fps what they draw after
   the guard. The toolbar's LOW FPS chip."
  [context]
  (let [projectors (fx/sub-val context :projectors)]
    (->> (:projectors (fx/sub-ctx context streaming-status))
         (keep (fn [[id {:keys [low? load]}]]
                 (when (and low? load)
                   {:id id
                    :name (rig/projector-name {:projectors projectors} id)
                    :fps (:guard-fps load)
                    :min-fps (:min-fps load)
                    :reduced-pct (:reduced-pct load)})))
         (sort-by (juxt :fps (comp str :id)))
         vec)))

(defn- item-name
  "What a cue's editor calls its top-level item id: its own name, else its
   preset's (\"Circle\"), else \"Group\" for a group; nil when it isn't there."
  [chain id]
  (when-let [item (some #(when (= id (:id %)) %) (:items chain))]
    (let [n (:name item)]
      (cond
        (and (string? n) (not (str/blank? n))) n
        (:preset-id item) (or (get-in presets/presets-by-id [(:preset-id item) :name]) (name (:preset-id item)))
        :else "Group"))))

(defn key-cue-warning
  "The warning of the cue playing under playback key k (a grid cell's [col
   row] or a show's [:show id]) while it is too heavy for a laser (the show
   clock's [:backend :streaming :cue-warnings], zones plan Z3): {:projector
   :points :fps :min-fps :scan-rate :item {:id :points} :decimate} with :laser,
   its name, and while its editor is open :item-name, the name of its item
   with the most points; nil when it has none. :decimate is there when the
   laser's Decimate keeps the cue's count (routing.compose/cue-warnings)."
  [context k]
  (when-let [w (fx/sub-val context get-in [:backend :streaming :cue-warnings k])]
    (let [chain (fx/sub-val context get-in (shows/cue-path k))
          item (when-let [id (get-in w [:item :id])] (item-name chain id))]
      (cond-> (assoc w :laser (rig/projector-name {:projectors (fx/sub-val context :projectors)} (:projector w)))
        item (assoc :item-name item)))))

(defn cue-warning
  "The warning of the grid cue at col, row (key-cue-warning)."
  [context col row]
  (fx/sub-ctx context key-cue-warning [col row]))

(defn connection-status
  "Streaming status for the toolbar, from one published status.
   
   Depends on: [:backend :streaming :running?] (the operator's intent, which
   picks the button) and the output runtime's status (what each output
   reports: :streaming, :starting or :error). Only a :streaming report
   counts: a drained command queue doesn't mean an output streams. The
   rig's names only label the errors.
   
   Returns map with:
   - :running? - streaming is on
   - :state - :stopped, :stopping, :starting, :mixed (some outputs stream,
     the others still start), :streaming (every wanted output streams),
     :error or :idle (on, with no enabled projectors)
   - :status-text - e.g. \"Streaming to 1 of 2 · 1 starting\", \"0 of 2
     streaming · 1 error\", \"Updating outputs…\" or \"No projectors
     enabled\" (:idle). It says N of M only of a settled status: nothing
     pending, and a report for each of the M wanted outputs, none for an
     engine still being retired
   - :retiring? - the status still reports an output that isn't wanted (an
     engine being retired): more reports than wanted outputs, and nothing
     says which is which, so no rate or count is read from them
   - :errors - [\"<projector name>: <error>\" …], by projector id, while
     streaming is on; none once it is off (Stopping…), whatever the last
     report says"
  [context]
  (let [running? (boolean (fx/sub-val context get-in [:backend :streaming :running?]))
        {:keys [engines wanted pending? projectors] :as status} (fx/sub-ctx context streaming-status)
        names (fx/sub-val context :projectors)
        wanted (or wanted 0)
        {streaming :streaming starting :starting :or {streaming 0 starting 0}}
        (frequencies (map :state (vals projectors)))
        errors (if running?
                 (vec (for [[id {:keys [state error]}] (sort-by key projectors)
                            :when (= :error state)]
                        (str (or (get-in names [id :name]) (name id)) ": " error)))
                 [])
        retiring? (> (count projectors) wanted)
        settled? (and (some? status) (not pending?) (= wanted (count projectors)))
        ratio (when (and settled? (pos? wanted))
                (str (if (pos? streaming)
                       (str "Streaming to " streaming " of " wanted)
                       (str "0 of " wanted " streaming"))
                     (when (pos? starting) (str " · " starting " starting"))))
        state (cond
                (not running?) (if (pos? (or engines 0)) :stopping :stopped)
                (seq errors) :error
                (not settled?) :starting
                (zero? wanted) :idle
                (= streaming wanted) :streaming
                (and (pos? streaming) (= wanted (+ streaming starting))) :mixed
                :else :starting)]
    {:running? running?
     :state state
     :errors errors
     :retiring? retiring?
     :status-text (case state
                    :stopped "Not streaming"
                    :stopping "Stopping…"
                    :idle "No projectors enabled"
                    :starting (if (or (pos? streaming) retiring?)
                                "Updating outputs…"
                                "Starting…")
                    (:mixed :streaming) ratio
                    :error (str (or ratio "Updating outputs…")
                                " · " (count errors) (if (= 1 (count errors)) " error" " errors")))}))


;; Level 2: Computed UI State Subscriptions


(defn dialog-open?
  "Check if a specific dialog is open.
   
   Depends on: dialogs from ui domain"
  [context dialog-id]
  (get-in (fx/sub-val context ex/dialogs) [dialog-id :open?] false))

(defn dialog-data
  "Get data associated with a dialog.
   
   Depends on: dialogs from ui domain
   
   Returns the dialog map without :open? - all fields are at the same level as :open?."
  [context dialog-id]
  (dissoc (get (fx/sub-val context ex/dialogs) dialog-id) :open?))



;; Level 2: The rekordbox import dialog (views/dialogs/rekordbox_import.clj;
;; its state at [:ui :dialogs :rekordbox-import], events/handlers/
;; rekordbox_import.clj; plans/2026-11-25-rekordbox-cdj-sync@639000ae 02 R2-R3)

(defn rekordbox-import
  "The import dialog's state: :source :reading? :error :library
   :playlist-id :rows :timecode."
  [context]
  (fx/sub-ctx context dialog-data :rekordbox-import))

(defn rekordbox-import-playlists
  "The library's playlist tree as the dialog lists it, flattened: folders
   and playlists in order, each {:id :name :depth :folder? :count
   :selected?}, then the histories under one \"History\" heading (Q-7), as
   {:id [:history id] …}. [] before a library is read."
  [context]
  (let [{:keys [library playlist-id]} (fx/sub-ctx context rekordbox-import)
        entry (fn [id p depth]
                {:id id :name (or (:name p) "Untitled") :depth depth :folder? (boolean (:folder? p))
                 :count (count (:tracks p)) :selected? (= id playlist-id)})
        walk (fn walk [nodes depth]
               (mapcat (fn [p] (cons (entry (:id p) p depth)
                                     (when (:folder? p) (walk (:children p) (inc depth)))))
                       nodes))
        histories (:histories library)]
    (vec (concat (walk (:playlists library) 0)
                 (when (seq histories)
                   (cons {:id ::history :name "History" :depth 0 :folder? true :heading? true}
                         (map #(entry [:history (:id %)] % 1) histories)))))))

(defn rekordbox-import-preview
  "What Apply would do now (rekordbox.apply/preview): the resolved rows,
   :counts, and :timecode {:assignments :refused :followers}."
  [context]
  (let [{:keys [rows timecode]} (fx/sub-ctx context rekordbox-import)]
    (rk-apply/preview (fx/sub-val context get-in [:chains :shows]) rows timecode)))

(def ^:private match-by-text
  {:signature "Matched by signature" :isrc "Matched by ISRC" :master-id "Matched by library ID"
   :name+duration "Matched by name"})

(defn- import-status
  "A row's status chip: {:kind :text :tip}."
  [{:keys [match duplicate-of]}]
  (let [{:keys [status by claimed-by]} match]
    (cond
      duplicate-of {:kind :duplicate :text "Duplicate" :tip (str "Track " (inc duplicate-of) " is the same track.")}
      claimed-by {:kind :used :text "Already used" :tip (str "Track " (inc claimed-by) " has its show.")}
      (= :matched status) {:kind :matched :text (get match-by-text by "Matched") :tip "This show was made for this track."}
      (= :suggested status) {:kind :suggested :text "Suggested"
                             :tip (if (= :show-name by)
                                    "The show's name is the track's title. Pick it to use it."
                                    "Same title, different length or version. Pick it to use it.")}
      (= :ambiguous status) {:kind :ambiguous :text "Ambiguous" :tip "More than one show fits. Pick one."}
      :else {:kind :new :text "New" :tip "No show has this track yet."})))

(defn- import-options
  "The Show combo's items for row: its matched or suggested show, an
   ambiguous match's candidates and its current show, none another row has;
   then New show and Skip. Each {:choice :name}."
  [row rows library]
  (let [{:keys [show-id candidates]} (:match row)
        current (get-in row [:choice :show-id])
        taken (into #{} (keep #(when (not= (:index %) (:index row)) (get-in % [:choice :show-id]))) rows)
        ks (distinct (filter #(and (some? %) (contains? library %) (not (taken %)))
                             (concat [current show-id] candidates)))]
    (conj (mapv (fn [k] {:choice {:show-id k} :name (shows/title (get library k))}) ks)
          {:choice :new :name "New show"}
          {:choice :skip :name "Skip"})))

(defn- import-bpm-text [bpm]
  (when (and (number? bpm) (pos? bpm)) (format "%.2f" (double bpm))))

(defn- import-length-text [ms]
  (when (and (number? ms) (pos? ms))
    (let [s (long (Math/round (/ (double ms) 1000.0)))]
      (format "%d:%02d" (quot s 60) (rem s 60)))))

(defn- import-sync
  "The Sync column for a resolved row: {:text :refused?}."
  [prow {:keys [scheme fps]} {:keys [assignments refused followers]}]
  (let [k (get-in prow [:choice :show-id])
        reason (some #(when (= (:index prow) (:index %)) (:reason %)) refused)]
    (cond
      reason {:text reason :refused? true}
      (nil? k) {:text "—"}
      (= :djlink scheme) {:text (if (some #{k} followers) "CDJ" "—")}
      (contains? assignments k) {:text (tc/format-tc (tc/seconds->tc (get assignments k) (or fps 30)))}
      :else {:text "—"})))

(defn rekordbox-import-rows
  "One view row per track of the picked playlist: {:index :number :title
   :artist :bpm :length :options :selected :status :tempo :sync}. :selected
   is the option of the row's choice, nil until one is picked; :tempo
   {:show-bpm :track-bpm} when its show's locked tempo isn't the track's
   (RK-6: the import keeps the show's); :sync the preview's TC start, CDJ,
   or why the row is refused."
  [context]
  (let [{:keys [rows timecode]} (fx/sub-ctx context rekordbox-import)
        library (or (fx/sub-val context get-in [:chains :shows]) {})
        preview (fx/sub-ctx context rekordbox-import-preview)
        prows (into {} (map (juxt :index identity)) (:rows preview))]
    (mapv (fn [{:keys [index track choice] :as row}]
            (let [options (import-options row rows library)
                  k (when (map? choice) (:show-id choice))]
              {:index index
               :number (inc index)
               :title (or (:title track) "Untitled")
               :artist (:artist track)
               :bpm (import-bpm-text (:bpm track))
               :length (import-length-text (:duration-ms track))
               :options options
               :selected (some #(when (= choice (:choice %)) %) options)
               :status (import-status row)
               :tempo (when-let [show (get library k)] (rk-apply/tempo-difference show track))
               :sync (import-sync (get prows index) timecode (:timecode preview))}))
          rows)))

(defn rekordbox-import-summary
  "The footer's counts, \"1 matched · 2 new · 0 skipped\", and whether
   there is anything to apply (:can-apply?) and to copy (:offsets?)."
  [context]
  (let [{:keys [rows reading?]} (fx/sub-ctx context rekordbox-import)
        {{:keys [matched created skipped]} :counts tcr :timecode} (fx/sub-ctx context rekordbox-import-preview)]
    {:text (when (seq rows) (str matched " matched · " created " new · " skipped " skipped"))
     :can-apply? (and (seq rows) (not reading?))
     :offsets? (boolean (seq (:assignments tcr)))}))

;; Frame/Preview Subscriptions
;;
;; The preview frame itself never goes through app state: the preview cells
;; draw the show clock's newest tick (views/components/clock_view.clj).


(defn frame-stats
  "Get frame rendering statistics, from the show clock's status (at most 4
   updates a second).
   
   Depends on: streaming-data from backend domain"
  [context]
  (:frame-stats (fx/sub-val context ex/streaming-data)))


;; Preview Grid Subscriptions


(defn preview-grid-layout
  "Get the current grid layout [cols rows]."
  [context]
  (get-in (fx/sub-val context :config) [:preview :grid-layout] [1 1]))

(defn preview-grid-cells
  "Get the grid cell configurations."
  [context]
  (get-in (fx/sub-val context :config) [:preview :grid-cells] []))

(defn preview-cell-config
  "A grid cell's config by index: {:target ref} (nil: the master view).
   An old cell, {:zone-group-id x}, reads as {:target x} (zones plan Z3)."
  [context cell-index]
  (let [cell (get (fx/sub-ctx context preview-grid-cells) cell-index)]
    {:target (if (contains? cell :target) (:target cell) (:zone-group-id cell))}))

(defn preview-show-labels?
  "Get whether to show zone labels on preview cells."
  [context]
  (get-in (fx/sub-val context :config) [:preview :show-labels?] true))

(defn preview-zone-selector-open
  "Get the cell index whose zone selector popup is open, or nil if none."
  [context]
  (fx/sub-val context get-in [:ui :preview-zone-selector-open]))


;; Level 2: Projector Subscriptions


(defn projectors-list
  "Get list of configured projectors as [{:id :proj-1 :name ...} ...].
   Sorted by service-id (projectors with no service-id or 0 first).
   Depends on: projectors domain (which IS the map of projector-id -> config)"
  [context]
  (let [items (fx/sub-val context :projectors)]
    (->> items
         (mapv (fn [[id config]] (assoc config :id id)))
         (sort-by (fn [proj] [(or (:service-id proj) 0)])))))

(defn active-projector-id
  "Get the ID of the currently selected projector.
   Depends on: projector-ui domain"
  [context]
  (:active-projector (fx/sub-val context :projector-ui)))

(defn active-projector
  "Get the full config of the currently selected projector, with its :id;
   nil when none is selected or the selected id has no projector (an undo
   took it away), so the inspector shows no selection.
   Depends on: projector-ui domain and projectors domain"
  [context]
  (let [active-id (:active-projector (fx/sub-val context :projector-ui))
        projector (when active-id (get (fx/sub-val context :projectors) active-id))]
    (when projector
      (assoc projector :id active-id))))

(defn discovered-devices
  "Get the devices from the last scan.
   Depends on: projector-ui domain"
  [context]
  (:discovered-devices (fx/sub-val context :projector-ui) []))

(defn projector-scanning?
  "Check if a device scan is in progress.
   Depends on: projector-ui domain"
  [context]
  (:scanning? (fx/sub-val context :projector-ui) false))


(defn enabled-projector-services
  "The found-output keys (rig/output-key: [host service-id] for IDN, [driver
   device-key output-id] for another driver's device) of the ENABLED
   projectors. No view uses it since zones Z2's rig strip.
   Depends on: projectors domain (which IS the map of projector-id -> config)"
  [context]
  (into #{} (comp (filter rig/enabled?) (keep rig/output-key)) (vals (fx/sub-val context :projectors))))

(defn expanded-discovered-devices
  "Get set of device addresses that are expanded in the discovery panel.
   Used for showing/hiding service lists on multi-output devices.
   Depends on: projector-ui domain"
  [context]
  (:expanded-devices (fx/sub-val context :projector-ui) #{}))


;; Level 2: Output drivers


(defn driver-descriptors
  "{driver-id descriptor} of every registered output driver
   (laser-show.output.driver/descriptors, written by :addons/loaded).
   Depends on: backend domain"
  [context]
  (fx/sub-val context get-in [:backend :output :drivers] {}))

(defn driver-descriptor
  "The descriptor of output driver id, or nil when it isn't installed."
  [context id]
  (get (fx/sub-ctx context driver-descriptors) id))

(defn add-manual-types
  "What the Add Projector dialog's Type offers: [{:id :name}], IDN first,
   then the other installed drivers by name."
  [context]
  (->> (vals (fx/sub-ctx context driver-descriptors))
       (map #(select-keys % [:id :name]))
       (sort-by (fn [{:keys [id name]}] [(if (= :idn id) 0 1) (str/lower-case (str name)) (str id)]))
       vec))

(defn add-manual-form
  "The Add Projector dialog's form as typed ([:ui :dialogs
   :add-projector-manual]): {:driver (:idn without one) :descriptor (nil for
   IDN's own fields, or a driver not installed) :fields :inputs {key text}
   :config :errors (driver/coerce-config of the inputs) :can-add? (IDN: a
   host; any other driver: no field error) :default-name (another driver:
   what the projector is called without a name,
   driver/default-projector-name)}."
  [context]
  (let [{:keys [driver driver-config host]} (fx/sub-ctx context dialog-data :add-projector-manual)
        id (or driver :idn)]
    (if (= :idn id)
      {:driver :idn :can-add? (not (str/blank? (str host)))}
      (let [descriptor (fx/sub-ctx context driver-descriptor id)
            fields (:fields descriptor [])
            inputs (or driver-config {})
            {:keys [config errors]} (driver/coerce-config fields inputs)]
        {:driver id
         :descriptor descriptor
         :fields fields
         :inputs inputs
         :config config
         :errors errors
         :can-add? (boolean (and descriptor (empty? errors)))
         :default-name (driver/default-projector-name (fx/sub-val context :projectors) descriptor id)}))))

(defn projector-driver
  "What the projector settings show of projector-id's output driver:
   {:driver :idn? :installed? :name (its descriptor's, or the id's text)
   :fields :config (its :driver-config, the field defaults filled in; one
   that isn't a map reads as none, driver/stored-config) :summary
   (driver/summary)}, or nil for an unknown projector."
  [context projector-id]
  (when-let [p (fx/sub-val context get-in [:projectors projector-id])]
    (let [id (driver/projector-driver-id p)
          descriptors (fx/sub-ctx context driver-descriptors)
          d (get descriptors id)]
      {:driver id
       :idn? (= :idn id)
       :installed? (or (= :idn id) (some? d))
       :name (or (:name d) (if (= :idn id) "IDN" (subs (str id) 1)))
       :fields (:fields d [])
       :config (if d (merge (driver/field-defaults (:fields d)) (driver/stored-config p)) (driver/stored-config p))
       :summary (driver/summary p descriptors)})))

(defn- info-value-text [v]
  (cond
    (keyword? v) (name v)
    (double? v) (if (== v (Math/rint v)) (str (long v)) (format "%.1f" v))
    :else (str v)))

(defn driver-info-text
  "A compact line of a driver's :driver-info (output-runtime/status, 01
   §1.5): its plain entries, a key and a value each, by key, joined by
   \" · \" (\"buffer-ms 40 · scan-rate 30303\"); nested maps and vectors,
   and nil, are left out. nil when nothing is left."
  [info]
  (when (map? info)
    (let [entries (->> info
                       (filter (fn [[_ v]] (or (string? v) (keyword? v) (number? v) (boolean? v))))
                       (sort-by (comp str key))
                       (map (fn [[k v]] (str (if (keyword? k) (name k) k) " " (info-value-text v)))))]
      (when (seq entries)
        (str/join " · " entries)))))

(defn projector-driver-info
  "driver-info-text of projector-id's :driver-info, or nil."
  [context projector-id]
  (driver-info-text (:driver-info (fx/sub-ctx context projector-output-status projector-id))))

(defn addons-dir
  "The add-ons folder's path as the OS writes it (written by :addons/loaded).
   Depends on: backend domain"
  [context]
  (fx/sub-val context get-in [:backend :output :dir]))

(defn- source-file-name
  "The file name in an add-on status's :source: a path (either separator) or
   a classpath descriptor's jar: URL."
  [source]
  (-> (str source)
      (str/replace #"!/laser-show-addon\.edn$" "")
      (str/split #"[/\\]")
      last))

(defn- addon-title
  "\"Acme Nova 0.3.0\": the name (else the id, else fallback) and the version."
  [{:keys [id name version]} fallback]
  (str/join " " (remove str/blank? [(or name (some-> id str) fallback) version])))

(defn addon-rows
  "Settings → Add-ons: a row per add-on the loader tried, in its order:
   {:title :state :state-text \"Loaded\" | \"Failed: …\" | \"Skipped: …\"
    :drivers \"Name (:id), …\" (nil when none) :file \"acme-nova.jar\"}.
   Depends on: backend domain"
  [context]
  (let [descriptors (fx/sub-ctx context driver-descriptors)]
    (mapv (fn [{:keys [state error drivers source] :as status}]
            (let [file (source-file-name source)]
              {:title (addon-title status file)
               :state state
               :state-text (case state
                             :loaded "Loaded"
                             :skipped (str "Skipped: " error)
                             (str "Failed: " error))
               :drivers (when (seq drivers)
                          (str/join ", " (for [id drivers]
                                           (if-let [n (get-in descriptors [id :name])]
                                             (str n " (" id ")")
                                             (str id)))))
               :file file}))
          (fx/sub-val context get-in [:backend :output :addons] []))))

(defn pending-install-rows
  "Settings → Add-ons: the jars Install add-on… copied in since startup,
   {:title :state-text :file}.
   Depends on: backend domain"
  [context]
  (mapv (fn [{:keys [file] :as pending}]
          (let [file-name (source-file-name file)]
            {:title (addon-title pending file-name)
             :state-text "Installed, loads at next start"
             :file file-name}))
        (fx/sub-val context get-in [:backend :output :pending-installs] [])))

(defn calibrating-projector-id
  "Get the ID of the projector currently in calibration mode.
   Returns nil if no projector is calibrating.
   Depends on: projector-ui domain"
  [context]
  (fx/sub-val context get-in [:projector-ui :calibrating-projector-id]))

(defn calibration-brightness
  "Get the current calibration test pattern brightness.
   Depends on: projector-ui domain"
  [context]
  (fx/sub-val context get-in [:projector-ui :calibration-brightness] 0.1))


(defn projector-effect-ui-state
  "Get the effect chain UI state for a specific projector.
   Used by visual editors for UI mode state (e.g., active curve channel).
   
   Depends on: ui domain
   
   NOTE: Selection state is now stored in list-ui domain at
   [:list-ui [:projector-effects projector-id]] and accessed via list-ui-state.
   
   Returns map with:
   - :ui-modes - map of each effect's UI mode settings (e.g., active curve
     channel), by its id (events.handlers.chain.params/ui-mode-key)"
  [context projector-id]
  (get-in (fx/sub-val context :ui)
          [:projector-effect-ui-state projector-id]
          {:ui-modes {}}))

(defn projector-effect-chain
  "Get the effects chain for a specific projector.
   Depends on: that projector's chain only (follow-up N9)"
  [context projector-id]
  (fx/sub-val context get-in [:chains :projector-effects projector-id :items] []))


;; Hierarchical List UI Subscriptions


(defn list-ui-state
  "Get UI state for a specific hierarchical list component.
   
   Depends on: list-ui domain
   
   Component IDs are typically:
   - [:effect-chain col row] for effect chain editor
   - [:cue-chain col row] for cue chain editor
   - [:item-effects col row item-path] for item effects
   
   Returns map with:
   - :selected-ids - Set of selected item UUIDs
   - :last-selected-id - UUID of anchor for shift+click
   - :dragging-ids - Set of UUIDs being dragged
   - :drop-target-id - UUID of current drop target
   - :drop-position - :before, :after, or :into
   - :renaming-id - UUID of item being renamed"
  [context component-id]
  (get (fx/sub-val context :list-ui)
       component-id
       {:selected-ids #{}
        :last-selected-id nil
        :dragging-ids nil
        :drop-target-id nil
        :drop-position nil
        :renaming-id nil}))


;; Level 2: Virtual Projector Subscriptions


(defn virtual-projectors-list
  "Get all virtual projectors as a flat list.
   Depends on: virtual-projectors domain (which IS the map of vp-id -> config)"
  [context]
  (let [items (fx/sub-val context :virtual-projectors)]
    (mapv (fn [[id config]] (assoc config :id id)) items)))


(defn projector-zone-groups
  "Get the zone groups a projector belongs to.
   Depends on: projectors domain (which IS the map of projector-id -> config)"
  [context projector-id]
  (get-in (fx/sub-val context :projectors)
          [projector-id :zone-groups]
          []))


;; Level 2: Zone Group Subscriptions


(defn zone-groups-list
  "All (built in, laser-show.routing.rig) first, then the stored zone groups,
   as a flat list.
   Depends on: zone-groups domain"
  [context]
  (let [items (fx/sub-val context :zone-groups)]
    (into [(assoc (rig/group-defs :all) :id :all)]
          (keep (fn [[id config]] (when-not (rig/derived-ref? id) (assoc config :id id))))
          items)))

(defn zone-group
  "Get a single zone group by ID: a stored one, or All or an automatic
   group (routing.rig/group-defs), which are built in.
   Depends on: zone-groups domain"
  [context group-id]
  (when group-id
    (if-let [g (get (fx/sub-val context :zone-groups) group-id)]
      (assoc g :id group-id)
      (when-let [d (get rig/group-defs group-id)]
        (assoc d :id group-id)))))

(defn selected-zone-group-id
  "Get the currently selected zone group ID.
   Depends on: zone-group-ui domain"
  [context]
  (:selected-group (fx/sub-val context :zone-group-ui)))

(defn selected-zone-group
  "Get the currently selected zone group.
   Depends on: selected-zone-group-id, zone-group"
  [context]
  (when-let [id (fx/sub-ctx context selected-zone-group-id)]
    (fx/sub-ctx context zone-group id)))

(defn projectors-in-zone-group
  "Get all projectors that belong to a specific zone group.
   Depends on: projectors-list"
  [context group-id]
  (filterv #(some #{group-id} (:zone-groups %))
           (fx/sub-ctx context projectors-list)))

(defn virtual-projectors-in-zone-group
  "Get all virtual projectors that belong to a specific zone group.
   Depends on: virtual-projectors-list"
  [context group-id]
  (filterv #(some #{group-id} (:zone-groups %))
           (fx/sub-ctx context virtual-projectors-list)))

(defn ref-reach
  "{ref n}: how many lasers each ref the rig knows reaches (routing.rig/
   ref-entries: All, the automatic groups, each laser's that is on, your
   groups' members that are on)."
  [context]
  (let [entries (rig/ref-entries (rig/rig-inputs {:projectors (fx/sub-val context :projectors)
                                                  :rig (fx/sub-val context :rig)
                                                  :zone-groups (fx/sub-val context :zone-groups)}))]
    (into {} (map (fn [[ref es]] [ref (count (distinct (map first es)))])) entries)))

(defn zone-group-usage
  "Usage info for a zone group: the projectors and VPs in it, and the cues
   that name it anywhere (routing.refs/cues-using: a cue with no destination
   counts for :all; effect cells and the preview aren't cues). For All and
   the automatic groups, :projector-count is how many lasers they reach.
   Returns: {:projector-count n :vp-count n :cue-count n :cues #{cell} :projectors [...] :virtual-projectors [...]}"
  [context group-id]
  (let [projectors (fx/sub-ctx context projectors-in-zone-group group-id)
        vps (fx/sub-ctx context virtual-projectors-in-zone-group group-id)
        cues (refs/cues-using (fx/sub-val context get-in [:chains :cue-chains]) group-id)]
    {:projector-count (if (rig/derived-ref? group-id)
                        (get (fx/sub-ctx context ref-reach) group-id 0)
                        (count projectors))
     :vp-count (count vps)
     :cue-count (count cues)
     :cues cues
     :projectors projectors
     :virtual-projectors vps}))


;; Level 2: Where cues can go (routing.rig)


(defn target-groups
  "Everything a zone picker offers, in order (routing.rig/target-groups):
   All; Left, Right, Center, Odd, Even; each laser; your groups by name.
   Each {:id :name :color :description :kind}."
  [context]
  (rig/target-groups {:projectors (fx/sub-val context :projectors)
                      :rig (fx/sub-val context :rig)
                      :zone-groups (fx/sub-val context :zone-groups)}))

(defn target-groups-by-id
  "target-groups as {id group}."
  [context]
  (into {} (map (juxt :id identity)) (fx/sub-ctx context target-groups)))


;; Level 2: Zones, zone maps and targets (zones plan Z4)


(defn zone-labels
  "{zone \"text\"}: the zones' labels."
  [context]
  (fx/sub-val context get-in [:zones :labels] {}))

(defn names-ctx
  "What the Target texts read (routing.targets/names): the target groups
   and the zones' labels."
  [context]
  (targets/names (fx/sub-ctx context target-groups) (fx/sub-ctx context zone-labels)))

(defn zone-map-state
  "[:zone-map]: {:active :pending}, the map in use and a switch waiting."
  [context]
  (fx/sub-val context :zone-map))

(defn zone-maps-list
  "Every map: the built-ins, then yours by name (routing.zone-maps/all-maps)."
  [context]
  (zone-maps/all-maps {:zone-maps (fx/sub-val context :zone-maps)}))

(defn- each-laser-lanes
  "Each laser's lanes on the rig as it is (routing.rig/each-laser-lanes):
   each laser's own ref, left to right, or one laser's halves."
  [context]
  (rig/each-laser-lanes {:projectors (fx/sub-val context :projectors) :rig (fx/sub-val context :rig)}))

(defn zone-map
  "The map id names (a built-in or yours), or nil; Each laser with the
   lanes the rig gives it (each-laser-lanes), so its texts name lasers."
  [context id]
  (let [m (zone-maps/map-by-id {:zone-maps (fx/sub-val context :zone-maps)} id)]
    (if (:each-laser? m)
      (assoc m :lanes (fx/sub-ctx context each-laser-lanes))
      m)))

(defn active-zone-map
  "The manual map (06 SQ-7): [:zone-map :active] as the UI shows it, Left
   / Right for an id that is no map. A state fact, not the map a tick
   routes by: a due switch or a running Map cycle's pick comes first
   (routing.zone-maps/effective-map-id)."
  [context]
  (or (fx/sub-ctx context zone-map (fx/sub-val context get-in [:zone-map :active]))
      (fx/sub-ctx context zone-map zone-maps/default-map-id)))

(defn column-target
  "Column col's default target, or nil."
  [context col]
  (fx/sub-val context get-in [:grid :column-targets col]))

(defn default-target
  "The show's default target, or nil (All)."
  [context]
  (fx/sub-val context get-in [:config :default-target]))

(defn effect-ref-inputs
  "The effect cells' chains as their stored references read them
   (routing.refs/chain-ref-usage: the rig report; the zone catalogue reads
   them cell by cell, effect-cell-zone-refs): {cell {:items items}} for
   each cell with items, so switching a cell on or off leaves it equal."
  [context]
  (into {}
        (keep (fn [[cell chain]]
                (when (and (map? chain) (seq (:items chain)))
                  [cell {:items (:items chain)}])))
        (fx/sub-val context get-in [:chains :effect-chains])))

(defn- cue-zone-refs
  "The zones the cue at [col row] names (routing.refs/cue-refs, its zone
   patterns too), nil for no cue: that cue's part of zones-in-use. Only
   that cell's cue: a preset's parameter or its name leaves the set equal."
  [context col row]
  (let [cue (fx/sub-ctx context cue-cell-chain col row)]
    (when (map? cue)
      (into #{} (filter targets/zone-ref?) (refs/cue-refs cue)))))

(defn- show-zone-refs
  "The zones show id names (routing.refs/cue-refs), nil for none: that
   show's part of zones-in-use, as cue-zone-refs is a cue's."
  [context id]
  (let [show (fx/sub-ctx context show-cue id)]
    (when (map? show)
      (into #{} (filter targets/zone-ref?) (refs/cue-refs show)))))

(defn- effect-cell-zone-refs
  "The zones the zone patterns of the effects cell at [col row] name, on or
   off (routing.refs/chain-ref-usage of that cell alone): its part of
   zones-in-use. Only that cell's items: its switch, its name or another
   effect's parameter leave the set equal."
  [context col row]
  (let [items (fx/sub-val context get-in [:chains :effect-chains [col row] :items])]
    (when (seq items)
      (into #{} (filter targets/zone-ref?) (keys (refs/chain-ref-usage nil {[col row] {:items items}}))))))

(defn zones-in-use
  "Every zone the show names (Z4-Q1): in a cue or a library show
   (routing.refs/cue-refs, its zone patterns too), in an effect cell's zone patterns (a place, a source
   or a lit step, a keyframe's too, the pattern on or off), a column's
   default and the show's, sorted. Not a zone a label, a map's override or
   the preview alone names. Each cue's and cell's part is its own
   (cue-zone-refs, effect-cell-zone-refs: routing.refs/chain-ref-usage's
   refs, cell by cell), so an edit that names no new zone runs it not
   again (follow-up N9)."
  [context]
  (let [refs (concat (mapcat (fn [[col row]] (fx/sub-ctx context cue-zone-refs col row)) (fx/sub-ctx context cue-cells))
                     (mapcat #(fx/sub-ctx context show-zone-refs %) (fx/sub-ctx context show-ids))
                     (mapcat (fn [[col row]] (fx/sub-ctx context effect-cell-zone-refs col row)) (fx/sub-ctx context effect-cells))
                     (mapcat targets/target-refs (vals (fx/sub-val context get-in [:grid :column-targets])))
                     (targets/target-refs (fx/sub-ctx context default-target)))]
    (vec (sort-by targets/zone-index (into #{} (filter targets/zone-ref?) refs)))))

(defn zones-in-use?
  "Does the show draw into a zone anywhere (the map pads show, Z4-Q1 A)?"
  [context]
  (boolean (seq (fx/sub-ctx context zones-in-use))))

(defn cell-target-badge
  "The badge of the cue at [col row] (routing.targets/cell-badge), or nil.
   It never reads the zone map: a switch leaves it as it is (06 invariant
   14)."
  [context col row]
  (when-let [cue (fx/sub-val context get-in [:chains :cue-chains [col row]])]
    (targets/cell-badge (fx/sub-ctx context names-ctx) cue
                        (fx/sub-ctx context column-target col)
                        (fx/sub-ctx context default-target)
                        col)))

(defn cell-target-tooltip
  "The badge's line in its cell's tooltip, or nil. Only a badge with a zone
   reads the map in use: its line names their lanes."
  [context col row]
  (when-let [badge (fx/sub-ctx context cell-target-badge col row)]
    (let [zone-map (when (:zones badge) (fx/sub-ctx context active-zone-map))]
      (targets/cell-badge-tooltip (fx/sub-ctx context names-ctx) zone-map (:name zone-map) badge))))

(defn map-pad-ids
  "The maps the pads show, in order (zone-maps-list): the built-ins, then
   yours."
  [context]
  (mapv :id (fx/sub-ctx context zone-maps-list)))

(defn map-pad-bindings
  "The trigger-map keys learned for map id's pad, in a stable order."
  [context id]
  (->> (fx/sub-val context get-in [:config :input :trigger-map])
       (keep (fn [[k action]] (when (and (= :zone-map (:type action)) (= id (:target action))) k)))
       (sort-by pr-str)
       vec))

(defn- effect-cell-active-cycles
  "The Map cycles that run in the effects cell at [col row]
   (zone-patterns/active-cycles of that cell alone: enabled ones, the cell
   on): [] for most cells. Only that cell's entry."
  [context col row]
  (zone-patterns/active-cycles {:chains {:effect-chains {[col row] (fx/sub-ctx context effect-cell-chain col row)}}}))

(defn- active-map-cycles
  "Every Map cycle that runs (zone-patterns/active-cycles: in reading order,
   row, column, then chain order), each cell's part its own
   (effect-cell-active-cycles), so another cell's switch, parameter or name
   runs it not again (follow-up N9)."
  [context]
  (into []
        (mapcat (fn [[col row]] (fx/sub-ctx context effect-cell-active-cycles col row)))
        (sort-by (fn [[col row]] [row col]) (fx/sub-ctx context effect-cells))))

(defn map-cycle-running?
  "Is a Map cycle enabled and unpaused (zones plan Z5): an enabled Map
   cycle in a cell that is on (active-map-cycles), and no switch that
   landed paused it? A state fact: it says nothing of the map a tick picks,
   which can be none."
  [context]
  (and (boolean (seq (fx/sub-ctx context active-map-cycles)))
       (not (fx/sub-val context get-in [:zone-map :cycle-paused?]))))

(defn manual-map-marker-id
  "The map the Manual mark is on, the map editor's list's and the pads'
   alike: the manual map's id (active-zone-map), or nil while a Map cycle
   runs (map-cycle-running?). nil means no manual mark, not no map routed."
  [context]
  (when-not (fx/sub-ctx context map-cycle-running?)
    (:id (fx/sub-ctx context active-zone-map))))

(defn map-pad
  "One zone map pad, its booleans and keys only (06 §4.5): {:id :name
   :active? (the Manual mark is on it, manual-map-marker-id: on none while
   a Map cycle runs, zones plan Z5) :pending (nil, or :beat or :bar while
   a switch to it waits) :bar? (its Switch on the bar) :learning?
   :bindings}."
  [context id]
  (let [pending (fx/sub-val context get-in [:zone-map :pending])
        marker (fx/sub-ctx context manual-map-marker-id)]
    {:id id
     :name (:name (fx/sub-ctx context zone-map id))
     :active? (and (some? marker) (= id marker))
     :pending (when (= id (:map pending)) (if (:bar? pending) :bar :beat))
     :bar? (true? (fx/sub-val context get-in [:config :zone-map-pads id :bar?]))
     :learning? (learning? context {:type :zone-map :target id})
     :bindings (fx/sub-ctx context map-pad-bindings id)}))

(defn- cue-draw-refs
  "Every ref the cue at [col row] can draw to (routing.targets/cue-refs,
   its column's default and the show's included), nil for no cue: that
   cue's part of cue-ref-sets."
  [context col row]
  (when-let [cue (fx/sub-ctx context cue-cell-chain col row)]
    (targets/cue-refs cue (fx/sub-ctx context column-target col) (fx/sub-ctx context default-target))))

(defn- show-draw-refs
  "Every ref show id can draw to (routing.targets/cue-refs, the show's
   default included; a show has no column), nil for none: its part of
   cue-ref-sets."
  [context id]
  (let [show (fx/sub-ctx context show-cue id)]
    (when (map? show)
      (targets/cue-refs show nil (fx/sub-ctx context default-target)))))

(defn- cue-ref-sets
  "Each grid cue's refs (routing.targets/cue-refs), its column's default and
   the show's included: each one's part its own (cue-draw-refs), so an edit
   that changes none of them runs it not again (follow-up N9)."
  [context]
  (into [] (keep (fn [[col row]] (fx/sub-ctx context cue-draw-refs col row))) (fx/sub-ctx context cue-cells)))

(defn- show-ref-sets
  "Each library show's refs (show-draw-refs; a show has no column)."
  [context]
  (into [] (keep #(fx/sub-ctx context show-draw-refs %)) (fx/sub-ctx context show-ids)))

(defn ref-usage
  "Who uses ref, through the map in use (06 §8.7): {:direct :through
   :zones}, cues and shows, and :shows {:direct :through} when any of them
   is a show (routing.zone-maps/usage)."
  [context ref]
  (zone-maps/usage (fx/sub-ctx context active-zone-map) (fx/sub-ctx context cue-ref-sets)
                   (fx/sub-ctx context show-ref-sets) ref))

(defn map-zones
  "The zones the Zone Groups tab lists, for their labels and in the map
   editor: A and B, and every zone the show uses, in order."
  [context]
  (vec (sort-by targets/zone-index (into #{:zone/a :zone/b} (fx/sub-ctx context zones-in-use)))))

(defn selected-zone-map-id
  "The map the map editor shows, and its Use now chooses: the one selected
   while it is there, else the manual map (active-zone-map). Selecting one
   switches nothing."
  [context]
  (let [id (fx/sub-val context get-in [:ui :zone-maps :selected])]
    (if (and id (fx/sub-ctx context zone-map id))
      id
      (:id (fx/sub-ctx context active-zone-map)))))

(defn editor-map-switch
  "What the map editor says of how the map is chosen, editing map id
   (plans/2026-11-23-cljfx-reactivity/29@385b6bac): {:mode (:manual while the
   Manual mark shows, manual-map-marker-id; :cycle while a Map cycle runs)
   :manual-name (the manual map's, active-zone-map) :queued? (a switch
   waits: [:zone-map :pending], CYCLE's too) :can-use-now? (would Use now
   change anything: id is a map, and a Map cycle runs, a switch waits, or
   the stored manual id isn't id, a dangling one too)}. State facts only:
   never the map a tick routed by, which it can't know."
  [context id]
  (let [cycle? (nil? (fx/sub-ctx context manual-map-marker-id))
        queued? (some? (fx/sub-val context get-in [:zone-map :pending]))]
    {:mode (if cycle? :cycle :manual)
     :manual-name (:name (fx/sub-ctx context active-zone-map))
     :queued? queued?
     :can-use-now? (boolean (and (fx/sub-ctx context zone-map id)
                                 (or cycle? queued? (not= id (fx/sub-val context get-in [:zone-map :active])))))}))

(defn cue-target-explain
  "How each level of the cue at [col row] resolves, its column's and the
   show's defaults included (routing.targets/explain-cue)."
  [context col row]
  (targets/explain-cue (fx/sub-ctx context cue-cell-chain col row)
                       (fx/sub-ctx context column-target col)
                       (fx/sub-ctx context default-target)
                       col))

(defn show-target-explain
  "How each level of show show-id resolves (routing.targets/explain-cue),
   the show default included. A show has no grid column, so no column
   level."
  [context show-id]
  (targets/explain-cue (fx/sub-ctx context show-cue show-id)
                       nil
                       (fx/sub-ctx context default-target)))


;; Level 2: Zone patterns (zones plan Z5)


(defn cue-zone-pattern
  "The zone pattern of the cue playing under playback key k (a grid cell's
   [col row] or a show's [:show id]): the first of its :zone-patterns (v1
   edits one), or nil."
  [context k]
  (first (fx/sub-val context get-in (conj (shows/cue-path k) :zone-patterns))))

(defn zone-pattern-at
  "The effect at effect-path of domain's entity (:cue-zone-patterns, a
   cue's patterns, entity-key a playback key; :effect-chains, a cell's
   items), or nil."
  [context domain entity-key effect-path]
  (when (sequential? effect-path)
    (case domain
      :cue-zone-patterns (fx/sub-val context get-in (into (conj (shows/cue-path entity-key) :zone-patterns) effect-path))
      :effect-chains (fx/sub-val context get-in (into [:chains :effect-chains entity-key :items] effect-path))
      nil)))

(defn pattern-world
  "What a pattern's lane and warnings read of the show
   (routing.zone-patterns): the rig, the groups, the maps and the map in
   use, the keys learned. Its fold line reads less: pattern-fold-world."
  [context]
  {:projectors (fx/sub-val context :projectors)
   :rig (fx/sub-val context :rig)
   :zone-groups (fx/sub-val context :zone-groups)
   :zone-maps (fx/sub-val context :zone-maps)
   :zone-map (fx/sub-val context :zone-map)
   :config {:input {:trigger-map (fx/sub-val context get-in [:config :input :trigger-map])}}})

(def ^:private fold-projector-keys
  "What a fold line reads of a projector: its name, where one with no place
   yet goes in the order (routing.rig/placement-key: its host and service),
   its switches and its groups."
  [:name :host :service-id :enabled? :exclude-from-all? :zone-groups])

(defn- fold-map-id
  "The map a fold line says: a tick's at beat 0 without a Map cycle's pick
   (routing.zone-maps/effective-map-id), as routing.zone-patterns/fold-text
   works it out."
  [state]
  (zone-maps/effective-map-id state 0.0 nil))

(defn pattern-fold-world
  "What a pattern's fold line reads of the show (routing.zone-patterns/
   fold-text), as a state: the projectors' names, order, switches and
   groups (fold-projector-keys); the rig's order and middle laser; the
   groups' names; and the map the line says (fold-map-id: a switch due by
   beat 0, else the manual map, Left / Right for one that is gone) as
   [:zone-map :active], with its name, lanes, overrides and Past the lanes
   when it is yours. Not the keys learned, the zones' labels, a Map cycle,
   nor what else a projector or a map holds."
  [context]
  (let [map-id (fx/sub-val context fold-map-id)]
    {:projectors (into {} (map (fn [[id p]] [id (select-keys p fold-projector-keys)])) (fx/sub-val context :projectors))
     :rig (select-keys (fx/sub-val context :rig) [:order :middle])
     :zone-groups (into {} (map (fn [[id g]] [id (select-keys g [:name])])) (fx/sub-val context :zone-groups))
     :zone-maps (if (zone-maps/built-in? map-id)
                  {}
                  {map-id (select-keys (fx/sub-ctx context zone-map map-id) [:name :lanes :overrides :past-lanes])})
     :zone-map {:active map-id}}))

(defn- fold-names
  "What a fold line names refs by (routing.targets/names of
   pattern-fold-world's target groups, and the zones' names: it says a
   zone by its name, zones revisions ZV3)."
  [context]
  (targets/names (rig/target-groups (fx/sub-ctx context pattern-fold-world)) (fx/sub-ctx context zone-labels)))

(defn pattern-fold
  "How a pattern whose lane is zones folds onto this rig under the map in
   use, the ⓘ line of the pattern window and of the step grid window
   (routing.zone-patterns/fold-text, which reads a pattern's lane alone).
   zones: the lane as the window shows it, in order. Keyed by it, over
   pattern-fold-world and fold-names: the pattern's rate or steps and a
   key learned leave the line be; a zone's name changes it (zones
   revisions ZV3)."
  [context zones]
  (zone-patterns/fold-text (fx/sub-ctx context pattern-fold-world) {:zones zones} (fx/sub-ctx context fold-names)))

(defn- cue-has-zone-patterns?
  "Does the cue at [col row] have a zone pattern, on or off?"
  [context col row]
  (boolean (seq (fx/sub-val context get-in [:chains :cue-chains [col row] :zone-patterns]))))

(defn- show-has-zone-patterns?
  "Does library show id have a zone pattern, on or off?"
  [context id]
  (boolean (seq (fx/sub-val context get-in [:chains :shows id :zone-patterns]))))

(defn zone-patterns-in-use?
  "Does the show have a zone pattern anywhere, on or off: on a cue or a
   library show, or in an effects cell (07 §7.3)? The pattern pads show
   then. Each cue's, show's and cell's part is its own
   (cue-has-zone-patterns?, show-has-zone-patterns?, effect-cell-stores): a
   cue renamed or a cell switched on or off runs it not again."
  [context]
  (boolean
   (or (some (fn [[col row]] (fx/sub-ctx context cue-has-zone-patterns? col row))
             (fx/sub-ctx context cue-cells))
       (some #(fx/sub-ctx context show-has-zone-patterns? %) (fx/sub-ctx context show-ids))
       (some-effect-cell? context :zone-pattern?))))

(defn- map-cycles?
  "Is there a Map cycle in an effects cell, on or off?"
  [context]
  (some-effect-cell? context :map-cycle?))

(defn zone-map-pads-shown?
  "Do the zone map pads show: while the show draws into a zone (Z4-Q1 A),
   or has a zone pattern or a Map cycle anywhere (zones plan Z5), which
   move pictures between zones or pick the map."
  [context]
  (boolean (or (fx/sub-ctx context zones-in-use?)
               (fx/sub-ctx context zone-patterns-in-use?)
               (fx/sub-ctx context map-cycles?))))

(defn pattern-pad-bindings
  "The trigger-map keys learned for pattern pad pad (:step: the Zone step
   key's), in a stable order."
  [context pad]
  (->> (fx/sub-val context get-in [:config :input :trigger-map])
       (keep (fn [[k action]]
               (when (if (= :step pad)
                       (= :zone-step (:type action))
                       (and (= :pattern-pad (:type action)) (= pad (:target action))))
                 k)))
       (sort-by pr-str)
       vec))

(defn pattern-pad
  "One pattern pad (07 §7.3), its booleans and keys only: {:id :name
   :active? (the pads' style is its; As set while they set none) :pending
   (nil, or :beat or :bar while a switch to it waits) :bar? (its Switch on
   the bar) :learning? :bindings}."
  [context pad]
  (let [{:keys [style pending]} (fx/sub-val context :pattern-pads)]
    {:id pad
     :name (zone-patterns/pad-name pad)
     :active? (= pad (zone-patterns/style-pad style))
     :pending (when (and pending (= pad (zone-patterns/style-pad (:style pending))))
                (if (:bar? pending) :bar :beat))
     :bar? (true? (fx/sub-val context get-in [:config :pattern-pads pad :bar?]))
     :learning? (learning? context {:type :pattern-pad :target pad})
     :bindings (fx/sub-ctx context pattern-pad-bindings pad)}))

(defn step-pad
  "STEP (07 §7.3): {:bindings (the Zone step key's) :learning?}; the count
   it shows is the newest tick's."
  [context]
  {:bindings (fx/sub-ctx context pattern-pad-bindings :step)
   :learning? (learning? context {:type :zone-step})})

(defn map-cycle-state
  "The CYCLE pad (07 §7.4): {:on? (a Map cycle cell is on) :running? (it
   picks the map: on, and no map pad's press paused it) :paused? :pending
   (nil, or :beat or :bar while CYCLE waits) :bar? :learning? :bindings
   :maps (the running cycle's maps by name) :description (what it does,
   routing.zone-patterns/describe-cycle)}. The cycles from
   active-map-cycles, the maps' names from [:zone-maps]."
  [context]
  (let [cycles (fx/sub-ctx context active-map-cycles)
        state {:zone-maps (fx/sub-val context :zone-maps)}
        on? (boolean (seq cycles))
        paused? (true? (fx/sub-val context get-in [:zone-map :cycle-paused?]))
        pending (fx/sub-val context get-in [:zone-map :pending])
        ;; zone-patterns/active-cycle's: the last that runs
        running-cycle (peek cycles)]
    {:on? on?
     :running? (and on? (not paused?))
     :paused? (and on? paused?)
     :pending (when (= :cycle (:map pending)) (if (:bar? pending) :bar :beat))
     :bar? (true? (fx/sub-val context get-in [:config :zone-map-pads :cycle :bar?]))
     :learning? (learning? context {:type :zone-map :target :cycle})
     :bindings (fx/sub-ctx context map-pad-bindings :cycle)
     :maps (if running-cycle
             (into [] (keep #(:name (zone-maps/map-by-id state %))) (:maps (:params running-cycle)))
             [])
     :description (when running-cycle (zone-patterns/describe-cycle (:params running-cycle) state))}))


;; Level 2: The step grid window (zones plan Z6, 08 §4, §7)


(defn- grid-row-text
  "A row as its label says it: a zone and where it goes under zone-map
   (\"A → Left\"), a group or laser by name."
  [names zone-map ref]
  (if (targets/zone-ref? ref)
    (targets/target-text names zone-map ref)
    (targets/ref-name names ref)))

(defn- and-words [xs]
  (if (< (count xs) 3)
    (str/join " and " xs)
    (str (str/join ", " (butlast xs)) " and " (last xs))))

(defn- lane-note
  "Where the rows go under zone-map when it isn't each to a lane of its own
   (S-5): the rows that share a lane, \"A and C both go to Left\" (not
   under Unison, whose fold line says every zone is All), then the rows that
   go nowhere, \"D goes nowhere\" (zones revisions ZV2), then \" under
   Quad.\"; nil when neither."
  [names zone-map rows]
  (let [zones (filter targets/zone-ref? rows)
        shared (when-not (= :map/unison (:id zone-map))
                 (->> zones
                      (group-by #(targets/zone-lane zone-map %))
                      (filter (fn [[lane zs]] (and lane (next zs))))
                      (sort-by (comp targets/zone-index first second))))
        nowhere (sort-by targets/zone-index (filter #(targets/goes-nowhere? zone-map %) zones))
        parts (concat (for [[lane zs] shared]
                        (str (and-words (map #(targets/zone-name names %) zs))
                             (if (next (next zs)) " all go to " " both go to ")
                             (targets/ref-name names lane)))
                      (when (seq nowhere)
                        [(str (and-words (map #(targets/zone-name names %) nowhere)) (if (next nowhere) " go nowhere" " goes nowhere"))]))]
    (when (seq parts)
      (str (str/join "; " parts) " under " (:name zone-map) "."))))

(defn- every-laser-note
  "What became of Every laser in a new grid (S-4), zones the zones it
   became: a run of three or more unnamed ones as \"A–D\", else each by its
   name (zone-name). Zones from A are Each laser's lasers, left to right
   (zones revisions ZV4), so the note says that map then."
  [names zones]
  (let [said (mapv #(targets/zone-name names %) zones)
        idx (mapv targets/zone-index zones)
        run? (and (< 2 (count zones)) (= idx (vec (range (first idx) (inc (peek idx)))))
                  (every? #(str/blank? (get-in names [:labels %])) zones))]
    (str "Every laser can't be a row, because the number of lasers changes. It became zones "
         (if run? (str (first said) "–" (peek said)) (and-words said))
         (if (= :zone/a (first zones))
           ": the Each laser map sends each to a laser, left to right, or pick another that sends them where you want."
           ": pick a zone map that sends them where you want."))))

(defn step-grid
  "The step grid window's grid at target ({:domain :entity-key
   :effect-instance-id}: the zone pattern with that id among a cue's
   patterns or an effects cell's items, wherever it is among them now,
   routing.step-grid/locate-pattern), or nil when they hold no zone pattern
   with that id: {:id (the pattern's, for the playhead) :params
   (the grid as it shows, routing.step-grid/as-grid: a pattern that isn't
   one yet shows the grid it becomes) :grid? (it is one already) :rows
   [{:ref :text}] (each row and where it goes under the map in use) :lit
   (each step's refs, as sets) :length :cursor [row step] :keyframes? (its
   keyframes are on: the grid is greyed out) :locked? (the show lock is on)
   :lane-note (S-5, lane-note) :every-laser-note (S-4, once it became
   zones)}."
  [context {:keys [domain entity-key effect-instance-id] :as target}]
  (let [items-path (chain-paths/zone-pattern-items-path domain entity-key)
        fx (when items-path
             (:instance (step-grid/locate-pattern (fx/sub-val context get-in items-path) effect-instance-id)))]
    (when fx
      (let [world (fx/sub-ctx context pattern-world)
            params (step-grid/as-grid (:params fx) (count (rig/e-order (rig/rig-inputs world))))
            names (fx/sub-ctx context names-ctx)
            zone-map (fx/sub-ctx context active-zone-map)
            rows (step-grid/rows params)
            len (step-grid/length params)
            dialog (fx/sub-ctx context dialog-data :step-grid-editor)
            [r s] (or (when (= target (:target dialog)) (:cursor dialog)) [0 0])]
        {:id (:id fx)
         :params params
         :grid? (step-grid/grid? (:params fx))
         :rows (mapv (fn [ref] {:ref ref :text (grid-row-text names zone-map ref)}) rows)
         :lit (mapv set (:steps params))
         :length len
         :cursor [(max 0 (min (dec (max 1 (count rows))) (long r))) (max 0 (min (dec (max 1 len)) (long s)))]
         :keyframes? (true? (get-in fx [:keyframe-modulator :enabled?]))
         :locked? (true? (fx/sub-val context get-in [:ui :show-lock?]))
         :lane-note (lane-note names zone-map rows)
         :every-laser-note (when (and (= target (:target dialog)) (seq (:every-laser dialog)))
                             (every-laser-note names (:every-laser dialog)))}))))



;; Level 2: The rig strip (views/components/rig_strip.clj)


(defn- found-outputs
  "#{key} of the outputs the last scan found, as rig/output-key has them:
   [host service-id] of an IDN device's (service 0 for a device with none),
   [driver device-key output-id] of another driver's."
  [devices]
  (into #{} (mapcat (fn [{:keys [driver address services device-key outputs]}]
                      (cond
                        (not= :idn (or driver :idn)) (map (fn [o] [driver device-key (:output-id o)]) outputs)
                        (seq services) (map (fn [s] [address (or (:service-id s) 0)]) services)
                        :else [[address 0]])))
        devices))

(defn rig-cards
  "One map per card of the rig strip, in rig order (routing.rig): {:id
   :position (the laser's place in E, from 1; nil when it is off or excluded
   from All) :name :host :service-id :driver :driver-installed? :host-label (driver/summary:
   \"10.0.0.7 #1\" for IDN, \"LSPS · 127.0.0.1:7266\" for another driver)
   :address-lines (driver/summary-parts: [\"LSPS\" \"127.0.0.1:7266\"])
   :enabled? :excluded? :tags :identity (rig/identity-label) :selected?
   :found? (false once a scan this session didn't find it: an IDN laser, or
   another driver's output a scan found ([:device …] stable id) when its
   driver has :discover; never one added by hand, or of a driver without
   :discover, which no scan looks for)
   :multi-output? (another output of its device is a card too: by host for
   IDN, by driver and device key for another driver's)
   :device-key (another driver's device's key, for its card menu; nil for
   IDN and one added by hand)
   :identifiable? (it can be reached to Identify: IDN with a host, or any
   other driver) :limit (its safety limit as safety/normalize reads it, nil
   when it can't, for the thumbnail's outline)}."
  [context]
  (let [projectors (fx/sub-val context :projectors)
        descriptors (fx/sub-ctx context driver-descriptors)
        inputs (rig/rig-inputs {:projectors projectors :rig (fx/sub-val context :rig)})
        position (zipmap (rig/e-order inputs) (iterate inc 1))
        selected (fx/sub-ctx context active-projector-id)
        found (when (fx/sub-val context get-in [:rig-ui :scanned?])
                (found-outputs (fx/sub-ctx context discovered-devices)))
        devices (frequencies (keep #(some-> (rig/output-key %) pop) (vals projectors)))]
    (mapv (fn [id]
            (let [{:keys [host service-id tags] :as p} (get projectors id)
                  driver-id (driver/projector-driver-id p)
                  idn (= :idn driver-id)
                  output (rig/output-key p)
                  looked-for? (or idn (and output (get-in descriptors [driver-id :discover?])))]
              {:id id
               :position (position id)
               :name (rig/projector-name {:projectors projectors} id)
               :host host
               :service-id service-id
               :driver driver-id
               :driver-installed? (or idn (contains? descriptors driver-id))
               :host-label (driver/summary p descriptors)
               :address-lines (driver/summary-parts p descriptors)
               :enabled? (rig/enabled? p)
               :excluded? (true? (:exclude-from-all? p))
               :tags (set tags)
               :identity (rig/identity-label p)
               :selected? (= id selected)
               :found? (or (nil? found) (not looked-for?) (contains? found output))
               :multi-output? (< 1 (get devices (some-> output pop) 0))
               :device-key (when-not idn (second output))
               :identifiable? (or (not idn) (not (str/blank? (str host))))
               :limit (try (:limit (safety/normalize (:safety p))) (catch Exception _ nil))}))
          (:order inputs))))

(defn rig-matrix
  "The group rows under the cards (routing.rig/matrix): {:columns [id …]
   :rows [{:id :name :color :kind :cells {id mark}}]}."
  [context]
  (rig/matrix {:projectors (fx/sub-val context :projectors)
               :rig (fx/sub-val context :rig)
               :zone-groups (fx/sub-val context :zone-groups)}))

(defn rig-settings
  "The middle laser and the split width as the strip offers them: {:middle
   :split-width :n (lasers in E) :middle-on? (n is 3, 5, 7…) :split-on? (one
   laser, or the middle split or in both)}."
  [context]
  (let [inputs (rig/rig-inputs {:projectors (fx/sub-val context :projectors) :rig (fx/sub-val context :rig)})
        n (count (rig/e-order inputs))
        middle (:middle inputs)
        middle-on? (and (odd? n) (<= 3 n))]
    {:middle middle
     :split-width (:split-width inputs)
     :n n
     :middle-on? middle-on?
     :split-on? (or (= 1 n) (and middle-on? (contains? #{:split :both} middle)))
     :middle-name (when middle-on?
                    (rig/projector-name {:projectors (fx/sub-val context :projectors)}
                                        (nth (rig/e-order inputs) (quot n 2))))}))


;; Level 2: The Zone Groups tab (views/tabs/zones.clj), group first


(defn zone-groups-tab-list
  "The tab's list: target-groups (All, the automatic groups, each laser,
   yours), each with :count, how many lasers it reaches (ref-reach)."
  [context]
  (let [reach (fx/sub-ctx context ref-reach)]
    (mapv #(assoc % :count (get reach (:id %) 0)) (fx/sub-ctx context target-groups))))

(defn selected-target-group
  "The group the Zone Groups tab shows (target-groups' entry), or nil."
  [context]
  (when-let [id (fx/sub-ctx context selected-zone-group-id)]
    (get (fx/sub-ctx context target-groups-by-id) id)))

(defn group-members
  "The lasers of ref in rig order, as the tab's middle shows them:
   {:lasers [{:id :name :position :mark :enabled? :excluded?}] :vps [{:id
   :name :member?}]}, the marks as the rows under the cards have them
   (routing.rig/ref-marks)."
  [context ref]
  (let [projectors (fx/sub-val context :projectors)
        inputs (rig/rig-inputs {:projectors projectors :rig (fx/sub-val context :rig)})
        marks (rig/ref-marks inputs (rig/auto-groups inputs) ref)
        position (zipmap (rig/e-order inputs) (iterate inc 1))]
    {:lasers (mapv (fn [id]
                     {:id id
                      :name (rig/projector-name {:projectors projectors} id)
                      :position (position id)
                      :mark (get marks id)
                      :enabled? (contains? (:enabled inputs) id)
                      :excluded? (contains? (:excluded inputs) id)})
                   (:order inputs))
     :vps (mapv (fn [{:keys [id] vp-name :name :as vp}]
                  {:id id :name (or vp-name (str id)) :member? (boolean (some #{ref} (:zone-groups vp)))})
                (fx/sub-ctx context virtual-projectors-list))}))


;; Level 2: Input Device Subscriptions (MIDI, OSC)


(defn midi-config
  "Get the complete MIDI configuration.
   Depends on: backend domain"
  [context]
  (fx/sub-val context get-in [:backend :input :midi]))

(defn midi-enabled?
  "Check if MIDI input is enabled.
   Depends on: backend domain"
  [context]
  (fx/sub-val context get-in [:backend :input :midi :enabled?]))

(defn midi-connected-devices
  "Get set of connected MIDI device names.
   Depends on: backend domain"
  [context]
  (fx/sub-val context get-in [:backend :input :midi :connected-devices]))

(defn midi-available-devices
  "Get list of available MIDI device names.
   Depends on: backend domain"
  [context]
  (fx/sub-val context get-in [:backend :input :midi :available-devices]))

(defn midi-channel-filter
  "Get the current MIDI channel filter (nil = all channels).
   Depends on: backend domain"
  [context]
  (fx/sub-val context get-in [:backend :input :midi :channel-filter]))

(defn settings-learn
  "Settings' identify of an input of source (:midi, :osc; reactivity plan
   24), for its card: {:learn-id (while it waits, the one its Cancel
   names; else nil) :result (what it identified last, {:status :captured
   :input-event} or {:status :timeout|:failed}; nil when ready)
   :available? (the source can send one now: MIDI on with an input
   connected, OSC on and listening)}."
  [context source]
  {:learn-id (fx/sub-val context learn-attempt/identify-id source)
   :result (fx/sub-val context get-in [:ui :input-learn :settings source])
   :available? (fx/sub-val context learn-attempt/source-available? source)})

(defn osc-config
  "Get the complete OSC configuration.
   Depends on: backend domain"
  [context]
  (fx/sub-val context get-in [:backend :input :osc]))

(defn osc-enabled?
  "Check if OSC input is enabled.
   Depends on: backend domain"
  [context]
  (fx/sub-val context get-in [:backend :input :osc :enabled?]))

(defn osc-server-running?
  "Check if the OSC server is running.
   Depends on: backend domain"
  [context]
  (fx/sub-val context get-in [:backend :input :osc :server-running?]))

(defn osc-port
  "Get the OSC server port.
   Depends on: backend domain"
  [context]
  (fx/sub-val context get-in [:backend :input :osc :port]))

(defn osc-address-mappings
  "Get the OSC address mappings.
   Depends on: backend domain"
  [context]
  (fx/sub-val context get-in [:backend :input :osc :address-mappings]))


;; Level 2: Generic Input Subscriptions


(defn input-trigger-map
  "Get the global trigger mapping for generalized inputs.
   Depends on: config domain"
  [context]
  (fx/sub-val context get-in [:config :input :trigger-map] {}))

(defn trigger-editor-behavior
  "The behaviour the trigger editor shows for the cell target, :momentary
   or :follow (learn-attempt/cell-behavior: the learn's waiting for it,
   else its first binding's, else the editor's choice)."
  [context target]
  (fx/sub-val context learn-attempt/cell-behavior target))

(def ^:private cell-action-types
  "The actions that trigger a grid cell: a cue cell, an effects cell."
  #{:trigger-cue :trigger-effect})

(defn cell-trigger-targets
  "The grid cells an input triggers, #{[action-type [col row]]}: an entry
   for each cell a :trigger-cue or :trigger-effect binding of the trigger
   map names, whatever its key and :behavior, and whether the cell plays
   or holds anything. Both grids share it, so a change to the trigger map
   walks it once; each cell reads its own entry (cell-has-trigger?). Only
   the cells' ⚡ reads it: the trigger editor lists the keys themselves,
   and the resolver plays the bindings."
  [context]
  (into #{}
        (keep (fn [{:keys [type target]}]
                (when (contains? cell-action-types type) [type target])))
        (vals (fx/sub-ctx context input-trigger-map))))

(defn cell-has-trigger?
  "Does an input trigger the cell [col row] of action-type's grid
   (cell-trigger-targets)? true or false, so another cell's bindings
   changing, or a binding's :behavior, leaves it be."
  [context action-type col row]
  (contains? (fx/sub-ctx context cell-trigger-targets) [action-type [col row]]))

(defn cell-learning?
  "Is a learn waiting for the input of the cell [col row] of action-type's
   grid (input-learning-target)? true or false: a learn for anything else,
   or none, is false, so one starting or ending leaves the other cells be."
  [context action-type col row]
  (= {:type action-type :target [col row]} (fx/sub-ctx context input-learning-target)))

(defn trigger-definitions
  "Get configured internal trigger definitions."
  [context]
  (fx/sub-val context get-in [:triggers :definitions] {}))

(defn trigger-runtime
  "Get transient internal trigger runtime state."
  [context]
  (fx/sub-val context :trigger-runtime))

(defn active-trigger-count
  "Get the number of currently active internal triggers."
  [context]
  (count (fx/sub-val context get-in [:trigger-runtime :active-triggers] {})))


;; Level 2: Link Subscriptions


(defn link-connected?
  "Check if Ableton Link is connected.
   Depends on: backend domain"
  [context]
  (fx/sub-val context ex/link-connected?))

(defn link-sync-enabled?
  "Check if Link BPM sync is enabled.
   Depends on: backend domain"
  [context]
  (fx/sub-val context ex/link-sync-enabled?))

(defn link-bpm
  "Get the current BPM from Ableton Link (if connected).
   Depends on: backend domain"
  [context]
  (fx/sub-val context ex/link-bpm))

(defn link-status
  "Get complete Link status information.
   Depends on: backend domain
   
   Returns map with:
   - :connected? - Whether Link is connected
   - :sync-enabled? - Whether BPM sync is enabled
   - :link-bpm - Current Link BPM (or nil)"
  [context]
  (fx/sub-val context ex/link-data))


;; Level 2: CDJ network (Pro DJ Link)


(defn djlink-status
  "The CDJ network connection for Settings: the switch and the latency
   ([:config :djlink] :enabled? :latency-ms) with the connection's :state
   (:offline :starting :online :error), :error, :warning, :player-number,
   :devices and :simulated? ([:backend :djlink])."
  [context]
  (merge (select-keys (fx/sub-val context get-in [:config :djlink]) [:enabled? :latency-ms])
         (select-keys (fx/sub-val context get-in [:backend :djlink])
                      [:state :error :warning :player-number :devices :simulated?])))

(defn- deck-row
  "One deck as a row of Settings' deck table."
  [{:keys [player model loaded? track show-id playing? master? on-air? caps]} driving? named]
  {:player player
   :model (or model "—")
   :track (cond
            (not loaded?) "—"
            track (str/join " — " (remove str/blank? [(:title track) (:artist track)]))
            :else "Not identified")
   :playing? (boolean playing?)
   :master? (boolean master?)
   :on-air? (boolean on-air?)
   :quality (case (decks/quality caps)
              :exact "Exact"
              :beat-estimated "Beat-estimated"
              "—")
   :show (cond
           (not loaded?) "—"
           (not track) "track not identified"
           ;; A show that was deleted after its track loaded is no show
           show-id (if-let [show (get named show-id)] (shows/title show) "no show")
           :else "no show")
   :driving? driving?
   :warning (decks/unsupported-warning model)})

(defn djlink-decks
  "The decks on the CDJ network as rows for Settings' table, by player:
   {:player :model :track :playing? :master? :on-air? :quality (\"Exact\",
   \"Beat-estimated\" or \"—\") :show (the matched show's name, \"no
   show\", \"track not identified\" or \"—\") :driving? :warning (an
   unsupported player's, or nil)}."
  [context]
  (let [{:keys [decks driving]} (fx/sub-val context get-in [:backend :djlink])
        ;; Only the shows the decks name, cell by cell, so an edit to
        ;; another cue doesn't redo the table (whole-map-reads-test)
        named (into {}
                    (keep (fn [{:keys [show-id]}]
                            (when show-id
                              (when-let [cue (fx/sub-val context get-in (shows/show-path show-id))]
                                [show-id cue]))))
                    (vals decks))]
    (mapv (fn [[n deck]] (deck-row deck (= n driving) named))
          (sort-by key decks))))


;; Stylesheet Subscriptions (CSS Hot-Reload)


(defn stylesheet-urls
  "Get all stylesheet URLs for scenes.
   Uses the centralized CSS system from laser-show.css.core.
   
   Includes all application CSS:
   - Theme (colors, typography, containers)
   - Buttons (transport, action, tab)
   - Forms (text fields, labels, sliders)
   - Grid cells (cue and effect grids)
   - Layout (toolbar, status bar, panels)
   - Dialogs (dialog-specific styles)
   - Menus (context menu styling)"
  [context]
  ;; Depend on the reload trigger so Help > Reload Styles invalidates this cached sub.
  (fx/sub-val context get-in [:styles :reload-trigger])
  (css/all-stylesheet-urls))


;; Dev Mode


(defn dev-mode?
  "True when running with -Dlaser-show.dev=true. Constant for the life of the
   JVM, so it has no context dependencies."
  [_context]
  (dev-config/dev-mode?))


;; Vibe mode
;;
;; The Perform tab (views/tabs/perform.clj). The header, the strip and each
;; pad subscribe to what they show only, so a press re-renders its own pad,
;; and a vibe change the strip, the header and VIBE's pad.


(defn vibe-config
  "[:config :vibes]: the vibes, their order and settings (vibes.library)."
  [context]
  (fx/sub-val context get-in [:config :vibes]))

(defn vibe-current-id
  "The vibe playing (vibes.library/current-id): the first of :order until a
   press or a select makes one current; nil without vibes."
  [context]
  (fx/sub-val context library/current-id))

(defn- next-vibe-id [state]
  (library/next-id state (library/current-id state)))

(defn vibe-next-id
  "The vibe a VIBE tap goes to; nil without vibes or with one."
  [context]
  (let [next-id (fx/sub-val context next-vibe-id)]
    (when (not= next-id (fx/sub-ctx context vibe-current-id))
      next-id)))

(defn vibe-blackout?
  "Is BLACKOUT on?"
  [context]
  (boolean (fx/sub-val context get-in [:vibe-runtime :blackout?])))

(defn vibe-strip
  "One chip per vibe, in order: [{:id :name :color :energy :current? :next?}]."
  [context]
  (let [{:keys [order library]} (fx/sub-ctx context vibe-config)
        current (fx/sub-ctx context vibe-current-id)
        next-id (fx/sub-ctx context vibe-next-id)]
    (mapv (fn [id]
            (let [{vibe-name :name :keys [color energy]} (get library id)]
              {:id id :name vibe-name :color color :energy energy
               :current? (= id current) :next? (= id next-id)}))
          order)))

(defn- lit-cue-count
  "The cues lighting the room: those in active-cues while the transport plays."
  [state]
  (if (ex/playing? state) (count (ex/active-cues state)) 0))

(defn- learning-role
  "The vibe role a learn is for, or nil."
  [context]
  (let [{:keys [type role]} (fx/sub-ctx context input-learning-target)]
    (when (= :vibe type) role)))

(defn vibe-header
  "The Perform tab's header: the current vibe's {:name :color :energy}, and
   :rotation, :blackout?, :banner and :learning (the role being learned).
   :banner is nil unless BLACKOUT is on, and it says dark only while nothing
   plays: a cue started from the grid during blackout lights the room though
   the vibe keys stay off (V2 A), and then it says that."
  [context]
  (let [{:keys [library]} (fx/sub-ctx context vibe-config)
        {vibe-name :name :keys [color energy]} (get library (fx/sub-ctx context vibe-current-id))
        blackout? (fx/sub-ctx context vibe-blackout?)
        lit (when blackout? (fx/sub-val context lit-cue-count))]
    {:name vibe-name :color color :energy energy
     :rotation (fx/sub-val context get-in [:vibe-runtime :rotation])
     :blackout? blackout?
     :banner (cond
               (not blackout?) nil
               (zero? lit) "BLACKOUT"
               (= 1 lit) "BLACKOUT · vibe keys off · a grid cue is playing"
               :else (str "BLACKOUT · vibe keys off · " lit " grid cues are playing"))
     :learning (fx/sub-ctx context learning-role)}))

(defn vibe-rotation
  "The Perform tab's auto-advance (vibes.rotation): {:auto? (the switch, or
   the saved :mode) :rotation (:active, :armed or :locked) :entered-at (ms,
   when the vibe's time began; nil before a vibe plays) :seconds :next (the
   name of the vibe it goes to; nil with one vibe) :blackout?}."
  [context]
  {:auto? (fx/sub-val context rotation/auto?)
   :rotation (fx/sub-val context get-in [:vibe-runtime :rotation])
   :entered-at (fx/sub-val context get-in [:vibe-runtime :entered-at])
   :seconds (fx/sub-val context rotation/seconds)
   :next (some->> (fx/sub-ctx context vibe-next-id) (get (:library (fx/sub-ctx context vibe-config))) :name)
   :blackout? (fx/sub-ctx context vibe-blackout?)})

(def ^:private vibe-role-labels
  {:hit "HIT" :accent "ACCENT" :flash "FLASH" :vibe "VIBE" :blackout "BLACKOUT"})

(defn vibe-role-bindings
  "The trigger-map keys of the controls bound to role, in a stable order."
  [context role]
  (->> (fx/sub-ctx context input-trigger-map)
       (keep (fn [[k action]] (when (library/binds-role? action role) k)))
       (sort-by pr-str)
       vec))

(defn- vibe-held?
  "Is role held: by the engine, or by the pulse of a press that played
   nothing (an effects-only role)?"
  [state role]
  (or (some? (get-in state [:vibe-runtime :held role]))
      (true? (get-in state [:playback :pulses role :held?]))))

(defn- vibe-playing-cell
  "The cell role's voice plays, while that cue still plays the voice's run:
   not once the clock ended it (a decay) or something started it again."
  [state role]
  (let [{:keys [cell run]} (get-in state [:vibe-runtime :voices role])]
    (when (and run (= run (get-in state [:playback :active-cues cell :run])))
      cell)))

(defn- vibe-learning?
  "Is a learn waiting for role's control?"
  [context role]
  (learning? context {:type :vibe :role role}))

(defn- vibe-problem
  "Why role's last press had nothing to play (:empty-pool), until the next
   good one."
  [state role]
  (let [{problem-role :role why :why} (get-in state [:vibe-runtime :problem])]
    (when (= role problem-role) why)))

(defn- vibes? [state]
  (boolean (seq (get-in state [:config :vibes :order]))))

(defn- vibe-locked? [state]
  (= :locked (get-in state [:vibe-runtime :rotation])))

;; Who a cue can reach (vibes.library's audience rule, V6; zones plans Z4,
;; Z5), as the pads and the Vibes tab's picker read it: one routing
;; projection, so they agree with each other and with the full state.

(defn- audience-rig-inputs
  "What the audience groups are folded from (vibes.library/audience-groups):
   the projectors, the virtual projectors (one counts when it or its
   projector scans the crowd) and the rig (the automatic groups a scanner
   is in follow the order)."
  [context]
  {:projectors (fx/sub-val context :projectors)
   :virtual-projectors (fx/sub-val context :virtual-projectors)
   :rig (fx/sub-val context :rig)})

(defn vibe-audience-groups
  "The refs that reach the audience (vibes.library/audience-groups), from
   audience-rig-inputs alone: a zone map or a default changing leaves them
   be."
  [context]
  (library/audience-groups (fx/sub-ctx context audience-rig-inputs)))

(defn vibe-audience-routing
  "What the audience rule reads besides the cue or effect cell it asks
   about (vibes.library/audience-cue?, unplayable, playable-cells,
   audience-fx?), as a state: audience-rig-inputs, the group definitions
   (a zone pattern's lane drops a group that isn't one, zones plan Z5), the
   zone maps, and the column defaults and the show's (zones plan Z4). The
   pads and the picker add the chains they ask about, so they re-run when
   one of these changes, and only then: not for the map in use or the show
   clock's status."
  [context]
  (assoc (fx/sub-ctx context audience-rig-inputs)
         :zone-groups (fx/sub-val context :zone-groups)
         :zone-maps (fx/sub-val context :zone-maps)
         :grid {:column-targets (fx/sub-val context get-in [:grid :column-targets])}
         :config {:default-target (fx/sub-val context get-in [:config :default-target])}))

(defn- slot-chains
  "{cell chain} of the cues at cells (cue-cell-chain), each read now."
  [context cells]
  (into {} (map (fn [[col row :as cell]] [cell (fx/sub-ctx context cue-cell-chain col row)])) cells))

(defn- with-modulators
  "state, a selector's input to vibes.reactions, with the modulator types
   as published (modulator-descriptors) at [:backend :registries
   :modulators]. vibes.reactions reads a type's category and default source
   from the registry these copy, so a re-registration that changes them,
   once published, runs the selector again (reactivity plan 17)."
  [context state]
  (assoc-in state [:backend :registries :modulators] (fx/sub-ctx context modulator-descriptors)))

(defn- vibe-reactions
  "The current vibe's tap reactions by role (vibes.reactions/reactions): its
   FX set, its flash FX, the effects grid's cells that are on and the cues
   its slots name, whether those play or not; {} without vibes. Recomputed
   when the vibe, those cues, the effects grid or the modulator types
   (with-modulators) change."
  [context]
  (let [id (fx/sub-ctx context vibe-current-id)]
    (if-let [vibe (fx/sub-val context library/vibe id)]
      (reactions/reactions (with-modulators context
                             {:config {:vibes {:library {id vibe}}}
                              :chains {:effect-chains (fx/sub-val context get-in [:chains :effect-chains])
                                       :cue-chains (slot-chains context (into [] (mapcat #(library/slot-cells vibe %))
                                                                              library/cue-slots))}})
                           id)
      {})))

(def ^:private cue-slot
  "The slot whose cues a role's press may start (vibes.library/slot-cells)."
  {:hit :hit :accent :accent :flash :flash-cue})

(defn- vibe-pad-cue-status
  "What role's press can start, for its pad: {:quiet? (no cue: none of its
   cues is one the vibe that plays may start, vibes.library/playable-cells)
   :audience? (the vibe allows audience cells, and one it may start can
   reach the crowd, vibes.library/audience-cell?)}. HIT's and ACCENT's
   pools and FLASH's cue, over vibe-audience-routing with their chains
   alone; FLASH's effects never mark it. Both false for VIBE and BLACKOUT;
   a cue role with no cue, or no vibe, is quiet."
  [context role]
  (if-let [slot (cue-slot role)]
    (let [vibe (fx/sub-val context library/vibe (fx/sub-ctx context vibe-current-id))
          cells (library/slot-cells vibe slot)
          state (assoc (fx/sub-ctx context vibe-audience-routing) :chains {:cue-chains (slot-chains context cells)})
          playable (library/playable-cells state vibe cells)
          groups (when (:allow-audience? vibe) (fx/sub-ctx context vibe-audience-groups))]
      {:quiet? (empty? playable)
       :audience? (boolean (and groups (some #(library/audience-cell? state % groups) playable)))})
    {:quiet? false :audience? false}))

(defn- vibe-pad-reactions
  "role's pad: the names of its reactions, and :effects-only? when its
   press plays no cue (vibe-pad-cue-status) but moves some."
  [context role]
  (let [names (mapv :name (get (fx/sub-ctx context vibe-reactions) role))
        {:keys [quiet?]} (fx/sub-ctx context vibe-pad-cue-status role)]
    {:reactions names
     :effects-only? (boolean (and quiet? (seq names)))}))

(defn vibe-pad
  "One of the Perform tab's five pads: {:role :label :bindings (trigger-map
   keys) :held? :playing (the cell its voice plays, while it does)
   :learning? :problem :dim? :reactions (the names of the current vibe's
   cells that react to it) :effects-only?}, with :next (the next vibe's
   name) and :locked? for VIBE, and :on? for BLACKOUT. A pad lights while
   its role is held, whatever pressed it. Every pad is dim without vibes,
   and all but BLACKOUT during blackout."
  [context role]
  (let [blackout? (fx/sub-ctx context vibe-blackout?)]
    (cond-> {:role role
             :label (vibe-role-labels role)
             :bindings (fx/sub-ctx context vibe-role-bindings role)
             :held? (fx/sub-val context vibe-held? role)
             :playing (fx/sub-val context vibe-playing-cell role)
             :learning? (vibe-learning? context role)
             :problem (fx/sub-val context vibe-problem role)
             :dim? (or (not (fx/sub-val context vibes?))
                       (and blackout? (not= :blackout role)))
             :reactions (:reactions (fx/sub-ctx context vibe-pad-reactions role))
             :effects-only? (:effects-only? (fx/sub-ctx context vibe-pad-reactions role))}
      (= :vibe role) (assoc :next (some->> (fx/sub-ctx context vibe-next-id)
                                           (get (:library (fx/sub-ctx context vibe-config)))
                                           :name)
                            :locked? (fx/sub-val context vibe-locked?))
      (= :blackout role) (assoc :on? blackout?))))


;; The Vibes tab (views/tabs/vibes.clj): its list, editor, picker
;; (views/components/vibe_picker.clj), Controls panel
;; (views/components/vibe_controls.clj), checklist and lint. A cell of the
;; picker subscribes to its own memberships, its own cue and what is edited,
;; and each level of its subs keeps its value while the level under it
;; stays equal, so a click on one cell re-renders that cell only (03
;; invariant 6).

(defn vibe-edited-id
  "The vibe the Vibes tab edits (vibes.library/edited-id): the one selected,
   or the first."
  [context]
  (fx/sub-val context library/edited-id))

(defn vibe-edit-target
  "What the Vibes tab edits: {:vibe (vibe-edited-id) :slot (what a click on
   its picker fills, vibes.library/slots)}."
  [context]
  {:vibe (fx/sub-ctx context vibe-edited-id)
   :slot (fx/sub-val context get-in [:ui :vibes :slot] :hit)})

(defn vibe-editor
  "The vibe the Vibes tab edits, as the library has it, with :slot and
   :current? (it is the vibe that plays); nil without vibes."
  [context]
  (let [{:keys [vibe slot]} (fx/sub-ctx context vibe-edit-target)]
    (when-let [v (get-in (fx/sub-ctx context vibe-config) [:library vibe])]
      (assoc v :slot slot :current? (= vibe (fx/sub-ctx context vibe-current-id))))))

(defn vibe-list
  "The Vibes tab's list: vibe-strip's entries, with :selected? for the one
   edited."
  [context]
  (let [edited (fx/sub-ctx context vibe-edited-id)]
    (mapv #(assoc % :selected? (= edited (:id %))) (fx/sub-ctx context vibe-strip))))

(defn vibe-cell-index
  "Who names each cell of the cue grid (grid :cue) or the effects grid
   (:fx), and as what (vibes.library/cell-index). Follows the vibes only."
  [context grid]
  (library/cell-index (fx/sub-ctx context vibe-config) grid))

(defn- indexed-cell-vibes [context grid col row]
  (get (fx/sub-ctx context vibe-cell-index grid) [col row] []))

(defn cell-vibes
  "Who names the cell [col row] of grid, and as what: [{:vibe :color :role
   :pos}]. The same vector while the cell's own memberships stay as they
   are, whatever another cell's do."
  [context grid col row]
  (fx/sub-ctx context indexed-cell-vibes grid col row))

(defn map-warnings
  "What the map editor says of map id (routing.zone-maps/map-warnings): its
   empty lanes, the ones with no projector or that reach the audience, the
   zones the show uses that go nowhere past its lanes, its Past the lanes
   as a lane, the overrides to a group that's gone."
  [context id]
  (when-let [m (fx/sub-ctx context zone-map id)]
    (zone-maps/map-warnings m {:names (fx/sub-ctx context names-ctx)
                               :in-use (fx/sub-ctx context zones-in-use)
                               :reach (fx/sub-ctx context ref-reach)
                               :audience (fx/sub-ctx context vibe-audience-groups)})))

(defn- edited-allows-audience? [state]
  (boolean (:allow-audience? (library/vibe state (library/edited-id state)))))

(defn- cell-blocked [context col row]
  (let [groups (when-not (fx/sub-val context edited-allows-audience?)
                 (fx/sub-ctx context vibe-audience-groups))]
    (#{:timecode :crowd} (library/unplayable (fx/sub-ctx context vibe-audience-routing) [col row]
                                             (fx/sub-ctx context cue-cell-chain col row) groups))))

(defn vibe-cell-blocked
  "Why the vibe edited never plays the cue at [col row]: :timecode (it
   follows MIDI timecode) or :crowd (it can reach the audience, which the
   vibe doesn't allow); nil when it plays it, or the cell is empty."
  [context col row]
  (fx/sub-ctx context cell-blocked col row))

(defn- pick-state
  "A picker cell for what is edited ({:vibe :slot}), from the cell's
   memberships (cell-vibes)."
  [{:keys [vibe slot]} memberships]
  (let [mine (filterv #(= vibe (:vibe %)) memberships)
        in (some #(when (= slot (:role %)) %) mine)]
    {:in? (some? in)
     :pos (:pos in)
     :roles (into [] (comp (map :role) (remove #{slot})) mine)
     :others (into [] (comp (remove #(= vibe (:vibe %))) (map (juxt :vibe :color)) (distinct) (map second))
                   memberships)}))

(defn vibe-pick-cell
  "A cue cell of the Vibes tab's picker: {:in? (in the slot edited) :pos
   (its place in a HIT or ACCENT pool, from 1) :roles (its other roles in
   the vibe) :others (the colours of the other vibes it is in) :blocked
   (vibe-cell-blocked)}."
  [context col row]
  (assoc (pick-state (fx/sub-ctx context vibe-edit-target) (fx/sub-ctx context cell-vibes :cue col row))
         :blocked (fx/sub-ctx context vibe-cell-blocked col row)))

(defn- fx-blocked
  "Why the vibe edited never switches on the effect cell at [col row]: :crowd
   (it holds a zone pattern or Map cycle that can send pictures to the
   audience, which the vibe doesn't allow, zones plan Z5); nil otherwise."
  [context col row]
  (when-not (fx/sub-val context edited-allows-audience?)
    (when (library/audience-fx? (assoc (fx/sub-ctx context vibe-audience-routing)
                                       :chains {:effect-chains {[col row] (fx/sub-ctx context effect-cell-chain col row)}})
                                [col row]
                                (fx/sub-ctx context vibe-audience-groups))
      :crowd)))

(defn vibe-pick-fx
  "An effect cell of the Vibes tab's picker: {:in? :pos :roles :others
   :blocked}, as vibe-pick-cell's (:blocked :crowd, fx-blocked)."
  [context col row]
  (assoc (pick-state (fx/sub-ctx context vibe-edit-target) (fx/sub-ctx context cell-vibes :fx col row))
         :blocked (fx/sub-ctx context fx-blocked col row)))

(defn vibe-refused-text
  "What Perform says of an effect cell the vibe left off, because it can
   send pictures to the crowd (zones plan Z5, vibes.engine's :audience-fx
   problem): \"B3 (Zone pattern) can reach the crowd: tick Allow audience
   cells in this vibe\"; nil otherwise."
  [context]
  (let [{:keys [why cell]} (fx/sub-val context get-in [:vibe-runtime :problem])]
    (when (and (= :audience-fx why) cell)
      (let [[col row] cell
            kinds (set (map :effect-id (chains/flatten-chain (:items (fx/sub-ctx context effect-cell-chain col row)))))]
        (str (char (+ 65 row)) (inc col) (if (contains? kinds :zone-pattern) " (Zone pattern)" " (Map cycle)")
             " can reach the crowd: tick Allow audience cells in this vibe")))))

(defn vibe-pick-label
  "What a cue cell of the picker shows of its cue (cue-label-data: views/
   components/grid_cell.clj cell-label's keys, and :has-content?): not
   whether it plays, nor the grid's selection."
  [context col row]
  (fx/sub-ctx context cue-label-data col row))

(defn- pick-fx-label [context col row]
  (select-keys (fx/sub-ctx context effect-cell-display-data col row)
               [:name :first-effect-id :effect-count :effect-ids :has-content?]))

(defn vibe-pick-fx-label
  "What an effect cell of the picker shows of what it stores (grid_cell.clj
   effects-label's keys, and :has-content?): not whether it is on."
  [context col row]
  (fx/sub-ctx context pick-fx-label col row))

;; What the lint, the checklist and the Vibes tab's tap reactions read
;; (plans/2026-11-23-cljfx-reactivity/37@385b6bac): a vibe's slots and the cells
;; they name, not which cell is on, so an effect cell switched on or off
;; (by hand, or by a vibe as it plays) runs none of them again. One lint
;; serves the tab's badge and its rows. The tap reactions also follow the
;; modulator types as published (with-modulators, plan 17).

(defn- lint-vibe
  "What the lint reads of a vibe (vibes.library/lint): its id, name and
   :allow-audience?, and the cells its slots name."
  [vibe]
  (if (map? vibe)
    (cond-> (select-keys vibe [:id :name :allow-audience? :bed :fx])
      (contains? vibe :hit) (assoc :hit (select-keys (:hit vibe) [:cells]))
      (contains? vibe :accent) (assoc :accent (select-keys (:accent vibe) [:cells]))
      (contains? vibe :flash) (assoc :flash (select-keys (:flash vibe) [:cue :fx])))
    vibe))

(defn lint-vibes
  "The vibes as their lint, checklist and tap reactions read them: :order
   as it is, a repeat too, and every vibe of the library (lint-vibe), one
   :order leaves out too. Not a vibe's colour, energy or play options, nor
   the vibe settings."
  [context]
  (let [{:keys [order library]} (fx/sub-ctx context vibe-config)]
    {:order order
     :library (some-> library (update-vals lint-vibe))}))

(defn vibe-fx-content
  "The effects cell at [col row] as a vibe's lint and tap reactions read
   it: its chain without its live switch (:active?, its own, not a
   modulator's), nil without one. Switching the cell on or off leaves it
   equal."
  [context col row]
  (let [chain (fx/sub-ctx context effect-cell-chain col row)]
    (if (map? chain) (dissoc chain :active?) chain)))

(defn vibe-owned-chains
  "The chains of the cells the vibe with vibe-id names, as its lint and its
   own tap reactions (vibes.reactions/reactions :own?) read them:
   {:cue-chains {cell cue} (its pools', FLASH cue's and BED's,
   cue-cell-chain: an empty cell's reads as one without items)
   :effect-chains {cell chain} (its FX set's and FLASH effects',
   vibe-fx-content)}. Follows those cells alone: a cell it doesn't name,
   or one of its effect cells switched on or off, leaves it equal."
  [context vibe-id]
  (let [vibe (fx/sub-val context library/vibe vibe-id)
        cells (fn [slots] (into [] (comp (mapcat #(library/slot-cells vibe %)) (distinct)) slots))]
    {:cue-chains (slot-chains context (cells library/cue-slots))
     :effect-chains (into {} (map (fn [[col row :as cell]] [cell (fx/sub-ctx context vibe-fx-content col row)]))
                          (cells library/fx-slots))}))

(defn- lint-world
  "What the lint reads (vibes.library/lint), as a state: lint-vibes, the
   chains every vibe of the library names (vibe-owned-chains), the
   audience routing (vibe-audience-routing: the projectors, virtual
   projectors, rig, groups, zone maps, column and show defaults), the keys
   learned, the zones' labels, the manual map ([:zone-map :active]: the
   rows say what the map the show is on does, not one a switch waits for)
   and the modulator types its tap reactions follow (with-modulators). A
   cell switched on or off, a cell no vibe names, a cue that plays and the
   show clock's status leave it equal."
  [context]
  (let [vibes (fx/sub-ctx context lint-vibes)]
    (with-modulators context
      (-> (fx/sub-ctx context vibe-audience-routing)
          (update :config assoc
                  :vibes vibes
                  :input {:trigger-map (fx/sub-ctx context input-trigger-map)})
          (assoc :chains (reduce (fn [chains id] (merge-with merge chains (fx/sub-ctx context vibe-owned-chains id)))
                                 {:cue-chains {} :effect-chains {}}
                                 (keys (:library vibes)))
                 :zone-map {:active (fx/sub-val context get-in [:zone-map :active])}
                 :zones {:labels (fx/sub-ctx context zone-labels)})))))

(defn vibe-lint
  "What to fix before the show, worst first (vibes.library/lint of
   lint-world): the Vibes tab's rows, and the errors its badge counts
   (vibes-tab-label)."
  [context]
  (library/lint (fx/sub-ctx context lint-world)))

(defn- edited-reactions-world
  "What the tap reactions of the vibe the Vibes tab edits read: {:id :state
   (its lint-vibes entry and its vibe-owned-chains, as a state, with the
   modulator types: with-modulators)}."
  [context]
  (let [id (fx/sub-ctx context vibe-edited-id)]
    {:id id
     :state (with-modulators context
              {:config {:vibes {:library {id (get-in (fx/sub-ctx context lint-vibes) [:library id])}}}
               :chains (fx/sub-ctx context vibe-owned-chains id)})}))

(defn vibe-edited-reactions
  "The tap reactions of the vibe the Vibes tab edits, by role: its own cells
   (vibes.reactions/reactions :own?), as its lint counts them. Not the
   effects grid's cells that are on: those are the Perform pads'
   (vibe-reactions)."
  [context]
  (let [{:keys [id state]} (fx/sub-ctx context edited-reactions-world)]
    (reactions/reactions state id :own? true)))

(defn vibe-tap-hints
  "Why the Vibes tab's Tap reactions menus grey a zone reaction (vibe Phase
   8b, plans/2026-11-19-zones/11 §12.4): {kind hint} of each one whose
   places on this rig are fewer than two (vibes.reactions/zone-hint), {}
   while none is. Follows the projectors, the rig, the groups and the
   audience groups only."
  [context]
  (let [rig {:projectors (fx/sub-val context :projectors)
             :rig (fx/sub-val context :rig)
             :zone-groups (fx/sub-val context :zone-groups)}
        groups (fx/sub-ctx context vibe-audience-groups)]
    (into {}
          (keep (fn [{:keys [kind]}]
                  (when-let [hint (reactions/zone-hint rig groups kind)]
                    [kind hint])))
          reactions/templates)))

(defn- checklist-world
  "What the checklist reads (vibes.library/checklist), as a state:
   lint-vibes, the audience routing, the keys learned and the whole cue
   grid (Make cues counts a cue no vibe names). No effect cell."
  [context]
  (-> (fx/sub-ctx context vibe-audience-routing)
      (update :config assoc
              :vibes (fx/sub-ctx context lint-vibes)
              :input {:trigger-map (fx/sub-ctx context input-trigger-map)})
      (assoc :chains {:cue-chains (fx/sub-val context get-in [:chains :cue-chains])})))

(defn vibe-checklist
  "What is left to set up (vibes.library/checklist of checklist-world)."
  [context]
  (library/checklist (fx/sub-ctx context checklist-world)))

(defn vibe-control
  "A row of the Vibes tab's Controls panel: {:role :label :bindings
   (trigger-map keys) :learning?}."
  [context role]
  {:role role
   :label (vibe-role-labels role)
   :bindings (fx/sub-ctx context vibe-role-bindings role)
   :learning? (vibe-learning? context role)})

(defn- learn-all-attempt
  "The learn attempt of Learn all while it waits, or nil."
  [state]
  (let [attempt (learn-attempt/active-learn state)]
    (when (= :learn-all (:owner attempt))
      (select-keys attempt [:target-action :wizard]))))

(defn vibe-wizard
  "Learn all, while it waits for a key: {:role (the one learned now) :step
   (from 1) :of :refused (the role a key pressed for it is already)}; nil
   otherwise. All of it is its learn attempt's ([:ui :input-learn
   :active]); its Cancel names the attempt (learn-for-target)."
  [context]
  (when-let [{:keys [target-action wizard]} (fx/sub-val context learn-all-attempt)]
    (let [{:keys [queue done refused]} wizard]
      {:role (:role target-action) :step (inc (count done)) :of (+ (count queue) (count done)) :refused refused})))


;; The faders (plans/2026-11-18-vibe-mode/05@f4139d43): the Controls panel's fader
;; rows and buttons, and the Perform tab's meters. Where a fader is never
;; comes here: the meters draw it from the input store.

(def ^:private fader-labels {:slider-1 "INTENSITY" :slider-2 "MORPH"})

(def ^:private meter-labels {:slider-1 "Intensity" :slider-2 "Morph"})

(defn vibe-fader-bindings
  "The input store keys of the controls learned for the fader slot
   ([:config :input :macro-map]), in a stable order."
  [context slot]
  (->> (fx/sub-val context get-in [:config :input :macro-map])
       (keep (fn [[k s]] (when (= slot s) k)))
       (sort-by pr-str)
       vec))

(defn vibe-fader-control
  "A fader row of the Vibes tab's Controls panel: {:slot :label :bindings
   (input store keys) :learning?}."
  [context slot]
  {:slot slot
   :label (fader-labels slot)
   :bindings (fx/sub-ctx context vibe-fader-bindings slot)
   :learning? (learning? context {:type :macro :slot slot})})

(defn vibe-meter
  "A meter of the Perform tab: {:slot :label :wired?}, :wired? while
   something the vibe that plays plays follows the fader
   (vibes.faders/slot-wired?). It reads the effects grid (which cells are
   on counts) and the cues the vibe's slots name (slot-chains), not the
   rest of the cue grid (follow-up N9). Recomputed when those, the vibes or
   the vibe that plays change."
  [context slot]
  (let [{:keys [library]} (fx/sub-ctx context vibe-config)
        id (fx/sub-ctx context vibe-current-id)
        pool-cells (into [] (mapcat #(library/slot-cells (get library id) %)) library/cue-slots)
        state {:chains {:effect-chains (fx/sub-val context get-in [:chains :effect-chains])
                        :cue-chains (slot-chains context pool-cells)}
               :config {:vibes {:library library}}}]
    {:slot slot
     :label (meter-labels slot)
     :wired? (faders/slot-wired? state id slot)}))

(defn- fader-cells [state]
  {:chains {:effect-chains (get-in state [:chains :effect-chains])}
   :grid {:size (get-in state [:grid :size])}})

(defn vibe-fader-actions
  "What the Controls panel's fader buttons can do: {:master (the cell of
   the Master, or nil) :free? (an effect cell is free for one) :vibe (the
   vibe the tab edits, for Add Morph) :vibe-name}."
  [context]
  (let [cells (fx/sub-val context fader-cells)
        {:keys [id] vibe-name :name} (fx/sub-ctx context vibe-editor)]
    {:master (faders/master-at cells)
     :free? (some? (reactions/first-empty-effect-cell cells))
     :vibe id
     :vibe-name vibe-name}))


;; Safety (plans/2026-11-18-vibe-mode/07@f4139d43): the show lock, the NO OUTPUT
;; banner and the audience marks on the Perform tab, and the Vibes tab's
;; lint badge

(defn vibe-show-lock
  "The Perform tab's show lock (events/show_lock.clj): {:locked? :notice
   (what it refused last, \"Move Cell refused\"; nil)}."
  [context]
  {:locked? (true? (fx/sub-val context get-in [:ui :show-lock?]))
   :notice (fx/sub-val context get-in [:ui :show-lock-notice :text])})

(defn- vibe-played?
  "Has vibe mode played in this session (it resets with the document): a
   vibe made current, or HIT, ACCENT or FLASH pressed?"
  [state]
  (let [pulses (get-in state [:playback :pulses])]
    (boolean (or (get-in state [:vibe-runtime :current])
                 (:hit pulses) (:accent pulses) (:flash pulses)))))

(defn vibe-output-banner
  "The Perform tab's red banner, once vibe mode has played in this session
   and while nothing goes to the lasers, as the toolbar says
   (connection-status): \"NO OUTPUT: press Stream\" while not streaming,
   \"NO OUTPUT: no projectors enabled\" while streaming to none; nil
   otherwise. A press still plays, into nothing."
  [context]
  (when (fx/sub-val context vibe-played?)
    (case (:state (fx/sub-ctx context connection-status))
      (:stopped :stopping) "NO OUTPUT: press Stream"
      :idle "NO OUTPUT: no projectors enabled"
      nil)))

(defn vibe-audience?
  "Does the vibe that plays allow audience cells (V6: its picks may then
   reach the crowd)?"
  [context]
  (boolean (:allow-audience? (get (:library (fx/sub-ctx context vibe-config)) (fx/sub-ctx context vibe-current-id)))))

(defn vibe-pad-audience?
  "Can role's press start a cue that reaches the audience: the vibe that
   plays allows audience cells, and one its role may play is one
   (vibe-pad-cue-status): HIT's or ACCENT's pool, FLASH's cue."
  [context role]
  (:audience? (fx/sub-ctx context vibe-pad-cue-status role)))

(defn vibes-tab-label
  "The Vibes tab's label: \"Vibes\", and the lint's error count while it
   has errors (\"Vibes ⚠ 2\")."
  [context]
  (let [n (count (filter #(= :error (:level %)) (fx/sub-ctx context vibe-lint)))]
    (if (pos? n) (str "Vibes ⚠ " n) "Vibes")))


;; The Shows tab (plans/2026-11-25-timeline-shows@f4086ea1 01 §7)

(defn- show-title
  "Show id's title, its :name, or nil while it has none (blank is none)."
  [context id]
  (let [title (fx/sub-val context get-in [:chains :shows id :name])]
    (when-not (str/blank? title) title)))

(defn show-list-rows
  "The Shows tab's list, [{:id :title}], one row per show in the library:
   by title, case-insensitive, the untitled ones (:title nil) last, ties by
   the id's string. An edit inside a show doesn't change it."
  [context]
  (->> (fx/sub-ctx context show-ids)
       (map (fn [id] {:id id :title (fx/sub-ctx context show-title id)}))
       (sort-by (fn [{:keys [id title]}] [(nil? title) (some-> title str/lower-case) (str id)]))
       vec))



;; The Shows table (plans/2026-11-25-timeline-shows@f4086ea1 06 §4.4)

(defn show-rows
  "Every show's table row (timeline.shows/rows), in library order. No
   global BPM in them, so a tempo change keeps them."
  [context]
  (shows/rows (fx/sub-val context get-in [:chains :shows])))

(defn show-table-ui
  "The Shows tab header's values: {:query :scope :sort}."
  [context]
  {:query (or (fx/sub-val context get-in [:ui :shows :query]) "")
   :scope (or (fx/sub-val context get-in [:ui :shows :scope]) :all)
   :sort (or (fx/sub-val context get-in [:ui :shows :sort]) {:column :title :dir :asc})})

(defn show-selection
  "The ids of the selected shows, as a set (some may be filtered out)."
  [context]
  (or (fx/sub-val context get-in [:ui :shows :selected]) #{}))

(defn visible-show-rows
  "The rows the Shows table shows, filtered and in its order (timeline.shows
   filter-rows, sort-rows). It reads the global BPM only while sorting or
   searching by duration, where an unlocked show's duration follows it, so
   a tempo change re-runs nothing otherwise."
  [context]
  (let [{:keys [query scope] sort-spec :sort} (fx/sub-ctx context show-table-ui)
        global-bpm (when (or (= :duration scope) (= :duration-s (:column sort-spec)))
                     (fx/sub-ctx context bpm))]
    (-> (fx/sub-ctx context show-rows)
        (shows/filter-rows query scope global-bpm)
        (shows/sort-rows sort-spec global-bpm))))

(defn show-table-status
  "The Shows tab's counts: {:total :visible :on-tc :selected-visible
   :query-problem}. :on-tc counts the whole library, :selected-visible only
   the selected shows the filter keeps; :query-problem is
   timeline.shows/query-problem's (nil or :unparsed)."
  [context]
  (let [rows (fx/sub-ctx context show-rows)
        visible (fx/sub-ctx context visible-show-rows)
        selected (fx/sub-ctx context show-selection)
        {:keys [query scope]} (fx/sub-ctx context show-table-ui)]
    {:total (count rows)
     :visible (count visible)
     :on-tc (count (filter :timecode? rows))
     :selected-visible (count (filter #(contains? selected (:id %)) visible))
     :query-problem (shows/query-problem query scope)}))


;; Shows table: editing and row status (S3)

(defn show-editing
  "The Shows table's cell being edited: {:show-id :column :invalid?
   (:select? for a new show's title)}, without its draft, or nil. A
   keystroke leaves it as it was, so the table doesn't run again."
  [context]
  (some-> (fx/sub-val context get-in [:ui :shows :editing]) (dissoc :draft)))

(defn show-edit-draft
  "The edit field's text: what has been typed into the cell being edited."
  [context]
  (str (fx/sub-val context get-in [:ui :shows :editing :draft])))

(defn show-row-status
  "{show-id status} for the shows that play: :timecode while timecode
   drives one, else :manual (by hand, or a trigger's). Each ▶ cell reads
   it, not the rows, so playback never changes the table's items."
  [context]
  (reduce-kv (fn [acc k intent]
               (if-let [id (shows/key-show-id k)]
                 (assoc acc id (if (:chasing? intent) :timecode :manual))
                 acc))
             {}
             (fx/sub-val context ex/active-cues)))
;; Shows: timecode (S4)

(defn show-timecode-problem
  "Why show show-id can't follow timecode yet (timeline.shows/
   timecode-problem: {:reason :no-bpm}, {:reason :empty} or {:reason
   :overlap :with :range}), for the TC column's ⚠ and the inspector; nil
   when it can, when it already follows (TS-6 holds for it), or when there
   is no such show."
  [context show-id]
  (let [library (fx/sub-val context get-in [:chains :shows])]
    (when-not (= :mtc (get-in library [show-id :timeline/chase]))
      (shows/timecode-problem library show-id))))


;; Shows: sync and the CDJs (plans/2026-11-25-rekordbox-cdj-sync@639000ae R5, views)
;; What the Sync column, the inspector's Follow and Alignment rows and the
;; now-playing bar read of a show's sync and of the deck that drives. Each
;; reads its own show's keys, and the driving deck through djlink-driving,
;; so a deck update (≤ 4 Hz) or an edit to another show re-runs none of the
;; views that show something else.

(defn- driving-deck
  "{:player :show-id :playing?} of the deck that drives, or nil."
  [state]
  (let [{:keys [driving decks]} (get-in state [:backend :djlink])]
    (when (some? driving)
      (when-let [deck (get decks driving)]
        {:player driving :show-id (:show-id deck) :playing? (boolean (:playing? deck))}))))

(defn djlink-driving
  "The deck that drives the shows (djlink.decks/driving's choice) as
   {:player :show-id :playing?}, or nil. It keeps its value while the decks
   change otherwise."
  [context]
  (fx/sub-val context driving-deck))

(defn show-sync
  "What drives show id: nil (nothing: it plays by hand), :mtc or :djlink
   (its :timeline/chase)."
  [context id]
  (fx/sub-val context get-in [:chains :shows id :timeline/chase]))

(defn show-cdj-deck
  "The player of the deck that drives show id, while it is a CDJ show and
   that deck's track is its own; else nil."
  [context id]
  (let [{:keys [player show-id]} (fx/sub-ctx context djlink-driving)]
    (when (and (some? player) (= id show-id) (= :djlink (fx/sub-ctx context show-sync id)))
      player)))

(defn- locked-bpm [bpm]
  (when (and (number? bpm) (pos? bpm)) (double bpm)))

(defn show-cdj-problem
  "Why CDJ show id can't follow the CDJs: {:reason :no-track} without a
   :show/track, {:reason :no-bpm} without a locked tempo; nil when it can,
   or when it isn't a CDJ show."
  [context id]
  (when (= :djlink (fx/sub-ctx context show-sync id))
    (cond
      (empty? (fx/sub-val context get-in [:chains :shows id :show/track])) {:reason :no-track}
      (nil? (locked-bpm (fx/sub-val context get-in [:chains :shows id :timeline/tempo-bpm]))) {:reason :no-bpm}
      :else nil)))

(defn- has-show? [state id]
  (contains? (get-in state [:chains :shows]) id))

(defn show-alignment
  "Show id's alignment, for the inspector and the nudge buttons:
   {:anchor-ms (0 without one) :track {:title :artist} (nil without a
   :show/track) :bpm (its locked tempo, or nil)}. nil when there is no such
   show."
  [context id]
  (when (fx/sub-val context has-show? id)
    (let [track (fx/sub-val context get-in [:chains :shows id :show/track])
          anchor (fx/sub-val context get-in [:chains :shows id :show/anchor-ms])]
      {:anchor-ms (if (number? anchor) (double anchor) 0.0)
       :track (when (seq track) (select-keys track [:title :artist]))
       :bpm (locked-bpm (fx/sub-val context get-in [:chains :shows id :timeline/tempo-bpm]))})))


;; Shows: now playing (S5)
;; The now-playing bar and the status bar's Playing line
;; (plans/2026-11-25-timeline-shows@f4086ea1 07 §4.7). No positions: the bar draws
;; those from the show clock's tick itself (views/components/now_playing.clj).

(defn- show-play-state
  "How show id plays, from its intent: nil (none), :chasing (timecode
   drives it), :paused or :playing. A seek or a new run leaves it equal."
  [state id]
  (when-let [intent (get (ex/active-cues state) (shows/play-key id))]
    (cond (:chasing? intent) :chasing
          (:paused? intent) :paused
          :else :playing)))

(defn- first-chased-show
  "The first show (in shows/key-order) timecode drives, by its id, or nil."
  [state]
  (->> (ex/active-cues state)
       (keep (fn [[k intent]] (when (and (shows/play-key? k) (:chasing? intent)) k)))
       (sort shows/key-order)
       first
       shows/key-show-id))

(defn- now-playing-show
  "What the bar shows of show id: its title (\"Untitled\" without one),
   artist, length in beats, tempo (locked, else the global BPM, :approx?),
   timecode start and rate, and whether it loops. nil when it isn't there."
  [context id]
  (when-let [show (fx/sub-ctx context show-cue id)]
    (let [locked (:timeline/tempo-bpm show)
          locked (when (and (number? locked) (pos? locked)) (double locked))
          global (fx/sub-ctx context bpm)
          artist (get-in show [:show/info :artist])
          start (:timeline/tc-start show)]
      {:show-id id
       :title (or (fx/sub-ctx context show-title id) "Untitled")
       :artist (when (and (string? artist) (not (str/blank? artist))) artist)
       :length (max 0.0 (double (or (model/effective-length show) 0.0)))
       :bpm (or locked (if (and (number? global) (pos? global)) (double global) 120.0))
       :approx? (nil? locked)
       :tc-start (if (number? start) (double start) 0.0)
       :fps (tc/cue-fps show)
       :loop? (boolean (get-in show [:loop :enabled?]))})))

(defn now-playing
  "The show the now-playing bar shows, in this order of choice: the show
   played by hand ([:ui :shows :manual]) while it has an intent (:source
   :manual); else the CDJ show the driving deck plays (:source :djlink,
   :deck its player), with an intent or not (before its beat 0); else the
   first show a chase drives (:source :timecode, or :djlink for a CDJ show,
   with :deck while the driving deck plays it); else the one played by
   hand, stopped or ended (:source :manual :state :stopped); else nil. As
   now-playing-show's map, with :source, :state (:playing, :paused or
   :stopped) and :held? (it has an intent while Stop holds the output). It
   changes when a show starts, pauses or stops, a chase marker comes or
   goes, the driving deck changes, the show is edited, or Stop holds or
   Play resumes; never with its position."
  [context]
  (let [manual (fx/sub-val context get-in [:ui :shows :manual])
        manual-state (when (some? manual) (fx/sub-val context show-play-state manual))
        chased (fx/sub-val context first-chased-show)
        driving (:show-id (fx/sub-ctx context djlink-driving))
        cdj-driven (when (some? driving) (when (fx/sub-ctx context show-cdj-deck driving) driving))
        held? (not (fx/sub-ctx context playing?))
        with (fn [id source state]
               (when-let [show (fx/sub-ctx context now-playing-show id)]
                 (cond-> (assoc show :source source :state state
                                :held? (and held? (not= :stopped state)))
                   (= :djlink source) (assoc :deck (fx/sub-ctx context show-cdj-deck id)))))]
    (or (when (#{:playing :paused} manual-state) (with manual :manual manual-state))
        (when (some? cdj-driven) (with cdj-driven :djlink :playing))
        (when (some? chased)
          (with chased (if (= :djlink (fx/sub-ctx context show-sync chased)) :djlink :timecode) :playing))
        (when (some? manual) (with manual :manual :stopped)))))

(defn playing-shows
  "The shows that play, [{:show-id :title}] (\"Untitled\" without one), in
   shows/key-order: by hand, by a trigger or by timecode. None while Stop
   holds them, as playing-cues."
  [context]
  (if (fx/sub-ctx context playing?)
    (->> (fx/sub-ctx context active-cue-cells)
         (filter shows/play-key?)
         (sort shows/key-order)
         (keep (fn [k]
                 (let [id (shows/key-show-id k)]
                   (when (some? (fx/sub-ctx context show-cue id))
                     {:show-id id :title (or (fx/sub-ctx context show-title id) "Untitled")}))))
         vec)
    []))
