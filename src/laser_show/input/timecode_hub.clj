(ns laser-show.input.timecode-hub
  "The one place a timecode position comes from. Each source (MIDI
   timecode, SMPTE LTC, Art-Net timecode) keeps a decoder whose anchor model is shared: a
   decoder is synced once it has a full time value, :anchor-seconds is the
   time at :anchor-ns (System/nanoTime), and :heard-ns is when the last
   frame or quarter-frame arrived. position reads any of them the same way,
   and status and mirror-status make the throttled readout app state
   holds. The Art-Net source's decoder lives here (on-artnet-tc!, called by
   the Art-Net node's receive thread); MTC's and LTC's live in input.mtc and
   input.ltc, whose receiver threads step them."
  (:require [laser-show.animation.cue-timing :as cue-timing]
            [laser-show.common.util :as u]
            [laser-show.timeline.timecode :as tc]))

(def ^:private running-ms
  100.0)

(defn stopped-seconds
  "Where decoder's timecode stopped: its anchor extrapolated to the last
   time it heard anything, or nil before it has an anchor."
  [{:keys [anchor-seconds anchor-ns heard-ns direction]}]
  (when anchor-seconds
    (let [run-ns (max 0.0 (- (double (or heard-ns 0)) (double anchor-ns)))]
      (max 0.0 (+ (double anchor-seconds)
                  (* (if (= :reverse direction) -1.0 1.0) (/ run-ns 1e9)))))))

(defn position
  "Where decoder's timecode is at now-ns: {:state :seconds :fps :tc}.
   :state is :running (heard within 100 ms), :freewheel (up to
   freewheel-ms, still extrapolating at nominal speed) or :stopped.
   :seconds is nil until a full time value arrived; when stopped it's
   where timecode stopped (or was located to)."
  [{:keys [synced? heard-ns anchor-ns anchor-seconds direction fps] :as decoder} now-ns
   {:keys [freewheel-ms]}]
  (let [age-ms (when heard-ns (/ (- (double now-ns) (double heard-ns)) 1e6))
        state (cond
                (or (not synced?) (nil? age-ms)) :stopped
                (< age-ms running-ms) :running
                (< age-ms (double freewheel-ms)) :freewheel
                :else :stopped)
        seconds (cond
                  (nil? anchor-seconds) nil
                  (not synced?) (double anchor-seconds)
                  (= :stopped state) (stopped-seconds decoder)
                  :else (max 0.0 (+ (double anchor-seconds)
                                    (* (if (= :reverse direction) -1.0 1.0)
                                       (/ (- (double now-ns) (double anchor-ns)) 1e9)))))]
    {:state state
     :seconds seconds
     :fps fps
     :tc (when seconds (tc/seconds->tc seconds fps))}))

(defn next-frame
  "The timecode one frame after t at fps."
  [t fps]
  (tc/seconds->tc (+ (tc/tc->seconds t fps) (/ 1.0 (double fps))) fps))

(defn missing-drop-frame?
  "Is t a drop-frame address that doesn't exist: frames 0 and 1 of a
   minute's first second, but every tenth minute's (ITU-R BR.780-2 §1.3)?"
  [{:keys [m s f drop?]}]
  (boolean (and drop? (zero? (long s)) (< (long f) 2) (pos? (mod (long m) 10)))))

(def sources
  "The timecode sources Settings picks from: MIDI timecode, SMPTE LTC
   audio, Art-Net ArtTimeCode."
  [:mtc :ltc :artnet])

