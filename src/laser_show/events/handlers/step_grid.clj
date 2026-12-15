(ns laser-show.events.handlers.step-grid
  "A cue's steps (routing.target-steps) and the steps window's events, which
   name the cue by :cue-key (a playback key); a cue without steps takes no edit.
   :target-steps/add gives a cue steps and opens the window, /remove takes them
   away. Each edit is one undo step, a paint drag one from press to release.
   Open starts an :editor-id session; the cursor is UI state."
  (:require [clojure.string :as str]
            [laser-show.events.helpers :as h]
            [laser-show.common.timing :as timing]
            [laser-show.routing.rig :as rig]
            [laser-show.routing.step-grid :as step-grid]
            [laser-show.routing.target-steps :as target-steps]
            [laser-show.state.clipboard :as clipboard]
            [laser-show.state.history :as history]
            [laser-show.timeline.shows :as shows]))

(def ^:private dialog-path [:ui :dialogs :step-grid-editor])

(def ^:private label "Edit Step Grid")

(defn steps-path
  "Where the steps of the cue under playback key k live."
  [k]
  (conj (shows/cue-path k) :target-steps))

(defn steps-at
  "The steps of the cue under playback key k, or nil when it has none (or
   there is no such cue)."
  [state k]
  (when (some? k)
    (let [ts (get-in state (steps-path k))]
      (when (map? ts) ts))))

(defn- shown?
  [state k]
  (let [{:keys [open? cue-key]} (get-in state dialog-path)]
    (and (true? open?) (some? k) (= k cue-key))))

(defn- editing?
  [state editor-id k]
  (and (some? editor-id)
       (shown? state k)
       (= editor-id (get-in state (conj dialog-path :editor-id)))))

(defn- paint-source
  [editor-id k]
  [:step-grid editor-id k])

(defn- open-paint
  [state editor-id k id]
  (let [tx (get-in state [:history :transaction])]
    (when (and (some? id)
               (= id (:gesture-id tx))
               (= (paint-source editor-id k) (:source-id tx)))
      tx)))

(defn- seal-paint
  [state owner?]
  (let [source (get-in state [:history :transaction :source-id])]
    (if (and (vector? source) (= :step-grid (first source)) (owner? source))
      (assoc state :history (history/commit-transaction (:history state) state))
      state)))

(defn- lasers
  [state]
  (rig/e-order (rig/rig-inputs state)))

(defn- grid-params
  [state k]
  (some-> (steps-at state k) step-grid/normalize))

(defn- row-ref
  [params row]
  (if (keyword? row) row (when (integer? row) (get (step-grid/rows params) row))))

(defn- set-cursor [state k cell]
  (if (= k (get-in state (conj dialog-path :cue-key)))
    (assoc-in state (conj dialog-path :cursor) (step-grid/fit-cursor (grid-params state k) cell))
    state))

(defn- cursor [state] (get-in state (conj dialog-path :cursor) [0 0]))

(defn- edit
  [state k f]
  (if-let [ts (steps-at state k)]
    (let [edited (step-grid/normalize (f (step-grid/normalize ts)))]
      (if (= edited ts)
        state
        (-> state
            (assoc-in (steps-path k) edited)
            (set-cursor k (cursor state)))))
    state))

