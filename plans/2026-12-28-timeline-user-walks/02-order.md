# The nine plans: questions, order and overlaps

**Status:** In progress (2026-12-29)   **Last verified against:** 689221b04
**Depends on:** none   **Supersedes:** none   **Related findings:** 01-report.md 1 to 9

**Built and deleted:** replace-clip-content (at `b58a449eb`), escape-blackout, editor-keyboard-focus, time-commands-menu, keyframe-period and master-in-sight. Read one with `git show 8557297c1:plans/2026-12-29-<name>/00-plan.md`.

Everything in the plans was read in the code, not run. Each phase starts with its failing test.

## Questions, all in one place

**Answered 2026-12-29: every ★, except E4, which keeps today's behaviour** (timecode or a CDJ may end a BLACKOUT). The ids are the plans' own. ★ is the recommendation.

| Id | Plan | Question | ★ |
|---|---|---|---|
| E1 | escape-blackout | Escape is BLACKOUT in every window, or the timeline editor only? | Every window; Cancel stays Cancel |
| E2 | | Another key for E-STOP? | No, the red button |
| E3 | | With something selected in the editor, does the first Escape only deselect? | Yes |
| E4 | | May timecode or a CDJ end a BLACKOUT? | No. **Answer: yes, as today** |
| E5 | | The editor's E-STOP and BLACKOUT buttons | In the top bar, always |
| LF-1 | loop-that-fits | ⏮ in the Shows player | Back to the start of this show |
| LF-2 | | A loop switched on over bars already passed | **Keep the jump back** (the plan says play on) |
| K1 | editor-keyboard-focus | A learned key that is also an editor key, when not recording | The editor's |
| M1 | master-in-sight D1 | Edit the Master's fade without Automation Mode? | Yes |
| C1 | edit-many-clips D1 | One effect on six clips: how tied? | Edited together while selected together |
| P1 | editor-preview D1 | Where the picture goes | Bottom right |
| P2 | editor-preview D2 | One picture or the Preview's panes | The panes |
| P3 | editor-preview D3 | May a stopped show draw its moment on screen only? | Yes |
| R1 | replace-clip-content D1 | A look dropped on a clip | Replaces it |
| R2 | replace-clip-content D2 | Does the clip keep its colour? | Yes |

**Why LF-2 differs.** Walk L2 was a DJ stretching a breakdown. Someone who presses Loop a beat late wants to be pulled back in, and playing on fails them. After loop-that-fits P1 the jump happens only with a range the user chose, so the surprise the walkers met is gone. Playing on is also the plan's riskiest phase: the show clock, frame drawing and recording. It did find that a looping show that follows timecode draws one bar while its playhead shows another (*read, not run*); that stays open as a bug of its own.

## Order

| Wave | Lane | Phases, in order |
|---|---|---|
| **1. What bites on stage** (built) | A, keys and dark | escape-blackout P1 · editor-keyboard-focus P1, P2 · escape-blackout P2, P3 |
| | B, loop and time | loop-that-fits P1 · time-commands-menu P1, P2 |
| | C, keyframes | keyframe-period P1, P2 |
| | D, why it's black | master-in-sight P1, P2, P3 |
| **2. Fewer clicks** | A, clips | detail-panel-clip P1 · edit-many-clips P1, P2 · detail-panel-clip P2 · replace-clip-content P1, P2 |
| | B, picture | editor-preview P1 · effect-cards-fold P1, P2 |
| **3. The rest** | A, clips | edit-many-clips P3, P4, P5 |
| | B, picture | editor-preview P2, after a timing check alone on the machine |
| | C, loop | loop-that-fits P2 |

Escape-blackout P1 goes first of all: today ▶ doesn't light a show after BLACKOUT, and P2 would send everyone there.

After each wave, walk its jobs again on one commit (`.agents/skills/ui-walk/walks.py start <run> <jobs>`, about $3 a job): B1, B2, B3, L1, L2 and P2 after wave 1; E1, E2 and E4 after wave 2; E5 and P1 after wave 3.

Two more plans were asked for on 2026-12-29, `2026-12-29-detail-panel-clip` and `2026-12-29-effect-cards-fold`. They're written and in wave 2 above. Wave 2 starts with what they don't hold up ([brief-wave2.md](brief-wave2.md)). Their questions are answered, and the rest of waves 2 and 3 is briefed in [brief-wave3.md](brief-wave3.md). Edit-many-clips P1 puts its shared settings in detail-panel-clip's fold and looks ids up with `show-clip`, so a cue inside a clip counts.

## Wave 1: built, and walked again (2026-12-30, `f28b0a59a`)

Inputs on the second try. All six jobs were done on both tries, and the saved shows match them.

