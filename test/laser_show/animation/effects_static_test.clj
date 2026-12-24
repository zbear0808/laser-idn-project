(ns laser-show.animation.effects-static-test
  "static-chain?: which chains depend on their input frame and effects alone;
   chain-run: a chain's output and how it ran; replay-reports!: a run's
   reports made again."
  (:require [clojure.test :refer [deftest is testing use-fixtures]]
            [laser-show.animation.effects :as effects]
            [laser-show.animation.effects.color]
            [laser-show.animation.effects.intensity]
            [laser-show.animation.effects.shape]
            [laser-show.animation.frame :as frame]
            [laser-show.animation.kernel-run :as kr]
            [laser-show.backend.output-errors :as output-errors])
  (:import [laser_show.animation.kernel PointKernel]))

(use-fixtures :each (fn [f] (output-errors/clear!) (f) (output-errors/clear!)))

(def ^:private ctx {:time-ms 1000 :bpm 120.0 :effective-beats 2.0 :accumulated-beats 2.0})

(def ^:private frame (frame/from-vectors [[0.5 0.0 1.0 1.0 1.0] [0.0 0.5 1.0 0.5 0.0]]))

(defn- fx
  [n id params]
  {:id (java.util.UUID. 31 n) :effect-id id :enabled? true :params params})

(def ^:private scale (fx 1 :scale {:x-scale 0.8 :y-scale 0.8}))

(def ^:private colour (fx 2 :set-color {:red 1.0 :green 0.2 :blue 0.0}))

(def ^:private sine {:type :sine :min 0.5 :max 1.0 :period 1.0})

(def ^:private keyframes
  {:enabled? true :period 4.0 :time-unit :beats
   :keyframes [{:position 0.0 :params {:x-scale 0.5}} {:position 1.0 :params {:x-scale 1.0}}]})

