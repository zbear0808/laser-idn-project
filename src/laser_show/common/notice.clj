(ns laser-show.common.notice
  "The notice at the left of the status bar, [:ui :notice] (state.domains):
   how long it stays, how a handler sets one and how a middleware adds to
   one. Pure, so any layer may require it.")

(def notice-ms
  "How long a notice stays at the left of the status bar, unless clicked away."
  6000)

(defn show-notice
  "{:state :dispatch-later}: text at [:ui :notice] at level (:error
   :warning :info) with its own id, and the timer that clears that id after
   notice-ms."
  [state text level]
  (let [id (random-uuid)]
    {:state (assoc-in state [:ui :notice] {:id id :text text :level level})
     :dispatch-later {:event {:event/type :ui/clear-notice :id id}
                      :delay-ms notice-ms}}))

(def blackout-hint
  "The one sentence that says how the light comes back while BLACKOUT is on:
   the notice of a refused Play or a tap on BLACKOUT."
  "BLACKOUT is on. Hold BLACKOUT for 1 s to bring the light back.")

(def ^:private level-rank {:info 0 :warning 1 :error 2})

(defn merge-notice
  "effects with a notice added by a middleware: a notice the handler set in
   this event (id differs from before's) joins it, at the more severe level;
   else it replaces the one on screen. A fresh id and clear timer either way."
  [effects before text level]
  (let [state (:state effects)
        prior (get-in state [:ui :notice])
        fresh? (and (some? (:id prior)) (not= (:id prior) (get-in before [:ui :notice :id])))
        id (random-uuid)
        notice (if fresh?
                 {:id id
                  :text (str (:text prior) " " text)
                  :level (if (> (level-rank level 0) (level-rank (:level prior) 0)) level (:level prior))}
                 {:id id :text text :level level})
        later (let [v (:dispatch-later effects)] (cond (nil? v) [] (map? v) [v] :else (vec v)))
        prior-clear {:event/type :ui/clear-notice :id (:id prior)}
        later (conj (if fresh? (filterv #(not= prior-clear (:event %)) later) later)
                    {:event {:event/type :ui/clear-notice :id id} :delay-ms notice-ms})]
    (assoc effects
           :state (assoc-in state [:ui :notice] notice)
           :dispatch-later (if (= 1 (count later)) (first later) later))))
