# The six plans: questions, order and overlaps

**Status:** Review (2026-12-30)   **Last verified against:** 475e97221
**Depends on:** none   **Supersedes:** none   **Related findings:** 00-overview §1 rows 1 to 6

Nothing is built. Everything in the plans was read in the code, not run. Counts are clicks, drags, keys and typed values.

| Plan | Job | BEYOND | Now | After |
|---|---|---|---|---|
| [live-sliders](../2026-12-30-live-sliders/00-plan.md) | Dim, or shrink, everything that plays | 1 | 3, or 5 | 1 |
| [Laser delay](../2026-12-15-space-time-modulation/00-plan.md), S5 to S7 | A move ripples from laser to laser | 2 to 4 | 25 to 31 a cue | 3 a cue (S5); one press for any look (S6) |
| [beat-motion](../2026-12-30-beat-motion/00-plan.md) | One shape breathes on the beat | 4 to 6 | 10 | 4 |
| [keep-whats-playing](../2026-12-30-keep-whats-playing/00-plan.md) | Save what plays as one cue | 3 | 8 to 23 | 3 |
| [play-the-grid](../2026-12-30-play-the-grid/00-plan.md) | Eight cues on eight keys, only while held | 1 | about 35 | 2 |
| [clip-fades](../2026-12-30-clip-fades/00-plan.md) | Fade a clip in and out | 2 | 8 | 2 |

## Questions, all in one place

★ is the recommendation. The first six deserve a look: they change something the owner decided before, or what a slip does on stage. The ids are new here, since three plans each had a Q1.

| Id | In the plan | Question | ★ |
|---|---|---|---|
| **CF1** | clip-fades F1 | Fades on timeline clips? The owner left them out on 2026-12-25 | Yes, handles in the clip's corners |
| **PG1** | play-the-grid PG1 | Do bare keys play cues from the start? | Yes, on the Grid tab only; Settings switches them off |
| **PG2** | PG2 | R is Retrigger, and would be a cell's key | Retrigger moves to Shift+R |
| **PG3** | PG3 | May a cell's key end a BLACKOUT, as a click does? | Yes; E-STOP still stays dark |
| **LS4** | live-sliders LS-4 | Does **Back to normal** bring brightness to full too? | Yes, in one click |
| **LD9** | space-time Q9 | A ripple over any look, from one effects cell (S6)? | Yes, after S5 |
| PG4 | PG4 | Is One look on in a new show? | Off |
| PG5 | PG5 | One look, and a held key is let go | Dark, as chosen for columns |
| LS1 | LS-1 | Which sliders under the grid? | Brightness, size, left–right, up–down |
| LS2 | LS-2 | Size and position on Perform too? | No, it keeps its two faders |
| LS3 | LS-3 | A real fader touched after an on-screen drag | It jumps to where the fader stands |
| LS5 | LS-5 | How far does Size go? | 10 to 100 % |
| LS6 | LS-6 | After the sliders can be learned | One cue on its own |
| BM1 | beat-motion Q1 | How far does a new wave move things? | Gently, never bigger or brighter than now |
| BM2 | Q2 | What is Spread called? | Spread, with "waves along the shape" after it |
| KW1 | keep-whats-playing Q1 | Where do you save from? | Right-click the empty cell |
| KW2 | Q2 | Are effect cells that are on part of it? | You choose: a second menu item |
| KW3 | Q3 | Cues started some beats apart | They keep that distance |
| KW4 | Q4 | Does editing a cue later change the saved look? | No, it's a copy |
| CF2 | clip-fades F2 | Where does Intensity stop? | 100 % |
| LD10 | space-time Q10 | Does a HIT ripple too (S7)? | Yes |
| LD11 | Q11 | One slider that ripples everything | Not now |
| LD12 | Q12 | A ripple from the middle out | No, two copies do it |

Needs no answer: play-the-grid P1 (While held in the toolbar) and S5 (approved 2026-12-15).

## Order

Only play-the-grid can start before `timeline-panel/integration` is on master.

| Wave | Lane | Phases, in order |
|---|---|---|
| **1. Live, most use for least work** | A, grid | play-the-grid P1 to P4 |
| | B, waves | beat-motion P1 to P3 |
| | C, sliders | live-sliders P1, P2 |
| **2. Bigger, and in the same render code** | A, render | Laser delay S5 · keep-whats-playing P1, P2 · clip-fades P1, P2, one after another |
| **3. What they lead to** | | clip-fades P3 · keep-whats-playing P3 · S6, S7 · live-sliders P3, P4 |

Walk the cards after each wave: V7, V2, V3 and V1 after wave 1; V5, V8 and a new ripple card (its text is in the space-time plan §8) after wave 2.

## Where they meet

- **`services/frame_service.clj`:** S5 splits `render-frames` in two, clip-fades changes the same function, keep-whats-playing changes the group branch, and live-sliders and S6 both change `global-effects`. So wave 2 is one lane, and whoever comes second in `global-effects` keeps the Masters last.
- **A group with a speed and a Laser delay:** keep-whats-playing gives a group its own clock, and S5 delays one. **Neither plan says whether the delay counts in the group's beats or the cue's.** Settle it when the second is built, with a row in its table.
- **A saved look and S6:** S6 puts a Laser delay on an effect in an effects cell. keep-whats-playing P3 copies such effects into a cue, where S6 doesn't read the delay, so **the saved look would stop rippling.** Whichever is built second must carry it over or say so in its notice.
- **One look and saving a pair:** with One look on, or While held with a mouse, only one cue plays, so there is no pair to save. A reason to keep PG4 off.
- **The Grid tab:** One look and Back in the header, sliders in the footer, saving in the empty cell's menu. No slider takes the keyboard from the cells' keys.
- **`animation/effects/intensity.clj:23`:** beat-motion P1 and clip-fades P3 both edit it; either can be first.

## Bugs found on the way

- **Consolidate leaves clips dark.** Two or more clips that don't start at bar 1 become a clip that never lights. *Ran at 475e97221:* two clips from beat 8 are dark on every beat, and the same two from beat 0 are lit. `timeline/region.clj:563` counts the inner clips from the region's start, and the render reads them as show beats. `timeline-panel/integration` has the same lines. In no plan yet.
- **A wave switched on and off again changes the cue:** size comes back at 0, intensity at 150 %. *Read, not run.* Fixed by beat-motion P1.
- **A track's Set Color undoes a clip's fade made with Intensity.** *Read, not run.* clip-fades P1 avoids it.
