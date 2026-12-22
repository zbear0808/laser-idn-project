# Sender pool: experiment results

**Status:** In progress (2026-12-21). Plan: `00-plan.md` (§2a method, §2b experiments, §11 answers).

**Machine:** `pop-os`, i7-7700HQ 4C/8T, kernel 7.0.11, JDK 25.0.5.1, on AC. Host `51610bea` (master, ZGC shipped), add-on `0ebd960` (the build of every recent Linux run; `origin/main` of the add-on is behind it, not past it).

**Bench code:** add-on branch `bench/sender-pool`, `docs/reviews/2026-12-22-sender-pool/` (copied from `2026-12-21-frame-gen-jitter/`). On the box: `~/bench/addon-sender-pool` (a clone of that branch next to `~/bench/laser-idn-project`). Raw data: `~/bench/sender-pool/out/` on the box, one set of files per run tag.

## 0. Method as run

### The §2a probe fixes (all smoke-tested, 60 s at N=96, `~/bench/sender-pool/smoke/`)

| Fix | How | Smoke check |
|---|---|---|
| One NIO selector peer | `start-peer!`: one `bench-peer` thread, a `Selector` over every connection | OS threads at N=96 fell from ~305 to 236-238 |
| Send start times | each send records `[headroom duration start-ns os-tid]`; raw sends in `<tag>.sends.bin.gz`, sends with consumed ≥ 8 ms or a send ≥ 3 ms in `<tag>.outliers.tsv` | outliers carry start and tid |
| Per-engine wake-late | `with-redefs` of `timing/park-until`: on `output-streaming-*` threads, when the call really parks, it records actual wake − target in per-thread, per-minute histograms (10 µs bins to 20 ms, then 1 ms) | ~60 parks a second per engine, one per send |
| 30 s warm-up | `BENCH_WARM_SECS=30` | window starts at ~55 s uptime |
| Slots for 10 min | 4 longs × N × 66 sends/s × 600 s (162 MB at N=128) | 60 sends/s per engine measured |
| /proc switches and schedstat | `sampler.py` (outside the JVM): every 100 ms each thread's `schedstat` run and run-queue wait, summed by role, plus each thread whose wait in the interval passed 0.5 ms; every 10 s each thread's voluntary and nonvoluntary switches | 3-6% of one core (N=64-128) |
| CPU frequency every 10 s | `cpuinfo_avg_freq` of each CPU, and the package temperature | 3.4 GHz flat |
| Safepoint log | `-Xlog:gc,safepoint:file=<tag>.gc.log:uptime` | |

`pidstat` was not used: the `/proc` sampler gives the same switch counts per thread and lines up with the probe's clock (both are `CLOCK_MONOTONIC`).

### Something the plan didn't know: the box isn't quiet

The box is also a home server (about 30 docker containers). During the first E1 attempt, `flaresolverr` (headless Chromium, driven by `prowlarr`) took 1-3 cores for tens of minutes, which the "no other java above 25%" gate can't see. Its 29-day average is only 0.03 cores, so it comes in bursts. That burst is a candidate for the 3× spread between reps of the same arm in earlier runs (unverified: those runs logged no foreign CPU).

So every run now also:
- waits until every other task's CPU (the top-level cgroups' usage, measured over 10 s) is under 0.9 cores;
- logs, every second, the CPU of every task outside the probe's JVM and the sampler ("foreign", from the cgroups; interrupts aren't in it, because `/proc/stat`'s softirq time includes our own loopback traffic), and the CPU pressure (PSI);
- is discarded and redone (up to 3 tries) when foreign CPU in the window averaged over 0.9 cores, or over 1.6 cores in some 10 s.

The background with nothing of ours running is ~0.6 cores (bazarr 0.23, qbittorrent 0.11, containerd, rustdesk …), so 0.9 is about the floor plus 0.3. The first E1 attempt's runs (no foreign log) are kept apart in `~/bench/sender-pool/e1a/` and not used.

## E1. Today's master, measured (verdict: the idea is not killed)

**Runs:** `e1-n{64,96,128}-r{1..4}`, lead 20, 10 min after a 30 s warm-up, ZGC + the release flags, one fresh JVM each, N interleaved (r1 64-96-128, r2 128-96-64, r3 96-128-64, r4 64-128-96), 19:30-21:46 on 2026-12-21. Every run passed the quiet gate: foreign CPU 0.40-0.45 cores mean, ≤ 1.18 in the worst 10 s; CPU at 3.4 GHz throughout, package ≤ 65 °C. Data: `~/bench/sender-pool/out/e1-*` on the box; table from `analyze.py runs out e1`.

