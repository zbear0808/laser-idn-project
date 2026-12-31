# Effects after Warp, Clip or Decimate get the frame's real point count

**Status:** Ready (2026-12-30)   **Last verified against:** `b24dbffcf`
**Depends on:** none   **Supersedes:** none   **Related findings:** `plans/2026-12-30-tech-debt-sweep/05-animation-routing.md` #1, its `verify-d.md` § 05 #1, item 2.5, D8 (★ A: fix it, with the safety stage's full checks)

## Start here

One phase, one lane (`tech-debt-phase2/points`), size M: about 40 changed lines in `animation/effects.clj`, and more work in the checks than in the code. **Next is** § 4. There are no open questions.

A calibration chain runs through this code, so § 9 (the safety gate) is part of the work. Paths are under `src/laser_show/` unless they start with `test/`.

## 1. Current behaviour

- A chain reads its point count once, from the frame it is given: `animation/effects.clj:510` (`run-chain`) calls `frame-context` (`:311`), and `effect-stages` (`:422`) makes every stage from that before any runs.
- Two things read the count: `make-param-resolver` (`:656`), for Point Index, a Spread across Points and point-index keyframes, and Trace Fade (`animation/effects/intensity.clj:73`).
- Six effects change it: Warp (`animation/effects/shape.clj:234`), Clip (`:551`), Decimate (`animation/effects/points.clj`), and Lens, Scanner Geometry and Grid Warp (`animation/effects/calibration.clj:87`). All are frame-ops; a kernel can't change it.
- Warp recounts for its own handles (`shape.clj:223`), and nothing recounts for the effects after it.

*Ran* at `b24dbffcf`: 13-point square, 128-point circle, Intensity on Point Index 0 to 1. "Fixed" equals one chain per effect, bit for bit, in every row.

| Chain | Points after | Today | Fixed |
|---|---|---|---|
| Warp, Intensity | 54 | 42 points at 1.0 | 1 point at 1.0 |
| Warp, Trace Fade | 54 | 11 lit | 48 lit |
| Decimate, Intensity | 50 | last point at 0.386 | last point at 1.0 |
| Clip, Intensity | 17 | differs from separate chains | equal |
| Warp, Clip, Intensity, Trace Fade | 58 | 5 lit | 15 lit |
| Grid Warp, Corner Pin on Point Index, through `multi_engine`'s `run-chain` | 54 | differs, and counts as clean | equal |

Over 20,000 random chains of 2 to 4 effects, 293 differ from one chain per effect today, and none with the fix.

## 2. Root cause

The count changes along a chain, but the chain treats it as a constant.

## 3. Reuse / extend

| Existing (`animation/effects.clj`) | How it's used |
|---|---|
| `make-effect-stage` (`:401`) | Called again with the new count. **Not edited.** It already reports why an effect can't be made, and its params come from the setup cache |
| `chain-stages` (`:475`), `run-end`, `run-of` (`:448`, `:454`) | As they are |
| `apply-pairs-one-by-one` (`:488`), the fallback after a throw | It names the effect that failed. It gets the frame context |
| `note-failed!` (`:484`), `:clean?` in `run-chain` (`:510`) | As they are: a throw already leaves `:clean?` false |

## 4. Changes

**`laser-show.animation.effects`** (existing), private fns only:

- **`run-stages`** (`:461`) takes `[frame pairs frame-ctx clamp-final?]`, the pairs being made for `frame`'s count. It runs `(chain-stages pairs clamp-final?)` as now. After a frame-op with a stage still to run, it compares `frame/n` of the result with `:point-count`:
  - equal: carry on, with nothing made or allocated;
  - different: remake the pairs after that op for the new count, and run the rest with them.
- **NEW `remade [pair frame-ctx]`**: the pair with its stage made again. One that is already `failed-to-build` stays so. An `unknown-effect` becomes `failed-to-build`: `run-end` never gets past a stage with neither `:op` nor `:kernel`, so letting the sentinel through would hang the show clock.
- **NEW `pairs-after [pairs k]`**: the pairs after the `k`th one that has a stage. `chain-stages` drops the pairs without one, so indices don't match. Only called when the count changed.
- **In `run-stages`, a pair that was made before and can't be remade throws** `"<effect name> couldn't be made for <n> points"`. That goes to the existing `catch` in `run-chain`.
- **`apply-pairs-one-by-one`** takes `frame-ctx`. Inside its `try`, a pair whose frame has another count goes through `remade`. If that fails, it takes the branch a pair that couldn't be made takes today: noted as failed, frame unchanged. It must not throw there, or the `catch` would replace the reported cause with the generic sentence.
- **`run-chain`**: its two calls pass `frame-ctx`. Its `facts`, the unknown-effect check before anything runs, and the final clamp stay.

