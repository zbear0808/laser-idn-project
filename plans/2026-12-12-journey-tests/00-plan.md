# Journey tests: end-to-end user stories in the headless UI

**Status:** Proposed (2026-12-12)   **Last verified against:** 80bead59
**Depends on:** none   **Supersedes:** none   **Related findings:** 2026-12-03-ux-review 09 (task analysis, 18 tasks)
Companion: `plans/2026-12-12-agent-usability-runs/` (it reuses this plan's simulated studio, P1).

## Start here
Nothing is built. Read §1 and §7, answer §10 (Q1–Q5), then P1 (the studio), which both plans need. Tier 1–2: only `test/` and `dev/` change, no `src/` behaviour, so no contract doc; P4 may add stable `:id`s to views (Tier 0).

## 1. Current behaviour
- ~60 TestFX namespaces in `test/laser_show/ui_test/` each check one feature: one dialog, one tab, one menu (`toolbar_test`, `rekordbox_import_test`, `timeline_editor_test`, ...). Each test mounts the app on `starter/starter-state` through `fixtures/with-app` (`test/laser_show/ui_test/fixtures.clj:192`), runs a few actions, asserts on state with `ui/wait-for!` (`testfx.clj:255`).
- Cross-feature flows are tested below the UI: `backend/output_runtime_walk_test` (lifecycle), `events/*_test` (pipeline), `services/replay-show` goldens. No test says "a new user adds a laser, draws a cue, hits Stream, and light reaches the DAC".
- Simulation pieces already exist, scattered:
  | Piece | Where |
  |---|---|
  | Loopback fake DAC that decodes IDN and runs `wire/check` | `idn-mock.receiver` via `dev/laser_show/output_watch.clj:138` (`watch!`, dev classpath, test mode only) and `with-fake-dac` in `test/laser_show/backend/engine_wire_test.clj:25` |
  | Simulated CDJs | `src/laser_show/input/djlink_sim.clj:52,121` (`start!`, `add-deck!`, `play!`, `seek!`...) |
  | Real-shaped MIDI and OSC messages and a fake MIDI device | `test/laser_show/input/fixtures.clj` (`short-message`, built from `overtone.midi`/`overtone.osc`); handlers `input/midi.clj:82`, `input/osc.clj:124` |
  | A manual show clock | `fixtures/with-clock` (`fixtures.clj:310`); `start-test!` runs none (`app.clj:348`) |
  | Rigs of N lasers, a starter state, temp dirs, seeded walks | `test_support/rigs.clj:22`, `starter.clj:98`, `files.clj`, `walk.clj` |
  | Real keyboard/mouse via TestFX, with screenshots on failure | `testfx.clj`, `fixtures.clj:111` |
- Gaps: no one place assembles these into a "studio"; a journey has no helper for "switch tab, open dialog, do N steps, assert on the lit output"; no test asserts on **what the DAC received** after UI actions; no journey crosses a save, quit and reopen (`persistent.clj`, `rig_file.clj`).

## 2. Root cause
Tests grew per feature and the fixture is one-test-one-mount. Journeys need a longer-lived world with devices on its edges, and a way to assert on the outside (wire bytes, files, undo history), not just `[:ui ...]` state.

## 3. Reuse / extend
| Existing | Use |
|---|---|
| `fixtures/with-app`, `with-clock`, `with-input-mapper` (`fixtures.clj:192,310,298`) | Mount, clock and input for every journey |
| `testfx.clj` (`click!`, `fill!`, `drag-by!`, `fire-menu-item!`, `wait-for!`) | All UI actions; no direct `dispatch!` for a step a user does (the AGENTS rule: exercise the real input) |
| `idn-mock.receiver`, `output_watch.clj` | The fake DAC; P1 lifts the receiver part into `test_support` so it isn't dev-only |
| `djlink_sim.clj` | Simulated decks for the DJ journeys |
| `test_support/walk.clj` | Seeded random journeys in P5 |
| `test_support/contact_sheet.clj` | Frame check at the end of a drawing journey |

## 4. Changes per namespace
- `laser-show.test-support.studio` (NEW): `(with-studio opts f)`. Mounts the app (as `with-app` does), starts N fake DACs on loopback, adds N projectors pointing at them, optionally the show clock, the input mapper, and simulated decks. Yields a map `{:dacs {id receiver} :clock at-ms :send-midi! :send-osc! :decks ...}`. One fixture, so journeys and agent runs (companion plan) build the same world. Why NEW: the pieces in §1 have no single owner and `watch!` is dev-only.
- `laser-show.test-support.journey` (NEW): small helpers over `testfx`: `(step! "name" f)` records a step name for the failure screenshot and report; `(dac-lit? id)`, `(dac-dark? id)`, `(dac-frames id)` read the fake DAC's datagrams through `wire/check`; `(restart-app!)` stop, remount on the same temp rig file and project, for save/reopen journeys.
- `laser-show.ui-test.fixtures` (existing): `with-app` stays; `with-studio` calls its pieces rather than copying them (extract `mount!`/`unmount!` from the body at `fixtures.clj:192`).
- `test/laser_show/journey/*_test.clj` (NEW dir): one namespace per journey (§7).
- `dev/laser_show/output_watch.clj` (existing): reuses the lifted receiver helper; behaviour unchanged.
- Test runner: journeys get `^:journey` metadata; unit run excludes them (like `^:timing`), CI runs them in the headless UI job. **Check:** `test/laser_show/test_runner.clj` option names (unverified).

## 5. State placement
No new app state. Test-only atoms live in the studio map. Temp rig file and project folder via `isolation/isolated` (`test_support/isolation.clj:76`).

## 6. Events and effects
None new. Journeys drive real input (clicks, key presses, MIDI/OSC through the handlers at `midi.clj:82`, `osc.clj:124`), so the real dispatchers are exercised.

## 7. Journeys (data, with the assertion that makes each worth having)
| # | Story | Cross-feature assertion |
|---|---|---|
| J1 | First light: fresh app, Projectors → Add Manual (IDN, loopback), Grid → hit a starter cue, Stream | fake DAC receives frames, `wire/check` = [], status bar shows streaming |
| J2 | Build a look: new cue, add effect, add modulator, set zone, save as preset | cue renders non-empty frame; contact sheet equals golden; undo ×N returns to empty |
| J3 | Safety: set a zone over the audience, BLACKOUT mid-stream, show lock | DAC goes dark within N frames; zone clamp holds on the wire. **Safety-stage tests are read-only here: no limit value is touched** |
| J4 | Live set: map a MIDI note to a cue and a CC to a fader via Learn, then play them | MIDI message → light on DAC; fader CC changes brightness on DAC |
| J5 | Timeline show: create a show, place cues, play from the clock, scrub | DAC frame at t matches the show's cue at t |
| J6 | DJ sync: sim two decks, load a track, rekordbox import, follow master | the show follows the deck's position; deck loss goes dark per the dark-means-dark rule |
| J7 | Save, quit, reopen: edit everything above, `restart-app!` | state and DAC output after reopen equal before |
| J8 | Break things: laser unplugged mid-stream (close the fake DAC), bad file open, add-on failure | a problem is shown and the app keeps running; no uncaught exception (the fixture already fails on one) |

Invariants: every journey ends with the fake DAC's `wire/check` = []; no journey writes outside its temp dirs; a journey is deterministic (manual clock, fixed seeds) and ≤ 30 s on CI.

## 8. Tests (the deliverables are tests; named vars)
- P1 `test-support.studio-test/studio-streams-to-each-dac-test`, `.../studio-isolates-files-test`.
- P2 `journey.first-light-test/first-light-test` (J1), `journey.restart-test/save-quit-reopen-test` (J7).
- P3 J2–J4, J8. P4 J5–J6.
- P5 `journey.random-walk-test/ui-walk-test`: seeded random clicks over visible controls, invariant "no uncaught, DAC check clean"; `JOURNEY_FUZZ_SEED` / `JOURNEY_FUZZ_SEEDS` as AGENTS.md prescribes.

## 9. Out of scope / alternatives considered
- Real hardware, real network scan: stay off (AGENTS: no hardware).
- Replacing `ui_test/*`: refactor, don't replace; per-feature tests stay. Journeys are few and slow on purpose.
- Screenshot-diff of whole windows: flaky across OS; use state, DAC bytes and contact sheets.
- Per the test-pyramid skill: a journey must not check what a pure fn computes; each asserts at a seam between features.

## 10. Phases, lanes, questions
| Phase | Content | Branch |
|---|---|---|
| P1 | `studio`, `journey` helpers, `^:journey` runner tag, J1 | `journey-tests/p1-studio` |
| P2 | J7 restart, J8 faults | `journey-tests/p2-restart-faults` |
| P3 | J2, J3, J4 | `journey-tests/p3-build-safety-input` |
| P4 | J5, J6; missing `:id`s found on the way | `journey-tests/p4-timeline-dj` |
| P5 | seeded UI walk | `journey-tests/p5-walk` |
P3 and P4 can be parallel lanes after P1 (own files: separate namespaces; shared: `studio`, owned by P1). Focused tests only; the integrator runs the suites.

**Questions for the owner**
- Q1 Where do journeys run? (a) Own CI job on Linux and Windows, ≈ 5 min ★ keeps the main UI job fast; (b) in the existing UI job; (c) local only. Blocks P1.
- Q2 `^:journey` tests on macOS CI? (a) non-blocking like the rest ★; (b) skip. Blocks P1.
- Q3 Journey count: start with J1, J7, J3 then grow? ★ yes; or all eight before merging anything. Blocks P1 scope.
- Q4 May journeys add stable `:id`s to views as found (Tier 0)? ★ yes.
- Q5 Is J3 (safety journey) read-only on the safety stage, as written? ★ yes (new tests are free per AGENTS); a changed expected value would need your yes.
Reply all ★, or name the ids you'd change.
