(ns laser-show.djlink.decks-test
  "The CDJ decks as data: the deck rule, capabilities from what a deck
   sends, and a deck's position
   between updates."
  (:require [clojure.test :refer [deftest is testing]]
            [laser-show.djlink.decks :as decks]
            [laser-show.input.djlink-fixtures :as fx]))

(defn- deck
  [n & {:as kvs}]
  (merge {:player n :loaded? true :playing? false :on-air? false :master? false
          :caps {:precise? true :metadata? true :beats? true}}
         kvs))

(defn- decks-of [& ds]
  (into {} (map (juxt :player identity)) ds))

(deftest driving-rule-test
  (testing "the tempo master, playing with a show"
    (is (= 1 (decks/driving (decks-of (deck 1 :playing? true :master? true :show-id :a)
                                      (deck 2 :playing? true :show-id :b))
                            false))))
  (testing "the master moved to 2"
    (is (= 2 (decks/driving (decks-of (deck 1 :playing? true :show-id :a)
                                      (deck 2 :playing? true :master? true :show-id :b))
                            false))))
  (testing "the master has no show: the newest playing deck with one"
    (is (= 1 (decks/driving (decks-of (deck 1 :playing? true :show-id :a :started-at 10)
                                      (deck 2 :playing? true :master? true :show-id nil))
                            false))))
  (testing "with a mixer and no master playing, the on-air deck"
    (is (= 2 (decks/driving (decks-of (deck 1 :playing? true :on-air? false :show-id :a)
                                      (deck 2 :playing? true :on-air? true :show-id :b :started-at 5))
                            true))))
  (testing "nobody playing"
    (is (nil? (decks/driving (decks-of (deck 1 :show-id :a :master? true) (deck 2 :show-id :b)) true))))
  (testing "a paused master gives way to the newest playing deck"
    (is (= 3 (decks/driving (decks-of (deck 1 :master? true :show-id :a)
                                      (deck 2 :playing? true :show-id :b :started-at 10)
                                      (deck 3 :playing? true :show-id :c :started-at 20))
                            false))))
  (testing "ties go to the lower player"
    (is (= 2 (decks/driving (decks-of (deck 3 :playing? true :show-id :c :started-at 7)
                                      (deck 2 :playing? true :show-id :b :started-at 7))
                            false))))
  (testing "no decks"
    (is (nil? (decks/driving {} false)))))

(deftest no-mixer-ignores-on-air-test
  (let [ds (decks-of (deck 1 :playing? true :on-air? false :show-id :a :started-at 20)
                     (deck 2 :playing? true :on-air? true :show-id :b :started-at 5))]
    (testing "no DJM: every deck counts as on air, so the newest start wins"
      (is (= 1 (decks/driving ds false))))
    (testing "a DJM: only the on-air deck"
      (is (= 2 (decks/driving ds true))))
    (testing "a DJM and nothing on air: nobody drives"
      (is (nil? (decks/driving (decks-of (deck 1 :playing? true :show-id :a)) true))))))

(deftest no-metadata-never-drives-test
  (testing "a deck without a show never drives"
    (is (nil? (decks/driving (decks-of (deck 1 :playing? true :master? true)) false))))
  (testing "deck-from-status: no metadata, no track"
    (let [d (decks/deck-from-status (fx/status 2 :playing? true) nil nil nil)]
      (is (nil? (:track d)))
      (is (false? (get-in d [:caps :metadata?])))
      (is (true? (:loaded? d))))))

(deftest caps-from-what-deck-sends-test
  (testing "a CDJ-3000: precise positions, beats, metadata"
    (let [snapshot (-> decks/empty-snapshot
                       (decks/step-status (fx/status 1 :model "CDJ-3000") 0)
                       (decks/step-metadata 1 (fx/strobe-metadata 1))
                       (decks/step-beat 1)
                       (decks/step-precise 1))
          d (get (decks/decks snapshot {}) 1)]
      (is (= {:precise? true :metadata? true :beats? true} (:caps d)))
      (is (= :exact (decks/quality (:caps d))))))
  (testing "an NXS2: beats and metadata, positions from beats only"
    (let [snapshot (-> decks/empty-snapshot
                       (decks/step-status (fx/status 2 :model "CDJ-2000NXS2") 0)
                       (decks/step-metadata 2 (fx/strobe-metadata 2))
                       (decks/step-beat 2))
          d (get (decks/decks snapshot {2 (fx/position :ms 1000 :precise? false)}) 2)]
      (is (= {:precise? false :metadata? true :beats? true} (:caps d)))
      (is (= :beat-estimated (decks/quality (:caps d))))))
  (testing "a OneLibrary-only player: tempo and play state, no metadata"
    (let [d (get (decks/decks (decks/step-status decks/empty-snapshot (fx/status 3 :model "CDJ-3000X") 0) {}) 3)]
      (is (= {:precise? false :metadata? false :beats? false} (:caps d)))
      (is (nil? (decks/quality (:caps d))))
      (is (nil? (:track d)))))
  (testing "a precise position entry counts as precise before the listener noted it"
    (is (:precise? (decks/caps (fx/status 1) nil (fx/position :precise? true)))))
  (testing "the model name changes nothing"
    (let [as (fn [model] (:caps (decks/deck-from-status (fx/status 1 :model model) (fx/strobe-metadata 1) nil nil)))]
      (is (= (as "CDJ-3000") (as "XDJ-RX2") (as "Something New"))))))

