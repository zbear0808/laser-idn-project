(ns laser-show.backend.output-runtime-walk-test
  "A seeded walk of lifecycle steps and driver faults (Stream, Stop, enable, port and depth edits, failing
   or blocking opens, sends, :buffer-state calls and closes, slow :on-error calls, drain! on an interrupted
   thread, clock pauses) through the real output runtime, to recording drivers and fake IDN DACs, checking
   invariants (inv 1-8) and rd/violations after each settle, the status every millisecond (inv 9), and that
   a stop ends a wait for a tick before its deadline (inv 10). OUTPUT_WALK_SEED=<n>, OUTPUT_WALK_SEEDS=<n>."
  (:require [clojure.string :as str]
            [clojure.test :refer [deftest is]]
            [idn-mock.receiver :as dac]
            [idn-mock.wire :as wire]
            [laser-show.animation.frame :as frame]
            [laser-show.animation.show-time :as show-time]
            [laser-show.backend.multi-engine :as me]
            [laser-show.backend.output-errors :as output-errors]
            [laser-show.backend.output-runtime :as output-runtime]
            [laser-show.backend.streaming-engine :as se]
            [laser-show.test-support.devices-kit :as devices-kit]
            [laser-show.test-support.engines :as test-engines]
            [laser-show.test-support.fake-dac :as fake-dac]
            [laser-show.events.core :as events]
            [laser-show.output.driver :as driver]
            [laser-show.output.recording-driver :as rd]
            [laser-show.profiling.frame-profiler :as profiler]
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
  10000)

(def ^:private recording
  {:a :test/walk-a :b :test/walk-b :c :test/walk-c})

(defn- problem! [world message]
  (swap! (:problems world) conj message))

(defn- take-fault!
  [world id kind]
  (let [[old] (swap-vals! (:faults world) dissoc [id kind])]
    (get old [id kind])))

(defn- block!
  [world ms cancelled?]
  (swap! (:blocked world) inc)
  (try
    (let [deadline (+ (System/nanoTime) (* (long ms) 1000000))]
      (while (and (< (System/nanoTime) deadline) (not (and cancelled? (cancelled?))))
        (Thread/sleep 2)))
    (finally
      (swap! (:blocked world) dec))))

(defn- fault-data
  [kind]
  (case kind
    :plain {}
    :reopen {:reopen? true}
    :busy {:busy? true :holder "Walk test"}))

(defn- b-lit?
  [[_ _ r g b]]
  (or (< 1e-6 (double r)) (< 1e-6 (double g)) (< 1e-6 (double b))))

(def ^:private B_MAX_POINTS 24)

(defn- b-check-cut!
  [world id frame]
  (when (and (= :b id) (= B_MAX_POINTS (count frame)) (b-lit? (frame/point frame (dec B_MAX_POINTS))))
    (problem! world (str "inv 8: :b was sent " B_MAX_POINTS " points ending lit: its frames are longer than its limit,"
                         " so this one was cut, and a cut ends dark (C-12)"))))

