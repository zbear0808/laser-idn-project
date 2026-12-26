# UX review: overview (2026-12-03)

**Status:** Review (2026-12-03): dark-means-dark and safe-by-default done, honest-status P0 landed; audition, controls-map and honest-status P1–P5 open   **Last verified against:** 5ad5a88d (this header; the body is 426648c2's)

**Deleted once finished (2026-12-24):** `screens/`. Read one with `git show 3feab830:plans/2026-12-03-ux-review/<file>`.

## Start here

Nine read-only reviews of the whole app, each from one perspective and one persona, ran in parallel against `master` at `426648c2`. They read the code and 62 headless screenshots of the app in test mode (`screens/`, described in `screens/INDEX.md`; nothing reached the network). Between them they report **148 findings: 6 Critical, 52 High, 64 Med, 26 Low**, each with `file:line` and a screenshot where one exists. Every Critical finding, and the High ones the plans lean on, were re-checked in the code by the orchestrator (§3), and the plan writers checked the rest of what they used (§10). Writing the plans turned up one more Critical finding: during BLACKOUT, a show that follows timecode lights the room (§3).

Five features came out on top across perspectives, and each now has a plan written to `.agents/rules/planning-guide.md` (§5): 25 phases in all, each shippable alone. Dark-means-dark and safe-by-default are done (alpha waves 1–2, `f770308f`, `35ca7e51`), and honest-status P0 is on master (`d1f50c93`); audition, controls-map and honest-status P1–P5 are open. Each plan opens with the decisions it needs from you, with a ★ recommended answer, and §7 collects the ones that block a plan or cut across several.

**Next:** honest-status P1, the band the other plans show their states in. The bugs in §6 can go at any time, each on its own branch with a failing test first.

What the reviews add to the 2026-11-21 live-performance exploration (`plans/2026-11-21-live-performance-ux/@5257d6b5`): that one looked at vibe mode and rig setup and proposed new designs, and none of it is built. This review covers every tab and window, as the app is today, and tests the earlier pain points against today's code. P1, P3, P4, P5, P7 and P8 are still open, and P6 is half fixed. The BLACKOUT label is no longer cut off, and the old tap-tempo, "0 FPS", unsafe-drop and duplicate-id bugs are fixed (04 §1).

## 1. The reports

| # | Perspective | Persona | Findings (C · H · M · L) | Its top feature |
|---|---|---|---|---|
| [01](01-first-run.md) | First run and learnability | Sam, a hobbyist with one IDN laser, who has read nothing | 13 (1 · 6 · 5 · 1) | Connect a laser and get first light |
| [02](02-building-looks.md) | Building looks: cues, effects, modulation | Rae, a programmer building 40–60 cues before a festival | 19 (1 · 5 · 7 · 6) | A cue library that holds a festival set |
| [03](03-timeline-and-sync.md) | Timeline shows and music sync | Dev, who programs a show to one track and runs it from timecode or CDJs | 20 (2 · 6 · 10 · 2) | Running a show from TC or CDJs |
| [04](04-live-operation.md) | Running the show live | Jo, busking a club night from the Grid and Effects tabs, in a dark booth | 16 (1 · 6 · 7 · 2) | One sure way to dark, on every tab |
| [05](05-rig-and-safety.md) | Rig setup, calibration and safety | Max, a touring tech with 4 lasers (one over the audience) and an hour before doors | 17 (1 · 6 · 7 · 3) | Rig check and safety at a glance |
| [06](06-input-mapping.md) | Controllers and input mapping | Kai, running the whole show from an APC40, TouchOSC and a few keys | 20 (0 · 8 · 8 · 4) | A Controls map, with a Map mode |
| [07](07-heuristics-consistency.md) | Consistency, visual design, accessibility | a designer doing a heuristic audit and a style guide | 14 (0 · 3 · 8 · 3) | A state-colour language |
| [08](08-errors-recovery.md) | Errors, recovery and trust | the operator when something breaks; the programmer's week of work | 16 (0 · 7 · 6 · 3) | A problems list that stays |
| [09](09-task-analysis-ia.md) | Task analysis and information architecture | a researcher counting clicks for 18 tasks | 13 (0 · 5 · 6 · 2) | Routing: where it goes, and what uses it |

Each report has the same sections: findings, what works well, the features that most need a better UX (ranked, each with a sketch, size and tier), Tier 0 quick wins, screens not captured, and questions for the owner.

## 2. Themes that several perspectives found

| Theme | Raised by | What the user meets | Plan |
|---|---|---|---|
| **T1. The screen doesn't tell the truth about output** | 01, 04, 05, 06, 07, 08, 09 | "Streaming · 60 fps" only means the driver call returned: a laser that is unplugged can stay green (the thumbnail's own tooltip says "Device delivery is not reported", `views/components/preview.clj:225-227`). On the Grid, a failing laser is "Streaming to 3 of 4 · 1 error" and a tooltip with a Java exception (`screens/extra/grid-with-one-laser-erroring.png`). Failures are 6-second notices that shrink first and drop their reason ("Could no…", `screens/extra/open-broken-project.png`). NO OUTPUT exists only on Perform and never fires for errors (`subs.clj:2926-2931`). Red means both "off" and "failing". A scan that finds nothing says nothing. An unplugged MIDI pad is never noticed | [honest-status](../2026-12-03-honest-status/00-plan.md) |
| **T2. Dark isn't reliably dark** | 01, 04, 05, 06, 07, 08, 09 | After ■ or Escape, any new cue start brings back every held cue at once (LV-1). During BLACKOUT, a show that follows timecode lights the room when timecode reaches it (§3). Two buttons are called Stop. BLACKOUT exists only on Perform, Escape (the one stop-only key) isn't in any menu, a test pattern stays lit through Stop, and Escape both cancels a learn and stops the show | [dark-means-dark](../2026-12-03-dark-means-dark/00-plan.md) |
| **T3. Light can start where nobody said** | 01, 05, 08, 09 | The audience tag and the Crowd Scanning group are two switches for one fact, and only the tag protects (RS-1). A laser added by hand starts On, and ticking On while streaming asks nothing. A zone that was never set looks the same as one set to the whole range. The rig report's Import and Set up rig switch lasers on with another venue's zones. Undo can switch a laser back on without a word (ER-1). Nothing shows the rig's safety at a glance | [safe-by-default](../2026-12-03-safe-by-default/00-plan.md) |
| **T4. Editing blind** | 01, 02, 03, 04 | The cue and effect editors have no picture and no play button, and at 1280 × 800 they cover the main preview. Double-clicking a cell to edit it plays or stops it first (on the Master cell it switches the dimmer cell off, so with fader 1 down the output jumps to full). An effect cell can only be judged by switching it on for every playing cue. The timeline editor can only show a moment by sending it to the lasers. Nothing shows what a modulator is doing | [audition](../2026-12-03-audition/00-plan.md) |
| **T5. Controls learned in eight places, listed in none** | 04, 06, 07, 09 | No screen lists the bindings, so checking a controller before a gig means a window per cell. Mapping 32 pads is about 96 actions, again in every project. A learn left waiting takes the next press from any controller on any tab for up to 30 s and moves that control off what it played. One action has five names | [controls-map](../2026-12-03-controls-map/00-plan.md) |
| T6. One thing, several names; one colour, several meanings | all nine | Target, Trigger, Control, Stop, Output, Follow, Sync/TC/MTC/Timecode, laser/projector/output (07 HX-3). Red, blue and green each mark unrelated states (HX-1); white text on the vibe's own colour falls to 1.7:1 (HX-2) | partly in each plan (each settles its own words); a glossary pass waits on Q14 |
| T7. Work doesn't carry over between sessions | 01, 06, 08 | Every launch opens the starter grid, there's no Open Recent and no autosave or recovery file, a never-saved show doesn't say so, and the MIDI and OSC setup is lost at every restart (05 F20, still open) | not yet planned (§4 row 6) |
| T8. Scale and batch work | 02, 04, 09 | The grid stops at 32 cues with no pages (BL-1); one cell can be selected; no Duplicate; a drop or paste overwrites without asking; routing a row of cues costs about 40 clicks and 6 windows (09 task 2) | not yet planned (§4 rows 7–8) |
| T9. A show that follows timecode or CDJs is easy to break | 03, 09 | One click in the editor turns off a running show's sync (TS-1); Duplicate makes the CDJs play neither copy (TS-2); when the lasers are dark, the Shows tab says only "Nothing playing" | bugs in §6; a later plan (§4 row 9) |

