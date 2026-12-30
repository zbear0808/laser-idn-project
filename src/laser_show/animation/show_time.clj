(ns laser-show.animation.show-time
  "Show time: the global clock, every playing cue and the newest tick's
   frames. The show clock thread is the only writer: 60 times a second it
   steps !runtime from app state's intents, requests and presses
   ([:playback]) and a ruler drag's scrub!, renders and publishes; engines
   wait on frame-signal. What the clock learns goes back to app state as
   events (step's :reports)."
  (:require [laser-show.animation.cue-timing :as cue-timing]
            [laser-show.animation.modulation :as mod]
            [laser-show.animation.pulses :as pulses]
            [laser-show.backend.output-errors :as output-errors]
            [laser-show.common.timing :as timing]
            [laser-show.common.util :as u]
            [laser-show.state.extractors :as ex]
            [laser-show.timeline.model :as model]
            [laser-show.timeline.playback :as playback]
            [laser-show.timeline.recording :as recording]
            [laser-show.timeline.recording-capture :as recording-capture]
            [laser-show.timeline.replay :as replay]
            [laser-show.timeline.shows :as shows])
  (:import [java.util.concurrent.atomic AtomicLong]))

(set! *warn-on-reflection* true)
(set! *unchecked-math* :warn-on-boxed)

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
                 :replay {show-key {:cue :playing :owner :pass-n :cfg :index :params}} (index-replays:
                 each playing show's replay index, timeline.replay/index, its param
                 index, timeline.replay/param-index, and what they were built from)
                 :automation {:refs {show-key {slot v}} :overridden {show-key
                 #{:look slot}}} (what an operator's input or a fader move
                 handed back to the live vibe and faders, and where each fader
                 was when its show began)
                 :routing-cache {:inputs :routing} (the last routing and what it
                 was worked out from, routing.rig/cached-routing)
                 :preset-frames (services.frame-service/preset-frames: the
                 untimed preset frames the last tick drew, the next tick's memo;
                 never in the snapshot)
                 :chain-frames (services.frame-service/chain-frames: the static
                 item and group chains the last tick ran, kept as :preset-frames
                 is)
                 :midi-beat {:grid :offset :checked-ms} (while a MIDI Clock is
                 followed: which of its grids the beat is kept on, the app's beats
                 less the clock's, and the last check, none since a restart; a
                 Retrigger forgets it all)}. Only the show
                 clock thread writes it (show-clock/tick! in tests)."}
  !runtime
  (atom initial-runtime))

(def status-paths
  "Where app state holds the show clock's status (:show-clock/status), what
   views show a few times a second: :cue-warnings, :midi-clock and the rest."
  {:timecode [:backend :timecode]
   :midi-clock [:backend :input :midi :clock]
   :cue-warnings [:backend :streaming :cue-warnings]
   :automation [:playback :automation]})

