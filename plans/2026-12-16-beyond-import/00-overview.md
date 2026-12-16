# BEYOND import gaps: target features for a closer import (C1–C6)

**Status:** In progress (2026-12-16)   **Last verified against:** f4c75548
**Depends on:** none   **Supersedes:** none   **Related findings:** beyond-gaps BG-3, BG-4, BG-5; proj-beyond-fb `_temp/converter-new-effects/00-plan.md` (Phase C)

## Start here

The owner asked (2026-12-16) to build everything in the converter-gaps survey (proj-beyond-fb `_temp/converter-new-effects/00-plan.md`, its reports beside it), all ★: the converter work in proj-beyond-fb (Phases A and B there), and these six target features (its Phase C), each of which lets the converter carry BEYOND content it can't today. Each lane writes its own tier-1 brief (≤ 40 lines, `.agents/rules/planning-guide.md`) as its first commit, at the path in §10, re-checking every citation, then builds it. Where its brief meets a design choice this file doesn't settle, the lane takes the option closest to BEYOND's behaviour as the survey reports describe it, records it as ★ in its brief, and goes on: the owner gave standing approval. None of these touches the safety stage. Next is the lanes (§10).

## The features

| Id | Feature | What it carries from BEYOND (survey numbers) |
|---|---|---|
| C1 | **ILDA preset:** `:playback :hold`, "Once, then hold": plays the frames once, then stays on the last frame until the cue stops (today `:once` goes dark, `animation/ilda.clj:363-372`). `beats-range` (`ilda.clj:66`) up to 256 beats a loop. | stored animations that freeze on their last frame (15 cues), a 150-beat loop |
| C2 | **Spatial keyframes' Repeats:** superseded. master's quickfx-effects shipped `:repeats` and `:scroll` (`83b4a235`, position frac(repeats·s + scroll·t)) while this lane ran; C2's branch is reverted (`94fb9576`) and only its handler check stays (`c8ae9fd9`: `:keyframe/update-setting` refuses a value `keyframes/valid-setting?` refuses). The converter writes `:repeats R :scroll S`. | palettes that repeat a fractional number of times (99 items) |
| C3 | **Clip effect** (`:clip`, `:shape`): keeps the points inside (`:mode :inside`) or outside (`:outside`) an axis-aligned rectangle `:x-min :x-max :y-min :y-max` (−2..2; defaults −1, 1, −1, 1), dark elsewhere; a lit segment that crosses an edge is cut at the edge, as Reveal cuts. Keyframable; a drawn editor with the rectangle's corners. | BEYOND's Window clip (kind 3) and Rectangle Clip Out (kind 56) on any shape: 45 + 8 cues Reveal can't carry |
| C4 | **A per-cue "While held" trigger** (`:trigger-mode :held`, next to Toggle and Retrigger, `views/dialogs/common.clj:62-65`): any press on the cue (its pad, a key, a note, an OSC or gamepad button) starts it and that press's release stops it, as a `:momentary` binding does today (`events/handlers/triggers.clj:12-18`, `:68-70`). | flash cues (64) |
| C5 | **Time waves in a modulator's Min and Max:** a setting that may follow a knob (`modulation/knob?`, `:68-74`; `with-knobs`, one level deep) may also hold a time wave (Sine, Triangle, Sawtooth, Square, Random) that isn't itself per point or spread, resolved the same way each frame. The editor offers it where it offers a knob. | BEYOND's Y Oscillator and its kin (kinds 18, 20, 21: about 40 cues), whose amplitude moves |
| C6 | **An Abstraction preset** (`:abstraction`): BEYOND's TAbsList model as the proj-beyond-fb probe measures it (per axis up to three generators with a waveform, fractional period, amplitude, phase and phase speed; Add, Multiply and Modulate interaction; a MOD oscillator). It waits for that measurement; its brief cites it. `:abstract` stays as it is. | 68 TAbsList cues the Abstract preset can't carry |

**Invariants every lane keeps:** a saved show opens with every new setting at the value that draws as before (`kf/filled`, the registry defaults); a bad saved number reads as its default (`cue-timing/finite`; `laser-show.services.open-sweep-test` gets each new saved field); kondo, the reflection baseline, the comments and `or`-defaults tests stay green.

## 10. Lanes and merge order

