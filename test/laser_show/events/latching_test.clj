(ns laser-show.events.latching-test
  (:require [clojure.test :refer [deftest is testing use-fixtures]]
            [laser-show.backend.dark-latch :as dark-latch]
            [laser-show.events.core :as events]
            [laser-show.events.handlers.connection :as connection]
            [laser-show.events.latching :as latching]
            [laser-show.state.core :as state]
            [laser-show.state.domains :as domains]
            [laser-show.test-support.vibe-starter :as vibe-starter]
            [laser-show.vibes.engine :as engine])
  (:import [javafx.scene.input MouseButton MouseEvent]))

(use-fixtures :each (fn [f]
                      (dark-latch/release! (dark-latch/generation))
                      (try (f)
                           (finally (dark-latch/release! (dark-latch/generation))))))

(defn- latching-mouse
  [type]
  (MouseEvent. type 10.0 10.0 10.0 10.0 MouseButton/PRIMARY 1 false false false false
               true false false false false true nil))

(def ^:private latching-key
  {:source :midi :channel 0 :note 60})

(defn- latching-note
  [type]
  {:type type :source :midi :channel 0 :note 60 :timestamp 1})

(def ^:private latching-state
  (assoc-in (domains/build-initial-state) [:config :input :trigger-map latching-key] {:type :vibe :role :blackout}))

(def ^:private latching-rows
  [[{:event/type :vibe/estop-on} :estop false]
   [{:event/type :vibe/press :role :estop} :estop false]
   [{:event/type :vibe/pointer :role :estop :fx/event (latching-mouse MouseEvent/MOUSE_PRESSED)} :estop false]
   [{:event/type :vibe/pointer :role :estop :fx/event (latching-mouse MouseEvent/MOUSE_RELEASED)} nil true]
   [{:event/type :vibe/release :role :estop} nil true]
   [{:event/type :vibe/press :role :blackout} :blackout false]
   [{:event/type :vibe/pointer :role :blackout :fx/event (latching-mouse MouseEvent/MOUSE_PRESSED)} :blackout false]
   [{:event/type :vibe/pointer :role :blackout :fx/event (latching-mouse MouseEvent/MOUSE_RELEASED)} nil false]
   [{:event/type :vibe/release :role :blackout} nil false]
   [{:event/type :trigger/input :input-event (latching-note :note-on)} :blackout false]
   [{:event/type :trigger/input :input-event (latching-note :note-off)} nil false]
   [{:event/type :idn/stop-multi-streaming} :stream false]
   [{:event/type :idn/start-multi-streaming} nil true]
   [{:event/type :transport/stop} nil false]
   [{:event/type :vibe/press :role :hit} nil false]
   [{:event/type :vibe/release :role :hit} nil false]
   [{:event/type :vibe/pointer :role :hit :fx/event (latching-mouse MouseEvent/MOUSE_PRESSED)} nil false]
   [{:event/type :trigger/input :input-event (assoc (latching-note :note-on) :note 61)} nil false]])

(deftest engages-test
  (doseq [[event engages _] latching-rows]
    (is (= engages (latching/engages latching-state event)) (pr-str (dissoc event :fx/event)))))

(deftest stamps-test
  (doseq [[event _ stamps?] latching-rows]
    (is (= stamps? (latching/stamps? event)) (pr-str (dissoc event :fx/event)))))

(deftest latching-engages-before-the-event-is-queued-test
  (let [seen (atom [])
        dispatch (latching/latching (fn [event] (swap! seen conj [event (dark-latch/engaged?) (dark-latch/generation)])))
        g0 (dark-latch/generation)]
    (testing "E-STOP's press engages on the calling thread, before it is passed on"
      (dispatch {:event/type :vibe/press :role :estop})
      (is (= [{:event/type :vibe/press :role :estop} true (inc g0)] (peek @seen))))
    (testing "its release goes on stamped with the generation of its dispatch"
      (dispatch {:event/type :vibe/release :role :estop})
      (is (= [{:event/type :vibe/release :role :estop :dark-latch/gen (inc g0)} true (inc g0)] (peek @seen))))
    (testing "BLACKOUT's press engages too, and goes on with the generation it engaged (R22)"
      (dispatch {:event/type :vibe/press :role :blackout})
      (is (= [{:event/type :vibe/press :role :blackout :dark-latch/blackout (+ 2 g0)} true (+ 2 g0)] (peek @seen))))
    (testing "anything else goes on as it came"
      (dispatch {:event/type :transport/stop})
      (is (= {:event/type :transport/stop} (first (peek @seen)))))))

