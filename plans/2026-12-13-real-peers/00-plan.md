# Real peers instead of stand-ins: what's left

**Status:** Proposed (2026-12-13)   **Last verified against:** `d48a9bc1`
**Depends on:** none   **Supersedes:** none   **Related findings:** none

## Start here
Built and landed (branch `real-peers/integration`; the lanes' as-built notes are in git history, `git log --diff-filter=D -- plans/2026-12-13-real-peers/`):
- **Carabiner** (`c439c7fb`): Align beats with Link asked `phase-at-time <µs> 1`, which Carabiner 1.2 refuses; it asks quantum 2 now (`input/link.clj` `phase-quantum`), and `link-test/the-real-carabiner-answers-the-beat-query-test` asks lib-carabiner's real binary.
- **beat-link adapter**: packets built from bytes per djl-analysis (`test/laser_show/input/djlink_packets.clj`), parsed by beat-link, fed through `make-listeners` (`djlink_adapter_test.clj`). It found a real race, fixed: a new track's metadata beat-link delivers before its status was dropped (`djlink/decks.clj` `step-status`); metadata now carries its track's `:source`. Hardware check H9.6 in `plans/2026-11-25-manual-checks.md`.
- **LSPS**: `test/laser_show/output/lsps_receiver.clj` was rewritten from `docs/OUTPUT_DRIVERS.md` §3 alone and requires no `laser-show.output.*`; §3 now says what the sender does wherever a receiver had to guess.
- **Recording driver**: `rd/recording-driver` checks C-1, C-2, C-3, C-4, C-7, C-8 and C-12 on every call (`rd/violations`, fixture `rd/keeps-the-contract`), and the output walk reads them instead of its own copies.

Next is: the owner's answers below, then F1-F3.

## Follow-ups (each its own branch)
- **F1. `poll-driver-status!` race** (`src/laser_show/backend/streaming_engine.clj:518`): it reads the session and `running?`, then calls `:status` with no lock, so a Stop's close or a reopen's `drop-session!` in between gives a driver a `:status` after its `:close!` (C-3) or after a `{:reopen? true}` throw (C-8). No test sees it yet. The engine lifecycle is tier 2 (planning guide): needs its own plan, a step in `output-runtime-walk-test` with a driver that has `:status`, and the 200-seed sweep.
- **F2. `rd/keeps-the-contract` everywhere**: only `streaming_engine_test` uses it; `output_lifecycle_test`, `multi_engine_test`, `show_clock_test`, `output_thumbnail_test`, `events/core_test` and the UI tests that make recording drivers don't.
- **F3. Owner answers** to L1-L4, D1 and S1 below.

## Questions for the owner
- **L1. LSPS duration cap.** The sender caps LSPS's 32-bit duration at 0xFFFFFF µs (16.8 s) because it reuses IDN's `stream/scan-duration-us`; it only shows below about 3,900 pts/s with a large frame. (a) keep, as §3.2 says now; ★(b) send the real value: one line in `output/lsps.clj` and §3.2 loses a special case. Blocks nothing.
- **L2. A datagram that isn't 20 + 10 × count bytes.** The sender never sends one. ★(a) §3.4 tells a bridge to ignore it and §3.5's Python checks `len(data)` first (it crashes on a short one today); (b) leave it unsaid.
- **L3. A sender killed without CLOSE.** ★(a) leave it to the bridge's 1 s timeout, as §3.4 says; (b) also say sequence 0, frame 0 from a new source port starts a new stream.
- **L4. A flag bit §3 doesn't define.** ★(a) a bridge ignores the bit, so a later version can add flags; (b) it drops the packet.
- **D1. A CDJ deck's BPM.** A deck shows the track's tempo from rekordbox, not what it plays at with the pitch fader (`the-deck-bpm-is-the-tracks-for-now-test`). ★(a) the tempo it plays at, as its own plan: it changes CDJ follow and Settings → CDJs; (b) keep the track's tempo.
- **S1. Longs reach drivers** (safety stage). C-1 (`docs/OUTPUT_DRIVERS.md:139`) promises drivers finite doubles, but `frame_rules/sanitize-frame` (`src/laser_show/idn/frame_rules.clj:44`) passes any finite number, so a long gets through (`streaming_engine_test` `driver-gets-sanitized-frames-test` turns the check off). ★(a) C-1 says "finite numbers", no code change; (b) the sanitizer coerces to double (a safety-stage change: needs your yes and a `Safety-reviewed:` trailer).

Reply all ★, or name the ids you'd change.
