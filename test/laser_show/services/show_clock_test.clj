(ns laser-show.services.show-clock-test
  "The show clock thread and its tick.
   Most tests tick by hand; the ones that need the thread start it."
  (:require [cljfx.api :as fx]
            [cljfx.event-handler :as event-handler]
            [clojure.java.io :as io]
            [clojure.test :refer [deftest is testing use-fixtures]]
            [clojure.tools.logging.test :as log-test]
            [idn-mock.receiver :as dac]
            [laser-show.animation.cue-timing :as cue-timing]
            [laser-show.animation.effects.shape]
            [laser-show.animation.frame :as frame]
            [laser-show.animation.show-time :as show-time]
            [laser-show.test-support.grid :as tg]
            [laser-show.app]
            [laser-show.backend.dark-latch :as dark-latch]
            [laser-show.backend.multi-engine :as me]
            [laser-show.backend.output-errors :as output-errors]
            [laser-show.backend.streaming-engine :as se]
            [laser-show.dev.reload :as reload]
            [laser-show.events.core :as events]
            [laser-show.events.live-edits :as live-edits]
            [laser-show.input.mapper :as input-mapper]
            [laser-show.events.handlers.menu :as menu]
            [laser-show.events.handlers.projector :as projector-handlers]
            [laser-show.events.handlers.timing :as timing]
            [laser-show.input.events :as input-events]
            [laser-show.input.learn :as learn]
            [laser-show.input.learn-attempt :as learn-attempt]
            [laser-show.input.ltc :as ltc]
            [laser-show.input.midi-clock :as midi-clock]
            [laser-show.input.mtc :as mtc]
            [laser-show.input.timecode-hub :as timecode-hub]
            [laser-show.input.router :as router]
            [laser-show.input.store :as store]
            [laser-show.output.driver :as driver]
            [laser-show.output.recording-driver :as rd]
            [laser-show.profiling.frame-profiler :as profiler]
            [laser-show.profiling.jfr-profiler :as jfr]
            [laser-show.routing.compose :as compose]
            [laser-show.routing.rig :as rig]
            [laser-show.services.frame-service :as frame-service]
            [laser-show.animation.frames :as frames]
            [laser-show.services.show-clock :as show-clock]
            [laser-show.state.core :as state]
            [laser-show.state.domains :as domains]
            [laser-show.state.history :as history]
            [laser-show.state.persistent :as persistent]
            [laser-show.test-support.devices-kit :as devices-kit]
            [laser-show.test-support.fake-dac :as fake-dac]
            [laser-show.test-support.points :as points]
            [laser-show.test-support.starter :as starter]
            [laser-show.test-support.wait :as wait]
            [laser-show.timeline.model :as model]
            [laser-show.timeline.shows :as shows]
            [laser-show.timeline.timecode :as tc]
            [laser-show.vibes.faders :as faders]
            [laser-show.views.components.slider-meters :as slider-meters])
  (:import [java.util.concurrent CountDownLatch]
           [jdk.jfr Recording]))

(defn- sine [lo hi period] {:type :sine :min lo :max hi :period period})

(defn- preset [preset-id & effects]
  {:id (random-uuid) :type :preset :preset-id preset-id :enabled? true
   :effects (mapv (fn [[effect-id params]]
                    {:id (random-uuid) :effect-id effect-id :enabled? true :params params})
                  effects)})

(defn- cue [preset-id]
  {:items [(preset preset-id [:rotation {:angle (sine 0.0 360.0 1.0)}])]})

(def ^:private one-clip-timeline
  {:editor-type :timeline
   :tracks [{:id :t :type :track}]
   :items [{:id :a :type :preset :preset-id :circle :track-id :t :enabled? true :effects []
            :timeline/start 0.0 :timeline/duration 4.0}]})

(defn- init!
  ([chains] (init! chains nil))
  ([chains shows]
   (state/init-state! (cond-> (-> (domains/build-initial-state)
                                  (tg/set-cues chains)
                                  (assoc-in [:timing :bpm] 120.0))
                        shows (assoc-in [:chains :shows] shows)))
   (show-time/reset-runtime!)))

(use-fixtures :each (fn [f]
                      (init! {})
                      (output-errors/clear!)
                      (try (f)
                           (finally
                             (show-clock/stop!)
                             (show-time/reset-runtime!)
                             (output-errors/clear!)))))

(defn- trigger! [col row]
  (events/event-handler {:event/type :grid/trigger-cell :col col :row row}))

(defn- ticks!
  ([n] (ticks! n 0))
  ([n start-ns]
   (last (for [i (range n)] (show-clock/tick! (+ start-ns (* i 16666667)))))))

(defn- position [cell]
  (get (show-time/positions @show-time/!runtime) cell))

(deftest ^:timing ticks-advance-cues-at-60-hz-test
  (init! {[0 0] (cue :circle)})
  (trigger! 0 0)
  (show-clock/start!)
  (Thread/sleep 100)
  (let [tick0 (:tick @show-time/!runtime)
        beats0 (position (tg/ck 0 0))]
    (Thread/sleep 1000)
    (let [ticks (- (:tick @show-time/!runtime) tick0)
          beats (- (position (tg/ck 0 0)) beats0)]
      (is (<= 55 ticks 62) (str ticks " ticks in 1 s"))
      (is (< 1.9 beats 2.1) (str beats " beats in 1 s at 120 BPM")))))

(deftest clock-survives-an-error-test
  (let [calls (atom 0)
        deadline (+ (System/currentTimeMillis) 3000)]
    (with-redefs [show-clock/tick! (fn [_ _]
                                     (when (= 3 (swap! calls inc))
                                       (throw (AssertionError. "test: Assert failed"))))]
      (show-clock/start!)
      (while (and (< @calls 10) (< (System/currentTimeMillis) deadline))
        (Thread/sleep 10))
      (is (<= 10 @calls) "ticks keep coming after the one that threw")
      (is (show-clock/running?)))))

