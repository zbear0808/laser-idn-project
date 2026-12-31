# Keep what's playing as one cue

**Status:** Proposed (2026-12-30)   **Last verified against:** 475e97221
**Depends on:** none   **Supersedes:** none   **Related findings:** 2026-12-30-beyond-tutorials A22, B7, E18; 2026-12-15-beyond-gaps §2 ("Capture cues", there called covered)

## Start here

Right-click an empty grid cell and choose **Save What's Playing Here**. The cell gets one cue with a group for each cue that was playing, and each group goes where its cue went. That is 3 inputs with the scroll down to the empty row, as in BEYOND, however many cues play.

Three phases, each shipping alone:

| Phase | What it adds | Inputs, two cues | Three cues and an effect cell |
|---|---|---|---|
| today | | 8 to 10, targets not kept | about 23 |
| P1 | the menu item: cues, with their targets | 3 | 3, without the effect |
| P2 | each part keeps its own speed and its place in its move | 3 | 3, without the effect |
| P3 | a second menu item that keeps the effect cells that are on | 3 | 3, whole |

Tier 2: P2 saves two new keys on a group, and P1 adds an event to the show lock's list. The data is in [`01-contract.md`](01-contract.md). Nothing touches the safety stage. All of this was read, not run. Paths are under `src/laser_show/` unless they say otherwise. **Next is** the owner's answers (§11), then P1.

## 1. Current behaviour

- **The shortest way today, two cues that are both playing.** A press also selects its cell (`events/handlers/grid.clj`, `trigger-key`), so the last cue pressed copies with Ctrl+C (1). Scroll to the empty row (1), click it (1), Ctrl+V (1). Right-click the other cue, **Copy Cue** (2). Alt-click the new cell (1), press **Paste** over the list (1). That is 8, or 10 when the first cue's row scrolls away. Each further cue is 3 or more.
- **Why it isn't the same look.** Pasting into the editor takes only a cue's items (`state/clipboard.clj:194`). What the cue itself holds is left behind: its target, speed, steps and Reroute.
- **What an item without a target does.** It takes its group's, then the cue's, the column's, the show's, then All (`routing/targets.clj:81`, `:108`).
- **What plays** is `[:playback :active-cues]`, `{key intent}`; `subs/playing-cues` (`subs.clj:289`) lists the grid cues in it, and gives none while Stop or BLACKOUT holds them.
- **A group already carries a target and effects, and nothing else.** The render resolves the first and runs the second (`services/frame_service.clj:298`, `:319`), and the editor shows the target (`views/dialogs/cue_chain_editor.clj:176`).
- **One clock a cue.** Each playing cue counts its own beats from its press, at its own speed (`animation/show_time.clj:187`, `:254`). A press lines up with the beat, not the bar (`animation/cue_timing.clj:274`).

**Where the reports are off**

- **A22 and B7 count too many.** Both open the second cue to copy its items. A whole copied cue pastes into the editor's list, as E18 says. So V5's "10 to 15" is 8 to 10 when both cues go everywhere, as all 32 stock cues do, and about 4 more when both have targets to set again.
- **"Losing each cue's target" is too kind.** The first cue is pasted whole, so its target stays on the new cue, and the pasted ones then follow *it*. A cue on Right added to one on Left comes out on Left.
- **It isn't only targets.** Speed, steps and a Reroute are lost too, and so is timing. Of the 32 stock cues 24 move, and every one of those has a cycle longer than a beat, 2 to 32 beats (counted in `resources/default-show/content.edn`). Two pressed a few beats apart move differently once they start together.
- **beyond-gaps §2 is half right.** A cue with several items can hold the look, but only when the parts agree on speed, steps and Reroute.

**BEYOND** (`YIvID9vxM2M 0:14` to `1:35`, 2020; `_u86OuNApnQ 0:25`, 2016): Capture takes everything going out, then a drag puts it on a cell. It says it keeps output, timing, effects and destinations. An option makes the capture point at the original cues instead of copying them (Q4).

## 2. Root cause

No command reads what is playing. The hand-made way moves items, while where they go and how fast lives on the cue around them.

## 3. Reuse / extend

