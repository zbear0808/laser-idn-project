(ns laser-show.input.events-test
  "Unit tests for the input events system."
  (:require [clojure.test :refer [deftest testing is]]
            [laser-show.input.events :as input-events]
            [laser-show.input.midi :as midi]
            [laser-show.input.osc :as osc]))

(deftest control-change-test
  (testing "Creates valid control change event"
    (let [event (input-events/control-change :midi 0 1 0.5)]
      (is (= :control-change (:type event)))
      (is (= :midi (:source event)))
      (is (= 0 (:channel event)))
      (is (= 1 (:control event)))
      (is (= 0.5 (:value event)))
      (is (number? (:timestamp event)))))
  
  (testing "Clamps values to 0.0-1.0 range"
    (is (= 0.0 (:value (input-events/control-change :midi 0 1 -0.5))))
    (is (= 1.0 (:value (input-events/control-change :midi 0 1 1.5))))))

(deftest note-on-test
  (testing "Creates valid note-on event"
    (let [event (input-events/note-on :midi 0 60 0.8)]
      (is (= :note-on (:type event)))
      (is (= :midi (:source event)))
      (is (= 0 (:channel event)))
      (is (= 60 (:note event)))
      (is (= 0.8 (:velocity event)))))
  
  (testing "Clamps velocity to 0.0-1.0 range"
    (is (= 0.0 (:velocity (input-events/note-on :midi 0 60 -0.1))))
    (is (= 1.0 (:velocity (input-events/note-on :midi 0 60 2.0))))))

(deftest note-off-test
  (testing "Creates valid note-off event"
    (let [event (input-events/note-off :midi 0 60)]
      (is (= :note-off (:type event)))
      (is (= :midi (:source event)))
      (is (= 0 (:channel event)))
      (is (= 60 (:note event)))
      (is (= 0.0 (:velocity event))))))

(deftest trigger-test
  (testing "Creates trigger event for pressed state"
    (let [event (input-events/trigger :keyboard :play :pressed)]
      (is (= :trigger (:type event)))
      (is (= :keyboard (:source event)))
      (is (= :play (:id event)))
      (is (= :pressed (:state event)))))
  
  (testing "Creates trigger-release event for released state"
    (let [event (input-events/trigger :keyboard :play :released)]
      (is (= :trigger-release (:type event)))
      (is (= :released (:state event))))))

(deftest program-change-test
  (testing "Creates valid program change event"
    (let [event (input-events/program-change :midi 0 5)]
      (is (= :program-change (:type event)))
      (is (= :midi (:source event)))
      (is (= 0 (:channel event)))
      (is (= 5 (:program event))))))

(deftest predicate-tests
  (testing "control-change?"
    (is (input-events/control-change? (input-events/control-change :midi 0 1 0.5)))
    (is (not (input-events/control-change? (input-events/note-on :midi 0 60 1.0)))))
  
  (testing "note-on?"
    (is (input-events/note-on? (input-events/note-on :midi 0 60 1.0)))
    (is (not (input-events/note-on? (input-events/note-off :midi 0 60)))))
  
  (testing "note-off?"
    (is (input-events/note-off? (input-events/note-off :midi 0 60)))
    (is (not (input-events/note-off? (input-events/note-on :midi 0 60 1.0)))))
  
  (testing "trigger?"
    (is (input-events/trigger? (input-events/trigger :keyboard :play :pressed)))
    (is (not (input-events/trigger? (input-events/trigger :keyboard :play :released)))))
  
  (testing "trigger-release?"
    (is (input-events/trigger-release? (input-events/trigger :keyboard :play :released)))
    (is (not (input-events/trigger-release? (input-events/trigger :keyboard :play :pressed))))))

(deftest source-predicate-tests
  (testing "midi-event?"
    (is (input-events/midi-event? (input-events/note-on :midi 0 60 1.0)))
    (is (not (input-events/midi-event? (input-events/note-on :keyboard 0 60 1.0)))))
  
  (testing "osc-event?"
    (is (input-events/osc-event? (input-events/control-change :osc 0 1 0.5)))
    (is (not (input-events/osc-event? (input-events/control-change :midi 0 1 0.5)))))
  
  (testing "keyboard-event?"
    (is (input-events/keyboard-event? (input-events/trigger :keyboard :play :pressed)))
    (is (not (input-events/keyboard-event? (input-events/trigger :midi :play :pressed))))))

(deftest matches-test
  (let [event (input-events/note-on :midi 0 60 1.0)]

    (testing "Matches by multiple keys"
      (is (input-events/matches? event {:type :note-on :source :midi :channel 0}))) 

    (testing "Empty pattern matches everything"
      (is (input-events/matches? event {})))))

