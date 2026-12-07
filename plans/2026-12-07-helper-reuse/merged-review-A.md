# Review A: animation, routing, common (helper-reuse/integration)

Read at `cc871d7e` (HEAD has since moved to `1387da5c`, but nothing after cc871d7e touches these paths). Diff: `git diff 83cb49c2..HEAD -- src/laser_show/{animation,routing,common} test/laser_show/{animation,routing,common}`, plus phase 0 (`a10883f1`) for the helpers it uses.

VERDICT: ship

## What was checked, and how

- **Ran:** I loaded all 28 changed namespaces in a fresh JVM, once at HEAD and once at 83cb49c2 (from `git archive` into /tmp), and compared stderr. Neither tree has a reflection or boxed-math warning in these namespaces. `clj -M:mac-arm:reflection` passed (46 warnings outside the output path, each file at its baseline count).
- **Ran:** 9 focused namespaces: calibration, zone-remap, zone-maps, modulation, effects, points, util, chains, effects-pin. 193 tests, 13,418 assertions, 0 failures.
- **Ran:** kondo on my paths: 0 errors, 0 warnings.
- **Ran:** probes for `Math/clamp` against clojure `min`/`max` on -0.0 and NaN (they match), for `persistent!` dropping metadata, for `(min 250 300.0)` returning a Long, and for `(long ##Inf)` throwing.

### Swaps checked as equivalent (Read, with the probes above)
- Every new `Math/clamp` replaces a max/min pair: curves `clamp` was `Math/min`/`Math/max`; the others were `Math/min`/`Math/max` or `clojure.core/min`/`max`. That covers calibration, curves, points, modulator_evaluators, pulses `clamp01`, time, and zone_maps `press-beats`. NaN and -0.0 give the same results, and every bound is a constant with lo ≤ hi, so Math/clamp's IllegalArgumentException can't fire.
- `t/clamp-unit` is the same code as `common/clamp-normalized`. Colour Filter's dropped clamp is still applied by `update-point-rgb` → `unit-box` → `clamp-unit`, which is idempotent. The arguments are still primitive (`effects/at` returns a double).
- `u/mod-double` is clojure `mod`'s algorithm on doubles, so it throws on a zero divisor exactly as `mod` did.
- `index-where` / `index-after` give the same index as the old `map-indexed`/`filter` and loop code, including NaN: -1 now and nil before both select the last and first keyframes. The moved `find-surrounding-keyframes-clamped` is identical to kf's.
- These are all equivalent to the code they replace:
  - flatten-chain: eager vector instead of a lazy seq. Every caller realises it at once in the same scope; none relies on list order or laziness.
  - `seek` instead of `some`: they differ only when a matching element has a nil `:label` and a duplicate key follows.
  - `map-into`, `removev`, `mapcatv`, `concatv`, and `rseq` on a non-empty subvec.
  - show-time's two `into`s (same last-wins order), interpolation's `into` with a transducer, and `assoc` instead of `merge` in make-point-context (`nil` gives the same result).
  - `identity` as a no-step transducer, which RGB Curves already returned.
- `cycle-pick`'s rate and offset are now always doubles where a Long used to stay a Long. `step-index` casts with `double`, so the result is the same.
- Caches:
  - **Effect and modulator defaults:** kept in metadata and recomputed on re-register. Nothing writes the registries except register and dissoc. `=` ignores the metadata, and `descriptor` strips it (tested).
  - **RGB Curves LUT cache:** holds at most 16 curves (tested), sits in an atom, and holds arrays that are read-only once built. A race between threads only builds a LUT twice.
  - **LUT bits:** pinned bit for bit against the old read, including -0.5, 1.5 and NaN.
- Safety stage: not touched. No test was deleted or loosened. In effects-pin, the clamp comparison is now made against `t/clamp-unit`.
- Bad-value fix `17ad5b4d` (clamp-width): its test fails on the old code, because `(long ##Inf)` and `(long 1e30)` threw (probe). The new docstring matches what the code does.

## Findings (all nits)

1. **nit**: `src/laser_show/animation/effects/calibration.clj:39`. `!lut-cache` is a `defonce`, so after a REPL reload of `curves.clj` (a changed `generate-curve-lut`), RGB Curves keeps drawing with the old LUTs. They stay until 16 other curves push them out. This only affects dev. *Fix:* make it a `def` (a race or a reload only costs a rebuild), or name the reload caveat in its docstring. *Read.*

2. **nit (pre-existing, deferred to the owner per asbuilt-animation)**: `src/laser_show/routing/zone_remap.clj:319` `number-or` is now the one shared reader, and it passes ±Inf through. `step-index` (line 65) then throws "Value out of range for long: Infinity" for a saved rate of ##Inf at any t ≠ 0. The per-pattern catch at `services/frame_service.clj:417` reports and skips it, and `laser-show.services.open-sweep-test` doesn't cover a pattern's `:rate` or `:offset`. *Fix (once the owner answers C6):* read with `cue-timing/finite` inside `number-or`, and add rate and offset to the open-sweep fixture. *Ran* (probe), *Read*.

3. **nit (advice)**: kondo's info "Redundant double coercion" at `src/laser_show/routing/zone_maps.clj:158` is wrong for the compiler. `max-input-age-ms` is a non-`:const` Var, so without `(double …)` the `Math/clamp` call is reflective. Leave it; the d4db84cd-style cleanup shouldn't touch it. *Read.*

4. **nit (phase 0)**: `src/laser_show/common/util.clj` `update-vals-same` now returns a non-map unchanged. The private refs copy used to `reduce-kv` a vector by index, so a corrupt vector at `[:chains :cue-chains]` or `:zone-maps` is no longer rewritten. Only corrupt state reaches this, and the new behaviour is arguably right. Worth a line in the phase 0 note. *Read.*

Note, not a finding: the bad-value tests added for decimate (`points_test.clj:215`) and `switch-at` (`zone_maps_test.clj:213-217`) already pass on the old code. The old guards had `Double/isFinite`, and for `switch-at` the floor arithmetic already made the fraction NaN, which gives nil. Both commits are labelled refactors, so these are pins, not claimed fixes.
