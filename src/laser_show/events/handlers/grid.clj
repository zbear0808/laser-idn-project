(ns laser-show.events.handlers.grid
  "Event handlers for grid cell operations: triggering and selection (toggle or
   retrigger), content (clear, move), the clipboard (copy, paste), and cue files
   (state.cue-file): a cell saved to one, one loaded into a cell."
  (:require [laser-show.events.helpers :as h]
            [laser-show.common.notice :as notice]
            [laser-show.common.timing :as timing]
            [laser-show.animation.chains :as chains]
            [laser-show.state.clipboard :as clipboard]
            [laser-show.state.extractors :as ex]
            [laser-show.routing.targets :as targets]
            [laser-show.animation.cue-chains :as cue-chains]
            [laser-show.timeline.playback :as playback]
            [laser-show.animation.cue-timing :as cue-timing]
            [laser-show.vibes.refs :as refs]
            [clojure.tools.logging :as log]))

(defn- resolve-trigger-mode
  [state col row]
  (let [global-mode (get-in state [:config :cue :trigger-mode])
        cue-mode (get-in state [:chains :cue-chains [col row] :trigger-mode] :toggle)
        resolved-mode (if (= global-mode :default) cue-mode global-mode)]
    (log/debug "Trigger mode resolution:"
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

(defn- handle-grid-trigger-cell
  [{:keys [col row state]}]
  (let [state-with-selected (assoc-in state [:grid :selected-cell] [col row])]
    (if (cue-content? state col row)
      (let [trigger-mode (resolve-trigger-mode state-with-selected col row)
            cue-active? (contains? (get-in state-with-selected [:playback :active-cues]) [col row])]
        (log/debug "Grid cell pressed:"
                   {:col col :row row
                    :trigger-mode trigger-mode
                    :cue-active? cue-active?})
        (case trigger-mode
          :toggle {:state (or (h/toggle-chase state-with-selected [col row])
                              (playback/start-cue state-with-selected col row {:dark? (ex/blackout? state)}))}
          {:state (playback/start-cue state-with-selected col row {:dark? (ex/blackout? state)})}))
      {:state state-with-selected})))

(defn- handle-grid-activate-cell
  [{:keys [col row state]}]
  (if (cue-content? state col row)
    {:state (playback/start-cue (assoc-in state [:grid :selected-cell] [col row]) col row {:dark? (ex/blackout? state)})}
    {:state state}))

(defn- handle-grid-release-cell
  [{:keys [col row state]}]
  (if (contains? (get-in state [:playback :active-cues]) [col row])
    {:state (untrigger-cue state col row)}
    {:state state}))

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
                              (timing/current-time-ms event)))

(defn- handle-grid-paste-cell
  [{:keys [col row] :as event}]
  (h/with-clipboard event
    (fn [state clip]
      (cond
        (clipboard/timeline-clip? clip)
        (notice/show-notice state "Timeline shows live in the Shows tab. Paste it there with New Show from Cue." :info)

        (clipboard/accepts? clip :cue-chain)
        {:state (assoc-in state [:chains :cue-chains [col row]]
                          (chains/fresh-ids (clipboard/payload clip :cue-chain)))}

        :else nil))))

(defn- handle-grid-clear-cell
  [{:keys [col row state]}]
  {:state (-> state
              (update-in [:chains :cue-chains] dissoc [col row])
              (update-in [:config :input :trigger-map] refs/remove-trigger-targets [col row] :trigger-cue)
              (refs/remove-cue [col row])
              (cond-> (contains? (get-in state [:playback :active-cues]) [col row])
                (update :playback cue-timing/deactivate-cue [col row])))})

(defn- save-cue
  [state col row folder]
  (cond
    (cue-chains/timeline-cue? (get-in state [:chains :cue-chains [col row]]))
    (notice/show-notice state "Timeline shows live in the Shows tab: save the show to keep this one." :info)

    (cue-content? state col row)
    {:state state
     :cue-file/write {:folder folder
                      :cell (get-in state [:chains :cue-chains [col row]])
                      :on-result {:event/type :grid/cue-file-saved}}}

    :else {:state state}))

(defn- handle-grid-save-cue-to-project
  [{:keys [col row state]}]
  (if-let [folder (ex/project-folder state)]
    (save-cue state col row folder)
    (notice/show-notice state "Save the show first: a cue is saved in the show's folder." :info)))

(defn- handle-grid-save-cue-file
  [{:keys [col row folder state]}]
  (if (string? folder)
    (save-cue state col row folder)
    {:state state}))

(defn- handle-grid-cue-file-saved
  [{:keys [state path name error]}]
  (if (string? error)
    (notice/show-notice state error :error)
    (let [file (.getAbsoluteFile (java.io.File. ^String path))
          folder (.getParentFile file)]
      (assoc (notice/show-notice state (str "Saved " name " as " (.getName file) " in " (.getName folder) ".") :info)
             :dispatch {:event/type :browser/refresh :path (str folder)}))))

(defn- handle-grid-load-cue-file
  [{:keys [col row path state]}]
  (if (and (string? path) (nat-int? col) (nat-int? row))
    {:state state
     :cue-file/read {:path path
                     :on-result (h/for-document {:event/type :grid/cue-file-read :col col :row row} state)}}
    {:state state}))

(defn- handle-grid-cue-file-read
  [{:keys [col row cell error state] :as event}]
  (cond
    (not (h/same-document? state event)) {:state state}
    (string? error) (notice/show-notice state error :error)
    (map? cell) {:state (assoc-in state [:chains :cue-chains [col row]] (chains/fresh-ids cell))}
    :else {:state state}))

(defn- example-cue
  [state path example-cell]
  (some #(when (and (= :example-cue (:kind %)) (= example-cell (:cell %))) (:cue %))
        (get-in state [:ui :browser :listings path :entries])))

(defn- handle-grid-drop-file
  [{:keys [col row path kind example-cell state] :as event}]
  (case kind
    :cue (handle-grid-load-cue-file event)
    :example-cue (if-let [cue (when (and (nat-int? col) (nat-int? row)) (example-cue state path example-cell))]
                   {:state (assoc-in state [:chains :cue-chains [col row]] (chains/fresh-ids cue))}
                   {:state state})
    :ilda {:state state
           :dispatch {:event/type :ilda/chosen :file-path path
                      :then (h/for-document {:event/type :grid/ilda-dropped :col col :row row} state)}}
    {:state state}))

(defn- handle-grid-ilda-dropped
  [{:keys [col row item-id params state] :as event}]
  (if (and (h/same-document? state event) (= :ilda item-id))
    {:state (assoc-in state [:chains :cue-chains [col row]]
                      {:items [(cue-chains/create-preset-instance :ilda {:params params})]})}
    {:state state}))

(defn- handle-grid-set-column-target
  [{:keys [col state] :as event}]
  (if (integer? col)
    (let [chosen (if (contains? event :target) (:target event) (:id (:fx/event event)))
          t (when-not (= :inherit chosen) (targets/normalize-target chosen))]
      {:state (update-in state [:grid :column-targets] #(if (some? t) (assoc % col t) (dissoc % col)))})
    {:state state}))

(defn handle
  "Dispatch grid events to their handlers.
   
   Accepts events with :event/type in the :grid/* namespace."
  [{:keys [event/type] :as event}]
  (case type
    :grid/trigger-cell (handle-grid-trigger-cell event)
    :grid/activate-cell (handle-grid-activate-cell event)
    :grid/release-cell (handle-grid-release-cell event)
    :grid/move-cell (handle-grid-move-cell event)
    :grid/copy-cell (handle-grid-copy-cell event)
    :grid/paste-cell (handle-grid-paste-cell event)
    :grid/clear-cell (handle-grid-clear-cell event)
    :grid/set-column-target (handle-grid-set-column-target event)
    :grid/save-cue-to-project (handle-grid-save-cue-to-project event)
    :grid/save-cue-file (handle-grid-save-cue-file event)
    :grid/cue-file-saved (handle-grid-cue-file-saved event)
    :grid/cue-file-read (handle-grid-cue-file-read event)
    :grid/drop-file (handle-grid-drop-file event)
    :grid/ilda-dropped (handle-grid-ilda-dropped event)
    
    {}))
