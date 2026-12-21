# JVM heap and GC flags A/B: results on the Mac

Status: done. The harness is `plans/2026-12-20-jvm-heap-flags/bench/` and the spec is the brief.

## Machine and run

- Mac mini, Apple M1, 8 cores (4P+4E), 16 GB, macOS 27.2.1 (Darwin 27.2.0, arm64), platform alias `mac-arm`.
- JDK: `openjdk version "25.0.5.0.3" 2026-10-24`, OpenJDK Runtime Environment Homebrew (build 25.0.5.0.3), 64-Bit Server VM, mixed mode, sharing.
- Revision: `92095202` on `jvm-flags/bench`, which is `origin/master` `f67d202d` plus the brief and the harness.
- Command: `plans/2026-12-20-jvm-heap-flags/bench/run.sh mac-arm mac-arm`. That is the `:mac-arm:test-timing` JVM options, plus the shipped flags (`-XX:+UseG1GC -XX:+UseCompactObjectHeaders -XX:CompileThresholdScaling=0.1`), plus the arm's flags, plus `-Xlog:gc*,safepoint:file=…`. Each run had a fresh JVM: 15 s of warm-up, then 60 s measured. There were 5 reps of each (arm, workload), 50 runs in all, with the 10 cells shuffled round-robin per round from seed 42.
- Flags took effect: every kept run's EDN has the `HotSpotDiagnosticMXBean` values, and each one matches its arm. `base` and `pause10` start at 256 MB and can grow to 4 GB (a quarter of the RAM). The 4 GB arms are 4 GB from start to max. `AlwaysPreTouch`, `IHOP=35`, `G1ReservePercent=15`, `DisableExplicitGC` and `MaxGCPauseMillis=10` are set exactly where their arm says. The GC log headers agree (`Heap Min/Initial/Max Capacity`).
- Raw data is under `.local/jvm-flags/mac-arm/` (gitignored): `raw/<tag>.edn`, `gc/<tag>.log`, `log/<tag>.log`, `gate.log` and `discarded/`.

## Gate log

- The run started at 12:54 and finished at 19:21, 6 h 27 min in all, of which about 75 min was measuring.
- Other agents' JVMs kept the machine busy until about 17:45. First the `laser-show-pangolin-addon` timing suite ran, then from about 13:00 a lane in `../laser-idn-worktrees/packed-frame-kernels` (kondo, unit and `:test-timing` runs, one new JVM every 1 to 3 min). In that time the gate logged 102 "waiting" polls.
- 30 runs were discarded and redone. In each, another java process used more than 25 % of a core in some 10 s window during the run. The worst cell was `fixed4g-n12-r2`, which needed 14 attempts. The other discards were 6 for `tuned-n12-r1`, 5 for `fixed4g-n200-r1`, 3 for `pause10-n12-r2`, and 1 each for `base-n200-r1`, `pause10-n200-r1` and `pretouch-n12-r1`.
- The longest stretch without a kept run was 15:29 to 18:14 (2 h 45 min), under the 4 h limit.
- Every kept run was alone at the gate's measure (3 quiet 10 s windows before the run, and no busy 10 s window during it). The probe's own `machine/other-busy-jvms` check was also clean at the start and end of every kept run.
- Rounds 1 and 2 partly ran in the busy period, between other JVMs, which may have left light load under 25 %. Rounds 3 to 5 ran on a quiet machine. The two outliers (`base-n12-r1` with 6 late ticks, `pause10-n200-r1` with 43) are both from round 1. Because the order is round-robin, that drift fell on every arm.

## Verdict

