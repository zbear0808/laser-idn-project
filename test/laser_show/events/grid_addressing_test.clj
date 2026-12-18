(ns laser-show.events.grid-addressing-test
  "What names a cue or an effect cell keeps naming it across a move, and lets
   go of it when it is cleared. Driven by positional events only, read back by
   slot, so these hold whatever a cell is stored under."
  (:require [clojure.test :refer [deftest is testing use-fixtures]]
            [laser-show.events.core :as events]
            [laser-show.input.events :as input-events]
            [laser-show.state.core :as state]
            [laser-show.state.grid :as grid]
            [laser-show.test-support.starter :as starter]))

(use-fixtures :each (fn [f]
                      (state/init-state! (starter/starter-state))
                      (events/set-dispatch-fn! nil)
                      (f)))

(def ^:private pad {:source :midi :channel 0 :note 36})

(defn- grid-addressing-target
  [state grid slot]
  (grid/key-at state grid slot))

(defn- grid-addressing-slot-of
  [state k]
  (cond
    (grid/key-grid k) (grid/slot-of state k)
    (uuid? k) (or (grid/slot-of state (grid/cue-key k)) (grid/slot-of state (grid/fx-key k)))
    :else k))

(defn- grid-addressing-bind!
  [lookup-key action grid slot]
  (events/write-state! (fn [s]
                         (assoc-in s [:config :input :trigger-map lookup-key]
                                   (assoc action :target (grid-addressing-target s grid slot))))))

(defn- send!
  [event]
  (events/dispatch! event)
  (events/flush!)
  (state/get-raw-state))

(defn- press! []
  (send! {:event/type :trigger/input :input-event (input-events/note-on :midi 0 36 1.0)}))

(defn- release! []
  (send! {:event/type :trigger/input :input-event (input-events/note-off :midi 0 36)}))

(defn- playing-slots
  [s]
  (into {} (map (fn [[k intent]] [(grid-addressing-slot-of s k) (:run intent)]))
        (get-in s [:playback :active-cues])))

(defn- hit-pool
  [s vibe]
  (mapv #(grid-addressing-slot-of s %) (get-in s [:config :vibes :library vibe :hit :cells])))

(defn- bound-slots
  [s]
  (into {} (map (fn [[k action]] [k (grid-addressing-slot-of s (:target action))]))
        (get-in s [:config :input :trigger-map])))

(deftest a-binding-follows-its-cue-across-a-move-test
  (grid-addressing-bind! pad {:type :trigger-cue} :cues [0 0])
  (send! {:event/type :grid/move-cell :from-col 0 :from-row 0 :to-col 3 :to-row 1})
  (is (= {pad [3 1]} (bound-slots (state/get-raw-state))) "the pad names the slot the cue went to")
  (let [s (press!)]
    (is (= #{[3 1]} (set (keys (playing-slots s)))) "the pad plays the moved cue")))

(deftest a-vibe-pool-follows-its-cue-across-a-move-test
  (is (= [[0 0] [1 0] [2 0] [3 0]] (hit-pool (state/get-raw-state) :vibe-1)))
  (let [s (send! {:event/type :grid/move-cell :from-col 0 :from-row 0 :to-col 3 :to-row 1})]
    (is (= [[3 1] [1 0] [2 0] [3 0]] (hit-pool s :vibe-1)) "the pool keeps its order, naming the cue where it is")
    (is (= [[5 0] [7 0]] (hit-pool s :vibe-2)) "another vibe's pool is unchanged")))

(deftest a-playing-cue-keeps-its-run-across-a-move-test
  (let [s (send! {:event/type :grid/trigger-cell :col 0 :row 0})
        run (get (playing-slots s) [0 0])]
    (is (uuid? run))
    (let [s (send! {:event/type :grid/move-cell :from-col 0 :from-row 0 :to-col 3 :to-row 1})]
      (is (= {[3 1] run} (playing-slots s)) "it plays on, the same run, from its new slot")
      (is (= {} (playing-slots (send! {:event/type :grid/trigger-cell :col 3 :row 1})))
          "a press on its new slot stops it"))))

(deftest clearing-a-cell-unbinds-and-unpools-it-test
  (grid-addressing-bind! pad {:type :trigger-cue} :cues [0 0])
  (send! {:event/type :grid/trigger-cell :col 0 :row 0})
  (let [s (send! {:event/type :grid/clear-cell :col 0 :row 0})]
    (is (= {} (bound-slots s)) "the binding goes")
    (is (= [[1 0] [2 0] [3 0]] (hit-pool s :vibe-1)) "the pool lets go of it")
    (is (= {} (playing-slots s)) "it stops"))
  (is (= {} (playing-slots (press!))) "the pad plays nothing"))

(deftest an-effect-binding-follows-its-cell-test
  (let [on? (fn [s slot] (true? (some (fn [[k chain]] (when (= slot (grid-addressing-slot-of s k)) (:active? chain)))
                                      (get-in s [:chains :effect-chains]))))]
    (grid-addressing-bind! pad {:type :trigger-effect :behavior :momentary} :effects [0 3])
    (send! {:event/type :effects/toggle-cell :col 0 :row 3 :fx/event false})
    (let [s (send! {:event/type :effects/move-cell :from-col 0 :from-row 3 :to-col 2 :to-row 2})]
      (is (= {pad [2 2]} (bound-slots s)))
      (is (false? (on? s [2 2]))))
    (testing "held, the pad switches the moved cell on; let go, off"
      (is (true? (on? (press!) [2 2])))
      (is (false? (on? (release!) [2 2]))))))
