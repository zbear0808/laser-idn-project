# Tech-debt review 05: Test debt (test pyramid, slow, flaky, gaps)

**Status:** Review (2026-12-13)   **Last verified against:** `801b24f4`
**Depends on:** none   **Related:** `plans/2026-12-12-halve-review/06-tests-app.md@5257d6b5`, `07-tests-domain.md`, `verify-c.md` (most recent test-line review); `plans/2026-12-04-tech-debt/09-test-suite.md`; `plans/2026-12-07-consolidation-review/06-tests-a.md@5257d6b5`, `07-tests-b.md`; `plans/2026-12-07-survey-followups.md` item 8; `plans/2026-12-03-improvement-review/00-overview.md` (06 #3, #8)

## 1. Summary

I looked at test **time**, not test lines. The halve review (2026-12-12) already lists the line cuts (K1–K3) and they are still open, so this report only points to them. CI times come from the latest green master run, **49232048558**, all 18 `test-times*.tsv` files. With them I ran `clj -M:test-pyramid tests|leads|impure --limit 15`. Each UI shard takes about 150–180 s per OS. Its slowest tests are all `^:os-specific` TestFX tests of 5–10 s each, and they run on all three OSes on every push. The `leads` output names pure timeline-model and text fns that only slow UI tests reach. Two flaky tags remain, down from five in 2026-12. Also open: the output-lifecycle flake is hidden under `^:timing`, 39 test files call `Thread/sleep`, and nothing gates the timing tests.

## 2. Findings

Each finding is marked *Ran* (I ran a command against it) or *Read* (I read the code).

1. **The slowest test is an outlier on macOS: 24 s there, 6.7–7.1 s elsewhere.** Med. *Ran* (it is in three tsv files). `test/laser_show/ui_test/dialogs_test.clj:211` `undo-shortcut-works-in-every-editor-dialog-test` walks every editor dialog in turn: open, edit, ⌘Z, ⇧⌘Z, close. `^:os-specific` makes it run on every OS. The only thing the OS decides here is that the shortcut reaches the focused dialog. That each editor's edit undoes is a fact about the handlers and history, and the history tests pin it already. Action: **shrink**. Keep two OS rows (one text-field dialog, one button-focused dialog). Move the per-editor undo-label and round trip into a table in `events/history_handlers_test`. Saves about 20 s on macOS and about 5 s on each of the other OSes per push. Before cutting, find out why macOS takes 24 s: if it is one dialog's `waited?` timing out, that is a hidden bug.
2. **The `^:os-specific` tests carry pure decisions inside them.** Med. *Ran* (`tests`) and *Read*.
   - `clipboard_test.clj:262` (8.4 s), `:377` (7.1 s) and `:229` (6.0 s) check which lists accept which items, and that the paste button and the shortcut agree. The accept/refuse rule is a pure clipboard-kind check, and only the clipboard and shortcut wiring depend on the OS.
   - `cue_chain_list_test.clj:281` (9.6 s) and `:246` (5.9 s) check the order of right-click and selection per platform. The selection rule can be a pure fn over `[platform event-order]`.
   - `compact_editors_test.clj:342` (9.5 s) checks sizes, which is a real OS concern: keep it.

   Action: **shrink to wiring** for the clipboard and right-click tests (one OS row each), with the rule moved to unit tables. Together they save about 25 s per OS per push.
3. **Timeline automation logic is tested only through TestFX.** Med. *Ran* (`tests` and `leads`). Four `timeline_automation_test.clj` tests (`:268` 7.7 s, `:105` 7.5 s, `:72` 6.6 s, `:225` 6.5 s) reach 84 pure and 11 impure src vars. `leads` ranks `timeline.model/normalize-spans` (`src/laser_show/timeline/model.clj:387`) second: 169 machinery tests and 95 s reach it, and grep finds no test of it by name. Two more `leads` rows are `quantize-item` (`:784`) and `automation/crossed?` (`src/laser_show/timeline/automation.clj:268`, no test names it). Action: add tables for `normalize-timeline-cue` covering the span rules (bad, negative, overlapping and short spans) and for `crossed?`. Then cut the automation UI tests to the gesture → event wiring (halve-review Q06-1 ★). This saves about 15–20 s per OS.
4. **The text generator's `draw` is only reached the long way.** Low. *Ran* (`leads`, top row) and *Read*. `animation/text.clj:105` `draw` is private and 128 tests, 75 s in all, reach it. `test/laser_show/animation/text_test.clj` tests `fold-text` and the layout but not the drawn strokes' scale, spacing or colour within the unit depth. This may be a script false positive, since the generator could be reached through the registry past depth 2. Check that with `clj -M:test-pyramid why`. If it is real, add one point-level example test through the public generator fn.
5. **The output-lifecycle flake is parked under `^:timing`, so CI's unit run never runs it.** High. *Read*. `test/laser_show/backend/output_lifecycle_test.clj:817` `failing-open-is-reported-and-retried-test` was tagged on 2026-12-07 (`plans/2026-12-07-survey-followups.md` item 8: "Remove the tag when this item is fixed"). It is still tagged at `801b24f4`. The tagged test is the only check that a failing open is *reported*, which is the honest-status guarantee. The likely cause is named in that plan: `claim-run!` `forget!`, or `output-errors/clear!` on a restart. A fix touches the streaming engine, so it needs the output walk step and a 200-seed sweep (AGENTS.md).
6. **The timing tests never gate anything.** Med. *Read*. Seven real `^:timing` tests (`engine_wire_test.clj:276`, `output_lifecycle_test.clj:519,543,571`, `streaming_engine_test.clj:294`, `output_runtime_walk_test.clj:584`, `show_clock_test.clj:104`) plus the runner sample. Improvement review 06 #3 (item 0.9: "the timing tests as a report that never gates") is **still open**: nothing schedules them, so 60 fps and Stop's time bound regress silently.
7. **Two flaky tags are left; both hide behaviour rather than infrastructure.** Med. *Ran* (grep). The first is `dialogs_test.clj:261` `question-dialogs-keep-enter-and-escape-test`, tagged `:flaky-windows` and `:flaky-linux` with "Enter cancels a question here", which is a real platform bug (improvement review 06 #8, item 1.11). It is **partly fixed**: five tags in 2026-12-03, two now. The second is `streaming_status_test.clj:215` `^:flaky-mac` `projector-status-says-when-the-scan-rate-limits-the-fps-test`. It reads a live fps against the regex `2[456]\.\d`, which is timing on a loaded mac runner. The fps label comes from a pure status-text fn, so test that fn with a given fps and keep one wiring check that has no fps value in it. The tag can then go.
8. **`Thread/sleep` is used in 39 test files.** Low. *Ran* (grep). kondo bans it in `src/` only. Examples: `ui_test/app_lifecycle_test.clj:57,73,100,134` (50 ms loops), `addons_settings_test.clj:279` (300 ms), `color_picker_test.clj:60` (`settle-ms` + 200), `clipboard_test.clj:86,166`. A fixed sleep is either slack time or a flake. Action: use `ui/wait-for!` or `timing/park-until` where a condition exists, and pass a shorter `settle-ms` in where the test waits out a constant. Then raise kondo's `Thread/sleep` ban to `test/`, with exemptions for the few deliberate FX-busy probes (`clipboard_test.clj:95`).
9. **The comments test pays a 9.8 s tree scan in the unit run.** Low. *Ran* (tsv). `laser-show.comments-test/comment-blocks-only-in-user` takes 9.785 s; the other eight tests in the namespace take ms. The first test to call `breaks` pays for scanning the whole tree. It is the slowest unit test. Option: share the scan with the docs and kondo jobs, or move it to the lint job, where a scan of the tree is expected. Keep the rule.
10. **Line-level test debt from the halve review is still open.** Med. *Read*, spot-checked with grep. K2-1 (about 40 private event runners; `test-support.pipeline/run-event` has no callers in `events/`), K3-1 (a handler contract table), K3-4 (`persistent_test.clj` round trips) and K2-3 (9 `base-state` defs) are all open. I am not repeating their analysis here; see `06-tests-app.md` §2–3.
11. **`with-redefs` appears 360 times in tests, in 15 `events/` test files.** Low. *Ran* (grep). Each one is a sign that an impure seam is hard-wired. The `impure` output shows the same thing from the src side, as in the next finding.
12. **Impure src fns with a large pure share.** Med. *Ran* (`impure`).
    - `input/router.clj:59` `dispatch!` (64 slow tests, 33 s) and `events/handlers/input_mapper.clj:46` `process-input-event!`: a pure route `[router-state input] → events` would let the input tests drop the router atom and `with-redefs`.
    - `timeline/layout.clj:100` `rows`: 52 lines with one deref at `:141`. Pass the value in.
    - `views/components/clock_view.clj:104` `start-timer!`: 50 lines. Separate the frame math from the timer.
    - `timeline/model.clj:1028` `take-op`: 73 lines with two `random-uuid` calls. Inject an id fn so 14 tests (8.6 s) become deterministic unit tests.

## 3. Proposed improvements

**Quick wins (S)**
- Q1. Shrink F1 (the undo-shortcut walk) to two OS rows, with a history table. Files: `ui_test/dialogs_test.clj`, `events/history_handlers_test.clj`. Risk: low, if the new table asserts the undo label and round trip for every editor's edit event.
- Q2. F7 second half: a unit test of the status-text fn for "limited by scan rate", then drop `^:flaky-mac` from `streaming_status_test.clj:215` and remove the fps regex from it. Risk: low.
- Q3. F3 unit tables for `normalize-timeline-cue` spans and `automation/crossed?`. Files: `test/laser_show/timeline/model_test.clj`, `automation_test.clj`. Risk: none (adds tests only).
- Q4. F4: run `clj -M:test-pyramid why 'laser-show.animation.text/draw'`, and add a point-level test if the lead is real.

**Medium (M)**
- M1. F2: move the clipboard accept/refuse rule and the per-platform right-click selection into pure fns with unit tables, and cut the five TestFX tests to one OS row each. This saves about 25 s per OS per push.
- M2. F12: make `router/dispatch!` a pure route, inject `take-op`'s id fn, and pass `layout/rows` its value. Then convert the tests that only reach them, which removes a share of the 360 `with-redefs` uses (F11).
- M3. F8: remove `Thread/sleep` from tests file by file, then extend the kondo ban to `test/` (`.clj-kondo/config.edn:142`).
- M4. The halve-review K2-1, K3-1 and K3-4 lines (F10), as planned there.

**Larger (L)**
- L1. F5: fix the cause of the output-lifecycle flake and remove `^:timing` from `output_lifecycle_test.clj:817`. This touches the streaming engine and runtime: add a walk fault, then run `OUTPUT_WALK_SEEDS=200`. It is not the safety stage, but the honest-status guarantee depends on it.
- L2. F6: a nightly or manual CI job that runs `:test-timing` and only reports (improvement review item 0.9). Owner decision 28 still applies.
- L3. F7 first half: fix "Enter cancels a question" on Windows and Linux (item 1.11), then remove both tags.
- L4. Halve-review Q06-1 (UI tests pin wiring) gives the largest time saving, but it needs the owner's answer.

## 4. Suggested order and dependencies

Do Q3 and Q4 first, since they only add tests. Then Q1, Q2 and M1 cut the most CI seconds on every OS. L1 should go before any other output-runtime area changes in this review (the backend and output slices). M2 depends on the input and timeline area slices agreeing on the pure route signatures. M4 and L4 wait for the owner's answers to halve-review Q06-1 and Q06-2. M3 can run alongside anything, one file per commit.

**Stale plans:**
- `plans/2026-12-07-survey-followups.md` item 8 is still accurate but has had no progress since 2026-12-07.
- In `plans/2026-12-03-improvement-review/00-overview.md`, the flaky-tag count (5 → 2) and the "macOS runs 144 of 494" lines are out of date (the macOS shards now run).
- `plans/2026-12-04-tech-debt/09-test-suite.md` P5 (runner copies) is still open, and halve-review K2-1 covers the same work.

**Verification:** I ran `gh run download 49232048558 -p 'test-times-*'` and `clj -M:test-pyramid tests|leads|impure --times /tmp/tdr-times --limit 15`, and checked by grep the timing and flaky tags, the `Thread/sleep` and `with-redefs` counts, and that the lead fns have no tests naming them. I did not run any test suite.
