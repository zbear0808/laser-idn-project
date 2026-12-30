# 01: how late our sends get on Linux, and why

**Status:** Research (2026-12-29); stopped early at the owner's request, see §6. **Measured** unless marked.
**Setup:** `pop-os` (i7-7700HQ, 4C/8T, kernel 7.0, about 27 containers), JDK 27, ZGC, host `daa9b9f58`, add-on `6fce4e7`, 60 Hz. FB4 and FB3: lead 20, 30 s warm-up. IDN: loopback, 60 s warm-up, UI mounted. Raw: `~/bench/jitter/out` and `~/bench/jitter-budget/probe/runs` on the box.

## Answer

1. **At 4 to 16 lasers, late sends on Linux come from other programs.** 17 of 18 FB4 episodes of 8 ms or more had another program using at least 2 cores while our thread waited 3 ms or more for a CPU. None of 1,200 control windows did. Our own code, garbage collection and the JIT caused none of the large ones.
2. **What would have covered everything:**

| | Hours | Worst ms | Buffer that covered it |
|---|---|---|---|
| FB4, 4 and 16 lasers | 1.0 | 19.3 | 20 ms, with 0.7 ms to spare |
| FB4, 96 lasers | 0.17 | 25.1 | 26 ms |
| IDN, 4 and 16 lasers, box quiet | 0.67 | 16.9 | 17 ms |
| IDN, 4 and 16 lasers, box busy | 0.33 | 26.5 | 27 ms |

3. **What I'd trust for a 2-hour show: 30 ms at up to 16 lasers, on a computer that runs little else; 40 ms if other programs run.** That is judgement, not proof: with no episode of 20 ms in 1.0 h, the true rate can still be 3.7 an hour.
4. **15 ms isn't enough here:** 4 episodes an hour (1-10) at 4 to 16 lasers.
5. **The Mac's cause doesn't carry over.** Proactive collections hardly show on Linux, and turning them off gained nothing at 16 lasers.
6. **A late FB4 send costs twice.** The next send, about 13 ms later, starts short by 93-99 % of the same lateness (median, 4 to 96 lasers), because the driver holds back more points after a late one (§4).

## 1. Every run

Used, or IDN lateness, in ms. Episodes are late sends under 1 s apart, as counts in the run. "Others" is the mean of other programs' cores.

| Run | Min | Others | p50 | p99 | p99.9 | p99.99 | max | ≥ 5 | 8 | 10 | 15 | 20 |
|---|---|---|---|---|---|---|---|---|---|---|---|---|
| FB4 n=4, 1 | 15 | 0.59 | 2.75 | 3.35 | 4.00 | 5.70 | 16.1 | 27 | 2 | 1 | 1 | 0 |
| FB4 n=4, 2 | 15 | 0.65 | 2.82 | 3.40 | 4.39 | 6.27 | 9.1 | 43 | 2 | 0 | 0 | 0 |
| FB4 n=16, 1 | 15 | 0.53 | 2.51 | 3.16 | 3.99 | 5.85 | 14.4 | 82 | 4 | 1 | 0 | 0 |
| FB4 n=16, 2 | 15 | 0.54 | 2.52 | 3.16 | 3.96 | 5.88 | 19.3 | 76 | 10 | 5 | 3 | 0 |
| FB4 n=96 | 10 | 0.45 | 2.34 | 2.88 | 4.59 | 7.92 | 25.1 | 166 | 45 | 19 | 4 | 1 |
| FB3 n=4, `:open-dry` | 15 | 0.63 | 2.56 | 2.97 | 3.47 | 5.26 | 6.7 | 20 | 0 | 0 | 0 | 0 |
| FB4 n=16, `-ZProactive` | 15 | 0.53 | 2.55 | 3.20 | 4.31 | 6.01 | 14.1 | 131 | 7 | 2 | 0 | 0 |
| IDN n=16, 2 (clean) | 15 | 0.44 | 0.59 | 2.90 | 4.30 | 6.94 | 15.9 | 59 | 5 | 2 | 1 | 0 |
| IDN n=4, 1 (busy) | 15 | 1.15 | 0.41 | 2.32 | 4.98 | 12.0 | 16.1 | 45 | 16 | 10 | 3 | 0 |
| IDN n=4, 2 (busy) | 15 | 1.22 | 0.41 | 2.21 | 5.07 | 11.9 | 26.5 | 47 | 16 | 11 | 3 | 1 |
| IDN n=16, 1 (busy) | 15 | 1.66 | 0.59 | 3.49 | 6.79 | 14.9 | 25.9 | 104 | 39 | 22 | 8 | 3 |
| IDN n=4, `-ZProactive` (busy) | 15 | 0.68 | 0.41 | 1.88 | 3.29 | 5.84 | 13.0 | 15 | 2 | 1 | 0 | 0 |

