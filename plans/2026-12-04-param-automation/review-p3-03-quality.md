# P3 review 03: structure (quality-review lens)

Tree: `param-automation/p3-integration` (origin/master 18c6d95f + param-automation/p3). Read-only.

## Findings

1. **should-fix (copies disagree, real bug), Ran.** `events/handlers/timeline.clj:124` `lane-shown?` decides again which lanes are shown, and its answer differs from `layout/rows`. For a curve lane it only asks `model/curve-track?`, so a lane inside a collapsed folder still counts as shown. I checked this with a probe through `run`: selected time on curve track pa-t2 [9,11], moved the track into folder F, then `:set-collapsed F true`. The selection stayed `{:lanes [pa-t2] …}`, `layout/rows` had no pa-t2, and `:timeline/delete-automation-selection` wrote `[[0 .7] [9 .7] [11 .7]]` into the hidden curve. `on-key` (`canvas_input.clj:307`) also routes Delete there instead of deleting the selected clips. Envelope lanes have the same hole: a row whose clip is in a collapsed folder or hidden take lane isn't drawn (`layout.clj` with-envelope-row docstring). Why it matters: an edit lands where nothing is drawn. Fix: one shown-lanes reader built from `layout/rows` (the ids `layout/lane-id` gives), used by prune, select and delete. Add a prune case for `:set-collapsed` and for hiding takes.

2. **should-fix (copy), Read.** A lane's edit target is built in two places:
   - `gesture.clj:60` `point-target`/`lane-target`, from the rows;
   - `handlers/timeline.clj:274` `lane-delete`, from `(:items cue)` filtered to take-id nil, plus its own `:set-envelope`/`:set-automation-points` op maps. `handlers:120` `envelope-lane?` and the `[_ c e k]` destructuring also parse layout's lane-id format by hand.
   
   They agree today. But P8 makes `:mode` required on every `:set-envelope` (plan l.301), and the plan names only `point-target`. Both copies also take only the item governing at `start`, so a span covering two curve items edits only the first. Fix: one pure `lane-id → {:op :origin :points}` in `timeline/automation`, used by both.

3. **should-fix (copy), Read.** "Is this hit an editable automation lane" is decided three times: `layout.clj:727` (`sole`), `gesture.clj:196`/`:251` (`curve-lane-item`, the sole-item body branch), and `canvas_input.clj:186` (`edited-item?` plus its cursor `cond`). A cursor can drift from what a press does. Fix: hit-test marks the lane once (e.g. `:lane-item`), and gesture and hover read that.

4. **should-fix (copy), Read.** `canvas_input.clj:148` `lane-points` recomputes the `[points origin]` that `gesture/point-target` returns. They fall back differently: hover reads only `:curve-item`, gesture falls back to `governing`. Fix: one helper.

5. **nit, Read.** The hit has two keys for one index, read through `(or (:segment h) (:near-segment h))` at `gesture.clj:152` and `canvas_input.clj:159`, plus `(or (some? …))` chains. Better: `:segment i` with `:near? true`.

6. **nit, Read.** The new `automation.clj:321` `two-numbers?` sits beside the unchanged inline copy in `drawn-in` (`:352`). `finite-span` (`:280`) and the `by` check (`:298`) repeat a "pair of finite numbers" test. Fix: one pair helper.

7. **nit, Read.** `model.clj:1297` `edit-automation` is a second op dispatcher that silently drops any op other than the two it knows. Make the op validator refuse unknown nested ops, or reduce with `apply-op`.

8. **nit, Read.** `gesture.clj:401` update's docstring ("Shift held = no snapping, but on an automation lane (start's docstring)") is garbled.

9. **nit, Read.** The selection is read in two places: `gesture.clj:80` `in-selection?` and `layout/selection-band`. Only the band clips to `:lit`. Put `in-selection?` beside `selection-band` in layout.

## Checks with nothing to report

- **`canvas_interaction.clj`:** `mouse-modifiers`, `:click-count` and `:hover-draw` are generic. No timeline logic leaked in.
- **Size:** no file was taken past 1,000 lines. `model.clj` was already over (1605 → 1619).
- **Dead code:** `callgraph dead` (Ran) lists nothing new from the diff.
- **Comments:** none added. No private docstrings.
- **Dependencies:** direction is fine.
- **Decide-and-act:** `lane-start` and `finish` return data. No tangle.

## Deviations (as-built-p3.md)

All are sound and Ableton-leaning:
- `:hover-draw` instead of `:preview-value` is a good call: a hover preview would go stale.
- Double-click on a point or the line does nothing.
- Segment −1 as the static line.
- Shift-drag on the background makes a new selection.
- A curve row's background click clears the clip selection.
- A segment click's selection isn't snapped.
- The guide colour.
- Cmd as snap bypass.

None adds unplanned scope.

## Copies grouped

- Shown lanes: handler `lane-shown?` ≠ `layout/rows` (bug, #1).
- Lane edit target: `point-target`, `lane-delete`, `lane-points` (#2, #4).
- Editable-lane classification: layout, gesture, on-hover (#3).
- Finite pair: `two-numbers?`, `drawn-in`, `finite-span`, the `by` check (#6).

VERDICT: land after fixes (#1; #2–#4 can be a plan item before P4/P8)
