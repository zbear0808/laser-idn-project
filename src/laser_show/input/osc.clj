(ns laser-show.input.osc
  "OSC input through overtone/osc-clj: converts messages to input events,
   and opens and closes the server for input.devices, which owns it and
   calls these on its worker thread. App state holds plain data only."
  (:require [clojure.tools.logging :as log]
            [overtone.osc :as o]
            [laser-show.animation.cue-timing :as cue-timing]
            [laser-show.animation.types :as t]
            [laser-show.input.events :as input-events]))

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
    (integer? arg) (/ (double arg) 127.0)
    (number? arg) (double arg)
    :else 1.0))

(defn- bad-number?
  [arg]
  (and (number? arg) (nil? (cue-timing/finite arg))))

(defn- tap
  [[press :as evts]]
  (cond
    (input-events/note-on? press) (conj evts (assoc press :type :note-off :velocity 0.0))
    (input-events/trigger? press) (conj evts (-> press (assoc :type :trigger-release :state :released) (dissoc :value)))
    :else evts))

(defn- message-events
  [msg address-mappings]
  (let [address (:path msg)
        args (:args msg)
        mapping (get address-mappings address)]
    (if mapping
      (let [value (parse-osc-value (first args))
            channel 0]
        (case (:type mapping)
          :control-change
          (let [evts [(assoc (input-events/control-change :osc channel (:control mapping) value)
                             :path address)]]
            (if (and (:second-control mapping) (second args))
              (conj evts (assoc (input-events/control-change :osc channel 
                                                             (:second-control mapping) 
                                                             (parse-osc-value (second args)))
                                :path (str address "/y")))
              evts))
          
          :note
          (if (pos? value)
            [(assoc (input-events/note-on :osc channel (:note mapping) value) :path address)]
            [(assoc (input-events/note-off :osc channel (:note mapping)) :path address)])
          
          :trigger
          [(assoc (input-events/trigger :osc (:id mapping) 
                                        (if (pos? value) :pressed :released))
                  :path address)]
          
          []))
      (let [first-arg (first args)
            value (if (seq args) (parse-osc-value first-arg) 1.0)]
        [(assoc (input-events/trigger :osc address (if (pos? value) :pressed :released))
                :path address
                :value value)]))))

(defn osc-msg->events
  "The input events for an OSC message by mappings (pure); none for a
   non-finite number. A message without arguments presses and releases at
   once (tap)."
  [msg address-mappings]
  (if (some bad-number? (:args msg))
    []
    (cond-> (message-events msg address-mappings)
      (empty? (:args msg)) tap)))

(defn- value-only
  [{:keys [path value timestamp]}]
  {:type :control-change :source :osc :path path :value (t/clamp-unit value) :timestamp timestamp})

(defn step
  "One message after raised, the unmapped addresses last heard above 0:
   [raised' events]. Such an address presses on a rise from 0 and releases at 0;
   between them its value goes out as a control change with only its :path."
  [raised {address :path :as msg} address-mappings]
  (let [[event & more :as evts] (osc-msg->events msg address-mappings)]
    (cond
      (nil? event) [raised evts]
      (or (contains? address-mappings address) more (input-events/trigger-release? event)) [(disj raised address) evts]
      (contains? raised address) [raised [(value-only event)]]
      :else [(conj raised address) evts])))

(defn create-osc-handler
  "A server's handler of raw OSC messages, which remembers its raised addresses
   (step): while (get-state-fn), the OSC state, is enabled, it calls dispatch-fn
   with each event a message converts to."
  [dispatch-fn get-state-fn]
  (let [!raised (atom #{})]
    (fn [msg]
      (let [{:keys [enabled? address-mappings]} (get-state-fn)]
        (when enabled?
          (let [[raised evts] (step @!raised msg address-mappings)]
            (reset! !raised raised)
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

(defn open-server!
  "An OSC server on port with one listener for every message, handler.
   Returns it; throws when the port won't open."
  [port handler]
  (let [server (o/osc-server port)]
    (try
      (o/osc-listen server handler listener-key)
      (catch Exception e
        (close-server! server)
        (throw e)))
    (log/info "OSC server started on port" port)
    server))
