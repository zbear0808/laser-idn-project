(ns laser-show.triggers.bindings
  "Which action an input event plays: for a press, its key's binding in the
   trigger map now; for a release, what that key's press played, its
   activation, whatever the key is bound to by then. Pure: views ask bound?
   whether a key is claimed, and events/handlers/triggers.clj plays the
   action."
  (:refer-clojure :exclude [bound?])
  (:require [laser-show.input.events :as input-events]))

(defn lookup-key
  "The key a press's activation is kept under and its binding learned as:
   {:source :device :channel :note} for a MIDI note (:device, its input's name),
   {:source :id} for a trigger; nil for any other event."
  [event]
  (cond
    (or (input-events/note-on? event)
        (input-events/note-off? event))
    (cond-> {:source (:source event) :channel (:channel event) :note (:note event)}
      (:device event) (assoc :device (:device event)))

    (or (input-events/trigger? event)
        (input-events/trigger-release? event))
    {:source (:source event) :id (:id event)}

    :else nil))

(defn configured-action
  "What input-event's key is bound to now: its trigger-map entry."
  [state input-event]
  (when-let [key (lookup-key input-event)]
    (get-in state [:config :input :trigger-map key])))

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

(defn while-held?
  "Does action play a cue, an effect cell or a show only while its key is
   held?"
  [{:keys [type behavior]}]
  (and (= :momentary behavior) (contains? #{:trigger-cue :trigger-effect :toggle-show} type)))

(def cue-role?
  "The vibe roles whose key plays cues while it is down."
  #{:hit :accent :flash})

(defn cue-role-key?
  "Does action play HIT, ACCENT or FLASH?"
  [{:keys [type role]}]
  (and (= :vibe type) (contains? cue-role? role)))

(defn hold
  "action as its press at t (ms) keeps it: a while-held? cue's or show's and a cue-role-key?'s with :at t,
   which names the press to the hold limit (vibes.watchdog), and a cue's with :run, the run it starts. An effect
   cell has no limit: ending one that dims makes more light."
  [{:keys [type] :as action} t]
  (cond-> action
    (or (cue-role-key? action) (and (while-held? action) (not= :trigger-effect type))) (assoc :at t)
    (and (while-held? action) (= :trigger-cue type)) (assoc :run (random-uuid))))

(defn- resolve-action
  [state input-event]
  (if (released? input-event)
    (some->> (lookup-key input-event) (activation state))
    (configured-action state input-event)))

(defn bound?
  "Does this router event resolve to an action? A release belongs to the
   action of the matching press, even if its binding has since changed."
  [state input-event]
  (boolean (resolve-action state input-event)))
