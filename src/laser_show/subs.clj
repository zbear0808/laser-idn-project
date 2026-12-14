(ns laser-show.subs
  "The UI's derived state, read through cljfx's context: fx/sub-val for a
   cheap lookup, fx/sub-ctx for a memoized, dependency-tracked value composed
   from others. Pure fns over raw state live in laser-show.state.extractors.
   See docs/CLJFX_STATE_MANAGEMENT.md."
  (:require [cljfx.api :as fx]
            [clojure.string :as str]
            [laser-show.animation.cue-timing :as cue-timing]
            [laser-show.common.build-info :as build-info]
            [laser-show.common.util :as u]
            [laser-show.state.clipboard :as clipboard]
            [laser-show.state.extractors :as ex]
            [laser-show.state.grid :as grid]
            [laser-show.vibes.faders :as faders]
            [laser-show.vibes.library :as library]
            [laser-show.vibes.reactions :as reactions]
            [laser-show.vibes.rotation :as rotation]
            [laser-show.css.core :as css]
            [laser-show.animation.chain-paths :as chain-paths]
            [laser-show.animation.cue-chains :as cue-chains]
            [laser-show.animation.chains :as chains]
            [laser-show.animation.ilda :as ilda]
            [laser-show.animation.presets :as presets]
            [laser-show.animation.safety :as safety]
            [laser-show.djlink.decks :as decks]
            [laser-show.input.learn-attempt :as learn-attempt]
            [laser-show.input.status :as input-status]
            [laser-show.output.driver :as driver]
            [laser-show.rekordbox.apply :as rk-apply]
            [laser-show.routing.rig :as rig]
            [laser-show.routing.rig-check :as rig-check]
            [laser-show.routing.step-grid :as step-grid]
            [laser-show.routing.targets :as targets]
            [laser-show.routing.zone-patterns :as zone-patterns]
            [laser-show.timeline.automation :as automation]
            [laser-show.timeline.editor-defaults :as editor-defaults]
            [laser-show.timeline.layout :as layout]
            [laser-show.timeline.shows :as shows]
            [laser-show.timeline.model :as model]
            [laser-show.timeline.recording :as recording]
            [laser-show.timeline.timecode :as tc]
            [laser-show.dev-config :as dev-config]))

(defn bpm [context]
  (fx/sub-val context ex/bpm))

(defn playing? [context]
  (fx/sub-val context ex/playing?))

(defn grid-size [context]
  (fx/sub-val context ex/grid-size))

(defn- selected-grid-cell
  [context]
  (fx/sub-val context get-in [:grid :selected-cell]))

(defn- selected-effects-cell
  [context]
  (fx/sub-val context get-in [:effects :selected-cell]))

(defn active-tab [context]
  (fx/sub-val context ex/active-tab))

(defn- clipboard [context]
  (fx/sub-val context ex/clipboard))

(defn can-paste?
  "Is a Paste into target (:cue-chain-items, :item-effects, :cue-chain,
   :effects-cell, :step-grid) on? When the clip fits it (clipboard/accepts?),
   and while nothing is copied yet (the paste then reads the OS clipboard)."
  [context target]
  (let [clip (fx/sub-ctx context clipboard)]
    (or (nil? clip) (clipboard/accepts? clip target))))

(defn notice
  "The status bar's notice, {:id :text :level}, or nil."
  [context]
  (fx/sub-val context get-in [:ui :notice]))

(defn project-dirty? [context]
  (fx/sub-val context ex/project-dirty?))

(defn can-undo?
  [context]
  (boolean (seq (fx/sub-val context get-in [:history :undo-stack]))))

(defn can-redo?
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

(defn global-trigger-mode
  "The global trigger mode: :default (each cue's own), :toggle or
   :retrigger (every cue)."
  [context]
  (fx/sub-val context get-in [:config :cue :trigger-mode]))

(defn document-id
  "The open show's identity ([:project :document-id]), which a control that
   starts work for the show (a learn) sends with its event."
  [context]
  (fx/sub-val context get-in [:project :document-id]))

(defn- binding-learn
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
  [context target]
  (some? (fx/sub-ctx context learn-for-target target)))

(defn- cell-selected?
  [context action-type col row]
  (= [col row] (case action-type
                 :trigger-cue (fx/sub-ctx context selected-grid-cell)
                 :trigger-effect (fx/sub-ctx context selected-effects-cell))))

(defn- ilda-files-of [cue-chains shows]
  (->> (ilda/files-in [(map :items (vals cue-chains)) (map :items (vals shows))])
       vals
       (sort-by (juxt (comp str :name) :sha))
       vec))

(defn ilda-files-in-use
  "The ILDA files the grid's cues and the shows' clips play (ilda/files-in),
   by name: [{:sha :name :frames} …], the preset bank's ILDA tab."
  [context]
  (ilda-files-of (fx/sub-val context get-in [:chains :cue-chains])
                 (fx/sub-val context get-in [:chains :shows])))

(defn cue-key-at
  "The key of the cue at [col row] ([:cue id], state.grid), or nil when the
   slot is empty."
  [context col row]
  (fx/sub-val context grid/key-at :cues [col row]))

(defn key-slot
  "The slot [col row] the cue or effect key k sits at, or nil."
  [context k]
  (fx/sub-val context grid/slot-of k))

(defn cell-target
  "The learn target of the cell at [col row] for action-type
   (learn-attempt/cell-target): the cue's key, or the slot while it is
   empty."
  [context action-type col row]
  (fx/sub-val context learn-attempt/cell-target action-type col row))

(defn cue-chain-of
  "The cue key k names, or {:items []} when there is none."
  [context k]
  (if-let [p (grid/path k)]
    (fx/sub-val context get-in p {:items []})
    {:items []}))

(defn cue-cell-chain
  "Cue chain stored at [col row], or {:items []} when the cell is empty.
   Only depends on this cell's entry, not the whole :chains domain."
  [context col row]
  (fx/sub-ctx context cue-chain-of (fx/sub-ctx context cue-key-at col row)))

(defn- cue-cells
  [context]
  (into #{} (map grid/cue-key) (keys (fx/sub-val context get-in [:chains :cue-chains]))))

(defn- show-ids
  [context]
  (set (keys (fx/sub-val context get-in [:chains :shows]))))

(defn show-cue
  "The show id (a timeline cue map), or nil when the library has no such
   show: the timeline editor's, which tells a show that went from an empty
   one by it."
  [context id]
  (fx/sub-val context get-in (shows/show-path id)))

(defn timeline-ui
  "Timeline editor view state for show show-id ({:selection :cursor-beat}),
   with defaults."
  [context show-id]
  (editor-defaults/view (fx/sub-val context get-in [:ui :timeline-editor show-id])))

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
  "The recording session for the Record button and readouts: {:state
   :recording|:stopping :session-id :show-id :name :count-in-at}, or nil.
   :count-in-at is the global beat a Record from a stop starts its show on."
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
  (merge recording/default-settings (fx/sub-val context get-in [:recording :settings])))

(defn- unguarded-recorded-clips
  [items]
  (filterv #(and (= :group (:type %)) (false? (get-in % [:recorded :allow-audience?]))) items))

(def ^:private audience-keys
  [:projectors :virtual-projectors :zone-groups :rig :grid :config])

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
              (keep #(when (library/audience-cue? state (get-in % [:recorded :cell]) {:items [%]} groups) (:id %)))
              clips)))))

(defn automated-params
  "#{[effect-id key]} show show-id automates (timeline.automation/
   automated-keys): the dots of the device cards' Automate menus."
  [context show-id]
  (automation/automated-keys (fx/sub-val context get-in [:chains :shows show-id :items])))

(defn overridden-params
  "#{[effect-id key]} show show-id has overridden by hand (C-4.3,
   timeline.automation/off-keys): what Re-Enable Automation turns back on."
  [context show-id]
  (automation/off-keys (fx/sub-ctx context show-cue show-id)))

(defn param-automation
  "How show-id's automation drives param k of effect effect-id: :on, :off
   (overridden by a hand edit, timeline.automation/off-keys), or nil."
  [context show-id effect-id k]
  (when (contains? (fx/sub-ctx context automated-params show-id) [effect-id k])
    (if (contains? (fx/sub-ctx context overridden-params show-id) [effect-id k]) :off :on)))

(defn param-automation-readout
  "What a card's readout of param k of effect-id in show-id draws from:
   {:cue :playing :play-key}, :playing the show's items that drive it
   (timeline.automation/driving). Recomputed when the show or audition changes."
  [context show-id effect-id k]
  (let [cue (fx/sub-ctx context show-cue show-id)
        audition (fx/sub-val context get-in [:ui :timeline-editor show-id :audition])]
    {:cue cue
     :playing (automation/driving (model/playing-items cue {:audition audition}) effect-id k)
     :play-key (shows/play-key show-id)}))

