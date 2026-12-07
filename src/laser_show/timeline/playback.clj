(ns laser-show.timeline.playback
  "Playback helpers for timeline cues, used by the show clock
   (laser-show.animation.show-time) and the render, and how a press starts
   any cue (start-cue). Pure.
   
   - A timeline may lock its own tempo (:timeline/tempo-bpm); otherwise it
     follows the global BPM like any cue.
   - Each top-level clip renders with clip-local time, so modulators and
     keyframes start from the clip's own beat 0 (its start, less its
     :timeline/offset), not the cue trigger.
   - A timeline with :timeline/chase :mtc follows incoming MIDI timecode
     (apply-chase), one with :djlink the CDJ that drives the lasers
     (apply-djlink-chase; rekordbox plan R5). The show clock's chase
     reports and their handler name which definition and which owner they
     mean in the same words (source-version, intent-owner)."
  (:require [laser-show.animation.cue-chains :as cue-chains]
            [laser-show.animation.cue-timing :as cue-timing]
            [laser-show.djlink.decks :as decks]
            [laser-show.timeline.model :as model]
            [laser-show.timeline.shows :as shows]
            [laser-show.timeline.timecode :as tc]))


(defn cue-bpm
  "Tempo a cue plays at: a timeline's locked tempo when it is a positive
   finite number (cue-timing/finite), else the global BPM, so a hand-edited
   or foreign file's text or 0 plays at the global BPM (review 03 #4)."
  [cue global-bpm]
  (or (when (cue-chains/timeline-cue? cue)
        (when-let [bpm (cue-timing/finite (:timeline/tempo-bpm cue))]
          (when (pos? (double bpm)) bpm)))
      global-bpm))

(defn timeline-cfg
  "What update-cue-timing needs to know about a timeline cue: {:length beats}."
  [cue]
  {:length (model/effective-length cue)})

(defn seek-beat
  "Where a seek of timeline cue to beat lands, or a start there: inside [0,
   length] (model/effective-length). The show clock ends a timeline at its
   end only while it runs, so a paused one seeked past its end waits at its
   end."
  [cue beat]
  (max 0.0 (min (double (model/effective-length cue)) (double beat))))

(defn clip-timing-ctx
  "The cue's timing context made local to a clip: beats and ms count its
   own time, beats − :timeline/start + :timeline/offset, so a cut clip
   goes on from where its content was (C-2 of docs/RECORDED_SHOWS.md), and
   time-ms is the local ms, so once-mode modulators measure their
   progress from the clip's own beat 0 too. Own time below 0 (before the
   clip's start, or in the empty space a negative offset leaves) is below
   0 here: the render draws nothing there. A :trigger-time from an older
   context is dropped: timing contexts hold relative time only.
   :window-beats keeps the absolute position, because nested clips and
   effects keep absolute windows (decision D5)."
  [timing-ctx clip bpm]
  (let [absolute (double (or (:window-beats timing-ctx) (:effective-beats timing-ctx 0.0)))
        local (+ (- absolute (double (or (model/clip-start clip) 0.0)))
                 (double (or (:timeline/offset clip) 0.0)))
        ms (* local (/ 60000.0 (double bpm)))]
    (-> timing-ctx
        (dissoc :trigger-time)
        (assoc :window-beats absolute
               :accumulated-beats local
               :effective-beats local
               :phase-offset 0.0
               :accumulated-ms ms
               :time-ms ms
               :bpm bpm))))


;; Chasing MIDI timecode and the CDJs


(defn chases-mtc?
  "Does this cue follow incoming MIDI timecode?"
  [cue]
  (and (cue-chains/timeline-cue? cue) (= :mtc (:timeline/chase cue))))

(defn chases-djlink?
  "Does this cue follow the CDJs (rekordbox plan RK-8): the driving deck's
   track position when that deck plays its track?"
  [cue]
  (and (cue-chains/timeline-cue? cue) (= :djlink (:timeline/chase cue))))

