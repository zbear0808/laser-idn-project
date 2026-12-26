# Lane 02: the effect chain and modulators, per item per tick

Reviewer report, read-only, at `48f07a97` (branch `tick-cost-review/review`). I timed nothing. The gains come from the brief's profile (`cpu-collapsed.txt`, `alloc-collapsed.txt`, the stage probe at 200 lasers), so each is *unverified* until its probe in §4 runs. I ran one count, described below; nothing else.

**How samples become milliseconds:** outside "other", 51.6 k samples cover 23.16 ms a tick, so 1 k samples ≈ 0.45 ms a tick. As a cross-check, the tick's own 16,981 samples × 0.45 µs come to 7.6 ms, against the 8.2 ms median.

**The count** (`~/scratch-tick-review/count.clj`, `clj -M:mac-arm:dev`): one `generate-frames-by-zone` of the stress cue (200 items, each a 500-point circle with a `:rotation` whose angle is a `:sine`):
- 200 `apply-effect-chain` calls, 100,200 points in;
- 200 `mod/make-context` calls;
- **1** distinct `timing-ctx` object across all 200 calls.

## 1. Summary

The effect chain is about **3.5 ms of the 8.2 ms tick (≈ 43%)** and **39% of all bytes allocated** in the probe. That is 6,053 samples under `apply-item-effects`, plus about 1,959 `[unknown_Java];dcos|dsin` samples, which are almost certainly rotation's per-point trig (see F1).

Where the 3.5 ms goes:

| Part | Samples | ms a tick |
|---|---|---|
| Per-point rotation work, without the trig | 2,734 | 1.23 |
| Rotation's trig | 1,959 | 0.88 |
| The `into []` transient build of each item's output vector | 2,051 | 0.92 |
| Per-item setup: params, modulator, contexts | ~950 | 0.43 |
| `apply-item-effects` and `guarded-chain` outside the chain | 83 | 0.04 |

Per point, rotation allocates a new vector, its `Object[5]` and 2 Doubles, about 112 B. That is about 11 MB a tick, about 670 MB/s.

The cuts that keep the data shape save about **1.1–1.3 ms a tick** in this scenario: F1 0.88, F2 0.08, F3 0.2. In a real show with multi-effect chains, F5, F6 and F7 matter more: they remove (k−1) of k allocations per point in a k-effect chain, and all of an effect's work when its value is a no-op. Removing most of the rest (≈ 2.6 ms and the 11 MB) needs a new frame representation (L3), which is an owner decision.

## 2. The last review's findings in this lane (`plans/2026-12-18-stress-200/01-render.md`)

- **R3, rotation computes cos and sin per point: open.** `shape.clj:114-127` is unchanged. The size is now measured at about 0.88 ms rather than the estimated 1–2 ms (F1).
- **R4, the per-item chain rebuild: open, but smaller than estimated.** The whole per-item setup is 844 samples, about 0.38 ms a tick (1.9 µs an item), not 0.5–1.5 ms. About half of it can be cut (F2, F3).
- **R7, colours re-boxed per point:** belongs to lane 01 (generators). The chain itself keeps colour Doubles shared: `update-point-xy` passes `(pt R)`, `(pt G)` and `(pt B)` on.

## 3. Findings

### F1. Rotation runs `toRadians`, `cos` and `sin` for every point, though its angle is one number a frame. **High**, Read and Ran

- **Where:** `animation/effects/shape.clj:114-127` (`rotation-xf`).
- **Cause:** the `:sine` angle without `:spread` resolves to a `ConstantNumber` once a frame (`effects.clj:469-471`; `config-requires-per-point?` is false). The per-point fn still calls `(Math/cos radians)` and `(Math/sin radians)` for each of the 100 k points: 200 k native trig calls a tick.
- **Cost:** `[unknown_Java];dcos` plus `dsin` is 1,959 samples, about 0.88 ms a tick. The generator makes the same number of trig calls, and its trig, which has a full stack, is 1,808 samples. No other code in the probe calls trig per point, so the unwalkable samples are rotation's.
- **Fix:** do what `corner-pin-xf` already does (`shape.clj:187`): when `(instance? ConstantNumber get-angle)`, compute `cos-a` and `sin-a` once in `rotation-xf` and close over them in a second `map-points` fn. Keep the current fn for per-point angles.
- **Bytes:** identical. It is the same expression on the same double, and `laser-show.idn.reference-test` is unaffected.
- **Risk:** very low.

