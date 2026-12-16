# Scanner tuning: as built, P0 and P1

**Branch:** `scanner-tuning/p0-p2` (worktree `../laser-idn-worktrees/scanner-tuning-p0p2`), from `beyond-gaps/plans` `03659721`. Stopped after P1: P2 waits for the owner's safety-stage yes on ST-1.

## Commits

| Hash | Subject |
|---|---|
| `f73e2226` | test(scanner-tuning): P0 pins, the sent-frame golden and the fit guard at 30,000 pts/s, recorded on today's code |
| `4b439b7a` | feat(scanner-tuning): P1, the pure stage animation/scanner_tuning.clj, unwired |
| `5df84b6d` | refactor: deslop scanner-tuning/p0-p2 |

## What was built

**P0 (no behaviour change)**
- `laser-show.backend.sent-frames-golden-test` (`test/laser_show/backend/sent_frames_golden_test.clj`) and `test-resources/sent-frames/golden.edn`: one IDN laser `:p` at 30,000 pts/s, `fit-guard/defaults`, 120 BPM. There are four setups (none; Corner Pin with top-left at (−0.9, 0.9) plus Axis Transform mirror X; limit `[-0.6 -0.6 0.6 0.6]`; the whole range with the bar `[-0.2 -1.0 0.2 1.0]` blocked) and twelve cues (8 presets, text "AB", TEST_30K.ILD, GHOST.ild, square + circle). Each frame is `offline-render/sent-frame` digested with `rig-shows/digest`, beside the fit record's `:points-in :points :dim-pct`. `record-golden!` writes it.
- `fit-guard-test/guard-at-30000-pts-before-tuning-test`: the "today" column of 01-contract §6 (1,400 / 1,500 / 3,000 / 1,600 points, the 3,000 with `:dim?`), plus `recount` to 1,502. With no reserve, P2 has to leave all of these as they are.

**P1 (pure, wired to nothing)**
- `laser-show.animation.scanner-tuning` (`src/laser_show/animation/scanner_tuning.clj`): `defaults`, `settings`, `counts`, `tune` and `added`. `tune` and `added` share the private `plan` (R0–R4 as ops: `{:at i :stage :lit-hold|:dark-hold|:origin-hold|:jump :n …}`, sorted by index and then stage). `build` materialises them, and R5 (`shifted`) runs last. It takes every ★: µs turned into points at the rate (ST-2), the shift later only (ST-5), the wrap treated as a jump (ST-6).
- `fit-guard`: `same-place` and `corner-cos` are now public (still `^:const`), and so is `shares`, each with a docstring. Nothing else changed: the P0 golden and the whole of `fit-guard-test` pass.

## Tests run (focused only)

- `clj -M:mac-arm:test -n laser-show.animation.scanner-tuning-test -n laser-show.animation.fit-guard-test -n laser-show.backend.sent-frames-golden-test -n laser-show.comments-test -n laser-show.or-defaults-test -n laser-show.docs-test`: 55 tests, 33,571 assertions, 0 failures.
- `scanner-tuning-test` is 16 tests. It checks §1's and §2's tables and frames A–F point by point (to 1e-9). It also checks D's 120° and 180° turns and the octagon. The property tests (T-1, T-3…T-8) run 3 seeds by default (150 generated frames per seed, plus 4 preset or ILDA frames per seed), and a failure is shrunk with `walk/shrink`.
- A 40-seed run at the REPL was green (walk/seeds redefined; not the 200-seed sweep, which the integrator owns).
- Red runs:
  - The golden fails on every row when `sent-frame` is redefined to drop a point.
  - With R3's end hold set to `jump-hold` alone (no `max` with the shift), T-1 and T-8 failed 223 times, each shrunk to a 3-point frame.
  - The examples were checked at the REPL before the tests went in.
- kondo (`src test scripts`, `--fail-level warning`): 0 errors, 0 warnings. The reflection check passed (no new warnings, baseline unchanged).

## Deviations

- **Beat 12.75 added to P0's beats** (01-contract §7 names 0, 0.5 and 1.25). At those three beats GHOST.ild plays 109, 1,008 and 450 points, so the guard thins nothing. Its one frame over the budget (1,545 points, frame 191) plays at 12.73–12.77. So every cue is also pinned at 12.75, where the guard thins GHOST to 1,500.
- **The golden holds the fit record's counts** beside each frame's digest: this is the fit-guard pin on the real path.
- **EARTH.ILD is left out** of the ILDA frames the tests use: the reader refuses it (it starts `LAZR`; `test-resources/ilda-files/SOURCES.md`).
- Rule readings the contract left open, each checked by T-1/T-7:
  - A corner's legs are the moves into its first sample and out of its last.
  - A run whose first lit sample sits off its origin has a lit stay of 0 at the origin, so line-end copies go there with the run's first colour.
  - The dark hold before the first run goes after the first sample of its stay inside the frame (after sample 0 when the wrap arrives there).

## Contact sheets

- The output path's frames don't change in P0–P1: the stage is wired to nothing, and the P0 golden passes on the P1 tree.
- An evidence sheet of the stage by itself: `test-results/scanner-tuning/p1-stage.png`. Rows: untuned, and tuned with 01-contract §1's settings at 30k. Columns: square, star, text "AB", TEST_30K. Point counts go from 65/81/123/1415 to 72/89/174/1499.
- With no mirror lag, the shift shows as a dark start on each line. P4's `:galvo` row is the real before and after.

## What's left

- P2, after the owner's ST-1 yes:
  - `routing/rig.clj` puts `:scanner` in `:outputs`;
  - `frame_service/laser-frame` passes `added` as the guard's reserve;
  - `fit-guard/guard` and `recount` take the reserve and the tuning points (§6);
  - `multi_engine/show-frame` runs `tune` inside the fn that `guard-safety` wraps, after `apply-projector-effects`;
  - `[:scanner-tuning id]` becomes an error key;
  - `tuned-golden.edn`;
  - P2's tests (00-plan §8).
- P3 and P4 belong to the other lanes.
