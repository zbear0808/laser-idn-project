(ns laser-show.events.handlers.menu
  "Menu commands: File (New, Open, Open Recent, Open Example, Save, Save As, Exit,
   :project/mark-clean), Edit (Undo, Redo, Copy, Paste, Clear), View (Preview,
   Fullscreen) and Help (docs, About, logging and debug)."
  (:require [clojure.string :as str]
            [clojure.tools.logging :as log]
            [laser-show.animation.effects :as effects]
            [laser-show.animation.keyframes :as kf]
            [laser-show.common.app-dirs :as app-dirs]
            [laser-show.common.util :as u]
            [laser-show.dev-config :as dev-config]
            [laser-show.routing.zone-effects :as ze]
            [laser-show.state.examples :as examples]
            [laser-show.state.persistent :as persistent]
            [laser-show.state.grid :as grid-layout]
            [laser-show.state.rig-file :as rig-file]
            [laser-show.events.helpers :as h]
            [laser-show.common.timing :as timing]
            [laser-show.common.notice :as notice]
            [laser-show.events.handlers.grid :as grid]
            [laser-show.events.handlers.effects :as effects-handlers]
            [laser-show.events.handlers.history :as history-handlers]
            [laser-show.events.handlers.rig-autosave :as rig-autosave]
            [laser-show.events.handlers.settings-autosave :as settings-autosave]))

(def ^:private confirm-path [:ui :dialogs :unsaved-confirm])

(defn- guard-needed?
  [state {:keys [force?]}]
  (and (not force?)
       (boolean (get-in state [:project :dirty?]))))

(defn- rig-guard-needed?
  [state {:keys [rig-force?]}]
  (and (not rig-force?)
       (= :write-failed (get-in state [:rig-file :status]))))

(defn- rig-wait-needed?
  [state {:keys [rig-force? rig-waited?]}]
  (and (not rig-force?)
       (not rig-waited?)
       (rig-autosave/writable? state)
       (< (get-in state [:rig-file :written]) (get-in state [:rig-file :requested]))))

(defn- parked-request
  [event]
  (select-keys event [:event/type :file-path :example]))

(defn- ask-first
  [state event]
  (if (get-in state (conj confirm-path :open?))
    {:state state}
    {:state (update-in state confirm-path assoc
                       :open? true
                       :pending (parked-request event))}))

