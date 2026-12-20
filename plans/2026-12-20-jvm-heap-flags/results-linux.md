# JVM heap and GC flags: Linux results

Status: done, 50 of 50 runs kept, none discarded. Raw EDN, GC logs, per-run stdout and
the summary: `.local/jvm-flags/linux/` in this worktree (gitignored); also on the box
at `~/bench/jvm-flags/.local/jvm-flags/linux/`.

## Machine

| | |
|---|---|
| host | `pop-os` (100.97.182.94), Pop!_OS 24.04 LTS, kernel `7.0.11-76070011-generic` x86_64 |
| CPU | Intel Core i7-7700HQ @ 2.80 GHz (max 3.8 GHz), 4 cores / 8 threads, 1 socket |
| RAM | 15.5 GiB (`MemTotal 16227200 kB`), swap 19.5 GiB with 4 to 5 GiB already in use from before |
| governor | `powersave` on `intel_pstate` (dynamic scaling, untouched) |
| JDK | Temurin 25.0.5.1+2 LTS (`openjdk version "25.0.5.1" 2026-11-17 LTS`) |
| scheduler | `com.system76.Scheduler` active: it renices nearly every process, the probe JVM included, to nice 12 |
| memory at launch | `free -g`: 15 total, 8 used, 4 free, 6 available; every 4 GB arm started and pretouched without trouble |

Background, not paused: qbittorrent-nox (about 9 % of one core), dockerd and containerd
(3 to 7 %) with jellyfin, immich (server, ML, postgres), gluetun, the *arr stack and
nzbget up in containers, rustdesk (3 %), two chromium processes, `agy` (4 %), and
about 590 zombie processes from two parents. Load average 2.2 to 3.0 with the probe
running and nothing else of ours.

## Revision and harness

- Code: `f67d202d` (origin/master), a detached worktree `~/bench/jvm-flags` of
  `~/bench/laser-idn-project`.
- Harness: `probe.clj`, `run.sh`, `summarize.clj` as committed in `12fa6761`, copied
  with scp. `92095202` (12:53:48, 17 s before launch) changed only `run.sh`'s gate:
  three quiet windows instead of one, and distinct names for discarded files. The run
  used the `12fa6761` gate; the probe and the summary are the same in both. With no
  run discarded and the in-run monitor never seeing a busy JVM, the newer gate would
  have kept the same 50 runs.
- Linux-specific fix: none to the files. The probe needs a display (JavaFX's
  `GtkApplication` throws `Unable to open DISPLAY` without one), so the run was
  launched with `DISPLAY=:0` in its environment.
- Launch: `setsid nohup env DISPLAY=:0 PATH=~/opt/jdk-25/bin:~/opt/clojure/bin:$PATH ./run.sh linux`.
  Schedule is the same as the Mac's (the `BENCH_PLAN_ONLY=1` output's md5 matches;
  mawk on Linux, BSD awk on the Mac). 5 arms × {n12, n200} × 5 reps, seed 42, 15 s
  warm, 60 s measured.

## Gate log

| time | event |
|---|---|
| 12:54:15 | waiting: another agent's frame-gen-jitter benchmark JVM at 270 % |
| 12:58:35 | quiet after 260 s; tuned-n12-r1, base-n12-r1, base-n200-r1 ran |
| 13:04:12 | waiting: the same agent's next run at 110 % (its `pull_run.sh` series, then two 600 s runs) |
| 14:09:17 | quiet after 3905 s; the remaining 47 runs ran back to back |
| 15:36:31 | all runs done |

No discarded runs, none `:ok? false`, and the probe's own `other-busy-jvms` check found
none at the start or end of any run. The long timing suite (`suite-linux.out`) had
already printed SUITE-DONE before the first wait ended.

## Summary (`summarize.clj`)

50 runs; not ok: none; a busy JVM in the probe's own ps check at start or end: none

### n12 (60 s measured, 15 s warm)

