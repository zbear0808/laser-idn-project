# JVM heap and GC flags: does more RAM buy stability? (brief)

Status: research, no production change. Branch `jvm-flags/bench`, worktree
`../laser-idn-worktrees/jvm-flags-bench`, base `origin/master` `f67d202d`.

## Question

Do any of these JVM flags give a **consistent** gain in tick stability (fewer
late or missed show-clock ticks, fewer and shorter GC pauses) or CPU, over the
flags the app ships (`deps.edn` `:laser-show` `:jvm-opts`, baked into installers
by `build.clj` `release-java-options`)? "Consistent" means: the gain shows on
both machines, on most repetitions, and is bigger than the spread between
repetitions of the same arm.

## Arms (each a fresh JVM)

Every arm starts from the shipped flags: `-XX:+UseG1GC -XX:+UseCompactObjectHeaders -XX:CompileThresholdScaling=0.1`.

| Arm | Adds |
|---|---|
| `base` | nothing (as shipped: default heap, 1/4 of RAM max) |
| `fixed4g` | `-Xms4g -Xmx4g` |
| `pretouch` | `-Xms4g -Xmx4g -XX:+AlwaysPreTouch` |
| `tuned` | `-Xms4g -Xmx4g -XX:+AlwaysPreTouch -XX:InitiatingHeapOccupancyPercent=35 -XX:G1ReservePercent=15 -XX:+DisableExplicitGC` |
| `pause10` | `-XX:MaxGCPauseMillis=10` |

Plus, every arm: `-Xlog:gc*,safepoint:file=<out>/gc/<tag>.log:uptime,level,tags`.
No `-Xmx6g` or other flag beyond the table.

## Workloads

The live path of `laser-show.perf.stress-test/live-200-lasers-test`
(`test/laser_show/perf/stress_test.clj`): the real show clock at 60 Hz, one
streaming engine per laser, a loopback UDP sink, `rigs/stress-rig`, a
500-point rotating circle per laser.

- `n12`: 12 lasers (a real rig).
- `n200`: 200 lasers (the stress case).

Warm-up 15 s, measured 60 s, per run.

## Metrics per run (one EDN map per run, plus one summary line)

- show clock: ticks/s; tick duration p50/p99/p99.9/max; the gap between tick
  starts p50/p99/p99.9/max; **late ticks**: gaps > 20 ms and > 33.3 ms (a whole
  frame missed), counted.
- engines: send rate min/median; an engine's frame-and-send p95/max
  (`profiler/get-recent-stats`).
- GC, from the GC log and `GarbageCollectorMXBean`s: young/mixed/full pause
  counts, total pause ms, max pause ms, pauses > 5 ms and > 10 ms, inside the
  measured window only.
- process CPU in cores (and GC/JIT share as the stress test splits it); RSS at
  the end (`ps -o rss=`); heap committed.
- the `Machine:` line (`laser-show.test-support.machine/describe`) at start and
  end of the run, so each run says whether it was alone.

## Protocol

- **Alone on the machine.** Before every run, check
  `laser-show.test-support.machine/other-busy-jvms` (or the same `ps` check in
  the shell): no other java over 25 % CPU. If one is busy, wait (poll every
  2 min) and don't start; a run where one appears mid-way is discarded and
  redone. Don't kill or pause anyone else's process.
- 5 repetitions per (arm, workload), interleaved round-robin, the arm order
  shuffled per round with a fixed seed (42), so drift (thermal, background) hits
  every arm alike.
- Same harness on both machines, the one committed on this branch.

## Harness (built once, by the mac agent, committed on this branch)

- `plans/2026-12-20-jvm-heap-flags/bench/probe.clj` (**NEW**, scratch, a
  copy-and-extend of the live test's machinery; reads env `BENCH_N`,
  `BENCH_WARM_S`, `BENCH_MEASURE_S`, `BENCH_TAG`, `BENCH_OUT`; writes
  `<out>/raw/<tag>.edn`, prints one summary line; exits).
- `plans/2026-12-20-jvm-heap-flags/bench/run.sh` (**NEW**): arms table above,
  the platform alias as an argument (`mac-arm` / `linux`), runs the shuffled
  round-robin, one JVM per run, the busy-JVM gate before each.
- `plans/2026-12-20-jvm-heap-flags/bench/summarize.clj` (**NEW**): per
  (machine, workload, arm): median and min..max across reps of each metric,
  and the delta vs `base` with how many of the 5 reps beat base's median.
- Output under `.local/jvm-flags/<machine>/` (gitignored: add `.local/` to
  `.gitignore` on this branch if it isn't).
- Comments are fine in these scratch files only if kondo/comments-test don't
  scan `plans/`; keep it clean anyway.

## Reports

- `plans/2026-12-20-jvm-heap-flags/results-mac.md`, `results-linux.md`:
  machine (CPU, cores, RAM, OS, JDK), revisions, the gate log (any waits,
  discarded runs), the summary tables, and a plain verdict per flag.
- The parent merges them into `plans/2026-12-20-jvm-heap-flags/00-overview.md`.
