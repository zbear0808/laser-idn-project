(ns laser-show.input.mtc
  "MIDI timecode decoder: quarter-frames (0xF1, 8 per time value) and
   full-frame SysEx locates. Pure (step-quarter-frame, step-full-frame);
   its runtime atom is written on the MIDI receiver thread and read by the
   show clock, never through events: 100+ messages a second."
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
   :located? false})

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
  "Apply a quarter-frame data byte received at now-ns. Forward, :tc is the
   value + 2 frames and the anchor the value + 1.75 frames; reverse, the
   value is complete at piece 0. The first after a locate runs from there."
  [decoder qf-byte now-ns]
  (let [b (long qf-byte)
        piece (bit-and (bit-shift-right b 4) 7)
        value (bit-and b 0x0F)
        {:keys [last-piece run heard-ns direction located?]} decoder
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
                         :heard-ns now-ns
                         :located? false)
            located? (assoc :anchor-ns now-ns)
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
  "Locate to an MTC full-frame's time (sysex-data 7F <dev> 01 01 hh mm ss ff
   F7), dropping the pieces collected so far: :located? holds it there until a
   quarter-frame comes. Ignored when it isn't one."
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
             :located? true))))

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
