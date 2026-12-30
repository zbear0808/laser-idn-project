# 10: should Linux and Windows get the Mac's priority fix? Linux yes, with a guard; Windows no more than it has

**Status:** Reference (2026-12-29 21:48 to 12-30 00:36). Nothing in `src/` or in any system setting was changed; no `sudo`. No real DAC.
**Linux:** `pop-os`, i7-7700HQ (4C/8T), kernel 7.0, JDK 27, host `daa9b9f58`, simulated FB4s at lead 20, IDN on loopback. **Windows:** `zulaptop`, Ryzen AI 9 HX 370, 24 threads, Windows 11.

## Answer
| | Build it? | What |
|---|---|---|
| **Linux, up to 18 lasers** | **Yes** | Real-time show clock and senders, after the warm-up, with a guard against the kernel's kill. In 68 bursts at 16 FB4s the worst used fell from **82.0 to 5.5 ms**; IDN at 4 lasers from 82.4 to 3.4 |
| **Linux, more than 18** | **Not through rtkit** | It gave 19 of our 97 threads the class. In one of two runs at 96 lasers the kernel **killed the whole app** 2 s into the measured part |
| Linux, lifting the rest of the app | No | rtkit can't (25 threads a user), and the senders didn't need it |
| **Windows** | **No, keep what ships** | MMCSS, High class and higher thread priority were no better in about 122 bursts each |

**The danger on Linux is real, not theoretical.** rtkit only serves a process that lets the kernel kill it when one real-time thread computes for 200 ms without waiting. That would stop every laser at once, so the guard in §4 is part of the feature, not an extra.