"Busy" failed the quiet check: another session was running tests on the box. The FB3 session has no USB behind it, so it says nothing about USB transfer time.

**Episodes an hour, 95 % Poisson interval:**

| | Hours | ≥ 5 | 8 | 10 | 15 | 20 |
|---|---|---|---|---|---|---|
| FB4 n=4 | 0.50 | 140 (109-177) | 8 (2-21) | 2 (0-11) | 2 (0-11) | 0 (0-7) |
| FB4 n=16 | 0.50 | 316 (269-369) | 28 (15-47) | 12 (4-26) | 6 (1-18) | 0 (0-7) |
| FB4 n=96 | 0.17 | 996 (850-1160) | 270 (197-361) | 114 (69-178) | 24 (7-61) | 6 (0-33) |
| FB3 n=4 | 0.25 | 80 (49-124) | 0 (0-15) | 0 (0-15) | 0 (0-15) | 0 (0-15) |

**IDN, all four normal runs cut into 10 s slices** (quiet: others at 0.9 cores or less):

| | Hours | p99.9 | p99.99 | max | ≥ 5 /h | 8 /h | 10 /h | 15 /h | 20 /h |
|---|---|---|---|---|---|---|---|---|---|
| n=4 quiet | 0.33 | 2.68 | 5.17 | 15.5 | 39 (21-67) | 6 (1-22) | 3 (0-17) | 3 (0-17) | 0 (0-11) |
| n=4 busy | 0.17 | 7.40 | 15.2 | 26.5 | 474 (375-591) | 180 (121-257) | 120 (73-185) | 30 (10-70) | 6 (0-33) |
| n=16 quiet | 0.34 | 4.44 | 7.88 | 16.9 | 251 (200-310) | 27 (12-50) | 12 (3-30) | 6 (1-21) | 0 (0-11) |
| n=16 busy | 0.16 | 7.44 | 17.1 | 25.9 | 484 (383-604) | 217 (151-302) | 124 (76-192) | 43 (17-90) | 19 (4-54) |

A busy box gives 8 to 30 times as many episodes of 8 ms. The buffer depends more on what else runs than on 4 or 16 lasers.

## 2. Causes of the episodes of 8 ms or more

A new sampler read each of our threads' run-queue wait every 10 ms and every container's and service's CPU every 20 ms. "Wait" below means the thread was ready to run and had no CPU for most of the lateness (at least a third for IDN).

