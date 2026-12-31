(ns laser-show.subs.timeline
  "The UI's reads of the timeline: its editor state, transport, recording,
   automation, and timecode's status and settings."
  (:require [cljfx.api :as fx]
            [laser-show.animation.effects :as effects]
            [laser-show.animation.ilda :as ilda]
            [laser-show.animation.presets :as presets]
            [clojure.string :as str]
            [laser-show.common.util :as u]
            [laser-show.input.status :as input-status]
            [laser-show.state.extractors :as ex]
            [laser-show.subs :as subs]
            [laser-show.timeline.automation :as automation]
            [laser-show.timeline.editor-defaults :as editor-defaults]
            [laser-show.timeline.layout :as layout]
            [laser-show.timeline.marker :as marker]
            [laser-show.timeline.model :as model]
            [laser-show.timeline.param-recording :as param-recording]
            [laser-show.timeline.poses :as poses]
            [laser-show.timeline.recording :as recording]
            [laser-show.timeline.shows :as shows]
            [laser-show.vibes.library :as library]))

(defn timeline-ui
  "Timeline editor view state for show show-id ({:selection :cursor-beat}),
   with defaults."
  [context show-id]
  (editor-defaults/view (fx/sub-val context get-in [:ui :timeline-editor show-id])))

(defn timeline-prefs
  "Timeline editor preferences: {:snap {:enabled? :value} :add-panel {...} :ruler-mode
   :quantize {:grid :amount :starts? :ends? :record}}."
  [context]
  (fx/sub-val context get-in [:ui :timeline-prefs]))

(defn timeline-transport
  "Transport status of show show-id, playing under (shows/play-key
   show-id): :stopped, :playing, :paused or :held (Stop, BLACKOUT or E-STOP
   holds it). Changes only when that does, not on every timing tick."
  [context show-id]
  (let [t (get (fx/sub-val context ex/active-cues) (shows/play-key show-id))]
    (cond
      (nil? t) :stopped
      (not (fx/sub-val context ex/playing?)) :held
      (:paused? t) :paused
      :else :playing)))

(defn- loop-on?
  [state show-id]
  (boolean (:enabled? (:loop (shows/show-at state show-id)))))

