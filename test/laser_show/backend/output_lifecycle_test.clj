(ns laser-show.backend.output-lifecycle-test
  "Multi-engine streaming started and stopped through the event pipeline, with
   projectors pointed at the fake DAC. The engines live in the output runtime
   (backend/output_runtime.clj); these tests replay the races of probes p4-p7
   and check its invariants."
  (:require [clojure.string :as str]
            [clojure.test :refer [deftest is testing use-fixtures]]
            [idn-mock.receiver :as dac]
            [laser-show.animation.effects :as effects]
            [laser-show.animation.effects.points]
            [laser-show.animation.fit-guard :as fit-guard]
            [laser-show.animation.frame :as frame]
            [laser-show.animation.show-time :as show-time]
            [laser-show.animation.types :as t]
            [laser-show.app :as app]
            [laser-show.backend.multi-engine :as me]
            [laser-show.backend.output-errors :as output-errors]
            [laser-show.backend.output-runtime :as output-runtime]
            [laser-show.backend.streaming-engine :as se]
            [laser-show.test-support.devices-kit :as devices-kit]
            [laser-show.test-support.engines :as test-engines]
            [laser-show.test-support.fake-dac :as fake-dac]
            [laser-show.events.core :as events]
            [laser-show.events.handlers.timing :as timing]
            [laser-show.idn.driver :as idn-driver]
            [laser-show.idn.hello :as hello]
            [laser-show.output.driver :as driver]
            [laser-show.output.lsps-receiver :as rx]
            [laser-show.output.recording-driver :as rd]
            [laser-show.services.show-clock :as show-clock]
            [laser-show.state.core :as state]
            [laser-show.state.domains :as domains]
            [laser-show.test-support.grid :as tg]
            [laser-show.views.components.load-warning :as load-warning])
  (:import [java.net DatagramPacket InetAddress UnknownHostException URL URLClassLoader]))

(def ^:dynamic *dac* nil)
(def ^:dynamic *started* nil)

