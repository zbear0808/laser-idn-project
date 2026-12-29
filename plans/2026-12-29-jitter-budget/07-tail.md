# 07: from measured lateness to a buffer size

**Status:** Research (2026-12-29). Scripts and outputs: `/tmp/jitter-tail/` (§6). Every figure is **Measured** from saved runs unless marked. No new benchmark was run.

## Answer

1. **We can defend a buffer to about one dry moment an hour, and no better.** Each laser count has at most 2.7 hours of data, and the current code has 0.2 to 0.35 h per count. "Under 1 per 10 shows" needs about 60 clean hours (3 / 0.05 per hour); "per 100 shows" needs about 600. Every number for those two below is extrapolation.
2. **For 4 to 48 lasers on Linux, 30 ms is a reasonable default, not a proven one.** Current code, 0.85 h: worst 15.9 ms, nothing over 20 ms, which still allows 4.3 an hour. The simple tail puts 1 per show at 20 ms, 1 per 10 shows at 27 and 1 per 100 at 34.
3. **15 ms is not defensible, even at 4 to 48 lasers:** 3 episodes in 0.85 h, 3.5 an hour (0.7-10.3), so about 7 a show.
4. **At 96 and 128 lasers no buffer up to 60 ms is enough on that laptop:** 1 and 7 dry moments an hour at 60 ms (old code). Fix the cause instead.
5. **The calibration rule often suggests too little.** After a 10-minute test at 64 lasers, a 2-hour show had a 32 % chance of a dry moment. **Two obvious fixes: never suggest under 30 ms, and keep learning from real shows** (§3).
6. **IDN: a deeper DAC buffer may not help at all** if the DAC follows our timestamps, because we stamp each packet when we send it (§5).

## Data and method

- **Episode:** sends that used at least the threshold, under 1 s apart. Counted again at each threshold. Intervals are exact 95 % Poisson.
- **My counts match `08-skeptic.md`** at 64, 96 and 128 lasers.
- **`pop-os` runs include its own once-a-minute job.** A show computer wouldn't have that job, but may have others.
- **The Mac runs had 3.4-6.1 cores of other work,** so they say nothing about a quiet Mac.
- Pull runs only keep sends that used 8 ms or more, so 5 ms can't be counted as episodes. In the new runs, 8-9 % of seconds had a send of 5 ms or more at 4-48 lasers, and 34 % at 96.
- **IDN lateness:** each packet's time against a 60 Hz grid, drift removed, the earliest 2 % as on time, first 30 s left out.

## 1. Episodes per hour (95 % interval)

