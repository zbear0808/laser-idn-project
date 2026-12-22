# GC rerun on master after packed frames: G1 against ZGC

**Status:** Reference (2026-12-21): the A/B that chose ZGC, and the input to the start-up, herd and sender-pool work.   **Code:** `9deaf82d` (master), harness at `671fbe6d`

## What ran
- **Workload 1, both machines:** the jvm-flags harness (`plans/2026-12-21-gc-rerun/bench/run.sh@4078e2ed`, copied from `c2f10246` with the zgc arms added). Live IDN path, 15 s warm-up, 60 s measured, 3 reps per arm, seed 42.
  - Mac: arms `base zgc zgcsoft pause10`, 24 runs kept, 1 discarded and redone.
  - Linux: arms `base zgc zgc1 zgcsoft pause10`, 30 runs kept, none discarded.
- **Stage probe and live 200, Mac:** `clj -M:mac-arm:test-timing stress`, G1 then ZGC, twice, back to back, with the release flags.
- **Workload 2, Linux:** the Pangolin add-on's live pull probe (FB4 on loopback, 30 ms lead), host `9deaf82d`. Run by the add-on session as its `ab-wc` A/B, 4 runs per cell (2 reps × 2 add-on builds that differ only in wire-code samples).

Arms:
- `base` is the shipped flags: `-XX:+UseG1GC -XX:+UseCompactObjectHeaders -XX:CompileThresholdScaling=0.1`.
- `zgc` adds `-XX:-UseG1GC -XX:+UseZGC`; `zgc1` adds `ConcGCThreads=1` to that, and `zgcsoft` adds `SoftMaxHeapSize=1g`.
- `pause10` is base plus `MaxGCPauseMillis=10`.

Machines:
- Mac: M1 Mac mini, 8 cores, JDK 25.0.5; `Machine:` lines say no other busy JVM.
- Linux: `pop-os`, i7-7700HQ 4C/8T, JDK 25.0.5.1, with its usual background services.

Raw data:
- Mac: `.local/jvm-flags/mac/` and `.local/summary-mac.md` in `../laser-idn-worktrees/gc-rerun`.
- Linux: `~/bench/gc-rerun/.local/` on the box, and `~/bench/ab-wc/` for the pull probe.

## Workload 1 at 200 lasers (medians of 3)

| | Linux before (`eaa9be5d`) base → zgc | Linux now base / zgc / zgcsoft | Mac now base / zgc / zgcsoft |
|---|---|---|---|
| worst show-clock gap ms | 52.3 → 64.0; 95.9 → 57.4 | 24.2 / 22.4 / 24.6 | 19.1 / 18.9 / 18.9 |
| ticks > 20 ms late, a minute | 41 → 80; 75 → 101 | 7 / 3 / 3 | 0 / 0 / 0 |
| ticks > 33.3 ms late (missed frame), a minute | 9 → 23; 19 → 31 | 0 / 0 / 0 | 0 / 0 / 0 |
| tick p50 ms | | 4.95 / 4.85 / 4.77 | 2.46 / 2.93 / 2.53 |
| tick p99 ms | 20.8 → 25.5; 24.3 → 27.5 | 16.5 / 15.9 / 17.0 | 5.34 / 5.71 / 5.73 |
| tick p99.9 ms | | 21.2 / 19.2 / 19.8 | 6.21 / 8.25 / 7.86 |
| longest GC pause ms | 14.3 → 0.76; 54.2 → 0.66 | 7.65 / 0 / 0 | 2.92 / 0 / 0 |
| G1 pauses > 5 ms, a minute | | 15 / 0 / 0 | 0 / 0 / 0 |
| process cores | | 2.87 / 2.54 / 2.62 | 1.36 / 1.24 / 1.30 |
| RSS MB | 1,256 → 4,052 | 791 / 4,061 / 1,518 | 692 / 2,662 / 1,384 |

- `pause10` is worse than base at n200 on both machines. On Linux it had 52 pauses over 5 ms a minute and 19 ticks over 20 ms late.
- `zgc1` is worse than `zgc`.

