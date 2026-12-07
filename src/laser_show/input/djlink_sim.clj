(ns laser-show.input.djlink-sim
  "Simulated CDJs, for development and tests without hardware (rekordbox
   plan R4, RK-15). Each simulated deck writes the same !positions entries
   (input.djlink/put-position!) and its changes go out as the same
   :djlink/status and :djlink/decks events (input.djlink/changes) as the
   real listeners', with whatever capabilities it is given, so the Settings
   table, the deck rule and (in R5) the show follow can be tried at home.

   While it runs, [:backend :djlink :simulated?] is true and the real
   connection stays off: starting it refuses while beat-link runs
   (input.djlink/set-simulated! throws), and the real owner refuses a
   :start until stop!. Events go through events/dispatch! unless start!
   is given another :dispatch; each change is sent at once (no coalescer).

   From the REPL (dev/user.clj):

     (sim/add-deck! 1 {:track {:title \"Strobe\" :artist \"deadmau5\" :duration-ms 637000}
                       :bpm 128.0})
     (sim/add-deck! 2 {:model \"CDJ-2000NXS2\" :caps {:precise? false :metadata? true :beats? true}})
     (sim/play! 1) (sim/set-master! 1) (sim/set-pitch! 1 1.06) (sim/seek! 1 60000)
     (sim/stop!)"
  (:require [laser-show.common.timing :as timing]
            [laser-show.djlink.decks :as decks]
            [laser-show.events.core :as events]
            [laser-show.input.djlink :as djlink]))


(def default-caps
  "A CDJ-3000's: exact positions, metadata, beats."
  {:precise? true :metadata? true :beats? true})

(defonce ^{:private true
           :doc "The simulation while it runs: {:session :dispatch :snapshot (as
   input.djlink's) :sent (what was sent last) :caps {player caps}
   :tracks {player n}}, or nil."}
  !sim
  (atom nil))

(defonce ^:private lock (Object.))

(defn- now-ms [] (System/currentTimeMillis))

(defn running?
  "Do simulated decks run?"
  []
  (some? @!sim))

(defn- send!
  "Send what changed since the last send, as the real coalescer would."
  []
  (let [{:keys [session dispatch snapshot sent]} @!sim
        [evs now] (djlink/changes sent snapshot (djlink/positions))]
    (swap! !sim assoc :sent now)
    (doseq [e evs]
      (dispatch (assoc e :session session)))))

(defn start!
  "Start simulating (once; add-deck! does it for you): the real connection
   must be off. opts :dispatch (default events/dispatch!), :mixer? (a
   simulated DJM: on air counts). nil."
  ([] (start! {}))
  ([{:keys [dispatch mixer?] :or {dispatch events/dispatch!}}]
   (locking lock
     (when-not @!sim
       (djlink/set-simulated! true)
       (djlink/reset-positions!)
       (let [session (random-uuid)]
         (reset! !sim {:session session
                       :dispatch dispatch
                       :snapshot (cond-> decks/empty-snapshot mixer? decks/step-mixer)
                       :sent nil
                       :caps {}
                       :tracks {}})
         (dispatch {:event/type :djlink/simulate :simulated? true :session session})
         (send!))))
   nil))

(defn stop!
  "Stop simulating: the decks go, and the real connection comes back if
   its switch is on. nil."
  []
  (locking lock
    (when-let [{:keys [dispatch]} @!sim]
      (reset! !sim nil)
      (djlink/reset-positions!)
      (djlink/set-simulated! false)
      (dispatch {:event/type :djlink/simulate :simulated? false})))
  nil)

(defn- change!
  "Run (f snapshot) under the lock, the simulation running, then send what
   changed. Throws when no simulation runs."
  [f]
  (locking lock
    (when-not @!sim
      (throw (ex-info "No simulated decks: add-deck! first" {})))
    (swap! !sim update :snapshot f)
    (send!))
  nil)

(defn- restatus
  "snapshot with player's status changed by (f status), now."
  [snapshot player f]
  (decks/step-status snapshot (f (get-in snapshot [:players player :status])) (now-ms)))

(defn- move!
  "player's position entry, read at now and changed by (f entry): from
   there on it moves as f leaves it."
  [player f]
  (when-let [entry (get (djlink/positions) player)]
    (let [now (timing/nanotime)]
      (djlink/put-position! player (f (assoc entry :ms (decks/position-at entry now) :at-ns now))))))

(defn- with-track
  "snapshot with track loaded on player (caps say what it gives), paused
   at 0 ms."
  [snapshot player {:keys [title signature] :as track} bpm caps n]
  (let [metadata (when (and title (:metadata? caps))
                   (cond-> (select-keys track [:title :artist :duration-ms])
                     bpm (assoc :bpm (double bpm))))]
    (-> snapshot
        (restatus player #(assoc % :loaded? (some? track) :playing? false :source [player "SIM" n]))
        (decks/step-metadata player metadata)
        (decks/step-signature player (when metadata signature)))))

(defn- place!
  "player's position entry at 0 ms, paused, if its caps give positions
   (none without beats or precise packets, as TimeFinder gives none)."
  [player {:keys [precise? beats?]} loaded?]
  (if (and loaded? (or precise? beats?))
    (djlink/put-position! player {:ms 0 :at-ns (timing/nanotime) :pitch 1.0 :playing? false :reverse? false
                                  :precise? (boolean precise?)})
    (djlink/remove-position! player)))

(defn add-deck!
  "Add (or replace) simulated deck player, starting the simulation if it
   doesn't run. opts:
   - :model, its device name (default \"CDJ-3000\"; never branched on)
   - :caps {:precise? :metadata? :beats?} (default-caps): what it sends
   - :track {:title :artist :duration-ms :signature}, loaded (nil: empty)
   - :bpm, the track's tempo
   - :on-air?, :master?
   nil."
  [player {:keys [model caps track bpm on-air? master?] :or {model "CDJ-3000"}}]
  (start!)
  (let [caps (merge {:precise? false :metadata? false :beats? false} (or caps default-caps))]
    (locking lock
      (swap! !sim #(-> % (assoc-in [:caps player] caps) (update-in [:tracks player] (fnil inc 0))))
      (place! player caps (some? track))
      (change! (fn [snapshot]
                 (cond-> (-> snapshot
                             (decks/step-device-lost player)
                             (decks/step-device-found {:number player :name model})
                             (decks/step-status {:player player :model model :loaded? false :source nil
                                                 :playing? false :on-air? (boolean on-air?) :master? (boolean master?)}
                                                (now-ms))
                             (with-track player track bpm caps (get-in @!sim [:tracks player])))
                   (:beats? caps) (decks/step-beat player)
                   (:precise? caps) (decks/step-precise player)))))))

(defn remove-deck!
  "The player goes off the network. nil."
  [player]
  (djlink/remove-position! player)
  (change! #(decks/step-device-lost % player)))

(defn- caps-of [player]
  (get-in @!sim [:caps player] default-caps))

(defn load-track!
  "Load track ({:title :artist :duration-ms :signature}, nil to eject) on
   player, with bpm: paused at 0 ms. nil."
  ([player track] (load-track! player track nil))
  ([player track bpm]
   (locking lock
     (swap! !sim update-in [:tracks player] (fnil inc 0))
     (place! player (caps-of player) (some? track))
     (change! #(with-track % player track bpm (caps-of player) (get-in @!sim [:tracks player]))))))

(defn play!
  "player plays from where it is. nil."
  [player]
  (move! player #(assoc % :playing? true))
  (change! #(restatus % player (fn [s] (assoc s :playing? true)))))

(defn pause!
  "player pauses where it is. nil."
  [player]
  (move! player #(assoc % :playing? false))
  (change! #(restatus % player (fn [s] (assoc s :playing? false)))))

(defn seek!
  "player jumps to ms (a hot cue, a needle jump). nil."
  [player ms]
  (move! player #(assoc % :ms (double ms)))
  nil)

(defn set-pitch!
  "player's pitch, as a multiplier (1.06 is +6 %). nil."
  [player pitch]
  (move! player #(assoc % :pitch (double pitch)))
  nil)

(defn set-reverse!
  "player plays backwards (true) or forwards. nil."
  [player reverse?]
  (move! player #(assoc % :reverse? (boolean reverse?)))
  nil)

(defn set-master!
  "player becomes the tempo master (nil: none is). nil."
  [player]
  (change! (fn [snapshot]
             (reduce (fn [s p] (restatus s p #(assoc % :master? (= p player))))
                     snapshot
                     (keys (:players snapshot))))))

(defn set-on-air!
  "player's channel on air (a simulated DJM's word). nil."
  [player on-air?]
  (change! #(restatus % player (fn [s] (assoc s :on-air? (boolean on-air?))))))

(defn set-mixer!
  "A simulated DJM on the network (on air counts) or not. nil."
  [on?]
  (change! #(assoc % :mixer? (boolean on?))))

(defn decks
  "The simulated decks now, as the app gets them: {player deck}."
  []
  (some-> @!sim :snapshot (decks/decks (djlink/positions))))
