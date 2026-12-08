# 03: Event-pipeline and file-bound unit tests

**Perspective:** unit tests that reach a handler's result, a sub's value or a parse through the event machinery (`events/event-handler`, `dispatch!` + `flush!`, `write-state!`, `start-test!`, a cljfx context) or through disk, when calling the pure fn would do. Scope: `test/laser_show/events/**`, `state/**`, `subs_test.clj`, `timeline/**`, `vibes/**`, `rekordbox/**`. Safety, history and show-lock tests are reported on only.
**Read at:** `078d162f` (branch `test-pyramid-review/review`, base `origin/master` 8045f8f9). CI times come from run 48007269405 (`test-results/ci-times/combined-sorted.tsv`). Everything here is *Read*: I ran no tests. The seconds come from the CI file, and the "saves" figures are estimates taken from the windows in the code.

## 1. Summary

- **This tier is already mostly pure. There's little time to win.** The 1,630 unit tests in scope take **28.8 s** of the unit suite's 188.6 s. Most handler tests call `<domain>/handle` or `events/handle-event-pipeline` with a state map, which is a pure call that returns the effects map. 26 private `run`/`handle`/`pipe` helpers each wrap it. Only 11 files call the wired `events/event-handler` (global `state.core`, effects run for real), and 3 of those hold 116 of its 142 calls: `menu_file_handlers_test` (58), `menu_system_handlers_test` (40) and `core_test` (18). Those calls are mostly deliberate wiring checks: the zip reaches disk, the rig writer races Exit, and a parked paste meets a replaced document.
- **There's nothing to fix for `start-test!` or `dispatch!` + `flush!`.** `start-test!` appears only in a docstring (`menu_file_handlers_test.clj:1049`). `dispatch!`, `flush!` and `write-state!` are used only in `core_test`, where they are what's under test.
- **The cljfx contexts are cheap and they're needed.** `subs_test.clj` (3,171 lines, 100 tests, 0.48 s) builds contexts without the FX toolkit. About a third of it checks memoization and identity, which needs a context. The rest checks view-model values; see F10.
- **The seconds are in timing windows, not in the pipeline.** One default 3 s discovery timeout reached through an effect (F1) costs 3.2 s. The rig writer's real 500 ms debounce plus fixed negative windows (F2, F3) cost about 2.9 s. The learn listener's 150 ms "nothing came" waits (F4) cost about 0.75 s. Realistic total saving: **about 6 s of CI (3 % of the unit suite) and about 300 to 400 lines.** Most of the value is in decoupling tests from global state and in removing copies, not in speed.

## 2. Findings

### F1. The scan tests run `discovery/scan` through the effect, a future and a promise, with the default 3 s timeout (High)

> **Verdict:** confirmed: `:timeout-ms` reaches `discovery/scan`; same finding as 02 F6 and 04 F6, count it once (verify-b.md)
- `test/laser_show/events/core_test.clj:998` `slow-discoverer-times-out-test`: **3.204 s**, the slowest test in scope. The other 7 scan tests (`:897-1044`) take 0.13 s together.
- **Problem:** the helper `scan!` (`:879-895`) calls `((get events/effects :projectors/scan) …)`, waits on a promise for up to 10 s, and redefines `hello/discover-devices-with-services` and `discovery/interfaces`. The first assertion leaves `:timeout-ms` out, so it waits out `discovery/TIMEOUT_MS` (3000, `^:const`, `src/laser_show/output/discovery.clj:24`). Its stand-in sleeps `timeout-ms + 300`. The test exists to pin the warning text "no answer within 3 s". The same test's second case already shows that 200 ms works ("0.2 s").
- **Why it matters:** this one test accounts for 11 % of the scope's CI time. Seven of the eight tests check `discovery/scan`'s merge, validation and warnings, which are output logic, not the event pipeline. Only `scan-sends-its-id-back-test` (`:1044`) checks the effect's own wiring (the `:scan-id`, and the scan-complete versus scan-failed event type at `src/laser_show/events/core.clj:406-415`).
- **Action: shrink to wiring and convert.**
  1. Quick win: give the first `scan!` call `:timeout-ms 200`. Pin the whole-second wording with a pure test of the text `collect-result` builds (`discovery.clj:147-155`). Pull out `(no-answer-text timeout-ms)` and check 3000 → "3 s" and 200 → "0.2 s". **Saves about 2.9 s.**
  2. Later, after tech-debt/04 moves the effect: move the seven logic tests to `output/discovery_test.clj` and call `discovery/scan` directly, with no effect and no promise. `core_test` keeps `scan-sends-its-id-back-test` and one failure-to-event case. About 150 lines move and about 25 lines of harness go.
