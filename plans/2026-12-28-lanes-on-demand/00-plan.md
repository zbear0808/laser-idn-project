# An effect's lanes: only what moves it, "Add automation" for the rest, and modulators drawn

**Status:** In progress (2026-12-28)   **Last verified against:** `55949e27d`
**Depends on:** none   **Supersedes:** none   **Related findings:** `2026-12-25-ui-audit-2` L4 (branch `ui-audit-2/review`: the Automate button is too big for its header); P1 replaces that button.

## Start here

The owner's report (2026-12-28), after the pose lane landed:

1. The dropdown that should show the lanes for an effect's values doesn't work.
2. By default show only what is already automated. An "Add automation" button lists the rest.
3. Don't default to a pose lane. An effect may use number curves or modulation instead.
4. Draw modulation (sine, triangle and so on) in the editor.

The owner answered D1–D3, all ★ (2026-12-28). Next is P1, then P2 on the same branch, landed together.

Short names, under `src/laser_show/`: **layout** `timeline/layout.clj`, **poses** `timeline/poses.clj`, **pose events** `events/handlers/timeline/poses.clj`, **lane events** `events/handlers/timeline/automation.clj`; under `views/components/visual_editors/timeline/`: **header** `header.clj`, **cards** `device_chain.clj`, **draw** `draw.clj`, **input** `canvas_input.clj`.

## 1. Current behaviour

Reproduced headless with real clicks: one clip, five effects, each ▸ opened, then each dropdown.

| Effect | What its ▸ shows today | Wrong because |
|---|---|---|
| Scale, nothing automated | an empty pose lane with a dropdown | choosing "X Scale" changes nothing: no lane, and the button still says "All values" |
| Rotation, nothing automated | no rows at all | ▸ turns to ▾ and that's it |
| Scale with a sine on X | an empty pose lane | it moves, but not by poses, and nothing shows the sine |
| Translate with poses | its pose lane; the dropdown works | – |
| Set Hue with a curve | its curve | – |

## 2. Root cause

- **The dropdown** draws one value's curve *through the poses*. With no poses there is nothing to draw it through, so the choice is stored and ignored: `spec` is nil unless `posed?` (layout:258). It should never have been offered there. It also reads as "which lanes to show", which nothing on the timeline does today.
- **The default** comes from `poses/style` (poses:32): an effect with neither curves nor poses gets a pose lane if its kind has a visual editor for several values (layout:285). It never looks at modulators.
- **The dead ▸**: its button is on for any effect with a parameter that *could* be automated (layout:293, header:647).
- **Modulators** live in the effect's `:params` as config maps, and no row reads them.

## 3. Design

```text
 Track 1          |▾ Circle                         fx 4|
   ▾ Scale     ∿ +|∿∿∿∿∿∿∿∿∿∿∿∿∿∿∿∿∿∿∿∿∿∿∿∿∿∿∿∿∿∿∿∿∿∿∿∿∿|
       X Scale ∿  | /\/\/\/\/\/\/\/\/\/\/\/\/\/\/\/\/\/\ |  its sine, as it plays
   ▾ Translate ◆ +|◆─────────◆──────────────◆           |
       Poses      |◆─────────◆──────────────◆           |
     Rotation    +|                                     |  nothing moves it: no ▸
   ▾ Set Hue   ● +|      ___/‾‾‾\___                    |
       Hue        |  ■──/       \──■                    |
```

**Rule: a lane is there because something moves the effect, and for no other reason.** Poses, a curve with points, or a modulator that is on. An effect with none has no ▸.

**"+" on the effect's row** ("Add automation") lists what isn't there yet:

- **Poses (all values together)**, for the effects with a visual editor for several values, unless it has poses.
- **Curve for** ▸ each value without a curve.
- **Wave for** ▸ each value without a modulator (D2).

The card has the same menu under the same name, in place of "Automate", so there is one way to add. Re-enable stays on the card's menu and the lane.

- Adding a curve or a pose puts its first point at the insert marker, holding the value the effect has now, so nothing changes on stage until the owner edits it (D1). The lane then exists because of that point, and removing the last point removes the lane.
- The pose lane keeps its dropdown, which works, and is renamed "Draw: All values / X / Y" so it doesn't read as a list of lanes.
- The card's "+◆" shows only for an effect that has poses. Without them the card has ◆ (write curves), as other effects do.

