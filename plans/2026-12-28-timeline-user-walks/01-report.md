# Timeline user walks: what took more work than it should

**Status:** Review (2026-12-29)   **Last verified against:** 21607bc16
**Depends on:** none   **Supersedes:** none   **Related findings:** 2026-12-03-ux-review TS-3, TS-6, TS-9, TS-10, TS-11, TS-14

Fourteen blind agents (Opus 5.6) each did one job twice, with a screen, a mouse and a keyboard. Three more replayed 22 claims from a fresh app. The causes below were then read in the code, not tested by a fix.

## The short version

- **Thirteen of fourteen jobs got done on the first try**, and all fourteen on the second. Nothing crashed.
- **They took about 2.2 times the inputs they should, even on the second try** (625 against 278, by the agents' own estimate of a good program). That is tedium, not learning.
- **Three things cause much of it:** several clips can't be edited together, the editor hides the picture, and good commands exist only as shortcuts nobody can find.
- **The arranging itself is liked.** Box-select, copy, paste, Ctrl+D, snap, takes, quantize and undo were praised again and again as "like Ableton".

## Top ten

Ranked by how common the job is and how much it wastes, with anything that can go wrong in front of an audience moved up. "Walks" is how many of the fourteen met it. Claims 1, 3 to 6, 8 and 9 were replayed and held, and so was the search in 10 for most of its words. 2 is in the pictures of seven walks. For 7, I pressed both keys in a fresh app and checked the saved show.

| # | What happens | Walks | Cause | Fix, and size |
|---|---|---|---|---|
| **1** | **Several selected clips can only be deleted.** No shared colour, length, target or effect; dragging one's edge changes only that one; they can't be dragged to another track together. Recolouring nine clips took 27 clicks ([picture](shots/nine-clips-only-delete.png)) | 6: E1 E2 E4 E5 P1 P2 | `timeline/inspector.clj:216` (`clips-section`) offers Delete only; `gesture.clj:474` trims one clip | Show the settings the clips share and apply a change to all; trim them together; drop an effect on all. **Large** |
| **2** | **The editor covers the Preview**, and has none of its own. E1 built a whole show without seeing it | 7: B3 E1 E2 E3 E4 E5 L2 | Known: TS-6 | A small preview inside the editor. **Medium to large** |
| **3** | **The keyboard stays on the last thing clicked.** After a browser drop, Space does nothing. After clicking Lock, Space unlocks the tempo instead of stopping the recording. After typing a Length and Enter, learned keys go into the box: one whole recorded take was lost as "zzzzzzzzzzzzzz" ([picture](shots/take-typed-into-length.png)) | 1, plus the probe | `timeline_cue_editor.clj:108` sees a key only after the focused button has used it; the number boxes keep focus after Enter | Space always plays in the editor unless you're typing; Enter and Escape leave a box; Record takes the keyboard. **Small to medium** |
| **4** | **Anything placed after the end plays black, and nothing says why.** First Light's Master Intensity fades to zero at bar 65 and stays there. It shows only in Automation Mode, below all the tracks ([picture](shots/pasted-part-plays-black.png)) | 2 of the 2 that extended the show: E2 L1 | The master has no row or dot outside Automation Mode | A master row that's always there, with its automation dot, and "Master is at 0 %" in the Preview. **Small to medium** |
| **5** | **One Escape in the editor turns E-STOP on, and the editor doesn't show it.** The next Play is dark. After clearing it, BLACKOUT stays until something starts ([picture](shots/estop-not-in-editor.png)) | 1: L1 | By design: with nothing selected, Escape is E-STOP (`events/handlers/timeline.clj:132`) | Keep the key. Show E-STOP and BLACKOUT in the editor's toolbar. **Small** |
| **6** | **Looping starts wrong.** Loop always turns on over bar 1 and throws a playing show back to it. The range has no numbers beside it, and the Shows tab has no loop at all, so a background show stops after 2:08 | 3: B1 B3 L2 | `timeline/model.clj:226` (`empty-loop`) | First Loop covers the selection, or else the whole show; add Loop to the Shows player. **Small** |
| **7** | **Whole-show time commands exist only as shortcuts.** L1 made room for 8 bars by hand: clips, then the show's length, then the master fade, 29 inputs at best. Select 8 bars and press **Ctrl+I**, and all of it moves at once. L2 dragged both ends of a loop; **Ctrl+L** loops the selection | 2: L1 L2 | The keys are in `timeline/canvas_input.clj:496` to `:577`. Insert Silence and Delete, Cut, Copy, Paste and Duplicate Time are in no menu, and the README doesn't mention them | Put them, with their keys, in a right-click menu on the ruler and on a time selection. **Small** |
| **8** | **Typing into an effect's Period does nothing.** Only its small arrows work, and it starts at 4 beats, looping, on a 1-beat clip | 1: P2 | `keyframe_modulator_panel.clj:158`: the spinner isn't editable | Make it editable. **Tiny.** Default to the clip's length, once. **Small** |
| **9** | **Dropping a look on a clip cuts into it**, leaving pieces, and there's no Replace. Changing squares to triangles meant rebuilding the track | 2: B3 E4 | `timeline/drop.clj:23` always adds | "Replace with…" for all selected clips, keeping time, target and effects. **Medium** |
| **10** | **Search doesn't know the words people use.** "strobe", "chase", "dim", "bright" and "rainbow" find nothing. It also searches only the category clicked before, without saying so | 4: E1 E3 P1 P2 | `subs/timeline.clj:235` matches names only; the chosen category's highlight doesn't show (also H3 of the unmerged UI audit 2) | Search words per effect; "No matches in Grid. Search all". **Small** |

## Also found

**On stage**

- **⏮ in the Shows player starts a different show.** With yours loaded and stopped, it plays the one above. Replayed. `events/handlers/shows.clj:544`. *Small.*
- **HIT changes the BPM**, which then stops Record from starting on a show with a locked tempo; the reason appears in the main window, behind the editor. Replayed. HIT tapping the tempo is on by default (`state/domains.clj:267`) and is in the README, but nothing on the pad says so and no screen has a switch for it.
- **The Intensity bar on Perform looks like a fader and can't be dragged.** Half brightness by mouse takes 5 steps, through a slider called "Until moved". Replayed.
- **"While held" is missing from the toolbar's Trigger list**, so it has to be set cue by cue.
- **A cue played over First Light shows on Master only**, while Left, Right and Center say "Nothing aimed at Left". It does reach the lasers. Replayed.
- **Turning a laser off gives its part to the others.** It works very well, and nothing says it will.

**Editing**

- **Double-clicking a show plays or loads it instead of opening it:** 7 walks. Known: TS-3. F2 renames, but the row's menu doesn't offer it.
- **Shift-click and Ctrl-click add a clip only on its thin title strip:** 3 walks. On the body they select time or replace the selection. Replayed for Shift.
- **A click on the ruler exactly at the show's end does nothing**, because the end handle takes it (`timeline/hits.clj:152`). One walk then pasted over its own clips. Replayed.
- **Length is in beats, with no unit, under a ruler in bars:** 2 walks. Known: TS-11.
- **New clips are always one bar long:** 2 walks.
- **A rotation curve stops at 360° each way**, so a spin that builds gets two turns at most. `effects/shape.clj:128`.
- **Recording past a typed length makes the show longer.** Replayed. `recording_takes.clj:217` does it on purpose.
- **A clip set to Red isn't red** when its track shifts the hue, and nothing by the clip says so.
- **The BPM and timecode columns are cut off** in the Shows table. Known: TS-14.

**Not problems, or not shown to be**

- "Snap rounds down": false, it goes to the nearest line.
- Letters scrambled in the search box: only at machine speed, never at 120 or 200 ms a letter.
- "Learned keys don't play" and "Alt-click doesn't edit": faults in the walks' own rig, fixed. The jobs were run again.

## The jobs

Inputs are clicks, drags, scrolls and keys. "Should take" is the agent's own estimate, so read it as a guide.

| Job | First try | Second try | Should take | Mostly spent on |
|---|---|---|---|---|
| L1 Eight more bars before the drop | 38 | 29 | 8 | 7, 4 |
| L2 Hold four bars until the DJ lets go | 24 | 13 | 6 | 6, 7 |
| L3 A laser dies mid-show | 21 | 8 | 6 | Went well |
| B1 Busk over a running show | 50 | 26 | 12 | Brightness, hold, loop |
| B2 Record, tidy, choose a take | 99 | 93 | 50 | 3, and its own timing |
| B3 A four-bar loop from nothing | 37 | 22 | 10 | 6, 9 |
| E1 32 bars from a bar sheet | 107 | 68 | 35 | 1 |
| E2 Reuse the chorus in red | 80 | 54 | 14 | 1, 4 |
| E3 Fade, spin faster, strobe | 95 | 48 | 25 | Spin limit, strobe |
| E4 Left and right answer each other | 72 | 37 | 22 | 9 |
| E5 Client notes on someone's show | 66 | 33 | 15 | 1 |
| P1 One chase over six clips | 103 | 52 | 15 | 1 |
| P2 Four words, four entrances | 120, partly | 118 | 45 | 8, 1, 10 |
| P3 Reuse a drop, start on timecode | 43 | 24 | 15 | Went well |

## Suggested order

1. **The small fixes first:** 3, 5, 6, 7, 8, 10, ⏮, and the click at the show's end. Each is a contained change with a test, and 3 and 5 are the ones that bite live.
2. **Then 1**, planned on its own. It would have helped the most jobs.
3. **Then 4 and 2**, so you can see what a show does while you build it.
4. **9** after that.

## How far to trust this

- Agents aren't people. They're good at finding dead ends, hidden commands and silent failures, and say nothing useful about feel, speed or looks.
- Each job was done by one agent, so "1 walk" can still be common. BEYOND comparisons were mostly "not sure", so this says little about parity with it.
- **Checked:** clip positions, lengths and timecode settings in nine of the second tries' saved shows matched the job. Colours and motion were checked by the agents on the Preview only.
- All walks ran at `21607bc16`. `timeline-smooth` has landed since; it changes drawing, not these behaviours.
- One laptop-sized screen, 1536 × 960. A second monitor would soften 2.
- **Rig changes mid-run:** learned keys were switched on in the rig from about 04:40, so E1, B3 and earlier walks had none. B2 was run again after it.
- **Cost:** about $82 of Bedrock use at list prices, with trials, restarts and replays. A walk averaged about $3 and 14 minutes.
- Every picture and log is in `~/bench/ui-walks/` on this machine, not in git.
