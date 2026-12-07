# Prebuilt-helper audit: animation/ and routing/

HEAD a42821f7, read-only. Every speed claim is *unverified*: no scorecard or probe was run. Hotness uses the brief's words (per point, per frame, per tick, per event, per UI render). "Read" means I read the code; "Ran" means I checked it with a REPL-free one-liner (`clojure -M -e`, Clojure 1.12).

Ran: `(min 1.0 (max 0.0 ##NaN))` gives `##NaN`, and so does `(Math/clamp ##NaN 0.0 1.0)`. `(max 0.0 (min 1.0 -0.0))` gives `0.0`, and so does `(Math/clamp -0.0 0.0 1.0)`. So a `(max lo (min hi x))` clamp on doubles is bit-identical to `Math/clamp`. The `if`/`<` clamps (`types/unit`, `effects.common/clamp-normalized`) differ from `Math/clamp` only by keeping `-0.0`, and colour channels are compared by value only.

---

## A. Speed on the frame path (most valuable)

### A1. Modulator defaults are rebuilt on every evaluation: should-fix, faster
- **Where:** `animation/modulation.clj:171-176` `get-defaults-for-type`: `(-> (u/map-into :key :default (reg/get-params t)) (u/filter-vals some?))`.
- **Callers:** `evaluate-modulator` (:207) and `compile-per-point-modulator` (:269), on every call.
- **Hotness:** per frame per modulated parameter (global modulators and per-point compiles). It is per point on the interpreter fallback (`effects/make-param-resolver`), which no registered per-point type reaches today, because all six have compilers.
- **Fix:** compute the defaults once, when the type is registered (`modulator-registry/register-modulator!` stores `:defaults`), and read them with one `get`. A code reload registers the type again, so the cache stays correct.
- **Equivalence:** the same, as long as a type's `:params` change only through registration. *Read*.

### A2. Effect defaults are rebuilt per effect per frame: should-fix, faster
- **Where:** `animation/effects.clj:164` `merge-with-defaults` calls `get-default-params`, which calls `default-params` (:154), `u/map-into :key :default`. Callers are `make-effect-transducer` (per frame per enabled effect, per laser) and `resolve-effect-params` (per tick per zone-stage effect).
- **Fix:** store `:defaults` in the definition in `register-effect!` and merge with that.
- **Equivalence:** the same. `registries/descriptor` would then publish `:defaults` as well, which is harmless data. *Read*.

### A3. RGB Curves builds three 256-entry LUTs every frame: should-fix, faster
- **Where:** `animation/effects/calibration.clj:48-51`. Each frame, `rgb-curves-xf` calls `curves/generate-curve-lut` three times. That is 768 Catmull-Rom evaluations, each with a linear segment search and a `[x y]` vector, plus a `sort-by`.
- **Hotness:** per frame per laser whose curve is not the identity (it is calibration).
- **Fix:** keep the LUT in a small identity or equality cache of the control points. `routing/targets.clj:226-251` `!track-cache` is the in-repo pattern. Alternatively, memoize `generate-curve-lut` on the points, which are small vectors of numbers.
- **Also:** `curve-value` (:25-34) reads a boxed vector with `nth` six times per point per channel. A `double-array` LUT would avoid the unboxing (per point).
- *Read*.

### A4. A per-point loop boxes its index in the compiled spatial keyframe: should-fix, faster
- **Where:** `animation/modulator_evaluators.clj:642-661`. `(loop [i (int 0)] (if (>= i n) nil ... i))` returns an Object, and then `(long (or after-idx 0))` runs twice.
- **Hotness:** per point, for every effect with a spatial keyframe animation. It is the hottest site in this report.
- **Fix:** have the loop return a long, with -1 for "not found". `nil` only happens for a NaN position, because the two edge tests before the loop catch every other case.
- **Equivalence:** the same values, NaN included, if -1 maps to `before = n-1`, `after = 0` as it does now. *Read*.

### A5. Lazy index search and `sort-by` per keyframe evaluation: nit, faster and cleaner
- **Where:** `animation/keyframes.clj:150-154`, `:210-214`, and `animation/modulator_evaluators.clj:370-374`. All three use `(->> kfs (map-indexed vector) (filter ...) first first)`, with `nth`/`last` on the ArraySeq that `sort-by` returns (O(n)). Each call also runs `(sort-by :position keyframes)` again (keyframes.clj:263, evaluators:411).
- **Hotness:** per frame per keyframed effect (`kf/eval-keyframe`).
- **Fix:** sort into a vector once, and find the index with a shared `index-where` (C3).
- **Equivalence:** the same; keyframe counts are small. *Read*.

