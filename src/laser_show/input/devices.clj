(ns laser-show.input.devices
  "Owns the MIDI inputs, the OSC server and the LTC audio line, and reports their status as events through
   the asking effect's dispatch fn. One worker thread (input-devices) runs submit!'s requests one at a
   time, and every plug-check-ms opens what [:config] names and isn't open (input.status/wanted-devices);
   only a request, or an input that went, closes one. The registry holds what is open, and whoever takes
   an entry out closes it. release! closes all and drops requests until open!."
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
  (:import [java.util.concurrent RejectedExecutionException ScheduledThreadPoolExecutor ThreadFactory TimeUnit]))

(def plug-check-ms
  "How often the worker checks that what the settings name is open, and that
   the open MIDI inputs are still there."
  3000)

(def ^:private nothing-open
  {:midi {} :osc nil :ltc nil
   :failed {:midi #{} :osc #{} :ltc #{} :check #{}}
   :ltc-tries nil
   :midi-told? false :checking? false})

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

(defn- failed
  [kind]
  (get-in @!registry [:failed kind]))

(defn- settle!
  [generation kind still failures]
  (let [before (failed kind)
        now (into (set still) (keys failures))]
    (doseq [[k {:keys [why]}] failures :when (not (contains? before k))]
      (log/warn why))
    (keep! generation #(assoc-in % [:failed kind] now))
    (not= before now)))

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
                      (assoc (status/midi-state state)
                             :connected-devices (if (registered? input-name token) #{input-name} #{})
                             :mtc-input (get-in state [:config :timecode :mtc-input])
                             :clock-input (get-in state [:config :midi :clock-input])
                             :mmc-device-id (midi/mmc-device-id (get-in state [:config :midi :mmc-device-id]))))]
    [(midi/create-midi-handler input-name #(router/dispatch! %) midi-state)
     (midi/create-sysex-handler input-name midi-state)]))

(defn- midi-inputs
  []
  {:connected-devices (set (keys (:midi @!registry)))})

(defn- open-input!
  [{input-name :name :as source} generation]
  (when-not (u/seek #(identical? (:device source) (:device %)) (vals (:midi @!registry)))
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
          (let [text (str "Could not connect to MIDI input " input-name ": ")]
            {:error (str text (u/error-text e)) :why (str text (ex-message e))}))))))

(defn- connect-source!
  [{input-name :name :as source} generation]
  (let [failure (open-input! source generation)]
    (settle! generation :midi (disj (failed :midi) input-name) (when failure {input-name failure}))
    (:error failure)))

(defn- listed
  [what list-them]
  (try
    (list-them)
    (catch Exception e
      (log/warn "Could not list the" what "inputs:" (ex-message e))
      [])))

(defn- connect!
  [{:keys [device-name auto?]} generation]
  (let [sources (listed "MIDI" midi/list-devices)
        source (if auto? (first sources) (midi/find-device sources device-name))]
    (cond
      source (connect-source! source generation)
      auto? "No MIDI input to connect to"
      :else (str "MIDI input " device-name " not found"))))

