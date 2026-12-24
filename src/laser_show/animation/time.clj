(ns laser-show.animation.time
  "Time utilities for BPM-synchronized effects: waveforms, phase
   calculations and time-based computations.
   
   Also provides context-aware beat extraction and modulator phase calculation
   utilities used by the modulator evaluation system." 
  (:require
    [laser-show.common.util :as u]))

(set! *warn-on-reflection* true)
(set! *unchecked-math* :warn-on-boxed)

(defn oscillate
  "A value from min-val to max-val at phase (cycles; only its fraction
   counts) on waveform :sine, :triangle or :sawtooth. Each is at its peak,
   max-val, at phase 0: the sine is a cosine, and the sawtooth ramps down."
  ^double [^double min-val ^double max-val ^double phase waveform]
  (let [p (u/fmod phase 1.0)
        t (case waveform
            :sine (* 0.5 (+ 1.0 (Math/cos (* p 2.0 Math/PI))))
            :triangle (let [q (u/fmod (+ p 0.5) 1.0)]
                        (* 0.5 (+ 1.0 (if (< q 0.5) (- (* 4.0 q) 1.0) (- 3.0 (* 4.0 q))))))
            :sawtooth (- 1.0 (u/fmod p 1.0)))]
    (+ min-val (* t (- max-val min-val)))))

(defn- period->frequency
  ^double [^double period]
  (if (zero? period)
    1000000.0
    (/ 1.0 period)))

(defn get-beats-from-context
  "The context's beats, with the phase correction for looping
   (:effective-beats)."
  ^double [context]
  (double (:effective-beats context)))

(defn get-seconds-from-context
  "The context's elapsed real time in seconds, since the cue started or the
   clock did (:accumulated-ms)."
  ^double [context]
  (/ (double (:accumulated-ms context)) 1000.0))

(defn get-loop-time-from-context
  "Get the loop-mode time base in the given unit: beats (effective-beats, BPM
   synced) for :beats, real seconds for :seconds."
  ^double [context time-unit]
  (if (= time-unit :seconds)
    (get-seconds-from-context context)
    (get-beats-from-context context)))

(defn elapsed
  "Time since the cue started (since the clip started, in a clip's context),
   in time-unit: seconds from :accumulated-ms, otherwise beats from
   :accumulated-beats, the raw count without the phase glide."
  ^double [{:keys [accumulated-beats accumulated-ms]} time-unit]
  (if (= time-unit :seconds)
    (/ (double accumulated-ms) 1000.0)
    (double accumulated-beats)))

(defn calculate-once-progress
  "Progress 0..1 of a once-mode modulator lasting duration in time-unit (:beats
   or :seconds) in context; a tempo change doesn't move beats. 1.0 for 0 or less."
  ^double [context duration time-unit]
  (let [duration' (double duration)]
    (if (pos? duration')
      (Math/clamp (/ (elapsed context time-unit) duration') 0.0 1.0)
      1.0)))

(defn calculate-once-mode-phase-data
  "{:final-phase :total-phase :done? :num-cycles :phase} of a once-mode
   modulator config (:period :phase :once-periods :time-unit) in context."
  [{:keys [period phase once-periods time-unit]} context]
  (let [num-cycles (double once-periods)
        total-duration (* (double period) num-cycles)
        progress (calculate-once-progress context total-duration time-unit)
        phase (double phase)
        total-phase (+ (* progress num-cycles) phase)
        cycle-phase (u/fmod total-phase 1.0)
        done? (>= progress 1.0)
        final-phase (if done?
                      (u/fmod (+ num-cycles phase) 1.0)
                      cycle-phase)]
    (u/->map final-phase total-phase done? num-cycles phase)))

(defn calculate-loop-phase
  "Phase of a looping modulator: the loop time base in time-unit (effective
   beats, which follow tap-tempo resyncs, or real seconds) times the
   frequency (1 / period), plus the phase parameter."
  ^double [context period phase-param time-unit]
  (+ (* (get-loop-time-from-context context time-unit)
        (period->frequency (double period)))
     (double phase-param)))

(def ^:private ^:const decay-curve-k 5.0)

(defn decay-curve-factor
  "The remaining fraction (1 to 0) of a decay at progress p in 0..1 along
   curve :linear, :exp, :log or :ease-in-out."
  ^double [curve ^double p]
  (let [k decay-curve-k
        e-k (Math/exp (- k))]
    (case curve
      :exp (/ (- (Math/exp (- (* k p))) e-k) (- 1.0 e-k))
      :log (- 1.0 (/ (- (Math/exp (* k p)) 1.0) (- (Math/exp k) 1.0)))
      :ease-in-out (- 1.0 (* p p (- 3.0 (* 2.0 p))))
      (- 1.0 p))))
