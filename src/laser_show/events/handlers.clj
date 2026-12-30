(ns laser-show.events.handlers
  "Main event dispatcher - routes events to domain-specific handlers."
  (:require
   [clojure.tools.logging :as log]
   [laser-show.events.handlers.grid :as grid]
   [laser-show.events.handlers.effects :as effects-handlers]
   [laser-show.events.handlers.cue-chain :as cue-chain]
   [laser-show.events.handlers.projector :as projector-handlers]
   [laser-show.events.handlers.recovery :as recovery]
   [laser-show.events.handlers.rig :as rig-handlers]
   [laser-show.events.handlers.zone-groups :as zone-groups]
   [laser-show.events.handlers.reroute :as reroute-handlers]
   [laser-show.events.handlers.zone-step :as zone-step]
   [laser-show.events.handlers.step-grid :as step-grid-handlers]
   [laser-show.events.handlers.timecode :as timecode]
   [laser-show.events.handlers.timing :as timing]
   [laser-show.events.handlers.ui :as ui-handlers]
   [laser-show.events.handlers.connection :as connection]
   [laser-show.events.handlers.menu :as menu]
   [laser-show.events.handlers.chain.core :as chain]
   [laser-show.events.handlers.lead-test :as lead-test]
   [laser-show.events.handlers.list :as list-handlers]
   [laser-show.events.handlers.modulator :as modulator]
   [laser-show.events.handlers.keyframe :as keyframe]
   [laser-show.events.handlers.input :as input-handlers]
   [laser-show.events.handlers.djlink :as djlink-handlers]
   [laser-show.events.handlers.rekordbox-import :as rekordbox-import-handlers]
   [laser-show.events.handlers.settings-autosave :as settings-autosave]
   [laser-show.events.handlers.ilda :as ilda-handlers]
   [laser-show.events.handlers.triggers :as triggers]
   [laser-show.events.handlers.vibes :as vibes]
   [laser-show.events.handlers.timeline :as timeline-handlers]
   [laser-show.events.handlers.recording :as recording-handlers]
   [laser-show.events.handlers.shows :as shows-handlers]
   [laser-show.events.handlers.history :as history-handlers]
   [laser-show.events.handlers.addons :as addons]
   [laser-show.events.handlers.export :as export-handlers]
   [laser-show.events.handlers.registries :as registries]
   [laser-show.events.handlers.dev :as dev]
   [laser-show.events.handlers.browser :as browser]))

(defn handle-event
  "The pure event router: event (with its :state and :time co-effects) to
   the handler of its :event/type's namespace, which returns an effects map."
  [{:keys [event/type] :as event}]
  (let [domain (namespace type)]
    (case domain
      "grid" (grid/handle event)
      "browser" (browser/handle event)
      "effects" (effects-handlers/handle event)
      "effect-chain" (effects-handlers/handle event)
      "cue-chain" (cue-chain/handle event)
      "projectors" (projector-handlers/handle event)
      "rig" (rig-handlers/handle event)
      "recovery" (recovery/handle event)
      "zone-groups" (zone-groups/handle event)
      "reroute" (reroute-handlers/handle event)
      "zone-step" (zone-step/handle event)
      "step-grid" (step-grid-handlers/handle event)
      "target-steps" (step-grid-handlers/handle event)
      "timing" (timing/handle event)
      "timecode" (timecode/handle event)
      "transport" (timing/handle event)
      "show-clock" (timing/handle event)
      "automation" (timing/handle event)
      "ui" (ui-handlers/handle event)
      "problems" (ui-handlers/handle event)
      "preview" (ui-handlers/handle event)
      "project" (menu/handle event)
      "idn" (connection/handle event)
      "output" (connection/handle event)
      "lead-test" (lead-test/handle event)
      "config" (connection/handle event)
      "file" (menu/handle event)
      "edit" (menu/handle event)
      "view" (menu/handle event)
      "help" (menu/handle event)
      "chain" (chain/handle event)
      "list" (list-handlers/handle event)
      "modulator" (modulator/handle event)
      "keyframe" (keyframe/handle event)
      "input" (input-handlers/handle event)
      "settings" (settings-autosave/handle event)
      "djlink" (djlink-handlers/handle event)
      "rekordbox-import" (rekordbox-import-handlers/handle event)
      "ilda" (ilda-handlers/handle event)
      "export" (export-handlers/handle event)
      "trigger" (triggers/handle event)
      "vibe" (vibes/handle event)
      "timeline" (timeline-handlers/handle event)
      "shows" (shows-handlers/handle event)
      "recording" (recording-handlers/handle event)
      "history" (history-handlers/handle event)
      "addons" (addons/handle event)
      "registries" (registries/handle event)
      "dev" (dev/handle event)
      (do
        (log/error "Unknown event domain:" domain "type:" type)
        {}))))
