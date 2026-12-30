# On a Mac, other programs don't hold up the lasers

**Status:** In progress (2026-12-29)   **Last verified against:** `67184c4ba`
**Depends on:** none   **Supersedes:** none   **Related findings:** `2026-12-29-jitter-budget` 09 (on its own branch)

## Start here
Tier 1, on `mac-priority/build`. Next is: the code, then the measurements below, then As built.

**Repro (09 §3):** M1, 1 s bursts of other programs' work. The worst FB4 send used 995 ms of a 20 ms queue at 16 lasers; IDN was 391 ms late at 4. With the clock and senders real-time and every other thread at +15: 15.5 and 12.2 ms.
**Cause:** our threads run at 31, the priority of any program, and `process-priority/raise!` (`common/process_priority.clj:52`) does nothing on macOS.

## Changes
- `common/process_priority.clj`: `raise!` on macOS starts one daemon thread that puts every ordinary (31) thread of the app at +15, once a second, and hands back each port and the list. **NEW** `real-time!`: the calling thread joins the real-time class; nothing until `raise!` has run, so tests, `start-test!` and a REPL's `(start)` stay as they are. Foreign-function calls into libSystem only.
- `services/show_clock.clj:415` (`run-clock`'s thread) and `backend/streaming_engine.clj:855` (`start!`'s thread) call `real-time!` first. The warm-up's engines (`output-errors/without-reports`) don't.
- `app.clj:508` already calls `raise!` in `-main` only.
- `.github/workflows/build-and-test.yml:246` already runs `process-priority-test` on macOS and Windows.
- `docs/PROCESS_PRIORITY.md`, AGENTS.md's `common/` row.

**To decide by measurement:** raise from the start, or only after the warm-up. If it must wait, the end of the warm-up's thread opens it, however it ends.

## Rules to keep
A thread below 31, above it or real-time is left alone. Nothing throws into the clock or an engine. A refusal is logged once. Windows is unchanged; Linux gets nothing. The sanitize call and the safety stage aren't touched.

## Tests (`laser-show.common.process-priority-test`)
- `raise-asks-windows-and-leaves-other-systems-alone-test`: its row for macOS.
- **NEW** on a Mac: a thread that calls `real-time!` is at 97; one started after `raise!` reaches 46; a real-time thread and one the system keeps low are still there after a sweep; before `raise!`, `real-time!` changes nothing.
- **NEW** a refusal: `raise!` and `real-time!` return, and one warning is logged.
- `laser-show.backend.streaming-engine-test`, `services.show-clock-test`: the thread asks for itself, a dry engine doesn't.

## Measurements
FB4 at 16 and IDN at 4 (2 × 5 min an arm), cold starts at 16 and 96, FB4 at 96, a leak check, the stand-in press.
