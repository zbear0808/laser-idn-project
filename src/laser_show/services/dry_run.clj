(ns laser-show.services.dry-run
  "A dry run: real streaming engines play cues to sessions that reach no
   device (a driver's :open-dry), for the warm-up at launch and the buffer
   calibration. The frames are lit, so a driver's :open is never called and an
   address never handed on. Apart from the rig's engines, app state and the
   status. One at a time, on a thread of its own, never while output is wanted."
  (:require [clojure.tools.logging :as log]
            [laser-show.animation.effects :as effects]
            [laser-show.animation.presets :as presets]
            [laser-show.animation.show-time :as show-time]
            [laser-show.backend.output-errors :as output-errors]
            [laser-show.backend.output-runtime :as output-runtime]
            [laser-show.backend.streaming-engine :as se]
            [laser-show.common.process-priority :as process-priority]
            [laser-show.common.timing :as timing]
            [laser-show.common.worker :as worker]
            [laser-show.output.driver :as driver]
            [laser-show.output.scan-rate :as scan-rate]
            [laser-show.profiling.frame-profiler :as profiler]
            [laser-show.routing.rig :as rig]
            [laser-show.services.audition :as audition]
            [laser-show.services.offline-render :as offline-render]
            [laser-show.state.domains :as domains]
            [laser-show.state.extractors :as ex]
            [laser-show.state.grid :as grid]
            [laser-show.state.persistent :as persistent]))

(set! *warn-on-reflection* true)
(set! *unchecked-math* :warn-on-boxed)

(def ^:const CUES
  "How many cues a dry run has, starting over when there are fewer."
  60)

(def ^:const STOP_MS
  "How long stop! waits for the dry run's sessions to close."
  3000)

(def ^:private safe-field-types #{:int :choice :boolean})

(defn dry-config
  "What driver's :open-dry gets of config: the values of its :int, :choice
   and :boolean fields, and IDN's :output-config. A :host, a :string and a key
   no field declares may name a device, so they are left out. Pure."
  [{:keys [id] driver-fields :fields} config]
  (select-keys config (cond-> (into [] (comp (filter (comp safe-field-types :type)) (map :key)) driver-fields)
                        (= :idn id) (conj :output-config))))

(defn- laser-kind
  [projector]
  (try
    (let [[id config] (driver/projector-config projector)
          output-driver (driver/lookup id)]
      (when (:open-dry output-driver)
        {:driver output-driver
         :config (dry-config output-driver config)
         :scan-rate (scan-rate/of-projector output-driver (:scan-rate projector))}))
    (catch Exception e
      (log/debug "Dry run: leaving out a laser -" (ex-message e))
      nil)))

(defn laser-kinds
  "What each laser of projectors that is on would send through, {:driver
   :config :scan-rate}, leaving out those without an :open-dry."
  [projectors]
  (into [] (keep laser-kind) (filter rig/enabled? (vals projectors))))

(defn- dry-driver
  [{:keys [id open-dry] :as output-driver} logged?]
  (assoc output-driver
         :open (fn [config ctx]
                 (try
                   (open-dry config ctx)
                   (catch Throwable t
                     (when (and (not ((:cancelled? ctx))) (compare-and-set! logged? false true))
                       (log/info "Dry run: no dry session for" id "-" (output-errors/message t)))
                     (throw t))))))

(defn laser-ids
  "The ids of a dry run's n lasers: :<prefix>-1, …"
  [prefix n]
  (mapv #(keyword (str prefix "-" %)) (range 1 (inc (long n)))))

(defn engines
  "An unstarted engine for each of ids, sending through the dry session of its kind in kinds (laser-kinds)
   what (provider-of id), a fn of a buffered driver's request or nil, gives, at lead-ms; gives-way? as
   create-driver-engine's. In no frame stats."
  [ids kinds provider-of {:keys [lead-ms gives-way?]}]
  (let [dry (into {} (map (fn [kind] [kind (update kind :driver dry-driver (atom false))])) (distinct kinds))
        made (mapv (fn [id kind]
                     (let [{:keys [driver config scan-rate]} (dry kind)
                           provider (provider-of id)]
                       (se/create-driver-engine driver config
                                                (fn provide
                                                  ([] (provider nil))
                                                  ([request] (provider request)))
                                                :id id
                                                :scan-rate scan-rate
                                                :frame-signal show-time/frame-signal
                                                :lead-ms-of (constantly lead-ms)
                                                :gives-way? gives-way?)))
                   ids kinds)]
    (profiler/unlist-sends! ids)
    made))

(defn- on-dry-rig
  [state ids]
  (let [laser {:enabled? true :zone-groups (vec (keys (:zone-groups state)))}
        calibration {:items (mapv (fn [id] {:effect-id id :enabled? true :params (effects/get-default-params id)})
                                  [:rgb-curves :corner-pin])}]
    (-> state
        (assoc :projectors (zipmap ids (repeat laser))
               :virtual-projectors {}
               :rig (:rig (domains/build-initial-state))
               :vibe-runtime {})
        (assoc-in [:chains :projector-effects] (zipmap ids (repeat calibration))))))

(defn- grid-cues
  [state ids]
  (let [dry (on-dry-rig state ids)]
    (mapv (fn [[_ id]] {:state dry :key (grid/cue-key id)})
          (sort-by key (grid/layout state :cues)))))

(defn- preset-cues
  [state ids]
  (let [dry (on-dry-rig state ids)]
    (mapv (fn [{:keys [id]}]
            (let [cue-id (random-uuid)]
              {:state (assoc-in dry [:chains :cue-chains cue-id]
                                (:cue (audition/read-item {:kind :library-preset :id id})))
               :key (grid/cue-key cue-id)}))
          presets/all-presets)))

(defn cues
  "The CUES cues to play, {:state :key}: state's grid, then the default show's cues it doesn't have,
   then each preset alone, then from the first again. Each state's rig is the lasers ids, each in
   every zone group, with the default safety zone and calibration."
  [state ids]
  (let [open-show (grid-cues state ids)
        open? (into #{} (map :key) open-show)
        found (into [] (comp (mapcat (fn [cues-of] (cues-of))) (take CUES))
                    [(constantly open-show)
                     #(remove (comp open? :key) (grid-cues (persistent/default-show-state (domains/build-initial-state)) ids))
                     #(preset-cues (domains/build-initial-state) ids)])]
    (into [] (take CUES) (cycle found))))

(defn play-cue!
  "Put a cue of cues' first ticks ticks in !tick, a frame interval apart, the first no sooner than
   due, and give when the next is due. Ends early once (going?) is false or when a tick doesn't render."
  [{:keys [state key]} ticks !tick due going?]
  (let [beat (/ (ex/bpm state) 60.0 (double se/DEFAULT_FPS))
        interval (timing/fps->interval-nanos se/DEFAULT_FPS)
        !due (volatile! due)
        show! (fn [_ tick]
                (process-priority/wait-if-late! @!due)
                (timing/park-until @!due going?)
                (if (going?)
                  (do (reset! !tick tick)
                      (vswap! !due timing/next-deadline (System/nanoTime) interval))
                  (reduced nil)))]
    (try
      (offline-render/play! state key (mapv #(* beat (double %)) (range ticks)) {} show!)
      (catch Throwable t
        (log/debug t "Dry run: skipping a cue that doesn't render")))
    @!due))

(defn- stop-engines!
  [dry-engines]
  (let [threads (mapv (fn [engine] (worker/daemon-thread "dry-run-stop" (bound-fn* #(se/stop-all! [engine])))) dry-engines)]
    (run! (fn [^Thread thread] (.start thread)) threads)
    (run! (fn [^Thread thread] (.join thread)) threads)))

(defn stream!
  "(f) while dry-engines stream: started before it, while (going?), and
   stopped after it, whatever it does."
  [dry-engines going? f]
  (try
    (run! #(when (going?) (se/start! %)) dry-engines)
    (f)
    (finally
      (stop-engines! dry-engines))))

(defonce ^:private !run (atom nil))

(defn cancel!
  "Tell the dry run to stop, and return at once: its own thread closes its
   sessions. Nothing when none runs. What output-runtime/open! is given, so a
   Stream pressed from then on ends it."
  []
  (some-> @!run :cancelled? (reset! true))
  nil)

(defn- await-end!
  [^Thread thread]
  (when thread
    (worker/join-fully thread STOP_MS)
    (when (.isAlive thread)
      (log/warn "The dry run is still closing its sessions after" STOP_MS "ms; leaving it behind"))))

(defn stop!
  "cancel!, then wait up to STOP_MS for its threads to end and its sessions
   to close. Idempotent."
  []
  (cancel!)
  (when-let [{:keys [thread] :as run} @!run]
    (await-end! thread)
    (compare-and-set! !run run nil)))

(defn- output-wanted?
  []
  (pos? (long (:wanted (output-runtime/status) 0))))

(defn start!
  "cancel! the last dry run and, once it has ended, run (work going?), which ends soon after (going?) is
   false, on a thread named thread-name. Returns at once, a run cancel! ends from then on. A promise of what it returns, of {:outcome :streaming} when output is wanted (work
   isn't called), or of {:outcome :failed :message} when it throws."
  [thread-name work]
  (let [result (promise)
        before (promise)
        cancelled? (atom false)
        going? (fn [] (not @cancelled?))
        thread (worker/daemon-thread
                thread-name
                (fn []
                  (deliver result
                           (try
                             (await-end! @before)
                             (if (output-wanted?)
                               {:outcome :streaming}
                               (output-errors/without-reports (work going?)))
                             (catch Throwable t
                               (log/warn t "The" thread-name "failed")
                               {:outcome :failed :message (output-errors/message t)})))))]
    (let [[old _] (reset-vals! !run {:cancelled? cancelled? :thread thread})]
      (some-> (:cancelled? old) (reset! true))
      (deliver before (:thread old)))
    (.start thread)
    result))
