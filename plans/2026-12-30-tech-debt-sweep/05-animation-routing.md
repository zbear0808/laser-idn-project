# 05 · Animation and routing

Read at `120e3daba` (branch `tech-debt-sweep/review`). Paths are under `src/laser_show/` unless they start with `test/` or `plans/`. *Ran* means one headless JVM script outside the repo: no app, no suite, nothing timed.

## 1. Summary

This area is healthy. Point loops, clamps, frame building and per-point places each have one home, and most of what looks repeated has a reason. The best find is a real picture bug: every effect in a chain is built with the point count the frame had at the *start* of the chain, so whatever follows Warp, Clip or Decimate and counts points reads the wrong length. The rest is leftover shape: three readers of one keyframe animation, generic zone-stage machinery that now serves one effect, and a second composition path that only tests call. No finding is High.

## 2. Findings

### 1. Effects after Warp, Clip or Decimate use the old point count
**Jank · Med · *Ran***

- **Where:**
  - The count is read once: `animation/effects.clj:536` (`frame-context (frame/n frame)`). Every stage is then built from it, before any runs (`:443`, `:538`).
  - Its readers: `make-param-resolver` (`:695`), for Point Index, a Spread across Points and point-index keyframes; and Trace Fade (`animation/effects/intensity.clj:73`, `:83`).
  - What changes the count: Warp and Clip (`animation/effects/shape.clj:244-245`, `:562`), Decimate (`animation/effects/points.clj`), and Lens, Scanner Geometry and Grid Warp (`animation/effects/calibration.clj:99`).
- **What goes wrong:** a 13-point square, one Warp handle moved, then Intensity following Point Index from 0 to 1:

| Chain | Points | Result |
|---|---|---|
| Intensity alone | 13 | 0 to 1 along the shape |
| Warp, then Intensity | 69 | 0 to 1 over the first 13 points, then **1.0 for the other 56** |
| Warp and Intensity in two separate chains | 69 | 0 to 1 along the shape |
| Warp, then Trace Fade at beat 0.45, tail 1 | 69 | **10** points lit; 61 in separate chains |
| Decimate (128-point circle to 50), then Intensity | 50 | stops at **0.38** |

- **The copies disagree:** the same Intensity gives the right picture from the effects grid, which runs as its own chain with a fresh count, and the wrong one beside the Warp. Warp corrects the count for its own handles (`per-point-warp`, `shape.clj:225`) but for nothing after it.
- **Root cause:** a value that changes along the chain is treated as a constant of the chain.
- **Fix:** in `run-chain`, build stages up to and including a frame-op, run them, and build the rest with the new count when it changed. The unknown-effect check must still come before anything runs.
- **Needs the owner's yes:** `make-effect-stage` and `chain-run`'s `:clean?` are safety stage code and a laser's calibration uses this path. No stage moves.
- **Files:** `animation/effects.clj`, its tests. **Size M, risk Med:** the one-by-one fallback (`apply-pairs-one-by-one`) takes stages already built.
- **Tests:** `effects_bits_test`, `effects_pin_test`, `chain_cache_walk_test`, `calibration_dark_test`. Add rows for a count-changing effect followed by a point-counting one; none of the tests I searched has that pair.
- **Tried to refute:** Decimate's docstring (`points.clj:4-5`) states the limit, so it was known on 2026-11-20. Warp, an ordinary effect that multiplies the points, came on 2026-12-23 (`41bdf3fc0`), and nothing says it there.

### 2. One keyframe animation has three readers
**Parallel concept · Med · *Read*, equality *Ran***

- **Where:**
  - `animation/keyframes.clj:237`, `:254`, `:270`, `:293`: the whole params map at a position.
  - `animation/modulator_evaluators.clj:226-246`, `eval-unified-keyframe-param`: one param, interpreted.
  - `animation/modulator_evaluators.clj:284-409`: one param, compiled for each point.
