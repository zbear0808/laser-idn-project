(ns fx.core)

(defonce !registry (atom {}))

(defn total [xs]
  (reduce + 0 xs))

(defn scaled [xs k]
  (mapv #(* k %) (filter pos? xs)))

(defn lookup [id]
  (get @!registry id))

(defn stamp [m]
  (assoc m
         :at (System/currentTimeMillis)
         :sum (total (:xs m))
         :scaled (scaled (:xs m) 2)))

(defn counted [xs]
  (let [n (atom 0)]
    (doseq [_ xs] (swap! n inc))
    @n))

(defn bump! [a]
  (swap! a inc))

(defn report [m]
  (str (lookup (:id m)) (total (:xs m))))

(defn fresh-id []
  (random-uuid))

(defn uncovered [x]
  (* 3 (inc x)))

(defn hidden-behind-hub [x]
  (- x))

(defn hub [x]
  (hidden-behind-hub x))

(defn behind-pattern [x]
  (inc x))

(defn hub-two [x]
  (behind-pattern x))

(defn deep-c [x]
  (* x x))

(defn deep-b [x]
  (deep-c x))

(defn deep-a [x]
  (deep-b x))

(defn runner [m]
  (hub-two (hub (uncovered (deep-a (:n (stamp m)))))))
