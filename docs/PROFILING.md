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

### JFR Profiling (timeline & spike detection)

Requires one-time setup: `clj -T:build compile-java`

```clojure
(require '[laser-show.profiling.jfr-profiler :as jfr])
(jfr/start-recording!)                  ; Record the last 5 minutes
(jfr/start-spike-detection! 5000)       ; Alert on frames >5ms
(jfr/spike-auto-dump! 10000)            ; Save the recording the moment a frame takes >10ms
(jfr/stop-spike-detection!)             ; Stop the alerts or the auto-save
(jfr/dump-recording! "my-recording.jfr") ; Save the recording now
```

`jfr/dump-recording!` saves the recording `jfr/start-recording!` began, under `./profiling-results/jfr/`. The `:jfr` alias's JVM-wide recording is a separate one: open it in JDK Mission Control, or save it with `jcmd <pid> JFR.dump name=continuous filename=<file>.jfr`.

Open `.jfr` files with [JDK Mission Control](https://jdk.java.net/jmc/).

## Typical Workflow

1. Use frame profiler to detect slow frames: `(fp/get-recent-stats 100)`
2. Use async-profiler to find hot code: `(prof/profile-for 30)`, then open the flamegraph
3. Or use JFR for timeline correlation with GC/JIT events

Before changing per-frame code, read the `clojure-practice` skill's "Code on the frame path" (`.agents/skills/clojure-practice/SKILL.md`): count bytes with the scorecard first, then time.

## Output Locations

- Flamegraphs: `./profiling-results/clj-async-profiler/results/`
- JFR recordings: `./profiling-results/jfr/`

## Further Reading

- [clj-async-profiler](https://github.com/clojure-goes-fast/clj-async-profiler)
- [Understanding Flamegraphs](http://www.brendangregg.com/flamegraphs.html)
- [JDK Mission Control](https://docs.oracle.com/javacomponents/jmc-5-5/jmc-user-guide/)