- **What is common:** find the two keyframes, wrap or clamp, work out the factor, bend it, mix a number or an Oklab colour. The colour mix is written twice too: `interpolation/mixed-channel` and `colour-mixer` (`:309`).
- **What it costs:** Edge: Wrap on spatial drivers (`8a1d5e5b9`) and colour keyframes (`7f76c9ac6`, then `4b3c4ad21` "fix what the review found") each had to change the evaluators as well as a shared namespace. `spatial_keyframes_test.clj` exists largely to hold the three equal. They are equal today.
- **Fix:** delete the interpreted one. The other per-point types already do this through `at-point` (`:426`): compile, then call once. It needs a variant that passes the context, since the keyframe compiler reads it for scrolling.
- **Leave the other two apart:** one makes a map once a frame, the other an unboxed number at each point.
- **Files:** `animation/modulator_evaluators.clj`. **Size S, risk Low.** **Tests:** `spatial_keyframes_test`, `keyframes_test`, `modulation_test`, less the comparison that no longer has two sides.
- **Tried to refute:** the interpreted one is reachable, when an effect that reads its params once a frame (Reveal, Clip, Blackout) has spatial keyframes. A missing point reads the same both ways: x and y at 0 give 0.5, index and radius 0.

### 3. The zone stage is generic, for one effect
**Architecture · Med · *Read***

- **Where:** Reroute is the only zone-stage effect, and `effects_test.clj:567` pins that. It is recognised in three ways:

| Test | Reads | Used by |
|---|---|---|
| `effects/zone-effect?` (`effects.clj:43`) | `:category :zone` | `subs/timeline.clj:271`, `timeline/drop.clj:57` (visual editors), registration |
| `effects/zone-stage-effect?` (`:743`) | `:run-zones` | `services/frame_service.clj:79`, `:387`, `vibes/library.clj:137` |
| `reroute/zone-stage-ids` (`routing/reroute.clj:52`) | a literal set | `routing/refs.clj:65`, `events/show_lock.clj:72`, `views/components/grid_cell.clj:426` |

- **More scaffolding:**
  - `:run-zones` and `:reach` are functions looked up in the registry to reach the one implementation (`frame_service.clj:398-400`, `library.clj:113`); `:reach` ignores its `state`.
  - The stage resolves modulators and keyframes (`resolve-effect-params`, `effects.clj:766`) for an effect whose only param is `:modulatable? false`, so the answer is always its own table or the default.
  - `refs/stage-params` (`routing/refs.clj:66-75`) also rewrites refs in a Reroute's keyframes, which can't change its table.
- **Root cause:** `535fd1f3e` deleted the zone patterns, which needed all this, and left the frame around them.
- **Fix:** keep `zone-effect?`, which also answers for a descriptor. Drop the other two, `:run-zones` and `:reach`; the stage calls `zone-remap/run-reroute` with the effect's own params, and `library` calls `reroute/reach`.
- **Keep** `resolve-effect-params`: the exporter uses it for ordinary effects (`services/export.clj:172`), so its docstring, "For zone-stage effects", is wrong.
- **Files:** about 9 in `src/`. **Size S–M, risk Low.** **Tests:** `frame_service_test`, `effects_test`, `refs_test`, the show lock's. `zone-stage-runs-each-effects-own-stage-test` pins the indirection and goes.
- **Tried to refute:** an add-on could register such an effect, but no doc offers it. If a second zone effect is planned, keep `:run-zones` and only merge the three tests.

### 4. A second composition path that only tests use
**Parallel concept · Low · *Read*, call sites by grep**

- **Where:** `routing/compose.clj`: `contributions` (`:80`), `pictures` (`:154`), `split-sides?` (`:164`), `cue-plan` (`:189`), `cue-points` (`:257`). Outside `compose.clj`, only `compose_test.clj` calls them. The app uses `fan-out` (`:100`), `cue-pictures` and `projector-frame`.
- **What it costs:** the rule for merging a laser's halves is written per laser and per cue, and a change must keep both. `key-order` and `compare-keys` (`:22`, `:40`) are a similar pair, but `zone_remap.clj:26` still uses the first.
- **Fix:** move the slow path into the test as its oracle, and use `in-key-order` in `zone-remap`, so `key-order` can move too.
- **Files:** `routing/compose.clj`, `routing/zone_remap.clj`, `compose_test.clj`. **Size S, risk Low.**
- **Tried to refute:** as an independent oracle it is useful (`compose_test.clj:663`), so move it, don't delete it. A dead-var pass may miss these, since tests call them.

