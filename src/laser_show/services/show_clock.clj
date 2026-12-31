(ns laser-show.services.show-clock
  "The show clock: one thread ticking 60 times a second; it owns show time. A tick (tick!) steps it,
   renders every playing cue once, publishes the snapshot that wakes the engines, releases the dark
   latch BLACKOUT engaged (so no frame drawn before the press follows it), then sends back events; it
   writes app state no other way. A gap of show-time/WAKE_GAP_MS while streaming turns E-STOP on first
   (plan-iteration). Only app requires it."
  (:require [clojure.tools.logging :as log]
            [laser-show.animation.cue-timing :as cue-timing]
            [laser-show.animation.fit-guard :as fit-guard]
            [laser-show.animation.show-time :as show-time]
            [laser-show.backend.dark-latch :as dark-latch]
            [laser-show.backend.multi-engine :as me]
            [laser-show.backend.output-errors :as output-errors]
            [laser-show.common.process-priority :as process-priority]
            [laser-show.common.timing :as timing]
            [laser-show.common.worker :as worker]
            [laser-show.events.core :as events]
            [laser-show.events.live-edits :as live-edits]
            [laser-show.input.djlink :as djlink]
            [laser-show.input.link :as link]
            [laser-show.input.ltc :as ltc]
            [laser-show.input.midi-clock :as midi-clock]
            [laser-show.input.mtc :as mtc]
            [laser-show.input.timecode-hub :as timecode-hub]
            [laser-show.input.store :as store]
            [laser-show.profiling.frame-profiler :as profiler]
            [laser-show.profiling.jfr-profiler :as jfr]
            [laser-show.routing.compose :as compose]
            [laser-show.routing.rig :as rig]
            [laser-show.routing.zone-remap :as zone-remap]
            [laser-show.services.frame-service :as frame-service]
            [laser-show.state.core :as state]
            [laser-show.state.extractors :as ex]
            [laser-show.state.grid :as grid]
            [laser-show.timeline.recording :as recording]
            [laser-show.timeline.shows :as shows]
            [laser-show.vibes.faders :as faders]
            [laser-show.vibes.rotation :as rotation]
            [laser-show.vibes.watchdog :as watchdog])
  (:import [java.util.concurrent Callable ExecutorService Executors Future]))

(set! *warn-on-reflection* true)
(set! *unchecked-math* :warn-on-boxed)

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

(defn- with-cue-step
  [m {:keys [cell zone-frames]}]
  (if-some [k (:target-step (meta zone-frames))] (assoc m cell k) m))

(defn- cue-steps
  [cues]
  (reduce with-cue-step {} cues))

(defn- show-automation
  [state cues]
  (when-let [shows (seq (filter :automation cues))]
    (reduce (fn [acc {:keys [automation]}] (merge automation acc))
            {}
            (sort-by :cell (shows/key-order state) shows))))

(defn- record-render!
  [cues render-ns global-effects]
  (when (jfr/on? jfr/render-event)
    (jfr/emit! jfr/render-event [(long render-ns)
                                 (long (transduce (comp (mapcat (comp vals :zone-frames)) (map count)) + cues))
                                 (long (count (:effects global-effects)))])))

(defn- edited-cells
  [state]
  (let [{:keys [open? cue]} (get-in state [:ui :dialogs :cue-chain-editor])
        {timeline-open? :open? :keys [show-id]} (get-in state [:ui :dialogs :timeline-cue-editor])]
    (cond-> #{}
      (and open? (uuid? cue)) (conj (grid/cue-key cue))
      (and timeline-open? (some? show-id)) (conj (shows/play-key show-id)))))

(defn- render
  [state input-values global-clock runs pulses zone-ctx rec {:keys [preset-frames chain-frames]}]
  (if (empty? runs)
    {:cues [] :projector-ctx nil :render-us 0.0}
    (let [bpm (ex/bpm state)
          t0 (System/nanoTime)
          memo (frame-service/preset-memo preset-frames)
          chains (frame-service/chain-memo chain-frames)
          render-ctx (assoc (frame-service/render-context-with-inputs state input-values global-clock pulses zone-ctx)
                            :preset-memo memo
                            :chain-memo chains)
          edited (edited-cells state)
          recorded (recording/recorded-run state rec)
          cues (mapv (fn [run]
                       (let [{:keys [audition soloed]} (shows/play-opts state (:cell run))]
                         (render-cue run bpm (cond-> (recording/with-recorded-run render-ctx recorded (:cell run))
                                               (contains? edited (:cell run)) (assoc :item-points? true)
                                               audition (assoc :audition audition)
                                               soloed (assoc :soloed soloed)))))
                     runs)
          render-ns (- (System/nanoTime) t0)]
      (record-render! cues render-ns (:global-effects render-ctx))
      {:cues cues
       :preset-frames (frame-service/preset-frames memo)
       :chain-frames (frame-service/chain-frames chains)
       :automation (show-automation state cues)
       :projector-ctx (assoc (cue-timing/get-cue-timing-context (:cue-timing (first runs)) bpm)
                             :input-values (:input-values render-ctx))
       :render-us (/ render-ns 1000.0)})))

