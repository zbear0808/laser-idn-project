(ns laser-show.animation.effects.zone
  "The zone effects, which move where content goes, never a point: Zone
   pattern (pictures between places on the beat or a press, or a step grid)
   and Reroute (a {from to} table of refs). The render's zone stage runs them
   (their :run-zones); as point effects they are identity. :reach says where
   each can send pictures."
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
  :scope #{:global}
  :parameters zone-patterns/reroute-parameters
  :ui-hints {:renderer :reroute}
  :run-zones zone-remap/run-reroute
  :reach (fn [_state params] (zone-patterns/reroute-reach params))
  :apply-transducer no-point-xf})
