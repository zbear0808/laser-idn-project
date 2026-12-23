(ns laser-show.input.midi-clock
  "MIDI Clock tempo and transport (System Real Time Start, Continue, Stop;
   MMC Play, Stop, Pause). The decoder is pure; its runtime atom is stepped
   on the MIDI receiver thread and read by the show clock once a tick. No
   byte becomes an app event; commands are numbered so each applies once."
  (:require [laser-show.animation.cue-timing :as cue-timing]
            [laser-show.state.extractors :as ex]
            [laser-show.triggers.tap-tempo :as tap]))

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
  "Apply a System Real Time :status received at now-ns: Start or Continue
   take effect at the next Timing Clock, Stop at once (cancelling a waiting
   Start). Anything else is ignored."
  [decoder status now-ns]
  (case status
    :timing-clock (clock decoder now-ns)
    (:start :continue) (assoc decoder :pending status)
    :stop (number decoder :stop)
    decoder))

(def ^:private mmc-kinds
  {:play :mmc-play :deferred-play :mmc-play :stop :mmc-stop :pause :mmc-pause})

(defn step-mmc
  "Apply an MMC command: Play, Stop and Pause at once as :mmc-play,
   :mmc-stop, :mmc-pause, Deferred Play as Play (RP-013 §5); others ignored."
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
  "The clock at now-ns: {:state :running|:stopped (a Timing Clock within
   500 ms) :bpm (mean of the last 24 intervals, 0.1 BPM; nil before 24)
   :command [n kind] or nil}."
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

(defn new-tempo
  "The BPM clock (a position or its stored status) sets in state now, or nil:
   the app follows MIDI Clock and not Link, the clock runs, and its tempo
   isn't the BPM already."
  [state clock]
  (let [bpm (cue-timing/tempo (:bpm clock))]
    (when (and bpm
               (= :running (:state clock))
               (ex/following-midi-clock? state)
               (not (ex/link-sync-enabled? state))
               (not= bpm (get-in state [:timing :bpm])))
      bpm)))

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

(defn reset-decoder!
  "Forget everything received (tests)."
  []
  (reset! !state initial-decoder))
