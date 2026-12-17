# Output latency on loopback: IDN, ILDAWave, FB4, FB3

**Status:** Review (2026-12-16)   **Last verified against:** `5ad5a88d` (host); laser-show-pangolin-addon `ac3bb0f`, laser-show-ildawave-addon `17e7d23`, idn-mock-pangolin-addon `374768f`, idn-mock-receiver `e5620d1` (`unit-kinds`)
**Depends on:** none   **Supersedes:** none   **Related findings:** none

## Start here

The owner asked for the latency of frames through IDN, ILDAWave (ILW), FlashBack 4 and FlashBack 3. No hardware here, so everything runs on loopback, in one JVM, through the real streaming engine (`backend/streaming_engine.clj`: the push loop for IDN, the pull loop for the three buffered drivers) and the real drivers, into the fakes and mocks of each device. The harness was `dev/laser_show/latency_bench.clj` with a `:latency-bench` alias on local checkouts of the add-ons and mocks (not on master: it needs those sibling repos and an unpinned idn-mock-receiver; read it with `git show c35526f1:dev/laser_show/latency_bench.clj`); Every run's raw numbers were in `results.edn`, read with `git show c35526f1:plans/2026-12-17-latency-bench/results.edn`; 

```bash
clj -M:mac-arm:dev:latency-bench 15 3            # every path, 15 s runs, 3 reps (about 20 min)
clj -M:mac-arm:dev:latency-bench 15 3 fb4 fb3    # some paths
```

It needs the add-ons and mocks checked out beside this repo (`../laser-show-pangolin-addon`, `../laser-show-ildawave-addon`, `../idn-mock-pangolin-addon`, `../idn-mock-receiver` on its `unit-kinds` branch, which the FB mocks need). This run used read-only checkouts elsewhere, given to the CLI with `-Sdeps` over the alias.

