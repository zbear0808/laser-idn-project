# Test-pyramid review 2026-12-08: overview

**Status:** Review (2026-12-08)   **Last verified against:** `8045f8f9`
**Depends on:** none   **Supersedes:** none   **Related:** `plans/2026-12-04-tech-debt/` (02, 05, 06, 08, 09: all still Proposed, nothing built), `plans/2026-12-03-improvement-review/06-testing-build-tooling.md`

Paths are under `src/laser_show/` unless they start with `test/` or `plans/`.

## Start here

- **The lens.** Tests that run the app's machinery (TestFX, the event pipeline, threads, clocks, sockets, files) to check something a pure function computes, and source functions that mix a decision with I/O or hidden state so their logic can only be tested the long way. Shared brief: `brief-review.md`.
- **How it ran.** Five read-only reviewers, one per perspective (§ 1), on `8045f8f9`, using master's last green CI times (run 48007269405). Three fresh reviewers then checked every High finding and the two bug claims against the code (`verify-a.md`, `verify-b.md`, `verify-c.md`). **None was refuted; most were confirmed with corrections**, and the savings below are the corrected ones. No suite was run: every number is from CI times and reading.
- **The verdict.** The suite is not upside down: most handler, sub and pure-dir tests already call the pure function. The waste is concentrated in a few places: production timings tests can't shorten, status logic decided while reading atoms and the clock, rule tables run again through widgets or threads, and pure logic stuck inside views and listeners.
- **What it buys (estimates).** About **30–35 s of the unit suite's 189 s** (~17 %) and about **60–70 s of each Linux UI run's 627 s** (~11 %), similar on Windows and more on macOS (the two slowest macOS tests alone are 56 s). Plus first direct tests for about a dozen functions nothing tests today, and one user-facing bug.
- **A real bug.** The MIDI channel filter field (`views/…/midi_settings.clj:40-51`, `:132-136`): typing `16`, `,` or `-1` leaves an empty filter, so all MIDI except timecode goes silent; `1, x` silently clears the filter to all channels; `1, 16` drops 16 without a word (verify-c).
- **A tool.** A parallel lane is building the `test-pyramid` skill with deterministic scripts that find these tests and functions (branch `test-pyramid-review/skill`, note `as-built-skill.md` there).
- **Answered** 2026-12-08: all ★. The build is `10-build.md` (lanes in its § 10).

## 1. Reports

| # | Perspective | File | Findings | High | High verdicts |
|---|---|---|---|---|---|
| 01 | TestFX tests that check pure logic | `01-ui-tests.md` | 9 + 5 source | 3 (F1–F3) | 3 confirmed with corrections (verify-a) |
| 02 | Thread, clock and runtime tests | `02-threads-timing.md` | 15 + 5 source | 0 (F4 should-fix and S2 also checked) | F4, S2 confirmed with corrections (verify-b) |
| 03 | Event-pipeline and file-bound tests | `03-event-pipeline.md` | 13 | 1 (F1) | confirmed (verify-b) |
| 04 | Impure source: output, input, services | `04-impure-runtime-src.md` | 8 | 2 (F1, F4; F2, F3 checked with F1) | F2 confirmed; F1, F3, F4 confirmed with corrections (verify-b) |
| 05 | Impure source: events, state, views, pure dirs | `05-impure-app-src.md` | 12 | 2 (F1, F2; F4, F7 also checked) | 4 confirmed with corrections (verify-c) |

Each checked finding carries a `> **Verdict:**` line under its heading.

## 2. Cross-cutting themes

**T1. Timings tests can't shorten** (02 S2, F5, F6, F7, F13; 03 F1–F3; 04 F6). The engine's `REOPEN_MS`, `STOP_JOIN_MS`, `CLOSE_MS`, `STUCK_MS` are `^:const` and inlined, so eight tests (~22.5 s) wait production time. Two more already take a shorter time and don't use it: `discovery/scan`'s `:timeout-ms` (3.2 s test, the same finding in three reports) and `rig-store/submit!`'s delay (~3.2 s across four tests). **Central fix:** use the existing parameters now; for the engine, the choice in D-1. ~15 s unit, ~5 s UI, plus ~5 s from the existing parameters.

**T2. Status logic decided while reading** (02 F1–F5, S1; 04 F1–F3). `engine-status` and `stuck?` (`backend/output_runtime.clj:197-245`) choose one of seven statuses while reading five engine atoms, a Thread and the clock; `driver/sanitize-status`, `poll-driver-status!` and `busy-message` have no direct test; the "at most 4 writes a second" windows (`test/…/output_lifecycle_test.clj:352`, `:405`) can never fail, and the dedupe they name (`output_runtime.clj:306`) has no test. **Central fix:** a pure `projector-status` over the gathered facts, `stuck?` taking `now-ns`, tables for the three helpers, one real dedupe test. ~9–10 s, plus ~2 s from the windows. Keep the busy-send/busy-then cases (the only test of `report-error!` clearing `:busy?`) and add an `:opening-since-ns` check (verify-b).

