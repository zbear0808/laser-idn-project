(ns laser-show.events.handlers.chain.helpers
  "Chain event helpers with no other chain sub-module dependency: a handler
   run only while its owner is there (for-owner), where an effect instance or
   an owner's effects are now, and the pipeline steps that find an edit's
   effect by its instance and make it on several clips' effects. Where each
   chain lives: animation.chain-paths."
  (:require [clojure.tools.logging :as log]
            [laser-show.animation.chain-paths :as chain-paths]
            [laser-show.animation.chains :as chains]))

(defn- missing-owner?
  [state domain entity-key]
  (and (= :projector-effects domain)
       (not (contains? (:projectors state) entity-key))))

(defn for-owner
  "(handler event), or {} once the projector of a :projector-effects chain is
   gone, so a late event makes no orphan chain. Of a gone cue or effect cell,
   :chain/set-items makes none (chain.core)."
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

(defn owner-effects-path
  "The path to the :effects of the owner {:domain :entity-key :owner-id}
   names (a cue item or group, a clip, a track or folder) found by id now; nil
   for another domain or an owner that is gone."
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
  "Pipeline step just outside the show lock: a :chain/* or :keyframe/* event
   naming its effect by instance goes on with :effect-path where it is now, so
   the lock judges that effect; {} once it is gone."
  [handler]
  (fn [{:keys [event/type effect-instance-id state] :as event}]
    (if (and (some? effect-instance-id)
             (keyword? type)
             (contains? instance-namespaces (namespace type)))
      (if-let [path (resolve-effect-instance-path state event)]
        (handler (assoc event :effect-path path))
        {})
      (handler event))))

(defn- with-result
  [result {:keys [state] :history/keys [recording]}]
  (cond-> result
    (some? state) (assoc :state state)
    (some? recording) (update :history/recording #(if % (update % :moves into (:moves recording)) recording))))

(defn wrap-shared-effect
  "Pipeline step just outside wrap-effect-instance-target: an event with
   :shared-with ({:owner-id :effect-instance-id} each) is handled for its own
   effect, then for each of those on the state so far, as one event."
  [handler]
  (fn [{:keys [shared-with] :as event}]
    (reduce (fn [result address]
              (with-result result
                (handler (cond-> (merge event address)
                           (some? (:state result)) (assoc :state (:state result))))))
            (handler event)
            shared-with)))
