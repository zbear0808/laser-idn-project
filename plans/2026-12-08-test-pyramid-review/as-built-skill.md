# As built: the test-pyramid skill

**Status:** Done (2026-12-08, round 2 after the owner's answers)   **Branch:** `test-pyramid-review/skill` from `test-pyramid-review/review` @ 078d162f. Not merged, not pushed.

## What it is

- `.agents/skills/test-pyramid/SKILL.md`: when to run the scripts, how to read each column, how to judge a row (convert / shrink to wiring / delete as redundant / keep), the don't-flag list, and how to fan the judging out to `reviewer` agents as a review-plan lens.
- `scripts/test_pyramid.clj` (alias `:test-pyramid`, the same kondo as `:callgraph`), five commands:
  - `tests`: each deftest with machinery markers (UI helpers, `start-test!`, `dispatch!`/`flush!`, the show clock, the output runtime, threads, `Thread/sleep`, timed `deref`, `wait-for!`, sockets, files, `with-redefs`), scored seconds × the pure share of the src vars it reaches (event types named after `:event/type` count as pure), with its leads.
  - `leads`: pure fns that only machinery tests reach: no direct test caller, and no machinery-free test within two fn calls (`:unit-depth`; a def between costs none). Scored lines × those tests' seconds.
  - `impure`: src fns with markers, scored (lines + 3 × pure callees) / (marker lines + impure callees) × the heaviest kind's weight × (1 + slow seconds / 3), halved when a test calls the fn directly. Slow seconds count unmarked machinery tests only.
  - `why`: a var's markers, or the call path to the nearest marked var. `check`: config names the tree no longer defines (none today).
  - `--times` file or folder (CI's `test-times-*`, each test's slowest), `--format text|edn`, `--limit`, `--all` (adds don't-flag rows with the reason: `^:timing`, `^:performance` on the var or its ns, the safety stage, the IDN oracles, the output walk, the scorecard). `^:os-specific` tests are shown by default, with a `mark` column.
- `scripts/test_pyramid.edn`: every marker table, weight and stop. `scripts/callgraph.clj` now exposes `analysis-options`, `analyse`'s options argument, `var-id`, `load-id`, `holder` and `user-of`, which the new script reuses (no copies).
- Fixture `test-resources/test-pyramid-fixture/` and `scripts/test_pyramid_test.clj` (13 tests, 42 assertions); a CI step after callgraph's; the comment rule covers the fixture; AGENTS.md lists the skill and the fixture.

## Commits

- `1ed7c3ca` feat(scripts): test_pyramid.clj ranks machinery tests over pure logic, impure fns and pure leads only long tests reach
- `11fb6129` feat(scripts): test-pyramid check lists the config's names the tree no longer defines
- `da6eae58` docs(skills): test-pyramid skill …; AGENTS.md lists it
- `21620af6` fix(scripts): test-pyramid reads a namespace's metadata for its tests' don't-flag reason
- `a8f74091` fix(scripts): … a machinery-free test covers only what it calls and :unit-depth calls on
- `75fdef1d` fix(scripts): … stops a test's reach at each domain's handle, … a def between costing none
- `393dcc9b` refactor: deslop test-pyramid-review/skill
- `5f836876`, `5244e143` plans: this note

After the owner's answers (round 2):
- `415a7b60` feat(scripts): test-pyramid shows ^:os-specific tests with a mark, and weighs impure fns by 1 + slow seconds / 3
- `5afda098` docs(skills): test-pyramid: ^:os-specific rows shown with a mark and judged, impure's seconds factor 1 + slow s / 3

## Tests run

- `clj -X:test-pyramid test-pyramid-test/run`: 13 tests, 39 assertions, green. Red runs: the ns-metadata fix failed first (`fx.os-test/os-clock-test` had no reason, 1 failure); the unit-depth fix failed first (`deep-c` not a lead, 3 failures). The first commit's tests were written beside the exploratory code on the real tree, not before it.
- Round 2, red first: the mark and the slow weighting failed 7 assertions (no `:mark` on `fx.os-test/os-clock-test`, no mark column, and the new fixture fn `fx.wide/summary` (more logic, no slow cover) still above `fx.core/stamp` (3 s of slow cover)). Then a second red, 2 failures: a marked test's seconds still weighed `fx.core/lookup`. Green after: 13 tests, 42 assertions.
- `clj -X:callgraph callgraph-test/run`: 11 tests green after the refactor.
- `clj -M:mac-arm:test -n laser-show.docs-test -n laser-show.comments-test`: 14 tests, 100 assertions, green (both rounds).
- `clj -M:kondo --lint src test scripts --parallel --fail-level warning`: 0 errors, 0 warnings (both rounds). No type-hinted dir touched, so no reflection run.
- Determinism: two separate JVM runs of `tests`, `impure`, `leads` (text, `--limit 0`) and `tests`, `impure` (`--format edn`) on the real tree are byte-identical (checked again after round 2). Each run is about 15 s (kondo's analysis is most of it).

## Top 20 on the real tree

Times: master's green run 48007269405 (`test-results/ci-times/`, copied from `../test-pyramid-review`). Names drop `laser-show.`.

### `clj -M:test-pyramid tests --times test-results/ci-times`

`^:os-specific` tests now show. Their `secs` is their slowest OS's (macOS, about 4× Linux), so they fill the top: 18 of 20.

| # | score | s | test | file:line | machinery | reach p/i | events | mark | leads |
|---|---|---|---|---|---|---|---|---|---|
| 1 | 34.86 | 34.86 | `ui-test.timeline-editor-test/timeline-cell-switch-keeps-detail-height` | `test/laser_show/ui_test/timeline_editor_test.clj:554` | clock:4 events:1 sleep:2 thread:1 ui:51 wait:12 | 1/0 | 1 | ^:os-specific |  |
| 2 | 21.06 | 21.06 | `ui-test.timeline-editor-test/timeline-detail-height-survives-reopen` | `test/laser_show/ui_test/timeline_editor_test.clj:537` | clock:2 events:3 sleep:1 thread:1 ui:41 wait:13 | 1/0 | 3 | ^:os-specific |  |
| 3 | 20.97 | 20.97 | `ui-test.dialogs-test/undo-shortcut-works-in-every-editor-dialog-test` | `test/laser_show/ui_test/dialogs_test.clj:229` | clock:2 events:3 sleep:1 thread:1 ui:28 wait:8 | 13/0 | 9 | ^:os-specific |  |
| 4 | 11.59 | 11.59 | `ui-test.clipboard-test/paste-button-and-shortcut-agree-test` | `test/laser_show/ui_test/clipboard_test.clj:257` | clock:4 events:11 sleep:3 thread:1 ui:44 wait:10 | 0/0 | 8 | ^:os-specific |  |
| 5 | 10.05 | 10.05 | `ui-test.shows-tab-test/keys-in-table-test` | `test/laser_show/ui_test/shows_tab_test.clj:255` | clock:4 events:1 sleep:2 thread:1 ui:71 wait:17 | 1/0 | 0 | ^:os-specific |  |
| 6 | 9.40 | 10.44 | `ui-test.takes-test/click-a-lane-comps-into-the-main-range-test` | `test/laser_show/ui_test/takes_test.clj:153` | clock:2 events:4 sleep:1 thread:1 ui:39 wait:13 | 176/20 | 3 | ^:os-specific | timeline.model/clips-span timeline.model/covered? |
| 7 | 8.60 | 8.60 | `ui-test.cue-chain-list-test/a-right-click-selects-its-row-in-each-platforms-order-test` | `test/laser_show/ui_test/cue_chain_list_test.clj:290` | clock:4 events:4 sleep:2 thread:1 ui:51 wait:8 | 0/0 | 2 | ^:os-specific |  |
| 8 | 8.52 | 8.52 | `ui-test.clipboard-test/lists-refuse-each-others-items-test` | `test/laser_show/ui_test/clipboard_test.clj:389` | clock:4 events:5 sleep:2 thread:1 ui:51 wait:16 | 0/0 | 4 | ^:os-specific |  |
| 9 | 7.55 | 8.39 | `ui-test.takes-test/drag-clip-between-lanes-test` | `test/laser_show/ui_test/takes_test.clj:222` | clock:2 events:2 sleep:1 thread:1 ui:37 wait:10 | 176/20 | 1 | ^:os-specific | timeline.model/clips-span timeline.model/covered? |
| 10 | 7.00 | 7.00 | `ui-test.step-grid-test/keys-reach-the-grid-through-its-window-test` | `test/laser_show/ui_test/step_grid_test.clj:631` | clock:4 events:2 sleep:2 thread:1 ui:44 wait:11 | 14/0 | 1 | ^:os-specific | views.keys/node-claims? |
| 11 | 6.65 | 11.46 | `ui-test.timeline-editor-test/hidden-bank-preview-follows-the-gesture-source-test` | `test/laser_show/ui_test/timeline_editor_test.clj:722` | clock:4 events:4 redefs:1 sleep:3 thread:1 ui:80 wait:19 | 3/5 | 4 | ^:os-specific |  |
| 12 | 6.41 | 6.41 | `ui-test.step-grid-test/keyboard-moves-and-toggles-test` | `test/laser_show/ui_test/step_grid_test.clj:402` | clock:2 events:2 sleep:1 thread:1 ui:35 wait:17 | 12/0 | 1 | ^:os-specific |  |
| 13 | 5.81 | 6.46 | `ui-test.takes-test/drag-range-then-enter-comps-test` | `test/laser_show/ui_test/takes_test.clj:127` | clock:2 events:2 sleep:1 thread:1 ui:46 wait:12 | 176/20 | 1 | ^:os-specific | timeline.model/clips-span timeline.model/covered? |
| 14 | 5.79 | 7.62 | `ui-test.projector-drivers-test/driver-status-shows-on-card-test` | `test/laser_show/ui_test/projector_drivers_test.clj:490` | clock:4 events:2 output:2 sleep:5 thread:2 ui:57 wait:11 | 12/4 | 1 | ^:os-specific |  |
| 15 | 5.42 | 5.42 | `ui-test.zone-patterns-test/locked-pattern-controls-and-pad-timing-show-applied-values-test` | `test/laser_show/ui_test/zone_patterns_test.clj:462` | clock:4 events:9 sleep:2 thread:1 ui:85 wait:21 | 15/0 | 4 | - |  |
| 16 | 5.37 | 5.37 | `ui-test.clipboard-test/paste-is-a-maybe-before-the-first-copy-test` | `test/laser_show/ui_test/clipboard_test.clj:323` | clock:4 events:8 sleep:3 thread:1 ui:54 wait:14 | 0/0 | 6 | ^:os-specific |  |
| 17 | 5.19 | 5.19 | `ui-test.cue-chain-list-test/a-right-click-selects-its-row-before-the-menu-test` | `test/laser_show/ui_test/cue_chain_list_test.clj:255` | clock:4 events:3 sleep:2 thread:1 ui:58 wait:12 | 0/0 | 2 | ^:os-specific |  |
| 18 | 5.17 | 5.17 | `ui-test.timeline-editor-test/timeline-drag-clip-commits-once` | `test/laser_show/ui_test/timeline_editor_test.clj:231` | clock:2 events:3 sleep:1 thread:1 ui:36 wait:9 | 1/0 | 3 | ^:os-specific |  |
| 19 | 5.14 | 5.14 | `ui-test.step-grid-test/intra-cell-motion-dispatches-nothing-test` | `test/laser_show/ui_test/step_grid_test.clj:309` | clock:2 events:5 redefs:1 sleep:1 thread:1 ui:26 wait:9 | 14/0 | 3 | - |  |
| 20 | 5.06 | 5.06 | `ui-test.keyboard-trigger-test/modal-windows-do-not-play-cues-test` | `test/laser_show/ui_test/keyboard_trigger_test.clj:311` | clock:2 events:3 sleep:1 thread:1 ui:34 wait:5 | 0/0 | 1 | ^:os-specific |  |

### `clj -M:test-pyramid impure --times test-results/ci-times`

| # | score | var | file:line | markers | lines | callees p/i | tests | slow s/tests |
|---|---|---|---|---|---|---|---|---|
| 1 | 109.83 | `output.driver/register!` | `src/laser_show/output/driver.clj:112` | hidden-state:1 mutate:1 | 14 | 1/0 | 16+1 | 35.76/50 |
| 2 | 95.28 | `idn.hello/wrap-channel-message` | `src/laser_show/idn/hello.clj:241` | hidden-state:1 mutate:1 | 25 | 2/0 | 10+2 | 15.44/31 |
| 3 | 87.23 | `state.core/check-write!` | `src/laser_show/state/core.clj:126` | deref:1 hidden-state:1 thread:1 | 7 | 1/0 | 0+0 | 49.34/254 |
| 4 | 85.04 | `output.driver/with-loader` | `src/laser_show/output/driver.clj:419` | thread:1 | 14 | 0/0 | 2+0 | 33.45/64 |
| 5 | 84.64 | `input.router/dispatch!` | `src/laser_show/input/router.clj:66` | deref:1 hidden-state:1 | 14 | 1/0 | 59+0 | 26.87/52 |
| 6 | 76.14 | `backend.output-errors/report!` | `src/laser_show/backend/output_errors.clj:67` | hidden-state:1 mutate:1 | 15 | 2/1 | 9+1 | 40.51/148 |
| 7 | 71.74 | `idn.driver/open` | `src/laser_show/idn/driver.clj:34` | clock:1 | 26 | 3/2 | 0+3 | 15.44/31 |
| 8 | 68.00 | `views.components.midi-settings/midi-settings-section` | `src/laser_show/views/components/midi_settings.clj:57` | dispatch:1 | 106 | 10/1 | 0+1 | 0.00/0 |
| 9 | 67.70 | `backend.streaming-engine/record-outcome!` | `src/laser_show/backend/streaming_engine.clj:245` | mutate:1 | 13 | 0/0 | 0+0 | 28.25/58 |
| 10 | 65.35 | `backend.streaming-engine/close-session!` | `src/laser_show/backend/streaming_engine.clj:480` | thread:1 | 16 | 2/3 | 0+1 | 32.65/60 |
| 11 | 64.32 | `backend.multi-engine/show-frame` | `src/laser_show/backend/multi_engine.clj:166` | hidden-state:1 | 27 | 5/3 | 0+3 | 15.38/72 |
| 12 | 63.88 | `state.core/build-initial-state-from-domains` | `src/laser_show/state/core.clj:207` | deref:1 hidden-state:1 | 3 | 0/0 | 0+0 | 60.88/366 |
| 13 | 59.35 | `animation.effects/mod-context` | `src/laser_show/animation/effects.clj:253` | deref:1 | 5 | 2/0 | 0+1 | 18.58/99 |
| 14 | 58.58 | `backend.streaming-engine/await-ready!` | `src/laser_show/backend/streaming_engine.clj:330` | clock:1 thread:1 | 14 | 1/1 | 0+0 | 27.99/57 |
| 15 | 58.15 | `services.frame-service/cue-render` | `src/laser_show/services/frame_service.clj:347` | deref:1 | 58 | 12/0 | 1+9 | 1.95/11 |
| 16 | 57.28 | `backend.streaming-engine/frame-result` | `src/laser_show/backend/streaming_engine.clj:279` | mutate:1 | 13 | 3/0 | 1+0 | 28.25/58 |
| 17 | 56.24 | `dev-config/idn-stream-logging?` | `src/laser_show/dev_config.clj:9` | deref:1 hidden-state:1 | 5 | 0/0 | 0+0 | 30.74/102 |
| 18 | 55.32 | `idn.driver/should-resend-config?` | `src/laser_show/idn/driver.clj:72` | deref:1 | 6 | 2/0 | 0+1 | 15.44/31 |
| 19 | 54.37 | `backend.output-runtime/status` | `src/laser_show/backend/output_runtime.clj:247` | deref:3 hidden-state:3 | 47 | 0/2 | 21+0 | 31.70/27 |
| 20 | 54.16 | `animation.show-time/active-runs` | `src/laser_show/animation/show_time.clj:602` | deref:1 hidden-state:1 | 42 | 5/0 | 20+3 | 2.70/27 |

### `clj -M:test-pyramid leads --times test-results/ci-times`

| # | score | s | var | file:line | lines | tests | slowest |
|---|---|---|---|---|---|---|---|
| 1 | 1136.56 | 71.04 | `timeline.model/normalize-spans` | `src/laser_show/timeline/model.clj:383` | 16 | 145 | `ui-test.takes-test/click-a-lane-comps-into-the-main-range-test` |
| 2 | 955.73 | 53.10 | `timeline.model/quantize-item` | `src/laser_show/timeline/model.clj:781` | 18 | 22 | `ui-test.takes-test/click-a-lane-comps-into-the-main-range-test` |
| 3 | 301.53 | 17.74 | `state.serialization/read-edn-member` | `src/laser_show/state/serialization.clj:82` | 17 | 71 | `ui-test.rig-report-test/report-choose-lasers-opens-the-group-test` |
| 4 | 265.48 | 53.10 | `timeline.model/clips-span` | `src/laser_show/timeline/model.clj:671` | 5 | 22 | `ui-test.takes-test/click-a-lane-comps-into-the-main-range-test` |
| 5 | 212.38 | 53.10 | `timeline.model/descendant-ids` | `src/laser_show/timeline/model.clj:140` | 4 | 22 | `ui-test.takes-test/click-a-lane-comps-into-the-main-range-test` |
| 6 | 206.83 | 17.24 | `state.serialization/entry-bytes` | `src/laser_show/state/serialization.clj:100` | 12 | 45 | `ui-test.rig-report-test/report-choose-lasers-opens-the-group-test` |
| 7 | 167.96 | 27.99 | `backend.streaming-engine/busy-message` | `src/laser_show/backend/streaming_engine.clj:293` | 6 | 57 | `backend.output-thumbnail-test/old-return-cannot-revive-a-retired-session-test` |
| 8 | 159.63 | 17.74 | `state.serialization/utf-8-text` | `src/laser_show/state/serialization.clj:69` | 9 | 71 | `ui-test.rig-report-test/report-choose-lasers-opens-the-group-test` |
| 9 | 159.29 | 53.10 | `timeline.model/remove-lane-items` | `src/laser_show/timeline/model.clj:1039` | 3 | 22 | `ui-test.takes-test/click-a-lane-comps-into-the-main-range-test` |
| 10 | 159.29 | 53.10 | `timeline.model/valid-pass?` | `src/laser_show/timeline/model.clj:800` | 3 | 22 | `ui-test.takes-test/click-a-lane-comps-into-the-main-range-test` |
| 11 | 142.07 | 71.04 | `timeline.model/covered?` | `src/laser_show/timeline/model.clj:467` | 2 | 145 | `ui-test.takes-test/click-a-lane-comps-into-the-main-range-test` |
| 12 | 134.38 | 33.59 | `common.timing/nanos->micros` | `src/laser_show/common/timing.clj:58` | 4 | 78 | `backend.output-thumbnail-test/old-return-cannot-revive-a-retired-session-test` |
| 13 | 121.44 | 15.18 | `state.rig-store/unreadable-notice` | `src/laser_show/state/rig_store.clj:82` | 8 | 22 | `ui-test.rig-report-test/forget-a-laser-from-its-card-test` |
| 14 | 118.13 | 7.38 | `views.components.applied-value/native-property` | `src/laser_show/views/components/applied_value.clj:73` | 16 | 16 | `ui-test.applied-value-test/spinner-shows-the-applied-value-test` |
| 15 | 111.98 | 27.99 | `backend.streaming-engine/thread-name` | `src/laser_show/backend/streaming_engine.clj:468` | 4 | 57 | `backend.output-thumbnail-test/old-return-cannot-revive-a-retired-session-test` |
| 16 | 111.98 | 27.99 | `output.driver/cut-status-string` | `src/laser_show/output/driver.clj:374` | 4 | 57 | `backend.output-thumbnail-test/old-return-cannot-revive-a-retired-session-test` |
| 17 | 109.92 | 6.47 | `output.driver/sanitize-status` | `src/laser_show/output/driver.clj:401` | 17 | 7 | `backend.output-thumbnail-test/old-return-cannot-revive-a-retired-session-test` |
| 18 | 106.19 | 53.10 | `timeline.model/top-level-clips` | `src/laser_show/timeline/model.clj:663` | 2 | 22 | `ui-test.takes-test/click-a-lane-comps-into-the-main-range-test` |
| 19 | 99.65 | 33.22 | `backend.streaming-engine/id-name` | `src/laser_show/backend/streaming_engine.clj:464` | 3 | 61 | `backend.output-lifecycle-test/drain-during-a-slow-stop-closes-every-session-test` |
| 20 | 96.99 | 6.47 | `output.driver/plain-edn` | `src/laser_show/output/driver.clj:385` | 15 | 7 | `backend.output-thumbnail-test/old-return-cannot-revive-a-retired-session-test` |

## Against the hand review (`../test-pyramid-review/plans/2026-12-08-test-pyramid-review/01`–`05`, `00-overview.md`)

Positions after round 2 (round 1's in brackets). `tests` now shows the `^:os-specific` rows, so unmarked tests sit lower than in round 1.

**Ranked high:**
- 01's os-specific findings now lead `tests`: F1 (the detail-height drags) #1 and #2 [hidden], F5 (clipboard) #4, #8 and #16, F7 `hidden-bank-preview` #11.
- 01 F3 (the show-lock refusal family): `zone-patterns` :462 #15 [1], `vibes` :507 #27 [4], :555 #32 [5], `zone-groups-tab` :122 #38 [6]. `applied-value/native-property` is lead #14 [5].
- 01 F2 `intra-cell-motion-dispatches-nothing-test` #19 [2]. 01 F4 `inspector-numbers-apply…` #23 [3].
- 02 F5 `busy-open-says-in-use-test` #47 [7], and its pure core `busy-message` is lead #7 [2]. `sanitize-status` and `cut-status-string` are leads #17 and #16 [8, 7]; `aligning?` #33 [28].
- `impure`, with the heavier seconds weight: 04 F1 `engine-status` #33 [80] and `stuck?` #34 [81]; the streaming loop #47 [104]. The review's one-marker fns stay in the top 30: `midi-settings-section` #8 [2], `should-resend-config?` #18 [16], `active-runs` #20 [4], the timeline toolbar #28 [12].
- 03 F2 (the rig writer): `rig-store/unreadable-notice` is lead #13 [51].

**Ranked low or missed, and why:**
- 01 F6 `cells-grow` (#710) and F8 `install-button` (#715) reach no src and name no event, so their pure share is 0. 01 F4 `port-field-takes-only-a-port-test` is #729 for the same reason.
- 02/03's timing findings (F6 discovery's 3 s default #113, F7 the rig writer, F11, F13's `^:const` waits) are slow because of a constant, not a pure fn. The scripts show their `sleep`/`wait` markers but can't tell that a timeout was left at its default. SKILL.md says such a row is a shrink.
- `impure` still ranks `poll-driver-status!` #149, `check-beat!` #155, `tick!` #229, 05 F4 `load-rig` #351 and F9 `body-dragged!` #317. They have many markers (`tick!`), few slow seconds (`load-rig`, `body-dragged!`: only UI tests reach them, and those are marked or reach nothing), or a direct test halves them.
- Views reached only by clicks (01 S1 `link-sync-button`, S3 the pad tooltips, S4 `read-payload`, 05 F5 the canvas callbacks): a click goes through an event map, so no test reaches them in the graph. `now-text` is lead #116 and `chip-tooltip` #379.
- 03 F4 `takes?` is reached only through `input/handle`, which is a stop. 01 F4 `parse-port`: `osc-settings-test` calls the view that calls it, so it counts as covered.
- 05 F1/F2 (`random-uuid`) are in `impure` but weighted 0.25: they make tests unequal, not long.

**Why marked tests don't weigh `impure`:** with them counted, the macOS seconds of the UI suite lifted infrastructure every UI test passes through (`load-strict` #1, `register-domain!`, `build-initial-state-from-domains`, `drag-drop-cell/data-format`). No seconds factor then lifted `engine-status` while keeping the toolbar and `active-runs` in the top 30 (at :slow-scale 3: `engine-status` #48, the toolbar #45, `active-runs` #36). Without them, :slow-scale 3 meets both (scales 1–8 tried; 3 gave the three output fns the biggest rise with all four one-marker fns ≤ #30). `leads` still counts marked tests: a pure fn that only an os-specific test reaches is a lead for shrinking that test.

**Tuned while comparing:** namespace metadata for don't-flag; the allocation scorecard as don't-flag; `deref` and timed `deref` markers (found `should-resend-config?`); a fn name ending in `!` as a marker (dropped `draw-lines!`-style leads); unit cover to two fn calls with each domain's `handle` a stop (found `aligning?`; `generate-star` no longer a false lead); the marker sources themselves (`get-raw-state`) out of `impure`.

## Deviations

- Five commands, not two: `leads` turned out the sharpest view of (b) "lacks a direct unit test", `why` explains a row, `check` keeps the config honest.
- `scripts/callgraph.clj` gained public fns and `analyse` an options argument, so both scripts share one analysis path. `callgraph-test` is unchanged and green.
- `test/laser_show/test_support/source_comments.clj` (`roots`) now names the new fixture, so the comment rule covers it.

## Left / owner questions

- Answered (round 2): `^:os-specific` is shown with a mark, and `impure` weighs slow seconds harder (above).
- The toolbar is #28, close to the edge. `:slow-scale` is one number in `scripts/test_pyramid.edn` if a later tree moves it.
- Event types count as pure only by name. Mapping each one to its handler fn would let `tests` show the handler as a lead.
