# MaxGCPauseMillis sweep on Linux: how low can the pause goal go?

Status: done. 80 of 80 runs kept (8 goals × n12, n200 × 5 reps), plus one 10-minute
run each of the default and `MaxGCPauseMillis=1` at n200. Raw data, GC logs (gzipped),
per-thread CPU samples, the analysis scripts and their full tables:
`.local/jvm-flags/linux-sweep/` in this worktree (gitignored), also on the box at
`~/bench/jvm-flags/.local/jvm-flags/linux-sweep{,-long}/`.

## The answer

- **n200 (the stress case): no, it can't go to 1.** The knee is 10 to 20 ms. At 5 ms and
  below every rep is worse than the default: late ticks (>20 ms) 150 to 193 a minute
  against 99, three times the young GCs, three times the pause time, GC threads at 14 % of
  process CPU against 5 %, 0.3 more cores.
- **n12 (a real rig): 1 works, and 3 to 1 are the best values here**: no tick over 20 ms
  in any of 15 reps (default: 3 to 6 a minute), worst pause 8 ms against 24 ms, for 3.5×
  the GCs, about 1 point more GC CPU and 3.4× the committed heap. The goal itself is never
  met (0 % at 1); it only works because the pause floor at n12 (about 2 ms) is far under a
  16.7 ms frame.
- **What stops it is a pause floor, not garbage piling up.** A young pause costs about
  1 ms of fixed work plus copying whatever is alive in the young generation. At n200 that
  is 15 to 18 MB, 6 to 8 ms, whatever eden size G1 picks (130 MB or 1.4 GB). Below the
  floor G1 can only shrink eden to its minimum, which makes the same-length pauses
  three times as frequent.

## Machine and run

| | |
|---|---|
| host | `pop-os` (100.97.182.94), Pop!_OS 24.04, kernel `7.0.11-76070011-generic`, i7-7700HQ 4C/8T, 15.5 GiB RAM (4 GiB of swap held by other processes), `powersave` governor, system76-scheduler (nice 12) |
| JDK | Temurin 25.0.5.1+2 LTS; default heap: max 3.9 GB (1/4 of RAM), 2 MB regions, 8 parallel GC threads |
| code | `f67d202d` (origin/master), the checkout `~/bench/jvm-flags` as in `results-linux.md` |
| harness | `probe.clj` and `summarize.clj` as of `92095202`, unchanged; `bench/run-sweep.sh` (new, committed here) is `run.sh` from `92095202` with three changes: generic `pause<N>` arms, a fuller GC log (`-Xlog:async -Xlog:gc*,gc+ergo*=trace,gc+heap=debug,gc+age=trace,gc+phases=debug,safepoint`), and a 1 s sampler of `/proc/<pid>/task/*/stat` by thread group (GC worker, concurrent mark, refine, VM thread, JIT, engines, show clock) into `cpu/<tag>.tsv`. The log is async so that writing it is not inside the pauses. |
| arms | shipped flags (`-XX:+UseG1GC -XX:+UseCompactObjectHeaders -XX:CompileThresholdScaling=0.1`), default heap, plus `-XX:MaxGCPauseMillis=` 200 (`base`, the default), 50, 20, 10, 5, 3, 2, 1 |
| protocol | n12 and n200, 5 reps, shuffled round-robin seed 42, 15 s warm, 60 s measured, one fresh JVM per run, `DISPLAY=:0` |
| analysis | `analyze.py` reads each GC log inside the run's measured window (`:window-uptime-s`) and the CPU samples inside the same window; `tables.py` prints medians across reps (range in brackets) |

### Gate log

| time | event |
|---|---|
| 16:20:38 | first run started; no other JVM on the box all evening |
| 19:16:19 | all 80 runs done; no waits, no discards, every run `:ok? true`, the probe's own busy-JVM check empty at start and end of every run |
| 19:19 to 19:41 | the two 10-minute runs, no waits |

Load average 2 to 5 with the probe running, as in the earlier A/B (background containers,
qbittorrent, chromium untouched).

## Results

