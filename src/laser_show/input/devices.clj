(ns laser-show.input.devices
  "Owns the MIDI inputs, the OSC server and the audio input LTC is read
   from. App state never holds one, only their status as plain data
   ([:backend :input :midi :available-devices :connected-devices],
   [:backend :input :osc :server-running? :port], [:backend :input :ltc]),
   which comes back as events.

   - One worker thread (input-devices) runs the requests submit! queues, one
     at a time, so listing the MIDI inputs or opening a port never holds up
     the event thread: list the MIDI inputs, connect one (by name, or the
     first for Auto-Connect), disconnect one or all, start or stop the OSC
     server, or connect the inputs a show saved (:device-names); list the
     audio inputs, open one for LTC (:device, :channel) or close it.
     The input handlers (events/handlers/input.clj) make them with
     registered effects (:input/midi-list, …), each with a :request-id.
   - The worker sends each result as an event, plain data, through the
     dispatch fn of the effect that asked, so a stopped app's is dropped:
     :input/midi-listed, :input/midi-connected and :input/midi-disconnected
     (with the connected inputs' names), :input/osc-started (listening, and
     on which port) and :input/osc-stopped, :timecode/ltc-listed
     (:devices), :timecode/ltc-opened (the :device and :channel open now)
     and :timecode/ltc-closed; with :error, a sentence for a
     notice, when it couldn't. Their handlers take only the latest request's.
   - The registry (a runtime atom) holds what is open: each connected
     input's midi-in (device, transmitter, receiver) by its name, the
     server with its port, and the LTC line with its reader thread
     (ltc-capture, which steps input.ltc's decoder). Only the worker
     opens; whoever takes an entry out of the registry closes it, so each
     port is closed once.
   - Connecting an input already connected (the same device: list-devices'
     javax.sound.midi :device, not only its name) or starting the server on
     the port it listens on opens nothing; disconnecting an input that isn't
     connected or stopping a server that doesn't run closes nothing. An
     input hands its messages to the input router (router/dispatch!) only
     while its connection is the registered one: one message, one delivery.
   - release! (app/stop!) closes everything, once, and drops requests until
     open! (app/start!, start-test!); a port the running request opens after
     it is closed at once. Before the first release! the worker starts with
     the first request, so tests without an app can use it."
  (:require [clojure.string :as str]
            [clojure.tools.logging :as log]
            [laser-show.common.util :as u]
            [laser-show.common.worker :as worker]
            [laser-show.input.ltc :as ltc]
            [laser-show.input.midi :as midi]
            [laser-show.input.osc :as osc]
            [laser-show.input.router :as router]
            [laser-show.input.status :as status]
            [laser-show.state.core :as state])
  (:import [java.util.concurrent Executors]))

(def ^:private nothing-open {:midi {} :osc nil :ltc nil})

(defonce ^{:private true}
  !registry
  (atom nothing-open))

(defonce ^{:private true}
  !runtime
  (atom worker/idle))

(defonce ^:private lock (Object.))

(defn open-ports
  "What is open now, as plain data: {:midi #{input name …} :osc port, or
   nil when the server doesn't run}."
  []
  (let [{:keys [midi osc]} @!registry]
    {:midi (set (keys midi)) :osc (:port osc)}))

(defn open-ltc
  "The LTC audio input open now, {:device :channel}, or nil."
  []
  (some-> (:ltc @!registry) (select-keys [:device :channel])))

(defn- keep!
  [generation f]
  (locking lock
    (when (worker/current? !runtime generation)
      (swap! !registry f)
      true)))

(defn- take-inputs!
  [names]
  (let [[old _] (swap-vals! !registry update :midi #(if names (apply dissoc % names) {}))]
    (vals (cond-> (:midi old) names (select-keys names)))))

(defn- take-server!
  []
  (let [[old _] (swap-vals! !registry assoc :osc nil)]
    (:osc old)))

(defn- registered?
  [input-name token]
  (identical? token (get-in @!registry [:midi input-name :token])))

(defn- input-handlers
  [input-name token]
  (let [midi-state #(let [state (state/get-raw-state)]
                      (assoc (get-in state (status/midi-path))
                             :connected-devices (if (registered? input-name token) #{input-name} #{})
                             :mtc-input (get-in state [:config :timecode :mtc-input])
                             :clock-input (get-in state [:config :midi :clock-input])
                             :mmc-device-id (midi/mmc-device-id (get-in state [:config :midi :mmc-device-id]))))]
    [(midi/create-midi-handler input-name #(router/dispatch! %) midi-state)
     (midi/create-sysex-handler input-name midi-state)]))

(defn- connect-source!
  [source generation]
  (let [input-name (:name source)]
    (if (u/seek #(identical? (:device source) (:device %)) (vals (:midi @!registry)))
      nil
      (let [token (Object.)
            [on-short on-sysex] (input-handlers input-name token)]
        (run! midi/close-input! (take-inputs! [input-name]))
        (try
          (let [midi-in (midi/open-input! source on-short on-sysex)]
            (if (keep! generation #(assoc-in % [:midi input-name] (assoc midi-in :token token)))
              (log/info "Connected to MIDI input" input-name)
              (midi/close-input! midi-in))
            nil)
          (catch Exception e
            (log/warn "Could not connect to MIDI input" input-name ":" (ex-message e))
            (str "Could not connect to MIDI input " input-name)))))))

(defn- connect-named!
  [sources device-name generation]
  (if-let [source (midi/find-device sources device-name)]
    (connect-source! source generation)
    (str "MIDI input " device-name " not found")))

(defn- connect!
  [{:keys [device-name device-names auto?]} generation]
  (cond
    device-names (let [sources (midi/list-devices)]
                   (some->> (keep #(connect-named! sources % generation) device-names) seq (str/join ". ")))
    auto? (if-let [source (first (midi/list-devices))]
            (connect-source! source generation)
            "No MIDI input to connect to")
    :else (connect-named! (midi/list-devices) device-name generation)))

(defn- disconnect!
  [{:keys [device-name all?]}]
  (doseq [midi-in (take-inputs! (when-not all? [device-name]))]
    (midi/close-input! midi-in)
    (log/info "Disconnected from MIDI input" (:name midi-in))))

(defn- osc-state
  []
  (get-in (state/get-raw-state) (status/osc-path)))

(defn- start-server!
  [{:keys [port]} generation]
  (let [listening (:osc @!registry)]
    (when-not (and listening (= port (:port listening)))
      (some-> (take-server!) :server osc/close-server!)
      (try
        (let [server (osc/open-server! port (osc/create-osc-handler #(router/dispatch! %) osc-state))]
          (when-not (keep! generation #(assoc % :osc {:server server :port port}))
            (osc/close-server! server))
          nil)
        (catch Exception e
          (log/error "Could not start the OSC server on port" port ":" (ex-message e))
          (str "Could not listen for OSC on port " port))))))

(defn- take-ltc!
  []
  (let [[old _] (swap-vals! !registry assoc :ltc nil)]
    (:ltc old)))

(def ^:private ltc-join-ms 1000)

(defn- stop-ltc!
  [{:keys [running? ^Thread thread device] :as entry} join-ms]
  (when entry
    (reset! running? false)
    (ltc/close-line! (:line entry))
    (worker/join-fully thread join-ms)
    (when (.isAlive thread)
      (log/warn "LTC reader thread for" device "did not end within" join-ms "ms"))
    (ltc/silent!)))

(defn- ltc-reader
  [line device channel running?]
  (let [{:keys [channels sample-rate]} line]
    (worker/daemon-thread "ltc-capture"
                          (fn []
                            (try
                              (ltc/read-loop! line
                                              (fn [samples frames end-ns]
                                                (ltc/on-chunk! samples frames channels channel sample-rate end-ns))
                                              running?)
                              (catch Throwable t
                                (when @running?
                                  (log/warn t "LTC input" device "stopped reading")))
                              (finally
                                (if @running? (ltc/lost!) (ltc/silent!))))))))

(defn- reading?
  [device channel]
  (let [open (:ltc @!registry)]
    (and open (.isAlive ^Thread (:thread open)) (= device (:device open)) (= channel (:channel open)))))

(defn- start-reader!
  [line device channel generation]
  (let [running? (atom true)
        thread (ltc-reader line device channel running?)]
    (ltc/reset-decoder!)
    (if (keep! generation #(assoc % :ltc {:line line :thread thread :running? running? :device device :channel channel}))
      (do (.start ^Thread thread)
          (log/info "Reading LTC from" device "channel" (inc (long channel))))
      (ltc/close-line! line))
    nil))

(defn- open-ltc!
  [{:keys [device channel]} generation]
  (let [channel (long (status/ltc-channel channel))]
    (when-not (reading? device channel)
      (stop-ltc! (take-ltc!) ltc-join-ms)
      (try
        (let [line (ltc/open-line! device)]
          (if (< channel (long (:channels line)))
            (start-reader! line device channel generation)
            (do (ltc/close-line! line)
                (str "The audio input " device " has no channel " (inc channel)))))
        (catch Exception e
          (log/warn "Could not open the audio input" device ":" (ex-message e))
          (str "Could not open the audio input " device))))))

(defn- result
  [type request status error]
  (cond-> (merge {:event/type type :request-id (:request-id request)} (select-keys request [:save? :document-id]) status)
    error (assoc :error error)))

(defn- perform
  [{:keys [op] :as request} generation]
  (case op
    :midi/list (result :input/midi-listed request {:available-devices (midi/list-device-names)} nil)
    :midi/connect (let [error (connect! request generation)]
                    (result :input/midi-connected request {:connected-devices (:midi (open-ports))} error))
    :midi/disconnect (do (disconnect! request)
                         (result :input/midi-disconnected request {:connected-devices (:midi (open-ports))} nil))
    :osc/start (let [error (start-server! request generation)
                     port (:osc (open-ports))]
                 (result :input/osc-started request
                         {:server-running? (some? port) :port (or port (:port request))}
                         error))
    :osc/stop (do (some-> (take-server!) :server osc/close-server!)
                  (result :input/osc-stopped request {:server-running? false} nil))
    :ltc/list (result :timecode/ltc-listed request {:devices (ltc/list-inputs)} nil)
    :ltc/open (let [error (open-ltc! request generation)]
                (result :timecode/ltc-opened request
                        (merge {:device nil :channel (:channel request)} (open-ltc))
                        error))
    :ltc/close (do (stop-ltc! (take-ltc!) ltc-join-ms)
                   (result :timecode/ltc-closed request {} nil))))

(defn- run-request!
  [request dispatch generation]
  (when (worker/current? !runtime generation)
    (try
      (dispatch (perform request generation))
      (catch Throwable t
        (log/error t "Input device request failed:" (:op request))))))

(defn submit!
  "Queue request for the worker thread: {:op … :request-id …}, :op one of
   :midi/list, :midi/connect (:device-name; or :auto?; or :device-names,
   each connected, the others left as they are), :midi/disconnect
   (:device-name, or :all?), :osc/start (:port), :osc/stop, :ltc/list,
   :ltc/open (:device, :channel 0-based: the line open now is closed
   first, the same one again opens nothing) and :ltc/close. dispatch
   gets its result (see the ns doc), with the request's :save? and
   :document-id when it had them. False (logged) after release!, until
   open!."
  [request dispatch]
  (locking lock
    (if (worker/closed? !runtime)
      (do (log/warn "Input devices are released (the app stopped); dropping" (:op request))
          false)
      (worker/execute! !runtime
                       #(Executors/newSingleThreadExecutor (worker/daemon-factory "input-devices"))
                       (fn [generation _] (run-request! request dispatch generation))))))

(defn open!
  "Take requests again after release! (app/start!, start-test!): the worker
   starts with the next one."
  []
  (locking lock
    (worker/open! !runtime)))

(defn release!
  "Close every MIDI input, the OSC server and the LTC line (its reader
   thread joined), once, on this thread, whatever
   app state says: the requests not yet run are dropped, the one running
   gets up to timeout-ms to finish (a port it opens now is closed at once,
   not kept), and later requests are dropped until open!. Idempotent; nil."
  [timeout-ms]
  (let [{:keys [executor]} (locking lock (worker/close! !runtime))]
    (worker/stop! executor timeout-ms
                  #(log/warn "Input devices: the running request did not finish within" timeout-ms "ms"))
    (let [[{:keys [midi osc ltc]} _] (reset-vals! !registry nothing-open)]
      (run! midi/close-input! (vals midi))
      (some-> osc :server osc/close-server!)
      (stop-ltc! ltc timeout-ms)
      (when (or (seq midi) osc ltc)
        (log/info "Input devices released:" (count midi) "MIDI input(s),"
                  (if osc (str "the OSC server on port " (:port osc)) "no OSC server")
                  (if ltc (str "and the LTC line from " (:device ltc)) "and no LTC line"))))
    nil))