(deftest event-id-test
  (testing "Control change event ID"
    (let [event (input-events/control-change :midi 0 1 0.5)]
      (is (= [:midi :control-change 0 1] (input-events/event-id event)))))
  
  (testing "Note event ID"
    (let [event (input-events/note-on :midi 0 60 1.0)]
      (is (= [:midi :note 0 60] (input-events/event-id event)))))
  
  (testing "Trigger event ID"
    (let [event (input-events/trigger :keyboard :play :pressed)]
      (is (= [:keyboard :trigger :play] (input-events/event-id event))))))

(deftest midi-to-normalized-test
  (testing "Converts MIDI values correctly"
    (is (= 0.0 (input-events/midi-to-normalized 0)))
    (is (= 1.0 (input-events/midi-to-normalized 127)))
    (is (< 0.49 (input-events/midi-to-normalized 64) 0.51))))

(deftest normalized-to-midi-test
  (testing "Converts normalized values correctly"
    (is (= 0 (input-events/normalized-to-midi 0.0)))
    (is (= 127 (input-events/normalized-to-midi 1.0)))
    (is (= 63 (input-events/normalized-to-midi 0.5)))))

(deftest scale-value-test
  (testing "Scales values to target range"
    (is (= 0.0 (input-events/scale-value 0.0 0.0 100.0)))
    (is (= 100.0 (input-events/scale-value 1.0 0.0 100.0)))
    (is (= 50.0 (input-events/scale-value 0.5 0.0 100.0)))
    (is (= -50.0 (input-events/scale-value 0.5 -100.0 0.0)))))

(deftest unscale-value-test
  (testing "Unscales values from range to normalized"
    (is (= 0.0 (input-events/unscale-value 0.0 0.0 100.0)))
    (is (= 1.0 (input-events/unscale-value 100.0 0.0 100.0)))
    (is (= 0.5 (input-events/unscale-value 50.0 0.0 100.0)))))

(deftest midi-msg->event-normalization-test
  (testing "MIDI CC messages normalized to 0.0-1.0 float range"
    (let [msg-min {:status 176 :channel 0 :data1 1 :data2 0}
          evt-min (midi/midi-msg->event msg-min)]
      (is (= :control-change (:type evt-min)))
      (is (= :midi (:source evt-min)))
      (is (= 0 (:channel evt-min)))
      (is (= 1 (:control evt-min)))
      (is (= 0.0 (:value evt-min))))

    (let [msg-mid {:status 176 :channel 0 :data1 1 :data2 64}
          evt-mid (midi/midi-msg->event msg-mid)]
      (is (= :control-change (:type evt-mid)))
      (is (= :midi (:source evt-mid)))
      (is (< 0.503 (:value evt-mid) 0.505)))

    (let [msg-max {:status 176 :channel 0 :data1 1 :data2 127}
          evt-max (midi/midi-msg->event msg-max)]
      (is (= :control-change (:type evt-max)))
      (is (= :midi (:source evt-max)))
      (is (= 1.0 (:value evt-max))))

    (let [msg-kw {:status :control-change :channel 2 :data1 7 :data2 127}
          evt-kw (midi/midi-msg->event msg-kw)]
      (is (= :control-change (:type evt-kw)))
      (is (= 2 (:channel evt-kw)))
      (is (= 7 (:control evt-kw)))
      (is (= 1.0 (:value evt-kw))))))

(deftest osc-msg->events-normalization-and-path-test
  (testing "Mapped OSC faders preserve address path and produce normalized control-change"
    (doseq [[raw-val expected] [[0.0 0.0] [0.5 0.5] [1.0 1.0]]]
      (let [events (osc/osc-msg->events {:path "/fader1" :args [raw-val]} osc/default-mappings)
            evt (first events)]
        (is (= 1 (count events)))
        (is (= :control-change (:type evt)))
        (is (= :osc (:source evt)))
        (is (= 1 (:control evt)))
        (is (= "/fader1" (:path evt)))
        (is (= expected (:value evt))))))

  (testing "Unmapped float messages produce address triggers that keep the path and value"
    (doseq [[raw-val expected expected-type] [[0.0 0.0 :trigger-release]
                                              [0.5 0.5 :trigger]
                                              [1.0 1.0 :trigger]]]
      (let [events (osc/osc-msg->events {:path "/custom/fader" :args [raw-val]} {})
            evt (first events)]
        (is (= 1 (count events)))
        (is (= expected-type (:type evt)))
        (is (= :osc (:source evt)))
        (is (= "/custom/fader" (:id evt)))
        (is (= "/custom/fader" (:path evt)))
        (is (= expected (:value evt)))))))