| Existing thing (file:line) | How it's reused |
|---|---|
| `recording/voice-entry` (`timeline/recording.clj:122`), `voice-clip` (`timeline/recording_takes.clj:35`) | The precedent: a recorded vibe press is already a group of the cue's items at its resolved target. Same rule here |
| `targets/cue-fallback` (`routing/targets.clj:81`) | A part's target, worked out as the render does |
| `chains/create-group`, `fresh-ids` (`animation/chains.clj:137`, `:155`) | Each part, with ids of its own |
| `cue-chains/label`, `grid-content` (`animation/cue_chains.clj:61`, `:46`) | The groups' names and the new cue's |
| `grid/put` (`state/grid.clj`), `put-cue` (`events/handlers/grid.clj:106`) | An empty cell that a key is bound to keeps its id, so the key plays the new look |
| `subs/playing-cues` (`subs.clj:289`) | Whether the menu item is on |
| `:show-clock/read` (`events/core.clj:325`) | P2: how a pure handler asks where the cues are |
| `faders/holds-master?` (`vibes/faders.clj:101`) | P3: the Master stays out |

## 4. Changes per namespace

### P1. The menu item

- `laser-show.routing.one-look` (NEW, pure). Justified: it needs `routing.targets`, which `animation/` doesn't use, and the handler shouldn't hold the rules. `one-look [parts]`, each part `{:cue :target}` in grid order with `:target` resolved, gives `{:cue …}` or `{:refused text}`:
  - one group per part, named by the cue's label, with the cue's items and its target. All is written as `:all`, so the new cell's column can't move it;
  - speed and Reroutes act on a whole cue. They're carried to the new cue when every part has the same, none counting as a value; else it refuses;
  - steps move only what has no target of its own. So **one** stepping cue keeps its steps: they go on the new cue, its group gets no target, and every other group has one. Two cues with different steps: it refuses;
  - trigger mode and vibe group aren't carried: they say how a cell is used, not what it draws;
  - the new cue's name is the first two labels, then how many more: "Box + X +1".
