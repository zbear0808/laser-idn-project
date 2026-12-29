# IDN: what buffer real receivers use, and what we need

**Status:** Research (2026-12-29). Reading only: no benchmark run, no DAC here. **Read** = seen in a file or page; **Derived** = arithmetic from code that was read; **Guess** = neither.

## Answer
1. **Our IDN output needs no jitter buffer.** We send frame mode (`stream/SERVICE_MODE_GRAPHIC_DISCRETE`, Once flag off, `idn/driver.clj:136-137`). A frame-mode receiver repeats the last frame until a newer one comes, so a packet 5-40 ms late is a stutter, not a dark gap. "A dry buffer is a blank laser" is true for FB3, FB4 and IDN *wave* mode, not for this.
2. **It goes dark on silence only after about 1 s**: the link timeout in the spec and in Helios's code. Our keepalive (50 ms at 60 fps, 200 ms at most) is far inside that.
3. **Recommend: 0 ms extra. Leave the DAC's own setting at its default.** HeliosPRO's 40 ms buffer setting acts in wave mode only. StageMate adapts its own latency, by an amount DexLogic doesn't publish.
4. **What costs latency is the frame's length, not jitter.** A new frame waits for the current scan to end, and on the Helios adapter for two to three scans (§5). Fewer points per frame is the lever.
5. **Safety finding, more urgent than the buffer (Read, not tried on hardware): Helios OpenIDN throws our empty frame away.** `[]` goes out with 0 samples. Their frame inlet drops any chunk under 2 samples, so the last *lit* frame keeps repeating. E-STOP and BLACKOUT send `[]` while the stream runs, and each `[]` also resets the 1 s timeout. By this code the laser stays lit until Stop closes the channel. See §7.

## 1. What the specs say (Read)
| Topic | Rule | Where |
|---|---|---|
| Late frame | "the last frame is either repeated or the scanning system is to wait", depending on the single-scan flag. Newer frames replace older; a started frame finishes | Stream §3.3, line 388 |
| Why frame mode is easy | Discrete data "can be stored and repeated if needed"; continuous is "more difficult … with regard to buffering, jitter and underruns" | Stream, 336 |
| Once flag | Draw once, go to (0,0), wait. **With it, a late packet is a gap. Never set it** | Stream §6.2, 1139 |
| Duration | Scan time of the frame, first sample not counted. It is not a hold time or a deadline | Stream §6.2, 1143 |
| Promises | The producer "SHALL not make assumptions on durations or frame repeat rates" | Stream §3.3, 398 |
| Empty frame | Valid: it "can be used to void the frame buffer" | Stream §6.2, 1116 |
| Timestamp | Must not go backwards. Real time: "take the system time when sending" | Stream, 258-260 |
| Timestamp, stricter | "SHALL match the point in time of sending"; may be sent *past* its timestamp, SHALL NOT be sent *ahead* of it | Hello §6, 593 |
| Buffer size | No number, and no way for a sender to set one: session parameters are "up to the device" | Hello §6, 589 |
| Acknowledge reply | Latency: µs until the payload's first octet is visible, 0 = unknown. Link quality: 0 unknown, 1-255. Also late-arrival, overrun and queued-message flags | Hello, 745-757, 869, 887-895 |
| Timeout | Link: 1 s by default, then the session closes and output stops. A session may have its own | Hello §7.2, 920; §6.1, 604 |

