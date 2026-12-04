;; Why the array branch (origin/z/array-instead-of-vec, Jan 2026) got no
;; faster (plans/2026-12-04-frame-copying §1.4): the same work timed on the
;; branch's tip (c269be82, frames as double[][], effects mutate a clone)
;; and on its base (47358f4b, frames as vectors of [x y r g b], effects as
;; transducers). Run from a worktree of either, with JavaFX 28 for cljfx:
;;   clj -Sdeps '{:aliases {:jfx {:extra-deps {org.openjfx/javafx-base$mac-aarch64 {:mvn/version "28-ea+11"} org.openjfx/javafx-controls$mac-aarch64 {:mvn/version "28-ea+11"} org.openjfx/javafx-graphics$mac-aarch64 {:mvn/version "28-ea+11"}}}}}' -M:jfx -i <this file>
(ns perf.array-branch
  (:require [laser-show.animation.effects :as effects]
            [laser-show.animation.effects.color]
            [laser-show.animation.effects.intensity]
            [laser-show.animation.effects.shape]
            [laser-show.animation.presets :as presets])
  (:import [com.sun.management ThreadMXBean]
           [java.lang.management ManagementFactory]))

(def ^:private ^ThreadMXBean mx (ManagementFactory/getThreadMXBean))

(defn- per-call [f warm runs]
  (dotimes [_ warm] (f))
  (let [b0 (.getCurrentThreadAllocatedBytes mx)
        _ (dotimes [_ runs] (f))
        bytes (/ (- (.getCurrentThreadAllocatedBytes mx) b0) (double runs))
        ns (vec (sort (for [_ (range runs)] (let [t0 (System/nanoTime)] (f) (- (System/nanoTime) t0)))))]
    [bytes (/ (nth ns (quot runs 2)) 1e3)]))

(defn- fx [id params] {:effect-id id :enabled? true :params params})

(def ^:private chains
  [["scale, static" [(fx :scale {:x-scale 0.9 :y-scale 0.9})]]
   ["rotation, on a sine" [(fx :rotation {:angle {:type :sine :min 0.0 :max 360.0 :period 4.0}})]]
   ["4 static: intensity, scale, rotation, hue" [(fx :intensity {:amount 0.8}) (fx :scale {:x-scale 0.9 :y-scale 0.9})
                                                 (fx :rotation {:angle 10.0}) (fx :hue-shift {:degrees 20.0})]]
   ["intensity, per point (pos-x)" [(fx :intensity {:amount {:type :pos-x :min 0.2 :max 1.0}})]]])

(defn -main []
  (let [os (ManagementFactory/getOperatingSystemMXBean)
        frame (presets/generate-frame-with-params :circle {:num-points 999})]
    (println (format "%s, load %.2f, Java %s; frame %s of %d points"
                     (System/getProperty "user.dir") (.getSystemLoadAverage os) (System/getProperty "java.version")
                     (.getSimpleName (class frame)) (count frame)))
    (let [[b us] (per-call #(presets/generate-frame-with-params :circle {:num-points 999}) 3000 2000)]
      (println (format "  %-42s %,10.0f bytes %8.1f µs" "generate a 1,000-point circle" b us)))
    (doseq [[label effects] chains
            :let [chain {:effects effects}]]
      (let [[b us] (per-call #(effects/apply-effect-chain frame chain 1000.0 120.0 nil {}) 3000 2000)]
        (println (format "  %-42s %,10.0f bytes %8.1f µs" label b us))))))

(-main)
(shutdown-agents)
(System/exit 0)
