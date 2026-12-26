# 05: the per-frame safety work (sanitize, the safety zone, projector-frame, the fit guard)

Reviewer lane 05, read-only, at `48f07a97` (`src/` is unchanged at `63e68d69`). Probes are in `~/scratch-tick-review/` (`count05.clj`, `fast05.clj`). Nothing here was timed. Every gain comes from the brief's numbers (stage probe, CPU profile), and the arithmetic is shown.

## 1. Summary

This lane covers the sanitize stage (11.8% of all CPU samples, 3.66 ms a tick at 200 lasers) and the safety part of "every laser's frame" (`guard-safety`, `normalize`, `apply-safety`, `stamp`: about 0.35% of samples, roughly 0.1 ms a tick). All of it runs on the engine threads. None of it is on the show clock's tick, so this lane does nothing for tick latency. Sanitize's cost is almost all machinery, not checking: `cue-timing/finite` (38% self), `doubleCast`, and the generic `RT.get → valAt → Util.isInteger → nth` path (about 41%) make up 84% of the stage's self samples. That is 501,000 boxed `finite` calls a tick, 5 per point, counted. A read path for `PersistentVector` points that keeps the same rule passes the old-sanitizer pins over 20,000 fuzzed frames a seed, and should cut about 2.4–2.8 ms of the 3.66 ms (*unverified*). The same fix in `safety/finite-point?` matters for any real rig with zones: the stress probe has none, so it never runs `wholly-inside?` or `clip-frame`. Total cut I think is here: about 2.5–3 ms of engine CPU a tick at 200 lasers in this scenario, about 8–9% of all samples, and as much again on a zoned rig. Everything else in the lane is under 0.1 ms. Fusing sanitize with the packet write isn't worth the contract change once sanitize is cheap (§3 F8).

## 2. The last review's findings in this lane

