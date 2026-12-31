(ns laser-show.input.osc
  "OSC input through overtone/osc-clj: converts messages to input events,
   and opens and closes the server for input.devices, which owns it and
   calls these on its worker thread. App state holds plain data only."
  (:require [clojure.tools.logging :as log]
            [overtone.osc :as o]
            [overtone.osc.peer :as peer]
            [laser-show.animation.cue-timing :as cue-timing]
            [laser-show.animation.types :as t]
            [laser-show.input.events :as input-events])
  (:import [java.net DatagramSocket]
           [java.nio.channels DatagramChannel]))

(def default-mappings
  "Default OSC address mappings for common controllers like TouchOSC.
   Maps OSC addresses to event configurations."
  {"/fader1" {:type :control-change :control 1}
   "/fader2" {:type :control-change :control 2}
   "/fader3" {:type :control-change :control 3}
   "/fader4" {:type :control-change :control 4}
   "/fader5" {:type :control-change :control 5}
   "/fader6" {:type :control-change :control 6}
   "/fader7" {:type :control-change :control 7}
   "/fader8" {:type :control-change :control 8}
   "/1/fader1" {:type :control-change :control 1}
   "/1/fader2" {:type :control-change :control 2}
   "/1/fader3" {:type :control-change :control 3}
   "/1/fader4" {:type :control-change :control 4}
   "/xy/1" {:type :control-change :control 20 :second-control 21}
   "/1/xy" {:type :control-change :control 20 :second-control 21}
   "/grid/1/1" {:type :note :note 0}
   "/grid/1/2" {:type :note :note 1}
   "/grid/1/3" {:type :note :note 2}
   "/grid/1/4" {:type :note :note 3}
   "/grid/1/5" {:type :note :note 4}
   "/grid/1/6" {:type :note :note 5}
   "/grid/1/7" {:type :note :note 6}
   "/grid/1/8" {:type :note :note 7}
   "/grid/2/1" {:type :note :note 8}
   "/grid/2/2" {:type :note :note 9}
   "/grid/2/3" {:type :note :note 10}
   "/grid/2/4" {:type :note :note 11}
   "/grid/2/5" {:type :note :note 12}
   "/grid/2/6" {:type :note :note 13}
   "/grid/2/7" {:type :note :note 14}
   "/grid/2/8" {:type :note :note 15}
   "/play" {:type :trigger :id :play}
   "/stop" {:type :trigger :id :stop}
   "/pause" {:type :trigger :id :pause}
   "/record" {:type :trigger :id :record}
   "/1/play" {:type :trigger :id :play}
   "/1/stop" {:type :trigger :id :stop}})

