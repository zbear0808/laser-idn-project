(ns laser-show.animation.effects-coverage-test
  "Table-driven coverage over every registered effect.

   For each effect: running it with its default params must not throw, must
   keep the point count and produce finite values. For each declared param:
   changing it away from its default must change the output for at least one
   candidate value. This catches param keys an effect never reads (e.g. the
   blackout :enabled / :enabled? mismatch)."
  (:require [clojure.test :refer [deftest testing is]]
            [laser-show.animation.cue-timing :as cue-timing]
            [laser-show.animation.effects :as effects]
            [laser-show.animation.effects.calibration]
            [laser-show.animation.effects.color]
            [laser-show.animation.effects.intensity]
            [laser-show.animation.effects.points]
            [laser-show.animation.effects.shape]
            [laser-show.animation.effects.zone]
            [laser-show.animation.types :as t]
            [laser-show.test-support.points :as points]))

(def ^:private param-exemptions
  {[:scale :uniform?] "UI aspect-lock flag, scale-xf reads :x-scale/:y-scale only"
   [:smart-size :uniform?] "UI aspect-lock flag, as Scale's"
   [:decimate :kpps] "the test frame is under every budget"
   [:decimate :fps] "the test frame is under every budget"
   [:zone-pattern :style] "a routing param: the zone stage reads it"
   [:zone-pattern :zones] "a routing param: the zone stage reads it"
   [:zone-pattern :source] "a routing param: the zone stage reads it"
   [:zone-pattern :from] "a routing param: the zone stage reads it"
   [:zone-pattern :rate] "a routing param: the zone stage reads it"
   [:zone-pattern :offset] "a routing param: the zone stage reads it"
   [:zone-pattern :step-on] "a routing param: the zone stage reads it"
   [:zone-pattern :clock] "a routing param: the zone stage reads it"
   [:zone-pattern :restart-on] "a routing param: the zone stage reads it"
   [:zone-pattern :path] "a routing param: the zone stage reads it"
   [:zone-pattern :width] "a routing param: the zone stage reads it"
   [:zone-pattern :seed] "a routing param: the zone stage reads it"
   [:zone-pattern :follow-pads?] "a routing param: the zone stage reads it"
   [:zone-pattern :steps] "a routing param: the zone stage reads it"
   [:zone-map-cycle :maps] "a routing param: the show clock reads it"
   [:zone-map-cycle :rate] "a routing param: the show clock reads it"
   [:zone-map-cycle :offset] "a routing param: the show clock reads it"
   [:zone-map-cycle :path] "a routing param: the show clock reads it"
   [:zone-map-cycle :step-on] "a routing param: the show clock reads it"})

(def ^:private expected-effect-ids
  #{:scale :smart-size :translate :rotation :corner-pin :lens-distortion
    :hue-shift :saturation :color-filter :set-hue :set-color :oklab-hue-shift
    :intensity :blackout :threshold :trace-fade
    :rgb-curves :axis-transform
    :decimate
    :zone-selector
    :zone-pattern :zone-map-cycle})

(def ^:private test-frame
  (t/make-frame
   [(t/make-point 0.3 0.2 1.0 0.2 0.0)
    (t/make-point -0.4 0.5 0.1 0.8 0.3)
    (t/make-point 0.5 -0.3 0.0 0.4 0.9)
    (t/make-point -0.2 -0.6 0.7 0.7 0.1)
    (t/make-point 0.1 0.4 0.5 0.0 0.6)
    (t/make-point -0.5 -0.1 0.02 0.03 0.01)]))

(def ^:private time-ms 250.0)
(def ^:private bpm 120.0)

(defn- run-effect
  [effect-id params]
  (let [{:keys [apply-transducer]} (effects/get-effect effect-id)
        merged (effects/merge-with-defaults effect-id params)
        ctx {:point-count (count test-frame)
             :timing-ctx (cue-timing/get-cue-timing-context
                          {:accumulated-beats (/ (* time-ms bpm) 60000.0) :accumulated-ms time-ms :phase-offset 0.0}
                          bpm)}]
    (into [] (apply-transducer time-ms bpm merged ctx) test-frame)))

(defn- candidate-values
  [{:keys [type default min max choices]}]
  (case type
    (:float :int) (when (and min max)
                    (let [mid (/ (+ (double min) (double max)) 2.0)
                          vs (cond-> [min max mid]
                               (= type :int) (->> (map long)))]
                      (remove #(== (double %) (double default)) vs)))
    (:bool :boolean) [(not default)]
    :choice (remove #{default} choices)
    :curve-points [[[0.0 0.0] [0.5 0.2] [1.0 1.0]]]
    nil))

(deftest all-expected-effects-registered-test
  (is (every? (set (map :id (effects/list-effects))) expected-effect-ids)))

(deftest zone-selector-stays-registered-but-hidden-test
  (is (some? (effects/get-effect :zone-selector)) "its id stays registered")
  (is (true? (:hidden? (effects/get-effect :zone-selector))))
  (is (= [] (:parameters (effects/get-effect :zone-selector))) "nothing but migration reads its :target-zone"))

(deftest every-effect-runs-with-defaults-test
  (doseq [{:keys [id]} (effects/list-effects)]
    (testing (str id)
      (let [out (run-effect id {})]
        (is (= (count test-frame) (count out)))
        (is (every? points/finite-point? out))))))

(deftest every-param-changes-output-test
  (doseq [{effect-id :id :keys [parameters]} (effects/list-effects)
          {param-key :key :as param-def} parameters
          :when (not (contains? param-exemptions [effect-id param-key]))]
    (testing (str effect-id " " param-key)
      (let [candidates (candidate-values param-def)
            baseline (run-effect effect-id {})]
        (is (seq candidates)
            (str "no variation strategy for param type " (:type param-def)
                 "; extend candidate-values or add an exemption"))
        (is (some #(not= baseline (run-effect effect-id {param-key %})) candidates)
            (str "varying " param-key " over " (vec candidates)
                 " never changed the output: the effect probably doesn't read it"))))))

(deftest exemptions-are-current-test
  (testing "every exemption names a registered effect param"
    (doseq [[effect-id param-key] (keys param-exemptions)]
      (is (some #(= param-key (:key %)) (:parameters (effects/get-effect effect-id)))
          (str [effect-id param-key] " is exempt but no longer declared")))))
