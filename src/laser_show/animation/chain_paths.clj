(ns laser-show.animation.chain-paths
  "Where each chain domain keeps its items in app state, and its editor's UI
   state. Pure."
  (:require [laser-show.state.grid :as grid]
            [laser-show.timeline.shows :as shows]))

(defn chain-config
  "{:items-path :metadata-path :ui-path :domain :entity-key} of domain's chain at
   entity-key: an effect cell's slot, a cue's id, a projector, or inside a cue
   by playback key (:timeline-items, :timeline-tracks, :cue-zone-patterns)."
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

(defn zone-pattern-items-path
  "The vector a step grid looks its zone pattern up in: a cue's
   :zone-patterns for :cue-zone-patterns, an effects cell's :items for
   :effect-chains; nil for any other domain or entity-key shape."
  [domain entity-key]
  (when (or (and (= :effect-chains domain)
                 (vector? entity-key)
                 (= 2 (count entity-key))
                 (every? nat-int? entity-key))
            (and (= :cue-zone-patterns domain)
                 (or (grid/cue-key? entity-key) (shows/play-key? entity-key))))
    (:items-path (chain-config domain entity-key))))
