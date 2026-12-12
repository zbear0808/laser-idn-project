(ns laser-show.routing.step-grid-test
  "The step grid's edits (zones plan Z6, 08 §4, §8): every one takes a zone
   pattern's params and returns them, with every step naming only rows, each
   once, in row order (08 invariant 2)."
  (:require [clojure.string :as str]
            [clojure.test :refer [deftest is testing]]
            [laser-show.routing.step-grid :as step-grid]
            [laser-show.routing.zone-patterns :as zone-patterns]))

(def ^:private A :group/a)
(def ^:private B :group/b)
(def ^:private C :group/c)
(def ^:private D :group/d)

(def ^:private lasers [:p1 :p2 :p3 :p4])

(defn- grid
  ([steps] (grid [A B C] steps))
  ([rows steps] {:style :steps :zones rows :steps steps :rate 2.0}))

(defn- lit
  [params]
  (mapv set (:steps params)))

(deftest toggle-adds-and-removes-test
  (let [g (grid [[] [] []])]
    (is (= [[A] [] []] (:steps (step-grid/toggle g A 0))) "an unlit cell lights")
    (is (= [[] [] []] (:steps (step-grid/toggle (step-grid/toggle g A 0) A 0))) "a lit one clears")
    (is (= [[A C] [] []] (:steps (-> g (step-grid/toggle C 0) (step-grid/toggle A 0)))) "two rows on one step")
    (testing "outside the grid, or not a row: nothing changes"
      (is (= g (step-grid/toggle g D 0)) "D isn't a row")
      (is (= g (step-grid/toggle g A 3)) "there's no step 3")
      (is (= g (step-grid/toggle g A -1)))
      (is (= g (step-grid/toggle g nil 0))))))

