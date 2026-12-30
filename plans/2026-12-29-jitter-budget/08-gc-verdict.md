# 08: is garbage collection the problem? Both answers, checked

**Status:** Reference (2026-12-29, 17:10). Read-only: saved logs, own scripts (`~/scratch-gcverdict/gv.py`, `run1.py`-`run5.py`), no benchmark. Host `daa9b9f58`, JDK 27.

## Verdict
- **A is right about pauses, and wrong as "GC isn't the problem" on the Mac.** The pauses are short: at most 0.3 ms in most Mac runs, 0.85 in one. A never measured what a collection does to our code while it runs beside it.
- **B is right on a quiet Mac at 4 and 16 lasers.** In four IDN runs, all 282 episodes of 8 ms or more fall at the start of a collection. In four FB4 runs it is about 297 of 326. Sure: about 97 %.
- **B is not true of Linux.** There a collection adds about 1 ms. At 4 and 16 lasers, 1 of 18 episodes of 8 ms or more was at a collection. Sure: about 95 % for this machine.
- **Neither explains the worst moments.** No episode of 15 ms or more in the quiet-Mac or Linux FB4 runs was at a collection. Two were in busy runs: 22.6 ms on the Mac, and 16.0 ms on Linux IDN with 5.9 cores of other work.
- **"Proactive" isn't special.** It is just the kind that runs most. Minor collections do the same.
- **Why:** each collection makes our next frame 4-7 ms slower on the Mac, once per phase change. The likely reason is the JVM re-patching our compiled code (§2). Sure: about 75 %.

## Where A came from, and what it rested on (Read)
- `2026-12-21-gc-rerun/stall-research.md`, Q3: "Its stop-the-world work is about 0.1 ms". `zgc-tuning.md`: "GC is no longer the problem".
- `sender-pool-plan/.../01-results.md:73`: "GC isn't it (no safepoint over 3.4 ms at N ≤ 96)".
- They rest on safepoint lengths, on Linux, JDK 25, mostly at 64-128 lasers. All fair for pauses on that machine.
- Stall-hunt 08 already said so: "only GC *pauses* are ruled out, not concurrent GC work". Report 03 found episodes start inside a cycle 2.5-3.5 times more often than chance.
- `mac-results.md:19` found no link on the Mac, but at 64-96 lasers with 3.4-6.1 cores of other jobs, counting 20 ms and up. That would hide a 10 ms effect.

## 1. B worked out again (Measured)
**Clock.** The GC log counts JVM uptime in ms; sends use `System.nanoTime`. Each run's `.window` file gives both at two moments, 15 min apart. I used the mean of the two offsets, which differ by 0.0-1.3 ms (2.0 in one discarded run).
**Check on it:** the show clock's ticks turn slow exactly at the logged mark start. Of ticks beginning 20 ms or more before it, 0-1 % are slow. Of the first to begin after it, 78-100 % are (quiet Mac, 4 and 16 lasers).

"At a start" means the late span touches the 60 ms after a collection starts. Controls are 60 ms windows within 7 s of the same collections, with none near.

| Run (15 min; 96: 10) | Collections | Worst after a start, p50 / max | Control, p50 / max | Episodes ≥ 8 ms: at a start / all |
|---|---|---|---|---|
| Mac FB4 4 | 60 | 10.0 / 12.6 | 5.2 / 6.8 | 51 / 54 |
| Mac FB4 16 r1 | 96 | 10.0 / 13.2 | 5.6 / 9.1 | 85 / 98 |
| Mac FB4 16 r2 (1.2 foreign cores) | 95 | 9.7 / 12.4 | 5.5 / 10.0 | 87 / 100 |
| Mac FB4 16 QoS | 92 | 9.4 / 11.3 | 4.6 / 6.0 | 74 / 74 |
| Mac FB4 96 | 142 | 6.6 / 8.3 | 5.6 / 14.7 | 3 / 16 |
| Mac IDN 4 r1; over the cable | 78; 77 | 10.2 / 14.5; 10.0 / 13.1 | 1.1 / 2.9 (both) | 69 / 69; 74 / 74 |
| Mac IDN 16 | 78 | 9.8 / 13.6 | 1.2 / 3.7 | 71 / 71 |
| Linux FB4 4 r1; r2 | 51; 50 | 3.8 / 5.1; 4.4 / 9.1 | 3.1 / 5.8; 3.1 / 4.8 | 0 / 2; 1 / 2 |
| Linux FB4 16 r1; r2 | 47; 46 | 3.3 / 5.0; 3.4 / 4.5 | 2.8 / 7.2; 2.8 / 6.8 | 0 / 4; 0 / 10 |
| Linux FB4 96 | 124 | 3.3 / 11.6 | 2.7 / 13.6 | 3 / 52 |

