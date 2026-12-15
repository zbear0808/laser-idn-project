(ns laser-show.animation.chain-paths
  "Where each chain domain keeps its items in app state, and its editor's UI
   state. Pure."
  (:require [laser-show.timeline.shows :as shows]))

(defn chain-config
  "{:items-path :metadata-path :ui-path :domain :entity-key} of domain's chain
   at entity-key: :effect-chains, :cue-chains, :projector-effects, or inside a
   cue (:timeline-items, :timeline-tracks, :cue-zone-patterns, by playback key)."
  [domain entity-key]
  (let [base-path (case domain
                    (:timeline-items :timeline-tracks :cue-zone-patterns) (shows/cue-path entity-key)
                    [:chains domain entity-key])]
    {:items-path (conj base-path (case domain
                                   :timeline-tracks :tracks
                                   :cue-zone-patterns :zone-patterns
                                   :items))
     :metadata-path base-path
     :ui-path (case domain
                :effect-chains [:ui :dialogs :effect-chain-editor]
                :cue-chains [:ui :dialogs :cue-chain-editor]
                :projector-effects [:ui :projector-effect-ui-state entity-key]
                :timeline-items [:ui :dialogs :timeline-cue-editor :effect-ui :items]
                :timeline-tracks [:ui :dialogs :timeline-cue-editor :effect-ui :tracks]
                :cue-zone-patterns [:ui :dialogs :zone-pattern-editor])
     :domain domain
     :entity-key entity-key}))

(defn show-of-edit
  "The id of the show an edit of domain's chain at entity-key is in: a
   timeline domain at a show's playback key; nil otherwise. Only an edit in
   a show overrides its automation (C-4.3)."
  [domain entity-key]
  (when (#{:timeline-items :timeline-tracks} domain)
    (shows/key-show-id entity-key)))
