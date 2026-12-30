# On a Mac, other programs don't hold up the lasers

**Status:** In progress (built 2026-12-30, not merged)   **Last verified against:** `67184c4ba`
**Depends on:** none   **Supersedes:** none   **Related findings:** `2026-12-29-jitter-budget` 09 (on its own branch)

## Start here
Tier 1, on `mac-priority/build`. Built and measured. Next is: the integrator's review and gate, then delete this plan.

**Repro (09 §3):** M1, 1 s bursts of other programs' work. The worst FB4 send used 995 ms of a 20 ms queue at 16 lasers; IDN was 391 ms late at 4. With the clock and senders real-time and every other thread at +15: 15.5 and 12.2 ms.
**Cause:** our threads run at 31, the priority of any program, and `process-priority/raise!` (`common/process_priority.clj:52`) does nothing on macOS.

## Changes
- `common/process_priority.clj`: `raise!` on macOS starts one daemon thread that puts every ordinary (31) thread of the app at +15, once a second, and hands back each port and the list. **NEW** `real-time!`: the calling thread joins the real-time class; nothing until `raise!` has run, so tests, `start-test!` and a REPL's `(start)` stay as they are. Foreign-function calls into libSystem only.
- `services/show_clock.clj:415` (`run-clock`'s thread) and `backend/streaming_engine.clj:855` (`start!`'s thread) call `real-time!` first. The warm-up's engines (`output-errors/without-reports`) don't.
- `app.clj:508` already calls `raise!` in `-main` only.
- `.github/workflows/build-and-test.yml:246` already runs `process-priority-test` on macOS and Windows.
- `docs/PROCESS_PRIORITY.md`, AGENTS.md's `common/` row.

**Decided by measurement:** raise from the start (As built).

## Rules to keep
A thread below 31, above it or real-time is left alone. Nothing throws into the clock or an engine. A refusal is logged once. Windows is unchanged; Linux gets nothing. The sanitize call and the safety stage aren't touched.

## Tests (`laser-show.common.process-priority-test`)
- `raise-asks-windows-and-leaves-other-systems-alone-test`: its row for macOS.
- **NEW** on a Mac: a thread that calls `real-time!` is at 97; one started after `raise!` reaches 46; a real-time thread and one the system keeps low are still there after a sweep; before `raise!`, `real-time!` changes nothing.
- **NEW** a refusal: `raise!` and `real-time!` return, and one warning is logged.
- `laser-show.backend.streaming-engine-test`, `services.show-clock-test`: the thread asks for itself, a dry engine doesn't.

## Measurements
FB4 at 16 and IDN at 4 (2 × 5 min an arm), cold starts at 16 and 96, FB4 at 96, a leak check, the stand-in press.

## As built (2026-12-30)
**Commits:** `18d7c2218` raise! and real-time! on macOS; the next one, give-way!; then docs and this note.

**From the start, not after the warm-up.** 96 FB4s, Stream pressed 1 s into the warm-up, 5 starts each on a fairly quiet Mac:

| | All lasers lit after, s | Compiler, cores in the first 2 s | Worst use, ms |
|---|---|---|---|
| As today | 4.8-6.4 | 0.35-0.50 | 56-130 |
| Raised only at the warm-up's end | 4.8-8.8 | 0.2-0.6 | 11-452 |
| Raised from the start, senders real-time at the warm-up's end | 5.3-7.9 | 1.1-3.3 | 6-25 |
| Raised from the start, all of it | 5.6-**11.8** | 0.6-3.0 | 5-78 |

- Waiting is worse: until then the compiler shares the CPU with 96 warm-up senders. Those senders, not the real-time ones, starved it: they used 5-6 cores while the thread that stops them waited its turn.
- **Deviation: a third call, `give-way!`.** The warm-up's senders go to 30, one below ordinary, so they aren't lifted. The same test on a busier Mac (others at 2-4 cores), 5 each:

