(ns laser-show.services.show-clock
  "The show clock: one daemon thread, show-clock, ticking 60 times a second.
   It owns show time.

   Each tick (tick!):
   1. steps show time from app state's intents and requests, the MIDI
      timecode and the CDJs' positions (input.djlink/positions, with the
      driving deck and its show from [:backend :djlink]: show-time/step);
   2. works out the zone map in use at the tick's beats (a pending switch
      once its beat is reached, else the Map cycle's pick while one runs
      and isn't paused, routing.zone-maps/effective-map-id; the cycle's
      parameters see the tick's input values and presses, as the render's
      do), then the routing (routing.rig/cached-routing: which lasers each
      group and zone reaches, and each laser's halves, scan rate and fit
      settings), from the tick's state and before the render (spec 01 §5),
      the cached one while nothing it reads changed;
   3. renders every playing cue once (frame-service/generate-frames-by-zone),
      each in its own try, at its timing context and with one render context
      for the whole tick: the tick's one read of app state and of the input
      store (every tick, playing or not), the faders as their bindings now
      give them (vibes.faders/tick-inputs, looked up once for the cycle, the
      render and the meters), the presses tap reactions follow
      (show-time/pulse-view; calibration gets none), the global effects and
      what the zone stage reads (frame-service/render-context-with-inputs,
      zone-ctx: the routing's lasers, the pattern pads' style);
   4. publishes the result (show-time/publish!), which wakes every projector's
      engine: each composes its laser's frame from the tick's cues and
      routing and sends it on its own thread (backend/multi_engine.clj,
      routing/compose.clj). The snapshot also carries what the engines take
      from app state (multi-engine/engine-inputs: each laser's calibration
      and safety zone, the test pattern, Identify, BLACKOUT, the tick's wall
      clock), where each cue is,
      the presses (the Perform pads' pulse bars), where the faders are (the
      Perform tab's meters), and the preview as a delay
      that the screen forces (views/components/clock_view.clj draws it on
      each screen refresh);
   5. sends what it learned back as events: a timeline's end and a timecode
      chase (:show-clock/cue-ended, :show-clock/chase), a run it couldn't
      step or a follower it couldn't chase (:show-clock/run-failed),
      auto-advance's arm and
      advance (:vibe/arm, :vibe/advance: laser-show.vibes.rotation/due, on
      the tick's read of app state), a key held too long (:vibe/release
      :reason :watchdog: laser-show.vibes.watchdog/due), and the status views
      show a few times a second, the beat square, the frame stats, the MTC
      text and the cues too heavy for a laser (:show-clock/status), when app
      state doesn't have it yet. It writes app state no other way.

   Only app requires this namespace; tests call tick! by hand."
  (:require [clojure.tools.logging :as log]
            [laser-show.animation.cue-timing :as cue-timing]
            [laser-show.animation.effects :as effects]
            [laser-show.animation.show-time :as show-time]
            [laser-show.backend.multi-engine :as multi-engine]
            [laser-show.backend.output-errors :as output-errors]
            [laser-show.common.timing :as timing]
            [laser-show.events.core :as events]
            [laser-show.input.djlink :as djlink]
            [laser-show.input.mtc :as mtc]
            [laser-show.input.store :as input-store]
            [laser-show.profiling.frame-profiler :as profiler]
            [laser-show.profiling.jfr-profiler :as jfr]
            [laser-show.routing.compose :as compose]
            [laser-show.routing.rig :as rig]
            [laser-show.routing.zone-maps :as zone-maps]
            [laser-show.routing.zone-patterns :as zone-patterns]
            [laser-show.services.frame-service :as frame-service]
            [laser-show.state.core :as state]
            [laser-show.state.extractors :as ex]
            [laser-show.timeline.recording :as recording]
            [laser-show.timeline.shows :as shows]
            [laser-show.vibes.faders :as faders]
            [laser-show.vibes.rotation :as rotation]
            [laser-show.vibes.watchdog :as watchdog]))

(def ^:const TICK_HZ 60)

(def ^:private stats-interval-ms
  "The frame stats are recomputed at most this often (4 times a second)."
  250.0)


;; Rendering a tick

