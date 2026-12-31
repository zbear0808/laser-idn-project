(ns laser-show.timeline.playback
  "Playback of timeline cues for the show clock and the render, and how any cue starts (start-cue), a grid
   press plays its cue (press-cue) and a show plays, pauses, stops and seeks (play-show and the rest). Pure.
   A timeline locks its own tempo or follows the global BPM; each clip renders in its own time from its own
   beat 0; one with :timeline/chase follows MIDI timecode or the driving CDJ."
  (:require [laser-show.animation.cue-chains :as cue-chains]
            [laser-show.animation.cue-timing :as cue-timing]
            [laser-show.djlink.decks :as decks]
            [laser-show.state.extractors :as ex]
            [laser-show.state.grid :as grid]
            [laser-show.timeline.model :as model]
            [laser-show.timeline.shows :as shows]
            [laser-show.timeline.takes :as takes]
            [laser-show.timeline.timecode :as tc]
            [laser-show.triggers.holds :as holds]))

(set! *warn-on-reflection* true)
(set! *unchecked-math* :warn-on-boxed)

(defn running?
  "Is the show of timing, its [:playback :active-cues] entry (nil while stopped), playing
   and not paused?"
  [timing]
  (boolean (and timing (not (:paused? timing)))))

(defn cue-bpm
  "Tempo a cue plays at, a fallback chain: a timeline's locked tempo when it
   is usable (cue-timing/tempo), else global-bpm, so a hand-edited or
   foreign file's text, 0 or ##Inf plays at the global BPM."
  [cue global-bpm]
  (or (when-some [t (:timeline/tempo-bpm cue)]
        (when (cue-chains/timeline-cue? cue) (cue-timing/tempo t)))
      global-bpm))

(defn timeline-cfg
  "What update-cue-timing needs to know about a timeline cue: {:length beats}."
  [cue]
  {:length (model/effective-length cue)})

(defn seek-beat
  "Where a seek or start of timeline cue at beat lands: inside [0, length];
   a paused one seeked past its end waits there."
  [cue beat]
  (max 0.0 (min (shows/length-beats cue) (double beat))))

(defn window-beats
  "Where a timing context is in its cue's timeline, in beats: its
   :window-beats (a clip's absolute window) when set, else its
   :effective-beats."
  ^double [timing-ctx]
  (double (or (:window-beats timing-ctx) (:effective-beats timing-ctx 0.0))))

(defn clip-timing-ctx
  "The cue's timing context local to a clip: its beats (− start + offset, below
   0 before its content), the ms they took (cue-timing/played-ms),
   :clip-own-beats for its envelopes, :window-beats the absolute position."
  [timing-ctx clip bpm]
  (let [absolute (window-beats timing-ctx)
        local (+ (- absolute (double (or (model/clip-start clip) 0.0)))
                 (takes/clip-offset clip))
        ms (cue-timing/played-ms (:tempos timing-ctx) bpm absolute local)]
    (assoc timing-ctx
           :window-beats absolute
           :clip-own-beats local
           :accumulated-beats local
           :effective-beats local
           :phase-offset 0.0
           :accumulated-ms ms
           :time-ms ms
           :bpm bpm)))

(defn chases-mtc?
  "shows/chases-mtc?: does this cue follow incoming MIDI timecode?"
  [cue]
  (shows/chases-mtc? cue))

(defn chases-djlink?
  "shows/chases-djlink?: does this cue follow the CDJs?"
  [cue]
  (shows/chases-djlink? cue))

(defn chases?
  "shows/chases?: does a chase source, timecode or the CDJs, drive this cue?"
  [cue]
  (shows/chases? cue))

(defn start-cue
  "active-cues with the cue under playback key k started as a new run (opts as cue-timing/activate-cue's)
   and, unless :dark?, a :cue pulse; a timeline from :start-beat (nil: its top), one that follows timecode
   or the CDJs not at all."
  ([state k] (start-cue state k {}))
  ([state k {:keys [start-beat decay-beats hold? run dark? resume?]}]
   (let [cue (shows/cue-at state k)]
     (if (chases? cue)
       state
       (cond-> (update state :playback cue-timing/activate-cue k (or run (random-uuid))
                       {:timeline? (cue-chains/timeline-cue? cue) :start-beat start-beat
                        :decay-beats decay-beats :hold? hold? :dark? dark? :resume? resume?})
         (not dark?) (update-in [:playback :pulses :cue :id] (fnil inc 0)))))))

