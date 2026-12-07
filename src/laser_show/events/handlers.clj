(ns laser-show.events.handlers
  "Main event dispatcher - routes events to domain-specific handlers."
  (:require
   [clojure.tools.logging :as log]
   [laser-show.events.handlers.grid :as grid]
   [laser-show.events.handlers.effects :as effects]
   [laser-show.events.handlers.cue-chain :as cue-chain]
   [laser-show.events.handlers.projector :as projectors]
   [laser-show.events.handlers.rig :as rig]
   [laser-show.events.handlers.zone-groups :as zone-groups]
   [laser-show.events.handlers.zone-maps :as zone-maps]
   [laser-show.events.handlers.zone-patterns :as zone-patterns]
   [laser-show.events.handlers.step-grid :as step-grid]
   [laser-show.events.handlers.timing :as timing]
   [laser-show.events.handlers.ui :as ui]
   [laser-show.events.handlers.files :as project]
   [laser-show.events.handlers.connection :as connection]
   [laser-show.events.handlers.menu :as menu]
   [laser-show.events.handlers.chain.core :as chain]
   [laser-show.events.handlers.list :as list]
   [laser-show.events.handlers.modulator :as modulator]
   [laser-show.events.handlers.keyframe :as keyframe]
   [laser-show.events.handlers.input :as input]
   [laser-show.events.handlers.djlink :as djlink]
   [laser-show.events.handlers.rekordbox-import :as rekordbox-import]
   [laser-show.events.handlers.triggers :as triggers]
   [laser-show.events.handlers.vibes :as vibes]
   [laser-show.events.handlers.timeline :as timeline]
   [laser-show.events.handlers.recording :as recording]
   [laser-show.events.handlers.shows :as shows]
   [laser-show.events.handlers.history :as history]
   [laser-show.events.handlers.addons :as addons]
   [laser-show.events.handlers.registries :as registries]
   [laser-show.events.handlers.dev :as dev]))

(defn handle-event
  "Main event dispatcher - PURE FUNCTION.
   
   Routes events to domain-specific handlers based on the namespace
   of the :event/type keyword.
   
   Input: Event map with :event/type and co-effects (:state, :time)
   Output: Effects map (:state, :dispatch, custom effects)
   
   This is the central event dispatcher. All events flow through here
   and are routed to the appropriate domain handler."
  [{:keys [event/type] :as event}]
  (let [domain (namespace type)]
    (case domain
      "grid" (grid/handle event)
      "effects" (effects/handle event)
      "effect-chain" (effects/handle event)
      "cue-chain" (cue-chain/handle event)
      "projectors" (projectors/handle event)
      "rig" (rig/handle event)
      "zone-groups" (zone-groups/handle event)
      "zones" (zone-maps/handle event)
      "zone-maps" (zone-maps/handle event)
      "zone-map" (zone-maps/handle event)
      "zone-patterns" (zone-patterns/handle event)
      "pattern-pads" (zone-patterns/handle event)
      "step-grid" (step-grid/handle event)
      "timing" (timing/handle event)
      "transport" (timing/handle event)
      "show-clock" (timing/handle event)
      "automation" (timing/handle event)
      "ui" (ui/handle event)
      "preview" (ui/handle event)
      "project" (project/handle event)
      "idn" (connection/handle event)
      "output" (connection/handle event)
      "config" (connection/handle event)
      "file" (menu/handle event)
      "edit" (menu/handle event)
      "view" (menu/handle event)
      "help" (menu/handle event)
      "chain" (chain/handle event)
      "list" (list/handle event)
      "modulator" (modulator/handle event)
      "keyframe" (keyframe/handle event)
      "input" (input/handle event)
      "djlink" (djlink/handle event)
      "rekordbox-import" (rekordbox-import/handle event)
      "trigger" (triggers/handle event)
      "vibe" (vibes/handle event)
      "timeline" (timeline/handle event)
      "shows" (shows/handle event)
      "recording" (recording/handle event)
      "history" (history/handle event)
      "addons" (addons/handle event)
      "registries" (registries/handle event)
      "dev" (dev/handle event)
      (do
        (log/error "Unknown event domain:" domain "type:" type)
        {}))))
