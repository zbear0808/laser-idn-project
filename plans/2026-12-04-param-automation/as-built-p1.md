# Parameter automation P1: as built

**Branch** `param-automation/p1`, from `param-automation/audit` at `f863c698`. Not merged. Platform: macOS arm64 (Apple silicon), Java 25.

## Commits

| Step | Commit | What |
|---|---|---|
| 1.1 | `71c4d7b2` | Pins, green on the old code: `recorded-show.edn` gets the Shapes track (a Set Hue track effect), its curve track, a circle clip whose Scale has an X scale envelope, and the `:param` curve (§7.1). NEW `frame-service-test/replay-show-frames-golden-test` and its golden `test-resources/recorded-shows/replay-frames-golden.edn`. The open sweep now checks that it reaches an envelope's points and a track effect's param. |
| 1.2 | `c0e6e65d` | `docs/RECORDED_SHOWS.md`: C-2 gets the `:param` item; NEW C-4 (shapes, what can be automated, values, the hold rule, normal form). |
| 1.3 | `616cf164` | The engine: NEW `laser-show.timeline.automation` (with `finite-point?` moved in from the model, six callers); the `automated` hook in `make-effect-transducer` with the `::number-specs` cache; `:clip-own-beats`; `replay/param-index` and `param-values-at`; `:params` in `index-replays` and `active-runs`; `:param-automation` from `cue-render`; FX looks run without it; envelopes and `:param` points normalized. |
| 1.3 | `5c746112` | perf: a show's clip that isn't at the window beat gets no clip context. See Speed. |
| 1.4 | `1b8c8a39` | Ops: `:set-envelope`, `:add-param-curve`, `:set-automation-points`, and their labels. `insert-track` and `first-leaf-track` skip curve tracks. `:set-clip-track` and `:move-clips` refuse a curve track in either direction. |
| 1.5 | `cf1a4e9d` | Rows and drawing. Curve rows are 96 px with a lane label; `with-envelope-row` makes the envelope row lit over its clip and grey and hatched elsewhere; hit tests; `draw-envelope-row!` and `draw-curve-lane!`; handles; the readout; the two header kinds; the CSS tokens. |
| 1.6 | `2e73e340`, `b47d249b` | Gestures `:point` and `:add-point`. A press in the grey does nothing. No `:to-track` lands on a curve or envelope row. Escape closes the envelope first. `preview-value` keeps the envelope row. Nothing drops onto a curve or envelope row. A click on the selected curve's body adds a point. |
| 1.7 | `c7fea49f` | The Automate menu on each card (with dots, and disabled while the clip's row is hidden). `:timeline/edit-envelope`, `close-envelope` and `automate-track-param`; the selection and prune rules; the inspector's `:owner`; `subs/automated-params`. |
| 1.8 | `45b00b2b`, `e977c992` | Polish found on a screenshot: the curve item's body is fainter on its lit row, and the inspector no longer shows an empty "Slot:" for a `:param` curve. NEW TestFX `laser-show.ui-test.timeline-automation-test`. |
| — | `67ad94b7` | Deslop: four internal fns made private, and the envelope window check shared as `layout/shown-point?`. |

## Tests run (all green at the last commit unless noted)

- **Red runs first:**
  - `automation-test`'s split-and-trim test read 1.0 everywhere before the hook.
  - `effects-test` failed to compile with `effects/automated` unresolved.
  - `replay-test` had no `param-values-at`.
  - Four `frame-service-test` tests failed: no curve reached a track effect.
  - `model-test`: 23 failures, no such ops.
  - `layout-test`: no `with-envelope-row`.
  - `gesture-test`: 8 failures and 4 errors.
  - `canvas-input-test`: 9 failures and 13 errors.
  - `timeline-handlers-test`: 13 failures.
  - `inspector-test`: 2 failures.
- **The P1.1 pins:**
  - `persistent-test`'s round-trip and replay-shapes tests pass, and the open sweep passes. Both were green on the old code, and still are.
  - `effects-pin-test`, `replay-test/replay-golden-test` and `rig-shows-test` pass.
  - `replay-show-frames-golden-test` passes through every step. Its golden was never re-recorded.
- **Unit, one run of 28 namespaces:** 740 tests, 0 failures. They are automation, effects, effects-pin, playback, replay, frame-service, show-clock-replay, show-clock, model, layout, recording, recording-spans, recording-property, persistent, open-sweep, rig-shows, gesture, canvas-input, drop, inspector, the recording view, timeline-handlers, shows-handlers, takes, takes-pin, comments, docs and subs.
- **Walks, default seeds:** takes-walk, recording-walk and transport-walk are green.
- **TestFX headless:** `timeline-editor-test`, `timeline-toolbar-test`, `timeline-record-test`, `timeline-visual-test` and `timeline-automation-test` pass (75 tests, 0 failures).
- **Lint:** `clj -M:kondo --lint src test scripts --parallel --fail-level warning`: 0 errors, 0 warnings.
- **Reflection:** `clj -M:mac-arm:reflection` passed, every file at its baseline count.
- **Not run (integrator):** the full unit, UI and dev-mode suites, the 200-seed sweeps, `^:timing` tests and CI.

## Speed (allocation scorecard, macOS arm64, bytes per call)

| metric | before (f863c698) | engine (`616cf164`) | after (`5c746112`) |
|---|---|---|---|
| chain-1fx | 113,610 | 113,610 | 113,610 |
| tick-show-plain | 616,581 | 691,652 (+12.1 %) | 220,527 |
| tick-show-param-curves (NEW) | — | 807,918 | 325,885 |
| tick-show-takes | 640,331 | 715,404 | 244,284 |
| tick-recording | 774,014 | 830,157 | 476,911 |
| tick-capture | 616,580 | 691,653 | 220,529 |
| tick-show | 731,892 | 732,220 | 732,245 |

- **Why the engine commit costs more:** `clip-timing-ctx` puts `:clip-own-beats` on every clip's context, and `render-frames` made a context for each of the 200 playing clips, then dropped the 196 not at the beat. That cost about 75 KB per tick, inside the band.
- **What `5c746112` does:** it asks `model/active-at?` before making the context, with the same beat `render-item-tree-by-zone` uses, so what is drawn doesn't change. The goldens stay green.
- **Baselines:** the five lower baselines are in `scorecard.edn`. `tick-show-param-curves` has its own row, with an envelope on two tracks' clips and a `:param` curve on a third track's Scale.

## Frames (contact sheets of `recorded-show.edn` on the rig-shows rig, beats 8, 10, 12, 15)

- Before, at `f863c698` with the P1.1 fixture: `debug-output/param-automation-before.png`. At every beat the circle is at X scale 1.0; at beat 8 the sheet is dark in both.
- After: `debug-output/param-automation-after.png`.
  - The circle's width follows the envelope: 1.25 at 10, 2.0 at 12 and 0.875 at 15 (§7.3).
  - At 12, Laser 2's sent row is clipped by its smaller safety zone, as it would be for 2.0 set by hand.
  - The hue curve doesn't show, because the circle is white.
- Editor screenshots from a headless probe: `debug-output/pa-envelope.png` (the envelope row lit over its clip, grey and hatched elsewhere, with its header) and `debug-output/pa-curve.png` (the curve lane with the owner's card).
- `debug-output/` is gitignored, so the integrator has to make these again to see them.

## Deviations, and why

- **Op shape.** A point op names its edit: `:edit :add :point [b v]`, `:edit :move :index i :point [b v]`, or `:edit :remove :index i`. It doesn't carry every point (`:points`) as §6 lists. The model has to know which point moved to keep it between its neighbours (§7.6), and one op stays one undo step.
- **`:add-param-curve`'s `:value`** is in the parameter's own units; the model maps it onto 0..1. The handler reads the spec and the start value from the effect registry (`effects/number-specs`, `reg/get-static-value`, or the first keyframe), as `:timeline/add-preset-to-track` reads its defaults. It doesn't read `[:backend :registries :effects]`.
- **`with-envelope-row [rows cue edit]`** has no `label` argument. Layout makes the label and the row's `:spec` itself, as it does for curve rows, so the header and the readout read them from the row. The canvas value carries no `:param-specs`.
- **`track-effect-owners`** is in `timeline.model`, not `automation`. It needs `model/track-group?`, and `automation` must not require the model.
- **The zone stage, in `automation/number-specs`,** is read from `:category :zone`. A descriptor has no functions, and the menu reads descriptors. Today the two zone effects are the only `:zone` ones.
- **Header text** uses the effect's own labels, so it reads "Clip · Scale · X Scale". The plan wrote "X scale".
- **A curve track's header** shows its lane label instead of a renamable name, and has no target chip and no arm.
- **`:timeline/edit-envelope`** also selects its clip, so the rule "kept while the selection stays #{clip}" holds from the start.
- **A click on a selected curve item's body adds a point**, and a drag still moves it. §7.8 lists only the drag, but the lane is lit everywhere (§7.7), so the body is editable too.
- **A point added left of a curve's start** is clamped to its own beat 0. The curve doesn't grow to the left in P1.
- **The hook already honours `:automation-off`**, as §4's P1 list says. Nothing writes it yet (P2.5).
- **The open-sweep show:** there's no separate `timeline`-helper show. `recorded-show.edn` is swept already and now holds both kinds; the sweep asserts their paths.

## What's left

- **P2**, as planned: orphans, lane reuse, draw mode, the driven indicator, Q1's override and Re-Enable, and drawn fader curves.
- **For the integrator:** the full gate, and a fresh look at the contact sheets.
- Nothing needs hardware.
