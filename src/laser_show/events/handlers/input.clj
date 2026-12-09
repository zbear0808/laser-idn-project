(ns laser-show.events.handlers.input
  "Event handlers for input device management (MIDI, OSC, Keyboard).
   
   Handles:
   - MIDI device discovery, connection, and configuration
   - OSC server management and address mappings
   - Gamepad and keyboard input switches
   - Input learning and bindings: one learn attempt at a time, its
     identity (:learn-id) and data in [:ui :input-learn] (begin-learn,
     wrap-learn-lifetime; laser-show.input.learn runs its
     listener and waiter)
   
   The MIDI inputs and the OSC server belong to the device worker
   (laser-show.input.devices): a Refresh, Connect, Disconnect, Start Server
   or Stop Server here is a request to it, a registered effect with an id
   of its own, the latest of its kind ([:backend :input :midi :requests],
   [:backend :input :osc :requests]). Its result comes back as an event with
   that id, plain data, and changes the status only while it answers the
   latest request: an earlier one's, coming late, changes nothing.

   The show keeps the setup (F-2): each Settings change writes the live
   status and the show's [:config :midi] or [:config :osc] both, and the
   inputs connected after the operator's Connect, Auto-Connect or
   Disconnect (a request with :save?, which its result echoes) become the
   saved :devices; a result that comes back after a New or an Open (the
   request is stamped for its show, h/for-document) saves nothing.
   :input/sync (at start-up, and after Open) applies the saved setup to
   the live one: the switch, the channel filter, the OSC port and
   mappings, the saved inputs that aren't connected yet connected, the
   server started when the show has it on. It never disconnects an input
   or stops a running server, and after Open (:opened?) it never turns the
   MIDI switch off: what the operator has running stays. A saved
   value Settings couldn't have made is left out. It asks the worker for
   nothing when there is nothing to connect or start, and its results
   save nothing, so an input missing at start-up stays saved."
  (:require [clojure.string :as str]
            [laser-show.common.util :as u]
            [laser-show.events.handlers.input-mapper :as input-mapper]
            [laser-show.events.helpers :as h]
            [laser-show.input.learn-attempt :as learn-attempt]
            [laser-show.input.osc :as osc]
            [laser-show.input.status :as status]
            [laser-show.input.events :as input-events]
            [laser-show.routing.zone-maps :as zone-maps]
            [laser-show.routing.zone-patterns :as zone-patterns]
            [laser-show.timeline.shows :as shows]
            [laser-show.vibes.engine :as engine]
            [laser-show.vibes.library :as library]))

(defn- get-osc-state [state]
  (get-in state (status/osc-path)))

(defn- request
  [state device kind]
  (let [id (random-uuid)]
    [(assoc-in state [:backend :input device :requests kind] id) id]))

(defn- latest?
  [state device kind {:keys [request-id]}]
  (and (some? request-id)
       (= request-id (get-in state [:backend :input device :requests kind]))))

(defn- answered
  [state device kind]
  (update-in state [:backend :input device :requests] dissoc kind))

(defn- with-error
  [state error]
  (if error
    (h/show-notice state error :error)
    {:state state}))

(defn- with-setting
  [state device k v]
  (-> state
      (assoc-in [:backend :input device k] v)
      (assoc-in [:config device k] v)))

(defn- saving
  [request state]
  (h/for-document (assoc request :save? true) state))

(defn- with-saved
  [state device k v {:keys [save?] :as event}]
  (cond-> state
    (and save? (h/same-document? state event)) (assoc-in [:config device k] v)))

(defn- handle-midi-enable
  [{:keys [state]}]
  {:state (with-setting state :midi :enabled? true)})

(defn- handle-midi-disable
  [{:keys [state]}]
  {:state (with-setting state :midi :enabled? false)
   :dispatch {:event/type :trigger/retire :source :midi}})

(defn- handle-midi-refresh-devices
  [{:keys [state]}]
  (let [[state id] (request state :midi :list)]
    {:state state
     :input/midi-list {:request-id id}}))

