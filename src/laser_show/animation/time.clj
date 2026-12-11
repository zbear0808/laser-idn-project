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
  [^double min-val ^double max-val ^double phase waveform]
  (let [p (u/fmod phase 1.0)
        t (case waveform
            :sine (* 0.5 (+ 1.0 (Math/cos (* p 2.0 Math/PI))))
            :triangle (let [q (u/fmod (+ p 0.5) 1.0)]
                        (* 0.5 (+ 1.0 (if (< q 0.5) (- (* 4.0 q) 1.0) (- 3.0 (* 4.0 q))))))
            :sawtooth (- 1.0 (u/fmod p 1.0)))]
    (+ min-val (* t (- max-val min-val)))))

(defn period->frequency
  "Convert period (beats per cycle) to frequency (cycles per beat).
   Period of 0 is treated as infinite frequency (returns a large number)."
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
  "Progress (0.0 to 1.0) of a once-mode modulator that lasts duration
   (time-unit :beats or :seconds): its elapsed time in context over duration.
   Beats are counted as beats, so a tempo change doesn't move a beats-unit
   modulator. A duration of 0 or less is done (1.0)."
  ^double [context duration time-unit]
  (let [duration' (double duration)]
    (if (pos? duration')
      (Math/clamp (/ (elapsed context time-unit) duration') 0.0 1.0)
      1.0)))

(defn calculate-once-mode-phase-data
  "Calculate phase data for once-mode modulators with rich metadata.
   
   Parameters:
   - config: Map with :period, :phase, :once-periods, :time-unit
   - context: Modulation context with the cue's accumulators (see elapsed)
   
   Returns map with:
   - :final-phase - the phase value to use for oscillation (0.0-1.0)
   - :total-phase - raw total phase progression (can exceed 1.0)
   - :done? - true if animation has completed all cycles
   - :num-cycles - number of cycles to complete
   - :phase - the phase offset parameter"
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
  "Remaining fraction (1.0 -> 0.0) of a decay at progress p in [0, 1]: the
   Decay modulator's curve and the Envelope's release.
   - :linear - constant rate
   - :exp    - fast start, long tail (normalised to reach 0 at p = 1)
   - :log    - slow start, fast finish (mirror of :exp)
   - :ease-in-out - slow start and slow finish, fastest at p = 0.5"
  ^double [curve ^double p]
  (let [k decay-curve-k
        e-k (Math/exp (- k))]
    (case curve
      :exp (/ (- (Math/exp (- (* k p))) e-k) (- 1.0 e-k))
      :log (- 1.0 (/ (- (Math/exp (* k p)) 1.0) (- (Math/exp k) 1.0)))
      :ease-in-out (- 1.0 (* p p (- 3.0 (* 2.0 p))))
      (- 1.0 p))))

(set! *warn-on-reflection* false)
(set! *unchecked-math* false)
