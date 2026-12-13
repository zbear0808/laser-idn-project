# Param automation plan audit: overview

**Status:** Review (2026-12-10)   **Last verified against:** `c41d81cb`

The plan under audit is `00-overview.md` (PA), last checked at `6cc63379`. Three read-only reviewers checked it against `c41d81cb`, reading the code without running it, apart from one probe that listed the effect parameters. The brief they shared is `brief-audit.md`.

| Report | Scope | Blockers | Should-fix |
|---|---|---|---|
| `audit-01-engine.md` | A1: replay, frame service, effects, keyframes, show time | 1 | 4 |
| `audit-02-editing.md` | A2: model ops, partners, gestures, device chain, lock | 2 | 10 |
| `audit-03-scope-ux.md` | scope, UX, Ableton/Bitwig/REAPER/BEYOND/Resolume | 0 | 4 |

## What every report found

1. **Every file:line has moved, and several facts are wrong.**
   - `:x-scale` is −5..5, not 0..4, so every number in §7.1, §7.2 and §7.4 is wrong.
   - There is no `:int :segments` parameter. The only `:int` ones are `:decimate`'s `:kpps` and `:fps`.
   - `finite-point?` now lives in `model.clj:607`.
   - The show lock doesn't refuse `:timeline/apply-op`, so invariant 5 tests nothing.
   - `flatten-chain` skips disabled effects, so the partner lookup can't find a switched-off effect's clip.
   - The canvas now dispatches from `canvas_input.clj`, and clips are drawn in `draw.clj`.
   - The cited Ableton section is "Editing Breakpoints", not 25.2.
2. **Blocker (01 R1): the `resolve-effect-params` hook automates zone patterns.** That function serves only zone-stage effects (`frame_service.clj:317`, `show_clock.clj:234`), and a show's own zone patterns run on the show's timing context. So the hook would let a curve move light between zones. Fix: hook `make-effect-transducer` only, and add a test that `resolve-effect-params` ignores curves.
3. **Blocker (02 R1, 01 R4, 03): a clip's curve can't follow its clip.** A curve finds its clip through the effect's uuid. Split, a recording pass's Kept take, comp and Copy to Main Lane each copy a clip on its own and give its effects new ids. The curve sits on another track, so it is silently orphaned. Overdub keeps effect ids, so several clips end up sharing one. Invariant 6 can't hold as written.
4. **Blocker (02 R2): partners go both ways.** Deleting or nudging a curve on its own also hits its clip.
5. **More ways a curve parts from its clip or show:**
   - Deleting a track leaves its curves behind.
   - Trimming a clip doesn't trim its curve.
   - Lengthening a clip or the show past the curve snaps the parameter back to its static value.
6. **The Automate button can't be reached on the effects that matter most.** Scale, Translate, Corner pin, Rotation and the Hue editors open in Visual mode, which has no per-parameter rows, and keyframe mode hides the rows too. The plan's own TestFX test (`#automate-x-scale`) would fail.
7. **Curve rows are too short to edit.** A row is 36 px with 30 px of curve, so on X scale the useful 0.5..2 band is about 4.5 px tall. Shift already means no snap, so there is no fine-drag key and no readout in real units.
8. **Each Automate makes a new track**, and a slider over a whole-span curve changes nothing anyone can see.

## Decisions for the owner

**Owner's answers (2026-12-10):** D1 = **D (hybrid)**: clip effects get an envelope stored on the effect, track and folder effects get an `:automation` item on a curve track. The owner agrees with the reports' recommendations on the rest. New requirement: it must be visually clear whether you're editing a clip effect's automation or a track effect's. While a clip envelope is being edited, the part of the track's lane outside that clip is greyed out.

Each decision lists its options with their pros and cons. The full arguments are in the reports.

**D1: where a curve lives** (Q1; 02 D1, 03 D4). This is the biggest one: it decides how much A1 and A2 build.

| Option | Pros | Cons |
|---|---|---|
| **A. Plan:** an `:automation` item with `:param` on its own track; a clip's curve is the clip's partner | Reuses the recorded fader curve's item: its replay index, drawing, cut and trim. One drawing path. | Fails findings 3–5: fixing them costs about 150–250 more lines in `split-clip`, `lay-down`, `comp-take`, `:duplicate-take`, `delete-tracks` and trim. One track per parameter, 30 px tall. |
| **B. Ableton lanes:** A's items, drawn as rows folded under the owner track | Ableton's layout: a curve sits by what it drives, and folds away. | A's cost plus about 150–250 lines in 6–7 files (`layout.clj`, `header.clj`, `gesture.clj`, `canvas_input.clj`, `drop.clj`, `timeline_editor.clj`, `model.clj`). Still fails finding 3 for clip effects. |
| **C. Envelope on the effect:** `:automation {:x-scale [[b v] …]}` on the effect instance, read at the chain's own beat | Every clip op already carries it: `fresh-ids` renames an effect and its envelope together. No partners, no orphans, no extra track, no `:params` index. Never shorter than its clip. Fewer lines than A with its fixes. | Not the recorded-curve item, so recording into it is later work. A clip envelope is drawn over the clip's body. Track and folder envelopes need a lane row (about 150 lines). It's a second time source beside keyframes. |
| **D. Hybrid:** C for clip effects, A for track and folder effects | Keeps arrangement items where A has no partner problems | Two render paths and two edit ops |

