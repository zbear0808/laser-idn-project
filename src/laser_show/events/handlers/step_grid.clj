(ns laser-show.events.handlers.step-grid
  "The step grid's events (zones Z6). The window names its zone pattern by
   target {:domain :entity-key :effect-instance-id}, found where it is now
   (locate); gone, its input does nothing. Each edit is one \"Edit Step Grid\"
   undo step, a paint drag one transaction from press to release; keyframes on,
   no edit. Open starts an :editor-id session; the cursor is UI state."
  (:require [laser-show.animation.chain-paths :as chain-paths]
            [laser-show.animation.chains :as chains]
            [laser-show.events.helpers :as h]
            [laser-show.common.timing :as timing]
            [laser-show.events.show-lock :as show-lock]
            [laser-show.routing.rig :as rig]
            [laser-show.routing.step-grid :as step-grid]
            [laser-show.routing.target-steps :as target-steps]
            [laser-show.routing.zone-patterns :as zone-patterns]
            [laser-show.state.clipboard :as clipboard]
            [laser-show.state.history :as history]
            [laser-show.timeline.shows :as shows]))

(def ^:private dialog-path [:ui :dialogs :step-grid-editor])

(def ^:private label "Edit Step Grid")

(defn- address
  [target]
  (select-keys target [:domain :entity-key :effect-instance-id]))

(defn locate
  "target's zone pattern where it is now: {:effect-path :path :instance},
   or nil when its cell holds no pattern with that id. A path is good for the
   event that found it only."
  [state {:keys [domain entity-key effect-instance-id]}]
  (when-let [items-path (chain-paths/zone-pattern-items-path domain entity-key)]
    (when-let [found (step-grid/locate-pattern (get-in state items-path) effect-instance-id)]
      (assoc found :path (into items-path (:effect-path found))))))

(defn- pattern-at
  [state target]
  (:instance (locate state target)))

(defn- shown?
  [state target]
  (let [{:keys [open?] shown :target} (get-in state dialog-path)]
    (and (true? open?) (map? target) (= shown (address target)))))

(defn- editing?
  [state editor-id target]
  (and (some? editor-id)
       (shown? state target)
       (= editor-id (get-in state (conj dialog-path :editor-id)))))

(defn- paint-source
  [editor-id target]
  [:step-grid editor-id (address target)])

(defn- open-paint
  [state editor-id target id]
  (let [tx (get-in state [:history :transaction])]
    (when (and (some? id)
               (= id (:gesture-id tx))
               (= (paint-source editor-id target) (:source-id tx)))
      tx)))

(defn- seal-paint
  [state owner?]
  (let [source (get-in state [:history :transaction :source-id])]
    (if (and (vector? source) (= :step-grid (first source)) (owner? source))
      (assoc state :history (history/commit-transaction (:history state) state))
      state)))

(defn- keyframes-on?
  [fx]
  (true? (get-in fx [:keyframe-modulator :enabled?])))

(defn- lasers
  [state]
  (rig/e-order (rig/rig-inputs state)))

(defn- grid-params
  [state target]
  (when-let [fx (pattern-at state target)]
    (step-grid/as-grid (:params fx) (lasers state))))

(defn- row-ref
  [params row]
  (if (keyword? row) row (when (integer? row) (get (step-grid/rows params) row))))

(defn- set-cursor [state target cell]
  (if (= (address target) (get-in state (conj dialog-path :target)))
    (assoc-in state (conj dialog-path :cursor) (step-grid/fit-cursor (grid-params state target) cell))
    state))

(defn- cursor [state] (get-in state (conj dialog-path :cursor) [0 0]))

(defn- edit
  [state target f]
  (let [{fx :instance :keys [path]} (locate state target)]
    (if (or (nil? fx) (keyframes-on? fx))
      state
      (let [params (step-grid/as-grid (:params fx) (lasers state))
            edited (step-grid/normalize (f params))]
        (if (= edited (:params fx))
          state
          (-> state
              (assoc-in (conj path :params) edited)
              (set-cursor target (cursor state))))))))

