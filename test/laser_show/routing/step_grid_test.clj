(ns laser-show.routing.step-grid-test
  "The step grid's edits (zones plan Z6, 08 §4, §8): every one takes a cue's
   target steps and returns them, with every step naming only rows, each
   once, in row order (target steps invariant 5)."
  (:require [clojure.string :as str]
            [clojure.test :refer [deftest is testing]]
            [laser-show.routing.step-grid :as step-grid]))

(def ^:private A :group/a)
(def ^:private B :group/b)
(def ^:private C :group/c)
(def ^:private D :group/d)

(defn- grid
  ([steps] (grid [A B C] steps))
  ([rows steps] {:rows rows :steps steps :rate 2.0}))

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
    (is (= [A B C] (:rows (step-grid/add-row g C))) "added at the bottom")
    (is (= [[A] [B]] (:steps (step-grid/add-row g C))) "unlit")
    (is (= g (step-grid/add-row g A)) "A is a row already")
    (is (= g (step-grid/add-row g nil)))
    (is (= [A B :graphics] (:rows (step-grid/add-row g :graphics))) "a group can be a row")))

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
    (is (= [B C] (:rows out)))
    (is (= [[B] [B] [C]] (:steps out)) "no step names it any more (invariant 2)")
    (is (= g (step-grid/remove-row g D)) "not a row: nothing")))

(deftest replace-row-rewrites-steps-test
  (let [g (grid [[A B] [B] [A C]])
        out (step-grid/replace-row g A D)]
    (is (= [D B C] (:rows out)) "in A's place")
    (is (= [[D B] [B] [D C]] (:steps out)) "every step that lit A lights D")
    (is (= g (step-grid/replace-row g A B)) "B is a row already: refused")
    (is (= g (step-grid/replace-row g D A)) "D isn't a row")
    (is (= g (step-grid/replace-row g A "graphics")) "not a ref")
    (is (= [:graphics B C] (:rows (step-grid/replace-row g A :graphics))) "a group")))

(deftest move-row-keeps-steps-test
  (let [g (grid [[A B] [C] [A C]])]
    (is (= [B A C] (:rows (step-grid/move-row g A 1))) "down one")
    (is (= [[B A] [C] [A C]] (:steps (step-grid/move-row g A 1))) "each step in the new row order, lighting the same")
    (is (= (lit g) (lit (step-grid/move-row g A 1))))
    (is (= [C A B] (:rows (step-grid/move-row g C -2))) "up two")
    (is (= g (step-grid/move-row g A -1)) "the top row can't go up")
    (is (= g (step-grid/move-row g C 1)) "nor the bottom one down")
    (is (= [B C A] (:rows (step-grid/move-row g A 9))) "past the end: the bottom")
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
    (is (= [A B C] (:rows (step-grid/clear g))) "and the rows")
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

(deftest paste-matches-rows-by-ref-test
  (let [from (grid [B A] [[A] [B] [A B]])
        clip (step-grid/copy from)
        to (grid [A C] [[C] [C] [C] [C]])
        out (step-grid/paste to clip)]
    (is (= {:rows [B A] :steps [[A] [B] [B A]]} clip) "a copy is the rows and the steps")
    (is (= [A C B] (:rows out)) "its rows, then the rows it lacked")
    (is (= [[A] [B] [A B]] (:steps out)) "each ref lights where it did: A's row is A's, whatever its place")
    (is (= 3 (count (:steps out))) "the copied grid's length")
    (is (= 2.0 (:rate out)) "and the rest of the steps stay")
    (is (= to (step-grid/paste to nil)) "nothing copied: nothing")
    (is (= to (step-grid/paste to {:rows [A] :steps []})))))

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
  (let [messy {:rows [A B A C :graphics] :steps [[C A A] [:group/z B] (list B) nil :not-a-step [:graphics]]}
        out (step-grid/normalize messy)]
    (is (= [A B C :graphics] (:rows out)) "rows once each")
    (is (= [[A C] [B] [B] [] [] [:graphics]] (:steps out)) "each step: rows only, once each, in row order; anything else a rest")
    (is (= out (step-grid/normalize out)) "normal is normal")
    (is (= [] (:steps (step-grid/normalize {:rows [A]}))) "no steps")
    (is (= [[] []] (:steps (step-grid/normalize {:rows [] :steps [[A] [B]]}))) "no rows: rests")
    (doseq [bad [7 :auto/left "AB" {:a 1}]]
      (is (= [] (step-grid/rows {:rows bad})) (str ":rows " (pr-str bad) ": no rows, as the render reads them"))
      (is (= {:rows [] :steps [[] []]} (step-grid/normalize {:rows bad :steps [[A] [B]]})) (pr-str bad)))))

(deftest fit-cursor-keeps-the-cursor-inside-the-grid-test
  (let [params {:rows [:a :b :c] :steps [[] [] [] []]}]
    (is (= 4 (step-grid/length params)) "the fixture's length")
    (is (= [1 2] (step-grid/fit-cursor params [1 2])))
    (is (= [2 3] (step-grid/fit-cursor params [7 9])))
    (is (= [0 0] (step-grid/fit-cursor params [-1 -5])))
    (is (= [0 0] (step-grid/fit-cursor params [nil nil])))
    (is (= [0 0] (step-grid/fit-cursor {:rows [] :steps []} [3 3])))))
