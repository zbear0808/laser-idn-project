(ns laser-show.input.status
  "Where app state keeps MIDI's and OSC's status, as plain data: the switch,
   the inputs and the server the device worker reports
   ([:backend :input :midi], [:backend :input :osc]). Pure, so views and
   subscriptions read it without loading the device code: the devices are
   input.midi's, input.osc's and input.devices'.")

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
