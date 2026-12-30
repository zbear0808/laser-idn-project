# Mac: a quiet Mac stays under 15 ms at 4 and 16 lasers; other programs have cost 105 ms

**Status:** Reference (2026-12-29, runs from 13:50 to 17:37). M1 (4 P + 4 E cores), macOS 27, JDK 27, ZGC, host `daa9b9f58`, add-on `6fce4e7`. FB4: simulated devices on loopback, lead 20. IDN: the app itself, sending to a receiver. All numbers are Measured unless marked. No real DAC was involved.

## Answer
- **Quiet Mac, 4 and 16 lasers:** worst FB4 used was 13.2 ms, worst IDN lateness 14.5 ms. No episode of 15 ms or more in the runs that averaged under 0.9 cores of other work. At 96 lasers the worst was 16.9 ms, when a `node` process ran.
- **Two causes explain nearly everything of 8 ms or more:**
  1. **The start of a garbage collection.** It gives the regular 8-14 ms episodes. The JVM pauses are short; our own code runs slowly just after the start, because the JVM re-patches our compiled code (§4).
  2. **Other programs.** They give every episode over 17 ms. The worst were 105 and 88 ms, both while `contactsd` and Messages synced.
- **The network isn't a cause.** Over the cable to `pop-os` for 15 min, the network stage added at most 0.9 ms.
- **Buffer that would have covered everything:** FB4 over 105 ms with other programs running, 17 ms without. IDN 15 ms, by only 0.5 ms.
- **What I'd trust for a 2-hour show:** 30 ms for FB3/FB4 and 20 ms for IDN, on a Mac that runs nothing else. No sensible buffer covers a Mac in everyday use (§5).
- **Best next step:** `-XX:-ZProactive`. IDN p99.9 fell from 9-10 ms to 2.8, and episodes of 8 ms or more from about 280 an hour to 36 (one run).

## 1. Whole runs
Used (FB4) or lateness (IDN), in ms. Episodes are per hour with 95 % Poisson intervals; late moments up to 100 ms apart, over all lasers, count as one. "Other" is the mean CPU of other programs, in cores.

| Run | min | Other | p50 / p99 / p99.9 / p99.99 / max | ≥ 8 | ≥ 10 | ≥ 15 | ≥ 20 |
|---|---|---|---|---|---|---|---|
| FB4 4, a | 15 | 1.31 | 4.0 / 5.9 / 10.8 / 35.3 / **104.9** | 672 (574-782) | 352 (282-434) | 56 (31-94) | 32 (14-63) |
| FB4 4, b | 15 | 1.04 | 4.1 / 6.0 / 10.1 / 13.8 / 46.3 | 836 (726-957) | 400 (325-487) | 24 (9-52) | 8 (1-29) |
| FB4 4, c | 15 | 0.33 | 4.0 / 5.7 / 7.8 / 11.2 / **12.6** | 216 (162-282) | 116 (78-167) | 0 (0-15) | 0 (0-15) |
| FB4 16, a | 15 | 0.37 | 4.1 / 5.7 / 6.6 / 10.2 / **13.2** | 392 (318-478) | 200 (148-264) | 0 (0-15) | 0 (0-15) |
| FB4 16, b | 15 | 1.22 | 4.1 / 5.6 / 7.1 / 10.5 / 16.6 | 400 (325-487) | 184 (135-245) | 4 (0-22) | 0 (0-15) |
| FB4 16, QoS after warm-up | 15 | 0.38 | 3.8 / 4.7 / 7.1 / 9.6 / 11.3 | 296 (232-372) | 92 (58-138) | 0 (0-15) | 0 (0-15) |
| FB4 96 | 10 | 0.39 | 3.9 / 5.3 / 5.8 / 7.7 / 16.9 | 96 (55-156) | 36 (13-78) | 6 (0-33) | 0 (0-22) |
| IDN 4, a | 15 | 0.62 | 0.8 / 2.3 / 9.7 / 12.1 / **14.5** | 276 (215-349) | 168 (121-227) | 0 (0-15) | 0 (0-15) |
| IDN 4, b | 15 | 0.76 | 0.8 / 2.3 / 8.8 / 11.1 / 12.4 | 272 (211-345) | 88 (55-133) | 0 (0-15) | 0 (0-15) |
| IDN 16 | 15 | 0.50 | 0.8 / 2.3 / 9.1 / 11.6 / 13.6 | 284 (222-358) | 140 (98-195) | 0 (0-15) | 0 (0-15) |
| **IDN 4, cable to pop-os** | 15 | 0.34 | 0.8 / 2.4 / 9.5 / 11.4 / 13.1 | 296 (232-372) | 140 (98-195) | 0 (0-15) | 0 (0-15) |
| FB4 4, `-ZProactive` | 15 | 1.20 | 4.0 / 5.7 / 6.4 / 11.3 / 87.6 | 108 (71-157) | 48 (25-84) | 8 (1-29) | 8 (1-29) |
| IDN 4, `-ZProactive` | 15 | 0.51 | 0.8 / 2.1 / 2.8 / 8.9 / 10.3 | 36 (16-68) | 12 (2-35) | 0 (0-15) | 0 (0-15) |

