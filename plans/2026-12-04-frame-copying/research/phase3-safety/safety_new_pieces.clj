;; Where the prototype's remaining bytes are: its pieces one by one.
(System/setProperty "probe.repl" "true")
(load-file "scratch/safety_bytes.clj")
(load-file "scratch/safety_new.clj")
(ns perf.safety-new-pieces
  (:require [laser-show.animation.safety :as safety]
            [scratch.safety-new :as new]))
(alias 'sb 'perf.safety-bytes)

(def zone-doubles @#'new/zone-doubles)
(def scratch-of @#'new/scratch)
(def dark-at @#'new/dark-at)
(def parts! @#'new/parts!)
(def cut! @#'new/cut!)
(def clip-frame @#'new/clip-frame)

(let [z (zone-doubles [-0.7 -0.7 0.7 0.7] [])
      w (scratch-of z)
      p [0.8 0.0 1.0 0.6 0.2]
      q [0.81 0.01 1.0 0.6 0.2]
      outside (vec (for [i (range 1000)] [(+ 0.75 (* 1e-4 i)) 0.0 1.0 0.6 0.2]))
      inside (vec (for [i (range 1000)] [(* 1e-4 i) 0.0 1.0 0.6 0.2]))
      show (fn [label b] (println (format "%-52s %,10.1f B" label b)))]
  (show "dark-at" (sb/bytes-per-call (fn [_] (dark-at z 0.8 0.0))))
  (show "parts! (an outside move)" (sb/bytes-per-call (fn [_] (parts! z w p q))))
  (show "(transient [])" (sb/bytes-per-call (fn [_] (transient []))))
  (show "cut! n=0 onto a new transient" (sb/bytes-per-call (fn [_] (cut! z w (transient []) p q 0))))
  (show "persistent! of 1000 conj!" (sb/bytes-per-call (fn [_] (persistent! (reduce conj! (transient []) inside)))))
  (show "parts! (an inside move)" (sb/bytes-per-call (fn [_] (parts! z w [0.1 0.0 1.0 0.6 0.2] [0.11 0.01 1.0 0.6 0.2]))))
  (show "finite-point?" (sb/bytes-per-call (fn [_] (@#'new/finite-point? q))))
  (show "t/blanked?" (sb/bytes-per-call (fn [_] (laser-show.animation.types/blanked? q))))
  (show "full?" (sb/bytes-per-call (fn [_] (@#'new/full? w 1))))
  (show "iterate + conj! 1000" (sb/bytes-per-call (fn [_] (let [^java.util.Iterator it (clojure.lang.RT/iter inside)]
                                                             (loop [out (transient [])] (if (.hasNext it) (recur (conj! out (.next it))) (persistent! out)))))))
  (show "clip-frame, 1000 points inside" (sb/bytes-per-call (fn [_] (clip-frame z w inside))))
  (show "clip-frame, 1000 points outside" (sb/bytes-per-call (fn [_] (clip-frame z w outside))))
  (show "new apply-safety, 1000 outside" (sb/bytes-per-call (fn [_] (new/apply-safety {:limit [-0.7 -0.7 0.7 0.7]} outside)))))

(flush)
(shutdown-agents)
(System/exit 0)
