(ns laser-show.events.handlers.dev
  "Tooling events, pure: :dev/flush (flush!'s marker), :dev/write-state
   (write-state!'s write by :dev/swap-state, no :state so no middleware sees
   it), :dev/reloaded for a style reload (:styles) or a code reload (:app), and
   :dev/reload-finished, whose notice says what a code reload did: one that asks for a restart
   stays until it is clicked."
  (:require [clojure.string :as str]
            [laser-show.common.notice :as notice]))

(defn- reload-notice
  [state {:keys [success? reloaded-count restart-for error]}]
  (cond
    (seq restart-for)
    (select-keys (notice/show-notice state (str "Restart needed: can't hot reload "
                                                (str/join ", " (map #(str/replace (str %) "laser-show." "") restart-for)))
                                     :warning)
                 [:state])

    (not success?)
    (notice/show-notice state (str "Code reload failed: " error) :error)

    (zero? (long reloaded-count))
    (notice/show-notice state "No code changes to reload" :info)

    :else
    (notice/show-notice state (str "Code reloaded (" reloaded-count (if (= 1 reloaded-count) " namespace)" " namespaces)")) :info)))

(defn handle
  "Route a :dev/* event to its effects; {} for any other."
  [{:keys [event/type] :as event}]
  (case type
    :dev/flush {:dev/deliver (:promise event)}
    :dev/write-state {:dev/swap-state (select-keys event [:f :args])}
    :dev/reloaded (case (:kind event)
                    :styles {:state (update-in (:state event) [:styles :reload-trigger] (fnil inc 0))}
                    :app {:state (assoc-in (:state event) [:ui :last-reload-timestamp] (:time event))}
                    {})
    :dev/reload-finished (reload-notice (:state event) (:result event))
    {}))
