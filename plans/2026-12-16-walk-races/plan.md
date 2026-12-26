# Output walk: two pre-existing races found by the 200-seed sweep

**Status:** In progress: seeds 157 and 178 fixed (`4ec8d52e`); seeds 86 and 59 open (§2, one symptom); §3's model findings fixed or accepted (2026-12-23)   **Last verified against:** 5ad5a88d
**Depends on:** none   **Supersedes:** none   **Related findings:** buffered-output As built, fix round 2

## Start here
Tier 1 brief. Two rare walk failures surfaced while gating `buffered-output/engine`. Neither comes from that branch. §1 is fixed. Next is reproducing seed 86 or 59 alone on an idle machine, at `0724864a` (§2).

## 1. Seeds 157 and 178: C-13, no dark tail after an interrupted Stop (fixed)
- Fixed by `4ec8d52e`: an interrupt shortens no join in `stop-all!` or `close-session!`; pinned by `streaming-engine-test/stop-all-interrupted-still-joins-each-engine-test`. The model lost `JoinInterrupted`.

## 2. Seeds 86 and 59: a fake IDN DAC sees Hello command 0x11 (CMD_SCAN_RESPONSE, `idn/hello.clj:22`)
- Seed 86: one failure in a 200-seed sweep at 44cf96d0, step 16, on the IDN projector `:i`. Then 4 of 4 passes.
- Seed 59: one failure in `OUTPUT_WALK_SEEDS=200` on `perf/warn-on-boxed` (fcbef0c7), step 16: fake DAC 1 got `command 0x11` from port 59947, which the walk's sender never sends. `OUTPUT_WALK_SEED=59` then passed 3 times, and a second 200-seed sweep passed; that branch's diff to `idn/hello.clj` is coercions only.
- The walk's step generator changed in `4f95ac73` (a `:slow-on-error` step, and a `:then` drawn for `:block-buffer-state`), so seeds 86 and 59 now draw other steps. Reproduce them at `0724864a` (master), the last commit with the old generator, or check that a seed still reaches an IDN step before using it.
- Seed 1, new generator: one failure in 200 seeds at `93b9defc` (2026-12-24), step 16 again: fake DAC 1 got `0x11` as sequence 1 from port 57510. Then `OUTPUT_WALK_SEED=1` passed 3 of 3. The other 199 seeds passed.
- None is reproduced. Suspect: a scan response from another socket on loopback (a fake DAC answering a scan, or an ephemeral port reused between a scan or ping sender and a streaming sender) reaching the fake DAC's receive socket, so the check attributes one socket's packets to another. Check how the walk's fake DACs and any scan in the walk pick ports, and whether the fake DAC should filter by sender.

## Tests
`laser-show.backend.output-runtime-walk-test/output-runtime-walk-test` at each seed, alone on the machine, then `OUTPUT_WALK_SEEDS=200`.

## 3. Lifecycle findings from the model (closed)
FV3 and FV12 are fixed (`4f95ac73`). The owner accepted FV4 and FV11 on 2026-12-23: too rare to be worth the code. The skill's invariant table says why.
