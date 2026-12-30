(ns laser-show.app
  "The app's entry point and lifecycle: start! (the full app), start-test!
   (the UI with no devices or services) and stop!, each making or retiring the
   cljfx app, the state and its services. -main starts it, logging to the
   log file, and shows why when it can't."
  (:require [cljfx.api :as fx]
            [cljfx.event-handler :as event-handler]
            [clojure.java.io :as io]
            [clojure.string :as str]
            [clojure.tools.logging :as log]
            [taoensso.timbre :as timbre]
            [laser-show.common.app-dirs :as app-dirs]
            [laser-show.common.build-info :as build-info]
            [laser-show.common.log-file :as log-file]
            [laser-show.common.process-priority :as process-priority]
            [laser-show.common.util :as u]
            [laser-show.state.core :as state]
            [laser-show.state.domains :as domains]
            [laser-show.state.persistent :as persistent]
            [laser-show.state.recent-file :as recent-file]
            [laser-show.state.recovery-store :as recovery-store]
            [laser-show.state.settings-file :as settings-file]
            [laser-show.state.rig-load :as rig-load]
            [laser-show.state.rig-store :as rig-store]
            [laser-show.events.core :as events]
            [laser-show.events.effects.async :as async]
            [laser-show.events.effects.timers :as timers]
            [laser-show.events.latching :as latching]
            [laser-show.events.live-edits :as live-edits]
            [laser-show.events.handlers.menu :as menu]
            [laser-show.views.root :as root]
            [laser-show.animation.registries :as registries]
            [laser-show.animation.show-time :as show-time]
            [laser-show.services.dry-run :as dry-run]
            [laser-show.services.show-clock :as show-clock]
            [laser-show.services.warm-up :as warm-up]
            [laser-show.backend.dark-latch :as dark-latch]
            [laser-show.backend.output-runtime :as output-runtime]
            [laser-show.output.addons :as addons]
            [laser-show.output.driver :as driver]
            [laser-show.output.exporter :as exporter]
            [laser-show.input.mapper :as input-mapper]
            [laser-show.input.devices :as devices]
            [laser-show.input.djlink :as djlink]
            [laser-show.input.learn :as learn]
            [laser-show.input.link :as link]
            [laser-show.input.gamepad :as gamepad]
            [laser-show.input.midi :as midi]
            [laser-show.input.router :as router]
            [laser-show.dev-config :as dev-config])
  (:import [java.io PrintWriter StringWriter]
           [javafx.application Platform]
           [javafx.scene.control Alert Alert$AlertType TextArea])
  (:gen-class))

(defonce ^{:private true} *app (atom nil))

(defonce ^{:private true} *test-mode (atom false))

(defn- default-error-handler
  [ex]
  (log/error ex (str "Error in cljfx renderer" (some->> (ex-data ex) pr-str (str ": ")))))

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
      (if (var? middleware)
        (do (log/info "🔧 Dev mode: renderer middleware laser-show.dev-renderer/middleware,"
                      "cljfx.dev validation (F12 opens its inspector)")
            @middleware)
        identity))

    (dev-config/dev-mode?)
    (do (log/info "Dev mode without render validation: the :dev-validate alias"
                  "(-Dlaser-show.dev.validate=true) adds cljfx.dev's checks, component stacks and F12")
        identity)

    :else identity))

(defn- agent-error-handler
  [_agent-ref exception]
  (log/error exception "Error in event processing agent:"))

(defn- create-app
  []
  (let [*context (state/get-context-atom)
        handler (-> (events/instance-handler (events/new-instance!))
                    (event-handler/wrap-co-effects (assoc events/co-effects :fx/context (constantly nil)))
                    (event-handler/wrap-effects events/effects)
                    (event-handler/wrap-async {:error-handler agent-error-handler
                                               :fx/executor events/event-executor})
                    latching/latching)
        renderer (fx/create-renderer
                  :error-handler default-error-handler
                  :middleware (comp fx/wrap-context-desc
                                    (fx/wrap-map-desc (fn [_] {:fx/type root/root-view}))
                                    (get-renderer-middleware))
                  :opts {:fx.opt/map-event-handler handler
                         :fx.opt/type->lifecycle #(or (fx/keyword->lifecycle %)
                                                      (fx/fn->lifecycle-with-context %))})]
    (fx/mount-renderer *context renderer)
    {:renderer renderer
     :handler handler}))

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
                     :exporters (exporter/descriptors)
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
        found (rig-store/read! path {:read-only? (not locked?)})
        modified (let [f (java.io.File. ^String path)] (when (.exists f) (.lastModified f)))
        loaded (rig-load/loaded-rig state {:path path :locked? locked? :found found :modified modified})
        {:keys [status read-only?]} (get-in loaded [:state :rig-file])]
    (log/info "Rig file" path (name status) (when read-only? "(read only)"))
    loaded))

