(ns laser-show.animation.effects-static-test
  "static-chain?: which chains depend on their input frame and effects alone;
   chain-run: a chain's output and how it ran; replay-reports!: a run's
   reports made again."
  (:require [clojure.test :refer [deftest is testing use-fixtures]]
            [clojure.tools.logging.test :as log-test]
            [laser-show.animation.effects :as effects]
            [laser-show.animation.effects.color]
            [laser-show.animation.effects.intensity]
            [laser-show.animation.effects.shape]
            [laser-show.animation.frame :as frame]
            [laser-show.animation.kernel-run :as kr]
            [laser-show.backend.multi-engine :as me]
            [laser-show.backend.output-errors :as output-errors]
            [laser-show.test-support.points :as points])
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

(defn- with-stubs
  [stubs f]
  (doseq [[id stub] stubs]
    (effects/register-effect! (merge {:id id :name (name id) :category :shape :parameters []} stub)))
  (try
    (deref (future (f)) 10000 :hung)
    (finally (swap! effects/!effect-registry #(apply dissoc % (keys stubs))))))

(defn- run-with-stubs
  [stubs chain]
  (with-stubs stubs #(effects/chain-run frame {:effects chain} ctx)))

(def ^:private seven-points (frame/from-vectors (points/lit-circle 7)))

(defn- gives [n]
  (let [out (frame/from-vectors (points/lit-circle n))]
    {:frame-op (fn [_ _] (fn [_] out))}))

(def ^:private gives-seven (gives 7))

(defn- laser-frame
  [items pattern?]
  (let [content (frame/from-vectors (points/lit-circle 13))]
    (me/projector-frame :p {:tick 1 :at-ns 0 :playing? true :projector-ctx ctx
                            :engine-inputs {:projectors {:p {}} :projector-effects {:p {:items items}}
                                            :calibrating (when pattern? :p) :brightness 0.3 :wall-ms 0}
                            :composed {:p (delay {:frame content :fit {:points-in 13 :points 13 :scan-rate 30000}})}})))

(def ^:private dim-by-index (fx 12 :intensity {:amount {:type :point-index :active? true :min 0.0 :max 1.0}}))

(def ^:private seven-dimmed
  (points/frame-bits (effects/apply-effect-chain seven-points {:effects [dim-by-index]} ctx)))

(deftest a-chain-makes-its-effects-for-the-count-they-meet-test
  (let [seven (fx 13 :test-static-seven {})
        later (fx 14 :test-static-later {})
        dims (reify PointKernel (run [_ a base _idx] (aset a (+ base 2) 0.5)))
        run (fn [later-stub] (run-with-stubs {:test-static-seven gives-seven :test-static-later later-stub}
                                             [seven later dim-by-index]))]
    (testing "one that can't be made for the new count: skipped, the next at its real count, the cause kept"
      (let [{:keys [out clean? failed error]}
            (run {:touches :rgb :point-kernel (fn [_ {:keys [point-count]}]
                                                (when (= 7 point-count) (throw (ex-info "not seven" {}))))})]
        (is (= seven-dimmed (points/frame-bits out)))
        (is (= [false [later] nil] [clean? failed error]))
        (is (= "not seven" (get-in (output-errors/snapshot) [(effects/effect-error-key later) :message])))))
    (testing "one that can't once, then can: drawn, not clean, and the throw says which"
      (output-errors/clear!)
      (let [left (atom 1)
            {:keys [out clean? failed error]}
            (run-with-stubs
             {:test-static-seven gives-seven
              :test-static-later {:touches :rgb :point-kernel (fn [_ {:keys [point-count]}]
                                                (when (and (= 7 point-count) (= 1 (first (swap-vals! left dec))))
                                                  (throw (ex-info "once" {}))))}}
             [seven (assoc later :name "Balcony pin") dim-by-index])]
        (is (= seven-dimmed (points/frame-bits out)))
        (is (= [false []] [clean? failed]))
        (is (= "Balcony pin couldn't be made for 7 points" (ex-message error)))
        (is (= {} (output-errors/snapshot)))))
    (testing "one no longer registered by the time it's made again: skipped, and no hang"
      (let [{:keys [out clean? failed] :as run}
            (run-with-stubs {:test-static-seven {:frame-op (fn [_ _] (fn [_]
                                                                       (swap! effects/!effect-registry dissoc :test-static-later)
                                                                       seven-points))}
                             :test-static-later {:touches :rgb :point-kernel (fn [_ _] dims)}}
                            [seven later dim-by-index])]
        (is (not= :hung run))
        (is (= seven-dimmed (points/frame-bits out)))
        (is (= [false [later]] [clean? failed]))))
    (testing "one with nothing to do for the first count, last in the chain, runs at the new one"
      (let [{:keys [out clean?]}
            (run-with-stubs {:test-static-seven gives-seven
                             :test-static-later {:touches :rgb :point-kernel (fn [_ {:keys [point-count]}] (when (= 7 point-count) dims))}}
                            [seven later])]
        (is (true? clean?))
        (is (= #{0.5} (into #{} (map #(% 2)) (frame/->vectors out))))))
    (testing "one that can't be made for a count it never meets"
      (let [made (atom [])
            thirteen (frame/from-vectors (points/lit-circle 13))
            named (assoc later :name "Balcony pin")
            stubs {:test-static-seven gives-seven :test-static-twenty (gives 20) :test-static-thirteen (gives 13)
                   :test-static-later {:touches :rgb
                                       :point-kernel (fn [_ {:keys [point-count]}]
                                                       (swap! made conj point-count)
                                                       (if (= 7 point-count) (throw (ex-info "not seven" {})) dims))}}
            twenty (fx 15 :test-static-twenty {})]
        (doseq [[next-op n counts] [[twenty 20 [13 20]] [(fx 16 :test-static-thirteen {}) 13 [13]]]
                :let [items [seven next-op named]]]
          (testing (str "13, 7, then " n " points")
            (reset! made [])
            (output-errors/clear!)
            (log-test/with-log
              (with-stubs stubs
                (fn []
                  (testing "a show: clean, made only for the counts it meets, and nothing logged tick after tick"
                    (dotimes [_ 3]
                      (reset! made [])
                      (let [{:keys [out clean?]} (effects/chain-run thirteen {:effects items} ctx)]
                        (is (true? clean?))
                        (is (= (repeat n 0.5) (map #(% 2) (frame/->vectors out))))
                        (is (= counts @made)))))
                  (doseq [pattern? [false true]]
                    (testing (if pattern? "the test pattern" "a calibration")
                      (is (pos? (frame/n (laser-frame items pattern?))))))))
              (is (= {} (output-errors/snapshot)))
              (is (= [] (mapv :message (log-test/the-log)))))))
        (testing "one that meets it is dark and named"
          (doseq [pattern? [false true]]
            (output-errors/clear!)
            (is (= [] (with-stubs stubs #(laser-frame [twenty seven named] pattern?))))
            (is (= "Its calibration failed at Balcony pin, so it stays dark"
                   (get-in (output-errors/snapshot) [[:projector-effects :p] :message])))))))))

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
                                 :point-kernel (fn [_ _] (reify PointKernel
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