## 2. What real receivers do
**Helios OpenIDN / HeliosPRO** ([Grix/helios_openidn](https://github.com/Grix/helios_openidn) at `4770be9`; its server code carries DexLogic's author notes). Paths are under [`server-src/helios_openidn/`](https://github.com/Grix/helios_openidn/tree/4770be92344b58dbda3aeeb84065fc92250c4549/server-src/helios_openidn). All Read.
- **Start threshold in frame mode: none.** The first frame plays at once. When several wait, the newest wins: "When in frame mode - clear all current data (since new data came in - overrun)" (`shared/DACHWInterface.cpp:187-192`).
- **Underrun in frame mode: repeat.** `if(driverMode == DRIVER_FRAMEMODE) { currentBufPtr->push_back(nextSlice); }` (`shared/HWBridge.cpp:191-195`). The Once flag is read and then never used.
- **Buffer: `double bufferTargetMs = 40;`** (`shared/HWBridge.hpp:38`), used only to trim playback speed "only … in wave mode" (`HWBridge.cpp:126-131`), within 0.8-1.3×. Wave underrun: nothing is written until data comes, so the DAC runs out and blanks.
- **Who can set it:** the user, in the manager tool ("Output buffer length (latency) in ms") or with `--setBufferTargetMs`. Not the sender. The saved setting looks broken: its loop is `for (int i = 0; i > driverBridges.size(); i++)`, which never runs (`ManagementInterface.cpp:296`; same in v1.0.1).
- **Timeouts:** `LINK_TIMEOUT_US` and `SESSION_TIMEOUT_US`, both 1000000 (`server/IDNServer.cpp:53-54`).
- **Timestamps:** ignored in frame mode. The latency queue is a `FIXME` (`IDNServer.cpp:403`). The acknowledge reply's latency and quality are commented out, so they read 0, unknown (`IDNServer.cpp:918-924`).

**DexLogic StageMate ISP.** Closed firmware. Their public GitHub has only sender-side tools (`idn-C-idtfPlayer`, `idn-C-serverList`, `idn-C-helloScan`); I found no `idn-esp32`.
- [Manual](http://www.dexlogic.de/work/4108-isp/StageMate.pdf), p. 9: "One frame is repeated by the converter until the next frame arrives", with "packet time-stamps, latency buffers and ahead-of-time streaming". After a loss it "resynchronizes, increases its latency and continues".
- **No buffer size is published.** Text in the public [firmware bundle](http://www.dexlogic.de/download/L0109PLT.zip) (1.3.0, 2015) shows a latency cap and a log of it: `IDN: Discard(limit) %u (maxLatency=%u)`, `IDN: Stretch %u (maxTime=%u)`, `LDAC: ******** Underrun %d ********`. The only `idn.*` settings named there are server, serverMode and two services, so latency is probably not user-settable (Guess).
- Their own player sends as we do: timestamp = now at send, repeating frames by default, Once only with `-jf` ([main.c:392-420](https://github.com/DexLogic/idn-C-idtfPlayer/blob/30cc193ad5e7c6fa11efc71093708489f68a169f/src/main.c#L392-L420)).

**ILDAWaveX16's IDN port** ([IDNServer.cpp](https://github.com/stanleyondrus/ILDAWaveX16/blob/e38d5b8b01fd633a27e73fd6026f5925fbaf555c/firmware/ILDAWaveX16/lib/IDN/IDNServer.cpp)): wave only (`if ((channelMsgContentID & 0x01) == 0) break; // not a wave message`), with a 1500-byte receive buffer. It would draw nothing from our IDN driver; use its own add-on.

**For comparison, FIFO DACs, not IDN** ([laser-dac-rs](https://github.com/ModulaserApp/laser-dac-rs) at `50dc300`, `src/config.rs:140-160`, `ether_dream/profile.rs`): Ether Dream 1 holds 1799 points and Ether Dream 2 holds 3899 (60 and 130 ms at 30 kpps); that library targets 80 ms for Ether Dream and 120 ms for a networked LaserCube. These do run dry.

## 3. Our packet is late: frame mode against wave mode
D = scan time: 8.3, 16.6 and 33.3 ms for 250, 500 and 1000 points at 30 kpps. Derived for a receiver that repeats; "extra" = at most this many more scans of the old frame.

| Late by | 250 pts | 500 pts | 1000 pts | Wave mode, 40 ms buffer | Wave mode, 15 ms buffer |
|---|---|---|---|---|---|
| 5 ms | 1 extra | 1 | 1 | fine | fine |
| 10 ms | 2 | 1 | 1 | fine | fine |
| 20 ms | 3 | 2 | 1 | fine | **dark about 5 ms** |
| 40 ms | 5 | 3 | 2 | on the edge | **dark about 25 ms** |

- Often it is 0 extra: a late packet that still beats the end of the current scan changes nothing.
- A static picture hides all of it. A moving one holds, then jumps to the right place, because we render from show time.
- A lost packet looks like one 16.7 ms late. The next frame repairs it.
- It goes dark on: 1 s of silence; a channel close; an empty frame, on receivers that honour one.
- Matthias Frank (University of Bonn, IDN author) says the same: in frame mode a delay or loss costs "smoothness"; in wave mode it causes "outages of the laser projection" ([LCN 2020](https://www.ieeelcn.org/prior/LCN45/lcn45demos/1570680429.pdf)).

**If we ever send wave mode**, a buffer is needed. The Linux loopback soak used at most 24.7 ms in 60 min (863,754 frames; `soak60-results.txt`), but 16 ms of that worst case was the simulated receiver's own decoding. At 15 ms, 9 frames would have been late in that hour; at 25 ms, none. So 40 ms, Helios's default, would be the starting point. There is no reason to switch for latency.

## 4. Our timestamp: send time or due time?
**Today (Read):** `send-frame!` takes `now-ns` just before encoding (`driver.clj:132`). Our own lateness is therefore inside the timestamp. A receiver can remove the network's jitter, but not ours.

**Is due time allowed?** Yes, if it is never later than the send: Hello line 593 lets us send past a timestamp, never ahead of it. It does strain the same paragraph's "SHALL match the point in time of sending".

| Receiver | What a due-time stamp would do |
|---|---|
| Helios, frame mode | Nothing: timestamp ignored |
| StageMate | It could even out our lateness, by holding every frame longer. Two risks: its latency adapts *upward*, and its firmware has a `Discard (before mark)` path that might drop a late frame we would rather show |

**Recommend: keep send time.** Frame mode gains little and may gain delay. Revisit for wave mode, or if a StageMate test shows visible judder. It would need:
- the show clock's planned time passed to the driver. The snapshot's `:at-ns` is the publish time, after rendering; the grid is the loop's local `deadline` (`services/show_clock.clj:376`);
- `max(last stamp, min(due, now))`, because keepalive, recovery and stop frames have no tick.

E-STOP and BLACKOUT frames should keep stamp = now, so a receiver never treats them as old. The stamp doesn't touch the safety stage. For our own measurements, trace the due time instead; that needs no wire change.

## 5. Latency from packet arrival to first new light, 30 kpps
Derived, except where marked. The network adds under 1 ms on a cable.

| Receiver | 250 pts | 500 pts | 1000 pts |
|---|---|---|---|
| Ideal frame mode: next scan boundary, 0 to D | 0-8 ms, mean 4 | 0-17, mean 8 | 0-33, mean 17 |
| **Helios USB DAC behind OpenIDN**, 2D to 3D | 17-25, mean 21 | 33-50, mean 42 | 67-100, mean 83 |
| HeliosPRO | 0 to D, plus its buffer chip | same | same |
| StageMate | 0 to D, plus its unpublished latency | same | same |
| Wave mode, 15 ms buffer | 15 | 15 | 15 |
| Wave mode, 40 ms buffer | 40 | 40 | 40 |

- **Why 2D to 3D on Helios:** the bridge picks a frame right after its last write, then polls until the DAC's second slot is free (one scan). The frame then waits out the scan already in that slot (another). `HWBridge.cpp:121-197`, `hardware/Helios/HeliosAdapter.cpp:108-135`, [DAC firmware main.c:65-109](https://github.com/Grix/helios_dac/blob/e53fd2ccadd72c0c820d6839abd67d594d58a638/firmware/AtmelStudio_helios/lasdac_mainfirmware/src/main.c#L65-L109).
- **Measured earlier**, on a mock with the ideal model: 3.9 ms p50 at 500 points, "0-17 by phase" (`plans/2026-12-17-latency-bench/report.md`).
- **1000 points take two ticks to scan**, so about half our frames are never drawn. At 500 points the scan and the tick nearly match, so the phase drifts slowly and latency wanders across the range.
- Wave mode's figure doesn't grow with points, but the frame still takes D to draw.

## 6. Network jitter to expect
| Link | Expect | Source |
|---|---|---|
| Cable or one switch | Microseconds. One test: 8.5 million round trips in 24 h, none lost or reordered, 90 % within 194 µs, rare modes adding up to about 150-210 µs. Two of three added switches gave under 1 µs of jitter | [HEBI Robotics](https://ennerf.github.io/2016/11/23/Analyzing-the-viability-of-Ethernet-and-UDP-for-robot-control.html) |
| Our own burst on it | 500 points = 4 kB = 3 IP fragments, about 34 µs at 1 Gbit/s and 0.34 ms at 100 Mbit/s. 24 lasers on one tick: the last waits about 0.8 ms at 1 Gbit/s, 8 ms if the *computer's* link is 100 Mbit/s | Derived |
| Good Wi-Fi, one hop | 99.96 % of round trips under 10 ms, but a worst case of 228 ms; over 1 % of packets had more than 3.8 ms of jitter (800,000 samples, one day) | [Zhang 2018](https://pmlab.cse.usf.edu/assets/pubs/zhang-icpads18.pdf) |
| Busy campus Wi-Fi | p50 3 ms, p90 20 ms, p99 250 ms | [WiFiSeer 2016](https://www.microsoft.com/en-us/research/wp-content/uploads/2017/01/mobisys_2016b.pdf) |
| A Mac on Wi-Fi | AirDrop's radio hops: spikes of 50-300 ms, about every 1-10 s. User reports, not a study | [gyorgy.sh](https://gyorgy.sh/blog/macos-awdl-network-jitter), [HN](https://news.ycombinator.com/item?id=39482047) |

- **On a cable the sender is the jitter.** Bonn found the same with StageMates: the "main contributor to delay and jitter is the sending computer" ([LCN 2014](https://www.ieeelcn.org/prior/LCN39/lcn39demos/Frank.pdf)).
- No sensible buffer covers Wi-Fi's tail. Frame mode survives it as stutter until 1 s. One lost fragment loses the whole frame.
- **Tell users:** cable for shows; Wi-Fi only in frame mode, and never for wave mode.

## 7. The empty-frame finding
- **Ours:** `[]` stays `[]` through the sanitizer and is encoded as a chunk with 0 samples. E-STOP and BLACKOUT engage the kill latch, whose frame is `[]` (`backend/multi_engine.clj:306-316`), and a tick with nothing to draw ends as `[]` too.
- **Theirs:** `if((chunkData.sampleCount < 2) || (chunkData.chunkDuration == 0)) { … break; }`, then the packet is freed (`server/IDNLaproGraDisInlet.cpp:273-278`; the same line is in v1.0.0, v1.0.1 and v1.1.2). The bridge sees no new data and repeats its last frame. The spec allows an empty frame, so this is their bug, but it is our laser that stays lit.
- **Also affected:** the dark frames before a stop (C-13) do nothing there. A stop is still dark through the close, or through the 1 s timeout if the close is lost.
- **Not affected:** a frame of dark points, such as one the safety zone blanked.
- **Proposed fix, for the owner to decide:** the IDN driver sends an empty frame as dark points at (0,0) lasting one frame interval. Every receiver that draws our frames draws that dark. It adds no light, runs after the safety stage, and makes going dark on failure hold on this DAC. It belongs with the safety stage's review rules. Report it to Grix too.

## 8. Hardware checks
A photodiode and a scope on the DAC's colour output, with a trigger from the sender, settle most of these.

| # | Check | Settles |
|---|---|---|
| 1 | **First.** HeliosPRO and Helios + OpenIDN: show a lit cue, press BLACKOUT, then E-STOP, with the stream running. Dark within 100 ms? Repeat with dark points instead of `[]` | §7 |
| 2 | Hold one packet back 5, 10, 20, 40, 200, 900 and 1100 ms. Any dark gap before 1 s? | §3 |
| 3 | Dark-to-lit step at 250, 500 and 1000 points, 200 times each | §5, HeliosPRO's buffer chip |
| 4 | StageMate: the same step on a quiet cable, then after a 100 ms stall. Does its latency rise, and does it come back down? Read `maxLatency` and `Stretch` in its serial or Telnet log | its real buffer |
| 5 | Ask each DAC for an acknowledge (0x41) and read latency and quality. Expect 0 from Helios | whether the app can show it |
| 6 | StageMate: send-time against due-time stamps with 0-20 ms of added lateness | §4 |
| 7 | HeliosPRO: set the buffer to 10 and 80 ms, in frame mode, reboot, repeat check 3. Expect no change | §2 |

**Still unknown without hardware:** StageMate's buffer in ms, HeliosPRO's buffer-chip depth, and whether other makers' IDN receivers repeat, honour `[]`, or time out at 1 s.