| Pool | Hours | 8 ms | 10 | 12 | 15 | 20 | 25 | 30 | 40 | worst |
|---|---|---|---|---|---|---|---|---|---|---|
| Linux new, 4 | 0.30 | 13 (4-34) | 10 (2-29) | 6.7 (0.8-24) | 3.3 (0.1-19) | 0 (0-12) | 0 | 0 | 0 | 15.9 |
| Linux new, 16 | 0.35 | 40 (22-67) | 23 (10-45) | 20 (8-41) | 5.7 (0.7-21) | 0 (0-11) | 0 | 0 | 0 | 15.6 |
| Linux new, 48 | 0.20 | 25 (8-58) | 0 (0-18) | 0 | 0 | 0 | 0 | 0 | 0 | 9.4 |
| **Linux new, 4-48 together** | 0.85 | 27 (17-41) | 13 (6-23) | 11 (5-20) | 3.5 (0.7-10) | 0 (0-4.3) | 0 | 0 | 0 | 15.9 |
| Linux new, 96 | 0.27 | 326 (261-402) | 169 (123-226) | 116 (79-165) | 64 (37-102) | 11 (2-33) | 0 (0-14) | 0 | 0 | 24.6 |
| Linux new, 96, 120 Hz clock | 0.13 | 405 (304-528) | 225 (152-321) | 82 (41-148) | 52 (21-108) | 15 (2-54) | 7.5 (0.2-42) | 7.5 (0.2-42) | 0 (0-28) | 36.6 |
| Linux old, 64 | 2.00 | 61 (51-73) | 24 (17-31) | 12 (8-18) | 5.0 (2.4-9.2) | 3.0 (1.1-6.5) | 1.0 (0.1-3.6) | 0 (0-1.8) | 0 (0-1.8) | 27.2 |
| Linux old, 96 | 2.00 | 306 (283-332) | 140 (125-158) | 79 (67-92) | 37 (29-46) | 19 (13-26) | 12 (7-17) | 9.0 (5-14) | 3.0 (1.1-6.5) | 198 |
| Linux old, 128 | 2.00 | 858 (818-900) | 614 (581-650) | 420 (393-449) | 255 (234-279) | 113 (99-129) | 61 (51-73) | 35 (27-44) | 17 (11-23) | 171 |
| Linux IDN, 4, at the send | 1.83 | 92 (79-107) | 40 (31-50) | 19 (13-27) | 9.8 (6-16) | 5.5 (2.6-10) | 2.2 (0.6-5.6) | 1.6 (0.3-4.8) | 0.5 (0-3.0) | 42.1 |
| Linux IDN, 4, at the receiver | 1.83 | 392 (364-422) | 167 (149-187) | 70 (58-83) | 23 (17-32) | 10 (6-16) | 4.4 (1.9-8.6) | 2.2 (0.6-5.6) | 0.5 (0-3.0) | 42.1 |
| Mac old, 64, busy | 0.17 | * | * | * | 1,086 | 786 | 534 | 384 (296-490) | 252 (182-341) | 137 |
| Mac old, 96, busy | 0.50 | * | * | * | 914 | 820 | 680 | 570 (506-640) | 370 (319-427) | 228 |
| Mac old, 96, busy, QoS, after minute 1 | 0.45 | 442 | 186 | 107 | 71 (49-100) | 36 (20-58) | 27 (14-47) | 27 (14-47) | 18 (8-35) | 83 |

\* So frequent that episodes run into each other: 88-95 % of seconds had a send of 8 ms or more.

- **IDN at 5 ms:** 581 an hour at the send, 939 at the receiver.
- **At 60 ms:** 96 old 1.0 (0.1-3.6), 128 old 7.0 (3.8-12), Mac 96 154. IDN had none (0-2.0).
- **New against old code at 96:** no difference shown. The new runs' lower worst (25 against 198 ms) is what 16 minutes against 2 hours would give. The 198 ms run may have hit a bug that is since fixed (`edf8dcd6`); that is a **Guess**.
- **Leaving out the minute job** (−0.3 to +0.6 s of each minute): at 20 ms, 64 lasers fall from 3.0 to 0.5 an hour, 96 from 18.5 to 7.1, 128 from 113 to 70. IDN barely moves (10.4 to 9.4), so its lateness has other causes.
- **Virtual threads (old code)** are in `rates.txt`; laser counts there are invalid, as the id is a carrier thread's.

**One laser or many?** Both, and it changes with size (old code, 96 lasers): at 8 ms, 184 of 613 episodes hit one laser; at 20 ms, 4 of 37, median 6 lasers; at 40 ms, none of 6. At 64 lasers, 4 of the 6 episodes over 20 ms hit one laser. With 4 IDN lasers, all four are usually hit together from 25-30 ms up.

## 2. Tail model: buffer for a wished rate

Peaks over a threshold, one peak per episode. Two tails: **exponential** (simple) and **generalised Pareto** (GPD, which lets the data choose a heavier tail). Intervals come from resampling whole runs, or episodes where a pool has under 4 runs.

