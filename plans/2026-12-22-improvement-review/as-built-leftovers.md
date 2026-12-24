# Improvement review 2026-12-22 · leftovers: as built

**Status:** Done (2026-12-24)   **Branch:** `improvement-review/leftovers`, from `b65412a8b`

| Item | Commit | What changed |
|---|---|---|
| 03 #8, what was left of M3 | `187fca163`, `5ef5271f2` (docstrings) | The older shapes' counts are bounded in `animation/generators.clj`, where they are read |
| Controls dialog | `6f6fa4c04` | Behavior's first choice reads "Follow the cue's trigger mode"; the line under the box lists toggle, retrigger and while held |

## The counts

Every number param that sizes an array or a loop:

| Where | Param | Bound |
|---|---|---|
| Circle, Spiral, Wave, Horizontal Line | Point Count | 4,096 (`max-points`); it had none |
| Square, Triangle, Star | Point Count, per side | 4,096 over the sides: 1,024, 1,365, and 170 at 12 spikes; it had none |
| Star | Spikes | 12 (`max-spikes`), its control's maximum; it had none |
| Beam Fan | Brightness | 10 (`max-repeats-per-beam`), its control's maximum; it had none |
| Beam Fan | Points | as many as keep the frame at 4,096 points: 93 at Brightness 10; it had none |
| Abstract, Abstraction | Smoothness | already 512 and 1,000 |
| Text | the text, Detail, Size, Spacing | already 64 characters and `text/ranges` |
| ILDA | none sizes anything: Frame rate, Beats and the file's frame count are clamped | already |
| Effects | none is a count. The warps that add points stop at 64 a line; a Grid Warp's mesh is 2 to 9 a side | already |

- **Why 4,096 and not the controls' maximum:** the stress rig draws 500-point circles and other fixtures up to 2,999, against Circle's 128. No golden moved.
- **What changes:** only a frame that would pass 4,096 points, more than 12 spikes, or a Brightness over 10. A fixture asking for a 500-point-a-side star would now get 409 a side; there is none.
- **An infinite count** used to throw and cost its cue; now it draws the bound. Text and nil still throw and cost their cue, and NaN still reads as 0: nothing lit, or Wave's 2 points. A count under its control's minimum is left as it was: Spiral goldens are recorded at 7.

## Red runs

- `open-sweep-test` with 10^7 among the bad values: a tick took 4.1 GB (Beam Fan's Points), 2.8 GB (Star's Spikes) and 1.2 GB (a show's circle, twice). 10^9 was added after the fix. At 10^9 a circle's array size overflows and throws at once, so 10^7 is the value that catches it.
- `generators-test`, at 100,000 points and 20,000 of every count: 16 failures, 2 errors.
- `every-behavior-is-shown-whole-test`: drew "Follow the cue's mode (toggle, retrigger or while h...".

`a-shape-draws-every-point-its-controls-allow-test` and `registry-property-test/a-huge-number-adds-a-bounded-count-of-points-test` were green before the fix too: they pin what must not change, and that no effect needed one.

## The sweep's limit

A tick may allocate 64 MB and use 2 s of its thread's CPU time. Both are counted on the thread, so a busy machine doesn't fail it. It is checked after the tick: a loop that never ends would still hang the run. The fixture gained a cue of a Star and a Beam Fan. `open-render-sweep-test` shares the values, and every screen draws them.

## Checks

- Unit, focused, 449 tests green: generators, registry property, the effects pin and bits, packed frame, test pattern and its pin, safety, frame, fit guard, rig shows, compose, scale, show clock, replay, offline render, chain cache, both sweeps, stress, comments, defaults.
- UI, headless, 45 tests green: trigger editor, preset param editor, cue load, keyboard trigger, learn controls.
- kondo on `src test scripts`, `dev` and `.agents/skills`: 0 warnings. Reflection check: passed, baseline unchanged.
- UI gallery at 1024x700 and 1920x1050: `dialog-trigger-editor` was in both "Cut off" lists before, in neither after (`debug-output/leftovers/`, `debug-output/leftovers-after/`).
- Contact sheets, ten shapes at their defaults, minimums, maximums, middles and 128 points: `debug-output/leftovers-before.png` and `leftovers-after.png`, the same file byte for byte, and the frames hash the same.
- Not run, as lanes don't: the full suites, the 200-seed sweeps, timing tests. No timing was measured.

## Allocation

The scorecard has no metric for one of these shapes alone, so they were counted the same way (escape analysis off, 500 calls after 3,000), bytes a call at the defaults, before and after:

| Circle | Square | Triangle | Spiral | Star | Wave | Beam Fan | Horizontal Line | Abstract | Abstraction |
|---|---|---|---|---|---|---|---|---|---|
| 2,801 | 3,481 | 3,185 | 5,385 | 5,305 | 2,801 | 4,017 | 3,329 | 10,641 | 9,745 |

All ten are the same after. Scorecard rows that draw presets, before and after: `tick` 433,550 both, `tick-stress-10` 291,882 both, `tick-static-200` 436,086 and 436,085, `text-still-hit` 2,738 both, `text-scroll` 11,978 both, `ilda-decode` 62,026 both. No baseline moved.

## Formal models

No file that `verify-safety-stage` or `verify-output-lifecycle` covers was touched, nor any safety stage file.

## Left for the integrator

`00-overview.md`, "Next is": the bound on a saved Point Count is done.
