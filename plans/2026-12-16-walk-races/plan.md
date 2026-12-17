# Output walk: two pre-existing races found by the 200-seed sweep

**Status:** Proposed (2026-12-16)   **Last verified against:** 44cf96d0
**Depends on:** none   **Supersedes:** none   **Related findings:** buffered-output As built, fix round 2

## Start here
Tier 1 brief. Two rare walk failures surfaced while gating `buffered-output/engine`. Neither comes from that branch. Next is reproducing each with the seed alone on an idle machine.

## 1. Seed 157: C-13, a push projector closed after a lit frame with no dark tail (fixed)
- Fixed on buffered-output/integration: `join-within` clears the interrupt and waits to its own deadline, retrying a join an interrupt ended; `close-session!` and `stop-all!` set the interrupt again after, so `drain!` still ends. Pinned by `streaming-engine-test/stop-all-interrupted-still-joins-each-engine-test` (red before). The TLA+ model lost `JoinInterrupted`; FV3 and FV4's traces got longer (SKILL.md). A 200-seed sweep passed under load (another busy JVM), seeds 157, 178, 78, 79, 86 and 196 included.
- `OUTPUT_WALK_SEED=157 clj -M:mac-arm:test -n laser-show.backend.output-runtime-walk-test` fails about 1 run in 6 on the branch, under load.
- The same step list replayed on origin/master 246e9e9a (the two `:c` steps swapped for `:wait`) failed 1 run in 12, with the same C-13 on `:a` and `:b`.
- Steps include `drain` with `:timeout-ms 0 :interrupt :during`, `fail-open`, and `block-send :b` that ignores close, at `:fps {:a 60 :b 1}`.
- Suspect: Stop's deadline cuts the dark tail (`send-dark-tail!`, `end-loop!` in `backend/streaming_engine.clj`). Unconfirmed.
- Seed 178 (buffered-output/integration, 2026-12-16) is the same race on the pull projector `:c` (fps 10): step 15 Stop, then step 16 `drain` `:timeout-ms 2000 :interrupt :during` while `block-send :b` (955 ms) holds `stop-all!` in `:b`'s join. 1 failure in a 200-seed sweep at load 6.2 with another busy JVM; 6 of 6 passes alone. The pull loop's parks all wake on `running?`, and it reaches the same `end-loop!` and `send-dark-tail!` as the push loop, so the pull path adds no new way to skip the tail. The next 200-seed sweep at 14e28a50 (load 7.7, another busy JVM) passed 178 and failed seeds 78, 79, 86 and 196 with the same C-13, all on the push projectors `:a` and `:b`, each after a `drain` step.
- Likely mechanism, for both seeds: the interrupt ends `join-within` for the engine being joined and stays set, so every later join in `stop-all!` returns at once and `close!` clears `:session` while that engine's tail is still going; `in-time?` sees the session gone and ends the tail, and the thread exits before the close call enters, so the recorder sees a closed session with a lit last send and no live sender. To settle: decide whether an interrupted Stop may cut C-13's tail (then the recorder must allow it) or `stop-all!` must still join each engine up to its tail.
- Rule to keep: C-13 (dark before close). A fix changes the engine, not the oracle, unless the walk proves the oracle wrong.

## 2. Seed 86: the fake IDN DAC sees Hello command 0x11 from a streaming sender
- One failure in a 200-seed sweep at 44cf96d0, step 16, on the IDN projector `:i`. Then 4 of 4 passes.
- Not yet run on master. Suspect: an ephemeral port reused between a scan or ping sender and a streaming sender, so the check attributes one socket's packets to another.

## Tests
`laser-show.backend.output-runtime-walk-test/output-runtime-walk-test` at each seed, alone on the machine, then `OUTPUT_WALK_SEEDS=200`.

## 3. Lifecycle findings from the model (verify-output-lifecycle, sync cee7a22c)
Each has a replay (`clj -M:mac-arm:test:fv-replay`) and needs its own tier-2 fix plan; a dark-tail fix (FV12) needs the owner's yes (safety stage).
- **FV3** `NoLoopCallAfterClose`: an `:on-error` slower than Stop's 1 s join, then the recovery `[]` is sent to the closed session (`replays/fv3.clj`).
- **FV4** `NoTailCallAfterClose`: a dark-tail `:ready?` that outlasts the join answers true after close, and its `[]` goes to the closed session (`replays/fv4.clj`).
- **FV11** `NoSessionInfoAfterClose`: `:open` returns as the join runs out, Stop closes, then `:session-info` runs on the closed session (`replays/fv11.clj`; from cb1b9d37).
- **FV12** `DarkAfterBufferStateThrew`: a `:buffer-state` call in flight at Stop throws after `running?` clears, so no dark tail before close (FV9 for buffered drivers; `replays/fv12.clj`).
