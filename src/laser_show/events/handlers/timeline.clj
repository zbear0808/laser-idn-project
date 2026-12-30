(ns laser-show.events.handlers.timeline
  "Timeline editor events: snap, panels, selection, item timing and clip
   params, tracks, nudges, the show's name and target, and the
   wrap-normalize-timelines middleware. Every event names its show by
   :show-id, else the open editor's; none reads :col or :row or creates a
   show. UI at [:ui :timeline-editor id], tracks at [:chains :shows id :tracks]."
  (:require [clojure.string :as str]
            [clojure.tools.logging :as log]
            [laser-show.animation.cue-timing :as cue-timing]
            [laser-show.animation.effects :as effects]
            [laser-show.animation.item-tree :as item-tree]
            [laser-show.animation.presets :as presets]
            [laser-show.common.notice :as notice]
            [laser-show.common.text :as phrases]
            [laser-show.common.util :as u]
            [laser-show.events.handlers.chain.params :as params]
            [laser-show.events.handlers.djlink :as djlink-handlers]
            [laser-show.events.handlers.timeline.automation :as ta]
            [laser-show.events.handlers.timeline.common :as tc]
            [laser-show.events.handlers.timeline.notes :as tn]
            [laser-show.events.handlers.timeline.poses :as tp]
            [laser-show.events.handlers.timeline.region :as tr]
            [laser-show.events.helpers :as h]
            [laser-show.routing.targets :as targets]
            [laser-show.state.extractors :as ex]
            [laser-show.timeline.keyframe-curves :as keyframe-curves]
            [laser-show.timeline.layout :as layout]
            [laser-show.timeline.model :as model]
            [laser-show.timeline.playback :as playback]
            [laser-show.timeline.quantize :as quantize]
            [laser-show.timeline.region :as region]
            [laser-show.timeline.shows :as shows]
            [laser-show.timeline.takes :as takes]
            [laser-show.timeline.timecode :as timecode]))

(defn- handle-set-snap
  [{:keys [enabled? toggle? value state] :as event}]
  (let [{current-enabled? :enabled? current-value :value :as current} (tc/snap-opts state)
        e (:fx/event event)
        snap {:enabled? (if toggle?
                          (not current-enabled?)
                          (h/first-some enabled? (when (boolean? e) e) current-enabled?))
              :value (h/first-some value (tc/snap-item-beats e) current-value)}]
    {:state (if (= snap current) state (tc/prefs-assoc state [:snap] snap))}))

(defn- handle-apply-op
  [{:keys [show-id op state]}]
  (if (contains? model/op-types (:op op))
    (tc/op-effects state show-id op)
    (do (log/warn "Unknown timeline op:" (:op op))
        {:state state})))

(defn- handle-set-effect-enabled
  [{:keys [show-id op state] :as event}]
  (tc/op-effects state show-id (assoc op :op :set-effect-enabled :enabled? (true? (:fx/event event)))))

(defn- handle-set-tc-fps
  [{:keys [show-id state] :as event}]
  (let [f (:fx/event event)]
    (if (and (timecode/frame-rate? f) (not (== f (timecode/cue-fps (shows/show-at state show-id)))))
      (tc/op-effects state show-id {:op :set-tc-fps :fps f})
      {:state state})))

(defn- quantize-prefs [state]
  (quantize/normalize-settings (tc/prefs-get state [:quantize])))