**Modulators, drawn** as a slim lane (40 px) named by value and type, and small in the effect's row:

| Modulator | Drawn as |
|---|---|
| Sine, Triangle, Sawtooth, eases, Square, Random, Decay, counted from the clip's start | the values it plays, over the clip; a filled band from low to high where a cycle is under 4 px |
| One of those with Spread | the first point's wave, with the band behind it, "spreads across Points" |
| Restarted by a press; Envelope, Step, Energy | a band from low to high, "restarts on HIT": the show can't know when that comes |
| MIDI CC, OSC, Fader | the band, "follows CC 1" |
| Position X/Y, Radial, Angle, Point Index | the band, "across the shape" |
| Keyframes across the shape, in seconds or restarted by a press (no pose lane today) | the same band, "Keyframes, across Position X" |

- The lane is for reading. A click selects the clip and shows the effect's card, where the wave is set. Its menu: Show on Card, Turn Off.
- A value with both a curve and a modulator shows the curve only, since the curve is what plays (C-4.3); while the curve is overridden, the modulator plays and shows.
- With keyframes on, params don't play (`instance-params`, `animation/effects.clj:353`), so no wave shows.

## 4. Phases

| Phase | What | Done when |
|---|---|---|
| P1 | Lanes only for what moves the effect; "+"; the default pose lane, Use Poses and Use Curves removed. Fixes 1–3 | its tests; the five rows of §1 right |
| P2 | Modulator lanes and the small wave in the effect's row. Fixes 4 | its tests; screenshots |

P1 lands by itself. One agent, one branch each: both change layout, header and draw.

## 5. Changes per namespace

| Phase | Where | What |
|---|---|---|
| P1 | layout:278 | the pose row only when `posed?`; `:lanes?` true only when there is a row to show; clip lanes only from curves with points, less `:hidden-lanes` |
| P1 | poses:32 | `style`, and `:lane-styles` with its event (pose events:160), go |
| P1 | poses, `timeline/automation.clj` | NEW `addable [fx]` in poses: `{:poses? :curves [[key label]] :waves [[key label]]}`, what "+" lists. One reader for the header and the card |
| P1 | lane events:190 | `handle-edit-envelope` adds the first point when the curve has none (`:set` at the marker, `static-value` in `timeline/automation.clj`), else opens the lane |
| P1 | header:628, cards:67 | NEW `views/components/visual_editors/timeline/add_automation.clj`: the menu, used by both; `automate-menu`, `pose-items` go |
| P1 | cards:188 | "+◆" when `posed?`, else ◆ |
| P2 | NEW `timeline/waves.clj` | `wave-of [param spec]`: `{:kind :curve/:band :label :lo :hi}`; `points [param spec from to n timing]`: samples through `modulation/evaluate-modulator` (`animation/modulation.clj:175`), so what is drawn is what plays. Pure |
| P2 | layout, draw, header | NEW row kind `:wave`; the small wave in `draw-effect-row!` (draw:460); its header |
| P2 | input | press and menu on a `:wave` row |
| Both | `docs/VISUAL_EDITORS.md` | the rule above; the modulator table |

`:shown-lanes` keeps its use for tracks, folders and the Master (their Automation Mode lanes), and is no longer written for clips.

## 6. State and events

| Key / event | Change |
|---|---|
| `:lane-styles` (editor view, session) | removed |
| `:open-effects`, `:hidden-lanes`, `:pose-params` | as they are |
| `:timeline/set-lane-style` | removed |
| `:timeline/edit-envelope`, `:timeline/add-pose` | as today from their callers; the first now writes a first point, one undo step, "Add Automation" |
| `:modulator/toggle` | exists (`events/handlers/modulator.clj:38`); "Wave for" sends it, and it makes a sine as ∿ does today |

Nothing new is saved, and no format changes. All handlers stay pure.

## 7. Examples and invariants

Scale on a clip at beat 8, 8 beats long, marker at 10, X Scale 1.0 (range −5 to 5):

