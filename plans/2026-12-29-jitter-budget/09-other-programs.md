# 09: keeping other programs off the lasers on a Mac: yes, with real-time priority from inside the app

**Status:** Reference (2026-12-29, 18:12 to 20:35). M1 (4 P + 4 E cores), macOS 27.2, JDK 27, ZGC, host `daa9b9f58`. FB4: simulated devices on loopback, lead 20. IDN: the app itself to a local receiver, 4 lasers. No real DAC. Nothing in `src/` or in the system settings was changed.

## Answer
- **Yes. The app can do it alone, with no admin rights.** Put the show clock and the engine threads in macOS's real-time class, the one audio apps use, and lift the app's other threads above normal.
- **In 67 heavy bursts at 16 lasers** the worst FB4 used fell from 995 ms to **15.5 ms**. The median burst fell from 256 to 3.0 ms (contacts-like) and from 24.5 to 3.2 ms (Spotlight-like).
- **IDN needs it as much.** Today a burst makes it 34-185 ms late (median); with the fix, 2 ms.
- **It also removes most of the delays at garbage collections.** Outside the bursts, FB4 episodes of 8 ms or more fell from 432 to 6 in 10 min.
- **Raise the whole app, not only the senders.** With only the senders raised, a sender still waited up to 56 ms for an ordinary-priority thread of our own.
- **E-STOP gets faster under load,** not slower (§4).
- **No OS mode does this.** Low Power Mode, Focus and the rest don't stop these bursts, or can't be relied on to (§5).

## 1. Why a "background" sync can delay us
The question was fair: at priority 4 it can't. **Measured** with small test threads under set loads, 12 bursts of 1 s each, 8 busy threads:

| Load's priority | Ordinary thread (31), worst wake | Real-time thread, worst wake |
|---|---|---|
| 4 (background) | 1.7 ms | at most 0.1 ms |
| 20 (utility) | 10.6 | at most 0.1 |
| 31 (ordinary) | 11-13 | at most 0.1 |
| 31, with 32 threads | 33-67 | at most 0.1 |
| 47 (app in front) | **827** | at most 0.1 |

- **The sync doesn't stay at 4.** I caught a real one at 18:58:30 (Measured, 50 ms samples). `contactsd` spent 64 % of its CPU time at 31, our level, and 28 % at 4. Messages was at 31 for 97 %; in smaller bursts it ran at 47. In another burst `contactsd` was at 37 for 41 %.
- **Likely reason (Read, fits what I saw):** when an app waits on a daemon, macOS lends the daemon a higher priority (`thep_promote_above_task`, XNU `thread_policy.c`).
- **Spotlight is partly different.** Its workers (`mdworker_shared`) ran at 4 for about 90 % of their time, and at 31 for a moment. About 14 start at once. In the saved 63.6 ms case the P cores were idle, while our threads queued on the full E cores. So that one is core choice as well as priority. Guess: the workers' moment at 31, at their start, is what blocks us.
- **Nothing else showed up:** no page-ins at the worst moments, and WindowServer wasn't among the top users.
- **Why priority isn't absolute (Read, XNU `sched_clutch.c`):** macOS shares CPU between classes by deadline. An ordinary thread may be kept waiting 75 ms or more; a front app's class has a target of 0. Real-time threads skip that queue.

## 2. What the app can do itself

| Means | Beats a burst? | Notes |
|---|---|---|
| **Real-time class** (`thread_policy_set`, time constraint) | **Yes** | Priority 97, above every app and WindowServer (79). Wakes within 0.1 ms, with no timer slack |
| **Importance +15 on other threads** (same call) | Mostly | Takes a thread from 31 to 46; works with the app in front or not |
| Fixed priority 47 (`pthread_setschedparam`) | Yes, in the small tests | Worst wake 1.1 ms. Not tried in the app |
| QoS user-interactive | Partly | Only for a real app in front (below) |
| Audio workgroup | Not tested | It coordinates threads that are already real-time |
| `beginActivity`, latency-critical; App Nap | No (Read) | Stops naps, sleep and timer slack; gives no priority. The installer already sets `NSAppSleepDisabled` |
| Game Mode | Not tested | Needs a game category or `LSSupportsGameMode`, and full screen. Apple only says it lowers background work |
| `setpriority`, `taskpolicy` | No | Raising needs root; `taskpolicy` mostly lowers |

