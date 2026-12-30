# Process priority

Another program's burst of CPU use can hold up the threads that send to the lasers. `laser-show.common.process-priority` puts the app first, with a namespace per system under it. `-main` calls `raise!` once, before the app starts. It needs no admin rights and no native library of ours.

| Call | Who calls it | Windows | macOS | Linux |
|---|---|---|---|---|
| `raise!` | `-main`, once | The whole process above normal | Every ordinary thread above ordinary programs, once a second for later ones | Nobody yet |
| `real-time!`, with `:clock` or `:sender` | The show clock's thread and each streaming engine's, as they start; the buffer calibration's senders and its tick thread, so it measures what a show gets | Nothing | That thread before every ordinary program's | The same, for all of them or none |
| `real-time-after!` | `start!`, with the warm-up's promise | Nothing | Nothing | `real-time!` counts once it is delivered |
| `give-way!` | The warm-up's sender threads, as they start | Nothing | That thread stays behind the app's other ones | Nothing |

The last three do nothing until `raise!` has run, so tests, `start-test!` and a REPL's `(start)` change no priority. None of the four throws: a refusal is logged and the app runs as it would without.

**On Windows and macOS the whole app rises, not only the senders.** E-STOP, the UI, MIDI input, the JIT compiler and the garbage collector keep their place beside the senders, and a sender that needs a lock one of them holds gets it sooner. It can't help when the app itself needs more CPU than the machine has.

## Windows

| Call | Effect |
|---|---|
| `SetPriorityClass`, `ABOVE_NORMAL_PRIORITY_CLASS` | The app's threads run before those of normal programs |
| `SetProcessInformation`, `ProcessPowerThrottling`, both throttles refused | Timers stay exact and the CPU stays at full speed, even if Windows would throttle a hidden window |

- **Above normal, not high or real-time,** so the desktop and audio programs still go first.

**Is it on?** The log has `Windows priority: above normal, power throttling refused` near the top. A warning there says what Windows refused; the app runs anyway. Task Manager's Details tab shows the class (Base priority column).

**Measured:** Ryzen AI 9 HX 370 laptop, Windows 11 build 26300, 96 simulated FB4s, a 20 ms lead, another program using 24 threads for about 0.2 s every 7-13 s. 2026-12-28, one laptop, no real DAC, a benchmark rather than the whole app. Other programs were open.

| | Bursts that used ≥ 8 ms of the queue | Worst in a burst | Dry queues |
|---|---|---|---|
| Normal | 47 of 47 | 31 ms | 54 in 8 min |
| Above normal, throttling refused | 1 of 48 | 11 ms | 0 in 8 min |

With throttling forced on, a typical refill used 15 ms instead of 4 and queues ran dry about 45,000 times a minute, at normal and raised priority alike. Whether Windows throttles this app's hidden window by itself is unchecked.

## macOS

| Threads | Priority | Call |
|---|---|---|
| Show clock, streaming engines, the buffer calibration's | 97, real-time: above every ordinary program and the desktop, level with other programs' real-time threads, such as audio | `thread_policy_set`, time constraint |
| The rest: UI, inputs, compiler, collector, a driver's own threads | 46, from an ordinary 31 | `thread_policy_set`, importance +15 |
| The warm-up's senders | 30 | importance -1 |

