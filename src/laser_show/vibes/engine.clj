(ns laser-show.vibes.engine
  "Vibe mode's five buttons on the current vibe (laser-show.vibes.library):
   HIT and ACCENT play the next cue of their pool, FLASH holds the big
   moment, VIBE switches (a tap) or locks (a hold), BLACKOUT kills everything
   until pressed again (plans/2026-11-18-vibe-mode/00-overview.md@f4139d43 §4).

   Pure: press, release, select and release-all take state and the event
   ({:role :input-time :time :src}, {:vibe}, {:only}) and return {:state}
   plus a :dispatch for HIT's tap of the tempo, blackout's transport stop
   and play, and the change a FLASH release makes while armed; reconcile
   brings what plays up to date after an edit of the vibes. The engine keeps
   [:vibe-runtime] (state.domains), starts and
   stops cues through their intents (cue-timing/activate-cue,
   deactivate-cue; the show clock ends a decay) and switches effect cells'
   :active?. Times are the event's own: the input's when it has one, else the
   pipeline's :time.

   Each press records what it started (a voice), and its release undoes
   exactly that, whatever the vibe is by then. A voice is stopped only while
   its cue's intent still names its run, so the engine never stops a cue that
   something else started since. Picks come from shuffle bags seeded by the
   press's time, and run ids from a counter, so the same state and event give
   the same result.

   Every press of HIT, ACCENT and FLASH is also a pulse, held until its
   release, and every vibe change one of :vibe ([:playback :pulses], which
   the show clock stamps for tap reactions, laser-show.animation.pulses),
   whether or not the press plays anything. Nothing pulses during blackout.
   When release-all or release-unbound lets go of a source's holds, a pulse
   goes only if its press was that source's and no other source's hold on
   its role remains (pulse-goes?): while the engine holds a role its pulse
   is held, so the watchdog, which times HIT, ACCENT and FLASH by their
   pulses, times every hold of them.

   With auto-advance on (laser-show.vibes.rotation), the vibe also changes
   by itself: arm and advance follow the show clock's reports, a FLASH
   release while armed advances, and set-auto is the Perform tab's switch.

   A key that sticks is let go of too: release with :reason :watchdog is
   the show clock's report of a role held too long (laser-show.vibes
   .watchdog), and release-unbound lets go of the roles a key holds when the
   trigger map no longer binds that key to them."
  (:require [laser-show.animation.cue-timing :as cue-timing]
            [laser-show.common.util :as u]
            [laser-show.events.helpers :as h]
            [laser-show.routing.zone-maps :as zone-maps]
            [laser-show.state.extractors :as ex]
            [laser-show.timeline.playback :as playback]
            [laser-show.triggers.shuffle-bag :as bag]
            [laser-show.vibes.library :as library]
            [laser-show.vibes.rotation :as rotation]
            [laser-show.vibes.watchdog :as watchdog])
  (:import [java.util UUID]))

(defn- live?
  [state {:keys [cell run]}]
  (and (some? run) (= run (get-in state [:playback :active-cues cell :run]))))

(defn- start
  [state [col row] opts t]
  (let [n (long (get-in state [:vibe-runtime :started] 0))
        run (UUID. (long t) n)]
    [run (-> state
             (assoc-in [:vibe-runtime :started] (inc n))
             (playback/start-cue col row (assoc opts :run run)))]))

(defn- stop-voice
  [state voice]
  (if (and voice (live? state voice))
    (update state :playback cue-timing/deactivate-cue (:cell voice))
    state))

(defn- forget-stale
  [state]
  (reduce-kv (fn [s role voice]
               (cond
                 (or (nil? (:run voice)) (live? s voice)) s
                 (= role :flash) (update-in s [:vibe-runtime :voices :flash] dissoc :cell :run)
                 :else (update-in s [:vibe-runtime :voices] dissoc role)))
             state
             (get-in state [:vibe-runtime :voices])))

