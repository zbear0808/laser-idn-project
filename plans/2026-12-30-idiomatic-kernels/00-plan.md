# Readable effects and preset generators

**Status:** In progress (2026-12-30: P1 5516bafc9)   **Last verified against:** a80a38161
**Depends on:** none   **Supersedes:** none   **Related findings:** perf-research/20-idiomatic #2 (`do-points`, landed), #4, #8

## Start here
The owner took every ★ (2026-12-30): up to 10 % slower each, no added garbage per point, all of A to F after the trial. P1 is built on `idiomatic-kernels/trial`. Next is: the owner reads its diff (`git show 5516bafc9`), then P2. Tier 1: no saved file, wire format or safety-stage function changes. The aim is code that says what a shape or effect *is*, with array slots and output arguments kept in a few helpers. Frames keep their bits.

## Current behaviour, and why it reads badly
Paths are under `src/laser_show/animation/`. The packed array itself is right and stays: a frame is one `double[]`, changed in place by kernels. The trouble is that its mechanics leak into the maths:

| # | Where | What hides the meaning |
|---|---|---|
| A | `generators.clj:42,56,111,153,260` | circle, line, spiral, wave and Abstract each repeat the same builder, dark first point and loop round two lines of maths; Abstract also passes x, y out through a `double[2]` and `.invokePrim` (`:281-294`) |
| B | `effects/shape.clj:42,54,81,101,106`, `effects/calibration.clj:63`, `effects/color.clj:78,113` | simple kernels name `a`, `base`, `idx` and write through `set-xy!`/`set-rgb!`, though each is only "new x y" or "new r g b" |
| C | `abstraction.clj:218-300` | 12 generators flattened into one `double[88]`, read as `(aget g (+ base 3))` for an amplitude |
| D | `warp.clj:61,148,169,192,212`, `effects/shape.clj:465` | corner, homography, term and box arrays read by bare number: `(aget c 6)` is the bottom right's x |
| E | `effects/shape.clj:469-550` (Clip) | one `double[9]` is segment, colour and both cut positions; `clip-edge!` returns a boolean and changes slots 4 and 5 |
| F | `effects/shape.clj:275-430` (Reveal) | 12 helpers over five parallel arrays; `overlap!` returns a count and three more values through `cut` |

## Evidence
Probe on 120e3daba, 1,000 points, JDK 27, escape analysis off. Bytes per call were the same on macOS arm64 and Linux x64. Translate and Circle, each candidate giving a frame `=` to today's:

| Style | Translate kernel | Circle |
|---|---|---|
| today | 40,288 | 40,136 |
| macro whose body ends in `[x y]` (B) | 40,288 | n/a |
| plain `^double` fns of position (A) | 40,360 | 40,248 |
| ordinary fn returning a vector, or `map` over points | 182,432 | 163,768 |

With escape analysis on, as the app runs, the vector kernel fell to 40,200 B: the JIT removes the vectors when it can inline the fn. `map` over points stayed at about 149,700 B.

Speed, µs a call (Translate / Circle), one case per JVM, warmed:

| Machine | today | `[x y]` macro | fn returning a vector | `^double` fns | `map` |
|---|---|---|---|---|---|
| Linux i7-7700HQ, one round | 16.7 / 41.3 | 16.7 / n/a | 15.3 / n/a | 12.4 / 47.8 (two other JVMs busy) | not run |
| Mac arm64, busy, best of 6 | 7.4 / 11.1 | 7.7 / n/a | 6.6 / n/a | not run / 11.0 | n/a / 52.5 |

So:
- The `[x y]` macro (B) matches today's code. `^double` fns for a generator (A) are probably level, but need a quiet run.
- `map` over points is about 5× slower and is out.
- A vector per point can be free, but isn't dependable: in one JVM that timed the cases one after another, the same kernel took about 190 µs, twice. The macro reads the same and doesn't rely on the JIT, so it is the choice for B.
- C to F have no probe yet. The Linux run gave up after one partial round, as other suites kept starting there.

