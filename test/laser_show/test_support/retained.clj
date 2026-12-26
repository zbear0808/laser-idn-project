(ns laser-show.test-support.retained
  "What a vector keeps alive, for tests of windows that forget."
  (:import [clojure.lang APersistentVector$SubVector]))

(defn held
  "How many elements v keeps alive: its own, or, for a subvec view, all of
   the vector it looks into."
  [v]
  (if (instance? APersistentVector$SubVector v)
    (count (.v ^APersistentVector$SubVector v))
    (count v)))
