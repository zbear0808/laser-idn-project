(ns fx.safe)

(defn guard [x]
  (when (pos? (System/nanoTime)) x))