| | N=64 (4 runs) | N=96 (4 runs) | N=128 (4 runs) |
|---|---|---|---|
| consumed p99.99 ms, per run | 5.8, 5.8, 5.6, 5.1 | **54.0**, 9.4, 12.3, 8.7 | 21.7, 16.4, 17.7, 17.6 |
| median p99.99 ms | 5.7 | 10.8 | 17.7 |
| consumed max ms | 8.7-23.9 | 34-198 | 61-171 |
| gaps in 10 min | 0-3 | 6-966 | 225-541 |
| send-call p99 / max ms | 0.32-0.33 / 6-20 | 0.39-0.52 / 16-177 | 0.81-0.87 / 42-154 |
| per-engine wake-late p99.9 ms (median engine) | 0.45-0.66 | 1.17-1.56 | 2.83-2.96 |
| canary wake-late p99.9 ms | 0.48-0.63 | 1.02-1.12 | 1.84-1.95 |
| show-clock tick p50 / p99 ms | 5.7-6.0 / 7.7-8.1 | 9.1-9.5 / 12.2-12.9 | 12.5-12.9 / 17.9-18.3 |
| ticks a second | 60 | 60 | 59.8 |
| process cores | 1.81-1.87 | 2.81-2.88 | 3.87-3.96 |
| OS threads | 173-174 | 237-238 | 300-301 |
| pull-loop switches a second, voluntary / nonvoluntary | 15.4k / 175-215 | 23.1k / 538-581 | 30.6k / 1,480-1,658 |
| **nonvoluntary switches per 1,000 sends** | 46-56 | **94-101** | 193-216 |
| pull-loop run-queue wait, summed over threads, ms a second | 43-72 | 298-393 | 1,288-1,449 |
| fb4-io run-queue wait, ms a second | 24-38 | 124-159 | 507-547 |
| **largest one-thread run-queue wait in a 100 ms sample**, p99 / max ms | 4.4-5.0 / 10-29 | 9.0-10.9 / **35-193** | 22-24 / 69-147 |
| sends with consumed ≥ 8 ms | 5-71 | 446-1,836 | 5,609-6,033 |
| … of which the sending thread itself waited > 2 ms in the run queue around the send | 100% | 99-100% | 100% |
| … median of that wait ms | 6-12 | 13-88 | 18-20 |
| longest safepoint ms | ≤ 0.9 | 1.1-3.4 | 2.6-12.3 |
| safepoints with "Leaving" > 1 ms, a minute | 0 | 0-0.3 | 0.7-1.5 |
| CPU pressure (PSI some avg10), mean % | 3.8-4.4 | 7.5-7.9 | 14.2-15.4 |

"Around the send" is the sampler's 100 ms intervals from 100 ms before the send's start to 200 ms after.

**The kill rule, at N=96.** It needs all three:
1. *< 1 nonvoluntary switch per 1,000 sends:* there are 94-101. **Not met.**
2. *The 10 Hz run-queue wait never passes 2 ms in the minutes with consumed outliers:* every outlier minute has one thread waiting 35-193 ms in a 100 ms sample. **Not met.**
3. *The bad reps show no more of either than the good ones:* the bad rep (`e1-n96-r1`, p99.99 54 ms) has the same switch rate (93.5 per 1,000) but the largest run-queue wait (193 ms against 35-58). **Not met.**

So the tail is our threads waiting for a CPU, measured rather than inferred: in 99-100% of the sends that consumed ≥ 8 ms, the sending thread itself had waited more than 2 ms runnable in the run queue. GC isn't it (no safepoint over 3.4 ms at N ≤ 96), the socket isn't it, and foreign load isn't it (quiet in all 12). The idea goes on to E2 and E3 at every N.

**What the tail is made of: a few episodes, not a steady drizzle.**
- At N=96, the sends that consumed ≥ 15 ms fall in 3-9 seconds of the 600. At N=64, in at most 1 second. At N=128 in 38-50 seconds. The top 5 seconds hold 58-81% of all ≥ 8 ms outliers at N=96. So p99.99 at N=96 (about 350 sends) is set by how many episodes a run happens to get, which is why reps differ.
- The bad rep's episode (`e1-n96-r1`, about 445 s into the window for 0.6-0.9 s, 1,364 outliers in 2 s; `episodes.py out 20 e1-n96-r1`):
  - every one of the 96 pull threads was runnable and waiting, and the pull loops ran 8 cores' worth (all logical CPUs), against their usual 1.9;
  - the C2 compiler threads ran 0.5-2.8 cores in the following second, against ~0 before;
  - no safepoint over 3 ms, the last ZGC cycle ended 0.5 s before, foreign CPU normal.
  
  That looks like all 96 loops falling into slower code at once, a deoptimization then a recompile, but E1 had no deoptimization log, so it is **unverified**. The log is on from the screen onward (`-Xlog:deoptimization=debug`, async), and the probe now records from the clock's start, so its own code doesn't deoptimize at the window's start (it did, 34 traps in the first smoke).
- A pool's bearing on that: in an episode the work exceeds the CPUs, so deadline order can't save every send, but K workers leave CPUs free for the compiler, and fewer runnable threads means a shorter run queue.

