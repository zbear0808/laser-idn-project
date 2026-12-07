(ns laser-show.events.trigger-walk-test
  "A seeded walk of the trigger layer
   (plans/2026-12-03-improvement-review/05 M2): random steps through the
   input path as the app runs it, with a binding of every action type on
   every source, checked after each step.

   The world: the starter show with While-held cue cells ([0 1] [1 1] [3 1]
   [4 1]), a While-held effect cell ([1 3]) and a While-held show, which
   only their momentary keys and clicks start (no vibe plays them), and
   bindings on MIDI notes (two channels), OSC buttons, bangs (messages
   without arguments: QLab's default, and Companion's action without
   arguments) and an unmapped fader, gamepad buttons and keys.

   The steps: a control's press or release (two in ten MIDI or OSC
   releases lost on the way, and keys that are down pressed again), a
   bang, a fader's move, a control change. Each message is built as its
   library builds it (input.fixtures: midi-clj, osc-clj's encoder and
   decoder) and goes the app's way: the MIDI and OSC handlers, the
   gamepad's poll diff, the key filter's rule, then router/dispatch! and
   the input mapper, whose events (captured) go through
   events/ordered-pipeline with what they continue with. Also clicks, the
   Perform pads, the show clock's ticks with their reports and the
   watchdog's (and a key that sticks past the hold limit), steps of the
   wall clock, MIDI off, disconnected or its All Notes Off, OSC stopped,
   moved or off, the gamepad and the keys off and on, the window's focus
   lost, the channel filter, learns (a role moves to another key), Clear,
   New and Open, and the show lock.

   The invariants:
   - I-1: a While-held cell or show that plays has a key holding it (its
     activation, the key down or its release lost on the way), or a click
     started it;
   - I-2: no activation outlives its source's retire (:trigger/retire);
   - I-3: a press is dropped only while what its key's last press started
     is still held (a role an input's press holds, by the engine's hold or
     by the held pulse of a press that played nothing, whoever else holds
     the role; BLACKOUT, which holds nothing, until its key's release; a
     While-held cell or show playing; a While-held effect cell on), and
     plays the key's binding otherwise. The walk judges it by its own
     record of what each key's last press holds, read off the event that
     press sent (c-follow-presses), and the keys it records are the ones
     the app keeps an activation for;
   - I-4: an input with no binding and no activation changes no root of
     app state but the trigger runtime's bookkeeping (:held-inputs,
     :active-triggers, :last-input-time, which the same review's 05 QW4 and
     QW5 delete), and a control change none at all.
   I-5 (an OSC address toggles a cue at most once per rise from 0) waits
   for its 05 M1 (decision 11 of its 00 §6), and I-6 (nothing plays during
   BLACKOUT) for decision 9. Over the default seeds the walk must also
   reach each side of I-3, a press dropped while held and one played after
   its hold ended, and a let-go of the watchdog's.

   A failure prints the seed and the steps up to it, then those steps
   shrunk (test-support.walk/shrink), kept on the same invariant. One seed:
   TRIGGER_FUZZ_SEED=<seed>; seeds 1 to n: TRIGGER_FUZZ_SEEDS=<n>."
  (:require [clojure.string :as str]
            [clojure.test :refer [deftest is]]
            [laser-show.animation.show-time :as show-time]
            [laser-show.events.core :as events]
            [laser-show.events.handlers.input-mapper :as mapper]
            [laser-show.events.handlers.triggers :as triggers]
            [laser-show.input.events :as input-events]
            [laser-show.input.fixtures :as fixtures]
            [laser-show.input.gamepad :as gamepad]
            [laser-show.input.midi :as midi]
            [laser-show.input.osc :as osc]
            [laser-show.input.router :as router]
            [laser-show.input.store :as store]
            [laser-show.state.domains :as domains]
            [laser-show.state.history :as history]
            [laser-show.state.persistent :as persistent]
            [laser-show.test-support.starter :as starter]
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
  "The world's :max-hold-secs, in ms: a key held 10 s is stuck, so the
   walk's holds reach it."
  10000)

(def ^:private c-device "The MIDI input the walk's notes come from." "Walk Pad")

(def ^:private c-osc-port "The port the walk's OSC controls send to." 9000)

