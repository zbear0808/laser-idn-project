(ns laser-show.triggers.holds
  "Who holds a playing cue or show: the While-held keys and grid pads whose activation names the run that plays, and HIT,
   ACCENT and FLASH while they are down and their voice plays it. A key or a role that starts the cue again passes
   the new run on to the keys there were, and a key to the role there was, so the cue plays until the last lets go.
   A role takes the cue from another role, whose release then ends nothing; a click's run is no hold's. Pure."
  (:require [laser-show.triggers.bindings :as bindings]))

(defn run-of
  "The run the cue or show at playback key k plays, or nil."
  [state k]
  (get-in state [:playback :active-cues k :run]))

(defn- key-on?
  [k run {:keys [type target] :as action}]
  (and (contains? #{:trigger-cue :toggle-show} type) (= k target) (= run (:run action))))

(defn- voices-on
  [state k run]
  (let [{:keys [held voices]} (:vibe-runtime state)]
    (filter #(and (contains? held %) (= [k run] ((juxt :cell :run) (get voices %))))
            bindings/cue-role?)))

(defn key-holds?
  "Does a While-held key or pad hold the cue or show that plays at k?"
  [state k]
  (let [run (run-of state k)]
    (boolean (and run (some #(key-on? k run %) (vals (get-in state [:trigger-runtime :activations])))))))

(defn held?
  "Does a While-held key or pad, or a vibe role, hold the cue or show that plays at k?"
  [state k]
  (or (key-holds? state k)
      (boolean (when-let [run (run-of state k)] (seq (voices-on state k run))))))

(defn pass-to-keys
  "state with the keys and pads that held k's run was holding the run it plays
   now."
  [state k was]
  (let [run (run-of state k)
        activations (get-in state [:trigger-runtime :activations])]
    (if (and was run (not= was run) (some #(key-on? k was %) (vals activations)))
      (assoc-in state [:trigger-runtime :activations]
                (update-vals activations #(cond-> % (key-on? k was %) (assoc :run run))))
      state)))

(defn pass-on
  "pass-to-keys, and to the vibe roles that held was."
  [state k was]
  (let [run (run-of state k)]
    (if (and was run)
      (reduce #(assoc-in %1 [:vibe-runtime :voices %2 :run] run)
              (pass-to-keys state k was)
              (voices-on state k was))
      state)))