- **QoS has a trap (Measured, and Read in `task_policy.c`).** From a program started in a shell, the call reports success and the thread stays at 31. It reaches 46-47 only once the process has an app's role. The earlier Mac QoS runs were started from a shell, so they probably ran at 31 (I didn't read their priority). My runs set the role first.
- **Overrunning:** the kernel's source demotes a real-time thread after 1 s of work with no wait. I spun one for 1.5 s and saw no demotion. Our ticks take a few ms.
- **From Java 27 (Measured, a 40-line test):** the same foreign-function API as `common/process_priority.clj`, with `Linker.nativeLinker().defaultLookup()` and no library of our own.
  - Each clock or engine thread calls `thread_policy_set(mach_thread_self(), 2, {period 16.7 ms, computation 5 ms, constraint 10 ms, 1}, 4)`. Times are in `mach_timebase_info` units.
  - For the rest: `task_threads`, then `thread_policy_set(thread, 3, {15}, 1)` on each. The JVM starts compiler threads later, so repeat it; my runs did so every second.

## 3. The test
- **Load:** seeded 1 s bursts, 5-9 s apart, alternating two kinds. *Contacts-like:* 5 threads at 37, 2 at 31, 2 at 47, 4 at 4. *Spotlight-like:* 14 processes, at 31 for 60 ms and then at 4.
- **How real is it?** Spotlight-like matches: worst 73.5 ms, against 63.6 for the real one. Contacts-like is **harsher**: median 256 ms, against 105 for the worst real one.
- **Runs:** two of 5 min an arm, interleaved, priorities set after the warm-up. "All raised" is real-time senders plus +15 on the rest.
- **Not a quiet Mac:** other sessions ran tests, Blender and ffmpeg. From about 19:08 they kept nearly all 8 cores busy. Each arm has one run in that state, or close to it, except that both all-raised IDN runs were busy (5.5 and 7.7 cores).

**Worst in each burst, ms (FB4: used; IDN: lateness)**

| | Bursts | Contacts-like, median / 90 % / max | Spotlight-like, median / 90 % / max | Bursts of 15 ms or more |
|---|---|---|---|---|
| FB4 16, as today | 59 | 256 / 551 / 995 | 24.5 / 39.1 / 73.5 | 58 |
| FB4 16, QoS | 68 | 6.7 / 20.7 / 61.4 | 4.8 / 9.3 / 21.0 | 7 |
| FB4 16, senders real-time | 69 | 6.2 / 14.8 / 58.7 | 3.6 / 4.7 / 11.7 | 4 |
| **FB4 16, all raised** | 67 | **3.0 / 3.8 / 6.2** | **3.2 / 7.8 / 15.5** | **1** |
| IDN 4, as today | 68 | 185 / 257 / 391 | 34.3 / 50.4 / 68.9 | 68 |
| IDN 4, QoS | 55 | 2.4 / 7.0 / 9.8 | 2.6 / 6.3 / 50.4 | 1 |
| **IDN 4, all raised** | 63 | **2.2 / 3.7 / 12.2** | **2.0 / 6.9 / 9.9** | **0** |
| FB4 96, as today (1 run) | 29 | 824 / 966 / 992 | 43.5 / 89.8 / 101.5 | 28 |
| **FB4 96, all raised** (1 run) | 24 | **5.7 / 10.9 / 20.4** | **6.9 / 15.3 / 21.6** | 3 |

- **Between bursts, both runs together:** FB4 16 had 432 episodes of 8 ms or more as today (86 of 15 ms or more), and 6 and 0 with all raised.
- **Typical use falls too:** median FB4 used 4.1-4.2 ms to 2.2. Our threads ran on P cores for 91-95 % of their CPU time, against 29 and 57 % today.
- **Why senders alone aren't enough:** in the worst cases the send itself took 56 ms, waiting for a lock its own network thread shares (Guess from the code: that thread was off the CPU while holding it). One JVM pause took 211 ms.
- **What is left:** nearly all of it is at collection starts. The worst with all raised was one IDN moment outside a burst: **41.7 ms**, in the render, during a collection, with 7.7 cores of other work.

## 4. Risks, measured
- **Compiler:** not starved. It used 0-2 ms/s in FB4 bursts at 16 lasers with all raised (18-20 as today) and 8-19 on IDN (17 as today). The setting went on after the warm-up; **from a cold start is untested**, and that is where older runs starved it.
- **Our real-time load:** clock and engines together used 0.27 of a core at 16 lasers and 1.2 at 96. A real-time thread stuck in a loop would hog a core, so keep the class to these threads.
- **E-STOP under load, IDN app:** time until the UI thread has the press, during bursts. This is a harmless stand-in event every 250 ms, not a real press or the time to dark.

| | Presses | Median / 99 % / max, ms | Over 100 ms |
|---|---|---|---|
| As today | 380 | 0.3 / 664 / 958 | 11.6 % |
| QoS on senders | 753 | 0.1 / 573 / 824 | 5.7 % |
| **All raised** | 602 | **0.0 / 15 / 87** | **0** |

The probe waits for each press to finish, so the slow arms are understated.

## 5. What the user can do to the OS

