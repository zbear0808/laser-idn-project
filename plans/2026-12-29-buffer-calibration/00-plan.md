# Buffer calibration: measure how much buffer this computer needs

**Status:** In progress (2026-12-29: P1 and P2 built, not landed)   **Last verified against:** `749b367ad`
**Depends on:** none   **Supersedes:** none   **Related findings:** `plans/2026-12-24-buffered-pacing/` BP2 (what FB3 and FB4 still draw after a BLACKOUT)

Paths are under `src/laser_show/` unless they start with another folder. **NEW** marks what doesn't exist yet. "Lead" is the card's name for the buffer: how many ms of points a laser's queue is kept filled with (`output/fields.clj:55`, 5 to 250, default 30).

**Tier 2:** P2 saves a setting and changes what a laser's lead is read from. P1 saves nothing and changes no laser.

## Start here

The app plays its cues on this computer into sessions that reach no device, waits for the JVM to warm up, and records the most any send used of its buffer. A pure rule turns that into a lead.

| Phase | What | State |
|---|---|---|
| P1 | The rule and the measuring service, from a REPL | done, see As built |
| P2 | The setting, the button in Settings, how lasers take the number | done, see As built: P2 |

**Next is** the integrator's review, the full suites and the land.

### The owner's answers (2026-12-29)

| Id | Decided |
|---|---|
| BC1 | The number is this computer's setting, never in a show or rig. A laser with a Lead typed on its card keeps it; "Use this computer's" on the card lets go of it. Lasers saved with 30 before this count as typed |
| BC2 | The test changes nothing by itself: it offers "Use 15 ms" |
| BC3 | At most 60 ms |
| BC4 | **Down to 15 ms**: "we should allow buffers less than 30 ms. that's actually the goal. ideally we could get down to 15ms". A computer never tested stays at 30 |
| BC5 | 10 minutes after 1 minute of warming up |
| BC6 | The rig's own lasers that are on, playing the open show's cues |

## 1. Current behaviour (file:line)

- **A lead is a laser's own.** `make-projector-config` writes 30 into every new laser (`events/handlers/projector.clj:48`, `:62`, `:75`), the card's field changes it (`views/tabs/projectors.clj:153`, `:projectors/update-settings`, clamped at `events/handlers/projector.clj:385`), and it is saved with `[:projectors]`: the rig file, and a copy in the show's `hardware.edn` (`state/domains.clj:493`).
- **The engine reads it live,** through `lead-ms-of` (`backend/multi_engine.clj:334`), on each ask of the pull loop (`backend/streaming_engine.clj:555`). A missing one reads as 30.
- **Only a driver with a `:buffer-state` has a queue:** FB3, FB4, ILDAWave, and LSPS when its bridge replies. IDN is pushed one frame a tick; its lead does nothing and its card shows none (`views/tabs/projectors.clj:245`).
- **Each send's queue is already recorded:** `record-send!` (`profiling/frame_profiler.clj:89`) keeps `queued-us`, `taken-ns` and `sent-ns` in a ring of the engine's last 1,000 sends.
- **The warm-up already does the hard part** (`services/warm_up.clj`, `docs/OUTPUT_DRIVERS.md` §1.15): real engines, a driver's `:open-dry`, no address handed on, nothing in the status, ended by the first Stream (`before-start!`, `backend/output_runtime.clj:141`).

## 2. Root cause

How late a thread runs is the computer's doing (cores, other programs, the OS), so one default can't fit: 4 to 48 lasers on the test laptop never used over 16 ms, and a busy Mac used over 100. Nobody can guess their own, and nothing in the app says it.

## 3. Reuse / extend

| Existing thing (file:line) | How it's reused |
|---|---|
| `services/warm_up.clj` `dry-config` `:52`, `output-kind` `:60`, `dry-driver` `:80`, `engines` `:94`, `cues` `:141`, `stop-engines!` `:175`, `cancel!` `:200`, `stop!` `:207` | moved to **NEW** `services/dry_run.clj`, used by both. One slot holds the one dry run there is, so one `cancel!` ends either |
| `offline-render/play!` (`services/offline_render.clj:111`) | renders each cue tick by tick as it is played, so the rendering's load is there throughout |
| `samples-since` (`profiling/frame_profiler.clj:40`) | read for one ring, by **NEW** `sends-since` |
| `fields/lead-ms` (`output/fields.clj:55`) | its `:default` is a computer's lead until a tested one is used |
| settings.edn (`state/settings_file.clj`, `domains/machine-config-keys` `:479`) | P2: where a computer's own settings already live |