## Changes
- **A.** NEW private `trace` in `generators.clj`: `[n rgb x-at y-at]`, each a `^double` fn of s in 0..1; the dark lead, then n points. A circle becomes `(trace n rgb #(r·cos 2πs) #(r·sin 2πs))` in spirit. `corners-frame` and `beam-fan-frame` keep their loops.
- **B.** NEW macros beside `effects/kernel` (`effects.clj:720`): `xy-kernel` and `rgb-kernel`. The body ends in a literal `[x y]` or `[r g b]`, which the macro turns into the write, so no vector is made; any other ending fails to compile. Example: `(xy-kernel [px py] {:at [x y] :clamp? clamp?} [(+ px x) (+ py y)])`. Kernels ending in `set-hsv!`, or that leave some points alone (Threshold), stay on `kernel`.
- **C.** NEW `deftype` with named `^double` fields per generator, in an object array of 12: `(.-amp gen)`.
- **D.** NEW macro `with-doubles` in `kernel.clj`: `(with-doubles [[tl-x tl-y tr-x …] c] …)` names an array's slots once, as plain `aget`s.
- **E.** Clip's entry and exit become two pure `^double` fns: the greatest entry and the least exit over the four edges. `seg` goes. Moves to NEW `effects/clip.clj`.
- **F.** Reveal split into three named steps (measure the path, choose what shows, cut the ends), one cut at a time, in NEW `effects/reveal.clj`. E and F also need requires wherever `effects.shape` is loaded to register (`services/frame_service.clj:35`, `vibes/groups.clj:11`).

**Out of scope:** the safety stage (AGENTS.md), including `make-effect-stage` and `chain-run`; `kernel_run.clj`; modulator evaluators; `frame/Builder`; vectors or seqs per point; a `reduce` over `Frame`, which would invite them.

## Phases, one branch each, in order
| Phase | Does | Goes on when |
|---|---|---|
| P1 trial | bit-level preset rows in the pin; A for Circle and Spiral; B for Translate and Rotation | the owner likes the diff, and the limits below hold |
| P2 | the rest of A and B; C | limits hold |
| P3 | D, then E and F, each its own commit | limits hold; an item that misses them is dropped, not tuned back into today's style |

## Checks
- Bits: `effects-bits-test` covers effects. Presets are pinned only to 1/65536 (`effects-pin-test/effects-as-recorded-test`), so P1 adds preset cases to `effects_bits_frames.edn` before changing code; the rows stay.
- Also `shape-test`, `frame-ops-test`, `warp-test`, `abstraction-test`, `generators-test`, `registry-property-test`, `effects-kernel-test`, the reflection check, and a contact sheet before and after.
- Garbage: the scorecard, with no baseline raised (it counts with escape analysis off, so a vector per point fails it).
- Speed: on the Linux machine (100.97.182.94, i7-7700HQ), old and new alternating in fresh JVMs, one case per JVM and again after warming on all cases, only while no other JVM is busy. The numbers go in this plan.

## P1 as built (4ef81b50c: pin, 5516bafc9: code)
- `trace` draws Circle and Spiral; `effects/xy-kernel` makes Translate and Rotation, and the `rotate!` macro is gone. `rgb-kernel` waits for P2, its first user.
- `xy-kernel`'s body is `[x y]` or a `let` ending in it; anything else fails to compile (`effects-kernel-test/xy-kernel-takes-only-a-body-that-ends-in-a-point-test`).
- Bits: `effects-bits-test` holds every shape preset too now. Same on arm64, and on x64 against frames recorded there from the old code. So no contact sheet: the frames are the same.
- The 610 animation tests pass on both machines; reflection and the scorecard pass with no baseline changed. Circle allocates 48 B more a frame and Spiral 80 B, whatever its size (two fns); the effects none.
- Speed, i7-7700HQ, no other JVM busy, 1,000 points, µs a call, median of 3 JVMs' fastest batch (2 for Rotation spread, mixed). The run was stopped after 3 of 5 rounds:

| Case | alone old → new | warmed on all cases old → new |
|---|---|---|
| Circle | 39.6 → 38.3 (−3 %) | 39.0 → 41.2 (+6 %) |
| Spiral | 39.8 → 42.1 (+6 %) | 39.3 → 41.6 (+6 %) |
| Translate | 17.7 → 17.9 (+1 %) | 22.0 → 22.0 (0 %) |
| Translate, spread wave | 55.1 → 56.3 (+2 %) | 57.2 → 56.5 (−1 %) |
| Rotation | 13.8 → 14.0 (+1 %) | 19.2 → 19.1 (−1 %) |
| Rotation, spread wave | 95.9 → 93.2 (−3 %) | 115.0 → 94.2 (−18 %, noise) |

Medians of whole runs swing by 30 % between JVMs: Translate's read 26 % slower alone, though its `run` is the same bytecode before and after. P2 and P3 compare the fastest batch, over at least 3 JVMs a side.