(defn- column-mates
  [state k]
  (let [col (grid/column state k)]
    (when (and (grid/cue-key? k) (grid/one-at-a-time? state col))
      (remove #{k} (grid/column-cues state col)))))

(defn press-cue
  "A grid press's start-cue of key k: in a one-at-a-time column it first lets go
   of every other cue there, lit or held (cue-timing/let-go). A show key is in
   no column."
  [state k opts]
  (let [mates (column-mates state k)]
    (start-cue (cond-> state (seq mates) (update :playback cue-timing/let-go mates)) k opts)))

(defn- show-intent
  [state id]
  (get-in state [:playback :active-cues (shows/play-key id)]))

(defn start-show
  "start-cue of show id, as E-STOP and BLACKOUT let it start now
   (ex/start-opts); opts :start-beat and :run."
  [state id opts]
  (start-cue state (shows/play-key id) (merge (ex/start-opts state) opts)))

(defn seek-show
  "state with the run of show id asked to move to beat (seek-beat); unchanged
   when beat is no finite number, the show has no run, or a chase source
   drives it."
  [state id beat]
  (let [beat (cue-timing/finite beat)
        intent (show-intent state id)]
    (if (and beat intent (not (:chasing? intent)))
      (update-in state [:playback :active-cues (shows/play-key id)]
                 cue-timing/request-seek (seek-beat (shows/show-at state id) beat) (random-uuid))
      state)))

(defn play-show
  "Play for show id: a live one (shows/live-timing) goes on, from beat :from
   when opts has one; any other starts (start-show), at :start-beat."
  [state id {:keys [from] :as opts}]
  (if (shows/live-timing state id)
    (-> state
        (assoc-in [:playback :active-cues (shows/play-key id) :paused?] false)
        (seek-show id from))
    (start-show state id opts)))

(defn pause-show
  "state with the run of show id paused; one a chase source drives, or none,
   is left alone."
  [state id]
  (let [intent (show-intent state id)]
    (cond-> state
      (and intent (not (:chasing? intent)))
      (assoc-in [:playback :active-cues (shows/play-key id) :paused?] true))))

(defn stop-show
  "state with the run of show id ended (cue-timing/deactivate-cue)."
  [state id]
  (update state :playback cue-timing/deactivate-cue (shows/play-key id)))

(defn let-go-of-show
  "state with show id ended by a key's release or another show's Play, unless a While-held key is down on it: it
   plays until that key is up or past its limit (holds/hand-over)."
  [state id]
  (let [k (shows/play-key id)]
    (if (holds/key-holds? state k)
      (holds/hand-over state k)
      (stop-show state id))))

(defn take-hand
  "state with show id the one played by hand ([:ui :shows :manual]), before it plays: the last one is let go of
   (let-go-of-show), unless a chase source drives it."
  [state id]
  (let [hand (shows/hand-show-id state)]
    (cond-> (assoc-in state [:ui :shows :manual] id)
      (and (some? hand) (not= hand id) (not (:chasing? (show-intent state hand))))
      (let-go-of-show hand))))

(defn source-version
  "The version of the cue at playback key k that follows a chase source
   ([:playback :chase-sources :cells k], 0 when no edit versioned it), or nil
   when it doesn't follow."
  [state k]
  (when (chases? (shows/cue-at state k))
    (get-in state [:playback :chase-sources :cells k] 0)))

(defn intent-owner
  "Who holds a key by its intent: :none, [:run r], [:chase k] (timecode
   episode k) or [:other intent]."
  [intent]
  (cond
    (nil? intent) :none
    (:chasing? intent) [:chase (:chase-id intent)]
    (some? (:run intent)) [:run (:run intent)]
    :else [:other intent]))

(defn chase-beat
  "Timeline beat for show time `seconds`: beat 0 sits at tc/tc-start. nil
   when the cue has no timecode start."
  [cue seconds global-bpm]
  (when-let [start (tc/tc-start cue)]
    (tc/seconds->beats (- (double seconds) (double start))
                       (cue-bpm cue global-bpm))))

(defn- chase-at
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
                              :accumulated-ms (* (double beat) (/ 60000.0 (double bpm)))
                              :last-frame-time now-ms))))))

(defn- inside?
  [cue beat]
  (and (some? beat) (>= (double beat) 0.0) (< (double beat) (shows/length-beats cue))))

(defn apply-chase
  "cues ({key cue}) following timecode set in (:active-cues chase) from the
   timecode position: active at the chased beat while it runs inside [0,
   length), else inactive. Set, not integrated; other cues untouched."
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
   cues))

(defn djlink-beat
  "The timeline beat of a deck's track position pos-ms: (pos-ms + latency-ms
   − :show/anchor-ms) × bpm / 60000, bpm the show's locked tempo, else
   global-bpm; a bad latency-ms is 0. nil without a position."
  [cue pos-ms latency-ms global-bpm]
  (when (some? pos-ms)
    (let [ms (- (+ (double pos-ms) (cue-timing/finite-or latency-ms 0.0))
                (model/anchor-ms cue))]
      (* ms (/ (double (cue-bpm cue global-bpm)) 60000.0)))))

(defn djlink-position
  "Where the deck driving the lasers is in its track at now-ns, in ms, while
   it plays; nil with no driving deck, no entry, or not playing."
  [{:keys [positions driving now-ns]}]
  (when (some? driving)
    (let [entry (get positions driving)]
      (when (and (:playing? entry) (some? now-ns))
        (decks/position-at entry now-ns)))))

(defn apply-djlink-chase
  "cues following the CDJs set in (:active-cues chase) from djlink's inputs:
   the driving deck's show active at djlink-beat while it plays inside [0,
   length), every other inactive. Set, not integrated, as apply-chase."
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
     cues)))
