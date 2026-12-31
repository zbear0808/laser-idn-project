# Change what's playing by hand, on screen

**Status:** Proposed (2026-12-30)   **Last verified against:** 475e97221, and `timeline-panel/integration` at 712490bb1
**Depends on:** none   **Supersedes:** none   **Related findings:** 2026-12-30-beyond-tutorials A3, A4, B14, C16; 2026-12-03-ux-review TA-10 and its §5 item 4 (`09-task-analysis-ia.md:158-163,240-241`), IN-15 (`06-input-mapping.md:201`)

Paths are under `src/laser_show/` unless they start with `test/`, `plans/` or `resources/`. **NEW** marks what doesn't exist. Everything was read, nothing run. The data contract is [`01-contract.md`](01-contract.md).

## Start here

Nothing is built. **Next is** the owner's answers in §10, then P1.

**The gap is real.** While cues play, nothing on screen dims, shrinks or moves all of them except an effect's editor window. Perform's Intensity and Morph look like sliders and only display a value.

**The plan:** a row of sliders under the grid. A drag goes where a MIDI fader's value goes already, so it is live on the next tick and never in the saved show or undo.

| Phase | What the operator gets | Inputs before → after |
|---|---|---|
| **P1** | **Brightness** under the Grid and Effects tabs; Perform's Intensity and Morph can be dragged | dim everything: 3 the first time → 1 |
| **P2** | **Size**, **Left–right** and **Up–down** in the same row, and **Back to normal** | size: 5 → 1. Card V1: 9 the first time → 4; second try 4 → 3 |
| **P3** | Those three can be learned on a real fader or knob | C16: 5, then 1 in an editor window → 3 to learn, then a real fader |
| **P4** | The row can act on one playing cue instead of all | B14: 3 to 5, changing the saved cue → 2, saved cue untouched |

**Tier 2**, for one reason: P3 saves new values in `[:config :input :macro-map]`. P1, P2 and P4 save nothing. No phase edits a safety-stage file.

## 1. Current behaviour

**Two faders, by the owner's choice.** Vibe mode has "at most 5 buttons and 2 sliders while performing" (R1) and fader 1 = Intensity, fader 2 = whatever the vibe wires (V5 A, 2026-11-18; `git show 6bedf257c^:plans/2026-11-18-vibe-mode/00-overview.md`).

**A fader's path:**
1. A CC goes to the input store, not to app state (`input/mapper.clj:26-36`, `input/store.clj:41-46`).
2. Each tick `faders/tick-inputs` (`vibes/faders.clj:33`) looks up the control learned for each slot in the macro map and puts its value at `[:macro slot]` (`services/show_clock.clj:259-261`).
3. The Master, an ordinary effect cell, reads that through its Fader modulator (`vibes/faders.clj:54`; `animation/modulator_evaluators.clj:216`). Masters run last (`vibes/faders.clj:119`, `services/frame_service.clj:53-62`).
4. The tick publishes `:faders` (`show_clock.clj:302`), and the meters draw them (`views/components/slider_meters.clj:27`).

**The meter takes no drag.** It is a `:progress-bar` in a mouse-transparent box (`slider_meters.clj:86-96`). Only its right-click menu works: learn, clear, add a Master or a Morph.

**A slot never outlives its control.** Commit `0faa18cac` made Clear, a learn on another control, New and Open put the Master back to full. A stored copy had left shows dark with nothing on screen to raise them. `show_clock_test/new-and-open-give-a-full-master-test`, `cleared-fader-leaves-the-master-full-test` and `relearned-fader-holds-its-default-until-it-moves-test` hold this.

**The shortest ways today:**