Medians of 5 reps, (min–max) for the counts that matter. "late" counts gaps between tick
starts over 20 ms and over 33.3 ms (a missed frame) in the measured minute. "eden" is eden
in use at each young GC. "goal met" is the share of young pauses at or under the goal.
"promo" is old-gen regions added by young GCs. "cores" is process CPU from `/proc`; "GC CPU"
is the GC worker, concurrent mark and refine threads as a share of it. Mixed, full and
evacuation-failure counts are summed over the 5 reps.

### n12 (allocation about 50 MB/s)

| goal ms | ticks/s | late >20 | late >33.3 | worst gap ms | tick p99 ms | young GC/s | eden MB med | eden MB mean | pause p50 | p99 | max | goal met % | promo MB/min | cores | GC CPU % | mixed / full / evac-fail (sum of 5) |
|---|---|---|---|---|---|---|---|---|---|---|---|---|---|---|---|---|
| 200 (5) | 60.02 | 4 (3–6) | 0 (0–1) | 27.4 (22.8–37.3) | 3.5 | 0.33 | 153 | 154 | 7.0 | 24.3 | 24.3 (18.6–31.3) | 100 | 10 | 0.48 | 3.3 | 1 / 0 / 0 (conc starts 0, remarks 1) |
| 50 (5) | 60.02 | 4 (2–6) | 0 (0–0) | 25.8 (21.1–30.1) | 3.5 | 0.32 | 156 | 155 | 6.9 | 22.8 | 22.8 (17.8–23.9) | 100 | 10 | 0.47 | 4.1 | 2 / 0 / 0 (conc starts 0, remarks 2) |
| 20 (5) | 60.00 | 4 (0–4) | 0 (0–0) | 22.6 (18.2–26.8) | 3.4 | 0.32 | 158 | 157 | 7.8 | 19.9 | 19.9 (14.0–23.6) | 100 | 10 | 0.47 | 3.5 | 0 / 0 / 0 (conc starts 0, remarks 0) |
| 10 (5) | 60.02 | 1 (0–2) | 0 (0–0) | 20.2 (17.2–24.0) | 3.5 | 0.38 | 114 | 143 | 6.5 | 10.1 | 10.1 (8.6–16.3) | 96 | 4 | 0.51 | 7.8 | 23 / 0 / 0 (conc starts 25, remarks 25) |
| 5 (5) | 60.02 | 0 (0–5) | 0 (0–2) | 17.8 (17.4–72.7) | 3.8 | 0.28 | 192 | 181 | 5.0 | 10.1 | 10.1 (8.4–49.8) | 51 | 2 | 0.48 | 1.5 | 24 / 0 / 0 (conc starts 27, remarks 27) |
| 3 (5) | 60.02 | 0 (0–0) | 0 (0–0) | 18.1 (17.7–19.5) | 3.9 | 0.68 | 28 | 78 | 5.5 | 8.3 | 8.3 (6.3–9.8) | 29 | 0 | 0.47 | 2.8 | 0 / 0 / 0 (conc starts 0, remarks 0) |
| 2 (5) | 60.00 | 0 (0–0) | 0 (0–0) | 18.9 (18.1–19.9) | 4.4 | 1.15 | 44 | 46 | 4.4 | 8.7 | 8.7 (7.0–9.9) | 9 | 2 | 0.45 | 4.6 | 0 / 0 / 0 (conc starts 0, remarks 0) |
| 1 (5) | 60.02 | 0 (0–0) | 0 (0–0) | 18.2 (17.3–18.3) | 4.0 | 1.17 | 44 | 44 | 3.5 | 8.2 | 8.2 (7.2–9.6) | 0 | 0 | 0.49 | 4.3 | 0 / 0 / 0 (conc starts 0, remarks 0) |

Mechanism columns: committed heap; allocation rate; G1's minimum young length (regions); the share of young-length updates where the minimum decided the size; smallest eden; G1's predicted pause and predicted base (fixed) time; shortest actual young pause; Ext Root Scanning (max over workers: thread stacks and other roots, 219 threads at n200); the phases other than evacuation; Object Copy (max over workers); bytes in survivor after a GC; the tenuring threshold; old-gen growth; total pause ms in the minute; time to reach a safepoint.

