# Profiling Guide

This project provides REPL commands for profiling. Start a REPL with the `:dev` alias, which carries the profiler's JVM flags, and your platform alias (`win`, `mac`, `mac-arm` or `linux`):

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

Don't use the `user` wrappers for these yet. `(profile-cpu 30)` profiles nothing and throws "Profiler is not active" when the time is up; `(profile-alloc 30)` and `(profile-section! …)` call functions that don't exist (review 04 finding 24, `plans/2026-11-07-improvement-review/04-output-pipeline.md`); `(view-flamegraph)` and `(profiler-status)` look for flamegraphs in the wrong folder.

### Frame Profiler (always on)

```clojure
(require '[laser-show.profiling.frame-profiler :as fp])
(fp/get-recent-stats 100)   ; Last 100 frames: average, min, max and p95 render times, and the IDN send times; nil before the first frame
```

### JFR Profiling (timeline & spike detection)

Requires one-time setup: `clj -T:build compile-java`

```clojure
(jfr-start)                     ; Start recording
(jfr-spikes 5000)               ; Alert on frames >5ms
(jfr-auto-dump 10000)           ; Auto-save on frames >10ms
(jfr-dump)                      ; Save recording
(jfr-stop)                      ; Stop recording

(jfr-status)                    ; Recording status
(jfr-recordings)                ; List saved recordings
```

`(jfr-dump)` saves the recording `(jfr-start)` began. The `:jfr` alias's JVM-wide recording is a separate one: open it in JDK Mission Control, or save it with `jcmd <pid> JFR.dump name=continuous filename=<file>.jfr`.

Open `.jfr` files with [JDK Mission Control](https://jdk.java.net/jmc/).

## Typical Workflow

1. Use frame profiler to detect slow frames: `(fp/get-recent-stats 100)`
2. Use async-profiler to find hot code: `(prof/profile-for 30)`, then open the flamegraph
3. Or use JFR for timeline correlation with GC/JIT events

## Output Locations

- Flamegraphs: `./profiling-results/clj-async-profiler/results/`
- JFR recordings: `./profiling-results/jfr/`

## Further Reading

- [clj-async-profiler](https://github.com/clojure-goes-fast/clj-async-profiler)
- [Understanding Flamegraphs](http://www.brendangregg.com/flamegraphs.html)
- [JDK Mission Control](https://docs.oracle.com/javacomponents/jmc-5-5/jmc-user-guide/)