| Job | Inputs | How |
|---|---|---|
| Dim everything | 3, then 1 each | Effects tab, Alt-click Master (its one effect is selected on opening, `events/handlers/effects.clj:134-147`), drag **Until moved** |
| Shrink everything | 5, then 1 each | Effects tab, double-click an empty cell, **Scale**, drag, tick **Active** (a new cell is off, `state/grid.clj:16`) |
| Both, down and back (V1) | 9, then 4 | the 5 above, Alt-click Master, drag; back: drag, click the Scale cell off. Then a click and a drag each way |
| Resize one of two looks | 3 to 5 | Alt-click the cue, click the item if it has several, **Scale**, drag, Close if you want |

**What the reports got wrong:**
- **V1's second try is already about BEYOND's count** (4 against 4), by switching the Scale cell on and off. What we lose is the first try, finding the way, and leaving the cue grid to do it. Expect the walk to improve most there.
- **Size and brightness can't both stay one drag away.** There is one effect editor window and it follows the cell opened, so A3's "later drags are 1 each" holds for one of them at a time.
- **B14 is 3 for a cue with one item**, not 5: its item is selected on opening (`events/handlers/cue_chain.clj:39-53`), and the window can stay open. One undo puts it back.
- A3 is right that **Until moved** stops working once a real fader has moved.

**BEYOND, where it matters here.** In a stock install its panel beside the grid has size, a position pad, rotation, colour, brightness, visible points, hue, saturation, speed and scan rate, with one Reset (`yl3eorIEP0E 0:40`). Size rests at its top. It can act on everything or on the selected cue (`4I-hWbi7E5E 9:02`). Its BLACKOUT can also reset the sliders, and its stop-all doesn't (`kZt2XH8oW8E 11:15-12:26`). Ours shouldn't: here BLACKOUT holds the look and the next start brings it back.

## 2. Root cause

- A slot's value can come only from a learned control, so a laptop alone has no fader.
- Size and position exist only as effects the operator builds, and there is no level for them outside a chain.

## 3. Reuse / extend

| Existing thing | How it's reused |
|---|---|
| The input store and `faders/tick-inputs` | A drag writes the store. `tick-inputs` finds an on-screen level where no learned control has one |
| `slider_meters.clj` | The meter becomes a slider; its menu, ids and "not wired" stay. The new row is made of the same component |
| `effects/made-each-tick` (`animation/effects.clj:371`), used by `dimmer` (`frame_service.clj:421`) | The pattern for an effect made from a level each tick |
| Effects `:scale`, `:translate`, `:clip` (`animation/effects/shape.clj:68,91,563`) | Size and position; Clip cuts what leaves the picture area |
| `clock-view/ext-clock-redraw` | Thumbs follow the tick, not app state |
| `:input/start-learn` with `:capture :continuous` (`events/handlers/input.clj:339,425-440`) | P3's learn, unchanged |
| `gesture/slider` (`views/components/gesture.clj`) | **Not used:** it makes each drag an undo step. Only its guard against its own `setValue` is copied in idea |

## 4. Changes per namespace

### P1: brightness
- `laser-show.vibes.faders`: `tick-inputs` and `fader-values` take the document id too. NEW `hand-keys [bindings document-id slot]`: the store keys a drag writes (contract §2). NEW `rest-level [state vibe-id slot]`: the `:default` of the first Fader following the slot, else 1.0 for Intensity and 0.0 for Morph; it places the thumb of a fader nobody has moved.
- `laser-show.services.show-clock` (`:259`), `services.offline-render/input-values` (`:29`), `services.frame-service/render-context` (`:120`): pass the document id.
- `laser-show.input.store`: NEW `remove-continuous-value!`, for a level put back to rest.
- `laser-show.views.components.slider-meters`: the bar becomes a `:slider` on 0..1.
  - A press, drag or track click by the user writes the store on the FX thread. The painter's own `setValue` writes nothing.
  - The listener reads the bindings and document id from the node's `:user-data` when the input comes (`docs/STALE_CLOSURES.md`).
  - The painter leaves the thumb alone while it is pressed, and until a tick made after the last write, so it never jumps back.
  - Double-click puts that slider back to rest. It never takes focus, so Space and learned keys still work.
