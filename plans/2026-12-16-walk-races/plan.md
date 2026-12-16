# Output walk: two pre-existing races found by the 200-seed sweep

**Status:** Proposed (2026-12-16)   **Last verified against:** 44cf96d0
**Depends on:** none   **Supersedes:** none   **Related findings:** buffered-output As built, fix round 2

## Start here
Tier 1 brief. Two rare walk failures surfaced while gating `buffered-output/engine`. Neither comes from that branch. Next is reproducing each with the seed alone on an idle machine.

## 1. Seed 157: C-13, a push projector closed after a lit frame with no dark tail
- `OUTPUT_WALK_SEED=157 clj -M:mac-arm:test -n laser-show.backend.output-runtime-walk-test` fails about 1 run in 6 on the branch, under load.
- The same step list replayed on origin/master 246e9e9a (the two `:c` steps swapped for `:wait`) failed 1 run in 12, with the same C-13 on `:a` and `:b`.
- Steps include `drain` with `:timeout-ms 0 :interrupt :during`, `fail-open`, and `block-send :b` that ignores close, at `:fps {:a 60 :b 1}`.
- Suspect: Stop's deadline cuts the dark tail (`send-dark-tail!`, `end-loop!` in `backend/streaming_engine.clj`). Unconfirmed.
- Rule to keep: C-13 (dark before close). A fix changes the engine, not the oracle, unless the walk proves the oracle wrong.

## 2. Seed 86: the fake IDN DAC sees Hello command 0x11 from a streaming sender
- One failure in a 200-seed sweep at 44cf96d0, step 16, on the IDN projector `:i`. Then 4 of 4 passes.
- Not yet run on master. Suspect: an ephemeral port reused between a scan or ping sender and a streaming sender, so the check attributes one socket's packets to another.

## Tests
`laser-show.backend.output-runtime-walk-test/output-runtime-walk-test` at each seed, alone on the machine, then `OUTPUT_WALK_SEEDS=200`.
