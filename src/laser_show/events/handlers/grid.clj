(ns laser-show.events.handlers.grid
  "Grid cell events: triggering and selection (toggle, retrigger, or held; a
   press goes through playback/press-cue), by slot from the views and by cue
   key from a binding (:grid/*-key); a cue's group; a column's target and
   one-at-a-time switch; clear and move (the layout only, state.grid); the
   clipboard; and cue files (state.cell-file), saved from or loaded into a cell."
  (:require [laser-show.events.helpers :as h]
            [laser-show.common.notice :as notice]
            [laser-show.common.timing :as timing]
            [laser-show.animation.chains :as chains]
            [laser-show.state.clipboard :as clipboard]
            [laser-show.state.extractors :as ex]
            [laser-show.state.grid :as grid]
            [laser-show.animation.cue-chains :as cue-chains]
            [laser-show.timeline.playback :as playback]
            [laser-show.triggers.bindings :as bindings]
            [laser-show.triggers.holds :as holds]
            [laser-show.animation.cue-timing :as cue-timing]
            [laser-show.input.pointer :as pointer]
            [laser-show.vibes.groups :as groups]
            [clojure.tools.logging :as log])
  (:import [javafx.scene.input MouseEvent]))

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
          mode (ex/trigger-mode state (grid/chain state k))]
      (log/debug "Grid cell pressed:" {:key k :trigger-mode mode})
      (case mode
        :toggle (or (h/toggle-chase state k)
                    (playback/press-cue state k (ex/start-opts state)))
        :held state
        (playback/press-cue state k (ex/start-opts state))))
    (selected state k)))

(defn- activate-key
  [state k run]
  (if (and (grid/cue-key? k) (cue-content? state k))
    (cond-> (playback/press-cue (selected state k) k (assoc (ex/start-opts state) :run run))
      run (holds/pass-on k (holds/run-of state k)))
    state))

(defn- release-key
  [state k]
  (if (holds/held? state k)
    (holds/hand-over state k)
    (update state :playback cue-timing/deactivate-cue k)))

(defn- handle-grid-trigger-cell
  [{:keys [col row state]}]
  (let [state (assoc-in state [:grid :selected-cell] [col row])]
    {:state (if-let [k (grid/key-at state :cues [col row])]
              (trigger-key state k)
              state)}))

(defn- pad-key [col row] {:source :pad :id [col row]})

(defn- pad-press
  [state col row t]
  (let [k (grid/key-at state :cues [col row])]
    (if (and k (= :held (ex/trigger-mode state (grid/chain state k))) (cue-content? state k))
      (let [held (bindings/hold {:type :trigger-cue :target k :behavior :momentary} t)]
        {:state (-> state
                    (assoc-in [:trigger-runtime :activations (pad-key col row)] held)
                    (activate-key k (:run held)))})
      {})))

(defn- handle-grid-pad-release
  [{:keys [col row state]}]
  (if-let [{k :target} (get-in state [:trigger-runtime :activations (pad-key col row)])]
    {:state (release-key (update-in state [:trigger-runtime :activations] dissoc (pad-key col row)) k)}
    {}))

(defn- edits?
  [e]
  (and (instance? MouseEvent e) (.isAltDown ^MouseEvent e)))

(defn- handle-grid-pointer
  [{:keys [col row state] e :fx/event :as event}]
  (case (pointer/action e)
    :press (if (edits? e) {} (pad-press state col row (timing/event-time event)))
    :release (handle-grid-pad-release event)
    {}))

(defn- handle-grid-move-cell
  [{:keys [from-col from-row to-col to-row state]}]
  {:state (grid/move state :cues [from-col from-row] [to-col to-row])})

(defn- handle-grid-copy-cell
  [{:keys [col row state] :as event}]
  (if-let [k (grid/key-at state :cues [col row])]
    (h/handle-copy-to-clipboard state (grid/path k) :cue-chain (timing/current-time-ms event))
    {:state state}))

(defn- put-cue
  [state col row cue]
  (first (grid/put state :cues [col row] (chains/fresh-ids cue))))

(defn- handle-grid-paste-cell
  [{:keys [col row] :as event}]
  (h/with-clipboard event
    (fn [state clip]
      (cond
        (clipboard/timeline-clip? clip)
        (notice/show-notice state "Timeline shows live in the Shows tab. Paste it there with New Show from Cue." :info)

        (clipboard/accepts? clip :cue-chain)
        {:state (put-cue state col row (clipboard/payload clip :cue-chain))}

        :else nil))))

(defn- handle-grid-clear-cell
  [{:keys [col row state]}]
  {:state (grid/delete state :cues [col row])})

(defn- save-cue
  [state col row folder]
  (let [k (grid/key-at state :cues [col row])]
    (if (and k (cue-content? state k))
      {:state state
       :cell-file/write {:kind :cue
                         :folder folder
                         :cell (grid/chain state k)
                         :on-result {:event/type :browser/file-saved}}}
      {:state state})))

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

(defn- handle-grid-load-cue-file
  [{:keys [col row path state]}]
  (if (and (string? path) (grid/slot? [col row]))
    {:state state
     :cell-file/read {:kind :cue
                      :path path
                      :on-result (h/for-document {:event/type :grid/cue-file-read :col col :row row} state)}}
    {:state state}))

(defn- handle-grid-cue-file-read
  [{:keys [col row cell error state] :as event}]
  (cond
    (not (h/same-document? state event)) {:state state}
    (string? error) (notice/show-notice state error :error)
    (and (map? cell) (grid/slot? [col row])) {:state (put-cue state col row cell)}
    :else {:state state}))

(defn- handle-grid-drop-file
  [{:keys [col row path kind example-cell state] :as event}]
  (case kind
    :cue (handle-grid-load-cue-file event)
    :example-cue (if-let [{:keys [cue zone-groups]} (when (grid/slot? [col row])
                                                      (ex/browser-example state path :example-cue example-cell))]
                   {:state (update (put-cue state col row cue) :zone-groups #(merge zone-groups %))}
                   {:state state})
    (:ilda :svg) {:state state
                  :dispatch (h/for-document {:event/type :ilda/chosen :file-path path
                                             :then (h/for-document {:event/type :grid/ilda-dropped :col col :row row} state)}
                                            state)}
    {:state state}))

(defn- handle-grid-ilda-dropped
  [{:keys [col row item-id params state] :as event}]
  (if (and (h/same-document? state event) (= :ilda item-id) (grid/slot? [col row]))
    {:state (first (grid/put state :cues [col row]
                             {:items [(cue-chains/create-preset-instance :ilda {:params params})]}))}
    {:state state}))

(defn- handle-grid-set-cue-group
  [{:keys [col row group state]}]
  (let [k (grid/key-at state :cues [col row])]
    {:state (cond
              (nil? k) state
              (nil? group) (update-in state (grid/path k) dissoc :group)
              (some #{group} groups/groups) (assoc-in state (grid/path k :group) group)
              :else state)}))

(defn- handle-grid-set-column-target
  [{:keys [col state] :as event}]
  (if (integer? col)
    (let [t (h/chosen-target event)]
      {:state (update-in state [:grid :column-targets] #(if (some? t) (assoc % col t) (dissoc % col)))})
    {:state state}))

(defn- handle-grid-set-one-at-a-time
  [{:keys [col on? state]}]
  (if (nat-int? col)
    {:state (update-in state [:grid :one-at-a-time] (if on? conj disj) col)}
    {:state state}))

(defn handle
  "Dispatch grid events to their handlers.
   
   Accepts events with :event/type in the :grid/* namespace."
  [{:keys [event/type] :as event}]
  (case type
    :grid/trigger-cell (handle-grid-trigger-cell event)
    :grid/trigger-key {:state (trigger-key (:state event) (:key event))}
    :grid/activate-key {:state (activate-key (:state event) (:key event) (:run event))}
    :grid/release-key {:state (release-key (:state event) (:key event))}
    :grid/pointer (handle-grid-pointer event)
    :grid/pad-release (handle-grid-pad-release event)
    :grid/move-cell (handle-grid-move-cell event)
    :grid/copy-cell (handle-grid-copy-cell event)
    :grid/paste-cell (handle-grid-paste-cell event)
    :grid/clear-cell (handle-grid-clear-cell event)
    :grid/set-cue-group (handle-grid-set-cue-group event)
    :grid/set-column-target (handle-grid-set-column-target event)
    :grid/set-one-at-a-time (handle-grid-set-one-at-a-time event)
    :grid/save-cue-to-project (handle-grid-save-cue-to-project event)
    :grid/save-cue-file (handle-grid-save-cue-file event)
    :grid/cue-file-read (handle-grid-cue-file-read event)
    :grid/drop-file (handle-grid-drop-file event)
    :grid/ilda-dropped (handle-grid-ilda-dropped event)
    
    {}))
