# Latency tracing: one recording that says where a late frame lost its time

**Status:** Proposed (2026-12-26)   **Last verified against:** `1bee69153` (this repo), idn-mock-receiver `8358d95`
**Depends on:** none   **Supersedes:** none   **Related findings:** `plans/2026-12-19-playback-latency-review/` 00 P0 ("establish an oracle")

Paths are under `src/laser_show/` unless they start with another folder. "RX:" is the idn-mock-receiver repo. **NEW** marks what doesn't exist yet.

**Tier 1 in rules, longer because it spans two repos.** It records times. It doesn't change the driver contract, a wire byte, a saved file, when a send happens, or the safety stage.

## Start here

Nothing is built. **Next is** the owner's answers below, then P1.

**What you get:** one command runs the app and the simulator together, and prints where the time went, how low the buffer got, and what the worst spikes had in common. A second command compares two runs. Both programs can also be recorded in a normal session.

**How:** both programs write their times into Java's own recorder, Flight Recorder (JFR). It already logs garbage collection, thread and CPU events, so a late frame and the pause that caused it sit in one file on one clock.

| Phase | What you get | Where |
|---|---|---|
| P1 | The app records each tick and each send | this repo |
| P2 | The simulator records each frame from arrival to GPU | RX |
| P3 | `run` and `compare`: the report, with a cause for each spike | RX |
| P4 | The first use: the simulator's garbage-collection fix, before and after | RX |
| P5 | Live numbers while you work: buffer left and late frames | RX |

P1 and P2 are independent. P3 needs both, P4 needs P3, and P5 needs P2.

### Questions for the owner

- **LT1 · Where should the clock start?** Today's numbers start at the tick, when the app decides a frame. Pressing a pad comes up to 16.7 ms earlier, plus the app's event handling, which nothing measures. Blocks the shape of P1.
  - ★ A: at the tick. It answers "where does a frame lose time", and P1 stays small.
  - B: at the press too. Costs an extra step in P1: a press's id carried from the event to the tick that first draws it.
- **LT2 · Should the garbage-collection fix (P4) be part of this?** The hour-long run already points to it (§ 2).
  - ★ A: yes. It proves the tool on a real problem, and may allow a smaller buffer.
  - B: no, tools only.
- **LT3 · Is one machine enough?** Two machines have different clocks, so times across the network need the clocks matched first.
  - ★ A: yes for now. Each program's own half can still be recorded on two machines, but not the trip between them.
  - B: add clock matching. Costs its own phase, and its error is about the network's jitter.
- **LT4 · When should the long test run?**
  - ★ A: by hand, before and after a change to the output path or the simulator.
  - B: also every week on `pop-os`. Costs an hour of its GPU a week, and someone has to read it.

Reply all ★, or name the ids you'd change.

## 1. Current behaviour (file:line)

**The app** keeps the last 1,000 ticks and the last 1,000 sends of each projector (`profiling/frame_profiler.clj:12`), about 17 s.
- `services/show_clock.clj:298` calls `record-tick!` (`profiling/frame_profiler.clj:61`): tick number, start, publish.
- `backend/streaming_engine.clj:401` calls `record-send!` (`profiling/frame_profiler.clj:76`): the tick it drew, when the engine took it, the frame's time, the send's time, a buffered driver's queue.
- The status bar shows one second of it (`recent-stats`, `profiling/frame_profiler.clj:103`). Nothing reaches a file.
- No sample has the packet's sequence number (`idn/driver.clj:124`), so a send can't be matched to its arrival.
- The only JFR event is each tick's render (`profiling/jfr_profiler.clj:22`). It needs a Java class compiled by hand first (`build.clj:129`), and is silent without it.

**The simulator** (RX) shows one frame's CPU and GPU time (`gpu/idn_mock/sim/preview.clj:205`). It keeps no history, and doesn't say how much of `--latency-ms` is left.

**The harness** (RX: `dev/e2e/`, `docs/performance.md` § End to end) gives the numbers we have by replacing 11 functions as the programs start, two of them private. A rename breaks it. It has its own file formats, two sets of probes and two Python scripts, and matches garbage collection by hand.

## 2. Root cause

The times exist, but in two programs, in memory, without a shared key. So each question needs new probes, and "why was this frame late" can't be answered from the report.

What matching them can show, done by hand on the hour-long run (`--latency-ms` 50, 4 lasers, raw files in `pop-os:~/bench/e2e-latency/out/soak60-*`):

| Moments when the buffer was used | Count | Within 20 ms of a garbage-collection pause (over 2 ms) | Expected by chance |
|---|---|---|---|
| over 12 ms | 52 | 50 | 14 to 17 |
| over 8 ms | 160 | 142 | 36 to 47 |
| over 6 ms | 836 | 518 | 146 to 163 |