(defn load-settings
  "{:state :notice}: state with this machine's settings from settings.edn at
   path (persistent/apply-settings) and [:settings-file :path] path; :notice
   when the file couldn't be read."
  [state path]
  (let [{:keys [doc status]} (settings-file/read-file path)]
    (cond-> {:state (-> state
                        (persistent/apply-settings doc)
                        (assoc-in [:settings-file :path] path))}
      (= :unreadable status) (assoc :notice settings-file/unreadable-text))))

(defn startup-show
  "{:state :reopened? :notice}: state on the first show recent.edn names,
   opened as File > Open opens it, else as it is, [:recent :path] set; :notice
   says why it couldn't open, or names its effects this build doesn't have."
  [state recent-path]
  (let [state (assoc-in state [:recent :path] recent-path)
        file-path (first (:projects (recent-file/read-file recent-path)))]
    (if-not file-path
      {:state state :reopened? false}
      (let [{contents :files read-reason :reason} (persistent/open-project file-path)
            {:keys [opened reason]} (if contents
                                      (try
                                        {:opened (menu/prepare-open state contents file-path)}
                                        (catch Exception e
                                          (log/error e "Can't reopen" file-path)
                                          {:reason (u/error-text e)}))
                                      {:reason read-reason})]
        (if opened
          (do (log/info "Reopened" file-path)
              (if-let [text (menu/unknown-effects-text opened)]
                {:state opened :reopened? true :notice text}
                {:state opened :reopened? true}))
          {:state state
           :reopened? false
           :notice (str "Couldn't reopen " (.getName (io/file file-path)) ": " reason ". Started on the default show.")})))))

(defn startup-offer
  "state with the recovery copy of its rig (recovery-store/offer) offered at
   [:ui :dialogs :recovery-offer], when it has a rig file this window
   locked; else state as it is, so a second window is offered nothing."
  [state]
  (let [{:keys [path read-only?]} (:rig-file state)
        offer (when (and path (not read-only?)) (recovery-store/offer path))]
    (cond-> state
      offer (assoc-in [:ui :dialogs :recovery-offer] (assoc offer :open? true)))))

(def first-midi-list-ms
  "How long start! waits for the first MIDI listing (macOS) before it goes on
   without it."
  2000)

(defn- list-midi-first!
  []
  (let [listed (promise)]
    (if (= :macos (:os (app-dirs/platform)))
      (async/submit! (fn [_]) {:task :first-midi-list
                               :on :fx
                               :work midi/list-device-names
                               :done (fn [_] (deliver listed true) nil)
                               :failed (fn [_] (deliver listed true) nil)
                               :level :warn
                               :message "The first listing of the MIDI inputs failed"})
      (deliver listed true))
    listed))

(defn- await-midi-list!
  [listed]
  (when-not (deref listed first-midi-list-ms false)
    (log/warn "The MIDI inputs weren't listed within" first-midi-list-ms "ms; starting without waiting for them")))

(defn- after-rig-loaded!
  [{:keys [notice recovered?]}]
  (when notice
    (events/dispatch! {:event/type :rig/startup-notice :text notice :level :warning}))
  (when recovered?
    (events/dispatch! {:event/type :rig/retry-write})))

