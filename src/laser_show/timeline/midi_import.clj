(ns laser-show.timeline.midi-import
  "A Standard MIDI File's notes as a show's note placeholders. A file counts
   ticks per quarter note, so its notes are read in beats and its tempo is
   ignored. Pure: laser-show.state.midi-files reads the file."
  (:require [clojure.string :as str]
            [laser-show.timeline.takes :as takes])
  (:import [java.nio.charset StandardCharsets]
           [javax.sound.midi MetaMessage MidiEvent Sequence ShortMessage Track]))

(set! *warn-on-reflection* true)
(set! *unchecked-math* :warn-on-boxed)

(def ^:private ^:const track-name-type 0x03)

(def ^:private pitch-names
  ["C" "C#" "D" "D#" "E" "F" "F#" "G" "G#" "A" "A#" "B"])

(defn note-name
  "MIDI note n (0 to 127) by name, middle C (60) as \"C4\"."
  [n]
  (let [n (long n)]
    (str (pitch-names (rem n 12)) (dec (quot n 12)))))

(defn- events-of
  [^Track track]
  (mapv #(.get track (int %)) (range (.size track))))

(defn- track-name
  [events]
  (some (fn [^MidiEvent e]
          (let [m (.getMessage e)]
            (when (and (instance? MetaMessage m) (= track-name-type (.getType ^MetaMessage m)))
              (not-empty (str/trim (String. (.getData ^MetaMessage m) StandardCharsets/UTF_8))))))
        events))

(defn- close-note
  [{:keys [note channel velocity tick]} end-tick]
  {:note note :channel channel :velocity velocity :tick tick :end-tick end-tick})

(defn- add-event
  [{:keys [open] :as acc} ^MidiEvent e]
  (let [m (.getMessage e)]
    (if-not (instance? ShortMessage m)
      acc
      (let [^ShortMessage m m
            command (.getCommand m)
            channel (.getChannel m)
            note (.getData1 m)
            velocity (.getData2 m)
            k [channel note]]
        (cond
          (and (= ShortMessage/NOTE_ON command) (pos? velocity))
          (update-in acc [:open k] (fnil conj [])
                     {:note note :channel channel :velocity velocity :tick (.getTick e)})

          (and (or (= ShortMessage/NOTE_ON command) (= ShortMessage/NOTE_OFF command))
               (seq (get open k)))
          (-> acc
              (update :closed conj (close-note (first (get open k)) (.getTick e)))
              (update-in [:open k] subvec 1))

          :else acc)))))

(defn- note-item
  [^double ticks-per-beat {:keys [note channel velocity tick end-tick]}]
  {:name (note-name note)
   :timeline/start (/ (double tick) ticks-per-beat)
   :timeline/duration (max takes/min-clip-length (/ (- (double end-tick) (double tick)) ticks-per-beat))
   :midi {:note note :channel channel :velocity velocity}})

(defn- read-track
  [ticks-per-beat end-tick index events]
  (let [{:keys [open closed]} (reduce add-event {:open {} :closed []} events)
        unclosed (into [] (mapcat val) open)
        notes (into closed (map #(close-note % end-tick)) unclosed)]
    {:name (or (track-name events) (str "Track " (inc (long index))))
     :notes (mapv #(note-item ticks-per-beat %) (sort-by (juxt :tick :channel :note) notes))
     :unclosed (count unclosed)}))

(defn read-sequence
  "{:tracks [{:name :notes}] :unclosed n}: the tracks with notes, each an item in beats
   without :id, :type or :track-id, and how many never end (they run to the file's end).
   Throws ex-info for a file timed in SMPTE frames, which has no beats."
  [^Sequence sequence]
  (when-not (= Sequence/PPQ (.getDivisionType sequence))
    (throw (ex-info "This MIDI file is timed in SMPTE frames, not beats. Export it with beat (PPQ) timing." {})))
  (let [ticks-per-beat (double (.getResolution sequence))
        end-tick (.getTickLength sequence)
        tracks (into []
                     (comp (map-indexed (fn [i track] (read-track ticks-per-beat end-tick i (events-of track))))
                           (filter #(seq (:notes %))))
                     (.getTracks sequence))]
    {:tracks (mapv #(select-keys % [:name :notes]) tracks)
     :unclosed (transduce (map :unclosed) + 0 tracks)}))
