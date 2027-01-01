(ns laser-show.state.domains
  "Every app state domain, declared with register-domain!, which takes its
   initial map; (build-initial-state) is the whole state. The single source
   of app state; writes come from event handlers."
  (:require [laser-show.animation.cue-timing :as cue-timing]
            [laser-show.animation.ilda :as ilda]
            [laser-show.state.core :refer [register-domain! build-initial-state-from-domains]]
            [laser-show.timeline.editor-defaults :as editor-defaults]
            [laser-show.timeline.timecode :as tc]
            [laser-show.triggers.tap-tempo :as tap]))

(def default-bpm cue-timing/default-bpm)
(def default-osc-port 9000)
(def default-window-width 1200)
(def default-window-height 800)

(def new-zone-group
  "A new zone group's description and colour, until its editor gives others."
  {:description "" :color "#808080"})

(register-domain! :timing
  "Timing and BPM management for animation synchronization."
  {:on-open :by-field}
  {:bpm {:on-open :document
         :default default-bpm
         :doc "Beats per minute"}
   :tap {:on-open :keep
         :default (tap/make)
         :doc "Tap tempo (laser-show.triggers.tap-tempo): the last 5 taps of the series (ms), the tempo they give and the last tap's time. Session only: not saved, and the BPM it sets is [:timing :bpm]"}})

