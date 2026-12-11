(ns laser-show.views.components.tuck-bar-test
  "tuck-bar/row-plan: what a bar of fixed-width children shows at a width."
  (:require [clojure.test :refer [deftest is testing]]
            [laser-show.views.components.tuck-bar :as tuck-bar]))

(defn- item [id pref & [lo]] {:id id :role :item :pref pref :min (or lo pref)})

(def ^:private sep {:id nil :role :separator :pref 1.0 :min 1.0})

(def ^:private spacer {:id nil :role :spacer :pref 0.0 :min 0.0})

(def ^:private more {:id "more" :role :overflow :pref 20.0 :min 20.0})

(def ^:private bar
  [(item "name" 100.0 30.0) sep (item "play" 20.0) (item "clock" 80.0) sep (item "zoom" 120.0 60.0)
   spacer sep (item "snap" 40.0) (item "loop" 20.0) sep (item "panels" 40.0) more])

(defn- plan [avail]
  (tuck-bar/row-plan {:children bar :gap 5.0 :avail avail
                      :tuck-order ["zoom" "snap" "loop" "clock"] :give-first ["zoom"]}))

(defn- shown-ids [{:keys [shown]}]
  (vec (keep-indexed (fn [i {:keys [id role]}] (when (shown i) (or id role))) bar)))

(deftest row-plan-test
  (testing "with room, nothing tucks, the overflow hides, every child at its pref"
    (let [p (plan 600.0)]
      (is (= #{} (:tucked p)))
      (is (= ["name" :separator "play" "clock" :separator "zoom" :spacer :separator "snap" "loop" :separator "panels"]
             (shown-ids p)))
      (is (= (mapv :pref bar) (:widths p)))
      (is (= (+ 100 1 20 80 1 120 1 40 20 1 40 (* 5 10)) (long (:width p))) "no gap around the spacer")))
  (testing "a little short, the give-first child shrinks toward its min before anything tucks"
    (let [p (plan 450.0)]
      (is (= #{} (:tucked p)))
      (is (= 96.0 ((:widths p) 5)))
      (is (= 100.0 ((:widths p) 0)) "the name keeps its width")
      (is (= 450.0 (:width p)))))
  (testing "shorter, children tuck in order and the overflow shows"
    (let [p (plan 330.0)]
      (is (= #{"zoom" "snap"} (:tucked p)))
      (is (= ["name" :separator "play" "clock" :spacer :separator "loop" :separator "panels" "more"] (shown-ids p))
          "the separator before an empty section hides")
      (is (<= (:width p) 330.0))))
  (testing "shorter still, a whole section tucks, its separator with it"
    (let [p (plan 300.0)]
      (is (= #{"zoom" "snap" "loop"} (:tucked p)))
      (is (= ["name" :separator "play" "clock" :spacer :separator "panels" "more"] (shown-ids p)))))
  (testing "once everything that can tuck has, the name shrinks toward its min, and no further"
    (let [p (plan 180.0)]
      (is (= #{"zoom" "snap" "loop" "clock"} (:tucked p)))
      (is (= 73.0 ((:widths p) 0)))
      (is (= 180.0 (:width p))))
    (let [p (plan 100.0)]
      (is (= 30.0 ((:widths p) 0)))
      (is (= 137.0 (:width p)) "wider than the bar: nothing else can give")))
  (testing "an id in the tuck order that no child has changes nothing"
    (is (= (plan 300.0)
           (tuck-bar/row-plan {:children bar :gap 5.0 :avail 300.0
                               :tuck-order ["zoom" "gone" "snap" "loop" "clock"] :give-first ["zoom"]})))))
