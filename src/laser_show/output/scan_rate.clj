(ns laser-show.output.scan-rate
  "A projector's scan rate against its driver's :capabilities :scan-rate
   (docs/OUTPUT_DRIVERS.md §1.2): what it runs at, lowered to the driver's
   :max only (clamp, of-projector: the owner's decision 32, 2026-12-03),
   and what an edit of the setting stores, kept in the whole range
   (clamp-to-range). Pure, over a driver's data: its descriptor, or the
   driver map, which has the same :capabilities. So the routing can
   require it without loading the drivers, which output.driver registers
   when it loads (04 #3)."
  (:require [laser-show.animation.cue-timing :as cue-timing]
            [laser-show.idn.stream :as stream]))

(defn- bound
  [b]
  (when-let [b (cue-timing/finite b)]
    (long (Math/min (double stream/MAX_SCAN_RATE) (Math/max (double stream/MIN_SCAN_RATE) (double b))))))

(defn- range-of
  [descriptor]
  (let [caps (get-in descriptor [:capabilities :scan-rate])]
    (when (map? caps) caps)))

(defn clamp
  "What a projector set to rate (pts/s) runs at with its driver
   (descriptor): rate through stream/clamp-scan-rate, then lowered to the
   driver's :max when it is a finite number, the core's 1,000–100,000
   winning last (bound). Its :min doesn't count: a rate under it runs as
   it is (the owner's decision 32, 2026-12-03). nil unless rate is a
   finite number."
  [descriptor rate]
  (when-let [r (stream/clamp-scan-rate rate)]
    (let [hi (bound (:max (range-of descriptor)))]
      (cond-> (long r)
        hi (min hi)))))

(defn clamp-to-range
  "What an edit of the setting stores (driver/clamp-scan-rate, 01 §1):
   rate (pts/s) through stream/clamp-scan-rate, then into the driver's
   :min–:max, each when it is a finite number, the core's 1,000–100,000
   winning last (bound); as on master for every finite bound inside the
   core's range. nil unless rate is a finite number."
  [descriptor rate]
  (when-let [r (stream/clamp-scan-rate rate)]
    (let [{lo :min hi :max} (range-of descriptor)
          lo (bound lo)
          hi (bound hi)]
      (cond-> (long r)
        lo (max lo)
        hi (min hi)))))

(defn of-projector
  "The scan rate a projector set to rate draws at with its driver
   (descriptor): rate, or stream/DEFAULT_SCAN_RATE when it isn't a finite
   number, lowered to the driver's maximum (clamp). Its engine sends at it
   (multi-engine/create-engine-for-projector), and its routing's fit guard
   and cue warnings count with it (routing.rig/routing)."
  [descriptor rate]
  (or (clamp descriptor rate)
      (clamp descriptor stream/DEFAULT_SCAN_RATE)))
