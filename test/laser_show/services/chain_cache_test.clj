(ns laser-show.services.chain-cache-test
  "The chain memo: a static item or group chain's output kept per slot
   [cell item-id zone], the very frame while its input frame, effects and the
   effect registry stay, a group's input being the kept join of its children; never one frame for two slots; a NaN's report and a
   deferred clamp made again on a hit."
  (:require [clojure.test :refer [deftest is testing use-fixtures]]
            [laser-show.animation.effects :as effects]
            [laser-show.animation.frame :as frame]
            [laser-show.animation.show-time :as show-time]
            [laser-show.backend.output-errors :as output-errors]
            [laser-show.events.core :as events]
            [laser-show.services.frame-service :as frame-service]
            [laser-show.services.offline-render :as offline-render]
            [laser-show.services.show-clock :as show-clock]
            [laser-show.state.core :as state]
            [laser-show.state.domains :as domains]
            [laser-show.test-support.grid :as tg]))

(use-fixtures :each (fn [f]
                      (state/init-state! (domains/build-initial-state))
                      (output-errors/clear!)
                      (f)
                      (output-errors/clear!)
                      (show-time/reset-runtime!)))

(def ^:private ctx
  {:accumulated-beats 2.0 :accumulated-ms 1000.0 :phase-offset 0.0 :effective-beats 2.0
   :time-ms 1000 :bpm 120.0 :trigger-time 0})

(defn- u [n] (java.util.UUID. 41 n))

(defn- fx [n effect-id params]
  {:id (u n) :effect-id effect-id :enabled? true :params params})

(defn- item
  [n effects]
  {:id (u n) :type :preset :preset-id :circle :enabled? true :params {:radius 0.5} :effects effects})

(defn- cue-tick
  ([cues kept] (cue-tick cues kept ctx))
  ([cues {:keys [presets chains]} timing-ctx]
   (let [pm (frame-service/preset-memo presets)
         cm (frame-service/chain-memo chains)]
     [(into {} (map (fn [[cell cue]]
                      [cell (frame-service/generate-frames-by-zone cue timing-ctx {:preset-memo pm :chain-memo cm :cell cell})]))
            cues)
      {:presets (frame-service/preset-frames pm) :chains (frame-service/chain-frames cm)}])))

(defn- memo-off
  ([cue] (memo-off cue ctx))
  ([cue timing-ctx] (frame-service/generate-frames-by-zone cue timing-ctx {})))

(defn- runs-of
  [f]
  (let [n (atom 0)
        chain-run effects/chain-run
        apply-chain effects/apply-effect-chain]
    (with-redefs [effects/chain-run (fn [& args] (swap! n inc) (apply chain-run args))
                  effects/apply-effect-chain (fn [& args] (swap! n inc) (apply apply-chain args))]
      [(f) @n])))

(def ^:private scale-08 (fx 1 :scale {:x-scale 0.8 :y-scale 0.8}))

