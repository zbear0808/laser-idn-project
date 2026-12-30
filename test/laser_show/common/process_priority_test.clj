(ns laser-show.common.process-priority-test
  (:require [clojure.test :refer [deftest is testing use-fixtures]]
            [clojure.tools.logging :as log]
            [laser-show.backend.output-errors :as output-errors]
            [laser-show.backend.streaming-engine :as se]
            [laser-show.common.app-dirs :as app-dirs]
            [laser-show.common.process-priority :as process-priority]
            [laser-show.output.recording-driver :as rd]
            [laser-show.services.show-clock :as show-clock]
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

(defn- with-senders
  [f]
  (let [engine (fn [id] (se/create-driver-engine (:driver (rd/recording-driver)) {} (constantly []) :id id))
        [lit dry] (map engine [:lit :dry])]
    (with-redefs [show-clock/tick! (fn [_ _])]
      (try
        (show-clock/start!)
        (se/start! lit)
        (output-errors/without-reports (se/start! dry))
        (f)
        (finally
          (se/stop-all! [lit dry])
          (show-clock/stop!))))))

(deftest the-clock-and-the-senders-ask-for-real-time-and-the-warm-ups-give-way-test
  (let [asked (atom #{})
        asks (fn [what] #(swap! asked conj [what (.getName (Thread/currentThread))]))]
    (with-redefs [process-priority/real-time! (asks :real-time)
                  process-priority/give-way! (asks :give-way)]
      (with-senders #(wait/until (fn [] (= 3 (count @asked))) {:timeout-ms 5000})))
    (is (= #{[:real-time "show-clock"] [:real-time "output-streaming-lit"] [:give-way "output-streaming-dry"]} @asked))))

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
