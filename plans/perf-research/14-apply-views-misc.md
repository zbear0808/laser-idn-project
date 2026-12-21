# Perf audit: preview, vibes, input store, dmx, common, show_clock (read-only)

Verdict: this area is mostly clean. Preview draw loops, timing.clj and the util math are already primitive-hinted. The wins are small. Nothing here is worth more than one probe each.

## Ranked

1. **vibes/faders.clj:38-44 `tick-inputs`** (once per tick, show_clock.clj:212, frame_service.clj:461, offline_render.clj:31)
   - Problem: `(apply dissoc raw slot-keys)` builds an arg seq on every tick. Each `[:macro slot]` key is a fresh vector, so the key is hashed again on every lookup. `fader-values` and `tick-inputs` run `reduce-kv` twice over the same map.
   - Fix: `(dissoc raw [:macro :slider-1] [:macro :slider-2])`, or one `reduce` over `slot-keys` using the precomputed vector keys. Keep the `[:macro slot]` vectors as `def`s rather than calling `assoc` with `(vector :macro slot)`.
   - Gain: a few hundred bytes per tick and an `apply`/seq removed. Expected < 1 us per tick.
   - Risk: none. `raw` may have no macro keys, so keep `dissoc` semantics.
   - Verify: a `time+` probe on `tick-inputs` with a ~50-key store map. A scorecard entry is optional.

2. **input/store.clj:41-45 `set-continuous-value!`** (per CC or OSC message, not per tick)
   - Problem: `(swap! atom assoc k (double v))` boxes a Double and retries the CAS under a fast controller flood. The key vector is rebuilt per event (`store-key`, `store-keys`, lines 14 and 31), so it costs an allocation plus a hash each time.
   - Fix: do nothing unless a profile shows contention. Possible alternatives are a `ConcurrentHashMap` plus a snapshot, or a coalescing write. A snapshot is needed because `get-all-continuous-values` hands out an immutable map that tick-inputs then uses.
   - Gain: speculative, so skip it. The comment-free docstring already claims "no CAS retries".
   - Risk: medium, because it changes the snapshot semantics.
   - Verify: an alloc flamegraph under a synthetic 1 kHz CC stream.

3. **dmx/merge.clj:61-64 `merged`, :120 `room-for`** (per Art-Net/sACN packet, or per merge pass)
   - Problem: `(apply max (map rank sources))` builds a lazy seq plus `apply`. `rank` boxes its result. `sort-by (juxt ...)` allocates a vector per source. `htp` is called on a lazy `(map :data (filter ...))`.
   - Fix: a `reduce` that computes the max rank as a long, then a second `reduce` into the `htp` accumulator. In `room-for`, replace `sort-by juxt` with a `reduce` that finds the min by (rank, last-ms, key) using `compare`. It only runs when the universe is full.
   - Gain: roughly 2-3x on the merge fn. It matters only with several sources at 44 Hz per universe, which is negligible in absolute terms.
   - Risk: low. The existing merge tests pin the behaviour.
   - Verify: criterium or `time+` with 4 sources.

4. **views/components/preview.clj:395-416 grid layout** (on each layout change, not per tick)
   - Problem: nested `vec (for ...)` builds lazy seqs. Layout subscriptions memoize it.
   - Fix: `mapv` over `range`. Gain is negligible.
   - Risk: none.
   - Verify: not needed. Optional.

5. **common/util.clj:25-37 `clamp`** (generic, boxed args and boxed result)
   - Problem: `(double x)` on an Object goes through `Numbers.RT.doubleCast`. The result is boxed and must stay so because of the nil and default semantics.
   - Fix: find per-frame callers (`rg "u/clamp"` in animation/, routing/). Where the args are known primitives, switch to `Math/min` and `Math/max` hints, or add a `^double` `clamp-d` variant.
   - Gain: depends on the call count. Check with `rg` first.
   - Risk: low.
   - Verify: `*unchecked-math* :warn-on-boxed` output, then decompile.

## Checked and fine (no action)
- preview.clj `draw-lines!` and `draw-dots!`: a primitive `loop` with `frame/channel`, so no reflection and no boxing. Only the `Color/color` allocation per colour change remains, which is JavaFX-bound.
- timing.clj: `^long` hints and `*unchecked-math* :warn-on-boxed`. `park-until` takes a `keep-waiting?` fn, which is fine.
- show_clock.clj `tick!`: a map-threaded step pipeline at 60 Hz. I found no lazy seq or `apply` in the viewed lines (lines 196-270). I did not audit `render`'s internals, which belong to the frame_service area.
- vibes/watchdog.clj and rotation.clj: scalar math, trivial. engine.clj:508 `sort-by` runs per press, not per tick.
- `current-time-ms` and `event-time` in timing.clj use `or` on map reads. This is a real fallback chain, so leave it.

## Not touched (safety-stage, ask-first)
No item here touches the safety files.
