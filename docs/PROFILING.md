# Profiling Guide

This project provides REPL commands for profiling. They need the `:dev` alias: it puts clj-async-profiler on the classpath (the app's jar ships without it) and carries the profiler's JVM flags. Start a REPL with it and your platform alias (`win`, `mac`, `mac-arm` or `linux`):

```bash
clj -M:<platform>:dev:laser-show:repl   # an nREPL for your editor, with the app's GC settings (Calva's jack-in uses these aliases)
clj -M:<platform>:dev                   # a REPL in the terminal
```

## Quick Start

```clojure
(start)                                   ; Start the application
(require '[clj-async-profiler.core :as prof])
(prof/profile-for 30)                     ; Profile CPU for 30 seconds; returns the flamegraph's path
```

Open the returned HTML file in a browser.

## Available Commands

### CPU & Allocation Profiling (clj-async-profiler)

```clojure
(require '[clj-async-profiler.core :as prof])
(prof/profile-for 30)                     ; CPU profile for N seconds
(prof/profile-for 30 {:event :alloc})     ; Allocation profile for N seconds
(prof/profile (your-code-here))           ; Profile one piece of code while it runs
(prof/serve-ui 8080)                      ; Browse and compare profiles at http://localhost:8080
```

Call clj-async-profiler directly. `user` wraps only its web UI: `(profiler-ui 8080)` is `(prof/serve-ui 8080)`.

### Frame Profiler (always on)

```clojure
(require '[laser-show.profiling.frame-profiler :as fp])
(fp/get-recent-stats 100)   ; Last 100 frames: average, min, max and p95 render times, and the IDN send times; nil before the first frame
```

### JFR Profiling (timeline)

Requires one-time setup: `clj -T:build compile-java`. The show clock then emits a `laser_show.FrameGeneration` event for each tick (`laser-show.profiling.jfr-profiler/emit-frame-event!`).

Start the app with the `:jfr` alias for a JVM-wide recording, or start one with `jcmd <pid> JFR.start`. Save it with `jcmd <pid> JFR.dump name=continuous filename=<file>.jfr`.

Open `.jfr` files with [JDK Mission Control](https://jdk.java.net/jmc/).

## Typical Workflow

1. Use frame profiler to detect slow frames: `(fp/get-recent-stats 100)`
2. Use async-profiler to find hot code: `(prof/profile-for 30)`, then open the flamegraph
3. Or use JFR for timeline correlation with GC/JIT events

Before changing per-frame code, read the `clojure-practice` skill's "Code on the frame path" (`.agents/skills/clojure-practice/SKILL.md`): count bytes with the scorecard first, then time.

## JVM Flags

The shipped flags (`deps.edn` `:laser-show`, which `build.clj` bakes into the installers) are `-XX:+UseG1GC -XX:+UseCompactObjectHeaders -XX:CompileThresholdScaling=0.1`, with the default heap and pause goal. A measured A/B (2026-12-20, at `f67d202d`, before packed frames) found no flag that beats them on both an M1 Mac and a Linux i7. It used the live path of `laser-show.perf.stress-test` at 12 and 200 lasers, 5 reps an arm, each run alone on its machine:

| Flag | Result |
|---|---|
| `-Xms4g -Xmx4g`, `+AlwaysPreTouch` | Worse. About 89 % fewer young GCs, but each pause is 30–125 ms, over one 16.7 ms frame, so frames are missed. |
| `InitiatingHeapOccupancyPercent`, `G1ReservePercent`, `DisableExplicitGC` | Inert: no mixed GC, full GC or `System.gc()` happened for them to act on. |
| `MaxGCPauseMillis=10` to `50` | Not consistent. At 10 ms, 200 lasers swings between a 1 GB eden and back-to-back marking, depending on whether an early Remark shrinks the heap. |
| `MaxGCPauseMillis` ≤ 5 | Worse at 200 lasers. |

A young pause can't drop below the time to copy what is alive at that moment: the frames in flight (14–18 MB at 200 lasers, 4–8 ms; 1–3 MB at 12 lasers, 1–2 ms). Thread-stack scanning and safepoint sync are under 1 ms. Below that floor G1 pins young at its minimum, collects three times as often, promotes after one GC, fills the old gen, and starts marking whose Remark ignores the goal (23–35 ms). Cutting the bytes alive per tick lowers every pause; flags don't.

To rerun it, after a change to what a tick allocates: the reports are `plans/2026-12-20-jvm-heap-flags/00-overview.md@caaa4bb8` and the four `results-*.md` beside it. The harness is `plans/2026-12-20-jvm-heap-flags/bench/run.sh@caaa4bb8`: check that commit out in a worktree, merge the code to measure, and run it from the repo root with your platform alias (one fresh JVM per run, a quiet-machine gate). To time a flag in a REPL, include `:laser-show` in its aliases, as above, so it runs the shipped GC flags, and add yours with `-J`.

## Output Locations

- Flamegraphs: `./profiling-results/clj-async-profiler/results/`

## Further Reading

- [clj-async-profiler](https://github.com/clojure-goes-fast/clj-async-profiler)
- [Understanding Flamegraphs](http://www.brendangregg.com/flamegraphs.html)
- [JDK Mission Control](https://docs.oracle.com/javacomponents/jmc-5-5/jmc-user-guide/)
