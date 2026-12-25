(ns laser-show.input.devices
  "Owns the MIDI inputs, the OSC server and the LTC audio line; app state holds only their status, which
   comes back as events through the asking effect's dispatch fn. One worker thread (input-devices) runs
   submit!'s requests one at a time, and lists the inputs every plug-check-ms while a MIDI one is connected.
   The registry holds what is open, and whoever takes an entry out closes it. release! closes all and
   drops requests until open!."
  (:require [clojure.string :as str]
            [clojure.tools.logging :as log]
            [laser-show.common.util :as u]
            [laser-show.common.worker :as worker]
            [laser-show.input.ltc :as ltc]
            [laser-show.input.midi :as midi]
            [laser-show.input.osc :as osc]
            [laser-show.input.router :as router]
            [laser-show.input.status :as status]
            [laser-show.state.core :as state]
            [laser-show.status.words :as words])
  (:import [java.util.concurrent RejectedExecutionException ScheduledFuture ScheduledThreadPoolExecutor
            ThreadFactory TimeUnit]))

(def plug-check-ms
  "How often the worker lists the MIDI inputs, while one is connected, to
   find one pulled out or plugged in again."
  3000)

(def ^:private nothing-open {:midi {} :osc nil :ltc nil :pulled #{} :refused #{} :plug-check nil})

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

(defn- midi-inputs
  []
  (let [{:keys [midi pulled]} @!registry]
    {:connected-devices (set (keys midi)) :pulled-devices pulled}))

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
            (if (keep! generation #(-> %
                                       (assoc-in [:midi input-name] (assoc midi-in :token token))
                                       (update :pulled disj input-name)))
              (log/info "Connected to MIDI input" input-name)
              (midi/close-input! midi-in))
            nil)
          (catch Exception e
            (when-not (contains? (:refused @!registry) input-name)
              (log/warn "Could not connect to MIDI input" input-name ":" (ex-message e)))
            (str "Could not connect to MIDI input " input-name ": " (u/error-text e))))))))

(defn- connect-named!
  [sources device-name generation]
  (if-let [source (midi/find-device sources device-name)]
    (connect-source! source generation)
    (str "MIDI input " device-name " not found")))

(defn- not-found
  [device-names]
  (let [one? (= 1 (count device-names))]
    (str (if one? "Saved MIDI input " "Saved MIDI inputs ") (str/join ", " device-names) " not found. To forget "
         (if one? "it, click Disconnect on its row" "them, click Disconnect on their rows")
         " in Settings → MIDI Configuration")))

(defn- connect-saved!
  [sources device-names generation]
  (let [{found true absent false} (group-by #(some? (midi/find-device sources %)) device-names)
        errors (cond-> (into [] (keep #(connect-named! sources % generation)) found)
                 (seq absent) (conj (not-found absent)))]
    (when (seq errors)
      (str/join ". " errors))))

(defn- connect!
  [{:keys [device-name device-names auto?]} generation]
  (cond
    device-names (connect-saved! (midi/list-devices) device-names generation)
    auto? (if-let [source (first (midi/list-devices))]
            (connect-source! source generation)
            "No MIDI input to connect to")
    :else (connect-named! (midi/list-devices) device-name generation)))

(defn- disconnect!
  [{:keys [device-name all?]}]
  (let [without #(if all? #{} (disj % device-name))]
    (swap! !registry #(-> % (update :pulled without) (update :refused without))))
  (doseq [midi-in (take-inputs! (when-not all? [device-name]))]
    (midi/close-input! midi-in)
    (log/info "Disconnected from MIDI input" (:name midi-in))))

(defn- check-plugs!
  [dispatch generation]
  (when-let [sources (and (worker/current? !runtime generation) (midi/list-devices))]
    (let [{:keys [midi pulled] :as before} @!registry
          by-name (into {} (map (juxt :name identity)) (reverse sources))
          gone (vec (sort (remove by-name (keys midi))))]
      (when (and (seq gone) (keep! generation #(update % :pulled into gone)))
        (log/warn "MIDI input gone:" (str/join ", " gone))
        (run! midi/close-input! (take-inputs! gone)))
      (let [refused (into #{} (filter #(connect-source! (by-name %) generation)) (filter by-name (sort pulled)))]
        (when (and (keep! generation #(assoc % :refused refused))
                   (or (seq gone) (not= refused (:refused before)) (not= pulled (:pulled @!registry))))
          (dispatch (merge {:event/type :input/midi-plugged :gone gone :available-devices (mapv :name sources)}
                           (midi-inputs))))))))

(defn- watch-plugs!
  [^ScheduledThreadPoolExecutor executor dispatch generation]
  (let [{:keys [midi pulled ^ScheduledFuture plug-check]} @!registry
        check ^Runnable (bound-fn* #(try
                                      (check-plugs! dispatch generation)
                                      (catch Throwable t
                                        (log/error t "Checking the MIDI inputs failed"))))]
    (some-> plug-check (.cancel false))
    (when (or (seq midi) (seq pulled))
      (try
        (let [scheduled (.scheduleWithFixedDelay executor check (long plug-check-ms) (long plug-check-ms) TimeUnit/MILLISECONDS)]
          (keep! generation #(assoc % :plug-check scheduled)))
        (catch RejectedExecutionException _ nil)))))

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
          (words/listen-failure port e))))))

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
                    (result :input/midi-connected request (midi-inputs) error))
    :midi/disconnect (do (disconnect! request)
                         (result :input/midi-disconnected request (midi-inputs) nil))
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
  [{:keys [op] :as request} dispatch generation executor]
  (when (worker/current? !runtime generation)
    (try
      (dispatch (perform request generation))
      (when (#{:midi/connect :midi/disconnect} op)
        (watch-plugs! executor dispatch generation))
      (catch Throwable t
        (log/error t "Input device request failed:" (:op request))))))

(defn submit!
  "Queue request {:op :request-id …} for the worker: :midi/list
   :midi/connect :midi/disconnect :osc/start :osc/stop :ltc/list :ltc/open
   :ltc/close; dispatch gets its result. False (logged) after release!, until open!."
  [request dispatch]
  (locking lock
    (if (worker/closed? !runtime)
      (do (log/warn "Input devices are released (the app stopped); dropping" (:op request))
          false)
      (worker/execute! !runtime
                       #(doto (ScheduledThreadPoolExecutor. 1 ^ThreadFactory (worker/daemon-factory "input-devices"))
                          (.setExecuteExistingDelayedTasksAfterShutdownPolicy false)
                          (.setRemoveOnCancelPolicy true))
                       (fn [generation executor] (run-request! request dispatch generation executor))))))

(defn open!
  "Take requests again after release! (app/start!, start-test!): the worker
   starts with the next one."
  []
  (locking lock
    (worker/open! !runtime)))

(defn release!
  "Close every MIDI input, the OSC server and the LTC line, once, on this
   thread: queued requests drop, the running one gets timeout-ms (what it
   opens then closes at once), later ones drop until open!. Idempotent; nil."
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
