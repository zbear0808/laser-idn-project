# Perf audit: src/laser_show/animation/ (read-only; nothing measured, nothing edited)

State: already well tuned. Packed `Frame`, point-major `PointKernel` runs, `effects/at` unboxed resolvers,
`frame/builder`, `:warn-on-boxed` in 29 of the animation files. I required the frame, effects, shape, color,
curves, calibration, generators, evaluators, time, warp, text, strokes, svg, fit-guard, colors, interpolation
and keyframes namespaces with `*warn-on-reflection*`: no reflection or boxed-math warnings. Remaining wins are small.
No safety-stage file is involved (`safety.clj` not touched; flag only: its 443 lines were not audited).

## Ranked findings

### 1. `time/oscillate` returns a boxed Double, once per point for spread waves
- time.clj:13 (`oscillate`, no `^double` return hint), called at modulator_evaluators.clj:94-96 inside
  `(fn ^double [^double p] ...)`, which `spread-compiler` (l.~118) invokes per point.
- Problem: three double args plus an Object `waveform` and no return hint make `invoke`, not `invokePrim`.
  It boxes the result, then `doubleCast` unboxes it, per point per spread-wave param per frame. The `case waveform` keyword dispatch also runs per point.
- Fix: add `^double` to `oscillate`'s return (the `IFn$DDDOD` prim interface exists). Better, move the
  `case` out of the per-point path: three small fns (`sine-t`, `triangle-t`, `sawtooth-t`, each `^double [^double p]`)
  that `wave-shape` picks once. `oscillate` stays as the public entry. Same bits out.
