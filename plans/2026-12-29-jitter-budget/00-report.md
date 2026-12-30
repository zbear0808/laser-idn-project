# How late our sends get, the buffer that calls for, and the delay from cue to light

**Status:** Review (2026-12-29, 19:15; `09-other-programs.md` is still being measured)   **Last verified against:** `daa9b9f58`
**Depends on:** none   **Supersedes:** none   **Related findings:** `2026-12-28-stall-hunt`, `2026-12-29-buffer-calibration`, `2026-12-17-low-latency`

Details and evidence: 01 Linux, 02 Mac, 03 the IDN probe, 04 FB3 and FB4, 05 IDN receivers, 06 the chain, 07 tails, 08 garbage collection. "Used" is how much of the queue a send ate; FB runs use simulated devices, and no real DAC was involved.

## Answer
1. **Other programs taking the CPU cause the worst delays on both systems.** Our threads are ready and wait their turn. The network, the JIT and GC pauses are not the cause.
2. **Buffer now:** FB3 and FB4 stay at 30 ms. IDN needs none beyond the DAC's own. 15 ms isn't safe today.
3. **The likely way down is thread priority.** In a first 5-minute Mac run, real-time priority cut the worst from 995 ms to 8.9 under the same made-up load. Repeats are running.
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
| **FB3, FB4, up to 16 lasers** | **30 ms** | 20, then 15 | The worst on a fairly quiet computer was 19.3 in about 2 h, so 30 leaves 10.7. A judgement: 2 h can't prove a 2-hour show |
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
| 0 | **Fix going dark on Helios IDN.** By its code it drops our empty frame and repeats the lit one, so BLACKOUT and E-STOP may not darken it (05 §7) | safety | **Yes** |
| 1 | **Raise the show clock's and senders' priority** on Mac and Linux, after warm-up | The tail, and so 10-15 ms of lead | Review E-STOP under load |
| 2 | **Tick at once on a press** | 8 ms mean, 13 p99, same buffer | Yes: a tick can release the dark latch sooner |
| 3 | **Hold back fewer points after a late send** | A second delay no longer adds up | No stage moves; a few more points play after E-STOP |
| 4 | **Correct the clock drift** from the FB4's replies and FB3's write times | Makes any lead real | No stage moves; needs hardware |
| 5 | **Lower the lead** to 20, then 15, with the calibration test | 1 ms per ms; darker sooner on E-STOP | No |
| 6 | `-XX:-ZProactive` | Mac: late moments about 8 times rarer, the worst about the same. Linux: none | No |

**Not worth it:** IDN wave mode, 120 Hz at 96 lasers.

**The priority runs so far** (Mac, FB4, 16 lasers, 5 min and 36 bursts each, one run an arm; the Contacts-like load is 2-9 times harsher than the real one):

| | Worst in the Contacts-like bursts | Worst in the Spotlight-like | Dry at 20 ms |
|---|---|---|---|
| As today | 995 ms | 74 ms | 32 of 36 bursts |
| QoS user-interactive | 21 ms | 11 ms | 1 |
| Real-time, compiler and GC raised too | 3.3 ms | 8.9 ms | 0 |

In the same load with nothing raised, the app took up to 549 ms to handle a press. That run was IDN at 4 lasers. An E-STOP press would wait too, so priority matters for safety as well.

## 6. Only hardware can settle
- Whether a Helios goes dark on BLACKOUT and E-STOP. First.
- FB3 and FB4: FIFO size, clock drift, and what they show when dry.
- The delay from the queue to light, with a photodiode.

## 7. Not measured
A clean Linux IDN run at 4 lasers, Linux with real-time priority, any 2-hour run, Wi-Fi, and FB3's USB.