(defn- existing-fx [state cells]
  (filterv #(get-in state [:chains :effect-chains %]) (distinct cells)))

(defn- switch-on
  [state cells]
  (let [[state on] (reduce (fn [[s on] cell]
                             (if (get-in s [:chains :effect-chains cell :active?])
                               [s on]
                               [(assoc-in s [:chains :effect-chains cell :active?] true) (conj on cell)]))
                           [state []]
                           (existing-fx state cells))]
    [(zone-maps/resume-cycle state on) on]))

(defn- switch-off [state cells]
  (reduce (fn [s cell]
            (cond-> s
              (get-in s [:chains :effect-chains cell :active?])
              (assoc-in [:chains :effect-chains cell :active?] false)))
          state
          cells))

(defn- problem [state p]
  (assoc-in state [:vibe-runtime :problem] p))

(defn- refusal
  [refused]
  (when-let [cell (first refused)]
    {:why :audience-fx :cell cell}))

(defn- good-press
  [p]
  (when (= :audience-fx (:why p)) p))

(defn- solo-flash? [state]
  (boolean (get-in state [:vibe-runtime :voices :flash :solo?])))

(defn- playable [state vibe cell]
  (when cell
    (first (library/playable-cells state vibe [cell]))))

(defn- pulse-press
  [state role src]
  (update-in state [:playback :pulses role]
             (fn [{:keys [id]}] {:id (inc (or id 0)) :held? true :src src})))

(defn- pulse-release
  [state role]
  (if (get-in state [:playback :pulses role :held?])
    (update-in state [:playback :pulses role] #(-> % (assoc :held? false) (dissoc :src)))
    state))

(defn holds?
  "Does a press from src hold role in state: the engine's hold is src's, or
   role's pulse is held and src's (src pressed it last, and that press
   played nothing)? A key's press is a repeat while its source holds the
   role so (events/handlers/triggers.clj, still-holds?)."
  [state role src]
  (or (= src (get-in state [:vibe-runtime :held role :src]))
      (and (true? (get-in state [:playback :pulses role :held?]))
           (= src (get-in state [:playback :pulses role :src])))))

(defn- pulse-goes?
  [state only role]
  (or (nil? only)
      (and (= only (get-in state [:playback :pulses role :src]))
           (contains? #{nil only} (get-in state [:vibe-runtime :held role :src])))))

(defn- release-pulses
  ([state only] (release-pulses state only nil))
  ([state only roles]
   (reduce (fn [s role] (cond-> s (pulse-goes? s only role) (pulse-release role)))
           state
           (cond->> [:hit :accent :flash] roles (filter roles)))))

(defn- ends-with-the-look? [role {:keys [mode]}]
  (or (= :bed role) (= :sustain mode)))

(defn- release-fx
  [state cells]
  (let [mine (filterv (set cells) (get-in state [:vibe-runtime :fx-on]))
        flash-wants (set (get-in state [:vibe-runtime :voices :flash :fx]))
        kept (filterv flash-wants mine)]
    (-> (switch-off state (remove flash-wants mine))
        (update-in [:vibe-runtime :fx-on] #(u/removev (set mine) %))
        (cond-> (seq kept) (update-in [:vibe-runtime :voices :flash :fx-on] into kept)))))

(defn- take-fx
  [state vibe cells]
  (let [flash-owned (set (get-in state [:vibe-runtime :voices :flash :fx-on]))
        existing (existing-fx state cells)
        wanted (library/playable-fx state vibe existing)
        refused (remove (set wanted) existing)
        taken (filterv flash-owned wanted)
        [state switched] (switch-on state (remove flash-owned wanted))]
    (-> state
        (update-in [:vibe-runtime :fx-on] (fnil into []) (concat taken switched))
        (cond-> (seq taken) (update-in [:vibe-runtime :voices :flash :fx-on] #(u/removev (set taken) %)))
        (cond-> (seq refused) (problem (refusal refused))))))

(defn- leave-look
  [state]
  (let [{:keys [voices duck fx-on]} (:vibe-runtime state)]
    (-> (reduce-kv (fn [s role voice]
                     (if (ends-with-the-look? role voice)
                       (-> (stop-voice s voice) (update-in [:vibe-runtime :voices] dissoc role))
                       s))
                   state
                   (dissoc voices :flash))
        (release-fx fx-on)
        (assoc-in [:vibe-runtime :duck] (into {} (remove #(ends-with-the-look? (key %) (val %))) duck)))))

(defn- start-bed
  [state vibe t]
  (let [cell (playable state vibe (:bed vibe))]
    (cond
      (or (nil? cell) (get-in state [:playback :active-cues cell])) state
      (solo-flash? state) (assoc-in state [:vibe-runtime :duck :bed] {:cell cell})
      :else (let [[run state] (start state cell {} t)]
              (assoc-in state [:vibe-runtime :voices :bed] {:cell cell :run run})))))

(defn- enter-look
  [state vibe t]
  (if (get-in state [:vibe-runtime :blackout?])
    state
    (-> (take-fx state vibe (:fx vibe))
        (start-bed vibe t))))

(defn- restart-rotation
  [vibe-runtime t]
  (cond-> (assoc vibe-runtime :entered-at t)
    (= :armed (:rotation vibe-runtime)) (assoc :rotation :active)))

(defn- switch-to
  [state id t]
  (if (= id (get-in state [:vibe-runtime :current]))
    state
    (-> (leave-look state)
        (update :vibe-runtime #(-> % (assoc :current id :problem nil) (restart-rotation t)))
        (enter-look (library/vibe state id) t))))

(defn- change-vibe
  [state id t]
  (cond-> (switch-to state id t)
    (and (not= id (get-in state [:vibe-runtime :current]))
         (not (get-in state [:vibe-runtime :blackout?])))
    (update-in [:playback :pulses :vibe :id] (fnil inc 0))))

(defn- ensure-current
  [state t]
  (let [id (library/current-id state)]
    (if (and id (not= id (get-in state [:vibe-runtime :current])))
      (switch-to state id t)
      state)))

(defn- pick
  [state vibe-id role pool select t]
  (let [k [vibe-id role]
        bag0 (get-in state [:vibe-runtime :bags k])
        b (if bag0 (bag/sync bag0 pool) (assoc (bag/make pool) :seed (long t) :n 0))
        refill? (empty? (:remaining b))
        [cell b] (bag/next b (if (= :sequence select) identity (bag/seeded (+ (:seed b) (:n b)))))]
    [cell (assoc-in state [:vibe-runtime :bags k] (cond-> b refill? (update :n inc)))]))

(defn- play-next
  [state vibe-id role pool select mode beats t]
  (let [[cell state] (pick state vibe-id role pool select t)
        [run state] (start state cell (if (= :decay mode)
                                        {:decay-beats (double (or beats 1.0)) :hold? true}
                                        {})
                           t)]
    (assoc-in state [:vibe-runtime :voices role] {:cell cell :run run :mode mode})))

(defn- with-tap
  [effects state role t]
  (cond-> effects
    (and (= :hit role)
         (:hit-taps-tempo? (library/settings state))
         (not (ex/link-sync-enabled? state))
         (nil? (get-in state [:recording :session])))
    (assoc :dispatch {:event/type :timing/tap-tempo :input-time t})))

(defn- press-pool
  [state role t src]
  (let [state (ensure-current state t)
        id (library/current-id state)
        vibe (library/vibe state id)
        {:keys [cells select mode beats]} (get vibe role)
        pool (when vibe (library/playable-cells state vibe cells))]
    (cond
      (nil? vibe) (with-tap {:state (problem state {:why :no-vibes})} state role t)
      (empty? pool) (with-tap {:state (problem state {:role role :why :empty-pool})} state role t)
      :else
      (let [mode (or mode :decay)
            state (forget-stale state)
            state (-> (stop-voice state (get-in state [:vibe-runtime :voices role]))
                      (update-in [:vibe-runtime :voices] dissoc role)
                      (update-in [:vibe-runtime :duck] dissoc role))
            state (cond
                    (not (solo-flash? state)) (play-next state id role pool select mode beats t)
                    (= :decay mode) state
                    :else (assoc-in state [:vibe-runtime :duck role] {:mode mode}))]
        (with-tap {:state (update state :vibe-runtime #(-> %
                                                           (assoc-in [:held role] {:at t :src src})
                                                           (update :problem good-press)))}
                  state role t)))))

(defn- release-pool
  [state role t cut?]
  (let [{:keys [at]} (get-in state [:vibe-runtime :held role])
        state (-> (forget-stale state)
                  (update-in [:vibe-runtime :held] dissoc role))
        {:keys [cell mode] :as voice} (get-in state [:vibe-runtime :voices role])
        tap? (and (not cut?) (< (- t at) (:quick-tap-ms (library/settings state))))]
    (cond
      (nil? voice)
      (cond-> state
        (= :gate (get-in state [:vibe-runtime :duck role :mode])) (update-in [:vibe-runtime :duck] dissoc role))

      (= :sustain mode) state

      (and (= :decay mode) tap?)
      (assoc-in state [:playback :active-cues cell :hold?] false)

      :else
      (-> (stop-voice state voice)
          (update-in [:vibe-runtime :voices] dissoc role)))))

(defn- restore-ducked
  [state t]
  (let [id (library/current-id state)
        vibe (library/vibe state id)]
    (reduce-kv (fn [s role {:keys [cell mode]}]
                 (if cell
                   (if (and (nil? (get-in s [:playback :active-cues cell])) (playable s vibe cell))
                     (let [[run s] (start s cell {} t)]
                       (assoc-in s [:vibe-runtime :voices role] (cond-> {:cell cell :run run} mode (assoc :mode mode))))
                     s)
                   (let [{:keys [cells select] :as cfg} (get vibe role)
                         now-mode (or (:mode cfg) :decay)
                         pool (library/playable-cells s vibe cells)]
                     (if (or (empty? pool) (= :decay now-mode))
                       s
                       (play-next s id role pool select now-mode nil t)))))
               (assoc-in state [:vibe-runtime :duck] {})
               (get-in state [:vibe-runtime :duck]))))

(defn- let-go-of-flash
  [state]
  (let [voice (get-in state [:vibe-runtime :voices :flash])]
    (-> (stop-voice state voice)
        (switch-off (:fx-on voice))
        (update-in [:vibe-runtime :voices] dissoc :flash))))

(defn- let-go-of-flash-key
  [state]
  (-> (forget-stale state)
      (let-go-of-flash)
      (update-in [:vibe-runtime :held] dissoc :flash)))

(defn- release-flash
  [state t]
  (restore-ducked (let-go-of-flash-key state) t))

(defn- duck
  [state]
  (reduce (fn [s role]
            (let [voice (get-in s [:vibe-runtime :voices role])]
              (if (and voice (live? s voice))
                (cond-> (-> (stop-voice s voice) (update-in [:vibe-runtime :voices] dissoc role))
                  (not= :decay (:mode voice)) (assoc-in [:vibe-runtime :duck role] (select-keys voice [:cell :mode])))
                s)))
          state
          [:hit :accent :bed]))

(defn- press-flash
  [state t src]
  (let [state (ensure-current state t)
        vibe (library/current-vibe state)
        {:keys [cue fx solo?]} (:flash vibe)
        cell (playable state vibe cue)
        existing (existing-fx state fx)
        fx (library/playable-fx state vibe existing)
        refused (refusal (remove (set fx) existing))]
    (cond
      (nil? vibe) (problem state {:why :no-vibes})
      (and (nil? cell) (empty? fx)) (problem state (or refused {:role :flash :why :empty-pool}))
      :else
      (let [state (cond-> (let-go-of-flash (forget-stale state)) solo? duck)
            [run state] (if cell (start state cell {:hold? true} t) [nil state])
            [state fx-on] (switch-on state fx)]
        (-> state
            (update :vibe-runtime
                    #(-> %
                         (assoc-in [:voices :flash] (cond-> {:fx fx :fx-on fx-on :solo? (boolean solo?)}
                                                      cell (assoc :cell cell :run run)))
                         (assoc-in [:held :flash] {:at t :src src})
                         (update :problem (fn [p] (or refused (good-press p))))))
            (cond-> (not solo?) (restore-ducked t)))))))

(defn- toggle-lock
  [state t]
  (if (= :locked (get-in state [:vibe-runtime :rotation]))
    (update state :vibe-runtime #(-> % (assoc :rotation :active) (restart-rotation t)))
    (assoc-in state [:vibe-runtime :rotation] :locked)))

(defn- release-vibe
  [state t]
  (let [{:keys [at]} (get-in state [:vibe-runtime :held :vibe])
        state (update-in state [:vibe-runtime :held] dissoc :vibe)]
    (if (< (- t at) (:lock-hold-ms (library/settings state)))
      (if-let [id (library/next-id state (library/current-id state))]
        (change-vibe (forget-stale state) id t)
        (problem state {:why :no-vibes}))
      (toggle-lock state t))))

(defn- toggle-blackout
  [state t]
  (if (get-in state [:vibe-runtime :blackout?])
    (let [state (assoc-in state [:vibe-runtime :blackout?] false)
          current (get-in state [:vibe-runtime :current])]
      {:state (cond
                (nil? current) state
                (library/vibe state current) (-> (enter-look state (library/vibe state current) t)
                                                 (update :vibe-runtime restart-rotation t))
                :else (ensure-current state t))
       :dispatch {:event/type :transport/play}})
    (let [{:keys [voices fx-on]} (:vibe-runtime state)]
      {:state (-> (reduce stop-voice state (vals voices))
                  (switch-off (concat fx-on (get-in voices [:flash :fx-on])))
                  (release-pulses nil)
                  (update :vibe-runtime assoc :blackout? true :held {} :voices {} :duck {} :fx-on [])
                  (assoc-in [:playback :playing?] false))
       :dispatch {:event/type :transport/stop :reason :blackout}})))

(defn- event-time [event]
  (or (:input-time event) (h/current-time-ms event)))

(defn press
  "A role's press (:vibe/press). During blackout only BLACKOUT does anything.
   HIT, ACCENT and FLASH pulse, whatever they play, and every HIT press is
   :last-hit-at, where the rotation's phrase gap counts from."
  [state {:keys [role] :as event}]
  (let [t (event-time event)
        src (or (:src event) :input)]
    (cond
      (= :blackout role) (toggle-blackout state t)
      (get-in state [:vibe-runtime :blackout?]) {:state state}
      :else (case role
              (:hit :accent) (update (press-pool state role t src) :state
                                     #(cond-> (pulse-press % role src)
                                        (= :hit role) (assoc-in [:vibe-runtime :last-hit-at] t)))
              :flash {:state (pulse-press (press-flash state t src) :flash src)}
              :vibe {:state (assoc-in state [:vibe-runtime :held :vibe] {:at t :src src})}
              {:state state}))))

(defn- let-go-of-hold
  [state role t]
  (case role
    (:hit :accent) (release-pool state role t true)
    :flash (release-flash state t)
    (update-in state [:vibe-runtime :held] dissoc role)))

(defn- let-go-of-stuck
  [state {:keys [role] :as event}]
  (let [t (event-time event)]
    (if (watchdog/stuck? state event t)
      (-> (pulse-release state role)
          (cond-> (get-in state [:vibe-runtime :held role]) (let-go-of-hold role t))
          (problem {:role role :why :stuck-key}))
      state)))

(defn release
  "A role's release (:vibe/release). One that isn't held changes nothing,
   but for its pulse: a press that played nothing holds that alone. FLASH
   let go of while the rotation is armed and no other key is down goes on to
   the next vibe (:vibe/advance :flash, inline: beyond-vibe's flash mask),
   and what a solo flash stepped aside doesn't start again: it would end with
   the look it belongs to. With :reason :watchdog it is a stuck key's
   (let-go-of-stuck)."
  [state {:keys [role reason] :as event}]
  (if (= :watchdog reason)
    {:state (let-go-of-stuck state event)}
    (let [state (pulse-release state role)]
      (if (get-in state [:vibe-runtime :held role])
        (let [t (event-time event)]
          (case role
            (:hit :accent) {:state (release-pool state role t false)}
            :flash (let [state (let-go-of-flash-key state)]
                     (if (rotation/may-advance? state)
                       {:state state
                        :dispatch {:event/type :vibe/advance :reason :flash :input-time t
                                   :from (get-in state [:vibe-runtime :current])}}
                       {:state (restore-ducked state t)}))
            :vibe {:state (release-vibe state t)}
            {:state state}))
        {:state state}))))

(defn select
  "Make the vibe with id current (:vibe/select). During blackout it becomes
   current and its look waits for blackout to end."
  [state {:keys [vibe] :as event}]
  {:state (if (and (library/vibe state vibe) (not= vibe (get-in state [:vibe-runtime :current])))
            (change-vibe (forget-stale state) vibe (event-time event))
            state)})

(defn release-all
  "Let go of every held role whose :src is only (all with nil), and with
   :roles (a set) only those roles: HIT and ACCENT stop now unless they
   sustain, FLASH lets go, and a held VIBE neither switches nor locks
   (:vibe/release-all; :roles is the trigger runtime's, for the keys of an
   input that can't send their releases any more, events/handlers/
   triggers.clj). A role's pulse goes when its press was only's and no
   other source's hold on the role remains (pulse-goes?)."
  [state {:keys [only roles] :as event}]
  (let [t (event-time event)
        roles-held (sort-by #(= :flash %)
                            (for [[role {:keys [src]}] (get-in state [:vibe-runtime :held])
                                  :when (and (or (nil? only) (= only src))
                                             (or (nil? roles) (contains? roles role)))]
                              role))]
    {:state (reduce #(let-go-of-hold %1 %2 t) (release-pulses state only roles) roles-held)}))

(defn release-unbound
  "state with the input's holds of each role the trigger map lost a binding
   of since was (the trigger map before an edit) let go of now, as
   release-all lets go of them for an input's keys (:only :input, :roles):
   a learn moved the role to another key, or Clear took it. That key keeps
   its activation, so its release still comes as the role's :vibe/release
   (events/handlers/triggers.clj, resolve-action) and ends whatever holds
   the role by then. A pad's hold stays: its release still comes."
  [state was t]
  (let [now (get-in state [:config :input :trigger-map])
        lost? (fn [role]
                (some (fn [[k action]] (and (library/binds-role? action role) (not (library/binds-role? (get now k) role))))
                      was))]
    (:state (release-all state {:only :input :roles (into #{} (filter lost?) library/roles) :time t}))))

(defn arm
  "The show clock's :vibe/arm {:from}: the vibe that plays has had its time,
   so the rotation waits for a phrase gap or a FLASH release (:armed), if
   the rotation still says so (rotation/due) and :from still plays. Again, it
   changes nothing."
  [state {:keys [from] :as event}]
  {:state (if (= {:event/type :vibe/arm :from from} (rotation/due state (event-time event) (ex/bpm state)))
            (assoc-in state [:vibe-runtime :rotation] :armed)
            state)})

(defn advance
  "A change to the next vibe that nobody pressed (:vibe/advance {:reason
   :from}): the show clock's at a phrase gap (:gap), or a FLASH release's
   (:flash), while :from still plays and the rotation still says so
   (rotation/due, rotation/may-advance?), so that of every report sent for
   one armed vibe one takes effect. It pulses :vibe, as a VIBE tap does."
  [state {:keys [reason from] :as event}]
  (let [t (event-time event)
        go? (and (some? from)
                 (= from (get-in state [:vibe-runtime :current]))
                 (case reason
                   :gap (= {:event/type :vibe/advance :reason :gap :from from} (rotation/due state t (ex/bpm state)))
                   :flash (rotation/may-advance? state)
                   false))]
    {:state (if go?
              (change-vibe (forget-stale state) (library/next-id state from) t)
              state)}))

(defn set-auto
  "The Perform tab's AUTO switch (:vibe/set-auto {:auto?}), for the session:
   it overrides the saved :mode until New or Open. Turned on, the vibe's
   time counts from now; turned off, an armed change is called off."
  [state {:keys [auto?] :as event}]
  (let [on? (boolean auto?)
        was (rotation/auto? state)
        state (assoc-in state [:vibe-runtime :auto?] on?)]
    {:state (cond
              (= was on?) state
              (not on?) (update-in state [:vibe-runtime :rotation] #(if (= :armed %) :active %))
              (get-in state [:vibe-runtime :current]) (update state :vibe-runtime restart-rotation (event-time event))
              :else state)}))

(defn- refresh-fx
  [state was vibe]
  (let [before (library/playable-fx state was (existing-fx state (:fx was)))
        after (library/playable-fx state vibe (existing-fx state (:fx vibe)))]
    (-> state
        (release-fx (remove (set after) before))
        (take-fx vibe (remove (set before) after)))))

(defn- refresh-bed
  [state was vibe t]
  (if (= (playable state was (:bed was)) (playable state vibe (:bed vibe)))
    state
    (-> (stop-voice state (get-in state [:vibe-runtime :voices :bed]))
        (update-in [:vibe-runtime :voices] dissoc :bed)
        (update-in [:vibe-runtime :duck] dissoc :bed)
        (start-bed vibe t))))

(defn- refresh-audience
  [state was vibe]
  (reduce (fn [s role]
            (let [{:keys [cell] :as voice} (get-in s [:vibe-runtime :voices role])]
              (if (and cell (playable s was cell) (not (playable s vibe cell)))
                (let [s (stop-voice s voice)]
                  (if (= :flash role)
                    (update-in s [:vibe-runtime :voices :flash] dissoc :cell :run)
                    (update-in s [:vibe-runtime :voices] dissoc role)))
                s)))
          state
          [:hit :accent :flash]))

(defn reconcile
  "state after an edit of the vibes ([:config :vibes] was before it), with
   the look of the vibe that plays following the edit at time t, so the
   lasers show what the editor says: an effect cell its FX set gains
   switches on and one it loses switches off (if the engine switched it
   on), its bed starts again when the cue it should play changed, and a cue
   it may no longer play (Allow audience cells unticked) stops at once,
   whichever role plays it. When the vibe that plays is gone (the edit
   removed it, or an undo did before, which runs no handler), its look is
   left and the first of :order is entered, as a press would find it (01
   invariant 9). Nothing before the first press or select, nor during
   blackout, whose end enters the look as it is then. The pools, the flash
   and the options take effect at the next press."
  [state was t]
  (let [{:keys [current blackout?]} (:vibe-runtime state)
        old (get-in was [:library current])
        vibe (library/vibe state current)]
    (cond
      (nil? current) state
      (not (and old vibe)) (-> (leave-look state)
                               (assoc-in [:vibe-runtime :current] nil)
                               (ensure-current t))
      blackout? state
      :else (-> state
                (refresh-fx old vibe)
                (refresh-bed old vibe t)
                (refresh-audience old vibe)))))
