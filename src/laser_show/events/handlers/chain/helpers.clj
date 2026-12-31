(ns laser-show.events.handlers.chain.helpers
  "Chain event helpers with no other chain sub-module dependency: a handler
   run only while its owner is there (for-owner), where an effect instance or
   a list's items are now, and the pipeline step that finds an edit's
   effect by its instance. Where each chain lives: animation.chain-paths."
  (:require [clojure.tools.logging :as log]
            [laser-show.animation.chain-paths :as chain-paths]
            [laser-show.animation.chains :as chains]))

(defn- missing-owner?
  [state domain entity-key]
  (and (= :projector-effects domain)
       (not (contains? (:projectors state) entity-key))))

(defn for-owner
  "(handler event), or {} once the projector of a :projector-effects chain is
   gone, so a late event makes no orphan chain."
  [handler {:keys [event/type domain entity-key state] :as event}]
  (if (missing-owner? state domain entity-key)
    (do (log/debug "Ignoring" type "for a projector that is gone:" entity-key)
        {})
    (handler event)))

(def ^:private direct-domains
  #{:effect-chains :cue-reroutes :projector-effects})

(def ^:private owned-domains
  #{:cue-chains :timeline-items :timeline-tracks})

(defn resolve-effect-instance-path
  "The path under the chain's :items-path of the effect an address names
   ({:domain :entity-key :effect-instance-id}, with :owner-id for an owned
   one) where it is now, groups searched; nil once it, or its owner, is gone."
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

(def ^:private list-domains
  #{:cue-chains :effect-chains :projector-effects :timeline-tracks})

(defn- there?
  [state domain {:keys [metadata-path entity-key]}]
  (if (= :projector-effects domain)
    (contains? (:projectors state) entity-key)
    (and (some? metadata-path) (some? (get-in state metadata-path)))))

(defn list-items-path
  "Where the items are of the list {:domain :entity-key} names (a show's tracks by its play
   key), or with :owner-id that item's :effects, found by id now. nil once any of them is
   gone, and for a domain with no list; a laser with no calibration yet has one."
  [state {:keys [domain entity-key owner-id] :as address}]
  (when (contains? list-domains domain)
    (let [{:keys [items-path] :as config} (chain-paths/chain-config domain entity-key)]
      (when (there? state domain config)
        (if (contains? address :owner-id)
          (when (and (contains? owned-domains domain) (some? owner-id))
            (when-let [owner-path (chains/find-path-by-id (vec (get-in state items-path)) owner-id)]
              (-> items-path (into owner-path) (conj :effects))))
          items-path)))))

(def ^:private instance-namespaces
  #{"chain" "keyframe" "modulator"})

(defn wrap-effect-instance-target
  "Pipeline step just outside the show lock: a :chain/*, :keyframe/* or
   :modulator/* event naming its effect by instance goes on with :effect-path
   where it is now, so the lock judges that effect; {} once it is gone."
  [handler]
  (fn [{:keys [event/type effect-instance-id state] :as event}]
    (if (and (some? effect-instance-id)
             (keyword? type)
             (contains? instance-namespaces (namespace type)))
      (if-let [path (resolve-effect-instance-path state event)]
        (handler (assoc event :effect-path path))
        {})
      (handler event))))