(defn- handle-midi-listed
  [{:keys [state available-devices] :as event}]
  (if (latest? state :midi :list event)
    {:state (-> state
                (answered :midi :list)
                (assoc-in (status/midi-path :available-devices) (vec available-devices)))}
    {}))

(defn- handle-midi-connect-device
  [{:keys [state device-name]}]
  (let [[state id] (request state :midi :connections)]
    {:state state
     :input/midi-connect (saving {:request-id id :device-name device-name} state)}))

(defn- handle-midi-auto-connect
  [{:keys [state]}]
  (let [[state id] (request state :midi :connections)]
    {:state state
     :input/midi-connect (saving {:request-id id :auto? true} state)}))

(defn- handle-midi-connected
  [{:keys [state connected-devices error] :as event}]
  (if (latest? state :midi :connections event)
    (-> state
        (answered :midi :connections)
        (assoc-in (status/midi-path :connected-devices) (set connected-devices))
        (with-saved :midi :devices (set connected-devices) event)
        (with-error error))
    {}))

(defn- handle-midi-disconnect-device
  [{:keys [state device-name]}]
  (let [[state id] (request state :midi :connections)]
    {:state state
     :input/midi-disconnect (saving {:request-id id :device-name device-name} state)}))

(defn- handle-midi-disconnect-all
  [{:keys [state]}]
  (let [[state id] (request state :midi :connections)]
    {:state state
     :input/midi-disconnect (saving {:request-id id :all? true} state)}))

(defn- handle-midi-disconnected
  [{:keys [state connected-devices] :as event}]
  (if (latest? state :midi :connections event)
    {:state (-> state
                (answered :midi :connections)
                (assoc-in (status/midi-path :connected-devices) (set connected-devices))
                (with-saved :midi :devices (set connected-devices) event))
     :dispatch {:event/type :trigger/retire :source :midi}}
    {}))

(defn- handle-midi-set-channel-filter
  [{:keys [state channels]}]
  (if (and (some? channels) (empty? channels))
    {}
    {:state (with-setting state :midi :channel-filter (some-> channels set))}))

(defn- osc-start
  [effects save?]
  (let [[state id] (request (:state effects) :osc :server)]
    (assoc effects :state state :input/osc-start (cond-> {:request-id id :port (get-in state (status/osc-path :port))}
                                                   save? (saving state)))))

(defn- handle-osc-start-server
  [{:keys [state]}]
  (osc-start {:state state} true))

(defn- handle-osc-started
  [{:keys [state server-running? port error] :as event}]
  (if (latest? state :osc :server event)
    (let [state (-> state
                    (answered :osc :server)
                    (with-saved :osc :enabled? (boolean server-running?) event))
          {:keys [listening-port] listening? :server-running?} (get-osc-state state)
          moved? (and listening? (some? listening-port) (not= listening-port port))]
      (if server-running?
        (cond-> {:state (update-in state (status/osc-path) assoc
                                   :server-running? true :listening-port port :enabled? true)}
          moved? (assoc :dispatch {:event/type :trigger/retire :source :osc}))
        (assoc (h/show-notice (update-in state (status/osc-path) assoc
                                         :server-running? false :listening-port nil :enabled? false)
                              (or error (str "Could not listen for OSC on port " port))
                              :error)
               :dispatch {:event/type :trigger/retire :source :osc})))
    {}))

(defn- handle-osc-stop-server
  [{:keys [state]}]
  (let [[state id] (request state :osc :server)]
    {:state (with-setting state :osc :enabled? false)
     :input/osc-stop {:request-id id}
     :dispatch {:event/type :trigger/retire :source :osc}}))

(defn- handle-osc-stopped
  [{:keys [state] :as event}]
  (if (latest? state :osc :server event)
    {:state (-> state
                (answered :osc :server)
                (update-in (status/osc-path) assoc :server-running? false :listening-port nil))}
    {}))

(defn- port?
  [port]
  (and (int? port) (<= 1 port 65535)))

(defn- handle-osc-set-port
  [{:keys [state port]}]
  (if (port? port)
    {:state (with-setting state :osc :port port)}
    {}))

(defn- handle-osc-remove-address-mapping
  [{:keys [state address]}]
  {:state (with-setting state :osc :address-mappings (dissoc (get-in state (status/osc-path :address-mappings)) address))})

