# JVM heap and GC flags: does more RAM buy stability?

Status: done, research only. No production change. Branch `jvm-flags/bench`, base `f67d202d`.
Brief: `brief.md`. Harness: `bench/` (`run.sh` for the A/B, `run-sweep.sh` for the pause sweep).
Reports: `results-mac.md`, `results-linux.md`, `results-pause-sweep-mac.md`, `results-pause-sweep-linux.md`.
Raw data: `.local/jvm-flags/` in the worktree (gitignored).

## Machines

| | Mac | Linux |
|---|---|---|
| CPU | Apple M1, 4P+4E | i7-7700HQ, 4C/8T, `powersave` governor |
| RAM | 16 GB | 15.5 GB, 4–5 GB in swap, docker and qbittorrent running |
| JDK | Homebrew OpenJDK 25.0.5 | Temurin 25.0.5.1 |

Every kept run passed the quiet gate: no other java over 25 % CPU. Runs that failed the gate were discarded and redone: 30 + 33 on the Mac, 0 on Linux.

## Workloads and protocol

The live path of `live-200-lasers-test`: the real show clock at 60 Hz, one streaming engine per laser, a loopback UDP sink. Two sizes: n12 (a real rig) and n200 (the stress case). Each run had 15 s of warm-up and 60 s measured, in a fresh JVM. There were 5 reps per arm, shuffled round-robin with seed 42.

## Verdict

**No flag gives a consistent gain on both machines. Keep the shipped flags as they are:** `-XX:+UseG1GC -XX:+UseCompactObjectHeaders -XX:CompileThresholdScaling=0.1`, with the default heap and the default pause goal of 200 ms.

| Flag | Mac | Linux | Verdict |
|---|---|---|---|
| `-Xms4g -Xmx4g` | worse, 5/5 reps | worse | **worse**: 89 % fewer young GCs, but each pause is 30–125 ms, so frames are missed |
| `+AlwaysPreTouch` | same as fixed 4 GB (RSS stays 2.3–2.9 GB on macOS) | worse; CPU 3–6 % lower | **worse** |
| IHOP 35, reserve 15, `DisableExplicitGC` | no effect | no effect | **inert**: no mixed GC, full GC or `System.gc()` happened to act on |
| `MaxGCPauseMillis=10` | n12: none. n200: bimodal, depending on whether a Remark shrinks the heap | small gain, overlapping base's range; n12 erratic (marking cycles in 3/5 reps) | **not consistent** |
| `MaxGCPauseMillis` ≤ 5 | n200: GC CPU 6 → 22 %, promotion 2 MB → 2.7 GB/min | n200: 50–95 % more late ticks | **worse at n200** |
| `MaxGCPauseMillis` 1–3 | n12: no difference | n12: 0 late ticks vs 4 | **small rigs only, one machine** |

## Why

- **A pause has a floor.** Most of a young pause is copying the young objects alive at that moment, the frames 200 engines have in flight:
  - n200: 14–18 MB, about 4 ms on the M1 and 6–8 ms on the i7.
  - n12: 1–3 MB, about 1–2 ms.
  - The fixed costs are small: safepoint sync about 0.02–0.1 ms, other phases about 0.8 ms.
  - Scanning the ~200 thread stacks is not the floor.
- **A larger young generation trades many short pauses for a few longer ones.** On a 60 Hz clock, one pause longer than 16.7 ms is a missed frame. That is why a fixed 4 GB heap loses.
- **Below the floor, G1 can't meet the goal,** and n200 goes through this chain:
  1. G1 pins young at its minimum (5 % of the heap).
  2. Pauses stay the same length, and there are 3× as many.
  3. The survivor space overflows, so the tenuring threshold drops to 1.
  4. Early promotion fills the old generation.
  5. Concurrent marking and mixed GCs start; Remark is not bound by the goal and reaches 23–35 ms.
  6. The heap grows to 2–3 GB.
- **Nothing was dropped.** Garbage is always collected; there was no evacuation failure and no full GC in any measured window.
- **Where it breaks:** between 10 and 5 ms at n200, on both machines. At n12 the survivors fit, so the chain stops at step 2 and low goals are harmless.

## What would help instead

- **A smaller live young set per GC lowers the floor.** That is the packed frame (`plans/2026-12-04-frame-copying`, phase 3b) and the static effect-chain cache (tick-cost review, item 01 F3). Both cut the bytes in flight per tick, and with them every pause.
- **Not tested: capping the young generation** (`-XX:+UnlockExperimentalVMOptions -XX:G1MaxNewSizePercent=…`) on a fixed heap. It might keep the 4 GB heap's lower GC CPU without its long pauses.
- **Worst gaps that GC doesn't explain:** on Linux at n200, the worst gap is about 100 ms in every arm. There was one 351 ms gap (Linux, goal 1, 10 min) and one 121 ms gap (Mac, n12). The GC and safepoint logs have no event near them, so the cause is the OS or something outside GC.
- **Measurement drift:** the `:dev` and `:repl` aliases don't carry the shipped GC flags, so a dev REPL profiles a different JVM from the one users run.
