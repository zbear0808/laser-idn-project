(ns laser-show.events.handlers.zone-patterns
  "Zone patterns and the pattern pads (zones plan Z5, 07 §6): :zone-patterns/*
   (a cue's pattern from its Pattern chip, a cue's Reroute from its Reroute
   chip, a new pattern or Reroute cell)
   and :pattern-pads/* (a pad's press, its timing, its key, and the STEP
   pad). Routed for \"zone-patterns\" and \"pattern-pads\"
   (events/handlers.clj).

   A cue keeps its patterns in :zone-patterns, a chain of one in v1, so the
   pattern window edits it with the chain, modulator and keyframe events on
   the :cue-zone-patterns domain (chain-paths/chain-config).

   A pad's press is a performer's: it reads the show clock (the
   :show-clock/read effect hands it the beats), then switches the style of
   every pattern that follows the pads at once or on the next beat, or bar
   (routing.zone-patterns/schedule-style, routing.pad-timing's rule). It is
   live: never an undo step, never unsaved, never saved (Z5-Q3 A). The clock writes
   no app state: a due switch comes back as :show-clock/pattern-due
   (handlers/timing.clj). STEP presses the Zone step key, one more pulse
   source ([:playback :pulses :zone-step]), which the clock stamps at its
   next tick."
  (:require [laser-show.animation.chains :as chains]
            [laser-show.common.util :as u]
            [laser-show.events.handlers.vibes :as vibes]
            [laser-show.routing.zone-patterns :as zone-patterns]
            [laser-show.timeline.shows :as shows])
  (:import [javafx.scene.input MouseEvent]))

(defn- style? [style] (some #{style} zone-patterns/styles))

(defn- zone-pattern-item? [item] (= :zone-pattern (:effect-id item)))

(defn- without-zone-patterns
  [cue]
  (let [others (u/removev zone-pattern-item? (:zone-patterns cue))]
    (if (seq others) (assoc cue :zone-patterns others) (dissoc cue :zone-patterns))))

(defn reroute-window
  "The event that opens the effect window on the Reroute of the cue
   playing under cue-key."
  [cue-key]
  {:event/type :ui/open-dialog :dialog-id :zone-pattern-editor :data {:cue-key cue-key :effect-id :reroute}})

(defn- handle-set-cue-pattern
  [{:keys [cue-key style state]}]
  (let [path (when (some? cue-key) (shows/cue-path cue-key))
        cue (when path (get-in state path))
        i (u/index-where zone-pattern-item? (:zone-patterns cue))]
    (cond
      (nil? cue) {:state state}
      (nil? style) {:state (update-in state path without-zone-patterns)}
      (not (style? style)) {:state state}
      i {:state (assoc-in state (conj path :zone-patterns i :params :style) style)}
      :else {:state (update-in state (conj path :zone-patterns) zone-patterns/with-stage-effect
                               (chains/ensure-item-fields (zone-patterns/preset-instance style :cue)))})))

(defn- reroute-item? [item] (= :reroute (:effect-id item)))

(defn- handle-add-cue-reroute
  [{:keys [cue-key state]}]
  (let [path (when (some? cue-key) (shows/cue-path cue-key))
        cue (when path (get-in state path))]
    (cond
      (nil? cue) {:state state}
      (some reroute-item? (:zone-patterns cue)) {:dispatch (reroute-window cue-key)}
      :else {:state (update-in state (conj path :zone-patterns) zone-patterns/with-stage-effect
                               (chains/ensure-item-fields (zone-patterns/reroute-instance)))
             :dispatch (reroute-window cue-key)})))

(defn- handle-remove-cue-reroute
  [{:keys [cue-key state]}]
  (let [path (when (some? cue-key) (shows/cue-path cue-key))]
    (if (and path (some reroute-item? (get-in state (conj path :zone-patterns))))
      {:state (update-in state path (fn [cue]
                                      (let [others (u/removev reroute-item? (:zone-patterns cue))]
                                        (if (seq others) (assoc cue :zone-patterns others) (dissoc cue :zone-patterns)))))}
      {:state state})))

(defn- handle-new-cell
  [{:keys [col row style state]}]
  (if (and (some? col) (some? row)
           (not (:has-content? (chains/stored-effect-content (get-in state [:chains :effect-chains [col row] :items]))))
           (or (style? style) (= :reroute style)))
    (let [fx (chains/ensure-item-fields (if (= :reroute style)
                                          (zone-patterns/reroute-instance)
                                          (zone-patterns/preset-instance style :cell)))]
      {:state (-> state
                  (assoc-in [:chains :effect-chains [col row]] {:active? false :items [fx]})
                  (assoc-in [:effects :selected-cell] [col row]))
       :dispatch {:event/type :effect-chain/open-editor :col col :row row}})
    {:state state}))

(defn- pad? [pad] (some #{pad} zone-patterns/pad-ids))

(defn- handle-pointer
  [{:keys [pad fx/event state]}]
  (cond
    (not= :press (vibes/pointer-action event)) {:state state}
    (= :step pad) {:dispatch {:event/type :pattern-pads/step :src :pad}}
    :else {:dispatch {:event/type :pattern-pads/press :pad pad
                      :bar? (boolean (and (instance? MouseEvent event) (.isShiftDown ^MouseEvent event)))
                      :src :pad}}))

(defn- handle-press
  [{:keys [pad bar? input-time state]}]
  (if (pad? pad)
    {:show-clock/read {:on-read {:event/type :pattern-pads/schedule :pad pad :bar? (boolean bar?) :input-time input-time}}}
    {:state state}))

(defn- handle-schedule
  [{:keys [pad bar? input-time clock state]}]
  (if (pad? pad)
    {:state (zone-patterns/schedule-style state (zone-patterns/pad-style pad)
                                          (or (boolean bar?) (true? (get-in state [:config :pattern-pads pad :bar?])))
                                          (assoc clock :input-time input-time))}
    {:state state}))

(defn- handle-step
  [{:keys [state]}]
  {:state (if (get-in state [:vibe-runtime :blackout?])
            state
            (update-in state [:playback :pulses :zone-step :id] (fnil inc 0)))})

(defn- handle-set-pad-bar
  [{:keys [pad bar? state]}]
  (if (pad? pad)
    {:state (if bar?
              (assoc-in state [:config :pattern-pads pad :bar?] true)
              (update-in state [:config :pattern-pads] dissoc pad))}
    {:state state}))

(defn- pad-binding?
  [pad action]
  (if (= :step pad)
    (= :zone-step (:type action))
    (and (= :pattern-pad (:type action)) (= pad (:target action)))))

(defn- handle-clear-control
  [{:keys [pad state]}]
  {:state (update-in state [:config :input :trigger-map]
                     (fnil u/remove-vals {}) #(pad-binding? pad %))})

(defn handle
  "Dispatch :zone-patterns/* and :pattern-pads/* events."
  [{:keys [event/type] :as event}]
  (case type
    :zone-patterns/set-cue-pattern (handle-set-cue-pattern event)
    :zone-patterns/new-cell (handle-new-cell event)
    :zone-patterns/add-cue-reroute (handle-add-cue-reroute event)
    :zone-patterns/remove-cue-reroute (handle-remove-cue-reroute event)
    :pattern-pads/pointer (handle-pointer event)
    :pattern-pads/press (handle-press event)
    :pattern-pads/schedule (handle-schedule event)
    :pattern-pads/step (handle-step event)
    :pattern-pads/set-pad-bar (handle-set-pad-bar event)
    :pattern-pads/clear-control (handle-clear-control event)
    {}))
