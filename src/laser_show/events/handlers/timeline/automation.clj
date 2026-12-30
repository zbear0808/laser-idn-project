(ns laser-show.events.handlers.timeline.automation
  "Timeline automation event handlers: inline/Master lanes, clip envelopes,
   automation mode, draw mode, shapes, clipboard, and re-enable."
  (:require [laser-show.animation.cue-timing :as cue-timing]
            [laser-show.animation.effects :as effects]
            [laser-show.animation.param-curves :as curves]
            [laser-show.common.util :as u]
            [laser-show.events.handlers.modulator :as modulator]
            [laser-show.events.handlers.timeline.common :as tc]
            [laser-show.events.handlers.timeline.region :as tr]
            [laser-show.events.helpers :as h]
            [laser-show.state.clipboard :as clipboard]
            [laser-show.state.extractors :as ex]
            [laser-show.timeline.automation :as automation]
            [laser-show.timeline.editor-defaults :as editor-defaults]
            [laser-show.timeline.marker :as marker]
            [laser-show.timeline.model :as model]
            [laser-show.timeline.playback :as playback]
            [laser-show.timeline.shows :as shows]))

(defn handle-toggle-draw-mode
  [{:keys [state show-id]}]
  {:state (tc/view-assoc state show-id :draw-mode? (not (tc/view-get state show-id :draw-mode?)))})

(defn handle-toggle-automation-mode
  [{:keys [state show-id]}]
  {:state (tc/view-assoc state show-id :automation-mode? (not (tc/view-get state show-id :automation-mode?)))})

(defn- prune-to-view
  [state show-id]
  (let [cue (shows/show-at state show-id)]
    (-> state
        (tc/prune-auto-selection show-id cue)
        (tc/prune-auto-point show-id cue))))

(defn- update-lanes
  [state show-id k owner f]
  (let [lanes (tc/view-get state show-id k)
        entries (f (get lanes owner []))]
    (tc/view-assoc state show-id k (if (seq entries) (assoc lanes owner entries) (dissoc lanes owner)))))

