(ns laser-show.input.midi
  "MIDI input through overtone/midi-clj: lists the inputs, converts messages
   to input events, and opens and closes ports for input.devices, which owns
   them and calls these on its worker thread. App state holds plain data only."
  (:require [clojure.string :as str]
            [clojure.tools.logging :as log]
            [overtone.midi :as m]
            [laser-show.animation.cue-timing :as cue-timing]
            [laser-show.input.events :as input-events]
            [laser-show.input.midi-clock :as midi-clock]
            [laser-show.input.mtc :as mtc]
            [laser-show.common.util :as u])
  (:import [javax.sound.midi MidiDevice Transmitter]))

(defn list-devices
  "The MIDI input devices (overtone.midi/midi-sources, :device the
   javax.sound.midi device), nil when they can't be listed. Slow: the
   device worker calls it."
  []
  (try
    (vec (m/midi-sources))
    (catch Exception e
      (log/error "Error listing MIDI devices:" (.getMessage e))
      nil)))

(defn list-device-names
  []
  (mapv :name (list-devices)))

(defn find-device
  "The input in sources (as list-devices lists them) named device-name,
   else the first whose name contains it, ignoring case; nil if none."
  [sources device-name]
  (when device-name
    (let [part (str/lower-case device-name)]
      (or (u/seek #(= device-name (:name %)) sources)
          (u/seek #(some-> (:name %) str/lower-case (str/includes? part)) sources)))))

(defn- message-command
  [msg]
  (let [command (:command msg)
        status (:status msg)]
    (cond
      (keyword? command) command
      (keyword? status) status
      (number? status) (case (bit-and (int status) 0xF0)
                         0x80 :note-off
                         0x90 :note-on
                         0xB0 :control-change
                         0xC0 :program-change
                         nil)
      :else nil)))

(defn- message-channel
  [msg]
  (or (:channel msg)
      (when (number? (:status msg))
        (bit-and (int (:status msg)) 0x0F))
      0))

(defn midi-msg->event
  "Converts a midi-clj message to a unified input event."
  [msg]
  (let [command (message-command msg)
        channel (message-channel msg)
        data1 (:note msg (:data1 msg))
        data2 (:velocity msg (:data2 msg))]
    (case command
      :note-on (if (and data2 (pos? data2))
                 (input-events/note-on :midi channel data1 (input-events/midi-to-normalized data2))
                 (input-events/note-off :midi channel data1))
      :note-off (input-events/note-off :midi channel data1)
      :control-change (input-events/control-change :midi channel data1 (input-events/midi-to-normalized data2))
      :program-change (input-events/program-change :midi channel data1)
      nil)))

(def ^:private universal-real-time 0x7F) ; MIDI 1.0 Universal System Exclusive: ID number 7F is Real Time
(def ^:private mmc-sub-id 0x06) ; MIDI 1.0 Universal System Exclusive: sub-ID#1 06 is MIDI Machine Control Commands

;; MIDI 1.0 MIDI Machine Control: command bytes (RP-013 §5)
(def ^:private mmc-codes
  {0x01 :stop
   0x02 :play
   0x03 :deferred-play
   0x04 :fast-forward
   0x05 :rewind
   0x06 :record-strobe
   0x07 :record-exit
   0x08 :record-pause
   0x09 :pause
   0x44 :locate})

(def ^:private all-call 0x7F) ; MIDI 1.0 MIDI Machine Control: RP-013 §2 Device Identification, the all-call device_ID 7F

(defn mmc-device-id
  "The MMC device ID saved at [:config :midi :mmc-device-id], as a whole
   number 0-126 (00-7E, RP-013 §2), or nil for none: a value that isn't
   one is no ID, never another device's."
  [saved]
  (when-let [v (cue-timing/finite saved)]
    (let [v (double v)]
      (when (and (== v (Math/rint v)) (<= 0.0 v 126.0))
        (long v)))))

;; MIDI 1.0 MIDI Machine Control: RP-013 §2 Data Lengths, a command's length from its code
(def ^:private mmc-extension 0x00) ; MIDI 1.0 MIDI Machine Control: RP-013 §2 Data Lengths, 00 reserved for extensions
(def ^:private mmc-variable-first 0x40) ; MIDI 1.0 MIDI Machine Control: RP-013 §2 Data Lengths, 40 thru 77 variable data preceded by a count byte
(def ^:private mmc-variable-last 0x77) ; MIDI 1.0 MIDI Machine Control: RP-013 §2 Data Lengths, 40 thru 77 variable; 01 thru 3F and 78 thru 7F carry no data

(defn- command-string
  [d start end]
  (loop [i start extended? false out []]
    (cond
      (= i end) (when-not extended? out)
      (> (long (d i)) 0x7F) nil
      (= mmc-extension (d i)) (recur (inc i) true out)
      :else
      (let [code (long (d i))
            out (if extended? out (conj out (mmc-codes code)))]
        (if (<= mmc-variable-first code mmc-variable-last)
          (let [count-at (inc i)
                next-i (when (< count-at end) (+ count-at 1 (long (d count-at))))]
            (when (and next-i (<= (long next-i) end))
              (recur next-i false out)))
          (recur (inc i) false out))))))

(defn mmc-commands
  "The MMC commands in sysex-data, in order, as keywords (:stop :play …
   :locate), unknown ones skipped by length (RP-013 §2). nil when it isn't
   an MMC message for the all-call 7F or device-id, or is malformed."
  [sysex-data device-id]
  (let [d (mapv #(bit-and (long %) 0xFF) sysex-data)]
    (when (and (>= (count d) 4)
               (= universal-real-time (d 0))
               (or (= all-call (d 1)) (and (some? device-id) (= (long device-id) (d 1))))
               (= mmc-sub-id (d 2))
               (= 0xF7 (peek d)))
      (some->> (command-string d 3 (dec (count d))) (filterv some?)))))

(def ^:private system-real-time #{:timing-clock :start :continue :stop})

(defn- chosen-input?
  [midi-state k device-name]
  (let [chosen (get midi-state k)]
    (or (nil? chosen) (= chosen device-name))))

(defn create-midi-handler
  "A handler calling dispatch-fn with each converted event, :device device-name; MTC goes to
   input.mtc, Clock, transport and Song Position to input.midi-clock, past the channel filter.
   get-state-fn gives :enabled? :channel-filter :connected-devices :mtc-input :clock-input :mmc-device-id."
  [device-name dispatch-fn get-state-fn]
  (fn [msg]
    (let [midi-state (get-state-fn)]
      (when (and (:enabled? midi-state)
                 (contains? (:connected-devices midi-state) device-name))
        (cond
          (= :midi-time-code (:status msg))
          (when (chosen-input? midi-state :mtc-input device-name)
            (mtc/on-quarter-frame! (:data1 msg)))

          (system-real-time (:status msg))
          (when (chosen-input? midi-state :clock-input device-name)
            (midi-clock/on-message! device-name (:status msg)))

          (= :song-position-pointer (:status msg))
          (when (chosen-input? midi-state :clock-input device-name)
            (midi-clock/on-song-position! device-name (:data1 msg) (:data2 msg)))

          :else
          (let [channel-filter (:channel-filter midi-state)
                channel (:channel msg)]
            (when (or (nil? channel-filter)
                      (contains? channel-filter channel))
              (when-let [event (midi-msg->event msg)]
                (dispatch-fn (assoc event :device device-name))))))))))

(defn create-sysex-handler
  "Creates a handler for SysEx messages: MTC full-frame (locate) messages go
   to the timecode decoder, MMC commands (mmc-commands) to the clock
   decoder; everything else is ignored."
  [device-name get-state-fn]
  (fn [{:keys [data]}]
    (let [midi-state (get-state-fn)]
      (when (and (:enabled? midi-state)
                 (contains? (:connected-devices midi-state) device-name)
                 data)
        (if (mtc/full-frame? data)
          (when (chosen-input? midi-state :mtc-input device-name)
            (mtc/on-sysex! data))
          (when (chosen-input? midi-state :clock-input device-name)
            (run! midi-clock/on-mmc! (mmc-commands data (:mmc-device-id midi-state)))))))))

(defn close-input!
  "Detaches our receiver and closes the transmitter and device of midi-in
   (open-input!'s, or a source with none yet). Each step is attempted
   independently."
  [{:keys [transmitter device] :as midi-in}]
  (when transmitter
    (try (.setReceiver ^Transmitter transmitter nil)
         (catch Exception e (log/warn "Error detaching MIDI receiver:" (.getMessage e))))
    (try (.close ^Transmitter transmitter)
         (catch Exception e (log/warn "Error closing MIDI transmitter:" (.getMessage e)))))
  (when device
    (try (.close ^MidiDevice device)
         (catch Exception e (log/warn "Error closing MIDI device:" (.getMessage e)))))
  midi-in)

(defn open-input!
  "Open source for reading, with a transmitter of its own and a receiver
   handing messages to on-short and on-sysex: source with :transmitter and
   :receiver. Throws when the port won't open, closing what it opened."
  [{:keys [^MidiDevice device] :as source} on-short on-sysex]
  (let [transmitter (try
                      (when-not (.isOpen device)
                        (.open device))
                      (.getTransmitter device)
                      (catch Exception e
                        (close-input! source)
                        (throw e)))
        midi-in (assoc source :transmitter transmitter)]
    (try
      (assoc midi-in :receiver (m/midi-handle-events midi-in on-short on-sysex))
      (catch Exception e
        (close-input! midi-in)
        (throw e)))))