(defn resolve-position
  "The position a chased show follows at now-ns: the source config
   ([:config :timecode]) picks, read from its decoder in positions
   ({source decoder}), with the offset added (+ runs the show earlier,
   never below 0). A source with no decoder is stopped with no position.
   The saved numbers are read here, against their ranges: :offset-ms
   -500..500 (else 0), :freewheel-ms 500..5000 (else 500); :source one of
   sources (else :mtc). Adds :source, and the decoder's :level."
  [config positions now-ns]
  (let [source (or (u/seek #{(:source config)} sources) :mtc)
        offset-s (/ (cue-timing/finite-in (:offset-ms config) -500.0 500.0 0.0) 1000.0)
        decoder (get positions source)
        {:keys [seconds fps] :as pos} (position decoder now-ns
                                                {:freewheel-ms (cue-timing/finite-in (:freewheel-ms config) 500.0 5000.0 500.0)})
        seconds (when seconds (max 0.0 (+ (double seconds) offset-s)))]
    (assoc pos
           :source source
           :level (:level decoder)
           :seconds seconds
           :tc (when seconds (tc/seconds->tc seconds fps)))))

(defn- status
  [{:keys [source state fps tc level]}]
  {:source source
   :state state
   :fps fps
   :text (when (and tc (not= :stopped state)) (tc/format-tc tc))
   :level level})

(defn mirror-status
  "The status map to store, given the stored one (or nil). Returns `old`
   itself when nothing needs writing."
  [old pos now-ms]
  (let [new (status pos)]
    (cond
      (= (dissoc old :at-ms) new) old
      (or (not= (select-keys old [:source :state :fps :level])
                 (select-keys new [:source :state :fps :level]))
          (>= (- (long now-ms) (long (:at-ms old 0))) 100)) (assoc new :at-ms now-ms)
      :else old)))

;; Art-Net 4 ArtTimeCode: the Type and StreamId fields
(def ^:private artnet-rates {0 24 1 25 2 29.97 3 30}) ; Art-Net 4 ArtTimeCode: Type 0 = Film (24fps), 1 = EBU (25fps), 2 = DF (29.97fps), 3 = SMPTE (30fps)
(def ^:private artnet-master 0) ; Art-Net 4 ArtTimeCode: StreamId value of 0x00 is the master

(def ^:private artnet-follows-ns 250000000)

(def initial-artnet
  "The Art-Net timecode decoder before any packet."
  {:synced? false :heard-ns nil :anchor-ns nil :anchor-seconds nil :fps nil :tc nil
   :direction :forward :dropped 0})

(defn- artnet-time
  [{:keys [frames seconds minutes hours type]}]
  (let [fps (when (int? type) (artnet-rates type))
        ok? #(and (int? %1) (<= 0 (long %1) (long %2)))]
    (when (and fps
               (ok? frames (dec (Math/round (double fps))))
               (ok? seconds 59) (ok? minutes 59) (ok? hours 23))
      (let [t {:h hours :m minutes :s seconds :f frames :drop? (tc/drop-frame? fps)}]
        (when-not (missing-drop-frame? t)
          [t fps])))))

(defn step-artnet
  "The Art-Net timecode decoder after one ArtTimeCode's fields
   ({:stream-id :frames :seconds :minutes :hours :type}, as
   dmx.artnet/decode gives them) received at now-ns. Each packet is the
   frame at its arrival (+0). Stream 0, the master, only; a field out of
   its range (frames for the Type's rate, hours 0-23, Type 0-3), or a
   drop-frame address that doesn't exist, is dropped and counted
   (:dropped). A packet one frame after the last, within 250 ms, runs; any
   other locates, stopped there."
  [decoder fields now-ns]
  (if (not= artnet-master (:stream-id fields))
    decoder
    (if-let [[t fps] (artnet-time fields)]
      (let [{last-tc :tc last-fps :fps heard :heard-ns} decoder
            follows? (and last-tc (= fps last-fps) heard
                          (< (- (long now-ns) (long heard)) artnet-follows-ns)
                          (= t (next-frame last-tc fps)))]
        (assoc decoder :synced? (boolean follows?) :heard-ns now-ns :anchor-ns now-ns
               :anchor-seconds (tc/tc->seconds t fps) :fps fps :tc t))
      (update decoder :dropped inc))))

(defonce ^:private !artnet (atom initial-artnet))

(defn on-artnet-tc!
  "The Art-Net source's entry point: laser-show.input.dmx-node's receive
   thread calls it with each ArtTimeCode's fields and its arrival
   (System/nanoTime). See step-artnet."
  [fields now-ns]
  (swap! !artnet step-artnet fields now-ns))

(defn artnet-decoder
  "The Art-Net timecode decoder as the last packet left it."
  []
  @!artnet)

(defn reset-artnet!
  "Forget every Art-Net packet received (tests)."
  []
  (reset! !artnet initial-artnet))

(defn current
  "resolve-position right now, of config ([:config :timecode]) over
   decoders ({source decoder}: MIDI timecode's and LTC's) and the Art-Net
   source's own."
  [config decoders]
  (resolve-position config (assoc decoders :artnet @!artnet) (System/nanoTime)))