(defn clip-row-shown?
  "Does the editor show a row for top-level clip clip-id of show show-id
   (timeline.layout/clip-shown?): its Automate items are disabled while it
   is hidden. Worked out again only when the show changes."
  [context show-id clip-id]
  (let [show (fx/sub-ctx context show-cue show-id)]
    (boolean (when-let [clip (u/seek #(= clip-id (:id %)) (:items show))]
               (layout/clip-shown? (:tracks show) clip)))))

(defn recorded-audience-clips
  "The ids of show-id's recorded voice clips whose vibe didn't allow the
   audience but which reach it now (Q-R9): the editor marks them. #{} at once
   without such a clip."
  [context show-id]
  (let [items (fx/sub-val context get-in [:chains :shows show-id :items])]
    (if (empty? (unguarded-recorded-clips items))
      #{}
      (audience-clip-ids (audience-slice context) items))))

(defn timecode-status
  "Incoming timecode for the UI: {:source (:mtc | :ltc | :artnet) :state
   (:running | :freewheel | :stopped) :fps :text :level}. From the show
   clock's status, at most 10 times a second."
  [context]
  (select-keys (fx/sub-val context get-in [:backend :timecode]) [:source :state :fps :text :level]))

(def ^:private timecode-source-words
  {:mtc ["MTC" "MIDI timecode"] :ltc ["LTC" "LTC"] :artnet ["Art-Net" "Art-Net timecode"]})

(defn timecode-chip
  "The timecode chip (Shows tab, timeline editor): {:state :text :tooltip},
   its text the source's short name and the timecode (— when stopped), its
   tooltip what the source is doing."
  [context]
  (let [{:keys [source state text]} (fx/sub-ctx context timecode-status)
        [short-name long-name] (timecode-source-words source)]
    {:state state
     :text (str short-name " " (if (= :stopped state) "—" text))
     :tooltip (case state
                :running (str "Following " long-name " (Settings → Timecode)")
                :freewheel (str long-name " dropped out: carrying on at the last speed")
                (str "No " long-name " coming in (Settings → Timecode)"))}))

(defn timecode-config
  "[:config :timecode]: the source, offset, freewheel, LTC input and
   channel, and MTC input Settings shows; the LTC device a name or nil,
   and its channel as input.status/ltc-channel reads it (a bad one is 0)."
  [context]
  (let [config (fx/sub-val context get-in [:config :timecode])
        {:keys [device channel]} (:ltc config)]
    (assoc config :ltc {:device (when (string? device) device) :channel (input-status/ltc-channel channel)})))

(defn ltc-devices
  "The LTC audio input's status, [:backend :input :ltc]: {:devices
   [{:name :channels}] :open {:device :channel} :error}."
  [context]
  (select-keys (fx/sub-val context get-in [:backend :input :ltc]) [:devices :open :error]))

(defn midi-input-names
  "The MIDI inputs listed and connected, by name, sorted."
  [context]
  (let [{:keys [available-devices connected-devices]} (fx/sub-val context get-in [:backend :input :midi])]
    (vec (sort (distinct (concat available-devices connected-devices))))))

(defn midi-clock-settings
  "The MIDI Clock card: the [:config :midi] switches, MMC device ID and
   clock input, and the incoming clock {:state :bpm :command}."
  [context]
  {:switches (select-keys (fx/sub-val context get-in [:config :midi]) [:clock-follow? :clock-transport? :mmc? :mmc-device-id :clock-input])
   :clock (select-keys (fx/sub-val context get-in [:backend :input :midi :clock]) [:state :bpm :command])})

(defn- active-cue? [state cell]
  (contains? (ex/active-cues state) cell))

(defn- cue-cell-active?
  [context col row]
  (if-let [k (fx/sub-ctx context cue-key-at col row)]
    (fx/sub-val context active-cue? k)
    false))

(defn cell-display-data
  "The grid cell [col row] as it draws: {:col :row :name :cue-chain
   :preset-count :first-preset-id :active? :selected? :timeline? :has-content?},
   the content keys cue-chains/grid-content's (the rule a press follows)."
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
  "How many cues Stop holds: Stop leaves the cues' intents (Play resumes
   them). 0 while playing, or with no cue in play."
  [context]
  (fx/sub-val context held-count))

(defn output-held?
  "True while Stop holds cues (held-cue-count above 0): the output is blacked
   out, and the held cues' cells and the toolbar say so."
  [context]
  (pos? (fx/sub-ctx context held-cue-count)))

(defn- cues-held-text [n]
  (str n (if (= 1 n) " cue" " cues") " held"))

(defn dark-status
  "What keeps the show dark, for the toolbar's chip and Perform's banner: {:state
   (:blackout or :stopped) :held n :chip :tooltip :line}; nil while the show plays and
   BLACKOUT is off, or while it is stopped with nothing held."
  [context]
  (let [blackout? (true? (fx/sub-val context get-in [:vibe-runtime :blackout?]))
        held (fx/sub-ctx context held-cue-count)]
    (cond
      blackout?
      {:state :blackout :held held
       :chip (str "BLACKOUT · " (cues-held-text held))
       :tooltip "Nothing lights until BLACKOUT is held for 1 s. Then these come back."
       :line (if (zero? held)
               "BLACKOUT · hold BLACKOUT 1 s to bring the light back"
               (str "BLACKOUT · " (cues-held-text held) " · hold BLACKOUT 1 s to bring them back"))}

      (pos? held)
      (let [chip (str "STOPPED · " (cues-held-text held))]
        {:state :stopped :held held :chip chip :line chip
         :tooltip "▶ or Space brings them back. A cue you start now plays on its own, and these are let go."}))))

(defn blackout-control
  "The toolbar's BLACKOUT button: {:on? :held-at}, :held-at the ms the hold that
   brings the light back began, nil while none is down."
  [context]
  {:on? (true? (fx/sub-val context get-in [:vibe-runtime :blackout?]))
   :held-at (fx/sub-val context get-in [:vibe-runtime :held :blackout :at])})

(defn cue-label-data
  "The label of the cue at [col row]: cue-chains/grid-content's {:first-preset-id
   :first-label :preset-count :timeline? :has-content?} with :name. Only that
   cell's chain: not whether it plays, nor the selection."
  [context col row]
  (let [cue (fx/sub-ctx context cue-cell-chain col row)]
    (assoc (cue-chains/grid-content cue) :name (:name cue))))

(defn- active-cue-cells
  [context]
  (set (keys (fx/sub-val context ex/active-cues))))