02 recommends **C**, in two steps: clip envelopes first, then track and folder lanes. 03 recommends A with one reused track per parameter and taller rows, but names C as the real alternative.

**D2: a curve and a modulator on one parameter** (Q2; 01 D1)
- **Curve wins while it covers the beat** (recommended by every report). Pros: simple, the same rule fader curves use, and the modulator's per-point config becomes a plain number. Con: the value jumps at the curve's edge. The editor should dim ∿ as overridden.
- **Offset the modulator's centre** (Ableton's Modulation mode). Pro: a sine riding a curve. Cons: needs a centre for every modulator type, and it re-resolves a config every frame. It can come later on the same shape.
- **Only one source per parameter** (Automate is disabled while ∿ is on, and the reverse). Pro: never ambiguous. Con: hand-edited files still need a defined rule.

**D3: touching an automated parameter** (Q3; 02 D2, 03)
- **Plan: the slider edits the value outside the curve.** Con: the default curve covers the whole clip or show, so the slider changes nothing.
- **Override and Re-Enable** (Ableton). Pro: familiar, and fader curves already have it. Con: show effects have no live control mid-show, so it needs new state.
- **The slider writes a point at the editor cursor; with no curve under the cursor it's disabled** (02's pick). Pro: no dead control. Con: a new coalesced edit, and its behaviour during playback needs defining.
- All three need a "driven by curve" indicator. The live value costs about 40 lines, because the clock snapshot already carries the fader curves' values.

**D4: what the stored value is** (Q4; 01 D2)
- **0..1 of the declared range** (recommended). Pros: the fader curve's index, clamp, drawing and gestures need no effect spec. Con: a changed range silently rescales the curve, which is acceptable under No Users Yet (note it in C-2).
- **Native units.** Pros: readable in the file, and survives a range change. Cons: the model, canvas and gestures all need the effect registry.

**D5: how you pick the parameter** (02 D3, 03 D3)
- **Plan: an Automate button per parameter row.** Con: unreachable in Visual mode and in keyframe mode (finding 6), and it threads through every renderer.
- **An "Automate ▾" menu on the device card header**, with a dot on automated parameters (recommended by both). Pros: about 30 lines in one place, works in every mode, and is Ableton's chooser.
- **A chooser in the lane header.** Comes with D1 B or C's lanes.

**D6: what's automatable in v1** (03 D1)
- **Recommended:** number parameters of point effects on clips, tracks and folders, plus fader curves you can draw without recording.
- **Excluded, and why:**
  - `:bool` and `:choice` parameters: the only one worth having is Blackout's switch, which BLACKOUT items already cover.
  - A modulator's period: automating it makes the wave's phase jump.
  - A modulator's min and max, and a preset's own parameters: later work.
  - Zone-stage effects: they are safety-stage work, which needs your yes.
  - BPM and FX items.

**D7: the smallest v1 worth having** (03 D5)
- **Recommended:**
  - breakpoints, with a readout in the parameter's units;
  - a freehand draw mode (about 70 lines, reusing `replay/thin`);
  - curves that follow split and trim;
  - the card menu;
  - taller curve rows;
  - the "driven" indicator;
  - drawn fader curves.
- **Later (A3):** named segment curves (the keyframes' Linear, Ease, Step), Edit Value, Simplify, bake-from-∿, and shapes.
- **Con:** about twice the plan's A2.

**D8: phase order** (03 D6)
- **Plan: engine first (A1), then editing (A2).** Pro: a small first commit. Con: you can't try anything until A2, and the riskiest UX is found last.
- **Vertical slices** (recommended). A1 becomes the shape, the engine, the card menu and point editing, so you draw a curve after A1. A2 brings follow-the-clip, lane reuse, draw mode and the indicator. Con: a bigger A1.

**D9: interpolation** (01 D5): linear in A1. Fix the reserved third element now as a name from `interpolation.clj` (`:linear`, `:ease-in-out`, `:step` …), the names keyframes already use. Curved segments then cost about 15 lines in A3. Alt-drag bending can't work, because Alt already starts a range selection.

## Decisions the plan doesn't ask (collected from the reports)

- Hold the last value after a curve ends, or snap back to the static value?
- Several curves on one parameter: which one does "select its curve" pick?
- Removing the auto-made track when its last curve goes.
- What the detail panel shows while a curve is selected: the device card disappears today.
- The starting value when automating a keyframed parameter.
- Does a recording pass ever silence param curves?
- Should the show lock refuse timeline edits at all? Undo is refused under the lock, so an accidental edit there can't be undone.
- New code goes in a new `laser-show.timeline.automation` namespace: `model.clj` is already past 1,000 lines, which overrides the plan's "no new namespaces".
- A separate param index, rather than adding curves to the replay index, so the "nil when nothing recorded" contract holds (needed only under D1 A or B).
