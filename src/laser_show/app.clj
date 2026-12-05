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

(defonce ^{:private true :doc "The cljfx app instance."} *app (atom nil))

(defonce ^{:private true :doc "Whether start-test! mounted the app (test-mode?)."} *test-mode (atom false))

(defn- default-error-handler
  "Error handler for cljfx renderer: what a render throws (create-app gives
   it to fx/create-app as :renderer-error-handler).
   
   Logs errors and prints stack trace. In dev mode (laser-show.dev-renderer)
   the message of an invalid description's error says what is wrong with it
   and gives the cljfx component stack."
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
  "fx/create-app's :renderer-middleware for this mount: identity, but in dev
   mode laser-show.dev-renderer/middleware (dev/, on the :dev classpath
   only): cljfx.dev's description validation, component stacks in render
   errors and its F12 inspector, around cljfx's own lifecycles. Only then is
   the dev namespace looked up, once, here. If it can't be loaded or has no
   middleware: a warning and identity for this mount. Render errors are the
   renderer error handler's either way."
  []
  (if-not (dev-config/dev-mode?)
    identity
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

        :else identity))))

(defn- agent-error-handler
  "Error handler for the event processing agent: what the pipeline lets
   throw. That is a refused or failed state write (the :state effect's,
   write-state!'s :dev/swap-state, or a follow-up's through :dispatch), an
   effect key nothing registers (cljfx's wrap-effects: \"Effect … does not
   exist\"), a co-effect's throw, and under strict events (the tests') any
   handler's or effect's. Without strict events, those two are said on the
   status bar instead (events/core.clj with-handler-errors, guard-all).
   
   Logs errors and continues processing. The agent will remain usable."
  [agent-ref exception]
  (log/error exception "Error in event processing agent:")
  (.printStackTrace exception *err*))

(defn- create-app
  "Create the cljfx app with async event processing. cljfx wraps the
   pipeline (with :state first, events/ordered-pipeline) with our co-effects
   and effects and runs it on its agent, on the one event thread
   (events/event-executor, shared by every app instance), so every
   effect's dispatch queues on that agent. The :fx/context co-effect cljfx
   would add is switched off: events carry :state instead. Each app is a
   new app instance (events/new-instance!, for the context init-state!
   made last): its handler, the one dispatcher of this app, runs the
   pipeline through events/instance-handler, so once stop! retires it,
   nothing that comes back to it changes the app after it.

   cljfx makes the renderer, mounted on the context atom, with its own
   options: its context-aware lifecycles and that handler as the map event
   handler. What a render throws goes to default-error-handler; in dev mode
   get-renderer-middleware adds cljfx.dev's validation and inspector."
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


;; Application Lifecycle


(declare stop! exit!)

(defn- load-addons
  "Load the add-on jars (output.addons/load-all!, plans/2026-11-19-output-drivers/01@639000ae
   §4.2) from opts' :dir, else the add-ons folder (~/LaserShowProjects/addons),
   with the rest of opts for load-all!, and log what loaded and how long each
   took. {:addons [status …] :dir the folder's path}."
  [opts]
  (let [dir (io/file (or (:dir opts) (addons/addons-dir)))
        statuses (addons/load-all! (assoc opts :dir dir))
        {:keys [loaded failed skipped]} (group-by :state statuses)]
    (log/info "Add-ons from" (.getAbsolutePath dir) ":"
              (count loaded) "loaded" (mapv (fn [{:keys [id load-ms]}] (str id " in " load-ms " ms")) loaded)
              "·" (count failed) "failed ·" (count skipped) "skipped")
    {:addons statuses :dir (.getAbsolutePath dir)}))

(defn- dispatch-drivers-loaded!
  "Put the registered output drivers' descriptors, the add-ons' statuses and
   the add-ons folder (load-addons) into app state, through :addons/loaded."
  [{:keys [addons dir]}]
  (events/dispatch! {:event/type :addons/loaded
                     :addons (vec addons)
                     :drivers (driver/descriptors)
                     :dir dir}))

(defn- dispatch-registries-published!
  "Put the effect and modulator registries' descriptors into app state,
   through :registries/published (animation.registries), for the effect
   banks and the tap reactions."
  []
  (events/dispatch! (registries/published-event)))

(defn- starter-state
  "A fresh document: the default show (persistent/default-show-state, read
   from resources/default-show/ in a checkout and from the jar alike), with
   an identity of its own (persistent/begin-document). An empty show when
   the default show couldn't be read (default-show-notice says so)."
  []
  (-> (domains/build-initial-state)
      (persistent/default-show-state)
      (persistent/begin-document)))

(defn- default-show-notice
  "What start has to say about the default show: nil, or that it couldn't
   be read."
  []
  (when (nil? @persistent/default-show)
    persistent/default-show-unreadable-text))

(defn- join-notices
  "The startup notices that aren't nil, as one notice's text, or nil."
  [& texts]
  (some->> (seq (remove nil? texts)) (str/join " ")))

(defn- load-rig
  "state on this machine's rig, the file at path (plans/2026-11-19-zones/09):
   locked for this window if no other has it (else read only, Q-ZR-4), read
   (rig-store/read!: whatever it holds, the app starts) and applied, the
   show's groups joined by the rig's (its group copy), and [:rig-file] set.
   Returns {:state :notice (the read's, for after mounting) :recovered? (the
   backup is in use: write it to rig.edn at once)}. A read-only window never
   moves a file aside."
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
        ;; The show's groups joined by the rig's, in the saved baseline too,
        ;; so the show isn't unsaved for it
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
            opened (when-let [contents (when there? (persistent/read-project file-path))]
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
  "Once the window is up: the rig read's notice, and a recovered rig written
   back to rig.edn (else the next start would find no file and start empty)."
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
  ;; Configure Timbre logging levels (used by beat-carabiner transitive dependency)
  ;; Suppress DEBUG logs from beat-carabiner (read timeout messages are normal)
  (timbre/merge-config!
   {:min-level [["beat-carabiner.*" :info]  ;; INFO and above for beat-carabiner
                ["*" :debug]]})              ;; DEBUG for everything else

  ;; In dev mode: Allow closing windows without exiting JVM (for REPL development)
  ;; In prod mode: Closing the window exits the application normally
  (when (dev-config/dev-mode?)
    (Platform/setImplicitExit false)
    (log/info "Dev mode: Window close will not exit JVM"))

  ;; The show last opened or saved, else the default show, on this
  ;; machine's rig: in place before the window mounts, so the startup
  ;; dispatches below read its switches
  (let [rig (load-rig (starter-state) (persistent/default-rig-file))
        {:keys [reopened? notice] show :state} (startup-show (:state rig) (recent-file/default-path))
        rig (assoc rig
                   :state show
                   :notice (join-notices (:notice rig) notice (when-not reopened? (default-show-notice))))
        ;; The add-on jars' drivers, registered before the output runtime opens
        loaded-addons (load-addons {})]
    (state/init-state! (:state rig))

    (output-runtime/open!)
    (output-runtime/install-shutdown-hook!)
    (devices/open!)
    (link/open!)
    (djlink/open!)
    (rig-store/install-shutdown-hook!)

    (let [app (create-app)]
      (reset! *app app)
      ;; Wire dispatch! to use app's handler (wrapped with async agent)
      (events/set-dispatch-fn! (:handler app))
      (state/guard-writes! {:allowed? events/on-event-thread? :strict? (dev-config/dev-mode?)})
      (events/set-exit-fn! #(exit!))
      (input-mapper/set-dispatch-fn! events/dispatch!))

    (after-rig-loaded! rig)

    ;; The output drivers and add-ons, as data for the views; before the
    ;; startup scan, so it sees every driver
    (dispatch-drivers-loaded! loaded-addons)
    ;; The effects and modulators, as data for the banks and the reactions
    (dispatch-registries-published!))

  ;; After dispatch! reaches the agent, so the clock's reports queue there
  (show-clock/start!)

  ;; Carabiner, unless Auto-connect is off: the Link owner connects on its
  ;; own thread (input.link), and its status comes back as events
  (events/dispatch! {:event/type :timing/carabiner-auto-connect})

  ;; The CDJ network, if its switch is on: beat-link starts on the djlink
  ;; thread (input.djlink), and the decks come back as events
  (events/dispatch! {:event/type :djlink/sync})

  ;; Auto-scan for IDN devices on startup
  (log/info "Starting automatic device discovery...")
  (events/dispatch! {:event/type :projectors/scan-network})

  ;; Start fast-path global input mapper for Midi/OSC/Keyboard events
  (input-mapper/start-mapper!)

  ;; Start Gamepad input parsing thread. Events go to the input router (like
  ;; MIDI/OSC), not the cljfx event pipeline.
  (gamepad/start! router/dispatch!
                  #(get-in (state/get-raw-state) [:backend :input :gamepad :enabled?] true))

  (log/info "Laser Show application started.")
  @*app)

(defn- stop-streaming!
  "Drain the output runtime: every engine is stopped, so each DAC gets its IDN
   close packets instead of waiting for its link timeout, and nothing starts
   an engine again until the app is started again."
  []
  (try
    (output-runtime/drain! 2000)
    (catch Exception e
      (log/warn "Error stopping streaming engines:" (.getMessage e)))))

(defn- release-devices!
  "Close the MIDI inputs and the OSC server (input.devices/release!), the
   Carabiner connection with its status listener (input.link/release!) and
   the CDJ network (input.djlink/release!): what their owners have open,
   whatever state says. Each is closed once, in its own try, and nothing is
   written back: the next start replaces app state."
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
  "Write the rig change still pending, and wait for the write running (at
   most rig-store/flush-ms), then let go of the rig file's lock, so the next
   window can write it: after that write, never during it, unless the wait
   ran out (logged; shutdown doesn't wait any longer). A write's result,
   reported meanwhile, is queued as an event, behind this one."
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
    ;; Nothing streams now: the next start loads the add-ons again
    (addons/unload-all!)
    (when app
      (events/flush! 1000)
      (release-devices!))
    (events/retire!)
    ;; A learn attempt's listener and waiter go with the app: whatever it
    ;; caught is dropped with the app's late events, never sent elsewhere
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
  "End the application (the :system/exit effect calls this). In dev mode the JVM
   and its REPL stay alive; otherwise the process exits."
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




;; Main Entry Point

(defn -main
  "Main entry point for the application.
   
   Starts the GUI application."
  [& _args]
  (start!))
