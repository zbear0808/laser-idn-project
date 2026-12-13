(ns laser-show.animation.effects.points
  "Decimate: thins a frame to a target fps at a scan rate, a budget of
   ⌊kpps · 1000 / fps⌋ points, never taking a point the fit guard keeps
   (fit-guard/thin), with no floor. It buffers the whole frame; a per-point
   modulator after it reads the count from before. chain-decimate reads a
   laser's for the cue warnings."
  (:require [laser-show.animation.chains :as chains]
            [laser-show.animation.cue-timing :as cue-timing]
            [laser-show.animation.effects :as effects]
            [laser-show.animation.fit-guard :as fit-guard]))

(set! *warn-on-reflection* true)
(set! *unchecked-math* :warn-on-boxed)

(def ^:private kpps-param
  {:key :kpps :label "Scan rate (kpps)" :type :int :default 25 :min 1 :max 100})

(def ^:private fps-param
  {:key :fps :label "Target fps" :type :int :default 30 :min 5 :max 120})

(defn- in-range
  ^double [v param]
  (cue-timing/finite-in v (double (:min param)) (double (:max param)) (double (:default param))))

(defn- decimate
  [frame kpps fps]
  (let [n (count frame)
        budget (fit-guard/budget (* 1000.0 (double kpps)) fps)]
    (if (<= n budget)
      frame
      (fit-guard/thin frame (- n budget)))))

(defn- decimate-xf
  [time-ms bpm params ctx]
  (let [{:keys [kpps fps]} (effects/resolve-params-global params time-ms bpm ctx)
        kpps (in-range kpps kpps-param)
        fps (in-range fps fps-param)]
    (fn [rf]
      (let [points (volatile! (transient []))]
        (fn
          ([] (rf))
          ([result]
           (let [frame (persistent! @points)]
             (vreset! points (transient []))
             (rf (reduce rf result (decimate frame kpps fps)))))
          ([result point]
           (vswap! points conj! point)
           result))))))

(defn chain-decimate
  "{:budget :kpps :fps} of the enabled Decimate in a calibration chain's items
   with the smallest budget, read from its params (a modulated one at its
   default) without running the chain; nil without one."
  [items]
  (reduce (fn [best {:keys [params keyframe-modulator]}]
            (let [params (if (:enabled? keyframe-modulator) {} params)
                  kpps (in-range (:kpps params) kpps-param)
                  fps (in-range (:fps params) fps-param)
                  budget (fit-guard/budget (* 1000.0 kpps) fps)]
              (if (or (nil? best) (< budget (long (:budget best))))
                {:budget budget :kpps kpps :fps fps}
                best)))
          nil
          (filter #(= :decimate (:effect-id %)) (chains/flatten-chain items))))

(effects/register-effect!
 {:id :decimate
  :name "Decimate"
  :category #{:shape :calibration}
  :parameters [kpps-param fps-param]
  :apply-transducer decimate-xf})
