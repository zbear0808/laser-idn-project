# Review P2 (03): structure across the diff (quality-review lens)

Tree: `param-automation/p2-integration` at `31580044`, `git diff origin/master...HEAD`. Read the whole src diff. Ran: kondo on the touched src files (0/0); `clj -M:callgraph dead` (nothing new dead in the touched files); `-n laser-show.comments-test -n laser-show.timeline.automation-test -n laser-show.animation.param-curves-test`: 20 tests, 820 assertions, 0 failures.

## Findings

1. **blocker: a stray 37 KB PNG named `on` at the repo root** (added in `6b1e7011`). It looks like a screenshot whose output path went wrong (`... on`). It isn't gitignored and nothing uses it. Fix: `git rm on` on the branch. *Ran* (`file on`, `git show --stat 6b1e7011`).

2. **should-fix (check 2, copy): the "is this edit in a show" decision is written four ways.**
   - `events/handlers/chain/core.clj:27` uses `#{:timeline-items :timeline-tracks}` and `shows/cue-path`. That path also resolves a grid cell's `[col row]`.
   - `views/components/modulator_param_control.clj:297` uses the same set with `shows/key-show-id`, which gives nil for a grid key.
   - `animation/chain_paths.clj:29` already maps the domain to its path.
   - `chain/helpers.clj:40` and `effect_parameter_editor.clj:41` each have their own set.

   Today the handler and the view agree only because the timeline editor opens shows alone. The owner's rule says the grid never overrides, so one helper should own it, e.g. `chain-paths/show-cue-path domain entity-key`, which returns nil outside a show and is used by both sites. *Read*

3. **should-fix (check 6): feature logic in a shared view.**
   - `modulator_param_control.clj` is used by grid, preset and calibration editors. It now requires `timeline.model`, `timeline.automation`, `timeline.shows` and `show-time`.
   - It computes `model/playing-items` in render (`:340`), once per driven row and without memoising.
   - Fix: add `subs/param-automation-readout show-id` that returns `{:playing :play-key :cursor-beat}`. The control then reads one value and drops those requires. *Read*

4. **should-fix (check 2): a second walker over a cue's effects.**
   - `timeline/automation.clj:299-333` (`update-effects`, `update-tracks-effects`, `update-every-effect`, `every-effect`) walks the effects again, beside `normal-item`/`normal-effect` (`:80-130`), which already walk items, tracks and groups.
   - The two disagree: `normal-item` goes into a group clip's children, `every-effect` doesn't.
   - `layout.clj:134` builds a fake cue `{:tracks tracks}` to reach `off-keys`.
   - Fix: one `map-effects`/`effects-of` pair in `automation`, used by normal form and by the override fns. *Read*

5. **should-fix (check 2): `add-fader-curve` copies `add-param-curve`'s steps** (`model.clj:1300` vs `:1278`): add-track, then `:curve-of`, then `move-items :after`, then conj an `:automation` item with `max min-curve-length effective-length`. Fix: a private `with-curve-track cue track-id name curve-of after-id item` used by both. *Read*

6. **should-fix (check 2): "the spec of a curve's param" is looked up the same way at four sites:** `(get (effects/number-specs (:effect-id (get owners e))) k)`.
   - `model.clj:548` (new, in `drop-orphan-curves`)
   - `model.clj:1281`
   - `events/handlers/timeline.clj:238`
   - `layout.clj:79`/`:99`

   Fix: one `model/curve-param-spec owners param`. *Read*

7. **nit: `timeline_editor.clj:525` has a stray, mis-indented `:overridden?` in the canvas `:value`.** No canvas code reads it; only the toolbar does (`:469`). Delete it. *Ran* (grep)

8. **nit: the start value of each fader slot is decided in the view** (`header.clj:125`, `(if (= :slider-1 slot) 1.0 0.0)`). Give it once, beside `automation/fader-slots`.

9. **nit: three small copies.**
   - `with-point` (`automation.clj:210`) swaps `param-curves`' binary search for a linear `take-while` that does the same job.
   - The readout formatters `readout-text` (`mpc:316`) and `draw.clj` `readout-label` format a scaled value two different ways.
   - The lit Re-Enable toggle is built separately in `header.clj:271` and `toolbar.clj:409`.

## Checks that pass
- **Step 2.0 is done.** `animation/effects.clj` no longer requires anything under `timeline.*`. `animation.param-curves` is pure: it requires only `cue-timing`, and `value-at` doesn't allocate.
- **The override hook is small.** It is one fn plus one call site, and the decision itself lives in `automation/override-edited`.
- No file crosses 1,000 lines. `model` (1522→1581), `subs` (2444→2459) and `recording` were already over. No comments or private docstrings were added (comments-test is green). There are no new `or` defaults beyond the model-minted ids in `add-fader-curve`, which follow `add-clip`; that is acceptable, because the menu's op is built at render time.

## Deviations (as-built-p2.md)
- **Accepted:**
  - 2.0: `automation` requires `effects`, and `drop-orphan-curves` stays in the model.
  - 2.1: any curve that drives nothing is an orphan.
  - 2.3
  - 2.4: the readout subscribes rather than taking a prop, but see #3.
  - 2.5: the diff is taken over `:params`.
  - The toolbar's Re-Enable shows only while something is overridden.
  - The new colour `tl-auto-off-curve`.
  - The C-4.3 fixture uses Y scale.
  - 2.6
- **Owner question, not structure:** `:keyframe/*` edits don't override. Under "a hand edit … switches its automation off", a keyframe edit of an automated key is a hand edit, but it's silent while the curve wins.

## Copies, grouped
- Show-domain test: chain/core:27, mpc:297, chain_paths:29, helpers:40, effect_parameter_editor:41.
- Effect-tree walk: automation `normal-*` vs `update-every-effect`/`every-effect`.
- Curve-track creation: model add-param-curve vs add-fader-curve.
- Curve param spec: model:548, model:1281, handlers/timeline:238, layout:79.

VERDICT: land after fixes. #1 must go; #2–#6 should be fixed before the land or tracked in a plan.
