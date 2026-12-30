(ns laser-show.services.buffer-calibration-test
  "The buffer calibration on a fake queue: a stall reaches its result, a dark
   cue doesn't, and it gives no number for a rig without a queue, while output
   is wanted, or once Stream ends it."
  (:require [clojure.test :refer [deftest is testing use-fixtures]]
            [laser-show.animation.effects.color]
            [laser-show.animation.effects.shape]
            [laser-show.backend.output-errors :as output-errors]
            [laser-show.backend.output-runtime :as output-runtime]
            [laser-show.backend.streaming-engine :as se]
            [laser-show.output.driver :as driver]
            [laser-show.output.lead-advice :as lead-advice]
            [laser-show.output.recording-driver :as rd]
            [laser-show.services.buffer-calibration :as calibration]
            [laser-show.services.dry-run :as dry-run]
            [laser-show.state.domains :as domains]
            [laser-show.state.grid :as grid]
            [laser-show.test-support.wait :as wait]))

(def ^:private driver-ids [:test/fifo :test/no-dry :test/real])

(defn- apart
  [f]
  (output-runtime/drain! 2000)
  (output-runtime/open! dry-run/cancel!)
  (output-errors/clear!)
  (try
    (f)
    (finally
      (dry-run/stop!)
      (output-runtime/drain! 2000)
      (output-runtime/open!)
      (run! driver/unregister! driver-ids))))

(use-fixtures :each apart rd/keeps-the-contract)

(defn- register-fifo!
  [opts]
  (let [rec (rd/recording-driver (merge {:id :test/fifo :fifo {:capacity 8192 :scan-rate 30000} :keep 10} opts))]
    (driver/register! (assoc (:driver rec)
                             :open (fn [_ _] (throw (ex-info "a real :open" {})))
                             :open-dry (:open (:driver rec))))
    rec))

(defn- rig-state
  [& driver-ids]
  (assoc (domains/build-initial-state)
         :projectors (into {} (map-indexed (fn [i id] [(keyword (str "p" i)) {:driver id :driver-config {}}])) driver-ids)))

(def ^:private short-times {:warm-secs 1 :secs 1})

(defn- result-of [state times]
  (deref (calibration/start! state times (constantly nil)) 30000 :timeout))

(deftest a-stall-reaches-the-result-test
  (let [rec (register-fifo! {:block-send-ms #(when (= 99 (mod % 100)) 45)})]
    (driver/register! (:driver (rd/recording-driver {:id :test/no-dry})))
    (let [began (System/currentTimeMillis)
          reports (atom [])
          {:keys [worst-ms worst-at-ms stalls] :as result} (deref (calibration/start! (-> (rig-state :test/fifo :test/fifo :test/no-dry :idn)
                                                                                          (assoc-in [:config :output :lead-ms] 20))
                                                                                      short-times #(swap! reports conj %))
                                                                  30000 :timeout)]
      (is (= [{:done-secs 0 :total-secs 2}] @reports) "one report in 5 s")
      (is (= {:outcome :measured :lasers 3 :measured 2 :left-out 1 :secs 1}
             (select-keys result [:outcome :lasers :measured :left-out :secs]))
          "IDN's laser plays along, unmeasured")
      (is (= {:verdict :too-slow :lead-ms 60 :current-ms 20} (select-keys result [:verdict :lead-ms :current-ms])))
      (is (<= 45.0 worst-ms))
      (is (<= (+ began 1000) worst-at-ms (System/currentTimeMillis)) "after the warm-up, on the wall clock")
      (is (pos? stalls))
      (is (= {} (output-runtime/registry)))
      (is (= {} (output-errors/snapshot)))
      (is (= [1 1] (map :closes (vals (rd/sessions rec))))))))

(deftest a-dark-cue-is-no-stall-test
  (let [rec (register-fifo! {})
        cues dry-run/cues
        dark-id (random-uuid)]
    (with-redefs [dry-run/cues (fn [state ids]
                                 (let [lit (first (cues state ids))]
                                   [lit {:state (assoc-in (:state lit) [:chains :cue-chains dark-id] {:items []})
                                         :key (grid/cue-key dark-id)}]))]
      (is (= :measured (:outcome (result-of (rig-state :test/fifo) short-times)))))
    (let [counts (into [] (comp (filter (comp #{:send} first)) (map second)) @(:calls rec))
          playing (drop-while zero? (drop-last se/DARK_FRAMES counts))]
      (is (< 60 (count playing)))
      (is (every? pos? playing) "it repeats the last lit picture, so its queue stays filled"))))

(deftest no-number-test
  (testing "no laser with a queue"
    (is (= {:outcome :no-queue} (result-of (rig-state :idn) short-times)))
    (is (= {:outcome :no-queue} (result-of (rig-state) short-times))))
  (testing "Stream ends it, and it doesn't start while output is wanted"
    (let [rec (register-fifo! {})
          real (rd/recording-driver {:id :test/real})
          _ (driver/register! (:driver real))
          result (calibration/start! (rig-state :test/fifo) lead-advice/standard-times (constantly nil))]
      (is (wait/until #(some pos? (keep second (filter (comp #{:send} first) @(:calls rec)))) {:timeout-ms 20000}))
      (output-runtime/submit-sync! {:a {:driver :test/real :driver-config {}}})
      (is (= {:outcome :stopped} (deref result 10000 :timeout)))
      (is (wait/until #(seq @(:frames real))))
      (is (= {:outcome :streaming} (result-of (rig-state :test/fifo) short-times)))
      (is (= 1 (count (rd/sessions rec)))))))