- 14,911 of the simulator's 15,106 pauses that hour are "G1 Humongous Allocation": about four a second.
- G1 treats an object of half a region or more specially. The region is 2 MB, and each preview image is a fresh 960 × 540 × 4 = 2,073,600-byte array (RX: `gpu/idn_mock/gpu.clj:726` `unpad`), 60 a second. That is the likely trigger; the log doesn't name the object, so it is *unverified* until P4.
- The match in time is by fitting the two clocks together, good to about 1 ms. P3 replaces that with a shared clock.

## 3. Reuse / extend

| Existing thing | How it's reused |
|---|---|
| `record-tick!`, `record-send!` | They also emit the JFR event. Their callers don't change, so `streaming_engine.clj` and the show clock's order stay as they are |
| `profiling/jfr_profiler.clj` | Keeps its place; its events are made at run time with `jdk.jfr.EventFactory`, so the compile step goes |
| `:jfr` alias (`deps.edn:113`) | Records the new events with no setup |
| RX: `dev/e2e/run.sh`, its scenes | Stays the one command; starts JFR in place of the probes |
| RX: `stages.py`, `soak.py` | Their join rules move to the report, then they're deleted |

**JFR's cost, measured** (M1, JDK 25, ZGC, a probe of one 6-number event; machine load not controlled):

| | Cost |
|---|---|
| Recording off, checked first | 0.3 to 0.6 ns |
| Recording on, each event | 50 to 57 ns, 80 bytes allocated |
| On disk | about 30 bytes an event |
| JFR's time against `System/nanoTime` | steady within 53 µs over 2 s |

At 4 lasers that is about 0.1 GB an hour. At 200 lasers, two events a send, about 24,000 events a second: 1.3 ms of CPU a second (computed, *unverified*).

## 4. Changes per namespace

### P1 · The app
- `laser-show.profiling.jfr-profiler` (existing): `event-factory [name fields]` **NEW**, `enabled? [factory]` **NEW**, one emit fn an event. Fields are longs and strings, times are `System/nanoTime`.
  - An event is made only after `enabled?` says yes, so with no recording nothing is allocated.
  - `laser_show.Clock` **NEW**: JFR's time beside `nanoTime`, once a second from the show clock, so JFR's own events can be put on our clock.
- `laser-show.profiling.frame-profiler` (existing): `record-tick!` and `record-send!` emit `laser_show.Tick` and `laser_show.Send`.
- `laser-show.idn.driver` (existing, `:113`): `send-frame!` takes the `ctx` it ignores today (`:180`) and emits `laser_show.IdnPacket`: projector's port, sequence number, tick, encode start, socket call, return.
- `laser-show.services.show-clock` (existing, `:72`): `record-render!` goes. Its point and effect counts move into `Tick`, still counted only while recording.
- **Deleted:** `java/`, `compile-java`, `clean-java` and `jfr-class-dir` in `build.clj`, `"classes"` in `deps.edn:1`, the setup step in `docs/PROFILING.md`.

FB3, FB4 and ILDAWave get `Send`, with their queue, and no change to the add-ons. They have no packet event, so their report stops at the send.

### P2 · The simulator (RX)
- `idn-mock.trace` (**NEW**, `src/`): the same small event maker. It is a copy because RX's `src/` may never require laser-show (its `AGENTS.md`, Own words).
- `idn-mock.sim.replay` (`:85`): the `:frame` event gets `:seq`, optional in `docs/ADDONS.md` § 4, so other kinds still work.
- `idn-mock.sim.live` (`:87`): emits `idn_mock.Arrival` after decoding.
- `idn-mock.sim.timeline` (`:117`, pure): with `:trace? true` it keeps the scan start of each new frame in the timeline, for the preview to read and clear. Off, it keeps nothing.
- `idn-mock.sim.preview` (`:129`): emits `idn_mock.Fed`, with the buffer left, and `idn_mock.Drawn`. `start-view!` (`:187`) emits `idn_mock.Shown` when the window takes the image.
- `idn-mock.sim.render` (`:1601`): `submit-frame!` hands its callback the times of the GPU submit as well as `gpu-ms`.

`receiver.clj` isn't touched: another session has uncommitted work there (the buffer monitor, `idn-mock.buffer`).

### P3 · The report (RX)
- `e2e.report` (**NEW**, `dev/e2e/report.clj`): reads the two `.jfr` files with `jdk.jfr.consumer`. Pure fns over plain maps, then printing.
  - `join [events]`: one row a frame, tick to image.
  - `stages [rows]`, `buffer [rows latency-ms]`: the two tables we have now.
  - `spikes [rows pauses]`: the worst moments, each with a cause, and how often that cause would match by chance.
  - `compare-runs [a b]`: p50, p99 and max side by side.
- `run.sh` writes `target/e2e/<tag>/`: `app.jfr`, `sim.jfr`, `summary.edn` (commits, JDK, machine, load, settings, results).
- **Deleted:** the five probe files and both Python scripts, once the report matches them (§ 8).

### P4 · Garbage collection (RX)
Three arms, interleaved, an hour each at `--latency-ms` 50 with 4 lasers: as now; `-XX:G1HeapRegionSize=8m`; the image array reused. Keep the simplest one that stops the humongous pauses. Then an hour at the lowest setting the data supports, and update `docs/performance.md`.

