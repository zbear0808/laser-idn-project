(ns laser-show.profiling.frame-profiler
  "Frame times, always on: each show clock tick's render in a ring of the last 1000 ticks, and each
   projector's sends in its own ring of 1000 (the projector's frame, the driver's send, the tick it
   drew). A recording writes one sample and copies nothing; recent-stats reads them all
   (latency/summarize). While Flight Recorder records, each sample is an event there too."
  (:require [laser-show.profiling.jfr-profiler :as jfr]
            [laser-show.profiling.latency :as latency])
  (:import [java.util.concurrent.atomic AtomicLong AtomicReferenceArray]))

(set! *warn-on-reflection* true)

(def ^:private ^:const capacity 1000)

(def ^:private ^:const window-ns 1000000000)

(def ^:private ^:const lookup-ticks 120)

(defrecord TickSample [tick ^long at-ns ^long render-ns])

(defrecord SendSample [tick ^long taken-ns ^long frame-ns ^long send-ns ^long sent-ns queued-us])

(defrecord Ring [^AtomicReferenceArray slots ^AtomicLong recorded driver-id projector-id label])

(defn- new-ring
  [driver-id projector-id label]
  (->Ring (AtomicReferenceArray. (int capacity)) (AtomicLong.) driver-id projector-id label))

(defn- put!
  [^Ring ring sample]
  (let [i (.getAndIncrement ^AtomicLong (.-recorded ring))]
    (.set ^AtomicReferenceArray (.-slots ring) (int (rem i capacity)) sample)))

(defn- samples
  [^Ring ring]
  (let [^AtomicReferenceArray slots (.-slots ring)
        recorded (.get ^AtomicLong (.-recorded ring))]
    (into [] (keep #(.get slots (int (rem (long %) capacity))))
          (range (- recorded (min recorded capacity)) recorded))))

(defn- samples-since
  [^Ring ring time-of ^long from-ns ^long most]
  (let [^AtomicReferenceArray slots (.-slots ring)
        recorded (.get ^AtomicLong (.-recorded ring))
        oldest (- recorded (min recorded capacity most))]
    (loop [i (dec recorded)
           acc ()]
      (if (< i oldest)
        (vec acc)
        (let [sample (.get slots (int (rem i capacity)))]
          (cond
            (nil? sample) (recur (dec i) acc)
            (>= (long (time-of sample)) from-ns) (recur (dec i) (conj acc sample))
            :else (vec acc)))))))

(defonce ^:private tick-ring
  (new-ring nil nil nil))

(defonce ^:private !send-rings
  (atom {}))

(defn record-tick!
  "Record a published tick: its number, when it began (started-ns) and when
   it was published (at-ns)."
  [tick started-ns at-ns]
  (put! tick-ring (TickSample. tick (long at-ns) (- (long at-ns) (long started-ns))))
  (when (jfr/on? jfr/tick-event)
    (jfr/emit! jfr/tick-event [(long tick) (long started-ns) (long at-ns)])))

(defn send-ring
  "The send ring of projector-id through driver-id, shown as label: made
   once, kept for every engine of that projector and driver."
  [driver-id projector-id label]
  (let [k [driver-id projector-id]]
    (if-let [ring (get @!send-rings k)]
      ring
      (get (swap! !send-rings #(cond-> % (not (contains? % k)) (assoc k (new-ring driver-id projector-id label)))) k))))

(defn unlist-sends!
  "Leave the send rings of projector-ids out of the frame stats and
   send-samples. An engine made before goes on recording into its own."
  [projector-ids]
  (let [unlisted (set projector-ids)]
    (swap! !send-rings (fn [rings] (into {} (remove (fn [[[_ id] _]] (contains? unlisted id))) rings)))
    nil))

(defn- id-text [id]
  (if (keyword? id) (name id) (str id)))

(defn record-send!
  "Record one send to ring: the tick it drew (or nil), when its engine took
   the frame, the projector's frame and the driver's send in ns, when the send
   returned, and a buffered driver's device queue in µs (or nil)."
  [ring tick taken-ns frame-ns send-ns sent-ns queued-us]
  (put! ring (SendSample. tick (long taken-ns) (long frame-ns) (long send-ns) (long sent-ns) queued-us))
  (when (jfr/on? jfr/send-event)
    (jfr/emit! jfr/send-event [(id-text (.-projector-id ^Ring ring)) (id-text (.-driver-id ^Ring ring))
                               (if tick (long tick) -1) (long taken-ns) (long frame-ns) (long send-ns) (long sent-ns)
                               (if queued-us (long queued-us) -1)])))

(defn sends-since
  "ring's sends that returned at from-ns or later, oldest first: at most its
   last 1000. Reads those alone."
  [ring from-ns]
  (samples-since ring :sent-ns from-ns capacity))

(defn tick-samples
  "The tick ring's samples, oldest first."
  []
  (samples tick-ring))

(defn- rings-with
  [samples-of]
  (mapv (fn [^Ring ring]
          {:driver-id (.-driver-id ring)
           :projector-id (.-projector-id ring)
           :label (.-label ring)
           :samples (samples-of ring)})
        (vals @!send-rings)))

(defn send-samples
  "Every send ring as {:driver-id :projector-id :label :samples}, its samples
   oldest first."
  []
  (rings-with samples))

(defn recent-stats
  "The frame stats of the second before now-ns (latency/summarize), nil with
   no tick in it. Reads only that second's sends, and at most the newest 120
   ticks: the second's at 60 Hz, and those its oldest sends drew."
  [now-ns]
  (let [from (- (long now-ns) window-ns)]
    (latency/summarize (samples-since tick-ring :at-ns (- from window-ns) lookup-ticks)
                       (rings-with #(sends-since % from))
                       now-ns window-ns)))