(defn- handle-edit
  [{:keys [target state] :as event} f]
  {:state (if (shown? state target)
            (edit state target #(f % event))
            state)})

(defn- cell
  [state params {:keys [row step]}]
  (if (some? step)
    [(row-ref params row) step]
    (let [[r s] (cursor state)]
      [(row-ref params r) s])))

(defn- with-first-pattern
  [state {:keys [domain entity-key effect-instance-id]}]
  (let [items-path (chain-paths/zone-pattern-items-path domain entity-key)]
    (when (and (= :cue-zone-patterns domain)
               items-path
               (nil? effect-instance-id)
               (not (show-lock/locked? state))
               (some? (get-in state (shows/cue-path entity-key)))
               (nil? (zone-patterns/stage-index (get-in state items-path) :zone-pattern)))
      (let [fx (chains/ensure-item-fields (zone-patterns/preset-instance :steps :cue))]
        {:state (update-in state items-path zone-patterns/with-stage-effect fx)
         :target {:domain domain :entity-key entity-key :effect-instance-id (:id fx)}}))))

(defn- handle-open
  [{:keys [target create-first? editor-id state]}]
  (let [settled (seal-paint state (constantly true))
        created (when create-first? (with-first-pattern settled target))
        target (if created (:target created) (address target))
        state' (if created (:state created) settled)
        found (when (or created (not create-first?)) (locate state' target))
        fx (:instance found)]
    (if (nil? fx)
      {:state state}
      (let [locked? (show-lock/locked? state)
            convert? (and (not locked?) (not (keyframes-on? fx)) (not (step-grid/grid? (:params fx))))
            e (lasers state)
            same? (= target (get-in state (conj dialog-path :target)))
            state' (cond-> state'
                     convert? (assoc-in (conj (:path found) :params) (step-grid/as-grid (:params fx) e)))]
        {:state (assoc-in state' dialog-path
                          (cond-> {:open? true
                                   :target target
                                   :editor-id (or editor-id (random-uuid))
                                   :cursor (if same? (step-grid/fit-cursor (grid-params state' target) (cursor state)) [0 0])}
                            (and convert? (step-grid/became-rows (get-in fx [:params :zones]) e))
                            (assoc :every-laser (step-grid/became-rows (get-in fx [:params :zones]) e))
                            (and same? (not convert?) (get-in state (conj dialog-path :every-laser)))
                            (assoc :every-laser (get-in state (conj dialog-path :every-laser)))))}))))

(defn close-editor
  "state with the step grid window of session editor-id (nil: whichever)
   closed: its press's paint sealed, one undo step, the window hidden. Another
   session's close changes nothing."
  [state editor-id]
  (let [current (get-in state (conj dialog-path :editor-id))]
    (if (and (some? editor-id) (not= editor-id current))
      state
      (-> state
          (seal-paint (fn [[_ session]] (and (some? current) (= current session))))
          (assoc-in (conj dialog-path :open?) false)
          (update-in dialog-path dissoc :editor-id)))))

(defn- handle-cursor
  [{:keys [target row step move to state]}]
  (if-let [params (when (shown? state target) (grid-params state target))]
    (let [[r s] (cursor state)
          len (step-grid/length params)
          to-cell (cond
                    (sequential? move) [(+ r (long (first move))) (+ s (long (second move)))]
                    (= :first to) [r 0]
                    (= :last to) [r (dec len)]
                    (some? step) [(or (when (integer? row) row) r) step]
                    :else [r s])]
      {:state (set-cursor state target to-cell)})
    {:state state}))

(defn- handle-paint-start
  [{:keys [editor-id target row step state time] id :history/gesture-id}]
  (let [fx (when (and (uuid? id)
                      (not= id (history/gesture-id (:history state)))
                      (editing? state editor-id target))
             (pattern-at state target))
        params (when (and fx (not (keyframes-on? fx))) (grid-params state target))
        ref (when params (row-ref params row))]
    (if (and ref (integer? step) (< -1 step (step-grid/length params)))
      (let [target (address target)
            on? (not (step-grid/lit? params ref step))
            begun (history/begin-transaction (get state :history {}) state
                                             {:label label
                                              :gesture-id id
                                              :source-id (paint-source editor-id target)
                                              :ui-context {:active-tab (get-in state [:ui :active-tab])
                                                           :selected-cell (get-in state [:grid :selected-cell])}
                                              :now time})]
        {:state (-> state
                    (assoc :history (assoc-in begun [:transaction :paint] {:on? on? :at [row step]}))
                    (edit target #(step-grid/paint % ref step on?))
                    (set-cursor target [row step]))})
      {})))

(defn- handle-paint
  [{:keys [editor-id target row step state] id :history/gesture-id}]
  (let [{{:keys [on? at]} :paint} (open-paint state editor-id target id)
        params (when (and (some? on?) (editing? state editor-id target))
                 (grid-params state target))]
    (if (and params (integer? row) (integer? step) (not= at [row step])
             (< -1 row (count (step-grid/rows params))) (< -1 step (step-grid/length params)))
      (let [rs (step-grid/rows params)
            cells (step-grid/line-cells at [row step])]
        {:state (-> state
                    (edit target (fn [p] (reduce (fn [p [r s]] (if-let [ref (get rs r)] (step-grid/paint p ref s on?) p)) p cells)))
                    (assoc-in [:history :transaction :paint :at] [row step])
                    (set-cursor target [row step]))})
      {})))

(defn- handle-paint-end
  [{:keys [editor-id target state] id :history/gesture-id}]
  (if (open-paint state editor-id target id)
    {:state (assoc state :history (history/finish-transaction (:history state) state id))}
    {}))

(defn- handle-copy
  [{:keys [target state] :as event}]
  (if-let [params (when (shown? state target) (grid-params state target))]
    (let [clip (clipboard/grid-clip (step-grid/copy params) (timing/current-time-ms event))]
      {:state (assoc-in state [:ui :clipboard] clip)
       :clipboard/write clip})
    {:state state}))

(defn- handle-paste
  [{:keys [target state] :as event}]
  (if (and (shown? state target) (pattern-at state target))
    (h/with-clipboard event
      (fn [state clip]
        (when-let [grid (clipboard/payload clip :step-grid)]
          {:state (edit state target #(step-grid/paste % grid))})))
    {:state state}))

(def ^:private control-namespaces
  #{"chain" "modulator"})

(defn- control-event?
  [{:keys [event/type dialog-id]}]
  (and (= :step-grid-editor dialog-id)
       (keyword? type)
       (contains? control-namespaces (namespace type))))

(defn wrap-step-grid-control-target
  "Pipeline step just outside the show lock: a window parameter control's
   event (it sends the target) goes on with :effect-path where the pattern is
   now, while the window shows it with keyframes off; else {}."
  [handler]
  (fn [{:keys [state] :as event}]
    (if-not (control-event? event)
      (handler event)
      (let [target (address event)
            {fx :instance :keys [effect-path]} (when (shown? state target) (locate state target))]
        (if (and fx (not (keyframes-on? fx)))
          (handler (assoc event :effect-path effect-path))
          {})))))

(defn handle
  "Dispatch :step-grid/* events."
  [{:keys [event/type state] :as event}]
  (case type
    :step-grid/open (handle-open event)
    :step-grid/cursor (handle-cursor event)
    :step-grid/paint-start (handle-paint-start event)
    :step-grid/paint (handle-paint event)
    :step-grid/paint-end (handle-paint-end event)
    :step-grid/toggle (handle-edit event (fn [p e] (let [[ref step] (cell state p e)] (step-grid/toggle p ref step))))
    :step-grid/set-length (handle-edit event (fn [p {:keys [n]}] (step-grid/set-length p n)))
    :step-grid/add-row (handle-edit event (fn [p {:keys [ref]}] (step-grid/add-row p (or ref (step-grid/next-row p (lasers state))))))
    :step-grid/remove-row (handle-edit event (fn [p {:keys [row]}] (step-grid/remove-row p (row-ref p row))))
    :step-grid/set-row (handle-edit event (fn [p {:keys [row ref]}] (step-grid/replace-row p (row-ref p row) ref)))
    :step-grid/move-row (handle-edit event (fn [p {:keys [row delta]}] (step-grid/move-row p (row-ref p row) delta)))
    :step-grid/fill-row (handle-edit event (fn [p {:keys [row every]}] (step-grid/fill-row p (row-ref p row) every)))
    :step-grid/clear-row (handle-edit event (fn [p {:keys [row]}] (step-grid/clear-row p (row-ref p row))))
    :step-grid/clear (handle-edit event (fn [p _] (step-grid/clear p)))
    :step-grid/clear-step (handle-edit event (fn [p e] (step-grid/clear-step p (second (cell state p e)))))
    :step-grid/fill-step (handle-edit event (fn [p e] (step-grid/fill-step p (second (cell state p e)))))
    :step-grid/rotate (handle-edit event (fn [p {:keys [by]}] (step-grid/rotate p by)))
    :step-grid/start-from (handle-edit event (fn [p {:keys [style]}]
                                               (if (some #{style} target-steps/fill-styles)
                                                 (step-grid/from-style p style (step-grid/length p))
                                                 p)))
    :step-grid/copy (handle-copy event)
    :step-grid/paste (handle-paste event)
    {}))
