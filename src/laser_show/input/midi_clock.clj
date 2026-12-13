(ns laser-show.input.midi-clock
  "MIDI Clock (tempo) and the transport commands that come with it: Start,
   Continue and Stop (MIDI 1.0 System Real Time), and MMC's Play, Stop and
   Pause (MIDI Machine Control, a Universal Real Time SysEx).

   The decoder is pure (step, step-mmc, position). The runtime atom below is
   stepped on the MIDI receiver thread (input.midi's handlers) and read by
   the show clock once a tick, which mirrors it into its status
   (:show-clock/status): no byte becomes an app event. Commands are
   numbered, so the status handler applies each one once."
  (:require [laser-show.triggers.tap-tempo :as tap]))

(def ^:private clocks-per-beat 24) ; MIDI 1.0 System Real Time Messages: Timing Clock is sent at a rate of 24 per quarter note

(def ^:private stopped-ns
  500000000)

(def initial-decoder
  {:clocks []
   :pending nil
   :seq 0
   :command nil})

(defn- number
  [{:keys [seq] :as decoder} kind]
  (assoc decoder :seq (inc (long seq)) :command [(inc (long seq)) kind] :pending nil))

(defn- clock
  [{:keys [clocks pending] :as decoder} now-ns]
  (let [last-ns (peek clocks)
        fresh? (or (nil? last-ns) (>= (- (long now-ns) (long last-ns)) stopped-ns))
        clocks (conj (if fresh? [] clocks) now-ns)
        clocks (if (> (count clocks) (inc clocks-per-beat)) (subvec clocks 1) clocks)]
    (cond-> (assoc decoder :clocks clocks)
      pending (number pending))))

(defn step
  "Apply a System Real Time message, midi-clj's :status (:timing-clock,
   :start, :continue, :stop), received at now-ns. MIDI 1.0 (Start or
   Continue Messages): a Start or Continue takes effect at the next Timing
   Clock, a Stop at once (and cancels a Start still waiting). Anything else
   is ignored."
  [decoder status now-ns]
  (case status
    :timing-clock (clock decoder now-ns)
    (:start :continue) (assoc decoder :pending status)
    :stop (number decoder :stop)
    decoder))

(def ^:private mmc-kinds
  {:play :mmc-play :deferred-play :mmc-play :stop :mmc-stop :pause :mmc-pause})

(defn step-mmc
  "Apply an MMC command (input.midi/mmc-commands): Play, Stop and Pause are
   numbered as :mmc-play, :mmc-stop and :mmc-pause, at once, and Deferred
   Play as Play (RP-013 §5 03: a device that doesn't LOCATE plays at once);
   the others (Locate, the record commands …) are ignored."
  [decoder command]
  (if-let [kind (mmc-kinds command)]
    (number decoder kind)
    decoder))

(defn- bpm
  [clocks]
  (when (> (count clocks) (dec clocks-per-beat))
    (let [intervals (dec (count clocks))
          mean-ns (/ (double (- (long (peek clocks)) (long (first clocks)))) intervals)
          bpm (/ 60e9 (* mean-ns clocks-per-beat))
          {:keys [min-bpm max-bpm]} tap/default-options]
      (when (<= (double min-bpm) bpm (double max-bpm))
        (/ (Math/round (* bpm 10.0)) 10.0)))))

(defn position
  "The clock at now-ns: {:state :running (a Timing Clock within 500 ms) or
   :stopped, :bpm, the mean of the last 24 intervals rounded to 0.1 BPM
   (nil until 24 clocks came; kept when they stop; nil outside tap
   tempo's range), :command, the newest transport command [n kind] (kind
   :start :continue :stop :mmc-play :mmc-stop :mmc-pause) or nil}."
  [{:keys [clocks command]} now-ns]
  (let [last-ns (peek clocks)]
    {:state (if (and last-ns (< (- (long now-ns) (long last-ns)) stopped-ns)) :running :stopped)
     :bpm (bpm clocks)
     :command command}))

(defn mirror-status
  "The clock status to store, given the stored one (or nil) and position
   pos at now-ms: a new state or command at once, a new tempo at most
   every 250 ms. Returns `old` itself when nothing needs writing."
  [old pos now-ms]
  (cond
    (= (dissoc old :at-ms) pos) old
    (or (not= (:state old) (:state pos))
        (not= (:command old) (:command pos))
        (>= (- (double now-ms) (double (:at-ms old 0))) 250.0)) (assoc pos :at-ms now-ms)
    :else old))

(defonce ^:private !state (atom initial-decoder))

(defn on-message!
  "Called on the MIDI receiver thread with a System Real Time message's
   midi-clj :status."
  [status]
  (swap! !state step status (System/nanoTime)))

(defn on-mmc!
  "Called on the MIDI receiver thread with an MMC command
   (input.midi/mmc-commands)."
  [command]
  (swap! !state step-mmc command))

(defn decoder
  "The decoder as the MIDI receiver thread last left it, for the show
   clock."
  []
  @!state)

(defn current
  "The clock's position right now (see position)."
  []
  (position @!state (System/nanoTime)))

(defn reset-decoder!
  "Forget everything received (tests)."
  []
  (reset! !state initial-decoder))
