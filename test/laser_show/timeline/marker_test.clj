(ns laser-show.timeline.marker-test
  (:require [clojure.test :refer [deftest is testing]]
            [laser-show.animation.effects :as effects]
            [laser-show.animation.effects.shape]
            [laser-show.animation.param-curves :as curves]
            [laser-show.timeline.automation :as automation]
            [laser-show.timeline.marker :as marker]))

(def ^:private cue
  {:tracks [{:id :t1 :type :track :effects [{:id :e2 :effect-id :scale :params {:x-scale 1.0}
                                             :automation {:x-scale [[0.0 0.6] [8.0 0.8]]}}]}]
   :items [{:id :c1 :type :preset :preset-id :circle :track-id :t1 :timeline/start 8.0 :timeline/duration 8.0
            :effects [{:id :g :type :group
                       :items [{:id :e1 :effect-id :translate :params {:x 0.0 :y 0.0}
                                :automation {:x [[0.0 0.5] [4.0 0.8]]}}]}]}]})

(defn- fx [cue] (get-in cue [:items 0 :effects 0 :items 0]))

(defn- rounded [pts] (mapv (fn [[b v & shape]] (into [b (/ (Math/round (* 1e6 (double v))) 1e6)] shape)) pts))

(defn- unit [k v] (curves/unscaled v (get (effects/automatable-specs :translate) k)))

(defn- edit
  [f cue beat params]
  (let [shown (marker/with-values cue :e1 (marker/values-at cue :e1 beat))
        after (automation/update-effect shown :e1 #(update % :params merge params))]
    (f cue shown after :e1 beat)))

(deftest values-at-reads-the-curve-inside-the-clip-test
  (let [at (fn [beat] (unit :x (:x (marker/values-at cue :e1 beat))))]
    (is (< (abs (- 0.65 (at 10.0))) 1e-9))
    (is (= (at 8.0) (at 0.0)) "before the clip: its start")
    (is (< (abs (- 2.0 (:x-scale (marker/values-at cue :e2 4.0)))) 1e-9) "a track's effect, in show beats")
    (is (= {} (marker/values-at (automation/override-on-edit cue :e1 [:x]) :e1 10.0)) "an overridden curve isn't shown")
    (is (= {} (marker/values-at cue :gone 10.0)))))

(deftest written-test
  (testing "each parameter moved gets a point, a new curve too, and the params stay"
    (let [e (fx (edit marker/written cue 10.0 {:x 0.5 :y 0.2}))]
      (is (= (rounded [[0.0 0.5] [2.0 (unit :x 0.5)] [4.0 0.8]]) (rounded (get-in e [:automation :x]))))
      (is (= (rounded [[2.0 (unit :y 0.2)]]) (rounded (get-in e [:automation :y]))))
      (is (= {:x 0.0 :y 0.0} (:params e)))))
  (testing "a point already there takes the value"
    (is (= [[0.0 0.5] [4.0 0.5]] (get-in (fx (edit marker/written cue 12.0 {:x 0.0})) [:automation :x]))))
  (testing "an overridden curve plays again"
    (let [e (fx (edit marker/written (automation/override-on-edit cue :e1 [:x]) 10.0 {:x 0.5}))]
      (is (= 3 (count (get-in e [:automation :x]))))
      (is (nil? (:automation-off e)))))
  (testing "a value set back to the param's own is still a point"
    (is (= 0.5 (second (second (get-in (fx (edit marker/written cue 10.0 {:x 0.0})) [:automation :x]))))))
  (testing "nothing moved, nothing changes"
    (is (= cue (edit marker/written cue 10.0 {}))))
  (testing "a modulator overrides"
    (let [e (fx (edit marker/written cue 10.0 {:x {:type :sine}}))]
      (is (= #{:x} (:automation-off e)))
      (is (= {:type :sine} (get-in e [:params :x]))))))

(deftest overridden-keeps-the-curves-it-did-not-move-test
  (let [e (fx (edit marker/overridden cue 10.0 {:y 0.2}))]
    (is (= {:x 0.0 :y 0.2} (:params e)) "x is its own again, not the curve's value")
    (is (nil? (:automation-off e))))
  (let [e (fx (edit marker/overridden cue 10.0 {:x 0.5}))]
    (is (= {:x 0.5 :y 0.0} (:params e)))
    (is (= #{:x} (:automation-off e)))
    (is (= [[0.0 0.5] [4.0 0.8]] (get-in e [:automation :x])))))

(deftest shape-edit-test
  (let [pts [[0.0 0.1] [2.0 0.5 0.3] [4.0 0.9] [6.0 0.2]]
        at (fn [o] (automation/edit-points pts (assoc o :edit :shape) [0.0 8.0]))]
    (is (= [[0.0 0.1] [2.0 0.5 :ease-in-out] [4.0 0.9] [6.0 0.2]] (at {:segment 1 :shape :ease-in-out})))
    (is (= [[0.0 0.1] [2.0 0.5 :step] [4.0 0.9 :step] [6.0 0.2]] (at {:span [1.5 6.0] :shape :step})) "those wholly inside")
    (is (= [[0.0 0.1] [2.0 0.5] [4.0 0.9] [6.0 0.2]] (at {:span [2.5 3.0] :shape :linear})) "none inside: the one it is in")
    (doseq [o [{:segment 3 :shape :step} {:segment -1 :shape :step} {:segment 1 :shape :wobble} {:span [7.0 8.0] :shape :step}]]
      (is (identical? pts (at o)) (pr-str o)))))

(deftest set-edit-test
  (let [at (fn [pts p] (automation/edit-points pts {:edit :set :point p} [0.0 8.0]))]
    (is (= [[2.0 0.9]] (at [] [2.0 0.9])))
    (is (= [[0.0 0.5 :step] [2.0 0.9 :step] [4.0 0.8]] (at [[0.0 0.5 :step] [4.0 0.8]] [2.0 0.9])) "shaped as what it splits")
    (is (= [[0.0 0.5] [4.0 0.1] [4.0 0.3 0.5]] (at [[0.0 0.5] [4.0 0.1] [4.0 0.8 0.5]] [4.0 0.3])) "a jump: the later one, its shape kept")
    (is (= [[0.0 0.5] [6.0 0.3]] (at [[0.0 0.5]] [6.0 0.3])))
    (let [pts [[0.0 0.5]]] (is (identical? pts (at pts [0.0 0.5]))))))