(defn- ask-again
  ([state event] (ask-again state event ask-first))
  ([state event ask]
   (let [{:keys [open? pending queued]} (get-in state confirm-path)
         parked (parked-request event)]
     (cond
       (not open?) (ask state event)
       (or (= parked (parked-request pending)) (some #(= parked (parked-request %)) queued)) {:state state}
       :else (let [waiting (cond-> (assoc parked :authorized {:document-id (h/document-id state) :dirty? false})
                             (= :file/exit (:event/type parked)) (-> (assoc :queued? true) (h/for-document state)))]
               (log/info "Asking about" parked "once the question open now is answered")
               {:state (update-in state (conj confirm-path :queued) (fnil conj []) waiting)})))))

(defn- stale-exit?
  [state {:keys [queued?] :as event}]
  (and queued? (not (h/same-document? state event))))

(defn- then-queued
  [effects state]
  (if-let [queued (seq (get-in state (conj confirm-path :queued)))]
    (let [{answer :dispatch} effects]
      (-> effects
          (dissoc :dispatch)
          (assoc :dispatch-n (into (if answer [answer] []) queued))))
    effects))

(defn- discard-authorization
  [state]
  {:document-id (h/document-id state)
   :dirty? (boolean (get-in state [:project :dirty?]))})

(defn- may-discard?
  [state {:keys [document-id dirty?]}]
  (or (not (get-in state [:project :dirty?]))
      (and dirty? (= document-id (h/document-id state)))))

(defn- ask-about-the-rig
  [state {:keys [authorized]}]
  (if (get-in state (conj confirm-path :open?))
    {:state state}
    {:state (update-in state confirm-path assoc
                       :open? true
                       :reason :rig
                       :error (get-in state [:rig-file :error])
                       :pending {:event/type :file/exit :force? true :rig-force? true
                                 :authorized (or authorized (discard-authorization state))})}))

(defn- close-confirm [state]
  (update-in state confirm-path #(-> % (assoc :open? false :pending nil) (dissoc :reason :error :queued))))

(defn- recording-waits?
  [state]
  (some? (get-in state [:recording :session])))

(defn- wait-for-recording [state]
  (notice/show-notice state "Stop recording first: the take isn't written yet." :warning))

(defn new-project
  "File > New's effects once nothing waits or asks: state on the default
   show from contents (nil: an empty show and a notice). This machine's
   settings and devices stay as they are."
  [state contents]
  (let [fresh (persistent/default-show-state state contents)]
    (if contents
      {:state fresh}
      (notice/show-notice fresh persistent/default-show-unreadable-text :error))))

(defn- handle-file-new-project
  [{:keys [state] :as event}]
  (cond
    (recording-waits? state) (wait-for-recording state)
    (guard-needed? state event) (ask-first state event)
    :else
    (do
      (log/info "File > New Project")
      (new-project state @persistent/default-show))))

(defn- handle-file-open-example
  [{:keys [state example] :as event}]
  (cond
    (nil? (examples/example example)) (do (log/error "No example" example) {})
    (recording-waits? state) (wait-for-recording state)
    (guard-needed? state event) (ask-first state event)
    :else
    (do
      (log/info "File > Open Example" example)
      {:example/load {:example example
                      :on-loaded {:event/type :file/example-loaded}
                      :on-failed {:event/type :file/example-load-failed}}})))

(defn- handle-file-example-loaded
  [{:keys [state contents]}]
  (if (recording-waits? state)
    (wait-for-recording state)
    (new-project state contents)))

(defn- handle-file-example-load-failed
  [{:keys [state example]}]
  (log/error "Could not read the example" example)
  (notice/show-notice state (str "Could not open the example " (:name (examples/example example))) :error))

(defn- handle-file-open
  [{:keys [state] :as event}]
  (cond
    (recording-waits? state) (wait-for-recording state)
    (guard-needed? state event) (ask-first state event)
    :else
    (do
      (log/info "File > Open")
      {:state state
       :fx/show-file-chooser {:title "Open Project"
                              :initial-directory persistent/default-projects-dir
                              :extension-filters [{:description "Laser Show Projects"
                                                  :extensions ["*.zip"]}]
                              :on-result {:event/type :file/open-result
                                          :authorized (discard-authorization state)}}})))

(defn- handle-file-open-result
  [{:keys [file-path authorized]}]
  (if file-path
    (do
      (log/info "Opening project:" file-path)
      {:project/load {:file-path file-path
                      :on-loaded (cond-> {:event/type :file/project-loaded}
                                   authorized (assoc :authorized authorized))
                      :on-failed {:event/type :file/project-load-failed}}})
    {}))

(defn- handle-file-open-recent
  [{:keys [state file-path] :as event}]
  (cond
    (recording-waits? state) (wait-for-recording state)
    (guard-needed? state event) (ask-first state event)
    :else (do (log/info "File > Open Recent")
              (handle-file-open-result {:file-path file-path}))))

(defn- handle-file-recent-refresh
  [{:keys [state]}]
  (if-let [path (get-in state [:recent :path])]
    {:recent/read {:path path :on-result {:event/type :file/recent-loaded}}}
    {}))

(defn- handle-file-recent-loaded
  [{:keys [state shows]}]
  {:state (assoc-in state [:recent :shows] shows)})

(defn- file-name
  [file-path]
  (or (some-> file-path java.io.File. .getName) "the project"))

(defn prepare-open
  "The state File > Open of contents from file-path gives
   (apply-loaded-project), the show's rig copy kept in [:ui :dialogs :rig-report]
   for the set-up question or the report. Throws when contents can't open."
  [state contents file-path]
  (let [loaded (persistent/apply-loaded-project state contents file-path)
        hardware (get contents (:hardware persistent/zip-filenames))
        chains (kf/filled (get-in contents [(:content persistent/zip-filenames) :chains :projector-effects]))
        set-up? (boolean (and (not (rig-file/set-up? loaded)) (rig-file/set-up-question loaded hardware)))
        warnings? (and (not set-up?) (pos? (rig-file/warning-count (rig-file/match-report loaded hardware chains))))]
    (assoc-in loaded [:ui :dialogs :rig-report]
              {:open? (or set-up? warnings?)
               :mode (if set-up? :set-up :report)
               :file (file-name file-path)
               :hardware hardware
               :chains chains
               :pins (rig-file/pin-map state hardware)})))

(defn unknown-effects-text
  "Open's notice naming the effects state's show (its cues, effects grid and
   shows, not the rig's calibration) uses that this build doesn't have; nil
   for none."
  [state]
  (when-let [ids (seq (sort (map pr-str (effects/unknown-effect-ids (select-keys (:chains state) [:cue-chains :effect-chains :shows])))))]
    (str "This show uses effects this version doesn't have: " (str/join ", " ids)
         ". Cues with them stay dark; a zone pattern this version doesn't have is left out of its cue.")))

(defn- handle-file-project-loaded
  [{:keys [state file-path contents authorized]}]
  (cond
    (recording-waits? state) (wait-for-recording state)

    (and authorized (not (may-discard? state authorized)))
    (do (log/info "The show changed while" (file-name file-path) "was being chosen: asking before opening it")
        (ask-again state {:event/type :file/open-result :file-path file-path}))

    :else
    (let [{:keys [opened reason]} (try
                                    {:opened (prepare-open state contents file-path)}
                                    (catch Exception e
                                      (log/error "Project can't be opened:" file-path "-" (ex-message e))
                                      {:reason (u/error-text e)}))]
      (if opened
        (do (log/info "Project loaded:" file-path)
            (h/remember-recent (if-let [text (unknown-effects-text opened)]
                                 (notice/show-notice opened text :warning)
                                 {:state opened})
                               state file-path))
        {:dispatch {:event/type :file/project-load-failed :file-path file-path :reason reason}}))))

(defn- with-reason
  [text reason]
  (str text (when (string? reason) (str ": " reason))))

(defn- handle-file-project-load-failed
  [{:keys [file-path reason state]}]
  (log/error "Failed to open project:" file-path)
  (notice/show-notice state (with-reason (str "Could not open " (file-name file-path)) reason) :error))

(defn- save-to
  [{:keys [state then]} file-path]
  (log/info "Saving project to:" file-path)
  (let [{:keys [files reason]} (try
                                 (let [files (persistent/project-files state)]
                                   (prepare-open state files file-path)
                                   {:files files})
                                 (catch Exception e
                                   (log/error "Not saving" file-path "- this build couldn't open it again:" (ex-message e))
                                   {:reason (str "this build couldn't open it again: " (u/error-text e))}))]
    (if files
      {:state state
       :project/save (cond-> {:file-path file-path
                              :files files
                              :on-failed {:event/type :file/save-failed}}
                       then (assoc :on-saved then))}
      {:state state
       :dispatch {:event/type :file/save-failed :file-path file-path :reason reason}})))

(defn- handle-file-save-failed
  [{:keys [state file-path reason]}]
  (log/error "Failed to save project:" file-path)
  (notice/show-notice state (with-reason (str "Could not save " (file-name file-path)) reason) :error))

(defn- handle-project-mark-clean
  [{:keys [state file-path then] :as event}]
  (cond-> (h/remember-recent {:state (persistent/mark-saved state file-path (timing/current-time-ms event))}
                             state file-path)
    then (assoc :dispatch then)))

(defn- handle-file-save-as
  [{:keys [state then]}]
  (log/info "File > Save As")
  (let [current-file (get-in state [:project :current-file])
        initial-dir (if current-file
                      (.getParent (java.io.File. current-file))
                      persistent/default-projects-dir)]
    {:state state
     :fx/show-file-chooser {:title "Save Project As"
                            :initial-directory initial-dir
                            :initial-file-name (or (when current-file
                                                    (.getName (java.io.File. current-file)))
                                                  (persistent/get-default-project-filename))
                            :extension-filters [{:description "Laser Show Projects"
                                                :extensions ["*.zip"]}]
                            :mode :save
                            :on-result (h/for-document (cond-> {:event/type :file/save-as-result}
                                                         then (assoc :then then))
                                                       state)}}))

(defn- handle-file-save
  [{:keys [state] :as event}]
  (if-let [current-file (get-in state [:project :current-file])]
    (save-to event current-file)
    (handle-file-save-as event)))

(defn- handle-file-save-as-result
  [{:keys [state file-path] :as event}]
  (cond
    (not file-path) {:state state}
    (not (h/same-document? state event)) (do (log/info "Not saving" file-path "- the show it was chosen for is no longer open")
                                             {})
    :else (save-to event file-path)))

(defn- wait-for-the-rig
  [state {:keys [authorized]}]
  {:rig/flush {:then {:event/type :file/exit
                      :force? true
                      :rig-waited? true
                      :authorized (or authorized (discard-authorization state))}}})

(defn- handle-file-exit
  [{:keys [state authorized] :as event}]
  (log/debug "File > Exit")
  (cond
    (recording-waits? state) (wait-for-recording state)
    (stale-exit? state event) (do (log/info "Not closing: the show this Exit waited for is no longer open")
                                  {})
    (and authorized (not (may-discard? state authorized))) (ask-again state {:event/type :file/exit})
    (guard-needed? state event) (ask-first state event)
    (rig-guard-needed? state event) (if authorized
                                      (ask-again state event ask-about-the-rig)
                                      (ask-about-the-rig state event))
    (rig-wait-needed? state event) (wait-for-the-rig state event)
    :else (if-let [request (settings-autosave/write-request state)]
            (array-map :settings/write request :system/exit true)
            {:system/exit true})))

(defn- pending-action [state]
  (get-in state (conj confirm-path :pending)))

(defn- handle-file-confirm-cancel
  [{:keys [state]}]
  (then-queued {:state (close-confirm state)} state))

(defn- handle-file-confirm-discard
  [{:keys [state]}]
  (let [pending (pending-action state)]
    (then-queued (cond-> {:state (close-confirm state)}
                   pending (assoc :dispatch (assoc pending :force? true)))
                 state)))

(defn- handle-file-confirm-save
  [{:keys [state] :as event}]
  (let [pending (pending-action state)
        closed (close-confirm state)]
    (then-queued (if pending
                   (handle-file-save (assoc event
                                            :state closed
                                            :then (assoc pending :force? true)))
                   {:state closed})
                 state)))

(defn- handle-file-confirm-retry
  [{:keys [state]}]
  (let [pending (pending-action state)]
    (then-queued (cond-> {:state (close-confirm state)}
                   pending (assoc :dispatch {:event/type :rig/retry-write :then (assoc pending :force? true)}))
                 state)))

(defn- handle-edit-undo
  [event]
  (log/debug "Edit > Undo")
  (history-handlers/handle-undo event))

(defn- handle-edit-redo
  [event]
  (log/debug "Edit > Redo")
  (history-handlers/handle-redo event))

(def ^:private edit-cell-commands
  {:edit/copy {:label "Copy" :grid :grid/copy-cell :effects :effects/copy-cell :playing-cue? true}
   :edit/paste {:label "Paste" :grid :grid/paste-cell :effects :effects/paste-cell :playing-cue? false}
   :edit/clear-cell {:label "Clear Cell" :grid :grid/clear-cell :effects :effects/clear-cell :playing-cue? false}})

(defn- edit-target
  [state {:keys [playing-cue?]}]
  (let [tab (get-in state [:ui :active-tab])
        cell (case tab
               :grid (or (get-in state [:grid :selected-cell])
                         (when playing-cue?
                           (some #(grid-layout/slot-of state %) (keys (get-in state [:playback :active-cues])))))
               :effects (get-in state [:effects :selected-cell])
               nil)]
    (when cell
      (into [tab] cell))))

(defn- handle-edit-cell
  [{:keys [event/type state time]}]
  (let [{:keys [label] :as command} (edit-cell-commands type)]
    (if-let [[tab col row] (edit-target state command)]
      (let [cell-event {:event/type (get command tab) :col col :row row :state state :time time}]
        (log/debug "Edit >" label ": delegating to" tab "handler" {:col col :row row})
        (case tab
          :grid (grid/handle cell-event)
          :effects (effects-handlers/handle cell-event)))
      (do
        (log/debug "Edit >" label ": No cell selected")
        {:state state}))))

(defn- handle-view-toggle-preview
  [{:keys [state]}]
  (log/debug "View > Show Preview")
  {:state (update-in state [:ui :preview-visible?] (fnil not true))})

(defn- handle-view-fullscreen
  [{:keys [state]}]
  (log/debug "View > Fullscreen")
  (let [on? (not (true? (get-in state [:ui :fullscreen?])))]
    {:state (assoc-in state [:ui :fullscreen?] on?)
     :window/set-fullscreen on?}))

(defn- handle-view-fullscreen-changed
  [{:keys [state fullscreen?]}]
  {:state (assoc-in state [:ui :fullscreen?] (boolean fullscreen?))})

(def ^:private documentation-url
  "https://github.com/zbear0808/laser-idn-project#a-tour-of-the-app")

(defn- handle-help-documentation
  [_event]
  (log/debug "Help > Documentation")
  {:system/open-url documentation-url})

(defn- handle-help-open-log-folder
  [_event]
  {:system/open-folder {:path (app-dirs/logs-dir)
                        :on-failed {:event/type :help/open-log-folder-failed}}})

(defn- handle-help-open-log-folder-failed
  [{:keys [path state]}]
  (notice/show-notice state (str "Couldn't open the log folder. It is at " path) :info))

(defn- handle-help-about
  [{:keys [state]}]
  (log/debug "Help > About")
  {:state (assoc-in state [:ui :dialogs :about :open?] true)})

(defn- handle-help-laser-safety
  [{:keys [state]}]
  {:state (assoc-in state [:ui :dialogs :hazard :open?] true)})

(defn- handle-help-toggle-idn-stream-logging
  [{:keys [state]}]
  (let [current (dev-config/idn-stream-logging?)
        new-value (not current)]
    (dev-config/set-idn-stream-logging! new-value)
    (log/info "IDN Stream Logging:" (if new-value "enabled" "disabled"))
    {:state (assoc-in state [:debug :idn-stream-logging?] new-value)}))

(defn- handle-help-toggle-zone-routing-debug
  [{:keys [state]}]
  (let [current (get-in state [:debug :zone-routing-debug?] false)
        new-value (not current)]
    (if new-value
      (ze/enable-routing-debug!)
      (ze/disable-routing-debug!))
    (log/info "Zone Routing Debug:" (if new-value "enabled" "disabled"))
    {:state (assoc-in state [:debug :zone-routing-debug?] new-value)}))

(defn- handle-help-reload-styles
  [_event]
  (log/info "Help > Reload Styles")
  {:dev/reload :styles})

(defn- handle-help-reload-app
  [_event]
  (log/info "Help > Reload App Code")
  {:dev/reload :app})

(defn- handle-help-save-state-debug
  [_event]
  (log/info "Help > Save State Debug")
  {:debug/save-state {:dir (app-dirs/app-file "debug-output")
                      :on-result {:event/type :help/state-debug-saved}}})

(defn- handle-help-state-debug-saved
  [{:keys [state path error]}]
  (if path
    (notice/show-notice state (str "State saved to " path) :info)
    (notice/show-notice state (str "Could not save the state: " error) :error)))

(defn handle
  "Dispatch menu events to their handlers.
   
   Accepts events with :event/type in the :file/*, :project/*, :edit/*, :view/*, or :help/* namespace."
  [{:keys [event/type] :as event}]
  (case type
    :file/new-project (handle-file-new-project event)
    :file/open (handle-file-open event)
    :file/open-result (handle-file-open-result event)
    :file/open-recent (handle-file-open-recent event)
    :file/open-example (handle-file-open-example event)
    :file/example-loaded (handle-file-example-loaded event)
    :file/example-load-failed (handle-file-example-load-failed event)
    :file/recent-refresh (handle-file-recent-refresh event)
    :file/recent-loaded (handle-file-recent-loaded event)
    :file/project-loaded (handle-file-project-loaded event)
    :file/project-load-failed (handle-file-project-load-failed event)
    :file/save (handle-file-save event)
    :file/save-as (handle-file-save-as event)
    :file/save-as-result (handle-file-save-as-result event)
    :file/save-failed (handle-file-save-failed event)
    :file/exit (handle-file-exit event)
    :file/confirm-save (handle-file-confirm-save event)
    :file/confirm-retry (handle-file-confirm-retry event)
    :file/confirm-discard (handle-file-confirm-discard event)
    :file/confirm-cancel (handle-file-confirm-cancel event)

    :project/mark-clean (handle-project-mark-clean event)
    
    :edit/undo (handle-edit-undo event)
    :edit/redo (handle-edit-redo event)
    (:edit/copy :edit/paste :edit/clear-cell) (handle-edit-cell event)
    
    :view/toggle-preview (handle-view-toggle-preview event)
    :view/fullscreen (handle-view-fullscreen event)
    :view/fullscreen-changed (handle-view-fullscreen-changed event)
    
    :help/documentation (handle-help-documentation event)
    :help/open-log-folder (handle-help-open-log-folder event)
    :help/open-log-folder-failed (handle-help-open-log-folder-failed event)
    :help/about (handle-help-about event)
    :help/laser-safety (handle-help-laser-safety event)
    :help/toggle-idn-stream-logging (handle-help-toggle-idn-stream-logging event)
    :help/toggle-zone-routing-debug (handle-help-toggle-zone-routing-debug event)
    :help/reload-styles (handle-help-reload-styles event)
    :help/reload-app (handle-help-reload-app event)
    :help/save-state-debug (handle-help-save-state-debug event)
    :help/state-debug-saved (handle-help-state-debug-saved event)
    
    {}))
