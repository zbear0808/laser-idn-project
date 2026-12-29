# 06: from "the app decides" to light, and what would shorten it

**Status:** Research (2026-12-29). Code read at origin/master `daa9b9f58`, Pangolin add-on `6fce4e7`. No benchmark run. The model is a small Monte Carlo (`/tmp/chain/mc.py`, 1,500 sessions of 400 inputs a cell). Paths are under `src/laser_show/`. **Read**, **Measured**, **Model** and **Guess** mark each claim.

## Answer
1. **Decide to light, 500 points at 30 kpps, 16 lasers, mean / p99 (Model):** FB4 47 / 62 ms at today's 30 ms lead, 32 / 47 at 15. FB3 about the same. IDN 18 / 33 on a DAC that switches at the end of a picture; about 2 scans (33 ms) more on a Helios USB DAC (05 §5).
2. **Most of it is waiting, not work.** Mean = half a tick + the render + half a picture + (lead − 2.1 ms). At lead 15: 8.3 + 2.4 + 8.3 + 12.9. All our CPU work is 1 to 3 ms (9 at 96 lasers).
3. **Best next step: tick the clock at once on a press.** It saves about 8 ms mean and 13 ms p99 on every output, for one extra tick a press, and needs no more buffer. The low-latency plan rejected it as "only helps IDN"; without asked ticks, that is wrong.
4. **Then a lower lead, 1 ms for 1 ms.** Press tick plus lead 15: 24 / 34 ms, half of today. Only the tail measurements can say whether 15 is safe.
5. With whole pictures and lead 15 the floor is about 21 ms at 500 points. Below that, only fewer points, or cutting pictures, helps.

## 1. The path

### Before "decide" (not in the totals)
| Input | Path (Read) | Time |
|---|---|---|
| MIDI note | `input/midi.clj:144` → `input/router.clj` → `input/mapper.clj:39-50` dispatches `:trigger/input` | about 1 ms a message on a DIN cable (31,250 baud); USB and driver: **gap** |
| Key | JavaFX filter on **press**, `views/key_triggers.clj:33-60` → the same router | keyboard, OS, FX thread: **gap** |
| Mouse click | `views/components/grid_cell.clj:121`: fires on **release**. A *held* cue starts on press (`:186`) | the finger's own hold, perhaps 50-100 ms (**Guess**), then the FX thread: **gap** |
| MIDI fader | straight to the input store (`input/mapper.clj:29`), no event; the tick reads it | no event queue |

Then one queue: the single event thread (`events/core.clj:911`). Normally short: enqueue to the next tick's start averaged 8.8 ms against 8.3 for pure phase, so handling is under about 1 ms (**Measured**, M1, n = 120, too few to say more). But it is first come, first served: **a save runs on it**. A press just after ⌘S waited 0.8-1.0 s, and 2.7 s with ten timeline shows (**Measured**, improvement review 02 #1, before the zip lost its pretty-printing). Item 2.9 there moves it off.

### From the event being handled to light
| # | Stage | Where (Read) | Kind | Size |
|---|---|---|---|---|
| 1 | Handler writes state | `events/handlers/grid.clj:39`, `triggers.clj` | work | under 1 ms, bound above; **gap** by itself |
| 2 | Wait for the next tick, which reads state once | `services/show_clock.clj:372-381`, `:254` | **phase**, 0-16.7 | mean 8.3, p99 16.5 (Measured) |
| 3 | Render, publish | `show_clock.clj:280-287` | work | whole tick p50 / p99: 1.3 / 2.7 ms at 4 lasers, 2.1 / 6.4 at 16, 4.0 / 7.1 at 48, 9 / 15 at 96 (Measured) |
| 4a | IDN: engine wakes on the tick | `backend/streaming_engine.clj:479` | work | 0.1-0.3, p99 0.3-2.4 (Measured) |
| 4b | FB3, FB4: wait until the queue is 1 ms under the lead, then take the newest tick | `streaming_engine.clj:531`, `multi_engine.clj:318` | **phase**, 0 to one picture | mean 8.3, but fixed for a run: 1.7 and 14.8 in two runs (Measured) |
| 5 | Calibration, fill, safety zone, sanitizer | `multi_engine.clj:201-205`, `streaming_engine.clj:396` | work | 0.13-0.16, p99 0.3-0.8 (Measured, IDN) |
| 6 | Encode, send | `idn/driver.clj:136-147`; add-on `fb4/tcp.clj`, `fb3/driver.clj` | work | IDN 0.03 + 0.1-0.25; FB4 0.2-0.4, p99 0.3-1.0; FB3 1.0, p99 2.1 over USB/IP. FB sends overlap the queue, so they add nothing unless it runs dry |
| 7a | IDN: the DAC finishes the picture it is drawing | in the DAC | **phase**, 0 to one scan | mean half a scan (Model of the spec) |
| 7b | FB3, FB4: what was written before drains | add-on `pacing.clj` | **queue** | lead − 2.3 (Measured: 7.5-7.8 at lead 10, 17.5-17.8 at 20) |
| 8 | DAC, amplifiers, galvos, diodes; USB or cable | – | – | **gap**, hardware only. Cable under 1 ms |

