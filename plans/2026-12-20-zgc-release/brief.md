# Ship ZGC instead of G1 (brief)

**Status:** Proposed (2026-12-20; the flag change is the branch's second commit)   **Last verified against:** eaa9be5d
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
