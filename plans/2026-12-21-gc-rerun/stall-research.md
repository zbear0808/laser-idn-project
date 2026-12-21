# Worst-case stalls on the buffered path: where they come from, and what could cut them

**Status:** Research, read-only (2026-12-21). Nothing was changed or committed. **Code:** host master `e177082f`, which differs from `9deaf82d`, the build the benchmarks ran, only by boxed-math fixes on the send path. Add-on `3f21e2c`. Line numbers are at those commits.

**Data:**
- Linux (`pop-os`, i7-7700HQ 4C/8T, kernel 7.0.11, JDK 25.0.5.1): GC and safepoint logs and the pull probe's EDN in `~/bench/ab-wc/{before,after}-r{1,2}/pull/`, `~/bench/ab-samples/`, `~/bench/zgc-tune/` (6 runs finished by 14:00) and `~/bench/gc-rerun/.local/jvm-flags/linux/gc/`. I only read them, with grep and awk over ssh.
- Mac: I ran no probe. The Mac was busy, with load 20 and two JVMs over 20% CPU.

**Terms:**
- **Consumed:** lead − what the device FIFO still holds when a write ends. Its floor is about 2.8 ms.
- **Measured window:** the probe's `:window-uptime-ms`, about 38–98 s of JVM uptime. The rig starts at about 25 s.

## Short answers

1. **Can the worst case come down further? Yes.** With ZGC below the CPU knee, the worst consumed is now 6–14 ms (N=16–96). GC is no longer most of it: ZGC's longest safepoint in the window is 0.7–1.6 ms.
   - What is left is the send call itself (2.8–9.4 ms max) plus being woken late (3–6 ms max). That is OS scheduling of about 2 threads per projector.
   - Under G1, each young pause (14–23 ms) is the whole worst case.
   - The next cuts, in order:
     - ZGC;
     - a fixed, pre-touched heap (from start-up);
     - fewer threads, run in deadline order (the tail near the knee).
2. **Can longer stalls be prevented? Mostly, yes.** Two different things cause the 25–260 ms stalls.
   - **The first ~6 s after the rig starts.** Every ZGC allocation or relocation stall in all 28 ZGC pull logs (`ab-wc` 16, `ab-samples` 12) falls at 25–28 s. So does every `ab-wc` safepoint over 5 ms (25–31 s). That is while the heap is still being committed and C2 is still compiling, and before the measured window. In a real show that is the moment the lasers go live. A fixed, pre-touched heap and a dark pre-roll address it.
   - **Running out of CPU (N ≥ 96 on the i7).** There, nothing about memory helps. What helps is less work per frame, fewer threads, and a warning at the knee.
3. **Can we stop only the part of the process that isn't producing? The JVM already does that with ZGC.**
   - Its stop-the-world work is about 0.1 ms. It scans thread stacks per thread, and an allocation stall stops only the thread that allocates.
   - For FB4, the part that must never stop already lives outside the JVM: the device's FIFO and the kernel's TCP send buffer keep draining through any JVM pause. A native or out-of-process sender with an off-heap ring would be one more buffer of the same kind, and its depth costs latency exactly as a larger lead does.
   - The only new thing such a sender could do is repeat the last frame while the JVM is stalled. That is a safety-stage change (fail dark, E-STOP), and it needs the owner's yes.

## Options, ranked by expected cut in worst-case consumed per unit of work

