# The 200-laser stress review: where the time goes

**Status:** Review (2026-12-18)   **Last verified against:** 673433cb
**Depends on:** none   **Supersedes:** none   **Related findings:** none

Four read-only reviewers, one per section of the output path, on the scenario in `plans/2026-12-18-stress-200/brief-review.md@3feab830` (`test/laser_show/perf/stress_test.clj`: 200 lasers, each with its own zone group and its own 500-point circle turned by a sine). Nothing in the reports was timed: each gain is *unverified* unless it comes from the brief's numbers, and each report ends with the probe that settles it.

**Deleted once finished (2026-12-24):** `brief-review.md`. Read one with `git show 3feab830:plans/2026-12-18-stress-200/<file>`.

## Start here

The routing findings (02 F1, F2, F4; 01 R2) are done: the routing index landed in `673433cb` (one fan-out of each cue a tick, `rig/groups-of`). Re-measured on the stage probe (Apple M1, alone, two runs each against `905ba8a5`): every laser's frame at 200 lasers 8.3 → 0.6 ms, the tick's p99 22.5–24.3 → 14.7 ms, all of it 32.3–33.5 → 23.2–23.3 ms. The rest is unplanned. Next is the owner's pick of which of the items below to plan.

## The top items across the four lanes

| Id | Section | What | Severity | Gain (as the report gives it) |
|---|---|---|---|---|
| 02 F1 | compose | each laser walks every key of every cue: lasers × keys a tick | high | ~6 ms CPU a tick (from the numbers) |
| 02 F2, 01 R2 | show clock | `cue-warnings` repeats that loop every 250 ms: the tick's p95 | high | ~6 ms off every 15th tick (from the numbers) |
| 01 R1 | show clock | an untimed preset (the circle) is regenerated every tick though its params don't change | high | ~3.5–4.5 ms of the 8.1 ms tick |
| 04 W1 | wire | `write-point!` re-decides bit depth and padding for every point | high | ~7–8 ms CPU a tick, ~0.45 cores |
| 03 #1 | engines | 200 engines wake through one monitor, one at a time, and re-check every 5 ms | high | tick-to-send and engine CPU (measure first) |
| 03 #2 | engines | the stage probe runs on one fast core; live engines also run on efficiency cores, read cold caches and send | high (explanation) | most of the "2 unexplained cores", probably |
| 01 R3 | show clock | rotation computes cos/sin per point for one angle per frame | high–medium | ~1–2 ms a tick |
| 04 W2 | wire | the packet is copied and allocated twice per frame | medium | ~8 KB a frame of garbage |
| 04 W3 | wire | the UDP send isn't in the stage probe | medium, measure first | 0.25–0.6 cores, guessed |
| 03 #3 | engines | one thread per projector | high gain, high risk | changes the driver contract: needs the owner's decision |
| 03 #4 | engines | `report-skips!` copies the error map per laser per frame once anything fails | medium (high with many failing lasers) | — |
| 04 W4, 02 F7 | safety stage | `good-point?`'s generic reads; `safety/normalize` twice per frame | medium / low | **safety stage: needs the owner's yes and the full gate** |

Reports: [`01-render.md`](01-render.md), [`02-routing.md`](02-routing.md), [`03-engines.md`](03-engines.md), [`04-wire.md`](04-wire.md).