### P5 · Live numbers (RX)
- The preview's status line (`preview.clj:205`) adds `buffer: 21 of 30 ms left at worst, 0 late (last minute)`.
- One log line a minute, only when a frame was late or less than 5 ms was left.

## 5. State placement

| Key / path | Lives in | Written by | Undo/dirty? |
|---|---|---|---|
| JFR event factories | a `delay` in each program's event namespace | first use | no |
| The app's rings | as now | as now | no |
| The simulator's last minute (P5) | an atom in the preview's `ctx` | its render thread | no |

No app state, event or effect changes.

## 6. Data examples and invariants

```clojure
{:event "laser_show.Tick"      :tick 812 :start-ns 100 :published-ns 600100 :points 260 :effects 0}
{:event "laser_show.Send"      :tick 812 :projector "p0" :driver "idn" :taken-ns 700100 :frame-ns 120000 :send-ns 150000 :sent-ns 970100 :queued-us -1}
{:event "laser_show.IdnPacket" :tick 812 :port 7300 :seq 4411 :start-ns 850100 :socket-ns 880100 :sent-ns 960100}
{:event "idn_mock.Arrival"     :unit "U0" :port 7300 :seq 4411 :arrived-ns 980100 :decoded-ns 1270100}
{:event "idn_mock.Fed"         :unit "U0" :arrived-ns 980100 :fed-ns 9470100 :left-ns 22400000 :render 5012}
{:event "idn_mock.Drawn"       :render 5012 :start-ns 9480100 :geometry-ns 11300000 :submitted-ns 13200000 :image-ns 20100000}
```

Causes, from what overlaps the time between arrival and feed:

| Overlap | Cause |
|---|---|
| a 4.5 ms pause in the simulator | `:gc-sim`, with the pause's name |
| no pause, a late render start | `:render-late` |
| a gap over 1.5 intervals before the arrival, a 3 ms pause in the app | `:gc-app` |
| the same gap, no pause | `:app-late` |
| none of these | `:unknown`, never guessed |

Invariants:
1. With no recording, a tick and a send allocate what they do today.
2. A frame that was sent and not drawn is counted, never dropped from the report without a line.
3. A frame's stages add up to its total.
4. Every table says how many frames it covers, and leaves out the first 15 s (stages) or 30 s (soak).
5. A failed emit never reaches the caller: a trace can't darken a laser.

## 7. Risks

- **The recorder adds its own delays.** P3 runs with and without JFR and compares the image gaps, the one number the simulator can count without it.
- **`send-frame!` is on the output path.** P1 adds a clock read and a flag check. The scorecard's `:encode` must not rise.
- **Formal models:** P1 leaves the files `verify-output-lifecycle` and `verify-safety-stage` cover alone. If that changes, run both.

## 8. Tests (named test vars + fixtures)

**P1**
- `laser-show.profiling.jfr-profiler-test/events-need-no-setup-test` **NEW**: a `Recording` in the test, one event of each kind, read back with its fields.
- `laser-show.profiling.frame-profiler-test/recording-a-send-allocates-only-the-sample-test` and its tick twin: unchanged, green.
- `laser-show.idn.driver-test/a-packet-event-carries-the-sequence-sent-test` **NEW**: loopback, the event's `:seq` is the datagram's.
- `laser-show.services.show-clock-test/render-counts-points-only-while-jfr-records-test`: moved to the `Tick` event.
- `laser-show.perf.scorecard-test/allocation-scorecard-test`: no metric rises.

**P2 (RX)**
- `idn-mock.sim.timeline-test/a-traced-frame-says-when-its-scan-starts-test` **NEW**, and the samples are the same with `:trace?` on and off.
- `idn-mock.sim.preview-test` (GPU): a frame sent gives one `Arrival`, `Fed` and `Drawn` that join.
- `idn-mock.scorecard-test`: no metric rises.

**P3 (RX)**
- `e2e.report-test` **NEW**, on hand-made events: `stages-add-up-test`, `a-lost-frame-is-counted-test`, `a-spike-names-its-pause-test`, `an-unexplained-spike-says-unknown-test`.
- **Before the old probes go:** both run at once for 60 s with 4 lasers. Each stage's p50 agrees within 0.2 ms, and the counts of late frames are equal.

**P4:** the three arms' `summary.edn`, compared; numbers quoted from `pop-os` with nothing else using the GPU lock.

## 9. Out of scope / alternatives considered

- **Light from a real laser.** This stops at the simulator. The optical test is the latency review's P0.
- **Prometheus and Grafana** (both already run on `pop-os`). They sample every few seconds, and the question is about single frames 10 ms late. `summary.edn` could feed them later.
- **OpenTelemetry.** A dependency and an exporter in a real-time path, for what JFR has built in.
- **Longer rings in memory.** They'd give history, but not garbage collection on the same clock.
- **Refactor, not replace:** the profiler stays. The Java event class and the probes are deleted in the phase that replaces them.
