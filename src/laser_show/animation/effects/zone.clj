(ns laser-show.animation.effects.zone
  "The zone effect Reroute, which moves where content goes, never a point: a
   {from to} table of refs. The render's zone stage runs it (its
   :run-zones); as a point effect it is identity. :reach says where it can
   send pictures."
  (:require [laser-show.animation.effects :as effects]
            [laser-show.routing.zone-patterns :as zone-patterns]
            [laser-show.routing.zone-remap :as zone-remap]))

(set! *warn-on-reflection* true)
(set! *unchecked-math* :warn-on-boxed)

(defn- no-point-xf
  [_time-ms _bpm _params _ctx]
  identity)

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
