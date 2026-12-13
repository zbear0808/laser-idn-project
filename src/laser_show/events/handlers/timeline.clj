(ns laser-show.events.handlers.timeline
  "Event handlers for timeline editor operations.
   
   Handles:
   - View controls: snap, inspector and preset panel (the viewport itself is
     view-local in the editor; these handlers never touch JavaFX)
   - Item selection within the timeline
   - Item timing updates (start/duration), and a clip's params
     (:timeline/update-clip-param, :timeline/update-clip-color)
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
            [laser-show.common.util :as u]
            [laser-show.events.helpers :as h]
            [laser-show.animation.cue-timing :as cue-timing]
            [laser-show.animation.effects :as effects]
            [laser-show.animation.presets :as presets]
            [laser-show.events.handlers.chain.params :as params]
            [laser-show.events.handlers.djlink :as djlink-handlers]
            [laser-show.timeline.automation :as automation]
            [laser-show.timeline.editor-defaults :as editor-defaults]
            [laser-show.timeline.layout :as layout]
            [laser-show.timeline.playback :as playback]
            [laser-show.animation.item-tree :as item-tree]
            [laser-show.routing.targets :as targets]
            [laser-show.state.extractors :as ex]
            [laser-show.timeline.model :as model]
            [laser-show.timeline.quantize :as quantize]
            [laser-show.timeline.shows :as shows]
            [laser-show.timeline.takes :as takes]
            [laser-show.timeline.timecode :as tc]))

(defn- view-path [show-id] [:ui :timeline-editor show-id])

(defn- tracks-list-id
  [show-id]
  [:timeline-tracks show-id])

(defn- view-get [state show-id k]
  (get (editor-defaults/view (get-in state (view-path show-id))) k))

(defn- view-assoc [state show-id k v]
  (assoc-in state (conj (view-path show-id) k) v))

(defn- prefs-get [state ks]
  (get-in state (into [:ui :timeline-prefs] ks)))

(defn- prefs-assoc [state ks v]
  (assoc-in state (into [:ui :timeline-prefs] ks) v))