(defn- input-clock-thread
  ^Thread []
  (:thread @@#'show-clock/!loop))

(deftest stop-on-an-interrupted-thread-still-stops-test
  (let [ticked (promise)]
    (with-redefs [show-clock/tick! (fn [_ _] (deliver ticked true) (Thread/sleep 50))]
      (show-clock/start!)
      (is (deref ticked 2000 false))
      (let [t (input-clock-thread)
            r (devices-kit/on-interrupted-thread show-clock/stop! :before 5000)]
        (is (not= :timed-out r))
        (is (nil? (:thrown r)) "stop! doesn't throw")
        (is (true? (:interrupted? r)) "and leaves the interrupt for its caller")
        (is (not (show-clock/running?)) "the clock is stopped")
        (is (not (.isAlive t)) "after its last tick ended"))
      (show-clock/start!)
      (is (show-clock/running?) "and starts again")
      (show-clock/stop!))))

(deftest stop-warns-of-a-tick-that-outlasts-its-wait-test
  (log-test/with-log
    (let [stuck (CountDownLatch. 1)
          ticked (promise)]
      (with-redefs [show-clock/tick! (fn [_ _] (deliver ticked true) (.await stuck))]
        (show-clock/start!)
        (is (deref ticked 2000 false))
        (let [t (input-clock-thread)]
          (try
            (show-clock/stop!)
            (is (.isAlive t) "the tick still runs")
            (is (not (show-clock/running?)) "but the clock counts as stopped")
            (is (log-test/logged? 'laser-show.services.show-clock :warn #"still"))
            (is (not (log-test/logged? 'laser-show.services.show-clock :info #"stopped"))
                "and doesn't say it stopped")
            (show-clock/start!)
            (is (show-clock/running?) "so it can start again")
            (finally
              (.countDown stuck)
              (show-clock/stop!)
              (.join t 2000))))))))

(def ^:private agent-handler
  (-> events/ordered-pipeline
      (fx/wrap-co-effects (assoc events/co-effects :fx/context (constantly nil)))
      (fx/wrap-effects events/effects)
      (event-handler/wrap-async {:error-handler (fn [_ e] (throw e))
                                 :fx/executor events/event-executor})))

(deftest slow-event-cannot-move-a-cue-back-test
  (testing "an event handled while the clock ticks writes back its old snapshot, but
            positions aren't in app state any more (c5)"
    (init! {[0 0] (cue :circle)})
    (trigger! 0 0)
    (show-clock/start!)
    (Thread/sleep 100)
    (let [samples (atom [])
          sampling (atom true)
          sampler (future (while @sampling
                            (swap! samples conj (position (tg/ck 0 0)))
                            (Thread/sleep 2)))
          handle timing/handle]
      (with-redefs [timing/handle (fn [event] (Thread/sleep 300) (handle event))]
        (agent-handler {:event/type :timing/set-bpm :bpm 120.0 :fx/sync true}))
      (Thread/sleep 100)
      (reset! sampling false)
      @sampler
      (let [s (remove nil? @samples)]
        (is (< 100 (count s)))
        (is (empty? (filter neg? (map - (rest s) s))) "the cue never moved back")))))

(deftest reports-reach-app-state-test
  (testing "a timeline show's end stops it through the :show-clock/cue-ended event"
    (let [u #uuid "00000000-0000-0000-0000-0000000005a1"]
      (init! {} {u one-clip-timeline})
      (events/event-handler {:event/type :timeline/play :show-id u :from 3.9})
      (is (some? (get-in (state/get-raw-state) [:playback :active-cues [:show u]])))
      (show-clock/tick! 0)
      (show-clock/tick! 100000000)
      (is (nil? (get-in (state/get-raw-state) [:playback :active-cues [:show u]]))))
    (is (false? (get-in (state/get-raw-state) [:playback :playing?])))))

(deftest vibe-report-is-sent-once-per-interval-test
  (testing "auto-advance's reports go out with the others: armed with the gap
            past, a tick sends :vibe/advance, at most every 250 ms"
    (state/init-state! (-> (domains/build-initial-state)
                           (assoc-in [:timing :bpm] 120.0)
                           (assoc-in [:config :vibes :order] [:vibe-1 :vibe-2])
                           (assoc-in [:config :vibes :library] {:vibe-1 {:id :vibe-1 :name "Shapes"}
                                                                :vibe-2 {:id :vibe-2 :name "Lines"}})
                           (update :vibe-runtime merge {:current :vibe-1 :rotation :armed :auto? true
                                                        :entered-at (- (System/currentTimeMillis) 60000)})))
    (show-time/reset-runtime!)
    (let [sent (atom [])
          advance {:event/type :vibe/advance :reason :gap :from :vibe-1}
          vibe-reports #(filterv (comp #{"vibe"} namespace :event/type) @sent)]
      (with-redefs [events/dispatch! #(swap! sent conj %)]
        (show-clock/tick! 0)
        (show-clock/tick! 100000000)
        (is (= [advance] (vibe-reports)) "two ticks 100 ms apart: one")
        (show-clock/tick! 300000000)
        (is (= [advance advance] (vibe-reports)) "300 ms after the first: again"))
      (testing "the handler's guard makes the second harmless"
        (run! events/event-handler (vibe-reports))
        (is (= :vibe-2 (get-in (state/get-raw-state) [:vibe-runtime :current])))
        (is (= {:id 1} (get-in (state/get-raw-state) [:playback :pulses :vibe])) "one change"))
      (testing "and then nothing is due: the new vibe has 45 s to go"
        (reset! sent [])
        (with-redefs [events/dispatch! #(swap! sent conj %)]
          (show-clock/tick! 400000000))
        (is (empty? (vibe-reports)))))))

(deftest reload-keeps-the-clock-running-test
  (testing "a dev code reload doesn't stop or freeze show time (c6)"
    (init! {[0 0] (cue :circle)})
    (trigger! 0 0)
    (show-clock/start!)
    (Thread/sleep 100)
    (with-redefs [reload/discover-namespaces (constantly [])]
      (is (:success? (reload/reload-app-code!))))
    (let [tick (:tick @show-time/!runtime)
          beats (position (tg/ck 0 0))]
      (Thread/sleep 200)
      (is (show-clock/running?))
      (is (< tick (:tick @show-time/!runtime)) "still ticking")
      (is (< beats (position (tg/ck 0 0))) "and the cue still moves"))))

(defn- with-engines
  ([n f] (with-engines n {} f))
  ([n {:keys [idn others]} f]
   (let [fake (dac/start!)
         projectors (into (or others {})
                          (for [i (range 1 (inc n))]
                            [(keyword (str "p" i))
                             (merge {:host "127.0.0.1" :port (:port fake) :service-id i
                                     :enabled? true}
                                    idn)]))
         _ (state/swap-state! assoc :projectors projectors)
         engines (mapv (fn [[id p]] (me/create-engine-for-projector id p)) projectors)]
     (try
       (run! se/start! engines)
       (f engines)
       engines
       (finally
         (se/stop-all! engines)
         (is (empty? (dac/violations fake :commands fake-dac/app-commands)))
         (dac/stop! fake))))))

(deftest renders-once-per-tick-test
  (testing "one render per cue per tick, whatever the number of projectors (c2)"
    (init! {[0 0] (cue :circle)})
    (trigger! 0 0)
    (doseq [n [0 1 4]]
      (let [renders (atom 0)
            render frame-service/generate-frames-by-zone]
        (with-redefs [frame-service/generate-frames-by-zone (fn [& args] (swap! renders inc) (apply render args))]
          (with-engines n
            (fn [engines]
              (dotimes [_ 10]
                (let [sent (mapv (comp :frames-sent se/get-stats) engines)]
                  (show-clock/tick! (System/nanoTime))
                  (is (wait/until #(every? true? (map (fn [e before] (< before (:frames-sent (se/get-stats e)))) engines sent)))
                      "every engine sends after the tick")))
              (is (= 10 @renders) (str n " projector(s)")))))))))

(deftest engines-read-no-app-state-test
  (testing "no engine thread reads app state, whatever its driver: the tick brings everything a frame takes"
    (init! {[0 0] (cue :circle)})
    (trigger! 0 0)
    (let [rec (rd/recording-driver)
          reads (atom {})
          get-raw-state state/get-raw-state]
      (driver/register! (:driver rec))
      (try
        (state/swap-state! assoc-in [:chains :projector-effects]
                               (into {} (for [id [:p1 :p2 :p3 :p4]] [id {:items projector-handlers/DEFAULT_PROJECTOR_EFFECTS}])))
        (let [engines (with-engines 3 {:idn {:safety {:limit [-0.8 -0.8 0.8 0.8]}}
                                       :others {:p4 {:driver :test/recording :driver-config {}
                                                     :enabled? true
                                                     :safety {:limit [-0.8 -0.8 0.8 0.8]}}}}
                        (fn [_]
                          (with-redefs [state/get-raw-state
                                        (fn []
                                          (let [thread (.getName (Thread/currentThread))]
                                            (when (re-find #"^(idn|output)-streaming-" thread)
                                              (swap! reads update thread (fnil inc 0))))
                                          (get-raw-state))]
                            (dotimes [_ 60]
                              (show-clock/tick! (System/nanoTime))
                              (Thread/sleep 5)))))]
          (is (= {} @reads) "no app-state read on an idn-streaming-* or output-streaming-* thread")
          (is (= #{"output-streaming-p4"} (into #{} (comp (filter (comp #{:send} first)) (map second)) @(:threads rec)))
              "the recording driver's engine sent on an output-streaming-* thread")
          (is (every? (comp pos? :frames-sent se/get-stats) engines) "every engine sent frames")
          (is (some #(pos? (frame/n %)) @(:frames rec)) "the recording driver's engine sent the cue"))
        (finally
          (driver/unregister! :test/recording))))))

(deftest snapshot-shape-test
  (init! {[0 0] (cue :circle)})
  (testing "nothing playing: a snapshot every tick all the same, so engines send empty frames"
    (let [s (show-clock/tick! 0)]
      (is (= [false []] ((juxt :playing? :cues) s)))
      (is (pos-int? (:tick s)))
      (is (number? (:at-ns s)))
      (is (= {} (:pulses s)) "what tap reactions see: no press yet")
      (is (= {} (:faders s)) "where the faders are, for the meters, even with nothing playing: none learned")))
  (testing "playing"
    (trigger! 0 0)
    (let [s (show-clock/tick! 16666667)
          r (get-in @show-time/!runtime [:runs (get-in (state/get-raw-state) [:playback :active-cues (tg/ck 0 0) :run])])]
      (is (true? (:playing? s)))
      (is (= [(tg/ck 0 0)] (map :cell (:cues s))))
      (is (pos? (frame/n (get-in s [:cues 0 :zone-frames :all]))))
      (is (= (:accumulated-beats r) (get-in s [:projector-ctx :accumulated-beats]))
          "projector effects run at the first cue's timing")
      (is (= 120.0 (get-in s [:projector-ctx :bpm])))
      (is (number? (:render-us s)))
      (is (= {(tg/ck 0 0) (:accumulated-beats r)} (:positions s)) "where each cue is, for the screen")
      (is (= (:accumulated-beats r) (show-time/cue-beats s (tg/ck 0 0))))
      (is (nil? (show-time/cue-beats s (tg/ck 1 0))) "not playing"))))

(deftest untimed-preset-frames-carry-over-between-ticks-test
  (init! {[0 0] {:items [(preset :circle)]} [1 0] (cue :circle)})
  (trigger! 0 0)
  (trigger! 1 0)
  (let [s1 (ticks! 1)
        s2 (show-clock/tick! 16666667)
        frame (fn [s cell] (get-in (first (filter #(= cell (:cell %)) (:cues s))) [:zone-frames :all]))]
    (is (identical? (frame s1 (tg/ck 0 0)) (frame s2 (tg/ck 0 0))) "no effects: the very frame of the last tick")
    (is (not= (frame s1 (tg/ck 1 0)) (frame s2 (tg/ck 1 0))) "a rotating one moves on")
    (is (= 2 (count (:preset-frames @show-time/!runtime))) "both circles kept, in the clock's runtime")
    (is (not (contains? s2 :preset-frames)) "not in the snapshot")
    (trigger! 0 0)
    (trigger! 1 0)
    (show-clock/tick! 33333333)
    (is (empty? (:preset-frames @show-time/!runtime)) "nothing playing: nothing kept")
    (show-time/reset-runtime!)
    (is (nil? (:preset-frames @show-time/!runtime)))))

(defn- two-lasers! []
  (state/swap-state! assoc :projectors {:p1 {:name "Laser L" :host "10.0.0.1" :enabled? true :zone-groups []}
                                        :p2 {:name "Laser R" :host "10.0.0.2" :enabled? true :zone-groups []}}))

(deftest snapshot-carries-routing-test
  (init! {[0 0] (cue :circle)})
  (two-lasers!)
  (testing "nothing playing: the routing all the same, for the preview and the engines"
    (let [s (show-clock/tick! 0)]
      (is (= (rig/routing (rig/routing-inputs (state/get-raw-state))) (:routing s)))))
  (testing "playing"
    (trigger! 0 0)
    (let [s (show-clock/tick! 16666667)]
      (is (= [[:p1 nil nil] [:p2 nil nil]] (rig/resolve-ref (:routing s) :all)))
      (is (= [[:p1 nil nil]] (rig/resolve-ref (:routing s) :auto/left)))
      (is (= {:index 1 :scan-rate 25000} (select-keys (get-in s [:routing :outputs :p2]) [:index :scan-rate])))
      (is (not (contains? (:routing s) :map)) "no map"))))

(deftest engines-and-preview-compose-each-laser-once-a-tick-test
  (init! {[0 0] (cue :circle)})
  (two-lasers!)
  (trigger! 0 0)
  (let [calls (atom [])
        projector-frame compose/projector-frame]
    (with-redefs [compose/projector-frame (fn
                                            ([cues routing pid] (swap! calls conj pid) (projector-frame cues routing pid))
                                            ([cues pictures routing pid] (swap! calls conj pid) (projector-frame cues pictures routing pid)))]
      (let [s (show-clock/tick! 16666667)
            cells (into {} (for [pid [:p1 :p2]] [pid (get-in @(:preview s) [:projector-frames pid])]))]
        (is (= [] @calls) "nothing composed until asked")
        (is (pos? (frame/n (:frame @(:p1 cells)))) "the preview's cell for Laser L")
        (dotimes [_ 2]
          (doseq [pid [:p1 :p2]]
            (is (pos? (frame/n (#'me/projector-frame pid s))) (str pid "'s engine, sending and resending the tick"))))
        (is (= @(:p2 cells) @(get-in s [:composed :p2])))
        (is (= [:p1 :p2] @calls) "each laser composed once: the preview and both engines share the tick's :composed")
        (testing "a snapshot without :composed works it out, every time"
          (reset! calls [])
          (#'me/projector-frame :p1 (dissoc s :composed))
          (#'me/projector-frame :p1 (dissoc s :composed))
          (is (= [:p1 :p1] @calls)))
        (testing "a laser the tick's :composed doesn't have draws nothing, and nothing is composed"
          (reset! calls [])
          (is (nil? (#'me/projector-frame :p1 (update s :composed dissoc :p1))))
          (is (= [] @calls)))))))

(deftest a-tick-reads-one-wall-clock-test
  (testing "the wall time tick! is given is the one auto-advance and the engines see"
    (let [wall-ms (+ (System/currentTimeMillis) (* 10 3600 1000))]
      (state/init-state! (-> (domains/build-initial-state)
                             (assoc-in [:timing :bpm] 120.0)
                             (assoc-in [:config :vibes :order] [:vibe-1 :vibe-2])
                             (assoc-in [:config :vibes :library] {:vibe-1 {:id :vibe-1 :name "Shapes"}
                                                                  :vibe-2 {:id :vibe-2 :name "Lines"}})
                             (update :vibe-runtime merge {:current :vibe-1 :rotation :armed :auto? true
                                                          :entered-at (- wall-ms 60000) :last-hit-at (- wall-ms 60000)})))
      (show-time/reset-runtime!)
      (let [sent (atom [])]
        (with-redefs [events/dispatch! #(swap! sent conj %)]
          (let [s (show-clock/tick! 0 wall-ms)]
            (is (= wall-ms (get-in s [:engine-inputs :wall-ms])) "the engines' wall clock")
            (is (= [{:event/type :vibe/advance :reason :gap :from :vibe-1}]
                   (filterv (comp #{"vibe"} namespace :event/type) @sent))
                "HIT last pressed a minute before by that clock, ten hours ahead of this machine's")))))))

(deftest snapshot-carries-engine-inputs-test
  (testing "what the engines take from app state (state integrity 01): the tick's own maps and its wall clock"
    (init! {[0 0] (cue :circle)})
    (two-lasers!)
    (state/swap-state! #(-> %
                            (assoc-in [:projectors :p1 :safety] {:limit [-0.5 -0.5 0.5 0.5]})
                            (assoc-in [:chains :projector-effects :p1 :items]
                                      [{:id (random-uuid) :effect-id :corner-pin :enabled? true :params {}}])
                            (assoc-in [:projector-ui :calibrating-projector-id] :p2)))
    (with-redefs [events/dispatch! (fn [_])]
      (doseq [[label play?] [["nothing playing" false] ["playing" true]]]
        (testing label
          (when play? (trigger! 0 0))
          (let [state (state/get-raw-state)
                before (System/currentTimeMillis)
                s (show-clock/tick! (if play? 16666667 0))
                after (System/currentTimeMillis)
                inputs (:engine-inputs s)]
            (is (= play? (:playing? s)))
            (is (= (me/engine-inputs state (:wall-ms inputs)) inputs))
            (is (identical? (:projectors state) (:projectors inputs)))
            (is (identical? (get-in state [:chains :projector-effects]) (:projector-effects inputs)))
            (is (= :p2 (:calibrating inputs)))
            (is (<= before (or (:wall-ms inputs) -1) after) "the wall clock as the tick was made")))))))

(deftest routing-is-made-before-the-render-test
  (testing "the routing comes from the tick's state before the render, which finds it made"
    (init! {[0 0] (cue :circle)})
    (two-lasers!)
    (trigger! 0 0)
    (let [seen (atom [])
          render frame-service/generate-frames-by-zone]
      (with-redefs [frame-service/generate-frames-by-zone (fn [& args]
                                                            (swap! seen conj (get-in @show-time/!runtime [:routing-cache :routing]))
                                                            (apply render args))]
        (let [s (show-clock/tick! 0)]
          (is (= 1 (count @seen)))
          (is (some? (first @seen)) "made before the render, the first tick after a reset too")
          (is (identical? (:routing s) (first @seen)) "the one the snapshot carries"))))))

(deftest routing-is-reused-while-nothing-changes-test
  (init! {[0 0] (cue :circle)})
  (two-lasers!)
  (trigger! 0 0)
  (let [a (show-clock/tick! 0)
        b (show-clock/tick! 16666667)
        built (atom 0)
        routing rig/routing]
    (is (some? (:routing a)))
    (is (identical? (:routing a) (:routing b)) "the same object, tick after tick")
    (with-redefs [rig/routing (fn [& args] (swap! built inc) (apply routing args))]
      (ticks! 30 33333334))
    (is (zero? @built) "never worked out again while nothing it reads changes")))

(deftest routing-follows-a-group-edit-next-tick-test
  (init! {[0 0] (cue :circle)})
  (two-lasers!)
  (trigger! 0 0)
  (let [before (show-clock/tick! 0)]
    (is (= [] (rig/resolve-ref (:routing before) :graphics)))
    (events/event-handler {:event/type :projectors/toggle-zone-group :projector-id :p2 :zone-group-id :graphics})
    (let [after (show-clock/tick! 16666667)]
      (is (= [[:p2 nil nil]] (rig/resolve-ref (:routing after) :graphics)) "the next tick")
      (is (not (identical? (:routing before) (:routing after)))))
    (testing "and the order"
      (events/event-handler {:event/type :rig/move-projector :projector-id :p2 :target :p1 :side :before})
      (is (= [[:p2 nil nil]] (rig/resolve-ref (:routing (show-clock/tick! 33333334)) :auto/left))))))

(deftest column-default-reaches-its-cues-test
  (testing "a cue in a column with a default target draws there, one elsewhere doesn't"
    (init! {[2 0] (cue :circle) [3 0] (cue :square)})
    (state/swap-state! #(-> %
                            (assoc-in [:grid :column-targets] {2 :auto/left})
                            (assoc-in [:config :default-target] :graphics)))
    (trigger! 2 0)
    (trigger! 3 0)
    (let [s (ticks! 2)]
      (is (= {(tg/ck 2 0) [:auto/left] (tg/ck 3 0) [:graphics]}
             (into {} (map (fn [{:keys [cell zone-frames]}] [cell (vec (keys zone-frames))])) (:cues s)))))))

(deftest show-key-ignores-column-target-test
  (testing "a show has no column: it draws to the show's default target, a grid cue in column 0 to its column's"
    (let [u #uuid "00000000-0000-0000-0000-0000000005a1"
          sk (shows/play-key u)]
      (init! {[0 0] (cue :circle)} {u one-clip-timeline})
      (state/swap-state! #(-> %
                              (assoc-in [:grid :column-targets] {0 :auto/left})
                              (assoc-in [:config :default-target] :graphics)))
      (trigger! 0 0)
      (state/swap-state! update :playback cue-timing/activate-cue sk (random-uuid) {:timeline? true :start-beat 0.0})
      (let [s (ticks! 2)]
        (is (= {(tg/ck 0 0) [:auto/left] sk [:graphics]}
               (into {} (map (fn [{:keys [cell zone-frames]}] [cell (vec (keys zone-frames))])) (:cues s))))
        (is (not (contains? (output-errors/snapshot) [:render sk])))))))

(deftest edited-cells-name-a-shows-key-test
  (let [u #uuid "00000000-0000-0000-0000-0000000005a1"
        edited #'show-clock/edited-cells]
    (is (= #{(tg/ck 1 2) [:show u]}
           (edited {:ui {:dialogs {:cue-chain-editor {:open? true :cue (tg/cid 1 2)}
                                   :timeline-cue-editor {:open? true :show-id u}}}})))
    (is (= #{} (edited {:ui {:dialogs {:timeline-cue-editor {:open? true :col 3 :row 0}}}}))
        "the timeline editor yields only its show's key, never a cell")
    (is (= #{} (edited {:ui {:dialogs {:timeline-cue-editor {:open? false :show-id u}}}})))))

(deftest a-throwing-resolver-keeps-the-last-routing-test
  (init! {[0 0] (cue :circle)})
  (two-lasers!)
  (trigger! 0 0)
  (let [good (:routing (show-clock/tick! 0))]
    (state/swap-state! assoc-in [:projectors :p2 :exclude-from-all?] true)
    (with-redefs [rig/routing (fn [_] (throw (ex-info "test: resolver failed" {})))]
      (let [s (show-clock/tick! 16666667)]
        (is (identical? good (:routing s)) "the last routing")
        (is (pos? (frame/n (get-in s [:cues 0 :zone-frames :all]))) "and the clock renders on")
        (is (re-find #"resolver failed" (get-in (output-errors/snapshot) [[:routing] :message])) "reported under [:routing]")))
    (testing "it clears once the resolver works again, and the edit shows"
      (let [s (show-clock/tick! 33333334)]
        (is (= [[:p1 nil nil]] (rig/resolve-ref (:routing s) :all)))
        (is (nil? (get (output-errors/snapshot) [:routing])))))
    (testing "with no routing yet: an empty one"
      (show-time/reset-runtime!)
      (with-redefs [rig/routing (fn [_] (throw (ex-info "test: resolver failed" {})))]
        (is (= {:refs {} :outputs {}} (:routing (show-clock/tick! 0))))))))

(deftest failing-cue-renders-empty-test
  (init! {[0 0] (cue :circle) [1 0] (cue :square)})
  (trigger! 0 0)
  (trigger! 1 0)
  (let [render frame-service/generate-frames-by-zone]
    (with-redefs [frame-service/generate-frames-by-zone (fn [chain & args]
                                                          (if (= :square (get-in chain [:items 0 :preset-id]))
                                                            (throw (ex-info "test: render failed" {}))
                                                            (apply render chain args)))]
      (let [cues (into {} (map (juxt :cell :zone-frames)) (:cues (ticks! 2)))]
        (is (= {} (get cues (tg/ck 1 0))) "the failing cue renders nothing")
        (is (pos? (frame/n (get-in cues [(tg/ck 0 0) :all]))) "the other still renders")
        (is (contains? (output-errors/snapshot) [:render (tg/ck 1 0)]))))))

(deftest a-start-forgets-the-runs-that-failed-test
  (output-errors/report! [:run [:show #uuid "00000000-0000-0000-0000-0000000000f3"]] "test: a run that threw")
  (output-errors/report! [:run (tg/ck 0 0)] "test: a follower that threw")
  (output-errors/report! [:render (tg/ck 1 0)] "test: a render that threw")
  (show-clock/start!)
  (is (= #{[:render (tg/ck 1 0)]} (set (keys (output-errors/snapshot))))
      "review 03 #4's [:run …] keys are forgotten, with no recovery line; the others wait for their own success"))

(deftest preview-zones-have-blanking-between-cues-test
  (testing "a zone's preview joins its cues as an engine does, with a blanking jump (review 04 #27)"
    (init! {[0 0] (cue :circle) [1 0] (cue :square)})
    (trigger! 0 0)
    (trigger! 1 0)
    (let [s (ticks! 2)
          [a b] (map #(get-in % [:zone-frames :all]) (:cues s))
          zone (get-in @(:preview s) [:ref-frames :all])
          jump (subvec (frame/->vectors zone) (count a) (+ 2 (count a)))]
      (is (= (+ (count a) 2 (count b)) (count zone)))
      (is (every? (fn [[_ _ r g b]] (= 0.0 r g b)) jump) "dark from the end of one to the start of the next")
      (is (= (frames/concatenate-frames [a b]) zone))
      (is (= #{(tg/ck 0 0) (tg/ck 1 0)} (set (keys (:cue-destinations @(:preview s)))))))))

(deftest tick-records-its-render-time-test
  (init! {[0 0] (cue :circle)})
  (let [samples (atom [])
        order (atom [])]
    (with-redefs [profiler/record-tick! (fn [tick started at]
                                          (swap! order conj :record-tick)
                                          (swap! samples conj [tick started at]))
                  profiler/recent-stats (fn [_] (swap! order conj :stats) nil)]
      (trigger! 0 0)
      (let [before (System/nanoTime)
            snapshot (show-clock/tick! 100000000)
            after (System/nanoTime)
            [[tick started at]] @samples]
        (is (= 1 (count @samples)) "one sample a tick")
        (is (= (:tick snapshot) tick) "numbered as published, so a send can find its tick")
        (is (= (:at-ns snapshot) at) "ending when the tick was published")
        (is (<= before started at after) "beginning on the tick's own clock, not the now-ns it was given")
        (is (= [:record-tick :stats] @order) "the profiler's stats run after, so its render never holds their time")))))

(deftest preview-is-built-after-the-engines-wake-test
  (testing "the snapshot's preview is never joined on the clock thread: the screen forces it (A3)"
    (init! {[0 0] (cue :circle)})
    (trigger! 0 0)
    (let [seen (atom [])
          publish! show-time/publish!]
      (with-redefs [show-time/publish! (fn [s]
                                         (let [published (publish! s)]
                                           (swap! seen conj (realized? (:preview published)))
                                           published))]
        (let [first-tick (show-clock/tick! 0)
              second-tick (show-clock/tick! 16666667)]
          (is (= [false false] @seen) "not built when the engines wake")
          (is (not-any? #(realized? (:preview %)) [first-tick second-tick]) "nor after: no mirror builds it")
          (is (pos? (frame/n (:points @(:preview second-tick)))) "forcing it gives the tick's preview"))))))

(def ^:private status-paths
  [[:backend :timecode] [:backend :streaming :cue-warnings] [:playback :automation]])

(defn- watch-writes
  [f]
  (let [writes (atom [])
        k ::writes
        strip #(reduce (fn [m p] (assoc-in m p nil)) % status-paths)]
    (add-watch (state/get-context-atom) k
               (fn [_ _ old new]
                 (let [o (state/root-context->snapshot old)
                       n (state/root-context->snapshot new)]
                   (swap! writes conj (cond-> (set (filter #(not= (get-in o %) (get-in n %)) status-paths))
                                        (not= (strip o) (strip n)) (conj :other))))))
    (try (f) (finally (remove-watch (state/get-context-atom) k)))
    @writes))

(deftest app-state-is-quiet-while-a-cue-plays-test
  (testing "2 s of ticks with one cue at 120 BPM, no timecode and no cue too heavy, write app
            state not once: the beat and the frame stats are in the snapshot"
    (init! {[0 0] (cue :circle)})
    (trigger! 0 0)
    (with-redefs [timecode-hub/resolve-position (constantly {:state :stopped :source :mtc})]
      (let [writes (watch-writes #(ticks! 121))]
        (is (= [] writes) (str (count writes) " writes: " (frequencies (mapcat seq writes))))))
    (is (nil? (get-in (state/get-raw-state) [:timing :beat-index])))
    (is (nil? (get-in (state/get-raw-state) [:backend :streaming :frame-stats])))))

(def ^:private stats-in
  {:render {:avg-us 100.0 :p95-us 120.0 :max-us 150.0} :outputs []})

(deftest snapshot-carries-the-beat-and-the-stats-test
  (let [stats (atom nil)
        tick-at (fn [ms] (show-clock/tick! (* ms 1000000)))]
    (with-redefs [events/dispatch! (fn [_])
                  profiler/recent-stats (fn [_] @stats)
                  timecode-hub/resolve-position (constantly {:state :stopped :source :mtc})]
      (testing "the beat in the bar, from the tick's global beats (120 BPM)"
        (is (= [0 1 3 0] (mapv (comp :beat-index tick-at) [0 600 1600 2100]))))
      (testing "the frame stats, at most every 250 ms, computed after a tick is published (so the
                profiler's own work is never in the render it times) and carried from the next tick on"
        (reset! stats stats-in)
        (is (nil? (:frame-stats (tick-at 2200))) "computed at 2100 ms, so not due")
        (is (nil? (:frame-stats (tick-at 2400))) "computed now, after this tick went out")
        (reset! stats nil)
        (is (= stats-in (:frame-stats (tick-at 2416))) "the next tick carries them")
        (is (= stats-in (:frame-stats (tick-at 2500))) "kept between computations"))
      (testing "neither goes to app state"
        (is (nil? (get-in (state/get-raw-state) [:timing :beat-index])))
        (is (nil? (get-in (state/get-raw-state) [:backend :streaming :frame-stats])))))))

(deftest status-is-sent-only-when-it-changes-test
  (let [sent (atom [])
        pos (atom {:state :stopped :source :mtc})
        running (fn [seconds] {:source :mtc :state :running :seconds seconds :fps 25 :tc (tc/seconds->tc seconds 25)})
        status-at (fn [ms]
                    (reset! sent [])
                    (show-clock/tick! (* ms 1000000))
                    (mapv :status @sent))
        texts #(map (comp :text :timecode) %)]
    (with-redefs [events/dispatch! #(swap! sent conj %)
                  profiler/recent-stats (constantly stats-in)
                  timecode-hub/resolve-position (fn [& _] @pos)]
      (testing "app state already holds the status: nothing goes"
        (is (= [] (status-at 0))))
      (testing "the timecode runs: it goes once"
        (reset! pos (running 10.0))
        (is (= ["00:00:10:00"] (texts (status-at 600))))
        (is (= :show-clock/status (:event/type (first @sent))))
        (is (= #{:timecode :midi-clock :cue-warnings :automation} (set (keys (:status (first @sent)))))
            "the beat and the frame stats aren't in it"))
      (testing "app state hasn't caught up 16 ms later: not again yet"
        (is (= [] (status-at 616))))
      (testing "250 ms after it went, app state still differs (the write was lost): again"
        (is (= ["00:00:10:00"] (texts (status-at 850)))))
      (testing "once app state has it, nothing"
        (run! events/event-handler @sent)
        (is (= "00:00:10:00" (get-in (state/get-raw-state) [:backend :timecode :text])))
        (is (= [] (status-at 900)))))))

(defn- heavy-cue
  []
  {:items [{:id :big :type :preset :preset-id :circle :enabled? true :effects [] :params {:num-points 1999}}
           {:id :small :type :preset :preset-id :square :enabled? true :effects []}]})

(defn- cue-warnings [] (get-in (state/get-raw-state) [:backend :streaming :cue-warnings]))

(deftest render-counts-points-only-while-jfr-records-test
  (init! {[0 0] (cue :circle)})
  (trigger! 0 0)
  (let [emitted (atom [])]
    (with-redefs [jfr/emit-frame-event! #(swap! emitted conj %)]
      (ticks! 2)
      (is (= [] @emitted) "no recording: no event and no point count")
      (let [recording (Recording.)]
        (try
          (.start recording)
          (let [s (show-clock/tick! 50000000)
                points (transduce (comp (mapcat (comp vals :zone-frames)) (map count)) + (:cues s))]
            (is (pos? points))
            (is (= [points] (map :point-count @emitted)) "a recording: the tick's points"))
          (finally
            (.close recording))))
      (reset! emitted [])
      (show-clock/tick! 66666667)
      (is (= [] @emitted) "the recording closed: none again"))))

(deftest cue-warnings-reach-app-state-test
  (testing "a playing cue too heavy for a laser, at most 4 times a second, rounded"
    (init! {[0 0] (heavy-cue) [1 0] (cue :circle)})
    (two-lasers!)
    (trigger! 0 0)
    (trigger! 1 0)
    (with-redefs [timecode-hub/resolve-position (constantly {:state :stopped :source :mtc})]
      (let [s (ticks! 2)
            points (compose/cue-points (get-in s [:cues 0 :zone-frames]) (:routing s) :p1)]
        (is (< 1990 points 2200))
        (is (= {(tg/ck 0 0) {:projector :p1 :points (* 10 (Math/round (/ points 10.0))) :fps (Math/round (/ 25000.0 points))
                       :min-fps 20 :scan-rate 25000}}
               (cue-warnings))
            "the heavy cue at its worst laser (both draw it; p1 has the lower index), the light one not at all")
        (testing "gone once the cue stops"
          (trigger! 0 0)
          (ticks! 20 50000000)
          (is (nil? (cue-warnings))))))))

(deftest cue-warnings-read-the-ticks-pictures-test
  (init! {[0 0] (heavy-cue) [1 0] (cue :circle)})
  (two-lasers!)
  (trigger! 0 0)
  (trigger! 1 0)
  (let [fan-outs (atom 0)
        fan-out compose/fan-out]
    (with-redefs [timecode-hub/resolve-position (constantly {:state :stopped :source :mtc})
                  compose/fan-out (fn [zf r] (swap! fan-outs inc) (fan-out zf r))]
      (let [s (show-clock/tick! 0)]
        (run! deref (vals (:composed s)))
        (is (= 2 @fan-outs) "each cue fans out once a tick, for the lasers and the warnings together")
        (is (= (keys (compose/cue-warnings (:cues s) (compose/cue-pictures (:cues s) (:routing s)) (:routing s))) (keys (cue-warnings))))
        (is (contains? (cue-warnings) (tg/ck 0 0)))))))

(deftest cue-warnings-round-only-finite-numbers-test
  (testing "review 02 B5: a warning's number that isn't finite is nil, so the tick's status still goes"
    (with-redefs [compose/cue-warnings (constantly {(tg/ck 0 0) {:projector :p1 :points 2013 :fps ##NaN :min-fps nil
                                                           :scan-rate 25000 :item {:id :x :points ##Inf}}})]
      (is (= {(tg/ck 0 0) {:projector :p1 :points 2010 :fps nil :min-fps nil :scan-rate 25000 :item {:id :x :points nil}}}
             (#'show-clock/cue-warnings {:pictures (delay [])}))))))

(deftest edited-cue-names-its-heaviest-item-test
  (init! {[0 0] (heavy-cue)})
  (two-lasers!)
  (trigger! 0 0)
  (with-redefs [timecode-hub/resolve-position (constantly {:state :stopped :source :mtc})]
    (ticks! 2)
    (is (some? (cue-warnings)))
    (is (not (contains? (get (cue-warnings) (tg/ck 0 0)) :item)) "its editor is closed: no item counts")
    (state/swap-state! assoc-in [:ui :dialogs :cue-chain-editor] {:open? true :cue (tg/cid 0 0)})
    (ticks! 20 50000000)
    (is (= {:id :big :points 2000} (get-in (cue-warnings) [(tg/ck 0 0) :item])) "open: the circle's 2,000 points")
    (testing "the timeline editor's show too, played under its key"
      (let [u #uuid "00000000-0000-0000-0000-0000000005a1"
            u2 #uuid "00000000-0000-0000-0000-0000000005a2"
            sk (shows/play-key u)]
        (state/swap-state! #(-> %
                                (assoc-in [:chains :shows u] (model/convert-to-timeline (heavy-cue) {}))
                                (assoc-in [:chains :shows u2] (model/convert-to-timeline (cue :circle) {}))
                                (assoc-in [:ui :dialogs :cue-chain-editor] {:open? false})
                                (assoc-in [:ui :dialogs :timeline-cue-editor] {:open? true :show-id u})))
        (events/event-handler {:event/type :timeline/play :show-id u :from 0.0})
        (ticks! 20 400000000)
        (is (= :big (get-in (cue-warnings) [sk :item :id])))
        (is (not (contains? (get (cue-warnings) (tg/ck 0 0)) :item)) "the grid cue's editor is closed")
        (testing "another show's editor: not this show's"
          (state/swap-state! assoc-in [:ui :dialogs :timeline-cue-editor] {:open? true :show-id u2})
          (ticks! 20 750000000)
          (is (some? (get (cue-warnings) sk)))
          (is (not (contains? (get (cue-warnings) sk) :item))))))))

(def ^:private decimate
  {:id (random-uuid) :effect-id :decimate :enabled? true :params {:kpps 25 :fps 30}})

(deftest decimate-put-in-a-calibration-chain-moves-the-warning-test
  (testing "the next warnings count the cue at Decimate's budget on a laser that has one in its calibration chain"
    (init! {[0 0] (heavy-cue)})
    (two-lasers!)
    (trigger! 0 0)
    (with-redefs [timecode-hub/resolve-position (constantly {:state :stopped :source :mtc})]
      (ticks! 2)
      (is (= :p1 (get-in (cue-warnings) [(tg/ck 0 0) :projector])) "both draw its 2,000 points under 20 fps; p1 has the lower index")
      (state/swap-state! assoc-in [:chains :projector-effects :p1 :items] [decimate])
      (ticks! 20 50000000)
      (is (= :p2 (get-in (cue-warnings) [(tg/ck 0 0) :projector])) "p1 draws 833 of them: only p2 is too slow")
      (state/swap-state! assoc-in [:chains :projector-effects :p2 :items] [decimate])
      (ticks! 20 400000000)
      (is (nil? (cue-warnings)) "both do: no ⚠"))))

(deftest timecode-status-reaches-app-state-test
  (with-redefs [timecode-hub/resolve-position (constantly {:source :mtc :state :running :seconds 3599.0 :fps 25
                                                  :tc {:h 0 :m 59 :s 59 :f 0 :drop? false}})]
    (ticks! 2))
  (is (= {:source :mtc :state :running :fps 25 :text "00:59:59:00" :level nil}
         (dissoc (get-in (state/get-raw-state) [:backend :timecode]) :at-ms))))

(deftest status-names-its-source-test
  (testing "the readout names the source Settings picks, and a source not heard is stopped"
    (state/swap-state! assoc-in [:config :timecode :source] :ltc)
    (ticks! 2)
    (is (= {:source :ltc :state :stopped :fps nil :text nil :level :none}
           (dissoc (get-in (state/get-raw-state) [:backend :timecode]) :at-ms)))))

(deftest status-carries-the-midi-clock-test
  (testing "the clock's position reaches [:backend :input :midi :clock]; a new command at once"
    (with-redefs [midi-clock/position (constantly {:state :running :bpm 120.0 :command [3 :start]})]
      (ticks! 2))
    (is (= {:state :running :bpm 120.0 :command [3 :start]}
           (dissoc (get-in (state/get-raw-state) [:backend :input :midi :clock]) :at-ms))))
  (testing "a jittering tempo is written at most every 250 ms"
    (let [old {:state :running :bpm 120.0 :command nil :at-ms 1000.0}]
      (is (identical? old (midi-clock/mirror-status old {:state :running :bpm 120.1 :command nil} 1100.0)))
      (is (= 120.1 (:bpm (midi-clock/mirror-status old {:state :running :bpm 120.1 :command nil} 1250.0))))
      (is (= [1 :stop] (:command (midi-clock/mirror-status old {:state :running :bpm 120.1 :command [1 :stop]} 1001.0)))))))

(deftest opening-a-show-while-following-midi-clock-gets-the-clocks-tempo-test
  (let [clock (atom {:state :running :bpm 128.0 :command nil})
        sent (atom 0)
        lost? (atom false)
        event-handler events/event-handler
        bpm #(get-in (state/get-raw-state) [:timing :bpm])
        tick-at (fn [ms] (show-clock/tick! (* ms 1000000)))
        open! (fn []
                (let [contents (persistent/project-files (assoc-in (domains/build-initial-state) [:timing :bpm] 120.0))]
                  (state/swap-state! persistent/apply-loaded-project contents "opened.zip")))]
    (with-redefs [midi-clock/position (fn [& _] @clock)
                  timecode-hub/resolve-position (constantly {:state :stopped :source :mtc})
                  events/dispatch! (fn [event]
                                     (when (= :show-clock/status (:event/type event)) (swap! sent inc))
                                     (when-not @lost? (event-handler event)))]
      (state/swap-state! assoc-in [:config :midi :clock-follow?] true)
      (run! tick-at [0 300])
      (is (= 128.0 (bpm)) "following")
      (testing "the opened show's BPM gives way to a steady clock's within 250 ms, and then nothing is sent"
        (open!)
        (is (= 120.0 (bpm)))
        (run! tick-at [600 616])
        (is (= 128.0 (bpm)))
        (reset! sent 0)
        (run! tick-at [900 1200])
        (is (zero? @sent)))
      (testing "while the write is lost, at most one every 250 ms"
        (open!)
        (reset! lost? true)
        (run! tick-at (range 1500 2500 16))
        (is (= 4 @sent))
        (reset! lost? false))
      (testing "nothing is sent for a tempo the app doesn't follow"
        (doseq [[what change] [["Follow MIDI Clock off" #(assoc-in % [:config :midi :clock-follow?] false)]
                               ["Link sync on" #(update-in % [:backend :link] assoc :link-enabled? true :sync-enabled? true)]]]
          (tick-at 3000)
          (let [before (state/get-raw-state)]
            (state/swap-state! (comp change #(assoc-in % [:timing :bpm] 120.0)))
            (reset! sent 0)
            (run! tick-at [3300 3600])
            (is (= [0 120.0] [@sent (bpm)]) what)
            (state/swap-state! (constantly before))))))))

(def ^:private song-ms->ns 1000000)

(defn- clock-player
  [bpm]
  (let [!player (atom {:d midi-clock/initial-decoder :sent 0})
        tick-ms (/ 60000.0 bpm 24)
        event-handler events/event-handler]
    {:send! (fn [message ms] (swap! !player update :d midi-clock/step message (long (* ms song-ms->ns))))
     :play! (fn [from-ms to-ms]
              (with-redefs [midi-clock/decoder #(:d @!player)
                            timecode-hub/resolve-position (constantly {:state :stopped :source :mtc})
                            events/dispatch! event-handler]
                (doseq [ms (range from-ms to-ms 50)]
                  (swap! !player (fn [{:keys [d sent]}]
                                   (loop [d d n sent]
                                     (if (<= (* n tick-ms) ms)
                                       (recur (midi-clock/step d :timing-clock (long (* n tick-ms song-ms->ns))) (inc n))
                                       {:d d :sent n}))))
                  (show-clock/tick! (* ms song-ms->ns)))))}))

(defn- phase-error
  [beats ms bpm]
  (let [d (- (double beats) (* ms (/ bpm 60000.0)))]
    (- d (Math/rint d))))

(defn- run-beats
  [cell]
  (let [run (some #(when (= cell (:cell %)) %) (vals (:runs @show-time/!runtime)))]
    (+ (:accumulated-beats run) (:phase-offset run))))

(defn- follow! [on?] (state/swap-state! assoc-in [:config :midi :clock-follow?] on?))

(deftest a-followed-midi-clock-keeps-the-beat-test
  (let [bpm 127.95
        one-tick (- (* 50 (/ 128.0 60000.0)))
        error (fn [ms] (phase-error (show-time/global-beats) ms bpm))]
    (testing "after a Start, ten minutes at a tempo the BPM can't show: every beat on the song's, and a cue started later moves with it"
      (init! {[0 0] (cue :circle)})
      (follow! true)
      (let [{:keys [send! play!]} (clock-player bpm)]
        (send! :start 0)
        (play! 0 20000)
        (doseq [from (range 20000 600000 10000)]
          (when (= 300000 from) (trigger! 0 0))
          (play! from (+ from 10000))
          (is (< (Math/abs (error (+ from 9950))) 0.03) (str (+ from 9950) " ms"))
          (when (< 300000 from)
            (is (< (Math/abs (- (phase-error (run-beats (tg/ck 0 0)) (+ from 9950) bpm) (error (+ from 9950)) one-tick)) 0.001)
                (str "the cue, " (+ from 9950) " ms"))))
        (is (= 128.0 (get-in (state/get-raw-state) [:timing :bpm])) "within 0.1 of it")))
    (testing "with no Start, the beat the app had is the one it keeps, and Retrigger gives it another"
      (init! {})
      (let [{:keys [play!]} (clock-player bpm)
            _ (play! 0 5130)
            _ (follow! true)
            _ (play! 5130 5180)
            joined (error 5130)
            _ (play! 5180 200000)]
        (is (> (Math/abs joined) 0.05) "off the clock's own first tick")
        (is (< (Math/abs (- (error 199980) joined)) 0.03))
        (events/event-handler {:event/type :transport/retrigger})
        (play! 200000 200050)
        (let [again (error 200000)]
          (play! 200050 400000)
          (is (> (Math/abs (- again joined)) 0.05))
          (is (< (Math/abs (- (error 399950) again)) 0.03)))))
    (testing "not followed, nothing moves the beat"
      (doseq [[what change] [["the switch off" identity]
                             ["Link sync on" #(-> %
                                                  (assoc-in [:config :midi :clock-follow?] true)
                                                  (update-in [:backend :link] assoc :link-enabled? true :sync-enabled? true))]]]
        (init! {})
        (state/swap-state! change)
        (let [{:keys [send! play!]} (clock-player 100.0)]
          (send! :start 0)
          (play! 0 30000)
          (is (= [0.0 0.0] ((juxt :phase-offset :phase-offset-target) (:global @show-time/!runtime))) what))))))

(deftest a-cue-started-while-a-midi-start-is-gliding-lands-on-the-beat-test
  (doseq [after-ms [500 1000 2000 4000]]
    (init! {[0 0] (cue :circle)})
    (follow! true)
    (let [{:keys [send! play!]} (clock-player 120.0)
          start-ms 10250
          cue-ms (+ start-ms after-ms)
          end-ms (+ cue-ms 40000)
          one-tick -0.1]
      (play! 0 start-ms)
      (send! :start start-ms)
      (play! start-ms cue-ms)
      (trigger! 0 0)
      (play! cue-ms end-ms)
      (is (< 0.4 (Math/abs (phase-error (show-time/global-beats) (- end-ms 50) 120.0))) "the Start was off the app's beat")
      (let [apart (- (run-beats (tg/ck 0 0)) (show-time/global-beats) one-tick)]
        (is (< (Math/abs (- apart (Math/rint apart))) 0.01) (str after-ms " ms after the Start: " apart))))))

(deftest only-retrigger-moves-a-joined-clocks-beat-test
  (doseq [[what event moved?] [["Stop" {:event/type :transport/stop} false]
                               ["BLACKOUT" {:event/type :vibe/press :role :blackout} false]
                               ["E-STOP" {:event/type :vibe/estop-on} false]
                               ["Retrigger" {:event/type :transport/retrigger} true]]]
    (testing what
      (init! {})
      (follow! true)
      (let [{:keys [play!]} (clock-player 120.0)
            error #(Math/abs (phase-error (show-time/global-beats) % 120.0))]
        (play! 0 10180)
        (is (< (error 10150) 0.01) "joined on the beat")
        (events/event-handler event)
        (play! 10180 10230)
        (is (< (show-time/global-beats) 0.5) "its press restarts the global clock")
        (is (> (error 10180) 0.2) "off the beat")
        (play! 10230 40000)
        (is (= moved? (> (error 39980) 0.03)) (str "30 s later: " (error 39980)))))))

(deftest one-state-and-input-read-per-tick-test
  (testing "a tick reads app state and the input store once, whatever the number of
            cues, zones and global effects"
    (init! {[0 0] (cue :circle)
            [1 0] (assoc (cue :square) :target :left)
            [2 0] (cue :triangle)})
    (state/swap-state! assoc-in [:chains :effect-chains (tg/fid 0 0)]
                           {:active? true
                            :items [{:id (random-uuid) :effect-id :rotation :enabled? true
                                     :params {:angle (sine 0.0 90.0 2.0)}}]})
    (run! #(trigger! % 0) [0 1 2])
    (let [me (Thread/currentThread)
          reads (atom {:app-state 0 :input-store 0})
          counted (fn [k f] (fn [& args]
                              (when (identical? me (Thread/currentThread))
                                (swap! reads update k inc))
                              (apply f args)))
          get-raw-state state/get-raw-state
          get-all-continuous-values store/get-all-continuous-values]
      (with-redefs [events/dispatch! (fn [_])]
        (show-clock/tick! 0)
        (with-redefs [state/get-raw-state (counted :app-state get-raw-state)
                      store/get-all-continuous-values (counted :input-store get-all-continuous-values)]
          (let [s (show-clock/tick! 16666667)]
            (is (= {:all 2 :left 1} (frequencies (mapcat (comp keys :zone-frames) (:cues s))))
                "3 cues on 2 zones, each zone frame through the global effects")
            (is (= {:app-state 1 :input-store 1} @reads))))))))

(defn- punch [lo hi] {:type :envelope :source :hit :min lo :max hi :attack 0.0 :release 1.0 :curve :linear :hold? false})

(defn- width [frame]
  (let [xs (map first (remove (fn [[_ _ r g b]] (= 0.0 r g b)) (frame/->vectors frame)))]
    (- (apply max xs) (apply min xs))))

(deftest render-context-carries-pulses-test
  (init! {[0 0] {:items [(preset :circle [:scale {:x-scale (punch 1.0 1.5) :y-scale 1.0}])]}})
  (state/swap-state! tg/with-fx [0 0]
                     {:active? true
                      :items [{:id (random-uuid) :effect-id :scale :enabled? true
                               :params {:x-scale (punch 1.0 1.2) :y-scale 1.0}}]})
  (trigger! 0 0)
  (let [seen (atom [])
        render frame-service/generate-frames-by-zone]
    (with-redefs [events/dispatch! (fn [_])
                  frame-service/generate-frames-by-zone (fn [chain ctx render-ctx]
                                                          (swap! seen conj [(:pulses ctx) (get-in render-ctx [:global-ctx :pulses])])
                                                          (render chain ctx render-ctx))]
      (let [rest-width (width (get-in (ticks! 2) [:cues 0 :zone-frames :all]))]
        (state/swap-state! assoc-in [:playback :pulses :hit] {:id 1 :held? true})
        (let [s (show-clock/tick! (* 2 16666667))
              [cue-pulses global-pulses] (peek @seen)]
          (is (= (show-time/pulse-view @show-time/!runtime) (:pulses s)) "the snapshot has the tick's view")
          (is (= 1 (get-in s [:pulses :hit :count])))
          (is (= [(:pulses s) (:pulses s)] [cue-pulses global-pulses])
              "the cue's own effects and the effects grid's see the same presses")
          (is (< (Math/abs (- (* 1.8 rest-width) (width (get-in s [:cues 0 :zone-frames :all])))) 1e-6)
              "both punch at the press: by half again for the cue's scale, a fifth more for the grid's")
          (let [later (show-clock/tick! (+ (* 2 16666667) 500000000))]
            (is (< (Math/abs (- rest-width (width (get-in later [:cues 0 :zone-frames :all])))) 1e-6)
                "and are back at rest a beat later")))))))

(deftest projector-effects-never-see-pulses-test
  (testing "calibration runs at the first cue's timing with the input values, and no presses"
    (init! {[0 0] (cue :circle)})
    (trigger! 0 0)
    (state/swap-state! assoc-in [:playback :pulses] {:hit {:id 3 :held? false} :vibe {:id 1} :cue {:id 1}})
    (with-redefs [events/dispatch! (fn [_])]
      (let [s (ticks! 2)]
        (is (= #{:hit :vibe :cue :any} (set (keys (:pulses s)))))
        (is (some? (:projector-ctx s)))
        (is (not (contains? (:projector-ctx s) :pulses)))))))

(defn- close? [a b] (< (Math/abs (- (double a) (double b))) (* 1e-9 (max 1.0 (Math/abs (double a))))))

(defn- with-faders
  [macro-map f]
  (state/init-state! (-> (domains/build-initial-state)
                         (starter/apply-starter-cue-chains)
                         (starter/apply-starter-vibes)
                         (starter/apply-starter-effects)
                         (assoc-in [:timing :bpm] 120.0)
                         (assoc-in [:config :input :macro-map] macro-map)
                         (persistent/begin-document)
                         (history/mark-clean)))
  (show-time/reset-runtime!)
  (store/clear-continuous-values!)
  (input-mapper/set-dispatch-fn! (fn [_]))
  (input-mapper/start-mapper!)
  (try
    (with-redefs [events/dispatch! (fn [_])]
      (trigger! 0 0)
      (f))
    (finally
      (learn/retire!)
      (input-mapper/stop-mapper!)
      (input-mapper/set-dispatch-fn! nil)
      (router/clear-handlers!)
      (store/clear-continuous-values!))))

(def ^:private !ticks (atom 0))

(defn- tick-faders
  []
  ((juxt points/snapshot-brightness :faders) (show-clock/tick! (* (swap! !ticks inc) 16666667))))

(defn- cc! [control v] (router/dispatch! (input-events/control-change :midi 0 control v)))

(defn- start-fader-learn!
  [slot]
  (events/event-handler {:event/type :input/start-learn :target-action {:type :macro :slot slot} :capture :continuous
                         :document-id (get-in (state/get-raw-state) [:project :document-id])}))

(defn- learn! [slot control]
  (start-fader-learn! slot)
  (let [{:keys [learn-id document-id]} (learn-attempt/active-learn (state/get-raw-state))]
    (events/event-handler {:event/type :input/learn-captured :learn-id learn-id :document-id document-id
                           :input-event (assoc (input-events/control-change :midi 0 control 0.5) :store-key [:midi 0 control])})))

(defn- macro-map [] (get-in (state/get-raw-state) [:config :input :macro-map]))

(deftest cleared-fader-leaves-the-master-full-test
  (with-faders {[:midi 0 7] :slider-1}
    (fn []
      (let [[full faders] (tick-faders)]
        (is (pos? full))
        (is (= {} faders) "the fader not moved yet: the Master at its default, full")
        (cc! 7 0.5)
        (is (close? (* 0.5 full) (first (tick-faders))))
        (cc! 7 0.0)
        (is (= [0.0 {:slider-1 0.0}] (tick-faders)) "at 0: dark")
        (events/event-handler {:event/type :vibe/clear-control :slot :slider-1})
        (is (= {} (macro-map)))
        (let [[b faders] (tick-faders)]
          (is (close? full b) "Cleared: the Master at its default, though the fader is still at 0")
          (is (= {} faders)))
        (cc! 7 0.0)
        (is (close? full (first (tick-faders))) "and the control moves nothing now")))))

(deftest relearned-fader-holds-its-default-until-it-moves-test
  (with-faders {[:midi 0 7] :slider-1}
    (fn []
      (let [[full] (tick-faders)]
        (cc! 7 0.0)
        (is (zero? (first (tick-faders))))
        (testing "learned again on CC 9, which hasn't moved: its default, not CC 7's 0"
          (learn! :slider-1 9)
          (is (= {[:midi 0 9] :slider-1} (macro-map)))
          (is (= [true {}] ((juxt #(close? full (first %)) second) (tick-faders)))))
        (testing "until CC 9 moves; CC 7 moves nothing"
          (cc! 9 0.5)
          (is (close? (* 0.5 full) (first (tick-faders))))
          (cc! 7 1.0)
          (is (= [true {:slider-1 0.5}] ((juxt #(close? (* 0.5 full) (first %)) second) (tick-faders)))))
        (testing "learned for real, the listener and the mapper both on the router: the slot is where the control was left, at once"
          (start-fader-learn! :slider-1)
          (cc! 11 0.1)
          (cc! 11 0.25)
          (is (loop [n 0]
                (cond
                  (= {[:midi 0 11] :slider-1} (macro-map)) true
                  (< n 200) (do (Thread/sleep 10) (recur (inc n)))
                  :else false)))
          (is (nil? (learn-attempt/active-learn (state/get-raw-state))))
          (is (close? (* 0.25 full) (first (tick-faders))) "no move needed after the learn"))))))

(deftest undone-learn-leaves-the-master-full-test
  (with-faders {}
    (fn []
      (let [[full] (tick-faders)]
        (learn! :slider-1 7)
        (is (= {[:midi 0 7] :slider-1} (macro-map)))
        (cc! 7 0.0)
        (is (zero? (first (tick-faders))))
        (events/event-handler {:event/type :edit/undo})
        (is (empty? (macro-map)) "the learn undone")
        (is (= [true {}] ((juxt #(close? full (first %)) second) (tick-faders)))
            "the Master at its default, though the fader is still at 0")
        (events/event-handler {:event/type :edit/redo})
        (is (= [0.0 {:slider-1 0.0}] (tick-faders)) "redone: it follows the fader again")))))

(deftest new-and-open-give-a-full-master-test
  (let [file "test-output/faders-open.zip"
        circle (get (starter/create-starter-cue-chains) [0 0])
        saved (fn [macro-map] (persistent/project-files (-> (persistent/default-show-state (domains/build-initial-state))
                                                              (tg/with-cue [0 0] circle)
                                                              (assoc-in [:config :input :macro-map] macro-map))))]
    (.mkdirs (io/file "test-output"))
    (try
      (with-faders {[:midi 0 7] :slider-1}
        (fn []
          (let [[full] (tick-faders)
                dark! (fn []
                        (state/swap-state! assoc-in [:config :input :macro-map] {[:midi 0 7] :slider-1})
                        (cc! 7 0.0)
                        (is (zero? (first (tick-faders)))))]
            (dark!)
            (testing "File > New: the default show's Master, full, though the store still holds the old fader at 0 (the starter's circle at [0 0], to measure it)"
              (events/event-handler {:event/type :file/new-project :force? true})
              (is (= {} (macro-map)))
              (is (zero? (store/get-continuous-value [:midi 0 7] nil)))
              (state/swap-state! tg/with-cue [0 0] circle)
              (trigger! 0 0)
              (is (= [true {}] ((juxt #(close? full (first %)) second) (tick-faders)))))
            (testing "File > Open of a project with no fader learned: full"
              (dark!)
              (is (:saved? (persistent/write-project! file (saved {}))))
              (events/event-handler {:event/type :file/open-result :file-path file})
              (is (= {} (macro-map)))
              (trigger! 0 0)
              (is (close? full (first (tick-faders)))))
            (testing "and one that learned the same control follows it at once: that fader is at 0"
              (is (:saved? (persistent/write-project! file (saved {[:midi 0 7] :slider-1}))))
              (events/event-handler {:event/type :file/open-result :file-path file})
              (trigger! 0 0)
              (is (= [0.0 {:slider-1 0.0}] (tick-faders)))))))
      (finally
        (io/delete-file file true)))))

(deftest watchdog-event-is-sent-once-per-interval-test
  (testing "a key held past :max-hold-secs (1 s here) on the show clock: a tick sends its release with
            auto-advance's reports, on their memory, at most every 250 ms"
    (state/init-state! (-> (domains/build-initial-state)
                           (starter/apply-starter-cue-chains)
                           (starter/apply-starter-vibes)
                           (assoc-in [:timing :bpm] 120.0)
                           (assoc-in [:config :vibes :settings :hit-taps-tempo?] false)
                           (assoc-in [:config :vibes :settings :max-hold-secs] 1)))
    (show-time/reset-runtime!)
    (events/event-handler {:event/type :vibe/press :role :hit :input-time (- (System/currentTimeMillis) 61000)})
    (let [sent (atom [])
          release {:event/type :vibe/release :role :hit :reason :watchdog :pulse 1}
          vibe-reports #(filterv (comp #{"vibe"} namespace :event/type) @sent)]
      (with-redefs [events/dispatch! #(swap! sent conj %)]
        (show-clock/tick! 0)
        (show-clock/tick! 500000000)
        (is (empty? (vibe-reports)) "the press 500 ms old on the show clock: nothing")
        (show-clock/tick! 1000000000)
        (show-clock/tick! 1100000000)
        (is (= [release] (vibe-reports)) "1 s old, then 100 ms on: one")
        (show-clock/tick! 1300000000)
        (is (= [release release] (vibe-reports)) "300 ms after the first: again"))
      (testing "handled twice: let go of once, and the pad says why"
        (run! events/event-handler (vibe-reports))
        (is (nil? (get-in (state/get-raw-state) [:vibe-runtime :held :hit])))
        (is (= {:role :hit :why :stuck-key} (get-in (state/get-raw-state) [:vibe-runtime :problem]))))
      (testing "and then nothing is due"
        (reset! sent [])
        (with-redefs [events/dispatch! #(swap! sent conj %)]
          (show-clock/tick! 1400000000))
        (is (empty? (vibe-reports)))))))

(deftest a-while-held-cue-switches-off-at-the-limit-test
  (init! {[0 0] (cue :circle)})
  (state/swap-state! (fn [s] (-> s
                                 (assoc-in [:config :vibes :settings :max-hold-secs] 1)
                                 (assoc-in [:config :input :trigger-map]
                                           {{:source :osc :id "/push"} {:type :trigger-cue :target (tg/ck 0 0) :behavior :momentary}}))))
  (show-time/reset-runtime!)
  (let [press #(events/event-handler {:event/type :trigger/input :input-event (input-events/trigger :osc "/push" %)})
        playing? #(contains? (get-in (state/get-raw-state) [:playback :active-cues]) (tg/ck 0 0))]
    (show-clock/tick! 0)
    (press :pressed)
    (show-clock/tick! 500000000)
    (show-clock/tick! 1400000000)
    (is (playing?) "900 ms after the first tick that saw it")
    (show-clock/tick! 1500000000)
    (is (not (playing?)) "1 s after it: off, with no release")
    (is (= {:text "A1 was held for 1 s: switched off" :level :warning}
           (dissoc (get-in (state/get-raw-state) [:ui :notice]) :id)))
    (press :released)
    (is (not (playing?)))
    (press :pressed)
    (is (playing?) "the next press plays")
    (press :released)
    (is (not (playing?)))))

(deftest a-while-held-effect-outlives-the-limit-test
  (testing "ending a held Master or a dimming effect would make more light with nobody touching anything"
    (doseq [[what cell] [["the Master" (faders/master-cell)]
                         ["an Intensity" {:items [{:type :effect :effect-id :intensity :id (random-uuid) :enabled? true :params {:amount 0.2}}]}]]]
      (testing what
        (init! {[0 0] (cue :circle)})
        (state/swap-state! (fn [s] (-> s
                                       (tg/with-fx [0 3] (assoc cell :active? false))
                                       (assoc-in [:config :vibes :settings :max-hold-secs] 1)
                                       (assoc-in [:config :input :trigger-map]
                                                 {{:source :osc :id "/dim"} {:type :trigger-effect :target (tg/fk 0 3) :behavior :momentary}}))))
        (show-time/reset-runtime!)
        (let [press #(events/event-handler {:event/type :trigger/input :input-event (input-events/trigger :osc "/dim" %)})
              on? #(true? (:active? (tg/fx-at (state/get-raw-state) [0 3])))]
          (press :pressed)
          (doseq [s (range 5)] (show-clock/tick! (* s 1000000000)))
          (is (on?) "4 s on, past the 1 s limit")
          (press :released)
          (is (not (on?)) "its release still ends it"))))))

(defn- ticks-to!
  [from-ns b]
  (let [to-ns (long (* b 500000000))]
    (loop [ns (long from-ns)]
      (let [ns (min ns to-ns)
            s (show-clock/tick! ns)]
        (if (>= ns to-ns) [s to-ns] (recur (+ ns 100000000)))))))

(defn- drawn-keys [snapshot] (set (mapcat (comp keys :zone-frames) (:cues snapshot))))

(deftest zone-step-press-steps-at-the-next-tick-test
  (init! {[0 0] (assoc (cue :circle) :target-steps {:rows [:auto/left :auto/right] :steps [[:auto/left] [:auto/right]]
                                                    :rate 1.0 :offset 0.0 :step-on :zone-step :clock :cue :restart-on :own})})
  (trigger! 0 0)
  (with-redefs [events/dispatch! (fn [_])]
    (let [first-tick (show-clock/tick! 0)]
      (is (= {(tg/ck 0 0) 0} (:target-steps first-tick)) "no press yet: step 0")
      (events/event-handler {:event/type :zone-step/press :src :pad})
      (is (= {:id 1} (get-in (state/get-raw-state) [:playback :pulses :zone-step])) "the press is in app state")
      (let [next-tick (show-clock/tick! 16666667)]
        (is (= {(tg/ck 0 0) 1} (:target-steps next-tick)) "the next tick steps it")
        (is (= #{:auto/right} (drawn-keys next-tick)))
        (is (= 1 (get-in next-tick [:pulses :zone-step :count])) "the clock stamped it as any source")
        (is (= #{:refs :by-laser :groups-of :outputs} (set (keys (:routing next-tick)))) "the routing as made, nothing of a map")))))

(deftest target-steps-follow-the-clock-test
  (init! {[0 0] (assoc (cue :circle) :target-steps {:rows [:auto/left :auto/right]
                                                    :steps [[:auto/left] [] [:auto/right] [:auto/left :auto/right]]
                                                    :rate 2.0 :offset 0.0 :step-on :clock :clock :cue :restart-on :own})})
  (two-lasers!)
  (trigger! 0 0)
  (with-redefs [events/dispatch! (fn [_])]
    (let [first-tick (show-clock/tick! 0)
          [half n1] (ticks-to! 100000000 0.5)
          [one n2] (ticks-to! (+ n1 100000000) 1.0)
          [one-half n3] (ticks-to! (+ n2 100000000) 1.5)
          [two n4] (ticks-to! (+ n3 100000000) 2.0)]
      (testing "the snapshot has the cue's step, 2 a beat from the cue's start"
        (is (= {(tg/ck 0 0) 0} (:target-steps first-tick)))
        (is (= [1 2 3 4] (mapv #(get-in % [:target-steps (tg/ck 0 0)]) [half one one-half two]))
            "the step goes on: the playhead is step mod 4"))
      (testing "each step lights its own groups; a rest lights none"
        (is (= #{:auto/left} (drawn-keys first-tick)))
        (is (= #{} (drawn-keys half)) "step 1, a rest: nothing drawn")
        (is (= #{:auto/right} (drawn-keys one)))
        (is (= #{[:auto/left :auto/right]} (drawn-keys one-half)) "Left and Right: one frame under both")
        (is (= #{:auto/left} (drawn-keys two)) "step 4 is step 0 again"))
      (testing "steps edited while they play show from the next tick"
        (events/event-handler {:event/type :step-grid/open :cue-key (tg/ck 0 0)})
        (events/event-handler {:event/type :step-grid/toggle :cue-key (tg/ck 0 0) :row :auto/right :step 0})
        (is (= #{[:auto/left :auto/right]} (drawn-keys (show-clock/tick! (+ n4 16666667)))))))))

(deftest new-show-rejects-old-chase-reports-test
  (let [c (tg/ck 2 0)
        follower {:editor-type :timeline
                  :tracks [{:id :t :type :track}]
                  :items [{:id :a :type :preset :preset-id :circle :track-id :t :enabled? true :effects []
                           :timeline/start 0.0 :timeline/duration 16.0}]
                  :timeline/chase :mtc :timeline/tc-start 3600.0 :timeline/tempo-bpm 120.0 :timeline/length 64.0}
        file "/no-such-folder/show.zip"
        sent (atom [])
        tick-at! (fn [ms seconds]
                   (reset! sent [])
                   (with-redefs [timecode-hub/resolve-position (constantly (if seconds
                                                           {:state :running :seconds seconds :fps 25}
                                                           {:state :stopped :seconds nil :fps nil}))
                                 events/dispatch! #(swap! sent conj %)]
                     (show-clock/tick! (* ms 1000000))))
        chases #(filterv (comp #{:show-clock/chase} :event/type) @sent)
        now #(state/get-raw-state)
        doc #(get-in (now) [:project :document-id])
        marker (fn [report] {:chasing? true :timeline? true :chase-id (:chase-id report)})
        unchanged-by? (fn [reports]
                        (every? (fn [report]
                                  (let [before (now)]
                                    (events/event-handler report)
                                    (identical? before (now))))
                                reports))]
    (init! {[2 0] follower})
    (state/swap-state! #(-> % persistent/begin-document (assoc-in [:project :current-file] file) history/mark-clean))
    (let [d1 (doc)
          saved (persistent/project-files (now))
          _ (tick-at! 0 3605.55)
          [on1 :as ons] (chases)]
      (is (= [d1 0 :none] ((juxt :document-id :source-version :expected-owner) on1)))
      (run! events/event-handler ons)
      (is (= (marker on1) (get-in (now) [:playback :active-cues c])) "the clock's own runtime confirms its On")
      (tick-at! 100 nil)
      (let [[off1] (chases)
            _ (tick-at! 200 3605.75)
            [on2] (chases)
            held [off1 on2]]
        (is (= [false [:chase (:chase-id on1)]] ((juxt :active? :expected-owner) off1)) "timecode stopped: its Off, held")
        (is (= [true [:chase (:chase-id on1)]] ((juxt :active? :expected-owner) on2)) "and came back: another episode's On, held")
        (testing "File > New: the old show's reports change nothing, and its starter cue at C, an ordinary one, isn't chased"
          (events/event-handler {:event/type :file/new-project :force? true})
          (is (not= d1 (doc)))
          (is (unchanged-by? held))
          (let [s (tick-at! 210 3605.77)]
            (is (= [[] nil] [(:cues s) (get (:positions s) c)]))
            (is (= [] (chases)))))
        (testing "File > Open of the same file, with the same cue at the same cell"
          (with-redefs [persistent/open-project (fn [path] (if (= file path) {:files saved} {:reason "it isn't there"}))]
            (events/event-handler (assoc (get-in (menu/handle {:event/type :file/open :state (now)})
                                                 [:fx/show-file-chooser :on-result])
                                         :file-path file)))
          (let [d3 (doc)]
            (is (= file (get-in (now) [:project :current-file])) "it opened")
            (is (not-any? #{d3} [nil d1]))
            (is (= (get-in saved ["content.edn" :chains :cue-chains (tg/sid c)]) (get-in (now) (tg/cue-path (now) c))))
            (is (unchanged-by? held) "even the old show's On for that cue changes nothing")
            (let [s (tick-at! 220 3605.79)
                  [on3 :as ons3] (chases)]
              (is (= [] (:cues s)) "a show opens stopped")
              (is (close? 11.58 (get (:positions s) c)) "its own episode, at the timecode")
              (is (= [d3 0 :none {:restart nil :allowed? true}]
                     ((juxt :document-id :source-version :expected-owner :start) on3))
                  "its own On, at once: 20 ms after the old show's, another report")
              (is (= d3 (first (:chase-id on3))))
              (run! events/event-handler ons3)
              (is (= (marker on3) (get-in (now) [:playback :active-cues c])))
              (is (true? (get-in (now) [:playback :playing?])))
              (is (= [c] (map :cell (:cues (tick-at! 240 3605.81))))))))))))

(defn- fader-cue
  []
  {:items [(preset :circle [:intensity {:amount {:type :macro :active? true :slot :slider-1
                                                 :min 0.0 :max 1.0 :default 1.0}}])]})

(defn- learned! [macro-map] (state/swap-state! assoc-in [:config :input :macro-map] macro-map))

(defn- counted-tick!
  [at-ns raw]
  (let [me (Thread/currentThread)
        calls (atom {:app-state 0 :input-store 0 :fader-values 0})
        counted (fn [k f] (fn [& args]
                            (when (identical? me (Thread/currentThread))
                              (swap! calls update k inc))
                            (apply f args)))
        get-raw-state state/get-raw-state
        fader-values faders/fader-values
        s (with-redefs [state/get-raw-state (counted :app-state get-raw-state)
                        store/get-all-continuous-values (counted :input-store (constantly raw))
                        faders/fader-values (counted :fader-values fader-values)]
            (show-clock/tick! at-ns))]
    [s @calls]))

(def ^:private once
  {:app-state 1 :input-store 1 :fader-values 1})

(deftest faders-share-the-ticks-input-test
  (init! {[0 0] (fader-cue)})
  (two-lasers!)
  (learned! {[:gamepad 0 :trigger-left] :slider-1})
  (trigger! 0 0)
  (with-redefs [timecode-hub/resolve-position (constantly {:state :stopped :source :mtc})
                events/dispatch! (fn [_])]
    (let [raw {[:gamepad 0 :trigger-left] 0.75}
          [ref ref-calls] (counted-tick! 0 {})
          full (points/snapshot-brightness ref)]
      (testing "the trigger not seen yet: the cue full"
        (is (pos? full))
        (is (= {} (:faders ref)))
        (is (= once ref-calls)))
      (testing "at 0.75, the meter and the cue have it in the same tick"
        (let [[s calls] (counted-tick! 16666667 raw)]
          (is (= {:slider-1 0.75} (:faders s)) "the meter")
          (is (close? (* 0.75 full) (points/snapshot-brightness s)) "the cue at 0.75 of full")
          (is (= {[:gamepad 0 :trigger-left] 0.75 [:macro :slider-1] 0.75} (get-in s [:projector-ctx :input-values]))
              "calibration has the control's own key and the fader's")
          (is (not (contains? (:projector-ctx s) :pulses)))
          (is (= once calls))))
      (testing "no cue playing: the same meter"
        (trigger! 0 0)
        (is (false? (get-in (state/get-raw-state) [:playback :playing?])))
        (let [[s calls] (counted-tick! 33333334 raw)]
          (is (= [[] nil] ((juxt :cues :projector-ctx) s)))
          (is (= {:slider-1 0.75} (:faders s)))
          (is (= once calls)))))))

(deftest starter-and-unseen-slot-use-their-own-defaults-test
  (with-faders {}
    (fn []
      (with-redefs [timecode-hub/resolve-position (constantly {:state :stopped :source :mtc})]
        (let [next-ns (let [n (atom -1)] #(* (swap! n inc) 16666667))
              stale {[:gamepad 0 :trigger-left] 0.75 [:macro :slider-1] 0.0}
              meter #(slider-meters/meter-text "Intensity" (get-in % [:faders :slider-1]) true)
              [ref] (counted-tick! (next-ns) {})
              full (points/snapshot-brightness ref)]
          (is (pos? full))
          (testing "a new show, nothing learned, the store with a stale slot at 0"
            (let [[s calls] (counted-tick! (next-ns) stale)]
              (is (close? full (points/snapshot-brightness s)) "the Master at its default: full")
              (is (= [{} "Intensity –"] [(:faders s) (meter s)]) "no fader value: –, not 100 %")
              (is (= once calls))))
          (testing "learned on a control the store hasn't seen: the Master full"
            (learned! {[:midi 0 7] :slider-1})
            (let [[s] (counted-tick! (next-ns) stale)]
              (is (close? full (points/snapshot-brightness s)))
              (is (= {} (:faders s)))))
          (testing "learned on the trigger, at 0: the meter at 0, the cue dark"
            (learned! {[:gamepad 0 :trigger-left] :slider-1})
            (let [[s calls] (counted-tick! (next-ns) {[:gamepad 0 :trigger-left] 0.0})]
              (is (= [{:slider-1 0.0} "Intensity 0 %"] [(:faders s) (meter s)]))
              (is (zero? (points/snapshot-brightness s)))
              (is (= once calls)))))))))

(deftest audition-reaches-only-the-edited-show-test
  (let [u1 #uuid "00000000-0000-0000-0000-0000000005b1"
        u2 #uuid "00000000-0000-0000-0000-0000000005b2"
        pass (fn [cue k preset-id]
               (model/apply-op cue {:op :add-take :track-id :t :take {:id k :span [0.0 4.0]
                                       :items [{:id (keyword (name preset-id)) :type :preset :preset-id preset-id :enabled? true
                                                :effects [] :timeline/start 0.0 :timeline/duration 4.0}]}}))
        show (-> one-clip-timeline (pass :k1 :square) (pass :k2 :triangle))
        frames (fn [s] (into {} (map (fn [{:keys [cell zone-frames]}] [cell zone-frames])) (:cues s)))
        k1 (shows/play-key u1)
        k2 (shows/play-key u2)]
    (init! {} {u1 show u2 show})
    (doseq [k [k1 k2]]
      (state/swap-state! update :playback cue-timing/activate-cue k (random-uuid) {:timeline? true :start-beat 0.0}))
    (state/swap-state! #(-> %
                            (assoc-in [:ui :dialogs :timeline-cue-editor] {:open? true :show-id u1})
                            (assoc-in [:ui :timeline-editor u1 :audition] {:t :k1})))
    (let [f (frames (ticks! 2))]
      (is (seq (get f k1)))
      (is (not= (get f k1) (get f k2)) "the edited show plays its audition, Take 1's square")
      (is (= 65 (count (get-in f [k1 :all]))) "the square")
      (is (not= 65 (count (get-in f [k2 :all]))) "the other, the main lane's triangle"))
    (state/swap-state! assoc-in [:ui :timeline-editor u2 :audition] {:t :k1})
    (testing "another show's audition plays only while the editor shows it"
      (let [f (frames (ticks! 2 50000000))]
        (is (not= (get f k1) (get f k2)))))
    (state/swap-state! assoc-in [:ui :dialogs :timeline-cue-editor :open?] false)
    (testing "editor closed: neither"
      (let [f (frames (ticks! 2 100000000))]
        (is (= (get f k1) (get f k2)))))))

(deftest tick-passes-wall-ms-and-faders-test
  (let [seen (atom nil)
        step show-time/step]
    (with-redefs [show-time/step (fn [rt state inputs now-ms] (reset! seen inputs) (step rt state inputs now-ms))]
      (let [before (System/currentTimeMillis)]
        (ticks! 2)
        (is (<= before (:wall-ms @seen) (System/currentTimeMillis)) "the wall clock, read with the tick's state")
        (is (= (:faders (faders/tick-inputs (store/get-all-continuous-values) (get-in (state/get-raw-state) [:config :input :macro-map])))
               (:faders @seen))
            "the tick's fader values")))))

(deftest blackout-darkens-while-recording-test
  (let [show-id #uuid "00000000-0000-4000-8000-0000000005e1"
        track #uuid "00000000-0000-4000-8000-0000000000a1"]
    (state/init-state! (-> (domains/build-initial-state)
                           (starter/apply-starter-cue-chains)
                           (starter/apply-starter-vibes)
                           (assoc-in [:timing :bpm] 120.0)
                           (assoc :projectors {:p {:name "P" :host "10.0.0.5" :enabled? true}})
                           (assoc-in [:chains :shows show-id]
                                     (model/normalize-timeline-cue
                                      (assoc one-clip-timeline :tracks [{:id :t :type :track} {:id track :type :track :record {:input #{:blackout}}}])))
                           (assoc-in [:ui :dialogs :timeline-cue-editor] {:open? true :show-id show-id})
                           (assoc-in [:recording :armed show-id] #{track})))
    (show-time/reset-runtime!)
    (events/event-handler {:event/type :timeline/play :show-id show-id})
    (ticks! 3)
    (events/event-handler {:event/type :recording/toggle})
    (let [lit (ticks! 3 (* 3 16666667))]
      (is (some? (get-in (state/get-raw-state) [:recording :session])) "recording")
      (is (seq (:cues lit)) "the show draws")
      (is (pos? (frame/n (#'me/projector-frame :p lit))) "and the laser is sent it")
      (events/event-handler {:event/type :vibe/press :role :blackout})
      (doseq [i (range 6)]
        (let [snapshot (show-clock/tick! (* (+ 6 i) 16666667))]
          (is (= [] (:cues snapshot)) "the tick after BLACKOUT and its inline stop draws nothing, and every tick until a start")
          (is (false? (:playing? snapshot)))
          (is (true? (get-in (state/get-raw-state) [:vibe-runtime :blackout?])))
          (is (empty? (#'me/projector-frame :p snapshot)) "so the laser is sent nothing")))
      (is (nil? (get-in (state/get-raw-state) [:recording :session :stop])) "the pass goes on")
      (is (some? (position [:show show-id])) "the show counts on undrawn")
      (events/event-handler {:event/type :vibe/press :role :blackout :input-time 50000})
      (is (empty? (:cues (ticks! 1 (* 12 16666667)))) "a second press: still dark")
      (events/event-handler {:event/type :transport/play})
      (is (seq (:cues (ticks! 2 (* 13 16666667)))) "Play, and it draws again"))))

(deftest blackout-latch-release-test
  (dark-latch/release! (dark-latch/generation))
  (let [g (dark-latch/engage!)]
    (try
      (testing "a tick of a state without the generation leaves the latch engaged"
        (ticks! 1)
        (is (dark-latch/engaged?)))
      (events/write-state! assoc-in [:vibe-runtime :latch-gen] g)
      (let [at-publish (atom nil)
            publish show-time/publish!]
        (with-redefs [show-time/publish! (fn [snapshot] (reset! at-publish (dark-latch/engaged?)) (publish snapshot))]
          (ticks! 1 16666667))
        (is (true? @at-publish) "engaged while the tick drawn from that state publishes")
        (is (false? (dark-latch/engaged?)) "released after it"))
      (testing "never during E-STOP"
        (let [g2 (dark-latch/engage!)]
          (events/write-state! update :vibe-runtime assoc :latch-gen g2 :estop? true)
          (ticks! 1 (* 2 16666667))
          (is (dark-latch/engaged?))
          (events/write-state! assoc-in [:vibe-runtime :estop?] false)
          (ticks! 1 (* 3 16666667))
          (is (not (dark-latch/engaged?)) "and released once it clears")))
      (testing "a newer generation (E-STOP, Stop streaming) stays engaged"
        (dark-latch/engage!)
        (ticks! 1 (* 4 16666667))
        (is (dark-latch/engaged?)))
      (finally
        (dark-latch/release! (dark-latch/generation))))))

(def ^:private live-fx #uuid "00000000-0000-0000-0000-0000000000e1")
(def ^:private live-item #uuid "00000000-0000-0000-0000-0000000000e2")
(def ^:private live-press #uuid "00000000-0000-0000-0000-0000000000e3")

(defn- live-cue
  []
  {:destination-zone {:zone-group-id :all}
   :items [{:id live-item :type :preset :preset-id :circle :enabled? true
            :effects [{:id live-fx :effect-id :rotation :enabled? true :params {:angle 0.0}}]}]})

(def ^:private live-turn
  {:event/type :chain/update-param :domain :cue-chains :entity-key (tg/cid 0 0) :effect-path [0 :effects 0]
   :owner-id live-item :effect-instance-id live-fx :param-key :angle :value 90.0
   :history/gesture-id live-press :interaction/type :drag})

(defn- cue-points [snapshot]
  (mapv frame/->vectors (mapcat (comp vals :zone-frames) (:cues snapshot))))

(defn- clock-xs [snapshot]
  (keep (fn [[x _ r g b]] (when (pos? (+ (double r) (double g) (double b))) (double x))) (mapcat identity (cue-points snapshot))))

(defn- clock-width [snapshot]
  (let [xs (clock-xs snapshot)] (- (apply max xs) (apply min xs))))

(deftest the-live-edit-is-sampled-test
  (let [show-id #uuid "00000000-0000-4000-8000-0000000005e9"
        clip #uuid "00000000-0000-4000-8000-0000000005c9"
        fx #uuid "00000000-0000-4000-8000-0000000005f9"
        press #uuid "00000000-0000-4000-8000-0000000005d9"]
    (state/init-state! (-> (domains/build-initial-state)
                           (assoc-in [:timing :bpm] 120.0)
                           (assoc-in [:chains :shows show-id]
                                     (model/normalize-timeline-cue
                                      {:editor-type :timeline :tracks [{:id :t :type :track}]
                                       :items [{:id clip :type :preset :preset-id :circle :track-id :t :enabled? true
                                                :timeline/start 0.0 :timeline/duration 16.0
                                                :effects [{:id fx :effect-id :scale :enabled? true
                                                           :params {:x-scale 1.0 :y-scale 1.0 :uniform? false}
                                                           :automation {:x-scale [[0.0 0.55]]}}]}]}))
                           (assoc-in [:ui :dialogs :timeline-cue-editor] {:open? true :show-id show-id})
                           (assoc-in [:recording :settings] {:count-in 0 :automation-arm? true})))
    (show-time/reset-runtime!)
    (live-edits/clear!)
    (try
      (with-redefs [timecode-hub/resolve-position (constantly {:state :stopped :source :mtc})]
        (events/event-handler {:event/type :timeline/play :show-id show-id})
        (ticks! 3)
        (events/event-handler {:event/type :recording/toggle})
        (ticks! 3 (* 3 16666667))
        (is (some? (:current (:recording @show-time/!runtime))) "Automation Arm alone: a pass is open")
        (events/event-handler {:event/type :history/begin-transaction :label "Canvas Edit" :source-id [:canvas :c1]
                               :history/gesture-id press})
        (let [still (show-clock/tick! (* 6 16666667) (System/currentTimeMillis))
              _ (live-edits/put! [:canvas :c1] [{:event/type :chain/update-param :domain :timeline-items :entity-key [:show show-id]
                                                 :effect-path [0 :effects 0] :owner-id clip :effect-instance-id fx
                                                 :param-key :x-scale :value 2.0 :history/gesture-id press
                                                 :interaction/type :drag}])
              touched (show-clock/tick! (* 7 16666667) (System/currentTimeMillis))
              rec (:recording @show-time/!runtime)]
          (is (= [[fx :x-scale]] (keys (get-in rec [:param :touches]))) "the drag's live edit opened a touch")
          (is (= [0.7] (map second (get-in rec [:param :runs [fx :x-scale] 0 :points]))) "and was sampled: 2.0 is 0.7 of -5..5")
          (is (< (Math/abs (- (* 4.0 (clock-width still)) (clock-width touched))) 1e-6)
              "the hand's 2.0 plays over the envelope's 0.5")
          (is (== 1.0 (get-in (state/get-raw-state) [:chains :shows show-id :items 0 :effects 0 :params :x-scale]))
              "app state still holds the old one")))
      (finally (live-edits/clear!)))))

(deftest the-render-sees-a-live-edit-test
  (init! {[0 0] (live-cue)})
  (trigger! 0 0)
  (events/event-handler {:event/type :history/begin-transaction :label "Canvas Edit" :source-id [:canvas :c1]
                         :history/gesture-id live-press})
  (live-edits/clear!)
  (try
    (with-redefs [timecode-hub/resolve-position (constantly {:state :stopped :source :mtc})]
      (let [_ (show-clock/tick! 0 1000)
            plain (cue-points (show-clock/tick! 16666667 1000))
            _ (live-edits/put! [:canvas :c1] [live-turn])
            wall (System/currentTimeMillis)
            snap (show-clock/tick! 16666667 wall)
            live (cue-points snap)]
        (is (seq plain))
        (is (not= plain live) "the next tick renders the live angle")
        (is (== 0.0 (get-in (state/get-raw-state) (tg/cue-path (state/get-raw-state) [0 0] :items 0 :effects 0 :params :angle)))
            "app state still holds the old one")
        (is (= (me/engine-inputs (state/get-raw-state) wall) (:engine-inputs snap))
            "the engines' inputs come from app state, not the live state")
        (testing "released: the tick renders app state's again"
          (live-edits/release! [:canvas :c1])
          (is (= plain (cue-points (show-clock/tick! 16666667 1000)))))))
    (finally (live-edits/clear!))))

(deftest live-state-is-computed-once-per-change-test
  (init! {[0 0] (live-cue)})
  (trigger! 0 0)
  (events/event-handler {:event/type :history/begin-transaction :label "Canvas Edit" :source-id [:canvas :c1]
                         :history/gesture-id live-press})
  (live-edits/clear!)
  (let [calls (atom 0)
        render-state live-edits/render-state]
    (try
      (with-redefs [timecode-hub/resolve-position (constantly {:state :stopped :source :mtc})
                    events/dispatch! (fn [_])
                    live-edits/render-state (fn [& args] (swap! calls inc) (apply render-state args))]
        (show-clock/tick! 0 1000)
        (is (= 0 @calls) "no entry: not called")
        (live-edits/put! [:canvas :c1] [live-turn])
        (show-clock/tick! 16666667 1000)
        (show-clock/tick! 33333334 1000)
        (is (= 1 @calls) "the same state and entries: computed once")
        (live-edits/put! [:canvas :c1] [(assoc live-turn :value 45.0)])
        (show-clock/tick! 50000001 1000)
        (is (= 2 @calls) "a new put: computed again"))
      (finally (live-edits/clear!)))))

(deftest the-engines-read-app-state-not-the-live-state-test
  (init! {[0 0] (live-cue)})
  (trigger! 0 0)
  (events/event-handler {:event/type :history/begin-transaction :label "Canvas Edit" :source-id [:canvas :c1]
                         :history/gesture-id live-press})
  (live-edits/clear!)
  (try
    (let [seen (atom nil)
          engine-inputs me/engine-inputs]
      (with-redefs [timecode-hub/resolve-position (constantly {:state :stopped :source :mtc})
                    me/engine-inputs (fn [s wall] (reset! seen s) (engine-inputs s wall))]
        (live-edits/put! [:canvas :c1] [live-turn
                                        (assoc live-turn :domain :projector-effects :entity-key :p1 :effect-path [0])])
        (show-clock/tick! 0 1000)
        (is (identical? (state/get-raw-state) @seen)
            "the tick's state as it is, whatever the store holds: calibration and safety zones never go live")))
    (finally (live-edits/clear!))))

(deftest a-failing-live-edit-is-reported-once-and-dropped-test
  (init! {[0 0] (live-cue)})
  (trigger! 0 0)
  (events/event-handler {:event/type :history/begin-transaction :label "Canvas Edit" :source-id [:canvas :c1]
                         :history/gesture-id live-press})
  (live-edits/clear!)
  (try
    (with-redefs [timecode-hub/resolve-position (constantly {:state :stopped :source :mtc})]
      (with-redefs [events/inner-pipeline (fn [_] (throw (ex-info "boom" {})))]
        (live-edits/put! [:canvas :c1] [live-turn])
        (show-clock/tick! 0 1000))
      (is (contains? (output-errors/snapshot) [:live-edit [:canvas :c1]]) "reported through output-errors, rate-limited there")
      (is (empty? (live-edits/entries)) "and dropped")
      (testing "the source applies again: recovered"
        (live-edits/put! [:canvas :c1] [live-turn])
        (show-clock/tick! 16666667 1000)
        (is (not (contains? (output-errors/snapshot) [:live-edit [:canvas :c1]])))))
    (finally (live-edits/clear!))))

(deftest each-source-reaches-the-chase-test
  (testing "the show clock hands the hub every source's decoder: the one Settings picks drives"
    (let [running (fn [seconds] {:synced? true :heard-ns 0 :anchor-ns 0 :anchor-seconds seconds :fps 25 :direction :forward})]
      (with-redefs [mtc/decoder (constantly (running 10.0))
                    ltc/decoder (constantly (assoc (running 50.0) :level :ok))]
        (doseq [[source text level] [[:mtc "00:00:10:00" nil] [:ltc "00:00:50:00" :ok]]]
          (state/swap-state! assoc-in [:config :timecode :source] source)
          (ticks! 2)
          (is (= [source text level] ((juxt :source :text :level) (get-in (state/get-raw-state) [:backend :timecode])))
              (name source)))))))

(deftest sources-are-read-at-the-ticks-time-test
  (testing "the tick's now-ns, not the wall's nanoTime, is when the hub and the clock read their decoders"
    (let [t (* 5 1000000000)
          heard {:synced? true :heard-ns t :anchor-ns t :anchor-seconds 10.0 :fps 25 :direction :forward}
          clocks (vec (for [i (range 25)] (+ (- t 500000000) (* i 20833333))))]
      (with-redefs [mtc/decoder (constantly heard)
                    midi-clock/decoder (constantly (assoc midi-clock/initial-decoder :clocks clocks))]
        (state/swap-state! assoc-in [:config :timecode :source] :mtc)
        (show-clock/tick! (+ t 40000000))
        (show-clock/tick! (+ t 56666667)))
      (is (= :running (get-in (state/get-raw-state) [:backend :timecode :state])))
      (is (= :running (get-in (state/get-raw-state) [:backend :input :midi :clock :state]))))))

(deftest a-gap-while-streaming-turns-estop-on-test
  (let [streaming (assoc-in (domains/build-initial-state) [:backend :streaming :running?] true)
        dark (assoc-in streaming [:vibe-runtime :estop?] true)
        idle (assoc-in streaming [:backend :streaming :running?] false)
        before {:nano-ns 0 :wall-ms 0}
        asleep {:nano-ns 16000000 :wall-ms 192000}
        next-one {:nano-ns 32000000 :wall-ms 192016}]
    (testing "no gap: a tick"
      (is (= {:tick? true} (show-clock/plan-iteration before {:nano-ns 16000000 :wall-ms 16} streaming)))
      (is (= {:tick? true} (show-clock/plan-iteration nil before streaming)) "the first iteration"))
    (testing "a gap while streaming: E-STOP on, the gap by the clock that saw it, and no tick"
      (is (= {:tick? false :waiting? true :dispatch {:event/type :vibe/estop-on :reason :wake :gap-ms 192000}}
             (show-clock/plan-iteration before asleep streaming)))
      (is (= {:event/type :vibe/estop-on :reason :wake :gap-ms 6000}
             (:dispatch (show-clock/plan-iteration before {:nano-ns 6000000000 :wall-ms 6000} streaming)))))
    (testing "waiting with E-STOP still off: no tick, and no second dispatch"
      (is (= {:tick? false :waiting? true} (show-clock/plan-iteration (assoc asleep :waiting? true) next-one streaming))))
    (testing "waiting ends once E-STOP is in state, or streaming is off"
      (is (= {:tick? true} (show-clock/plan-iteration (assoc asleep :waiting? true) next-one dark)))
      (is (= {:tick? true} (show-clock/plan-iteration (assoc asleep :waiting? true) next-one idle))))
    (testing "a gap with Stream off, or with E-STOP already on: a tick, nothing dispatched"
      (is (= {:tick? true} (show-clock/plan-iteration before asleep idle)))
      (is (= {:tick? true} (show-clock/plan-iteration before asleep dark))))
    (testing "the dispatch, handled, puts E-STOP in state, which ends the wait"
      (state/init-state! streaming)
      (events/event-handler (:dispatch (show-clock/plan-iteration before asleep streaming)))
      (is (true? (get-in (state/get-raw-state) [:vibe-runtime :estop?])))
      (is (= {:tick? true} (show-clock/plan-iteration (assoc asleep :waiting? true) next-one (state/get-raw-state)))))))

(deftest tick-carries-each-cues-step-test
  (init! {[0 0] (assoc (cue :circle) :target-steps {:rows [:auto/left :auto/right] :steps [[:auto/left] [:auto/right] [] []]
                                                    :rate 2.0 :offset 0.0 :step-on :clock :clock :cue :restart-on :own})
          [1 0] (cue :square)})
  (is (nil? (:target-steps (show-clock/tick! 0))) "nothing playing: no steps, and no key (nothing new a tick)")
  (trigger! 0 0)
  (trigger! 1 0)
  (is (= {(tg/ck 0 0) 0} (:target-steps (show-clock/tick! 16666667))) "the stepping cue's step by its cell; the other has none")
  (show-clock/tick! 516666667)
  (let [s (show-clock/tick! 1016666667)
        frames (some #(when (= (tg/ck 0 0) (:cell %)) (:zone-frames %)) (:cues s))]
    (is (= {(tg/ck 0 0) 4} (:target-steps s)) "a second at 120 BPM is 2 beats: step 4, unwrapped")
    (is (= [:auto/left] (keys frames)) "step 4 of 4 plays step 0's Left"))
  (let [s (show-clock/tick! 1516666667)]
    (is (= {(tg/ck 0 0) 6} (:target-steps s)) "a rest has its step too")
    (is (= {} (some #(when (= (tg/ck 0 0) (:cell %)) (:zone-frames %)) (:cues s))) "and draws nothing")))
