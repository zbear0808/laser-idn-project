(ns laser-show.events.one-at-a-time-test
  "A grid column's cues by every way a press comes in: a plain column layers
   them, each press adding its cue to what plays; a one-at-a-time column
   plays one, a press letting go of the others there in the same event. One
   test per contract row, O1 to O16, through the real pipeline with each
   :dispatch run inline."
  (:require [clojure.test :refer [deftest is testing]]
            [laser-show.events.core :as events]
            [laser-show.events.show-lock :as show-lock]
            [laser-show.input.events :as input-events]
            [laser-show.input.fixtures :as input-fixtures]
            [laser-show.input.gamepad :as gamepad]
            [laser-show.input.mapper :as input-mapper]
            [laser-show.input.midi :as midi]
            [laser-show.input.osc :as osc]
            [laser-show.input.router :as router]
            [laser-show.state.core :as state]
            [laser-show.state.domains :as domains]
            [laser-show.state.grid :as grid]
            [laser-show.state.history :as history]
            [laser-show.test-support.grid :as tg]
            [laser-show.test-support.pipeline :as pipeline]
            [laser-show.timeline.playback :as playback]
            [laser-show.timeline.shows :as shows]
            [laser-show.vibes.engine :as engine])
  (:import [javafx.scene.input MouseButton MouseEvent]))

(def ^:private oat-circle {:type :preset :preset-id :circle :enabled? true})

(def ^:private oat-device "Pads")

(def ^:private oat-bindings
  {:a {:key {:source :keyboard :id :a} :keyboard :a}
   :b {:key {:source :keyboard :id :b} :keyboard :b}
   :n36 {:key {:source :midi :device oat-device :channel 0 :note 36} :note 36}
   :n37 {:key {:source :midi :device oat-device :channel 0 :note 37} :note 37}
   :osc-a {:key {:source :osc :id "/oat/a"} :osc "/oat/a"}
   :osc-b {:key {:source :osc :id "/oat/b"} :osc "/oat/b"}
   :pad-a {:key {:source :gamepad :id [0 :a]} :gamepad :a}})

(defn- oat-world
  [trigger-map]
  (-> (domains/build-initial-state)
      (assoc-in [:timing :bpm] 120.0)
      (tg/set-cues {[2 0] {:items [oat-circle] :trigger-mode :toggle}
                    [2 1] {:items [oat-circle] :trigger-mode :toggle}
                    [2 2] {:items [oat-circle] :trigger-mode :retrigger}
                    [5 0] {:items [oat-circle] :trigger-mode :toggle}
                    [5 1] {:items [oat-circle] :trigger-mode :toggle}})
      (assoc-in [:config :input :trigger-map]
                (into {} (map (fn [[k target]] [(get-in oat-bindings [k :key]) {:type :trigger-cue :target target}]))
                      trigger-map))
      (history/mark-clean)))

