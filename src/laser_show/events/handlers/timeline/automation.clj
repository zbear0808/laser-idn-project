(ns laser-show.events.handlers.timeline.automation
  "Timeline automation event handlers: inline/Master lanes, clip envelopes,
   automation mode, draw mode, shapes, clipboard, and re-enable."
  (:require [laser-show.animation.cue-timing :as cue-timing]
            [laser-show.common.util :as u]
            [laser-show.events.handlers.timeline.common :as tc]
            [laser-show.events.handlers.timeline.region :as tr]
            [laser-show.events.helpers :as h]
            [laser-show.state.clipboard :as clipboard]
            [laser-show.timeline.automation :as automation]
            [laser-show.timeline.model :as model]
            [laser-show.timeline.replay :as replay]
            [laser-show.timeline.shows :as shows]))

(defn handle-toggle-draw-mode
  [{:keys [state show-id]}]
  {:state (tc/view-assoc state show-id :draw-mode? (not (tc/view-get state show-id :draw-mode?)))})

(defn handle-toggle-automation-mode
  [{:keys [state show-id]}]
  {:state (tc/view-assoc state show-id :automation-mode? (not (tc/view-get state show-id :automation-mode?)))})

(defn handle-show-lane
  [{:keys [state show-id track-id effect-id param-key]}]
  (let [lanes (or (tc/view-get state show-id :shown-lanes) {})
        cur (vec (get lanes track-id []))
        entry [effect-id param-key]]
    {:state (if (some #(= entry %) cur)
              state
              (tc/view-assoc state show-id :shown-lanes (assoc lanes track-id (conj cur entry))))}))

(defn handle-show-master-lane
  [{:keys [state show-id slot]}]
  (if-not (contains? automation/fader-slots slot)
    {:state state}
    (let [lanes (or (tc/view-get state show-id :shown-lanes) {})
          cur (vec (get lanes :master []))
          lanes' (if (some #(= slot %) cur) lanes (assoc lanes :master (conj cur slot)))]
      {:state (-> state
                  (tc/view-assoc show-id :automation-mode? true)
                  (tc/view-assoc show-id :shown-lanes lanes'))})))


(defn handle-hide-master-lane
  [{:keys [state show-id slot]}]
  (let [lanes (or (tc/view-get state show-id :shown-lanes) {})
        cur (u/removev #(= slot %) (get lanes :master []))
        s1 (tc/view-assoc state show-id :shown-lanes
                       (if (empty? cur) (dissoc lanes :master) (assoc lanes :master cur)))]
    {:state (tc/prune-auto-selection s1 show-id (get-in s1 (shows/show-path show-id)))}))

(defn handle-hide-lane
  [{:keys [state show-id track-id effect-id param-key]}]
  (let [lanes (or (tc/view-get state show-id :shown-lanes) {})
        entry [effect-id param-key]
        cur (u/removev #(= entry %) (get lanes track-id []))
        s1 (tc/view-assoc state show-id :shown-lanes
                       (if (empty? cur) (dissoc lanes track-id) (assoc lanes track-id cur)))]
    {:state (tc/prune-auto-selection s1 show-id (get-in s1 (shows/show-path show-id)))}))

(defn handle-toggle-fold-lanes
  [{:keys [state show-id track-id]}]
  (let [folded (or (tc/view-get state show-id :folded-lanes) #{})
        s1 (tc/view-assoc state show-id :folded-lanes
                       (if (contains? folded track-id) (disj folded track-id) (conj folded track-id)))]
    {:state (tc/prune-auto-selection s1 show-id (get-in s1 (shows/show-path show-id)))}))

(defn handle-re-enable-all
  [{:keys [state show-id]}]
  (let [res (tc/op-effects state show-id {:op :re-enable-all-automation})]
    (assoc res :dispatch {:event/type :automation/re-enable})))


(defn handle-copy-automation
  [{:keys [show-id state]}]
  (let [cue (shows/show-at state show-id)
        {:keys [lanes start end]} (tc/view-get state show-id :auto-selection)]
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

(defn handle-paste-automation
  [{:keys [show-id state] :as event}]
  (h/with-clipboard event
    (fn [s clip]
      (when-let [{:keys [points length]} (clipboard/payload clip :automation-points)]
        (let [cue (shows/show-at s show-id)
              {:keys [lanes start]} (tc/view-get s show-id :auto-selection)
              at (double (or start (tc/view-get s show-id :cursor-beat) 0.0))
              len (double (or (cue-timing/finite length) 0.0))]
          (when (seq lanes)
            (when-let [{:keys [op origin]} (automation/lane-target cue (first lanes) nil)]
              (let [lo (- at (double origin))
                    hi (+ lo len)
                    shifted (mapv (fn [p] [(+ lo (double (nth p 0))) (nth p 1)]) points)]
                (tc/op-effects s show-id (assoc op :edit :replace :span [lo hi] :points shifted))))))))))

(defn handle-insert-shape
  [{:keys [show-id lane shape cycles start end state]}]
  (let [cue (shows/show-at state show-id)
        auto-sel (tc/view-get state show-id :auto-selection)
        target-lane (or lane (first (:lanes auto-sel)))
        s (double (or start (:start auto-sel) (tc/view-get state show-id :cursor-beat) 0.0))
        e (double (or end (:end auto-sel) (+ s 4.0)))
        cyc (max 1 (long (or (cue-timing/finite cycles) 1)))]
    (if-let [{:keys [op origin]} (when target-lane (automation/lane-target cue target-lane nil))]
      (tc/op-effects state show-id
                  (assoc op :edit :insert-shape
                         :span [(- s (double origin)) (- e (double origin))]
                         :shape shape :cycles cyc))
      {:state state})))

(defn handle-clear-automation
  [{:keys [show-id lane state]}]
  (let [cue (shows/show-at state show-id)]
    (if-let [{:keys [op]} (when lane (automation/lane-target cue lane nil))]
      (tc/op-effects state show-id (assoc op :edit :clear))
      {:state state})))


(defn handle-edit-envelope
  [{:keys [show-id clip-id effect-instance-id param-key state]}]
  (if (automation/envelope-of (shows/show-at state show-id) clip-id effect-instance-id param-key)
    {:state (-> state
                (tc/set-selection show-id #{clip-id})
                (tc/view-assoc show-id :automation-edit {:clip-id clip-id :effect-id effect-instance-id :key param-key}))}
    {:state state}))

(defn handle-close-envelope
  [{:keys [show-id state]}]
  {:state (-> (update-in state (tc/view-path show-id) dissoc :automation-edit)
              (tc/prune-auto-selection show-id (shows/show-at state show-id)))})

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
              (tc/view-assoc state show-id :auto-selection sel)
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

(defn handle-automate-track-param
  [{:keys [show-id track-id effect-instance-id param-key state]}]
  (let [cue (shows/show-at state show-id)
        found (automation/track-envelope-of cue track-id effect-instance-id param-key)]
    (if-not found
      {:state state}
      (let [lanes (or (tc/view-get state show-id :shown-lanes) {})
            cur (vec (get lanes track-id []))
            entry [effect-instance-id param-key]
            lanes' (if (some #(= entry %) cur) lanes (assoc lanes track-id (conj cur entry)))
            state' (-> state
                       (tc/view-assoc show-id :automation-mode? true)
                       (tc/view-assoc show-id :shown-lanes lanes'))]
        {:state state'}))))


(defn handle-simplify-automation
  [{:keys [show-id lane state]}]
  (let [cue (shows/show-at state show-id)
        {:keys [lanes start end]} (tc/view-get state show-id :auto-selection)
        targets (if lane [lane] lanes)]
    (if-not (seq targets)
      {:state state}
      (let [edits (into []
                        (keep (fn [l]
                                (when-let [{:keys [op points origin]} (automation/lane-target cue l nil)]
                                  (when (> (count points) 2)
                                    (let [[lo hi] (if (and start end (< (double start) (double end)))
                                                    [(- (double start) (double origin)) (- (double end) (double origin))]
                                                    [(double (first (first points))) (double (first (peek points)))])
                                          in-span (filterv (fn [[b]] (<= lo (double b) hi)) points)]
                                      (when (> (count in-span) 2)
                                        (let [thinned (replay/thin in-span 0.02)]
                                          (when (< (count thinned) (count in-span))
                                            (assoc op :edit :replace :span [lo hi] :points thinned)))))))))
                        targets)]
        (if (seq edits)
          (tc/op-effects state show-id {:op :edit-automation :edits edits})
          {:state state})))))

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