(defn start!
  "Starts the app, after stopping the one that runs: this machine's rig, the show last opened (else the
   default) and its recovery copy's offer, add-ons before the output runtime, the UI with the laser-safety notice, a scan,
   :input/sync and the output's warm-up. macOS tells Java of a MIDI change on the first listing's run loop: the FX thread lists first."
  []
  (stop!)
  (timbre/merge-config!
   {:min-level [["*" :info]]})

  (when (dev-config/dev-mode?)
    (Platform/setImplicitExit false)
    (log/info "Dev mode: Window close will not exit JVM"))

  (let [midi-listed (list-midi-first!)
        rig (load-rig (starter-state) (persistent/default-rig-file))
        settings (load-settings (:state rig) (settings-file/default-path))
        {:keys [reopened? notice] show :state} (startup-show (:state settings) (recent-file/default-path))
        rig (assoc rig
                   :state (startup-offer show)
                   :notice (join-notices (:notice rig) (:notice settings) notice (when-not reopened? (default-show-notice))))
        loaded-addons (load-addons {:dir (addons/addons-dir)})]
    (state/init-state! (:state rig))

    (output-runtime/open! dry-run/cancel!)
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
    (dispatch-registries-published!)
    (events/dispatch! {:event/type :help/laser-safety})
    (await-midi-list! midi-listed))

  (show-clock/start!)

  (events/dispatch! {:event/type :timing/carabiner-auto-connect})

  (events/dispatch! {:event/type :djlink/sync})

  (events/dispatch! {:event/type :input/sync})

  (events/dispatch! {:event/type :timecode/sync})

  (log/info "Starting automatic device discovery...")
  (events/dispatch! {:event/type :projectors/scan-network})

  (input-mapper/start-mapper!)

  (gamepad/start! router/dispatch!
                  #(get-in (state/get-raw-state) [:backend :input :gamepad :enabled?] true))

  (process-priority/real-time-after! (warm-up/start! (state/get-raw-state)))

  (log/info "Laser Show application started, JavaFX" (System/getProperty "javafx.runtime.version"))
  @*app)

(defn- stop-streaming!
  []
  (try
    (output-runtime/drain! 2000)
    (catch Exception e
      (log/warn e "Error stopping streaming engines"))))

(defn- finish-events!
  []
  (try
    (events/flush! 1000)
    (catch Exception e
      (log/warn e "Error finishing the queued events"))))

(defn- release-devices!
  []
  (doseq [[release! failed] [[devices/release! "Error releasing the MIDI inputs and the OSC server"]
                             [link/release! "Error disconnecting from Carabiner"]
                             [djlink/release! "Error disconnecting from the CDJ network"]]]
    (try
      (release! 1000)
      (catch Exception e
        (log/warn e failed)))))

(defn- stop-rig-file!
  []
  (let [done? (try
                (rig-store/flush! rig-store/flush-ms)
                (catch Exception e
                  (log/warn e "Error writing the rig file")
                  false))]
    (when-not done?
      (log/warn "Letting go of the rig file's lock with its last write unfinished"))
    (rig-store/unlock!)))

(defn stop!
  "Stops the app and every service it owns (UI, clock, inputs, warm-up, engines, kill
   latch, add-ons, devices, Link, CDJs, learn, rig file, alarm, live edits),
   retiring the instance before the rig's last write. Writes no state; idempotent."
  []
  (reset! *test-mode false)
  (let [[app] (reset-vals! *app nil)]
    (when-let [{:keys [renderer]} app]
      (fx/unmount-renderer (state/get-context-atom) renderer))
    (show-clock/stop!)
    (input-mapper/stop-mapper!)
    (gamepad/stop!)
    (dry-run/stop!)
    (stop-streaming!)
    (dark-latch/release! (dark-latch/generation))
    (addons/unload-all!)
    (when app
      (finish-events!)
      (release-devices!))
    (events/retire!)
    (learn/retire!)
    (stop-rig-file!)
    (timers/dispose-gesture-alarm!)
    (live-edits/clear!)
    (events/set-exit-fn! nil)
    (events/set-dispatch-fn! nil)
    (state/guard-writes! nil)
    (when (dev-config/dev-mode?)
      (Platform/setImplicitExit false))
    nil))

(defn- exit-jvm!
  [code]
  (System/exit code))

(defn- exit!
  []
  (recovery-store/discard! recovery-store/flush-ms)
  (stop!)
  (when-not (dev-config/dev-mode?)
    (Platform/exit)
    (exit-jvm! 0)))

