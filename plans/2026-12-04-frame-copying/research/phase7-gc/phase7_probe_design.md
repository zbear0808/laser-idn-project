# Phase 7: the GC probe, a design (scratch, for plans/2026-12-04-frame-copying §4.3)

Question (Q6): does the collector change what reaches the lasers, and on time?
Answer it at the realistic load; the stress load stays a probe (Q3).

## Harness: the app's threads, headless, one JVM per configuration
- The show clock thread as the app runs it (`show-clock/start!`, 60 Hz `tick!`:
  routing, render, zone stage, global effects, publish).
- One streaming engine per laser (`multi-engine/create-engine-for-projector`,
  paced by `show-time/frame-signal`): compose, fit guard, projector effects,
  safety, sanitize, encode, fragment, send, over IDN to the fake DAC on
  127.0.0.1, so the UDP send is in the path: `idn-mock.receiver`, from the
  idn-mock-receiver library on `:dev` (the in-repo `idn.fake-dac` this said
  was deleted in `70b87435`).
- A preview consumer thread forcing `:preview` each tick (the FX thread's share).
- A hiccup thread (park 1 ms, record the overshoot; jHiccup / clojure-goes-fast
  jvm-hiccup-meter style) for JVM-wide stalls the app's timers miss.
- Test mode only: no UI, no scan, no MIDI/OSC/Link; nothing leaves loopback.

Two modes, never mixed in one run:
- plain: only the app's own counters (frame profiler render times,
  `record-idn-streaming!`, engine stats `:tick-to-send-us`, `:frames-skipped`)
  and the fake DAC's arrival times: latency and jitter.
- staged: copy_map's var wrappers, but writing nanoTime into preallocated
  per-thread long arrays (no allocation in the wrapper): per-stage µs.

## Loads
- realistic (target): `scenarios/realistic-state` (legacy rig, 3 cues, ~1,733
  points over 3 lasers), and a "busy show" (8-12 lasers, 6 cues with effects)
  for headroom.
- stress (probe only): `scenarios/stress-state`, 100 lasers x ~20k points.
- 20 s warm-up, 120 s measured (7,200 ticks; p99.9 from ~7 samples). The
  realistic tick allocates ~3.4 MB (ZGC, EA on), ~200 MB/s at 60 Hz, so
  every collector cycles several times a run.
- Stages only ever on fresh frames, as the app makes them: a frame built once
  and timed over and over measures its heap layout, not the collector (this
  probe: walks 2.3-2.7x faster once a GC has compacted it, under every GC).
- Pace the ticks at 60 Hz: the scratch matrix ran them back to back, 15-20x
  the app's allocation rate, so its GC counts and ZGC's heap growth are high.
- Record thread CPU against user time: under ZGC with a growing heap the
  difference (kernel time) was most of its extra cost.

## Configurations (fresh JVM each, the :laser-show alias's other flags)
| name | flags |
|---|---|
| zgc-as-shipped | -XX:+UseZGC -XX:NewRatio=1 -XX:CompileThresholdScaling=0.1 |
| zgc-fixed | + -Xms2g -Xmx2g (scratch matrix: removes ZGC's kernel time, ~0.2 ms a realistic tick) |
| zgc-fixed-pretouch | + -XX:+AlwaysPreTouch (Minecraft 26.1's launcher; Oracle's ZGC guide) |
| zgc-coh | + -XX:+UseCompactObjectHeaders (JEP 519: −19% bytes a tick, +3-10% time here) |
| g1 | -XX:+UseG1GC (MaxGCPauseMillis=200) |
| g1-5ms | -XX:+UseG1GC -XX:MaxGCPauseMillis=5, no NewRatio |
| g1-coh, serial-coh | + -XX:+UseCompactObjectHeaders |
| parallel | -XX:+UseParallelGC |
| serial | -XX:+UseSerialGC |
| shenandoah-gen | -XX:+UseShenandoahGC -XX:ShenandoahGCMode=generational (JEP 521) |
Second axis on the leaders: CompileThresholdScaling 0.1 vs 1.0 (warm-up and
steady p99); heap default vs -Xms=-Xmx 1g/2g.

## Record, per run
- per stage (staged mode): median, p99 µs, per thread.
- render µs p50/p99/p99.9/max; ticks over 16.7 ms.
- per laser: tick-to-send p50/p99/max; interval at the fake DAC (p99
  deviation from 16.67 ms, longest gap); frames skipped.
- -Xlog:gc*,safepoint:file=...:uptime,level,tags: pauses (count, p50, p99,
  max), cycles, ZGC allocation stalls, time to safepoint.
- allocation rate (ThreadMXBean per thread, and the GC log), process CPU vs
  the Java threads' CPU (the difference is GC + JIT), RSS, heap committed.
- hiccup p99.9 and max.
- or all of the GC, safepoint, allocation and CPU rows from one JFR recording
  (the :jfr alias's settings=profile), with jdk.ZAllocationStall and
  jdk.GCPhasePause thresholds at 0 ms (the default 10 ms hides most stalls).

## Running it fairly on the shared M1
- Hold fc-timing.lock (10 min at most a hold); record uptime, java processes
  and swap before and after; don't start above a 1-minute load of ~4.
- Interleave configurations in rotated order, >= 3 rounds (5 better); report
  the median of the rounds' medians with min-max; label machine, load, JVM.
- Same warm-up, length and heap per comparison; flag wall/CPU > 1.1 per
  thread (descheduled, or on an E-core: macOS can't pin threads).