(defn- cue-cells-in-grid-order
  [context]
  (->> (fx/sub-ctx context active-cue-cells)
       (keep #(fx/sub-ctx context key-slot %))
       (sort-by (fn [[col row]] [row col]))
       vec))

(defn playing-cues
  "The grid cues that play (not shows), in grid order, each as its label
   (cue-label-data) with :col :row. None while Stop holds them."
  [context]
  (if (fx/sub-ctx context playing?)
    (mapv (fn [[col row]]
            (-> (fx/sub-ctx context cue-label-data col row)
                (select-keys [:name :first-preset-id :first-label :preset-count :timeline?])
                (assoc :col col :row row)))
          (fx/sub-ctx context cue-cells-in-grid-order))
    []))

(defn fx-key-at
  "The key of the effect cell at [col row] ([:fx id], state.grid), or nil
   when the slot is empty."
  [context col row]
  (fx/sub-val context grid/key-at :effects [col row]))

(defn fx-chain-of
  "The effect cell key k names, or nil when there is none."
  [context k]
  (when-let [p (grid/path k)]
    (fx/sub-val context get-in p)))

(defn effect-cell-chain
  "Effect chain stored at [col row], or nil when the cell is empty.
   Only depends on this cell's entry, not the whole :chains domain."
  [context col row]
  (fx/sub-ctx context fx-chain-of (fx/sub-ctx context fx-key-at col row)))

(defn- effect-cell-items
  [context col row]
  (when-let [p (grid/path (fx/sub-ctx context fx-key-at col row) :items)]
    (fx/sub-val context get-in p)))

(defn stored-effect-cell
  "What the effects cell at [col row] stores, on or off
   (chains/stored-effect-content of its saved :items): {:has-content?
   :leaves}. Only depends on that cell's items."
  [context col row]
  (chains/stored-effect-content (fx/sub-ctx context effect-cell-items col row)))

(defn- effect-cells
  [context]
  (set (keys (fx/sub-val context get-in [:grid :effects]))))

(defn- effect-cell-stores
  [context col row]
  (let [leaves (:leaves (fx/sub-ctx context stored-effect-cell col row))
        ids (into #{} (map :effect-id) leaves)]
    {:effect? (boolean (and (seq leaves)
                            (not (and (= 1 (count leaves))
                                      (faders/master-only?
                                       {:items (fx/sub-ctx context effect-cell-items col row)})))))
     :zone-pattern? (contains? ids :zone-pattern)}))

(defn- some-effect-cell?
  [context k]
  (boolean (some (fn [[col row]] (k (fx/sub-ctx context effect-cell-stores col row)))
                 (fx/sub-ctx context effect-cells))))

(defn effect-cell-display-data
  "The effects cell [col row] as it draws: {:col :row :name :effect-count
   :first-effect-id :effect-ids :active? :selected? :has-effects? :has-content?
   :display-text}. A cell without content is empty: New fills it, no drag."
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
  "True while no effects cell stores an effect, on or off, a Master alone
   (vibes.faders/master-only?) not counting, so a new project's grid still
   shows the Effects tab's hint."
  [context]
  (not (some-effect-cell? context :effect?)))

(defn effect-descriptors
  "{id descriptor} of every registered effect, its definition without its
   functions, as :registries/published last put them in [:backend
   :registries :effects]: at start and after a code reload."
  [context]
  (fx/sub-val context get-in [:backend :registries :effects]))

(defn modulator-descriptors
  "{type descriptor} of every registered modulator type, without its
   evaluator, as :registries/published last put them in [:backend
   :registries :modulators]."
  [context]
  (fx/sub-val context get-in [:backend :registries :modulators]))

(defn effect-descriptor
  "effect-id's descriptor (its name, parameters, hints), nil for an id no
   effect has; a re-registered effect renders again once published."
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
  [scope d]
  (let [s (:scope d)]
    (or (nil? s) (contains? s scope))))

(defn effect-bank-categories
  "What an effect bank of scope (:item or :global) offers, {category
   [descriptor …]}; every effect in each of its categories but :calibration
   (projector-only)."
  [context scope]
  (reduce (fn [acc d]
            (let [cat (:category d)]
              (reduce #(update %1 %2 (fnil conj []) d) acc (disj (if (set? cat) cat #{cat}) :calibration))))
          {}
          (filter #(offered? scope %) (vals (fx/sub-ctx context effect-descriptors)))))

(defn project-status
  "The project's status: {:has-project? :file :dirty? :last-saved :title},
   :title the window's."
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
  "What the fit guard made of projector-id's frames, for its card: {:load
   {:points-in :points :budget :min-fps … :regions} :low? bool}, or nil while
   it isn't streaming one (output-runtime/status)."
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
                    :name (rig/display-name (get projectors id) id)
                    :fps (:guard-fps load)
                    :min-fps (:min-fps load)
                    :reduced-pct (:reduced-pct load)})))
         (sort-by (juxt :fps (comp str :id)))
         vec)))

