(ns laser-show.input.midi-test
  (:require [clojure.test :refer [deftest testing is]]
            [laser-show.input.fixtures :as input-fixtures]
            [laser-show.input.midi :as midi]
            [laser-show.input.midi-clock :as midi-clock]
            [laser-show.input.mtc :as mtc]
            [laser-show.input.timecode-hub :as timecode-hub]))

(deftest fixture-shape-test
  (testing "midi-clj leaves :status nil above channel 0, which is why we read :command"
    (is (nil? (:status (input-fixtures/note-on 1 60 100))))
    (is (= :note-on (:command (input-fixtures/note-on 1 60 100))))))

(deftest note-on-all-channels-test
  (doseq [ch [0 1 15]]
    (testing (str "note-on on channel " ch)
      (let [event (midi/midi-msg->event (input-fixtures/note-on ch 60 100))]
        (is (= :note-on (:type event)))
        (is (= :midi (:source event)))
        (is (= ch (:channel event)))
        (is (= 60 (:note event)))
        (is (< 0.78 (:velocity event) 0.79))))))

(deftest note-off-test
  (doseq [ch [0 1 15]]
    (testing (str "note-off on channel " ch)
      (let [event (midi/midi-msg->event (input-fixtures/note-off ch 48))]
        (is (= :note-off (:type event)))
        (is (= ch (:channel event)))
        (is (= 48 (:note event))))))
  (testing "note-on with velocity 0 is a note-off"
    (let [event (midi/midi-msg->event (input-fixtures/note-on 5 48 0))]
      (is (= :note-off (:type event)))
      (is (= 5 (:channel event))))))

(deftest control-change-test
  (doseq [ch [0 1 15]]
    (testing (str "CC on channel " ch)
      (let [event (midi/midi-msg->event (input-fixtures/control-change ch 7 127))]
        (is (= :control-change (:type event)))
        (is (= ch (:channel event)))
        (is (= 7 (:control event)))
        (is (= 1.0 (:value event)))))))

(deftest program-change-test
  (let [event (midi/midi-msg->event (input-fixtures/program-change 9 3))]
    (is (= :program-change (:type event)))
    (is (= 9 (:channel event)))
    (is (= 3 (:program event)))))

(deftest unhandled-message-test
  (is (nil? (midi/midi-msg->event
             (input-fixtures/midi-msg (input-fixtures/short-message javax.sound.midi.ShortMessage/PITCH_BEND 0 0 64))))))

(deftest hand-built-numeric-status-test
  (testing "numeric status bytes still decode, including the channel nibble"
    (let [event (midi/midi-msg->event {:status 0x93 :note 60 :velocity 100})]
      (is (= :note-on (:type event)))
      (is (= 3 (:channel event))))))