- `laser-show.views.components.live-row` (NEW): `live-row [_]`, the row. Its own namespace because two grid tabs share it and it isn't part of vibe mode.
- `laser-show.views.components.grid-tab/generic-grid-tab` (`:188`): NEW prop `:footer`, under the cells. The Grid and Effects tabs pass the row.
- `laser-show.services.offline-render`: NEW `export-input-values [state]`: learned Intensity and Morph as today, no on-screen level. The two export effects use it (`events/core.clj:649,662`), so a slider left at 30 % never gets into a client's file.

### P2: size and position
- `laser-show.vibes.faders`: NEW `hand-slots` `[:size :x :y]`, apart from `slots`, so vibes, Learn all and recording still see two faders. NEW `hand-effects [levels]`: the effects of contract §3, nil at rest. `slot-names` gains the three names.
- `laser-show.services.frame-service/global-effects` (`:53`): takes the hand effects and puts them after the effects grid's and before the Masters. Both callers pass them (`render-context-with-inputs` `:101`, `lit-show-grid` `:88`), so a show playing its own look shrinks too.
- `live-row`: three sliders and **Back to normal**. Left–right and Up–down catch at their middle.
- `laser-show.views.status-bar` (`:238`): NEW `hand-status`, "By hand: size 50 %, brightness 30 %", on every tab while a level is off rest. A click puts all back. Without it, someone on Perform or Shows can't see why the picture is small.

### P3: learn them
- `live-row`: each slider's right-click menu has **Learn Fader…** and **Clear Fader** (`trigger_bank/learn-menu-items`).
- `events/handlers/input.clj:353` `action-name`: names the three. `status/band.clj:24` and `views/tabs/perform.clj:117` read `slot-names` and need no change.
- `state/domains.clj:257`: the doc of `:macro-map`.

### P4: one cue
- `live-row`: chips before the sliders, **All** and each playing grid cue in reading order; six at most, the rest under **…**.
- `laser-show.events.handlers.ui`: NEW `:ui/set-live-scope {:run id-or-nil}`.
- `laser-show.subs`: NEW `live-scope`: the chosen run while it plays, else All.
- `laser-show.services.frame-service/cue-render` (`:426`): that run's levels. Size and position go before the effects grid, brightness after it, as `dimmer` does.

## 5. State placement

| Key / path | Lives in | Written by | Undo/dirty? |
|---|---|---|---|
| `[:screen document-id slot]` NEW | input store (runtime atom) | the slider, FX thread | no |
| the learned control's own store key | input store | the input mapper, and the slider | no |
| `[:screen slot run-id]` NEW, P4 | input store | the slider; a write drops runs that have ended | no |
| `[:config :input :macro-map]` values `:size :x :y`, P3 | document, saved | `:input/learn-captured`, `:vibe/clear-control` | yes, as today |
| `[:ui :live-scope]` NEW, P4 | UI state, read by `subs/live-scope` | `:ui/set-live-scope` | no |

- **New and Open:** a new document id, so the on-screen levels rest. A learned control keeps its last value, as it does now.
- **Undo:** never touches a level. Undoing a learn brings back the last on-screen level.
- **Restart:** all at rest.

## 6. Events and effects

| Event / effect | Exists? | Dispatched from | Pure? |
|---|---|---|---|
| a drag | no event: "faders never go through the event agent" (AGENTS.md § State) | the slider | – |
| `:input/start-learn`, `:input/cancel-learn`, `:vibe/clear-control` | yes (`events/handlers/vibes.clj:162`) | the row's menus | yes |
| `:ui/set-live-scope` | NEW, P4 | the chips | yes |

No new effect key.

## 7. Behaviour

**One value, two hands.** With a control learned, a drag writes that control's key, so whichever moved last wins, in both directions. A physical fader can't follow the screen, so its next touch jumps to where it stands (LS-3).

