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
      from the tick's state with a visual editor's drag applied
      (events.live-edits/render-state, once per change of either: the
      cues each run plays and the global effects; everything else, the
      engines' inputs included, reads the tick's state as it is),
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
      from app state (me/engine-inputs: each laser's calibration
      and safety zone, the test pattern, Identify, BLACKOUT, the tick's wall
      clock), where each cue is,
      the presses (the Perform pads' pulse bars), where the faders are (the
      Perform tab's meters), the beat in the bar (:beat-index, the beat
      squares), the frame stats (:frame-stats, computed at most every
      show-time/frame-stats-interval-ms: the dev-mode frame times), and the preview as a delay
      that the screen forces (views/components/clock_view.clj draws them on
      each screen refresh);
   5. sends what it learned back as events: a timeline's end and a timecode
      chase (:show-clock/cue-ended, :show-clock/chase), a run it couldn't
      step or a follower it couldn't chase (:show-clock/run-failed),
      auto-advance's arm and
      advance (:vibe/arm, :vibe/advance: laser-show.vibes.rotation/due, on
      the tick's read of app state), a key held too long (:vibe/release
      :reason :watchdog: laser-show.vibes.watchdog/due), and the status views
      show a few times a second, the MTC text, the cues too heavy for a
      laser and the overridden automation (:show-clock/status), when app
      state doesn't have it yet. It writes app state no other way.

   Only app requires this namespace; tests call tick! by hand."
  (:require [clojure.tools.logging :as log]
            [laser-show.animation.cue-timing :as cue-timing]
            [laser-show.animation.effects :as effects]
            [laser-show.animation.fit-guard :as fit-guard]
            [laser-show.animation.show-time :as show-time]
            [laser-show.backend.multi-engine :as me]
            [laser-show.backend.output-errors :as output-errors]
            [laser-show.common.timing :as timing]
            [laser-show.common.worker :as worker]
            [laser-show.events.core :as events]
            [laser-show.events.live-edits :as live-edits]
            [laser-show.input.djlink :as djlink]
            [laser-show.input.mtc :as mtc]
            [laser-show.input.store :as store]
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

(defn- render-cue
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
  [cues]
  (when-let [shows (seq (filter :automation cues))]
    (reduce (fn [acc {:keys [automation]}] (merge automation acc))
            {}
            (sort-by :cell shows/key-order shows))))

(defn- record-render!
  [cues render-ns global-effects]
  (let [base-time-us (timing/nanos->micros (long render-ns))
        effect-count (count (:effects global-effects))]
    (profiler/record-frame-timing! {:base-time-us base-time-us :effects-time-us 0 :effect-count effect-count})
    (jfr/emit-frame-event! {:base-time-us base-time-us :effects-time-us 0 :effect-count effect-count
                            :point-count (transduce (comp (mapcat (comp vals :zone-frames)) (map count)) + cues)})))

(defn- edited-cells
  [state]
  (let [{:keys [open? col row]} (get-in state [:ui :dialogs :cue-chain-editor])
        {timeline-open? :open? :keys [show-id]} (get-in state [:ui :dialogs :timeline-cue-editor])]
    (cond-> #{}
      (and open? (some? col) (some? row)) (conj [col row])
      (and timeline-open? (some? show-id)) (conj (shows/play-key show-id)))))

(defn- render
  [state input-values global-clock runs pulses zone-ctx rec]
  (if (empty? runs)
    {:cues [] :projector-ctx nil :render-us 0.0}
    (let [bpm (ex/bpm state)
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
       :projector-ctx (assoc (cue-timing/get-cue-timing-context (:cue-timing (first runs)) bpm)
                             :input-values (:input-values render-ctx))
       :render-us (/ render-ns 1000.0)})))

(defn- frame-stats
  []
  (when-let [recent (profiler/get-recent-stats TICK_HZ)]
    (cond-> {:avg-latency-us (:avg-total-us recent)
             :p95-latency-us (:p95-total-us recent)
             :max-latency-us (:max-total-us recent)
             :avg-base-us (:avg-base-us recent)
             :avg-effects-us (:avg-effects-us recent)}
      (:avg-idn-us recent) (merge (select-keys recent [:avg-idn-us :p95-idn-us :max-idn-us])))))

(defn- cue-warnings
  [snapshot]
  (not-empty
   (update-vals (compose/cue-warnings (:cues snapshot) (:routing snapshot))
                (fn [w] (cond-> (-> w
                                    (update :points fit-guard/tens)
                                    (update :fps fit-guard/whole)
                                    (update :min-fps fit-guard/whole))
                          (:item w) (update-in [:item :points] fit-guard/tens))))))

(defn- stats-step
  [runtime now-ms]
  (try
    (let [stats-at-ms (get-in runtime [:status :stats-at-ms])
          due? (or (nil? stats-at-ms) (>= (- (double now-ms) (double stats-at-ms)) (double show-time/frame-stats-interval-ms)))]
      [(cond-> runtime
         due? (update :status assoc :stats-at-ms now-ms :frame-stats (frame-stats)))
       due?])
    (catch Throwable e
      (output-errors/report! [:show-clock-status] e)
      [runtime false])))

(defn- status-step
  [runtime state snapshot mtc-pos now-ms stats-due?]
  (try
    (let [now-ms (double now-ms)
          held (show-time/app-status state)
          {:keys [value sent sent-at-ms]} (:status runtime)
          value (or value held)
          value' {:mtc (mtc/mirror-status (:mtc value) mtc-pos now-ms)
                  :cue-warnings (if stats-due? (cue-warnings snapshot) (:cue-warnings value))
                  :automation (into {} (filter (comp seq val)) (get-in runtime [:automation :overridden]))}
          send? (and (not= value' held)
                     (or (not= value' sent)
                         (>= (- now-ms (double sent-at-ms)) show-time/report-interval-ms)))]
      (output-errors/ok! [:show-clock-status])
      [(update runtime :status assoc
               :value value'
               :sent (if send? value' sent)
               :sent-at-ms (if send? now-ms sent-at-ms))
       (when send?
         {:event/type :show-clock/status :status value'})])
    (catch Throwable e
      (output-errors/report! [:show-clock-status] e)
      [runtime nil])))

(def ^:private no-routing
  {:map nil :refs {} :outputs {}})

(defn- routing-step
  [cache state map-id]
  (try
    (let [result (rig/cached-routing cache (rig/routing-inputs state map-id))]
      (output-errors/ok! [:routing])
      result)
    (catch Throwable e
      (output-errors/report! [:routing] e)
      [cache (or (:routing cache) no-routing)])))

(defn- vibe-step
  [runtime state pulses now-ms wall-ms]
  (try
    (let [report (rotation/due state wall-ms (ex/bpm state))
          stuck (watchdog/due state wall-ms pulses)
          [vibe-sent reports] (show-time/due-reports (:vibe-sent runtime) (cond-> (or stuck []) report (conj report)) now-ms)]
      (output-errors/ok! [:vibe-step])
      [(assoc runtime :vibe-sent vibe-sent) reports])
    (catch Throwable e
      (output-errors/report! [:vibe-step] e)
      [runtime []])))

(defn- cycle-step
  [state global-clock input-values pulses beats]
  (when-let [{:keys [cell effect]} (zone-patterns/active-cycle state)]
    (try
      (let [ctx (assoc (cue-timing/get-global-timing-context global-clock (ex/bpm state))
                       :input-values input-values
                       :pulses pulses)
            pick (zone-patterns/cycle-pick (effects/resolve-effect-params effect ctx) pulses beats
                                           (mapv :id (zone-maps/all-maps state)))]
        (output-errors/ok! [:zone-map-cycle])
        {:cell cell :map pick :paused? (true? (get-in state [:zone-map :cycle-paused?]))})
      (catch Throwable e
        (output-errors/report! [:zone-map-cycle] e)
        nil))))

(defonce ^:private !live-memo
  (atom nil))

(defn- live-state
  [state entries wall-ms]
  (if (empty? entries)
    state
    (let [memo @!live-memo]
      (if (and memo (identical? state (:state memo)) (identical? entries (:entries memo)))
        (:live memo)
        (let [{live :state failed :failed} (live-edits/render-state state entries wall-ms)]
          (run! live-edits/release! failed)
          (reset! !live-memo {:state state :entries entries :live live})
          live)))))

(defn tick!
  "One tick at now-ns (System/nanoTime): step show time, work out the
   routing (spec 01 §5: before the render, from the tick's state, and the
   cached one while nothing it reads changes), render every playing cue,
   publish, then send the step's reports, vibe mode's (auto-advance and
   stuck keys) and the status as events (events/dispatch!). now-ms, the
   step's time base, is fractional milliseconds since the first tick after a
   reset. wall-ms (System/currentTimeMillis, read once a tick: the 1-arity
   reads it) is the one wall clock the tick's chase inputs, auto-advance,
   the stuck-key watchdog and the engines see. Returns the snapshot."
  ([now-ns] (tick! now-ns (System/currentTimeMillis)))
  ([now-ns wall-ms]
   (let [state (state/get-raw-state)
         inputs (faders/tick-inputs (store/get-all-continuous-values)
                                    (get-in state [:config :input :macro-map]))
         input-values (:input-values inputs)
         mtc-pos (mtc/current)
         chase-inputs {:mtc mtc-pos
                       :djlink (show-time/djlink-inputs state (djlink/positions) now-ns)
                       :wall-ms wall-ms
                       :faders (:faders inputs)}
         before @show-time/!runtime
         t0 (or (:t0-ns before) now-ns)
         now-ms (/ (- (long now-ns) (long t0)) 1e6)
         {:keys [runtime reports]} (show-time/step (assoc before :t0-ns t0) state chase-inputs now-ms)
         pulses (show-time/pulse-view runtime)
         beats (show-time/global-beats runtime)
         cycle (cycle-step state (:global runtime) input-values pulses beats)
         map-id (zone-maps/effective-map-id state beats (:map cycle))
         [routing-cache routing] (routing-step (:routing-cache runtime) state map-id)
         zone-ctx (frame-service/zone-ctx routing (zone-patterns/live-style state beats))
         runtime (assoc runtime :routing-cache routing-cache)
         _ (reset! show-time/!runtime runtime)
         playing? (boolean (get-in state [:playback :playing?]))
         live (live-state state (live-edits/entries) wall-ms)
         {:keys [cues] :as rendered} (render live input-values (:global runtime)
                                             (when playing? (show-time/active-runs live runtime)) pulses zone-ctx
                                             (:recording runtime))
         composed (frame-service/laser-frames cues routing)
         [runtime stats-due?] (stats-step runtime now-ms)
         snapshot (show-time/publish! (assoc rendered
                                             :at-ns (System/nanoTime)
                                             :now-ns now-ns
                                             :beat-index (int (mod beats 4.0))
                                             :frame-stats (get-in runtime [:status :frame-stats])
                                             :playing? playing?
                                             :positions (show-time/positions runtime)
                                             :chase-sources (show-time/chase-sources runtime)
                                             :djlink-player (show-time/djlink-player runtime)
                                             :pulses pulses
                                             :faders (:faders inputs)
                                             :recording (:recording runtime)
                                             :routing (cond-> routing cycle (assoc :cycle cycle))
                                             :zone-steps (into {} (keep (comp :zone-steps meta :zone-frames)) cues)
                                             :engine-inputs (me/engine-inputs state wall-ms)
                                             :composed composed
                                             :preview (delay (frame-service/preview-data cues routing composed))))
         [runtime status] (status-step runtime state snapshot mtc-pos now-ms stats-due?)
         [runtime vibe-reports] (vibe-step runtime state pulses now-ms wall-ms)]
     (reset! show-time/!runtime runtime)
     (run! events/dispatch! (cond-> (into reports vibe-reports) status (conj status)))
     snapshot)))

(defonce ^:private lock (Object.))

(defonce ^:private !loop
  (atom nil))

(defn- run-clock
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
            thread (worker/daemon-thread "show-clock" #(run-clock running?))]
        (reset! !loop {:thread thread :running? running?})
        (show-time/set-clock-running! true)
        (.start thread)
        (log/info "Show clock started at" TICK_HZ "ticks a second")))))

(def ^:private stop-wait-ms 1000)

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
      (worker/join-fully thread stop-wait-ms)
      (reset! !loop nil)
      (if (.isAlive thread)
        (log/warn "Show clock's last tick is still running after" stop-wait-ms
                  "ms; leaving it to end by itself")
        (log/info "Show clock stopped")))))