## 1. What a Linux desktop app can get
| Means | Root? | Verdict |
|---|---|---|
| **rtkit, real-time** (D-Bus) | No | **Works.** Priority up to 20, 25 threads a user, 25 requests in 20 s. Needs a hard `RLIMIT_RTTIME` of 200 ms or less ([source](https://github.com/heftig/rtkit/blob/master/rtkit-daemon.c)) |
| rtkit, nice down to -15 | No | **No help** (Measured, §2): nice only counts inside our own cgroup |
| Portal `Realtime` | No | Same thing: "does not bypass any limitations that RealtimeKit imposes" (its interface file). Only useful inside Flatpak |
| systemd user scope, `CPUWeight=10000` | No | **Hardly helps** (Measured, §2). It also can't outrank system services such as Docker: that split is above the user's own tree |
| **`limits.d` file with `rtprio`** | Once, at install | Same real-time class, with **no kill and no 25-thread cap**. Needs a new login |
| uclamp | - | Steers CPU frequency and core choice, not who runs first ([kernel](https://docs.kernel.org/scheduler/sched-util-clamp.html)) |
| sched_ext | Yes | Replaces the whole system's scheduler. Not for an app |
| `SCHED_DEADLINE` | Yes | The kernel refuses it to ordinary users (`sched/syscalls.c`) |
| Autogroup | - | Groups by session, so nice counts even less. Off on Pop!_OS |

- **Who ships rtkit (Read):** Fedora's PipeWire requires it. Debian's recommends it, so apt installs it, and Ubuntu gets it that way. Arch has it as optional, and NixOS leaves it off. Our `.deb` could depend on it.
- **rtkit's canary:** if ordinary threads get no CPU for about 10 s, it takes the class from every thread it raised and refuses for 5 min. We never saw it act.
- **From Java 27 (Measured):** `libsystemd.so.0` through the foreign-function API, `sd_bus_open_system` and `sd_bus_call_method`. It worked first time, 4-12 ms a thread, no library of our own.
- **Pop!_OS undoes the grant.** Its `system76-scheduler` sets every thread of every process back to ordinary each minute, and by its source also when the window in front changes. Measured: gone 38 s after the grant. This may be why the earlier try (01 §6) seemed to miss the senders (Guess).
  - My runs avoided it by starting the app under a process named `chrt`, which its config exempts.
  - The app would have to ask again when it loses the class, or the `.deb` would add an exemption file in `/etc/system76-scheduler/process-scheduler/`.

## 2. Measured on Linux
**Load:** seeded bursts 5-9 s apart in another cgroup, alternating *short* (8 processes, 0.1 CPU-s each) and *long* (14 processes, 18 threads, 1 s). Long ones are like a compile and harsher than most real ones. Two 5 min runs an arm, interleaved, except IDN "real-time" and "weight", one each. Each second I read every clock and sender thread's policy from the kernel: right in every second of every run below.

**Worst in each burst, ms (FB4: used; IDN: lateness)**

| | Bursts | Short, median / max | Long, median / 90 % / max | 8 ms or more | 15 or more |
|---|---|---|---|---|---|
| FB4 16, as today | 68 | 13.6 / 30.5 | 36.2 / 56.5 / 82.0 | 60 | 47 |
| FB4 16, weight 10000 | 68 | 9.7 / 43.1 | 32.6 / 58.2 / 74.2 | 53 | 41 |
| **FB4 16, real-time** | 68 | **3.5 / 3.6** | **3.6 / 4.0 / 5.5** | **0** | **0** |
| FB4 16, real-time and weight | 68 | 3.3 / 3.8 | 3.5 / 4.6 / 5.1 | 0 | 0 |
| IDN 4, as today | 68 | 9.0 / 26.1 | 25.3 / 52.5 / 82.4 | 53 | 34 |
| IDN 4, weight 10000 | 34 | 7.3 / 28.0 | 20.2 / 39.9 / 49.0 | 23 | 13 |
| **IDN 4, real-time** | 34 | **2.5 / 3.1** | **2.8 / 3.1 / 3.2** | **0** | **0** |
| IDN 4, real-time and weight | 68 | 2.6 / 3.2 | 2.8 / 3.2 / 3.4 | 0 | 0 |

- **Between bursts:** IDN had 50 episodes of 8 ms or more as today, and none in the three real-time runs. FB4 had 3 as today and 1 in the four real-time runs (8.5 ms).
- **nice, in a small test** (8 threads waking every 16.7 ms, 7 long bursts an arm; median / max of the worst wake): as today 28.0 / 41.4 ms, nice -15 34.2 / 41.1, weight 16.5 / 31.6, both 24.2 / 29.3, real-time 0.0 / 0.0.
- **Compiler and GC weren't starved.** At 16 FB4s in bursts the compiler used 4-16 ms/s with real-time and 38-39 as today; GC 5-50 and 5-41. On IDN the compiler used 66-99 against 41-62. All of this is after a warm-up.
- **Our real-time load:** about 0.4-0.5 of a core at 16 lasers, 0.1 at 4 IDN, 2.2 at 96.

**The stand-in press** (IDN app, during bursts; time until the UI thread has it):

| | Presses | Median / 99 % / max, ms |
|---|---|---|
| As today | 153 | 5.1 / 82 / 148 |
| Real-time | 79 | 3.4 / 70 / 78 |
| Real-time and weight | 164 | 2.4 / 48 / 52 |

So E-STOP doesn't get slower. The weight may help it a little; the samples are too small to be sure.

**96 lasers**

| | Worst in a burst, median short / long | Max |
|---|---|---|
| As today (34 bursts) | 30.9 / 57.1 | 118.7 |
| Clock and 18 senders real-time, 78 refused | 44.5 / 63.1 | 246.0 |
| The same again | **killed (exit 137)** before the first burst | - |

- The middle row is unfair to real-time: my script kept asking for the 78 refused threads each second, which used CPU. I fixed that for the third run, which died.
- **The kill:** the show clock had used all of the last two 100 ms samples without a wait. It normally needs about 57 % of a core at 96 lasers. In the run before, it had also filled two samples in a row and lived. At 16 lasers and on IDN it never filled one.
- **From a cold start it would be worse:** saved Linux runs have single ticks of 0.7-2.4 s at 64 and 96 lasers.

## 3. Windows
| 96 FB4s, 4 min a run, 2 runs an arm, a burst every 3-5 s | Bursts | 8 ms or more | 15 or more | Worst in a burst |
|---|---|---|---|---|
| **As shipped** (above normal, no throttling) | 122 | 5 | 1 | 15.7 |
| The same, thread priority 10 on clock and senders | 122 | 7 | 0 | 9.2 |
| High class instead | 121 | 2 | 0 | 9.5 |
| Shipped plus MMCSS "Pro Audio" | 123 | 9 | 1 | 39.2 |

- **The differences are within chance**, and the laptop was in use, most in the second thread-priority run.
- **The "1 of 48" in `docs/PROCESS_PRIORITY.md` was a lucky sample.** With these runs and win-bench's two 13 min ones, it is 17 of 328 (5 %), worst 15.7 ms. Against 47 of 47 without it, it still does the job.
- **MMCSS takes at most 32 threads a process:** 32 granted, 65 refused, as [Steinberg](https://helpcenter.steinberg.de/hc/es/articles/32034811600658-Windows-10-audio-dropouts-on-multi-core-CPU-setups) says. It also drops threads that use up their share to priority 1-7 ([Microsoft](https://learn.microsoft.com/en-us/windows/win32/procthread/multimedia-class-scheduler-service)), and it would put us level with audio programs.
- **High class:** Microsoft says to use it "with care", for threads that work briefly. It would put our compiler and GC above other show software. Not worth it for no clear gain.
- **What is left isn't priority.** One shipped run had a 237 ms stall outside a burst, while our own process was charged about 20 cores of CPU: our threads were running, but slowly. Cause unknown.
- **Not measured:** E-STOP on Windows, 16 lasers, and a real audio or MIDI program beside us.

## 4. What to build on Linux
It fits the shape the `mac-priority` branch has: `raise!` once, `real-time!` from each clock and sender thread. About 120-150 lines in `process_priority.clj` (Guess, from my 40-line Java test), plus tests.

1. **Ask the kernel first** (`sched_setscheduler`, round robin, priority 10, clock 12), as rtkit's README advises. It works where an admin has allowed it, with no kill limit.
2. **If refused, ask rtkit,** but only when the clock and every sender fit in what it will give. PipeWire held 6 of the 25 here, which left 19. If they don't fit, stay as today.
3. **Only after the warm-up,** unlike on the Mac. A cold tick can pass 200 ms.
4. **The guard, required with rtkit.** Set the soft limit to 50 ms and the hard one to 200. At 50 ms the kernel sends `SIGXCPU`; the app's handler puts its real-time threads back to ordinary and logs it.
   - **Without a handler** the test program died. **With it,** it lived in all 33 tries with a thread stuck in a loop, 30 of them under heavy load. It usually acted at 54-83 ms, but once at 109 and once at **147 ms**, so the margin can shrink to 53 ms.
   - **A second guard** is worth adding: a real-time thread above the others that checks every 20 ms. In 21 tries, 20 of them under load, it acted at 62-81 ms.
   - An audio library loaded into our process could reset the soft limit (Guess, from PipeWire's code), which is one more reason for the second guard.
5. **Check once a second** that the threads still have the class, and ask again, at most 25 times in 20 s.
6. **Say in the log what was granted.**

- **When it's refused** (no rtkit, over the limit, a remote login): log it and run as today.
- **A thread stuck in a loop:** with the guard it becomes ordinary, as today. With the `limits.d` way nothing is killed; by default the kernel keeps 5 % of each core for ordinary threads.
- **Safety stage:** unchanged. This moves when threads run, not what they do; the safety zone stays last and a failure still goes dark.
- **If the kill did happen,** no dark frame would be sent. An FB3 or FB4 runs dry, and what it then shows is unknown (00 §3). An IDN receiver repeats the last picture for about 1 s.

**A decision for the owner: should the `.deb` install a `limits.d` file?** It is the better way on a show computer: no kill, no thread cap, so 96 lasers could have it too (untested). PipeWire's package already ships one, for a group. The price: whoever it names can run any program in the real-time class, and it needs a new login. It would go in through `packaging/linux/postinst`, about 10 lines.

## 5. The buffer it would allow on Linux
| | FB3, FB4, up to 16 lasers | IDN |
|---|---|---|
| As today | 30 ms on a quiet computer; none is safe beside heavy work (82 here) | 0 extra: a late frame is a stutter (05) |
| **Real-time** | **20 ms**; the worst in 20 min was 8.5 | 0 extra; worst 3.6 in 15 min |

15 ms looks possible. It needs a 2-hour run and a real device first. At 96 lasers: no change. Windows: no change.

## 6. Not settled
- Real-time at 96 lasers through `limits.d`, and any run over 5 min.
- The whole feature inside the app: losing and regaining the class on Pop!_OS, and a stock Ubuntu or Fedora.
- A real E-STOP press to dark under load.
- "Others" ranged from 0.4 to 3.5 cores between bursts, because other sessions used the box. The busiest real-time FB4 run had 2.7 and still held.

**Data and scripts:** `~/scratch-priolw/` on the Mac (`linux/`, `win/`, `out/`), `pop-os:~/bench/prio-lw/`. My folder on the laptop is deleted, and all my loads have ended.