| | All lit after, s | Compiler, cores in 0-2 s | Worst use, ms |
|---|---|---|---|
| As today | 6.7-11.5 | 0.2 | 413-706 |
| Without give-way! | 5.8-8.4 | 0.4-3.1 | 10-938 |
| **As built** | **4.9-6.7** | **3.1-3.6** | 6-109 |

- **As built, the other presses:** 96 lasers at once (3 starts): lit by 5.8 s, worst 7-159 ms. After the warm-up (2): 5.0 s, 6 and 9 ms. 16 lasers at 1 s (2): 0.9 s, 72 and 48 ms. What is left over 20 ms came in one to five lasers' first 3 s, but for one of 35 ms at 12.5 s.
- **Before give-way!, 16 lasers, 60 s** (2 starts for each press): worst 5-28 ms and 0-2 episodes of 8 ms or more, against 17-23 ms and 5-66 as today. The 28 was at 0.9 s.
- A cancelled or failed warm-up changes nothing, as `raise!` doesn't wait for it.

**Bursts:** the same seeded ones as 09. Worst in each burst, ms, median / 90 % / max; no FB4 queue ran dry with the fix.

| | Bursts | As today | With the fix |
|---|---|---|---|
| FB4 16 (2 runs each) | 72 | 85 / 404 / 927 | **2.8 / 4.4 / 6.1** |
| IDN 4 (2 each) | 72 | 82 / 242 / 653 | **1.4 / 3.7 / 13.1** |
| FB4 96 (1 each) | 36 | 323 / 897 / 985 | **2.6 / 4.7 / 5.1** |

- **Between bursts:** FB4 16, episodes of 8 ms or more 534 to 4 (worst 73.6 to 15.9). IDN 165 to 3 (worst 32.8 to 22.3).
- **Stand-in press, in bursts:** the UI thread has it after 3 / 664 / 757 ms (median / 99 % / max) today, 0 / 16 / 41 with the fix; over 100 ms, 14 % to none.
- **Compiler in bursts:** 0-1 ms/s on FB4 (13-30 today), 20-28 on IDN (28-38).
- **Other programs' CPU between bursts, mean cores.** Today / fix: FB4 16 7.2, 1.9 / 3.4, 2.5; IDN 5.4, 0.9 / 5.1, 5.0; FB4 96 1.0 / 1.4. So the arms weren't equally loaded; FB4's first run today was the busiest.
- These runs were made before give-way!, which changes only the warm-up's threads.

**Leaks:** none. 15,000 passes over 230 threads (4 hours' worth): the thread's port count stays at 1, and memory regions are the same after 10,000 and 15,000. A pass takes 0.29 ms and makes 277 KB of garbage.
**From outside (`ps -M`), 16 lasers:** 17 threads at 97, 59 at 46, one at 31 (just started).

**Time constraint:** 10 ms of work due within 15, not 09's 5 and 10. Read in XNU's `sched_prim.c`: once a thread has used its work time its deadline is dropped, and other real-time threads go first. A 9 ms tick would lose its place. (At 96 lasers with the fix, ticks took 3.1 ms median, 5.8 at 99 %, 14.8 at worst.) The two weren't compared side by side.

**Tests:** `process-priority-test` (5), with the engine, stop, pull, output-runtime, warm-up, show-clock, comments, docs and or-defaults namespaces: 162 tests, 0 failures. Its planned engine and clock rows are one test there. kondo clean, reflection check passed. CI's step already runs it on macOS and Windows, so the workflow is unchanged.

**Open**
- No Intel or newer Mac, real DAC, real E-STOP press to dark, launch from Finder, or run over 5 min.
- `verify-output-lifecycle` covers `streaming_engine.clj`: `start!`'s thread now sets its priority before `run-engine`. No modelled step changed by my reading; TLC wasn't run, nor its sync commit moved.
- Data and scripts: `~/scratch-macprio/` (`cold*.plan`, `main.plan`, `cold_ana.py`, `ana.py`, `out.noindex/`).