## 4. Changes per namespace

**P1**
- `laser-show.services.dry-run` (**NEW**): what the warm-up and the test share. `start! [thread-name work]` stops the run before it, gives a promise of what `(work going?)` returns, `:streaming` when output is wanted, `:failed` when it throws. It is a namespace of its own because the test isn't a warm-up.
- `laser-show.services.warm-up` (existing): keeps its numbers (96 sessions, 60 cues, 2 ticks) and `start!`.
- `laser-show.output.lead-advice` (**NEW**, pure): `used-ms [lead-ms send]`, `advice [readings limits]`, `limits`.
- `laser-show.services.buffer-calibration` (**NEW**): `start! [state times]`, `standard-times`.
- `laser-show.profiling.frame-profiler`: **NEW** `sends-since [ring from-ns]`.
- `laser-show.app`: gives `dry-run/cancel!` to `output-runtime/open!`, in `start-test!` too, so a run from a test-mode REPL also ends on Stream.

**P2**
- `state/domains.clj`: **NEW** `[:config :output]`, in `machine-config-keys`, and `[:backend :lead-test]`. `state/extractors.clj`: **NEW** `computer-lead-ms`, the one reader, clamped and finite-checked.
- `events/handlers/projector.clj`: a new laser has no `:lead-ms`; `:updates {:lead-ms nil}` removes one.
- `backend/multi_engine.clj`: `engine-inputs` carries this computer's lead, and `lead-ms-of` reads the laser's, then this computer's, then 30.
- `events/handlers/lead_test.clj` (**NEW**), `status/lead_test.clj` (**NEW**, the words, pure), `views/components/buffer_settings.clj` (**NEW**), the laser's card in `views/tabs/projectors.clj`.
- `events/show_lock.clj`: refuses `:lead-test/use` and `:lead-test/use-default`, as it does a Lead typed on a card (`:projectors/update-settings`). Running the test isn't locked: it changes nothing.

## 5. State placement

| Key / path | Lives in | Written by | Undo/dirty? |
|---|---|---|---|
| the running dry run (P1) | an atom in `services/dry_run.clj` | `start!`, `stop!` | no |
| `[:config :output]` `{:lead-ms :lead-test {:at-ms :worst-ms :lasers}}` (**NEW**, P2) | settings.edn: this computer's | `:lead-test/use`, `:lead-test/use-default` | no, as the other machine settings |
| `[:backend :lead-test]` (**NEW**, P2) `{:phase :run-id :done-secs :total-secs :result}` | runtime state, not saved | `:lead-test/start`, then `/progress` and `/done`, ignored unless their `:run-id` is the current one | no |
| `[:projectors id :lead-ms]` (existing) | the rig | `:projectors/update-settings`, as now | yes, as now |

## 6. Events and effects (P2)

| Key | Exists? | From | Pure? |
|---|---|---|---|
| `:lead-test/start`, `/cancel`, `/progress`, `/done`, `/use`, `/use-default` | **NEW** | the Settings section; `progress` and `done` from the effect | yes |
| effect `:lead-test/run` | **NEW**: `buffer-calibration/start!`, which returns at once; dispatches `progress` at most every 5 s and `done` | `start` | no |
| effect `:lead-test/cancel` | **NEW**: `dry-run/cancel!` | `cancel` | no |
| `:settings/write` | yes (`events/core.clj:831`) | as now | no |

## 7. The rule, data and invariants

**Used** of one send = lead − queue when the engine asked + the time until the send returned. At or over the lead, the queue ran dry.

**The test's lead is the limit (60),** not 30: a queue can't show a stall longer than itself, and nothing over the limit is ever suggested.

**The suggestion** = worst + the larger of 5 ms and half the worst, rounded up to 5, then held between 15 and 60. The verdict compares it with the lead in use (30 here).

