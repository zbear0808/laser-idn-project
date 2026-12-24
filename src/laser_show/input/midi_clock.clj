(ns laser-show.input.midi-clock
  "MIDI Clock tempo, beat and transport (System Real Time Start, Continue,
   Stop; Song Position Pointer; MMC Play, Stop, Pause). The decoder is pure;
   its runtime atom is stepped on the MIDI receiver thread and read by the
   show clock once a tick. No byte becomes an app event; commands are
   numbered so each applies once."
  (:require [laser-show.animation.cue-timing :as cue-timing]
            [laser-show.common.util :as u]
            [laser-show.state.extractors :as ex]
            [laser-show.triggers.tap-tempo :as tap]))

(def ^:private clocks-per-beat 24) ; MIDI 1.0 System Real Time Messages: Timing Clock is sent at a rate of 24 per quarter note

(def ^:private clocks-per-song-beat 6) ; MIDI 1.0 System Common Messages: Song Position Pointer counts MIDI beats, 1 beat = 6 MIDI Clocks

(def ^:private stopped-ns
  500000000)

(def initial-decoder
  {:clocks []
   :ticks 0
   :grid 0
   :downbeat? false
   :playing? false
   :resume-at nil
   :armed nil
   :pending nil
   :seq 0
   :command nil})

(defn- number
  [{:keys [seq] :as decoder} kind]
  (assoc decoder :seq (inc (long seq)) :command [(inc (long seq)) kind] :pending nil))

(defn- new-grid
  [decoder ticks downbeat?]
  (-> decoder
      (assoc :ticks ticks :downbeat? downbeat?)
      (update :grid inc)))

(defn- count-tick
  [{:keys [armed resume-at] :as decoder} fresh?]
  (cond-> (cond
            (= :start armed) (new-grid decoder 0 true)
            (and (= :continue armed) resume-at) (new-grid decoder resume-at true)
            fresh? (new-grid decoder 0 false)
            :else (update decoder :ticks inc))
    armed (assoc :playing? true :resume-at nil :armed nil)))

(defn- stop
  [{:keys [armed playing? downbeat? ticks] :as decoder}]
  (cond-> (assoc (number decoder :stop) :playing? false :armed nil)
    playing? (assoc :resume-at (when downbeat? (inc (long ticks))))
    (= :start armed) (assoc :resume-at 0)))

(defn- clock
  [{:keys [clocks pending] :as decoder} now-ns]
  (let [last-ns (peek clocks)
        fresh? (or (nil? last-ns) (>= (- (long now-ns) (long last-ns)) stopped-ns))
        clocks (u/last-n (conj (if fresh? [] clocks) now-ns) (inc clocks-per-beat))]
    (cond-> (assoc (count-tick decoder fresh?) :clocks clocks)
      pending (number pending))))

(defn step
  "Apply a System Real Time :status received at now-ns: Start or Continue
   take effect at the next Timing Clock, Stop at once (cancelling a waiting
   Start). Anything else is ignored."
  [decoder status now-ns]
  (case status
    :timing-clock (clock decoder now-ns)
    (:start :continue) (assoc decoder :pending status :armed status)
    :stop (stop decoder)
    decoder))

(defn step-song-position
  "Apply a Song Position Pointer of song-beats (sixteenths from the song's
   start): where the next Continue plays from. Ignored while the song plays."
  [{:keys [playing?] :as decoder} song-beats]
  (cond-> decoder
    (not playing?) (assoc :resume-at (* (long clocks-per-song-beat) (long song-beats)))))

(def ^:private mmc-kinds
  {:play :mmc-play :deferred-play :mmc-play :stop :mmc-stop :pause :mmc-pause})

(defn step-mmc
  "Apply an MMC command: Play, Stop and Pause at once as :mmc-play,
   :mmc-stop, :mmc-pause, Deferred Play as Play (RP-013 §5); others ignored."
  [decoder command]
  (if-let [kind (mmc-kinds command)]
    (number decoder kind)
    decoder))

(defn- tempo
  [clocks]
  (when (> (count clocks) (dec clocks-per-beat))
    (let [intervals (dec (count clocks))
          mean-ns (/ (double (- (long (peek clocks)) (long (first clocks)))) intervals)
          bpm (/ 60e9 (* mean-ns clocks-per-beat))
          {:keys [min-bpm max-bpm]} tap/default-options]
      (when (<= (double min-bpm) bpm (double max-bpm))
        bpm))))

(defn- running?
  [clocks now-ns]
  (let [last-ns (peek clocks)]
    (boolean (and last-ns (< (- (long now-ns) (long last-ns)) stopped-ns)))))

(defn position
  "The clock at now-ns: {:state :running|:stopped (a Timing Clock within
   500 ms) :bpm (mean of the last 24 intervals, 0.1 BPM; nil before 24)
   :command [n kind] or nil}."
  [{:keys [clocks command]} now-ns]
  {:state (if (running? clocks now-ns) :running :stopped)
   :bpm (when-let [bpm (tempo clocks)] (/ (Math/round (* (double bpm) 10.0)) 10.0))
   :command command})

(defn beat
  "Where the clock is at now-ns, in beats on its :grid: {:grid :downbeat?
   :beats}, :downbeat? when the grid's whole beats are the song's (a Start,
   or a Continue from a known place). nil while stopped or with no tempo."
  [{:keys [clocks ticks grid downbeat?]} now-ns]
  (when (running? clocks now-ns)
    (when-let [bpm (tempo clocks)]
      {:grid grid
       :downbeat? downbeat?
       :beats (+ (/ (double ticks) clocks-per-beat)
                 (* (- (long now-ns) (long (peek clocks))) (/ (double bpm) 60e9)))})))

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

(defn followed?
  "Does the app take its tempo and beat from MIDI Clock: Follow MIDI Clock
   on, and not Link sync?"
  [state]
  (and (ex/following-midi-clock? state)
       (not (ex/link-sync-enabled? state))))

(defn new-tempo
  "The BPM clock (a position or its stored status) sets in state now, or nil:
   the app follows the clock (followed?), the clock runs, and its tempo
   isn't the BPM already."
  [state clock]
  (let [bpm (cue-timing/tempo (:bpm clock))]
    (when (and bpm
               (= :running (:state clock))
               (followed? state)
               (not= bpm (get-in state [:timing :bpm])))
      bpm)))

(defonce ^:private !state (atom initial-decoder))

(defn on-message!
  "Called on the MIDI receiver thread with a System Real Time message's
   midi-clj :status."
  [status]
  (swap! !state step status (System/nanoTime)))

(defn on-song-position!
  "Called on the MIDI receiver thread with a Song Position Pointer's two
   data bytes, the low 7 bits first."
  [lsb msb]
  (swap! !state step-song-position (+ (long lsb) (* 128 (long msb)))))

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
