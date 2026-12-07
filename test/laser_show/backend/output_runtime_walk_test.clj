(ns laser-show.backend.output-runtime-walk-test
  "A seeded walk of lifecycle steps and driver faults through the real output
   runtime (plans/2026-12-01-agent-practices-review/09@40257272 §5). Two projectors
   stream through recording drivers (laser-show.output.recording-driver) and
   one through IDN to fake DACs on loopback. Each walk picks from its seed
   each projector's frame rate (60, 10, 3 or 1 fps: its engines' :fps) and
   whether a show clock ticks every 16 ms at first, publishing what the
   show clock would for one cue, a lit line to All, so each projector draws
   light while it ticks; without one, the engines pace themselves and draw
   nothing. The steps: Stream, Stop, enable or disable a projector;
   move the IDN projector's port to the other fake DAC, or change a
   recording driver's Port; set the IDN projector's colour depth to 12,
   which IDN can't send, or back to 8; make the next open fail (plainly or
   busy) or block (giving up once cancelled, or not); make the next send
   throw (plainly, {:reopen? true} or {:busy? true}) or block (then return,
   or throw one of those: an error that comes late when the engine was
   stopped meanwhile); block the next close; drain! (giving the command
   running 0 ms to 2 s, on a thread interrupted before it or 10 ms into
   it, or not, as a stop or the shutdown hook can be) and open! again with
   streaming off, as an app restart does; pause the clock's ticks for 50-230 ms, under
   show-time/STALE_MS, so the engines it paces send the newest frame again;
   stop the clock if it runs, or start it, so the engines go from one pace
   to the other mid-stream
   (plans/2026-12-02-idn-conformance/00-overview.md@40257272, Round 3); wait.
   Each step comes 0-200 ms after the one before, so most land while the
   runtime is still busy with earlier ones.

   A wait, and a colour depth step, let the runtime settle (settle!):
   nothing queued or running, no injected block left, the threads of the
   engines out of the registry ended, and every one-shot fault recovered
   from, so each wanted projector streams, or says why it can't be built.
   Then it checks 09 §5's invariants on what settled, never on rates
   (check):
   1. streaming off: the registry is empty, nothing is sent for 300 ms, and
      every IDN sender has sent its close pair;
   2. streaming on: the registry holds exactly the wanted projectors whose
      engine can be built, each with one running engine built from its
      fingerprint and config, and each streams, sending light within
      B_LIGHT_MS while the clock ticks; one that can't be built (at a
      colour depth of 12) has no engine and its status says why, and the
      others start all the same (04 #6); no other engine runs;
   3. a session is closed at most once (once unless it is a running
      engine's) and gets nothing after its :close! or a :reopen? error
      (C-3, C-4, C-8);
   4. each driver call runs on the thread C-7 names, so none on
      output-lifecycle, and app state holds no thread, socket or engine;
   5. :streaming only for a running engine whose live thread opened a
      session and tried a frame within STUCK_MS; an engine's error, and its
      end, are reported only by the projector's engine in the registry, on
      its own thread (checked as they are reported);
   7. after a send that threw an error without :reopen?, the session's next
      send is [] (C-2), unless the session ended first.
   At every step too: no engine starts while another of its projector runs
   (Phase 4 invariant 1), and drain! leaves the registry empty and nothing
   wanted, never throws, and leaves its thread's interrupt flag set when it
   was interrupted. At the end,
   what reached the fake DACs, lit frames too, keeps the IDN stream rules
   (idn-mock.wire/check), among them the configuration at most 250 ms from
   the last (Stream §2.2), at every frame rate. Invariant 6, how long Stop and
   drain! take, is output-runtime-walk-timing-test (^:timing).

   A failure prints the seed, the frame rates and clock it picked, the steps
   up to it, what failed and what the runtime held. To run one seed:
   OUTPUT_WALK_SEED=<seed>; seeds 1 to n: OUTPUT_WALK_SEEDS=<n>."
  (:require [clojure.string :as str]
            [clojure.test :refer [deftest is]]
            [idn-mock.receiver :as dac]
            [idn-mock.wire :as wire]
            [laser-show.animation.show-time :as show-time]
            [laser-show.backend.multi-engine :as me]
            [laser-show.backend.output-errors :as output-errors]
            [laser-show.backend.output-runtime :as output-runtime]
            [laser-show.backend.streaming-engine :as se]
            [laser-show.events.core :as events]
            [laser-show.idn.hello :as hello]
            [laser-show.idn.stream :as stream]
            [laser-show.output.driver :as driver]
            [laser-show.output.recording-driver :as rd]
            [laser-show.routing.rig :as rig]
            [laser-show.state.core :as state]
            [laser-show.state.domains :as domains])
  (:import [java.net DatagramSocket]
           [java.util Random SplittableRandom]))

(def ^:private steps 15)

(def ^:private seeds
  (cond
    (System/getenv "OUTPUT_WALK_SEED") [(parse-long (System/getenv "OUTPUT_WALK_SEED"))]
    (System/getenv "OUTPUT_WALK_SEEDS") (range 1 (inc (parse-long (System/getenv "OUTPUT_WALK_SEEDS"))))
    :else (range 1 11)))

(def ^:private ^:const SETTLE_MS
  "How long a wait may take to settle: a Stop of three stuck engines
   (STOP_JOIN_MS + 3 CLOSE_MS), a sync after it, and the reopens and retries
   (REOPEN_MS) of the faults that hit them, with room for a loaded machine."
  10000)

(def ^:private recording
  "The projectors on recording drivers, and their drivers' ids."
  {:a :test/walk-a :b :test/walk-b})


;; The world: per seed, two fake DACs, the recording drivers, app state and
;; what the walk keeps

(defn- problem! [world message]
  (swap! (:problems world) conj message))

(defn- take-fault!
  "The fault the walk left for projector id's next call of kind (:open-fail
   :open-block :send-throw :send-block :close-block, or [:send-throw i] for
   send i's own after its block), taken: only that call gets it."
  [world id kind]
  (let [[old] (swap-vals! (:faults world) dissoc [id kind])]
    (get old [id kind])))

(defn- block!
  "An injected block: wait ms, or until (cancelled?) says true when given,
   counted in :blocked while it lasts (settle! waits for none)."
  [world ms cancelled?]
  (swap! (:blocked world) inc)
  (try
    (let [deadline (+ (System/nanoTime) (* (long ms) 1000000))]
      (while (and (< (System/nanoTime) deadline) (not (and cancelled? (cancelled?))))
        (Thread/sleep 2)))
    (finally
      (swap! (:blocked world) dec))))

(defn- fault-data
  "The ex-data a fault of kind throws with."
  [kind]
  (case kind
    :plain {}
    :reopen {:reopen? true}
    :busy {:busy? true :holder "Walk test"}))

(defn- b-lit?
  "Is point p lit: a colour above 1e-6 (docs/OUTPUT_DRIVERS.md §1.1)?"
  [[_ _ r g b]]
  (or (< 1e-6 (double r)) (< 1e-6 (double g)) (< 1e-6 (double b))))

(defn- walk-driver
  "A recording driver with a Port field for projector id, whose calls take
   the walk's faults (take-fault!). :opened holds the sessions an open
   returned; :reopens, for each session a send's {:reopen? true} ended, how
   long the call log was then; :b-sends, for each session, every send in
   order as [points outcome], outcome :ok, :error, or :reopen for an error
   with {:reopen? true}; :b-lit-at, for each session, when (System/nanoTime)
   a send with a lit point last returned."
  [world id]
  (let [rec (rd/recording-driver
             {:id (recording id)
              ;; The walk reads the calls, not the frames: keep one lit
              ;; frame, not all of them
              :keep 1
              :fail-open? (fn [_] (take-fault! world id :open-fail))
              :on-open (fn [_ _ {:keys [cancelled?]}]
                         (when-let [{:keys [ms gives-up?]} (take-fault! world id :open-block)]
                           (block! world ms (when gives-up? cancelled?))
                           (when (and gives-up? (cancelled?))
                             (throw (ex-info "test: open gave up" {})))))
              ;; It blocks itself, so that the block is counted. A block that
              ;; ends in an error leaves it for this very send (i), which
              ;; asks :fail-send? next: a late error, if the engine was
              ;; stopped meanwhile
              :block-send-ms (fn [i]
                               (when-let [{:keys [ms then]} (take-fault! world id :send-block)]
                                 (block! world ms nil)
                                 (when then
                                   (swap! (:faults world) assoc [id [:send-throw i]] (fault-data then))))
                               nil)
              :fail-send? (fn [i] (or (take-fault! world id [:send-throw i])
                                      (take-fault! world id :send-throw)))})
        {:keys [open send-frame! close!]} (:driver rec)
        opened (atom #{})
        reopens (atom {})
        sends (atom {})
        lit-at (atom {})]
    (assoc rec
           :opened opened
           :reopens reopens
           :b-sends sends
           :b-lit-at lit-at
           :driver (assoc (:driver rec)
                          :fields [{:key :port :label "Port" :type :int :min 1 :max 65535}]
                          :open (fn [config ctx]
                                  (let [session (open config ctx)]
                                    (swap! opened conj (:session (meta session)))
                                    session))
                          :send-frame! (fn [session frame]
                                         (let [s (:session (meta session))
                                               sent! #(swap! sends update s (fnil conj []) [(count frame) %])]
                                           (try
                                             (let [result (send-frame! session frame)]
                                               (sent! :ok)
                                               (when (some b-lit? frame)
                                                 (swap! lit-at assoc s (System/nanoTime)))
                                               result)
                                             (catch Throwable t
                                               (let [reopen? (:reopen? (ex-data t))]
                                                 (when reopen?
                                                   (swap! reopens assoc s (count @(:calls rec))))
                                                 (sent! (if reopen? :reopen :error)))
                                               (throw t)))))
                          :close! (fn [session]
                                    (close! session)
                                    (when-let [ms (take-fault! world id :close-block)]
                                      (block! world ms nil)))))))

(defn- projectors [dac-port]
  {:a {:name "Walk A" :driver :test/walk-a :driver-config {:port 1} :enabled? true :zone-groups [:all]}
   :b {:name "Walk B" :driver :test/walk-b :driver-config {:port 1} :enabled? true :zone-groups [:all]}
   :i {:name "Walk IDN" :host "127.0.0.1" :port dac-port :service-id 1 :enabled? true :zone-groups [:all]
       :output-config {:color-bit-depth 8 :xy-bit-depth 16}}})

(defn- tracking-start!
  "start! that keeps each engine it started, and its thread, in :engines,
   and notes a start while another engine of the projector still runs
   (Phase 4 invariant 1)."
  [world start!]
  (fn [engine]
    (when (some (fn [{e :engine}] (and (= (:id e) (:id engine)) (se/running? e))) @(:engines world))
      (problem! world (str "one engine each: " (:id engine) " started while another of it runs")))
    (let [started (start! engine)]
      (swap! (:engines world) conj {:engine engine :thread @(:thread engine)})
      started)))

(defn- reported-by-its-engine!
  "Invariant 5, as it happens: what goes under [:engine id], an error or its
   end, comes only from id's engine in the registry, on its own thread. A
   stopped run reports nothing (streaming-engine/report-error!)."
  [world k]
  (when (and (vector? k) (= :engine (first k)))
    (let [id (second k)
          e (get-in (output-runtime/registry) [id :engine])]
      (when-not (and e (identical? (Thread/currentThread) @(:thread e)))
        (problem! world (str "inv 5: [:engine " id "] was reported on " (.getName (Thread/currentThread))
                             ", not by " id "'s engine in the registry"))))))

(defn- timed-stop-all!
  "stop-all! that notes one taking longer than STOP_JOIN_MS plus CLOSE_MS
   for each engine it stopped, and 300 ms (invariant 6)."
  [world stop-all!]
  (fn [engines]
    (let [t0 (System/nanoTime)
          stopped (stop-all! engines)
          ms (/ (- (System/nanoTime) t0) 1e6)]
      (when (> ms (+ se/STOP_JOIN_MS (* (count stopped) se/CLOSE_MS) 300))
        (problem! world (str "inv 6: stop-all! of " (count stopped) " engine(s) took " (long ms) " ms")))
      stopped)))

(defn- walk-setup
  "How a walk starts, from seed: each projector's frame rate, which its
   engines keep to the end, and whether a show clock ticks. From a
   SplittableRandom of its own: java.util.Random's first draws hardly change
   from one seed to the next."
  [seed]
  (let [r (SplittableRandom. (long seed))]
    {:fps (into (sorted-map) (for [id [:a :b :i]] [id (nth [60 10 3 1] (.nextInt r 4))]))
     :clock? (.nextBoolean r)}))

(def ^:private b-lit-line
  "What the walk's one cue draws, to All: 50 lit points across the middle."
  (mapv (fn [i] [(- (/ i 49.0) 0.5) 0.0 1.0 1.0 1.0]) (range 50)))

(defn- b-lit-tick
  "[cache tick]: the tick the show clock would publish now for one cue
   drawing b-lit-line to All (services/show_clock.clj tick!): the routing
   from app state as it is now, the cached one while nothing it reads
   changed (rig/cached-routing with cache), and what the engines take from
   the same state (multi-engine/engine-inputs), for :a, :b and :i."
  [cache]
  (let [state (state/get-raw-state)
        [cache routing] (rig/cached-routing cache (rig/routing-inputs state nil))]
    [cache {:at-ns (System/nanoTime)
            :playing? true
            :cues [{:cell [0 0] :zone-frames {:all b-lit-line}}]
            :routing routing
            :engine-inputs (me/engine-inputs state (System/currentTimeMillis))}]))

(defn- start-walk-clock!
  "A thread that publishes a tick every 16 ms (b-lit-tick), as the show
   clock would, while :clock-on? holds and :paused-until (System/nanoTime)
   has passed, until :clock-done? is set. It publishes under :clock-lock,
   so no tick comes after the clock stops (set-walk-clock!)."
  ^Thread [world]
  (let [lock (:clock-lock world)
        cache (volatile! nil)]
    (doto (Thread. (fn []
                     (while (not @(:clock-done? world))
                       (Thread/sleep 16)
                       (locking lock
                         (when (and @(:clock-on? world) (< (long @(:paused-until world)) (System/nanoTime)))
                           (let [[c tick] (b-lit-tick @cache)]
                             (vreset! cache c)
                             (show-time/publish! tick))))))
                   "walk-clock")
      (.setDaemon true)
      (.start))))

(defn- set-walk-clock!
  "Start or stop the walk's show clock. Stopped, it leaves no tick behind,
   as before it first ran (app/start-test!), so the engines pace themselves
   and the frame providers draw nothing instead of reporting a stalled
   clock."
  [world on?]
  (let [lock (:clock-lock world)]
    (locking lock
      (reset! (:clock-on? world) (boolean on?))
      (show-time/set-clock-running! (boolean on?))
      (when-not on?
        (show-time/reset-runtime!)))))

(defn- with-world
  "(f world) on a fresh world: two fake DACs, the walk's recording drivers
   registered, app state with :a, :b and :i enabled and streaming off, the
   runtime open, and setup's (walk-setup): each projector's engines at its
   frame rate, and the show clock ticking or not. Afterwards the runtime is
   drained, every engine the walk started stopped, its blocks waited out,
   the clock stopped, and the drivers and the DACs gone. With timing?,
   stop-all! is timed too."
  [timing? setup f]
  (let [dacs [(dac/start!) (dac/start!)]
        world {:dacs dacs
               :faults (atom {})
               :blocked (atom 0)
               :engines (atom [])
               :problems (atom [])
               :clock-lock (Object.)
               :clock-on? (atom false)
               :paused-until (atom 0)
               :clock-done? (atom false)
               :timing? timing?}
        world (assoc world :recs {:a (walk-driver world :a) :b (walk-driver world :b)})
        create-driver-engine se/create-driver-engine
        start! se/start!
        stop-all! se/stop-all!
        report! output-errors/report!
        ok! output-errors/ok!]
    (output-runtime/open!)
    (output-errors/clear!)
    (set-walk-clock! world false)
    (set-walk-clock! world (:clock? setup))
    (run! (comp driver/register! :driver) (vals (:recs world)))
    (let [clock (start-walk-clock! world)]
      (try
        (state/init-state! (-> (domains/build-initial-state)
                               (assoc :projectors (projectors (:port (first dacs))))
                               (assoc-in [:backend :output :drivers] (driver/descriptors))))
        (with-redefs [se/create-driver-engine (fn [driver config provider & opts]
                                                (let [id (:id (apply hash-map opts))]
                                                  (apply create-driver-engine driver config provider
                                                         :fps (get-in setup [:fps id] se/DEFAULT_FPS) opts)))
                      se/start! (tracking-start! world start!)
                      se/stop-all! (if timing? (timed-stop-all! world stop-all!) stop-all!)
                      output-errors/report! (fn [k e]
                                              (reported-by-its-engine! world k)
                                              (report! k e))
                      output-errors/ok! (fn [k]
                                          (reported-by-its-engine! world k)
                                          (ok! k))]
          (f world))
        (finally
          (output-runtime/drain! 2000)
          (run! (comp se/stop! :engine) @(:engines world))
          (dac/wait-for! #(zero? @(:blocked world)) 3000)
          (reset! (:clock-done? world) true)
          (.join clock 1000)
          (set-walk-clock! world false)
          (output-runtime/open!)
          (output-errors/clear!)
          (run! driver/unregister! (vals recording))
          (run! dac/stop! dacs))))))


;; Steps

(defn- next-step
  "A random step, from rng alone: a seed always walks the same steps."
  [^Random rng]
  (let [r (.nextInt rng 100)
        pick #(nth % (.nextInt rng (count %)))
        rec-id #(pick [:a :b])
        ms #(+ 100 (.nextInt rng 1400))]
    (cond
      (< r 12) {:step :stream}
      (< r 21) {:step :stop}
      (< r 27) {:step :enable :id (pick [:a :b :i])}
      (< r 33) {:step :disable :id (pick [:a :b :i])}
      (< r 38) {:step :edit-port}
      (< r 44) {:step :edit-config :id (rec-id) :value (inc (.nextInt rng 4))}
      (< r 49) {:step :fail-open :id (rec-id) :kind (pick [:plain :busy])}
      (< r 54) {:step :block-open :id (rec-id) :ms (ms) :gives-up? (.nextBoolean rng)}
      (< r 61) {:step :throw-send :id (rec-id) :kind (pick [:plain :reopen :busy])}
      (< r 68) {:step :block-send :id (rec-id) :ms (ms) :then (pick [nil nil :plain :reopen :busy])}
      (< r 74) {:step :block-close :id (rec-id) :ms (ms)}
      (< r 79) {:step :drain :timeout-ms (pick [0 50 250 2000]) :interrupt (pick [nil :before :during])}
      (< r 82) {:step :pause-ticks :ms (+ 50 (.nextInt rng 181))}
      (< r 88) {:step :clock}
      ;; It draws nothing more from the seed: a seed's other steps don't depend on it
      (< r 92) {:step :color-depth}
      :else {:step :wait})))

(defn- dispatch! [event]
  (events/event-handler event))

(defn- drain-on-a-thread!
  "drain! timeout-ms on a thread of its own, so the walk's thread keeps its
   interrupt flag: interrupted :before it calls drain! (by itself), or
   :during, 10 ms into it (by the walk), or not (nil). Returns {:threw
   throwable-or-nil :flag? whether its flag was set when drain! returned},
   read only once any interrupt was sent."
  [timeout-ms interrupt]
  (let [entered? (atom false)
        sent? (atom (not= :during interrupt))
        result (atom nil)
        t (Thread. ^Runnable
                   (fn []
                     (when (= :before interrupt) (.interrupt (Thread/currentThread)))
                     (reset! entered? true)
                     (let [threw (try (output-runtime/drain! timeout-ms) nil
                                      (catch Throwable e e))]
                       (while (not @sent?) (Thread/onSpinWait))
                       (reset! result {:threw threw :flag? (Thread/interrupted)})))
                   "walk-drain")]
    (.start t)
    (when (= :during interrupt)
      (while (not @entered?) (Thread/onSpinWait))
      (Thread/sleep 10)
      (.interrupt t)
      (reset! sent? true))
    (.join t 15000)
    @result))

(defn- run-step!
  "Take step: an event through the pipeline, a fault left for the next
   call it names, drain! and open! again, a pause in the clock's ticks
   (nothing without a clock), the clock started if it is stopped and stopped
   if it runs, the IDN projector's colour depth set to 12 if it is 8 and to
   8 if it is 12, or nothing (a wait). Notes drain! throwing, losing an
   interrupt, leaving an engine in the registry or a projector wanted, or
   (with :timing?) taking longer than its timeout plus STOP_JOIN_MS,
   CLOSE_MS for each projector, and 300 ms."
  [world {:keys [step id kind ms timeout-ms interrupt] :as s}]
  (case step
    :stream (dispatch! {:event/type :idn/start-multi-streaming})
    :stop (dispatch! {:event/type :idn/stop-multi-streaming})
    :enable (dispatch! {:event/type :projectors/set-enabled :projector-id id :enabled? true})
    :disable (dispatch! {:event/type :projectors/set-enabled :projector-id id :enabled? false})
    :edit-port (let [port (get-in (state/get-raw-state) [:projectors :i :port])]
                 (dispatch! {:event/type :projectors/update-settings :projector-id :i
                             :updates {:port (first (remove #{port} (map :port (:dacs world))))}}))
    :edit-config (dispatch! {:event/type :projectors/update-driver-config :projector-id id
                             :key :port :value (str (:value s))})
    :color-depth (let [depth (get-in (state/get-raw-state) [:projectors :i :output-config :color-bit-depth])]
                   (dispatch! {:event/type :projectors/update-settings :projector-id :i
                               :updates {:output-config {:color-bit-depth (if (= 12 depth) 8 12) :xy-bit-depth 16}}}))
    :fail-open (swap! (:faults world) assoc [id :open-fail] (fault-data kind))
    :block-open (swap! (:faults world) assoc [id :open-block] (select-keys s [:ms :gives-up?]))
    :throw-send (swap! (:faults world) assoc [id :send-throw] (fault-data kind))
    :block-send (swap! (:faults world) assoc [id :send-block] (select-keys s [:ms :then]))
    :block-close (swap! (:faults world) assoc [id :close-block] ms)
    :drain (let [t0 (System/nanoTime)
                 {:keys [threw flag?] :as result} (drain-on-a-thread! timeout-ms interrupt)]
             (let [took (/ (- (System/nanoTime) t0) 1e6)
                   limit (+ timeout-ms se/STOP_JOIN_MS (* 3 se/CLOSE_MS) 300)]
               (when (and (:timing? world) (> took limit))
                 (problem! world (str "inv 6: drain! " timeout-ms " took " (long took) " ms"))))
             (cond
               (nil? result) (problem! world "drain! did not return within 15 s")
               threw (problem! world (str "drain! threw " threw))
               (and interrupt (not flag?)) (problem! world (str "drain! interrupted " (name interrupt) " lost the interrupt")))
             (when (seq (output-runtime/registry))
               (problem! world (str "drain! left " (vec (keys (output-runtime/registry))) " in the registry")))
             (when-let [wanted (:wanted (output-runtime/status))]
               (when (pos? wanted)
                 (problem! world (str "drain! left " wanted " projector(s) wanted"))))
             (output-runtime/open!)
             (state/assoc-in-state! [:backend :streaming :running?] false))
    :pause-ticks (reset! (:paused-until world) (+ (System/nanoTime) (* (long ms) 1000000)))
    :clock (set-walk-clock! world (not @(:clock-on? world)))
    :wait nil))


;; Settling

(defn- streaming? []
  (true? (get-in (state/get-raw-state) [:backend :streaming :running?])))

(defn- in-registry? [registry engine]
  (some #(identical? engine (:engine %)) (vals registry)))

(defn- b-cant-build
  "{id message} of the wanted projectors (want, output-runtime/wanted) whose
   engine can't be built, and what their status says instead: the IDN
   projector at a colour depth of 12 (04 #6, #15)."
  [projectors want]
  (if (and (contains? want :i) (= 12 (get-in projectors [:i :output-config :color-bit-depth])))
    {:i "IDN colour bit depth must be 8 or 16, not 12"}
    {}))

(defn- unsettled
  "What the runtime is still doing, or nil once it has settled."
  [world]
  (let [registry (output-runtime/registry)
        status (output-runtime/status)
        left (filter (fn [{:keys [engine ^Thread thread]}]
                       (and (not (in-registry? registry engine)) thread (.isAlive thread)))
                     @(:engines world))]
    (cond
      (:pending? status) "a command is queued or running"
      (pos? @(:blocked world)) (str @(:blocked world) " injected block(s) still running")
      (seq left) (str "stopped engines' threads still run: " (mapv (comp :id :engine) left))
      (streaming?) (let [projectors (:projectors (state/get-raw-state))
                         want (output-runtime/wanted projectors)
                         cant (b-cant-build projectors want)
                         settled? (fn [id]
                                    (if-let [why (get cant id)]
                                      (= {:state :error :error why} (get-in status [:projectors id]))
                                      (= :streaming (get-in status [:projectors id :state]))))
                         starting (remove settled? (sort (keys want)))]
                     (when (seq starting)
                       (str "not streaming: " (pr-str (select-keys (:projectors status) starting)))))
      status (str "streaming is off, but the status is " (pr-str status)))))

(defn- settle!
  "Wait up to SETTLE_MS until the runtime is settled twice 100 ms apart, so
   a fault taken just then has had its effect. nil once it is, else what it
   still did."
  [world]
  (let [deadline (+ (System/nanoTime) (* SETTLE_MS 1000000))]
    (loop []
      (let [why (or (unsettled world)
                    (do (Thread/sleep 100) (unsettled world)))]
        (cond
          (nil? why) nil
          (< (System/nanoTime) deadline) (do (Thread/sleep 10) (recur))
          :else why)))))


;; The invariants

(defn- closed-ports
  "Source ports whose last two messages at fake are a channel close and an
   RT close."
  [fake]
  (->> (dac/messages fake)
       (group-by :port)
       (keep (fn [[port msgs]]
               (let [[close rt-close] (take-last 2 msgs)]
                 (when (and (:close? close)
                            (= stream/CHUNK_TYPE_VOID (:chunk-type close))
                            (= hello/CMD_RT_CLOSE (:cmd rt-close)))
                   port))))
       set))

(defn- unclosed
  "Senders at each fake DAC that haven't sent their close pair: [[n ports] …]."
  [world]
  (keep-indexed (fn [n fake]
                  (let [open (remove (closed-ports fake) (dac/senders fake))]
                    (when (seq open) [n (set open)])))
                (:dacs world)))

(defn- local-port
  "The source port of IDN engine e's session, nil without one."
  [e]
  (when-let [^DatagramSocket socket (:socket @(:session e))]
    (.getLocalPort socket)))

(defn- check-off
  "Invariant 1: nothing in the registry, nothing sent for 300 ms, every IDN
   sender closed."
  [world]
  (let [sent #(into (mapv (fn [rec] (count (filter (fn [[kind]] (= :send kind)) @(:calls rec))))
                          (vals (:recs world)))
                    (map (comp count deref :received) (:dacs world)))
        before (sent)]
    (Thread/sleep 300)
    (concat
     (when-let [ids (seq (keys (output-runtime/registry)))]
       [(str "inv 1: streaming is off, but the registry holds " (vec ids))])
     (when (not= before (sent))
       [(str "inv 1: streaming is off, but sends or datagrams went from " before " to " (sent) " in 300 ms")])
     (for [[n ports] (unclosed world)]
       (str "inv 1: streaming is off, but fake DAC " n "'s senders " ports " sent no close pair")))))

(defn- check-on
  "Invariant 2: the registry holds exactly the wanted projectors whose
   engine can be built, each with a running engine, its thread alive,
   built from the projector's fingerprint and config; one that can't be
   built (b-cant-build) has none, and its status says why; no other engine
   runs; every IDN sender but the running engine's has sent its close pair."
  [world]
  (let [projectors (:projectors (state/get-raw-state))
        want (output-runtime/wanted projectors)
        cant (b-cant-build projectors want)
        status (output-runtime/status)
        registry (output-runtime/registry)
        stray (remove #(in-registry? registry (:engine %)) (filter (comp se/running? :engine) @(:engines world)))
        current (some-> (get-in registry [:i :engine]) local-port)]
    (concat
     (when (not= (set (remove cant (keys want))) (set (keys registry)))
       [(str "inv 2: wanted " (vec (sort (keys want))) (when (seq cant) (str ", " (vec (keys cant)) " of them can't be built"))
             ", but the registry holds " (vec (sort (keys registry))))])
     (for [[id why] cant
           :let [s (get-in status [:projectors id])]
           :when (not= {:state :error :error why} s)]
       (str "inv 2: " id " can't be built (" why "), but its status is " (pr-str s)))
     (for [[id {e :engine fp :fingerprint}] registry
           :when (not (contains? cant id))
           :let [^Thread thread @(:thread e)
                 problem (cond
                           (not= fp (get want id)) (str "built from " (pr-str fp) ", not " (pr-str (get want id)))
                           (not (se/running? e)) "its engine isn't running"
                           (not (and thread (.isAlive thread))) "its engine's thread has ended"
                           (not= (:driver-config e) (second (driver/projector-config (get projectors id))))
                           (str "its engine's config is " (pr-str (:driver-config e))))]
           :when problem]
       (str "inv 2: " id ": " problem))
     (when (seq stray)
       [(str "inv 2: engines out of the registry still run: " (mapv (comp :id :engine) stray))])
     (for [[n ports] (unclosed world)
           :let [ports (disj ports current)]
           :when (seq ports)]
       (str "inv 2: fake DAC " n "'s senders " ports " sent no close pair, and none is :i's running engine")))))

(defn- kinds-of [calls] (mapv (comp first second) calls))

(defn- check-sessions
  "Invariant 3 for rec, the driver of projector id: a session closed at most
   once, and sent nothing after its close or its :reopen? error; every
   session opened closed once, but current (the running engine's), which
   isn't."
  [id rec current]
  (let [by-session (group-by (comp :session meta second) (map-indexed vector @(:calls rec)))
        reopened @(:reopens rec)]
    (concat
     (for [[s calls] (sort-by key by-session)
           :let [kinds (kinds-of calls)
                 closes (count (filter #{:close} kinds))
                 after-close (rest (drop-while #(not= :close %) kinds))
                 cut (get reopened s)
                 after-reopen (when cut (remove #{:close} (kinds-of (filter #(<= cut (first %)) calls))))]
           problem [(when (< 1 closes) (str "closed " closes " times (C-4)"))
                    (when (seq after-close) (str "got " (vec (distinct after-close)) " after its close (C-3)"))
                    (when (seq after-reopen) (str "got " (vec (distinct after-reopen)) " after its :reopen? error (C-8)"))]
           :when problem]
       (str "inv 3: " id "'s session " s " " problem))
     (for [s (sort @(:opened rec))
           :let [closes (count (filter #{:close} (kinds-of (get by-session s))))]
           :when (not= closes (if (= s current) 0 1))]
       (str "inv 3: " id "'s session " s (when (= s current) ", the running one,") " was closed " closes " times")))))

(defn- live-objects
  "Threads, sockets and engines anywhere in app state."
  []
  (filter #(or (instance? Thread %)
               (instance? DatagramSocket %)
               (and (map? %) (contains? % :frame-provider)))
          (tree-seq coll? seq (state/get-raw-state))))

(defn- check-threads
  "Invariant 4: each recording-driver call ran where C-7 says (:open,
   :send-frame! and :on-error on output-streaming-<id>, :close! on
   output-close-<id>), never on output-lifecycle; app state holds no
   thread, socket or engine."
  [world]
  (concat
   (for [[id rec] (:recs world)
         :let [streaming (str "output-streaming-" (name id))
               where {:open streaming :send streaming :on-error streaming :close (str "output-close-" (name id))}
               wrong (distinct (remove (fn [[kind thread]] (= (where kind) thread)) @(:threads rec)))]
         :when (seq wrong)]
     (str "inv 4: " id "'s driver was called " (vec wrong) " (C-7)"))
   (when (seq (live-objects))
     ["inv 4: app state holds a thread, socket or engine"])))

(defn- check-status
  "Invariant 5: a projector the status says streams has a running engine
   whose live thread opened a session and tried a frame within STUCK_MS."
  []
  (let [status (output-runtime/status)
        registry (output-runtime/registry)
        now (System/nanoTime)]
    (for [[id {:keys [state]}] (:projectors status)
          :when (= :streaming state)
          :let [e (get-in registry [id :engine])
                ^Thread thread (some-> e :thread deref)
                tried (some-> e se/get-stats :last-attempt-ns)]
          :when (not (and e (se/running? e) thread (.isAlive thread) @(:session e) tried
                          (< (- now (long tried)) (* output-runtime/STUCK_MS 1000000))))]
      (str "inv 5: the status says " id " streams, but its engine "
           (cond (nil? e) "isn't in the registry"
                 (not (se/running? e)) "isn't running"
                 (not (and thread (.isAlive thread))) "has no live thread"
                 (nil? @(:session e)) "has no session"
                 :else "tried no frame within STUCK_MS")))))

(defn- b-idn-lit-since?
  "Did a frame with a lit sample from source port port reach a fake DAC
   after since (System/nanoTime)?"
  [world port since]
  (some (fn [fake]
          (some (fn [{p :port samples :samples}]
                  (and (= port p)
                       (some (fn [[_ _ r g b]] (pos? (+ (long r) (long g) (long b)))) samples)))
                (wire/decode-all (filterv #(pos? (- (long (:ns %)) (long since))) @(:received fake)))))
        (:dacs world)))

(def ^:private ^:const B_LIGHT_MS
  "How long a streaming projector may take to send light once a check
   starts. With the clock on, a lit frame comes within a tick or a
   keepalive (200 ms or less, under :pause-ticks too); this leaves room for
   a send block (up to 1.5 s) or a reopen (REOPEN_MS, then an open block)
   left by the last step and taken after the runtime settled, and for a
   loaded machine."
  5000)

(defn- b-check-light
  "Invariant 2's light, while the walk's clock ticks: every wanted
   projector whose engine can be built sends a lit frame after the check
   starts, within B_LIGHT_MS, so one that went dark before it fails: a
   recording driver from its running engine's session (:b-lit-at; current
   gives the session's number), IDN from its engine's source port
   (b-idn-lit-since?)."
  [world current]
  (let [projectors (:projectors (state/get-raw-state))
        want (output-runtime/wanted projectors)
        ids (sort (remove (b-cant-build projectors want) (keys want)))
        since (System/nanoTime)
        lit? (fn [id]
               (if-let [rec (get (:recs world) id)]
                 (when-let [at (some->> (current id) (get @(:b-lit-at rec)))]
                   (pos? (- (long at) since)))
                 (when-let [port (some-> (get-in (output-runtime/registry) [id :engine]) local-port)]
                   (b-idn-lit-since? world port since))))]
    (dac/wait-for! #(every? lit? ids) B_LIGHT_MS)
    (vec (for [id ids
               :when (not (lit? id))]
           (str "inv 2: the walk's clock ticks, but " id " sent no lit frame within " B_LIGHT_MS " ms")))))

(defn- b-check-dark-after-error
  "Invariant 7 for rec, the driver of projector id (C-2): in each session,
   a send that threw an error without :reopen? is followed by a send of
   [], the blanking frame, whether that one goes out or not; unless the
   session got no send after it (it ended, or the blanking frame is still
   to come)."
  [id rec]
  (for [[s sends] (sort-by key @(:b-sends rec))
        :let [points (loop [[[n outcome] & more] sends
                            dark-next? false]
                       (cond
                         (nil? n) nil
                         dark-next? (if (zero? (long n)) (recur more false) n)
                         :else (recur more (= :error outcome))))]
        :when points]
    (str "inv 7: " id "'s session " s " was sent " points " points after a send that threw, not [] (C-2)")))

(defn- check
  "Invariants 1-5 and 7 on the settled runtime (6 is the timing test's): []
   when they hold."
  [world]
  (let [on? (streaming?)
        current (fn [id]
                  (when on?
                    (some-> (get-in (output-runtime/registry) [id :engine :session]) deref meta :session)))]
    (concat
     (if on? (check-on world) (check-off world))
     (when (and on? @(:clock-on? world))
       (b-check-light world current))
     (mapcat (fn [[id rec]] (check-sessions id rec (current id))) (:recs world))
     (check-threads world)
     (check-status)
     (mapcat (fn [[id rec]] (b-check-dark-after-error id rec)) (:recs world)))))

(defn- stream-rules
  "What reached the fake DACs and breaks the IDN stream rules."
  [world]
  (for [[n fake] (map-indexed vector (:dacs world))
        :let [found (dac/violations fake :commands #{0x40 0x44})]
        :when (seq found)]
    (str "the stream to fake DAC " n " breaks IDN rules: " (pr-str (take 5 found)))))


;; The walk

(defn- calls-summary
  "rec's calls, {session [kind …]}, with a run of one kind as [kind n]."
  [rec]
  (into (sorted-map)
        (map (fn [[s calls]]
               [s (mapv (fn [run] (if (next run) [(first run) (count run)] (first run)))
                        (partition-by identity (map first calls)))]))
        (group-by (comp :session meta) @(:calls rec))))

(defn- held
  "What the runtime holds, for a failure's report."
  [world]
  {:streaming? (streaming?)
   :registry (into (sorted-map)
                   (map (fn [[id {e :engine fp :fingerprint}]] [id {:running? (se/running? e) :fingerprint fp}]))
                   (output-runtime/registry))
   :status (output-runtime/status)
   :faults-left @(:faults world)
   :calls (update-vals (:recs world) calls-summary)
   :idn (mapv (fn [fake] {:senders (dac/senders fake) :closed (closed-ports fake)}) (:dacs world))})

(defn- taken-problems! [world]
  (first (reset-vals! (:problems world) [])))

(defn- walk
  "nil, or {:seed :setup :step :problems :steps :held} for the first step
   after which an invariant fails. The seed picks the setup (walk-setup) and
   the steps: step 0 is Stream, then come steps random ones."
  [seed timing?]
  (let [rng (Random. (long seed))
        setup (walk-setup seed)]
    (with-world timing? setup
      (fn [world]
        (let [settle-and-check (fn []
                                 (if-let [why (settle! world)]
                                   [(str "the runtime did not settle within " SETTLE_MS " ms: " why)]
                                   (check world)))
              failure (fn [step problems taken]
                        ;; Every problem worked out now, while the world is as
                        ;; the check found it: the report prints after the teardown
                        {:seed seed :setup setup :step step :problems (vec problems) :steps taken :held (held world)})]
          (loop [i 0
                 taken []]
            (cond
              (and (zero? i) (seq (output-runtime/registry)))
              (failure 0 [(str "the runtime holds " (vec (keys (output-runtime/registry))) " from before this walk")] [])

              (< steps i)
              (when-let [problems (seq (concat (taken-problems! world) (settle-and-check) (stream-rules world)))]
                (failure i problems taken))

              :else
              (let [step (if (zero? i) {:step :stream} (next-step rng))
                    gap-ms (if (zero? i) 0 (.nextInt rng 200))
                    taken (conj taken (assoc step :gap-ms gap-ms))]
                (Thread/sleep gap-ms)
                (run-step! world step)
                (if-let [problems (seq (concat (taken-problems! world)
                                               ;; :color-depth's draws come out of :wait's share, so it keeps their check points
                                               (when (#{:wait :color-depth} (:step step)) (settle-and-check))))]
                  (failure i problems taken)
                  (recur (inc i) taken))))))))))

(defn- run-walks [timing?]
  (doseq [seed seeds]
    (let [failure (walk seed timing?)]
      (when failure
        (println (str "OUTPUT WALK FAILURE, seed " seed " (OUTPUT_WALK_SEED=" seed "), step " (:step failure) ":\n"
                      (str/join "\n" (:problems failure))
                      "\nSetup: " (pr-str (:setup failure))
                      "\nSteps (" (count (:steps failure)) "):\n"
                      (str/join "\n" (map pr-str (:steps failure)))
                      "\nThe runtime held:\n" (pr-str (:held failure)))))
      (is (nil? failure) (str "seed " seed ": " (first (:problems failure)))))))

(deftest output-runtime-walk-test
  (run-walks false))

(deftest ^:timing output-runtime-walk-timing-test
  (run-walks true))