| Worst used, ms | With margin | Suggests | Verdict |
|---|---|---|---|
| 5 | 10 | 15 | `:shorter` |
| 9.4 | 14.4 → 15 | 15 | `:shorter`: "This computer can use 15 ms. Lasers react 15 ms sooner." |
| 12 | 18 → 20 | 20 | `:shorter` |
| 16 | 24 → 25 | 25 | `:shorter` |
| 20 | 30 | 30 | `:same` |
| 22 | 33 → 35 | 35 | `:longer` |
| 29 | 43.5 → 45 | 45 | `:longer` |
| 40 | 60 | 60 | `:longer` |
| 41 | 61.5 → 65 | 60 | `:too-slow`: needs more than the limit |
| no reading | – | nil | nothing had a queue |

**Why that margin.** Half the worst is for stalls rarer than the test is long; it is a judgement, *unverified*. The 5 ms also has to cover the points FB3 and FB4 still hold back but count as queued: see As built: P2.

**What the user is told (P2):** the verdict, the slowest moment with its time and laser count, how often the lead in use would have run dry, and always: "A shorter buffer makes lasers react sooner, but they go dark for a moment if this computer stalls for longer than it did in the test. Test again after you add lasers or change what else runs on this computer." A longer one also says that FB3 and FB4 draw for that much longer after E-STOP or BLACKOUT.

**A result:**

```clojure
{:outcome :measured :verdict :shorter :lead-ms 15 :needs-ms 15 :worst-ms 9.4 :current-ms 30
 :worst-at-ms 1798545660031 :stalls 0   ; times the lead in use would have run dry
 :lasers 16 :measured 16 :left-out 0 :secs 600}
{:outcome :no-queue}   ; IDN only, or no driver that knows its queue
{:outcome :streaming}  ; not started: output is on
{:outcome :stopped}    ; Stream was pressed, or stop!: no number from part of a test
{:outcome :failed :message "…"}
```

**What it plays (BC6).** One dry session per laser that is on, with its own driver, scan rate and settings. Push drivers play along for their load and are not measured. Each session is in every zone group. A cue plays for half a second, 60 cues over and over, so the warm-up minute plays each twice and compiles it: a cue first seen in the test would count the compiler as the computer's fault. When a picture is dark, a laser repeats its last lit one: a dark queue runs dry by design, and would read as a stall.

**While streaming** it refuses, since it would take CPU from the show. Stream during a test ends it at once; its sessions close behind it, as the warm-up's do.

Invariants:
1. Only `:open-dry` is called, with no address; nothing in the status, the registry, the error list or app state.
2. The suggestion is a multiple of 5 within the limits, and never falls when the worst rises.
3. `:needs-ms` is at least 5 ms over the worst.
4. A stopped or refused test gives no number.

**What it can't tell:** the network, USB and the DAC's own clock (dry sessions stay on this machine); a device whose queue is shorter than 60 ms, or a picture too long for the room left beside 60 ms of points (over about 1,880 at 30,000 pts/s on FB3 and FB4), both of which read as using more than they did; stalls rarer than the test is long. LSPS isn't measured: no bridge answers a dry session.

**P2's contract:** settings.edn gains `:output {:lead-ms 15 :lead-test {:at-ms 1798545720000 :worst-ms 9.4 :lasers 16}}`. A `:lead-ms` that is missing or not a number is none; others are clamped (`fields/clamp-lead-ms`). It is never in a show zip or rig file. Pinned first: `persistent_test/no-machine-key-ships-in-a-show-test`.

| Laser's own | This computer's | Lead |
|---|---|---|
| – | – | 30 |
| – | 15 | 15 |
| 30 | 15 | 30 |
| `##NaN` | 15 | 15 |
| – | `##NaN` | 30 |

## 8. Tests

P1, unit:
- **NEW** `laser-show.output.lead-advice-test`: `used-ms-test`; `advice-test` (the table above, the invariants over 0 to 100 ms, stalls merged within a second).
- `laser-show.services.warm-up-test` (existing) holds that no dry run reaches a device.
- **NEW** `laser-show.services.buffer-calibration-test`: a fake queue is measured, and a stall made on purpose shows; only `:open-dry` is called; Stream ends it with `:stopped`; it refuses while streaming; a rig of IDN alone gives `:no-queue` at once.