## Workload 1 at 12 lasers

| | Linux base / zgc / zgcsoft | Mac base / zgc / zgcsoft |
|---|---|---|
| tick p50 ms | 1.00 / 1.01 / 1.02 | 0.83 / 1.01 / 0.97 |
| tick max ms | 9.97 / 3.78 / 4.10 | 11.2 / 10.1 / 10.5 |
| longest GC pause ms | 17.6 / 0 / 0 | 11.5 / 0 / 0 |
| G1 pauses > 10 ms, a minute | 5 / 0 / 0 | 3 / 0 / 0 |
| ticks > 20 ms late | 0 / 0 / 0 | 0 / 0 / 0 |
| RSS MB | 608 / 2,706 / 1,440 | 566 / 1,716 / 1,355 |

G1's longest pauses are now at the small rig. On Linux, n12 base `GC(53)` spent 14 ms evacuating 4 MB of survivors, with 8 workers on the 4-core laptop (User 0.09 s, Real 0.016 s). `pause10` halves that to 8 ms at n12, but costs n200 more.

## Stage probe and live 200, Mac (two runs each)

| | G1 | ZGC |
|---|---|---|
| stage, whole tick (sine) ms | 3.40, 3.28 | 4.33, 4.18 |
| stage, every laser's frame ms | 0.56, 0.54 | 0.78, 0.73 |
| stage, show clock's tick ms | 1.09, 1.08 | 1.79, 1.65 |
| live, ticks a second | 60.0, 60.0 | 60.0, 60.0 |
| live, tick median (p99) ms | 2.45 (3.82), 2.43 (3.43) | 2.89 (5.33), 2.98 (6.44) |
| live, tick to send median ms | 2.28, 2.15 | 1.87, 2.11 |
| live, process cores | 1.46, 1.40 | 1.28, 1.28 |

The ZGC barriers still cost the work about 20-40% on the M1, but both collectors now leave the tick far inside its 16.7 ms. Before, at `48f07a97`, ZGC fell to 51-57 ticks a second at live 200.

## Workload 2: Linux pull probe, FB4 at a 30 ms lead (medians of 4)

| N | lead used p99.99 ms, G1 → ZGC | lead used max ms | empty-queue sends a minute (range) | tick p50 ms |
|---|---|---|---|---|
| 16 | 17.6 → 5.3 | 23.1 → 6.5 | 0 → 0 | 1.93 → 1.90 |
| 64 | 14.8 → 6.4 | 20.1 → 10.0 | 0-7 → 0 | 5.68 → 5.84 |
| 96 | 27.9 → 8.6 | 38.5 → 14.1 | 3-82 → 0 | 8.85 → 9.29 |
| 128 | 49.4 → 26.8 | 69.8 → 42.5 | 307-869 → 2-50 | 12.68 → 13.07 |

The brief's earlier N=96 was 247-350 → 1-8 empty sends; G1 now has 3-82. `zgcsoft` didn't run in this workload.

## Reading
1. **Q1's "against" case is gone.** At `eaa9be5d`, ZGC missed about twice as many frames at 200 lasers on Linux. Now neither collector misses a frame there, and ZGC is slightly ahead on lateness (3 against 7 ticks a minute over 20 ms).
2. **Packed frames cut G1's pauses a lot,** but didn't end them:
   - at 200 lasers, the longest is 7.7 ms on Linux (was 14-54) and 2.9 ms on the Mac;
   - at 12 lasers on Linux, there are still 17 ms pauses;
   - on the buffered FB4 path, G1 still needs about 2-3× ZGC's lead.
3. **What ZGC costs now:**
   - about 20% on the M1's tick and up to 40% on the frame stage (none on the Linux tick), which is harmless while the tick uses under 20% of its budget;
   - +2-3.3 GB RSS;
   - `zgcsoft` cuts the RSS cost to +0.7-0.8 GB, with about the same latency as `zgc` in workload 1. It is untested in the pull probe.
4. `pause10` and `zgc1` lose to their parents everywhere.
