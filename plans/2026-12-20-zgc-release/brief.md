# Ship ZGC instead of G1 (brief)

**Status:** Proposed (2026-12-20; the flag change is the branch's second commit; re-measured on master 9deaf82d, see below)   **Last verified against:** eaa9be5d
**Depends on:** none   **Supersedes:** none   **Related findings:** jvm-heap-flags (branch `jvm-flags/bench`, `c2f10246`)

## Start here
The release flags (`deps.edn:34` `:laser-show`, which `build.clj:75` `release-java-options` bakes into
installers) choose G1. On both workloads below, G1's young pauses (14–40 ms) set the worst show-clock gap,
and on an FB4 rig they set how long a buffered driver's queue must be. This branch swaps
`-XX:+UseG1GC` for `-XX:+UseZGC` and keeps the other two flags. Merge it only once Q1 is answered.

## Evidence (Linux i7-7700HQ, 4 cores / 8 threads, alone on the machine, JDK 25.0.5.1, host eaa9be5d)
Workload 1 is the jvm-flags harness (`jvm-flags/bench` `c2f10246`, `plans/2026-12-20-jvm-heap-flags/bench/run.sh`),
with these arms added: `zgc` = `-XX:-UseG1GC -XX:+UseZGC`, `zgc1` = the same plus `-XX:ConcGCThreads=1`, `zgcsoft`
= the same plus `-XX:SoftMaxHeapSize=1g`. It runs the IDN live path, 15 s warm-up, 60 s measured, 3 reps per
arm in two sessions (seeds 42 and 7). Medians, with base (G1) first:

| | n12 base → zgc | n200 base → zgc |
|---|---|---|
| worst show-clock gap ms | 25.4 → 18.0; 26.5 → 19.2 | 52.3 → 64.0; 95.9 → 57.4 |
| ticks > 20 ms late, per min | 4 → 0; 3 → 0 | 41 → 80; 75 → 101 |
| ticks > 33.3 ms late (a missed frame), per min | 0 → 0 | 9 → 23; 19 → 31 |
| tick p99 ms | 3.68 → 3.76; 3.56 → 3.82 | 20.8 → 25.5; 24.3 → 27.5 |
| longest stop-the-world ms | 22.5 → 0.69; 20.1 → 0.72 | 14.3 → 0.76; 54.2 → 0.66 |
| RSS MB | 672 → 2,780; 681 → 2,812 | 1,256 → 4,052; 1,232 → 4,054 |

`zgcsoft` holds RSS at 1.4 GB (n12) and 1.6 GB (n200), but at n200 it is late more often (136 ticks > 20 ms
a minute). `zgc1` is no better than `zgc`.

Workload 2 is the Pangolin add-on's live pull probe: the real show clock, N pull loops and N FB4 TCP
sessions on loopback (add-on `docs/reviews/2026-12-21-frame-gen-jitter/02-samples-ab.md`, 2 reps). Empty-queue
sends a minute at a 30 ms lead, G1 → ZGC: N=16 0 → 0; N=64 2–46 → 0–44; N=96 247–350 → 1–8. At N=96 the p99.99 of
the lead used up was 49–50 ms with G1 and 20–24 ms with ZGC.

## Reading
ZGC removes every pause over 1 ms. Below about 100 lasers, where this box has spare cores, that cuts the worst
tick and send by 30–50%. Its load barriers make each tick slightly slower, though (p99 +2–23%). At n200 with IDN,
where every tick runs close to its budget, that slowdown misses more frames than G1's pauses do. It also keeps a
much larger heap: +2.1 GB RSS at n12 and +2.8 GB at n200.

## Before Q1: evidence from the Mac, and what master changed since (added 2026-12-21 by the tick-cost session)

**Why master ships G1.** The tick-cost review's D1 (commit `22a0a5f9`, landed in `f67d202d`, owner-approved) moved the app from ZGC to G1 with compact headers. It was measured alone on the M1 Mac mini (8 cores, JDK 25.0.5) at `48f07a97`, before any tick-cost cut:

| | G1 | ZGC (the app's flags then) |
|---|---|---|
| Stage probe, whole tick, 4 / 20 / 200 lasers | 0.57 / 2.29 / 23.2 ms | 0.76 / 3.21-3.48 / 28.1-29.0 ms |
| Live 200 lasers, ticks a second | 60.1, 60.1 | 57.2, 50.7 |
| Live 200, tick median (p95) | 8.94 (14.3), 9.07 (16.8) ms | 11.6 (21.6), 14.9 (25.3) ms |
| Live 200, tick to send | 3.1-3.2 ms | 4.3-5.1 ms |
| Live 8 / 40 lasers, tick median | 1.07-1.79 / 3.14-3.65 ms (compact headers: 0.71 / 2.77) | 1.47-1.76 / 3.56-3.82 ms |

- **Why G1 won:** ZGC's barriers cost the mutator about 15-25%. G1's p95 was young pauses, about 5.4 ms median, one every ~18 ticks, driven by 33.5 MB allocated a tick (~2 GB/s) at 200 lasers.
- **A fixed heap:** 6 GB, with a 4 GB young generation, made G1 much worse: 58-94 ms pauses.

**What changed since this brief's runs (`eaa9be5d`).** Most of that allocation is gone on master (`9deaf82d`):
- point kernels and the fused effect runner (`fc89ce84`);
- the static chain cache (`2c67805b`);
- packed frames end to end, so a frame is one `double[]` and no point is boxed (`2929d1fc`, `9deaf82d`).

Scorecard, bytes per call, escape analysis off:

| Metric | Before | Now |
|---|---|---|
| tick | 2,910,637 | 445,950 |
| tick-stress-10 | 1,698,878 | 303,923 |
| chain-4fx | 505,474 | 45,802 |
| static 200-laser tick | 14,199,160 | 461,855 |

Stage probe at 200 lasers, G1, Mac, alone:
- whole tick 7.2 -> 3.2 ms;
- show clock's tick 3.4 -> 1.1 ms;
- sanitize 1.18 -> 0.17 ms;
- packet 2.1 -> 1.4 ms.

Live 200: 1.25 cores (show clock 0.15). G1's young pauses should now be far fewer and shorter. ZGC's per-read barrier cost doesn't shrink with allocation.

**Re-measured on master `9deaf82d` (2026-12-21):** full tables are in `plans/2026-12-21-gc-rerun/results.md` on branch `gc-rerun/bench`.

At 200 lasers on Linux, neither collector misses a frame now. Before, G1 missed 9-19 a minute and ZGC 23-31. ZGC is slightly ahead: 3 ticks a minute over 20 ms late, against G1's 7.

| | Linux G1 | Linux ZGC | Mac G1 | Mac ZGC |
|---|---|---|---|---|
| Longest pause at 200 lasers | 7.7 ms (was 14-54 ms) | under 1 ms | 2.9 ms | under 1 ms |
| Longest pause at 12 lasers | 17.6 ms | under 1 ms | 11.5 ms | under 1 ms |
| Extra RSS over G1 | | +2-3.3 GB | | +2-3.3 GB |
| Extra RSS with `SoftMaxHeapSize=1g` | | +0.7-0.8 GB | | +0.7-0.8 GB |

- **ZGC's cost on the tick:** about 20% on the M1, none on Linux.
- **Pull probe, FB4 at a 30 ms lead:**
  - at N=96, empty-queue sends a minute fell from 3-82 (G1) to 0 (ZGC);
  - at N=128, from 307-869 to 2-50;
  - the lead used, at p99.99, is 2-3× lower with ZGC.
- **What it means for Q1:** the brief's reason against ZGC at 200 lasers no longer holds. The trade is now memory for pause-free ticks.

**Tuned on the pull probe (2026-12-21):** `plans/2026-12-21-gc-rerun/zgc-tuning.md` on branch `gc-rerun/bench` has the full tables.
- **No ZGC knob beats plain `-XX:+UseZGC`** beyond run-to-run noise.
- **`SoftMaxHeapSize=1g` makes start-up worse** (56-362 ms safepoints), and a 2 GB hard cap brings allocation stalls. That favours A over C.
- **Leads with ZGC on the i7:** 15 ms up to 64 projectors, and 20-30 ms at 96. G1 needs more than 30 ms at 96.
- **The first seconds after a rig starts are broken under every collector** (1-2 s ticks): that's warm-up, not GC.

## Q1. Which collector ships?
On stage: with G1 a pause can drop a frame on any rig. With ZGC a small rig never drops one to a pause, but a
200-laser IDN rig on a 4-core laptop drops about twice as many.
- **A. ZGC** (this branch). The app takes about 2–3 GB more memory. ★ Typical rigs are well under 100 lasers, and
  buffered drivers (FB3, FB4) need a shorter lead.
- **B. G1 as now.** No memory cost. Leads stay long enough to cover G1's pauses.
- **C. ZGC with `-XX:SoftMaxHeapSize=1g`.** About +0.4–0.8 GB. At n200 it is late more often than either.

Blocks: merging this branch. Reply ★, or name the option.

## Tests
`build_test/release-java-options-test` and `build_test/jpackage-args-test` read the flags from `deps.edn`.