(defn app-status
  "The show clock's status as app state holds it."
  [state]
  (update-vals status-paths #(get-in state %)))

(def frame-stats-interval-ms
  "The show clock asks for new frame stats (its snapshot's :frame-stats,
   worked out on a thread of their own) at most this often, and the views
   that show them redraw at most this often."
  250)

(def ^:const report-interval-ms
  "The same report, or status, goes back to app state at most this often
   while app state still differs."
  250.0)

(defn- effective-beats ^double [clock]
  (double (:effective-beats clock)))

(defn- settled-beats
  ^double [{:keys [phase-offset phase-offset-target] :as clock}]
  (+ (effective-beats clock) (- (double phase-offset-target) (double phase-offset))))

(def ^:private request-kinds [:restart :align :shift :look-touch :re-enable])

(defn- hands-back?
  [index]
  (boolean (or (:look? index) (:bed? index))))

(defn request-ids
  "{kind id} of the requests in state that have an id."
  [state]
  (into {} (keep (fn [kind]
                   (when-some [id (get-in state [:playback :requests kind :id])]
                     [kind id])))
        request-kinds))

(defn shift-beats
  "runtime with the global clock's phase target offset beats from its phase
   now (input.link/beat-correction), and every run's moved by as much, its own
   glide to the beat kept; a timeline's isn't."
  [runtime offset]
  (let [{:keys [phase-offset phase-offset-target]} (:global runtime)
        delta (- (+ (double phase-offset) (double offset)) (double phase-offset-target))
        move (fn [timing] (update timing :phase-offset-target #(+ (double %) delta)))]
    (-> runtime
        (update :global move)
        (update :runs update-vals #(if (:timeline? %) % (move %))))))

(defn- apply-request
  [runtime kind request]
  (case kind
    :restart (if (= :all (:keep request))
               runtime
               (-> (cond
                     (:new-beat? request) (dissoc runtime :midi-beat)
                     (:midi-beat runtime) (update runtime :midi-beat dissoc :checked-ms)
                     :else runtime)
                   (update :global cue-timing/reset-global-clock)
                   (update :runs update-vals cue-timing/reset-cue-timing)))
    :align (-> runtime
               (update :global cue-timing/align-global-clock-phase)
               (update :runs update-vals cue-timing/align-cue-timing-phase))
    :shift (shift-beats runtime (:offset request))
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

(defn- chased?
  [intent cue]
  (or (:chasing? intent) (playback/chases? cue)))

(defn- global-now
  ^double [global bpm now-ms]
  (let [last-ms (:last-frame-time global)]
    (+ (effective-beats global)
       (if (number? last-ms)
         (* (max 0.0 (- (double now-ms) (double last-ms))) (/ (double bpm) 60000.0))
         0.0))))

(defn- waits?
  [runs intent g]
  (and (number? (:at-global-beat intent))
       (nil? (get runs (:run intent)))
       (< (double g) (double (:at-global-beat intent)))))

(defn- run-for
  [runs global k intent now-ms g]
  (let [G (:at-global-beat intent)
        run (or (get runs (:run intent))
                (cue-timing/start-timing now-ms (settled-beats global)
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
        {:keys [id beat restart?]} (:seek intent)]
    (if (and (some? id) (not= id (:seek-id run)))
      (assoc (if restart?
               (cue-timing/restart run (settled-beats global))
               (cue-timing/seek run beat))
             :seek-id id)
      run)))

(defn- reconcile-runs
  [runtime state now-ms]
  (let [{:keys [runs global]} runtime
        g (global-now global (ex/bpm state) now-ms)]
    (assoc runtime :runs
           (reduce-kv (fn [acc k intent]
                        (if (or (nil? (:run intent)) (chased? intent (shows/cue-at state k)) (waits? runs intent g))
                          acc
                          (assoc acc (:run intent) (run-for runs global k intent now-ms g))))
                      {}
                      (ex/active-cues state)))))

(defn- recorded-key
  [state]
  (when-let [{:keys [key show-id]} (recording/session state)]
    (when-not (model/loop-of (get-in state [:chains :shows show-id]))
      key)))

(defn cue-speed
  "How fast a grid cue's own clock runs against the global one: its :speed,
   a number read in 0.25..4, or a knob (modulation/knob?) at input-values,
   read the same; 1.0 when it has none or it isn't a number or a knob."
  ^double [chain input-values]
  (let [v (:speed chain)]
    (cond
      (number? v) (cue-timing/finite-in v 0.25 4.0 1.0)
      (and (mod/knob? v) (not-any? map? (vals v)))
      (cue-timing/finite-in (mod/resolve-param v (mod/make-context {:input-values input-values})) 0.25 4.0 1.0)
      :else 1.0)))

(defn- sped
  [out run speed]
  (let [before (:accumulated-ms run)
        after (:accumulated-ms out)]
    (if (and (number? before) (number? after))
      (assoc out :accumulated-ms (+ (double before) (* (double speed) (- (double after) (double before)))))
      out)))

(defn- show-cfg
  [indexed cue]
  (if (and indexed (identical? cue (:cue indexed)))
    @(:cfg indexed)
    (playback/timeline-cfg cue)))

(defn- advance-run
  [run state indexed bpm resync-rate now-ms past-end input-values]
  (let [chain (shows/cue-at state (:cell run))
        speed (if (:timeline? run) 1.0 (cue-speed chain input-values))
        cue-bpm (playback/cue-bpm chain bpm)
        out (cue-timing/update-cue-timing run now-ms (if (== 1.0 speed) cue-bpm (* speed (double cue-bpm))) resync-rate
                                          (get chain :loop model/empty-loop)
                                          (when (and (:timeline? run) chain)
                                            (if (= past-end (:cell run))
                                              {:length nil}
                                              (show-cfg indexed chain))))]
    (if (== 1.0 speed) out (sped out run speed))))

(defn- advance
  [runtime state bpm now-ms input-values]
  (let [resync-rate (ex/resync-rate state)
        failed (volatile! nil)
        past-end (recorded-key state)
        runs (update-vals (:runs runtime)
                          (fn [run]
                            (try
                              (advance-run run state (get-in runtime [:replay (:cell run)]) bpm resync-rate now-ms past-end input-values)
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
  [state]
  (get-in state [:project :document-id]))

(defn- free-to-start?
  [state]
  (or (true? (get-in state [:playback :playing?]))
      (empty? (get-in state [:playback :active-cues]))))

(defn- current-episode?
  [state k timing]
  (let [[doc at version] (:chase-id timing)]
    (and (some? version)
         (= at k)
         (= doc (document-id state))
         (= version (playback/source-version state k)))))

(defn- djlink-deck
  [djlink]
  [(:driving djlink) (:track djlink)])

(defn- same-source?
  [timing djlink]
  (or (not= :djlink (:source timing))
      (= (:deck timing) (djlink-deck djlink))))

(defn- chase-each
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
             cues))

(defn- chase
  [runtime state {:keys [timecode djlink]} bpm now-ms]
  (let [seed (into {} (filter (fn [[k timing]] (and (current-episode? state k timing)
                                                    (same-source? timing djlink))))
                   (:chase runtime))
        stopped (get-in state [:playback :chase-stopped])
        cues (shows/playable-shows state)
        failed (volatile! nil)
        chased (-> {:active-cues seed}
                   (chase-each cues playback/chases-mtc? #(playback/apply-chase %1 %2 timecode bpm now-ms) failed)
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

(defn- chase-reports
  [runtime state]
  (let [intents (ex/active-cues state)
        chase (:chase runtime)
        ks (sort (shows/key-order state)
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
  [state failed was]
  (when (or (seq failed) (seq was))
    (for [k (sort (shows/key-order state) (distinct (concat (keys failed) (keys was))))]
      {:event/type :show-clock/run-failed :cell k :message (get failed k)})))

(defn- pending-reports
  [runtime state failed-before]
  (let [intents (ex/active-cues state)]
    (concat
     (for [[run-id run] (:runs runtime)
           :when (and (:ended? run) (= run-id (get-in intents [(:cell run) :run])))]
       {:event/type :show-clock/cue-ended :cell (:cell run) :run run-id
        :position-ids (cue-timing/position-ids (:playback state) (:cell run))})
     (chase-reports runtime state)
     (run-reports state (:failed runtime) failed-before))))

(defn due-reports
  "[sent' reports]: each of pending unless the same report went out less
   than report-interval-ms before now-ms by sent ({report ms}); a report
   that no longer holds is forgotten."
  [sent pending now-ms]
  (reduce (fn [[sent' reports] report]
            (let [last-ms (get sent report)]
              (if (or (nil? last-ms) (>= (- (double now-ms) (double last-ms)) report-interval-ms))
                [(assoc sent' report now-ms) (conj reports report)]
                [(assoc sent' report last-ms) reports])))
          [{} []]
          pending))

(defn- show-owners
  [runtime]
  (as-> {} m
    (reduce-kv (fn [m run-id run] (cond-> m (shows/play-key? (:cell run)) (assoc (:cell run) run-id)))
               m (:runs runtime))
    (reduce-kv (fn [m k timing] (cond-> m (and (shows/play-key? k) (not (:stopped? timing))) (assoc k (:chase-id timing))))
               m (:chase runtime))))

(defn- index-replays
  [runtime state]
  (let [rec (:recording runtime)
        pass (recording/open-pass-quiet state rec)
        old (:replay runtime)
        replay (reduce-kv
                (fn [acc k owner]
                  (let [cue (shows/cue-at state k)
                        q (when (= k (:key rec)) pass)
                        opts (assoc (shows/play-opts state k) :pass q)
                        pk (model/playing-key cue opts)
                        was (get old k)
                        pass-n (when (and q (or (:fx? q) (:bed? q))) (:current rec))]
                    (assoc acc k (if (and was (identical? cue (:cue was)) (= pk (:playing was)))
                                   (if (and (= owner (:owner was)) (= pass-n (:pass-n was)))
                                     was
                                     (assoc was :owner owner :pass-n pass-n))
                                   (let [playing (when cue (model/playing-items cue opts))]
                                     {:cue cue :playing pk :owner owner :pass-n pass-n
                                      :cfg (when cue (delay (playback/timeline-cfg cue)))
                                      :index (when cue (replay/index cue playing (:slots q)))
                                      :params (when cue (replay/param-index cue))})))))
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
  0.02)

(defn- fader-overrides
  [runtime state faders]
  (let [rec (:recording runtime)
        recorded (when (:current rec) (:slots (recording/open-pass-quiet state rec)))
        rec-key (:key rec)
        {:keys [refs overridden]} (:automation runtime)
        step (fn [acc k {:keys [index]}]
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
  [runtime state]
  (update runtime :pulses pulses/stamp (get-in state [:playback :pulses]) (:pulse-clock runtime)))

(defn- scrubbed
  [runtime state {k :key beat :beat}]
  (let [run-id (get-in (ex/active-cues state) [k :run])]
    (if (and (contains? (:runs runtime) run-id)
             (nil? (recording/session state))
             (< (double beat) (shows/length-beats (shows/cue-at state k))))
      (update-in runtime [:runs run-id] cue-timing/seek beat)
      runtime)))

(defn step
  "{:runtime r :reports [event …]}: show time one tick on at now-ms, from app
   state and inputs' :timecode :djlink :faders :live :input-values :scrub. Pure:
   no clock read, no random id; a run or follower that throws stays put. A
   :scrub (take-scrub!) moves its show, playing or paused, but not while
   recording, where each move would end the pass, nor to its end, which would
   stop it."
  [runtime state inputs now-ms]
  (let [bpm (ex/bpm state)
        rt (-> runtime
               (apply-requests (get-in state [:playback :requests]))
               (reconcile-runs state now-ms)
               (scrubbed state (:scrub inputs))
               (advance state bpm now-ms (:input-values inputs))
               (stamp-pulses state)
               (chase state inputs bpm now-ms)
               (update :tick inc))
        [rec rec-reports] (if (or (:recording rt) (recording/session state))
                            (recording/clock-step (:recording rt) state rt
                                                  {:wall-ms (:wall-ms inputs) :now-ms now-ms :bpm bpm
                                                   :faders (:faders inputs) :live (:live inputs)})
                            [nil nil])
        rt (assoc rt :recording rec)
        rt (assoc rt :capture (recording-capture/capture-step (:capture rt) state rt (:wall-ms inputs) now-ms))
        rt (-> (index-replays rt state)
               (fader-overrides state (:faders inputs)))
        [sent reports] (due-reports (:sent rt) (cond-> (pending-reports rt state (:failed runtime))
                                                 (seq rec-reports) (concat rec-reports))
                                    now-ms)]
    {:runtime (assoc rt :sent sent)
     :reports reports}))

(defn pulse-view
  "What tap reactions see of the presses in runtime (pulses/view): their
   ages on the pulse clock, by source."
  [runtime]
  (pulses/view (:pulses runtime) (:pulse-clock runtime)))

(defn positions
  "{key beats} of every run and chased cue in runtime, but an episode a
   press stopped (:stopped?, chase)."
  [runtime]
  (-> {}
      (into (map (fn [run] [(:cell run) (:accumulated-beats run)])) (vals (:runs runtime)))
      (into (keep (fn [[k timing]] (when-not (:stopped? timing) [k (:accumulated-beats timing)]))) (:chase runtime))))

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
  "step's :djlink inputs from app state's [:backend :djlink], its latency,
   positions and now-ns: lookups only, as it runs every tick."
  [state positions now-ns]
  (let [{:keys [driving decks]} (get-in state [:backend :djlink])
        deck (when (some? driving) (get decks driving))
        show-id (:show-id deck)]
    {:positions positions
     :driving (when (some? show-id) driving)
     :show-key (when (some? show-id) (shows/play-key show-id))
     :track (:track deck)
     :latency-ms (get-in state [:config :djlink :latency-ms])
     :now-ns now-ns}))

(defn active-runs
  "The cues to render, [{:cell :run :cue-chain :cue-timing} …] in intent
   order, with :replay and :params for a show that replays or automates;
   unstarted, ended and empty runs left out, chased cues in their place."
  ([state] (active-runs state @!runtime))
  ([state {:keys [runs chase replay automation]}]
   (let [intents (ex/active-cues state)
         overridden (:overridden automation)
         entry (fn [k run-id timing]
                 (let [chain (shows/cue-at state k)]
                   (when (and timing (not (:ended? timing)) (seq (:items chain)))
                     (let [{:keys [index params]} (get replay k)]
                       (cond-> {:cell k :run run-id :cue-chain chain :cue-timing timing}
                         index (assoc :replay {:index index :overridden (get overridden k #{})})
                         params (assoc :params params))))))
         from-intents (u/keepv (fn [[k intent]]
                                 (cond
                                   (:chasing? intent) (entry k nil (get chase k))
                                   (playback/chases? (shows/cue-at state k)) nil
                                   :else (entry k (:run intent) (get runs (:run intent)))))
                               intents)
         chased-later (keep (fn [k]
                              (when-not (or (:chasing? (get intents k)) (:stopped? (get chase k)))
                                (entry k nil (get chase k))))
                            (sort (shows/key-order state) (keys chase)))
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

(def ^:const STALE_MS
  "After this long without a tick, engines send empty frames and report
   \"Show clock stalled\" (decision S3)."
  250)

(defonce ^:private monitor (Object.))

(defonce ^{:private true}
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

(defonce ^:private !scrub
  (atom nil))

(defn scrub!
  "Ask the next tick to move the show at key k to beat, while a drag is on its
   timeline's ruler: no event and no app state, so the UI doesn't render for
   it. A newer request replaces one no tick has taken."
  [k beat]
  (reset! !scrub {:key k :beat beat}))

(defn take-scrub!
  "The newest scrub! no tick has taken, {:key :beat}, or nil; given once."
  []
  (when @!scrub
    (first (reset-vals! !scrub nil))))

(defn reset-runtime!
  "Forget show time, the newest tick and a scrub! not taken (tests,
   app/start-test!). Given app state (show-clock/start!), the requests already
   in it count as applied and its presses as stamped, so restarting the clock
   replays neither."
  ([] (reset-runtime! nil))
  ([state]
   (reset! !runtime (assoc initial-runtime
                           :applied (request-ids state)
                           :pulses (pulses/seed (get-in state [:playback :pulses]))))
   (reset! !snapshot nil)
   (reset! !scrub nil)
   nil))

(defn snapshot-age-ms
  "snapshot's age in ms: the larger of its nano age and its wall-clock age
   (:engine-inputs :wall-ms; a sleeping Mac's nano time stops). A negative
   wall age (a clock stepped back) or a :wall-ms not finite counts as 0."
  ^long [snapshot now-ns now-wall-ms]
  (let [nano-ms (timing/nanos->ms (- (long now-ns) (long (:at-ns snapshot))))
        wall-ms (cue-timing/finite (get-in snapshot [:engine-inputs :wall-ms]))
        wall-age (if wall-ms (long (- (double now-wall-ms) (double wall-ms))) 0)]
    (max nano-ms wall-age)))

(defn stale?
  "Is snapshot-age-ms over STALE_MS at now-ns (System/nanoTime) and
   now-wall-ms (System/currentTimeMillis)? A wall clock stepped forward
   darkens one tick; one stepped back counts as fresh."
  [snapshot now-ns now-wall-ms]
  (> (snapshot-age-ms snapshot now-ns now-wall-ms) STALE_MS))

(def ^:const WAKE_GAP_MS
  "A gap this long between two of the show clock's iterations, on either
   clock, is a wake: the computer slept, or the app hung."
  5000)

(defn woke?
  "Is it WAKE_GAP_MS or more from prev to now, each {:nano-ns :wall-ms}, by
   either clock? A sleeping Mac's nano time stops, so the wall clock says it;
   a wall clock stepped back doesn't count. No prev (the first iteration): no."
  [prev now]
  (boolean
   (and prev
        (or (>= (timing/nanos->ms (- (long (:nano-ns now)) (long (:nano-ns prev)))) WAKE_GAP_MS)
            (>= (- (long (:wall-ms now)) (long (:wall-ms prev))) WAKE_GAP_MS)))))

(defn global-beats-at
  "{:current :settled}, the global clock's effective beats at now-ns
   (System/nanoTime) at bpm and where they settle once its phase glides; nil
   before its first tick or when that is over STALE_MS old."
  [runtime bpm now-ns]
  (let [{:keys [t0-ns global]} runtime
        {:keys [accumulated-beats phase-offset phase-offset-target last-frame-time]} global]
    (when (and t0-ns last-frame-time)
      (let [since-ms (- (/ (- (long now-ns) (long t0-ns)) 1e6) (double last-frame-time))]
        (when (<= since-ms STALE_MS)
          (let [beats (+ (double accumulated-beats) (* since-ms (/ (double bpm) 60000.0)))]
            {:current (+ beats (double phase-offset))
             :settled (+ beats (double phase-offset-target))}))))))

(defn set-clock-running!
  "Whether a clock thread is running (show-clock/start! and stop!). While it
   isn't, engines pace themselves."
  [running?]
  (locking monitor
    (reset! !clock-running? (boolean running?))
    (.notifyAll ^Object monitor)))

(defn- newest-tick ^long []
  (long (or (:tick @!snapshot) 0)))

(defn- await-tick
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
            (.wait ^Object monitor (quot remaining 1000000) (int (rem remaining 1000000)))
            (recur)))))))

(defn- wake-waiters!
  []
  (locking monitor
    (.notifyAll ^Object monitor)))

(def frame-signal
  "What an engine paces itself by: :tick (the newest tick's number), :running?, :wake!, and
   :await [seen deadline-ns keep-waiting?], which returns at a newer tick, a clock start or stop,
   the deadline, or a :wake! once keep-waiting? is false."
  {:tick (fn [] (newest-tick))
   :running? (fn [] @!clock-running?)
   :await (fn [seen deadline-ns keep-waiting?] (await-tick seen deadline-ns keep-waiting?))
   :wake! (fn [] (wake-waiters!))})
