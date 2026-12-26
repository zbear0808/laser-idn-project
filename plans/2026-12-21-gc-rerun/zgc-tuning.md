# ZGC tuning on the Linux pull probe (FB4)

**Status:** Reference (2026-12-21).
- **Machine:** `pop-os`, i7-7700HQ 4C/8T, JDK 25.0.5.1, alone (each run waited for no other busy JVM).
- **Code:**
  - Add-on `0ebd960`.
  - Host `9deaf82d` for the warm runs. The last one, `zgcnouncommit-n128-lead20-r2`, ran on `083aa92a`: another session fast-forwarded the box's checkout at 15:18:35.
  - Host `083aa92a` for the cold runs.
- **Raw data:** `~/bench/zgc-tune/` on the box (`log/`, `gc/`, `raw/`, `parse.py`).

The probe drives N pull loops with N FB4 TCP sessions on loopback, from the real show clock: 20 s of warm-up, then a 60 s measured window.
- **Consumed:** how much of the lead a send used up.
- **Gaps:** sends that found the device queue empty, counted over the minute.

Every arm keeps `-XX:+UseCompactObjectHeaders -XX:CompileThresholdScaling=0.1`.

## 1. How short can the lead be (one run each, warm)

| N | lead | G1 (release): max / gaps | ZGC: max / gaps | ZGC + SoftMaxHeapSize=1g: max / gaps |
|---|---|---|---|---|
| 64 | 10 | 40.8 / 700 | 18.9 / 7 | 10.6 / 1 |
| 64 | 15 | 19.4 / 8 | 13.4 / 0 | 13.2 / 0 |
| 64 | 20 | 20.4 / 1 | 8.2 / 0 | 25.5 / 4 |
| 96 | 10 | 47.5 / 4,124 | 16.2 / 25 | 41.8 / 62 |
| 96 | 15 | 38.3 / 1,003 | 26.8 / 7 | 11.1 / 0 |
| 96 | 20 | 35.7 / 135 | 14.2 / 0; rep 2: 42.4 / 84 | 21.6 / 3; rep 2: 16.4 / 0 |
| 96 | 30 | (the ab-wc A/B) 35-59 / 3-82 | (ab-wc) 12-20 / 0 | 27.0 / 0 |
| 128 | 20 | n/a | 39.5 / 45; 40.8 / 25 | 38.1 / 60; 39.7 / 131 |
| 128 | 30 | (ab-wc) 67-86 / 307-869 | (ab-wc) 36-58 / 2-50 | 31.3 / 3 |

- **G1:** its young pauses (12-24 ms, the longest safepoint in every G1 window) set the floor. On this laptop it needs more than 30 ms at N=96.
- **ZGC:** no allocation or relocation stall in any measured window, and its longest safepoint is 1-3 ms below N=128.

## 2. ZGC knobs (lead 20, two reps each, warm)

| arm | flags added to ZGC | N=96 max ms (gaps) | N=128 max ms (gaps) |
|---|---|---|---|
| zgc | none | 14.2 (0), 42.4 (84) | 39.5 (45), 40.8 (25) |
| zgcsoft | `SoftMaxHeapSize=1g` | 21.6 (3), 16.4 (0) | 38.1 (60), 39.7 (131) |
| zgcsoft2 | `SoftMaxHeapSize=2g` | 28.5 (13), 23.1 (3) | 59.7 (86), 43.3 (95) |
| zgcfixed | `-Xms4g -Xmx4g -XX:+AlwaysPreTouch` | 22.4 (1), 44.8 (29) | 27.4 (13), 26.1 (12) |
| zgcthp | `UseTransparentHugePages` | 21.3 (1), 12.7 (0) | 39.4 (27), 45.6 (100) |
| zgcspike | `ZAllocationSpikeTolerance=5` | 14.4 (0), 22.4 (1) | 18.1 (0), 34.6 (54) |
| zgcconc4 | `ConcGCThreads=4` | 16.8 (0), 23.2 (4) | 56.9 (140), 22.5 (2) |
| zgcnouncommit | `-ZUncommit` | 20.1 (1), 16.3 (0) | 25.6 (16), 49.2 (105) |

- **No knob beats plain ZGC** beyond the difference between two reps of the same arm: `zgc` itself spans 14-42 ms at N=96.
- **Nothing in the GC logs explains the tail:** no stalls, and safepoints of 1-9 ms. What's left is CPU and OS scheduling across about 2 threads per projector (`stall-research.md` E1).
- **At N=128 the laptop is out of CPU:** about 4.1-4.3 cores busy, and a tick p99 of 20-25 ms.

## 3. From rig start (warm-up 0, N=96, lead 30, host `083aa92a`, two reps)

| arm | ticks/s over the minute | gaps | consumed max ms | show-clock tick max ms | longest safepoint ms | ZGC stalls |
|---|---|---|---|---|---|---|
| G1 | 53.1, 53.2 | 149k, 155k | 661, 512 | 1,837, 2,009 | 19.4, 25.6 | n/a |
| zgc | 52.7, 53.2 | 138k, 84k | 498, 521 | 2,088, 1,527 | 3.9, 9.9 | 0, 0 |
| zgcsoft (1g) | 51.3, 51.3 | 188k, 205k | 337, 427 | 1,238, 1,140 | **362, 56** | 0, 0 |
| zgcfixed (4g, pre-touched) | 54.1, 52.4 | 141k, 141k | 541, 448 | 2,368, 1,951 | 6.4, 1.5 | 0, 0 |
| zgcfixed2 (2g, pre-touched) | 54.0, 52.8 | 113k, 157k | 707, 523 | 1,404, 1,558 | 6.8, 21.4 | 0, **272 (to 112 ms)** |
| zgcspike | 50.6, 51.9 | 206k, 207k | 605, 638 | 1,683, 1,342 | 24.1, 37.1 | 0, 0 |
| zgcfixed + spike 5 | 52.5, 53.8 | 166k, 140k | 877, 518 | 1,335, 1,284 | 21.1, 5.5 | 0, 0 |

- **The first seconds after the rig starts are broken under every collector.**
  - Show-clock ticks take up to 1-2.4 s.
  - About 6 s of ticks are lost in the minute.
  - The queue runs dry around 100k-200k times.
- **That is warm-up (class loading, the JIT, opening 96 sessions), not the collector.** A fixed or pre-touched heap doesn't fix it.
- **Two arms make start-up worse:**
  - `SoftMaxHeapSize=1g`, which adds 56-362 ms safepoints;
  - a 2 GB hard cap, which brings allocation stalls up to 112 ms.
- **Unverified:** how much of this is the probe's own start-up rather than the app's. The probe starts its sessions and loops at uptime 0.

## Reading
1. **Ship plain `-XX:+UseZGC`.**
   - Don't set `SoftMaxHeapSize` or a hard heap cap: neither helps the tail when warm, and both hurt start-up.
   - `-Xms4g -Xmx4g -XX:+AlwaysPreTouch` gives the shortest start-up safepoints, but no fewer gaps, and fixes the RSS at 4 GB even on small rigs.
2. **Leads on this 4-core laptop with ZGC:**
   - 15 ms up to 64 projectors;
   - 20-30 ms at 96;
   - 30 ms or more at 128, which is past the CPU limit.
   - With G1: 20 ms at 64 and more than 30 ms at 96.
   - The M1 has about twice the headroom (results.md).
3. **GC is no longer the problem.** The next cuts are a dark pre-roll before light (start-up), and fewer, deadline-ordered sender threads (the tail near the CPU limit). See `stall-research.md`.
