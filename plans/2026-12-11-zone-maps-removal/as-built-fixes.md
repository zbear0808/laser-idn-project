# Zone maps removal: integration review fixes, as built

Branch `zone-maps-removal/fixes`, from `0c8f875a`. Fixes review-core.md, review-ui.md and review-quality.md; UI #6 (old hex literals) left alone, as briefed.

## What changed

| Finding | Fix |
|---|---|
| core #1 | `refs/rewrite-table` drops an X→X row only if the rewrite moved its from or to; refs-test pins a kept `:auto/right :auto/right` through a rename and a clear. |
| core #2, quality S2 | One public `zone-remap/table-moves [table known?]`. The stage (`run-reroute`) reads it with the routing's `:known?`; `zone-patterns/reroute-reach [params]` with `any?`; the chip and cell tooltip with the refs `names` has; the table editor uses it to mark a row that moves nothing ("moves nothing", `#reroute-idle-<i>`). |
| core #3 | `frame-service/stage-patterns` skips a cue item with no registered zone stage, as cells are skipped: no report every tick. |
| UI #1 | With no next row, "+ Row" is a `:menu-button` (same id) whose menu still adds any group or laser. |
| UI #2 | The From picker disables a from that another row has (`:taken?` on the row, `:disable` on its menu item); `edit-table` refuses one too. |
| UI #3 | The table editor sends `:chain/edit-ref-table` with an `:edit` (`{:op :from/:to/:remove/:add …}`); `params/handle-edit-ref-table` applies `zone-patterns/edit-table` to the table as it is now. Undo label "Edit Reroute". Remove and + Add are event maps. |
| UI #4, N2 | Places, not zones or letters, in the chip, the pattern and Reroute text, the step grid's tooltips, the "Places" param label, "What's already in those places", the vibe lint's "its places", the docstrings, and perform-test's ns docstring. |
| UI #5 | A Reroute that is off: chip "None", and its tooltip says it is off. |
| S1 | `:apply-zones` gone; `:run-zones` is the marker (`zone-stage-effect?`, `get-active-zone-effects`). `zone-remap/apply-pattern` deleted; tests call `run-pattern`. |
| S3 | `zone-patterns/stage-index [items effect-id]`, used by `subs/cue-stage-effect`, `holds-a-zone-pattern?`, both handlers and `with-stage-effect`. |
| S4 | `recording/stage-effect-on?`; both refusals say "a zone pattern or a Reroute"; a handler test row for a Reroute. |
| S5, N4 | `recording` calls `pad-timing/switch-at` and `pad-timing/press-beats` (still nil for missing beats); `count-in-beat-follows-the-pads-rule-test` pins the count-in beat (window, input-time back-off and its 250 ms cap, a future input time, no clock, no beats) and was green before and after. `max-input-age-ms` is `^:const`, its redundant `double` gone. |
| N3, N5 | Docstrings name the Reroutes; `ref-table-fn` private. |

## Deviations

- `reroute-reach` no longer counts the to of an X→X row or of a row whose from isn't a keyword: the stage can never move a picture there (`table-moves`). It now counts a to the stage knows but the stored groups don't (a membership tag), which it missed before (library-test pins it). So it covers every ref the stage can move a picture to, but on those two kinds of no-op row it counts fewer refs than before.
- I made no contact sheets. Nothing here changes a frame apart from the skipped unregistered item; `rig-shows-test`'s golden is unchanged.

## Ran

Unit namespaces (518 tests, green): zone-remap, refs, zone-patterns, library, frame-service, open-sweep, reproduction, recording, recording-count-in, recording-spans, recording-property, recording-walk, zone-patterns-handlers, step-grid-handlers, step-grid, effects, effects-coverage, subs, zone-patterns-desc, rig-shows, compose, pad-timing, recording-handlers, show-lock, comments, docs. UI headless: zone-patterns, step-grid, compact-editors, main-window's footer test. kondo clean; reflection check passed.