| metric | base (5) | fixed4g (5) | pretouch (5) | tuned (5) | pause10 (5) |
|---|---|---|---|---|---|
| ticks/s | 60.0 (60.0–60.0) | 59.9 (59.8–60.0) | 59.9 (59.8–59.9) | 59.9 (59.8–59.9) | 60.0 (60.0–60.0) |
| tick p50 ms | 1.81 (1.78–1.83) | 1.82 (0.95–1.83) | 1.81 (1.04–1.88) | 1.77 (1.12–1.86) | 1.78 (1.77–1.85) |
| tick p99 ms | 3.37 (3.31–3.42) | 4.09 (2.69–4.37) | 3.41 (3.12–3.64) | 3.32 (3.15–3.57) | 3.39 (3.28–3.56) |
| tick p99.9 ms | 4.80 (3.92–8.49) | 5.50 (4.15–9.43) | 4.58 (4.49–6.05) | 4.42 (4.02–4.82) | 5.33 (4.79–6.00) |
| tick max ms | 20.8 (4.57–25.6) | 59.1 (43.9–126.8) | 78.7 (42.5–120.1) | 59.1 (48.0–114.8) | 11.2 (8.91–23.8) |
| gap p50 ms | 16.7 (16.7–16.7) | 16.7 (16.7–16.7) | 16.7 (16.7–16.7) | 16.7 (16.7–16.7) | 16.7 (16.7–16.7) |
| gap p99 ms | 16.9 (16.9–16.9) | 16.9 (16.9–16.9) | 16.9 (16.9–16.9) | 16.9 (16.9–16.9) | 16.9 (16.9–16.9) |
| gap p99.9 ms | 22.1 (18.5–23.5) | 18.2 (17.0–18.6) | 18.0 (17.5–18.3) | 18.1 (17.1–18.4) | 17.2 (17.0–21.0) |
| gap max ms | 25.3 (20.1–26.0) | 75.9 (60.7–143.7) | 95.4 (59.3–136.9) | 76.0 (64.8–131.6) | 20.9 (18.7–23.9) |
| late >20 ms | 4 (1–6) | 2 (2–2) | 2 (2–3) | 2 (2–2) | 1 (0–4) |
| late >33.3 ms | 0 (0–0) | 2 (2–2) | 2 (2–2) | 2 (2–2) | 0 (0–0) |
| send fps min | 60.0 (60.0–60.0) | 59.9 (59.8–60.0) | 59.9 (59.9–59.9) | 59.9 (59.8–59.9) | 60.0 (60.0–60.0) |
| send fps median | 60.0 (60.0–60.0) | 59.9 (59.9–60.0) | 59.9 (59.9–59.9) | 59.9 (59.8–60.0) | 60.0 (60.0–60.0) |
| engine p95 µs | 572.7 (560.5–600.5) | 555.3 (538.2–582.2) | 573.4 (536.2–586.9) | 535.5 (498.5–570.3) | 577.3 (553.8–602.5) |
| engine max µs | 1330 (931.4–5395) | 1063 (815.2–1148) | 1191 (838.3–1264) | 1185 (1052–1555) | 10061 (6350–11615) |
| GC young | 20 (19–28) | 2 (2–2) | 2 (2–2) | 2 (2–2) | 21 (18–25) |
| GC mixed | 0 (0–0) | 0 (0–0) | 0 (0–0) | 0 (0–0) | 4 (0–10) |
| GC full | 0 (0–0) | 0 (0–0) | 0 (0–0) | 0 (0–0) | 0 (0–0) |
| GC remark+cleanup | 0 (0–0) | 0 (0–0) | 0 (0–0) | 0 (0–0) | 18 (0–24) |
| GC pause total ms | 203.3 (196.1–213.4) | 101.5 (87.9–163.3) | 137.1 (77.3–158.1) | 101.7 (82.4–216.1) | 223.3 (144.3–273.8) |
| GC pause max ms | 22.8 (17.2–23.2) | 56.6 (45.4–124.6) | 76.0 (40.4–114.5) | 56.5 (46.0–112.6) | 17.4 (12.4–21.0) |
| GC pauses >5 ms | 17 (15–20) | 2 (2–2) | 2 (2–2) | 2 (2–2) | 20 (12–25) |
| GC pauses >10 ms | 7 (6–8) | 2 (2–2) | 2 (2–2) | 2 (2–2) | 5 (4–6) |
| safepoint max ms | 23.3 (17.5–23.7) | 56.9 (46.1–124.8) | 76.2 (41.1–117.5) | 57.1 (46.2–112.9) | 17.6 (12.7–21.2) |
| safepoints >5 ms | 17 (15–21) | 2 (2–2) | 2 (2–2) | 2 (2–2) | 21 (14–26) |
| MXBean GC count | 20 (19–28) | 2 (2–2) | 2 (2–2) | 2 (2–2) | 46 (20–53) |
| MXBean GC ms | 201 (194–212) | 101 (88–163) | 137 (78–158) | 101 (82–216) | 221 (143–271) |
| CPU process cores | 0.50 (0.49–0.51) | 0.49 (0.33–0.52) | 0.49 (0.38–0.50) | 0.49 (0.42–0.50) | 0.51 (0.47–0.56) |
| CPU GC+JIT cores | 0.09 (0.08–0.09) | 0.08 (0.07–0.09) | 0.08 (0.07–0.10) | 0.08 (0.08–0.10) | 0.10 (0.06–0.12) |
| RSS MB | 680.1 (596.2–707.1) | 3005 (3000–3012) | 4600 (4594–4604) | 4594 (4589–4604) | 617.7 (608.7–692.6) |
| heap committed MB | 270.0 (194.0–274.0) | 4096 (4096–4096) | 4096 (4096–4096) | 4096 (4096–4096) | 194.0 (180.0–284.0) |

