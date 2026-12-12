# Parameter automation P2: as built

**Branch** `param-automation/p2`, from `origin/master` at `60f1626e` (P1 landed as `fe57ab99`; the zone maps removal after it). Not merged. Platform: macOS arm64 (Apple silicon), Java 25.

## Commits

| Step | Commit | What |
|---|---|---|
| 2.0 | `bb693b93` | NEW `laser-show.animation.param-curves` holds `finite-point?`, `value-at`, `scaled`, `unscaled` and `param-specs`. `animation.effects` requires it, not `timeline.automation`. `envelope-of` moves from the model into `timeline.automation`, which now requires `animation.effects`. `value-at-table-test` moves with its fns to NEW `animation.param-curves-test`. A pure move: nothing re-recorded. |
| 2.1 | `d57bf48e` | Normal form (`model/normalize-timeline-cue`) drops a curve track and its curves once they drive no number parameter of a track's or folder's effect. So Remove Effect, Delete Track and a paste take them in the same undo step. C-4.2 says so. |
| 2.2 | `0268f92b` | `:add-param-curve` puts the new curve on an empty curve track whose `:curve-of` matches, instead of adding a track. |
| 2.3 | `da228866` | Draw mode: `:draw-mode?` session flag at the view path, `:timeline/toggle-draw-mode`, the toolbar's pencil (`#timeline-draw-mode`, overflow `#timeline-overflow-draw-mode`), and B on the canvas. A drag on a lit lane samples the pointer. A stroke that goes back over itself overwrites what it crosses. The samples are thinned with `replay/thin` and `replay/thin-epsilon` (0.004, now public) into one `:edit :draw` op, which replaces the points from the stroke's first beat to its last. Undo label: "Draw Automation". |
| 2.4 | `b6b01184` | NEW `automation/param-value-at` and `automation/off-keys`; NEW `subs/param-automation` (`:on`, `:off` or nil) and `subs/overridden-params`. On a driven parameter, ∿ is dimmed (opacity 0.45) with the tooltip "Overridden by automation". Its numeric row shows `#param-<key>-automation`, "● 1.25": the value at the playhead, or at the cursor while the show is stopped. It redraws on the show clock's ticks (`ext-clock-redraw`). |
| 2.5 | `03e0c58e` | NEW `automation/override-on-edit`, `override-edited`, `re-enabled`, `all-re-enabled` and `without-stale-off`. NEW `chain.core/with-automation-override` wraps the `:chain/*` and `:modulator/*` handlers, in the timeline domains only. NEW ops `:re-enable-automation` and `:re-enable-all-automation` (label "Re-Enable Automation"). A point op re-enables its parameter. Normal form drops an override that nothing automates any more. |
| 2.5 | `6b1e7011` | Rows get `:off?`, and the label gets " · off". An off lane's span is dimmed (NEW `cc/tl-auto-off`), and its curve is drawn dashed in NEW `cc/tl-auto-off-curve`. The header gets a lit Re-Enable: `#timeline-lane-re-enable` on the envelope row, `#timeline-lane-re-enable-<index>` on a curve row. The Automate item reads "Re-enable <label>". The toolbar gets `#timeline-re-enable-automation` and `#timeline-overflow-re-enable-automation`. `recorded-show.edn` gets C-4.3 (a Y scale envelope overridden by hand). C-4.3 and C-4.5 are written in `docs/RECORDED_SHOWS.md`. |
| 2.6 | `f36971bc` | Drawn fader curves. The track menu gets "Add Intensity Curve" (`#timeline-track-add-curve-slider-1`) and "Add Morph Curve". NEW op `:add-fader-curve {:track-id :slot :value}` (label "Add Fader Curve") makes a curve track `{:curve-of {:slot s}}` just under the track, one per fader, and an `:automation :slot` item from beat 0 over max(16, the show's length). Its points are edited as a parameter curve's. It plays by the bounded rule (`automation-at`). `fader-slots` moves from `replay` to `timeline.automation`. C-2 says so. |
| walk | `cfaf1629` | The takes walk's first clips carry a Scale envelope. A NEW check runs after every step: no envelope is rewritten or made, and none moves off its origin except by a move or a duplicate (§7.10.6). NEW `envelopes-ride-with-their-clips-test`. |

## Tests run (all green at `cfaf1629`)

- **Red runs first:**
  - 2.1: `remove-effect-drops-its-curve-track-test` and `delete-tracks-drops-curves-of-its-effects-test`, 8 failures.
  - 2.2: `automate-reuses-an-empty-curve-track-test`, 3 failures.
  - 2.3:
    - `draw-edit-replaces-the-dragged-beats-test`: 4 failures.
    - `draw-mode-drag-writes-one-thinned-op-test`: 2 failures.
    - `b-toggles-draw-mode-test`: 1 failure.
    - `toggle-draw-mode-test`: 3 failures.
  - 2.4: `param-value-at-a-show-beat-test` didn't compile without the fn. TestFX `driven-indicator-shows-the-curve-value-test` timed out with `modulator_param_control.clj` and `subs.clj` stashed.
  - 2.5, the model: `re-enable-automation-test`, `re-enable-all-automation-test`, `point-op-re-enables-test` and `normal-form-drops-stale-overrides-test`, 11 failures in all.
  - 2.5, the handlers: `editing-an-automated-param-overrides-it-test`, 3 failures.
  - 2.5, the views: `overridden-lane-is-drawn-off-test`, 6 failures. TestFX `override-and-re-enable-test` timed out with the header, menu, toolbar and layout changes stashed.
  - 2.6: `add-fader-curve-test`, 8 failures; `drawn-fader-curve-plays-as-recorded-test`, 2.
- **Not red first:**
  - `automation-test/override-on-edit-test` was written after its fns.
  - `effects-test/overridden-key-plays-its-static-value-test` and `timeline-handlers-test/grid-edits-never-override-test` pin what was already so. P1's hook already skips `:automation-off`, and nothing ever wrote it in the grid domain.
- **Unit, one run of 40 namespaces:** 884 tests, 23,321 assertions, 0 failures.
  - The P1 set: automation, effects, effects-pin, playback, replay, frame-service, show-clock-replay, show-clock, model, layout, the recording three, persistent, open-sweep, rig-shows, gesture, canvas-input, drop, inspector, timeline-handlers, shows-handlers, takes, takes-pin, comments, docs, subs and the recording handlers.
  - Added: param-curves, chain-params-handlers, modulator-handlers, cue-chain-handlers, chain-helpers, modulator-param-control, child-context-retention, applied-controls and timeline-editor.
  - The three walks, at their default seeds.
- **The frames goldens:** `replay-show-frames-golden-test` and `recorded-show-automated-frames-golden-test` stay green through every step, and neither was re-recorded. The recorded show's new overridden Y scale plays its own 1.0, so its frames are unchanged.
- **TestFX headless:**
  - timeline-automation (6 tests, 3 of them new), timeline-toolbar, timeline-editor, timeline-visual, timeline-record and modulator-editor: 99 tests, 0 failures.
  - preset-param-editor, item-effects, calibration-editor and zone-patterns, which use the ∿ toggle: 26 tests, 0 failures.
- **Lint:** `clj -M:kondo --lint src test scripts --parallel --fail-level warning` gives 0 errors and 0 warnings.
- **Reflection:** `clj -M:mac-arm:reflection` passed, every file at its baseline.
- **Not run (integrator):** the full unit, UI and dev-mode suites, `TAKES_FUZZ_SEEDS=200` (the walk now checks envelopes), the other sweeps, `^:timing` tests, the scorecard, and CI.

## Frames

Both contact sheets are of `recorded-show.edn` on the rig-shows rig at beats 8, 10, 12 and 15, made on this branch from `/tmp/sheet.clj`.
- `debug-output/pa-p2-override-before.png` has the override removed. The circle's Y scale envelope plays 0.5 at every beat, so the circle is a flat ellipse, and its width follows X scale.
- `debug-output/pa-p2-override-after.png` has the fixture as committed, Y scale overridden. Y plays its own 1.0, as in P1's after sheet, with the same widths.
- At 12, Laser 2's sent row is clipped by its safety zone in both, as in P1.
- `debug-output/` is gitignored, so the integrator has to make these again to see them.

No speed claim: the per-frame hook didn't change. Normal form now also walks a show's effects for overrides (`without-stale-off`), on the event path only.

## What master changed under the plan (60f1626e, zone maps removal)

- The Map cycle is gone. `resolve-effect-params`' only caller is now `run-zone-stage` (`services/frame_service.clj:318`). It is untouched, and so is the zone stage.
- The new Reroute effect is `:category :zone`, and its one parameter is a `:ref-table`. So `effects/zone-effect?` gives it no number specs: it can't be automated, and nothing can override it.
  - Pinned by `automatable-params-test` and `zone-stage-effects-are-never-automated-test`, which already list `:reroute`.
  - A Reroute table edit (`:chain/edit-ref-table`) goes through `with-automation-override`, but it changes no automated key, so the show comes back as it was.
- No safety or outside-oracle test was touched, and none failed.

## Deviations, and why

- **2.0: `timeline.automation` still can't require the model.** The model's normal form and ops call it (`normal-item`, `edit-points`, the override fns), so the cycle runs the other way now.
  - `track-effect-owners` stays in the model, since it needs `model/track-group?`.
  - `envelope-of` did move.
  - `drop-orphan-curves` is a private fn of the model, not `automation`: it edits the track tree with the model's helpers.
  - The effects namespace no longer requires anything above `animation/`, which is what review #5 asked for.
- **2.1: an orphan is any curve that drives no number parameter,** including a key with no spec, not only an effect that is gone. `frame-service-test`'s driven show now gives its curve track the `:curve-of` of the curve it holds. Before, the folder case put e8's curve on e7's track, an orphan once e7 is absent.
- **2.3: in draw mode, a drag on a sole-selected curve item's body draws instead of moving it,** and a drag from a point draws too. Trims at the edges stay. A draw adds no snap.
- **2.4: no `:automated-keys` prop is threaded through the parameter editors.** The ∿ toggle (`modulate-button`) and the readout subscribe (`subs/param-automation`) from the event base's domain, show and effect id. That covers the Visual-mode headers in `custom_param_renderers.clj` without editing them. The readout shows only on numeric rows, as the plan says.
- **2.5: the override diffs the effect's `:params`** before and after any `:chain/*` or `:modulator/*` handler in the timeline domains. So the Scale and Translate visual editors, Reset and modulator field edits override too, not only the four writers the plan names. Keyframe edits (`:keyframe/*`) don't override. The plan names none, and the curve already wins over keyframes.
- **2.5: the toolbar's Re-Enable shows only while something is overridden.** Always shown, it made the default editor tuck a unit (`timeline-toolbar-fits-the-default-editor-test`). Its overflow item is always listed, disabled while nothing is off.
- **2.5: the off curve is drawn in NEW `tl-auto-off-curve`** (text-muted at 0.8), not `tl-auto-grey`. `tl-auto-grey` is bg-base at 0.6, which barely shows on a lane.
- **2.5: the Automate item of an overridden parameter re-enables it.** It doesn't open the lane: the plan's "Re-enable X scale" item.
- **2.5: the C-4.3 fixture overrides a second key (Y scale)** rather than X scale, so the envelope that drives X scale stays pinned by the automated golden.
- **2.6:**
  - A drawn fader curve lives on a curve track, `{:curve-of {:slot s}}`, so P1's lane, handles and gestures edit it.
  - It starts at 1.0 for Intensity and 0.0 for Morph.
  - The model mints its ids, as `:add-clip` does.
  - The menu item is disabled once the fader has a curve track.
  - The lane draws no held line where no curve covers it, since the live fader plays there.
- **Files beyond §10's P2 row** (the row lists only some of what §4 P2 and §8 P2 need):
  - `events/handlers/timeline.clj` (the draw-mode event), `timeline_editor.clj`, `layout.clj`, `draw.clj` and `subs.clj`;
  - `replay.clj` (`thin-epsilon`, `fader-slots`'s move) and `recording.clj` (`fader-slots`' callers);
  - the toolbar's TestFX test, which lists the units;
  - `docs/RECORDED_SHOWS.md` C-2.
  - No lane runs beside this one.

## What's left

- **P3**, as planned: segment shapes, Edit Value…, Simplify, bake, shapes over a range.
- **For the integrator:** the full gate, `TAKES_FUZZ_SEEDS=200`, and a fresh look at the contact sheets and at an off lane in the editor. No editor screenshot was taken this phase.
- Nothing needs hardware.
