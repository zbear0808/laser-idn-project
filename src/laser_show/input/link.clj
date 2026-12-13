(ns laser-show.input.link
  "Ableton Link through beat-carabiner, read only: BPM, peers and beat
   phase come in, nothing goes out. connect! connects on the link-carabiner
   thread with one status and one disconnection listener; reports go through
   the asking effect's dispatch fn. While aligning, beat checks move the
   app's phase onto Link's. release! undoes it all until open!."
  (:require [clojure.edn :as edn]
            [clojure.string :as str]
            [clojure.tools.logging :as log]
            [beat-carabiner.core :as bc]
            [laser-show.animation.cue-timing :as cue-timing]
            [laser-show.animation.show-time :as show-time]
            [laser-show.common.timing :as timing]
            [laser-show.common.worker :as worker]
            [laser-show.state.core :as state]
            [laser-show.state.extractors :as ex])
  (:import [java.io BufferedReader EOFException InputStreamReader OutputStream]
           [java.net InetSocketAddress Socket]
           [java.nio.charset StandardCharsets]
           [java.util.concurrent RejectedExecutionException ScheduledFuture
            ScheduledThreadPoolExecutor ThreadFactory TimeUnit]))

(def ^:const bpm-change-threshold 0.01)

(defn bpm-changed?
  "Is this a usable Link tempo that differs from the previous one?"
  [old-bpm new-bpm]
  (and (some? (cue-timing/tempo new-bpm))
       (or (nil? old-bpm)
           (> (Math/abs (- (double new-bpm) (double old-bpm))) bpm-change-threshold))))

(defn should-follow-bpm?
  "Would following this Link tempo change the app's BPM right now?"
  [state bpm]
  (and (ex/link-sync-enabled? state) (bpm-changed? (ex/bpm state) bpm)))

(defn create-status-listener
  "Forward changed observations, not unconditional tempo commands. Compare
   with the last enqueued report because dispatch need not have run yet.
   A steady peer may also need to correct a locally changed app tempo."
  [dispatch! get-app-state]
  (let [sent (volatile! (select-keys (ex/link-data (get-app-state)) [:link-bpm :link-peers]))]
    (fn listen [{:keys [link-bpm link-peers]}]
      (locking listen
        (let [state (get-app-state)
              previous @sent
              timing (:timing state)
              correct? (should-follow-bpm? state link-bpm)]
          (when (or (bpm-changed? (:link-bpm previous) link-bpm)
                    (and correct?
                         (not (identical? timing (:correcting-timing previous)))))
            (vswap! sent assoc :link-bpm link-bpm :correcting-timing (when correct? timing))
            (dispatch! {:event/type :timing/link-bpm-changed :bpm link-bpm}))
          (when (and (some? link-peers) (not= link-peers (:link-peers previous 0)))
            (vswap! sent assoc :link-peers link-peers)
            (dispatch! {:event/type :timing/link-peers-changed :peers link-peers})))))))

(def beat-deadband
  "A beat phase error up to this many beats is left alone: 2% of a beat
   (about 10 ms at 120 BPM), what the show clock's phase glide snaps across
   too (cue-timing)."
  0.02)

(def alignment-interval-ms
  "How often the Link thread checks the app's beat phase against Link's
   while it aligns them."
  1000)

(def tempo-check-delay-ms
  "How soon after Link's tempo changes the beat phase is checked again: the
   app follows the new tempo meanwhile."
  250)

(def query-timeout-ms
  "How long a query to Carabiner may take, its connection's connect
   included: it answers at once, as it only reads Link's timeline."
  500)

(defn- the-short-way
  ^double [^double d]
  (let [m (- d (Math/floor d))]
    (if (>= m 0.5) (- m 1.0) m)))

