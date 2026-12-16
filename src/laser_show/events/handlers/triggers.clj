(ns laser-show.events.handlers.triggers
  "Trigger inputs resolved and translated into the domain events (vibe roles
   → :vibe/*, the Zone step key → :zone-step/press). A press keeps what it played as
   its key's activation in [:trigger-runtime :activations]; the key's release
   ends that. A source that can't send releases any more retires its keys'
   (:trigger/retire), and the main window's blur (:trigger/window-focus) the
   pads' (the vibe pads' and the grid's); New and Open forget every one."
  (:require [laser-show.common.util :as u]
            [laser-show.state.extractors :as ex]
            [laser-show.timeline.shows :as shows]
            [laser-show.triggers.bindings :as bindings]
            [laser-show.vibes.engine :as engine]))

(defn- momentary-event
  [{:keys [type target]} input-event]
  (when (vector? target)
    (let [press? (bindings/pressed? input-event)
          [col row] target]
      (case type
        :trigger-cue {:event/type (if press? :grid/activate-cell :grid/release-cell)
                      :col col
                      :row row}
        :trigger-effect {:event/type :effects/toggle-cell
                         :col col
                         :row row
                         :fx/event press?}
        :toggle-show (when-let [id (shows/key-show-id target)]
                       (if press?
                         {:event/type :timeline/play :show-id id :from 0.0}
                         {:event/type :timeline/stop :show-id id}))
        nil))))

(def ^:private vibe-action?
  #{:vibe :vibe-select})

(def ^:private quiet-action?
  #{:vibe :vibe-select :zone-step :record :capture})

(defn- vibe-event
  [{:keys [type role vibe]} input-event]
  (let [press? (bindings/pressed? input-event)
        at (:timestamp input-event)]
    (case type
      :vibe {:event/type (if press? :vibe/press :vibe/release)
             :role role
             :input-time at}
      :vibe-select (when press?
                     {:event/type :vibe/select
                      :vibe vibe
                      :input-time at}))))

(defn- action-event [action input-event]
  (let [{:keys [type target]} action]
    (cond
      (vibe-action? type)
      (vibe-event action input-event)

      (= :zone-step type)
      (when (bindings/pressed? input-event)
        {:event/type :zone-step/press :src :input :input-time (:timestamp input-event)})

      (= :record type)
      (when (bindings/pressed? input-event)
        {:event/type :recording/toggle :input-time (:timestamp input-event)})

      (= :capture type)
      (when (bindings/pressed? input-event)
        {:event/type :recording/capture :input-time (:timestamp input-event)})

      (and (= :momentary (:behavior action))
           (#{:trigger-cue :trigger-effect :toggle-show} type))
      (momentary-event action input-event)

      (bindings/pressed? input-event)
      (case type
        :trigger-cue (when (vector? target)
                       {:event/type :grid/trigger-cell
                        :col (first target)
                        :row (second target)})
        :trigger-effect (when (vector? target)
                          {:event/type :effects/toggle-cell
                           :col (first target)
                           :row (second target)})
        :tap-tempo {:event/type :timing/tap-tempo :input-time (:timestamp input-event)}
        :toggle-show (when-let [id (shows/key-show-id target)]
                       {:event/type :shows/toggle-run :show-id id})
        nil)

      :else nil)))

(defn- update-runtime [state input-event]
  (if-let [key (bindings/lookup-key input-event)]
    (update-in state [:trigger-runtime :held-inputs]
               (if (bindings/pressed? input-event)
                 (fnil conj #{})
                 (fnil disj #{}))
               key)
    state))

(defn- run-action [state {:keys [input-event] :as trigger} action]
  (let [next-state (if (quiet-action? (:type action))
                     state
                     (update-runtime state input-event))]
    (if-let [event (and action (action-event action input-event))]
      {:state next-state
       :dispatch (assoc event :source-trigger action :source-input input-event)}
      {:state next-state})))

(defn- still-holds?
  [state {:keys [type role target behavior]}]
  (let [momentary? (= :momentary behavior)
        playing? #(contains? (get-in state [:playback :active-cues]) %)]
    (case type
      :vibe (engine/holds? state role :input)
      :trigger-cue (and momentary? (vector? target) (let [[col row] target] (playing? [col row])))
      :trigger-effect (and momentary? (vector? target)
                           (let [[col row] target] (true? (get-in state [:chains :effect-chains [col row] :active?]))))
      :toggle-show (and momentary? (some? (shows/key-show-id target)) (playing? target))
      false)))

(defn- as-held
  [state {:keys [type target behavior] :as action}]
  (if (and (= :trigger-cue type) (not= :momentary behavior) (vector? target)
           (= :held (ex/trigger-mode state (first target) (second target))))
    (assoc action :behavior :momentary)
    action))

(defn handle-input
  "A press plays what its key is bound to now, a :held cue as momentary, and keeps
   it as the key's activation; its release ends that. A repeat (its activation
   still holds) plays nothing; any other press plays as new, replacing a stale one."
  [{:keys [state input-event] :as trigger}]
  (let [key (bindings/lookup-key input-event)
        held (some->> key (bindings/activation state))]
    (cond
      (bindings/released? input-event)
      (cond
        held (run-action (update-in state [:trigger-runtime :activations] dissoc key) trigger held)
        (contains? (get-in state [:trigger-runtime :held-inputs]) key) (run-action state trigger nil)
        :else {})

      (and held (still-holds? state held))
      {}

      :else
      (let [action (some->> (bindings/configured-action state input-event) (as-held state))]
        (run-action (cond
                      (and key action) (assoc-in state [:trigger-runtime :activations key] action)
                      held (update-in state [:trigger-runtime :activations] dissoc key)
                      :else state)
                    trigger action)))))

(defn- key-release
  [{:keys [source device channel note id] :as key} t]
  (if (contains? key :note)
    (cond-> {:type :note-off :source source :channel channel :note note :velocity 0.0 :timestamp t}
      device (assoc :device device))
    {:type :trigger-release :source source :id id :state :released :timestamp t}))

(defn- forget-holds
  [runtime source]
  (let [mine? #(= source (:source %))]
    (cond-> runtime
      (:activations runtime) (update :activations u/remove-keys mine?)
      (:held-inputs runtime) (update :held-inputs #(into #{} (remove mine?) %)))))

(defn- handle-retire
  [{:keys [state source time]}]
  (let [runtime (:trigger-runtime state)
        forgotten (forget-holds runtime source)]
    (if (= runtime forgotten)
      {}
      (let [retired (filter #(= source (:source (key %))) (:activations runtime))
            roles (into #{} (keep (fn [[_ {:keys [type role]}]] (when (= :vibe type) role))) retired)
            releases (keep (fn [[k action]]
                             (when-not (= :vibe (:type action))
                               (let [release (key-release k time)]
                                 (some-> (action-event action release)
                                         (assoc :source-trigger action :source-input release)))))
                           retired)
            events (cond-> (vec releases)
                     (seq roles) (conj {:event/type :vibe/release-all :only :input :roles roles}))]
        (cond-> {:state (assoc state :trigger-runtime forgotten)}
          (seq events) (assoc :dispatch-n events))))))

(defn- handle-window-focus
  [{focused? :fx/event :as event}]
  (if (false? focused?)
    (update (handle-retire (assoc event :source :pad)) :dispatch-n (fnil conj []) {:event/type :vibe/release-all :only :pad})
    {}))

(defn handle
  [{:keys [event/type] :as event}]
  (case type
    :trigger/input (handle-input event)
    :trigger/retire (handle-retire event)
    :trigger/window-focus (handle-window-focus event)
    {}))