A second Mac IDN 4 run gave 68 of 68. FB4 "used" starts from about 4 ms on the Mac, so its numbers aren't IDN lateness.

**Is it something that comes along with it?** No sign of it:
- **A timer or a UI job:** the interval isn't fixed. The draft's 14.5 s holds only at 4 lasers on FB4. In one run it went from 29 s down to 8.5 s, and the slow ticks followed the collections. The rule is heap growth of 10 % of the maximum (§5).
- **JIT:** no more compile lines near a start than at random, and no deoptimization near one.
- **The probe:** two different probes on two drivers show it. How full the heap was doesn't matter (correlation -0.3 to 0.1).
- **The best evidence is the run with `-ZProactive`:** fewer collections, and the late moments moved with them (§5).

**Collections with no late send:** 3-18 a run stay under 8 ms, but none is free. In every Mac run at 4 and 16 lasers the worst after each start was at least 5 ms, and 98-100 % of the next ticks took over 3 ms (usual: 0.4-2.2). They only missed the 8 ms line. I found nothing that sets them apart.

## 2. Mechanism
**Measured, Mac:**
- One slow tick per phase change, then normal. IDN 4, usual tick 0.39 ms: 7.1 after mark start, 5.7 after the young relocation starts, 4.1 after the old one starts.
- Later ticks in the same collection are as fast as usual or faster (0.30 ms), while GC threads still use a whole core.
- The show clock is on a CPU for the extra time: its CPU in that 50 ms goes from 1.5 to 9.2 ms. No page-ins.
- On IDN about 6.6 ms of it is in the show clock's render, and 1.5 ms in the engine's frame and encode.
- Linux, same probe (a run with 1.1 foreign cores): the render grows by 1.0 ms, not 6.6.

| Candidate | Verdict |
|---|---|
| Pauses | No: 0.3 ms against 7 |
| GC threads taking cores, cache or memory bandwidth | No: later ticks in the same collection are fast |
| Allocation stalls, page faults from disk | No: none in the windows, and the thread is running, not waiting |
| **Re-patching compiled code after each phase change** | Best fit |
| Load barriers' slow path (each old pointer fixed on first use) | Adds some. It exists on Linux too, where the whole effect is 1 ms |

