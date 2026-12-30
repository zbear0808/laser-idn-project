(ns laser-show.timeline.poses-test
  (:require [clojure.test :refer [deftest is testing]]
            [laser-show.animation.effects :as effects]
            [laser-show.animation.effects.color]
            [laser-show.animation.effects.shape]
            [laser-show.animation.keyframes :as kf]
            [laser-show.test-support.timeline-close :refer [close?]]
            [laser-show.timeline.poses :as poses]))

(def ^:private window [0.0 8.0])

(defn- fx
  [settings & poses]
  (let [p (:period settings 4.0)]
    {:id :e :effect-id :translate :enabled? true :params {:x 0.0 :y 0.0}
     :keyframe-modulator (merge kf/default-config {:enabled? true :loop-mode :once :period p} settings
                                {:keyframes (mapv (fn [[b x]] {:position (/ (double b) p) :params {:x x :y 0.0} :interpolation :linear}) poses)})}))

(defn- shown [fx] (mapv (fn [b kf] [(/ (Math/round (* 1e6 (double b))) 1e6) (get-in kf [:params :x])]) (poses/beats fx) (get-in fx [:keyframe-modulator :keyframes])))

(defn- edit [fx o] (update (poses/edited fx o window) :effect shown))

(def ^:private three (fx {} [0.0 0.0] [2.0 1.0] [4.0 0.0]))

