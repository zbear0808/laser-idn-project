;; Bytes per call and per lit point of today's safety stage
;; (laser-show.animation.safety/apply-safety), on real zones and frames:
;;   (a) a frame wholly inside a limit (the every? path),
;;   (b) a frame its limit clips (clip-frame),
;;   (c) a zone with blocked areas (clip-frame, then hold-dark-jumps),
;; each on the realistic scenario's Laser 2 frames (captured at the engine's
;; guard-safety call over 120 ticks) and on the scorecard's 1,000-point
;; circle, with a breakdown by step. Run from the worktree's root:
;;   clj -J-XX:-DoEscapeAnalysis -J-XX:+UseSerialGC -J-Xmx1g -M:mac-arm:dev -i scratch/safety_bytes.clj
;; (escape analysis off: exact counts), or without the -J flags (on).
(ns perf.safety-bytes
  (:require [laser-show.animation.safety :as safety]
            [laser-show.animation.types :as t]
            [laser-show.backend.multi-engine :as multi-engine])
  (:import [com.sun.management ThreadMXBean]
           [java.lang.management ManagementFactory]))

(load-file "plans/2026-12-04-frame-copying/probes/scenarios.clj")
(alias 'sc 'perf.scenarios)

(def ^:private ^ThreadMXBean mx (ManagementFactory/getThreadMXBean))
(defn- bytes-now ^long [] (.getCurrentThreadAllocatedBytes mx))

(def ^:const warm 3000)
(def ^:const measured 500)

(defn bytes-per-call
  "Mean bytes of (f i) over measured calls after warm ones, less the
   loop's own (an empty f's)."
  ^double [f]
  (let [run (fn [g] (dotimes [i warm] (g i))
              (let [b0 (bytes-now)]
                (dotimes [i measured] (g (+ warm i)))
                (/ (- (bytes-now) b0) (double measured))))
        empty-cost (run (fn [_] nil))]
    (- (run f) empty-cost)))


;; Inputs