## 3. The Critical findings, re-checked in the code

Six came from the reviews; a seventh turned up while the dark-means-dark plan was written.


| ID | Finding | Checked | Plan |
|---|---|---|---|
| 04 LV-1 | After an emergency Stop or BLACKOUT, one new cue start relights every held cue | ✅ `:transport/stop` sets `[:playback :playing?]` false and keeps `:active-cues` (`events/handlers/timing.clj:102-111`); any start sets `:playing?` true again (`animation/cue_timing.clj:343-351`). This is what the vibe plan's probe v4 found; V2 made BLACKOUT sticky for the vibe keys only | dark-means-dark |
| 05 RS-1 | A laser in the Crowd Scanning group but without the "Scans the audience" tag gets All, Left, Right, Odd and Even cues from a vibe that doesn't allow the audience | ✅ `audience-groups` reads only the tag (`vibes/library.clj:77-100`); the group's description is "Audience scanning projectors" (`state/domains.clj:446-447`). The README's rule is kept to the letter (a cue *drawing on the group* is gated); the trap is that the group looks like the switch | safe-by-default |
| 01 FR-1 | First light goes out across the laser's whole range with no word about the safety zone | ✅ Add Manual… adds the laser enabled (`events/handlers/projector.clj:384-390`); the default zone is the whole range; nothing asks | safe-by-default |
| 03 TS-1 | The editor's tempo button ("Follow") turns off a running show's TC or CDJ sync and stops it; the show lock doesn't cover the editor | ✅ the button dispatches `:timeline/apply-op` `{:op :set-tempo :bpm nil}` (`visual_editors/timeline/inspector.clj:20-21`, `:307-310`); unlocking the tempo makes the show invalid for sync and the middleware turns it off (`events/handlers/timeline.clj:599-610`, `:655-663`); `:timeline/apply-op` isn't in `blocked-events` (`events/show_lock.clj:34-108`) | bug, §6 |
| 03 TS-2 | Duplicating a show bound to a track makes the CDJs play neither copy | ✅ `duplicate-of` drops only `:timeline/chase` and keeps `:show/track` (`events/handlers/shows.clj:458-463`); two shows on one track match `:ambiguous`, which is never picked (`rekordbox/match.clj:16`) | bug, §6 |
| new (dark-means-dark §1) | During BLACKOUT with nothing held, a show that follows timecode or a CDJ lights the room as soon as timecode enters it; File → New and Open also turn BLACKOUT off. No reviewer found it; the dark-means-dark plan's writer did | ✅ BLACKOUT clears the vibe voices and stops the transport (`vibes/engine.clj:485-490`); the engine's BLACKOUT gate covers only the test pattern (`backend/multi_engine.clj:205-211`), so show frames follow `:playing?`; a chase sets `:playing?` true when nothing is held (`events/handlers/timing.clj:221-240`, `animation/show_time.clj:219-224`); New and Open reset `:vibe-runtime` (`state/persistent.clj:317`). Read in code, not run; no test covers it | dark-means-dark |
| 02 BL-1 | The grid holds 32 cues, with no pages or banks | ✅ `[:grid :size]` defaults to 8 × 4 (`state/domains.clj:155`) and no event changes it. Critical for Rae's 40–60 cues; for a set that fits in 32 it is a ceiling, not a fault | not yet planned (§4 row 7; Q15) |

