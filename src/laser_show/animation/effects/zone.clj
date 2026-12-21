(ns laser-show.animation.effects.zone
  "The zone effect Reroute, which moves where content goes, never a point: a
   {from to} table of refs. The render's zone stage runs it (its
   :run-zones); as a point effect it does nothing. :reach says where it can
   send pictures."
  (:require [laser-show.animation.effects :as effects]
            [laser-show.routing.reroute :as reroute]
            [laser-show.routing.zone-remap :as zone-remap]))

(set! *warn-on-reflection* true)
(set! *unchecked-math* :warn-on-boxed)

(defn- no-point-op
  [_time-ms _bpm _params _ctx]
  nil)

(effects/register-effect!
 {:id :reroute
  :reads-time? false
  :name "Reroute"
  :category :zone
  :scope #{:global}
  :parameters reroute/parameters
  :ui-hints {:renderer :reroute}
  :run-zones zone-remap/run-reroute
  :reach (fn [_state params] (reroute/reach params))
  :frame-op no-point-op})
