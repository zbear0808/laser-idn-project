(ns laser-show.test-support.midi-sequence
  "MIDI files for tests, as javax.sound.midi builds and writes them."
  (:import [java.io File]
           [javax.sound.midi MetaMessage MidiEvent MidiSystem Sequence ShortMessage]))

(def ticks-per-beat 480)

(defn midi-sequence
  "A Sequence with a track per entry of tracks, each a vector of
   [:name text], [:tempo microseconds-per-beat], [:on tick channel note velocity]
   and [:off tick channel note]."
  ([tracks] (midi-sequence Sequence/PPQ tracks))
  ([division tracks]
   (let [sq (Sequence. (float division) (int ticks-per-beat))]
     (doseq [events tracks
             :let [track (.createTrack sq)]
             [kind & args] events]
       (.add track
             (case kind
               :name (let [data (.getBytes ^String (first args) "UTF-8")]
                       (MidiEvent. (MetaMessage. 0x03 data (alength data)) 0))
               :tempo (let [us (long (first args))]
                        (MidiEvent. (MetaMessage. 0x51 (byte-array (map #(unchecked-byte (bit-shift-right us %)) [16 8 0])) 3) 0))
               :on (let [[tick ch note velocity] args]
                     (MidiEvent. (ShortMessage. ShortMessage/NOTE_ON (int ch) (int note) (int velocity)) (long tick)))
               :off (let [[tick ch note] args]
                      (MidiEvent. (ShortMessage. ShortMessage/NOTE_OFF (int ch) (int note) 0) (long tick))))))
     sq)))

(defn write-midi!
  "Writes sequence to file as a type 1 MIDI file and returns file."
  ^File [^Sequence sequence ^File file]
  (MidiSystem/write sequence 1 file)
  file)
