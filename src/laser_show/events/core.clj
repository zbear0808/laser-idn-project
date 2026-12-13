(ns laser-show.events.core
  "Event handling core - wraps pure handlers with co-effects and effects.
   
   This module provides:
   - handle-event-pipeline, and ordered-pipeline (it with :state first), the
     co-effects and effects maps that app/create-app gives to fx/create-app,
     with instance-handler, the pipeline for one app instance
     (new-instance!, retire!)
   - Effect implementations for side-effects (IDN streaming, timing, etc.)
   - event-handler, the same pipeline run synchronously (tests, fallback)
   - dispatch! for programmatic event dispatch
   - flush! and write-state!, for tests and the REPL
   - event-executor and on-event-thread?: the one event thread
   
   Architecture:
   
   Event Flow:
   1. UI dispatches event map {:event/type :grid/trigger-cell :col 0 :row 0}
   2. Event is queued to agent (returns immediately, non-blocking)
   3. Agent thread: co-effects inject :state and :time into event
   4. Agent thread: Pure handler processes event, returns effects map
   5. Agent thread: effects execute, :state first (ordered-pipeline), then
      the learn slot's exchange (:input/sync-learn), then the others in the
      map's order
   6. State atom watch triggers re-render on FX thread
   A handler (or middleware) that throws is logged, and its event only
   says so on the status bar (with-handler-errors); an effect that throws
   is logged and said there too, and the event's other effects still run
   (guard-all). Under strict events (strict-events?), which the test runner
   turns on, both throws go on to whoever runs the event instead.
   
   Threading (with the app running):
   - UI callbacks (inline fns) run briefly on FX thread, then delegate to agent
   - Co-effects, handlers and effects run on the agent, on the one event
     thread (laser-show-events, event-executor), one event at a time
   - An effect that continues the event (:dispatch, :dispatch-n,
     :project/save's :project/mark-clean and its :on-saved, ...) runs the
     follow-up inline through run-inline, in the same turn
   - Effects that work later on another thread (the effects pool,
     through events.effects.async: scan, :rig/flush's wait, the file
     reads and writes, the add-on install, opening a URL or a folder; a
     learn attempt's waiter (input.learn); the timer thread
     (events.effects.timers): :dispatch-later, the gesture alarm; the FX
     thread, through events.effects.async: the file chooser, the
     clipboard, fullscreen; the output runtime's status thread; the
     rig writer; the input device worker, input.devices, which owns the
     MIDI inputs and the OSC server; the Link thread, input.link, which
     owns the Carabiner connection; the djlink thread, input.djlink, which
     owns beat-link and the CDJ network)
     only do their side effect there. Their result goes through the
     dispatch fn the effect was given, which queues it on the agent behind the
     current event
   - The streaming lifecycle effects only queue a command on the output
     runtime's own thread (backend/output_runtime.clj), which owns every engine
   - Nothing running on the agent may block waiting for an event it
     dispatched: that event only runs after the current one
   - Each mounted app is an app instance (new-instance!, see App instances
     below): once app/stop! retires it, its late events (a scan, a learn,
     the rig writer's results, Exit coming back) are dropped as they come,
     an effect of an event of it still running does nothing, and it never
     writes into the context of the app started after it
   - Nothing writes app state outside the pipeline: an event's :state, or an
     effect of the same turn that runs after it (:output/write-status,
     :dev/swap-state), on the event thread. Start-up's init-state! runs
     before any agent exists. While an app runs, a write from any thread
     other than the event thread is refused (state/guard-writes!): it throws
     in dev mode and in app/start-test!, and is logged at ERROR in
     production. Tests and the REPL use write-state! and flush!. The
     clipboard ([:ui :clipboard]) is written only in its handlers' :state;
     :clipboard/write and :clipboard/read talk to the OS clipboard on the FX
     thread, and nothing waits for them. The show clock's thread sends what
     it learns as events (:show-clock/*), and views that move every frame
     draw its newest tick without app state. In dev mode effect-state warns
     when any write landed between an event's snapshot and its write-back
   - State updates (atom swap) are atomic
   - Re-rendering happens on FX thread via atom watch
   
   Without an app (tests, REPL), event-handler and dispatch! run everything
   synchronously on the calling thread, and later callbacks on theirs.
   
   Benefits:
   - Pure handlers are easy to test
   - Side effects are isolated and explicit
   - State updates preserve cljfx context memoization
   - Heavy event processing doesn't block UI rendering"
  (:require [cljfx.api :as fx]
            [clojure.java.io :as io]
            [clojure.tools.logging :as log]
            [laser-show.dev-config :as dev-config]
            [laser-show.output.addons :as addons]
            [laser-show.output.discovery :as discovery]
            [laser-show.state.core :as state]
            [laser-show.state.clipboard :as clipboard]
            [laser-show.state.persistent :as persistent]
            [laser-show.state.recent-file :as recent-file]
            [laser-show.state.rig-store :as rig-store]
            [laser-show.events.handlers :as handlers]
            [laser-show.events.handlers.chain.helpers :as chain-helpers]
            [laser-show.events.handlers.history :as history-handlers]
            [laser-show.events.handlers.input :as input-handlers]
            [laser-show.events.handlers.rig-autosave :as rig-autosave]
            [laser-show.events.handlers.step-grid :as step-grid-handlers]
            [laser-show.events.handlers.timeline :as timeline-handlers]
            [laser-show.events.handlers.recording :as recording-handlers]
            [laser-show.events.effects.async :as async]
            [laser-show.events.effects.timers :as timers]
            [laser-show.events.helpers :as h]
            [laser-show.events.safety-guard :as guard]
            [laser-show.events.show-lock :as show-lock]
            [laser-show.backend.output-errors :as output-errors]
            [laser-show.backend.output-runtime :as output-runtime]
            [laser-show.events.handlers.output-sync :as output-sync]
            [laser-show.common.util :as u]
            [laser-show.common.worker :as worker]
            [laser-show.input.devices :as devices]
            [laser-show.input.djlink :as djlink]
            [laser-show.input.learn :as learn]
            [laser-show.input.link :as link]
            [laser-show.rekordbox.read :as rekordbox-read]
            [laser-show.services.offline-render :as offline-render]
            [laser-show.state.ilda-files :as ilda-files]
            [laser-show.animation.show-time :as show-time]
            [laser-show.timeline.recording :as recording])
  (:import [javafx.stage DirectoryChooser FileChooser FileChooser$ExtensionFilter Stage]
           [javafx.application Platform]
           [javafx.scene.input Clipboard ClipboardContent]
           [java.awt Desktop Desktop$Action]
           [java.io File]
           [java.net URI]
           [java.nio.file Files]
           [java.nio.file.attribute FileAttribute]
           [java.util.concurrent Executors ThreadFactory TimeUnit]))

(defn- co-effect-state
  []
  (state/get-raw-state))

(defn- co-effect-time
  []
  (System/currentTimeMillis))

(defonce ^{:private true}
  !instances
  (atom 0))

(defonce ^{:private true}
  !live-instance
  (atom nil))

(defn- live?
  [instance]
  (identical? instance @!live-instance))

(defn- current-instance
  []
  (some-> *agent* meta ::instance))

(defn- retired
  []
  (when-let [instance (current-instance)]
    (when-not (live? instance)
      instance)))

(defn- dropped
  [instance what]
  (log/info "App instance" (:id instance) "was stopped: dropped" what))

(declare event-handler)

(def ^:private ^ThreadLocal turn-type
  (ThreadLocal.))

(defn- run-inline
  [event dispatch]
  (if-let [instance (retired)]
    (dropped instance (:event/type event))
    (let [outer (.get turn-type)]
      (try
        (event-handler event dispatch)
        (finally
          (.set turn-type outer))))))

(defn- changed-paths
  [a b depth]
  (mapcat (fn [k]
            (let [va (get a k)
                  vb (get b k)]
              (cond
                (= va vb) nil
                (and (pos? depth) (map? va) (map? vb)) (map #(into [k] %) (changed-paths va vb (dec depth)))
                :else [[k]])))
          (distinct (concat (keys a) (keys b)))))

(defn- check-lost-update!
  [event-type snapshot replaced]
  (when-not (identical? snapshot replaced)
    (when-let [paths (seq (changed-paths snapshot replaced 1))]
      (log/warn "Possible lost update:" event-type
                "wrote back a state snapshot, but another writer changed" (vec paths)
                "in the meantime"))))

(defn- wrap-lost-update-check
  [handler]
  (fn [event]
    (let [result (handler event)
          new-state (:state result)]
      (if (and (instance? clojure.lang.IObj new-state)
               (some? (:state event))
               (dev-config/dev-mode?))
        (assoc result :state (vary-meta new-state assoc
                                         ::snapshot (:state event)
                                         ::event-type (:event/type event)))
        result))))

(def ^:private not-written
  "state not written: init-state! has made another context since")

(defn- effect-state
  [new-state _dispatch]
  (let [{::keys [snapshot event-type]} (meta new-state)
        new-state (cond-> new-state snapshot (vary-meta dissoc ::snapshot ::event-type))
        instance (current-instance)]
    (if-let [[replaced _] (if instance
                            (state/swap-state-in-epoch! (:epoch instance) (constantly new-state))
                            (state/reset-state-vals! new-state))]
      (when snapshot
        (check-lost-update! event-type snapshot replaced))
      (log/info "App instance" (:id instance) not-written))))

(defn- swap-app-state!
  [f & args]
  (if-let [instance (current-instance)]
    (when-not (apply state/swap-state-in-epoch! (:epoch instance) f args)
      (log/info "App instance" (:id instance) not-written))
    (apply state/swap-state! f args)))

(defn- effect-dispatch
  [event dispatch]
  (run-inline event dispatch))

(defn- effect-dispatch-n
  [events dispatch]
  (run! #(run-inline % dispatch) events))

(defn- failure-text
  [type]
  (if (keyword? type)
    (str "Something went wrong with " (history-handlers/format-event-description type) "; see the log")
    "Something went wrong; see the log"))

(defn- strict-events?
  []
  (Boolean/getBoolean "laser-show.strict-events"))

(defn- failure-notice
  [state type]
  (let [text (failure-text type)]
    (if (or (not (map? state)) (= text (get-in state [:ui :notice :text])))
      {}
      (h/show-notice state text :error))))

(defn- effect-failed!
  [k ^Throwable t dispatch]
  (let [type (.get turn-type)]
    (if (strict-events?)
      (do (log/error t "Effect" k "of" type "failed")
          (throw t))
      (let [{s :state later :dispatch-later} (failure-notice (state/get-raw-state) type)]
        (log/error t "Effect" k "of" type "failed; the event's other effects still run")
        (when s
          (swap-app-state! assoc-in [:ui :notice] (get-in s [:ui :notice]))
          (timers/effect-dispatch-later later dispatch))))))

(defn- effect-save-project
  [{:keys [file-path files on-saved on-failed]} dispatch]
  (if (persistent/write-project! file-path files)
    (run-inline (cond-> {:event/type :project/mark-clean :file-path file-path}
                  on-saved (assoc :then on-saved))
                dispatch)
    (when on-failed
      (run-inline (u/assoc-some (assoc on-failed :file-path file-path)
                                :reason (persistent/save-problem files))
                  dispatch))))

(defn- effect-load-project
  [{:keys [file-path on-loaded on-failed]} dispatch]
  (if-let [contents (persistent/open-project file-path)]
    (run-inline (assoc on-loaded :file-path file-path :contents contents) dispatch)
    (when on-failed
      (run-inline (assoc on-failed :file-path file-path) dispatch))))

(defn- effect-remember-recent
  [{:keys [path file-path]} _dispatch]
  (recent-file/remember! path file-path))

(defn- effect-save-state-debug
  [{:keys [dir on-result]} dispatch]
  (async/submit! dispatch {:task :debug/save-state
                           :on :pool
                           :work #(state/save-state-debug! dir)
                           :done #(assoc on-result :path %)
                           :failed #(assoc on-result :error (u/error-text %))
                           :level :warn
                           :message (str "Could not save the state to " dir)}))

(defn- effect-read-recent
  [{:keys [path on-result]} dispatch]
  (async/submit! dispatch {:task :recent/read
                           :on :pool
                           :work #(recent-file/shows path)
                           :done #(assoc on-result :shows %)
                           :failed nil
                           :level :warn
                           :message (str "Could not read the recent shows from " path)}))

(defn- carried-then
  [waiting instance]
  (when waiting
    (if (identical? instance (:instance waiting))
      (:event waiting)
      (log/info "Dropped" (:event/type (:event waiting)) "waiting for the rig file: its app instance"
                (:id (:instance waiting)) "was stopped"))))

(defn- effect-rig-write
  [{:keys [path doc seq then now?]} dispatch]
  (let [instance (current-instance)]
    (rig-store/submit! path doc
                       (fn [{:keys [at error] waiting :then}]
                         (dispatch (if error
                                     {:event/type :rig/write-failed :path path :seq seq :error error}
                                     (let [then (carried-then waiting instance)]
                                       (cond-> {:event/type :rig/written :path path :seq seq :at at}
                                         then (assoc :then then))))))
                       (if now? 0 rig-store/write-delay-ms)
                       (when then {:event then :instance instance}))))

(defn- effect-rig-flush
  [{:keys [then]} dispatch]
  (async/submit! dispatch {:task :rig/flush
                           :on :pool
                           :work #(rig-store/flush! rig-store/flush-ms)
                           :done (constantly then)
                           :failed (constantly then)
                           :level :warn
                           :message "Could not wait for the rig file"}))

(defn- put-system-clipboard-text!
  [^String text]
  (.setContent (Clipboard/getSystemClipboard) (doto (ClipboardContent.) (.putString text))))

(defn- system-clipboard-text
  []
  (let [cb (Clipboard/getSystemClipboard)]
    (when (.hasString cb) (.getString cb))))

(defn- clipboard-text
  [clip]
  (if (string? clip) clip (clipboard/->system-text clip)))

(defn- effect-clipboard-write
  [clip dispatch]
  (let [text (clipboard-text clip)]
    (async/submit! dispatch {:task :clipboard/write
                             :on :fx
                             :work #(put-system-clipboard-text! text)
                             :done nil
                             :failed nil
                             :level :warn
                             :message "Could not put the copy on the system clipboard"})))

(defn- effect-clipboard-read
  [{:keys [then]} dispatch]
  (async/submit! dispatch {:task :clipboard/read
                           :on :fx
                           :work #(clipboard/<-system-text (system-clipboard-text))
                           :done #(assoc then :clipboard/system %)
                           :failed (fn [_] (assoc then :clipboard/system nil))
                           :level :warn
                           :message "Could not read the system clipboard"}))

(defn- effect-projectors-scan
  [{:keys [scan-id] :as opts} dispatch]
  (let [tagged #(cond-> % scan-id (assoc :scan-id scan-id))]
    (async/submit! dispatch {:task :projectors/scan
                             :on :pool
                             :work #(discovery/scan (dissoc opts :scan-id))
                             :done (fn [result]
                                     (tagged (assoc result :event/type (if (contains? result :error)
                                                                         :projectors/scan-failed
                                                                         :projectors/scan-complete))))
                             :failed (fn [t] (tagged {:event/type :projectors/scan-failed :error (u/error-text t)}))
                             :level :error
                             :message "Device scan failed"})))

(defn- effect-link-connect
  [request dispatch]
  (when-not (link/connect! request dispatch)
    (dispatch {:event/type :timing/carabiner-connected :connected? false})))

(defn- effect-show-clock-read
  [{:keys [on-read] :as request} dispatch]
  (when on-read
    (run-inline (assoc on-read :clock (cond
                                        (contains? request :chase-cell)
                                        {:chase-id (show-time/chase-id (:chase-cell request))}
                                        (:capture? request)
                                        (assoc (recording/capture-clock @show-time/!runtime)
                                               :now-ms (System/currentTimeMillis))
                                        :else
                                        {:beats (show-time/global-beats)
                                         :running? ((:running? show-time/frame-signal))
                                         :now-ms (System/currentTimeMillis)}))
                dispatch)))

(defn- effect-sync-learn
  [{:keys [arm] :as change} dispatch]
  (learn/sync! change dispatch)
  (when (and arm (retired))
    (learn/sync! {:retire (:learn-id arm)} dispatch)))

(defn- device-request
  [op]
  (fn [request dispatch]
    (devices/submit! (assoc request :op op) dispatch)))

(defn- djlink-request
  [op]
  (fn [request dispatch]
    (djlink/submit! (assoc request :op op) dispatch)))

(defn- effect-addons-install
  [{:keys [file-path dir]} dispatch]
  (async/submit! dispatch {:task :addons/install
                           :on :pool
                           :work #(addons/install! file-path dir)
                           :done (fn [{:keys [^File file replaced? descriptor]}]
                                   {:event/type :addons/installed
                                    :file (.getAbsolutePath file)
                                    :replaced? replaced?
                                    :descriptor descriptor})
                           :failed (fn [t]
                                     {:event/type :addons/install-failed
                                      :file-path file-path
                                      :error (u/error-text t)})
                           :level :warn
                           :message (str "Could not install add-on " file-path)}))

(defonce ^{:private true}
  !exit-fn
  (atom nil))

(defn- effect-system-exit
  [_ _dispatch]
  (if-let [exit-fn @!exit-fn]
    (exit-fn)
    (log/warn "Exit requested, but no application is running; ignoring")))

(defn- effect-system-open-url
  [url dispatch]
  (async/submit! dispatch {:task :system/open-url
                           :on :pool
                           :work (fn []
                                   (if (and (Desktop/isDesktopSupported)
                                            (.isSupported (Desktop/getDesktop) Desktop$Action/BROWSE))
                                     (.browse (Desktop/getDesktop) (URI. url))
                                     (log/warn "Opening URLs is not supported on this platform. URL:" url)))
                           :done nil
                           :failed nil
                           :level :error
                           :message (str "Could not open URL " url)}))

(defn- desktop-open!
  [^File dir]
  (if (and (Desktop/isDesktopSupported)
           (.isSupported (Desktop/getDesktop) Desktop$Action/OPEN))
    (do (.open (Desktop/getDesktop) dir) true)
    false))

(defn- xdg-open!
  [^File dir]
  (let [process (.start (ProcessBuilder. ^java.util.List ["xdg-open" (.getAbsolutePath dir)]))]
    (and (.waitFor process 5 TimeUnit/SECONDS)
         (zero? (.exitValue process)))))

(def ^:private folder-opener
  {:desktop-open desktop-open!
   :xdg-open xdg-open!
   :os #(:os (addons/current-platform))})

(defonce ^{:private true}
  !folder-opener
  (atom nil))

(defn set-folder-opener!
  "Replace some of the platform calls :system/open-folder makes, for tests:
   {:desktop-open (fn [dir] bool) :xdg-open (fn [dir] bool) :os (fn [] os)};
   nil puts the real ones back."
  [opener]
  (reset! !folder-opener opener))

(defn- try-open
  [how open dir]
  (try
    (boolean (open dir))
    (catch Throwable t
      (log/warn t "Could not open" (.getAbsolutePath ^File dir) "with" how)
      false)))

(defn- effect-system-open-folder
  [{:keys [path on-failed]} dispatch]
  (let [dir (io/file path)
        where (.getAbsolutePath dir)
        {:keys [desktop-open xdg-open os]} (merge folder-opener @!folder-opener)
        shown (when on-failed (assoc on-failed :path where))]
    (async/submit! dispatch {:task :system/open-folder
                             :on :pool
                             :work (fn []
                                     (Files/createDirectories (.toPath dir) (make-array FileAttribute 0))
                                     (or (try-open "Desktop" desktop-open dir)
                                         (and (= :linux (os)) (try-open "xdg-open" xdg-open dir))))
                             :done (fn [opened?]
                                     (when-not opened?
                                       (log/info "Could not open" where "; showing its path")
                                       shown))
                             :failed (constantly shown)
                             :level :warn
                             :message (str "Could not make or open the folder " where)})))

(def ^:private dev-reload-fns
  {:styles 'laser-show.css.reload/reload-all-styles!
   :app 'laser-show.dev.reload/reload-app-code!})

(defn- effect-dev-reload
  [kind _dispatch]
  (try
    (let [result ((requiring-resolve (dev-reload-fns kind)))]
      (if (:success? result)
        (log/info "Dev reload" kind "complete:" result)
        (log/error "Dev reload" kind "failed:" (:error result))))
    (catch Throwable t
      (log/warn "Dev reload" kind "is unavailable (needs the :dev alias / tools.namespace):"
                (.getMessage t)))))

(defn- effect-dev-deliver
  [p _dispatch]
  (deliver p true))

(defn- effect-dev-swap-state
  [{:keys [f args]} _dispatch]
  (apply swap-app-state! f args))

(defn main-stage
  "The app's main window: the showing stage whose scene root is
   #main-layout (views/root), or nil. Not any first stage: under TestFX
   another stage shows first. FX thread."
  ^Stage []
  (u/seek #(and (instance? Stage %)
                (= "main-layout" (some-> ^Stage % .getScene .getRoot .getId)))
          (Stage/getWindows)))

(defn- effect-window-set-fullscreen
  [on? dispatch]
  (let [report #(hash-map :event/type :view/fullscreen-changed :fullscreen? (boolean %))]
    (async/submit! dispatch {:task :window/set-fullscreen
                             :on :fx
                             :work (fn []
                                     (if-let [stage (main-stage)]
                                       (do (.setFullScreen stage (boolean on?))
                                           (when (not= on? (.isFullScreen stage))
                                             (report (.isFullScreen stage))))
                                       (do (log/warn "Fullscreen: no main window")
                                           (report false))))
                             :done identity
                             :failed (fn [_] (report false))
                             :level :warn
                             :message "Could not change fullscreen"})))

(defn- make-chooser
  [{:keys [title mode initial-directory initial-file-name extension-filters]}]
  (let [dir (when initial-directory
              (let [d (File. ^String initial-directory)]
                (when (.isDirectory d) d)))]
    (if (= :directory mode)
      (cond-> (DirectoryChooser.)
        title (doto (.setTitle title))
        dir (doto (.setInitialDirectory dir)))
      (let [^FileChooser chooser (cond-> (FileChooser.)
                      title (doto (.setTitle title))
                      dir (doto (.setInitialDirectory dir))
                      initial-file-name (doto (.setInitialFileName initial-file-name)))]
        (doseq [{:keys [description extensions]} extension-filters]
          (.add (.getExtensionFilters chooser)
                (FileChooser$ExtensionFilter. ^String description ^"[Ljava.lang.String;" (into-array String extensions))))
        chooser))))

(defn- show-chooser
  ^File [chooser mode stage]
  (case mode
    :directory (.showDialog ^DirectoryChooser chooser stage)
    :save (.showSaveDialog ^FileChooser chooser stage)
    (.showOpenDialog ^FileChooser chooser stage)))

(defn- effect-show-file-chooser
  [{:keys [mode on-result] :as request} dispatch]
  (let [answer #(when on-result (assoc on-result :file-path %))]
    (async/submit! dispatch {:task :fx/show-file-chooser
                             :on :fx
                             :work #(when-let [selected (show-chooser (make-chooser request) mode (main-stage))]
                                      (.getAbsolutePath selected))
                             :done answer
                             :failed (fn [_] (answer nil))
                             :level :error
                             :message "Error showing file chooser"})))

(defn- read-error-sentence
  [source ^Throwable t]
  (if (and (instance? clojure.lang.ExceptionInfo t) (seq (ex-message t)))
    (ex-message t)
    (str "Couldn't read " (:path source) ": " (u/error-text t) ".")))

(defn- effect-rekordbox-read
  [{:keys [source library playlist-id request-id on-result]} dispatch]
  (let [answer #(merge on-result {:request-id request-id :playlist-id playlist-id} %)]
    (async/submit! dispatch {:task :rekordbox/read
                             :on :pool
                             :work #(let [lib (or library (rekordbox-read/read-source source))]
                                      (cond-> lib
                                        (some? playlist-id) (rekordbox-read/with-analysis playlist-id)))
                             :done #(answer {:library %})
                             :failed #(answer {:error (read-error-sentence source %)})
                             :level :warn
                             :message (str "Couldn't read the rekordbox library at " (:path source))})))

(defn- effect-ilda-read
  [{:keys [path resource on-result]} dispatch]
  (let [what (if (some? resource) resource path)]
    (async/submit! dispatch {:task :ilda/read
                             :on :pool
                             :work #(if (some? resource)
                                      (ilda-files/read-resource resource)
                                      (ilda-files/read-file path))
                             :done #(merge on-result %)
                             :failed #(merge on-result (ilda-files/read-failure (ilda-files/source-name {:path path :resource resource}) %))
                             :level :warn
                             :message (str "Couldn't read the ILDA file " what)})))

(defn- effect-ilda-write
  [{:keys [path state export on-result]} dispatch]
  (async/submit! dispatch {:task :ilda/write
                           :on :pool
                           :work #(ilda-files/write-file! path (fn [write!]
                                                                 (offline-render/ilda-export! state export (offline-render/input-values state) write!)))
                           :done #(assoc on-result :path %)
                           :failed #(merge on-result (ilda-files/write-failure path %))
                           :level :warn
                           :message (str "Couldn't export the ILDA file " path)}))

(defn- effect-output-sync
  [{:keys [projectors]} dispatch]
  (output-runtime/submit-sync! projectors dispatch))

(defn- effect-output-write-status
  [status _dispatch]
  (swap-app-state! assoc-in output-runtime/status-path status))

(defn- effect-output-stop
  [_ dispatch]
  (output-runtime/submit-stop! dispatch))

(defn- effect-output-error
  [{:keys [key message]} _dispatch]
  (if (some? message)
    (output-errors/report! key message)
    (output-errors/ok! key)))

(defn- fx-event-placeholders
  [event]
  (let [placeholder? #(identical? :fx/event %)
        updates (:updates event)]
    (concat (for [[k v] event
                  :when (and (not (#{:state :fx/event} k)) (placeholder? v))]
              [k])
            (when (map? updates)
              (for [[k v] updates
                    :when (placeholder? v)]
                [:updates k])))))

(defn- with-fx-event
  [handler]
  (fn [event]
    (let [paths (fx-event-placeholders event)]
      (cond
        (empty? paths)
        (handler event)

        (contains? event :fx/event)
        (handler (reduce #(assoc-in %1 %2 (:fx/event event)) event paths))

        :else
        (do (log/warn "Event" (:event/type event) "has :fx/event placeholders at" (vec paths)
                      "but no :fx/event value; they stay as they are")
            (handler event))))))

(def ^:private learn-starts
  #{:input/start-learn :input/midi-start-learn :input/osc-start-learn :vibe/learn-all :input/learn-captured})

(defn new-learn-id
  "A new learn attempt's id: a random UUID (tests stand in for it)."
  []
  (random-uuid))

(defn- with-fresh-learn-id
  [handler]
  (fn [event]
    (handler (cond-> event
               (contains? learn-starts (:event/type event)) (assoc :fresh-learn-id (new-learn-id))))))

(def inner-pipeline
  "The core of handle-event-pipeline: handlers/handle-event inside the show
   lock, an effect edit's target, the step grid window's control target and
   the timeline invariants (described there), with no history, dirty flag,
   output sync, autosave, learn or effect of its own. The live edits
   (events.live-edits/render-state) run a drag's events through it, so
   what the laser shows mid-drag is what the release writes."
  (-> handlers/handle-event
      show-lock/wrap-show-lock
      chain-helpers/wrap-effect-instance-target
      step-grid-handlers/wrap-step-grid-control-target
      timeline-handlers/wrap-normalize-timelines))

(def handle-event-pipeline
  "Event handler pipeline (inner-pipeline, then the rest): the show lock (innermost: while it is on, the
   events it refuses change [:ui] only, events/show_lock.clj), an effect
   edit's target (just outside the lock: an edit that names its effect by
   its instance is found where it is now before the lock classifies it,
   chain-helpers/wrap-effect-instance-target), the step grid window's
   control target (the window's parameter controls name its pattern,
   found where it is now before the lock classifies it,
   handlers/step_grid.clj), timeline
   invariants enforced on changed cue chains (so history sees normalized
   state), the recording log (handlers/recording.clj wrap-capture: outside
   the normalizing, which can drop a chase marker a session's end must
   see, and inside history, which never sees [:recording], no document
   root), undo history for undoable document edits, then the
   unsaved-changes flag derived for every event
   (see handlers/history.clj), then the safety versions: a change to a
   projector's safety zone (undo included) moves its versions on
   (guard/wrap-safety-versions), then the output sync: a change to
   what the engines are built from (undo included) requests a refresh while
   streaming (handlers/output_sync.clj), and the rig autosave: a change to
   the rig (undo included) requests a write of the rig file
   (handlers/rig_autosave.clj). Then the learn attempt's lifetime: one
   whose owner went ends, and the router's learn slot follows the active
   attempt (handlers.input/wrap-learn-lifetime, :input/sync-learn). Then,
   in dev mode only, the lost-update check tags the :state effect with the
   event's snapshot. An event that can begin a learn attempt gets its id
   (with-fresh-learn-id). Outermost, with-fx-event puts a map event's
   :fx/event value where its view wrote the placeholder.

   app/create-app gives it, with :state first (ordered-pipeline) and for
   one app instance (instance-handler), to fx/create-app together with
   co-effects and effects, so it runs on the cljfx agent."
  (-> inner-pipeline
      recording-handlers/wrap-capture
      history-handlers/wrap-history
      history-handlers/wrap-dirty
      guard/wrap-safety-versions
      output-sync/wrap-output-sync
      rig-autosave/wrap-rig-autosave
      input-handlers/wrap-learn-lifetime
      wrap-lost-update-check
      with-fresh-learn-id
      with-fx-event))

(def ^:private leading-effects
  [:state :input/sync-learn])

(defn- state-first
  [handler]
  (fn [event]
    (let [result (handler event)]
      (if (find result :state)
        (concat (keep #(find result %) leading-effects)
                (apply dissoc result leading-effects))
        result))))

(defn- with-handler-errors
  [handler]
  (let [notice (state-first (wrap-lost-update-check (fn [{:keys [event/type] :as event}]
                                                      (failure-notice (:state event) type))))]
    (fn [event]
      (.set turn-type (:event/type event))
      (try
        (handler event)
        (catch Throwable t
          (log/error t "Event" (:event/type event) "failed; it changed nothing")
          (if (strict-events?)
            (throw t)
            (notice event)))))))

(def ordered-pipeline
  "handle-event-pipeline with its :state effect first (state-first), and a
   throw anywhere in it said on the status bar (with-handler-errors,
   outermost). What event-handler runs, and an app's instance-handler while
   it is live. Under strict events, the tests', the throw goes on instead,
   as from handle-event-pipeline itself: a test that runs the event itself
   (event-handler, this, dispatch! without an app) gets it; with an app
   mounted it reaches the agent's error handler, which logs it."
  (with-handler-errors (state-first handle-event-pipeline)))

(def co-effects
  "Co-effects injected into every event:
   - :state - current application state
   - :time - current timestamp"
  {:state co-effect-state
   :time co-effect-time})

(def ^:private uncaught
  #{:state :dev/swap-state :dispatch :dispatch-n})

(defn- guard-all
  [effects]
  (into {}
        (map (fn [[k consumer]]
               [k (if (= :dev/deliver k)
                    consumer
                    (fn [value dispatch]
                      (if-let [instance (retired)]
                        (dropped instance (str "its " k))
                        (if (contains? uncaught k)
                          (consumer value dispatch)
                          (try
                            (consumer value dispatch)
                            (catch Throwable t
                              (effect-failed! k t dispatch)))))))]))
        effects))

(def effects
  "Effects handled for every event. Those marked (inline) continue the current
   event through run-inline; those marked (later) call back through dispatch
   from another thread, which with the app running queues on the agent.
   Each does nothing (logged) for an event of a retired app instance, but
   :dev/deliver; one that throws, but :state, :dev/swap-state, :dispatch
   and :dispatch-n, is logged and said on the status bar, and the event's
   other effects still run, or under strict events the throw goes on
   (guard-all).
   - :state - update application state
   - :dispatch - continue with another event (inline)
   - :dispatch-n - continue with several events, in order (inline)
   - :dispatch-later - dispatch event after delay; one {:event :delay-ms}
     or a vector of them, each once (later, timer thread:
     events.effects.timers)
   - :history/gesture-alarm - keep the open press's one wake-up: cancel
     its, arm the next; it dispatches :history/gesture-timeout (later,
     timer thread)
   - :link/connect - connect to Carabiner on the Link thread (input.link);
     :timing/carabiner-connected, the status listener's reports and, while
     the app aligns its beats with Link's, the beat checks' corrections
     (:timing/align-to-link-beat) come back (later, Link thread and
     Carabiner's)
   - :show-clock/read - continue :on-read with the show clock's beats, or
     with :chase-cell its timecode episode there (inline)
   - :input/sync-learn - the router's learn slot to the active learn
     attempt (input.learn/sync!, right after :state); its waiter dispatches
     the capture or the attempt's end (later, future)
   - :input/midi-list, :input/midi-connect, :input/midi-disconnect,
     :input/osc-start, :input/osc-stop - list the MIDI inputs, connect or
     disconnect one (or all), start or stop the OSC server, on the device
     worker (input.devices); its result comes back (later, input-devices
     thread)
   - :input/ltc-list, :input/ltc-open, :input/ltc-close - list the audio
     inputs, open one for LTC ({:device :channel}) or close it, on the
     same worker; :timecode/ltc-listed, -opened, -closed come back (later,
     input-devices thread)
   - :djlink/start, :djlink/stop - connect to the CDJ network (beat-link) or
     disconnect, on the djlink worker (input.djlink); :djlink/status and
     :djlink/decks come back (later, djlink thread)
   - :multi-engine/start, :multi-engine/refresh - queue a sync of the engines
     with {:projectors …} on the output thread; :output/status comes back
     later through dispatch (later, output-status thread)
   - :multi-engine/stop - queue a stop of every engine on the output thread
   - :output/write-status - store the output status at its path only
   - :output/error - report an output error ({:key :message}), or clear it
     (:message nil)
   - :project/save - write project zip to disk, then :project/mark-clean, or
     :on-failed with the :reason save-problem gives (inline)
   - :project/load - read project zip from disk, then :on-loaded (inline)
   - :recent/remember - put a show opened or saved first in recent.edn (inline)
   - :debug/save-state - write the state to a timestamped file in :dir
     (state/save-state-debug!), then dispatch :on-result with its :path or
     the :error (later, effects pool)
   - :recent/read - list recent.edn's shows (recent-file/shows), then
     dispatch :on-result with :shows (later, effects pool)
   - :rig/write - hand the rig file's contents to the rig writer; :rig/written
     or :rig/write-failed comes back (later, rig-writer thread)
   - :rig/flush - wait for the rig writer to finish what it was given (at
     most rig-store/flush-ms), then dispatch :then, even when the wait
     fails (later, effects pool)
   - :addons/install - check an add-on jar and copy it into the add-ons
     folder as <name>.jar.new; :addons/installed or :addons/install-failed
     comes back (later, effects pool)
   - :fx/show-file-chooser - show file open/save dialog, or a folder chooser
     (:mode :directory); :on-result with its :file-path, nil when cancelled
     or when there is no FX thread (later, FX thread)
   - :rekordbox/read - read a rekordbox stick or XML (and a playlist's track
     analysis), then dispatch :on-result with :library or :error (later,
     effects pool)
   - :ilda/read - import an .ild file (ilda-files/read-file, its :path) or a
     shipped test pattern (ilda-files/read-resource, its :resource), then dispatch
     :on-result with its result: :file, :projector and :skipped-projectors,
     or :error (later, effects pool)
   - :ilda/write - render :export of :state (offline-render/ilda-export!,
     the faders as they are now) and write it to :path a frame at a time
     (ilda-files/write-file!), then dispatch :on-result with :path, or
     :error, a sentence (later, effects pool)
   - :window/set-fullscreen - set fullscreen on the main window;
     :view/fullscreen-changed comes back when it isn't what was asked
     (later, FX thread)
   - :system/exit - end the application through the fn registered with set-exit-fn!
   - :system/open-url - open a URL in the system browser (effects pool)
   - :system/open-folder - make a folder and open it in the file manager
     (Desktop, then xdg-open on Linux); :on-failed with its :path comes back
     when neither can (later, effects pool)
   - :dev/reload - reload :styles or :app code (dev only)
   - :dev/deliver - deliver events/flush!'s promise (:dev/flush)
   - :dev/swap-state - events/write-state!'s write: (apply swap-state! f
     args) on the event thread, after this turn's :state (:dev/write-state)
   - :clipboard/write - put a clip's EDN, or a string as it is, on the OS
     clipboard (FX thread, no follow-up)
   - :clipboard/read - read the OS clipboard, then dispatch :then with
     :clipboard/system (later, FX thread)
   - :projectors/scan - scan for IDN devices and every driver's;
     :projectors/scan-complete or :projectors/scan-failed comes back, with
     its :scan-id, whatever the scan throws (later, effects pool)"
  (guard-all
   {:state effect-state
    :dispatch effect-dispatch
    :dispatch-n effect-dispatch-n
    :dispatch-later timers/effect-dispatch-later
    :history/gesture-alarm timers/effect-gesture-alarm
    :link/connect effect-link-connect
    :show-clock/read effect-show-clock-read
    :input/sync-learn effect-sync-learn
    :input/midi-list (device-request :midi/list)
    :input/midi-connect (device-request :midi/connect)
    :input/midi-disconnect (device-request :midi/disconnect)
    :input/osc-start (device-request :osc/start)
    :input/osc-stop (device-request :osc/stop)
    :input/ltc-list (device-request :ltc/list)
    :input/ltc-open (device-request :ltc/open)
    :input/ltc-close (device-request :ltc/close)
    :djlink/start (djlink-request :start)
    :djlink/stop (djlink-request :stop)
    :multi-engine/start effect-output-sync
    :multi-engine/stop effect-output-stop
    :multi-engine/refresh effect-output-sync
    :output/write-status effect-output-write-status
    :output/error effect-output-error
    :project/save effect-save-project
    :project/load effect-load-project
    :recent/remember effect-remember-recent
    :recent/read effect-read-recent
    :debug/save-state effect-save-state-debug
    :rig/write effect-rig-write
    :rig/flush effect-rig-flush
    :addons/install effect-addons-install
    :fx/show-file-chooser effect-show-file-chooser
    :rekordbox/read effect-rekordbox-read
    :ilda/read effect-ilda-read
    :ilda/write effect-ilda-write
    :window/set-fullscreen effect-window-set-fullscreen
    :system/exit effect-system-exit
    :system/open-url effect-system-open-url
    :system/open-folder effect-system-open-folder
    :dev/reload effect-dev-reload
    :dev/deliver effect-dev-deliver
    :dev/swap-state effect-dev-swap-state
    :clipboard/write effect-clipboard-write
    :clipboard/read effect-clipboard-read
    :projectors/scan effect-projectors-scan}))

(def event-handler
  "The ordered pipeline wrapped with co-effects and effects, run
   synchronously on the calling thread (tests, and dispatch! without an app)."
  (-> ordered-pipeline
      (fx/wrap-co-effects co-effects)
      (fx/wrap-effects effects)))

(defn new-instance!
  "A new app instance, the live one from now on (the one before it is
   retired): {:id n :epoch e}, e the epoch of the context now (state/epoch),
   the only context its events write. app/create-app makes one for each
   app, after init-state!."
  []
  (reset! !live-instance {:id (swap! !instances inc) :epoch (state/epoch)}))

(defn retire!
  "Retire the live app instance (app/stop!): from now on its events are
   dropped as they come, and an effect of one still running does nothing
   (logged)."
  []
  (reset! !live-instance nil)
  nil)

(defn instance-handler
  "The event handler of app instance (new-instance!): app/create-app's
   :event-handler, so cljfx's handler for the app, the app's one dispatcher,
   runs it for every event, on the app's agent. It puts the instance on that
   agent's metadata, where the event's effects find it (current-instance),
   then runs ordered-pipeline while the instance is live. Once it is
   retired, an event is dropped as it comes (logged), but for
   events/flush!'s marker, delivered: every event queued before it has been
   handled, by being dropped."
  [instance]
  (fn [{:keys [event/type] :as event}]
    (when-let [a *agent*]
      (when-not (identical? instance (::instance (meta a)))
        (alter-meta! a assoc ::instance instance)))
    (cond
      (live? instance) (ordered-pipeline event)
      (= :dev/flush type) (do (deliver (:promise event) true) nil)
      :else (dropped instance type))))

(def event-thread-name
  "The name of the one thread every app instance's events run on."
  "laser-show-events")

(defonce ^{:private true}
  !event-thread
  (atom nil))

(defonce ^{:doc "A single-thread executor with one daemon thread,
   event-thread-name. app/create-app gives it to cljfx as :fx/executor, so
   every app instance's agent runs its events here, one at a time: an old
   app's late event can't run alongside the new app's. defonce, so a dev
   code reload keeps the thread."}
  event-executor
  (Executors/newSingleThreadExecutor
   (reify ThreadFactory
     (newThread [_ r]
       (let [t (worker/daemon-thread event-thread-name r)]
         (reset! !event-thread t)
         t)))))

(defn on-event-thread?
  "Is this the event thread (event-executor's)?"
  []
  (identical? (Thread/currentThread) @!event-thread))

(defonce ^:private *dispatch-fn (atom nil))

(defn set-dispatch-fn!
  "Set the dispatch function to use for dispatch!
   
   Called by app.clj after creating the app to enable dispatch!
   to route through the app's async event handler."
  [dispatch-fn]
  (reset! *dispatch-fn dispatch-fn))

(defn set-exit-fn!
  "Set the function the :system/exit effect calls (nil to clear it).
   app/start! registers the real one; tests register a recording fn so they
   can see an exit request without ending the JVM."
  [exit-fn]
  (reset! !exit-fn exit-fn))

(defn dispatch!
  "Dispatch an event through the app's async event handler (agent thread).
   
   When the app is running, events are queued to the agent and processed
   asynchronously with full co-effects injection and effects execution.
   The call returns immediately (non-blocking).
   
   Fallback: Before app initialization (or in tests when app not started),
   runs the event through event-handler synchronously on the calling thread,
   with every effect. A throw in its handler or in one of its effects is
   then logged and said on the status bar, as in the app, and dispatch!
   returns as ever; under strict events (the tests') it throws to the
   caller instead, and so does a state write's (:state, write-state!'s) or
   an unregistered effect's either way.
   
   Use cases:
   - Imperative event handlers in UI (drag/drop, context menus)
   - Non-UI event sources (MIDI, OSC, keyboard)
   - REPL testing (uses fallback when app not initialized)
   
   Usage:
   (dispatch! {:event/type :grid/trigger-cell :col 0 :row 0})"
  [event]
  (if-let [dispatch @*dispatch-fn]
    (dispatch event)
    (do
      (when-not (= :drag (:interaction/type event))
        (log/debug "dispatch! using FALLBACK for event:" (:event/type event)))
      (event-handler event))))

(defn flush!
  "Wait until every event queued before this call has been handled: true,
   or false when that took longer than timeout-ms (default 2000). It queues
   :dev/flush with a promise, which the event delivers when it runs. On the
   event thread or the FX thread it returns false at once: the event thread
   is busy with the event in flight, and the FX thread may be what that
   event waits for. Without an app the fallback is synchronous, so true at
   once. On an interrupted thread it returns false and keeps the flag set.
   For tests and the REPL: (dispatch! event), then (flush!)."
  ([] (flush! 2000))
  ([timeout-ms]
   (if (or (on-event-thread?) (Platform/isFxApplicationThread))
     false
     (let [p (promise)]
       (dispatch! {:event/type :dev/flush :promise p})
       (try
         (deref p timeout-ms false)
         (catch InterruptedException _
           (.interrupt (Thread/currentThread))
           false))))))

(defn write-state!
  "(apply state/swap-state! f args) on the event thread, as the next event,
   then wait for it with flush!: for tests and the REPL, where a direct
   write while an event is in flight would be lost to its write-back. Like a
   direct write it adds no undo step, leaves the unsaved flag, the output
   sync and the rig file alone (:dev/write-state returns no :state, so no
   middleware sees it). Without an app it writes at once, and what f throws
   goes to the caller; with one, to the agent's error handler. Throws ex-info
   when the write wasn't handled within flush!'s timeout (or this is the
   event or FX thread, where flush! can't wait)."
  [f & args]
  (dispatch! {:event/type :dev/write-state :f f :args args})
  (when-not (flush!)
    (throw (ex-info "events/write-state!: the write was queued, but not handled within 2000 ms (or this thread was interrupted, or is the event or FX thread)"
                    {:thread (.getName (Thread/currentThread))
                     :interrupted? (.isInterrupted (Thread/currentThread))})))
  nil)