(defn beat-correction
  "The correction in beats (-0.5 to 0.5, from :current) putting the app's
   phase on link-phase (0 to 1), given the app's {:current :settled} beats;
   nil when :settled is within beat-deadband."
  [link-phase {:keys [current settled]}]
  (when (> (Math/abs (the-short-way (- (double link-phase) (double settled)))) beat-deadband)
    (the-short-way (- (double link-phase) (double current)))))

(defn aligning?
  "Does the app keep its beats on Link's now: Carabiner connected, Link
   enabled with its tempo followed, and Align beats with Link on
   ([:backend :link :beat-sync?], on unless set off)?"
  [state]
  (and (true? (get-in state [:backend :link :carabiner-connected?]))
       (boolean (ex/link-sync-enabled? state))
       (not (false? (get-in state [:backend :link :beat-sync?])))))

(defonce ^{:private true}
  !connection
  (atom nil))

(defonce ^{:private true}
  !query
  (atom nil))

(defonce ^{:private true}
  !runtime
  (atom worker/idle))

(defonce ^:private lock (Object.))

(defn holds-connection?
  "Is there a connection to Carabiner that connect! made, with its status
   listener, and that neither release! closed nor beat-carabiner said has
   closed?"
  []
  (some? @!connection))

(defn- connect-carabiner!
  []
  (try
    (boolean (bc/connect))
    (catch Exception e
      (log/error e "Error connecting to Carabiner:" (.getMessage e))
      false)))

(defn- close-query!
  []
  (when-let [^Socket socket (:socket (first (reset-vals! !query nil)))]
    (try (.close socket) (catch Exception _ nil))))

(defn- open-query!
  [token]
  (when-let [port (:port (bc/state))]
    (let [socket (Socket.)]
      (try
        (.connect socket (InetSocketAddress. "127.0.0.1" (int port)) (int query-timeout-ms))
        (.setSoTimeout socket (int query-timeout-ms))
        (.setTcpNoDelay socket true)
        {:token token
         :socket socket
         :reader (BufferedReader. (InputStreamReader. (.getInputStream socket) StandardCharsets/UTF_8))
         :writer (.getOutputStream socket)}
        (catch Exception e
          (try (.close socket) (catch Exception _ nil))
          (log/warn "Could not open a query connection to Carabiner on port" port ":" (.getMessage e))
          nil)))))

(defn- query-connection!
  [token generation]
  (or (let [q @!query] (when (identical? token (:token q)) q))
      (when-let [q (open-query! token)]
        (if (locking lock
              (when (and (worker/current? !runtime generation) (identical? token (:token @!connection)))
                (close-query!)
                (reset! !query q)
                true))
          q
          (do (.close ^Socket (:socket q)) nil)))))

(def ^:private phase-answer "phase-at-time ")

(def phase-quantum
  "The quantum, in beats, the beat queries ask Link's phase in: Carabiner
   answers bad-quantum to one under 2, and a beat's phase (Link's modulo 1)
   is the same in any whole number of beats."
  2)

(defn read-phase-answer
  "One line Carabiner sent after a phase-at-time query for time-us:
   {:phase p}, the beat's phase from 0 to 1 (nil unless finite), when it
   answers that query, :skip for any other, and a throw for a bad- line."
  [line time-us]
  (cond
    (str/starts-with? line phase-answer)
    (let [{at :when phase :phase} (edn/read-string (subs line (count phase-answer)))]
      (if (some-> (cue-timing/finite at) (== (double time-us)))
        {:phase (some-> (cue-timing/finite phase) (mod 1.0))}
        :skip))

    (str/starts-with? line "bad-")
    (throw (ex-info (str "Carabiner refused the query: " line) {}))

    :else :skip))

(defn- query-phase!
  [{:keys [^OutputStream writer ^BufferedReader reader]} time-us]
  (try
    (.write writer (.getBytes (str phase-answer time-us " " phase-quantum "\n") StandardCharsets/UTF_8))
    (.flush writer)
    (loop []
      (let [line (.readLine reader)]
        (when (nil? line)
          (throw (EOFException. "Carabiner closed the query connection")))
        (let [answer (read-phase-answer line time-us)]
          (if (= :skip answer) (recur) (:phase answer)))))
    (catch Exception e
      (log/debug "Link beat query failed:" (.getMessage e))
      (close-query!)
      nil)))

