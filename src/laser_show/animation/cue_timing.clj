(ns laser-show.animation.cue-timing
  "Timing for each playing cue and the global clock: beats and ms accumulated
   since a start, and a phase offset that glides toward the beat grid. The
   show clock (show-time) keeps these maps and updates them 60 times a
   second; app state holds only each cue's intent (activate-cue)."
  (:require [laser-show.common.util :as u]))

(set! *warn-on-reflection* true)
(set! *unchecked-math* :warn-on-boxed)

(def ^:private ^:const snap-threshold
  0.02)

(def ^:private ^:const decay-epsilon
  1e-9)

(defn- calculate-beat-phase-correction
  ^double [^double current-beats]
  (let [beat-phase (u/fmod current-beats 1.0)]
    (if (> beat-phase 0.5)
      (- 1.0 beat-phase)
      (- beat-phase))))

(def default-bpm
  "The tempo when none is set or the set one is bad. It lives here, not in
   state.domains, so the pure dirs can read it without loading state.core."
  120.0)

(def ^:const beats-per-bar
  "Beats in a bar, counted from beat 0: the timeline's ruler, the beat
   squares, Record's count-in and the step grid's
   bar marks."
  4)

(def default-resync-rate
  "Beats a cue's phase takes to reach ~63% of a correction when none is
   set: the shared [:playback :resync-rate]'s default."
  4.0)

(defn finite
  "x as a double when it is a finite number, else nil: how show time reads
   a cue's numbers, which a hand-edited or foreign file can make anything
   (review 03 #4). A Double is returned as it is."
  [x]
  (when (number? x)
    (let [d (double x)]
      (when (Double/isFinite d)
        (if (instance? Double x) x d)))))

(defn finite-or
  "x as a double when it is a finite number, else default: (or (finite x)
   default) with nothing boxed, for a read on every tick."
  ^double [x ^double default]
  (if (number? x)
    (let [d (double x)]
      (if (Double/isFinite d) d default))
    default))

(defn finite-in
  "x clamped to [lo, hi] (Math/clamp) when it is a finite number, else
   default (not clamped): how a saved or asked-for number with a range is
   read. Nothing is boxed."
  ^double [x ^double lo ^double hi ^double default]
  (let [d (finite-or x Double/NaN)]
    (if (Double/isNaN d)
      default
      (Math/clamp d lo hi))))

(defn finite-in-spec
  "x read as finite-in reads it, by a param spec's :min, :max and :default."
  ^double [x {:keys [min max default]}]
  (finite-in x (double min) (double max) (double default)))

(defn positive
  "x as a double when it is a finite number above 0, else nil."
  [x]
  (when-let [v (finite x)]
    (let [d (double v)]
      (when (pos? d) d))))

(defn tempo
  "x as a double when it is a usable BPM, finite and positive (positive),
   else nil: how a tempo from app state, a file or a show's lock is read. A
   locked tempo of ##Inf, 0 or text is no lock."
  [x]
  (positive x))

(defn- with-aligned-target
  [{:keys [accumulated-beats phase-offset effective-beats] :as timing}]
  (let [current-phase (double phase-offset)
        correction (calculate-beat-phase-correction
                    (double (or effective-beats (+ (double accumulated-beats) current-phase))))]
    (assoc timing
           :phase-offset current-phase
           :phase-offset-target (+ current-phase correction))))

(defn- glide-phase
  ^double [^double phase ^double target ^double delta-beats ^double resync-rate]
  (let [diff (- phase target)]
    (if (< (Math/abs diff) snap-threshold)
      target
      (+ target (* diff (Math/exp (- (/ delta-beats (max 0.1 resync-rate)))))))))

(defn align-global-clock-phase
  "clock with a phase-offset target that glides it to the nearest whole beat
   of its :effective-beats (accumulated beats plus phase offset when it has
   none), without a jump."
  [global-clock]
  (with-aligned-target global-clock))

(defn align-cue-timing-phase
  "Set target phase offset on a cue timing state so it smoothly glides to align
   with the nearest integer beat boundary. Timeline cues are returned
   unchanged: a sequenced show must not shift when someone taps the tempo."
  [cue-timing]
  (if (:timeline? cue-timing)
    cue-timing
    (with-aligned-target cue-timing)))

