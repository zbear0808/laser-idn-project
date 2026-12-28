(ns laser-show.state.midi-files
  "Standard MIDI Files (.mid) on disk, read for a timeline import."
  (:require [laser-show.timeline.midi-import :as midi-import])
  (:import [java.io File]
           [javax.sound.midi InvalidMidiDataException MidiSystem]))

(set! *warn-on-reflection* true)

(def max-bytes
  "The longest MIDI file read: 4 MiB, some half a million notes."
  (* 4 1024 1024))

(defn read-file
  "The notes of the MIDI file at path (midi-import/read-sequence). Throws
   ex-info whose message is a sentence for a notice when it can't use the file."
  [^String path]
  (let [file (File. path)]
    (when (> (.length file) (long max-bytes))
      (throw (ex-info (str (.getName file) " is larger than 4 MB, more than a MIDI file this app reads.") {})))
    (midi-import/read-sequence
     (try (MidiSystem/getSequence file)
          (catch InvalidMidiDataException e
            (throw (ex-info (str (.getName file) " isn't a MIDI file this app can read.") {} e)))))))
