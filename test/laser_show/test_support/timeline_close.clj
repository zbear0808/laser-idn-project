(ns laser-show.test-support.timeline-close
  "Comparing beats and seconds in the timeline and rekordbox tests.")

(defn close?
  "Are two numbers within 1e-9 of each other?"
  [a b]
  (< (Math/abs (- (double a) (double b))) 1e-9))
