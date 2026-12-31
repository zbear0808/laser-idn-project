(ns laser-show.events.trigger-walk-test
  "A seeded walk of every action type on every source. I-1 a held cell or show has a key, a click or a vibe voice holding it;
   I-2 no activation outlives its source's retire, channel filter or OSC mapping change; I-3 a press drops only while its key's last press holds;
   I-4 an unbound input changes only :held-inputs; I-5 a grid press's cue in a one-at-a-time column is alone there; I-6 an OSC address presses
   on each rise from 0 and, until a value above 0 but 1 makes it a fader, on each 1; no fader is learned; I-7 no activation of a While-held cue or show, or of HIT,
   ACCENT or FLASH, outlives the hold limit on the show clock, and a role the keys hold has a key; I-8 a release ends no cue or show another key is down on, whatever started it, or a held role still holds; I-9 another show played by hand ends no show a key is down on. TRIGGER_FUZZ_SEED(S)."
  (:require [clojure.string :as str]
            [clojure.test :refer [deftest is]]
            [laser-show.animation.show-time :as show-time]
            [laser-show.events.core :as events]
            [laser-show.input.mapper :as input-mapper]
            [laser-show.events.handlers.triggers :as triggers]
            [laser-show.input.events :as input-events]
            [laser-show.input.fixtures :as input-fixtures]
            [laser-show.input.gamepad :as gamepad]
            [laser-show.input.learn :as learn]
            [laser-show.input.midi :as midi]
            [laser-show.input.osc :as osc]
            [laser-show.input.router :as router]
            [laser-show.input.status :as status]
            [laser-show.input.store :as store]
            [laser-show.state.extractors :as ex]
            [laser-show.state.grid :as grid]
            [laser-show.state.history :as history]
            [laser-show.state.persistent :as persistent]
            [laser-show.test-support.grid :as tg]
            [laser-show.test-support.vibe-starter :as vibe-starter]
            [laser-show.test-support.walk :as walk]
            [laser-show.timeline.model :as model]
            [laser-show.triggers.bindings :as bindings]
            [laser-show.vibes.rotation :as rotation]
            [laser-show.vibes.watchdog :as watchdog])
  (:import [java.util SplittableRandom]))

(def ^:private c-steps 1200)

(def ^:private c-default-seeds [20261203 3 1103])

(def ^:private c-seeds (walk/seeds "TRIGGER_FUZZ" c-default-seeds))

(def ^:private c-tick-ms (/ 1000.0 60))

(def ^:private c-hold-limit-ms
  10000)

(def ^:private c-device "Walk Pad")

(def ^:private c-device-2 "Walk Keys")

(def ^:private c-osc-port 9000)

