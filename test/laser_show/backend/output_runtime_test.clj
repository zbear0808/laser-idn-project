(ns laser-show.backend.output-runtime-test
  "The output runtime's status rules on plain data: projector-status and
   stuck? over an engine's observation, with no engine, thread or clock."
  (:require [clojure.test :refer [deftest is testing]]
            [laser-show.backend.output-runtime :as output-runtime]
            [laser-show.backend.streaming-engine :as se]))

(def ^:private now
  10000000000)

(defn- ms-ago
  [ms]
  (- now (* (long ms) 1000000)))

(defn- streamed
  [observation]
  (merge {:stats {:frames-sent 120 :draw-fps 59.94 :scan-limited? false :fit nil
                  :last-attempt-ns (ms-ago 10) :opening-since-ns nil}
          :driver-status nil
          :busy? false
          :running? true
          :thread :alive}
         observation))

(defn- with-stats
  [stats]
  (streamed {:stats (merge (:stats (streamed {})) stats)}))

(defn- error-of
  [message]
  {:message message})

(deftest timings-are-the-contracts-test
  (testing "the driver contract's values, which the app runs with"
    (is (= 1000 se/REOPEN_MS))
    (is (= 500 se/CLOSE_MS))
    (is (= 1000 se/STOP_JOIN_MS))
    (is (= 250 output-runtime/STATUS_INTERVAL_MS))
    (is (= 1000 output-runtime/STUCK_MS) "C-5")))

(deftest stuck-needs-a-running-live-engine-past-stuck-ms-test
  (testing "C-5: STUCK_MS since the open began, or, with no open under way, since the last frame tried"
    (doseq [[label observation stuck?]
            [["a frame tried 10 ms ago" (streamed {}) false]
             ["a frame tried 1 000 ms ago: not yet" (with-stats {:last-attempt-ns (ms-ago 1000)}) false]
             ["a frame tried 1 001 ms ago" (with-stats {:last-attempt-ns (ms-ago 1001)}) true]
             ["an open under way for 900 ms" (with-stats {:opening-since-ns (ms-ago 900) :last-attempt-ns nil}) false]
             ["an open under way for 1 100 ms" (with-stats {:opening-since-ns (ms-ago 1100) :last-attempt-ns nil}) true]
             ["an open 900 ms on, after a frame tried long before: the open counts"
              (with-stats {:opening-since-ns (ms-ago 900) :last-attempt-ns (ms-ago 5000)}) false]
             ["neither yet" (with-stats {:opening-since-ns nil :last-attempt-ns nil}) false]
             ["stopped" (merge (with-stats {:last-attempt-ns (ms-ago 5000)}) {:running? false}) false]
             ["its thread not started" (merge (with-stats {:last-attempt-ns (ms-ago 5000)}) {:thread :new}) false]
             ["its thread ended" (merge (with-stats {:last-attempt-ns (ms-ago 5000)}) {:thread :ended}) false]
             ["no thread" (merge (with-stats {:last-attempt-ns (ms-ago 5000)}) {:thread :none}) false]]]
      (is (= stuck? (output-runtime/stuck? observation now)) label))))

