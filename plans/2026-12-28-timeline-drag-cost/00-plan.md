# Cheaper timeline drags

**Status:** Proposed (2026-12-28)   **Last verified against:** `8e590ae2d`
**Tier 1.** No saved file, wire format or safety code changes. Paths are under `src/laser_show/`.

## Now

Each mouse move of a timeline drag applies the edit to the whole show and lays its rows out again (`preview-value`, `views/components/visual_editors/timeline/canvas_input.clj`). Most of that time goes on cleaning data that is already clean, in `normalize-timeline-cue` (`timeline/model.clj:419`):

- `normal-points` (`timeline/automation.clj:43`) rebuilds every automation point of every lane, compares the copy with the original, then throws it away.
- `without-stale-off` (`timeline/automation.clj:691`) builds lazy sequences over every clip's effects to learn that nothing is overridden.

Skipping the tracks an edit didn't touch is not enough: moving a clip rebuilds every track map (their points stay the same objects), so a clip drag gained nothing from it.

## Change

1. `normal-points` first checks, in one loop that builds nothing, whether pts is already in normal form, and returns it if so. Otherwise it does what it does today.
2. `off-keys-in`, or an early exit in `without-stale-off`, stops at the first override without building a sequence.

**Rule to keep:** both return exactly what they return today, the identical object included. Every edit, load and import goes through them, so they all gain, and no caller changes.

## Measured

CPU time per drag step before drawing, p50; a headless probe on an M-series Mac that was running other work. All previews compared were equal.

| Show | Drag | Now | With 1 | With 1 and 2 |
|---|---|---|---|---|
| 160 clips | clip | 0.35 ms | 0.31 | 0.20 |
| 1,920 clips | clip | 2.3 ms | 2.2 | 1.4 |
| 160 clips, 8 lanes of 1,000 points | clip | 1.6 ms | 0.64 | 0.56 |
| the same | point | 1.7 ms | 0.74 | 0.67 |
| 160 clips, 8 lanes of 5,000 points | clip | 7.0 ms | 2.3 | 2.3 |
| the same | point | 7.6 ms | 3.1 | 3.0 |

## Tests

- **NEW** `laser-show.timeline.automation-test/normal-points-fast-path-test`: over seeded points, clean and dirty (integers, `##NaN`, `##Inf`, text, values outside 0 to 1, out of order, lists, unknown shapes, a nil shape), the result equals today's code's, kept in the test as the reference, and is identical to the input exactly when today's is.
- The existing `without-stale-off` cases, plus an override inside an effect group and inside a group clip's child.
- `AUTOMATION_FUZZ_SEEDS=200` by the integrator. The allocation scorecard gets a row for a clip-drag step, before and after.

## Not doing

- Updating only the affected tracks, or caching rows: more state to keep right, for the 0.1 to 0.4 ms the rows take.
- Limiting previews to one per screen refresh: only if a drag still feels slow after this.