(defn- c-buffer-state
  [world asks]
  (fn [answer _]
    (swap! asks inc)
    (when-let [kind (take-fault! world :c :buffer-throw)]
      (throw (ex-info "test: buffer-state threw" (fault-data kind))))
    (when-let [{:keys [ms then]} (take-fault! world :c :buffer-block)]
      (block! world ms nil)
      (when then
        (throw (ex-info "test: buffer-state threw after its block" (fault-data then)))))
    (if (take-fault! world :c :buffer-nan)
      (assoc answer :queued-points ##NaN)
      answer)))

(defn- walk-driver
  [world id]
  (let [asks (atom 0)
        rec (rd/recording-driver
             (cond-> {:id (recording id)
                 :keep 1
                 :capabilities (when (= :b id) {:max-points-per-frame B_MAX_POINTS})
                 :fail-open? (fn [_] (take-fault! world id :open-fail))
                 :on-open (fn [_ _ {:keys [cancelled?]}]
                            (when-let [{:keys [ms gives-up?]} (take-fault! world id :open-block)]
                              (block! world ms (when gives-up? cancelled?))
                              (when (and gives-up? (cancelled?))
                                (throw (ex-info "test: open gave up" {})))))
                 :block-send-ms (fn [i]
                                  (when-let [{:keys [ms then ignores-close?]} (take-fault! world id :send-block)]
                                    (when then
                                      (swap! (:faults world) assoc [id [:send-throw i]] (fault-data then)))
                                    {:ms ms :ignores-close? ignores-close?}))
                 :fail-send? (fn [i] (or (take-fault! world id [:send-throw i])
                                         (take-fault! world id :send-throw)))}
               (= :c id) (assoc :fifo {:capacity 4096 :scan-rate 30000}
                                :buffer-state (c-buffer-state world asks))))
        {:keys [send-frame! close! on-error]} (:driver rec)
        lit-at (atom {})]
    (assoc rec
           :b-lit-at lit-at
           :c-asks asks
           :driver (assoc (:driver rec)
                          :fields [{:key :port :label "Port" :type :int :min 1 :max 65535}]
                          :send-frame! (fn [session frame ctx]
                                         (b-check-cut! world id frame)
                                         (let [result (send-frame! session frame ctx)]
                                           (when (some b-lit? (frame/->vectors frame))
                                             (swap! lit-at assoc (:session (meta session)) (System/nanoTime)))
                                           result))
                          :on-error (fn [session e]
                                      (on-error session e)
                                      (when-let [ms (take-fault! world id :on-error-slow)]
                                        (block! world ms nil)))
                          :close! (fn [session]
                                    (close! session)
                                    (when-let [ms (take-fault! world id :close-block)]
                                      (block! world ms nil)))))))

(defn- blocked
  [world]
  (reduce + @(:blocked world) (map (comp deref :blocked) (vals (:recs world)))))

(defn- projectors [dac-port]
  (update-vals {:a {:name "Walk A" :driver :test/walk-a :driver-config {:port 1} :enabled? true}
                :b {:name "Walk B" :driver :test/walk-b :driver-config {:port 1} :enabled? true}
                :c {:name "Walk C" :driver :test/walk-c :driver-config {:port 1} :enabled? true}
                :i {:name "Walk IDN" :host "127.0.0.1" :port dac-port :service-id 1 :enabled? true :output-config {:color-bit-depth 8 :xy-bit-depth 16}}}
               #(assoc % :safety {:limit [-1.0 -1.0 1.0 1.0] :blocked []})))

(defn- tracking-start!
  [world start!]
  (fn [engine open-after-ms]
    (when (some (fn [{e :engine}] (and (= (:id e) (:id engine)) (se/running? e))) @(:engines world))
      (problem! world (str "one engine each: " (:id engine) " started while another of it runs")))
    (let [started (start! engine open-after-ms)]
      (swap! (:engines world) conj {:engine engine :thread @(:thread engine)})
      started)))

(defn- reported-by-its-engine!
  [world k]
  (when (and (vector? k) (= :engine (first k)))
    (let [id (second k)
          e (get-in (output-runtime/registry) [id :engine])]
      (when-not (and e (identical? (Thread/currentThread) @(:thread e)))
        (problem! world (str "inv 5: [:engine " id "] was reported on " (.getName (Thread/currentThread))
                             ", not by " id "'s engine in the registry"))))))

(defn- timed-stop-all!
  [world stop-all!]
  (fn [engines]
    (let [t0 (System/nanoTime)
          stopped (stop-all! engines)
          ms (/ (- (System/nanoTime) t0) 1e6)]
      (when (> ms (+ se/STOP_JOIN_MS (* (count stopped) se/CLOSE_MS) 300))
        (problem! world (str "inv 6: stop-all! of " (count stopped) " engine(s) took " (long ms) " ms")))
      stopped)))

(def ^:private ^:const D_WAKE_MARGIN_MS
  40)

(defn- d-watched-engine
  [world engine]
  (let [stopped-at (atom nil)
        woken-at (atom nil)
        {:keys [await wake!] :as signal} (:frame-signal engine)]
    (add-watch (:running? engine) ::d-stop
               (fn [_ _ was now]
                 (when (and was (not now))
                   (reset! stopped-at (System/nanoTime)))))
    (assoc engine :frame-signal
           (assoc signal
                  :wake! (when wake!
                           (fn []
                             (reset! woken-at (System/nanoTime))
                             (wake!)))
                  :await
                  (fn [seen deadline-ns keep-waiting?]
                    (let [entered (System/nanoTime)
                          result (await seen deadline-ns keep-waiting?)
                          returned (System/nanoTime)
                          stopped (when-let [s @stopped-at] (max (long s) (long (or @woken-at s))))]
                      (when (and stopped
                                 (< entered (long stopped))
                                 (< (+ (long stopped) (* D_WAKE_MARGIN_MS 1000000)) (long deadline-ns))
                                 (<= (long deadline-ns) returned))
                        (problem! world (str "inv 10: " (:id engine) " was waiting for a tick at its stop, and waited "
                                             (quot (- returned (long stopped)) 1000000) " ms to its deadline:"
                                             " the stop's wake didn't end the wait")))
                      result))))))

(defn- walk-setup
  [seed]
  (let [r (SplittableRandom. (long seed))]
    {:fps (into (sorted-map) (for [id [:a :b :c :i]] [id (nth [60 10 3 1] (.nextInt r 4))]))
     :clock? (.nextBoolean r)}))

(def ^:private b-lit-line
  (frame/from-vectors (map (fn [i] [(- (/ i 49.0) 0.5) 0.0 1.0 1.0 1.0]) (range 50))))

(defn- b-lit-tick
  [cache]
  (let [state (state/get-raw-state)
        [cache routing] (rig/cached-routing cache (rig/routing-inputs state))]
    [cache {:at-ns (System/nanoTime)
            :playing? true
            :cues [{:cell [0 0] :zone-frames {:all b-lit-line}}]
            :routing routing
            :engine-inputs (me/engine-inputs state (System/currentTimeMillis))}]))

(defn- start-walk-clock!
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

(defn- start-status-sampler!
  ^Thread [world]
  (doto (Thread. (fn []
                   (loop [said #{}]
                     (when @(:sampling? world)
                       (let [ended (into #{}
                                         (keep (fn [[id s]] (when (= "The streaming thread ended" (:error s)) id)))
                                         (:projectors (output-runtime/status)))]
                         (doseq [id (remove said ended)]
                           (problem! world (str "inv 9: the status said " id "'s streaming thread ended, but no thread"
                                                " in this walk ends while its engine runs")))
                         (Thread/sleep 1)
                         (recur (into said ended))))))
                 "walk-status-sampler")
    (.setDaemon true)
    (.start)))

(defn- set-walk-clock!
  [world on?]
  (let [lock (:clock-lock world)]
    (locking lock
      (reset! (:clock-on? world) (boolean on?))
      (show-time/set-clock-running! (boolean on?))
      (when-not on?
        (show-time/reset-runtime!)))))

(defn- with-world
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
               :sampling? (atom true)
               :timing? timing?}
        world (assoc world :recs {:a (walk-driver world :a) :b (walk-driver world :b) :c (walk-driver world :c)})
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
    (let [clock (start-walk-clock! world)
          sampler (start-status-sampler! world)]
      (try
        (state/init-state! (-> (domains/build-initial-state)
                               (assoc :projectors (projectors (:port (first dacs))))
                               (assoc-in [:backend :output :drivers] (driver/descriptors))))
        (with-redefs [se/create-driver-engine (fn [driver config provider & opts]
                                                (let [id (:id (apply hash-map opts))
                                                      engine (apply create-driver-engine driver config provider
                                                                    :fps (get-in setup [:fps id] se/DEFAULT_FPS) opts)]
                                                  (if (:frame-signal engine)
                                                    (d-watched-engine world engine)
                                                    engine)))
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
          (reset! (:sampling? world) false)
          (.join sampler 1000)
          (output-runtime/drain! 2000)
          (run! (comp test-engines/stop! :engine) @(:engines world))
          (dac/wait-for! #(zero? (blocked world)) 3000)
          (reset! (:clock-done? world) true)
          (.join clock 1000)
          (set-walk-clock! world false)
          (output-runtime/open!)
          (output-errors/clear!)
          (run! driver/unregister! (vals recording))
          (run! dac/stop! dacs))))))

(defn- next-step
  [^Random rng]
  (let [r (.nextInt rng 100)
        pick #(nth % (.nextInt rng (count %)))
        rec-id #(pick [:a :b :c])
        ms #(+ 100 (.nextInt rng 1400))]
    (cond
      (< r 12) {:step :stream}
      (< r 18) {:step :stop}
      (< r 21) {:step :stop-while-waiting}
      (< r 27) {:step :enable :id (pick [:a :b :c :i])}
      (< r 33) {:step :disable :id (pick [:a :b :c :i])}
      (< r 38) {:step :edit-port}
      (< r 44) {:step :edit-config :id (rec-id) :value (inc (.nextInt rng 4))}
      (< r 49) {:step :fail-open :id (rec-id) :kind (pick [:plain :busy])}
      (< r 54) {:step :block-open :id (rec-id) :ms (ms) :gives-up? (.nextBoolean rng)}
      (< r 61) {:step :throw-send :id (rec-id) :kind (pick [:plain :reopen :busy])}
      (< r 68) {:step :block-send :id (rec-id) :ms (ms) :then (pick [nil nil :plain :reopen :busy])
                    :ignores-close? (.nextBoolean rng)}
      (< r 72) {:step :block-close :id (rec-id) :ms (ms)}
      (< r 74) {:step :slow-on-error :id (rec-id) :ms (pick [300 1100 1500])}
      (< r 79) {:step :drain :timeout-ms (pick [0 50 250 2000]) :interrupt (pick [nil :before :during])}
      (< r 82) {:step :pause-ticks :ms (+ 50 (.nextInt rng 181))}
      (< r 88) {:step :clock}
      (< r 92) {:step :color-depth}
      (< r 94) {:step :throw-buffer-state :kind (pick [:plain :reopen :busy])}
      (< r 96) {:step :block-buffer-state :ms (ms) :then (pick [nil :plain :reopen])}
      (< r 98) {:step :nan-buffer-state}
      (< r 99) {:step :edit-lead :value (+ 5 (.nextInt rng 246))}
      :else {:step :wait})))

(defn- dispatch! [event]
  (events/event-handler event))

(defn- run-step!
  [world {:keys [step id kind ms timeout-ms interrupt] :as s}]
  (case step
    :stream (dispatch! {:event/type :idn/start-multi-streaming})
    :stop (dispatch! {:event/type :idn/stop-multi-streaming})
    :stop-while-waiting (do (when-not @(:clock-on? world)
                              (set-walk-clock! world true))
                            (dispatch! {:event/type :idn/start-multi-streaming})
                            (dac/wait-for! #(not (:pending? (output-runtime/status))) 2000)
                            (reset! (:paused-until world) (+ (System/nanoTime) (* 400 1000000)))
                            (Thread/sleep 60)
                            (dispatch! {:event/type :idn/stop-multi-streaming}))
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
    :block-send (swap! (:faults world) assoc [id :send-block] (select-keys s [:ms :then :ignores-close?]))
    :block-close (swap! (:faults world) assoc [id :close-block] ms)
    :slow-on-error (swap! (:faults world) assoc [id :on-error-slow] ms)
    :throw-buffer-state (swap! (:faults world) assoc [:c :buffer-throw] kind)
    :block-buffer-state (swap! (:faults world) assoc [:c :buffer-block] (select-keys s [:ms :then]))
    :nan-buffer-state (swap! (:faults world) assoc [:c :buffer-nan] true)
    :edit-lead (let [settled? #(not (:pending? (output-runtime/status)))
                     before (when (settled?) (:engine (get (output-runtime/registry) :c)))]
                 (dispatch! {:event/type :projectors/update-settings :projector-id :c
                             :updates {:lead-ms (:value s)}})
                 (dac/wait-for! settled? 2000)
                 (let [after (:engine (get (output-runtime/registry) :c))]
                   (when (and before after (not (identical? before after)))
                     (problem! world "inv: a lead edit restarted :c's engine"))))
    :drain (let [t0 (System/nanoTime)
                 {:keys [thrown interrupted?] :as result} (devices-kit/on-interrupted-thread #(output-runtime/drain! timeout-ms) interrupt 15000)]
             (let [took (/ (- (System/nanoTime) t0) 1e6)
                   limit (+ timeout-ms se/STOP_JOIN_MS (* 3 se/CLOSE_MS) 300)]
               (when (and (:timing? world) (> took limit))
                 (problem! world (str "inv 6: drain! " timeout-ms " took " (long took) " ms"))))
             (cond
               (= :timed-out result) (problem! world "drain! did not return within 15 s")
               thrown (problem! world (str "drain! threw " thrown))
               (and interrupt (not interrupted?)) (problem! world (str "drain! interrupted " (name interrupt) " lost the interrupt")))
             (when (seq (output-runtime/registry))
               (problem! world (str "drain! left " (vec (keys (output-runtime/registry))) " in the registry")))
             (when-let [wanted (:wanted (output-runtime/status))]
               (when (pos? wanted)
                 (problem! world (str "drain! left " wanted " projector(s) wanted"))))
             (output-runtime/open!)
             (state/swap-state! assoc-in [:backend :streaming :running?] false))
    :pause-ticks (reset! (:paused-until world) (+ (System/nanoTime) (* (long ms) 1000000)))
    :clock (set-walk-clock! world (not @(:clock-on? world)))
    :wait nil))

(defn- streaming? []
  (true? (get-in (state/get-raw-state) [:backend :streaming :running?])))

(defn- in-registry? [registry engine]
  (some #(identical? engine (:engine %)) (vals registry)))

(defn- b-cant-build
  [projectors want]
  (if (and (contains? want :i) (= 12 (get-in projectors [:i :output-config :color-bit-depth])))
    {:i "IDN colour bit depth must be 8 or 16, not 12"}
    {}))

(defn- unsettled
  [world]
  (let [registry (output-runtime/registry)
        status (output-runtime/status)
        left (filter (fn [{:keys [engine ^Thread thread]}]
                       (and (not (in-registry? registry engine)) thread (.isAlive thread)))
                     @(:engines world))]
    (cond
      (:pending? status) "a command is queued or running"
      (pos? (blocked world)) (str (blocked world) " injected block(s) still running")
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
  [world]
  (let [deadline (+ (System/nanoTime) (* SETTLE_MS 1000000))]
    (loop []
      (let [why (or (unsettled world)
                    (do (Thread/sleep 100) (unsettled world)))]
        (cond
          (nil? why) nil
          (< (System/nanoTime) deadline) (do (Thread/sleep 10) (recur))
          :else why)))))

(defn- unclosed
  [world]
  (keep-indexed (fn [n fake]
                  (let [open (remove (dac/closed-senders fake) (dac/senders fake))]
                    (when (seq open) [n (set open)])))
                (:dacs world)))

(defn- local-port
  [e]
  (when-let [^DatagramSocket socket (:socket @(:session e))]
    (.getLocalPort socket)))

(defn- check-off
  [world]
  (let [sent #(into (mapv (fn [rec] [(count (filter (fn [[kind]] (= :send kind)) @(:calls rec))) @(:c-asks rec)])
                          (vals (:recs world)))
                    (map (comp count deref :received) (:dacs world)))
        ids (set (keys (:projectors (state/get-raw-state))))
        timed #(set (keep (fn [{:keys [projector-id samples]}] (when (ids projector-id) (:sent-ns (peek samples))))
                          (profiler/send-samples)))
        before (sent)
        timed-before (timed)]
    (Thread/sleep 300)
    (concat
     (when-let [ids (seq (keys (output-runtime/registry)))]
       [(str "inv 1: streaming is off, but the registry holds " (vec ids))])
     (when (not= before (sent))
       [(str "inv 1: streaming is off, but sends or datagrams went from " before " to " (sent) " in 300 ms")])
     (when (not= timed-before (timed))
       ["inv 1: streaming is off, but a send was timed in the profiler in 300 ms"])
     (for [[n ports] (unclosed world)]
       (str "inv 1: streaming is off, but fake DAC " n "'s senders " ports " sent no close pair")))))

(defn- check-on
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

(defn- check-sessions
  [id rec current]
  (for [[s {:keys [closes]}] (sort-by key (rd/sessions rec))
        :when (if (= s current) (pos? closes) (zero? closes))]
    (str "inv 3: " id "'s session " s (if (= s current) ", the running one, was closed" " was never closed"))))

(defn- check-contract
  [world]
  (for [[id rec] (:recs world)
        v (take 5 (rd/violations rec))]
    (str "the app broke " (name (:clause v)) " calling " id "'s driver: " (pr-str v))))

(defn- check-live-objects
  []
  (when (seq (devices-kit/live-objects))
    ["inv 4: app state holds a thread, socket or engine"]))

(defn- check-status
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
  [world port since]
  (some (fn [fake]
          (some (fn [{p :port samples :samples}]
                  (and (= port p)
                       (some (fn [[_ _ r g b]] (pos? (+ (long r) (long g) (long b)))) samples)))
                (wire/decode-all (filterv #(pos? (- (long (:ns %)) (long since))) @(:received fake)))))
        (:dacs world)))

(def ^:private ^:const B_LIGHT_MS
  5000)

(defn- b-check-light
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

(defn- check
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
     (check-contract world)
     (check-live-objects)
     (check-status))))

(defn- stream-rules
  [world]
  (for [[n fake] (map-indexed vector (:dacs world))
        :let [found (dac/violations fake :commands fake-dac/app-and-check-commands)]
        :when (seq found)]
    (str "the stream to fake DAC " n " breaks IDN rules: " (pr-str (take 5 found)))))

(defn- calls-summary
  [rec]
  (into (sorted-map)
        (map (fn [[s calls]]
               [s (mapv (fn [run] (if (next run) [(first run) (count run)] (first run)))
                        (partition-by identity (map first calls)))]))
        (group-by (comp :session meta) @(:calls rec))))

(defn- held
  [world]
  {:streaming? (streaming?)
   :registry (into (sorted-map)
                   (map (fn [[id {e :engine fp :fingerprint}]] [id {:running? (se/running? e) :fingerprint fp}]))
                   (output-runtime/registry))
   :status (output-runtime/status)
   :faults-left @(:faults world)
   :calls (update-vals (:recs world) calls-summary)
   :idn (mapv (fn [fake] {:senders (dac/senders fake) :closed (dac/closed-senders fake)}) (:dacs world))})

(defn- taken-problems! [world]
  (first (reset-vals! (:problems world) [])))

(defn- walk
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
