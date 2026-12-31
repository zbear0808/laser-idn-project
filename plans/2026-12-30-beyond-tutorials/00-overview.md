# What Pangolin teaches people to do in BEYOND, and how hard it is here

**Status:** Review (2026-12-30)   **Last verified against:** aea89d117
**Depends on:** none   **Supersedes:** none   **Related findings:** 2026-12-15-beyond-gaps §1 and §2, 2026-12-28-timeline-user-walks/01-report, 2026-12-03-ux-review BL-12, F2

## Start here

The owner asked (2026-12-30) for a script that fetches every official BEYOND tutorial, so that they can tell our blind agents what to try, and show what is much easier in BEYOND. The script is the `beyond-tutorials` skill. Five agents read the 120 lessons that teach something a user of this app would want, and compared 115 jobs. From those come 14 walk cards, `.agents/skills/ui-walk/jobs/beyond/`. The six biggest gaps have a plan each: **[06-order.md](06-order.md) has their questions and build order.** The planners traced our side again, and their corrected counts are in the tables below. **No card has been walked. Next is** the owner's answers there, and the choice in §5.

BEYOND's inputs were counted from the videos' pictures where a report says so, else from the narration. Ours were read in the code: nothing was run. Both can be wrong by a few, and only a walk shows whether a person finds the way at all.

| Report | Jobs | Can't here | Much easier there | About the same | Easier here |
|---|---|---|---|---|---|
| [01-live](01-live.md) (A) | 30 | 12 | 8 | 7 | 3 |
| [02-zones](02-zones.md) (B) | 23 | 7 | 8 | 3 | 5 |
| [03-effects](03-effects.md) (C) | 23 | 7 | 5 | 9 | 2 |
| [04-timeline](04-timeline.md) (D) | 20 | 10 | 3 | 4 | 3 |
| [05-content](05-content.md) (E) | 19 | 4 | 7 | 6 | 2 |
| All, with repeats between areas | 115 | 40 | 31 | 29 | 15 |

A tutorial shows what its maker does well, so this leans BEYOND's way.

## 1. What is much easier in BEYOND

Ranked by how often the job comes up and how much more it costs here.

| # | What | BEYOND | Here | Jobs | Tracked |
|---|---|---|---|---|---|
| 1 | **Change everything that's playing, by hand.** Sliders for size, position, brightness and colour stand beside the grid. Here Perform's Intensity looks like a slider and is a progress bar | 1 drag | 3 for brightness, 5 for size | A3, B14, C16 | The meter only: ux-review 09 |
| 2 | **Make lasers differ while one look plays:** a ripple from laser to laser, a mirrored pair, a fader each | 2 to 4 for a ripple | 25 to 31, for every cue; a keyframed move can't | A1, B1, B4, B6 | The ripple only: space-time-modulation S5, not blocked |
| 3 | **Make a size or a position move with the beat.** Scale and Translate open on a picture with no ∿; it is behind **Numeric**, and then runs from −5 to 5 | 4 to 6 | 10 | C1, C2, C10, C15, E2 | The range: BL-12. The hiding: no |
| 4 | **Keep what is playing as one cue** | 3 | 8 to 23, losing targets, speed and timing | A22, B7, E18 | No. beyond-gaps §2 calls it covered |
| 5 | **Play the grid like an instrument:** keys on the cells from the start, show while held, one look at a time, back to the last look | 0 or 1, for all cues | 3 or 4 for each cue; one look at a time takes 2 a change, with a dark gap; back can't | A5, A6, A7, A9 | No |
| 6 | **Fade a clip in and out** with a handle in each corner | 2 a clip | about 8 a clip, and a full-height curve goes to 300 % | D1 | No |
| 7 | **Copies round a centre, and shapes made of separate beams** | 3 to 7 | 19 to 29, again for another number | C3, E1, E8 | No |
| 8 | **Change a thing once that is used in many places:** a look, a colour, an aim point | 1 to 6 | once for each place | B9, C5, D2, D12 | D2, D12 in part: edit-many-clips |
| 9 | **Leave it running:** cues in turn on the beat, shows in turn all day. The button named AUTO changes only the vibe, and the stock vibes then light nothing | 1; 9 | no way but one long show | A13, A14 | No. beyond-gaps §2 counts playlists as covered by timecode |
| 10 | **Marks for the parts of the song** | a key each | none | D3, D4 | One line in ux-review 03 |
| 11 | **A client's PNG as a cue** | 4 | can't; trace it elsewhere, which the app doesn't say | E10 | own-content §9, Future |