(deftest steps-keep-row-order-test
  (is (= [[A B C]] (:steps (reduce #(step-grid/toggle %1 %2 0) (grid [[]]) [C A B]))) "lit in any order: in row order")
  (is (= [[C A]] (:steps (reduce #(step-grid/toggle %1 %2 0) (grid [C B A] [[]]) [A C]))) "the rows' order, not the refs'")
  (is (= [[B]] (:steps (step-grid/toggle (grid [[B B A]]) A 0))) "a ref twice is lit once"))

(deftest paint-sets-not-toggles-test
  (let [g (grid [[A] []])]
    (is (= [[A] []] (:steps (step-grid/paint g A 0 true))) "painting a lit cell on leaves it on")
    (is (= [[A] [A]] (:steps (step-grid/paint g A 1 true))))
    (is (= [[] []] (:steps (step-grid/paint g A 0 false))))
    (is (= [[A] []] (:steps (step-grid/paint g A 1 false))) "painting an unlit cell off leaves it off")))

(deftest lit-test
  (let [g (grid [[A C] []])]
    (is (true? (step-grid/lit? g A 0)))
    (is (false? (step-grid/lit? g B 0)))
    (is (false? (step-grid/lit? g A 1)))
    (is (false? (step-grid/lit? g A 7)) "outside the grid")))

(deftest set-length-pads-and-cuts-test
  (let [g (grid [[A] [B] [C] [A B]])]
    (is (= [[A] [B] [C] [A B] [] [] [] []] (:steps (step-grid/set-length g 8))) "longer: rests at the end")
    (is (= [[A] [B]] (:steps (step-grid/set-length g 2))) "shorter: the end is cut")
    (is (= [[A]] (:steps (step-grid/set-length g 1))) "1 is the shortest")
    (is (= [[A]] (:steps (step-grid/set-length g 0))) "0 is 1")
    (is (= [[A]] (:steps (step-grid/set-length g -5))))
    (is (= 64 (count (:steps (step-grid/set-length g 64)))) "64 is the longest")
    (is (= 64 (count (:steps (step-grid/set-length g 99)))))
    (is (= g (step-grid/set-length g 4)) "the same length: the same grid")
    (is (= g (step-grid/set-length g "8")) "not a number: nothing")
    (is (= [8 16 32] [step-grid/new-length 16 32]) "8 steps a new grid (Z6-Q1 A)")))

(deftest add-row-refuses-a-row-twice-test
  (let [g (grid [A B] [[A] [B]])]
    (is (= [A B C] (:zones (step-grid/add-row g C))) "added at the bottom")
    (is (= [[A] [B]] (:steps (step-grid/add-row g C))) "unlit")
    (is (= g (step-grid/add-row g A)) "A is a row already")
    (is (= g (step-grid/add-row g :lane/lasers)) "Every laser can't be a row (S-4)")
    (is (= g (step-grid/add-row g nil)))
    (is (= [A B :graphics] (:zones (step-grid/add-row g :graphics))) "a group can be a row")))

(deftest next-row-is-left-right-then-each-laser-test
  (testing "zone maps removal Q5 A, on a rig of lasers p1, p2, p3: + Row adds the first of Left, Right, then each laser's own group, not a row yet"
    (let [e [:p1 :p2 :p3]
          next-of #(step-grid/next-row (grid % [[]]) e)]
      (is (= :auto/left (next-of [])))
      (is (= :auto/right (next-of [:auto/left])))
      (is (= :auto/left (next-of [:auto/right])) "the first one free")
      (is (= :auto.laser/p1 (next-of [:auto/left :auto/right])))
      (is (= :auto.laser/p2 (next-of [:auto/left :auto/right :auto.laser/p1 :graphics])) "another row doesn't count")
      (is (nil? (next-of [:auto/left :auto/right :auto.laser/p1 :auto.laser/p2 :auto.laser/p3])) "every one is a row: nothing")
      (is (= :auto/right (step-grid/next-row (grid [:auto/left] [[]]) [])) "no laser: Left and Right still")
      (is (nil? (step-grid/next-row (grid [:auto/left :auto/right] [[]]) [])))))
  (testing "rig order: the lasers as given"
    (is (= :auto.laser/p3 (step-grid/next-row (grid [:auto/left :auto/right] [[]]) [:p3 :p1])))))

(deftest remove-row-clears-its-steps-test
  (let [g (grid [[A B] [B] [A C]])
        out (step-grid/remove-row g A)]
    (is (= [B C] (:zones out)))
    (is (= [[B] [B] [C]] (:steps out)) "no step names it any more (invariant 2)")
    (is (= g (step-grid/remove-row g D)) "not a row: nothing")))

(deftest replace-row-rewrites-steps-test
  (let [g (grid [[A B] [B] [A C]])
        out (step-grid/replace-row g A D)]
    (is (= [D B C] (:zones out)) "in A's place")
    (is (= [[D B] [B] [D C]] (:steps out)) "every step that lit A lights D")
    (is (= g (step-grid/replace-row g A B)) "B is a row already: refused")
    (is (= g (step-grid/replace-row g D A)) "D isn't a row")
    (is (= g (step-grid/replace-row g A :lane/lasers)))
    (is (= [:graphics B C] (:zones (step-grid/replace-row g A :graphics))) "a group")))

(deftest move-row-keeps-steps-test
  (let [g (grid [[A B] [C] [A C]])]
    (is (= [B A C] (:zones (step-grid/move-row g A 1))) "down one")
    (is (= [[B A] [C] [A C]] (:steps (step-grid/move-row g A 1))) "each step in the new row order, lighting the same")
    (is (= (lit g) (lit (step-grid/move-row g A 1))))
    (is (= [C A B] (:zones (step-grid/move-row g C -2))) "up two")
    (is (= g (step-grid/move-row g A -1)) "the top row can't go up")
    (is (= g (step-grid/move-row g C 1)) "nor the bottom one down")
    (is (= [B C A] (:zones (step-grid/move-row g A 9))) "past the end: the bottom")
    (is (= g (step-grid/move-row g D 1)))))

(deftest fill-row-test
  (let [g (grid [[B] [B] [] [] [] [] [] []])]
    (is (= (vec (repeat 8 #{A})) (mapv #(set (filter #{A} %)) (:steps (step-grid/fill-row g A 1)))) "every step")
    (is (= [[A B] [B] [A] [] [A] [] [A] []] (:steps (step-grid/fill-row g A 2))) "every 2nd, from the first; the others clear")
    (is (= [[A B] [B] [] [] [A] [] [] []] (:steps (step-grid/fill-row g A 4))) "every 4th")
    (is (= [[A B] [B] [A] [] [A] [] [A] []] (:steps (step-grid/fill-row (step-grid/fill-row g A 1) A 2))) "it sets the row, not adds to it")
    (is (= g (step-grid/fill-row g D 2)))
    (is (= g (step-grid/fill-row g A 0)))))

(deftest clear-row-step-and-grid-test
  (let [g (grid [[A B] [B C] [A]])]
    (is (= [[B] [B C] []] (:steps (step-grid/clear-row g A))))
    (is (= [[A B] [] [A]] (:steps (step-grid/clear-step g 1))))
    (is (= [[A B] [A B C] [A]] (:steps (step-grid/fill-step g 1))) "Light every row")
    (is (= [[] [] []] (:steps (step-grid/clear g))) "Clear keeps the length")
    (is (= [A B C] (:zones (step-grid/clear g))) "and the rows")
    (is (= g (step-grid/clear-step g 5)))))

(deftest rotate-test
  (let [g (grid [[A] [B] [C] []])]
    (is (= [[] [A] [B] [C]] (:steps (step-grid/rotate g 1))) "one step later, the last wrapping to the first")
    (is (= [[B] [C] [] [A]] (:steps (step-grid/rotate g -1))) "one step earlier")
    (is (= g (step-grid/rotate g 4)) "a whole turn")
    (is (= (step-grid/rotate g 1) (step-grid/rotate g 5)))
    (is (= (step-grid/rotate g -1) (step-grid/rotate (step-grid/rotate (step-grid/rotate g 1) 1) 1)))
    (is (= (grid []) (step-grid/rotate (grid []) 1)) "no steps")))

(def ^:private abcd [A B C D])

(defn- letters
  [steps]
  (str/join " · " (map #(str/join " " (map (comp str/upper-case name) %)) steps)))

(deftest from-style-test
  (let [g (grid abcd (vec (repeat 8 [])))
        start #(letters (:steps (step-grid/from-style g % 8)))]
    (is (= "A C · B D · A C · B D · A C · B D · A C · B D" (start :alternate)))
    (is (= "A · B · C · D · A · B · C · D" (start :chase)))
    (is (= "A · B · C · D · C · B · A · B" (start :ping-pong)))
    (is (= "C · A · C · B · D · C · A · D" (start :random)) "seed 0")
    (is (= "B C · A D · B C · A D · B C · A D · B C · A D" (start :center-out)))
    (is (= (letters (repeat 8 abcd)) (start :all-on)))
    (testing "it is Z5's lit-set, step by step: invariant 6"
      (is (= "A B · B C · C D · A D" (letters (:steps (step-grid/from-style (assoc g :width 2) :chase 4))))
          "a two-wide Chase: the pattern's own width, each step in row order")
      (is (every? (fn [step] (= step (filterv (set step) abcd))) (:steps (step-grid/from-style g :random 8))) "in row order"))
    (is (= 16 (count (:steps (step-grid/from-style g :chase 16)))) "the length it is given")
    (is (= [[] []] (:steps (step-grid/from-style (grid [] [[]]) :chase 2))) "no rows: rests")))

(deftest center-out-test
  (is (= "B · A C · B · A C · B · A C" (letters (step-grid/center-out [A B C] 6))) "3 rows: the middle, then one further out")
  (is (= "B C · A D · B C · A D" (letters (step-grid/center-out abcd 4))) "4 rows: the middle two")
  (is (= "C · B D · A E · C · B D · A E" (letters (step-grid/center-out [A B C D :group/e] 6))) "5 rows")
  (is (= "A · A" (letters (step-grid/center-out [A] 2))) "1 row")
  (is (= "A B · A B" (letters (step-grid/center-out [A B] 2))) "2 rows: both are the middle")
  (is (= [[] []] (step-grid/center-out [] 2)) "no rows"))

(deftest every-laser-becomes-a-row-per-laser-test
  (testing "Every laser can't be a row (its length changes with the rig): it becomes a row per laser, each its own group (S-4, zone maps removal Q5 A)"
    (is (= [:auto.laser/p1 :auto.laser/p2 :auto.laser/p3 :auto.laser/p4] (step-grid/grid-rows [:lane/lasers] lasers)))
    (is (= [:auto/left :auto/right] (step-grid/grid-rows [:lane/lasers] [:p1])) "one laser: Left and Right")
    (is (= [:auto/left :auto/right] (step-grid/grid-rows [:lane/lasers] [])) "none: Left and Right")
    (is (= [:graphics :auto.laser/p1 :auto.laser/p2 :auto.laser/p3] (step-grid/grid-rows [:graphics :lane/lasers] [:p1 :p2 :p3])) "in its place")
    (is (= [:auto.laser/p2 :auto.laser/p1] (step-grid/grid-rows [:lane/lasers :auto.laser/p1] [:p2 :p1])) "a laser the lane has already, once")
    (is (= [A :graphics] (step-grid/grid-rows [A :graphics A] lasers)) "no Every laser: the refs, once each"))
  (testing "which rows it became, for the window's note"
    (is (= [:auto.laser/p1 :auto.laser/p2] (step-grid/became-rows [:lane/lasers] [:p1 :p2])))
    (is (= [:auto.laser/p2] (step-grid/became-rows [:lane/lasers :auto.laser/p1] [:p1 :p2])))
    (is (nil? (step-grid/became-rows [A B] lasers)))))

(deftest as-grid-test
  (testing "a pattern becomes a grid of its own style's first 8 steps, at its own rate, so it plays the same for them"
    (let [chase (:params (zone-patterns/preset-instance :chase :cue))
          out (step-grid/as-grid (assoc chase :zones abcd :rate 1.5 :step-on :hit) lasers)]
      (is (= :steps (:style out)))
      (is (= "A · B · C · D · A · B · C · D" (letters (:steps out))))
      (is (= [1.5 :hit :cue] ((juxt :rate :step-on :clock) out)) "its rate, its Step on, its clock")
      (is (false? (:follow-pads? out)) "a grid doesn't follow the pads (Z6-Q2 A)")))
  (testing "Every laser: a row per laser of the rig"
    (let [out (step-grid/as-grid (:params (zone-patterns/preset-instance :chase :cell)) [:p1 :p2 :p3])]
      (is (= [:auto.laser/p1 :auto.laser/p2 :auto.laser/p3] (:zones out)))
      (is (= "P1 · P2 · P3 · P1 · P2 · P3 · P1 · P2" (letters (:steps out))))))
  (testing "a pattern a grid can't copy (Shift and Swap trade what's in the zones) starts as a new grid does, Alternate"
    (is (= "LEFT · RIGHT · LEFT · RIGHT · LEFT · RIGHT · LEFT · RIGHT"
           (letters (:steps (step-grid/as-grid (:params (zone-patterns/preset-instance :swap :cue)) [:p1])))))
    (is (= "LEFT · RIGHT · LEFT · RIGHT · LEFT · RIGHT · LEFT · RIGHT"
           (letters (:steps (step-grid/as-grid (:params (zone-patterns/preset-instance :shift :cue)) [:p1]))))
        "Shift's preset is over Left and Right (zone maps removal Q1)")
    (is (= "A C · B D · A C · B D · A C · B D · A C · B D"
           (letters (:steps (step-grid/as-grid {:style :shift :zones [A B C D]} [:p1]))))
        "one saved over A to D")
    (is (= "A · B · A · B · A · B · A · B" (letters (:steps (step-grid/as-grid {:style :steps :zones [A B] :steps []} [:p1]))))
        "Steps with no steps yet"))
  (testing "a grid stays as it is"
    (let [g (grid [[A] [] [B C]])]
      (is (= g (step-grid/as-grid g lasers)))
      (is (step-grid/grid? g))
      (is (not (step-grid/grid? (assoc g :steps []))))
      (is (not (step-grid/grid? (assoc g :style :chase))))))
  (testing "a pattern that was a grid, its style switched since, gets its steps back"
    (let [g (assoc (grid [[A] [] [B C]]) :style :chase :follow-pads? true)]
      (is (= (assoc g :style :steps) (step-grid/as-grid g lasers)) "the steps, the rows and whether it follows the pads, as they were"))))

(deftest paste-matches-rows-by-ref-test
  (let [from (grid [B A] [[A] [B] [A B]])
        clip (step-grid/copy from)
        to (grid [A C] [[C] [C] [C] [C]])
        out (step-grid/paste to clip)]
    (is (= {:zones [B A] :steps [[A] [B] [B A]]} clip) "a copy is the rows and the steps")
    (is (= [A C B] (:zones out)) "its rows, then the rows it lacked")
    (is (= [[A] [B] [A B]] (:steps out)) "each ref lights where it did: A's row is A's, whatever its place")
    (is (= 3 (count (:steps out))) "the copied grid's length")
    (is (= 2.0 (:rate out)) "and the rest of the pattern stays")
    (is (= to (step-grid/paste to nil)) "nothing copied: nothing")
    (is (= to (step-grid/paste to {:zones [A] :steps []})))))

(deftest cell-at-test
  (let [at #(step-grid/cell-at %1 %2 28.0 24.0 3 8)]
    (is (= [0 0] (at 0.0 0.0)) "the top-left corner")
    (is (= [0 0] (at 27.9 23.9)))
    (is (= [1 1] (at 28.0 24.0)) "a cell's edge is the next cell's")
    (is (= [2 7] (at 223.9 71.9)) "the bottom-right cell")
    (is (nil? (at 224.0 10.0)) "past the last step")
    (is (nil? (at 10.0 72.0)) "below the last row")
    (is (nil? (at -0.1 10.0)) "left of the grid")
    (is (nil? (at 10.0 -3.0)) "above it")
    (is (nil? (step-grid/cell-at 10.0 10.0 28.0 24.0 0 8)) "no rows")
    (is (nil? (step-grid/cell-at 10.0 10.0 0.0 24.0 3 8)) "no width")))

(deftest line-cells-test
  (is (= [[0 1] [0 2] [0 3] [0 4]] (step-grid/line-cells [0 1] [0 4])) "along a row, every cell crossed")
  (is (= [[0 4] [0 3] [0 2]] (step-grid/line-cells [0 4] [0 2])) "backwards")
  (is (= [[0 0] [1 1] [2 2]] (step-grid/line-cells [0 0] [2 2])))
  (is (= [[1 5]] (step-grid/line-cells [1 5] [1 5])))
  (is (= [[0 3]] (step-grid/line-cells nil [0 3])) "no cell before: just this one"))

(deftest normalize-test
  (let [messy {:style :steps :zones [A B A C :graphics] :steps [[C A A] [:group/z B] (list B) nil :not-a-step [:graphics]]}
        out (step-grid/normalize messy)]
    (is (= [A B C :graphics] (:zones out)) "rows once each")
    (is (= [[A C] [B] [B] [] [] [:graphics]] (:steps out)) "each step: rows only, once each, in row order; anything else a rest")
    (is (= out (step-grid/normalize out)) "normal is normal")
    (is (= [] (:steps (step-grid/normalize {:style :steps :zones [A]}))) "no steps")
    (is (= [[] []] (:steps (step-grid/normalize {:zones [] :steps [[A] [B]]}))) "no rows: rests")))

(deftest locate-pattern-test
  (let [p-id #uuid "00000000-0000-0000-0000-0000000005a1"
        q-id #uuid "00000000-0000-0000-0000-0000000005b2"
        p (assoc (zone-patterns/preset-instance :steps :cell) :id p-id)
        q (assoc (zone-patterns/preset-instance :chase :cell) :id q-id)
        scale {:effect-id :scale :id #uuid "00000000-0000-0000-0000-0000000005c3" :params {}}]
    (is (= {:effect-path [1] :instance p} (step-grid/locate-pattern [q p] p-id)) "by its id, wherever it is")
    (is (= {:effect-path [1 :items 0] :instance p}
           (step-grid/locate-pattern [q {:type :group :id #uuid "00000000-0000-0000-0000-0000000005d4" :items [p]}] p-id))
        "in a group too")
    (is (nil? (step-grid/locate-pattern [q] p-id)) "gone: nothing, not what took its place")
    (is (nil? (step-grid/locate-pattern [scale] (:id scale))) "not a zone pattern")
    (is (nil? (step-grid/locate-pattern [(dissoc q :id)] nil)) "no id finds nothing, not an item without one")
    (is (nil? (step-grid/locate-pattern [(assoc q :id :q)] :q)) "an id that isn't a UUID")
    (is (nil? (step-grid/locate-pattern nil p-id)))))

(deftest fit-cursor-keeps-the-cursor-inside-the-grid-test
  (let [params {:zones [:a :b :c] :steps [[] [] [] []]}]
    (is (= 4 (step-grid/length params)) "the fixture's length")
    (is (= [1 2] (step-grid/fit-cursor params [1 2])))
    (is (= [2 3] (step-grid/fit-cursor params [7 9])))
    (is (= [0 0] (step-grid/fit-cursor params [-1 -5])))
    (is (= [0 0] (step-grid/fit-cursor params [nil nil])))
    (is (= [0 0] (step-grid/fit-cursor {:zones [] :steps []} [3 3])))))
