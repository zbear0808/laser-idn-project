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

