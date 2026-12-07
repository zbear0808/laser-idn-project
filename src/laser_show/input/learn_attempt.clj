(ns laser-show.input.learn-attempt
  "The learn attempt as plain data (reactivity plan 24): what waits to be
   learned ([:ui :input-learn :active]), what it binds, and whether
   Settings can identify a source now. Pure reads, for views and
   subscriptions as well as handlers/input.clj, which writes the attempt;
   laser-show.input.learn runs its listener."
  (:require [laser-show.input.status :as status]))

(def ^:private binding-owners
  "The owners of an attempt that binds a control into the show."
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

(defn learning-target
  "The target of the attempt waiting to bind a control (learn-target), or
   nil."
  [state]
  (let [attempt (active-learn state)]
    (when (binds? attempt)
      (learn-target (:target-action attempt)))))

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

(defn editor-cell
  "The cell the trigger editor is open on, as a target ({:type
   :trigger-cue|:trigger-effect :target [col row]}), or nil."
  [state]
  (let [{:keys [open? col row cell-mode]} (get-in state [:ui :dialogs :trigger-editor])]
    (when (and open? (some? col) (some? row))
      {:type (if (= :effects cell-mode) :trigger-effect :trigger-cue) :target [col row]})))

(defn cell-behavior
  "The behaviour the trigger editor shows for the cell target, which a
   learn it starts binds with: the one of the learn waiting for that cell
   (the last choice made while it waits), else the one of the cell's first
   binding, else the editor's choice. :momentary or :follow: a
   :retrigger, :toggle, :quantized-decay or :one-shot binding from an older
   project follows the cue's mode, so it is :follow."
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