- **Why lead − 2.3:** 1 ms of low mark, about 1 ms of points the driver still holds, and the wake and build. Those held points play first unless they contain a dark point, so **real light is up to 1 ms later than every FB total here**. The add-on's fill estimate also runs 0.2-0.6 ms high on FB3 (Measured on a mock).
- **IDN tick to arrival, joint:** 0.9 mean, 2.1 p99 at 1 laser; 1.35 and about 5 at 4 (Measured, `pop-os`, loopback).
- **Do the numbers still apply?** Yes for the waits: since the benched `ef5f93918` the loops' waiting and `pull-step` are unchanged. Two changes are not in them: the Latency numbers left the clock's thread (`94a6f847d`, a shorter whole tick, same publish), and FB4's cipher is a third or more cheaper (about 0.03-0.07 ms a send).
- **One phase for a whole small rig:** all four lasers of a 4-laser run shared a phase, so the entire rig is lucky or unlucky together. The app opens lasers 50 ms apart (`output_runtime.clj:31`), which is exactly three ticks, so it would do the same (Guess). It stays fixed only because 500 points at 30 kpps last exactly one tick; other lengths drift.

## 2. The model against the measurements
Phases are drawn once a session and kept, as in the app. Mean / p99 ms, 500 points:

| Case | Model | Measured | Mean error |
|---|---|---|---|
| FB4, 4 lasers, lead 20 | 35.8 / 50 | 35.4 / 51 and 37 (two runs) | 1 % |
| FB4, 4, lead 10 | 25.7 / 40 | 25.9 / 40 and 33 | 0 % |
| FB4, 16, lead 20 | 36.8 / 52 | 35.8 / 52 and 50 | 3 % |
| FB4, 16, lead 10 | 27.0 / 42 | 25.3 / 40 and 42 | 7 % |
| FB4, 48, lead 20; lead 10 | 38.7 / 53; 28.8 / 43 | 38.4 / 53; 27.0 / 42 | 1 %; 7 % |
| FB4, 96, lead 20 | 43.8 / 59 | 43.7 / 58 | 0 % |
| FB4, 16, lead 10, 120 Hz | 22.4 / 34 | 22.6 / 34 | 1 % |
| FB4, lead 10, asked ticks, 4; 16 | 18.4 / 27; 18.6 / 27 | 18.2 / 27; 18.5 / 27 | 1 % |
| IDN, 1 laser (M1, 120 changes, 3 sessions) | 18.4 / 33 | 20.8 / 36 | **−12 %** |

- **A single run can miss by far more:** 4 lasers at lead 20 gave 42.0 and 28.8. The model's sessions span 28-44, so that is phase luck.
- **IDN's 12 % is luck too:** three sessions are three phases, and their waits at the DAC averaged 10.2 ms, not 8.3. With those waits put in, the model gives 20.3 (2 % off).
- The 7 % is on the safe side: the model counts the whole tick, but an engine can take a frame at publish, a little earlier.
- **Separate check, lead 30, M1, older code:** cue enqueued to first changed lit point, p50 44.7-47.4 (FB4) and 43.3-45.6 (FB3); the model says 46.0 and 45.6.
- FB totals end at the driver's *estimated* queue. The model shares that assumption, so this checks the waits, not the device.

## 3. Totals: decide to the first point of the new picture, mean / p99 ms (Model)
16 lasers for FB, 4 for IDN, all phases pooled, 30 kpps. For FB at 96 lasers add about 7.