### A6. `interpolate-params` builds a throwaway vector: nit, faster
- **Where:** `animation/interpolation.clj:45`, `(into {} (mapv (fn [[k v1]] ...) params1))`.
- **Fix:** use `(into {} (map f) params1)`, or `reduce-kv` with `assoc` onto `params1`.
- **Hotness:** per frame per keyframed effect.
- **Equivalence:** the same map. *Read*.

### A7. `with-point-context` merges where its docstring says it assocs: nit, faster, and the docstring is wrong
- **Where:** `animation/modulation.clj:120`, `(merge base-ctx (u/->map x y point-index))`.
- **Fix:** `(assoc base-ctx :x x :y y :point-index point-index)`.
- **Hotness:** per point, on the interpreter fallback only.
- *Read*.

### A8. Colour Filter clamps twice: nit, faster and cleaner
- **Where:** `animation/effects/color.clj:91-93`. `(common/clamp-normalized (* r r-mult))` is passed to `t/update-point-rgb`, whose `unit-box` clamps again with the same `<`/`>` test.
- **Fix:** drop the three `clamp-normalized` calls.
- **Equivalence:** bit-identical, because the clamp is idempotent and NaN and -0.0 pass both unchanged.
- **Hotness:** per point × 3. *Read*.
- **Keep:** the call at color.clj:59 (Saturation) feeds `hsv-channel`, not `update-point-rgb`.

### A9. Smaller items: nit
- **Lazy flatten:** `animation/chains.clj:68` `flatten-chain` is a lazy, nested `mapcat` with a `[item]` per leaf. It runs per frame per chain (`effects/effect-transducers`, `zone-patterns/active-cycles`). An eager transducer or `reduce` would do. Callers only consume it.
- **Boxed `mod`:** `animation/cue_timing.clj:214` `(mod overshoot loop-duration)` is boxed, per tick per looping cue. `u/mod-double` gives the same bits and the same throws. The same applies to `cue_timing.clj:301` (per trigger).
- **Identity transducers:** `animation/effects/zone.clj:50,73` return `(map identity)`, which adds a step per point. `identity` adds no step, as `rgb-curves-xf` already does. They rarely run, because `effects/point-effects` strips zone-stage effects; the two fns are also copies of each other. **Don't** change `effects/failed-to-build`, which is an `identical?` sentinel.
- **Throwaway vector:** `routing/compose.clj:209` `plan-points` builds `(concat ...)` and then `(reduce + (map count fs))`. `transduce` over the three buckets would avoid the intermediate seq. Per tick per cue per laser, in the cue warnings.

---

## B. Hand-made finite and tempo checks that should be `cue-timing/finite` / `tempo` (should-fix unless noted)

Routing doesn't require `animation.cue-timing` yet. It may: both are pure dirs, and `cue-timing` requires only `common.util`.

| Site | Now | Proposed | Equivalence |
|---|---|---|---|
| `animation/effects/points.clj:45-46` `in-range` | `(and (number? v) (Double/isFinite (double v)))`, then `Math/max`/`Math/min` | `(if-let [v (cue-timing/finite v)] (Math/clamp (double v) lo hi) (double default))` | Same. Per frame per Decimate, and per routing build. |
| `animation/fit_guard.clj:33` `clamped` | the same number?/isFinite pair | `(if (cue-timing/finite v) ...)`, used as a test only: `finite` returns a double for a Long, and v must keep its type here | Same |
| `routing/rig.clj:267-268` `split-width` | `(and (number? w) (not (Double/isNaN (double w))))`, then `(max 0.5 (min 1.0 w))` | `(if-let [w (cue-timing/finite w)] (Math/clamp (double w) 0.5 1.0) default-split-width)` | **Not the same** for ±Inf, which clamps to 1.0/0.5 today and would take 0.75. Owner's call. |
| `routing/zone_maps.clj:138` `switch-at` | `(number? bpm) (pos? (double bpm)) (number? beats)` | `(cue-timing/tempo bpm)`, `(cue-timing/finite beats)` | Same results: NaN or Inf already ended in nil ("at once"). |
| `routing/zone_remap.clj:312` `number-or` | `(if (number? x) (double x) default)` | `(or (cue-timing/finite x) default)` | **Changes** a NaN or Inf `:rate`/`:offset` from "frozen at step 0 / Long.MAX" to the default. No throw today. |
| `routing/zone_patterns.clj:187, 214, 269, 270` | the same `(if (number? x) ... default)`, four times; 269 and 270 don't even cast | the same reader, shared with zone_remap's (C6) | As above |
| `routing/zone_remap.clj:140` `clamp-width` | `(if (number? width) width 1)` | `(or (cue-timing/finite width) 1)` | Same results: `(long NaN)` is 0, then max 1. Nit. |