(defn capture-realistic
  "{pid [[zone frame] …]}: what apply-safety is given for each laser at the
   realistic scenario's ticks 1..n (zone as guard-safety normalized it)."
  [n]
  (sc/play! (sc/realistic-state) sc/realistic-cells)
  (let [s0 (sc/tick! 0)
        lasers (sc/pids s0)
        seen (atom {})
        current (atom nil)
        orig @#'safety/apply-safety]
    (with-redefs [safety/apply-safety (fn [s frame]
                                        (swap! seen update @current (fnil conj []) [s frame])
                                        (orig s frame))]
      (dotimes [i n]
        (let [s (sc/tick! (inc i))]
          (doseq [p lasers]
            (reset! current p)
            (#'multi-engine/projector-frame p s)))))
    @seen))

(defn circle-frame
  "The scorecard's: n lit points on a circle of radius 0.8."
  [n]
  (vec (for [i (range n)]
         (let [a (* 2.0 Math/PI (/ i (double n)))]
           [(* 0.8 (Math/cos a)) (* 0.8 (Math/sin a)) 1.0 0.6 0.2]))))

(defn lit? [pt] (not (t/blanked? pt)))

(defn bbox [frames]
  (let [pts (for [f frames pt f] pt)]
    [(reduce min (map #(% 0) pts)) (reduce min (map #(% 1) pts))
     (reduce max (map #(% 0) pts)) (reduce max (map #(% 1) pts))]))

(defn outside? [[x0 y0 x1 y1] [x y]]
  (not (and (<= x0 x x1) (<= y0 y y1))))


;; The steps, through the private vars

(def clip-frame @#'safety/clip-frame)
(def hold-dark-jumps @#'safety/hold-dark-jumps)
(def intervals safety/intervals)
(def finite-point? @#'safety/finite-point?)
(def in-limit-point? @#'safety/in-limit-point?)

(defn report [label frames zone]
  (let [s (safety/normalize zone)
        n (count frames)
        fv (vec frames)
        pts (/ (reduce + (map count frames)) (double n))
        lits (/ (reduce + (map #(count (filter lit? %)) frames)) (double n))
        outs (/ (reduce + (map #(count (safety/apply-safety s %)) frames)) (double n))
        out-of-limit (/ (reduce + (map (fn [f] (count (filter #(outside? (:limit s) %) f))) frames)) (double n))
        total (bytes-per-call (fn [i] (safety/apply-safety s (fv (mod i n)))))
        norm (bytes-per-call (fn [_] (safety/normalize s)))
        limit (:limit s)
        every (bytes-per-call (fn [i] (every? #(and (finite-point? %) (in-limit-point? limit %)) (fv (mod i n)))))
        clipped (mapv #(clip-frame s %) fv)
        cf (bytes-per-call (fn [i] (clip-frame s (fv (mod i n)))))
        hd (if (seq (:blocked s)) (bytes-per-call (fn [i] (hold-dark-jumps s (clipped (mod i n))))) 0.0)
        ;; intervals of every lit move clip-frame asks about, per frame
        moves (mapv (fn [f]
                      (let [kept (filterv finite-point? f)]
                        (vec (for [k (range (count kept)) :when (lit? (kept k))]
                               [(if (pos? k) (kept (dec k)) (kept k)) (kept k)]))))
                    fv)
        iv (bytes-per-call (fn [i] (let [ms (moves (mod i n))]
                                     (dotimes [j (count ms)] (let [[p q] (ms j)] (intervals s p q))))))
        ;; dark moves hold-dark-jumps asks about (allowed-move?), per frame
        dmoves (mapv (fn [c] (vec (for [k (range 1 (count c))
                                        :when (not (lit? (c k)))]
                                    [(c (dec k)) (c k)])))
                     clipped)
        div (if (seq (:blocked s))
              (bytes-per-call (fn [i] (let [ms (dmoves (mod i n))]
                                        (dotimes [j (count ms)] (let [[p q] (ms j)] (intervals s p q))))))
              0.0)
        nmoves (/ (reduce + (map count moves)) (double n))
        ndmoves (/ (reduce + (map count dmoves)) (double n))]
    (println (format "\n== %s: %d frames, zone %s" label n (pr-str s)))
    (println (format "   points in %.1f (lit %.1f, outside the limit %.1f), out %.1f" pts lits out-of-limit outs))
    (println (format "   apply-safety %,12.0f B/call  %,8.1f B/lit pt  %,8.1f B/pt" total (/ total lits) (/ total pts)))
    (println (format "   normalize    %,12.0f B/call (apply-safety's own; guard-safety's is the same again)" norm))
    (println (format "   every? check %,12.0f B/call (alone, to its first point outside)" every))
    (println (format "   clip-frame   %,12.0f B/call  %,8.1f B/lit pt" cf (/ cf lits)))
    (println (format "     intervals of its %.1f lit moves %,12.0f B/call  %,8.1f B/move" nmoves iv (/ iv (max 1.0 nmoves))))
    (when (seq (:blocked s))
      (println (format "   hold-dark-jumps %,9.0f B/call" hd))
      (println (format "     intervals of its %.1f dark moves %,11.0f B/call  %,8.1f B/move" ndmoves div (/ div (max 1.0 ndmoves)))))
    {:label label :total total :lits lits :pts pts}))

(defn -main []
  (println (sc/machine))
  (let [cap (capture-realistic 120)
        l2 (mapv second (:p2 cap))
        l2-zone (first (first (:p2 cap)))
        box (bbox l2)
        circle [(circle-frame 1000)]]
    (println "Laser 2's zone at guard-safety:" (pr-str l2-zone) "; its frames' box:" (pr-str box)
             "; frames per laser:" (pr-str (update-vals cap count)))
    (println "other lasers' zones:" (pr-str (into {} (map (fn [[p v]] [p (ffirst v)])) cap)))
    (report "(a) realistic Laser 2 frames, a limit of their box" l2 {:limit box :blocked []})
    (report "(a) circle r0.8 x1000, limit 0.9" circle {:limit [-0.9 -0.9 0.9 0.9] :blocked []})
    (report "(b) realistic Laser 2 frames, its limit" l2 l2-zone)
    (report "(b) circle r0.8 x1000, limit 0.7" circle {:limit [-0.7 -0.7 0.7 0.7] :blocked []})
    (report "(c) realistic Laser 2, its limit + one blocked band" l2 (assoc l2-zone :blocked [[-0.3 -1.0 0.0 1.0]]))
    (report "(c) circle, the scorecard's blocked zone" circle {:limit [-0.9 -0.9 0.9 0.9] :blocked [[-0.3 -1.0 0.3 -0.5]]})
    (report "(c) circle, limit 0.9 + 3 blocked areas" circle {:limit [-0.9 -0.9 0.9 0.9]
                                                               :blocked [[-0.3 -1.0 0.3 -0.5] [0.5 -0.2 1.0 0.2] [-0.1 0.6 0.1 1.0]]})
    (report "(c) circle, limit 0.9 + 1 blocked area it misses" circle {:limit [-0.9 -0.9 0.9 0.9] :blocked [[-0.1 -0.1 0.1 0.1]]})))

(when-not (System/getProperty "probe.repl")
  (-main)
  (flush)
  (shutdown-agents)
  (System/exit 0))
