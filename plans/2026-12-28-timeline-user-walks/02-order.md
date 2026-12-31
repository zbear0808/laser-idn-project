# After the walks: what was built, and what is left

**Status:** Review (2026-12-30): all eleven plans built; the list at the end waits for the owner   **Last verified against:** 98bd263f9
**Depends on:** none   **Supersedes:** none   **Related findings:** 01-report.md

Findings 1 to 9 of [01-report.md](01-report.md) got a plan each, and the owner asked for two more (the bottom panel, folding effects). All are built and deleted. To read one, or this folder's briefs and reviews: `git show 98bd263f9:plans/2026-12-29-<name>/00-plan.md` (escape-blackout, editor-keyboard-focus, time-commands-menu, keyframe-period and master-in-sight went at `8557297c`, replace-clip-content at `b58a449eb`).

## The jobs, before and after

Inputs on the second try, one agent each time. All were done on both tries, and the saved shows match them.

| Job | First run | Now | Walked at |
|---|---|---|---|
| L1 Eight more bars before the drop | 29 | 12 | `f28b0a59a` |
| L2 Hold four bars until the DJ lets go | 13 | 8 | `f28b0a59a` |
| B1 Busk over a running show | 26 | 27 | `f28b0a59a` |
| B2 Record, tidy, choose a take | 93 | 67 | `f28b0a59a` |
| B3 A four-bar loop from nothing | 22 | 19 | `b58a449eb` |
| E1 32 bars from a bar sheet | 68 | 72 | `b58a449eb` |
| E2 Reuse the chorus in red | 54 | 25 | `10e817f2e` |
| E4 Left and right answer each other | 37 | 33 | `b58a449eb` |
| E5 Client notes on someone's show | 33 | 35 | `10e817f2e` |
| P1 One chase over six clips | 52 | 31 | `10e817f2e` |
| P2 Four words, four entrances | 118 | 89 | `f28b0a59a` |
| **Together** | **545** | **418** | |

L3, E3 and P3 weren't walked again: nothing built was aimed at them.

## Answers that bind

- Escape is BLACKOUT in every window. With something to cancel, the first press only cancels. A window with Cancel keeps Escape as Cancel. E-STOP has no key.
- Timecode or a CDJ may end a BLACKOUT once nothing is held.
- A Loop switched on over bars already passed jumps the show back; its tooltip says so.
- A look dropped on a clip replaces it. One effect on several clips is edited together only while they are selected together.

## Left, for the owner to choose from

Most met first; "walks" counts every run so far.

1. **New clips are always one bar long** (E1 twice, E4). The biggest cost left in E1: 14 stretches. Fill the time selected, or use the last length.
2. **Double-clicking a show plays it instead of opening it** (nearly every walk). A visible Edit button on the row would do.
3. **No brightness to hand:** the Intensity bar on Perform can't be dragged (B1 three times), and a clip has none beside its colour (E5 twice).
4. **A clip's Red isn't red when its track shifts the hue,** and nothing by Color says so (E2 four times).
5. **Search words:** "rainbow", "strobe", "dim" and "chase" find nothing (left out by the owner on 2026-12-29; P1 met it again).
6. **Dragging a box over clips selects time, not the clips,** and the browser then says "Adds to Right", the track (P1).
7. **"Nothing aimed at Left"** for a clip aimed at All or at one laser, and panes that can't be aimed from the editor (E1, E4, B1).
8. **No way to loop looks from the grid** (B3 every time).
9. **"While held" isn't in the toolbar's Trigger list** (B1 three times).
10. **While looping, the lanes page past the loop's end** (B3 every time); after Stop they stay where the recording ended (B2 twice).
11. **The count-in** is only the small position counter (B2). HIT changes the BPM without saying so (B2).
12. Short clips have no name or picture with the whole show in view (E5 twice). A wave put on Scale swings from -5 to 5 (E1). The colour's name is cut off in the panel's Color field (E2).

## Known faults, tracked here

- Record after Stop lights the other held cues at once (`timeline/recording.clj`), against rule R3 of the going-dark contract that `dark-contract-test` holds.
- A key held through a window that closes counts as a new press in the window under it: hold Escape on a Cancel and the room goes dark.
- A new window with a Cancel button must set `:own-escape?` (`views/dialogs/common.clj`), or its Escape is BLACKOUT.
- After an undone Paste a chain list's first Escape may clear ids that are gone (`views/components/list.clj`); check after the tech debt sweep.
- Perform's Blank vibe may leave a tried vibe's effects on (B1; not checked).
- `ui-test.timeline-editor-test` times out now and then after a double-click on a browser item. Older than this work (seen at `120e3daba`).
- The still picture takes 8.3 ms at p95 while something is dragged in a 220-clip show, on the FX thread. No laser waits on it.
