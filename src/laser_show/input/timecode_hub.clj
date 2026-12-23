(ns laser-show.input.timecode-hub
  "The one place a timecode position comes from. Each source (MTC, LTC,
   Art-Net) keeps a decoder with one anchor model: synced at a full time
   value, :anchor-seconds at :anchor-ns, :heard-ns the last arrival.
   position reads them all alike. The Art-Net decoder lives here; MTC's and
   LTC's in input.mtc and input.ltc."
  (:require [laser-show.animation.cue-timing :as cue-timing]
            [laser-show.common.util :as u]
            [laser-show.input.status :as status]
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
  "Where decoder is at now-ns: {:state :running (heard within 100 ms)
   |:freewheel|:stopped :seconds :fps :tc}; :seconds nil before a full value, where
   it stopped once stopped. A :located? decoder holds its anchor, with no freewheel."
  [{:keys [synced? located? heard-ns anchor-ns anchor-seconds direction fps] :as decoder} now-ns
   {:keys [freewheel-ms]}]
  (let [age-ms (when heard-ns (/ (- (double now-ns) (double heard-ns)) 1e6))
        state (cond
                (or (not synced?) (nil? age-ms)) :stopped
                (< age-ms running-ms) :running
                (and (not located?) (< age-ms (double freewheel-ms))) :freewheel
                :else :stopped)
        seconds (cond
                  (nil? anchor-seconds) nil
                  (or located? (not synced?)) (double anchor-seconds)
                  (= :stopped state) (stopped-seconds decoder)
                  :else (max 0.0 (+ (double anchor-seconds)
                                    (* (if (= :reverse direction) -1.0 1.0)
                                       (/ (- (double now-ns) (double anchor-ns)) 1e9)))))]
    {:state state
     :seconds seconds
     :fps fps
     :tc (when seconds (tc/seconds->tc seconds fps))}))

(def sources
  "The timecode sources Settings picks from: MIDI timecode, SMPTE LTC
   audio, Art-Net ArtTimeCode."
  [:mtc :ltc :artnet])

(defn- saved-ms
  ^double [x {:keys [lo hi default]}]
  (cue-timing/finite-in x (double lo) (double hi) (double default)))

(defn resolve-position
  "The position a chased show follows at now-ns from config's source, with :source and
   :level: offset -500..500 ms (else 0) added (+ runs the show earlier, never below 0),
   freewheel 500..5000 ms (else 500), source one of sources (else :mtc)."
  [config decoders now-ns]
  (let [source (or (u/seek #{(:source config)} sources) :mtc)
        offset-s (/ (saved-ms (:offset-ms config) status/timecode-offset-range) 1000.0)
        decoder (get decoders source)
        {:keys [seconds fps] :as pos} (position decoder now-ns
                                                {:freewheel-ms (saved-ms (:freewheel-ms config) status/timecode-freewheel-range)})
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
        (when-not (tc/missing-drop-frame? t)
          [t fps])))))

(defn step-artnet
  "The Art-Net decoder after one ArtTimeCode at now-ns: stream 0 only; an
   out-of-range field is dropped and counted; a packet one frame after the
   last within 250 ms runs, any other locates, stopped."
  [decoder fields now-ns]
  (if (not= artnet-master (:stream-id fields))
    decoder
    (if-let [[t fps] (artnet-time fields)]
      (let [{last-tc :tc last-fps :fps heard :heard-ns} decoder
            follows? (and last-tc (= fps last-fps) heard
                          (< (- (long now-ns) (long heard)) artnet-follows-ns)
                          (= t (tc/next-frame last-tc fps)))]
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