(defn chases?
  "Does this cue follow a chase source, timecode or the CDJs, so the
   source drives it: it isn't played by hand and the transport leaves it
   alone?"
  [cue]
  (and (cue-chains/timeline-cue? cue) (contains? #{:mtc :djlink} (:timeline/chase cue))))

(defn start-cue
  "Start the cue at [col row]: its intent in active-cues, as a new run, which
   the show clock starts at its next tick, and a :cue pulse for the tap
   reactions that follow any cue start. Timeline cues start from the top
   (live use); the timeline editor's Play starts from its cursor. A timeline
   following MIDI timecode isn't started: the timecode drives it. opts:
   :decay-beats and :hold? (cue-timing/activate-cue), :run (the run's id,
   a new random one without)."
  ([state col row] (start-cue state col row {}))
  ([state col row {:keys [decay-beats hold? run]}]
   (let [cue (get-in state [:chains :cue-chains [col row]])]
     (if (chases? cue)
       state
       (-> state
           (update :playback cue-timing/activate-cue [col row] (or run (random-uuid))
                   {:timeline? (cue-chains/timeline-cue? cue) :start-beat 0.0
                    :decay-beats decay-beats :hold? hold?})
           (update-in [:playback :pulses :cue :id] (fnil inc 0)))))))

(defn source-version
  "Which version of the cue the playback key k plays in state
   (shows/cue-at: a grid cell's or a show's) follows a chase source
   (timecode or the CDJs, chases?) ([:playback :chase-sources :cells k],
   given by the edit that made it,
   events.handlers.timeline/reconcile-chase-sources), or nil when that cue
   doesn't follow. A follower the show opened or started with, which no
   edit has versioned, is 0."
  [state k]
  (when (chases? (shows/cue-at state k))
    (get-in state [:playback :chase-sources :cells k] 0)))

(defn intent-owner
  "Who holds a key, by its intent in [:playback :active-cues]: :none (no
   intent), [:run r] (a run the grid, the editor or a vibe started), or
   [:chase k] (timecode, episode k, show-time's :chase-id). Anything else
   is [:other intent], never :none."
  [intent]
  (cond
    (nil? intent) :none
    (:chasing? intent) [:chase (:chase-id intent)]
    (some? (:run intent)) [:run (:run intent)]
    :else [:other intent]))

(defn chase-beat
  "Timeline beat for show time `seconds`: beat 0 sits at :timeline/tc-start."
  [cue seconds global-bpm]
  (tc/seconds->beats (- (double seconds) (double (or (:timeline/tc-start cue) 0.0)))
                     (cue-bpm cue global-bpm)))

(defn- chase-at
  "pb with the chased cue k active at beat (started there when it isn't
   yet), set rather than integrated."
  [pb k beat bpm now-ms]
  (-> (if (some? (get-in pb [:active-cues k]))
        pb
        (assoc-in pb [:active-cues k]
                  (cue-timing/start-timing now-ms 0.0 {:timeline? true :start-beat beat})))
      (update-in [:active-cues k]
                 (fn [t]
                   (-> (cue-timing/seek t beat)
                       (assoc :timeline? true
                              :chasing? true
                              :paused? false
                              :accumulated-ms (* beat (/ 60000.0 (double bpm)))
                              :last-frame-time now-ms))))))

(defn- inside?
  "Is beat inside the cue's window, [0, length)?"
  [cue beat]
  (and (some? beat) (>= (double beat) 0.0) (< (double beat) (double (model/effective-length cue)))))

(defn apply-chase
  "Set every timeline following MIDI timecode in cues, a {key cue} map (a
   grid cell's or a show's playback key, shows/playable-shows), from the
   MTC position (laser-show.input.mtc/position), in (:active-cues chase),
   the show clock's map of chased cues (show-time/step):
   - running or freewheeling inside [0, length): active, at the chased beat
   - otherwise (stopped, before beat 0, at or past the end): inactive
   The position is set, not integrated, so the playhead is always exactly
   the timecode. Other cues (those following the CDJs too,
   apply-djlink-chase) are untouched. App state's intents follow through
   the :show-clock/chase event."
  [chase cues {:keys [state seconds]} global-bpm now-ms]
  (reduce-kv
   (fn [pb k cue]
     (if-not (chases-mtc? cue)
       pb
       (let [beat (when (and seconds (not= :stopped state))
                    (chase-beat cue seconds global-bpm))]
         (cond
           (inside? cue beat) (chase-at pb k beat (cue-bpm cue global-bpm) now-ms)
           (some? (get-in pb [:active-cues k])) (update pb :active-cues dissoc k)
           :else pb))))
   chase
   (or cues {})))


;; Following the CDJs (rekordbox plan R5)


(defn djlink-beat
  "Timeline beat for a deck's track position pos-ms (decks/position-at, at
   the tick's time, so pitch is in it): beat 0 sits at :show/anchor-ms, the
   track time of show beat 0, and latency-ms ([:config :djlink
   :latency-ms]) plays the show that much ahead (RK-10):
     beat = (pos-ms + latency-ms − anchor-ms) × bpm / 60000
   bpm the show's locked tempo, else global-bpm (120 without). nil without
   a position."
  ([cue pos-ms latency-ms] (djlink-beat cue pos-ms latency-ms nil))
  ([cue pos-ms latency-ms global-bpm]
   (when (some? pos-ms)
     (let [ms (- (+ (double pos-ms) (double (or latency-ms 0.0)))
                 (double (or (:show/anchor-ms cue) 0.0)))]
       (* ms (/ (double (or (cue-bpm cue global-bpm) 120.0)) 60000.0))))))

(defn djlink-position
  "Where the deck driving the lasers is in its track at now-ns, in ms, when
   it is playing: from its !positions entry in positions
   (input.djlink/positions; decks/position-at). nil with no driving deck,
   no entry, or the entry not playing (paused, cueing, stopped: Q-6,
   dark)."
  [{:keys [positions driving now-ns]}]
  (when (some? driving)
    (let [entry (get positions driving)]
      (when (and (:playing? entry) (some? now-ns))
        (decks/position-at entry now-ns)))))

(defn apply-djlink-chase
  "Set every timeline following the CDJs in cues ({key cue}, as
   apply-chase's), in (:active-cues chase), from djlink, the tick's CDJ
   inputs {:positions {player entry} :driving player :show-key k
   :latency-ms :now-ns} (show-time/step):
   - the driving deck's show (its playback key, :show-key), while that deck
     plays (djlink-position) inside [0, length): active, at djlink-beat;
   - every other one, and that one paused, stopped, before beat 0 or at or
     past its end, or with no deck driving: inactive (Q-5, Q-6: dark).
   Set, not integrated, as apply-chase. Other cues are untouched."
  [chase cues {:keys [show-key latency-ms] :as djlink} global-bpm now-ms]
  (let [pos-ms (when (some? show-key) (djlink-position djlink))]
    (reduce-kv
     (fn [pb k cue]
       (if-not (chases-djlink? cue)
         pb
         (let [beat (when (and (some? pos-ms) (= k show-key))
                      (djlink-beat cue pos-ms latency-ms global-bpm))]
           (cond
             (inside? cue beat) (chase-at pb k beat (cue-bpm cue global-bpm) now-ms)
             (some? (get-in pb [:active-cues k])) (update pb :active-cues dissoc k)
             :else pb))))
     chase
     (or cues {}))))
