(ns laser-show.test-support.points
  "Checks on LaserPoints ([x y r g b]) for tests.")

(defn finite-point?
  "Whether every value of pt is a finite number."
  [pt]
  (every? #(and (number? %) (Double/isFinite (double %))) pt))