| Job | Before | After | Should take, by the agents then and now |
|---|---|---|---|
| L1 Eight more bars before the drop | 29 | 12 | 8, 10 |
| L2 Hold four bars | 13 | 8 | 6, 6 |
| B1 Busk over a running show | 26 | 27 (6 of them the agent's own blind clicks) | 12, 11 |
| B2 Record, tidy, choose a take | 93 | 67 | 50, 55 |
| B3 A four-bar loop from nothing | 22 | 18 | 10, 9 |
| P2 Four words, four entrances | 118 | 89 | 45, 45 |
| **All six** | **301** | **221** | |

What these walks met most is wave 2's: the editor covers the Preview (five of six), a look dropped on a clip doesn't replace it, several clips can't be recoloured. **New, for a later choice:**

- The count-in shows only in the small position counter (B2).
- After Stop, the lanes stay where the recording ended (B2, twice now), and while looping they page on past the loop's end (B3).
- Loop pulls a show back that has passed the range (L2, twice; one walker used it on purpose). Its tooltip should say so: with loop-that-fits P2.
- Perform's **Blank** vibe may leave a tried vibe's effects on (B1; not checked).
- Two hits quantized onto one beat stack without a word (B2). The time menu doesn't say it acts on every track (L1).

## Wave 2, first part: built, and walked (2026-12-30, `b58a449eb`)

Replace-clip-content P1 and P2, edit-many-clips P2, editor-preview P1. Inputs on the second try:

| Job | Run 1 | After wave 1 | Now | What's left in it |
|---|---|---|---|---|
| E4 Left and right answer each other | 37 | – | 33 | The panes show groups, not the rig's two lasers |
| B3 A four-bar loop from nothing | 22 | 18 | 19 | No way to loop looks from the grid |
| E1 32 bars from a bar sheet | 68 | – | 72 | Every new clip is one bar long: 14 stretches |

The counts barely moved; what changed is what goes wrong. Nobody lost the Preview behind the editor (all three did before), and "Replace 16 Clips with" did E4's change of mind in one go. **New, for a later choice:**

- **New clips one bar long** is now the biggest cost in E1. Filling the time selected, or the last length used, would answer it.
- **The editor's panes can't be aimed from the editor,** and Left and Right say "Nothing aimed at" for a clip aimed at All or at one laser (E1, E4; also in the report).
- "Replace with" lists the presets only; a grid look has to be picked in the browser first (B3).
- A wave put on Scale swings from -5 to 5 (E1). A double-click in a number box leaves the minus sign (E1).
- While looping, the lanes page past the loop's end (B3, three runs in a row).
- Once, the editor opened with its title bar above the screen (E1; not checked, may be the rig's window manager).

**Flaky, older than this work:** `ui-test.timeline-editor-test` times out now and then after a double-click on a browser item (`text-clip-edit-test`, `hidden-bank-preview-follows-the-gesture-source-test`): seen at `120e3daba`, before wave 1, and at `474be065c`. Cause not looked into.

## Where they meet

- **The editor's toolbar is full at 1280 px.** Escape-blackout's two buttons get the room and the zoom slider tucks. The loop range field goes in the inspector and the » menu instead of the bar. The preview's panel button is an icon beside the other two; whoever lands it measures.
- **`views/dialogs/common.clj` and `timeline_cue_editor.clj`:** keyboard-focus and escape-blackout, so one lane has both.
- **`timeline/canvas_input.clj`:** escape-blackout P2 (`on-key`), time-commands (menus), editor-preview (Paste ignores Alt), replace-clip-content (clip menu). Different functions; the later merge fixes the menu tests' lists.
- **`events/handlers/shows.clj`:** escape-blackout P1 and loop-that-fits P1, different functions.
- **`commit_field.clj`:** keyboard-focus P2 and keyframe-period P1. `number-spinner` needs the "Enter goes home" hook: whichever lands second adds it.
- **`timeline/drop.clj`:** edit-many-clips P3 and replace-clip-content P2 both make `:highlight-clip` a set. Replace lands first and names it `:highlight-clips`.
- **`preview.clj`'s `empty-message`:** the editor's preview picks up "Master is at 0 %" by itself. A still has no 500 ms to wait, so it says so at once.

## Found by wave 1's reviews, not fixed

- **Record after Stop lights the other held cues at once** (`timeline/recording.clj:287`), against contract row R3. Older than this work.
- **A key held through a window that closes** counts as a new press in the window under it: hold Escape on a Cancel and the room goes dark.
- **A new window with a Cancel button must remember `:own-escape?`**, or its Escape is BLACKOUT (`views/dialogs/common.clj`).
- After an undone Paste, a list's first Escape clears ids that are gone (`views/components/list.clj:576`).
- MIDI and OSC **Identify** isn't a learn, so Escape there is BLACKOUT.

## Still not planned

From the report's "Also found": HIT changing the BPM, the Intensity bar that can't be dragged, "While held" missing from the toolbar's Trigger list, "Nothing aimed at Left" for a cue that does reach the lasers, double-click playing a show instead of opening it, one-bar clips, and the 360° limit on a spin. And 10, search words, by the owner's choice.
