(ns laser-show.events.handlers.zone-step
  "The Zone step key (07 §7.3): :zone-step/press bumps the :zone-step
   pulse that steps and modulators can step or restart on, skipped in
   E-STOP; :zone-step/pointer is the STEP pad's press, and
   :zone-step/clear-control forgets its keys."
  (:require [laser-show.common.util :as u]
            [laser-show.events.handlers.vibes :as vibes]
            [laser-show.state.extractors :as ex]))

(defn- handle-pointer
  [{:keys [fx/event state]}]
  (if (= :press (vibes/pointer-action event))
    {:dispatch {:event/type :zone-step/press :src :pad}}
    {:state state}))

(defn- handle-press
  [{:keys [state]}]
  {:state (if (ex/estop? state)
            state
            (update-in state [:playback :pulses :zone-step :id] (fnil inc 0)))})

(defn- handle-clear-control
  [{:keys [state]}]
  {:state (update-in state [:config :input :trigger-map]
                     (fnil u/remove-vals {}) #(= :zone-step (:type %)))})

(defn handle
  "Dispatch :zone-step/* events."
  [{:keys [event/type] :as event}]
  (case type
    :zone-step/pointer (handle-pointer event)
    :zone-step/press (handle-press event)
    :zone-step/clear-control (handle-clear-control event)
    {}))