(def ^:private lifecycle-broken-on-purpose (atom #{}))

(defn- with-fake-dac
  [f]
  (fake-dac/with-checked-dac lifecycle-broken-on-purpose
    (fn [fake] (binding [*dac* fake] (f)))))

(defn- stopping-every-engine
  [f]
  (let [started (atom [])
        start! se/start!]
    (output-runtime/open!)
    (output-errors/clear!)
    (try
      (with-redefs [se/start! (fn
                                ([engine] (swap! started conj engine) (start! engine))
                                ([engine open-after-ms] (swap! started conj engine) (start! engine open-after-ms)))]
        (binding [*started* started]
          (f)))
      (finally
        (output-runtime/drain! 2000)
        (run! test-engines/stop! @started)
        (output-runtime/open!)
        (output-errors/clear!)
        (show-time/reset-runtime!)))))

(use-fixtures :each with-fake-dac stopping-every-engine)

(defn- projector
  ([service-id enabled?] (projector service-id enabled? (:port *dac*)))
  ([service-id enabled? port]
   {:name (str "Fake " service-id) :host "127.0.0.1" :port port
    :service-id service-id :enabled? enabled? :output-config {:color-bit-depth 8 :xy-bit-depth 16}
    :safety {:limit [-1.0 -1.0 1.0 1.0] :blocked []}}))

(defn- init-with-projectors! [projectors]
  (state/init-state! (assoc (domains/build-initial-state) :projectors projectors)))

(defn- dispatch! [event]
  (events/event-handler event))

(defn- senders-lately []
  (dac/senders *dac* :since-ns (dac/ms-ago 150)))

(defn- wait-for-senders! [n]
  (dac/wait-for! #(= n (count (senders-lately))) 3000))

(defn- settled?
  []
  (not (:pending? (output-runtime/status))))

(defn- wait-settled! []
  (dac/wait-for! settled? 3000))

(defn- every-sender-closed?
  []
  (= (dac/senders *dac*) (dac/closed-senders *dac*)))

(defn- stop-streaming!
  []
  (dispatch! {:event/type :idn/stop-multi-streaming})
  (and (dac/wait-for! #(empty? (output-runtime/registry)) 3000)
       (dac/wait-for! every-sender-closed? 1000)))

(defn- slowed-start!
  [ms entered]
  (let [start! se/start!]
    (fn [engine open-after-ms]
      (deliver entered true)
      (Thread/sleep (long ms))
      (start! engine open-after-ms))))

(deftest start-streams-every-enabled-projector-test
  (init-with-projectors! {:a (projector 1 true) :b (projector 2 true) :c (projector 3 false)})
  (dispatch! {:event/type :idn/start-multi-streaming})
  (is (wait-for-senders! 2) "one sender per enabled projector")
  (is (= #{1 2} (set (map :channel-id (dac/frames *dac* :since-ns (dac/ms-ago 150)))))
      "the disabled projector's channel stays silent")
  (is (stop-streaming!)))

(deftest stop-closes-every-engine-test
  (init-with-projectors! {:a (projector 1 true) :b (projector 2 true)})
  (dispatch! {:event/type :idn/start-multi-streaming})
  (is (wait-for-senders! 2))
  (is (stop-streaming!) "every engine ends with a channel close then an RT close")
  (is (dac/quiet? *dac* 300) "nothing arrives after Stop")
  (is (empty? (output-runtime/registry))))

(deftest two-services-two-channels-test
  (init-with-projectors! {:a (projector 1 true) :b (projector 2 true)})
  (dispatch! {:event/type :idn/start-multi-streaming})
  (is (wait-for-senders! 2))
  (let [by-port (group-by :port (dac/frames *dac*))]
    (is (= 2 (count by-port)) "two source ports")
    (is (= #{#{1} #{2}} (set (map (fn [[_ fs]] (set (map :channel-id fs))) by-port)))
        "each sender keeps to one channel, 1 or 2")
    (doseq [[_ fs] by-port
            :let [configs (filter :has-config? fs)]]
      (is (seq configs))
      (is (every? #(= (:channel-id %) (:service-id %)) configs)
          "the config names the projector's service on its channel")))
  (is (stop-streaming!)))

(deftest double-start-gives-one-sender-per-projector-test
  (init-with-projectors! {:a (projector 1 true)})
  (dispatch! {:event/type :idn/start-multi-streaming})
  (dispatch! {:event/type :idn/start-multi-streaming})
  (is (wait-for-senders! 1))
  (is (wait-settled!))
  (is (= 1 (count @*started*)) "the second sync finds nothing to change")
  (is (= 1 (count (senders-lately))))
  (is (stop-streaming!))
  (is (dac/quiet? *dac* 300)))

(deftest stop-during-start-leaves-nothing-streaming-test
  (init-with-projectors! {:a (projector 1 true)})
  (let [entered (promise)
        go (promise)
        start! se/start!]
    (with-redefs [se/start! (fn [engine open-after-ms]
                              (deliver entered true)
                              (deref go 3000 nil)
                              (start! engine open-after-ms))]
      (dispatch! {:event/type :idn/start-multi-streaming})
      (is (deref entered 3000 false) "the start is under way")
      (is (dac/wait-for! #(not= :checking (get-in (state/get-raw-state) [:rig-ui :reach :a :state])) 3000)
          "the address check's result is in, so its write can't land on Stop's")
      (dispatch! {:event/type :idn/stop-multi-streaming})
      (is (events/flush!) "Stop is handled before the registry is read")
      (deliver go true)
      (is (dac/wait-for! #(empty? (output-runtime/registry)) 3000))))
  (is (dac/wait-for! every-sender-closed? 1000) "the engine that started got its close pair")
  (is (dac/quiet? *dac* 300) "nothing streams after Stop")
  (is (false? (get-in (state/get-raw-state) [:backend :streaming :running?]))
      "the button offers Stream, and nothing streams"))

(deftest start-during-stop-gives-one-engine-set-test
  (init-with-projectors! {:a (projector 1 true) :b (projector 2 true)})
  (dispatch! {:event/type :idn/start-multi-streaming})
  (is (wait-for-senders! 2))
  (let [first-ports (dac/senders *dac*)
        entered (promise)
        stop-all! se/stop-all!]
    (with-redefs [se/stop-all! (fn [engines]
                                 (deliver entered true)
                                 (Thread/sleep 150)
                                 (stop-all! engines))]
      (dispatch! {:event/type :idn/stop-multi-streaming})
      (is (deref entered 3000 false) "the stop is under way")
      (dispatch! {:event/type :idn/start-multi-streaming})
      (is (wait-settled!)))
    (is (dac/wait-for! #(= 2 (count (remove first-ports (senders-lately)))) 3000)
        "a new set streams, not the first set's close pairs")
    (is (dac/wait-for! #(= first-ports (dac/closed-senders *dac*)) 1000) "the first set was closed")
    (is (dac/wait-for! #(empty? (filter first-ports (senders-lately))) 1000)
        "and stays closed once its close pairs are older than the window")
    (is (= 4 (count @*started*)) "then one new engine per projector")
    (is (= #{:a :b} (set (keys (output-runtime/registry))))))
  (is (stop-streaming!)))

(deftest quick-enables-start-each-projector-once-test
  (init-with-projectors! {:a (projector 1 true) :b (projector 2 false) :c (projector 3 false)})
  (dispatch! {:event/type :idn/start-multi-streaming})
  (is (wait-for-senders! 1))
  (with-redefs [se/start! (slowed-start! 100 (promise))]
    (dispatch! {:event/type :projectors/set-enabled :projector-id :b :enabled? true})
    (dispatch! {:event/type :projectors/set-enabled :projector-id :c :enabled? true})
    (is (wait-settled!)))
  (is (wait-for-senders! 3))
  (let [per-channel (->> (dac/frames *dac* :since-ns (dac/ms-ago 150))
                         (group-by :channel-id)
                         (map (fn [[ch fs]] [ch (count (set (map :port fs)))]))
                         (into (sorted-map)))]
    (is (= {1 1 2 1 3 1} per-channel) "one sender per channel"))
  (is (= 3 (count @*started*)) "one engine each for A, B and C")
  (is (stop-streaming!))
  (is (dac/quiet? *dac* 300)))

(deftest concurrent-event-cannot-lose-engines-test
  (init-with-projectors! {:a (projector 1 true)})
  (let [handle timing/handle
        snapshot-taken (promise)]
    (with-redefs [timing/handle (fn [event]
                                  (deliver snapshot-taken true)
                                  (Thread/sleep 300)
                                  (handle event))]
      (let [other (future (dispatch! {:event/type :timing/set-bpm :bpm 128.0}))]
        (is (deref snapshot-taken 3000 false))
        (dispatch! {:event/type :idn/start-multi-streaming})
        (is (wait-for-senders! 1))
        @other)))
  (is (= 1 (count (output-runtime/registry))) "the registry still holds the engine")
  (is (empty? (devices-kit/live-objects)) "app state never holds a thread, socket or engine")
  (is (stop-streaming!) "Stop still reaches it")
  (is (dac/quiet? *dac* 300)))

(deftest host-edit-restarts-the-engine-test
  (let [other (dac/start!)]
    (try
      (init-with-projectors! {:a (projector 1 true) :b (projector 2 true)})
      (dispatch! {:event/type :idn/start-multi-streaming})
      (is (wait-for-senders! 2))
      (let [[a-port] (map :port (filter #(= 1 (:channel-id %))
                                        (dac/frames *dac* :since-ns (dac/ms-ago 150))))
            b-ports (set (map :port (filter #(= 2 (:channel-id %)) (dac/frames *dac*))))]
        (testing "a port edit closes the old engine and starts one at the new address"
          (dispatch! {:event/type :projectors/update-settings :projector-id :a
                      :updates {:port (:port other)}})
          (is (dac/wait-for! #(contains? (dac/closed-senders *dac*) a-port) 3000)
              "close pair to the old address")
          (is (dac/wait-for! #(seq (dac/senders other :since-ns (dac/ms-ago 150))) 3000)
              "the new engine streams to the new address"))
        (testing "a host edit does the same"
          (let [before (count @*started*)
                old-ports (dac/senders other)]
            (dispatch! {:event/type :projectors/update-settings :projector-id :a
                        :updates {:host "localhost"}})
            (is (wait-settled!))
            (is (= (inc before) (count @*started*)))
            (is (dac/wait-for! #(every? (dac/closed-senders other) old-ports) 3000)
                "the engine for the old host was closed")))
        (is (dac/wait-for! #(= b-ports (senders-lately)) 1000)
            "the other projector kept its engine")
        (is (= 1 (count (dac/closed-senders *dac*))) "only A's first engine was closed here"))
      (is (stop-streaming!))
      (is (empty? (dac/violations other :commands fake-dac/app-and-check-commands)) "the new address got a valid stream too")
      (finally
        (dac/stop! other)))))

(deftest zone-group-edit-restarts-nothing-test
  (init-with-projectors! {:a (projector 1 true) :b (projector 2 true)})
  (state/swap-state! assoc-in [:zone-groups :left] {:id :left :name "Left"})
  (dispatch! {:event/type :idn/start-multi-streaming})
  (is (wait-for-senders! 2))
  (let [ports (senders-lately)]
    (dispatch! {:event/type :projectors/toggle-zone-group :projector-id :a :zone-group-id :left})
    (dispatch! {:event/type :projectors/update-settings :projector-id :a :updates {:name "Renamed"}})
    (testing "nor do the fit guard, the safety limit or the rig's order"
      (dispatch! {:event/type :projectors/set-fit :projector-id :a :key :min-fps :value 30})
      (dispatch! {:event/type :projectors/set-safety-coordinate :projector-id :a :path [:limit 0] :value -0.5})
      (dispatch! {:event/type :rig/move-projector :projector-id :a :target :b :side :before}))
    (is (= [:left] (get-in (state/get-raw-state) [:projectors :a :zone-groups])))
    (is (= 30 (get-in (state/get-raw-state) [:projectors :a :fit :min-fps])))
    (is (= [:a :b] (get-in (state/get-raw-state) [:rig :order])) "Renamed came after Fake 2 by name; moved back first")
    (is (wait-settled!))
    (is (= 2 (count @*started*)) "no engine was started")
    (is (= #{} (dac/closed-senders *dac*)) "and none was closed")
    (is (= ports (senders-lately))))
  (is (stop-streaming!)))

(defn- unresolvable
  [host]
  (let [resolve! @#'idn-driver/target-address!]
    (fn [engine]
      (if (= host (:target-host engine))
        (throw (UnknownHostException. (str host ": nodename nor servname provided")))
        (resolve! engine)))))

(deftest failed-start-is-closed-and-reported-test
  (init-with-projectors! {:a (projector 1 true) :b (projector 2 true)})
  (let [start! se/start!]
    (with-redefs [se/start! (fn [engine open-after-ms]
                              (if (= :b (:id engine))
                                (throw (ex-info "No buffer space available" {}))
                                (start! engine open-after-ms)))]
      (dispatch! {:event/type :idn/start-multi-streaming})
      (is (wait-for-senders! 1))
      (is (wait-settled!))))
  (is (= #{:a} (set (keys (output-runtime/registry)))) "the failed engine isn't kept")
  (is (= {:state :error :error "No buffer space available"}
         (get-in (output-runtime/status) [:projectors :b])))
  (is (= #{1} (set (map :channel-id (dac/frames *dac* :since-ns (dac/ms-ago 150))))))
  (is (stop-streaming!)))

(deftest status-reports-engines-and-errors-test
  (init-with-projectors! {:a (projector 1 true)
                          :b (assoc (projector 2 true) :host "unresolvable.test")
                          :c (projector 3 false)})
  (let [status #(get-in (state/get-raw-state) [:backend :streaming :status])]
    (with-redefs-fn {#'idn-driver/target-address! (unresolvable "unresolvable.test")}
      (fn []
        (dispatch! {:event/type :idn/start-multi-streaming})
        (is (dac/wait-for! #(and (= :streaming (get-in (status) [:projectors :a :state]))
                                 (= :error (get-in (status) [:projectors :b :state])))
                           3000)
            (pr-str (status)))
        (let [s (status)]
          (is (= 2 (:engines s)))
          (is (= 2 (:wanted s)))
          (is (false? (:pending? s)))
          (is (pos? (get-in s [:projectors :a :fps])))
          (is (re-find #"UnknownHostException: unresolvable.test"
                       (get-in s [:projectors :b :error])))
          (is (not (contains? (:projectors s) :c)) "disabled projectors aren't listed"))
        (is (empty? (devices-kit/live-objects)))
        (dispatch! {:event/type :idn/stop-multi-streaming})
        (is (dac/wait-for! #(nil? (status)) 3000)
            "once the registry is empty the status says stopped")))))

(deftest a-broadcast-host-in-the-rig-is-dark-and-says-why-test
  (testing "a rig that came with one, as a file or a paste brings it: that laser sends nothing and says why, the
            other streams, and a host of its own puts it right"
    (init-with-projectors! {:a (projector 1 true) :b (assoc (projector 2 true) :host "255.255.255.255")})
    (let [streamed-to (atom #{})
          send! hello/send-packet-to
          status #(get-in (output-runtime/status) [:projectors %])]
      (with-redefs [hello/send-packet-to (fn [socket ^DatagramPacket packet ^InetAddress address port]
                                           (when (<= 0x40 (aget (.getData packet) 0))
                                             (swap! streamed-to conj (.getHostAddress address)))
                                           (when (.isLoopbackAddress address)
                                             (send! socket packet address port)))]
        (dispatch! {:event/type :idn/start-multi-streaming})
        (is (dac/wait-for! #(and (= :streaming (:state (status :a))) (= :error (:state (status :b)))) 3000)
            (pr-str (output-runtime/status)))
        (is (= {:state :error :error "Won't send to 255.255.255.255: a broadcast address"} (status :b)))
        (is (= #{1} (set (map :channel-id (dac/frames *dac*)))))
        (dispatch! {:event/type :projectors/update-settings :projector-id :b :updates {:host "127.0.0.1"}})
        (is (dac/wait-for! #(= :streaming (:state (status :b))) 3000) (pr-str (status :b)))
        (is (stop-streaming!))
        (is (= #{"127.0.0.1"} @streamed-to)
            "Stream on's address check asks it as a scan does, and no more")))))

(deftest status-is-published-only-when-it-changes-test
  (testing "publish-status! sends :output/status only when the status differs from what app state holds"
    (init-with-projectors! {})
    (let [sent (atom [])
          current (atom {:engines 1 :wanted 1 :pending? false :projectors {:a {:state :starting}}})
          runtime @#'output-runtime/!runtime]
      (with-redefs [output-runtime/status (fn [] @current)]
        (swap! runtime assoc :dispatch #(swap! sent conj %))
        (#'output-runtime/publish-status!)
        (is (= [@current] (mapv :status @sent)))
        (events/write-state! assoc-in output-runtime/status-path @current)
        (#'output-runtime/publish-status!)
        (is (= 1 (count @sent)) "what app state already holds isn't sent again")
        (swap! current assoc-in [:projectors :a] {:state :streaming :fps 60.0})
        (#'output-runtime/publish-status!)
        (is (= [:output/status :output/status] (mapv :event/type @sent)))
        (is (= @current (:status (peek @sent))) "a change is")))))

(deftest status-shows-the-fps-the-projector-draws-test
  (init-with-projectors! {:a (assoc (projector 1 true) :scan-rate 25000)})
  (let [status #(get-in (state/get-raw-state) [:backend :streaming :status :projectors :a])
        lit (frame/from-vectors (for [i (range 1000)] [(- (/ (double i) 1000) 0.5) 0.0 1.0 1.0 1.0]))]
    (with-redefs-fn {#'me/projector-frame (constantly lit)}
      (fn []
        (dispatch! {:event/type :idn/start-multi-streaming})
        (is (dac/wait-for! #(:scan-limited? (status)) 3000) (pr-str (status)))
        (let [{:keys [state fps]} (status)]
          (is (= :streaming state))
          (is (< 24.0 fps 26.0) "1 001 samples at 25 000 pts/s: 25 fps"))
        (is (stop-streaming!))))))

(deftest status-carries-each-lasers-load-test
  (testing "each laser's load, rounded, and whether it is low"
    (init-with-projectors! {:a (assoc (projector 1 true) :scan-rate 25000)
                            :b (assoc (projector 2 true) :scan-rate 25000)})
    (let [status #(get-in (state/get-raw-state) [:backend :streaming :status :projectors %])
          heavy (frame/from-vectors (for [i (range 3000)] [(* 0.5 (Math/cos (* i 0.002))) (* 0.5 (Math/sin (* i 0.002))) 1.0 1.0 1.0]))
          {thinned :frame record :fit} (fit-guard/guard heavy 25000 fit-guard/defaults)
          frames {:a (with-meta thinned {:fit (assoc record :regions 0)})
                  :b (frame/from-vectors [[0.0 0.0 1.0 1.0 1.0] [0.5 0.0 1.0 1.0 1.0]])}]
      (with-redefs-fn {#'me/projector-frame (fn [id _ _] (get frames id))}
        (fn []
          (dispatch! {:event/type :idn/start-multi-streaming})
          (is (dac/wait-for! #(:load (status :a)) 3000) (pr-str (status :a)))
          (is (= {:points-in 3000 :points 1800 :budget 1250 :min-fps 20 :scan-rate 25000 :est-fps 8 :guard-fps 14
                  :reduced-pct 40 :dim-pct 0 :regions 0}
                 (:load (status :a)))
              "whole fps and percent")
          (is (true? (:low? (status :a))) "13.9 fps after the guard, under its 20")
          (is (= :streaming (:state (status :a))))
          (is (dac/wait-for! #(= :streaming (:state (status :b))) 3000))
          (is (not (contains? (status :b) :load)) "a frame with no record: no load")
          (is (stop-streaming!)))))))

(deftest load-rounds-only-finite-numbers-test
  (testing "review 02 B5: a fit record's number that isn't finite is nil, not 0 or Long/MAX_VALUE"
    (is (= {:points-in nil :points 1800 :budget nil :min-fps 20 :scan-rate 25000 :est-fps nil :guard-fps nil
            :reduced-pct 40 :dim-pct nil :regions 0}
           (#'output-runtime/load-of {:points-in ##NaN :points 1804 :budget nil :min-fps 20.4 :scan-rate 25000
                                      :est-fps ##Inf :guard-fps ##-Inf :reduced-pct 39.6 :dim-pct ##NaN})))))

(deftest status-load-counts-what-decimate-left-test
  (testing "with Decimate in a laser's calibration chain, its meter counts what Decimate left; without, what the laser is asked for"
    (init-with-projectors! {:a (assoc (projector 1 true) :scan-rate 25000)
                            :b (assoc (projector 2 true) :scan-rate 25000)})
    (let [status #(get-in (state/get-raw-state) [:backend :streaming :status :projectors %])
          heavy (frame/from-vectors (for [i (range 3000)] [(* 0.5 (Math/cos (* i 0.002))) (* 0.5 (Math/sin (* i 0.002))) 1.0 1.0 1.0]))
          {thinned :frame record :fit} (fit-guard/guard heavy 25000 fit-guard/defaults)
          decimated (effects/apply-effect-chain thinned {:effects [{:id (random-uuid) :effect-id :decimate :enabled? true
                                                                     :params {:kpps 25 :fps 30}}]})
          frames {:a (with-meta decimated {:fit (assoc (fit-guard/recount record (count decimated)) :regions 0)})
                  :b (with-meta thinned {:fit (assoc record :regions 0)})}]
      (with-redefs-fn {#'me/projector-frame (fn [id _ _] (get frames id))}
        (fn []
          (dispatch! {:event/type :idn/start-multi-streaming})
          (is (dac/wait-for! #(and (:load (status :a)) (:load (status :b))) 3000) (pr-str (status :a)))
          (is (= {:points-in 3000 :points 830 :effect-points 833 :budget 1250 :min-fps 20 :scan-rate 25000 :est-fps 8
                  :guard-fps 30 :reduced-pct 72 :dim-pct 0 :regions 0}
                 (:load (status :a)))
              "the count Decimate left as it is: it is its budget, so it doesn't flicker")
          (is (= 67 (load-warning/load-percent (:load (status :a)))) "833 of its 1,250, green")
          (is (false? (:low? (status :a))) "30 fps")
          (is (not (contains? (:load (status :b)) :effect-points)))
          (is (= 240 (load-warning/load-percent (:load (status :b)))) "without Decimate: the 3,000 it is asked for, as before")
          (is (stop-streaming!)))))))

(deftest safety-error-shows-in-status-test
  (init-with-projectors! {:a (projector 1 true)})
  (let [status #(get-in (state/get-raw-state) [:backend :streaming :status :projectors :a])
        lit (frame/from-vectors [[0.0 0.0 1.0 1.0 1.0] [0.5 0.0 1.0 1.0 1.0]])]
    (try
      (with-redefs-fn {#'me/projector-frame (constantly lit)}
        (fn []
          (dispatch! {:event/type :idn/start-multi-streaming})
          (is (dac/wait-for! #(= :streaming (:state (status))) 3000) (pr-str (status)))
          (output-errors/report! [:safety :a] (ex-info "test: zone unreadable" {}))
          (is (dac/wait-for! #(= :safety (:kind (status))) 3000) (pr-str (status)))
          (is (= {:state :error :kind :safety :error "Safety error: output off"}
                 (select-keys (status) [:state :kind :error])))
          (is (re-find #"test: zone unreadable" (:detail (status))))
          (output-errors/ok! [:safety :a])
          (is (dac/wait-for! #(= :streaming (:state (status))) 3000) "and it streams again once it works")
          (is (stop-streaming!))))
      (finally
        (output-errors/ok! [:safety :a])))))

(deftest slow-projector-does-not-delay-others-test
  (init-with-projectors! {:fast (projector 1 true) :slow (projector 2 true)})
  (let [threads (atom {})
        send-threads (atom #{})
        slow-entered (promise)
        release (promise)
        send-frame! @#'se/send-frame!]
    (with-redefs-fn {#'me/projector-frame
                     (fn [id _snapshot _request]
                       (swap! threads update id (fnil conj #{}) (.getName (Thread/currentThread)))
                       (when (= :slow id)
                         (deliver slow-entered true)
                         (deref release 3000 nil))
                       nil)
                     #'se/send-frame!
                     (fn [engine frame & more]
                       (swap! send-threads conj (.getName (Thread/currentThread)))
                       (apply send-frame! engine frame more))}
      (fn []
        (try
          (dispatch! {:event/type :idn/start-multi-streaming})
          (is (deref slow-entered 3000 false))
          (let [since (System/nanoTime)
                fast-frames #(count (filter (fn [f] (= 1 (:channel-id f)))
                                            (dac/frames *dac* :since-ns since)))]
            (is (dac/wait-for! #(>= (fast-frames) 15) 3000)
                "the fast projector streams while the slow one's frame is still being computed"))
          (finally
            (deliver release true)))
        (is (stop-streaming!))))
    (is (= #{"idn-streaming-fast"} (get @threads :fast)))
    (is (= #{"idn-streaming-slow"} (get @threads :slow)))
    (is (= #{"idn-streaming-fast" "idn-streaming-slow"} @send-threads)
        "frames are computed and sent only on the engines' own threads")))

(defn- engine-taking [ms id]
  (test-engines/create-engine "127.0.0.1"
                    (fn [] (Thread/sleep (long ms)) (t/empty-frame))
                    :id id :port (:port *dac*) :channel-id (case id :e1 1 :e2 2 :e3 3)))

(deftest stop-all-signals-every-engine-first-test
  (let [engines (mapv #(engine-taking 200 %) [:e1 :e2 :e3])
        order (atom [])
        close! @#'se/close!]
    (run! se/start! engines)
    (is (wait-for-senders! 3))
    (doseq [e engines]
      (add-watch (:running? e) ::order
                 (fn [_ _ was now]
                   (when (and was (not now)) (swap! order conj [:clear (:id e)])))))
    (with-redefs-fn {#'se/close! (fn [engine]
                                   (swap! order conj [:close (:id engine)])
                                   (close! engine))}
      #(se/stop-all! engines))
    (is (= #{:clear} (set (map first (take 3 @order))))
        "every flag is cleared before any engine is waited on and closed")
    (is (= [:close :close :close] (map first (drop 3 @order))))
    (is (dac/wait-for! every-sender-closed? 1000) "every close pair arrives")
    (is (dac/quiet? *dac* 300)))
  (testing "Stop on the output thread stops all engines in one stop-all!"
    (init-with-projectors! {:a (projector 1 true) :b (projector 2 true) :c (projector 3 true)})
    (dispatch! {:event/type :idn/start-multi-streaming})
    (is (wait-for-senders! 3))
    (let [calls (atom [])
          stop-all! se/stop-all!]
      (with-redefs [se/stop-all! (fn [engines]
                                   (swap! calls conj (count engines))
                                   (stop-all! engines))]
        (dispatch! {:event/type :idn/stop-multi-streaming})
        (is (dac/wait-for! #(empty? (output-runtime/registry)) 3000)))
      (is (= [3] @calls)))))

(deftest stop-does-not-wait-for-a-host-lookup-test
  (let [release (promise)
        e (test-engines/create-engine "slow-dns.test" (fn [] (t/empty-frame)) :id :slow-dns :port (:port *dac*))]
    (with-redefs-fn {#'idn-driver/target-address! (fn [_] @release (throw (UnknownHostException. "slow-dns.test")))}
      (fn []
        (try
          (se/start! e)
          (Thread/sleep 50)
          (is (not= ::timeout (deref (future (se/stop-all! [e])) 3000 ::timeout))
              "stop-all! returns while the engine's host lookup is still blocked")
          (is (nil? @(:session e)) "the socket is closed")
          (finally
            (deliver release true)))))
    (is (dac/quiet? *dac* 100) "and nothing was sent to the never-resolved host")))

(deftest ^:timing slow-projector-rate-test
  (init-with-projectors! {:fast (projector 1 true) :slow (projector 2 true)})
  (swap! lifecycle-broken-on-purpose conj :config)
  (with-redefs-fn {#'me/projector-frame (fn [id _snapshot _request] (when (= :slow id) (Thread/sleep 250)) nil)}
    (fn []
      (dispatch! {:event/type :idn/start-multi-streaming})
      (is (wait-for-senders! 2))
      (let [since (System/nanoTime)]
        (Thread/sleep 1000)
        (let [per-channel (frequencies (map :channel-id (dac/frames *dac* :since-ns since)))]
          (is (<= 15 (get per-channel 1 0)) "the fast projector at its own rate")
          (is (<= (get per-channel 2 0) 5) "the slow one at its provider's rate")))
      (is (stop-streaming!))
      (testing "Stream §2.2: a frame that takes 250 ms to make leaves the slow channel's configurations
                more than 250 ms apart, each on its own frame; the fast channel keeps the rule"
        (let [port-of (into {} (map (juxt :channel-id :port)) (dac/frames *dac*))
              found (dac/violations *dac* :commands fake-dac/app-and-check-commands)]
          (is (seq found))
          (is (every? #(and (= :config (:rule %)) (= (port-of 2) (:port %))
                            (str/includes? (:detail %) "after the last configuration"))
                      found)
              (pr-str (take 3 found)))
          (is (every? :has-config? (drop-last se/DARK_FRAMES (filter #(= 2 (:channel-id %)) (dac/frames *dac*))))
              "each made frame; C-13's dark tail after them comes an interval apart, inside the 250 ms"))))))

(deftest ^:timing every-projector-sends-every-tick-once-test
  (testing "with the show clock running, three projectors send each tick once, in the same order (c1)"
    (init-with-projectors! {:a (projector 1 true) :b (projector 2 true) :c (projector 3 true)})
    (state/swap-state! tg/with-cue [0 0]
                       {:items [{:id (random-uuid) :type :preset :preset-id :circle :enabled? true
                                 :effects [{:id (random-uuid) :effect-id :rotation :enabled? true
                                            :params {:angle {:type :sawtooth :min 0.0 :max 360.0 :period 16.0}}}]}]})
    (dispatch! {:event/type :grid/trigger-cell :col 0 :row 0})
    (show-clock/start!)
    (try
      (dispatch! {:event/type :idn/start-multi-streaming})
      (is (wait-for-senders! 3))
      (Thread/sleep 1000)
      (let [since (System/nanoTime)]
        (Thread/sleep 2000)
        (let [frames (filterv (comp seq :samples) (dac/frames *dac* :since-ns since))
              first-seen (reduce (fn [m {:keys [samples ns]}] (update m samples #(or % ns))) {} frames)]
          (doseq [[port fs] (group-by :port frames)
                  :let [samples (map :samples fs)
                        repeats (count (filter true? (map = samples (rest samples))))]]
            (is (<= 100 (count fs)) (str port ": " (count fs) " frames in 2 s"))
            (is (<= repeats (* 0.02 (count fs))) (str port ": " repeats " frames repeat the one before"))
            (is (apply <= (map first-seen (dedupe samples)))
                (str port ": the ticks come in the order every sender sends them")))))
      (is (stop-streaming!))
      (finally
        (show-clock/stop!)))))

(deftest ^:timing stop-all-takes-about-one-frame-test
  (let [engines (mapv #(engine-taking 200 %) [:e1 :e2 :e3])]
    (run! se/start! engines)
    (is (wait-for-senders! 3))
    (let [t0 (System/nanoTime)]
      (se/stop-all! engines)
      (is (< (/ (- (System/nanoTime) t0) 1e6) 450) "one after another takes about 600 ms"))
    (is (dac/wait-for! every-sender-closed? 1000))))

(deftest drain-closes-every-engine-test
  (init-with-projectors! {:a (projector 1 true) :b (projector 2 true) :c (projector 3 true)})
  (dispatch! {:event/type :idn/start-multi-streaming})
  (is (wait-for-senders! 3))
  (output-runtime/drain! 2000)
  (is (dac/wait-for! every-sender-closed? 1000))
  (is (empty? (output-runtime/registry)))
  (is (dac/quiet? *dac* 300))
  (testing "after drain! nothing starts an engine until open!"
    (dispatch! {:event/type :idn/start-multi-streaming})
    (is (dac/quiet? *dac* 300))
    (is (empty? (output-runtime/registry))))
  (output-runtime/drain! 2000)
  (testing "open! accepts commands again"
    (output-runtime/open!)
    (dispatch! {:event/type :idn/start-multi-streaming})
    (is (wait-for-senders! 3)))
  (is (stop-streaming!)))

(deftest drain-during-a-sync-closes-what-started-test
  (init-with-projectors! {:a (projector 1 true) :b (projector 2 true) :c (projector 3 true)})
  (let [entered (promise)]
    (with-redefs [se/start! (slowed-start! 150 entered)]
      (dispatch! {:event/type :idn/start-multi-streaming})
      (is (deref entered 3000 false))
      (output-runtime/drain! 2000)))
  (is (empty? (output-runtime/registry)))
  (is (<= (count @*started*) 1) "the sync stops starting engines once drain! begins")
  (is (dac/wait-for! every-sender-closed? 1000))
  (is (dac/quiet? *dac* 300)))

(deftest shutdown-hook-drains-test
  (init-with-projectors! {:a (projector 1 true) :b (projector 2 true)})
  (dispatch! {:event/type :idn/start-multi-streaming})
  (is (wait-for-senders! 2))
  (let [hook (output-runtime/install-shutdown-hook!)]
    (is (identical? hook (output-runtime/install-shutdown-hook!)) "registered once")
    (.run ^Thread hook))
  (is (dac/wait-for! every-sender-closed? 1000))
  (is (empty? (output-runtime/registry)))
  (is (dac/quiet? *dac* 300)))

(deftest drain-interrupted-before-it-closes-every-engine-test
  (testing "interrupted before drain!: no throw, every engine closed, intent reset, the flag kept"
    (init-with-projectors! {:a (projector 1 true) :b (projector 2 true) :c (projector 3 true)})
    (dispatch! {:event/type :idn/start-multi-streaming})
    (is (wait-for-senders! 3))
    (let [{:keys [thrown interrupted?]} (devices-kit/on-interrupted-thread #(output-runtime/drain! 2000) :before 15000)]
      (is (nil? thrown) (str "drain! threw " thrown))
      (is (true? interrupted?) "the caller still sees its interrupt"))
    (is (empty? (output-runtime/registry)))
    (is (nil? (output-runtime/status)) "nothing wanted, nothing pending")
    (is (dac/wait-for! every-sender-closed? 1000))
    (is (dac/quiet? *dac* 300))))

(deftest drain-interrupted-during-a-slow-sync-closes-every-engine-test
  (init-with-projectors! {:a (projector 1 true) :b (projector 2 true) :c (projector 3 true)})
  (testing "interrupted while a sync starts engines 150 ms apart: the same"
    (let [entered (promise)]
      (with-redefs [se/start! (slowed-start! 150 entered)]
        (dispatch! {:event/type :idn/start-multi-streaming})
        (is (deref entered 3000 false))
        (let [{:keys [thrown interrupted?]} (devices-kit/on-interrupted-thread #(output-runtime/drain! 2000) :during 15000)]
          (is (nil? thrown) (str "drain! threw " thrown))
          (is (true? interrupted?) "the caller still sees its interrupt"))))
    (is (empty? (output-runtime/registry)))
    (is (nil? (output-runtime/status)) "nothing wanted, nothing pending")
    (is (dac/wait-for! every-sender-closed? 1000))
    (is (dac/quiet? *dac* 300))))

(deftest app-stop-closes-engines-test
  (testing "app/stop! sends the close pair for every engine in the registry"
    (init-with-projectors! {:a (projector 1 true) :b (projector 2 true)})
    (dispatch! {:event/type :idn/start-multi-streaming})
    (is (wait-for-senders! 2))
    (is (dac/wait-for! #(= 2 (count (output-runtime/registry))) 3000))
    (let [ports (dac/senders *dac*)]
      (app/stop!)
      (is (dac/wait-for! #(= ports (dac/closed-senders *dac*)) 1000))
      (is (dac/quiet? *dac* 300))))
  (testing "after app/stop! a dispatched Stream starts nothing"
    (events/dispatch! {:event/type :idn/start-multi-streaming})
    (is (dac/quiet? *dac* 300))
    (is (empty? (output-runtime/registry)))))

(defn- with-driver
  [rec f]
  (driver/register! (:driver rec))
  (try
    (f)
    (finally
      (driver/unregister! (:id (:driver rec))))))

(defn- driver-projector [driver-id driver-config]
  {:name (str "Driver " driver-id) :driver driver-id :driver-config driver-config
   :enabled? true})

(defn- sends-of [rec]
  (count (filter #(= :send (first %)) @(:calls rec))))

(deftest stuck-driver-shows-not-responding-test
  (with-redefs [output-runtime/STUCK_MS 200]
    (let [rec (rd/recording-driver {:id :test/stuck :block-send-ms {10 1000}})
          status #(get-in (output-runtime/status) [:projectors %])]
      (with-driver rec
        (fn []
          (init-with-projectors! {:a (projector 1 true) :stuck (driver-projector :test/stuck {})})
          (dispatch! {:event/type :idn/start-multi-streaming})
          (is (wait-for-senders! 1))
          (is (dac/wait-for! #(= {:state :error :kind :stuck :error "The output driver is not responding"} (status :stuck)) 3000)
              (pr-str (status :stuck)))
          (let [since (System/nanoTime)]
            (is (dac/wait-for! #(<= 10 (count (dac/frames *dac* :since-ns since))) 400)
                "the other projector keeps streaming meanwhile")
            (is (= 11 (sends-of rec)) "the stuck send is still running")
            (is (= :streaming (:state (status :a)))))
          (is (dac/wait-for! #(= :streaming (:state (status :stuck))) 3000)
              "it streams again once the send returns")
          (is (stop-streaming!)))))))

(deftest blocking-close-does-not-hold-up-stop-test
  (with-redefs [se/CLOSE_MS 150]
    (let [rec (rd/recording-driver {:id :test/slow-close :block-close-ms 5000})
          slow (se/create-driver-engine (:driver rec) {} (constantly []) :id :slow-close)
          other (engine-taking 0 :e1)]
      (se/start! slow)
      (se/start! other)
      (is (wait-for-senders! 1))
      (is (dac/wait-for! #(pos? (sends-of rec)) 1000))
      (let [t0 (System/nanoTime)
            stopped (se/stop-all! [slow other])
            ms (/ (- (System/nanoTime) t0) 1e6)]
        (is (= 2 (count stopped)))
        (is (< ms (+ se/STOP_JOIN_MS se/CLOSE_MS 200)) (str "stop-all! took " ms " ms"))
        (is (<= (- se/CLOSE_MS 50) ms) "it waited for the close"))
      (is (= [:close] (peek @(:calls rec))) "the slow close was called")
      (is (some #(= "output-close-slow-close" (.getName ^Thread %)) (keys (Thread/getAllStackTraces)))
          "and is left behind")
      (is (dac/wait-for! every-sender-closed? 1000) "the other engine's close still ran")
      (is (dac/quiet? *dac* 300)))))

(deftest missing-driver-reports-error-test
  (let [nova (driver-projector :acme/nova {:serial "NV-00123" :output 0})]
    (init-with-projectors! {:a (projector 1 true) :nova nova})
    (dispatch! {:event/type :idn/start-multi-streaming})
    (is (wait-for-senders! 1))
    (is (wait-settled!))
    (is (= {:state :error :error "Output driver :acme/nova is not installed"}
           (get-in (output-runtime/status) [:projectors :nova])))
    (is (= #{:a} (set (keys (output-runtime/registry)))) "the other projector streams")
    (is (= nova (get-in (state/get-raw-state) [:projectors :nova])) "the projector is kept as it is (OD-10)")
    (is (stop-streaming!))))

(deftest one-bad-projector-starts-the-others-test
  (testing "a projector whose engine can't be built fails alone, and says why"
    (let [rec (rd/recording-driver {:id :test/odd-config})
          create me/create-engine-for-projector]
      (with-driver rec
        (fn []
          (init-with-projectors! (array-map :a (assoc-in (projector 1 true) [:output-config :color-bit-depth] 12)
                                            :c (driver-projector :test/odd-config "port=1")
                                            :d (projector 3 true)
                                            :b (projector 2 true)))
          (with-redefs [me/create-engine-for-projector (fn [id p]
                                                         (if (= :d id)
                                                           (throw (IllegalStateException. "test: no engine for D"))
                                                           (create id p)))]
            (dispatch! {:event/type :idn/start-multi-streaming})
            (is (wait-for-senders! 1) "B streams")
            (is (wait-settled!)))
          (is (= #{:b} (set (keys (output-runtime/registry)))) "only B has an engine")
          (is (= #{2} (set (map :channel-id (dac/frames *dac* :since-ns (dac/ms-ago 150))))))
          (is (dac/wait-for! #(= :streaming (get-in (output-runtime/status) [:projectors :b :state])) 3000))
          (let [status (:projectors (output-runtime/status))]
            (is (= {:state :error :error "IDN colour bit depth must be 8 or 16, not 12"} (:a status)))
            (is (= {:state :error :error "Output driver :test/odd-config's settings must be a map, not \"port=1\""} (:c status))
                "a :driver-config that isn't a map is refused in words")
            (is (= {:state :error :error "java.lang.IllegalStateException: test: no engine for D"} (:d status))
                "any other throwable: its class and message"))
          (is (not-any? #(= :open (first %)) @(:calls rec)) "C's driver is never opened")
          (is (stop-streaming!)))))))

(deftest unknown-bit-depth-is-reported-test
  (testing "an IDN bit depth that isn't 8 or 16 is a message, not an assertion, and says which"
    (doseq [[output-config message] [[{:color-bit-depth 12 :xy-bit-depth 16} "IDN colour bit depth must be 8 or 16, not 12"]
                                     [{:color-bit-depth 8 :xy-bit-depth 12} "IDN XY bit depth must be 8 or 16, not 12"]]]
      (let [error (try (driver/projector-config {:host "10.0.0.5" :output-config output-config}) nil
                       (catch clojure.lang.ExceptionInfo e e))]
        (is (= message (ex-message error)) (pr-str output-config))
        (is (= {:driver :idn} (ex-data error))))))
  (testing "streaming, the card says so, and the projector streams once it is set back"
    (init-with-projectors! {:a (assoc-in (projector 1 true) [:output-config :xy-bit-depth] 12)})
    (dispatch! {:event/type :idn/start-multi-streaming})
    (is (wait-settled!))
    (is (dac/wait-for! #(= {:state :error :error "IDN XY bit depth must be 8 or 16, not 12"}
                           (get-in (state/get-raw-state) [:backend :streaming :status :projectors :a]))
                       3000)
        (pr-str (get-in (state/get-raw-state) [:backend :streaming :status])))
    (is (empty? (output-runtime/registry)))
    (dispatch! {:event/type :projectors/update-settings :projector-id :a
                :updates {:output-config {:color-bit-depth 8 :xy-bit-depth 16}}})
    (is (wait-for-senders! 1))
    (is (dac/wait-for! #(= :streaming (get-in (output-runtime/status) [:projectors :a :state])) 3000))
    (is (stop-streaming!))))

(deftest driver-config-change-restarts-the-engine-test
  (let [rec (assoc-in (rd/recording-driver {:id :test/config}) [:driver :fields]
                      [{:key :port :label "Port" :type :int :min 1 :max 65535}])
        opens-and-closes #(into [] (keep (fn [[kind config]]
                                           (case kind
                                             :open [:open config]
                                             :close [:close]
                                             nil)))
                                @(:calls rec))]
    (with-driver rec
      (fn []
        (init-with-projectors! {:a (projector 1 true) :r (driver-projector :test/config {:port 1})})
        (state/swap-state! assoc-in [:backend :output :drivers] (driver/descriptors))
        (dispatch! {:event/type :idn/start-multi-streaming})
        (is (wait-for-senders! 1))
        (is (dac/wait-for! #(pos? (sends-of rec)) 1000))
        (let [a-ports (senders-lately)]
          (dispatch! {:event/type :projectors/update-driver-config :projector-id :r :key :port :value "2"})
          (is (wait-settled!))
          (is (dac/wait-for! #(= [[:open {:port 1}] [:close] [:open {:port 2}]] (opens-and-closes)) 3000)
              "the old session is closed and one with the new config opened")
          (is (= 3 (count @*started*)) "one new engine, for :r")
          (is (= a-ports (senders-lately)) "the other projector kept its engine")
          (is (= #{} (dac/closed-senders *dac*)) "and wasn't closed"))
        (is (stop-streaming!))))))

(deftest a-thread-not-yet-started-is-starting-not-ended-test
  (let [e (se/create-driver-engine (:driver (rd/recording-driver)) {} (constantly []) :id :unstarted)]
    (reset! (:thread e) (Thread. ^Runnable (fn [])))
    (is (= {:state :starting} (#'output-runtime/engine-status e {} :unstarted))
        "start! sets :thread before the thread starts; a status read in between isn't an ended thread")))

(deftest failing-open-is-reported-and-retried-test
  (let [rec (rd/recording-driver {:id :test/flaky :fail-open? #{0 1}})
        status #(get-in (output-runtime/status) [:projectors :flaky])]
    (with-driver rec
      (fn []
        (init-with-projectors! {:flaky (driver-projector :test/flaky {})})
        (dispatch! {:event/type :idn/start-multi-streaming})
        (let [seen (atom nil)]
          (is (dac/wait-for! #(= :error (:state (reset! seen (status)))) 1000) (pr-str @seen))
          (is (re-find #"test: open \d failed" (str (:error @seen))) "the status says why"))
        (is (zero? (sends-of rec)) "nothing is sent without a session")
        (is (dac/wait-for! #(= :streaming (:state (status))) 4000) "it streams once an open works")
        (let [opens (filterv #(= :open (first %)) @(:calls rec))]
          (is (= 3 (count opens)) "tried again after each failure"))
        (is (stop-streaming!))
        (is (= [:close] (peek @(:calls rec))))))))

(deftest stop-does-not-wait-for-a-blocking-open-test
  (with-redefs [se/STOP_JOIN_MS 300 se/CLOSE_MS 150]
    (let [rec (rd/recording-driver {:id :test/slow-open :block-open-ms {0 1000}})]
      (with-driver rec
        (fn []
          (init-with-projectors! {:a (projector 1 true) :slow (driver-projector :test/slow-open {})})
          (dispatch! {:event/type :idn/start-multi-streaming})
          (is (wait-for-senders! 1) "the other projector streams while the open blocks")
          (is (wait-settled!) "the lifecycle thread isn't held up by the open")
          (is (= #{:a :slow} (set (keys (output-runtime/registry)))))
          (is (dac/wait-for! #(= [[:open]] (mapv (comp vector first) @(:calls rec))) 2000) "the slow open is under way")
          (let [t0 (System/nanoTime)]
            (dispatch! {:event/type :idn/stop-multi-streaming})
            (is (dac/wait-for! #(empty? (output-runtime/registry)) 3000))
            (let [ms (/ (- (System/nanoTime) t0) 1e6)]
              (is (< ms (+ se/STOP_JOIN_MS se/CLOSE_MS 200)) (str "Stop took " ms " ms"))))
          (is (dac/wait-for! every-sender-closed? 1000) "the other projector stopped normally")
          (is (dac/quiet? *dac* 300))
          (is (= [[:open]] (mapv (comp vector first) @(:calls rec))) "no session yet, so nothing to close")
          (is (dac/wait-for! #(= [:close] (peek @(:calls rec))) 2000)
              "the session that opened after Stop is closed")
          (is (zero? (sends-of rec)) "and never sent to"))))))

(deftest stuck-open-shows-not-responding-test
  (testing "an open under way is timed in the stats, which stuck? reads
            (output-runtime-test/stuck-needs-a-running-live-engine-past-stuck-ms-test)"
    (let [rec (rd/recording-driver {:id :test/stuck-open :block-open-ms {0 300}})
          status #(get-in (output-runtime/status) [:projectors :slow])
          opening-since #(some-> (output-runtime/registry) :slow :engine se/get-stats :opening-since-ns)]
      (with-driver rec
        (fn []
          (init-with-projectors! {:a (projector 1 true) :slow (driver-projector :test/stuck-open {})})
          (dispatch! {:event/type :idn/start-multi-streaming})
          (is (= {:state :starting} (status)) "an open in progress starts")
          (is (dac/wait-for! #(some? (opening-since)) 1000) "the open's start is in the stats while it blocks")
          (is (= :starting (:state (status))))
          (is (dac/wait-for! #(= :streaming (:state (status))) 3000) "it streams once the open returns")
          (is (nil? (opening-since)) "and the open's start is cleared")
          (is (= :streaming (get-in (output-runtime/status) [:projectors :a :state])))
          (is (stop-streaming!)))))))

(defn- calls-of [kind rec]
  (filterv #(= kind (first %)) @(:calls rec)))

(defn- with-registered
  [d f]
  (driver/register! d)
  (try
    (f)
    (finally
      (driver/unregister! (:id d)))))

(deftest driver-status-is-sanitized-into-the-status-test
  (testing "C-9's wiring: the output-status thread asks, with the driver's own loader, about once per
            STATUS_INTERVAL_MS, and not once the engine has stopped. What sanitize-status keeps is
            driver-test/sanitize-status-keeps-plain-edn-test; that it isn't asked before a session,
            streaming-engine-test/poll-driver-status-asks-only-a-running-session-test"
    (let [loader (URLClassLoader. (into-array URL []) (.getContextClassLoader (Thread/currentThread)))
          status-loaders (atom #{})
          rec (rd/recording-driver
               {:id :test/status
                :status (fn [session]
                          (swap! status-loaders conj (.getContextClassLoader (Thread/currentThread)))
                          {:level :ok
                           :message "Fine"
                           :info {:config (:config session) :callback inc :serial (apply str (repeat 300 "x"))}})})
          d (assoc (:driver rec) ::driver/loader loader)
          status #(get-in (output-runtime/status) [:projectors :s])]
      (with-registered d
        (fn []
          (init-with-projectors! {:s (driver-projector :test/status {})})
          (dispatch! {:event/type :idn/start-multi-streaming})
          (is (dac/wait-for! #(:driver-info (status)) 3000) (pr-str (status)))
          (is (= {:config {} :serial (apply str (repeat 200 "x"))} (:driver-info (status))) "sanitized")
          (is (= :streaming (:state (status))))
          (is (not (contains? (status) :warning)) ":ok's message isn't shown")
          (is (= #{"output-status"} (set (map second (filter #(= :status (first %)) @(:threads rec)))))
              "asked on the output-status thread, never the streaming thread")
          (is (= #{loader} @status-loaders) "with the driver's own loader")
          (let [n (count (calls-of :status rec))
                t0 (System/nanoTime)]
            (is (dac/wait-for! #(<= (+ n 2) (count (calls-of :status rec))) 2000) "asked again and again")
            (is (<= (- output-runtime/STATUS_INTERVAL_MS 50) (/ (- (System/nanoTime) t0) 1e6))
                "two more calls take at least one STATUS_INTERVAL_MS"))
          (is (stop-streaming!))
          (let [n (count (calls-of :status rec))]
            (Thread/sleep (* 2 output-runtime/STATUS_INTERVAL_MS))
            (is (= n (count (calls-of :status rec))) "not asked once the engine has stopped")))))))

(deftest driver-status-error-and-warning-levels-test
  (testing "a driver's :warning and :error reach the status, and the core streams on; the rest of the
            rules are output-runtime-test/projector-status-joins-the-warnings-test and
            projector-status-picks-the-first-that-holds-test"
    (let [reported (atom {:level :warning :message "Interlock open"})
          rec (rd/recording-driver {:id :test/levels :status (fn [_] @reported)})
          status #(get-in (output-runtime/status) [:projectors :lv])
          sends #(count (calls-of :send rec))]
      (with-driver rec
        (fn []
          (init-with-projectors! {:lv (driver-projector :test/levels {})})
          (dispatch! {:event/type :idn/start-multi-streaming})
          (is (dac/wait-for! #(= "Interlock open" (:warning (status))) 3000) (pr-str (status)))
          (is (= :streaming (:state (status))))
          (reset! reported {:level :error :message "E-stop active" :info {:estop? true}})
          (is (dac/wait-for! #(= {:state :error :error "E-stop active" :driver-info {:estop? true}} (status)) 3000)
              (pr-str (status)))
          (let [n (sends)]
            (is (dac/wait-for! #(< (+ n 5) (sends)) 1000) "the core still streams: only the status says so"))
          (is (stop-streaming!)))))))

(deftest busy-open-says-in-use-test
  (with-redefs [se/REOPEN_MS 200]
    (doseq [[data message] [[{:busy? true :holder "ShowCtl on 10.0.0.3"} "In use by ShowCtl on 10.0.0.3"]
                            [{:busy? true} "In use by another program"]]]
      (testing (pr-str data)
        (let [free? (atom false)
              rec (rd/recording-driver {:id :test/busy :fail-open? (fn [_] (when-not @free? data))})
              status #(get-in (output-runtime/status) [:projectors :busy])]
          (with-driver rec
            (fn []
              (init-with-projectors! {:busy (driver-projector :test/busy {})})
              (dispatch! {:event/type :idn/start-multi-streaming})
              (is (dac/wait-for! #(= {:state :error :error message :busy? true} (status)) 2000) (pr-str (status)))
              (when (:holder data)
                (is (dac/wait-for! #(<= 2 (count (calls-of :open rec))) 2000) "it is still tried every REOPEN_MS")
                (reset! free? true)
                (is (dac/wait-for! #(= :streaming (:state (status))) 3000) "and streams once it is free")
                (is (not (contains? (status) :busy?))))
              (is (stop-streaming!)))))))
    (testing "a send that says the device is busy"
      (let [rec (rd/recording-driver {:id :test/busy-send :fail-send? #(when (<= 3 %) {:busy? true})})
            status #(get-in (output-runtime/status) [:projectors :busy])]
        (with-driver rec
          (fn []
            (init-with-projectors! {:busy (driver-projector :test/busy-send {})})
            (dispatch! {:event/type :idn/start-multi-streaming})
            (is (dac/wait-for! #(= {:state :error :error "In use by another program" :busy? true} (status)) 2000)
                (pr-str (status)))
            (is (stop-streaming!))))))
    (testing "an error that isn't busy after a busy one: no :busy?"
      (let [rec (rd/recording-driver {:id :test/busy-then :fail-open? #(case % 0 {:busy? true} 1 {} nil)})
            status #(get-in (output-runtime/status) [:projectors :busy])]
        (with-driver rec
          (fn []
            (init-with-projectors! {:busy (driver-projector :test/busy-then {})})
            (dispatch! {:event/type :idn/start-multi-streaming})
            (is (dac/wait-for! #(:busy? (status)) 2000) (pr-str (status)))
            (is (dac/wait-for! #(= {:state :error :error "test: open 1 failed"} (status)) 3000)
                (pr-str (status)))
            (is (stop-streaming!))))))))

(deftest lsps-projector-streams-test
  (let [receiver (rx/start!)
        lit (frame/from-vectors [[0.0 0.0 1.0 1.0 1.0] [0.5 0.0 1.0 0.0 0.0]])
        projectors {:bridge {:name "Bridge" :driver :lsps
                             :driver-config {:host "127.0.0.1" :port (:port receiver)}
                             :stable-id [:manual :lsps :bridge]
                             :enabled? true :scan-rate 25000}}
        lit-frames #(filterv (comp seq :points) (rx/frames (rx/packets receiver)))]
    (try
      (with-redefs-fn {#'me/projector-frame (constantly lit)}
        (fn []
          (init-with-projectors! projectors)
          (is (output-runtime/submit-sync! projectors))
          (is (rx/wait-for! #(<= 3 (count (lit-frames))) 2000) "the frames arrive")
          (is (= [[0 0 0 0 0] [0 0 65535 65535 65535] [16384 0 65535 0 0]] (:points (last (lit-frames))))
              "after sanitize-frame (a dark point in front), as 16-bit points")
          (is (= 80 (:duration-us (last (lit-frames)))) "(3 - 1) / 25 000 s")
          (is (dac/wait-for! #(= :streaming (get-in (output-runtime/status) [:projectors :bridge :state])) 2000))
          (is (some #(= "output-streaming-bridge" (.getName ^Thread %)) (keys (Thread/getAllStackTraces)))
              "on the engine's own thread")
          (is (output-runtime/submit-stop!))
          (is (dac/wait-for! #(empty? (output-runtime/registry)) 3000))
          (let [packets (rx/packets receiver)]
            (is (:close? (last packets)) "Stop sends CLOSE")
            (is (= 1 (count (filter :close? packets))))
            (is (= [] (rx/violations packets 1400))))
          (is (rx/wait-for! #(not (some (fn [^Thread t] (= "output-streaming-bridge" (.getName t)))
                                        (keys (Thread/getAllStackTraces))))
                            1000))))
      (finally
        (rx/stop! receiver)))))

(deftest drain-during-a-slow-stop-closes-every-session-test
  (with-redefs [se/STOP_JOIN_MS 300 se/CLOSE_MS 150]
    (testing "four engines whose sends block 800 ms and whose :close! blocks 300 ms: their Stop takes
              about 900 ms (STOP_JOIN_MS 300, then CLOSE_MS 150 per close), and drain! 400 gives up on it"
      (let [slow? (atom true)
            rec (rd/recording-driver {:id :test/slow-stop
                                      :block-send-ms (fn [_] (when @slow? 800))
                                      :block-close-ms 300})
            ids [:s1 :s2 :s3 :s4]
            sessions-of (fn [kind] (map (comp :session meta) (calls-of kind rec)))]
        (with-driver rec
          (fn []
            (init-with-projectors! (zipmap ids (repeat (driver-projector :test/slow-stop {}))))
            (dispatch! {:event/type :idn/start-multi-streaming})
            (is (dac/wait-for! #(= #{0 1 2 3} (set (sessions-of :send))) 3000) "each engine is in a blocked send")
            (let [entered (promise)
                  stop-all! se/stop-all!]
              (with-redefs [se/stop-all! (fn [engines]
                                           (deliver entered true)
                                           (stop-all! engines))]
                (dispatch! {:event/type :idn/stop-multi-streaming})
                (is (deref entered 3000 false) "the Stop is under way")
                (output-runtime/drain! 400)))
            (is (= #{} (set (keys (output-runtime/registry)))) "drain! leaves no engine in the registry")
            (is (= [0 1 2 3] (sort (sessions-of :open))))
            (is (dac/wait-for! #(= {0 1 1 1 2 1 3 1} (frequencies (sessions-of :close))) 1000)
                (str "one :close per :open: " (pr-str (frequencies (sessions-of :close)))))
            (reset! slow? false)
            (testing "after open!, Stream starts every projector again"
              (output-runtime/open!)
              (dispatch! {:event/type :idn/start-multi-streaming})
              (is (wait-settled!))
              (is (= 8 (count @*started*)) "four new engines")
              (is (= (set ids) (set (keep (fn [[id {e :engine}]] (when (se/running? e) id))
                                          (output-runtime/registry))))
                  "running, one for each projector"))))))))

(deftest projectors-started-together-open-a-stagger-apart-test
  (let [opens (atom {})
        rec (rd/recording-driver {:id :test/staggered
                                  :on-open (fn [_ _ ctx] (swap! opens assoc (:id ctx) (System/nanoTime)))})]
    (with-redefs [output-runtime/OPEN_STAGGER_MS 250]
      (with-driver rec
        (fn []
          (init-with-projectors! {:a (driver-projector :test/staggered {})
                                  :b (driver-projector :test/staggered {})
                                  :c (driver-projector :test/staggered {})})
          (let [t0 (System/nanoTime)]
            (dispatch! {:event/type :idn/start-multi-streaming})
            (is (dac/wait-for! #(seq @opens) 3000))
            (let [waiting (remove (set (keys @opens)) [:a :b :c])]
              (is (= 2 (count waiting)) (pr-str @opens))
              (is (every? #(= :starting (:state (get-in (output-runtime/status) [:projectors %]))) waiting)
                  "a projector waiting for its slot reads as starting"))
            (is (dac/wait-for! #(= 3 (count @opens)) 3000) (pr-str @opens))
            (let [after (sort (map #(/ (- (long %) t0) 1e6) (vals @opens)))
                  slots (map #(* % output-runtime/OPEN_STAGGER_MS) (range 3))]
              (is (every? true? (map <= slots after)) (str "opens at " (vec after) " ms"))
              (is (< (first after) output-runtime/OPEN_STAGGER_MS) "the first opens at once")))
          (is (stop-streaming!)))))))

(defn- raced-start-wait!
  [gate]
  (loop [interrupted? false]
    (if (= ::interrupted (try (deref gate 10000 nil) (catch InterruptedException _ ::interrupted)))
      (recur true)
      (when interrupted? (.interrupt (Thread/currentThread))))))

(defn- drain-racing-a-start
  [variant]
  (output-runtime/open!)
  (let [rec (rd/recording-driver {:id :test/raced-start})
        start! se/start!
        stop-all! se/stop-all!
        engines (atom [])
        entered (promise)
        go (promise)
        started (promise)
        after-start (promise)
        drain-stopped (promise)
        after-stop (promise)
        returned (promise)
        inside? (= variant :start-returns-inside-the-drain)]
    (with-redefs [se/CLOSE_MS 50]
      (with-driver rec
        (fn []
          (init-with-projectors! {:rt (driver-projector :test/raced-start {})})
          (with-redefs [se/start! (fn [e open-after-ms]
                                    (swap! engines conj e)
                                    (deliver entered true)
                                    (raced-start-wait! go)
                                    (let [x (start! e open-after-ms)]
                                      (deliver started true)
                                      (when inside? (raced-start-wait! after-start))
                                      x))
                        se/stop-all! (fn [es]
                                       (let [x (stop-all! es)]
                                         (when (= "drainer" (.getName (Thread/currentThread)))
                                           (deliver drain-stopped true)
                                           (when inside? (raced-start-wait! after-stop)))
                                         x))]
            (dispatch! {:event/type :idn/start-multi-streaming})
            (is (deref entered 3000 false) "the sync is in se/start!")
            (doto (Thread. ^Runnable #(do (output-runtime/drain! 0)
                                          (deliver returned (mapv se/running? @engines)))
                           "drainer")
              (.setDaemon true)
              (.start))
            (if inside?
              (do (deref drain-stopped 300 nil)
                  (deliver go true)
                  (is (deref started 3000 false))
                  (deliver after-stop true)
                  (deref returned 300 nil)
                  (deliver after-start true))
              (do (deref returned 300 nil)
                  (deliver go true)
                  (is (deref started 3000 false))))
            (is (= [false] (deref returned 3000 ::drain-never-returned))
                "when drain! returns, nothing runs")
            (is (= [false] (mapv se/running? @engines)) "nor once the start it raced has returned")
            (is (empty? (output-runtime/registry)))
            (is (= [] (rd/violations rec)))
            (run! test-engines/stop! @engines)))))))

(deftest drain-stops-an-engine-it-raced-to-start-test
  (testing "drain! 0 while the sync is held in se/start!, which returns before drain!'s stop-all! does"
    (drain-racing-a-start :start-returns-inside-the-drain))
  (testing "the same, with se/start! returning only after drain! would have returned"
    (drain-racing-a-start :start-returns-after-the-drain)))