| # | Option | Expected effect on worst consumed | Cost | Size | Risk | How to verify |
|---|---|---|---|---|---|---|
| 1 | **ZGC as the release collector** (`-XX:+UseZGC`) | Measured, median of the max: N=16 23→6.5 ms, N=64 20→10, N=96 38→14, N=128 70→42 | +2–3 GB RSS (+0.7 GB with `SoftMaxHeapSize=1g`); 20–40% slower frame stage on the M1 | S: one flag in `deps.edn :laser-show` | Allocation stalls when the CPU is short (see 2 and 4) | Done: results.md workload 2. Still open: `zgcsoft` in the pull probe at N ≥ 96 |
| 2 | **Fixed, pre-touched heap**: `-Xms` = `-Xmx` (size it, e.g. 4g), `-XX:+AlwaysPreTouch`, and perhaps `-XX:ZAllocationSpikeTolerance=3..5` | Removes the start-up stalls: 10–262 ms alloc stalls and 22–215 ms time-to-safepoint at 25–31 s. Also removes uncommit and recommit in long shows (ZGC uncommits after 300 s, `ZUncommitDelay`). Unverified: none of the logs started from rig start in the window | RSS is the whole heap from launch; launch is ~1–2 s slower (touching 4 GB, unverified) | S: flags | Low | Run the pull probe with its window starting at rig start (warm-up 0) and count stalls and gaps in the first 10 s, with and without the flags; `-Xlog:gc*` "Capacity" lines should stay flat |
| 3 | **Dark pre-roll before light**: run every projector's real render and send path, forced dark, for ~10 s after streaming starts (or have the operator start streaming before doors) | Same start-up transient as 2, plus C2 compiles. Complements 2 | A few seconds before light; the UI state for "warming" | S–M | Must keep the dark latch and safety stage authoritative: dark by forcing the frame dark ahead of the safety stage, never after it | Same as 2: gaps in the first 10 s of light |
| 4 | **Lead sized to the measured tail** (FB4's FIFO allows ~120 ms: 4096 points at 30 kpps, less the 409-point margin) | Consumed hardly depends on the lead (01-audit §3), so a lead above the worst consumed removes gaps. With ZGC: 15–20 ms for N ≤ 64, 40–60 ms for N ≈ 96–128 on the i7 | Latency from show time to light equals the lead | S: a rig setting; M to make it automatic from the driver's headroom minimum (01-audit owner Q2) | Live input feels lag above ~50 ms; timecode-driven shows can be rendered ahead by the lead to cancel it (unverified design) | 10-minute runs with 0 gaps |
| 5 | **Fewer threads, in deadline order**: one pool of K ≈ physical cores for all buffered outputs, running whichever queue runs dry first; one selector thread for all FB4 sessions' replies and keepalives in place of one io thread each | Near the knee, the tail is the OS sharing CPU fairly across ~400 threads: the send call's max is 25–43 ms at N=128 while every safepoint is under 5 ms. Deadline order finishes the most urgent first. Also cuts "Leaving safepoint" (over 1 ms in 98–126 safepoints a minute under G1 at N=128, against 1–8 at N=16) and 128 × 100 idle wakeups a second from `receive!`'s 10 ms polls. Expected to move the knee; size unverified | The engine-per-thread lifecycle (C-3, C-4, C-8, C-13 in `docs/OUTPUT_DRIVERS.md`), the `verify-output-lifecycle` TLA+ model and `output-runtime-walk-test` all assume a thread per engine | L in the host; M in the add-on (shared selector) | Lifecycle races; one slow driver call delays others in the pool (needs a per-call deadline) | Pull probe N=96/128: send-duration max and consumed p99.99; JFR thread-park and context-switch rates |
| 5a | **Cheaper first step**: check whether the pull loops are phase-locked, then stagger them, and force `:pictures` on the show-clock thread | Unverified. The loops start together, have the same period, and the first to reach each new snapshot computes the shared compose while the others park on the `delay`'s lock (`show_clock.clj:243`, `frame_service.clj:572-579`, `multi_engine.clj:238`). If so, they wake in herds | Compose moves onto the serial tick (0.2–0.7 ms at N=128–256, from 00-overview) | S | Low | Record each send's start; a histogram of start mod 16.7 ms across loops shows whether they cluster; JFR `jdk.ThreadPark` on `clojure.lang.Delay` |
| 6 | **Thread priority** for the show clock and the senders | Unverified. On Windows and macOS, Java priorities map to OS priorities. On Linux they are ignored unless `-XX:ThreadPriorityPolicy=1` and root (HotSpot docs; not checked here; the box has `ulimit -r 0`) | None | S | Starving the UI or the GC threads | Canary and consumed at N=96 on macOS and Windows |
| 7 | **Less allocation**: the show clock now allocates 57–66 KB per projector per tick (~60% of the total); the pull loop 24–32 KB per send (after the samples change) | For ZGC: fewer cycles, less GC CPU, further from allocation stalls, and a later knee. For G1: fewer pauses, not shorter ones (a pause scales with what survives and with the thread stacks, not with garbage) | Engineering time | M–L | Low | Allocation scorecard; pull probe N=96/128 |
| 8 | **Native or out-of-process sender** (an FFM downcall that never returns, reading an off-heap `MemorySegment` ring; or a sidecar, e.g. an LSPS bridge, §3) | For FB4: nothing beyond option 4 (see Q3 evidence). New capability only: repeat the last frame through a JVM stall | Reimplementing FB4 TCP and DES and its replies natively or in the bridge; native sockets on 3 OSes; a second process to supervise | XL | **Safety stage:** a repeat that outlives E-STOP, the dark latch or a crash breaks "a failure goes dark". It needs a hard bound (e.g. ≤ one lead, then dark) and the owner's yes, TLA+ and multi-lens review (AGENTS.md § Safety Stage) | Only after 1–5; a kill-the-JVM test must show dark within the bound |

### Options that won't help (with evidence)

| Option | Why not |
|---|---|
| `-XX:+UseCountedLoopSafepoints` / loop strip mining | Already on by default: `UseCountedLoopSafepoints=true`, `LoopStripMiningIter=1000` (`PrintFlagsFinal`, JDK 25, Mac). Time-to-safepoint in every measured window is ≤ 1.2 ms (32 logs) |
| Epsilon GC | The pull probe allocates 100–770 MB/s (N=16–128). A 2-hour show is 0.7–5.5 TB. It needs a zero-allocation steady state, which persistent Clojure maps per tick don't give |
| `MaxGCPauseMillis=10`; `ConcGCThreads=1` | Measured worse than their parents (results.md) |
| Lower `SoftMaxHeapSize` on a big rig | More cycles: at N=64, `zgcsoft` ran 35 collections in the window against `zgc`'s 8 (`zgc-tune`, leads 10, 15 and 20). That is fine at N=64 (consumed max 10.6–13.2 ms against 13.4–18.9, one run each), but it is more GC CPU near the knee. Untested at N ≥ 96 |
| More `ConcGCThreads` at the knee | The CPU is already saturated; the concurrent threads only take time from the senders |
| Off-heap frames for G1 | Would cut G1's survivor copying (the live snapshot's `double[]`s), but every frame kernel reads `double[]` with `aget`, and lifetimes across threads would need an `Arena` per snapshot. ZGC removes the pause without this |
| CPU pinning (`taskset`, `isolcpus`) | Linux and the operator only. It isolates the JVM from other processes, not its 400 threads from each other |