(deftest static-chain-test
  (testing "static: registered effects that read no time, at numbers"
    (is (effects/static-chain? [] ctx))
    (is (effects/static-chain? [scale colour] ctx))
    (is (effects/static-chain? [{:type :group :enabled? true :items [scale colour]}] ctx) "in a group")
    (is (effects/static-chain? [scale (assoc (fx 3 :trace-fade {}) :enabled? false)] ctx) "a disabled time reader runs no part")
    (is (effects/static-chain? [{:type :group :enabled? false :items [(fx 3 :trace-fade {})]}] ctx) "nor one in a disabled group")
    (is (effects/static-chain? [(fx 4 :scale {:x-scale ##NaN})] ctx) "a NaN is still a number"))
  (testing "not static"
    (is (not (effects/static-chain? [scale (fx 5 :scale {:x-scale sine})] ctx)) "a modulated param")
    (is (not (effects/static-chain? [(fx 5 :scale {:x-scale (assoc sine :active? false)})] ctx)) "a modulator switched off: knobs may still drive it")
    (is (not (effects/static-chain? [(fx 6 :scale {:x-scale {:type :midi :channel 1 :cc 7 :min 0.5 :max 1.0}})] ctx)) "a knob")
    (is (not (effects/static-chain? [{:type :group :enabled? true :items [(fx 7 :trace-fade {})]}] ctx)) ":reads-time? true, in a group")
    (is (not (effects/static-chain? [(assoc scale :keyframe-modulator keyframes)] ctx)) "timed keyframes")
    (is (not (effects/static-chain? [(assoc scale :keyframe-modulator (assoc keyframes :driver :pos-x))] ctx)) "spatial keyframes")
    (is (effects/static-chain? [(assoc scale :keyframe-modulator (assoc keyframes :enabled? false))] ctx) "keyframes switched off are static")
    (let [auto (assoc scale :automation {:x-scale [[0.0 0.5] [1.0 1.0]]})]
      (is (effects/static-chain? [auto] ctx) "an envelope outside a clip drives nothing")
      (is (not (effects/static-chain? [auto] (assoc ctx :clip-own-beats 1.0))) "inside a clip, it does"))
    (is (not (effects/static-chain? [scale] (assoc ctx :param-automation {(:id scale) {:x-scale 0.5}}))) "a show's automation for its id")
    (is (effects/static-chain? [scale] (assoc ctx :param-automation {(:id colour) {:red 0.5}})) "automation for another id")
    (is (not (effects/static-chain? [(effects/made-each-tick scale)] ctx)) "made each tick")
    (is (not (effects/static-chain? [(fx 8 :acme/unknown {})] ctx)) "an effect not registered")
    (let [def (effects/get-effect :scale)]
      (try
        (effects/register-effect! (dissoc def :reads-time?))
        (is (not (effects/static-chain? [scale] ctx)) "an effect that doesn't say reads time")
        (finally
          (effects/register-effect! def))))))

(deftest chain-run-says-how-it-ran-test
  (let [chain {:effects [scale colour]}
        run (effects/chain-run frame chain ctx)]
    (is (= (effects/apply-effect-chain frame chain ctx) (:out run)))
    (is (true? (:clean? run)))
    (is (false? (:deferred? run)))
    (is (= [scale colour] (:instances run)) "the enabled instances it ran"))
  (testing "an empty chain: the frame itself, clean"
    (let [run (effects/chain-run frame {:effects []} ctx)]
      (is (identical? frame (:out run)))
      (is (true? (:clean? run)))))
  (testing "an unknown effect: dark, not clean"
    (let [run (effects/chain-run frame {:effects [(fx 8 :acme/unknown {})]} ctx)]
      (is (= [] (:out run)))
      (is (false? (:clean? run)))))
  (testing "a throw while running: one by one, not clean"
    (with-redefs [kr/run-kernels (fn [& _] (throw (ex-info "boom" {})))]
      (let [run (effects/chain-run frame {:effects [(fx 9 :rotation {:angle 90.0})]} ctx)]
        (is (identical? frame (:out run)))
        (is (false? (:clean? run)))
        (is (= [:rotation] (map :effect-id (:failed run))) "the one that threw again alone")
        (is (nil? (:error run))))))
  (testing "a throw that none repeats when run alone: that throw"
    (let [thrown (ex-info "once" {})
          left (atom 1)]
      (effects/register-effect! {:id :test-static-throws-once :name "Test: throws once" :category :shape :parameters [] :touches :xy
                                 :point-kernel (fn [_ _ _ _] (reify PointKernel
                                                               (run [_ _a _base _idx] (when (= 1 (first (swap-vals! left dec))) (throw thrown)))))})
      (try
        (let [run (effects/chain-run frame {:effects [scale (fx 11 :test-static-throws-once {})]} ctx)]
          (is (false? (:clean? run)))
          (is (= [] (:failed run)))
          (is (identical? thrown (:error run))))
        (finally (swap! effects/!effect-registry dissoc :test-static-throws-once)))))
  (testing "a factory that throws: skipped, not clean"
    (with-redefs [effects/clamp-after? (fn [_] (throw (ex-info "boom" {})))]
      (let [run (effects/chain-run frame {:effects [scale colour]} ctx)]
        (is (false? (:clean? run)))
        (is (= [scale] (:failed run))))))
  (testing "a deferred XY clamp: called, and said"
    (let [called (atom 0)
          run (effects/chain-run (frame/from-vectors [[0.9 0.0 1.0 1.0 1.0]]) {:effects [(assoc (fx 10 :scale {:x-scale 2.0}) :clamp-after? false)]}
                                 (assoc ctx :defer-final-xy! #(swap! called inc)))]
      (is (= 1 @called))
      (is (true? (:deferred? run)))
      (is (true? (:clean? run))))))

(deftest replay-reports-test
  (let [nan (fx 11 :scale {:x-scale ##NaN})
        run (effects/chain-run frame {:effects [nan scale]} ctx)
        param-key [:effect-params (:id nan)]]
    (is (true? (:clean? run)))
    (is (contains? (output-errors/failures) param-key) "the run reports the NaN")
    (output-errors/clear!)
    (output-errors/report! (effects/effect-error-key scale) "was failing")
    (effects/replay-reports! run)
    (is (= #{param-key} (set (keys (output-errors/failures))))
        "replayed: the NaN again, and the effect that ran clean cleared")))
