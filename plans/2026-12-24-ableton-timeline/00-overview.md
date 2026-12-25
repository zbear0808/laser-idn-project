# Timeline editor works like Ableton Live's Arrangement (AT)

**Status:** Proposed (2026-12-24)   **Last verified against:** 3feab8305
**Depends on:** 2026-12-22-improvement-review (wave 5 splits `timeline_editor.clj`, `header.clj`, `toolbar.clj`)
**Supersedes:** none yet
**Related findings:** UX review 03 TS-8 (no solo), TS-9 (editing basics), TS-10 (looping)

Paths are under `src/laser_show/` unless they start with `test/`, `docs/` or `plans/`. **NEW** marks what doesn't exist. Short names: `M` = `timeline/model.clj`, `H` = `events/handlers/timeline.clj`, `E` = `views/components/visual_editors/timeline_editor.clj`, `T/` = `views/components/visual_editors/timeline/`.

Supporting files, all in this folder: `audit-01-editor.md` (the editor today, every key and gesture), `audit-02-automation.md` (automation today), `ableton-reference.md` (Live 12's manual, with what it doesn't say marked UNCONFIRMED). Everything here comes from reading code and the manual; nothing was run.

## Start here

Nothing is built. The owner answers §9, then **next is P1**, on branch `ableton-timeline/p1`. First let three unmerged branches land, because they move the code P1 edits: improvement-review wave 5, rare-failure-review (`events/handlers/timeline.clj`) and friendly-abstracts (`inspector.clj`). Re-check the line numbers then.

On approval this plan takes over P5–P8 of `plans/2026-12-04-param-automation/` (its P1–P4 are on master): mark that plan Superseded and name it in the header here. Its §7.16–7.23 stay the behaviour spec for P5 and P7.

**The goal (the owner, 2026-12-24):** the timeline editor matches Ableton's editor closely: the same shortcuts (split and the rest), a browser sidebar to view content, and automation that works the same way.

**The one idea behind it.** Ableton edits a *time selection*: a range of time on one or more tracks. Split, cut, copy, paste, duplicate, delete and move all act on it, and carry the clips and the automation inside it. We have three separate selections (clips, a take range, an automation span) and per-clip operations. So P1 makes the time selection the thing every command acts on, and the later phases build on it.

**Tier 2:** P4 changes how a show saves automation. No safety-stage file changes.

## 1. Current behaviour (file:line)