**Stopping light.** The sliders add no light above what the looks make: Brightness stops at 100 %, Size at 100 %.
- **E-STOP and BLACKOUT:** dark whatever the sliders say. A slider moved in the dark counts from the next start. BLACKOUT doesn't reset them.
- **SHOW LOCK:** refuses no drag, as it refuses no fader. It refuses **Clear Fader** and a learn that takes another's control, as now.
- **Size** packs the same light into a smaller picture, so each spot is brighter. That is why it stops at 10 % and never reaches a single point. The Scale effect already goes to 0.
- **Position** can put a beam where the look didn't. The safety zone still runs last and cuts it. The Translate effect can do this already.
- **Test patterns** ignore all of them.

**At the edge.** Points past the edge are clamped onto it (`frame_service.clj:241`), so a big picture pushed aside would pile up as a bright line there. Clip goes after the move, so what leaves goes dark.

**Shows.** A playing show's Intensity curve and the slider combine as with a real fader: the lower wins, and a drag hands the curve back until **Back to show** (`animation/show_time.clj:468`). Recording Fader 1 records on-screen drags. It doesn't record size or position.

**Cost.** At rest no effect is added. Off rest, one or two more passes for each distinct picture on the 60 Hz clock thread: *unverified*. P2 adds an allocation scorecard row and quotes it before and after.

## 8. Tests

Existing vars get a row first.

| Phase | Test | Layer | What breaks it |
|---|---|---|---|
| P1 | `vibes.faders-test/tick-inputs-share-one-lookup-test`: contract §2's table | pure | the wrong source wins |
| P1 | `services.show-clock-test/new-and-open-give-a-full-master-test`: dragged to 0, then New | clock | a level outlives its show |
| P1 | `ui-test.perform-test/meters-follow-the-store-and-say-not-wired-test`: a drag, then a CC, then a drag; its `progress` and `pc-bar-fills-meter?` helpers read the slider | TestFX | the painter fights the hand; the drag misses the learned key |
| P1 | `ui-test.perform-learn-test/learn-a-fader-binds-a-slot-test`: a drag while learning binds nothing | TestFX | a drag goes through the router |
| P1 | `services.offline-render-test/input-values-are-the-callers-test`: an export has no on-screen level | service | a dimmed client file |
| P2 | `vibes.faders-test/hand-effects-test` NEW: contract §3's table, NaN included | pure | a wrong range; a bad learned value |
| P2 | `services.frame-service-test/a-master-cell-runs-last-test`: order, on the live grid and under a show's look | service | size misses shows, or runs after the Master |
| P2 | `services.frame-service-test/a-picture-moved-off-the-edge-goes-dark-test` NEW | service | Clip left out: a lit line at the edge |
| P2 | `ui-test.grid-test/live-row-shrinks-and-dims-what-plays-test` NEW: size, brightness, **Back to normal**, with a cue playing | TestFX | the row isn't connected |
| P3 | `state.persistent-test/a-filled-show-round-trips-test`: a `:size` entry in its `macros` | round trip | the learned slot is lost |
| P3 | `events.handlers.input-test`, the fader rows at `:598-618`: `:size` | handler | a learn takes two slots |
| P4 | `services.frame-service-test/a-cue-s-own-level-leaves-the-others-test` NEW; a new run starts at rest | service | the level leaks to other cues |

Each phase looks at a frame contact sheet before and after with the sliders at rest: they must match. `replay-show-frames-golden-test` stays unchanged. P1 and P2 update the README's faders table, Effects section and `docs/images`.

**The walk:** card **V1** (`.agents/skills/ui-walk/jobs/beyond/V1.md`), after P2. Second try: **4 or fewer** (3 with **Back to normal**), and the first try finds the sliders without opening an editor. B14 has no card; write one before P4 if P4 is approved.

## 9. Out of scope / alternatives considered

