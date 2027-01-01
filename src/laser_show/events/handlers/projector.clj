(ns laser-show.events.handlers.projector
  "Projector events: scans (each output matched to a projector by stable id,
   routing.rig/match-discovered; a new one disabled; only the scan in progress
   counts), settings, enable (a laser whose safety zone was never set asks
   first, once), remove (a later scan finds it off), zone groups,
   virtual projectors, connection status and test patterns."
  (:require [clojure.tools.logging :as log]
            [clojure.string :as str]
            [laser-show.animation.chain-paths :as chain-paths]
            [laser-show.animation.cue-timing :as cue-timing]
            [laser-show.common.text :as phrases]
            [laser-show.common.util :as u]
            [laser-show.events.handlers.zone-groups :as zone-groups]
            [laser-show.events.helpers :as h]
            [laser-show.common.timing :as timing]
            [laser-show.common.notice :as notice]
            [laser-show.status.problems :as problems]
            [laser-show.idn.host :as idn-host]
            [laser-show.idn.stream :as stream]
            [laser-show.animation.chains :as chains]
            [laser-show.animation.effects.curves :as curves]
            [laser-show.animation.effects.shape :as shape]
            [laser-show.animation.fit-guard :as fit-guard]
            [laser-show.animation.safety :as safety]
            [laser-show.animation.test-pattern :as test-pattern]
            [laser-show.events.safety-guard :as guard]
            [laser-show.output.driver :as driver]
            [laser-show.output.fields :as fields]
            [laser-show.output.scan-rate :as scan-rate]
            [laser-show.routing.refs :as refs]
            [laser-show.routing.rig :as rig]
            [laser-show.state.extractors :as ex]
            [laser-show.status.words :as words]))

(def DEFAULT_PROJECTOR_EFFECTS
  "Default effects for all projectors - color calibration and corner pin.
   Uses normalized 0.0-1.0 color values and -1.0 to 1.0 corner pin bounds."
  [{:effect-id :rgb-curves
    :id (random-uuid)
    :enabled? true
    :params {:r-curve-points curves/identity-points
             :g-curve-points curves/identity-points
             :b-curve-points curves/identity-points}}
   {:effect-id :corner-pin
    :id (random-uuid)
    :enabled? true
    :params shape/corner-pin-identity}])

(defn- make-projector-config
  [{:keys [name host port service-id service-name unit-id stable-id scan-rate driver driver-config]}]
  {:pre [(or (and (keyword? driver) (not= :idn driver) (vector? stable-id))
             (rig/idn-host? host))]}
  (if (and driver (not= :idn driver))
    {:name name
     :driver driver
     :driver-config driver-config
     :stable-id stable-id
     :zone-groups []
     :exclude-from-all? false
     :tags #{}
     :enabled? false
     :scan-rate scan-rate}
    {:name name
     :host host
     :port (or port stream/IDN_PORT)
     :service-id service-id
     :service-name service-name
     :unit-id unit-id
     :stable-id (or stable-id (rig/stable-id {:unit-id unit-id :service-id service-id :host host}))
     :zone-groups []
     :exclude-from-all? false
     :tags #{}
     :enabled? false
     :scan-rate stream/DEFAULT_SCAN_RATE
     :output-config {:color-bit-depth 8
                     :xy-bit-depth 16}}))

(defn- handle-projectors-scan-network
  [{:keys [state]}]
  (let [broadcast-addr (get-in state [:projector-ui :broadcast-address])
        scan-id (random-uuid)]
    {:state (update state :projector-ui assoc :scanning? true :scan-id scan-id)
     :projectors/scan {:broadcast-address broadcast-addr :scan-id scan-id}}))

(defn- current-scan?
  [state event]
  (= (:scan-id event) (get-in state [:projector-ui :scan-id])))

(defn- scan-over
  [state]
  (update state :projector-ui assoc :scanning? false :scan-id nil))

(defn- descriptor-of
  [state id]
  (get-in state [:backend :output :drivers id]))

(defn- driver-output-name
  [{:keys [device-key outputs] device-name :name} {:keys [output-id] output-name :name}]
  (let [base (if (and (string? device-name) (not (str/blank? device-name))) device-name (str device-key))]
    (if (< 1 (count outputs))
      (str base " · " (if (and (string? output-name) (not (str/blank? output-name))) output-name (str "Output " output-id)))
      base)))

(defn- discovered-driver-projector
  [state {:keys [device output stable-id]}]
  (let [driver (:driver device)
        descriptor (descriptor-of state driver)]
    (make-projector-config
      {:name (driver-output-name device output)
       :driver driver
       :driver-config (:driver-config output)
       :stable-id stable-id
       :scan-rate (driver/default-scan-rate descriptor)})))

