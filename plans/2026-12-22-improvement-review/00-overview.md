# Improvement review 2026-12-22: overview

**Status:** In progress (2026-12-23)   **Last verified against:** `853fac6b`
**Depends on:** none   **Supersedes:** none   **Related findings:** `plans/2026-12-03-improvement-review/00-overview.md` (every finding reconciled in § 5 of the area files)

Six read-only reviews ran in parallel, one per area. Four fresh reviewers then tried to refute the High findings. Findings are cited as `NN #n` and proposals by their area's label (`04 M1`). Nothing was tested on hardware, and no speed was measured on a quiet machine.

## Start here

- **The app is in good shape.** The safety stage has no new hole, both formal models still match the code, the IDN path is sound, and nothing from 2026-12-03 regressed.
- **Two High findings hold,** both about the Master dimmer or the cell it sits in: a double-click on a filled cell does the click first (01 #1), and the Master doesn't dim some effects added after it (03 #1).
- **Four others were real but overstated,** and are now Med: presses waiting on Save (02 #1), a buffered DAC overfilled (04 #1), an OSC fader flashing a cue (05 #1), and the trailer check (06 #1).
- **The owner answered on 2026-12-23:** "You can work on everything with your recommendations. Except for #13". So every D in § 5 is its ★, D10 to D12 (safety) included. D13 is open: 2.1 keeps its place in Phase 2 until it's answered.
- **Wave 1 is done** (2026-12-23): 1.1 to 1.8, 1.10 to 1.16, 0.1, 0.2 and 0.3. What was built and what is left of each: `as-built-<lane>.md`; its reviews: `review-wave1-*.md`.
- **Wave 2 is done** (2026-12-23): 1.9, 1.17 (cues and shows only: ending a held effect can make more light), 0.4, 0.5, 2.3, 2.4, 2.6's shared-output warning and 3.4. `as-built-w2-<lane>.md`, `review-wave2-*.md`.
- **D15 measured** (2026-12-23, M-series Mac, 8 cores, load about 5, no other busy JVM, shipped JVM flags, the check and the write together): the default show 131 to 137 ms, median of 25 after a warm-up, 180 to 210 ms for a session's first save; all 8 examples in one show (145 cues) 459 ms, first 508 ms. ★ Leave Save where it is: SHOW LOCK refuses Save, so a locked show never waits on one.
- **Wave 3, first land** (2026-12-23): D10, an IDN laser is never sent to a broadcast or multicast address (`as-built-w3-hosts.md`, `review-wave3-hosts-*.md`), and two ways a recording lost a FLASH (`as-built-w2-clips.md`, "RECORD_FUZZ_SEED=52").
- **Wave 3, second land:** 2.7 (D11, D12), `as-built-w3-calibration.md` and `review-wave3-cal-*.md`.
- **Wave 4 is done** (2026-12-23): D10 B, D19, D21, D23 and 2.5, and Link's shift keeps a cue's glide. `as-built-w4-<lane>.md`, `review-wave4-*.md`.
- **Wave 5 is done** (2026-12-24): 2.10's effect contract, 3.1, 3.2, 3.3, 3.5 and 3.7. `as-built-w5-<lane>.md`, `review-wave5-*.md`. Dropped with reasons there: 03 M3 as one reader for every shape param.
- **Next is** a bound on a saved Point Count (what is left of 03 M3: a hand-edited 10⁹ can exhaust memory on the clock's thread; re-record the out-of-range fixtures first), D25 as answered, 2.1 as BP1 to BP3 are answered, and 2.8 (watch the DAC while streaming), which needs a plan and hardware.
- **2.1 has its plan:** `plans/2026-12-24-buffered-pacing/` (BP1 is D13; BP2 and BP3 are open).
- **Asked on 2026-12-23, open:** D13. D24, frames over about 200 points to a broadcast address from macOS (★ no; `as-built-w4-hosts.md`). D25, a laser goes dark when a calibration effect has a value it reads as "no correction" (★ yes; `as-built-w4-calibration.md`).
- **The owner, 2026-12-23, second answer:** "Actually I don't mind potentially using broadcast addresses. Everything else we can approve". So **D10 is now B: a broadcast or multicast IDN host is allowed, with a warning**, which takes back what wave 3 landed, and D22 is B: LSPS stays as it is. D15, D19, D20, D21 and D23 are their ★, and so are the 12 changed results in `test_pattern_pin.edn`. D13 wasn't answered: 2.1 keeps its place.
- **D19,** fader 1 has the last word over a cell mixing the Master with other effects and over a show's recorded fader 1 (`review-wave1-r3-frames-views.md` S2). **D20,** a bound key or MIDI button may still switch the Master off. **D21,** SHOW LOCK refuses a learn that takes another cell's control. **D22,** LSPS and broadcast hosts. **D23,** a laser goes dark when one calibration effect fails or its saved calibration has the wrong shape (`review-wave3-cal-fail.md` A and B).
- **Tracked:** `events/core.clj` is past 1,000 lines.

## 1. The six reviews

Severities are after the checks.

| # | Area | File | High | Med | Low | Its High finding |
|---|---|---|---|---|---|---|
| 01 | Views / UI / CSS | [01-views-ui.md](01-views-ui.md) | 1 | 6 | 5 | Confirmed |
| 02 | Events / state | [02-events-state.md](02-events-state.md) | 0 | 7 | 5 | Confirmed, lowered to Med |
| 03 | Animation / effects | [03-animation-effects.md](03-animation-effects.md) | 1 | 3 | 7 | Confirmed, narrower |
| 04 | Output pipeline | [04-output-pipeline.md](04-output-pipeline.md) | 0 | 9 | 6 | Confirmed, lowered to Med |
| 05 | Input / triggers | [05-input-triggers.md](05-input-triggers.md) | 0 | 8 | 8 | Confirmed, lowered to Med |
| 06 | Testing / build / tooling | [06-testing-build-tooling.md](06-testing-build-tooling.md) | 0 | 5 | 8 | Confirmed, lowered to Med |
| | **Total: 79** | | **2** | **38** | **39** | 6 confirmed, 4 of them lowered; 0 refuted |

The checks: [verify-a](verify-a.md) (01, 03), [verify-b](verify-b.md) (02, 05), [verify-c](verify-c.md) (04 and the leaks), [verify-d](verify-d.md) (06 and the formal models). They also lowered 06 #3 and #4 from Med to Low. Only the High findings, those two and the leaks were checked a second time; the other Med and Low findings rest on their own reviewer.

## 2. Cross-cutting themes

**T1 · The Master can be bypassed or switched off by accident** (01, 03). A colour, gain or threshold effect placed after it ignores the fader, and a click or double-click switches it off with no undo. Fix both together: 03 Q1 and 01 M1.

**T2 · "Keep the last N" lists that keep everything** (02, 04, 05). `subvec` then `conj` holds every old entry: `output/lsps.clj:216` (Med, about 200 MB per projector in 8 h), `state/history.clj:379` and `input/midi_clock.clj:28` (Low). One shared "last n" helper that copies when it trims, with a test on the backing size.

**T3 · SHOW LOCK has gaps** (02, 05). Calibration mode (02 #5), a tempo change from the timeline inspector (02 #4) and a cell's bindings (05 #10) all go through. One change to `events/show_lock.clj`, once D5 to D7 are answered.

**T4 · Work a performer can lose** (01, 02, 05). The show zip isn't forced to disk (02 #7), a recovery copy can hold an older take (02 #6), Link, gamepad and keyboard settings reset at each start (02 #3), a rename saves the wrong name (01 #2), and an unplugged MIDI input is forgotten (05 #15).

**T5 · Bad values are caught on the tick, not everywhere else** (01, 03, 04, 05). `open-sweep-test` proves the clock survives them. Drawing an editor (01 #4), releasing a key (05 #11), listing add-ons (04 #4) and reading a stick (05 #12) can still throw. Add a render sweep beside it (01 Q3) and fix the readers.

**T6 · Status and tempo that aren't true** (04, 05). A DAC that's gone reads "Streaming" (04 #11), one hung add-on freezes every status (04 #3), Check address hides an occupied unit (04 #6), and a followed MIDI Clock can show the wrong BPM (05 #2).

**T7 · Checks that exist but nobody runs or reads** (06). The trailer check runs after the land (06 #1), timing tests and sweeps run by hand (06 #5), and `.agents/` code isn't linted (06 #7).

## 3. Ranked priorities

Effort is S, M or L. "Needs" names a decision in § 5.

### Phase 0 · Safety net

| # | Item | Areas | Effort | Needs |
|---|---|---|---|---|
| 0.1 | Trailer check before the land; `ci-failures` reads its result; handle wrapped and merge-message trailers; add the newer safety tests to its list; correct the integrate skill | 06 Q1, Q3, verify-d | S | – |
| 0.2 | A render sweep beside `open-sweep-test`, with the fixes it needs | 01 Q3 | S–M | – |
| 0.3 | Start the jar with the flags it ships with; a weekly release build | 06 Q4, M3 | S–M | – |
| 0.4 | A warning, not a failure, when a formal model's sync commit is behind; move both sync commits | 06 M1 as changed by verify-d | S | after `output-start/q4` lands |
| 0.5 | Nightly sweeps; timing as a report | 06 L1 | M–L | D14 |

### Phase 1 · Quick correctness wins

**1a · Needs no decision**

| # | Item | Areas | Effort | Needs |
|---|---|---|---|---|
| 1.1 | **The Master runs last (High)** | 03 Q1 | S | already answered: see § 5 |
| 1.2 | Save without pretty-printing: about 85 % less CPU per save and recovery copy | 02 Q1 | S | – |
| 1.3 | Force the show zip to disk; follow-up events run last | 02 Q5, Q4 | S | after 1.2 |
| 1.4 | The three `subvec` leaks, one helper | 05 QW2, 04, 02 | S | – |
| 1.5 | Renames show and save the right name; the parameter editor edits only a sole selection | 01 Q1, Q2 | S | – |
| 1.6 | OSC: press only on a rise from 0 | 05 M1 step 1 | S | – |
| 1.7 | MIDI Clock: right BPM after Open | 05 QW1 | S | – |
| 1.8 | Filter and OSC mapping changes release held cues; an MTC locate doesn't play on | 05 QW3, QW4 | S | – |
| 1.9 | Link, gamepad and keyboard settings are saved | 02 Q2 | S–M | – |
| 1.10 | Two equal Text or ILDA items both draw | 03 Q3 | S | – |
| 1.11 | Add-on names and versions, occupied units, long LSPS replies | 04 Q1–Q3 | S | – |
| 1.12 | Dev reload in dependency order | 06 Q2 | S | – |

**1b · Waits for an answer**

| # | Item | Areas | Effort | Needs |
|---|---|---|---|---|
| 1.13 | **A double-click edits without playing; a click can't switch the Master off (High)** | 01 M1 | S–M | D1, D2 |
| 1.14 | SHOW LOCK's three gaps | 02 Q3, M3, 05 QW5 | S | D5, D6, D7 |
| 1.15 | Retrigger restarts only its own cue | 03 Q2 | S | D3; after `one-at-a-time/build` |
| 1.16 | OSC learn skips faders, and integers 0 and 1 read as off and on (these two land together) | 05 M1 steps 2, 3 | S–M | D8 |
| 1.17 | A limit for While-held cues; notice a pulled MIDI input | 05 M2 | M | D9; hardware check |

### Phase 2 · Structural fixes

| # | Item | Areas | Effort | Needs |
|---|---|---|---|---|
| 2.1 | Pace buffered DACs by their queue: stops the overfill and the empty-frame flood | 04 M1 | M | its own tier 2 plan; D13 sets its place; agree files with `output-lifecycle-fixes/plan` |
| 2.2 | A hung add-on can't freeze every status | 04 M2 | M | **dropped** by the owner, 2026-12-23: both current add-ons' `:status` reads only memory |
| 2.3 | IDN discovery inside its deadline | 04 M4 | M | – |
| 2.4 | A clip's seconds are real time | 03 M1 | M | D4; after `one-at-a-time/build` |
| 2.5 | MIDI Clock keeps the beat; LTC stamps count queued audio | 05 M3, M4 | M | after 1.7 |
| 2.6 | Warn when two projectors share an output; broadcast hosts | 04 M3 | S–M | D10 for the refusal |
| 2.7 | Test pattern and failed calibration (safety stage) | 04 L2 | S each, plus the full safety gate | D11, D12 |
| 2.8 | Watch the DAC while streaming | 04 L1 | L | its own plan; after 2.2; hardware |
| 2.9 | Save off the event thread | 02 M1 | M | D15; after 1.2 and 1.3 |
| 2.10 | Smaller effect contract; one shape-param reader | 03 M2, M3 | M | before new effects are added |

### Phase 3 · Performance and polish

| # | Item | Areas | Effort | Needs |
|---|---|---|---|---|
| 3.1 | Combo cells, narrower subs, a stable timeline toolbar | 01 Q4, Q5, M2 | S–M | – |
| 3.2 | The number a spreading wave boxes at each point; warnings on the timeline's tick files | 03 Q4, M4 | S–M | the scorecard |
| 3.3 | rekordbox and vibe-setting readers | 05 QW6, QW7, QW8 | S | – |
| 3.4 | Keyframe selection out of the show; delete the playhead that never draws | 01 L1, Q6 | S to L | D16, D17 |
| 3.5 | Lint `.agents/`; unit tables for timeline spans | 06 M2, M4 | M | – |
| 3.6 | Connect or park the DMX code | 05 L1 | L | D18 |
| 3.7 | Dead code, docstrings and repeated rules | 01 Q6, 02 Q7, M2, 03 Q5, 04 Q4, 06 Q5 | S each | – |

## 4. Dependencies

- **`one-at-a-time/build`** changes `timeline/playback.clj` and the cue start paths: land it before 1.15 and 2.4, and rebase 1.6's walk step on it.
- **`output-lifecycle-fixes`** is built and deleted. It took no part of 2.2 (dropped); `streaming_engine.clj` is free for 2.1.
- **`sender-pool/plan`** measures the same pull loop: at frames over 50 ms, and while dark, its numbers include the two faults 2.1 fixes.
- **`plans/2026-12-14-cljfx-review/`** has 38 of 39 rechecked findings still open. 3.1 is the best part of it.
- 1.1 and 1.13 touch the same control: ship them close together.
- 2.1's first test should model the add-ons too: ILDAWave clears its queue on a dark frame, and FB3 queues a blank behind it. FB3 and FB4 have no flush, so a full queue delays BLACKOUT and E-STOP by up to about 150 ms on FB3 (*Read*, not measured on hardware).

**Lanes for Phase 1a,** split by the files they own:

| Lane | Items |
|---|---|
| A · state | 1.2, 1.3, 1.9, and 1.4's helper with all three sites |
| B · frames | 1.1, 1.10 |
| C · input | 1.6, 1.7, 1.8 |
| D · views | 1.5, 0.2 |
| E · output and tooling | 1.11, 1.12, 0.1, 0.3 |

A and C both edit `events/handlers/input.clj` (1.9 and 1.8), and 1.7 edits `services/show_clock.clj`: A does 1.9 after C merges.

## 5. Questions for the owner

**Answered 2026-12-23: all ★, except D13, which is open.**

Already answered, so not asked: **the Master runs last.** `plans/2026-12-02-performance-recording/00-overview.md:302` records "Yes (2026-12-04)". It doesn't name who answered, so say so if it wasn't you.

**Editing and playing**

- **D1. How do you edit a filled cell?** Today a double-click opens the editor, but its first click has already played or stopped the cue. Blocks 1.13.
  - ★ A: a click plays at once; right-click or ⌥-click edits; a double-click adds nothing. Costs a changed habit.
  - B: keep the double-click, and undo its first click. The light still flashes.
- **D2. Can a click switch the Master dimmer off?** With fader 1 down, that sends the room to full brightness. Blocks 1.13.
  - ★ A: no; only the On box in its editor does. Costs a slower way to turn it off.
  - B: yes, as today.
- **D3. What does Retrigger in the modulator editor restart?** Its label says the modulator's phase; it restarts the whole show. Blocks 1.15.
  - ★ A: only the cue being edited. An effects-grid cell's button says "Restart all".
  - B: everything, with an honest label. Cheapest, but still risky mid-show.
- **D4. When the tempo changes, does a clip that counts in seconds keep its place?** Today an ILDA animation in a timeline show jumps. Blocks 2.4.
  - ★ A: it keeps its place, in real seconds. Costs a medium change to playback.
  - B: it stays tied to the tempo, and the inspector says so.

**SHOW LOCK**

- **D5. Should the lock refuse removing or changing a cell's key bindings?** You said yes to Remove and Clear on 2026-12-12, but that plan was later retired. Blocks 1.14.
  - ★ A: yes, for Remove, Clear and a change of behaviour. Costs unlocking to rebind.
  - B: no, as today.
- **D6. Should the lock refuse turning calibration mode on?** Today that swaps a laser's show for the test pattern, inside its safety zone, with no notice. Blocks 1.14.
  - ★ A: refuse turning it on; always allow turning it off. Costs unlocking to calibrate.
  - B: ask first while a cue plays. Costs a dialog mid-show.
  - C: as today.
- **D7. Should the lock refuse a show's tempo and timecode start in the timeline inspector?** The Shows table already refuses them. You answered "leave it" for automation curves, which this doesn't touch. Blocks 1.14.
  - ★ A: yes, so both places agree. Costs unlocking to change a tempo.
  - B: no, leave the timeline open.

**Controllers**

- **D8. Is an OSC control that sends values between 0 and 1 always a fader?** Learn takes the first message it sees, so a moving fader or audio feed can become a cue's button. Blocks 1.16.
  - ★ A: yes; Learn skips it. Costs pressure-style pads, which could no longer be learned as buttons.
  - B: no, as today.
- **D9. Should a While-held cue switch off by itself after 60 s?** If a cable is pulled mid-press, the release never comes and the cue stays lit. Blocks 1.17.
  - ★ A: yes, the limit the vibe keys use. Costs a cue you really hold for longer.
  - B: no limit.

**Safety: each needs your explicit yes**

- **D10. Should a laser's address be refused when it is a broadcast address?** With one, every IDN unit that accepts it draws this laser's picture, whatever its own zone says. Blocks part of 2.6.
  - ★ A: refuse it. Costs sending one picture to many units that way.
  - B: warn only.
- **D11. Should the test pattern's 50 % limit hold after calibration?** A calibration curve can lift it to 99.9 %. Blocks 2.7.
  - ★ A: yes; this only lowers light. Costs the full safety gate.
  - B: no, and the docs say the limit is before calibration.
- **D12. If a laser's calibration fails, should it go dark?** Today it sends the uncalibrated picture, still inside its zone. Blocks 2.7.
  - ★ A: dark, as an unknown calibration effect already does. Costs that laser until it's fixed.
  - B: keep drawing uncalibrated.

**Priorities**

- **D13. Do you use FB3, FB4, ILDAWave or LSPS with bridge replies as a main output?** Heavy pictures there overfill the DAC and get dark gaps; plain IDN is unaffected. Sets 2.1's place.
  - ★ A: no, or not yet: 2.1 stays in Phase 2.
  - B: yes: 2.1 goes first, ahead of Phase 1.
- **D14. Should the 200-seed sweeps and timing tests run every night?** Today they run only by hand, so rare races wait. Blocks 0.5.
  - ★ A: yes; a bad seed fails the run and timing only reports. Costs some red nights until the known rare seeds are fixed.
  - B: by hand, as today.
- **D15. After the one-line speed-up, should Save also move off the thread that handles presses?** It was deferred before as very low priority. Blocks 2.9.
  - ★ A: measure 1.2 on a quiet machine first, then decide. Costs nothing now.
  - B: do it now. Costs a medium change to how "unsaved" is worked out.
- **D16. Should the selected keyframe be saved in the show file?** It is today, and undo has extra code to hide it. Blocks part of 3.4.
  - ★ A: no. Costs a medium change to undo.
  - B: leave it.
- **D17. The keyframe timeline has a playhead that has never drawn. Delete it or connect it?** Blocks part of 3.4.
  - ★ A: delete it.
  - B: connect it, as a feature with its own plan.
- **D18. The Art-Net and sACN code is written but connected to nothing. Continue or park it?** Blocks 3.6.
  - ★ A: park it until you need a lighting desk to control the app. Costs unused code in the tree.
  - B: continue the protocols plan. A large effort, and a lost-packet fault must be fixed first.

Reply "all ★", or name the ids you'd change.

## 6. Since the last review (2026-12-03)

| Area | Its findings now |
|---|---|
| 01 | 14: 7 fixed or mostly fixed, 5 partly, 2 open |
| 02 | 18: 9 fixed or mostly fixed, 3 partly, 6 open |
| 03 | 18: 12 fixed or mostly fixed, 1 partly, 5 open |
| 04 | 18: 9 fixed or mostly fixed, 2 partly, 4 open, 2 no longer relevant, 1 not rechecked |
| 05 | 19: 9 fixed or mostly fixed, 2 partly, 7 open, 1 no longer relevant |
| 06 | 18: 14 fixed or mostly fixed, 2 partly, 2 open |

None regressed. Of its five High findings, the dead key after a lost release is fixed (While-held cues still stay lit: 05 #5) and the untested jar is partly fixed (06 #6). The double-click is open (01 #1), the Master is partly fixed (03 #1) and the OSC fader is open (05 #1).

**Plans to tidy** (details in the area files): `2026-12-04-tech-debt/01`, `08` and `12`, `2026-12-09-protocols/02` and `03`, `2026-12-11-shrink-followups.md`, `2026-12-04-frame-copying/`, `2026-12-13-real-peers/`, and `2026-12-21-walk-seed59-hello-0x11.md`, which repeats `2026-12-16-walk-races`.
