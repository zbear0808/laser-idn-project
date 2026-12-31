(ns laser-show.vibes.engine
  "Vibe mode's five keys on the current vibe: HIT and ACCENT play their pools, FLASH holds the big
   moment, VIBE switches or locks, BLACKOUT stops all light; and E-STOP (:estop, the toolbar's, no pad
   or binding) stops every cue until held a second. Pure: each event's fn returns {:state} and a :dispatch;
   a release undoes exactly what its press started, and after Stop lights only what was pressed since; picks
   come from seeded shuffle bags, so the same state and event give the same result. Each press also pulses."
  (:require [laser-show.state.grid :as grid]
            [laser-show.animation.cue-timing :as cue-timing]
            [laser-show.common.util :as u]
            [laser-show.common.timing :as timing]
            [laser-show.common.notice :as notice]
            [laser-show.state.extractors :as ex]
            [laser-show.timeline.playback :as playback]
            [laser-show.triggers.holds :as holds]
            [laser-show.triggers.shuffle-bag :as bag]
            [laser-show.vibes.groups :as groups]
            [laser-show.vibes.library :as library]
            [laser-show.vibes.rotation :as rotation]
            [laser-show.vibes.watchdog :as watchdog])
  (:import [java.util UUID]))

(defn- live?
  [state {:keys [cell run]}]
  (and (some? run) (= run (get-in state [:playback :active-cues cell :run]))))

(defn- start
  [state k opts t]
  (let [n (long (get-in state [:vibe-runtime :started] 0))
        run (UUID. (long t) n)]
    [run (-> state
             (assoc-in [:vibe-runtime :started] (inc n))
             (playback/start-cue k (merge (ex/start-opts state) opts {:run run}))
             (holds/pass-to-keys k (holds/run-of state k)))]))

(defn- unasked
  [state]
  (if (ex/stopped? state) {:dark? true} {}))

(defn- cut-voice
  [state voice]
  (if (and voice (live? state voice))
    (update state :playback cue-timing/deactivate-cue (:cell voice))
    state))

