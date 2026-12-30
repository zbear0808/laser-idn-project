(ns laser-show.services.warm-up-test
  "The warm-up plays lit frames through real engines, so what these hold first is
   that none can reach a laser: only :open-dry is called, with no address, and the
   rig's own addresses get nothing. Then that it shows nowhere in the app and ends."
  (:require [clojure.string :as str]
            [clojure.test :refer [deftest is testing use-fixtures]]
            [laser-show.animation.effects.color]
            [laser-show.animation.effects.shape]
            [laser-show.animation.frame :as frame]
            [laser-show.animation.show-time :as show-time]
            [laser-show.backend.output-errors :as output-errors]
            [laser-show.backend.output-runtime :as output-runtime]
            [laser-show.idn.output-config :as output-config]
            [laser-show.output.driver :as driver]
            [laser-show.output.recording-driver :as rd]
            [laser-show.profiling.frame-profiler :as profiler]
            [laser-show.services.dry-run :as dry-run]
            [laser-show.services.offline-render :as offline-render]
            [laser-show.services.warm-up :as warm-up]
            [laser-show.state.core :as state]
            [laser-show.state.domains :as domains]
            [laser-show.test-support.wait :as wait])
  (:import [java.net DatagramPacket DatagramSocket InetAddress SocketTimeoutException]))

(def ^:private driver-ids [:test/dry :test/no-dry :test/fails :test/real])

(defn- apart
  [f]
  (output-runtime/drain! 2000)
  (output-runtime/open!)
  (output-errors/clear!)
  (try
    (f)
    (finally
      (dry-run/stop!)
      (output-runtime/drain! 2000)
      (output-runtime/open!)
      (run! driver/unregister! driver-ids))))

(use-fixtures :each apart rd/keeps-the-contract)

(def ^:private fields
  [{:key :host :label "Host" :type :host}
   {:key :key-table :label "Key table" :type :string}
   {:key :port :label "Port" :type :int}
   {:key :display-time :label "Display time" :type :choice :options [[:immediate "Immediate"]]}
   {:key :fast? :label "Fast" :type :boolean}])

(def ^:private config
  {:host "192.0.2.7" :key-table "/keys/fb4.bin" :port 3348 :display-time :immediate :fast? false :mac "00:11:22:33:44:55"})

(defn- register-dry!
  [id rec opened]
  (driver/register!
   (assoc (:driver rec)
          :id id
          :fields fields
          :open (fn [_ _] (swap! opened conj id) (throw (ex-info "a real :open" {})))
          :open-dry (:open (:driver rec)))))

(defn- rig-state
  [projectors]
  (assoc (domains/build-initial-state) :projectors projectors))