**The pattern:** where things go is this app's strength. Its weakness is the hand on what is already playing (1, 2, 4, 5) and things shared between cues (8). For 3, the engine can do it and the screen hides it, so that one is likely the cheapest to fix.

## 2. What is easier here

Sending cues, columns, tracks or a whole show somewhere (A18, B19, B20, D16); left and right answering each other (D17); teaching a control its job (A11, A26); one effect over several tracks (B21); stretching a clip without its curves moving (D15); keeping light off a spot (B22); finding and stopping flicker (B23, E15); mirrored abstracts (C17); words that fly in (E16).

## 3. Mistakes in the app met on the way

Checked in the code at `aea89d117`:

- The cue editor's Trigger tooltip says the toolbar's Trigger can set **While held** for every cue (`views/dialogs/common.clj:89`). The toolbar's list has no While held (`views/toolbar.clj:31`).
- The README says Reveal's End on a **Sawtooth** draws a shape on. The sawtooth runs down (`animation/time.clj:16`), so it rubs the shape out; Ease In-Out draws it.

From the reports, not checked again: the README's list of Shape effects leaves out Clip, and a tap-tempo action for learned controls exists that no menu offers (`events/handlers/triggers.clj:85`).

## 4. The cards

Compare a walk's **second** try with these. They're for the reader of the walk: an agent must not see them.

| Card | Job | BEYOND | Here, from the code | From |
|---|---|---|---|---|
| V1 | Take everything small and dim, then back | 4 a time | 8 to set up, then 4 | A3 |
| V2 | One ring breathes on the beat | 6 | 10 | C1 |
| V3 | A wave runs along a line | 6 on a line that exists | 11, or 5 through Abstract | C2 |
| V4 | Six triangles in a ring, then eight | 7, then 1 | 27, then nearly all again | C3 |
| V5 | Keep this pair as one look | 3 | 8 to 10 | A22, B7 |
| V6 | Move a look between lasers as it plays | 1 a move, once set up | 4 a move, once set up | B5 |
| V7 | Eight looks on eight keys, while held | 1 | about 35 | A5, A9 |
| V8 | Four looks that fade in and out | 2 a look | about 8 a look | D1 |
| V9 | Two shows in turn, for ever | 9 | can't, but as one long show | A14 |
| V10 | Write the song's parts on the timeline | 5 and a key each | can't as marks | D3 |
| V11 | See a show on four lasers you don't own | 23 | 21, if you guess that any address will do | B13 |
| V12 | Four looks in turn by themselves | 1 | about 11, as a show | A13 |
| V13 | Recolour one look everywhere in a show | 6 | 2 or 3 a clip; about 13 on `timeline-panel/integration` | D2 |
| V14 | Eight separate beams in a ring, then twelve | 7 | 19, and they're arcs | E1 |

- **No card for the ripple across lasers (1 in §1's row 2).** Its fix is planned and we know what a walk would say. Walk it once S5 is built.
- **V8, V10 and V13** should wait for `timeline-panel/integration`, which changes the editor.
- **V9, V10 and V14** may end in giving up. What people try first is the result.

## 5. Which cards to walk?

A walk is about $3 and 14 minutes, two at a time, and replaying the claims adds about a third.

- **W1.** ★ The eleven that don't wait on the timeline work: V1 to V7, V9, V11, V12, V14. About $33 and an hour and a half, then about $11 for the replays. Then V8, V10 and V13 after that branch lands.
- Only the five that cost most on stage: V1, V2, V5, V6, V7. About $15 and 45 minutes.
- None: §1 is enough to choose fixes from. Cheapest, but it leaves "would they find it?" unanswered.

## 6. How far to trust this

- **What was fetched:** 928 videos and shorts on Pangolin's channel, of which 221 are BEYOND lessons in English. The filter goes by title and playlist; `tutorials.py list --left-out` says what it dropped.
- **What wasn't read:** 101 of the 221, chosen by title: lighting consoles and DMX, the Universe panels and PangoScript, 3D modelling, other makers' visualisers, Pangolin's own hardware, licences and adverts. The QuickShow lessons were left out too.
- **Old lessons:** some date from 2012 to 2016. The reports give each one's year.
- **No words:** 15 or so lessons are music over a recording, two of them on timelines and abstracts. They were read from pictures.
- **Our side** was read by one agent an area, and traced again only for the six gaps that have plans. There, most counts held; three were too high. Two areas gave different counts for the same job (A22, B7), since they started from different cues.
