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
      "effect-chain" (effects/handle event)  ; Effect chain bank events -> effects handler
      "cue-chain" (cue-chain/handle event)
      "projectors" (projectors/handle event)
      "rig" (rig/handle event)  ; The rig strip: the order, the middle laser, the split width
      "zone-groups" (zone-groups/handle event)
      "zones" (zone-maps/handle event)  ; The show default target, zone labels
      "zone-maps" (zone-maps/handle event)  ; Your zone maps
      "zone-map" (zone-maps/handle event)  ; A map switch: pads, their timing and keys
      "zone-patterns" (zone-patterns/handle event)  ; A cue's zone pattern, a new pattern cell
      "pattern-pads" (zone-patterns/handle event)  ; The pattern pads, STEP, their timing and keys
      "step-grid" (step-grid/handle event)  ; A zone pattern's step grid (zones plan Z6)
      "timing" (timing/handle event)
      "transport" (timing/handle event)  ; Transport grouped with timing
      "show-clock" (timing/handle event)  ; What the show clock reports back
      "automation" (timing/handle event)  ; Back to show: a playing show's recorded look again
      "ui" (ui/handle event)
      "preview" (ui/handle event)  ; Preview settings (grid layout, cells) -> UI handler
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
      "input" (input/handle event)  ; MIDI and OSC input management
      "djlink" (djlink/handle event)  ; The CDJ network (Pro DJ Link) connection
      "rekordbox-import" (rekordbox-import/handle event)  ; File → Import from rekordbox…
      "trigger" (triggers/handle event)
      "vibe" (vibes/handle event)  ; Vibe mode's five roles
      "timeline" (timeline/handle event)  ; Timeline editor operations
      "shows" (shows/handle event)  ; The timeline show library, playing shows by hand
      "recording" (recording/handle event)  ; Recording the vibe pads into a show (performance recording PR-R)
      "history" (history/handle event)
      "addons" (addons/handle event)  ; Output drivers and add-ons
      "registries" (registries/handle event)  ; The effect and modulator registries, as data
      "dev" (dev/handle event)  ; Tooling: events/flush!, events/write-state!, the dev reloads
      ;; Unknown domain
      (do
        (log/error "Unknown event domain:" domain "type:" type)
        {}))))