(defn- handle-edit
  [{:keys [cue-key state] :as event} f]
  {:state (if (shown? state cue-key)
            (edit state cue-key #(f % event))
            state)})

(defn- cell
  [state params {:keys [row step]}]
  (if (some? step)
    [(row-ref params row) step]
    (let [[r s] (cursor state)]
      [(row-ref params r) s])))

(defn- open-window
  [state k editor-id]
  (let [same? (= k (get-in state (conj dialog-path :cue-key)))]
    (assoc-in (seal-paint state (constantly true)) dialog-path
              {:open? true
               :cue-key k
               :editor-id (or editor-id (random-uuid))
               :cursor (if same? (step-grid/fit-cursor (grid-params state k) (cursor state)) [0 0])})))

(defn- handle-open
  [{:keys [cue-key editor-id state]}]
  {:state (if (steps-at state cue-key)
            (open-window state cue-key editor-id)
            state)})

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

(defn- handle-add
  [{:keys [cue-key editor-id state]}]
  (let [path (shows/cue-path cue-key)
        cue (when (some? cue-key) (get-in state path))]
    (cond
      (not (map? cue)) {:state state}
      (steps-at state cue-key) {:state (open-window state cue-key editor-id)}
      :else {:state (-> state
                        (assoc-in path (-> cue
                                           (dissoc :target)
                                           (assoc :target-steps (step-grid/from-target (:target cue)))))
                        (open-window cue-key editor-id))})))

(defn- handle-remove
  [{:keys [cue-key state]}]
  {:state (if (steps-at state cue-key)
            (cond-> (update-in state (shows/cue-path cue-key) dissoc :target-steps)
              (shown? state cue-key) (close-editor nil))
            state)})

(defn- typed-number
  [text]
  (when (string? text) (parse-double (str/trim text))))

(defn- handle-set-setting
  [{:keys [cue-key param-key state] :as event}]
  (let [v (target-steps/read-setting param-key (h/first-some (:fx/event event) (:value event) (typed-number (:text event))))]
    {:state (if (and (some? v) (shown? state cue-key))
              (edit state cue-key #(assoc % param-key v))
              state)}))

(defn- handle-cursor
  [{:keys [cue-key row step move to state]}]
  (if-let [params (when (shown? state cue-key) (grid-params state cue-key))]
    (let [[r s] (cursor state)
          len (step-grid/length params)
          to-cell (cond
                    (sequential? move) [(+ r (long (first move))) (+ s (long (second move)))]
                    (= :first to) [r 0]
                    (= :last to) [r (dec len)]
                    (some? step) [(or (when (integer? row) row) r) step]
                    :else [r s])]
      {:state (set-cursor state cue-key to-cell)})
    {:state state}))

(defn- handle-paint-start
  [{:keys [editor-id cue-key row step state time] id :history/gesture-id}]
  (let [params (when (and (uuid? id)
                          (not= id (history/gesture-id (:history state)))
                          (editing? state editor-id cue-key))
                 (grid-params state cue-key))
        ref (when params (row-ref params row))]
    (if (and ref (integer? step) (< -1 step (step-grid/length params)))
      (let [on? (not (step-grid/lit? params ref step))
            begun (history/begin-transaction (get state :history {}) state
                                             {:label label
                                              :gesture-id id
                                              :source-id (paint-source editor-id cue-key)
                                              :ui-context {:active-tab (get-in state [:ui :active-tab])
                                                           :selected-cell (get-in state [:grid :selected-cell])}
                                              :now time})]
        {:state (-> state
                    (assoc :history (assoc-in begun [:transaction :paint] {:on? on? :at [row step]}))
                    (edit cue-key #(step-grid/paint % ref step on?))
                    (set-cursor cue-key [row step]))})
      {})))

(defn- handle-paint
  [{:keys [editor-id cue-key row step state] id :history/gesture-id}]
  (let [{{:keys [on? at]} :paint} (open-paint state editor-id cue-key id)
        params (when (and (some? on?) (editing? state editor-id cue-key))
                 (grid-params state cue-key))]
    (if (and params (integer? row) (integer? step) (not= at [row step])
             (< -1 row (count (step-grid/rows params))) (< -1 step (step-grid/length params)))
      (let [rs (step-grid/rows params)
            cells (step-grid/line-cells at [row step])]
        {:state (-> state
                    (edit cue-key (fn [p] (reduce (fn [p [r s]] (if-let [ref (get rs r)] (step-grid/paint p ref s on?) p)) p cells)))
                    (assoc-in [:history :transaction :paint :at] [row step])
                    (set-cursor cue-key [row step]))})
      {})))

(defn- handle-paint-end
  [{:keys [editor-id cue-key state] id :history/gesture-id}]
  (if (open-paint state editor-id cue-key id)
    {:state (assoc state :history (history/finish-transaction (:history state) state id))}
    {}))

(defn- handle-copy
  [{:keys [cue-key state] :as event}]
  (if-let [params (when (shown? state cue-key) (grid-params state cue-key))]
    (let [clip (clipboard/grid-clip (step-grid/copy params) (timing/current-time-ms event))]
      {:state (assoc-in state [:ui :clipboard] clip)
       :clipboard/write clip})
    {:state state}))

(defn- handle-paste
  [{:keys [cue-key state] :as event}]
  (if (and (shown? state cue-key) (steps-at state cue-key))
    (h/with-clipboard event
      (fn [state clip]
        (when-let [grid (clipboard/payload clip :step-grid)]
          {:state (edit state cue-key #(step-grid/paste % grid))})))
    {:state state}))

(defn handle
  "Dispatch :step-grid/* and :target-steps/* events."
  [{:keys [event/type state] :as event}]
  (case type
    :target-steps/add (handle-add event)
    :target-steps/remove (handle-remove event)
    :step-grid/open (handle-open event)
    :step-grid/set-setting (handle-set-setting event)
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
