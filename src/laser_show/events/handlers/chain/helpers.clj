(ns laser-show.events.handlers.chain.helpers
  "Helper functions for chain operations. Where each domain's chain lives
   is laser-show.animation.chain-paths.
   
   Contains:
   - A chain event's handler, run only while its owner is there (for-owner)
   - Where an effect instance is now (resolve-effect-instance-path), and an
     owner's effects (owner-effects-path)
   - The pipeline step that finds an edit's effect by its instance
     (wrap-effect-instance-target)
   
   This module has NO dependencies on other chain sub-modules to avoid cycles."
  (:require [clojure.tools.logging :as log]
            [laser-show.animation.chain-paths :as chain-paths]
            [laser-show.animation.chains :as chains]))

(defn- missing-owner?
  [state domain entity-key]
  (and (= :projector-effects domain)
       (not (contains? (:projectors state) entity-key))))

(defn for-owner
  "(handler event), or {} when the owner of the event's :domain and
   :entity-key is gone: a :projector-effects chain (calibration) whose
   projector isn't in state. A write to it would make a chain for no
   projector, an orphan in the rig (reactivity plan 14, follow-ups B11, N7),
   so a late :chain/*, :keyframe/* or :modulator/* event for it does nothing.
   Any other domain's chain is its cell's or cue's own, made by its first
   write."
  [handler {:keys [event/type domain entity-key state] :as event}]
  (if (missing-owner? state domain entity-key)
    (do (log/debug "Ignoring" type "for a projector that is gone:" entity-key)
        {})
    (handler event)))

(def ^:private direct-domains
  #{:effect-chains :cue-zone-patterns :projector-effects})

(def ^:private owned-domains
  #{:cue-chains :timeline-items :timeline-tracks})

(defn resolve-effect-instance-path
  "Where the effect an event names by its instance is in state now: its
   path under (chain-config domain entity-key)'s :items-path, or nil. The
   address has :domain, :entity-key and :effect-instance-id (the effect's
   :id), and in :cue-chains, :timeline-items and :timeline-tracks
   :owner-id too (the cue item's, clip's, track's or folder's :id): the
   owner is found in the chain, then the effect among the owner's
   :effects, groups searched at both levels (chains/find-path-by-id).
   Never the place the effect had, the selection or another cell: nil for
   an unsupported domain, a missing key, or an effect (or owner) that
   isn't there now.
   
   Example:
   (resolve-effect-instance-path state {:domain :cue-chains :entity-key [0 0]
                                        :owner-id p :effect-instance-id a})
   => [1 :effects 1]"
  [state {:keys [domain entity-key effect-instance-id owner-id]}]
  (when (and (or (contains? direct-domains domain) (contains? owned-domains domain))
             (some? entity-key)
             (some? effect-instance-id))
    (let [items (get-in state (:items-path (chain-paths/chain-config domain entity-key)))]
      (when (sequential? items)
        (if (contains? direct-domains domain)
          (chains/find-path-by-id (vec items) effect-instance-id)
          (when (some? owner-id)
            (when-let [owner-path (chains/find-path-by-id (vec items) owner-id)]
              (let [effects (:effects (get-in (vec items) owner-path))]
                (when (sequential? effects)
                  (when-let [effect-path (chains/find-path-by-id (vec effects) effect-instance-id)]
                    (into (conj owner-path :effects) effect-path)))))))))))

(defn owner-effects-path
  "Where the effects of the owner an address names are in app state now:
   the path to the :effects of {:domain :entity-key :owner-id}, a cue item
   or group (:cue-chains), a clip (:timeline-items), or a track or folder
   (:timeline-tracks), found by its id (chains/find-path-by-id, groups
   searched). nil for another domain, a missing key, or an owner that isn't
   there now. The cue chain editor's item effects list names its item this
   way (follow-up N14).
   
   Example:
   (owner-effects-path state {:domain :cue-chains :entity-key [0 0] :owner-id p})
   => [:chains :cue-chains [0 0] :items 1 :effects]"
  [state {:keys [domain entity-key owner-id]}]
  (when (and (contains? owned-domains domain) (some? entity-key) (some? owner-id))
    (let [items-path (:items-path (chain-paths/chain-config domain entity-key))
          items (get-in state items-path)]
      (when (sequential? items)
        (when-let [owner-path (chains/find-path-by-id (vec items) owner-id)]
          (-> items-path (into owner-path) (conj :effects)))))))

(def ^:private instance-namespaces
  #{"chain" "keyframe"})

(defn wrap-effect-instance-target
  "Pipeline step just outside the show lock (events/core.clj). A :chain/*
   or :keyframe/* event that names its effect by its instance
   (:effect-instance-id, and :owner-id for an effect a cue item, a clip or
   a track owns: the effect parameter editor's) goes on with :effect-path
   where that effect is now (resolve-effect-instance-path), so the lock
   classifies the effect itself and its handler edits it, wherever a
   reorder, an insert or a delete queued ahead of it moved it. Once it is
   gone, the event does nothing ({}). An event that names no instance goes
   through as it is (follow-up N14)."
  [handler]
  (fn [{:keys [event/type effect-instance-id state] :as event}]
    (if (and (some? effect-instance-id)
             (keyword? type)
             (contains? instance-namespaces (namespace type)))
      (if-let [path (resolve-effect-instance-path state event)]
        (handler (assoc event :effect-path path))
        {})
      (handler event))))
