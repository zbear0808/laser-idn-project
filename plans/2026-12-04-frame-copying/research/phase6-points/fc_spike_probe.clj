;; What types.clj's four makers building VP5 points (scratch/fc_types.clj)
;; would do to the allocation scorecard's own metrics: nothing in src/ is
;; edited; the makers are redefined in this JVM. Every other point literal
;; (safety's dark points, frames' jumps, compose's fits, the guard's dims,
;; RGB curves, sanitize) still makes vectors, and every reader is as it is:
;; the first step of a spike. Bytes per call, the scorecard's own counting.
;; From fcr4's root, the scorecard's JVM options, without then with VP5:
;;   clj -J-XX:-DoEscapeAnalysis -J-XX:+UseSerialGC -J-Xmx1g -J-Dglass.platform=headless -J-Dprism.order=sw -J-Djava.awt.headless=true -Sdeps "$(cat scratch/deps.edn)" -M:mac-arm:dev -i scratch/fc_spike_probe.clj
;;   ... -J-Dfc.vp5=true ...
(load-file "scratch/fc_types.clj")
(require '[laser-show.perf.scorecard-test]
         '[laser-show.animation.types :as t])
(import '[fc.types VP5])
(set! *warn-on-reflection* true)

(defmacro px
  "Coordinate k (x y r g b) of point p as a double: VP5's field, or the
   vector's value."
  [p k]
  (let [s (gensym "p")
        hinted (with-meta s {:tag 'fc.types.VP5})
        idx (get '{x t/X y t/Y r t/R g t/G b t/B} k)]
    `(let [~s ~p]
       (if (instance? VP5 ~s) (~(symbol (str ".-" k)) ~hinted) (double (~s ~idx))))))

(defn- unit ^double [^double v] (cond (< v 0.0) 0.0 (> v 1.0) 1.0 :else v))
(defn- clamp1 ^double [^double v] (cond (< v -1.0) -1.0 (> v 1.0) 1.0 :else v))

(def vp5-makers
  {#'t/make-point (fn ([x y] (VP5. (clamp1 (double x)) (clamp1 (double y)) 1.0 1.0 1.0 nil))
                    ([x y r g b] (VP5. (clamp1 (double x)) (clamp1 (double y)) (unit (double r)) (unit (double g)) (unit (double b)) nil)))
   #'t/blanked-point (fn [x y] (VP5. (clamp1 (double x)) (clamp1 (double y)) 0.0 0.0 0.0 nil))
   #'t/update-point-xy (fn ([pt ^double nx ^double ny]
                            (VP5. (if (Double/isFinite nx) (Math/clamp nx -1.0 1.0) nx)
                                  (if (Double/isFinite ny) (Math/clamp ny -1.0 1.0) ny)
                                  (px pt r) (px pt g) (px pt b) nil))
                         ([pt ^double nx ^double ny clamp?]
                          (VP5. (if (and clamp? (Double/isFinite nx)) (Math/clamp nx -1.0 1.0) nx)
                                (if (and clamp? (Double/isFinite ny)) (Math/clamp ny -1.0 1.0) ny)
                                (px pt r) (px pt g) (px pt b) nil)))
   #'t/update-point-rgb (fn [pt ^double nr ^double ng ^double nb]
                          (VP5. (px pt x) (px pt y) (unit nr) (unit ng) (unit nb) nil))})

(def vp5? (Boolean/getBoolean "fc.vp5"))
(println "VP5 makers?" vp5? "| EA off?" (some #(= % "-XX:-DoEscapeAnalysis") (.getInputArguments (java.lang.management.ManagementFactory/getRuntimeMXBean))))
(let [metrics (if vp5?
                (with-redefs-fn vp5-makers #(#'laser-show.perf.scorecard-test/count-metrics))
                (#'laser-show.perf.scorecard-test/count-metrics))]
  (doseq [[k {:keys [bytes errors points]}] metrics]
    (println (format "%-26s %,12d B/call%s" (name k) (Math/round (double bytes))
                     (if (seq errors) (str "  ERRORS " (pr-str errors)) "")))))
(shutdown-agents)
(System/exit 0)
