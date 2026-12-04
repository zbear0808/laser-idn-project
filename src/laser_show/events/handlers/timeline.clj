(ns laser-show.events.handlers.timeline
  "Event handlers for timeline editor operations.
   
   Handles:
   - View controls: snap, inspector and preset panel (the viewport itself is
     view-local in the editor; these handlers never touch JavaFX)
   - Item selection within the timeline
   - Item timing updates (start/duration)
   - Track CRUD: add, delete, update, move, mute
   - Item-to-track assignment
   - Nudge of selected items
   - The show's name and target (the dialog's footer)
   - The wrap-normalize-timelines pipeline middleware
   
   Every addressed event names a show by :show-id (a uuid in the library,
   plans/2026-11-25-timeline-shows@f4086ea1 05), or, without one, the open editor's
   show. None reads :col or :row, and none creates a show: an event that
   names a show that isn't there changes nothing.

   State paths:
   - Timeline UI: [:ui :timeline-editor show-id] (per show), [:ui :timeline-prefs]
   - Tracks: [:chains :shows show-id :tracks]
   - Item timing: [:chains :shows show-id :items ... :timeline/start :timeline/duration]
   - Playback: [:playback :active-cues [:show show-id]] (shows/play-key)"
  (:require [clojure.string :as str]
            [clojure.tools.logging :as log]
            [laser-show.events.helpers :as h]
            [laser-show.animation.cue-timing :as cue-timing]
            [laser-show.animation.effects :as effects]
            [laser-show.events.handlers.djlink :as djlink]
            [laser-show.timeline.layout :as layout]
            [laser-show.timeline.playback :as playback]
            [laser-show.events.handlers.list.helpers :as list-helpers]
            [laser-show.routing.targets :as targets]
            [laser-show.timeline.model :as model]
            [laser-show.timeline.quantize :as quantize]
            [laser-show.timeline.shows :as shows]
            [laser-show.timeline.takes :as takes]))


;; Helpers


;; UI state: per show at [:ui :timeline-editor show-id] (selection, cursor),
;; editor-wide prefs at [:ui :timeline-prefs] (snap, add panel, inspector),
;; and the track sidebar's list state at [:list-ui [:timeline-tracks show-id]].
;; The viewport (zoom, scroll) is view-local state in the editor.