(defn- discovered-idn-projector
  [device service stable-id]
  (let [{:keys [address host-name unit-id] device-port :port} device
        service-id (rig/output-number (:service-id service))
        service-name (:name service)]
    (make-projector-config
      {:name (or service-name
                 (when host-name (str host-name (when (pos? service-id) (str " #" service-id))))
                 (str address (when (pos? service-id) (str " #" service-id))))
       :host address
       :port device-port
       :service-id service-id
       :service-name service-name
       :unit-id unit-id
       :stable-id stable-id})))

(defn- discovered-projector
  [state {:keys [device service stable-id] :as found}]
  (if (rig/idn? device)
    (discovered-idn-projector device service stable-id)
    (discovered-driver-projector state found)))

(defn- with-identity
  [p [kind v :as sid]]
  (cond-> (assoc p :stable-id sid)
    (and (= :unit kind) (not= v (second (rig/stable-id p)))) (assoc :unit-id v)))

(defn- keeps-host-in
  [state networks]
  (let [interfaces (or (seq networks) (ex/known-interfaces state))
        reaches (get-in state [:rig-ui :reach])]
    (fn [id {:keys [host] :as p}]
      (and (rig/idn? p) (some? (idn-host/shared-host host (get reaches id) interfaces))))))

(defn- found-in-scan
  [{:keys [new-projectors new-effects moves upgrades keeps-host?]}]
  (let [present (fn [f m] (fn [ps] (reduce-kv (fn [ps id v] (if (contains? ps id) (update ps id #(f id % v)) ps)) ps m)))
        move (present (fn [id p to] (if (keeps-host? id p) p (merge p to))) moves)
        upgrade (present (fn [_ p sid] (with-identity p sid)) upgrades)]
    (fn [doc]
      (-> doc
          (update :projectors #(-> (merge new-projectors %) move upgrade))
          (update-in [:chains :projector-effects] #(merge new-effects %))))))

(defn- output-count
  [devices]
  (transduce (map (fn [device]
                    (if (rig/idn? device)
                      (max 1 (count (:services device)))
                      (count (:outputs device)))))
             + 0 devices))

(defn- handle-projectors-scan-complete
  [{:keys [devices warnings networks timeout-ms os state] :as event}]
  (if-not (current-scan? state event)
    (do (log/info "Ignoring the result of a scan that is over or was replaced")
        {})
    (let [keeps-host? (keeps-host-in state networks)
          {:keys [moves upgrades new notices]} (rig/match-discovered (:projectors state) devices keeps-host?)
          new-projectors (into {} (map (fn [output] [(:id output) (discovered-projector state output)])) new)
          new-effects (into {} (map (fn [id] [id {:items (mapv #(assoc % :id (random-uuid)) DEFAULT_PROJECTOR_EFFECTS)}]))
                            (keys new-projectors))
          found (found-in-scan {:new-projectors new-projectors :new-effects new-effects :moves moves
                                :upgrades upgrades :keeps-host? keeps-host?})
          moved (remove #(keeps-host? % (get-in state [:projectors %])) (keys moves))
          new-state (-> (found state)
                        (scan-over)
                        (h/resolve-problem [:scan :failed])
                        (h/resolve-problem [:scan :warnings])
                        (assoc-in [:projector-ui :discovered-devices] (vec devices))
                        (assoc-in [:rig-ui :scanned?] true)
                        (assoc-in [:rig-ui :last-scan] {:at-ms (timing/current-time-ms event) :failed? false
                                                        :found (output-count (filter #(or (not (rig/idn? %)) (:address %)) devices))
                                                        :new (count new-projectors) :moved (count moved)
                                                        :timeout-ms timeout-ms :networks (vec networks) :os os}))]
      (cond-> (cond
                (seq warnings) (let [text (str/join "; " warnings)]
                                 (notice/show-notice (h/keep-problem new-state (problems/scan-warnings text) (timing/current-time-ms event))
                                                     (str/join " " (conj (vec notices) text))
                                                     :warning))
                (seq notices) (notice/show-notice new-state (str/join " " notices) :info)
                :else {:state new-state})
        (or (seq new-projectors) (seq moves) (seq upgrades))
        (assoc :history/backfill found)))))

(defn- handle-projectors-scan-failed
  [{:keys [error os state] :as event}]
  (if-not (current-scan? state event)
    (do (log/info "Ignoring the failure of a scan that is over or was replaced:" error)
        {})
    (do (log/warn "Network scan failed:" error)
        (h/report-problem (assoc-in (scan-over state) [:rig-ui :last-scan]
                                    {:at-ms (timing/current-time-ms event) :failed? true :error error :os os})
                          (problems/scan-failed (str "Could not scan the network" (when-not (str/blank? error) (str ": " error))))
                          (timing/current-time-ms event)))))

(defn- in-rig-order
  [state pred]
  (filterv #(pred (get-in state [:projectors %]))
           (rig/effective-order (get-in state [:rig :order]) (:projectors state))))

(defn- of-device
  [driver device-key]
  (fn [p] (= [driver device-key] (some-> (rig/output-key p) pop))))

(defn- on-ids
  [state {:keys [event/type projector-id address driver device-key enabled?]}]
  (case type
    :projectors/set-enabled (when (and (true? enabled?) (contains? (:projectors state) projector-id)) [projector-id])
    :projectors/enable-all-by-ip (when address (in-rig-order state #(and (rig/idn? %) (= (:host %) address))))
    :projectors/enable-device (when (true? enabled?) (in-rig-order state (of-device driver device-key)))
    nil))

(defn- turning-on
  [state ids]
  (filterv #(not (true? (get-in state [:projectors % :enabled?]))) ids))

(defn- never-set
  [state ids]
  (filterv #(not (rig/zone-set? (get-in state [:projectors %]))) ids))

(defn- switched-on
  [state ids]
  (reduce (fn [s id]
            (cond-> (assoc-in s [:projectors id :enabled?] true)
              (not (rig/zone-set? (get-in s [:projectors id]))) (assoc-in [:projectors id :safety] safety/default-safety)))
          state
          ids))

(defn- first-light-question
  [state intent ids never]
  (let [names (guard/names-text (map #(rig/projector-name state %) never))
        one? (= 1 (count ids))
        source (case (:event/type intent)
                 :projectors/enable-all-by-ip (:address intent)
                 (str (:device-key intent)))]
    {:title (if one?
              (str "Turn on " (rig/projector-name state (first ids)) "?")
              (str "Turn on " (count ids) " outputs of " source "?"))
     :message (cond
                one? (str "Its safety zone was never set, so it can draw anywhere it can reach. "
                          "Turning it on keeps the whole range as its zone. "
                          "To draw a smaller one first, choose Cancel and use SAFETY ZONE.")
                (= 1 (count never)) (str names " has no safety zone yet, so it can draw anywhere it can reach. "
                                         "Turning it on keeps the whole range as its zone.")
                :else (str names " have no safety zone yet, so they can draw anywhere they can reach. "
                           "Turning them on keeps the whole range as their zones."))
     :confirm-label "Turn on"}))

(defn- turn-on
  [state ids event]
  (let [ids (turning-on state ids)
        never (never-set state ids)]
    (cond
      (empty? ids) {:state state}
      (empty? never) {:state (switched-on state ids)}
      (guard/asking? state) {:state state}
      :else (let [intent (dissoc (h/parked event) :confirmed? :review-id)]
              {:state (-> state
                          (guard/ask-review (assoc (first-light-question state intent ids never)
                                                   :intent intent
                                                   :zones (zipmap never (repeat nil))))
                          (assoc-in [:projector-ui :active-projector] (first never)))}))))

(defn- answer-turn-on
  [state event]
  (if-let [{:keys [intent closed stale? zones]} (guard/review-answer state event)]
    (let [ids (turning-on closed (on-ids closed intent))]
      (if (and (not stale?) (seq ids) (= (set (keys zones)) (set (never-set closed ids))))
        {:state (switched-on closed ids)}
        (notice/show-notice closed guard/zone-changed-text :warning)))
    {:state state}))

(defn- handle-turn-on
  [{:keys [review-id state] :as event}]
  (if (some? review-id)
    (answer-turn-on state event)
    (turn-on state (on-ids state event) event)))

(defn- handle-projectors-enable-device
  [{:keys [driver device-key enabled? state] :as event}]
  (if (false? enabled?)
    {:state (reduce (fn [s id] (assoc-in s [:projectors id :enabled?] false))
                    state
                    (in-rig-order state (of-device driver device-key)))}
    (handle-turn-on event)))

(defn- added
  [state projector-id projector]
  (-> state
      (assoc-in [:projectors projector-id] projector)
      (assoc-in [:chains :projector-effects projector-id :items] (mapv #(assoc % :id (random-uuid)) DEFAULT_PROJECTOR_EFFECTS))
      (assoc-in [:projector-ui :active-projector] projector-id)
      (assoc-in [:ui :dialogs :add-projector-manual] {:open? false})))

(defn- add-manual-idn
  [state projector-id {:keys [name host port service-id]}]
  (let [projector (make-projector-config (u/->map& host port service-id :name (or name host)))]
    (h/with-checks {:state (added state projector-id projector)} [projector-id] nil)))

(defn- handle-projectors-add-manual
  [{:keys [name driver driver-config state] :as event}]
  (let [projector-id (rig/unique-projector-id (:projectors state)
                                              (keyword (str "projector-" (timing/current-time-ms event))))]
    (if (and driver (not= :idn driver))
      (let [descriptor (descriptor-of state driver)
            {:keys [config errors]} (driver/coerce-config (:fields descriptor) driver-config)]
        (if (or (nil? descriptor) (seq errors))
          {:state state}
          (let [projector (make-projector-config
                            {:name name
                             :driver driver
                             :driver-config (merge (driver/field-defaults (:fields descriptor)) config)
                             :stable-id (rig/manual-stable-id driver projector-id)
                             :scan-rate (driver/default-scan-rate descriptor)})
                projector (cond-> projector
                            (or (not (string? name)) (str/blank? name))
                            (assoc :name (driver/default-projector-name (:projectors state) descriptor driver)))]
            {:state (added state projector-id projector)})))
      (add-manual-idn state projector-id event))))

(def ^:private manual-dialog-path [:ui :dialogs :add-projector-manual])

(defn- handle-projectors-set-manual-driver
  [{:keys [driver state]}]
  (if (and (keyword? driver) (not= driver (rig/driver-id (get-in state manual-dialog-path))))
    {:state (update-in state manual-dialog-path #(-> % (assoc :driver driver) (dissoc :driver-config)))}
    {:state state}))

(defn- handle-projectors-set-manual-field
  [{:keys [key value state]}]
  {:state (assoc-in state (into manual-dialog-path [:driver-config key]) value)})

(defn- typed-service
  [service-id]
  (when-not (= stream/DEFAULT_SERVICE_ID service-id)
    service-id))

(defn- manual-form-add
  [state {:keys [driver name driver-config] :as form}]
  (let [name (when-not (str/blank? (str name)) name)]
    (if (rig/idn? form)
      (let [{specs :fields :as descriptor} (descriptor-of state :idn)
            {:keys [config errors]} (driver/coerce-config specs driver-config)]
        (when (and descriptor (empty? errors))
          (-> config
              (assoc :name name)
              (update :service-id typed-service))))
      {:driver driver
       :name name
       :driver-config (or driver-config {})})))

(defn- handle-projectors-submit-manual-form
  [{:keys [state time]}]
  (let [form (get-in state manual-dialog-path)]
    (if-let [add (and (:open? form) (manual-form-add state form))]
      (handle-projectors-add-manual (assoc add :state state :time time))
      {:state state})))

(defn- handle-projectors-select-projector
  [{:keys [projector-id state]}]
  {:state (-> state
              (assoc-in [:projector-ui :active-projector] projector-id)
              (assoc-in [:projector-ui :active-virtual-projector] nil)
              (h/show-panel :projectors/inspector))})

(defn- clamp-scan-rate-update
  [updates descriptor]
  (if-let [rate (scan-rate/clamp-to-range descriptor (:scan-rate updates))]
    (assoc updates :scan-rate rate)
    (dissoc updates :scan-rate)))

(defn- clamp-lead-update
  [updates]
  (if-let [lead (fields/clamp-lead-ms (:lead-ms updates))]
    (assoc updates :lead-ms lead)
    (dissoc updates :lead-ms)))

(defn- field-of
  [descriptor k]
  (u/seek #(= k (:key %)) (:fields descriptor)))

(defn- service?
  [descriptor service-id]
  (or (nil? service-id)
      (when-let [spec (field-of descriptor :service-id)]
        (fields/whole-in-range spec service-id))))

(defn- follow-service
  [{:keys [host service-id] :as p}]
  (let [[kind unit] (or (:stable-id p) (rig/stable-id p))]
    (-> (dissoc p :service-name)
        (assoc :stable-id (if (and (= :unit kind) (some? service-id))
                            [:unit unit service-id]
                            [:host host (rig/output-number service-id)])))))

(defn- handle-projectors-update-settings
  [{:keys [projector-id updates state]}]
  (let [descriptor (descriptor-of state (rig/driver-id (get-in state [:projectors projector-id])))
        updates (cond-> (dissoc updates :driver :driver-config :enabled?)
                  (and (contains? updates :host) (not (rig/idn-host? (:host updates))))
                  (dissoc :host)

                  (and (contains? updates :port) (not (fields/whole-in-range fields/port (:port updates))))
                  (dissoc :port)

                  (and (contains? updates :service-id) (not (service? descriptor (:service-id updates))))
                  (dissoc :service-id)

                  (contains? updates :scan-rate)
                  (clamp-scan-rate-update descriptor)

                  (some? (:lead-ms updates))
                  clamp-lead-update)
        with-updates (fn [p]
                       (let [p (merge p updates)]
                         (if (nil? (:lead-ms p)) (dissoc p :lead-ms) p)))
        follow-host (fn [p]
                      (let [[kind _ s] (:stable-id p)]
                        (if (and (contains? updates :host) (= :host kind))
                          (assoc p :stable-id [:host (:host p) s])
                          p)))]
    (if-let [p (get-in state [:projectors projector-id])]
      (let [p' (follow-host (with-updates p))
            p' (if (= (:service-id p) (:service-id p')) p' (follow-service p'))
            result {:state (assoc-in state [:projectors projector-id] p')}]
        (if (apply = (map (juxt :host :port :service-id) [p p']))
          result
          (h/with-checks result [projector-id] nil)))
      {:state state})))

(defn- handle-projectors-check-address
  [{:keys [projector-id state]}]
  (h/with-checks {:state state} [projector-id] nil))

(defn- missing-output
  [{:keys [service-id]} {:keys [state outputs]}]
  (when (and (= :answering state) (seq outputs) (int? service-id) (pos? service-id)
             (not-any? #(= service-id (rig/output-number (:service-id %))) outputs))
    service-id))

(defn- silent-at-stream-on
  [state batch]
  (for [id (:order (rig/rig-inputs (select-keys state [:projectors :rig])))
        :let [{reach-state :state :keys [host] :as reach} (get-in state [:rig-ui :reach id])]
        :when (and (= batch (:batch reach))
                   (or (= :failed reach-state)
                       (and (= :silent reach-state) (not (idn-host/shared-host host reach (ex/known-interfaces state))))))]
    {:laser (rig/projector-name state id) :host host}))

(defn- stream-on-notice
  [state batch]
  (if-let [silent (seq (silent-at-stream-on state batch))]
    (let [id [:check-notice batch]]
      {:state (assoc-in state [:ui :notice] {:id id :text (words/stream-on-text silent) :level :warning})
       :dispatch-later {:event {:event/type :ui/clear-notice :id id} :delay-ms notice/notice-ms}})
    {:state state}))

(defn- streaming-to?
  [state {:keys [host port]}]
  (and (get-in state [:backend :streaming :running?])
       (some #(and (rig/idn? %) (rig/enabled? %) (= [host port] ((juxt :host :port) %)))
             (vals (:projectors state)))))

(defn- handle-projectors-check-result
  [{:keys [projector-id check-id reach os networks state] :as event}]
  (let [current (get-in state [:rig-ui :reach projector-id])
        p (get-in state [:projectors projector-id])]
    (if (and p (some? check-id) (= check-id (:check-id current)))
      (let [missing (missing-output p reach)
            reach (cond-> (merge (select-keys current [:check-id :batch :host :port]) reach
                                 {:at-ms (timing/current-time-ms event) :os os :networks networks})
                    (and (get-in reach [:status :occupied]) (streaming-to? state p)) (assoc-in [:status :occupied] :streaming)
                    missing (assoc :missing-output missing))
            new-state (assoc-in state [:rig-ui :reach projector-id] reach)]
        (if (and (:batch reach) (#{:silent :failed} (:state reach)) (get-in state [:backend :streaming :running?]))
          (stream-on-notice new-state (:batch reach))
          {:state new-state}))
      {})))

(defn- handle-projectors-update-driver-config
  [{:keys [projector-id key value state]}]
  (let [p (get-in state [:projectors projector-id])
        spec (field-of (descriptor-of state (rig/driver-id p)) key)
        {:keys [ok] :as result} (when (and p spec) (driver/coerce-field spec value))
        stored (:driver-config p)
        config (driver/stored-config p)
        new-config (if (some? ok) (assoc config key ok) (dissoc config key))]
    (cond
      (or (nil? result) (contains? result :error))
      {:state state}

      (and (rig/idn? p) (= ok (get p key)))
      {:state state}

      (rig/idn? p)
      (handle-projectors-update-settings {:projector-id projector-id
                                          :updates {key (cond-> ok (= :service-id key) typed-service)}
                                          :state state})

      (or (not= config new-config) (and (some? stored) (not (map? stored))))
      {:state (assoc-in state [:projectors projector-id :driver-config] new-config)}

      :else
      {:state state})))

(defn- handle-projectors-set-enabled
  [{:keys [projector-id enabled? review-id state] :as event}]
  (cond
    (or (some? review-id) (true? enabled?)) (handle-turn-on event)

    (and (false? enabled?)
         (contains? (:projectors state) projector-id)
         (not (false? (get-in state [:projectors projector-id :enabled?]))))
    {:state (assoc-in state [:projectors projector-id :enabled?] false)}

    :else {:state state}))

(defn- handle-projectors-accept-whole-range
  [{:keys [projector-id state]}]
  (if (and (contains? (:projectors state) projector-id)
           (not (rig/zone-set? (get-in state [:projectors projector-id]))))
    {:state (assoc-in state [:projectors projector-id :safety] safety/default-safety)}
    {:state state}))

(defn- handle-projectors-set-exclude-from-all
  [{:keys [projector-id exclude? state]}]
  (if (and (contains? (:projectors state) projector-id)
           (boolean? exclude?)
           (not= exclude? (boolean (get-in state [:projectors projector-id :exclude-from-all?]))))
    {:state (assoc-in state [:projectors projector-id :exclude-from-all?] exclude?)}
    {:state state}))

(defn- handle-projectors-set-tag
  [{:keys [projector-id tag on? state]}]
  (let [p (get-in state [:projectors projector-id])
        group (rig/tag-groups tag)
        settled? #(and (= on? (contains? (set (:tags p)) tag))
                       (or (nil? group) (= on? (boolean (some #{group} (:zone-groups p))))))]
    (if (and p (keyword? tag) (boolean? on?) (not (settled?)))
      {:state (assoc-in state [:projectors projector-id] (rig/with-switch p tag on?))}
      {:state state})))

(defn- fit-value?
  [key value]
  (case key
    (:reduce-points? :dim?) (boolean? value)
    (:min-fps :point-floor :dim-floor) (some? (cue-timing/finite value))
    false))

(defn- handle-projectors-set-fit
  [{:keys [projector-id key value state]}]
  (let [current (fit-guard/settings (get-in state [:projectors projector-id :fit]))
        fit (when (and (contains? (:projectors state) projector-id) (fit-value? key value))
              (fit-guard/settings (assoc current key value)))]
    (if (and fit (not= fit current))
      {:state (assoc-in state [:projectors projector-id :fit] fit)}
      {:state state})))

(defn- toggled-membership
  [output group-id]
  (let [in? (boolean (some #{group-id} (:zone-groups output)))]
    (if-let [tag (rig/group-tag group-id)]
      (rig/with-switch output tag (not in?))
      (update output :zone-groups #(if in? (u/removev #{group-id} %) (conj (vec %) group-id))))))

(defn- handle-projectors-toggle-zone-group
  [{:keys [projector-id zone-group-id state]}]
  (if (or (rig/derived-ref? zone-group-id) (not (contains? (:projectors state) projector-id)))
    {:state state}
    {:state (update-in state [:projectors projector-id] toggled-membership zone-group-id)}))

(defn- handle-vp-toggle-zone-group
  [{:keys [vp-id zone-group-id state]}]
  (if (or (rig/derived-ref? zone-group-id) (not (contains? (:virtual-projectors state) vp-id)))
    {:state state}
    {:state (update-in state [:virtual-projectors vp-id] toggled-membership zone-group-id)}))

(defn- handle-projectors-add-effect
  [{:keys [projector-id effect state]}]
  (let [effect-with-fields (chains/ensure-item-fields effect)]
    {:state (cond-> state
              (contains? (:projectors state) projector-id)
              (update-in [:chains :projector-effects projector-id :items] conj effect-with-fields))}))

(defn- handle-projectors-request-remove
  [{:keys [projector-id state]}]
  (if-not (contains? (:projectors state) projector-id)
    {:state state}
    (let [pin (rig/laser-ref projector-id)
          [cues cells shows] (zone-groups/ref-users state pin)
          pinned (zone-groups/pinned-text (count cues) (count cells) (count shows))]
      {:state (assoc-in state [:ui :dialogs :confirm]
                        (cond-> {:open? true
                                 :title (str "Remove " (rig/projector-name state projector-id) "?")
                                 :message (str "Its safety zone, blocked areas and calibration go too; Undo brings them back. "
                                               "If it's still on the network, the next scan finds it again, turned off."
                                               (when pinned (str " " pinned)))
                                 :confirm-label "Remove"
                                 :danger? true
                                 :confirm-event {:event/type :projectors/remove :projector-id projector-id}}
                          (seq cues) (assoc :details (zone-groups/cue-list-text state cues))
                          pinned (assoc :choice (zone-groups/retarget-choice state pin)
                                        :choice-value :keep)))})))

(defn- drop-discovered-output
  [devices {:keys [host service-id stable-id] :as p}]
  (let [[kind driver key output-id] stable-id]
    (mapv (fn [device]
            (cond
              (and (rig/idn? p) (rig/idn? device) (= host (:address device)))
              (update device :services (fn [services] (filterv #(not= (rig/output-number service-id) (rig/output-number (:service-id %))) services)))

              (and (= :device kind) (= driver (:driver device)) (= key (:device-key device)))
              (update device :outputs (fn [outputs] (filterv #(not= output-id (:output-id %)) outputs)))

              :else device))
          devices)))

(defn- handle-projectors-remove
  [{:keys [projector-id state] :as event}]
  (if-let [p (get-in state [:projectors projector-id])]
    (let [pin (rig/laser-ref projector-id)
          owners (apply phrases/owners-text (map count (zone-groups/ref-users state pin)))
          target (zone-groups/retarget-value state pin event)
          removed (-> state
                      (cond-> (not= :keep target) (refs/replace-refs {pin target}))
                      (update :projectors dissoc projector-id)
                      (update-in [:chains :projector-effects] dissoc projector-id)
                      (update-in [:ui :projector-effect-ui-state] dissoc projector-id)
                      (update :list-ui dissoc (chain-paths/laser-list projector-id))
                      (update :virtual-projectors (fnil u/remove-vals {}) #(= projector-id (:parent-projector-id %)))
                      (update-in [:rig :order] #(u/removev #{projector-id} %))
                      (update-in [:rig-ui :reach] dissoc projector-id)
                      (h/prune-projector-ui)
                      (update-in [:projector-ui :discovered-devices] drop-discovered-output p))]
      (if owners
        (notice/show-notice removed
                       (str "Removed " (rig/projector-name state projector-id) " · "
                            (zone-groups/replaced-text state owners target))
                       :info)
        {:state removed}))
    {:state state}))

(defn- show-playing? [state]
  (boolean (and (get-in state [:playback :playing?])
                (seq (get-in state [:playback :active-cues])))))

(defn- handle-projectors-identify
  [{:keys [projector-id confirmed? state] :as event}]
  (cond
    (or (ex/estop? state) (not (guard/outputting? state projector-id))) {:state state}

    (and (show-playing? state) (not confirmed?))
    {:state (guard/ask state {:title (str "Identify " (rig/projector-name state projector-id) "?")
                              :message "It shows the test pattern for 3 seconds instead of the show."
                              :confirm-label "Identify"
                              :event event})}

    :else
    (let [until (+ (timing/current-time-ms event) test-pattern/identify-ms)]
      {:state (-> state
                  (assoc-in [:projector-ui :identify projector-id] until)
                  (update-in [:rig-ui :looked-at] (fnil conj #{}) projector-id))
       :dispatch-later {:event {:event/type :projectors/identify-ended :projector-id projector-id :until until}
                        :delay-ms test-pattern/identify-ms}})))

(defn- handle-projectors-identify-ended
  [{:keys [projector-id until state]}]
  (if (= until (get-in state [:projector-ui :identify projector-id]))
    {:state (update-in state [:projector-ui :identify] dissoc projector-id)}
    {:state state}))

(defn- write-zone
  [state projector-id zone message intent]
  (let [old (get-in state [:projectors projector-id :safety])
        new (safety/readable zone)]
    (cond
      (nil? new) {:state state}

      (and intent (guard/outputting? state projector-id) (safety/widens? old new))
      (if (guard/asking? state)
        {:state state}
        {:state (guard/ask-review state {:message message :intent intent})})

      :else {:state (assoc-in state [:projectors projector-id :safety] new)})))

(defn- live-message [state projector-id]
  (str (rig/projector-name state projector-id) " is on. Light can reach places it couldn't before."))

(def ^:private reviewed-keys
  [:event/type :projector-id :path :value :coordinates :index :row-version])

(defn- question-message
  [state {:keys [event/type projector-id index]}]
  (if (= :projectors/remove-blocked-area type)
    (str (rig/projector-name state projector-id) " is on. Light can reach Blocked " (inc index) " again.")
    (live-message state projector-id)))

(defn- handle-reviewed-zone-edit
  [{:keys [state review-id] :as event}]
  (if (some? review-id)
    (if-let [{:keys [intent closed stale?]} (guard/review-answer state event)]
      (let [{:keys [projector-id after same?] :as proposal}
            (when-not stale? (guard/zone-edit-proposal closed intent))]
        (cond
          stale? (notice/show-notice closed guard/zone-changed-text :warning)
          (and proposal (not same?)) (write-zone closed projector-id after nil nil)
          :else {:state closed}))
      {:state state})
    (let [intent (select-keys event reviewed-keys)
          {:keys [projector-id after same?] :as proposal} (guard/zone-edit-proposal state intent)]
      (if (and proposal (not same?))
        (write-zone state projector-id after (question-message state intent) intent)
        {:state state}))))

(def ^:const max-blocked-areas 8)

(defn- handle-projectors-add-blocked-area
  [{:keys [projector-id state]}]
  (let [zone (safety/readable (get-in state [:projectors projector-id :safety]))]
    (if (or (not (contains? (:projectors state) projector-id))
            (nil? zone)
            (>= (count (:blocked zone)) max-blocked-areas))
      {:state state}
      (let [[x0 y0 x1 y1] (:limit zone)
            cx (/ (+ x0 x1) 2.0) cy (/ (+ y0 y1) 2.0)
            area [(max x0 (- cx 0.2)) (max y0 (- cy 0.1)) (min x1 (+ cx 0.2)) (min y1 (+ cy 0.1))]]
        {:state (assoc-in state [:projectors projector-id :safety] (update zone :blocked conj area))}))))

(defn- copy-changes
  [state after]
  (select-keys (guard/light-changes state after) [:growing :audience-growing]))

(defn- copy-message
  [state {:keys [growing audience-growing]}]
  (let [names #(guard/names-text (map (fn [id] (rig/projector-name state id)) %))]
    (if (empty? audience-growing)
      "They are on. Light can reach places it couldn't before."
      (str (when (seq growing) (str (names growing) (if (= 1 (count growing)) " is on. " " are on. ")))
           (names audience-growing) (if (= 1 (count audience-growing)) " scans" " scan")
           " the audience. Light can reach places it couldn't before."))))

(defn- handle-projectors-copy-safety
  [{:keys [review-id state] :as event}]
  (if (some? review-id)
    (if-let [{:keys [intent closed stale? zones]} (guard/review-answer state event)]
      (let [after (:after (guard/copy-proposal closed intent))]
        (if (and after (not stale?) (= zones (guard/light-zones after (copy-changes closed after))))
          {:state after}
          (notice/show-notice closed guard/zone-changed-text :warning)))
      {:state state})
    (let [intent (select-keys event [:event/type :from :to :mirror?])
          after (when (rig/zone-set? (get-in state [:projectors (:from event)]))
                  (:after (guard/copy-proposal state intent)))
          changes (when after (copy-changes state after))
          grown (sort-by str (mapcat val changes))]
      (cond
        (nil? after) {:state state}
        (empty? grown) {:state after}
        (guard/asking? state) {:state state}
        :else {:state (guard/ask-review state {:title (str "Allow light in a larger area on "
                                                           (guard/names-text (map #(rig/projector-name state %) grown))
                                                           "?")
                                               :message (copy-message state changes)
                                               :intent intent
                                               :zones (guard/light-zones after changes)})}))))

(defn- handle-projectors-toggle-calibration
  [{:keys [projector-id state]}]
  (let [current (get-in state [:projector-ui :calibrating-projector-id])]
    (cond
      (or (= current projector-id) (ex/estop? state)) {:state (assoc-in state [:projector-ui :calibrating-projector-id] nil)}
      (contains? (:projectors state) projector-id)
      {:state (cond-> (assoc-in state [:projector-ui :calibrating-projector-id] projector-id)
                (guard/outputting? state projector-id) (update-in [:rig-ui :looked-at] (fnil conj #{}) projector-id))}
      :else {:state state})))

(defn- handle-projectors-set-calibration-brightness
  [{:keys [brightness state]}]
  {:state (assoc-in state [:projector-ui :calibration-brightness]
                    (test-pattern/clamp-brightness brightness))})

(defn- handle-projectors-set-calibration-warp-grid
  [{:keys [projector-id effect-id enabled? state]}]
  (cond
    (not (contains? (:projectors state) projector-id))
    {:state state}

    (and (true? enabled?) (some? effect-id))
    {:state (assoc-in state [:projector-ui :calibration-warp-grid projector-id] effect-id)}

    (and (false? enabled?)
         (= effect-id (get-in state [:projector-ui :calibration-warp-grid projector-id])))
    {:state (update-in state [:projector-ui :calibration-warp-grid] dissoc projector-id)}

    :else
    {:state state}))

(defn handle
  "Dispatch projector events to their handlers.
   
   Accepts events with :event/type in the :projectors/* namespace."
  [{:keys [event/type] :as event}]
  (case type
    :projectors/scan-network (handle-projectors-scan-network event)
    :projectors/scan-complete (handle-projectors-scan-complete event)
    :projectors/scan-failed (handle-projectors-scan-failed event)
    
    :projectors/enable-all-by-ip (handle-turn-on event)
    :projectors/enable-device (handle-projectors-enable-device event)
    :projectors/add-manual (handle-projectors-add-manual event)
    :projectors/submit-manual-form (handle-projectors-submit-manual-form event)
    :projectors/set-manual-driver (handle-projectors-set-manual-driver event)
    :projectors/set-manual-field (handle-projectors-set-manual-field event)
    
    :projectors/select-projector (handle-projectors-select-projector event)
    :projectors/update-settings (handle-projectors-update-settings event)
    :projectors/update-driver-config (handle-projectors-update-driver-config event)
    :projectors/check-address (handle-projectors-check-address event)
    :projectors/check-result (handle-projectors-check-result event)
    
    :projectors/toggle-zone-group (handle-projectors-toggle-zone-group event)
    
    :projectors/vp-toggle-zone-group (handle-vp-toggle-zone-group event)
    
    :projectors/add-effect (handle-projectors-add-effect event)
    :projectors/request-remove (handle-projectors-request-remove event)
    :projectors/remove (handle-projectors-remove event)
    :projectors/identify (handle-projectors-identify event)
    :projectors/identify-ended (handle-projectors-identify-ended event)
    (:projectors/set-safety-coordinate :projectors/drag-safety :projectors/reset-safety
     :projectors/remove-blocked-area) (handle-reviewed-zone-edit event)
    :projectors/add-blocked-area (handle-projectors-add-blocked-area event)
    :projectors/copy-safety (handle-projectors-copy-safety event)
    
    :projectors/toggle-calibration (handle-projectors-toggle-calibration event)
    :projectors/set-calibration-brightness (handle-projectors-set-calibration-brightness event)
    :projectors/set-calibration-warp-grid (handle-projectors-set-calibration-warp-grid event)
    
    :projectors/set-enabled (handle-projectors-set-enabled event)
    :projectors/accept-whole-range (handle-projectors-accept-whole-range event)
    :projectors/set-exclude-from-all (handle-projectors-set-exclude-from-all event)
    :projectors/set-tag (handle-projectors-set-tag event)
    
    :projectors/set-fit (handle-projectors-set-fit event)
    {}))