| goal ms | heap MB | alloc MB/s | min young rgns | min binds % | eden min MB | pred ms | pred base ms | young min ms | ext-root max ms | non-evac phases ms | obj copy max ms | surv MB | tenure thr | old growth MB/min | GC total ms | sp reach p99 ms | sp reach max ms |
|---|---|---|---|---|---|---|---|---|---|---|---|---|---|---|---|---|---|
| 200 | 268 | 50 | 6 | 0 | 148 | 7.8 | 5.75 | 2.3 | 2.14 | 1.20 | 4.1 | 3.0 | 15 | 10 | 207 | 0.18 | 0.18 |
| 50 | 270 | 50 | 6 | 0 | 150 | 6.8 | 5.81 | 2.1 | 2.21 | 1.61 | 4.0 | 3.4 | 15 | 10 | 206 | 0.16 | 0.16 |
| 20 | 274 | 51 | 6 | 0 | 150 | 6.5 | 5.02 | 2.0 | 2.19 | 1.44 | 3.9 | 3.4 | 15 | 10 | 166 | 0.19 | 0.19 |
| 10 | 194 | 51 | 4 | 0 | 114 | 4.5 | 1.81 | 2.2 | 2.23 | 1.71 | 3.0 | 1.7 | 15 | 0 | 195 | 0.17 | 0.17 |
| 5 | 324 | 50 | 8 | 0 | 40 | 3.8 | 1.62 | 2.0 | 1.79 | 1.05 | 2.0 | 1.5 | 15 | 0 | 92 | 0.18 | 0.18 |
| 3 | 594 | 53 | 14 | 77 | 28 | 3.5 | 1.62 | 2.1 | 1.44 | 1.57 | 2.4 | 1.6 | 15 | 0 | 202 | 0.16 | 0.16 |
| 2 | 932 | 51 | 23 | 99 | 44 | 3.1 | 1.39 | 1.8 | 1.31 | 1.23 | 1.8 | 1.5 | 15 | 2 | 303 | 0.14 | 0.14 |
| 1 | 920 | 51 | 23 | 100 | 44 | 2.8 | 1.30 | 1.8 | 1.29 | 0.96 | 1.4 | 1.4 | 15 | 0 | 289 | 0.16 | 0.16 |

### n200 (allocation about 800 MB/s)

| goal ms | ticks/s | late >20 | late >33.3 | worst gap ms | tick p99 ms | young GC/s | eden MB med | eden MB mean | pause p50 | p99 | max | goal met % | promo MB/min | cores | GC CPU % | mixed / full / evac-fail (sum of 5) |
|---|---|---|---|---|---|---|---|---|---|---|---|---|---|---|---|---|
| 200 (5) | 58.83 | 99 (67–126) | 26 (14–34) | 98.4 (67.5–102.8) | 25.6 | 1.92 | 420 | 420 | 9.1 | 34.3 | 38.3 (25.6–55.8) | 100 | 2 | 2.50 | 4.9 | 1 / 0 / 0 (conc starts 0, remarks 1) |
| 50 (5) | 59.33 | 88 (50–94) | 17 (14–24) | 82.1 (55.5–102.1) | 24.7 | 1.65 | 488 | 481 | 8.0 | 28.6 | 30.2 (18.5–40.6) | 100 | 0 | 2.48 | 4.2 | 1 / 0 / 0 (conc starts 0, remarks 1) |
| 20 (5) | 59.47 | 69 (40–135) | 12 (7–37) | 85.7 (51.0–95.6) | 22.0 | 0.55 | 1438 | 1439 | 9.6 | 37.1 | 37.1 (19.3–44.1) | 97 | 6 | 2.45 | 1.8 | 7 / 0 / 0 (conc starts 4, remarks 5) |
| 10 (5) | 59.43 | 66 (42–80) | 13 (11–16) | 99.7 (81.7–112.6) | 22.4 | 1.03 | 130 | 784 | 8.9 | 37.1 | 40.4 (29.4–46.1) | 71 | 12 | 2.45 | 2.6 | 0 / 0 / 0 (conc starts 0, remarks 0) |
| 5 (5) | 58.40 | 193 (123–250) | 35 (23–56) | 97.1 (88.1–106.7) | 28.2 | 5.93 | 138 | 137 | 9.5 | 28.7 | 50.0 (40.2–55.8) | 0 | 272 | 2.82 | 13.8 | 0 / 0 / 0 (conc starts 0, remarks 0) |
| 3 (5) | 59.05 | 160 (145–201) | 22 (13–25) | 97.4 (81.7–101.6) | 24.9 | 6.22 | 132 | 132 | 9.4 | 28.5 | 44.2 (27.8–45.0) | 0 | 202 | 2.79 | 14.0 | 0 / 0 / 0 (conc starts 0, remarks 0) |
| 2 (5) | 58.87 | 150 (119–205) | 23 (12–43) | 91.3 (84.9–117.7) | 26.3 | 6.38 | 126 | 128 | 9.3 | 36.3 | 41.9 (31.2–64.6) | 0 | 340 | 2.78 | 14.1 | 5 / 0 / 0 (conc starts 0, remarks 1) |
| 1 (5) | 58.08 | 179 (146–226) | 41 (29–54) | 97.8 (93.8–104.6) | 30.5 | 6.20 | 130 | 130 | 9.4 | 35.6 | 42.0 (39.5–62.4) | 0 | 184 | 2.83 | 13.8 | 0 / 0 / 0 (conc starts 0, remarks 0) |