(defn- render-cue
  "One cue's {:cell :run :zone-frames}: its frames by target, its timing and
   render contexts as frame-service/cue-render gives them for the tick's
   render context, and a show's fader curves there (cue-render's
   :automation) as :automation when it has any. A throw in either, such as
   a saved loop or clip offset that isn't a number, is reported under
   [:render key] and costs only this cue: its :zone-frames are {}."
  [{:keys [cell run cue-chain] :as entry} bpm render-ctx]
  (try
    (let [{:keys [ctx render-ctx automation]} (frame-service/cue-render entry render-ctx bpm)
          zone-frames (frame-service/generate-frames-by-zone cue-chain ctx render-ctx)]
      (output-errors/ok! [:render cell])
      (cond-> {:cell cell :run run :zone-frames zone-frames}
        automation (assoc :automation automation)))
    (catch Throwable e
      (output-errors/report! [:render cell] e)
      {:cell cell :run run :zone-frames {}})))

(defn- show-automation
  "The snapshot's :automation {slot v}, for the meters: each slot's value
   in the first playing show (in shows/key-order) whose curve plays there
   and no fader move handed back. nil when none."
  [cues]
  (when-let [shows (seq (filter :automation cues))]
    (reduce (fn [acc {:keys [automation]}] (merge automation acc))
            {}
            (sort-by :cell shows/key-order shows))))

(defn- record-render!
  "The profiler sample and the JFR event for one tick's render."
  [cues render-ns global-effects]
  (let [base-time-us (quot (long render-ns) 1000)
        effect-count (count (:effects global-effects))]
    (profiler/record-frame-timing! {:base-time-us base-time-us :effects-time-us 0 :effect-count effect-count})
    (jfr/emit-frame-event! {:base-time-us base-time-us :effects-time-us 0 :effect-count effect-count
                            :point-count (transduce (comp (mapcat (comp vals :zone-frames)) (map count)) + cues)})))

(defn- edited-cells
  "The playback keys of the cues whose editor is open (the cue chain
   editor's [col row], the timeline editor's show's key): their renders
   count each item's points, for the cue warnings."
  [state]
  (let [{:keys [open? col row]} (get-in state [:ui :dialogs :cue-chain-editor])
        {timeline-open? :open? :keys [show-id]} (get-in state [:ui :dialogs :timeline-cue-editor])]
    (cond-> #{}
      (and open? (some? col) (some? row)) (conj [col row])
      (and timeline-open? (some? show-id)) (conj (shows/play-key show-id)))))

(defn- render
  "The snapshot fields for runs (show-time/active-runs), or none while not
   playing: {:cues [{:cell :run :zone-frames}] :automation :projector-ctx
   :render-us} (:automation, show-automation: the meters' show values).
   Every cue shares one render context (frame-service/
   render-context-with-inputs): input-values, the tick's with the faders'
   slots already derived from their bindings (vibes.faders/tick-inputs),
   its presses (pulses, show-time/pulse-view), its global effects,
   global-clock's timing, and what the zone stage reads of the tick
   (zone-ctx: the routing's refs and lasers, the pattern pads' style); a cue
   whose editor is open also counts its items' points (:item-points?), and
   a show the timeline editor shows plays its audition (:audition,
   shows/audition-at), and the show a recording pass records leaves out
   what the pass quiets (:pass, recording/open-pass-quiet: monitoring,
   02-record.md §11).
   Calibration gets the same input values and no presses."
  [state input-values global-clock runs pulses zone-ctx rec]
  (if (empty? runs)
    {:cues [] :projector-ctx nil :render-us 0.0}
    (let [bpm (double (or (ex/bpm state) 120.0))
          t0 (System/nanoTime)
          render-ctx (frame-service/render-context-with-inputs state input-values global-clock pulses zone-ctx)
          edited (edited-cells state)
          pass (recording/open-pass-quiet state rec)
          pass-key (when pass (:key rec))
          cues (mapv (fn [run]
                       (let [audition (shows/audition-at state (:cell run))]
                         (render-cue run bpm (cond-> render-ctx
                                               (contains? edited (:cell run)) (assoc :item-points? true)
                                               audition (assoc :audition audition)
                                               (and pass (= pass-key (:cell run))) (assoc :pass pass)))))
                     runs)
          render-ns (- (System/nanoTime) t0)]
      (record-render! cues render-ns (:global-effects render-ctx))
      {:cues cues
       :automation (show-automation cues)
       ;; Projector effects run at the first cue's timing and the global BPM
       :projector-ctx (assoc (cue-timing/get-cue-timing-context (:cue-timing (first runs)) bpm)
                             :input-values (:input-values render-ctx))
       :render-us (/ render-ns 1000.0)})))


;; The status: what views show a few times a second

(defn- frame-stats
  "Render and send times for the status bar, from the profiler's last second."
  []
  (when-let [recent (profiler/get-recent-stats TICK_HZ)]
    (cond-> {:avg-latency-us (:avg-total-us recent)
             :p95-latency-us (:p95-total-us recent)
             :max-latency-us (:max-total-us recent)
             :avg-base-us (:avg-base-us recent)
             :avg-effects-us (:avg-effects-us recent)}
      (:avg-idn-us recent) (merge (select-keys recent [:avg-idn-us :p95-idn-us :max-idn-us])))))

(defn- whole [x] (Math/round (double x)))

(defn- tens [x] (* 10 (Math/round (/ (double x) 10.0))))

(defn- cue-warnings
  "The tick's cue warnings (routing.compose/cue-warnings on the snapshot's
   cues and routing), rounded so they change only with the load: whole fps,
   points to the nearest 10. nil when there are none."
  [snapshot]
  (not-empty
   (update-vals (compose/cue-warnings (:cues snapshot) (:routing snapshot))
                (fn [w] (cond-> (-> w
                                    (update :points tens)
                                    (update :fps whole)
                                    (update :min-fps whole))
                          (:item w) (update-in [:item :points] tens))))))