### F2. `mod/make-context` builds the same 12-key hash map for every item, from one timing context. **Medium**, Ran

- **Where:** `effects.clj:256-261` (`frame-context` makes a fresh `(delay (mod/make-context timing-ctx))` and a `base-ctx` delay per chain call); `modulation.clj:28-40`.
- **Cost:** the count above shows 200 `make-context` calls on 1 shared `timing-ctx` per tick. `frame_context` is 187 samples, about 0.08 ms a tick. It is also 0.62% of all allocation: 2 `Delay` objects, each with a `ReentrantLock`, plus a 12-key `PersistentHashMap` per item.
- **Fix:** build the mod context once per distinct timing-ctx. A shape that can't go stale: `render-frames` (`frame_service.clj:390`) assocs `::mod-ctx [timing-ctx (delay (mod/make-context timing-ctx))]` into the context it passes down. `frame-context` uses that delay only when `(identical? source timing-ctx)`.
  - Any later `assoc` (clip-timing-ctx, `:window-beats`, a look's ctx) makes a new map. The check then misses, and the context is rebuilt, so it is never stale.
  - The base-ctx stays per item, since it carries `:point-count`, but it can build from the shared one with one `assoc` rather than a `merge`.
- **Risk:** low.

### F3. The per-item setup re-derives static facts every tick (R4, narrowed). **Low–Medium**, Read

- **Where:** `effects.clj:270-300` (`make-effect-transducer`); `:101-111` (`in-declared-ranges`, which assocs `::bounds` each tick); `:96-99` (`merge-with-defaults`: a `get-effect`, an atom deref and a merge); `:233-238` (`report-nan-param!` walks the nested params); `modulation.clj:152-156` (`with-defaults`: a reduce-kv of about 8 assocs onto the registry defaults); `:158-168` (`knobbed?`, called twice, in `make-param-resolver` and in `with-knobs`); `modulator-config?`, called 4 times per param per tick.
- **Cost (samples):** `with-defaults` 110, `knobbed?` 88, `in-declared-ranges` 71, `report-nan-param!` 67, `modulator-config?` 58, `merge-with-defaults` 26. That is about 420 samples, about 0.19 ms a tick at 200 item-effects (≈ 1 µs each). The wave itself (`base-phase`, `wave-shape`, `point-offset`) is only about 45 samples.
- **Fix:** a per-instance cache, keyed on `identical?` effect instance and effect def. It holds the bounded, defaulted config and the merged static params, and whether the instance has a NaN.
  - Per tick, only `automated` (when `:param-automation` or `:clip-own-beats` is set, skip the cache) and the wave's evaluation run.
  - Where it lives: like `:routing-cache`, in `show-time/!runtime`, or a weak identity map inside `effects`.
  - Keep the NaN report per tick from the cached answer: `report!` and `ok!` are cheap, while the walk isn't.
- **Risk:** low–medium. It must miss on an edit, which it does because the instance stops being `identical?`. It must keep reporting the NaN while the instance plays.

### F4. Every output point is `conj!`-ed into a fresh transient vector: 0.92 ms a tick. **Medium (design)**, Read

- **Where:** `effects.clj:371` (`(into [] (compose-pairs …) frame)`).
- **Cost:** 2,051 samples under `into`, excluding the rotation and setup frames: `TransientVector.conj` 641, `ensureEditable` 607, `conj!` 438, `PersistentVector.reduce` 151. That is about 9 ns a point for the vector tree build alone, as much as rotation's math.
- **Fix in the current shape:** none cheap. `vec` of an `Object[]` over 32 long conj!es too.
- **Options:**
  - A read-only frame `deftype` over `Object[]`, implementing `IPersistentVector`, `Indexed`, `IReduceInit` and `Counted`, so a map-only chain fills an array of known size n (L4).
  - The primitive frame (L3).
- **Coupling:** lane 01's generator cache (R1) removes the generator's own build. Fusing the generator into the chain (one `into` for both) saves the same, but only without R1.

### F5. A chain of k point effects allocates k points per point. **Medium (High for real shows)**, Read

- **Where:** `effects.clj:332-334` (`compose-pairs` comps the transducers), and each effect's `map-points` fn ending in `t/update-point-xy` (`types.clj:83-90`) or `t/update-point-rgb` (`:99-103`).
- **Cost:** each stage makes a new vector, an `Object[5]` and 2–3 Doubles, about 112–128 B, and re-reads the point through `IFn.invoke` → `nth` → `arrayFor`. Rotation's per-point work without the trig is 2,734 samples per 100 k points, about 12 ns a point-effect. Of that:
  - `update-point-xy` self: 37%;
  - `PersistentVector.arrayFor`: 11%;
  - `Tuple.create`: 9%;
  - `RT.doubleCast`: 8%.

  For a real show with 20 items × 1 k points × 4 effects, that is about 80 k point-effects: about 1 ms a tick and about 9 MB a tick, where one allocation a point would do.
- **Fix:** an optional `:point-kernel` in the effect definition, `(fn [^doubles io ^long idx])` over a `double[5]` x y r g b. Each kernel applies its own clamp exactly as `update-point-xy` or `unit-box` does, so the values are bit-identical.
  - When every pair of a chain has a kernel, `apply-effect-chain` makes one pass: it reads the point once, runs each kernel, and writes one `[x y r g b]`, sharing the input's colour Doubles when no colour kernel ran.
  - Otherwise it keeps today's path, so add-on effects stay as they are.
  - The `catch` fallback to `apply-pairs-one-by-one` is kept. `warp/point-xf` (`warp.clj:15-32`) already holds the io pattern for XY.
- **API:** an addition to the effect API, with no driver-contract change.
- **Risk:** medium. It needs a per-effect golden of kernel output against today's output for every effect, including NaN, ±Inf, -0.0, and points out of range on the way in.

### F6. Effects at a no-op value still rebuild every point. **Low–Medium (real shows)**, Read

- **Where:** `shape.clj:60-73` (scale at 1/1), `:86-97` (translate at 0/0), `:114-127` (rotation at 0); `intensity.clj:10-16` (amount 1); `color.clj:13-28` (hue-shift 0), `:37-51` (saturation 1), `:60-70` (color-filter 1/1/1).
- **Cost:** the full per-point cost (≈ 12 ns and ≈ 112 B a point) for nothing. These are the defaults, so an effect that has been added but not yet turned costs this.
- **Fix:** when every resolver is a `ConstantNumber` at the identity value, return what `bend-xf` returns (`shape.clj:224-225`): `(if clamp? (map t/clamp-point-xy) identity)`, which hands back the same point when it is in range, allocating nothing. For colour effects, add a `clamp-point-rgb` that returns `pt` when its colour is already in 0..1.
- **Differences:** only the sign of a zero (rotation at 0 maps x = -0.0, y < 0 to +0.0 today) and NaN versus ±Inf on non-finite points. The sanitizer drops both, and -0.0 and 0.0 encode the same.
- **Risk:** low.

### F7. Colour conversions run per point on shapes of one colour. **Low–Medium (real shows)**, Read

- **Where:** `color.clj:13-28` (hue-shift: rgb→hsv→rgb), `:37-51`, `:81-97`, `:128-139` (oklab: about 3 cube roots and a matrix per point); `color.clj:86`, where `set-hue` computes `_h (colors/hsv-hue r g b)` per point and never uses it.
- **Fix:**
  - With a constant parameter, keep the last input r g b (as doubles) and the last output boxes. When the next point's colour is `==`, emit `[x y r' g' b']` with the same Doubles. Most generators draw runs of one colour, so this saves the conversion and 3 Double allocations a point.
  - Delete the unused `_h`.
- **Bytes:** identical.
- **Risk:** low.

### F8. Smaller per-call waste. **Low**, Read

- **`compose-pairs` (`effects.clj:332`):** `(apply comp (map second pairs))` builds a lazy seq per call, 65 samples. Use the xf itself for one pair.
- **`scale-around-content-xf` (`shape.clj:31-59`):** `content-center` (`:13-29`) allocates a `removev` vector of the lit points just to take their bounding box. One loop that tracks the lit box and the all box does the same.
- **`trace-fade-xf` (`intensity.clj:85-105`):** with constant period and tail, `cycle-length` and `head-pos` are per-frame values computed per point, and `(= direction :reverse)` runs per point. Hoist them.
- **`wave-evaluator` (`modulator_evaluators.clj:122-126`):** builds a `wave-shape` closure per evaluation, which is trivial.

## 4. Proposed cuts

### Quick wins

1. **F1, the rotation trig hoist.**
   - File: `shape.clj`. Effort S. Risk very low.
   - Gain: about 0.88 ms a tick here, and 2 trig calls a point on every constant-angle rotation in any show.
   - Probe: the stage probe's `tick!` median A/B/A in fresh JVMs, which should fall by about 0.8–0.9 ms; frames `=` before and after on the stress cue; a contact sheet (`animation/` changed).
2. **F2, one mod context per timing context.**
   - Files: `effects.clj`, `frame_service.clj`. Effort S. Risk low.
   - Gain: about 0.08 ms and 200 × (2 delays + a 12-key map) a tick; it scales with item-effects in any show.
   - Probe: rerun `count.clj`; `make-context` should go from 200 calls to 1. Add a scorecard case: bytes per `generate-frames-by-zone` of the stress cue.
3. **F6, identity shortcuts.**
   - Files: `shape.clj`, `intensity.clj`, `color.clj`, `types.clj` (`clamp-point-rgb`). Effort S. Risk low.
   - Gain: 0 here. In a real show, the whole per-point cost of every effect left at its default.
   - Probe: a scorecard case, `apply-effect-chain` of 501 points through scale 1, rotation 0 and intensity 1, where bytes per call should drop to about 0 beyond the output vector.
4. **F8 and F7's `_h`.** Effort S. Gain small.

### Medium refactors

5. **F3, the per-instance setup cache.**
   - File: `effects.clj` (a cache beside `make-effect-transducer`). Effort M. Risk low–medium.
   - Gain: about 0.2 ms a tick here (≈ 1 µs per item-effect a tick).
   - Probe: the `tick!` median; unit tests that an edited instance misses, that automation bypasses the cache, and that a NaN is reported every tick while it plays.
6. **F5, fused point kernels.**
   - Files: `effects.clj` (the fused pass), `types.clj`, the built-in effects. Effort M–L. Risk medium.
   - Gain: about 0 here (one effect); in a real show, (k−1)/k of the chain's per-point allocation and re-reads, roughly 12 ns × points × (k−1) a tick.
   - Probe: a scorecard case with a 3-effect chain (rotation, scale, intensity over 501 points), where bytes per call should fall from about 3 × 112 to about 1 × 112 B a point; a kernel-versus-transducer golden per effect.
7. **F7, the last-colour memo** in the colour effects. Effort S–M. Real shows only.

### Larger efforts (owner decisions)

- **L1, cache a chain's output across ticks.** When a chain reads no time (no modulator, keyframe or automation in its params, and no effect that reads the clock itself: `trace-fade-xf` reads `timing-ctx` directly, so this needs a `:reads-time?` flag on the effect def, not just a scan of its params) and its input frame is `identical?` (needs lane 01 R1), reuse the last output.
  - Gain: 0 here; the whole chain cost for every static item in a real show, and a stable frame object for the `identical?` checks downstream.
  - Decision needed: a new effect-def flag, and add-on effects defaulting to `:reads-time? true`.
- **L2, fold constant affine XY effects** (scale that isn't smart, translate, rotation) into one matrix per frame. This changes the per-stage clamp and the float rounding, so it **changes the wire bytes**. It is out unless the owner accepts that, and only valid where every stage before the last has `:clamp-after? false`.
- **L3, a primitive frame** (an interleaved `double[]`, or one array per channel, carried from the generator through the chain, sanitize and packet).
  - Gain in this lane: up to about 2.6 ms of 3.5 (the vector build, `update-point-xy`, the boxed reads) and about 11 MB a tick, plus the boxed `RT.get`, `doubleCast` and `Numbers.category` reads in the sanitize and packet lanes.
  - Changes: the effect API (`:apply-transducer` over points), the generator API, the add-on API, the driver contract's point form (`docs/OUTPUT_DRIVERS.md` §2, C-1…C-13 wherever frames are handed over), and `frame_rules`' reads (**safety stage: needs the owner's yes and the full gate**; no change to which points light).
- **L4, a read-only frame deftype over `Object[]`.**
  - Gain: most of F4's 0.92 ms, without changing the point form.
  - Risk: medium. `=`, hash, `vector?`, `conj`, `subvec`, metadata and printing must all act as a vector's.
  - Decision needed: whether "a LaserFrame is a vector" may mean any `IPersistentVector`.

## 5. Order of work and dependencies

1. F1 now: it stands alone and is bit-identical.
2. F2 and F3 together: both touch `frame-context` and `make-effect-transducer`.
3. F6, F7 and F8 alongside.
4. F5 after F3, so the fused pass consumes the cached setup.
5. L1 needs lane 01's generator cache (R1) for `identical?` input frames. Lane 01's R1 also removes the generator half of F4's build cost. With R1 in, F4 is the chain's alone, and L4's benefit halves.
6. L3 is the cross-lane decision, shared with the sanitize and wire lanes: decide it before investing in F5 or L4. A primitive frame makes F5 the default rather than an option, and makes L4 moot.

Probes that settle the claims, all on a quiet machine by the one timing agent:
- the stage probe's `tick!` median A/B/A (F1, F2, F3);
- new scorecard cases: `apply-effect-chain` for 501 points × {rotation by a sine, rotation + scale + intensity, three identity effects}, and `generate-frames-by-zone` of the stress cue (F2, F5, F6);
- a CPU profile of the stage probe after F1, to see whether `[unknown_Java];dcos|dsin` drops by about 1,959 samples. That would also confirm where the unwalkable trig samples came from.

## Verification of the High findings (2026-12-19, a second reviewer at HEAD)

- **F1 (rotation trig per point): confirmed.** A `:sine` angle without spread resolves to one `ConstantNumber` a frame; `[unknown_Java];dcos|dsin` is 1,959 samples against the generator's 1,808 for the same call count: about 0.85 ms a tick on the show clock's thread. Hoisting is bit-identical, NaN angles included.
- **F5 (k point effects, k points a point): confirmed but overstated; Medium, not High.** A fused pass removes (k−1)/k of the allocation and re-reads, not each kernel's math: about 0.6–0.7 ms and 6.7 MB a tick in the 80 k point-effect example, 0.1–0.2 ms in a typical show (5 k points × 3 effects), 0 here. Missed: `apply-effect-chain` also runs each projector's calibration inside `projector-frame`, which `verify-safety-stage` covers (unknown effect dark, the one-by-one fallback), so the fused path needs that TLC run and an identical fallback. Built-in effects can get private kernels first (`warp/point-xf` already uses a `double[]`).