| goal ms | heap MB | alloc MB/s | min young rgns | min binds % | eden min MB | pred ms | pred base ms | young min ms | ext-root max ms | non-evac phases ms | obj copy max ms | surv MB | tenure thr | old growth MB/min | GC total ms | sp reach p99 ms | sp reach max ms |
|---|---|---|---|---|---|---|---|---|---|---|---|---|---|---|---|---|---|
| 200 | 728 | 797 | 18 | 0 | 410 | 9.6 | 1.04 | 6.6 | 1.03 | 0.86 | 7.5 | 17.5 | 15 | 0 | 1192 | 0.09 | 0.12 |
| 50 | 842 | 802 | 21 | 0 | 426 | 8.9 | 1.09 | 6.7 | 1.01 | 0.85 | 6.5 | 14.7 | 15 | 0 | 1077 | 0.09 | 0.10 |
| 20 | 2438 | 797 | 60 | 6 | 112 | 11.8 | 1.40 | 7.0 | 1.06 | 1.09 | 7.7 | 17.9 | 15 | 4 | 389 | 0.11 | 0.13 |
| 10 | 2818 | 811 | 70 | 53 | 114 | 10.1 | 1.26 | 6.6 | 1.02 | 0.97 | 7.2 | 16.4 | 1 | 12 | 617 | 0.09 | 0.09 |
| 5 | 3096 | 812 | 77 | 100 | 120 | 10.7 | 1.14 | 6.6 | 1.02 | 0.84 | 8.0 | 17.5 | 1 | 270 | 3845 | 0.11 | 0.18 |
| 3 | 3052 | 820 | 76 | 100 | 122 | 10.5 | 1.08 | 6.5 | 1.04 | 0.83 | 7.7 | 17.5 | 1 | 200 | 3743 | 0.10 | 0.15 |
| 2 | 2874 | 819 | 71 | 100 | 120 | 10.4 | 1.10 | 6.6 | 1.02 | 0.85 | 7.6 | 16.1 | 1 | 340 | 3811 | 0.10 | 0.18 |
| 1 | 2974 | 808 | 74 | 100 | 120 | 10.1 | 1.16 | 6.5 | 1.03 | 0.86 | 7.6 | 17.6 | 1 | 182 | 3848 | 0.10 | 0.22 |

### n200 over 10 minutes (one run each)

| goal ms | late >20 | late >33.3 | worst gap ms | young GC/s | eden MB | pause p50 / p99 / max | GC total s | old gen after GC, min 0 → 3 → 10 | mixed / full / evac-fail | cores | GC CPU % | RSS MB |
|---|---|---|---|---|---|---|---|---|---|---|---|---|
| 200 | 892 | 191 | 120.8 | 1.70 | 474 | 7.9 / 25.9 / 47.6 | 9.1 | flat (old gen 160 → 170 MB) | 0 / 0 / 0 | 2.39 | 3.9 | 1301 |
| 1 | 1557 | 354 | 350.8 | 5.18 | 164 | 8.6 / 32.1 / 54.3 | 30.9 | heap after GC (mostly old) 621 → 994 → 1021 MB, of 2.9 → 3.6 → 3.7 GB committed | 0 / 0 / 0 | 2.61 | 11.7 | 2903 |

