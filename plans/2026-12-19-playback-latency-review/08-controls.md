# Control experiment: does a smaller lead plus fresher content suffice?

**Result: no.** 120 Hz / 8 ms got under half **our baseline median** on both devices, but neither device halved our baseline p95, the FB4 model half-target was missed, and the low-lead arms ran dry. This is a useful direction, not a shippable setting. No change to the held tail, fill, writer or safety path was made.

Exploratory loopback only. No changes to the host, the drivers, the mocks or their defaults. This tests the cheapest alternatives *before* asking for a different engine. It does not time native BEYOND or turn an ideal FIFO into a projector measurement.

## Design fixed before the run

Use the existing `render-cadence.probe/execute!` from the benchmark at `03b3c3c6`, with its pinned compatible host `36643f7b`, Pangolin `ac3bb0f`, mock `374768f`, mock host `e5620d1`. Reuse the imports and JVM switches in `bench/render-cadence/run`. In an isolated JVM with its temporary checkouts, pass `(cons [30000 60 499 [:fb3 :fb4] 30 77 20] (for [rep (range 4) :let [arms [[60 30] [60 8] [120 8] [120 30]]] i (range 4) :let [[hz lead] (nth arms (mod (+ i rep) 4))]] [30000 hz 499 [:fb3 :fb4] lead (+ 610 rep) 96]))` and a new result path. Each of the four arms occupies each run position once. 500 source points including the initial blank, 30 kpps, two simultaneously streaming projectors, unquantized lit-to-lit changes, 96 jittered inputs per session, the same seed for all four arms in a block. Fresh output sessions mean render/refill phase is *not* held constant. Discard the warm-up and any run flagged for another busy JVM; if an arm is missing after retries, omit the corresponding block, report it and do not select runs on latency. For both devices record event → mock arrival and event → FIFO first changed point (p50, p95, p99), misses, model starvation and the FB3 mock's independent in-window underruns. Reconstruct queue time by subtracting arrival from play for the **same cue**, not by subtracting unrelated percentiles.

**Predictions:** 30→8 ms primarily changes how much committed output the new cue waits behind; a lower median accompanied by gaps is not an acceptable win. 60→120 Hz changes snapshot age but not the 16.67 ms it takes to scan 500 points. A 2×2, not just a 60/30 vs 120/8 race, distinguishes these effects. At 500/30k the ordinary FB4 window-entry model gives a nominal midpoint of 33.58 ms; half is 16.79 ms. Its nominal p95 at uniform phase is 41.31 ms, half 20.65 ms. These are **screening numbers**, not release gates against measured native light. On FB3 the `C = Q = 16.67 ms` scenario gives a 41.67 ms mean/median (half 20.83); native `C` and `Q` are unmeasured.

## Results, Apple M1 / 8 cores / Java 25.0.5.0.3 / ZGC

`Machine:` macOS aarch64, no other busy JVM at start or finish (loads 2.3 / 3.7). The per-second JVM monitor flagged nine trial attempts. The harness retried; seed 610 still lacked a clean 120/8 arm, so **the entire block is excluded**. Seeds 611–613 had all four clean arms. That leaves three fresh sessions × 96 changes = **288 events per device per arm**, ~31 s of observed stream per arm. Non-JVM desktop load was not controlled. Each event went to both outputs; do not treat the two sockets as independent replicates. A p99 here rests on just a few tail observations and three render/refill phase relationships.

| Device | Render Hz | Lead ms | Cue → first changed receipt p50 / p95 | Receipt → changed point p50 (model) | Cue → changed point p50 / p95 / p99 (model) | FIFO gaps: device mock / ideal model |
|---|---:|---:|---:|---:|---:|---:|
| FB3 | 60 | 30 | 16.59 / 23.72 | 27.36 | 43.65 / 51.11 / 52.23 | 0 / 0 |
| FB3 | 120 | 30 | 16.13 / 24.34 | 27.19 | 43.25 / 51.40 / 52.36 | 0 / 0 |
| FB3 | 60 | 8 | 22.34 / 32.15 | 4.76 | 27.14 / 36.66 / 37.60 | 16 / 16 |
| FB3 | 120 | 8 | 13.56 / 23.14 | 4.07 | **17.74 / 26.93 / 29.43** | **7 / 8** |
| FB4 | 60 | 30 | 17.62 / 24.40 | 27.58 | 45.29 / 52.13 / 53.02 | — / 0 |
| FB4 | 120 | 30 | 13.95 / 24.33 | 27.51 | 41.36 / 51.92 / 53.72 | — / 0 |
| FB4 | 60 | 8 | 23.12 / 30.95 | 5.90 | 28.83 / 36.98 / 37.90 | — / 2 |
| FB4 | 120 | 8 | 15.59 / 22.93 | 5.71 | **21.02 / 28.35 / 30.13** | **— / 1** |

All 1,152 retained changes were detected on both mocks; the host underrun counter was **zero in every arm**. FB4 has no independent device FIFO, so “—” is unavailable, not zero. At 120/8 the longest ideal-model empty interval was 2.95 ms (FB3), 2.02 ms (FB4); at 60/8 it was 7.65 ms (FB3). A gap on the fake is a veto for recommending that configuration here, not an observation that a physical laser blinked.

- **Changing lead at fixed 60 Hz:** substantial change in the modelled post-receipt wait, but receipt itself got later on both devices. E.g. FB4 p50 17.62→23.12 ms to the mock vs 27.58→5.90 after receipt. This is consistent with input/render/refill phase moving; this experiment does not timestamp the intermediate events or identify the exact cause of each gap. The medians of stages need not sum to the end-to-end median.
- **Changing render rate at fixed 30 ms lead:** modest or unresolved changes and essentially unchanged post-receipt wait. At 8 ms lead, 120 Hz helped much more in these sessions. Each output still received about 60 transfers/s; no unconditional 120 Hz sending. Elapsed `tick!` work per second was 38.1→67.7 ms at lead 30 and 35.0→68.2 at lead 8. These are not whole-process CPU measures. This result doesn't supersede the separate four-session cadence runs.
- **Distance to the illustrative goal:** FB4 at 120/8 was 4.23 ms above half the native model's p50 and 7.70 ms above half its p95. Indeed **cue→receipt alone** had p95 22.93 ms, already over that 20.65 ms budget. Removing downstream wait while leaving that arrival distribution unchanged cannot meet it. FB3 at 120/8 beat half of *one hypothetical* native median, but missed half that scenario's p95 and repeatedly starved the mock. Neither is evidence of a win over a controller.
- **Raw/scoring:** the script and data are in history, not the tree: check out `5b56e9ad9` in a worktree and run `clj -M:mac-arm bench/playback-latency-review/score.clj bench/playback-latency-review/controls.ednl.gz` there. Uncompressed SHA-256 `11a56962d4efae5924c2baa797e06fdf515f831b46b21215bdf794ebaa9fd370`. Percentiles are pooled nearest ranks; the post-receipt column uses paired event differences. These artifacts reproduce the statistics, not actual device playback. Refer to [the oracle review](06-oracle.md) for replay limitations.
