# Profiling

clj-async-profiler needs the `:dev` alias (the app's jar ships without it); the frame profiler and the JFR events are always there. Add `:laser-show` for the app's own GC flags:

```bash
clj -M:<platform>:dev:laser-show:repl
```

Find slow frames with the frame profiler, then hot code with a flamegraph, or line frames up with GC and the JIT in a JFR recording. Before you change per-frame code, read "Code on the frame path" in the `clojure-practice` skill (`.agents/skills/clojure-practice/SKILL.md`): count bytes with the scorecard first, then time.

## CPU and allocation: clj-async-profiler

```clojure
(require '[clj-async-profiler.core :as prof])
(prof/profile-for 30)                     ; CPU, for 30 s; returns the flamegraph's path
(prof/profile-for 30 {:event :alloc})     ; allocation
(prof/profile (your-code-here))           ; one piece of code while it runs
(prof/serve-ui 8080)                      ; browse and compare them at http://localhost:8080
```

The flamegraphs, HTML files, are in `profiling-results/clj-async-profiler/results/`.

## The frame profiler (always on)

```clojure
(require '[laser-show.profiling.frame-profiler :as fp])
(fp/recent-stats (System/nanoTime))   ; the last second; nil before the first tick
(fp/send-samples)                     ; each projector's last 1000 sends, raw
(fp/tick-samples)                     ; the last 1000 ticks, raw
```

The status bar shows the same numbers to every user, every 250 ms:

- **Render:** the show clock's tick, from its start to when it stamps the snapshot it publishes. The stats are worked out on a thread of their own, `frame-stats`.
- **Latency:** one total a frame for each output driver: the render of the tick it drew, plus the projector's **frame** on its streaming thread (compose, calibration, the safety zone), plus the **send** (the sanitizer and `:send-frame!`, which ends when the OS has the datagram or the TCP bytes, or a USB bulk transfer has completed).

The tooltip gives each part, and two that aren't in the total: how long the tick waited before its engine took it, and a buffered driver's device queue (`:lead-us`), which is most of the light's delay on FB3, FB4 and ILW. Neither the cable nor the DAC's own buffering is counted.

## JFR: the timeline

Start the app with the `:jfr` alias, which keeps the last five minutes, or start a recording with `jcmd <pid> JFR.start name=continuous`. Save it with `jcmd <pid> JFR.dump name=continuous filename=<file>.jfr` and open it in [JDK Mission Control](https://jdk.java.net/jmc/).

Beside the JVM's events are the app's own, under Laser Show (`laser-show.profiling.jfr-profiler`). With no recording they cost a flag check.

| Event | One a | What it has |
|---|---|---|
| `laser_show.Tick` | show clock tick | when it began and when it published |
| `laser_show.Render` | tick that draws cues | the render's time, the points and the show's effects |
| `laser_show.Send` | send to a projector, any driver | the tick it drew, the projector's frame, the send, a buffered driver's queue |
| `laser_show.IdnPacket` | IDN packet | its ports and sequence number, the encoding and the socket call |

Times are `System/nanoTime`. An event's `emittedNs` is that clock as the event was made, so its distance from the event's `startTime` puts the JVM's events on the same clock. idn-mock-receiver's simulator records what happens to each packet after that, and its end-to-end harness (its docs/performance.md) runs both and reports where a frame's time went.

## JVM flags

The shipped flags (`deps.edn` `:laser-show`, which `build.clj` bakes into the installers) are `-XX:+UseZGC -XX:CompileThresholdScaling=0.1`, with the default heap. Compact object headers are JDK 27's default, so no flag asks for them; the Intel Mac installer bundles JDK 25 and runs without them. They were chosen at `9deaf82d` by an A/B run alone on an M1 Mac mini and on a Linux i7-7700HQ (4C/8T), over the live IDN path at 12 and 200 lasers and the Pangolin add-on's FB4 pull probe at 16-128 outputs.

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

The reports are in `plans/2026-12-21-gc-rerun/`: `results.md` (the A/B), `zgc-tuning.md` (the lead sweep, the knobs and rig start) and `stall-research.md` (where the rest of the worst case comes from).

To measure again, check out `plans/2026-12-21-gc-rerun/bench/run.sh@4078e2ed` in a worktree, merge the code to measure, and run it from the repo root with your platform alias: one fresh JVM per run, on a quiet machine. To time a flag in a REPL, start it with `:laser-show`, so it has the shipped GC flags, and add yours with `-J`.
