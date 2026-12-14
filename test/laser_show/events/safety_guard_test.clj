(ns laser-show.events.safety-guard-test
  (:require [clojure.test :refer [deftest is testing]]
            [laser-show.animation.safety :as safety]
            [laser-show.events.safety-guard :as guard]))

(def ^:private guard-lane-zone
  (safety/normalize {:limit [-0.9 -0.9 0.9 0.9]}))

(deftest a-coordinate-reads-the-same-for-bad-values-test
  (let [coordinate? #'guard/coordinate-value?
        drag (fn [v] (guard/zone-with-coordinates guard-lane-zone [:limit] {2 v}))
        typed (fn [v] (guard/zone-edit-proposal {:projectors {:p {:safety guard-lane-zone}}}
                                                {:event/type :projectors/set-safety-coordinate
                                                 :projector-id :p :path [:limit 2] :value v}))]
    (testing "a number that isn't finite, text or nil is no coordinate, and moves nothing"
      (doseq [v [##NaN ##Inf ##-Inf "0.5" nil :x]]
        (is (false? (coordinate? v)) (pr-str v))
        (is (nil? (drag v)) (pr-str v))
        (is (nil? (typed v)) (pr-str v))))
    (testing "a number past -1..1 is no coordinate"
      (doseq [v [1.0000001 -1.0000001 2 -3/2 1e300]]
        (is (false? (coordinate? v)) (pr-str v))))
    (testing "a finite number in -1..1, of any type, is one, set as a double"
      (doseq [v [0.5 1 -1 1/2 0 -0.0]]
        (is (true? (coordinate? v)) (pr-str v)))
      (is (= [-0.9 -0.9 0.5 0.9] (:limit (drag 0.5))))
      (is (= [-0.9 -0.9 1.0 0.9] (:limit (drag 1))))
      (is (= [-0.9 -0.9 0.5 0.9] (:limit (drag 1/2))))
      (is (= [-0.9 -0.9 0.5 0.9] (:limit (:after (typed 1/2)))))
      (is (= [-0.9 -0.9 1.0 0.9] (:limit (:after (typed 1))))))))

(deftest ask-marks-a-safety-question-test
  (let [asked (guard/ask {} {:message "Fake 1 is on." :event {:event/type :projectors/identify :projector-id :p}})]
    (is (true? (get-in asked [:ui :dialogs :confirm :safety?])))
    (is (= "Allow" (get-in asked [:ui :dialogs :confirm :confirm-label]))))
  (let [reviewed (guard/ask-review {:projectors {:p {:safety guard-lane-zone}}}
                                   {:message "Grows." :intent {:event/type :projectors/reset-safety :projector-id :p}})]
    (is (true? (get-in reviewed [:ui :dialogs :confirm :safety?])) "ask-review asks through ask")))

(def ^:private sbd-small {:limit [-0.5 -0.5 0.5 0.5] :blocked []})

(def ^:private sbd-rig
  {:projectors {:s2 {:name "Stage Left" :host "10.0.0.2" :enabled? true :safety sbd-small}
                :aud {:name "Truss 2" :host "10.0.0.3" :enabled? false :tags #{:crowd-scanning} :zone-groups [:crowd]
                      :exclude-from-all? true :safety sbd-small}}
   :backend {:streaming {:running? true}}})

(def ^:private sbd-none {:starting [] :growing [] :unmarked [] :rejoined [] :audience-growing []})

(deftest light-changes-test
  (let [off #(assoc-in % [:projectors :s2 :enabled?] false)
        dark #(assoc-in % [:backend :streaming :running?] false)]
    (testing "identical states: nothing"
      (is (= sbd-none (guard/light-changes sbd-rig sbd-rig))))
    (testing "a laser that comes on, streaming"
      (is (= (assoc sbd-none :starting [:s2]) (guard/light-changes (off sbd-rig) sbd-rig)))
      (is (= sbd-none (guard/light-changes (dark (off sbd-rig)) (dark sbd-rig))) "with Stream off: nothing"))
    (testing "a removed laser that was on, back"
      (is (= (assoc sbd-none :starting [:s2]) (guard/light-changes (update sbd-rig :projectors dissoc :s2) sbd-rig))))
    (testing "a laser that goes is in none"
      (is (= sbd-none (guard/light-changes sbd-rig (update sbd-rig :projectors dissoc :aud)))))
    (testing "an audience laser unmarked, streaming or not: both switches off"
      (let [unmarked (update-in sbd-rig [:projectors :aud] assoc :tags #{} :zone-groups [])]
        (is (= (assoc sbd-none :unmarked [:aud]) (guard/light-changes sbd-rig unmarked)))
        (is (= (assoc sbd-none :unmarked [:aud]) (guard/light-changes (dark sbd-rig) (dark unmarked)))))
      (is (= sbd-none (guard/light-changes sbd-rig (assoc-in sbd-rig [:projectors :aud :tags] #{})))
          "one switch left: still an audience laser"))
    (testing "an audience laser back in All"
      (is (= (assoc sbd-none :rejoined [:aud])
             (guard/light-changes sbd-rig (assoc-in sbd-rig [:projectors :aud :exclude-from-all?] false)))))
    (testing "an audience laser off the air given a larger zone"
      (is (= (assoc sbd-none :audience-growing [:aud])
             (guard/light-changes sbd-rig (assoc-in sbd-rig [:projectors :aud :safety] safety/default-safety)))))
    (testing "a live zone grown: :growing is growing's (invariant 4)"
      (let [grown (assoc-in sbd-rig [:projectors :s2 :safety] safety/default-safety)]
        (is (= (assoc sbd-none :growing [:s2]) (guard/light-changes sbd-rig grown)))
        (is (= (guard/growing sbd-rig grown) (:growing (guard/light-changes sbd-rig grown))))))
    (testing "turning off, narrowing, marking and excluding never let light out"
      (doseq [after [(off sbd-rig)
                     (assoc-in sbd-rig [:projectors :s2 :safety] {:limit [-0.4 -0.5 0.5 0.5] :blocked []})
                     (assoc-in sbd-rig [:projectors :s2 :tags] #{:crowd-scanning})
                     (assoc-in sbd-rig [:projectors :s2 :exclude-from-all?] true)]]
        (is (false? (guard/lets-light-out? (guard/light-changes sbd-rig after))))))))

(deftest light-text-test
  (let [state (assoc-in sbd-rig [:projectors :s3] {:name "Truss 1"})]
    (is (= "Stage Left turns on, and Stream is on." (guard/light-text state "Undo" (assoc sbd-none :starting [:s2]))))
    (is (= "Stage Left and Truss 1 turn on, and Stream is on."
           (guard/light-text state "Undo" (assoc sbd-none :starting [:s2 :s3]))))
    (is (= "Redo gives Truss 1 a larger area while it is on." (guard/light-text state "Redo" (assoc sbd-none :growing [:s3]))))
    (is (= "Truss 2 no longer scans the audience, so vibes may send it All, Left, Right, Odd and Even cues."
           (guard/light-text state "Undo" (assoc sbd-none :unmarked [:aud]))))
    (is (= "Truss 2, which scans the audience, goes back in All." (guard/light-text state "Undo" (assoc sbd-none :rejoined [:aud]))))
    (is (= "Truss 2, which scans the audience, gets a larger area."
           (guard/light-text state "Undo" (assoc sbd-none :audience-growing [:aud]))))
    (is (= "Stage Left turns on, and Stream is on. Truss 2, which scans the audience, goes back in All."
           (guard/light-text state "Undo" (assoc sbd-none :starting [:s2] :rejoined [:aud])))
        "in order, one after the other")
    (is (= {:s2 sbd-small :aud sbd-small} (guard/light-zones state (assoc sbd-none :starting [:s2] :rejoined [:aud]))))))
