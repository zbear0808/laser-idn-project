# Frame copying: what copies a frame's points, and what to do about it

**Status:** In progress (phase 1, the prototypes `4102bf8b`…`03cf2de2` and the review's fixes on `frame-copying/investigate`, ready to merge; the owner's answers 2026-12-04)   **Last verified against:** `03cf2de2` (on master `09c9d609`)
**Depends on:** none   **Supersedes:** none   **Related findings:** `plans/2026-12-02-encode-garbage.md` (the encoder and the sanitizer: phase 4 here), agent practices review 16 §5 (the allocation scorecard), the integrator's profile in `handoff/`

Tier 1 for phases 1, 2 and 5: no state, event, effect, saved file or wire byte changes; frames stay identical. Phase 3 is on AGENTS.md's safety list: the owner said yes (Q1, 2026-12-04), as a refactor with its pin first and a `Safety-reviewed:` trailer. Phase 4 is the encode-garbage plan, as written. Phase 6 (a primitive frame) and phase 7 (a GC probe) are Future.

## Start here

The owner asked (2026-12-04): reduce copying our vectors, then see what tightening, a known length or anything else buys. What we found, in short:

- **At the realistic load, vector copies are not the cost.** The joins were 22 KB of a 4.9 MB tick. The bytes are per point: every effect makes a new `[x y r g b]` (160 bytes, boxed doubles) and boxed its arguments on the way, and the safety stage's clip allocates about 1.75 KB a point of a frame its zone clips (1.31 MB for Laser 2's 745 points).
- **At the stress load, the biggest copier was the fit guard, not compose:** 471 MB of a 1.04 GB tick, 89.8 % of it boxed `Long`s in its thinning loop. compose's joins were 19 MB.
- **"Pre-size when the length is known" doesn't apply to PersistentVector** (§9.1): the lever is fewer passes, fewer transients and no boxing, which the prototypes do.

