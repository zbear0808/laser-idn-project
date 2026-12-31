(ns laser-show.subs.shows
  "The UI's reads of the Shows library: its table, editing, sync to a
   CDJ deck, alignment, and what plays now."
  (:require [cljfx.api :as fx]
            [clojure.string :as str]
            [laser-show.animation.cue-timing :as cue-timing]
            [laser-show.state.extractors :as ex]
            [laser-show.subs :as subs]
            [laser-show.timeline.bars :as bars]
            [laser-show.timeline.model :as model]
            [laser-show.timeline.shows :as shows]
            [laser-show.timeline.timecode :as tc]))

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
                     (fx/sub-ctx context subs/bpm))]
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

(defn- timecode-followers
  [context]
  (into {} (filter (comp shows/chases-mtc? val)) (fx/sub-val context get-in [:chains :shows])))

(defn show-timecode-problem
  "Why show-id can't follow timecode (timeline.shows/timecode-problem:
   :no-bpm, :bad-start, :empty or :overlap), for the TC ⚠; nil when it can or
   there is no such show."
  [context show-id]
  (when-let [show (fx/sub-ctx context subs/show-cue show-id)]
    (shows/timecode-problem (assoc (fx/sub-ctx context timecode-followers) show-id show) show-id)))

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
  (when-let [show (fx/sub-ctx context subs/show-cue id)]
    (let [locked (cue-timing/tempo (:timeline/tempo-bpm show))
          global (fx/sub-ctx context subs/bpm)
          artist (get-in show [:show/info :artist])
          [start end :as looping] (model/loop-of show)
          part? (when looping (or (pos? (double start)) (< (double end) (double (model/effective-length show)))))]
      {:show-id id
       :title (shows/title show)
       :artist (when (and (string? artist) (not (str/blank? artist))) artist)
       :length (shows/length-beats show)
       :bpm (or locked global)
       :approx? (nil? locked)
       :tc-start (tc/tc-start show)
       :fps (tc/cue-fps show)
       :loop? (some? looping)
       :loop-bars (when part? (bars/range-text start end))})))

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
        held? (not (fx/sub-ctx context subs/playing?))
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
  "The shows that play, [{:show-id :title}] (\"Untitled\" without one), by
   id. None while Stop holds them, as playing-cues."
  [context]
  (if (fx/sub-ctx context subs/playing?)
    (->> (fx/sub-ctx context subs/active-cue-cells)
         (filter shows/play-key?)
         (sort-by (comp str shows/key-show-id))
         (keep (fn [k]
                 (let [id (shows/key-show-id k)]
                   (when-let [show (fx/sub-ctx context subs/show-cue id)]
                     {:show-id id :title (shows/title show)}))))
         vec)
    []))