(def default-view
  "Per-show editor view state. Zoom and scroll are view-local in the editor."
  {:selection #{} :cursor-beat 0.0})

(def default-prefs
  "Editor-wide timeline preferences."
  {:snap {:enabled? true :value 0.25}
   :add-panel {:open? false :preset-tab :geometric :effect-tab :shape}
   :inspector-open? true
   :ruler-mode :bars
   :detail-height layout/default-detail-height
   :quantize quantize/default-settings})

(defn view-path [show-id] [:ui :timeline-editor show-id])

(defn tracks-list-id
  "list-editor component id of the track sidebar for show show-id."
  [show-id]
  [:timeline-tracks show-id])

(defn- view-get [state show-id k]
  (get-in state (conj (view-path show-id) k) (get default-view k)))

(defn- view-assoc [state show-id k v]
  (assoc-in state (conj (view-path show-id) k) v))

(defn- prefs-get [state ks]
  (get-in state (into [:ui :timeline-prefs] ks) (get-in default-prefs ks)))

(defn- prefs-assoc [state ks v]
  (assoc-in state (into [:ui :timeline-prefs] ks) v))

(defn- select-track-in-sidebar [state show-id track-id]
  (update-in state [:list-ui (tracks-list-id show-id)] assoc
             :selected-ids (if track-id #{track-id} #{})
             :last-selected-id track-id))

(defn- event-show
  "The show id of the event, or of the open timeline editor when the event
   doesn't say (view events from controls that only know the editor). nil
   when neither names one."
  [{:keys [show-id state]}]
  (or show-id (get-in state [:ui :dialogs :timeline-cue-editor :show-id])))

(defn- snap-opts
  "Current snap settings in the shape model/snap expects."
  [state]
  (prefs-get state [:snap]))


;; View Controls


(defn- handle-set-snap
  "Configure snap-to-grid settings: :enabled? (or a boolean :fx/event),
   :toggle? to flip it, and :value (beats)."
  [{:keys [enabled? toggle? value state] :as event}]
  (let [{current-enabled? :enabled? current-value :value} (snap-opts state)
        fx-enabled? (let [e (:fx/event event)] (when (boolean? e) e))]
    {:state (prefs-assoc state [:snap]
                         {:enabled? (if toggle?
                                      (not current-enabled?)
                                      (h/first-some enabled? fx-enabled? current-enabled?))
                          :value (or value current-value)})}))

(defn- handle-toggle-inspector
  "Show or hide the inspector (an editor preference)."
  [{:keys [state]}]
  {:state (prefs-assoc state [:inspector-open?] (not (prefs-get state [:inspector-open?])))})

(defn- handle-set-detail-height
  "Height of the editor's bottom detail panel (an editor preference). The
   view dispatches it once per resize drag, on release."
  [{:keys [height state]}]
  {:state (prefs-assoc state [:detail-height] (layout/clamp-detail-height height))})


;; Edits: one op per committed edit (model/apply-op)


(defn- chain-path [show-id] (shows/show-path show-id))

(defn- show-at [state show-id]
  (when (some? show-id)
    (get-in state (chain-path show-id))))

(defn- shown-lane-tracks
  "The ids of tracks' leaf tracks whose take lanes are shown."
  [tracks]
  (into #{}
        (comp (filter #(and (model/leaf-track? %) (:takes-shown? %) (seq (:takes %)))) (map :id))
        (tree-seq model/track-group? #(:items % []) {:type :group :items tracks})))

(defn- prune-selection
  "Drop what no longer names something the editor shows: selected clip
   ids that are gone or on a hidden lane, so Delete never removes what no
   row shows; a range on a take that's gone or hidden, or on a track
   that's gone; an audition of a take that's gone or hidden. Runs after
   an op, not after an undo (PR-T P-13): an audition's readers go through
   takes/audible."
  [state show-id cue]
  (let [items (:items cue [])
        tracks (:tracks cue [])
        sel (view-get state show-id :selection)
        sel-range (view-get state show-id :range)
        audition (view-get state show-id :audition)
        shown (delay (shown-lane-tracks tracks))
        by-track (delay (model/takes-by-track tracks))
        lane-ok? (fn [t k] (and (contains? @shown t) (some #(= k (:id %)) (get @by-track t))))
        sel' (if (empty? sel)
               sel
               (let [ok (into #{} (keep #(when (or (nil? (:take-id %)) (contains? @shown (:track-id %))) (:id %))) items)]
                 (if (every? ok sel) sel (into #{} (filter ok) sel))))
        range-ok? (or (nil? sel-range)
                      (if (:take-id sel-range)
                        (lane-ok? (:track-id sel-range) (:take-id sel-range))
                        (contains? (model/leaf-track-ids tracks) (:track-id sel-range))))
        audition' (when (seq audition) (into {} (filter (fn [[t k]] (lane-ok? t k))) audition))]
    (cond-> state
      (not= sel sel') (view-assoc show-id :selection sel')
      (not range-ok?) (update-in (view-path show-id) dissoc :range)
      (and (seq audition) (not= audition audition')) (view-assoc show-id :audition audition'))))

(defn apply-op-to-state
  "Apply a model op to show show-id. Returns the new state; identical when
   the op changes nothing or the show isn't there. Shared by
   :timeline/apply-op and the adapters."
  [state show-id op]
  (if-let [cue (show-at state show-id)]
    (let [cue' (model/apply-op cue op {:snap (snap-opts state)})]
      (if (identical? cue cue')
        state
        (-> state
            (assoc-in (chain-path show-id) cue')
            (prune-selection show-id cue'))))
    state))

(defn- op-effects
  "Effects for an edit: the new state, labelled for undo."
  [state show-id op]
  (let [new-state (apply-op-to-state state show-id op)]
    (cond-> {:state new-state}
      (not (identical? state new-state)) (assoc :history/description (model/op-label op)))))

(defn- handle-apply-op
  "Apply one edit op ({:op ...}, see model/apply-op) to show :show-id.
   One undo entry, labelled by model/op-label: an event's own
   :history/description doesn't replace it."
  [{:keys [show-id op state]}]
  (if (contains? model/op-types (:op op))
    (op-effects state show-id op)
    (do (log/warn "Unknown timeline op:" (:op op))
        {:state state})))


;; Quantize (plans/2026-12-02-performance-recording/01-quantize.md)

(defn- quantize-prefs [state]
  (quantize/normalize-settings (prefs-get state [:quantize])))

(defn- quantize-selection
  "state's show show-id with its selection quantized by the prefs, as one
   undo step; the grid :current is the snap value, magnet on or off."
  [state show-id]
  (let [selection (view-get state show-id :selection)
        {:keys [grid amount starts? ends?]} (quantize-prefs state)]
    (if (empty? selection)
      {:state state}
      (op-effects state show-id {:op :quantize :clip-ids selection
                                 :grid (quantize/resolve-grid grid (:value (snap-opts state)))
                                 :amount amount :starts? starts? :ends? ends?}))))

(defn- handle-quantize-selection
  "⌘U: quantize the show's selected items and their groups."
  [{:keys [show-id state]}]
  (quantize-selection state show-id))

(defn- handle-apply-quantize-settings
  "Quantize Settings' Quantize: the editor's show's selection, then the
   window closes. Only while the editor is open: its dialog data keeps the
   last show after it closes, and a hidden show isn't edited."
  [{:keys [show-id state]}]
  (if (get-in state [:ui :dialogs :timeline-cue-editor :open?])
    (update (quantize-selection state show-id) :state
            assoc-in [:ui :dialogs :quantize-settings :open?] false)
    {:state state}))

(defn- handle-set-quantize
  "Change the Quantize settings, a session pref: whichever of :grid
   :amount :starts? :ends? :record the event has (quantize/normalize-
   settings)."
  [{:keys [state] :as event}]
  (let [given (select-keys event [:grid :amount :starts? :ends? :record])]
    {:state (prefs-assoc state [:quantize]
                         (quantize/normalize-settings (merge (quantize-prefs state) given)))}))

(defn- handle-open-quantize-settings
  [{:keys [state]}]
  {:state (assoc-in state [:ui :dialogs :quantize-settings :open?] true)})


;; Selection


(defn- handle-select-items
  "Update selection state.
   Modes:
   - :replace - Set selection to exactly these IDs (and clear the range)
   - :add     - Add IDs to existing selection
   - :toggle  - Toggle each ID in/out of selection"
  [{:keys [show-id ids mode state]}]
  (let [current (view-get state show-id :selection)
        id-set (set ids)
        new-selection (case (or mode :replace)
                        :replace id-set
                        :add (into current id-set)
                        :toggle (reduce (fn [sel id]
                                          (if (contains? sel id)
                                            (disj sel id)
                                            (conj sel id)))
                                        current id-set))]
    {:state (cond-> (view-assoc state show-id :selection new-selection)
              (= :replace (or mode :replace)) (update-in (view-path show-id) dissoc :range))}))

(defn- handle-clear-selection
  "Clear all selected items, and the range."
  [{:keys [show-id state]}]
  {:state (-> (view-assoc state show-id :selection #{})
              (update-in (view-path show-id) dissoc :range))})

(defn- handle-delete-selection
  "Delete the selected clips. No-op when nothing is selected."
  [{:keys [show-id state]}]
  (let [selection (view-get state show-id :selection)]
    (if (empty? selection)
      {:state state}
      (op-effects state show-id {:op :delete-clips :clip-ids selection}))))

(defn- handle-select-track
  "Set the currently selected track ID."
  [{:keys [show-id track-id state]}]
  {:state (select-track-in-sidebar state show-id track-id)})

(defn- handle-set-cursor-beat
  "Set the timeline cursor beat position, snapping if enabled."
  [{:keys [show-id beat state]}]
  (let [snapped (max 0.0 (model/snap (or beat 0.0) (snap-opts state)))]
    {:state (view-assoc state show-id :cursor-beat snapped)}))


;; Takes and comping (plans/2026-12-02-performance-recording/03-takes-and-comping.md §7)


(defn- leaf-at [cue track-id]
  (let [t (model/find-track (:tracks cue []) track-id)]
    (when (model/leaf-track? t) t)))

(defn- take-of [cue track-id take-id]
  (some #(when (= take-id (:id %)) %) (:takes (leaf-at cue track-id))))

(defn- comp-effects
  "Comp take take-id of track-id onto its main lane over [start end], one
   undo step labelled \"Comp <take>\"; the state as it is when that changes
   nothing."
  [state show-id track-id take-id start end]
  (let [cue (show-at state show-id)
        new-state (apply-op-to-state state show-id {:op :comp :track-id track-id :take-id take-id
                                                    :start start :end end})]
    (cond-> {:state new-state}
      (not (identical? state new-state))
      (assoc :history/description
             (str "Comp " (takes/take-name (:takes (leaf-at cue track-id)) take-id))))))

(defn- handle-select-range
  "Select [start end] on a lane: the take :take-id's of leaf :track-id,
   while its lanes show, or with no :take-id its main lane. Snapped unless
   :snap? false; one under 1/16 beat selects nothing. A range clears the
   clip selection."
  [{:keys [show-id track-id take-id start end snap? state]}]
  (let [cue (show-at state show-id)
        track (leaf-at cue track-id)
        on-lane? (or (nil? take-id)
                     (and (:takes-shown? track) (take-of cue track-id take-id)))
        snap-to (fn [b] (max 0.0 (if (false? snap?) (double b) (model/snap b (snap-opts state)))))]
    (if (and track on-lane? (number? start) (number? end))
      (let [[a b] (sort [(snap-to start) (snap-to end)])]
        (if (>= (- (double b) (double a)) model/min-clip-length)
          {:state (-> state
                      (view-assoc show-id :range {:track-id track-id :take-id take-id :start a :end b})
                      (view-assoc show-id :selection #{}))}
          {:state state}))
      {:state state})))

(defn- handle-comp-range
  "Enter: comp the range's take onto its track's main lane over the
   range. The range and its take come from state, and the range stays."
  [{:keys [show-id state]}]
  (let [{:keys [track-id take-id start end]} (view-get state show-id :range)]
    (if (and take-id (take-of (show-at state show-id) track-id take-id))
      (comp-effects state show-id track-id take-id start end)
      {:state state})))

(defn- handle-swap-take
  "⌘↓ (:direction :next) and ⌘↑ (:prev): comp the next or the previous
   take that meets the range into it (takes/swap-take-id); a range on a
   lane moves to that take, one on the main lane stays."
  [{:keys [show-id direction state]}]
  (let [cue (show-at state show-id)
        {:keys [track-id take-id start end] :as sel-range} (view-get state show-id :range)
        track (when sel-range (leaf-at cue track-id))
        k (when (and track (or (nil? take-id) (take-of cue track-id take-id)))
            (takes/swap-take-id (:takes track) (:items cue []) track-id sel-range direction))]
    (if k
      (cond-> (comp-effects state show-id track-id k start end)
        take-id (update :state view-assoc show-id :range (assoc sel-range :take-id k)))
      {:state state})))

(defn- handle-comp-take-into-range
  "A click on a take lane while its track has a main-lane range: comp that
   take into the range (Live 21.6)."
  [{:keys [show-id track-id take-id state]}]
  (let [{:keys [start end] :as sel-range} (view-get state show-id :range)]
    (if (and sel-range (nil? (:take-id sel-range)) (= track-id (:track-id sel-range))
             (take-of (show-at state show-id) track-id take-id))
      (comp-effects state show-id track-id take-id start end)
      {:state state})))

(defn- handle-audition-take
  "Audition take :take-id of :track-id: that lane plays in place of the
   track's main lane while the editor shows this show; the same take
   again stops it. UI state, no undo step."
  [{:keys [show-id track-id take-id state]}]
  (if (take-of (show-at state show-id) track-id take-id)
    (let [audition (or (view-get state show-id :audition) {})]
      {:state (view-assoc state show-id :audition
                          (if (= take-id (get audition track-id))
                            (dissoc audition track-id)
                            (assoc audition track-id take-id)))})
    {:state state}))


;; Loop


(defn- handle-toggle-loop
  "Toggle the loop enabled state of the show."
  [{:keys [show-id state]}]
  (let [enabled? (boolean (get-in state (conj (chain-path show-id) :loop :enabled?)))]
    (op-effects state show-id {:op :set-loop :enabled? (not enabled?)})))


;; Clip timing


(defn- handle-nudge-selection
  "Move all selected clips by delta-beats (arrow keys). Bursts coalesce."
  [{:keys [show-id delta-beats state]}]
  (let [selection (view-get state show-id :selection)]
    (assoc (op-effects state show-id {:op :move-clips :clip-ids selection :delta delta-beats})
           :history/coalesce-key [:timeline/nudge-selection show-id])))


;; Tracks


(defn- handle-update-tracks
  "Replaces the entire tracks vector of the show.
   This is the callback fired by the `list-editor` component when tracks
   are grouped, reordered, deleted, or pasted. Clips on tracks that no
   longer exist are deleted in the same edit (decision D4)."
  [{:keys [show-id items state]}]
  (let [path (chain-path show-id)
        old-tracks (get-in state (conj path :tracks) [])
        new-tracks (vec items)
        removed (reduce disj (model/leaf-track-ids old-tracks) (model/leaf-track-ids new-tracks))
        orphan-ids (into #{}
                         (comp (filter #(contains? removed (:track-id %))) (map :id))
                         (get-in state (conj path :items) []))]
    {:state (cond-> (assoc-in state (conj path :tracks) new-tracks)
              (seq orphan-ids)
              (-> (update-in (conj path :items) list-helpers/remove-by-ids orphan-ids)
                  (view-assoc show-id :selection
                              (reduce disj (view-get state show-id :selection) orphan-ids))))}))

(defn- handle-set-track-muted
  "Mute or unmute a track or folder (a muted folder mutes everything in it).
   :muted? is a live field (state.history/live-item-paths): not undoable and
   not an unsaved change, but saved with the project."
  [{:keys [show-id track-id muted? state]}]
  (op-effects state show-id {:op :set-track-muted :track-id track-id :muted? muted?}))

(defn- handle-set-track-target
  "Set or clear (nil, :inherit) the target of a track or folder (zones plan
   Z4)."
  [{:keys [show-id track-id target state]}]
  (op-effects state show-id {:op :set-track-target :id track-id :target target}))

(defn- handle-set-clip-target
  "Set or clear (nil, :inherit) a clip's own target (zones plan Z4)."
  [{:keys [show-id item-id target state]}]
  (op-effects state show-id {:op :set-clip-target :id item-id :target target}))

(defn- handle-add-track
  "Append a track and select it. Optional :target sets where its clips go;
   without it the track inherits (its folder's, or the show's)."
  [{:keys [show-id target state]}]
  (let [track-id (random-uuid)
        effects (op-effects state show-id {:op :add-track :track-id track-id :target target})]
    (update effects :state select-track-in-sidebar show-id track-id)))

(defn- handle-add-folder
  "Append a track folder. Optional :target sets where its tracks' clips go."
  [{:keys [show-id target state]}]
  (op-effects state show-id {:op :add-folder :target target}))


;; The footer: the show's name and target


(defn- handle-set-name
  "Set the show's :name; \"\" (or none) removes it. Ends the dialog's name
   edit, as :cue-chain/set-name does."
  [{:keys [show-id name state]}]
  {:state (-> state
              (update-in (chain-path show-id) #(if (seq name) (assoc % :name name) (dissoc % :name)))
              (assoc-in [:ui :dialogs :timeline-cue-editor :editing-name?] false))})

(defn- handle-set-cue-target
  "Set the show's own target (:target), in normal form; :inherit or none
   clears it, so the show follows the show default, then All. A show has no
   grid column."
  [{:keys [show-id target state]}]
  (op-effects state show-id {:op :set-cue-target
                             :target (when-not (= :inherit target) (targets/normalize-target target))}))


;; Add Panel (preset/effect addition from timeline)


(defn- handle-toggle-add-panel
  "Toggle the bottom add-content panel open/closed."
  [{:keys [state]}]
  {:state (prefs-assoc state [:add-panel :open?] (not (prefs-get state [:add-panel :open?])))})

(defn- handle-set-add-panel-tab
  "Set the active tab in the add panel's preset or effect bank.
   :panel is :preset or :effect, :tab-id is the category keyword."
  [{:keys [panel tab-id state]}]
  {:state (prefs-assoc state [:add-panel (if (= panel :effect) :effect-tab :preset-tab)] tab-id)})

(defn- handle-add-preset-to-track
  "Add a preset clip at :start (default: the cursor) on :track-id (resolved
   to a leaf; default: the first leaf), on its take :take-id when given.
   Moves the cursor to the clip's end and selects the new clip."
  [{:keys [show-id item-id track-id take-id start state]}]
  (let [clip-id (random-uuid)
        cursor (view-get state show-id :cursor-beat)
        new-state (apply-op-to-state state show-id (cond-> {:op :add-clip :clip-id clip-id :preset-id item-id
                                                            :track-id track-id :start (or start cursor 0.0)}
                                                     take-id (assoc :take-id take-id)))
        clip (list-helpers/find-by-id (get-in new-state (conj (chain-path show-id) :items) []) clip-id)]
    (if-not clip
      {:state state}
      {:state (-> new-state
                  (view-assoc show-id :cursor-beat (model/clip-end clip))
                  (view-assoc show-id :selection #{clip-id})
                  (select-track-in-sidebar show-id (:track-id clip)))
       :history/description "Add Clip"})))

(def ^:private effectless-types
  "Items that take no effect: a press, a curve, a blackout. An :fx item's
   effects are its content (PR-P)."
  #{:press :automation :blackout})

(defn- handle-add-effect-to-timeline-item
  "Add the effect :item-id to the clip :target-item-id, or the track or
   folder :target-track-id, with its definition's default params as they
   are when the event is handled (effects/get-default-params: a bank click
   or drop carries the id alone, reactivity plan 17). Optional :index
   inserts at that position instead of appending. :select-target? (drops
   from the browser) also selects the target, as pressing it on the canvas
   would. No target, an id no effect has, or an item that makes no light
   of its own but an :fx item (a press, a curve, a blackout): nothing
   happens."
  [{:keys [show-id item-id target-item-id target-track-id index select-target? state]}]
  (if-let [params (when (and (or target-item-id target-track-id)
                             (not (and target-item-id
                                       (contains? effectless-types
                                                  (:type (list-helpers/find-by-id (:items (show-at state show-id) []) target-item-id))))))
                    (effects/get-default-params item-id))]
    (let [result (op-effects state show-id
                             (cond-> {:op :add-effect
                                      :effect-id item-id
                                      :params params}
                               target-item-id (assoc :clip-id target-item-id)
                               (not target-item-id) (assoc :track-id target-track-id)
                               (some? index) (assoc :index index)))]
      (if (and select-target? (not (identical? state (:state result))))
        (update result :state
                (fn [s]
                  (if target-item-id
                    (let [clip (list-helpers/find-by-id (get-in s (conj (chain-path show-id) :items) []) target-item-id)]
                      (-> (view-assoc s show-id :selection #{target-item-id})
                          (select-track-in-sidebar show-id (:track-id clip))))
                    (-> (view-assoc s show-id :selection #{})
                        (select-track-in-sidebar show-id target-track-id)))))
        result))
    {:state state}))


;; Transport: play / pause / stop / seek one show.
;; These only touch [:playback ...] and the per-show cursor, so they're never
;; undo steps and never mark the project unsaved. The show plays under its
;; playback key, (shows/play-key show-id).


(defn- unless-chasing [handler {:keys [show-id state] :as event}]
  (if (playback/chases? (show-at state show-id))
    {:state state}
    (handler event)))

(defn- active-timing [state show-id]
  (get-in state [:playback :active-cues (shows/play-key show-id)]))

(defn- start-beat
  "Where Play starts: :from, else the cursor, inside the show
   (playback/seek-beat); at its end, a timeline that doesn't loop starts
   from 0."
  [state show-id from]
  (let [cue (show-at state show-id)
        beat (playback/seek-beat cue (or from (view-get state show-id :cursor-beat) 0.0))
        length (model/effective-length cue)]
    (if (and (not (get-in cue [:loop :enabled?])) (pos? length) (>= beat length))
      0.0
      beat)))

(defn- handle-play
  "Play show :show-id from :from (default: the cursor), as a new run.
   Paused: resume (seeking to :from if given). Playing: seek to :from.
   A seek stops at the show's ends (playback/seek-beat). The show clock
   does the moving; this only writes the intent."
  [{:keys [show-id from state]}]
  (let [k (shows/play-key show-id)]
    {:state
     (if (nil? (active-timing state show-id))
       (update state :playback cue-timing/activate-cue k (random-uuid)
               {:timeline? true :start-beat (start-beat state show-id from)})
       (update-in state [:playback :active-cues k]
                  (fn [i]
                    (cond-> (assoc i :paused? false :timeline? true)
                      (some? from) (cue-timing/request-seek (playback/seek-beat (show-at state show-id) from)
                                                            (random-uuid))))))}))

(defn- handle-pause
  "Pause or resume the playing show. No-op when it isn't playing."
  [{:keys [show-id state]}]
  {:state (if (active-timing state show-id)
            (update-in state [:playback :active-cues (shows/play-key show-id) :paused?] not)
            state)})

(defn- handle-toggle-play
  "Play/pause button and Space: pause while playing, otherwise play."
  [{:keys [show-id state] :as event}]
  (let [timing (active-timing state show-id)]
    (if (and timing (not (:paused? timing)))
      (handle-pause event)
      (handle-play (dissoc event :from)))))

(defn- handle-stop
  "Stop the show. The cursor stays where it is."
  [{:keys [show-id state]}]
  {:state (update state :playback cue-timing/deactivate-cue (shows/play-key show-id))})

(defn- handle-seek
  "Move the cursor to :beat; a playing (or paused) show jumps there too, at
   the show clock's next tick, but no further than its ends
   (playback/seek-beat), so a paused one seeked past its end waits at its
   end. The cursor may stay past the end, where a lane press can put it."
  [{:keys [show-id beat state]}]
  (let [beat (max 0.0 (double (or beat 0.0)))]
    {:state (cond-> (view-assoc state show-id :cursor-beat beat)
              (active-timing state show-id)
              (update-in [:playback :active-cues (shows/play-key show-id)]
                         cue-timing/request-seek (playback/seek-beat (show-at state show-id) beat) (random-uuid)))}))

(defn- handle-set-ruler-mode
  "Ruler labels: :bars (bar.beat) or :time (show timecode)."
  [{:keys [mode state]}]
  {:state (prefs-assoc state [:ruler-mode] (if (= mode :time) :time :bars))})


;; Pipeline middleware


(defn- restores-history?
  "Undo/redo restore a snapshot exactly; normalizing it again could differ
   from the saved baseline (e.g. a fresh track id)."
  [{:keys [event/type]}]
  (or (#{:edit/undo :edit/redo} type)
      (= "history" (some-> type namespace))))

(defn- versioned
  "state with the cue at cell following timecode as the next version."
  [state cell]
  (let [n (get-in state [:playback :chase-sources :next] 1)]
    (-> state
        (assoc-in [:playback :chase-sources :cells cell] n)
        (assoc-in [:playback :chase-sources :next] (inc n)))))

(defn- unversioned
  "state with no version for cell, whose cue is gone or doesn't follow
   timecode, and without the chase marker there that still followed the old
   one, stopped as any cue stops (cue-timing/deactivate-cue: the last one
   stops the transport). Another intent there (a run the same edit started
   or moved in) stays."
  [state cell]
  (cond-> state
    (contains? (get-in state [:playback :chase-sources :cells]) cell)
    (update-in [:playback :chase-sources :cells] dissoc cell)

    (:chasing? (get-in state [:playback :active-cues cell]))
    (update :playback cue-timing/deactivate-cue cell)))

(def ^:private cue-domains
  "Where the cues that can follow timecode live, each with the playback key
   of one of its entries: the library's shows, and the grid's cues (an older
   file's grid timeline still plays from its cell)."
  [[[:chains :shows] shows/play-key]
   [[:chains :cue-chains] identity]])

(defn- followers
  "{playback key 0} for every cue in state that follows timecode."
  [state]
  (into {}
        (for [[path key-of] cue-domains
              [k cue] (get-in state path)
              :when (playback/chases? cue)]
          [(key-of k) 0])))

(defn reconcile-chase-sources
  "after, the state an event left (normalized, or as undo or redo restored
   it), with [:playback :chase-sources] following its cues (reactivity plan
   15): every cue the event changed (not identical? to before's), a show in
   [:chains :shows] or a grid cue in [:chains :cue-chains], that follows
   timecode gets the next version under its playback key, even one equal to
   the cue it replaced; one gone or not following loses its version, and
   its chase marker goes (unversioned), so the next toggle or editor Play
   finds the key free before any tick. The show clock chases a cue only at
   its current version (show-time/step), so an old episode never draws a
   new cue. A follower's marker stays for the clock to rebind or retire.
   Other keys keep theirs; :next never goes back. A new show (another
   [:project :document-id]: New, Open) starts its followers at 0."
  [before after]
  (if (not= (h/document-id before) (h/document-id after))
    (assoc-in after [:playback :chase-sources]
              {:next (get-in after [:playback :chase-sources :next] 1)
               :cells (followers after)})
    (reduce (fn [state [path key-of]]
              (let [old (get-in before path)
                    new (get-in after path)]
                (if (identical? old new)
                  state
                  (reduce (fn [state k]
                            (let [cue (get new k ::none)]
                              (cond
                                (identical? cue (get old k ::none)) state
                                (playback/chases? (get new k)) (versioned state (key-of k))
                                :else (unversioned state (key-of k)))))
                          state
                          (distinct (concat (keys new) (keys old)))))))
            after
            cue-domains)))

(defn- normalize-domain
  "after with the timelines of the cue domain at path the event changed
   normalized (model/normalize-timeline-cues); identical when none needs it."
  [before after path]
  (let [old (get-in before path)
        new (get-in after path)]
    (if (identical? old new)
      after
      (let [normalized (model/normalize-timeline-cues old new)]
        (if (identical? normalized new)
          after
          (assoc-in after path normalized))))))

(defn- fit-loops
  "after with each timeline at path that the event changed keeping its
   switched-on loop inside it (model/loops-inside); identical when none
   needs it."
  [before after path]
  (let [old (get-in before path)
        new (get-in after path)]
    (if (identical? old new)
      after
      (let [trimmed (model/loops-inside old new)]
        (if (identical? trimmed new)
          after
          (assoc-in after path trimmed))))))

(defn- turn-off-reason
  "Why a show's sync went off, after its title: \"needs a BPM\"…"
  [shows {:keys [reason with]}]
  (case reason
    :no-track "needs a track"
    :no-bpm "needs a BPM"
    :empty "empty"
    :overlap (str "overlaps '" (shows/title (get shows with)) "'")))

(defn- turn-off-text
  "The notice for the shows whose sync an edit turned off: off is
   invalid-sync-ids' [[id problem] …], shows the library before the
   turn-off (07 §4.2). Timecode alone reads \"Timecode off\", the CDJs
   alone \"CDJ sync off\", a mix \"Sync off\"."
  [shows off]
  (let [sources (set (map (fn [[id]] (get-in shows [id :timeline/chase])) off))
        what (cond (= #{:mtc} sources) "Timecode off"
                   (= #{:djlink} sources) "CDJ sync off"
                   :else "Sync off")]
    (if (= 1 (count off))
      (let [[id {:keys [reason with range]}] (first off)]
        (str what " for '" (shows/title (get shows id)) "': "
             (case reason
               :no-track "it needs a track"
               :no-bpm "it needs a BPM"
               :empty "it is empty"
               :overlap (str "it now overlaps '" (shows/title (get shows with)) "' ("
                             (shows/tc-range-text range) ")"))))
      (str what " for " (count off) " shows: "
           (str/join ", " (map (fn [[id p]] (str "'" (shows/title (get shows id)) "' (" (turn-off-reason shows p) ")"))
                               off))))))

(defn- turn-off-invalid
  "TS-6 and RK-8 after an edit: [library' off], library' the library (new)
   with the sync turned off for each show the edit changed (not identical?
   to old's) that now can't keep it (a timecode show overlapping another,
   or lost its BPM or length; a CDJ show that lost its track, BPM or
   length), off those as invalid-sync-ids' pairs."
  [old new]
  (if (identical? old new)
    [new []]
    (let [changed (keep (fn [[id show]] (when-not (identical? show (get old id)) id)) new)
          off (shows/invalid-sync-ids new changed)]
      [(reduce (fn [m [id]] (update m id dissoc :timeline/chase)) new off) off])))

(defn wrap-normalize-timelines
  "Middleware: after the handler runs, enforce the timeline invariants
   (model/normalize-timeline-cue) on every show and every cue chain the
   event changed, keep each one's switched-on loop inside it (fit-loops:
   loop edits stop at its end, Loop on fits the loop in, a show made
   shorter trims it), turn the sync off for
   each show the edit left breaking
   TS-6 or RK-8 (turn-off-invalid: it overlaps another, or lost its BPM,
   its length or, following the CDJs, its track),
   saying so in a notice merged into the handler's (h/merge-notice), and
   follow the change with the versions of the cues that follow timecode
   (reconcile-chase-sources), which also drops a turned-off show's chase
   marker in this same event, and find the loaded CDJ decks' shows again
   when the library's track identities changed (djlink/rematch-decks: an
   import, an edit, a delete; rekordbox plan R5). Undo and redo restore theirs as they were
   (not normalized again, no turn-off, no loop fitted), and are versioned
   too, as is a new show (New, Open: no turn-off and no loop fitted either,
   so Open leaves the file saved, an old file's loop past its end too).
   Every edit to a show passes here, whichever handler made it (the
   timeline's ops, a track list's change that deletes the clips on a track,
   any later one), so none leaves a switched-on loop past its show's end.
   Runs innermost, so undo snapshots and the unsaved flag see normalized
   state, the turn-off and the loop's fit in the edit's own step. Events
   that touch neither or replace the document only pay two identical?
   checks and a document id comparison."
  [handler]
  (fn [event]
    (let [effects (handler event)
          before (:state event)
          after (:state effects)]
      (if (or (nil? after)
              (and (every? (fn [[path]] (identical? (get-in before path) (get-in after path))) cue-domains)
                   (= (h/document-id before) (h/document-id after))))
        effects
        (let [restore? (restores-history? event)
              as-saved? (or restore? (not= (h/document-id before) (h/document-id after)))
              normalized (if restore?
                           after
                           (reduce (fn [s [path]] (normalize-domain before s path)) after cue-domains))
              fitted (if as-saved?
                       normalized
                       (reduce (fn [s [path]] (fit-loops before s path)) normalized cue-domains))
              library (get-in fitted [:chains :shows])
              [library' off] (if as-saved?
                               [library []]
                               (turn-off-invalid (get-in before [:chains :shows]) library))
              checked (if (seq off) (assoc-in fitted [:chains :shows] library') fitted)
              after' (-> (reconcile-chase-sources before checked)
                         (djlink/rematch-decks (get-in before [:chains :shows])))
              effects' (if (identical? after' after) effects (assoc effects :state after'))]
          (if (seq off)
            (h/merge-notice effects' before (turn-off-text library off) :warning)
            effects'))))))


;; Public API


(def ^:private show-handlers
  "The events that address a show, by type: each runs with the event's
   :show-id (event-show), and only when that show is there."
  {;; Selection
   :timeline/select-items handle-select-items
   :timeline/clear-selection handle-clear-selection
   :timeline/delete-selection handle-delete-selection
   :timeline/select-track handle-select-track
   :timeline/set-cursor-beat handle-set-cursor-beat

   ;; Item timing
   :timeline/nudge-selection handle-nudge-selection

   ;; Loop timing
   :timeline/toggle-loop handle-toggle-loop

   ;; Edits as data
   :timeline/apply-op handle-apply-op
   :timeline/quantize-selection handle-quantize-selection

   ;; Takes and comping
   :timeline/select-range handle-select-range
   :timeline/comp-range handle-comp-range
   :timeline/swap-take handle-swap-take
   :timeline/comp-take-into-range handle-comp-take-into-range
   :timeline/audition-take handle-audition-take
   :timeline/apply-quantize-settings handle-apply-quantize-settings

   ;; Transport. A show following MIDI timecode ignores them: the timecode
   ;; drives it
   :timeline/play (partial unless-chasing handle-play)
   :timeline/pause (partial unless-chasing handle-pause)
   :timeline/toggle-play (partial unless-chasing handle-toggle-play)
   :timeline/stop (partial unless-chasing handle-stop)
   :timeline/seek (partial unless-chasing handle-seek)

   ;; Track CRUD
   :timeline/update-tracks handle-update-tracks
   :timeline/set-track-muted handle-set-track-muted
   :timeline/add-track handle-add-track
   :timeline/add-folder handle-add-folder
   :timeline/set-track-target handle-set-track-target
   :timeline/set-clip-target handle-set-clip-target

   ;; Add panel
   :timeline/add-preset-to-track handle-add-preset-to-track
   :timeline/add-effect-to-item handle-add-effect-to-timeline-item

   ;; The footer
   :timeline/set-name handle-set-name
   :timeline/set-cue-target handle-set-cue-target})

(defn- handle-show-event
  "Run handler on the event's show (event-show). A show that isn't there,
   or none named: nothing changes."
  [handler {:keys [state] :as event}]
  (let [show-id (event-show event)]
    (if (show-at state show-id)
      (handler (assoc event :show-id show-id))
      {:state state})))

(defn handle
  "Dispatch timeline events to their handlers.
   
   Accepts events with :event/type in the :timeline/* namespace."
  [{:keys [event/type] :as event}]
  (if-let [handler (show-handlers type)]
    (handle-show-event handler event)
    (case type
      ;; View controls and editor preferences: no show
      :timeline/set-snap (handle-set-snap event)
      :timeline/toggle-inspector (handle-toggle-inspector event)
      :timeline/set-detail-height (handle-set-detail-height event)
      :timeline/set-ruler-mode (handle-set-ruler-mode event)
      :timeline/toggle-add-panel (handle-toggle-add-panel event)
      :timeline/set-add-panel-tab (handle-set-add-panel-tab event)
      :timeline/set-quantize (handle-set-quantize event)
      :timeline/open-quantize-settings (handle-open-quantize-settings event)

      ;; Unknown event in this domain
      (do
        (log/warn "Unknown timeline event:" type)
        {}))))
