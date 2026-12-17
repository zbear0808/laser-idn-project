(ns fixture.staged)

(defn- decode [x]
  (inc x))

(defn receive [x]
  (decode x))
