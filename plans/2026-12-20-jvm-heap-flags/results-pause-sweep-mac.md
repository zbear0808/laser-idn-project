# G1 MaxGCPauseMillis sweep on the Mac (M1)

Status: done, 80 of 80 runs kept. This is research only, with no production change.

## Machine and run

- Mac mini, Apple M1, 8 cores (4P+4E), 16 GB. macOS 27.2.1 (26B131), Darwin 27.2.0 arm64, platform alias `mac-arm`.
- JDK: Homebrew OpenJDK 25.0.5.0.3. Revision: `a1f76d19` on `jvm-flags/bench`. The probe and summarize script are the ones in `92095202`, unchanged.
- Runner: `.local/jvm-flags/run-sweep-mac.sh` (gitignored). It is a copy of `bench/run.sh` with three changes:
  - The arm case gets `pause*) echo "-XX:MaxGCPauseMillis=${1#pause}"`.
  - The arm list is `base pause50 pause20 pause10 pause5 pause3 pause2 pause1`.
  - The GC log is `-Xlog:async -XX:AsyncLogBufferSize=52428800 -Xlog:gc*,gc+ergo*=debug,gc+heap=debug,gc+age=trace,gc+phases=debug,safepoint`.

  Why async logging: in a smoke run, synchronous debug logging added about 0.35 ms to every pause (pause minus the sum of its phases went from 0.27 to 0.62 ms). Async logging brought that down to 0.14 ms, below the committed harness's 0.27 ms. No log message was dropped.

  So absolute pause times here are about 0.1 ms lower than in `results-mac.md`, and this sweep's own `base` arm is the reference. A Linux sweep that keeps the committed `-Xlog` will read about 0.1 to 0.3 ms higher per pause.
- Arms: the shipped flags (`-XX:+UseG1GC -XX:+UseCompactObjectHeaders -XX:CompileThresholdScaling=0.1`) plus `MaxGCPauseMillis` only, on the default heap (256 MB initial, 4 GB max). Every EDN's `HotSpotDiagnosticMXBean` value matches its arm, 10 runs per goal.
- Schedule: n12 and n200, 5 reps each, shuffled round-robin from seed 42. Each run had 15 s of warm-up and 60 s measured.
- Every run is `:ok? true`, and the probe's own busy-JVM check found nothing at the start or end of any run.
- Raw data: `.local/jvm-flags/mac-arm-sweep/` (`raw/`, `gc/`, `log/`, `gate.log`, `pause-tables.md`, `pause-metrics.edn`).
- GC-log metrics: `.local/jvm-flags/pause-analyze.clj`. It reads only the measured window (`:window-uptime-s`) and counts only evacuation pauses in the pause quantiles and "goal met".
  - "Goal met" is the share of young or mixed pauses at or under the goal.
  - "Promo" is the old-region growth at young GCs (2 MB regions).
  - "GC CPU %" is the sum of `GC Worker Total` over the pauses divided by process CPU. It covers STW work only: concurrent mark and refinement are in `jvm-own`.

## Gate log

- Started 19:28:24, finished 04:32:01 (9 h 04 min); about 100 min of that was measuring.
- 33 runs were discarded and redone, and the gate logged 143 "waiting" polls.
- The busy JVMs were other agents' work: the `packed-frame-chain-cache` lane's unit suites (`clj -M:mac-arm:test`, 100–400 %), and a `-Dlaser-show.dev` REPL at about 56 %. The worst cell was `pause20-n200-r5`, which took 8 attempts.
- The longest stretch without a kept run was 01:49:44 to 04:11:13 (2 h 21 min), under the 4 h limit.
- While a run was measuring, nothing else of mine ran. I ran the analysis JVM only while the gate was waiting on someone else's busy JVM, or after the last run.

## n12 (median over 5 reps; range where it varies)