**Cross-area note (input reviewer), *Read*:** `input/osc.clj:68-75` `parse-osc-value` lets a NaN or ±Inf OSC float into the input store. `eval-osc`, `eval-input` and `eval-macro` (`modulator_evaluators.clj:233-266`) then hand NaN to a parameter, which darkens its points; it doesn't throw. The reader where the value enters, `parse-osc-value`, is the place for `cue-timing/finite`.

**Leave as is:** `effects.clj:293` `nan-number?` is NaN-only on purpose, because it reports NaN. `routing/rig.clj:369` `(every? number? limit)` gets a limit that `safety/normalize` already made finite.

---

## C. Duplicate helpers: make them one

### C1. A unit clamp (0..1 as a `^double`) exists six times, four in this area: should-fix, cleaner
- **Copies in this area:**
  - `animation/types.clj:79` `unit` (private)
  - `animation/effects/common.clj:13` `clamp-normalized`
  - `animation/pulses.clj:201` `clamp01`
  - `animation/effects/calibration.clj:28,34`, inline `(Math/min 1.0 (Math/max 0.0 v))`
  - `animation/time.clj:168` and `modulator_evaluators.clj:144`, `(min 1.0 (max 0.0 x))`, per frame per once or decay modulator
- **Copies elsewhere:** `views/components/preview`, `timeline/replay`, `timeline/recording`, `test_support/contact_sheet`.
- **Fix:** keep one public `^double` fn. Either make `t/unit` public and drop `clamp-normalized` (C2), or write `(Math/clamp x 0.0 1.0)` directly. Java 21 is already used for this in `types.clj:152`, and no helper is needed.
- **Equivalence:** pulses' `clamp01`, `time.clj:168`, evaluators:144 and calibration are bit-identical to `Math/clamp` (Ran). `unit`/`clamp-normalized` differ only on -0.0. *Ran*.

### C2. `curves/clamp` is a public copy of `Math/clamp`: nit
- **Where:** `animation/effects/curves.clj:18-21`, a public 3-arg `^double` fn `(Math/min max (Math/max min v))`. It is not private, as the brief has it.
- **Callers:** curves itself (:80, :110, :138, :186-187) and `views/components/visual_editors/curve_canvas.clj:52-53`.
- **Fix:** use `Math/clamp`, then delete it.
- **Equivalence:** bit-identical when lo ≤ hi. `Math/clamp` throws when lo > hi, and every caller passes 0.0 and 1.0. *Ran*.

### C3. An index-by-predicate search, hand-written four times here: should-fix, cleaner
- **Sites in this area:**
  - `routing/compose.clj:142`, `(first (keep-indexed (fn [i m] (when ... i)) acc))`, per frame per laser per contribution
  - the three `map-indexed vector`/`filter`/`first first` chains in A5
- **Copies elsewhere:** the known `index-of` in `vibes/library.clj:295` and `timeline/takes.clj:189`.
- **Fix:** add one eager `u/index-where [pred coll]` (a long or nil, written like `u/seek`). library's becomes `(u/index-where #(= x %) xs)`.
- *Read*.

### C4. `find-surrounding-keyframes-clamped` is copied: should-fix, cleaner
- **Where:** `animation/modulator_evaluators.clj:356-378` (private) is a line-for-line copy of `animation/keyframes.clj:185-218` (public).
- **Fix:** the evaluators can require `keyframes`, which requires only interpolation, pulses, time and util, so there's no cycle. Call `kf/find-surrounding-keyframes-clamped`.
- **Keep:** the two `calculate-interp-factor`s differ (wrap or no wrap).
- *Read*.

### C5. Identity-keeping update helpers, copied in `routing/refs` and `state/migration`: should-fix, cleaner
- **What:** `mapv-same`, `update-same` and `update-vals-same`: `routing/refs.clj:45, 53, 369`, and `state/migration.clj:27, 35, 47`.
- **Difference:** migration's `update-vals-same` returns m unchanged when m isn't a map. Refs' version would `reduce-kv` a vector by index, or return nil for nil.
- **Owner:** `common.util`, keeping migration's `(map? m)` guard, because both read file data.
- **Also:** `routing/refs.clj:205` `same-or` (identical elements) and `vibes/refs.clj:74` `same-or` (a value swap) share a name and nothing else. Rename one.
- *Read*.