- **Episodes ≥ 5 ms** mean little for FB4, whose normal refill already uses 4-6 ms. For IDN: 604-624 an hour (508-730), and 56 (31-94) with `-ZProactive`.
- **Cable test:** gigabit on both ends, 216,000 packets, none lost or reordered.
- **IDN receivers on a fixed 60 Hz grid** see the same lateness: the show clock never had to move its grid.
- Run a had a false start before it: I restarted the batch twice in its first minutes. No data from those is used.

## 2. The same runs in 10 s slices, by other programs' CPU
Without the `-ZProactive` runs.

| | Other cores | Hours | p99.9 / p99.99 / max | ≥ 8 an hour | ≥ 15 | ≥ 20 |
|---|---|---|---|---|---|---|
| FB4 4 | under 0.9 | 0.58 | 8.4 / 11.4 / 63.6 * | 308 (265-357) | 3 (0-12) | 3 (0-12) |
| | 0.9-2 | 0.08 | 9.6 / 13.6 / 23.0 | 583 (429-776) | 12 (0-69) | 12 (0-69) |
| | over 2 | 0.09 | 15.2 / 42.2 / 104.9 | 2306 (2001-2644) | 191 (111-306) | 79 (32-162) |
| FB4 16 | under 0.9 | 0.27 | 6.5 / 10.0 / 13.2 | 367 (299-447) | 0 (0-14) | 0 (0-14) |
| | 0.9-2 | 0.22 | 7.3 / 10.6 / 16.6 | 428 (346-523) | 4 (0-25) | 0 (0-17) |
| FB4 96 | under 0.9 | 0.16 | 5.8 / 6.9 / 14.7 | 84 (44-143) | 0 (0-24) | 0 (0-24) |
| IDN 4 | under 0.9 | 0.34 | 9.2 / 11.9 / 14.5 | 266 (214-326) | 0 (0-11) | 0 (0-11) |
| | 0.9-2 | 0.15 | 9.2 / 11.6 / 14.4 | 293 (213-394) | 0 (0-25) | 0 (0-25) |
| IDN 16 | under 0.9 | 0.21 | 9.0 / 11.5 / 13.6 | 272 (206-354) | 0 (0-18) | 0 (0-18) |
| IDN 4, cable | under 0.9 | 0.24 | 9.5 / 11.5 / 13.1 | 306 (240-384) | 0 (0-15) | 0 (0-15) |

\* Two bursts of about a second inside otherwise quiet slices (Spotlight, 63.6 and 40.6 ms). A quiet average doesn't rule out a burst.

## 3. Causes of every episode of 8 ms or more
Without the `-ZProactive` runs. Controls are 1,500 random moments a run, away from late ones.

| Cause | FB4 episodes | worst ms | IDN episodes | worst ms |
|---|---|---|---|---|
| Collection start | 350 | 13.2 | 273 | 14.5 |
| Other programs (2 cores or more at that moment) | 312 | **104.9** | 0 | - |
| Both at once | 19 | 22.6 | 9 | 12.3 |
| Late wake, neither of the above | 11 | 12.0 | 0 | - |
| Slow frame build or send, neither of the above | 14 | 14.7 | 0 | - |
| Several small delays together | 13 | 9.9 | 0 | - |

- **Against quiet times:** in the three quietest runs at 4 and 16 lasers (FB4 4 c, FB4 16 a, the cable run), 90-100 % of episodes in quiet slices were at a collection start, against under 1 % of controls. In busy slices, 98 % of FB4 episodes had 2 or more cores of other work, against about 65 % of controls.
- **Programs in the worst moments:**

| ms | When | Program |
|---|---|---|
| 104.9, 37.3 | 13:59 | `contactsd`, Phone, Messages |
| 87.6, 35.8 | 16:58 | `contactsd`, Messages, AddressBookSourceSync |
| 63.6, 40.6, 23.0 | 13:54, 14:02, 14:11 | Spotlight (`mdworker_shared`) |
| 57.0, 46.3 | 13:52, 14:10 | other sessions' JVMs, about 6 cores |
| 16.9 / 16.6 | 15:18 / 15:40 | `node` / Messages and Spotlight |

- `contactsd` ran about hourly. Two of its four big bursts hurt. At 14:59 and 16:01 it used less CPU and nothing went over 12.4 ms.
- **How they hurt:** our threads wake late, all lasers at once. A bench thread that only sleeps 1 ms at a time woke 84-101 ms late in the two worst.
- **E cores:** not a cause by themselves. On a quiet Mac the FB4 threads mostly ran there and stayed under 13.2 ms. In busy episodes about two thirds had under half our CPU on P cores, against a quarter of controls, so they make load worse.
- **Timer coalescing:** a 1 ms sleep normally ends 0.5 ms late, and the clock wakes up to 2.5 ms late. It adds to other delays; I saw no large one from it alone.
- **Deoptimization, compiling, allocation stalls:** no episode was put down to them. FB4 at 96 lasers had allocation stalls only after the measured window, in the probe's own summing up.