Δ vs base median, and how many reps beat base's median (**better**/**worse**: all or all but one rep on that side, and the arm's median outside base's whole range)

| metric | fixed4g | pretouch | tuned | pause10 |
|---|---|---|---|---|
| ticks/s | -0.08 (-0%) 0/5 **worse** | -0.15 (-0%) 0/5 **worse** | -0.12 (-0%) 0/5 **worse** | -0.00 (-0%) 1/5 |
| tick p50 ms | +0.01 (+1%) 2/5 | +0.00 (+0%) 2/5 | -0.04 (-2%) 4/5 **better** | -0.03 (-1%) 3/5 |
| tick p99 ms | +0.72 (+21%) 1/5 **worse** | +0.04 (+1%) 2/5 | -0.05 (-2%) 3/5 | +0.02 (+1%) 2/5 |
| tick p99.9 ms | +0.70 (+15%) 1/5 | -0.22 (-5%) 3/5 | -0.38 (-8%) 3/5 | +0.53 (+11%) 1/5 |
| tick max ms | +38.3 (+184%) 0/5 **worse** | +57.9 (+278%) 0/5 **worse** | +38.2 (+184%) 0/5 **worse** | -9.58 (-46%) 3/5 |
| gap p50 ms | -0.00 (-0%) | +0.00 (+0%) | -0.00 (-0%) | -0.00 (-0%) |
| gap p99 ms | -0.01 (-0%) 4/5 | -0.01 (-0%) 3/5 | +0.01 (+0%) 1/5 **worse** | +0.00 (+0%) 1/5 |
| gap p99.9 ms | -3.88 (-18%) 5/5 **better** | -4.03 (-18%) 5/5 **better** | -3.94 (-18%) 5/5 **better** | -4.86 (-22%) 5/5 **better** |
| gap max ms | +50.6 (+200%) 0/5 **worse** | +70.1 (+277%) 0/5 **worse** | +50.7 (+200%) 0/5 **worse** | -4.35 (-17%) 5/5 |
| late >20 ms | -2.00 (-50%) 5/5 | -2.00 (-50%) 5/5 | -2.00 (-50%) 5/5 | -3.00 (-75%) 4/5 |
| late >33.3 ms | +2.00 0/5 **worse** | +2.00 0/5 **worse** | +2.00 0/5 **worse** | +0.00 0/5 |
| send fps min | -0.08 (-0%) 0/5 **worse** | -0.12 (-0%) 0/5 **worse** | -0.07 (-0%) 0/5 **worse** | -0.00 (-0%) 2/5 |
| send fps median | -0.08 (-0%) 0/5 **worse** | -0.13 (-0%) 0/5 **worse** | -0.08 (-0%) 0/5 **worse** | -0.02 (-0%) 2/5 |
| engine p95 µs | -17.4 (-3%) 3/5 | +0.67 (+0%) 2/5 | -37.2 (-7%) 5/5 **better** | +4.61 (+1%) 2/5 |
| engine max µs | -266.6 (-20%) 5/5 | -138.7 (-10%) 5/5 | -144.7 (-11%) 4/5 | +8731 (+657%) 0/5 **worse** |
| GC young | -18.0 (-90%) 5/5 **better** | -18.0 (-90%) 5/5 **better** | -18.0 (-90%) 5/5 **better** | +1.00 (+5%) 1/5 |
| GC mixed | +0.00 0/5 | +0.00 0/5 | +0.00 0/5 | +4.00 0/5 **worse** |
| GC full | +0.00 0/5 | +0.00 0/5 | +0.00 0/5 | +0.00 0/5 |
| GC remark+cleanup | +0.00 0/5 | +0.00 0/5 | +0.00 0/5 | +18.0 0/5 **worse** |
| GC pause total ms | -101.9 (-50%) 5/5 **better** | -66.3 (-33%) 5/5 **better** | -101.7 (-50%) 4/5 **better** | +19.9 (+10%) 2/5 |
| GC pause max ms | +33.9 (+149%) 0/5 **worse** | +53.2 (+234%) 0/5 **worse** | +33.7 (+148%) 0/5 **worse** | -5.33 (-23%) 5/5 |
| GC pauses >5 ms | -15.0 (-88%) 5/5 **better** | -15.0 (-88%) 5/5 **better** | -15.0 (-88%) 5/5 **better** | +3.00 (+18%) 1/5 |
| GC pauses >10 ms | -5.00 (-71%) 5/5 **better** | -5.00 (-71%) 5/5 **better** | -5.00 (-71%) 5/5 **better** | -2.00 (-29%) 5/5 **better** |
| safepoint max ms | +33.6 (+144%) 0/5 **worse** | +52.9 (+227%) 0/5 **worse** | +33.8 (+145%) 0/5 **worse** | -5.73 (-25%) 5/5 |
| safepoints >5 ms | -15.0 (-88%) 5/5 **better** | -15.0 (-88%) 5/5 **better** | -15.0 (-88%) 5/5 **better** | +4.00 (+24%) 1/5 |
| MXBean GC count | -18.0 (-90%) 5/5 **better** | -18.0 (-90%) 5/5 **better** | -18.0 (-90%) 5/5 **better** | +26.0 (+130%) 0/5 **worse** |
| MXBean GC ms | -100.0 (-50%) 5/5 **better** | -64.0 (-32%) 5/5 **better** | -100.0 (-50%) 4/5 **better** | +20.0 (+10%) 2/5 |
| CPU process cores | -0.01 (-2%) 3/5 | -0.01 (-3%) 5/5 **better** | -0.02 (-4%) 5/5 **better** | +0.01 (+1%) 2/5 |
| CPU GC+JIT cores | -0.01 (-6%) 3/5 | -0.00 (-2%) 3/5 | -0.00 (-6%) 4/5 | +0.01 (+17%) 2/5 |
| RSS MB | +2325 (+342%) | +3920 (+576%) | +3914 (+576%) | -62.4 (-9%) |
| heap committed MB | +3826 (+1417%) | +3826 (+1417%) | +3826 (+1417%) | -76.0 (-28%) |