### 5. "Restart on a press" is decided in 13 places
**Reuse · Low · *Read*, counted by grep**

- **Where:** "is `:restart-on` a real source?" is written as `(not= :own …)` or `#{nil :own}` at `animation/keyframes.clj:142`, `:207`; `animation/modulation.clj:171`; `routing/target_steps.clj:142`, `:162`; `vibes/reactions.clj:122`, `:130`; `timeline/waves.clj:45`, `:77`, `:122`; `timeline/keyframe_curves.clj:179`; `timeline/poses.clj:24`; `keyframe_timeline.clj:382` (visual editors).
- Four of them then call `pulses/rebase` with their own choice of `loop?`.
- **What it costs:** the sentinel is known in 8 files. They agree today, except on a value that isn't a keyword: only `target_steps.clj:162` checks for one.
- **Fix:** in `animation/pulses.clj`, `restart-source` (config to a source or nil) and `restarted` (context, config, `loop?`).
- **Leave `loop?` to the caller:** a keyframe scroll keeps running before the first press while a once-only move rests, on purpose.
- **Size S, risk Low.** **Tests:** `pulses_test`, `keyframes_test`, `target_steps_test`, `waves_test`.

### 6. Once mode patches its end value separately for each wave
**Jank · Low · *Ran***

- **Where:** `animation/modulator_evaluators.clj:26-77`: five phase functions. Sawtooth, square and ease each test for a phase under 0.001 and substitute 0.9999 or 1.0.
- **What goes wrong:** the sawtooth applies the patch at every cycle boundary, not only at the end. With 4 periods, Min 0 and Max 1, at beat 1.0005 it gives 0.0001 where looping gives 0.9995. Square and ease don't do this.
- **How visible:** at most one tick near a boundary, so this is about the code more than the picture.
- **Root cause:** `fmod` turns the end of the last cycle into the start of the next, and each wave repairs that itself.
- **Fix:** one function gives the phase and whether the run is done. At the end it gives 1.0, not 0.0, for the waves that jump there, and the shapes read it without wrapping again.
- **Size S, risk Low.** **Tests:** `modulation_test.clj:65-85`, `:310-350`. Line 81 expects 0.0 for the sawtooth at beats 1 and 2 of 3, so that row changes.

### 7. "There and back" is written three times
**Reuse · Low · equality of the first two *Ran***

- **Where:** `pulses/step-index` `:ping-pong` (`animation/pulses.clj:190`), `target-steps/ring-index` `:bounce` (`routing/target_steps.clj:117`), `ilda/frame-index` `:bounce` (`animation/ilda.clj:378`).
- **What differs:** only negative steps. The first uses `rem`, so it is wrong below 0, which its callers never pass. For 1 to 8 places and steps 0 to 49 the first two agree, and so do their loop and scatter orders.
- **Fix:** make `pulses/step-index` floor negatives and have the other two call it. `scatter-index` already does for 3 or more places.
- **Size S, risk Low.** **Tests:** `pulses_test`, `target_steps_test`, `ilda_test`.

### 8. The "last few values" cache is copied four times, and stops working one past its size
**Reuse · Low · the cliff *Ran* for one**

- **Where:** `routing/targets.clj:159-174` (8 entries), `routing/target_steps.clj:215-226` (16), `animation/effects/calibration.clj:28-40` (16), `animation/warp.clj:327-342` (16). Each is an atom holding a vector, searched in order, oldest dropped.
- **What goes wrong:** read in a cycle, as a tick does, one more value than fits means every read misses. With 16 lasers on different RGB curves, 10 warm frames built 0 tables; with 17 they built 510, which is all of them. The same shape applies to a 9th show with tracks, or a 17th cue with steps (*Read*).
- **Fix:** one helper in `common/`, given a size and a match (`identical?` or `=`), with a size well above any real rig.
- **Leave apart:** the effect setup cache (`effects.clj:377`), the text cache and the ILDA store, which have other keys and limits.
- **Size S, risk Low.** Calibration runs through one of these, so treat that site with the safety stage's care. Time saved is *unverified*.

