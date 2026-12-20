# 60 vs 120 Hz rendering into the Pangolin loopback units

**Finding:** a 120 Hz render clock lowered pooled cue-to-output tails, most clearly for FB4 with a 500-point frame. It did not halve the latency or change the scan rate. The FB3 1,500-point p99 difference was under 1 ms. Zero cue changes were missed or FIFOs observed to run dry during either measured arm.

This tests the app's two buffered output engines, not BEYOND's scheduler. It does **not** compare a USB callback with a timer that writes unconditionally. The engines poll `:buffer-state` in both arms; the drivers estimate how many points are queued. FB3 writes to the mock over USB/IP and FB4 uses its native TCP route to the mock. Both are loopback-only and run simultaneously in one JVM. Only the show render interval changes; the engine's `:fps 60`, the per-projector lead (30 ms) and rate (30,000 points/s) stay fixed.

For more point counts, scan rates, and the comparison with native BEYOND, see the [20-condition table](comparison-table.md) and [measurement boundaries and code traces](native-comparison.md).

## Results

Times are ms, nearest rank, pooled across **four paired sessions of 120 unique changes** per cell (480 observations/device/size/Hz). Wire is observed on the mock's receive side (FB3: completed transfer); first changed point on playback is inferred from receive time, decoded point index and an ideal 30 kpps FIFO. The FB4 unit does not simulate a hardware FIFO. Startup and the stop tail are excluded from underrun counts. No physical projector, input controller or optical sensor was involved.

| Path | Points | Render Hz | Received p99 | First changed point p50 | p95 | p99 | Max |
|---|---:|---:|---:|---:|---:|---:|---:|
| FB3 | 500 | 60 | 32.05 | 45.60 | 54.16 | 56.71 | 57.60 |
| FB3 | 500 | 120 | 26.02 | 42.02 | 51.11 | 52.59 | 52.77 |
| FB4 | 500 | 60 | 29.83 | 47.40 | 55.05 | 57.34 | 58.22 |
| FB4 | 500 | 120 | 23.75 | 40.05 | 48.97 | 51.13 | 54.28 |
| FB3 | 1,500 | 60 | 61.86 | 61.58 | 84.60 | 86.41 | 87.38 |
| FB3 | 1,500 | 120 | 60.87 | 60.14 | 83.55 | 85.57 | 86.36 |
| FB4 | 1,500 | 60 | 63.10 | 63.46 | 86.84 | 88.55 | 89.22 |
| FB4 | 1,500 | 120 | 59.43 | 58.28 | 82.61 | 85.93 | 87.88 |

- All 1,920 retained state changes were seen on **both** outputs. The FB3 mock's own in-window underrun events, both engines' underrun counter deltas and both arrival-based FIFO gap counts were zero. A zero over ~52 seconds per cell is not an underrun guarantee.
- P99 improved in all four FB4 seed pairs at each size. FB3 improved in two of four pairs at 500 points and all four at 1,500 points. At 500 points its p99 got slightly worse in two of the pairs (by 0.63 and 0.25 ms). Output/refill phase differs per session. The full per-seed table is printed by `summary.clj`. A lower pooled p99 does not establish less jitter in every session.
- The actual render rates were ~60.0 and ~120.0 Hz. Elapsed wall time inside `tick!` per second of test was **37.4 → 62.7 ms** at 500 points and **60.2 → 106.2 ms** at 1,500 points. This covers the shared tick thread, not total process CPU or per-engine composition. Both outputs still had to scan each whole shape: 16.7 or 50 ms, respectively.

## What ran

- Real `show-clock/tick!`, routing, projector providers, calibration/safety/sanitization and production drivers. No app UI, network discovery, or physical devices. The rotating-circle cue changes to a new RGB value every 72–135 ms of seeded jitter plus the previous event's completion overhead. A queued test state-write starts the new run and replaces the active cue. Time starts **before** enqueueing that write (not MIDI arrival or a physical button press). It stops at the first decoded lit point with that unique colour, not a send call or any repeated old frame. This is a lit-to-lit test, not cold open or E-STOP recovery.
- `probe.clj` uses the archived benchmark's mock startup and FIFO utilities. Each case opens fresh sessions, warms up for 2.5 s, measures all 120 changes, allows 350 ms for the last to arrive, and stops. The first 20-change case in each JVM is a separate warm-up. Generator counts 499/1,499 plus the leading dark point gave 500/1,500 per normal provider call. Initial budget fill can repeat a short frame. Both lasers use the same cue/tick, with separate engines and independent mock sockets. Tails for the large synthetic preset illustrate output cadence, not a shipping UI preset's point-count limit.
- `Machine:` Apple M1, macOS aarch64, 8 cores, Java 25.0.5.0.3, ZGC, 3 GB max heap. Main run load 2.2 at start / 1.9 at end, replacement 2.1 / 1.4. No other busy JVM in the once-per-second samples of retained runs. Other applications were present and not held idle. Order balanced between 60-first and 120-first; the same seed generates the input intervals for each pair. Both halves of the 500-point seed 103 comparison were excluded (one busy-JVM sample); seed 104 replaced them. No trial was discarded for a bad latency or a missed point.
- **Version boundary:** the published Pangolin `ac3bb0f` did not compile against host `eef55a6b` (`No such var: api/X`, `fb3/protocol.clj:107`). The trials use unmodified, compatible host `36643f7b` and Pangolin `ac3bb0f`, idn-mock-receiver `e5620d1` and idn-mock-pangolin-addon `374768f`. The ILDAWave snapshot below is only needed because the archived namespace requires it. No compatibility layer or production setting was added. The result is not a verification of the current master/add-on pair.

## Reproduce

On a quiet machine with local clones of the five repositories beside each other, run from this worktree. The runner archives the named commits into a temporary directory and removes it on exit; it does not switch or modify those checkouts. Replace `mac-arm` with the local platform alias if needed. The clock, engine and test unit APIs are those of the pins in `run`.

```sh
bench/render-cadence/run /path/to/sibling-repos mac-arm /tmp/cadence.ednl
clj -M:mac-arm bench/render-cadence/summary.clj /tmp/cadence.ednl
```

`CADENCE_RUN=smoke` runs the two units briefly; `CADENCE_RUN=replacement` runs the extra 500-point pair. The launcher also checks colour identification, duplicate markers, missed changes, queueing and gap accounting on a deterministic sample. `trials.ednl.gz` has all the original trials, including warm-up, the excluded pair, and replacement. To regenerate the tables without running the benchmark:

```sh
gzip -dc bench/render-cadence/trials.ednl.gz > /tmp/recorded-cadence.ednl
clj -M:mac-arm bench/render-cadence/summary.clj /tmp/recorded-cadence.ednl
```

**Decision:** keep output paced by queue room, not render ticks. The simple two-output case justifies trying 120 Hz on a heavier show and a real rig; these results alone don't justify doubling the render rate globally.