## 4. Features ranked

Ranked by what they fix (severity and how many perspectives meet it), with safety first. Sizes and tiers are the reports' estimates until a plan exists.

| # | Feature | Fixes (most severe) | Perspectives | Size | Tier | Status |
|---|---|---|---|---|---|---|
| 1 | **Status you can trust:** a band under the toolbar on every tab, honest laser tiles, a problems list that stays, plain words for errors | 21 findings, among them LV-3, LV-7, ER-2, ER-3, ER-4, ER-5, FR-3, FR-4, RS-6, IN-8 | 7 | M + M | 1 (the wire ping is a later Tier 2) | **planned** |
| 2 | **Dark means dark:** Stop and BLACKOUT that stay dark, reachable from every tab | LV-1 and the timecode case (both Critical), LV-2, LV-7, RS-4, IN-2, ER-12 | 7 | M | 2 (safety) | **planned** |
| 3 | **Light only where you said:** one audience switch, lasers that never start unasked, a rig check | RS-1 (Critical), FR-1 (Critical), RS-2, RS-3, RS-8, ER-1 | 4 | M–L | 2 (safety, saved files) | **planned** |
| 4 | **Audition:** a picture of what you edit, off the air; opening an editor never plays | BL-2, BL-3, BL-4, BL-11, FR-7, TS-6, TS-7, LV-4 | 4 | M–L | 1 (needs a decision on "one render per cue per tick") | **planned** |
| 5 | **A Controls map,** and learning that can't hurt a show | IN-1, IN-5, IN-6, LV-12, TA-4 | 4 | M–L | 1 (some parts 2) | **planned** |
| 6 | Pick up where you left off: reopen the last project, Open Recent, a recovery file, a machine input profile | FR-5, ER-6, IN-4 | 3 | M | 1–2 | next candidate |
| 7 | A cue library that holds a festival set: pages, Duplicate, swap on drop, colour, search | BL-1 (Critical), BL-6, LV-6 | 3 | L | 2 (cells, the trigger map and vibes are saved by `[col row]`) | next candidate, after Q15 |
| 8 | Routing: "Used by" lists that open each cue, a Target chip that shows where light really goes, a visible column menu, multi-cell selection | TA-1, TA-2, TA-3, RS-10 | 3 | M | 1 | next candidate |
| 9 | Shows that follow TC or CDJs: a sync strip that says why the lasers are dark, a guard on edits that would stop a running show, double-click to edit, Bind to track… | TS-1, TS-2 (both Critical), TS-3, TS-4, TS-5, TA-5 | 2 | M–L | 2 (the show lock; `:show/track`) | the two bugs first (§6) |
| 10 | One glossary, state colours, one editing grammar, visible keyboard focus, a type and contrast scale | HX-1 … HX-14, FR-9, BL-8 | all | M each | 0–1 | partly quick wins (§8); the words wait on Q14 |
| 11 | Modulation you can see and shape: live waveforms, beat buttons for the period, keyframes and modulators that don't switch each other off | BL-4, BL-5, BL-12 | 1 | M | 1 | BL-5 is a bug (§6); the readout is in audition |
| 12 | Rig identification: Identify that numbers the lasers, Check order, a test pattern on several lasers at once, a scan on every interface | RS-5, RS-6, RS-13 | 2 | S–M | 1 | later |
| 13 | Controller feedback (pad LEDs, TouchOSC labels), a learnable Control modulator with pick-up | IN-3, IN-7, IN-15 | 1 | M–L | 2 | later; IN-3 is a bug (§6) |
| 14 | Rows on the strip (truss, floor, audience): design E's setup half | P-1, RS-5, RS-10 | 1 | L | 2 | waits on zones Q1 |

