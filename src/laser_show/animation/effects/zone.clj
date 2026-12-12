(ns laser-show.animation.effects.zone
  "The zone category: effects that decide where content goes, never what a
   point is. Where an item goes is its Target (routing.targets).

   Zone pattern and Map cycle (zones plan Z5, 07 §4.3), offered on the
   effects grid (:scope #{:global}): a pattern moves a cue's pictures
   between places on the beat or on a press (routing.zone-remap, its
   :apply-zones; a cue keeps its own in :zone-patterns), and a Map cycle
   picks the zone map (routing.zone-patterns/cycle-pick, its :select-map,
   which the show clock asks). As point effects they are identity: the
   render runs the stage before the point effects, and no transducer reads
   their parameters (routing.zone-patterns has them). A zone pattern can be
   a step grid (zones plan Z6): its style Steps, its :steps the refs each
   step lights."
  (:require [laser-show.animation.effects :as effects]
            [laser-show.routing.zone-patterns :as zone-patterns]
            [laser-show.routing.zone-remap :as zone-remap]))

(set! *warn-on-reflection* true)
(set! *unchecked-math* :warn-on-boxed)

(defn- no-point-xf
  [_time-ms _bpm _params _ctx]
  identity)

(effects/register-effect!
 {:id :zone-pattern
  :name "Zone pattern"
  :category :zone
  :timing :bpm
  :scope #{:global}
  :parameters zone-patterns/pattern-parameters
  :ui-hints {:renderer :zone-pattern}
  :apply-zones zone-remap/apply-pattern
  :run-zones zone-remap/run-pattern
  :apply-transducer no-point-xf})

(effects/register-effect!
 {:id :zone-map-cycle
  :name "Map cycle"
  :category :zone
  :timing :bpm
  :scope #{:global}
  :parameters zone-patterns/cycle-parameters
  :ui-hints {:renderer :map-cycle}
  :select-map zone-patterns/cycle-pick
  :apply-transducer no-point-xf})
