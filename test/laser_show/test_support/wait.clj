(ns laser-show.test-support.wait
  "Bounded waits for tests off the FX thread, on System/nanoTime
   (plans/2026-12-04-tech-debt/09-test-suite.md P1): until polls for a
   value to come, holds-for checks that one stays, and gated holds a call
   until the test lets it go.")

(defn- nap!
  [deadline every-ms]
  (let [left-ns (- (long deadline) (System/nanoTime))]
    (Thread/sleep (max 0 (min (long every-ms) (quot (+ left-ns 999999) 1000000))))))

(def ^:private until-defaults {:timeout-ms 3000 :every-ms 5})

(def ^:private holds-defaults {:every-ms 5})

(defn until
  "Poll pred every every-ms (5) until it returns a truthy value, and return
   that value. At timeout-ms (3000) it gives up: the last poll is at or
   after the deadline, and its value (falsy) is returned. A throw from pred
   is thrown."
  ([pred] (until pred {}))
  ([pred opts]
   (let [{:keys [timeout-ms every-ms]} (merge until-defaults opts)
         deadline (+ (System/nanoTime) (* 1000000 (long timeout-ms)))]
     (loop []
       (let [now (System/nanoTime)
             v (pred)]
         (if (or v (<= deadline now))
           v
           (do (nap! deadline every-ms) (recur))))))))

(defn holds-for
  "True when pred is truthy at every poll, every every-ms (5), for ms: the
   last poll is at or after ms. False at the first poll that sees it falsy.
   A throw from pred is thrown."
  ([ms pred] (holds-for ms pred {}))
  ([ms pred opts]
   (let [{:keys [every-ms]} (merge holds-defaults opts)
         deadline (+ (System/nanoTime) (* 1000000 (long ms)))]
     (loop []
       (let [now (System/nanoTime)]
         (cond
           (not (pred)) false
           (<= deadline now) true
           :else (do (nap! deadline every-ms) (recur))))))))

(defn gated
  "f behind a gate: the fn it returns delivers entered, waits until gate is
   delivered, then calls f with its arguments."
  [f entered gate]
  (fn [& args]
    (deliver entered true)
    @gate
    (apply f args)))
