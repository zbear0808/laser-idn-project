(ns laser-show.animation.show-time
  "Show time: where the global clock and every playing cue are, and the
   frames of the newest tick.

   The show clock thread (laser-show.services.show-clock) is the only writer.
   60 times a second it runs step on !runtime, renders every playing cue once
   and publishes the result (publish!). Each projector's engine waits on
   frame-signal and sends that tick from its own thread. Everything that reads
   show time reads it here, so it needn't require the clock thread, which
   itself needs frame-service and events.core.

   App state keeps what events decide (state/domains :playback), each by
   playback key: a grid cell [col row] or a show [:show id]
   (laser-show.timeline.shows, whose cue-at finds the cue a key plays):
   - [:playback :active-cues key]: an intent, with no position:
     {:run id :timeline? :start-beat :paused? :seek {:id :beat} :decay-beats :hold?},
     or {:chasing? true :timeline? true :chase-id k} for a timeline following
     MIDI timecode or the CDJs (a chase source), k the episode it was
     installed for;
   - [:playback :chase-sources]: the version of each cue following a chase
     source, which an episode belongs to (timeline.playback/source-version);
   - [:playback :chase-stopped]: {key chase-id}, a follower a press
     stopped for that episode, which the clock goes on chasing unseen
     (chase's :stopped?) until a new one begins there;
   - [:playback :requests]: {:restart {:id} :align {:id} :shift {:id :offset}
     :re-enable {:id} :look-touch {:id}}, each applied once per id (the last
     two hand a playing show's recorded look back to it, or to the live
     vibe: 04 §7.7);
   - [:playback :pulses]: {source {:id :held?}}, the presses tap reactions
     follow (laser-show.animation.pulses), stamped on the pulse clock, which
     no request moves.
   step reads them once per tick. What the clock learns goes back to app state
   as events: a run's end (a timeline's, or a vibe cue's decay, with the
   restart and seek ids of the position that ended) and timecode taking a
   key over or letting go of it, naming the show, the cue's version and the
   owner it found there (:show-clock/cue-ended, :show-clock/chase), a run or
   a follower it couldn't step, by its key (:show-clock/run-failed: a value
   in its cue that threw; the run stays where it is, the follower goes dark,
   reported while its source runs, and the others go on),
   auto-advance's arm and advance and a stuck key's release
   (laser-show.vibes.rotation and .watchdog, with their own memory,
   :vibe-sent),
   and what views show a few times a second, the beat square, the stats, the
   MTC text and the cue warnings (:show-clock/status, on status-paths). Positions never reach
   app state: views that move every frame draw the newest snapshot
   (views/components/clock_view.clj)."
  (:require [laser-show.animation.cue-timing :as cue-timing]
            [laser-show.animation.pulses :as pulses]
            [laser-show.backend.output-errors :as output-errors]
            [laser-show.common.util :as u]
            [laser-show.routing.zone-maps :as zone-maps]
            [laser-show.state.extractors :as ex]
            [laser-show.timeline.model :as model]
            [laser-show.timeline.playback :as playback]
            [laser-show.timeline.recording :as recording]
            [laser-show.timeline.replay :as replay]
            [laser-show.timeline.shows :as shows])
  (:import [java.util.concurrent.atomic AtomicLong]))


;; Runtime