| Area | Today | Ableton |
|---|---|---|
| Selection | a set of clip ids (`H:282-296`), a one-track range used only for takes (`H:349`), an automation span (`H:231`) | one time selection; clip title bar selects a clip |
| Click in a clip | selects the clip, doesn't move the insert cursor (`T/canvas_input.clj:74-105`) | sets the insert marker or selects time |
| ⌘E | splits selected clips at the cursor (`M:795`) | splits at the click, or at both edges of the selection |
| Cut, copy, paste | none in the timeline (`state/clipboard.clj:14` has no timeline type) | ⌘X ⌘C ⌘V |
| ⌘D | copies, selection stays on the originals, so a second press stacks copies (`M:760-767`, `H:121`; read, not reproduced) | the selection moves to the copy |
| ← → | move 1 beat or ¼, then snapped, so a 1-bar grid moves nothing (`H:407`, `M:691-704`; read, not reproduced) | move by one grid step |
| Overlapping clips on a track | stack, hatched, both play (`T/draw.clj:151-168`) | one clip at a time (overwrite on drop is UNCONFIRMED) |
| Space | pause/resume (`H:563`) | stop/start from the insert marker; ⇧Space continues |
| Grid | drawn lines follow zoom, not the snap value; no grid keys | ⌘1–⌘5 |
| Tracks | mute only; fixed heights (`timeline/layout.clj:16-32`) | solo, deactivate, rename, group, resize, fold keys |
| Browser | right side, fixed 280 px (`css/timeline.clj:221`), button grid, no search, presets and effects only (`T/browser.clj:18-60`) | left, resizable, searchable list, preview, ⌘⌥B |
| Track automation | separate "curve tracks" holding clip-like curve blocks, latest start wins (`M:961`, `timeline/automation.clj:155`); doesn't move with clips | one envelope per parameter over the whole track, on lanes under it, moves with clips |
| Clip envelopes | on the clip's effect, one lane open at a time (`timeline/layout.clj:175`) | clip envelopes |
| Automation Mode, lanes, choosers, curves, shapes, lane clipboard | none (planned as the old plan's P5–P7) | all present |
| Keys | learned perform keys fire with the editor focused unless the canvas claims them (`input/keyboard.clj:37`, `E:531`); canvas keys work only after a click | — |
| Editor window | main-menu shortcuts don't reach it: no ⌘S, no Esc E-STOP (`views/components/title_bar.clj:159-160`; needs a live check) | ⌘S saves |

## 2. Root cause

1. Each command was written for a clip selection, so nothing can act on "this stretch of these tracks".
2. A track parameter's automation is modelled as clips on an extra track, so it can't follow the track's clips, can't be a lane, and needs selecting before editing.
3. The editor's keys were added one at a time, sharing the keyboard with perform triggers, with no rule for which wins.

## 3. Reuse / extend

| Existing thing | How it's reused |
|---|---|
| `takes/clip-to`, `M/split-clip` (`M:769`), `M/move-clip` (`M:222`), `M/shift-nested-starts` (`M:209`), `chains/deep-copy-items` | the region operations are built from these; groups and clip envelopes already travel |
| `M/apply-op` (`M:1174`), `op-label` (`M:1190`), `:timeline/apply-op` (`H:166`, `:766`) | every new edit is an op here: one undo step, named |
| `state.clipboard/payload` (`state/clipboard.clj:126`), `:clipboard/write` (`events/core.clj:882`) | a NEW `:timeline-region` clip type; no new effect |
| a clip effect's `:automation {k [[beat v] …]}` and `timeline/automation` | track effects take the same shape (P4), so there is one envelope format |
| `timeline/automation/edit-points`, the P3 gestures, `layout/envelope-points` | unchanged; they edit whichever lane is open |
| `replay/param-index` (`timeline/replay.clj:329`) | built from track effects' envelopes instead of curve items; the per-tick read is unchanged |
| `timeline/recording_takes/voice-clip` (`:35`) | dragging a grid cue from the browser makes the same clip a recorded one is |
| `services/offline_render/cue-ticks` (`:135`) | the browser preview draws on screen only, never to a laser |
| old plan §7.16–7.22 | the behaviour of menus, curves, shapes, stretch/skew and draw steps (P5) |

## 4. Changes per phase

### P1: time selection and edit commands
- `laser-show.timeline.region` (**NEW**; `M` is 1,249 lines and this is one concept). A *region* is `{:track t :from s :to e}`.
  - `selection->regions [cue selection]`
  - `slice [cue regions]`: split every item at each edge.
  - `clear [cue regions]`
  - `copy [cue regions]` → `{:length l :rows [{:row n :items [...]}]}`, times relative to `s`.
  - `paste [cue clip at track]`: overwrites what is under it (Q-C2).
- `M`: ops `:split-region`, `:clear-region`, `:paste-region`, `:move-region`, `:duplicate-region`; `:split-clips`, `:duplicate-clips`, `:delete-clips` are deleted once nothing sends them. New item key `:muted?` (deactivate).
- `H`, `T/gesture.clj`, `T/canvas_input.clj`, `timeline/layout.clj`, `T/draw.clj`: a clip gets a title strip (moves it) and a body (click sets the insert marker, drag selects time across tracks) (Q-C1). ⌥-drag on the title copies. ⌘ bypasses snap, as on lanes (today ⇧ on clips).
- The take comp range becomes the same time selection on a take lane.
- Keys: ⌘X ⌘C ⌘V ⌘D ⌘E ⌘A, Delete, ← → (one grid step), ⇧← → (extend), 0 (deactivate), ⌘R (rename clip or track).
- `views/dialogs/timeline_cue_editor.clj`: ⌘S in the editor window; the canvas has focus on open; the key rule (Q-K1); Esc (Q-K2).

### P2: transport, grid, zoom, loop, tracks
- Space stop/start from the insert marker, ⇧Space continue, Home, ⌘⇧Space (insert marker to playhead).
- ⌘1/⌘2 narrower/wider grid, ⌘3 triplets, ⌘4 snap, ⌘5 fixed/adaptive; the grid drawn is the grid snapped to.
- + − zoom, Z/X zoom to selection and back, H/W fit, ⌥⇧F follow; follow resumes on play.
- ⌘L loop the selection, ⌘⇧L select the loop, drag in the ruler to draw one, arrows move a selected brace.
- Tracks: S solo (NEW session-only set, never saved, so a saved show can't open dark), ⌘T insert, ⌘G/⌘⇧G group, U fold, ⌥+/⌥− and drag for height (session view state), C arm.

### P3: the browser
- `T/browser.clj`, `css/timeline.clj`, `E` (move to the left), `subs/timeline.clj`: a category column and a result list; a search field; drag or Enter to add; drag to resize; ⌘⌥B show/hide, ⌘F search, arrows and Enter.
- Categories: Presets, Effects, ILDA files, Text, Grid (the perform grid's cues).
- A small preview of the selected item, drawn off air.

### P4: automation as Ableton has it (saved format)
- A track or folder effect carries `:automation` in **show beats**, as a clip effect carries it in clip beats (Q-A1). Curve items, `:curve-of` tracks and their ops are deleted.
- Lanes are view state under a track: A toggles Automation Mode (off at start, as Live); each lane has Device and Control choosers; + adds a lane, − hides, a fold button hides all; a header dot marks an automated track.
- A off: clips are edited, envelopes aren't. A on: the lane's background edits the envelope over the clips; clips move by their title strip.
- Every shown lane is editable at once, with no block to select first; an unautomated parameter shows a flat dashed line at its value.
- Region ops carry automation: moving, copying or deleting time on a track takes its envelope points with the clips (Q-A2). Moving to *another* track takes only the clips.
- Intensity and Morph: per Q-A3.
- Switches and choices get stepped lanes (Q-A4).
- One Re-Enable Automation button covers parameter and fader overrides.
- `docs/RECORDED_SHOWS.md` C-2 and C-4, `recorded-show.edn` and `timeline/param_recording.clj` change to match.

### P5: automation editing (the old plan's P5–P7)
Lane menu (Edit/Add Value, Simplify, Delete and Clear), lane copy/paste onto any parameter (P1's clipboard), ⌥-drag curved segments, Insert Shape, stretch and skew handles, grid-wide draw steps, holding B.

### P6: time commands
⌘⇧X/C/V/D/⌫ (cut, copy, paste, duplicate, delete **time**, all tracks, changing the show's length), ⌘I insert silence, ⌘J consolidate. These are region ops over every track plus length, loop and nudge.

### P7: clip Modulation envelopes
The old plan's P8 and §7.23, unchanged.

## 5. State placement

| Key | Lives in | Written by | Undo/dirty? |
|---|---|---|---|
| `[:ui <view> :time-selection]` `{:from :to :lanes [{:track :take}]}` **NEW**; replaces `:selected-ids`, `:range`, `:auto-selection` | UI | `H` handlers | no |
| insert marker (`:cursor-beat`, `H`) | UI | `H` | no |
| clipboard `:timeline-region` | `[:ui :clipboard]` + OS | `H` + `:clipboard/write` | no |
| item `:muted?` **NEW** | document | `M` op | yes |
| solo, track heights, lanes shown, Automation Mode, browser width and category, grid mode | UI, session | `H` | no |
| track effect `:automation`, `:automation-off` | document | `M` ops, recording pass | yes |

## 6. Events and effects

All document edits go through `:timeline/apply-op` (exists, `H:166`), dispatched from `T/canvas_input.clj` (`on-key` `:248`, `clip-menu-items` `:199`). NEW pure events: `:timeline/select-time` (from `T/gesture.clj` finish), `:timeline/copy-region` (returns `:clipboard/write`, exists), `:timeline/set-grid`, `:timeline/toggle-solo`, `:timeline/toggle-automation-mode`, `:timeline/show-lane`, `:timeline/browser-select`. No new effect keys; save from the editor window reuses the main window's save event.

The show lock refuses only tempo and TC-start ops (`events/show_lock.clj:81`); that stays.

## 7. Data examples and invariants

Two tracks, clips `[start end)`:

| Before | Command | After |
|---|---|---|
| T1: A `[0 8)` | ⌘E with selection T1 `[2 4)` | A `[0 2)`, A' `[2 4)`, A'' `[4 8)`; selection unchanged |
| T1: A `[0 8)` | ⌘E with insert marker at 3 | `[0 3)`, `[3 8)` |
| T1: A `[0 4)`; selection `[0 4)` | ⌘D, ⌘D | clips at `[0 4) [4 8) [8 12)`; selection `[8 12)` |
| T1: A `[0 4)`, B `[4 8)` | move A by +2 | A `[2 6)`, B `[6 8)` with its content in place (Q-C2) |
| T1 effect `:x-scale [[0 0.0] [8 1.0]]`, clip A `[2 4)` | move A to 10 on T1 | points under `[2 4)` are now under `[10 12)`; values just outside both ranges are unchanged |

P4's envelope:
```edn
{:id t1 :type :track :name "Look"
 :effects [{:id e1 :effect-id :set-hue :enabled? true :params {:hue 0.0}
            :automation {:hue [[0.0 0.0] [32.0 1.0]]}}]
 :items []}
```

Invariants: a slice changes no frame; `clear` then `paste` of the copy at the same place gives the same frames; a mark (`:press`) is never cut; no two items of one lane overlap after an editing gesture; take lanes keep their `:spans` covering their items.

## 8. Tests (NEW)

| Phase | Tests |
|---|---|
| P1 | `laser-show.timeline.region-test/slice-cuts-at-both-edges-test`, `/duplicate-advances-the-selection-test`, `/paste-overwrites-test`, `/slice-changes-no-frame-test`, `/region-walk-test` (seeded: the invariants of §7); `events.timeline-handlers-test/nudge-moves-one-grid-step-test`; `ui-test.timeline-editor-test/split-at-the-clicked-point-test`, `/copy-paste-clip-test`, `/save-from-the-editor-window-test`; `ui-test.keyboard-trigger-test/editor-shortcut-beats-a-learned-key-test` (changes `bound-key-works-in-the-timeline-window-test` if Q-K1 needs it) |
| P2 | `events.timeline-handlers-test/space-restarts-from-the-insert-marker-test`, `timeline.layout-test/grid-lines-follow-snap-test`, `ui-test.timeline-toolbar-test/loop-selection-test` |
| P3 | `subs.timeline-test/browser-search-test`, `ui-test.timeline-editor-test/browser-opens-with-its-key-and-drags-test` |
| P4 | pin first: `frame-service-test` renders the automated fixture (`test-resources/recorded-shows/`), then the converted show must give the same golden frames; `timeline.region-test/moving-time-carries-automation-test`; `ui-test.timeline-automation-test/automation-mode-edits-without-selecting-test`; `param-curves-show` scorecard before and after; `RECORD_FUZZ_SEEDS=200`, `TAKES_FUZZ_SEEDS=200` |
| P5–P7 | the old plan's §8 P5–P8, retargeted at lanes |

Each phase that changes frames or drawing takes a contact sheet or gallery shot before and after.

## 9. Questions for the owner

**Q-C1. Clicking inside a clip.** In Ableton only the clip's title bar moves it; dragging its body selects time. Blocks: P1.
- ★ a. As Ableton. Tracks get a bit taller to fit the title strip.
- b. Keep dragging anywhere to move; hold a key to select time. Smaller change, but split-a-section takes an extra key every time.

**Q-C2. Dropping a clip on another.** Today both play (layered). Blocks: P1.
- ★ a. As Ableton: the new one replaces what it covers. Layer by using a second track. Recording overdub still layers.
- b. Keep layering. Split, paste and duplicate can then leave hidden doubled clips.

**Q-K1. A key that is both an editor shortcut and one you learned to fire a cue** (0, Z, S, U…). Only matters while the editor window has focus. Blocks: P1.
- ★ a. The editor shortcut wins, except while recording, when your learned key wins. Other learned keys fire as today.
- b. A "keys play triggers" switch, like Ableton's computer MIDI keyboard. Explicit, one more thing to remember.
- c. Learned keys always win. Some shortcuts silently don't work.

**Q-K2. Esc in the editor window.** In the main window it is E-STOP; in the editor it only cancels and deselects. Blocks: P1.
- ★ a. Esc cancels or deselects; with nothing to cancel, it E-STOPs.
- b. Always E-STOP as well. Safest, but deselecting goes dark mid-show.
- c. Leave it.

**Q-A1. How track automation is saved.** Blocks: P4.
- ★ a. Ableton's way: one envelope per parameter across the whole track, on lanes under it. Curve tracks and curve blocks go away.
- b. Keep curve blocks and only draw them as lanes. Cheaper, but they still don't move with clips or behave like Ableton.

**Q-A2. Moving a clip that has track automation under it.** Blocks: P4.
- ★ a. The automation moves with it (Ableton's default). A lock switch can come later.
- b. It stays put.

**Q-A3. Recorded Intensity and Morph fader moves.** Today they are blocks in take lanes and can't be edited point by point. Blocks: P4.
- ★ a. They record into a "Master" lane you can edit, as Ableton does. You lose swapping fader moves between takes.
- b. Keep them as take blocks, and make their points editable. Keeps take comping; one kind of automation stays different.

**Q-A4. What else can be automated.** Blocks: P4.
- ★ a. Add effect on/off and choice settings. Preset (shape) settings come later, after a speed check. Tempo and safety zones stay out.
- b. Add preset settings now too. More like Ableton; touches the frame cache.
- c. Nothing new.

**Q-S1. Extras you didn't name.** Blocks: P6.
- ★ a. Do the time commands and consolidate; leave out locators, fades and warping.
- b. Add locators (named markers to jump to) too.
- c. Stop after P5.

**Please check in real Ableton** (the manual doesn't say; the plan assumes these): paste lands at the insert marker; ⌘D puts the copy right after and selects it; dropping a clip on another overwrites it; an envelope doesn't follow a clip moved to another track.

Reply all ★, or name the ids you'd change.

## 10. Out of scope, alternatives, lanes

- **Out:** Session view, audio warping and fades, latch recording (no controller drives an effect setting), tempo automation, zone or routing automation (safety stage).
- **Refactor, not replace** (rule 12): the pure region ops are added beside `M`, and each old op is deleted when its last sender goes.
- **Alternative:** remap keys only. Rejected: split, copy and paste behave differently because of the selection model, not the key.

| Lane | Branch | Owns | Merges after |
|---|---|---|---|
| P1 | `ableton-timeline/p1` | `timeline/region.clj`, `M`, `H`, `T/gesture`, `T/canvas_input`, `T/draw`, `timeline/layout`, `state/clipboard`, the dialog's keys | the three branches in Start here |
| P2 | `ableton-timeline/p2` | `T/toolbar`, `T/header`, ruler and transport handlers | P1 |
| P3 | `ableton-timeline/p3` | `T/browser`, `T/drop`, browser CSS and subs | P1 (runs beside P2; both touch `E`, P2 first) |
| P4 | `ableton-timeline/p4` | automation model, lanes, `replay`, `show_time`, `frame_service`, recording, `docs/RECORDED_SHOWS.md` | P2, P3 |
| P5, P6, P7 | one each, in order | | P4 |
