# Dark means dark: as built, P1–P3

Branch `dark-means-dark/p1-p3`, worktree `../laser-idn-worktrees/dark-means-dark-p1p3`, base master `be9706c8`. Not merged: the integrator lands it (`plans/2026-12-13-alpha-readiness-review/brief-wave1.md`).

## Commits

| Commit | What |
|---|---|
| `65507006` | P1: `test/laser_show/events/dark_contract_test.clj`, one test per row R1–R19 (no R6), each asserting **Today** |
| `b067bea4` | P2: nothing unasked lights after Stop or during BLACKOUT (R1 R3 R7 R8 R9 R11 R12 R13 flipped) |
| `0fc864f7` | P3: one BLACKOUT on every tab; only a 1 s hold brings the light back (R4 R5 R7 R12 R15 R16 R18 flipped, R6 added) |
| `9257bf36` | deslop: `engine/blackout-on` takes the state alone; the pin's Escape helper drops `:visible` |

## Citations re-found at `be9706c8` (the pin's)

- `cue-timing/activate-cue`: `animation/cue_timing.clj:261` (now `:269` with `let-go-of-held` above it), `[playback cell run-id opts]`.
- `grid/start-cue` is `timeline.playback/start-cue` (`timeline/playback.clj:77`); the grid's callers are `handle-grid-trigger-cell` and `handle-grid-activate-cell` (`events/handlers/grid.clj:38`, `:55`).
- Shows: `start-show` (`events/handlers/shows.clj:20`), used by `:shows/play` and `:shows/toggle-run`; the timeline editor's Play is `handle-play` (`events/handlers/timeline.clj:561`).
- Timecode's take-over: `handle-show-clock-apply-chase` (`events/handlers/timing.clj:211`), with the private `install-chase` (`:197`) still the opener.
- `grid/stop-chase` is gone; `h/toggle-chase` (`events/helpers.clj:189`) does its bookkeeping.
- BLACKOUT: `toggle-blackout` (`vibes/engine.clj:471` at base), split into `go-dark` and `bring-light-back`.
- Esc: the hidden Transport item (`views/components/title_bar.clj:143` at base); `keyboard/decide` (`input/keyboard.clj:48`).
- New/Open: `persistent/reset-session` (`state/persistent.clj:215`), reached by `default-show-state` and `apply-loaded-project`. `new-project-state` no longer exists.
- The pipeline: `events/core.clj` `inner-pipeline` (`:640`). `timing/wrap-blackout` sits under `show-lock/wrap-show-lock`.

## Tests run (all focused, mac-arm)

- P1: `-n laser-show.events.dark-contract-test` green at base (18 tests).
- P2, red first: cue-timing-test (5 fails), timing-handlers-test (5), projector-handlers-test (3) before the code. The walk's invariant 3 fails at seed 20261201, and the vibe fuzz's invariant 1 at seeds 20261118, 7 and 4242, when the old `activate-cue` and pipeline are swapped in with `with-redefs`. Green: 23 unit namespaces (694 tests); UI dark-controls, perform and toolbar (46 tests).
- P3, red first: engine-test's new hold tests failed 15 assertions against the P2 engine, loaded from HEAD in the REPL. The pin's P3 rows were flipped after the code, not red first. Green: 22 unit namespaces (670 tests) and 8 UI namespaces (dark-controls, perform, toolbar, keyboard-trigger, menu-bar, settings, vibes, projectors-layout: 117 tests). css colour-literals and theme tests, comments-test and docs-test pass. kondo on `src test scripts` is clean at `--fail-level warning`, and the reflection check passes.
- Frames: `debug-output/dark-cue-before.png` (the old `activate-cue`) and `dark-cue-after.png`, cue `[0 0]` of the starter state. They are byte-identical (6875 B): a cue played alone draws the same. The render isn't touched.

Not run, by the lane rule: the full unit, UI and dev-mode suites, `TRANSPORT_FUZZ_SEEDS=200` and `VIBE_FUZZ_SEEDS=200` (the plan asks for both before the merge), `engine-soak-test`, and the `^:timing` tests.

## Deviations, and why

1. **R17 and `saved-blackout-action-turns-blackout-on-test`:** there is no `{:type :blackout}` binding (legacy-removal Q5 A), so `triggers.clj` is unchanged. A learned BLACKOUT key is `{:type :vibe :role :blackout}`: it presses and releases, so it gets the hold. R7 tests that through a MIDI note.
2. **The vibe engine changed in P2 too.** The plan said it wouldn't. With R3's rule, the bed's restart on the light's return found a stopped transport holding cues, and let them go. `bring-light-back` now sets `:playing? true` before it re-enters the look, and still dispatches `:transport/play`.
3. **The watchdog reports a BLACKOUT hold** past `:max-hold-secs` (`vibes/watchdog.clj` `due`). Before, it timed only VIBE and the pulsed roles, so a held key whose release was lost could have brought the light back minutes later. README §OSC and §Safety say so.
4. **A tap's notice** is built in the engine with id `[:blackout-hint t]`, not with `h/show-notice`. That function's random id broke the vibe fuzz's determinism (invariant 11) and its locked-vs-unlocked check (07 inv 8).
5. **MIDI Clock and MMC Stop** call `handle-transport-stop`, so they now turn the test pattern and Identify off too (decision 7 applies to every Stop).
6. **`subs/dark-status`** isn't nil during BLACKOUT with nothing held: Perform's banner needs its hint line then. The chip shows only while cues are held.
7. **The Projectors note:** decision 7's note replaces the old "BLACKOUT is on (Perform), so the pattern stays dark" and comes first. The pattern button is disabled during BLACKOUT unless the pattern is on; Identify is disabled during BLACKOUT.
8. **The toolbar's gap:** separators with 12 px padding either side of `#blackout-btn`. `#blackout-hold-bar` is a ProgressBar sampled every 40 ms from the hold's `:at` (its user data).
9. **R6** renders `toolbar/blackout-button`, then fires JavaFX `MouseEvent`s through `:vibe/pointer` in the pipeline.
10. **README and QUICKSTART:** P3's words (BLACKOUT, Esc, the hold, OSC). "Stop (blackout)" stays until P4.

## What's left

- P4, the words (`#stop-btn`'s tooltip, "Stop streaming", Transport → Stop, the Shows bar's HELD, README `:46`), on its own branch after this one.
- `timeline/recording.clj:193`: a stopped transport opening during BLACKOUT, which the recording logs as "blackout off", can't happen now. It's dead and harmless; the lane didn't own the file.
- Manual (hardware): BLACKOUT's hold from a touch screen and from a learned MIDI note, and from a TouchOSC button that sends its release. Not added to `plans/2026-11-25-manual-checks.md`, which the safety lane owns.