| Device, clock | Points | Lead 10 | 15 | 20 | 30 |
|---|---|---|---|---|---|
| FB4, 60 Hz | 250 | 23 / 34 | 28 / 39 | 33 / 44 | 43 / 54 |
| | 500 | 27 / 42 | 32 / 47 | 37 / 52 | 47 / 62 |
| | 1000 | 35 / 57 | 40 / 62 | 45 / 67 | 55 / 77 |
| FB4, 120 Hz | 250 | 18 / 26 | 23 / 31 | 28 / 36 | 38 / 46 |
| | 500 | 23 / 34 | 28 / 39 | 33 / 44 | 43 / 54 |
| | 1000 | 31 / 50 | 36 / 55 | 41 / 60 | 51 / 70 |
| FB3, 60 Hz | 250 | 26 / 39 | 31 / 44 | 36 / 49 | 46 / 59 |
| | 500 | 26 / 41 | 31 / 46 | 37 / 51 | 47 / 61 |
| | 1000 | 35 / 57 | 40 / 62 | 45 / 67 | 55 / 77 |
| FB3, 120 Hz | 250 | 21 / 31 | 26 / 36 | 31 / 41 | 41 / 51 |
| | 500 | 22 / 33 | 27 / 38 | 32 / 43 | 42 / 53 |
| | 1000 | 31 / 49 | 36 / 54 | 40 / 59 | 50 / 69 |

**FB3 gains nothing below 383 points:** a shorter write is padded with dark points to 383 (add-on `fb3/protocol.clj:159`), so 250 points last 12.8 ms and are dark a third of the time.

**IDN.** How a DAC joins its buffer to its scan isn't in the spec, so there are two answers: **fed** (each picture starts when its buffer time is up) and **looping** (it also finishes the picture in progress).

| Clock | Points | Buffer 0, looping | 10: fed; looping | 15 | 20 |
|---|---|---|---|---|---|
| 60 Hz | 250 | 14 / 25 | 19 / 27; 23 / 34 | 24 / 32; 28 / 39 | 29 / 37; 33 / 44 |
| | 500 | 18 / 33 | 19 / 27; 27 / 41 | 24 / 32; 32 / 46 | 29 / 37; 37 / 51 |
| | 1000 | 26 / 48 | –; 36 / 57 | –; 41 / 62 | –; 45 / 67 |
| 120 Hz | 250 | 10 / 17 | 15 / 19; 19 / 26 | 20 / 24; 24 / 31 | 25 / 29; 29 / 36 |
| | 500 | 14 / 25 | –; 23 / 34 | –; 28 / 39 | –; 33 / 44 |
| | 1000 | 22 / 41 | –; 31 / 50 | –; 36 / 55 | –; 41 / 60 |

- –: a scan longer than the tick can't be played in full, so pictures are dropped.
- We send repeating frames, which need no buffer (05 §1), so **the "0" column is the one to expect**. Add 2 scans on a Helios USB DAC: 500 points then take about 51 ms, no better than FB4 at 30.
- 120 Hz also doubles IDN's packets: the engine sends on every tick (`streaming_engine.clj:479`).

## 4. Ways to cut it, best first
Savings at 500 points, 16 lasers, mean / p99.

| # | Change | Saves | Needed buffer | Risk, and what's been said |
|---|---|---|---|---|
| 1 | **Tick at once on a press** | FB 8 / 13; IDN looping 8 / 14; at 96 lasers 5.5 / 6.5 (Model) | Same: refills don't wait for ticks. One more tick of CPU a press | Low, not built. Rejected in `low-latency` §9 on the premise that asked ticks come first |
| 2 | **Lower or measured lead** | 1 per ms: 30 → 20 saves 10, → 15 saves 15 | It *is* the buffer. 4-48 lasers, 57 min: 21 sends used over 10 ms, 3 over 15, none over 20 (Measured) | Medium: the tail. `buffer-calibration` BC4 ★ keeps 30 as the least; its B allows 20 |
| 3 | **Asked ticks** (`low-latency` P2) | FB 8 / 15 (Measured at lead 10: 7 / 14). Nearly nothing on top of #1 for presses, but faders and motion gain too | Same up to 16 lasers | Medium: CPU, below |
| 4 | **Fewer points** | FB4 and IDN: 500 → 250 saves 4 / 7. FB3: 500 → 383 saves 2 / 4, then nothing | Same | Low; changes the picture. The fit guard already thins, but only to 20 pictures a second |
| 5 | **120 Hz** | 4 / 8 | 96 lasers: worst 36.6 ms against 21.9 at 60 Hz, and only 105 ticks/s reached (Measured, 8 and 12 min) | Low at 16 or fewer; useless at 96. #1 gives twice as much for less |
| 6 | **Priority or QoS** | 0 on the mean | Lowers it, which pays for #2. Mac QoS: 106-138 episodes → 5-6 under load, but it starved the compiler at the start. Windows: done. Linux weight ×10: bad bursts 52 → 38 % (all Measured) | Medium on the Mac: warm up first |
| 7 | **Drop the driver's held points** (`low-latency` D1) | 0 to 1 | Gives 1 ms of real queue back at the same delay | Low; the owner chose to keep them (2026-12-15) |
| 8 | **Cut pictures at a dark point** (send in pieces) | Up to 7 / 12, with dark points every 100 (Model) | Same, with more writes | High. Rejected in `low-latency` §9; `buffered-pacing` BP2 B. **Safety review** |
| 9 | **Clear or overwrite the queue on a press** | Would save lead − 2 | Refilling from empty is a dark gap | FB3, FB4: no known command. ILDAWave: needs 1,280 points (43 ms) before it restarts, so slower. IDN frame mode already overwrites. **Safety review** |
| 10 | **IDN wave mode** | None. On HeliosPRO it swaps an 8 ms wait for a 40 ms buffer, about 30 worse. On a Helios USB DAC about even (Model from 05 §5) | From none to 25-40, and dry means dark | High. Rejected in `low-latency` §9 |