- **04 W4** (`good-point?`'s generic reads): **open**. Its fix is slightly **wrong** in one detail. It proposed a fast path for `Indexed` points, but `get` on an `Indexed` that isn't `ILookup` (`clojure.lang.ArrayChunk`) returns nil today, so the point is dropped. `.nth` would read its values and light it. *Ran*: `(get chunk 0)` → nil, `(.nth chunk 0)` → 0.0. The fast path has to be `PersistentVector` only, and everything else keeps `get` (F1).
- **02 F7, second half** (`safety/normalize` twice per frame): **open**. Sized here at 0.16% of samples (F3).
- **02 F7, first half / 03 #5** (the `routing-log-counter` `swap!` per frame by 200 threads): **open** at `multi_engine.clj:228` (F5).
- **03 #4** (`report-skips!` copies the whole error map per laser per frame once anything fails): **open** at `multi_engine.clj:89-104` (F4).
- **02 F8** (`fit_guard` is no cost): **right in outline**. It is 0.24% of samples (about 0.08 ms a tick), mostly the 9-key record map, not the `not-any?` scan (F7).
- **04 "sanitize's `into` copies only when the first point is lit"**: **right**. *Ran*: all 10 probe frames start blanked, 501 points, all-good path.

## 3. Findings

### F1. `good-point?` pays about 30 ns a point for machinery, not for the check (High; **safety stage: needs the owner's yes and the full gate**)
- **Where:** `src/laser_show/idn/frame_rules.clj:13-18` (`good-point?`), `:20-22` (`all-good?`), called from `:48` and `:49`. `cue-timing/finite` is at `src/laser_show/animation/cue_timing.clj:37-45`.
- **Cost:**
  - Counted (*Ran*, `count05.clj`, 10 lasers of the stress state): 501 points a frame, every point a `PersistentVector` and every value a `Double`, and 5 `finite` calls a point (25,050 for 10 frames). At 200 lasers that is 100,200 points and 501,000 `finite` calls a tick.
  - From the profile: 3.66 ms / 100,200 points = 36.5 ns a point, about 7 ns a value. The stage's self samples are `finite` 38.4%, `RT.get` 11.7%, `doubleCast` 10.4%, `APersistentVector.valAt` 9.2%, `Util.isInteger` 5.9%, `nth` 5.7%, `arrayFor` 5.4%, itable stub 4.6%, `RT.getFrom` 2.8%, `Var.getRawRoot` 1.2%.
  - The useful work (load a value, `isFinite`) is roughly the `nth` and `arrayFor` share. The rest (about 84%) is dispatch: `get` with a boxed `Long` key goes `RT.get → ILookup.valAt → isInteger → nth(int)`, and `finite` does `number?`, `double` through `RT.doubleCast`, `isFinite` and `instance? Double`, and returns an Object.
- **Fix (same rule, nothing loosened):**
  ```clojure
  (defn- finite-value? [v]
    (if (instance? Double v)
      (Double/isFinite (.doubleValue ^Double v))
      (some? (cue-timing/finite v))))

  (defn- good-point? [pt]
    (if (and (instance? PersistentVector pt) (<= 5 (.count ^PersistentVector pt)))
      (let [^PersistentVector p pt]
        (and (finite-value? (.nth p t/X)) (finite-value? (.nth p t/Y)) (finite-value? (.nth p t/R))
             (finite-value? (.nth p t/G)) (finite-value? (.nth p t/B))))
      (and (cue-timing/finite (get pt t/X)) … )))   ; today's body, unchanged
  ```
- **Why the light and the place stay the same:**
  - For a `PersistentVector` of count ≥ 5, `get` with keys 0–4 is `nth` (`APersistentVector.valAt`: `isInteger`, then `nth` inside the bounds).
  - A shorter vector falls to today's body, which returns false as before.
  - `finite` is truthy exactly when its argument is a number whose double is finite (it returns the number, and `0.0` is truthy), and `finite-value?` is true in exactly those cases. Its `Double` branch is `finite`'s own test.
  - The kept points are the same objects, the frame is the same `vec`, and the dark lead and the doubling of a lone point don't change. Nothing new reaches the wire, so the IDN bytes are unchanged.
  - It is `PersistentVector`, not `Indexed`: see §2 on W4.
  - *Ran* (`fast05.clj`): with this `good-point?` installed by `alter-var-root`, `frame-rules-test` and `frame-rules-as-before-test` pass, 0 failures. The latter checks 20,000 fuzzed frames a seed against the 309ba9f1 sanitizer: the same result by `=`, the same class and metadata, the input's own points kept, and the same throws. Its frames include `vector-of :double`, double arrays, maps, lists, seqs, nils, short and long points, Ratio, BigDecimal and Float values. In that run 556,742 calls took the fast path and 33,461 the old one.
- **Gain:** the dispatch share (about 84%) would drop to an `instanceof`, a `count` and 5 `nth`s with an `instanceof` and an `isFinite` each. My estimate is that the stage falls to 0.9–1.3 ms at 200 lasers, a cut of about 2.4–2.8 ms of engine CPU a tick (0.14–0.17 cores at 60 Hz, about 8% of samples). *Unverified.*
- **Further, small:** replace `all-good?`'s `reduce` and closure with an indexed loop over the vector, and reach `finite-value?` without a var call (`^:inline`, or a `definline`). Leave both to the JIT unless the probe shows them.
- **Pins:**
  - Tests: `laser-show.idn.frame-rules-test` (`sanitize-examples-test`, `sanitize-invariants-test`, `cut-*`), `laser-show.idn.frame-rules-as-before-test`, `laser-show.backend.streaming-engine-test`, `laser-show.output.api-test`, `laser-show.idn.reference-test` (the bytes).
  - Model rows: `SendSanitized` (step), `LitOnlyInsideZone` (P1: "a point with a NaN is inside nothing") and `SafetyLastThenSanitized` (P3). No step, order or branch moves, so by the skill's own test the model doesn't change: rerun it, move the sync commit.
  - Gate: AGENTS.md § Safety Stage's full gate (TLC run, several reviewer lenses, scorecard and a quiet timing probe), and a `Safety-reviewed:` trailer.

### F2. The same machinery in `safety/finite-point?`, which a zoned rig pays once or twice more per point (High on a real rig, none in this scenario; **safety stage: needs the owner's yes and the full gate**)
- **Where:** `src/laser_show/animation/safety.clj:222-225` (`finite-point?`), used by `wholly-inside?` (`:324-333`) and `clip-frame` (`:258-275`). Points are also read with `(pt t/X)` (`IFn.invoke → APersistentVector.invoke → isInteger → nth`) in `wholly-inside?`, `clip-frame`, `parts!` (`:194-196`) and `cut!` (`:233-235`).
- **Cost:**
  - Zero in the stage probe: the stress lasers have no `:safety` (`test/laser_show/test_support/rigs.clj:29` adds one only with `:limits`), so `apply-safety` returns at its `default-safety` check.
  - On a rig whose lasers have a limit, `wholly-inside?` runs `finite-point?` (5 `finite`, `vector?`, `count`) and 2 more boxed reads on every point, which is at least sanitize's 36 ns a point. A frame with one point outside then pays `clip-frame` too (`finite-point?`, `blanked?`, `parts!`'s 4 reads), and with blocked areas `hold-dark-jumps` on top.
  - So at 200 zoned lasers with 500 points, about +3.7 to +8 ms of engine CPU a tick (*unverified*: one or two sanitize-sized passes).
