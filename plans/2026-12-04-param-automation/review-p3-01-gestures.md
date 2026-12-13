# Review P3-01: gestures (param-automation/p3-integration @ a185316a)

Reviewer, read-only. Scope: automation.clj edits, layout segment hits, gesture / canvas_input / draw, canvas_interaction, timeline handlers, their tests.

**Ran:** the focused unit namespaces (automation, model, layout, gesture, canvas-input, canvas-interaction, timeline-handlers): 248 tests, 0 failures. TestFX headless `timeline-automation-test`: 8 tests, 0 failures. A probe of `edit-points` covering horizontal `:move-span` with and without `:edges?`, jumps, crossing at the window's edges, NaN, Inf, text and reversed spans. Every result matched §7.12 and §7.13 and was well formed. **Read:** Live 12's manual, "Editing Breakpoints" (fetched 2026-12-12).

## Findings

1. **should-fix: a press on a curve track's row no longer selects its track** (Read).
   - Where: `canvas_input.clj:87`. `(#{:point :add-point :segment :time-select} (:kind g)) []` drops `select-track`. Every press on a curve row's background is now `:time-select`, and every press on a sole-selected item's body is a lane gesture.
   - Before: on master both were `:marquee` or `:move` and dispatched `:timeline/select-track`.
   - Why it matters: a click there clears the clip selection (`:clear-selection? true`), so the inspector and the header fall back to whichever track was selected before. Ableton selects the track you click in. The plan only exempts envelope rows (P1, "no press on an envelope row selects a track"). For curve rows §7.12 says nothing, so this is an unplanned change.
   - Fix: keep `select-track` for `:time-select` and `:segment` presses when `(:curve (:row h))` is set. Add one row to `on-press-test`.

2. **nit: segments don't snap to a neighbour's beat** (Read).
   - Where: `gesture.clj` `span-step` snaps to the grid only. `moved-beat`'s 5 px neighbour snap applies to points only.
   - The manual says: "Breakpoints **and line segments** will snap to time positions where neighboring breakpoints exist". So §11 row 36 is only half done; the as-built note states this but doesn't call it a gap.
   - Fix: run `moved-beat` on the anchor in `span-step`, with `:others` set to the points outside the span. Or mark row 36 "partly done".

3. **nit: moving selected points sideways leaves the time selection behind.** Where: `point-press` and `segment-press` with `:span-targets`. After a horizontal move, the band no longer covers the moved points, and a Delete straight after hits the old span. Whether Live moves the selection with them is *unverified*. Fix: after a span move with `db ≠ 0`, shift `:auto-selection` by `db`, or record it as a deviation.

4. **nit: a double-click on a point depends on timing** (Read).
   - The first click removes the point. If the canvas value has refreshed before the second press, that press lands on the background and `add-press` puts a point back at the pointer.
   - Result: two undo steps, and a point that may have moved.
   - Fix: none needed now. The as-built note covers the stale case only, so add this case to it.

5. **nit: Delete on a curve row edits only the curve that governs at the selection's start** (`handlers/timeline.clj` `lane-delete`). A selection over two curve items on one track clears only the first, though the band covers both. This is §9.2's rule, but Ableton's track automation is one envelope, so the rule clashes with Live. Fix: P5, apply a `:replace` to every curve item the span overlaps.

6. **nit: the hover readout repaints on every mouse move.** `canvas_interaction.clj` compares `:hover-draw`, which holds the pointer's x and y, so the whole lane canvas repaints on each move over a point or segment. Speed is unverified. Fix: anchor the readout at the point, or compare only its text.

## The as-built deviations, judged

| Deviation | Verdict |
|---|---|
| `:hover-draw` instead of a hover `:preview-value` | right: a hover preview would freeze the lanes |
| Double-click on a point or the line does nothing | acceptable (see 4) |
| An empty envelope's static line is segment −1 | right, and matches Live |
| Shift-drag makes a new selection | acceptable |
| A curve-row click clears the clip selection | acceptable, but see 1 |
| A segment click's selection isn't snapped | right: it is the segment |
| A segment moved in time snaps to the grid only | gap (see 2) |
| Guide line colour | fine |
| TestFX step counts | fine |

## Checked and fine

- §7.11–7.13 match the code and the tests, row by row.
- One gesture is one op: several lanes become one `:edit-automation`, labelled by its first edit.
- Clip rows are unchanged: Alt range (curve rows excluded), Shift no-snap, right-click (only the primary button starts a gesture).
- `mouse-modifiers` adds only a key. The other `interactive-canvas` users (keyframe, curve, hue, scale, spatial, safety editor) never compare `:modifiers`, and their `on-hover` results have no `:hover-draw`.
- No stale closures: every gesture reads the value passed to it.
- Bad values (NaN, Inf, text, reversed spans) are rejected and leave the points unchanged.
- Escape and Delete order.
- Lanes that are no longer shown are dropped from the selection.
- No safety-stage file is touched.

VERDICT: land after fixes (1). Items 2–6 can be tracked in the plan.