**Headline** (p50, ms, 30 kpps, 60 fps; motion-to-photon = from `:rendered-at-ns` to when the frame's first point is drawn):

| | 500 pts | 1500 pts |
|---|---|---|
| IDN (push) | 3.9 (0–17 by phase) | 2.3, but only 1 frame in 3 is ever drawn |
| ILW, lead 15 / 30 / 60 | 14.9 / 29.8 / 60.0 | 14.3 / 29.1 / 59.1 |
| FB4, lead 15 / 30 / 60 | 13.4 / 28.4 / 58.5 | 12.6 / 27.8 / 57.5 |
| FB3, lead 15 / 30 / 60 | 12.9 / 28.1 / 58.0 | 12.1 / 27.1 / 57.2 |

- For the buffered drivers the lead is the latency: motion-to-photon is the lead within about −3 to +1 ms, and the send path adds only 0.3 to 2.2 ms (p50) of it.
- The content's age at the photon (from the show-clock tick the frame was drawn from) is 6 to 16 ms more than that, because the pull loop draws from the newest tick, which is up to a frame old.
- IDN's latency is the DAC's frame mode: up to one frame's scan time, set by the phase between the app's 60 Hz and the DAC's frame repeats.
- A 1500-point frame takes 50 ms to scan at 30 kpps. So the content updates only 20 times a second (buffered), or IDN drops 2 frames in 3.
- Findings worth acting on are in §5. The biggest is that FB4's held-back tail eats into the lead: an ideal FIFO fed with what the FB4 mock received ran dry at leads of 15 and 30 ms.

## 1. Method

**One JVM, one clock.** Every timestamp is `System/nanoTime` in the same process: the engine's ctx, the driver wrapper, and the device's arrival stamp.

**Show clock.** A 60 Hz thread calls `show-time/publish!` with `{:at-ns now}`, and `show-time/set-clock-running! true`. So the push engine waits on the real `show-time/frame-signal`, as it does under the show clock.

**Engine and drivers.** Each run calls `se/create-driver-engine` (`:fps 60 :scan-rate 30000 :frame-signal show-time/frame-signal :lead-ms-of (constantly lead)`), then `se/start!`, and at the end `se/stop-all!`.
- The driver map is the real one, with `:send-frame!` wrapped to record the call, its return and the ctx.
- Each driver gets an empty `URLClassLoader` as `::driver/loader`, so `driver/with-loader` swaps the context classloader as it does for an add-on.
- The add-ons' code is loaded from source on the classpath, not from jars through `output/addons.clj`.

**Frames.** Each frame is a circle of 499 lit points (or 1499), after a dark marker point at y = −0.96 whose x carries the frame's number mod 256.
- For a pull request, the provider repeats the frame whole up to `:point-budget` with `point-budget/fill`, as `projector-frame` does, and stamps it with the tick's `:tick` and `:at-ns`.
- No composition, effects or safety zone run (§6). The engine's `frame-rules/sanitize-frame` does run.

**Finding a frame at the device.** For each path the harness keeps the decoded points the device saw, with their arrival time, and records the first point of each new marker. Each marker is matched to the send that carried it.

| Path | Device | Arrival (measured) | Play time |
|---|---|---|---|
| IDN | `idn-mock.receiver` (the mock receiver `output-watch` uses) | the receiver thread's `:ns`, taken after `DatagramSocket.receive` | **Modelled**, frame mode. A frame repeats until a newer one arrives. The newer one starts at the end of the current repetition, and one replaced before it starts is never drawn |
| ILW | the add-on's `test/ildawave/ilw/fake_board.clj` | `:last-points-ns` of the datagram that holds the marker | **The fake's own FIFO**: the board's queue at arrival (drained in real time, prefill start as its firmware), plus the marker's index, ÷ rate |
| FB4 | idn-mock-pangolin-addon's `:pangolin/fb4` unit, native TCP, the mock's key table | the unit's TCP read time (`:received-ns` → `:last-ns`) | **Modelled**: an ideal FIFO at the session's 30 kpps, fed with each E02's arrival and points. The unit has no FIFO (its `docs/fb4.md`: "No FIFO, pacing") |
| FB3 | the mock's `:pangolin/fb3` unit, through the mock's USB/IP backend (`interop/flashback_mock/fb3/usbip_backend.clj`) with the real `fb3/make-driver` | the transfer's completion in the mock's FIFO model (`:last-ns`, when its last packet was taken) | **Modelled** with the mock's own drain law: an ideal FIFO at the transfer's rate. It is checked against the mock's device state (`flashback-mock.fb3.device/tick`) in the *device − driver estimate* column |

For ILW and FB3 a sampler also reads, every 10 ms, the device's queue (the fake's state, the mock's device state) against the driver's own estimate (its pacer), as *device − driver estimate*.

**Settings.** 30 kpps, 60 fps, a lead of 15, 30 and 60 ms for the buffered drivers, and frames of 500 and 1500 points.
- Each run lasts 15 s. The first 3 s are dropped, leaving 12 s per run.
- There are 3 reps, interleaved (all configs, then all again). Each path first gets a 5 s warm-up run, which is dropped.
- The JVM runs with `-XX:+UseZGC -XX:NewRatio=1 -XX:CompileThresholdScaling=0.1`, as the app's `:laser-show` alias does.
- Tables give p50 / p95 / p99 / max, in ms. p50 is the median of the three runs' p50s; p95, p99 and max are the worst run's.

**Machine.** Apple M1 (8 cores), 16 GB, macOS 27.2.1, OpenJDK 25.0.5 (Homebrew).
- At the run's start: `Machine: Mac OS X aarch64, 8 cores, load 4.0, Java 25.0.5.0.3, other busy JVMs: 65427 (146%)`. That JVM was gone by the first measured run.
- At the end: `Machine: Mac OS X aarch64, 8 cores, load 1.3, Java 25.0.5.0.3, no other busy JVM`.
- A watcher checked for other busy JVMs every second through every run. One run overlapped one, and it was run again. The other 59 saw none.
- In that run the watcher didn't count other kinds of process. The harness now also flags any time all other processes together pass 150 % CPU (`other-cpu-limit`), and runs that run again.
- A later full run overlapped an ffmpeg and Blender job (load up to 79). It showed p95s of seconds and engine underruns, so it is not used.

## 2. Results

Latencies, in ms:

| Path | pts | lead | render→wire | queue (play) | motion-to-photon | tick→photon | send gap | sends/s | played/arrived/sent |
|---|---|---|---|---|---|---|---|---|---|
| idn | 500 | – | 0.7 / 1.0 / 1.4 / 3.9 | 3.3 / 5.2 / 5.3 / 5.4 | 3.9 / 5.5 / 5.6 / 5.6 | 4.0 / 5.5 / 5.6 / 5.6 | 16.7 / 18.2 / 19.2 / 22.5 | 60.0 | 2152/2161/2161 |
| idn | 1500 | – | 0.8 / 2.2 / 2.3 / 2.3 | 1.4 / 17.2 / 17.9 / 18.5 | 2.3 / 19.0 / 19.3 / 19.3 | 2.4 / 19.0 / 19.3 / 19.4 | 16.7 / 18.1 / 18.6 / 23.9 | 60.0 | 720/2161/2161 |
| ilw | 500 | 15 | 0.3 / 0.5 / 0.6 / 1.3 | 14.6 / 16.1 / 16.2 / 16.2 | 14.9 / 16.3 / 16.3 / 16.4 | 28.1 / 29.5 / 29.5 / 29.6 | 16.7 / 18.0 / 18.5 / 19.1 | 60.0 | 2160/2160/2160 |
| ilw | 500 | 30 | 0.4 / 0.6 / 0.6 / 2.4 | 29.5 / 30.2 / 30.3 / 30.4 | 29.8 / 30.5 / 30.5 / 30.6 | 45.4 / 46.6 / 46.7 / 46.7 | 16.7 / 18.0 / 18.5 / 19.0 | 60.0 | 2160/2160/2160 |
| ilw | 500 | 60 | 0.3 / 0.6 / 0.8 / 2.2 | 59.6 / 61.4 / 61.5 / 61.5 | 60.0 / 61.5 / 61.6 / 61.6 | 69.8 / 70.5 / 70.7 / 70.7 | 16.7 / 18.0 / 18.5 / 18.9 | 60.0 | 2160/2160/2160 |
| ilw | 1500 | 15 | 0.5 / 1.0 / 1.2 / 5.2 | 14.0 / 16.4 / 16.6 / 16.7 | 14.3 / 16.8 / 17.0 / 17.0 | 20.0 / 22.3 / 22.3 / 22.4 | 50.0 / 51.7 / 52.3 / 54.1 | 20.2 | 720/720/720 |
| ilw | 1500 | 30 | 0.5 / 1.1 / 1.3 / 1.5 | 28.5 / 29.9 / 30.2 / 30.3 | 29.1 / 30.5 / 30.6 / 30.6 | 35.3 / 37.6 / 37.7 / 37.7 | 50.0 / 51.8 / 52.4 / 52.7 | 20.1 | 720/720/720 |
| ilw | 1500 | 60 | 0.6 / 1.0 / 1.6 / 3.9 | 58.4 / 60.0 / 60.4 / 60.4 | 59.1 / 60.5 / 60.6 / 60.6 | 70.5 / 71.7 / 71.8 / 71.8 | 50.0 / 51.7 / 52.3 / 52.7 | 20.2 | 720/720/720 |
| fb4 | 500 | 15 | 0.6 / 1.2 / 1.3 / 2.8 | 12.6 / 13.5 / 13.7 / 13.7 | 13.4 / 14.0 / 14.0 / 14.0 | 24.1 / 26.8 / 26.9 / 26.9 | 16.7 / 18.0 / 18.7 / 19.5 | 60.0 | 2160/2160/2160 |
| fb4 | 500 | 30 | 0.5 / 1.2 / 1.6 / 6.9 | 27.7 / 28.5 / 28.7 / 28.8 | 28.4 / 28.9 / 29.0 / 29.0 | 38.2 / 39.0 / 39.1 / 39.1 | 16.7 / 18.0 / 18.5 / 20.4 | 60.0 | 2160/2160/2160 |
| fb4 | 500 | 60 | 0.6 / 1.2 / 1.3 / 4.9 | 57.7 / 58.5 / 58.7 / 58.7 | 58.5 / 58.9 / 59.0 / 59.0 | 71.3 / 73.6 / 73.7 / 73.7 | 16.7 / 18.0 / 18.8 / 19.1 | 60.0 | 2160/2160/2160 |
| fb4 | 1500 | 15 | 2.2 / 3.0 / 3.1 / 3.3 | 10.8 / 13.1 / 13.2 / 13.4 | 12.6 / 13.9 / 14.0 / 14.1 | 21.8 / 25.2 / 25.3 / 25.3 | 49.9 / 51.8 / 52.3 / 52.4 | 20.1 | 720/720/720 |
| fb4 | 1500 | 30 | 2.1 / 3.0 / 3.1 / 3.1 | 25.8 / 28.1 / 28.3 / 28.3 | 27.8 / 28.9 / 29.0 / 29.0 | 35.8 / 38.2 / 38.2 / 38.2 | 50.0 / 51.6 / 52.1 / 52.3 | 20.1 | 720/720/720 |
| fb4 | 1500 | 60 | 1.5 / 3.0 / 3.2 / 3.5 | 55.9 / 57.8 / 58.2 / 58.3 | 57.5 / 58.9 / 59.0 / 59.0 | 71.4 / 73.0 / 73.1 / 73.1 | 50.0 / 51.6 / 52.2 / 52.5 | 20.2 | 720/720/720 |
| fb3 | 500 | 15 | 0.7 / 1.3 / 1.4 / 2.7 | 12.0 / 13.2 / 13.3 / 13.4 | 12.9 / 13.6 / 13.7 / 13.7 | 21.6 / 23.8 / 23.9 / 23.9 | 16.7 / 17.8 / 18.5 / 19.4 | 60.0 | 2160/2160/2160 |
| fb3 | 500 | 30 | 0.7 / 1.2 / 1.4 / 3.9 | 27.3 / 28.2 / 28.4 / 28.5 | 28.1 / 28.7 / 28.7 / 28.7 | 35.5 / 36.5 / 36.6 / 36.7 | 16.7 / 17.7 / 18.2 / 19.0 | 60.0 | 2160/2160/2160 |
| fb3 | 500 | 60 | 0.6 / 1.3 / 1.4 / 2.9 | 57.1 / 58.1 / 58.3 / 58.4 | 58.0 / 58.6 / 58.7 / 58.7 | 68.7 / 70.2 / 70.3 / 70.3 | 16.7 / 17.9 / 18.6 / 19.1 | 60.0 | 2160/2160/2160 |
| fb3 | 1500 | 15 | 1.4 / 3.0 / 3.1 / 3.9 | 10.3 / 12.0 / 12.5 / 12.7 | 12.1 / 13.3 / 13.4 / 13.5 | 19.4 / 20.5 / 20.6 / 20.6 | 50.0 / 51.6 / 52.1 / 52.5 | 20.1 | 720/720/720 |
| fb3 | 1500 | 30 | 1.4 / 3.0 / 3.2 / 4.1 | 25.3 / 27.2 / 27.7 / 27.9 | 27.1 / 28.4 / 28.5 / 28.5 | 36.1 / 43.0 / 43.2 / 43.2 | 49.9 / 51.6 / 52.2 / 52.3 | 20.1 | 720/720/720 |
| fb3 | 1500 | 60 | 1.8 / 3.0 / 3.1 / 3.2 | 55.2 / 57.0 / 57.6 / 57.9 | 57.2 / 58.4 / 58.5 / 58.5 | 68.7 / 69.9 / 70.0 / 70.0 | 50.0 / 51.7 / 52.2 / 52.5 | 20.1 | 720/720/720 |

What the latency is made of:

| Path | pts | lead | render→call | send-frame! call | play − present-at | device − driver estimate | underruns engine / ideal FIFO |
|---|---|---|---|---|---|---|---|
| idn | 500 | – | 0.2 / 0.2 / 0.2 / 0.6 | 0.4 / 0.6 / 0.7 / 0.9 | 3.9 / 5.5 / 5.6 / 5.6 | – | 0 / – |
| idn | 1500 | – | 0.2 / 0.6 / 0.6 / 0.7 | 0.5 / 1.5 / 1.5 / 1.7 | 2.3 / 19.0 / 19.3 / 19.3 | – | 0 / – |
| ilw | 500 | 15 | 0.1 / 0.2 / 0.2 / 0.4 | 0.3 / 0.7 / 0.8 / 1.1 | 1.5 / 2.4 / 2.4 / 2.4 | 1.5 / 2.4 / 2.4 / 3.6 | 0 / 0 |
| ilw | 500 | 30 | 0.1 / 0.2 / 0.2 / 1.0 | 0.4 / 0.7 / 0.9 / 2.4 | 1.4 / 1.6 / 1.6 / 1.6 | 1.4 / 1.6 / 1.6 / 4.2 | 0 / 0 |
| ilw | 500 | 60 | 0.1 / 0.2 / 0.3 / 1.1 | 0.3 / 0.8 / 0.9 / 2.1 | 1.8 / 2.7 / 2.7 / 2.7 | 1.8 / 2.6 / 2.6 / 2.6 | 0 / 0 |
| ilw | 1500 | 15 | 0.3 / 0.6 / 0.7 / 5.1 | 0.9 / 1.9 / 2.2 / 2.5 | 1.4 / 3.1 / 3.1 / 3.1 | 1.4 / 3.0 / 5.7 / 11.0 | 0 / 0 |
| ilw | 1500 | 30 | 0.3 / 0.6 / 0.7 / 0.7 | 0.9 / 1.8 / 1.9 / 2.9 | 1.2 / 1.7 / 1.7 / 1.7 | 1.2 / 1.7 / 3.8 / 11.8 | 0 / 0 |
| ilw | 1500 | 60 | 0.4 / 0.6 / 0.8 / 2.5 | 1.1 / 1.9 / 2.4 / 3.5 | 1.6 / 1.7 / 1.7 / 1.7 | 1.6 / 1.7 / 4.3 / 12.1 | 0 / 0 |
| fb4 | 500 | 15 | 0.1 / 0.2 / 0.3 / 0.8 | 0.4 / 0.9 / 1.0 / 2.1 | 0.1 / 0.1 / 0.1 / 0.1 | – | 0 / 8 |
| fb4 | 500 | 30 | 0.1 / 0.2 / 0.2 / 1.1 | 0.3 / 0.9 / 1.0 / 2.6 | 0.0 / 0.1 / 0.1 / 0.1 | – | 0 / 6 |
| fb4 | 500 | 60 | 0.1 / 0.2 / 0.2 / 0.8 | 0.4 / 0.9 / 1.0 / 2.1 | 0.0 / 0.0 / 0.1 / 0.1 | – | 0 / 0 |
| fb4 | 1500 | 15 | 0.4 / 0.6 / 0.7 / 0.7 | 1.7 / 2.3 / 2.4 / 2.5 | 0.1 / 0.1 / 0.1 / 0.1 | – | 0 / 9 |
| fb4 | 1500 | 30 | 0.4 / 0.6 / 0.6 / 0.7 | 1.6 / 2.3 / 2.4 / 2.8 | 0.0 / 0.0 / 0.0 / 0.0 | – | 0 / 0 |
| fb4 | 1500 | 60 | 0.3 / 0.6 / 0.6 / 1.0 | 1.1 / 2.3 / 2.4 / 2.7 | 0.0 / 0.1 / 0.1 / 0.1 | – | 0 / 0 |
| fb3 | 500 | 15 | 0.1 / 0.2 / 0.2 / 1.0 | 1.1 / 1.9 / 2.1 / 6.2 | -0.6 / -0.2 / -0.2 / -0.2 | -0.5 / -0.2 / 16.3 / 17.6 | 0 / 0 |
| fb3 | 500 | 30 | 0.1 / 0.2 / 0.2 / 1.4 | 1.0 / 1.9 / 2.1 / 9.2 | -0.4 / -0.2 / -0.2 / -0.2 | -0.4 / -0.2 / 15.9 / 17.4 | 0 / 0 |
| fb3 | 500 | 60 | 0.1 / 0.2 / 0.3 / 0.8 | 0.9 / 2.0 / 2.3 / 4.3 | -0.5 / -0.3 / -0.3 / -0.3 | -0.5 / -0.3 / 16.0 / 17.5 | 0 / 0 |
| fb3 | 1500 | 15 | 0.2 / 0.6 / 0.6 / 1.9 | 1.8 / 3.9 / 4.1 / 4.2 | -0.6 / -0.5 / -0.5 / -0.5 | -0.6 / -0.4 / 48.3 / 51.3 | 0 / 1 |
| fb3 | 1500 | 30 | 0.3 / 0.6 / 0.6 / 1.9 | 2.0 / 4.0 / 4.5 / 6.1 | -0.5 / -0.4 / -0.4 / -0.4 | -0.5 / -0.4 / -0.4 / 51.2 | 0 / 0 |
| fb3 | 1500 | 60 | 0.4 / 0.6 / 0.6 / 0.8 | 2.5 / 4.0 / 4.2 / 4.4 | -0.5 / -0.4 / -0.4 / -0.4 | -0.5 / -0.4 / 47.6 / 51.7 | 0 / 0 |

What the columns mean:
- *render→wire* runs from `:rendered-at-ns` to the marker's arrival at the device. It is *render→call* (provider, sanitize and the TCCL swap) plus the part of *send-frame! call* before the marker's bytes left, plus the loopback hop.
- *queue (play)* runs from that arrival to when the marker is drawn.
- *motion-to-photon* is the two together.
- *tick→photon* is measured from the show-clock tick the frame's content came from.
- *send gap* is the time between two `:send-frame!` calls.
- *play − present-at* is how far off the engine's own prediction (`:present-at-ns`, §1.6a) was. For IDN, `:present-at-ns` is `:rendered-at-ns`, so this column repeats motion-to-photon.
- *device − driver estimate* is the device's queue minus the driver pacer's, sampled. Its p50 is the steady offset. Its p99 and max values near one frame (16 to 51 ms) for FB3 are samples that landed between the mock taking a transfer and the driver's `sent!` after the write returned, not offsets.
- *Underruns engine* is the engine's `:underruns` (the estimate reaching zero).
- *Ideal FIFO* counts the times, after the warm-up, that the FIFO the harness models from the arrivals was empty when points arrived. The FB3 mock's own `:problems` reported 1, 1 and 2 underruns per session at 1500 points and a 15 ms lead (warm-up included). It reported none elsewhere.

`with-loader`, timed alone: 7.2 ns a call with an add-on loader and 4.6 ns without, on the same machine, alone (`Mac OS X aarch64, 8 cores, load 1.2, … no other busy JVM`).

## 3. What is measured and what is modelled

- **Measured:**
  - The engine's cadence and the provider's and driver's time.
  - The loopback hop to each device, and the device process's arrival stamp.
  - The ILW fake's queue, which it drains in real time by its own model.
  - The FB3 mock's FIFO state, from its own model.
- **Modelled:**
  - IDN's play time (frame mode, above).
  - FB4's play time, from an ideal FIFO fed by arrivals.
  - FB3's play time, from an ideal FIFO with the mock's drain law. The mock's own FIFO agrees with the driver's estimate to −0.2 to −0.6 ms, so the two models match.
- **Not in it:**
  - Composing a show's frame (cues, effects, the safety zone, `:composed`'s deref on the engine thread).
  - The network or USB itself.
  - What the DAC does between its FIFO and the galvos.

