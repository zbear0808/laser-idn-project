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
  (:require [laser-show.djlink.decks :as decks]
            [laser-show.events.helpers :as h]
            [laser-show.rekordbox.match :as match]))


(def ^:private path [:backend :djlink])

(def ^:private offline
  "The connection's keys when it is off ([:backend :djlink] defaults,
   state/domains.clj)."
  {:state :offline :error nil :warning nil :player-number nil :devices []
   :decks {} :driving nil :mixer? false :session nil :simulated? false})

(def latency-range
  "The latency setting's range, in ms."
  [-500 500])


;; The show for a deck's track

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
  "new-decks, each with its :show-id: kept from old-decks while its track
   is the same, else found again (deck-show); none without a track."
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


;; Turning the connection on and off

(defn- current?
  "Is event from the connection that runs now (its :session)?"
  [state {:keys [session]}]
  (and (some? session) (= session (get-in state (conj path :session)))))

(defn- sync-connection
  "Effects that bring the real connection in line with the switch
   ([:config :djlink :enabled?]): start it (a new session, :starting) when
   it is on and nothing runs, stop it when it is off and one runs. While the
   simulated decks run, nothing."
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
  "Settings' switch (:enabled?, or the check box's :fx/event): the pref,
   then the connection in line with it."
  [{:keys [state enabled?] :as event}]
  (sync-connection (assoc-in state [:config :djlink :enabled?]
                             (boolean (h/first-some enabled? (:fx/event event))))))

(defn- handle-sync
  "The connection in line with the switch: at start-up (app/start!), and
   after New or Open replaced [:config]."
  [{:keys [state]}]
  (sync-connection state))

(defn- handle-set-latency
  "The latency setting (:ms, or the spinner's :fx/event), in ms within
   latency-range; anything else changes nothing."
  [{:keys [state ms] :as event}]
  (let [v (h/first-some ms (:fx/event event))
        [lo hi] latency-range]
    (if (number? v)
      {:state (assoc-in state [:config :djlink :latency-ms] (int (Math/clamp (long v) (long lo) (long hi))))}
      {})))

(defn- handle-simulate
  "The simulated decks start (:simulated? true, with their :session) or
   stop. Starting stops a real connection; stopping brings the real one
   back if the switch is on."
  [{:keys [state simulated? session]}]
  (let [{old :session was? :simulated?} (get-in state path)]
    (cond
      simulated?
      (cond-> {:state (update-in state path merge offline {:state :online :simulated? true :session session})}
        (and old (not was?)) (assoc :djlink/stop {:session old}))

      was?
      (sync-connection (update-in state path merge offline))

      :else {})))


;; What the connection reports

(defn- handle-status
  "The connection's state (:connection :offline|:online|:error, stored as
   :state; the event can't carry :state, the app state's key), :error,
   :warning, :player-number or its :devices, whichever the event has.
   Offline or failed, it has no decks. A new error is a notice too."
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
  "The decks the connection sees now (:decks {player deck}, :mixer?):
   each with its show (with-shows), and the driving deck (decks/driving)."
  [{:keys [state mixer?] :as event}]
  (if-not (current? state event)
    {}
    (let [old (get-in state (conj path :decks))
          ds (with-shows state old (:decks event))]
      {:state (update-in state path assoc
                         :decks ds
                         :mixer? (boolean mixer?)
                         :driving (decks/driving ds (boolean mixer?)))})))


;; Public API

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