## Evidence

### E1. What the worst consumed is made of, in the measured window (Linux, FB4, 30 ms lead, `ab-wc/after-r1` / `after-r2`)

| N | GC | consumed max ms | send-call max ms | canary wake-late max ms | longest safepoint ms | safepoints > 5 ms in 60 s |
|---:|---|---:|---:|---:|---:|---:|
| 16 | ZGC | 8.4 / 5.7 | 5.5 / 2.8 | 4.1 / 3.2 | 0.7 / 0.7 | 0 / 0 |
| 64 | ZGC | 8.6 / 8.7 | 6.3 / 3.8 | 3.2 / 3.5 | 0.9 / 1.0 | 0 / 0 |
| 96 | ZGC | 11.8 / 13.8 | 9.4 / 8.8 | 4.5 / 6.0 | 1.1 / 1.6 | 0 / 0 |
| 128 | ZGC | 35.6 / 58.1 | 29.9 / 42.2 | 13.3 / 8.6 | 2.6 / 4.9 | 0 / 0 |
| 16 | G1 | 25.3 / 27.9 | 10.9 / 16.6 | 20.1 / 22.3 | 19.6 / 23.4 | 20 / 45 |
| 64 | G1 | 34.5 / 16.5 | 30.0 / 14.2 | 13.2 / 11.6 | 15.0 / 13.6 | 97 / 87 |
| 128 | G1 | 66.8 / 72.8 | 52.7 / 41.0 | 18.5 / 21.4 | 19.7 / 22.1 | 101 / 98 |

