(ns laser-show.output.scan-rate
  "A projector's scan rate against its driver's :capabilities :scan-rate:
   what it runs at, lowered to the driver's
   :max only (clamp, of-projector), and what an edit stores, in the whole
   range (clamp-to-range). Pure over a driver's data, so the routing can
   require it without loading the drivers."
  (:require [laser-show.animation.cue-timing :as cue-timing]
            [laser-show.idn.stream :as stream]))

(set! *warn-on-reflection* true)
(set! *unchecked-math* :warn-on-boxed)

(defn- bound
  [b]
  (when-let [b (cue-timing/finite b)]
    (long (Math/min (double stream/MAX_SCAN_RATE) (Math/max (double stream/MIN_SCAN_RATE) (double b))))))

(defn- range-of
  [descriptor]
  (let [caps (get-in descriptor [:capabilities :scan-rate])]
    (when (map? caps) caps)))

(defn clamp
  "What a projector set to rate (pts/s) runs at with its driver: clamped
   by stream/clamp-scan-rate, then lowered to a finite :max (its :min
   doesn't count), the core's bounds last. nil unless rate is finite."
  [descriptor rate]
  (when-let [r (stream/clamp-scan-rate rate)]
    (let [hi (bound (:max (range-of descriptor)))]
      (cond-> (long r)
        hi (min (long hi))))))

(defn clamp-to-range
  "What an edit of the setting stores: rate (pts/s) clamped by
   stream/clamp-scan-rate, then into the driver's finite :min–:max, the
   core's bounds last. nil unless rate is finite."
  [descriptor rate]
  (when-let [r (stream/clamp-scan-rate rate)]
    (let [{lo :min hi :max} (range-of descriptor)
          lo (bound lo)
          hi (bound hi)]
      (cond-> (long r)
        lo (max (long lo))
        hi (min (long hi))))))

(defn of-projector
  "The scan rate a projector set to rate draws at with its driver: rate
   (stream/DEFAULT_SCAN_RATE unless finite) through clamp. Its engine sends
   at it, and its routing's fit guard counts with it."
  [descriptor rate]
  (or (clamp descriptor rate)
      (clamp descriptor stream/DEFAULT_SCAN_RATE)))

(def warn-above
  "Above this scan rate (pts/s) the Projectors tab warns that most scanners
   overshoot. A warning only: the 1 000–100 000 range stays."
  40000)

(defn too-fast?
  "Is rate (pts/s) above warn-above? False unless rate is a finite number."
  [rate]
  (boolean (when-let [r (cue-timing/finite rate)]
             (> (double r) (double warn-above)))))
