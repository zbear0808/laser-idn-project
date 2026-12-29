(ns laser-show.output.loopback-test
  "The built-in drivers' :open-dry: a dry session sends what a real one does,
   byte for byte, to a loopback socket of its own, whatever address its config has."
  (:require [clojure.test :refer [deftest is testing]]
            [laser-show.animation.frame :as frame]
            [laser-show.common.timing :as timing]
            [laser-show.idn.driver :as idn-driver]
            [laser-show.idn.output-config :as output-config]
            [laser-show.output.lsps :as lsps])
  (:import [java.net DatagramPacket DatagramSocket InetAddress]))

(def ^:private ctx {:id :dry :scan-rate 30000 :fps 60 :cancelled? (constantly false)})

(defn- frame-of
  [n]
  (frame/from-vectors (for [i (range n)]
                        (into [(- (/ (* 2.0 i) n) 1.0) 0.5]
                              (nth [[0.0 0.0 0.0] [1.0 0.0 0.0] [0.0 1.0 0.0] [0.0 0.0 1.0] [0.3 0.6 0.9]] (mod i 5))))))

(def ^:private frames [(frame-of 2) [] (frame-of 300) (frame-of 5)])

(defn- datagram [^DatagramSocket socket]
  (let [data (byte-array 65535)
        packet (DatagramPacket. data (alength data))]
    (.setSoTimeout socket 2000)
    (.receive socket packet)
    (vec (take (.getLength packet) data))))

(defn- sent
  [{:keys [send-frame! close!]} session receiver]
  (let [results (mapv #(send-frame! session % nil) frames)
        packets (reduce + (map :transfers results))]
    {:results results
     :bytes (vec (repeatedly packets #(datagram receiver)))
     :closed (do (close! session)
                 [(.isClosed ^DatagramSocket (:socket session)) (some-> ^DatagramSocket (:sink session) .isClosed)])}))

(deftest a-dry-session-sends-a-real-ones-bytes-to-this-machine-only-test
  (with-redefs [timing/nanotime (fn ^long [] 0)]
    (doseq [[driver config] [[idn-driver/driver {:channel-id 0 :service-id 0 :output-config output-config/standard-config}]
                             [lsps/driver {}]]]
      (testing (:id driver)
        (with-open [receiver (DatagramSocket. 0 (InetAddress/getLoopbackAddress))]
          (let [real (sent driver ((:open driver) (assoc config :host "127.0.0.1" :port (.getLocalPort receiver)) ctx) receiver)]
            (is (= [true nil] (:closed real)))
            (doseq [given [{} (assoc config :host "192.0.2.7" :port (.getLocalPort receiver))
                           (assoc config :host "no such host")]]
              (let [session ((:open-dry driver) given ctx)
                    ^DatagramSocket sink (:sink session)]
                (is (.isLoopbackAddress (.getLocalAddress sink)))
                (is (= (assoc real :closed [true true]) (sent driver session sink)) (pr-str given))))))))))
