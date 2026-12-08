(ns laser-show.triggers.matcher
  "Matching helpers for internal trigger events.")

(defn matches?
  "Returns true when event satisfies pattern. :* and predicate values are supported."
  [event pattern]
  (cond
    (= pattern :*) true
    (fn? pattern) (boolean (pattern event))
    (set? pattern) (contains? pattern event)
    (and (map? pattern) (map? event))
    (every? (fn [[k v]] (matches? (get event k) v)) pattern)
    :else (= event pattern)))