(def initial-runtime
  "The runtime after a reset: no runs, the global clock and the pulse clock
   at 0, no press stamped, no report sent, waiting for the first tick (which
   sets :t0-ns and the clocks' :last-frame-time)."
  {:tick 0
   :t0-ns nil
   :global {:accumulated-beats 0.0 :accumulated-ms 0.0 :phase-offset 0.0
            :phase-offset-target 0.0 :effective-beats 0.0}
   :pulse-clock {:accumulated-beats 0.0 :accumulated-ms 0.0 :phase-offset 0.0
                 :phase-offset-target 0.0 :effective-beats 0.0}
   :pulses {}
   :runs {}
   :chase {}
   :applied {}
   :sent {}
   :vibe-sent {}
   :recording nil
   :replay {}
   :automation {:refs {} :overridden {}}})

(defonce ^{:doc "Show time ({:tick :t0-ns :global :pulse-clock :pulses {source stamp}
                 :runs {run-id timing} :failed {key message} (the runs, advance, and
                 the followers, chase, that threw at the last tick; none, no key)
                 :chase {key timing, with its :chase-id,
                 :start and :source (:mtc, or :djlink with :player and :deck)}
                 :applied {kind request-id}
                 :sent {report now-ms} :vibe-sent {report now-ms} :status {…}
                 :recording (recording/clock-step's runtime: the session's passes,
                 stamps and reports, nil without a session)
                 :replay {show-key {:cue :playing :owner :pass-n :index}} (index-replays:
                 each playing show's replay index, timeline.replay/index, and what it
                 was built from)
                 :automation {:refs {show-key {slot v}} :overridden {show-key
                 #{:look slot}}} (what an operator's input or a fader move
                 handed back to the live vibe and faders, and where each fader
                 was when its show began, 04 §7.7)
                 :routing-cache {:inputs :routing}}, the last routing and what it
                 was worked out from, routing.rig/cached-routing). Only the show
                 clock thread writes it (show-clock/tick! in tests)."}
  !runtime
  (atom initial-runtime))

(def status-paths
  "Where app state holds the show clock's status, which :show-clock/status
   writes: what views show a few times a second. :cue-warnings are the
   playing cues too heavy for a laser (routing.compose/cue-warnings)."
  {:beat-index [:timing :beat-index]
   :frame-stats [:backend :streaming :frame-stats]
   :mtc [:backend :input :mtc]
   :cue-warnings [:backend :streaming :cue-warnings]
   :automation [:playback :automation]})

(defn app-status
  "The show clock's status as app state holds it."
  [state]
  (update-vals status-paths #(get-in state %)))

(def report-interval-ms
  "The same report, or status, goes back to app state at most this often
   while app state still differs."
  250.0)

(defn- effective-beats ^double [clock]
  (double (or (:effective-beats clock)
              (+ (double (or (:accumulated-beats clock) 0.0))
                 (double (or (:phase-offset clock) 0.0))))))


;; Requests: restart, align and shift, each applied once per id

;; Re-Enable after a touch: in one tick, Back to show wins
(def ^:private request-kinds [:restart :align :shift :look-touch :re-enable])

(defn- hands-back?
  "Does a show's replay index play a recorded look or bed that an
   operator's input hands back (04 §7.7)? Layers a pass records are quiet
   in it, so a touch never takes them."
  [index]
  (boolean (or (:look? index) (:bed? index))))

(defn request-ids
  "{kind id} of the requests in state that have an id."
  [state]
  (into {} (keep (fn [kind]
                   (when-some [id (get-in state [:playback :requests kind :id])]
                     [kind id])))
        request-kinds))

(defn- shift-target [offset timing]
  (assoc timing :phase-offset-target (+ (double (or (:phase-offset timing) 0.0)) offset)))

(defn- apply-request
  "Transport Stop and Retrigger restart every clock; a tap aligns the beat
   phase to the nearest whole beat; Link shifts the phase targets. Timelines
   keep their position through align and shift. None of them touches the
   pulse clock, so a press keeps its age. A restart with :keep :all
   (BLACKOUT's stop while a recording session exists, 02-record.md §11
   S-2) resets nothing: every run and the global clock count on undrawn;
   its id still counts as applied, and refuses in app state what was
   decided before it. Re-Enable gives every playing show its recorded look
   and fader curves back (each fader's ref taken again, fader-overrides);
   an operator's input (:look-touch) hands it to the live vibe, on
   the shows the last tick's :replay holds (a show that starts in this tick
   started after the touch)."
  [runtime kind request]
  (case kind
    :restart (if (= :all (:keep request))
               runtime
               (-> runtime
                   (update :global cue-timing/reset-global-clock)
                   (update :runs update-vals cue-timing/reset-cue-timing)))
    :align (-> runtime
               (update :global cue-timing/align-global-clock-phase)
               (update :runs update-vals cue-timing/align-cue-timing-phase))
    :shift (let [offset (double (or (:offset request) 0.0))]
             (-> runtime
                 (update :global #(shift-target offset %))
                 (update :runs update-vals #(if (:timeline? %) % (shift-target offset %)))))
    :re-enable (assoc runtime :automation {:refs {} :overridden {}})
    :look-touch (reduce-kv (fn [rt k {:keys [index]}]
                             (if (hands-back? index)
                               (update-in rt [:automation :overridden k] (fnil conj #{}) :look)
                               rt))
                           runtime
                           (:replay runtime))))

(defn- apply-requests [runtime requests]
  (reduce (fn [rt kind]
            (let [request (get requests kind)
                  id (:id request)]
              (if (and (some? id) (not= id (get-in rt [:applied kind])))
                (-> rt
                    (apply-request kind request)
                    (assoc-in [:applied kind] id))
                rt)))
          runtime
          request-kinds))


;; Runs: one per intent, keyed by run id

(defn- chased?
  "Is the key's cue driven by a chase source (timecode or the CDJs) rather
   than its own run?"
  [intent cue]
  (or (:chasing? intent) (playback/chases? cue)))

(defn- global-now
  "The global clock's effective beats run on to now-ms at bpm."
  ^double [global bpm now-ms]
  (let [last-ms (:last-frame-time global)]
    (+ (effective-beats global)
       (if (number? last-ms)
         (* (max 0.0 (- (double now-ms) (double last-ms))) (/ (double bpm) 60000.0))
         0.0))))

(defn- waits?
  "Does the intent wait for its global beat (:at-global-beat G, Record's
   count-in, 02-record.md §7.1) at global beats g, with no run yet?"
  [runs intent g]
  (and (number? (:at-global-beat intent))
       (nil? (get runs (:run intent)))
       (< (double g) (double (:at-global-beat intent)))))

(defn- run-for
  "The run the intent names (started now if the runtime doesn't have it yet),
   at the intent's key, with its pause, decay and seek applied. One that
   waits for a global beat G starts once the global clock, run on to now,
   has reached it, at :start-beat plus how far the clock is past G, so its
   beats sit on the global grid."
  [runs global k intent now-ms g]
  (let [G (:at-global-beat intent)
        run (or (get runs (:run intent))
                (cue-timing/start-timing now-ms (effective-beats global)
                                         {:timeline? (:timeline? intent)
                                          :start-beat (cond-> (double (or (:start-beat intent) 0.0))
                                                        (number? G) (+ (- (double g) (double G))))}))
        run (cond-> (assoc run
                           :cell k
                           :paused? (boolean (:paused? intent)))
              (and (:timeline? intent) (not (:timeline? run)))
              (assoc :timeline? true :phase-offset 0.0 :phase-offset-target 0.0)
              (:decay-beats intent)
              (assoc :decay-beats (double (:decay-beats intent)) :hold? (boolean (:hold? intent))))
        {:keys [id beat]} (:seek intent)]
    (if (and (some? id) (not= id (:seek-id run)))
      (-> run
          (cue-timing/seek (or beat 0.0))
          (assoc :seek-id id))
      run)))

(defn- reconcile-runs
  "Runs for exactly the intents in app state: new ones start, moved ones keep
   their position, the rest go. Cues driven by timecode are the chase's."
  [runtime state now-ms]
  (let [{:keys [runs global]} runtime
        g (global-now global (double (or (ex/bpm state) 120.0)) now-ms)]
    (assoc runtime :runs
           (reduce-kv (fn [acc k intent]
                        (if (or (nil? (:run intent)) (chased? intent (shows/cue-at state k)) (waits? runs intent g))
                          acc
                          (assoc acc (:run intent) (run-for runs global k intent now-ms g))))
                      {}
                      (or (get-in state [:playback :active-cues]) {})))))

(def ^:private no-loop {:enabled? false :start 0.0 :duration 4.0})

(defn- recorded-key
  "The key of the show a recording session records in state, while that
   show doesn't loop: it plays on past its end until the session's last
   pass is written (02-record.md §4), as an empty show must to be recorded
   into at all."
  [state]
  (when-let [{:keys [key show-id]} (recording/session state)]
    (when-not (get-in state [:chains :shows show-id :loop :enabled?])
      key)))

(defn- advance-run
  "run one tick on to now-ms, at its cue's tempo, loop and timeline length
   (none for the show a session records, recorded-key)."
  [run state bpm resync-rate now-ms past-end]
  (let [chain (shows/cue-at state (:cell run))]
    (cue-timing/update-cue-timing run now-ms (playback/cue-bpm chain bpm) resync-rate
                                  (get chain :loop no-loop)
                                  (when (and (:timeline? run) chain)
                                    (if (= past-end (:cell run))
                                      {:length nil}
                                      (playback/timeline-cfg chain))))))

(defn- advance
  "Every clock to now-ms: the global clock and the pulse clock at the global
   BPM, each run at its cue's tempo, loop and timeline length. A run that
   throws, at a value in its cue the coercions don't take (cue-timing/finite,
   playback/cue-bpm), stays where it is, its clock at now-ms so that it goes
   on from there once it can, and the others advance as ever: :failed is
   {key message} of the runs that threw at this tick, absent when none did
   (chase adds its followers'; review 03 #4)."
  [runtime state bpm now-ms]
  (let [resync-rate (ex/resync-rate state)
        failed (volatile! nil)
        past-end (recorded-key state)
        runs (update-vals (:runs runtime)
                          (fn [run]
                            (try
                              (advance-run run state bpm resync-rate now-ms past-end)
                              (catch Throwable e
                                (vswap! failed assoc (:cell run) (output-errors/message e))
                                (assoc run :last-frame-time now-ms)))))
        rt (-> runtime
               (update :global cue-timing/update-global-clock now-ms bpm resync-rate)
               (update :pulse-clock cue-timing/update-global-clock now-ms bpm resync-rate)
               (assoc :runs runs))]
    (if-let [f @failed]
      (assoc rt :failed f)
      (dissoc rt :failed))))

(defn- document-id
  "The show open in state ([:project :document-id], state.domains)."
  [state]
  (get-in state [:project :document-id]))

(defn- free-to-start?
  "May timecode start the transport of state: it plays, or nothing is held
   in it (Stop holds the intents it stopped)."
  [state]
  (or (true? (get-in state [:playback :playing?]))
      (empty? (get-in state [:playback :active-cues]))))

(defn- current-episode?
  "Is the chase of timing at key k still the cue k plays in state: the same
   show, and the cue's current version (playback/source-version, nil once
   it doesn't follow)?"
  [state k timing]
  (let [[doc at version] (:chase-id timing)]
    (and (some? version)
         (= at k)
         (= doc (document-id state))
         (= version (playback/source-version state k)))))

(defn- djlink-deck
  "The deck a CDJ episode belongs to, from the tick's CDJ inputs: [driving
   player, its track identity]. Another deck driving, or another track on
   it, is another episode; a seek or a loop on the same deck isn't."
  [djlink]
  [(:driving djlink) (:track djlink)])

(defn- same-source?
  "Is the episode timing still of its source as the tick's inputs give it:
   always for timecode, for the CDJs only while the same deck (djlink-deck)
   drives."
  [timing djlink]
  (or (not= :djlink (:source timing))
      (= (:deck timing) (djlink-deck djlink))))

(defn- chase-each
  "pb, the chase's {:active-cues …}, with each cue of cues that follows
   (follows?) chased by chase-cues on its own, given a map of that cue
   alone: one that throws, at a value in it no coercion takes (a
   :timeline/tc-start typed as text, a length or an anchor that isn't a
   number), goes dark, its key in failed with why, and the others are
   chased as ever (review 03 #4). It is reported while its source runs:
   with timecode stopped, its deck paused or another deck driving,
   chase-cues reads no beat from it (playback/apply-chase,
   apply-djlink-chase), so nothing throws. Its report then says it goes on
   again, the log says it recovered, and its source's next start logs it
   afresh, with its stack."
  [pb cues follows? chase-cues failed]
  (reduce-kv (fn [pb k cue]
               (if-not (follows? cue)
                 pb
                 (try
                   (chase-cues pb {k cue})
                   (catch Throwable e
                     (vswap! failed assoc k (output-errors/message e))
                     (update pb :active-cues dissoc k)))))
             pb
             (or cues {})))

(defn- chase
  "The chased cues one tick on (playback/apply-chase for the timelines
   following timecode, playback/apply-djlink-chase for those following the
   CDJs): from the episodes still of their cue (current-episode?: none of
   another show's, of a cue replaced or no longer following) and of their
   source (same-source?: a CDJ episode only while the same deck, with the
   same track, drives), every following timeline inside its window at its
   source's beat: a show's or, until the grid holds no timelines, a grid
   cell's (shows/playable-shows). An episode keeps its timing and
   :chase-id while timecode runs, freewheels or locates inside the window,
   or its deck plays, seeks or loops inside it; a cue entering it, again or
   for the first time, starts a new one at the source's beat, with
   :chase-id [document-id key version origin-ns tick] (the clock's :t0-ns
   and this tick's number), :source (:mtc or :djlink; a CDJ one also with
   :player, the driving deck, and :deck, djlink-deck) and :start, what may
   start the transport for it, as it was then: {:restart (the restart
   request's id) :allowed? (free-to-start?)}. One a press stopped
   ([:playback :chase-stopped], follow-up B7) goes on as the same episode,
   :stopped? true: it is neither drawn, positioned nor reported. A
   follower whose chase throws goes dark, its key added to :failed
   (chase-each)."
  [runtime state {:keys [mtc djlink]} bpm now-ms]
  (let [seed (into {} (filter (fn [[k timing]] (and (current-episode? state k timing)
                                                    (same-source? timing djlink))))
                   (:chase runtime))
        stopped (get-in state [:playback :chase-stopped])
        cues (shows/playable-shows state)
        failed (volatile! nil)
        chased (-> {:active-cues seed}
                   (chase-each cues playback/chases-mtc? #(playback/apply-chase %1 %2 mtc bpm now-ms) failed)
                   (chase-each cues playback/chases-djlink? #(playback/apply-djlink-chase %1 %2 djlink bpm now-ms) failed)
                   :active-cues)
        entry (fn [k]
                (merge {:chase-id [(document-id state) k (playback/source-version state k)
                                   (:t0-ns runtime) (inc (long (:tick runtime 0)))]
                        :start {:restart (get-in state [:playback :requests :restart :id])
                                :allowed? (free-to-start? state)}}
                       (if (playback/chases-djlink? (get cues k))
                         {:source :djlink :player (:driving djlink) :deck (djlink-deck djlink)}
                         {:source :mtc})))]
    (cond-> (assoc runtime :chase
                   (reduce-kv (fn [acc k timing]
                                (let [timing (if (:chase-id timing) timing (merge timing (entry k)))
                                      stopped? (= (:chase-id timing) (get stopped k))]
                                  (assoc acc k (if stopped? (assoc timing :stopped? true) (dissoc timing :stopped?)))))
                              chased
                              chased))
      @failed (update :failed merge @failed))))


;; Reports back to app state

(defn- chase-reports
  "One decision for each key timecode or app state says timecode is at:
   every chased key, every chase marker (one whose cue went too) and every
   run at a cue that follows timecode, in shows/key-order. On (:active?
   true) when an episode's marker isn't in app state yet: the marker to
   install, :chase-id, in place of the owner there, :expected-owner
   (playback/intent-owner); with the episode's :start authority. Off
   (:active? false) when no episode is there and app state still has a
   marker, or a run the following cue takes over. None for an ordinary
   cue's run or a key with no cue, nor for an episode a press stopped
   (:stopped?). Each names the
   show (:document-id) and the cue's version (:source-version, nil when it
   doesn't follow) it was decided for, never a beat or a time, so a retry
   is the same report and a changed owner a new one."
  [runtime state]
  (let [intents (or (get-in state [:playback :active-cues]) {})
        chase (:chase runtime)
        ks (sort shows/key-order
                 (distinct (concat (keys chase)
                                   (keep (fn [[k intent]]
                                           (when (or (:chasing? intent) (playback/chases? (shows/cue-at state k)))
                                             k))
                                         intents))))]
    (keep (fn [k]
            (let [{:keys [chase-id start stopped?]} (get chase k)
                  intent (get intents k)
                  owner (playback/intent-owner intent)
                  version (playback/source-version state k)
                  report {:event/type :show-clock/chase :cell k :document-id (document-id state)
                          :source-version version :expected-owner owner}]
              (cond
                chase-id (when (and (not stopped?) (not= owner [:chase chase-id]))
                           (assoc report :active? true :chase-id chase-id :start start))
                (:chasing? intent) (assoc report :active? false)
                (and (some? version) (some? (:run intent))) (assoc report :active? false))))
          ks)))

(defn- run-reports
  "A :show-clock/run-failed for each key whose run or chase threw at this
   tick (failed, the step's :failed: advance's and chase's), with why, and
   one with :message nil for each key of was (the tick before's) that
   doesn't now: it goes on again or went, or a follower's source stopped
   (chase-each). In shows/key-order."
  [failed was]
  (when (or (seq failed) (seq was))
    (for [k (sort shows/key-order (distinct (concat (keys failed) (keys was))))]
      {:event/type :show-clock/run-failed :cell k :message (get failed k)})))

(defn- pending-reports
  "What app state needs to hear now: runs that ended (a timeline at its end,
   a decay after its beats) while their intent is still there, each with the
   ids of the restart and seek that put it where it ended
   (cue-timing/position-ids of state, the snapshot this step applied),
   where timecode takes a key over or lets go of it (chase-reports), a
   zone map switch whose beat the global clock has reached (zones plan Z4:
   the tick routes by it already, and the report lands it in app state),
   a pattern pads' switch likewise (zones plan Z5), and the runs and
   followers that threw, or did at the tick before, failed-before
   (run-reports)."
  [runtime state failed-before]
  (let [intents (or (get-in state [:playback :active-cues]) {})
        pending (get-in state [:zone-map :pending])
        style-pending (get-in state [:pattern-pads :pending])
        beats (effective-beats (:global runtime))]
    (concat
     (when (and pending (number? (:at-beat pending)) (zone-maps/due? (:at-beat pending) beats))
       [{:event/type :show-clock/zone-map-due :id (:id pending) :map (:map pending)}])
     (when (and style-pending (number? (:at-beat style-pending)) (zone-maps/due? (:at-beat style-pending) beats))
       [{:event/type :show-clock/pattern-due :id (:id style-pending) :style (:style style-pending)}])
     (for [[run-id run] (:runs runtime)
           :when (and (:ended? run) (= run-id (get-in intents [(:cell run) :run])))]
       {:event/type :show-clock/cue-ended :cell (:cell run) :run run-id
        :position-ids (cue-timing/position-ids (:playback state) (:cell run))})
     (chase-reports runtime state)
     (run-reports (:failed runtime) failed-before))))

(defn due-reports
  "[sent' reports]: each of pending goes out unless the same report went out
   less than report-interval-ms ago, by sent ({report now-ms}, the memory of
   the reports of one kind: the step's :sent, the show clock's :vibe-sent).
   Reports that no longer hold are forgotten, so they go out at once if they
   come back."
  [sent pending now-ms]
  (reduce (fn [[sent' reports] report]
            (let [last-ms (get sent report)]
              (if (or (nil? last-ms) (>= (- (double now-ms) (double last-ms)) report-interval-ms))
                [(assoc sent' report now-ms) (conj reports report)]
                [(assoc sent' report last-ms) reports])))
          [{} []]
          pending))


;; The step

(defn- show-owners
  "{show-key owner} of the shows that play in runtime: a run's id, or a
   chase episode's :chase-id (one a press stopped plays nothing)."
  [runtime]
  (as-> {} m
    (reduce-kv (fn [m run-id run] (cond-> m (shows/play-key? (:cell run)) (assoc (:cell run) run-id)))
               m (:runs runtime))
    (reduce-kv (fn [m k timing] (cond-> m (and (shows/play-key? k) (not (:stopped? timing))) (assoc k (:chase-id timing))))
               m (:chase runtime))))

(defn- index-replays
  "Stage 7: each playing show's replay index (timeline.replay/index of the
   items that play: model/playing-items with its audition and, for the show
   a pass records, the pass's quiet layers), rebuilt only when its cue map
   or what plays of it changes (model/playing-key). A show that stops is
   dropped with its overrides; a new run or chase episode at its key clears
   them; a pass that recorded its look or bed clears :look when it ends, so
   the take plays back as recorded."
  [runtime state]
  (let [rec (:recording runtime)
        pass (recording/open-pass-quiet state rec)
        old (:replay runtime)
        replay (reduce-kv
                (fn [acc k owner]
                  (let [cue (shows/cue-at state k)
                        q (when (= k (:key rec)) pass)
                        opts {:audition (shows/audition-at state k) :pass q}
                        pk (model/playing-key cue opts)
                        was (get old k)
                        pass-n (when (and q (or (:fx? q) (:bed? q))) (:current rec))]
                    (assoc acc k (if (and was (identical? cue (:cue was)) (= pk (:playing was)))
                                   (if (and (= owner (:owner was)) (= pass-n (:pass-n was)))
                                     was
                                     (assoc was :owner owner :pass-n pass-n))
                                   {:cue cue :playing pk :owner owner :pass-n pass-n
                                    :index (when cue (replay/index cue (model/playing-items cue opts)))}))))
                {}
                (show-owners runtime))
        overridden (get-in runtime [:automation :overridden])
        overridden' (reduce-kv (fn [acc k ks]
                                 (let [now (get replay k)
                                       was (get old k)]
                                   (cond
                                     (nil? now) acc
                                     (and was (not= (:owner was) (:owner now))) acc
                                     (and (:pass-n was) (not= (:pass-n was) (:pass-n now)))
                                     (let [ks (disj ks :look)] (cond-> acc (seq ks) (assoc k ks)))
                                     :else (assoc acc k ks))))
                               {}
                               overridden)
        refs (get-in runtime [:automation :refs])
        refs' (reduce-kv (fn [acc k r]
                           (let [now (get replay k) was (get old k)]
                             (if (or (nil? now) (and was (not= (:owner was) (:owner now))))
                               acc
                               (assoc acc k r))))
                         {}
                         refs)]
    (cond-> (assoc runtime :replay replay)
      (not= overridden overridden') (assoc-in [:automation :overridden] overridden')
      (not= refs refs') (assoc-in [:automation :refs] refs'))))

(def ^:private ^:const override-delta
  "How far a fader moves from its ref before it hands a show's curve back
   (04 §7.7)."
  0.02)

(defn- fader-overrides
  "Stage 8 (P2, 04 §7.7): a playing show's fader curve handed back to the
   live fader once the fader (faders {slot v}, the tick's) moves more than
   override-delta from its ref: where it was when the show began, or at
   the last Re-Enable (refs per show; a slot with no value then takes its
   first one). A slot an open pass records on the show is never
   overridden, and its ref is taken again once the pass ends, so playing
   the take back plays the curve just recorded."
  [runtime state faders]
  (let [rec (:recording runtime)
        recorded (when (:current rec) (:slots (recording/open-pass-quiet state rec)))
        rec-key (:key rec)
        {:keys [refs overridden]} (:automation runtime)
        step (fn [[refs overridden :as acc] k {:keys [index]}]
               (let [slots (:slots index)
                     mine (when (= k rec-key) recorded)]
                 (if (and (empty? slots) (empty? mine))
                   acc
                   (reduce (fn [[refs overridden] slot]
                             (let [v (get faders slot)
                                   ref (get-in refs [k slot])]
                               (cond
                                 (contains? mine slot)
                                 [(cond-> refs ref (update k dissoc slot))
                                  (cond-> overridden
                                    (contains? (get overridden k) slot)
                                    (as-> o (let [ks (disj (get o k) slot)]
                                              (if (seq ks) (assoc o k ks) (dissoc o k)))))]
                                 (nil? v) [refs overridden]
                                 (nil? ref) [(assoc-in refs [k slot] v) overridden]
                                 (and (> (Math/abs (- (double v) (double ref))) override-delta)
                                      (not (contains? (get overridden k) slot)))
                                 [refs (update overridden k (fnil conj #{}) slot)]
                                 :else [refs overridden])))
                           acc
                           (into (set slots) mine)))))
        [refs' overridden'] (reduce-kv step [refs overridden] (:replay runtime))]
    (cond-> runtime
      (not (identical? refs refs')) (assoc-in [:automation :refs] refs')
      (not (identical? overridden overridden')) (assoc-in [:automation :overridden] overridden'))))

(defn- stamp-pulses
  "The presses in app state stamped on the pulse clock, as it is now."
  [runtime state]
  (update runtime :pulses pulses/stamp (get-in state [:playback :pulses]) (:pulse-clock runtime)))

(defn step
  "Show time one tick on, at now-ms (fractional milliseconds on the clock's
   monotonic time base), from app state's intents, requests and presses and
   the chase sources' inputs (nil for none):
     {:mtc     the MTC position (laser-show.input.mtc/position), or nil
      :djlink  the CDJs (rekordbox plan R5), or nil:
               {:positions  {player entry} (input.djlink/positions)
                :driving    the player driving the lasers ([:backend :djlink
                            :driving], decks/driving), or nil
                :show-key   the playback key of its show (shows/play-key of
                            its deck's :show-id), or nil
                :track      its deck's track identity (a new one is a new
                            episode)
                :latency-ms [:config :djlink :latency-ms]
                :now-ns     the tick's System/nanoTime, where positions are
                            read (decks/position-at)}}
   Pure: returns {:runtime r :reports [event …]}. In order:
   1. requests not applied yet (restart, align, shift);
   2. runs: started, moved, paused, seeked or dropped to match the intents;
   3. every clock advanced to now-ms (advance: a run that throws stays where
      it is, and the others go on);
   4. the presses stamped on the pulse clock (pulses/stamp), so a press and
      the cue it starts reach the render at the same tick;
   5. the timelines following timecode or the CDJs set from them (chase):
      an episode only while its show and its cue's version are app
      state's, so a cue removed, replaced or no longer following is gone
      from this tick on; a follower that throws goes dark, and the others
      go on;
   6. the recording session's step (recording/clock-step, 02a §4): where
      its passes close and open, the stamps of what was logged since, its
      fader samples (inputs' :wall-ms, the wall clock read with the tick's
      state, and :faders, the tick's fader values), and its reports; with
      no session, Capture's global stamps of the always-on log
      (recording/capture-step, :capture);
   7. each playing show's replay index (index-replays), after the
      session's step so it sees this tick's pass;
   8. the fader curves a fader move hands back (fader-overrides, from
      inputs' :faders);
   9. reports for app state, each at most every report-interval-ms.
   runtime's :t0-ns, the clock's monotonic origin, and :tick name a new
   episode: step reads no clock and makes no random id."
  [runtime state inputs now-ms]
  (let [bpm (double (or (ex/bpm state) 120.0))
        rt (-> runtime
               (apply-requests (get-in state [:playback :requests]))
               (reconcile-runs state now-ms)
               (advance state bpm now-ms)
               (stamp-pulses state)
               (chase state inputs bpm now-ms)
               (update :tick inc))
        [rec rec-reports] (if (or (:recording rt) (recording/session state))
                            (recording/clock-step (:recording rt) state rt
                                                  {:wall-ms (:wall-ms inputs) :now-ms now-ms :bpm bpm
                                                   :faders (:faders inputs)})
                            [nil nil])
        rt (assoc rt :recording rec)
        rt (assoc rt :capture (recording/capture-step (:capture rt) state rt (:wall-ms inputs) now-ms))
        rt (-> (index-replays rt state)
               (fader-overrides state (:faders inputs)))
        [sent reports] (due-reports (:sent rt) (cond-> (pending-reports rt state (:failed runtime))
                                                 (seq rec-reports) (concat rec-reports))
                                    now-ms)]
    {:runtime (assoc rt :sent sent)
     :reports reports}))


;; Readers

(defn pulse-view
  "What tap reactions see of the presses in runtime (pulses/view): their
   ages on the pulse clock, by source."
  [runtime]
  (pulses/view (:pulses runtime) (:pulse-clock runtime)))

(defn positions
  "{key beats} of every run and chased cue in runtime, but an episode a
   press stopped (:stopped?, chase)."
  [runtime]
  (into {}
        (concat (map (fn [run] [(:cell run) (:accumulated-beats run)]) (vals (:runs runtime)))
                (keep (fn [[k timing]] (when-not (:stopped? timing) [k (:accumulated-beats timing)])) (:chase runtime)))))

(defn chase-sources
  "{key source} of every chased cue in runtime but an episode a press
   stopped: source :mtc (timecode drives it) or :djlink (a CDJ does)."
  [runtime]
  (into {} (keep (fn [[k timing]] (when-not (:stopped? timing) [k (:source timing :mtc)])))
        (:chase runtime)))

(defn djlink-player
  "The player whose track drives a chased cue in runtime (a CDJ episode
   not stopped), or nil."
  [runtime]
  (some (fn [timing] (when (and (= :djlink (:source timing)) (not (:stopped? timing)))
                       (:player timing)))
        (vals (:chase runtime))))

(defn djlink-inputs
  "The CDJ inputs step reads (its :djlink, see there) from app state's
   [:backend :djlink] (the driving deck, its show and track) and
   [:config :djlink :latency-ms], positions (input.djlink/positions) and
   now-ns. Only lookups: no matching, no strings (the show clock calls it
   60 times a second)."
  [state positions now-ns]
  (let [{:keys [driving decks]} (get-in state [:backend :djlink])
        deck (when (some? driving) (get decks driving))
        show-id (:show-id deck)]
    {:positions positions
     :driving (when (some? show-id) driving)
     :show-key (when (some? show-id) (shows/play-key show-id))
     :track (:track deck)
     :latency-ms (get-in state [:config :djlink :latency-ms] 0)
     :now-ns now-ns}))

(defn active-runs
  "The cues to render: [{:cell :run :cue-chain :cue-timing} …], :cell the
   playback key and :cue-chain the cue it plays (shows/cue-at), in the order
   of app state's intents, and on a show that replays something :replay
   {:index :overridden} (index-replays; what an operator's input handed
   back). Runs the clock hasn't started yet, ended runs and chains without
   items are left out, and so is the live bed's run while a playing show
   plays a recorded bed and no operator's input handed it back (R-8, Q-R10
   A: the run keeps its position, so the bed comes back in time). A chased
   cue takes its intent's place, or goes last (in shows/key-order) while
   app state has no chasing intent for it yet, unless a press stopped its
   episode (:stopped?, chase)."
  ([state] (active-runs state @!runtime))
  ([state {:keys [runs chase replay automation]}]
   (let [intents (or (get-in state [:playback :active-cues]) {})
         overridden (:overridden automation)
         entry (fn [k run-id timing]
                 (let [chain (shows/cue-at state k)]
                   (when (and timing (not (:ended? timing)) (seq (:items chain)))
                     (if-let [index (get-in replay [k :index])]
                       {:cell k :run run-id :cue-chain chain :cue-timing timing
                        :replay {:index index :overridden (get overridden k #{})}}
                       {:cell k :run run-id :cue-chain chain :cue-timing timing}))))
         from-intents (u/keepv (fn [[k intent]]
                                 (cond
                                   (:chasing? intent) (entry k nil (get chase k))
                                   (playback/chases? (shows/cue-at state k)) nil
                                   :else (entry k (:run intent) (get runs (:run intent)))))
                               intents)
         chased-later (keep (fn [k]
                              (when-not (or (:chasing? (get intents k)) (:stopped? (get chase k)))
                                (entry k nil (get chase k))))
                            (sort shows/key-order (keys chase)))
         entries (into from-intents chased-later)
         bed-run (get-in state [:vibe-runtime :voices :bed :run])
         bed-off? (and (some? bed-run)
                       (some (fn [{:keys [replay]}]
                               (and (:bed? (:index replay)) (not (contains? (:overridden replay) :look))))
                             entries))]
     (if bed-off?
       (filterv #(not= bed-run (:run %)) entries)
       entries))))

(defn global-clock
  "The global clock (beat indicator, global effects)."
  []
  (:global @!runtime))

(defn global-beats
  "The global clock's effective beats, in runtime (default: !runtime)."
  (^double [] (global-beats @!runtime))
  (^double [runtime] (effective-beats (:global runtime))))

(defn cue-beats
  "Where snapshot (latest) has the cue at key k, in beats, or nil when it isn't
   playing."
  [snapshot k]
  (get (:positions snapshot) k))

(defn chase-id
  "The :chase-id of the timecode episode runtime (default: !runtime, one
   read) chases at key k, or nil when it chases nothing there."
  ([k] (chase-id @!runtime k))
  ([runtime k] (get-in runtime [:chase k :chase-id])))


;; The newest tick, and the signal the engines wait on

(def ^:const STALE_MS
  "After this long without a tick, engines send empty frames and report
   \"Show clock stalled\" (decision S3)."
  250)

(defonce ^:private monitor (Object.))

(defonce ^{:private true
           :doc "The newest tick's snapshot, nil before the first: {:tick :at-ns :playing? :cues
                 [{:cell :run :zone-frames}] :positions {key beats} :chase-sources {key
                 :mtc|:djlink} (chase-sources: what drives each chased key that draws)
                 :djlink-player (djlink-player: the CDJ whose track drives one, or nil)
                 :pulses (pulse-view)
                 :faders {slot value} (vibes.faders/fader-values) :routing (routing.rig/routing:
                 every ref's lasers and each laser's halves, scan rate and fit, which the
                 engines compose from) :engine-inputs (multi-engine/engine-inputs: each
                 laser's calibration and safety zone, the test pattern, Identify, BLACKOUT
                 and the tick's wall clock, all from the tick's read of app state)
                 :projector-ctx :composed {pid (delay …)} (frame-service/laser-frames:
                 each laser's composed and fit-guarded frame, which its engine and
                 its preview cell share) :preview (delay …) :render-us
                 :automation {slot value} (show-clock/show-automation: the value of each
                 fader slot a playing show's curve drives and no fader move handed back,
                 for the meters' \"· show\"; nil when none drives one)
                 :recording (the runtime's :recording: a session's passes and
                 stamps, its :state :count-in, :waiting or :recording and
                 :count-in-at, for the editor's overlay and readout; nil without one)}."}
  !snapshot
  (atom nil))

(defonce ^:private ^AtomicLong tick-counter (AtomicLong.))

(defonce ^:private !clock-running? (atom false))

(defn publish!
  "Make snapshot the newest tick, numbered with the next :tick (never reset,
   so a tick an engine has seen stays older than every later one), and wake
   every engine waiting in frame-signal. Returns the published snapshot."
  [snapshot]
  (locking monitor
    (let [published (assoc snapshot :tick (.incrementAndGet tick-counter))]
      (reset! !snapshot published)
      (.notifyAll ^Object monitor)
      published)))

(defn latest
  "The newest tick's snapshot, or nil before the first tick."
  []
  @!snapshot)

(defn reset-runtime!
  "Forget show time and the newest tick (tests, app/start-test!). Given app
   state (show-clock/start!), the requests already in it count as applied
   and its presses as stamped, so restarting the clock replays neither."
  ([] (reset-runtime! nil))
  ([state]
   (reset! !runtime (assoc initial-runtime
                           :applied (request-ids state)
                           :pulses (pulses/seed (get-in state [:playback :pulses]))))
   (reset! !snapshot nil)
   nil))

(defn stale?
  "Was snapshot published more than STALE_MS before now-ns?"
  [snapshot now-ns]
  (> (- (long now-ns) (long (:at-ns snapshot))) (* STALE_MS 1000000)))

(defn global-beats-at
  "Where the global clock of runtime (one read of !runtime) is at now-ns
   (System/nanoTime: the clock's time base, and Link's), at bpm (app
   state's, the tempo it runs at): {:current (its effective beats)
   :settled (where they end once its phase offset has glided onto its
   target)}, its last tick's run on to now-ns. nil before its first tick,
   or when that tick is more than STALE_MS old (the clock isn't running).
   Beat alignment with Link reads it (input.link)."
  [runtime bpm now-ns]
  (let [{:keys [t0-ns global]} runtime
        {:keys [accumulated-beats phase-offset phase-offset-target last-frame-time]} global]
    (when (and t0-ns last-frame-time)
      (let [since-ms (- (/ (- (long now-ns) (long t0-ns)) 1e6) (double last-frame-time))]
        (when (<= since-ms STALE_MS)
          (let [beats (+ (double (or accumulated-beats 0.0)) (* since-ms (/ (double bpm) 60000.0)))]
            {:current (+ beats (double (or phase-offset 0.0)))
             :settled (+ beats (double (or phase-offset-target 0.0)))}))))))

(defn set-clock-running!
  "Whether a clock thread is running (show-clock/start! and stop!). While it
   isn't, engines pace themselves."
  [running?]
  (locking monitor
    (reset! !clock-running? (boolean running?))
    (.notifyAll ^Object monitor)))

(defn- newest-tick ^long []
  (long (or (:tick @!snapshot) 0)))

(def ^:private ^:const max-wait-ns
  "Longest single wait, so a waiting engine notices it is stopping."
  5000000)

(defn- await-tick
  "Wait until a tick newer than seen exists, deadline-ns passes, the clock
   stops or (keep-waiting?) is false. The check and the wait are under the
   monitor publish! notifies, so a tick can't slip in between."
  [seen deadline-ns keep-waiting?]
  (let [seen (long seen)
        deadline-ns (long deadline-ns)
        running? @!clock-running?]
    (locking monitor
      (loop []
        (let [remaining (- deadline-ns (System/nanoTime))]
          (when (and (<= (newest-tick) seen)
                     (pos? remaining)
                     (= running? @!clock-running?)
                     (keep-waiting?))
            (let [wait-ns (min remaining max-wait-ns)]
              (.wait ^Object monitor (quot wait-ns 1000000) (int (rem wait-ns 1000000))))
            (recur)))))))

(def frame-signal
  "What an engine paces itself by while the clock runs
   (streaming-engine/create-engine :frame-signal):
   - :tick, the newest tick's number (0 before the first);
   - :running?, whether a clock thread is running;
   - :await [seen deadline-ns keep-waiting?], see await-tick."
  {:tick (fn [] (newest-tick))
   :running? (fn [] @!clock-running?)
   :await (fn [seen deadline-ns keep-waiting?] (await-tick seen deadline-ns keep-waiting?))})