(defn loop-state
  "Show show-id's Loop: {:on? :range (shows/loop-range) :playing?}."
  [context show-id]
  {:on? (fx/sub-val context loop-on? show-id)
   :range (fx/sub-val context shows/loop-range show-id)
   :playing? (= :playing (fx/sub-ctx context timeline-transport show-id))})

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
  (filterv #(false? (get-in % [:recorded :allow-audience?])) items))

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

(defn- automated-params
  [context show-id]
  (automation/automated-keys (fx/sub-val context get-in [:chains :shows show-id :items])
                             (fx/sub-val context get-in [:chains :shows show-id :tracks])))

(defn unshown-curves
  "#{[effect-id key]} of show-id's curves no lane shows now: hidden, or their clip, effect or
   Automation Mode closed. What Add automation offers to show."
  [context show-id]
  (let [shown (into #{} (map #(subvec % (- (count %) 2)))
                    (layout/shown-lanes (fx/sub-ctx context subs/show-cue show-id) (fx/sub-ctx context timeline-ui show-id)))]
    (into #{} (remove shown) (fx/sub-ctx context automated-params show-id))))

(defn overridden-params
  "#{[effect-id key]} show show-id has overridden by hand (C-4.3,
   timeline.automation/off-keys): what Re-Enable Automation turns back on."
  [context show-id]
  (automation/off-keys (fx/sub-ctx context subs/show-cue show-id)))

(defn param-automation
  "How show-id's automation drives param k of effect effect-id: :on, :off
   (overridden by a hand edit, timeline.automation/off-keys), or nil."
  [context show-id effect-id k]
  (when (contains? (fx/sub-ctx context automated-params show-id) [effect-id k])
    (if (contains? (fx/sub-ctx context overridden-params show-id) [effect-id k]) :off :on)))

(defn- records-params?
  [context show-id effect-id]
  (let [recording {:recording (fx/sub-val context :recording)}]
    (boolean (and (param-recording/arm-on? recording)
                  (= show-id (get-in recording [:recording :session :show-id]))
                  (contains? (param-recording/recorded-effects (fx/sub-ctx context subs/show-cue show-id)) effect-id)))))

(defn marker-edit
  "What a card of effect effect-id in show-id edits at the insert marker: {:values
   (marker/values-at), nil while its edits record, :beat (marker/place's) :write? is it in
   :write-curves}."
  [context show-id effect-id]
  (let [cue (fx/sub-ctx context subs/show-cue show-id)
        {:keys [cursor-beat write-curves]} (fx/sub-ctx context timeline-ui show-id)]
    {:values (when-not (fx/sub-ctx context records-params? show-id effect-id) (marker/values-at cue effect-id cursor-beat))
     :beat (:beat (marker/place cue effect-id cursor-beat))
     :write? (contains? write-curves effect-id)}))

(defn pose-picks
  "{effect-id #{index}} of the poses show-id's selected clips' cards have selected, for the
   pose lanes to draw."
  [context show-id]
  (let [cue (fx/sub-ctx context subs/show-cue show-id)
        selection (:selection (fx/sub-ctx context timeline-ui show-id))
        {:keys [selected-keyframes marked-keyframes]} (fx/sub-val context get-in [:ui :dialogs :timeline-cue-editor :effect-ui :items])]
    (into {}
          (comp (filter #(contains? selection (:id %)))
                (mapcat automation/effects-in)
                (filter poses/posed?)
                (map (fn [fx] [(:id fx) (poses/picked fx (get selected-keyframes (:id fx)) (get marked-keyframes (:id fx)))])))
          (:items cue))))

(defn param-automation-readout
  "What a card's readout of effect-id's params in show-id draws from:
   {:cue :playing :play-key}, :playing the show's items that drive it
   (timeline.automation/driving). Recomputed when the show or audition changes."
  [context show-id effect-id]
  (let [cue (fx/sub-ctx context subs/show-cue show-id)
        audition (fx/sub-val context get-in [:ui :timeline-editor show-id :audition])]
    {:cue cue
     :playing (automation/driving (model/playing-items cue {:audition audition}) effect-id)
     :play-key (shows/play-key show-id)}))

(defn clip-row-shown?
  "Does the editor show a row for top-level clip clip-id of show show-id
   (timeline.layout/clip-shown?): nothing is added to it from its card while it
   is hidden. Worked out again only when the show changes."
  [context show-id clip-id]
  (let [show (fx/sub-ctx context subs/show-cue show-id)]
    (boolean (when-let [clip (u/seek #(= clip-id (:id %)) (:items show))]
               (layout/clip-shown? (:tracks show) clip)))))

(defn recorded-audience-clips
  "The ids of show-id's recorded voice clips whose vibe didn't allow the
   audience but which reach it now: the editor marks them. #{} at once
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

(defn timecode-tip
  "The timecode chip's tooltip alone, so a view that shows only it doesn't
   render again on each new timecode."
  [context]
  (:tooltip (fx/sub-ctx context timecode-chip)))


(defn browser-search-items
  "Filterable browser items for category (:all :presets :effects :ilda :text :grid)
   and query string (all whitespace-separated terms must match name/category)."
  [items category query]
  (let [terms (when (string? query)
                (seq (remove str/blank? (str/split (str/lower-case query) #"\s+"))))]
    (filterv (fn [{:keys [name category-label kind] :as item}]
               (and (or (= :all category)
                        (nil? category)
                        (= category (:browser-category item))
                        (and (= :presets category) (= :preset kind))
                        (and (= :effects category) (= :effect kind)))
                    (or (empty? terms)
                        (let [hay (str/lower-case (str name " " category-label))]
                          (every? #(str/includes? hay %) terms)))))
             items)))

(defn- clips-can-take?
  [effect-def]
  (let [c (:category effect-def)]
    (boolean (seq (disj (if (set? c) c #{c}) :calibration :zone)))))

(defn browser-items
  "All browsable items in the timeline browser: presets, effects, ILDA files,
   Text presets, and non-empty Grid cues, filtered by category and query."
  [context category query]
  (let [preset-entries (mapv (fn [p]
                               {:kind :preset
                                :browser-category (case (:category p) :text :text :ilda :ilda :presets)
                                :id (:id p)
                                :name (:name p)
                                :category (:category p)
                                :category-label (some-> (:category p) name)})
                             (remove #(= :ilda (:category %)) presets/all-presets))
        ilda-entries (mapv (fn [f]
                             {:kind :preset
                              :browser-category :ilda
                              :id :ilda
                              :key (:sha f)
                              :name (:name f)
                              :category :ilda
                              :category-label "ilda"
                              :params (ilda/clip-params f)})
                           (fx/sub-ctx context subs/ilda-files-in-use))
        effect-entries (mapv (fn [e]
                               (let [c (:category e)]
                                 {:kind :effect
                                  :browser-category :effects
                                  :id (:id e)
                                  :name (:name e)
                                  :category c
                                  :category-label (cond
                                                    (keyword? c) (name c)
                                                    (set? c) (str/join " " (map name c))
                                                    :else "")}))
                             (filter clips-can-take? (effects/list-effects)))
        grid (fx/sub-val context get-in [:chains :cue-chains])
        grid-entries (into []
                           (keep (fn [[id cue]]
                                   (when (and (map? cue) (seq (:items cue)))
                                     {:kind :grid
                                      :browser-category :grid
                                      :id id
                                      :name (or (:name cue) "Grid Cue")
                                      :category :grid
                                      :category-label "grid"
                                      :cue cue})))
                           grid)]
    (browser-search-items
     (-> []
         (into preset-entries)
         (into ilda-entries)
         (into effect-entries)
         (into grid-entries))
     category query)))

(defn timecode-config
  "[:config :timecode]: the source, offset, freewheel, LTC input and
   channel, and MTC input Settings shows; the LTC device a name or nil,
   and its channel as input.status/ltc-channel reads it (a bad one is 0)."
  [context]
  (let [config (fx/sub-val context get-in [:config :timecode])
        {:keys [device channel]} (:ltc config)]
    (assoc config :ltc {:device (when (string? device) device) :channel (input-status/ltc-channel channel)})))