- The canary is a thread that parks 1 ms at a time and records how late it wakes.
- "Send call" is the driver's `send-frame!`: read samples, encode, DES, the TCP write and the lock (`tcp.clj:223-253`). In the probe, the whole of it counts as consumed (`pull_probe.clj:136-148`).
- The loopback peer is a JVM thread (`pull_probe.clj:59-95`). Its socket buffer is far from full (≤ 900 points × 8 B per write), so a long send call is the thread being descheduled, not the socket.
- With ZGC up to N=96, consumed ≈ 2.8 ms floor + a late wake (≤ 6 ms) + a slow send call (≤ 9 ms). GC is ≤ 1.6 ms of it.
- At N=128 the box is out of CPU: 4.1–4.5 process cores on 4C/8T, and the show-clock tick p50 is 12.6–13.4 ms. The send call alone reaches 30–42 ms.
- With G1, each young pause (≤ 23 ms) sits on top of the same scheduling.
- G1's 44 and 81 ms pauses in `after-r1` n128 come at 98.25 and 98.58 s, at and after the window's end (98.38 s), when the run stops. Inside the window, G1's longest pause is 19.7–23.4 ms at every N.

### E2. Safepoints in the measured windows (all 32 `ab-wc` pull logs)

- **Reaching safepoint** (time to safepoint): at most 1.17 ms in every log, so no long loop without a poll matters now. In the code:
  - the frame kernels and the sanitizer are counted loops over one frame's points (`frame_rules.clj:15-57`; `stream.clj:285-305`, the IDN writer), which C2 strip-mines every 1000 iterations;
  - their `System.arraycopy` calls copy at most one frame, ~20–60 KB.