The 351 ms gap in the goal-1 run is not a GC: its longest pause is 54 ms and its longest
safepoint 46 ms (one with 29 ms to reach the safepoint, one of two over 1 ms). Its cause
isn't in the logs.

## The knee

| workload | best goal | where it gets worse | by how much |
|---|---|---|---|
| n12 | 3, 2, 1 (0 late ticks in all 15 reps, worst gap 17 to 20 ms) | 10 and 5 are erratic: 3 of 5 reps at 10 and 2 of 5 at 5 fall into back-to-back marking cycles (below); only those reps have late ticks, one of them a 73 ms gap | above 20 the default's behaviour returns (3 to 6 late ticks a minute, 24 ms pauses) |
| n200 | 10 or 20 (late >20: 66 and 69 against 99; late >33: 13 and 12 against 26; reps overlap the default's range) | 5 and below, every rep | late >20 +50 to +95 %, late >33 up at 5 and 1, GC pause time ×3.2, GC CPU 14 % against 5 %, +0.3 cores, RSS +1 GB |

So for a shipped default, 10 stays the right call (as `results-linux.md` found); 20 is as
good at n200 and slightly worse at n12; nothing under 10 is safe for a big rig.

## The mechanism, step by step

The hypothesis was: below some goal G1 hits its minimum young size (`G1NewSizePercent`,
5 % of the heap) and can't meet the goal; pauses stop shrinking, their count rises,
objects get promoted early, old gen fills faster, marking and mixed GCs appear, maybe
evacuation failure or full GC. Step by step, with the numbers:

1. **There is a pause floor, and it isn't root scanning. Confirmed, with a correction.**
   The work every young pause does whatever its size is about 1 ms at n200: Ext Root
   Scanning about 1.0 ms (219 threads' stacks), the other phases about 0.85 ms, G1's own
   predicted base time 1.0 to 1.4 ms. The rest is copying live young objects: 15 to 18 MB
   survive each GC at n200, at any eden size, and Object Copy takes 6 to 8 ms. The
   shortest young pause in any n200 run is 6.0 to 7.0 ms, and the median is 8 to 10 ms
   whether eden is 130 MB (goal 1), 420 MB (default) or 1.44 GB (goal 20). At n12 only
   1.4 to 3 MB survive, and the floor is about 1.8 ms (median 3.5 ms at goal 1).
2. **Below the floor G1 uses the minimum young size and misses the goal. Confirmed.**
   At n200 with a goal of 5 or less, the minimum decided the young length on 100 % of
   updates; eden sits at 120 to 140 MB; G1 predicts 10 to 11 ms and gets 9 to 10; 0 % of
   pauses meet the goal. At n12 the minimum decides from a goal of 3 down (77 to 100 %),
   eden 28 to 44 MB.
3. **The pauses stop shrinking and their count rises. Confirmed.** n200: 6.2 young GCs a
   second against 1.9, same median pause, 3.8 s of pause a minute against 1.2 s (6.4 %
   against 2.0 % of wall time). With a tick that takes 8 ms at n200, a 9 ms pause in the
   way makes it late, so late ticks follow the GC count. n12: the count goes from 0.33 to
   1.17 a second, but pauses fall from 7 to 3.5 ms (p99 24 to 8 ms), which is why low
   goals help there: at 50 MB/s, a smaller eden means fewer objects alive at the GC.
4. **The minimum is 5 % of the *committed* heap, and the heap grows. Not in the
   hypothesis.** The extra GC time trips G1's GC-time-ratio check, so G1 expands the heap:
   n200 commits 0.7 GB at the default and 2.9 to 3.1 GB at a goal of 5 or less (n12:
   0.27 to 0.92 GB). That raises the minimum young size (18 to 77 regions), so eden can't
   shrink below about 120 MB and the count stops at about 6 a second. The heap grows for
   nothing: about 600 MB of it holds data.
5. **Objects get promoted early. Confirmed, but it settles.** With a minimum-size young
   generation the survivor space is small, and the tenuring threshold drops from 15 to 1:
   anything that survives one GC (200 ms at 5 GCs a second) goes to old. In the measured
   minute (32 to 92 s after start) the old gen grows 180 to 340 MB a minute at n200 against
   0 to 12 at goals of 10 and over. Over 10 minutes the growth is front-loaded: about 600,
   200 and 160 MB in the first three minutes, then 2 to 10 MB a minute, ending at 1 GB
   against 0.17 GB at the default. It is garbage: the first marking cycle (just after the
   measured window, during shutdown) took the heap from 1032 MB to 144 MB. n12 never
   promotes early (threshold stays 15).
6. **Marking and mixed GCs appear. Refuted at the low goals, seen in the middle.** No
   marking cycle started in any window at n200 with a goal of 5 or less, nor in the
   10-minute goal-1 run: the old gen (1 GB) never reached the initiating occupancy of a
   3.7 GB heap. Marking appeared instead where the heap stayed small: n12 at goals 10 and
   5, in 3 and 2 of 5 reps, the heap stays at about 190 MB and G1 runs a cycle every few
   seconds (25 and 27 concurrent starts, 23 and 24 mixed GCs). Those mixed GCs must take at
   least one old region even when G1 predicts it will blow the goal ("added 1 marking
   candidate although the predicted time was too high": predicted 30 ms, took 50 ms), and
   they are the 25 to 50 ms pauses behind goal 5's worst rep. Goal 3 and below at n12 grow
   the heap to 0.6 to 0.9 GB and never mark.
7. **Evacuation failure or full GC. Refuted.** No "To-space exhausted", no full GC in any
   run. One "Evacuation Failure: Pinned" (a region pinned by native code, not lack of
   space), in `pause20-n200-r5` at 17 s, during warm-up, outside the window.
8. **Side effects.** GC CPU: n200 4.9 % of process CPU at the default, 2.6 % at 10, 14 %
   at 5 and below; n12 3.3 % at the default, 4.3 % at 1. Time to reach a safepoint stays
   about 0.1 ms at p99 in every arm, so safepoint sync is not part of it. `GCPauseIntervalMillis`
   defaults to the goal + 1 ms, so at goal 1 G1 logs "MMU target violated" (1 ms in 2 ms)
   on every pause; it changes nothing else.

**Why 10 and 20 helped at n200** (and why the earlier A/B saw a gain): not shorter
pauses, fewer of them. Their pauses are as long as the default's, but G1's prediction sits
close to the goal, and it swings eden between the minimum (about 60 regions) and about 830
regions (1.66 GB). The mean eden is 0.8 to 1.4 GB, so young GCs fall to 0.55 to 1.0 a
second against 1.9, and total pause time to 0.4 to 0.6 s a minute against 1.2. The cost is
a heap committed at 2.4 to 2.8 GB (RSS 2.6 to 2.8 GB against 1.2).

**In plain words:** a young collection costs about 1 ms plus the time to copy what is still
alive, and at 200 lasers about 16 MB is always alive, so a pause can't be shorter than
6 to 7 ms. Asking for less makes G1 collect more often with the smallest young space it
is allowed, which doesn't shorten any pause and triples their number. Garbage is
collected faster, if anything; the costs are more pauses that each make a tick late, more
GC CPU, survivors pushed into the old generation where they sit as garbage, and a heap
grown to 3 GB. With 12 lasers only 1.5 MB is alive, the floor is 2 ms, and every goal
down to 1 is fine.

## Oddities

- n12 at goals 10 and 5 is bimodal (a small heap with constant marking, or a larger heap
  with none), so its medians hide two regimes; the ranges show it.
- The n200 tables count promotion during a warm-up transient (the window starts 32 s
  after launch); the 10-minute run shows it falls to almost nothing after 3 minutes.
- The n200 worst gap is about 100 ms in every arm, the default included, and does not
  follow GC; neither does the goal-1 10-minute run's 351 ms gap. Something besides GC (the
  box's background load, or the probe's own threads) sets the worst case at n200.