(defn- quantize-selection
  [state show-id]
  (let [selection (tc/view-get state show-id :selection)
        {:keys [grid amount starts? ends?]} (quantize-prefs state)]
    (if (empty? selection)
      {:state state}
      (tc/op-effects state show-id {:op :quantize :clip-ids selection
                                 :grid (quantize/resolve-grid grid (:value (tc/snap-opts state)))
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
    {:state (tc/prefs-assoc state [:quantize]
                            (quantize/normalize-settings (merge (quantize-prefs state) given)))}))

(defn- handle-open-quantize-settings
  [{:keys [state]}]
  {:state (assoc-in state [:ui :dialogs :quantize-settings :open?] true)})

(defn- handle-select-items
  [{:keys [show-id ids mode state]}]
  (let [mode (or mode :replace)
        current (tc/view-get state show-id :selection)
        id-set (set ids)
        new-selection (case mode
                        :replace id-set
                        :add (into current id-set)
                        :toggle (reduce (fn [sel id]
                                          (if (contains? sel id)
                                            (disj sel id)
                                            (conj sel id)))
                                        current id-set))]
    {:state (cond-> (-> (tc/set-selection state show-id new-selection)
                        (update-in (tc/view-path show-id) dissoc :time-selection))
              (= :replace mode) (update-in (tc/view-path show-id) dissoc :range))}))

(defn- handle-clear-selection
  [{:keys [show-id state]}]
  {:state (-> (tc/set-selection state show-id #{})
              (update-in (tc/view-path show-id) dissoc :range :time-selection))})

(defn- handle-select-track
  [{:keys [show-id track-id state]}]
  {:state (-> (tc/select-track-in-sidebar state show-id track-id)
              (update-in (tc/view-path show-id) dissoc :auto-point))})

(defn- handle-set-cursor-beat
  [{:keys [show-id beat snap? state]}]
  (if-let [b (cue-timing/finite beat)]
    (let [val (if (false? snap?) (max 0.0 (double b)) (max 0.0 (model/snap b (tc/snap-opts state))))]
      {:state (-> (tc/view-assoc state show-id :cursor-beat val)
                  (update-in (tc/view-path show-id) dissoc :auto-point))})
    {:state state}))

(defn- leaf-at [cue track-id]
  (let [t (model/find-track (:tracks cue []) track-id)]
    (when (model/leaf-track? t) t)))

(defn- take-of [cue track-id take-id]
  (u/seek #(= take-id (:id %)) (:takes (leaf-at cue track-id))))

(defn- comp-effects
  [state show-id track-id take-id start end]
  (let [cue (shows/show-at state show-id)
        new-state (tc/apply-op-to-state state show-id {:op :comp :track-id track-id :take-id take-id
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
        snap-to (fn [b] (max 0.0 (if (false? snap?) (double b) (model/snap b (tc/snap-opts state)))))]
    (if (and track on-lane? (number? start) (number? end))
      (let [[a b] (sort [(snap-to start) (snap-to end)])]
        (if (>= (- (double b) (double a)) takes/min-clip-length)
          {:state (-> state
                      (tc/view-assoc show-id :range {:track-id track-id :take-id take-id :start a :end b})
                      (tc/set-selection show-id #{}))}
          {:state state}))
      {:state state})))

(defn- handle-comp-range
  [{:keys [show-id state]}]
  (let [cue (shows/show-at state show-id)
        ts (tc/view-get state show-id :time-selection)
        ts-lane (when (and ts (= 1 (count (:lanes ts))) (< (double (:from ts)) (double (:to ts))))
                  (first (:lanes ts)))
        {:keys [track-id take-id start end]} (or (when (:take ts-lane)
                                                  {:track-id (:track ts-lane) :take-id (:take ts-lane)
                                                   :start (:from ts) :end (:to ts)})
                                                (tc/view-get state show-id :range))]
    (if (and take-id (take-of cue track-id take-id))
      (comp-effects state show-id track-id take-id start end)
      {:state state})))

(defn- handle-swap-take
  [{:keys [show-id direction state]}]
  (let [cue (shows/show-at state show-id)
        {:keys [track-id take-id start end] :as sel-range} (tc/view-get state show-id :range)
        track (when sel-range (leaf-at cue track-id))
        k (when (and track (or (nil? take-id) (take-of cue track-id take-id)))
            (takes/swap-take-id (:takes track) (:items cue []) track-id sel-range direction))]
    (if k
      (cond-> (comp-effects state show-id track-id k start end)
        take-id (update :state tc/view-assoc show-id :range (assoc sel-range :take-id k)))
      {:state state})))

(defn- handle-comp-take-into-range
  [{:keys [show-id track-id take-id state]}]
  (let [{:keys [start end] :as sel-range} (tc/view-get state show-id :range)]
    (if (and sel-range (nil? (:take-id sel-range)) (= track-id (:track-id sel-range))
             (take-of (shows/show-at state show-id) track-id take-id))
      (comp-effects state show-id track-id take-id start end)
      {:state state})))

(defn- handle-audition-take
  [{:keys [show-id track-id take-id state]}]
  (if (take-of (shows/show-at state show-id) track-id take-id)
    (let [audition (tc/view-get state show-id :audition)]
      {:state (tc/view-assoc state show-id :audition
                             (if (= take-id (get audition track-id))
                               (dissoc audition track-id)
                               (assoc audition track-id take-id)))})
    {:state state}))

(def ^:private straight-grids [4.0 2.0 1.0 0.5 0.25 0.125 0.0625])

(defn- handle-set-grid
  [{:keys [action state]}]
  (let [{:keys [enabled? value triplet? adaptive?] :as current} (tc/snap-opts state)
        cur-val (double value)
        next-snap (case action
                    :narrow (assoc current :value (max (if triplet? (/ 0.0625 1.5) 0.0625) (/ cur-val 2.0)))
                    :widen (assoc current :value (min (if triplet? (/ 4.0 1.5) 4.0) (* cur-val 2.0)))
                    :toggle-triplet (if triplet?
                                      (assoc current :triplet? false :value (* cur-val 1.5))
                                      (assoc current :triplet? true :value (/ cur-val 1.5)))
                    :toggle-snap (assoc current :enabled? (not enabled?))
                    :toggle-adaptive (assoc current :adaptive? (not adaptive?))
                    (let [closest (first (sort-by #(Math/abs (- (double %) cur-val)) straight-grids))]
                      (assoc current :value closest)))]
    {:state (if (= next-snap current) state (tc/prefs-assoc state [:snap] next-snap))}))

(defn- handle-toggle-solo
  [{:keys [show-id track-id state]}]
  (let [tid (or track-id (tc/selected-track-id state show-id))
        soloed (tc/view-get state show-id :soloed)]
    (if (and tid (model/find-track (:tracks (shows/show-at state show-id) []) tid))
      {:state (tc/view-assoc state show-id :soloed
                             (if (contains? soloed tid) (disj soloed tid) (conj soloed tid)))}
      {:state state})))

(defn- handle-toggle-fold-track
  [{:keys [show-id track-id state]}]
  (let [tid (or track-id (tc/selected-track-id state show-id))
        cue (shows/show-at state show-id)
        track (when tid (model/find-track (:tracks cue []) tid))]
    (if (and track (model/track-group? track))
      (tc/op-effects state show-id {:op :set-collapsed :track-id tid :collapsed? (not (true? (:collapsed? track)))})
      {:state state})))

(defn- handle-group-selected-tracks
  [{:keys [show-id track-id state]}]
  (let [ids (if track-id #{track-id} (get-in state [:list-ui (tc/tracks-list-id show-id) :selected-ids]))]
    (if (seq ids)
      (let [fid (random-uuid)
            res (tc/op-effects state show-id {:op :group-tracks :track-ids ids :folder-id fid})]
        (cond-> res
          (:history/description res) (update :state tc/select-track-in-sidebar show-id fid)))
      {:state state})))

(defn- handle-ungroup-selected-track
  [{:keys [show-id state]}]
  (let [tid (tc/selected-track-id state show-id)
        cue (shows/show-at state show-id)
        track (when tid (model/find-track (:tracks cue []) tid))]
    (if (and track (model/track-group? track))
      (tc/op-effects state show-id {:op :ungroup-track :track-id tid})
      {:state state})))

(defn- handle-set-track-height
  [{:keys [show-id track-id height delta state]}]
  (let [tid (or track-id (tc/selected-track-id state show-id))]
    (if tid
      (let [heights (tc/view-get state show-id :track-heights)
            cur (double (get heights tid (:track-h layout/metrics)))
            fh (cue-timing/finite height)
            fd (double (or (cue-timing/finite delta) 0.0))
            h (layout/clamp-track-height (if fh fh (+ cur fd)))]
        {:state (tc/view-assoc state show-id :track-heights (assoc heights tid h))})
      {:state state})))

(defn- handle-toggle-arm-track
  [{:keys [show-id track-id state]}]
  (let [tid (or track-id (tc/selected-track-id state show-id))
        cue (shows/show-at state show-id)
        track (when tid (model/find-track (:tracks cue []) tid))]
    (if (and track (model/leaf-track? track) (seq (get-in track [:record :input])))
      (let [armed (get-in state [:recording :armed show-id] #{})
            on? (not (contains? armed tid))]
        {:state (update-in state [:recording :armed show-id] (fnil (if on? conj disj) #{}) tid)})
      {:state state})))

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
                  (tc/set-selection show-id (reduce disj (tc/view-get state show-id :selection) orphan-ids))))}))

(defn- handle-set-track-target
  [{:keys [show-id track-id target state]}]
  (tc/op-effects state show-id {:op :set-track-target :id track-id :target target}))

(defn- handle-set-clip-target
  [{:keys [show-id clip-ids target state]}]
  (tc/op-effects state show-id {:op :set-clip-target :target target
                                :clip-ids (into #{} (map :id) (tc/show-clips state show-id clip-ids))}))

(defn- handle-add-track
  [{:keys [show-id target state]}]
  (let [track-id (random-uuid)
        effects (tc/op-effects state show-id {:op :add-track :track-id track-id :target target})]
    (update effects :state tc/select-track-in-sidebar show-id track-id)))

(defn- handle-add-folder
  [{:keys [show-id target state]}]
  (tc/op-effects state show-id {:op :add-folder :target target}))

(defn- handle-set-name
  [{:keys [show-id name state]}]
  {:state (-> state
              (update-in (shows/show-path show-id) #(if (seq name) (assoc % :name name) (dissoc % :name)))
              (assoc-in [:ui :dialogs :timeline-cue-editor :editing-name?] false))})

(defn- handle-set-cue-target
  [{:keys [show-id target state]}]
  (tc/op-effects state show-id {:op :set-cue-target
                             :target (when-not (= :inherit target) (targets/normalize-target target))}))

(defn- handle-set-browser-category
  [{:keys [category state]}]
  {:state (tc/prefs-assoc state [:add-panel :category] category)})

(defn- handle-set-browser-search
  [{:keys [fx/event query state]}]
  (let [text (if (string? event) event (if (string? query) query ""))]
    {:state (tc/prefs-assoc state [:add-panel :search] text)}))

(defn- handle-browser-select
  [{:keys [item state]}]
  {:state (tc/prefs-assoc state [:add-panel :selected] item)})

(defn- handle-open-browser-search
  [{:keys [state]}]
  {:state (-> state
              (h/show-panel :timeline/browser)
              (update-in [:ui :timeline-prefs :add-panel :search-focus-n] (fnil inc 0)))})

(defn- handle-add-grid-cue-to-track
  [{:keys [show-id item-id track-id take-id new-track? start state]}]
  (let [content (tc/grid-cue-content state item-id)
        track-id (if new-track? (random-uuid) track-id)
        cue (cond-> (shows/show-at state show-id)
              new-track? (model/apply-op {:op :add-track :track-id track-id}))]
    (if (or (nil? content) (nil? cue))
      {:state state}
      (let [dest-track (model/insert-track (:tracks cue []) track-id)
            cursor (tc/view-get state show-id :cursor-beat)
            at (max 0.0 (model/snap (double (or start cursor)) (tc/snap-opts state)))
            dur model/default-clip-length
            clip-id (random-uuid)
            bpm (playback/cue-bpm cue (ex/bpm state))
            clip (cond-> (assoc content
                                :id clip-id
                                :track-id dest-track
                                :timeline/start at
                                :timeline/duration dur)
                   take-id (assoc :take-id take-id))
            {clip :item notes :notes} (keyframe-curves/item-converted clip bpm)
            norm (-> cue
                     (update :items #(conj (region/overwrite-for-items (or % []) [clip]) clip))
                     (model/normalize-timeline-cue))
            added (-> state
                      (assoc-in (shows/show-path show-id) norm)
                      (tc/view-assoc show-id :cursor-beat (+ at dur))
                      (tc/set-selection show-id #{clip-id})
                      (tc/select-track-in-sidebar show-id dest-track)
                      (tc/prune-selection show-id norm))
            notice (keyframe-curves/notice-text notes bpm)]
        (assoc (if notice (notice/show-notice added notice :info) {:state added})
               :history/description "Add Grid Cue")))))

(defn- clip-length
  [state show-id preset-id params]
  (some->> (presets/clip-beats preset-id params (playback/cue-bpm (shows/show-at state show-id) (ex/bpm state)))
           (max takes/min-clip-length)))

(defn- handle-add-preset-to-track
  [{:keys [show-id item-id track-id take-id new-track? start params state]}]
  (let [clip-id (random-uuid)
        track-id (if new-track? (random-uuid) track-id)
        cursor (tc/view-get state show-id :cursor-beat)
        length (clip-length state show-id item-id params)
        new-state (tc/apply-op-to-state state show-id (cond-> {:op :add-clip :clip-id clip-id :preset-id item-id
                                                            :track-id track-id :start (or start cursor)}
                                                     take-id (assoc :take-id take-id)
                                                     new-track? (assoc :new-track? true)
                                                     (some? params) (assoc :params params)
                                                     (some? length) (assoc :length length)))
        clip (item-tree/find-by-id (get-in new-state (conj (shows/show-path show-id) :items) []) clip-id)]
    (if-not clip
      {:state state}
      {:state (-> new-state
                  (tc/view-assoc show-id :cursor-beat (model/clip-end clip))
                  (tc/set-selection show-id #{clip-id})
                  (tc/select-track-in-sidebar show-id (:track-id clip)))
       :history/description "Add Clip"})))

(def ^:private clip-param-types
  #{:float :int :choice :boolean :text})

(defn- clip-param-value
  [spec {:keys [text] :as event}]
  (if (contains? event :text)
    (phrases/parse-number-text text (:min event) (:max event) (:is-int? event))
    (let [value (params/param-value spec (h/first-some (:fx/event event) (:value event)))]
      (if (params/numeric-spec? spec) (cue-timing/finite value) value))))

(defn- clips-taking
  [clips param-key spec]
  (into #{} (comp (filter #(= spec (params/item-param-spec % param-key))) (map :id)) clips))

(defn- handle-update-clip-param
  [{:keys [show-id clip-ids param-key state] :as event}]
  (let [clips (tc/show-clips state show-id clip-ids)
        spec (params/item-param-spec (first clips) param-key)
        value (when (and (some? spec) (contains? clip-param-types (:type spec :float)))
                (clip-param-value spec event))]
    (tc/set-clip-params state show-id (clips-taking clips param-key spec) (when (some? value) {param-key value}))))

(defn- handle-update-clip-color
  [{:keys [show-id clip-ids state] :as event}]
  (tc/set-clip-params state show-id
                      (into #{} (comp (filter #(:color-group? (params/item-param-spec % :red))) (map :id))
                            (tc/show-clips state show-id clip-ids))
                      (when-let [[r g b] (params/color-value event)]
                        {:red r :green g :blue b})))

(defn- handle-apply-clip-look
  [{:keys [show-id clip-id look-id state]}]
  (let [look (presets/look-params (:preset-id (tc/show-clip state show-id clip-id)) look-id)
        result (tc/set-clip-params state show-id #{clip-id} look)]
    (cond-> result
      (:history/description result) (assoc :history/description "Apply Look"))))

(defn- handle-add-effect-to-timeline-item
  [{:keys [show-id item-id target-item-id target-track-id index select-target? state]}]
  (if-let [params (when (and (or target-item-id target-track-id)
                             (not (and target-item-id
                                       (contains? takes/no-own-light-types
                                                  (:type (item-tree/find-by-id (:items (shows/show-at state show-id) []) target-item-id))))))
                    (effects/get-default-params item-id))]
    (let [result (tc/op-effects state show-id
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
                      (-> (tc/set-selection s show-id #{target-item-id})
                          (tc/select-track-in-sidebar show-id (:track-id clip))))
                    (-> (tc/set-selection s show-id #{})
                        (tc/select-track-in-sidebar show-id target-track-id)))))
        result))
    {:state state}))

(defn- unless-chasing [handler {:keys [show-id state] :as event}]
  (if (playback/chases? (shows/show-at state show-id))
    {:state state}
    (handler event)))

(defn- plays-unless-chasing
  [handler {:keys [show-id state] :as event}]
  (cond
    (not (playback/chases? (shows/show-at state show-id))) (handler event)
    (ex/blackout? state) {:dispatch {:event/type :transport/play}}
    :else {:state state}))

(defn- active-timing [state show-id]
  (get-in state [:playback :active-cues (shows/play-key show-id)]))

(defn- start-beat
  [state show-id from]
  (let [cue (shows/show-at state show-id)
        beat (playback/seek-beat cue (or from (tc/view-get state show-id :cursor-beat)))
        length (model/effective-length cue)]
    (if (and (nil? (model/loop-of cue)) (pos? length) (>= beat length))
      0.0
      beat)))

(defn- handle-play
  [{:keys [show-id from state]}]
  (let [k (shows/play-key show-id)]
    {:state
     (if (nil? (shows/live-timing state show-id))
       (update state :playback cue-timing/activate-cue k (random-uuid)
               (assoc (ex/start-opts state) :timeline? true :start-beat (start-beat state show-id from)))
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

(defn- handle-stop
  [{:keys [show-id state]}]
  {:state (update state :playback cue-timing/deactivate-cue (shows/play-key show-id))})

(defn- handle-play-from-cursor
  [{:keys [show-id state] :as event}]
  (if (playback/running? (shows/live-timing state show-id))
    (handle-stop event)
    (handle-play (assoc event :from (tc/view-get state show-id :cursor-beat)))))

(defn- handle-toggle-play
  [{:keys [show-id state] :as event}]
  (if (playback/running? (shows/live-timing state show-id))
    (handle-pause event)
    (handle-play (dissoc event :from))))

(defn- handle-seek
  [{:keys [show-id beat state]}]
  (let [beat (max 0.0 (double beat))]
    {:state (cond-> (-> (tc/view-assoc state show-id :cursor-beat beat)
                        (update-in (tc/view-path show-id) dissoc :auto-point))
              (active-timing state show-id)
              (update-in [:playback :active-cues (shows/play-key show-id)]
                         cue-timing/request-seek (playback/seek-beat (shows/show-at state show-id) beat) (random-uuid)))}))

(defn- handle-set-ruler-mode
  [{:keys [mode state]}]
  {:state (tc/prefs-assoc state [:ruler-mode] (if (= mode :time) :time :bars))})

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
  [[:chains :shows] [:chains :cue-chains]])

(defn- followers
  [state]
  (into {}
        (for [[id show] (get-in state [:chains :shows])
              :when (playback/chases? show)]
          [(shows/play-key id) 0])))

(defn reconcile-chase-sources
  "after with [:playback :chase-sources] following its shows: each changed
   show that follows timecode gets the next version under its play key, one
   gone or no longer following loses it and its marker. New or Open starts at 0."
  [before after]
  (let [old (get-in before [:chains :shows])
        new (get-in after [:chains :shows])]
    (cond
      (not= (h/document-id before) (h/document-id after))
      (assoc-in after [:playback :chase-sources]
                {:next (get-in after [:playback :chase-sources :next] 1)
                 :cells (followers after)})

      (identical? old new) after

      :else
      (reduce (fn [state id]
                (let [show (get new id ::none)]
                  (cond
                    (identical? show (get old id ::none)) state
                    (playback/chases? (get new id)) (versioned state (shows/play-key id))
                    :else (unversioned state (shows/play-key id)))))
              after
              (distinct (concat (keys new) (keys old)))))))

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
           (str/join ", " (map (fn [[id p]] (str "'" (shows/title (get shows id)) "' (" (h/sync-problem-words shows p) ")"))
                               off))))))

(defn- turn-off-invalid
  [old new]
  (if (identical? old new)
    [new []]
    (let [changed (keep (fn [[id show]] (when-not (identical? show (get old id)) id)) new)
          off (shows/invalid-sync-ids new changed)]
      [(reduce (fn [m [id]] (update m id dissoc :timeline/chase)) new off) off])))

(defn wrap-normalize-timelines
  "Middleware, innermost: each changed show and cue normalized, loops fitted,
   sync off on a timecode overlap or a CDJ show that can't follow (a notice),
   chase versions and CDJ rematches; undo, redo, New and Open versioned only."
  [handler]
  (fn [event]
    (let [effects (handler event)
          before (:state event)
          after (:state effects)]
      (if (or (nil? after)
              (and (every? (fn [path] (identical? (get-in before path) (get-in after path))) cue-domains)
                   (= (h/document-id before) (h/document-id after))))
        effects
        (let [restore? (restores-history? event)
              as-saved? (or restore? (not= (h/document-id before) (h/document-id after)))
              normalized (if restore?
                           after
                           (reduce (fn [s path] (normalize-domain before s path)) after cue-domains))
              fitted (if as-saved?
                       normalized
                       (reduce (fn [s path] (fit-loops before s path)) normalized cue-domains))
              library (get-in fitted [:chains :shows])
              [library' off] (if as-saved?
                               [library []]
                               (turn-off-invalid (get-in before [:chains :shows]) library))
              checked (if (seq off) (assoc-in fitted [:chains :shows] library') fitted)
              after' (-> (reconcile-chase-sources before checked)
                         (djlink-handlers/rematch-decks (get-in before [:chains :shows])))
              effects' (if (identical? after' after) effects (assoc effects :state after'))]
          (if (seq off)
            (notice/merge-notice effects' before (turn-off-text library off) :warning)
            effects'))))))

(defn- handle-start-rename
  [{:keys [show-id state]}]
  (let [sel (tc/view-get state show-id :selection)
        tid (tc/selected-track-id state show-id)
        target-id (or (first sel) tid)]
    {:state (if target-id
              (tc/view-assoc state show-id :renaming-id target-id)
              state)}))

(def ^:private show-handlers
  {:timeline/select-items handle-select-items
   :timeline/select-time tr/handle-select-time
   :timeline/clear-selection handle-clear-selection
   :timeline/delete-selection tr/handle-delete-selection
   :timeline/copy-region tr/handle-copy-region
   :timeline/cut-region tr/handle-cut-region
   :timeline/paste-region tr/handle-paste-region
   :timeline/duplicate-region tr/handle-duplicate-region
   :timeline/split-region tr/handle-split-region
   :timeline/toggle-deactivate tr/handle-toggle-deactivate
   :timeline/start-rename handle-start-rename
   :timeline/copy-move-clips tr/handle-copy-move-clips
   :timeline/select-track handle-select-track
   :timeline/set-cursor-beat handle-set-cursor-beat

   :timeline/nudge-selection tr/handle-nudge-selection

   :timeline/toggle-loop tr/handle-toggle-loop
   :timeline/loop-selection tr/handle-loop-selection
   :timeline/select-loop tr/handle-select-loop
   :timeline/toggle-solo handle-toggle-solo
   :timeline/toggle-fold-track handle-toggle-fold-track
   :timeline/group-selected-tracks handle-group-selected-tracks
   :timeline/ungroup-selected-track handle-ungroup-selected-track
   :timeline/set-track-height handle-set-track-height
   :timeline/toggle-arm-track handle-toggle-arm-track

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
   :timeline/play-from-cursor (partial plays-unless-chasing handle-play-from-cursor)
   :timeline/continue-play (partial plays-unless-chasing handle-toggle-play)
   :timeline/toggle-play (partial plays-unless-chasing handle-toggle-play)
   :timeline/stop (partial unless-chasing handle-stop)
   :timeline/seek (partial unless-chasing handle-seek)

   :timeline/update-tracks handle-update-tracks
   :timeline/add-track handle-add-track
   :timeline/add-folder handle-add-folder
   :timeline/set-track-target handle-set-track-target
   :timeline/set-clip-target handle-set-clip-target

   :timeline/add-preset-to-track handle-add-preset-to-track
   :timeline/add-grid-cue-to-track handle-add-grid-cue-to-track
   :timeline/import-midi tn/handle-import-midi
   :timeline/midi-chosen tn/handle-midi-chosen
   :timeline/midi-loaded tn/handle-midi-loaded
   :timeline/convert-notes tn/handle-convert-notes
   :timeline/replace-content tn/handle-replace-content
   :timeline/update-clip-param handle-update-clip-param
   :timeline/update-clip-color handle-update-clip-color
   :timeline/apply-clip-look handle-apply-clip-look
   :timeline/add-effect-to-item handle-add-effect-to-timeline-item

   :timeline/edit-envelope ta/handle-edit-envelope
   :timeline/toggle-clip-effects ta/handle-toggle-clip-effects
   :timeline/toggle-effect-row ta/handle-toggle-effect-row
   :timeline/reveal-effect ta/handle-reveal-effect
   :timeline/toggle-write-curves ta/handle-toggle-write-curves
   :timeline/select-poses tp/handle-select-poses
   :timeline/focus-poses tp/handle-focus-poses
   :timeline/edit-poses tp/handle-edit-poses
   :timeline/delete-poses tp/handle-delete-poses
   :timeline/nudge-poses tp/handle-nudge-poses
   :timeline/add-pose tp/handle-add-pose
   :timeline/copy-poses tp/handle-copy-poses
   :timeline/paste-poses tp/handle-paste-poses
   :timeline/split-poses tp/handle-split-poses
   :timeline/set-wave ta/handle-set-wave
   :timeline/show-pose-param tp/handle-show-pose-param
   :timeline/select-point ta/handle-select-point
   :timeline/delete-point ta/handle-delete-point
   :timeline/select-automation ta/handle-select-automation
   :timeline/clear-automation-selection ta/handle-clear-automation-selection
   :timeline/move-automation-selection ta/handle-move-automation-selection
   :timeline/delete-automation-selection ta/handle-delete-automation-selection
   :timeline/automate-track-param ta/handle-automate-track-param
   :timeline/toggle-draw-mode ta/handle-toggle-draw-mode
   :timeline/toggle-automation-mode ta/handle-toggle-automation-mode
   :timeline/show-lane ta/handle-show-lane
   :timeline/hide-lane ta/handle-hide-lane
   :timeline/show-master-lane ta/handle-show-master-lane
   :timeline/hide-master-lane ta/handle-hide-master-lane
   :timeline/toggle-fold-lanes ta/handle-toggle-fold-lanes
   :timeline/re-enable-all ta/handle-re-enable-all
   :timeline/insert-silence tr/handle-insert-silence
   :timeline/delete-time tr/handle-delete-time
   :timeline/copy-time tr/handle-copy-time
   :timeline/cut-time tr/handle-cut-time
   :timeline/paste-time tr/handle-paste-time
   :timeline/duplicate-time tr/handle-duplicate-time
   :timeline/consolidate tr/handle-consolidate
   :timeline/copy-automation ta/handle-copy-automation
   :timeline/paste-automation ta/handle-paste-automation
   :timeline/insert-shape ta/handle-insert-shape
   :timeline/shape-automation ta/handle-shape-automation
   :timeline/simplify-automation ta/handle-simplify-automation
   :timeline/clear-automation ta/handle-clear-automation

   :timeline/set-name handle-set-name
   :timeline/set-cue-target handle-set-cue-target})

(defn- handle-show-event
  [handler {:keys [state] :as event}]
  (let [show-id (h/event-show event)]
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
      :timeline/set-grid (handle-set-grid event)
      :timeline/set-ruler-mode (handle-set-ruler-mode event)
      :timeline/open-browser-search (handle-open-browser-search event)
      :timeline/set-browser-category (handle-set-browser-category event)
      :timeline/set-browser-search (handle-set-browser-search event)
      :timeline/browser-select (handle-browser-select event)
      :timeline/set-quantize (handle-set-quantize event)
      :timeline/open-quantize-settings (handle-open-quantize-settings event)

      (do
        (log/warn "Unknown timeline event:" type)
        {}))))
