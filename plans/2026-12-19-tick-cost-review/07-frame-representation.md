# 07: frame representation (the shape every stage passes on)

Reviewer lane 07, read-only. Worktree `tick-cost-review`, branch `tick-cost-review/review`; `src/` is identical to `48f07a97` (`git diff --stat 48f07a97 HEAD -- src test` is empty), so every line number is `48f07a97`'s. Nothing was timed. I ran two counting probes, outside the repo: `~/scratch-tick-review/count-probe.clj` and `count-probe2.clj`, each run as `clj -M:mac-arm:dev -i`. They count bytes a call with `ThreadMXBean/getThreadAllocatedBytes`, after 20,000 warm-up calls, with escape analysis on (the JVM's default; the scorecard turns it off). They also count distinct objects with an `IdentityHashMap`. Findings marked *Ran* come from them. Every gain is *unverified* unless it comes from the brief's numbers, and each estimate shows its arithmetic. Sample-to-ms conversions use lane 01's rate: about 2,310 tick samples a ms.

## 1. Summary

A frame is a `PersistentVector` of 5-element `PersistentVector`s of boxed `Double`s. In this scenario that one shape costs about 33 MB of garbage a tick, about 2 GB/s at 60 Hz. It is 82.6% of all allocation samples: `generate-circle` 35.0%, `update-point-xy` 34.7% and `unit-box` 12.9%. Each point the circle makes costs 184 B, and each point an effect stage remakes costs 144 B (*Ran*). The shape also costs time in every reader:
- the transient `conj!` per point;
- `nth`, `RT.get` and `doubleCast` for each value;
- `good-point?` re-proving on the engine that every channel is a number.

**My lane's share** is about 5–6 ms of the 8.2 ms tick and about 3–4 ms of the engines' 14.3 ms. That comes to roughly 9–10 ms of the 23.16 ms probe, all of it the price of the shape rather than of the arithmetic.

**What the other lanes take first:** much of that is reachable without a new shape:
- lane 01's preset memo and lane 02's trig hoist on the tick;
- lane 05's `good-point?` fast path in sanitize;
- lane 04's specialised writers in the packet.

**What a packed frame still adds** after those, in this scenario: about 1.8 ms more on the tick, about 1–1.5 ms on the engines, and 28 of the 33 MB a tick. Its real payoff is in a real show. There, every point effect, item chain and calibration stage remakes every point (a 5-effect chain costs 679 B a point, *Ran*), and a packed in-place chain makes those stages free of allocation.

**The path:** representation-neutral APIs first (frame accessors, a point builder, a point-kernel effect API), then flip the type behind them. The add-on boundary already allows that: `output/api.clj` and C-1 already call a frame opaque.

## 2. The last review's findings in this lane