| goal ms | ticks/s | >20 ms | >33.3 ms | worst gap ms | tick p99 ms | young GC/s | eden med MB | pause p50 | pause p99 | pause max | goal met % | promo MB/min | mixed | full | evac fail | CPU cores | GC CPU % |
|---|---|---|---|---|---|---|---|---|---|---|---|---|---|---|---|---|---|
| 200 (base) | 60.0 | 0 (0–5) | 0 (0–1) | 19.2 (18.9–42.9) | 2.46 | 0.43 (0.33–0.45) | 114 (114–150) | 4.45 | 10.6 | 10.6 (9.5–11.8) | 100 | 10 | 0 (0–1) | 0 | 0 | 0.32 | 2.6 |
| 50 | 60.0 | 0 (0–15) | 0 (0–2) | 19.7 (18.9–52.1) | 2.41 | 0.33 | 152 (114–172) | 5.32 | 11.6 | 11.6 (10.0–11.9) | 100 | 10 | 0 | 0 | 0 | 0.32 | 2.7 |
| 20 | 60.0 | 1 (0–2) | 0 | 20.5 (19.0–25.5) | 2.41 | 0.30 | 166 (110–172) | 6.09 | 11.6 | 11.6 (9.3–12.4) | 100 | 10 | 0 (0–1) | 0 | 0 | 0.32 | 2.8 |
| 10 | 60.0 | 0 (0–1) | 0 | 19.1 (19.1–20.3) | 2.43 | 0.32 | 154 (114–162) | 6.62 | 9.74 | 9.7 (9.3–11.9) | 100 (79–100) | 10 | 0 (0–1) | 0 | 0 | 0.33 | 2.8 |
| 5 | 60.0 | 0 (0–1) | 0 | 19.3 (18.9–21.0) | 2.40 | 0.30 (0.15–0.30) | 178 (114–370) | 5.15 | 7.64 | 7.6 (5.5–9.2) | 50 (11–89) | 2 | 0 (0–9) | 0 | 0 | 0.33 | 1.3 |
| 3 | 60.0 | 0 (0–2) | 0 | 19.6 (18.9–20.9) | 2.41 | 0.15 (0.13–0.55) | 354 (98–442) | 4.35 | 5.32 | 5.3 (4.8–15.7) | 12.5 (6–33) | 0 | 0 (0–9) | 0 | 0 | 0.32 | 0.5 |
| 2 | 60.0 | 0 (0–2) | 0 | 19.0 (18.8–23.1) | 2.55 | 0.60 (0.18–0.93) | 40 (26–312) | 4.11 | 5.62 | 5.6 (5.3–6.2) | 12.5 (4–18) | 0 | 0 | 0 | 0 | 0.33 | 2.1 |
| 1 | 60.0 | 1 (0–2) | 0 (0–2) | 21.7 (19.0–121.0) | 2.37 | 0.98 (0.95–3.08) | 52 (18–54) | 3.91 | 6.09 | 6.1 (5.1–15.2) | 0 (0–3) | 2 | 0 (0–1) | 0 | 0 | 0.34 | 3.4 |

Diagnostics for n12:

| goal | pause min / p5 | non-evac ms | ext-root max | young at min % | tenuring thr | heap committed MB | sp sync med/max ms |
|---|---|---|---|---|---|---|---|
| 200 | 1.64 / 1.98 | 1.36 | 1.40 | 0 | 15 | 194 | 0.05 / 0.12 |
| 10 | 3.15 / 3.15 | 1.39 | 1.70 | 0 | 15 | 268 | 0.05 / 0.09 |
| 5 | 1.59 / 2.02 | 1.42 | 1.33 | 0 | 15 | 302 (194–628) | 0.03 / 0.07 |
| 3 | 1.28 / 1.43 | 1.50 | 1.23 | 0 (0–9) | 15 | 594 (168–740) | 0.03 / 0.13 |
| 2 | 1.27 / 1.36 | 1.45 | 1.08 | 41 (0–66) | 15 | 580 (462–766) | 0.04 / 0.12 |
| 1 | 1.04 / 1.26 | 1.41 | 0.89 | 100 | 15 | 1096 (408–1122) | 0.05 / 0.14 |

## n200 (median over 5 reps; range where it varies)

