(ns laser-show.events.handlers.grid
  "Event handlers for grid cell operations.
   
   Handles:
   - Cell triggering and selection (with toggle/retrigger modes)
   - Cell content management (clear, move)
   - Clipboard operations (copy, paste)"
  (:require [laser-show.events.helpers :as h]
            [laser-show.animation.chains :as chains]
            [laser-show.state.migration :as migration]
            [laser-show.state.clipboard :as clipboard]
            [laser-show.routing.targets :as targets]
            [laser-show.animation.cue-chains :as cue-chains]
            [laser-show.timeline.playback :as playback]
            [laser-show.animation.cue-timing :as cue-timing]
            [laser-show.vibes.refs :as refs]
            [clojure.tools.logging :as log]))

(defn- resolve-trigger-mode
  [state col row]
  (let [global-mode (get-in state [:config :cue :trigger-mode] :default)
        cue-mode (get-in state [:chains :cue-chains [col row] :trigger-mode] :toggle)
        resolved-mode (if (= global-mode :default) cue-mode global-mode)]
    (log/info "Trigger mode resolution:"
              {:col col :row row
               :global-mode global-mode
               :cue-mode cue-mode
               :resolved-mode resolved-mode})
    resolved-mode))

(defn- untrigger-cue
  [state col row]
  (update state :playback cue-timing/deactivate-cue [col row]))

(defn- cue-content?
  [state col row]
  (:has-content? (cue-chains/grid-content (get-in state [:chains :cue-chains [col row]]))))

(defn- stop-chase
  [state [col row :as cell] k]
  (cond-> (untrigger-cue state col row)
    (some? k) (assoc-in [:playback :chase-stopped cell] k)))

(defn- chase-stopped?
  [state cell]
  (and (contains? (get-in state [:playback :chase-stopped]) cell)
       (playback/chases? (get-in state [:chains :cue-chains cell]))))

(defn- follow-again
  [state cell]
  (update-in state [:playback :chase-stopped] dissoc cell))

(defn- handle-grid-trigger-cell
  [{:keys [col row state]}]
  (let [state-with-selected (assoc-in state [:grid :selected-cell] [col row])]
    (if (cue-content? state col row)
      (let [trigger-mode (resolve-trigger-mode state-with-selected col row)
            intent (get-in state-with-selected [:playback :active-cues [col row]])
            cue-active? (contains? (get-in state-with-selected [:playback :active-cues]) [col row])]
        (log/info "Grid cell pressed:"
                  {:col col :row row
                   :trigger-mode trigger-mode
                   :cue-active? cue-active?})
        (case trigger-mode
          :toggle (cond
                    (:chasing? intent) {:state (stop-chase state-with-selected [col row] (:chase-id intent))}
                    cue-active? {:state (untrigger-cue state-with-selected col row)}
                    (chase-stopped? state [col row]) {:state (follow-again state-with-selected [col row])}
                    :else {:state (playback/start-cue state-with-selected col row)})
          {:state (playback/start-cue state-with-selected col row)}))
      {:state state-with-selected})))

(defn- handle-grid-activate-cell
  [{:keys [col row state]}]
  (if (cue-content? state col row)
    {:state (playback/start-cue (assoc-in state [:grid :selected-cell] [col row]) col row)}
    {:state state}))

(defn- handle-grid-release-cell
  [{:keys [col row state]}]
  (if (contains? (get-in state [:playback :active-cues]) [col row])
    {:state (untrigger-cue state col row)}
    {:state state}))

(defn- handle-grid-select-cell
  [{:keys [col row state]}]
  {:state (assoc-in state [:grid :selected-cell] [col row])})

(defn- handle-grid-move-cell
  [{:keys [from-col from-row to-col to-row state]}]
  (let [cue-chain-data (get-in state [:chains :cue-chains [from-col from-row]])]
    (if cue-chain-data
      (let [active? (contains? (get-in state [:playback :active-cues]) [from-col from-row])
            state* (-> state
                       (update-in [:chains :cue-chains] dissoc [from-col from-row])
                       (assoc-in [:chains :cue-chains [to-col to-row]] cue-chain-data)
                       (update-in [:config :input :trigger-map]
                                  refs/move-trigger-targets [from-col from-row] [to-col to-row] :trigger-cue)
                       (refs/move-cue [from-col from-row] [to-col to-row])
                       (cond-> (= (get-in state [:playback :active-cell]) [from-col from-row])
                         (assoc-in [:playback :active-cell] [to-col to-row]))
                       (cond-> active?
                         (-> (update-in [:playback :active-cues] dissoc [from-col from-row])
                             (assoc-in [:playback :active-cues [to-col to-row]]
                               (get-in state [:playback :active-cues [from-col from-row]])))))]
        {:state state*})
      {:state state})))

(defn- handle-grid-copy-cell
  [{:keys [col row state] :as event}]
  (h/handle-copy-to-clipboard state
                              [:chains :cue-chains [col row]]
                              :cue-chain
                              (h/current-time-ms event)))

(defn- handle-grid-paste-cell
  [{:keys [col row] :as event}]
  (h/with-clipboard event
    (fn [state clip]
      (cond
        (clipboard/timeline-clip? clip)
        (h/show-notice state "Timeline shows live in the Shows tab. Paste it there with New Show from Cue." :info)

        (clipboard/accepts? clip :cue-chain)
        {:state (assoc-in state [:chains :cue-chains [col row]]
                          ((comp chains/fresh-ids migration/cue-z4) (clipboard/payload clip :cue-chain)))}

        :else nil))))

(defn- handle-grid-clear-cell
  [{:keys [col row state]}]
  {:state (-> state
              (update-in [:chains :cue-chains] dissoc [col row])
              (update-in [:config :input :trigger-map] refs/remove-trigger-targets [col row] :trigger-cue)
              (refs/remove-cue [col row])
              (cond-> (contains? (get-in state [:playback :active-cues]) [col row])
                (update :playback cue-timing/deactivate-cue [col row])))})

(defn- handle-grid-set-column-target
  [{:keys [col state] :as event}]
  (if (integer? col)
    (let [chosen (if (contains? event :target) (:target event) (:id (:fx/event event)))
          t (when-not (= :inherit chosen) (targets/normalize-target chosen))]
      {:state (update-in state [:grid :column-targets] #(if (some? t) (assoc (or % {}) col t) (dissoc (or % {}) col)))})
    {:state state}))

(defn- handle-grid-open-cell-editor
  [{:keys [col row]}]
  {:dispatch {:event/type :cue-chain/open-editor :col col :row row}})

(defn handle
  "Dispatch grid events to their handlers.
   
   Accepts events with :event/type in the :grid/* namespace."
  [{:keys [event/type] :as event}]
  (case type
    :grid/trigger-cell (handle-grid-trigger-cell event)
    :grid/activate-cell (handle-grid-activate-cell event)
    :grid/release-cell (handle-grid-release-cell event)
    :grid/cell-clicked (handle-grid-trigger-cell event)
    :grid/select-cell (handle-grid-select-cell event)
    :grid/open-cell-editor (handle-grid-open-cell-editor event)
    :grid/move-cell (handle-grid-move-cell event)
    :grid/copy-cell (handle-grid-copy-cell event)
    :grid/paste-cell (handle-grid-paste-cell event)
    :grid/clear-cell (handle-grid-clear-cell event)
    :grid/set-column-target (handle-grid-set-column-target event)
    
    {}))
