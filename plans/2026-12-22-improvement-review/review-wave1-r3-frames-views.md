# Wave 1 review, part 3: frames, services, views, subs

**Commit:** `de85d5ab` against `origin/master`. **Verdict: LAND AFTER FIXES** (S1; S2 may be fixed or tracked).

Nothing here is a blocker. Two scratch probes were run outside the repo; no test namespace was run. No UI suite, sweep or timing test.

## Should-fix

### S1. "Lock tempo" shows in the timeline's » menu while the tempo control is still in the bar
*Ran.* `src/laser_show/views/components/visual_editors/timeline/toolbar.clj:229` and `:327`, `src/laser_show/views/components/applied_value.clj:174`. New in `3edfe0ce`.

- **Wrong:** `overflow-items` marks each item with `(assoc % :user-data {:tucks unit})`. The tempo item is now an `applied-control` description, which ignores an outer `:user-data` and sets its own on the native item. `tuck-bar/sync-menu!` finds no `:tucks` and treats the item as always shown.
- **Probe:** built the toolbar's units, mounted the overflow items with nothing tucked, called `sync-menu!`. `timeline-overflow-tempo-lock` had user-data `(:address :value :on-change)` and stayed visible. The other eight plain items had `(:tucks)` and were hidden.
- **When a user sees it:** at a width where Zoom (tuck 1) or Ruler (tuck 2) is tucked and Tempo (tuck 3) isn't. The menu then offers a second tempo lock.
- **Why the tests pass:** `timeline-toolbar-tucks-what-doesnt-fit-test` checks 960 and 640 px only. By the lane's green run, Tempo must be tucked at both (*Read*).
- **Fix:** have `applied-control` merge its keys into the desc's `:user-data`, and have `overflow-items` put `:tucks` on the inner `:desc` of a wrapped item. Or let `tuck-bar` read item id to unit from its own config, so the two don't share one slot. Test `sync-menu!` with only Zoom tucked.

### S2. A recorded fader 1 fade is still undone by a live colour cell
*Ran.* `src/laser_show/services/frame_service.clj:438-444` (`dim` joins the show's look), then `:549` (the live grid runs after it). Listed under "limits" in `as-built-frames.md`, as read and untested.

- **Probe:** the replay fixture's curves only, live Master fader at 0.8, brightest channel of the show's frames:

| Beat | Live Master only | Plus a live white Set Color at [1 3] |
|---|---|---|
| 2.0 | 0.597 | 0.8 |
| 5.0 (curve 0.5) | 0.4 | 0.8 |
| 7.0 (curve 0.2) | 0.16 | 0.8 |

- **Why it matters:** 1.1 makes the live pass dim with that cell on, so a pass recorded with it lit now replays brighter than it was performed. `replay/look-at` leaves out cells that are lit live, so leaving Set Color on after recording is enough. Not a regression in the replay itself: it was undimmed before too.
- **Fix:** append `dim` to the end of the show's `:global-effects` (the show grid's chain, or the live one when it has no look) instead of to its look. It is a plain gain, so its order against the live Master doesn't matter. Add the table's beat 5.0 case to `fader-automation-dims-the-show-test`. If it doesn't go in this wave, give it a plan item.

### S3. No test fails if the three `applied-control` wraps are removed
*Read* (grep). `toolbar.clj:272`, `:327`, `trigger_bank.clj:185`.

- `3edfe0ce` changed no test. The timeline and trigger editor UI tests click these controls only when the edit is accepted, and neither file uses the show-lock helpers.
- **Fix:** with the lock on, click `#timeline-tempo-lock` and choose a Behavior; `ui/wait-for!` the notice, then the old value on the control. `ui-test.show-lock/attempt!` already does this for other controls.

## Nits

- **N1. Fast taps on a Retrigger cue.** *Read.* `grid_cell.clj:80`. JavaFX keeps counting (2, 3, 4 …) while each click falls within the double-click time, so tapping at a steady fast beat plays only the first tap, not every other one. D1 rules on a double-click and the as-built note says so; before, those taps opened the editor. If it annoys, let a cue in `:retrigger` mode count each click.
- **N2. Behavior can't be chosen before a learn under SHOW LOCK.** *Read.* `events/show_lock.clj` blocks `:input/update-cell-trigger-action` even for a cell with no binding, while learning stays allowed. So a control learned under the lock can't be made While held. Refuse only when the cell has a binding.
- **N3. The name rule has a copy.** *Read.* `subs.clj:469` (`item-name`, for the heavy-cue warning) makes the same not-blank check as `text/own-name`. They agree today. `subs` can't require a view namespace, so sharing it means moving the rule down.

## Attacked and held

*Read* unless marked.

- **Masters last:** order is stable with several Masters. `except` is applied before the reorder, and a Master in a vibe's FX set stays in the show grid. A disabled second effect still counts as Master-only; a mixed cell keeps its place, as 03 Q1 rules. Recorded looks can't bring back a Master (`replay/strip-masters`). The preview and the engine read the same frames.
- **`twin` and `own-frame`:** frames are never written after they are built, so a shared array is safe. The kept twin is the same object from tick to tick, so the chain memo still hits. Keys carry the cell, so two cells never share. The .ild export and the contact sheet pass the memo too. An id used twice in one cue gets a new twin each tick, but that slot already bypassed the chain memo.
- **`request-restart`:** a chasing intent has no `:run`, so Retrigger does nothing. A paused show goes to its top and stays paused. A held cue restarts on Play. The id fences a late end report, the recorder sees a show's restart as a jump, and a one-at-a-time column is untouched. Retrigger adds no undo step (playback isn't document state).
- **Click rules:** Alt on a While-held pad starts nothing, and its release finds no activation. Alt let go before the button only selects. Right-click still goes to the menu. The vibe picker passes no `:on-edit`, so each click counts. The Active box sends an explicit value, so it can still switch a Master off.
- **Rename:** Enter or a click away without typing cancels, with no commit; a blank name falls back everywhere the lists draw it. Calibration's label is undecorated, so it needs no `:get-item-name`.
- **Sole selection:** matches the other chain editors. `timeline_editor.clj:452` still takes `first` of a set of selected tracks: older code, a plan item.
- **`applied-control` otherwise:** a new `:address` resets the pending attempt, so reusing the Controls dialog for another cell can't revert the wrong one.
