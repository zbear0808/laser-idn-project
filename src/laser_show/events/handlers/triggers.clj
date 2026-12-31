(ns laser-show.events.handlers.triggers
  "Trigger inputs resolved and translated into the domain events (vibe roles → :vibe/*, the Zone step key → :zone-step/press).
   A press keeps what it played as its key's activation in [:trigger-runtime :activations]; the key's release ends that,
   and leaves an effect cell on that the press didn't switch on. A source that can't send releases any more, or whose
   channel filter or mappings changed, retires its keys' (:trigger/retire), the hold limit ends one (:trigger/expire);
   New and Open forget all."
  (:require [laser-show.common.notice :as notice]
            [laser-show.common.timing :as timing]
            [laser-show.common.util :as u]
            [laser-show.state.extractors :as ex]
            [laser-show.state.grid :as grid]
            [laser-show.timeline.shows :as shows]
            [laser-show.triggers.bindings :as bindings]
            [laser-show.triggers.holds :as holds]
            [laser-show.vibes.engine :as engine]
            [laser-show.vibes.watchdog :as watchdog]))

(defn- momentary-event
  [{:keys [type target run switched?]} input-event]
  (when (vector? target)
    (let [press? (bindings/pressed? input-event)]
      (case type
        :trigger-cue (when (grid/cue-key? target)
                       (if press?
                         {:event/type :grid/activate-key :key target :run run}
                         {:event/type :grid/release-key :key target}))
        :trigger-effect (when (and (grid/fx-key? target) (or press? switched?))
                          {:event/type :effects/toggle-key
                           :key target
                           :fx/event press?})
        :toggle-show (when-let [id (shows/key-show-id target)]
                       (if press?
                         {:event/type :timeline/play :show-id id :from 0.0 :run run}
                         {:event/type :timeline/release :show-id id}))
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

      (bindings/while-held? action)
      (momentary-event action input-event)

      (bindings/pressed? input-event)
      (case type
        :trigger-cue (when (grid/cue-key? target)
                       {:event/type :grid/trigger-key
                        :key target})
        :trigger-effect (when (grid/fx-key? target)
                          {:event/type :effects/toggle-key
                           :key target})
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

(defn- cell-on?
  [state target]
  (true? (:active? (grid/chain state target))))

(defn- still-holds?
  [state {:keys [type role target behavior]}]
  (let [momentary? (= :momentary behavior)
        playing? #(contains? (get-in state [:playback :active-cues]) %)]
    (case type
      :vibe (engine/holds? state role :input)
      :trigger-cue (and momentary? (grid/cue-key? target) (playing? target))
      :trigger-effect (and momentary? (grid/fx-key? target) (cell-on? state target))
      :toggle-show (and momentary? (some? (shows/key-show-id target)) (playing? target))
      false)))

(defn- as-held
  [state {:keys [type target behavior] :as action}]
  (if (and (= :trigger-cue type) (not= :momentary behavior) (grid/cue-key? target)
           (= :held (ex/trigger-mode state (grid/chain state target))))
    (assoc action :behavior :momentary)
    action))

(defn- noting-switch
  [state {:keys [type target] :as action}]
  (cond-> action
    (and (= :trigger-effect type) (bindings/while-held? action) (not (cell-on? state target)))
    (assoc :switched? true)))

(defn- starts-role?
  [state {:keys [role] :as action}]
  (and (bindings/cue-role-key? action) (not (engine/holds? state role :input))))

(defn- same-role?
  [{:keys [role]} action]
  (= [:vibe role] ((juxt :type :role) action)))

(defn- role-held-elsewhere?
  [activations action]
  (and (bindings/cue-role-key? action) (some #(same-role? action %) (vals activations))))

(defn- release-key
  [state trigger key held]
  (let [state (update-in state [:trigger-runtime :activations] dissoc key)]
    (if (role-held-elsewhere? (get-in state [:trigger-runtime :activations]) held)
      {:state state}
      (run-action state trigger held))))

(defn handle-input
  "A press plays what its key is bound to now, a :held cue as momentary, and keeps it as the key's activation; its
   release ends that, once no other key holds the same HIT, ACCENT or FLASH. A repeat (its activation still holds)
   plays nothing; any other press plays as new, replacing a stale one."
  [{:keys [state input-event] :as trigger}]
  (let [key (bindings/lookup-key input-event)
        held (some->> key (bindings/activation state))]
    (cond
      (bindings/released? input-event)
      (cond
        held (release-key state trigger key held)
        (contains? (get-in state [:trigger-runtime :held-inputs]) key) (run-action state trigger nil)
        :else {})

      (and held (still-holds? state held))
      {}

      :else
      (let [action (some-> (bindings/configured-action state input-event)
                           (as-> configured (as-held state configured))
                           (bindings/hold (timing/event-time trigger))
                           (->> (noting-switch state)))
            state (cond-> state
                    (starts-role? state action) (update-in [:trigger-runtime :activations] u/remove-vals #(same-role? action %)))]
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

(defn- release-event
  [key action t]
  (let [release (key-release key t)]
    (some-> (action-event action release)
            (assoc :source-trigger action :source-input release))))

(defn- cut-off?
  [{:keys [source device]} key]
  (and (= source (:source key))
       (or (nil? device) (= device (:device key)))))

(defn- forget-holds
  [runtime event]
  (let [mine? #(cut-off? event %)]
    (cond-> runtime
      (:activations runtime) (update :activations u/remove-keys mine?)
      (:held-inputs runtime) (update :held-inputs #(into #{} (remove mine?) %)))))

(defn- handle-retire
  [{:keys [state time] :as event}]
  (let [runtime (:trigger-runtime state)
        forgotten (forget-holds runtime event)]
    (if (= runtime forgotten)
      {}
      (let [retired (filter #(cut-off? event (key %)) (:activations runtime))
            roles (into #{} (keep (fn [[_ {:keys [type role] :as action}]]
                                    (when (and (= :vibe type) (not (role-held-elsewhere? (:activations forgotten) action)))
                                      role)))
                        retired)
            releases (keep (fn [[k action]]
                             (when-not (= :vibe (:type action))
                               (release-event k action time)))
                           retired)
            events (cond-> (vec releases)
                     (seq roles) (conj {:event/type :vibe/release-all :only :input :roles roles}))]
        (cond-> {:state (assoc state :trigger-runtime forgotten)}
          (seq events) (assoc :dispatch-n events))))))

(defn- still-plays?
  [state {:keys [target run]}]
  (let [intent (get-in state [:playback :active-cues target])]
    (and (some? intent) (or (nil? run) (= run (:run intent))))))

(defn- expired-text
  [state {:keys [type target]}]
  (str (if (= :toggle-show type)
         (shows/title (shows/cue-at state target))
         (grid/label state target))
       " was held for " (Math/round (watchdog/limit-secs state)) " s: switched off"))

(defn- role-expired
  [state {:keys [role] :as held}]
  (cond-> {:state state}
    (and (not (role-held-elsewhere? (get-in state [:trigger-runtime :activations]) held))
         (engine/holds? state role :input))
    (assoc :dispatch {:event/type :vibe/release :role role :reason :watchdog
                      :pulse (get-in state [:playback :pulses role :id])})))

(defn- handle-expire
  [{:keys [state key at] :as event}]
  (let [held (bindings/activation state key)
        ended (update-in state [:trigger-runtime :activations] dissoc key)]
    (cond
      (not (and (some? at) (= at (:at held)))) {}
      (bindings/cue-role-key? held) (role-expired ended held)
      (not (still-plays? state held)) {:state ended}
      (holds/held? ended (:target held)) {:state (holds/hand-over ended (:target held))}
      :else (assoc (notice/show-notice ended (expired-text state held) :warning)
                   :dispatch (release-event key held (timing/current-time-ms event))))))

(defn- handle-window-focus
  [{focused? :fx/event :as event}]
  (if (false? focused?)
    (update (handle-retire (assoc event :source :pad))
            :dispatch-n (fnil conj []) {:event/type :vibe/release-all :only :pad})
    {}))

(defn handle
  [{:keys [event/type] :as event}]
  (case type
    :trigger/input (handle-input event)
    :trigger/retire (handle-retire event)
    :trigger/expire (handle-expire event)
    :trigger/window-focus (handle-window-focus event)
    {}))
