(ns laser-show.output.fields
  "Driver field specs the built-in drivers share, and the range check that reads a spec's :min and :max. Pure data,
   so a view, a handler and a driver may each require it."
  (:require [laser-show.animation.cue-timing :as cue-timing]))

(set! *warn-on-reflection* true)
(set! *unchecked-math* :warn-on-boxed)

(def port
  "A network port field: a whole number 1–65535. A driver adds its
   :default."
  {:key :port :label "Port" :type :int :min 1 :max 65535})

(defn whole-in-range
  "x when it is an integer within spec's :min and :max, else nil. A bound
   that is left out or isn't a number is no bound."
  [{lo :min hi :max} x]
  (when (and (int? x)
             (or (not (number? lo)) (<= (compare lo x) 0))
             (or (not (number? hi)) (<= (compare x hi) 0)))
    x))

(def lead-ms
  "A buffered projector's lead: how many ms
   of points its driver's queue is kept at, a whole number 5–250."
  {:key :lead-ms :label "Lead" :type :int :min 5 :max 250 :default 30})

(defn clamp-lead-ms
  "x rounded and clamped to lead-ms's range, or nil when x isn't a finite
   number."
  [x]
  (when-let [d (cue-timing/finite x)]
    (-> (Math/round (double d)) (max (long (:min lead-ms))) (min (long (:max lead-ms))))))