(defn- latching-rt
  [k]
  (get-in (state/get-raw-state) [:vibe-runtime k]))

(deftest the-hold-that-clears-e-stop-releases-the-latch-test
  (state/init-state! (vibe-starter/state))
  (let [dispatch (latching/latching events/event-handler)
        press #(dispatch {:event/type :vibe/press :role :estop :input-time %})
        release #(dispatch {:event/type :vibe/release :role :estop :input-time %})]
    (press 1000)
    (is (and (latching-rt :estop?) (dark-latch/engaged?)) "a press: E-STOP on, latched")
    (press 2000)
    (release 2500)
    (is (and (latching-rt :estop?) (dark-latch/engaged?)) "a tap while on: still both")
    (press 3000)
    (release (+ 3000 engine/clear-hold-ms))
    (is (not (latching-rt :estop?)) "the hold clears it")
    (is (false? (dark-latch/engaged?)) "and releases the latch")
    (testing "a release stamped before a later press leaves the latch on"
      (press 5000)
      (press 6000)
      (let [stamped {:event/type :vibe/release :role :estop :input-time 7000 :dark-latch/gen (dark-latch/generation)}]
        (dark-latch/engage!)
        (events/event-handler stamped)
        (is (not (latching-rt :estop?)))
        (is (true? (dark-latch/engaged?)) "the later press's latch stands")))))

(deftest a-blackout-press-leaves-its-generation-for-the-show-clock-test
  (state/init-state! (assoc-in (vibe-starter/state) [:config :input :trigger-map latching-key] {:type :vibe :role :blackout}))
  (let [dispatch (latching/latching events/event-handler)
        input #(dispatch {:event/type :trigger/input :input-event (assoc (latching-note %1) :timestamp %2) :time %2})]
    (input :note-on 1000)
    (is (and (latching-rt :blackout?) (dark-latch/engaged?)) "the key's press: BLACKOUT, latched")
    (is (= (dark-latch/generation) (latching-rt :latch-gen)) "its generation, for the show clock (R22)")
    (input :note-off 1100)
    (is (dark-latch/engaged?) "a release releases nothing")
    (input :note-on 2000)
    (is (= (dark-latch/generation) (latching-rt :latch-gen)) "a second press: the same, its own generation")
    (testing "during E-STOP, BLACKOUT leaves its generation, which the show clock keeps until E-STOP is off (R23)"
      (dispatch {:event/type :vibe/estop-on})
      (input :note-on 3000)
      (is (latching-rt :estop?))
      (is (= (dark-latch/generation) (latching-rt :latch-gen))))
    (testing "two presses at once, handled in the other order, leave the newest: an older one could never release the latch"
      (let [queued (atom [])
            press (latching/latching #(swap! queued conj %))]
        (dotimes [_ 2]
          (press {:event/type :vibe/press :role :blackout :input-time 4000}))
        (run! events/event-handler (rseq @queued))
        (is (= (dark-latch/generation) (latching-rt :latch-gen)))))
    (testing "a press its handler plays nothing for still leaves its generation"
      (let [w (latching/wrap-latch-gen (constantly {}))
            s (domains/build-initial-state)]
        (is (= 9 (get-in (w {:event/type :trigger/input :state s :dark-latch/blackout 9}) [:state :vibe-runtime :latch-gen])))
        (is (= {} (w {:event/type :trigger/input :state s})) "none without it")
        (is (= {:dispatch {:event/type :vibe/press :dark-latch/blackout 9}}
               ((latching/wrap-latch-gen (constantly {:dispatch {:event/type :vibe/press}})) {:event/type :x :state s :dark-latch/blackout 9}))
            "passed on to what it dispatches, not written")))))

(deftest stream-releases-the-latch-stop-streaming-engaged-test
  (is (= {:gen 7} (:output/release-dark-latch
                   (connection/handle {:event/type :idn/start-multi-streaming :state (domains/build-initial-state) :dark-latch/gen 7}))))
  (is (not (contains? (connection/handle {:event/type :idn/start-multi-streaming :dark-latch/gen 7
                                          :state (assoc-in (domains/build-initial-state) [:vibe-runtime :estop?] true)})
                      :output/release-dark-latch))
      "during E-STOP Stream releases nothing: E-STOP's clear does")
  (let [g (dark-latch/engage!)]
    (events/event-handler {:event/type :vibe/release :role :hit :dark-latch/gen g})
    (is (true? (dark-latch/engaged?)) "no release but E-STOP's hold and Stream's")))