- *Read*

### F2. The rig writer's tests wait out the real 500 ms debounce, then fixed negative windows (Med)
- `test/laser_show/state/rig_store_test.clj:156` `writer-keeps-only-the-newest-test` (**1.205 s**), `:173` `flush-writes-the-pending-document-test` (**0.604 s**), `:193` (0.305 s).
- **Problem:** `:160-167` submits through the 3-arity `submit!`, which reads `rig-store/write-delay-ms` (500, `src/laser_show/state/rig_store.clj:230`, `:270`). It asserts `(<= 450 …)`, then runs `Thread/sleep 700` (`:168`) to show that no second write comes. `:181` sleeps 600 ms. `submit!` already takes `delay-ms` (4-arity, `:271`).
- **Why it matters:** about 1.8 s of fixed waiting for a debounce whose length is one constant.
- **Action: keep** them, since they test a real writer thread, and **shrink the windows**. Submit with the 4-arity at 100 ms. Assert `(<= 90 …)` and replace the sleep with tech-debt/09's `wait/holds-for 200`. Pin `write-delay-ms`'s value once, in one plain assertion. tech-debt/09 P4 already lists `rig_store_test.clj:182`, `:195` and `:227` for `wait/holds-for`. Still open. This plan adds a shorter delay on top. **Saves about 1.4 s.**
- *Read*

### F3. `try-again-superseded-by-an-autosave-still-quits-test` waits for the real debounce plus a 600 ms sleep (Med)
- `test/laser_show/events/menu_system_handlers_test.clj:123`: **1.109 s**.
- **Problem:** the wired `events/event-handler` runs `:rig/write`, which submits with `rig-store/write-delay-ms` (`src/laser_show/events/core.clj:354`). The test then polls with a private `eventually` (`:76-81`) and checks "once" with `(Thread/sleep 600)` (`:143`).
- **Why it matters:** this is a real three-party race (writer thread, autosave, Exit), so it should stay end to end. But about 1 s of it is fixed waiting. Its decision half is already pure: `retry-success-after-a-new-edit-asks-again-test` (`:91`) and `rig_store_test/superseding-rig-carries-the-waiting-then-test` (`:218`).
- **Action: keep.** Shrink the windows: `with-redefs [rig-store/write-delay-ms 50]`, as `:229` already does for `flush-ms`, and `holds-for 200` instead of the sleep. tech-debt/09 P4 lists this file's sleeps (`:92-98`, `:168`, `:240`). Still open. **Saves about 0.9 s.**
- *Read*