P2: rows in `multi_engine_test/lead-ms-of-reads-the-newest-snapshot-test`, `projector_handlers_test/lead-ms-clamps-test`, `persistent_test/no-machine-key-ships-in-a-show-test` and `settings_file_test/round-trip-test`; **NEW** `events.lead-test-handlers-test` (one run at a time, a stale run's reports, use and back, the show lock), `status.lead-test-test` (the words, a bad settings.edn) and `ui-test.buffer-settings-test` (the main path with a real short test on a fake queue).

By hand, when a machine is quiet: the test on `pop-os` with 64 and 96 simulated FB4s, beside the probe's numbers.

## 9. Out of scope / alternatives considered

- **Changing the lead while the show runs, from its own late sends:** the honest cure for rare stalls, but it moves the E-STOP delay without asking. Later, if the test proves too short-sighted.
- **The launch warm-up as the test:** 4 s long and on cold code; it measures the compiler.
- **A synthetic load instead of the app's cues:** measures the wrong code.
- **Measuring at 30 ms:** any stall past 30 would read as about 30, so "needs 45" and "needs 200" would look the same.
- Refactor in place: `warm_up.clj` splits, its behaviour stays.

## As built: P1 (2026-12-29, branch `buffer-calibration/plan`)

| Commit | What |
|---|---|
| `08bf9cf15` | `output/lead_advice.clj`: the rule of § 7 and its table test |
| `363d64e5f` | `services/dry_run.clj` out of `warm_up.clj`; the profiler's `sends-since`; the app gives `dry-run/cancel!` to the output runtime |
| `9b79c95f6` | `services/buffer_calibration.clj`, its tests, `docs/OUTPUT_DRIVERS.md` §1.15, AGENTS.md's table |

**From a REPL,** with output off, in the app or its test mode (11 minutes):

```clojure
(require '[laser-show.services.buffer-calibration :as calibration])
(def result (calibration/start! (laser-show.state.core/get-raw-state) calibration/standard-times))
(deref result 0 :running)
(laser-show.services.dry-run/cancel!)   ; or press Stream
```

**Tests, green:** `lead-advice-test`, `buffer-calibration-test`, `warm-up-test`, `docs-test`, `comments-test`, `or-defaults-test`, the profiler's, and the headless `start-loads-addons-before-the-scan-test`; kondo on `src test scripts`, and the reflection check. Red with the code broken on purpose: without the lit repeat `a-dark-cue-is-no-stall-test`, without the stopped check `no-number-test`, without the ring read `a-stall-reaches-the-result-test`.

**Smoke on the Mac** with the Pangolin add-on's real dry sessions (`latency-bench`'s checkout), 30 s and 30 s, other programs running, so not evidence of speed: 4 FB4s, 16 FB4s and 4 FB3s all measured, worst 10.1, 7.5 and 13.4 ms, no false stall over the 60 cues; IDN alone gave `:no-queue` at once; no thread, engine or status left behind.

**Different from § 4:**
- The warm-up now renders each cue's second tick while the first plays, not both before. Same cues, ticks and pace; its effect on the first second of output is *unverified* and was last measured on the Windows laptop before this.
- `start-test!` gives the runtime `dry-run/cancel!` too.

**Left:** P2. The full 10 minutes has not been run, nor anything at 64 or 96 lasers; both wait for a quiet machine. Nothing here touches the safety stage.

## As built: P2 (2026-12-29)

| Commit | What |
|---|---|
| `1c82deaba` | The rule down to 15 ms, the setting, the test's events and words, Settings → Buffer, the laser's card, README, `docs/OUTPUT_DRIVERS.md` |
| `f658e2012`, `60dcc9c0a` | The two verify skills' sync commits, after `clj -M:tlc` on each: every result as recorded, no step moved |
| `1e7899b09` | origin/master merged (`0325c52f2`) |

**From P1, changed:** `dry-run/start!` returns at once and the new run waits for the last one on its own thread, so it can be called from the event thread, and a Cancel or Stream pressed right after can't be missed.