| goal ms | ticks/s | >20 ms | >33.3 ms | worst gap ms | tick p99 ms | young GC/s | eden med MB | pause p50 | pause p99 | pause max | goal met % | promo MB/min | mixed | full | evac fail | CPU cores | GC CPU % |
|---|---|---|---|---|---|---|---|---|---|---|---|---|---|---|---|---|---|
| 200 (base) | 60.0 | 1 (0–2) | 0 | 20.7 (18.9–23.4) | 8.84 | 2.85 (2.60–3.00) | 294 (282–320) | 4.68 | 5.65 | 5.7 (5.3–7.6) | 100 | 2 | 1 (0–1) | 0 | 0 | 1.39 | 6.3 |
| 50 | 60.0 | 0 (0–3) | 0 | 19.1 (19.0–25.0) | 9.12 | 3.15 | 268 (256–386) | 4.68 | 6.10 | 6.2 (5.4–18.3) | 100 | 2 | 1 | 0 | 0 | 1.42 | 7.1 |
| 20 | 60.0 | 1 (0–3) | 0 | 20.0 (19.0–24.4) | 9.57 | 2.83 | 296 (210–374) | 5.68 | 6.60 | 7.0 (6.7–8.0) | 100 | 2 (0–74) | 1 (0–51) | 0 | 0 | 1.41 | 7.4 |
| 10 | 60.0 | 0 (0–1) | 0 | 19.1 (19.0–20.2) | 9.19 (4.47–9.88) | 0.92 (0.67–3.12) | 894 (254–1228) | 5.26 | 6.86 | 7.4 (6.3–8.1) | 100 | 8 (0–52) | 0 (0–36) | 0 | 0 | 1.31 | 2.4 (1.5–8.5) |
| 5 | 60.0 | 0 (0–2) | 0 | 19.1 (19.0–24.0) | 10.7 | 8.87 (1.18–9.52) | 92 (88–1200) | 5.56 | 9.52 | 11.3 (6.8–15.4) | 27 (4–41) | 2738 (172–3596) | 16 (0–16) | 0 | 0 | 1.68 | 21.4 |
| 3 | 60.0 | 0 | 0 | 19.1 (18.9–19.1) | 11.3 | 9.37 (8.08–9.55) | 90 (88–114) | 5.48 | 9.98 | 12.1 (9.8–14.1) | 0 | 2792 (1064–3204) | 15 (7–16) | 0 | 0 | 1.68 | 21.9 |
| 2 | 60.0 | 1 (0–2) | 0 (0–1) | 22.0 (19.0–41.1) | 10.8 | 9.33 (8.83–10.0) | 90 (84–98) | 5.27 | 8.58 | 9.7 (8.8–18.5) | 0 | 2648 (1164–2830) | 15 (7–16) | 0 | 0 | 1.68 | 20.7 |
| 1 | 60.0 | 1 (0–2) | 0 (0–1) | 23.5 (18.9–44.4) | 11.0 | 9.53 (8.63–10.0) | 88 (84–106) | 5.31 | 8.06 | 10.2 (9.3–17.7) | 0 | 2612 (1534–3056) | 16 (7–16) | 0 | 0 | 1.69 | 22.0 |

Diagnostics for n200. The age-1 bytes are from `gc+age`, and "remark max" is the Remark pause.

| goal | pause min / p5 | non-evac / ext-root max / obj-copy max ms | copied MB/GC | young at min % | survivor cap / desired MB | age-1 MB | tenuring thr | promo MB/GC | old start→end MB | mark cycles | heap committed MB | GC worker / jvm-own cores | sp sync med/max ms |
|---|---|---|---|---|---|---|---|---|---|---|---|---|---|
| 200 | 3.98 / 4.35 | 0.77 / 0.81 / 3.07 | 14.3 | 0 | 40 / 20 | 14.9 | 15 | 0.01 | 106→98 | 1 | 522 | 0.09 / 0.12 | 0.02 / 0.04 |
| 50 | 4.07 / 4.36 | 0.76 / 0.75 / 3.17 | 14.6 | 0 | – | – | 15 | 0.01 | 108→104 | 1 | 480 | 0.10 / 0.13 | 0.02 / 0.04 |
| 20 | 3.88 / 4.29 | 0.76 / 0.77 / 4.13 | 20.1 | 0 | – | – | 15 | 0.01 | 116→102 | 1 (0–50) | 532 | 0.10 / 0.13 | 0.02 / 0.06 |
| 10 | 4.07 / 4.19 | 0.86 / 0.82 / 3.57 | 17.2 | 0 | 116 / 58 (r3) | 16.9 | 15 | 0.15 | 130→138 | 0 (0–41) | 1524 (418–2070) | 0.03 / 0.05 | 0.02 / 0.06 |
| 5 | 3.65 / 4.31 | 0.78 / 0.79 / 3.96 | 17.6 | 99 (42–100) | 14 / 7 | 14.0 | 1 | 4.80 | 912→576 | 2 | 2052 | 0.36 / 0.40 | 0.02 / 0.11 |
| 3 | 3.71 / 4.25 | 0.76 / 0.85 / 4.02 | 17.6 | 100 | 14 / 7 | 14.0 | 1 | 4.87 | 1120→846 | 2 | 2088 | 0.37 / 0.41 | 0.02 / 0.07 |
| 2 | 3.74 / 4.14 | 0.75 / 0.78 / 3.76 | 17.4 | 100 | 14 / 7 | 14.0 | 1 | 4.41 | 926→590 | 2 | 2110 | 0.35 / 0.40 | 0.02 / 0.09 |
| 1 | 3.71 / 4.07 | 0.77 / 0.84 / 3.81 | 17.6 | 100 | 14 / 7 | 14.0 | 1 | 4.51 | 1050→544 | 2 | 2044 | 0.37 / 0.41 | 0.02 / 0.08 |

