(ns laser-show.input.learn-attempt
  "The learn attempt as plain data (reactivity plan 24): what waits to be
   learned ([:ui :input-learn :active]), what it binds, and whether
   Settings can identify a source now. Pure reads, for views and
   subscriptions as well as handlers/input.clj, which writes the attempt;
   laser-show.input.learn runs its listener."
  (:require [laser-show.input.status :as status]
            [laser-show.state.grid :as grid]))

(def ^:private binding-owners
  #{:binding :trigger-editor :learn-all})

(defn active-learn
  "The learn attempt waiting for an input, or nil."
  [state]
  (get-in state [:ui :input-learn :active]))

(defn binds?
  "Does attempt bind a control into the show (not Settings' identify)?"
  [attempt]
  (contains? binding-owners (:owner attempt)))

(defn learn-target
  "What a learn is for: the target action's :type and :target (a cell),
   :role (a vibe role) or :slot (a fader). The binding it learns is the
   whole action, its :behavior included."
  [target-action]
  (select-keys target-action [:type :target :role :slot]))

(defn binding-attempt
  "The attempt waiting to bind a control, as a view shows and cancels it:
   {:target (learn-target) :learn-id :document-id}, or nil."
  [state]
  (let [attempt (active-learn state)]
    (when (binds? attempt)
      {:target (learn-target (:target-action attempt))
       :learn-id (:learn-id attempt)
       :document-id (:document-id attempt)})))

(defn source-available?
  "Can Settings identify an input of source (:midi, :osc) now, by the
   status the device worker reports (reactivity plan 25): MIDI on with an
   input connected, OSC on with its server listening?"
  [state source]
  (case source
    :midi (let [m (get-in state (status/midi-path))]
            (and (status/midi-enabled? m) (boolean (seq (:connected-devices m)))))
    :osc (let [o (get-in state (status/osc-path))]
           (and (true? (:enabled? o)) (true? (:server-running? o))))
    false))

(defn identify-id
  "The :learn-id of Settings' identify of source while it waits, or nil."
  [state source]
  (let [attempt (active-learn state)]
    (when (and (= :settings (:owner attempt)) (= source (:source attempt)))
      (:learn-id attempt))))

(def ^:private action-grid
  {:trigger-cue :cues :trigger-effect :effects})

(defn cell-target
  "{:type action-type :target} for the cell at [col row] (:trigger-cue or
   :trigger-effect): its key, or the slot while it is empty, which a learn's
   start resolves to a key (resolved-target)."
  [state action-type col row]
  {:type action-type
   :target (or (grid/key-at state (action-grid action-type) [col row]) [col row])})

(defn resolved-target
  "[state target-action] with a cell target that is a slot given the key of
   the cell there, an empty one placed for it when there is none."
  [state {:keys [type target] :as target-action}]
  (if-let [grid (and (grid/slot? target) (action-grid type))]
    (let [[state k] (grid/ensure-at state grid target)]
      [state (assoc target-action :target k)])
    [state target-action]))

(defn editor-cell
  "The cell the trigger editor is open on, as a target (cell-target), or
   nil."
  [state]
  (let [{:keys [open? col row cell-mode]} (get-in state [:ui :dialogs :trigger-editor])]
    (when (and open? (some? col) (some? row))
      (cell-target state (if (= :effects cell-mode) :trigger-effect :trigger-cue) col row))))

(defn cell-behavior
  "The behaviour the trigger editor shows for cell target: the waiting
   learn's, else the cell's first binding's, else the editor's choice;
   :momentary or :follow (anything but :momentary follows)."
  [state target]
  (let [attempt (active-learn state)
        pending (when (and (binds? attempt) (= target (learn-target (:target-action attempt))))
                  (:target-action attempt))
        bound (some (fn [[_ action]] (when (= target (learn-target action)) action))
                    (get-in state [:config :input :trigger-map]))
        behavior (cond
                   pending (:behavior pending)
                   bound (:behavior bound)
                   :else (get-in state [:ui :dialogs :trigger-editor :behavior]))]
    (if (= :momentary behavior) :momentary :follow)))
