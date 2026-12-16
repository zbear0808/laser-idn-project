(ns laser-show.animation.effects-coverage-test
  "Every registered effect: under its defaults it runs, keeps the point count
   and gives finite values; each declared param, moved off its default,
   changes the output for some value (a param key the effect never reads)."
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
   [:reroute :table] "a routing param: the zone stage reads it"
   [:reveal :offset] "moves the window only once Start or End narrows it"
   [:reveal :along] "splits the window by stroke only once Start or End narrows it"})

(def ^:private expected-effect-ids
  #{:scale :smart-size :translate :rotation :corner-pin :bend :reveal
    :hue-shift :saturation :color-filter :set-hue :set-color :oklab-hue-shift
    :intensity :blackout :threshold :trace-fade
    :rgb-curves :axis-transform :lens :scanner-geometry :grid-warp
    :decimate
    :zone-pattern :reroute})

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
    :mesh [(assoc-in default [:points 4] [0.2 0.1])]
    nil))

(deftest all-expected-effects-registered-test
  (is (every? (set (map :id (effects/list-effects))) expected-effect-ids)))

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
