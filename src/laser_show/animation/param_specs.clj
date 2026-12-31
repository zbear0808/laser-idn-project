(ns laser-show.animation.param-specs
  "An item's parameters as its effect or preset defines them. Pure."
  (:require [laser-show.animation.effects :as effects]
            [laser-show.animation.presets :as presets]
            [laser-show.common.util :as u]))

(set! *warn-on-reflection* true)
(set! *unchecked-math* :warn-on-boxed)

(defn item-parameters
  "The definitions of item's parameters: an effect's from the effect registry, a cue
   item's or a clip's from its preset; nil when it has neither."
  [item]
  (cond
    (:effect-id item) (:parameters (effects/get-effect (:effect-id item)))
    (:preset-id item) (:parameters (presets/presets-by-id (:preset-id item)))))

(defn item-param-spec
  "The definition of item's param-key (item-parameters), or nil."
  [item param-key]
  (u/seek #(= param-key (:key %)) (item-parameters item)))

(defn has-color?
  "Whether item has a colour of its own to pick: :red, :green and :blue as one."
  [item]
  (boolean (:color-group? (item-param-spec item :red))))