(def ^:private c-show-id #uuid "00000000-0000-0000-0000-00000000c5e1")

(def ^:private c-show [:show c-show-id])

(def ^:private c-controls
  "Each control: a :button, a :bang (an OSC message without arguments) or
   the :fader (an unmapped OSC address), and the trigger-map key its
   messages give."
  {:m60 {:kind :button :key {:source :midi :channel 0 :note 60}}
   :m61 {:kind :button :key {:source :midi :channel 0 :note 61}}
   :m36 {:kind :button :key {:source :midi :channel 0 :note 36}}
   :m44 {:kind :button :key {:source :midi :channel 0 :note 44}}
   :m48 {:kind :button :key {:source :midi :channel 0 :note 48}}
   :m50 {:kind :button :key {:source :midi :channel 0 :note 50}}
   :m52 {:kind :button :key {:source :midi :channel 0 :note 52}}
   :m64 {:kind :button :key {:source :midi :channel 0 :note 64}}
   :m62 {:kind :button :key {:source :midi :channel 0 :note 62}}
   :c60 {:kind :button :key {:source :midi :channel 1 :note 60}}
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
  "The While-held cue cells: their momentary keys and clicks start them."
  [[0 1] [1 1] [3 1] [4 1]])

(def ^:private c-held-fx "The While-held effect cell." [[1 3]])

(def ^:private c-bindings
  "A binding of every action type ([0 1] has two keys, on MIDI and OSC):
   :m62, :push2, :bang2, the fader, :pad-y and :key-u start unbound."
  (let [k #(get-in c-controls [% :key])]
    {(k :m60) {:type :trigger-cue :target [0 1] :behavior :momentary}
     (k :push3) {:type :trigger-cue :target [0 1] :behavior :momentary}
     (k :c60) {:type :trigger-cue :target [1 1] :behavior :momentary}
     (k :go) {:type :trigger-cue :target [3 1] :behavior :momentary}
     (k :key-h) {:type :trigger-cue :target [4 1] :behavior :momentary}
     (k :m61) {:type :trigger-cue :target [2 1]}
     (k :push1) {:type :trigger-effect :target [1 3] :behavior :momentary}
     (k :pad-x) {:type :trigger-effect :target [2 3]}
     (k :m64) {:type :toggle-show :target c-show :behavior :momentary}
     (k :hit) {:type :vibe :role :hit}
     (k :m36) {:type :vibe :role :accent}
     (k :pad-a) {:type :vibe :role :flash}
     (k :key-v) {:type :vibe :role :vibe}
     (k :m44) {:type :vibe :role :blackout}
     (k :m50) {:type :vibe-select :vibe :vibe-2}
     (k :m48) {:type :zone-map :target :map/odd-even}
     (k :key-s) {:type :zone-step}
     (k :key-t) {:type :tap-tempo}
     (k :m52) {:type :stop-all}}))

(def ^:private c-shape {:items [{:type :preset :preset-id :circle}]})

(defn- c-world-state []
  (let [fx (fn [effect-id id] {:items [{:type :effect :effect-id effect-id :id id :enabled? true}]})]
    (-> (domains/build-initial-state)
        (starter/apply-starter-cue-chains)
        (starter/apply-starter-vibes)
        (assoc-in [:timing :bpm] 120.0)
        (assoc-in [:project :document-id] #uuid "00000000-0000-0000-0000-00000000c0de")
        (assoc-in [:config :vibes :settings :hit-taps-tempo?] false)
        (assoc-in [:config :vibes :settings :max-hold-secs] (quot c-hold-limit-ms 1000))
        ;; No vibe plays a cell a key holds: HIT plays D1 only
        (assoc-in [:config :vibes :library :vibe-1 :hit :cells] [[3 0]])
        (update-in [:chains :cue-chains] merge (zipmap (conj c-held-cues [2 1]) (repeat c-shape)))
        (assoc-in [:chains :effect-chains [1 3]] (fx :scale #uuid "00000000-0000-0000-0000-0000000000f1"))
        (assoc-in [:chains :effect-chains [2 3]] (fx :rotation #uuid "00000000-0000-0000-0000-0000000000f2"))
        (assoc-in [:chains :shows c-show-id] (assoc (model/convert-to-timeline c-shape {}) :name "Walk"))
        (assoc-in [:config :input :trigger-map] c-bindings)
        (update-in [:backend :input :midi] assoc :enabled? true :connected-devices #{c-device})
        (update-in [:backend :input :osc] assoc :enabled? true :server-running? true :listening-port c-osc-port
                   :address-mappings {"/1/fader1" {:type :control-change :control 1}})
        (history/mark-clean))))

(defn- c-new-world
  "The walk's world before its first step: app state, show time, the two
   clocks (the show clock's ms, the wall clock inputs and the pipeline are
   timed by), each control as the hand holds it, the gamepad's stick and
   last poll, the key filter's held keys, the While-held things a click
   started, what each key's last press holds (c-follow-presses) and the
   walk's counts."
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
     :kb-held {}
     :clicked #{}
     :presses {}
     :counts {}
     :trace []}))

(def ^:private c-captured
  "What the input mapper hands the app in a step: its dispatch, captured."
  (volatile! []))

(def ^:private c-caught
  "The press the learn's listener took in a step, with its attempt."
  (volatile! nil))

(defn- c-clear-learn! []
  (some-> (router/learn-listener-id) (router/replace-learn-listener! nil)))

(defn- c-with-input-path
  "(f) with the input router holding only the input mapper, whose dispatch
   is captured (c-captured); the router, the mapper, the learn slot and the
   input store put back after."
  [f]
  (router/clear-handlers!)
  (mapper/set-dispatch-fn! #(vswap! c-captured conj %))
  (mapper/start-mapper!)
  (try
    (f)
    (finally
      (mapper/stop-mapper!)
      (mapper/set-dispatch-fn! nil)
      (c-clear-learn!)
      (router/clear-handlers!)
      (store/clear-continuous-values!))))

(defn- c-fresh
  "(f) on a fresh input path (c-with-input-path's): the learn slot empty,
   the input store clear, nothing captured, and random-uuid counting
   (walk/counting-uuids), so a seed walks the same way each time."
  [f]
  (c-clear-learn!)
  (store/clear-continuous-values!)
  (vreset! c-captured [])
  (vreset! c-caught nil)
  (with-redefs [random-uuid (walk/counting-uuids)]
    (f)))

(defn- c-sync-learn!
  "The learn slot after an :input/sync-learn exchange, as input.learn/sync!
   makes it but without a waiter: the armed attempt's listener takes the
   first press offered to it (a press learn's), into c-caught."
  [{:keys [retire arm]}]
  (router/replace-learn-listener!
   retire
   (when arm
     {:learn-id (:learn-id arm)
      :binding? (not= :observe (:capture arm))
      :offer (fn [e]
               (when (and (nil? @c-caught) (or (input-events/note-on? e) (input-events/trigger? e)))
                 (vreset! c-caught {:attempt arm :input-event e})))})))

(defn- c-clock
  "What the :show-clock/read effect hands on: the clock's beats, or for
   :chase-cell its timecode episode there."
  [world request]
  (if (contains? request :chase-cell)
    {:chase-id (show-time/chase-id (:rt world) (:chase-cell request))}
    {:beats (show-time/global-beats (:rt world)) :running? true :now-ms (long (:wall-ms world))}))

(defn- c-handle
  "world after event through the pipeline (events/ordered-pipeline: :state
   first, then the learn slot's exchange, then the rest in order) at the
   wall clock, and each event it continues with, as the event thread runs
   them. Each event handled goes on :trace as {:event :before :effects}.
   The effects it doesn't run must still be ones events/effects registers:
   in the app cljfx's wrap-effects throws for any other, and so does this,
   so the walk fails on it with its steps."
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
  "event, as the input mapper sent it, timed at t (the wall clock's ms)."
  [event t]
  (cond-> event
    (:input-event event) (assoc-in [:input-event :timestamp] t)
    (contains? event :input-time) (assoc :input-time t)))

(defn- c-flush
  "world after what the input mapper handed on went through the pipeline,
   then the press the learn's listener took, as its waiter sends it
   (:input/learn-captured)."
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
  "world after event, a request to the device worker, and the worker's
   answer to it (answer with the request's id, read in app state at path)."
  [world event path answer]
  (let [world (c-handle world event)
        id (get-in (:state world) path)]
    (cond-> world id (c-handle (assoc answer :request-id id)))))

(defn- c-midi!
  "msg (midi-clj's) to the MIDI input's handler (midi/create-midi-handler),
   which reads MIDI's switch, the connection and the channel filter in app
   state as each message comes."
  [state msg]
  ((midi/create-midi-handler c-device router/dispatch! (constantly (get-in state [:backend :input :midi]))) msg))

(defn- c-osc!
  "msg (osc-clj's) to the OSC server's handler (osc/create-osc-handler),
   which reads OSC's switch and the address mappings, if a server listens
   on the port the controls send to."
  [state msg]
  (let [osc-state (get-in state [:backend :input :osc])]
    (when (and (:server-running? osc-state) (= c-osc-port (:listening-port osc-state)))
      ((osc/create-osc-handler router/dispatch! (constantly osc-state)) msg))))

(defn- c-pad-sample
  "The gamepad as its poll reads it: controller 0 with the walk's buttons
   and stick, or nothing while the gamepad is off."
  [world]
  (if (get-in (:state world) [:backend :input :gamepad :enabled?] true)
    {0 {:buttons {:a (boolean (get-in world [:controls :pad-a :down?]))
                  :x (boolean (get-in world [:controls :pad-x :down?]))
                  :y (boolean (get-in world [:controls :pad-y :down?]))}
        :axes {:left-x (:axis world)}}}
    {}))

(defn- c-poll
  "world after the gamepad's poll: what changed since the last sample to
   the router (gamepad/diff-controller-states)."
  [world]
  (let [sample (c-pad-sample world)]
    (run! router/dispatch! (gamepad/diff-controller-states (:pad-baseline world) sample))
    (assoc world :pad-baseline sample)))

(defn- c-key-filter
  "world after key id goes down (down?) or up, as the key filter hands it
   on (views/key_triggers.clj, keyboard/decide): a bound key's press, or
   any press while a press learn waits (:learn-only?), once until its
   release; the release of a key it handed on as a binding's."
  [world id down?]
  (let [state (:state world)
        owner (get-in world [:kb-held id])
        event (input-events/trigger :keyboard id (if down? :pressed :released))
        attempt (get-in state [:ui :input-learn :active])
        learning (when (and attempt (not= :settings (:owner attempt))) (:capture attempt))]
    (cond
      (not down?) (do (when (= :binding owner) (router/dispatch! event))
                      (update world :kb-held dissoc id))
      (or owner (false? (get-in state [:backend :input :keyboard :enabled?])) (= :continuous learning)) world
      (= :press learning) (do (router/dispatch! (assoc event :learn-only? true))
                              (assoc-in world [:kb-held id] :learn))
      (bindings/bound? state event) (do (router/dispatch! event)
                                        (assoc-in world [:kb-held id] :binding))
      :else world)))

(defn- c-focus-lost
  "world after the main window lost focus: the key filter lets go of every
   key it holds, sending a binding's release."
  [world]
  (doseq [[id owner] (:kb-held world) :when (= :binding owner)]
    (router/dispatch! (input-events/trigger :keyboard id :released)))
  (assoc world :kb-held {}))

(defn- c-key-of
  "The trigger-map key of an input event, as the trigger handler looks it up."
  [{:keys [type source channel note id]}]
  (case type
    (:note-on :note-off) {:source source :channel channel :note note}
    (:trigger :trigger-release) {:source source :id id}
    nil))

(defn- c-released?
  "Did a release of key reach the pipeline in world's step?"
  [world key]
  (boolean (some (fn [{:keys [event]}]
                   (let [e (:input-event event)]
                     (and (= :trigger/input (:event/type event))
                          (or (input-events/note-off? e) (input-events/trigger-release? e))
                          (= key (c-key-of e)))))
                 (:trace world))))

(defn- c-send
  "world after control id's message for its edge (down?), sent the way its
   source sends it, is handled. A MIDI release is a note-off, or a note-on
   at velocity 0 (velocity-0?)."
  [world id down? {:keys [velocity-0?]}]
  (let [{:keys [source channel note] :as key} (get-in c-controls [id :key])
        state (:state world)]
    (c-flush
     (case source
       :midi (do (c-midi! state (cond down? (fixtures/note-on channel note 100)
                                      velocity-0? (fixtures/note-on channel note 0)
                                      :else (fixtures/note-off channel note)))
                 world)
       :osc (do (c-osc! state (fixtures/osc-msg (:id key) (float (if down? 1.0 0.0)))) world)
       :gamepad (c-poll world)
       :keyboard (c-key-filter world (:id key) down?)))))

(defn- c-control
  "world after a step on control id: a bang sends its message; a button
   goes down (:edge :press; down already, it went up on the way and its
   release was lost), up (:edge :release) with its release sent or, with
   lose? for MIDI and OSC, lost, or (no :edge) the other way. :lost? keeps
   whether the app never heard the key go up."
  [world {:keys [id edge lose?] :as step}]
  (let [{:keys [kind key]} (c-controls id)
        down? (get-in world [:controls id :down?])]
    (cond
      (= :bang kind)
      (do (c-osc! (:state world) (fixtures/osc-msg (:id key)))
          (c-flush world))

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
  "world after the unmapped OSC fader moves to value: a press above 0, a
   release at 0 (input/osc.clj), which lose? loses on the way."
  [world {:keys [value lose?]}]
  (let [key (get-in c-controls [:fader :key])
        down? (pos? value)
        world (assoc-in world [:controls :fader :down?] down?)]
    (cond
      down? (do (c-osc! (:state world) (fixtures/osc-msg (:id key) (float value)))
                (assoc-in (c-flush world) [:controls :fader :lost?] false))
      lose? (assoc-in world [:controls :fader :lost?] true)
      :else (let [world (do (c-osc! (:state world) (fixtures/osc-msg (:id key) (float value))) (c-flush world))]
              (assoc-in world [:controls :fader :lost?] (not (c-released? world key)))))))

(defn- c-cc
  "world after a control change: MIDI CC 7, the mapped OSC fader /1/fader1,
   or the gamepad's left stick, at value (0..1)."
  [world {:keys [what value]}]
  (let [state (:state world)]
    (c-flush
     (case what
       :midi (do (c-midi! state (fixtures/control-change 0 7 (Math/round (* 127.0 (double value))))) world)
       :osc (do (c-osc! state (fixtures/osc-msg "/1/fader1" (float value))) world)
       :axis (c-poll (assoc world :axis value))))))

(defn- c-tick
  "world n ticks of the show clock on: show time stepped from the tick's
   app state, its reports handled, then vibe mode's as show-clock/tick!
   sends them (auto-advance's and the watchdog's, with the tick's pulse
   view, each at most every report-interval-ms)."
  [world n]
  (reduce (fn [w _]
            (let [w (-> w (update :show-ms + c-tick-ms) (update :wall-ms + c-tick-ms))
                  state (:state w)
                  wall (long (:wall-ms w))
                  {:keys [runtime reports]} (show-time/step (:rt w) state nil (:show-ms w))
                  stuck (watchdog/due state wall (show-time/pulse-view runtime))
                  report (rotation/due state wall (double (or (get-in state [:timing :bpm]) 120.0)))
                  [vibe-sent vibe-reports] (show-time/due-reports (:vibe-sent runtime) (cond-> (vec stuck) report (conj report))
                                                                  (:show-ms w))]
              (reduce c-handle (assoc w :rt (assoc runtime :vibe-sent vibe-sent)) (concat reports vibe-reports))))
          world
          (range n)))

(defn- c-playing? [state k] (contains? (get-in state [:playback :active-cues]) k))

(defn- c-fx-on? [state cell] (true? (get-in state [:chains :effect-chains cell :active?])))

(defn- c-click
  "world after a click on a cue cell (:grid/trigger-cell) or an effect cell
   (:effects/toggle-cell, which toggles): a While-held one it starts is the
   click's."
  [world {:keys [grid cell]}]
  (let [[col row] cell
        on? (if (= :fx grid) c-fx-on? c-playing?)
        was-on? (on? (:state world) cell)
        world (c-handle world (if (= :fx grid)
                                {:event/type :effects/toggle-cell :col col :row row}
                                {:event/type :grid/trigger-cell :col col :row row}))]
    (cond-> world
      (and (not was-on?) (on? (:state world) cell)) (update :clicked conj [grid cell]))))

(defn- c-pad-holds?
  "Does a Perform pad's press hold role: the engine's hold, or the pulse of
   a press that played nothing (handlers.vibes' :vibe/pointer)?"
  [state role]
  (if-let [held (get-in state [:vibe-runtime :held role])]
    (= :pad (:src held))
    (= :pad (get-in state [:playback :pulses role :src]))))

(defn- c-pad
  "world after a Perform pad of role is pressed, or let go of while its
   press holds the role."
  [world {:keys [role]}]
  (c-handle world {:event/type (if (c-pad-holds? (:state world) role) :vibe/release :vibe/press) :role role :src :pad}))

(defn- c-device-op
  "world after a change of an input source: its switch, its connection or
   port (with the device worker's answer), MIDI's All Notes Off and channel
   filter, the window's focus, or every source back on (:all-on)."
  [world {:keys [op]}]
  (let [osc-at (fn [port] (c-answer (c-handle world {:event/type :input/osc-set-port :port port})
                                    {:event/type :input/osc-start-server} [:backend :input :osc :requests :server]
                                    {:event/type :input/osc-started :server-running? true :port port}))]
    (case op
      :midi-off (c-handle world {:event/type :input/midi-disable})
      :midi-on (c-handle world {:event/type :input/midi-enable})
      :midi-disconnect (c-answer world {:event/type :input/midi-disconnect-device :device-name c-device}
                                 [:backend :input :midi :requests :connections]
                                 {:event/type :input/midi-disconnected :connected-devices #{}})
      :midi-connect (c-answer world {:event/type :input/midi-connect-device :device-name c-device}
                              [:backend :input :midi :requests :connections]
                              {:event/type :input/midi-connected :connected-devices #{c-device}})
      :all-notes-off (do (c-midi! (:state world) (fixtures/control-change 0 123 0))
                         (c-flush world))
      :filter-1 (c-handle world {:event/type :input/midi-set-channel-filter :channels #{1}})
      :filter-all (c-handle world {:event/type :input/midi-set-channel-filter :channels nil})
      :osc-stop (c-answer world {:event/type :input/osc-stop-server} [:backend :input :osc :requests :server]
                          {:event/type :input/osc-stopped})
      :osc-start (osc-at c-osc-port)
      :osc-move (osc-at 9100)
      :osc-off (c-handle world {:event/type :input/osc-disable})
      :osc-on (c-handle world {:event/type :input/osc-enable})
      :pad-off (c-flush (c-poll (c-handle world {:event/type :input/gamepad-disable})))
      :pad-on (c-flush (c-poll (c-handle world {:event/type :input/gamepad-enable})))
      :keys-off (c-handle world {:event/type :input/keyboard-disable})
      :keys-on (c-handle world {:event/type :input/keyboard-enable})
      :focus-lost (c-flush (c-focus-lost world))
      :all-on (reduce #(c-device-op %1 {:op %2}) world [:midi-on :midi-connect :filter-all :osc-start :pad-on :keys-on]))))

(defn- c-locked? [state] (true? (get-in state [:ui :show-lock?])))

(defn- c-take
  "world after step."
  [world {:keys [kind] :as step}]
  (let [state (:state world)]
    (case kind
      :control (c-control world step)
      :fader (c-fader world step)
      :cc (c-cc world step)
      :tick (c-tick world (:ticks step))
      :click (c-click world step)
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
                                 :cell {:event/type :input/clear-cell-triggers :target-action {:type :trigger-cue :target x}}
                                 :key {:event/type :input/remove-trigger :trigger-key (get-in c-controls [x :key])})))
      ;; The bindings as the world began, as an undo would put them back
      ;; (no handler): never while locked, which refuses undo
      :restore (cond-> world (not (c-locked? state)) (assoc-in [:state :config :input :trigger-map] c-bindings))
      :new (c-handle world {:event/type :file/new-project :force? true})
      :open (c-handle world {:event/type :file/project-loaded :file-path "walk.zip" :contents (:files world)})
      :lock (c-handle world {:event/type :vibe/set-show-lock :locked? (not (c-locked? state))})
      :wall (update world :wall-ms + (:ms step)))))

(defn- c-forget-clicks
  "world with only the While-held things a click started that still play."
  [world]
  (let [state (:state world)]
    (update world :clicked #(into #{} (filter (fn [[grid cell]] (if (= :fx grid) (c-fx-on? state cell) (c-playing? state cell)))) %))))

(defn- c-check-held
  "I-1: a While-held cue cell, effect cell or show that plays has a key
   holding it (its momentary activation, the key down or its release lost
   on the way), or a click started it."
  [{:keys [state controls clicked]}]
  (let [activations (get-in state [:trigger-runtime :activations])
        key-holds? (fn [type target]
                     (some (fn [[k action]]
                             (and (= [type target :momentary] ((juxt :type :target :behavior) action))
                                  (let [{:keys [down? lost?]} (get controls (c-control-by-key k))]
                                    (or down? lost?))))
                           activations))]
    (for [[grid type target on?] (concat (for [cell c-held-cues] [:cue :trigger-cue cell (c-playing? state cell)])
                                         (for [cell c-held-fx] [:fx :trigger-effect cell (c-fx-on? state cell)])
                                         [[:show :toggle-show c-show (c-playing? state c-show)]])
          :when (and on? (not (key-holds? type target)) (not (contains? clicked [grid target])))]
      (str "I-1: " (pr-str target) " plays with no key holding it and no click that started it"))))

(defn- c-check-retires
  "I-2: after a step that retired a source's keys (:trigger/retire), none
   of its keys has an activation."
  [trace state]
  (for [source (distinct (keep (fn [{:keys [event]}] (when (= :trigger/retire (:event/type event)) (:source event))) trace))
        [k action] (get-in state [:trigger-runtime :activations])
        :when (= source (:source k))]
    (str "I-2: " (pr-str k) " still holds " (pr-str action) " after " source "'s retire")))

(defn- c-held-by
  "What a press that played holds until its key's release, read off the
   event it sent rather than its binding: the While-held cue cell
   ({:cell}), effect cell ({:fx}) or show ({:show}) its momentary press
   started, a role ({:role}), or nothing ({})."
  [{:keys [event/type col row show-id role] :as event}]
  (case type
    :grid/activate-cell {:cell [col row]}
    :effects/toggle-cell (if (true? (:fx/event event)) {:fx [col row]} {})
    :timeline/play (if (contains? event :from) {:show [:show show-id]} {})
    :vibe/press {:role role}
    {}))

(defn- c-still-held?
  "Does what a key's last press holds (c-held-by) still hold in state, by
   the rule: a While-held cell or show while it plays, a While-held effect
   cell while it is on, a role while an input's press holds it or its
   pulse (the role's hold is an input's, or its pulse is held and an
   input's, whatever else holds the role), BLACKOUT until the key's
   release?"
  [state {:keys [cell fx show role]}]
  (cond
    cell (c-playing? state cell)
    show (c-playing? state show)
    fx (c-fx-on? state fx)
    (= :blackout role) true
    role (let [{:keys [held? src]} (get-in state [:playback :pulses role])]
           (or (= :input (get-in state [:vibe-runtime :held role :src]))
               (and (true? held?) (= :input src))))
    :else false))

(defn- c-follow-presses
  "[presses problems counts] after a step's trace. presses is the walk's
   own record of what each key's last press holds (c-held-by), from the
   event the press sent until the key's release reaches the pipeline, its
   source is retired, or New or Open gives the show another document. I-3
   for each press the pipeline took: while what the key's last press holds
   still holds (c-still-held?), the press plays nothing and the key's
   activation stays (counted :dropped); else it plays the key's binding,
   which becomes its activation (counted :replayed when the key's last
   press held something, c-held-by not {}, that stopped holding without
   its release), or, the key unbound, the activation goes. A watchdog
   report that lets go of a role counts :let-go."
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
         [(into {} (remove #(= (:source event) (:source (key %)))) presses) problems counts]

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
             [(assoc presses k (c-held-by sent))
              (cond-> problems
                (not (and (= bound (:source-trigger sent)) (= bound activation')))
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
  "I-3's bookkeeping: the keys whose last press played and wasn't let go
   of (the walk's record) are the keys with an activation."
  [presses state]
  (let [recorded (set (keys presses))
        activated (set (keys (get-in state [:trigger-runtime :activations])))]
    (when (not= recorded activated)
      [(str "I-3: the walk saw presses of " (pr-str recorded) " unreleased, the app keeps activations of " (pr-str activated))])))

(defn- c-unbound?
  "Is step an input with no binding and no activation for its key in state
   while no learn waits, or a control change (which never reaches the
   pipeline)?"
  [state {:keys [kind id]}]
  (case kind
    :cc true
    (:control :fader) (let [key (get-in c-controls [(if (= :fader kind) :fader id) :key])]
                        (and (nil? (get-in state [:ui :input-learn :active]))
                             (nil? (get-in state [:config :input :trigger-map key]))
                             (nil? (get-in state [:trigger-runtime :activations key]))))
    false))

(defn- c-check-unbound
  "I-4 for an unbound input (c-unbound?): no root of app state changes but
   the trigger runtime, whose activations stay; a control change changes
   nothing."
  [before after cc?]
  (if cc?
    (when-not (identical? before after) ["I-4: a control change changed app state"])
    (let [changed (remove #(identical? (get before %) (get after %))
                          (disj (into (set (keys before)) (keys after)) :trigger-runtime))]
      (cond-> []
        (seq changed) (conj (str "I-4: an unbound input changed " (vec (sort changed))))
        (not (identical? (get-in before [:trigger-runtime :activations]) (get-in after [:trigger-runtime :activations])))
        (conj "I-4: an unbound input changed the activations")))))

(defn- c-one-of [^SplittableRandom rng xs] (nth xs (.nextInt rng (count xs))))

(def ^:private c-control-ids (vec (sort (keys (dissoc c-controls :fader)))))

(def ^:private c-roles [:hit :accent :flash :vibe :blackout])

(def ^:private c-device-ops
  [:midi-off :midi-on :midi-disconnect :midi-connect :all-notes-off :filter-1 :filter-all
   :osc-stop :osc-start :osc-move :osc-off :osc-on :pad-off :pad-on :keys-off :keys-on :focus-lost])

(defn- c-off?
  "Is an input source of state off, or not hearing all its controls: MIDI
   off, disconnected or filtered, OSC off or listening elsewhere, the
   gamepad or the keys off?"
  [state]
  (let [{midi-on? :enabled? :keys [connected-devices channel-filter]} (get-in state [:backend :input :midi])
        {osc-on? :enabled? :keys [server-running? listening-port]} (get-in state [:backend :input :osc])]
    (not (and midi-on? (contains? connected-devices c-device) (nil? channel-filter)
              osc-on? server-running? (= c-osc-port listening-port)
              (not (false? (get-in state [:backend :input :gamepad :enabled?])))
              (not (false? (get-in state [:backend :input :keyboard :enabled?])))))))

(def ^:private c-long-ticks
  "Ticks that take the clock past the hold limit."
  (long (Math/ceil (/ (+ c-hold-limit-ms 500.0) c-tick-ms))))

(defn- c-stuck
  "A key whose release never comes: pressed, its release lost, the clock
   past the hold limit, then pressed again."
  [rng]
  (let [id (c-one-of rng [:m36 :m60 :m64 :c60 :push1 :push3])]
    {:kind :control :id id :edge :press
     :next {:kind :control :id id :edge :release :lose? true
            :next {:kind :tick :ticks c-long-ticks
                   :next {:kind :control :id id :edge :press}}}}))

(defn- c-next-step
  "A random step for world: {:kind … :next?}, a step's :next the step
   after it. Three in ten button presses are taps: the release follows
   within 140 ms. Two in ten MIDI and OSC releases are lost, and a key
   that is down is pressed again now and then: a repeat, as the app sees
   it. A source that is off comes back on, all of them at once, half of
   the time it changes."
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
          (< r 500) {:kind :fader :value (if (< (.nextInt rng 10) 4) 0.0 (/ (inc (.nextInt rng 100)) 100.0))
                     :lose? (< (.nextInt rng 10) 2)}
          (< r 530) {:kind :cc :what (c-one-of rng [:midi :osc :axis]) :value (/ (.nextInt rng 101) 100.0)}
          (< r 640) {:kind :tick :ticks (inc (.nextInt rng 60))}
          (< r 655) (c-stuck rng)
          (< r 705) {:kind :click :grid :cue :cell (if (< (.nextInt rng 10) 8) (c-one-of rng c-held-cues) (c-one-of rng [[2 1] [0 0]]))}
          (< r 730) {:kind :click :grid :fx :cell (c-one-of rng [[1 3] [1 3] [2 3]])}
          (< r 765) {:kind :pad :role (c-one-of rng c-roles)}
          (< r 805) {:kind :device :op (if (and (c-off? state) (.nextBoolean rng)) :all-on (c-one-of rng c-device-ops))}
          (< r 830) {:kind :learn :target (if (.nextBoolean rng)
                                            {:type :vibe :role (c-one-of rng c-roles)}
                                            {:type :trigger-cue :target (c-one-of rng c-held-cues) :behavior :momentary})}
          (< r 835) {:kind :learn-cancel}
          (< r 850) {:kind :clear :what (case (.nextInt rng 3)
                                          0 [:role (c-one-of rng c-roles)]
                                          1 [:cell (c-one-of rng c-held-cues)]
                                          [:key (c-one-of rng c-control-ids)])}
          (< r 865) {:kind :restore}
          (< r 868) (cond-> {:kind :new} (.nextBoolean rng) (assoc :next {:kind :open}))
          (< r 878) {:kind :open}
          (< r 893) {:kind :lock}
          (< r 903) {:kind :wall :ms (c-one-of rng [-3600000 120000])}
          :else {:kind :control :id (c-one-of rng c-control-ids)}))))

(defn- c-take-step
  "[world' problems] after step, dt ms after the one before it."
  [world step dt]
  (try
    (let [world (-> world (update :show-ms + dt) (update :wall-ms + dt) (assoc :trace []))
          before (:state world)
          unbound? (c-unbound? before step)
          world (c-forget-clicks (c-take world step))
          after (:state world)
          [presses press-problems counts] (c-follow-presses (:presses world) (:trace world) (:counts world))]
      [(assoc world :next (:next step) :presses presses :counts counts)
       (concat (c-check-held world)
               (c-check-retires (:trace world) after)
               press-problems
               (c-check-activations presses after)
               (when unbound? (c-check-unbound before after (= :cc (:kind step)))))])
    (catch Throwable e
      [world [(str "exception: " e)]])))

(defn- c-walk
  "{:seed :step :problems :prefix} for the first step that breaks an
   invariant or throws, else {:counts} (c-follow-presses') of the walk."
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
  "nil, or {:step :problems} for the first of the recorded steps that breaks
   an invariant or throws, taken on a new world (for walk/shrink)."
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
  "A problem's invariant, the words before its first colon (\"I-3\"), so a
   shrink keeps to the failure it started from."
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
                           [:let-go "holds the watchdog let go of"]]]
           (is (pos? (get counts k 0)) (str "the default seeds reach no " what))))))))

(deftest every-effect-key-is-registered-test
  ;; c-handle checks it for every event of every step of the walk; here,
  ;; that it does
  (c-with-input-path
   (fn []
     (c-fresh
      (fn []
        (let [world (c-new-world)
              press {:event/type :trigger/input
                     :input-event {:type :note-on :source :midi :channel 0 :note 60 :velocity 1.0 :timestamp 1}}
              handle triggers/handle]
          (with-redefs [triggers/handle (fn [event]
                                          (cond-> (handle event)
                                            (= :trigger/input (:event/type event)) (assoc :a-walk/unregistered true)))]
            (is (thrown-with-msg? clojure.lang.ExceptionInfo #":trigger/input returned :a-walk/unregistered"
                                  (c-handle world press))))
          (is (c-playing? (:state (c-handle world press)) [0 1]) "the registered ones pass")))))))