### F4. The learn listener's capture rule is private and lives in a closure, so "nothing was captured" is a 150 ms wait (Med; source and test)
- Source: `src/laser_show/input/learn.clj:54-60` (`takes?`) and `:62-71` (`fader-offer`, which folds first values in an atom and delivers to a promise).
- Tests: `test/laser_show/events/handlers/input_test.clj:528` `learn-cc-needs-movement-test` (**0.305 s**), `:601` (0.152 s), `:622` (0.152 s) and `:698` (0.151 s). Each `nothing-sent?` (`:231-233`) is `(deref p 150 nil)`, and there are 6 of them.
- **Problem:** the rules (a fader's learn needs more than 0.08 of travel from a control's first value, and notes or buttons never bind a fader; a role's learn ignores CCs) can only be seen by sending router events to a live listener and waiting for a promise that must not be delivered.
- **Action: convert.** Make the rule pure and public: `(fader-step seen event) → {:seen seen' :store-key k-or-nil}` and `(takes? attempt event)`. `fader-offer` becomes a shell around an atom and `deliver-capture!`. Then invariants 8 and 9 and probe v6 become tables of events → capture or nil, with no router and no waits. One positive wiring case stays per test, as now. **Saves about 0.6 s** and turns about 40 lines of router choreography into tables. There's no direct unit test of the rule today: `test/laser_show/input/` has none for `learn.clj`.
- *Read*

### F5. 26 private "run the event as the agent does" helpers; tech-debt/09 P5 counted about 12 (Med, still open)
- `test/laser_show/**`: `recording_test.clj:51` `a-run`, `engine_fuzz_test.clj:107`/`:119`, `rig_handlers_test.clj:24`, `recording_spans_test.clj:43` `sp-run`, `transport_walk_test.clj:105`, `modulator_handlers_test.clj:332`, `recording_handlers_test.clj:37`/`:392`, `zone_maps_handlers_test.clj:15`, `zone_patterns_handlers_test.clj:23`, `history_walk_test.clj:48`, `projector_handlers_test.clj:563`/`:1010`/`:1312`, `djlink_handlers_test.clj:174`, `timeline_handlers_test.clj:908`, `show_lock_test.clj:34-45`, `registries_handlers_test.clj:24`, `step_grid_handlers_test.clj:33`, `chain_params_handlers_test.clj:216`, `keyframe_handlers_test.clj:302`, `ui_handlers_test.clj:101`, `rig_autosave_test.clj:28`, `cue_chain_handlers_test.clj:494`. Five of them also simulate `:show-clock/read`, each its own way: `transport_walk_test.clj:110`, `engine_fuzz_test.clj:112`, `recording_walk_test.clj:120`, `trigger_walk_test.clj:256-258` and `history_walk_test.clj:54`.
- **Problem:** this is tech-debt/09 § 1.3, and the copies have doubled since that plan was written. They differ in `:time` (0, 1000 or none), in whether they follow `:dispatch-n`, and in how they feed the clock to `:show-clock/read`. tech-debt/09 P5 leaves the walks out "because they serve `:show-clock/read`".
- **Why it matters:** a copy that ignores `:dispatch-n` passes a test that the agent would fail. Five clock simulators can drift apart from `events/core.clj:419-435`.
- **Action:** build tech-debt/09 P1's `test-support.pipeline/run-event` with one more option, `{:clock (fn [read-request] clock)}`, which answers `:show-clock/read` as `effect-show-clock-read` does. Then the walks can adopt it too. **About 150 to 200 lines saved.** No CI time.
- *Read*

### F6. `triggers_test`'s `played` runs 48 event sequences through the wired handler and global state (Low)
- `test/laser_show/events/handlers/triggers_test.clj:469-474` (`played`: `state/init-state!`, `with-redefs [devices/submit! …]`, `(run! events/event-handler events)`, `state/get-raw-state`), plus `:389-404` (`vibe-action-carries-the-input-timestamp-test`). The whole file takes 0.14 s.
- **Problem:** the assertions are about the state the events leave. `devices/submit!` is stubbed only because the wired effects run for real.
- **Action: convert** to `run-event` (F5) over a state map. That drops `init-state!`, the `with-redefs`, and the global-state coupling. It saves no CI time. The wiring, a router event reaching the handler, is `input_mapper_test.clj:87-101`'s job, and that test stays.
- *Read*

### F7. `menu_file_handlers_test` checks "nothing happens" twice, once purely and once through the wired handler (Low; duplicate)
- `test/laser_show/events/menu_file_handlers_test.clj:944-946` (parked paste after New or Open) and `:982-984` (Save As chooser for a replaced document).
- **Problem:** `(is (= {} (events/handle-event-pipeline (assoc back :state replaced))))` is followed by `(events/event-handler back)` and `(is (= replaced (now)))`. An empty effects map can't change state, so the second check adds nothing. `:985-986`'s `(not (.exists path))` and `(zero? @exits)` add nothing either, since `{}` already rules them out.
- **Action: delete as redundant.** Keep the pure `{}` assertions. About 6 lines.
- *Read*

### F8. `corrupt-open-keeps-current-show-test` reruns, through zip files and the pipeline, a table the pure layer already has (Low; duplicate)
- `test/laser_show/events/menu_file_handlers_test.clj:255-318`: 0.021 s, 64 lines.
- **Problem:** the five content variants at `:287-293` ("nil", "a vector", "cues in a vector", a Java object, a second form) are each written as a jar and opened through `:file/open-result`. `persistent_test.clj:907` `checked-project-files-test` covers the first three as data. `serialization_test.clj:101` covers the `#object` and second-form readings. "content.edn alone beside a thumbnail" is also `persistent_test.clj:996-1003`.
- **What only this test checks:** a refused Open keeps the whole live state, including undo and redo, the selection, the dialog and the runtime.
- **Action: shrink to wiring.** Keep one bad zip through the pipeline, the `:file/project-loaded` handler refusal (`:296-302`), and the thumbnail case's runtime-kept checks. Drop the loop. About 15 lines.
- *Read*

### F9. `persistent_test` proves "survives save and load" through one fixed zip path (Low)
- `test/laser_show/state/persistent_test.clj:30` (`test-output/test-project.zip`), `save!` and `open` at `:71-79`, 14 helper uses, and 9 direct `write-project! test-project-file` calls (e.g. `:301`, `:344`, `:372`, `:464`, `:512`, `:530`). 54 tests take 0.41 s.
- **Problem:** what these tests check is a property of the EDN data. `project-files` → print → `read-edn-member` → `checked-project-files` → `apply-loaded-project` is pure end to end. The zip layer has its own tests: `rejected-save-preserves-existing-archive-test` (`:1007`) and `checked-open-accepts-old-and-empty-shows-test` (`:962`), plus `write-project!`'s read-back check. A fixed path in the cwd also lets two runs in one checkout collide.
- **Action: convert** the two helpers to an in-memory round trip: per member, `(ser/read-edn-member name (.getBytes (ser/serialize v :pretty? true) "UTF-8"))`, then `checked-project-files`. Keep 3 tests on real disk (save, load, round trip, at `:111-203`) and the two zip tests. This saves about 0.15 s and the shared path. The same applies to `menu_file_handlers_test.clj:27`'s fixed path.
- *Read*

### F10. `subs_test`: `connection-status`, the biggest sub, is all decision and is tested only through a context (Low; source; overlap with the UI perspective)
- Source: `src/laser_show/subs.clj:639-704` (67 lines). It reads three inputs, then has about 40 lines of pure branching and text.
- Tests: `subs_test.clj:956`, `:983`, through `fx/create-context`. The same strings are also checked through TestFX: `ui_test/toolbar_test.clj:293-297`, `ui_test/streaming_status_test.clj:62`, `:76`, `:133`.
- **Action:** pull out `(connection-status-of running? status projector-names)`, pure, in `subs.clj` or a `views/model` namespace. The sub keeps the three reads. The UI tests can then shrink to one label each; that's the UI perspective's call. Other subs over 40 lines worth the same look: `map-cycle-state` (62), `vibe-audience-routing` (57), `rekordbox-import-preview` (55), `rig-cards` (54), `step-grid` (48), `show-alignment` (43). tech-debt/11 owns `subs.clj`'s split. It doesn't propose this.
- *Read*

### F11. Unused `init-state!` fixtures (Low)
- `test/laser_show/events/grid_handlers_test.clj:17-21` and `test/laser_show/events/menu_handlers_test.clj:14-18` install `state/init-state!` before every test. Neither file reads `state.core` (no `get-raw-state`, `event-handler` or `swap-state!`), and the menu and grid handlers they call don't either (`menu.clj` reaches `state.core` only in `:help/save-state-debug`, `:446`, which tech-debt/02 makes pure).
- **Action: delete as redundant.** If a handler ever starts reading global state, its test will then fail instead of passing on a fixture. 10 lines.
- *Read*

### F12. Each `read_test` test builds its own SQLCipher stick (Low)
- `test/laser_show/rekordbox/read_test.clj:26`, `:42`, `:101` call `fixture/temp-stick!` for read-only use. Each takes about 0.13 to 0.26 s: `usb-formats-test` 0.134, `reads-each-source-kind-test` 0.259, `readers-agree-on-fixture-test` 0.261. `onelibrary_test.clj:12-18` already shares one stick with `:once`.
- **Action: convert** the three to one `:once` stick. `stick-with-both-libraries-merges-test` (`:53`) copies files into its stick, and `:68` uses another key, so both keep their own. **Saves about 0.4 s.** This is the SQLite reader under test, so the disk itself stays.
- *Read*

### F13. `New` reads the default show from a global delay inside the handler (Low; source)
- `src/laser_show/events/handlers/menu.clj:119-122` (`@persistent/default-show`, a classpath read cached in a `delay` at `state/persistent.clj:366`).
- **Problem:** the branch for an unreadable default show (`default-show-unreadable-text`) can't be reached from a test without redefining a var. No test covers it (*Read*: `rg default-show-unreadable test` finds nothing).
- **Action:** inject it as a co-effect, `:default-show`, in tech-debt/02's co-effect phase, or carry it in state from start-up. The handler then picks the branch from its input, and a test can pass `nil`.
- *Read*

### Reported only, nothing to change
- **Safety, history and show lock:** `safety_guard_test`, `history_handlers_test` and `show_lock_test` (0.27 s together) are all pure. `show_lock_test.clj:34-45` has its own `run`, which tech-debt/10 owns (09 P5 leaves it out). Nothing to propose.
- **Wiring checks to keep:** `menu_file_handlers_test` `save-as-pipeline-test` (`:136`), `open-pipeline-test` (`:213`), `save-then-continue-pipeline-test` (`:545`), `exit-waits-for-verified-show-test` (`:573`), `save-and-open-write-recent-edn-test` (`:1057`); `zone_maps_handlers_test.clj:49-52` and `zone_patterns_handlers_test.clj:112-115` (the `:show-clock/read` effect without a clock); `ui_handlers_test.clj:358-361` (no `:time` co-effect); `output_sync_test.clj:134-141`; `core_test`'s `flush`, `write-state`, retired-instance and strict-events tests; `vibes/reactions_test.clj:143-162`, `:349-369` (a switch and its pulse rendered in one `show-clock/tick!`, which only shows end to end).
- **Seeded walks and properties that are pure and cost only their iterations:** `recording_spans_test` 4.2 s, `engine_fuzz_test` 1.7 s, `library_test/audience-rule…` 1.46 s, `trigger_walk_test` 1.29 s, `takes_walk_test` 1.06 s. These are outside this lens. Their `with-redefs [random-uuid …]` (e.g. `takes_walk_test.clj:380`) is tech-debt/02 P2's id co-effect. Still open.

## 3. Proposed changes

**Quick wins (S, low risk)**
- F1 step 1: `:timeout-ms 200` plus a pure `no-answer-text` test (`core_test.clj`, `output/discovery.clj`). S. Risk: none; the deadline logic is unchanged.
- F2 and F3: shorter debounce in the tests, and `holds-for` instead of sleeps (`rig_store_test.clj`, `menu_system_handlers_test.clj`). S. This lands with tech-debt/09 P4, or before it with a local bounded poll.
- F7, F11: delete the redundant checks and the fixtures. S.
- F12: `:once` stick in `read_test`. S.

**Medium refactors (M)**
- F4: a pure `fader-step` and a public `takes?` in `input/learn.clj`, and tables in `input_test.clj`. M. Risk: low. The listener's shell keeps its gate and its once-only delivery.
- F5 and F6: `test-support.pipeline/run-event` with `:clock` (tech-debt/09 P1), adopted by the 26 copies, the 5 walk simulators and `triggers_test`'s `played`. M. Risk: a copy that differed on purpose, for example in `:time`, stays and says why (09 P5's rule).
- F8, F9: shrink `corrupt-open` to wiring, and an in-memory round trip in `persistent_test`. M. Risk: low, since the zip tests stay.