Done, each a commit with its numbers in the message (§4.1): P1 the fit guard thins with primitive indexes (`4102bf8b`); P2 a laser's frame is one join on one transient (`fe5b362c`); P3 the routing indexes each ref's entries by laser, and `zone-index` uses no regex (`8388d065`); P4 static resolvers take three fixed arguments and point updates take primitive doubles (`03cf2de2`, the scorecard's baselines lowered). The probes are in `probes/` (§8.3).

The owner answered §11 on 2026-12-04: "go with your recommendations" (§11 has each answer). The stress load stays a probe, not a target (Q3).

**Next is** the integrator's merge of phase 1 into master (Q2): the review's findings are fixed and the full suites passed on the final tree (As built, "Review fixes"). After that, phase 2, with phases 3 and 4 as lanes beside it (§10).

Read first: §1's table, then §4.

## 1. Current behaviour: every copy of a frame (file:line at `03cf2de2`)

A point is `[x y r g b]`, a PersistentVector of five boxed Doubles: 40 bytes of vector, 40 of its `Object[]` tail, 16 for each Double that isn't a shared constant, 160 in all. A frame is a vector of points. Writing one slot of a frame's vector costs about 5 bytes (its share of the 32-wide leaf arrays). So a stage that *re-points* a frame (new vector, same points) is cheap in bytes, and one that makes *new points* is not.

**The copy map** (`probes/copy_map.clj`: every stage wrapped through its var; ThreadMXBean bytes per tick, exclusive of the stages it calls; one thread does the whole tick, so µs add up across lasers that the app runs on 100 engine threads). Apple M1 (8 cores, 16 GB), Java 25.0.5, escape analysis off and SerialGC, as the scorecard counts. Before at `8b3f8bac` (load 2.8–3.4), after with the four prototypes (load 6.0–7.1, so after-µs read high); both before the rebase onto master `09c9d609` (As built). "new pts" are point objects not in the stage's input; "slots" are vector slots written.

**Realistic:** legacy-shows-test's rig (Lasers 1–3 in All, Laser 2 the split middle with a smaller safety zone, Crowd out of All) under Left / Right; three cues of 739 points rendered (a 128-point circle turning, a wave in zone A and a star in zone B, a beam fan); an FX cell of Intensity and Scale; Laser 1 calibrated with RGB curves and a corner pin, Laser 3 with a corner pin. 1,733 points composed across the lasers.

| Stage (who calls it) | file:line | What it does to points | calls | new pts | slots | bytes/tick before → after | µs/tick before → after |
|---|---|---|---|---|---|---|---|
| 1 generate (the clock's render) | `animation/presets.clj:150`, `generators.clj:40-332`, `types.clj:73` | every point new | 4 | 739 | 739 | 252,888 → 252,888 | 101 → 93 |
| 2 item effects | `services/frame_service.clj:229` → `animation/effects.clj:405` | a new point per point each effect changes | 4 | 369 | 370 | 251,160 → 238,632 | 87 → 92 |
| 3 group and zone joins | `frame_service.clj:294-306`, `:355-370` | re-point (`concatenate-frames`) | 0 here | | | | |
| 4 zone stage | `frame_service.clj:406` → `routing/zone_remap.clj:321` | moves frames between keys; joins those that meet | 0 here | | | | |
| 5 global effects (once per picture) | `frame_service.clj:350` | as 2 | 4 | 739 | 739 | 544,696 → 367,336 | 110 → 108 |
| 6 compose, each laser (engine threads) | `routing/compose.clj:202` | re-point (join), new points in a fitted half and each jump | 4 / 39 joins → 3 | 512 | 1,589 → 1,346 | 159,561 → 148,969 | 124 → 96 |
| 7 fit guard | `animation/fit_guard.clj:223` | thins (re-points) over budget; dims (new points) | 3 | 0 | 0 | 3,192 → 3,192 | 5 → 5 |
| 8 projector effects | `backend/multi_engine.clj:104` | as 2 | 3 | 988 | 988 | 1,324,408 → 804,824 | 276 → 206 |
| 9 safety zone (safety list) | `animation/safety.clj:270` | as is inside a zone; clips (new points) when not | 3 | 17 | 745 | 1,306,552 → 1,306,552 | 334 → 334 |
| 10 sanitize (safety list) | `idn/frame_rules.clj:19`, called at `backend/streaming_engine.clj:586` | as is, or a dark point in front (re-point) | 3 | 0 | 0 | 69,800 → 69,800 | 98 → 91 |
| 11 encode (wire format) | `idn/stream.clj:395`, `:289`; `idn/hello.clj` | reads every point into a ByteBuffer | 3 | | | 783,737 → 783,737 | 469 → 453 |
| cue warnings, a run (the clock, 4 a second) | `compose.clj:274` | reads | 1 | | | 66,039 → 61,943 | 33 → 30 |
| preview (the screen forces it) | `frame_service.clj:560` | re-point: the master view and each ref's frame | 1 / 11 joins | 8 | 973 | 25,472 → 19,448 | 42 → 40 |
| the whole tick | | | | | | **4,860,916 → 4,130,733 (−15 %)** | 1,930 → 1,832 |

**Stress:** the handoff's load, rendered: the shared rig's 100 lasers (Front 1–45, Mid 41–70, Back 71–100), 10 cues each with three 1,000-point circles turning, on All, zone *c* mod 3 and a union of two zones, under four FX (Intensity, Scale, Rotation, Hue Shift). Each laser composes about 20,500 points; at 25 kpps and 20 fps its budget is 1,250, and the guard's 60 % floor keeps about 12,300 (not the budget: `fit_guard.clj:62`).

| Stage | calls | new pts | slots | bytes/tick before → after | µs/tick before → after |
|---|---|---|---|---|---|
| 1 generate | 30 | 30,000 | 30,000 | 10,486,320 → 10,486,320 | 3,099 → 3,790 |
| 2 item effects (Rotation) | 30 | 30,000 | 30,000 | 9,673,200 → 6,313,200 | 2,652 → 2,223 |
| 5 global effects (four) | 30 | 30,000 | 30,000 | 56,660,160 → 46,339,920 | 13,027 → 9,843 |
| 6 compose: joins | 4,100 → 100 | 3,890 | 2,880,750 → 1,948,890 | 19,350,040 → 11,009,520 | 32,385 → 20,706 |
| 6 compose: the rest (finding entries, pictures, plans) | 100 | | | 11,517,764 → 10,668,644 | 11,555 → 6,819 |
| 7 fit guard (thins every laser) | 100 | 0 | 1,229,355 | **471,331,800 → 31,078,160** | **250,933 → 105,838** |
| 8 projector effects (none) | 100 | 0 | 0 | 19,200 | 132 → 127 |
| 9 safety zone (default zones) | 100 | 0 | 0 | 99,200 | 406 → 395 |
| 10 sanitize | 100 | 0 | 0 | 49,190,200 | 56,263 → 58,941 |
| 11 encode (each frame cut to 8,158 points, `idn/stream.clj:333`) | 100 | | | 397,785,744 → 397,785,523 | 198,053 → 193,642 |
| cue warnings, a run | 1 | | | 13,234,420 → 11,677,172 | 9,257 → 3,952 |
| preview | 1 | | | 1,024,732 → 899,404 | 1,480 → 1,467 |
| the whole tick | | | | **1,040,780,323 → 575,973,994 (−45 %)** | 581,863 → 410,538 |

With escape analysis on and the app's ZGC the bytes are lower where C2 inlines a call and scalar-replaces its boxes (the realistic tick: see §1.3), but the order of the stages is the same.

### 1.1 Where the bytes come from (allocation profiles, `{:event :alloc}`, of 3,000 realistic ticks and of the stress guard, in a G1 REPL)
- **Effects, generators:** `Double.valueOf` 35 % of the realistic tick; `Tuple.create`/`createOwning` (the new point's vector and array) 18 %; `ArraySeq.create` and `RestFn`'s `Object[]` 18.6 %, from `(constantly v)` resolvers called once a point per parameter (fixed by P4). A Clojure fn takes Objects unless it has at most four parameters hinted `long` or `double` ([clojure.org: Java interop, primitives](https://clojure.org/reference/java_interop#primitives)), so `(get-x px py idx)` boxes `px` and `py`, and `map-indexed` boxes `idx` (a `Long` above 127). `t/make-point` has five parameters, so it can't take primitives at all.
- **The fit guard before P1:** 89.8 % boxed `Long`s (`(* (inc j) q)` with `q` out of a destructured seq), transient vectors of boxed indexes, a new transient at every dark point, `keep-indexed`.
- **compose:** `PersistentVector$TransientVector.conj` and `PersistentVector.reduce` (the handoff's profile: 73 % of `projector-frame` in `concatenate-frames`), two `into`s per frame, each a new transient that copies the vector's root and tail (fixed by P2); scanning every laser's entries for each laser (fixed by P3).
- **The safety stage (measure only):** `intervals` 24.9 % and `clip` 12.9 % of the realistic tick's bytes: the Liang–Barsky loop builds a vector of four edge vectors, `[t0 t1]`, and `rest` seqs for every lit move, and `apply-safety`'s `every?` walks the frame through a `ChunkedSeq` per point.
- **sanitize and encode:** the encode-garbage plan's sources: `every?` (40 bytes a point) and boxing in the five conversions per sample.

### 1.2 How often each runs
The render and the zone stage run once a tick on the show clock (60 Hz); compose, the guard, projector effects, safety, sanitize and encode once a tick on each laser's engine thread; the preview when the screen forces the tick's delay; the cue warnings every 250 ms on the clock thread (`services/show_clock.clj:171`, `:202`).

### 1.3 With the app's JVM
The same probe with ZGC and escape analysis on (`-XX:+UseZGC -XX:NewRatio=1`, `:dev`'s `CompileThresholdScaling=0.1`) is in §4.2. With escape analysis on, the safety stage is 45 % of the realistic tick's bytes (1.54 MB of 3.43 MB). And under ZGC, which the app runs (`deps.edn` `:laser-show`), the walks over big frames are slower: the guard on a 21,040-point frame took 2,246–2,871 µs under ZGC against 946–1,226 µs under G1 and 914–990 µs under SerialGC (`probes/guard_probe.clj` after P1, a fresh JVM each, two rounds, the same session, load 3.4–5.6); on a 2,000-point frame the three were within 10 % (96–129 µs). Q6.

### 1.4 The array branch
`origin/z/array-instead-of-vec` (Jan 2026: frames as `double[][]`, effects mutating a clone in place; +1,777/−1,118 lines in 15 files) says it got no faster. `probes/array_branch.clj` timed the same work on its tip (`c269be82`) and its base (`47358f4b`), same machine, two rounds each (load 4.1–4.9, Java 25.0.5, G1):

| 1,000-point circle | base (vectors) | branch (`double[][]`) |
|---|---|---|
| generate it | 446–494 KB, 121–124 µs | 63 KB, 32 µs |
| Scale, static | 1,118 KB, 214–218 µs | 63 KB, 27–31 µs |
| Rotation on a sine | 1,118 KB, 214–218 µs | 63 KB, 27 µs |
| four static effects | 3,086 KB, 522–558 µs | 286 KB, 64 µs |
| Intensity per point (`:pos-x`) | 2,917 KB, 911–943 µs | 1,723–1,763 KB, 686–702 µs |

So the arrays did make static effects 7–9× faster and the generator 4×. Why it showed no gain: (1) a per-point modulator was only 1.3× faster, because the branch resolved per-point parameters by building a context map per point (`resolve-params-for-point-fast`); (2) the commits measured the app end to end, and nothing measured which stage the frame time was in, so if it wasn't in the static effects, 8× there moved nothing; (3) every copy still allocated an array per point (`make-array Double/TYPE n 5` is `n` arrays). Today's master already has the per-point modulators compiled (`animation/modulation.clj:267`), which the branch lacked. Lesson for phase 6: measure the stage first.

## 2. Root cause

1. **Boxing in per-point loops, not copying,** is where most bytes go: Clojure fns take Objects (§1.1), and a few hot loops did their arithmetic on boxed numbers (the guard's).
2. **A frame was joined more than once,** per cue and then across cues, and each join opened a new transient per frame.
3. **Every laser recomputed what the routing could know once:** each laser scanned every laser's entries.
4. **The point representation:** 160 bytes for 40 bytes of doubles. Every stage that changes a point pays it. Only phase 6 changes this, and it ripples (§9.2).

## 3. Reuse / extend

| Existing thing (file:line) | How it's reused |
|---|---|
| `animation/frames.clj:15` `concatenate-frames` | kept as the one join; now one transient (P2) |
| `routing/compose.clj:195` `build`, `:202` `projector-frame` | `build` joins `pieces` (`:184`, NEW private); `projector-frame` joins every cue's pieces once (P2) |
| `routing/compose.clj:161` `plan-points` | already counts a plan's points before building; phase 5 uses it to size work |
| `routing/rig.clj:456` `routing`, `:528` `cached-routing` | the per-laser index is built with the routing, so the clock's cache keeps it, and builds it again only when one of the routing's inputs is a new value (`routing-keys`, `rig.clj:381`: `:rig`, `:projectors`, `:zone-groups`, `:zone-maps`, `:projector-effects`, `:map`) (P3) |
| `routing/rig.clj:504` `resolve-ref` | `resolve-ref-for` (`:517`) gives its entries for one laser (P3) |
| `animation/fit_guard.clj:126` `keep-mask`, `:200` `thin` | same contracts, one pass (`scan`, `:92`) (P1); Decimate (`effects/points.clj:49`) thins through it too |
| `animation/effects.clj:489` `make-param-resolver` | same contract `(fn [x y idx])`; constants by `constant-resolver` (`:481`) (P4) |
| `test/laser_show/perf/scorecard_test.clj` | counts chain-1fx, chain-4fx, encode and tick with escape analysis off; P4 lowered three baselines |
| `test/laser_show/routing/legacy_shows_test.clj`, `zone_shows_test.clj` | the goldens that hold composed frames still; every prototype passed them unchanged |
| `test/laser_show/test_support/contact_sheet.clj:379` `cue-sheet!` | the sheets before and after each prototype (`probes/sheets.clj`) |

## 4. Changes per namespace

### 4.1 Done (prototypes, on `frame-copying/investigate`)

- **P1 `laser-show.animation.fit-guard`** (existing): NEW private `scan` (`fit_guard.clj:92`) reads the frame once through its iterator, giving `lit` and `kept` boolean arrays; `keep-mask` (`:126`) returns its `kept`; `removable-runs` (`:135`) gives the removable indexes and the runs' ends as `int` arrays; `thin-with` (`:170`) cuts with `long` arithmetic and builds the output on one transient. `4102bf8b`. Gain (`probes/guard_probe.clj`, a fresh JVM per number): a stress laser's guard (21,040 → 12,624 points) 4,840,128 → 319,016 bytes a call with escape analysis off (−93 %), 2,103 → 1,299 µs (load 3.7 → 8.5); a 2,000-point circle 478,656 → 33,400 bytes, 220 → 126 µs; with ZGC 230,952 → 40,648 bytes, 237 → 100 µs. Risk: low (equivalence pinned, §8). Size: three private fns rewritten, one of them NEW.
- **P2 `laser-show.animation.frames`, `laser-show.routing.compose`** (existing): `concatenate-frames` keeps its first non-empty frame as it is and conj!es the rest, with their jumps, onto one transient; NEW private `compose/pieces`; `build` and `projector-frame` join pieces. `fe5b362c`. Gain (`probes/compose_probe.clj`, every laser's frame for a tick): stress shared rig 30,453,218 → 23,070,898 bytes (−24 %), 37,601 → 27,084 µs, escape analysis off (the µs under a heavier load after than before, 5.7 → 14.2: indicative); ZGC 50.2 → 37.3 MB, 46.8 → 36.9 ms; Each laser −6 %; realistic −2 % (49 µs both). Risk: low (goldens). Size: ~40 lines.
- **P3 `laser-show.routing.rig`, `.compose`, `.targets`** (existing): `routing` adds `:by-laser` (`rig.clj:489`); NEW `resolve-ref-for` (`:517`); `compose/contributions` (`:73`) and `heaviest-item` (`:234`) read through it; `targets/zone-index` (`targets.clj:56`) loops over the letters. `8388d065`. Gain: cue warnings at stress 6,868 → 2,959 µs (−57 %) off, 10,969 → 6,092 µs ZGC; every laser's frame 26,452 → 20,565 µs (−22 %) off, 33,487 → 27,279 µs ZGC (load 2.4–2.9). Risk: low; the routing map gains a key, which the owner accepted (Q4). Size: ~30 lines.
- **P4 `laser-show.animation.effects`, `.types`** (existing): NEW private `constant-resolver` (`effects.clj:481`) for static and global parameters; `t/update-point-xy` (`types.clj:112`) and `t/update-point-rgb` (`:139`) take `^double`s, the latter clamping with NEW private `unit` (`:131`), u/clamp's rule for a double. `03cf2de2`. Gain (scorecard, escape analysis off): chain-1fx 320,386 → 208,386 (−35 %), chain-4fx 1,972,714 → 1,580,714 (−20 %), tick 10,362,198 → 8,250,455 (−20 %); baselines lowered in the commit. Times unverified. Risk: low (goldens, registry properties). Size: ~20 lines.

None touches the safety list, the IDN oracles or the reflection baseline (`clj -M:mac-arm:reflection` passes at each file's count).

### 4.2 The four together with the app's JVM
`probes/copy_map.clj` with ZGC and escape analysis on, before in a worktree of `8b3f8bac` (load 5.0–6.6), after with the four prototypes (load 4.2–5.5), before the rebase. Bytes and µs a tick, one thread:

| | before | after |
|---|---|---|
| realistic tick | 3,593,646 B, 2,058 µs | 3,433,164 B (−4 %), 1,976 µs |
| item effects / global effects / projector effects | 217,861 / 390,728 / 502,104 B | 148,360 (−32 %) / 302,144 (−23 %) / 454,728 (−9 %) B |
| compose (joins, fits, the rest) | 223,739 B, 159 µs | 207,659 B, 126 µs |
| safety zone (Laser 2 clipped) | 1,536,856 B | 1,539,200 B: 45 % of the tick |
| encode | 86,240 B | 161,043 B (C2 differs from JVM to JVM: the encode-garbage plan saw 86–118 KB) |
| stress tick | 513,450,858 B, 1,403,527 µs | 317,814,658 B (−38 %), 876,286 µs (−38 %) |
| fit guard | 238.1 MB, 695.8 ms | 36.9 MB, 299.4 ms |
| compose joins / the rest | 34.5 MB, 44.2 ms / 16.2 MB, 18.6 ms | 19.8 MB, 29.8 ms / 14.9 MB, 10.6 ms |
| sanitize / encode | 68.9 MB, 285.6 ms / 71.7 MB, 315.4 ms | 68.9 MB, 223.9 ms / 110.6 MB, 288.0 ms |
| global effects | 43.9 MB, 14.8 ms | 31.0 MB, 7.6 ms |
| cue warnings, a run | 18.5 MB, 12.6 ms | 15.9 MB, 5.3 ms |

So the prototypes cut the stress tick by 38 % and barely move the realistic one: there the safety stage, the projector effects, the generators and the encoder are what is left (phases 2–4).

### 4.3 Proposed

- **Phase 2, `laser-show.animation.effects` and every `animation/effects/*.clj`** (existing): resolvers called without boxing. `make-param-resolver` returns resolvers that implement `clojure.lang.IFn$DDLO` (`^double x ^double y ^long idx`, Object out); NEW `effects/map-points` (a `map-indexed` with a primitive index); each effect calls `(.invokePrim ^IFn$DDLO r x y idx)` through NEW macro `effects/at`. The compiled per-point modulators are already `^double [^double ^double ^long]` (`modulator_evaluators.clj:530`) and are called boxed today. `t/make-point` (five arguments) becomes `definline`, so a generator's call clamps primitives. Expected: chain-1fx about 100 KB, unverified until counted. Ripple: mechanical, in every effect; `registry_property_test` reads every effect's parameters through a redefined resolver (`registry_property_test.clj:319`), which must keep working.
- **Phase 3, `laser-show.animation.safety`** (existing, **safety list: the owner's yes, Q1, 2026-12-04**): a refactor. `apply-safety`'s inside check by `reduce` (no seq), and `clip` and `intervals` (`safety.clj:105`, `:136`) on primitive locals, four unrolled edges, no vectors for a move wholly inside. Expected: most of the realistic tick's 1.31 MB for one clipped laser, unverified. The pin goes in first, in its own commit: the old `clip`, `intervals` and inside check kept in the test, compared with the new on seeded frames and zones. The safety tests' expected values, tolerances and seed counts stay untouched; every commit carries `Safety-reviewed: the owner's yes to phase 3 (plans/2026-12-04-frame-copying §11 Q1, 2026-12-04)`.
- **Phase 4: `plans/2026-12-02-encode-garbage.md` as it stands.** This plan measured its stage at 784 KB a realistic tick (escape analysis off) and 398 MB at stress. Its change 2 is in `idn/frame_rules.clj` (safety list, a refactor the list leaves free; `Safety-reviewed:` all the same).
- **Phase 5, `laser-show.services.frame-service`, `laser-show.routing.compose`** (existing): what every laser recomputes once per tick: each cue's keys in key order (`compose.clj:43`), sorted at the render into the zone frames' metadata, instead of in `contributions` for every laser; the preview's laser cells compose again on the UI thread (`frame_service.clj:579`): take the engine's frame instead; the preview's master view joins each cue, then the cues (`frame_service.clj:576`): one join, as P2 does for a laser. Expected small: `key-order` and `ref-order` were 5.8 % of a cue-warnings run, 1 % of compose (the handoff's profile); the master view's joins are 7 KB a realistic tick, 761 KB at stress.
- **Phase 6, Future: a primitive frame, a design spike** (Q5). A frame as one `double[]` of 5n with a vector-like view. Only after phases 1–4 are measured in the app (§9.2).
- **Phase 7, Future: a GC probe** (Q6). The whole engine path (compose, the guard, projector effects, safety, sanitize, encode) timed under ZGC, G1 and SerialGC, a fresh JVM each, the same session; to run before any stress load becomes a target.

## 5. State placement

| Key / path | Lives in | Written by | Undo/dirty? |
|---|---|---|---|
| `:by-laser` in the routing (`rig.clj:489`) | the show clock's runtime: the cached routing (`show_clock.clj:221`), in each tick's snapshot | `rig/routing`, when one of `routing-keys` (`rig.clj:381`: `:rig`, `:projectors`, `:zone-groups`, `:zone-maps`, `:projector-effects`, `:map`) isn't `identical?` to the cached one | no |

Nothing else: every other change is inside a pure function.

## 6. Events and effects

None. No handler, effect key or dispatcher changes.

## 7. Data examples and invariants

`frames/concatenate-frames`:

| frames | result |
|---|---|
| `nil`, `[]`, `[[] []]` | `nil` |
| `[f]`, f non-empty | `f` itself (its tree; metadata dropped, as `vec` drops it) |
| `[[] f [] g]` | f, `[fx fy 0 0 0]` at f's last point, `[gx gy 0 0 0]` at g's first, g |
| `[a b c]` | the same as `[(concatenate-frames [a b]) c]`: a join of joins is the join of their frames |

`compose/pieces`, a plan on a laser with halves `{:L [-0.5 0 0.5] :R [0.5 0 0.5]}`: `{:L [a] :whole [w1 w2] :R [a]}` → `[(fit-region a L) w1 w2 (fit-region a R)]`; with no halves (`fits` nil) → `[w1 w2]`.

`rig/resolve-ref-for`: for Laser 2, the split middle of three, `:auto/left` → `[[:p2 :L nil]]`; `:zone/a` under Left / Right → the same; `:zone/c` under Left / Right (past the lanes) → `[]`; an unknown ref → `[]`.

`fit-guard/thin`: `(thin keeper-frame 2)` → its points 0 1 2 3 4 6 7 9 10 11 12 13 14 (`fit_guard_test.clj:120`).

Invariants:
1. Every prototype leaves every frame the same: the legacy golden, the zones pin, the contact sheets' digests and PNGs.
2. A join never copies a frame that is joined alone.
3. `resolve-ref-for` = `resolve-ref` filtered by laser, in order, for every ref, zone and laser.
4. `thin` = the old `thin` on any frame and cut.
5. No stage on the safety list changes in phases 1, 2, 4 and 5.

## 8. Tests

### 8.1 Added by the prototypes
- `laser-show.animation.fit-guard-test/thin-takes-out-the-points-it-did-test`: the old `thin` (`thinned-as-before`), compared on 2,000 seeded frames (`random-frame`, seed 20261204) at 9 cuts each.
- `laser-show.routing.rig-test/resolve-ref-for-is-resolve-ref-for-one-laser-test`: five rigs (halves, both sides, one laser, excluded and off, groups, Each laser), every ref, zone A–Z and laser, and a routing made by hand.
- `laser-show.routing.targets-test/zone-index-reads-what-the-pattern-did-test`: the regex version against 1,070 refs: 266 names in each of 4 namespaces, and 6 other values.

### 8.2 That hold the frames (run on each prototype)
`laser-show.routing.legacy-shows-test/old-shows-route-as-before-test`, `laser-show.routing.zone-shows-test/zone-shows-route-as-recorded-test`, `laser-show.routing.compose-test`, `laser-show.animation.registry-property-test`, `laser-show.animation.fit-guard-test/guard-invariants-test`, `laser-show.services.frame-service-test`, `laser-show.backend.multi-engine-test`, `laser-show.perf.scorecard-test/allocation-scorecard-test`.

### 8.3 Probes (`probes/`, run from the worktree root with `clj -M:mac-arm:dev -i <file>`; add `-J-XX:-DoEscapeAnalysis -J-XX:+UseSerialGC` for counts)
`copy_map.clj` (§1), `guard_probe.clj` (P1), `compose_probe.clj` (P2, P3), `sheets.clj` (`-J-Dsheet.tag=<tag>`: PNGs and digests into `debug-output/sheets/`), `array_branch.clj` (§1.4), `profile_summary.clj` (reads a clj-async-profiler `.txt`).

### 8.4 Before merging phase 1
The full unit and UI suites once on the merged tree (AGENTS.md "Merging"); `OUTPUT_WALK_SEEDS` doesn't apply (no output-runtime or driver change).

## 9. Out of scope / alternatives considered

Refactor in place, not replace: every change keeps its function's contract and its callers.

### 9.1 The research, and what it changed
| Technique (source) | Here |
|---|---|
| Transients; `into` with a transducer fuses steps ([clojure.org: transients](https://clojure.org/reference/transients); [clojure-goes-fast: Clojure's deadly sin](https://clojure-goes-fast.com/blog/clojures-deadly-sin/), transducer `into` 44 µs and 6 KB against lazy `map`s' 410 µs and 480 KB) | effects already fuse their chain into one `into`. The joins ran two `into`s per frame, each `transient` copying the root and tail: P2 uses one |
| Pre-sizing when the length is known ([`LazilyPersistentVector.java`](https://github.com/clojure/clojure/blob/master/src/jvm/clojure/lang/LazilyPersistentVector.java): `createOwning` adopts an array of at most 32; a longer one is `PersistentVector.create`, a `conj!` per item) | no pre-sized PersistentVector exists; the length helps arrays only (the encoder's ByteBuffer is already pre-allocated). Changed the approach to fewer passes |
| `reduce`/iterators instead of seqs; `keep` over `map`+`filter`; `peek` over `last` ([deadly sin](https://clojure-goes-fast.com/blog/clojures-deadly-sin/): `loop` over a seq 400 KB, `run!` 24 bytes; [bsless: fast and elegant Clojure](https://bsless.github.io/fast-and-elegant-clojure/)) | P1 walks the frame's iterator once; `every?` in sanitize and safety (phases 3, 4) |
| `core.rrb-vector`'s `catvec`, O(log n) joins ([README](https://github.com/clojure/core.rrb-vector)) | rejected: every stage after compose walks every point anyway, and once each join is one pass the join is 5 bytes a point; it would add a dependency and a second vector type to every frame |
| Primitive arrays, hinted `aget`/`aset`, `areduce`, unchecked math ([clojure-goes-fast: Java arrays and unchecked math](https://clojure-goes-fast.com/blog/java-arrays-and-unchecked-math/), [clojure.org: primitives](https://clojure.org/reference/java_interop#primitives)) | P1's `int` and `boolean` arrays; fns take primitives only for ≤4 `long`/`double` parameters, which P4 and phase 2 use. Unchecked math left off: clojure.org measures about 5 % and keeps overflow checks |
| Records, deftypes, structs for points ([clojure.org: datatypes](https://clojure.org/reference/datatypes)) | a deftype of five `^double` fields is ~56 bytes, but every reader (`nth`, `(pt t/X)`, destructuring, `subvec` in tests, `vector?` in the safety stage, `=` with vector literals in tests) would need it to be a vector, and each read would box again unless its site is hinted: phase 6's question |
| `java.util.ArrayList`, a reusable buffer | frames are shared by 100 engine threads and the UI, so they stay immutable; a per-thread scratch would suit the guard's arrays (~300 KB a stress frame): not worth it after P1 |
| `subvec` shares structure, O(1) (`clojure.core/subvec` docstring) | the encoder's cut and the tests use it; nothing to change |
| Reflection ([clojure-goes-fast: performance nemesis](https://clojure-goes-fast.com/blog/performance-nemesis-reflection/)) | P1's first draft reflected on one `aset` and the guard went from 2.4 ms to 66 ms a call: the reflection check caught it |
| Reading allocation profiles: the top frame is the class, the one under it the site; not a rate ([clj-async-profiler: allocation profiling](https://clojure-goes-fast.com/kb/profiling/clj-async-profiler/allocation-profiling/)) | `probes/profile_summary.clj` prints both; rates from ThreadMXBean |
| Allocation is cheap and young GC little for ephemeral objects ([clojure-goes-fast: Valhalla vs. ray tracer](https://clojure-goes-fast.com/blog/valhalla-vs-ray-tracer/)) | judge a change by time with escape analysis on; count bytes with it off (the scorecard's rule) |

### 9.2 Not done
- **Thinning before joining** (the counts are known: `plan-points`): the guard's shares are spread over the lit runs of the whole joined frame, so thinning each piece alone gives other points. A fused join-and-thin would save one transient pass when a laser is over budget, about a tenth of the guard's time after P1 (estimate, unverified), at the cost of a second thinning path.
- **A Java vector builder** (bulk-copying 32-wide leaves): `PersistentVector`'s constructor and `Node` arrays are package-private; not without a Java class in `java/` and an internal API.
- **Frames as `double[]`** (phase 6): §1.4 measured 7–9× on static effects; it ripples through every effect, the guard, compose, safety, the encoder, the preview and many tests.
- **The encoder's two packet copies** (encode-garbage plan, out of scope there too).

## 10. Phases and lanes

| Phase | What | Tier | Branch | Needs |
|---|---|---|---|---|
| 1 | P1–P4 (done as prototypes) and the review's fixes | 1 | `frame-copying/investigate` → master | Ready to merge: reviewed, fixed, the full suites green (As built) |
| 2 | effects without boxing | 1 | `frame-copying/2` | phase 1 merged |
| 3 | the safety stage's clip, a refactor | 1, safety list | `frame-copying/3` | yes (Q1): the pin first; `Safety-reviewed:` on every commit |
| 4 | the encode-garbage plan | 1 (its own) | its own | none |
| 5 | once per tick | 1 | `frame-copying/5` | phase 1 |
| 6 | a primitive frame: a design spike | Future | none | phases 1–4 measured in the app (Q5) |
| 7 | a GC probe: the engine path under ZGC, G1, SerialGC | Future | none | before any stress load becomes a target (Q6) |

Phases 2, 3 and 4 own different files (`animation/effects*`, `animation/safety.clj`, `idn/`) and can run as lanes; one owner merges them and runs the suites once.

## 11. Questions for the owner (answered 2026-12-04: "go with your recommendations")

1. **Phase 3 is on the safety list.** May `animation/safety.clj`'s `clip`, `intervals` and inside check be rewritten on primitive locals, with an old-against-new pin and the safety tests' expected values untouched? It's the realistic tick's largest stage (1.31 MB for one clipped laser).
   **Answer: yes.** Phase 3 may rewrite `clip`, `intervals` and the inside check on primitive locals, as a refactor. The old-against-new pin goes in first (the old functions kept in the test, compared on seeded frames and zones); the safety tests' expected values, tolerances and seed counts stay untouched; every commit carries a `Safety-reviewed:` trailer citing this answer.
2. Merge P1–P4 as phase 1 after review, or keep them as evidence and redo them as phase branches?
   **Answer: merge them as phase 1,** after a review and the full suites.
3. Is the stress load (100 lasers, 20,000 points each) a target? Even after phase 1 its engines' work is about 3.9 ms a laser a tick on one core with escape analysis off and SerialGC (guard 1.1, sanitize 0.6, encode 1.9, compose 0.3), 8.5 ms with ZGC: 50–105 ms a tick for 100 lasers on 8 cores, so no 60 Hz without fewer points.
   **Answer: no.** The stress load isn't a target: it stays a probe, not a goal.
4. P3 adds `:by-laser` to the routing that every snapshot carries. Fine, or keep the routing's shape and index elsewhere?
   **Answer: fine.**
5. Phase 6 (frames as primitive arrays): a design spike, or out of scope?
   **Answer: a design spike for later (Future),** after phases 1–4 are measured in the app.
6. The app runs ZGC. On a 21,000-point frame the guard was 2–3× slower under ZGC than under G1 or SerialGC; on 2,000 points they matched (§1.3). Worth probing the whole engine path under each before the stress load becomes a target, or leave the GC alone?
   **Answer: a Future item** (phase 7): a probe of the whole engine path under ZGC, G1 and SerialGC, to run before any stress load becomes a target.

## As built

**Status:** phase 1 (P1–P4) ready to merge: reviewed by the integrator's two read-only reviewers (2026-12-04), their findings fixed and the full suites run once on the final tree ("Review fixes" below). The owner's answers to §11 are recorded above. Phases 2–5 not started; 6 and 7 Future.

Prototypes on `frame-copying/investigate` (each its own commit, its numbers in its message):

| Commit | What | Focused tests (0 failures each) |
|---|---|---|
| `9584e445` | the probes and the handoff | |
| `4102bf8b` | P1 the fit guard | fit-guard, effects.points, compose, output-lifecycle, multi-engine, frame-service: 187 tests, 139,632 assertions |
| `fe5b362c` | P2 one join | compose, legacy-shows, zone-shows, frame-concatenation, frame-service, multi-engine, output-lifecycle, rig, scale, zone-remap, zone-routing-integration, show-clock, migration, preview, contact-sheet: 341 tests, 129,747 assertions |
| `8388d065` | P3 the routing's index, `zone-index` | the routing's 13 namespaces with show-clock, multi-engine, frame-service, contact-sheet, preview: 361 tests, 132,136 assertions |
| `03cf2de2` | P4 resolvers and point updates; the scorecard's baselines | every effects namespace, effects-coverage, registry-property, types, modulation, generators, keyframes, effect-presets, legacy-shows, zone-shows, frame-service, show-clock, multi-engine, scorecard, test-pattern, safety: 306 tests, 429,046 assertions |

- Contact sheets (`probes/sheets.clj`, every stage `[:render :calibrated :sent]`, beats 0–3, 7 cues: `realistic-circle`, `realistic-wave-star`, `realistic-beams`, `heavy` (thinned on every laser), `many-keys`, `zones-both-halves`, `zones-steps`): `debug-output/sheets/<cue>-before.png` (at `8b3f8bac`) against `<cue>-fitguard.png`, `-compose.png`, `-routing.png` and `-effects.png`, one after each prototype: byte-identical PNGs, and identical digests of every laser's composed and sent frame at each beat. Nothing changed between them, as intended.
- kondo clean at `--fail-level warning` on every changed file; `clj -M:mac-arm:reflection` passes at each file's count.
- Not yet run: the full unit and UI suites (phase 1's integration does that once, on the merged tree).
- Rebased onto master `09c9d609` (the zones revisions and their review fixes) on 2026-12-04, with no conflicts. The prototypes were `96c496b4`, `bcea964d`, `10b29871` and `90fd21e4`, and the probes `750bd568`; every number above was measured on that pre-rebase code. Master's changes since (`rig/each-laser-lanes`, `rig/rig-map`, the views, the subs and the vibes' lint) touch none of the measured stages. After the rebase: kondo on `src` and `test` as CI runs it, clean; 733 focused tests (every namespace named above, with vibes.library, subs and docs), 587,941 assertions, 0 failures; the scorecard at its lowered baselines (tick 8,250,452 against 8,250,455); the reflection check passes; and the contact sheets (`<cue>-rebased.png`) and their digests are byte-identical to `<cue>-before.png`.
- Machine for every number: Apple M1, 8 cores, 16 GB, Homebrew OpenJDK 25.0.5, with other agents' JVMs and tools running (loads as given with each number). Treat bytes as exact and µs as indicative.

### Review fixes (2026-12-04)

Two read-only reviews of `git diff master..frame-copying/investigate` found no blocker; both checked the new code against the old case by case. Fixed here:

1. `thinned-as-before` took its mask from the new `fg/keep-mask`: now the old `keep-mask` and `blanked?` are inlined (`mask-as-before`, `lit-as-before?`), and the masks are compared too, on the same 2,000 frames (`fit_guard_test.clj`).
2. `random-frame` gives a trailing dark gap, dark runs of up to 11 points now and then, and odd colours: 5e-7 (dark), NaN in one channel (lit by the other two), NaN in all three (dark). `guard-invariants-test` and the equivalence test both read it.
3. `fit_guard.clj` and `types.clj` set `*warn-on-reflection*` and `*unchecked-math* :warn-on-boxed`, and now report nothing: `clamped` compares with `compare`, as `min` and `max` compare (a tie keeps v, so a file's 30 stays a long); `shares`, `thin-with` (`total` no longer an `int`-or-`long` `if`), `guard` and `smooth` on primitive locals; `t/blanked?` compares doubles. The same values and types come out: the guard's tests compare its records whole.
4. `scan`'s docstring says why it reads in one pass, and 5. `removable-runs`' what `ends[r]` is.
6. `resolve-ref-for-is-resolve-ref-for-one-laser-test` adds a map of its own through `rig/routing` (an override, a nil lane, a zone for a lane, an override to a zone, past the lanes), zones AA–AD (under Unison, past its lane) and Each laser on one laser and on four with one excluded and one off, and checks that those paths are reached.
7. §8.1: 1,070 refs, not 1,500 names.
8. `resolve-ref`'s docstring and the ns docstring name `resolve-ref-for` as the one-laser read; 9. `zone-index`'s says "no pattern, no seq".
10. §4.1 P2's µs are marked indicative (load 5.7 → 14.2); §3 and §5 list every routing input that rebuilds the cache (`routing-keys`).

Red first: with `scan` ignoring corners, the new mask comparison failed 1,429 times and the thin comparison 10,035 times; with `resolve-ref-for` reading lane i only, 133 equivalence assertions failed (75 of them in the new map's rig) and three of the new path checks. Both files were restored. Frames: the contact sheets `<cue>-review.png` and their digests are byte-identical to `<cue>-before.png`.

The full checks, once, on the final tree (2026-12-04, 21:48–22:04, load 1.1–3.5): kondo as CI runs it (`--lint src test --parallel --fail-level warning`), 0 errors and 0 warnings; the reflection check passes at each file's count; the unit suite (`clj -M:mac-arm:test`), 2,575 tests, 647,345 assertions, 0 failures, with the scorecard at its baselines to the byte (chain-1fx 208,386, chain-4fx 1,580,714, encode 488,930, tick 8,250,455); the headless UI suite (`clj -M:test-ui:mac-arm:test-ui-headless`), 500 tests, 3,340 assertions, 0 failures.

Phase 1 is **ready to merge**.
