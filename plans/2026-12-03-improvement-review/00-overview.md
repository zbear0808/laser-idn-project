# Improvement review 2026-12-03: overview

**Status:** Review (2026-12-03)   **Last verified against:** `426648c2`
**Depends on:** none   **Supersedes:** none   **Related findings:** `plans/2026-11-07-improvement-review/@e842569c` (every finding reconciled in the area files' first tables); the agent practices review (`plans/2026-12-01-agent-practices-review/00-overview.md@40257272`); performance-recording § 8 F-1 and F-2 (`plans/2026-12-02-performance-recording/00-overview.md`)

Six read-only reviews ran in parallel on 2026-12-03, one per area, against `426648c2` (master). Each one read its whole area, ran small probes in one-shot headless JVMs (no display, no DAC, loopback only), and reconciled the 2026-11-07 review's findings. Findings are cited as `NN #n` and proposals by their area's label (`04 MR1`, `05 QW1`). Paths are under `src/laser_show/` unless they start with `test/`, `docs/`, `plans/` or `.github/`.

## Start here

- **Your focus:** work that can be built and proved **without a real display or a real DAC**. Every finding says whether its fix can be proved headless, and every proposal names its planning tier (`.agents/rules/planning-guide.md` § "How much plan"). The probe scripts were in the reviewers' scratch folders and aren't kept, so each finding describes the probe behind it.
- **Since 2026-11-07:** 97 of that review's 146 findings are fixed or settled, 26 partly, 23 still open, and none regressed (§ 8).
- **New:** 105 findings. All but seven can be fixed and proved headless; those seven need a device or a desktop only to confirm. Five are High:
  - a double-click on a filled grid cell switches the Master off, or plays the cue (01 #1);
  - the Master isn't the last dimmer: a cell added after it undoes it (03 #1, 04 #4);
  - an OSC fader learned as a cue's key flashes the cue on every message (05 #1);
  - a control that never sends a release holds HIT and then leaves its key dead; on a While-held cue it stays lit for good (05 #2);
  - nothing starts the jar that ships, and the release workflow hasn't run since February (06 #1).
- **The safety stage holds** (04 § 2.2): it is the last stage, every driver gets sanitized frames, and failures go dark. What leaks is around it (theme T2). No input, saved binding or file can reach the show lock or a safety question today (02 #2, 05 § 2.4), but in-app code can answer a safety question for itself (02 #1).
- **Next is** the items that wait on § 6. "All ★" is a complete answer, or name the exceptions. Decisions 1–13 unblock the rest of Phase 1. Decision 32 is answered.
- **Built (2026-12-03), in six lanes** (§ 4), each read twice by a reviewer and fixed. Each lane's brief had its As built; the briefs are deleted, read them at `e842569c` (§ 10). § 10 says what was built, what was found on the way, and what's left.

## 1. The six reviews

| # | Area | File | New findings (High) | The 2026-11-07 findings now | Candidate plans |
|---|---|---|---|---|---|
| 01 | Views / UI / CSS | [01-views-ui.md](01-views-ui.md) | 14 (1) | 26: 20 fixed, 5 partly, 1 open | 9 |
| 02 | Events / state | [02-events-state.md](02-events-state.md) | 18 (0) | 28: 23 fixed or superseded, 2 partly, 3 open | 9 |
| 03 | Animation / effects | [03-animation-effects.md](03-animation-effects.md) | 18 (1) | 25: 12 fixed or superseded, 4 partly, 9 open | 13 |
| 04 | Output pipeline | [04-output-pipeline.md](04-output-pipeline.md) | 18 (0) | 28: 20 fixed, 6 partly, 2 open | 13 |
| 05 | Input / triggers | [05-input-triggers.md](05-input-triggers.md) | 19 (2) | 21: 14 fixed or settled, 2 partly, 5 open | 14 |
| 06 | Testing / build / tooling | [06-testing-build-tooling.md](06-testing-build-tooling.md) | 18 (1) | 18: 8 fixed, 7 partly, 3 open | 14 |
| | **Total** | | **105 (5)** | **146: 97 fixed, 26 partly, 23 open; none regressed** | **72** |

Each area file ends § 4 with its candidate plans, ready to become a plan or a brief. § 3 below ranks them across areas.

## 2. Cross-cutting themes

Each was reported by two or more areas. Each has one central fix.

**T1 · The Master isn't the last dimmer, and a double-click switches it off.**
- 03 #1 and 04 #4 both reproduced F-1. The effects grid chains its cells in map order (`services/frame_service.clj:94-101`). In a new project the Master runs first, so with fader 1 at 25 % a Set Color cell added later gives full brightness (03), and a 3× Intensity gives 0.75 instead of 0.25 (04). Past 8 cells the order reshuffles.
- At exactly 0 nothing relit (03: 19 point effects after the Master, 200 parameter sets each), and BLACKOUT never goes through the effects. So the operator's main control fails, not the safety stage.
- 01 #1 adds the gesture: double-clicking the Master to edit it switches it off, and double-clicking a cue plays it.
- **Central fix:** one change in `get-active-global-effects`: reading order, Master-only cells last (03 QW1 = 04 MR3), with 01 QW1's edit gesture. Decisions 1–3. It lands before performance-recording P1 and P2, which assume it.

**T2 · Limits that leak around the safety stage.**
- *After it:* a driver's frame cut drops the stage's dark hold, so the jump back to the frame's start crosses a blocked area (04 #1, probe P1c).
- *Before it:* the test pattern's 50 % ceiling is applied before calibration, and a lifting RGB curve takes it to 0.998 (04 #2). A scan rate above the driver's own maximum reaches the engine and the fit guard (04 #3).
- *In the pipeline:* the generic dialog events can write a safety question's own answer, and a probe widened a streaming laser's zone to the full range with nobody answering (02 #1). Calibration mode passes SHOW LOCK (02 #3). A laser added by hand while streaming lights at once at the full range (02 #4). The lock doesn't keep a cell's bindings (05 #10).
- *At the edges:* Enter answers a safety question on macOS, where Allow is the default button (05 #13), and cancels questions on Windows and Linux (06 #8). The OSC server takes any sender on any interface (05 #5).
- **Central fix:** one safety-tightening series, one pin per leak and `Safety-reviewed:` on each commit: output side 04 MR1, QW2, MR2; pipeline side 02 Q1, M4, M5 and 05 QW2. Most of it is tightening, which AGENTS.md leaves free. Decisions 4–10 are yours.

**T3 · Holds that don't end, and a BLACKOUT that doesn't cover keys.**
- A control that sends no release (Companion and Stream Deck, QLab) holds HIT until the watchdog, then leaves the key dead for the session; on a While-held cue it stays lit for good (05 #2).
- An OSC fader learned as a cue's key flashes the cue on every message (05 #1).
- A key bound to a grid cue lights during BLACKOUT, while Perform says BLACKOUT is on (05 #3). Grid clicks during BLACKOUT are decision V2 A (03 #1's note); the README also calls BLACKOUT "the one sure way to dark".
- The watchdog runs on the wall clock (05 #4). A pulled MIDI cable leaves its holds (05 #6). On-screen pads carry no input time (02 #12).
- **Central fix:** 05 QW1 (a press counts as a repeat only while its hold is live; a bang is a tap; the watchdog on the show clock), proved by 05 M2's seeded walk of the trigger layer. Then 05 M1 (OSC values as levels) and M3 (hold guards). Decision 9.

**T4 · One bad value takes everything down.**
- One projector with a bad config keeps every projector from starting (04 #6). One cue with a string tempo stalls the show clock for every projector (03 #4). One out-of-range number fails a whole rekordbox XML (05 #12).
- The timeline inspector saves NaN and Infinity into shows (01 #3). A saved trigger can send an event nothing routes (02 #7, 05 #11, 06 #10).
- **Central fix:** refuse at the edge, contain at the loop. The timeline model's ops refuse non-finite numbers (01 QW3), and the readers return nil for odd values (05 QW3). Each loop catches per item: per projector in `start-engine!` (04 QW1), per run in `show-time/step` (03 QW2). Contract tests pin routing (02 Q3 with 06 Q5).

**T5 · Failures nobody sees.**
- A handler or effect that throws is only logged (02 #8), and Open and Save failures don't say why (02 #9).
- A DAC that's gone still reads "Streaming · 60 fps" (04 #7). Perform says "No Preview" while every laser draws (01 #4). The status bar's Effects time is always 0 (04 #13).
- An exception on the FX thread fails the *next* UI test (06 #6). In the shipped jar, logging goes through timbre, so `resources/logback.xml` is never read (06 #2).
- **Central fix:** every failure becomes a notice or a status line. 02 M3 (a rate-limited notice per failing handler or effect), 02 M1 (the reason), 04 LE1 (IDN acknowledgements, proved with the fake DAC answering), 01 MR2 (honest laser tiles on Perform), 06 Q2 (an FX error fails its own test), 06 Q1 (one logger).

**T6 · Two clocks.**
- Inputs and the pipeline's `:time` are wall-clock milliseconds. The show clock, Link, the CDJs and MTC are monotonic (05 #4, L2).
- A clock step can hide a stuck key from the watchdog (05 #4). A clip's "seconds" are its beats at the current tempo (03 #9). The effects grid ignores the cue tempo it is handed, against two docstrings (03 #10). The performance-recording capture path joins the two clocks each tick.
- **Central fix:** 05 L2 (inputs stamped on the show clock's base) with 02 M6 (pads stamp their time on the FX thread), decided before performance-recording R1 (decision 21). 03 MR5 settles clip time together with PR-T's offset.

**T7 · Hot-path garbage the scorecard doesn't count.**
- The scorecard counts the chains, the encoder and the tick, not each projector's own path. That path allocates 2.75 MB a frame with one blocked area (04 #14, escape analysis off). An identity calibration chain allocates 440 KB a frame with escape analysis on (03 #3).
- Hue Shift's tuples are the one per-point cut that survives escape analysis: −216 KB per four-effect chain (03 #11). The constant-resolver cut shows only on the scorecard (03 #12).
- An unbound OSC fader commits app state on every message: 1,000 messages, 1,000 commits (05 #14). INFO logging is 44 % of a grid press's bytes (02 #13).
- **Central fix:** add the metrics first (0.5 below), then cut with counts before and after. Where the claim is about the app, also quote an escape-analysis-on probe.

**T8 · Checks that don't run where people think.**
- The docs test never runs on docs-only pushes (06 #7). The macOS nightly has never fired, so macOS runs 144 of the 494 UI tests (06 #4).
- Twelve timing tests, Stop's time bound among them, and every 200-seed sweep run only by hand (06 #3). Two windowed tests pass as no-ops (06 #9). Five flaky tags hide a platform bug (06 #8).
- The output-runtime walk never sends a lit frame (04 #11). No walk covers the trigger layer (05 #8). Nothing gates new colour literals (01 #9).
- **Central fix:** Phase 0.

**T9 · What's saved, and how.**
- The show zip isn't synced before it replaces the old one; the rig file already is (02 #5).
- The MIDI and OSC setup isn't saved, and OSC bindings learned under Load Defaults stop matching after a restart (05 #7).
- Four saved `[:config]` keys are unread (02 #15). Two of them, `:midi` and `:osc`, are where 05 M4 proposes to keep the input setup.
- **Central fix:** 02 M1 (sync and reasons) now. 05 M4 decides where the input setup lives (decision 19), and until then 02 M8 leaves `[:config :midi]` and `[:config :osc]` alone.

**T10 · Dead code and stale docs.**
- About 400 lines of test-only Hello code with its integration tests (04 #16, 06 #14). The trigger engine's remnant and its write-only runtime (05 #16, 02 #15). `experiments/`, which the reflection check loads and the jar ships (06 #15). Orphaned prompts and the PR review workflow (06 #15). About 75 unused CSS classes (01 #10). Stale docstrings (02 #16, 03 #15, 04 #17).
- **Central fix:** one cleanup series per area, after Phase 0's contract tests exist, so a deletion that breaks routing fails a test.

## 3. Ranked priorities

Every item can be built and proved headless. "Before PR-x" means a performance-recording phase (§ 5).

### Phase 0 · A safety net you can trust (tests, CI, the jar)

| # | Item | Areas · findings | Tier · size | Needs |
|---|---|---|---|---|
| 0.1 | CI results you can trust: master runs never cancelled; an FX-thread error fails its own test; the main window fits the headless screen; the macOS UI suite on every push, or a nightly that fires | 06 Q2 · 06 #4, #5, #6 | 0 · S | decision 25 |
| 0.2 | Start the shipped jar in CI; exclude `slf4j-timbre`, so the jar logs through logback | 06 Q1 · 06 #1, #2 | 0 · S | – |
| 0.3 | Contract tests: every event type routes to a domain and is a branch of it; every effect key is registered; the trigger action table is pinned | 02 Q2, Q3, 06 Q5 · 02 #2, #7, 05 #11, 06 #10 | 0 · S | fails today on `:preset/apply` (decision 17) |
| 0.4 | The output-runtime walk streams light, and checks that the frame after a failed send is dark | 04 QW3 · 04 #11 | 0 · S–M | – |
| 0.5 | The scorecard counts each projector's path, the calibration chain and a press (baselines only) | 04 MR5 step 1, 03 MR2 step 1, 02 Q5 · 04 #14, 03 #3, 02 #13 | 0 · S | – |
| 0.6 | The docs test on docs-only pushes; `plans_check --strict`; the 8 off-format plan headers fixed | 06 Q3 · 06 #7 | 0 · S | decision 26 |
| 0.7 | A colour-literal gate: per-file counts that may only go down | 01 MR1 step 1 · 01 #9 | 1 · S | – |
| 0.8 | A seed override and the shrinker for the safety zone's random checks (default seed and count unchanged) | 03 QW8 (part) · 03 #18 | 0 · S | – |
| 0.9 | CI dispatched on the branch before each merge; nightly 200-seed sweeps; the timing tests as a report that never gates | 06 M3, M2 · 06 #3, #5 | 0–1 · S–M | decisions 27, 28 |
| 0.10 | A documented one-shot headless probe for agents (`laser-show.probe`, a `:probe` alias, shared isolation) | 06 M1 · 06 #12, #13 | 1 · S–M | – |

### Phase 1 · Quick correctness wins

**1a · Light nobody asked for** (safety, and the operator's controls)

| # | Item | Areas · findings | Tier · size | Needs |
|---|---|---|---|---|
| 1.1 | Holds that end (a press repeats only while its hold is live; a bang is a tap; the watchdog on the show clock), with a seeded walk of the trigger layer | 05 QW1 + M2 · 05 #2 (High), #4, #8 | 1 · S + M | – |
| 1.2 | Dialogs that only their handlers fill, so no generic event writes a safety question | 02 Q1 · 02 #1, #10 | 1 · S | – (tightening) |
| 1.3 | Over-long frames are cut with a dark hold before the driver, and `:max-points-per-frame` is honoured | 04 MR1 · 04 #1 | 2 · M | decision 4 |
| 1.4 | The scan rate stays in the driver's range in the engine and the routing | 04 QW2 · 04 #3 | 1 · S | – (tightening) |
| 1.5 | The Master runs last; grid cells chain in reading order | 03 QW1 = 04 MR3 · 03 #1 (High), 04 #4 | 1 · S | decision 1; a contact sheet; before PR-P |
| 1.6 | A double-click on a filled cell edits it without playing or toggling it | 01 QW1 · 01 #1 (High) | 0 · S | decisions 2, 3 |
| 1.7 | OSC values as levels: an unmapped fader presses once per rise from 0, and a press learn skips faders | 05 M1 · 05 #1 (High), #9 | 1 · M | decision 11 |
| 1.8 | SHOW LOCK: calibration mode, a laser added while streaming, a cell's bindings | 02 M4, M5, 05 QW2 · 02 #3, #4, 05 #10 | 2 · S each | decisions 5, 6, 7 |
| 1.9 | The test pattern's ceiling holds at the laser | 04 MR2 · 04 #2 | 2 · S | decision 8 |
| 1.10 | BLACKOUT and keys bound to cells | 05 L1 Q1 · 05 #3 | 2 · S–M | decision 9; before PR-R |
| 1.11 | Enter never answers a safety question, and questions behave the same on every OS | 01's dialog · 05 #13, 06 #8 | 2 · S | decision 10 |

**1b · Losing or corrupting work**

| # | Item | Areas · findings | Tier · size | Needs |
|---|---|---|---|---|
| 1.12 | The show zip is synced before it replaces the old one, and Open and Save say why they failed | 02 M1 · 02 #5, #9 | 2 · S–M | decision 12 |
| 1.13 | The timeline inspector's numbers go through `commit-field`, and the timeline model's ops refuse non-finite numbers | 01 QW3 · 01 #3 | 1 · S | – ; before PR-Q1, PR-T1, PR-T2 |
| 1.14 | List drags carry the app's private format and refuse text from other apps | 01 QW2 · 01 #2, #11 | 0 · S | – |

**1c · One bad value, and failures nobody sees**

| # | Item | Areas · findings | Tier · size | Needs |
|---|---|---|---|---|
| 1.15 | Each projector starts on its own; a bad bit depth is a message, not an assertion | 04 QW1 · 04 #6, #15 | 1 · S | – |
| 1.16 | A malformed cue can't stop the show clock, and it is reported by its key | 03 QW2 · 03 #4, #16 | 1 · S | – ; before PR-R1 (same `step`) |
| 1.17 | Errors a performer can see: a notice when a handler or an effect fails | 02 M3 · 02 #8 | 1 · S–M | – |
| 1.18 | rekordbox: an odd number reads as nil, pinned by a cut-and-odd-value property test | 05 QW3 · 05 #12 | 2 (the pin exists) · S | decision 12 |

**1d · Wrong, but recoverable**

| # | Item | Areas · findings | Tier · size | Needs |
|---|---|---|---|---|
| 1.19 | Identity calibration is the identity: curves interpolate instead of flooring to 8 bits | 03 QW3 · 03 #2 | 1 · S | – ; a contact sheet |
| 1.20 | The MIDI CC modulator follows the channel the editor shows | 03 QW4 · 03 #5 | 1 · S | – (old files still work) |
| 1.21 | Retrigger restarts only its own cue | 03 QW5 · 03 #6 | 0 · S | decision 13 |
| 1.22 | CDJ follow: G1 retries after an error; G2 says what a deck without positions does | `plans/2026-12-02-cdj-follow-gaps.md@5257d6b5`, sharpened in 05 § 2.2 | 1 · S | decisions 14, 15 |
| 1.23 | Spatial keyframes keep an effect's choice parameters | 03 QW6 · 03 #7 | 0 · S | – |
| 1.24 | The rig strip shows its rows while no laser is selected | 01 QW4 · 01 #6 | 0 · S | – |

### Phase 2 · Structural fixes

| # | Item | Areas · findings | Tier · size | Needs |
|---|---|---|---|---|
| 2.1 | IDN acknowledgements: a DAC that stops answering, or is full, says so on its card | 04 LE1 · 04 #7 | 2 · L | the tier-2 question (★ DACs that never answer still work); after 2.2; H1 step 1 afterwards |
| 2.2 | IDN discovery inside the scan's deadline, on every interface, each unit once | 04 MR4 · 04 #8 | 1 · S–M | – |
| 2.3 | What an input can do, as a contract: the action table, legacy actions, OSC senders | 05 L1 · 05 #5, #11 | 2 · M–L | decisions 17, 18 |
| 2.4 | The MIDI and OSC setup survives a restart, and OSC bindings survive the mappings | 05 M4 · 05 #7 | 2 · M | decision 19 |
| 2.5 | Hold guards: a MIDI unplug watch; filter and mapping changes retire holds; a hold limit for While-held cells | 05 M3 · 05 #6 | 1 · M | decision 20; after 1.1 |
| 2.6 | One clock for inputs and vibe mode; pads stamp their input time | 05 L2, 02 M6 · 05 #4, 02 #12 | 1 · M | decision 21; before PR-R1 |
| 2.7 | The pipeline's order: follow-ups run after their event's own effects; one scheduler for `:dispatch-later` | 02 M2, M7 · 02 #6, #14 | 1 · S–M | – |
| 2.8 | Honest lasers on Perform (each laser's thumbnail in rig order), then the pad faces | 01 MR2, MR3 · 01 #4, #5 | 1 · M each | decision 30 |
| 2.9 | The time clips and the effects grid run on; once-mode from a cell's switch-on | 03 MR5, MR6 · 03 #9, #10, #14 | 1 · M | decisions 22, 23; with PR-T |
| 2.10 | Windowed tests under Xvfb: H2's grid drag and the timeline's real drag | 06 M4 · 06 #9 | 1 · M | a spike first |
| 2.11 | A release that has been run: smoke each jar, launch the `.deb`, the macOS plist, the manifest | 06 L1 · 06 #1, #16 | 1 · M–L | after 0.2 |
| 2.12 | The event gate: origin tags, reserved keys, `:dev/*` only in dev and tests | 02 L1 · 02 #2 | 2 · L | when the plugins plan is unparked |

### Phase 3 · Performance and polish

| # | Item | Areas · findings | Tier · size | Needs |
|---|---|---|---|---|
| 3.1 | Unbound inputs cost nothing (1,000 commits become 0, counted) | 05 QW4 · 05 #14 | 1 · S | – |
| 3.2 | A quiet live path: no INFO line per press, logback at INFO | 02 Q5 · 02 #13 | 0 · S | after 0.2 |
| 3.3 | The calibration chain: an identity builds nothing, LUTs are cached, Corner Pin resolves once a frame | 03 MR2 · 03 #3 | 1 · M | 0.5; with 1.19 |
| 3.4 | A leaner safety stage on each projector's path, behind a golden pin | 04 MR5 step 2 · 04 #14 | 2 · M | 0.5; after 1.3 |
| 3.5 | Colour maths without tuples; resolvers without varargs | 03 MR1, MR4 · 03 #11, #12 | 0 · M | – |
| 3.6 | A preset frame cache per item, never shared between items | 03 MR3 · 03 #13 | 1 · M | – |
| 3.7 | The encoder's garbage, and one rounding for IDN and the point encoder | `plans/2026-12-02-encode-garbage.md@e842569c`, 04 LE2 · 04 #12, #18 | 1 and 2 · M | decision 29; the brief's citations re-checked first |
| 3.8 | Theme tokens file by file; the unused CSS classes deleted | 01 MR1 steps 2–3 · 01 #9, #10, #12 | 1 · M–L | 0.7; `css/timeline.clj` and `css/canvas.clj` before PR-T2 |
| 3.9 | Profiling that tells the truth; flaky tags that say what they mean; the lint gaps; how to read a red CI run | 04 QW5, 06 Q4, Q6, Q8 · 04 #13, 06 #8, #11, #18 | 0 · S each | – |
| 3.10 | Cleanup per area: dead code, dead state, docstrings; `start!` stops a running app first | 01 QW5, MR4; 02 Q4, Q6, Q7, Q8, M8; 03 QW7, QW8; 04 QW4; 05 QW5, QW6; 06 Q7 | 0–1 · S each | after 0.3; decisions 24, 31 |
| 3.11 | Only on evidence: a per-point kernel (03 LE1); Corner Pin as a homography (03 LE2, tier 2); gamepads by controller (05 L3); OpenIDN and two real Carabiners in CI (06 L2, L3) | | L | each its own case |

## 4. Lanes

Split by the files each lane owns (AGENTS.md § "Parallel Agents"). One owner merges the lanes and runs the full suites once on the merged tree.

**Started on 2026-12-03,** with the items that wait on no decision. Each lane branches from this review's commit on `improvement-review/review`. Its worktree is `~/.local/share/opencode/worktree/2e7f27/improvement-review/<lane>`.

| Lane | Branch | Items | Owns |
|---|---|---|---|
| A · pipeline | `improvement-review/a-pipeline` | 1.2, 1.17, 0.3 | `events/handlers/ui.clj`, `events/core.clj`, `app.clj`'s error handler; the routing contract test and the walks' effect-key checks |
| B · output | `improvement-review/b-output` | 1.15, 1.4, 0.4, 0.5 (the `:projector-frame*` metrics) | `backend/output_runtime.clj`, `output/driver.clj`, `create-engine-for-projector` in `backend/multi_engine.clj`, the scan rate in `routing/rig.clj`; the output-runtime walk |
| C · input | `improvement-review/c-input` | 1.1 (05 QW1 + M2), 02 Q2 (the trigger table's pin) | `events/handlers/triggers.clj`, `input/osc.clj`, `vibes/watchdog.clj`; `test/laser_show/input/fixtures.clj`; the trigger walk |
| D · render and time | `improvement-review/d-render` | 1.16, 1.19, 1.20, 1.23, 0.8, and the `:calibration` metric | `animation/show_time.clj`, `animation/cue_timing.clj`, `timeline/playback.clj`, `animation/effects/calibration.clj`, `animation/effects/curves.clj`, `animation/modulator_evaluators.clj`, `animation/effects.clj`; `test/laser_show/animation/safety_test.clj` |
| E · views | `improvement-review/e-views` | 1.13, 1.14, 1.24, 0.7 | `views/components/visual_editors/timeline/inspector.clj`, `timeline/model.clj`, `views/components/list_dnd.clj`, `views/tabs/projectors.clj`; the colour-literal gate |
| F · CI and tooling | `improvement-review/f-ci` | 0.1 (not decision 25's part), 0.2, 0.6 (the docs job and `CONTRIBUTING.md`), 0.10 | `.github/workflows/`, `deps.edn`, `test/laser_show/ui_test/fixtures.clj`, `test/laser_show/test_runner.clj`, the jar smoke, the probe, `.agents/skills/` |

Where they meet:
- `test/laser_show/perf/scorecard_test.clj` and `scorecard.edn`: B adds the `:projector-frame*` metrics and D adds `:calibration`. The integrator keeps both.
- The routing contract test (A) reads every event type in `src/`, so it also checks D's new report event.
- The trigger table's pin (C) and the routing contract test (A) both meet `:preset/apply`. Each lists it as a known exception citing decision 17.
- `animation/show_time.clj`: D changes `advance`; C only reads `pulse-view`.
- `test/laser_show/ui_test/fixtures.clj` (F) mounts every UI test's window, E's new tests too.

Later, once their decisions are answered:
- `backend/multi_engine.clj`: 1.4 (`create-engine-for-projector`, now) and 1.9 (`test-pattern-frame`, later) both belong to lane B, one after the other.
- `idn/frame_rules.clj`: 1.3, then 04 QW4. Each commit carries `Safety-reviewed:`.
- `services/frame_service.clj`: 1.5 in lane D, before 04 QW5 and performance-recording.

## 5. Dependencies

**Performance recording** (`plans/2026-12-02-performance-recording/`, merged into master at `09c9d609`, Ready since its owner's answers on 2026-12-03):
- **Before its Q1 and T1,** which add ops to `timeline/model.clj`'s `apply-op*`: 1.13's model half. Lane E built it, and its review fix makes it refuse a non-finite number under any top-level key, so Q1's `:quantize :grid` and T1's `:split-clips :at` and `:comp :end` are covered without joining `timing-keys`. Nested timing (`:add-take`'s `:take`, `:quantize`'s `:pass :span`) needs a check of its own.
- **Before its T2,** which adds start and length fields and take-lane colours to the inspector: 1.13's view half (built). Its PRESS and BLACKOUT start fields should send an absolute start, as the clip Start field now does (lane E's review fix: `:move-clips` takes an absolute `:start`, which wins over `:delta`), not a relative `:delta`. Also before T2: 3.8's `css/timeline.clj` and `css/canvas.clj` tokens, and the colour-literal gate (0.7, built) counts any colour T2 adds.
- **Before its R1:**
  - 2.6, one clock (otherwise R1 builds its wall-to-clock join and it is simplified later);
  - 1.10, so BLACKOUT is settled before R1's tests pin it;
  - 1.16 (built), which touches the same `show-time/step`. R1's `{:length nil}` (its `02-record.md:198`) now belongs in `advance-run`, inside the per-run `try`. Its "doesn't loop" test must use 1.16's rule that a loop with a nil start is off (`animation/cue_timing.clj:190-192`).
  - A `/record` with no arguments is already a tap since 1.1 (built), not 1.7.
- **Before its P1 and P2:** 1.5, the Master last (its § 8 F-1). P1's per-show replay inside `step` should get the same per-key isolation that 1.16 gave runs.
- **With its Q1:** 02 Q4, one rule for which undo label wins (its § 8 F-2). Q1 also deletes `[:timing :quantization]` and `[:playback :cue-queue]` (02 M8).
- **With or after its PR-T:** 2.9's clip time, in the same `timeline/playback.clj`, whose clip-timing code is now at `:45-64` (it was `:41-60`).
- 04 QW5 edits `record-render!` (`services/show_clock.clj:102-109`), which R1 and P1 change around. Whichever merges second resolves it.

**Zones revisions** (`plans/2026-12-03-zones-revisions.md@5ad5a88d`, ZV0–ZV4 merged into master at `22a56806`): they changed `routing/compose.clj`, `routing/targets.clj`, `routing/rig.clj`, `routing/zone_maps.clj`, `vibes/library.clj` and the zone views. Item 1.4 also touches `routing/rig.clj`; the integration branch merged master after them (`38407ccd`) with no conflict, and § 10's checks ran again on that merge.

**Other plans:**
- CDJ follow gaps: item 1.22; 05 § 2.2 sharpens both gaps.
- The encoder brief: item 3.7. Two of its citations drifted (04 #18).
- Plugins (parked): 2.12 is its prerequisite. 05 QW5 deletes the `:triggers` root that `plans/2026-11-24-plugins/01-plugin-api.md@5257d6b5:253` lists.
- Manual checks: § 7.

**Inside this review:**
- 0.2 before 3.2: logback must run in the jar first.
- 0.3 before 3.10: deletions land behind the contract tests.
- 0.5 before 3.3 and 3.4: the baselines first.
- 1.1 before 2.5; 2.2 before 2.1; 1.3 before 3.4; 0.7 before 3.8.

## 6. Decisions for you

"All ★" is a complete answer, or name the exceptions. Each row says which item waits on it. The safety-stage rows (4, 8, and 1 or 9 if you choose a laser-level option) need your explicit yes under AGENTS.md § "Safety Stage: Ask First".

| # | Question | ★ Recommended | Other options | Needed by | From |
|---|---|---|---|---|---|
| 1 | The effects grid's order | Every cell in reading order, Master-only cells last | Move only the Master; or a Master that caps what reaches the laser (tier 2, on the safety list) | 1.5 | 03 QW1, 04 MR3 |
| 2 | How a filled cell is edited | A click plays or toggles at once; edit from the right-click menu or with ⌥-click; a double-click adds nothing | The second click undoes the first, then opens the editor; delay every click | 1.6 | 01 D-1 |
| 3 | Can a click switch the Master off? | No: its click does nothing; its editor's On box turns it off | As today | 1.6 | 01 D-2 |
| 4 | Frame cut: must add-ons and bridges made before it still work? | Yes: the cut only removes points over a limit and adds dark ones; `api/cut-frame` is new and optional | – | 1.3 | 04 MR1 |
| 5 | Calibration mode under SHOW LOCK | Refused while locked; switching it off always works | Ask first while a cue plays; as today | 1.8 | 02 M4 |
| 6 | A laser added by hand while streaming | It starts switched off, with a notice | Z1's question; as today | 1.8 | 02 M5 |
| 7 | A cell's bindings under SHOW LOCK | Clear, remove and behaviour changes are refused; learning stays open | As today | 1.8 | 05 QW2 |
| 8 | What the test pattern's 50 % ceiling means | What reaches the laser, after calibration | The pattern's own brightness, as today | 1.9 | 04 MR2 |
| 9 | BLACKOUT and keys bound to cells | Such a key does nothing during BLACKOUT; grid clicks still work (`README.md:203`) | All output dark during BLACKOUT (a safety-stage file); keep today's and fix the README | 1.10 | 05 L1 Q1 |
| 10 | Enter on a question | Enter never answers a safety question; other questions behave the same on every OS | As today: Allow on macOS, Cancel on Windows and Linux | 1.11 | 05 #13, 06 #8 |
| 11 | An OSC address whose values fall strictly between 0 and 1 | Always a fader, never a button | – | 1.7 | 05 M1 |
| 12 | Show zip sync, rekordbox readers: must files made before still work? | Yes: nothing written or read changes | – | 1.12, 1.18 | 02 M1, 05 QW3 |
| 13 | Retrigger | Restarts the cue its editor belongs to; in a grid cell it says "Restart all" | Keep the transport restart, and label it | 1.21 | 03 QW5 |
| 14 | CDJ retry delay | 5 s, doubling to 30 s, reset when online; the error stays shown across retries | – | 1.22 | 05 § 2.2 |
| 15 | A CDJ deck without exact positions | With beats, it keeps following (as the README promises); with neither, it stays dark and its row says why | Stop following beats-only decks | 1.22 | 05 § 2.2 |
| 16 | Dimmers and calibration that throw | No recommendation. Today a failing effect is skipped (zones Q-Z0-3) and the safety stage still clips | Intensity, Blackout, RGB Curves and a failing calibration chain go dark | 04 #5 | 04 |
| 17 | Legacy trigger actions | `{:type :blackout}` becomes the vibe BLACKOUT role when an old show opens; `:apply-preset` is dropped with a notice | Leave them, documented | 0.3, 2.3 | 05 L1 Q3, 02 Q3 |
| 18 | Who may send OSC | An allowlist of sender hosts on the OSC card, empty meaning any | Bind to one interface | 2.3 | 05 L1 Q2 |
| 19 | Where the MIDI and OSC setup is saved | The show's `[:config :midi]` and `[:config :osc]`, saved and unread today; old shows and bindings still work | A machine file beside the rig file | 2.4 | 05 M4 |
| 20 | A hold limit for While-held cells | 60 s, the vibes' `max-hold-secs` | None | 2.5 | 05 M3 |
| 21 | One clock for inputs | Yes, the show clock's base, before PR-R1 | R1 as written, simplified later | 2.6 | 05 L2 |
| 22 | A clip's seconds | Real milliseconds since the clip started | Its beats at the current tempo (today) | 2.9 | 03 MR5 |
| 23 | The effects grid's clock | The global clock, as now, with the docstrings fixed | A show's own locked tempo | 2.9 | 03 MR5 |
| 24 | Intensity above 1 | Keeps the hue | Stops at 1.0; as today (each channel clamps, so the hue shifts) | 3.10 | 03 QW7 |
| 25 | macOS UI tests on a push | The whole suite again (about 10 min a shard) | The 144 os-specific tests, with a nightly that fires | 0.1 | 06 Q2 |
| 26 | Plan status words | Manual checks Hardware-only; live-performance UX and zones-needs `00` Design only; zones-needs `06` Future; the 2026-11-07 review Review; zones `00` and `01` Done once its `10-questions.md` Q1 has a home, then the folder goes (rule 11) | Your words | 0.6 | 06 Q3 |
| 27 | CI on the branch before each merge | Yes | Local full runs only, as today | 0.9 | 06 M3 |
| 28 | Timing tests in CI | Yes, as a report that never gates | As today | 0.9 | 06 M2 |
| 29 | One rounding for IDN | Round half away from zero, as the point encoder does; IDN's bytes move by at most one step | Keep truncating | 3.7 | 04 LE2 |
| 30 | Perform's direction | Design A's step 1, its view-only half first (the laser strip, then the pad faces) | Another design in `plans/2026-11-21-live-performance-ux/@5257d6b5` | 2.8 | 01 MR2, MR3 |
| 31 | Orphaned tooling | Delete `prompts/`, `.github/workflows/ai-code-review.yml` and `linux-install.sh` | Keep them | 3.10 | 06 Q7 |
| 32 | A stored scan rate below its driver's minimum (lane B, item 1.4; scan-rate bounds are on the ask-first list) | **Answered 2026-12-03: No, keep low rates.** Built in `abd35ace`: a driver's range only lowers a stored rate above its finite `:max`; one below its `:min` runs as stored, inside the core's 1,000–100,000. An edit still clamps into the driver's whole range, as on master | — | 1.4 (built) | 04 #3, lane B's review |

Until item 1.7 (decision 11) lands, BLACKOUT keeps its old repeat rule (lane C), which has these costs, written into the README too:
- a lost release swallows the next BLACKOUT press;
- a sender that never sends a release (Companion's `/x 1`) gets one BLACKOUT press per session;
- a `/blackout` without arguments, now a tap, toggles on every message.

Answered elsewhere on 2026-12-03: performance-recording's § 7 (branch `performance-recording/plan` at `87fa1494`, now Ready), and the zones round-4 questions with Q1 (branch `zones-revisions/zv0`, `plans/2026-12-03-zones-revisions.md@5ad5a88d`).

## 7. Needs hardware or a desktop

None of these is in `plans/2026-11-25-manual-checks.md` yet. Each is proved headless first; the check only confirms.
- **A desktop sitting** (with H2, H5, H10 and H11):
  - a real drag of text from another app onto a list (01, after 1.14);
  - a foot pedal or clicker that types Enter, pressed while a safety question is open (05, after 1.11);
  - the timeline's real drag from the browser (06);
  - installing and starting each installer, and `java -jar` with only the jar (06, after 2.11);
  - one windowed start without `-Djavafx.enablePreview=true` (06).
- **With H1 (DAC and projector):**
  - a frame of over 7,000 points that wraps across a blocked area, at 25 and 40 kpps (04, after 1.3);
  - a slow fade to black on a 16-bit DAC (03, after 1.19);
  - several services of one DAC: one session each, or occupied? (04, proposed H1 step 5);
  - NOP or VOID padding (04);
  - the laser strip against the lasers (01, after 2.8);
  - with four projectors, does today's garbage show as fps dips? (03);
  - a keystoned Corner Pin's bowing (03 LE2).
- **Devices:**
  - a MIDI controller pulled out mid-press, on macOS and Windows (05, for 2.5);
  - real OSC senders captured as fixtures: TouchOSC, Companion, QLab, Lemur (05, for 1.7);
  - OSC over a venue's Wi-Fi: lost releases, and a reverse-DNS stall (05 #15);
  - gamepads replugged (05 L3);
  - Perform at two metres in the dark (01).
- **Could move into CI:** H2's drag under Xvfb (06 M4), part of H1 with OpenIDN as an outside receiver (06 L2), and part of H8 with two real Carabiners (06 L3).

## 8. Since the last review (2026-11-07)

- **Fixed:**
  - The overview's rows 1–15 are done. Row 15's last part, the chain dialogs, now subscribes per cell (01 F12).
  - Its two open decisions are settled: the `triggers/` engine was deleted in `9177b1e3` (four helpers kept, a remnant left for 05 QW5), and the sequel fragment's chunk header went in `b1e9aa6a`.
  - Row 16, RGB headroom, is answered: keep the clamp, so a last Master stays a true cap (03 #8).
  - Row 17 is the allocation scorecard (`02109ff4`), less each projector's path (0.5).
  - Row 18 is mostly done; what's left is where tests run (Phase 0).
- **Still open:**
  - row 19, CSS cleanup (01 #9, #10);
  - row 20, packaging, written but never run (06 #1);
  - row 21, dead code (04 #16, 05 #16, 06 #15);
  - per area: 03's nine open findings (LUTs and keyframes rebuilt every frame, per-point boxing, preset frames; 03 #3, #11–#13); 04's `write-point!` boxing (the encoder brief) and one session per multi-service DAC (hardware); 05's OSC value guesses (05 #9), router hygiene, event model gaps, MIDI channel numbering (03 #5) and nothing saved (05 #7); 02's `:time` in dialogs (02 #10) and undeclared state (02 #15); 06's code reload, test hygiene and the event audit (06 #10, #15, #17).
- **New:** 105 findings (§ 1). The five Highs are in Start here.

## 9. Plan hygiene

- `plans/2026-11-07-improvement-review/@e842569c`: its overview and its 02, 03, 05 and 06 files have no Status line. Its row 21 and its open decision on `triggers/` have been stale since `9177b1e3`. This review reconciles every one of its findings, so once you accept this review, rule 11 says delete that folder.
- 8 plan docs fail `plans_check`'s status words (06 #7, decision 26).
- `plans/2026-11-19-zones/@e842569c` is built, and its owed checks are H1 step 3. It can go once its `10-questions.md` Q1 has a home.
- `plans/2026-11-19-zones-needs/00-README.md@5ad5a88d` still lists `07-plan.md`, which was deleted.
- `plans/2026-12-02-encode-garbage.md@e842569c`: two citations drifted (04 #18). `plans/2026-12-02-cdj-follow-gaps.md@5257d6b5` is current (05 § 2.2).
- The branch `ci-macos-timing`: two commits are superseded and four are worth landing (06's table; item 3.9).
- This review and its lanes merged into master through `improvement-review/integration`. The lane branches and worktrees go once CI is green on master.
- `src/laser_show/timeline/model.clj`'s docstring pins `plans/2026-12-02-performance-recording@a29a4ec5`, a commit that reached master with the performance-recording plans (`09c9d609`), so the link resolves.

## 10. As built (2026-12-03)

The items that waited on no decision were built in six lanes, A to F (§ 4). Each lane was read once by a reviewer and fixed, then its fixes were read again and fixed. Every branch merged into `improvement-review/integration`, which went into master with `--no-ff`. Each lane's brief has its commits, its tests and its departures from this review; the briefs were deleted once done and read at `e842569c`: `plans/2026-12-03-improvement-review/lane-a-pipeline.md@e842569c`, and `lane-b-output.md`, `lane-c-input.md`, `lane-d-render.md`, `lane-e-views.md` and `lane-f-ci.md` beside it.

**Built:**
- **Phase 0:**
  - 0.1, without decision 25's choice of the macOS tests on a push;
  - 0.2, 0.3, 0.4, 0.5 and 0.7;
  - 0.6: the docs job and `CONTRIBUTING.md` only, since `--strict` and the headers wait for decision 26;
  - 0.8 and 0.10.
- **Phase 1:** 1.1, 1.2, 1.4 with decision 32, 1.13, 1.14, 1.15, 1.16, 1.17, 1.19, 1.20, 1.23 and 1.24, plus 02 Q2, the trigger table's pin.
- **Strict events in tests** (lane A), the integrator's answer to a finding three reviews shared. Since 1.17, a handler's or effect's throw becomes a notice. The test runner sets `laser-show.strict-events`, so a test that runs an event itself gets the throw again, as on master. With an app mounted, the agent's error handler logs it. `-X` aliases skip the runner's `-main`, so they run without it (lane A's brief).
- **Verified on the final tree,** `38407ccd`: master at `09c9d609`, with the zones revisions and the performance-recording plans, merged into the integration branch.

| Check | Result |
|---|---|
| kondo `src test` | 0 errors, 0 warnings |
| Reflection check | passes; 52 warnings outside the output path, down from 94 |
| Unit (`:test`) | 2,638 tests, 0 failures |
| Integration (`:test-integration`) | 17 tests, 0 failures |
| UI (`:test-ui-headless`) | 510 tests, 0 failures |
| 200-seed sweeps | the output walk, trigger, vibe, history and transport: 0 failures. The effect registry and safety sweeps passed on `92ef8371`, just before master's merge, which changed neither `animation/` nor the safety stage |

**Found on the way, already on master and still open:**
- `clj -M:mac-arm:test-timing` fails three tests at `426648c2` too, the same way. No CI job runs them (06 #3), and item 0.9 would surface them:
  - `output-lifecycle-test`'s `^:timing` tests send the IDN config 272–279 ms apart, which the fake DAC's `:config` rule flags. They do it on every run, so it isn't load.
  - `sleep-comparison-test` (`^:performance`) throws `IllegalFormatConversionException`: `quot` of a ratio gives a BigInt, which `format "%d"` refuses. It asserts nothing anyway (06 #17).
  - `precise-timing-loop-test` measures 4–5 ms jitter in `precise-sleep-until`, which nothing in `src/` calls (02 #16, 02 Q6).
- A global BPM saved as text in a show still stops the show clock. It isn't a cue's number, so 1.16 doesn't cover it (lane D). This is for 02's load-time checks.
- A text timecode start or CDJ anchor can't be fixed in the app: the nudge reads them as numbers (lane D's brief). Also for 02's load-time checks.
- Time-driven keyframes keep the two gaps that 1.23's review fixed for spatial ones: text in the first keyframe skips the effect, and a key missing from a later keyframe keeps the earlier value (lane D).

**Left by the lanes,** each documented in its brief:
- `[:effect id]` and `[:effect-params id]` reports don't clear when their effect leaves a chain. A frozen show, or a projector's own Corner Pin with a NaN, says nothing on screen (lane D).
- A broken follower reads as recovered while its source isn't running (lane D).
- An OSC fader learned as a button presses again once a hold ends without its release. Item 1.7 fixes it (lane C).
- `still-holds?` asks about a key's own source, not its press. So two keys on one role or cell can still end each other's holds after a lost release, and a key that loses its binding keeps its activation (lane C).
- A pad released while an input holds the role, followed by the input's hold ending without a release, leaves the pad's pulse held until the role's next press or release, or the watchdog (lane C).
- A `:driver-config` that isn't a map is read as none wherever it's used, but the rig file's loader still accepts it (lane B; `state/rig_file.clj` is tier 2).
- The colour-literal gate's counting gaps, until item 3.8 (lane E's brief § 5).
- The docs job runs without `:dev`, so it doesn't check `docs/PROFILING.md`'s profiler calls on a docs-only push. There is no Windows recipe for a REPL that keeps running (lane F).
- The scorecard's four new baselines were counted on macOS arm64 only, so CI's first Linux run confirms them (lanes B and D).

**Add to the desktop checks** (`plans/2026-11-25-manual-checks.md`, with H2):
- a real in-app list reorder on macOS, Windows and Linux. Since 1.14, a list's drag-over reads the drag's payload, and synthetic events can't show what a real platform hands over mid-drag (lane E);
- the probe's PowerShell commands, on Windows (lane F).

**The first CI run on master after the merge checks:**
- the jar step (`dev/jar_smoke.clj` through its `-main`);
- the `docs` job, on this code push and on the next docs-only one;
- that master runs aren't cancelled;
- the probe tests in the dev-mode step;
- the scorecard on Linux.
