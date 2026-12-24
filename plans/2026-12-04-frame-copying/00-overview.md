# Frame copying: what copies a frame's points, and what to do about it

**Status:** Future (phase 1 merged, `b3a22dc8`; phases 2–4 merged, `6cc63379`; phase 5 merged, `a3c8a8c8`, 2026-12-04; 6–8 Future, waiting on §11's Q7–Q9)   **Last verified against:** 5ad5a88d (the probes note); `a3c8a8c8` (the rest)
**Depends on:** none   **Supersedes:** none   **Related findings:** `plans/2026-12-02-encode-garbage.md@e842569c` (the encoder and the sanitizer: phase 4 here), agent practices review 16 §5 (the allocation scorecard), the integrator's profile in `handoff/`

Tier 1 for phases 1, 2 and 5: no state, event, effect, saved file or wire byte changes; frames stay identical. Phase 3 is on AGENTS.md's safety list: the owner said yes (Q1, 2026-12-04), as a refactor with its pin first and a `Safety-reviewed:` trailer. Phase 4 is the encode-garbage plan, as written. Phase 6 (primitive points, then frames), phase 7 (a GC probe) and phase 8 (the preview's drawing) are Future.

**Deleted once finished (2026-12-24):** `bench/README.md`, `bench/live-app/framegen-table.md`, `bench/real-shows/report.md`. Read one with `git show 3feab830:plans/2026-12-04-frame-copying/<file>`.

## Start here

The owner asked (2026-12-04): reduce copying our vectors, then see what tightening, a known length or anything else buys. What we found, in short:

- **At the realistic load, vector copies are not the cost.** The joins were 22 KB of a 4.9 MB tick. The bytes are per point: every effect makes a new `[x y r g b]` (200 bytes, boxed doubles) and boxed its arguments on the way, and the safety stage's clip allocates about 1.75 KB a point of a frame its zone clips (1.31 MB for Laser 2's 745 points).
- **At the stress load, the biggest copier was the fit guard, not compose:** 471 MB of a 1.04 GB tick, 89.8 % of it boxed `Long`s in its thinning loop. compose's joins were 19 MB.
- **"Pre-size when the length is known" doesn't apply to PersistentVector** (§9.1): the lever is fewer passes, fewer transients and no boxing, which the prototypes do.

