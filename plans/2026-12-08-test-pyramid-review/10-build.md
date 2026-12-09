# Test pyramid: build plan

**Status:** In progress (2026-12-08)   **Last verified against:** `8045f8f9`
**Depends on:** none   **Supersedes:** none   **Related findings:** this folder's `00-overview.md` § 3 (Phases 0–3), 01–05, verify-a/b/c

Paths are under `src/laser_show/` unless they start with `test/`, `scripts/` or `plans/`. Each item's `file:line`s, current behaviour and root cause are in the area report it cites (01–05) and its verdict file; this plan doesn't repeat them, it splits the work.

## Start here

- **Decisions.** The owner answered "do all the changes, run all the tests and merge" on 2026-12-08: all ★ in `00-overview.md` § 5 (D-1 a, D-2 a, D-3 a, D-4 a, D-5 a), and the skill lane's two questions as recommended (show `^:os-specific` rows by default, marked; weigh `impure` by the seconds of the tests that reach a fn).
- **Tier.** Lane `out` touches the engine lifecycle (tier 2, item 4). The tier-2 question: files, add-ons and bridges made before still work, since no driver API, wire format or saved file changes. Its pin is the existing lifecycle, wire and walk tests passing on the old code first and after; no contract moves, so the walk needs no new step. The integrator runs `OUTPUT_WALK_SEEDS=200`.
- **Not here.** Overview Phase 2.9 (tech-debt/02 P1–P4, 09 P1's `run-event`), Phase 3.1 (tech-debt/06, the streaming loop) and Phase 3.3 (tech-debt/05 P1) stay in their plans, whose own owner decisions are still open. D-2 ★ updates those plans in place with this review's recount (integrator, on the integration branch).
- **Next is** the lanes (§ 10), then the integrator's merge and gate.

## 4. Changes per lane

Each item names the overview § 3 item and the report finding with the detail.

**`out`: output runtime and drivers** (overview 0.1, 0.2, 1.4, 1.5, 2.1, 2.2; 02 F1–F5, F8, F9, F13, S1, S2; 04 F1–F3, F9; verify-b)
- Drop `^:const` from `REOPEN_MS`, `STOP_JOIN_MS`, `CLOSE_MS`, `STUCK_MS` (`backend/streaming_engine.clj`, `backend/output_runtime.clj`) and `STATUS_INTERVAL_MS`, with `(long …)` at interop sites; tests rebind them with `with-redefs` (D-1 a). Cover `output_runtime.clj:378` and the fixture that sums them at `test/laser_show/ui_test/projector_drivers_test.clj:560`. One test pins each production value.
- NEW pure `projector-status` over the gathered facts; `engine-status` gathers then calls it; `stuck?` takes `now-ns`. A table test of every status. Keep busy-send and busy-then (the only check that `report-error!` clears `:busy?`), and add an `:opening-since-ns` assertion.
- Direct tables: `driver/sanitize-status` (with the `MAX_STATUS_ENTRIES` cap), `poll-driver-status!` called with no thread, `busy-message` rows 3–4.
- A real `publish-status!` dedupe test (status written into app state with `events/write-state!` between two calls); then delete the write-rate windows at `test/laser_show/backend/output_lifecycle_test.clj:352`, `:405`.
- Delete `engine-wire-test/draw-fps-follows-the-scan-rate-test`; NEW pure `config-due?` out of `should-resend-config?` (`idn/driver.clj:72`), the 6 fps rows as its table, the 60 fps wire row kept.
- Never touched: the sanitize call in `streaming_engine.clj`, `multi_engine.clj`'s safety fns, the walk's faults.

**`evt`: events, state, input, services** (overview 1.2, 1.3, 1.7, 2.7, 2.10, T6, 3.2, 3.4; 03 F1–F4, F7, F8, F11–F13; 02 F6, F7, F10, F11, S4, S5; 04 F5, F6; 05 F4, F10; verify-b, verify-c)
- `slow-discoverer-times-out-test` on `:timeout-ms 200`; the "no answer in N s" text as a NEW pure fn in `output/discovery.clj` with a unit test.
- Rig writer tests on a 100 ms delay; NEW `laser-show.test-support.holds` with `holds-for` (a check that a predicate stays true for a window, polling), replacing the fixed sleeps in those tests.
- Small: `renders-once-per-tick-test`'s sleeps, `rekordbox.read-test` on one `:once` stick, `menu_file_handlers_test`'s duplicate pipeline checks (`:944-946`, `:982-984`), the corrupt-zip table shrunk to one bad zip, the unused `init-state!` fixtures in `grid_handlers_test` and `menu_handlers_test`.
- `app/load-rig`'s decision as a NEW public pure fn in a namespace above `state.history` and `state.rig-file` (not `rig-file`: require cycle), with a unit table (lock → read-only, recovered, `:written-at` nil, zone-group merge); `test/laser_show/ui_test/rig_report_test.clj` shrinks to one banner per cause, without `Thread/sleep 800`.
- Learn's capture rule (`input/learn.clj:54-71`) as pure `fader-step` and public `takes?`, with tables; the 150 ms "nothing captured" waits in `events/handlers/input_test.clj` shrink.
- Link: pure `phase-query`, `beat-offset`, `read-phase-answer` and a direct `aligning?` test out of `check-beat!` (`input/link.clj:248-262`); the no-beat-check, latency and NaN tests convert; the two rows repeating `beat-correction-test` go.
- `tick!` (`services/show_clock.clj:229`) uses its `now-ns` instead of three wall-clock reads.
- Tests for the two debug toggles (`events/handlers/menu.clj:417-429`) and the unreadable-default-show branch (`menu.clj:119`), passing the show in rather than reading the global delay inside the handler.

**`tl`: the timeline editor's UI** (overview 2.3, 2.6, part of 2.8; 01 F1, F4 (`:1012`), S6; 05 F5, F6, F7 (`set-snap`, `device_chain.clj:60`); verify-a F1)
- Detail-panel resize on `ui/fire-drag!` after a probe that the handle takes fired events, plus one short real-mouse drag (~20 px, steps ≤ 2 px) for the hit (D-5 a).
- NEW `laser-show.timeline.canvas-input`: `on-press`, `on-release`, `on-key`, `clip-menu-items`, `on-context-menu`, `count-in-text` moved out of `views/components/visual_editors/timeline_editor.clj`, public, with unit tables; `takes_test` and the timeline key/menu UI tests shrink to one wiring check each (OS-specific shortcuts stay). `timeline_editor.clj` under 1,000 lines.
- `set-snap` and `device_chain.clj:60` return events; the "same value, send nothing" check moves into their handlers.
- The inspector's `:on-commit` fns tested as fns of text; `inspector-numbers-apply-on-focus-loss-and-put-back-refusals-test` keeps one refusal and one apply.
- Painter text as pure fns with tests (`views/components/now_playing.clj:32-51`, `views/tabs/perform.clj:83`), like `countdown-text`.

**`ui-a`: view logic out of components** (overview 1.1, 1.6, part of 2.8, T6; 01 F2, F4–F8, S1–S5; 05 F7–F9; 03 F10; verify-a F2, verify-c F7)
- MIDI channel field as a `commit-field` (D-3 a): any bad or out-of-range channel refuses and puts the text back, blank means all channels; the handler refuses an empty set; on focus loss it commits. Check which numbering the field shows (1–16 or 0–15) and keep it.
- Unit tests for `commit-field`'s put-back (`views/components/commit_field.clj:43-70`) and `parse-port`; one shared number parser for the three copies (05 F8); bad-text UI tests in `modulator_editor_test`, `settings_test`, `toolbar_test` keep one bad text per field.
- The other dispatching callbacks return events (`inline_edit.clj:38-41`, `timeline/header.clj:262-266`, `:322-325`, `visual_editors/custom_param_renderers.clj:417-420`, `dialogs/zone_pattern_editor.clj:70-72`, `midi_settings.clj:132-137`).
- Pure fns with unit tests: `link-button` from `toolbar/link-sync-button`, `now-text` in `vibe_pads`, the pad tooltips in `zone_map_pads` and `pattern_pads`, `paint-event` from `step_grid/body-dragged!`, `payload-of` from `drag_drop_cell/read-payload`, `connection-status`'s decision (`subs.clj:639`).
- UI shrinks: intra-cell motions to 3, `cells-grow` at one size, the clipboard matrix to one agreement per paste path (rows moved to `state/clipboard_test`, `subs_test` where missing), the grid's drop table (`grid_test.clj:645`) to a few fired drops, the add-on install without its refusal and cancel restarts.

**`ui-b`: description tier and the show lock** (overview 2.4, 2.5; 01 F3, F9, F10; verify-a F3)
- NEW `laser-show.test-support.desc`: `render` expands function components on a real context through `:children`, `:content`, `:graphic`, `:tooltip`, `:context-menu`, `:items`, leaving lifecycles and `ext-*` opaque; `by-id` finds one. Its own test pins what stays opaque.
- `applied-control` TestFX tests once per control kind (check box, radio, check menu item, toggle, radio menu item, combo, choice box, colour picker, slider and `gesture/slider`, spinner, text field), and a desc table that every lockable control is wrapped with its address and value (D-4 a).
- The 10 show-lock family tests (01 F3 minus `timeline_editor_test.clj:971` and `shows_tab_test.clj:345`, which are handler refusals) each keep one refusal plus the checks verify-a lists as more than the adapter.
- Render-only tests (01 F9) move to the desc tier, one namespace at a time, one TestFX smoke per tab, except those in `tl`'s files; F10's re-asserted strings go through their pure fns.
- **Open after ui-b** (as-built-ui-b "Skipped"): F10 is not done (`grid_test :169`, `:532`; `vibes_test` reaction menus and checklist; `zone_patterns_test` chip and tooltip text). These F9 vars stay TestFX, each for its reason there: `shows-cdj-views` (the Shows table's Sync cell is now in the lockable-controls table through its cell factory, but the CDJ views' own checks stay), `cue-load`, `step-grid/rows-say-where-they-go`, the Perform meters. A follow-up, not this branch.

## 8. Tests

Each lane names, in its as-built note, each test var it adds, converts, shrinks or deletes; for each deleted or shrunk assertion, the unit test that now holds it and the src change that would make that test fail. Each behaviour change (the MIDI field, `tick!`, a moved "same value" check) is red first.

## 9. Out of scope / alternatives considered

- Engine timings as fields set at construction (D-1 b): explicit, but new `:or` defaults through the runtime; rebinding matches `h/notice-ms` and `rig-store/write-delay-ms`.
- Refactor in place throughout (rule 12): every change keeps its module and moves a decision out of a shell.

## 10. Lanes and merge order

| Lane | Branch | Owns | Focused tests | Merges after |
|---|---|---|---|---|
| skill | `test-pyramid-review/skill` | `scripts/test_pyramid*`, `.agents/skills/test-pyramid/`, its fixture | `clj -X:test-pyramid test-pyramid-test/run`, `callgraph-test` | first |
| out | `test-pyramid/out` | `backend/output_runtime.clj`, `backend/streaming_engine.clj` (not the sanitize call), `output/driver.clj`, `idn/driver.clj`; `test/laser_show/backend/**` (the walk: no fault changes), `output/driver_test`, `idn/driver_test`; the fixture at `ui_test/projector_drivers_test.clj:560` | those namespaces, `projector-drivers-test` UI ns, reflection check | skill |
| evt | `test-pyramid/evt` | `output/discovery.clj`, `state/rig_store.clj`, `app.clj` (`load-rig`), NEW rig-load ns, `input/learn.clj`, `input/link.clj`, `services/show_clock.clj`, `events/handlers/menu.clj`; their tests, `events/core_test`, `menu_*_handlers_test`, `grid_handlers_test` fixtures, `rekordbox/read_test`, `ui_test/rig_report_test`, NEW `test_support/holds.clj` | those namespaces, `rig-report-test` UI ns | out |
| tl | `test-pyramid/tl` | `views/components/visual_editors/timeline_editor.clj`, `…/timeline/{device_chain,inspector}.clj`, NEW `timeline/canvas_input.clj`, `now_playing.clj`, `tabs/perform.clj` painter text; `ui_test/{timeline_editor,takes,timeline_record,now_playing}_test` | those, plus the timeline handler tests | evt |
| ui-a | `test-pyramid/ui-a` | `midi_settings.clj`, `commit_field.clj`, `inline_edit.clj`, `timeline/header.clj`, `custom_param_renderers.clj`, `dialogs/zone_pattern_editor.clj`, `toolbar.clj`, `vibe_pads.clj`, `zone_map_pads.clj`, `pattern_pads.clj`, `step_grid.clj`, `drag_drop_cell.clj`, `subs.clj` (`connection-status`); tests in `ui_test/{settings,modulator_editor,toolbar,step_grid,grid,clipboard,addons_settings}_test` (its vars), `state/clipboard_test`, `subs_test`, their unit tests | those | tl |
| ui-b | `test-pyramid/ui-b` | NEW `test_support/desc.clj`, `views/components/applied_value.clj` tests, `ui_test/applied_value_test`, the F3 tests and F9/F10 tests in `ui_test/{zone_patterns,vibes,rig_strip,zone_groups_tab,projector_drivers,zones,perform,shows_cdj_views,cue_load,step_grid,grid,toolbar}_test` (their vars) | those | ui-a |

Two lanes may edit different vars of one test file (`toolbar_test`, `grid_test`, `step_grid_test`, `projector_drivers_test`): no reformatting, no renamed shared helpers, new helpers named for the lane (`ui-b-…`), so git merges the hunks.

## Found, not built here

- **`output-lifecycle-test/slow-projector-rate-test` (`^:timing`) fails on master too** (77eba258, two runs; and on `test-pyramid/integration`): with a frame provider that takes 250 ms a frame, the IDN driver's configuration arrives about 270-278 ms apart, and the fake DAC's Stream §2.2 rule wants it every 200 or 250 ms. `config-due?` (`idn/driver.clj`) is the same rule as `should-resend-config?` was (review-out): the cadence follows frames, so a source slower than 250 ms a frame can't meet the rule. Tier 2 (wire format): needs its own brief.
- **The Target Zone combo** (`views/components/visual_editors/custom_param_renderers.clj:417`) dispatches `:chain/update-param` from a fn handler with no `applied-control`, which the lockable-controls guard can't see (as-built-fixes). ui-a found nothing reads `:target-zone`: check that first; then wrap it or delete it.
- ui-b's F10, and the F9 tests it skipped, are open (§ 4, as-built-ui-b).

## As built

(Each lane's note: `plans/2026-12-08-test-pyramid-review/as-built-<lane>.md`.)