(defonce ^:private stats-executor
  (delay (Executors/newSingleThreadExecutor (worker/daemon-factory "frame-stats"))))

(defn- submit-stats!
  ^Future []
  (.submit ^ExecutorService @stats-executor ^Callable (fn [] (profiler/recent-stats (System/nanoTime)))))

(defn- cue-warnings
  [snapshot]
  (not-empty
   (update-vals (compose/cue-warnings (:cues snapshot) @(:pictures snapshot) (:routing snapshot))
                (fn [w] (cond-> (-> w
                                    (update :points fit-guard/tens)
                                    (update :fps fit-guard/whole)
                                    (update :min-fps fit-guard/whole))
                          (:item w) (update-in [:item :points] fit-guard/tens))))))

(defn- stats-step
  [runtime now-ms]
  (try
    (let [{:keys [stats-at-ms ^Future stats-job]} (:status runtime)
          due? (or (nil? stats-at-ms) (>= (- (double now-ms) (double stats-at-ms)) (double show-time/frame-stats-interval-ms)))
          done? (and stats-job (.isDone stats-job))
          stats (when done? (.get stats-job))]
      (when done?
        (output-errors/ok! [:frame-stats]))
      [(cond-> runtime
         done? (update :status assoc :stats-job nil :frame-stats stats)
         due? (assoc-in [:status :stats-at-ms] now-ms)
         (and due? (or done? (nil? stats-job))) (assoc-in [:status :stats-job] (submit-stats!)))
       due?])
    (catch Throwable e
      (output-errors/report! [:frame-stats] e)
      [(assoc-in runtime [:status :stats-job] nil) false])))