(deftest editing-keeps-the-other-poses-where-they-are-test
  (testing "a pose past the period grows it"
    (is (= {:effect [[0.0 0.0] [2.0 1.0] [4.0 0.0] [7.0 0.0]] :idxs #{3}} (edit three {:edit :add :beat 7.0}))))
  (testing "one between takes what plays there"
    (is (= {:effect [[0.0 0.0] [1.0 0.5] [2.0 1.0] [4.0 0.0]] :idxs #{1}} (edit three {:edit :add :beat 1.0})))
    (is (= {:effect (shown three) :idxs #{1}} (edit three {:edit :add :beat 2.0})) "one there already: picked, not doubled"))
  (testing "moved past another, picked where it lands"
    (is (= {:effect [[0.0 0.0] [4.0 0.0] [5.0 1.0]] :idxs #{2}} (edit three {:edit :move :idxs #{1} :by [3.0 0.0]})))
    (is (= {:effect [[4.0 0.0] [6.0 1.0] [8.0 0.0]] :idxs #{0 1 2}} (edit three {:edit :move :idxs #{0 1 2} :by [99.0 0.0]})) "together, to the clip's end"))
  (testing "onto another: it takes that one's place"
    (is (= {:effect [[0.0 0.0] [4.0 1.0]] :idxs #{1}} (edit three {:edit :move :idxs #{1} :by [2.0 0.0]}))))
  (testing "up and down sets the value drawn, and no other"
    (let [{:keys [effect]} (poses/edited three {:edit :move :idxs #{1} :by [0.0 -0.1] :param-key :x} window)
          {:keys [min max]} (:x (effects/automatable-specs :translate))]
      (is (close? (- 1.0 (* 0.1 (- max min))) (get-in effect [:keyframe-modulator :keyframes 1 :params :x])))
      (is (= 0.0 (get-in effect [:keyframe-modulator :keyframes 1 :params :y])))))
  (testing "nothing to edit: itself"
    (doseq [o [{:edit :move :idxs #{9} :by [1.0 0.0]} {:edit :move :idxs #{1} :by [##NaN 0.0]} {:edit :shape :idxs #{0} :shape :wobble} {:edit :add :beat "2"} {:edit :gone}]]
      (is (= three (:effect (poses/edited three o window))) (pr-str o)))))

(deftest first-and-last-pose-test
  (let [plain {:id :e :effect-id :translate :params {:x {:type :sine :value 0.5 :min 0.0 :max 1.0}}}
        {:keys [effect idxs]} (poses/edited plain {:edit :add :beat 3.0} window)]
    (is (= [[3.0 0.5]] (shown effect)) "holds what the effect had, a modulator's static value")
    (is (= #{0} idxs))
    (is (poses/posed? effect))
    (is (false? (get-in effect [:params :x :active?])) "poses and modulators are exclusive")
    (testing "started: one at each end of the clip, once, over a period of at least a beat"
      (doseq [[window period] [[[0.0 1.0] 1.0] [[0.0 8.0] 8.0] [[2.0 3.0] 3.0] [[0.0 0.5] 1.0]]
              :let [effect (poses/started plain window)]]
        (is (= [(mapv #(vector % 0.5) window) period false true]
               [(shown effect) (poses/period effect) (poses/loops? effect) (poses/posed? effect)])
            (pr-str window)))))
  (let [{:keys [effect]} (poses/edited (fx {} [1.0 0.7]) {:edit :delete :idxs #{0}} window)]
    (is (nil? (:keyframe-modulator effect)))
    (is (= 0.7 (get-in effect [:params :x])) "the effect stays as it looked")))

(deftest keyframes-switched-off-come-back-test
  (let [off (assoc-in three [:keyframe-modulator :enabled?] false)]
    (is (= [[0.0 0.0] [2.0 1.0] [3.0 0.5] [4.0 0.0]] (shown (:effect (poses/edited off {:edit :add :beat 3.0} window)))) "none of them lost")
    (is (= 4 (count (shown (:effect (poses/edited off {:edit :paste :beat 3.0 :poses (poses/copied three #{1})} window)))))))
  (let [spatial (assoc-in three [:keyframe-modulator :driver] :pos-x)]
    (doseq [o [{:edit :add :beat 1.0} {:edit :paste :beat 1.0 :poses (poses/copied three #{1})}]]
      (is (= spatial (:effect (poses/edited spatial o window))) "keyframes across the shape aren't replaced"))))

(deftest looping-poses-test
  (let [looping (:effect (poses/edited three {:edit :loop :every 6.0} window))]
    (is (= (shown three) (shown looping)) "no pose moves")
    (is (= [6.0 true] [(poses/period looping) (poses/loops? looping)]))
    (is (= [[0 0.0 false] [1 2.0 false] [2 4.0 false] [0 6.0 true] [1 8.0 true]] (mapv (juxt :pose :beat :again?) (poses/marks looping [0.0 8.0]))))
    (testing "a clip trimmed or split past the first loop: every pose shown, edited by its place in the loop"
      (is (= [[1 8.0 false] [2 10.0 false] [0 12.0 false]] (mapv (juxt :pose :beat :again?) (poses/marks looping [7.0 13.0]))))
      (is (= [1.0 1.0] (last (shown (:effect (poses/edited (fx {:loop-mode :loop :period 6.0} [0.0 0.0]) {:edit :paste :beat -9.0 :poses (poses/copied three #{1})} [7.0 9.0]))))) "pasted from a marker before it: at its start")
      (doseq [w [[2.0 14.0] [7.0 19.0]]]
        (is (= [[0.0 0.0] [1.0 0.5] [2.0 1.0] [4.0 0.0]] (shown (:effect (poses/edited looping {:edit :add :beat 13.0} w)))) (pr-str w))
        (is (= [[0.25 0.0] [2.0 1.0] [4.0 0.0]] (shown (:effect (poses/edited looping {:edit :move :idxs #{0} :by [0.25 0.0]} w)))) (pr-str w))))
    (is (= {:effect [[0.0 0.0] [1.0 0.5] [2.0 1.0] [4.0 0.0]] :idxs #{1}} (edit looping {:edit :add :beat 7.0})) "in a later loop: the pose it repeats")
    (is (= 6.0 (peek (mapv first (:effect (edit looping {:edit :move :idxs #{2} :by [9.0 0.0]}))))) "no further than the loop")
    (is (= looping (:effect (poses/edited looping {:edit :loop :every 3.0} window))) "never shorter than its last pose")
    (is (= (shown three) (:effect (edit looping {:edit :loop :every nil}))))))

(deftest loop-spans-test
  (let [quarter (fx {:loop-mode :loop :period 0.25} [0.0 0.0])]
    (is (= [[60.0 0.25] [60.25 0.25]] (poses/loop-spans quarter [60.1 60.5] 0.01)) "those in view, however many came before")
    (is (= [[59.0 1.0] [60.0 1.0]] (poses/loop-spans quarter [59.5 61.0] 0.8)) "too short to see: some as one")
    (is (= [[0.0 4.0]] (poses/loop-spans three [2.0 90.0] 0.01)) "played once")))

(deftest copies-of-poses-test
  (let [copied (poses/copied three #{1 2})]
    (is (= [[0.0 1.0] [2.0 0.0]] (mapv (juxt :beat (comp :x :params)) copied)))
    (is (= {:effect [[0.0 0.0] [2.0 1.0] [4.0 1.0] [6.0 0.0]] :idxs #{2 3}} (edit three {:edit :paste :beat 4.0 :poses copied})) "over the one there")
    (is (= [[0.0 0.0] [2.0 1.0] [4.0 0.0] [7.0 1.0]] (:effect (edit three {:edit :paste :beat 7.0 :poses copied}))) "none past the clip")
    (is (= [2.0 4.0] (mapv first (take 2 (:effect (update (poses/edited {:id :e :effect-id :translate} {:edit :paste :beat -8.0 :poses copied} [2.0 8.0]) :effect shown))))) "a marker before the clip: from its start")
    (is (= #{:x :y} (set (keys (:params (first (get-in (poses/edited three {:edit :paste :beat 0.0 :poses [{:beat 0.0 :params {:x 1.0 :angle 4.0}}]} window)
                                                       [:effect :keyframe-modulator :keyframes]))))))
        "another effect's: only the values this one has")))

(deftest posed-test
  (is (poses/posed? three))
  (doseq [other [{:driver :pos-x} {:time-unit :seconds} {:restart-on :tap} {:enabled? false} {:keyframes []}]]
    (is (not (poses/posed? (update three :keyframe-modulator merge other))) (pr-str other))))

(deftest addable-test
  (let [listed (fn [fx] (update-vals (poses/addable fx) #(if (coll? %) (mapv :key %) %)))
        bare {:id :e :effect-id :translate :params {:x 0.0 :y 0.0}}]
    (is (= {:poses? true :curves [:x :y] :waves [:x :y]} (listed bare)))
    (is (= {:poses? true :curves [:y] :waves [:y]} (listed (assoc bare :automation {:x [[0.0 0.5]]}))) "a wave under a curve wouldn't play")
    (is (= {:poses? true :curves [:x :y] :waves [:y]} (listed (assoc-in bare [:params :x] {:type :sine :active? true}))))
    (is (= [:x :y] (:waves (listed (assoc-in bare [:params :x] {:type :sine :active? false :value 0.0})))) "one switched off can come back")
    (is (= {:poses? false :curves [:x :y] :waves []} (listed three)) "keyframes switch waves off")
    (doseq [other [{:driver :pos-x} {:time-unit :seconds} {:restart-on :hit}]]
      (is (false? (:poses? (listed (update three :keyframe-modulator merge other)))) (str "keyframes a pose lane can't show aren't replaced: " other)))
    (is (= {:poses? false :curves [:angle] :waves [:angle]} (listed {:effect-id :rotation})))
    (is (= {:poses? false :curves [] :waves []} (listed {:effect-id :no-such-effect})))))

(deftest posable-test
  (is (= #{:translate :scale :corner-pin :warp :set-color}
         (into #{} (comp (filter effects/posable?) (map :id)) (map effects/get-effect [:translate :scale :corner-pin :warp :set-color :rotation :set-hue :clip :saturation])))))