**T3. Clock, random ids and the machine read inside handlers and pure dirs** (05 F1–F3; 03 F5, F6; 04 F7; 02 S5). 21 callers of the wall-clock fallback `h/current-time-ms`, 28 `random-uuid` lines in `events/`, 13 more in `timeline/` that tech-debt/02 P4 misses (plus `recent_file.clj:79`), `user.home` reads, debug toggles that flip globals, five walks and a property test that redefine `random-uuid`, and 26 private copies of "run the event as the agent does". **Central fix:** tech-debt/02 P1–P4 with the recounted site list, and tech-debt/09 P1's shared `run-event` with a `:clock` option. Seconds: ~0; gain: walks compare whole results with `=`.

**T4. Pure logic stuck in views and listeners** (01 S1–S5, F7, F9; 05 F5–F9; 03 F10). The timeline editor's canvas callbacks (pure, private, untested, in a 1,069-line file), the step grid's "new cell?" check, the drag payload decision, painter label text, the Link sync button's four states, pad tooltips, `subs/connection-status`'s ~40 lines, three copies of one number parser, eight view callbacks that call `events/dispatch!` instead of returning an event (40 stubs of `dispatch!` in tests). **Central fix:** move each into a pure fn beside its view or into `timeline/canvas_input.clj`; a shared description-level test helper (01 F9) so render-only UI tests become data tests.

**T5. Rule tables run again through widgets or threads** (01 F2–F6, F8; 02 F8–F11; 03 F7, F8; 05 F8). The show-lock refusal family (12 tests, 35.5 s Linux, re-proving `applied-control` about 30 times), clipboard paste matrices, bad-text typing tables, 100 identical mouse motions, `cells-grow` at many window sizes, `draw-fps` repeating `update-stats`, 6 fps config rows, Link rows repeating `beat-correction-test`, a corrupt-zip table repeating `persistent_test`. **Central fix:** one wiring check per path, the table in a unit test.

**T6. Mechanisms no test reaches directly** (found across all five): `commit-field`'s put-back (`views/components/commit_field.clj:43-70`), `parse-port`, `MAX_STATUS_ENTRIES`, the `publish-status!` dedupe, `aligning?`, learn's `takes?`, `app/load-rig`'s decision, the two debug toggles, the menu's unreadable-default-show branch (`menu.clj:119`). These go first (Phase 0): they are the net under every shrink.

## 3. Ranked priorities

Seconds are corrected estimates per CI run; U = unit suite, L = Linux UI. Area numbers in brackets.

