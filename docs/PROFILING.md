# Profiling Guide

This project provides REPL commands for profiling. They need the `:dev` alias: it puts clj-async-profiler on the classpath (the app's jar ships without it) and carries the profiler's JVM flags. Start a REPL with it and your platform alias (`win`, `mac`, `mac-arm` or `linux`):

```bash
clj -M:<platform>:dev:laser-show:repl   # an nREPL for your editor, with the app's GC settings (pick these aliases in Calva's jack-in)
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
(fp/recent-stats (System/nanoTime))   ; the last second: the ticks' render, and each output driver's total a frame; nil before the first tick
(fp/send-samples)                     ; each projector's last 1000 sends, raw
(fp/tick-samples)                     ; the last 1000 ticks, raw
```

The status bar shows the same numbers for every user, every 250 ms: **Render** (the show clock's tick, from its start to when it stamps the snapshot it publishes; the stats themselves are worked out on a thread of their own, `frame-stats`) and **Latency**, one total a frame for each output driver (IDN, LSPS, FB3, FB4, an add-on's). A send's total is the render of the tick it drew, plus the projector's **frame** on its streaming thread (compose, calibration, the safety zone), plus the **send**: the sanitizer and the driver's `:send-frame!`, which ends when the OS has the datagram or the TCP bytes, or when a USB bulk transfer has completed. The tooltip gives each part, how long the tick waited before its engine took it (not in the total), and a buffered driver's device queue (the pull step's `:lead-us`), which is most of the light's delay on FB3, FB4 and ILW. Neither the cable nor the DAC's own buffering is counted.

### JFR Profiling (timeline)

While a recording runs, the app writes its own events beside the JVM's (garbage collection, threads, CPU), under Laser Show (`laser-show.profiling.jfr-profiler`). There is nothing to set up, and with no recording they cost a flag check.

| Event | One a | What it has |
|---|---|---|
| `laser_show.Tick` | show clock tick | when it began and when it published |
| `laser_show.Render` | tick that draws cues | the render's time, the points and the show's effects |
| `laser_show.Send` | send to a projector, any driver | the tick it drew, the projector's frame, the send, a buffered driver's queue |
| `laser_show.IdnPacket` | IDN packet | its ports and sequence number, the encoding and the socket call |

Times are `System/nanoTime`. An event's `emittedNs` is that clock as the event was made, so its distance from the event's `startTime` puts the JVM's events on the same clock. idn-mock-receiver's simulator records what happens to each packet after that, and its end-to-end harness (its docs/performance.md) runs both and reports where a frame's time went.

Start the app with the `:jfr` alias for a JVM-wide recording, or start one with `jcmd <pid> JFR.start`. Save it with `jcmd <pid> JFR.dump name=continuous filename=<file>.jfr`.

Open `.jfr` files with [JDK Mission Control](https://jdk.java.net/jmc/).

## Typical Workflow

1. Use the frame profiler to find slow frames: `(fp/recent-stats (System/nanoTime))`
2. Use async-profiler to find hot code: `(prof/profile-for 30)`, then open the flamegraph
3. Or use JFR for timeline correlation with GC/JIT events

Before changing per-frame code, read the `clojure-practice` skill's "Code on the frame path" (`.agents/skills/clojure-practice/SKILL.md`): count bytes with the scorecard first, then time.

## JVM Flags

The shipped flags (`deps.edn` `:laser-show`, which `build.clj` bakes into the installers) are `-XX:+UseZGC -XX:CompileThresholdScaling=0.1`, with the default heap. Compact object headers are JDK 27's default, so no flag asks for them; the Intel Mac installer bundles JDK 25 and runs without them. They were chosen on master `9deaf82d`, after packed frames, by an A/B run alone on an M1 Mac mini and on a Linux i7-7700HQ (4C/8T). It had two workloads:
- the live IDN path at 12 and 200 lasers;
- the Pangolin add-on's FB4 pull probe at 16-128 outputs.

| Finding | Evidence |
|---|---|
| G1's young pauses set the lead a buffered driver needs: 14-23 ms on Linux at every rig size, up to 17.6 ms even at 12 lasers. ZGC's longest safepoint is 1-3 ms | Pull probe, 30 ms lead: the queue ran dry 3-82 times a minute at N=96 and 307-869 at N=128 with G1, against 0 and 2-50 with ZGC |
| With ZGC, the lead the Linux i7 needs is 15 ms up to 64 outputs and 20-30 ms at 96. G1 needs 20 ms at 64 and more than 30 ms at 96 | Lead sweep of 10, 15, 20 and 30 ms |
| ZGC misses no more frames than G1 at 200 lasers: none on either | Live IDN, 200 lasers, Linux: ticks over 20 ms late were 3 a minute with ZGC and 7 with G1 |
| ZGC costs about 20 % of the tick on the M1 (2.9 against 2.45 ms at 200 lasers) and none on Linux. It costs 2-3.3 GB more RSS | Live IDN and the stage probe |
| No ZGC knob beats the default beyond run-to-run noise: `SoftMaxHeapSize`, a fixed pre-touched heap, `ConcGCThreads`, `ZAllocationSpikeTolerance`, `-ZUncommit`, transparent huge pages | Two reps each at N=96 and N=128, 20 ms lead |
| Two settings are worse. `SoftMaxHeapSize=1g` adds 56-362 ms safepoints at rig start. A 2 GB hard cap brings allocation stalls of up to 112 ms | Pull probe from rig start |
| On G1, `MaxGCPauseMillis` and a fixed heap are worse than the defaults | An earlier A/B, `plans/2026-12-20-jvm-heap-flags/00-overview.md@caaa4bb8` |

Under every collector, the first seconds after a rig starts are broken by warm-up (class loading, the JIT, opening sessions): ticks take 1-2 s and about 6 s of ticks are lost in the first minute. A heap flag doesn't fix that. Past about 4 busy cores on the i7 (N=128), the tail is CPU and OS scheduling, not the collector.

The reports are `plans/2026-12-21-gc-rerun/`:
- `results.md` (the A/B);
- `zgc-tuning.md` (the lead sweep, the knobs and rig start);
- `stall-research.md` (where the rest of the worst case comes from).

The harness is `plans/2026-12-21-gc-rerun/bench/run.sh@4078e2ed`, with the probe and summarizer beside it. Check that commit out in a worktree, merge the code to measure, and run it from the repo root with your platform alias. It starts one fresh JVM per run and waits for a quiet machine. To time a flag in a REPL, include `:laser-show` in its aliases, as above, so it runs the shipped GC flags, and add yours with `-J`.

## Output Locations

- Flamegraphs: `./profiling-results/clj-async-profiler/results/`

## Further Reading

- [clj-async-profiler](https://github.com/clojure-goes-fast/clj-async-profiler)
- [Understanding Flamegraphs](http://www.brendangregg.com/flamegraphs.html)
- [JDK Mission Control](https://docs.oracle.com/javacomponents/jmc-5-5/jmc-user-guide/)
