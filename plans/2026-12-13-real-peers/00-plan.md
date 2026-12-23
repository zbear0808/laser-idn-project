# Real peers instead of stand-ins: what's left

**Status:** In progress: Carabiner, beat-link adapter, LSPS receiver and recording driver landed (`c439c7fb`, `1900683f`); F1 planned in `2026-12-22-output-lifecycle-fixes` (FV5, FV6); F2, F4 open   **Last verified against:** 5ad5a88d
**Depends on:** none   **Supersedes:** none   **Related findings:** none

## Start here
Built and landed (branch `real-peers/integration`; the lanes' as-built notes are in git history, `git log --diff-filter=D -- plans/2026-12-13-real-peers/`):
- **Carabiner** (`c439c7fb`): Align beats with Link asked `phase-at-time <µs> 1`, which Carabiner 1.2 refuses; it asks quantum 2 now (`input/link.clj` `phase-quantum`), and `link-test/the-real-carabiner-answers-the-beat-query-test` asks lib-carabiner's real binary.
- **beat-link adapter**: packets built from bytes per djl-analysis (`test/laser_show/input/djlink_packets.clj`), parsed by beat-link, fed through `make-listeners` (`djlink_adapter_test.clj`). It found a real race, fixed: a new track's metadata beat-link delivers before its status was dropped (`djlink/decks.clj` `step-status`); metadata now carries its track's `:source`. Hardware check H9.6 in `plans/2026-11-25-manual-checks.md`.
- **LSPS**: `test/laser_show/output/lsps_receiver.clj` was rewritten from `docs/OUTPUT_DRIVERS.md` §3 alone and requires no `laser-show.output.*`; §3 now says what the sender does wherever a receiver had to guess.
- **Recording driver**: `rd/recording-driver` checks C-1, C-2, C-3, C-4, C-7, C-8 and C-12 on every call (`rd/violations`, fixture `rd/keeps-the-contract`), and the output walk reads them instead of its own copies.

Next is: F2 and F4, in any order. F1 is `plans/2026-12-22-output-lifecycle-fixes` (its FV5 and FV6, Phases A1 and B).

## Follow-ups (each its own branch)
- **F1. `poll-driver-status!` race** (`src/laser_show/backend/streaming_engine.clj:518`): it reads the session and `running?`, then calls `:status` with no lock, so a Stop's close or a reopen's `drop-session!` in between gives a driver a `:status` after its `:close!` (C-3) or after a `{:reopen? true}` throw (C-8). The model names it FV5 (`NoStatusAfterClose`) and FV6 (`NoCallAfterReopen`), each with a replay. Planned in `plans/2026-12-22-output-lifecycle-fixes` §1.5: the reopen take (Phase A1), the status handshake (Phase B, its Q3), `:status` on every walk driver, and the 200-seed sweep.
- **F2. `rd/keeps-the-contract` everywhere**: only `streaming_engine_test` uses it; `output_lifecycle_test`, `multi_engine_test`, `show_clock_test`, `output_thumbnail_test`, `events/core_test` and the UI tests that make recording drivers don't.
- **F4. Deck BPM is the playing tempo** (NEW plan): `the-deck-bpm-is-the-tracks-for-now-test` (`test/laser_show/input/djlink_adapter_test.clj`) pins today's track tempo; the plan says what CDJ follow and Settings → CDJs show, and where pitch comes from (status, beat or position packets).

## Decided (the owner, 2026-12-13: all ★)
- **L1.** LSPS sends the real duration, up to its 32 bits (`stream/draw-duration-us`; IDN keeps `scan-duration-us`'s 24-bit cap). Done on `real-peers/answers`.
- **L2, L3, L4.** §3.4 tells a bridge to ignore a datagram of the wrong size and a flag bit it doesn't know, and that a sender that dies without CLOSE is the 1 s timeout's; §3.5's Python checks the size. Done on `real-peers/answers`.
- **S1.** C-1 promises finite numbers, not doubles; the recording driver no longer checks doubles. No safety-stage code changed. Done on `real-peers/answers`.
- **D1.** A deck's BPM becomes the tempo it plays at (status BPM × pitch), as its own plan: **F4** above.