Why these five first: each fixes findings met by several personas; three of them hold the Critical findings that can light the wrong place (LV-1, the timecode case, RS-1, FR-1); and two of them (status, controls map) are Tier 1 with a first phase that needs no decision. The status band is also the place where the other plans show their states (BLACKOUT, a learn waiting, a rig problem), so it comes first in the merge order (§5).

## 5. The plans

| Plan | Title | Phases (size · tier) | Owner decisions | First phase without a decision |
|---|---|---|---|---|
| [honest-status](../2026-12-03-honest-status/00-plan.md) | Status you can trust: one band, honest laser tiles, a problems list | P1 band, plain words, grey for off (M · 1) · P2 problems list, Open/Save reasons (M · 1) · P3 scan in words (S · 1) · P4 laser strip and pane states (M · 1) · P5 lost inputs, Link, CDJs (M · 1) | 10 | P1, once decisions 1–3 (where, order, colours) are answered |
| [dark-means-dark](../2026-12-03-dark-means-dark/00-plan.md) + [contract](../2026-12-03-dark-means-dark/01-contract.md) | Dark means dark: Stop and BLACKOUT that stay dark, from every tab | P1 pin today's behaviour, one test per contract row (S · 2) · P2 nothing unasked lights after Stop or in BLACKOUT (M · 2) · P3 one BLACKOUT on every tab, the 1 s hold, Esc and learn (M · 2) · P4 the words (S · 0) | 9 (5 need your yes: they change V2 A, O4 C, D10 A, S-Z1-3) | P1 (it only pins today) |
| [safe-by-default](../2026-12-03-safe-by-default/00-plan.md) + [contract](../2026-12-03-safe-by-default/01-contract.md) | Light only where you said: one audience switch, lasers that never start unasked, a rig check | P1 either switch protects (S · 2) · P2 new lasers come in Off, first light asks (M · 2) · P3 Undo, Redo, Copy and Remove ask first (S–M · 2) · P4 Check rig and badges (M · 1) · P5 one switch and the load conversion (M · 2) | 9 | P4 (read-only); P1 is tightening and closes RS-1 |
| [audition](../2026-12-03-audition/00-plan.md) | Audition: see what you edit before it goes out | P1 cells act on press; open or move without playing (S · 1) · P2 cue editor pane and ▶/■, the off-air machinery (M · 1) · P3 timeline editor pane (M · 1) · P4 Audition for TC/CDJ shows, in the pane only (M · 1) · P5 effect-cell pane (S · 1) · P6 modulator readout (M · 1) | 6 | none: P1 needs decision 1, P2 needs decision 2 (one render per cue per tick) |
| [controls-map](../2026-12-03-controls-map/00-plan.md) + [contract (p5)](../2026-12-03-controls-map/01-contract.md) | A Controls map, and learning that can't hurt a show | p1 learn bar on every tab, "was HIT's · Undo" (S–M · 1) · p2 Controls window (M · 1) · p3 Map mode (M · 1) · p4 the words (S · 0) · p5 the show lock and learning (S–M · 2) | 7 | p1 |

