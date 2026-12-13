(ns laser-show.input.status
  "Where app state keeps MIDI's and OSC's status, as plain data: the switch,
   the inputs and the server the device worker reports
   ([:backend :input :midi], [:backend :input :osc]). Pure, so views and
   subscriptions read it without loading the device code: the devices are
   input.midi's, input.osc's and input.devices'. Also the one reader of
   the saved LTC line (saved-ltc-line).")

(defn midi-path
  "Where MIDI's status is in app state, or one of its keys."
  [& keys]
  (into [:backend :input :midi] keys))

(defn osc-path
  "Where OSC's status is in app state, or one of its keys."
  [& keys]
  (into [:backend :input :osc] keys))

(defn midi-enabled?
  "Is MIDI input on in midi-state, the map at (midi-path)? On until a
   switch says otherwise."
  [midi-state]
  (:enabled? midi-state true))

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

(def timecode-offset-range
  "[:config :timecode :offset-ms]: its range and default, in ms (+ runs a
   show earlier)."
  {:lo -500 :hi 500 :default 0})

(def timecode-freewheel-range
  "[:config :timecode :freewheel-ms]: its range and default, in ms."
  {:lo 500 :hi 5000 :default 500})

(defn input-choice?
  "Is x a saved choice of one input, a name, or nil for any?"
  [x]
  (or (nil? x) (string? x)))
