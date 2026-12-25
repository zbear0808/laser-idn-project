(ns laser-show.events.handlers.timeline
  "Timeline editor events: snap, panels, selection, item timing and clip
   params, tracks, nudges, the show's name and target, and the
   wrap-normalize-timelines middleware. Every event names its show by
   :show-id, else the open editor's; none reads :col or :row or creates a
   show. UI at [:ui :timeline-editor id], tracks at [:chains :shows id :tracks]."
  (:require [clojure.string :as str]
            [clojure.tools.logging :as log]
            [laser-show.common.util :as u]
            [laser-show.events.helpers :as h]
            [laser-show.common.text :as phrases]
            [laser-show.common.notice :as notice]
            [laser-show.animation.chains :as chains]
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
            [laser-show.state.clipboard :as clipboard]
            [laser-show.state.extractors :as ex]
            [laser-show.timeline.model :as model]
            [laser-show.timeline.quantize :as quantize]
            [laser-show.timeline.region :as region]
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

(defn- handle-toggle-automation-mode
  [{:keys [state show-id]}]
  {:state (view-assoc state show-id :automation-mode? (not (view-get state show-id :automation-mode?)))})

(defn- handle-show-lane
  [{:keys [state show-id track-id effect-id param-key]}]
  (let [lanes (or (view-get state show-id :shown-lanes) {})
        cur (vec (get lanes track-id []))
        entry [effect-id param-key]]
    {:state (if (some #(= entry %) cur)
              state
              (view-assoc state show-id :shown-lanes (assoc lanes track-id (conj cur entry))))}))

(defn- handle-hide-lane
  [{:keys [state show-id track-id effect-id param-key]}]
  (let [lanes (or (view-get state show-id :shown-lanes) {})
        entry [effect-id param-key]
        cur (u/removev #(= entry %) (get lanes track-id []))]
    {:state (view-assoc state show-id :shown-lanes
                        (if (empty? cur) (dissoc lanes track-id) (assoc lanes track-id cur)))}))

(defn- handle-toggle-fold-lanes
  [{:keys [state show-id track-id]}]
  (let [folded (or (view-get state show-id :folded-lanes) #{})]
    {:state (view-assoc state show-id :folded-lanes
                        (if (contains? folded track-id) (disj folded track-id) (conj folded track-id)))}))

(declare op-effects effective-regions)

(defn- handle-re-enable-all
  [{:keys [state show-id]}]
  (let [res (op-effects state show-id {:op :re-enable-all-automation})]
    (assoc res :dispatch {:event/type :automation/re-enable})))

(defn- time-span-of
  [state show-id cue]
  (region/span-of cue (view-get state show-id :time-selection) (view-get state show-id :selection)))

(defn- handle-insert-silence
  [{:keys [show-id at duration state]}]
  (let [cue (shows/show-at state show-id)
        span (time-span-of state show-id cue)
        grid (editor-defaults/grid-step (snap-opts state))
        pos (double (or at (first span) (view-get state show-id :cursor-beat) 0.0))
        dur (double (or duration (when span (- (double (second span)) (double (first span)))) grid))]
    (op-effects state show-id {:op :insert-silence :at pos :duration dur})))

(defn- handle-delete-time
  [{:keys [show-id state]}]
  (let [cue (shows/show-at state show-id)]
    (if-let [[s e] (time-span-of state show-id cue)]
      (op-effects state show-id {:op :delete-time :from s :to e})
      {:state state})))

(defn- handle-copy-time
  [{:keys [show-id state]}]
  (let [cue (shows/show-at state show-id)]
    (if-let [[s e] (time-span-of state show-id cue)]
      (if-let [clip (some-> (region/copy-time cue s e) (clipboard/region-clip (System/currentTimeMillis)))]
        {:state (assoc-in state [:ui :clipboard] clip)
         :clipboard/write clip}
        {:state state})
      {:state state})))

(defn- handle-cut-time
  [{:keys [show-id state]}]
  (let [cue (shows/show-at state show-id)]
    (if-let [[s e] (time-span-of state show-id cue)]
      (let [clip (some-> (region/copy-time cue s e) (clipboard/region-clip (System/currentTimeMillis)))
            res (op-effects state show-id {:op :delete-time :from s :to e})]
        (cond-> (assoc res :history/description "Cut Time")
          clip (-> (update :state assoc-in [:ui :clipboard] clip)
                   (assoc :clipboard/write clip))))
      {:state state})))

(defn- handle-paste-time
  [{:keys [show-id state] :as event}]
  (h/with-clipboard event
    (fn [s clip]
      (when-let [region-data (clipboard/payload clip :timeline-region)]
        (let [at (double (or (view-get s show-id :cursor-beat) 0.0))]
          (op-effects s show-id {:op :paste-time :clip region-data :at at}))))))

(defn- handle-duplicate-time
  [{:keys [show-id state]}]
  (let [cue (shows/show-at state show-id)]
    (if-let [[s e] (time-span-of state show-id cue)]
      (let [dur (- (double e) (double s))
            res (op-effects state show-id {:op :duplicate-time :from s :to e})
            ts (view-get state show-id :time-selection)]
        (cond-> res
          ts (update :state view-assoc show-id :time-selection
                     (assoc ts :from e :to (+ (double e) dur)))))
      {:state state})))

(defn- handle-consolidate
  [{:keys [show-id state]}]
  (let [cue (shows/show-at state show-id)
        rs (effective-regions state show-id cue)]
    (if (seq rs)
      (op-effects state show-id {:op :consolidate :regions rs})
      {:state state})))

(defn- handle-copy-automation
  [{:keys [show-id state]}]
  (let [cue (shows/show-at state show-id)
        {:keys [lanes start end]} (view-get state show-id :auto-selection)]
    (if (and (seq lanes) start end (< (double start) (double end)))
      (if-let [{:keys [origin points]} (automation/lane-target cue (first lanes) nil)]
        (let [lo (- (double start) (double origin))
              hi (- (double end) (double origin))
              rel (into [] (keep (fn [p]
                                   (let [b (double (nth p 0))]
                                     (when (and (<= lo b) (<= b hi))
                                       (into [(- b lo) (nth p 1)] (subvec (vec p) 2))))))
                        points)
              clip (clipboard/automation-clip rel (- (double end) (double start)) (System/currentTimeMillis))]
          (if clip
            {:state (assoc-in state [:ui :clipboard] clip)
             :clipboard/write clip}
            {:state state}))
        {:state state})
      {:state state})))

(defn- handle-paste-automation
  [{:keys [show-id state] :as event}]
  (h/with-clipboard event
    (fn [s clip]
      (when-let [{:keys [points length]} (clipboard/payload clip :automation-points)]
        (let [cue (shows/show-at s show-id)
              {:keys [lanes start]} (view-get s show-id :auto-selection)
              at (double (or start (view-get s show-id :cursor-beat) 0.0))
              len (double (or (cue-timing/finite length) 0.0))]
          (when (seq lanes)
            (when-let [{:keys [op origin]} (automation/lane-target cue (first lanes) nil)]
              (let [lo (- at (double origin))
                    hi (+ lo len)
                    shifted (mapv (fn [p] [(+ lo (double (nth p 0))) (nth p 1)]) points)]
                (op-effects s show-id (assoc op :edit :replace :span [lo hi] :points shifted))))))))))

(defn- handle-insert-shape
  [{:keys [show-id lane shape cycles start end state]}]
  (let [cue (shows/show-at state show-id)
        auto-sel (view-get state show-id :auto-selection)
        target-lane (or lane (first (:lanes auto-sel)))
        s (double (or start (:start auto-sel) (view-get state show-id :cursor-beat) 0.0))
        e (double (or end (:end auto-sel) (+ s 4.0)))
        cyc (max 1 (long (or (cue-timing/finite cycles) 1)))]
    (if-let [{:keys [op origin]} (when target-lane (automation/lane-target cue target-lane nil))]
      (op-effects state show-id
                  (assoc op :edit :insert-shape
                         :span [(- s (double origin)) (- e (double origin))]
                         :shape shape :cycles cyc))
      {:state state})))

(defn- handle-clear-automation
  [{:keys [show-id lane state]}]
  (let [cue (shows/show-at state show-id)]
    (if-let [{:keys [op]} (when lane (automation/lane-target cue lane nil))]
      (op-effects state show-id (assoc op :edit :clear))
      {:state state})))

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

(defn- shown-lanes
  [state show-id cue]
  (let [ui (editor-defaults/view (get-in state (view-path show-id)))]
    (layout/shown-lanes cue (:automation-edit ui) ui)))

(defn- prune-auto-selection
  [state show-id cue]
  (if-let [sel (view-get state show-id :auto-selection)]
    (let [shown (shown-lanes state show-id cue)
          lanes (filterv shown (:lanes sel))]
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

(defn- prune-time-selection
  [state show-id cue]
  (if-let [sel (view-get state show-id :time-selection)]
    (let [clip-tracks (model/clip-track-ids (:tracks cue))
          by-track (model/takes-by-track (:tracks cue))
          shown (shown-lane-tracks (:tracks cue))
          lane-ok? (fn [{:keys [track take]}]
                     (and (contains? clip-tracks track)
                          (or (nil? take)
                              (and (contains? shown track)
                                   (some #(= take (:id %)) (get by-track track))))))
          lanes (filterv lane-ok? (:lanes sel))]
      (cond
        (= lanes (:lanes sel)) state
        (empty? lanes) (update-in state (view-path show-id) dissoc :time-selection)
        :else (view-assoc state show-id :time-selection (assoc sel :lanes lanes))))
    state))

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
        soloed (view-get state show-id :soloed)
        valid-tracks (when (seq soloed) (set (map :id (remove model/curve-track? (tree-seq model/track-group? #(:items % []) {:type :group :items tracks})))))
        soloed' (when (seq soloed) (into #{} (filter valid-tracks) soloed))
        edit (view-get state show-id :automation-edit)]
    (cond-> state
      (not= sel sel') (set-selection show-id sel')
      (not range-ok?) (update-in (view-path show-id) dissoc :range)
      (and (seq audition) (not= audition audition')) (view-assoc show-id :audition audition')
      (and (seq soloed) (not= soloed soloed')) (view-assoc show-id :soloed soloed')
      (and edit (nil? (automation/envelope-of cue (:clip-id edit) (:effect-id edit) (:key edit))))
      (update-in (view-path show-id) dissoc :automation-edit)
      true (prune-time-selection show-id cue)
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
        sel (update sel :lanes (partial filterv (shown-lanes state show-id cue)))]
    {:state (if (and (seq (:lanes sel)) (< (double (:start sel)) (double (:end sel))))
              (view-assoc state show-id :auto-selection sel)
              (update-in state (view-path show-id) dissoc :auto-selection))}))

(defn- handle-move-automation-selection
  [{:keys [show-id by state]}]
  (let [sel (view-get state show-id :auto-selection)
        by (cue-timing/finite by)]
    {:state (if (and sel by)
              (let [by (max (double by) (- (double (:start sel))))]
                (view-assoc state show-id :auto-selection
                            (assoc sel :start (+ (double (:start sel)) by) :end (+ (double (:end sel)) by))))
              state)}))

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

(defn- selected-track-id
  [state show-id]
  (first (get-in state [:list-ui (tracks-list-id show-id) :selected-ids])))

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
              (= :replace mode) (update-in (view-path show-id) dissoc :range :time-selection))}))

(defn- handle-clear-selection
  [{:keys [show-id state]}]
  {:state (-> (set-selection state show-id #{})
              (update-in (view-path show-id) dissoc :range :time-selection))})

(defn- effective-regions
  [state show-id cue]
  (let [ts (view-get state show-id :time-selection)
        sel (view-get state show-id :selection)]
    (cond
      (region/active-time-selection? ts)
      (region/selection->regions cue ts)

      (seq sel)
      (let [clips (filterv #(contains? sel (:id %)) (:items cue []))]
        (if-let [cs (region/selection-for-clips clips)]
          (region/selection->regions cue cs)
          []))

      :else [])))

(defn- handle-select-time
  [{:keys [show-id from to lanes extend? snap? state]}]
  (let [cue (shows/show-at state show-id)
        snap-fn (if (false? snap?) #(max 0.0 (double %)) #(max 0.0 (model/snap % (snap-opts state))))
        s (cue-timing/finite from)
        e (cue-timing/finite to)]
    (if-not (and s e (seq lanes))
      {:state state}
      (let [a (snap-fn (min (double s) (double e)))
            b (snap-fn (max (double s) (double e)))
            current (when extend? (view-get state show-id :time-selection))
            merged (if current
                     {:from (min (double (:from current)) a)
                      :to (max (double (:to current)) b)
                      :lanes (vec (distinct (concat (:lanes current) lanes)))}
                     {:from a :to b :lanes (vec (distinct lanes))})
            rs (region/selection->regions cue merged)]
        (if (empty? rs)
          {:state state}
          (let [clean {:from (:from merged) :to (:to merged)
                       :lanes (mapv #(select-keys % [:track :take]) rs)}]
            {:state (cond-> (view-assoc state show-id :time-selection clean)
                      (< (:from clean) (:to clean)) (set-selection show-id #{}))}))))))

(defn- handle-clear-time-selection
  [{:keys [show-id state]}]
  {:state (update-in state (view-path show-id) dissoc :time-selection)})

(defn- handle-delete-selection
  [{:keys [show-id state]}]
  (let [cue (shows/show-at state show-id)
        ts (view-get state show-id :time-selection)
        selection (view-get state show-id :selection)]
    (cond
      (and ts (< (double (:from ts)) (double (:to ts))) (seq (:lanes ts)))
      (let [rs (region/selection->regions cue ts)]
        (if (seq rs)
          (op-effects state show-id {:op :clear-region :regions rs})
          {:state state}))

      (seq selection)
      (op-effects state show-id {:op :delete-clips :clip-ids selection})

      :else {:state state})))

(defn- handle-copy-region
  [{:keys [show-id state]}]
  (let [cue (shows/show-at state show-id)
        rs (effective-regions state show-id cue)
        clip (some-> (region/copy cue rs) (clipboard/region-clip (System/currentTimeMillis)))]
    (if clip
      {:state (assoc-in state [:ui :clipboard] clip)
       :clipboard/write clip}
      {:state state})))

(defn- handle-cut-region
  [{:keys [show-id state]}]
  (let [cue (shows/show-at state show-id)
        rs (effective-regions state show-id cue)
        clip (some-> (region/copy cue rs) (clipboard/region-clip (System/currentTimeMillis)))]
    (if-not clip
      {:state state}
      (let [res (op-effects state show-id {:op :clear-region :regions rs})]
        (-> res
            (update :state assoc-in [:ui :clipboard] clip)
            (assoc :clipboard/write clip)
            (assoc :history/description "Cut"))))))

(defn- handle-paste-region
  [{:keys [show-id state] :as event}]
  (h/with-clipboard event
    (fn [s clip]
      (when-let [region-data (clipboard/payload clip :timeline-region)]
        (when (region/valid-clipboard-region? region-data)
          (let [cue (shows/show-at s show-id)
                ts (view-get s show-id :time-selection)
                raw-at (double (if ts (:from ts) (or (view-get s show-id :cursor-beat) 0.0)))
                at (max 0.0 (model/snap raw-at (snap-opts s)))
                dest-track (or (some-> ts :lanes first :track)
                               (model/insert-track (:tracks cue []) (selected-track-id s show-id)))
                {:keys [cue pasted-ids lanes from to]} (region/paste-result cue region-data at dest-track)
                norm (model/normalize-timeline-cue cue)]
            (when (seq pasted-ids)
              {:state (-> s
                          (assoc-in (shows/show-path show-id) norm)
                          (set-selection show-id pasted-ids)
                          (view-assoc show-id :time-selection (when (seq lanes) {:from from :to to :lanes lanes}))
                          (view-assoc show-id :cursor-beat to)
                          (prune-selection show-id norm))
               :history/description "Paste"})))))))

(defn- handle-duplicate-region
  [{:keys [show-id state]}]
  (let [cue (shows/show-at state show-id)
        ts (view-get state show-id :time-selection)
        rs (effective-regions state show-id cue)]
    (if (seq rs)
      (let [{cue' :cue :keys [pasted-ids selection]} (region/duplicate-result cue rs)]
        (if (identical? cue cue')
          {:state state}
          (let [norm (model/normalize-timeline-cue cue')]
            {:state (-> state
                        (assoc-in (shows/show-path show-id) norm)
                        (set-selection show-id (if (seq pasted-ids) pasted-ids #{}))
                        (cond-> (and ts selection) (view-assoc show-id :time-selection selection))
                        (prune-selection show-id norm))
             :history/description "Duplicate"})))
      {:state state})))

(defn- handle-split-region
  [{:keys [show-id at state]}]
  (let [cue (shows/show-at state show-id)
        ts (view-get state show-id :time-selection)
        sel (view-get state show-id :selection)
        cursor (double (or at (view-get state show-id :cursor-beat) 0.0))]
    (cond
      (and ts (< (double (:from ts)) (double (:to ts))) (seq (:lanes ts)))
      (let [rs (region/selection->regions cue ts)]
        (if (seq rs)
          (op-effects state show-id {:op :split-region :regions rs :snap? false})
          {:state state}))

      (seq sel)
      (op-effects state show-id {:op :split-clips :clip-ids sel :at cursor :snap? false})

      :else
      (let [track (or (selected-track-id state show-id) (some-> ts :lanes first :track))
            rs (if (and track (contains? (model/clip-track-ids (:tracks cue)) track))
                 [{:track track :from cursor :to cursor}]
                 (mapv (fn [t] {:track t :from cursor :to cursor}) (region/lane-order (:tracks cue))))]
        (if (seq rs)
          (op-effects state show-id {:op :split-region :regions rs :snap? false})
          {:state state})))))

(defn- handle-toggle-deactivate
  [{:keys [show-id state]}]
  (let [cue (shows/show-at state show-id)
        sel (view-get state show-id :selection)
        rs (effective-regions state show-id cue)
        clip-ids (cond
                   (seq sel) sel
                   (seq rs) (region/clip-ids-in-regions cue rs)
                   :else #{})]
    (if (seq clip-ids)
      (let [clips (filterv #(contains? clip-ids (:id %)) (:items cue []))
            all-muted? (and (seq clips) (every? #(true? (:muted? %)) clips))]
        (op-effects state show-id {:op :set-clips-muted :clip-ids clip-ids :muted? (not all-muted?)}))
      (if-let [tid (selected-track-id state show-id)]
        (if-let [t (model/find-track (:tracks cue []) tid)]
          (op-effects state show-id {:op :set-track-muted :track-id tid :muted? (not (true? (:muted? t)))})
          {:state state})
        {:state state}))))

(defn- handle-copy-move-clips
  [{:keys [show-id clip-ids delta to-track to-take snap? state]}]
  (let [cue (shows/show-at state show-id)
        clips (filterv #(contains? (set clip-ids) (:id %)) (:items cue []))]
    (if (empty? clips)
      {:state state}
      (let [cs (region/selection-for-clips clips)
            rs (region/selection->regions cue cs)
            copied (region/copy cue rs)
            snap-opt (snap-opts state)
            start0 (double (:from cs))
            target (if (false? snap?)
                     (max 0.0 (+ start0 (double delta)))
                     (max 0.0 (model/snap (+ start0 (double delta)) snap-opt)))
            dest-track (or to-track (:track (first (:rows copied))))
            copied' (if (and (= 1 (count (:rows copied))) (some? to-track))
                      (update copied :rows (fn [rws]
                                             (mapv #(cond-> (assoc % :row 0)
                                                      (some? to-take) (assoc :take to-take)
                                                      (nil? to-take) (dissoc :take))
                                                   rws)))
                      copied)
            {:keys [cue pasted-ids]} (region/paste-result cue copied' target dest-track)
            norm (model/normalize-timeline-cue cue)]
        (if (empty? pasted-ids)
          {:state state}
          {:state (-> state
                      (assoc-in (shows/show-path show-id) norm)
                      (set-selection show-id pasted-ids)
                      (prune-selection show-id norm))
           :history/description "Duplicate"})))))

(defn- handle-delete-automation-selection
  [{:keys [show-id state] :as event}]
  (let [cue (shows/show-at state show-id)
        {:keys [lanes start end]} (view-get state show-id :auto-selection)
        edits (into []
                    (comp (filter (shown-lanes state show-id cue))
                          (mapcat #(automation/lane-targets cue % start end))
                          (map (fn [{:keys [op span]}] (assoc op :edit :replace :span span :points []))))
                    lanes)]
    (if (seq edits)
      (op-effects state show-id {:op :edit-automation :edits edits})
      (handle-delete-selection event))))

(defn- handle-select-track
  [{:keys [show-id track-id state]}]
  {:state (select-track-in-sidebar state show-id track-id)})

(defn- handle-set-cursor-beat
  [{:keys [show-id beat snap? state]}]
  (if-let [b (cue-timing/finite beat)]
    (let [val (if (false? snap?) (max 0.0 (double b)) (max 0.0 (model/snap b (snap-opts state))))]
      {:state (view-assoc state show-id :cursor-beat val)})
    {:state state}))

(defn- handle-escape-or-estop
  [{:keys [show-id state]}]
  (cond
    (view-get state show-id :auto-selection)
    {:state (update-in state (view-path show-id) dissoc :auto-selection)}

    (view-get state show-id :automation-edit)
    {:state (update-in state (view-path show-id) dissoc :automation-edit)}

    (or (seq (view-get state show-id :selection))
        (view-get state show-id :time-selection)
        (view-get state show-id :range))
    {:state (-> (set-selection state show-id #{})
                (update-in (view-path show-id) dissoc :range :time-selection))}

    :else
    {:dispatch {:event/type :transport/estop}}))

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
        (if (>= (- (double b) (double a)) takes/min-clip-length)
          {:state (-> state
                      (view-assoc show-id :range {:track-id track-id :take-id take-id :start a :end b})
                      (set-selection show-id #{}))}
          {:state state}))
      {:state state})))

(defn- handle-comp-range
  [{:keys [show-id state]}]
  (let [cue (shows/show-at state show-id)
        ts (view-get state show-id :time-selection)
        ts-lane (when (and ts (= 1 (count (:lanes ts))) (< (double (:from ts)) (double (:to ts))))
                  (first (:lanes ts)))
        {:keys [track-id take-id start end]} (or (when (:take ts-lane)
                                                  {:track-id (:track ts-lane) :take-id (:take ts-lane)
                                                   :start (:from ts) :end (:to ts)})
                                                (view-get state show-id :range))]
    (if (and take-id (take-of cue track-id take-id))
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

(def ^:private straight-grids [4.0 2.0 1.0 0.5 0.25 0.125 0.0625])

(defn- handle-set-grid
  [{:keys [action state]}]
  (let [{:keys [enabled? value triplet? adaptive?] :as current} (snap-opts state)
        cur-val (double (or value 0.25))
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
    {:state (if (= next-snap current) state (prefs-assoc state [:snap] next-snap))}))

(defn- handle-toggle-loop
  [{:keys [show-id state]}]
  (let [enabled? (boolean (get-in state (conj (shows/show-path show-id) :loop :enabled?)))]
    (op-effects state show-id {:op :set-loop :enabled? (not enabled?)})))

(defn- handle-loop-selection
  [{:keys [show-id state]}]
  (let [cue (shows/show-at state show-id)
        span (time-span-of state show-id cue)
        brace (model/loop-brace cue)]
    (if span
      (let [[s e] span
            dur (- (double e) (double s))
            same? (and (get-in cue [:loop :enabled?])
                       brace
                       (< (Math/abs (- (double (first brace)) (double s))) 1e-6)
                       (< (Math/abs (- (- (double (second brace)) (double (first brace))) dur)) 1e-6))]
        (if same?
          (op-effects state show-id {:op :set-loop :enabled? false})
          (op-effects state show-id {:op :set-loop :enabled? true :start s :duration dur})))
      (handle-toggle-loop {:show-id show-id :state state}))))

(defn- handle-select-loop
  [{:keys [show-id state]}]
  (let [cue (shows/show-at state show-id)]
    (if-let [[s e] (model/loop-brace cue)]
      (let [lanes (mapv (fn [t] {:track t}) (region/lane-order (:tracks cue [])))]
        {:state (-> (view-assoc state show-id :time-selection {:from s :to e :lanes lanes})
                    (set-selection show-id #{}))})
      {:state state})))

(defn- handle-nudge-loop
  [{:keys [show-id direction resize? state]}]
  (let [cue (shows/show-at state show-id)
        grid (editor-defaults/grid-step (snap-opts state))
        step (if (= :left direction) (- grid) grid)]
    (if-let [[s e] (model/loop-brace cue)]
      (if resize?
        (op-effects state show-id {:op :trim-loop-end :to (max (+ (double s) takes/min-clip-length) (+ (double e) step)) :snap? false})
        (op-effects state show-id {:op :move-loop :delta step :snap? false}))
      {:state state})))

(defn- handle-toggle-solo
  [{:keys [show-id track-id state]}]
  (let [tid (or track-id (selected-track-id state show-id))
        soloed (or (view-get state show-id :soloed) #{})]
    (if (and tid (model/find-track (:tracks (shows/show-at state show-id) []) tid))
      {:state (view-assoc state show-id :soloed
                          (if (contains? soloed tid) (disj soloed tid) (conj soloed tid)))}
      {:state state})))

(defn- handle-toggle-fold-track
  [{:keys [show-id track-id state]}]
  (let [tid (or track-id (selected-track-id state show-id))
        cue (shows/show-at state show-id)
        track (when tid (model/find-track (:tracks cue []) tid))]
    (if (and track (model/track-group? track))
      (op-effects state show-id {:op :set-collapsed :track-id tid :collapsed? (not (true? (:collapsed? track)))})
      {:state state})))

(defn- handle-group-selected-tracks
  [{:keys [show-id state]}]
  (let [ids (get-in state [:list-ui (tracks-list-id show-id) :selected-ids])]
    (if (seq ids)
      (let [fid (random-uuid)
            res (op-effects state show-id {:op :group-tracks :track-ids ids :folder-id fid})]
        (cond-> res
          (:history/description res) (update :state select-track-in-sidebar show-id fid)))
      {:state state})))

(defn- handle-ungroup-selected-track
  [{:keys [show-id state]}]
  (let [tid (selected-track-id state show-id)
        cue (shows/show-at state show-id)
        track (when tid (model/find-track (:tracks cue []) tid))]
    (if (and track (model/track-group? track))
      (op-effects state show-id {:op :ungroup-track :track-id tid})
      {:state state})))

(defn- handle-set-track-height
  [{:keys [show-id track-id height delta state]}]
  (let [tid (or track-id (selected-track-id state show-id))]
    (if tid
      (let [heights (or (view-get state show-id :track-heights) {})
            cur (double (get heights tid (:track-h layout/metrics)))
            fh (cue-timing/finite height)
            fd (double (or (cue-timing/finite delta) 0.0))
            h (layout/clamp-track-height (if fh fh (+ cur fd)))]
        {:state (view-assoc state show-id :track-heights (assoc heights tid h))})
      {:state state})))

(defn- handle-toggle-arm-track
  [{:keys [show-id track-id state]}]
  (let [tid (or track-id (selected-track-id state show-id))
        cue (shows/show-at state show-id)
        track (when tid (model/find-track (:tracks cue []) tid))]
    (if (and track (model/leaf-track? track) (seq (get-in track [:record :input])))
      (let [armed (get-in state [:recording :armed show-id] #{})
            on? (not (contains? armed tid))]
        {:state (update-in state [:recording :armed show-id] (fnil (if on? conj disj) #{}) tid)})
      {:state state})))

(defn- handle-nudge-selection
  [{:keys [show-id delta-beats direction extend? state]}]
  (let [grid (editor-defaults/grid-step (snap-opts state))
        fd (cue-timing/finite delta-beats)
        step (double (cond
                       fd fd
                       (= :left direction) (- grid)
                       (= :right direction) grid
                       :else grid))
        ts (view-get state show-id :time-selection)
        selection (view-get state show-id :selection)
        cue (shows/show-at state show-id)]
    (cond
      (and extend? ts)
      (let [new-to (max (double (:from ts)) (+ (double (:to ts)) step))]
        {:state (view-assoc state show-id :time-selection (assoc ts :to new-to))})

      (region/active-time-selection? ts)
      (let [rs (region/selection->regions cue ts)
            applied (max (- (double (:from ts))) step)
            res (op-effects state show-id {:op :move-region :regions rs :delta applied :snap? false})]
        (if (:history/description res)
          (-> res
              (update :state view-assoc show-id :time-selection
                      (assoc ts :from (+ (double (:from ts)) applied)
                             :to (+ (double (:to ts)) applied)))
              (assoc :history/coalesce-key [:timeline/nudge-selection show-id]))
          {:state (view-assoc state show-id :time-selection
                              (assoc ts :from (+ (double (:from ts)) applied)
                                     :to (+ (double (:to ts)) applied)))}))

      (seq selection)
      (let [res (op-effects state show-id {:op :move-clips :clip-ids selection :delta step :snap? false})]
        (cond-> res
          (:history/description res) (assoc :history/coalesce-key [:timeline/nudge-selection show-id])))

      :else
      (let [cursor (max 0.0 (+ (double (or (view-get state show-id :cursor-beat) 0.0)) step))]
        {:state (view-assoc state show-id :cursor-beat cursor)}))))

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

(defn- handle-set-browser-width
  [{:keys [width state]}]
  {:state (prefs-assoc state [:add-panel :width] (editor-defaults/clamp-browser-width width))})

(defn- handle-set-browser-category
  [{:keys [category state]}]
  {:state (prefs-assoc state [:add-panel :category] (or category :all))})

(defn- handle-set-browser-search
  [{:keys [fx/event query state]}]
  (let [text (if (string? event) event (if (string? query) query ""))]
    {:state (prefs-assoc state [:add-panel :search] text)}))

(defn- handle-browser-select
  [{:keys [item state]}]
  {:state (prefs-assoc state [:add-panel :selected] item)})

(defn- handle-open-browser-search
  [{:keys [state]}]
  {:state (-> state
              (prefs-assoc [:add-panel :open?] true)
              (update-in [:ui :timeline-prefs :add-panel :search-focus-n] (fnil inc 0)))})

(defn- handle-add-grid-cue-to-track
  [{:keys [show-id item-id track-id take-id start state]}]
  (let [grid-cue (get-in state [:chains :cue-chains item-id])
        cue (shows/show-at state show-id)]
    (if (or (not (map? grid-cue)) (empty? (:items grid-cue)) (nil? cue))
      {:state state}
      (let [dest-track (model/insert-track (:tracks cue []) track-id)
            cursor (view-get state show-id :cursor-beat)
            at (max 0.0 (model/snap (double (or start cursor 0.0)) (snap-opts state)))
            dur model/default-clip-length
            clip-id (random-uuid)
            clip (cond-> {:id clip-id
                          :type :group
                          :name (or (:name grid-cue) "Grid Cue")
                          :enabled? true
                          :track-id dest-track
                          :timeline/start at
                          :timeline/duration dur
                          :items (chains/deep-copy-items (vec (:items grid-cue [])))}
                   take-id (assoc :take-id take-id))
            norm (-> cue
                     (update :items #(conj (region/overwrite-for-items (or % []) [clip]) clip))
                     (model/normalize-timeline-cue))]
        {:state (-> state
                    (assoc-in (shows/show-path show-id) norm)
                    (view-assoc show-id :cursor-beat (+ at dur))
                    (set-selection show-id #{clip-id})
                    (select-track-in-sidebar show-id dest-track)
                    (prune-selection show-id norm))
         :history/description "Add Grid Cue"}))))

(defn- handle-set-add-panel-tab
  [{:keys [panel tab-id state]}]
  {:state (prefs-assoc state [:add-panel (if (= panel :effect) :effect-tab :preset-tab)] tab-id)})

(defn- clip-length
  [state show-id preset-id params]
  (some->> (presets/clip-beats preset-id params (playback/cue-bpm (shows/show-at state show-id) (ex/bpm state)))
           (max takes/min-clip-length)))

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
  #{:float :int :choice :boolean :text})

(defn- clip-param-value
  [spec {:keys [text] :as event}]
  (if (contains? event :text)
    (phrases/parse-number-text text (:min event) (:max event) (:is-int? event))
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

(defn- handle-apply-clip-look
  [{:keys [show-id clip-id look-id state]}]
  (let [look (presets/look-params (:preset-id (show-clip state show-id clip-id)) look-id)
        result (set-clip-params state show-id clip-id look)]
    (cond-> result
      (:history/description result) (assoc :history/description "Apply Look"))))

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
  (let [timing (active-timing state show-id)]
    (if (and timing (not (:paused? timing)))
      (handle-stop event)
      (handle-play (assoc event :from (or (view-get state show-id :cursor-beat) 0.0))))))

(defn- handle-toggle-play
  [{:keys [show-id state] :as event}]
  (let [timing (active-timing state show-id)]
    (if (and timing (not (:paused? timing)))
      (handle-pause event)
      (handle-play (dissoc event :from)))))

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
  (let [sel (view-get state show-id :selection)
        tid (selected-track-id state show-id)
        target-id (or (first sel) tid)]
    {:state (if target-id
              (view-assoc state show-id :renaming-id target-id)
              state)}))

(def ^:private show-handlers
  {:timeline/select-items handle-select-items
   :timeline/select-time handle-select-time
   :timeline/clear-time-selection handle-clear-time-selection
   :timeline/clear-selection handle-clear-selection
   :timeline/delete-selection handle-delete-selection
   :timeline/copy-region handle-copy-region
   :timeline/cut-region handle-cut-region
   :timeline/paste-region handle-paste-region
   :timeline/duplicate-region handle-duplicate-region
   :timeline/split-region handle-split-region
   :timeline/toggle-deactivate handle-toggle-deactivate
   :timeline/start-rename handle-start-rename
   :timeline/copy-move-clips handle-copy-move-clips
   :timeline/select-track handle-select-track
   :timeline/set-cursor-beat handle-set-cursor-beat

   :timeline/nudge-selection handle-nudge-selection

   :timeline/toggle-loop handle-toggle-loop
   :timeline/loop-selection handle-loop-selection
   :timeline/select-loop handle-select-loop
   :timeline/nudge-loop handle-nudge-loop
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
   :timeline/play-from-cursor (partial unless-chasing handle-play-from-cursor)
   :timeline/continue-play (partial unless-chasing handle-toggle-play)
   :timeline/toggle-play (partial unless-chasing handle-toggle-play)
   :timeline/escape-or-estop handle-escape-or-estop
   :timeline/stop (partial unless-chasing handle-stop)
   :timeline/seek (partial unless-chasing handle-seek)

   :timeline/update-tracks handle-update-tracks
   :timeline/add-track handle-add-track
   :timeline/add-folder handle-add-folder
   :timeline/set-track-target handle-set-track-target
   :timeline/set-clip-target handle-set-clip-target

   :timeline/add-preset-to-track handle-add-preset-to-track
   :timeline/add-grid-cue-to-track handle-add-grid-cue-to-track
   :timeline/update-clip-param handle-update-clip-param
   :timeline/update-clip-color handle-update-clip-color
   :timeline/apply-clip-look handle-apply-clip-look
   :timeline/add-effect-to-item handle-add-effect-to-timeline-item

   :timeline/edit-envelope handle-edit-envelope
   :timeline/close-envelope handle-close-envelope
   :timeline/select-automation handle-select-automation
   :timeline/clear-automation-selection handle-clear-automation-selection
   :timeline/move-automation-selection handle-move-automation-selection
   :timeline/delete-automation-selection handle-delete-automation-selection
   :timeline/automate-track-param handle-automate-track-param
   :timeline/toggle-draw-mode handle-toggle-draw-mode
   :timeline/toggle-automation-mode handle-toggle-automation-mode
   :timeline/show-lane handle-show-lane
   :timeline/hide-lane handle-hide-lane
   :timeline/toggle-fold-lanes handle-toggle-fold-lanes
   :timeline/re-enable-all handle-re-enable-all
   :timeline/insert-silence handle-insert-silence
   :timeline/delete-time handle-delete-time
   :timeline/copy-time handle-copy-time
   :timeline/cut-time handle-cut-time
   :timeline/paste-time handle-paste-time
   :timeline/duplicate-time handle-duplicate-time
   :timeline/consolidate handle-consolidate
   :timeline/copy-automation handle-copy-automation
   :timeline/paste-automation handle-paste-automation
   :timeline/insert-shape handle-insert-shape
   :timeline/clear-automation handle-clear-automation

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
      :timeline/toggle-inspector (handle-toggle-inspector event)
      :timeline/set-detail-height (handle-set-detail-height event)
      :timeline/set-ruler-mode (handle-set-ruler-mode event)
      :timeline/toggle-add-panel (handle-toggle-add-panel event)
      :timeline/open-browser-search (handle-open-browser-search event)
      :timeline/set-browser-width (handle-set-browser-width event)
      :timeline/set-browser-category (handle-set-browser-category event)
      :timeline/set-browser-search (handle-set-browser-search event)
      :timeline/browser-select (handle-browser-select event)
      :timeline/set-add-panel-tab (handle-set-add-panel-tab event)
      :timeline/set-quantize (handle-set-quantize event)
      :timeline/open-quantize-settings (handle-open-quantize-settings event)

      (do
        (log/warn "Unknown timeline event:" type)
        {}))))