- **Only threads of the default QoS class are lifted.** The rest stay as they are: a real-time thread, one the system or a library keeps low on purpose, and one with a class of its own. The UI's thread has one: macOS runs it at 47 with the app in front and at 31 while it is hidden, and a lift would take that class for good.
- **A process that macOS holds low can't be lifted.** A launchd job, `taskpolicy -c utility` and GitHub's Mac runners are held at 20. The clock and the senders still get 97 there, and the log says the rest stay at 20. Opened from Finder or with `open`, in front or behind, and from a terminal, the app isn't held (Measured, a small test app). Held at background (`taskpolicy -b`), not even the real-time class helps; the lift takes effect once the hold ends, but the clock and the senders ask only as they start.
- **A pass takes about 0.3 ms** over 230 threads (M1), and gives back the ports and the list macOS hands over.
- **A new ordinary thread is at 31 for up to a second,** until the next pass. That includes each `output-close-<id>` thread and the shutdown hook's, so another program's burst can hold up a close.
- **The time constraint is 10 ms of work, due within 15, every 16.7.** A tick at 96 lasers takes about 3 ms, and 9 or more at times. Once a thread has used its work time, macOS lets every other real-time thread go first, so with less than a tick's length the end of a long tick would wait behind up to 96 senders. 15 stays inside the frame. It isn't a limit: a longer tick goes on.
- **A real-time thread must wait between its bits of work.** One that spun was dropped to priority 0, below everything, after about 1 s, for about 2 s (Measured). So a driver must not spin in a send (`docs/OUTPUT_DRIVERS.md` §1.4).
- **It is safe from launch.** The compiler is lifted too, and the warm-up's 96 senders give way to it. Before they did, a Stream pressed during the warm-up sometimes left the compiler half a core for 5 s.

**Is it on?** The log has `macOS priority: <n> threads above ordinary programs, later ones as they start` near the top, then `<thread> is real-time` for the clock and each laser. `ps -M <pid>` shows each thread's priority.

**Measured:** M1 (4 fast and 4 slow cores), macOS 27.2, 2026-12-29 and 30, simulated FB4s with a 20 ms lead and an IDN receiver on loopback, other sessions using 1 to 7 cores, made-up 1 s bursts every 5-9 s that are at least as hard as real syncs. No real DAC. Worst in a burst, ms, median / max:

| | Bursts | Without | With |
|---|---|---|---|
| FB4, 16 lasers: queue used | 72 each | 85 / 927 | 2.8 / 6.1 |
| FB4, 96 lasers: queue used | 36 each | 323 / 985 | 2.6 / 5.1 |
| IDN, 4 lasers: late by | 72 each | 82 / 653 | 1.4 / 13 |
| A press reaches the UI thread, in bursts | 248 and 303 presses | 3 / 757 | 0 / 41 |

Outside the bursts the worst were 15.9 ms (FB4) and 22 ms (IDN) with it.

Stream pressed 1 s into the warm-up at 96 FB4s, five starts each: every laser was lit after 4.9 to 6.7 s, against 6.7 to 11.5 without. The compiler had 3.1 to 3.6 cores in the first 2 s, against 0.2.

## Linux

| Threads | Class | Priority |
|---|---|---|
| Our watchdog | real-time, round robin | 14 |
| Show clock, the buffer calibration's tick thread | the same | 12 |
| Streaming engines | the same | 10 |
| The rest | ordinary | as the system has it |

Audio servers sit above these (PipeWire asks for 20 or more).