(deftest projector-status-picks-the-first-that-holds-test
  (let [status (fn [observation errors] (output-runtime/projector-status observation errors :a now))
        stuck (with-stats {:last-attempt-ns (ms-ago 5000)})]
    (testing "a safety error before anything else"
      (is (= {:state :error :kind :safety :error "Safety error: output off" :detail "zone unreadable"}
             (status stuck {[:safety :a] (error-of "zone unreadable") [:engine :a] (error-of "send failed")}))))
    (testing "then a stuck driver, before an error"
      (is (= {:state :error :kind :stuck :error "The output driver is not responding"}
             (status stuck {[:engine :a] (error-of "send failed")}))))
    (testing "then an error of the engine, the frame provider or the projector's effects, the engine's first"
      (is (= {:state :error :error "send failed"}
             (status (streamed {}) {[:engine :a] (error-of "send failed") [:provider :a] (error-of "provider broke")})))
      (is (= {:state :error :error "provider broke"} (status (streamed {}) {[:provider :a] (error-of "provider broke")})))
      (let [cause {:class "java.net.UnknownHostException" :message "x"}]
        (is (= {:state :error :error "LSPS can't find host x" :cause cause}
               (status (streamed {}) {[:engine :a] (assoc (error-of "LSPS can't find host x") :cause cause)}))
            "with what is under it"))
      (is (= {:state :error :error "effect broke"} (status (streamed {}) {[:projector-effects :a] (error-of "effect broke")})))
      (is (= {:state :error :error "send failed"} (status (streamed {}) {[:engine :b] (error-of "not mine") [:engine :a] (error-of "send failed")})))
      (testing "busy only when the engine's error says so"
        (is (= {:state :error :error "In use by ShowCtl" :busy? true}
               (status (streamed {:busy? true}) {[:engine :a] (error-of "In use by ShowCtl")})))
        (is (= {:state :error :error "provider broke"}
               (status (streamed {:busy? true}) {[:provider :a] (error-of "provider broke")})))))
    (testing "then the driver's :error level, with its message or without, and its :info"
      (is (= {:state :error :error "E-stop active" :driver-info {:estop? true}}
             (status (streamed {:driver-status {:level :error :message "E-stop active" :info {:estop? true}}}) {})))
      (is (= {:state :error :error "The output driver reports an error"}
             (status (streamed {:driver-status {:level :error}}) {})))
      (is (= {:state :error :error "send failed" :driver-info {:estop? true}}
             (status (streamed {:driver-status {:level :error :message "E-stop active" :info {:estop? true}}})
                     {[:engine :a] (error-of "send failed")}))
          "an engine error comes first"))
    (testing "then a streaming thread that ended, not one that hasn't started"
      (is (= {:state :error :kind :ended :error "The streaming thread ended"} (status (streamed {:thread :ended}) {})))
      (is (= {:state :starting} (status (merge (with-stats {:frames-sent 0}) {:thread :new}) {})))
      (is (= {:state :error :kind :ended :error "The streaming thread ended"}
             (status (merge (with-stats {:frames-sent 0}) {:thread :ended}) {}))
          "an ended thread before no frame sent yet")
      (is (= {:state :error :error "E-stop active"}
             (status (streamed {:thread :ended :driver-status {:level :error :message "E-stop active"}}) {}))
          "the driver's :error level before an ended thread"))
    (testing "but not the ended thread of an engine being stopped: stop-all! ends its run before it closes its session"
      (is (not= :error (:state (status (streamed {:running? false :thread :ended}) {}))))
      (is (not= :error (:state (status (merge (with-stats {:frames-sent 0}) {:running? false :thread :ended}) {})))))
    (testing "then no frame sent yet: starting, with the driver's :info"
      (is (= {:state :starting} (status (with-stats {:frames-sent 0}) {})))
      (is (= {:state :starting :driver-info {:n 1}}
             (status (merge (with-stats {:frames-sent 0}) {:driver-status {:level :warning :message "x" :info {:n 1}}}) {}))))
    (testing "else streaming at the fps it draws, to a tenth"
      (is (= {:state :streaming :fps 59.9} (status (streamed {}) {})))
      (is (= {:state :streaming :fps 25.0 :scan-limited? true}
             (status (with-stats {:draw-fps 24.96 :scan-limited? true}) {}))))))

(deftest projector-status-carries-the-drivers-warning-test
  (let [status (fn [observation] (output-runtime/projector-status observation {} :a now))]
    (doseq [[label driver-status expected]
            [["the driver's :warning" {:level :warning :message "Interlock open"} "Interlock open"]
             ["a :warning without a message" {:level :warning} "The output driver reports a warning"]
             ["no driver status: none" nil nil]
             [":ok, or no level: none" {:level :ok :message "Interlock closed"} nil]
             ["a message with no level" {:message "?"} nil]]]
      (let [s (status (streamed {:driver-status driver-status}))]
        (is (= :streaming (:state s)) label)
        (is (= expected (:warning s)) label)
        (is (not (contains? s :error)) label)))))

(deftest projector-status-carries-the-load-test
  (let [fit {:points-in 3000 :points 1804 :budget 1250 :min-fps 20.4 :scan-rate 25000 :est-fps 8.3
             :guard-fps 13.9 :reduced-pct 39.6 :dim-pct 0 :low? true}
        status (fn [stats] (output-runtime/projector-status (with-stats stats) {} :a now))]
    (is (= {:state :streaming :fps 59.9 :low? true
            :load {:points-in 3000 :points 1800 :budget 1250 :min-fps 20 :scan-rate 25000 :est-fps 8 :guard-fps 14
                   :reduced-pct 40 :dim-pct 0 :regions 0}}
           (status {:fit fit}))
        "rounded: tens of points, whole fps and percent")
    (is (= 833 (get-in (status {:fit (assoc fit :effect-points 833.4 :low? false)}) [:load :effect-points]))
        "Decimate's count, rounded whole")
    (is (false? (:low? (status {:fit (dissoc fit :low?)}))))
    (is (not (contains? (status {}) :load)) "a frame with no record: no load")))

(deftest thread-state-reads-the-thread-once-test
  (let [thread-state #'output-runtime/thread-state
        started (promise)
        finish (promise)
        alive (Thread. ^Runnable (fn [] (deliver started true) @finish))
        ended (Thread. ^Runnable (fn []))]
    (.start alive)
    @started
    (.start ended)
    (.join ended)
    (try
      (is (= :none (thread-state nil)))
      (is (= :new (thread-state (Thread. ^Runnable (fn [])))))
      (is (= :alive (thread-state alive)))
      (is (= :ended (thread-state ended)))
      (finally
        (deliver finish true)
        (.join alive)))))