- Gain: removes 16-24 B per point per spread wave. Speed gain is likely small, as `Math/cos` dominates (unverified).
- Risk: low. A golden of the wave values pins it.
- Verify: `clj -M:mac-arm:test scorecard` (add a probe of `spread-compiler`'s fn over 512 points); decompile
  `time$oscillate` for `invokePrim`; `time+` on the per-point fn.

### 2. `rgb-curves` calibration does deep `=` on curve points every frame, per projector
- effects/calibration.clj:35-43 (`channel-luts`) and :52 (`rgb-curves-kernel`); effects/curves.clj:92 (`identity-curve?` x3).
- Problem: calibration runs every frame on every projector. `channel-luts` does `u/seek` with `(= curves (first %))`,
  a deep equality of three vectors of `[x y]` vectors against up to 16 entries (it can scan all 16 on a miss).
  `resolve-params-global` builds a new map each frame, but the point vectors in it are the same objects as last frame.
- Fix: try `identical?` on the three point colls first. Keep the last `[r g b luts]` and compare each of `r-points`,
  `g-points`, `b-points` by identity, falling back to `=`. Alternatively, cache the kernel on the `Setup` for static instances.
- Gain: removes tens of vector compares per frame per projector when the effect is on (est. µs, unmeasured).
- Risk: low. Identity is a sufficient, not necessary, hit condition.
- Verify: allocation scorecard or `time+` of `apply-effect-chain` with a calibration chain containing `:rgb-curves`; alloc flamegraph per `docs/PROFILING.md`.

### 3. `effects/at` tests `instance?` twice per point per param; hoist when constant
- effects.clj:~640 (`at` macro), used in every kernel (intensity.clj:19, shape.clj:41,63,..., color.clj, trace_fade).
- Problem: `ConstantNumber` and `IFn$DDLD` type checks run per point. The JIT usually predicts them, so the real cost is small, but each use also re-reads `.-d` and passes through `ConstantNumber` indirection.
- Fix (only if a profile shows it): in kernels with a non-trivial `ConstantNumber` path (as `rotation-kernel` shape.clj:106 already does), pick a specialised `reify` at build time. Don't do this wholesale.
- Gain: unmeasured, probably <5% of kernel time. Speculative: profile first.
- Risk: more kernel code to keep in sync. Not a recommendation without data.

### 4. `trace-fade` recomputes frame-invariant values per point
- effects/intensity.clj:~79-100.
- Problem: when `get-period` and `get-tail-length` are `ConstantNumber` (the common case), `cycle-length` and `head-pos` (a `mod-double` with `rem`) and `time-value*cycle-length/period` are identical for every point, yet recomputed per point. `(max 1.0 (dec point-count))` is also recomputed.
- Fix: when both resolvers are `ConstantNumber`, compute `head-pos` and `cycle-length` once in the factory and return a lighter reify; keep the current path otherwise. `point-count` denominator hoisted always.
- Gain: saves 1 `rem`, 1 divide, 1 multiply per point for this one effect.
- Risk: low. Verify with the effect's golden, then the scorecard or `time+` on a 2k-point frame.

### 5. Per-frame chain setup allocates more than needed
- effects.clj:~407 (`effect-stages` mapv of 2-vectors), :~470 (`frame-context`: map + `delay`), :~457
  (`run-of` `object-array`), :~420-427 (`deferred-xy?` calls `get-effect` per effect, a registry deref plus lookup, though `make-effect-stage` already looked up the def), `chain-stages` (second vector).
- Problem: this is per chain per frame per projector, not per point. Several short-lived colls, plus `(delay ...)` for `:base-ctx` made even when no modulator exists.
- Fix: carry the effect-def in the pair/`Setup` instead of re-looking it up; build `:base-ctx` lazily; skip `frame-context` on a chain whose `static-chain?` is true. Keep `chain-stages` and `effect-stages` merged into one pass.
- Gain: est. a few hundred ns to µs per chain, unmeasured. Only worth it if the scorecard shows chain setup bytes.
- Risk: medium (`run-chain` error and fail-dark behaviour must be kept). Not safety-stage code but it is upstream of it: re-run `verify-safety-stage` if touched.

### 6. `evaluate-modulator` rebuilds config maps each evaluation
- modulation.clj:~172-194 (`with-defaults`, `knobbed?`, `with-knobs`), `resolve-params` (`update-vals`).
- Problem: `with-defaults` does `reduce-kv assoc` of the whole config onto the type's defaults for every evaluation of every modulated param each frame, plus `reg/get-defaults`/`get-evaluator` atom derefs.
- Fix: cache the `with-defaults` result by config identity in a small per-thread map (like `last-mod-context`), or fold default-filling into registration of the evaluators.
- Gain: a map assoc of ~8-12 keys per modulated param per frame: small; show-wide it may add up with many modulators.
- Risk: medium (identity cache invalidation with configs made each tick). Do after a flamegraph says so.

## Checked, no action
- `frame.clj`: `read-channel` goes through `slot` with `n` -> `instance?` check per channel. Hot loops already use the packed array or `dark-at?` macro. The per-channel `x`/`y`/... readers are off-path (`blanked-at?` and `drawn-at?` do 3-5 `slot` bounds checks per point; fine for the preview, avoidable only if the preview shows up in a flamegraph).
- `kernel_run.clj`: point-major loop with `dotimes` over the kernels array and an interface call per point per kernel: right shape. A kernel-major sweep would be worse for cache, no change.
- `generators.clj`: builders are pre-sized, `lerp` and `colour` are prim-hinted, sin/cos dominate. `corners-frame` destructures boxed vectors only per corner (not per point). `beam-fan-frame` uses seqs per frame (`rseq`, `into`, `doseq`) over about 2*num-points items, once per frame: minor, replace only if it is a hot preset.
- `modulator_evaluators.clj:225,295-308`: `sort-by` and `double-array (map ...)` are inside the compile step, not the point loop. Bear that per-frame compile of keyframe/multi-point modulators happens each frame, though: a profile could check.
- `warp.clj:241-242`: `quad-xy` makes a `double-array` and a closure per call; used for the non-frame path (UI/mesh nodes); the frame path uses `apply-homography!` with arrays. Fine.
- `effects.clj` `nan-param`, `report-nan-param!`: cached through `Setup` for static instances; fine.
- `get-evaluator` derefs an atom per eval: negligible.

## Not recommended
- Switching effect storage to transducer pipelines: the hot loops are already array loops; transducers help only the setup code in 5 and 6.
- No `or`-default, comment or docstring changes are implied by any item; follow AGENTS.md for added code (no comments).

## How to verify any item
`clj -M:mac-arm:test scorecard` (bytes/call before/after), `time+` probe naming the machine and load, decompile with
`(clojure.reflect)`/the `app-repl` skill, reflection baseline unchanged. Frame contact sheet before/after
(`laser-show.test-support.contact-sheet`) for items 1, 4: output must be bit-identical.