| Lane | Branch | Owns | Brief | Focused tests | Merges after |
|---|---|---|---|---|---|
| C1 | `beyond-import/ilda-hold` | `animation/ilda.clj`, the `:ilda` preset entry (`animation/presets.clj`), their tests | `c1-ilda-hold.md` | `laser-show.animation.ilda-test`, `effects-pin-test`, `open-sweep-test` | – |
| C2 | `beyond-import/repeats` (reverted, superseded by master) | – | – | – | – |
| C3 | `beyond-import/clip` | NEW `animation/effects/clip.clj` (or `shape.clj`'s end), its editor in `visual_editors/`, `effect_param_ui.clj`'s case, their tests | `c3-clip.md` | shape/clip tests, `effects-coverage-test`, `effects-pin-test` (record only Clip's lines), `drag-preview-test`, `compact-editors-test` | – |
| C4 | `beyond-import/held` | the cue trigger options and their handlers (`views/dialogs/common.clj`, `events/handlers/grid.clj` or where `:grid/activate-cell` lives, `events/handlers/triggers.clj`), the grid cell's press/release, their tests | `c4-held.md` | grid and trigger handler tests, the grid UI tests | C1 |
| C5 | `beyond-import/range-waves` | `animation/modulation.clj`, `modulator_registry.clj`'s knob fields, the Min/Max editor (`views/components/modulator_param_control.clj`), their tests | `c5-range-waves.md` | modulation, modulator, registry-property and modulator-control tests | C2 |
| C6 | `beyond-import/abstraction` | NEW generator and preset, its bank tab entry, tests | `c6-abstraction.md` | its tests, `registry-property-test`, `effects-pin-test` | the probe's measurement |

Shared lane context: [brief-lanes.md](brief-lanes.md). The integrator merges the lanes into `beyond-import/integration`, reviews the whole diff, runs the gate, lands it (the `integrate` skill), and then the proj-beyond-fb mapping lane writes these features from BEYOND content.

## As built: review fixes

Lane `beyond-import/fixes` (from `beyond-import/integration` 19501116), the findings of `debug-output/review-a.md` and `review-b.md`.
- **A2, B-N8** 8841b073: modulator-editor-test counts the one `#mod-knob-amount-phase` (a nested knob would take that id), and every UI check after Triangle waits. Red: with the `(not setting?)` gate removed, the count times out.
- **A3** 4e1cdd76: C5's invariant now says text in a setting wave throws and `make-effect-transducer`'s catch takes it.
- **B-S1** e79ed378: refs' `update-held` takes the action type; `move-cue` and `remove-cue` call it with `:trigger-cue`; grid's `move-holds` is gone. Red: refs-test (3), grid-trigger-test/a-cleared-held-cue-lets-go-of-its-pad-test (2). grid-trigger-test's `mouse` loses its `:or` (B-N8).
- **B-N1** baa2e620: a point after a non-finite one starts no segment. Red: shape-test (6). Contact sheets `debug-output/fixes-clip-before.png`, `fixes-clip-after.png`: a finite line the same; a NaN mid-line no longer lights past Keep inside's x ≤ 0.
- **B-N2** a5906f32: Clip's editor reads each bound with `finite-in-spec`. Red: effect-param-ui-test (corners at −9 and 7).
- **B-N3, B-N8** 7145e15a: `dd/make-drag-done-handler drag-type on-end` dispatches on-end with the drag payload's cell, the same fn for the same arguments (memoized); `with-drag-end` is gone. Red: NEW grid-cell-test. cljfx keeps one EventHandler and swaps its fn, so the old one was never stale: this is the docstring's promise kept. grid-test's held-pad drag now starts its drag (the release reads the active drag) and releases its press.
- **B-N4** 0e335e68: `trigger-mode` is `state.extractors/trigger-mode`; `pointer-action` is NEW `input.pointer/action` (vibes, grid, zone-step, latching); the main window sends `:trigger/window-focus`, which retires the `:pad` holds in place and dispatches `:vibe/release-all :only :pad`. grid no longer requires the vibes handler, nor triggers the grid's. Retiring in place, not by a dispatched `:trigger/retire`, keeps triggers-test's performer-events list as it is.
- **B-N5** 1417d1c8: the ⇄ glyph consumes a touch press. Red: step-grid-test/a-touch-on-the-steps-glyph-plays-no-held-cue-test.
- **B-N7** f58d6aaf: `modulation/knob-categories`, read by `knob?` and the cue Speed's selector.

Tests, focused, green: refs, grid-trigger, grid-handlers, triggers, vibes, latching, zone-step-handlers, views perform, shape, effect-param-ui, drag-preview, modulation, modulator-param-control, grid-cell, drag-drop-cell, grid-tab, comments, or-defaults; UI dark-controls, compact-editors, modulator-editor, cue-speed, step-grid, grid, testfx, perform. kondo and the reflection check clean.
Left: B-N6 went with the C2 revert; review B's remaining risks (a real mouse drag's release against DRAG_DONE; a held pad's node removed mid-hold) stay manual. `c4-held.md` still names `:vibe/window-focus` and `vibes/pointer-action` as built then.
