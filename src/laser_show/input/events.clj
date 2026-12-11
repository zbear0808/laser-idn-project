(ns laser-show.input.events
  "Unified input event system for MIDI, OSC, and Keyboard inputs.
   All input sources produce standardized events that can be routed
   to handlers throughout the application."
  (:require [laser-show.animation.types :as t]))

(defn control-change
  "A control change event (knob/fader movement) from source (:midi, :osc,
   :keyboard): channel 0-15 for MIDI, any for others; value 0.0-1.0."
  [source channel control value]
  {:type :control-change
   :source source
   :channel channel
   :control control
   :value (t/clamp-unit (double value))
   :timestamp (System/currentTimeMillis)})

(defn note-on
  "A note-on event (pad/key press): note 0-127 for MIDI, velocity 0.0-1.0."
  [source channel note velocity]
  {:type :note-on
   :source source
   :channel channel
   :note note
   :velocity (t/clamp-unit (double velocity))
   :timestamp (System/currentTimeMillis)})

(defn note-off
  "A note-off event (pad/key release)."
  [source channel note]
  {:type :note-off
   :source source
   :channel channel
   :note note
   :velocity 0.0
   :timestamp (System/currentTimeMillis)})

(defn trigger
  "A trigger event (button/key press): id a keyword like :play or :cue-1,
   state :pressed or :released."
  [source id state]
  {:type (if (= state :released) :trigger-release :trigger)
   :source source
   :id id
   :state state
   :timestamp (System/currentTimeMillis)})

(defn program-change
  "A program change event."
  [source channel program]
  {:type :program-change
   :source source
   :channel channel
   :program program
   :timestamp (System/currentTimeMillis)})

(defn control-change?
  [event]
  (= (:type event) :control-change))

(defn note-on?
  [event]
  (= (:type event) :note-on))

(defn note-off?
  [event]
  (= (:type event) :note-off))

(defn trigger?
  "Returns true if event is a trigger (pressed)."
  [event]
  (= (:type event) :trigger))

(defn trigger-release?
  [event]
  (= (:type event) :trigger-release))

(defn midi-to-normalized
  "Converts MIDI value (0-127) to normalized (0.0-1.0)."
  [midi-value]
  (/ (double midi-value) 127.0))
