(ns laser-show.input.status
  "MIDI's and OSC's status in app state as plain data ([:backend :input
   :midi], [:backend :input :osc]); pure, so views and subs read it without
   the device code. Also the one reader of the saved LTC line and of Link's
   latency."
  (:require [laser-show.animation.cue-timing :as cue-timing]))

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

(defn saved-midi-inputs
  "The names in saved, [:config :midi :devices], as a set: the inputs to
   connect at start. Empty when it isn't a list of names."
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