(deftest bpm-is-the-playing-tempo-test
  (let [bpm (fn [& {:as kvs}]
              (:bpm (decks/deck-from-status (merge (fx/status 1) kvs) (fx/strobe-metadata 1) nil nil)))]
    (testing "the track's BPM x pitch, to 0.1"
      (is (= 128.0 (bpm)))
      (is (= 135.7 (bpm :pitch 1.06)) "135.68")
      (is (= 117.8 (bpm :pitch 0.92)) "117.76")
      (is (= 256.0 (bpm :pitch 2.0)) "+100 %, the fastest a player goes")
      (is (= 135.7 (bpm :pitch 1.06 :playing? false)) "paused"))
    (testing "what isn't known is nil"
      (doseq [kvs [{:bpm nil} {:bpm 0.0} {:bpm -1.28} {:bpm ##NaN} {:bpm ##Inf} {:bpm "128"}
                   {:pitch nil} {:pitch 0.0} {:pitch -1.0} {:pitch 2.01} {:pitch 16.0} {:pitch ##NaN} {:pitch ##Inf}
                   {:pitch "1"} {:pitch 0.0001} {:loaded? false}]]
        (is (nil? (:bpm (decks/deck-from-status (merge (fx/status 1) kvs) nil nil nil))) (pr-str kvs))))
    (testing "a player that names no track still has a tempo"
      (is (= 128.0 (:bpm (decks/deck-from-status (fx/status 3) nil nil nil)))))))

(deftest unsupported-model-warning-test
  (is (re-find #"XDJ-RX2 isn't supported" (decks/unsupported-warning "XDJ-RX2")))
  (is (some? (decks/unsupported-warning "XDJ-RX")))
  (is (nil? (decks/unsupported-warning "XDJ-RX3")))
  (is (nil? (decks/unsupported-warning "CDJ-3000")))
  (is (nil? (decks/unsupported-warning nil))))

(deftest track-identity-and-new-track-test
  (testing "identity holds only what is known, and never the rekordbox id"
    (let [snapshot (-> decks/empty-snapshot
                       (decks/step-status (fx/status 1) 0)
                       (decks/step-metadata 1 (fx/strobe-metadata 1))
                       (decks/step-signature 1 "a3f"))]
      (is (= {:title "Strobe" :artist "deadmau5" :duration-ms 637000 :signature "a3f"}
             (:track (get (decks/decks snapshot {}) 1))))
      (testing "another track drops the old metadata and signature"
        (let [d (get (decks/decks (decks/step-status snapshot (fx/status 1 :source [1 "USB_SLOT" 42]) 1) {}) 1)]
          (is (nil? (:track d)))))
      (testing "unloaded: no track, not playing"
        (let [d (get (decks/decks (decks/step-status snapshot (fx/status 1 :loaded? false :playing? true) 1) {}) 1)]
          (is (nil? (:track d)))
          (is (false? (:playing? d))))))))

(deftest metadata-before-its-status-test
  (testing "beat-link can deliver a new track's metadata before the status that loads it"
    (let [new-metadata (assoc (fx/strobe-metadata 1) :source [3 "USB_SLOT" 42])
          before (-> decks/empty-snapshot
                     (decks/step-status (fx/status 1 :source [1 "USB_SLOT" 41]) 0)
                     (decks/step-metadata 1 (assoc (fx/strobe-metadata 1) :title "Old" :source [1 "USB_SLOT" 41]))
                     (decks/step-signature 1 "old-sig")
                     (decks/step-metadata 1 new-metadata)
                     (decks/step-signature 1 "new-sig"))]
      (is (nil? (:track (get (decks/decks before {}) 1)))
          "metadata for another track than the status's names no track")
      (let [d (get (decks/decks (decks/step-status before (fx/status 1 :source [3 "USB_SLOT" 42]) 1) {}) 1)]
        (is (= {:title "Strobe" :artist "deadmau5" :duration-ms 637000 :signature "new-sig"} (:track d))
            "the status for that track keeps its metadata and signature"))))
  (testing "new metadata drops the last track's signature"
    (let [snapshot (-> decks/empty-snapshot
                       (decks/step-status (fx/status 1 :source [1 "USB_SLOT" 41]) 0)
                       (decks/step-metadata 1 (assoc (fx/strobe-metadata 1) :source [1 "USB_SLOT" 41]))
                       (decks/step-signature 1 "old-sig")
                       (decks/step-metadata 1 (assoc (fx/strobe-metadata 1) :source [1 "USB_SLOT" 42]))
                       (decks/step-status (fx/status 1 :source [1 "USB_SLOT" 42]) 1))]
      (is (= {:title "Strobe" :artist "deadmau5" :duration-ms 637000} (:track (get (decks/decks snapshot {}) 1))))))
  (testing "a status for yet another track still drops metadata keyed to the last one"
    (let [snapshot (-> decks/empty-snapshot
                       (decks/step-status (fx/status 1 :source [1 "USB_SLOT" 41]) 0)
                       (decks/step-metadata 1 (assoc (fx/strobe-metadata 1) :source [1 "USB_SLOT" 41]))
                       (decks/step-status (fx/status 1 :source [1 "USB_SLOT" 43]) 1))]
      (is (nil? (get-in snapshot [:players 1 :metadata]))))))

(deftest started-at-test
  (let [s1 (decks/step-status decks/empty-snapshot (fx/status 1) 100)
        s2 (decks/step-status s1 (fx/status 1 :playing? true) 200)
        s3 (decks/step-status s2 (fx/status 1 :playing? true) 300)
        s4 (decks/step-status s3 (fx/status 1 :playing? false) 400)
        s5 (decks/step-status s4 (fx/status 1 :playing? true) 500)]
    (is (nil? (get-in s1 [:players 1 :started-at])))
    (is (= 200 (get-in s2 [:players 1 :started-at])) "starts playing")
    (is (= 200 (get-in s3 [:players 1 :started-at])) "goes on playing")
    (is (= 200 (get-in s4 [:players 1 :started-at])) "paused: kept")
    (is (= 500 (get-in s5 [:players 1 :started-at])) "plays again")))

(deftest device-lost-drops-deck-test
  (let [s (-> decks/empty-snapshot
              (decks/step-device-found {:number 2 :name "CDJ-3000"})
              (decks/step-status (fx/status 2) 0)
              (decks/step-device-lost 2))]
    (is (= [] (decks/devices s)))
    (is (= {} (decks/decks s {})))))

(deftest position-at-interpolates-with-pitch-test
  (let [t 1000000000]
    (testing "100 ms after the update at +6 %"
      (is (< (Math/abs (- 60226.0 (decks/position-at {:ms 60120 :at-ns t :pitch 1.06 :playing? true}
                                                     (+ t 100000000))))
             1e-6)))
    (testing "at 0 %"
      (is (= 60620.0 (decks/position-at {:ms 60120 :at-ns t :pitch 1.0 :playing? true} (+ t 500000000)))))
    (testing "no pitch reads as 0 %"
      (is (= 1100.0 (decks/position-at {:ms 1000 :at-ns t :playing? true} (+ t 100000000)))))
    (testing "no entry"
      (is (nil? (decks/position-at nil t))))))

(deftest position-at-reverse-test
  (let [t 0]
    (is (= 9800.0 (decks/position-at {:ms 10000 :at-ns t :pitch 1.0 :playing? true :reverse? true} 200000000)))
    (testing "never before the track's start"
      (is (= 0.0 (decks/position-at {:ms 100 :at-ns t :pitch 1.0 :playing? true :reverse? true} 1000000000))))))

(deftest paused-position-holds-test
  (is (= 90000.0 (decks/position-at {:ms 90000 :at-ns 0 :pitch 1.06 :playing? false} 5000000000)))
  (is (= 90000.0 (decks/position-at {:ms 90000 :at-ns 0 :pitch 1.0 :playing? false :reverse? true} 5000000000))))
