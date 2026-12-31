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

Audio servers normally sit above these (PipeWire is at 20 through RealtimeKit). For a member of our group PipeWire asks the kernel instead, which gives it the group's 14: level with our watchdog, still above the clock.

**Who grants it.** The kernel is asked first (`sched_setscheduler`). It says yes to members of the group `lasershow`, which the `.deb` makes ([what it grants, and how to undo it](../INSTALL.md#linux)). If it refuses, RealtimeKit is asked over D-Bus.

| | The group | RealtimeKit |
|---|---|---|
| Needs | The `.deb`, a restart | Nothing on most desktops. Not over a remote login |
| Lasers | As many as leave half of the computer free (below) | About 17: it gives a user 25 threads, and PipeWire held 6 of them here |
| A thread that never waits | Our watchdog acts | The kernel **kills the whole app** after 200 ms, unless one of our two guards acts first |

- **All or none.** With some threads real-time and some not, 96 lasers did worse than with none. So one refusal, or one laser too many, puts all of them back to ordinary, logged once with the reason.
- **Asked again after a refusal:** after 21 s, then every 5 minutes, and at once when there are fewer threads. RealtimeKit has half a second to answer. RealtimeKit's rate limit counts per user, so an app closed and opened again within 20 s is refused at first. With no answer, first within a second. Over 25 threads RealtimeKit isn't asked until there are fewer.
- **After the warm-up,** whether it ended, was stopped by Stream or failed: a cold tick can run for 200 ms and more.
- **The class can be taken away.** Pop!_OS's system76-scheduler sets every thread back to ordinary each minute and when another window comes to the front. The app looks once a second and asks again, at most 25 times in 21 s (RealtimeKit's rate); past that, all stay ordinary until it may ask. The `.deb` tells that scheduler to leave the app alone.

### The guards

Every 20 ms the watchdog asks the kernel which of our threads are real-time, whoever raised them, and lowers any that shouldn't be. A **strike** puts all of them back to ordinary, with a warning in the log:

- a thread ran on without a wait: 50 ms where the kernel's signal acts, 70 to about 100 where only the watchdog does; or
- together they used over half of the computer's CPU time for a second, though each waited. What takes E-STOP is ordinary and needs the rest. Half is 1 core of 2, 2 of 4 and 4 of 8 (hardware threads count as cores). From 0.5 of a core at 16 lasers and 2.2 at 96, 2 cores should do for about 40 lasers and 4 for about 85; heavier cues take more.

**After a strike they wait a minute; after the third, until the app starts again.** The count is for the whole run, whichever thread it was, and nothing takes a strike back. A thread that only the watchdog stopped is the last strike if there was one before it, or at once under a kernel limit, where it means that the signal failed. The class taken by the system is no strike.

- **An overloaded clock isn't stuck.** Ticks a little longer than the frame used to follow each other for up to 850 ms without a wait. A late tick of a real-time clock, a show's or the buffer calibration's, now waits 0.1 ms first (`wait-if-late!`, Linux only), which ends that; a clock on time never does.

- **The kernel's signal, whenever there is a limit:** always with RealtimeKit, and with the group if the app inherited one from the desktop that started it. (A soft limit alone, which would end the app too, is lifted.) With a soft `RLIMIT_RTTIME` of 50 ms the kernel sends `SIGXCPU`, 150 ms before the kill: to the process, but the kernel hands it to the thread that ran on unless that thread blocks it. Wherever it lands, the watchdog sees that it ran and lowers the rest within 20 ms. Our handler is 68 bytes of x86-64 machine code (`handler-code` in `linux_api.clj`): count, sleep 0.2 ms, `sched_setscheduler` this thread to ordinary, `setrlimit` the soft limit back (the kernel moves it up a second each time), return.
  - **Why no Java in it.** A signal lands between any two instructions: in compiled code, in the collector, with a lock held. An upcall assumes its thread is in native code, so from there it breaks the JVM. `sun.misc.Signal` is safe, since HotSpot's handler only posts a semaphore, but its Java part needs an ordinary thread to get the CPU, and no Java thread runs while the JVM waits for the stuck one to reach a safepoint. In an earlier trial it took up to 147 of the 200 ms.
  - **Why this is safe.** Three raw system calls, no lock, no memory but its own page, no `errno`; the kernel saves and restores every register. It needs no `SA_SIGINFO` (it reads nothing about the signal) and has `SA_RESTART`, so a system call it lands in goes on. HotSpot doesn't use `SIGXCPU`, so there is nothing to chain and `libjsig` has no part in it.
  - If another library already handles `SIGXCPU`, on another kind of CPU, or if the limit can't be set, no thread is raised under a limit. Each second the app checks that both still hold. PipeWire's library, which Java's audio input (LTC timecode) can load into the app, may set the limit to 200 ms itself: for up to 1.1 s then only the watchdog guards.
- **The largest count.** The kernel counts what a thread has run since it last woke while real-time, and lowering it clears nothing. So the most any thread can reach is about 50 ms and one tick for each strike by the signal, of which there are three at most, or that and one strike's worth by the watchdog, if the signal fails: 172 of the 200 ms at worst in a model with the signal lost at times and 250 ticks a second, 52 while it works. That holds whatever waits were seen. (The handler's nap, taken while still real-time, does clear the count, so one slow tick doesn't cost all three strikes; the bound doesn't rely on it.)
- **The watchdog is Java,** so a collection's pause can hold it up. It counts a thread's CPU time only between two looks at which it was real-time, so what it runs while ordinary counts for nothing.

