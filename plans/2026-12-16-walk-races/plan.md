# Output walk: two pre-existing races found by the 200-seed sweep

**Status:** In progress: seeds 157 and 178 fixed (`4ec8d52e`); seeds 86 and 59 open (§2, one symptom); §3's model findings planned in `2026-12-22-output-lifecycle-fixes`   **Last verified against:** 5ad5a88d
**Depends on:** none   **Supersedes:** none   **Related findings:** buffered-output As built, fix round 2

## Start here
Tier 1 brief. Two rare walk failures surfaced while gating `buffered-output/engine`. Neither comes from that branch. §1 is fixed. Next is reproducing seed 86 or 59 alone on an idle machine.

## 1. Seeds 157 and 178: C-13, no dark tail after an interrupted Stop (fixed)
- Fixed by `4ec8d52e`: an interrupt shortens no join in `stop-all!` or `close-session!`; pinned by `streaming-engine-test/stop-all-interrupted-still-joins-each-engine-test`. The model lost `JoinInterrupted`.

## 2. Seeds 86 and 59: a fake IDN DAC sees Hello command 0x11 (CMD_SCAN_RESPONSE, `idn/hello.clj:22`)
- Seed 86: one failure in a 200-seed sweep at 44cf96d0, step 16, on the IDN projector `:i`. Then 4 of 4 passes.
- Seed 59: one failure in `OUTPUT_WALK_SEEDS=200` on `perf/warn-on-boxed` (fcbef0c7), step 16: fake DAC 1 got `command 0x11` from port 59947, which the walk's sender never sends. `OUTPUT_WALK_SEED=59` then passed 3 times, and a second 200-seed sweep passed; that branch's diff to `idn/hello.clj` is coercions only.
- Neither is reproduced. Suspect: a scan response from another socket on loopback (a fake DAC answering a scan, or an ephemeral port reused between a scan or ping sender and a streaming sender) reaching the fake DAC's receive socket, so the check attributes one socket's packets to another. Check how the walk's fake DACs and any scan in the walk pick ports, and whether the fake DAC should filter by sender.

## Tests
`laser-show.backend.output-runtime-walk-test/output-runtime-walk-test` at each seed, alone on the machine, then `OUTPUT_WALK_SEEDS=200`.

## 3. Lifecycle findings from the model (verify-output-lifecycle, sync cee7a22c)
Planned in `plans/2026-12-22-output-lifecycle-fixes`, with every other finding the model breaks on: FV3 in §1.2 (Phase A1), FV4 in §1.4 (A2), FV11 in §1.6 (C), FV12 in §1.1 (A1). The owner gave the dark tail's safety yes on 2026-12-22. Each has a replay (`clj -M:mac-arm:test:fv-replay`).
- **FV3** `NoLoopCallAfterClose`: an `:on-error` slower than Stop's 1 s join, then the recovery `[]` is sent to the closed session (`replays/fv3.clj`).
- **FV4** `NoTailCallAfterClose`: a dark-tail `:ready?` that outlasts the join answers true after close, and its `[]` goes to the closed session (`replays/fv4.clj`).
- **FV11** `NoSessionInfoAfterClose`: `:open` returns as the join runs out, Stop closes, then `:session-info` runs on the closed session (`replays/fv11.clj`; from cb1b9d37).
- **FV12** `DarkAfterBufferStateThrew`: a `:buffer-state` call in flight at Stop throws after `running?` clears, so no dark tail before close (FV9 for buffered drivers; `replays/fv12.clj`).
