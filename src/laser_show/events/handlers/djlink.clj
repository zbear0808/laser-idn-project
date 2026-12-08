(ns laser-show.events.handlers.djlink
  "The CDJ network (Pro DJ Link) connection's events (rekordbox plan R4).

   [:config :djlink] {:enabled? :latency-ms} are prefs (RK-11): saved, not
   undoable. [:backend :djlink] is the session's view of the connection,
   plain data that comes back as events from its owner
   (laser-show.input.djlink) or from the simulated decks
   (laser-show.input.djlink-sim).

   Each connection has a :session id, made here when it starts
   (:djlink/set-enabled, :djlink/sync) and stored at
   [:backend :djlink :session]; the owner stamps its :djlink/status and
   :djlink/decks with it. Turning the connection off forgets the id, so
   what its owner still sends after that changes nothing ({}), and so does
   an earlier connection's. The simulated decks have a session of their
   own (:djlink/simulate); while they run the real connection stays off,
   whatever the switch says, and comes back when they stop.

   :djlink/decks gives each deck whose track changed its show (deck-show)
   and picks the deck that drives the lasers (decks/driving, the deck rule,
   Q-1 A). When the library's track identities change instead (an import,
   an edit, a delete, undo, New, Open), the timeline middleware
   (events.handlers.timeline/wrap-normalize-timelines) finds every loaded
   deck's show again (rematch-decks)."
  (:require [laser-show.animation.cue-timing :as cue-timing]
            [laser-show.djlink.decks :as decks]
            [laser-show.events.helpers :as h]
            [laser-show.rekordbox.match :as match]))

(def ^:private path [:backend :djlink])

(def ^:private offline
  {:state :offline :error nil :warning nil :player-number nil :devices []
   :decks {} :driving nil :mixer? false :session nil :simulated? false})

(def latency-range
  "The latency setting's range, in ms."
  [-500 500])

(defn deck-show
  "The key of the show for track (a deck's loaded track identity,
   decks/track-identity), or nil: the show the rekordbox matcher
   (rekordbox.match/match-track) finds :matched among the show library
   ([:chains :shows], by id), the same matcher the import uses. A
   suggestion (same name, different length) or a tie is no show: the
   lasers never guess."
  [state track]
  (when track
    (let [{:keys [status show-id]} (match/match-track (get-in state [:chains :shows]) track)]
      (when (= :matched status) show-id))))

(defn- with-shows
  [state old-decks new-decks]
  (into (sorted-map)
        (map (fn [[n {:keys [track] :as deck}]]
               (let [old (get old-decks n)]
                 [n (assoc deck :show-id (cond
                                           (nil? track) nil
                                           (= track (:track old)) (:show-id old)
                                           :else (deck-show state track)))])))
        new-decks))

(defn identities-changed?
  "Could a deck's show (deck-show) differ between the show libraries old
   and new ({id show})? Only a show's :show/track decides a :matched
   result (rekordbox.match: a name alone is only ever suggested), so: a
   show added or removed, or one whose :show/track changed. identical?
   first, so an edit of a show's clips costs a pointer check per show."
  [old new]
  (and (not (identical? old new))
       (or (not= (count old) (count new))
           (boolean (some (fn [[id show]]
                            (let [o (get old id ::none)]
                              (or (identical? o ::none)
                                  (let [a (:show/track show) b (:show/track o)]
                                    (and (not (identical? a b)) (not= a b))))))
                          new)))))

(defn rematch-decks
  "state with each loaded deck's show found again (deck-show) in its
   library and the driving deck picked again (decks/driving), when the
   library's identities changed since old-shows (identities-changed?): a
   show given the loaded track's identity (an import, an edit) is found
   while the deck has it, and a deleted show or one that lost its track
   stops driving. Otherwise state as it is. At most six decks; no matching
   unless the identities changed."
  [state old-shows]
  (let [ds (get-in state (conj path :decks))]
    (if (or (empty? ds) (not (identities-changed? old-shows (get-in state [:chains :shows]))))
      state
      (let [ds' (into (sorted-map)
                      (map (fn [[n deck]] [n (assoc deck :show-id (deck-show state (:track deck)))]))
                      ds)]
        (if (= ds ds')
          state
          (update-in state path assoc
                     :decks ds'
                     :driving (decks/driving ds' (boolean (get-in state (conj path :mixer?))))))))))

(defn- current?
  [state {:keys [session]}]
  (and (some? session) (= session (get-in state (conj path :session)))))

(defn- sync-connection
  [state]
  (let [{:keys [session simulated?]} (get-in state path)
        on? (boolean (get-in state [:config :djlink :enabled?]))]
    (cond
      simulated? {:state state}

      (and on? (nil? session))
      (let [id (random-uuid)]
        {:state (update-in state path merge offline {:state :starting :session id})
         :djlink/start {:session id}})

      (and (not on?) (some? session))
      {:state (update-in state path merge offline)
       :djlink/stop {:session session}}

      :else {:state state})))

(defn- handle-set-enabled
  [{:keys [state enabled?] :as event}]
  (sync-connection (assoc-in state [:config :djlink :enabled?]
                             (boolean (h/first-some enabled? (:fx/event event))))))

(defn- handle-sync
  [{:keys [state]}]
  (sync-connection state))

(defn- handle-set-latency
  [{:keys [state ms] :as event}]
  (let [[lo hi] latency-range]
    (if-let [v (cue-timing/finite (h/first-some ms (:fx/event event)))]
      {:state (assoc-in state [:config :djlink :latency-ms] (int (Math/clamp (long v) (long lo) (long hi))))}
      {})))

(defn- handle-simulate
  [{:keys [state simulated? session]}]
  (let [{old :session was? :simulated?} (get-in state path)]
    (cond
      simulated?
      (cond-> {:state (update-in state path merge offline {:state :online :simulated? true :session session})}
        (and old (not was?)) (assoc :djlink/stop {:session old}))

      was?
      (sync-connection (update-in state path merge offline))

      :else {})))

(defn- handle-status
  [{:keys [state error] :as event}]
  (if-not (current? state event)
    {}
    (let [old (get-in state path)
          new (cond-> (merge old (select-keys event [:error :warning :player-number :devices]))
                (contains? event :connection) (assoc :state (:connection event)))
          new (cond-> new
                (#{:offline :error} (:state new)) (assoc :decks {} :driving nil))
          state (assoc-in state path new)]
      (if (and error (not= error (:error old)))
        (h/show-notice state error :error)
        {:state state}))))

(defn- handle-decks
  [{:keys [state mixer?] :as event}]
  (if-not (current? state event)
    {}
    (let [old (get-in state (conj path :decks))
          ds (with-shows state old (:decks event))]
      {:state (update-in state path assoc
                         :decks ds
                         :mixer? (boolean mixer?)
                         :driving (decks/driving ds (boolean mixer?)))})))

(defn handle
  "Dispatch the :djlink/* events."
  [{:keys [event/type] :as event}]
  (case type
    :djlink/set-enabled (handle-set-enabled event)
    :djlink/sync (handle-sync event)
    :djlink/set-latency (handle-set-latency event)
    :djlink/simulate (handle-simulate event)
    :djlink/status (handle-status event)
    :djlink/decks (handle-decks event)
    {}))