| Cause | FB4 4+16 (1.0 h) | worst ms | FB4 96 (0.17 h) | worst | IDN 4+16 (1.0 h) | worst |
|---|---|---|---|---|---|---|
| Wait: `paseo.service` (other agents' commands) | 7 | 19.3 | 4 | 10.8 | 49 | 26.5 |
| Wait: Docker, containerd, Telegraf, off the marks | 4 | 18.8 | 7 | 10.5 | 0 | - |
| Wait: at a 10 s mark, not the minute | 1 | 8.5 | 16 | 13.3 | 15 | 21.3 |
| Wait: at the minute mark (Sonarr, Jellyfin, Docker) | 2 | 9.7 | 10 | 25.1 | 6 | 25.9 |
| Wait: another single program (InfluxDB, rustdesk, ...) | 3 | 10.3 | 4 | 16.9 | 4 | 9.5 |
| Wait, with others under 1 core | 0 | - | 1 | 9.9 | 0 | - |
| Not mostly wait | 1 | 9.1 | 3 | 8.5 | 2 | 8.6 |
| **All** | **18** | | **45** | | **76** | |

- **The odd one at 4 lasers (9.1 ms)** came with a 3.2 ms safepoint as a proactive collection began. It is the only episode at 4 to 16 FB4 lasers during a collection.
- **Against control windows** (300 random moments a run, more than 1 s from any episode). The test: others at 2 cores or more *and* our thread waiting 3 ms or more.

| | Episodes that meet it | Controls that meet it |
|---|---|---|
| FB4 4+16 | 17 of 18 | 0 of 1,200 |
| FB4 96 | 23 of 45 | 0 of 300 |
| IDN 4+16 | 73 of 76 | 10 of 1,200 |

- **At 96 lasers** we use about 2.5 cores ourselves, so 1 to 2 cores of others are enough to make threads wait.
- **Where the wait lands:** for FB4, on the wake or inside the send. For IDN, 76 % of the extra time is the sender thread waking late, 17 % the render (clean n=16 run, 5 episodes).
- **Deoptimization:** near 1 of 18, 45 and 76 at most (0, 1 and 2). **Major page faults:** none at any episode.
- **The 4.2-minute period** in the old traced IDN runs: no sign of it in the clean n=16 run, whose 5 episodes are 71, 274, 91 and 84 s apart. One run is thin evidence.

## 3. Garbage collection and `-XX:-ZProactive`

Worst send at each collection, against 1,500 random windows of the same length:

| Run | Major | Median worst, at / random | ≥ 5 ms, at / random | ≥ 8 ms | Minor | ≥ 5 | ≥ 8 |
|---|---|---|---|---|---|---|---|
| FB4 n=4, 1 | 51 | 3.8 / 3.3 | 2 % / 0.9 % | 0 | 0 | - | - |
| FB4 n=4, 2 | 50 | 4.4 / 3.3 | 20 % / 1.7 % | 1 | 0 | - | - |
| FB4 n=16, 1 and 2 | 87 | 3.4 / 3.1 | 3 % / 3 % | 0 | 6 | 1 | 0 |
| FB4 n=96 | 9 | 4.9 / 3.9 | 44 % / 21 % | 1 | 115 | 42 | 9 |
| IDN n=16, clean | 35 | 2.7 / 2.8 | 9 % / 3 % | 1 | 2 | 0 | 0 |
| **FB4 n=16, flag off** | **1** | 4.6 / 3.2 | 0 | 0 | **27** | 2 | 0 |
| **IDN n=4, flag off** | **1** | 1.4 / 1.5 | 0 | 0 | **12** | 0 | 0 |

- **A collection adds about 0.3 to 1 ms here,** not the 4-11 ms seen on the Mac.
- **The flag does what it says:** 87 major collections in two runs became 1 in one run, with 27 minor ones instead of 3 a run. The minor ones were no later than chance.
- **It didn't help at 16 lasers:** 28 episodes of 8 ms an hour (11-58) with it off, 28 (15-47) with it on. The IDN run with it off is too busy and too short to compare.
- At 96 lasers minor collections run about every 5 s, and 8 % of them had a send of 8 ms, against 2.5 % by chance. They add to the lateness there.

## 4. The late send that costs twice

- **Measured:** after a send over about 2.8 ms late, the next one on that laser starts with 93-99 % of the same shortfall (median; 9, 17, 41 and 679 late sends in four runs). About a third of the time the second one uses more than the first.
- **Cause (Read):** `pacing.clj:221-231` lets the driver hold back up to the points the host asked for. After a late wake that number is larger, so more of the refill stays in the driver.
- **Effect:** a second delay within about 15 ms adds to the first. One 10.5 ms moment became 16.0 that way.
- **Proposal:** hold back no more than in a normal refill. It changes only how much of a sanitized frame is written now or 13 ms later. E-STOP, going dark on failure and the safety stage's place keep their order, but points already written can't be replaced, so up to that many more play after E-STOP. It needs its own test.

## 5. The buffer

- **How 30 ms was reached (Guess):** the 18 FB4 episodes at 4 to 16 lasers exceed 8 ms by 3.3 ms on average. A simple exponential tail then gives about 0.5 an hour over 20 ms, 0.1 over 25 and 0.02 over 30: roughly a 5 % chance in a 2-hour show at 30 ms. `07-tail.md` explains why such a tail is probably too kind.
- **At 96 lasers I wouldn't name a buffer** from 10 minutes. Older 2-hour data reached 198 ms.
- **A show computer without Docker, agents and media servers should do better,** but that wasn't measured.
- **IDN:** this is the lateness a receiver's buffer must absorb, on loopback. Whether a real DAC's buffer can do so is in `05-idn-device.md`.
- **Cost:** FB3 and FB4 can't drop what is queued, so each extra ms of lead is up to 1 ms more light after E-STOP or BLACKOUT.

## 6. Not run, and cautions

- **Not run:** a clean IDN n=4 run (both tries were busy), a third IDN n=4, IDN with a flight recording, a second `-ZProactive` run of either kind, and a cgroup CPU weight.
- **Real-time priority: untested.** rtkit, a normal desktop service, grants it without root on this box. My one try reached only the show clock, not the sender threads, because of a thread-name mistake of mine. That run was also busy; it had 2 episodes of 8 ms or more, the worst 28.4 ms at a 10 s mark, and is in no table. Since waiting for a CPU is the cause, this is the first mitigation I'd test.
- **Selection:** the FB4 and FB3 runs had to pass a quiet check (others under 0.9 cores on average, 1.6 in the worst 10 s). Only that real-time try failed it, so the FB4 figures describe a fairly quiet box.
- **My own footprint:** two samplers ran beside every run (about 0.1 cores, **Guess** for the pair). I tested rtkit for about a second during FB4 n=16 run 1. Setting up at 13:43 may have spoiled one try of the cipher batch, which that batch redid.
- **"Used" is the driver's estimate** of the queue. What an FB3 or FB4 shows when it runs dry needs hardware.