**Larger efforts (L)**
- F1 step 2: move the scan logic tests to `discovery_test` after tech-debt/04 moves the effect. M to L, because of the dependency.
- F10: pure view-model fns for the 6 or 7 biggest subs, with the UI tests shrunk to match. L, with the UI perspective and tech-debt/11.
- F13: the default show as a co-effect. S, but it waits for tech-debt/02's co-effect phase.

## 4. Order of work and dependencies

1. F1 step 1, F7, F11 and F12: independent, any time.
2. tech-debt/09 P1 (`wait/holds-for`, `pipeline/run-event`), with F5's `:clock` option added to its spec. Then F2 and F3 (09 P4), then F5 and F6 (09 P5, now including the walks).
3. F4 touches `input/learn.clj`, so tell the input perspective. tech-debt/02 P2 also edits `new-learn-id`, which is a different fn, so the overlap is small.
4. F1 step 2 after tech-debt/04 P5, which moves `:projectors/scan` into `events.effects.runtime`. Overlap with the output perspective: `discovery/scan` mixes the registry read, threads and the merge (`discovery.clj:157-178`). Its pure part (`driver-devices` and the result merge) has no direct test.
5. F10 with the UI perspective (the toolbar and streaming-status UI tests) and tech-debt/11.
6. F13 in tech-debt/02's co-effect phase.

