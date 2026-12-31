(ns laser-show.events.core
  "The event pipeline: handle-event-pipeline and ordered-pipeline, the
   co-effects and effects maps app/create-app gives cljfx, instance-handler for
   one app instance, dispatch!, and flush! and write-state! for tests and the
   REPL, all on the one event thread (event-executor)."
  (:require [cljfx.api :as fx]
            [clojure.java.io :as io]
            [clojure.tools.logging :as log]
            [laser-show.idn.hello :as hello]
            [laser-show.output.discovery :as discovery]
            [laser-show.output.lead-advice :as lead-advice]
            [laser-show.output.networks :as networks]
            [laser-show.state.core :as state]
            [laser-show.state.clipboard :as clipboard]
            [laser-show.events.handlers :as handlers]
            [laser-show.events.handlers.chain.helpers :as chain-helpers]
            [laser-show.events.handlers.history :as history-handlers]
            [laser-show.events.handlers.input :as input-handlers]
            [laser-show.events.handlers.recovery :as recovery-handlers]
            [laser-show.events.handlers.rig-autosave :as rig-autosave]
            [laser-show.events.handlers.settings-autosave :as settings-autosave]
            [laser-show.events.handlers.timeline :as timeline-handlers]
            [laser-show.events.handlers.timing :as timing-handlers]
            [laser-show.events.handlers.recording :as recording-handlers]
            [laser-show.events.effects.async :as async]
            [laser-show.events.effects.files :as file-effects]
            [laser-show.events.effects.timers :as timers]
            [laser-show.common.notice :as notice]
            [laser-show.events.safety-guard :as guard]
            [laser-show.events.cell-editors :as cell-editors]
            [laser-show.events.latching :as latching]
            [laser-show.events.show-lock :as show-lock]
            [laser-show.backend.dark-latch :as dark-latch]
            [laser-show.backend.output-errors :as output-errors]
            [laser-show.backend.output-runtime :as output-runtime]
            [laser-show.events.handlers.output-sync :as output-sync]
            [laser-show.common.app-dirs :as app-dirs]
            [laser-show.common.util :as u]
            [laser-show.common.worker :as worker]
            [laser-show.input.devices :as devices]
            [laser-show.input.djlink :as djlink]
            [laser-show.input.learn :as learn]
            [laser-show.input.link :as link]
            [laser-show.services.buffer-calibration :as calibration]
            [laser-show.services.dry-run :as dry-run]
            [laser-show.animation.show-time :as show-time]
            [laser-show.timeline.recording-capture :as recording-capture])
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

(def ^:private not-written
  "state not written: init-state! has made another context since")

(defn- effect-state
  [new-state _dispatch]
  (if-let [instance (current-instance)]
    (when-not (state/swap-state-in-epoch! (:epoch instance) (constantly new-state))
      (log/info "App instance" (:id instance) not-written))
    (state/reset-state-vals! new-state)))

(defn- swap-app-state!
  [f & args]
  (if-let [instance (current-instance)]
    (when-not (apply state/swap-state-in-epoch! (:epoch instance) f args)
      (log/info "App instance" (:id instance) not-written))
    (apply state/swap-state! f args)))

(defn- effect-dispatch
  [event dispatch]
  (event-handler event dispatch))

(defn- effect-dispatch-n
  [events dispatch]
  (run! #(event-handler % dispatch) events))

(defn- failure-text
  [type]
  (if (keyword? type)
    (str "Something went wrong with " (history-handlers/format-event-description type) ". Help › Open Log Folder has the details")
    "Something went wrong. Help › Open Log Folder has the details"))

(defn- strict-events?
  []
  (Boolean/getBoolean "laser-show.strict-events"))

(defn- failure-notice
  [state type]
  (let [text (failure-text type)]
    (if (or (not (map? state)) (= text (get-in state [:ui :notice :text])))
      {}
      (notice/show-notice state text :error))))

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
                                     (tagged (assoc result
                                                    :os (:os (app-dirs/platform))
                                                    :event/type (if (contains? result :error)
                                                                  :projectors/scan-failed
                                                                  :projectors/scan-complete))))
                             :failed (fn [t] (tagged {:event/type :projectors/scan-failed :error (u/error-text t)
                                                      :os (:os (app-dirs/platform))}))
                             :level :error
                             :message "Device scan failed"})))

(def ^:const CHECK_TIMEOUT_MS
  "How long an address check awaits each IDN-Hello answer (hello/check-unit)."
  1000)

(defn- effect-projectors-check
  [checks dispatch]
  (doseq [{:keys [projector-id check-id host port]} checks]
    (let [result (fn [reach] {:event/type :projectors/check-result :projector-id projector-id :check-id check-id
                              :reach reach :os (:os (app-dirs/platform)) :networks (networks/interfaces)})]
      (async/submit! dispatch {:task :projectors/check
                               :on :pool
                               :work #(hello/check-unit host port CHECK_TIMEOUT_MS)
                               :done result
                               :failed (fn [t] (result {:state :failed :error (u/error-text t) :class (.getName (class t))}))
                               :level :warn
                               :message "Address check failed"}))))