### n200 (60 s measured, 15 s warm)

| metric | base (5) | fixed4g (5) | pretouch (5) | tuned (5) | pause10 (5) |
|---|---|---|---|---|---|
| ticks/s | 59.3 (59.0–59.6) | 58.7 (58.3–59.0) | 58.9 (57.8–59.2) | 59.0 (58.5–59.1) | 59.2 (59.1–59.5) |
| tick p50 ms | 8.03 (7.77–8.51) | 7.96 (7.84–8.00) | 7.78 (7.75–8.09) | 7.87 (7.79–8.29) | 7.88 (7.83–8.19) |
| tick p99 ms | 23.5 (22.3–26.5) | 24.9 (21.8–28.9) | 25.1 (20.8–30.6) | 22.2 (21.9–27.5) | 23.5 (21.8–24.3) |
| tick p99.9 ms | 38.0 (34.4–63.1) | 60.0 (57.2–63.3) | 58.4 (55.6–61.5) | 57.9 (55.7–59.4) | 34.4 (31.9–36.2) |
| tick max ms | 72.0 (40.1–89.9) | 81.2 (62.9–106.9) | 71.1 (61.4–122.0) | 71.8 (62.8–106.9) | 55.1 (33.0–66.0) |
| gap p50 ms | 16.7 (16.7–16.7) | 16.7 (16.7–16.7) | 16.7 (16.7–16.7) | 16.7 (16.7–16.7) | 16.7 (16.7–16.7) |
| gap p99 ms | 23.7 (22.3–26.6) | 27.8 (22.1–45.0) | 25.6 (20.9–47.3) | 23.1 (22.5–28.1) | 23.6 (22.0–24.3) |
| gap p99.9 ms | 54.8 (51.3–79.8) | 76.7 (74.1–80.2) | 75.2 (72.3–78.3) | 74.6 (72.7–76.2) | 52.0 (48.0–53.0) |
| gap max ms | 88.8 (56.8–106.6) | 97.9 (79.8–123.8) | 87.8 (78.1–138.8) | 88.5 (79.6–123.6) | 72.1 (49.8–82.8) |
| late >20 ms | 84 (75–93) | 82 (65–116) | 74 (40–145) | 60 (54–102) | 72 (53–82) |
| late >33.3 ms | 17 (12–25) | 30 (22–37) | 25 (18–54) | 22 (20–35) | 19 (11–23) |
| send fps min | 59.0 (58.5–59.4) | 58.6 (58.4–59.0) | 58.9 (57.8–59.2) | 59.0 (58.5–59.1) | 59.2 (58.9–59.4) |
| send fps median | 59.0 (58.6–59.5) | 58.7 (58.5–59.1) | 58.9 (57.8–59.2) | 59.0 (58.6–59.2) | 59.2 (59.0–59.5) |
| engine p95 µs | 360.4 (158.0–589.8) | 375.0 (142.8–744.9) | 564.3 (153.2–608.1) | 417.9 (367.9–778.4) | 410.9 (141.9–728.8) |
| engine max µs | 1136 (645.5–1549) | 1407 (579.4–2195) | 1212 (855.9–1664) | 1382 (943.1–1868) | 951.1 (709.2–1281) |
| GC young | 109 (105–118) | 19 (19–19) | 20 (19–20) | 20 (20–20) | 46 (40–52) |
| GC mixed | 0 (0–0) | 0 (0–0) | 0 (0–0) | 0 (0–0) | 0 (0–0) |
| GC full | 0 (0–0) | 0 (0–0) | 0 (0–0) | 0 (0–0) | 0 (0–0) |
| GC remark+cleanup | 0 (0–0) | 0 (0–0) | 0 (0–0) | 0 (0–0) | 0 (0–0) |
| GC pause total ms | 1186 (873.6–1266) | 555.4 (508.5–654.1) | 536.4 (510.9–622.8) | 537.5 (514.7–591.0) | 418.6 (386.5–487.7) |
| GC pause max ms | 36.3 (17.9–45.3) | 63.2 (51.1–85.1) | 60.7 (49.9–100.5) | 58.1 (54.0–90.4) | 26.0 (13.7–29.8) |
| GC pauses >5 ms | 109 (105–118) | 19 (19–19) | 20 (19–20) | 20 (20–20) | 46 (40–52) |
| GC pauses >10 ms | 34 (15–97) | 13 (12–15) | 12 (11–14) | 14 (11–15) | 11 (6–13) |
| safepoint max ms | 39.8 (18.2–60.8) | 64.6 (53.4–88.6) | 62.1 (51.5–105.6) | 59.6 (55.4–94.1) | 26.4 (13.9–30.1) |
| safepoints >5 ms | 109 (105–118) | 19 (19–19) | 20 (19–20) | 20 (20–20) | 46 (40–52) |
| MXBean GC count | 109 (105–118) | 19 (19–19) | 20 (19–20) | 20 (20–20) | 46 (40–52) |
| MXBean GC ms | 1182 (866–1262) | 555 (508–653) | 535 (510–622) | 537 (514–590) | 417 (385–486) |
| CPU process cores | 2.48 (2.47–2.57) | 2.40 (2.38–2.43) | 2.35 (2.31–2.47) | 2.36 (2.34–2.43) | 2.40 (2.39–2.48) |
| CPU GC+JIT cores | 0.20 (0.16–0.21) | 0.13 (0.13–0.15) | 0.13 (0.13–0.15) | 0.13 (0.12–0.14) | 0.12 (0.11–0.13) |
| RSS MB | 1255 (1201–1278) | 3174 (3158–3186) | 4647 (4644–4661) | 4668 (4644–4684) | 2791 (2532–2844) |
| heap committed MB | 780.0 (712.0–794.0) | 4096 (4096–4096) | 4096 (4096–4096) | 4096 (4096–4096) | 2804 (2552–2852) |

