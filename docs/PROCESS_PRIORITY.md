# Process priority

On Windows, another program's burst of CPU use can hold up the threads that send to the lasers, and a hidden window can have its timers slowed. `laser-show.common.process-priority/raise!` prevents both. `-main` calls it once, before the app starts. It needs no admin rights.

## What it does

| Call | Effect |
|---|---|
| `SetPriorityClass`, `ABOVE_NORMAL_PRIORITY_CLASS` | The app's threads run before those of normal programs |
| `SetProcessInformation`, `ProcessPowerThrottling`, both throttles refused | Timers stay exact and the CPU stays at full speed, even if Windows would throttle a hidden window |

- **The whole process rises, not only the senders.** E-STOP, the UI, MIDI input, the JIT compiler and the garbage collector keep their place beside the senders. Raising only the senders can starve the rest: on a Mac it starved the compiler, and refills at the start took up to 0.5 s.
- **Above normal, not high or real-time,** so the desktop and audio programs still go first.
- **It can't help when the app itself needs more CPU than the machine has,** or with a cold start, when the JVM is still compiling: the warm-up at launch is for that (`docs/OUTPUT_DRIVERS.md` §1.15).

## Is it on?

The log has `Windows priority: above normal, power throttling refused` near the top. A warning there says what Windows refused; the app runs anyway. Task Manager's Details tab shows the class (Base priority column). A REPL's `(start)` and `start-test!` don't raise it.

## Measured

Ryzen AI 9 HX 370 laptop, Windows 11 build 26300, 96 simulated FB4s, a 20 ms lead, another program using 24 threads for about 0.2 s every 7-13 s. 2026-12-28, one laptop, no real DAC, a benchmark rather than the whole app. Other programs were open.

| | Bursts that used ≥ 8 ms of the queue | Worst in a burst | Dry queues |
|---|---|---|---|
| Normal | 47 of 47 | 31 ms | 54 in 8 min |
| Above normal, throttling refused | 1 of 48 | 11 ms | 0 in 8 min |

With throttling forced on, a typical refill used 15 ms instead of 4 and queues ran dry about 45,000 times a minute, at normal and raised priority alike. Whether Windows throttles this app's hidden window by itself is unchecked.

## Other systems

- **macOS and Linux:** nothing is changed. macOS has per-thread QoS, which cut stalls from over 100 to about 5 a run on a busy Mac but starved the compiler at the start, so it needs a warm-up first.
- **Linux** needs the admin to give the app more CPU weight; a tenfold weight only cut bad bursts from 52 % to 38 %.