(defn- handle-osc-load-default-mappings
  [{:keys [state]}]
  {:state (with-setting state :osc :address-mappings osc/default-mappings)})

(defn- channel?
  [c]
  (and (int? c) (<= 0 c 15)))

(defn- midi-number?
  [n]
  (and (int? n) (<= 0 n 127)))

(defn- mapping-fields?
  [{:keys [type control second-control note id]}]
  (case type
    :control-change (and (midi-number? control) (or (nil? second-control) (midi-number? second-control)))
    :note (midi-number? note)
    :trigger (keyword? id)
    false))

(defn- mapping?
  [[address mapping]]
  (and (string? address) (map? mapping) (mapping-fields? mapping)))

(defn- saved-midi
  [{:keys [enabled? devices channel-filter]}]
  (cond-> {}
    (boolean? enabled?) (assoc :enabled? enabled?)
    (and (coll? devices) (every? string? devices)) (assoc :devices (set devices))
    (or (nil? channel-filter) (and (coll? channel-filter) (every? channel? channel-filter)))
    (assoc :channel-filter (some-> channel-filter set))))

(defn- saved-osc
  [{:keys [enabled? port address-mappings]}]
  (cond-> {}
    (boolean? enabled?) (assoc :enabled? enabled?)
    (port? port) (assoc :port port)
    (map? address-mappings) (assoc :address-mappings (into {} (filter mapping?) address-mappings))))

(defn- sync-midi-inputs
  [effects devices]
  (let [[state id] (request (:state effects) :midi :connections)]
    (assoc effects :state state :input/midi-connect {:request-id id :device-names (vec (sort devices))})))

(defn- handle-sync
  [{:keys [state opened?]}]
  (let [midi (saved-midi (get-in state [:config :midi]))
        osc (saved-osc (get-in state [:config :osc]))
        was-on? (status/midi-enabled? (get-in state (status/midi-path)))
        midi (cond-> midi (and opened? (false? (:enabled? midi))) (dissoc :enabled?))
        state (-> state
                  (update-in (status/midi-path) merge (select-keys midi [:enabled? :channel-filter]))
                  (update-in (status/osc-path) merge (select-keys osc [:port :address-mappings])))
        missing (seq (remove (set (get-in state (status/midi-path :connected-devices))) (:devices midi)))
        {:keys [port server-running? listening-port]} (get-osc-state state)
        start? (and (true? (:enabled? osc)) (not (and server-running? (= listening-port port))))]
    (cond-> {:state state}
      missing (sync-midi-inputs missing)
      start? (osc-start false)
      (and was-on? (false? (:enabled? midi))) (assoc :dispatch {:event/type :trigger/retire :source :midi}))))

(defn- set-device-enabled
  [{:keys [state]} device enabled?]
  {:state (assoc-in state [:backend :input device :enabled?] enabled?)})

(defn- current?
  [state {:keys [learn-id document-id]}]
  (let [attempt (learn-attempt/active-learn state)]
    (and (some? learn-id)
         (= learn-id (:learn-id attempt))
         (or (not (learn-attempt/binds? attempt))
             (and (some? document-id)
                  (= document-id (:document-id attempt))
                  (= document-id (h/document-id state)))))))

(defn- over
  [state]
  (assoc-in state [:ui :input-learn :active] nil))

(defn begin-learn
  "state with request ({:owner :capture ...}) the active attempt, fresh-id
   its :learn-id: the attempt before it, whatever it was (Learn all too),
   is over. Settings' identify of a source starts with nothing on its card."
  [state request fresh-id]
  (cond-> (assoc-in state [:ui :input-learn :active] (assoc request :learn-id fresh-id))
    (= :settings (:owner request)) (update-in [:ui :input-learn :settings] dissoc (:source request))))

(defn start
  "Effects of a view's Start of request ({:owner :capture :target-action
   ...}), sent with the show it was in (:document-id) and given a
   :fresh-learn-id: the attempt it begins supersedes whatever waited. {}
   for a Start that names no show, or one that isn't open now: it
   supersedes nothing."
  [{:keys [state fresh-learn-id document-id]} request]
  (if (and (some? fresh-learn-id) (some? document-id) (= document-id (h/document-id state)))
    {:state (begin-learn state (assoc request :document-id document-id) fresh-learn-id)}
    {}))