**`laser-show.animation.effects.points`**: the docstring's "A per-point modulator after it reads the count from before" goes.

**Safety stage:** the item touched is `chain-run`'s `:clean?`. Its meaning stays (false when an effect is unknown, can't be made or throws), and "can't be made" now includes "for the count it meets". `scripts/check-trailers` matches these hunks, so the commit carries `Safety-reviewed:`. No limit, stage order or expected value of a safety test changes, and the safety zone still runs last.

### What the user would notice

| | Before | After |
|---|---|---|
| Point Index, Spread across Points or Trace Fade after a count-changing effect in one chain | wrong along the shape | right, as in separate chains |
| A laser whose calibration has such a chain | drawn with the wrong values, no error | drawn with the right ones |
| A show's effect that can't be made for the new count | not noticed | skipped, the others drawn, its error reported |
| A calibration's effect that can't be made for the new count | not noticed | laser dark: "Its calibration failed at <name>, so it stays dark" |

No built-in effect is known to fail only for some counts: the last two rows are for a future one.

**Shipped content** (*Ran*: every cue and show in the default show and the 19 examples, 33 beats each): five cues have an effect after a count-changing one, and one changes. That is `cones-1`, cue `…0bb9`, slot [3 1] (Clip, then Set Color on Point Index): 23 of 33 beats, at worst 16 of 133 points at beat 5.25, where a colour edge moves. No example effect bank has such a chain.

## 5. When a stage can't be remade

| Case | A show | A calibration |
|---|---|---|
| Throws every time for the new count | The one-by-one run skips it; the others get their real counts; `[:effect id]` keeps the real cause | `:clean?` false, `:failed` names it: dark |
| Throws once, then works | Drawn by the one-by-one run | `:clean?` false, `:error` is the `run-stages` sentence: dark for that frame |
| Couldn't be made for the first count | Skipped, as today, and not tried again | Dark, as today |
| No longer registered | Skipped that tick; the next gives `[]` | Dark, "uses an effect this version doesn't have" |
| Unknown from the start | `[]` before anything runs, as today | Dark, as today |

*Ran*: rows 1, 2 and 5, with a stub effect.

## 6. Cost

*Ran*: bytes a call, 1,000 points, escape analysis off.

