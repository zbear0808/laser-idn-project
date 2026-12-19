# Lane 2: composition and routing at 200 lasers

Reviewer, read-only. Branch `stress-200-lasers` at `0636c4ed` (no `src/` change since `103a8044`, so the line numbers hold for both). Nothing was timed. Every gain below is *unverified* unless it says it comes from the brief's numbers, and each one names the probe that would settle it.

## 0. What the brief's numbers already show

`me/projector-frame` for every laser: 0.55 / 1.84 / 6.7 ms at 50 / 100 / 200 lasers. Fit to `a·N + b·N²`:
- from the 50 and 200 rows: b ≈ 150 ns per (laser, key) pair, and a ≈ 3.5 µs per laser;
- the fit predicts 0.35 + 1.5 = 1.85 ms at 100, against 1.84 measured.

So at 200 lasers about **6.0 of the 6.7 ms is the N² term**, and the per-laser work (fit guard, calibration, the default zone's pass-through) is only about 0.7 ms. In this scenario a cue has N keys (one zone group per item), so the N² term is lasers × the cue's keys. Only one loop in this lane has that shape: `compose/contributions` (F1).

The show clock's tick: median 8.1 ms, p95 14.2 ms. `status-step` runs `cue-warnings` every 250 ms (`show-time/frame-stats-interval-ms`), which is 1 tick in 15, or 6.7 % of ticks. That is more than 5 %, so the p95 lands on those ticks. `cue-warnings` runs the same N × keys loop (F2): 40,000 pairs × 150 ns ≈ 6 ms, which matches the 6.1 ms gap between p95 and median. The CPU profile's "status/cue-warnings 6 % of the show clock" agrees: 6 ms / 15 ≈ 0.4 ms per tick on average.

## Findings

### F1. Every laser walks every key of every cue: N lasers × K keys per tick (high)
- **Where:** `routing/compose.clj:74-88` (`contributions`), called through `pictures` (`:104`) from `projector-frame` (`:184`). Reached from `frame-service/laser-frame` (`services/frame_service.clj:465`) through the `laser-frames` delays (`:475`), on each engine thread.
- **What it costs:** for each laser, `contributions` maps over the whole of `zone-frames` (200 entries). For each one it runs:
  - `(seq f)`, which builds a ChunkedSeq;
  - `rig/key-refs`, which builds `[k]` for a keyword key;
  - `u/mapcatv`, which is `into []` with a `mapcat` transducer: a transient, about five closures, and `preserving-reduced`;
  - `rig/resolve-ref-for`, which does two hash lookups into `:by-laser` and returns `[]`.

  It all goes through a lazy `keep` over the map's seq. 199 of the 200 keys don't reach the laser.
- **The numbers:** 40,000 pairs per tick, about 6.0 ms of CPU per tick across the engines (from the brief's numbers, §0), so about 0.36 cores at 60 Hz.
- **Garbage, *unverified*:** by reading, about 400-500 B per pair, so roughly 16-20 MB per tick, or about 1 GB/s at 60 Hz. That is a candidate for part of the unexplained engine CPU, through allocation and young GC.
- **Fix:** invert the loop so each laser touches only what reaches it. Two shapes, both O(entries) per tick instead of O(lasers × keys):
  - (a) Build, once per cue per tick, `ref → [key …]` in key order: one pass over the cue's keys, sorted once. Each laser then joins its own refs (the new projector → groups index, §Index) against it, then sorts and dedupes its few hits.
  - (b) Build, once per tick, a shared `pid → [contribution …]` per cue from `(:refs routing)`, the existing group → projectors index. Put it in one delay next to `laser-frames`, which every per-laser delay derefs. Walking the keys in key order makes each laser's list come out already sorted, so the per-laser `in-key-order` sort goes away.

  Either way, a vector key keeps every one of its refs' entries for the laser, in ref order, so `region-of` and `agreed` see what they see now.
- **Gain:** about 6 ms of CPU per tick at 200 lasers, from the numbers. `projector-frame` for every laser should fall to about 0.7-1 ms, and the garbage goes with it (*unverified*).
- **Risk:** low. Composition stays pure, and `compose_test` pins the order, regions and sides. Add a property test: the new index gives `=` frames to today's `projector-frame` over random rigs and cues.
- **Outside lane 2:** `compose/projector-frame` is not the safety stage (`me/projector-frame` is), and nothing changes on the wire.

### F2. `cue-warnings` repeats F1's loop on the show clock every 250 ms: the tick's p95 (high)
- **Where:** `routing/compose.clj:232-255`, through `cue-points` (`:196`) and `pictures`, for every output and every cue. Called from `services/show_clock.clj:117-125` in `status-step` (`:148`) after `publish!`.
- **The numbers:** 40,000 pairs on a single thread, about 6 ms on one tick in 15. That is the tick's p95 of 14.2 ms against a median of 8.1 (from the brief's numbers, §0). It doesn't delay that tick's frames, because publish comes first, but it eats the 60 Hz margin: the next tick starts late whenever the render grows.
- **Fix:** take it out of the loop with F1's index: visit only the lasers each cue reaches. Or have `projector-frame` return each cue's `plan-points` with its frame, since it already builds every cue's plan. `plan-points` doesn't change with `split?`: a picture moves between buckets, but no frame is added or dropped. Then `cue-warnings` reads the tick's `:composed` delays, which the engines have already forced, instead of composing a second time.
- **Gain:** about 6 ms off every 15th tick. The p95 should fall close to the median, about 8-9 ms, from the numbers.
- **Risk:** low. Reading `:composed` from the show clock can block briefly on a delay an engine is still computing. With no engines streaming, it forces every laser's compose, which is what it does today.

### F3. The preview's `:points` joins every cue's frames: 100 k points per tick (medium, only with the preview open)
- **Where:** `services/frame_service.clj:484-497` (`preview-data`) and `:448` (`ref-frames`), as a delay in the snapshot (`show_clock.clj:250`), forced by `views/components/preview.clj:128`.
- **What it costs:** `:points` concatenates all 200 × 500 points, plus blanking, into one transient vector on whichever thread derefs it first, the FX thread. It is built even when no cell has the no-target view. `ref-frames` also sorts each cue's keys and concatenates per ref.
- **Also:** `preview.clj:136` compares `drawn`, the points vectors, with `=`. With no motion that walks all 100 k points.
- **Fix:**
  - Make `:points`, and each ref's frame in `ref-frames`, a delay of its own, so a cell pays only for its own target. A laser cell already reads `:composed`.
  - Compare `drawn` with `identical?` on the points, and `=` on the rest.
- **Gain:** about 0.5-1.5 ms per preview frame on the FX thread at 200 lasers (*unverified*).
- **Probe:** with the preview open on a laser cell, time `(deref (:preview (show-time/latest)))` on the stress state.
- **Risk:** low. The live stress run is headless, so its numbers don't include this.

### F4. Rebuilding the routing is quadratic in groups × lasers, and it reruns on every `:projectors` edit, such as a zone drag (medium, only while something is edited)
- **Where:**
  - `routing/rig.clj:341-356` (`ref-entries`): for each custom group, `members` filters the whole order with `(some #{g} …)`, which builds a set per laser. That is 200 × 200 = 40 k sets.
  - `:411`: `:by-laser` adds `group-by` per ref.
  - `:450-462` (`compute-refs`): `in?` is `some` over each auto group's entries, so 200 × 5 × up to 100.
  - Every safety, fit or enabled edit, and a drag writes one per event, changes the identity of `:projectors`. `cached-routing` (`:440`) then rebuilds on the show clock thread, inside a tick.
- **Fix:** invert `:member-of` once into group → members, one pass over the memberships, in rig order. Build projector → refs in the same pass (§Index). Both are linear.
- **Gain:** a few ms per rebuild at 200 lasers (*unverified*).
- **Probe:** time `(rig/routing (rig/routing-inputs s))` on the stress state.
- **Risk:** low, because `routing` is pure. Rig order and join order are the contract to keep (see the `rig_test` tests).

### F5. Full routing rebuilt with no cache off the show clock (low)
- **Where:**
  - `routing/target_steps.clj:275` (`routing-now`, used by the steps window's `warnings` and `fold-text`, which the UI calls);
  - `services/frame_service.clj:124` (`render-context` for renders the show clock didn't set up);
  - `services/offline_render.clj:81`, once per export, which is fine.
- **What it costs:** each call is F4's cost, on the FX or event thread, each time the steps window recomputes.
- **Fix:** one memoized routing per state slice, keyed like `cached-routing`. Or have these callers need only `:refs`, so they read the new index.
- **Gain:** *unverified*.

### F6. `zone_remap/rekey` sorts with tuples (low, only with a Reroute on)
- **Where:** `routing/zone_remap.clj:23`: `sort-by (comp compose/key-order first)` builds a tuple per comparison, and `:19` uses `mapv` over every key on every tick while a Reroute is on.
- **Fix:** `compose/in-key-order`, which exists for this.
- **Gain:** small, O(keys log keys) tuples per cue per tick (*unverified*).

### F7. A shared atom swapped on every frame by 200 threads, and the zone normalized twice per frame (low; the second is the safety stage)
- **Where:**
  - `backend/multi_engine.clj:228`: `(swap! routing-log-counter inc)` on every frame of every laser, only for a debug log. One contended CAS line across 200 threads, about 12 k a second. Fix: count per engine, or check `idn-stream-logging?` before the swap. Lane 3's area as well.
  - `backend/multi_engine.clj:146` plus `animation/safety.clj:342`: `safety/normalize` runs on the raw zone twice per frame per laser, once in `guard-safety` and again inside `apply-safety`. The routing normalizes the same zone once per change (`rig.clj` `halves`). **Safety stage: needs the owner's yes and the full model-check/review gate.** Normalizing once per routing change and passing the result would keep fail-dark only if a parse failure still darkens that laser from the first frame. Don't do it as part of this work.
- **Not in the stress state:** the stress projectors have no `:safety`, so `apply-safety` passes through, and the stage probe doesn't include `wholly-inside?` over 500 points per laser. A real rig's zones add that cost. The probe should add `:limits` (`rigs/rig-state` supports it) to measure it.

### F8. `fit_guard` is not a cost here (no finding)
- `animation/fit_guard.clj:247-279` (`guard`): `not-any? lit?` stops at the first lit point.
- `(<= n b)` passes a 500-point frame through at the default budget.
- The record map is about 1 µs per laser.
- Thinning (`thin`, `shares`) runs only when a frame is over budget, which doesn't happen in this scenario.

Low priority. `shares` sorts with vector keys per run if a low-scan-rate rig makes it hot.

## Index: projector → zone groups, and zone group → projectors

### What exists now (in `rig/routing`, cached per change by `cached-routing`)
- `:refs`, ref → `[[pid region side] …]` in rig order. This is already zone group → projectors, with the half and side of each entry. Readers: `resolve-ref`, `zone-remap/routing-ctx` (`known?`), `target-steps` warnings and `fold-text`.
- `:by-laser`, ref → {pid [entry …]}. A membership test, used only by `resolve-ref-for`, which is called only from `compose/contributions` and `heaviest-item`. It answers "does this ref reach this pid", asked 40 k times a tick (F1). It never answers "which refs reach this pid".
- Projector → refs exists only outside the routing:
  - `rig/refs-for` and `compute-refs` (`rig.clj:450-474`) are built from `state` and cached in a process-wide `defonce` atom `!refs`, keyed on `:projectors` and `:rig` identity. Two states read alternately (offline render or tests against the live state) thrash it. Readers: `rig/reaching` and `refs-reaching` (`vibes/library.clj:81`, `:432`).
  - `:member-of`, pid → custom groups only, is in `rig-inputs`. It is recomputed by every caller of `rig-inputs`: the subs in `subs/routing.clj:30`, `:249` and `subs/projectors.clj:379`, and `matrix`, `ref-marks` and `ref-entries`.

### Proposed (input to `plans/2026-12-18-routing-index/00-plan.md`)
- **Projector → refs:** `:laser-refs {pid [ref …]}` in join order (`:all` unless the laser is excluded, then its custom groups, the auto groups and its own `:auto.laser/<id>`). Or a pid → {ref [entry …]} form, so each entry's region and side come with it.
- **Group → projectors:** keep `:refs`. Add group → members `[pid …]`, distinct and in rig order, if the UI wants counts and marks without walking entries.
- **Where to build them:** both are built in `routing` from one pass over `:member-of` and the auto fold, which also fixes F4.
- **Per-cue index:** neither index removes F1 alone. F1 also needs a per-cue, per-tick ref → keys index (or shape (b) in F1), because a cue's keys are known only after render.

### What would use them, and what they replace
1. `compose/contributions`, `projector-frame`, `cue-plan`, `cue-points`, `split-sides?` and `heaviest-item`: the laser's refs joined against the cue's ref → keys. This replaces the per-laser scan of all keys and `resolve-ref-for`, and with it, likely `:by-laser` (F1, F2).
2. `compose/cue-warnings`: visits only the lasers each cue reaches, through group → projectors (F2).
3. `rig/ref-entries`: `members` becomes the inverted index, replacing the groups × lasers scan (F4).
4. `rig/refs-for`, `compute-refs` and `!refs`: these become a lookup in `:laser-refs`, and the global atom goes. **Decision for the plan:**
   - `reaching` also answers for disabled lasers, which the routing leaves out, so it would keep its `stored-refs` branch.
   - Its callers in `vibes/library` take `state`, not a routing, so they need a memoized routing from state, or keep a small cache of their own.
5. `rig/ref-marks` (`:537` `u/seek` over a group's entries for auto rows, `:544` `(some #{ref} …)` for custom rows) and `rig/matrix`: about 207 rows × 200 lasers = 41 k cells, rebuilt on every `:projectors` change on the FX thread. The lookups would become O(1) (*unverified* cost today).
6. `subs/routing.clj:30` (`ref-reach`, which counts distinct pids per ref by rebuilding `ref-entries`) and `group-members` (`:249`): they would read the counts and marks from the index.
7. `target-steps/warnings` and `fold-text` would read `:refs` from the memoized routing (F5).
8. The preview's `ref-frames` (F3) could stay per ref. It doesn't need the projector → refs index.

### Invariants the plan must keep
- Rig order within a group, and join order within a laser (what `refs-for`'s docstring says).
- Each entry's `[pid region side]`: a middle laser's halves, and a single laser's `:L`/`:R`.
- Enabled-only for the routing indexes.
- A missing ref resolves to `[]`.
- Built in `routing`, so `cached-routing` caches it by the identity of the five inputs.
- `zone-remap`'s `known?`, which is "any ref the rig knows".

## Top three, ranked, with the probe for each
1. **F1, the inverted index for composition:** about 6 ms of engine CPU per tick at 200 lasers, from the numbers, and most of this section's garbage. Probe: the stress stage probe's `me/projector-frame` row at 50 / 100 / 200 before and after. It should become linear, about 0.7-1 ms at 200. Also the scorecard's bytes per `compose/projector-frame` call, and an A/B of the live run's engine CPU and GC.
2. **F2, `cue-warnings` on the index or on `:composed`:** about 6 ms off every 15th tick, the tick's p95 of 14.2 ms, from the numbers. Probe: the stress probe's `show-clock/tick!` p95 and max before and after, and the time of one `compose/cue-warnings` call on the stress snapshot.
3. **F4, a linear routing build (with the index):** probe: time `rig/routing` on the stress state, plus a live run while dispatching a safety-zone edit every tick, watching the tick's p95.