- **Fix:**
  - The same `PersistentVector` fast path for `finite-point?`. Its rule already demands `vector?`, and a non-`PersistentVector` vector keeps today's body.
  - Read `x` and `y` with `.nth` on a `PersistentVector` where `clip-frame` and `wholly-inside?` already know the point is a ≥5 vector (after `finite-point?`).
  - Better, one shared `t/finite-point?` (public in `animation/types.clj`) used by both `frame_rules` and `safety`, so the two rules can't drift.
- **Light and place:**
  - Same argument as F1. `finite-point?` today is `(vector? pt)`, `(<= 5 (count pt))` and 5 `finite` on `(pt i)`, and `(pt i)` on a vector is `nth` in bounds.
  - *Ran* (`fast05.clj`): `safety-test` and `safety-as-before-test` pass with the fast `finite-point?` installed (part of the 26 tests, 443,434 assertions, 0 failures).
- **Pins:**
  - Tests: `laser-show.animation.safety-test`, `laser-show.animation.safety-as-before-test`, `laser-show.backend.multi-engine-test`, `laser-show.backend.calibration-dark-test`, `laser-show.animation.test-pattern-test`.
  - Model: `ShowThroughSafety` and `PatternThroughSafety` (steps), `LitOnlyInsideZone` (P1). The model trusts the geometry and doesn't move.
- **Probe:** the stage probe run on a `rigs/rig-state … :limits` stress rig, half the lasers wholly inside their limit and half not. Report `frames` before and after. This also measures F2's cost, which nobody has yet.

