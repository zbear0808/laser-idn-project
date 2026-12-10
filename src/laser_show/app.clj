(ns laser-show.app
  "Main application entry point for the laser show GUI.
   
   This module:
   - Initializes the state system
   - Creates the cljfx application using fx/create-app
   - Provides start/stop functions for the app lifecycle
   - Integrates cljfx dev tools in development mode
   
   Usage:
   (start!)  - Start the application
   (stop!)   - Stop the application
   (-main)   - Main entry point"
  (:require [cljfx.api :as fx]
            [clojure.java.io :as io]
            [clojure.string :as str]
            [clojure.tools.logging :as log]
            [taoensso.timbre :as timbre]
            [laser-show.state.core :as state]
            [laser-show.state.domains :as domains]
            [laser-show.state.history :as history]
            [laser-show.state.persistent :as persistent]
            [laser-show.state.recent-file :as recent-file]
            [laser-show.state.rig-file :as rig-file]
            [laser-show.state.rig-store :as rig-store]
            [laser-show.events.core :as events]
            [laser-show.events.handlers.menu :as menu]
            [laser-show.views.root :as root]
            [laser-show.animation.registries :as registries]
            [laser-show.animation.show-time :as show-time]
            [laser-show.services.show-clock :as show-clock]
            [laser-show.backend.output-runtime :as output-runtime]
            [laser-show.output.addons :as addons]
            [laser-show.output.driver :as driver]
            [laser-show.events.handlers.input-mapper :as input-mapper]
            [laser-show.input.devices :as devices]
            [laser-show.input.djlink :as djlink]
            [laser-show.input.learn :as learn]
            [laser-show.input.link :as link]
            [laser-show.input.gamepad :as gamepad]
            [laser-show.input.router :as router]
            [laser-show.dev-config :as dev-config]
            [clojure.pprint :as pprint])
  (:import [javafx.application Platform])
  (:gen-class))

(defonce ^{:private true} *app (atom nil))

(defonce ^{:private true} *test-mode (atom false))

(defn- default-error-handler
  [^Throwable ex]
  (log/error ex "Error in cljfx renderer:")
  (binding [*out* *err*]
    (println "Error in cljfx renderer:" (.getMessage ex))
    (when-let [data (ex-data ex)]
      (println "Exception Data:")
      (pprint/pprint data))
    (println "Stack trace:")
    (.printStackTrace ex *out*)))