(defn- select-track-in-sidebar [state show-id track-id]
  (update-in state [:list-ui (tracks-list-id show-id)] assoc
             :selected-ids (if track-id #{track-id} #{})
             :last-selected-id track-id))

(defn- event-show
  [{:keys [show-id state]}]
  (or show-id (get-in state [:ui :dialogs :timeline-cue-editor :show-id])))

(defn- snap-opts
  [state]
  (prefs-get state [:snap]))

(defn- snap-item-beats
  [e]
  (when (vector? e)
    (cue-timing/finite (second e))))

(defn- handle-set-snap
  [{:keys [enabled? toggle? value state] :as event}]
  (let [{current-enabled? :enabled? current-value :value :as current} (snap-opts state)
        e (:fx/event event)
        snap {:enabled? (if toggle?
                          (not current-enabled?)
                          (h/first-some enabled? (when (boolean? e) e) current-enabled?))
              :value (h/first-some value (snap-item-beats e) current-value)}]
    {:state (if (= snap current) state (prefs-assoc state [:snap] snap))}))

(defn- handle-toggle-draw-mode
  [{:keys [state show-id]}]
  {:state (view-assoc state show-id :draw-mode? (not (view-get state show-id :draw-mode?)))})

(defn- handle-toggle-inspector
  [{:keys [state]}]
  {:state (prefs-assoc state [:inspector-open?] (not (prefs-get state [:inspector-open?])))})

(defn- handle-set-detail-height
  [{:keys [height state]}]
  (let [h (layout/clamp-detail-height height)]
    {:state (if (= h (prefs-get state [:detail-height])) state (prefs-assoc state [:detail-height] h))}))

(defn- shown-lane-tracks
  [tracks]
  (into #{}
        (comp (filter #(and (model/leaf-track? %) (:takes-shown? %) (seq (:takes %)))) (map :id))
        (tree-seq model/track-group? #(:items % []) {:type :group :items tracks})))

(defn- keep-envelope-for
  [state show-id selection]
  (let [edit (view-get state show-id :automation-edit)]
    (if (and edit (not= selection #{(:clip-id edit)}))
      (update-in state (view-path show-id) dissoc :automation-edit)
      state)))

(defn- envelope-lane?
  [lane]
  (and (vector? lane) (= :envelope (first lane))))

(defn- lane-shown?
  [state show-id cue lane]
  (if (envelope-lane? lane)
    (let [[_ c e k] lane]
      (and (= {:clip-id c :effect-id e :key k} (view-get state show-id :automation-edit))
           (some? (automation/envelope-of cue c e k))))
    (model/curve-track? (model/find-track (:tracks cue) lane))))

(defn- prune-auto-selection
  [state show-id cue]
  (if-let [sel (view-get state show-id :auto-selection)]
    (let [lanes (filterv #(lane-shown? state show-id cue %) (:lanes sel))]
      (cond
        (= lanes (:lanes sel)) state
        (empty? lanes) (update-in state (view-path show-id) dissoc :auto-selection)
        :else (view-assoc state show-id :auto-selection (assoc sel :lanes lanes))))
    state))

(defn- set-selection
  [state show-id selection]
  (-> (view-assoc state show-id :selection selection)
      (keep-envelope-for show-id selection)
      (prune-auto-selection show-id (shows/show-at state show-id))))

(defn- prune-selection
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
        audition' (when (seq audition) (into {} (filter (fn [[t k]] (lane-ok? t k))) audition))
        edit (view-get state show-id :automation-edit)]
    (cond-> state
      (not= sel sel') (set-selection show-id sel')
      (not range-ok?) (update-in (view-path show-id) dissoc :range)
      (and (seq audition) (not= audition audition')) (view-assoc show-id :audition audition')
      (and edit (nil? (automation/envelope-of cue (:clip-id edit) (:effect-id edit) (:key edit))))
      (update-in (view-path show-id) dissoc :automation-edit)
      true (prune-auto-selection show-id cue))))

(defn- apply-op-to-state
  [state show-id op]
  (if-let [cue (shows/show-at state show-id)]
    (let [cue' (model/apply-op cue op {:snap (snap-opts state)})]
      (if (identical? cue cue')
        state
        (-> state
            (assoc-in (shows/show-path show-id) cue')
            (prune-selection show-id cue'))))
    state))

(defn- op-effects
  [state show-id op]
  (let [new-state (apply-op-to-state state show-id op)]
    (cond-> {:state new-state}
      (not (identical? state new-state)) (assoc :history/description (model/op-label op)))))

(defn- handle-apply-op
  [{:keys [show-id op state]}]
  (if (contains? model/op-types (:op op))
    (op-effects state show-id op)
    (do (log/warn "Unknown timeline op:" (:op op))
        {:state state})))

(defn- handle-set-effect-enabled
  [{:keys [show-id op state] :as event}]
  (op-effects state show-id (assoc op :op :set-effect-enabled :enabled? (true? (:fx/event event)))))

(defn- handle-set-tc-fps
  [{:keys [show-id state] :as event}]
  (let [f (:fx/event event)]
    (if (and (tc/frame-rate? f) (not (== f (tc/cue-fps (shows/show-at state show-id)))))
      (op-effects state show-id {:op :set-tc-fps :fps f})
      {:state state})))

(defn- quantize-prefs [state]
  (quantize/normalize-settings (prefs-get state [:quantize])))

(defn- quantize-selection
  [state show-id]
  (let [selection (view-get state show-id :selection)
        {:keys [grid amount starts? ends?]} (quantize-prefs state)]
    (if (empty? selection)
      {:state state}
      (op-effects state show-id {:op :quantize :clip-ids selection
                                 :grid (quantize/resolve-grid grid (:value (snap-opts state)))
                                 :amount amount :starts? starts? :ends? ends?}))))

(defn- handle-quantize-selection
  [{:keys [show-id state]}]
  (quantize-selection state show-id))

(defn- handle-apply-quantize-settings
  [{:keys [show-id state]}]
  (if (get-in state [:ui :dialogs :timeline-cue-editor :open?])
    (update (quantize-selection state show-id) :state
            assoc-in [:ui :dialogs :quantize-settings :open?] false)
    {:state state}))

(defn- handle-set-quantize
  [{:keys [state] :as event}]
  (let [given (select-keys event [:grid :amount :starts? :ends? :record])]
    {:state (prefs-assoc state [:quantize]
                         (quantize/normalize-settings (merge (quantize-prefs state) given)))}))

(defn- handle-open-quantize-settings
  [{:keys [state]}]
  {:state (assoc-in state [:ui :dialogs :quantize-settings :open?] true)})

(defn- handle-edit-envelope
  [{:keys [show-id clip-id effect-instance-id param-key state]}]
  (if (automation/envelope-of (shows/show-at state show-id) clip-id effect-instance-id param-key)
    {:state (-> state
                (set-selection show-id #{clip-id})
                (view-assoc show-id :automation-edit {:clip-id clip-id :effect-id effect-instance-id :key param-key}))}
    {:state state}))

(defn- handle-close-envelope
  [{:keys [show-id state]}]
  {:state (-> (update-in state (view-path show-id) dissoc :automation-edit)
              (prune-auto-selection show-id (shows/show-at state show-id)))})

(defn- handle-select-automation
  [{:keys [show-id lanes start end snap? extend? state]}]
  (let [cue (shows/show-at state show-id)
        snap (if snap? #(max 0.0 (model/snap % (snap-opts state))) #(max 0.0 (double %)))
        given {:lanes (vec (distinct lanes)) :start (snap (min (double start) (double end))) :end (snap (max (double start) (double end)))}
        current (when extend? (view-get state show-id :auto-selection))
        sel (if current
              {:lanes (vec (distinct (concat (:lanes current) (:lanes given))))
               :start (min (double (:start current)) (double (:start given)))
               :end (max (double (:end current)) (double (:end given)))}
              given)
        sel (update sel :lanes (fn [ls] (filterv #(lane-shown? state show-id cue %) ls)))]
    {:state (if (and (seq (:lanes sel)) (< (double (:start sel)) (double (:end sel))))
              (view-assoc state show-id :auto-selection sel)
              (update-in state (view-path show-id) dissoc :auto-selection))}))

(defn- lane-delete
  [cue lane start end]
  (if (envelope-lane? lane)
    (let [[_ c e k] lane]
      (when-let [{:keys [clip]} (automation/envelope-of cue c e k)]
        (let [o (takes/origin clip)]
          {:op :set-envelope :clip-id c :effect-instance-id e :param-key k
           :edit :replace :span [(- (double start) o) (- (double end) o)] :points []})))
    (when-let [item (automation/governing (filterv #(and (= lane (:track-id %)) (nil? (:take-id %))) (:items cue)) start)]
      (let [o (takes/origin item)]
        {:op :set-automation-points :clip-id (:id item)
         :edit :replace :span [(- (double start) o) (- (double end) o)] :points []}))))

(defn- handle-delete-automation-selection
  [{:keys [show-id state]}]
  (let [cue (shows/show-at state show-id)
        {:keys [lanes start end]} (view-get state show-id :auto-selection)
        edits (into [] (keep #(lane-delete cue % start end)) lanes)]
    (if (seq edits)
      (op-effects state show-id {:op :edit-automation :edits edits})
      {:state state})))

(defn- handle-clear-automation-selection
  [{:keys [show-id state]}]
  {:state (update-in state (view-path show-id) dissoc :auto-selection)})

(defn- handle-automate-track-param
  [{:keys [show-id track-id effect-instance-id param-key state]}]
  (let [cue (shows/show-at state show-id)
        param {:effect effect-instance-id :key param-key}
        curves (filterv #(= param (:param %)) (:items cue))
        spec (model/curve-param-spec (model/track-effect-owners (:tracks cue)) param)
        fx (when spec (item-tree/find-by-id (:effects (model/find-track (:tracks cue) track-id)) effect-instance-id))]
    (cond
      (seq curves)
      {:state (set-selection state show-id #{(:id (automation/governing curves (view-get state show-id :cursor-beat)))})}

      fx
      (let [clip-id (random-uuid)
            effects (op-effects state show-id {:op :add-param-curve :owner-id track-id :effect-instance-id effect-instance-id
                                               :param-key param-key :value (automation/static-value fx param-key spec)
                                               :track-id (random-uuid) :clip-id clip-id})]
        (cond-> effects
          (:history/description effects) (update :state set-selection show-id #{clip-id})))

      :else {:state state})))

(defn- handle-select-items
  [{:keys [show-id ids mode state]}]
  (let [mode (or mode :replace)
        current (view-get state show-id :selection)
        id-set (set ids)
        new-selection (case mode
                        :replace id-set
                        :add (into current id-set)
                        :toggle (reduce (fn [sel id]
                                          (if (contains? sel id)
                                            (disj sel id)
                                            (conj sel id)))
                                        current id-set))]
    {:state (cond-> (set-selection state show-id new-selection)
              (= :replace mode) (update-in (view-path show-id) dissoc :range))}))

(defn- handle-clear-selection
  [{:keys [show-id state]}]
  {:state (-> (set-selection state show-id #{})
              (update-in (view-path show-id) dissoc :range))})

(defn- handle-delete-selection
  [{:keys [show-id state]}]
  (let [selection (view-get state show-id :selection)]
    (if (empty? selection)
      {:state state}
      (op-effects state show-id {:op :delete-clips :clip-ids selection}))))

(defn- handle-select-track
  [{:keys [show-id track-id state]}]
  {:state (select-track-in-sidebar state show-id track-id)})

(defn- handle-set-cursor-beat
  [{:keys [show-id beat state]}]
  (let [snapped (max 0.0 (model/snap beat (snap-opts state)))]
    {:state (view-assoc state show-id :cursor-beat snapped)}))

(defn- leaf-at [cue track-id]
  (let [t (model/find-track (:tracks cue []) track-id)]
    (when (model/leaf-track? t) t)))

(defn- take-of [cue track-id take-id]
  (u/seek #(= take-id (:id %)) (:takes (leaf-at cue track-id))))

(defn- comp-effects
  [state show-id track-id take-id start end]
  (let [cue (shows/show-at state show-id)
        new-state (apply-op-to-state state show-id {:op :comp :track-id track-id :take-id take-id
                                                    :start start :end end})]
    (cond-> {:state new-state}
      (not (identical? state new-state))
      (assoc :history/description
             (str "Comp " (takes/take-name (:takes (leaf-at cue track-id)) take-id))))))

(defn- handle-select-range
  [{:keys [show-id track-id take-id start end snap? state]}]
  (let [cue (shows/show-at state show-id)
        track (leaf-at cue track-id)
        on-lane? (or (nil? take-id)
                     (and (:takes-shown? track) (take-of cue track-id take-id)))
        snap-to (fn [b] (max 0.0 (if (false? snap?) (double b) (model/snap b (snap-opts state)))))]
    (if (and track on-lane? (number? start) (number? end))
      (let [[a b] (sort [(snap-to start) (snap-to end)])]
        (if (>= (- (double b) (double a)) model/min-clip-length)
          {:state (-> state
                      (view-assoc show-id :range {:track-id track-id :take-id take-id :start a :end b})
                      (set-selection show-id #{}))}
          {:state state}))
      {:state state})))

(defn- handle-comp-range
  [{:keys [show-id state]}]
  (let [{:keys [track-id take-id start end]} (view-get state show-id :range)]
    (if (and take-id (take-of (shows/show-at state show-id) track-id take-id))
      (comp-effects state show-id track-id take-id start end)
      {:state state})))

(defn- handle-swap-take
  [{:keys [show-id direction state]}]
  (let [cue (shows/show-at state show-id)
        {:keys [track-id take-id start end] :as sel-range} (view-get state show-id :range)
        track (when sel-range (leaf-at cue track-id))
        k (when (and track (or (nil? take-id) (take-of cue track-id take-id)))
            (takes/swap-take-id (:takes track) (:items cue []) track-id sel-range direction))]
    (if k
      (cond-> (comp-effects state show-id track-id k start end)
        take-id (update :state view-assoc show-id :range (assoc sel-range :take-id k)))
      {:state state})))

(defn- handle-comp-take-into-range
  [{:keys [show-id track-id take-id state]}]
  (let [{:keys [start end] :as sel-range} (view-get state show-id :range)]
    (if (and sel-range (nil? (:take-id sel-range)) (= track-id (:track-id sel-range))
             (take-of (shows/show-at state show-id) track-id take-id))
      (comp-effects state show-id track-id take-id start end)
      {:state state})))

(defn- handle-audition-take
  [{:keys [show-id track-id take-id state]}]
  (if (take-of (shows/show-at state show-id) track-id take-id)
    (let [audition (or (view-get state show-id :audition) {})]
      {:state (view-assoc state show-id :audition
                          (if (= take-id (get audition track-id))
                            (dissoc audition track-id)
                            (assoc audition track-id take-id)))})
    {:state state}))

(defn- handle-toggle-loop
  [{:keys [show-id state]}]
  (let [enabled? (boolean (get-in state (conj (shows/show-path show-id) :loop :enabled?)))]
    (op-effects state show-id {:op :set-loop :enabled? (not enabled?)})))

(defn- handle-nudge-selection
  [{:keys [show-id delta-beats state]}]
  (let [selection (view-get state show-id :selection)]
    (assoc (op-effects state show-id {:op :move-clips :clip-ids selection :delta delta-beats})
           :history/coalesce-key [:timeline/nudge-selection show-id])))

(defn- handle-update-tracks
  [{:keys [show-id items state]}]
  (let [path (shows/show-path show-id)
        old-tracks (get-in state (conj path :tracks) [])
        new-tracks (vec items)
        removed (reduce disj (model/leaf-track-ids old-tracks) (model/leaf-track-ids new-tracks))
        orphan-ids (into #{}
                         (comp (filter #(contains? removed (:track-id %))) (map :id))
                         (get-in state (conj path :items) []))]
    {:state (cond-> (assoc-in state (conj path :tracks) new-tracks)
              (seq orphan-ids)
              (-> (update-in (conj path :items) item-tree/remove-by-ids orphan-ids)
                  (set-selection show-id (reduce disj (view-get state show-id :selection) orphan-ids))))}))

(defn- handle-set-track-target
  [{:keys [show-id track-id target state]}]
  (op-effects state show-id {:op :set-track-target :id track-id :target target}))

(defn- handle-set-clip-target
  [{:keys [show-id item-id target state]}]
  (op-effects state show-id {:op :set-clip-target :id item-id :target target}))

(defn- handle-add-track
  [{:keys [show-id target state]}]
  (let [track-id (random-uuid)
        effects (op-effects state show-id {:op :add-track :track-id track-id :target target})]
    (update effects :state select-track-in-sidebar show-id track-id)))

(defn- handle-add-folder
  [{:keys [show-id target state]}]
  (op-effects state show-id {:op :add-folder :target target}))

(defn- handle-set-name
  [{:keys [show-id name state]}]
  {:state (-> state
              (update-in (shows/show-path show-id) #(if (seq name) (assoc % :name name) (dissoc % :name)))
              (assoc-in [:ui :dialogs :timeline-cue-editor :editing-name?] false))})

(defn- handle-set-cue-target
  [{:keys [show-id target state]}]
  (op-effects state show-id {:op :set-cue-target
                             :target (when-not (= :inherit target) (targets/normalize-target target))}))

(defn- handle-toggle-add-panel
  [{:keys [state]}]
  {:state (prefs-assoc state [:add-panel :open?] (not (prefs-get state [:add-panel :open?])))})

(defn- handle-set-add-panel-tab
  [{:keys [panel tab-id state]}]
  {:state (prefs-assoc state [:add-panel (if (= panel :effect) :effect-tab :preset-tab)] tab-id)})

(defn- clip-length
  [state show-id preset-id params]
  (some->> (presets/clip-beats preset-id params (playback/cue-bpm (shows/show-at state show-id) (ex/bpm state)))
           (max (double model/min-clip-length))))

(defn- handle-add-preset-to-track
  [{:keys [show-id item-id track-id take-id start params state]}]
  (let [clip-id (random-uuid)
        cursor (view-get state show-id :cursor-beat)
        length (clip-length state show-id item-id params)
        new-state (apply-op-to-state state show-id (cond-> {:op :add-clip :clip-id clip-id :preset-id item-id
                                                            :track-id track-id :start (or start cursor 0.0)}
                                                     take-id (assoc :take-id take-id)
                                                     (some? params) (assoc :params params)
                                                     (some? length) (assoc :length length)))
        clip (item-tree/find-by-id (get-in new-state (conj (shows/show-path show-id) :items) []) clip-id)]
    (if-not clip
      {:state state}
      {:state (-> new-state
                  (view-assoc show-id :cursor-beat (model/clip-end clip))
                  (set-selection show-id #{clip-id})
                  (select-track-in-sidebar show-id (:track-id clip)))
       :history/description "Add Clip"})))

(def ^:private clip-param-types
  #{:float :int :choice :bool :boolean :text})

(defn- clip-param-value
  [spec {:keys [text] :as event}]
  (if (contains? event :text)
    (h/parse-number-text text (:min event) (:max event) (:is-int? event))
    (params/param-value spec (h/first-some (:fx/event event) (:value event)))))

(defn- show-clip [state show-id clip-id]
  (item-tree/find-by-id (:items (shows/show-at state show-id) []) clip-id))

(defn- set-clip-params [state show-id clip-id new-params]
  (if (some? new-params)
    (op-effects state show-id {:op :set-clip-params :clip-id clip-id :params new-params})
    {:state state}))

(defn- handle-update-clip-param
  [{:keys [show-id clip-id param-key state] :as event}]
  (let [spec (params/item-param-spec (show-clip state show-id clip-id) param-key)
        value (when (and (some? spec) (contains? clip-param-types (:type spec :float)))
                (clip-param-value spec event))]
    (set-clip-params state show-id clip-id (when (some? value) {param-key value}))))

(defn- handle-update-clip-color
  [{:keys [show-id clip-id state] :as event}]
  (let [clip (show-clip state show-id clip-id)]
    (set-clip-params state show-id clip-id
                     (when-let [[r g b] (when (:color-group? (params/item-param-spec clip :red))
                                          (params/color-value event))]
                       {:red r :green g :blue b}))))

(defn- handle-add-effect-to-timeline-item
  [{:keys [show-id item-id target-item-id target-track-id index select-target? state]}]
  (if-let [params (when (and (or target-item-id target-track-id)
                             (not (and target-item-id
                                       (contains? takes/no-own-light-types
                                                  (:type (item-tree/find-by-id (:items (shows/show-at state show-id) []) target-item-id))))))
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
                    (let [clip (item-tree/find-by-id (get-in s (conj (shows/show-path show-id) :items) []) target-item-id)]
                      (-> (set-selection s show-id #{target-item-id})
                          (select-track-in-sidebar show-id (:track-id clip))))
                    (-> (set-selection s show-id #{})
                        (select-track-in-sidebar show-id target-track-id)))))
        result))
    {:state state}))

(defn- unless-chasing [handler {:keys [show-id state] :as event}]
  (if (playback/chases? (shows/show-at state show-id))
    {:state state}
    (handler event)))

(defn- active-timing [state show-id]
  (get-in state [:playback :active-cues (shows/play-key show-id)]))

(defn- start-beat
  [state show-id from]
  (let [cue (shows/show-at state show-id)
        beat (playback/seek-beat cue (or from (view-get state show-id :cursor-beat) 0.0))
        length (model/effective-length cue)]
    (if (and (nil? (model/loop-of cue)) (pos? length) (>= beat length))
      0.0
      beat)))

(defn- handle-play
  [{:keys [show-id from state]}]
  (let [k (shows/play-key show-id)]
    {:state
     (if (nil? (active-timing state show-id))
       (update state :playback cue-timing/activate-cue k (random-uuid)
               {:timeline? true :start-beat (start-beat state show-id from)})
       (update-in state [:playback :active-cues k]
                  (fn [i]
                    (cond-> (assoc i :paused? false :timeline? true)
                      (some? from) (cue-timing/request-seek (playback/seek-beat (shows/show-at state show-id) from)
                                                            (random-uuid))))))}))

(defn- handle-pause
  [{:keys [show-id state]}]
  {:state (if (active-timing state show-id)
            (update-in state [:playback :active-cues (shows/play-key show-id) :paused?] not)
            state)})

(defn- handle-toggle-play
  [{:keys [show-id state] :as event}]
  (let [timing (active-timing state show-id)]
    (if (and timing (not (:paused? timing)))
      (handle-pause event)
      (handle-play (dissoc event :from)))))

(defn- handle-stop
  [{:keys [show-id state]}]
  {:state (update state :playback cue-timing/deactivate-cue (shows/play-key show-id))})

(defn- handle-seek
  [{:keys [show-id beat state]}]
  (let [beat (max 0.0 (double beat))]
    {:state (cond-> (view-assoc state show-id :cursor-beat beat)
              (active-timing state show-id)
              (update-in [:playback :active-cues (shows/play-key show-id)]
                         cue-timing/request-seek (playback/seek-beat (shows/show-at state show-id) beat) (random-uuid)))}))

(defn- handle-set-ruler-mode
  [{:keys [mode state]}]
  {:state (prefs-assoc state [:ruler-mode] (if (= mode :time) :time :bars))})

(defn- restores-history?
  [{:keys [event/type]}]
  (or (#{:edit/undo :edit/redo} type)
      (= "history" (some-> type namespace))))

(defn- versioned
  [state cell]
  (let [n (get-in state [:playback :chase-sources :next])]
    (-> state
        (assoc-in [:playback :chase-sources :cells cell] n)
        (assoc-in [:playback :chase-sources :next] (inc n)))))

(defn- unversioned
  [state cell]
  (cond-> state
    (contains? (get-in state [:playback :chase-sources :cells]) cell)
    (update-in [:playback :chase-sources :cells] dissoc cell)

    (:chasing? (get-in state [:playback :active-cues cell]))
    (update :playback cue-timing/deactivate-cue cell)))

(def ^:private cue-domains
  [[[:chains :shows] shows/play-key]
   [[:chains :cue-chains] identity]])

(defn- followers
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
  [shows {:keys [reason with]}]
  (case reason
    :no-track "needs a track"
    :no-bpm "needs a BPM"
    :bad-start "its timecode start can't be read"
    :empty "empty"
    :overlap (str "overlaps '" (shows/title (get shows with)) "'")))

(defn- turn-off-text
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
               :bad-start "its timecode start can't be read"
               :empty "it is empty"
               :overlap (str "it now overlaps '" (shows/title (get shows with)) "' ("
                             (shows/tc-range-text range) ")"))))
      (str what " for " (count off) " shows: "
           (str/join ", " (map (fn [[id p]] (str "'" (shows/title (get shows id)) "' (" (turn-off-reason shows p) ")"))
                               off))))))

(defn- turn-off-invalid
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
   when the library's track identities changed (djlink-handlers/rematch-decks: an
   import, an edit, a delete; rekordbox plan R5). Undo and redo restore theirs as they were
   (not normalized again, no turn-off, no loop fitted), and are versioned
   too, as is a new show (New, Open: no turn-off and no loop fitted either,
   so Open leaves the file saved, even a loop past its end).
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
                         (djlink-handlers/rematch-decks (get-in before [:chains :shows])))
              effects' (if (identical? after' after) effects (assoc effects :state after'))]
          (if (seq off)
            (h/merge-notice effects' before (turn-off-text library off) :warning)
            effects'))))))

(def ^:private show-handlers
  {:timeline/select-items handle-select-items
   :timeline/clear-selection handle-clear-selection
   :timeline/delete-selection handle-delete-selection
   :timeline/select-track handle-select-track
   :timeline/set-cursor-beat handle-set-cursor-beat

   :timeline/nudge-selection handle-nudge-selection

   :timeline/toggle-loop handle-toggle-loop

   :timeline/apply-op handle-apply-op
   :timeline/set-effect-enabled handle-set-effect-enabled
   :timeline/set-tc-fps handle-set-tc-fps
   :timeline/quantize-selection handle-quantize-selection

   :timeline/select-range handle-select-range
   :timeline/comp-range handle-comp-range
   :timeline/swap-take handle-swap-take
   :timeline/comp-take-into-range handle-comp-take-into-range
   :timeline/audition-take handle-audition-take
   :timeline/apply-quantize-settings handle-apply-quantize-settings

   :timeline/play (partial unless-chasing handle-play)
   :timeline/toggle-play (partial unless-chasing handle-toggle-play)
   :timeline/stop (partial unless-chasing handle-stop)
   :timeline/seek (partial unless-chasing handle-seek)

   :timeline/update-tracks handle-update-tracks
   :timeline/add-track handle-add-track
   :timeline/add-folder handle-add-folder
   :timeline/set-track-target handle-set-track-target
   :timeline/set-clip-target handle-set-clip-target

   :timeline/add-preset-to-track handle-add-preset-to-track
   :timeline/update-clip-param handle-update-clip-param
   :timeline/update-clip-color handle-update-clip-color
   :timeline/add-effect-to-item handle-add-effect-to-timeline-item

   :timeline/edit-envelope handle-edit-envelope
   :timeline/close-envelope handle-close-envelope
   :timeline/select-automation handle-select-automation
   :timeline/clear-automation-selection handle-clear-automation-selection
   :timeline/delete-automation-selection handle-delete-automation-selection
   :timeline/automate-track-param handle-automate-track-param
   :timeline/toggle-draw-mode handle-toggle-draw-mode

   :timeline/set-name handle-set-name
   :timeline/set-cue-target handle-set-cue-target})

(defn- handle-show-event
  [handler {:keys [state] :as event}]
  (let [show-id (event-show event)]
    (if (shows/show-at state show-id)
      (handler (assoc event :show-id show-id))
      {:state state})))

(defn handle
  "Dispatch timeline events to their handlers.
   
   Accepts events with :event/type in the :timeline/* namespace."
  [{:keys [event/type] :as event}]
  (if-let [handler (show-handlers type)]
    (handle-show-event handler event)
    (case type
      :timeline/set-snap (handle-set-snap event)
      :timeline/toggle-inspector (handle-toggle-inspector event)
      :timeline/set-detail-height (handle-set-detail-height event)
      :timeline/set-ruler-mode (handle-set-ruler-mode event)
      :timeline/toggle-add-panel (handle-toggle-add-panel event)
      :timeline/set-add-panel-tab (handle-set-add-panel-tab event)
      :timeline/set-quantize (handle-set-quantize event)
      :timeline/open-quantize-settings (handle-open-quantize-settings event)

      (do
        (log/warn "Unknown timeline event:" type)
        {}))))
