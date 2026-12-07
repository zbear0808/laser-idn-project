(ns laser-show.views.components.text
  "Text the views share for ids and numbers."
  (:require [laser-show.animation.cue-timing :as cue-timing]))

(defn whole-long
  "x as a long when it is a whole number a long holds, else nil: NaN, the
   infinities, a fraction and |x| past 2^63 (a bad saved value, review 04
   A1) are not whole, so a caller draws them as a fraction."
  [x]
  (when-let [d (cue-timing/finite x)]
    (let [d (double d)]
      (when (and (== d (Math/rint d))
                 (<= (double Long/MIN_VALUE) d (double Long/MAX_VALUE)))
        (long d)))))