(defn- get-renderer-middleware
  []
  (cond
    (dev-config/validate-renders?)
    (let [middleware (try
                       (requiring-resolve 'laser-show.dev-renderer/middleware)
                       (catch Throwable t
                         (log/warn t "Dev mode: could not load laser-show.dev-renderer (dev/ and cljfx.dev, the :dev alias);"
                                   "rendering without cljfx.dev validation or the F12 inspector")
                         ::not-loaded))]
      (cond
        (var? middleware)
        (do (log/info "🔧 Dev mode: renderer middleware laser-show.dev-renderer/middleware,"
                      "cljfx.dev validation (F12 opens its inspector)")
            @middleware)

        (nil? middleware)
        (do (log/warn "Dev mode: laser-show.dev-renderer has no middleware;"
                      "rendering without cljfx.dev validation or the F12 inspector")
            identity)

        :else identity))

    (dev-config/dev-mode?)
    (do (log/info "Dev mode without render validation: the :dev-validate alias"
                  "(-Dlaser-show.dev.validate=true) adds cljfx.dev's checks, component stacks and F12")
        identity)

    :else identity))

(defn- agent-error-handler
  [_agent-ref exception]
  (log/error exception "Error in event processing agent:")
  (.printStackTrace exception *err*))

(defn- create-app
  []
  (fx/create-app
   (state/get-context-atom)
   :event-handler (events/instance-handler (events/new-instance!))
   :co-effects (assoc events/co-effects :fx/context (constantly nil))
   :effects events/effects
   :desc-fn (fn [_] {:fx/type root/root-view})
   :renderer-middleware (get-renderer-middleware)
   :renderer-error-handler default-error-handler
   :async-agent-options {:error-handler agent-error-handler
                         :fx/executor events/event-executor}))

(declare stop! exit!)

(defn- load-addons
  [opts]
  (let [dir (io/file (:dir opts))
        statuses (addons/load-all! (assoc opts :dir dir))
        {:keys [loaded failed skipped]} (group-by :state statuses)]
    (log/info "Add-ons from" (.getAbsolutePath dir) ":"
              (count loaded) "loaded" (mapv (fn [{:keys [id load-ms]}] (str id " in " load-ms " ms")) loaded)
              "·" (count failed) "failed ·" (count skipped) "skipped")
    {:addons statuses :dir (.getAbsolutePath dir)}))

(defn- dispatch-drivers-loaded!
  [{:keys [addons dir]}]
  (events/dispatch! {:event/type :addons/loaded
                     :addons (vec addons)
                     :drivers (driver/descriptors)
                     :dir dir}))

(defn- dispatch-registries-published!
  []
  (events/dispatch! (registries/published-event)))

(defn- starter-state
  []
  (-> (domains/build-initial-state)
      (persistent/default-show-state)
      (persistent/begin-document)))

(defn- default-show-notice
  []
  (when (nil? @persistent/default-show)
    persistent/default-show-unreadable-text))

(defn- join-notices
  [& texts]
  (some->> (seq (remove nil? texts)) (str/join " ")))

(defn- load-rig
  [state path]
  (let [locked? (rig-store/lock! path)
        {:keys [status doc notice]} (rig-store/read! path {:read-only? (not locked?)})
        read-only? (or (not locked?) (= :newer status))
        modified (let [f (java.io.File. ^String path)] (when (.exists f) (.lastModified f)))
        rigged (-> (cond-> state doc (rig-file/apply-rig-document doc))
                   (update :rig-file merge {:path path
                                            :status (if locked? status :locked)
                                            :read-only? read-only?
                                            :written-at (when doc modified)}))
        join-groups #(update % :zone-groups merge (get-in rigged [:rig-file :group-copy]))]
    (log/info "Rig file" path (name (get-in rigged [:rig-file :status])) (when read-only? "(read only)"))
    {:state (-> rigged join-groups (history/backfill-baseline join-groups))
     :notice notice
     :recovered? (and (= :recovered status) (not read-only?))}))

(defn startup-show
  "The show start opens on state (the default show on this machine's rig):
   the first show in recent.edn at recent-path, opened as File > Open opens
   it (menu/prepare-open: this rig stays, its rig report as Open gives it),
   else state as it is. [:recent :path] is set either way, so what is
   opened or saved next is remembered. {:state :reopened? :notice}: the
   notice, when the show recent.edn names couldn't be opened, says so; the
   file keeps it, so a drive not plugged in this time works next time."
  [state recent-path]
  (let [state (assoc-in state [:recent :path] recent-path)
        file-path (first (:projects (recent-file/read-file recent-path)))]
    (if-not file-path
      {:state state :reopened? false}
      (let [there? (.exists (io/file file-path))
            opened (when-let [contents (when there? (persistent/open-project file-path))]
                     (try
                       (menu/prepare-open state contents file-path)
                       (catch Exception e
                         (log/error "Can't reopen" file-path "-" (ex-message e))
                         nil)))
            show-name (.getName (io/file file-path))]
        (if opened
          (do (log/info "Reopened" file-path)
              {:state opened :reopened? true})
          {:state state
           :reopened? false
           :notice (if there?
                     (str "Couldn't reopen " show-name ". Started on the default show.")
                     (str "Couldn't reopen " show-name ": it isn't there. Started on the default show."))})))))

(defn- after-rig-loaded!
  [{:keys [notice recovered?]}]
  (when notice
    (events/dispatch! {:event/type :rig/startup-notice :text notice :level :warning}))
  (when recovered?
    (events/dispatch! {:event/type :rig/retry-write})))

(defn start!
  "Start the laser show application.
   
   Initializes state on this machine's rig (its file, ~/LaserShowProjects/rig.edn),
   on the show last opened or saved (~/LaserShowProjects/recent.edn,
   startup-show), else the default show,
   loads the add-on jars (~/LaserShowProjects/addons) before the output
   runtime opens, creates renderer, and mounts the UI.
   Auto-scans for IDN devices on startup, matched against the loaded rig.
   Returns the app instance. Test mode ends first (test-mode?)."
  []
  (reset! *test-mode false)
  (timbre/merge-config!
   {:min-level [["beat-carabiner.*" :info]
                ["*" :debug]]})

  (when (dev-config/dev-mode?)
    (Platform/setImplicitExit false)
    (log/info "Dev mode: Window close will not exit JVM"))

  (let [rig (load-rig (starter-state) (persistent/default-rig-file))
        {:keys [reopened? notice] show :state} (startup-show (:state rig) (recent-file/default-path))
        rig (assoc rig
                   :state show
                   :notice (join-notices (:notice rig) notice (when-not reopened? (default-show-notice))))
        loaded-addons (load-addons {:dir (addons/addons-dir)})]
    (state/init-state! (:state rig))

    (output-runtime/open!)
    (output-runtime/install-shutdown-hook!)
    (devices/open!)
    (link/open!)
    (djlink/open!)
    (rig-store/install-shutdown-hook!)

    (let [app (create-app)]
      (reset! *app app)
      (events/set-dispatch-fn! (:handler app))
      (state/guard-writes! {:allowed? events/on-event-thread? :strict? (dev-config/dev-mode?)})
      (events/set-exit-fn! #(exit!))
      (input-mapper/set-dispatch-fn! events/dispatch!))

    (after-rig-loaded! rig)

    (dispatch-drivers-loaded! loaded-addons)
    (dispatch-registries-published!))

  (show-clock/start!)

  (events/dispatch! {:event/type :timing/carabiner-auto-connect})

  (events/dispatch! {:event/type :djlink/sync})

  (log/info "Starting automatic device discovery...")
  (events/dispatch! {:event/type :projectors/scan-network})

  (input-mapper/start-mapper!)

  (gamepad/start! router/dispatch!
                  #(get-in (state/get-raw-state) [:backend :input :gamepad :enabled?] true))

  (log/info "Laser Show application started.")
  @*app)

(defn- stop-streaming!
  []
  (try
    (output-runtime/drain! 2000)
    (catch Exception e
      (log/warn "Error stopping streaming engines:" (.getMessage e)))))

(defn- release-devices!
  []
  (try
    (devices/release! 1000)
    (catch Exception e
      (log/warn "Error releasing the MIDI inputs and the OSC server:" (.getMessage e))))
  (try
    (link/release! 1000)
    (catch Exception e
      (log/warn "Error disconnecting from Carabiner:" (.getMessage e))))
  (try
    (djlink/release! 1000)
    (catch Exception e
      (log/warn "Error disconnecting from the CDJ network:" (.getMessage e)))))

(defn- stop-rig-file!
  []
  (let [done? (try
                (rig-store/flush! rig-store/flush-ms)
                (catch Exception e
                  (log/warn "Error writing the rig file:" (.getMessage e))
                  false))]
    (when-not done?
      (log/warn "Letting go of the rig file's lock with its last write unfinished"))
    (rig-store/unlock!)))

(defn stop!
  "Stop the mounted cljfx application and release application-owned services:
   the UI, the show clock, the input mapper, the gamepad poller, the
   streaming engines (the output runtime is drained), the add-ons' drivers
   (unregistered, their jars closed), input devices, the Carabiner link,
   the CDJ network (input.djlink/release!),
   a learn attempt's listener and waiter (input.learn/retire!), the rig
   file (its pending change written and the write running finished, then
   its lock let go: stop-rig-file!) and the open press's deadline
   wake-up (events/dispose-gesture-alarm!). dispatch!
   falls back to the synchronous handler afterwards, and the write guard
   start! or start-test! installed is removed. Test mode ends first
   (test-mode?).

   It writes nothing to app state. The devices are closed after the events
   already queued have run (within 1 s; on the event thread, as on Quit, it
   can't wait for them and doesn't), and only by the call that claimed the
   app, so each is closed once: the MIDI inputs and the OSC server by their
   owner (input.devices/release!, which takes no request until the next
   start), the Carabiner connection by its own (input.link/release!,
   likewise). Then the app instance
   is retired (events/retire!), before the rig file's last write: what
   comes back to it later (that write's result, Exit after its wait for the
   rig, a scan, a learn, an event still running) is dropped, so it can't
   change an app started after it.

   This is intentionally idempotent so UI fixtures can safely call it from
   `finally` blocks after a failed startup or test."
  []
  (reset! *test-mode false)
  (let [[app] (reset-vals! *app nil)]
    (when-let [{:keys [renderer]} app]
      (fx/unmount-renderer (state/get-context-atom) renderer))
    (show-clock/stop!)
    (input-mapper/stop-mapper!)
    (gamepad/stop!)
    (stop-streaming!)
    (addons/unload-all!)
    (when app
      (events/flush! 1000)
      (release-devices!))
    (events/retire!)
    (learn/retire!)
    (stop-rig-file!)
    (events/dispose-gesture-alarm!)
    (events/set-exit-fn! nil)
    (events/set-dispatch-fn! nil)
    (state/guard-writes! nil)
    (when (dev-config/dev-mode?)
      (Platform/setImplicitExit false))
    nil))

(defn- exit!
  []
  (stop!)
  (when-not (dev-config/dev-mode?)
    (Platform/exit)
    (System/exit 0)))

(defn start-test!
  "Mount the application UI without starting hardware or background services.

   This is intended for TestFX and other UI integration tests. The supplied
   state is isolated at the cljfx context level, while the normal event
   handler and production root view remain in use. No show clock runs: tests
   tick it by hand (show-clock/tick!), and show time starts from nothing.

   While it runs, a write to app state from any thread but the event thread
   throws (state/guard-writes!): tests write with events/write-state!.

   No rig file is read or written unless the state names one in
   [:rig-file :path] (a test's temp folder): then it is locked, read and
   saved as app/start! does with the real one, so no test reaches the user's
   ~/LaserShowProjects/rig.edn.

   No add-on is loaded unless opts has :addons-dir (a test's temp folder):
   then its jars load as app/start! loads the real folder's, before the
   output runtime opens, for :addons-platform ({:os :arch}, default this
   machine's) and without classpath descriptors. Either way :addons/loaded
   says which folder Settings → Add-ons shows and installs into: that one,
   else output.addons/addons-dir (a temp folder in tests, test_runner.clj).
   :registries/published puts the effects and modulators in app state, as
   app/start! does. initial-state nil is the default show (starter-state).

   Once the app is mounted, test-mode? is true, until start! or stop!."
  ([]
   (start-test! (starter-state)))
  ([initial-state]
   (start-test! initial-state {}))
  ([initial-state {:keys [addons-dir addons-platform]}]
   (stop!)
   (let [initial-state (or initial-state (starter-state))
         path (get-in initial-state [:rig-file :path])
         rig (if path (load-rig initial-state path) {:state initial-state})
         loaded-addons (if addons-dir
                         (load-addons {:dir addons-dir :platform addons-platform :classpath-loader nil})
                         {:addons [] :dir (.getAbsolutePath (addons/addons-dir))})]
     (state/init-state! (:state rig))
     (show-time/reset-runtime!)
     (output-runtime/open!)
     (devices/open!)
     (link/open!)
     (djlink/open!)
     (let [app (create-app)]
       (reset! *app app)
       (events/set-dispatch-fn! (:handler app))
       (state/guard-writes! {:allowed? events/on-event-thread? :strict? true})
       (dispatch-drivers-loaded! loaded-addons)
       (dispatch-registries-published!)
       (after-rig-loaded! rig)
       (reset! *test-mode true)
       app))))

(defn test-mode?
  "Whether the app running now is one start-test! mounted, which starts no
   hardware, network or background service. True from the end of
   start-test! until start! or stop! begins; false before any start. A
   flag of this namespace, not app state."
  []
  @*test-mode)

(defn -main
  "Main entry point for the application.
   
   Starts the GUI application."
  [& _args]
  (start!))