(def ^:private c-show-id #uuid "00000000-0000-0000-0000-00000000c5e1")

(def ^:private c-show [:show c-show-id])

(def ^:private c-other-id #uuid "00000000-0000-0000-0000-00000000c5e2")

(def ^:private c-controls
  {:m60 {:kind :button :key {:source :midi :device c-device :channel 0 :note 60}}
   :m61 {:kind :button :key {:source :midi :device c-device :channel 0 :note 61}}
   :m36 {:kind :button :key {:source :midi :device c-device :channel 0 :note 36}}
   :m44 {:kind :button :key {:source :midi :device c-device :channel 0 :note 44}}
   :m48 {:kind :button :key {:source :midi :device c-device :channel 0 :note 48}}
   :m50 {:kind :button :key {:source :midi :device c-device :channel 0 :note 50}}
   :m52 {:kind :button :key {:source :midi :device c-device :channel 0 :note 52}}
   :m64 {:kind :button :key {:source :midi :device c-device :channel 0 :note 64}}
   :m62 {:kind :button :key {:source :midi :device c-device :channel 0 :note 62}}
   :c60 {:kind :button :key {:source :midi :device c-device-2 :channel 1 :note 60}}
   :k64 {:kind :button :key {:source :midi :device c-device-2 :channel 0 :note 64}}
   :k60 {:kind :button :key {:source :midi :device c-device-2 :channel 0 :note 60}}
   :push1 {:kind :button :key {:source :osc :id "/w/push1"}}
   :push2 {:kind :button :key {:source :osc :id "/w/push2"}}
   :push3 {:kind :button :key {:source :osc :id "/w/push3"}}
   :go {:kind :bang :key {:source :osc :id "/w/go"}}
   :hit {:kind :bang :key {:source :osc :id "/w/hit"}}
   :bang2 {:kind :bang :key {:source :osc :id "/w/bang2"}}
   :fader {:kind :fader :key {:source :osc :id "/w/fader"}}
   :pad-a {:kind :button :key {:source :gamepad :id [0 :a]}}
   :pad-x {:kind :button :key {:source :gamepad :id [0 :x]}}
   :pad-y {:kind :button :key {:source :gamepad :id [0 :y]}}
   :key-v {:kind :button :key {:source :keyboard :id :v}}
   :key-h {:kind :button :key {:source :keyboard :id :h}}
   :key-t {:kind :button :key {:source :keyboard :id :t}}
   :key-s {:kind :button :key {:source :keyboard :id :s}}
   :key-u {:kind :button :key {:source :keyboard :id :u}}})

(def ^:private c-control-by-key
  (into {} (map (fn [[id {:keys [key]}]] [key id])) c-controls))

(def ^:private c-held-cues
  [[0 1] [1 1] [3 1] [4 1]])

(def ^:private c-restarting
  [4 1])

(def ^:private c-held-fx [[1 3]])

(def ^:private c-one-at-a-time #{0 3})

(def ^:private c-bindings
  (let [k #(get-in c-controls [% :key])]
    {(k :m60) {:type :trigger-cue :target (tg/ck 0 1) :behavior :momentary}
     (k :push3) {:type :trigger-cue :target (tg/ck 0 1) :behavior :momentary}
     (k :c60) {:type :trigger-cue :target (tg/ck 1 1) :behavior :momentary}
     (k :k60) {:type :trigger-cue :target (tg/ck 4 1) :behavior :momentary}
     (k :go) {:type :trigger-cue :target (tg/ck 3 1) :behavior :momentary}
     (k :key-h) {:type :trigger-cue :target (tg/ck 4 1) :behavior :momentary}
     (k :m61) {:type :trigger-cue :target (tg/ck 2 1)}
     (k :fader) {:type :trigger-cue :target (tg/ck 2 1)}
     (k :push1) {:type :trigger-effect :target (tg/fk 1 3) :behavior :momentary}
     (k :pad-x) {:type :trigger-effect :target (tg/fk 2 3)}
     (k :m64) {:type :toggle-show :target c-show :behavior :momentary}
     (k :k64) {:type :toggle-show :target c-show :behavior :momentary}
     (k :hit) {:type :vibe :role :hit}
     (k :m36) {:type :vibe :role :accent}
     (k :m48) {:type :vibe :role :accent}
     (k :pad-a) {:type :vibe :role :flash}
     (k :key-v) {:type :vibe :role :vibe}
     (k :m44) {:type :vibe :role :blackout}
     (k :m50) {:type :vibe-select :vibe :vibe-2}
     (k :key-s) {:type :zone-step}
     (k :key-t) {:type :tap-tempo}}))

(def ^:private c-shape {:items [{:type :preset :preset-id :circle}]})

(defn- c-world-state []
  (let [fx (fn [effect-id id] {:items [{:type :effect :effect-id effect-id :id id :enabled? true}]})]
    (-> (vibe-starter/state)
        (assoc-in [:timing :bpm] 120.0)
        (assoc-in [:project :document-id] #uuid "00000000-0000-0000-0000-00000000c0de")
        (assoc-in [:config :vibes :settings :hit-taps-tempo?] false)
        (assoc-in [:config :vibes :settings :max-hold-secs] (quot c-hold-limit-ms 1000))
        (assoc-in [:config :vibes :library :vibe-1 :hit :cells] [(tg/ck 3 0) (tg/ck 0 1)])
        (assoc-in [:config :vibes :library :vibe-1 :accent :cells] [(tg/ck 4 1)])
        (tg/with-cues (assoc (zipmap (conj c-held-cues [2 1]) (repeat c-shape)) c-restarting (assoc c-shape :trigger-mode :retrigger)))
        (tg/with-fx [1 3] (fx :scale #uuid "00000000-0000-0000-0000-0000000000f1"))
        (tg/with-fx [2 3] (fx :rotation #uuid "00000000-0000-0000-0000-0000000000f2"))
        (assoc-in [:chains :shows] {c-show-id (assoc (model/convert-to-timeline c-shape {}) :name "Walk")
                                    c-other-id (assoc (model/convert-to-timeline c-shape {}) :name "Other")})
        (assoc-in [:config :input :trigger-map] c-bindings)
        (assoc-in [:grid :one-at-a-time] c-one-at-a-time)
        (assoc-in [:backend :input :midi :connected-devices] #{c-device c-device-2})
        (update-in [:backend :input :osc] assoc :server-running? true :listening-port c-osc-port)
        (update-in [:config :midi] assoc :enabled? true :devices #{c-device c-device-2})
        (update-in [:config :osc] assoc :enabled? true :port c-osc-port
                   :address-mappings {"/1/fader1" {:type :control-change :control 1}})
        (history/mark-clean))))

(defn- c-osc-server
  []
  (let [!state (volatile! nil)]
    {:!state !state
     :handler (osc/create-osc-handler router/dispatch! #(deref !state))
     :levels {}
     :faders #{}}))

(defn- c-new-world
  []
  (let [state (c-world-state)]
    {:state state
     :files (persistent/project-files state)
     :rt show-time/initial-runtime
     :show-ms 0.0
     :wall-ms 1.78e12
     :controls (update-vals c-controls (constantly {:down? false :lost? false}))
     :axis 0.5
     :pad-baseline {}
     :osc (c-osc-server)
     :due #{}
     :kb-held {}
     :clicked #{}
     :seen {}
     :presses {}
     :counts {}
     :trace []}))

(def ^:private c-captured
  (volatile! []))

(def ^:private c-caught
  (volatile! nil))

(defn- c-clear-learn! []
  (some-> (router/learn-listener-id) (router/replace-learn-listener! nil)))

(defn- c-with-input-path
  [f]
  (router/clear-handlers!)
  (input-mapper/set-dispatch-fn! #(vswap! c-captured conj %))
  (input-mapper/start-mapper!)
  (try
    (f)
    (finally
      (input-mapper/stop-mapper!)
      (input-mapper/set-dispatch-fn! nil)
      (c-clear-learn!)
      (router/clear-handlers!)
      (store/clear-continuous-values!))))

(defn- c-fresh
  [f]
  (c-clear-learn!)
  (store/clear-continuous-values!)
  (vreset! c-captured [])
  (vreset! c-caught nil)
  (with-redefs [random-uuid (walk/counting-uuids)]
    (f)))

(defn- c-sync-learn!
  [{:keys [retire arm]}]
  (router/replace-learn-listener!
   retire
   (when arm
     {:learn-id (:learn-id arm)
      :binding? (not= :observe (:capture arm))
      :offer (fn [e]
               (when (and (nil? @c-caught) (learn/takes? arm e))
                 (vreset! c-caught {:attempt arm :input-event e})))})))

(defn- c-clock
  [world request]
  (if (contains? request :chase-cell)
    {:chase-id (show-time/chase-id (:rt world) (:chase-cell request))}
    {:beats (show-time/global-beats (:rt world)) :running? true :now-ms (long (:wall-ms world))}))

(defn- c-handle
  [world event]
  (let [state (:state world)
        result (events/ordered-pipeline (assoc event :state state :time (long (:wall-ms world))))
        entries (if (map? result) (seq result) result)]
    (when-let [k (first (remove #(contains? events/effects %) (map key entries)))]
      (throw (ex-info (str (:event/type event) " returned " k ", an effect events/effects doesn't register") {:effect k})))
    (reduce (fn [w [k v]]
              (case k
                :state (assoc w :state v)
                :input/sync-learn (do (c-sync-learn! v) w)
                :dispatch (cond-> w v (c-handle v))
                :dispatch-n (reduce c-handle w (remove nil? v))
                :show-clock/read (cond-> w (:on-read v) (c-handle (assoc (:on-read v) :clock (c-clock w v))))
                w))
            (update world :trace conj {:event event :before state :effects (into {} entries)})
            entries)))

(defn- c-at
  [event t]
  (cond-> event
    (:input-event event) (assoc-in [:input-event :timestamp] t)
    (contains? event :input-time) (assoc :input-time t)))

(defn- c-flush
  [world]
  (let [captured @c-captured
        {:keys [attempt input-event]} @c-caught
        t (long (:wall-ms world))]
    (vreset! c-captured [])
    (vreset! c-caught nil)
    (cond-> (reduce c-handle world (map #(c-at % t) captured))
      attempt (c-handle {:event/type :input/learn-captured :learn-id (:learn-id attempt)
                         :document-id (:document-id attempt) :input-event input-event}))))

(defn- c-answer
  [world event path answer]
  (let [world (c-handle world event)
        id (get-in (:state world) path)]
    (cond-> world id (c-handle (assoc answer :request-id id)))))

(defn- c-midi!
  [state device msg]
  ((midi/create-midi-handler device router/dispatch! (constantly (status/midi-state state))) msg))

(defn- c-osc
  [world {:keys [path args] :as msg}]
  (let [osc-state (status/osc-state (:state world))
        {:keys [!state handler levels faders]} (:osc world)
        value (first args)
        presses? (or (nil? value)
                     (and (pos? value) (not (pos? (get levels path 0.0))))
                     (and (== value 1) (not (contains? faders path))))]
    (if (and (:enabled? osc-state) (:server-running? osc-state) (= c-osc-port (:listening-port osc-state)))
      (do (vreset! !state osc-state)
          (handler msg)
          (cond-> (assoc-in world [:osc :levels path] (or value 0.0))
            (and value (pos? value) (not (== value 1))) (update-in [:osc :faders] conj path)
            (and presses? (not (contains? (:address-mappings osc-state) path))) (update :due conj path)))
      world)))

(defn- c-pad-sample
  [world]
  (if (get-in (:state world) [:config :gamepad :enabled?] true)
    {0 {:buttons {:a (boolean (get-in world [:controls :pad-a :down?]))
                  :x (boolean (get-in world [:controls :pad-x :down?]))
                  :y (boolean (get-in world [:controls :pad-y :down?]))}
        :axes {:left-x (:axis world)}}}
    {}))

(defn- c-poll
  [world]
  (let [sample (c-pad-sample world)]
    (run! router/dispatch! (gamepad/diff-controller-states (:pad-baseline world) sample))
    (assoc world :pad-baseline sample)))

(defn- c-key-filter
  [world id down?]
  (let [state (:state world)
        owner (get-in world [:kb-held id])
        event (input-events/trigger :keyboard id (if down? :pressed :released))
        attempt (get-in state [:ui :input-learn :active])
        learning (when (and attempt (not= :settings (:owner attempt))) (:capture attempt))]
    (cond
      (not down?) (do (when (= :binding owner) (router/dispatch! event))
                      (update world :kb-held dissoc id))
      (or owner (false? (get-in state [:config :keyboard :enabled?])) (= :continuous learning)) world
      (= :press learning) (do (router/dispatch! (assoc event :learn-only? true))
                              (assoc-in world [:kb-held id] :learn))
      (bindings/bound? state event) (do (router/dispatch! event)
                                        (assoc-in world [:kb-held id] :binding))
      :else world)))

(defn- c-focus-lost
  [world]
  (doseq [[id owner] (:kb-held world) :when (= :binding owner)]
    (router/dispatch! (input-events/trigger :keyboard id :released)))
  (assoc world :kb-held {}))

(defn- c-key-of
  [{:keys [type source device channel note id]}]
  (case type
    (:note-on :note-off) {:source source :device device :channel channel :note note}
    (:trigger :trigger-release) {:source source :id id}
    nil))

(defn- c-released?
  [world key]
  (boolean (some (fn [{:keys [event]}]
                   (let [e (:input-event event)]
                     (and (= :trigger/input (:event/type event))
                          (or (input-events/note-off? e) (input-events/trigger-release? e))
                          (= key (c-key-of e)))))
                 (:trace world))))

(defn- c-send
  [world id down? {:keys [velocity-0?]}]
  (let [{:keys [source device channel note] :as key} (get-in c-controls [id :key])
        state (:state world)]
    (c-flush
     (case source
       :midi (do (c-midi! state device (cond down? (input-fixtures/note-on channel note 100)
                                      velocity-0? (input-fixtures/note-on channel note 0)
                                      :else (input-fixtures/note-off channel note)))
                 world)
       :osc (c-osc world (input-fixtures/osc-msg (:id key) (float (if down? 1.0 0.0))))
       :gamepad (c-poll world)
       :keyboard (c-key-filter world (:id key) down?)))))

(defn- c-control
  [world {:keys [id edge lose?] :as step}]
  (let [{:keys [kind key]} (c-controls id)
        down? (get-in world [:controls id :down?])]
    (cond
      (= :bang kind)
      (c-flush (c-osc world (input-fixtures/osc-msg (:id key))))

      (case edge :press true :release false (not down?))
      (-> world
          (assoc-in [:controls id] {:down? true :lost? false})
          (c-send id true step))

      (not down?) world

      :else
      (let [world (assoc-in world [:controls id :down?] false)
            world (if (and lose? (#{:midi :osc} (:source key))) world (c-send world id false step))]
        (assoc-in world [:controls id :lost?] (not (c-released? world key)))))))

(defn- c-fader
  [world {:keys [value lose?]}]
  (let [key (get-in c-controls [:fader :key])
        down? (pos? value)
        world (assoc-in world [:controls :fader :down?] down?)]
    (cond
      down? (assoc-in (c-flush (c-osc world (input-fixtures/osc-msg (:id key) (if (int? value) (int value) (float value))))) [:controls :fader :lost?] false)
      lose? (assoc-in world [:controls :fader :lost?] true)
      :else (let [world (c-flush (c-osc world (input-fixtures/osc-msg (:id key) (float value))))]
              (assoc-in world [:controls :fader :lost?] (not (c-released? world key)))))))

(defn- c-cc
  [world {:keys [what value]}]
  (let [state (:state world)]
    (c-flush
     (case what
       :midi (do (c-midi! state c-device (input-fixtures/control-change 0 7 (Math/round (* 127.0 (double value))))) world)
       :osc (c-osc world (input-fixtures/osc-msg "/1/fader1" (float value)))
       :axis (c-poll (assoc world :axis value))))))

(defn- c-limited?
  [{:keys [type role behavior]}]
  (case type
    :vibe (contains? #{:hit :accent :flash} role)
    (:trigger-cue :toggle-show) (= :momentary behavior)
    false))

(defn- c-see-holds
  [{:keys [state show-ms] :as world}]
  (update world :seen (fn [seen]
                        (into {}
                              (keep (fn [[k {:keys [at] :as action}]]
                                      (when (c-limited? action) [k (let [was (get seen k)] (if (and was (= at (:at was))) was {:at at :ms show-ms}))])))
                              (get-in state [:trigger-runtime :activations])))))

(defn- c-check-limit
  [{:keys [state show-ms seen]}]
  (for [[k {:keys [at] :as action}] (get-in state [:trigger-runtime :activations])
        :let [limit-ms (* 1000.0 (get-in state [:config :vibes :settings :max-hold-secs]))
              {seen-at :at :keys [ms]} (get seen k)]
        :when (and (c-limited? action) ms (= at seen-at) (> (- show-ms ms) (+ limit-ms (* 3 c-tick-ms))))]
    (str "I-7: " (pr-str k) " has held for " (- show-ms ms) " ms")))

(defn- c-check-roles
  [{:keys [state]}]
  (for [role [:hit :accent :flash]
        :when (and (or (= :input (get-in state [:vibe-runtime :held role :src]))
                       (= :input (get-in state [:playback :pulses role :src])))
                   (not-any? #(= [:vibe role] ((juxt :type :role) %)) (vals (get-in state [:trigger-runtime :activations]))))]
    (str "I-7: the keys hold " role " and no key of it is down")))

(defn- c-tick
  [world n]
  (reduce (fn [w _]
            (let [w (-> w (update :show-ms + c-tick-ms) (update :wall-ms + c-tick-ms))
                  state (:state w)
                  wall (long (:wall-ms w))
                  {:keys [runtime reports]} (show-time/step (:rt w) state nil (:show-ms w))
                  held-since (watchdog/held-since (:held-since (:rt w)) state (:show-ms w))
                  stuck (into (vec (watchdog/due state wall (show-time/pulse-view runtime)))
                              (watchdog/due-holds state held-since (:show-ms w)))
                  report (rotation/due state wall (ex/bpm state))
                  [vibe-sent vibe-reports] (show-time/due-reports (:vibe-sent runtime) (cond-> stuck report (conj report))
                                                                  (:show-ms w))]
              (reduce c-handle (assoc w :rt (assoc runtime :vibe-sent vibe-sent :held-since held-since)) (concat reports vibe-reports))))
          (c-see-holds world)
          (range n)))

(defn- c-playing? [state k] (contains? (get-in state [:playback :active-cues]) (tg/k k)))

(defn- c-fx-on? [state cell] (true? (:active? (tg/fx-at state cell))))

(defn- c-click
  [world {:keys [grid cell]}]
  (let [[col row] cell
        on? (if (= :fx grid) c-fx-on? c-playing?)
        run-of #(when (= :cue grid) (get-in % [:playback :active-cues (tg/k cell) :run]))
        was-on? (on? (:state world) cell)
        was (run-of (:state world))
        world (c-handle world (if (= :fx grid)
                                {:event/type :effects/toggle-cell :col col :row row}
                                {:event/type :grid/trigger-cell :col col :row row}))]
    (cond-> world
      (and (on? (:state world) cell) (or (not was-on?) (not= was (run-of (:state world))))) (update :clicked conj [grid (if (= :fx grid) (tg/fxk cell) (tg/k cell))]))))

(defn- c-hand
  [world {:keys [show-id]}]
  (-> (c-handle world {:event/type :shows/play :show-id show-id})
      (update :clicked (if (= c-show-id show-id) conj disj) [:show c-show])))

(defn- c-pad-holds?
  [state role]
  (if-let [held (get-in state [:vibe-runtime :held role])]
    (= :pad (:src held))
    (= :pad (get-in state [:playback :pulses role :src]))))

(defn- c-pad
  [world {:keys [role]}]
  (c-handle world {:event/type (if (c-pad-holds? (:state world) role) :vibe/release :vibe/press) :role role :src :pad}))

(defn- c-device-op
  [world {:keys [op]}]
  (let [osc-at (fn [port] (c-answer (c-handle world {:event/type :input/osc-set-port :port port})
                                    {:event/type :input/osc-start-server} [:backend :input :osc :requests :server]
                                    {:event/type :input/osc-started :server-running? true :port port}))]
    (case op
      :midi-off (c-handle world {:event/type :input/midi-disable})
      :midi-on (c-handle world {:event/type :input/midi-enable})
      :midi-disconnect (c-answer world {:event/type :input/midi-disconnect-device :device-name c-device}
                                 [:backend :input :midi :requests :connections]
                                 {:event/type :input/midi-disconnected :connected-devices #{c-device-2}})
      :midi-connect (c-answer world {:event/type :input/midi-connect-device :device-name c-device}
                              [:backend :input :midi :requests :connections]
                              {:event/type :input/midi-connected :connected-devices #{c-device c-device-2}})
      :midi-pulled (c-handle world {:event/type :input/devices-checked
                                    :midi {:gone [c-device] :connected-devices #{c-device-2} :available-devices [c-device-2]}})
      :midi-back (c-handle world {:event/type :input/devices-checked
                                  :midi {:gone [] :connected-devices #{c-device c-device-2} :available-devices [c-device c-device-2]}})
      :all-notes-off (do (c-midi! (:state world) c-device (input-fixtures/control-change 0 123 0))
                         (c-flush world))
      :filter-1 (c-handle world {:event/type :input/midi-set-channel-filter :channels #{1}})
      :filter-all (c-handle world {:event/type :input/midi-set-channel-filter :channels nil})
      :osc-stop (c-answer (assoc world :osc (c-osc-server)) {:event/type :input/osc-stop-server} [:backend :input :osc :requests :server]
                          {:event/type :input/osc-stopped})
      :osc-start (cond-> (osc-at c-osc-port)
                   (not= c-osc-port (get-in world [:state :backend :input :osc :listening-port])) (assoc :osc (c-osc-server)))
      :osc-move (osc-at 9100)
      :osc-map (c-handle world {:event/type :input/osc-load-default-mappings})
      :osc-unmap (c-handle world {:event/type :input/osc-remove-address-mapping :address "/1/play"})
      :pad-off (c-flush (c-poll (c-handle world {:event/type :input/gamepad-disable})))
      :pad-on (c-flush (c-poll (c-handle world {:event/type :input/gamepad-enable})))
      :keys-off (c-handle world {:event/type :input/keyboard-disable})
      :keys-on (c-handle world {:event/type :input/keyboard-enable})
      :focus-lost (c-flush (c-focus-lost world))
      :all-on (reduce #(c-device-op %1 {:op %2}) world [:midi-on :midi-connect :filter-all :osc-start :pad-on :keys-on]))))

(defn- c-locked? [state] (true? (get-in state [:ui :show-lock?])))

(defn- c-take
  [world {:keys [kind] :as step}]
  (let [state (:state world)]
    (case kind
      :control (c-control world step)
      :fader (c-fader world step)
      :cc (c-cc world step)
      :tick (c-tick world (:ticks step))
      :click (c-click world step)
      :hand (c-hand world step)
      :pad (c-pad world step)
      :device (c-device-op world step)
      :learn (c-handle world {:event/type :input/start-learn :target-action (:target step)
                              :document-id (get-in state [:project :document-id])})
      :learn-cancel (if-let [attempt (get-in state [:ui :input-learn :active])]
                      (c-handle world (merge {:event/type :input/cancel-learn} (select-keys attempt [:learn-id :document-id])))
                      world)
      :clear (let [[what x] (:what step)]
               (c-handle world (case what
                                 :role {:event/type :vibe/clear-control :role x}
                                 :cell {:event/type :input/clear-cell-triggers :target-action {:type :trigger-cue :target (tg/k x)}}
                                 :key {:event/type :input/remove-trigger :trigger-key (get-in c-controls [x :key])})))
      :restore (cond-> world (not (c-locked? state)) (assoc-in [:state :config :input :trigger-map] c-bindings))
      :new (c-handle world {:event/type :file/new-project :force? true})
      :open (c-handle world {:event/type :file/project-loaded :file-path "walk.zip" :contents (:files world)})
      :lock (c-handle world {:event/type :vibe/set-show-lock :locked? (not (c-locked? state))})
      :wall (update world :wall-ms + (:ms step)))))

(defn- c-forget-clicks
  [world]
  (let [state (:state world)]
    (update world :clicked #(into #{} (filter (fn [[grid cell]] (if (= :fx grid) (c-fx-on? state cell) (c-playing? state cell)))) %))))

(defn- c-check-held
  [{:keys [state controls clicked]}]
  (let [activations (get-in state [:trigger-runtime :activations])
        key-holds? (fn [type target]
                     (some (fn [[k action]]
                             (and (= [type target :momentary] ((juxt :type :target :behavior) action))
                                  (let [{:keys [down? lost?]} (get controls (c-control-by-key k))]
                                    (or down? lost?))))
                           activations))
        voiced (set (keep :cell (vals (get-in state [:vibe-runtime :voices]))))]
    (for [[grid type target on?] (concat (for [cell c-held-cues] [:cue :trigger-cue (tg/k cell) (and (c-playing? state cell) (not (voiced (tg/k cell))))])
                                         (for [cell c-held-fx] [:fx :trigger-effect (tg/fxk cell) (c-fx-on? state cell)])
                                         [[:show :toggle-show c-show (c-playing? state c-show)]])
          :when (and on? (not (key-holds? type target)) (not (contains? clicked [grid target])))]
      (str "I-1: " (pr-str target) " plays with no key holding it and no click that started it"))))

(defn- c-cut?
  [{:keys [event/type source device]} k]
  (case type
    :trigger/retire (and (= source (:source k)) (or (nil? device) (= device (:device k))))
    :input/midi-set-channel-filter (= :midi (:source k))
    (:input/osc-remove-address-mapping :input/osc-load-default-mappings) (= :osc (:source k))
    false))

(defn- c-check-retires
  [trace state]
  (for [event (distinct (map :event trace))
        [k action] (get-in state [:trigger-runtime :activations])
        :when (c-cut? event k)]
    (str "I-2: " (pr-str k) " still holds " (pr-str action) " after " (:event/type event))))

(defn- c-held-by
  [{:keys [event/type col row show-id role] :as event}]
  (case type
    :grid/activate-key {:cell (:key event)}
    :effects/toggle-key (if (true? (:fx/event event)) {:fx (:key event)} {})
    :timeline/play (if (contains? event :from) {:show [:show show-id]} {})
    :vibe/press {:role role}
    {}))

(defn- c-still-held?
  [state {:keys [cell fx show role]}]
  (cond
    cell (c-playing? state cell)
    show (c-playing? state show)
    fx (c-fx-on? state fx)
    role (let [{:keys [held? src]} (get-in state [:playback :pulses role])]
           (or (= :input (get-in state [:vibe-runtime :held role :src]))
               (and (true? held?) (= :input src))))
    :else false))

(defn- c-without-ended-role
  [presses before {:keys [type role]}]
  (if (and (= :vibe type) (#{:hit :accent :flash} role) (not (c-still-held? before {:role role})))
    (into {} (remove #(= {:role role} (val %))) presses)
    presses))

(defn- c-follow-presses
  [presses trace counts]
  (reduce
   (fn [[presses problems counts] {:keys [event before effects]}]
     (let [{:keys [event/type role reason]} event
           input (:input-event event)
           k (some-> input c-key-of)
           after (or (:state effects) before)]
       (cond
         (not= (get-in before [:project :document-id]) (get-in after [:project :document-id]))
         [{} problems counts]

         (= :trigger/retire type)
         [(into {} (remove #(c-cut? event (key %))) presses) problems counts]

         (= :trigger/expire type)
         (if (get-in after [:trigger-runtime :activations (:key event)])
           [presses problems counts]
           [(dissoc presses (:key event)) problems
            (cond-> counts
              (:dispatch effects) (update (if (= :vibe/release (:event/type (:dispatch effects))) :role-expired :expired) (fnil inc 0)))])

         (and (= :vibe/release type) (= :watchdog reason))
         [presses problems (cond-> counts
                             (or (not= (get-in before [:vibe-runtime :held role]) (get-in after [:vibe-runtime :held role]))
                                 (not= (get-in before [:playback :pulses role :held?]) (get-in after [:playback :pulses role :held?])))
                             (update :let-go (fnil inc 0)))]

         (not= :trigger/input type)
         [presses problems counts]

         (or (input-events/note-off? input) (input-events/trigger-release? input))
         [(dissoc presses k) problems counts]

         :else
         (let [held (get presses k)
               bound (get-in before [:config :input :trigger-map k])
               activation (get-in before [:trigger-runtime :activations k])
               activation' (get-in after [:trigger-runtime :activations k])
               played #(dissoc % :at :run :switched?)
               sent (:dispatch effects)]
           (cond
             (and held (c-still-held? before held))
             [presses
              (cond-> problems
                (or sent (not= activation activation'))
                (conj (str "I-3: a press of " (pr-str k) " played while what its last press holds, "
                           (pr-str held) ", is still held")))
              (update counts :dropped (fnil inc 0))]

             bound
             [(assoc (c-without-ended-role presses before bound) k (c-held-by sent))
              (cond-> problems
                (not (= bound (played (:source-trigger sent)) (played activation')))
                (conj (str "I-3: a press of " (pr-str k) " didn't play its binding " (pr-str bound)
                           (when (seq held) (str ": what its last press held, " (pr-str held) ", is held no more")))))
              (cond-> counts (seq held) (update :replayed (fnil inc 0)))]

             :else
             [(dissoc presses k)
              (cond-> problems
                activation' (conj (str "I-3: a press of unbound " (pr-str k) " left the activation " (pr-str activation'))))
              counts])))))
   [presses [] counts]
   trace))

(defn- c-check-activations
  [presses state]
  (let [recorded (set (keys presses))
        activated (set (keys (get-in state [:trigger-runtime :activations])))]
    (when (not= recorded activated)
      [(str "I-3: the walk saw presses of " (pr-str recorded) " unreleased, the app keeps activations of " (pr-str activated))])))

(defn- c-unbound?
  [state {:keys [kind id]}]
  (case kind
    :cc true
    (:control :fader) (let [key (get-in c-controls [(if (= :fader kind) :fader id) :key])]
                        (and (nil? (get-in state [:ui :input-learn :active]))
                             (nil? (get-in state [:config :input :trigger-map key]))
                             (nil? (get-in state [:trigger-runtime :activations key]))))
    false))

(defn- c-check-unbound
  [before after cc?]
  (if cc?
    (when-not (identical? before after) ["I-4: a control change changed app state"])
    (let [changed (remove #(identical? (get before %) (get after %))
                          (disj (into (set (keys before)) (keys after)) :trigger-runtime))]
      (cond-> []
        (seq changed) (conj (str "I-4: an unbound input changed " (vec (sort changed))))
        (not (identical? (get-in before [:trigger-runtime :activations]) (get-in after [:trigger-runtime :activations])))
        (conj "I-4: an unbound input changed the activations")))))

(defn- c-holds
  [state]
  (concat (for [[k {:keys [target] :as action}] (get-in state [:trigger-runtime :activations]) :when (bindings/while-held? action)]
            {:key k :cell target})
          (for [role [:hit :accent :flash]
                :let [{:keys [cell run]} (get-in state [:vibe-runtime :voices role])]
                :when (get-in state [:vibe-runtime :held role])]
            {:role role :cell cell :run run})))

(defn- c-releases
  [trace]
  (for [{:keys [event before effects]} trace
        :let [after (:state effects)]
        :when (and after (contains? #{:grid/release-key :timeline/release :vibe/release} (:event/type event)))
        :let [held-after (set (c-holds after))]
        {:keys [cell run] :as hold} (c-holds before)
        :let [plays (get-in before [:playback :active-cues cell :run])]
        :when (and plays (or (nil? run) (= run plays)) (contains? held-after hold))]
    {:event event :cell cell :on? (c-playing? after cell)}))

(defn- c-check-releases
  [trace]
  (for [{:keys [event cell on?]} (c-releases trace) :when (not on?)]
    (str "I-8: " (:event/type event) " of " (pr-str (or (:key event) (:show-id event) (:role event))) " ended " (pr-str cell)
         ", which another press still holds")))

(defn- c-check-hand-plays
  [trace]
  (for [{:keys [event before effects]} trace
        :when (and (= :shows/play (:event/type event)) (not= c-show-id (:show-id event))
                   (true? (get-in before [:playback :playing?])) (c-playing? before c-show)
                   (some #(= c-show (:cell %)) (c-holds before))
                   (not (c-playing? (:state effects) c-show)))]
    "I-9: another show's Play ended the show a key is down on"))

(defn- c-pressed-key
  [before {:keys [event/type col row key]}]
  (case type
    :grid/trigger-cell (grid/key-at before :cues [col row])
    (:grid/trigger-key :grid/activate-key) key
    nil))

(defn- c-column-cues
  [state col]
  (filterv #(and (grid/cue-key? %) (= col (grid/column state %))) (keys (get-in state [:playback :active-cues]))))

(defn- c-check-one-at-a-time
  [trace]
  (for [{:keys [event before effects]} trace
        :let [k (c-pressed-key before event)
              after (:state effects)
              col (when k (grid/column before k))]
        :when (and (some? col) (grid/one-at-a-time? after col)
                   (contains? (get-in after [:playback :active-cues]) k))
        :let [there (c-column-cues after col)]
        :when (not= [k] there)]
    (str "I-5: " (:event/type event) " started " (pr-str k) " in one-at-a-time column " col
         ", which plays " (pr-str there))))

(defn- c-check-osc-presses
  [before {:keys [trace due osc]}]
  (let [pressed (keep (fn [{:keys [event]}]
                        (let [{:keys [source id] :as input} (:input-event event)]
                          (when (and (= :trigger/input (:event/type event)) (= :osc source) (input-events/trigger? input))
                            id)))
                      trace)
        learning? (some? (get-in before [:ui :input-learn :active]))]
    (concat (for [{:keys [event]} trace
                  :let [{:keys [source path]} (:input-event event)]
                  :when (and (= :input/learn-captured (:event/type event)) (= :osc source) (contains? (:faders osc) path))]
              (str "I-6: the fader " (pr-str path) " was learned as a press"))
            (for [id pressed :when (not (contains? due id))]
              (str "I-6: " (pr-str id) " pressed with no rise from 0, nor a button's 1"))
            (for [id due :when (not (or learning? (some #{id} pressed)))]
              (str "I-6: " (pr-str id) " rose from 0, or sent a button's 1, and didn't press")))))

(defn- c-swaps
  [trace]
  (count (for [{:keys [event before effects]} trace
               :let [k (c-pressed-key before event)
                     after (:state effects)
                     col (when k (grid/column before k))
                     others (fn [s] (remove #{k} (c-column-cues s col)))]
               :when (and (some? col) (some? after) (grid/one-at-a-time? after col)
                          (contains? (get-in after [:playback :active-cues]) k)
                          (seq (others before)) (empty? (others after)))]
           k)))

(defn- c-one-of [^SplittableRandom rng xs] (nth xs (.nextInt rng (count xs))))

(def ^:private c-control-ids (vec (sort (keys (dissoc c-controls :fader)))))

(def ^:private c-roles [:hit :accent :flash :vibe :blackout])

(def ^:private c-device-ops
  [:midi-off :midi-on :midi-disconnect :midi-connect :midi-pulled :midi-back :all-notes-off :filter-1 :filter-all
   :osc-stop :osc-start :osc-move :osc-map :osc-unmap :pad-off :pad-on :keys-off :keys-on :focus-lost])

(defn- c-off?
  [state]
  (let [{midi-on? :enabled? :keys [connected-devices channel-filter]} (status/midi-state state)
        {osc-on? :enabled? :keys [server-running? listening-port]} (status/osc-state state)]
    (not (and midi-on? (contains? connected-devices c-device) (nil? channel-filter)
              osc-on? server-running? (= c-osc-port listening-port)
              (not (false? (get-in state [:config :gamepad :enabled?])))
              (not (false? (get-in state [:config :keyboard :enabled?])))))))

(def ^:private c-long-ticks
  (long (Math/ceil (/ (+ c-hold-limit-ms 500.0) c-tick-ms))))

(defn- c-in-turn
  [steps]
  (reduce #(assoc %2 :next %1) (reverse steps)))

(defn- c-tapped-over
  [rng]
  (let [[lost tapped] (c-one-of rng [[:m36 :m48] [:m48 :m36]])
        taps 4]
    (c-in-turn (concat [{:kind :control :id lost :edge :press}
                        {:kind :control :id lost :edge :release :lose? true}]
                       (mapcat identity (repeat taps [{:kind :control :id tapped :edge :press}
                                                      {:kind :control :id tapped :edge :release}
                                                      {:kind :tick :ticks (quot c-long-ticks (dec taps))}]))))))

(defn- c-stuck
  [rng]
  (let [id (c-one-of rng [:m36 :m60 :m64 :c60 :push1 :push3])]
    {:kind :control :id id :edge :press
     :next {:kind :control :id id :edge :release :lose? true
            :next {:kind :tick :ticks c-long-ticks
                   :next {:kind :control :id id :edge :press}}}}))

(defn- c-hand-under-a-key
  [rng]
  (let [id (c-one-of rng [:m64 :k64])
        lose? (c-one-of rng [true false])]
    (c-in-turn (concat [{:kind :control :id id :edge :press}
                        {:kind :hand :show-id c-show-id}
                        {:kind :hand :show-id c-other-id}
                        {:kind :control :id id :edge :release :lose? lose?}]
                       (when lose? [{:kind :tick :ticks c-long-ticks}])))))

(defn- c-next-step
  [^SplittableRandom rng {:keys [next controls state]}]
  (or next
      (let [r (.nextInt rng 1000)
            down (filterv #(get-in controls [% :down?]) c-control-ids)]
        (cond
          (< r 400) (let [id (c-one-of rng c-control-ids)]
                      (cond-> {:kind :control :id id :lose? (< (.nextInt rng 10) 2) :velocity-0? (.nextBoolean rng)}
                        (and (= :button (get-in c-controls [id :kind])) (not (get-in controls [id :down?]))
                             (< (.nextInt rng 10) 3))
                        (assoc :next {:kind :control :id id :quick? true})))
          (< r 450) {:kind :control :id (if (seq down) (c-one-of rng down) (c-one-of rng c-control-ids)) :edge :press}
          (< r 500) {:kind :fader :value (case (.nextInt rng 10)
                                                  (0 1 2 3) 0.0
                                                  (4 5 6) (/ (inc (.nextInt rng 100)) 100.0)
                                                  7 (inc (.nextInt rng 3))
                                                  8 (inc (.nextInt rng 200))
                                                  (double (inc (.nextInt rng 100))))
                     :lose? (< (.nextInt rng 10) 2)}
          (< r 530) {:kind :cc :what (c-one-of rng [:midi :osc :axis]) :value (/ (.nextInt rng 101) 100.0)}
          (< r 640) {:kind :tick :ticks (inc (.nextInt rng 60))}
          (< r 655) ((c-one-of rng [c-tapped-over c-stuck c-hand-under-a-key]) rng)
          (< r 705) {:kind :click :grid :cue :cell (if (< (.nextInt rng 10) 8) (c-one-of rng c-held-cues) (c-one-of rng [[2 1] [0 0]]))}
          (< r 730) {:kind :click :grid :fx :cell (c-one-of rng [[1 3] [1 3] [2 3]])}
          (< r 765) {:kind :pad :role (c-one-of rng c-roles)}
          (< r 805) {:kind :device :op (if (and (c-off? state) (.nextBoolean rng)) :all-on (c-one-of rng c-device-ops))}
          (< r 830) {:kind :learn :target (if (.nextBoolean rng)
                                            {:type :vibe :role (c-one-of rng c-roles)}
                                            {:type :trigger-cue :target (tg/k (c-one-of rng c-held-cues)) :behavior :momentary})}
          (< r 835) {:kind :learn-cancel}
          (< r 850) {:kind :clear :what (case (.nextInt rng 3)
                                          0 [:role (c-one-of rng c-roles)]
                                          1 [:cell (c-one-of rng c-held-cues)]
                                          [:key (c-one-of rng c-control-ids)])}
          (< r 865) {:kind :restore}
          (< r 868) (cond-> {:kind :new} (.nextBoolean rng) (assoc :next {:kind :open}))
          (< r 878) {:kind :open}
          (< r 885) {:kind :hand :show-id (c-one-of rng [c-show-id c-other-id])}
          (< r 893) {:kind :lock}
          (< r 903) {:kind :wall :ms (c-one-of rng [-3600000 120000])}
          :else {:kind :control :id (c-one-of rng c-control-ids)}))))

(defn- c-take-step
  [world step dt]
  (try
    (let [world (-> world (update :show-ms + dt) (update :wall-ms + dt) (assoc :trace [] :due #{}))
          before (:state world)
          unbound? (c-unbound? before step)
          world (c-forget-clicks (c-take world step))
          after (:state world)
          [presses press-problems counts] (c-follow-presses (:presses world) (:trace world) (:counts world))]
      [(assoc world :next (:next step) :presses presses
              :counts (-> counts
                          (update :swapped (fnil + 0) (c-swaps (:trace world)))
                          (update :kept (fnil + 0) (count (filter :on? (c-releases (:trace world)))))))
       (concat (c-check-held world)
               (c-check-retires (:trace world) after)
               (c-check-roles world)
               press-problems
               (c-check-one-at-a-time (:trace world))
               (c-check-releases (:trace world))
               (c-check-hand-plays (:trace world))
               (c-check-osc-presses before world)
               (c-check-activations presses after)
               (when (= :tick (:kind step)) (c-check-limit world))
               (when unbound? (c-check-unbound before after (= :cc (:kind step)))))])
    (catch Throwable e
      [world [(str "exception: " e)]])))

(defn- c-walk
  [seed]
  (c-fresh
   (fn []
     (let [rng (SplittableRandom. (long seed))]
       (loop [world (c-new-world)
              i 0
              prefix []]
         (if (< i c-steps)
           (let [step (c-next-step rng world)
                 dt (.nextInt rng (if (:quick? step) 140 300))
                 prefix (conj prefix (-> step (dissoc :next) (assoc :dt dt)))
                 [world' problems] (c-take-step world step dt)]
             (if-let [problems (seq (remove nil? problems))]
               {:seed seed :step i :problems problems :prefix prefix}
               (recur world' (inc i) prefix)))
           {:counts (:counts world)}))))))

(defn- c-replay
  [recorded]
  (c-fresh
   (fn []
     (loop [world (c-new-world) i 0 recorded (seq recorded)]
       (when recorded
         (let [step (first recorded)
               [world' problems] (c-take-step world (dissoc step :dt) (:dt step))]
           (if-let [problems (seq (remove nil? problems))]
             {:step i :problems problems}
             (recur world' (inc i) (next recorded)))))))))

(defn- c-problem-kind
  [problem]
  (first (str/split (str problem) #":")))

(deftest trigger-layer-invariants-hold-test
  (c-with-input-path
   (fn []
     (let [counts (reduce
                   (fn [counts seed]
                     (let [{:keys [problems] :as result} (c-walk seed)]
                       (when problems
                         (let [{shrunk :steps again :failure} (walk/shrink (:prefix result) c-replay
                                                                           {:same? #(= (c-problem-kind (first (:problems %1)))
                                                                                       (c-problem-kind (first (:problems %2))))})]
                           (println (str "TRIGGER FUZZ FAILURE, seed " seed " (TRIGGER_FUZZ_SEED=" seed "), step " (:step result) ":\n"
                                         (str/join "\n" problems)
                                         "\nShortest failing prefix (" (count (:prefix result)) " steps):\n"
                                         (pr-str (:prefix result))
                                         "\nShrunk to " (count shrunk) " steps"
                                         (if again (str ", failing with: " (first (:problems again))) ", which didn't fail again when replayed")
                                         ":\n" (pr-str shrunk)))))
                       (is (nil? problems) (str "seed " seed ": " (first problems)))
                       (merge-with + counts (:counts result))))
                   {}
                   c-seeds)]
       (when (= c-default-seeds c-seeds)
         (doseq [[k what] [[:dropped "presses dropped while what their last press held still held"]
                           [:replayed "presses that played after the hold of their last press had ended"]
                           [:let-go "holds the watchdog let go of"]
                           [:expired "While-held cells switched off at the limit"]
                           [:role-expired "roles let go of at a lost key's limit under another's taps"]
                           [:kept "releases that left a cue another press holds"]
                           [:swapped "presses that swapped a one-at-a-time column's cue"]]]
           (is (pos? (get counts k 0)) (str "the default seeds reach no " what))))))))

(deftest every-effect-key-is-registered-test
  (c-with-input-path
   (fn []
     (c-fresh
      (fn []
        (let [world (c-new-world)
              press {:event/type :trigger/input
                     :input-event {:type :note-on :source :midi :device c-device :channel 0 :note 60 :velocity 1.0 :timestamp 1}}
              handle triggers/handle]
          (with-redefs [triggers/handle (fn [event]
                                          (cond-> (handle event)
                                            (= :trigger/input (:event/type event)) (assoc :a-walk/unregistered true)))]
            (is (thrown-with-msg? clojure.lang.ExceptionInfo #":trigger/input returned :a-walk/unregistered"
                                  (c-handle world press))))
          (is (c-playing? (:state (c-handle world press)) (tg/ck 0 1)) "the registered ones pass")))))))
