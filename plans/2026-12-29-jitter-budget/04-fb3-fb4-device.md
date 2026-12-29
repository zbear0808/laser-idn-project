# FB3 and FB4: what the device does with our buffer, and what it adds

**Status:** Research (2026-12-29). Read-only, no hardware. Add-on `6fce4e7`, host `ef5f93918`, proj-beyond-fb `b1eaa7a`.
FB: is `laser-show-pangolin-addon/src/pangolin/flashback/`, PB: is `proj-beyond-fb/`, SE: is `src/laser_show/backend/streaming_engine.clj`.
**Model** means my small event model of the pull loop, the hold rule, the pacer and a FIFO with its own clock (`~/bench/fbdev-scratch/drift2.py`, `drift3.py`). It is not a run of the app.

## The answer

1. **A 15 ms lead is not yet 15 ms, and it doesn't stay put.** At the moment of a send the device holds about 13 ms. After a send that was 8 ms late, the next one can be only 7 ms late on an FB4.
2. **Nothing corrects our estimate of the queue.** The device plays on its own clock and we count on ours. At a 50 ppm difference, a 15 ms lead is used up in 4 minutes one way. The other way it grows by 360 ms in 2 hours, and E-STOP's light grows with it. BEYOND has neither problem: it lets the FB3 pace it, and it gives the FB4 a clock.
3. **We don't know either FIFO's size.** The old FB3 log points to only 2,048 bytes (256 points, 8.5 ms at 30 kpps) in front of whatever else is there. If that is all, no lead over 8.5 ms is real on an FB3.
4. **A dry FB4 probably repeats light, not dark.** Pangolin's manual says it repeats "the last part of a frame". For a dry FB3 nothing is known.
5. **What to set:** keep 30 ms until the held tail is gone and one 10-minute drift test has run on each device (§ 8, checks 1 and 2). Then 20 ms is defensible at 4-48 lasers, where the worst use was 16.0 ms in 57 minutes. 15 ms isn't: 3 sends in those runs used more.

## 1. FIFO sizes, and the largest lead that fits
| | Points | 30 kpps | 60 kpps | Standing |
|---|---|---|---|---|
| Our assumption, both | 4,096 | 136.5 ms | 68.3 ms | **Guess**: a setting (FB: `fb3/driver.clj` `:fifo-points`, `fb4/driver.clj`) |
| Usable by our pacer, FB3 | 3,713 | 123.8 | 61.9 | **Read**: less 383 |
| Usable by our pacer, FB4 | 3,687 | 122.9 | 61.5 | **Read**: less a tenth |
| FB3 endpoint buffer | ~256 | 8.5 | 4.3 | **Inferred** from the log, below |
| FB4 identity `FIFO_SIZE`, `8A0D` free FIFO | ? | | | **Read**: fields exist, units unknown |

**Largest lead:** the queue peaks at the lead plus one shape, so lead ≤ usable − shape. With 500 points that is 107 ms at 30 kpps and 53 ms at 60, *if* 4,096 is right. If an FB3 has 1,024 points, a 500-point shape leaves 17 ms.

**The FB3 log, read again** (PB:`_temp/fb3_stream_run1.log`, one run, real FB3, not in stream mode). The device sent 41 bytes back for each 8-byte record it used up: exactly 384 replies for each 384-record chunk, nine chunks running. When the first 3,072-byte chunk was accepted, only 126.9 replies had come, so 1,015 bytes were used and **2,057 bytes were waiting inside the device**. That is four 512-byte USB packets. After the replies jammed it took 1,024 bytes more, which fits. The log can't show whether stream mode (after `00 FA`) has a bigger FIFO behind that.

**If the FB3's FIFO is small,** the lead is a fiction (**Model**, 500 points, 30 kpps). With 256 points the device holds 1.9 ms at a send at lead 15, and 8.5 at lead 30. With 512 it holds 10.4 and 17.1. From 1,024 up the lead is real. Our estimate shows the full lead in every case.