(defn- without-lane
  [entry]
  (fn [entries] (u/removev #(= entry %) entries)))

(defn- with-lane
  [entry]
  (fn [entries] (if (some #(= entry %) entries) entries (conj entries entry))))

(defn- show-lane
  [state show-id owner entry]
  (-> state
      (update-lanes show-id :shown-lanes owner (with-lane entry))
      (update-lanes show-id :hidden-lanes owner (without-lane entry))
      (tc/view-assoc show-id :folded-lanes (disj (tc/view-get state show-id :folded-lanes) owner))))

(defn- hide-lane
  [state show-id owner entry]
  (-> state
      (update-lanes show-id :shown-lanes owner (without-lane entry))
      (update-lanes show-id :hidden-lanes owner (with-lane entry))
      (prune-to-view show-id)))

(defn handle-show-lane
  [{:keys [state show-id owner-id effect-id param-key]}]
  {:state (show-lane state show-id owner-id [effect-id param-key])})

(defn handle-hide-lane
  [{:keys [state show-id owner-id effect-id param-key]}]
  {:state (hide-lane state show-id owner-id [effect-id param-key])})

(defn handle-show-master-lane
  [{:keys [state show-id slot]}]
  {:state (if (contains? automation/fader-slots slot)
            (-> state
                (tc/view-assoc show-id :automation-mode? true)
                (show-lane show-id :master slot))
            state)})

(defn handle-hide-master-lane
  [{:keys [state show-id slot]}]
  {:state (hide-lane state show-id :master slot)})

(defn handle-automate-track-param
  [{:keys [show-id track-id effect-instance-id param-key state]}]
  {:state (if (automation/track-envelope-of (shows/show-at state show-id) track-id effect-instance-id param-key)
            (-> state
                (tc/view-assoc show-id :automation-mode? true)
                (show-lane show-id track-id [effect-instance-id param-key]))
            state)})

(defn handle-toggle-fold-lanes
  [{:keys [state show-id track-id]}]
  (let [folded (tc/view-get state show-id :folded-lanes)]
    {:state (-> state
                (tc/view-assoc show-id :folded-lanes
                               (if (contains? folded track-id) (disj folded track-id) (conj folded track-id)))
                (prune-to-view show-id))}))

(defn handle-re-enable-all
  [{:keys [state show-id]}]
  (let [res (tc/op-effects state show-id {:op :re-enable-all-automation})]
    (assoc res :dispatch {:event/type :automation/re-enable})))

(defn handle-copy-automation
  [{:keys [show-id lane state]}]
  (let [cue (shows/show-at state show-id)
        {:keys [lanes start end]} (tc/view-get state show-id :auto-selection)
        from-lane (if (some? lane) lane (first lanes))]
    (if (and from-lane start end (< (double start) (double end)))
      (if-let [{:keys [origin points]} (automation/lane-target cue from-lane)]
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

(defn handle-paste-automation
  [{:keys [show-id lane state] :as event}]
  (h/with-clipboard event
    (fn [s clip]
      (when-let [{:keys [points length]} (clipboard/payload clip :automation-points)]
        (let [cue (shows/show-at s show-id)
              {:keys [lanes start]} (tc/view-get s show-id :auto-selection)
              at (double (or start (tc/view-get s show-id :cursor-beat)))
              len (double (or (cue-timing/finite length) 0.0))
              to-lane (if (some? lane) lane (first lanes))]
          (when to-lane
            (when-let [{:keys [op origin]} (automation/lane-target cue to-lane)]
              (let [lo (- at (double origin))
                    hi (+ lo len)
                    shifted (mapv (fn [p] (into [(+ lo (double (nth p 0))) (nth p 1)] (subvec (vec p) 2))) points)]
                (tc/op-effects s show-id (assoc op :edit :replace :span [lo hi] :points shifted))))))))))

(defn handle-insert-shape
  [{:keys [show-id lane shape cycles start end state]}]
  (let [cue (shows/show-at state show-id)
        auto-sel (tc/view-get state show-id :auto-selection)
        target-lane (or lane (first (:lanes auto-sel)))
        s (double (or start (:start auto-sel) (tc/view-get state show-id :cursor-beat)))
        e (double (or end (:end auto-sel) (+ s 4.0)))
        cyc (max 1 (long (or (cue-timing/finite cycles) 1)))]
    (if-let [{:keys [op origin]} (when target-lane (automation/lane-target cue target-lane))]
      (tc/op-effects state show-id
                     (assoc op :edit :insert-shape
                            :span [(- s (double origin)) (- e (double origin))]
                            :shape shape :cycles cyc))
      {:state state})))

(defn handle-shape-automation
  [{:keys [show-id lane beat shape state]}]
  (let [cue (shows/show-at state show-id)
        {:keys [lanes start end]} (tc/view-get state show-id :auto-selection)
        beat (double beat)
        edits (if (and (some #{lane} lanes) (<= (double start) beat (double end)))
                (into [] (comp (mapcat #(automation/lane-targets cue % start end))
                               (map (fn [{:keys [op span]}] (assoc op :edit :shape :span span :shape shape))))
                      lanes)
                (when-let [{:keys [op origin points]} (automation/lane-target cue lane)]
                  [(assoc op :edit :shape :segment (dec (curves/index-after points (- beat (double origin)))) :shape shape)]))]
    (if (seq edits)
      (tc/op-effects state show-id {:op :edit-automation :edits edits})
      {:state state})))

(defn handle-clear-automation
  [{:keys [show-id lane state]}]
  (let [cue (shows/show-at state show-id)]
    (if-let [{:keys [op]} (when lane (automation/lane-target cue lane))]
      (tc/op-effects state show-id (assoc op :edit :clear))
      {:state state})))

(defn- node-ids
  [node]
  (into #{} (map :id) (tree-seq map? #(concat (:effects %) (:items %)) node)))

(defn open-lanes
  "state with the lanes of effect e of clip clip-id open under it, unfolded."
  [state show-id clip-id e]
  (if-let [clip (u/seek #(= clip-id (:id %)) (:items (shows/show-at state show-id)))]
    (-> state
        (tc/view-assoc show-id :open-clips (assoc (tc/view-get state show-id :open-clips) (:track-id clip) clip-id))
        (tc/view-assoc show-id :open-effects (conj (tc/view-get state show-id :open-effects) e))
        (tc/view-assoc show-id :folded-groups (reduce disj (tc/view-get state show-id :folded-groups) (node-ids clip))))
    state))

(defn- with-first-point
  [state show-id clip-id e k]
  (let [cue (shows/show-at state show-id)
        lane (automation/envelope-lane clip-id e k)
        {:keys [op origin points]} (automation/lane-target cue lane)
        {:keys [beat]} (marker/place cue e (tc/view-get state show-id :cursor-beat))]
    (if (seq points)
      {:state state}
      (let [own (- (double beat) (double origin))]
        (-> (tc/op-effects state show-id (assoc op :edit :set :point [own (marker/value-now cue e k own (playback/cue-bpm cue (ex/bpm state)))]))
            (assoc :history/description "Add Automation")
            (update :state #(tc/view-assoc % show-id :auto-point (automation/point-at (shows/show-at % show-id) lane beat nil))))))))

(defn handle-edit-envelope
  [{:keys [show-id clip-id effect-instance-id param-key state]}]
  (if-let [{:keys [clip]} (automation/envelope-of (shows/show-at state show-id) clip-id effect-instance-id param-key)]
    (-> state
        (tc/set-selection show-id #{(:id clip)})
        (open-lanes show-id clip-id effect-instance-id)
        (update-lanes show-id :hidden-lanes clip-id (without-lane [effect-instance-id param-key]))
        (with-first-point show-id clip-id effect-instance-id param-key))
    {:state state}))

(defn handle-set-wave
  "Switches the wave of parameter :param-key of a clip's effect on (:on?, as its card's ∿) and
   opens its lane, or off."
  [{:keys [state show-id clip-id owner-id effect-instance-id param-key on?]}]
  (let [fx (automation/effect-of (shows/show-at state show-id) effect-instance-id)
        result (modulator/handle {:event/type :modulator/toggle :state state :fx/event on?
                                  :domain :timeline-items :entity-key (shows/play-key show-id)
                                  :owner-id owner-id :effect-instance-id effect-instance-id
                                  :param-key param-key :param-spec (get (effects/number-specs (:effect-id fx)) param-key)})]
    (if (:state result)
      (cond-> (assoc result :history/description (if on? "Add Wave" "Turn Wave Off"))
        on? (update :state #(-> (tc/set-selection % show-id #{clip-id})
                                (open-lanes show-id clip-id effect-instance-id))))
      {:state state})))

(defn handle-toggle-clip-effects
  [{:keys [show-id clip-id state]}]
  (let [clip (u/seek #(= clip-id (:id %)) (:items (shows/show-at state show-id)))
        open (tc/view-get state show-id :open-clips)
        track-id (:track-id clip)]
    {:state (if clip
              (-> state
                  (tc/view-assoc show-id :open-clips (if (= clip-id (get open track-id)) (dissoc open track-id) (assoc open track-id clip-id)))
                  (prune-to-view show-id))
              state)}))

(defn handle-toggle-effect-row
  [{:keys [show-id node-id group? state]}]
  (let [k (if group? :folded-groups :open-effects)
        ids (tc/view-get state show-id k)]
    {:state (-> state
                (tc/view-assoc show-id k (if (contains? ids node-id) (disj ids node-id) (conj ids node-id)))
                (prune-to-view show-id))}))

(defn reveal
  "state with clip clip-id selected and its row of cards scrolled to effect node-id's."
  [state show-id clip-id node-id]
  (-> state
      (tc/set-selection show-id #{clip-id})
      (tc/view-assoc show-id :revealed {:effect-id node-id :n (inc (long (:n (tc/view-get state show-id :revealed) 0)))})))

(defn- fold-cards
  [state show-id effect-ids fold?]
  (tc/view-assoc state show-id :folded-cards
                 (reduce (if fold? conj disj) (tc/view-get state show-id :folded-cards) (remove nil? effect-ids))))

(defn handle-fold-cards
  [{:keys [state show-id effect-ids fold?]}]
  {:state (fold-cards state show-id effect-ids fold?)})

(defn handle-reveal-effect
  [{:keys [show-id clip-id node-id state]}]
  {:state (-> (reveal state show-id clip-id node-id)
              (fold-cards show-id [node-id] false))})

(defn handle-toggle-write-curves
  [{:keys [state show-id effect-instance-id]}]
  (let [on (tc/view-get state show-id :write-curves)]
    {:state (tc/view-assoc state show-id :write-curves
                           (if (contains? on effect-instance-id) (disj on effect-instance-id) (conj on effect-instance-id)))}))

(defn handle-select-point
  [{:keys [state show-id lane beat index]}]
  (let [cue (shows/show-at state show-id)
        [lo hi] (:lit (automation/lane-target cue lane))]
    {:state (if lo
              (let [beat (Math/clamp (double beat) (double lo) (double hi))]
                (-> state
                    (tc/view-assoc show-id :cursor-beat beat)
                    (tc/view-assoc show-id :auto-point (automation/point-at cue lane beat index))))
              state)}))

(defn handle-delete-point
  [{:keys [state show-id]}]
  (let [cue (shows/show-at state show-id)
        {:keys [lane] :as point} (tc/view-get state show-id :auto-point)]
    (if-let [i (automation/point-index cue point)]
      (tc/op-effects state show-id (assoc (:op (automation/lane-target cue lane)) :edit :remove :index i))
      {:state state})))

(defn handle-select-automation
  [{:keys [show-id lanes start end snap? extend? state]}]
  (let [cue (shows/show-at state show-id)
        snap (if snap? #(max 0.0 (model/snap % (tc/snap-opts state))) #(max 0.0 (double %)))
        given {:lanes (vec (distinct lanes)) :start (snap (min (double start) (double end))) :end (snap (max (double start) (double end)))}
        current (when extend? (tc/view-get state show-id :auto-selection))
        sel (if current
              {:lanes (vec (distinct (concat (:lanes current) (:lanes given))))
               :start (min (double (:start current)) (double (:start given)))
               :end (max (double (:end current)) (double (:end given)))}
              given)
        sel (update sel :lanes (partial filterv (tc/shown-lanes state show-id cue)))]
    {:state (if (and (seq (:lanes sel)) (< (double (:start sel)) (double (:end sel))))
              (-> (tc/view-assoc state show-id :auto-selection sel)
                  (update-in (tc/view-path show-id) dissoc :time-selection :auto-point))
              (update-in state (tc/view-path show-id) dissoc :auto-selection))}))

(defn handle-move-automation-selection
  [{:keys [show-id by state]}]
  (let [sel (tc/view-get state show-id :auto-selection)
        by (cue-timing/finite by)]
    {:state (if (and sel by)
              (let [by (max (double by) (- (double (:start sel))))]
                (tc/view-assoc state show-id :auto-selection
                               (assoc sel :start (+ (double (:start sel)) by) :end (+ (double (:end sel)) by))))
              state)}))

(defn handle-clear-automation-selection
  [{:keys [show-id state]}]
  {:state (update-in state (tc/view-path show-id) dissoc :auto-selection)})

(defn- simplify-edit
  [{:keys [op points origin]} span]
  (when (seq points)
    (assoc op
           :edit :simplify
           :span (if-let [[start end] span]
                   [(- (double start) (double origin)) (- (double end) (double origin))]
                   [(first (first points)) (first (peek points))])
           :epsilon editor-defaults/simplify-epsilon)))

(defn handle-simplify-automation
  [{:keys [show-id lane state]}]
  (let [cue (shows/show-at state show-id)
        {:keys [lanes start end]} (tc/view-get state show-id :auto-selection)
        edits (into []
                    (keep (fn [l]
                            (when-let [target (automation/lane-target cue l)]
                              (simplify-edit target (when (some #{l} lanes) [start end])))))
                    (if lane [lane] lanes))]
    (if (seq edits)
      (tc/op-effects state show-id {:op :edit-automation :edits edits})
      {:state state})))

(defn handle-delete-automation-selection
  [{:keys [show-id state] :as event}]
  (let [cue (shows/show-at state show-id)
        {:keys [lanes start end]} (tc/view-get state show-id :auto-selection)
        edits (into []
                    (comp (filter (tc/shown-lanes state show-id cue))
                          (mapcat #(automation/lane-targets cue % start end))
                          (map (fn [{:keys [op span]}] (assoc op :edit :replace :span span :points []))))
                    lanes)]
    (if (seq edits)
      (tc/op-effects state show-id {:op :edit-automation :edits edits})
      (tr/handle-delete-selection event))))