## 4. Why a collection makes us late
- **Every collection does it.** All 78 in an IDN run made some packet 5 ms late or more, 69 of them 8 ms or more. Outside collections the worst packet of that run was **3.4 ms** late (6.0 in all four IDN runs).
- **Most aren't needed.** They are ZGC's "Proactive" ones: every 11.5 s in the app, 9-15 s in the FB4 probe at 4 and 16 lasers, with the heap at about 15 %. ZGC runs one when the heap has grown by a tenth of its limit and it expects to cost under 1 % (Read: OpenJDK `zDirector.cpp`, `rule_major_proactive`).
- **It isn't the GC threads taking P cores.** All 175 slow ticks I checked ran on a P core with about 6 of 8 cores idle. `ConcGCThreads=1` was no better (19 collections, median 11.6 ms against 10.2).
- **It isn't an allocation stall:** none in the app.
- **It is mostly compiled code being patched.** At each phase change ZGC re-patches every compiled method the first time it is entered, and flushes the instruction cache (Read: `zBarrierSetNMethod.cpp`).
  - A trace of 8 collections showed the show clock doing this for 239-315 methods inside one tick. That tick took 5.6-9.7 ms; a normal one takes 0.37.
  - A stack sample over two collections put about 47 ms in that patching, against 47 ms of extra tick time. About 17 of its 20 inner samples were the cache flush. Slow object loads were about 3 samples. The sample is small and slows the app, so read it as "most of it".
- **At 96 lasers it costs less** (median 6.7 ms near a collection, against 5.7 without one). Guess: many threads share the patching.

**With `-ZProactive`: rarer, hardly cheaper.**

| | Collections in 15 min | Worst near each, median / max |
|---|---|---|
| IDN, as now | 78 | 10.2 / 14.5 |
| IDN, off | 11 | 8.8 / 10.1 |
| FB4, as now | 60 | 10.0 / 12.6 |
| FB4, off | 7 | 9.7 / 11.9 |

What remains are collections the heap needs, at about 85 % full. So the flag cuts how often, not how bad: the IDN worst moved only from 12.4-14.5 to 10.3 ms, in one run.

## 5. The buffer
- **Dedicated Mac:** the eight runs with today's settings that averaged under 0.9 cores of other work come to 1.9 h. Worst 16.9 ms, no episode of 20 ms or more. That still allows up to 1.9 an hour (95 %), so 2 hours without one is likely but not shown.
- **FB3/FB4: keep lead 30.** That is 13 ms over the worst of those runs. Lead 20 leaves 3 ms.
- **IDN: 20 ms at the receiver**, 5.5 ms over the worst. 15 ms would have held in all four runs, by 0.5 ms. With `-ZProactive` 15 ms has 4.7 ms to spare, on one run.
- **Everyday Mac:** in the FB4 runs at 4 lasers, 1 h with `-ZProactive` counted, lead 30 would have run dry 8 times, 40 six times, 60 three times, 100 once. Quit Messages, Phone and Contacts, turn off Spotlight indexing, and don't build or test beside a show.
- **IDN has not been tested under heavy load here.** Its busiest 10 s had about 3 cores of other work. Its threads are ordinary ones too, so expect the same 50-100 ms moments.

## 6. What to do next, in order
1. **`-XX:-ZProactive` in the app's JVM options.** The heap then fills to about 3.5 GB before each collection. It touches no E-STOP, BLACKOUT, fail-dark or safety-stage code, and the safety zone stays last.
2. **QoS user-interactive on the show clock and engine threads, set after the warm-up.** In one run on a quiet Mac, the worst outside collections was 6.7 ms (13.0 and 16.6 in the two runs without it, both from other programs) and p99 fell from 5.7 to 4.7. It didn't starve the compiler this time. **Not tested under load**, which is where it matters; the old runs suggest it helps a lot there. No change to the safety stage.
3. **Fewer or cheaper collections:** less allocation in the render, or another collector. Not tested.

## What only hardware or more time can settle
- Whether a real FB3, FB4 or IDN DAC goes dark at these gaps: the FB4 queue here is the driver's estimate.
- A 2-hour run on a Mac with nothing else on it; QoS and `-ZProactive` together under a set load.
- Wi-Fi: not tested, because the Mac has a cable.

**Data and scripts:** `/Users/zubair/Documents/github/laser-idn-worktrees/jitter-budget-mac/` (`out.noindex/`, `bench/slices.py`, `gc_near.py`, `nm.py`, `final.py`). FB4 4 a, b, c are the tags `fb4-n4-r1x`, `-r2x`, `-r1`. I changed copies of the probe and sampler to record core numbers, thread CPU and other programs every 0.2 s. Apart from those two restarts, no run was dropped or redone.
