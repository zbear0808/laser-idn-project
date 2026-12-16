(ns laser-show.animation.svg-path-test
  (:require [clojure.test :refer [deftest is testing]]
            [laser-show.animation.svg-path :as svg-path])
  (:import [java.awt.geom AffineTransform Path2D PathIterator Point2D$Double]))

(defn- svgp-segments [^Path2D p]
  (let [it (.getPathIterator p nil)
        c (double-array 6)]
    (loop [out []]
      (if (.isDone it)
        out
        (let [t (.currentSegment it c)
              n ({PathIterator/SEG_MOVETO 2 PathIterator/SEG_LINETO 2 PathIterator/SEG_QUADTO 4
                  PathIterator/SEG_CUBICTO 6 PathIterator/SEG_CLOSE 0} t)]
          (.next it)
          (recur (conj out (into [({0 :M 1 :L 2 :Q 3 :C 4 :Z} t)] (map #(/ (Math/round (* 1000.0 (double %))) 1000.0)) (take n c)))))))))

(defn- svgp-of [d] (svgp-segments (:path (svg-path/path d))))

(deftest commands-test
  (testing "absolute and relative lines, H, V, Z and a subpath after Z"
    (is (= [[:M 0.0 0.0] [:L 10.0 0.0] [:L 15.0 0.0] [:L 15.0 5.0] [:Z] [:M 1.0 1.0] [:L 2.0 -0.5] [:L 2.5 2.5]]
           (svgp-of "M0 0 L10 0 h5 v5 z m1 1 l1-1.5.5 3"))))
  (testing "implicit linetos after a moveto, absolute and relative"
    (is (= [[:M 1.0 1.0] [:L 2.0 2.0] [:L 3.0 3.0]] (svgp-of "M1 1 2 2 3 3")))
    (is (= [[:M 1.0 1.0] [:L 2.0 2.0] [:L 3.0 3.0]] (svgp-of "m1 1 1 1 1 1"))))
  (testing "C and S reflect the last control point; Q and T likewise"
    (is (= [[:M 0.0 0.0] [:C 0.0 10.0 10.0 10.0 10.0 0.0] [:C 10.0 -10.0 20.0 -10.0 20.0 0.0]]
           (svgp-of "M0 0 C0 10 10 10 10 0 S20 -10 20 0")))
    (is (= [[:M 0.0 0.0] [:C 0.0 0.0 5.0 5.0 10.0 0.0]] (svgp-of "M0 0 S5 5 10 0")) "S with no C before: the current point")
    (is (= [[:M 0.0 0.0] [:Q 5.0 10.0 10.0 0.0] [:Q 15.0 -10.0 20.0 0.0]] (svgp-of "M0 0 Q5 10 10 0 T20 0")))
    (is (= [[:M 0.0 0.0] [:Q 5.0 10.0 10.0 0.0] [:Q 15.0 -10.0 20.0 0.0]] (svgp-of "M0 0 q5 10 10 0 t10 0"))))
  (testing "a lineto after Z starts at the subpath's start"
    (is (= [[:M 5.0 5.0] [:L 10.0 5.0] [:Z] [:M 5.0 5.0] [:L 5.0 10.0]] (svgp-of "M5 5 H10 Z V10"))))
  (testing "numbers packed as exported: signs, exponents, dots"
    (is (= [[:M 10.0 120.0] [:L 1.5 0.5] [:L 100.0 -25.0] [:L 190.0 180.0]] (svgp-of "M10,120L1.5.5,100-2.5e1,190,180")))))

(defn- svgp-on-ellipse? [[x y] cx cy rx ry]
  (< (Math/abs (- 1.0 (+ (Math/pow (/ (- x cx) rx) 2) (Math/pow (/ (- y cy) ry) 2)))) 1e-3))

(defn- svgp-flattened [d]
  (let [it (.getPathIterator ^Path2D (:path (svg-path/path d)) nil 0.001)
        c (double-array 6)]
    (loop [out []]
      (if (.isDone it)
        out
        (let [t (.currentSegment it c)]
          (.next it)
          (recur (if (= t PathIterator/SEG_CLOSE) out (conj out [(aget c 0) (aget c 1)]))))))))

(deftest arc-endpoint-to-centre-test
  (testing "a half circle from (0,0) to (10,0), radius 5: every point is on it, through y = -5 (sweep 1)"
    (let [pts (svgp-flattened "M0 0 A5 5 0 0 1 10 0")]
      (is (every? #(svgp-on-ellipse? % 5.0 0.0 5.0 5.0) pts))
      (is (< (Math/abs (+ 5.0 (double (apply min (map second pts))))) 1e-3))
      (is (= [10.0 0.0] (mapv #(/ (Math/round (* 1e6 (double %))) 1e6) (peek pts))))))
  (testing "the large-arc and sweep flags pick which of the four arcs"
    (let [small (svgp-flattened "M0 0 A10 10 0 0 1 10 0")
          large (svgp-flattened "M0 0 A10 10 0 1 1 10 0")]
      (is (< (Math/abs (double (apply min (map second small)))) 2.0))
      (is (> (Math/abs (double (apply min (map second large)))) 15.0))))
  (testing "radii too small are scaled up (F.6.6); a zero radius is a line; the same end draws nothing"
    (is (every? #(svgp-on-ellipse? % 5.0 0.0 5.0 5.0) (svgp-flattened "M0 0 A1 1 0 0 1 10 0")))
    (is (= [[:M 0.0 0.0] [:L 10.0 0.0]] (svgp-of "M0 0 A0 5 0 0 1 10 0")))
    (is (= [[:M 0.0 0.0]] (svgp-of "M0 0 A5 5 0 0 1 0 0"))))
  (testing "packed flags"
    (is (= (svgp-of "M20 150a5 5 0 1 0 10 0") (svgp-of "M20 150a5 5 0 1010 0"))))
  (testing "a rotated ellipse"
    (let [pts (svgp-flattened "M0 0 A20 10 90 0 1 0 40")
          tr (AffineTransform/getRotateInstance (Math/toRadians -90.0) 0.0 20.0)]
      (is (every? (fn [[x y]] (let [p (.transform tr (Point2D$Double. x y) nil)]
                                (svgp-on-ellipse? [(.getX p) (.getY p)] 0.0 20.0 20.0 10.0)))
                  pts)))))

(deftest bad-path-data-stops-at-the-error-test
  (is (= {:segments [[:M 0.0 0.0] [:L 10.0 0.0]] :error? true}
         (let [r (svg-path/path "M0 0 L10 0 L5")] {:segments (svgp-segments (:path r)) :error? (:error? r)})))
  (is (= [[:M 0.0 0.0] [:L 10.0 0.0]] (svgp-of "M0 0 L10 0 x 5 5")))
  (is (:error? (svg-path/path "M0 0 L10 NaN")))
  (is (:error? (svg-path/path "M0 0 A5 5 0 2 1 10 0")) "a flag that isn't 0 or 1")
  (is (= {:segments [] :error? true} (let [r (svg-path/path "L10 10")] {:segments (svgp-segments (:path r)) :error? (:error? r)}))
      "a path not starting with a moveto draws nothing")
  (doseq [d [nil "" "   " 42]]
    (is (= [] (svgp-of d)) (pr-str d))
    (is (false? (:error? (svg-path/path d))) (pr-str d))))

(defn- svgp-matrix [^AffineTransform at]
  (when at
    (let [m (double-array 6)]
      (.getMatrix at m)
      (mapv #(/ (Math/round (* 1e6 (double %))) 1e6) m))))

(deftest transform-list-test
  (is (= [2.0 0.0 0.0 2.0 10.0 0.0] (svgp-matrix (svg-path/transform "translate(10,0) scale(2)"))) "left to right")
  (is (= [1.0 0.0 0.0 1.0 5.0 0.0] (svgp-matrix (svg-path/transform "translate(5)"))))
  (is (= [3.0 0.0 0.0 3.0 0.0 0.0] (svgp-matrix (svg-path/transform "scale(3)"))))
  (is (= [0.0 1.0 -1.0 0.0 10.0 0.0] (svgp-matrix (svg-path/transform "rotate(90, 5, 5)"))))
  (is (= [1.0 2.0 3.0 4.0 5.0 6.0] (svgp-matrix (svg-path/transform "matrix(1,2,3,4,5,6)"))))
  (is (= [1.0 0.0 1.0 1.0 0.0 0.0] (svgp-matrix (svg-path/transform "skewX(45)"))))
  (is (= [1.0 1.0 0.0 1.0 0.0 0.0] (svgp-matrix (svg-path/transform "skewY(45)"))))
  (is (= [1.0 0.0 0.0 1.0 0.0 0.0] (svgp-matrix (svg-path/transform nil))))
  (is (= [1.0 0.0 0.0 1.0 0.0 0.0] (svgp-matrix (svg-path/transform " "))))
  (doseq [bad ["rotate(30 x)" "translate(1 2 3)" "spin(4)" "scale(2) junk" "matrix(1 2 3)"]]
    (is (nil? (svg-path/transform bad)) bad)))

(deftest length-test
  (is (= 10.0 (svg-path/length "10")))
  (is (= 10.0 (svg-path/length " 10px ")))
  (is (< (Math/abs (- 37.795275590551185 (double (svg-path/length "10mm")))) 1e-9))
  (is (= 96.0 (svg-path/length "1in")))
  (is (= 16.0 (svg-path/length "12pt")))
  (is (= 0.0 (svg-path/length nil)))
  (is (= ##Inf (svg-path/length "1e999")))
  (doseq [bad ["5%" "2em" "1ex" "10vw" "NaN" "abc"]]
    (is (nil? (svg-path/length bad)) bad)))