(defn- stop-voice
  [state {:keys [cell] :as voice}]
  (if (holds/key-holds? state cell)
    (cond-> state (live? state voice) (holds/hand-over cell))
    (cut-voice state voice)))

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
  (filterv #(grid/chain state %) (distinct cells)))

(defn- switch-on
  [state cells]
  (reduce (fn [[s on] cell]
            (if (:active? (grid/chain s cell))
              [s on]
              [(assoc-in s (grid/path cell :active?) true) (conj on cell)]))
          [state []]
          (existing-fx state cells)))

(defn- switch-off [state cells]
  (reduce (fn [s cell]
            (cond-> s
              (:active? (grid/chain s cell))
              (assoc-in (grid/path cell :active?) false)))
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
  "Does a press from src hold role: the engine's hold is src's, or role's
   pulse is held and src's? Then a key's press is a repeat."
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

(defn- there?
  [state cell {:keys [dark?]}]
  (and (or dark? (ex/playing? state)) (some? (get-in state [:playback :active-cues cell]))))

(defn- start-bed
  [state vibe {:keys [dark?] :as opts} t]
  (let [cell (playable state vibe (:bed vibe))]
    (cond
      (or (nil? cell) (there? state cell opts)) state
      (and (solo-flash? state) (not dark?)) (assoc-in state [:vibe-runtime :duck :bed] {:cell cell})
      :else (let [[run state] (start state cell opts t)]
              (assoc-in state [:vibe-runtime :voices :bed] {:cell cell :run run})))))

(defn- enter-look
  [state vibe opts t]
  (if (ex/estop? state)
    state
    (-> (take-fx state vibe (:fx vibe))
        (start-bed vibe opts t))))

(defn- restart-rotation
  [vibe-runtime t]
  (cond-> (assoc vibe-runtime :entered-at t)
    (= :armed (:rotation vibe-runtime)) (assoc :rotation :active)))

(defn- switch-to
  [state id opts t]
  (if (= id (get-in state [:vibe-runtime :current]))
    state
    (-> (leave-look state)
        (update :vibe-runtime #(-> % (assoc :current id :problem nil) (restart-rotation t)))
        (enter-look (library/vibe state id) opts t))))

(defn- change-vibe
  [state id opts t]
  (cond-> (switch-to state id opts t)
    (and (not= id (get-in state [:vibe-runtime :current]))
         (not (ex/estop? state)))
    (update-in [:playback :pulses :vibe :id] (fnil inc 0))))

(defn- ensure-current
  [state opts t]
  (let [id (library/current-id state)]
    (if (and id (not= id (get-in state [:vibe-runtime :current])))
      (switch-to state id opts t)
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
  [state vibe-id role pool select mode opts t]
  (let [[cell state] (pick state vibe-id role pool select t)
        [run state] (start state cell opts t)]
    (assoc-in state [:vibe-runtime :voices role] {:cell cell :run run :mode mode})))

(defn- with-tap
  [effects state role t]
  (cond-> effects
    (and (= :hit role)
         (:hit-taps-tempo? (library/settings state))
         (not (ex/tempo-followed? state))
         (nil? (get-in state [:recording :session])))
    (assoc :dispatch {:event/type :timing/tap-tempo :input-time t})))

(defn- press-pool
  [state role t src]
  (let [state (ensure-current state {} t)
        id (library/current-id state)
        vibe (library/vibe state id)
        {:keys [cells select mode beats]} (get vibe role)
        pool (when vibe (library/playable-cells state vibe cells))]
    (cond
      (nil? vibe) (with-tap {:state (problem state {:why :no-vibes})} state role t)
      (empty? pool) (with-tap {:state (problem state {:role role :why :empty-pool})} state role t)
      :else
      (let [state (forget-stale state)
            state (-> (stop-voice state (get-in state [:vibe-runtime :voices role]))
                      (update-in [:vibe-runtime :voices] dissoc role)
                      (update-in [:vibe-runtime :duck] dissoc role))
            state (cond
                    (not (solo-flash? state)) (play-next state id role pool select mode
                                                               (if (= :decay mode) {:decay-beats (double beats) :hold? true} {})
                                                               t)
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
        tap? (and (not cut?) (< (- t at) (library/hold-ms state :quick-tap-ms)))]
    (cond
      (nil? voice)
      (cond-> state
        (= :gate (get-in state [:vibe-runtime :duck role :mode])) (update-in [:vibe-runtime :duck] dissoc role))

      (= :sustain mode) state

      (and (= :decay mode) tap? (not (holds/key-holds? state cell))
           (get-in state [:playback :active-cues cell :decay-beats]))
      (assoc-in state [:playback :active-cues cell :hold?] false)

      :else
      (-> (stop-voice state voice)
          (update-in [:vibe-runtime :voices] dissoc role)))))

(defn- restore-ducked
  [state opts t]
  (let [id (library/current-id state)
        vibe (library/vibe state id)]
    (reduce-kv (fn [s role {:keys [cell mode]}]
                 (if cell
                   (if (and (not (there? s cell opts)) (playable s vibe cell))
                     (let [[run s] (start s cell opts t)]
                       (assoc-in s [:vibe-runtime :voices role] (cond-> {:cell cell :run run} mode (assoc :mode mode))))
                     s)
                   (let [{:keys [cells select] now-mode :mode} (get vibe role)
                         pool (library/playable-cells s vibe cells)]
                     (if (or (empty? pool) (= :decay now-mode))
                       s
                       (play-next s id role pool select now-mode opts t)))))
               (assoc-in state [:vibe-runtime :duck] {})
               (get-in state [:vibe-runtime :duck]))))

(defn- end-flash
  [state stop]
  (let [voice (get-in state [:vibe-runtime :voices :flash])]
    (-> (stop state voice)
        (switch-off (:fx-on voice))
        (update-in [:vibe-runtime :voices] dissoc :flash))))

(defn- let-go-of-flash
  [state]
  (end-flash state stop-voice))

(defn- let-go-of-flash-key
  [state]
  (-> (forget-stale state)
      (let-go-of-flash)
      (update-in [:vibe-runtime :held] dissoc :flash)))

(defn- release-flash
  [state t]
  (restore-ducked (let-go-of-flash-key state) {} t))

(defn stop
  "state, its transport just stopped, with FLASH and a held VIBE let go of, as BLACKOUT lets go of them: what a
   solo FLASH had silenced joins the cues Stop holds, dark, so a release after Stop has nothing to light."
  [state t]
  (-> (pulse-release state :flash)
      (let-go-of-flash-key)
      (update-in [:vibe-runtime :held] dissoc :vibe)
      (restore-ducked {:dark? true} t)))

(defn- duck
  [state]
  (reduce (fn [s role]
            (let [voice (get-in s [:vibe-runtime :voices role])]
              (if (and voice (live? s voice) (not (holds/key-holds? s (:cell voice))))
                (cond-> (-> (stop-voice s voice) (update-in [:vibe-runtime :voices] dissoc role))
                  (not= :decay (:mode voice)) (assoc-in [:vibe-runtime :duck role] (select-keys voice [:cell :mode])))
                s)))
          state
          [:hit :accent :bed]))

(defn- press-flash
  [state t src]
  (let [state (ensure-current state {} t)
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
      (let [lights? (or (ex/playing? state) (and (some? cell) (ex/blackout? state)))
            state (cond-> (let-go-of-flash (forget-stale state)) (and solo? lights?) duck)
            [run state] (if cell (start state cell {:hold? true} t) [nil state])
            [state fx-on] (switch-on state fx)]
        (-> state
            (update :vibe-runtime
                    #(-> %
                         (assoc-in [:voices :flash] (cond-> {:fx fx :fx-on fx-on :solo? (boolean solo?)}
                                                      cell (assoc :cell cell :run run)))
                         (assoc-in [:held :flash] {:at t :src src})
                         (update :problem (fn [p] (or refused (good-press p))))))
            (cond-> (not solo?) (restore-ducked {} t)))))))

(defn- toggle-lock
  [state t]
  (if (= :locked (get-in state [:vibe-runtime :rotation]))
    (update state :vibe-runtime #(-> % (assoc :rotation :active) (restart-rotation t)))
    (assoc-in state [:vibe-runtime :rotation] :locked)))

(defn- release-vibe
  [state t]
  (let [{:keys [at]} (get-in state [:vibe-runtime :held :vibe])
        state (update-in state [:vibe-runtime :held] dissoc :vibe)]
    (if (< (- t at) (library/hold-ms state :lock-hold-ms))
      (if-let [id (library/next-id state (library/current-id state))]
        (change-vibe (forget-stale state) id {} t)
        (problem state {:why :no-vibes}))
      (toggle-lock state t))))

(def clear-hold-ms
  "How long E-STOP is held, while on, before its release clears it."
  1000)

(defn- clear-estop
  [state t]
  {:state (-> state
              (update :vibe-runtime assoc :estop? false :blackout? true)
              (update :playback cue-timing/let-go-all)
              (update :vibe-runtime restart-rotation t))})

(defn- darken
  [state reason]
  {:state (-> (release-pulses state nil)
              (update :vibe-runtime assoc :held {} :duck {})
              (assoc-in [:playback :playing?] false))
   :dispatch {:event/type :transport/stop :reason reason}})

(defn- go-estop
  [state]
  (let [{:keys [voices fx-on]} (:vibe-runtime state)]
    (darken (-> state
                (switch-off (concat fx-on (get-in voices [:flash :fx-on])))
                (update :vibe-runtime assoc :estop? true :voices {} :fx-on [])
                (update :playback cue-timing/let-go-all))
            :estop)))

(defn- blackout
  [state t]
  (let [ducked-bed? (some? (get-in state [:vibe-runtime :duck :bed]))
        state (-> (reduce (fn [s role]
                            (-> (cut-voice s (get-in s [:vibe-runtime :voices role]))
                                (update-in [:vibe-runtime :voices] dissoc role)))
                          (end-flash state cut-voice)
                          [:hit :accent])
                  (assoc-in [:vibe-runtime :blackout?] true))]
    (darken (cond-> state
              ducked-bed? (start-bed (library/vibe state (library/current-id state)) {:dark? true} t))
            :blackout)))

(defn- duration-words
  [gap-ms]
  (let [s (quot (long gap-ms) 1000)
        [big big-unit small small-unit] (if (>= s 3600)
                                          [(quot s 3600) "h" (quot (rem s 3600) 60) "min"]
                                          [(quot s 60) "min" (rem s 60) "s"])]
    (cond
      (zero? big) (str small " " small-unit)
      (zero? small) (str big " " big-unit)
      :else (str big " " big-unit " " small " " small-unit))))

(defn estop-on
  "E-STOP on (:vibe/estop-on), as its press while it is off; with :reason
   :wake (the show clock), a notice names its :gap-ms. While it is on,
   nothing: it never clears it."
  [state {:keys [reason gap-ms]}]
  (if (ex/estop? state)
    {:state state}
    (let [dark (go-estop state)]
      (if (= :wake reason)
        (merge dark (notice/show-notice (:state dark)
                                   (str "The computer was asleep for " (duration-words gap-ms) ": " notice/estop-hint)
                                   :warning))
        dark))))

(defn- release-estop
  [state t]
  (let [{:keys [at]} (get-in state [:vibe-runtime :held :estop])
        state (update-in state [:vibe-runtime :held] dissoc :estop)]
    (if (>= (- t at) clear-hold-ms)
      (clear-estop state t)
      (let [id [:estop-hint t]]
        {:state (assoc-in state [:ui :notice] {:id id :text notice/estop-hint :level :info})
         :dispatch-later {:event {:event/type :ui/clear-notice :id id} :delay-ms notice/notice-ms}}))))

(defn press
  "A role's press (:vibe/press), and E-STOP's (:role :estop): on, every cue let go; while on, its hold
   begins (release), and no role does anything. BLACKOUT stops all light at every press, the cues held.
   HIT, ACCENT and FLASH pulse, and every HIT press is :last-hit-at, the phrase gap's start."
  [state {:keys [role] :as event}]
  (let [t (timing/event-time event)
        src (or (:src event) :input)
        estop? (ex/estop? state)]
    (cond
      (and (= :estop role) estop?) {:state (assoc-in state [:vibe-runtime :held :estop] {:at t :src src})}
      (= :estop role) (go-estop state)
      estop? {:state state}
      :else (case role
              :blackout (blackout state t)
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
  (let [t (timing/event-time event)]
    (if (watchdog/stuck? state event t)
      (-> (pulse-release state role)
          (cond-> (get-in state [:vibe-runtime :held role]) (let-go-of-hold role t))
          (problem {:role role :why :stuck-key}))
      state)))

(defn release
  "A role's release (:vibe/release): what its press started stops; a FLASH
   released while the rotation is armed goes on to the next vibe; E-STOP held
   clear-hold-ms clears it; with :reason :watchdog, a stuck key's."
  [state {:keys [role reason] :as event}]
  (if (= :watchdog reason)
    {:state (let-go-of-stuck state event)}
    (let [state (pulse-release state role)]
      (if (get-in state [:vibe-runtime :held role])
        (let [t (timing/event-time event)]
          (case role
            (:hit :accent) {:state (release-pool state role t false)}
            :flash (let [state (let-go-of-flash-key state)]
                     (if (rotation/may-advance? state)
                       {:state state
                        :dispatch {:event/type :vibe/advance :reason :flash :input-time t
                                   :from (get-in state [:vibe-runtime :current])}}
                       {:state (restore-ducked state {} t)}))
            :vibe {:state (release-vibe state t)}
            :estop (release-estop state t)
            {:state state}))
        {:state state}))))

(defn select
  "Make the vibe with id current (:vibe/select). During E-STOP it becomes
   current and its look doesn't start."
  [state {:keys [vibe] :as event}]
  {:state (if (and (library/saved-vibe state vibe) (not= vibe (get-in state [:vibe-runtime :current])))
            (change-vibe (forget-stale state) vibe {} (timing/event-time event))
            state)})

(defn release-all
  "Let go of every held role whose :src is only (all with nil), only :roles
   when given: HIT and ACCENT stop unless they sustain, FLASH lets go, a held
   VIBE neither switches nor locks."
  [state {:keys [only roles] :as event}]
  (let [t (timing/event-time event)
        roles-held (sort-by #(= :flash %)
                            (for [[role {:keys [src]}] (get-in state [:vibe-runtime :held])
                                  :when (and (or (nil? only) (= only src))
                                             (or (nil? roles) (contains? roles role)))]
                              role))]
    {:state (reduce #(let-go-of-hold %1 %2 t) (release-pulses state only roles) roles-held)}))

(defn release-unbound
  "state with the input's holds let go of for each role the trigger map lost
   a binding of since was, as release-all does; a pad's hold stays."
  [state was t]
  (let [now (get-in state [:config :input :trigger-map])
        lost? (fn [role]
                (some (fn [[k action]] (and (library/binds-role? action role) (not (library/binds-role? (get now k) role))))
                      was))]
    (:state (release-all state {:only :input :roles (into #{} (filter lost?) library/roles) :time t}))))

(defn arm
  "The show clock's :vibe/arm {:from}: the rotation waits for a phrase gap or
   a FLASH release, if it still says so and :from still plays."
  [state {:keys [from] :as event}]
  {:state (if (= {:event/type :vibe/arm :from from} (rotation/due state (timing/event-time event) (ex/bpm state)))
            (assoc-in state [:vibe-runtime :rotation] :armed)
            state)})

(defn advance
  "A change to the next vibe nobody pressed (:vibe/advance {:reason :from}),
   while :from plays and the rotation still says so; it pulses :vibe."
  [state {:keys [reason from] :as event}]
  (let [t (timing/event-time event)
        go? (and (some? from)
                 (= from (get-in state [:vibe-runtime :current]))
                 (case reason
                   :gap (= {:event/type :vibe/advance :reason :gap :from from} (rotation/due state t (ex/bpm state)))
                   :flash (rotation/may-advance? state)
                   false))]
    {:state (if go?
              (change-vibe (forget-stale state) (library/next-id state from) (unasked state) t)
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
              (get-in state [:vibe-runtime :current]) (update state :vibe-runtime restart-rotation (timing/event-time event))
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
        (start-bed vibe (unasked state) t))))

(defn- refresh-audience
  [state was vibe]
  (reduce (fn [s role]
            (let [{:keys [cell] :as voice} (get-in s [:vibe-runtime :voices role])]
              (if (and cell (playable s was cell) (not (playable s vibe cell)))
                (let [s (cut-voice s voice)]
                  (if (= :flash role)
                    (update-in s [:vibe-runtime :voices :flash] dissoc :cell :run)
                    (update-in s [:vibe-runtime :voices] dissoc role)))
                s)))
          state
          [:hit :accent :flash]))

(defn- switch-unlit
  [state t]
  (let [id (library/current-id state)
        next-vibe (library/vibe state id)]
    (cond-> (-> (leave-look state)
                (update :vibe-runtime #(-> % (assoc :current id :problem nil) (restart-rotation t))))
      next-vibe (take-fx next-vibe (:fx next-vibe)))))

(defn reconcile
  "state after an edit of the vibes (was before it), with the playing vibe's look following the edit at
   time t; a gone vibe enters the first of :order. After Stop a new bed waits with the held cues; after
   BLACKOUT none starts (a gone vibe's successor takes its FX set only); during E-STOP nothing follows. Pools, flash and options wait for the next press."
  [state was t]
  (let [{:keys [current estop? blackout?]} (:vibe-runtime state)
        old (groups/fill state (get-in was [:library current]))
        vibe (library/vibe state current)
        gone? (not (and old vibe))]
    (cond
      (nil? current) state
      (and gone? blackout? (not estop?)) (switch-unlit state t)
      gone? (-> (leave-look state)
                (assoc-in [:vibe-runtime :current] nil)
                (ensure-current (unasked state) t))
      estop? state
      :else (-> state
                (refresh-fx old vibe)
                (cond-> (not blackout?) (refresh-bed old vibe t))
                (refresh-audience old vibe)))))
