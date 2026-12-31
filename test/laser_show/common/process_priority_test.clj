(ns ^:os-specific laser-show.common.process-priority-test
  (:require [clojure.string :as str]
            [clojure.test :refer [deftest is testing use-fixtures]]
            [clojure.tools.logging :as log]
            [laser-show.backend.streaming-engine :as se]
            [laser-show.common.app-dirs :as app-dirs]
            [laser-show.common.process-priority :as process-priority]
            [laser-show.common.process-priority.ffi :as ffi]
            [laser-show.common.process-priority.macos :as macos]
            [laser-show.output.driver :as driver]
            [laser-show.output.recording-driver :as rd]
            [laser-show.services.buffer-calibration :as calibration]
            [laser-show.services.dry-run :as dry-run]
            [laser-show.services.show-clock :as show-clock]
            [laser-show.services.warm-up :as warm-up]
            [laser-show.state.domains :as domains]
            [laser-show.test-support.wait :as wait]))

(def ^:private !system @#'process-priority/!system)

(use-fixtures :each (fn [f] (try (f) (finally (reset! !system nil)))))

(def ^:private os (:os (app-dirs/platform)))

(deftest raise-answers-on-windows-and-raises-nobody-itself-on-linux-test
  (when-not (= :macos os)
    (is (= (when (= :windows os)
             {:raised? true :unthrottled? true})
           (process-priority/raise!)))))

(deftest raise-that-cannot-reach-the-system-starts-the-app-anyway-test
  (doseq [other (disj #{:windows :macos :linux} os)]
    (with-redefs [app-dirs/platform (constantly {:os other :arch :x86-64})]
      (is (nil? (process-priority/raise!)) other)
      (is (nil? (process-priority/real-time! :sender)) other))))

(defn- fake-mac
  [answers]
  (let [priority (atom 31)]
    (merge {:this-thread (constantly 1)
            :base-priority (fn [_] @priority)
            :qos-tier (constantly 4)
            :lift! (fn [_] (reset! priority 46))
            :lower! (constantly true)
            :make-real-time! (fn [_] (reset! priority 97))
            :each-thread! (fn [f] (f 1) true)}
           answers)))

(deftest a-refusal-by-macos-is-logged-once-and-throws-nothing-test
  (let [refuses (constantly false)
        throws (fn [_] (throw (IllegalStateException. "test: refused")))
        raised [:info "macOS priority: 1 threads above ordinary programs, later ones as they start"]
        real-time [:info "macOS priority: main-test is real-time"]
        lasers "; other programs can hold up the lasers"
        slow "; the first seconds of output may be slow"
        app "; other programs can hold them up"
        not-raised [:warn "macOS priority: the app's threads stay at 31, not above other programs, which can hold up all but the real-time ones"]]
    (doseq [[answers expected]
            {{} [raised real-time]
             {:base-priority (constantly 20) :make-real-time! (constantly true)}
             [[:warn "macOS priority: the app's threads stay at 20, not above other programs, which can hold up all but the real-time ones"]
              [:warn (str "macOS priority: a thread was refused the real-time class" lasers)]]
             {:make-real-time! refuses} [raised [:warn (str "macOS priority: a thread was refused the real-time class" lasers)]]
             {:make-real-time! throws} [raised [:warn (str "macOS priority: a thread couldn't be made real-time" lasers)]]
             {:lower! refuses} [raised [:warn (str "macOS priority: a thread was refused a lower priority" slow)] real-time]
             {:lower! throws} [raised [:warn (str "macOS priority: a thread couldn't be lowered" slow)] real-time]
             {:each-thread! refuses} [[:warn (str "macOS priority: the app's threads couldn't be listed" app)] not-raised real-time]
             {:each-thread! throws} [[:warn (str "macOS priority: the app's threads couldn't all be raised" app)] not-raised real-time]}
            :let [logged (atom [])
                  thread (Thread/currentThread)
                  thread-name (.getName thread)]]
      (with-redefs [app-dirs/platform (constantly {:os :macos :arch :aarch64})
                    macos/mac-api (constantly (fake-mac answers))
                    log/log* (fn [_ level _ message] (swap! logged conj [level message]))]
        (try
          (.setName thread "main-test")
          (process-priority/raise!)
          (dotimes [_ 3] (process-priority/give-way!))
          (dotimes [_ 3] (process-priority/real-time! :sender))
          (finally
            (.setName thread thread-name)
            (reset! !system nil))))
      (is (= expected (distinct @logged)) answers)
      (is (every? #{1} (vals (frequencies (filter (comp #{:warn} first) @logged)))) answers))))

(def ^:private dry-rig
  (assoc (domains/build-initial-state) :projectors {:p1 {:driver :test/dry :driver-config {}}}))

(defn- with-dry-driver
  [f]
  (let [{:keys [driver]} (rd/recording-driver {:id :test/dry :fifo {:capacity 8192 :scan-rate 30000} :keep 10})]
    (driver/register! (assoc driver :open-dry (:open driver)))
    (try
      (f)
      (finally
        (dry-run/stop!)
        (driver/unregister! :test/dry)))))

(defn- with-the-clock-and-a-laser
  [f]
  (let [engine (se/create-driver-engine (:driver (rd/recording-driver)) {} (constantly []) :id :lit)]
    (with-redefs [show-clock/tick! (fn [_ _])]
      (try
        (show-clock/start!)
        (se/start! engine)
        (f)
        (finally
          (se/stop-all! [engine])
          (show-clock/stop!))))))

(deftest what-ticks-or-sends-asks-for-real-time-and-only-the-warm-up-gives-way-test
  (doseq [[run start! expected]
          [["a show" with-the-clock-and-a-laser
            #{[:clock "show-clock"] [:sender "output-streaming-lit"]}]
           ["the warm-up" (fn [f] (with-dry-driver #(do (warm-up/start! dry-rig) (f))))
            #{[:give-way "output-streaming-warm-up"]}]
           ["the buffer calibration" (fn [f] (with-dry-driver #(do (calibration/start! dry-rig {:warm-secs 1 :secs 1} (constantly nil)) (f))))
            #{[:sender "output-streaming-buffer-calibration"] [:clock "buffer-calibration"]}]]
          :let [asked (atom #{})
                asks (fn [what] (swap! asked conj [what (str/replace (.getName (Thread/currentThread)) #"-\d+$" "")]))]]
    (with-redefs [process-priority/real-time! asks
                  process-priority/give-way! #(asks :give-way)]
      (start! #(wait/until (fn [] (= (count expected) (count @asked))) {:timeout-ms 10000})))
    (is (= expected @asked) run)))

(defn- on-a-thread
  [{:keys [this-thread base-priority]} setup!]
  (let [port (promise)
        done (promise)]
    (.start (doto (Thread. ^Runnable (fn []
                                       (let [answer (setup!)]
                                         (deliver port [(this-thread) answer])
                                         (deref done 60000 nil))))
              (.setDaemon true)))
    {:answer #(second (deref port 20000 nil))
     :port #(first (deref port 20000 nil))
     :priority #(base-priority (first (deref port 20000 nil)))
     :end! #(deliver done true)}))

(def ^:private QOS_CLASS_USER_INTERACTIVE 0x21)
(def ^:private QOS_CLASS_UTILITY 0x11)

(defn- set-qos!
  [qos-class]
  ((ffi/native-call (.defaultLookup (java.lang.foreign.Linker/nativeLinker))
                    "pthread_set_qos_class_self_np" ffi/int32 [ffi/int32 ffi/int32])
   (int qos-class) (int 0)))

(deftest ^:os-specific threads-on-a-mac-get-their-priority-as-they-start-test
  (when (= :macos os)
    (let [api (@#'macos/mac-api)
          on-one (partial on-a-thread api)
          priorities #(update-vals % (fn [{:keys [priority]}] (priority)))
          of-the-system {:ui (on-one #(set-qos! QOS_CLASS_USER_INTERACTIVE))
                         :low (on-one #(set-qos! QOS_CLASS_UTILITY))}
          untouched (on-one (fn []))
          before (priorities of-the-system)
          ordinary ((:priority untouched))
          clamped? (< ordinary 31)
          [lifted lowered] (if clamped? [ordinary ordinary] [(+ ordinary 15) (dec ordinary)])
          raised (process-priority/raise!)
          ours {:sender (on-one #(process-priority/real-time! :sender))
                :other (on-one (fn []))
                :warm-up (on-one process-priority/give-way!)}
          threads (merge of-the-system ours {:untouched untouched})
          passed? #(= 0 ((:qos-tier api) ((:port (:other ours)))))]
      (try
        (is (= {:ui 0 :low 0} (update-vals of-the-system (fn [{:keys [answer]}] (answer)))))
        (is (= {:raised? (not clamped?)} raised) "a process macOS holds low, as a CI runner's is, can't be raised")
        (is (= 97 (:sender (priorities ours))) "but its senders can be real-time")
        (is (wait/until passed? {:timeout-ms 10000}))
        (testing "a pass that took one left the others where they were"
          (is (= (merge before {:sender 97 :other lifted :untouched lifted :warm-up lowered}) (priorities threads))))
        (finally
          (run! (fn [{:keys [end!]}] (end!)) (vals threads)))))))