At goals 1 and 2, the Remark pauses were 23.5–34.8 ms in 4 of the 10 runs (`pause2-n200-r1` and `-r2`, `pause1-n200-r1` and `-r2`). Those Remarks are the 41–44 ms worst gaps. Base's one Remark per run is about 10 ms and comes from the Metadata GC Threshold at about 21 s of uptime; every arm has it.

No run had a Full GC or To-space exhausted, at any point in its log. Two runs had an `Evacuation Failure: Pinned`, at 1.4 s and 2.3 s of startup, outside the measured window.

## The knee

- **n200: between 10 and 5 ms.**
  - At 10 ms and above, every pause meets the goal (100 %). The young GC rate and GC CPU are at or below base, and the tick metrics are within base's spread.
  - At 5 ms, 4 of 5 reps fall to the minimum young size. At 3, 2 and 1 ms, every rep does, and the goal is never met (0 %), because no young pause was ever shorter than 3.5 ms.
  - Going from 10 to 5 ms gives no shorter pause anywhere: p50 goes 5.3 → 5.6 ms, p99 6.9 → 9.5, max 7.4 → 11.3. It also costs 3.3× the GCs of base (9.4/s), 3.5× the GC CPU share (6 → 22 %), +0.29 cores of process CPU (1.39 → 1.68), and +25 % tick p99 (8.8 → 11.0 ms).
- **n12: lowering the goal never hurts the show clock, but it stops helping at about 5 ms.**
  - The pause tail shrinks a little: p99 and max go from about 10–12 ms at goals of 10 and up to 5–7.6 ms at 5 and below.
  - p50 stays at 3.9–6.6 ms at every goal, and the minimum pause is about 1 ms.
  - The goal-met share falls: 50 % at 5, 12.5 % at 3 and 2, 0 % at 1.
  - The heap grows 194 MB → 1.1 GB at 1 ms, and the GC rate 0.43 → 0.98/s.
  - Ticks don't notice any of it: tick p99 is 2.4–2.55 ms in every arm, and the late ticks are noise. One 121 ms gap in `pause1-n12-r4` had no GC or safepoint within 60 ms of it, so it was the OS.

## Mechanism: each step checked

1. **There is a floor that the goal can't move.** *Confirmed, but the cause is mostly not the one we assumed.*
   - At n200, young pauses never go under 3.5 ms (min 3.5–4.1, p5 4.1–4.4) whatever the eden: base's 294 MB, the minimum 88 MB, and pause10's 1.2 GB all give a p50 of 4.6–5.6 ms.
   - The non-evacuation part is fixed: about 0.77 ms (pre 0.13, merge 0.07, post 0.36, other 0.07).
   - Safepoint sync is negligible, 0.02 ms median and at most 0.11 ms, so the 200 engine threads don't make reaching the safepoint slow.
   - Root scanning, thread stacks included, takes a worker 0.8 ms at most. It runs in parallel with copying.
   - The bulk of the floor is evacuating the young objects alive at the moment of the GC: 14–18 MB per GC (age-1 alone is 14–15 MB), and it doesn't shrink with eden. That is the in-flight frame working set of 200 engines.
   - At n12 the live set is 1.1–1.7 MB, the floor is about 1 ms, and p50 is about 4 ms with large scatter. The evac time there isn't proportional to the bytes copied (Object Copy sums 25–35 worker-ms for about 2 MB). The cause is unverified; worker wake-up or termination on a mostly idle M1 is the likely one.
