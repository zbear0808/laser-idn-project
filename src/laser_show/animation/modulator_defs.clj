(ns laser-show.animation.modulator-defs
  "A modulator's config as made: build-default-modulator."
  (:require [laser-show.animation.modulator-registry :as reg]
            [laser-show.common.util :as u]))

(set! *warn-on-reflection* true)
(set! *unchecked-math* :warn-on-boxed)

(defn build-default-modulator
  "A new :active? modulator config of mod-type with its registry defaults,
   its :min and :max from param-spec's when it has them."
  [mod-type param-spec]
  (let [base-params (reg/get-params mod-type)
        defaults (u/map-into {:type mod-type
                              :active? true}
                             :key :default
                             base-params)]
    (cond-> defaults
      (and (:min param-spec) (not= (:min param-spec) -10.0))
      (assoc :min (:min param-spec))

      (and (:max param-spec) (not= (:max param-spec) 10.0))
      (assoc :max (:max param-spec)))))