| Chain | Today | This plan | A closure and count on each stage (`verify-d`'s fix) |
|---|---|---|---|
| Three effects at rest | 2,201 | 2,201 | 3,769 |
| Four effects | 42,577 | 42,577 | 44,529 |
| Clip last | 43,793 | 43,793 | 44,585 |
| Lens that adds no point, then two | 83,057 | 83,057 | 84,609 |
| Clip, then two | 84,625 | 86,097 | 86,177 |
| Clip, then two that read the count | 85,105 | 87,057 | 86,657 |

A chain whose count never changes pays one integer comparison after each frame-op that isn't last. `verify-d`'s version works, but it adds about 500 B an effect to every chain and would fail `:chain-3fx-identity` (its limit is 115 %). The time cost is *unverified* until § 9.

## 7. Invariants

- A chain draws, bit for bit, what its effects draw in one chain each (with no `:clamp-after? false`, which moves the clamp on purpose).
- A stage only runs on a frame with the count it was made for.
- No count change: no stage made twice, no allocation.
- An effect that fails for any count it meets makes `:clean?` false.

## 8. Tests

| Test | Change |
|---|---|
| `registry-property-test/every-chain-keeps-its-output-in-range-test` | `chain-problem` also checks the first invariant, by `points/frame-bits`, on the chain with its `:clamp-after?` flags removed. Only about 1.5 % of random chains show the bug, so the generator starts some with a count-changing effect and ends them with one that reads the count, until **each default seed is red on the old code** |
| `calibration-dark-test/a-calibration-effect-that-fails-darkens-the-laser-test` | Row "one that can't be made for the count before it". Two stubs join `failing-effects`: a frame-op giving a fixed 7-point frame, and a kernel whose factory throws at 7. The `failing-reasons` check then proves the real cause is kept |
| `effects-static-test/chain-run-says-how-it-ran-test` | Rows for § 5's 1, 2 and 4. Row 4's op removes the later effect from the registry; it hangs if the sentinel gets through, so run it with a timeout |
| `effects-bits-test/effects-bit-for-bit-test` | Golden `[:chain :decimate-then-move]` changes, and **only** that group (*Ran*). Re-record with `record-frames-golden!` in the fix's commit. It is recorded and checked on arm64 only |
| `perf/scorecard-test` | NEW metric `:chain-recount`: Clip, then Intensity on Point Index |

Expected to stay green unedited: `effects-pin-test`, `effects-kernel-test`, `effects-test`, `test-pattern-ceiling-test`, `multi-engine-test`, `chain-cache-test`, `chain-cache-walk-test`, `sent-frames-golden-test`. I ran these with the fix patched in, and all passed. (In one 2 GB run the bits test ran out of memory and a pin test failed after it; both ran normally at 6 GB.)

**Commits:** (1) `:chain-recount` and its baseline on the old code; (2) the fix, its tests, the golden, the new baseline with its reason, and the docstring; (3) the skill's text; (4) its `Sync:` line.

## 9. The safety gate, before it lands

1. **Model:** run `clj -M:tlc .agents/skills/verify-safety-stage`; it must exit 0. **The model needs no change:** `EditChain` already has "an effect that fails (as it's made, or at a point)", and a failure on some frames only is in its "Left out" list. In `SKILL.md`, add to that entry that an effect may fail only for the count an earlier one leaves, and add `run-stages` to `Covers`. `Sync:` is current at `b24dbffcf`; move it in its own commit.
2. **Break it once, uncommitted:** make `run-stages` drop a pair it can't remake instead of throwing. The new `calibration-dark-test` row must go red. This is the model's recorded break "a failing effect skipped" (P2c, P2d).
3. **Reviewers**, one lens each:
   - correctness: indices past dropped pairs, groups, several count changes in one chain, the deferred clamp;
   - light somewhere new: a calibration's Corner Pin or colour curve now gets other values; are the zone, the pattern's ceiling and the sanitizer still after it?
   - failure and going dark: every row of § 5, a nil, `[]` or non-Frame result in mid-chain, and reports switched off;
   - concurrency: the show clock and each projector's thread share the setup cache and registry; a stage with scratch arrays must stay on its thread;
   - structure, with the `quality-review` skill.
4. **Scorecard**, before and after (`clj -M:<platform>:test scorecard`): `:chain-1fx`, `:chain-4fx`, `:chain-3fx-identity`, `:clip`, `:calibration` and `:projector-frame-pin` unchanged to the byte; `:chain-recount` up by about 2 %.
5. **Timing probe**, by the integrator with no lane running, naming the machine and its load: `projector-frame` (each projector's thread, every frame) on 1,000 points, old and new alternating, at least five runs each, median and p99. Chains: the default calibration, a Corner Pin, Grid Warp then Corner Pin, Grid Warp then Corner Pin on Point Index. The first two must be within the runs' own spread; report the others.
6. **Contact sheets**, before and after, both read and named in the as-built note: `cones-1` slot [3 1] at beats 4 to 6 in steps of 0.25 (at 0 to 4 the change is hard to see), and a made-up laser with Grid Warp then Corner Pin on Point Index, with `:stages [:render :calibrated :sent]`.
7. **Sweeps**, by the integrator: `EFFECT_FUZZ_SEEDS=200`, `CEILING_FUZZ_SEEDS=200`, `CHAIN_CACHE_FUZZ_SEEDS=200`.

## 10. Out of scope, alternatives, ownership

- **Remaking only the effects that read the count:** each would have to declare it, and one that forgot would bring this bug back unseen. It would save about 2 % of the bytes on chains whose count changed.
- **Building stages one at a time as the chain runs:** the unknown-effect check needs all of them first.
- **Warp's own recount** (`shape.clj:223`) stays: it adds points inside its own op.
- **What could go wrong:** several count-changing effects in one chain remake the later ones each time. That is bounded by the chain's length, and only such chains pay.
- **State, events, saved files:** none change. Refactor in place.
- **Owns:** `animation/effects.clj`, `animation/effects/points.clj` (docstring), the tests in § 8, `test/laser_show/perf/scorecard.edn`, `verify-safety-stage/SKILL.md`. No other batch 1 plan written so far names these, and no unmerged remote branch changes `effects.clj`. `03-errors.md` owns `backend/output_errors.clj`; this plan only calls it.
