(ns laser-show.profiling.jfr-profiler
  "The app's events in Java Flight Recorder, beside the JVM's own (garbage collection, threads, CPU):
   laser_show.Tick, .Render, .Send and .IdnPacket. Record with the :jfr alias or jcmd, and open the
   .jfr file in JDK Mission Control. Times are System/nanoTime; each event's emittedNs is that clock
   as the event was made, so the JVM's events can be put on it. Ask on? first: it reads a flag."
  (:require [clojure.tools.logging :as log])
  (:import [jdk.jfr AnnotationElement Category Event EventFactory EventType FlightRecorder FlightRecorderListener
            Name StackTrace ValueDescriptor]))

(set! *warn-on-reflection* true)
(set! *unchecked-math* :warn-on-boxed)

(defrecord ^:private Kind [^EventFactory factory ^EventType type])

(defn- kind
  [^String event-name fields]
  (try
    (let [factory (EventFactory/create [(AnnotationElement. Name event-name)
                                        (AnnotationElement. Category (into-array String ["Laser Show"]))
                                        (AnnotationElement. StackTrace false)]
                                       (into [(ValueDescriptor. Long/TYPE "emittedNs")]
                                             (map (fn [[^String field ^Class type]] (ValueDescriptor. type field)))
                                             fields))]
      (->Kind factory (.getEventType factory)))
    (catch Throwable t
      (log/warn t "Flight Recorder has no" event-name "events: they can't be made")
      nil)))

(defonce ^{:doc "One show clock tick: when it began, and when it published its snapshot."} tick-event
  (delay (kind "laser_show.Tick" [["tick" Long/TYPE] ["startNs" Long/TYPE] ["publishedNs" Long/TYPE]])))

(defonce ^{:doc "The render of a tick's cues: how long it took, their points, and the show's effects."} render-event
  (delay (kind "laser_show.Render" [["renderNs" Long/TYPE] ["points" Long/TYPE] ["effects" Long/TYPE]])))

(defonce ^{:doc "One send to a projector, as frame-profiler/record-send! has it; -1 for no tick or no device queue."} send-event
  (delay (kind "laser_show.Send" [["projector" String] ["driver" String] ["tick" Long/TYPE] ["takenNs" Long/TYPE]
                                  ["frameNs" Long/TYPE] ["sendNs" Long/TYPE] ["sentNs" Long/TYPE]
                                  ["queuedUs" Long/TYPE]])))

(defonce ^{:doc "One IDN packet: its sockets' ports and sequence number, which name it at the receiver, and when its encoding, its socket call and the call's return were."} idn-packet-event
  (delay (kind "laser_show.IdnPacket" [["projector" String] ["tick" Long/TYPE] ["fromPort" Long/TYPE] ["toPort" Long/TYPE]
                                       ["sequence" Long/TYPE] ["encodeNs" Long/TYPE] ["socketNs" Long/TYPE]
                                       ["sentNs" Long/TYPE]])))

(defn on?
  "Is a recording taking event (one of the vars above) now? Reads a flag: no lock, no throw. An
   event not made yet, or that can't be made, is off."
  [event]
  (and (realized? event)
       (if-some [^Kind k @event]
         (.isEnabled ^EventType (.-type k))
         false)))

(FlightRecorder/addListener
 (reify FlightRecorderListener
   (recorderInitialized [_ _recorder]
     (run! deref [tick-event render-event send-event idn-packet-event]))))

(defonce ^:private !failed? (atom false))

(defn emit!
  "Commit event with values, its fields in order after emittedNs. Never throws: the first failure is
   logged. Ask on? before making the values."
  [event values]
  (try
    (let [^Event e (.newEvent ^EventFactory (.-factory ^Kind @event))]
      (.set e 0 (System/nanoTime))
      (reduce (fn [^long i value] (.set e (int i) value) (inc i)) 1 values)
      (.commit e))
    (catch Throwable t
      (when (compare-and-set! !failed? false true)
        (log/warn t "A Flight Recorder event failed; its values were" (pr-str values)))))
  nil)
