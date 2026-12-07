# 06-tests: repo deslop survey

**Status:** Review (2026-12-07)   **Last verified against:** 1ce078bf
**Depends on:** none   **Supersedes:** none   **Related findings:** the plan is `00-overview.md` in this folder

Worktree `repo-deslop-plan` at `1ce078bf` (origin/master `39169412`). Read only. Area: `test/` (97,735 lines) and `test-resources/addons/` (95 lines, clean: no `or`, `:or`, sleep or finite check).
All findings are *Read* unless marked *Ran*. *Ran*: `clj -M:kondo --lint test test-resources/addons --parallel --fail-level warning` (0 errors, 0 warnings; 3 infos about redundant coercions). Paths below are under `test/laser_show/` unless they start with another top-level folder.

**Overlap.** `plans/2026-12-04-tech-debt/09-test-suite.md` (Proposed, nothing built; verified at `70b87435`) already owns most of category 10: every UI sleep of its § 1.1, the non-UI sleeps of § 1.2 (with tech-debt/04, /06, /08 as owners), and the copied helpers of § 1.3 (bounded polls, `run`/`handle`, `undo-depth`/`undo-count`/`undo-labels`, ten tooltip readers, four drag starts, `lit`/`random-frame`/`close?`/`starter`/`app-state`). This report doesn't repeat those. It counts them, then lists only what 09 and its siblings miss (§ 3 marks each as **new**). 09's line numbers have drifted since `70b87435` (e.g. `shows_tab_test.clj:195` is now `:192`, `perform_test.clj:141` is now `:138`), so its P3 should re-find each site by its content.

## 1. Counts per category