- **A4, bringing an effect in gradually: still can't be done here.** Every lit effect cell joins one flat chain (`frame_service.clj:53-62`), and Clip or Reveal changes the number of points, so "half of this effect" has no meaning for some. It needs its own plan. What works now: a number inside an effect can follow a fader. `2026-12-30-beat-motion` Q1 (proposed) would start such a fader from gentler ends, which helps there. These sliders have their own ranges (contract §3), so neither plan waits for the other. See LS-6.
- **Differences between lasers:** `2026-12-15-space-time-modulation` S5.
- **Saving a level into a cue:** `2026-12-30-keep-whats-playing`. A level is the operator's hand, not part of the look.
- **Colour and speed:** the Effects tab recolours everything in 2 clicks, and the toolbar's BPM sets the speed. See LS-1.
- **A Size cell made for you in the effects grid, wired to a new fader:** rejected. It uses a cell, can be deleted or switched off, and old shows wouldn't have it.
- **On-screen levels in app state:** rejected. Each drag step would go through the event queue and re-render the UI.
- **A time stamp on each store value to decide who moved last:** rejected. Writing the learned control's key gives the same answer with nothing new to keep.
- **An XY pad for position:** one drag instead of two, but it needs about twice the row's height, and each axis still has to be learned alone. Later, if the walk asks for it.
- **Keys on the Grid tab:** `2026-12-30-play-the-grid` (proposed) plays cells from bare letters, digits and comma. The row has no box to type in, and its sliders, chips and **Back to normal** never take focus, so they can't swallow those keys. That plan uses the tab's header; this one its footer.
- **Refactor, not replace** (rule 12): the fader path is sound and only lacks a source.
- **`timeline-panel/integration`** touches none of these functions but `offline_render.clj`, where it keeps `input-values` and adds `still`. The editor's stopped picture will therefore show the sliders, as the lasers would.

## 10. Questions for the owner

**LS-1. Which sliders stand under the grid?** Blocks P2.
- ★ **Brightness, size, left–right, up–down.** What the lessons use on everything at once, and what we have no quick way to do.
- Those and hue and speed. Closer to BEYOND's panel; two more things to knock by accident, for jobs that take 2 clicks now.
- Brightness only. P1, and stop there.

**LS-2. Do size and position also go on the Perform tab?** You chose two sliders there (V5, five keys and two faders). Blocks P2.
- ★ **No: Perform keeps Intensity and Morph**, now draggable. The status bar says when size or position is off normal, and a click puts it back.
- Yes, the whole row. Everything in one place, but it gives up the two-slider rule.

**LS-3. You dim on screen to 40 %, then touch the real fader, which stands at 100 %. What happens?** Blocks P1.
- ★ **It jumps to 100 %.** The newest hand always wins, as faders work now, and a fader never seems dead. The cost: a jump in brightness.
- The real fader does nothing until it passes 40 %. No jump, but a fader that seems dead when you push up. Pulling down from 100 % works either way.

**LS-4. Does Back to normal also bring brightness to full?** Blocks P2.
- ★ **Yes.** One click for the drop. The cost: a wrong click can make the stage bright.
- No, only size and position. Brightness is a second move, so V1 stays at 4.

**LS-5. How far does Size go?** Blocks P2.
- ★ **10 % to 100 %.** It never makes a picture bigger than you built it, nor shrinks it to one hot point.
- 10 % to 150 %. You can open up past normal on a drop, but light then reaches further than the look was built for, still inside the safety zone.
- 0 % to 100 %. Closes to a point, with all the light in it.

**LS-6. What comes after P3?** Blocks P4.
- ★ **P4, one cue on its own**, once V1 has been walked. It is the only quick way to fix one look without changing the saved cue.
- A plan for bringing an effect in gradually (A4) first. Bigger, and some effects could only switch.
- Stop after P3.

Reply "all ★", or name the ids you'd change.