### Phase 0: safety net (new unit tests, nothing removed)
1. Direct tests for T6's list, and tables for `sanitize-status` (with the 64 cap), `poll-driver-status!` and `busy-message` [02, 03, 04, 05]. S.
2. A real `publish-status!` dedupe test: write the status into app state with `events/write-state!` between two calls (verify-b's correction) [02]. S.
3. Unit tables for the timeline canvas callbacks once they're public (with Phase 2 item 6) [05].

### Phase 1: quick wins
1. **Fix the MIDI channel filter** through `commit-field`: reject any bad or out-of-range token and put the text back; blank means all channels (D-3) [05 F7]. S.
2. `slow-discoverer-times-out-test` at 200 ms; the "3 s" text as a pure fn (`output/discovery.clj:147-156`) [03 F1, 02 F6, 04 F6]. ~2.8 s U. S.
3. Rig writer tests on a 100 ms delay, sleeps replaced by tech-debt/09's `holds-for` [03 F2, F3, 02 F7]. ~2.3 s U. S.
4. Delete the status write-rate windows after Phase 0 item 2 [02 F4]. ~2 s U. S.
5. Delete `draw-fps-follows-the-scan-rate-test`; the 6 fps rows of `config-repeats-within-250ms-test` as a `config-due?` table (`idn/driver.clj:72`) [02 F8, F9, 04 F9]. ~3.2 s U. S.
6. UI shrinks: 100 motions → 3 [01 F2], `cells-grow` at one size [01 F6], clipboard matrix to one check per paste path [01 F5], bad-text tables to one entry per field after `parse-port` is tested [01 F4, 05 F8], add-on install without the two restarts [01 F8]. ~20 s L (more on macOS). S.
7. Small: `renders-once-per-tick-test`'s sleeps, `rekordbox.read-test` on one `:once` stick, `menu_file_handlers_test`'s duplicate pipeline checks, unused fixtures [02 F11, 03 F7, F8, F12]. ~1.2 s U. S.

### Phase 2: structural
1. **Engine timings tests can shorten** (D-1) [02 S2, F13]. Tier-2: output lifecycle, so it adds a walk step if the contract moves, and the integrator runs `OUTPUT_WALK_SEEDS=200`. Also cover `output_runtime.clj:378`, `STATUS_INTERVAL_MS` and the fixture at `test/…/projector_drivers_test.clj:560`. ~15 s U, ~5 s L. S–M.
2. **Pure `projector-status`**, `stuck?` on `now-ns` [04 F1, 02 S1]. Runs 4 times a second, not per frame. ~9–10 s U. M.
3. Detail-panel resize on `ui/fire-drag!` after one probe run; keep one short robot drag for hit-testing (D-5) [01 F1]. ~10 s L, up to ~48 s macOS. S.
4. A description-level test helper, then the render-only tests on it [01 F9]. Up to ~15 s L. M.
5. Show-lock family: one adapter test per control kind (spinner, text via `commit-field`, toggle, radio menu item, choice box, colour picker, gesture slider) plus a description table of lockable controls; each feature keeps one refusal and the extra checks verify-a lists (D-4) [01 F3]. ~15–20 s L. M.
6. `timeline/canvas_input.clj` for the editor's canvas callbacks [05 F5]. Brings `timeline_editor.clj` under 1,000 lines. ~3–5 s per OS. M.
7. `load-rig`'s decision as a public pure fn in `app.clj` or a new namespace above `state.history` and `state.rig-file` (not in `rig-file`: require cycle) [05 F4]. ~1 s L. S.
8. View callbacks return events instead of dispatching; the step grid's `paint-step`, the drag `payload-of`, painter text fns, the Link button and `connection-status` as pure fns [05 F6, F7, F9; 01 S1–S5, F7; 03 F10]. ~5 s L. M.
9. tech-debt/02 P1–P4 with the recounted sites, and 09 P1's `run-event` with `:clock` (D-2) [05 F1, F2, 03 F5, F6]. 0 s; walks gain `=`. M.
10. Learn's capture rule as a pure `fader-step` and public `takes?` [03 F4]. ~0.6 s U. S.

### Phase 3: on the frame path or blocked
1. tech-debt/06 P0–P1 (the streaming loop as pure steps; 9 clock reads at `backend/streaming_engine.clj:376-462`), then four of five pacing tests on virtual time [04 F4, 02 F12]. ≤ ~5.6 s U. L. Needs the allocation scorecard before and after, and **the owner's yes** if the sanitize call (`:418`) moves: safety stage.
2. Link's `check-beat!` as pure steps (`input/link.clj:248-262`), with or after tech-debt/08 phase B [04 F5, 02 S4, F10]. ~1.5 s U. M.
3. Show time's runtime out of `animation/` (tech-debt/05 P1), so pure-dir tests stop setting up app state [05 F3]. M.
4. `tick!`'s three wall-clock reads → the passed `now-ns` (`services/show_clock.clj:204`, `:239`, `:276`) [02 S5, 04 F7]. S.

## 4. Dependencies

- Phase 0 before every shrink in Phases 1–2: each deletion names the unit test that now holds its rule.
- Phase 2.1 and 2.2 touch `output_runtime.clj` and the streaming engine: one lane, in that order, then the 200-seed output walk. 2.1 also shortens the UI fixture in `projector_drivers_test`.
- Phase 2.4 (the description helper) comes before 2.5's table and the render-only conversions.
- Phase 1.3 and Phase 2.9 use tech-debt/09's `holds-for` and `run-event`: build those first or in the same lane.
- Phase 3.1 is tech-debt/06 itself; this review adds only the test list it frees.
- Nothing here changes a safety limit or moves a stage. The safety, history and show-lock tests are pure already and are reported only.

## 5. Questions for the owner

- **D-1. How tests shorten the engine's waits.** Today the engine's reopen, stop, close and stuck times are fixed at compile time, so eight tests wait the real 1–3 s each. (a) ★ Drop `^:const` and let tests rebind them with `with-redefs`, as `h/notice-ms` and `rig-store/write-delay-ms` already are: small, no new arguments; costs `(long …)` hints at interop sites. (b) Make each a field set when the engine is made: explicit, but new arguments and defaults through the runtime. Blocks Phase 2.1.
- **D-2. Where the work lives.** (a) ★ Update tech-debt/02 (site list), 09 (`run-event :clock`, `holds-for`) and 06 (its freed tests) in place, and write one new plan for the rest of this review: no duplicate homes. (b) A new plan per phase here, citing the tech-debt plans. Blocks writing plans.
- **D-3. What the MIDI channel field accepts.** A typo now silences MIDI. (a) ★ Any bad or out-of-range channel refuses the edit and puts the old text back; blank means all channels. (b) Drop the bad parts and keep the rest, with a notice. Blocks Phase 1.1.
- **D-4. Fewer show-lock UI tests.** Today each feature proves in a real window that a locked control snaps back. (a) ★ One window test per kind of control plus a data table that every lockable control is wrapped; each feature keeps one refusal and the checks that test more than the wrapper (menu stays open, rebinding, per-character typing). (b) Keep all 12 as they are (~35 s Linux per run). Blocks Phase 2.5.
- **D-5. The timeline detail-panel drag.** The fast fired drag skips checking that the 5 px handle is hit by a real mouse. (a) ★ Fired drags in both tests plus one short real-mouse drag (~20 px) that checks the hit. (b) Fired drags only. (c) Keep both real drags (~56 s on macOS). Blocks Phase 2.3.

Reply all ★, or name the ids you'd change.
