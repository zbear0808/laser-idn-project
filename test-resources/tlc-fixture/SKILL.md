# tlc-fixture

The verify-skill record `scripts/tlc_test.clj` reads, around the two specs from `docs/FORMAL_VERIFICATION.md`: `StopRace.tla` breaks its invariant and `StopRaceFixed.tla` holds it. `clj -M:tlc test-resources/tlc-fixture` runs both for real. The TLC output in `out/` was made from the specs beside it, by TLC 2.19 with the runner's flags.

| Action | Step in the code | Covers |
|---|---|---|
| `Check` | the streaming loop sees `:running?` true | P1 |
| `Send` | the loop's `:send-frame!` | P1 |
| `Stop` | Stop clears `:running?` | P1 |
| `Close` | the session is closed | P1 |

| Invariant | Property | Recorded | Says |
|---|---|---|---|
| `StopRace.NoSendAfterClose` | P1 | BREAKS in 4 steps, trace 04ef9d4b | no frame is sent to a session after its close: StopRace's loop sends on the closed session |
| `StopRaceFixed.NoSendAfterClose` | P1 | holds | the same, with the guard on `Close` |

Sync: `8bc04d9c` (move it only after confirming the models describe the code at the new commit)

Covers: `src/laser_show/backend/streaming_engine.clj`,
  `docs/OUTPUT_DRIVERS.md` §1.7