2. **Below the floor, G1 pins young at its minimum, G1NewSizePercent 5 % of the committed heap.** *Confirmed.* At n200, 99–100 % of the GCs at goals ≤5 are at that minimum (eden about 88 MB, survivors 14 MB). At n12 this happens only at 1 ms (100 %) and partly at 2 ms (41 %).
   - At n12, goals of 3–5 ms instead *grow* eden (354–442 MB in 3 reps), because G1's predicted pause fits the goal even though the actual pauses don't.
3. **The pause count rises and pauses don't shrink.** *Confirmed.* At n200, base's 2.85 GCs/s becomes 8.9–9.5 at goals ≤5, and p50 *rises* from 4.7 to 5.3–5.6 ms, because more of each copy now goes to old regions.
4. **Objects are promoted early.** *Confirmed.*
   - With young at its minimum, the survivor capacity is 14 MB, so the desired survivor size (TargetSurvivorRatio 50 %) is 7 MB. Age-1 survivors are 14 MB, so the tenuring threshold drops from 15 to 1.
   - Promotion goes from about 2 MB/min (base) to 2.6–2.8 GB/min, 4.4–4.9 MB per GC.
   - At n12 the 1.1 MB of age-1 fits even the 2 MB minimum, the threshold stays at 15, and there is no early promotion. The chain stops at step 3.
5. **The old gen fills, then marking and mixed GCs follow.** *Confirmed.* Old gen starts the window at 0.9–1.1 GB. IHOP triggers 2 marking cycles per minute, followed by 15–16 mixed GCs, so old gen swings by hundreds of MB.
   - Remark is not bound by the pause goal: at goals ≤2 it reached 23–35 ms in 4 of 10 runs, and those are the 41–44 ms gaps.
6. **The heap grows.** *Confirmed, and it feeds back.* The GC-time ratio passes G1's expansion threshold, so the heap expands to 2.0–2.2 GB. That raises the 5 % minimum young size from 28 to about 104 MB, but the pauses stay the same.
7. **Evacuation failure or a Full GC follows.** *Refuted here.* There was none in any measured window. The heap never got near its 4 GB max, so mixed GCs kept up.

## Why pause10 at n200 was worse in `results-mac.md`

The sweep reproduced it: pause10 at n200 is **bimodal**, and the two modes are told apart by whether a marking cycle runs after warm-up has grown the heap.

- In warm-up the 10 ms goal first keeps eden small. The GC-time ratio then expands the heap to 1.6–2.1 GB, with threshold-1 promotion along the way.
- **Good mode** (this sweep's r1–r3; r4 and r5 in `results-mac.md`): no Remark follows, and G1 sees pauses of about 5 ms at any eden size. So it grows eden to 0.9–1.2 GB, which gives 0.7–0.9 GC/s, tick p99 4.5 ms, and RSS around 1.9 GB. That is the "heap grew to 1.9 GB" in the earlier results.
- **Bad mode** (r4 and r5 here; r1–r3 there): a Remark runs and shrinks the heap to MaxHeapFreeRatio. In r4 that was 1768 → 534 MB at 11.1 s, then each later Remark shrank it further, to 374 MB.
  - On that small heap the adaptive IHOP threshold sits below the old-gen occupancy, so marking cycles run back to back: 40–41 per minute, with 36 mixed GCs, the old gen held at about 80 MB, and the tenuring threshold at 1. In r4, mixed GCs ran until about 45 s.
  - The earlier run caught this, and in r1 a re-expansion at 35 s, inside its window.
  - Here the bad mode cost tick p99 (9.2–9.9 vs 4.5 ms), but only 0–1 late ticks. The earlier 17 and 43 late ticks came from round 1, which ran on a loaded machine, so the state is the same but the late-tick counts aren't reproduced.

**Verdict: keep the default goal of 200 ms.** Goals of 10 to 50 ms gain nothing reliable. 10 ms is a coin flip on a 4× larger heap, and 5 ms or less is strictly worse at n200.