### C6. Reading a pattern's rate and offset: should-fix
- **Where:** `routing/zone_remap.clj:312` `number-or` (private) and the four inline copies in `zone_patterns.clj` (B).
- **Fix:** make one public reader in zone-remap, with the `cue-timing/finite` body. `cycle-pick` (:269-270) can then call `zone-remap/step-index` with it, as `pattern-step` does.

### C7. "Parameter specs to `{key default}`", built in six places: should-fix, cleaner
- **Sites:**
  - `animation/effects.clj:154` (`default-params`)
  - `animation/modulation.clj:175`
  - `animation/presets.clj:141`
  - `animation/cue_chains.clj:34`
  - `routing/zone_patterns.clj:111` (private `defaults`, `(into {} (map (juxt :key :default)) …)`)
- **The real duplicate:** `cue_chains/get-default-params` (:30-34) and `presets/get-default-params` (:137-141) are identical public fns. `cue_chains` already requires `presets`, so it can call `presets/get-default-params`.
- **Fix:** `zone_patterns` should use `(u/map-into :key :default parameters)`. With A1 and A2 the registries store their own copies.

### C8. A whole-frame buffering transducer, written twice: nit
- **Where:** `animation/effects/points.clj:72-82` (Decimate) and `animation/effects/shape.clj:78-102` (Smart Size).
- **Pattern:** both buffer into a `volatile!` transient, then emit on completion and stop at `reduced`.
- **Fix:** one `effects/whole-frame-xf (fn [frame] frame')` would serve Decimate directly.
- **Cost:** Smart Size would lose its no-copy emit loop, one extra vector per frame. Owner's call.

### C9. Small repeats: nit
- **Seven clamp reads:** `(:clamp-after? ctx true)`, seven times: `shape.clj:10, 75, 136, 173, 215, 313` and `calibration.clj:89`. Make it `effects/clamp-after?`, which also gives one place to make the default explicit.
- **Five compiler preludes:** `modulator_evaluators.clj:465, 482, 499, 519, 543` (`compile-pos-x`, `-pos-y`, `-radial`, `-point-index`, `-angle`) repeat the same `min-v`/`max-v`/`range-v` prelude. Also, the evaluators `eval-point-index`, `eval-pos-x`, `eval-pos-y`, `eval-radial` (:271-308) take no default for `:min`/`:max`, while the compilers default to 0.0 and 1.0. That is the "two sites drift to different defaults" case. Harmless only because `evaluate-modulator` merges the registry defaults first.
- **Two length clamps:** `routing/step_grid.clj:119, 251` repeat `(max min-length (min max-length (long n)))`. Make it one private `clamp-length`.

---

## D. Prebuilt helpers that fit existing code: nit, cleaner, the same speed unless noted

| Pattern | Sites | Replacement | Notes |
|---|---|---|---|
| `(into {} (map (juxt :k identity)) xs)` | `effects.clj:268`, `routing/zone_maps.clj:43`, `routing/targets.clj:354` | `(u/map-into :k xs)` | Exactly the same: the 2-arity is `(juxt k identity)`. effects:268 runs per frame with spatial keyframes. |
| `(into [] (mapcat f) xs)` | `routing/compose.clj:126, 170, 268`; `animation/generators.clj:340` | `(u/mapcatv f xs)` | Exactly the same body. compose runs per frame. |
| `(vec (concat …))` / `(into [] cat (concat …))` | `routing/rig.clj:629`; `routing/zone_patterns.clj:333`; `animation/test_pattern.clj:60` (not one of its safety fns) | `(u/concatv …)` | Same. Per UI render or per warning check. |
| `(filterv (complement p) xs)` / `(filterv #(not (p %)) xs)` | `effects/shape.clj:54` (per frame, Smart Size); `routing/zone_patterns.clj:291`; `routing/step_grid.clj:281`; `routing/targets.clj:482` | `(u/removev p xs)` | Same. A set as the predicate is fine here: keyword ids, never nil. |
| `(vec (map-indexed …))` / `(into [] (map-indexed …))` | `routing/step_grid.clj:182`; `animation/fit_guard.clj:168` (per thinned frame) | `(u/mapv-indexed f xs)` | Same |
| `(some #(when (p %) %) xs)` | `routing/targets.clj:248` (per cue render); `routing/rig.clj:655` | `(u/seek p xs)` | Same: the elements are vectors, always truthy |
| `(some #(when (= k (:key %)) (:label %)) …)` | `effects.clj:323` | `(:label (u/seek #(= k (:key %)) …))` | Same, including the `or` fallback when the label is nil |
| `(into {} (remove (comp fn? val)) m)` | `animation/registries.clj:25` | `(u/filter-vals m (complement fn?))`; after the known fix, `(u/remove-vals m fn?)` | **This is the one natural caller of the broken `remove-vals`.** Fix it before using it. |
| `(vec (reverse (subvec …)))` | `animation/generators.clj:337` | `(into fwd (rseq (subvec …)))` | Per frame of the beam-fan preset |
| `(max lo (min hi x))` on doubles | `routing/zone_maps.clj:153`; `routing/rig.clj:268`; and C1's sites | `Math/clamp` | Bit-identical (Ran) |
| `(into {} (concat (map …) (keep …)))` | `animation/show_time.clj:716` `positions` | two `into`s with transducers | Per tick; avoids the lazy concat |

