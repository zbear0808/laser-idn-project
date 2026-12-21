(ns laser-show.animation.registries
  "The effect and modulator registries as data for app state: they are
   namespace atoms no subscription sees, so :registries/published puts their
   descriptors (without fns) in [:backend :registries], never saved or
   undone, at start and after a code reload. An event names an effect by id."
  (:require [laser-show.animation.effects :as effects]
            [laser-show.animation.modulator-registry :as reg]
            [laser-show.common.util :as u]))

(set! *warn-on-reflection* true)
(set! *unchecked-math* :warn-on-boxed)

(defn- descriptor
  [registration]
  (with-meta (u/remove-vals registration fn?) nil))

(defn descriptors
  "What is registered now: {:effects {id descriptor} :modulators {type
   descriptor}}."
  []
  {:effects (update-vals @effects/!effect-registry descriptor)
   :modulators (update-vals @reg/!modulators descriptor)})

(defn published-event
  "The :registries/published event for what is registered now
   (descriptors)."
  []
  (assoc (descriptors) :event/type :registries/published))
