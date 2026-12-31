(ns laser-show.input.status
  "The input settings and the devices' status in app state, as plain data: [:config] holds
   what the operator chose (clean-settings keeps a bad saved value out), [:backend :input] what
   the devices report. Pure, so views and subs read both without the device code."
  (:require [laser-show.animation.cue-timing :as cue-timing]))

(defn midi-path
  "Where MIDI's status is in app state, or one of its keys."
  [& keys]
  (into [:backend :input :midi] keys))

(defn osc-path
  "Where OSC's status is in app state, or one of its keys."
  [& keys]
  (into [:backend :input :osc] keys))

(defn midi-state
  "MIDI as its handlers and its card read it: what the worker reports, with
   the settings' :enabled? and :channel-filter."
  [state]
  (merge (get-in state (midi-path))
         (select-keys (get-in state [:config :midi]) [:enabled? :channel-filter])))

(defn osc-state
  "OSC as its handler and its card read it: what the worker reports, with
   the settings' :enabled?, :port and :address-mappings."
  [state]
  (merge (get-in state (osc-path))
         (select-keys (get-in state [:config :osc]) [:enabled? :port :address-mappings])))

(defn midi-enabled?
  "Is MIDI input on in midi-state's map? On until a switch says otherwise."
  [midi-state]
  (:enabled? midi-state true))

(defn saved-midi-inputs
  "The names in saved, [:config :midi :devices], as a set: the inputs to
   keep connected. Empty when it isn't a list of names."
  [saved]
  (if (and (coll? saved) (every? string? saved)) (set saved) #{}))

(def ^:private max-ltc-channel 63)

(defn ltc-channel
  "The audio channel (0-based) saved at [:config :timecode :ltc :channel]:
   a whole number 0-63, else 0. The one reader of it: the timecode
   handlers, the device worker and the Settings card use it."
  [saved]
  (if (and (int? saved) (<= 0 (long saved) max-ltc-channel)) saved 0))

(defn saved-ltc-line
  "The LTC line a show's [:config :timecode] names, {:device :channel}
   (ltc-channel), or nil when it names no input."
  [timecode-config]
  (let [{:keys [device channel]} (:ltc timecode-config)]
    (when (string? device)
      {:device device :channel (ltc-channel channel)})))

(defn missing-midi-inputs
  "The saved MIDI inputs that aren't connected, a set: empty until the
   inputs have been listed once."
  [state]
  (let [{:keys [available-devices connected-devices]} (get-in state (midi-path))]
    (if (nil? available-devices)
      #{}
      (into #{} (remove (set connected-devices)) (saved-midi-inputs (get-in state [:config :midi :devices]))))))

(defn with-ltc-line
  "state with what the device worker says of the LTC line: :open, the
   {:device :channel} it reads or nil, and :error."
  [state {:keys [device channel error]}]
  (update-in state [:backend :input :ltc] assoc
             :open (when device {:device device :channel channel})
             :error error))

(def timecode-offset-range
  "[:config :timecode :offset-ms]: its range and default, in ms (+ runs a
   show earlier)."
  {:lo -500 :hi 500 :default 0})

(def timecode-freewheel-range
  "[:config :timecode :freewheel-ms]: its range and default, in ms."
  {:lo 500 :hi 5000 :default 500})

(def link-latency-range
  "[:config :link :latency-ms]: its range and default, in ms (+ runs the
   aligned beats ahead of Link)."
  {:lo -500 :hi 500 :default 0})

(defn link-latency
  "Link's latency in whole ms from x, saved or typed: clamped to
   link-latency-range, its default when x isn't a finite number."
  [x]
  (let [{:keys [lo hi default]} link-latency-range]
    (int (cue-timing/finite-in x lo hi default))))

(defn input-choice?
  "Is x a saved choice of one input, a name, or nil for any?"
  [x]
  (or (nil? x) (string? x)))

(defn port?
  "Is port one OSC can listen on?"
  [port]
  (and (int? port) (<= 1 port 65535)))

(defn wanted-devices
  "What config ([:config]) says should be open: {:midi #{input name} :osc
   port or nil :ltc {:device :channel} or nil}."
  [{:keys [midi osc timecode]}]
  {:midi (saved-midi-inputs (:devices midi))
   :osc (when (and (true? (:enabled? osc)) (port? (:port osc))) (:port osc))
   :ltc (when (= :ltc (:source timecode)) (saved-ltc-line timecode))})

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

(defn- channel-filter?
  [saved]
  (or (nil? saved) (and (coll? saved) (every? channel? saved))))

(def ^:private switches
  [[:midi :enabled?] [:osc :enabled?] [:gamepad :enabled?] [:keyboard :enabled?]
   [:link :auto-connect?] [:link :beat-sync?]])

(def ^:private setting-maps [:midi :osc :gamepad :keyboard :link :djlink :timecode])

(def ^:private tempo-sources #{:manual :link :midi-clock})

(defn clean-settings
  "config ([:config]) with each input setting Settings couldn't have made at its value in
   defaults, a key defaults doesn't have and an OSC mapping that isn't one dropped, and Link's
   latency in its range."
  [config defaults]
  (let [checked (fn [config path valid?]
                  (cond-> config
                    (not (valid? (get-in config path))) (assoc-in path (get-in defaults path))))]
    (-> (reduce #(update %1 %2 select-keys (keys (get defaults %2))) config setting-maps)
        (as-> known (reduce #(checked %1 %2 boolean?) known switches))
        (checked [:tempo-source] tempo-sources)
        (update-in [:midi :devices] saved-midi-inputs)
        (checked [:midi :channel-filter] channel-filter?)
        (update-in [:midi :channel-filter] #(some-> % set))
        (checked [:osc :port] port?)
        (checked [:osc :address-mappings] map?)
        (update-in [:osc :address-mappings] #(into {} (filter mapping?) %))
        (update-in [:link :latency-ms] link-latency))))
