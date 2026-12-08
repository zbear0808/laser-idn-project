(ns laser-show.test-support.vibe-starter
  "The state the vibe tests start from."
  (:require [laser-show.state.domains :as domains]
            [laser-show.test-support.starter :as starter]))

(defn state
  "An initial app state with the starter cues and vibes, at the default
   120 BPM. Each call makes fresh UUIDs."
  []
  (-> (domains/build-initial-state)
      (starter/apply-starter-cue-chains)
      (starter/apply-starter-vibes)))