(defn phase-query
  "The instant, in Link's µs, to ask the phase at, at now-ns: latency-ms
   on, so the app's late output lands on Link's beat. nil while not aligning."
  [state now-ns]
  (when (aligning? state)
    (+ (timing/nanos->micros now-ns) (* 1000 (long (get-in state [:backend :link :latency-ms]))))))

(defn beat-offset
  "The beat correction to dispatch: link-phase at phase-query's instant
   against the app's beats at now-ns (runtime, at state's tempo). nil with no
   phase, before the first tick, or within the deadband."
  [state runtime now-ns link-phase]
  (when-let [app (and link-phase (show-time/global-beats-at runtime (ex/bpm state) now-ns))]
    (beat-correction link-phase app)))

(defn- check-beat!
  [token dispatch generation]
  (try
    (when (and (worker/current? !runtime generation) (identical? token (:token @!connection)))
      (let [state (state/get-raw-state)]
        (when (aligning? state)
          (when-let [q (query-connection! token generation)]
            (let [now-ns (System/nanoTime)
                  link-phase (query-phase! q (phase-query state now-ns))]
              (when-let [offset (beat-offset state @show-time/!runtime now-ns link-phase)]
                (dispatch {:event/type :timing/align-to-link-beat :offset offset})))))))
    (catch Throwable t
      (log/error t "Link beat check failed"))))

(defn- schedule!
  ([generation delay-ms f] (schedule! generation delay-ms nil f))
  ([generation delay-ms period-ms f]
   (let [{:keys [^ScheduledThreadPoolExecutor executor]} @!runtime
         task ^Runnable (bound-fn* f)]
     (when (and executor (worker/current? !runtime generation))
       (try
         (if period-ms
           (.scheduleWithFixedDelay executor task (long delay-ms) (long period-ms) TimeUnit/MILLISECONDS)
           (.schedule executor task (long delay-ms) TimeUnit/MILLISECONDS))
         (catch RejectedExecutionException _ nil))))))

(defn- check-soon!
  [soon generation check]
  (let [^ScheduledFuture pending @soon]
    (when-not (and pending (not (.isDone pending)))
      (reset! soon (schedule! generation tempo-check-delay-ms check)))))

(defn- stop-checks!
  [{:keys [^ScheduledFuture checks soon]}]
  (some-> checks (.cancel false))
  (some-> ^ScheduledFuture (some-> soon deref) (.cancel false)))

(defn- forget!
  [token]
  (locking lock
    (let [{:keys [listener on-closed] :as conn} @!connection]
      (when (identical? token (:token conn))
        (reset! !connection nil)
        (stop-checks! conn)
        (close-query!)
        (bc/remove-status-listener listener)
        (bc/remove-disconnection-listener on-closed)
        true))))

(defn- closed!
  [token dispatch unexpected?]
  (locking lock
    (when (and (not (bc/active?)) (forget! token))
      (log/warn (if unexpected? "Carabiner closed the connection" "The connection to Carabiner closed")
                "- Link is off until Carabiner connects again")
      (dispatch {:event/type :timing/carabiner-connected :connected? false}))))

(defn- register!
  [dispatch generation]
  (let [token (Object.)
        report (create-status-listener dispatch state/get-raw-state)
        check #(check-beat! token dispatch generation)
        soon (atom nil)
        tempo (atom ::none)
        listener (fn [{:keys [link-bpm] :as status}]
                   (report status)
                   (let [[heard _] (reset-vals! tempo link-bpm)]
                     (when (and (not= ::none heard) (not= heard link-bpm))
                       (check-soon! soon generation check))))
        on-closed (fn [unexpected?] (closed! token dispatch unexpected?))]
    (reset! !connection {:token token :listener listener :on-closed on-closed :soon soon
                         :checks (schedule! generation alignment-interval-ms alignment-interval-ms check)})
    (bc/add-disconnection-listener on-closed)
    (locking report
      (bc/add-status-listener listener)
      (listener (bc/state)))
    (or (boolean (bc/active?))
        (do (forget! token)
            (log/warn "Carabiner closed the connection as it connected")
            false))))