**Is it on?** The log has `Linux priority: <n> threads and their watchdog are real-time` once the lasers stream, and who allowed it; or a warning with why not. `ps -eLo comm,cls,rtprio | grep -E 'show-clock|output-|idn-str'` (the names are cut to 15 letters) shows `RR`.

**Measured:** Pop!_OS 24.04 (kernel 7.0, 4 cores, 8 threads), 2026-12-30, simulated FB4s with a 20 ms lead and an IDN receiver on loopback, the same seeded bursts of other programs every 5-9 s, 5 minutes a run. A benchmark, no real DAC. Worst in a burst, ms, median / max, and how many bursts reached 8 ms:

| | Without | With |
|---|---|---|
| RealtimeKit, 16 FB4s: queue used | 28 / 65, 62 of 68 | 3.5 / 66, 7 of 170 |
| RealtimeKit, 4 IDN: late by | 21 / 79, 50 of 68 | 2.9 / 21, 8 of 102 |
| The group, 16 FB4s, 6 hardware threads | 11 / 29, 25 of 34 | 3.4 / 4.5, none of 34 |
| The group, 96 FB4s, 8 hardware threads | 22 / 139, 34 of 34 | 3.1 / 28, 3 of 34 |
| The group, 96 FB4s, 6 hardware threads | 26 / 107, 33 of 34 | 20 / 99, 26 of 34 |

- **The group's runs** were in a container with `rtprio` 14, the app spared from system76-scheduler as the `.deb` does it. It kept the class in every second of the first two.
- **96 lasers need the whole of this computer.** On 6 of its 8 threads they used over half, so the app put them back time after time and the run was little better than without; now it would leave them ordinary after the third. While they had the class there, the worst was 9.5 ms.
- **Through RealtimeKit,** 12 of the 15 bursts of 8 ms or more fell while system76-scheduler had taken the class. It is usually back within a second. The worst of the other three was 13.7 ms.
- **A stuck thread** with 24 busy programs beside it: lowered 50 to 55 ms after its last wait where the signal acts (60 tries through RealtimeKit), 85 to 102 where only the watchdog does (7 tries, the group). The app lived every time.
- **A thread that never waits, for ten minutes,** through RealtimeKit and through the group with an inherited limit: three strikes in two minutes, all ordinary from then on, and the app lived.
- **Real-time threads wanting 6 to 9 cores of 2:** put back after 1.0 to 2.7 s, twelve tries. Meanwhile an ordinary thread, as E-STOP's are, waited up to 1 s.
- **A late tick's 0.1 ms** costs a clock on time nothing we could see: 3 and 10 ms ticks kept the same spacing with and without it.
- **24 lasers through RealtimeKit:** refused, one warning, all ordinary for the whole run.
- **Stream pressed 1 s into the warm-up,** ten starts at 4 and 16 lasers: all real-time within 0.3 to 1.4 s of the warm-up's end, and no guard acted.
- **The watchdog costs** about 1 % of a core at 4 lasers, from an earlier version that did about as much.

**What can still end the app.** Each needs a thread that runs on for 200 ms and, at that moment, both guards out of action:

- another library in the process (PipeWire's, say) has just changed the limit or taken over `SIGXCPU`, which we see within 1.1 s, or the thread is inside one long system call, where the handler has to wait for it to return; and
- the watchdog, which is Java, is held up for another 30 to 100 ms: by the JVM waiting for that same thread to reach a safepoint, a very long pause, or other programs' real-time threads.

A library that sets a hard limit *under* 200 ms between two checks could end it sooner.

With the group and no limit nothing kills the app. The count still runs, so a thread that the watchdog stopped twice isn't raised again: a library could set a limit by then (LTC input opened, say).

**RealtimeKit wears out.** Its daemon was killed after 1554 grants, by its own 200 ms limit as far as we can tell: it is real-time only while it answers, and that time seems to add up. D-Bus starts it again at the next ask. On Pop!_OS without the `.deb`, 17 threads a minute would get there in about an hour and a half.

**Each release build checks it:** the installed app must say in its log that it goes before other programs, on Windows, both Macs and Ubuntu, there through the `.deb`'s group after a new login (`scripts/launcher-smoke`).

**Not measured:** a desktop login, the installed app under the exemption, E-STOP itself at 96 lasers, and Fedora.