| Step | What it really stops | Admin? | Realistic? |
|---|---|---|---|
| **Quit Messages, Phone, FindMy, Contacts, Photos** | The apps that took part in the worst bursts. Daemons may still sync | No | Yes |
| **Separate show account, no Apple Account; log out of the other** | Contacts, Messages and iCloud sync: `contactsd` runs per user (Measured) | To create it | Yes, the best one |
| Spotlight: add the disk to Search Privacy ([Apple](https://support.apple.com/guide/mac-help/prevent-spotlight-searches-specific-folders-mchl1bb43b84/mac)) | Indexing of that disk | Not checked | Yes |
| `mdutil -i off` | The same | `sudo` | For technicians |
| iCloud sync switches | Each service switched off | Not checked | The account is simpler |
| Going offline | New sync traffic. Not Spotlight; the laser network must stay up | No | Partly: Wi-Fi off, cable on |
| Low Power Mode | Apple promises only lower energy use ([Apple](https://support.apple.com/en-us/101613)). Users report slower iCloud sync. P cores ran at 88 % speed on an [M1 Pro](https://eclecticlight.co/2021/12/08/do-m1-pro-and-max-cpus-run-slower-on-battery/) | Not checked | **No:** it slows us |
| High Power Mode | Nothing; it lets fans run faster, on some Pro, Max and Studio models | Not checked | No |
| Focus | Notifications only ([Apple](https://support.apple.com/guide/mac-help/change-focus-settings-mchlff5da36d/mac)) | No | For pop-ups only |
| Background App Refresh | Guess: an iPhone setting; the Mac's nearest is the background list in Login Items | - | No |
| `caffeinate` | Sleep only (Read: its manual) | No | Doesn't help here |

I tested none of these, since that would change settings.

**Windows:** the shipped above-normal class does this job: 1 of 48 bursts of 8 ms or more, against 47 of 47 (`docs/PROCESS_PRIORITY.md`). **Linux:** an ordinary user can't raise itself unless the system allows it. RealtimeKit, where installed, grants real-time up to 20 and nice down to -15, if the program caps its real-time run length ([README](https://github.com/heftig/rtkit/blob/master/README), [defaults](https://github.com/heftig/rtkit/blob/master/rtkit-daemon.c)). Otherwise an admin sets a cgroup weight or `limits.conf`. The `linux` agent is measuring there.

## 6. Recommendation, ranked
**Build into the app**
1. **Real-time clock and engine threads, plus +15 on every other thread, after the warm-up.** Evidence: §3 and §4. Each engine thread sets itself when it starts, so a reconnect gets it too. If macOS refuses, log it and run as today.
2. **`-XX:-ZProactive`** (02-mac.md, 08): fewer collections, and what is left is at collections. The two together are untested.
3. **Say in the log, and perhaps the status band, whether it was granted,** as on Windows.

**"Show computer" checklist**
1. A show account with no Apple Account, and the other account logged out.
2. If not that: quit Messages, Phone, FindMy, Contacts and Photos.
3. Add the disk to Spotlight's Search Privacy; copy media well before the show.
4. Leave Low Power Mode off. No builds or renders beside a show.

**Not worth it:** QoS alone, senders alone, Game Mode, `beginActivity`, Focus, High Power Mode.

**Safety stage:** item 1 changes when threads run, not what they do. The safety zone stays last before the driver, and going dark on failure is unchanged. E-STOP reached the UI thread sooner in every measure above. BLACKOUT takes the same path to the UI thread (Guess: the same gain).

## 7. The buffer each would allow on a Mac

| | FB3/FB4 lead | IDN receiver |
|---|---|---|
| As today, everyday Mac | None that is sensible (worst 995 here, 105 in real use) | None (391 here) |
| As today, checklist followed | 30 ms (02-mac.md) | 20 ms |
| QoS alone | None proven: 61 ms at worst | None proven: 73 ms at worst |
| **All raised, everyday Mac** | **30 ms**; worst 15.5 at 16 lasers, 21.6 at 96 | **20 ms**, with one 41.7 ms moment in 10 min on a full machine |
| All raised and checklist | 20 ms looks possible up to 16 lasers | 15 ms looks possible |

The last row is a **Guess** until a 2-hour run on a quiet Mac. Every "all raised" figure rests on 10 min (5 at 96).

## Still open
- The priorities from a cold start; `-ZProactive` with them; fixed priority 47 in the app.
- A long quiet run, a real DAC, an Intel or newer Mac, and a real E-STOP press to dark.

**Data and scripts:** `~/scratch-otherprogs/` (`load.c`, `canary.c`, `prio.c`, `T.java`, `watch.c`, `ana.py`, `late.py`, `main.plan`, `out.noindex/`). All my loads and samplers have ended. To trigger Spotlight I wrote 150 files to `~/Documents/jitter-spotlight-test` three times, and deleted them.
