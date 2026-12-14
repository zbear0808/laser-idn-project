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
  [[{:event/type :vibe/blackout-on} true false]
   [{:event/type :vibe/press :role :blackout} true false]
   [{:event/type :vibe/pointer :role :blackout :fx/event (latching-mouse MouseEvent/MOUSE_PRESSED)} true false]
   [{:event/type :vibe/pointer :role :blackout :fx/event (latching-mouse MouseEvent/MOUSE_RELEASED)} false true]
   [{:event/type :vibe/release :role :blackout} false true]
   [{:event/type :trigger/input :input-event (latching-note :note-on)} true false]
   [{:event/type :trigger/input :input-event (latching-note :note-off)} false true]
   [{:event/type :idn/stop-multi-streaming} true false]
   [{:event/type :idn/start-multi-streaming} false true]
   [{:event/type :transport/stop} false false]
   [{:event/type :vibe/press :role :hit} false false]
   [{:event/type :vibe/release :role :hit} false false]
   [{:event/type :vibe/pointer :role :hit :fx/event (latching-mouse MouseEvent/MOUSE_PRESSED)} false false]
   [{:event/type :trigger/input :input-event (assoc (latching-note :note-on) :note 61)} false false]])

(deftest engages-test
  (doseq [[event engages? _] latching-rows]
    (is (= engages? (latching/engages? latching-state event)) (pr-str (dissoc event :fx/event)))))

(deftest stamps-test
  (doseq [[event _ stamps?] latching-rows]
    (is (= stamps? (latching/stamps? event)) (pr-str (dissoc event :fx/event)))))

(deftest latching-engages-before-the-event-is-queued-test
  (let [seen (atom [])
        dispatch (latching/latching (fn [event] (swap! seen conj [event (dark-latch/engaged?) (dark-latch/generation)])))
        g0 (dark-latch/generation)]
    (testing "a press engages on the calling thread, before it is passed on"
      (dispatch {:event/type :vibe/press :role :blackout})
      (is (= [{:event/type :vibe/press :role :blackout} true (inc g0)] (peek @seen))))
    (testing "a release goes on stamped with the generation of its dispatch"
      (dispatch {:event/type :vibe/release :role :blackout})
      (is (= [{:event/type :vibe/release :role :blackout :dark-latch/gen (inc g0)} true (inc g0)] (peek @seen))))
    (testing "anything else goes on as it came"
      (dispatch {:event/type :transport/stop})
      (is (= {:event/type :transport/stop} (first (peek @seen)))))))

(defn- latching-blackout?
  []
  (true? (get-in (state/get-raw-state) [:vibe-runtime :blackout?])))

(deftest the-hold-that-brings-the-light-back-releases-the-latch-test
  (state/init-state! (vibe-starter/state))
  (let [dispatch (latching/latching events/event-handler)
        press #(dispatch {:event/type :vibe/press :role :blackout :input-time %})
        release #(dispatch {:event/type :vibe/release :role :blackout :input-time %})]
    (press 1000)
    (is (and (latching-blackout?) (dark-latch/engaged?)) "a press: BLACKOUT on, latched")
    (press 2000)
    (release 2500)
    (is (and (latching-blackout?) (dark-latch/engaged?)) "a tap while on: still both")
    (press 3000)
    (release (+ 3000 engine/restore-hold-ms))
    (is (not (latching-blackout?)) "the hold brings the light back")
    (is (false? (dark-latch/engaged?)) "and releases the latch")
    (testing "a release stamped before a later press leaves the latch on"
      (press 5000)
      (press 6000)
      (let [stamped {:event/type :vibe/release :role :blackout :input-time 7000 :dark-latch/gen (dark-latch/generation)}]
        (dark-latch/engage!)
        (events/event-handler stamped)
        (is (not (latching-blackout?)))
        (is (true? (dark-latch/engaged?)) "the later press's latch stands")))))

(deftest a-bound-key-carries-its-stamp-to-the-release-test
  (state/init-state! (assoc-in (vibe-starter/state) [:config :input :trigger-map latching-key] {:type :vibe :role :blackout}))
  (let [dispatch (latching/latching events/event-handler)
        input #(dispatch {:event/type :trigger/input :input-event (assoc (latching-note %1) :timestamp %2) :time %2})]
    (input :note-on 1000)
    (is (and (latching-blackout?) (dark-latch/engaged?)) "the key's press: BLACKOUT on, latched")
    (input :note-off 1100)
    (input :note-on 2000)
    (input :note-off (+ 2000 engine/restore-hold-ms))
    (is (not (latching-blackout?)) "held a second: the light comes back")
    (is (false? (dark-latch/engaged?)) "the release it played carried the key's stamp")))

(deftest stream-releases-the-latch-stop-streaming-engaged-test
  (is (= {:gen 7} (:output/release-dark-latch
                   (connection/handle {:event/type :idn/start-multi-streaming :state (domains/build-initial-state) :dark-latch/gen 7}))))
  (let [g (dark-latch/engage!)]
    (events/event-handler {:event/type :vibe/release :role :hit :dark-latch/gen g})
    (is (true? (dark-latch/engaged?)) "no release but BLACKOUT's hold and Stream's")))