## 4. Where the latency goes

1. **Lead.** For ILW, FB4 and FB3, motion-to-photon is the lead.
   - The pull loop refills when the queue is about 1 ms below the target (`pull-step`, `streaming_engine.clj:459`).
   - The new frame's first point then queues behind what is there. That point is drawn lead − 0 to 3 ms after render.
   - Halving the lead halves the latency, and nothing else in the path comes close: the send path is 0.3 to 2.2 ms p50.
2. **Transport and driver, measured.** render→wire p50 (p95) is:
   - ILW: 0.3 to 0.6 (≤ 1.1) ms, as 80-point datagrams.
   - IDN: 0.7 to 0.8 (≤ 2.2) ms. One datagram per frame.
   - FB3: 0.7 / 1.4 ms (≤ 3.0) ms, USB/IP on loopback. `send-frame!` blocks until the mock's `RET_SUBMIT`: 1 to 2.5 ms.
   - FB4: 0.6 / 2.2 (≤ 3.0) ms. `send-frame!` takes 1.7 ms for 1500 points against 0.4 ms for 500: E02 encoding, DES-CBC and the TCP write (the split between them is unverified).
   - The provider, `sanitize-frame` and `with-loader` together take 0.1 to 0.4 ms (render→call). The add-on classloader swap is 2.6 ns a call, nothing.
