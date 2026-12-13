(ns laser-show.animation.chain-paths
  "Where each chain domain keeps its items in app state, and its editor's UI
   state. Pure."
  (:require [laser-show.timeline.shows :as shows]))

(defn chain-config
  "The chain configuration of any domain: where its items, the map that
   holds them and its editor's UI state live.
   
   Usage:
   (chain-config :effect-chains [col row])
   (chain-config :cue-chains [col row])
   (chain-config :projector-effects projector-id)
   
   Parameters:
   - domain: One of :effect-chains, :cue-chains, :projector-effects, the
     timeline editor's :timeline-items (a timeline cue's clips) and
     :timeline-tracks (its tracks and folders, for track effects), or
     :cue-zone-patterns (a cue's zone patterns, zones plan Z5: the pattern
     window edits them as a chain)
   - entity-key: The key within the domain ([col row] or projector-id). For
     the domains inside a cue (:timeline-items, :timeline-tracks,
     :cue-zone-patterns) it is a playback key, a grid cell's [col row] or a
     show's [:show id], resolved by shows/cue-path
   
   Returns: {:items-path :metadata-path :ui-path :domain :entity-key}"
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
   timeline domain's (:timeline-items, :timeline-tracks) at a show's
   playback key; nil for a grid cell's timeline cue and every other
   domain. Only an edit in a show overrides its automation (C-4.3)."
  [domain entity-key]
  (when (#{:timeline-items :timeline-tracks} domain)
    (shows/key-show-id entity-key)))

(defn zone-pattern-items-path
  "The one vector a step grid looks its zone pattern up in (zones plan Z6),
   where chain-config keeps it: a cue's :zone-patterns for
   :cue-zone-patterns (a grid cell's [col row] or a show's [:show id]), an
   effects cell's :items for :effect-chains. nil for any other domain, or an
   entity-key of another shape."
  [domain entity-key]
  (when (and (contains? #{:cue-zone-patterns :effect-chains} domain)
             (or (and (vector? entity-key)
                      (= 2 (count entity-key))
                      (every? nat-int? entity-key))
                 (and (= :cue-zone-patterns domain)
                      (shows/play-key? entity-key))))
    (:items-path (chain-config domain entity-key))))
