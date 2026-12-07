(ns laser-show.triggers.bindings
  "Which action an input event plays: for a press, its key's binding now (an
   enabled trigger definition first, then the trigger map); for a release,
   what that key's press played, its activation, whatever the key is bound
   to by then. Pure: views ask bound? whether a key is claimed, and
   events/handlers/triggers.clj plays the action."
  (:refer-clojure :exclude [bound?])
  (:require [laser-show.input.events :as input-events]
            [laser-show.triggers.matcher :as matcher]))

(defn lookup-key
  "The key a press's activation is kept under: {:source :channel :note}
   for a MIDI note, {:source :id} for a trigger; nil for any other event."
  [event]
  (cond
    (or (input-events/note-on? event)
        (input-events/note-off? event))
    {:source (:source event) :channel (:channel event) :note (:note event)}

    (or (input-events/trigger? event)
        (input-events/trigger-release? event))
    {:source (:source event) :id (:id event)}

    :else nil))

(defn- legacy-action [state event]
  (when-let [key (lookup-key event)]
    (get-in state [:config :input :trigger-map key])))

(defn- definition-action [state event]
  (some (fn [[id definition]]
          (when (and (not (false? (:enabled? definition)))
                     (matcher/matches? event (or (:match definition)
                                                 (:input definition))))
            (assoc (:action definition)
                   :trigger-id id
                   :behavior (:behavior definition))))
        (get-in state [:triggers :definitions] {})))

(defn configured-action
  "What input-event's key is bound to now: an enabled trigger definition
   it matches, else its trigger-map entry."
  [state input-event]
  (or (definition-action state input-event)
      (legacy-action state input-event)))

(defn pressed?
  "Is input-event a press: a note on or a trigger?"
  [input-event]
  (or (input-events/note-on? input-event)
      (input-events/trigger? input-event)))

(defn released?
  "Is input-event a release: a note off or a trigger release?"
  [input-event]
  (or (input-events/note-off? input-event)
      (input-events/trigger-release? input-event)))

(defn activation
  "What the press of key played, until its release: its activation."
  [state key]
  (get-in state [:trigger-runtime :activations key]))

(defn- resolve-action
  "The action an input event plays: a press, the key's binding now; a
   release, what the key's press played (its activation), whatever the key
   is bound to now. A learn can send a release without ever having fired a
   press: then, as for a press that played nothing or was retired, there is
   nothing to let go, even if the key now has a binding."
  [state input-event]
  (if (released? input-event)
    (some->> (lookup-key input-event) (activation state))
    (configured-action state input-event)))

(defn bound?
  "Does this router event resolve to an action? A release belongs to the
   action of the matching press, even if its binding has since changed."
  [state input-event]
  (boolean (resolve-action state input-event)))