(defn- parse-osc-value
  [arg]
  (cond
    (not (number? arg)) nil
    (contains? #{0 1} arg) (double arg)
    (integer? arg) (input-events/midi-to-normalized arg)
    :else (double arg)))

(defn- bad-number?
  [arg]
  (and (number? arg) (nil? (cue-timing/finite arg))))

(defn- tap
  [[press :as evts]]
  (cond
    (input-events/note-on? press) (conj evts (assoc press :type :note-off :velocity 0.0))
    (input-events/trigger? press) (conj evts (-> press (assoc :type :trigger-release :state :released) (dissoc :value)))
    :else evts))

(defn- mapped-events
  [{:keys [type control second-control note id]} address value second-value]
  (case type
    :control-change
    (cond-> [(assoc (input-events/control-change :osc 0 control value) :path address)]
      (and second-control second-value)
      (conj (assoc (input-events/control-change :osc 0 second-control second-value) :path (str address "/y"))))

    :note
    [(assoc (if (pos? value) (input-events/note-on :osc 0 note value) (input-events/note-off :osc 0 note))
            :path address)]

    :trigger
    [(assoc (input-events/trigger :osc id (if (pos? value) :pressed :released)) :path address)]

    []))

(defn- message-events
  [{address :path :keys [args]} address-mappings]
  (let [value (if (seq args) (parse-osc-value (first args)) 1.0)
        mapping (get address-mappings address)]
    (cond
      (nil? value) []
      mapping (mapped-events mapping address value (parse-osc-value (second args)))
      :else [(assoc (input-events/trigger :osc address (if (pos? value) :pressed :released))
                    :path address
                    :value value)])))

(defn osc-msg->events
  "The input events for an OSC message by mappings (pure): integers 0 and 1 are
   off and on, any other n/127; none for a non-finite number, text or a blob. A
   message without arguments presses and releases at once (tap)."
  [msg address-mappings]
  (if (some bad-number? (:args msg))
    []
    (cond-> (message-events msg address-mappings)
      (empty? (:args msg)) tap)))

(defn- value-only
  [{:keys [path value timestamp]}]
  {:type :control-change :source :osc :path path :value (t/clamp-unit value) :timestamp timestamp})

(def ^:private nothing-heard
  {:raised #{} :faders #{} :wide #{}})

(defn- above?
  [arg limit]
  (and (number? arg) (> arg limit)))

(defn- hear
  [heard {:keys [path args]}]
  (let [value (first args)]
    (cond-> (update heard :raised (if (above? value 0) conj disj) path)
      (and (above? value 0) (not (== value 1))) (update :faders conj path)
      (some #(above? % 1) args) (update :wide conj path))))

(defn- in-range
  [{:keys [wide]} {:keys [path] :as msg}]
  (cond-> msg
    (contains? wide path) (update :args (partial mapv #(if (and (integer? %) (== % 1)) (input-events/midi-to-normalized %) %)))))

(defn- step
  [heard {address :path :as msg} address-mappings]
  (let [heard' (hear heard msg)
        [event & more :as evts] (osc-msg->events (in-range heard' msg) address-mappings)
        fader? (contains? (:faders heard') address)]
    (cond
      (nil? event) [heard evts]
      (not fader?) [heard' evts]
      (and (contains? (:raised heard) address) (not (contains? address-mappings address))
           (not more) (input-events/trigger? event)) [heard' [(value-only event)]]
      :else [heard' (mapv #(assoc % :fader? true) evts)])))

(defn create-osc-handler
  "A server's handler of raw OSC messages: calls dispatch-fn with each event while (get-state-fn) is
   enabled. An address that ever sent a value above 0 other than 1 is a :fader?, pressing (unmapped) only
   on a rise from 0, a button on every 1; after a value above 1, its integer 1 is 1/127."
  [dispatch-fn get-state-fn]
  (let [!heard (atom nothing-heard)]
    (fn [msg]
      (let [{:keys [enabled? address-mappings]} (get-state-fn)]
        (when enabled?
          (let [[heard evts] (step @!heard msg address-mappings)]
            (reset! !heard heard)
            (run! dispatch-fn evts)))))))

(def ^:private listener-key
  :laser-show-handler)

(defn close-server!
  "Removes our listener from server, then closes it. Each step is attempted
   independently."
  [server]
  (try
    (o/osc-rm-listener server listener-key)
    (catch Exception e
      (log/warn "Error removing the OSC listener:" (.getMessage e))))
  (try
    (o/osc-close server)
    (catch Exception e
      (log/warn "Error closing the OSC server:" (.getMessage e))))
  (log/info "OSC server stopped")
  server)

(defn- check-free!
  [port]
  (.close (DatagramSocket. (int port))))

(def ^:private listen-join-ms 1000)

(defn- abandon!
  [{:keys [running? ^DatagramChannel chan ^Thread listen-thread]}]
  (try
    (dosync (ref-set running? false))
    (peer/bind-chan! chan 0)
    (.join listen-thread (long listen-join-ms))
    (finally (.close chan))))

(defn- bound-server!
  [port]
  (check-free! port)
  (let [server (peer/peer true true)]
    (try
      (peer/bind-chan! (:chan server) port)
      server
      (catch Exception e
        (abandon! server)
        (throw e)))))

(defn open-server!
  "An OSC server on port with one listener for every message, handler.
   Returns it; throws when the port won't open, leaving no socket and no
   listening thread: osc-clj's own osc-server leaves both."
  [port handler]
  (let [server (bound-server! port)]
    (try
      (o/osc-listen server handler listener-key)
      (catch Exception e
        (close-server! server)
        (throw e)))
    (log/info "OSC server started on port" port)
    server))