(register-domain! :playback
  "Playback: :active-cues {key intent}, a key a cue [:cue id] or a
   show [:show id]; :requests for the show clock. Where each cue is never
   reaches app state: views draw it from show-time/latest."
  {:on-open :reset}
  {:playing? {:default false
              :doc "The transport: whether the cues in play are drawn, not whether there are any. Play sets it, with no cue in play too; Stop clears it and keeps the cues' intents, held until Play; starting a cue sets it and lets the held intents go, so the start plays alone, unless BLACKOUT is on, when they play with it (cue-timing/activate-cue), and timecode taking a cell over while nothing held it closed sets it too (handlers/timing.clj install-chase); while E-STOP is on ([:vibe-runtime :estop?]) it stays false: Play is refused, a start joins the held intents, and the pipeline closes any other opener (timing/wrap-dark); removing the last intent clears it, removing another leaves it as it is (cue-timing/deactivate-cue)"}
   :stopped? {:default false
              :doc "Stop, BLACKOUT or E-STOP was pressed and nothing has played since: timing/wrap-dark clears it once a result plays. :playing? alone can't say so, since the last cue ending clears that too. While it is on, a bed that nobody pressed for (auto-advance's, an edit's) joins the held cues, dark (extractors/stopped?, vibes.engine)"}
   :active-cues {:default {}
                 :doc "Map of key -> intent, a key a cue [:cue id] (state.grid/cue-key) or a
                       show [:show id] (timeline.shows/play-key), with no position:
                       {:run uuid :timeline? bool :start-beat double
                        :paused? bool :seek {:id uuid :beat double :restart? bool}
                        :decay-beats double :hold? bool}
                       or {:chasing? true :timeline? true :chase-id k} for a
                       timeline following MIDI timecode, k the show clock's
                       episode it was installed for (show-time :chase-id).
                       The show clock starts, moves and drops runs to match
                       (show-time/step); a run with :decay-beats ends after
                       them once :hold? is false."}
   :chase-sources {:default {:next 1 :cells {}}
                   :doc "{:next n :cells {key version}}, key a show's [:show id] (timeline.shows/play-key): which version of each show that follows timecode the show clock may chase (timeline.playback/source-version). The edit that makes or changes a follower gives it the next version, one that removes it or stops it following drops its entry (events.handlers.timeline/reconcile-chase-sources, on every changed show, undo and redo too); :next never goes back. A new show's followers are 0. Session only: not saved, undone or compared for unsaved changes"}
   :chase-stopped {:default {}
                   :doc "{key chase-id}, key a show's [:show id] (timeline.shows/play-key): a show that follows timecode which a press stopped while the show clock chased it as that episode (events.helpers/toggle-chase): the clock neither draws nor reports the episode, and its On is ignored (:show-clock/apply-chase), until a new episode begins there, which plays; pressed again, it follows again. Session only: not saved, undone or compared for unsaved changes"}
   :requests {:default {}
              :doc "{:restart {:id :keep :new-beat?} :align {:id} :shift {:id :offset} :re-enable {:id} :look-touch {:id}}: the show clock applies each id once (:keep :all, a take's BLACKOUT, resets no clock; :new-beat?, Retrigger's, also moves the beat kept on a followed MIDI Clock; Stop and Retrigger, tap tempo, Link; Back to show, :automation/re-enable, which gives a playing show its recorded look, bed and fader curves back, and an operator's FLASH or VIBE press or vibe select, which hands the look and bed to the live vibe)"}
   :automation {:default {}
                :doc "{show-key #{:look :slider-1 :slider-2}}: which playing shows an operator's input handed back to the live vibe (:look: their recorded look and bed off), and which fader curves a fader move handed back to the live fader, the show clock's copy for the Back to show button (show-time/status-paths, subs/automation-overridden?). Session only: not saved or undone"}
   :pulses {:default {}
            :doc "source -> {:id n :held? bool :src}: the presses tap reactions follow (laser-show.animation.pulses). The vibe engine counts each HIT, ACCENT and FLASH press, held until its release (:src while held), and each vibe change ({:id n}, :vibe); timeline.playback/start-cue each cue's and show's start (:cue; not Record's); the STEP pad and its key each press of the Zone step key ({:id n}, :zone-step, :zone-step/press). The show clock stamps them on its pulse clock (show-time/step); their ages never come back here."}

   :resync-rate {:default cue-timing/default-resync-rate
                 :doc "Beats to reach ~63% of target phase correction (shared across all cues)"}})

(register-domain! :trigger-runtime
  "Transient runtime state for active internal triggers."
  {:on-open :reset}
  {:held-inputs {:default #{}
                 :doc "Input identities currently held"}
   :activations {:default {}
                 :doc "Key -> the action its press played, until the key's release ends it (events/handlers/triggers.clj), whatever the key is bound to by then. A key as lookup-key names it, for every source: {:source :midi :device :channel :note} (the input's name, channels 0-15), {:source :osc|:gamepad|:keyboard :id}; and a While-held cue's grid pad, {:source :pad :id [col row]} (events/handlers/grid.clj). A While-held cue's or show's and a HIT, ACCENT or FLASH key's carry :at, its press (ms), and a cue's or show's :run, the run its hold limit may end: the one it started or joined, or that a later held press started, or another key's release or another show's Play left to it (triggers.bindings/hold, triggers.holds), and an effect cell's :switched?, that its press switched the cell on, so its release switches it off; held :max-hold-secs, one with :at ends as if released (:trigger/expire, vibes.watchdog; a role goes on while another key holds it), and a cue or show a click or a hand Play started since plays on. Retired, without its release, when its source can't send releases any more (:trigger/retire: a MIDI input disconnected or pulled out (that input's keys only), MIDI off or MIDI's All Notes Off, the OSC server stopped or moved to another port, OSC off, a MIDI channel filter or OSC mapping changed, the main window's blur for the pads, :trigger/window-focus), and with every other on New and Open"}})

(register-domain! :recording
  "Recording the vibe pads into a show (timeline.recording). Session only:
   never saved or undone."
  {:on-open :reset}
  {:settings {:on-open :keep
              :default {:count-in 1 :overdub? false :punch? false :automation-arm? false}
              :doc "Record ▸'s options for the session: :count-in bars (0, 1, 2 or 4), :overdub?, :punch? (at the loop brace), :automation-arm? (Automation Arm, in the track list's corner beside Re-Enable Automation: a pass records the show's parameter moves, timeline.param-recording)"}
   :armed {:default {}
           :doc "{show-id #{track-id}}: the armed tracks of each show. Session state, so a reopened show can't record by accident"}
   :session {:default nil
             :doc "The recording session, or nil: {:hand {[effect-id key] {:n :gesture}} (the hand moves Automation Arm records, param-recording/mark-hand-moves) :id :show-id :key :run :chased? :mode :replace|:overdub :count-in :punch [brace-start brace-end] (Punch on: the loop's brace, on or off) :quantize :routes {role #{track-id}} :start {:t :mode :at-global-beat :start-beat :punch-in} :live {run cell} :open {run voice-start entry} :open-press {role {:src :vibe}} :dark? :look {cell {:by :chain :vibe :vibe-name}} (the look set it carries open, as :open-look) :master-cell :next-pass :seq0 :stop {:t :why}}"}
   :log {:default []
         :doc "What was played, oldest first: entries {:seq :t :kind …}. While a session exists, the session's: each pass's write drops those its report names, and its end clears it. With none, Capture's always-on log, cut back to the last capture-window-ms"}
   :next-seq {:on-open :keep
              :default 1
              :doc "The seq the next log entry gets"}
   :capture-live {:default nil
                  :doc "{run cell}: the voices the always-on log has open, with no session; nil until its first entry, and again after a session"}
   :captures {:default []
              :doc "[{:id :show-id :seq} …], the newest last (at most 32): each Capture's take session id and the highest seq its take holds; the newest whose take is still in its show marks what a next Capture doesn't take again (timeline.recording-takes/capture-mark)"}
   :written {:default #{}
             :doc "#{[session pass]}: the passes the current session has written, so a report resent or late changes nothing"}})

(register-domain! :vibe-runtime
  "What vibe mode is doing (laser-show.vibes.engine, the :vibe/* events).
   Session only: not saved, not a document root (no undo, never unsaved)."
  {:on-open :reset}
  {:current {:default nil
             :doc "Id of the vibe playing, nil until the first press or :vibe/select"}
   :entered-at {:default nil
                :doc "Event time (ms) the current vibe began, or its time began again (an unlock, AUTO on, E-STOP cleared): the rotation's :seconds count from it"}
   :rotation {:default :active
              :doc ":active, :armed (auto-advance waits for a phrase gap or a FLASH release, laser-show.vibes.rotation) or :locked (VIBE held)"}
   :auto? {:default nil
           :doc "The Perform tab's AUTO switch, for the session; nil until it is used, which means the saved [:config :vibes :settings :rotation :mode]"}
   :estop? {:on-open :keep
            :default false
            :doc "E-STOP is on: nothing lights, every cue was let go, and the other presses are ignored until E-STOP is held clear-hold-ms (vibes.engine)"}
   :blackout? {:on-open :keep
               :default false
               :doc "BLACKOUT was pressed and nothing has played since: timing/wrap-dark clears it once a result plays; auto-advance and vibe edits wait while it is on"}
   :latch-gen {:on-open :keep
               :default nil
               :doc "The newest dark latch generation a BLACKOUT press engaged (backend.dark-latch), released by the show clock once it has published a tick of a state that holds it"}
   :held {:default {}
          :doc "role -> {:at ms :src :input|:pad}: the roles pressed and not let go yet, and :estop for E-STOP's hold"}
   :voices {:default {}
            :doc "role -> what its press started: {:cell :run :mode} (:hit :accent), {:cell :run} (:bed), {:cell :run :fx :fx-on :solo?} (:flash)"}
   :duck {:default {}
          :doc "role -> what a held solo flash keeps waiting, started when it lets go: {:cell :mode} it stepped aside, or {:mode} for a HIT or ACCENT pressed while it was held (picked then)"}
   :fx-on {:default []
           :doc "Effect cells the current vibe's FX set switched on (only those are switched off)"}
   :bags {:default {}
          :doc "[vibe-id role] -> shuffle bag (laser-show.triggers.shuffle-bag) with its :seed and :n"}
   :started {:default 0
             :doc "Cues the engine has started this session: names each run, so the same press gives the same state"}
   :last-hit-at {:default nil
                 :doc "Event time (ms) of the last HIT press, whatever it played: the rotation's phrase gap counts from it"}
   :problem {:default nil
             :doc "{:role :why} of the last press that had nothing to play ({:why :no-vibes} without vibes), or of a key held too long that the watchdog let go of (:why :stuck-key), until the next good one"}})

(register-domain! :grid
  "The cue grid's selection, column targets, one-at-a-time columns and layout
   (state.grid); cue content is in [:chains :cue-chains] by id, and the grid's
   size follows from the layout (extractors/grid-size)."
  {:on-open :by-field}
  {:selected-cell {:on-open :reset
                   :default nil
                   :doc "[col row] of selected cell for editing"}
   :cues {:on-open :document
          :default {}
          :doc "{[col row] cue-id}: where each cue of [:chains :cue-chains] sits (state.grid). Each cue is placed once. Show content: undoable, unsaved, saved"}
   :effects {:on-open :document
             :default {}
             :doc "{[col row] cell-id}: where each effect cell of [:chains :effect-chains] sits (state.grid). Each cell is placed once. Show content: undoable, unsaved, saved"}
   :column-targets {:on-open :document
                    :default {}
                    :doc "{col target}: each column's default target (routing.targets), what a cue there without one of its own draws to. Positional: a cue moved to another column follows that one. Show content: undoable, unsaved, saved"}
   :one-at-a-time {:on-open :document
                   :default #{}
                   :doc "#{col}: the columns that play one cue at a time: a grid press on a cue there lets go of the others there (timeline.playback/press-cue). Switching one on or off stops nothing. Positional, as :column-targets. Show content: undoable, unsaved, saved"}})

(register-domain! :effects
  "The effects grid's selection; its cells are in [:chains :effect-chains]."
  {:on-open :reset}
  {:selected-cell {:default nil
                   :doc "[col row] of the effect cell selected for editing"}})

(register-domain! :ui
  "UI interaction state including window, preview, and component references."
  {:on-open :by-field}
  {:clipboard {:on-open :keep
               :default nil
               :doc "The clipboard: the last clip copied in this app ({:type :copied-at ...}, state/clipboard.clj), or one a paste read from the OS clipboard while this was nil. Written only in the :state copy and paste handlers return; not saved, not undone"}
   :active-tab {:on-open :keep
                :default :grid
                :doc "currently active tab (views/root.clj main-tabs): :grid :vibes :perform :shows :effects :projectors :zones :settings"}
   :notice {:on-open :reset
            :default nil
            :doc "the notice at the left of the status bar, {:id uuid :text :level (:error :warning :info)}, or nil; set by failure handlers (common.notice/show-notice), cleared by :ui/clear-notice after 6 s or on a click"}
   :problems {:on-open :keep
              :default {:stored []}
              :doc "the failures that stay in the status band's list until dismissed or put right, newest first, at most 20 rows (status.problems/add-stored); about this machine, never saved or undone. What is wrong now is derived (subs.status/live-problems)"}
   :dialogs {:on-open :reset
             :default {:cue-chain-editor {:open? false
                                          :cue-key nil
                                          :active-preset-tab :geometric
                                          :active-effect-tab :shape}
                       :effect-chain-editor {:open? false
                                             :cell-key nil
                                             :active-bank-tab :shape}
                       :timeline-cue-editor {:open? false}
                       :quantize-settings {:open? false}
                       :reroute-editor {:open? false}
                       :step-grid-editor {:open? false}
                       :add-projector-manual {:open? false
                                              :name nil
                                              :driver-config nil}
                       :zone-group-editor (assoc new-zone-group
                                                 :open? false
                                                 :editing? false
                                                 :group-id nil
                                                 :name "")
                       :trigger-editor {:open? false}
                       :unsaved-confirm {:open? false
                                         :pending nil}
                       :rig-report {:open? false}
                       :recovery-offer {:open? false}
                       :rekordbox-import {:open? false :request-id nil :reading? false
                                          :source nil :library nil :error nil
                                          :playlist-id nil :rows []
                                          :timecode {:scheme :hour-per-track :gap-s 0 :fps tc/default-fps}}
                       :confirm {:open? false}
                       :about {:open? false}
                       :hazard {:open? false}
                       :ilda-export {:open? false :key nil :title nil :lasers [] :projector nil
                                     :format (first ilda/export-formats) :beats 4.0}
                       :export {:open? false}}
             :doc "dialog visibility and data states (fields alongside :open?, no nested :data key). An effect editor's holds its :ui-modes and :selected-keyframes, {effect-id the keyframe it edits, by index}, :marked-keyframes, {effect-id #{position} of those selected with it} and :keyframe-params, {effect-id the parameter its keyframe lane shows} (the timeline's under :effect-ui, by :items and :tracks): for the session"}
   :fullscreen? {:on-open :keep
                 :default false
                 :doc "whether the main window is in full screen"}
   :window-size {:on-open :keep
                 :default nil
                 :doc "The main window's size now, {:width :height}, as it last changed outside full screen (views/root.clj, :ui/window-resized); nil until it does. Save writes it as the show's [:config :window] size (persistent/project-files), and a resize doesn't make the show unsaved. Session only"}
   :timeline-editor {:on-open :reset
                     :default {}
                     :doc "timeline editor view state per show: show-id -> {:selection #{clip-id} :cursor-beat}; for the session"}
   :timeline-prefs {:on-open :keep
                    :default editor-defaults/default-prefs
                    :doc "timeline editor preferences shared by every cue (snap, the browser's search and category, ruler mode, and Quantize's settings, timeline.quantize/default-settings, with :record the Record Quantization grid or nil); kept for the session, not saved"}
   :preview-zone-selector-open {:on-open :reset
                                :default nil
                                :doc "Cell index whose zone selector popup is open, or nil if none"}
   :projector-effect-ui-state {:on-open :reset
                               :default {}
                               :doc "{projector-id {:ui-modes :selected-keyframes …}}: how each laser's calibration effects are shown (animation.chain-paths)"}
   :vibes {:on-open :reset
           :default {:selected nil :slot :hit}
           :doc "the Vibes tab (views/tabs/vibes.clj): :selected, the vibe edited (nil: the first); :slot, what a click on the picker fills (vibes.library/slots); for the session, not saved. Learn all is a learn attempt ([:ui :input-learn])"}
   :shows {:on-open [:query :scope :sort]
           :default {:query "" :scope :all :sort {:column :title :dir :asc}
                     :selected #{} :editing nil :manual nil}
           :doc "the Shows tab, for the session, not saved: :query and :scope, the search; :sort {:column :dir}; :selected, a set of show ids; :editing, the one table cell being edited and its draft; :manual, the show last played by hand, from the table, Now Playing, the timeline editor or by Record (timeline.playback/take-hand); a trigger's show never is"}
   :input-learn {:on-open :reset
                 :default {:active nil :settings {}}
                 :doc "Learning an input (events/handlers/input.clj), for the session: never saved or undone. :active, the one attempt waiting for an input, or nil: {:learn-id (new for each attempt, each Learn all step and retry too) :owner (:settings Settings' identify, :binding a cell's, a pad's, a role's or a fader's learn, :trigger-editor, :learn-all) :capture (:observe, :press, :continuous)}, with :source (:midi, :osc) for :settings, else :document-id (the show it binds into, [:project :document-id]) and :target-action (what it binds, for the trigger editor with the behaviour shown), and for :learn-all :wizard {:queue (its role first) :done :refused}. :settings {source {:status :captured :input-event (what it says: :type :source :channel :note ...)} or {:status :timeout|:failed}}: what each Settings card identified last. Only plain data: the listener, its gate and its waiter are laser-show.input.learn's"}
   :show-lock? {:on-open :keep
                :default false
                :doc "the Perform tab's show lock (events/show_lock.clj): while true, the edits that would move or remove what the show is built from are refused; for the session, never saved"}
   :show-lock-notice {:on-open :keep
                      :default nil
                      :doc "the last event the show lock refused, {:text :event}, shown under the switch until it is unlocked"}
   :browser {:on-open [:expanded :listings :pending :request]
             :default {:expanded #{} :listings {} :pending {} :request 0 :playing nil :live nil}
             :doc "The file browser left of the cue and effects grids (views/components/file_browser.clj, events/handlers/browser.clj), for the session: never saved or undone. :expanded, the folders open in its tree; :listings {folder {:entries [{:name :kind :path}]} or {:error}}, what each last listed (state.cell-file/list-folder, or state.examples/list-folder for an example's folder, whose entries carry the cue or effects cell a drop copies); :pending {folder request}, the listing each waits for, :request the last one asked: a listing back for an older request is dropped; :playing, the item playing on screen, and :live, the one playing on the lasers (its cue plays under timeline.shows/browser-key), each nil or {:key (services.audition/item-key) :name :request}, with :cue once it is read and, for :live, :restart, the transport's restart request when it was pressed"}})

(register-domain! :list-ui
  "The hierarchical lists' UI state by list address (chain.helpers/list-items-path),
   {address {:selected-ids :last-selected-id :dragging-ids :drop-target-id :drop-position
   :renaming-id}}; the items live in :chains."
  {:on-open :reset}
  {})

(register-domain! :project
  "Project file management state."
  {:on-open :reset}
  {:current-file {:default nil
                  :doc "path to current project zip file"}
   :dirty? {:default false
            :doc "whether changes have been made since last save"}
   :last-saved {:default nil
                :doc "timestamp of last save"}
   :document-id {:default nil
                 :doc "The open show's identity: a random UUID the starter show gets at start (app/starter-state), replaced by each File > New and Open that goes ahead (state.persistent/begin-document, from reset-session); Save, Save As, Undo and a cancelled or failed Open keep it. Work that comes back later for a show checks it (events.helpers/for-document and same-document?: an OS clipboard paste, Save As's chooser; a learn's capture, handlers/input.clj), and so does Open's chooser (handlers/menu.clj discard-authorization). Session only: never saved, undone or compared for unsaved changes. nil in a bare state (unit tests)"}})

(register-domain! :config
  "Application configuration settings."
  {:on-open :document}
  {:window {:default {:width default-window-width :height default-window-height}
            :doc "The main window: :width and :height, the size it opened at, which the stage takes (views/root.clj). Exit writes the size it has now ([:ui :window-size]) into settings.edn, which the next start opens at (app/start!, persistent/apply-settings). :panels, the side panels the user resized or hid, {panel-id {:size n :hidden? bool}} (state.panels; absent until one is). This machine's settings.edn, never a show's"}
   :places {:default []
            :doc "The folders pinned in the file browser's Places (events/handlers/browser.clj), absolute and normalized, in pin order; read through extractors/pinned-folders. This machine's settings.edn, never a show's, never undone"}
   :preview {:default {:grid-layout [2 2]
                       :grid-cells [{:target nil}
                                    {:target :auto/left}
                                    {:target :auto/right}
                                    {:target :auto/center}]
                       :show-labels? true}
             :doc "Preview grid configuration. grid-layout is [cols rows], grid-cells is a vector of cells {:target ref}: nil is the master view (everything); a group shows what is sent to it; a laser's own ref (:auto.laser/<id>) shows what that laser draws, its halves fitted, before its calibration. The cells take their size from the preview's pane (views/components/preview.clj canvas-side)"}
   :osc {:default {:enabled? false :port default-osc-port :address-mappings {}}
         :doc "The OSC setup: :enabled?, on from Start Server until Stop Server; :port; :address-mappings, as Settings' Load defaults and Remove left them (input.osc/default-mappings). The server itself is [:backend :input :osc]'s: the device worker (input.devices) starts it whenever the port is free. This machine's settings.edn, never a show's: Open and New keep it"}
   :midi {:default {:enabled? true :devices #{} :channel-filter nil
                    :clock-transport? false :mmc? false :mmc-device-id nil :clock-input nil}
          :doc "The MIDI setup: :enabled?, the switch; :devices, the names of the inputs to keep connected: each one the operator connected (Connect, Auto-Connect), there or not, until its Disconnect or Disconnect All; :channel-filter, nil or #{channel 0-15}; the MIDI Clock switches (events/handlers/timing.clj :timing/midi-clock-sync): :clock-transport?, Start and Continue play and Stop stops, :mmc?, MMC Play plays and Stop and Pause stop; :mmc-device-id, the MMC device ID 0-126 this app answers besides the all-call 7F, nil for none (input.midi/mmc-device-id reads it); :clock-input, the one input MIDI Clock and MMC are taken from, nil for any. What is connected is [:backend :input :midi]'s: the device worker (input.devices) connects each input named whenever it is there. This machine's settings.edn, never a show's: Open and New keep it"}
   :djlink {:default {:enabled? false :latency-ms 0}
            :doc "The CDJ network (Pro DJ Link): :enabled?, the Settings switch the connection follows (events/handlers/djlink.clj, :djlink/sync at start-up); :latency-ms, added to a deck's position when a show follows it (-500 to 500). This machine's settings.edn, never a show's: Open and New keep it"}
   :tempo-source {:default :manual
                  :doc "What the operator chose to set the BPM: :manual (the BPM field and taps), :link (Link's session, once Link is on) or :midi-clock. extractors/tempo-source says what sets it now; the Link and MIDI Clock cards' switches write it (events/handlers/timing.clj). This machine's settings.edn, never a show's: Open and New keep it"}
   :link {:default {:auto-connect? true :beat-sync? true :latency-ms 0}
          :doc "Ableton Link's settings: :auto-connect?, connect to Carabiner at start; :beat-sync?, the beats line up with Link's; :latency-ms, how far they run ahead (-500 to 500, input.status/link-latency). This machine's settings.edn, never a show's: Open and New keep it"}
   :gamepad {:default {:enabled? true}
             :doc "The gamepad switch. This machine's settings.edn, never a show's"}
   :keyboard {:default {:enabled? true}
              :doc "The keyboard triggers' switch. This machine's settings.edn, never a show's"}
   :timecode {:default {:source :mtc :offset-ms 0 :freewheel-ms 500 :ltc {:device nil :channel 0} :mtc-input nil}
              :doc "Where a show following timecode (:timeline/chase :mtc) takes it from: :source :mtc (MIDI timecode), :ltc (SMPTE LTC audio) or :artnet (Art-Net ArtTimeCode); :offset-ms, added to the timecode (-500 to 500, + runs the show earlier); :freewheel-ms, how long a lost signal is extrapolated before the show goes dark (500 to 5000); :ltc {:device :channel}, the audio input LTC is read from and its channel (0-based); :mtc-input, the MIDI input MTC is taken from, nil for any. input.timecode-hub/resolve-position reads it each tick. This machine's settings.edn, never a show's: Open and New keep it"}
   :output {:default {:lead-ms nil :lead-test nil}
            :doc "How this computer feeds lasers with a queue: :lead-ms, the lead of every laser without one of its own, nil for the default (extractors/computer-lead-ms reads it, kept to 5-250); :lead-test {:at-ms :worst-ms :lasers}, the buffer test it came from. Written by :lead-test/use and :lead-test/use-default. This machine's settings.edn, never a show's or a rig's"}
   :input {:default {:trigger-map {} :macro-map {}}
           :doc "Map of generic input triggers (MIDI/OSC/Key -> actions), and :macro-map {input store key -> :slider-1 or :slider-2}; a MIDI key names its input ({:source :midi :device :channel :note}, [:midi device ch cc]): the control learned for each fader, from which the render takes each fader's value at every tick (vibes.faders/fader-values)"}
   :cue {:default {:trigger-mode :default}
         :doc "Cue playback settings. :trigger-mode can be :default (use per-cue setting), :toggle (click ON/OFF), or :retrigger (always restart)"}
   :default-target {:default nil
                    :doc "The show's default target (routing.targets): what a cue without one of its own, in a column without one, draws to; nil is All. Show content"}
   :vibes {:default {:order []
                     :next-id 1
                     :library {}
                     :settings {:quick-tap-ms 150
                                :lock-hold-ms 600
                                :hit-taps-tempo? true
                                :rotation {:mode :off :seconds 45 :pause-beats 2.0}
                                :max-hold-secs 60}}
           :doc "Vibe mode: cues grouped by feel (laser-show.vibes.library). :library {vibe-id vibe} in :order; new ids count from :next-id. :settings: a press shorter than :quick-tap-ms is a tap, a VIBE press of :lock-hold-ms or more locks, :hit-taps-tempo? (not while Link or MIDI Clock sets the BPM); :rotation, auto-advance (laser-show.vibes.rotation): :mode :auto or :off (the Perform tab's switch overrides it for the session), a vibe armed after :seconds, changing at a gap of :pause-beats; a role held :max-hold-secs or longer is let go of as a stuck key, and so is a While-held cue or show, but not an effect cell (laser-show.vibes.watchdog). Saved, undoable content"}})

(register-domain! :projectors
  "{projector-id config}: :name :driver :driver-config :host :port :unit-id :enabled?
   :output-config :scan-rate :lead-ms (its own, absent while it follows [:config :output]) :fit :zone-groups
   :exclude-from-all? :stable-id :tags :status. Calibration is in [:chains :projector-effects]."
  {:on-open :document}
  {})

(register-domain! :virtual-projectors
  "{uuid virtual projector}: :name :parent-projector-id :zone-groups :tags
   :enabled?; it takes its parent's calibration effects."
  {:on-open :document}
  {})

(register-domain! :projector-ui
  "UI state for projector management.
   
   Stores transient UI state separately from persisted projector data."
  {:on-open :by-field}
  {:active-projector {:on-open :reset
                      :default nil
                      :doc "Currently selected projector ID for editing"}
   :active-virtual-projector {:on-open :reset
                              :default nil
                              :doc "Currently selected virtual projector ID for editing"}
   :calibrating-projector-id {:on-open :reset
                              :default nil
                              :doc "ID of projector currently in calibration mode, or nil"}
   :calibration-brightness {:on-open :keep
                            :default 0.1
                            :doc "Brightness for calibration test pattern (0.0-1.0)"}
   :calibration-warp-grid {:on-open :reset
                           :default {}
                           :doc "{projector-id effect-id}: Grid Warp effect whose mesh size sets that projector's test pattern grid while calibrating"}
   :identify {:on-open :reset
              :default {}
              :doc "{projector-id until-ms}: projectors whose test pattern flashes until then (Identify)"}
   :safety-versions {:on-open :keep
                     :default {:serial 0 :by-id {}}
                     :doc "The safety zones' versions (events/safety_guard.clj wrap-safety-versions): {:serial n :by-id {projector-id {:geometry g :rows r}}}, each stamp the next serial. :geometry moves on with any change to a projector's zone (undo included), :rows when its blocked areas may be other rows (added, removed, replaced, restored), not with a coordinate field's edit. A blocked area's field sends :rows, so its edit can't land on another row; a safety question keeps :geometry, so its Allow applies only to the zone it asked about, and takes its id from :serial. A projector with no entry is at 0. For the session: not saved, not undone, never unsaved"}
   :discovered-devices {:on-open :keep
                        :default []
                        :doc "Devices from the last scan: IDN addresses and services, or a driver's :device-key and :outputs. Each device carries :driver."}
   :scanning? {:on-open :keep
               :default false
               :doc "Whether output drivers are being scanned"}
   :scan-id {:on-open :keep
             :default nil
             :doc "The id of the scan in progress (a random UUID each Scan, and the one at start-up, gets), which its result brings back: a result with another id (an earlier scan's, or one already in) changes nothing (handlers/projector.clj current-scan?). nil when no scan runs"}
   :broadcast-address {:on-open :keep
                       :default "255.255.255.255"
                       :doc "Broadcast address for device discovery"}})

(register-domain! :zone-groups
  "{group-id {:id :name :description :color}}: your zone groups. All and
   the automatic groups are derived from the rig, never stored."
  {:on-open :document}
  {:graphics {:default {:id :graphics
                        :name "Graphics"
                        :description "Graphics-specific projectors"
                        :color "#9B59B6"}
              :doc "Graphics-specific projectors group"}
   :crowd {:default {:id :crowd
                     :name "Crowd Scanning"
                     :description "Lasers set to Scans the audience"
                     :color "#E67E22"}
           :doc "Crowd Scanning: the Scans the audience switch's group, built in"}})

(register-domain! :zone-group-ui
  "UI state for zone group selection.
   
   Stores transient UI selection state separately from persisted zone group data."
  {:on-open :reset}
  {:selected-group {:default nil
                    :doc "Currently selected zone group ID for editing"}})

(register-domain! :rig
  "The rig: the projectors left to right and how the automatic groups fold
   over them (routing.rig). Saved in hardware.edn, undoable."
  {:on-open :document}
  {:order {:default []
           :doc "[projector-id …] left to right, as the user placed them; projectors not in it follow, by IP then name (rig/effective-order). Written whole by the first move"}
   :middle {:default :split
            :doc "How the middle laser of 3, 5, 7… joins Left and Right: :split (its halves), :both (whole in both), :left, :right or :none"}
   :split-width {:default 0.75
                 :doc "How wide each half is, 0.5-1.0 of the safe width, when one laser draws Left and Right"}})

(register-domain! :rig-ui
  "The rig strip's UI state (views/components/rig_strip.clj). Never saved,
   never undone."
  {:on-open :keep}
  {:drop {:default nil
          :doc "{:projector-id :side} while a dragged card is over another (:before or :after it), so a bar shows where it would land; nil otherwise"}
   :scanned? {:default false
              :doc "A device scan finished this session: until then, no card says the scan didn't find it"}
   :reach {:default {}
           :doc "{projector-id reach}: the last address check of each IDN laser (hello/check-unit's result with :check-id :batch :host :port :at-ms :os :networks, or {:state :checking …} while it runs). helpers/with-checks starts one; a result counts only under its :check-id"}
   :last-scan {:default nil
               :doc "The last scan's result, for the Projectors tab's sentences (status.words/scan-summary, empty-rig): {:at-ms :failed? false :found n :new n :moved n :timeout-ms :networks [interface …] :os} or {:at-ms :failed? true :error s :os}; :os app-dirs/platform's, read in the effect; nil before one"}
   :looked-at {:default #{}
               :doc "The ids of the lasers whose test pattern or Identify lit while outputting this session (Check rig's look at an audience laser)"}
   :check-open? {:default false
                 :doc "Check rig's list is open above the cards (:rig/toggle-check)"}})

(register-domain! :chains
  "Every chain, {:items [...] :active? bool}: :effect-chains by effect cell id
   (placed by [:grid :effects]), :cue-chains by cue id (placed by [:grid :cues]), :projector-effects by projector
   (calibration), :shows the timeline library {show-id show}."
  {:on-open :document}
  {:effect-chains {:default {}
                   :doc "Map of effect cell id (uuid) -> {:items [...] :active? bool}, each placed on the effects grid by [:grid :effects]"}
   :cue-chains {:default {}
                :doc "Map of cue id (uuid) -> {:items [...]}, each placed on the grid by [:grid :cues]. A new show starts with the default show's (state.persistent/default-show)"}
   :projector-effects {:default {}
                       :doc "Map of projector-id -> {:items [...]} - RGB curves and corner-pin for calibration"}
   :shows {:default {}
           :doc "{show-id (uuid) show}: the timeline show library. A show is a timeline cue map with :editor-type :timeline and no :id. Show content: undoable, unsaved, saved in content.edn"}})

(register-domain! :backend
  "Backend services state - streaming, output drivers, input, logging."
  {:on-open :keep}
  {:streaming {:default {:running? false
                         :status nil
                         :cue-warnings nil}
               :doc "IDN output. :running? is the operator's intent (Stream/Stop); :status is what actually streams, pure data from backend/output_runtime.clj (the engines live there), each laser's fit-guard :load and :low? too; :cue-warnings {cell {:projector :points :fps :min-fps :scan-rate :item}}, the playing cues too heavy for a laser (the show clock's status), nil when none"}
   :output {:default {:drivers {}
                      :exporters {}
                      :addons []
                      :dir nil
                      :pending-installs []}
            :doc "The output drivers (laser-show.output.driver), as pure data: :drivers {id {:id :name :transport :fields :capabilities :discover? :addon}}, a copy of every registered driver's descriptor; :exporters {id {:id :name :extension :kinds :fields :addon}}, the same of every exporter (laser-show.output.exporter); :addons, a status per add-on the loader tried; :dir, the add-ons folder's path as the OS writes it. Written by :addons/loaded at startup. :pending-installs [{:id :name :version :file :replaced?}], the jars Install add-on… copied in since (each a <name>.jar.new that loads at the next start), written by :addons/installed. Never saved, never undone (the drivers themselves live in the registry)"}
   :lead-test {:default {:phase :idle}
               :doc "The buffer test (services/buffer_calibration.clj, events/handlers/lead_test.clj), for the session: :phase :idle, :running or :done; :run-id, the run whose reports count; :done-secs and :total-secs while it runs; :result, what it gave (its :outcome, and a measured one's advice). Never saved, never undone"}
   :registries {:default {:effects {}
                          :modulators {}}
                :doc "The effect and modulator registries (laser-show.animation.registries), as pure data: :effects {id descriptor}, :modulators {type descriptor}, each a registration without its functions. Written by :registries/published at startup and after a code reload; the effect banks and the tap reactions' selectors read them. Never saved, never undone (the registries themselves live in their namespaces)"}
   :input {:default {:midi {:available-devices nil
                            :connected-devices #{}
                            :requests {}
                            :clock {:state :stopped :bpm nil :command nil}}
                     :osc {:server-running? false
                           :listening-port nil
                           :requests {}}
                     :ltc {:devices [] :open nil :requests {} :error nil}
                     :values {}}
           :doc "What the input devices report; what the operator chose is in [:config]. Plain data: the MIDI inputs and the OSC server themselves belong to the device worker (laser-show.input.devices), which reports their status back as events (handlers/input.clj applies only the latest request's result). [:midi :available-devices], the inputs last listed, nil until they are; [:ltc] is the LTC audio input (events/handlers/timecode.clj: :devices [{:name :channels}] listed, :open {:device :channel} or nil, :requests, :error); [:midi :clock] is the incoming MIDI Clock from the show clock's status (input.midi-clock/mirror-status: :state, :bpm, :command [n kind]); never saved"}
   :timecode {:default {:source :mtc :state :stopped :fps nil :text nil :level nil}
              :doc "The timecode readout, from the show clock's status (input.timecode-hub/mirror-status): :source, the one Settings picks; :state :running, :freewheel or :stopped; :fps; :text, the timecode shown, nil when stopped; :level, LTC's signal (:none :low :ok :clip), nil for the other sources; :at-ms, when it was written. Never saved"}
   :link {:default {:carabiner-connected? false
                    :link-enabled? false
                    :link-bpm nil
                    :link-peers 0
                    :connecting nil}
          :doc "Ableton Link's connection, for the session; its settings are [:config :link]. Plain data: the connection and its status listener belong to their owner (laser-show.input.link), which reports their status back as events"}
   :djlink {:default {:state :offline
                      :error nil
                      :warning nil
                      :player-number nil
                      :devices []
                      :decks {}
                      :driving nil
                      :mixer? false
                      :session nil
                      :simulated? false}
            :doc "The CDJ network connection, for the session: :state :offline, :starting, :online or :error, with :error (a sentence for Settings) and :warning (more than one network interface sees the players); :player-number, the one this app joined as (5 or up); :devices [{:number :name}] announced; :decks {player deck} (laser-show.djlink.decks: :model :loaded? :track (identity, nil when not identified) :bpm (the tempo it plays at) :playing? :on-air? :master? :started-at :caps {:precise? :metadata? :beats?}, plus :show-id); :driving, the player whose show plays (decks/driving); :mixer?, a mixer on the network. :session is the running connection's id, made by events/handlers/djlink.clj, which ignores what an earlier one reports; :simulated?, the simulated decks (laser-show.input.djlink-sim) feed it. Plain data: beat-link belongs to its owner (laser-show.input.djlink), which reports back as events; positions live in its runtime atom. Never saved or undone"}})

(register-domain! :history
  "Undo and redo history management.
   Stores stack of pre-action document snapshots and in-progress transactions.
   Transient domain (not saved to project files)."
  {:on-open :reset}
  {:undo-stack {:default []
                :doc "Vector of HistorySnapshot maps available for undo"}
   :redo-stack {:default []
                :doc "Vector of HistorySnapshot maps available for redo"}
   :transaction {:default nil
                 :doc "Active continuous interaction transaction ({:baseline-snapshot ... :label ... :source-id ...}) or nil"}})

(register-domain! :rig-file
  "This machine's rig file: where
   it is and how saving it goes. Runtime: not a document root, never saved
   with a show."
  {:on-open :keep}
  {:path {:default nil
          :doc "The rig file (persistent/default-rig-file, set at startup); nil: no rig file (unit and UI tests unless they name one, the REPL), so nothing is read or written"}
   :status {:default :none
            :doc "How it went: the startup read's (rig-store/read!: :missing :ok :recovered :reset), :locked (another window has it), then :saved or :write-failed after each write"}
   :read-only? {:default false
                :doc "Another window has the rig file: the rig is used, but never written"}
   :written-at {:default nil
                :doc "When the file was last written (ms): by this window, or before it started"}
   :error {:default nil
           :doc "Why the last write failed, for the status line and Exit's question"}
   :requested {:default 0
               :doc "Writes asked for this session (rig-autosave/write-request numbers each)"}
   :written {:default 0
             :doc "The newest request a write answered (:rig/written or :rig/write-failed): a write is pending while it is below :requested"}
   :group-copy {:default {}
                :doc "This window's copy of the definitions of the groups its lasers are in (rig-file/group-copy): kept to the rig and the show's groups after every event that changes them (handlers/rig_autosave.clj), Undo and Redo (history/restore-snapshot) and Open, whether or not the file can be written; what the next write of the file holds. Not a written file's acknowledgement"}})

(register-domain! :recent
  "The shows opened or saved last (state.recent-file), which start reopens:
   where that file is, and what File > Open Recent lists. Runtime: not a
   document root, never saved with a show."
  {:on-open :keep}
  {:path {:default nil
          :doc "recent.edn (recent-file/default-path), set by app/start! only; nil (start-test!, unit tests, the REPL): nothing is read or written"}
   :shows {:default []
           :doc "recent.edn's shows as the File menu last read them (recent-file/shows): [{:file-path :there?} …], newest first"}})

(register-domain! :settings-file
  "This machine's settings.edn (state.settings-file): where it is and why
   its last write failed. Runtime: not a document root, never saved with a
   show."
  {:on-open :keep}
  {:path {:default nil
          :doc "settings.edn (settings-file/default-path), set by app/start!, or by start-test! when its state names one; nil (unit tests, the REPL): nothing is read or written"}
   :error {:default nil
           :doc "Why the last write of settings.edn failed (:settings/write-failed), or nil"}})

(def show-config-keys
  "The [:config] keys a show carries."
  [:preview :input :cue :default-target :vibes])

(def machine-config-keys
  "The [:config] keys this machine's settings.edn carries, never a show."
  [:window :midi :osc :djlink :timecode :places :link :gamepad :keyboard :output :tempo-source])

(def document-paths
  "Each saved path, in write order, the one place one is named: {:path :file (a zip member, or :settings)
   :owner (:show, :rig or :machine) :keys :merge-defaults? :document (what undo holds; absent: live)
   :undo? :prefs (keys of an undoable path that Undo leaves as they are)}."
  [{:path [:config] :file :project-metadata :owner :show :merge-defaults? true :undo? true
    :keys show-config-keys :document show-config-keys :prefs #{:preview :cue}}
   {:path [:config] :file :settings :owner :machine :merge-defaults? true :keys machine-config-keys}
   {:path [:timing] :file :project-metadata :owner :show :keys [:bpm] :document [:bpm] :undo? false}
   {:path [:grid] :file :project-metadata :owner :show :keys [:column-targets :one-at-a-time :cues :effects]
    :document [:column-targets :one-at-a-time :cues :effects] :undo? true}
   {:path [:projectors] :file :hardware :owner :rig :document :whole :undo? true}
   {:path [:virtual-projectors] :file :hardware :owner :rig :document :whole :undo? true}
   {:path [:zone-groups] :file :hardware :owner :show :document :whole :undo? true}
   {:path [:rig] :file :hardware :owner :rig :merge-defaults? true :document :whole :undo? true}
   {:path [:chains :cue-chains] :file :content :owner :show :document :whole :undo? true}
   {:path [:chains :shows] :file :content :owner :show :document :whole :undo? true}
   {:path [:chains :effect-chains] :file :content :owner :show :document :whole :undo? true}
   {:path [:chains :projector-effects] :file :content :owner :rig :document :whole :undo? true}])

(defn loaded-value
  "What a load puts at row's path: loaded, or default when nil; with
   :merge-defaults?, loaded merged over default one level deep."
  [row default loaded]
  (cond
    (nil? loaded) default
    (:merge-defaults? row) (merge-with #(if (and (map? %1) (map? %2)) (merge %1 %2) %2) default loaded)
    :else loaded))

(defn differs?
  "Did a document value change from a to b: not identical, and not equal
   (an equal value rebuilt doesn't count)."
  [a b]
  (and (not (identical? a b)) (not= a b)))

(def config-initial (:config (build-initial-state-from-domains)))
(def ui-initial (:ui (build-initial-state-from-domains)))
(def projector-ui-initial (:projector-ui (build-initial-state-from-domains)))

(defn build-initial-state
  "The whole initial state from every registered domain, with :styles (a
   dev style reload bumps its :reload-trigger)."
  []
  (merge
   (build-initial-state-from-domains)
   {:styles {}}))
