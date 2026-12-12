# Zone maps removal P1: as built

**Branch:** `zone-maps-removal/p1`, from `52291c44`. Behaviour unchanged for every show of today (no cue holds a stage effect other than `:zone-pattern`).

## Commits

| Commit | What |
|---|---|
| `1a236261` | `routing.pad-timing` (NEW): `due?`, `window-s`, `max-input-age-ms` (private), `switch-at`, `press-beats`, `clock-on?` (private), `schedule-slot`, moved unchanged from `routing/zone_maps.clj`. `zone_maps.clj`, `zone_patterns.clj` and `animation/show_time.clj` call them there (`show_time` no longer requires `zone-maps`). Tests: `pad_timing_test` (NEW) `switch-at-test`, `press-beats-test`, `schedule-slot-test`; the map pads' half of the old `schedule-slot-is-the-map-rule-test` stays in `zone_maps_test` as `map-schedule-is-the-slot-rule-test` (P2 deletes it with the namespace). |
| `34cb5e0e` | `frame_service/run-zone-stage` calls the registered effect's `:run-zones` (`{:frames :step :f}`, documented in `effects/register-effect!`); `:zone-pattern` registers `zone-remap/run-pattern` there; a nil `:step` is not stored in `:steps`. `no-pattern-renders-as-before-test` counted calls by `with-redefs` on `zone-remap/run-pattern`, which the registry no longer goes through: it now wraps the registered `:run-zones`, and also checks that an enabled pattern does call it. `effects-test` checks `:run-zones`. |
| `adda9f72` | `:zones/set-default-target` → `:zone-groups/set-default-target` in `events/handlers/zone_groups.clj`: route (`zone-groups` already routed), show lock, undo label, `zone_maps_panel.clj`'s chip, `history_walk_test`, `show_lock_test`; `set-default-target-test` moved to `zone_groups_handlers_test`, over `[:graphics :all]` instead of zones. The Target menu's pick reader, copied in `cue_chain.clj` and `zone_maps.clj`, became `events.helpers/chosen-target` rather than a third copy. |
| `4320e6ba` | `subs/cue-zone-pattern` and `handle-set-cue-pattern` find the first `:zone-pattern` item. A pick with none appends one after the other stage effects; None removes only the `:zone-pattern` items (and the key when nothing is left). |

## Red runs

- `zone-stage-runs-each-effects-own-stage-test`: 4 failures before the fix (the fake effect run as a zone pattern, `{:fake 1}` stored as its step).
- `cue-zone-pattern-is-the-first-zone-pattern-test`: 2 failures; `set-cue-pattern-edits-the-zone-pattern-not-item-0-test`: 7 failures (the style written into the other effect).

## Tests run (green at `4320e6ba`)

- Unit, one run: `pad-timing-test`, `zone-maps-test`, `zone-patterns-test`, `frame-service-test`, `zone-groups-handlers-test`, `zone-maps-handlers-test`, `zone-patterns-handlers-test`, `show-lock-test`, `history-walk-test`, `rig-shows-test`, `subs-test`, `comments-test`, `effects-test`, `cue-chain-handlers-test`, `show-time-test`, `show-clock-test`: 452 tests, 5308 assertions, 0 failures.
- UI headless: `ui-test.zones-test` (holds the only UI dispatch of the default target, `zone-maps-section-edits-a-map-test`) and `ui-test.zone-patterns-test`: 33 tests, 0 failures.
- kondo `src test scripts --fail-level warning`: 0 errors, 0 warnings. Reflection check passed (no baseline change).
- `rig_shows/golden.edn` untouched.

## Deviations

- `beats-per-bar` was never a `zone_maps` var: it is `cue-timing/beats-per-bar`, which `switch-at` already read. Nothing to move.
- `events.helpers/chosen-target` (NEW, public), to avoid copying the reader a third time.
- Deslop pass: no changes. The moved code keeps its `(or beats 0.0)` reads because the brief said move unchanged.

## Left for later lanes

- P2: the Zones tab's defaults row gets the `#target-chip-show` chip when `zone_maps_panel.clj` goes (it now dispatches the new event).
- P3: `events/handlers/step_grid.clj` `with-first-pattern` creates a cue's step-grid pattern only when `:zone-patterns` is empty, so a cue with only a Reroute gets none from "Step grid…". It should look for the `:zone-pattern` as this phase does.