(defn- status-step
  [runtime state snapshot timecode clock now-ms stats-due?]
  (try
    (let [now-ms (double now-ms)
          held (show-time/app-status state)
          {:keys [value sent sent-at-ms]} (:status runtime)
          value (or value held)
          value' {:timecode (timecode-hub/mirror-status (:timecode value) timecode now-ms)
                  :midi-clock (midi-clock/mirror-status (:midi-clock value) clock now-ms)
                  :cue-warnings (if stats-due? (cue-warnings snapshot) (:cue-warnings value))
                  :automation (into {} (filter (comp seq val)) (get-in runtime [:automation :overridden]))}
          send? (and (or (not= value' held) (some? (midi-clock/new-tempo state (:midi-clock value'))))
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
  {:refs {} :outputs {}})

(defn- routing-step
  [cache state]
  (try
    (let [result (rig/cached-routing cache (rig/routing-inputs state))]
      (output-errors/ok! [:routing])
      result)
    (catch Throwable e
      (output-errors/report! [:routing] e)
      [cache (or (:routing cache) no-routing)])))

(defn- vibe-step
  [runtime state pulses now-ms wall-ms]
  (try
    (let [report (rotation/due state wall-ms (ex/bpm state))
          held-since (watchdog/held-since (:held-since runtime) state now-ms)
          stuck (watchdog/due state wall-ms pulses)
          held-long (watchdog/due-holds state held-since now-ms)
          [vibe-sent reports] (show-time/due-reports (:vibe-sent runtime) (cond-> (or stuck []) held-long (into held-long) report (conj report)) now-ms)]
      (output-errors/ok! [:vibe-step])
      [(assoc runtime :vibe-sent vibe-sent :held-since held-since) reports])
    (catch Throwable e
      (output-errors/report! [:vibe-step] e)
      [runtime []])))

(defn- on-clock-beat
  [runtime {:keys [downbeat? beats]} {:keys [settled] :as app} kept grid now-ms]
  (let [beats (double beats)
        kept-offset (cond
                      downbeat? 0.0
                      kept (:offset kept)
                      :else (- (double settled) beats))
        correction (link/beat-correction (+ beats (double kept-offset)) app)]
    (cond-> (assoc runtime :midi-beat {:grid grid :offset kept-offset :checked-ms now-ms})
      correction (show-time/shift-beats correction))))

(defn- followed-beat
  [{was :midi-beat :as runtime} state decoder now-ns now-ms]
  (let [grid (:grid decoder)
        kept (when (= grid (:grid was)) was)
        checked-ms (:checked-ms kept)]
    (if (and checked-ms (< (- (double now-ms) (double checked-ms)) (double link/alignment-interval-ms)))
      runtime
      (let [beat (midi-clock/beat decoder now-ns)
            app (show-time/global-beats-at runtime (ex/bpm state) now-ns)]
        (if (and beat app)
          (on-clock-beat runtime beat app kept grid now-ms)
          (dissoc runtime :midi-beat))))))

(defn- midi-beat-step
  [runtime state decoder now-ns now-ms]
  (if-not (= :midi-clock (ex/tempo-source state))
    (dissoc runtime :midi-beat)
    (try
      (let [result (followed-beat runtime state decoder now-ns now-ms)]
        (output-errors/ok! [:midi-beat])
        result)
      (catch Throwable e
        (output-errors/report! [:midi-beat] e)
        runtime))))

(defn- live-state
  [state wall-ms]
  (let [{live :state :keys [failed applied]} (live-edits/tick-state state wall-ms)]
    (doseq [[source-id t] failed]
      (output-errors/report! [:live-edit source-id] t))
    (doseq [source-id applied]
      (output-errors/ok! [:live-edit source-id]))
    live))

(defn tick!
  "One tick at now-ns: step show time (on a followed MIDI Clock's beat), route, render, publish, release
   [:vibe-runtime :latch-gen] unless E-STOP is on, then dispatch the step's reports, vibe mode's and the
   status. now-ms is ms since the first tick after a reset; wall-ms the tick's one wall clock."
  ([now-ns] (tick! now-ns (System/currentTimeMillis)))
  ([now-ns wall-ms]
   (let [started (System/nanoTime)
         state (state/get-raw-state)
         inputs (faders/tick-inputs (store/get-all-continuous-values)
                                    (get-in state [:config :input :macro-map]))
         input-values (:input-values inputs)
         timecode (timecode-hub/resolve-position (get-in state [:config :timecode])
                                                 {:mtc (mtc/decoder) :ltc (ltc/decoder) :artnet (timecode-hub/artnet-decoder)}
                                                 now-ns)
         live (live-state state wall-ms)
         chase-inputs {:timecode timecode
                       :djlink (show-time/djlink-inputs state (djlink/positions) now-ns)
                       :wall-ms wall-ms
                       :scrub (show-time/take-scrub!)
                       :faders (:faders inputs)
                       :live live
                       :input-values input-values}
         before @show-time/!runtime
         t0 (or (:t0-ns before) now-ns)
         now-ms (/ (- (long now-ns) (long t0)) 1e6)
         {:keys [runtime reports]} (show-time/step (assoc before :t0-ns t0) state chase-inputs now-ms)
         pulses (show-time/pulse-view runtime)
         beats (show-time/global-beats runtime)
         [routing-cache routing] (routing-step (:routing-cache runtime) state)
         zone-ctx (zone-remap/routing-ctx routing)
         clock (midi-clock/decoder)
         runtime (midi-beat-step (assoc runtime :routing-cache routing-cache) state clock now-ns now-ms)
         _ (reset! show-time/!runtime runtime)
         playing? (boolean (get-in state [:playback :playing?]))
         {:keys [cues preset-frames chain-frames] :as rendered} (render live input-values (:global runtime)
                                                                        (when playing? (show-time/active-runs live runtime)) pulses zone-ctx
                                                                        (:recording runtime) runtime)
         runtime (assoc runtime :preset-frames preset-frames :chain-frames chain-frames)
         pictures (delay (compose/cue-pictures cues routing))
         composed (frame-service/laser-frames cues pictures routing)
         target-steps (cue-steps cues)
         snapshot (show-time/publish! (cond-> (assoc (dissoc rendered :preset-frames :chain-frames)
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
                                                     :routing routing
                                                     :engine-inputs (me/engine-inputs state wall-ms)
                                                     :pictures pictures
                                                     :composed composed
                                                     :preview (delay (frame-service/preview-data cues composed)))
                                        (seq target-steps) (assoc :target-steps target-steps)))
         _ (profiler/record-tick! (:tick snapshot) started (:at-ns snapshot))
         [runtime stats-due?] (stats-step runtime now-ms)
         [runtime status] (status-step runtime state snapshot timecode
                                       (midi-clock/position clock now-ns) now-ms stats-due?)
         [runtime vibe-reports] (vibe-step runtime state pulses now-ms wall-ms)]
     (when-some [gen (get-in state [:vibe-runtime :latch-gen])]
       (when-not (ex/estop? state)
         (dark-latch/release! gen)))
     (reset! show-time/!runtime runtime)
     (run! events/dispatch! (cond-> (into reports vibe-reports) status (conj status)))
     snapshot)))

(defonce ^:private lock (Object.))

(defonce ^:private !loop
  (atom nil))

(defn- gap-ms
  ^long [prev now]
  (max (timing/nanos->ms (- (long (:nano-ns now)) (long (:nano-ns prev))))
       (- (long (:wall-ms now)) (long (:wall-ms prev)))))

(defn plan-iteration
  "{:tick? :waiting? :dispatch} at now after prev ({:nano-ns :wall-ms}, and
   :waiting?) from state: while streaming with E-STOP off, a wake dispatches
   E-STOP on once, and no tick until it is in state. Else a tick. Pure."
  [prev now state]
  (cond
    (not (and (true? (get-in state [:backend :streaming :running?]))
              (not (ex/estop? state))))
    {:tick? true}

    (:waiting? prev)
    {:tick? false :waiting? true}

    (show-time/woke? prev now)
    {:tick? false :waiting? true
     :dispatch {:event/type :vibe/estop-on :reason :wake :gap-ms (gap-ms prev now)}}

    :else
    {:tick? true}))