3. **Snapshot age.** tick→photon is 6 to 16 ms more than motion-to-photon on the buffered paths. The pull provider reads the newest tick (`multi_engine.clj:198`), which is 0 to 16.7 ms old. Its send cadence follows the device's drain, not the clock, and the two lock into a phase that stays put for the run. IDN's push loop sends right after each tick, so its content is 0.1 ms old.
4. **Frame size.** 1500 points at 30 kpps scan in 50 ms, three of the app's frame intervals.
   - *Buffered:* the engine sends a 1500-point frame every 50 ms (20/s), so the content updates 20 times a second. The first point is about as late as with 500 points (the table), but the last point of each frame is drawn 50 ms after the first.
   - *IDN:* frames still go out at 60/s. The DAC can draw only one in three (720 of 2161 were drawn in the model), so motion is sampled at 20 Hz and 2/3 of the bandwidth is wasted. The engine's `:scan-limited?` stat says so.
   - 500 points at 30 kpps is one frame interval, the most a frame can hold without either effect.
5. **IDN's frame phase.** With 500 points a frame scans in 16.67 ms, the app's interval. The wait for the current repetition to end is therefore set by the phase between the two clocks, and it barely moves within a run. Runs on this machine gave motion-to-photon p50s of 0.9, 1.8, 2.6, 3.9, 4.9 and 14.0 ms. Over a show the phase drifts (two crystals), so expect anywhere from 0 to 16.7 ms, with an average of 8.3 ms. Near a phase of 0, jitter puts two frames into one repetition and one is never drawn: 9 of 2161 here, 324 of 2161 in another run.
6. **Send cadence.** Every path sends at 60/s (500 points) or 20/s (1500 points). The p99 gap is 18.5 to 19.2 ms and the max 19 to 24 ms, with no stalls in the measured runs.