Not worth changing:
- `(first (remove used (map zone-ref (range))))` (`targets.clj:102`) and `zone_maps.clj:373` need an infinite lazy seq. `u/seek` works there but reads no better.
- show_time.clj:401's filter needs both k and v, so no `filter-vals`/`filter-keys` fits.
- `some` that returns the predicate's value (`show_time.clj:731`, `effects.clj:323` before the swap) is correct as written.

---

## E. Safety stage (owner's call, no change proposed)

- **`finite-number?`:** `animation/safety.clj:49` is a third private copy. `cue-timing/finite` would do as a test.
- **`clamp1`:** `safety.clj:52` is `(Math/max -1.0 (Math/min 1.0 v))`. It equals `Math/clamp` and `t/clamp-coord` (bar -0.0), on finite input only.
- **Hand clamps:** `safety.clj:265-266, 290-291` keep `Math/max`/`Math/min` on purpose ("the same bits as ever", :152). Leave them.
- **`clamp-brightness`:** `animation/test_pattern.clj:34` is `(max lo (min hi (double b)))`, which equals `Math/clamp`.

---

## Helpers to add, move or delete

- **Add** `u/index-where [pred coll]`, eager, a long or nil. It replaces compose:142, the three keyframe searches, and `vibes/library`'s and `timeline/takes`'s `index-of`.
- **Move** `mapv-same`, `update-same` and `update-vals-same` to `common.util`, with the map guard. Drop them from `routing/refs` and `state/migration`.
- **Unit clamp:** keep one, either a public `t/unit` or `Math/clamp`. Delete `effects.common/clamp-normalized`, `pulses/clamp01` and `curves/clamp`. That empties `effects/common.clj`, so delete the namespace.
- **Delete** the private `find-surrounding-keyframes-clamped` in `modulator_evaluators` and `cue_chains/get-default-params` (call presets'). Delete `zone_patterns`' private `defaults` (use `u/map-into`).
- **Keep** these brief-listed "unused" util fns, which have natural sites here: `mapcatv` (4), `concatv` (3), `removev` (4), `mapv-indexed` (2), `filter-vals` (1 more). **Delete** these, which have no site in this area: `filter-indexed`, `remove-indexed`, `filterv-indexed`, `removev-indexed`, `keepv-indexed`, `consv`, `merge-in`, `exception->map`.
- **Fix** `u/remove-vals` and `u/remove-keys` before `registries.clj:25` uses `remove-vals`.
- **Registries:** effects store `:defaults` at registration (A2), and so do modulators (A1).

## Count of sites, by pattern (this area)

| Pattern | Sites |
|---|---|
| Rebuilt defaults per frame (A1, A2) | 2 fns, 4 callers |
| Per-frame LUT rebuild (A3) | 1 |
| Boxed per-point loop (A4) | 1 |
| Lazy index search, `first (keep-indexed …)` / `map-indexed+filter+first` | 4 |
| Hand finite or tempo checks (B) | 10 |
| Unit or double clamps written by hand (C1, C2, D) | 9, plus 5 `curves/clamp` callers |
| Identity-keeping helpers, copied | 3 fns × 2 namespaces |
| Copied keyframe finder | 1 |
| Param-spec → defaults builders | 6 (2 identical public fns) |
| `juxt k identity` → `u/map-into` | 3 |
| `into [] (mapcat …)` → `u/mapcatv` | 4 |
| `vec (concat …)` → `u/concatv` | 3 |
| `filterv (complement …)` → `u/removev` | 4 |
| `map-indexed` into a vector → `u/mapv-indexed` | 2 |
| `some #(when …)` → `u/seek` | 3 |
| Double clamp per point (A8) | 3 calls |
| `(:clamp-after? ctx true)` | 7 |
| Safety-stage candidates (owner's call) | 4 |
