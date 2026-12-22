# Perf audit: routing/ and services/ (frame_service, offline_render)

Read-only audit, nothing measured. Gains are estimates ("unverified") until the allocation scorecard and a `time+` run on a quiet machine confirm them. No safety-stage file is touched. `routing/compose.clj` is already well tuned (comparator without tuples, a packed `fit-packed` with `Arrays/copyOf`, primitive `^long` returns, a transient `fan-out`). Only a few real wins remain.

## Ranked

1. `services/frame_service.clj` has no `(set! *warn-on-reflection* true)`, and `services/` is a hinted dir per AGENTS.md.
   - Risk: reflection could hide in `merge-key-frames`, `memo-frame` and `map-frames-once`. The destructured `^HashMap` hints and `IdentityHashMap` look fine.
   - Fix: add the directive (so `clj -M:<platform>:reflection` covers the file), hint whatever turns up, and lower the baseline in the same commit if it was counted.
   - Gain: unknown until checked. Cost is nil.
   - Verify: `clj -M:<platform>:reflection`.

2. `frame_service.clj:231-244` `merge-key-frames`: rebuilds a map per cue per tick.
   - Callers: `render-frames` (about 295, 333), `render-track-tree` (about 215).
   - Problems:
     - The common case is one item map (or one item) and still copies it through `reduce` and `reduce-kv`.
     - Each collision calls `frames/concatenate-frames [existing frame]`, which allocates a vector and a `filterv`.
     - `update` with a closure allocates per key.
   - Fix:
     - Fast path: `(case (count frame-maps) 0 {} 1 (nth frame-maps 0) ...)`. Frame maps are immutable, so sharing is safe. `(nth …)` on `item-key-frames` from `keepv` is O(1).
     - Otherwise build into a transient and keep a `HashMap` of vectors per zone, then call `concatenate-frames` once per zone. This also avoids the repeated pairwise joins, which copy the points O(k²) when k items hit one zone.
   - Expected gain: one map and N closures saved per cue per tick, and linear instead of quadratic point copying for stacked presets in a zone. Unverified.
   - Risk: low. Blanking-jump semantics hold only if the join order is unchanged, because `concatenate-frames` of `[a b c]` equals `[[a b] c]` (a jump goes between each adjacent pair). Pin it with a test.
   - Verify: `clj -M:<platform>:test scorecard`, and the frame contact sheet before and after.

3. `routing/targets.clj:11-21` `normalize-target`: for a vector target it runs `sort-by (juxt namespace name)`, then `into` with `comp filter distinct`, then `vec`. That is a juxt, a sort and a vector every call.
   - Callers: `resolve-item`, run per preset item and per group every tick. Also `track-target`, though that one is cached.
   - Keyword targets (the common case) are already free.
   - Fix: add a fast path for an already-normal vector. Check `(and (vector? t) (>= (count t) 2))`, every element a keyword, strictly ascending under a comparator on `namespace` then `name` with no tuples (copy `compare-refs` from compose, but nil namespace first). Return `t` as it is. Or replace `(juxt namespace name)` with a plain comparator. `distinct` collapses equal refs, so strict ordering implies a distinct set.
   - Expected gain: only for multi-ref targets (pairs such as `[:a :b]`), which are rarer. Frees about 5 allocations per item. Unverified. Medium-low.
   - Risk: must treat a nil namespace as sorting first. The current `juxt` compares `nil` and a string, and `compare` puts nil first. Pin it with a property test against the old function.

4. `compose.clj:116-124,128-133,163-173` `region-of` and `agreed`: these run per contribution on the multi-ref path of `fan-out`, and in `merge-pictures`, `contributions` and `worst-laser`. They take lazy `(map #(nth % 1) entries)` seqs, do `(some #{:both} regions)` (a set call per element), and run `distinct` plus destructuring.
   - Fix: write them as one `reduce` over `entries`, with indices as arguments, tracking has-nil, has-both, has-L, has-R and the first or any-different side. No lazy seq.
   - `merge-pictures` calls `(region-of [(:region m) (:region c)])`, which allocates a vector and a seq. Add a 2-arg `region-merge`.
   - Expected gain: a few allocations per contribution, on multi-ref keys only (the single-ref fast path is already taken). Unverified. Low-medium.
   - Risk: low. A property test compares the old and new functions over `{nil :L :R :both}` combinations.
   - Verify: scorecard on a cue with a two-ref key.

5. `compose.clj:179-195` `plan-of`, run per cue per laser per tick. `(update plan :L conj frame)` goes through a persistent map with keyword lookup and rebuilds the map per frame. `(-> plan (update :L conj ..) (update :R conj ..))` does it twice.
   - Fix: build with three transient vectors (or `ArrayList`s) in a reduce and return the same `{:L :whole :R}` map once. The shape is unchanged for `pieces`, `plan-points` and `cue-plan`.
   - Expected gain: about 2-3 map allocations per picture. Unverified, low.
   - Risk: low.

6. `frame_service.clj:469-470` `render-frames` in the `ze/log-once :frame-service-generate` form. The macro is lazy (`routing-debug?` then `fn`), so the `format` and `pr-str` only run in debug. No change needed. The same goes for the `resolve-item` log.

7. `compose.clj:240-247` `projector-frame`: `(count (filter (fn [k] (some #(seq (get % k)) plans)) [:L :R]))`, plus `(some #(some :region %) per-cue)`.
   - The `[:L :R]` literal is constant. `(boolean (some ...))` allocates a seq per call.
   - Fix: compute the two booleans in a single pass over `plans`.
   - Gain: negligible. Only do it together with item 5.

8. `frame_service.clj:355-360` `render-frames` wraps `(reduce #(if (no-light? %2) …))`, followed by `u/removev` only when needed. This is fine. `(:enabled? item true)` is not an `or`. No change.

9. `frame_service.clj:161-171` `active-effects`: `every?` then `filterv`, with `(:effects item [])` allocating nothing. Fine. `apply-item-effects` builds `[cell (:id item) zone]` and `[:item-effects id]` keys per item per tick, only when `memo` is non-nil and effects exist. That is cheap. Skip.

10. `compose.clj:318-340` `worst-laser` uses `sort-by (juxt ...)`, and `cue-warnings` goes through the lazy `keep` and `map` with 2 colls. I found no per-frame caller in `services/` or `backend/` (the status is polled a few times a second). It is not worth changing. Skip.

## Not worth doing, by area
- `rig.clj/resolve-ref-for` already reads the precomputed `:by-laser`, so there is no work per frame.
- `targets/track-targets` is a cached lookup. The scan is O(8) with `identical?`, which is fine. It is a global atom, not thread-safe in any way that matters, because a duplicate compute is harmless.
- `offline_render.clj` is off the live path (export and contact sheet). The lazy `range` and `sorted-set` in `tick-beats` are fine at that scale.
- Keys as vectors versus keywords: `compare-keys` is already tuple-free. Don't change the key format.

## Overall
Per-cue map and vector churn (items 2, 5) and the multi-ref helpers (items 3, 4) are the only plausible wins. All are small, and none is per-point. The per-point work in this area is already packed and primitive (`fit-packed`, `concatenate-frames`). Do item 1 first, because it is free. Then measure with the scorecard before touching 2-5, and drop any that doesn't show a gain.
