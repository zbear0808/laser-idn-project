(ns laser-show.profiling.jfr-profiler-test
  (:require [clojure.test :refer [deftest is testing]]
            [idn-mock.receiver :as dac]
            [idn-mock.wire :as wire]
            [laser-show.animation.frame :as frame]
            [laser-show.idn.driver :as idn-driver]
            [laser-show.idn.output-config :as output-config]
            [laser-show.profiling.frame-profiler :as profiler]
            [laser-show.profiling.jfr-profiler :as jfr])
  (:import [java.io File]
           [jdk.jfr Recording ValueDescriptor]
           [jdk.jfr.consumer RecordedEvent RecordingFile]))

(defn- event-map
  [^RecordedEvent e]
  (into {:event (.getName (.getEventType e))}
        (map (fn [^ValueDescriptor d] [(keyword (.getName d)) (.getValue e (.getName d))]))
        (.getFields e)))

(defn- recorded
  [f]
  (let [file (File/createTempFile "jfr-profiler" ".jfr")]
    (try
      (with-open [r (Recording.)]
        (.start r)
        (f)
        (.stop r)
        (.dump r (.toPath file)))
      (filterv #(.startsWith ^String (:event %) "laser_show.")
               (map event-map (RecordingFile/readAllEvents (.toPath file))))
      (finally
        (.delete file)))))

(defn- fields [event & ks]
  (mapv event ks))

(deftest events-need-no-setup-test
  (let [ring (profiler/send-ring :test/jfr :p1 "JFR")
        before (System/nanoTime)
        events (recorded (fn []
                           (is (jfr/on? jfr/tick-event))
                           (profiler/record-tick! 7 100 250)
                           (profiler/record-send! ring 7 300 20 30 360 25000)
                           (profiler/record-send! ring nil 400 20 30 460 nil)
                           (jfr/emit! jfr/render-event [90 260 2])))
        after (System/nanoTime)
        named (group-by :event events)]
    (is (= [[7 100 250]] (map #(fields % :tick :startNs :publishedNs) (named "laser_show.Tick"))))
    (is (= [["p1" "jfr" 7 300 20 30 360 25000] ["p1" "jfr" -1 400 20 30 460 -1]]
           (map #(fields % :projector :driver :tick :takenNs :frameNs :sendNs :sentNs :queuedUs) (named "laser_show.Send")))
        "a send with no tick and no device queue has -1 for each")
    (is (= [[90 260 2]] (map #(fields % :renderNs :points :effects) (named "laser_show.Render"))))
    (is (every? #(<= before (:emittedNs %) after) events) "on System/nanoTime")
    (is (not (jfr/on? jfr/tick-event)) "the recording is over")))

(deftest a-failed-event-never-throws-test
  (is (= [] (recorded #(jfr/emit! jfr/tick-event ["not a number" 1 2]))))
  (testing "an event that can't be made is off, so no send or tick meets its failure"
    (let [broken (delay (#'jfr/kind "laser_show.Broken" [["not a field name" Long/TYPE]]))]
      (is (nil? @broken))
      (is (= [] (recorded #(is (not (jfr/on? broken)))))))))

(deftest a-packet-event-names-the-datagram-sent-test
  (let [fake (dac/start!)
        {:keys [open send-frame! close!]} idn-driver/driver
        session (open {:host "127.0.0.1" :port (:port fake) :channel-id 0 :service-id 0
                       :output-config output-config/standard-config}
                      {:id :p1 :scan-rate 25000 :fps 60})
        lit (frame/from-vectors [[-0.5 0.0 0.0 0.0 0.0] [0.5 0.0 1.0 1.0 1.0]])]
    (try
      (send-frame! session lit {:tick 40})
      (let [packets (recorded (fn []
                                (send-frame! session lit {:tick 41})
                                (send-frame! session lit nil)))]
        (is (dac/wait-for! #(= 3 @(:arrived fake)) 2000))
        (let [arrived (rest (wire/decode-all @(:received fake)))]
          (testing "its ports and sequence number are the datagram's"
            (is (= (map (fn [m] [(:port m) (:port fake) (:seq m)]) arrived)
                   (map #(fields % :fromPort :toPort :sequence) packets))))
          (is (= [["p1" 41] ["p1" -1]] (map #(fields % :projector :tick) packets)))
          (is (every? #(<= (:encodeNs %) (:socketNs %) (:sentNs %)) packets))
          (is (every? true? (map (fn [p a] (<= (:socketNs p) (:ns a))) packets arrived)) "sent before it arrived")))
      (finally
        (close! session)
        (dac/stop! fake)))))