- **Non-GC safepoints:** only `CleanClassLoaderDataMetaspaces`, about once a minute, 0.7–1.6 ms. Deoptimization runs by handshake in JDK 25, so the safepoint log doesn't show it. It is unmeasured here, and a candidate for unexplained outliers (E5).
- **Leaving safepoint** (waking every thread after the pause): its max is 1.4–4.6 ms at N=128 under both collectors. It goes over 1 ms in 98–126 of ~100–134 safepoints a minute under G1 at N=128, against 1–8 a minute at N=16. It scales with the thread count: 65, 209, 305 and 401 threads at N=16, 64, 96 and 128 in the probe, which is about 3 per projector (pull loop, `fb4-io-tcp`, the probe's peer; 2 in production).

### E3. ZGC's allocation and relocation stalls happen at rig start, not in the window

| Log | Stalls | Longest | When (uptime) | Window |
|---|---|---:|---|---|
| `ab-wc/before-r1` n128 | 220 alloc, 345 reloc | 77.6 ms | 25 s | 38–98 s |
| `ab-wc/before-r2` n128 | 36 alloc | 178 ms | 26–27 s | ~38–98 s |
| `ab-wc/after-r2` n128 | 64 alloc, 55 reloc | 114 ms | 27 s | 40–100 s |
| `ab-wc/before-r{1,2}` n96 | 99, 97 alloc | 125, 117 ms | 26 s | ~38–98 s |
| `ab-samples/*` n96 (older add-on) | 19–110 alloc | 12–262 ms | 26–28 s | ~38–98 s |
| `ab-samples/before-r2` n64 | 65 alloc | 48 ms | 26 s | ~38–98 s |
| the other 11 `ab-wc` and 7 `ab-samples` ZGC pull logs, the 18 `gc-rerun` workload-1 ZGC logs, `zgc-tune` | 0 | | | |

The stalling threads are `output-streaming-pNN` (the pull loops), `show-clock`, and at N=128 also `fb4-io-tcp-*` and a C2 compiler thread.

The biggest safepoints in the ZGC logs fall in the same seconds:
- the longest are 216 ms (`ab-samples` n96, 215.7 ms of it reaching the safepoint), 88, 73, 62 and 57 ms, all at 25–31 s;
- time to safepoint 22–215 ms, with threads runnable but not scheduled while C2 and 128 new loops compete for CPU;
- "Leaving safepoint" up to 41 ms.

So "dozens of stalls a minute" is the first ~6 s after the rig starts. In the measured minute of the `ab-wc` runs there are none, and no safepoint over 5 ms.

The older add-on (`ab-samples`, boxed samples) is different: at N=96 it still had in-window safepoints of 10–41 ms (at 33–101 s), mostly "Leaving", with the CPU saturated.

### E4. The heap grows during those seconds (`zgc-tune/gc/zgc-n64-lead15-r1.log`, `-Xlog:gc*`)

- Committed capacity at each cycle: 306 MB (2.9 s), 724 MB (7.3 s), 1070 MB (10.5 s), 2170 MB (17.0 s), 3352 MB (27.4 s), 3636 MB (32.8 s), then flat at 3636 MB to the end.
- The default max heap is 3962 MB, a quarter of RAM, and `SoftMaxHeapSize` is 90% of it.
- Each new page is a page fault on first touch (unverified as a stall source). The box has 15 GB, with 2 GB free and 6 available, so a fault can fall into direct reclaim.
- The canary doesn't allocate, so it can't see this. That is one candidate for the 25–56 ms outliers that 01-audit found "neither the canary nor the GC log accounts for".
- `-Xms=-Xmx` with `AlwaysPreTouch` moves all of it before streaming, and also disables uncommit (`ZUncommit=true`, `ZUncommitDelay=300` s by default), which could otherwise recur in a show longer than 5 min.

### E5. The send path: threads, allocation, blocking

| Thread (one per …) | Where | Allocates per frame | Blocks or waits on |
|---|---|---|---|
| `show-clock` (process) | `show_clock.clj:333-345` tick at 60 Hz; `tick!` 225-275 | 57–66 KB per projector per tick (`ab-wc`, N=16–128) | `park-until` in ≤ 5 ms parks (`timing.clj:16-25`) |
| `output-streaming-pNN` (projector) | `streaming_engine.clj:542-622` `pull-loop` | 24–32 KB per send (was 61–70 before the add-on's samples change). Includes `projector-frame` (calibration, then the safety zone, `multi_engine.clj:200-262`), `sanitize-frame` (`streaming_engine.clj:390`), and the add-on's `read-frame`, `next-write!`, encode and DES (`tcp.clj:223-253`) | Wakes when the queue drains to lead − 1 ms (`pull-step`, 504-532). Waits on the shared compose `delay` (first reader computes it, `multi_engine.clj:238`). The session `ReentrantLock` (`tcp.clj:231`). The TCP write (`tcp_transport.clj:100-119`) |
| `fb4-io-tcp-*` (FB4 session) | `tcp.clj:287-319` `io-step!` and `io-loop` | ~10–15 KB/s per projector (a `byte-array` per read, `tcp_transport.clj:143`) | A selector wait of ≤ 10 ms per pass (`:read-ms 10`), so ~100 wakeups a second per session while streaming; `tryLock` only for idle blanks and keepalives |
| IDN `output-streaming-pNN` (projector, push) | `streaming_engine.clj:440-502` | ~0: a preallocated `ByteBuffer` and `DatagramPacket` (`idn/driver.clj:28-41`, `stream.clj:285`) | `(:await frame-signal)`: every IDN engine wakes on the same tick, a herd by design |

Timer granularity:
- **Linux:** `parkNanos` is hrtimer-based (50 µs slack), fine.
- **Windows:** unverified. HotSpot's park rounds to ms, and the system timer may be 15.6 ms unless something raises it. That would add up to ~15 ms to every wake.
- **macOS:** App Nap and timer coalescing when the window is hidden (unverified).

Both are worth a canary run on those OSes.

### E6. Q3 facts

- **A thread in native code keeps running through a safepoint.** A thread in a JNI call, or in an FFM downcall without `Linker.Option.critical`, is in the `_thread_in_native` state. A safepoint doesn't wait for it, and it blocks only when it returns to Java.
  - A `critical` downcall stays in Java state, so it holds a safepoint off: it is for calls that are "extremely short… [and don't] call back into Java" (`Linker.Option` javadoc, JDK 22).
  - Off-heap memory from an `Arena` or a direct `ByteBuffer` is neither moved nor scanned.
  - So a sender running natively over an off-heap ring would drain through any JVM pause. It would also drain through E-STOP, unless E-STOP reaches it natively.
- **For FB4 this buffer exists already.** The device plays from its FIFO (4096 points, `fifo-points`). Every byte `write!` has handed to the kernel goes out with the JVM stopped. A JVM stall only delays the refill, and what keeps the light going is the lead already queued.
  - A native ring in front of the socket would hold content the JVM made earlier, so it adds as much latency as it adds tolerance: the same trade as a bigger lead, which the FIFO already has room for (lead ≤ 250 ms in `fields.clj:23`; FIFO ~123 ms usable at 30 kpps).
- **A native thread is still an OS thread.** At the knee, it waits for the CPU like the others unless it has real-time priority, which needs privileges on Linux. Mach time-constraint threads on macOS and `THREAD_PRIORITY_TIME_CRITICAL` on Windows are allowed (unverified here).
- **What only an off-JVM part can add** is to send something when the JVM is late: the last frame again, as IDN DACs do in frame mode. That frame passed the safety stage, but repeating it outside the JVM means:
  - a stop (E-STOP, the dark latch, a crash or a hang) no longer goes dark at once;
  - the safety zone isn't the last word on what plays after a zone edit.
  
  So it is a safety-stage change (AGENTS.md § Safety Stage): it needs a bound, the owner's yes, TLA+ (`verify-safety-stage` and `verify-output-lifecycle`), and review.
- **A separate sender process is supported today:** LSPS (`docs/OUTPUT_DRIVERS.md` §3) with replies (§3.7) turns any bridge into a pull-paced, buffered output. A small native LSPS-to-FB4 bridge is the process-level version of option 8, with the same latency trade and the same safety question.

## Corrections to what we thought

- The ZGC allocation and relocation stalls (output-streaming 3–5 ms up to 262 ms, `fb4-io-tcp` ~1 ms) and the 38–61 ms safepoints with 7–8 ms "Leaving" all fall in the ~6 s after the rig starts (25–31 s uptime), before the measured window (E3).
  - In the measured minutes of the current `ab-wc` build, ZGC has no stall, and its longest safepoint is 0.7–4.9 ms.
  - The older-add-on `ab-samples` runs at N=96 still had 10–17 ms safepoints in the window (CPU saturated).
- Inside its window, G1's longest pause in the pull probe is 13.6–23.4 ms at every N. The 44–81 ms pauses come at the run's end.
- Time to safepoint is not a factor once warm: ≤ 1.2 ms. Counted-loop polls are already on.
- The show clock now allocates more than the pull loops: ~60 KB per projector per tick against 24–32 KB per send.

## Not verified / open

- Whether options 2 and 3 remove the start-up stalls: no run measured from rig start.
- Whether the pull loops are phase-locked (5a), and how much a deadline-ordered pool cuts (5).
- Causes of the isolated 25–56 ms outliers in 01-audit's 10-minute N=32 ZGC run. Candidates:
  - page faults or uncommit (E4);
  - deoptimization (not in the safepoint log);
  - other processes on the box.
  
  A run with `-Xms=-Xmx -XX:+AlwaysPreTouch`, `-Xlog:gc*,safepoint,deoptimization=debug`, JFR `jdk.Deoptimization` and `jdk.ThreadCPULoad`, and sampling `/proc/<pid>/stat` page-fault counts would separate them.
- Thread priorities on Linux, Windows and macOS, and timer granularity on Windows and macOS.
- Why ZGC's per-thread allocation reads ~15% higher than G1's for the same work (65 against 57 KB per projector per tick; 32 against 24 KB per send).

## How the numbers were read

```sh
# On the Linux box, read-only (no JVM started): safepoint maxima inside each run's window
awk '/Safepoint "/{...Total, Reaching, Leaving...}' ~/bench/ab-wc/*/pull/gc/*.log   # windows from :window-uptime-ms in the matching .edn
grep -h "Stall (" ~/bench/{ab-wc,ab-samples}/*/pull/gc/pull-zgc-*.log ~/bench/zgc-tune/gc/*.log ~/bench/gc-rerun/.local/jvm-flags/linux/gc/zgc*.log
grep " Capacity: " ~/bench/zgc-tune/gc/zgc-n64-lead15-r1.log
grep -o ":consumed {...}\|:duration {...}\|:canary {...}\|:alloc-by-role {...}" ~/bench/ab-wc/*/pull/*.edn
# Mac: flag defaults only
java -XX:+UseZGC -XX:+PrintFlagsFinal -version | grep -E 'UseCountedLoopSafepoints|LoopStripMiningIter|ZAllocationSpikeTolerance|ZUncommit'
```
