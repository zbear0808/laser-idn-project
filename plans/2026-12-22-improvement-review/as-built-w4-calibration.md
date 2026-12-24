# Improvement review 2026-12-22 · Wave 4 · calibration: as built

**Branch:** `improvement-review/w4-calibration`   **Item:** D23 (`review-wave3-cal-fail.md` A and B)

## Contract, written before the change

What goes in is a tick's snapshot; what comes out is what `projector-frame` gives and the laser's status. "Lit" is inside its safety zone, as always.

### One calibration effect fails

| Case | Before | After |
|---|---|---|
| A Corner Pin whose `:tl-x` is text, alone or among effects that work | lit without it; a warning, "Corner Pin skipped" | `[]`; an error, "Its calibration failed at Corner Pin, so it stays dark" |
| The same while the laser shows the test pattern | the grid lit without it, and the outline | `[]`, the outline too |
| Two fail | lit without both | `[]`; the error names both, in order |
| A dimmer in the calibration (Intensity, a Color Filter) fails | lit at full brightness | `[]` |
| An add-on's effect throws, as it's made or at a point, or its factory gives neither nil nor a stage | lit without it | `[]` |
| An add-on's effect gives nil or `[]` for the frame, without throwing | no points: a show draws nothing, the pattern its outline | the same: it didn't fail |
| A failing effect that is off, or in a group that is off | lit, no error | the same bits, no error |
| It works again, is switched off or is deleted | drawn, the warning cleared | drawn, the error cleared, on the next frame |
| Another laser | drawn | the same bits |

### The saved calibration has the wrong shape

A laser's saved calibration is a map whose `:items` is a list of maps. A group that is on needs `:items` of the same kind.

| Saved under the laser's id | Before | After |
|---|---|---|
| `5`, `false`, `"x"`, `[an effect …]` | lit uncalibrated, status OK | `[]`, an error |
| `{:itmes [an effect …]}`, `{}`, `{:items nil}`, `{:items {}}`, `{:items ""}` | lit uncalibrated, status OK | `[]`, an error |
| `{:items [{:type :group :itmes [an effect …]}]}` | lit without the group, status OK | `[]`, an error |
| `{:items 5}`, a group with `:items 5`, an item that isn't a map | `[]`, an error | `[]`, an error |
| nothing, or `nil` | lit: it has no calibration | the same bits |
| `{:items []}` | lit: its calibration is empty | the same bits |
| a group that is off, whatever its `:items` | skipped | the same bits |

The error is "Its calibration failed, so it stays dark: what is saved isn't a list of effects".

### What stays

A calibration whose every effect works is sent bit for bit as before, for a show and for the test pattern. The order of the stages, the zone and the ceiling don't change. `test_pattern_pin.edn` and the other safety goldens don't change.