Δ vs base median, and how many reps beat base's median (**better**/**worse**: all or all but one rep on that side, and the arm's median outside base's whole range)

| metric | fixed4g | pretouch | tuned | pause10 |
|---|---|---|---|---|
| ticks/s | -0.63 (-1%) 0/5 **worse** | -0.43 (-1%) 0/5 **worse** | -0.28 (-0%) 0/5 **worse** | -0.05 (-0%) 2/5 |
| tick p50 ms | -0.07 (-1%) 5/5 | -0.25 (-3%) 4/5 | -0.16 (-2%) 4/5 | -0.15 (-2%) 4/5 |
| tick p99 ms | +1.40 (+6%) 1/5 | +1.63 (+7%) 2/5 | -1.22 (-5%) 3/5 | +0.07 (+0%) 2/5 |
| tick p99.9 ms | +22.0 (+58%) 0/5 | +20.4 (+54%) 0/5 | +19.8 (+52%) 0/5 | -3.61 (-9%) 5/5 |
| tick max ms | +9.14 (+13%) 1/5 | -0.97 (-1%) 3/5 | -0.24 (-0%) 3/5 | -17.0 (-24%) 5/5 |
| gap p50 ms | +0.00 (+0%) | +0.00 (+0%) | -0.00 (-0%) | -0.00 (-0%) |
| gap p99 ms | +4.13 (+17%) 1/5 **worse** | +1.95 (+8%) 2/5 | -0.54 (-2%) 3/5 | -0.11 (-0%) 3/5 |
| gap p99.9 ms | +21.9 (+40%) 0/5 | +20.4 (+37%) 0/5 | +19.8 (+36%) 0/5 | -2.78 (-5%) 5/5 |
| gap max ms | +9.14 (+10%) 1/5 | -0.98 (-1%) 3/5 | -0.25 (-0%) 3/5 | -16.7 (-19%) 5/5 |
| late >20 ms | -2.00 (-2%) 3/5 | -10.0 (-12%) 3/5 | -24.0 (-29%) 4/5 **better** | -12.0 (-14%) 5/5 **better** |
| late >33.3 ms | +13.0 (+76%) 0/5 **worse** | +8.00 (+47%) 0/5 | +5.00 (+29%) 0/5 | +2.00 (+12%) 2/5 |
| send fps min | -0.37 (-1%) 1/5 | -0.10 (-0%) 2/5 | -0.02 (-0%) 2/5 | +0.23 (+0%) 4/5 |
| send fps median | -0.38 (-1%) 1/5 | -0.10 (-0%) 2/5 | -0.02 (-0%) 2/5 | +0.20 (+0%) 4/5 |
| engine p95 µs | +14.6 (+4%) 2/5 | +203.9 (+57%) 1/5 | +57.4 (+16%) 0/5 | +50.5 (+14%) 2/5 |
| engine max µs | +271.6 (+24%) 2/5 | +75.9 (+7%) 2/5 | +246.4 (+22%) 2/5 | -184.6 (-16%) 3/5 |
| GC young | -90.0 (-83%) 5/5 **better** | -89.0 (-82%) 5/5 **better** | -89.0 (-82%) 5/5 **better** | -63.0 (-58%) 5/5 **better** |
| GC mixed | +0.00 0/5 | +0.00 0/5 | +0.00 0/5 | +0.00 0/5 |
| GC full | +0.00 0/5 | +0.00 0/5 | +0.00 0/5 | +0.00 0/5 |
| GC remark+cleanup | +0.00 0/5 | +0.00 0/5 | +0.00 0/5 | +0.00 0/5 |
| GC pause total ms | -630.4 (-53%) 5/5 **better** | -649.4 (-55%) 5/5 **better** | -648.3 (-55%) 5/5 **better** | -767.2 (-65%) 5/5 **better** |
| GC pause max ms | +26.9 (+74%) 0/5 **worse** | +24.4 (+67%) 0/5 **worse** | +21.8 (+60%) 0/5 **worse** | -10.3 (-28%) 5/5 |
| GC pauses >5 ms | -90.0 (-83%) 5/5 **better** | -89.0 (-82%) 5/5 **better** | -89.0 (-82%) 5/5 **better** | -63.0 (-58%) 5/5 **better** |
| GC pauses >10 ms | -21.0 (-62%) 5/5 **better** | -22.0 (-65%) 5/5 **better** | -20.0 (-59%) 5/5 **better** | -23.0 (-68%) 5/5 **better** |
| safepoint max ms | +24.8 (+62%) 0/5 **worse** | +22.3 (+56%) 0/5 **worse** | +19.8 (+50%) 0/5 | -13.4 (-34%) 5/5 |
| safepoints >5 ms | -90.0 (-83%) 5/5 **better** | -89.0 (-82%) 5/5 **better** | -89.0 (-82%) 5/5 **better** | -63.0 (-58%) 5/5 **better** |
| MXBean GC count | -90.0 (-83%) 5/5 **better** | -89.0 (-82%) 5/5 **better** | -89.0 (-82%) 5/5 **better** | -63.0 (-58%) 5/5 **better** |
| MXBean GC ms | -627.0 (-53%) 5/5 **better** | -647.0 (-55%) 5/5 **better** | -645.0 (-55%) 5/5 **better** | -765.0 (-65%) 5/5 **better** |
| CPU process cores | -0.08 (-3%) 5/5 **better** | -0.14 (-6%) 5/5 **better** | -0.12 (-5%) 5/5 **better** | -0.08 (-3%) 5/5 **better** |
| CPU GC+JIT cores | -0.06 (-33%) 5/5 **better** | -0.06 (-32%) 5/5 **better** | -0.07 (-36%) 5/5 **better** | -0.07 (-37%) 5/5 **better** |
| RSS MB | +1919 (+153%) | +3392 (+270%) | +3413 (+272%) | +1536 (+122%) |
| heap committed MB | +3316 (+425%) | +3316 (+425%) | +3316 (+425%) | +2024 (+259%) |