## 5. Findings and candidates

1. **FB4's held-back tail counts as queued but isn't on the device.**
   - The pacer's `buffer-state` adds the held points to `:queued-points` (laser-show-pangolin-addon `src/pangolin/flashback/pacing.clj:54`).
   - The FB4 driver holds up to a third of the queue and frame (`hold-size`, `pacing.clj:85`, called with min-write 1 at `src/pangolin/flashback/fb4/connection.clj:67`). That is about 300 points (10 ms) of a 500-point frame at a 30 ms lead.
   - So the device's own FIFO is lead − held − one frame before the next arrives, about 3 ms of margin at a 30 ms lead. The ideal FIFO fed with the FB4 mock's arrivals ran dry 8 times at 500 points and a 15 ms lead, 6 times at 500 points and 30 ms, and 9 times at 1500 points and 15 ms, each count in 36 s.
   - In a separate check on a cold JVM (12 s per run), the dry gaps were 1 to 7 ms at 30 ms and up to 17 ms at 15 ms.
   - FB3 holds less (min-write 383 points), and its mock's FIFO stayed fed except at 1500 points and 15 ms.
   - *Candidate:* base the engine's refill on what is on the device (report held points apart from `:queued-points`, or keep the hold under the queued estimate minus one frame).
   - *Caveat:* the FB4 mock has no FIFO, so a late TCP read in the mock counts as a dry gap too. Confirm on an FB4 (`plans/2026-11-25-manual-checks.md`).
