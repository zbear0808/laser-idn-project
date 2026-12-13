(ns laser-show.test-support.vibe-starter
  "The state the vibe tests start from."
  (:require [laser-show.state.domains :as domains]
            [laser-show.test-support.starter :as starter]
            [laser-show.vibes.library :as library]))

(defn state
  "An initial app state with the starter cues and vibes, at the default
   120 BPM. Each call makes fresh UUIDs."
  []
  (-> (domains/build-initial-state)
      (starter/apply-starter-cue-chains)
      (starter/apply-starter-vibes)))

(defn learned-all
  "state with a MIDI note learned for each vibe role, from note 36 up, in
   library/roles' order."
  [state]
  (assoc-in state [:config :input :trigger-map]
            (into {} (map-indexed (fn [i role] [{:source :midi :channel 0 :note (+ 36 i)} {:type :vibe :role role}])
                                  library/roles))))