**Held points (BC4's margin).** `used-ms` counts points FB3 and FB4 hold back as queued. Read from the drivers' own `:outbox` at each send, 4 dry sessions, 25 s a row; "true" = used + held:

| Machine, driver, lead | Used p50 / p99, ms | True p50 / p99 |
|---|---|---|
| pop-os, FB4, 15 | 1.3 / 3.7 | 2.4 / 4.9 |
| pop-os, FB4, 30 | 1.4 / 3.7 | 2.5 / 5.6 |
| pop-os, FB4, 60 | 1.4 / 3.3 | 2.5 / 5.2 |
| Mac, FB4, 15 | 2.0 / 3.8 | 3.8 / 6.8 |
| Mac, FB3, 15 | 2.8 / 4.3 | 2.9 / 5.2 |

- So about 1 ms on Linux, as the latency runs found, and up to 3.4 ms on the Mac. It doesn't grow with the lead, since `hold-size` holds at most the last refill. The worst send's true value was the same as its used one, or up to 4.5 ms more with 20 ms stalls made on purpose.
- **Not corrected in `used-ms`:** the host can't know it. The last send's refill is a bound, but it reads 2 to 3 ms too much on FB3 and doubles after a dry queue. The exact fix is the driver's: a `:held-points` beside `:queued-points`. Until then it comes out of the 5 ms, which it doesn't use up.

**The warm-up's new rendering is no worse** (`pop-os`, a fresh JVM a run, sides interleaved, master `daa9b9f58` against `1c82deaba`, simulated FB4s, lead 20, 40 s from the start). Gaps = sends that found the queue dry; median (range):

| Lasers, warm-up had | Side, runs | Gaps, first 5 s | Gaps, 5 to 40 s | Warm-up took, s |
|---|---|---|---|---|
| 96, played the cue | master, 4 | 54 (11-87) | 4 (0-17) | 12.0 |
| | branch, 4 | 28 (17-109) | 4 (0-24) | 10.7 |
| 96, not played it | master, 4 | 125,000 (79,000-164,000) | 41,000 (15,000-90,000) | 9.4 |
| | branch, 4 | 116,000 (96,000-130,000) | 56,000 (47,000-136,000) | 8.3 |
| 16, not played it | master, 2 | 14 (11-16) | 0 | 9.5 |
| | branch, 2 | 36 (16-55) | 0 | 8.6 |

The ranges overlap in every row, so the new rendering stays. Four runs a side can't rule out a small difference. On this box a 96-laser cue the warm-up never played starts badly on both sides, far worse than on the Windows laptop: not this plan's, but worth knowing.

**The real test, full length, 16 FB4s on `pop-os`** (the add-on's dry sessions, the default show). "Others" is what everything but the app used, of 8 threads:

| Run | Others, mean / worst 10 s, cores | Worst send, ms | Suggests |
|---|---|---|---|
| **quiet** (21:36) | 0.7 / 1.6 | 18.1 | **30, `:same`** |
| busy (19:12) | not sampled; the box swapped and was 57 % busy | 56.1 | 60, `:too-slow` |
| busy (19:31) | 2.8 / 6.1 | 44.0 | 60, `:too-slow` |
| busy (19:43) | 2.9 / 7.0 | 75.1 | 60, `:too-slow` |
| busy (19:56) | 2.1 / 6.7 | 29.6 | 45, `:longer` |
| busy (20:08) | 2.2 / 6.2 | 35.0 | 55, `:longer` |

- **This laptop doesn't get to 15 ms,** even quiet: it would need a worst send of 10 ms or less in ten minutes. One send decides the number.
- In the last four busy runs the worst send fell in a 10 s slice where other programs used 5.3 to 7.0 cores. So the test shows other programs' load, as it should, and a user who runs it with something heavy open gets a long buffer.

**Tests, green:** the 21 unit namespaces touched (434 tests), six headless UI namespaces (63), kondo on `src test scripts` and `dev`, the reflection check, both TLC models. `engine-inputs-are-the-ticks-own-maps-test` gained the new key. Screenshots, looked at: `debug-output/buffer/1-nothing-to-test.png` to `9-card-follows.png` in this worktree.

**Different from the plan:** events are `:lead-test/*` in a handler of their own, not `:output/*`, which is streaming's.

**Left:** the full suites and the land; FB3 or FB4 hardware at 15 ms (nobody has seen one run that short); `:held-points` in the add-on, if 15 ms turns out tight.