## 2. When the queue runs dry
| | What the device shows | What our driver does |
|---|---|---|
| **FB4** | **Partly known.** The menu item "Rescan time" lets it "repeat the last part of a frame when it expects a frame and does not receive one", default 500, no unit given ([manual](https://wiki.pangolin.com/doku.php?id=hardware%3Afb4%3Amanual)). Pangolin also says it may "delay output, skip frame, or repeat frame" ([monitor guide](https://wiki.pangolin.com/doku.php?id=beyond:status_bar_color_scheme)). Whether that applies to our frames is unknown: they carry no time, and leave BEYOND's allow-repeat flag off | A blank only after 100 ms without a call from the app (FB: `fb4/session_policy.clj`) |
| **FB3** | **Unknown** | The idle thread writes 383 blanks once the app is late, at about the moment the queue ends (the held tail makes it a few ms late after a stall) (FB: `fb3/driver.clj` `idle-wait-ns`) |

**Why a held lit point matters.** The beam stops moving at full power on one spot: a hot dot on a screen, and in an audience the case that scan-fail protection exists for. Our safety stage can't see it, because every frame it passed was moving.
- **It would usually be lit.** The held tail (§ 4) is the end of the shape, so the last point the device has is about 30 points before the end. A shape that ends dark doesn't help.
- **The FB4 is the exposed one.** At lead 15 it is dry 13 to 30 ms after the app stops, and our blank comes at 100 ms or later: 70 ms or more uncovered. The FB3's thread covers a stuck app thread, but not a paused process on either device.

## 3. How we know the depth: we don't, we count
Points written, minus elapsed time × scan rate, on `System/nanoTime` (FB: `pacing.clj` `drained`). `:measured? false`. A `[]` doesn't reset it.

**How far apart the clocks can be**

| | ppm | |
|---|---|---|
| This Mac's raw clock | 13 to 20 fast | **Measured** once: 60 s against the system clock gave 12.9, the kernel's correction reads 19.6. That Java uses the raw clock is from memory |
| pop-os | 7.6 slow, corrected to about 0 | **Measured** (`chronyc tracking`). NTP also steers the clock Java reads ([man page](https://man7.org/linux/man-pages/man2/clock_gettime.2.html)) |
| FB4 | within ±100 | **Read**: [Ethernet's limit](https://www.ti.com/lit/an/snla290/snla290.pdf), if its points run off the same crystal |
| FB3 | within ±500 | **Read**: [USB high speed's limit](https://www.ti.com/lit/an/slla122/slla122.pdf), same condition; parts are usually within 100 |
| Rounding in the device's timer | up to 10,000 | **Guess**, and the one to fear: a whole-µs timer plays 30,000 as 30,303. A 15 ms lead would last 1.3 s |

**Device faster than us: the buffer drains away** (**Model**, 500 points at 30 kpps, 2 h, one send 4-9 ms late about every 5 min)

| Faster by | Lead 15 empty after | Lead 20 | Lead 30 | Time dry in 2 h |
|---|---|---|---|---|
| 20 ppm | 10 min | 15 min | 21 min | 118-133 ms |
| 50 ppm | 4 min | 6 min | 9 min | 332-347 ms |
| 100 ppm | 2 min | 3 min | 5 min | 692-707 ms |

- Most of that is thousands of gaps of about 0.02 ms, which nobody sees. The harm is that **every late send then shows**, up to 9 ms in the model. With no drift, none did. It partly heals: a gap of J ms leaves J ms more in the queue, which drains again. **A longer lead only postpones it.** The driver's `:starved-writes` can't see any of this, since it reads the same estimate.

**Device slower than us: the delay grows.** Extra queue after 2 h: 144 ms at 20 ppm, 360 at 50, 720 at 100, whatever the lead. This Mac with a perfect FB4 would gain 93 to 141 ms.
- **FB3** stops at its FIFO: 136 ms if 4,096. Writes then wait for room, which is safe but late. **FB4** goes on into the TCP window and our 88,600-byte send buffer (369 ms at 30 kpps), so about 500 ms. It may report "data FIFO full" first. The checklist expects a write timeout; I doubt it, because writes only wait for room.
- **Dark heals the FB4, not the FB3.** While dark we send 20 points about every ms, under the 30 it plays, so 360 ms clears in about 1 s. The FB3's blanks keep its queue at the lead.

**Feedback we could correct it with**

| Source | Gives | Standing |
|---|---|---|
| **FB4 `8A0D`**: arrival and scan time of each update, on the device's clock | The real queue in ms (scan − arrival), **without knowing the FIFO's units**, and drift | Decoded (FB: `fb4/feedback.clj`), not used. Unknown: does firmware send it unasked, and for untimed frames |
| **FB4 `8A0B`**: ms between our 500 ms clock beacons, as the device measured them | Drift, to about 2 ppm in 10 min | Decoded. Needs Display time = Scheduled |
| **FB4 scheduled mode** | The device follows our clock, so no drift to correct | Built, off, never on hardware |
| **FB4 `8010`** | FIFO full (1), late (2) | Decoded; an alarm, not a depth |
| **FB3 write time** | A write that waits means the FIFO is full: the one moment we know its depth | We time writes but don't use it. It is how BEYOND paces |
| **FB3 IN2** `F5` idle, `FA` seven bytes | Perhaps "ran dry", perhaps a level | **Guess** |

## 4. Points held back but counted as queued
Both drivers keep the end of each frame back so a newer one can replace it. It is min(what the host asked for, a third of the queue plus frame); the FB3 also always writes 383 (FB: `pacing.clj` `hold-size`).

| 500 points, 30 kpps (**Model**) | FB4 | FB3 |
|---|---|---|
| Usual | 1.0 ms | 1.0 ms |
| Just after a send 8 ms late, lead 15 / 20 | 7.2 / 8.8 | 3.9 |
| Most, from an empty queue, lead 15 / 20 and 30 | 5.5 / 11.1 | 3.9 / 11.1 |

The host also wakes 1 ms under the lead (SE `pull-step`). So the lateness that runs it dry is **13, 18 and 28 ms** at leads 15, 20 and 30. After a send 8 ms late, the next may be only 7 ms late on an FB4 at lead 15, 11 at 20 and 20 at 30 (FB3: 11, 16 and 26).

- **A shorter lead brings a known fault down to ordinary pictures.** From an empty queue, a frame of 3 × lead points or more holds back the *whole* lead. The host then thinks the queue is full and waits for its 50 ms resend. That starts at **1,350 points at lead 15**, 1,800 at 20 and 2,700 at 30. In the model a 1,350-point cue started from dark goes dry for 20 ms, once. It is F1 in `2026-12-24-buffered-pacing`, whose P1a isn't built.
- **The buffer test misses this.** Its `used-ms` reads the host's count, tail included. Its 5 ms margin assumes about 3 ms at most on an FB4; 7 to 11 is possible after a stall.
- **Best fix: hold nothing back.** BEYOND doesn't. It costs about 1 ms of cue latency.

## 5. Fixed delays after the queue
A steady delay on the way to the device adds to the latency but uses no buffer. Only its *variation* uses buffer.

| Stage | FB3 | FB4 | Standing |
|---|---|---|---|
| Transfer, 500 points | 4,008 B: 0.08 ms at best, 0.1-0.5 likely | 4,056 B: 0.34 ms at 100 Mbit/s; 3,687 points take 2.5 ms | Arithmetic; "likely" is a **Guess** |
| Network, as Pangolin sees it | - | 0-1 ms, "not higher than 10"; first to last packet 0.1-3 ms | **Read**, monitor guide |
| Unpack, DAC | under 0.1 ms? | needs the whole update first; under 1 ms? | **Guess**; nothing published |
| Galvo lag | 0.10-0.13 ms behind the command; a small step settles in 0.4-0.8 ms | the same | **Read**: ScannerMAX [Saturn 9B](https://download.scannermax.com/pdf/Saturn9B_6.2mm_CycloidSawtooth_2kHz.pdf), [Compact 506](https://download.scannermax.com/pdf/C506_10mm_SmallSteps.pdf) |
| Laser modulation | 1-2 µs | the same | From 250-300 kHz drivers ([example](https://www.redwavelabs.com/product/c154-laser-controller/)) |

**In all, about 0.3-1 ms on an FB3 and 1-3 ms on an FB4** (a guess built from the rows, not a measurement). BEYOND delays colour by 3 points (0.1 ms) to match the galvos (PB:`beyond58/docs/fb4-traces/live-session-2193.md`). We send 0.

## 6. Light after E-STOP
Neither device has a known "drop the queue" command, so `[]` waits behind what is queued. This is from the driver going dark to the last queued point. Add § 5, and § 3's growth on a slow device.

| | Lead 15 | Lead 20 | Lead 30 |
|---|---|---|---|
| 500 points, 30 kpps | 13-30 ms | 18-35 | 28-45 |
| 500 points, 60 kpps | 13-21 | 18-26 | 28-36 |
| 1,500 points, 30 kpps | 13-65 | 18-68 | 28-78 |
| 500 points, 30 kpps, 2 h, device 50 ppm slow: FB4 | up to 390 | 395 | 405 |
| The same, FB3 with 4,096 points | up to 136 | 136 | 136 |

So on a long show **drift matters more to E-STOP than the lead does.** **Worth testing:** BEYOND blacks out an FB4 with its own command, `0001`, not with blank points. Pangolin says "commands and data use different route" inside it. We send `0001` only on close. If it darkens at once, E-STOP on an FB4 no longer depends on the lead. It would go out in addition to `[]`, never in place of it.

## 7. What BEYOND uses
| | Buffer | Paced by |
|---|---|---|
| **FB4** | **25 ms** ahead, plus a 0.5 ms gap between frames. Its Benchmark window calls it "Buffering (ms)": 2 to 50, default 25; a hidden form allows up to 100. **Read** from the form files and code (PB:`_temp/calib/dfm58/`, `beyond58/docs/fb4-scanner-timing.md`) | Its own clock, sent to the FB4 every 500 ms; each frame carries a start time |
| **FB3** | **Two USB writes always waiting, on top of a full device FIFO.** No figure in ms: it is the FIFO plus one or two frames. **Read** from the code; that this keeps the FIFO full is inferred. Starts with 2 × 383 blanks (25.5 ms) | The device: a finished write releases the next |

Pangolin on the 25 ms: "Longer time inject lag but help to avoid flickering". So 15 ms would be under what Pangolin runs, without the clock that makes theirs hold.

## 8. Checks on the owner's hardware, cheapest first (diodes off for 1 to 3)
| # | Check | Settles | Time |
|---|---|---|---|
| 1 | **FB3, dark flood:** after `00 FA`, write blank transfers as fast as they are taken for 10 min, and log each write's time | FIFO size (points taken before the first wait) and the true point rate to about 2 ppm (points ÷ time). Whether § 1's 256 is all there is | 15 min, a small script |
| 2 | **FB4, 10 min of an ordinary pattern, logging every reply;** then again with Display time = Scheduled | Whether `8A0D` and `8A0B` come at all, so real depth and drift; the units of its FIFO fields (checklist § 2.12); whether scheduled frames play | 25 min, no new code |
| 3 | **FB4, `0001` with 100 ms queued,** a photodiode or 240 fps phone on the galvos' motion | Whether it drops the queue | 15 min |
| 4 | **Freeze the process** (`kill -STOP`) on a lit pattern, lowest power, beam stop (checklist § 1.7a, § 2.9) | What a dry device shows, and for how long. On the FB4, at Rescan time 500 and at its minimum | 20 min |
| 5 | **2 h at lead 15,** E-STOP at the start and end, photodiode | § 3 and § 6 end to end | 2 h |
| 6 | **Scope on trigger, DAC output and photodiode** | § 5's fixed delays | half a day |

## 9. What I'd change, in order
All of it is in the driver, after the safety stage, and none of it lets light reach anywhere new. The first keeps light on slightly longer.

| | Change | E-STOP, BLACKOUT, failure |
|---|---|---|
| 1 | Drop the held tail | About 1 ms more light after E-STOP, since the tail is no longer thrown away; up to 11 ms more straight after a stall. Pictures' own dark ends reach the device |
| 2 | Blank the FB4 just before its queue ends, as the FB3 does, not at 100 ms | Goes dark sooner when the app stops. A paused process is still uncovered |
| 3 | Correct the drift: a rate trim from `8A0D`/`8A0B` (FB4) or full-FIFO writes (FB3), limited to ±500 ppm and ignored when the reading is bad | Keeps E-STOP's light at § 6's first rows all night |
| 4 | Send `0001` on E-STOP, if check 3 says it helps | Darker sooner; `[]` still follows |
| 5 | Lower the lead: 20 ms after 1 to 3; 15 only where the computer's own worst use is under about 10 ms | Each 5 ms less is 5 ms less light |