(defn- disconnect!
  [{:keys [device-name all?]} generation]
  (settle! generation :midi (if all? #{} (disj (failed :midi) device-name)) nil)
  (doseq [midi-in (take-inputs! (when-not all? [device-name]))]
    (midi/close-input! midi-in)
    (log/info "Disconnected from MIDI input" (:name midi-in))))

(defn- check-midi!
  [names generation]
  (let [{before :midi told? :midi-told?} @!registry]
    (when-let [sources (when (or (seq before) (seq names)) (midi/list-devices))]
      (let [by-name (into {} (map (juxt :name identity)) (reverse sources))
            gone (vec (sort (remove by-name (keys before))))]
        (when (seq gone)
          (log/warn "MIDI input gone:" (str/join ", " gone))
          (run! midi/close-input! (take-inputs! gone)))
        (let [failures (into {}
                             (keep (fn [input-name]
                                     (when-let [failure (open-input! (by-name input-name) generation)]
                                       [input-name failure])))
                             (filter by-name (sort (remove before names))))
              failing-changed? (settle! generation :midi #{} failures)
              {:keys [connected-devices] :as inputs} (midi-inputs)]
          (keep! generation #(assoc % :midi-told? true))
          (when (or (not told?) failing-changed? (not= connected-devices (set (keys before))))
            (assoc inputs :gone gone :available-devices (mapv :name sources))))))))

(defn- osc-state
  []
  (status/osc-state (state/get-raw-state)))

(defn- open-server!
  [port generation]
  (try
    (let [server (osc/open-server! port (osc/create-osc-handler #(router/dispatch! %) osc-state))]
      (when-not (keep! generation #(assoc % :osc {:server server :port port}))
        (osc/close-server! server))
      nil)
    (catch Exception e
      {:error (words/listen-failure port e)
       :why (str "Could not start the OSC server on port " port ": " (ex-message e))})))

(defn- start-server!
  [{:keys [port]} generation]
  (when-not (= port (:port (:osc @!registry)))
    (some-> (take-server!) :server osc/close-server!)
    (let [failure (open-server! port generation)]
      (settle! generation :osc #{} (when failure {port failure}))
      (:error failure))))

(defn- check-server!
  [port generation]
  (when-not (:osc @!registry)
    (let [failure (when port (open-server! port generation))
          news? (settle! generation :osc #{} (when failure {port failure}))]
      (cond
        (nil? port) nil
        (nil? failure) {:server-running? true :port port}
        news? {:server-running? false :port port :error (:error failure)}))))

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
      (log/warn "LTC reader thread for" device "did not end within" join-ms "ms"))))

(defn- ltc-reader
  [line {:keys [device channel]} running? chunks quiet?]
  (let [{:keys [channels sample-rate]} line]
    (worker/daemon-thread "ltc-capture"
                          (fn []
                            (try
                              (ltc/read-loop! line
                                              (fn [samples frames end-ns]
                                                (ltc/on-chunk! samples frames channels channel sample-rate end-ns)
                                                (swap! chunks inc))
                                              running?)
                              (catch Throwable t
                                (when (and @running? (not quiet?))
                                  (log/warn t "LTC input" device "stopped reading")))
                              (finally
                                (if @running? (ltc/lost!) (ltc/silent!))))))))

(def ^:private steady-chunks 200)

(def ^:private most-passes-waited 10)

(defn- steady?
  [{:keys [chunks]}]
  (<= (long steady-chunks) (long @chunks)))

(defn- live-ltc
  []
  (let [{:keys [^Thread thread] :as open} (:ltc @!registry)]
    (when (and open (.isAlive thread))
      (select-keys open [:device :channel]))))

(defn- start-reader!
  [line {:keys [device channel] :as ltc-line} quiet? generation]
  (let [running? (atom true)
        chunks (atom 0)
        thread (ltc-reader line ltc-line running? chunks quiet?)]
    (if (= ltc-line (:line (:ltc-tries @!registry)))
      (ltc/reopened!)
      (ltc/reset-decoder!))
    (if (keep! generation #(-> %
                               (assoc :ltc {:line line :thread thread :running? running? :chunks chunks
                                            :device device :channel channel})
                               (assoc-in [:ltc-tries :line] ltc-line)))
      (do (.start ^Thread thread)
          (when-not quiet?
            (log/info "Reading LTC from" device "channel" (inc (long channel)))))
      (ltc/close-line! line))
    nil))

(defn- not-there
  [{:keys [device channel]}]
  (let [{:keys [channels] :as listed} (u/seek #(= device (:name %)) (ltc/list-inputs))]
    (cond
      (nil? listed) (str "The audio input " device " isn't there")
      (<= (long channels) (long channel)) (str "The audio input " device " has no channel " (inc (long channel))))))

(defn- because
  [ltc-line kind text]
  {[ltc-line kind] {:error text :why text}})

(defn- open-line!
  [{:keys [device] :as ltc-line} quiet? generation]
  (try
    (if-let [text (not-there ltc-line)]
      (because ltc-line :absent text)
      (start-reader! (ltc/open-line! device) ltc-line quiet? generation))
    (catch Exception e
      (let [text (str "Could not open the audio input " device)]
        {[ltc-line :refused] {:error text :why (str text ": " (ex-message e))}}))))

(defn- ended
  [{:keys [device] :as ltc-line}]
  (try
    (if-let [text (not-there ltc-line)]
      (because ltc-line :absent text)
      (because ltc-line :ended (str "The audio input " device " opens, but stops at once")))
    (catch Exception e
      (because ltc-line :ended (str "The audio input " device " stopped: " (ex-message e))))))

(defn- close-ltc!
  [join-ms]
  (stop-ltc! (take-ltc!) join-ms)
  (ltc/silent!))

(defn- open-ltc!
  [request generation]
  (let [ltc-line (update (select-keys request [:device :channel]) :channel status/ltc-channel)]
    (when-not (= ltc-line (live-ltc))
      (close-ltc! ltc-join-ms)
      (keep! generation #(assoc % :ltc-tries (when (= ltc-line (:line (:ltc-tries %))) {:line ltc-line})))
      (let [failures (open-line! ltc-line false generation)]
        (settle! generation :ltc #{} failures)
        (:error (first (vals failures)))))))

(defn- wait-longer
  [{:keys [fails] :as tries}]
  (let [fails (inc (long (or fails 0)))]
    (assoc tries :fails fails :wait (min (long most-passes-waited) (bit-shift-left 1 (min fails 10))))))

(defn- ltc-failed
  [ltc-line dead failures generation]
  (when (or (settle! generation :ltc #{} failures) (and dead (steady? dead)))
    {:device nil :channel (:channel ltc-line) :error (:error (first (vals failures)))}))

(defn- ltc-works
  [ltc-line generation]
  (settle! generation :ltc #{} nil)
  ltc-line)

(defn- try-ltc!
  [ltc-line dead generation]
  (let [again? (contains? (failed :ltc) [ltc-line :ended])
        failures (open-line! ltc-line again? generation)]
    (cond
      failures (ltc-failed ltc-line dead failures generation)
      again? nil
      :else (ltc-works ltc-line generation))))

(defn- check-live-ltc!
  [live generation]
  (when (and (steady? (:ltc @!registry)) (seq (failed :ltc)))
    (keep! generation #(update % :ltc-tries dissoc :fails :wait))
    (log/info "LTC input" (:device live) "reads again")
    (ltc-works live generation)))

(defn- check-dead-ltc!
  [ltc-line generation]
  (let [dead (take-ltc!)
        wait (long (get-in @!registry [:ltc-tries :wait] 0))]
    (stop-ltc! dead ltc-join-ms)
    (cond
      (nil? ltc-line)
      (do (settle! generation :ltc #{} nil)
          (when dead {:device nil :channel (:channel dead)}))

      (and dead (not (steady? dead)) (= ltc-line (select-keys dead [:device :channel])))
      (let [failures (ended ltc-line)]
        (when (contains? failures [ltc-line :ended])
          (keep! generation #(update % :ltc-tries wait-longer)))
        (ltc-failed ltc-line dead failures generation))

      (pos? wait)
      (do (keep! generation #(assoc-in % [:ltc-tries :wait] (dec wait)))
          nil)

      :else (try-ltc! ltc-line dead generation))))

(defn- check-ltc!
  [ltc-line generation]
  (if-let [live (live-ltc)]
    (check-live-ltc! live generation)
    (check-dead-ltc! ltc-line generation)))

(defn- checked
  [generation kind check]
  (let [others (disj (failed :check) kind)]
    (try
      (let [report (check)]
        (settle! generation :check others nil)
        report)
      (catch Throwable t
        (settle! generation :check others {kind {:why (str "Checking the " (name kind) " input failed: " t)}})
        nil))))

(defn- check-devices!
  [dispatch generation]
  (let [{:keys [midi osc ltc]} (status/wanted-devices (:config (state/get-raw-state)))
        report (u/filter-vals {:midi (checked generation :midi #(check-midi! midi generation))
                               :osc (checked generation :osc #(check-server! osc generation))
                               :ltc (checked generation :ltc #(check-ltc! ltc generation))}
                              some?)]
    (when (and (seq report) (worker/current? !runtime generation))
      (dispatch (assoc report :event/type :input/devices-checked)))))

(defn- keep-checking!
  [^ScheduledThreadPoolExecutor executor dispatch generation]
  (when-not (:checking? @!registry)
    (let [check ^Runnable (bound-fn* #(try
                                        (when (worker/current? !runtime generation)
                                          (check-devices! dispatch generation))
                                        (catch Throwable t
                                          (log/error t "Checking the input devices failed"))))]
      (try
        (.scheduleWithFixedDelay executor check (long plug-check-ms) (long plug-check-ms) TimeUnit/MILLISECONDS)
        (keep! generation #(assoc % :checking? true))
        (catch RejectedExecutionException _ nil)))))

(defn- result
  [type request status error]
  (cond-> (merge {:event/type type :request-id (:request-id request)} status)
    error (assoc :error error)))

(defn- perform
  [{:keys [op] :as request} generation]
  (case op
    :midi/list (result :input/midi-listed request {:available-devices (listed "MIDI" midi/list-device-names)} nil)
    :midi/connect (let [error (connect! request generation)]
                    (result :input/midi-connected request (midi-inputs) error))
    :midi/disconnect (do (disconnect! request generation)
                         (result :input/midi-disconnected request (midi-inputs) nil))
    :osc/start (let [error (start-server! request generation)
                     port (:osc (open-ports))]
                 (result :input/osc-started request
                         {:server-running? (some? port) :port (or port (:port request))}
                         error))
    :osc/stop (do (some-> (take-server!) :server osc/close-server!)
                  (settle! generation :osc #{} nil)
                  (result :input/osc-stopped request {:server-running? false} nil))
    :ltc/list (result :timecode/ltc-listed request {:devices (listed "audio" ltc/list-inputs)} nil)
    :ltc/open (let [error (open-ltc! request generation)]
                (result :timecode/ltc-opened request
                        (merge {:device nil :channel (:channel request)} (open-ltc))
                        error))
    :ltc/close (do (close-ltc! ltc-join-ms)
                   (keep! generation #(assoc % :ltc-tries nil))
                   (settle! generation :ltc #{} nil)
                   (result :timecode/ltc-closed request {} nil))))

(defn- run-request!
  [{:keys [op] :as request} dispatch generation executor]
  (when (worker/current? !runtime generation)
    (try
      (if (= :check op)
        (check-devices! dispatch generation)
        (dispatch (perform request generation)))
      (keep-checking! executor dispatch generation)
      (catch Throwable t
        (log/error t "Input device request failed:" (:op request))))))

(defn submit!
  "Queue request {:op :request-id …}: :midi/list, /connect or /disconnect, :osc/start or /stop, :ltc/list,
   /open or /close, whose result dispatch gets; :check opens what the settings name now, and dispatch gets
   what it and later checks change (:input/devices-checked). False (logged) from release! to open!."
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
      (ltc/silent!)
      (when (or (seq midi) osc ltc)
        (log/info "Input devices released:" (count midi) "MIDI input(s),"
                  (if osc (str "the OSC server on port " (:port osc)) "no OSC server")
                  (if ltc (str "and the LTC line from " (:device ltc)) "and no LTC line"))))
    nil))