2. **The FIFO estimates are open loop, and a start offset stays for the whole session.**
   - FB3 stamps `pacing/sent!` after the write returns (`src/pangolin/flashback/fb3/driver.clj:182`; FB4 does the same at `src/pangolin/flashback/fb4/tcp.clj:174`). The device starts draining before the estimate does, and nothing corrects it.
   - The mock's queue ran 0.2 to 0.6 ms below the estimate with a warm JIT. In earlier runs without the warm-up (and some under G1), it ran 1 to 6 ms below, and the mock reported FIFO underruns at a 15 ms lead.
   - Stamping at write start costs nothing for a FIFO that isn't empty (the fill is the same whenever the points are added) and removes the offset at the start.
   - ILW goes the other way. The board starts 1.2 to 1.8 ms after the estimate assumes (its prefill), which is the safe direction, but it costs latency for the session. On a cold JVM (a first session, no warm-up) the fake board started about 10 ms late, and a 30 ms lead gave 40.7 ms. Part of that is the fake's own cold receive path. A real board's start (prefill blocks reaching its output processor) is unmeasured.
   - The engine's *play − present-at* error is this offset, so it is visible in the stats: `:lead-us` is the estimate, not the device.
3. **The pull loop draws content up to a tick old, and draws it for now, not for when it plays.**
   - The request carries `:present-at-ns`, but the provider renders the newest tick (`multi_engine.clj:198`).
   - For time-driven content (timeline, beat-synced cues), rendering for `:present-at-ns` would put what is drawn on time, up to the lead plus the snapshot age (20 to 75 ms here). Live input (a fader, a tap) can't be moved forward.
   - This is the biggest win for how late a show *looks*. It is a design question for the owner (it changes what `projector-frame` renders, and costs a render per send).
