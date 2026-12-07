(ns laser-show.views.components.status-dot
  "The coloured dot beside a device's or a service's status: a rig card's
   laser, Link and Carabiner, the OSC server, a MIDI device."
  (:require [laser-show.css.core :as css]))

(defn- status-color [status]
  (case status
    (:online :connected :running) (css/green)
    (:occupied :partial) (css/orange)
    :offline (css/red)
    (:connecting :syncing) (css/blue)
    (css/text-muted)))

(defn status-indicator
  "A circle size px across in status's colour: green while it works
   (:online, :connected, :running), orange part of the way (:occupied,
   :partial), red for :offline, blue on the way (:connecting, :syncing),
   else the muted grey. With :id when given."
  [{:keys [id status size]}]
  (cond-> {:fx/type :circle
           :radius (/ size 2)
           :fill (status-color status)}
    id (assoc :id id)))
