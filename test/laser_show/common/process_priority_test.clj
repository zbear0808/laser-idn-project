(ns laser-show.common.process-priority-test
  (:require [clojure.string :as str]
            [clojure.test :refer [deftest is testing use-fixtures]]
            [clojure.tools.logging :as log]
            [laser-show.backend.streaming-engine :as se]
            [laser-show.common.app-dirs :as app-dirs]
            [laser-show.common.process-priority :as process-priority]
            [laser-show.output.driver :as driver]
            [laser-show.output.recording-driver :as rd]
            [laser-show.services.buffer-calibration :as calibration]
            [laser-show.services.dry-run :as dry-run]
            [laser-show.services.show-clock :as show-clock]
            [laser-show.services.warm-up :as warm-up]
            [laser-show.state.domains :as domains]
            [laser-show.test-support.wait :as wait]))

(def ^:private !mac @#'process-priority/!mac)

(use-fixtures :each (fn [f] (try (f) (finally (reset! !mac nil)))))

(def ^:private os (:os (app-dirs/platform)))

(deftest raise-asks-windows-and-macos-and-leaves-other-systems-alone-test
  (is (= ({:windows {:raised? true :unthrottled? true}
           :macos {:raised? true}} os)
         (process-priority/raise!))))

(deftest raise-that-cannot-reach-the-system-starts-the-app-anyway-test
  (doseq [other (disj #{:windows :macos} os)]
    (with-redefs [app-dirs/platform (constantly {:os other :arch :x86-64})]
      (is (nil? (process-priority/raise!)) other)
      (is (nil? (process-priority/real-time!)) other))))

(deftest a-refusal-by-macos-is-logged-once-and-throws-nothing-test
  (doseq [[refusal answer] {"an error code" (constantly false)
                            "a throw" (fn [_] (throw (IllegalStateException. "test: refused")))}
          :let [logged (atom [])]]
    (with-redefs [app-dirs/platform (constantly {:os :macos :arch :aarch64})
                  process-priority/mac-api (constantly {:this-thread (constantly 1)
                                                        :base-priority (constantly 31)
                                                        :lift! (constantly true)
                                                        :make-real-time! answer
                                                        :each-thread! (fn [f] (f 1))})
                  log/log* (fn [_ level _ _] (swap! logged conj level))]
      (process-priority/raise!)
      (dotimes [_ 3] (process-priority/real-time!)))
    (is (= [:info :warn] @logged) refusal)))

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
            #{[:real-time "show-clock"] [:real-time "output-streaming-lit"]}]
           ["the warm-up" (fn [f] (with-dry-driver #(do (warm-up/start! dry-rig) (f))))
            #{[:give-way "output-streaming-warm-up"]}]
           ["the buffer calibration" (fn [f] (with-dry-driver #(do (calibration/start! dry-rig {:warm-secs 1 :secs 1} (constantly nil)) (f))))
            #{[:real-time "output-streaming-buffer-calibration"] [:real-time "buffer-calibration"]}]]
          :let [asked (atom #{})
                asks (fn [what] #(swap! asked conj [what (str/replace (.getName (Thread/currentThread)) #"-\d+$" "")]))]]
    (with-redefs [process-priority/real-time! (asks :real-time)
                  process-priority/give-way! (asks :give-way)]
      (start! #(wait/until (fn [] (= (count expected) (count @asked))) {:timeout-ms 10000})))
    (is (= expected @asked) run)))

(defn- on-a-thread
  [setup!]
  (let [port (promise)
        done (promise)]
    (.start (Thread. ^Runnable (fn []
                                 (setup!)
                                 (deliver port ((:this-thread @!mac)))
                                 (deref done 20000 nil))))
    {:priority #((:base-priority @!mac) (deref port 5000 nil))
     :end! #(deliver done true)}))

(defn- to-background!
  []
  (let [int32 @#'process-priority/int32
        QOS_CLASS_BACKGROUND 0x09]
    ((@#'process-priority/native-call (.defaultLookup (java.lang.foreign.Linker/nativeLinker))
                                      "pthread_set_qos_class_self_np" int32 [int32 int32])
     (int QOS_CLASS_BACKGROUND) (int 0))))

(deftest ^:os-specific threads-on-a-mac-get-their-priority-as-they-start-test
  (when (= :macos os)
    (process-priority/raise!)
    (let [threads {:sender (on-a-thread process-priority/real-time!)
                   :other (on-a-thread (fn []))
                   :warm-up (on-a-thread process-priority/give-way!)
                   :background (on-a-thread to-background!)}
          priorities #(update-vals threads (fn [{:keys [priority]}] (priority)))]
      (try
        (is (= 97 (:sender (priorities))))
        (wait/until #(= 46 (:other (priorities))) {:timeout-ms 5000})
        (testing "a pass that raised one left the others where they were"
          (is (= {:sender 97 :other 46 :warm-up 30 :background 4} (priorities))))
        (finally
          (run! (fn [{:keys [end!]}] (end!)) (vals threads)))))))
