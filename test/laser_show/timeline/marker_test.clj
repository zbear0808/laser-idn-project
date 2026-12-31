(ns laser-show.timeline.marker-test
  (:require [clojure.test :refer [deftest is testing]]
            [laser-show.animation.effects :as effects]
            [laser-show.animation.effects.shape]
            [laser-show.animation.effects.zone]
            [laser-show.animation.keyframes :as kf]
            [laser-show.animation.modulators]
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
  [points? cue beat params]
  (let [shown (marker/with-values cue :e1 (marker/values-at cue :e1 beat))
        after (automation/update-effect shown :e1 #(update % :params merge params))]
    (marker/edited cue shown after :e1 beat points?)))

(deftest values-at-reads-the-curve-inside-the-clip-test
  (let [at (fn [beat] (unit :x (:x (marker/values-at cue :e1 beat))))]
    (is (< (abs (- 0.65 (at 10.0))) 1e-9))
    (is (= (at 8.0) (at 0.0)) "before the clip: its start")
    (is (< (abs (- 2.0 (:x-scale (marker/values-at cue :e2 4.0)))) 1e-9) "a track's effect, in show beats")
    (is (= {} (marker/values-at (automation/override-on-edit cue :e1 [:x]) :e1 10.0)) "an overridden curve isn't shown")
    (is (= {} (marker/values-at cue :gone 10.0)))))

(deftest a-new-curve-starts-at-what-plays-there-test
  (let [at (fn [fx k own]
             (let [e (assoc fx :id :e1 :enabled? true)]
               (curves/scaled (marker/value-now (assoc-in cue [:items 0 :effects] [e]) :e1 k own 120.0)
                              (get (effects/automatable-specs (:effect-id fx)) k))))
        keyed (fn [settings] {:effect-id :scale :params {}
                              :keyframe-modulator (merge kf/default-config {:enabled? true :loop-mode :once} settings)})
        ramp (fn [k to] [{:position 0.0 :params {k 0.0}} {:position 1.0 :params {k to}}])]
    (doseq [on? [true false] k [:uniform? :smart?]]
      (is (= on? (at {:effect-id :scale :params {k on?}} k 1.0)) (str k)))
    (doseq [mode [:inside :outside]]
      (is (= mode (at {:effect-id :clip :params {:mode mode}} :mode 1.0))))
    (doseq [[why fx own expected] [["a wave where it is: its low end, half a period on"
                                    {:effect-id :scale :params {:x-scale {:type :sine :active? true :min 0.5 :max 2.0 :period 2.0}}} 1.0 0.5]
                                   ["keyframes in beats" (keyed {:period 4.0 :keyframes (ramp :x-scale 5.0)}) 2.0 2.5]
                                   ["in seconds" (keyed {:time-unit :seconds :period 1.0 :keyframes (ramp :x-scale 2.0)}) 1.0 1.0]]]
      (is (< (abs (- (double expected) (double (at fx :x-scale own)))) 1e-9) why))))

(deftest written-test
  (testing "each parameter moved gets a point, a new curve too, and the params stay"
    (let [e (fx (edit true cue 10.0 {:x 0.5 :y 0.2}))]
      (is (= (rounded [[0.0 0.5] [2.0 (unit :x 0.5)] [4.0 0.8]]) (rounded (get-in e [:automation :x]))))
      (is (= (rounded [[2.0 (unit :y 0.2)]]) (rounded (get-in e [:automation :y]))))
      (is (= {:x 0.0 :y 0.0} (:params e)))))
  (testing "a point already there takes the value"
    (is (= [[0.0 0.5] [4.0 0.5]] (get-in (fx (edit true cue 12.0 {:x 0.0})) [:automation :x]))))
  (testing "an overridden curve plays again"
    (let [e (fx (edit true (automation/override-on-edit cue :e1 [:x]) 10.0 {:x 0.5}))]
      (is (= 3 (count (get-in e [:automation :x]))))
      (is (nil? (:automation-off e)))))
  (testing "and when it is set to the curve's own value"
    (is (nil? (:automation-off (fx (edit true (automation/override-on-edit cue :e1 [:x]) 12.0 {:x (:x (marker/values-at cue :e1 12.0))}))))))
  (testing "a clip off the grid: a point selected there moves, no twin beside it"
    (doseq [start [8.1 0.3 2.7 13.37] b [0.1 0.3 1.7 2.9]
            :let [cue (-> (assoc-in cue [:items 0 :timeline/start] start)
                          (assoc-in [:items 0 :effects 0 :items 0 :automation :x] [[0.0 0.2] [b 0.7] [b 0.9] [3.5 0.1]]))
                  beat (+ start b)]]
      (is (< (abs (- 0.9 (unit :x (:x (marker/values-at cue :e1 beat))))) 1e-9) "a jump there reads its later side")
      (is (= [[0.0 0.2] [b 0.7] [b 0.5] [3.5 0.1]] (get-in (fx (edit true cue beat {:x 0.0})) [:automation :x])) (str start " " b))))
  (testing "a modulator switched off: its static value is shown, and edited"
    (let [off {:type :sine :active? false :value 0.0 :min -1.0 :max 1.0}
          cue (assoc-in cue [:items 0 :effects 0 :items 0 :params :x] off)
          shown (:x (marker/values-at cue :e1 10.0))
          e (fx (edit true cue 10.0 {:x (assoc shown :value 0.5)}))]
      (is (= (dissoc off :value) (dissoc shown :value)))
      (is (= 3 (count (get-in e [:automation :x]))))
      (is (= off (get-in e [:params :x])))
      (is (= {} (marker/values-at (assoc-in cue [:items 0 :effects 0 :items 0 :params :x :active?] true) :e1 10.0)) "one that is on: its own controls")))
  (testing "a value set back to the param's own is still a point"
    (is (= 0.5 (second (second (get-in (fx (edit true cue 10.0 {:x 0.0})) [:automation :x]))))))
  (testing "nothing moved, nothing changes"
    (is (= cue (edit true cue 10.0 {}))))
  (testing "a modulator overrides"
    (let [e (fx (edit true cue 10.0 {:x {:type :sine}}))]
      (is (= #{:x} (:automation-off e)))
      (is (= {:type :sine} (get-in e [:params :x]))))))

(deftest overridden-keeps-the-curves-it-did-not-move-test
  (let [e (fx (edit false cue 10.0 {:y 0.2}))]
    (is (= {:x 0.0 :y 0.2} (:params e)) "x is its own again, not the curve's value")
    (is (nil? (:automation-off e))))
  (let [e (fx (edit false cue 10.0 {:x 0.5}))]
    (is (= {:x 0.5 :y 0.0} (:params e)))
    (is (= #{:x} (:automation-off e)))
    (is (= [[0.0 0.5] [4.0 0.8]] (get-in e [:automation :x])))))
