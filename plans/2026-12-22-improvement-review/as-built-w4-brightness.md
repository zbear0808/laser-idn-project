# As built: the brightness lane, wave 4 (D19)

**Status:** Done (2026-12-23)   **Branch:** `improvement-review/w4-brightness`, from `66bbba55`   **Commit:** `82ef9f4f`

## Contract, written before the change

A cue's picture goes through, in order:
1. its own effects and Reroutes;
2. a replaying show's recorded look;
3. the effects grid's lit effects in reading order, without the Masters;
4. the grid's lit Masters (an Intensity that follows fader 1), from any cell or group: the **live** fader;
5. the show's fader 1 curve, while it plays and isn't handed back: the **recorded** fader.

| Live fader 0.8, and | Brightest channel | Before |
|---|---|---|
| a Master, then a white Set Color cell; curve at 0.5 | 0.4 | 0.8 |
| the same, curve at 0.2 | 0.16 | 0.8 |
| the same under the show's own look, curve at 0.2 | 0.16 | 0.8 |
| a Master and the Set Color in one cell; curve at 0.5 | 0.4 | 1.0 |
| that cell, no curve, or the curve handed back | 0.8 | 1.0 |
| the Master switched off, Set Color on; curve at 0.5 | 0.5 | 1.0 |
| that mixed cell on a grid cue beside the show | 0.8 | 1.0 |

Live × recorded, each once, as before. The curve comes after the Master because it is never above 1: a Master edited to brighten can't lift the picture back over it.

## What changed
- `vibes/faders.clj`: `masters-last` (NEW) orders effects, where `frame_service.clj` ordered whole cells. A disabled Master, or one in a disabled group, still does nothing.
- `services/frame_service.clj`: the grid's chain is flat, Masters last; the curve's dim joins its end instead of the look's.
- `timeline/` needed no change. The safety stage is untouched.
- `a-master-cell-runs-last-test` pinned "a cell with more than a Master keeps its place"; D19 reverses that, so its assertion was replaced.

## Checks
- Red: 18 of 32 assertions in the two tests named in the commit. Green after.
- Focused: every namespace in `services/`, `timeline/` and `vibes/`, plus the recording handlers, subs, multi-engine, comments, docs, or-defaults and the scorecard: 815 tests, one failure (a docstring a line too long), fixed; comments, docs, frame-service and show-clock-replay re-run green. The replay golden didn't change.
- kondo on `src test scripts`: clean. Reflection check: passed, before that docstring edit.
- Not run, as lanes don't: the full suites, UI tests, 200-seed sweeps, timings.

## Allocation scorecard (bytes per call, macOS arm64)

| Metric | Before | After |
|---|---|---|
| tick | 437,854 | 438,246 |
| tick-show | 171,071 | 194,868 |
| tick-show-plain | 143,463 | 143,463 |
| tick-recording | 182,028 | 181,900 |
| tick-static-200 | 435,949 | 435,949 |

`tick-show`'s baseline is raised to 194,868. It has no live effect lit, so the curve's dim now makes its own pass over 1,000 points (24 KB of colours). Sharing the look's pass when the grid is empty would save that, at the price of a second place for the dim.

## Contact sheets
In this worktree's `debug-output/` (gitignored), from `sheets.clj` there; `-before.png` and `-after.png` of each. The brightest preview channel equals the brightest one `projector-frame` gives at every beat.
- `mixed-cell`: fader at 0.25, 1.0 before, 0.25 after.
- `recorded-live-colour` and `recorded-mixed-cell`: beats 2, 5, 7, 13: flat before (0.8 and 1.0), 0.6, 0.4, 0.16, 0.8 after.
- `control`: the replay fixture with a lone Master, the same file byte for byte.

## Limits
- Two lit Masters still dim twice, as before. **Add master intensity** won't make a second; copying the cell does.
- A calibration effect that brightens still runs after fader 1, in the engine.
- A cell in the live FX set that mixes a Master with other effects still reaches a show playing its own look whole, as before; only its order changed.
- A live Threshold cell now sees the picture before the dims, so a level it used to cut to black can go out dimmed (Master 0.8, curve 0.2, Threshold 0.3: 0 before, 0.16 now). Never above live × recorded (`review-wave4-r1-behaviour.md` F4).

## Requests for other lanes (not this lane's files)
- `views/tabs/effects.clj:27` and `test/laser_show/views/grid_desc_test.clj:25,27`: "A cell with only the Master runs last and dims the others." becomes "The Master runs last and dims the others, whatever cell it is in."
- `README.md:90`: "A cell with only the Master in it runs last and dims what the other cells do." becomes "The Master runs last and dims what every effect cell does, its own cell's other effects included."
- `README.md:201`: "Fader 1's curve only dims the show, and the live Master still applies after it." becomes "Fader 1's curve only dims the show, on top of the live Master, and no live effect cell undoes it."
