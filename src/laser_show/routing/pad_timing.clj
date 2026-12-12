(ns laser-show.routing.pad-timing
  "When a live pad press lands: at once within window-s after a beat, else
   on the next beat, or bar (switch-at, schedule-slot). The map pads and the
   pattern pads share it, and the show clock reads a waiting switch's due?.
   Pure."
  (:require [laser-show.animation.cue-timing :as cue-timing]))

(defn due?
  "Has a switch pending at at-beat come, at the global beats?"
  [at-beat beats]
  (>= (+ (double beats) 1e-9) (double at-beat)))

(def window-s
  "A press this close after a beat counts from that beat: at once."
  0.05)

(def ^:private max-input-age-ms
  250.0)

(defn switch-at
  "The global beat a press at beats lands on, or nil for at once: within
   window-s after a beat (or a bar, bar?) it is that one, now; otherwise the
   next one. With no clock (clock? false: the clock thread off, or the
   transport stopped), no tempo (bpm not a finite positive number) or no
   beats (not a finite number), at once. The pads' callers pass ex/bpm,
   which is always positive, so no tempo comes only from a caller that
   passes its own bpm."
  [{:keys [beats bpm bar? clock?]}]
  (let [bpm (cue-timing/tempo bpm)
        beats (cue-timing/finite beats)]
    (when (and clock? bpm beats)
      (let [unit (double (if bar? cue-timing/beats-per-bar 1))
            t (/ (double beats) unit)
            window (/ (* window-s (double bpm)) 60.0 unit)
            fraction (- t (Math/floor t))]
        (when (> fraction window)
          (* unit (Math/ceil t)))))))

(defn press-beats
  "The beats a press counts from: clock's :beats, backed off to its
   :input-time (a learned key's, on clock's :now-ms wall clock) by bpm, at
   most 250 ms and never ahead. A pad press has none: now."
  [{:keys [beats now-ms input-time]} bpm]
  (let [beats (double (or beats 0.0))]
    (if (and (number? input-time) (number? now-ms) (number? bpm))
      (let [age (Math/clamp (- (double now-ms) (double input-time)) 0.0 (double max-input-age-ms))]
        (- beats (/ (* (double bpm) age) 60000.0)))
      beats)))

(defn- clock-on?
  [clock]
  (boolean (and (:running? clock) (:playing? clock))))

(defn schedule-slot
  "The rule for when a live switch lands (spec §9, 06 §8.4), the map pads'
   and the pattern pads' alike (zones plan Z5): a press of value (Shift or
   the pad's setting: bar?) on slot {:active (the value in use) :pending (a
   switch waiting, {:id k value :at-beat :bar?}, or nil) :key k (what the
   waiting switch names its value by: :map, :style)}, at clock {:beats (the
   global beats) :running? (the clock thread's) :playing? (the transport's)
   :bpm :now-ms :input-time :id}. A waiting switch already due lands first;
   then pressing the value in use cancels a waiting one; otherwise the press
   lands at once (switch-at nil: no clock, or no tempo from a caller that
   passes its own :bpm; or a beat already reached) or waits, replacing any other, named by :id (a new uuid
   without). nil is a value like any other. Returns {:active :pending
   :landed [v …]}: the slot after the press, and what landed, in order."
  [{:keys [active pending key]} value bar? clock]
  (let [now (double (or (:beats clock) 0.0))
        due-first? (boolean (and pending (due? (:at-beat pending) now)))
        landed (if due-first? [(get pending key)] [])
        active (if due-first? (get pending key) active)]
    (if (= value active)
      {:active active :pending nil :landed landed}
      (let [bpm (:bpm clock)
            at (switch-at {:beats (press-beats clock bpm) :bpm bpm :bar? bar? :clock? (clock-on? clock)})]
        (if (or (nil? at) (due? at now))
          {:active value :pending nil :landed (conj landed value)}
          {:active active
           :pending {:id (or (:id clock) (random-uuid)) key value :at-beat at :bar? (boolean bar?)}
           :landed landed})))))