(deftest chain-cache-returns-the-same-frame-while-static-test
  (let [c1 {:items [(item 1 [scale-08])]}
        [t1 k1] (cue-tick {[0 0] c1} nil)
        [[t2 k2] runs] (runs-of #(cue-tick {[0 0] c1} k1))
        c3 {:items [(item 1 [(assoc-in scale-08 [:params :x-scale] 0.7)])]}
        [t3 k3] (cue-tick {[0 0] c3} k2)]
    (is (= (memo-off c1) (get t1 [0 0])) "memo on draws what memo off draws")
    (is (= 1 (count (:chains k1))) "tick 1: a miss, kept")
    (is (contains? (:chains k1) [[0 0] (u 1) :all]) "under its slot: cell, item id, zone")
    (is (identical? (get-in t1 [[0 0] :all]) (get-in t2 [[0 0] :all])) "tick 2: the very frame")
    (is (zero? runs) "and no chain ran")
    (is (= 1 (count (:chains k2))) "a hit is kept for the next tick")
    (is (= (memo-off c3) (get t3 [0 0])) "an edit misses")
    (is (not= (get t1 [0 0]) (get t3 [0 0])))
    (is (= 1 (count (:chains k3))))
    (testing "equal effects that aren't the same objects: a hit"
      (let [[t4] (cue-tick {[0 0] {:items [(item 1 [(into {} (assoc-in scale-08 [:params :x-scale] 0.7))])]}} k3)]
        (is (identical? (get-in t3 [[0 0] :all]) (get-in t4 [[0 0] :all])))))
    (testing "the bits decide: 0.0 and -0.0 miss"
      (let [at (fn [v] {:items [(item 1 [(fx 1 :scale {:x-scale v :y-scale 1.0})])]})
            bits (fn [frames] (mapv #(mapv (fn [v] (Double/doubleToLongBits v)) %) (frame/->vectors (get-in frames [[0 0] :all]))))
            [z1 kz] (cue-tick {[0 0] (at 0.0)} nil)
            [z2] (cue-tick {[0 0] (at -0.0)} kz)]
        (is (= (bits {[0 0] (memo-off (at 0.0))}) (bits z1)))
        (is (= (bits {[0 0] (memo-off (at -0.0))}) (bits z2)) "-0.0 draws what memo off draws for it")
        (is (not (identical? (get-in z1 [[0 0] :all]) (get-in z2 [[0 0] :all]))))))
    (testing "an effect outside its window is dropped, and the chain left the same: a hit on the rest"
      (let [late (assoc (fx 2 :intensity {:amount 0.5}) :timeline/start 100.0 :timeline/duration 1.0)
            c {:items [(item 1 [scale-08 late])]}
            [a ka] (cue-tick {[0 0] c} nil)
            [b] (cue-tick {[0 0] c} ka)]
        (is (= (memo-off c) (get a [0 0])))
        (is (identical? (get-in a [[0 0] :all]) (get-in b [[0 0] :all])))))
    (testing "a group with one child: its input is the child's kept frame, so it hits too"
      (let [g {:items [{:id (u 3) :type :group :enabled? true :effects [(fx 4 :translate {:x 0.1 :y 0.0})]
                        :items [(item 5 [scale-08])]}]}
            [a ka] (cue-tick {[0 0] g} nil)
            [b kb] (cue-tick {[0 0] g} ka)]
        (is (= (memo-off g) (get a [0 0])))
        (is (= #{[[0 0] (u 5) :all] [[0 0] (u 3) :all]} (set (keys (:chains ka)))))
        (is (identical? (get-in a [[0 0] :all]) (get-in b [[0 0] :all])))
        (is (= 2 (count (:chains kb))))))
    (testing "a group with two children: their join is kept while both frames are, so it hits too"
      (let [g {:items [{:id (u 3) :type :group :enabled? true :effects [(fx 4 :translate {:x 0.1 :y 0.0})]
                        :items [(item 5 [scale-08]) (item 6 [])]}]}
            [a ka] (cue-tick {[0 0] g} nil)
            [[b kb] runs] (runs-of #(cue-tick {[0 0] g} ka))
            edited (assoc-in g [:items 0 :items 1 :params :radius] 0.4)
            [c] (cue-tick {[0 0] edited} kb)]
        (is (= (memo-off g) (get a [0 0]) (get b [0 0])))
        (is (identical? (get-in a [[0 0] :all]) (get-in b [[0 0] :all])))
        (is (zero? runs) "and no chain ran")
        (is (= (memo-off edited) (get c [0 0])) "one child edited: joined again")
        (is (not= (get b [0 0]) (get c [0 0])))))
    (testing "a group with no effects inside one with some: the inner join is kept, so the outer hits"
      (let [g {:items [{:id (u 3) :type :group :enabled? true :effects [(fx 4 :translate {:x 0.1 :y 0.0})]
                        :items [{:id (u 7) :type :group :enabled? true :effects []
                                 :items [(item 5 []) (item 6 [])]}]}]}
            [a ka] (cue-tick {[0 0] g} nil)
            [b] (cue-tick {[0 0] g} ka)]
        (is (= (memo-off g) (get b [0 0])))
        (is (identical? (get-in a [[0 0] :all]) (get-in b [[0 0] :all])))))
    (testing "one group id in two zones of one cue: each slot joins its own"
      (let [group (fn [target] {:id (u 3) :type :group :enabled? true :target target :effects []
                                :items [(item 5 []) (item 6 [])]})
            g {:items [(group :auto/left) (group :auto/right)]}
            [a ka] (cue-tick {[0 0] g} nil)
            [b] (cue-tick {[0 0] g} ka)]
        (doseq [t [a b]]
          (is (= (memo-off g) (get t [0 0])))
          (is (not (identical? (get-in t [[0 0] :auto/left]) (get-in t [[0 0] :auto/right])))))))
    (testing "nothing playing: nothing kept"
      (is (zero? (count (:chains (second (cue-tick {} k3)))))))))

(deftest chain-cache-never-shares-a-frame-between-slots-test
  (let [cues {[0 0] {:items [(item 1 [scale-08])]} [0 1] {:items [(item 2 [scale-08])]}}
        [t1 k1] (cue-tick cues nil)
        [t2] (cue-tick cues k1)]
    (is (= (get-in t1 [[0 0] :all]) (get-in t1 [[0 1] :all])))
    (doseq [t [t1 t2]]
      (is (not (identical? (get-in t [[0 0] :all]) (get-in t [[0 1] :all]))) "equal chains, two cells: two frame objects"))
    (is (identical? (get-in t1 [[0 1] :all]) (get-in t2 [[0 1] :all])) "each slot keeps its own"))
  (testing "one item id in two cells"
    (let [cues {[0 0] {:items [(item 1 [scale-08])]} [1 0] {:items [(item 1 [scale-08])]}}
          [t1 k1] (cue-tick cues nil)
          [t2] (cue-tick cues k1)]
      (doseq [t [t1 t2]]
        (is (not (identical? (get-in t [[0 0] :all]) (get-in t [[1 0] :all])))))))
  (testing "one item id in two zones of one cue"
    (let [twice {:items [(assoc (item 1 [scale-08]) :target :auto/left) (assoc (item 1 [scale-08]) :target :auto/right)]}
          [t1 k1] (cue-tick {[0 0] twice} nil)
          [t2] (cue-tick {[0 0] twice} k1)]
      (is (= (memo-off twice) (get t1 [0 0]) (get t2 [0 0])) "memo on draws what memo off draws")
      (doseq [t [t1 t2]]
        (is (not (identical? (get-in t [[0 0] :auto/left]) (get-in t [[0 0] :auto/right])))))))
  (testing "one slot twice in a tick: the second runs its own and keeps nothing"
    (let [outs (atom [])
          chain-run effects/chain-run
          apply-chain effects/apply-effect-chain
          twice {:items [(item 1 [scale-08]) (item 1 [scale-08])]}
          tick (fn [kept]
                 (reset! outs [])
                 (with-redefs [effects/chain-run (fn [& args] (let [r (apply chain-run args)] (swap! outs conj (:out r)) r))
                               effects/apply-effect-chain (fn [& args] (let [o (apply apply-chain args)] (swap! outs conj o) o))]
                   [(cue-tick {[0 0] twice} kept) @outs]))
          [[t1 k1] outs1] (tick nil)
          [[t2 k2] outs2] (tick k1)]
      (is (= (memo-off twice) (get t1 [0 0]) (get t2 [0 0])))
      (is (= 2 (count outs1)) "tick 1: both run")
      (is (not (identical? (first outs1) (second outs1))))
      (is (= 1 (count (:chains k1))) "one kept")
      (is (= 1 (count outs2)) "tick 2: the first hits, the second runs its own")
      (is (not (identical? (first outs2) (first outs1))))
      (is (= 1 (count (:chains k2)))))))

(deftest chain-cache-skips-what-reads-time-test
  (doseq [[what effects timing-ctx]
          [["a modulated param" [(fx 1 :scale {:x-scale {:type :sine :min 0.5 :max 1.0 :period 1.0} :y-scale 1.0})] ctx]
           ["an effect that reads time" [(fx 2 :trace-fade {})] ctx]
           ["an envelope inside a clip" [(assoc scale-08 :automation {:x-scale [[0.0 0.2] [4.0 1.0]]})]
            (assoc ctx :clip-own-beats 1.0)]
           ["a show's automation for its id" [scale-08] (assoc ctx :param-automation {(:id scale-08) {:x-scale 0.3}})]
           ["enabled keyframes" [(assoc scale-08 :keyframe-modulator
                                        {:enabled? true :period 4.0 :time-unit :beats
                                         :keyframes [{:position 0.0 :params {:x-scale 0.5}} {:position 1.0 :params {:x-scale 1.0}}]})]
            ctx]]]
    (testing what
      (let [c {:items [(item 1 effects)]}
            [t1 k1] (cue-tick {[0 0] c} nil timing-ctx)
            [[t2 k2] runs] (runs-of #(cue-tick {[0 0] c} k1 timing-ctx))]
        (is (= (memo-off c timing-ctx) (get t1 [0 0]) (get t2 [0 0])) "drawn as memo off draws it")
        (is (zero? (count (:chains k1))) "never kept")
        (is (zero? (count (:chains k2))))
        (is (= 1 runs) "run each tick")))))

(deftest chain-cache-replays-reports-test
  (let [nan (fx 1 :scale {:x-scale ##NaN :y-scale 1.0})
        c {:items [(item 1 [nan])]}
        param-key [:effect-params (:id nan)]
        [t1 k1] (cue-tick {[0 0] c} nil)]
    (is (= 1 (count (:chains k1))) "a NaN is clean: kept")
    (is (contains? (output-errors/failures) param-key))
    (output-errors/clear!)
    (output-errors/report! [:item-effects (u 1)] "was failing")
    (let [[t2] (cue-tick {[0 0] c} k1)]
      (is (identical? (get-in t1 [[0 0] :all]) (get-in t2 [[0 0] :all])) "a hit")
      (is (= #{param-key} (set (keys (output-errors/failures))))
          "the NaN reported again, the item's chain cleared, as a run does")))
  (testing "a deferred XY clamp: called on a hit, so the cue is clamped as memo off clamps it"
    (let [wide (assoc (fx 2 :scale {:x-scale 3.0 :y-scale 3.0}) :clamp-after? false)
          c {:items [(item 2 [wide])]}
          [t1 k1] (cue-tick {[0 0] c} nil)
          [t2 k2] (cue-tick {[0 0] c} k1)
          off (memo-off c)
          xs (map first (frame/->vectors (get-in t2 [[0 0] :all])))]
      (is (= off (get t1 [0 0]) (get t2 [0 0])))
      (is (= 1 (count (:chains k2))) "kept")
      (is (every? #(<= -1.0 % 1.0) xs))
      (is (some #(== 1.0 %) xs) "the clamp reached the points past the edge")))
  (testing "a run that throws is never kept"
    (effects/register-effect! {:id ::boom :name "Boom" :category :shape :parameters [] :reads-time? false
                               :point-kernel (fn [& _] (throw (ex-info "boom" {}))) :touches :xy})
    (try
      (let [c {:items [(item 3 [(fx 3 ::boom {})])]}
            [_ k1] (cue-tick {[0 0] c} nil)]
        (is (zero? (count (:chains k1)))))
      (finally
        (swap! effects/!effect-registry dissoc ::boom)))))

(deftest chain-cache-misses-on-a-new-registry-test
  (let [c {:items [(item 1 [scale-08])]}
        [t1 k1] (cue-tick {[0 0] c} nil)
        scale-def (effects/get-effect :scale)]
    (effects/register-effect! scale-def)
    (let [[t2 k2] (cue-tick {[0 0] c} k1)
          [t3] (cue-tick {[0 0] c} k2)]
      (is (= t1 t2))
      (is (not (identical? (get-in t1 [[0 0] :all]) (get-in t2 [[0 0] :all]))) "an effect registered again: a miss")
      (is (identical? (get-in t2 [[0 0] :all]) (get-in t3 [[0 0] :all])) "then kept again"))))

(deftest chain-cache-carries-over-in-the-clock-and-offline-test
  (let [cue {:items [(item 1 [scale-08])]}
        state (-> (domains/build-initial-state) (tg/set-cues {[0 0] cue}) (assoc-in [:timing :bpm] 120.0))]
    (testing "the show clock keeps it in its runtime, out of the snapshot"
      (state/init-state! state)
      (show-time/reset-runtime!)
      (events/event-handler {:event/type :grid/trigger-cell :col 0 :row 0})
      (with-redefs [events/dispatch! (fn [_])]
        (let [s1 (show-clock/tick! 0)
              s2 (show-clock/tick! 16666667)
              frame (fn [s] (get-in (first (:cues s)) [:zone-frames :all]))]
          (is (pos? (frame/n (frame s1))))
          (is (identical? (frame s1) (frame s2)) "the very frame of the last tick")
          (is (= 1 (count (:chain-frames @show-time/!runtime))))
          (is (not (contains? s2 :chain-frames)) "not in the snapshot")
          (show-time/reset-runtime!)
          (is (nil? (:chain-frames @show-time/!runtime))))))
    (testing "an offline render keeps its own"
      (let [ticks (vals (offline-render/cue-ticks state (tg/ck 0 0) [0.0 0.5 1.0] {}))
            frames (map #(get-in % [:cues 0 :zone-frames :all]) ticks)]
        (is (= 3 (count (filter #(pos? (frame/n %)) frames))))
        (is (every? #(identical? (first frames) %) frames) "one frame, beat after beat")
        (is (every? #(not (contains? % :chain-frames)) ticks))))))
