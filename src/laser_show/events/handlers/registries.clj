(ns laser-show.events.handlers.registries
  ":registries/published {:effects :modulators}: the registries' descriptors
   at [:backend :registries], at start and after a code reload. Pure; never
   saved or undone.")

(defn- handle-published
  [{:keys [effects modulators state]}]
  {:state (update-in state [:backend :registries] assoc
                     :effects effects
                     :modulators modulators)})

(defn handle
  "Dispatch :registries/* events to their handlers."
  [{:keys [event/type] :as event}]
  (case type
    :registries/published (handle-published event)
    {}))
