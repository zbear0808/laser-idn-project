(ns laser-show.services.warm-up
  "Warms the output at launch: real streaming engines send CUES cues, each for
   TICKS_PER_CUE ticks, to sessions that reach no device (a driver's
   :open-dry), so the JVM has compiled the send path before the first lit
   frame. The frames are lit, so a driver's :open is never called and an
   address never handed on. Apart from the rig's engines, app state and the status."
  (:require [clojure.tools.logging :as log]
            [laser-show.animation.effects :as effects]
            [laser-show.animation.presets :as presets]
            [laser-show.animation.show-time :as show-time]
            [laser-show.backend.multi-engine :as me]
            [laser-show.backend.output-errors :as output-errors]
            [laser-show.backend.output-runtime :as output-runtime]
            [laser-show.backend.streaming-engine :as se]
            [laser-show.common.timing :as timing]
            [laser-show.common.worker :as worker]
            [laser-show.output.driver :as driver]
            [laser-show.output.fields :as fields]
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

(def ^:const SESSIONS
  "How many dry sessions play at once. The JVM compiles by how often code has run: they send 11,520
   frames in the warm-up's 120 ticks, and one of two drivers' half still passes the 5,000 calls its
   optimizing compiler waits for."
  96)

(def ^:const CUES
  "How many cues the warm-up plays, starting over when there are fewer."
  60)

(def ^:const TICKS_PER_CUE
  "How many ticks each cue plays for."
  2)

(def ^:const STOP_MS
  "How long stop! waits for the warm-up's sessions to close."
  3000)

(def ^:private safe-field-types #{:int :choice :boolean})

(defn dry-config
  "What driver's :open-dry gets of config: the values of its :int, :choice
   and :boolean fields, and IDN's :output-config. A :host, a :string and a key
   no field declares may name a device, so they are left out. Pure."
  [{:keys [id] driver-fields :fields} config]
  (select-keys config (cond-> (into [] (comp (filter (comp safe-field-types :type)) (map :key)) driver-fields)
                        (= :idn id) (conj :output-config))))

(defn- output-kind
  [projector]
  (try
    (let [[id config] (driver/projector-config projector)
          output-driver (driver/lookup id)]
      (when (:open-dry output-driver)
        {:driver output-driver
         :config (dry-config output-driver config)
         :scan-rate (scan-rate/of-projector output-driver (:scan-rate projector))}))
    (catch Exception e
      (log/debug "Warm-up: leaving out a laser -" (ex-message e))
      nil)))

(defn output-kinds
  "The different {:driver :config :scan-rate} the lasers of projectors that are
   on would send through, those with an :open-dry; IDN's alone when none has one."
  [projectors]
  (or (seq (distinct (keep output-kind (filter rig/enabled? (vals projectors)))))
      [(output-kind {})]))

(defn- dry-driver
  [{:keys [id open-dry] :as output-driver} logged?]
  (assoc output-driver
         :open (fn [config ctx]
                 (try
                   (open-dry config ctx)
                   (catch Throwable t
                     (when (and (not ((:cancelled? ctx))) (compare-and-set! logged? false true))
                       (log/info "Warm-up: no dry session for" id "-" (output-errors/message t)))
                     (throw t))))))

(defn- laser-ids []
  (mapv #(keyword (str "warm-up-" %)) (range 1 (inc SESSIONS))))

(defn- engines
  [kinds !tick]
  (let [ids (laser-ids)
        kinds (mapv #(update % :driver dry-driver (atom false)) kinds)
        made (mapv (fn [id {:keys [driver config scan-rate]}]
                     (se/create-driver-engine driver config
                                              (fn provide
                                                ([] (provide nil))
                                                ([request] (when-let [tick @!tick]
                                                             (me/projector-frame id tick request))))
                                              :id id
                                              :scan-rate scan-rate
                                              :frame-signal show-time/frame-signal
                                              :lead-ms-of (constantly (:default fields/lead-ms))))
                   ids (cycle kinds))]
    (profiler/unlist-sends! ids)
    made))

(defn- on-dry-rig
  [state]
  (let [ids (laser-ids)
        laser {:enabled? true :zone-groups (vec (keys (:zone-groups state)))}
        calibration {:items (mapv (fn [id] {:effect-id id :enabled? true :params (effects/get-default-params id)})
                                  [:rgb-curves :corner-pin])}]
    (-> state
        (assoc :projectors (zipmap ids (repeat laser))
               :virtual-projectors {}
               :rig (:rig (domains/build-initial-state))
               :vibe-runtime {})
        (assoc-in [:chains :projector-effects] (zipmap ids (repeat calibration))))))

(defn- grid-cues
  [state]
  (let [dry (on-dry-rig state)]
    (mapv (fn [[_ id]] {:state dry :key (grid/cue-key id)})
          (sort-by key (grid/layout state :cues)))))

(defn- preset-cues
  [state]
  (let [dry (on-dry-rig state)]
    (mapv (fn [{:keys [id]}]
            (let [cue-id (random-uuid)]
              {:state (assoc-in dry [:chains :cue-chains cue-id]
                                (:cue (audition/read-item {:kind :library-preset :id id})))
               :key (grid/cue-key cue-id)}))
          presets/all-presets)))

(defn cues
  "The CUES cues to play, {:state :key}: state's grid, then the default show's cues it doesn't have,
   then each preset alone, then from the first again. Each state's rig is the dry sessions' lasers,
   with the default safety zone and calibration."
  [state]
  (let [open-show (grid-cues state)
        open? (into #{} (map :key) open-show)
        found (into [] (comp (mapcat (fn [cues-of] (cues-of))) (take CUES))
                    [(constantly open-show)
                     #(remove (comp open? :key) (grid-cues (persistent/default-show-state (domains/build-initial-state))))
                     #(preset-cues (domains/build-initial-state))])]
    (into [] (take CUES) (cycle found))))

(defn- cue-ticks
  [{:keys [state key]}]
  (try
    (let [beat (/ (ex/bpm state) 60.0 (double se/DEFAULT_FPS))]
      (vals (offline-render/cue-ticks state key (mapv #(* beat (double %)) (range TICKS_PER_CUE)) {})))
    (catch Throwable t
      (log/debug t "Warm-up: skipping a cue that doesn't render")
      nil)))

(defn- play!
  [state !tick going?]
  (let [interval (timing/fps->interval-nanos se/DEFAULT_FPS)
        show! (fn [due tick]
                (timing/park-until due going?)
                (if (going?)
                  (do (reset! !tick tick)
                      (timing/next-deadline due (System/nanoTime) interval))
                  (reduced due)))]
    (timing/park-until (transduce (mapcat cue-ticks) (completing show!) (System/nanoTime) (cues state))
                       going?)))

(defn- stop-engines!
  [dry-engines]
  (let [threads (mapv (fn [engine] (worker/daemon-thread "warm-up-stop" (bound-fn* #(se/stop-all! [engine])))) dry-engines)]
    (run! (fn [^Thread thread] (.start thread)) threads)
    (run! (fn [^Thread thread] (.join thread)) threads)))

(defn- warm!
  [state cancelled?]
  (let [began (System/nanoTime)
        going? (fn [] (not @cancelled?))
        !tick (atom nil)
        dry-engines (engines (output-kinds (:projectors state)) !tick)]
    (try
      (run! #(when (going?) (se/start! %)) dry-engines)
      (play! state !tick going?)
      (finally
        (stop-engines! dry-engines)))
    (log/info (format "Warm-up %s after %d ms: %d dry sessions of %s"
                      (if (going?) "done" "stopped")
                      (timing/nanos->ms (- (System/nanoTime) began))
                      SESSIONS
                      (pr-str (vec (distinct (map :driver-id dry-engines))))))))

(defonce ^:private !run (atom nil))

(defn cancel!
  "Tell the warm-up to stop, and return at once: its own thread closes its
   sessions. Nothing when none runs."
  []
  (some-> @!run :cancelled? (reset! true))
  nil)

(defn stop!
  "cancel!, then wait up to STOP_MS for its threads to end and its sessions
   to close. Idempotent."
  []
  (cancel!)
  (when-let [^Thread thread (:thread @!run)]
    (worker/join-fully thread STOP_MS)
    (when (.isAlive thread)
      (log/warn "The warm-up is still closing its sessions after" STOP_MS "ms; leaving it behind"))
    (reset! !run nil)))

(defn- output-wanted?
  []
  (pos? (long (:wanted (output-runtime/status) 0))))

(defn start!
  "Warm the output with state's cues and the drivers of its lasers that are on, on a thread of its
   own, which ends by itself; not while output is wanted. The caller hands cancel! to
   output-runtime/open! first, so a Stream pressed from then on ends it."
  [state]
  (stop!)
  (let [cancelled? (atom false)
        thread (worker/daemon-thread
                "warm-up"
                (fn []
                  (try
                    (when-not (output-wanted?)
                      (output-errors/without-reports (warm! state cancelled?)))
                    (catch Throwable t
                      (log/warn t "The warm-up failed; the first seconds of output may be slow")))))]
    (reset! !run {:cancelled? cancelled? :thread thread})
    (.start thread)
    nil))