4. **IDN at more points than one frame interval holds.** Frames over scan-rate ÷ fps (500 at 30 kpps and 60 fps) make the DAC drop frames, as in §4.4. Sending at the scan-limited rate, or decimating to the budget, would stop sending frames that are never drawn. The fit guard's `:decimate-budget` already exists for routing.
5. **GC matters at short leads.** An earlier harness kept 600k decoded points alive and ran under G1. It showed 3 to 17 ms offsets and engine underruns at a 15 ms lead, which went away under ZGC once the harness stopped retaining them. The app runs ZGC (`:laser-show` alias), which is right. A 15 ms lead leaves little room for any pause on the engine thread.

## 6. Caveats

- **Loopback is not the real link.** Nothing here measures Wi-Fi (ILW's boards and many IDN DACs are on Wi-Fi: add milliseconds and loss), USB (FB3: libusb and 125 µs microframes, not USB/IP over TCP), or the DAC's own path from FIFO to galvos.
- **The play models are ideal.**
  - Crystals are exact.
  - No output stage: the ILW board's RP2040 stage after its ring isn't modelled as delay, and FB4's FIFO size and start rule are unknown.
  - IDN frame mode is a model of a typical DAC. A DAC that buffers a frame more adds one frame.
  - FB3's arrival is the transfer's completion in the mock, not its first byte. They are the same while the FIFO has room, which it always did here.
- **Host and devices share one JVM and CPU.** The mocks' decoding (FB4 DES, FB3 records) runs on their own threads after the arrival stamp, but it competes with the engine for cores.
- **Add-ons come from source, not jars.** Only the `with-loader` classloader swap is the same as for an add-on loaded from a jar. Code loaded from the jar runs the same once it is loaded.
- **Render cost is left out.** Frames are prebuilt, so a heavy show adds its composition to render→call.
- **The sample is small.** 3 reps × 12 s per config, and IDN's phase gives one sample per run (§4.5).

## 7. The harness

- `laser-show.latency-bench` (`dev/laser_show/latency_bench.clj`, NEW): `run-one [path points lead-ms secs]`, `configs`, `table`, `-main`. Private: the 60 Hz clock, the marker provider, the recording driver wrapper, one device fn per path, the FIFO and frame-mode play models, matching, percentiles, and the machine watcher that runs a busy run again.
- `deps.edn` alias `:latency-bench` (NEW): the sibling add-ons, the mocks, the ILW fake's and the FB3 USB/IP backend's test paths (outside the project: tools.deps warns), ZGC as the app.
