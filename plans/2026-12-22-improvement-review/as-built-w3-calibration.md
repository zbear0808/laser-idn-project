# Improvement review 2026-12-22 · Wave 3 · calibration: as built

**Branch:** `improvement-review/w3-calibration`   **Items:** 2.7 (D11: 04 #10; D12: 04 #12)

## Contract, written before the change

What goes in is a tick's snapshot; what comes out is what `projector-frame` gives and `sanitize-frame` hands the driver.

### D11: the test pattern stays at or under `max-brightness` (0.5) after calibration

The calibrated grid's channels are each lowered to 0.5 where a finite value is above it. This runs after the calibration chain and before the zone's outline joins, so before the fill and the safety zone.

| The calibrated grid's point | Sent |
|---|---|
| `[0.2 0.3 0.999 0.6 0.4]` | `[0.2 0.3 0.5 0.5 0.4]`: each channel on its own, x and y untouched |
| `[0.2 0.3 0.5 0.5 0.5]` | the same bits |
| `[0.2 0.3 0.0 0.0 0.0]` | the same bits: dark stays dark |
| a colour of `##Inf` or `##NaN` (an add-on's effect) | left as it is, and the sanitizer drops the point. Lowering `##Inf` to 0.5 would light a point that is dark today |
| no channel above 0.5 | the very same frame |

- The zone's outline keeps its own rule: the brightness `engine-inputs` clamped, which no calibration touches.
- A show isn't held to 0.5: its frames keep every bit.

### D12: a calibration chain that throws as a whole sends that laser dark

| Case | Before | After |
|---|---|---|
| A show, the chain throws | the uncalibrated picture inside its zone, `[:projector-effects id]` | `[]`, `[:projector-effects id]` |
| The test pattern, the chain throws | the uncalibrated grid and the outline | `[]`, the outline too, as an unknown effect does |
| One effect throws, or can't be built | that effect skipped, the others run, a warning | the same |
| The chain works, and gives no point | the pattern's outline alone; a show, nothing | the same |
| The chain works again on a later frame | drawn, the error cleared | the same |

The status is an error and its sentence says the laser stays dark. A show's frames don't change by a bit unless their chain throws.
