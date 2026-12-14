(ns laser-show.events.handlers.grid
  "Event handlers for grid cell operations: triggering and selection (toggle
   and retrigger modes), by slot from the views and by cue key from a
   binding (:grid/*-key); clear and move (the layout only, state.grid); copy
   and paste; the grid's size (:grid/set-size)."
  (:require [laser-show.events.helpers :as h]
            [laser-show.animation.chains :as chains]
            [laser-show.state.clipboard :as clipboard]
            [laser-show.routing.targets :as targets]
            [laser-show.animation.cue-chains :as cue-chains]
            [laser-show.timeline.playback :as playback]
            [laser-show.animation.cue-timing :as cue-timing]
            [laser-show.state.extractors :as ex]
            [laser-show.state.grid :as grid]
            [laser-show.common.util :as u]
            [clojure.string :as str]
            [clojure.tools.logging :as log]))

(defn- resolve-trigger-mode
  [state k]
  (let [global-mode (get-in state [:config :cue :trigger-mode])
        cue-mode (get (grid/chain state k) :trigger-mode :toggle)
        resolved-mode (if (= global-mode :default) cue-mode global-mode)]
    (log/debug "Trigger mode resolution:"
               {:key k
                :global-mode global-mode
                :cue-mode cue-mode
                :resolved-mode resolved-mode})
    resolved-mode))

(defn- cue-content?
  [state k]
  (:has-content? (cue-chains/grid-content (grid/chain state k))))

(defn- selected
  [state k]
  (if-let [slot (grid/slot-of state k)]
    (assoc-in state [:grid :selected-cell] slot)
    state))

(defn- trigger-key
  [state k]
  (if (and (grid/cue-key? k) (cue-content? state k))
    (let [state (selected state k)
          trigger-mode (resolve-trigger-mode state k)]
      (log/debug "Grid cell pressed:"
                 {:key k
                  :trigger-mode trigger-mode
                  :cue-active? (contains? (get-in state [:playback :active-cues]) k)})
      (case trigger-mode
        :toggle (or (h/toggle-chase state k)
                    (playback/start-cue state k {:dark? (ex/blackout? state)}))
        (playback/start-cue state k {:dark? (ex/blackout? state)})))
    (selected state k)))

(defn- activate-key
  [state k]
  (if (and (grid/cue-key? k) (cue-content? state k))
    (playback/start-cue (selected state k) k {:dark? (ex/blackout? state)})
    state))

(defn- release-key
  [state k]
  (if (contains? (get-in state [:playback :active-cues]) k)
    (update state :playback cue-timing/deactivate-cue k)
    state))

(defn- handle-grid-trigger-cell
  [{:keys [col row state]}]
  (let [state (assoc-in state [:grid :selected-cell] [col row])]
    {:state (if-let [k (grid/key-at state :cues [col row])]
              (trigger-key state k)
              state)}))

(defn- handle-grid-activate-cell
  [{:keys [col row state]}]
  {:state (if-let [k (grid/key-at state :cues [col row])]
            (activate-key state k)
            state)})

(defn- handle-grid-release-cell
  [{:keys [col row state]}]
  {:state (if-let [k (grid/key-at state :cues [col row])]
            (release-key state k)
            state)})

(defn- handle-grid-move-cell
  [{:keys [from-col from-row to-col to-row state]}]
  {:state (grid/move state :cues [from-col from-row] [to-col to-row])})

(defn- handle-grid-copy-cell
  [{:keys [col row state] :as event}]
  (if-let [k (grid/key-at state :cues [col row])]
    (h/handle-copy-to-clipboard state (grid/path k) :cue-chain (h/current-time-ms event))
    {:state state}))

(defn- handle-grid-paste-cell
  [{:keys [col row] :as event}]
  (h/with-clipboard event
    (fn [state clip]
      (cond
        (clipboard/timeline-clip? clip)
        (h/show-notice state "Timeline shows live in the Shows tab. Paste it there with New Show from Cue." :info)

        (clipboard/accepts? clip :cue-chain)
        {:state (first (grid/put state :cues [col row] (chains/fresh-ids (clipboard/payload clip :cue-chain))))}

        :else nil))))

(defn- handle-grid-clear-cell
  [{:keys [col row state]}]
  {:state (grid/delete state :cues [col row])})

(defn- handle-grid-set-column-target
  [{:keys [col state] :as event}]
  (if (integer? col)
    (let [chosen (if (contains? event :target) (:target event) (:id (:fx/event event)))
          t (when-not (= :inherit chosen) (targets/normalize-target chosen))]
      {:state (update-in state [:grid :column-targets] #(if (some? t) (assoc % col t) (dissoc % col)))})
    {:state state}))

(defn- hidden-slots
  [state [cols rows]]
  (->> (mapcat #(keys (grid/layout state %)) [:cues :effects])
       (filter (fn [[col row]] (or (>= (long col) (long cols)) (>= (long row) (long rows)))))
       (distinct)
       (sort-by (fn [[col row]] [row col]))))

(defn- handle-grid-set-size
  [{:keys [state] :as event}]
  (let [[cols rows] (get-in state [:grid :size])
        size [(if (contains? event :cols) (:cols event) cols) (if (contains? event :rows) (:rows event) rows)]]
    (if (or (not (grid/size? size)) (= size [cols rows]))
      {:state state}
      (let [hidden (hidden-slots state size)
            labels (str/join ", " (map (fn [[col row]] (u/cell-label col row)) hidden))]
        (if (seq hidden)
          (h/show-notice state (str "The grid can't shrink to " (first size) "×" (second size) ": " labels
                                    " would be hidden. Move or clear " (if (next hidden) "them" "it") " first.")
                         :warning)
          {:state (assoc-in state [:grid :size] size)})))))

(defn handle
  "Dispatch grid events to their handlers.
   
   Accepts events with :event/type in the :grid/* namespace."
  [{:keys [event/type] :as event}]
  (case type
    :grid/trigger-cell (handle-grid-trigger-cell event)
    :grid/activate-cell (handle-grid-activate-cell event)
    :grid/release-cell (handle-grid-release-cell event)
    :grid/trigger-key {:state (trigger-key (:state event) (:key event))}
    :grid/activate-key {:state (activate-key (:state event) (:key event))}
    :grid/release-key {:state (release-key (:state event) (:key event))}
    :grid/move-cell (handle-grid-move-cell event)
    :grid/copy-cell (handle-grid-copy-cell event)
    :grid/paste-cell (handle-grid-paste-cell event)
    :grid/clear-cell (handle-grid-clear-cell event)
    :grid/set-column-target (handle-grid-set-column-target event)
    :grid/set-size (handle-grid-set-size event)
    
    {}))