(defn- warm-up-threads []
  (into [] (comp (map #(.getName ^Thread %)) (filter #(re-find #"warm-up|dry-run" %))) (keys (Thread/getAllStackTraces))))

(defn- ended? []
  (wait/until #(empty? (warm-up-threads)) {:timeout-ms 20000}))

(defn- playing-cues
  [n f]
  (let [cues dry-run/cues]
    (with-redefs [dry-run/cues (fn [state ids] (take n (cycle (cues state ids))))]
      (f))))

(def ^:private endless 100000)

(deftest dry-config-withholds-what-can-name-a-device-test
  (is (= {:port 3348 :display-time :immediate :fast? false} (dry-run/dry-config {:id :test/dry :fields fields} config))
      "no :host, no :string, no key without a field")
  (is (= {:port 7255 :service-id 2 :output-config (output-config/make-config 16 16)}
         (dry-run/dry-config (driver/lookup :idn)
                             (second (driver/projector-config {:host "192.0.2.7" :service-id 2
                                                               :output-config {:color-bit-depth 16 :xy-bit-depth 16}}))))
      "IDN's bit depths, which choose its encoder"))

(deftest output-kinds-are-what-the-rig-uses-test
  (let [kinds (fn [projectors] (mapv (juxt (comp :id :driver) :config) (warm-up/output-kinds projectors)))
        lsps {:driver :lsps :driver-config {:host "192.0.2.7"}}
        dry-lsps [:lsps {:port 7266 :max-packet-bytes 1400 :listen-replies? false}]]
    (is (= [dry-lsps] (kinds {:a lsps :b (assoc-in lsps [:driver-config :host] "192.0.2.8")})) "two alike are one")
    (is (= [dry-lsps] (kinds {:a lsps :b {:host "192.0.2.9" :enabled? false} :c {:driver :test/not-installed}})))
    (is (= [:idn] (mapv first (kinds {})) (mapv first (kinds {:c {:driver :test/not-installed}}))) "else IDN alone")))

(deftest only-open-dry-is-called-and-nothing-shows-test
  (let [rec (rd/recording-driver {:id :test/dry :fail-send? #(= 40 %)})
        opened (atom [])
        laser (fn [id] {:driver id :driver-config config})
        errors-seen (atom #{})]
    (register-dry! :test/dry rec opened)
    (register-dry! :test/fails (rd/recording-driver {:id :test/fails :fail-open? (constantly true)}) opened)
    (driver/register! (assoc (:driver (rd/recording-driver {:id :test/no-dry}))
                             :open (fn [_ _] (swap! opened conj :test/no-dry) (throw (ex-info "a real :open" {})))))
    (state/init-state! (rig-state {:a (laser :test/dry) :b (laser :test/fails) :c (laser :test/no-dry)}))
    (let [before (state/get-raw-state)
          tick (show-time/latest)]
      (playing-cues 6
       (fn []
         (warm-up/start! before)
         (is (wait/until #(do (swap! errors-seen into (keys (output-errors/snapshot)))
                              (empty? (warm-up-threads)))
                         {:timeout-ms 20000})
             "it ends by itself")))
      (is (= [] @opened) "no driver's :open")
      (is (= #{{:port 3348 :display-time :immediate :fast? false}}
             (into #{} (keep (fn [[call given]] (when (= :open call) given))) @(:calls rec))))
      (is (= (/ warm-up/SESSIONS 2) (count (rd/sessions rec))) "half of the sessions, the other half's driver failing")
      (is (every? #(= 1 (:closes %)) (vals (rd/sessions rec))))
      (is (some #(and (frame/frame? %) (offline-render/lit? %)) @(:frames rec)) "lit frames")
      (testing "and the app doesn't see it"
        (is (= #{} @errors-seen) "not the failed opens, nor the failed send")
        (is (identical? before (state/get-raw-state)))
        (is (identical? tick (show-time/latest)))
        (is (= {} (output-runtime/registry)))
        (is (nil? (output-runtime/status)))
        (is (not-any? #(str/includes? (str (:projector-id %)) "warm-up") (profiler/send-samples)))))))

(deftest the-rigs-own-addresses-get-nothing-test
  (with-open [socket (DatagramSocket. 0 (InetAddress/getLoopbackAddress))]
    (let [port (.getLocalPort socket)]
      (playing-cues 6
       (fn []
         (let [rig (rig-state {:a {:host "127.0.0.1" :port port}
                               :b {:driver :lsps :driver-config {:host "127.0.0.1" :port port}}})]
           (is (= [:idn :lsps] (mapv (comp :id :driver) (warm-up/output-kinds (:projectors rig)))) "a dry session of each plays")
           (warm-up/start! rig)
           (is (ended?)))))
      (.setSoTimeout socket 100)
      (is (thrown? SocketTimeoutException (.receive socket (DatagramPacket. (byte-array 10) 10)))))))

(deftest output-wanted-ends-it-without-waiting-test
  (let [dry (rd/recording-driver {:id :test/dry :block-close-ms 400})
        real (rd/recording-driver {:id :test/real})
        opened (atom [])
        laser {:a {:driver :test/real :driver-config {}}}
        lit? #(pos? (count @(:frames %)))]
    (register-dry! :test/dry dry opened)
    (driver/register! (:driver real))
    (output-runtime/open! dry-run/cancel!)
    (playing-cues endless
     (fn []
       (warm-up/start! (rig-state {:a {:driver :test/dry :driver-config config}}))
       (is (wait/until #(lit? dry) {:timeout-ms 10000}))
       (output-runtime/submit-sync! laser)
       (is (wait/until #(lit? real)))
       (is (seq (warm-up-threads)) "the rig's laser streams while the dry sessions still close")
       (is (ended?))
       (testing "started while output is wanted, it plays nothing"
         (let [sessions (count (rd/sessions dry))]
           (warm-up/start! (rig-state {:a {:driver :test/dry :driver-config config}}))
           (is (ended?))
           (is (= sessions (count (rd/sessions dry))))))))))

(deftest stop-leaves-no-thread-test
  (let [rec (rd/recording-driver {:id :test/dry :block-close-ms 100})]
    (register-dry! :test/dry rec (atom []))
    (playing-cues endless
     (fn []
       (warm-up/start! (rig-state {:a {:driver :test/dry :driver-config config}}))
       (is (wait/until #(pos? (count @(:frames rec))) {:timeout-ms 10000}))
       (dry-run/stop!)
       (is (= [] (warm-up-threads)))
       (is (every? #(= 1 (:closes %)) (vals (rd/sessions rec))))
       (dry-run/stop!)))))