(defn- status-step
  "[runtime event]: the runtime's :status one tick on, and the
   :show-clock/status event to send, or nil. The status is the beat in the
   bar, the frame stats and the cue warnings (both recomputed every
   stats-interval-ms, the stats kept while the profiler has none; the
   warnings from snapshot, the tick just published) and the MTC text
   (mtc/mirror-status's 100 ms limit), and which playing shows an
   operator's input handed back to the live vibe (:automation, the
   runtime's overrides), all on the step's now-ms. It goes when
   app state doesn't hold it, and again at most every report-interval-ms
   while app state still differs. The first tick after a reset starts from
   what app state holds. One that throws is reported under
   [:show-clock-status], and the runtime goes on as it was, so vibe-step
   still runs."
  [runtime state snapshot mtc-pos now-ms]
  (try
    (let [now-ms (double now-ms)
          held (show-time/app-status state)
          {:keys [value stats-at-ms sent sent-at-ms]} (or (:status runtime) {:value held})
          stats-due? (or (nil? stats-at-ms) (>= (- now-ms (double stats-at-ms)) stats-interval-ms))
          value' {:beat-index (int (mod (show-time/global-beats runtime) 4.0))
                  :frame-stats (or (when stats-due? (frame-stats)) (:frame-stats value))
                  :mtc (mtc/mirror-status (:mtc value) mtc-pos now-ms)
                  :cue-warnings (if stats-due? (cue-warnings snapshot) (:cue-warnings value))
                  :automation (into {} (filter (comp seq val)) (get-in runtime [:automation :overridden]))}
          send? (and (not= value' held)
                     (or (not= value' sent)
                         (>= (- now-ms (double sent-at-ms)) show-time/report-interval-ms)))]
      (output-errors/ok! [:show-clock-status])
      [(assoc runtime :status {:value value'
                               :stats-at-ms (if stats-due? now-ms stats-at-ms)
                               :sent (if send? value' sent)
                               :sent-at-ms (if send? now-ms sent-at-ms)})
       (when send?
         {:event/type :show-clock/status :status value'})])
    (catch Throwable e
      (output-errors/report! [:show-clock-status] e)
      [runtime nil])))


;; A tick

(def ^:private no-routing
  "The routing before the resolver has worked one out: nothing reaches any
   laser."
  {:map nil :refs {} :outputs {}})

(defn- routing-step
  "[cache routing]: the tick's routing from its state under zone map map-id
   (rig/cached-routing, the cached one while nothing it reads changed). A
   resolver that throws is reported under [:routing], and the tick keeps the
   cached routing, or none, so a bad edit can't stop the clock."
  [cache state map-id]
  (try
    (let [result (rig/cached-routing cache (rig/routing-inputs state map-id))]
      (output-errors/ok! [:routing])
      result)
    (catch Throwable e
      (output-errors/report! [:routing] e)
      [cache (or (:routing cache) no-routing)])))

(defn- vibe-step
  "[runtime reports]: vibe mode's reports, auto-advance's (vibes.rotation/due,
   on app state's time base, the wall clock) and the stuck-key guard's
   (vibes.watchdog/due: HIT, ACCENT and FLASH by their presses' ages in the
   tick's pulse view, VIBE by the wall clock), each at most every
   report-interval-ms by the runtime's :vibe-sent. One that throws is
   reported under [:vibe-step] and sends nothing."
  [runtime state pulses now-ms]
  (try
    (let [wall-ms (System/currentTimeMillis)
          report (rotation/due state wall-ms (double (or (ex/bpm state) 120.0)))
          stuck (watchdog/due state wall-ms pulses)
          [vibe-sent reports] (show-time/due-reports (:vibe-sent runtime) (cond-> (or stuck []) report (conj report)) now-ms)]
      (output-errors/ok! [:vibe-step])
      [(assoc runtime :vibe-sent vibe-sent) reports])
    (catch Throwable e
      (output-errors/report! [:vibe-step] e)
      [runtime []])))

(defn- cycle-step
  "What the Map cycle that runs (zones plan Z5, 07 §8.6: the last in
   reading order, routing.zone-patterns/active-cycle) shows at this tick:
   {:cell :map :paused?}, its parameters at the global clock with the
   tick's input values (vibes.faders/tick-inputs: a Fader on its Offset
   follows the fader in the tick that moves its meter) and presses; nil
   when none runs. One that throws is reported under [:zone-map-cycle], and
   picks nothing."
  [state global-clock input-values pulses beats]
  (when-let [{:keys [cell effect]} (zone-patterns/active-cycle state)]
    (try
      (let [ctx (assoc (cue-timing/get-global-timing-context global-clock (double (or (ex/bpm state) 120.0)))
                       :input-values input-values
                       :pulses pulses)
            pick (zone-patterns/cycle-pick (effects/resolve-effect-params effect ctx) pulses beats
                                           (mapv :id (zone-maps/all-maps state)))]
        (output-errors/ok! [:zone-map-cycle])
        {:cell cell :map pick :paused? (true? (get-in state [:zone-map :cycle-paused?]))})
      (catch Throwable e
        (output-errors/report! [:zone-map-cycle] e)
        nil))))

(defn tick!
  "One tick at now-ns (System/nanoTime): step show time, work out the
   routing (spec 01 §5: before the render, from the tick's state, and the
   cached one while nothing it reads changes), render every playing cue,
   publish, then send the step's reports, vibe mode's (auto-advance and
   stuck keys) and the status as events (events/dispatch!). now-ms, the
   step's time base, is fractional milliseconds since the first tick after a
   reset. Returns the snapshot."
  [now-ns]
  (let [state (state/get-raw-state)
        ;; Every entry the recording log holds now is older than this read
        ;; (02a §3): it joins the wall clock to now-ms
        wall-ms (System/currentTimeMillis)
        ;; The tick's one read of the input store, each fader where the
        ;; control learned for it now puts it (vibes.faders/tick-inputs):
        ;; the Map cycle, every cue and calibration read these input values,
        ;; the meters these faders
        inputs (faders/tick-inputs (input-store/get-all-continuous-values)
                                   (get-in state [:config :input :macro-map]))
        input-values (:input-values inputs)
        mtc-pos (mtc/current)
        ;; The CDJs: the driving deck and its show are app state's, worked
        ;; out on :djlink/decks; each deck's position comes from its
        ;; runtime entry, read at this tick's now-ns (only lookups here)
        chase-inputs {:mtc mtc-pos
                      :djlink (show-time/djlink-inputs state (djlink/positions) now-ns)
                      :wall-ms wall-ms
                      :faders (:faders inputs)}
        before @show-time/!runtime
        t0 (or (:t0-ns before) now-ns)
        now-ms (/ (- (long now-ns) (long t0)) 1e6)
        ;; The origin from the first tick on: it names a timecode episode
        {:keys [runtime reports]} (show-time/step (assoc before :t0-ns t0) state chase-inputs now-ms)
        pulses (show-time/pulse-view runtime)
        beats (show-time/global-beats runtime)
        ;; The Map cycle's pick (zones plan Z5), then the map in use at this
        ;; tick's beats (spec §4): a pending switch from the tick that
        ;; reaches its beat, else the pick unless paused, else the active map
        cycle (cycle-step state (:global runtime) input-values pulses beats)
        map-id (zone-maps/effective-map-id state beats (:map cycle))
        [routing-cache routing] (routing-step (:routing-cache runtime) state map-id)
        ;; What the zone stage reads (zones plan Z5): the routing's rig, the
        ;; pattern pads' style at this tick's beats
        zone-ctx (frame-service/zone-ctx routing (zone-patterns/live-style state beats))
        runtime (assoc runtime :routing-cache routing-cache)
        _ (reset! show-time/!runtime runtime)
        playing? (boolean (get-in state [:playback :playing?]))
        {:keys [cues] :as rendered} (render state input-values (:global runtime)
                                            (when playing? (show-time/active-runs state runtime)) pulses zone-ctx
                                            (:recording runtime))
        composed (frame-service/laser-frames cues routing)
        snapshot (show-time/publish! (assoc rendered
                                            :at-ns (System/nanoTime)
                                            :playing? playing?
                                            :positions (show-time/positions runtime)
                                            :chase-sources (show-time/chase-sources runtime)
                                            :djlink-player (show-time/djlink-player runtime)
                                            :pulses pulses
                                            :faders (:faders inputs)
                                            :recording (:recording runtime)
                                            :routing (cond-> routing cycle (assoc :cycle cycle))
                                            :zone-steps (into {} (keep (comp :zone-steps meta :zone-frames)) cues)
                                            :engine-inputs (multi-engine/engine-inputs state (System/currentTimeMillis))
                                            :composed composed
                                            :preview (delay (frame-service/preview-data cues routing composed))))
        ;; After publish!, so the engines never wait for them
        [runtime status] (status-step runtime state snapshot mtc-pos now-ms)
        [runtime vibe-reports] (vibe-step runtime state pulses now-ms)]
    (reset! show-time/!runtime runtime)
    (run! events/dispatch! (cond-> (into reports vibe-reports) status (conj status)))
    snapshot))


;; The thread

(defonce ^:private lock (Object.))

(defonce ^:private !loop
  ;; {:thread t :running? (atom bool)} while the clock runs
  (atom nil))

(defn- run-clock
  "The clock thread: tick!, then park until the next deadline, skipping the
   ticks a late one missed (timing/next-deadline). tick! is called through
   its var, so a code reload takes effect at the next tick."
  [running?]
  (let [interval (timing/fps->interval-nanos TICK_HZ)
        keep-running? #(deref running?)]
    (loop [deadline (System/nanoTime)]
      (timing/park-until deadline keep-running?)
      (when @running?
        (try
          (tick! (System/nanoTime))
          (output-errors/ok! [:show-clock])
          (catch Throwable t
            (output-errors/report! [:show-clock] t)))
        (recur (timing/next-deadline deadline (System/nanoTime) interval))))))

(defn running?
  "Is the clock thread running?"
  []
  (some? @!loop))

(defn- forget-run-errors!
  "Forget every [:run key] output error (:show-clock/run-failed's): a start
   resets show time, the runs and their :failed with it, so no report would
   ever say those go on again (review 03 #4)."
  []
  (doseq [k (keys (output-errors/snapshot))
          :when (and (vector? k) (= :run (first k)))]
    (output-errors/forget! k)))

(defn start!
  "Start the clock thread, with show time reset (a stopped app keeps no
   positions) and the runs' output errors forgotten with it. Does nothing
   if it is running. It doesn't wait for a tick the last stop! left running
   (and warned of): that tick can overlap the new clock's first."
  []
  (locking lock
    (when-not @!loop
      (forget-run-errors!)
      (show-time/reset-runtime! (state/get-raw-state))
      (let [running? (atom true)
            thread (doto (Thread. ^Runnable #(run-clock running?) "show-clock")
                     (.setDaemon true))]
        (reset! !loop {:thread thread :running? running?})
        (show-time/set-clock-running! true)
        (.start thread)
        (log/info "Show clock started at" TICK_HZ "ticks a second")))))

(def ^:private stop-wait-ms 1000)

(defn- join-within
  "Wait up to ms for thread to end, whatever this thread's interrupt
   status: an interrupt before or during the wait doesn't cut it short, as
   stop! must know whether the last tick ended, and is set again after it."
  [^Thread thread ms]
  (let [deadline (+ (System/nanoTime) (* 1000000 (long ms)))]
    (loop [interrupted? (Thread/interrupted)]
      (let [left-ms (quot (- deadline (System/nanoTime)) 1000000)]
        (if (and (pos? left-ms) (.isAlive thread))
          (recur (boolean (or (try (.join thread (long left-ms)) false
                                   (catch InterruptedException _ true))
                              interrupted?)))
          (when interrupted?
            (.interrupt (Thread/currentThread))))))))

(defn stop!
  "Stop the clock thread and wait (up to 1 s) for its last tick, even on an
   interrupted thread, whose flag is set again when it returns. A tick still
   running after that is warned of and left to end by itself; the clock
   counts as stopped either way, so start! can start it again. Does nothing
   if it isn't running."
  []
  (locking lock
    (when-let [{:keys [^Thread thread running?]} @!loop]
      (reset! running? false)
      (show-time/set-clock-running! false)
      (join-within thread stop-wait-ms)
      (reset! !loop nil)
      (if (.isAlive thread)
        (log/warn "Show clock's last tick is still running after" stop-wait-ms
                  "ms; leaving it to end by itself")
        (log/info "Show clock stopped")))))