| # | Input | Result |
|---|---|---|
| 1 | nothing automated | no ▸; "+" lists Poses, curves for X and Y, waves for X and Y |
| 2 | "+", Curve for X Scale | `:automation {:x-scale [[2.0 0.6]]}`; one lane, X Scale; "+" no longer lists that curve |
| 3 | its only point deleted | `:automation` gone, the lane gone, no ▸ |
| 4 | X Scale `{:type :sine :min 0.5 :max 2.0 :period 2.0}` | one wave lane, 2.0 at own beats 0, 2, 4 …, 0.5 at 1, 3, 5 … |
| 5 | 4, then a curve for X Scale | the curve lane; the wave lane goes |
| 6 | X Scale follows CC 1, 0.5 to 2.0 | a band from 0.5 to 2.0, "follows CC 1" |

1. ▸ shows if and only if opening it adds a row.
2. Every value in "+" isn't there yet, and choosing it always adds a lane.
3. A wave's drawn value at a beat equals `resolve-effect-params` there, within 1e-9, for every type drawn as a curve.
4. Opening, closing or hiding a lane never changes the show.

## 8. Tests

- **P1:** `layout-test/a-lane-only-for-what-moves-it-test` (§7, 1–3; invariant 1, over every registered effect), `poses-test/addable-test` (invariant 2), `timeline-handlers-test/adding-a-curve-writes-its-first-point-test`; `add-pose-at-the-marker-test` loses its lane-style half. TestFX: `timeline-automation-test/add-automation-from-the-row-test` clicks the real menu, not `fire-menu-item!`, for a pose, a curve and a wave, and checks a lane appears for each: the check that would have caught the report. `clip-envelope-lane-opens-under-its-clip-test` and `pose-lane-test` start from "+".
- **P2:** NEW `waves-test`: `waves-are-what-plays-test` (invariant 3, a seeded property, `WAVES_FUZZ_SEED`), `what-cannot-be-known-is-a-band-test` (every row of §3's table; a type in the registry with no row fails it), `bad-values-draw-nothing-test` (NaN, text, a modulator in `:min`). `layout-test/wave-rows-test` (4–6). TestFX: `timeline-automation-test/a-sine-shows-under-its-effect-test`.
- Screenshots of the five effects of §1 before and after each phase. Playback code doesn't change.

**Performance:** rows are laid out on each mouse move of a drag, so the samples are made in draw, at most one per 2 px in view, and kept per modulator, zoom, scroll and tempo. That a drag stays as smooth with ten waves open is *unverified*: P2 measures it with a probe on a quiet machine.

## 9. Out of scope

- Editing a wave on the timeline (dragging its height or period), and turning a wave into a curve.
- Wave lanes for tracks' and folders' effects. They count the show's beats without its loop, so the drawing would be wrong after the first pass. They still show in cards.
- Drawing a live CC's history.

**Considered:** fixing only the dropdown, so it added a curve lane from an empty pose lane. It leaves the clutter and the wrong default. **Replace or refactor (rule 12):** refactor in place; only the two card menus are replaced, by one.

## 10. Decisions for the owner

- **D1. What happens the moment you add a curve or poses?**
  - ★ The first point goes in at the insert marker with the value the effect has now. Nothing changes on stage, and the lane stays until you remove the last point.
  - An empty lane opens and you place the first point. Nothing is added until you do, but empty lanes stay around, which is the clutter you described.
  - *Blocks:* P1.
- **D2. Should "Add automation" offer waves as well as curves and poses?** A wave is what ∿ on the card makes: a sine first, changed on the card.
  - ★ Yes. Everything that can move a value is added in one place.
  - No, waves are added only on the card. A shorter menu, but two places to look.
  - *Blocks:* the last part of P1.
- **D3. How much room should a wave take?**
  - ★ A slim lane when the effect is open, and small in the effect's own row when it's closed, so a glance shows what moves.
  - Only small in the effect's row. Less height, but too small to read its range.
  - A full-height lane like a curve's. Easiest to read, but tall for something you can't edit there.
  - *Blocks:* P2.

Reply all ★, or name the ids you'd change.
