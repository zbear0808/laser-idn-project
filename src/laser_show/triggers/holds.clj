(ns laser-show.triggers.holds
  "Who holds a playing cue or show: every While-held key and grid pad on it that is down, whatever run plays, and
   HIT, ACCENT and FLASH while they are down and their voice plays it. So it plays until the last lets go. A key's
   :run is the run its hold limit may end: a start by a key or a role, and a release that leaves the key down
   (hand-over), give it the new one; a click's or a hand Play's start doesn't. A role takes the cue from another
   role, whose release then ends nothing. Pure."
  (:require [laser-show.triggers.bindings :as bindings]))

(defn run-of
  "The run the cue or show at playback key k plays, or nil."
  [state k]
  (get-in state [:playback :active-cues k :run]))

(defn- key-on?
  [k {:keys [target] :as action}]
  (and (bindings/while-held? action) (= k target)))

(defn- names-run?
  [k run action]
  (and (key-on? k action) (= run (:run action))))

(defn- key-actions
  [state]
  (vals (get-in state [:trigger-runtime :activations])))

(defn- voices-on
  [state k run]
  (let [{:keys [held voices]} (:vibe-runtime state)]
    (filter #(and (contains? held %) (= [k run] ((juxt :cell :run) (get voices %))))
            bindings/cue-role?)))

(defn key-holds?
  "Is a While-held key or pad down on the cue or show that plays at k, whatever started it?"
  [state k]
  (boolean (and (run-of state k) (some #(key-on? k %) (key-actions state)))))

(defn key-holds-run?
  "Does a While-held key or pad hold the very run that plays at k: no click or hand Play started it since?"
  [state k]
  (let [run (run-of state k)]
    (boolean (and run (some #(names-run? k run %) (key-actions state))))))

(defn held?
  "Does a While-held key or pad, or a vibe role, hold the cue or show that plays at k?"
  [state k]
  (or (key-holds? state k)
      (boolean (when-let [run (run-of state k)] (seq (voices-on state k run))))))

(defn- give-run
  [state k on?]
  (let [run (run-of state k)
        stale? #(and (on? %) (not= run (:run %)))]
    (cond-> state
      (and run (some stale? (key-actions state)))
      (update-in [:trigger-runtime :activations] update-vals #(cond-> % (stale? %) (assoc :run run))))))

(defn pass-to-keys
  "state with the keys and pads that held k's run was holding the run it plays
   now."
  [state k was]
  (cond-> state
    was (give-run k #(names-run? k was %))))

(defn hand-over
  "state as the release of a hold on k leaves it while others are down: the keys and pads hold the run it plays, so
   the limit of the last ends it if its release is lost."
  [state k]
  (give-run state k #(key-on? k %)))

(defn pass-on
  "pass-to-keys, and to the vibe roles that held was."
  [state k was]
  (let [run (run-of state k)]
    (if (and was run)
      (reduce #(assoc-in %1 [:vibe-runtime :voices %2 :run] run)
              (pass-to-keys state k was)
              (voices-on state k was))
      state)))