(deftest handler-channel-filter-test
  (let [sent (atom [])
        state (atom {:enabled? true :channel-filter #{2} :connected-devices #{"Test Device"}})
        handler (midi/create-midi-handler "Test Device" #(swap! sent conj %) #(deref state))]
    (handler (input-fixtures/note-on 2 60 100))
    (handler (input-fixtures/note-on 3 60 100))
    (is (= [2] (mapv :channel @sent)))
    (swap! state assoc :enabled? false)
    (handler (input-fixtures/note-on 2 61 100))
    (is (= 1 (count @sent)))))

(deftest handler-events-name-their-input-test
  (let [sent (atom [])
        handler (midi/create-midi-handler "APC40 mkII" #(swap! sent conj %)
                                          (constantly {:enabled? true :connected-devices #{"APC40 mkII"}}))]
    (handler (input-fixtures/note-on 0 36 127))
    (handler (input-fixtures/note-off 0 36))
    (handler (input-fixtures/control-change 0 7 64))
    (is (= [{:type :note-on :source :midi :device "APC40 mkII" :channel 0 :note 36 :velocity 1.0}
            {:type :note-off :source :midi :device "APC40 mkII" :channel 0 :note 36 :velocity 0.0}]
           (mapv #(dissoc % :timestamp) (take 2 @sent))))
    (is (= "APC40 mkII" (:device (nth @sent 2))) "a CC too")))

(defn- fake-midi-in
  [calls]
  {:name "Test Device"
   :transmitter (reify javax.sound.midi.Transmitter
                  (setReceiver [_ r] (swap! calls conj [:set-receiver r]))
                  (getReceiver [_] nil)
                  (close [_] (swap! calls conj :close-transmitter)))
   :device (reify javax.sound.midi.MidiDevice
             (isOpen [_] true)
             (close [_] (swap! calls conj :close-device)))})

(deftest close-input-detaches-and-closes-test
  (let [calls (atom [])]
    (midi/close-input! (fake-midi-in calls))
    (is (= [[:set-receiver nil] :close-transmitter :close-device] @calls))))

(deftest open-input-test
  (let [calls (atom [])
        source (input-fixtures/midi-source "Test Device" calls)
        sent (atom [])
        midi-in (midi/open-input! source #(swap! sent conj (:note %)) (fn [_]))]
    (testing "the device opened, a transmitter of its own, and our receiver on it"
      (is (= [:open :get-transmitter [:set-receiver (:receiver midi-in)]] @calls))
      (is (some? (:receiver midi-in))))
    (testing "what the device sends comes to the handler, real-shaped"
      (input-fixtures/send-midi! source (input-fixtures/short-message javax.sound.midi.ShortMessage/NOTE_ON 0 60 100))
      (is (= [60] @sent)))
    (testing "closed, nothing comes any more"
      (midi/close-input! midi-in)
      (input-fixtures/send-midi! source (input-fixtures/short-message javax.sound.midi.ShortMessage/NOTE_ON 0 61 100))
      (is (= [60] @sent))))
  (testing "a device that won't give a transmitter is closed again, and the error thrown"
    (let [calls (atom [])
          source (assoc (input-fixtures/midi-source "Busy" calls)
                        :device (reify javax.sound.midi.MidiDevice
                                  (isOpen [_] false)
                                  (open [_] (swap! calls conj :open))
                                  (getTransmitter [_] (throw (javax.sound.midi.MidiUnavailableException. "busy")))
                                  (close [_] (swap! calls conj :close-device))))]
      (is (thrown-with-msg? javax.sound.midi.MidiUnavailableException #"busy"
                            (midi/open-input! source (fn [_]) (fn [_]))))
      (is (= [:open :close-device] @calls)))))

(deftest find-device-test
  (let [sources [{:name "USB MIDI (Port 1)"} {:name "Launchpad Mini"} {:name "Launchpad"}]]
    (is (= "Launchpad" (:name (midi/find-device sources "Launchpad"))) "its own name first")
    (is (= "USB MIDI (Port 1)" (:name (midi/find-device sources "USB MIDI (Port 1)"))) "a name is not a pattern")
    (is (= "Launchpad Mini" (:name (midi/find-device sources "mini"))) "else part of a name, any case")
    (is (nil? (midi/find-device sources "Keystation")))
    (is (nil? (midi/find-device sources nil)))))

(deftest stale-handler-ignored-after-disconnect-test
  (let [sent (atom [])
        state (atom {:enabled? true :connected-devices #{}})
        handler (midi/create-midi-handler "Test Device" #(swap! sent conj %) #(deref state))]
    (handler (input-fixtures/note-on 0 60 100))
    (is (empty? @sent))))

(deftest mtc-fixture-shape-test
  (testing "midi-clj 0.5.0's map for 0xF1: no :command, a keyword :status, channel 1"
    (is (= {:channel 1 :command nil :status :midi-time-code :data1 0x25 :data2 0 :note 0x25 :velocity 0}
           (select-keys (input-fixtures/mtc-quarter-frame 0x25) [:channel :command :status :data1 :data2 :note :velocity])))))

(deftest mtc-quarter-frame-bypasses-triggers-and-channel-filter-test
  (mtc/reset-decoder!)
  (let [sent (atom [])
        state (atom {:enabled? true :channel-filter #{5} :connected-devices #{"Test Device"}})
        handler (midi/create-midi-handler "Test Device" #(swap! sent conj %) #(deref state))]
    (doseq [b [0x0C 0x10 0x25 0x30 0x40 0x50 0x61 0x72]]
      (handler (input-fixtures/mtc-quarter-frame b)))
    (is (empty? @sent) "no trigger events")
    (is (= :running (:state (timecode-hub/resolve-position {:source :mtc} {:mtc (mtc/decoder)} (System/nanoTime)))) "channel 1 isn't in the filter, the decoder still got them")
    (is (= 25 (:fps (timecode-hub/resolve-position {:source :mtc} {:mtc (mtc/decoder)} (System/nanoTime)))))
    (testing "disabled MIDI ignores MTC too"
      (mtc/reset-decoder!)
      (swap! state assoc :enabled? false)
      (doseq [b [0x0C 0x10 0x25 0x30 0x40 0x50 0x61 0x72]]
        (handler (input-fixtures/mtc-quarter-frame b)))
      (is (nil? (:seconds (timecode-hub/resolve-position {:source :mtc} {:mtc (mtc/decoder)} (System/nanoTime))))))
    (mtc/reset-decoder!)))

(deftest sysex-handler-forwards-mtc-full-frame-test
  (mtc/reset-decoder!)
  (let [handler (midi/create-sysex-handler "Test Device" (constantly {:enabled? true :connected-devices #{"Test Device"}}))
        msg (input-fixtures/sysex-msg [0xF0 0x7F 0x7F 0x01 0x01 0x21 0 20 0 0xF7])]
    (is (= 0xF0 (:status msg)))
    (handler (input-fixtures/sysex-msg [0xF0 0x7E 0x7F 0x06 0x01 0xF7]))
    (is (nil? (:seconds (timecode-hub/resolve-position {:source :mtc} {:mtc (mtc/decoder)} (System/nanoTime)))) "other SysEx is ignored")
    (handler msg)
    (is (= 3620.0 (:seconds (timecode-hub/resolve-position {:source :mtc} {:mtc (mtc/decoder)} (System/nanoTime)))))
    (is (= :stopped (:state (timecode-hub/resolve-position {:source :mtc} {:mtc (mtc/decoder)} (System/nanoTime))))))
  (mtc/reset-decoder!))

(deftest system-real-time-passes-the-channel-filter-test
  (testing "midi-clj gives Timing Clock, Start, Continue and Stop the status byte's low nibble as a channel"
    (is (= [[:timing-clock 8] [:start 10] [:continue 11] [:stop 12]]
           (mapv (juxt :status :channel) (map input-fixtures/system-real-time [0xF8 0xFA 0xFB 0xFC])))))
  (testing "MIDI 1.0 (System Real Time): no channel, so the channel filter never drops one"
    (midi-clock/reset-decoder!)
    (let [sent (atom [])
          state (atom {:enabled? true :channel-filter #{0} :connected-devices #{"Test Device"}})
          handler (midi/create-midi-handler "Test Device" #(swap! sent conj %) #(deref state))]
      (handler (input-fixtures/system-real-time 0xFA))
      (dotimes [_ 24] (handler (input-fixtures/system-real-time 0xF8)))
      (is (empty? @sent) "no trigger events")
      (is (= :running (:state (midi-clock/position (midi-clock/decoder) (System/nanoTime)))))
      (is (= [1 :start] (:command (midi-clock/position (midi-clock/decoder) (System/nanoTime)))))
      (handler (input-fixtures/system-real-time 0xFC))
      (is (= [2 :stop] (:command (midi-clock/position (midi-clock/decoder) (System/nanoTime)))))
      (testing "disabled MIDI ignores them"
        (midi-clock/reset-decoder!)
        (swap! state assoc :enabled? false)
        (handler (input-fixtures/system-real-time 0xF8))
        (is (= :stopped (:state (midi-clock/position (midi-clock/decoder) (System/nanoTime)))))))
    (midi-clock/reset-decoder!)))

(deftest song-position-reaches-the-clock-test
  (testing "MIDI 1.0 (Song Position Pointer): 14 bits, the low 7 first, past the channel filter, from the clock's input only"
    (midi-clock/reset-decoder!)
    (let [state (atom {:enabled? true :channel-filter #{0} :connected-devices #{"Test Device"} :clock-input "Other"})
          sent (atom [])
          handler (midi/create-midi-handler "Test Device" #(swap! sent conj %) #(deref state))
          message (input-fixtures/song-position 3 1)
          play-on! (fn []
                     (handler message)
                     (run! #(handler (input-fixtures/system-real-time %)) [0xFB 0xF8])
                     ((juxt :ticks :downbeat?) (midi-clock/decoder)))]
      (is (= [0 false] (play-on!)) "another input is the clock's")
      (swap! state assoc :clock-input nil)
      (is (= [(* 6 (+ 3 128)) true] (play-on!)))
      (is (empty? @sent)))
    (midi-clock/reset-decoder!)))

(deftest mmc-command-test
  (testing "midi-clj's :data, the bytes after F0, sent to all-call 7F"
    (doseq [[data commands] [[[0x7F 0x7F 0x06 0x02 0xF7] [:play]]
                             [[0x7F 0x7F 0x06 0x01 0xF7] [:stop]]
                             [[0x7F 0x7F 0x06 0x09 0xF7] [:pause]]
                             [[0x7F 0x7F 0x06 0x03 0xF7] [:deferred-play]]
                             [[0x7F 0x7F 0x06 0x44 0x06 0x01 0x21 0x00 0x00 0x00 0x00 0xF7] [:locate]]
                             [[0x7F 0x7F 0x01 0x01 0x21 0 20 0 0xF7] nil]
                             [[0x7E 0x7F 0x06 0x01 0xF7] nil]
                             [[0x7F 0x7F 0x06] nil]
                             [[0x7F 0x7F 0x06 0x7E 0xF7] []]]]
      (is (= commands (midi/mmc-commands data nil)) (pr-str data))))
  (testing "signed bytes (a Java byte[]) read the same"
    (is (= [:play] (midi/mmc-commands (byte-array (map unchecked-byte [0x7F 0x7F 0x06 0x02 0xF7])) nil)))))

(deftest mmc-command-string-is-read-whole-test
  (testing "RP-013 §2 Command Message Syntax: <command string> ::= <command> | <command string> <command>; §5 02 PLAY's example <RECORD EXIT> <PLAY>"
    (is (= [:record-exit :play] (midi/mmc-commands [0x7F 0x7F 0x06 0x07 0x02 0xF7] nil))))
  (testing "RP-013 §2 Data Lengths: 40-77 carry a <count> and that many bytes, 01-3F and 78-7F none"
    (is (= [:locate :deferred-play]
           (midi/mmc-commands [0x7F 0x7F 0x06 0x44 0x06 0x01 0x21 0x00 0x00 0x00 0x00 0x03 0xF7] nil)))
    (is (= [:stop :play] (midi/mmc-commands [0x7F 0x7F 0x06 0x01 0x7C 0x02 0xF7] nil)) "a handshake (7C) has no data")
    (is (= [:play] (midi/mmc-commands [0x7F 0x7F 0x06 0x4F 0x02 0x01 0x09 0x02 0xF7] nil)) "an unknown variable command is skipped by its count"))
  (testing "00 extends a code; the extended command keeps its class's length, and isn't one of ours"
    (is (= [:play] (midi/mmc-commands [0x7F 0x7F 0x06 0x00 0x45 0x01 0x02 0x02 0xF7] nil)))
    (is (= [:stop] (midi/mmc-commands [0x7F 0x7F 0x06 0x00 0x01 0x01 0xF7] nil))))
  (testing "RP-013 §2 Data Lengths: a receiver must be able to tell each length; a count past F7, or a status byte inside, drops the whole message"
    (is (nil? (midi/mmc-commands [0x7F 0x7F 0x06 0x02 0x44 0x06 0x01 0xF7] nil)))
    (is (nil? (midi/mmc-commands [0x7F 0x7F 0x06 0x02 0x90 0x01 0xF7] nil)))
    (is (nil? (midi/mmc-commands [0x7F 0x7F 0x06 0x02 0x00 0xF7] nil)) "a lone extension prefix")))

(deftest mmc-answers-its-own-id-and-all-call-test
  (testing "RP-013 §2 Device Identification: a command's device_ID is its destination; 7F is all-call"
    (is (nil? (midi/mmc-commands [0x7F 0x10 0x06 0x01 0xF7] nil)) "another device's command, with no ID set")
    (is (= [:stop] (midi/mmc-commands [0x7F 0x10 0x06 0x01 0xF7] 0x10)) "this app's configured ID")
    (is (nil? (midi/mmc-commands [0x7F 0x11 0x06 0x01 0xF7] 0x10)) "another ID")
    (is (= [:stop] (midi/mmc-commands [0x7F 0x7F 0x06 0x01 0xF7] 0x10)) "all-call, whatever ID is set"))
  (testing "the saved ID is read as a whole number 0-126 (0-7E), else none: an ID out of range isn't moved onto another device's"
    (doseq [[saved id] [[16 16] [0 0] [126 126] [16.0 16] [nil nil] [##NaN nil] [##Inf nil] ["16" nil] [1.5 nil] [-3 nil] [127 nil] [500 nil]]]
      (is (= id (midi/mmc-device-id saved)) (pr-str saved)))))

(deftest sysex-handler-passes-mmc-to-the-clock-test
  (midi-clock/reset-decoder!)
  (mtc/reset-decoder!)
  (let [handler (midi/create-sysex-handler "Test Device" (constantly {:enabled? true :connected-devices #{"Test Device"}}))]
    (handler (input-fixtures/sysex-msg [0xF0 0x7F 0x7F 0x06 0x02 0xF7]))
    (is (= [1 :mmc-play] (:command (midi-clock/position (midi-clock/decoder) (System/nanoTime)))))
    (handler (input-fixtures/sysex-msg [0xF0 0x7F 0x7F 0x06 0x07 0x09 0xF7]))
    (is (= [2 :mmc-pause] (:command (midi-clock/position (midi-clock/decoder) (System/nanoTime)))) "each command in the string, in order")
    (handler (input-fixtures/sysex-msg [0xF0 0x7F 0x7F 0x06 0x03 0xF7]))
    (is (= [3 :mmc-play] (:command (midi-clock/position (midi-clock/decoder) (System/nanoTime)))) "RP-013 §5 03 DEFERRED PLAY: with no LOCATE running, it plays")
    (handler (input-fixtures/sysex-msg [0xF0 0x7F 0x7F 0x01 0x01 0x21 0 20 0 0xF7]))
    (is (= [3 :mmc-play] (:command (midi-clock/position (midi-clock/decoder) (System/nanoTime)))) "an MTC full-frame isn't MMC")
    (is (= 3620.0 (:seconds (timecode-hub/resolve-position {:source :mtc} {:mtc (mtc/decoder)} (System/nanoTime)))) "and still reaches MTC"))
  (testing "the input's state names the configured device ID"
    (midi-clock/reset-decoder!)
    (let [handler (midi/create-sysex-handler "Test Device" (constantly {:enabled? true :connected-devices #{"Test Device"} :mmc-device-id 16}))]
      (handler (input-fixtures/sysex-msg [0xF0 0x7F 0x11 0x06 0x02 0xF7]))
      (is (nil? (:command (midi-clock/position (midi-clock/decoder) (System/nanoTime)))) "device 0x11 isn't this app")
      (handler (input-fixtures/sysex-msg [0xF0 0x7F 0x10 0x06 0x02 0xF7]))
      (is (= [1 :mmc-play] (:command (midi-clock/position (midi-clock/decoder) (System/nanoTime)))))))
  (midi-clock/reset-decoder!)
  (mtc/reset-decoder!))

(deftest mtc-from-the-chosen-input-only-test
  (testing "with an MTC input chosen, only its quarter-frames and full-frames reach the decoder"
    (mtc/reset-decoder!)
    (let [state (atom {:enabled? true :channel-filter nil :connected-devices #{"A" "B"} :mtc-input "B"})
          from-a (midi/create-midi-handler "A" (fn [_]) #(deref state))
          from-b (midi/create-midi-handler "B" (fn [_]) #(deref state))
          sysex-a (midi/create-sysex-handler "A" #(deref state))
          sysex-b (midi/create-sysex-handler "B" #(deref state))
          bytes [0x0C 0x10 0x25 0x30 0x40 0x50 0x61 0x72]
          pos #(timecode-hub/resolve-position {:source :mtc} {:mtc (mtc/decoder)} (System/nanoTime))]
      (doseq [b bytes] (from-a (input-fixtures/mtc-quarter-frame b)))
      (sysex-a (input-fixtures/sysex-msg [0xF0 0x7F 0x7F 0x01 0x01 0x21 0 20 0 0xF7]))
      (is (nil? (:seconds (pos))) "A isn't the MTC input")
      (doseq [b bytes] (from-b (input-fixtures/mtc-quarter-frame b)))
      (is (= :running (:state (pos))))
      (mtc/reset-decoder!)
      (sysex-b (input-fixtures/sysex-msg [0xF0 0x7F 0x7F 0x01 0x01 0x21 0 20 0 0xF7]))
      (is (= 3620.0 (:seconds (pos))))
      (testing "nil is any input"
        (mtc/reset-decoder!)
        (swap! state assoc :mtc-input nil)
        (doseq [b bytes] (from-a (input-fixtures/mtc-quarter-frame b)))
        (is (= :running (:state (pos)))))
      (mtc/reset-decoder!))))

(deftest a-changed-clock-input-drops-the-old-downbeat-test
  (midi-clock/reset-decoder!)
  (let [state (atom {:enabled? true :channel-filter nil :connected-devices #{"A" "B"} :clock-input "A"})
        handlers (into {} (map (fn [d] [d (midi/create-midi-handler d (fn [_]) #(deref state))])) ["A" "B"])
        send! (fn [device & statuses] (run! #((handlers device) (input-fixtures/system-real-time %)) statuses))]
    (send! "A" 0xFA 0xF8 0xF8)
    (is (true? (:downbeat? (midi-clock/decoder))))
    (swap! state assoc :clock-input "B")
    (send! "B" 0xF8)
    (is (false? (:downbeat? (midi-clock/decoder))) "B's song began who knows when"))
  (midi-clock/reset-decoder!))

(deftest clock-from-the-chosen-input-only-test
  (testing "with a MIDI Clock input chosen, another input's ticks and commands don't interleave"
    (midi-clock/reset-decoder!)
    (let [state (atom {:enabled? true :channel-filter nil :connected-devices #{"A" "B"} :clock-input "A"})
          from-a (midi/create-midi-handler "A" (fn [_]) #(deref state))
          from-b (midi/create-midi-handler "B" (fn [_]) #(deref state))
          sysex-b (midi/create-sysex-handler "B" #(deref state))
          ticks #(count (:clocks (midi-clock/decoder)))]
      (dotimes [_ 10]
        (from-a (input-fixtures/system-real-time 0xF8))
        (from-b (input-fixtures/system-real-time 0xF8)))
      (is (= 10 (ticks)) "only A's ticks")
      (from-b (input-fixtures/system-real-time 0xFA))
      (from-b (input-fixtures/system-real-time 0xF8))
      (sysex-b (input-fixtures/sysex-msg [0xF0 0x7F 0x7F 0x06 0x02 0xF7]))
      (is (nil? (:command (midi-clock/position (midi-clock/decoder) (System/nanoTime)))) "nor B's Start or MMC Play")
      (testing "nil is any input: each is heard, but two clocks at once never add up to one tempo"
        (midi-clock/reset-decoder!)
        (swap! state assoc :clock-input nil)
        (dotimes [_ 10]
          (from-a (input-fixtures/system-real-time 0xF8))
          (from-b (input-fixtures/system-real-time 0xF8)))
        (is (= 1 (ticks)))
        (dotimes [_ 5] (from-b (input-fixtures/system-real-time 0xF8)))
        (is (= 6 (ticks)) "B's alone")))
    (midi-clock/reset-decoder!)))
