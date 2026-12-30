# Review, wave 3: does an edit reach the clips it names

At `d60be2e20`, `git diff origin/master...HEAD`. Scope: `2026-12-29-detail-panel-clip` P1, P2 and `2026-12-29-edit-many-clips` P1, P3, P4, P5.
*Ran* = a pure probe outside the repo (`/tmp/rw3/probe.clj`), one JVM behind the lock. No test namespace, UI or live app was run. Paths are under `src/laser_show/`; `tl/` is `views/components/visual_editors/timeline/`.

## Fix before it lands

### 1. should-fix. A preset listed in a take's clip can change another track's take too. *Ran*
- **Where:** `timeline/recording_takes.clj:210` (`refresh-ids`), used at `:232`. The fault is older than this branch; P2's list is the first way to meet it.
- **What:** when two armed tracks record the same input, the second track's copy of a clip gets a new id, but the presets inside keep the first one's ids. `:set-clip-params` finds a listed preset by that id wherever it is (`update-items-by-id`), so one edit reaches both.
- **Probe:** HIT routed to two tracks, Radius of one listed preset set to 0.9. The take-lane clip on t1 and the one on t2 both went to 0.9. The main-lane copies have ids of their own and stayed at 0.5.
- **Why it matters:** it breaks the plan's invariant, "a setting changed in a listed cue changes that cue only", on a track the user isn't looking at. It needs both tracks to record the same input (the Records menu allows it) and a take lane's clip selected.
- **Fix:** `(mapv chains/deep-copy-item items)` at `:232`, and delete `refresh-ids`. No existing test catches it: give `recording-test` a row, one role on two tracks, asserting that no id inside the clips is shared.

### 2. should-fix. A clip's whole-number slider now saves a decimal. *Ran*
- **Where:** `events/handlers/timeline.clj:419` (`clip-param-value`).
- **What:** `params/param-value` rounds an `:int` to a long, then `cue-timing/finite`, added here to refuse NaN, returns it as a double. The old code kept the long.
- **Probe:** Point Count at 64, slider event 64.0: saved as `64.0`, with an "Edit Clip" undo step though nothing changed. Typing 64 saves `64`.
- **Why it matters:** the slider and the number box disagree about the same setting, dragging back to where it was leaves a changed show, and `param-value`'s own docstring promises a long. The generators convert it, so the picture is right.
- **Fix:** use `finite` as the test only: `(when (or (not (params/numeric-spec? spec)) (cue-timing/finite value)) value)`. Add a row to `timeline-handlers-test/update-clip-param-test`: `:num-points` from `:fx/event 63.6` is `64`, a long.

## Can follow

### 3. should-fix. "Set differently" for effects that look the same. *Ran*
- **Where:** `timeline/shared_effects.clj:43`.
- **What:** switch keyframes, or a parameter's ∿, on and off again on one clip, and the effect is no longer editable together: the switched-off settings stay in it, and the comparison counts them.
- **Why it matters:** the card says "Select one clip to edit it", but there the effect looks like the others, so nothing tells the user what to change. Undo, or removing it and adding it again, are the ways out. The plan's rule is only that no keyframes are switched **on**.
- **Fix:** compare without a `:keyframe-modulator` that is off, and with a switched-off modulator as its static value. Two rows in `shared-effects-test`; its "keyframes off" row has them on both clips.

### 4. nit. Custom Color from "Mixed" starts invisible. *Read* (JavaFX bytecode)
- **Where:** `views/components/parameter_controls.clj:221`.
- **What:** the picker's value is `Color/TRANSPARENT`, and JavaFX's Custom Color dialog takes its opacity from it: 0 %. The new-colour swatch would show nothing until Opacity is raised. The clips still get the right colour, as only red, green and blue are sent.
- **Fix:** look at it once in the live app. If it is so, `2026-11-25-manual-checks.md` or a follow-up is enough.

### 5. nit. A "nothing was sent" check that can pass too early. *Read*
- **Where:** `test/laser_show/ui_test/timeline_editor_test.clj:1645` ("showing it as mixed again sends nothing").
- **What:** one bare `is` right after the picker changes. An event sent by that change might not have been handled yet.
- **Fix:** `(events/flush!)` before it. The same for "nothing to undo" in `track-list-opens-its-clips-test`.

## Checked, nothing found

- **Panel, outline, menu and edit agree.** The menu, the drop outline, the browser's hint and Replace all take their ids from `region/clips-to-edit` with the same type test. The panel's length, target, colour and settings each send the ids they counted. Ids that are gone are dropped. *Read*
- **Several clips dragged across tracks.** 20,000 random drags with folders and recorded presses: every moved clip and its partners shifted by one number of tracks and one time, lengths kept, no other clip changed track, and `landing-track` always named the right one. 11,556 of them changed track. A clip on a take lane among them, or a folder row, keeps the tracks. *Ran*; take lanes and folder rows *Read*
- **One undo step.** Each multi-clip op is one op. A shared effect's edit is one event through `wrap-shared-effect`, and a drag of it stays one step (`shared-effect-edit-test`). *Read*
- **Undo back to "mixed" sends nothing.** cljfx mutes its handlers while it renders, so the effect switch and the colour picker don't answer their own redraw, and setting a picker's value fires no action in this JavaFX. *Read*
- **A held slider** ends its press when the selection changes: `slider-source-id` names `:clip-ids` and `:shared-with`. *Read*
- **Bad saved numbers.** A NaN setting reads as its default in the panel. NaN, Inf and text are refused by the handlers and by `apply-op`. None of this runs on the tick. *Read*
- **SHOW LOCK** still refuses `:timeline/set-clip-target`; the event kept its name. The Target menu for several clips still marks audience groups, and ticks nothing while mixed. *Read*
- **The lists** are worked out from the show at each render, so undo, New and Open can't leave an old row. Which cue is open resets with the clip's id. *Read*

## Verdict

**LAND AFTER FIXES:** 1 and 2, a line each and a test row each. 3 to 5 can follow.
