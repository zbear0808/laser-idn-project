(ns laser-show.events.handlers.vibes
  "Vibe mode's events: the five roles (from trigger bindings with their
   :input-time, and Perform's pads, strip, menus and focus), played by
   vibes.engine on [:vibe-runtime]; the Vibes tab's edits, each one undo step
   that what plays follows (engine/reconcile); its selection and Learn all; the
   faders; and :vibe/set-show-lock."
  (:require [laser-show.animation.chains :as chains]
            [laser-show.backend.dark-latch :as dark-latch]
            [laser-show.common.util :as u]
            [laser-show.events.handlers.input :as input-handlers]
            [laser-show.events.handlers.timing :as timing-handlers]
            [laser-show.common.timing :as timing]
            [laser-show.state.extractors :as ex]
            [laser-show.vibes.engine :as engine]
            [laser-show.vibes.faders :as faders]
            [laser-show.vibes.library :as library]
            [laser-show.vibes.reactions :as reactions])
  (:import [javafx.scene.input MouseButton MouseEvent TouchEvent]))

(defn pointer-action
  "What a pad's raw JavaFX event does: :press, :release or nil. A touch
   counts by its own point's events (synthesized mouse events left out); a
   mouse by its primary button only (the secondary, or a Ctrl-click, is the menu)."
  [e]
  (condp instance? e
    MouseEvent (let [^MouseEvent e e]
                 (when (and (not (.isSynthesized e)) (= MouseButton/PRIMARY (.getButton e)))
                   (condp = (.getEventType e)
                     MouseEvent/MOUSE_PRESSED (when-not (.isPopupTrigger e) :press)
                     MouseEvent/MOUSE_RELEASED :release
                     nil)))
    TouchEvent (condp = (.getEventType ^TouchEvent e)
                 TouchEvent/TOUCH_PRESSED :press
                 TouchEvent/TOUCH_RELEASED :release
                 nil)
    nil))

(defn- pad-holds?
  [state role]
  (if-let [held (get-in state [:vibe-runtime :held role])]
    (= :pad (:src held))
    (= :pad (get-in state [:playback :pulses role :src]))))

(defn- handle-pointer
  [{:keys [state role] e :fx/event :as event}]
  (case (pointer-action e)
    :press {:dispatch {:event/type :vibe/press :role role :src :pad}}
    :release (if (pad-holds? state role)
               {:dispatch (dark-latch/carry-stamp {:event/type :vibe/release :role role :src :pad} event)}
               {})
    {}))

(defn- release
  [state event]
  (let [result (engine/release state event)]
    (cond-> result
      (and (true? (get-in state [:vibe-runtime :blackout?]))
           (false? (get-in result [:state :vibe-runtime :blackout?])))
      (assoc :output/release-dark-latch {:gen (:dark-latch/gen event)}))))

(defn- handle-window-focus
  [{focused? :fx/event}]
  (if (= false focused?)
    {:dispatch {:event/type :vibe/release-all :only :pad}}
    {}))