(defn- connect-now!
  [dispatch generation]
  (let [connected? (or (and (holds-connection?) (bc/active?))
                       (connect-carabiner!))]
    (locking lock
      (dispatch
       {:event/type :timing/carabiner-connected
        :connected? (boolean
                     (when connected?
                       (cond
                         (not (worker/current? !runtime generation))
                         (when (and (worker/closed? !runtime) (not (holds-connection?)))
                           (bc/disconnect)
                           (log/info "Carabiner connected after Link was released: disconnected")
                           false)

                         (holds-connection?) true

                         (register! dispatch generation)
                         (do (log/info "Carabiner daemon connected (Link not yet enabled)")
                             true))))}))))

(defn- run-connect!
  [dispatch generation]
  (when (worker/current? !runtime generation)
    (try
      (connect-now! dispatch generation)
      (catch Throwable t
        (log/error t "Connecting to Carabiner failed")
        (dispatch {:event/type :timing/carabiner-connected :connected? (holds-connection?)})))))

(defn connect!
  "Queue a connect to Carabiner on the Link thread (:link/connect):
   dispatch gets :timing/carabiner-connected, then the listener's reports and
   beat corrections. False (logged) after release!, until open!."
  [_request dispatch]
  (locking lock
    (if (worker/closed? !runtime)
      (do (log/warn "Link is released (the app stopped); dropping a connect to Carabiner")
          false)
      (worker/execute! !runtime
                       #(doto (ScheduledThreadPoolExecutor. 1 ^ThreadFactory (worker/daemon-factory "link-carabiner"))
                          (.setExecuteExistingDelayedTasksAfterShutdownPolicy false)
                          (.setRemoveOnCancelPolicy true))
                       (fn [generation _] (run-connect! dispatch generation))))))

(defn open!
  "Take connects again after release! (app/start!, start-test!): the Link
   thread starts with the next one."
  []
  (locking lock
    (worker/open! !runtime)))

(defn release!
  "Remove the listeners, stop the checks, close the query connection and
   disconnect, once, on this thread: what runs gets timeout-ms, later
   connects drop until open!. Writes no app state. Idempotent; nil."
  [timeout-ms]
  (let [{:keys [executor]} (locking lock (worker/close! !runtime))]
    (worker/stop! executor timeout-ms
                  #(log/warn "Link: the connect to Carabiner did not finish within" timeout-ms "ms"))
    (when-let [{:keys [listener on-closed] :as conn} (locking lock (first (reset-vals! !connection nil)))]
      (stop-checks! conn)
      (try
        (bc/remove-disconnection-listener on-closed)
        (bc/remove-status-listener listener)
        (bc/disconnect)
        (log/info "Carabiner daemon disconnected")
        (catch Exception e
          (log/warn e "Error disconnecting from Carabiner:" (.getMessage e)))))
    (close-query!)
    nil))

(defn enable-link!
  "state with Link enabled for display and BPM sync. Needs Carabiner
   connected; no set-sync-mode, which only Pioneer gear needs."
  [link-state]
  (if-not (:carabiner-connected? link-state)
    (do
      (log/warn "Cannot enable Link - Carabiner not connected")
      link-state)
    (do
      (log/info "Ableton Link enabled (read-only mode)")
      (assoc link-state :link-enabled? true))))

(defn disable-link!
  "Disables Link data display and BPM sync.
   
   Returns updated state map."
  [link-state]
  (log/info "Ableton Link disabled")
  (-> link-state
      (assoc :link-enabled? false)))
