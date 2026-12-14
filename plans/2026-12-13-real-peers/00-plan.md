# Real peers instead of stand-ins: the beat-link adapter, an LSPS oracle, the recording driver's contract

**Status:** In progress (2026-12-13)   **Last verified against:** `c439c7fb`
**Depends on:** none   **Supersedes:** none   **Related findings:** none

## Start here
A read-only survey (2026-12-13, four reviewer agents) asked which test stand-ins could be replaced by a real implementation of what they stand for. Item 0 (Carabiner) landed as `c439c7fb`: Align beats with Link asked a quantum Carabiner refuses. The other three are tier 1 (test code, plus a doc pass on LSPS §3 that describes what the sender already does) and run as three lanes off `real-peers/integration`. Next is: the lanes (§10), then the integrator's gate.

## 1. Current behaviour
- **A. beat-link adapter.** `with-fake-beat-link` (`test/laser_show/input/djlink_test.clj:43`) redefines eight seam fns in `src/laser_show/input/djlink.clj`, and its tests feed data through the private `heard-*` fns (`djlink.clj:254-280`). Nothing calls `make-listeners` (`djlink.clj:282`), `status->map` (`:225`), `metadata->map` (`:238`) or `position->map` (`:245`): about 90 lines of conversion from beat-link's objects run in no test.
- **B. LSPS receiver.** `test/laser_show/output/lsps_receiver.clj` is a real loopback decoder, but not an independent one: it requires `laser-show.output.lsps`, and `lsps_test.clj:47` (`wire-point`) builds expected points with the sender's own `sample-format` scaling. `decode` (`lsps_receiver.clj:53`) throws on a datagram under 20 bytes and counts points from the bytes left instead of the header's count; `frames` (`:96`) ignores CLOSE, so two sessions' frame 0 can merge; `violations` (`:131`) skips frame numbers going up by one and duration staying put within a frame. `docs/OUTPUT_DRIVERS.md` §3 (`:427`) leaves receiver behaviour open in places (unknown flag bits, count vs datagram length, sequence after a crash without CLOSE, the 200 ms vs 1 s liveness wording at §3.2).
- **C. Recording driver.** `test/laser_show/output/recording_driver.clj:32` (`recording-driver`, 49 uses in 11 files) records calls and fails or stalls on cue, but checks no contract clause itself: only the walk test wraps it with checkers (`output_runtime_walk_test.clj:447` `check-sessions`, `:468` `check-threads`, `:73` `b-check-cut!`, `:528` `b-check-dark-after-error`). It doesn't check C-1's frame shape (`docs/OUTPUT_DRIVERS.md:139`), and `:block-send-ms` sleeps, so `:close!` doesn't end a stuck send the way closing a socket does (C-4).

## 2. Root cause
Each stand-in was written against our own reading of the thing it replaces, and tests the code around it, so a misreading (as with Carabiner's quantum) passes everywhere.

## 3. Reuse / extend
| Existing thing | How it's reused |
|---|---|
| beat-link 8.0.0's public `CdjStatus(DatagramPacket)`, `Beat`, `MixerStatus`, `PrecisePosition`, `DeviceAnnouncement` constructors | A builds packets from bytes laid out per https://djl-analysis.deepsymmetry.org/ and parses them with beat-link itself |
| `lsps_receiver.clj`'s socket handling (`start!` `:11`, `stop!` `:37`, `wait-for!` `:113`) | B keeps the API its five users call |
| The walk test's checkers (`output_runtime_walk_test.clj:447`, `:468`, `:73`, `:528`) | C moves what checks one driver's calls into `recording-driver` |

## 4. Changes per lane
- **A** (NEW `test/laser_show/input/djlink_adapter_test.clj`, NEW `test/laser_show/input/djlink_packets.clj`): packets as bytes → beat-link objects → `make-listeners`' listeners → the snapshot and positions the app sees. A bug found in the conversion fns is fixed in `djlink.clj` with its failing test first; the seam fns and what the app sends on the network don't change.
- **B** (`lsps_receiver.clj`, `lsps_test.clj`, the LSPS test in `output_lifecycle_test.clj:1033` only, `docs/OUTPUT_DRIVERS.md` §3): a receiver written from §3 alone, replacing the current one behind the same public fns; expected points as literals from §3.3's examples; §3 made to say what the sender already does wherever the clean-room pass found it unclear.
- **C** (`recording_driver.clj`, `recording_driver_keep_test.clj`, `output_runtime_walk_test.clj`, NEW `test/laser_show/output/recording_driver_test.clj`): the driver records contract violations (C-1 shape, C-3, C-4, C-7, C-8, C-12) as calls arrive, readable by every user; the walk test reads them instead of its own copies; `:block-send-ms` ends early when `:close!` is called.

## 7. Invariants
- No lane changes what the app sends to a DAC, a bridge or the CDJ network, or anything in the safety stage.
- B's receiver is written before its author reads `src/laser_show/output/lsps.clj`, `sample_format.clj` or the old `lsps_receiver.clj`; every ambiguity it hit is listed in B's as-built note.

## 8. Tests
A: `laser-show.input.djlink-adapter-test` (NEW), `laser-show.input.djlink-test`. B: `laser-show.output.lsps-test`, `laser-show.backend.output-lifecycle-test`, `laser-show.docs-test`. C: `laser-show.output.recording-driver-test` (NEW), `laser-show.output.recording-driver-keep-test`, `laser-show.backend.streaming-engine-test`, `laser-show.backend.output-runtime-walk-test` (default seeds; the integrator runs `OUTPUT_WALK_SEEDS=200`).

## 9. Out of scope / alternatives considered
A Pro DJ Link emulator that beat-link joins (needs a broadcast-capable virtual interface, sudo on CI, 5-8 s per test), a JVM Link peer, OS virtual MIDI ports, moving the LSPS receiver or the recording driver to their own repos (we own both specs, so a separate repo adds a sha bump per change and no independent truth). Refactor in place throughout.

## 10. Lanes and merge order
| Lane | Branch | Owns | Focused tests | Merges after |
|---|---|---|---|---|
| A | `real-peers/djlink-adapter` | the two NEW djlink test files; the conversion fns in `djlink.clj:225-300` | §8 A | first |
| B | `real-peers/lsps-oracle` | `lsps_receiver.clj`, `lsps_test.clj`, `output_lifecycle_test.clj`'s LSPS test, `docs/OUTPUT_DRIVERS.md` §3 | §8 B | A |
| C | `real-peers/recording-contract` | `recording_driver.clj`, `recording_driver_keep_test.clj`, `output_runtime_walk_test.clj`, NEW `recording_driver_test.clj` | §8 C | B |

Worktrees: `../laser-idn-worktrees/real-peers-<lane>`. Each lane's as-built note goes in `plans/2026-12-13-real-peers/as-built-<lane>.md`.
