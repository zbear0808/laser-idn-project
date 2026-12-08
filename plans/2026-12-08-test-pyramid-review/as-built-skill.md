# As built: the test-pyramid skill

**Status:** Done (2026-12-08)   **Branch:** `test-pyramid-review/skill` from `test-pyramid-review/review` @ 078d162f. Not merged, not pushed.

## What it is

- `.agents/skills/test-pyramid/SKILL.md`: when to run the scripts, how to read each column, how to judge a row (convert / shrink to wiring / delete as redundant / keep), the don't-flag list, and how to fan the judging out to `reviewer` agents as a review-plan lens.
- `scripts/test_pyramid.clj` (alias `:test-pyramid`, the same kondo as `:callgraph`), five commands:
  - `tests`: each deftest with machinery markers (UI helpers, `start-test!`, `dispatch!`/`flush!`, the show clock, the output runtime, threads, `Thread/sleep`, timed `deref`, `wait-for!`, sockets, files, `with-redefs`), scored seconds × the pure share of the src vars it reaches (event types named after `:event/type` count as pure), with its leads.
  - `leads`: pure fns that only machinery tests reach: no direct test caller, and no machinery-free test within two fn calls (`:unit-depth`; a def between costs none). Scored lines × those tests' seconds.
  - `impure`: src fns with markers, scored (lines + 3 × pure callees) / (marker lines + impure callees) × the heaviest kind's weight × log2 (2 + slow seconds), halved when a test calls the fn directly.
  - `why`: a var's markers, or the call path to the nearest marked var. `check`: config names the tree no longer defines (none today).
  - `--times` file or folder (CI's `test-times-*`, each test's slowest), `--format text|edn`, `--limit`, `--all` (adds don't-flag rows with the reason: `^:timing`, `^:performance`, `^:os-specific` on the var or its ns, the safety stage, the IDN oracles, the output walk, the scorecard).
- `scripts/test_pyramid.edn`: every marker table, weight and stop. `scripts/callgraph.clj` now exposes `analysis-options`, `analyse`'s options argument, `var-id`, `load-id`, `holder` and `user-of`, which the new script reuses (no copies).
- Fixture `test-resources/test-pyramid-fixture/` and `scripts/test_pyramid_test.clj` (13 tests); a CI step after callgraph's; the comment rule covers the fixture; AGENTS.md lists the skill and the fixture.

## Commits

- `1ed7c3ca` feat(scripts): test_pyramid.clj ranks machinery tests over pure logic, impure fns and pure leads only long tests reach
- `11fb6129` feat(scripts): test-pyramid check lists the config's names the tree no longer defines
- `da6eae58` docs(skills): test-pyramid skill …; AGENTS.md lists it
- `21620af6` fix(scripts): test-pyramid reads a namespace's metadata for its tests' don't-flag reason
- `a8f74091` fix(scripts): … a machinery-free test covers only what it calls and :unit-depth calls on
- `75fdef1d` fix(scripts): … stops a test's reach at each domain's handle, … a def between costing none
- `393dcc9b` refactor: deslop test-pyramid-review/skill

## Tests run

- `clj -X:test-pyramid test-pyramid-test/run`: 13 tests, 39 assertions, green. Red runs: the ns-metadata fix failed first (`fx.os-test/os-clock-test` had no reason, 1 failure); the unit-depth fix failed first (`deep-c` not a lead, 3 failures). The first commit's tests were written beside the exploratory code on the real tree, not before it.
- `clj -X:callgraph callgraph-test/run`: 11 tests green after the refactor.
- `clj -M:mac-arm:test -n laser-show.docs-test -n laser-show.comments-test`: 14 tests, 100 assertions, green.
- `clj -M:kondo --lint src test scripts --parallel --fail-level warning`: 0 errors, 0 warnings. No type-hinted dir touched, so no reflection run.
- Determinism: two separate JVM runs of `tests`, `impure`, `leads` (text, `--limit 0`) and `tests`, `impure` (`--format edn`) on the real tree are byte-identical. Each run is about 15 s (kondo's analysis is most of it).

## Top 20 on the real tree

Times: master's green run 48007269405 (`test-results/ci-times/`, copied from `../test-pyramid-review`). Names drop `laser-show.`.

### `clj -M:test-pyramid tests --times test-results/ci-times`

| # | score | s | test | file:line | machinery | reach p/i | events | leads |
|---|---|---|---|---|---|---|---|---|
| 1 | 5.42 | 5.42 | `ui-test.zone-patterns-test/locked-pattern-controls-and-pad-timing-show-applied-values-test` | `test/laser_show/ui_test/zone_patterns_test.clj:462` | clock:4 events:9 sleep:2 thread:1 ui:85 wait:21 | 15/0 | 4 |  |
| 2 | 5.14 | 5.14 | `ui-test.step-grid-test/intra-cell-motion-dispatches-nothing-test` | `test/laser_show/ui_test/step_grid_test.clj:309` | clock:2 events:5 redefs:1 sleep:1 thread:1 ui:26 wait:9 | 14/0 | 3 |  |
| 3 | 4.70 | 4.70 | `ui-test.timeline-editor-test/inspector-numbers-apply-on-focus-loss-and-put-back-refusals-test` | `test/laser_show/ui_test/timeline_editor_test.clj:1012` | clock:4 events:7 sleep:2 thread:1 ui:73 wait:19 | 1/0 | 3 |  |
| 4 | 4.43 | 4.43 | `ui-test.vibes-test/locked-vibe-options-and-name-show-applied-values-test` | `test/laser_show/ui_test/vibes_test.clj:507` | clock:4 events:3 sleep:2 thread:1 ui:75 wait:20 | 0/0 | 1 |  |
| 5 | 4.23 | 4.23 | `ui-test.zone-patterns-test/locked-numeric-controls-show-applied-values-test` | `test/laser_show/ui_test/zone_patterns_test.clj:555` | clock:4 events:6 sleep:2 thread:1 ui:71 wait:17 | 12/0 | 3 |  |
| 6 | 3.72 | 3.72 | `ui-test.zone-groups-tab-test/locked-member-boxes-reflect-the-rig-test` | `test/laser_show/ui_test/zone_groups_tab_test.clj:122` | clock:4 events:4 sleep:3 thread:1 ui:52 wait:14 | 1/0 | 1 |  |
| 7 | 3.42 | 7.12 | `backend.output-lifecycle-test/busy-open-says-in-use-test` | `test/laser_show/backend/output_lifecycle_test.clj:1072` | sleep:3 socket:10 thread:1 | 20/24 | 2 |  |
| 8 | 3.22 | 3.22 | `ui-test.perform-test/audience-indicators-follow-the-checkbox-test` | `test/laser_show/ui_test/perform_test.clj:550` | clock:4 events:1 sleep:2 thread:1 ui:63 wait:9 | 20/0 | 0 |  |
| 9 | 3.16 | 3.16 | `ui-test.modulator-editor-test/inactive-modulator-field-stores-a-typed-number-test` | `test/laser_show/ui_test/modulator_editor_test.clj:195` | clock:2 events:4 sleep:1 thread:1 ui:38 wait:10 | 0/0 | 2 |  |
| 10 | 3.11 | 3.11 | `ui-test.zones-test/zone-maps-section-edits-a-map-test` | `test/laser_show/ui_test/zones_test.clj:448` | clock:4 events:3 sleep:2 thread:1 ui:77 wait:20 | 0/0 | 2 |  |
| 11 | 3.09 | 3.09 | `ui-test.zone-patterns-test/locked-keyframe-settings-show-applied-values-test` | `test/laser_show/ui_test/zone_patterns_test.clj:617` | clock:4 events:6 sleep:2 thread:1 ui:59 wait:15 | 12/0 | 3 |  |
| 12 | 3.00 | 3.44 | `ui-test.timeline-editor-test/timeline-headers-align-with-lanes` | `test/laser_show/ui_test/timeline_editor_test.clj:314` | clock:2 events:5 sleep:1 thread:1 ui:33 wait:9 | 63/10 | 3 | timeline.model/covered? timeline.model/normalize-spans |
| 13 | 2.98 | 2.98 | `ui-test.rekordbox-import-test/import-xml-fixture-creates-shows` | `test/laser_show/ui_test/rekordbox_import_test.clj:62` | clock:4 events:3 sleep:2 thread:1 ui:74 wait:26 | 1/0 | 2 |  |
| 14 | 2.98 | 2.98 | `ui-test.cue-chain-list-test/a-reopened-list-keeps-its-rows-and-deletes-in-its-cell-test` | `test/laser_show/ui_test/cue_chain_list_test.clj:546` | app:1 clock:4 events:4 redefs:1 sleep:2 thread:1 ui:44 wait:10 | 1/0 | 3 |  |
| 15 | 2.82 | 2.82 | `ui-test.timeline-editor-test/inspector-chase-refused-snaps-back-test` | `test/laser_show/ui_test/timeline_editor_test.clj:971` | clock:4 events:1 sleep:4 thread:1 ui:57 wait:18 | 1/0 | 1 |  |
| 16 | 2.71 | 2.71 | `ui-test.projector-drivers-test/lsps-projector-streams-from-the-ui-test` | `test/laser_show/ui_test/projector_drivers_test.clj:596` | clock:7 events:2 sleep:4 socket:14 thread:4 ui:58 wait:14 | 1/0 | 1 |  |
| 17 | 2.71 | 2.71 | `ui-test.modulator-editor-test/keyframe-field-stores-a-typed-number-test` | `test/laser_show/ui_test/modulator_editor_test.clj:216` | clock:2 events:3 sleep:1 thread:1 ui:38 wait:8 | 0/0 | 1 |  |
| 18 | 2.57 | 2.57 | `ui-test.vibes-test/tap-reaction-menu-adds-a-cell-to-the-vibe-test` | `test/laser_show/ui_test/vibes_test.clj:377` | clock:4 events:2 sleep:2 thread:1 ui:61 wait:13 | 0/0 | 1 |  |
| 19 | 2.53 | 2.53 | `ui-test.shows-cdj-views-test/inspector-alignment-nudges` | `test/laser_show/ui_test/shows_cdj_views_test.clj:158` | clock:4 events:2 sleep:2 thread:1 ui:56 wait:12 | 1/0 | 1 |  |
| 20 | 2.49 | 2.49 | `ui-test.shows-cdj-views-test/sync-column-dispatches-set-sync` | `test/laser_show/ui_test/shows_cdj_views_test.clj:122` | clock:4 events:2 redefs:1 sleep:3 thread:1 ui:54 wait:17 | 0/0 | 2 |  |

### `clj -M:test-pyramid impure --times test-results/ci-times`

| # | score | var | file:line | markers | lines | callees p/i | tests | slow s/tests |
|---|---|---|---|---|---|---|---|---|
| 1 | 69.85 | `services.frame-service/cue-render` | `src/laser_show/services/frame_service.clj:347` | deref:1 | 58 | 12/0 | 1+9 | 1.95/11 |
| 2 | 68.00 | `views.components.midi-settings/midi-settings-section` | `src/laser_show/views/components/midi_settings.clj:57` | dispatch:1 | 106 | 10/1 | 0+1 | 0.00/0 |
| 3 | 63.93 | `idn.hello/wrap-channel-message` | `src/laser_show/idn/hello.clj:241` | hidden-state:1 mutate:1 | 25 | 2/0 | 10+2 | 15.44/31 |
| 4 | 63.64 | `animation.show-time/active-runs` | `src/laser_show/animation/show_time.clj:602` | deref:1 hidden-state:1 | 42 | 5/0 | 20+3 | 2.70/27 |
| 5 | 54.79 | `state.serialization/load-strict` | `src/laser_show/state/serialization.clj:113` | io:1 | 27 | 3/0 | 0+1 | 0.87/39 |
| 6 | 53.47 | `input.link/open-query!` | `src/laser_show/input/link.clj:191` | socket:1 | 16 | 1/0 | 0+0 | 5.03/20 |
| 7 | 48.13 | `idn.driver/open` | `src/laser_show/idn/driver.clj:34` | clock:1 | 26 | 3/2 | 0+3 | 15.44/31 |
| 8 | 47.22 | `output.lsps/open` | `src/laser_show/output/lsps.clj:125` | socket:1 | 30 | 4/1 | 0+2 | 2.75/13 |
| 9 | 44.53 | `output.driver/register!` | `src/laser_show/output/driver.clj:112` | hidden-state:1 mutate:1 | 14 | 1/0 | 16+1 | 35.76/50 |
| 10 | 43.25 | `backend.multi-engine/show-frame` | `src/laser_show/backend/multi_engine.clj:166` | hidden-state:1 | 27 | 5/3 | 0+3 | 15.38/72 |
| 11 | 42.86 | `events.handlers.input-mapper/process-input-event!` | `src/laser_show/events/handlers/input_mapper.clj:62` | deref:2 hidden-state:1 | 26 | 7/1 | 0+6 | 4.66/13 |
| 12 | 42.00 | `views.components.visual-editors.timeline-editor/toolbar` | `src/laser_show/views/components/visual_editors/timeline_editor.clj:710` | dispatch:1 | 128 | 13/4 | 0+6 | 0.39/2 |
| 13 | 41.24 | `input.router/dispatch!` | `src/laser_show/input/router.clj:66` | deref:1 hidden-state:1 | 14 | 1/0 | 59+0 | 26.87/52 |
| 14 | 38.87 | `common.worker/stop!` | `src/laser_show/common/worker.clj:92` | thread:1 | 21 | 0/0 | 5+0 | 11.01/45 |
| 15 | 38.09 | `idn.hello/enumerate-device-services` | `src/laser_show/idn/hello.clj:592` | socket:1 | 51 | 3/3 | 0+3 | 3.81/10 |
| 16 | 37.12 | `idn.driver/should-resend-config?` | `src/laser_show/idn/driver.clj:72` | deref:1 | 6 | 2/0 | 0+1 | 15.44/31 |
| 17 | 36.03 | `output.driver/with-loader` | `src/laser_show/output/driver.clj:419` | thread:1 | 14 | 0/0 | 2+0 | 33.45/64 |
| 18 | 36.01 | `animation.modulator-registry/register-modulator!` | `src/laser_show/animation/modulator_registry.clj:56` | hidden-state:1 mutate:1 | 46 | 2/0 | 3+0 | 0.61/1 |
| 19 | 36.00 | `animation.effects/mod-context` | `src/laser_show/animation/effects.clj:253` | deref:1 | 5 | 2/0 | 0+1 | 18.58/99 |
| 20 | 35.57 | `animation.effects/register-effect!` | `src/laser_show/animation/effects.clj:74` | hidden-state:1 mutate:1 | 42 | 3/0 | 12+1 | 0.63/6 |

### `clj -M:test-pyramid leads --times test-results/ci-times`

| # | score | s | var | file:line | lines | tests | slowest |
|---|---|---|---|---|---|---|---|
| 1 | 367.12 | 22.94 | `timeline.model/normalize-spans` | `src/laser_show/timeline/model.clj:383` | 16 | 135 | `ui-test.timeline-editor-test/timeline-headers-align-with-lanes` |
| 2 | 167.96 | 27.99 | `backend.streaming-engine/busy-message` | `src/laser_show/backend/streaming_engine.clj:293` | 6 | 57 | `backend.output-thumbnail-test/old-return-cannot-revive-a-retired-session-test` |
| 3 | 163.67 | 9.09 | `timeline.model/quantize-item` | `src/laser_show/timeline/model.clj:781` | 18 | 13 | `ui-test.takes-test/press-mark-selects-and-deletes-test` |
| 4 | 132.11 | 33.03 | `common.timing/nanos->micros` | `src/laser_show/common/timing.clj:58` | 4 | 77 | `backend.output-thumbnail-test/old-return-cannot-revive-a-retired-session-test` |
| 5 | 118.13 | 7.38 | `views.components.applied-value/native-property` | `src/laser_show/views/components/applied_value.clj:73` | 16 | 16 | `ui-test.applied-value-test/spinner-shows-the-applied-value-test` |
| 6 | 111.98 | 27.99 | `backend.streaming-engine/thread-name` | `src/laser_show/backend/streaming_engine.clj:468` | 4 | 57 | `backend.output-thumbnail-test/old-return-cannot-revive-a-retired-session-test` |
| 7 | 111.98 | 27.99 | `output.driver/cut-status-string` | `src/laser_show/output/driver.clj:374` | 4 | 57 | `backend.output-thumbnail-test/old-return-cannot-revive-a-retired-session-test` |
| 8 | 109.92 | 6.47 | `output.driver/sanitize-status` | `src/laser_show/output/driver.clj:401` | 17 | 7 | `backend.output-thumbnail-test/old-return-cannot-revive-a-retired-session-test` |
| 9 | 97.94 | 32.65 | `backend.streaming-engine/id-name` | `src/laser_show/backend/streaming_engine.clj:464` | 3 | 60 | `backend.output-lifecycle-test/drain-during-a-slow-stop-closes-every-session-test` |
| 10 | 96.99 | 6.47 | `output.driver/plain-edn` | `src/laser_show/output/driver.clj:385` | 15 | 7 | `backend.output-thumbnail-test/old-return-cannot-revive-a-retired-session-test` |
| 11 | 92.91 | 18.58 | `animation.effects/nan-keyframe-step` | `src/laser_show/animation/effects.clj:223` | 5 | 99 | `backend.output-thumbnail-test/old-return-cannot-revive-a-retired-session-test` |
| 12 | 84.74 | 28.25 | `backend.streaming-engine/default-duration-us` | `src/laser_show/backend/streaming_engine.clj:268` | 3 | 58 | `backend.output-thumbnail-test/old-return-cannot-revive-a-retired-session-test` |
| 13 | 84.74 | 28.25 | `backend.streaming-engine/duration?` | `src/laser_show/backend/streaming_engine.clj:275` | 3 | 58 | `backend.output-thumbnail-test/old-return-cannot-revive-a-retired-session-test` |
| 14 | 83.98 | 27.99 | `backend.streaming-engine/reopen?` | `src/laser_show/backend/streaming_engine.clj:318` | 3 | 57 | `backend.output-thumbnail-test/old-return-cannot-revive-a-retired-session-test` |
| 15 | 78.89 | 5.64 | `state.migration/old-effect` | `src/laser_show/state/migration.clj:62` | 14 | 73 | `services.open-sweep-test/every-saved-number-made-bad-keeps-the-clock-running-test` |
| 16 | 74.33 | 18.58 | `animation.effects/nan-param-step` | `src/laser_show/animation/effects.clj:218` | 4 | 99 | `backend.output-thumbnail-test/old-return-cannot-revive-a-retired-session-test` |
| 17 | 71.87 | 8.98 | `timeline.recording/run-offsets` | `src/laser_show/timeline/recording.clj:632` | 8 | 44 | `events.trigger-walk-test/trigger-layer-invariants-hold-test` |
| 18 | 62.48 | 1.79 | `views.components.visual-editors.rotate-canvas/draw-angle-marks` | `src/laser_show/views/components/visual_editors/rotate_canvas.clj:59` | 35 | 7 | `views.child-context-retention-test/unchanged-child-props-still-track-selection-and-groups-test` |
| 19 | 60.16 | 3.01 | `views.components.parameter-controls/color-channel` | `src/laser_show/views/components/parameter_controls.clj:252` | 20 | 9 | `ui-test.color-picker-test/picker-sends-a-plain-colour-and-shows-what-applies-test` |
| 20 | 56.49 | 28.25 | `backend.streaming-engine/transfers?` | `src/laser_show/backend/streaming_engine.clj:272` | 2 | 58 | `backend.output-thumbnail-test/old-return-cannot-revive-a-retired-session-test` |


## Against the hand review (`../test-pyramid-review/plans/2026-12-08-test-pyramid-review/01`–`05`, `00-overview.md`)

**Ranked high:**
- 01 F3 (the show-lock refusal family, ~35 s): 6 of its 12 tests are in `tests`' top 15 (`zone-patterns` :462 #1, :555 #5, :617 #11; `vibes` :507 #4; `zone-groups-tab` :122 #6; `timeline-editor` :971 #15), `rig-strip` :417 #22, and `applied-value/native-property` is lead #5 (01: its only direct test covers a spinner).
- 01 F2 (`intra-cell-motion-dispatches-nothing-test`) #2; 01 F4 (bad text through fields) `inspector-numbers-apply…` #3, `inactive-modulator-field…` #9, `keyframe-field…` #17.
- 02 F5 (`busy-open-says-in-use-test`, 7.1 s) #7 in `tests`, and its pure core `busy-message` is lead #2. 02 F3/04 F2 (`sanitize-status`, `cut-status-string`, `plain-edn`, no direct test) are leads #8, #7, #10. 02 F10 `aligning?` is lead #28.
- 04 F9/02 S3 `should-resend-config?` is `impure` #16; 05 F3 (show time's runtime in a pure dir) `active-runs` #4; 05 F7 (views that dispatch; the MIDI filter bug) `midi-settings-section` #2 and the timeline editor's `toolbar` #12.
- 03 F2 (rig writer): `rig-store/unreadable-notice` lead #51.

**Ranked low or missed, and why:**
- `^:os-specific` tests are left out by default (the brief's rule), but 01's top savings are os-specific: F1 (detail-height drags) is #1–#2 with `--all`, F5 (clipboard) #5 and #9, F7 `hidden-bank-preview` #13. F6 `cells-grow` (#721) and F8 `install-button` (#726) reach no src and name no event, so their share is 0. *Owner question below.*
- 02/03's timing findings (F6 discovery's 3 s default #31, F7 rig writer #246, F11 #177, F13's `^:const` waits) are slow because of a constant, not a pure fn: the scripts can show `sleep`/`wait` markers but not that a timeout was left at its default. SKILL.md says such a row is a shrink.
- `impure` ranks 04 F1 `engine-status` #80 and `stuck?` #81, `streaming-loop` #104, `check-beat!` #144, `poll-driver-status!` #149, 05 F4 `load-rig` #361, F9 `body-dragged!` #334, `tick!` #530: many markers (the loop, `tick!`) or a direct test halve them. The formula favours one marker in much logic; the reviewers also value fns whose shell is wide. Their slow seconds (31.7 s for `engine-status`) show in `slow s`.
- Views reached only by clicks (01 S1 `link-sync-button`, S3 the pad tooltips, S4 `read-payload`, 05 F5 the canvas callbacks): a click goes through an event map, so no test reaches them in the graph. `now-text`, `chip-tooltip`, `cycle-tooltip` are leads, but at #373–#380.
- 03 F4 `takes?`: reached only through `input/handle`, which is now a stop, so no machinery test reaches it. 01 F4 `parse-port`: `osc-settings-test` calls the view that calls it, so it counts as covered (01 says no unit test of the parse itself).
- 05 F1/F2 (`random-uuid` in handlers and `timeline/`) are all in `impure`, but weighted 0.25 and mostly tested directly, so below #180: they make tests unequal, not long.

**Tuned while comparing:** namespace metadata for don't-flag; the allocation scorecard as don't-flag; `deref` and timed `deref` markers (found `should-resend-config?`); a fn name ending in `!` as a marker (dropped `draw-lines!`-style leads); unit cover to two fn calls with each domain's `handle` a stop (found `aligning?`; `generate-star` no longer a false lead); the marker sources themselves (`get-raw-state`) out of `impure`.

## Deviations

- Five commands, not two: `leads` turned out the sharpest view of (b) "lacks a direct unit test", `why` explains a row, `check` keeps the config honest.
- `scripts/callgraph.clj` gained public fns and `analyse` an options argument, so both scripts share one analysis path. `callgraph-test` is unchanged and green.
- `test/laser_show/test_support/source_comments.clj` (`roots`) now names the new fixture, so the comment rule covers it.

## Left / owner questions

- Should `^:os-specific` stay don't-flag? 01 shows those tests carry the biggest savings (macOS runs them at ~4× Linux), and most of them check a gesture's decision, not the OS. Dropping it from `:dont-flag :test-meta` is one line.
- `impure`'s weights are a judgment call; the reviewers' wide shells (`engine-status`, the streaming loop) sit near #100. A `--sort slow` option, or folding `slow s` in harder, would lift them.
- Event types count as pure only by name; mapping each to its handler fn would let `tests` show the handler as a lead.