**Overlaps:** sleeps and waits (F2, F3) are tech-debt/09 P4. Run helpers (F5) are tech-debt/09 P5. Ids and walks are tech-debt/02. Effects (F1) are tech-debt/04. `subs.clj` (F10) is tech-debt/11 and the UI perspective. `learn.clj` (F4) is the input perspective.

## Top candidates by CI seconds saved

| # | Test(s) | CI s now | Saves (est.) | Action | Effort |
|---|---|---|---|---|---|
| F1 | `events.core-test/slow-discoverer-times-out-test` | 3.20 | ~2.9 | shrink window, pure text fn; later move to `discovery_test` | S |
| F2 | `state.rig-store-test/writer-keeps-only-the-newest-test`, `flush-writes-the-pending-document-test`, `flush-waits-…` | 2.11 | ~1.4 | 100 ms delay, `holds-for` | S |
| F3 | `events.menu-system-handlers-test/try-again-superseded-by-an-autosave-still-quits-test` | 1.11 | ~0.9 | redef `write-delay-ms`, `holds-for` | S |
| F4 | `events.handlers.input-test/learn-cc-needs-movement-test` and 3 more | 0.76 | ~0.6 | pure `fader-step`/`takes?`, tables | M |
| F12 | `rekordbox.read-test` (3 tests) | 0.65 | ~0.4 | one `:once` stick | S |
| F9 | `state.persistent-test` round trips | ~0.2 | ~0.15 | in-memory round trip | M |
| F5–F8, F11 | the run copies, `played`, the redundant checks, the fixtures | ~0 | ~0; about 230 lines | shared `run-event`, deletions | S–M |
| | **Total** | | **~6.3 s** (about 3 % of the unit suite) | | |