**#1 and #2 together:** FB4 at lead 15 gives 24 / 34, against 47 / 62 today. With 250 points as well, 20 / 26.

### #1, tick on a press
- **How:** when an event starts, stops or changes a cue, wake the clock. `run-clock` must wait on something that can be woken: today `park-until` goes back to sleep until its target (`common/timing.clj:18-28`).
- **Bounds:** merge presses, and leave at least one tick's cost, say 4 ms, between extra ticks. A burst of presses must not double the clock's load at 96 lasers.
- **Faders don't gain** unless a CC may also wake it, under the same cap.
- **IDN with a real buffer:** the extra packet falls between two slots. A DAC that queues instead of replacing would drop it or get later. Test a StageMate first.
- **Safety:** same render, same path, the safety stage still last. No safety-stage file changes. E-STOP and BLACKOUT still go by the latch (`multi_engine.clj:315`), never by a tick. But `tick!` also *releases* the latch (`show_clock.clj:312`), so a release could show light up to a tick sooner: have that reviewed. Failure still goes dark.

### #3, why asking helped, and 16 lasers or more
- **Why:** the engine's queue decides when a frame can go. A free clock's newest frame is then 0-16.7 ms old. Asked 2-3 ms ahead, it is about 2.4 ms old (Measured total less queue and half a picture).
- **Cost:** 120-146 ticks/s at 4 lasers, 418-471 at 16, near the 500 its 2 ms sharing allows. At 1.3 ms a tick the clock is then about 60 % busy (Derived).
- **At 48 a tick is 4 ms and at 96 it is 9:** a clock that never rests makes about 240 and 105 ticks/s, so it can't serve lasers spread over the cycle. It would need either refills lined up so one tick serves many, which lasts only while every picture is one tick long, or a tick that renders only the asking lasers' cues, a second render path `low-latency` §9 turned down. **Up to 16, ask; above, use #1.**
- **Safety:** the engines' waits change, so run `verify-output-lifecycle` and the output walk.

### E-STOP and BLACKOUT
- On FB3 and FB4 dark comes after the wait for a refill plus the queue: up to about one picture + lead (**Read**). So #2 and #4 make it *faster*, and a longer lead makes it slower. #1, #3 and #5 don't change it.
- **IDN on a Helios receiver may not go dark at all on `[]`** (05 §7). That comes before any latency work.

## 5. Gaps
- **Hardware only:** the FB FIFOs' real depth and clock drift (the estimate is never corrected), what an FB4 does when dry, StageMate's buffer, DAC to light.
- **Measurable here:** the handler's own time; MIDI and key delivery; the event queue during a show; #1 itself (the bench's `input-to-light` with a press tick at 4, 16 and 96); the needed lead with #1 on.
- FB3's figures borrow FB4's waits and a USB/IP mock. No FB3 run exists on current code.
- Everything is one cue on a warm app without the UI. A heavy show adds its render to stage 3.
- **Largest delay for mouse users, outside this chain:** clicks fire on release. Starting on press would beat every item above, but a drag starts with the same press.