(defn update-global-clock
  "The global clock moved to current-time-ms, its phase offset decaying
   toward its target; only the retrigger button resets it. resync-rate:
   beats to reach ~63% of a phase correction."
  [{:keys [accumulated-beats accumulated-ms phase-offset phase-offset-target last-frame-time] :as gc}
   current-time-ms bpm resync-rate]
  (let [phase-offset' (double phase-offset)
        target' (double phase-offset-target)]
    (if last-frame-time
      (let [delta-ms (- (double current-time-ms) (double last-frame-time))]
        (if (> delta-ms 1000.0)
          (assoc gc :last-frame-time current-time-ms)
          (let [delta-beats (* delta-ms (/ (double bpm) 60000.0))
                new-phase (glide-phase phase-offset' target' delta-beats (double resync-rate))
                new-acc-beats (+ (double accumulated-beats) delta-beats)
                new-acc-ms (+ (double accumulated-ms) delta-ms)]
            (u/->map&
             :accumulated-beats new-acc-beats
             :accumulated-ms new-acc-ms
             :phase-offset new-phase
             :phase-offset-target target'
             :effective-beats (+ new-acc-beats new-phase)
             :last-frame-time current-time-ms))))
      (assoc gc
             :last-frame-time current-time-ms
             :phase-offset phase-offset'
             :phase-offset-target target'
             :effective-beats (double accumulated-beats)))))

(defn- one-tempo
  [bpm]
  [{:beat 0.0 :ms 0.0 :ms-per-beat (/ 60000.0 (double bpm))}])

(defn- tempo-at
  [tempos ^double beat]
  (loop [lo 0 hi (dec (count tempos))]
    (if (< lo hi)
      (let [mid (quot (+ lo hi 1) 2)]
        (if (<= (double (:beat (nth tempos mid))) beat) (recur mid hi) (recur lo (dec mid))))
      (nth tempos lo))))

(defn- ms-at
  ^double [{from :beat :keys [ms ms-per-beat]} ^double beat]
  (+ (double ms) (* (- beat (double from)) (double ms-per-beat))))

(defn- tempos-with
  [tempos ^double beat ^double bpm]
  (let [now (peek tempos)
        ms-per-beat (/ 60000.0 bpm)]
    (cond
      (nil? now) (one-tempo bpm)
      (== ms-per-beat (double (:ms-per-beat now))) tempos
      :else (conj tempos {:beat beat :ms (ms-at now beat) :ms-per-beat ms-per-beat}))))

(defn played-ms
  "How long, in ms, a timeline's ago beats up to beat took: each at the one
   of tempos (update-cue-timing's) it played at, the first one's before them
   all; at bpm throughout when tempos is nil."
  ^double [tempos ^double bpm ^double beat ^double ago]
  (if (nil? tempos)
    (* ago (/ 60000.0 bpm))
    (let [from (- beat ago)
          now (tempo-at tempos beat)
          then (tempo-at tempos from)]
      (if (identical? now then)
        (* ago (double (:ms-per-beat now)))
        (- (ms-at now beat) (ms-at then from))))))

(defn update-cue-timing
  "ct moved to current-time-ms at bpm, phase glide decaying at resync-rate. A timeline cue
   doesn't glide, holds while :paused?, wraps in a finite loop-config (:wrapped?) or ends at :length
   (:ended?), and keeps its :tempos since a wrap or seek; any ends at :decay-beats if not :hold?."
  ([ct current-time-ms bpm resync-rate loop-config]
   (update-cue-timing ct current-time-ms bpm resync-rate loop-config nil))
  ([{:keys [accumulated-beats accumulated-ms phase-offset phase-offset-target
            last-frame-time timeline? paused? decay-beats hold?] :as ct}
    current-time-ms bpm resync-rate {:keys [enabled? start duration] :as _loop-config} timeline-cfg]
   (cond
     (nil? last-frame-time)
     (assoc ct :last-frame-time current-time-ms)

     (or paused? (:ended? ct))
     (let [length (:length timeline-cfg)]
       (cond-> (assoc ct :last-frame-time current-time-ms)
         (and timeline? (nil? (:tempos ct)))
         (assoc :tempos (one-tempo bpm))
         (and timeline? (number? length) (> (double accumulated-beats) (double length)))
         (assoc :accumulated-beats (double length) :tempos (one-tempo bpm))))

     :else
     (let [delta-ms (- (double current-time-ms) (double last-frame-time))]
       (if (> delta-ms 1000.0)
         (assoc ct :last-frame-time current-time-ms)
         (let [delta-beats (* delta-ms (/ (double bpm) 60000.0))
               new-phase (if timeline?
                           0.0
                           (glide-phase (double phase-offset)
                                        (double phase-offset-target)
                                        delta-beats
                                        (double resync-rate)))

               new-accumulated-beats (+ (double accumulated-beats) delta-beats)
               loop-start (when enabled? (finite start))
               loop-duration (when loop-start (finite duration))
               looping? (and loop-duration (pos? (double loop-duration)))
               length (:length timeline-cfg)

               wrapped-beats (if (and looping?
                                      (>= new-accumulated-beats (+ (double loop-start) (double loop-duration))))
                               (let [start (double loop-start)
                                     overshoot (- new-accumulated-beats (+ start (double loop-duration)))]
                                 (+ start (u/mod-double overshoot (double loop-duration))))
                               new-accumulated-beats)
               at-end? (and timeline? (not looping?) length
                            (>= wrapped-beats (double length)))
               tempos (when timeline?
                        (if (= wrapped-beats new-accumulated-beats)
                          (tempos-with (:tempos ct) (double accumulated-beats) (double bpm))
                          (one-tempo bpm)))
               decayed? (and decay-beats (not hold?)
                             (>= (+ new-accumulated-beats decay-epsilon) (double decay-beats)))]
           (cond-> (assoc ct
                          :accumulated-beats (if at-end? (double length) wrapped-beats)
                          :accumulated-ms (+ (double accumulated-ms) delta-ms)
                          :phase-offset new-phase
                          :last-frame-time current-time-ms)
             timeline? (assoc :phase-offset-target 0.0)
             tempos (assoc :tempos tempos)
             (not= wrapped-beats new-accumulated-beats) (assoc :wrapped? true)
             (or at-end? decayed?) (assoc :ended? true))))))))

(defn get-cue-timing-context
  "The timing context modulators read from a cue's timing state: relative
   beats and ms (:accumulated-ms, also :time-ms), :effective-beats with the
   phase offset added, :bpm and a timeline's :tempos (played-ms)."
  [{:keys [accumulated-beats accumulated-ms phase-offset tempos]} bpm]
  (cond-> {:accumulated-beats accumulated-beats
           :accumulated-ms accumulated-ms
           :phase-offset phase-offset
           :effective-beats (+ (double accumulated-beats) (double phase-offset))
           :time-ms accumulated-ms
           :bpm bpm}
    tempos (assoc :tempos tempos)))

(defn get-global-timing-context
  "The timing context of the global clock, as get-cue-timing-context's for a
   cue; it isn't reset when a cue starts."
  [{:keys [accumulated-beats accumulated-ms phase-offset effective-beats]} bpm]
  {:accumulated-beats (double accumulated-beats)
   :accumulated-ms (double accumulated-ms)
   :phase-offset (double phase-offset)
   :effective-beats (double effective-beats)
   :time-ms (double accumulated-ms)
   :bpm bpm})

(defn create-cue-timing-state
  "A newly started cue's timing state at current-time-ms: at phase 0,
   gliding toward global-clock-beats' beat phase."
  [current-time-ms global-clock-beats]
  (let [target-phase (u/mod-double (double global-clock-beats) 1.0)]
    {:trigger-time current-time-ms
     :accumulated-beats 0.0
     :accumulated-ms 0.0
     :phase-offset 0.0
     :phase-offset-target target-phase
     :last-frame-time current-time-ms}))

(defn reset-cue-timing
  "Reset cue timing accumulators to zero (for retrigger).
   Keeps the trigger time.
   
   Returns: Reset cue timing state"
  [cue-timing]
  (-> cue-timing
      (assoc :accumulated-beats 0.0
             :accumulated-ms 0.0
             :phase-offset 0.0
             :phase-offset-target 0.0)
      (dissoc :ended? :wrapped? :tempos)))

(defn restart
  "A cue's timing back at its first beat while the others play on: gliding
   toward global-beats' beat phase, as a started cue does; a timeline doesn't
   glide."
  [cue-timing global-beats]
  (cond-> (reset-cue-timing cue-timing)
    (not (:timeline? cue-timing)) (assoc :phase-offset-target (u/mod-double (double global-beats) 1.0))))

(defn reset-global-clock
  "Reset global clock accumulators to zero.
   
   Returns: Reset global clock state"
  [global-clock]
  (assoc global-clock
         :accumulated-beats 0.0
         :accumulated-ms 0.0
         :phase-offset 0.0
         :phase-offset-target 0.0
         :effective-beats 0.0))

(defn start-timing
  "Fresh timing for a cue started at now-ms, while the global clock is at
   global-beats. Timeline cues (:timeline? true) start at :start-beat with no
   phase glide; other cues glide toward the global beat phase."
  [now-ms global-beats {:keys [timeline? start-beat]}]
  (let [base (create-cue-timing-state now-ms global-beats)]
    (if timeline?
      (assoc base
             :timeline? true
             :accumulated-beats (double start-beat)
             :phase-offset 0.0
             :phase-offset-target 0.0
             :paused? false)
      base)))

(defn let-go
  "playback with each key of ks's intent let go, a chased one stopped for its
   episode ([:chase-stopped key] its :chase-id). :playing? and :active-cell
   stay: the start that follows sets them."
  [playback ks]
  (reduce (fn [pb k]
            (let [intent (get-in pb [:active-cues k])]
              (cond-> (update pb :active-cues dissoc k)
                (and (:chasing? intent) (some? (:chase-id intent))) (assoc-in [:chase-stopped k] (:chase-id intent)))))
          playback
          ks))

(defn let-go-all
  "playback with every intent let go (a chased one stopped for its episode)
   and the transport stopped: E-STOP's."
  [playback]
  (-> (let-go playback (keys (:active-cues playback)))
      (assoc :playing? false :active-cell nil)))

(defn activate-cue
  "playback with cell's run-id started (opts :start-beat :decay-beats :hold? :at-global-beat :dark?
   :resume?) and :playing? set, a stopped transport's held intents let go (a chased one stopped for its
   episode); :dark? (E-STOP): it joins them and :playing? stays; :resume? (BLACKOUT): they play with it."
  [playback cell run-id {:keys [timeline? start-beat decay-beats hold? at-global-beat dark? resume?]}]
  (-> (if (or dark? resume? (true? (:playing? playback)))
        playback
        (let-go playback (remove #{cell} (keys (:active-cues playback)))))
      (assoc-in [:active-cues cell] (cond-> {:run run-id}
                                      timeline? (assoc :timeline? true
                                                       :start-beat (double (or start-beat 0.0)))
                                      decay-beats (assoc :decay-beats (double decay-beats))
                                      (some? hold?) (assoc :hold? (boolean hold?))
                                      (number? at-global-beat) (assoc :at-global-beat (double at-global-beat))))
      (assoc :active-cell cell)
      (cond-> (not dark?) (assoc :playing? true))))

(defn deactivate-cue
  "playback without the cue at cell; the last one going sets :playing? false,
   and removing a cue never starts a stopped transport. The focus moves to
   the first remaining cell."
  [playback cell]
  (let [cues (:active-cues playback)]
    (if-not (contains? cues cell)
      playback
      (let [remaining (dissoc cues cell)]
        (cond-> (assoc playback :active-cues remaining)
          (empty? remaining) (assoc :playing? false)
          (= (:active-cell playback) cell) (assoc :active-cell (first (keys remaining))))))))

(defn request-seek
  "The intent, asking the show clock to move its run to beat. id names the
   request: the clock applies each id once."
  [intent beat id]
  (assoc intent :seek {:id id :beat (max 0.0 (double beat))}))

(defn request-restart
  "The intent, asking the show clock to restart its run alone (restart). It
   takes a request-seek's place, and id names it as a seek's does."
  [intent id]
  (assoc intent :seek {:id id :beat 0.0 :restart? true}))

(defn position-ids
  "{:restart :seek}, the ids of the last requests that moved the cue at cell,
   nil before the first: an end the show clock reports carries them, so a
   later restart or seek makes it stop nothing."
  [playback cell]
  {:restart (get-in playback [:requests :restart :id])
   :seek (get-in playback [:active-cues cell :seek :id])})

(defn seek
  "Move a cue's position to beat (clears :ended?, :wrapped? and :tempos)."
  [cue-timing beat]
  (-> cue-timing
      (assoc :accumulated-beats (max 0.0 (double beat)))
      (dissoc :ended? :wrapped? :tempos)))