- `laser-show.events.handlers.grid` (existing): `:grid/save-playing {:col :row}` NEW. It takes the active grid cues while the transport plays, in reading order, puts the look in the cell, selects it, and says so: "Saved Box + X in A5." It adds what isn't in it: effect cells that are on, and shows that are playing. It changes nothing when nothing plays or the cell has a cue. A refusal is a notice and no edit.
- `laser-show.subs` (existing): `cues-playing?` NEW, a boolean, so a press redraws the empty cells only when the first cue starts or the last one stops.
- `laser-show.views.components.grid-cell` (existing, the empty cell's menu at `:357`): **Save What's Playing Here** after **Create Cue**, id `save-playing-menu-item`, off when nothing plays.
- `events/show_lock.clj:16` and `events/handlers/history.clj:205` (existing): the event is refused under SHOW LOCK, and Undo calls it "Save What's Playing".
- `README.md`, the Grid part of the tour: one sentence.

### P2. Each part on its own clock

- A group may have `:speed` (0.25 to 4) and `:beat-offset` (how many beats into its move it starts). Both are missing when they would change nothing.
- `services/frame_service.clj`, the group branch (`:319`): the group's **items** get a clock of `offset + speed × the cue's`, in beats and in seconds, and the glide to the beat isn't scaled. The group's own effects stay on the cue's clock (P3 needs that). `:window-beats` isn't touched, so a look inside a show's clip keeps its window. `part-clock [timing-ctx group]` NEW, beside it.
- `events/core.clj:325`: a request with `:cues? true` gets `{:cues {key {:beats :speed}}}`: each run's beats with its glide finished, and `show-time/cue-speed` (`:228`) now.
- `events/handlers/grid.clj`: `:grid/save-playing` asks the clock, and `:grid/playing-read` NEW does what P1's handler did, with the positions.
- `routing/one_look.clj`: each part starts where it was when the newest one joined (§7), so nobody has to wait for the parts to come round. Different speeds no longer refuse; a speed on a knob, when the others differ, is kept as the number it is at now. A stepping cue's offset goes into its steps' own `:offset`, when they count beats from the cue's start. A stepping cue at another speed than the rest still refuses.
- `views/dialogs/cue_chain_editor.clj:167`, GROUP PROPERTIES: **Speed** and **Starts … beats in**, so nothing saved is hidden. `:cue-chain/set-group-clock` NEW, refused under SHOW LOCK as `:cue-chain/set-speed` is.

### P3. The effect cells

- A second menu item, **Save It With the Effects That Are On**, id `save-playing-with-effects-menu-item`, there only while an effect cell other than the Master is on. `:grid/save-playing` gets `:effects? true`.
- Point effects go on every group, in reading order, so each part goes through them alone, as each cue does now. A Reroute cell goes on the new cue's `:reroutes`, after its own.
- A cell that holds a Master stays out: it goes on dimming the new look from its own cell.
- The notice ends: "Turn Blue off before you play it, or it counts twice."
- **Two small differences.** A wave in an effect cell runs with the show; in the look it starts with the look. And point effects run before a Reroute instead of after, which shows only where a Reroute lays two pictures on one place and an effect reads the whole picture.

## 5. State placement

| Key / path | Lives in | Written by | Undo/dirty? |
|---|---|---|---|
| `[:chains :cue-chains id]`, `[:grid :cues slot]` (existing) | document | `:grid/save-playing`; from P2 `:grid/playing-read` | yes, one step |
| `[:grid :selected-cell]` (existing) | UI | the same | no |
| `:speed`, `:beat-offset` on a group (NEW, P2) | document | `:grid/playing-read`, `:cue-chain/set-group-clock` | yes |
| what plays, and where | `[:playback :active-cues]`, `show-time/!runtime` | only read | no |

New, Open and Undo need nothing more: no new runtime state.

## 6. Events and effects

| Event / effect | Exists? | Dispatched from | Pure? |
|---|---|---|---|
| `:grid/save-playing` | NEW, P1 | the empty cell's menu, `views/components/grid_cell.clj:357` | yes |
| `:grid/playing-read` | NEW, P2 | `:show-clock/read`'s `:on-read` | yes |
| `:cue-chain/set-group-clock` | NEW, P2 | `cue_chain_editor.clj:167` | yes |
| `:show-clock/read` | exists, `events/core.clj:834` | `:grid/save-playing`, P2 | effect |

**The dark buttons.** Saving starts nothing and stops nothing. Under E-STOP, BLACKOUT or Stop nothing plays, so the item is off. SHOW LOCK refuses it. The new cue is an ordinary cue: all three act on it as on any other, and a part that goes to the audience keeps the whole look out of vibes that don't allow it, since `targets/cue-refs` (`routing/targets.clj:233`) looks inside groups.

**Light.** P1 and P2 draw what the cues drew. P3, with the effect cells left on, applies them twice; the brightness of a point still stops at full, and the look still ends in the safety stage.

## 7. Data examples and invariants

The EDN is in [`01-contract.md`](01-contract.md).

| Playing | Saved |
|---|---|
| Box, no target; X, no target | two groups, both `:all` |
| Box in a column set to Left; X with target Right | groups at `:auto/left` and `:auto/right` |
| Box stepping Left, Right; X on Center | steps on the cue; Box's group without a target, X's at `:auto/center` |
| Box at speed 2, X at 2 | `:speed 2.0` on the cue |
| Box at 2, X at 1 | P1 refuses: "Box and X play at different speeds, so they can't be saved as one yet." P2: `:speed 2.0` on Box's group |
| two different sets of steps | refused: "Box and X both step between places. One cue can hold one set of steps." |

**P2's places.** With `b` a part's beats and `s` its speed, `e` is the smallest `b ÷ s` (how long the newest part has played), and each part starts at `b − s × e`.

| Beats now, speed | Starts |
|---|---|
| Box 14, 1; X 10, 1 | Box 4 beats in, X 0 |
| Box 14, 2; X 3, 1 | Box 8 beats in, X 0 |
| both 6, 1 | neither has an offset |

Invariants:
- With no effect cell on, at the same beat, each laser gets the same lit points from the saved cue as from the cues it was made from. The order and the dark joins between them may differ. An effect cell left on acts on the look's parts together where they share a target, so one that reads the whole picture (a colour spread along the shape) can look different; P3 avoids that by acting on each part.
- Every item in the look is an item that was playing, once, switched off ones included.
- No id is shared with the source, or between two parts.
- The source cells, and what plays, don't change.
- P2: from the new cue's press on, the parts keep the distance they had.

## 8. Tests

**P1**
- **NEW** `laser-show.routing.one-look-test/one-look-test` (pure): §7's first table, and the ids.
- **NEW** `laser-show.services.frame-service-test/a-saved-look-draws-what-played-test`: two lasers; pairs with targets, column targets, halves and steps, at a few beats. Lit points for each laser from `compose/projector-frame` (before the fit guard, which may thin a picture), as counted sets, against the sources'.
- **NEW** `laser-show.events.grid-handlers-test/save-playing-test`: the column's target is read, a show that plays is left out and named, a stopped transport and a filled cell change nothing, one Undo empties the cell.
- `laser-show.events.show-lock-test/locked-blocks-structure-edits-test`: a row in `structure-edits`.
- **NEW** `laser-show.ui-test.grid-test/save-whats-playing-test`, the one UI test: the item is off, two clicks turn it on, it fills the cell, and the cell plays.

**P2**
- `one-look-test`: §7's second table, a knob, a stepping cue's offset.
- `a-saved-look-draws-what-played-test`: parts pressed 3 beats apart, and at speeds 1 and 2, with the show clock stepped by hand.
- `laser-show.services.open-sweep-test`: both keys go in its fixture, so NaN, Inf and text are tried. Read them with `cue-timing/finite-in`.
- `laser-show.services.frame-service-test/replay-show-frames-golden-test` stays as it is: a group without the keys draws as before.

**P3**
- `a-saved-look-draws-what-played-test`: a still colour cell and a Reroute cell on for the sources, off for the look.
- `save-playing-test`: the Master is left out.

**Frames:** a contact sheet of two pairs, playing and saved, before and after P2 and P3. **Speed:** P2 adds a look at two keys per group per tick; the scorecard before and after, else *unverified*.

**The walk:** card **V5**. Its second try should drop from 8 to 10 inputs to 3 for the save. Walk it after P2: before that, two moving cues can look different when Jo compares them. V5 has no effect cell, so P3 needs a line added to it, "with a colour on".

## 9. Out of scope / alternatives considered

- **Refactor, not replace:** nothing goes away; copy and paste stay.
- **Keeping only item targets, with no groups.** Flatter, but the parts lose their names, and P2 and P3 have nowhere to put a speed or an effect.
- **Steps on a group.** It would let two stepping cues be saved. Every reader of a cue's steps would change, the audience rule among them, for a rare case.
- **Saving a show that's playing.** A grid cell holds no timeline; it lives in the Shows tab.
- **Stepping through saved looks on the beat** (E19), and **a change to one look reaching every copy** (D2): their own plans.
- **Neighbours.** How the new cell is triggered: `2026-12-30-play-the-grid`. Its **While held** and one-look modes leave at most one cue playing under a mouse, so there is no pair to save until they're off; this plan adds no shortcut and nothing to the Grid tab's header. That plan puts One look and Back left of **Browser** and takes bare letters, digits and comma on the tab; if Q1 is B, **Save Look** goes left of those two, with no key. Saving neither reads nor writes its memory of the last look (`[:playback :replaced]`). What the on-screen sliders do to the picture isn't saved; it stays on the sliders and acts on the new look too: `2026-12-30-live-sliders`.
- **`timeline-panel/integration`** (712490bb1) touches `README.md`, `events/core.clj`, `open_sweep_test.clj` and `show_lock_test.clj` in a few lines each, and none of the other files here. Build on it once it lands.

## 10. Lanes

One lane. P2 and P3 meet in `one_look.clj` and the group branch of the render; do them in turn.

## 11. Questions for the owner

- **Q1. Where do you save from?**
  - ★ **A.** Right-click the empty cell you want it in. You choose the place, and it's where **Paste Cue** already is.
  - **B.** A **Save Look** button over the grid, which takes the first free cell. 1 input, but then you look for where it went, and the button is there all the time.
  - *Blocks P1.*
- **Q2. An effect cell is on, say Blue. Is it part of the look?**
  - ★ **A.** You choose: a second menu item, there only when an effect is on. Same number of clicks.
  - **B.** Always, as BEYOND does. One item, but Blue counts twice if it's still on when you play the look.
  - **C.** Never. You press Blue yourself. P3 isn't built.
  - *Blocks P3.*
- **Q3. You started one cue 3 beats after the other. When you play the look, what happens?**
  - ★ **A.** They keep that distance, so it looks as it did when you saved it. A one-time entrance of the older cue may be over already.
  - **B.** Both start from their beginning, together. Entrances always show, but two moving cues can cross at other moments than you saw. P2 is then only the speeds.
  - *Blocks P2.*
- **Q4. You edit one of the cues later. Does the saved look change?**
  - ★ **A.** No, it's a copy. What you saved stays as you saved it, even if you clear the first cue.
  - **B.** Yes, it points at the cues. One edit fixes every look, but clearing or changing a cue spoils looks you may not think of, and it's a much bigger build. BEYOND offers both.
  - *Blocks P1.*

Reply all ★, or name the ids you'd change.
