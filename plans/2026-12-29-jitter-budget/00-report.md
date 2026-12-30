# How late our sends get, the buffer that calls for, and the delay from cue to light

**Status:** Review (2026-12-29)   **Last verified against:** `daa9b9f58`
**Depends on:** none   **Supersedes:** none   **Related findings:** `2026-12-28-stall-hunt`, `2026-12-29-buffer-calibration`, `2026-12-17-low-latency`

Details and evidence: 01 Linux, 02 Mac, 03 the IDN probe, 04 FB3 and FB4, 05 IDN receivers, 06 the chain, 07 tails, 08 garbage collection, 09 other programs on the Mac. "Used" is how much of the queue a send ate; FB runs use simulated devices, and no real DAC was involved.

## Answer
1. **Other programs taking the CPU cause the worst delays on both systems.** Our threads are ready and wait their turn. The network, the JIT and GC pauses are not the cause.
2. **Buffer now:** FB3 and FB4 stay at 30 ms. IDN needs none beyond the DAC's own. 15 ms isn't safe today.
3. **The way down is thread priority.** On the Mac, in the same kind of made-up bursts, real-time clock and sender threads with the rest of the app raised too cut the worst at 16 FB4s from 995 ms to 15.5 (about 60 bursts each, 10 min an arm). The app can do it with no admin rights. Linux is untested.
4. **Cue to light today, FB4 or FB3 at 30 ms: 47 ms mean, 62 p99.** A tick on each press, priority and a 15 ms lead would make it about 24 / 34.

## 1. The worst lateness (Measured)
| | Lasers | Hours | Worst ms | 15 ms or more, an hour (95 %) |
|---|---|---|---|---|
| Linux FB4, box fairly quiet | 4 and 16 | 1.0 | 19.3 | 4 (1-10) |
| Linux FB4 | 96 | 0.17 | 25.1 (198 in older 2 h data) | 24 (7-61) |
| Linux IDN, quiet / busy slices | 4 and 16 | 0.67 / 0.33 | 16.9 / 26.5 | 3-6 / 30-43 |
| Mac FB4, quiet runs | 4 and 16 | 0.75 | 13.2 | 0 (0-5) |
| Mac FB4 | 96 | 0.17 | 16.9 | 6 (0-33) |
| Mac IDN | 4 and 16 | 1.0 | 14.5 | 0 (0-4) |
| Mac FB4, other programs busy | 4 | 0.5 | **104.9** | 40 (24-62) |

## 2. Where it comes from
| Cause | Linux | Mac |
|---|---|---|
| Other programs take the CPU | 17 of 18 FB4 episodes of 8 ms or more at 4-16 lasers, against 0 of 1,200 control windows. 7 of the 18 were other agents' commands on that box | Every episode over 17 ms. Seen at the time: Contacts and Messages syncing, Spotlight, other JVMs |
| A garbage collection slows our next frame | adds 0.3-1 ms | 4-7 ms: nearly all the 8-14 ms episodes on a quiet Mac. Probably compiled code being re-patched |
| GC pauses | under 1 ms, once 3.2 | under 0.3 ms, once 0.85 |
| Network, by cable | - | at most 0.9 ms, 216,000 packets, none lost |

**A late FB4 send counts twice:** the driver then holds back more points, so the next send starts short by about the same amount (01 §4).