**Pilot SD for the rep count (§2a).**
- Per-run p99.99 at N=96: 54.0, 9.4, 12.3, 8.7 ms. SD 22.1 ms; without the bad rep, 1.9 ms; a robust SD (1.4826 × MAD) is 2.7 ms.
- A CI half-width ≤ 1.5 ms on the difference of two arms needs about 2 × (1.96 × SD / 1.5)² runs per arm: 26 at SD 2.7 and over 1,000 at SD 22. Both are over the cap, so **every long arm gets the cap, 8 runs**.
- With 8 runs per arm, the plan's E2 + E3 long runs (sharing one baseline at N=96 and 128, E3 adding N=64) come to about 104 runs, ~20 h. That and E1, the screens and the lost first attempts are ~26 h of the 35 h budget, which leaves ~9 h: one E4 or E5 block of 2-3 arms, not E5's full 12.6 h, unless the screen drops arms.

## Screen: E2 (permits) and E3 (virtual threads), 10 interleaved 60-s runs each at N=96

**Runs:** `s-{base,p4,p7,vt4,vt7}-n96-r{1..10}`, lead 20, 60 s after a 30 s warm-up, the 5 arms rotated per block and every other block reversed (`screen.plan`), 21:58-23:44. One run (`s-p7-n96-r9`) was redone for foreign CPU; the other 49 passed the gate (foreign 0.38-0.42 mean, ≤ 0.52 in the worst 10 s). Arms:
- `p4`, `p7`: `BENCH_PERMITS` 4 and 7, a fair semaphore around each engine's frame build and, separately, its send (E2);
- `vt4`, `vt7`: `BENCH_VT=1`, every `output-streaming-*` engine on a virtual thread, with `-Djdk.virtualThreadScheduler.parallelism` 4 and 7 (E3). `fb4-io` stays on platform threads.

Medians over the 10 runs (range in brackets):

| | base | p4 | p7 | vt4 | vt7 |
|---|---|---|---|---|---|
| consumed p99.99 ms | 9.96 (8.2-21.9) | 39.6 (26.8-52.2) | 32.5 (16.3-52.3) | **7.63** (5.9-9.5) | **7.87** (5.4-13.1) |
| consumed max ms | 16.3 | 42.5 | 34.8 | 10.8 | 12.9 |
| gaps a minute | 0 (0-45) | 1,100 (354-1,484) | 510 (0-882) | 0 (0-1) | 0 (0-1) |
| send-call p99 / max ms | 0.43 / 11.1 | 3.21 / 22.9 | 1.08 / 19.9 | 0.32 / 5.0 | 0.36 / 7.6 |
| per-engine wake-late p99.9 ms (median engine) | 1.42 | 0.76 | 0.99 | 1.71 | 1.42 |
| show-clock tick p99 / max ms | 12.4 / 23.0 | 11.5 / 15.2 | 11.8 / 15.2 | 11.5 / 18.2 | 11.6 / 18.9 |
| process cores | 2.86 | 2.81 | 2.81 | 3.00 | 3.17 |
| engine cores (pull loops, or the carriers) | 1.95 | 1.94 | 1.94 | 2.09 | 2.26 |
| OS threads | 237 | 237 | 237 | 148 | 151 |
| engine nonvoluntary switches a second | 507 | 559 | 504 | 596 (4 carriers) | 1,230 (7 carriers) |
| engine run-queue wait ms a second | 358 | 234 | 278 | 70 | 298 |

Per-run p99.99, sorted: base 8.2, 8.5, 8.6, 8.7, 9.2, 10.7, 10.7, 12.5, 13.6, 21.9; vt4 5.9, 6.9, 6.9, 7.0, 7.2, 8.1, 8.2, 9.1, 9.3, 9.5; vt7 5.4, 5.5, 6.6, 6.9, 7.6, 8.1, 8.4, 9.7, 10.7, 13.1.

**E2 (permits): a loss, as the old A/B found; dropped at the screen.** Both permit counts are 3-4× worse on p99.99 and turn 0 gaps a minute into 500-1,100, though they do shield the show clock (tick max 15 against 23 ms). The semaphore makes the sends queue: a send now waits for a permit behind everyone else's, and the permit sits idle until its parked thread is scheduled. By §2b that kills nothing: a loss moves on to E3. No long runs.

**E3 (virtual threads): better on every tail measure at N=96; on to long runs.**
- p99.99 down ~2.3 ms on the medians (7.6 and 7.9 against 10.0), the max down 3-5 ms, the send call's max halved, no gaps.
- It costs CPU: +0.14 cores (vt4) and +0.31 (vt7) for the process; the engines' own CPU is 7% (vt4) and 16% (vt7) higher.
- Virtual-thread parks wake on time: the median engine's wake-late p99.9 is 1.71 ms (vt4) and 1.42 (vt7) against 1.42 (base).
- No pinning: a 60-s `vt4` run with JFR (`smoke2-vt4-n96.jfr`) had no `jdk.VirtualThreadPinned` event (default threshold 20 ms). The JVM showed 5 carrier threads at parallelism 4.
- Long runs (`e3.plan`): base, vt4 and vt7 × N = 64, 96, 128 × 8 runs × 10 min, blocks of 9 runs with N rotated and the arms in a Williams order, started 23:50, ~13.7 h.

**What the screen can't say:** a 60-s run catches 0-1 episodes (E1), so the screen speaks for the steady part of the tail. The long runs decide.
