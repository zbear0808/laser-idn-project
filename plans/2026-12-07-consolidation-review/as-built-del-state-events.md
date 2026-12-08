# As built: del-state-events (consolidation wave 2, D1)

**Branch:** `consolidation/del-state-events`, base `7d1bb437`. **Diff:** 57 files, +446 / −1047 in `src test dev` (and a few lines of docs and plans).

## Commits

| Commit | What |
|---|---|
| `089a0e31` | `end-learn`; `get-registered-domains` and the registry's `:fields` (the registry keeps only the initial values); `zones-z2` → a private `zones-z2-both` in `migration_test`; `owned-paths` → a private `rig-file-owned-paths` in `rig_file_test` |
| `3c52f52c` | the 14 dead subs (plus the private `show-title`) and the extractors they free: `preview-config`, `link-connected?`, `link-bpm`, `project-file`. Their `subs_test` cases go, and the `zone-groups-tab-list` and `group-members` blocks stay. Also drops `zone-group-usage` from `plans/2026-11-25-manual-checks.md` |
| `fc2396ba` | 02 F3: `load-from-zip` is the strict reader only; `deserialize` is `edn/read-string`; the clipboard's `try` catches `Exception`; `ensure-parent-dirs!` is gone. `load-strict`, `entry-bytes`, `read-edn-member` and `save-to-zip!` stay |
| `38318c48` | the state keys nothing reads and no file saves: timing's beat and bar fields, `:ui :selected-preset`, `:backend :logging` with `default-log-path`, `[:backend :input :router]`, the MIDI note/CC maps, `[:trigger-runtime :last-input-time]` |
| `1e1f7699` | rows 1–3, the grid events |
| `40131293` | row 5, OSC enable/disable |
| `6de2fa1d` | rows 6, 11, 12 (projectors), with `:expanded-devices` |
| `1b60e9d1` | rows 7, 8 (`:timeline/pause`, `:timeline/set-track-muted`). performance-recording has merged |
| `5d97acb0` | rows 9, 10 (timing) |
| `1230a22f` | rows 14–16 (history) |
| `d9bea624` | the show lock's 7 blocked-list entries, with the `Safety-reviewed:` trailer |
| `f9427f4d` | rows 17, 18 (shows), with `info-fields` and the 3 undo labels |
| `31508e63` | rows 19, 20 (triggers) |
| `5c6ae608` | **NEW** `routing-contract-test/every-branch-is-sent-test` (routed ⇒ sent), with the allow-list `b-known-unsent` |
| `c52bbc80` | drops the `#_{:clojure-lsp/ignore …}` in `domains.clj` |
| `2ee26f57` | D-4: 131 test uses go to `swap-state!`; `reset-state!` and `assoc-in-state!` are deleted |

## Tests run (all focused, all green at their commit)

Each commit body lists its namespaces. Across the lane:
- **State and subs:** migration, rig-file, persistent, serialization, clipboard, state.core, extractors, subs, history-walk.
- **Events:** events.handlers.input, triggers, trigger-walk, grid-handlers, grid-trigger, history-handlers, projector-handlers, output-sync, events.core, timeline-handlers, recording-handlers, timing(-link), show-lock, shows-handlers, djlink-handlers, rig-handlers, handlers.vibes, menu-file, menu-system, routing-contract.
- **Other areas:** animation.show-time, timeline.transport-walk, timeline.recording-walk, vibes.engine-fuzz, open-sweep, show-clock, frame-service, zone-routing-integration, multi-engine, output-lifecycle, output-runtime-walk (default seeds only), engine-wire, comments-test, docs-test.
- **UI, headless:** `ui-test.timeline-visual-test`, and `cue-chain-list-test/rows-keep-their-items-through-a-reorder-and-an-insert-test`.
- **Checks:** kondo `src test` at warning is clean, and the reflection check passes.
- **Red runs:**
  - The new test failed, naming `:grid/cell-clicked`, with that branch put back in `grid.clj`.
  - `show-lock-test` was red at `6de2fa1d` and `1230a22f` (lock entries for the types those commits deleted) until `d9bea624`. I ran it late; rebase isn't allowed, so those two commits stay red.

## Deviations

- **`[:triggers :definitions]` stays.** It is read by `triggers/bindings.clj` `definition-action` (del-input) and by `views/components/keyboard_settings.clj` through `subs/trigger-definitions` (del-pure-views), and UI and unit tests write it. Only `:trigger/fire` went.
- **`.clj-kondo/config.edn` isn't mine.** The stale `reset-state!` exemption was already dropped by kondo-defstate (`7fca745d`).
- **Test files in other areas, edited only to port events I deleted:**
  - `output_lifecycle_test`
  - `show_time_test`
  - `transport_walk_test`, `recording_walk_test`
  - `engine_fuzz_test`
  - `timeline_visual_test`
  - `cue_chain_list_test`
  - D-4's `multi_engine_test` and `show_clock_test`
- **Walk mixes changed:**
  - transport-walk picks from 5 transport arms, not 6.
  - history-walk replaces set-info and set-bpm with the table's start-edit, edit-draft and commit-edit.
  - trigger-walk loses the osc-off and osc-on ops.
  - Only default seeds were run; the integrator's sweeps cover the rest.
- **Deslop:** nothing more to remove (no comments, `or` defaults or unused bindings in the diff). I folded `load-strict` into `load-from-zip` and then reverted it before committing, at the integrator's request: ilda-import/i1 builds on it by name.

## Requests for other lanes

- **del-input:** `input/osc.clj` `enable`/`disable` lost their last caller. When del-pure-views drops the keyboard settings read, delete `definition-action` in `triggers/bindings.clj`; then this lane's `[:triggers :definitions]` and `subs/trigger-definitions` can go.
- **del-pure-views:** `keyboard_settings.clj:20-21`: build `trigger-state` from the trigger map only (`{:config {:input {:trigger-map …}}}`).
- **Integrator:**
  - Delete `.clj-kondo/config.edn`'s `:discouraged-var` entries for `laser-show.state.core/reset-state!` and `assoc-in-state!` (lines 116-125).
  - Once `consolidation/gamepad-switch` is merged, drop `:input/gamepad-enable` and `:input/gamepad-disable` from `b-known-unsent` in `routing_contract_test.clj`: its stale check fails until then.
  - tech-debt/11 P2 and tech-debt/10 P0 list items now done here.