Judged against the spread between reps of the same arm (the tables below give each arm's median and min–max over 5 reps).

| Flag (arm) | Verdict | Why |
|---|---|---|
| `-Xms4g -Xmx4g` (`fixed4g`) | **worse** (consistent, 5/5 reps, both workloads) | G1 grows eden to about 2.4 GB, so young GCs are about 9× rarer (n12: 2/min vs 19; n200: 20 vs 164). Total pause time drops 20 % (n12) and 58 % (n200), and GC CPU drops 0.05 cores at n200. But each pause takes 30–60 ms (n12 max 57 ms vs 12; n200 32 ms vs 6), so every run misses whole frames. At n12 there are 2 gaps over 33 ms per minute, against 0 for base. At n200 there are 11 gaps over 20 ms and 4–5 over 33 ms per minute, against 0 in every base rep. The gap max is 54–77 ms against 19. Tick p99 at n200 is better (4.5 vs 8.6 ms), because fewer ticks overlap a GC, but p99.9 and max are 3× worse. RSS is +2 GB. |
| `-XX:+AlwaysPreTouch` (`pretouch` vs `fixed4g`) | **no difference** (worse than base, like `fixed4g`) | Within `fixed4g`'s spread on every metric. RSS was 2.3–2.9 GB rather than 4 GB, which looks like macOS compressing the zero pages it touched. |
| `IHOP=35`, `G1ReservePercent=15`, `DisableExplicitGC` (`tuned` vs `pretouch`) | **no difference** (worse than base, like `fixed4g`) | No run of any 4 GB arm had a mixed GC, a full GC, a concurrent cycle in the window, or a `System.gc()`, so none of these flags had anything to act on. |
| `-XX:MaxGCPauseMillis=10` (`pause10`) | **no difference at n12, worse at n200** (not consistent) | At n12, the GC max pause is 1 ms lower (5/5) and late ticks are unchanged (0). At n200, G1 grew the heap to 1.9 GB and started concurrent cycles with mixed GCs in some reps (15–42 mixed, up to 100 remark/cleanup). Tick p99 was +14 % (0/5 reps beat base). Two of the five reps had 17 and 43 late ticks over 20 ms; base had 0 in all five. |

**Bottom line on this Mac: keep the shipped flags.** The default (adaptive) heap gives the steadiest show clock: 0 late ticks in 9 of 10 base runs, gap max 19 ms, GC pauses 6–12 ms. Fixing the heap at 4 GB saves some GC CPU and total pause time, but it turns many short pauses into a few pauses longer than a frame, which is exactly what the show clock can't absorb. Nothing here argues for `-Xms`, pre-touch, the IHOP/reserve tweaks or a 10 ms pause goal. If more RAM is ever wanted, the thing to try would be capping eden (for example `-XX:G1MaxNewSizePercent` or `-Xmn`), which no arm here tested.

## Tables

`clojure -M plans/2026-12-20-jvm-heap-flags/bench/summarize.clj .local/jvm-flags/mac-arm`

50 runs; not ok: none; a busy JVM in the probe's own ps check at start or end: none

### n12 (60 s measured, 15 s warm)

| metric | base (5) | fixed4g (5) | pretouch (5) | tuned (5) | pause10 (5) |
|---|---|---|---|---|---|
| ticks/s | 60.0 (60.0–60.0) | 59.9 (59.9–59.9) | 59.9 (59.9–59.9) | 59.9 (59.9–60.0) | 60.0 (60.0–60.0) |
| tick p50 ms | 1.42 (0.33–1.46) | 1.65 (1.61–1.69) | 1.58 (1.50–1.76) | 1.55 (0.49–1.70) | 1.47 (1.44–1.48) |
| tick p99 ms | 2.36 (2.26–2.48) | 3.01 (2.74–3.12) | 3.04 (2.95–3.09) | 3.03 (2.64–3.15) | 2.40 (2.37–2.57) |
| tick p99.9 ms | 2.96 (2.88–3.26) | 4.06 (3.27–6.00) | 3.86 (3.74–4.87) | 3.66 (3.52–5.40) | 3.09 (2.83–8.48) |
| tick max ms | 7.10 (6.49–10.7) | 59.1 (49.2–68.9) | 57.9 (39.0–62.0) | 60.3 (50.1–64.0) | 4.67 (2.89–12.8) |
| gap p50 ms | 16.6 (16.6–16.7) | 16.7 (16.7–16.7) | 16.7 (16.6–16.7) | 16.7 (16.7–16.7) | 16.6 (16.6–16.7) |
| gap p99 ms | 18.3 (18.2–18.4) | 18.2 (18.2–18.2) | 18.3 (18.2–18.3) | 18.2 (18.2–18.3) | 18.3 (18.2–18.3) |
| gap p99.9 ms | 18.9 (18.6–20.6) | 19.0 (18.5–19.1) | 18.9 (18.9–19.0) | 18.8 (18.7–26.6) | 18.8 (18.7–19.0) |
| gap max ms | 19.0 (18.9–39.7) | 76.8 (67.1–86.4) | 75.7 (56.5–80.0) | 78.1 (68.0–82.4) | 19.0 (18.9–68.0) |
| late >20 ms | 0 (0–6) | 2 (2–2) | 2 (2–3) | 2 (2–5) | 0 (0–1) |
| late >33.3 ms | 0 (0–1) | 2 (2–2) | 2 (2–2) | 2 (1–3) | 0 (0–1) |
| send fps min | 60.0 (60.0–60.0) | 59.9 (59.9–59.9) | 59.9 (59.9–59.9) | 59.9 (59.9–60.0) | 60.0 (60.0–60.0) |
| send fps median | 60.0 (60.0–60.0) | 59.9 (59.9–60.0) | 59.9 (59.9–60.0) | 59.9 (59.9–60.0) | 60.0 (60.0–60.0) |
| engine p95 µs | 575.7 (423.4–847.8) | 595.9 (577.3–832.3) | 571.3 (548.9–595.0) | 578.5 (120.7–620.6) | 618.5 (534.5–693.0) |
| engine max µs | 1117 (955.4–4231) | 1124 (899.7–1366) | 1087 (827.3–1625) | 941.8 (260.7–1370) | 3798 (1241–5925) |
| GC young | 19 (18–19) | 2 (2–2) | 2 (2–2) | 2 (2–2) | 21 (17–27) |
| GC mixed | 0 (0–0) | 0 (0–0) | 0 (0–0) | 0 (0–0) | 0 (0–1) |
| GC full | 0 (0–0) | 0 (0–0) | 0 (0–0) | 0 (0–0) | 0 (0–0) |
| GC remark+cleanup | 0 (0–0) | 0 (0–0) | 0 (0–0) | 0 (0–0) | 0 (0–2) |
| GC pause total ms | 135.4 (71.3–147.3) | 108.0 (88.0–114.8) | 105.1 (86.8–111.5) | 106.5 (73.3–112.1) | 125.7 (99.3–148.4) |
| GC pause max ms | 11.7 (7.63–13.2) | 56.9 (47.6–65.8) | 56.4 (49.3–59.6) | 58.3 (48.6–62.0) | 10.5 (10.2–10.9) |
| GC pauses >5 ms | 12 (4–13) | 2 (2–2) | 2 (2–2) | 2 (2–2) | 11 (8–12) |
| GC pauses >10 ms | 4 (0–8) | 2 (2–2) | 2 (2–2) | 2 (2–2) | 1 (1–4) |
| safepoint max ms | 11.8 (7.70–13.4) | 57.1 (47.7–66.0) | 56.5 (49.4–59.8) | 58.5 (48.8–62.1) | 10.7 (10.4–11.0) |
| safepoints >5 ms | 12 (4–14) | 2 (2–2) | 2 (2–2) | 2 (2–2) | 12 (8–13) |
| MXBean GC count | 19 (18–19) | 2 (2–2) | 2 (2–2) | 2 (2–2) | 21 (17–30) |
| MXBean GC ms | 133 (69–144) | 107 (87–115) | 103 (86–111) | 106 (73–112) | 122 (97–144) |
| CPU process cores | 0.32 (0.16–0.34) | 0.35 (0.33–0.35) | 0.34 (0.32–0.35) | 0.33 (0.22–0.35) | 0.32 (0.32–0.33) |
| CPU GC+JIT cores | 0.05 (0.02–0.06) | 0.05 (0.04–0.05) | 0.05 (0.04–0.05) | 0.05 (0.04–0.05) | 0.05 (0.04–0.05) |
| RSS MB | 653.6 (645.8–679.8) | 2757 (2187–2857) | 2467 (2263–2902) | 2586 (2195–2921) | 633.1 (566.1–675.4) |
| heap committed MB | 278.0 (274.0–304.0) | 4096 (4096–4096) | 4096 (4096–4096) | 4096 (4096–4096) | 260.0 (188.0–304.0) |

Δ vs base median, and how many reps beat base's median (**better**/**worse**: all or all but one rep on that side, and the arm's median outside base's whole range)

| metric | fixed4g | pretouch | tuned | pause10 |
|---|---|---|---|---|
| ticks/s | -0.10 (-0%) 0/5 **worse** | -0.09 (-0%) 0/5 **worse** | -0.10 (-0%) 0/5 **worse** | +0.02 (+0%) 3/5 |
| tick p50 ms | +0.23 (+16%) 0/5 **worse** | +0.16 (+11%) 0/5 **worse** | +0.13 (+10%) 1/5 **worse** | +0.05 (+3%) 0/5 **worse** |
| tick p99 ms | +0.65 (+28%) 0/5 **worse** | +0.68 (+29%) 0/5 **worse** | +0.66 (+28%) 0/5 **worse** | +0.04 (+2%) 0/5 |
| tick p99.9 ms | +1.10 (+37%) 0/5 **worse** | +0.90 (+30%) 0/5 **worse** | +0.70 (+24%) 0/5 **worse** | +0.13 (+4%) 2/5 |
| tick max ms | +52.0 (+733%) 0/5 **worse** | +50.8 (+716%) 0/5 **worse** | +53.2 (+750%) 0/5 **worse** | -2.43 (-34%) 3/5 |
| gap p50 ms | +0.04 (+0%) | +0.03 (+0%) | +0.03 (+0%) | +0.00 (+0%) |
| gap p99 ms | -0.11 (-1%) 5/5 **better** | -0.06 (-0%) 5/5 | -0.10 (-1%) 4/5 | -0.06 (-0%) 4/5 |
| gap p99.9 ms | +0.09 (+0%) 1/5 | +0.07 (+0%) 0/5 | -0.07 (-0%) 3/5 | -0.02 (-0%) 3/5 |
| gap max ms | +57.8 (+304%) 0/5 **worse** | +56.7 (+298%) 0/5 **worse** | +59.1 (+311%) 0/5 **worse** | +0.05 (+0%) 2/5 |
| late >20 ms | +2.00 0/5 | +2.00 0/5 | +2.00 0/5 | +0.00 0/5 |
| late >33.3 ms | +2.00 0/5 **worse** | +2.00 0/5 **worse** | +2.00 0/5 **worse** | +0.00 0/5 |
| send fps min | -0.08 (-0%) 0/5 **worse** | -0.07 (-0%) 0/5 **worse** | -0.08 (-0%) 0/5 **worse** | +0.02 (+0%) 3/5 |
| send fps median | -0.07 (-0%) 0/5 **worse** | -0.07 (-0%) 0/5 **worse** | -0.08 (-0%) 0/5 **worse** | +0.02 (+0%) 3/5 |
| engine p95 µs | +20.2 (+4%) 0/5 | -4.42 (-1%) 3/5 | +2.83 (+0%) 2/5 | +42.8 (+7%) 1/5 |
| engine max µs | +7.12 (+1%) 2/5 | -30.1 (-3%) 3/5 | -174.9 (-16%) 3/5 | +2681 (+240%) 0/5 |
| GC young | -17.0 (-89%) 5/5 **better** | -17.0 (-89%) 5/5 **better** | -17.0 (-89%) 5/5 **better** | +2.00 (+11%) 1/5 **worse** |
| GC mixed | +0.00 0/5 | +0.00 0/5 | +0.00 0/5 | +0.00 0/5 |
| GC full | +0.00 0/5 | +0.00 0/5 | +0.00 0/5 | +0.00 0/5 |
| GC remark+cleanup | +0.00 0/5 | +0.00 0/5 | +0.00 0/5 | +0.00 0/5 |
| GC pause total ms | -27.4 (-20%) 5/5 | -30.3 (-22%) 5/5 | -28.9 (-21%) 5/5 | -9.70 (-7%) 4/5 |
| GC pause max ms | +45.3 (+388%) 0/5 **worse** | +44.7 (+384%) 0/5 **worse** | +46.7 (+400%) 0/5 **worse** | -1.11 (-10%) 5/5 |
| GC pauses >5 ms | -10.0 (-83%) 5/5 **better** | -10.0 (-83%) 5/5 **better** | -10.0 (-83%) 5/5 **better** | -1.00 (-8%) 4/5 |
| GC pauses >10 ms | -2.00 (-50%) 5/5 | -2.00 (-50%) 5/5 | -2.00 (-50%) 5/5 | -3.00 (-75%) 4/5 |
| safepoint max ms | +45.3 (+383%) 0/5 **worse** | +44.7 (+378%) 0/5 **worse** | +46.7 (+395%) 0/5 **worse** | -1.10 (-9%) 5/5 |
| safepoints >5 ms | -10.0 (-83%) 5/5 **better** | -10.0 (-83%) 5/5 **better** | -10.0 (-83%) 5/5 **better** | +0.00 (+0%) 2/5 |
| MXBean GC count | -17.0 (-89%) 5/5 **better** | -17.0 (-89%) 5/5 **better** | -17.0 (-89%) 5/5 **better** | +2.00 (+11%) 1/5 **worse** |
| MXBean GC ms | -26.0 (-20%) 5/5 | -30.0 (-23%) 5/5 | -27.0 (-20%) 5/5 | -11.0 (-8%) 4/5 |
| CPU process cores | +0.03 (+8%) 0/5 **worse** | +0.02 (+8%) 1/5 **worse** | +0.01 (+4%) 1/5 | +0.00 (+1%) 1/5 |
| CPU GC+JIT cores | +0.01 (+14%) 1/5 | +0.00 (+8%) 2/5 | +0.00 (+6%) 2/5 | +0.00 (+5%) 2/5 |
| RSS MB | +2103 (+322%) | +1813 (+277%) | +1932 (+296%) | -20.5 (-3%) |
| heap committed MB | +3818 (+1373%) | +3818 (+1373%) | +3818 (+1373%) | -18.0 (-6%) |

### n200 (60 s measured, 15 s warm)

| metric | base (5) | fixed4g (5) | pretouch (5) | tuned (5) | pause10 (5) |
|---|---|---|---|---|---|
| ticks/s | 60.0 (60.0–60.0) | 59.8 (59.8–59.9) | 59.8 (59.8–59.8) | 59.9 (59.8–59.9) | 60.0 (59.7–60.0) |
| tick p50 ms | 3.83 (3.82–3.92) | 3.83 (3.82–3.93) | 3.83 (3.77–3.85) | 3.83 (3.76–3.94) | 3.86 (3.83–3.91) |
| tick p99 ms | 8.57 (8.36–9.32) | 4.51 (4.28–4.63) | 4.81 (4.57–9.86) | 4.60 (4.48–4.69) | 9.81 (9.08–17.0) |
| tick p99.9 ms | 9.06 (8.68–9.93) | 33.4 (33.3–34.0) | 34.0 (32.5–35.6) | 34.5 (32.5–35.2) | 10.7 (9.82–31.6) |
| tick max ms | 9.32 (9.06–12.7) | 36.0 (35.3–38.7) | 36.7 (34.6–37.9) | 37.5 (35.8–37.7) | 14.9 (10.9–39.9) |
| gap p50 ms | 16.7 (16.7–16.7) | 16.7 (16.7–16.7) | 16.7 (16.7–16.7) | 16.7 (16.7–16.7) | 16.7 (16.7–16.7) |
| gap p99 ms | 18.8 (18.8–18.9) | 18.9 (18.8–18.9) | 18.8 (18.8–19.0) | 18.8 (18.8–18.9) | 18.9 (18.8–21.1) |
| gap p99.9 ms | 19.0 (18.9–19.1) | 51.3 (50.9–51.8) | 51.5 (50.0–53.4) | 52.0 (50.0–52.7) | 19.1 (19.0–50.1) |
| gap max ms | 19.1 (19.0–19.2) | 54.2 (53.5–56.2) | 55.1 (52.8–56.3) | 55.2 (54.2–55.9) | 20.6 (19.0–57.4) |
| late >20 ms | 0 (0–0) | 11 (10–11) | 11 (10–19) | 11 (11–11) | 2 (0–43) |
| late >33.3 ms | 0 (0–0) | 5 (4–5) | 5 (5–6) | 4 (4–5) | 0 (0–8) |
| send fps min | 60.0 (60.0–60.0) | 59.8 (59.8–59.8) | 59.8 (59.2–59.8) | 59.8 (59.8–59.8) | 59.9 (59.3–60.0) |
| send fps median | 60.0 (60.0–60.0) | 59.8 (59.8–59.9) | 59.8 (59.3–59.8) | 59.8 (59.8–59.9) | 60.0 (59.4–60.0) |
| engine p95 µs | 422.0 (404.0–466.0) | 353.0 (335.0–418.6) | 420.9 (361.8–481.2) | 389.2 (372.4–524.7) | 410.0 (385.7–465.0) |
| engine max µs | 683.1 (647.5–808.0) | 626.0 (581.6–763.9) | 806.5 (735.3–934.1) | 742.4 (553.3–952.9) | 663.6 (604.9–901.1) |
| GC young | 164 (157–181) | 20 (20–20) | 20 (20–20) | 20 (20–20) | 105 (42–199) |
| GC mixed | 0 (0–0) | 0 (0–0) | 0 (0–0) | 0 (0–0) | 15 (0–42) |
| GC full | 0 (0–0) | 0 (0–0) | 0 (0–0) | 0 (0–0) | 0 (0–0) |
| GC remark+cleanup | 0 (0–0) | 0 (0–0) | 0 (0–0) | 0 (0–0) | 30 (0–100) |
| GC pause total ms | 795.4 (693.4–853.1) | 330.4 (320.5–332.3) | 328.1 (319.6–356.1) | 329.4 (327.0–332.4) | 714.8 (225.6–1409) |
| GC pause max ms | 6.06 (5.22–7.84) | 32.1 (31.3–33.3) | 32.6 (30.8–34.2) | 33.7 (31.8–33.9) | 9.05 (5.80–24.0) |
| GC pauses >5 ms | 9 (1–108) | 20 (20–20) | 20 (18–20) | 20 (19–20) | 44 (39–176) |
| GC pauses >10 ms | 0 (0–0) | 11 (11–11) | 11 (11–13) | 11 (11–11) | 0 (0–26) |
| safepoint max ms | 6.20 (5.35–7.97) | 32.2 (31.5–33.6) | 32.7 (31.0–34.3) | 33.8 (31.9–34.0) | 9.19 (5.92–24.2) |
| safepoints >5 ms | 9 (2–137) | 20 (20–20) | 20 (18–20) | 20 (20–20) | 54 (41–181) |
| MXBean GC count | 164 (157–181) | 20 (20–20) | 20 (20–20) | 20 (20–20) | 150 (42–341) |
| MXBean GC ms | 785 (684–842) | 329 (319–331) | 326 (318–355) | 328 (326–331) | 707 (223–1393) |
| CPU process cores | 1.38 (1.37–1.41) | 1.30 (1.29–1.31) | 1.31 (1.29–1.40) | 1.30 (1.29–1.31) | 1.42 (1.30–1.57) |
| CPU GC+JIT cores | 0.11 (0.09–0.12) | 0.06 (0.06–0.07) | 0.06 (0.05–0.07) | 0.06 (0.05–0.06) | 0.13 (0.04–0.28) |
| RSS MB | 948.5 (896.5–971.2) | 2955 (2852–2991) | 2770 (2675–3044) | 3007 (2814–3013) | 1924 (850.3–1998) |
| heap committed MB | 538.0 (494.0–562.0) | 4096 (4096–4096) | 4096 (4096–4096) | 4096 (4096–4096) | 1880 (486.0–1948) |

Δ vs base median, and how many reps beat base's median (**better**/**worse**: all or all but one rep on that side, and the arm's median outside base's whole range)

| metric | fixed4g | pretouch | tuned | pause10 |
|---|---|---|---|---|
| ticks/s | -0.16 (-0%) 0/5 **worse** | -0.20 (-0%) 0/5 **worse** | -0.15 (-0%) 0/5 **worse** | -0.01 (-0%) 1/5 **worse** |
| tick p50 ms | -0.01 (-0%) 3/5 | -0.00 (-0%) 3/5 | -0.01 (-0%) 3/5 | +0.02 (+1%) 2/5 |
| tick p99 ms | -4.06 (-47%) 5/5 **better** | -3.76 (-44%) 4/5 **better** | -3.97 (-46%) 5/5 **better** | +1.24 (+14%) 0/5 **worse** |
| tick p99.9 ms | +24.3 (+269%) 0/5 **worse** | +24.9 (+275%) 0/5 **worse** | +25.5 (+281%) 0/5 **worse** | +1.69 (+19%) 0/5 **worse** |
| tick max ms | +26.7 (+286%) 0/5 **worse** | +27.3 (+294%) 0/5 **worse** | +28.2 (+302%) 0/5 **worse** | +5.58 (+60%) 0/5 **worse** |
| gap p50 ms | +0.01 (+0%) | +0.00 (+0%) | +0.00 (+0%) | +0.00 (+0%) |
| gap p99 ms | +0.04 (+0%) 0/5 | +0.03 (+0%) 2/5 | +0.03 (+0%) 1/5 | +0.06 (+0%) 1/5 |
| gap p99.9 ms | +32.3 (+170%) 0/5 **worse** | +32.5 (+171%) 0/5 **worse** | +33.1 (+174%) 0/5 **worse** | +0.14 (+1%) 1/5 **worse** |
| gap max ms | +35.2 (+184%) 0/5 **worse** | +36.0 (+189%) 0/5 **worse** | +36.1 (+190%) 0/5 **worse** | +1.53 (+8%) 1/5 **worse** |
| late >20 ms | +11.0 0/5 **worse** | +11.0 0/5 **worse** | +11.0 0/5 **worse** | +2.00 0/5 **worse** |
| late >33.3 ms | +5.00 0/5 **worse** | +5.00 0/5 **worse** | +4.00 0/5 **worse** | +0.00 0/5 |
| send fps min | -0.18 (-0%) 0/5 **worse** | -0.22 (-0%) 0/5 **worse** | -0.17 (-0%) 0/5 **worse** | -0.07 (-0%) 2/5 |
| send fps median | -0.17 (-0%) 0/5 **worse** | -0.20 (-0%) 0/5 **worse** | -0.17 (-0%) 0/5 **worse** | -0.05 (-0%) 1/5 **worse** |
| engine p95 µs | -69.0 (-16%) 5/5 **better** | -1.13 (-0%) 3/5 | -32.8 (-8%) 4/5 **better** | -12.0 (-3%) 4/5 |
| engine max µs | -57.1 (-8%) 4/5 **better** | +123.5 (+18%) 0/5 | +59.3 (+9%) 2/5 | -19.5 (-3%) 3/5 |
| GC young | -144.0 (-88%) 5/5 **better** | -144.0 (-88%) 5/5 **better** | -144.0 (-88%) 5/5 **better** | -59.0 (-36%) 4/5 **better** |
| GC mixed | +0.00 0/5 | +0.00 0/5 | +0.00 0/5 | +15.0 0/5 **worse** |
| GC full | +0.00 0/5 | +0.00 0/5 | +0.00 0/5 | +0.00 0/5 |
| GC remark+cleanup | +0.00 0/5 | +0.00 0/5 | +0.00 0/5 | +30.0 0/5 **worse** |
| GC pause total ms | -465.0 (-58%) 5/5 **better** | -467.4 (-59%) 5/5 **better** | -466.0 (-59%) 5/5 **better** | -80.7 (-10%) 3/5 |
| GC pause max ms | +26.0 (+429%) 0/5 **worse** | +26.5 (+438%) 0/5 **worse** | +27.6 (+456%) 0/5 **worse** | +2.98 (+49%) 1/5 **worse** |
| GC pauses >5 ms | +11.0 (+122%) 0/5 | +11.0 (+122%) 0/5 | +11.0 (+122%) 0/5 | +35.0 (+389%) 0/5 |
| GC pauses >10 ms | +11.0 0/5 **worse** | +11.0 0/5 **worse** | +11.0 0/5 **worse** | +0.00 0/5 |
| safepoint max ms | +26.0 (+419%) 0/5 **worse** | +26.5 (+428%) 0/5 **worse** | +27.6 (+446%) 0/5 **worse** | +2.99 (+48%) 1/5 **worse** |
| safepoints >5 ms | +11.0 (+122%) 0/5 | +11.0 (+122%) 0/5 | +11.0 (+122%) 0/5 | +45.0 (+500%) 0/5 |
| MXBean GC count | -144.0 (-88%) 5/5 **better** | -144.0 (-88%) 5/5 **better** | -144.0 (-88%) 5/5 **better** | -14.0 (-9%) 3/5 |
| MXBean GC ms | -456.0 (-58%) 5/5 **better** | -459.0 (-58%) 5/5 **better** | -457.0 (-58%) 5/5 **better** | -78.0 (-10%) 3/5 |
| CPU process cores | -0.08 (-6%) 5/5 **better** | -0.07 (-5%) 4/5 **better** | -0.08 (-6%) 5/5 **better** | +0.04 (+3%) 2/5 |
| CPU GC+JIT cores | -0.05 (-47%) 5/5 **better** | -0.05 (-46%) 5/5 **better** | -0.05 (-48%) 5/5 **better** | +0.02 (+18%) 2/5 |
| RSS MB | +2006 (+211%) | +1822 (+192%) | +2058 (+217%) | +975.1 (+103%) |
| heap committed MB | +3558 (+661%) | +3558 (+661%) | +3558 (+661%) | +1342 (+249%) |
