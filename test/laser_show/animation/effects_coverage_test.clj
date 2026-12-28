(ns laser-show.animation.effects-coverage-test
  "Every registered effect and preset: under its defaults it runs, keeps the
   point count (for effects) and gives finite values; each declared param, moved
   off its default, changes the output for some value (a param key never read)."
  (:require [clojure.test :refer [deftest testing is use-fixtures]]
            [laser-show.animation.cue-timing :as cue-timing]
            [laser-show.animation.effects :as effects]
            [laser-show.animation.effects.calibration]
            [laser-show.animation.effects.color]
            [laser-show.animation.effects.intensity]
            [laser-show.animation.effects.points]
            [laser-show.animation.effects.shape]
            [laser-show.animation.effects.zone]
            [laser-show.animation.frame :as frame]
            [laser-show.animation.presets :as presets]
            [laser-show.test-support.ilda :as ilda-support]
            [laser-show.test-support.points :as points]))

(use-fixtures :each ilda-support/with-empty-store)

(def ^:private param-exemptions
  {[:scale :uniform?] "Y follows X: the same at the default scales"
   [:scale :smart?] "around the content's centre: the same at scale 1"
   [:decimate :kpps] "the test frame is under every budget"
   [:decimate :fps] "the test frame is under every budget"
   [:reroute :table] "a routing param: the zone stage reads it"
   [:reveal :offset] "moves the window only once Start or End narrows it"
   [:reveal :along] "splits the window by stroke only once Start or End narrows it"})

(def ^:private expected-effect-ids
  #{:scale :translate :rotation :corner-pin :warp :reveal :clip
    :hue-shift :saturation :color-filter :set-hue :set-color :oklab-hue-shift
    :intensity :blackout :threshold :trace-fade
    :rgb-curves :axis-transform :lens :scanner-geometry :grid-warp
    :decimate
    :reroute})

(def ^:private test-frame
  [[0.3 0.2 1.0 0.2 0.0]
   [-0.4 0.5 0.1 0.8 0.3]
   [0.5 -0.3 0.0 0.4 0.9]
   [-0.2 -0.6 0.7 0.7 0.1]
   [0.1 0.4 0.5 0.0 0.6]
   [-0.5 -0.1 0.02 0.03 0.01]])

(def ^:private time-ms 250.0)
(def ^:private bpm 120.0)

(defn- run-effect
  [effect-id params]
  (let [merged (effects/merge-with-defaults effect-id params)
        ctx {:point-count (count test-frame)
             :timing-ctx (cue-timing/get-cue-timing-context
                          {:accumulated-beats (/ (* time-ms bpm) 60000.0) :accumulated-ms time-ms :phase-offset 0.0}
                          bpm)}]
    (frame/->vectors (points/run-factory (effects/get-effect effect-id) merged (frame/from-vectors test-frame) ctx))))

(defn- candidate-values
  [{:keys [type default min max choices]}]
  (case type
    (:float :int) (when (and min max)
                    (let [mid (/ (+ (double min) (double max)) 2.0)
                          vs (cond-> [min max mid]
                               (= type :int) (->> (map long)))]
                      (remove #(== (double %) (double default)) vs)))
    :boolean [(not default)]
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

(def ^:private preset-ctx
  {:time-ms 1234.5 :effective-beats 2.469 :accumulated-beats 2.469 :bpm 120.0})

(defn- preset-candidates
  [{:keys [type] :as param-def}]
  (case type
    :text ["HELLO WORLD"]
    :ilda-file [(ilda-support/load-fixture! "GHOST.ild")]
    (candidate-values param-def)))

(def ^:private busy-abstraction
  (into {:use-z? true :rot-x 30.0 :rot-y 20.0}
        (for [bank [1 2 3] axis ["x" "y" "z" "m"]]
          [(keyword (str "b" bank "-" axis "-amp")) 0.2])))

(defn- preset-base
  [preset-id param-key]
  (case [preset-id param-key]
    [:ilda :playback] {:file (ilda-support/load-fixture! "GHOST.ild") :timing :beats :beats 1.0}
    [:ilda :timing] {:file (ilda-support/load-fixture! "GHOST.ild") :beats 3.0}
    [:ilda :fps] {:file (ilda-support/load-fixture! "GHOST.ild") :timing :fps}
    [:ilda :beats] {:file (ilda-support/load-fixture! "GHOST.ild") :timing :beats}
    [:text :scroll-speed] {:motion :scroll :text "HELLO WORLD"}
    [:text :window] {:motion :scroll :text "HELLO WORLD"}
    [:text :align] {:fit? false :text "HI"}
    [:text :fit?] {:text "HELLO WORLD" :size 0.8}
    [:abstract :x2-freq] {:mix 0.5}
    [:abstract :y2-freq] {:mix 0.5}
    [:abstract :phase-2] {:mix 0.5 :x2-freq 2 :y2-freq 3}
    [:abstract :phase-2-speed] {:mix 0.5 :x2-freq 2 :y2-freq 3}
    [:abstraction :use-z?] (dissoc busy-abstraction :use-z?)
    (if (= :abstraction preset-id) busy-abstraction {})))

(deftest every-preset-param-changes-output-test
  (doseq [{preset-id :id :keys [parameters]} presets/all-presets
          {param-key :key :as param-def} parameters]
    (testing (str preset-id " " param-key)
      (let [base (preset-base preset-id param-key)
            candidates (preset-candidates param-def)
            baseline (frame/->vectors (presets/generate-frame-with-params preset-id base preset-ctx))]
        (is (seq candidates)
            (str "no variation strategy for param type " (:type param-def)))
        (is (some #(not= baseline (frame/->vectors (presets/generate-frame-with-params preset-id (assoc base param-key %) preset-ctx)))
                  candidates)
            (str "varying " param-key " never changed the output: the preset probably doesn't read it"))))))
