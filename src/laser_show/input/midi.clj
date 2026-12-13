(ns laser-show.input.midi
  "MIDI input handler using overtone/midi-clj.
   Converts MIDI messages to standardized input events.
   
   It also lists the inputs, builds the handlers a connected input hands
   its messages to, and opens and closes an input's port (open-input!,
   close-input!): laser-show.input.devices, which owns every port, calls
   those on its worker thread. App state ([:backend :input :midi]) holds
   plain data only (the switch, the channel filter, the inputs' status),
   which the input handlers (events/handlers/input.clj) change."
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
  "Returns a list of available MIDI input devices (overtone.midi/midi-sources:
   {:name :description :vendor :version :info :device …}, :device the
   javax.sound.midi device). Enumerating them can take a while: the device
   worker (input.devices) calls this."
  []
  (try
    (m/midi-sources)
    (catch Exception e
      (log/error "Error listing MIDI devices:" (.getMessage e))
      [])))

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
  "The MMC commands in sysex-data (midi-clj's :data: the bytes after F0,
   7F <device_ID> 06 <command string> F7), in order, each as a keyword
   (:stop :play :deferred-play :fast-forward :rewind :record-strobe
   :record-exit :record-pause :pause :locate); a command that isn't one
   of those, or an extended one (00 …), is skipped by its length (RP-013
   §2 Data Lengths). nil when it isn't an MMC command message, isn't
   addressed to this app (its device_ID is neither the all-call 7F nor
   device-id, mmc-device-id's or nil), or a length runs past F7 or a
   status byte is inside it: the whole message is dropped."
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
  "Creates a handler function for MIDI messages.
   
   MTC quarter-frames go straight to the timecode decoder (laser-show.input.mtc),
   and Timing Clock, Start, Continue and Stop to the clock decoder
   (laser-show.input.midi-clock): they ignore the channel filter (system
   messages have no channel; midi-clj gives them the status byte's low
   nibble) and never become trigger events.
   
   It calls dispatch-fn with each converted event. get-state-fn gives the
   MIDI state: :enabled? and :channel-filter, :connected-devices, which
   has device-name only while this handler's connection is the live one
   (input.devices' fn says so), :mtc-input, the one input MTC is taken
   from ([:config :timecode :mtc-input]), and :clock-input, the one MIDI
   Clock and MMC are taken from ([:config :midi :clock-input]), each nil
   for any; and :mmc-device-id (mmc-device-id)."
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
            (midi-clock/on-message! (:status msg)))

          :else
          (let [channel-filter (:channel-filter midi-state)
                channel (:channel msg)]
            (when (or (nil? channel-filter)
                      (contains? channel-filter channel))
              (when-let [event (midi-msg->event msg)]
                (dispatch-fn event)))))))))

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
  "Opens source (an input as list-devices lists it) for reading: its device
   opened if it isn't yet, a transmitter of its own, and on that a receiver
   handing short messages to on-short and SysEx to on-sysex
   (overtone.midi/midi-handle-events). Every call opens another transmitter,
   so another delivery of each message: the device worker opens a device
   once. Returns source with :transmitter and :receiver, a midi-in for
   close-input!. Throws when the port won't open, having closed what it
   opened."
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