| Category | Total | Slop | Keep | Bug | Owned elsewhere |
|---|---|---|---|---|---|
| 10 sleeps (`Thread/sleep`, `timing/sleep`) | 142 | 3 new (§ 3.1) | 2 `timing_test` + 5 helper stand-ins + 3 new input-length sleeps | 0 | 129: tech-debt/09 P3 (43 UI, helpers' 3 included), 09 P4 (22), /06 (43 backend), /08 (17 devices), /04 (2 `core_test`) |
| 10 `(is true)` | 7 | 0 | 7 | 0 | – |
| 10 assertions that restate setup | 1 found (searched: write-then-read of the same path; `fn?`/`var?`/`some?` type checks) | 1 (reported, not deleted) | 6 write-then-read sites that check the code under test | 0 | – |
| 10 private helpers copied | 10 new copy families, about 45 copies | 10 | – | 0 (copies that differ do it on purpose, § 2) | 09 § 1.3's families |
| 3 `:or {}` | 26 | 1 dead option, 3 literals for named values | 20 builder/option defaults, 2 pinned "as-before" code | 0 | – |
| 3 `(or x literal)` | 56 read | 12 | 43 (see § 4) | 0 | 1 (`step_grid_handlers_test.clj:35`, 09 P5's `run`) |
| 4 literals for named values | 4 (bpm 120.0 ×3, `:middle :split` ×2 overlap `or`/`:or` above) | 4 | – | – | – |
| 5 dead code kondo misses | 4 public test-support fns | 4 | – | – | – |
| 8 hand-made finite checks | 27 `Double/isFinite`/`isNaN` | 0 (they assert finiteness of output) | 27; `finite-point?` ×5 is a copy (§ 3.2 #10) | – | – |

## 2. Bugs

No copy whose two versions disagree in a way a user or a test would notice. Copies that differ do it on purpose, and the plan should keep the difference when it merges them:
- `ui_test/perform_test.clj:85-90` and `events/handlers/vibes_test.clj:263-267` (`mouse`): perform sets `primaryButtonDown` only on MOUSE_PRESSED. vibes sets it on every event with PRIMARY, and also takes `:popup?`. A shared helper needs both behaviours.
- `ui_test/settings_test.clj:52-60` (`fill-hex`) returns nil for a transparent fill. The other three copies return its hex.
- `with-fake-dac` ×3 (`backend/engine_wire_test.clj:24`, `backend/output_lifecycle_test.clj:36`, `ui_test/streaming_status_test.clj:27`): each one tears down differently (engines and broken-on-purpose; violations; a drain). Two of them copy the check `dac/violations fake :commands #{0x40 0x44}`. These files are tech-debt/06's (`06-streaming-loop.md:277` pins them as the seam), so leave them to it.

An aside for the src reviewer, not this area: `src/laser_show/events/handlers/projector.clj:94` defaults `"255.255.255.255"` again, although `state/domains.clj:419` already has it.

## 3. Slop

### 3.1 Sleeps that 09 doesn't list (new)
`ui_test/timeline_record_test.clj` was added after 09 was verified, and `input/djlink_sim_test.clj` and `common/worker_test.clj` were never in it.
- **`ui_test/timeline_record_test.clj:73`** (300 ms between the release and the click that stops the pass): should-fix. Wait on a signal instead: `(ui/wait-for! #(some (comp #{:release} :kind) (get-in (tr-state) [:recording :log])))`, as `:70` does for the press.
- **`common/worker_test.clj:156`** (50 ms, so `stop!` is inside its await before the interrupt): should-fix. Poll until `(#{Thread$State/WAITING Thread$State/TIMED_WAITING} (.getState thread))`, bounded. Today, a slow start interrupts before the await, and the case under test becomes the "before" case without anyone noticing.
- **`input/djlink_sim_test.clj:70`** (20 ms paused, position held): nit. It is a negative window; write it as 09 P1's `wait/holds-for` once that exists.
- Keep, but name the cause: `timeline_record_test.clj:71` (a 300 ms hold), `:587` (a 200 ms hold), `:159`, `:161` (fader values 250 ms apart, so the recorder ticks between them; not a clear call: a tick-driven `with-clock` would take the sleeps out, but the test then checks less of the wall clock), `djlink_sim_test.clj:62` (the elapsed play time is the input under test).
- Keep: `common/timing_test.clj:8`, `:26` (the clock tests' own input). Since 09 was verified, tech-debt/13 has removed 10 of that file's 12 sleeps.
- `input/gamepad_test.clj:196-201`: tech-debt/08 § 2 keeps these loop tests as they are.

### 3.2 Private helpers copied between test namespaces (new; none is in 09 § 1.3)
1. **`with-input-mapper`**, 4 identical copies: `ui_test/zones_test.clj:362`, `ui_test/vibes_test.clj:27`, `ui_test/perform_test.clj:42`, `ui_test/zone_patterns_test.clj:266`. (`keyboard_trigger_test.clj:34` extends it and stays.) → `laser-show.ui-test.fixtures/with-input-mapper`. `tech-debt/03-input-mapper.md:276` says "folding them into one fixture is 09's", but 09 never lists it: a gap. should-fix.
2. **The show-lock refusal kit**: `notice-id` ×5, `attempt!` ×5, `lock!` ×4, `ticked` ×4, plus `refused!`. In `ui_test/zones_test.clj:594-605`, `zone_patterns_test.clj:468-477`, `:584`, `zone_groups_tab_test.clj:122-138`, `vibes_test.clj:517-528`, `rig_strip_test.clj:53-75`. All identical. → NEW `laser-show.ui-test.show-lock` (or `fixtures`). `ticked` is `ui/selected?` (`testfx.clj`, `selected?`). should-fix.
3. **A primary-button MouseEvent fired at node-local (x, y)**, 6 copies: `ui_test/safety_editor_test.clj:39` (**SAFETY**), `step_grid_test.clj:107`, `calibration_editor_test.clj:70`, `zone_patterns_test.clj:578`, `modulator_editor_test.clj:519`, `preset_param_editor_test.clj:72`. Also inline in `testfx.clj:586` (`fire-drag!`), next to testfx's private `fire-mouse!` (`:387`, centre only). → public `ui/fire-mouse-at! [node event-type x y]` in testfx. Some copies write the button flag as `(not= t RELEASED)` and some as `(= t PRESSED)`; they fire only PRESSED/RELEASED, so the two read the same. should-fix.
4. **A click on a slider's `.track` at a fraction**, 3 copies: `zone_patterns_test.clj:567-582`, `modulator_editor_test.clj:511-523`, `preset_param_editor_test.clj:63-76` → `ui/click-slider-track! [slider fraction]`, built on #3. should-fix.
5. **`fill-hex`** ×4: `grid_test.clj:41`, `main_window_test.clj:259`, `trigger_editor_test.clj:71`, `settings_test.clj:52` → `ui/fill-hex`, with settings' transparent→nil as an option or a separate fn. nit.
6. **`type-into!`** ×3, identical: `preset_param_editor_test.clj:53`, `item_effects_test.clj:73`, `calibration_editor_test.clj:56` → a testfx node version of `fill!` and `submit!`. nit.
7. **`mouse`/`touch` event builders**: `ui_test/perform_test.clj:85-94` and `events/handlers/vibes_test.clj:263-280` (they differ: § 2) → one builder with `:primary-down?`, `:popup?`. nit.
8. **Temp dirs**: 17 hand-made `Files/createTempDirectory` in 14 files. The shared one already exists, in the wrong namespace: public `temp-dir!` and `delete-tree!` in `output/jar_builder.clj:28-33`. There is a public copy of `delete-tree!` at `rekordbox/onelibrary_fixture.clj:152`, private copies at `state/rig_store_test.clj:23` and `events/menu_system_handlers_test.clj:56-61`, and private `temp-dir` at `rekordbox/read_test.clj:16`, `rekordbox/pdb_test.clj:22`, `test_support/isolation.clj:16`. `with-temp-dir` ×3: `ui_test/rig_report_test.clj:25`, `ui_test/addons_settings_test.clj:43`, `events/core_test.clj:741`. Inline at `rekordbox/xml_test.clj:96`, `:123`, `:141`, `ui_test/app_lifecycle_test.clj:493`, `state/persistent_test.clj:716`, `events/projector_handlers_test.clj:1508`, `events/core_test.clj:405`, `test_support/contact_sheet_test.clj:26`. → NEW `laser-show.test-support.files` (`temp-dir!`, `delete-tree!`, `with-temp-dir`), with jar_builder and onelibrary_fixture calling it. should-fix.
9. **`allocated-bytes`** ×4, identical: `output/sample_format_test.clj:211`, `vibes/watchdog_test.clj:186`, `vibes/rotation_test.clj:100`, `perf/scorecard_test.clj:93`. Inline before/after copies at `profiling/frame_profiler_test.clj:13-15`, `:41-43` and `idn/hello_test.clj:197-199`. → NEW `laser-show.test-support.alloc` (`allocated-bytes`, and scorecard's `counts-allocations?` and `bytes-per-call`). should-fix.
10. **`finite-point?`** ×5: `animation/generators_test.clj:6` (no `number?` guard: a non-number throws instead of failing) and `animation/effects_coverage_test.clj:86` → a shared `test-support` predicate. The other three, `idn/frame_rules_test.clj:34` (**SAFETY**), `animation/safety_as_before.clj:87` and `animation/safety_as_before_test.clj:264` (the safety stage's pinned old code), stay. nit.

Copies within one file (nit): `services/show_clock_replay_test.clj:165-172` `run-f` and `:466-474` `run-faders` share their first two forms. In `animation/effects_pin_test.clj:76` and `:88`, the `lo`/`hi` read is written twice.

### 3.3 `(is true)` and restated setup
- All 7 `(is true)` stay: `runner_samples/tiny.clj:7`, `:9`, `:11` (samples that `test_runner_test.clj` runs), `ui_test/fixtures_test.clj:64`, `:69` (nested bodies that pass, so the failure must come from the fixture), and `ui_test/timeline_visual_test.clj:66`, `:128` (`^:visual`, asserts nothing by design; 09 § 1.1 keeps it).
- **`events/zone_maps_handlers_test.clj:93`, `:102`**: `due` is a fn bound in the test's own `let`, and its only use is `(is (fn? due))`. The assertion restates the setup. The binding is dead apart from it. Report only: the owner decides between deleting both and using `due` in place of the three `run` calls at `:94-101`. nit.

### 3.4 `or` and `:or` defaults (slop sites)
- **SLOP, literal + copied reader**: `(or (get-in state [:timing :bpm]) 120.0)` at `events/trigger_walk_test.clj:413` and `timeline/recording_walk_test.clj:339` → `(ex/bpm state)` (`state/extractors.clj:83-90`), which the show clock itself passes to `rotation/due` (`services/show_clock.clj:205`). The model then reads what the app reads. Both walks seed 120.0 and tap tempo keeps bpm finite, so this is not a bug today. should-fix.
- **SLOP, literal**: `timeline/shows_test.clj:459` `(or bpm 120.0)` → `domains/default-bpm`. nit.
- **SLOP-REQUIRE (a dead option)**: `animation/fit_guard_test.clj:186` `:or {min-fps 20}`: none of its 18 callers passes `:min-fps`. Drop the key and write `:min-fps 20`. nit.
- **Dead `or`**: `(or % {})` before `update-vals`, which already maps nil to `{}`: `events/show_lock_test.clj:230` (the file is tech-debt/10's), `state/history_walk_test.clj:247`, `vibes/engine_fuzz_test.clj:471`. The first and third are the same "strip the request ids" normaliser, copied. nit.
- **Idiom**: `(apply assoc m (or (seq kvs) [:id id]))` ×4 (`timeline/takes_test.clj:64`, `timeline/model_test.clj:839`, `:1011`, `:1016`) → `(into m (partition-all 2) kvs)` or `(merge m (apply hash-map kvs))`. nit.
- **SLOP-MOVE to the existing default (literal)**: `:middle :split` at `routing/zone_maps_test.clj:115` and `views/tabs/zones_test.clj:15` repeats `state/domains.clj:508`; the literal `"255.255.255.255"` at `events/core_test.clj:885` repeats `domains.clj:419`. nit.
- **Literal repeated**: `test_support/contact_sheet.clj:136` and `:377` both default `cell 80` → one `def`. In `testfx.clj:555` and `:577`, `steps 4` is written twice. nit.

### 3.5 Dead public helpers (kondo doesn't flag public vars)
No caller in `test/`, `dev/` or `src/`: `ui_test/testfx.clj:381` `modifier-click!`, `testfx.clj:438` `drag-node!` (only `drag-node-to!` is used), `input/djlink_fixtures.clj:56` `with-clean-positions`, `views/harness.clj:194` `ran-types`. Delete them. nit. (`test_support/starter.clj:83` `create-starter-effects` is used only inside its own namespace, so it could be private.)

## 4. Keep
- `:or` in builders and helper options (20): the helper is where the fixture data is made, and most callers leave the option out. Examples: `animation/pulses_test.clj:23` (13 of 27 pass `:count`), `backend/multi_engine_test.clj:36` (12 of 71), `idn/hello_test.clj:118` (1 of 6), `output/discovery_test.clj:10` (the proxy needs real booleans), the public options of `testfx.clj:469`, `:500`, `test_support/walk.clj:43`, `output/recording_driver.clj:72` and `rekordbox/onelibrary_fixture.clj:165`.
- Pinned "as-before" code: `animation/effects_pin_test.clj:317`, `:337`, `:350`, `:355` copy the old implementation on purpose.
- KEEP-NIL: `test_runner.clj:118` (a var's `:line` meta), `ui_test/grid_test.clj:736` (a label), `ui_test/status_bar_test.clj:64` (a `::none` sentinel), the counters at `timeline/recording_walk_test.clj:565-571` (`fnil` would read better: nit), and the nil→0.0 reads inside assertions (`input/link_test.clj:463`, `ui_test/timeline_editor_test.clj:1324`, `timeline/model_test.clj:945`, `services/show_clock_test.clj:419`), which make a missing value fail its comparison instead of throwing.
- KEEP-READER: `test_runner.clj:338` (`:dir` from the CLI).
- The model's own reader: `vibes/engine_fuzz_test.clj:498`, `:501`, `:518` `(or src :input)` mirrors `vibes/engine.clj:426`.
- `projectors_layout_test.clj:61` `eventually` swallows the timeout on purpose: the per-selector `is` after it names what isn't shown.
- Test builders with optional args (`rekordbox/apply_test.clj:28`, `rekordbox/timecode_test.clj:14`, `animation/effects/points_test.clj:55`, `timeline/quantize_test.clj:50`, `services/frame_service_test.clj:248`, `services/show_clock_test.clj:263`, `input/link_test.clj:434`, `:439`).

## 5. Batching (each batch's tests are its own namespaces, run with `-n`)
- **B1 UI kit** (17 files): `fixtures.clj` (`with-input-mapper`), `testfx.clj` (`fire-mouse-at!`, `click-slider-track!`, `fill-hex`, `fill-node!`; delete `modifier-click!` and `drag-node!`), NEW `ui_test/show_lock.clj`, and the callers zones, vibes, perform, zone_patterns, zone_groups_tab, rig_strip, step_grid, calibration_editor, modulator_editor, preset_param_editor, grid, main_window, trigger_editor, settings, item_effects. Tests: `clj -M:test-ui:mac-arm:test-ui-headless -n` each of those `laser-show.ui-test.*-test`. Merge it after or with 09 P5, which edits the same testfx area and the tooltip readers in the same files. safety_editor_test stays out.
- **B2 non-UI support** (about 22 files): NEW `test_support/files.clj` and `test_support/alloc.clj`, `output/jar_builder.clj`, `rekordbox/onelibrary_fixture.clj`, `test_support/isolation.clj`, and the callers of § 3.2 #8–#9. Tests: `laser-show.output.addons-test`, `laser-show.rekordbox.*`, `laser-show.state.rig-store-test`, `laser-show.state.persistent-test`, `laser-show.events.menu-system-handlers-test`, `laser-show.events.core-test`, `laser-show.perf.scorecard-test`, `laser-show.vibes.rotation-test`, `laser-show.vibes.watchdog-test`, `laser-show.output.sample-format-test`, `laser-show.profiling.frame-profiler-test`, `laser-show.idn.hello-test`, `laser-show.test-support.contact-sheet-test`, and, through the UI runner, `rig-report-test`, `addons-settings-test`, `app-lifecycle-test`. `core_test` and `projector_handlers_test` have other owners (tech-debt/04; /02 and the safety hunks): take only the temp-dir lines there.
- **B3 small slop** (about 14 files): § 3.4, § 3.5's `with-clean-positions` and `ran-types`, `timeline_record_test.clj:73`, `worker_test.clj:156`, § 3.2 #7 and #10. Tests: `laser-show.events.trigger-walk-test`, `laser-show.timeline.recording-walk-test`, `laser-show.timeline.shows-test`, `laser-show.animation.fit-guard-test`, `laser-show.state.history-walk-test`, `laser-show.vibes.engine-fuzz-test`, `laser-show.timeline.takes-test`, `laser-show.timeline.model-test`, `laser-show.test-support.contact-sheet-test`, `laser-show.common.worker-test`, `laser-show.events.handlers.vibes-test`, `laser-show.animation.generators-test`, `laser-show.animation.effects-coverage-test`, and in the UI runner `timeline-record-test` and `perform-test`. The two walks' changes need their default seeds green. The model changes are neutral, so no 200-seed sweep is needed. Leave `show_lock_test.clj:230` to tech-debt/10.

## 6. SAFETY / ORACLE
- **SAFETY**: `ui_test/safety_editor_test.clj:39-48` (`mouse-event!`) is copy #3 of § 3.2. Moving it to `ui/fire-mouse-at!` leaves the assertions alone, which AGENTS.md calls free, but the file is safety-listed whole (`commit-trailers.yml:43`), so the commit needs a `Safety-reviewed:` trailer. The owner decides.
- **SAFETY**: `idn/frame_rules_test.clj:34` (`finite-point?`) and `animation/safety_as_before*.clj`: leave them as copies.
- No ORACLE items: nothing in this area touches `test-resources/idn-reference/` or `idn/reference_test.clj`.