(defn- oat-lit
  []
  (let [s (state/get-raw-state)]
    (if (true? (get-in s [:playback :playing?]))
      (into #{} (map #(or (grid/slot-of s %) %)) (keys (get-in s [:playback :active-cues])))
      #{})))

(defn- oat-with-inputs
  [world f]
  (state/init-state! (domains/build-initial-state))
  (events/write-state! (constantly world))
  (input-mapper/set-dispatch-fn! events/dispatch!)
  (input-mapper/start-mapper!)
  (try
    (f)
    (finally
      (input-mapper/stop-mapper!)
      (input-mapper/set-dispatch-fn! nil))))

(defn- oat-press!
  [binding]
  (let [{:keys [keyboard note osc]} (get oat-bindings binding)]
    (cond
      keyboard (do (router/dispatch! (input-events/trigger :keyboard keyboard :pressed))
                   (router/dispatch! (input-events/trigger :keyboard keyboard :released)))
      note (let [handler (midi/create-midi-handler oat-device router/dispatch!
                                                   (constantly {:enabled? true :connected-devices #{oat-device}}))]
             (handler (input-fixtures/note-on 0 note 100))
             (handler (input-fixtures/note-off 0 note)))
      osc ((osc/create-osc-handler router/dispatch! (constantly {:enabled? true :address-mappings {}}))
           (input-fixtures/osc-msg osc)))
    (events/flush!)))

(defn- oat-click!
  [col row]
  (events/dispatch! {:event/type :grid/trigger-cell :col col :row row})
  (events/flush!))

(deftest a-plain-column-layers-test
  (testing "two clicks in one column: both play"
    (oat-with-inputs (oat-world {})
                     (fn []
                       (oat-click! 2 0)
                       (oat-click! 2 1)
                       (is (= #{[2 0] [2 1]} (oat-lit))))))
  (doseq [[way a b] [["a key" :a :b] ["a MIDI note" :n36 :n37] ["an OSC message" :osc-a :osc-b]]]
    (testing (str way " on A3, then on B3: both play")
      (oat-with-inputs (oat-world {a (tg/ck 2 0) b (tg/ck 2 1)})
                       (fn []
                         (oat-press! a)
                         (is (= #{[2 0]} (oat-lit)))
                         (oat-press! b)
                         (is (= #{[2 0] [2 1]} (oat-lit))))))))

(def ^:private oat-doc #uuid "00000000-0000-0000-0000-0000000000a7")

(def ^:private oat-show-id #uuid "00000000-0000-0000-0000-0000000000a5")

(def ^:private oat-show-key (shows/play-key oat-show-id))

(def ^:private oat-timeline
  {:editor-type :timeline
   :tracks [{:id :t :type :track}]
   :items [(assoc oat-circle :id :a :track-id :t :effects [] :timeline/start 0.0 :timeline/duration 64.0)]
   :timeline/tempo-bpm 120.0
   :timeline/length 16.0})

(def ^:private oat-vibe
  {:id :vibe-1 :name "Shapes" :color "#4A90D9" :allow-audience? false
   :hit {:cells [(tg/ck 2 1)] :select :shuffle :mode :decay :beats 1.0}
   :accent {:cells [] :select :shuffle :mode :decay :beats 2.0}
   :flash {:cue nil :fx [] :solo? false}
   :bed nil :fx []})

(defn- oat-one-world
  ([] (oat-one-world {}))
  ([trigger-map]
   (-> (oat-world trigger-map)
       (assoc-in [:grid :one-at-a-time] #{2})
       (assoc-in [:project :document-id] oat-doc)
       (assoc-in [:chains :shows] {oat-show-id (assoc oat-timeline :name "Show")})
       (update-in [:config :vibes] assoc :order [:vibe-1] :next-id 2 :library {:vibe-1 oat-vibe})
       (history/mark-clean))))

(defn- oat-run
  ([state events] (oat-run state events 1000))
  ([state events t0]
   (first (reduce (fn [[s t] e] [(pipeline/run-event s e {:time t}) (inc t)])
                  [state t0]
                  events))))

(defn- oat-click [col row] {:event/type :grid/trigger-cell :col col :row row})

(defn- oat-press [role] {:event/type :vibe/press :role role :src :pad})

(defn- oat-release [role] {:event/type :vibe/release :role role :src :pad})

(defn- oat-set [col on?] {:event/type :grid/set-one-at-a-time :col col :on? on?})

(defn- oat-slots
  [s]
  (into #{} (map #(or (grid/slot-of s %) %)) (keys (get-in s [:playback :active-cues]))))

(defn- oat-lit-in
  [s]
  (if (true? (get-in s [:playback :playing?])) (oat-slots s) #{}))

(defn- oat-held-in
  [s]
  (if (true? (get-in s [:playback :playing?])) #{} (oat-slots s)))

(defn- oat-run-id
  [s slot]
  (get-in s [:playback :active-cues (tg/k slot) :run]))

(defn- oat-inputs
  [binding pressed?]
  (let [{:keys [keyboard note osc gamepad]} (get oat-bindings binding)
        sent (atom [])]
    (cond
      keyboard (swap! sent conj (input-events/trigger :keyboard keyboard (if pressed? :pressed :released)))
      note ((midi/create-midi-handler oat-device #(swap! sent conj %)
                                      (constantly {:enabled? true :connected-devices #{oat-device}}))
            (if pressed? (input-fixtures/note-on 0 note 100) (input-fixtures/note-off 0 note)))
      osc ((osc/create-osc-handler #(swap! sent conj %) (constantly {:enabled? true :address-mappings {}}))
           (input-fixtures/osc-msg osc (float (if pressed? 1.0 0.0))))
      gamepad (swap! sent into (gamepad/diff-controller-states {0 {:buttons {gamepad (not pressed?)} :axes {}}}
                                                               {0 {:buttons {gamepad pressed?} :axes {}}})))
    (mapv (fn [e] {:event/type :trigger/input :input-event e}) @sent)))

(deftest o01-a-press-in-an-idle-column-test
  (let [s (oat-run (oat-one-world) [(oat-click 2 0)])]
    (is (= #{[2 0]} (oat-lit-in s)))))

(deftest o02-a-press-lets-go-of-its-column-in-the-same-event-test
  (let [before (oat-run (oat-one-world) [(oat-click 2 0) (oat-click 5 0)])
        x-run (oat-run-id before [5 0])
        effects (pipeline/event-effects before (oat-click 2 1))
        after (:state effects)]
    (is (= #{[2 0] [5 0]} (oat-lit-in before)))
    (is (= #{[2 1] [5 0]} (oat-lit-in after)) "A3 stopped by the event that starts B3; A6 kept")
    (is (nil? (:dispatch effects)) "one event: no follow-up does the stop")
    (is (= x-run (oat-run-id after [5 0])) "A6's run goes on")
    (is (= (tg/ck 2 1) (get-in after [:playback :active-cell])))))

(deftest o03-toggle-stops-the-columns-cue-test
  (let [s (oat-run (oat-one-world) [(oat-click 2 1) (oat-click 2 1)])]
    (is (= {} (get-in s [:playback :active-cues])))
    (is (false? (get-in s [:playback :playing?])))))

(deftest o04-retrigger-restarts-alone-test
  (let [once (oat-run (oat-one-world) [(oat-click 2 1) (oat-click 2 2)])
        twice (oat-run once [(oat-click 2 2)] 2000)]
    (is (= #{[2 2]} (oat-lit-in once)))
    (is (= #{[2 2]} (oat-lit-in twice)))
    (is (not= (oat-run-id once [2 2]) (oat-run-id twice [2 2])) "a new run")))

(defn- oat-held-binding-world
  []
  (assoc-in (oat-one-world {:n36 (tg/ck 2 0)})
            [:config :input :trigger-map (get-in oat-bindings [:n36 :key]) :behavior] :momentary))

(deftest o05-while-held-replaces-then-its-release-darkens-the-column-test
  (let [lit (oat-run (oat-held-binding-world) [(oat-click 2 2)])
        on (oat-run lit (oat-inputs :n36 true) 2000)
        off (oat-run on (oat-inputs :n36 false) 3000)]
    (is (= #{[2 2]} (oat-lit-in lit)))
    (is (= #{[2 0]} (oat-lit-in on)) "the note-on replaces C3")
    (is (= {} (get-in off [:playback :active-cues])) "the note-off stops A3, and C3 doesn't come back (Q3 A)")))

(defn- oat-mouse
  [type]
  (MouseEvent. type 0.0 0.0 0.0 0.0 MouseButton/PRIMARY 1 false false false false true false false false false false nil))

(deftest o05-a-held-cues-pad-replaces-then-its-release-darkens-the-column-test
  (let [world (tg/assoc-cue-in (oat-one-world) [2 0] [:trigger-mode] :held)
        lit (oat-run world [(oat-click 2 2)])
        pointer (fn [type] {:event/type :grid/pointer :col 2 :row 0 :fx/event (oat-mouse type)})
        on (oat-run lit [(pointer MouseEvent/MOUSE_PRESSED)] 2000)
        off (oat-run on [(pointer MouseEvent/MOUSE_RELEASED)] 3000)]
    (is (= #{[2 0]} (oat-lit-in on)) "the pad's press replaces C3")
    (is (= {} (get-in off [:playback :active-cues])) "its release stops A3")))

(deftest o06-a-key-an-osc-message-and-a-gamepad-button-as-a-click-test
  (doseq [binding [:a :osc-a :pad-a]]
    (let [world (oat-one-world {binding (tg/ck 2 0)})
          lit (oat-run world [(oat-click 2 2) (oat-click 5 0)])
          s (oat-run lit (concat (oat-inputs binding true) (oat-inputs binding false)) 2000)]
      (is (= #{[2 0] [5 0]} (oat-lit-in s)) (str binding ": A3 alone in column 3")))))

(deftest o07-a-start-after-blackout-lets-go-of-its-column-test
  (let [dark (oat-run (oat-one-world) [(oat-click 2 1) (oat-click 5 0) (oat-press :blackout)])
        s (oat-run dark [(oat-click 2 0)] 2000)]
    (is (= #{[2 1] [5 0]} (oat-held-in dark)))
    (is (true? (get-in dark [:vibe-runtime :blackout?])))
    (is (= #{[2 0] [5 0]} (oat-lit-in s)) "B3 let go though held; A6 comes back")
    (is (false? (get-in s [:vibe-runtime :blackout?])))))

(deftest o08-starts-during-estop-wait-alone-in-their-column-test
  (let [dark (oat-run (oat-one-world) [(oat-click 5 0) (oat-press :estop)])
        a (oat-run dark [(oat-click 2 0)] 2000)
        b (oat-run a [(oat-click 2 1)] 2001)
        cleared (oat-run b [(oat-press :estop) (assoc (oat-release :estop) :time (+ 3000 engine/clear-hold-ms))] 3000)]
    (is (= #{[2 0]} (oat-held-in a)))
    (is (= #{[2 1]} (oat-held-in b)) "B3 lets go of A3, and waits held")
    (is (true? (get-in b [:vibe-runtime :estop?])))
    (is (= {} (get-in cleared [:playback :active-cues])) "the clear lets go of every cue")))

(deftest o09-hit-keeps-its-own-rules-test
  (let [s (oat-run (oat-one-world) [(oat-click 2 0) (oat-press :hit) (oat-release :hit)])]
    (is (= #{[2 0] [2 1]} (oat-lit-in s)) "HIT doesn't stop A3 (Q2 A)")))

(deftest o10-a-grid-press-stops-a-vibes-cue-in-its-column-test
  (let [hit (oat-run (oat-one-world) [(oat-click 2 0) (oat-press :hit)])
        s (oat-run hit [(oat-click 2 2)] 1002)
        released (oat-run s [(oat-release :hit)] 1003)
        again (oat-run released [(oat-press :hit)] 3000)]
    (is (= (tg/ck 2 1) (get-in hit [:vibe-runtime :voices :hit :cell])))
    (is (= #{[2 2]} (oat-lit-in s)) "C3 alone: the HIT's cue stopped with A3")
    (is (= [(tg/ck 2 2)] (keys (get-in released [:playback :active-cues])))
        "the HIT's quick release finds its voice forgotten: it marks no intent on B3")
    (is (nil? (get-in released [:vibe-runtime :voices :hit])))
    (is (= #{[2 2] [2 1]} (oat-lit-in again)) "the next HIT plays its pick beside C3")))

(deftest o11-a-press-stops-a-chased-column-mate-for-its-episode-test
  (let [chasing (assoc oat-timeline :timeline/chase :mtc :timeline/tc-start 0.0)
        world (-> (oat-one-world)
                  (tg/with-cue [2 2] chasing)
                  (assoc :playback {:playing? true :active-cues {(tg/ck 2 2) {:chasing? true :timeline? true :chase-id 4}}}))
        s (oat-run world [(oat-click 2 0)])
        report {:event/type :show-clock/apply-chase :cell (tg/ck 2 2) :active? true :document-id oat-doc
                :source-version (playback/source-version s (tg/ck 2 2)) :expected-owner :none
                :chase-id 4 :clock {:chase-id 4}}
        after (oat-run s [report] 2000)]
    (is (= #{[2 0]} (oat-lit-in s)))
    (is (= {(tg/ck 2 2) 4} (get-in s [:playback :chase-stopped])))
    (is (= #{[2 0]} (oat-lit-in after)) "episode 4 isn't drawn again")))

(deftest o11b-a-toggle-that-re-arms-timecode-leaves-its-column-mates-test
  (let [chasing (assoc oat-timeline :timeline/chase :mtc :timeline/tc-start 0.0)
        world (-> (oat-one-world)
                  (tg/with-cue [2 2] chasing)
                  (assoc :playback {:playing? true :active-cues {} :chase-stopped {(tg/ck 2 2) 4}}))
        lit (oat-run world [(oat-click 2 0)])
        armed (oat-run lit [(oat-click 2 2)] 2000)
        report {:event/type :show-clock/apply-chase :cell (tg/ck 2 2) :active? true :document-id oat-doc
                :source-version (playback/source-version armed (tg/ck 2 2)) :expected-owner :none
                :chase-id 4 :clock {:chase-id 4}}
        after (oat-run armed [report] 3000)]
    (is (= #{[2 0]} (oat-lit-in lit)))
    (is (= {} (get-in armed [:playback :chase-stopped])) "the Toggle re-arms C3 for timecode")
    (is (= #{[2 0]} (oat-lit-in armed)) "and stops no column-mate: it starts nothing")
    (is (= #{[2 0] [2 2]} (oat-lit-in after)) "timecode lights C3 beside A3: a re-arm leaves two cues in the column")))

(deftest o12-a-show-is-in-no-column-test
  (let [s (oat-run (oat-one-world) [{:event/type :shows/play :show-id oat-show-id} (oat-click 2 0)])]
    (is (= #{oat-show-key [2 0]} (oat-lit-in s)))))

(deftest o13-a-plain-column-layers-test
  (let [s (oat-run (oat-one-world) [(oat-click 5 0) (oat-click 5 1)])]
    (is (= #{[5 0] [5 1]} (oat-lit-in s)))))

(deftest o14-show-lock-refuses-the-switch-not-the-presses-test
  (let [locked (assoc-in (oat-one-world) [:ui :show-lock?] true)
        s (oat-run locked [(oat-set 5 true)])
        pressed (oat-run locked [(oat-click 2 0) (oat-click 5 0) (oat-click 2 1)])]
    (is (contains? show-lock/blocked-events :grid/set-one-at-a-time))
    (is (= #{2} (get-in s [:grid :one-at-a-time])) "refused")
    (is (= "Show lock is on: Set One at a Time refused. Unlock it on the Perform tab" (get-in s [:ui :notice :text])))
    (is (= #{[2 1] [5 0]} (oat-lit-in pressed)) "the rule still acts under the lock")))

(deftest o15-the-switch-its-undo-and-redo-stop-nothing-test
  (let [lit (oat-run (oat-one-world) [(oat-click 2 0) (oat-click 5 1)])
        on (oat-run lit [(oat-set 5 true)] 2000)
        undone (oat-run on [{:event/type :edit/undo}] 3000)
        redone (oat-run undone [{:event/type :edit/redo}] 4000)]
    (is (= [#{2 5} #{2} #{2 5}] (mapv #(get-in % [:grid :one-at-a-time]) [on undone redone])))
    (is (= ["Set One at a Time"] (pipeline/undo-labels on)))
    (doseq [s [on undone redone]]
      (is (= (get-in lit [:playback :active-cues]) (get-in s [:playback :active-cues]))))))

(deftest o16-switching-a-column-on-leaves-its-cues-until-the-next-press-test
  (let [lit (oat-run (assoc-in (oat-one-world) [:grid :one-at-a-time] #{}) [(oat-click 5 1) (oat-click 2 0) (oat-click 2 1)])
        on (oat-run lit [(oat-set 2 true)] 2000)
        moved (oat-run on [{:event/type :grid/move-cell :from-col 5 :from-row 1 :to-col 2 :to-row 3}] 2500)
        s (oat-run moved [(oat-click 2 2)] 3000)]
    (is (= #{[2 0] [2 1] [5 1]} (oat-lit-in on)) "switching it on stops nothing")
    (is (= #{[2 0] [2 1] [2 3]} (oat-lit-in moved)) "a lit cue moved into the column stops nothing: all three stay lit")
    (is (= #{[2 2]} (oat-lit-in s)) "the next press lets go of all three")))
