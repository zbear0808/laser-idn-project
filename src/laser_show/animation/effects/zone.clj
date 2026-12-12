(ns laser-show.animation.effects.zone
  "The zone category: effects that decide where content goes, never what a
   point is. Where an item goes is its Target (routing.targets).

   Zone pattern (zones plan Z5, 07 §4.3), offered on the effects grid
   (:scope #{:global}): it moves a cue's pictures between places on the
   beat or on a press (routing.zone-remap/run-pattern, its :run-zones; a cue keeps
   its own in :zone-patterns). As a point effect it is identity: the
   render runs the stage before the point effects, and no transducer reads
   its parameters (routing.zone-patterns has them). A zone pattern can be
   a step grid (zones plan Z6): its style Steps, its :steps the refs each
   step lights.

   Reroute, offered there too and on a cue: a {from to} table of refs
   (:table, a :ref-table, never modulated or keyframed) that moves each
   frame drawn into a from to its to, by the frame's literal key
   (routing.zone-remap/run-reroute). It has no step.

   Each says where it can send pictures, :reach (animation.effects/
   register-effect!): zone-patterns/reach and zone-patterns/reroute-reach."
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
  :run-zones zone-remap/run-pattern
  :reach zone-patterns/reach
  :apply-transducer no-point-xf})

(effects/register-effect!
 {:id :reroute
  :name "Reroute"
  :category :zone
  :timing :static
  :scope #{:global}
  :parameters zone-patterns/reroute-parameters
  :ui-hints {:renderer :reroute}
  :run-zones zone-remap/run-reroute
  :reach (fn [_state params] (zone-patterns/reroute-reach params))
  :apply-transducer no-point-xf})