- **01 R1** (the circle regenerated every tick): **open**. `generate-circle` is 55.8% of the tick's samples and 35% of all allocation samples. It is lane 01's (its F1). It complements this lane: a memo removes the build, and a packed form makes what remains cheap.
- **01 R7** (colours boxed again per point): **open** (`types.clj:44`, `generators.clj:63`). Its size was understated. The colours are 2 `Double`s a point (`unit-box`, 12.9% of all allocation samples). A `Double` is 24 B on this JVM, not 16, because the 12 B header plus an 8-aligned field pads to 24.
- **01 R1's "≈144 B a point, 14 MB a tick"**: **wrong**. Counted: the circle is 184 B a point (92,160 B a call, *Ran*), and the rotation chain is 144 B a point more. That is (184 + 144) × 501 × 200 ≈ 33 MB a tick, not 14.
- **04-wire P6 / 03 #2's "about 60 KB a frame"**: **low**. A rotated frame holds 2,006 distinct `Double`s plus 501 vectors and 501 `Object[5]`s, about 72 KB live. It would be 20 KB packed.
- **01 R8 / 02 F3** (the preview's `:points` joins all 100 k points): **open** (`frame_service.clj:494`). With a packed frame, that join is an `arraycopy`.
- **04 W4** (`good-point?`'s generic reads): **open**, and taken up by lane 05 F1. A packed frame makes it moot, because a `double[]` can't hold nil or text.
- **02 F8** (the fit guard isn't a cost): **right**. `fit_guard.clj:211` reads to the first lit point, and `:214` passes the frame through.
- **This review's 04 P7** says a packed frame "changes the driver contract (§2: a frame is a vector of `[x y r g b]`)": **wrong**. `docs/OUTPUT_DRIVERS.md:35` and C-1 (`:168`) already say "A frame is opaque … Its Clojure type can change in any release", and `output/api.clj:1-6` says the same. See F5.

## 3. Findings

### F1. One point's trace: 2 full point allocations, 6 boxings and 2 vector builds a tick in this scenario; one more per effect, chain and calibration stage in a real show. **High**, *Ran* (bytes) and *Read* (stages)

The stress point, item k, goes through these stages:

| Stage | Code | Objects made per point | Bytes per point (*Ran*) | Boxings | Per-value reads |
|---|---|---|---|---|---|
| generate | `generators.clj:45-63`, `into-points` `:23-28`, `types.clj:38-49` | `PersistentVector`, `Object[5]`, 4 `Double` (x, y, g, b; r = 1.0 is the shared box) | **184** | 4 | — |
| item chain (`:rotation`) | `effects.clj:371` `(into [] xf frame)`, `shape.clj:114-127`, `types.clj:83-90` | `PersistentVector`, `Object[5]`, 2 `Double` (r g b are the input's) | **144** | 2 | 2 × (`IFn.invoke` → `nth` → `doubleCast`) |
| merge-key-frames | `frame_service.clj:155-169` | none (one item per zone). With n items, `concatenate-frames` re-`conj!`s every point ref (`frames.clj:12-28`) | 0 here | 0 | — |
| global, show-look, track chains | `frame_service.clj:211-235`, `:344-357` | none here. Each map-stage effect is ≈136 B | 0 here | — | — |
| compose | `compose.clj:222-241` | none (one picture, no halves). With halves, `fit-region` `:205-213` remakes every point | 0 here; **134** with halves | 2 | 2 |
| fit guard | `fit_guard.clj:196-225` | none under budget. `dim` `:186-194` remakes every point | 0 | — | to the first lit point |
| calibration | `multi_engine.clj:117-123` → `effects.clj:353` | none here (no chain). The default chain (rgb-curves + corner-pin at identity) rebuilds the vector: **14.7 B a point**. Each non-identity stage is ≈136 B | 0 here | — | 2 per stage |
| safety zone | `safety.clj:335-349` | none (default zone → `identical?`). With a zone, `wholly-inside?` `:324-333` reads every point | 0 | — | 5 `finite` + `vector?` + `count` + 2 compares |
| sanitize | `frame_rules.clj:13-22,48` | none (56 B a frame) | 0.1 | — | 5 × `RT.get` → `valAt` → `isInteger` → `nth`, then `finite` |
| encode | `stream.clj:193-218` | none (10.6 B a point is the two `byte[]`s, W2/P2) | 10.6 | — | 5 × `nth` + `doubleCast` |

- **Cost:** 328 B and 6 boxings a point a tick, so 33 MB a tick at 200 lasers. That is 82.6% of all allocation samples (my per-site attribution of `alloc-collapsed.txt`).
- **The ratios check out:** PV ≈ `Object[5]` ≈ 40 B, and `Double` 24 B. `update-point-xy`'s samples split `Double` 12.9 : PV 11.0 : `Object[]` 10.8, which is 48 : 40 : 40.
- **CPU:** `generate-circle` is 9,478 samples, 55.8% of the tick and about 4.1 ms; trig is 19% of that. `map-points` is 4,627 samples, about 2.0 ms, of which `update-point-xy`, `Tuple.create`, `conj`, `ensureEditable`, `arrayFor` and `doubleCast` are about 78%.
- **How much of that is the shape:** about 0.81 × 4.1 + 0.78 × 2.0 ≈ **4.9 ms of the 8.2 ms tick** is building and reading the shape, not computing the circle or the rotation.
- **Cause:** the shape itself. Every stage that changes one channel must make a new vector, a new array and new boxes. Every frame build is 501 transient `conj!`s, each one `ensureEditable` with a volatile read (16.2% of the tick inclusive).
- **Fix:** F-cuts L1 and M1–M2 below.

### F2. Every chain rebuilds its output vector, even when every stage is the identity, and the default projector chain is one. **Medium (real rigs)**, *Ran*

- **Where:** `effects.clj:371` always runs `(into [] … frame)`.
- **The default chain:** `events/handlers/projector.clj:31-43` gives every new projector `:rgb-curves` at identity and `:corner-pin` at identity:
  - `rgb-curves-xf` returns `identity` (`calibration.clj:45-47`);
  - corner-pin returns `(map t/clamp-point-xy)` (`shape.clj:163`), which hands back each in-range point as it is.
- **Counted:** a new vector with the same points, 7,488 B a 501-point frame (14.7 B a point), plus 501 `conj!`s and 501 clamp reads. This runs per laser per frame, on the engine thread (*Ran*: `identical?` false, every point `identical?`).
- **Also at rest:** `axis-transform-xf` (`calibration.clj:65-79`) at its defaults (no mirror, no swap) still runs `update-point-xy` on every point: 69,552 B a frame, 139 B a point (*Ran*). Lane 02 F6 lists the cue effects that do the same at their no-op values. Axis Transform is a calibration effect, so it costs this per laser, not per cue.
- **Fix:**
  - An xf that is `identity` drops out of `pairs`; with no pair left, `apply-effect-chain` returns `frame`.
  - `axis-transform-xf` returns `(if clamp? (map t/clamp-point-xy) identity)` when no flag is set, as `lens-xf` does (`calibration.clj:95-97,107`).
  - A chain whose only stages are `clamp-point-xy` can scan for a point out of range before it rebuilds (no allocation when none is out).
- **Risk:** low. Calibration runs inside `guard-safety`'s `f`, so this touches the order around the safety stage. Calibration isn't itself the safety stage, but the `verify-safety-stage` row "calibration then zone" must still hold.
- **Not in this scenario** (the stress projectors have no chain).

### F3. The boxed shape is why every reader re-proves its input. **High (engine CPU)**, *Read*

- **What the reads cost:** `good-point?` (`frame_rules.clj:13-18`) is 36 ns a point, 3.66 ms a tick at 200. Lane 05 F1 shows about 84% of that is dispatch: `RT.get` with a boxed key, then `finite`'s `number?`, `doubleCast` and `instance?`. `safety/finite-point?` (`safety.clj:222-225`) repeats it on a zoned rig. `write-point!` pays `doubleCast` (3.7% of the packet stage), `arrayFor` (1.6%), the itable stub (1.7%) and `reduce` (0.8%): about 7% of 10.67 ms, about 0.75 ms.
- **Cause:** a point is `Object`s, so nil, text, a `Ratio`, a short point or a non-vector are all representable. `frame_rules_as_before_test.clj:75` even pins `vector-of :double`, arrays, maps and lists as points. Every reader pays for that generality.
- **In a `double[]`:** the only bad value is a non-finite double. "Drop a point with a nil or non-finite channel" becomes "drop a point with a non-finite channel", with nil and text made NaN once, where values enter (the pack, or `t/channel`'s rule, `types.clj:67-72`). Sanitize becomes 5 `Double/isFinite` over contiguous doubles: about 2–3 ns a point, about 0.25 ms at 200 (*unverified*).
- **Fix:** L1 phase C (safety stage).
- **Severity:** High, but **safety stage: needs the owner's yes and the full gate**.

### F4. The engines read a 72 KB scattered object graph per frame, where 20 KB contiguous would do. **Medium (live)**, *Ran* (bytes), gain *unverified*

- **Counted:** a rotated 501-point frame is 501 PV (40 B) + 501 `Object[5]` (40 B) + 2,006 distinct `Double`s (24 B) + the vector tree (about 2.5 KB). That is about 72 KB, against `(double-array 2505)` at 20,016 B (*Ran*).
- **Why it matters live:** the show clock's core writes those objects and another core, often an E-core, reads them. The engine then reads them up to three times: the zone, sanitize, then encode. Lane 03 #2 and lane 04 P6 point to the live run's unexplained engine CPU and the probe's superlinear frame stage. 3.6× fewer bytes, read in order (which the prefetcher follows), is the representation's share of that.
- **Probe:** the live run's engine cores before and after L1, and `perf stat`-style cache counters if available.

### F5. The output boundary is already representation-free, but its implementation isn't. **Info (enables L1)**, *Read*

- **What the contract says:** `output/api.clj:1-6`: "A frame is opaque … its Clojure type can change in any release". The same is in `docs/OUTPUT_DRIVERS.md:35` and C-1 (`:168`). The test add-ons (`test-resources/addons/*`) use no `nth` (grep).
- **What the code does:** `api/x … api/b` are `(nth (nth frame i) t/X)` (`api.clj:20-44`). `sf/encode-points!` (`sample_format.clj:147-152`) and LSPS (`lsps.clj:221-245`, through `sf` and `cut-frame`) read points by `nth`.
- **What follows:** L1 needs no change to the add-on API or C-1 to C-13, only to these bodies.
- **What it doesn't cover:** effects aren't an add-on surface. `register-effect!` is called only from `src/laser_show/animation/effects/*` and 11 test files. So the effect API is internal and can change outright (AGENTS.md § No Users Yet).

### F6. Frame metadata, `identical?` and `=` all ride on the vector. **Info (design constraints)**, *Read*

- **Metadata:** the engine stamps frames (`multi_engine.clj:134-137`, `:246`, `:268-269`: `:tick :at-ns :present-at-ns :point-budget :fit`), and `latched-frame` is `(with-meta [] …)` (`:249`). Any new type must be `IObj`.
- **Sanitize drops it:** `sanitize-frame`'s `(vec frame)` already drops that metadata (`frame_rules.clj:48`; lane 04 P8).
- **`identical?`** shares work in `merge-pictures` (`compose.clj:131`), `map-frames-once` (`frame_service.clj:217-230`) and the thumbnail (`preview.clj:217`). A packed frame keeps it if frames stay immutable once published.
- **`=`** on drawn frames (`preview.clj:134-136`) walks 100 k boxed points. A packed `equiv` loop with `==` per double keeps Clojure's semantics, `(= 0.0 -0.0)` true and NaN unequal (`Arrays/equals` would not), and does no boxing.

### F7. `fit-region` and the fit guard's `dim` remake every point to change two or three channels. **Low (rigs with halves, or over budget)**, *Ran*

- **Where:** `compose.clj:205-213`, `fit_guard.clj:186-194`.
- **Counted:** `fit-region` is 67,216 B a 501-point frame (134 B a point, *Ran*). It runs per laser with halves, per frame, on the engine (the `laser-frames` delay).
- **Fix:** with L1, a loop over the xy slots of a copy. Without L1, nothing cheap.

## 4. Proposed cuts

### Quick wins (no API change)

- **Q1. Box each frame's colours once in the shape generators** (R7, F1).
  - **Where:** `generators.clj:45-63,65-82` and the other shapes. Compute `(t/unit-box r)` and the others once and build `[(t/clamp-coord x) (t/clamp-coord y) rb gb bb]`.
  - **Gain:** 48 of the circle's 184 B a point, 4.8 MB a tick (*Ran*-derived). The CPU gain is about the `Double.valueOf` + `unit-box` share, maybe 0.2–0.3 ms (*unverified*).
  - **Effort and risk:** S, low (the same values, the same clamps).
  - **Probe:** scorecard `:tick-pictures-200` bytes; stage probe tick.
  - Moot after lane 01's memo hits, and after L1.
- **Q2. Drop identity stages, and return the frame when none is left** (F2).
  - **Where:** `effects.clj:302-308,353-378`; `calibration.clj:65-79` for axis-transform at rest.
  - **Gain:** the default projector chain goes from a 7.5 KB rebuild a laser-frame to 0; an Axis Transform at rest goes from 69.5 KB a frame to 0 (*Ran*). Nothing in the stress scenario.
  - **Effort and risk:** S, low. Golden: `=` and `identical?` on the outputs.
  - **Probe:** scorecard `:calibration`, `:projector-frame`.
- **Q3. Lane 02 F6** (no-op cue effects return the identity) belongs with Q2.

### Medium refactors (representation-neutral: they pay alone, and they are L1's first phases)

#### M1. A frame accessor and builder namespace, `laser-show.animation.frame`, over today's vectors

```clojure
(frame/count f)  (frame/x f i) (frame/y f i) (frame/r f i) (frame/g f i) (frame/b f i)   ; ^double, i ^long
(frame/channel f i c)          ; NaN where today's t/channel gives NaN
(frame/blanked-at? f i)  (frame/drawn-at? f i)
(definterface Builder (^void add [^double x ^double y ^double r ^double g ^double b]) (build []))
(frame/builder n)              ; today: a transient vector; L1: a double[]
(frame/->frame x)              ; coerce: today identity on vectors; L1: pack anything point-like, bad → NaN
```

- **Why an interface:** a `definterface` method takes 5 primitive doubles. A Clojure fn can't, since prim fns stop at 4 args.
- **Port these consumers to it:** `api.clj:15-50`, `sample_format.clj:133-165`, `stream.clj:193-218` (with lane 04 P1's writers), `preview.clj:49-105,152-165`, `frames.clj`, `compose.clj:205-213`, `fit_guard.clj`, `point_budget.clj`, the offline render and `.ild` export, output-watch, the contact sheet.
- **Effort and risk:** M, low; no gain by itself.
- **Probe:** none needed. The suites and `idn.reference-test` pin it.

#### M2. A point-kernel effect API, fused (lane 02 F5, made representation-neutral)

```clojure
(effects/register-effect!
 {:id :rotation …
  :point-kernel (fn [time-ms bpm params ctx] kernel-or-nil)})   ; nil = identity: the stage drops out (Q2)
;; kernel: laser_show.animation.effects.PointKernel
;;   (^void run [^doubles a ^long base ^long idx])  reads and writes a[base … base+4] = x y r g b
{:id :decimate … :frame-op (fn [time-ms bpm params ctx] (fn [frame] frame'))}   ; count-changing or neighbour-reading
```

- **Which effects are which:**
  - 17 of the 23 point effects are pure per point and become kernels with mechanical ports: `effects/at`'s 4-arity already takes x and y as doubles (`effects.clj:422-427`). They are color ×6, intensity, blackout, threshold, trace-fade, scale, translate, rotation, corner-pin, bend, rgb-curves and axis-transform. Scale's around-content mode (`shape.clj:32-60`) buffers the frame to find its centre, so it becomes a frame-op that finds the centre, then runs the kernel.
  - The rest (reveal, clip, decimate, and lens, scanner-geometry and grid-warp's `subdivide`) become frame-ops. The warps split into subdivide (frame-op) plus move (kernel). `warp/point-xf` (`warp.clj:15-32`) is already this pattern with a `double[2]`.
- **On vectors (before L1):** the runner reads a point once into a scratch `double[5]`, runs a run of consecutive kernels, and writes one `[x y r g b]`. It shares the input's colour boxes when no colour kernel ran. k stages cost 1 allocation, not k: a 5-effect chain goes from 679 B a point (*Ran*) to about 150.
- **On a packed frame (after L1):** the runner copies the input once (`arraycopy`), then sweeps each kernel over the copy in place, kernel by kernel. Each sweep's call site is monomorphic, so the JIT inlines the kernel. Allocation is 0 a point.
- **Error fallback:** it keeps today's semantics. The input is never mutated, so on a throw it reruns from the input without the stage that threw (`effects.clj:336-351`).
- **Clamps:** each kernel applies its own clamp exactly as `update-point-xy` and `unit-box` do, so the values are bit-identical. Pin each effect with a golden against its transducer, including NaN, ±Inf, −0.0 and out-of-range inputs.
- **Effort and risk:** M–L, medium.
- **Probe:** scorecard `:chain-4fx`, `:calibration`; the stage probe tick.

#### Considered and not recommended: a `deftype Point` of 5 `^double` fields

It would be 56 B a point against 128–184 B, with no boxes, and it keeps the transducer API. But it is still one object per point per stage, still a transient vector build (`ensureEditable`), and still `vector?` and `nth` shims at every reader. It gets maybe half of L1's gain at most of M2's cost.

### Larger efforts

#### L1. A packed frame: `double[]`, stride 5, immutable once published

```clojure
(deftype Frame [^doubles a ^long n meta]
  clojure.lang.Counted  clojure.lang.IObj  clojure.lang.IMeta          ; count; stamp and :fit metadata
  clojure.lang.Sequential  clojure.lang.Seqable  clojure.lang.IReduceInit
  clojure.lang.Indexed                                                  ; compatibility view: nth → a fresh [x y r g b]
  clojure.lang.IPersistentCollection  clojure.lang.IHashEq  Object)     ; equiv: == per double, equal to any Sequential of equal points
```

**Phases:**

- **A. M1 and M2** on vectors.
- **B. Flip the producers.** Generators and the effect runner build `Frame`s:
  - the 12 presets (`generators.clj`, `abstraction.clj`, `text`/`fonts`, `svg.clj`, `ilda.clj:136-163`, and the ILDA store's cached frames);
  - `concatenate-frames` and `fit-region` become copies and loops.

  Gain on the tick, this scenario:
  - the generator's non-trig ≈ 3.3 ms → ≈ 0.2 ms (5 stores a point);
  - the chain's point work ≈ 2.0 ms → ≈ 0.2 ms;
  - total about −4.9 ms of 8.2 ms, and 33 → about 8 MB a tick (a 20 KB generator frame plus a 20 KB chain copy, × 200).

  With lane 01's memo already in, the generator part is gone, and B adds about −1.8 ms and −14 MB a tick (*unverified*).
- **C. The engine side, which is the safety stage.** `safety/finite-point?`, `wholly-inside?`, `clip-frame` and `hold-dark-jumps` (`safety.clj:222-349`), and `good-point?`, `all-good?`, `cut-frame` and `sanitize-frame` (`frame_rules.clj:13-58`), get a `Frame` path. Anything not a `Frame` keeps today's body after `frame/->frame`, so `frame_rules_as_before_test`'s fuzz domain still holds.

  Gain:
  - sanitize 3.66 → about 0.25 ms;
  - the encoder's representation share, about 0.75 ms, mostly goes;
  - 72 → 20 KB read per frame;
  - total about −4 ms of engine CPU a tick, or about −1–1.5 ms on top of lane 05 F1 and lane 04 P1 (*unverified*).

  **Safety stage: needs the owner's yes and the full gate** (`verify-safety-stage` TLC, several reviewer lenses, the scorecard and a quiet timing probe, a `Safety-reviewed:` trailer). It must not change which points light or where. The as-before fuzz test and `reference-test` pin that.
- **D. Delete the compatibility view, or keep it** (owner, D3). Port the tests that call transducers or register effects (10 and 11 files). The rest compare with `=` and read with `nth`, so they pass through the view.

**What it breaks** (counted by grep):
- the effect API, all 23 point effects (M2);
- the 12 generators;
- about 30 `src` files that read points through `t/X`, `t/R`, `make-point` or `[x y r g b]`;
- 24 `subvec`, `peek`, `conj` and `into` sites on frames in `src`;
- in tests: 65 files with 554 point literals, which pass through the view, and 53 files that read points by `nth`, `first` or `get`, which also pass;
- `preview.clj:36-37`'s `vector?`;
- the AGENTS.md § Points text and `types.clj`'s docstring;
- for add-ons, C-1 to C-13 and the IDN bytes: **nothing**. The doubles are the same doubles, and `frame/->frame` packs the oracle tests' vector inputs exactly. Floats are ruled out for that reason (D5).

**Effort and risk:** L, medium. **Probe:** the stage probe at 50/100/200, the scorecard `:tick-*`, `:chain-4fx`, `:encode` and `:projector-frame*`, the live run's engine cores, and contact sheets before and after (frames are `animation/` and `routing/`).

#### L2. Packed on the engine side only

Pack once in `show-frame` before `guard-safety`, and run the zone, sanitize and encode on the packed frame.
- **Gain:** about −4 ms (C's gain) plus about 1 ms for the pack (one pass of boxed reads, about F1-fast-path cost). Net about −3 ms of engine CPU, and nothing on the tick.
- **Effort and risk:** M, but all of it is in the safety stage (`projector-frame`'s path), so it needs the owner's yes.
- **When it's right:** if the owner won't change the effect API. Otherwise L1-C does the same with no pack.

#### L3. A reused buffer per laser

**Not now.** The sent frame escapes:
- into the thumbnail observation (`streaming_engine.clj:256`), drawn later on the FX thread;
- into output-watch and the preview's `:projector-frames`.

Reuse needs an ownership protocol (copy on observe, or a generation-checked ring). A 20 KB `double[]` a frame from the TLAB, dead young, is about 240 MB/s at 200 × 60, against about 2 GB/s today. Look again only if the scorecard or GC logs say so after L1.

### Owner decisions

- **D1.** The target:
  - (a) the quick wins plus the other lanes' cuts only;
  - (b) L2, engine-side packing;
  - (c) L1, packed end to end, staged A → D.

  Recommended: (a) now, then (c) starting with M1 and M2, which pay alone.
- **D2.** Replace `:apply-transducer` outright with `:point-kernel` / `:frame-op`, with no dual path. AGENTS.md's no-users rule allows it, and effects are no add-on surface.
- **D3.** Keep `Frame`'s vector view (`nth` → a fresh point, `seq`, `=` with vector literals) for tests and the REPL, or delete it and port the tests to `frame/points`. A permanent view is a slow path that hot code could fall into: a kondo rule or a reflection-style check would have to keep `nth` on frames out of `src`.
- **D4.** Phase C, the safety stage.
- **D5.** Stay with `double`. `float[]` would change the bytes the oracle's inputs encode to.
- **D6.** No buffer reuse (L3) until measured.

## 5. Order of work, and what it depends on in the other lanes

1. **The other lanes' quick wins first:** lane 01's preset memo, lane 02's trig hoist and F6, lane 04's P1 writers, and lane 05 F1 (owner). They take most of this scenario's per-point cost without a new shape. Q1 and Q2 here alongside.
2. **M1** (accessors and builder) in the same window as lane 04 P1, since both rewrite `write-point!` and `sf/encode-points!`. Do them as one change, or P1 first and M1 over it.
3. **M2** (kernels): lane 02 F5 is the same design. One lane should own it, with the representation-neutral kernel signature above (`a`, `base`, `idx`), not a `double[5]`-only one, so phase B needs no second port.
4. **L1-B**, after lane 01's memo: the memo's cached frame must be immutable, so the in-place runner copies first.
5. **L1-C**, owner's yes, after lane 05 F1. F1 is then the non-`Frame` path.
6. **L1-D.** Then the docs: AGENTS.md § Points, `types.clj`, `OUTPUT_DRIVERS.md` §2 (whose wording can stay).

## Probes that would settle each claim (for the one agent alone on the machine)

- **F1 and Q1:** scorecard `:tick-pictures-200` bytes a call before and after (escape analysis off); the stage probe's tick column at 50/100/200.
- **F2 and Q2:** scorecard `:calibration` and `:projector-frame`; a new metric, the default projector chain over a 501-point frame (expect 0 B after).
- **F3 and L1-C:** the stage probe's sanitize column; `frame-rules-as-before-test`; `verify-safety-stage`.
- **F4:** the live 200-laser run's engine cores and tick-to-send, before and after L1-C. Repeat on a zoned rig (`rigs/rig-state` with `:limits`).
- **M2:** scorecard `:chain-4fx` (expect about 1/k of today's bytes on vectors, 0 a point packed); a per-effect golden of kernel against transducer.
- **L1-B:** the stage probe tick with and without lane 01's memo; contact sheets before and after.

## Verification of the High findings (2026-12-19, a second reviewer at HEAD)

- **F1 (per-point trace): confirmed.** JDK 25.0.5, compressed oops, compact headers off: a Double is 24 B (counted), a 5-vector with one new Double 104 B, a circle point 184 B. `tick!` at 200 lasers: 33.5 MB a tick (counted median). Overstated: "4.9 ms of the tick is the shape" counts the circle's clamps, arithmetic and loop, which a packed form keeps; call it about 4 ms. Missed: `-XX:+UseCompactObjectHeaders` (works with ZGC on 25) cuts a circle point to 141 B (counted), with no code change; and a G1 young pause scales with the live objects copied (about 600 k points in the snapshot), so packing cuts both GC frequency and pause length.
- **F3 (the boxed shape makes readers re-prove input): confirmed but overstated.** Most of `good-point?`'s cost is generic `get` and `finite`, which 05 F1 fixes without a new shape. Pack conditions: read with `get`, not `nth` (a `(list x y r g b)` point is dropped today); keep today's choices (`{:x …}` and short points dropped, 6-element, `double-array` and `vector-of` points kept). Sanitize still keeps C-1's dark first point and two-point minimum.
- **F5 (a packed frame changes no driver contract): confirmed with conditions.** `api.clj:1-6`, `OUTPUT_DRIVERS.md:35` and C-1 say a frame is opaque and its type can change. C-2 and C-13 use a literal `[]` as dark now, so the API must accept `[]` as well as the packed type and keep `count`; `cut-frame` must return the packed type and its docstrings (`api.clj`, `frame_rules.clj:25`) change. Still the safety stage.