**Who grants it.** The kernel is asked first (`sched_setscheduler`). It says yes to members of the group `lasershow`, which the `.deb` makes ([what it grants, and how to undo it](../INSTALL.md#linux)). If it refuses, RealtimeKit is asked over D-Bus.

| | The group | RealtimeKit |
|---|---|---|
| Needs | The `.deb`, a restart | Nothing on most desktops. Not over a remote login |
| Lasers | No limit | About 17: it gives a user 25 threads, and PipeWire held 6 of them here |
| A thread that never waits | Only our watchdog acts | The kernel **kills the whole app** after 200 ms, unless one of our two guards acts first |

- **All or none.** With some threads real-time and some not, 96 lasers did worse than with none. So one refusal, or one laser too many, puts all of them back to ordinary, logged once. They are asked for again when the set of threads changes, not in a loop.
- **After the warm-up,** whether it ended, was stopped by Stream or failed: a cold tick can run for 200 ms and more.
- **The class can be taken away.** Pop!_OS's system76-scheduler sets every thread back to ordinary each minute and when another window comes to the front. The app looks once a second and asks again, at most 25 times in 21 s (RealtimeKit's rate); past that, all stay ordinary until it may ask. The `.deb` tells that scheduler to leave the app alone.

### The guards

A thread that runs about 50 ms without a wait puts them all back to ordinary, with a warning in the log. They are asked for again after 10 s (then 20, 40, up to 640), once every one of them has waited.

- **The kernel's signal, for RealtimeKit only.** With a soft `RLIMIT_RTTIME` of 50 ms the kernel sends `SIGXCPU` to the thread that ran on, 150 ms before the kill. Our handler is 52 bytes of x86-64 machine code (`handler-code` in `linux_api.clj`): count, `sched_setscheduler` this thread to ordinary, `setrlimit` the soft limit back (the kernel moves it up a second each time), return.
  - **Why no Java in it.** A signal lands between any two instructions: in compiled code, in the collector, with a lock held. An upcall assumes its thread is in native code, so from there it breaks the JVM. `sun.misc.Signal` is safe, since HotSpot's handler only posts a semaphore, but its Java part needs an ordinary thread to get the CPU, and no Java thread runs while the JVM waits for the stuck one to reach a safepoint. The study saw it take up to 147 of the 200 ms.
  - **Why this is safe.** Two raw system calls, no lock, no memory but its own page, no `errno`; the kernel saves and restores every register. It needs no `SA_SIGINFO` (it reads nothing about the signal) and has `SA_RESTART`, so a system call it lands in goes on. HotSpot doesn't use `SIGXCPU`, so there is nothing to chain and `libjsig` has no part in it.
  - If another library already handles `SIGXCPU`, on another kind of CPU, or if the limit can't be set, RealtimeKit isn't used. Each second the app checks that both still hold.
- **The watchdog thread, both ways.** Every 20 ms it compares each thread's CPU time with how often it has waited (`voluntary_ctxt_switches`). It is Java, so a collection's pause can hold it up; with RealtimeKit it is the second guard.

**Is it on?** The log has `Linux priority: <n> threads and their watchdog are real-time` once the lasers stream, and who allowed it; or a warning with why not. `ps -eLo comm,cls,rtprio | grep -E 'show-clock|streaming'` shows `RR`.

**Measured:** Pop!_OS 24.04 (kernel 7.0, 4 cores, 8 threads), 2026-12-30, through RealtimeKit, simulated FB4s with a 20 ms lead and an IDN receiver on loopback, the same seeded bursts of other programs every 5-9 s. A benchmark, no real DAC. Worst in a burst, ms, median / max:

| | Bursts | Without | With | With: bursts of 8 ms or more |
|---|---|---|---|---|
| FB4, 16 lasers: queue used | 68 each | 28 / 65 | 3.5 / 36 | 2 (62 without) |
| IDN, 4 lasers: late by | 68, and 102 with | 21 / 79 | 2.9 / 21 | 8 (50 without) |

- **All but two of those 10 bursts fell while the class was gone,** taken by system76-scheduler. Usually it is back within a second. In one IDN run RealtimeKit was killed as we asked, and the lasers stayed ordinary for its last minute; since then an unanswered ask is repeated. The two left were 13.7 ms (FB4) and 8.0 ms (IDN).
- **A stuck thread,** 90 tries with 24 busy programs beside it: the app lived every time. With both guards it was lowered 49 to 56 ms after its last wait, with the watchdog alone 59 to 83.
- **24 lasers through RealtimeKit:** refused, one warning, all ordinary for the whole run.
- **Stream pressed 1 s into the warm-up,** ten starts at 4 and 16 lasers: all real-time within 0.3 to 1.4 s of the warm-up's end, and no guard acted.
- **The watchdog costs** about 0.8 % of a core at 4 lasers (half of what it used at 10 ms a look).

**RealtimeKit wears out.** Its daemon was killed after 1554 grants, by its own 200 ms limit as far as we can tell: it is real-time only while it answers, and that time seems to add up. D-Bus starts it again at the next ask. On Pop!_OS without the `.deb`, 17 threads a minute would get there in about an hour and a half.

**Not measured:** the group's way (it needs root), so also more than 17 real-time lasers and what the kernel itself does to a thread that never waits; the exemption from system76-scheduler; a stock Ubuntu or Fedora.