(defn start-test!
  "Mounts the UI with no hardware, network or show clock, writes off the event
   thread throwing; a rig (and its recovery copy's offer), settings or add-ons
   only when state names [:rig-file :path], [:settings-file :path] or opts :addons-dir. nil state: the default show."
  ([]
   (start-test! (starter-state)))
  ([initial-state]
   (start-test! initial-state {}))
  ([initial-state {:keys [addons-dir addons-platform]}]
   (stop!)
   (let [initial-state (or initial-state (starter-state))
         settings-path (get-in initial-state [:settings-file :path])
         initial-state (if settings-path (:state (load-settings initial-state settings-path)) initial-state)
         path (get-in initial-state [:rig-file :path])
         rig (if path (update (load-rig initial-state path) :state startup-offer) {:state initial-state})
         loaded-addons (if addons-dir
                         (load-addons {:dir addons-dir :platform addons-platform :classpath-loader nil})
                         {:addons [] :dir (.getAbsolutePath (addons/addons-dir))})]
     (state/init-state! (:state rig))
     (show-time/reset-runtime!)
     (output-runtime/open! dry-run/cancel!)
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

(defn running?
  "Is an app mounted now, by start! or start-test!?"
  []
  (some? @*app))

(defn test-mode?
  "Is the app running now one start-test! mounted? True from its end until
   start! or stop! begins; a flag of this namespace."
  []
  @*test-mode)

(defn- start-line
  [log-path]
  (str "Laser Show " (build-info/version)
       " · " (System/getProperty "os.name") " " (System/getProperty "os.version") " " (System/getProperty "os.arch")
       " · Java " (System/getProperty "java.version") " (" (System/getProperty "java.vendor") ")"
       " · log " log-path))

(defn- start-failure-text
  [throwable log-dir]
  (str (u/error-text throwable) "\n\nThe log is in " log-dir " (" (:file-name log-file/standard) ")."))

(defn- stack-trace
  [^Throwable throwable]
  (let [out (StringWriter.)]
    (.printStackTrace throwable (PrintWriter. out))
    (str out)))

(defn- start-failure-alert!
  [text detail shown]
  (try
    (doto (Alert. Alert$AlertType/ERROR)
      (.setTitle "Laser Show")
      (.setHeaderText "Laser Show couldn't start")
      (.setContentText text)
      (-> .getDialogPane (.setExpandableContent (doto (TextArea. ^String detail) (.setEditable false))))
      (.showAndWait))
    (deliver shown true)
    (catch Throwable t
      (log/error t "Couldn't show the start-up error")
      (deliver shown false))))

(defn- on-fx-thread!
  [f failed]
  (try
    (Platform/startup f)
    (catch IllegalStateException _
      (async/submit! (fn [_]) {:task :start-failure :on :fx :work f :failed failed
                               :level :error :message "Couldn't show the start-up error"}))))

(defn- show-start-failure!
  [text detail]
  (let [shown (promise)]
    (try
      (on-fx-thread! #(start-failure-alert! text detail shown) (fn [_] (deliver shown false) nil))
      (catch Throwable t
        (log/error t "Couldn't show the start-up error")
        (deliver shown false)))
    (when-not @shown
      (binding [*out* *err*] (println text)))))

(defn- stop-after-failed-start!
  []
  (try
    (stop!)
    (catch Throwable t
      (log/error t "Couldn't stop after the failed start"))))

(defn -main
  "start!, logging to the log file (uncaught exceptions too), after the version, OS and Java
   and process-priority/raise!. When start! throws: logs it, stop!, shows why and where the
   log is, then exits the JVM with 1."
  [& _args]
  (let [log-dir (app-dirs/logs-dir)
        log-path (log-file/attach! (assoc log-file/standard :dir log-dir))]
    (log-file/route-timbre!)
    (log-file/log-uncaught!)
    (log/info (start-line log-path))
    (process-priority/raise!)
    (try
      (start!)
      (catch Throwable t
        (log/error t "Laser Show couldn't start")
        (Platform/setImplicitExit false)
        (stop-after-failed-start!)
        (show-start-failure! (start-failure-text t log-dir) (stack-trace t))
        (exit-jvm! 1)))))