| Pool (threshold) | Peaks | Tail | 1 per show (2 h) | 1 per 10 shows | 1 per 100 shows |
|---|---|---|---|---|---|
| Linux new, 4-48 (8 ms) | 23 | exp | 20 (15-25) | 27 (19-36) | 34 (23-46) |
| | | GPD | 16 (14-25) | 17 (15-78) | 17 (15-270) |
| Linux old, 64 (10) | 47 | exp | 24 (19-30) | 32 (25-42) | 41 (30-54) |
| | | GPD | 30 (20-53) | 66 (26-336) | 150 (29-2,138) |
| Linux old, 96 (15) | 73 | exp | 65 (44-101) | 91 (60-147) | 118 (75-193) |
| | | GPD | 101 (47-280) | 294 (64-2,405) | 860 (73-…) |
| Linux old, 128 (20) | 226 | exp | 77 (62-95) | 101 (81-127) | 126 (99-159) |
| | | GPD | 132 (68-248) | 293 (92-906) | 653 (117-…) |
| Linux IDN at the receiver, 4 (15) | 43 | exp | 38 (30-46) | 52 (40-65) | 66 (49-84) |
| | | GPD | 44 (32-102) | 75 (39-931) | 126 (41-…) |
| Linux new, 96 (10) | 45 | exp | 35 (25-43) | 44 (31-57) | 54 (37-70) |

- **Where the data ends:** a pool of H hours can't show anything rarer than 1 per H hours. So the "1 per show" column is at the edge of the data for the 2-hour pools and already beyond it for all new-code pools. **The other two columns are extrapolation everywhere.**
- **The exponential is probably too kind.** With low thresholds the GPD's shape is 0.4-0.5 at 64 and 96, which is a heavy tail, and its interval excludes 0. A few events (198, 171 ms) are of another kind from the rest, and no smooth curve predicts those.
- **The GPD's upper ends mean "unknown",** not "buy 2 seconds of buffer".
- **The model assumes episodes are independent and a show is like the test.** The minute job breaks the first a little; other programs on a show computer can break the second completely.
- **A busy Mac:** 180-200 ms for 1 per show at 96 lasers. That is not a buffer size; it means the Mac was overloaded.

## 3. The calibration rule, tested

The rule as built (`lead_advice.clj` in the calibration worktree, **Read**): worst + max(5, worst/2), up to a multiple of 5, held to 15-60. The plan file still says margin 10 and least 30. I used each 10-minute stretch as the test and the pool's other stretches as the shows. "Too little" means the rest had 1 or more dry moments per 2 hours.

| Pool | Suggests, median (range) | Too little | Dry moments per 2 h | Chance a show has one |
|---|---|---|---|---|
| Linux old, 64 | 32 (15-45) | 33 % | 1.8 | 32 % |
| Linux old, 96 | 60 (35-60), 75 % at the cap | 100 % | 3.5 | 89 % |
| Linux old, 128 | 60 (55-60), 92 % at the cap | 100 % | 14 | 100 % |
| IDN at the receiver, 4 | 45 (30-60) | 36 % | 1.3 | 34 % |
| Linux new, 4-48 (ten separate minutes) | 25 (15-25) | 8 % | 0.7 | 8 % |
| Mac old, 96, busy | 60, always at the cap | 100 % | 308 | 100 % |

**Why it fails:** a 2-hour show is 12 times as long as the test, so if all stretches are alike, the show's worst beats the test's worst 12 times in 13. The margin has to do all the work.

| Change | 64 lasers: too little | IDN, 4 | Linux new, 4-48 | Cost |
|---|---|---|---|---|
| As built | 33 % | 36 % | 8 % | |
| Least 20 | 33 % | 36 % | 0 % | |
| **Least 30** | **0 %** | 36 % | 0 % | up to 15 ms more delay on a quiet computer |
| Twice the worst, 15-60 | 17 % | 18 % | 0 % | median 42 and 60 ms |
| A 30-minute test, same rule | 2 % | 2 % | – | 20 more minutes; median 40 and 55 ms |
| A Gumbel fit to the minute maxima | 33 % | 27 % | 8 % | complexity, no clear gain |

Read the zeros with care: the shows come from the same 2 hours, whose worst at 64 was 27 ms, so any buffer of 30 scores 0 %.

**What I would do:**
1. **Least 30**, and let people type less if they accept the risk.
2. **Keep the record running during real shows.** The app already keeps each send's queue and time. Saving this computer's worst, with the hours watched and the laser count, turns every show into test time. If shows are alike, the chance that the next 2 h beat the record is 2 / (hours + 2): 92 % after 10 minutes, 50 % after 2 h, 5 % after 38 h.
3. **Say it on the card in words:** "ran dry 0 times in 11 hours at 30 ms" is honest; "you need 25 ms" after 10 minutes is not.
4. **At the cap, say so clearly.** At 96+ lasers, 60 ms looks like an answer and isn't one.

