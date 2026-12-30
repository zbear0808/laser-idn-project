# Review: wave 3, folding cards, the loop's bars and the still picture

Commit read: `d60be2e20` (diff against `origin/master`), 2026-12-30. Scope: effect-cards-fold P1 and P2, loop-that-fits P2, editor-preview P2. Lens: correctness and the panic key. Paths are under `src/laser_show/`. No blocker: nothing found lets the still reach a laser, the live status or the show's runtime, and no new control takes Escape wrongly.

## Findings

**1. should-fix. While you drag in an effect's visual editor, the stopped picture stands still until you let go.** `services/editor_picture.clj:49` draws, and compares with the last picture, plain app state. A drag on the scale, rotate, position, warp, curve, hue or keyframe canvas (each `:pump? true`) isn't in app state until release: it is in `events/live_edits.clj`, and `send-pending!` (`views/components/visual_editors/canvas_interaction.clj:253`) dispatches none of it. The show clock adds it (`services/show_clock.clj:283`), so the same drag moves the picture while the show plays.
- *Ran:* a Scale's `:x-scale` dragged to 0.25, its press open. The live state draws the circle 0.125 wide, app state 0.5, and `picture` gives the old picture back.
- Why it matters: seeing a look while you shape it with the show stopped is what P2 is for. A number box or slider sends its edits to app state (*read*), so the timing check, which changed a setting in state, couldn't show this.
- Fix: draw `live-edits/render-state` of the state, the entries and now, and put the entries beside `:state` in `:made-of`. Don't call `tick-state`: its memo, `:failed` and `:applied` are the clock's, which would then miss its reports.
- Test: a row in `editor-picture-test/a-still-is-drawn-again-only-when-something-changed-test`: with a live edit put and its press open, the picture is drawn again with its value.

**2. should-fix, small. Loop's tooltip and "Loop bars" can name bars the press won't loop.** `timeline/shows.clj:112`: `loop-range` gives the time selected, or the saved range, as it is; the press is then fitted into the show (`model/loop-inside`, `timeline/model.clj:1344`). *Ran*, each with Loop off:

| Show | Range before | The tooltip says | The press loops |
|---|---|---|---|
| 64 bars | time selected over bars 76–79 | 76–79 | 61–64 |
| 64 bars | time selected over bars 61–68 | 61–68 | 61–64 |
| cut to 4 bars | saved, 9–12 | 9–12 | 1–4 |

- Why it matters: the tooltip exists to say what a press does, and the plan says a typed range past the end is cut, so the field and Loop disagree about the same bars. "Jumps back now" isn't made wrong by it: a fitted loop ends at the show's end at the latest.
- Fix: `loop-range` answers the brace of `loop-inside` over the show with that range switched on, so the press, the tooltip and the field share one answer.
- Test: these three as rows of `timeline-handlers-test/every-switched-on-loop-stays-inside-its-show-test`: `loop-range` before the press equals the loop after it.

**3. should-fix, trivial. A compiled Python file is committed:** `.agents/skills/ui-walk/__pycache__/walks.cpython-312.pyc`, 37 KB, from `2f7a84658`. Python rewrites it when `walks.py` changes and is imported, which leaves the worktree dirty, and `scripts/lanes --prune` doesn't remove dirty ones. Fix: `git rm --cached` it and add `__pycache__/` to `.gitignore`. *Read.*

**4. nit, for the owner. The last pose of a clip shows the clip's middle.** A click on a pose puts the cursor on it (`events/handlers/timeline/poses.clj:56`); one at the clip's very end is outside the clip (`cursor < end`, `services/editor_picture.clj:34`), so while you edit it the picture is the middle's. This follows from the answered table (0–4 selected, cursor 4, picture at 2), so it isn't a fault in the build. If it bothers someone: just inside the end when a pose there is picked. *Read.*

## What I checked and found sound

**The still picture** (*read*, but where it says ran)
- **A laser:** engines read only the clock's published snapshot. `still` and `picture` never publish, dispatch, or write `show-time/!runtime`. `show-time/step` runs on a fresh runtime; the preset and chain memos are its own. The caches it shares with the clock (`target-steps`, `rig`, `text`) hold pure results by input.
- **The live status:** `without-reports` is round the render, each laser's delay and the preview's, so a pane that reads a laser later reports nothing either. `still-is-the-played-moment-test` has a row for the lasers' part.
- **What it holds:** one picture and the app state it was made of, on the panes' node, gone with the panel or the window and replaced at the next draw. New, Open and undo need nothing.
- **Playing, paused, stopped:** a paused show is the tick's. After Stop or BLACKOUT the tick has no cues, so the cursor's moment shows, "not sent". Stale is said only of a live picture.
- **The cursor rule:** `moment-test` has the plan's table, a cursor on a clip's start, `##NaN`, no selection and an id that is gone. `open-sweep-test` covers bad saved numbers.
- **One pane that throws** no longer stops the others, and is logged once until it works again.

**Loop's bars**
- `12–9`, `0–4`, `9.5`, `9.0`, `9–`, `-9`, text, blank and 20 digits are refused and the old text comes back. `65–70` in 64 bars is refused and `61–70` is cut. Off the grid the nearest sixteenth shows, and leaving the box doesn't change the range. `9-12` typed over `9–12` settles back to the shown text.
- A show with no clips and no length has the field, both buttons and the » item disabled.
- **"Jumps back now"** has `update-cue-timing`'s own test (at or past the end), and only while playing. It goes when the show stops, pauses, or is moved back.

**Folded cards**
- A fold is by effect id, so selection, moves and Remove then Undo keep it. A split's right half and a paste go through `chains/deep-copy-item` and start open. `:ui` is no undo step and isn't saved.
- The strip keeps its class and `:user-data`, so drops, the blue line and the scroll find it. The fold event says which way, so a second quick click on the same chevron does nothing more. Opening one by its name in the timeline unfolds before it scrolls; a picked pose leaves it folded.

**The panic key**
- The chevrons, Fold all, the preset fold, the lists' rows and Loop don't take the focus. The strip, the caption and the panes can't have it. A card folded with the focus in it hands the keyboard to the lanes (`keys/take-focus-from-removed-owners!`).
- Both range fields, the clips' length, colour and size have rows in `escape-blacks-out-from-every-focus-owner-test`.
- `commit-field` in a menu puts its text back and doesn't consume the key, so the menu still closes on that press and the next one is BLACKOUT. The range field is the only `commit-field` in a menu I found; the windows without a home are as before.

**Run:** one probe, `/tmp/w3-rest/probe.clj`, headless, after `walks.py quiet` and under the JVM lock. No test namespace was run.

**Verdict: LAND AFTER FIXES:** 1 (the still follows a drag), 2 (`loop-range` fitted into the show), 3 (the `.pyc` goes).
