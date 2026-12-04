;; Bytes per call and per lit point of the phase 3 prototype
;; (scratch/safety_new.clj) against today's apply-safety, on the cases of
;; scratch/safety_bytes.clj. Run from the worktree's root:
;;   clj -J-XX:-DoEscapeAnalysis -J-XX:+UseSerialGC -J-Xmx1g -M:mac-arm:dev -i scratch/safety_new_bytes.clj
(System/setProperty "probe.repl" "true")
(load-file "scratch/safety_bytes.clj")
(load-file "scratch/safety_new.clj")
(ns perf.safety-new-bytes
  (:require [laser-show.animation.safety :as safety]
            [laser-show.animation.types :as t]
            [scratch.safety-new :as new]))
(alias 'sb 'perf.safety-bytes)

(def ^:private zone-doubles @#'new/zone-doubles)
(def ^:private scratch-of @#'new/scratch)
(def ^:private wholly-inside? @#'new/wholly-inside?)
(def ^:private clip-frame @#'new/clip-frame)
(def ^:private hold-2 @#'new/hold-dark-jumps)
(def ^:private hold-3 @#'new/hold-dark-jumps-3)

(defn- row [label frames zone]
  (let [s (safety/normalize zone)
        fv (vec frames)
        n (count fv)
        lits (/ (reduce + (map #(count (filter sb/lit? %)) fv)) (double n))
        pts (/ (reduce + (map count fv)) (double n))
        per (fn [f] (sb/bytes-per-call (fn [i] (f s (fv (mod i n))))))
        old (per safety/apply-safety)
        v2 (per new/apply-safety)
        v3 (per new/apply-safety-3)
        z (zone-doubles (:limit s) (:blocked s))
        inside (sb/bytes-per-call (fn [i] (wholly-inside? z (fv (mod i n)))))
        cf (sb/bytes-per-call (fn [i] (clip-frame z (scratch-of z) (fv (mod i n)))))
        clipped (mapv #(clip-frame z (scratch-of z) %) fv)
        h2 (if (seq (:blocked s)) (sb/bytes-per-call (fn [i] (hold-2 z (scratch-of z) (clipped (mod i n))))) 0.0)
        h3 (if (seq (:blocked s)) (sb/bytes-per-call (fn [i] (hold-3 z (scratch-of z) (clipped (mod i n))))) 0.0)
        out (/ (reduce + (map #(count (new/apply-safety s %)) fv)) (double n))]
    (println (format "\n== %s (%d frames, %.0f points, %.0f lit, %.0f out)" label n pts lits out))
    (println (format "   today      %,11.0f B/call %,8.1f B/lit pt" old (/ old lits)))
    (println (format "   steps 1-2  %,11.0f B/call %,8.1f B/lit pt  (%.1f %% of today)" v2 (/ v2 lits) (* 100 (/ v2 old))))
    (println (format "   step 3     %,11.0f B/call %,8.1f B/lit pt  (%.1f %% of today)" v3 (/ v3 lits) (* 100 (/ v3 old))))
    (println (format "   parts: reduce check %,.0f, clip-frame %,.0f, hold-dark-jumps step 2 %,.0f / step 3 %,.0f, normalize ~1-2 K"
                     inside cf h2 h3))))

(println (perf.scenarios/machine))
(let [cap (sb/capture-realistic 120)
      l2 (mapv second (:p2 cap))
      l2-zone (first (first (:p2 cap)))
      box (sb/bbox l2)
      circle [(sb/circle-frame 1000)]]
  (row "(a) realistic Laser 2, a limit of its box" l2 {:limit box :blocked []})
  (row "(a) circle 1000, limit 0.9" circle {:limit [-0.9 -0.9 0.9 0.9] :blocked []})
  (row "(b) realistic Laser 2, its limit" l2 l2-zone)
  (row "(b) circle 1000, limit 0.7" circle {:limit [-0.7 -0.7 0.7 0.7] :blocked []})
  (row "(c) realistic Laser 2, its limit + a blocked band" l2 (assoc l2-zone :blocked [[-0.3 -1.0 0.0 1.0]]))
  (row "(c) circle, the scorecard's blocked zone" circle {:limit [-0.9 -0.9 0.9 0.9] :blocked [[-0.3 -1.0 0.3 -0.5]]})
  (row "(c) circle, 3 blocked areas" circle {:limit [-0.9 -0.9 0.9 0.9]
                                             :blocked [[-0.3 -1.0 0.3 -0.5] [0.5 -0.2 1.0 0.2] [-0.1 0.6 0.1 1.0]]}))

(flush)
(shutdown-agents)
(System/exit 0)