## 3. The buffer
| Device | Now | Goal | Why |
|---|---|---|---|
| **FB3, FB4, up to 16 lasers** | **30 ms**; on a Mac with step 1, 30 even with other programs busy | 20, then 15 | The worst on a fairly quiet computer was 19.3 in about 2 h, so 30 leaves 10.7. A judgement: 2 h can't prove a 2-hour show |
| **FB3, FB4, 96 lasers** | 40 ms or more, no promise | - | Older data passed 60 about once an hour |
| **IDN, frame mode (ours)** | **0 extra**; leave the DAC's default | same | The receiver repeats the last picture, so late is a stutter. It goes dark after about 1 s |
| IDN, wave mode (we don't send it) | 40 ms | - | It does run dry |

02 §5 suggests 20 ms at an IDN receiver. That is for one that plays a queue; 05 shows frame mode doesn't need it.

**What 15 ms risks today on FB3 and FB4:**
- Only about 13 ms of it is real at the moment of a send (04 §4).
- Linux: about 4 dry moments an hour. Quiet Mac: none seen, with under 2 ms to spare. Mac with other programs busy: about 40 an hour, some of 50-90 ms.
- Usually a gap of a few ms on one or a few lasers. What the device shows then is unknown: an FB4 may repeat the last part, which could be a **still, lit beam**.
- **Clock drift:** nothing corrects our count of the queue. If a device runs 50 ppm fast, 15 ms is gone in about 4 minutes and 30 in about 9. If slow, the delay and the light after E-STOP grow, by up to 360 ms in 2 h (04 §3, a model).

## 4. From the app's decision to light
500 points at 30 kpps, 16 lasers (4 for IDN), 60 Hz. A model, within 7 % of the FB4 measurements and 12 % of a small IDN one (06 §2). Means add up; p99s don't.

| Stage, mean ms | FB3, FB4 at 30 | FB4 at 15 | IDN |
|---|---|---|---|
| Wait for the next 60 Hz tick | 8.3 | 8.3 | 8.3 |
| Render, frame, send | 2-3 | 2-3 | 1-2 |
| Wait for the picture being drawn to end | 8.3 | 8.3 | 8.3 |
| The queue (lead less about 2) | 28 | 13 | 0 |
| **Total, mean / p99** | **47 / 62** | **32 / 47** | **18 / 33** |

- Not included: MIDI or mouse before the app acts, and the hardware after the queue, a **guess** of 0.3-1 ms on FB3 and 1-3 on FB4.
- A Helios USB DAC behind OpenIDN adds about two pictures (33 ms) to IDN.
- At 96 lasers add about 7 ms.

## 5. What to do, in order
| # | Step | Gain | Safety review? |
|---|---|---|---|
| 1 | **Real-time show clock and senders, every other thread raised,** after the warm-up: Mac first, then Linux through RealtimeKit | The tail: what makes a lower lead possible | No stage moves; check E-STOP to dark under load |
| 2 | **Tick at once on a press** | 8 ms mean, 13 p99, same buffer | Yes: a tick can release the dark latch sooner |
| 3 | **Hold back fewer points after a late send** | A second delay no longer adds up | No stage moves; a few more points play after E-STOP |
| 4 | **Correct the clock drift** from the FB4's replies and FB3's write times | Makes any lead real | No stage moves; needs hardware |
| 5 | **Lower the lead** to 20, then 15, with the calibration test | 1 ms per ms; darker sooner on E-STOP | No |
| 6 | `-XX:-ZProactive` | Mac: late moments about 8 times rarer, the worst about the same. Linux: none | No |

**Set aside (the owner, 2026-12-29):** the app was never built for a Helios DAC. By its public code, one running OpenIDN drops our empty frame and repeats the lit one (05 §7). It matters only if somebody connects one, or another IDN receiver that does the same.

**Not worth it:** IDN wave mode, 120 Hz at 96 lasers.

**The priority runs** (09 §3; Mac, two 5 min runs an arm at 16 FB4s and 4 IDN lasers, one at 96; worst ms over all bursts):

| | FB4 16 | FB4 96 | IDN 4 | FB4 16 bursts of 15 ms or more |
|---|---|---|---|---|
| As today | 995 | 992 | 391 | 58 of 59 |
| QoS user-interactive | 61 | - | 50 | 7 of 68 |
| Real-time senders only | 59 | - | - | 4 of 69 |
| **Real-time senders, the rest of the app raised** | **15.5** | **21.6** | **12.2** | **1 of 67** |

- **How real the bursts are:** the Spotlight-like ones match (74 ms against 64 for the real one). The Contacts-like ones are harsher (median 256, against 105 for the worst real one).
- **Fair comparison:** other sessions kept the Mac busy in the second FB4 run of both arms alike (about 7.5 cores), and the result held.
- **Outside the bursts** FB4 episodes of 8 ms or more fell from 432 to 6 in 10 min, so it hides most of the garbage collection's cost too. One IDN moment outside a burst was still 41.7 ms late, during a collection with all cores busy.
- **Side effects:** the compiler wasn't starved after a warm-up; from a cold start is untested. A real-time thread stuck in a loop would hog a core, so only the clock and the senders get that class.
- **E-STOP:** with a stand-in press, the UI thread got it within 87 ms at worst, against 958 today (99 %: 15 against 664). Not measured from a real press to dark.
- **OS settings don't replace it:** a sync's threads rise to our priority or above when an app waits on them. Low Power Mode slows us, and Focus only hides notifications. A show account with no Apple Account does stop Contacts and iCloud syncing.

**Decided (the owner, 2026-12-30):** build the Mac's priorities, then Linux's: real-time clock and senders with the guard of 10 §4 (Mac first, they share a module), and the `.deb` installs a `limits.d` permission for real-time priority. Windows stays as shipped.

**Done (2026-12-30):** the Mac's landed in `13cd483be`, Linux's in `4008c8f59`; what they do and measured is in `docs/PROCESS_PRIORITY.md`. Next here: a tick at once on a press (row 2 of the table above).

## 6. Only hardware can settle
- Whether each IDN receiver the owner uses goes dark on BLACKOUT and E-STOP.
- FB3 and FB4: FIFO size, clock drift, and what they show when dry.
- The delay from the queue to light, with a photodiode.

## 7. Not measured
A clean Linux IDN run at 4 lasers, Linux with real-time priority, the Mac's priorities from a cold start or with `-ZProactive`, any 2-hour run, Wi-Fi, and FB3's USB.
