(ns laser-show.input.timecode-hub-test
  (:require [clojure.test :refer [deftest is testing]]
            [laser-show.input.timecode-hub :as hub]))

(def ^:private ms 1000000)

(def ^:private now (* 10000 ms))

(defn- running-at
  "A decoder that heard its last frame heard-ago-ms before now, when the
   time was seconds."
  ([seconds] (running-at seconds 0))
  ([seconds heard-ago-ms]
   (let [t (- now (* heard-ago-ms ms))]
     {:synced? true :heard-ns t :anchor-ns t :anchor-seconds seconds :fps 25 :direction :forward})))

(defn- close? [a b] (< (Math/abs (- (double a) (double b))) 1e-9))

(deftest source-selection-test
  (testing "plan §7.2: the picked source drives, whatever the others receive"
    (let [positions {:mtc (running-at 10.0) :ltc (running-at 50.0)}]
      (is (close? 10.0 (:seconds (hub/resolve-position {:source :mtc :offset-ms 0} positions now))))
      (is (= :mtc (:source (hub/resolve-position {:source :mtc :offset-ms 0} positions now))))
      (is (close? 50.0 (:seconds (hub/resolve-position {:source :ltc :offset-ms 0} positions now))))
      (is (= :ltc (:source (hub/resolve-position {:source :ltc} positions now))))))
  (testing "a source not heard is stopped with no position: a chased show stays dark"
    (is (= {:state :stopped :seconds nil}
           (select-keys (hub/resolve-position {:source :ltc} {:mtc (running-at 10.0)} now) [:state :seconds])))))

(deftest offset-and-freewheel-test
  (testing "+ runs the show earlier"
    (is (close? 50.04 (:seconds (hub/resolve-position {:source :ltc :offset-ms 40} {:ltc (running-at 50.0)} now)))))
  (testing "never below 0"
    (is (= 0.0 (:seconds (hub/resolve-position {:source :ltc :offset-ms -40} {:ltc (running-at 0.02)} now)))))
  (testing "the offset reaches the readout's timecode"
    (is (= {:h 0 :m 0 :s 50 :f 1 :drop? false}
           (:tc (hub/resolve-position {:source :ltc :offset-ms 40} {:ltc (running-at 50.0)} now)))))
  (testing "freewheel is the saved time"
    (is (= :freewheel (:state (hub/resolve-position {:source :ltc :freewheel-ms 2000} {:ltc (running-at 50.0 1500)} now))))
    (is (= :stopped (:state (hub/resolve-position {:source :ltc :freewheel-ms 1000} {:ltc (running-at 50.0 1500)} now)))))
  (testing "ranges: offset -500..500 ms, freewheel 0.5..5 s"
    (is (close? 50.5 (:seconds (hub/resolve-position {:source :ltc :offset-ms 9000} {:ltc (running-at 50.0)} now))))
    (is (= :freewheel (:state (hub/resolve-position {:source :ltc :freewheel-ms 100} {:ltc (running-at 50.0 400)} now))))
    (is (= :stopped (:state (hub/resolve-position {:source :ltc :freewheel-ms 60000} {:ltc (running-at 50.0 5500)} now))))))

(deftest bad-config-reads-defaults-test
  (let [positions {:artnet (running-at 5.0) :mtc (running-at 7.0 400)}]
    (testing "plan §7.2: a bad offset reads 0, a bad freewheel 500 ms"
      (is (close? 5.0 (:seconds (hub/resolve-position {:source :artnet :offset-ms "x" :freewheel-ms ##NaN} positions now))))
      (is (= :freewheel (:state (hub/resolve-position {:source :mtc :offset-ms ##Inf :freewheel-ms "5"} positions now))))
      (is (= :stopped (:state (hub/resolve-position {:source :mtc :freewheel-ms ##NaN}
                                                    {:mtc (running-at 7.0 600)} now)))))
    (testing "an unknown or missing source reads MIDI timecode"
      (is (= :mtc (:source (hub/resolve-position {:source :sacn} positions now))))
      (is (= :mtc (:source (hub/resolve-position nil positions now))))
      (is (close? 7.0 (:seconds (hub/resolve-position {} {:mtc (running-at 7.0)} now)))))))

(deftest status-names-its-source-and-level-test
  (let [pos (hub/resolve-position {:source :ltc} {:ltc (assoc (running-at 50.0) :level :ok)} now)
        status (hub/mirror-status nil pos 1000)]
    (is (= {:source :ltc :state :running :fps 25 :text "00:00:50:00" :level :ok :at-ms 1000} status))
    (testing "a new level or source is written at once"
      (is (= :low (:level (hub/mirror-status status (assoc pos :level :low) 1001))))
      (is (= :mtc (:source (hub/mirror-status status (assoc pos :source :mtc) 1001)))))
    (testing "an unchanged one is the same map"
      (is (identical? status (hub/mirror-status status pos 1050))))))