**How the patching works (Read, JDK 27):**
- ZGC writes its current "colour" into the machine code. Each phase change makes every compiled method stale. The first thread to call one must fix it before going on: [`nmethod_entry_barrier`](https://github.com/openjdk/jdk/blob/jdk27/src/hotspot/share/gc/z/zBarrierSetNMethod.cpp), [`flip_*_start`](https://github.com/openjdk/jdk/blob/jdk27/src/hotspot/share/gc/z/zAddress.cpp).
- On ARM, each patched spot also flushes the instruction cache: [`patch_barrier_relocation`](https://github.com/openjdk/jdk/blob/jdk27/src/hotspot/cpu/aarch64/gc/z/zBarrierSetAssembler_aarch64.cpp). x86 has no such flush there. macOS also switches the thread between "may write code" and "may run code".
- JDK 27 can do one flush per method (`UseSingleICacheInvalidation`, [JDK-8370947](https://github.com/openjdk/jdk/pull/28328)). In that PR it cut young collections by 28-40 % on a Graviton 3 when methods touch fields. It is off on this M1, and the grouped flush is only written for Linux. **Don't force it on.**
- **Guess:** that this is most of the 7 ms. No log counts the patches yet. The mac agent's planned `nmethod+barrier` trace would settle it.

**Why a quiet Mac is hit harder than a loaded one (Measured; the link is a Guess):** with little to do, macOS runs us slowly: 1.1 GHz and 6 % on P cores at FB4 4, against 2.5 GHz and 89 % at 96. The extra per tick is 7.2 ms at 4 lasers and 2.6 at 96.

## 3. How much of the lateness is it (Measured)
Worst ms, with and without the collection windows (30 ms after each phase change):

| | With | Without | p99.99 with / without |
|---|---|---|---|
| Mac IDN 4 r1; 16 | 14.5; 13.6 | **3.4; 5.2** | 12.1 / 3.2; 11.6 / 3.2 |
| Mac FB4 4; 16 QoS | 12.6; 11.3 | **8.3; 6.7** | 11.2 / 6.6; 9.6 / 5.5 |
| Mac FB4 16 r1; r2 | 13.2; 16.6 | 13.0; 16.6 | 10.2 / 7.4; 10.5 / 9.0 |
| Mac FB4 96 | 16.9 | 16.9 | 7.7 / 7.6 |
| Mac FB4 4, busy (two discarded runs) | 104.9; 46.3 | 104.9; 46.3 | 35.3 / 35.3; 13.8 / 13.8 |
| Linux FB4 4 r1; r2 | 16.1; 9.1 | 16.1; 8.0 | 5.7 / 5.7; 6.3 / 5.9 |
| Linux FB4 16 r1; r2 | 14.4; 19.3 | 14.4; 19.3 | 5.9 / 5.9 (both) |
| Linux FB4 96 | 25.1 | 25.1 | 7.9 / 7.8 |

- **Quiet Mac, IDN:** it is nearly all of the tail.
- **Busy Mac:** 26 of 168 and 43 of 209 episodes, and none of the worst.
- **Linux 96:** 14 of 52 episodes come while a collection runs, more than chance (one runs 7 % of the time). That fits a lost core, as stall-hunt 03 said, not this effect.
- **Not measured:** IDN at 96, IDN on a quiet Linux, and a loaded Mac at 16 or 96 on this code.

**For the buffer:** no collection on a quiet Mac passed 14.5 ms (about 2 h, 8 runs). So 15 ms survives them with almost nothing to spare, and an FB4 lead of 20 is safe from them.

## 4. Latest master, and flags
- **It still applies (Read).** After `git fetch` (17:07), `origin/master` has no change since `daa9b9f58` to `deps.edn`, `build.clj`, `backend/`, `idn/`, `output/`, `services/`, `animation/` or `routing/`. What landed: dev reload, the profiler's rings as maps, the ui-walk skill and plans. The rings are written once a send; I expect no visible change (Guess).
- **The app ships** `-XX:+UseZGC -XX:CompileThresholdScaling=0.1` and no heap flag (`deps.edn`, baked in by `build.clj`).
- **The probes used the same.** IDN: the exact flags, plus logging and a direct-memory limit. FB4: also `UseCompactObjectHeaders`, already the default on 27. The heap is the default in all: a quarter of memory, 4 GB on this 16 GB Mac.
- **A Mac with more memory** gets a bigger heap, so rarer collections (from the 10 % rule; not tested).

## 5. Would `-XX:-ZProactive` help?
**It makes them rarer, not shorter (Measured, one run, Mac FB4 4, 15 min, 1.2 foreign cores):**

| | Default | `-ZProactive` |
|---|---|---|
| Collections | 60 | 7 (6 minor, 1 major) |
| Worst after each start, p50 / max | 10.0 / 12.6 | 9.7 / 11.9 |
| Starts with 8 ms or more | 51 | 6 |

- The run's own worst was 87.6 ms, from something else (1.4 foreign cores, no collection near).
- **Why (Read):** the rule fires when the heap has grown by 10 % of its maximum and the cost looks under 1 % ([`rule_major_proactive`](https://github.com/openjdk/jdk/blob/jdk27/src/hotspot/share/gc/z/zDirector.cpp)). Without it, ZGC waits until the heap is 75-85 % full.
- **Little to gain at 96:** 97 of 142 collections there are already minor ones for a full heap.
- **Risk:** it starts later, with less room for a burst of allocation. No stall in this run, but it is one run at 4 lasers. The Linux run with it hasn't started.
- **It can't shrink the buffer,** since the worst stays. It cuts how often a thin buffer is tested, about 8 times at 4 lasers.
- **E-STOP, BLACKOUT, going dark, the safety stage:** no code or order changes. A slow tick delays a BLACKOUT by the same few ms as today, only less often.

**What would shorten it (Guess, untested):** fewer compiled methods in one tick, or keeping the CPU clock up. Less garbage only makes it rarer.

## What would change my mind
- The `nmethod+barrier` trace showing few patches in the slow ticks: then §2 is wrong, though §1 stands.
- A quiet Linux IDN run with 5 ms or more after its collections: then it isn't Mac-only.
- Any other ARM or Intel Mac: all Mac numbers are from one M1.