(defn cancel
  "Effects of a Cancel of the attempt it names (:learn-id, and
   :document-id for one that binds, as its view showed them): {} for an
   attempt that isn't the active one."
  [{:keys [state] :as event}]
  (if (current? state event)
    {:state (over state)}
    {}))

(defn- handle-identify
  [{:keys [state fresh-learn-id]} source]
  (if (and (some? fresh-learn-id) (learn-attempt/source-available? state source))
    {:state (begin-learn state {:owner :settings :capture :observe :source source} fresh-learn-id)}
    {}))

(defn- handle-identify-cancel
  [{:keys [state learn-id]} source]
  (if (and (some? learn-id) (= learn-id (learn-attempt/identify-id state source)))
    {:state (over state)}
    {}))

(defn- handle-input-start-learn
  [{:keys [state target-action capture owner] :as event}]
  (let [target (learn-attempt/learn-target target-action)]
    (cond
      (empty? target) {}

      (= :trigger-editor owner)
      (if (= target (learn-attempt/editor-cell state))
        (start event {:owner :trigger-editor :capture :press
                      :target-action (assoc target :behavior (learn-attempt/cell-behavior state target))})
        {})

      :else
      (start event {:owner :binding
                    :capture (if (or (= :continuous capture) (= :macro (:type target))) :continuous :press)
                    :target-action target-action}))))

(defn- learn-lookup-key
  [input-event]
  (cond
    (input-events/note-on? input-event)
    {:source (:source input-event) :channel (:channel input-event) :note (:note input-event)}

    (input-events/trigger? input-event)
    {:source (:source input-event) :id (:id input-event)}))

(defn- action-name
  [state {:keys [type target role]}]
  (let [cell (fn [[col row]] (u/cell-label col row))]
    (cond
      (and (= :trigger-cue type) (vector? target)) (str "cue " (cell target))
      (and (= :trigger-effect type) (vector? target)) (str "effect " (cell target))
      (and (= :vibe type) role) (str/upper-case (name role))
      (= :zone-map type) (str "zone map " (if (= :cycle target)
                                            "CYCLE"
                                            (or (:name (zone-maps/map-by-id state target)) (some-> target name))))
      (= :pattern-pad type) (str "pattern pad " (zone-patterns/pad-name target))
      (= :toggle-show type) (str "show " (shows/title (shows/show-at state (shows/key-show-id target))))
      (= :stop-all type) "Stop"
      :else (str/replace (name (or type :binding)) "-" " "))))