### 9. `routing/rig.clj` also holds scan matching and device identity
**Architecture · Low · *Read***

- **Where:** of 727 lines, about 220 are hardware identity: `:157-245` (unit ids, stable ids, output keys, IPv4 order) and `:586-727` (new ids, `settled-ids`, `match-discovered` and its notices). The rest is groups and routing.
- **What it costs:** the file had 45 commits since 2026-12-01, for two unrelated reasons. `match-discovered` has one caller (`events/handlers/projector.clj:172`), yet it sits in the namespace every engine reads.
- **Fix:** a pure `routing/rig_identity.clj` that requires `rig` for `enabled?` and `display-name`. The left-to-right order reads the IPv4 helper, so that goes where both can reach it.
- **Size M, risk Low:** a move. Do it when discovery next changes, not for its own sake.

### 10. `svg.clj` has its own `and-list`
**Reuse · Low · *Read***

`animation/svg.clj` defines a private `and-list` that matches `common/util.clj:184` for strings. Delete it and call `u/and-list`. **Size S, no risk.**

### Still open from earlier reviews
- **Tech debt 05, "ticks":** show time's runtime (monitor, snapshot, `frame-signal`) is still in a pure directory: `animation/show_time.clj`, from `STALE_MS` to the end.
- **03 #11:** `animation/effects.clj:14` still reports to `backend.output-errors`, and `replay-reports!` still repeats the reports for a cached run.
- **03 L2:** `animation/scanner_tuning.clj` still turns each frame into vectors and back. Nothing in `src/` calls it yet.

## 3. Looked at and left alone

- **A laser's audience tag and its Crowd Scanning group** (`routing/rig.clj:38-69`): one fact stored twice, with Check rig rows for when they disagree. The owner chose this over a single key (`plans/2026-12-03-safe-by-default/`, decision 1 A).
- **Zones, zone groups, targets, target steps and Reroute:** separate jobs. Groups say who is in, targets say where content goes, steps change a cue's target over time, and Reroute moves finished frames. All of them read `rig/resolve-ref` or the same `:refs`.
- **Four walks that resolve targets** (`targets.clj:192`, `:233`, `:331`, `frame_service.clj:299`): the rule is shared (`resolve-item`, `inherited`), and each walk skips different items on purpose.
- **Keyframes and automation curves:** they already share `apply-interpolation`. One holds whole poses over a period or across a shape, the other one param in beats, and `timeline/keyframe_curves.clj` converts between them.
- **Effect, modulator and preset registries:** presets are fixed data; the other two are extended at load. One registry would only add options.
- **One reader for every shape param:** tried and dropped, with reasons (`as-built-w5-effects.md`).
- **`modulated?` and `modulator-config?`:** the first is a data check for views, the second also asks the registry.
- **Clip's box cut and the safety zone's:** the same algorithm with different edge rules. The safety stage shouldn't share code with an effect.
- **The two line simplifiers** (`param_curves.clj`, `svg.clj`): one measures distance in value, the other in the plane.
- **The per-thread modulation context** (`effects.clj:320`): saves rebuilding it for each item, and is keyed by identity.

## 4. For other areas

- **Services:** `services/frame_service.clj:398` and `services/export.clj:172` are the only callers of `resolve-effect-params` in `src/` (finding 3).
- **Views:** the visual editors' `keyframe_timeline.clj:382` and `timeline/drop.clj:57` are in findings 5 and 3.
- **Timeline and vibes:** `waves.clj`, `poses.clj`, `keyframe_curves.clj` and `reactions.clj` hold 7 of finding 5's 13 sites.

## 5. Not read

- `animation/fonts/*` (glyph tables), `animation/fonts.clj` and `animation/svg_path.clj`.
- The first half of `animation/ilda.clj` (the decoder), the end of `animation/safety.clj`, and `animation/warp.clj:130-300`.
- `clj -M:callgraph` didn't finish in 200 s, so "only tests call it" in finding 4 rests on grep.
