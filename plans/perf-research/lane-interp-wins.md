# Lane interp-wins: as built

Branch `perf/interp-wins` on `perf/warn-on-boxed` (fcbef0c7). Source: `32-cuddly-interp.md` #1 and #3, `31-cuddly-opt-5-8.md` (`peek` over `last`).

## Commits
- 94e61f28 effects: delete the per-point modulator's interpreted fallback. I checked the registry at runtime first. Per-point types are `:unified-keyframe-param :pos-x :angle :radial :point-index :pos-y`, and spread waves are `:sine :triangle :sawtooth :square :ease-*`. Every one has a compiler: `modulators.clj` sets `:per-point?` to `(some? compiler)` and registers each spread compiler, and nothing else in src registers a modulator. So the fallback was dead code. I deleted it, along with `mod/with-point-context`, the test assertion that used it, and the two tests that forced the fallback with `(constantly nil)` compilers.
- 4435cea1 keyframes: `peek`, not `last`, in `find-surrounding-keyframes(-clamped)`. Every caller already builds `(vec (sort-by :position …))` (keyframes.clj:243, modulator_evaluators.clj:225), and the tests pass vector literals.
- third commit, effects: share the base context per timing context and point count. `shared-base-context` is a ThreadLocal keyed by the identity of the timing context and by the point count, the same shape as `shared-mod-context`. Red first: the new `base-context-is-built-once-per-timing-context-and-point-count-test` built 3 and 6 base contexts where it should build 1 and 2. Green after.
- fourth commit, scorecard: lower the chain metrics this beats.

## Scorecard (macOS arm64, bytes per call, before → after)
chain-1fx 42,610→42,506; chain-4fx 45,778→45,674; reveal 53,210→53,106; clip 44,194→44,090; chain-spread 143,898→141,626; chain-knob 44,602→44,498; calibration 3,978→3,874; chain-3fx-identity 2,458→2,354. That is −104 B per chain run (the delay), and −2.3 KB where a spread wave builds a base context for each item. The tick metrics are unchanged within noise. I lowered the baselines of those 8 metrics. There are no timing claims: the speed gain is *unverified*, and no Linux probe was run.

## Contact sheet
`/tmp/sheet.clj` (not committed) runs 4 chains over a 120-point circle at 8 beats: spread sine hue+scale, pos-x/pos-y per point, time keyframes (wrap), and pos-x keyframes (clamp). The before sheet is from fcbef0c7 in a temporary worktree, the after sheet from HEAD: `debug-output/interp-before.{png,edn}` and `debug-output/interp-after.{png,edn}`. Both the frame EDN and the PNG are byte-identical (`cmp`).

## Checks
- Focused tests pass: effects-test, modulation-test, spread-test and keyframes-test (142 tests, 0 failures), plus comments-test and or-defaults-test.
- kondo on src test scripts: 0 errors, 0 warnings.
- `clj -M:mac-arm:reflection`: passed.
- Safety stage untouched: the final clamp, and the unknown-effect fail-dark in `run-chain`.

## Left
- Per 32 #2, #4 and #5: the chain plan cache, the megamorphic kernel call, and resolver `instance?` dispatch.
- `compile-per-point-modulator` still returns nil when there is no compiler. Today nothing can reach that.