(defn- handle-clear-control
  [{:keys [state role slot] :as event}]
  (if slot
    (let [m (get-in state [:config :input :macro-map])
          kept (u/remove-vals m #(= slot %))]
      {:state (cond-> state (not= (count m) (count kept)) (assoc-in [:config :input :macro-map] kept))})
    (let [was (get-in state [:config :input :trigger-map])]
      {:state (-> state
                  (assoc-in [:config :input :trigger-map]
                            ((fnil u/remove-vals {}) was #(library/binds-role? % role)))
                  (engine/release-unbound was (timing/current-time-ms event)))})))

(defn- handle-set-show-lock
  [{:keys [state locked?]}]
  {:state (cond-> (assoc-in state [:ui :show-lock?] (boolean locked?))
            (not locked?) (assoc-in [:ui :show-lock-notice] nil))})

(defn- handle-add-morph
  [{:keys [state vibe kind] :as event}]
  {:state (engine/reconcile (faders/add-morph state vibe kind) (get-in state [:config :vibes]) (timing/current-time-ms event))})

(defn- edit
  [{:keys [state] :as event} f & args]
  (let [was (get-in state [:config :vibes])
        vibes (apply f was args)]
    (if (= was vibes)
      state
      (engine/reconcile (assoc-in state [:config :vibes] vibes) was (timing/current-time-ms event)))))

(defn- handle-add
  [{:keys [state] :as event} f & args]
  (let [state' (apply edit event f args)
        new-id (first (remove (set (get-in state [:config :vibes :order])) (get-in state' [:config :vibes :order])))]
    {:state (cond-> state' new-id (assoc-in [:ui :vibes :selected] new-id))}))

(defn- handle-remove
  [{:keys [state vibe] :as event}]
  (let [order (vec (get-in state [:config :vibes :order]))
        i (u/index-where #(= vibe %) order)
        state' (edit event library/remove-vibe vibe)]
    {:state (cond-> state'
              (and i (= vibe (library/edited-id state)))
              (assoc-in [:ui :vibes :selected] (or (get order (inc i)) (get order (dec i)))))}))

(defn- event-cell
  [{:keys [cell col row]}]
  (or cell (when (and col row) [col row])))

(defn- occupied?
  [state grid cell]
  (let [items (get-in state [:chains grid cell :items])]
    (if (= :effect-chains grid)
      (:has-content? (chains/stored-effect-content items))
      (boolean (seq items)))))

(defn- handle-toggle
  [{:keys [state vibe slot] :as event} f grid]
  (let [cell (event-cell event)]
    {:state (if (or (library/in-slot? (get-in state [:config :vibes]) vibe slot cell)
                    (occupied? state grid cell))
              (edit event f vibe slot cell)
              state)}))

(defn- handle-edit [event f & args]
  {:state (apply edit event f args)})

(defn- handle-add-reaction
  [{:keys [state vibe kind] :as event}]
  (let [was (get-in state [:config :vibes])
        state' (reactions/add-to-vibe state vibe kind (library/audience-groups state))]
    {:state (if (= was (get-in state' [:config :vibes]))
              state
              (engine/reconcile state' was (timing/current-time-ms event)))}))

(defn- handle-select-for-edit [{:keys [state vibe]}]
  {:state (cond-> state (library/vibe state vibe) (assoc-in [:ui :vibes :selected] vibe))})

(defn- handle-set-slot [{:keys [state slot]}]
  {:state (cond-> state (some #{slot} library/slots) (assoc-in [:ui :vibes :slot] slot))})

(defn- handle-learn-all
  [event]
  (input-handlers/start event {:owner :learn-all :capture :press
                               :target-action {:type :vibe :role (first library/roles)}
                               :wizard {:queue (vec library/roles) :done []}}))

(def ^:private look-roles
  #{:flash :vibe})

(defn- touch-look
  [touch? event result]
  (if (and touch? (:state result))
    (update result :state timing-handlers/counted-request :look-touch (or (:input-time event) (timing/current-time-ms event)))
    result))

(defn handle
  "Dispatch vibe events to the engine.
   
   Accepts events with :event/type in the :vibe/* namespace."
  [{:keys [event/type state vibe] :as event}]
  (case type
    :vibe/press (touch-look (and (contains? look-roles (:role event))
                                 (not (get-in state [:vibe-runtime :blackout?])))
                            event
                            (engine/press state event))
    :vibe/release (release state event)
    :vibe/select (touch-look true event (engine/select state event))
    :vibe/release-all (engine/release-all state event)
    :vibe/blackout-on (engine/blackout-on state event)

    :vibe/arm (engine/arm state event)
    :vibe/advance (engine/advance state event)
    :vibe/set-auto (engine/set-auto state event)

    :vibe/set-show-lock (handle-set-show-lock event)

    :vibe/pointer (handle-pointer event)
    :vibe/window-focus (handle-window-focus event)
    :vibe/clear-control (handle-clear-control event)
    :vibe/add-master {:state (faders/add-master state)}
    :vibe/add-morph (handle-add-morph event)

    :vibe/add (handle-add event library/add-vibe)
    :vibe/duplicate (handle-add event library/duplicate-vibe vibe)
    :vibe/make-from-rows (handle-add event library/make-from-rows
                                     (get-in state [:chains :cue-chains]) (ex/grid-size state))
    :vibe/remove (handle-remove event)
    :vibe/move (handle-edit event library/move-vibe vibe (:to event))
    :vibe/rename (handle-edit event library/rename-vibe vibe (:name event))
    :vibe/set-color (handle-edit event library/set-color vibe (:color event))
    :vibe/set-energy (handle-edit event library/set-energy vibe (:energy event))
    :vibe/toggle-cell (handle-toggle event library/toggle-cell :cue-chains)
    :vibe/toggle-fx (handle-toggle event library/toggle-fx :effect-chains)
    :vibe/set-option (handle-edit event library/set-role-option vibe (:role event) (:key event) (:value event))
    :vibe/select-for-edit (handle-select-for-edit event)
    :vibe/set-slot (handle-set-slot event)
    :vibe/learn-all (handle-learn-all event)
    :vibe/wizard-cancel (input-handlers/cancel event)

    :vibe/add-reaction (handle-add-reaction event)
    
    {}))