**Safety:** none of this moves a stage or changes going dark on failure. FB3 and FB4 can't drop what is queued, so each extra ms of buffer is up to 1 ms more light after E-STOP or BLACKOUT. Least 30 means up to 15 ms more than a 15 ms suggestion, and the same as today's default.

## 4. What a dry moment looks like

"At once" is lasers dark at the same instant. Dark time is what was used minus the buffer, for the episode's worst laser.

| Pool, buffer | Episodes | Dark ms: median / 90 % / worst | At once: median / most |
|---|---|---|---|
| Linux old, 64, 20 ms | 6 | 4.4 / 6.2 / 7.2 | 1 / 3 |
| Linux old, 96, 20 ms | 37 | 9.4 / 27 / 178 | 4 / 96 |
| Linux old, 96, 30 ms | 18 | 6.8 / 31 / 168 | 3 / 95 |
| Linux old, 128, 30 ms | 70 | 8.6 / 43 / 141 | 4 / 122 |
| Linux new, 4-48, 15 ms | 3 | under 1 each | 1 / 1 |
| Linux new, 96, 20 ms | 3 | 1.8 / 4.1 / 4.6 | 1 / 5 |
| IDN at the receiver, 4, 20 ms | 19 | 4.0 / 15 / 22 | 3 / 4 |
| Mac old, 96, busy, 30 ms | 285 | 16 / 49 / 198 | 6 / 96 |

- **The usual one is short:** 4-10 ms, less than one 16.7 ms picture, on a few lasers.
- **The rare one is a blackout:** all 96 lasers dark for up to 0.17 s at once. In that episode one laser's gaps add up to 0.36 s at a 30 ms buffer.
- **"Dark" is the driver's estimate.** The clock stops when the send returns, so some gaps are overstated. What a dry FB3, FB4 or IDN DAC draws (dark, or a held point) is unknown: **only hardware can tell.**

## 5. IDN: two warnings

- **A buffer can't hide a late tick from a DAC that follows timestamps.** `idn/driver.clj:133` stamps each packet with the time it is sent, not its place on the 60 Hz grid (**Read**). If we send 30 ms late, the packet says "30 ms later", and the DAC has nothing for that gap however deep its buffer is. A DAC that plays packets back to back is covered as in §1. Which one real DACs do needs hardware; `05-idn-device.md` covers the device side. Stamping the grid time would let a buffer work; it leaves the safety stage and E-STOP alone, and needs its own review.
- **The nine traced runs in `latency-tracing/keep` were much worse:** gaps between packets up to 62-99 ms, in 3 hours. I left them out, as only summaries were kept. Late ticks return at about 1.8, 6.0, 10.2 and 14.4 minutes in run after run, so the cause is inside the program, about every 4.2 minutes. The soaks, without the Flight Recorder, don't show it. The recorder rotating its file would fit (**Guess**). **Test:** one 15-minute run with and one without it. If it also happens without, it dwarfs everything else for IDN.

## 6. Scripts, for the new runs

In `/tmp/jitter-tail/`, usage at the top of each: `rates.py` (§1, §4), `tail.py` (§2), `rule.py` (§3), `top.py` (the worst moments and when). `load.py` reads the files.

```
nice -n 19 /usr/bin/python3 rates.py --pull "linux new2=DIR:TAGREGEX"
nice -n 19 /usr/bin/python3 tail.py  --idn  "linux idn2=DIR:TAGREGEX" --skip 60
```

- `--pull` needs `<tag>.outliers.tsv` and `<tag>.window`, with `n<lasers>` in the tag. `--idn` needs `<tag>-arrivals.bin` or `<tag>-sends.bin`, and `n` comes from the file.
- `--off-minute` is for `pop-os` only, until it is rebooted. On the Mac, run through `taskpolicy -b` while anything is being timed.
- `rule.py` needs runs of 10 minutes or more. **Most useful next: long runs at 16-48 lasers on current code.** Six clean hours without a dry moment would show under 1 per show; 0.85 h can't.