(defn- effect-link-connect
  [request dispatch]
  (when-not (link/connect! request dispatch)
    (dispatch {:event/type :timing/carabiner-connected :connected? false})))

(defn- effect-show-clock-read
  [{:keys [on-read] :as request} dispatch]
  (when on-read
    (event-handler (assoc on-read :clock (cond
                                           (contains? request :chase-cell)
                                           {:chase-id (show-time/chase-id (:chase-cell request))}
                                           (:capture? request)
                                           (assoc (recording-capture/capture-clock @show-time/!runtime)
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

(defn- effect-lead-test-run
  [{:keys [run-id]} dispatch]
  (let [result (calibration/start! (state/get-raw-state) lead-advice/standard-times
                                   #(dispatch (assoc % :event/type :lead-test/progress :run-id run-id)))]
    (async/submit! dispatch {:task :lead-test/run
                             :on :pool
                             :work #(deref result)
                             :done #(hash-map :event/type :lead-test/done :run-id run-id :result %)
                             :failed nil
                             :level :warn
                             :message "Lost the buffer test's result"})))

(defn- effect-lead-test-cancel
  [_ _dispatch]
  (dry-run/cancel!))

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
   :os #(:os (app-dirs/platform))})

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
  [kind dispatch]
  (try
    (let [result ((requiring-resolve (dev-reload-fns kind)))]
      (when (= :app kind)
        (dispatch {:event/type :dev/reload-finished :result result}))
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

(defn- effect-output-sync
  [{:keys [projectors]} dispatch]
  (output-runtime/submit-sync! projectors dispatch))

(defn- effect-output-write-status
  [status _dispatch]
  (swap-app-state! assoc-in output-runtime/status-path status))

(defn- effect-output-stop
  [_ dispatch]
  (output-runtime/submit-stop! dispatch))

(defn- effect-release-dark-latch
  [{:keys [gen]} _dispatch]
  (dark-latch/release! gen))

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

(defn- with-fresh-learn-id
  [handler]
  (fn [event]
    (handler (cond-> event
               (contains? learn-starts (:event/type event)) (assoc :fresh-learn-id (random-uuid))))))

(def inner-pipeline
  "handlers/handle-event under E-STOP's guard (timing/wrap-dark), inside the show lock,
   an effect edit's target, the other effects it is for and the timeline invariants; no
   history, dirty flag, sync or effect. The live edits run a drag through it."
  (-> handlers/handle-event
      timing-handlers/wrap-dark
      show-lock/wrap-show-lock
      chain-helpers/wrap-effect-instance-target
      chain-helpers/wrap-shared-effect
      timeline-handlers/wrap-normalize-timelines))

(def handle-event-pipeline
  "inner-pipeline, then outward: a gone cell's editor, wrap-capture (after normalizing, which can drop a chase
   marker; inside history, which never sees [:recording]), history, dirty, safety versions, output sync, rig
   autosave, recovery copy, settings autosave, learn lifetime, learn id, :fx/event, BLACKOUT's latch gen."
  (-> inner-pipeline
      cell-editors/wrap-close-gone
      recording-handlers/wrap-capture
      history-handlers/wrap-history
      history-handlers/wrap-dirty
      guard/wrap-safety-versions
      output-sync/wrap-output-sync
      rig-autosave/wrap-rig-autosave
      recovery-handlers/wrap-recovery
      settings-autosave/wrap-settings-autosave
      input-handlers/wrap-learn-lifetime
      with-fresh-learn-id
      with-fx-event
      latching/wrap-latch-gen))

(def ^:private leading-effects
  [:state :input/sync-learn])

(def ^:private follow-ups
  [:dispatch :dispatch-n])

(def ^:private placed-effects
  (into leading-effects follow-ups))

(defn- in-effect-order
  [handler]
  (fn [event]
    (let [result (handler event)]
      (if (some #(find result %) placed-effects)
        (concat (keep #(find result %) leading-effects)
                (apply dissoc result placed-effects)
                (keep #(find result %) follow-ups))
        result))))

(defn- with-handler-errors
  [handler]
  (let [notice (in-effect-order (fn [{:keys [event/type] :as event}]
                                  (failure-notice (:state event) type)))]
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
  "handle-event-pipeline with :state first and the :dispatch and :dispatch-n follow-ups last (their
   snapshot effects are the newer ones), and a throw said on the status bar (outermost); under strict
   events the throw goes on. event-handler's and a live app's pipeline."
  (with-handler-errors (in-effect-order handle-event-pipeline)))

(def co-effects
  "Co-effects injected into every event:
   - :state - current application state
   - :time - current timestamp"
  {:state co-effect-state
   :time co-effect-time})

(def ^:private uncaught
  #{:state :dev/swap-state :dispatch :dispatch-n})

(defn- continuing
  [effect]
  (fn [value dispatch]
    (effect value dispatch effect-dispatch)))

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
  "Every effect by key, each with its own thread, payload and reply.
   None runs for a retired instance's event (but :dev/deliver). A throw is logged and the
   event's other effects run (guard-all), but :state :dev/swap-state :dispatch :dispatch-n's."
  (guard-all
   {:state effect-state
    :dispatch effect-dispatch
    :dispatch-n effect-dispatch-n
    :dispatch-later timers/effect-dispatch-later
    :history/gesture-alarm timers/effect-gesture-alarm
    :link/connect effect-link-connect
    :show-clock/read effect-show-clock-read
    :input/sync-learn effect-sync-learn
    :input/check-devices (device-request :check)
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
    :lead-test/run effect-lead-test-run
    :lead-test/cancel effect-lead-test-cancel
    :output/release-dark-latch effect-release-dark-latch
    :project/save (continuing file-effects/effect-save-project)
    :project/load (continuing file-effects/effect-load-project)
    :example/load (continuing file-effects/effect-load-example)
    :recent/remember file-effects/effect-remember-recent
    :settings/write (continuing file-effects/effect-settings-write)
    :recent/read file-effects/effect-read-recent
    :debug/save-state file-effects/effect-save-state-debug
    :rig/write file-effects/effect-rig-write
    :rig/flush file-effects/effect-rig-flush
    :recovery/write file-effects/effect-recovery-write
    :recovery/clear file-effects/effect-recovery-clear
    :recovery/set-aside file-effects/effect-recovery-set-aside
    :addons/install file-effects/effect-addons-install
    :fx/show-file-chooser effect-show-file-chooser
    :rekordbox/read file-effects/effect-rekordbox-read
    :ilda/read file-effects/effect-ilda-read
    :ilda/write file-effects/effect-ilda-write
    :midi-file/read file-effects/effect-midi-file-read
    :export/write file-effects/effect-export-write
    :cell-file/read file-effects/effect-cell-file-read
    :cell-file/write file-effects/effect-cell-file-write
    :browser/list file-effects/effect-browser-list
    :browser/read-item file-effects/effect-browser-read-item
    :window/set-fullscreen effect-window-set-fullscreen
    :system/exit effect-system-exit
    :system/open-url effect-system-open-url
    :system/open-folder effect-system-open-folder
    :dev/reload effect-dev-reload
    :dev/deliver effect-dev-deliver
    :dev/swap-state effect-dev-swap-state
    :clipboard/write effect-clipboard-write
    :clipboard/read effect-clipboard-read
    :projectors/scan effect-projectors-scan
    :projectors/check effect-projectors-check}))

(def event-handler
  "The ordered pipeline wrapped with co-effects and effects, run
   synchronously on the calling thread (tests, and dispatch! without an app)."
  (-> ordered-pipeline
      (fx/wrap-co-effects co-effects)
      (fx/wrap-effects effects)))

(defn new-instance!
  "A new app instance, the live one from now on: {:id n :epoch e}, e the
   epoch of the context now, the only one its events write. app/create-app
   makes one after init-state!."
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
  "instance's event handler, cljfx's :event-handler for the app: it puts
   instance on the agent's metadata and runs ordered-pipeline while live;
   once retired an event is dropped (logged), but flush!'s marker."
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
  "Dispatches event: queued on the app's agent, returning at once; with no
   app, run synchronously through event-handler, a throw logged and said (or,
   under strict events, thrown to the caller)."
  [event]
  (if-let [dispatch @*dispatch-fn]
    (dispatch event)
    (do
      (when-not (= :drag (:interaction/type event))
        (log/debug "dispatch! using FALLBACK for event:" (:event/type event)))
      (event-handler event))))

(defn flush!
  "Waits until every event queued before the call is handled: true, or false
   after timeout-ms (2000), or at once on the event or FX thread. Synchronous
   without an app."
  ([] (flush! 2000))
  ([timeout-ms]
   (if (or (on-event-thread?) (Platform/isFxApplicationThread))
     false
     (let [p (promise)]
       (dispatch! {:event/type :dev/flush :promise p})
       (deref p timeout-ms false)))))

(defn write-state!
  "(apply state/swap-state! f args) as the next event, then flush!: tests'
   and the REPL's write. No undo step, dirty flag, sync or rig write. Throws
   ex-info when it wasn't handled within flush!'s timeout."
  [f & args]
  (dispatch! {:event/type :dev/write-state :f f :args args})
  (when-not (flush!)
    (throw (ex-info "events/write-state!: the write was queued, but not handled within 2000 ms (or this thread is the event or FX thread)"
                    {:thread (.getName (Thread/currentThread))})))
  nil)