(def ^:private ^:const waiting-log-ms 1000)

(defn- step!
  [prev]
  (let [now {:nano-ns (System/nanoTime) :wall-ms (System/currentTimeMillis)}
        {:keys [tick? waiting? dispatch]} (try
                                            (plan-iteration prev now (state/get-raw-state))
                                            (catch Throwable t
                                              (output-errors/report! [:show-clock] t)
                                              {:tick? false :waiting? (:waiting? prev)}))
        log? (and waiting? (or (some? dispatch) (>= (- (long (:wall-ms now)) (long (:logged-ms prev))) waiting-log-ms)))]
    (try
      (if dispatch
        (do (log/warn "Show clock: a gap of" (:gap-ms dispatch) "ms while streaming; E-STOP on")
            (events/dispatch! dispatch))
        (when log?
          (log/warn "Show clock: no tick until E-STOP is on or streaming stops")))
      (when tick?
        (tick! (:nano-ns now) (:wall-ms now))
        (output-errors/ok! [:show-clock]))
      (catch Throwable t
        (output-errors/report! [:show-clock] t)))
    (cond-> (assoc now :waiting? waiting?)
      waiting? (assoc :logged-ms (if log? (:wall-ms now) (:logged-ms prev))))))

(defn- run-clock
  [running?]
  (let [interval (timing/fps->interval-nanos TICK_HZ)
        keep-running? #(deref running?)]
    (loop [deadline (System/nanoTime)
           prev nil]
      (process-priority/wait-if-late! deadline)
      (timing/park-until deadline keep-running?)
      (when @running?
        (let [prev (step! prev)]
          (recur (timing/next-deadline deadline (System/nanoTime) interval) prev))))))

(defn running?
  "Is the clock thread running?"
  []
  (some? @!loop))

(defn start!
  "Start the clock thread with show time reset; nothing if it runs. It
   doesn't wait for a tick the last stop! left running."
  []
  (locking lock
    (when-not @!loop
      (show-time/reset-runtime! (state/get-raw-state))
      (let [running? (atom true)
            thread (worker/daemon-thread "show-clock" (fn []
                                                       (process-priority/real-time! :clock)
                                                       (run-clock running?)))]
        (reset! !loop {:thread thread :running? running?})
        (show-time/set-clock-running! true)
        (.start thread)
        (log/info "Show clock started at" TICK_HZ "ticks a second")))))

(def ^:private stop-wait-ms 1000)

(defn stop!
  "Stop the clock thread and wait up to 1 s for its last tick, even on an
   interrupted thread (its flag is set again); a later tick is warned of and
   left to end. Nothing if it isn't running."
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
