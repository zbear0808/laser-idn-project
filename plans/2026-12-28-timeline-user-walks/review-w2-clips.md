# Review: replace-clip-content P1, P2 and edit-many-clips P2 on the merged branch

**Status:** Done (2026-12-30). Read at `079e75225`; line numbers are that commit's. `0b87fe14a` landed on the branch during the review and fixes finding 1.
**Lens:** correctness, plus the `quality-review` checks on this part.
**Ran:** one probe in a copy of the tree outside the repo (`/tmp/review-w2-clips/probe.clj`, alias `:linux:dev:test-ui-headless:probe`), first as committed, then with finding 1's fix. No test namespace, kondo or UI suite was run. The rest is *Read*.

## Findings

### 1. Blocker, fixed in `0b87fe14a`: the merged tree didn't compile (*Ran*)
`views/components/visual_editors/timeline/drop.clj:53` and `:55` call `notes/note?`, which master's `88f1cbfa7` had made private (`timeline/notes.clj:9`). The merge had no text conflict. At `079e75225` the app's start fails with `var: #'…timeline.notes/note? is not public`. With `note?` public again, `drop`, `canvas-input`, `events.handlers.timeline` and `timeline-editor` all load, so in this part it was the only one.
**What it means for landing:** any test result from before `0b87fe14a` isn't a result for the merged tree. The gate has to run on `0b87fe14a` or later.

### 2. Should-fix: Ctrl-click on a clip's body leaves the time selection on, and Delete then takes the time, not the clip (*Ran*)
`timeline/gesture.clj:576` now sends `{:select {:mode :toggle}}` for a Ctrl-click on a body. `handle-select-items` (`events/handlers/timeline.clj:98`) clears `:time-selection` only for `:replace`, so both selections stay live, and the commands disagree about which wins:

| Bars 1 selected on track 1 (clip a), then Ctrl-click b's body on track 2 | Acts on |
|---|---|
| Replace, Convert, Deactivate (`region/clips-to-edit`) | b |
| Delete, and by reading Cut, Copy, Duplicate, Split (`handle-delete-selection`, `tc/effective-regions`) | the time: a is deleted, b stays |

So one right-click menu on b offers "Replace with …" for b and a Delete that removes a. On master a Ctrl-click on a body sent `:replace`, which cleared the time. The title strip already had this; phase 2 spreads it to the whole clip. Paste also leaves both on, so "paste, Ctrl-click one more, Delete" misses the added clip. And when the last clip is toggled off, `clips-to-edit` falls back to the time and edits clips the user just took out.
**Fix:** in `handle-select-items`, drop `:time-selection` for every mode, and `:range` for `:replace` only, as now (`timeline_handlers_test.clj:1048` pins that `:add` keeps the range). A Shift-click on a body with time selected is untouched: it stretches the time and sends no `:select`.
**Test:** no test catches it. Add a row beside `timeline-handlers-test/one-time-selection-at-a-time-test`: time selected, `:toggle` another clip, delete, and that clip is the one gone.

### 3. Should-fix, can follow the land: "which clips will change" is put together in three places (*Read*; quality-review check 2)
The three agree today:
- the menu's count: `timeline/canvas_input.clj:307`
- the drag's outline: `timeline/drop.clj:54` to `:60`
- the edit: `events/handlers/timeline/notes.clj:78` to `:81`

Each calls `clips-to-edit` and then filters by its own copy of the type test (`#(= :note (:type %))` in the handler, `notes/note?` in the view, `takes/makes-light?` in all three). Edit-many-clips phase 3 needs the same three answers for effects, with a third type test, and that is where they would drift.
**Fix:** let the one function in `timeline/region.clj` take the type test and return the ids that will change. The menu counts them, the drop outlines them, the handler edits them. Do it at the start of phase 3.

### 4. Nit: holding Ctrl before pressing an unselected clip's edge trims the selected clips too (*Read*)
`timeline/gesture.clj:280`: with Ctrl held, `ids` is the selection plus the pressed clip. Ctrl is also the key that turns snapping off, so a fine trim of one unselected clip now moves the edges of every selected one. On master it trimmed that clip alone. Moves already work this way and the plan says trims follow moves, and the preview shows it, so this is a note, not a request. Pressing Ctrl after the mouse button avoids it.

## Checked, no finding
- **Which clips:** the menu's count, the outline and the result agree for a selection, a time selection, a clip outside either, a mixed selection with notes and presses, and a right-click on a clip's part outside the selected time (the menu drops the time, and so does the event it sends first).
- **Trims:** each clip stops at its own limit; the others follow what the dragged one really moved, its limit and snap included. Presses are left out; clips on take lanes and FX items are in. A trim that ends where it began makes no undo step, with an off-grid clip among them (*Ran*).
- **Recorded clips:** `:recorded` survives a replace, so the audience mark stays (the subscription no longer asks for a `:group`), pulses keep their origin, and moving the new clip still takes its press along (*Ran*). Presses, FX items and blackouts don't gain a mark: they carry no `:allow-audience?`. A replaced copy from a take no longer counts as backed, so a later comp keeps it.
- **Content:** a grid cue, a group and an ILDA file each replace and are replaced. Each clip gets fresh inner ids; its own effects keep their ids and automation; only the new content's keyframes are converted, over the clip's own offset.
- **Bad numbers:** a clip with a NaN and text colour takes the new look's colour, and a NaN time selection counts as none (*Ran*). Nothing new runs per tick.
- **Undo:** a replace or a trim is one op and one step, whatever the number of clips.
- **Body clicks:** a drag still selects time with any key held; on a take's clip with a range on the main lane, Ctrl- or Shift-click comps, as the plan's as-built note says.
- **Structure:** no source file passes 1,000 lines because of this part (`timeline/model.clj` was already over). No new `or` default, no hand-made finite check, no wrong-way require.

## Verdict

**LAND AFTER FIXES:**
1. Finding 1: done in `0b87fe14a`; run the gate on that commit or later.
2. Finding 2: clear the time selection on a Ctrl- or Shift-click that selects.

Finding 3 can wait for edit-many-clips phase 3. Finding 4 needs nothing.
