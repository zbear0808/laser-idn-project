(ns laser-show.events.handlers.dev
  "Tooling events, pure: :dev/flush (flush!'s marker), :dev/write-state
   (write-state!'s write by :dev/swap-state, no :state so no middleware sees
   it), and :dev/reloaded for a style reload (:styles) or a code reload (:app).")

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
    {}))
