(ns laser-show.input.timecode-hub-test
  (:require [clojure.test :refer [deftest is testing]]
            [laser-show.input.timecode-hub :as hub]))

(def ^:private ms 1000000)

(def ^:private now (* 10000 ms))

(defn- running-at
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

(defn- artnet [fields-seq]
  (reduce (fn [d [fields t]] (hub/step-artnet d fields t)) hub/initial-artnet fields-seq))

(def ^:private frame-ns 40000000)

(defn- tc-fields [h m s f type] {:stream-id 0 :hours h :minutes m :seconds s :frames f :type type})

(deftest artnet-timecode-test
  (testing "plan §7.2: Art-Net 4 ArtTimeCode, Type 1 (EBU, 25 fps): one packet locates, at the frame now"
    (let [d (artnet [[(tc-fields 1 2 3 10 1) now]])
          p (hub/position d now {:freewheel-ms 500.0})]
      (is (= {:h 1 :m 2 :s 3 :f 10 :drop? false} (:tc d)))
      (is (= 25 (:fps d)))
      (is (= now (:heard-ns d)))
      (is (= {:state :stopped :seconds 3723.4} (select-keys p [:state :seconds])))))
  (testing "the next frame a frame later: running from it (+0)"
    (let [d (artnet [[(tc-fields 1 2 3 10 1) now] [(tc-fields 1 2 3 11 1) (+ now frame-ns)]])
          p (hub/position d (+ now frame-ns 10000000) {:freewheel-ms 500.0})]
      (is (= :running (:state p)))
      (is (close? (+ 3723.44 0.01) (:seconds p)))))
  (testing "every Type: 0 Film 24, 1 EBU 25, 2 DF 29.97, 3 SMPTE 30"
    (doseq [[type fps drop?] [[0 24 false] [1 25 false] [2 29.97 true] [3 30 false]]]
      (let [d (artnet [[(tc-fields 0 9 59 20 type) now]])]
        (is (= fps (:fps d)) (str type))
        (is (= drop? (get-in d [:tc :drop?])) (str type)))))
  (testing "a DF packet at minute 9, second 59, frame 29, then minute 10's frame 0"
    (let [d (artnet [[(tc-fields 0 9 59 29 2) now] [(tc-fields 0 10 0 0 2) (+ now 33366700)]])]
      (is (true? (:synced? d)))
      (is (= 29.97 (:fps d)))))
  (testing "midnight: 23:59:59:24 then 00:00:00:00 runs on (a 24-hour clock)"
    (is (true? (:synced? (artnet [[(tc-fields 23 59 59 24 1) now] [(tc-fields 0 0 0 0 1) (+ now frame-ns)]])))))
  (testing "Art-Net 4 ArtTimeCode ranges: a field out of range is dropped and counted, never a frame"
    (doseq [bad [(tc-fields 1 2 3 25 1) (tc-fields 1 2 3 24 0) (tc-fields 24 0 0 0 3) (tc-fields 0 60 0 0 3)
                 (tc-fields 0 0 60 0 3) (tc-fields 0 0 0 0 4) (tc-fields 0 0 0 30 3) (tc-fields 0 1 0 0 2)
                 (assoc (tc-fields 0 0 0 0 1) :frames nil) (assoc (tc-fields 0 0 0 0 1) :hours -1)
                 (assoc (tc-fields 0 0 0 0 1) :type 1.5) (assoc (tc-fields 0 0 0 0 1) :seconds "1")]]
      (let [d (artnet [[bad now]])]
        (is (= 1 (:dropped d)) (pr-str bad))
        (is (nil? (:heard-ns d)) (pr-str bad)))))
  (testing "stream 0 only: StreamId 0 is the master"
    (let [d (artnet [[(assoc (tc-fields 1 2 3 10 1) :stream-id 1) now]])]
      (is (nil? (:heard-ns d)))
      (is (zero? (:dropped d)) "another stream isn't an error")))
  (testing "the same frame again: located, not running (a paused console)"
    (let [d (artnet [[(tc-fields 1 2 3 10 1) now] [(tc-fields 1 2 3 11 1) (+ now frame-ns)]
                     [(tc-fields 1 2 3 11 1) (+ now frame-ns frame-ns)]])]
      (is (= :stopped (:state (hub/position d (+ now frame-ns frame-ns) {:freewheel-ms 500.0}))))))
  (testing "the runtime entry point, on-artnet-tc!, reaches the hub's Art-Net source"
    (hub/reset-artnet!)
    (let [t (- (System/nanoTime) frame-ns)]
      (hub/on-artnet-tc! (tc-fields 1 2 3 10 1) t)
      (hub/on-artnet-tc! (tc-fields 1 2 3 11 1) (+ t frame-ns))
      (is (close? 3723.44 (:seconds (hub/resolve-position {:source :artnet} {:artnet (hub/artnet-decoder)} (+ t frame-ns))))))
    (hub/reset-artnet!)))