Where they meet, as the plans now say (the orchestrator aligned the names after all five were written):
- **honest-status** owns the band and the problems list. It reads `subs/dark-status` (dark-means-dark's) for BLACKOUT and Stop, mounts controls-map's `learn-bar/learn-bar` as a second line under the band, and takes `subs/rig-problems` (safe-by-default's) into its `subs/problem-sources`. Until each of those lands, it builds the same shape from today's state.
- **dark-means-dark** owns ■, Space, Escape, BLACKOUT, Stream's Stop and their words. Its Escape rule covers a waiting learn and controls-map's Map mode: Esc ends either and goes no further.
- **controls-map** owns learn. Its Map mode borrows ⇧-click on cells (add a second control) while it is on; audition gives ⇧-click to "open the editor" the rest of the time.
- **audition** owns the editors' previews and how a cell tells play from edit; honest-status owns the main Preview Grid.
- Merge order: honest-status P1 first (the others show their states in its band), then any order. dark-means-dark P1 and safe-by-default P1 are small and close Critical findings; they can go as soon as their decisions are answered.

Phases, branches, files and named tests are in each plan.

## 6. Bugs found on the way

Small, specific defects. Each can be fixed on its own branch with a failing test first, ahead of or alongside the plans.

| ID | Bug | Where | Tier | Checked |
|---|---|---|---|---|
| 03 TS-1 | Unlocking a running show's tempo in the editor turns its sync off and stops it; the show lock doesn't refuse it | `inspector.clj:307-310`, `timeline.clj:599-663`, `show_lock.clj:34` | 2 (the show lock) | ✅ |
| 03 TS-2 | Duplicate keeps `:show/track`, so two shows match one track and the CDJs play neither | `shows.clj:458-463` | 2 (`:show/track`) | ✅ |
| 02 BL-5 | Enabling keyframes on an effect switches off all its modulators, and disabling keyframes doesn't switch them back (on the Master cell: fader 1 is cut and intensity sticks at 50 %) | `events/handlers/keyframe.clj:118-185` | 1 | ✅ |
| 06 IN-3 | The MIDI CC modulator's Channel field counts from 1, but the evaluator reads the 0-based store, so "Ch 1" follows channel 2 once it moves (05 F19, still open) | `animation/modulators.clj:125`, `animation/modulator_evaluators.clj:216-232` | 2 (saved chains need a migration; Q11) | ✅ |
| 03 TS-15 | The CDJ latency hint says "positive: the lasers run later", but a positive value plays the show earlier | `djlink_settings.clj:111`, `timeline/playback.clj:168-176` | 0 | ✅ |
| 06 IN-11 | The MIDI channel filter counts 0–15 while every label counts 1–16, applies only on Enter, and drops what it can't read | `midi_settings.clj:63-76`, `:161-175` | 0–1 | report |
| 02 BL-15 | Presets added to a cue that doesn't exist yet stack in reverse: `:cue-chain/add-preset` creates the cell with `conj` on nothing, a list, so each later preset lands at the top (the Effects grid starts a cell as `{:items []}`) | `events/handlers/cue_chain.clj:93-97`, compare `events/handlers/effects.clj:160-163` | 0 | ✅ (`update-in … conj` on a missing cell) |
| 03 TS-18 | The offset list gives each track's beat 0 (slot + first downbeat), and its tooltip calls that the TC start to type into a timecode program; a program that wants the track's start puts the show early by the downbeat offset | `rekordbox/timecode.clj:154-163`, `views/dialogs/rekordbox_import.clj:267-273` | 1 | report; needs Q12 |
| 08 ER-8 | An effect that throws is skipped and the frame passes on, so if the Master's Intensity effect threw, the lasers would run at full brightness while the fader reads 0; no screen says which cue or effect failed. No way to make one throw was found | `animation/effects.clj:374-391`, `services/show_clock.clj:93-100` | 2 (safety) | ✅ the skip; the bright Master is inferred |

## 7. Decisions for the owner

Each plan's "Start here" has its full list, with a ★ recommended answer and what changes otherwise. These are the ones that block a plan or cut across several.

| # | Question | Blocks | ★ |
|---|---|---|---|
| Q1 | After ■ (Stop), should a new cue start bring back every held cue (today), or play alone? | dark-means-dark | it plays alone, and the held cues are let go |
| Q1b | During BLACKOUT, may anything light: a grid click (V2 A says yes today), ▶, Space, timecode? | dark-means-dark | no: presses wait held and come back with the light; the light comes back by holding BLACKOUT 1 s (this takes back V2 A's "press again") |
| Q2 | A BLACKOUT button in the toolbar, on every tab, separate from ■ and Space? It is Perform's BLACKOUT shown everywhere, not a new output switch (O4 C refused one) | dark-means-dark | yes |
| Q3 | BLACKOUT already darkens a test pattern (`multi_engine.clj:205-206`). Should ■ turn test patterns and Identify off too, and should they be refused during BLACKOUT? Done in the handlers, not the safety stage; it overrides the zones plan's S-Z1-3 | dark-means-dark | yes |
| Q4 | What does Escape do? Today it is ■. | dark-means-dark, controls-map | it turns BLACKOUT on, never off; while a learn waits it only cancels the learn |
| Q5 | Make "Scans the audience" and the Crowd Scanning group one switch? Both live in `rig.edn`; on load, a laser in the group without the box gets the box (the safer reading), and routing stays as it was | safe-by-default | yes: the box is the switch, Crowd Scanning its group (renamable, not deletable) |
| Q6 | Should a laser start dark until you have looked at its safety zone, or ask once, or stream as today? Should Add Manual… add a laser Off, like a scanned one? | safe-by-default | ask once; add Off |
| Q7 | Should Undo or Redo ever make a laser emit again without asking? | safe-by-default | no: they ask, in the question Undo already asks for a larger zone |
| Q7b | Should the rig report's Import and Set up rig bring new lasers in Off? (reopens Q-ZR-8, built as "as the show had it") | safe-by-default | yes; a laser already here keeps its own On |
| Q7c | When a laser is removed, should its cues stay pinned to it, rather than today's preset "Replace references with: All", which widens where they draw? | safe-by-default | yes, leave them pinned |
| Q8 | May an editor's preview render a cue that isn't playing (a second render per tick, never sent), bending zones invariant 8? | audition | yes, only while an editor is open |
| Q9 | How should a cell tell "play" from "edit"? A double-click begins with a press, so it can't both open without playing and keep presses instant | audition | a press acts at once; ⇧-click or the menu opens the editor; a double-click opens only an empty cell; ⇧-drag moves |
| Q10 | Should the show lock refuse a learn that would replace a binding? | controls-map | ask before replacing |
| Q11 | What does a saved MIDI CC modulator's `:channel` mean, 1-based (as its field says) or 0-based (as the evaluator reads)? | the IN-3 fix | 1-based, with a migration |
| Q12 | Should the rekordbox offset list give each track's slot start (01:00:00:00) or its beat 0 (01:00:00:03)? Which do ShowKontrol and TimecodeLink expect? | the TS-18 fix | needs checking |
| Q13 | May IDN lasers be pinged (IDN-Hello) or asked for an acknowledge while streaming, so a laser that doesn't answer is marked? | honest-status's later Tier 2 phase | yes, at most once a second |
| Q14 | Which words win: laser or projector on screen; Sync or Follow; TC or MTC; control, key or pad? | the glossary pass (T6) | laser; Sync; TC; control |
| Q15 | Is 8 × 4 = 32 cues a deliberate limit (sized for a Launchpad), or should the grid grow (pages, or a taller grid)? | §4 row 7 | pages |
| Q16 | How many lasers do you usually run, laid out how? (zones Q1, still open) | §4 rows 12 and 14 | — |

## 8. Quick wins (Tier 0), merged

The nine reports list 137 quick wins; many repeat. These are the ones raised by two or more reports, merged. The ones a plan absorbs are marked with its name; the rest can go as one batch of small commits, each with its test first.

| Quick win | Raised by | Where | Absorbed by |
|---|---|---|---|
| A grey pill for "Not streaming"; red only for errors | 01, 04, 07, 08 | `toolbar.clj:240-243`, `css/layout.clj:56-63` | honest-status |
| Plain words for network errors (UnknownHost → "Can't find <host> on this network"), the raw text in the tooltip | 01, 04, 05, 08 | `backend/output_errors.clj:23-34`, `rig_strip.clj:75-84` | honest-status |
| The toolbar's "1 error" names the laser and opens its card (`:ui/reveal-projector`, as LOW FPS does) | 01, 04, 08, 09 | `toolbar.clj:259-297`, `subs.clj:695-728` | honest-status |
| A scan that finds nothing says so, and what to check | 01, 05, 08 | `events/handlers/projector.clj:267-273`, `rig_strip.clj:105-114` | honest-status |
| NO OUTPUT also when every wanted laser errors | 04, 08 | `subs.clj:2926-2931` | honest-status |
| The notice gets a minimum width, so it isn't the first thing to shrink | 07, 08 | `status_bar.clj:77-83` | honest-status |
| The stream button reads "Stop streaming" (two buttons are called Stop today; "Output" already means four things) | 04, 08, 09 | `toolbar.clj:305-315` | dark-means-dark |
| ■'s tooltip says what it does ("Stop · Space"); Esc moves to BLACKOUT | 01, 04 | `toolbar.clj:53-56` | dark-means-dark |
| Remove…'s question names the safety zone and says Undo brings it back | 05, 08 | `events/handlers/projector.clj:686` | safe-by-default |
| A stopgap amber "in All" line for a laser in Crowd Scanning but untagged; the Graphics tag's tooltip says it's only a label | 05, 09 | `views/tabs/projectors.clj:293-312` | safe-by-default |
| A rename commits on focus loss, and editor titles say "Double-click to rename" | 01, 02, 07, 09 | `inline_edit.clj:33-38`, `:86-89`; `list.clj:408-412` | — |
| An empty effect cell's menu drops Copy Effects and Clear Cell; Clear Cell goes last on cue cells | 02, 04, 09 | `grid_cell.clj:323-344`, `:488-530` | — |
| The toolbar's Trigger combo gets a tooltip ("Default: each cue's own mode"), and Default reads "Per cue" | 01, 04, 07 | `toolbar.clj:69-103` | — |
| The inspector's words: "Follow" → "Sync", "MTC" → "TC", "Starts at" → "TC start", the tempo button "Follow" → "Unlock" | 03, 07, 09 | `inspector.clj:196`, `:308`, `:311`, `:328` | — (TS-1's bug fix stands apart) |
| New Zone Group says what a group is ("A group is a set of lasers that cues can draw on") | 05, 07, 09 | `zone_group_editor.clj:109` | — |
| Help → Documentation (and About) open the README's tour, not `docs/` | 01, 09 | `events/handlers/menu.clj:563-564` | — |
| The trigger editor's "Target:" reads "Plays:"; "Learn Trigger..." loses its ellipsis | 06, 07 | `cell_trigger_editor.clj:44`; `grid_cell.clj:354`, `:511` | controls-map |
| A cell's tooltip lists the controls bound to it | 04, 06 | `grid_cell.clj:92-99`, `:248-255` | controls-map |
| F2 renames in lists, as the docstring promises | 02, 07 | `list.clj:15`, `:838-866` | — |
| Theme accessors replace the hex literals in views (01 F23, still open) | 02, 05, 06, 08 | `modulator_param_control.clj`, `projectors.clj`, `midi_settings.clj`, `rig_file_status.clj`, `rig_report.clj` and more | — |
| "Used by N cues" on Zone Groups opens a list of the cues | 09 (and 05 RS-10) | `views/tabs/zones.clj:359-362` | — (§4 row 8) |

## 9. What works well (keep it)

The reports agree on these, and the plans keep them:

- **Named undo everywhere** ("Undo Move Cell", "Undo Delete Vibe"), 50 steps deep, with editors that each take ⌘Z (01, 02, 04, 06, 07, 08, 09).
- **Saves that can't damage the last good file**, an unsaved-changes guard on New, Open and Exit, and a rig that saves itself apart from the show (01, 08).
- **The rig report on Open:** one row per mismatch, each with its own fix, and "Your rig's safety zones and calibration are kept" (05, 08, 09).
- **Safety that fails dark and asks before widening:** an unreadable zone keeps the laser dark, wider zones ask and narrower ones never do, the test pattern draws the real limit after calibration (05, 08).
- **Status in words beside colour** where it exists: "Streaming to 3 of 4 · 1 error", "OUTPUT OFF · 4 cues held", "· now" and "· next" on vibe chips (04, 07).
- **One non-modal editor that follows the grid**, a typed clipboard that crosses windows, and new items that arrive selected (02).
- **Perform's pads** fire on press, never take the focus, and Learn all walks the five keys and names whose key a refused press is (04, 06).
- **The timeline's gestures** preview locally and commit once, the MTC chase lands jumps exactly, and the import previews every TC start before Apply (03).
- **Device work on its own worker with request ids**, holds let go on disconnect, and fader learn that ignores noise (06).
- **The zone pattern editor's live "Now" row**, the model for showing a modulated value without going through app state (02).

## 10. What the plan writers found wrong in the reviews

Each plan writer re-read the code behind the findings it used. Most matched; these didn't, or were short. The reports are left as written; read them with this list.

| Finding | Correction | Found by |
|---|---|---|
| — (none) | During BLACKOUT with nothing held, a show that follows timecode lights the room when timecode enters it; File → New and Open turn BLACKOUT off (now in §3) | dark-means-dark |
| overview Q9 | "A double-click only opens, never plays" can't sit with "a live press must not wait": a double-click begins with a press. Q9 is reworded | audition |
| 04 LV-4 | The Master cell's double-click switches the dimmer *cell* off, so with fader 1 down the output jumps to full; the hint is at `tabs/effects.clj:25`, not `:26` | audition |
| 04 §5 feature 3 | "A drag only after a 300 ms hold" can't work with cells that act on press: the press has already played or stopped the cue | audition |
| 01 FR-7 | An editor's ▶ through `:grid/trigger-cell` follows the toolbar's Trigger mode and can't stop a Retrigger cue; the plan uses activate and release | audition |
| 03 TS-7 | Short: for a TC or CDJ show, a ruler click doesn't even move the cursor (a lane click does) | audition |
| 04 LV-2, 04 §8 Q3, overview Q3 | BLACKOUT already darkens a test pattern (`multi_engine.clj:205-206`, with a test). The gaps are that ■ leaves it lit and that it relights when the light comes back. Q3 is reworded | dark-means-dark |
| 06 IN-2, 04 LV-2 | Esc stops the show only while something plays; the hidden menu item is disabled otherwise | dark-means-dark |
| 05 RS-4 | File → New also clears the test pattern, not only Open | dark-means-dark |
| overview §8 | ■'s tooltip shouldn't say "Esc" once Esc is BLACKOUT's; the stream button reads "Stop streaming", not "Stop output" ("Output" already means four things). §8 is updated | dark-means-dark |
| 05 RS-8 | "At the show's addresses" holds only for lasers this rig doesn't have; Set up rig keeps this rig's address for every laser it matches (`state/rig_file.clj:217-221`, `:275-277`), and its dialog says so (`rig_report.clj:59`) | safe-by-default |
| 05 RS-2, 01 FR-1 | A zone never set and one set to the whole range differ in the saved data (no `:safety` key); only the safety stage's reading and the UI treat them alike, so no new saved key is needed | safe-by-default |
| 05 §5 feature 2 | The audience tag and group membership live in `rig.edn`; a show's zip only carries a copy that Open never applies (D-30). The conversion runs on `rig.edn`, and on a show's copy only when Set up rig or Import brings its lasers in | safe-by-default |
| 09 TA-6 | Half right: the group marks only cues sent to Crowd Scanning; the tag marks every cue that reaches the laser through All, Left and the rest. That difference is the RS-1 trap | safe-by-default |
| 08 ER-1 | `events/core.clj:938-940` is the pipeline's docstring; the engine start it describes is in `handlers/output_sync.clj` | safe-by-default |
| 06 IN-5 | "64 dialogs" overstated: the ⚡ already marks bound cells, so it's one window per ⚡ cell (09 TA-4 has it right). And many subs read the whole trigger map (`subs/cell-trigger-targets`, the role and pad binding subs, the lint, the checklist); none lists it, which is the point | controls-map |
| 06 IN-10 | The test that pins the raw-EDN label uses a gamepad id `:a` the gamepad never sends (real ids are `[controller button]`, `input/gamepad.clj:66-68`), so it doesn't pin the label users see | controls-map |
| 06 IN-1, 04 LV-12 | Short: under the show lock, a cell's Clear Triggers and the trigger editor's Remove are not refused, while a pad's Clear is. The lock protects pads and cells unevenly | controls-map |
| 06 §5 feature 1 | The saved shape already allows several controls per role; what makes a second control per role Tier 2 is that the vibe engine keeps one hold per role | controls-map |
| 08 ER-5, 01 FR-12, 09 TA-13, 04 LV-16 | The notice doesn't shrink *first*: it shrinks together with the status bar's Output value, the only other item without a minimum width (`status_bar.clj:46`, `:227`). The fix stands | honest-status |
| 01 FR-11 | The empty pane isn't always "No Preview": a stalled show clock shows "Show clock stalled" (`preview.clj:173`) | honest-status |
| 08 ER-3, 04 LV-7 | Perform's NO OUTPUT banner also needs vibe mode to have played this session (`subs.clj:2912-2918`, `:2927`); only FR-4 says so | honest-status |
| 04 §5 feature 2 | The band needs new subscriptions, a view, theme tokens and a periodic MIDI listing, not only existing subscriptions; and re-listing MIDI assumes Java Sound drops an unplugged device, unverified on macOS (a hardware check) | honest-status |
| 08 §5 feature 1 | The exception-to-sentence mapping must live in a pure namespace, not the view: the device worker needs it to see the underlying exception (a port in use), which the view never gets | honest-status |

## 11. Files

| Path | What |
|---|---|
| `01-…09-*.md` | the nine reports |
| `screens/INDEX.md` | what each screenshot shows, and the state and window size it was taken at |
| `screens/first-run/`, `populated/`, `small-1280x800/`, `dialogs/`, `menus/`, `extra/` | the 62 screenshots |
| `screens/scripts/` | the REPL scripts that made them, run in order through `.agents/skills/app-repl/nrepl_eval.clj` after `.agents/skills/plorer/helpers.clj` |
| `../2026-12-03-honest-status/`, `../2026-12-03-dark-means-dark/`, `../2026-12-03-safe-by-default/`, `../2026-12-03-audition/`, `../2026-12-03-controls-map/` | the five plans |

Caveats: the screenshots come from the headless platform, which draws fonts slightly differently from a real window; keyboard focus, drag and drop, tooltips and a non-blue vibe on Perform weren't captured (each report's §7 says what it would still like to see). Behaviour on real hardware (a laser switched off, a MIDI device unplugged) is inferred from the code and marked so; the checks belong in `plans/2026-11-25-manual-checks.md`.
