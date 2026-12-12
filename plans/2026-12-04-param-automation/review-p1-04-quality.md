# Review P1 — structure / quality lens (reviewer 04)

Branch `param-automation/integration` (origin/master c41d81cb + param-automation/p1). Read-only. Ran: kondo on the diff's files (0 errors, 0 warnings), `clj -M:callgraph dead`, `clj -M:mac-arm:test -n laser-show.comments-test` (9 tests, 0 failures).

Checks that don't apply here: decide-and-act (the handlers are small three-way conds), threads. No src file is newly pushed past 1,000 lines. `timeline/model.clj` grows from 1405 to 1505, `subs.clj` from 2676 to 2683 and `recording.clj` from 1747 to 1748; all three were over 1,000 already.

## Findings, most severe first

1. **should-fix: two copies of the static-value reader disagree** (check 2/4). Read. `layout.clj:224` reads `(if (number? p) p (:default spec))`; `events/handlers/timeline.clj:231` `start-value` reads the enabled keyframe first, then `reg/get-static-value`. For a modulated or keyframed param, the dashed "own value" line on the envelope row and the start value of a new curve are different numbers. A `##NaN` param passes `number?` and gives a NaN y in `value-y`. Fix: one `automation/static-value [fx k spec]` that does the keyframe, then `get-static-value`, then `cue-timing/finite`, used at both sites.
2. **should-fix: the hold rule's "which curve governs beat" is written 4 times, and one copy disagrees** (check 2). Read. `gesture.clj:81` governing-curve, `draw.clj:259` draw-curve-lane!, `replay.clj:384` param-values-at, `handlers/timeline.clj:239` covering-curve. The handler copy falls back to the *last* curve by start, where the hold rule takes the earliest. With the cursor before the first curve, Automate selects a different curve than the one that drives the output. Fix: `automation/governing [items beat]`, used by gesture, draw and the handler. Replay can keep its sorted-entries loop, but cite the same rule.
3. **should-fix: the "clip → top-level effect → number spec" lookup is copied 3 times** (check 2). Read. `handlers/timeline.clj:109` envelope-effect, `model.clj:1197` set-envelope, `layout.clj:179` with-envelope-row. The three agree today. `contains? (effects/number-specs (:effect-id …)) k` also appears at 6 sites, including `replay.clj:361` and add-param-curve. Fix: a public `model/envelope-effect [cue clip-id effect-id k]` (or one in automation that takes the clip) that the handler and layout call.
4. **should-fix: the "not a curve track" guard is copied** (check 2). Read. `model.clj:769` checks it twice, `model.clj:1288` twice, and insert-track once, all next to `leaf-track-ids`. Fix: a `clip-track-ids` helper (leaf and not `curve-track?`) used by move-clips, set-clip-track and insert-track.
5. **should-fix: layering, `animation.effects` now requires `timeline.automation`** (`effects.clj:38`). Read. `automation.clj:13-14`'s docstring explains where code sits by the require cycle ("requires no timeline.model … the model requires effects"). This is also why `track-effect-owners` sits in model (the deviation). The split follows the cycle, not the subject. Fix (plan item): move `finite-point?`, `value-at`, `scaled`, `unscaled` and `number-specs` into an animation-level ns that effects requires. timeline.automation keeps the edits, windows and names and can then require model, so owners can move into it.
6. **should-fix: the zone-category check is copied** (check 2). Read. `automation.clj:146` zone-category? and `drop.clj:24` zone-effect? agree. Fix: one public predicate next to the effect registry.
7. **should-fix: a test reaches a private fn** (check 8). Read. `effects_test.clj:736` calls `#'effects/automated`. Fix: make it public with a docstring as the classifier (its table test is the right shape), or test it through `make-effect-transducer`.
8. **nit: "is this a :param curve" is read 4 ways**: `model.clj:1212` uses `map?`, `automation.clj:104` `contains?`, `automation.clj:250` is truthy, and `replay.clj` destructures. Fix: `automation/param-curve?`.
9. **nit: `layout.clj:221`** writes `(- start (takes/clip-offset clip))`; that is `takes/origin`.
10. **nit: dead export.** Ran. `draw.clj:190 draw-point-handles!` is public but only called inside its own ns. Make it `defn-` and drop the docstring.
11. **nit: formatting.** Read. In `canvas_input.clj:95` the `cond->` body under `when-not` isn't indented. `device_chain.clj:88` has the same problem in the `filterv some?` vector. Docstring lines run past 120 columns at `show_time.clj:614`, `playback.clj:59-61` and canvas_input's on-key docstring.
12. **nit: derived value computed in a view.** `device_chain.clj:54` calls `layout/clip-shown?` (builds `layout/rows` for the whole tree) per card per render; make it a `subs` fn.
13. **nit:** `add-param-curve` uses `(not (number? value))` where `cue-timing/finite` is the convention. apply-op's `finite-numbers?` already refuses a NaN `:value`, so it does no harm. `(or track-id (random-uuid))` follows model's existing op idiom, so it is fine.

## Deviations (as-built)
They are sound: the `:edit` op shape, the param-unit `:value`, layout owning the label and spec, edit-envelope selecting its clip, click-to-add, clamping to beat 0, and `:automation-off` honoured ahead of P2.5. The `track-effect-owners` placement is forced by finding 5. Reading the zone stage from `:category` is fine, but it duplicates drop's check (finding 6).

## Copies, grouped
- static value: layout:224, handler:231 (disagree)
- governing curve: gesture:81, draw:259, replay:384, handler:239 (handler disagrees)
- envelope lookup: handler:109, model:1197, layout:179
- curve-track guard: model:769, model:1288, insert-track
- zone category: automation:146, drop:24
- param-curve?: model:1212, automation:104 and :250, replay:361

VERDICT: land after fixes (1–4 small; 5 may be a plan item)
