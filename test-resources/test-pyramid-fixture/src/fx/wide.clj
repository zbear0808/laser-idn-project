(ns fx.wide
  (:require [fx.core :as core]))

(defn summary [m]
  (let [xs (:xs m)
        n (count xs)
        sum (core/total xs)
        doubled (core/scaled xs 2)
        grown (core/uncovered n)
        squared (core/deep-a n)]
    (cond
      (zero? n) {:empty? true}
      (neg? sum) {:negative sum}
      (> n 100) {:many n :sum sum}
      (even? n) {:even n :doubled doubled}
      (odd? n) {:odd n :grown grown :squared squared}
      :else {:at (System/currentTimeMillis)})))
