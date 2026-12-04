(ns laser-show.output.scan-rate
  "A scan rate kept in a driver's range (docs/OUTPUT_DRIVERS.md §1.2: the
   projector's scan rate is clamped to its driver's :capabilities
   :scan-rate). Pure, over a driver's data: its descriptor, or the driver
   map, which has the same :capabilities. So the routing can require it
   without loading the drivers, which output.driver registers when it
   loads (04 #3)."
  (:require [laser-show.idn.stream :as stream]))

(defn- finite
  "x when it is a finite number, else nil."
  [x]
  (when (and (number? x) (Double/isFinite (double x)))
    x))

(defn clamp
  "rate (pts/s) through stream/clamp-scan-rate, then into the driver's
   :capabilities :scan-rate :min–:max when its descriptor says one (01 §1),
   each bound only if it is a finite number, then through
   stream/clamp-scan-rate again: the core's 1,000–100,000 wins over a
   driver's range outside it, as the streaming engine's does
   (streaming-engine/create-driver-engine). nil unless rate is a finite
   number."
  [descriptor rate]
  (when-let [r (stream/clamp-scan-rate rate)]
    (let [{lo :min hi :max} (get-in descriptor [:capabilities :scan-rate])
          lo (finite lo)
          hi (finite hi)]
      (stream/clamp-scan-rate (cond-> r
                                lo (max lo)
                                hi (min hi))))))

(defn of-projector
  "The scan rate a projector set to rate draws at with its driver
   (descriptor): rate, or stream/DEFAULT_SCAN_RATE when it isn't a finite
   number, kept in the driver's range (clamp). Its engine sends at it
   (multi-engine/create-engine-for-projector), and its routing's fit guard
   and cue warnings count with it (routing.rig/routing)."
  [descriptor rate]
  (or (clamp descriptor rate)
      (clamp descriptor stream/DEFAULT_SCAN_RATE)))