### F3. `apply-safety` normalizes the zone `guard-safety` just normalized (Low; **safety stage: needs the owner's yes and the full gate**)
- **Where:** `src/laser_show/backend/multi_engine.clj:146` normalizes, then `:147` calls `safety/apply-safety`, which calls `normalize` again at `animation/safety.clj:342`.
- **Cost:**
  - Counted (*Ran*, `count05.clj`): 20 `normalize` calls for 10 frames. The first, on nil, returns `default-safety` at once. The second runs the full path on the default map (`reduce-kv` over the keys, `rect`'s `every? cue-timing/finite` and a new limit vector, `mapv` over blocked areas).
  - Profile: `apply_safety → normalize` 87 samples plus `Util.equiv` 26, which is 0.16% of all samples, about 0.05 ms a tick at 200 lasers (0.16 / 1.8 × 0.61 ms). A zone with blocked areas costs more a call, but still microseconds per laser.
- **Fix, either of:**
  - (a) `normalize` returns its argument when it is `(identical? s default-safety)`. This catches only the default.
  - (b) Split `apply-safety` into the public fn (normalize, then apply) and a private `apply-normalized`, which `guard-safety` calls through a public name such as `safety/apply-safety*` with the zone it already normalized.
  - Either way, the zone still comes from the frame's own snapshot and is normalized on that frame, so an unreadable zone is still dark from the first frame. Don't move normalize to routing-build time (02 F7 rightly rejected that).
- **Light and place:** identical. `normalize` is idempotent on its own output: the corners are ordered and clamped already, and the numbers are doubles. *Ran*: (a) installed passes the four namespaces above.
- **Pins:** model rows `ZoneUnreadable` and `ShowThroughSafety`, invariant `DarkWhenZoneUnreadable` (P2a). This changes no order and no failure path, but it does touch `guard-safety`'s call, so rerun TLC.

### F4. `report-skips!` copies the whole error map on every frame of every laser while anything fails (Med; high with many failing keys; in the model's scope)
- **Where:** `src/laser_show/backend/multi_engine.clj:89-104`, called on every drawn frame at `:122`, on an empty chain too (on purpose, FS3). `output-errors/snapshot` is at `output_errors.clj:97-100`.
- **Cost:** none in the probe (nothing fails). Under failure, the cost is lasers × 60 × (`update-vals` + `select-keys` over every failing key) + 2× `flatten-chain`. With 200 `[:engine id]` keys that is 12,000 copies a second of a 200-entry map (*unverified*, 03 #4's estimate).
- **Fix:**
  - `output-errors/failing-key?` (a `contains?` on the deref'd map).
  - When `(flatten-chain items)` is empty, go straight to the two `ok!`s: they are what FS3 needs.
  - Otherwise test `(failing-key? (effects/effect-error-key e))` per item, with no snapshot.
- **Light:** none: this is status only. **Pins:** `ErrorWhenForcedDark`, `OkOnlyWithoutCause` and `ErrorOnlyWithCause` (P4a–c), and `replay.clj` (FS3 is the one to watch).

### F5. `(swap! routing-log-counter inc)` per frame on one atom shared by every engine thread (Low; touches `projector-frame`'s helper)
- **Where:** `src/laser_show/backend/multi_engine.clj:228` (`show-frame`).
- **Cost:** 27 samples single-threaded (0.04%). Live, 200 threads CAS the same cache line in the burst after each tick. *Unverified*, and lane 06 owns the contention question.
- **Fix:** `(when (dev-config/idn-stream-logging?) (swap! …))`, or a per-provider volatile.
- **Light:** none: the value feeds only `log/debug`. It sits inside `show-frame`, which `projector-frame` calls, so by the letter of § Safety Stage get the owner's yes. TLC is unaffected (log text is outside the model).

### F6. `stamp`'s `merge` of two `select-keys`, and three metadata rebuilds a frame (Low)
- **Where:** `multi_engine.clj:134-137` (`stamp`, 46 samples, 0.07%, about 0.02 ms a tick), `:244` (`vary-meta … assoc :fit`), and `:268-269` (the provider's `smooth` plus a second `vary-meta`).
- **Fix:** build the meta map directly (`:tick`, `:at-ns`, and the request's two keys only when present, as `select-keys` does now), and put the smoothed `:fit` in once.
- **Light:** none: metadata only. But `stamp` runs inside `guard-safety`, so this needs the owner's yes by the letter. Pins: `multi-engine-test`, which reads `:present-at-ns`, `:point-budget` and `:fit`.

### F7. `fit-guard/guard` builds a 9-key record map per laser per frame (Low; not the safety stage)
- **Where:** `src/laser_show/animation/fit_guard.clj:257-262` (`record`: 9 keys, so a `PersistentHashMap` rather than an array map; `BitmapIndexedNode.assoc` is 4.6% of the frames stage's self samples), then `recount`, `drawn`, `assoc :regions` (`frame_service.clj:475`) and `smooth`'s `assoc` (`:250-279`).
- **Cost:** `guard` is 169 samples (0.24%), about 0.08 ms a tick at 200 lasers. `not-any? lit?` stops at the first lit point (point 2 here).
- **Fix:** drop `:scan-rate` and `:min-fps` from the per-frame record. Both are the laser's settings, and `smooth` reads `:min-fps`, so pass them alongside instead. That gets it to 7 keys (an array map). Or return a defrecord.
- **Light:** none: the fit guard runs before calibration and the zone, and this doesn't touch the frame. Pins: `fit-guard-test`, the fit-guard parts of `frame-service-test`, and the load-meter UI tests.

### F8. Fusing sanitize with the packet write (design note; **safety stage: needs the owner's yes and the full gate**; not recommended)
Two shapes:
- **(a) Move the cleaning into the IDN encoder.** `write-point!` already unboxes all 5 values (`stream.clj:193-200`), so an `isFinite` there is nearly free. The header's `total-size` and point count are written before the points, though, so a fused writer has to write optimistically and, on the first bad value, start over through `sanitize-frame` (rare). It also has to check the first point for the dark lead, and the count for the lone-point rule. What it costs the stage order:
  - **C-1 and model P3 (`SafetyLastThenSanitized`) stop being true as written.** The built-in driver would get frames that weren't cleaned, and the frame rules would exist twice (`frame_rules` for the add-on drivers, LSPS and the offline render, and the encoder for IDN), which invites drift.
  - The safety zone would still be the last stage that moves points. But "every driver gets sanitized frames" would become "every driver but IDN", and `SendSanitized` would have to split by driver.
  - `prepare`, the stats and the `:fit` read would see a frame that isn't sanitized.
  - Gain over F1: only what is left of sanitize after F1, about 1 ms a tick at 200 lasers (*unverified*). Not worth a contract change.
- **(b) Keep the order, change the representation.** `sanitize-frame` stays the engine's last step, but it writes the points it keeps into a packed primitive frame (5 doubles a point) as it checks them, and the encoder and `laser-show.output.api` read from that. C-1 already says a frame is opaque, read only through `api`, and "its Clojure type can change", so no contract line moves and P3 holds. It saves the encoder's 5 boxed reads a point. The profile shows those are small: `write-point!`'s `doubleCast`, `arrayFor` and the point reads are about 2–3% of samples, about 0.6–0.9 ms a tick, while its real cost is the config dispatch, which is lane 04's. Effort L, because every reader of a sanitized frame changes: `api`, LSPS, `cut-frame`, the ILDA export in `offline_render`, `output-watch`, the recording test driver and the stats. That belongs to lane 07 (frame representation).
- **Rejected:** skipping sanitize's scan when `apply-safety` has already proved every point finite (its non-default paths drop non-finite points). The default zone returns the frame untouched and unchecked, and a mark in metadata would be forgeable upstream and overwritten by `stamp`. Sanitize has to stay an independent last check.
- **Not a cut:** sanitizing or clipping one copy before `point-budget/fill`. `fill` before the zone is pinned (the skill names "`fill` after `apply-safety`" as a caught break), and the join between copies is itself a move the zone must clip.

## 4. Proposed cuts

### Quick wins
1. **F1, `good-point?` fast path** (S). File: `idn/frame_rules.clj`. Steps: the `finite-value?` and `good-point?` above, a `(:import [clojure.lang PersistentVector])`, and type hints (the file has no `*warn-on-reflection*`: add it). Risk: low. It is pinned by the as-before fuzz test, which passed with it (*Ran*). Needs the safety gate and the owner's yes. Probe: the stage probe's "every laser's sanitize" (expect 3.66 → about 1 ms at 200), and a scorecard line for `sanitize-frame` on a 500-point frame (bytes per call should stay about 0).
2. **F3(a), `normalize` short-circuit on `default-safety`** (S). File: `animation/safety.clj`. Probe: the stage probe's `frames` (expect about −0.05 ms). Needs the safety gate.
3. **F5, the counter behind the logging flag** (S). File: `backend/multi_engine.clj`. Probe: the live run's engine CPU (lane 06).

### Medium refactors
4. **F2, one shared `finite-point?`** (M). Files: `animation/types.clj` (new public `finite-point?`), `animation/safety.clj`, `idn/frame_rules.clj`, with `nth` reads in `wholly-inside?` and `clip-frame`. Add `:limits` to a stress-probe variant first, so the cost is measured before and after. Needs the safety gate.
5. **F4, `report-skips!` without the snapshot** (S–M). Files: `backend/output_errors.clj` (`failing-key?`) and `backend/multi_engine.clj`. Probe: the live run with 200 seeded `[:engine id]` keys (03's probe), plus TLC and `replay.clj`.
6. **F6 and F7, the metadata and record maps** (S each). Probe: the scorecard's bytes per `projector-frame` call.

### Larger efforts
7. **F8(b), a packed sanitized frame** (L): only together with lane 07's representation work. It needs the owner's decision on the frame type that `api`, LSPS and the add-ons read. C-1 is unchanged in letter; the add-on API changes if any add-on reads frames other than through `api`.

## 5. Order and dependencies

- F1 first. It is the only cut here worth milliseconds, and it stands alone. Do it as one safety-gated change with F3(a), so the gate (TLC, reviewers, scorecard, quiet probe) runs once.
- F2 next, after a zoned stress probe exists, so its cost and gain can be measured. The probe change is test-only and free to make.
- F4 and F5 touch `multi_engine.clj` alongside lane 06's engine-thread work. Coordinate them there, and run F4 with `verify-safety-stage`.
- F8(b) waits on lane 07. Lane 04's encoder fix (config dispatch) is far larger than anything fusion could add.

## Probes that would settle each claim (for the one agent alone on the machine)

- F1, F3: the stage probe at 50, 100 and 200 (`sanitize` and `frames` medians) before and after, plus a scorecard line for `sanitize-frame` on the stress frame.
- F2: a stage probe whose stress rig has `:limits` (half the frames wholly inside, half crossing), before and after.
- F4: a live run with 200 seeded failing keys, comparing engine cores.
- F5, F6, F7: the live run's engine CPU, and the scorecard's bytes per `projector-frame` call.

## Verification of the High findings (2026-12-19, a second reviewer at HEAD)

- **F1 (`good-point?` fast path): confirmed, gain overstated.** 500 cases (20 point shapes × 25 values, including `vector-of`, subvec, list, ArrayChunk, records, `object-array`, int-keyed maps, MapEntry, Ratio, BigDecimal 1e400, BigInt, Float NaN, ±Inf, nil, strings, chars): 0 mismatches against today's `good-point?`. `finite`'s self time is partly where each boxed Double is first loaded, which the fast path still pays. **Corrected: sanitize 3.66 → about 1.0–1.6 ms, a cut of about 2.0–2.7 ms** (unverified).
- **F2 (`safety/finite-point?` fast path): confirmed but overstated, and the shared-predicate option would move light.** Zero in the stress probe (no `:limits`). One shared `t/finite-point?` can't hold both rules: sanitize keeps points the zone drops (`object-array`, int-keyed maps); only a shared `PersistentVector` branch may be factored out. High only at 200 zoned lasers (about 0.2 ms a tick at 10); the +3.7–8 ms is an extrapolation.
- **F4 (`report-skips!` copies the error map): confirmed; it is the safety stage too.** `report-skips!` runs inside `projector-frame` and `guard-safety`'s test-pattern path and is a P4 status path in `verify-safety-stage`: it needs the owner's yes, TLC and a `Safety-reviewed:` trailer. Cost grows with the square of failing lasers; better to read the error map once per call, uncopied.