Done, each a commit with its numbers in the message (§4.1): P1 the fit guard thins with primitive indexes (`4102bf8b`); P2 a laser's frame is one join on one transient (`fe5b362c`); P3 the routing indexes each ref's entries by laser, and `zone-index` uses no regex (`8388d065`); P4 static resolvers take three fixed arguments and point updates take primitive doubles (`03cf2de2`, the scorecard's baselines lowered). The probes are in `probes/` (§8.3).

**The probes are deleted** (`ac15eb05`, planning guide rule 11): each `probes/<file>` below reads with `git show ac15eb05^:plans/2026-12-04-frame-copying/probes/<file>`; a new probe runs from scratch outside `plans/`.

The owner answered §11 on 2026-12-04: "go with your recommendations" (§11 has each answer). The stress load stays a probe, not a target (Q3).

Phase 1 merged into master (`b3a22dc8`, 2026-12-04). On real data (§4.2: the seven fixture shows, a busy 12-laser show built from the app's presets, the running app) it changes no frame. With all of a fixture show's cues playing, the engines run 6–17 % faster under G1. The busy show's tick allocates 20–24 % less and runs 9 % faster (the median of 5 rounds). The running app shows no change in time beyond noise, at a light load where phase 1's stages have little to do. Four research reports designed phases 2, 3, 6 and 7 and prototyped 2 and 3 (§4.3, `research/`). They found two small faults in phase 1 (§4.3, "Phase 1 follow-ups"), and that §1.3's slow ZGC came from the probe, not from ZGC.

Phases 2–4 were built, reviewed and integrated on `frame-copying/integration`, the full suites passed on that tree, and it was merged into master as `6cc63379` (As built, "Phases 2–4"). On the scorecard the tick allocates 64 % less, a frame a clipping limit cuts 93 % less, a blocked area's 98 % less, and the encoder 95 % less; every frame, packet and contact sheet is as before. Nothing has measured the running app since (Q5, phase 6).

Phase 5 was built on `frame-copying/5` and merged into master as `a3c8a8c8` (As built, "Phase 5"): a lone picture uncopied, the master view one join, the keys sorted with a comparator that builds no tuples (not the plan's metadata, which a later `assoc` could leave stale), and each laser composed once a tick for its engine and its preview cell (the snapshot's `:composed`, its design reviewed first). Every frame and contact sheet is as before.

**Next:** the owner's answers to §11's Q7–Q9 decide phases 6–8 and the app's GC flags; Q7's precondition (phases 2–4 landed) holds, and so does Q9's (phase 5). Phase 6 also waits for the running app to be measured (Q5).

Read first: §1's table (the stages before phases 2–4; As built has them after), then §4.2 and §4.3.

## 1. Current behaviour: every copy of a frame (file:line at `b3a22dc8`)

A point is `[x y r g b]`, a PersistentVector of five boxed Doubles: 40 bytes of vector, 40 of its `Object[]` tail, 24 for each Double that isn't a shared constant (a 12-byte header and 8 of value, padded), 200 in all; 232 under ZGC, which has no compressed references (`research/`, phases 6 and 7). Until 2026-12-04 this plan said 16 and 160. A frame is a vector of points. Writing one slot of a frame's vector costs about 5 bytes (its share of the 32-wide leaf arrays). So a stage that *re-points* a frame (new vector, same points) is cheap in bytes, and one that makes *new points* is not.

**The copy map** (`probes/copy_map.clj`: every stage wrapped through its var; ThreadMXBean bytes per tick, exclusive of the stages it calls; one thread does the whole tick, so µs add up across lasers that the app runs on 100 engine threads). Apple M1 (8 cores, 16 GB), Java 25.0.5, escape analysis off and SerialGC, as the scorecard counts. Before at `8b3f8bac` (load 2.8–3.4), after with the four prototypes (load 6.0–7.1, so after-µs read high); both before the rebase onto master `09c9d609` (As built). "new pts" are point objects not in the stage's input; "slots" are vector slots written.

**Realistic:** legacy-shows-test's rig (Lasers 1–3 in All, Laser 2 the split middle with a smaller safety zone, Crowd out of All) under Left / Right; three cues of 739 points rendered (a 128-point circle turning, a wave in zone A and a star in zone B, a beam fan); an FX cell of Intensity and Scale; Laser 1 calibrated with RGB curves and a corner pin, Laser 3 with a corner pin. 1,733 points composed across the lasers.

| Stage (who calls it) | file:line | What it does to points | calls | new pts | slots | bytes/tick before → after | µs/tick before → after |
|---|---|---|---|---|---|---|---|
| 1 generate (the clock's render) | `animation/presets.clj:150`, `generators.clj:40-332`, `types.clj:73` | every point new | 4 | 739 | 739 | 252,888 → 252,888 | 101 → 93 |
| 2 item effects | `services/frame_service.clj:229` → `animation/effects.clj:489` | a new point per point each effect changes | 4 | 369 | 370 | 251,160 → 238,632 | 87 → 92 |
| 3 group and zone joins | `frame_service.clj:294-306`, `:355-370` | re-point (`concatenate-frames`) | 0 here | | | | |
| 4 zone stage | `frame_service.clj:406` → `routing/zone_remap.clj:321` | moves frames between keys; joins those that meet | 0 here | | | | |
| 5 global effects (once per picture) | `frame_service.clj:350` | as 2 | 4 | 739 | 739 | 544,696 → 367,336 | 110 → 108 |
| 6 compose, each laser (engine threads) | `routing/compose.clj:202` | re-point (join), new points in a fitted half and each jump | 4 / 39 joins → 3 | 512 | 1,589 → 1,346 | 159,561 → 148,969 | 124 → 96 |
| 7 fit guard | `animation/fit_guard.clj:223` | thins (re-points) over budget; dims (new points) | 3 | 0 | 0 | 3,192 → 3,192 | 5 → 5 |
| 8 projector effects | `backend/multi_engine.clj:105` | as 2 | 3 | 988 | 988 | 1,324,408 → 804,824 | 276 → 206 |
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
The render and the zone stage run once a tick on the show clock (60 Hz); compose, the guard, projector effects, safety, sanitize and encode once a tick on each laser's engine thread; the preview when the screen forces the tick's delay; the cue warnings every 250 ms on the clock thread (`services/show_clock.clj:173`, `:204`).

### 1.3 With the app's JVM
The same probe with ZGC and escape analysis on (`-XX:+UseZGC -XX:NewRatio=1`, `:dev`'s `CompileThresholdScaling=0.1`) is in §4.2. With escape analysis on, the safety stage is 45 % of the realistic tick's bytes (1.54 MB of 3.43 MB).

This section said ZGC, which the app runs (`deps.edn` `:laser-show`), walks big frames 2–3× slower than G1 and SerialGC (the guard on a 21,040-point frame: 2,246–2,871 µs against 946–1,226 and 914–990, `probes/guard_probe.clj`). **That was the probe, not ZGC** (phase 7's research, `research/phase7-gc/`): it times one frame again and again, and under every collector a walk over a frame is 2.3–2.7× slower until a GC compacts it. G1 and Serial collect often, so they mostly timed it compacted; ZGC rarely did. On fresh frames, as the engines get them, ZGC as shipped costs 4–28 % more than G1 (the realistic tick 1,249 µs against 1,016), most of it the heap growing (165 µs of kernel time a tick); with a fixed heap (`-Xms2g -Xmx2g`) it is 1,059 µs, about 4 % above G1. `-XX:NewRatio=1` does nothing under ZGC. Q7.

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
4. **The point representation:** 200 bytes (232 under ZGC) for 40 bytes of doubles. Every stage that changes a point pays it. Only phase 6 changes this, and it ripples (§9.2).

## 3. Reuse / extend

| Existing thing (file:line) | How it's reused |
|---|---|
| `animation/frames.clj:15` `concatenate-frames` | kept as the one join; now one transient (P2) |
| `routing/compose.clj:195` `build`, `:202` `projector-frame` | `build` joins `pieces` (`:184`, NEW private); `projector-frame` joins every cue's pieces once (P2) |
| `routing/compose.clj:161` `plan-points` | already counts a plan's points before building; phase 5 uses it to size work |
| `routing/rig.clj:459` `routing`, `:534` `cached-routing` | the per-laser index is built with the routing, so the clock's cache keeps it, and builds it again only when one of the routing's inputs is a new value (`routing-keys`, `rig.clj:381`: `:rig`, `:projectors`, `:zone-groups`, `:zone-maps`, `:projector-effects`, `:drivers`, `:map`) (P3) |
| `routing/rig.clj:510` `resolve-ref` | `resolve-ref-for` (`:523`) gives its entries for one laser (P3) |
| `animation/fit_guard.clj:126` `keep-mask`, `:200` `thin` | same contracts, one pass (`scan`, `:92`) (P1); Decimate (`effects/points.clj:49`) thins through it too |
| `animation/effects.clj:573` `make-param-resolver` | same contract `(fn [x y idx])`; constants by `constant-resolver` (`:565`) (P4) |
| `test/laser_show/perf/scorecard_test.clj` | counts chain-1fx, chain-4fx, encode and tick with escape analysis off; P4 lowered three baselines |
| `test/laser_show/routing/rig_shows_test.clj`, `zone_shows_test.clj` | the goldens that hold composed frames still; every prototype passed them unchanged |
| `test/laser_show/test_support/contact_sheet.clj:379` `cue-sheet!` | the sheets before and after each prototype (`probes/sheets.clj`) |

## 4. Changes per namespace

### 4.1 Done (prototypes, on `frame-copying/investigate`)

- **P1 `laser-show.animation.fit-guard`** (existing): NEW private `scan` (`fit_guard.clj:92`) reads the frame once through its iterator, giving `lit` and `kept` boolean arrays; `keep-mask` (`:126`) returns its `kept`; `removable-runs` (`:135`) gives the removable indexes and the runs' ends as `int` arrays; `thin-with` (`:170`) cuts with `long` arithmetic and builds the output on one transient. `4102bf8b`. Gain (`probes/guard_probe.clj`, a fresh JVM per number): a stress laser's guard (21,040 → 12,624 points) 4,840,128 → 319,016 bytes a call with escape analysis off (−93 %), 2,103 → 1,299 µs (load 3.7 → 8.5); a 2,000-point circle 478,656 → 33,400 bytes, 220 → 126 µs; with ZGC 230,952 → 40,648 bytes, 237 → 100 µs. Risk: low (equivalence pinned, §8). Size: three private fns rewritten, one of them NEW.
- **P2 `laser-show.animation.frames`, `laser-show.routing.compose`** (existing): `concatenate-frames` keeps its first non-empty frame as it is and conj!es the rest, with their jumps, onto one transient; NEW private `compose/pieces`; `build` and `projector-frame` join pieces. `fe5b362c`. Gain (`probes/compose_probe.clj`, every laser's frame for a tick): stress shared rig 30,453,218 → 23,070,898 bytes (−24 %), 37,601 → 27,084 µs, escape analysis off (the µs under a heavier load after than before, 5.7 → 14.2: indicative); ZGC 50.2 → 37.3 MB, 46.8 → 36.9 ms; Each laser −6 %; realistic −2 % (49 µs both). Risk: low (goldens). Size: ~40 lines.
- **P3 `laser-show.routing.rig`, `.compose`, `.targets`** (existing): `routing` adds `:by-laser` (`rig.clj:495`); NEW `resolve-ref-for` (`:523`); `compose/contributions` (`:73`) and `heaviest-item` (`:234`) read through it; `targets/zone-index` (`targets.clj:56`) loops over the letters. `8388d065`. Gain: cue warnings at stress 6,868 → 2,959 µs (−57 %) off, 10,969 → 6,092 µs ZGC; every laser's frame 26,452 → 20,565 µs (−22 %) off, 33,487 → 27,279 µs ZGC (load 2.4–2.9). Risk: low; the routing map gains a key, which the owner accepted (Q4). Size: ~30 lines.
- **P4 `laser-show.animation.effects`, `.types`** (existing): NEW private `constant-resolver` (`effects.clj:565`) for static and global parameters; `t/update-point-xy` (`types.clj:112`) and `t/update-point-rgb` (`:139`) take `^double`s, the latter clamping with NEW private `unit` (`:131`), u/clamp's rule for a double (it boxes after all: follow-up 1, §4.3). `03cf2de2`. Gain (scorecard, escape analysis off): chain-1fx 320,386 → 208,386 (−35 %), chain-4fx 1,972,714 → 1,580,714 (−20 %), tick 10,362,198 → 8,250,455 (−20 %); baselines lowered in the commit. Times unverified. Risk: low (goldens, registry properties). Size: ~20 lines.

None touches the safety list, the IDN oracles or the reflection baseline (`clj -M:mac-arm:reflection` passes at each file's count).

### 4.2 Phase 1 with the app's JVM, and on real data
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

#### On real data (2026-12-04)

Three benchmark agents ran the same scripts on master before phase 1 (`6e4c7854`) and with it (`b3a22dc8`), each in a pair of detached worktrees (`bench/`, every row there). Apple M1 (4 performance and 4 efficiency cores, 16 GB), Homebrew OpenJDK 25.0.5. Bytes are exact with escape analysis off (SerialGC), and from one JVM each with the app's flags (ZGC, escape analysis on). Times: one run at a time under a shared lock, each started at a 1-minute load under 6 (runs above 8 dropped and redone), before and after interleaved in fresh JVMs: indicative.

- **The frames are identical.**
  - The fixture shows: each laser's composed and sent frame and its packet, for 365,000 ticks. The two 68 MB digest files are byte-identical (sha256 `f47f7d2b…`).
  - The busy show: every tenth of 1,200 ticks, covering each laser's composed, sent and sanitized frame and fit record, the preview's frames and the cue warnings (`42d0c2c1…` both).
  - 5,520 effect and generator digests.
  - In the running app, every watch ran at 59.7–60.1 fps with no violation.
- **The scorecard** (re-run on both trees): chain-1fx 320,314 → 208,314 (−35 %), chain-4fx 1,972,354 → 1,580,354 (−20 %), calibration 1,105,746 → 545,746 (−51 %), tick 10,361,245 → 8,249,503 (−20 %), projector-frame-pin 1,115,506 → 556,130 (−50 %), encode the same. Projector-frame and projector-frame-blocked each grew by 624 (follow-up 2).

**The fixture shows, every grid cue at once.** Legacy-shows-test's six (`test/laser_show/routing/legacy_shows/*.edn`) on its rig, and `test/laser_show/routing/zone_shows/zones.edn` under its five maps; Lasers 1, 2, 3 and 5; 3,000 warm-up and 2,000 measured ticks, back to back on one thread (`bench/real-shows/frames_on_shows.clj`). kB a tick with escape analysis off; µs a tick, the median of 6 rounds:

| show | points rendered / sent | render kB | engines kB | G1 render µs | G1 engines µs | ZGC engines µs |
|---|---|---|---|---|---|---|
| destination | 293 / 534 | 358.7 → 342.5 | 256.7 → 248.2 | 120 → 116 | 66 → 56 (−15 %) | 85 → 76 |
| item-zones | 284 / 609 | 361.8 → 340.6 | 287.5 → 264.1 | 116 → 112 | 71 → 61 (−14 %) | 97 → 86 |
| selectors | 280 / 441 | 634.9 → 627.8 | 277.0 → 265.3 | 187 → 180 | 67 → 59 (−12 %) | 91 → 83 |
| timeline | 204 / 310 | 284.7 → 276.0 | 181.0 → 171.8 | 101 → 98 | 48 → 40 (−17 %) | 63 → 59 |
| preview | 120 / 177 | 150.9 → 148.6 | 128.5 → 124.7 | 59 → 58 | 33 → 30 (−11 %) | 44 → 46 |
| starter | 590 / 1,812 | 576.1 → 538.2 | 1,243.3 → 1,229.0 | 162 → 152 | 239 → 225 (−6 %) | 358 → 281 |
| zones | 459 / 811 | 301.2 → 299.5 | 240.9 → 224.3 | 99 → 98 | 62 → 54 (−13 %) | 92 → 78 |

- **Encode, the control:** its code didn't change, and neither did its bytes or its G1 times (−2 to +1 %). Under ZGC it still read 5–11 % faster, so ZGC differences under about 10 % are noise from one JVM to the next, and G1 is the cleaner comparison.
- **Each cue alone:** render bytes 0–4 % lower; engine bytes −3 to +3 % (the +3 % is follow-up 2); engines 4–11 % faster under G1.

**A busy show** (`bench/busy-show/scenarios.clj` `busy-state`; 600 warm-up and 360 measured ticks on one thread, through `copy_map.clj`):
- the rig: `rig-state 12`, with limits on p4 and p10;
- the cues: 6 from every preset, 176–388 points each, with the 8 shipped effect presets as item effects, plus a 1,898-point cue on Crowd;
- a Map cycle of Left/Right and Each laser every 2 beats, and an FX cell of Intensity and Scale;
- calibration on the odd lasers, with Decimate at the end of p1's chain;
- the fit guard thins p10–p12.

Bytes a tick; µs the median of 5 rounds:

| stage | escape analysis off | the app's flags | µs |
|---|---|---|---|
| item effects | 1,000,036 → 850,645 | 758,044 → 697,924 | 320 → 312 |
| global effects | 2,594,664 → 1,752,504 | 1,839,432 → 1,418,520 | 460 → 420 |
| compose's joins (168 → 12) | 101,872 → 67,420 | 176,420 → 119,792 | 192 → 151 |
| fit guard | 1,280,102 → 141,956 | 1,146,594 → 172,563 | 945 → 389 |
| projector effects | 6,128,561 → 3,510,789 | 2,927,878 → 2,365,282 | 1,088 → 1,003 |
| safety | 1,699,495 → the same | 1,900,253 → 1,885,454 | 641 → 666 |
| encode | 4,813,314 → the same | 738,786 → 369,732 (C2 differs by JVM) | 2,541 → 2,165 |
| **the whole tick** | **19,945,676 → 15,139,181 (−24 %)** | **12,516,770 → 10,064,768 (−20 %)** | **7,764 → 7,047 (−9 %)** |

Every round was faster (−7 to −28 %), and the tick was 12 % faster leaving out encode. Generate, sanitize and the rest of compose kept their bytes, and their times moved −2 to +5 %.

**Per effect** (a lit 1,000-point circle; each effect with its defaults, a sine and a per-point modulator; `bench/busy-show/fx_probe.clj`, every row in `summary-quiet-5.txt`):
- P4's fixed resolvers take 40–51 % off Corner Pin, Set Color, Translate, Scale and Lens Distortion, and 66–69 % off Threshold.
- Decimate is 85 % lighter and about twice as fast, from P1's thinning. It is the only effect whose time ranges don't overlap.
- Four of the shipped effect presets are 20–41 % lighter.
- Hue Shift, Saturation and Set Hue are 1–8 % heavier, and Blackout 45 % (follow-up 1). With the app's flags those three are 8 % lighter and Blackout is the same.
- The generators' code and bytes didn't change.

**The running app** (the one-shot probe, `deps.edn` `:probe`, in test mode; zones.edn and starter.edn opened as File > Open does, the show clock running, Lasers 1 and 2 streamed to the loopback fake DAC by `output-watch/watch!`; four rounds at load 4.9–7.8; `bench/live-app/probe-framegen.clj`):
- No change in time showed: the render and IDN medians moved −16 to +18 % with overlapping ranges, and rounds of the same code differed by up to 2×.
- Each streaming laser's engine thread allocates 7–24 KB less a frame (−6 to −9 %), and the clock thread 0.5–1 % less a tick. Starter's Laser 2, which its limit clips, allocates 1.58 MB a frame, most of it in the clip (phase 3).
- Phase 1 had little to do: no laser was over budget (330–600 points against 1,250), and the only effect was the Master's Intensity.
- **The FX thread made 78–96 % of all the app's allocation** (469–917 MB/s, 40–82 % of a core): the headless software renderer and the preview (phase 8). ZGC ran 1–4 minor cycles a window, with under 1 ms of pauses in all.

So phase 1 pays where a show is busy: lasers over budget, stacked effects, several cues on a laser. A light show gains a few percent of its bytes.

### 4.3 Proposed

Four research agents (2026-12-04), each in a worktree of `b3a22dc8`, designed phases 2, 3, 6 and 7 and prototyped 2 and 3 (`research/`, with every script and result). Bytes are exact (escape analysis off, SerialGC) unless said otherwise; Apple M1, Java 25.0.5.

#### Phase 1 follow-ups (found on real data, §4.2)

1. **`t/unit` (`types.clj:131`) boxes.** `cond`'s last clause expands to `(if :else v nil)`, an Object, so a `^double` fn that ends in `:else v` boxes v on its way out. `update-point-rgb` (`:139`) allocates 224 B a call, not 152 (`research/phase2-effects/rgb_boxing.clj`; `p2_cond.clj` times `unit` alone). With escape analysis off, Hue Shift, Saturation and Set Hue are 1–8 % heavier than before phase 1 and Blackout 45 %; with the app's flags C2 removes it. Nested `if`s fix it, and make `unit`'s and `update-point-rgb`'s docstrings true. Phase 2's first commit. The same `cond` is in `output/sample_format.clj:49` (phase 4) and `modulator_evaluators.clj:624` (phase 2).
2. **`compose/pieces` (`compose.clj:184`) copies a laser's one picture.** It copies `(:whole plan)` into a new vector (`:193`, `(into (or (half :L) []) cat [(:whole plan) (half :R)])`), and `projector-frame` (`:202`) copies every plan's pieces into another (`:219`, `(into [] (mapcat #(pieces % regions)) plans)`): +624 B a laser frame (the scorecard measured projector-frame 11,946 → 12,570 and projector-frame-blocked +624, both trees re-run), +2–3 % of the engines' bytes on single-cue shows. `scorecard.edn:69` still holds 11,946: 12,570 passes only because the check allows 115 %.
   - **The fix:** `pieces` gives `(:whole plan)` itself when the *plan's* `:L` and `:R` are both empty, and `projector-frame` hands a lone plan's pieces to `concatenate-frames`, which already returns a lone frame as it is (`frames.clj:15`).
   - **Not "when `fits` has neither half",** as this plan first said (corrected 2026-12-04): `fits` is the laser's `:regions`, and every laser with room for halves has them (`rig.clj:504`, `:regions (halves p w)`), the scorecard's bench laser among them, so that test would almost never hold and the 624 B would stay.
   - Expected: projector-frame back to about 11,946, at its baseline, so `scorecard.edn` needs no edit unless it falls below 85 % of it; unverified. 5–8 lines; `compose_test.clj`'s `cues-join-in-their-order-test` (`:304`), `plan-points-equal-the-built-frame-test` (`:325`) and `composition-invariants-test` (`:407`) cover `pieces` through `build` and `plan-points`. Phase 5's first commit.

#### Phase 2: effects without boxing

`laser-show.animation.effects`, `.types`, `.colors`, `.modulation`, `.modulator-evaluators` and `animation/effects/*.clj` (existing): effects that box nothing but the new point's numbers. Prototyped on Intensity, Scale and Hue Shift (`research/phase2-effects/proto-v3.patch`, on `b3a22dc8`: 7 files, +172 −73).

1. **A number's resolver is primitive.** `make-param-resolver` (`effects.clj:573`) keeps its contract, `(r x y idx)` → a value; a number's resolver is also a `clojure.lang.IFn$DDLD` (`^double x ^double y ^long idx` → double). Static and global numbers get NEW `deftype ConstantNumber` (`effects.clj`): its `invoke` gives the number as given, so boxed callers see what they did. It is a deftype because a `reify` is copied by `withMeta` when made (+320 B on the calibration chain). Keywords, booleans, colours and nil keep `constant-resolver` (`:565`). The compiled per-point modulators are already `IFn$DDLD` (`modulator_evaluators.clj:469`–`:619`). The bounding wrapper (`modulation.clj:290`) and the `constantly` fallbacks (`modulator_evaluators.clj:532`, `:606`, `:659`) become primitive fns, and the keyframe fn calls its `pos-fn` (`:620`) primitively. The interpreter fallback (`effects.clj:617`) stays as it is.
2. **Call sites:** NEW macro `effects/at`. `(at r pt idx)` gives a ConstantNumber's double without reading the point, and otherwise calls r primitively on the point's x and y; `(at r x y idx)` is for an effect that already has them as doubles. A resolver that isn't an `IFn$DDLD` (the interpreter's, `registry_property_test.clj:304`'s `with-redefs` wrapper) is called as today and its value cast. It is a macro because the compiler calls a local fn boxed.
3. **The index:** NEW `effects/map-points`, `map-indexed`'s transducer with its index in a `long[1]`, calling f through `IFn$LOO`; an unhinted f falls back to `map-indexed`. It replaces every `map-indexed` in the effects (`intensity.clj:13`, `:57`, `:125`; `shape.clj:13`, `:135`, `:171`, `:220`, `:312`; `color.clj:18`, `:49`, `:80`, `:120`, `:152`, `:191`) and `shape.clj:88`'s `reduce-kv`.
4. **`t/make-point` (`types.clj:73`) inline:** `:inline` with `:inline-arities #{2 5}` (`definline` takes one arity), expanding to NEW public `t/clamp-coord` and `t/clamp-unit` (an expansion can name public vars only). The generators' point lambdas (`generators.clj:121`, `:149`, `:224`) take `^double`s, and `:36` calls them primitively.
5. **HSV without vectors:** NEW primitive per-channel fns in `colors.clj` (`hsv-hue`, `hsv-saturation`, `hsv-value`, `hsv-channel`, `mod-double`). `hsv->normalized` (`colors.clj:58`) and `normalized->hsv` (`:85`) are rebuilt on them with the same arithmetic, so they give the same bits; Oklab (`:155`–`:207`) and `color.clj:191`'s four vectors are done the same way. `clamp-normalized` (`effects/common.clj:14`), `interpolate-value` (`interpolation.clj:30`) and `intensity.clj:140`'s `mod` work on primitives.
6. **Shared 0.0 and 1.0:** NEW `t/unit-box` stores a colour channel that is exactly 0.0 or 1.0 as one shared Double each; -0.0 and NaN stay as they are. Only Doubles' identity changes, and nothing on the frame path compares numbers with `identical?`.

**Measured.** The scorecard, re-run on the prototype: chain-1fx 208,314 → 115,394 (−45 %), chain-4fx 1,580,354 → 581,594 (−63 %), tick 8,249,503 → 3,585,918 (−57 %). Without item 6 they are 163,394, 653,594 and 4,449,342. Calibration and the projector-frame metrics don't change yet, as their effects aren't migrated, and encode has none.
- With the app's flags (3 fresh JVMs each): chain-4fx 1,280–1,552 → 745 KB, Hue Shift 547–819 → 198 KB.
- µs a call (ZGC, fresh JVMs interleaved, two rounds at load 5.9–6.7, `p2_time.clj`; indicative), as the median and then the best batch:
  - chain-4fx: 231–384 → 158–195, and 183–223 → 158–165;
  - Hue Shift: 132–244 → 91–92, and 116 → 91;
  - Scale with a per-point modulator: 80–81 → 29–40, and 42–47 → 29–40;
  - one Intensity (chain-1fx): the same at the best batch, 15–25 % lower at the median;
  - the circle preset: no change.
- Frames: all 2,352 digests are the same, and 76 whole frames (30,572 points, every preset) are `=` with the same bits.

**Order,** a commit each, each lowering the baselines it beats, with contact sheets before and after:
1. the pin (§8.5) and follow-up 1;
2. `types.clj`: items 4 and 6;
3. items 1–3, in `effects.clj`, `modulation.clj` and `modulator_evaluators.clj`;
4. one effects namespace a commit, `colors.clj` with `color.clj`, and calibration's last;
5. the generators.

**Risks.**
- A resolver call site that sees three or more resolver classes isn't inlined, so time pays an interface call there; bytes hold (unverified).
- With escape analysis on, C2 already removes some of these boxes, so the app gains less than the scorecard shows.
- An inlined `make-point` isn't reached by a REPL redefinition at call sites already compiled; no test redefines it.
- A ConstantNumber answers arity 3 only; another arity gives `AbstractMethodError`, not `ArityException`.

#### Phase 3: the safety stage's clip

`laser-show.animation.safety` (existing; on the safety list, with the owner's yes, Q1): a refactor of the clip, prototyped as a scratch namespace (`research/phase3-safety/safety_new.clj`).
- **Data:** a zone becomes one `double[]` a call (the limit, then each blocked area), with a scratch `double[]` for a move's parts (at most k+1 for k blocked areas).
- **Clip:** NEW private `clip!` (Liang–Barsky on primitives, the four edges unrolled), `parts!`, `cut-blocked!`, `subtract!` and `drop-short!` replace `clip` (`safety.clj:105`), `subtract` (`:124`) and the body of `intervals` (`:136`). `intervals` keeps its signature and its results.
- **Checks:** `in-rect?` (`:94`) compares two numbers at a time; its 3-argument `<=` boxed and built a seq. `clip-frame` (`:191`) walks the frame through `RT/iter`, and `apply-safety`'s (`:270`) inside check runs by `reduce`.
- **Step 3, a separate change:** `hold-dark-jumps` (`:247`) and `hold-stretch` (`:234`) work by index over `clip-frame`'s vector.

**Where it allocates today** (Laser 2's clipped frame): `clip` 38.9 % (its four edge vectors); `intervals` 35.3 % (`filterv`'s transient alone is 21 %); `in-rect?` 14.6 %; `clip-frame` 6.5 %.

**Measured,** bytes per frame through `apply-safety` (`safety_bytes.clj`, `safety_new_bytes.clj`):
- a frame wholly inside its zone: 221,552 → 1,048 (−99.5 %);
- Laser 2's limit clipping: 1,304,504 → 7,696 (−99.4 %; today it is 1.54 MB under ZGC);
- with a blocked band as well: 1,987,642 → 94,568, or 29,512 with step 3.

The scorecard, re-run: `:projector-frame-blocked` 2,737,969 → 107,553 (42,481 with step 3). A limit that clips, NEW metric `:projector-frame-limit`: 1,381,225 → 102,897. There are no times yet: the load was too high.

**Checked:**
- The pin (§8.5) found no difference in 20,000 cases or in a 200-seed sweep.
- The pin catches 14 of 16 deliberate breakages (`safety_pin_20000_v2.txt`). The two it misses are the edges taken in another order, which changes nothing, and a part that only touches a blocked area being cut (`<=` made `<`), a cut of length zero.
- The safety, legacy-shows, zone-shows, multi-engine and contact-sheet tests (88) pass with the prototype swapped in by `alter-var-root`.

**The main risk** is the nil point. Today a nil or false point ends the frame (`clip-frame`'s `if-let`), and a rewrite that walks on would light the points after it. The pin catches exactly that (788 failures). Every commit carries `Safety-reviewed: the owner's yes to phase 3 (plans/2026-12-04-frame-copying §11 Q1, 2026-12-04)`, and the safety tests' expected values, tolerances and seed counts stay as they are.

#### Phases 4 and 5

- **Phase 4: `plans/2026-12-02-encode-garbage.md@e842569c` as it stands.** This plan measured its stage at 784 KB a realistic tick (escape analysis off) and 398 MB at stress. Its change 2 is in `idn/frame_rules.clj` (on the safety list, a refactor the list leaves free; `Safety-reviewed:` all the same). `output/sample_format.clj:49`'s `clamp` ends in `cond`'s `:else` and boxes, as `unit` did (follow-up 1): one more item for its list.
- **Phase 5, `laser-show.services.frame-service`, `laser-show.routing.compose`, `laser-show.services.show-clock`, `laser-show.backend.multi-engine`** (existing): what every laser recomputes once per tick. Re-checked on `6cc63379`: `compose.clj` and `multi_engine.clj`'s compose path are as phase 1 left them; `frame_service.clj` only moved down the file (the replay and recording merges). In commit order:
  1. **Follow-up 2** (above).
  2. **The master view joins each cue, then the cues** (`preview-data`, `frame_service.clj:701`; the join at `:717`, `(concatenate-frames (u/keepv #(concatenate-frames (vec (vals (:zone-frames %)))) cues))`): one join over every cue's zone frames, as P2 does for a laser. A join of joins is the join of their frames (§7), so the points are the same. 1–3 lines; `frame_service_test.clj` covers it.
  3. **Each cue's keys sorted for every laser:** `contributions` (`compose.clj:73`) sorts by `key-order` (`:43`) at `:88`, once a cue and laser in `projector-frame`, `split-sides?` (`:119`), `cue-points` (`:223`) and `cue-warnings` (`:274`, called from `show_clock.clj:197`), and again in the preview. `ref-frames` (`frame_service.clj:680`) sorts the same keys at `:692`. Sort them once at the render, into the zone frames' metadata, which `render-frames` (`frame_service.clj:598`) already builds at `:660`. But that metadata is attached only when `:item-points` or `:zone-steps` is there, and the dark path returns `{}` (`:595`), so every reader keeps a fallback: sort when the order is missing. 15–25 lines; low to medium risk, as a later rebuild of the map could drop the metadata and the fallback would hide it (a test checks the order is there on the render's output).
  4. **The preview's laser cells compose again:** `preview-data`'s `:projector-frames` (`frame_service.clj:722`) are delays running `compose/projector-frame` and `fit-guard/guard`, made for the tick at `show_clock.clj:355` and forced on the FX thread through `cell-points` (`views/components/preview.clj:160`), only while a laser's cell is shown.
     - **The engine's frame can't be taken as it is,** as this plan first said: `show-frame` (`multi_engine.clj:214`) calibrates and clips it (`:233`–`:245`) and the preview shows it before calibration; and an engine composes nothing when the laser has no engine (streaming off, no host), when nothing is playing, or in test-pattern mode (`projector-frame`, `:187`, `:210`–`:212`), where the preview still shows its frame. Engines also call their provider again for a keepalive resend of the same tick.
     - **The design:** NEW `:composed` in the tick's snapshot, `{pid (delay {:frame :regions :no-room? :fit})}`, built in `tick!` beside `:preview` (`show_clock.clj:355`); `show-frame` and `preview-data` both read it, and whichever thread asks first pays (a `delay` runs its body once, under its lock). 30–50 lines in `show_clock.clj`, `multi_engine.clj` and `frame_service.clj`; medium risk, because the engines and the preview then share one value.
     - Tests that change: `frame_service_test.clj:508` (`preview-projector-frames-are-what-the-engine-composes-test`, which checks the delay isn't forced), `preview_test.clj:13` (`cell-points-test`), `contact_sheet.clj:369`, and the scorecard's `b-projector-frame` (`scorecard_test.clj:434`), whose hand-made tick needs the new key.
     - **Built otherwise** (2026-12-04, As built "Phase 5"): metadata on the zone frames survives an `assoc`, so a later change to the map would leave its order stale and drop a key from a laser with no error. A comparator, `compose/compare-keys`, that compares two keys as `key-order` does without building its tuples got about 80 % of what no sort at all saves, with nothing new in the data.
  - Expected: small. `key-order` and `ref-order` were 5.8 % of a cue-warnings run and 1 % of compose (the handoff's profile); the master view's joins are 7 KB a realistic tick and 761 KB at stress; item 4 saves a laser's compose and guard on the FX thread while its cell is shown. All unverified until counted.

#### Phase 6, Future: points of five doubles, then frames (a design spike, Q5, Q8)

The research (`research/phase6-points/`) measured seven representations (§9.1 has the ones rejected). Make, read and Scale are ns a point, under G1 at load 5–7:

| | bytes per point made | bytes to read 5 values, escape analysis on: by `nth` · by `(p t/X)` | make · read by `nth` · Scale, ns | acts as a vector? |
|---|---|---|---|---|
| today's `[x y r g b]` | 200 (+120 through `t/make-point`'s boxed arguments) | 0 · 0 | 18 · 22 · 22 | yes |
| NEW deftype of five `^double`s (scratch `VP5`) | 56 | 120 · 0 where the site sees one point type | 9 · 27 · 15 hinted (24 not) | yes: every check |
| one `double[5n]` frame with a vector view | 40 | 144–152 · 24–32 | 2 · 23–25 · 3.3 | partly: `transient` throws |

1. **First, the deftype point,** about 150 lines, implementing `IPersistentVector`, `IFn`, `ILookup`, `IHashEq` and `java.util.List`.
   - **It behaves as a vector:** it passed every check of `fc_behaviour.clj`: `=` and hashes against vector literals, `nth`, `get`, destructuring, `subvec`, `peek`, `vector?`, transients and compose's joins, the safety stage, and byte-identical IDN packets.
   - **Makers change at once,** because a read site that sees two point types boxes (60 B a point with two types, 90 with four). Recounted on `6cc63379`, the same as at `b3a22dc8`: `types.clj`'s four makers (35 calls: `make-point` 9, 8 of them in `generators.clj`; `blanked-point` 9, all in `generators.clj`; `update-point-xy` 7, 6 in `shape.clj` and 1 in `calibration.clj`; `update-point-rgb` 10, 6 in `color.clj` and 4 in `intensity.clj`), `t/clamp-point-xy` passed as a fn 3 times (`effects.clj:443`, `:478`, `frame_service.clj:659`), and about 14 point literals (`safety.clj` 3: `:265`, `:270`, `:290`; `test_pattern.clj` 3 literals and 3 `(into [x y] colour)` at `:45`, `:59`, `:72`; one each at `frame_rules.clj:33`, `frames.clj:13`, `compose.clj:180`, `fit_guard.clj:216` and `calibration.clj:58`).
   - **Readers:** an accessor at the 35 `nth` and `get` reads (`fit_guard.clj` 17, `frame_rules.clj` 7, `output/sample_format.clj:185`–`:189` 5, `compose.clj:177`–`:180` 5, `preview.clj:57` 1), and in `effects/at` (`effects.clj:591`), which reads `(pt t/X)` inside every effect phase 2 migrated. The `(p t/X)` reads stay: 84 in 9 files and 10 in `types.clj` (110 before phase 2; `safety.clj` 22, `color.clj` 15, `shape.clj` 14, `intensity.clj` 9, `calibration.clj` 7, `effects.clj`, `idn/stream.clj` and `idn/output_config.clj` 5 each, `frames.clj` 2).
   - **Measured** with only the makers swapped, before phase 2 (`fc_spike_probe.clj`): chain-1fx 208,315 → 112,314 (−46 %), chain-4fx −6 %, calibration and projector-frame-pin −13 %. With escape analysis on (one JVM each, indicative): chain-4fx −50 %, and the tick 6.03 → 3.67 MB (−39 %).
   - **Phase 2 took much of that gain:** chain-1fx is 115,394 on master without a new point type, and `make-point`'s +120 B of boxed arguments is gone (its `:inline`, `types.clj:114`; the effects and generators call the makers with primitive doubles). What step 1 still saves is a point's 200 B → 56 B where one is made; **not measured against phase 2:** re-run `fc_spike_probe.clj` on master before Q8 is asked in earnest.
   - **What phase 2 changes for it:** a deftype with `^double` fields boxes nothing behind the makers' primitive arguments; the swap is in both `make-point`'s `:inline` expansion and its body, so code compiled before it keeps the old maker (a fresh JVM, not a REPL redefinition); `t/unit-box`'s shared 0.0 and 1.0 have no use once the fields are primitive, and go; `effects-pin-test`'s copies of the old makers still hold, as the new point is `=` to a vector.
   - The point is a vector, so C-1 (`docs/OUTPUT_DRIVERS.md:140`) holds. Needs Q8, and a measurement in the running app after phases 2–4 (Q5: none yet). Size: the deftype (about 150 lines), about 50 maker sites, 35 reads moved to an accessor and `effects/at`, a pin for the two safety-list files: about 15 files and 300–500 changed lines.
2. **Second, frames as `double[5n]`,** on one engine stage chain behind a conversion, built on step 1's accessors, with each stage measured first (§1.4's lesson). It is 6.7× faster on a static effect, but a read through `nth` costs 144 B a point, compose's joins break on `transient`, and about 20 files change.

#### Phase 7, Future: the GC choice (a probe, Q6, Q7)

The research (`research/phase7-gc/`) timed fresh frames, as the engines get them: one thread, escape analysis on, `:dev`'s flags, the median of 3 runs (7 for ZGC), load 3.4–8.0. µs:

| | ZGC as shipped | ZGC, `-Xms2g -Xmx2g` | G1 | Parallel | Serial |
|---|---|---|---|---|---|
| the realistic tick (render and 4 lasers) | 1,249 | 1,059 | 1,016 | 1,001 | 999 |
| its kernel time | 165 | 9 | 12 | 3 | 4 |
| the engines on a fresh tick | 997 | 850 | 723 | 755 | 757 |
| the stress engine path | 8,125 | 6,700 | 5,217 | 5,920 | 4,783 |

- **Pauses** (at 15–20× the app's allocation rate): ZGC under 1 ms; G1 up to 5.0–5.6 ms (47–54 at stress), Parallel 3.8–5.5 (75), Serial 6–10 (122–131).
- **Where ZGC's extra time goes:** the allocating stages. The guard, sanitize and encode run 13–26 % slower than under G1 at the same pointer width. Its load barrier adds two instructions on aarch64, and barrier slow paths were 0.2–0.8 % of the CPU profiles. ZGC has no compressed pointers, so references are 8 bytes and a point is 232 B.
- **The flags on `6cc63379`:** `deps.edn` `:laser-show` sets `-XX:+UseZGC` (`:42`), `-XX:NewRatio=1` (`:43`) and `-XX:CompileThresholdScaling=0.1` (`:45`); `:dev` sets no collector (`:88` is its `CompileThresholdScaling`), so `clj -M:dev:laser-show` runs `:laser-show`'s. The release's jpackage list (`release.yml:198`–`:204`) is `-Xmx2048m`, ZGC, `NewRatio=1` and `CompileThresholdScaling=0.1`: a 2 GB cap but no `-Xms`, so its heap still grows.
- **`-XX:NewRatio=1`** (`deps.edn:43`, `release.yml:203`) is read by no ZGC code; under G1 it would fix the young generation's size and practically stop pause-time control.
- **Compact object headers** (`-XX:+UseCompactObjectHeaders`, a product flag in 25, [JEP 519](https://openjdk.org/jeps/519)) take 19 % off a realistic tick's bytes (a point 200 → 152 B), but made the realistic tick 3–6 % slower under G1 and Serial and 16 % under ZGC as shipped (`research/phase7-gc/results/summary.txt`).
- **The probe** (`research/phase7-gc/phase7_probe_design.md`):
  - what runs: the show clock and one engine per laser sending to the loopback fake DAC, in test mode, paced at 60 Hz;
  - loads: the realistic one and an 8–12-laser busy show; 20 s warm-up, 120 s measured;
  - flags: ZGC as shipped against ZGC with a fixed heap and G1 with `MaxGCPauseMillis=5`; compact headers on the winner; `CompileThresholdScaling` 0.1 against 1.0;
  - judged on tick p99, ticks over 16.7 ms, and pauses. Its verdict sets both flag lists (Q7).
- **What exists for it:** `show-clock/start!` (`show_clock.clj:403`) and `tick!` (`:293`), `multi-engine/create-engine-for-projector` (`multi_engine.clj:297`), `app/start-test!`, and the fake DAC, the idn-mock-receiver library's `idn-mock.receiver` on `:dev` and the test aliases (`engine_wire_test.clj`, `output_lifecycle_test.clj`; the in-repo fake DAC was deleted in `70b87435`). `output-watch/watch!` (`dev/laser_show/output_watch.clj`) streams one projector for a set time and reports what arrived: no several lasers, no timings. `research/phase7-gc/gc_probe.clj` and its `run_*.sh` are the one-thread matrix above, not this harness; the loads are in `probes/scenarios.clj` and `bench/busy-show/scenarios.clj`.
- **What must be built** (NEW, run from scratch outside `plans/`, its numbers in this plan): the harness that runs the clock and an engine per laser to `idn-mock.receiver` in test mode, loads the two shows, adds the preview consumer and hiccup threads, records stage times into preallocated arrays and the receiver's arrival times, and a launcher that starts a fresh JVM per configuration with its GC log, interleaved, 20 s warm-up and 120 s measured. It is most of phase 7's work.

#### Phase 8, Future: the preview's drawing (a probe, Q9)

- **Seen:** in the running app's probe, the FX thread allocated 78–96 % of all the app's bytes (469–917 MB/s, 40–82 % of a core; §4.2), with the headless software renderer (`-Dprism.order=sw`, in `:test-ui-headless` at `deps.edn:295`, which the probe ran under; `:reflection` sets it too, `:255`).
- **What it draws:** the preview draws a segment or a dot at a time (`draw-lines!` and `draw-dots!`, `views/components/preview.clj:82`, `:108`). It makes a `Color` only when the colour differs from the last one set (`:103`, `:120`). `redraw-cell!` (`:163`) skips a cell whose `[points message w h]` is unchanged, and `redraw-thumbnail!` (`:269`) one whose frame is `identical?`.
- **Not known:** how much is the renderer and how much the preview. A real display renders on the GPU.
- **The probe:** the frame profiler and the FX thread's allocation on a real display (`:dev:laser-show` in test mode, no `:test-ui-headless`), before and after phase 5, whose item 4 stops the preview's laser cells composing again on the FX thread (`frame_service.clj:722`, forced through `preview.clj:160`). No tool records one thread's allocation in the running app on a real display yet: the one-shot probe (`deps.edn:113` `:probe`) runs headless, so its per-thread counter (ThreadMXBean, as `bench/live-app/probe-framegen.clj` reads it) needs a launch path of its own.

## 5. State placement

| Key / path | Lives in | Written by | Undo/dirty? |
|---|---|---|---|
| `:by-laser` in the routing (`rig.clj:495`) | the show clock's runtime: the cached routing (`show_clock.clj:223`), in each tick's snapshot | `rig/routing`, when one of `routing-keys` (`rig.clj:381`: `:rig`, `:projectors`, `:zone-groups`, `:zone-maps`, `:projector-effects`, `:drivers`, `:map`) isn't `identical?` to the cached one | no |
| NEW `:composed` in the tick's snapshot, `{pid (delay {:frame :regions :no-room? :fit})}` (phase 5, item 4) | the show clock's runtime: the snapshot `tick!` publishes (`show_clock.clj:355`, beside `:preview`), one per tick | the show clock thread makes the delays; whichever of a laser's engine thread (`show-frame`, `multi_engine.clj:214`) and the FX thread (`cell-points`, `preview.clj:160`, through `preview-data`) forces one first runs it | no |

Nothing else: every other change is inside a pure function. Phase 5 item 3's key order rides in the zone frames' metadata (`render-frames`, `frame_service.clj:660`), not in state.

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

`compose/pieces`, a plan on a laser with halves `{:L [-0.5 0 0.5] :R [0.5 0 0.5]}`: `{:L [a] :whole [w1 w2] :R [a]}` → `[(fit-region a L) w1 w2 (fit-region a R)]`; with no halves (`fits` nil) → `[w1 w2]`. After phase 5's follow-up 2: `{:L [] :whole [w1 w2] :R []}` with those halves, or with none → the plan's `:whole` itself (`identical?`), and `projector-frame` with that one plan → `concatenate-frames [w1 w2]`, the same points as before.

`preview-data`'s master view after phase 5 (item 2): cues with zone frames `{:a [p q]}` and `{:b [s] :c [t]}` → `(concatenate-frames [[p q] [s] [t]])`, the same frame as joining each cue's and then the cues'.

`rig/resolve-ref-for`: for Laser 2, the split middle of three, `:auto/left` → `[[:p2 :L nil]]`; `:zone/a` under Left / Right → the same; `:zone/c` under Left / Right (past the lanes) → `[]`; an unknown ref → `[]`.

`fit-guard/thin`: `(thin keeper-frame 2)` → its points 0 1 2 3 4 6 7 9 10 11 12 13 14 (`fit_guard_test.clj:120`).

Invariants:
1. Every prototype leaves every frame the same: the rig-shows golden, the zones pin, the contact sheets' digests and PNGs.
2. A join never copies a frame that is joined alone.
3. `resolve-ref-for` = `resolve-ref` filtered by laser, in order, for every ref, zone and laser.
4. `thin` = the old `thin` on any frame and cut.
5. No stage on the safety list changes in phases 1, 2 and 5. Phase 4's change 2 refactored `idn/frame_rules.clj`'s check, leaving its assertions alone, with its own pin and `Safety-reviewed:` (the encode-garbage plan).
8. Phase 5 changes no frame: each laser's composed frame, the preview's master view, ref frames and laser cells are `=` to before, and the contact sheets and their digests are byte-identical to phase 1's `-review` set.
6. Phase 2 gives every effect's frame the same bits as before on the pin's cases (§8.5), and a point whose x or y isn't a number passes a colour effect with static parameters as it does today.
7. Phase 3 keeps every outcome of `apply-safety`, `intervals` and `inside?` (the pin, §8.5):
   - a nil or false point ends the frame (`clip-frame`'s `if-let`, `safety.clj:198`);
   - the points it keeps are the input's own objects;
   - the default zone, or a frame wholly inside a zone with no blocked areas, comes back `identical?` (`:279`, `:283`);
   - a nil frame gives `[]` when there are blocked areas;
   - `eps` (`:29`), `min-allowed` (`:31`, kept by `>=`) and `min-blocked` (`:35`, ignored by `<`) as they are, and a whole move is exactly `[0.0 1.0]` (`full?`, `:187`).

   The one difference allowed: `intervals` or `inside?` called directly with a zone whose rectangles aren't a list of four numbers each throws at once. Only the tests call them directly (`safety_test.clj:55`–`:76`, `:326`; the pin).

## 8. Tests

### 8.1 Added by the prototypes
- `laser-show.animation.fit-guard-test/thin-takes-out-the-points-it-did-test`: the old `thin` (`thinned-as-before`), compared on 2,000 seeded frames (`random-frame`, seed 20261204) at 9 cuts each.
- `laser-show.routing.rig-test/resolve-ref-for-is-resolve-ref-for-one-laser-test`: five rigs (halves, both sides, one laser, excluded and off, groups, Each laser), every ref, zone A–Z and laser, and a routing made by hand.
- `laser-show.routing.targets-test/zone-index-reads-what-the-pattern-did-test`: the regex version against 1,070 refs: 266 names in each of 4 namespaces, and 6 other values.

### 8.2 That hold the frames (run on each prototype)
`laser-show.routing.rig-shows-test` (its golden), `laser-show.routing.zone-shows-test/zone-shows-route-as-recorded-test`, `laser-show.routing.compose-test`, `laser-show.animation.registry-property-test`, `laser-show.animation.fit-guard-test/guard-invariants-test`, `laser-show.services.frame-service-test`, `laser-show.backend.multi-engine-test`, `laser-show.perf.scorecard-test/allocation-scorecard-test`.

### 8.3 Probes (deleted in `ac15eb05`, read at `ac15eb05^`; they ran from the worktree root with `clj -M:mac-arm:dev -i <file>`; add `-J-XX:-DoEscapeAnalysis -J-XX:+UseSerialGC` for counts)
`copy_map.clj` (§1), `guard_probe.clj` (P1), `compose_probe.clj` (P2, P3), `sheets.clj` (`-J-Dsheet.tag=<tag>`: PNGs and digests into `debug-output/sheets/`), `array_branch.clj` (§1.4), `profile_summary.clj` (reads a clj-async-profiler `.txt`).

### 8.4 Before merging phase 1
The full unit and UI suites once on the merged tree (AGENTS.md "Merging"); `OUTPUT_WALK_SEEDS` doesn't apply (no output-runtime or driver change). Done (As built).

### 8.5 For phases 2 and 3
- **Phase 2, its first commit:**
  - NEW `laser-show.animation.effects-pin-test/effects-as-recorded-test` runs the 2,352 cases of `research/phase2-effects/p2_probe.clj`: every effect with static, global, sine and four per-point modulators, three keyframe drivers, odd frames with and without NaN, two times, and clamp-after on and off.
  - It compares each frame's digest with NEW `test/laser_show/animation/effects_pin.edn`, recorded on `b3a22dc8` before any change. The digests are quantised as `legacy_shows_test.clj:106` `digest` does, because `Math/sin` differs in its last bits across platforms.
  - NEW `…/odd-points-pass-colour-effects-test` pins §7's invariant 6.
  - On each later commit: `registry_property_test.clj:304` (`reads`), `effects_test.clj:555` and `:695` (the interpreter path), `modulation_test.clj:1091`, `legacy_shows_test.clj:253`, `zone_shows_test.clj:266`, each effect's tests, the colors, types and generators tests, and the scorecard.
- **Phase 3, its first commit, alone:**
  - NEW `laser-show.animation.safety-as-before-test/clips-as-before-test` (from `research/phase3-safety/safety_pin.clj`) holds copies of `safety.clj:47`–`:48` and `:94`–`:287` as they are at `b3a22dc8`. It passes on the old code.
  - It compares them with the new `apply-safety`, `intervals` and `inside?` on seeded zones and frames (`walk/seeds "SAFETY_PIN" [20261205]`, `test_support/walk.clj:14`; 20,000 cases), by `.equals` and by identity. It sets a floor on each of its 21 paths, and has a table of boundary cases.
  - On each later commit: `safety_test.clj` as it is, legacy-shows, zone-shows, multi-engine and the contact sheets, and the scorecard with `:projector-frame-blocked` lowered and NEW `:projector-frame-limit`.
  - Before merging, run `SAFETY_PIN_SEEDS=200` by hand.

### 8.6 For phase 5
- **Follow-up 2:** `laser-show.routing.compose-test`'s `cues-join-in-their-order-test` (`compose_test.clj:304`), `plan-points-equal-the-built-frame-test` (`:325`) and `composition-invariants-test` (`:407`), unchanged; NEW `…/lone-whole-picture-is-not-copied-test` checks a plan with empty halves gives its `:whole` `identical?` on a laser with halves and without; the scorecard's `:projector-frame` and `:projector-frame-blocked`.
- **The master view's join:** `laser-show.services.frame-service-test`, unchanged.
- **The keys' order:** NEW `laser-show.services.frame-service-test/render-carries-key-order-test` (the order is in the render's metadata, on the dark path too) and NEW `laser-show.routing.compose-test/order-without-metadata-test` (the fallback sorts as before); legacy-shows and zone-shows unchanged.
- **The preview's laser cells:** `frame-service-test/preview-projector-frames-are-what-the-engine-composes-test` (`frame_service_test.clj:508`) changes to check the preview and the engine get one value; `laser-show.views.components.preview-test/cell-points-test` (`preview_test.clj:13`); `contact_sheet.clj:369`; `multi-engine-test` and `show-clock-test` unchanged. The scorecard's `b-projector-frame` keeps a tick with no `:composed`, so it measures compose and the guard on every call rather than a cached delay (the design review's finding 1).
- On every commit: the contact sheets (`probes/sheets.clj`, a `phase5` tag) byte-identical to phase 1's `-review` set (§7 invariant 8). Before merging: the headless UI suite once, and `OUTPUT_WALK_SEEDS=200` on `laser-show.backend.output-runtime-walk-test` if item 4 changes how an engine reads its provider (AGENTS.md "Output lifecycle").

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
| Records, deftypes, structs for points ([clojure.org: datatypes](https://clojure.org/reference/datatypes)) | a record or a bare deftype isn't a vector: `nth` throws, `=` with a vector literal is false, `get` gives nil, and the safety stage drops every point, so the frame goes dark (`research/phase6-points/fc_behaviour.clj`): rejected. A deftype that implements a vector's interfaces passed every check: phase 6's first step |
| `vector-of :double` (Clojure 1.12.4 `gvec.clj`) | 96 B a point through the `Vec` constructor and the private `ams`, 360–480 B through the public `vector-of`, whose fixed arities stop at four: rejected, because it leans on clojure.core's internals |
| ham-fisted 3.038's `DoubleArraySubList`, dtype-next 11.027's buffers ([ham-fisted](https://github.com/cnuernber/ham-fisted), [dtype-next](https://github.com/cnuernber/dtype-next)) | 88–112 B a point and 8.4–10.8 MB of jars. ham-fisted's `.hashCode` isn't a vector's (a `java.util.HashSet` misses it) and its `assoc` gives its own boxed list; dtype-next's buffers aren't `vector?`, so the safety stage drops them: rejected |
| A Java point or frame class in `java/` | right vector behaviour from `APersistentVector`, not speed (5.0 ns a point against `aget`'s 4.7). `compile-java` (`build.clj:26`) would become a step every worktree and CI job that loads `src` needs; today only the uberjar compiles `java/` (`build-and-test.yml:283`), and the JFR events load by `Class/forName` in a `try` (`jfr_profiler.clj:439`): rejected |
| Generational ZGC ([JEP 439](https://openjdk.org/jeps/439), the default by [JEP 474](https://openjdk.org/jeps/474), the only mode by [JEP 490](https://openjdk.org/jeps/490)); G1 ([Oracle: G1 tuning](https://docs.oracle.com/en/java/javase/25/gctuning/garbage-first-garbage-collector-tuning.html)); low-pause collectors on modest heaps ([Cai et al., ISPASS 2022](https://arxiv.org/abs/2112.07880)) | ZGC stays: pauses under 1 ms against G1's 5–6 ms at the realistic load. Its extra time is in allocating, most of it the heap growing, which a fixed heap removes: phase 7 decides |
| Compact object headers ([JEP 519](https://openjdk.org/jeps/519)) | −19 % of a tick's bytes with no code change, but slower at the realistic load: tried on phase 7's winner only |
| `java.util.ArrayList`, a reusable buffer | frames are shared by 100 engine threads and the UI, so they stay immutable; a per-thread scratch would suit the guard's arrays (~300 KB a stress frame): not worth it after P1 |
| `subvec` shares structure, O(1) (`clojure.core/subvec` docstring) | the encoder's cut and the tests use it; nothing to change |
| Reflection ([clojure-goes-fast: performance nemesis](https://clojure-goes-fast.com/blog/performance-nemesis-reflection/)) | P1's first draft reflected on one `aset` and the guard went from 2.4 ms to 66 ms a call: the reflection check caught it |
| Reading allocation profiles: the top frame is the class, the one under it the site; not a rate ([clj-async-profiler: allocation profiling](https://clojure-goes-fast.com/kb/profiling/clj-async-profiler/allocation-profiling/)) | `probes/profile_summary.clj` prints both; rates from ThreadMXBean |
| Allocation is cheap and young GC little for ephemeral objects ([clojure-goes-fast: Valhalla vs. ray tracer](https://clojure-goes-fast.com/blog/valhalla-vs-ray-tracer/)) | judge a change by time with escape analysis on; count bytes with it off (the scorecard's rule) |

### 9.2 Not done
- **Thinning before joining** (the counts are known: `plan-points`): the guard's shares are spread over the lit runs of the whole joined frame, so thinning each piece alone gives other points. A fused join-and-thin would save one transient pass when a laser is over budget, about a tenth of the guard's time after P1 (estimate, unverified), at the cost of a second thinning path.
- **A Java vector builder** (bulk-copying 32-wide leaves): `PersistentVector`'s constructor and `Node` arrays are package-private; not without a Java class in `java/` and an internal API.
- **Frames as `double[]`** (phase 6's second step): §1.4 measured 7–9× on static effects, the research 6.7×; it ripples through every effect, the guard, compose, safety, the encoder, the preview and many tests, and `transient` doesn't work on it.
- **The encoder's two packet copies** (encode-garbage plan, out of scope there too): with the dark point's `into` and `doseq`'s chunks they are the 24,554 B the scorecard's `encode` still counts (that plan's As built, "Left").
- **Found, not this plan's:** Hue Shift, Saturation and the Oklab effects throw on a NaN colour channel, before and after phase 1 (48 of phase 2's 2,352 cases). `apply-effect-chain`'s fallback (`effects.clj:458`) then skips that effect for the frame and reports it.

## 10. Phases and lanes

| Phase | What | Tier | Branch | Needs |
|---|---|---|---|---|
| 1 | P1–P4 and the review's fixes | 1 | `frame-copying/investigate` | Merged into master, `b3a22dc8` (2026-12-04) |
| 2 | effects without boxing; first, follow-up 1 | 1 | `frame-copying/p2-effects` | Built, `05022745`; merged into master, `6cc63379` (2026-12-04) |
| 3 | the safety stage's clip, a refactor | 1, safety list | `frame-copying/p3-safety` | Built, `f2e3b74d`, the pin first and `Safety-reviewed:` on every commit; merged, `6cc63379` |
| 4 | the encode-garbage plan | 1 (its own) | `frame-copying/p4-encode` | Built, `60736979`; merged, `6cc63379` |
| 5 | once per tick; first, follow-up 2 | 1 | `frame-copying/5` | Built, `a6896d87` (item 4's design reviewed first, `research/phase5-item4-review.md`); merged, `a3c8a8c8` |
| 6 | points of five doubles, then frames: a design spike | Future | none | the running app measured after phases 1–4 (Q5; not done); step 1 re-measured on master; Q8 |
| 7 | the GC choice: a probe | Future | none | Q7 (its precondition, phases 2–4 landed, holds); the harness (§4.3) |
| 8 | the preview's drawing: a probe | Future | none | Q9; phase 5; a real-display launch with a per-thread allocation counter (§4.3) |

Phases 2, 3 and 4 ran as lanes, each owning its files (phase 2: `animation/effects.clj`, `animation/effects/`, `types.clj`, `colors.clj`, `modulation.clj`, `modulator_evaluators.clj`, `interpolation.clj` and `generators.clj`; phase 3: `animation/safety.clj`; phase 4: `idn/` and `output/sample_format.clj`), and one owner merged them (As built).

Phase 5 is one lane: `routing/compose.clj`, `services/frame_service.clj`, and for item 4 `services/show_clock.clj` and `backend/multi_engine.clj`'s `show-frame`. Its focused tests on each commit: compose, frame-service, preview, multi-engine, show-clock, legacy-shows, zone-shows, the contact sheets and the scorecard. The headless UI suite once before merging, since the preview reads its frames (AGENTS.md "Testing"). Item 4 changes where `show-frame` (`multi_engine.clj:214`) gets its composed frame. `show-frame` is called from multi-engine's `projector-frame` (`:187`), which AGENTS.md's safety list names, but the change leaves the guard, the projector effects and `guard-safety` after it as they are: a refactor the list leaves free. Its commit carries `Safety-reviewed:` all the same, as phase 4's did. Phase 7's harness can be built beside it, but its runs wait until no lane is running (AGENTS.md "Parallel agents").

## 11. Questions for the owner (Q1–Q6 answered 2026-12-04: "go with your recommendations"; Q7–Q9 open)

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
   **Answer: a Future item** (phase 7): a probe of the whole engine path under ZGC, G1 and SerialGC, to run before any stress load becomes a target. (Later the same day the 2–3× turned out to come from the probe, §1.3; phase 7's research and the probe's design are in §4.3.)
7. **The app's GC flags** (§1.3, phase 7). ZGC as the app ships it spends about 0.16 ms of a realistic tick growing its heap, and `-XX:NewRatio=1` does nothing under ZGC. When should phase 7's probe run and set the flags (`deps.edn:42`–`:45`, `release.yml:198`–`:204`)?
   **Recommended:** after phases 2–4 land, since they change how much the GC has to do. Then one commit sets both flag lists by the probe's verdict, and drops `NewRatio=1`. (They landed in `6cc63379`; the probe can run once its harness is built, §4.3.)
8. **Phase 6 and the safety list** (not needed until phase 6 starts). Its first step hands the safety stage and the sanitizer a new point type: a vector of the same five doubles, so the same values reach the same checks. In `safety.clj` (as phase 3 left it, `6cc63379`) that means 22 reads, `vector?` (`:258`) and 3 makers (`:265`, `:270`, `:290`); phase 3 took out its `subvec` and `peek`. In `frame_rules.clj`, 7 `get`s and a maker (`:33`). Yes on Q1's terms (a pin first, the safety tests' expected values untouched, `Safety-reviewed:`), or keep those files on today's points behind a conversion?
   **Recommended:** yes, on Q1's terms. A conversion in front of the safety stage would copy every frame, which is what phase 6 exists to stop.
9. **Phase 8, the preview's drawing.** In the headless probe the FX thread made 78–96 % of the app's garbage (§4.2). Add phase 8 (Future): a probe on a real display, after phase 5?
   **Recommended:** yes.

## As built

**Status:** phase 5 merged into master as `a3c8a8c8` (the last section below). Phase 1 (P1–P4) merged into master as `b3a22dc8` (2026-12-04), after the integrator's two read-only reviews, their findings fixed and the full suites run once on the final tree ("Review fixes" below), and measured on real data after the merge (the last section below). The owner's answers to §11 Q1–Q6 are recorded above. Phases 2–4 built, integrated and merged into master as `6cc63379` ("Phases 2–4" below); 6–8 Future.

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
- The full unit and UI suites ran once, on the final tree (the end of "Review fixes").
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

Phase 1 was then merged into master as `b3a22dc8` (2026-12-04).

### Merged, then measured on real data (2026-12-04)

Master was merged into the branch (`6bfb8fba`, `53313613`), and the integrator merged the branch into master (`b3a22dc8`). Then seven agents ran, each in a detached worktree of `6e4c7854` or `b3a22dc8`, committing nothing: three benchmarks (§4.2, `bench/`) and four research reports (§4.3, `research/`; phase 2's prototype is `research/phase2-effects/proto-v3.patch`).

Then, from the agents' worktrees, checked once more:
- the fixture shows' two digest files, and the busy show's two, are byte-identical;
- the scorecard on both trees (§4.2), and with phase 2's prototype (chain-1fx 115,394, chain-4fx 581,594, tick 3,585,918) and phase 3's (`:projector-frame-blocked` 107,553, or 42,481 with step 3; the limit 102,897), each the same to the byte as the agents' numbers;
- `update-point-rgb` at 224 B a call, against 152 with nested `if`s (follow-up 1, `research/phase2-effects/rgb_boxing.clj`).

The ten worktrees were removed once their scripts and results were in `bench/` and `research/`.

### Phases 2–4 (2026-12-04)

Three lanes, each from `309ba9f1`; phase 2 by this plan's author, phase 4 by its own lane (`plans/2026-12-02-encode-garbage.md@e842569c`, As built), phase 3 finished here from an earlier lane's uncommitted pin. Each lane got a read-only review of its whole diff; none found a blocker, and their findings are fixed on the branches. `frame-copying/integration` merges the three onto master `70b87435`; the two scorecard conflicts keep each lane's lines.

| Branch | Commits |
|---|---|
| `frame-copying/p2-effects` | `e2679e7e` the pin (NEW `effects-pin-test`, `effects_pin.edn`, copies of the old point makers, colour conversions and compilers); `d0ae2318` follow-up 1; `4cfa84b7` inline `make-point`, `unit-box`; `d9f41ba3` `ConstantNumber`, `effects/at`, `effects/map-points`, primitive compilers; `41ef0425` intensity effects, NEW `util/mod-double`; `92d2538c` shape effects; `7ec652f1` colour effects, the HSV channel fns and Oklab binding macros; `ae9dc484` generators; `05022745` review fixes |
| `frame-copying/p3-safety` | `47b50c98` the pin (NEW `safety-as-before`, `safety-as-before-test`); `c4f9ce38` the clip on double arrays; `4bb310d9` `hold-dark-jumps` by index; `f2e3b74d` review fix (a frame with no seq throws as before) |
| `frame-copying/p4-encode` | `3ae3895f`…`60736979` (the encode-garbage plan's As built); `181584df` review fixes, on the integration branch |

**The scorecard** (escape analysis off, bytes a call; `309ba9f1` against the integrated tree):

| Metric | before | after |
|---|---|---|
| chain-1fx | 208,314 | 115,394 (−45 %) |
| chain-4fx | 1,580,354 | 512,674 (−68 %) |
| calibration | 545,746 | 140,826 (−74 %) |
| encode | 488,930 | 24,554 (−95 %) |
| tick | 8,249,503 | 2,950,141 (−64 %) |
| projector-frame | 12,570 | 12,570 (follow-up 2, phase 5) |
| projector-frame-blocked | 2,737,970 | 42,450 (−98 %) |
| projector-frame-pin | 556,130 | 151,210 (−73 %) |
| NEW projector-frame-limit | 1,381,226 | 102,914 (−93 %) |

**Frames:**
- Phase 2: p2_probe's 2,352 effect cases and 76 whole frames bit-identical to `309ba9f1` after every commit, and the same 48 throw; the pin's golden, recorded on the old code, holds.
- Phase 3: the old-against-new pin green on the default seed and on 200 seeds; 19 of 21 deliberate breakages caught, and the two missed can't change an output (a cut of length zero, the edges in another order).
- Phase 4: the encoder's, sanitize's and sample-format's pins compare bytes, positions, exceptions and identity.
- The seven contact sheets (`probes/sheets.clj`, tags `phase2`, `phase3`, `phase3b` on the lanes and `integrated` on this tree) are byte-identical PNGs and digests to phase 1's `-review` set.

**The full checks, once, on the integrated tree** (master `31ba1f0d` merged in, the performance recording; 2026-12-04, Apple M1, load 3.3–4.4, each run alone): kondo as CI runs it, 0 errors and 0 warnings; the reflection check passes at each file's count; the unit suite, 2,899 tests, 673,800 assertions, 0 failures, with the scorecard at its baselines; the headless UI suite, 531 tests, 3,586 assertions, 0 failures; the seven contact sheets (tag `integrated2`) byte-identical to phase 1's `-review` set. Master's merge lowered its five new tick metrics, which this tree's effects and generators beat (tick-show 1,999,053 -> 743,211, tick-recording 1,140,028 -> 792,592, the other three 12-13 %). Before master moved, a unit run beside the UI suite had failed a wall-clock test of master's (`streaming-engine-test/engine-sends-again-before-the-longest-gap-test`, gaps of 182 ms against a floor of 185); it passed alone twice on that tree and twice on master, and the runs above were alone.

`frame-copying/integration` was then merged into master as `6cc63379` (2026-12-04). The plan was re-checked against it the same day (three read-only surveys of phases 5–8): §4.3's phase 5, 6, 7 and 8 sections, §10 and §11's Q7 and Q8 now cite `6cc63379`'s lines, follow-up 2's condition is corrected, and phase 5's item 4 has a design in place of "take the engine's frame".

### Phase 5 (2026-12-04)

One lane, `frame-copying/5` from master `d525081a`, by this plan's author: `74189d70` the plan's re-check (it was uncommitted on master's checkout), then:

| Commit | What |
|---|---|
| `605e79f7` | follow-up 2: `pieces` gives a plan with nothing on either half its `:whole` itself, and `projector-frame` hands a lone plan's pieces straight to the join. NEW `lone-whole-picture-is-not-copied-test` |
| `1acf5cd5` | the master view: one join over every cue's zones. NEW `probes/phase5_probe.clj`; a NEW case in `test-frame-data-contains-combined-points` |
| `f0e75ade` | the keys' order: NEW `compose/compare-keys` and `in-key-order`, used by `contributions` and `ref-frames`; `key-order` stays, the spec the comparator is pinned to (NEW `compare-keys-is-key-order-test`, 80,000 seeded pairs; red first, reversing the prefix rule, the zone order or the namespace compare fails it 3,254–5,423 times) |
| `a6896d87` | the preview's laser cells: NEW `frame-service/laser-frame` and `laser-frames`, the snapshot's `:composed`, read by `show-frame` and as `preview-data`'s `:projector-frames`; the contact sheet's ticks carry it. NEW `show-clock-test/engines-and-preview-compose-each-laser-once-a-tick-test` (red first: 3 failures with `show-frame` ignoring `:composed`). `Safety-reviewed:` |

Item 4's design was reviewed read-only before it was built (`research/phase5-item4-review.md`): build, with three changes, all in: the scorecard keeps measuring compose (its tick has no `:composed`), `show-frame` works the frame out only when a snapshot has no `:composed` (a laser missing from one draws nothing, so a wrongly keyed map can't hide), and one builder for the tick, the fallback, the preview and the contact sheet. Its nits 4–7 are in too (no delays without cues; a cached throw darkens that laser for the tick, said in `laser-frames`' docstring; the delay forced before the safety stage; the contact sheet's `:calibrated` reuse written down).

**Counts** (`probes/phase5_probe.clj`, escape analysis off, SerialGC, Apple M1, bytes a call; master `d525081a` against `a6896d87`'s parents as each item landed):

| | master | after |
|---|---|---|
| master view's join, realistic (it includes `ref-frames` without routing) | 13,400 | 11,008 (item 2) |
| master view's join, stress | 592,081 | 484,185 |
| every laser's compose, realistic (4 lasers) | 147,872 | 131,336 (items 1, 3; no sort at all: 130,560) |
| cue-warnings, realistic | 58,008 | 53,568 (item 3; no sort: 52,792) |
| ref-frames, realistic | 7,776 | 7,392 |
| every laser's compose, stress (100 lasers) | 21,655,217 | 19,091,137 |
| cue-warnings, stress | 10,615,554 | 9,566,354 |

The scorecard: `projector-frame` 12,570 → 10,466, the other three `projector-frame*` 2,104 B each lower (baselines lowered in `605e79f7`). Item 4 adds a delay a laser to each tick: the tick metrics read +623 to +656 B (+0.1 %; `tick` 2,953,426, against 2,952,770 on master, whose baseline 2,950,143 was already 2,627 B under it). Item 4's saving is one composition and guard a shown laser cell a tick, by construction (forcing the 4 realistic cells is 149,784 B); the running app wasn't measured (Q5, phase 6).

**Frames:** the seven contact sheets (tags `phase5a`–`phase5d`, one after each commit) are byte-identical PNGs and digests to phase 1's `-review` set; from `a6896d87` on, the sheets' `:render` and `:sent` stages read the shared delays.

**Checks on the branch:** kondo on `src` and `test` as CI runs it, 0 errors and 0 warnings; the reflection check passes; frame-service, show-clock, multi-engine, preview, compose, legacy-shows, zone-shows, zone-remap and the scorecard, 0 failures; the headless `ui-test.preview-test`, 11 tests, 0 failures. `OUTPUT_WALK_SEEDS=200` not run: item 4 leaves the provider and the engine's calls to it as they were, and the walk publishes hand-made ticks, which take the fallback (§8.6's condition doesn't hold).

CI ran the whole workflow on the branch (`4742a826`, run 47471494311): 14 jobs green. `ZONES_FUZZ_SEEDS=200` on `scale-test` and `zone-maps-test`: 0 failures. Master hadn't moved; the branch was merged into master as `a3c8a8c8` (2026-12-04).
