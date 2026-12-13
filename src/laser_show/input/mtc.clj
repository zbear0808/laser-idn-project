(ns laser-show.input.mtc
  "MIDI timecode (MTC) decoder.

   Quarter-frame messages (0xF1) arrive 4 per frame, 8 per complete time
   value. Full-frame SysEx messages (F0 7F <dev> 01 01 hh mm ss ff F7) locate
   to a time without playing.

   The decoder is pure (step-quarter-frame, step-full-frame) and testable
   without MIDI hardware; laser-show.input.timecode-hub reads its
   position. The runtime atom below is written from the MIDI receiver
   thread and read by the show clock. MTC never goes through the event
   queue or the cljfx context: it's 100+ messages a second. The connected,
   enabled MIDI inputs feed this one decoder, or only the one
   [:config :timecode :mtc-input] names."
  (:require [laser-show.input.status :as status]
            [laser-show.input.timecode-hub :as hub]
            [laser-show.timeline.timecode :as tc]))

(def rate-codes
  "MTC rate code (bits 5-6 of the hours byte) -> frames per second."
  [24 25 29.97 30])

(def initial-decoder
  {:pieces [nil nil nil nil nil nil nil nil]
   :last-piece nil
   :run 0
   :heard-ns nil
   :synced? false
   :tc nil
   :fps nil
   :direction :forward
   :anchor-seconds nil
   :anchor-ns nil
   :located-ns nil})

(def ^:private resync-ns
  (* 1000000 (long (:default status/timecode-freewheel-range))))

(defn- assemble
  [pieces]
  (let [[p0 p1 p2 p3 p4 p5 p6 p7] (map long pieces)
        fps (rate-codes (bit-and (bit-shift-right p7 1) 3))]
    {:fps fps
     :tc {:h (bit-or p6 (bit-shift-left (bit-and p7 1) 4))
          :m (bit-or p4 (bit-shift-left (bit-and p5 3) 4))
          :s (bit-or p2 (bit-shift-left (bit-and p3 3) 4))
          :f (bit-or p0 (bit-shift-left (bit-and p1 1) 4))
          :drop? (tc/drop-frame? fps)}}))

(defn- frames-later
  [t fps n]
  (+ (tc/tc->seconds t fps) (/ (double n) (double fps))))

(defn step-quarter-frame
  "Apply a quarter-frame data byte (0nnn dddd: piece n, value d) received
   at now-ns.

   Forward: the 8 pieces run 0..7 and the time value is that of the frame
   when piece 0 was sent. Piece 7 arrives 1.75 frames later; by the next
   piece 0 it's 2 frames later, so :tc (what a display shows) is the value
   + 2 frames and the position anchor is the value + 1.75 frames.
   Reverse: pieces run 7..0 and the value is complete at piece 0."
  [decoder qf-byte now-ns]
  (let [b (long qf-byte)
        piece (bit-and (bit-shift-right b 4) 7)
        value (bit-and b 0x0F)
        {:keys [last-piece run heard-ns direction]} decoder
        gap? (or (nil? heard-ns) (> (- (long now-ns) (long heard-ns)) resync-ns))
        dir (cond
              (or gap? (nil? last-piece)) direction
              (= piece (mod (inc (long last-piece)) 8)) :forward
              (= piece (mod (dec (long last-piece)) 8)) :reverse
              :else nil)
        run (cond
              (nil? dir) 1
              gap? 1
              (not= dir direction) 2
              :else (inc (long run)))
        d (cond-> (assoc decoder
                         :pieces (assoc (:pieces decoder) piece value)
                         :last-piece piece
                         :run run
                         :direction (or dir direction)
                         :heard-ns now-ns)
            (and gap? (:synced? decoder))
            (assoc :synced? false
                   :anchor-seconds (hub/stopped-seconds decoder)
                   :anchor-ns now-ns))
        complete? (and (>= (long run) 8)
                       (= piece (if (= :reverse (:direction d)) 0 7)))]
    (if-not complete?
      d
      (let [{t :tc fps :fps} (assemble (:pieces d))
            forward? (= :forward (:direction d))]
        (assoc d
               :synced? true
               :fps fps
               :tc (tc/seconds->tc (frames-later t fps (if forward? 2 0)) fps)
               :anchor-seconds (frames-later t fps (if forward? 1.75 0))
               :anchor-ns now-ns)))))

(defn full-frame?
  "Is sysex-data (SysexMessage.getData: the bytes after F0) an MTC full-frame?"
  [sysex-data]
  (let [d (mapv #(bit-and (long %) 0xFF) sysex-data)]
    (and (>= (count d) 8)
         (= 0x7F (d 0))
         (= 0x01 (d 2))
         (= 0x01 (d 3)))))

(defn step-full-frame
  "Apply an MTC full-frame message: locate to its time. sysex-data is
   midi-clj's :data, i.e. 7F <dev> 01 01 hh mm ss ff F7. Pieces collected so
   far belong to the old position, so they're dropped. Ignored when it isn't
   a full-frame."
  [decoder sysex-data now-ns]
  (if-not (full-frame? sysex-data)
    decoder
    (let [d (mapv #(bit-and (long %) 0xFF) sysex-data)
          hr (d 4)
          fps (rate-codes (bit-and (bit-shift-right hr 5) 3))
          t {:h (bit-and hr 0x1F) :m (bit-and (d 5) 0x3F) :s (bit-and (d 6) 0x3F)
             :f (bit-and (d 7) 0x1F) :drop? (tc/drop-frame? fps)}]
      (assoc decoder
             :pieces (:pieces initial-decoder)
             :last-piece nil
             :run 0
             :tc t
             :fps fps
             :anchor-seconds (tc/tc->seconds t fps)
             :anchor-ns now-ns
             :located-ns now-ns))))

(defonce ^:private !state (atom initial-decoder))

(defn on-quarter-frame!
  "Called on the MIDI receiver thread with a quarter-frame's data byte."
  [qf-byte]
  (swap! !state step-quarter-frame qf-byte (System/nanoTime)))

(defn on-sysex!
  "Called on the MIDI receiver thread with a SysEx message's data bytes."
  [sysex-data]
  (when (full-frame? sysex-data)
    (swap! !state step-full-frame sysex-data (System/nanoTime))))

(defn decoder
  "The decoder as the MIDI receiver thread last left it, for
   laser-show.input.timecode-hub."
  []
  @!state)

(defn reset-decoder!
  "Forget everything received (tests)."
  []
  (reset! !state initial-decoder))