(defn- item-name
  [chain id]
  (when-let [item (u/seek #(= id (:id %)) (:items chain))]
    (let [n (:name item)]
      (cond
        (and (string? n) (not (str/blank? n))) n
        (:preset-id item) (or (presets/item-name item) (name (:preset-id item)))
        :else "Group"))))

(defn key-cue-warning
  "The warning of the cue under play key k while it is too heavy for a
   laser (routing.compose/cue-warnings): {:projector :points :fps :min-fps
   :scan-rate :item :decimate :laser :item-name}, or nil."
  [context k]
  (when-let [w (fx/sub-val context get-in [:backend :streaming :cue-warnings k])]
    (let [chain (fx/sub-val context get-in (shows/cue-path k))
          item (when-let [id (get-in w [:item :id])] (item-name chain id))]
      (cond-> (assoc w :laser (rig/display-name (get (fx/sub-val context :projectors) (:projector w)) (:projector w)))
        item (assoc :item-name item)))))

(defn cue-warning
  "The warning of the grid cue at col, row (key-cue-warning)."
  [context col row]
  (when-let [k (fx/sub-ctx context cue-key-at col row)]
    (fx/sub-ctx context key-cue-warning k)))

(defn connection-status-of
  "The toolbar's streaming status: {:running? :state :status-text :retiring?
   :errors}, :state :stopped :stopping :starting :mixed :streaming :error or
   :idle. Only a :streaming report counts as streaming."
  [running? {:keys [engines wanted pending? projectors] :as status} names]
  (let [wanted (or wanted 0)
        {streaming :streaming starting :starting :or {streaming 0 starting 0}}
        (frequencies (map :state (vals projectors)))
        errors (if running?
                 (vec (for [[id {:keys [state error]}] (sort-by key projectors)
                            :when (= :error state)]
                        (str (rig/display-name (get names id) id) ": " error)))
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

(defn connection-status
  "Streaming status for the toolbar (connection-status-of): from
   [:backend :streaming :running?], streaming-status and the rig's
   projectors."
  [context]
  (connection-status-of (boolean (fx/sub-val context get-in [:backend :streaming :running?]))
                        (fx/sub-ctx context streaming-status)
                        (fx/sub-val context :projectors)))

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

(defn rekordbox-import
  "The import dialog's state: :source :reading? :error :library
   :playlist-id :rows :timecode."
  [context]
  (fx/sub-ctx context dialog-data :rekordbox-import))

(defn rekordbox-import-playlists
  "The library's playlist tree flattened, each {:id :name :depth :folder?
   :count :selected?}, then the histories under one \"History\" heading. [] before
   a library is read."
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
    (u/concatv (walk (:playlists library) 0)
               (when (seq histories)
                 (cons {:id ::history :name "History" :depth 0 :folder? true :heading? true}
                       (map #(entry [:history (:id %)] % 1) histories))))))

(defn- rekordbox-import-preview
  [context]
  (let [{:keys [rows timecode]} (fx/sub-ctx context rekordbox-import)]
    (rk-apply/preview (fx/sub-val context get-in [:chains :shows]) rows timecode)))

(def ^:private match-by-text
  {:signature "Matched by signature" :isrc "Matched by ISRC" :master-id "Matched by library ID"
   :name+duration "Matched by name"})

(defn- import-status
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
  (some->> (cue-timing/tempo bpm) (format "%.2f")))

(defn- import-length-text [ms]
  (when-let [ms (cue-timing/positive ms)]
    (let [s (long (Math/round (/ (double ms) 1000.0)))]
      (format "%d:%02d" (quot s 60) (rem s 60)))))

(defn- import-sync
  [prow {:keys [scheme fps]} {:keys [assignments refused followers]}]
  (let [k (get-in prow [:choice :show-id])
        reason (some #(when (= (:index prow) (:index %)) (:reason %)) refused)]
    (cond
      reason {:text reason :refused? true}
      (nil? k) {:text "—"}
      (= :djlink scheme) {:text (if (some #{k} followers) "CDJ" "—")}
      (contains? assignments k) {:text (tc/format-tc (tc/seconds->tc (get assignments k) fps))}
      :else {:text "—"})))

(defn rekordbox-import-rows
  "One row per track of the picked playlist: {:index :number :title :artist
   :bpm :length :options :selected :status :tempo :sync}. :tempo when the show's
   locked tempo isn't the track's (RK-6)."
  [context]
  (let [{:keys [rows timecode]} (fx/sub-ctx context rekordbox-import)
        library (fx/sub-val context get-in [:chains :shows])
        preview (fx/sub-ctx context rekordbox-import-preview)
        prows (u/map-into :index (:rows preview))]
    (mapv (fn [{:keys [index track choice] :as row}]
            (let [options (import-options row rows library)
                  k (when (map? choice) (:show-id choice))]
              {:index index
               :number (inc index)
               :title (or (:title track) shows/untitled)
               :artist (:artist track)
               :bpm (import-bpm-text (:bpm track))
               :length (import-length-text (:duration-ms track))
               :options options
               :selected (u/seek #(= choice (:choice %)) options)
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

(defn preview-grid-layout
  "[cols rows]."
  [context]
  (get-in (fx/sub-val context :config) [:preview :grid-layout]))

(defn- preview-grid-cells
  [context]
  (get-in (fx/sub-val context :config) [:preview :grid-cells]))

(defn preview-cell-config
  "A grid cell's config by index: {:target ref} (nil: the master view)."
  [context cell-index]
  {:target (:target (get (fx/sub-ctx context preview-grid-cells) cell-index))})

(defn preview-show-labels?
  "Get whether to show zone labels on preview cells."
  [context]
  (get-in (fx/sub-val context :config) [:preview :show-labels?]))

(defn preview-zone-selector-open
  "Get the cell index whose zone selector popup is open, or nil if none."
  [context]
  (fx/sub-val context get-in [:ui :preview-zone-selector-open]))

(defn projectors-list
  "Get list of configured projectors as [{:id :proj-1 :name ...} ...].
   Sorted by service-id (projectors with no service-id or 0 first).
   Depends on: projectors domain (which IS the map of projector-id -> config)"
  [context]
  (let [items (fx/sub-val context :projectors)]
    (->> items
         (mapv (fn [[id config]] (assoc config :id id)))
         (sort-by (fn [proj] [(rig/output-number (:service-id proj))])))))

(defn- active-projector-id
  [context]
  (:active-projector (fx/sub-val context :projector-ui)))

(defn active-projector
  "The selected projector's config with its :id; nil when none is selected
   or the id has no projector (an undo took it away)."
  [context]
  (let [active-id (:active-projector (fx/sub-val context :projector-ui))
        projector (when active-id (get (fx/sub-val context :projectors) active-id))]
    (when projector
      (assoc projector :id active-id))))

(defn- discovered-devices
  [context]
  (:discovered-devices (fx/sub-val context :projector-ui) []))

(defn projector-scanning?
  "Check if a device scan is in progress.
   Depends on: projector-ui domain"
  [context]
  (:scanning? (fx/sub-val context :projector-ui) false))

(defn- driver-descriptors
  [context]
  (fx/sub-val context get-in [:backend :output :drivers]))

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
  "The Add Projector form as typed: {:driver :descriptor :fields :inputs
   :config :errors :can-add? :default-name}, :errors driver/coerce-config's,
   :can-add? a host for IDN, no field error for another driver."
  [context]
  (let [{:keys [driver-config host] :as data} (fx/sub-ctx context dialog-data :add-projector-manual)
        id (rig/driver-id data)]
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
  "projector-id's output driver as its settings show it: {:driver :idn?
   :installed? :name :fields :config :summary}, :config driver/stored-config's;
   nil for an unknown projector."
  [context projector-id]
  (when-let [p (fx/sub-val context get-in [:projectors projector-id])]
    (let [id (rig/driver-id p)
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
  "A driver's :driver-info as one line: its plain entries, by key, joined
   by \" · \" (\"buffer-ms 40 · scan-rate 30303\"); nil when none."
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
  [source]
  (-> (str source)
      (str/replace #"!/laser-show-addon\.edn$" "")
      (str/split #"[/\\]")
      last))

(defn- addon-title
  [{:keys [id name version]} fallback]
  (str/join " " (remove str/blank? [(or name (some-> id str) fallback) version])))

(defn addon-rows
  "Settings → Add-ons: a row per add-on the loader tried, in its order:
   {:title :state :state-text :drivers :file}."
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
          (fx/sub-val context get-in [:backend :output :addons]))))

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
        (fx/sub-val context get-in [:backend :output :pending-installs])))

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
  (fx/sub-val context get-in [:projector-ui :calibration-brightness]))

(defn projector-effect-ui-state
  "projector-id's effect chain UI state: {:ui-modes {effect-id modes}}
   (chain.params/ui-mode-key). Its selection is list-ui-state's."
  [context projector-id]
  (get-in (fx/sub-val context :ui)
          [:projector-effect-ui-state projector-id]
          {:ui-modes {}}))

(defn projector-effect-chain
  "Get the effects chain for a specific projector.
   Depends on: that projector's chain only (follow-up N9)"
  [context projector-id]
  (fx/sub-val context get-in [:chains :projector-effects projector-id :items] []))

(defn list-ui-state
  "A hierarchical list's UI state by component-id ([:cue-chain col row] …):
   {:selected-ids :last-selected-id :dragging-ids :drop-target-id :drop-position
   :renaming-id}."
  [context component-id]
  (get (fx/sub-val context :list-ui)
       component-id
       {:selected-ids #{}
        :last-selected-id nil
        :dragging-ids nil
        :drop-target-id nil
        :drop-position nil
        :renaming-id nil}))

(defn- virtual-projectors-list
  [context]
  (let [items (fx/sub-val context :virtual-projectors)]
    (mapv (fn [[id config]] (assoc config :id id)) items)))

(defn selected-zone-group-id
  "Get the currently selected zone group ID.
   Depends on: zone-group-ui domain"
  [context]
  (:selected-group (fx/sub-val context :zone-group-ui)))

(defn- ref-reach
  [context]
  (let [entries (rig/ref-entries (rig/rig-inputs {:projectors (fx/sub-val context :projectors)
                                                  :rig (fx/sub-val context :rig)
                                                  :zone-groups (fx/sub-val context :zone-groups)}))]
    (update-vals entries #(count (distinct (map first %))))))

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
  (u/map-into :id (fx/sub-ctx context target-groups)))

(defn names-ctx
  "What the Target texts read (routing.targets/names): the target groups."
  [context]
  (targets/names (fx/sub-ctx context target-groups)))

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
   (routing.refs/chain-ref-usage: the rig report): {cell {:items items}} for
   each cell with items, so switching a cell on or off leaves it equal."
  [context]
  (into {}
        (keep (fn [[cell chain]]
                (when (and (map? chain) (seq (:items chain)))
                  [cell {:items (:items chain)}])))
        (fx/sub-val context get-in [:chains :effect-chains])))

(defn- key-column [context k]
  (first (fx/sub-ctx context key-slot k)))

(defn- key-column-target [context k]
  (when-let [col (key-column context k)]
    (fx/sub-ctx context column-target col)))

(defn cell-target-badge
  "The badge of the cue at [col row] (routing.targets/cell-badge), or nil."
  [context col row]
  (when-let [cue (some->> (fx/sub-ctx context cue-key-at col row) grid/path (fx/sub-val context get-in))]
    (targets/cell-badge (fx/sub-ctx context names-ctx) cue
                        (fx/sub-ctx context column-target col)
                        (fx/sub-ctx context default-target)
                        col)))

(defn cell-target-tooltip
  "The badge's line in its cell's tooltip, or nil."
  [context col row]
  (when-let [badge (fx/sub-ctx context cell-target-badge col row)]
    (targets/cell-badge-tooltip (fx/sub-ctx context names-ctx) badge)))

(defn- pad-switch
  [context config-key id pending match?]
  {:pending (when match? (if (:bar? pending) :bar :beat))
   :bar? (true? (fx/sub-val context get-in [:config config-key id :bar?]))})

(defn- draw-refs
  [context k]
  (let [cue (fx/sub-val context get-in (shows/cue-path k))]
    (when (map? cue)
      (targets/cue-refs cue (key-column-target context k) (fx/sub-ctx context default-target)))))

(defn- cue-ref-sets
  [context]
  (into [] (keep #(fx/sub-ctx context draw-refs %)) (fx/sub-ctx context cue-cells)))

(defn- show-ref-sets
  [context]
  (into [] (keep #(fx/sub-ctx context draw-refs (shows/play-key %))) (fx/sub-ctx context show-ids)))

(defn ref-usage
  "Who draws to ref (06 §8.7): {:cues (the grid's cues with ref among
   their refs, targets/cue-refs) :shows (the library's shows)}."
  [context ref]
  (let [users (fn [ref-sets] (count (filter #(contains? % ref) ref-sets)))]
    {:cues (users (fx/sub-ctx context cue-ref-sets))
     :shows (users (fx/sub-ctx context show-ref-sets))}))

(defn target-explain
  "How each level of the cue under play key k resolves
   (routing.targets/explain-cue), with the show's default and, for a grid cue,
   its column's."
  [context k]
  (targets/explain-cue (fx/sub-val context get-in (shows/cue-path k))
                       (key-column-target context k)
                       (fx/sub-ctx context default-target)
                       (key-column context k)))

(defn cue-stage-effect
  "The first effect-id (:zone-pattern, :reroute) among the :zone-patterns of
   the cue playing under playback key k (a cue's [:cue id] or a
   show's [:show id]), and where: {:effect-path [i] :effect fx}, or nil."
  [context k effect-id]
  (let [items (fx/sub-val context get-in (conj (shows/cue-path k) :zone-patterns))]
    (when-let [i (zone-patterns/stage-index items effect-id)]
      {:effect-path [i] :effect (nth items i)})))

(defn cue-zone-pattern
  "The zone pattern of the cue playing under playback key k: the first
   :zone-pattern of its :zone-patterns (v1 edits one), or nil."
  [context k]
  (:effect (fx/sub-ctx context cue-stage-effect k :zone-pattern)))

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
   (routing.zone-patterns): the rig, the groups, the keys learned. Its
   fold line reads less: pattern-fold-world."
  [context]
  {:projectors (fx/sub-val context :projectors)
   :rig (fx/sub-val context :rig)
   :zone-groups (fx/sub-val context :zone-groups)
   :config {:input {:trigger-map (fx/sub-val context get-in [:config :input :trigger-map])}}})

(def ^:private fold-projector-keys
  [:name :host :service-id :enabled? :exclude-from-all? :zone-groups])

(defn- pattern-fold-world
  [context]
  {:projectors (update-vals (fx/sub-val context :projectors) #(select-keys % fold-projector-keys))
   :rig (select-keys (fx/sub-val context :rig) [:order :middle])
   :zone-groups (update-vals (fx/sub-val context :zone-groups) #(select-keys % [:name]))})

(defn- fold-names
  [context]
  (targets/names (rig/target-groups (fx/sub-ctx context pattern-fold-world))))

(defn pattern-fold
  "How a pattern lane (zones, in order) folds onto this rig, the ⓘ line
   (zone-patterns/fold-text). A group's name changes it; a rate or a key
   learned doesn't."
  [context zones]
  (zone-patterns/fold-text (fx/sub-ctx context pattern-fold-world) {:zones zones} (fx/sub-ctx context fold-names)))

(defn- holds-a-zone-pattern? [items]
  (some? (zone-patterns/stage-index items :zone-pattern)))

(defn- cue-has-zone-patterns?
  [context k]
  (holds-a-zone-pattern? (fx/sub-val context get-in (grid/path k :zone-patterns))))

(defn- show-has-zone-patterns?
  [context id]
  (holds-a-zone-pattern? (fx/sub-val context get-in [:chains :shows id :zone-patterns])))

(defn zone-patterns-in-use?
  "Does a zone pattern sit anywhere, on or off: on a cue, a library show or
   an effects cell? The pattern pads show then. Each part is its own sub."
  [context]
  (boolean
   (or (some #(fx/sub-ctx context cue-has-zone-patterns? %) (fx/sub-ctx context cue-cells))
       (some #(fx/sub-ctx context show-has-zone-patterns? %) (fx/sub-ctx context show-ids))
       (some-effect-cell? context :zone-pattern?))))

(defn- pattern-pad-bindings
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
  "One pattern pad: {:id :name :active? :pending (nil, :beat or :bar)
   :bar? :learning? :bindings}."
  [context pad]
  (let [{:keys [style pending]} (fx/sub-val context :pattern-pads)]
    (into {:id pad
           :name (zone-patterns/pad-name pad)
           :active? (= pad (zone-patterns/style-pad style))
           :learning? (learning? context {:type :pattern-pad :target pad})
           :bindings (fx/sub-ctx context pattern-pad-bindings pad)}
          (pad-switch context :pattern-pads pad pending
                      (and pending (= pad (zone-patterns/style-pad (:style pending))))))))

(defn step-pad
  "STEP (07 §7.3): {:bindings (the Zone step key's) :learning?}; the count
   it shows is the newest tick's."
  [context]
  {:bindings (fx/sub-ctx context pattern-pad-bindings :step)
   :learning? (learning? context {:type :zone-step})})

(defn- every-laser-note
  [names rows]
  (str "Every laser can't be a row, because the number of lasers changes. It became a row for "
       (if (every? #{:auto/left :auto/right} rows) "each half: " "each laser: ")
       (u/and-list (map #(targets/ref-name names %) rows))
       "."))

(defn step-grid
  "The step grid window at target {:domain :entity-key :effect-instance-id}
   (routing.step-grid/locate-pattern), or nil: {:id :params :grid? :rows
   :next-row :lit :length :cursor :keyframes? :locked? :every-laser-note}."
  [context {:keys [domain entity-key effect-instance-id] :as target}]
  (let [items-path (chain-paths/zone-pattern-items-path domain entity-key)
        fx (when items-path
             (:instance (step-grid/locate-pattern (fx/sub-val context get-in items-path) effect-instance-id)))]
    (when fx
      (let [world (fx/sub-ctx context pattern-world)
            lasers (rig/e-order (rig/rig-inputs world))
            params (step-grid/as-grid (:params fx) lasers)
            names (fx/sub-ctx context names-ctx)
            rows (step-grid/rows params)
            len (step-grid/length params)
            dialog (fx/sub-ctx context dialog-data :step-grid-editor)
            cursor (or (when (= target (:target dialog)) (:cursor dialog)) [0 0])]
        {:id (:id fx)
         :params params
         :grid? (step-grid/grid? (:params fx))
         :rows (mapv (fn [ref] {:ref ref :text (targets/ref-name names ref)}) rows)
         :next-row (step-grid/next-row params lasers)
         :lit (mapv set (:steps params))
         :length len
         :cursor (step-grid/fit-cursor params cursor)
         :keyframes? (true? (get-in fx [:keyframe-modulator :enabled?]))
         :locked? (true? (fx/sub-val context get-in [:ui :show-lock?]))
         :every-laser-note (when (and (= target (:target dialog)) (seq (:every-laser dialog)))
                             (every-laser-note names (:every-laser dialog)))}))))

(defn- found-outputs
  [devices]
  (into #{} (mapcat (fn [{:keys [driver address services device-key outputs] :as device}]
                      (cond
                        (not (rig/idn? device)) (map (fn [o] [driver device-key (:output-id o)]) outputs)
                        (seq services) (map (fn [s] [address (rig/output-number (:service-id s))]) services)
                        :else [[address 0]])))
        devices))

(defn projector-reach
  "{id reach}: the last address check of each projector that exists ([:rig-ui :reach])."
  [context]
  (select-keys (fx/sub-val context get-in [:rig-ui :reach]) (keys (fx/sub-val context :projectors))))

(defn- card-zone
  [p]
  (let [zone (safety/readable (:safety p))]
    (cond
      (not (rig/zone-set? p)) :never-set
      (nil? zone) :unreadable
      (= safety/default-safety zone) :whole
      :else :set)))

(defn rig-cards
  "One map per rig strip card, in rig order: {:id :position :name :host :port :reach :service-id
   :driver :driver-installed? :host-label :address-lines :enabled? :excluded? :tags :identity :selected?
   :found? :multi-output? :device-key :identifiable? :limit :blocked-areas :audience? :zone :blocked}."
  [context]
  (let [projectors (fx/sub-val context :projectors)
        descriptors (fx/sub-ctx context driver-descriptors)
        inputs (rig/rig-inputs {:projectors projectors :rig (fx/sub-val context :rig)})
        position (zipmap (rig/e-order inputs) (iterate inc 1))
        selected (fx/sub-ctx context active-projector-id)
        found (when (fx/sub-val context get-in [:rig-ui :scanned?])
                (found-outputs (fx/sub-ctx context discovered-devices)))
        devices (frequencies (keep #(some-> (rig/output-key %) pop) (vals projectors)))
        reaches (fx/sub-ctx context projector-reach)]
    (mapv (fn [id]
            (let [{:keys [host port service-id tags] :as p} (get projectors id)
                  zone (safety/readable (:safety p))
                  driver-id (rig/driver-id p)
                  idn (= :idn driver-id)
                  output (rig/output-key p)
                  looked-for? (or idn (and output (get-in descriptors [driver-id :discover?])))
                  reach (get reaches id)]
              {:id id
               :position (position id)
               :name (rig/display-name (get projectors id) id)
               :host host
               :port (when idn port)
               :reach reach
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
               :found? (or (nil? found) (not looked-for?) (contains? found output) (= :answering (:state reach)))
               :multi-output? (< 1 (get devices (some-> output pop) 0))
               :device-key (when-not idn (second output))
               :identifiable? (or (not idn) (not (str/blank? (str host))))
               :limit (:limit zone)
               :blocked-areas (:blocked zone)
               :audience? (rig/audience? p)
               :zone (card-zone p)
               :blocked (count (:blocked zone))}))
          (:order inputs))))

(defn- rig-check-inputs
  [context]
  {:projectors (fx/sub-val context :projectors)
   :rig (fx/sub-val context :rig)
   :projector-ui {:calibrating-projector-id (fx/sub-val context get-in [:projector-ui :calibrating-projector-id])}
   :rig-ui {:looked-at (fx/sub-val context get-in [:rig-ui :looked-at])}
   :backend {:streaming {:running? (fx/sub-val context get-in [:backend :streaming :running?])}}})

(defn rig-problems
  "Check rig's rows (routing.rig-check/problems), worked out again only when
   what it reads changes."
  [context]
  (rig-check/problems (fx/sub-ctx context rig-check-inputs)))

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
                    (let [id (nth (rig/e-order inputs) (quot n 2))]
                      (rig/display-name (get (fx/sub-val context :projectors) id) id)))}))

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
  "The lasers of ref in rig order, for the tab's middle: {:lasers [{:id
   :name :position :mark :enabled? :excluded?}] :vps [{:id :name :member?}]}
   (routing.rig/ref-marks)."
  [context ref]
  (let [projectors (fx/sub-val context :projectors)
        inputs (rig/rig-inputs {:projectors projectors :rig (fx/sub-val context :rig)})
        marks (rig/ref-marks inputs (rig/auto-groups inputs) ref)
        position (zipmap (rig/e-order inputs) (iterate inc 1))]
    {:lasers (mapv (fn [id]
                     {:id id
                      :name (rig/display-name (get projectors id) id)
                      :position (position id)
                      :mark (get marks id)
                      :enabled? (contains? (:enabled inputs) id)
                      :excluded? (contains? (:excluded inputs) id)})
                   (:order inputs))
     :vps (mapv (fn [{:keys [id] vp-name :name :as vp}]
                  {:id id :name (or vp-name (str id)) :member? (boolean (some #{ref} (:zone-groups vp)))})
                (fx/sub-ctx context virtual-projectors-list))}))

(defn midi-config
  "Get the complete MIDI configuration.
   Depends on: backend domain"
  [context]
  (fx/sub-val context get-in [:backend :input :midi]))

(defn gamepad-enabled?
  "Is gamepad input on: the poller reads controllers only while it is.
   Depends on: backend domain"
  [context]
  (fx/sub-val context get-in [:backend :input :gamepad :enabled?]))

(defn midi-connected-devices
  "Get set of connected MIDI device names.
   Depends on: backend domain"
  [context]
  (fx/sub-val context get-in [:backend :input :midi :connected-devices]))

(defn settings-learn
  "Settings' identify of an input of source (:midi, :osc): {:learn-id
   (while it waits) :result ({:status :captured :input-event}, :timeout or
   :failed) :available? (the source can send one now)}."
  [context source]
  {:learn-id (fx/sub-val context learn-attempt/identify-id source)
   :result (fx/sub-val context get-in [:ui :input-learn :settings source])
   :available? (fx/sub-val context learn-attempt/source-available? source)})

(defn osc-config
  "Get the complete OSC configuration.
   Depends on: backend domain"
  [context]
  (fx/sub-val context get-in [:backend :input :osc]))

(defn input-trigger-map
  "Get the global trigger mapping for generalized inputs.
   Depends on: config domain"
  [context]
  (fx/sub-val context get-in [:config :input :trigger-map]))

(defn trigger-editor-behavior
  "The behaviour the trigger editor shows for the cell target, :momentary
   or :follow (learn-attempt/cell-behavior: the learn's waiting for it,
   else its first binding's, else the editor's choice)."
  [context target]
  (fx/sub-val context learn-attempt/cell-behavior target))

(def ^:private cell-action-types
  #{:trigger-cue :trigger-effect})

(defn cell-trigger-targets
  "The grid cells an input triggers, #{[action-type [col row]]}, from every
   :trigger-cue or :trigger-effect binding. Both grids share it; each cell
   reads its own entry (cell-has-trigger?) for its ⚡."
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
  (let [{:keys [target]} (fx/sub-ctx context cell-target action-type col row)]
    (contains? (fx/sub-ctx context cell-trigger-targets) [action-type target])))

(defn cell-learning?
  "Is a learn waiting for the input of the cell [col row] of action-type's
   grid (input-learning-target)? true or false: a learn for anything else,
   or none, is false, so one starting or ending leaves the other cells be."
  [context action-type col row]
  (= (fx/sub-ctx context cell-target action-type col row) (fx/sub-ctx context input-learning-target)))

(defn tempo-followed?
  "Does Link sync or MIDI Clock set the BPM?
   Depends on: backend and config domains"
  [context]
  (fx/sub-val context ex/tempo-followed?))

(defn link-status
  "Link's status: {:connected? :sync-enabled? :link-bpm}."
  [context]
  (fx/sub-val context ex/link-data))

(defn djlink-status
  "The CDJ network for Settings: [:config :djlink]'s :enabled? and
   :latency-ms with the connection's :state :error :warning :player-number
   :devices :simulated?."
  [context]
  (merge (select-keys (fx/sub-val context get-in [:config :djlink]) [:enabled? :latency-ms])
         (select-keys (fx/sub-val context get-in [:backend :djlink])
                      [:state :error :warning :player-number :devices :simulated?])))

(defn- deck-row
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
           show-id (if-let [show (get named show-id)] (shows/title show) "no show")
           :else "no show")
   :driving? driving?
   :warning (decks/unsupported-warning model)})

(defn djlink-decks
  "The CDJ decks as rows for Settings, by player: {:player :model :track
   :playing? :master? :on-air? :quality :show :driving? :warning}."
  [context]
  (let [{:keys [decks driving]} (fx/sub-val context get-in [:backend :djlink])
        named (into {}
                    (keep (fn [{:keys [show-id]}]
                            (when show-id
                              (when-let [cue (fx/sub-val context get-in (shows/show-path show-id))]
                                [show-id cue]))))
                    (vals decks))]
    (mapv (fn [[n deck]] (deck-row deck (= n driving) named))
          (sort-by key decks))))

(defn stylesheet-urls
  "Every stylesheet URL for scenes (css.core/all-stylesheet-urls),
   recomputed when [:styles :reload-trigger] changes."
  [context]
  (fx/sub-val context get-in [:styles :reload-trigger])
  (css/all-stylesheet-urls))

(defn dev-mode?
  "True when running with -Dlaser-show.dev=true. Constant for the life of the
   JVM, so it has no context dependencies."
  [_context]
  (dev-config/dev-mode?))

(defn app-version
  "This build's version (build-info/version): \"dev\" off the jar. Constant
   for the life of the JVM, so it has no context dependencies."
  [_context]
  (build-info/version))

(defn- vibe-config
  [context]
  (fx/sub-val context get-in [:config :vibes]))

(defn vibe-current-id
  "The vibe playing (vibes.library/current-id): the first of :order until a
   press or a select makes one current; nil without vibes."
  [context]
  (fx/sub-val context library/current-id))

(defn- next-vibe-id [state]
  (library/next-id state (library/current-id state)))

(defn- vibe-next-id
  [context]
  (let [next-id (fx/sub-val context next-vibe-id)]
    (when (not= next-id (fx/sub-ctx context vibe-current-id))
      next-id)))

(defn- vibe-blackout?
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

(defn- learning-role
  [context]
  (let [{:keys [type role]} (fx/sub-ctx context input-learning-target)]
    (when (= :vibe type) role)))

(defn vibe-header
  "The Perform header: the current vibe's {:name :color :energy},
   :rotation, :blackout?, :banner and :learning. :banner only while BLACKOUT
   is on: dark-status's :line."
  [context]
  (let [{:keys [library]} (fx/sub-ctx context vibe-config)
        {vibe-name :name :keys [color energy]} (get library (fx/sub-ctx context vibe-current-id))
        blackout? (fx/sub-ctx context vibe-blackout?)]
    {:name vibe-name :color color :energy energy
     :rotation (fx/sub-val context get-in [:vibe-runtime :rotation])
     :blackout? blackout?
     :banner (when blackout? (:line (fx/sub-ctx context dark-status)))
     :learning (fx/sub-ctx context learning-role)}))

(defn vibe-rotation
  "The Perform tab's auto-advance: {:auto? :rotation (:active :armed or
   :locked) :entered-at (ms) :seconds :next (nil with one vibe) :blackout?}."
  [context]
  {:auto? (fx/sub-val context rotation/auto?)
   :rotation (fx/sub-val context get-in [:vibe-runtime :rotation])
   :entered-at (fx/sub-val context get-in [:vibe-runtime :entered-at])
   :seconds (fx/sub-val context rotation/seconds)
   :next (some->> (fx/sub-ctx context vibe-next-id) (get (:library (fx/sub-ctx context vibe-config))) :name)
   :blackout? (fx/sub-ctx context vibe-blackout?)})

(def ^:private vibe-role-labels
  {:hit "HIT" :accent "ACCENT" :flash "FLASH" :vibe "VIBE" :blackout "BLACKOUT"})

(defn- vibe-role-bindings
  [context role]
  (->> (fx/sub-ctx context input-trigger-map)
       (keep (fn [[k action]] (when (library/binds-role? action role) k)))
       (sort-by pr-str)
       vec))

(defn- vibe-held?
  [state role]
  (or (some? (get-in state [:vibe-runtime :held role]))
      (true? (get-in state [:playback :pulses role :held?]))))

(defn- vibe-playing-cell
  [state role]
  (let [{:keys [cell run]} (get-in state [:vibe-runtime :voices role])]
    (when (and run (= run (get-in state [:playback :active-cues cell :run])))
      (grid/slot-of state cell))))

(defn- vibe-learning?
  [context role]
  (learning? context {:type :vibe :role role}))

(defn- vibe-problem
  [state role]
  (let [{problem-role :role why :why} (get-in state [:vibe-runtime :problem])]
    (when (= role problem-role) why)))

(defn- vibes? [state]
  (boolean (seq (get-in state [:config :vibes :order]))))

(defn- vibe-locked? [state]
  (= :locked (get-in state [:vibe-runtime :rotation])))

(defn- audience-rig-inputs
  [context]
  {:projectors (fx/sub-val context :projectors)
   :virtual-projectors (fx/sub-val context :virtual-projectors)
   :rig (fx/sub-val context :rig)})

(defn vibe-audience-groups
  "The refs that reach the audience (vibes.library/audience-groups), from
   audience-rig-inputs alone: a default changing leaves them be."
  [context]
  (library/audience-groups (fx/sub-ctx context audience-rig-inputs)))

(defn vibe-audience-routing
  "What the audience rule reads besides the chain it asks about: the
   audience rig inputs, the groups and the column and show defaults. The pads
   add their chains, so they re-run only when these change."
  [context]
  (assoc (fx/sub-ctx context audience-rig-inputs)
         :zone-groups (fx/sub-val context :zone-groups)
         :grid {:column-targets (fx/sub-val context get-in [:grid :column-targets])
                :cues (fx/sub-val context grid/layout :cues)
                :effects (fx/sub-val context grid/layout :effects)}
         :config {:default-target (fx/sub-val context get-in [:config :default-target])}))

(defn- slot-chains
  [context cells]
  (into {} (keep (fn [k] (when-let [id (grid/key-id k)] [id (fx/sub-ctx context cue-chain-of k)]))) cells))

(defn- with-modulators
  [context state]
  (assoc-in state [:backend :registries :modulators] (fx/sub-ctx context modulator-descriptors)))

(defn- vibe-reactions
  [context]
  (let [id (fx/sub-ctx context vibe-current-id)]
    (if-let [vibe (fx/sub-val context library/vibe id)]
      (reactions/reactions (with-modulators context
                             {:config {:vibes {:library {id vibe}}}
                              :grid {:effects (fx/sub-val context grid/layout :effects)}
                              :chains {:effect-chains (fx/sub-val context get-in [:chains :effect-chains])
                                       :cue-chains (slot-chains context (u/mapcatv #(library/slot-cells vibe %) library/cue-slots))}})
                           id)
      {})))

(def ^:private cue-slot
  {:hit :hit :accent :accent :flash :flash-cue})

(defn- vibe-pad-cue-status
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
  [context role]
  (let [names (mapv :name (get (fx/sub-ctx context vibe-reactions) role))
        {:keys [quiet?]} (fx/sub-ctx context vibe-pad-cue-status role)]
    {:reactions names
     :effects-only? (boolean (and quiet? (seq names)))}))

(defn vibe-pad
  "One of Perform's five pads: {:role :label :bindings :held? :playing
   :learning? :problem :dim? :reactions :effects-only?}, :next and :locked? for
   VIBE, :on? for BLACKOUT. Lit while its role is held."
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
   :slot (fx/sub-val context get-in [:ui :vibes :slot])})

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
  (let [k (if (= :cue grid) (fx/sub-ctx context cue-key-at col row) (fx/sub-ctx context fx-key-at col row))]
    (get (fx/sub-ctx context vibe-cell-index grid) k [])))

(defn cell-vibes
  "Who names the cell [col row] of grid, and as what: [{:vibe :color :role
   :pos}]. The same vector while the cell's own memberships stay as they
   are, whatever another cell's do."
  [context grid col row]
  (fx/sub-ctx context indexed-cell-vibes grid col row))

(defn- edited-allows-audience? [state]
  (boolean (:allow-audience? (library/vibe state (library/edited-id state)))))

(defn- cell-blocked [context col row]
  (let [groups (when-not (fx/sub-val context edited-allows-audience?)
                 (fx/sub-ctx context vibe-audience-groups))]
    (#{:timecode :crowd} (library/unplayable (fx/sub-ctx context vibe-audience-routing) (fx/sub-ctx context cue-key-at col row)
                                             (fx/sub-ctx context cue-cell-chain col row) groups))))

(defn vibe-cell-blocked
  "Why the vibe edited never plays the cue at [col row]: :timecode (it
   follows MIDI timecode) or :crowd (it can reach the audience, which the
   vibe doesn't allow); nil when it plays it, or the cell is empty."
  [context col row]
  (fx/sub-ctx context cell-blocked col row))

(defn- pick-state
  [{:keys [vibe slot]} memberships]
  (let [mine (filterv #(= vibe (:vibe %)) memberships)
        in (u/seek #(= slot (:role %)) mine)]
    {:in? (some? in)
     :pos (:pos in)
     :roles (into [] (comp (map :role) (remove #{slot})) mine)
     :others (into [] (comp (remove #(= vibe (:vibe %))) (map (juxt :vibe :color)) (distinct) (map second))
                   memberships)}))

(defn vibe-pick-cell
  "A cue cell of the Vibes picker: {:in? :pos (its place in a HIT or
   ACCENT pool, from 1) :roles :others :blocked (vibe-cell-blocked)}."
  [context col row]
  (assoc (pick-state (fx/sub-ctx context vibe-edit-target) (fx/sub-ctx context cell-vibes :cue col row))
         :blocked (fx/sub-ctx context vibe-cell-blocked col row)))

(defn- fx-blocked
  [context col row]
  (when-not (fx/sub-val context edited-allows-audience?)
    (when-let [k (fx/sub-ctx context fx-key-at col row)]
      (when (library/audience-fx? (assoc (fx/sub-ctx context vibe-audience-routing)
                                         :chains {:effect-chains {(grid/key-id k) (fx/sub-ctx context fx-chain-of k)}})
                                  k
                                  (fx/sub-ctx context vibe-audience-groups))
        :crowd))))

(defn vibe-pick-fx
  "An effect cell of the Vibes tab's picker: {:in? :pos :roles :others
   :blocked}, as vibe-pick-cell's (:blocked :crowd, fx-blocked)."
  [context col row]
  (assoc (pick-state (fx/sub-ctx context vibe-edit-target) (fx/sub-ctx context cell-vibes :fx col row))
         :blocked (fx/sub-ctx context fx-blocked col row)))

(defn vibe-refused-text
  "What Perform says of an effect cell the vibe left off because it can
   reach the crowd (zones plan Z5), naming the cell; nil otherwise."
  [context]
  (let [{:keys [why cell]} (fx/sub-val context get-in [:vibe-runtime :problem])]
    (when-let [[col row] (and (= :audience-fx why) (fx/sub-ctx context key-slot cell))]
      (let [kinds (set (map :effect-id (chains/flatten-chain (:items (fx/sub-ctx context fx-chain-of cell)))))]
        (str (u/cell-label col row) (when (contains? kinds :zone-pattern) " (Zone pattern)")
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

(defn- lint-vibe
  [vibe]
  (if (map? vibe)
    (cond-> (select-keys vibe [:id :name :allow-audience? :bed :fx])
      (contains? vibe :hit) (assoc :hit (select-keys (:hit vibe) [:cells]))
      (contains? vibe :accent) (assoc :accent (select-keys (:accent vibe) [:cells]))
      (contains? vibe :flash) (assoc :flash (select-keys (:flash vibe) [:cue :fx])))
    vibe))

(defn- lint-vibes
  [context]
  (let [{:keys [order library]} (fx/sub-ctx context vibe-config)]
    {:order order
     :library (some-> library (update-vals lint-vibe))}))

(defn- vibe-fx-content
  [context k]
  (let [chain (fx/sub-ctx context fx-chain-of k)]
    (if (map? chain) (dissoc chain :active?) chain)))

(defn- vibe-owned-chains
  [context vibe-id]
  (let [vibe (fx/sub-val context library/vibe vibe-id)
        cells (fn [slots] (into [] (comp (mapcat #(library/slot-cells vibe %)) (distinct)) slots))]
    {:cue-chains (slot-chains context (cells library/cue-slots))
     :effect-chains (into {} (keep (fn [k] (when-let [id (grid/key-id k)] [id (fx/sub-ctx context vibe-fx-content k)])))
                          (cells library/fx-slots))}))

(defn- lint-world
  [context]
  (let [vibes (fx/sub-ctx context lint-vibes)]
    (with-modulators context
      (-> (fx/sub-ctx context vibe-audience-routing)
          (update :config assoc
                  :vibes vibes
                  :input {:trigger-map (fx/sub-ctx context input-trigger-map)})
          (assoc :chains (reduce (fn [chains id] (merge-with merge chains (fx/sub-ctx context vibe-owned-chains id)))
                                 {:cue-chains {} :effect-chains {}}
                                 (keys (:library vibes))))))))

(defn vibe-lint
  "What to fix before the show, worst first (vibes.library/lint of
   lint-world): the Vibes tab's rows, and the errors its badge counts
   (vibes-tab-label)."
  [context]
  (library/lint (fx/sub-ctx context lint-world)))

(defn- edited-reactions-world
  [context]
  (let [id (fx/sub-ctx context vibe-edited-id)]
    {:id id
     :state (with-modulators context
              {:config {:vibes {:library {id (get-in (fx/sub-ctx context lint-vibes) [:library id])}}}
               :chains (fx/sub-ctx context vibe-owned-chains id)})}))

(defn vibe-edited-reactions
  "The tap reactions of the edited vibe, by role: its own cells
   (vibes.reactions/reactions :own?). The effects grid's are vibe-reactions'."
  [context]
  (let [{:keys [id state]} (fx/sub-ctx context edited-reactions-world)]
    (reactions/reactions state id :own? true)))

(defn vibe-tap-hints
  "Why Tap reactions menus grey a zone reaction: {kind hint} of each with
   fewer than two places on this rig (vibes.reactions/zone-hint), {} for none."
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
  [state]
  (let [attempt (learn-attempt/active-learn state)]
    (when (= :learn-all (:owner attempt))
      (select-keys attempt [:target-action :wizard]))))

(defn vibe-wizard
  "Learn all, while it waits for a key: {:role :step (from 1) :of
   :refused}; nil otherwise. Its Cancel names the learn attempt."
  [context]
  (when-let [{:keys [target-action wizard]} (fx/sub-val context learn-all-attempt)]
    (let [{:keys [queue done refused]} wizard]
      {:role (:role target-action) :step (inc (count done)) :of (+ (count queue) (count done)) :refused refused})))

(def ^:private fader-labels {:slider-1 "INTENSITY" :slider-2 "MORPH"})

(def ^:private meter-labels {:slider-1 "Intensity" :slider-2 "Morph"})

(defn- vibe-fader-bindings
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
  "A Perform meter: {:slot :label :wired?}, :wired? while something the
   playing vibe plays follows the fader (vibes.faders/slot-wired?)."
  [context slot]
  (let [{:keys [library]} (fx/sub-ctx context vibe-config)
        id (fx/sub-ctx context vibe-current-id)
        pool-cells (u/mapcatv #(library/slot-cells (get library id) %) library/cue-slots)
        state {:chains {:effect-chains (fx/sub-val context get-in [:chains :effect-chains])
                        :cue-chains (slot-chains context pool-cells)}
               :config {:vibes {:library library}}}]
    {:slot slot
     :label (meter-labels slot)
     :wired? (faders/slot-wired? state id slot)}))

(defn- fader-cells [state]
  {:chains {:effect-chains (get-in state [:chains :effect-chains])}
   :grid {:size (get-in state [:grid :size]) :effects (get-in state [:grid :effects])}})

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

(defn vibe-show-lock
  "The Perform tab's show lock (events/show_lock.clj): {:locked? :notice
   (what it refused last, \"Move Cell refused\"; nil)}."
  [context]
  {:locked? (true? (fx/sub-val context get-in [:ui :show-lock?]))
   :notice (fx/sub-val context get-in [:ui :show-lock-notice :text])})

(defn- vibe-played?
  [state]
  (let [pulses (get-in state [:playback :pulses])]
    (boolean (or (get-in state [:vibe-runtime :current])
                 (:hit pulses) (:accent pulses) (:flash pulses)))))

(defn vibe-output-banner
  "Perform's red banner once vibe mode has played and nothing reaches the
   lasers: \"NO OUTPUT: press Stream\" or \"NO OUTPUT: no projectors enabled\"; nil
   otherwise."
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

(defn show-rows
  "Every show's table row (timeline.shows/rows), in library order. No
   global BPM in them, so a tempo change keeps them."
  [context]
  (shows/rows (fx/sub-val context get-in [:chains :shows])))

(defn show-table-ui
  "The Shows tab header's values: {:query :scope :sort}."
  [context]
  {:query (fx/sub-val context get-in [:ui :shows :query])
   :scope (fx/sub-val context get-in [:ui :shows :scope])
   :sort (fx/sub-val context get-in [:ui :shows :sort])})

(defn show-selection
  "The ids of the selected shows, as a set (some may be filtered out)."
  [context]
  (fx/sub-val context get-in [:ui :shows :selected]))

(defn visible-show-rows
  "The Shows table's rows, filtered and sorted (timeline.shows). The global
   BPM is read only when sorting or searching by duration."
  [context]
  (let [{:keys [query scope] sort-spec :sort} (fx/sub-ctx context show-table-ui)
        global-bpm (when (or (= :duration scope) (= :duration-s (:column sort-spec)))
                     (fx/sub-ctx context bpm))]
    (-> (fx/sub-ctx context show-rows)
        (shows/filter-rows query scope global-bpm)
        (shows/sort-rows sort-spec global-bpm))))

(defn show-table-status
  "The Shows tab's counts: {:total :visible :on-tc :selected-visible
   :query-problem}; :on-tc over the whole library."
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

(defn show-timecode-problem
  "Why show-id can't follow timecode (timeline.shows/timecode-problem:
   :no-bpm, :bad-start, :empty or :overlap), for the TC ⚠; nil when it can or
   there is no such show."
  [context show-id]
  (shows/timecode-problem (fx/sub-val context get-in [:chains :shows]) show-id))

(defn- driving-deck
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

(defn show-cdj-problem
  "Why CDJ show id can't follow the CDJs: {:reason :no-track} without a
   :show/track, {:reason :no-bpm} without a locked tempo; nil when it can,
   or when it isn't a CDJ show."
  [context id]
  (when (= :djlink (fx/sub-ctx context show-sync id))
    (cond
      (empty? (fx/sub-val context get-in [:chains :shows id :show/track])) {:reason :no-track}
      (nil? (cue-timing/tempo (fx/sub-val context get-in [:chains :shows id :timeline/tempo-bpm]))) {:reason :no-bpm}
      :else nil)))

(defn- has-show? [state id]
  (contains? (get-in state [:chains :shows]) id))

(defn- show-anchor-ms [state id]
  (model/anchor-ms (get-in state [:chains :shows id])))

(defn show-alignment
  "Show id's alignment: {:anchor-ms :track {:title :artist} :bpm}, nil
   for no such show."
  [context id]
  (when (fx/sub-val context has-show? id)
    (let [track (fx/sub-val context get-in [:chains :shows id :show/track])]
      {:anchor-ms (fx/sub-val context show-anchor-ms id)
       :track (when (seq track) (select-keys track [:title :artist]))
       :bpm (cue-timing/tempo (fx/sub-val context get-in [:chains :shows id :timeline/tempo-bpm]))})))

(defn- show-play-state
  [state id]
  (when-let [intent (get (ex/active-cues state) (shows/play-key id))]
    (cond (:chasing? intent) :chasing
          (:paused? intent) :paused
          :else :playing)))

(defn- first-chased-show
  [state]
  (->> (ex/active-cues state)
       (keep (fn [[k intent]] (when (and (shows/play-key? k) (:chasing? intent)) k)))
       (sort (shows/key-order state))
       first
       shows/key-show-id))

(defn- now-playing-show
  [context id]
  (when-let [show (fx/sub-ctx context show-cue id)]
    (let [locked (cue-timing/tempo (:timeline/tempo-bpm show))
          global (fx/sub-ctx context bpm)
          artist (get-in show [:show/info :artist])]
      {:show-id id
       :title (shows/title show)
       :artist (when (and (string? artist) (not (str/blank? artist))) artist)
       :length (shows/length-beats show)
       :bpm (or locked global)
       :approx? (nil? locked)
       :tc-start (tc/tc-start show)
       :fps (tc/cue-fps show)
       :loop? (some? (model/loop-of show))})))

(defn now-playing
  "The now-playing bar's show: the hand-played one with an intent, else the
   driving deck's CDJ show, else the first chased show, else the stopped hand
   one; with :source :state :held?. Never changes with position."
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
         (sort-by (comp str shows/key-show-id))
         (keep (fn [k]
                 (let [id (shows/key-show-id k)]
                   (when-let [show (fx/sub-ctx context show-cue id)]
                     {:show-id id :title (shows/title show)}))))
         vec)
    []))