(def ^:private one-key-types
  #{:vibe :zone-map :pattern-pad :zone-step})

(defn- ended
  [state attempt reason]
  (let [state (over state)]
    (if (= :settings (:owner attempt))
      {:state (assoc-in state [:ui :input-learn :settings (:source attempt)] {:status reason})}
      (if (= :timeout reason)
        (h/show-notice state "Learn stopped: no input came in" :info)
        (h/show-notice state "Learn stopped: that input can't be learned" :warning)))))

(def ^:private shown-fields
  [:type :source :channel :note :control :program :id :path])

(defn- identified
  [state attempt input-event]
  (if (= (:source attempt) (:source input-event))
    {:state (assoc-in (over state) [:ui :input-learn :settings (:source attempt)]
                      {:status :captured
                       :input-event (u/filter-vals (select-keys input-event shown-fields) some?)})}
    (ended state attempt :failed)))

(defn- press-captured
  [{:keys [state input-event fresh-learn-id] :as event} attempt]
  (let [target-action (:target-action attempt)
        target (learn-attempt/learn-target target-action)
        lookup-key (learn-lookup-key input-event)
        replaced (get-in state [:config :input :trigger-map lookup-key])
        role (when (= :vibe (:type target-action)) (:role target-action))
        one-key? (contains? one-key-types (:type target))
        {:keys [queue done] :as wizard} (:wizard attempt)
        taken (when lookup-key (u/seek #(library/binds-role? replaced %) done))]
    (cond
      (or (nil? lookup-key) (not= :press (:capture attempt)))
      (ended state attempt :failed)

      taken
      {:state (if fresh-learn-id
                (begin-learn state (assoc-in attempt [:wizard :refused] taken) fresh-learn-id)
                (over state))}

      :else
      (let [queue (vec (rest queue))
            bound (-> state
                      (update-in [:config :input :trigger-map]
                                 #(cond-> % one-key? (u/remove-vals (fn [action] (= target (learn-attempt/learn-target action))))))
                      (assoc-in [:config :input :trigger-map lookup-key] target-action)
                      (engine/release-unbound (get-in state [:config :input :trigger-map]) (h/current-time-ms event)))]
        {:state (if (and wizard (seq queue) fresh-learn-id)
                  (begin-learn bound {:owner :learn-all :capture :press :document-id (:document-id attempt)
                                      :target-action {:type :vibe :role (first queue)}
                                      :wizard {:queue queue :done (conj (vec done) role)}}
                               fresh-learn-id)
                  (over bound))
         :history/description (if (and replaced (not= (learn-attempt/learn-target replaced) target))
                                (str "Learn Control (replaces " (action-name state replaced) ")")
                                "Learn Control")}))))

(defn- fader-captured
  [{:keys [state input-event]} attempt]
  (let [k (some #{(:store-key input-event)} (input-mapper/store-keys input-event))
        slot (get-in attempt [:target-action :slot])]
    (if (and k slot (= :continuous (:capture attempt)))
      {:state (-> state
                  (update-in [:config :input :macro-map] u/remove-vals #(= slot %))
                  (assoc-in [:config :input :macro-map k] slot)
                  (over))
       :history/description "Learn Fader"}
      (ended state attempt :failed))))

(defn- handle-learn-captured
  [{:keys [state] :as event}]
  (let [attempt (learn-attempt/active-learn state)]
    (cond
      (not (current? state event)) {}
      (= :settings (:owner attempt)) (identified state attempt (:input-event event))
      (= :macro (get-in attempt [:target-action :type])) (fader-captured event attempt)
      :else (press-captured event attempt))))

(defn- handle-learn-ended
  [{:keys [state reason] :as event}]
  (if (current? state event)
    (ended state (learn-attempt/active-learn state) (if (= :timeout reason) :timeout :failed))
    {}))

(defn- invalidated?
  [before after attempt]
  (case (:owner attempt)
    :settings (or (and (= :settings (get-in before [:ui :active-tab]))
                       (not= :settings (get-in after [:ui :active-tab])))
                  (not (learn-attempt/source-available? after (:source attempt))))
    :trigger-editor (or (not= (:document-id attempt) (h/document-id after))
                        (not= (learn-attempt/learn-target (:target-action attempt)) (learn-attempt/editor-cell after)))
    (not= (:document-id attempt) (h/document-id after))))

(defn wrap-learn-lifetime
  "Middleware (events/core.clj's pipeline): after the handler, an attempt
   whose owner went (invalidated?: New and Open, closing or retargeting its
   editor, leaving Settings, its source off) is over in the same state.
   Then, when the active attempt isn't the one before (another :learn-id,
   or none), the effects get :input/sync-learn {:retire (the id before)
   :arm (the active one's :learn-id :document-id :capture :source, or
   nil)}, which runs right after :state (events/core.clj): the router's
   learn slot follows. An attempt whose id stays (a behaviour chosen while
   it waits) keeps its listener, its deadline and its fader's first values."
  [handler]
  (fn [{before :state :as event}]
    (let [effects (handler event)
          after (:state effects)]
      (if (nil? after)
        effects
        (let [attempt (learn-attempt/active-learn after)
              after (cond-> after
                      (and attempt (invalidated? before after attempt)) over)
              was (:learn-id (learn-attempt/active-learn before))
              now (learn-attempt/active-learn after)]
          (cond-> (assoc effects :state after)
            (not= was (:learn-id now))
            (assoc :input/sync-learn {:retire was
                                      :arm (some-> now (select-keys [:learn-id :document-id :capture :source]))})))))))

(defn- handle-input-cancel-learn
  [event]
  (cancel event))

(defn- handle-input-remove-trigger
  [{:keys [state trigger-key]}]
  {:state (update-in state [:config :input :trigger-map] dissoc trigger-key)})

(defn- handle-input-clear-cell-triggers
  [{:keys [state target-action]}]
  (let [{:keys [type target]} target-action]
    {:state (update-in state [:config :input :trigger-map]
                       (fnil u/remove-vals {})
                       (fn [v] (and (= (:type v) type) (= (:target v) target))))}))

(defn- with-behavior
  [m target behavior]
  (reduce-kv (fn [acc k action]
               (if (and (= target (learn-attempt/learn-target action)) (not= behavior (:behavior action)))
                 (assoc acc k (assoc action :behavior behavior))
                 acc))
             m
             m))

(defn- handle-input-update-cell-trigger-action
  [{:keys [state target-action document-id] :as event}]
  (let [selected (or (:fx/event event) (:event event))
        behavior (cond
                   (keyword? selected) selected
                   (map? selected) (or (:behavior selected) (:id selected))
                   :else nil)
        target (learn-attempt/learn-target target-action)
        attempt (learn-attempt/active-learn state)]
    (if (and (#{:follow :momentary} behavior)
             (some? document-id)
             (= document-id (h/document-id state))
             (= target (learn-attempt/editor-cell state)))
      {:state (cond-> (-> state
                          (update-in [:config :input :trigger-map] with-behavior target behavior)
                          (assoc-in [:ui :dialogs :trigger-editor :behavior] behavior))
                (and (learn-attempt/binds? attempt) (= target (learn-attempt/learn-target (:target-action attempt))))
                (assoc-in [:ui :input-learn :active :target-action :behavior] behavior))}
      {})))

(defn handle
  "Dispatch input events to their handlers.
   
   Accepts events with :event/type in the :input/* namespace."
  [{:keys [event/type] :as event}]
  (case type
    :input/midi-enable (handle-midi-enable event)
    :input/midi-disable (handle-midi-disable event)
    :input/midi-refresh-devices (handle-midi-refresh-devices event)
    :input/midi-connect-device (handle-midi-connect-device event)
    :input/midi-disconnect-device (handle-midi-disconnect-device event)
    :input/midi-disconnect-all (handle-midi-disconnect-all event)
    :input/midi-set-channel-filter (handle-midi-set-channel-filter event)
    :input/midi-start-learn (handle-identify event :midi)
    :input/midi-cancel-learn (handle-identify-cancel event :midi)
    :input/midi-auto-connect (handle-midi-auto-connect event)
    :input/midi-listed (handle-midi-listed event)
    :input/midi-connected (handle-midi-connected event)
    :input/midi-disconnected (handle-midi-disconnected event)

    :input/osc-start-server (handle-osc-start-server event)
    :input/osc-stop-server (handle-osc-stop-server event)
    :input/osc-set-port (handle-osc-set-port event)
    :input/osc-remove-address-mapping (handle-osc-remove-address-mapping event)
    :input/osc-load-default-mappings (handle-osc-load-default-mappings event)
    :input/osc-start-learn (handle-identify event :osc)
    :input/osc-cancel-learn (handle-identify-cancel event :osc)
    :input/osc-started (handle-osc-started event)
    :input/osc-stopped (handle-osc-stopped event)
    :input/sync (handle-sync event)

    :input/gamepad-enable (set-device-enabled event :gamepad true)
    :input/gamepad-disable (set-device-enabled event :gamepad false)
    :input/keyboard-enable (set-device-enabled event :keyboard true)
    :input/keyboard-disable (set-device-enabled event :keyboard false)

    :input/start-learn (handle-input-start-learn event)
    :input/learn-captured (handle-learn-captured event)
    :input/learn-ended (handle-learn-ended event)
    :input/cancel-learn (handle-input-cancel-learn event)
    :input/remove-trigger (handle-input-remove-trigger event)
    :input/clear-cell-triggers (handle-input-clear-cell-triggers event)
    :input/update-cell-trigger-action (handle-input-update-cell-trigger-action event)

    {}))
