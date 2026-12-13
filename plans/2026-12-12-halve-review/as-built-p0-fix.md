# As built: halve review P0, fix round

**Branch:** `halve-review/p0-fix`, base `halve-review/integration` at 63fd5667. Platform mac-arm.
**Input:** `review-p0-devices-tooling.md`, `review-p0-domain.md`, `review-p0-events.md`. Every should-fix and nit in them is fixed, except the two the brief skipped and the one that asked for nothing.

## What changed

| Finding | Fix | Commit |
|---|---|---|
| devices 1: QUICKSTART.md step 4 calls the deleted JFR fns | step 4 deleted; step 3 already gives the `jcmd` route | d6f138cf |
| devices 2: callgraph `:keep` for `service-type-name` | `service-type-name` and `service-type-names` deleted (no caller in src, test or dev), and their `:keep` entry | 73c7dca3 |
| devices 3: output-runtime `status` and ns, timecode-hub `resolve-position`, midi `create-midi-handler` | the facts restored, each docstring within the cap | ba92b15b |
| devices 4: the output-lifecycle test's `:during` timing | nothing to fix: the review says no guarantee is lost | none |
| domain 1: `cue-sheet!`'s lost how-to | moved into `.agents/skills/targeted-ui-testing/SKILL.md` § Frames: master and branch into `debug-output/`, the REPL `require` and calls, the `{:state (rig-shows/open-show "item-zones")}` way without the app, `(System/exit 0)`. "(its docstring says how)" is gone | 0360824d |
| domain 2: `or` defaults in `at-point` | skipped, as briefed (they copy `keyframes/calculate-spatial-position`) | none |
| domain 3: the deleted `compiled-modulators-as-before-test` | NEW `modulation-test/compiled-per-point-modulators-at-their-edges-test`, 14 rows. Before writing it, a scratch script loaded the deleted test's frozen copies from `6ab9c9d8^` and ran them next to today's fns on every row: all equal | a3e949b7 |
| domain 4–7: `update-cue-timing`, `guard` (and `smooth`'s `:samples`), the watchdog ns, `driving` | the facts restored within the cap | 6d5df86d |
| domain 8: `frame_service_test.clj:548`'s `:timing :bpm` | dropped | 8d72edab |
| events 1: `effects` and CLJFX_STATE_MANAGEMENT.md:35,46 | the docstring names the four uncaught effects and points at the doc. The doc's thread table is now one row per effect, with Runs on, Payload and Reply columns, the event-thread effects among them. The Failures paragraph names the four uncaught effects | b873c97f |
| events 2: `defstate projectors` | NEW `docs/OUTPUT_DRIVERS.md` § 1.14, "The projector config", has every field's units, range, default and invariant (OD-10, OD-11, `:status` not saved). The docstring points at it | deea9a15 |
| events 3: `handle-event-pipeline` and `wrap-capture` | both docstrings now list every wrapper (`wrap-lost-update-check`, `with-fresh-learn-id` too) and say why capture sits where it does | b873c97f |
| events 4: `toggle-chase` | the stop is written once. A `:chasing?` intent is always in `:active-cues`, so one `contains?` branch adds the `:chase-stopped` mark when the intent chases and has a `:chase-id`. Same result in every case | c0fe999f |
| events 5: `ref-users` into `routing/refs.clj` | skipped, as briefed | none |
| brief: AGENTS.md Key Documentation | lists `docs/VISUAL_EDITORS.md` | a1971419 |
| (found here) `source_comments.clj`'s three docstrings were over the cap | rewritten within the cap, so `strip-comments --check src test dev scripts` prints nothing | 81327f2b |

No frame, wire byte, saved file, UI text or event changes. The code changes are the deletion of two uncalled vars, `toggle-chase` (the same result in every case) and one test fixture key. No contact sheet was made: nothing under `animation/`, `routing/` or `services/frame_service.clj` changed except docstrings.

## Round 2: review-p0-views-quality.md

Its items 1–6, 8 and 9; item 7 skipped, as briefed.

| Item | Fix | Commit |
|---|---|---|
| 1: `source_comments.clj`'s three long docstrings | done in round 1 | 81327f2b |
| 2: local undo-stack readers | the seven handler tests named in the review, plus `timeline_handlers_test`'s and `zone_groups_handlers_test`'s `let` copies, call `pipeline/undo-depth` and `pipeline/undo-labels`. `ui_test/fixtures.clj`'s pair calls them on `(state/get-raw-state)`. `keyframe_handlers_test`'s `let` copy stays: that test binds its own local `pipeline` fn | fbed669a |
| 3: the MIDI Clock section | on `settings-card/card` with `{:id "midi-clock-settings" :spacing 10}`. A scratch script rendered the old and new section on the initial state with fns replaced by a placeholder: `=` | 6fac0287 |
| 4: `ext-clock-redraw` | NEW `docs/VISUAL_EDITORS.md` § Clock widgets (the three call modes, the 5-arg call, nil and stale snapshots, `:user-data`, redraw! as a var, a throw logged once); the docstring points at it | 81f328eb |
| 5: the deleted clicks' wiring | `timeline-editor-test/toolbar-buttons-send-their-events-test` (`#timeline-add-track`, `#timeline-loop-toggle`) and `projectors-test/an-axis-transform-box-sends-its-param-test` (Mirror X's `:on-change` gives `:chain/update-param` `:mirror-x?`) | 7bac3221 |
| 6: `dialog-stage`, `list-editor`, `slider` props | NEW `docs/VISUAL_EDITORS.md` § Shared components; each docstring points at it | 877123e5 |
| 8: `text` ns docstring | names everything it holds, `cells` among them | 877123e5 |
| 9: AGENTS.md Key Documentation | done in round 1 | a1971419 |

## Checks (Ran)

- Focused tests: `idn.hello-test`, `events.core-test`, `events.shows-handlers-test`, `events.grid-handlers-test`, `events.helpers-test`, `services.frame-service-test`, `animation.modulation-test`, `animation.cue-timing-test`, `animation.fit-guard-test`, `vibes.watchdog-test`, `djlink.decks-test`, `input.timecode-hub-test`, `input.midi-test`, `backend.output-runtime-test`, `docs-test`, `comments-test`: 341 tests, 30,260 assertions, 0 failures. Then `comments-test` and `docs-test` again after the last commit: 15 tests, 0 failures.
- Round 2: the nine handler test namespaces (324 tests, 3,100 assertions), `views.tabs.projectors-test` and `views.components.visual-editors.timeline-editor-test` (11 tests, 61 assertions), and headless UI `midi-clock-settings-test`, `trigger-editor-test` and `color-picker-test` (15 tests, 94 assertions, the last two through fixtures' undo readers): 0 failures.
- `clj -X:callgraph callgraph-test/run`: 12 tests, 0 failures.
- kondo on `src test scripts --fail-level warning`: 0 errors, 0 warnings.
- `clj -M:strip-comments --check src test dev scripts`: no output.
- `clj -M:mac-arm:reflection`: passed, every file at its baseline count.