## Why the 4 GB arms miss frames

With `-Xms4g`, G1 sizes eden at about 1,200 regions of 2 MB (2.4 GB). At n12 that
fills about once every 45 s, so the measured minute sees 2 young pauses instead of 20;
each copies 50+ MB of survivors and takes 45 to 125 ms (`pretouch-n12-r2`: GC(9)
`2456M->53M`, Evacuate Collection Set 55 ms, User 0.42 s, Sys 0.01 s, Real 0.06 s).
Sys time stays low, so this is copying work, not paging or swap. Each such pause is a
missed frame: late >33.3 ms goes from 0 (base, every rep) to 2 (every rep of all
three 4 GB arms). At n200 the same holds at scale: about 19 pauses of 50 to 100 ms in
place of 109 of 5 to 45 ms; total pause time halves, but the worst pauses grow by 60
to 75 % and late >33.3 ms goes up (base 17, fixed4g 30, pretouch 25, tuned 22, all
5 reps of fixed4g above base's median).

`pause10` keeps the heap small at n12 (194 MB committed) and runs concurrent cycles
all through the minute (18 remark and cleanup pauses, 4 mixed); at n200 G1 grows the
heap to 2.8 GB to meet the goal and halves the young pause count.

## Verdict per flag (Linux)

Judged against base's rep-to-rep range: a gain counts only where all or all but one
rep beat base's median on both workloads.

| arm | tick stability | GC | CPU | memory | verdict |
|---|---|---|---|---|---|
| `fixed4g` | **worse**: worst gap ×3 at n12 (25 → 76 ms), +2 missed frames/min at n12 and +13 at n200 (0/5 reps beat base); ticks/s -1 % at n200 | count -85 %, total -50 %, max pause ×1.5 to ×2.5 | -3 % at n200 (5/5), none at n12 | RSS +2 GB | **worse** |
| `pretouch` | **worse**, as fixed4g (worst gap 95 ms at n12) | as fixed4g | -3 % n12, -6 % n200 (5/5) | RSS 4.6 GB | **worse** (a small, consistent CPU gain does not pay for the missed frames) |
| `tuned` | **worse**: same 2 missed frames/min at n12; late >20 ms -29 % at n200 (4/5) but late >33 ms +5 (0/5) | as fixed4g; IHOP/reserve never came into play (no mixed or full GC) | -4 % n12, -5 % n200 (5/5) | RSS 4.6 GB | **worse** |
| `pause10` | **small gain**: worst gap -17 % n12 and -19 % n200, gap p99.9 -22 % and -5 %, late >20 ms down, all 5/5 on both; late >33 ms no difference (0 vs 0, 19 vs 17) | n200: total -65 %, max -28 % (5/5); n12: max -23 % (5/5), total and count no better, plus constant concurrent cycles | -3 % at n200 (5/5), none at n12 | n200 heap grows to 2.8 GB (RSS +1.5 GB) | **small consistent gain on tick tails**; one cost: an engine's worst frame-and-send time goes from 1.3 ms to 10 ms at n12 (0/5 beat base), not enough to make a tick late |

None of the heap-size flags buys stability here: a bigger eden trades many short
pauses for a few long ones, and on this 4-core box the long ones are whole missed
frames. `MaxGCPauseMillis=10` is the only arm that improves the tick tail on both
workloads; its gains are 5 to 20 %, not large.

## Oddities

- The probe JVMs ran at nice 12 under system76-scheduler, as did the background
  services; nothing was reniced by hand.
- `pause10` at n12: the engine max (10 ms in every rep, base 1.3 ms) is the one
  metric where it is clearly worse; the GC log shows remark and cleanup pauses
  under 5 ms, so the 10 ms is likely an engine thread descheduled while concurrent
  mark threads run on the 8 hardware threads. Not checked further.
- Swap held 4 to 5 GB of other processes' pages throughout; no run showed paging in
  its GC `Sys` times.
