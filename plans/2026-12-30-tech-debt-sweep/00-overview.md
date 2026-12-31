# Tech debt sweep 2026-12-30: overview

**Status:** In progress (2026-12-30)   **Last verified against:** `120e3daba`
**Depends on:** none   **Supersedes:** none   **Related findings:** `plans/2026-12-22-improvement-review/`, `plans/2026-12-13-tech-debt-review/`, `plans/2026-12-04-tech-debt/`

The owner asked for a tech debt analysis of each part of the codebase: jank, workarounds, inefficient architecture, code to reuse, and concepts built more than once. Ten read-only reviewers took one area each and two looked across the whole app. Five more tried to refute every High finding and the Med ones that lose work, change the light or weaken SHOW LOCK. Findings are cited as `NN #n`.

## Start here

- **The app is in good shape.** All 12 reviews call their area sound or healthy, and none asks for a rewrite. The debt is in the editors and handlers around the core.
- **One High finding stands: Cut removes clips you didn't select** (06 #1). The other seven Highs are real bugs, lowered to Med by the checks.
- **The owner answered on 2026-12-30: all ★** (§ 5). **Phases 0 and 1 are built** ([01-build-phase-0-1.md](01-build-phase-0-1.md)). **Next is** a plan for Phase 2, starting from that file's § 11.
- **Land `origin/timeline-walk-fixes/integration` before the timeline work.** It already fixes the rename that sets off E-STOP (02 #1), and it moves the selection code that 01 #1 edits.
- **`deslop-repo/*` is running** over `or` defaults, private fns, dead vars and finite checks. These reviews skipped those. Start the refactors here after it lands: they edit the same files.
- **Limits.** No hardware, running app, Windows or Linux was used, and no speed was measured. The checkers were the same model as the reviewers (Claude Opus 5.6; a second model was throttled), so they may share blind spots. Findings without a verdict in § 1 rest on their reviewer alone.

## 1. The reviews and the checks

Severities as the reviewers gave them. "Low" includes Low to Med.

| # | Area | High | Med | Low |
|---|---|---|---|---|
| 01 | [Visual editors](01-visual-editors.md) | 1 | 5 | 2 |
| 02 | [Views and CSS](02-views-css.md) | 1 | 4 | 4 |
| 03 | [Events](03-events.md) | 0 | 9 | 3 |
| 04 | [State, subs, app, common](04-state-subs-app.md) | 0 | 5 | 3 |
| 05 | [Animation and routing](05-animation-routing.md) | 0 | 3 | 7 |
| 06 | [Timeline](06-timeline.md) | 1 | 6 | 3 |
| 07 | [Output pipeline](07-output.md) | 1 | 4 | 3 |
| 08 | [Input, triggers, vibes, CDJ](08-input-vibes.md) | 1 | 5 | 2 |
| 09 | [Test suite](09-tests.md) | 1 | 5 | 3 |
| 10 | [Build and tooling](10-tooling.md) | 0 | 5 | 6 |
| 11 | [Repeated mechanisms](11-mechanisms.md) | 0 | 3 | 4 |
| 12 | [Repeated domain concepts](12-domain-concepts.md) | 2 | 3 | 2 |
| | **Total: 107** | **8** | **57** | **42** |

Some findings are the same issue seen from two areas (§ 2). Of the 16 checked, all were real and none was refuted; most fixes needed a correction.

| Finding | Was | Now | What the check changed | Report |
|---|---|---|---|---|
| 06 #1 Cut, Copy, Duplicate, Alt-drag take clips you didn't select | High | **High** | Happens on one track too. The fix must filter by clip id | [A](verify-a.md) |
| 01 #1 Two timeline selections live at once | High | Med | A commoner case: select automation, click a clip, Delete takes the automation. Selecting automation must keep the clips | A |
| 01 #3 A held arrow key fills the undo history | Med | Med | A smaller fix, in `interactive-canvas`; sliders look the same (*Read*) | A |
| 02 #1 Escape in a rename is also E-STOP | High | Med | Fixed by `87134e821`, unmerged | [B](verify-b.md) |
| 12 #1 Paste in a chain list does nothing | High | Med | Paste, Undo, Paste is enough to cause it | B |
| 12 #2 An open cue editor edits another cue | High | Med | Closing the editor when its cell goes is enough for now | B |
| 08 #1 Letting go of one key ends another key's hold | High | Med | Step 1 fixes half; don't put the key in `:src`; a test pins one case | [C](verify-c.md) |
| 12 #4 A While-held key switches off a cell that was on | Med | Med | Also change `fx-owners` in `vibes/refs.clj` | C |
| 03 #1 SHOW LOCK lets a Reroute be deleted | Med | Med | Wider: adding one from the bank, and switching off its group, go through too | C |
| 07 F1 IDN is a special case | High | Med | Do the form fix alone; the full move reverses a past decision | [D](verify-d.md) |
| 11 #2 One failure floods the log | Med | Low | Separate keys aren't enough: `ok!` only after the work succeeded | D |
| 05 #1 Effects after Warp, Clip or Decimate use the old point count | Med | Med | A fix outside the listed safety fns exists and worked in a probe | D |
| 04 F1 A second window overwrites the settings | Med | Med | Two small changes, no new store. The stale problem row is Low | D |
| 09 #1 The output walk's "0x11" failures | High | Med | The clash is proved, the old failures only likely. Use ports the OS never hands out | [E](verify-e.md) |
| 09 #2 The ceiling walk can find a failure and pass | Med | Med | No other walk has the mistake | E |
| 09 #5 `region_test` is never swept (one claim of it) | Med | Low | Run more seeds before landing | E |

## 2. Cross-cutting themes

**T1 · A rule is fixed in one copy and the others stay behind.** The commonest cause here. The reload order was fixed in `dev/` and not for CSS (10 #2). Exports missed Solo (07 F2). Moving a clip by hand cuts what it lands on, the inspector doesn't (06 #4). Three question dialogs got the safe default and "Recover unsaved work?" didn't (02 #3). Two target pickers lack "audience" (02 #4). *Fix:* share the rule, not always the component.

**T2 · One thing has two names, and only one is updated.** Three timeline selections (01 #1), a cell by id and by slot (12 #2), a selected id whose item is gone (12 #1), a rename id in two places (06 #3), an effect by path and by instance (03 #6). *Fix:* one address for each list, keyed by the cell, and selections read through "does it still exist" (03 #2 with 12 #1 and #2).

**T3 · Several writers share one on/off.** Keys, pads, FLASH and vibes end each other's holds (08 #1, 08 #2, 12 #4, 04 F2). *Fix:* the small ones. Checker C would build neither redesign now, and 08 #2's rather than 04 F2's if this area gets more work.

**T4 · Input settings are stored twice.** Found by three reviews (03 #4, 04 F4, 08 #4), and it already cost six settings that were never saved. *Fix:* `[:config]` alone, as CDJ and timecode do. 08 #8, the tempo source, goes with it.

**T5 · Failures travel as sentences.** Engine errors become text and are parsed back by regex (07 F3, 11 #3), about 20 file errors show a path instead of a reason (11 #1), and a refused edit is recognized by its notice's timer (06 #7, 03 #10). *Fix:* pass `:class` and `:kind` as data, and word them in one place.

**T6 · "Write beside it, then move" is written five times** with different guarantees (04 F7, 11 #4, 07 § 4). *Fix:* one `common/files` namespace, with 11 #1.

**T7 · Each control reads its value its own way.** Five readers of an event's value (03 #3), about ten number parsers (11 #5), four answers to a late render over typed text (02 #2), and a copy of the parameter controls for modulators (02 #5). *Fix:* one reader and one live text field first; the controls after.

**T8 · A tick's render is put together by hand in three places** (07 F2, 09 #6). `plans/2026-12-29-editor-preview@98bd263f` is about to add a fourth caller. *Fix:* one `render-cues`, before that plan's P2.

## 3. Ranked priorities

Effort is S, M or L. "Needs" names a decision in § 5.

### Phase 0 · Safety net

| # | Item | From | Effort | Needs |
|---|---|---|---|---|
| 0.1 | The ceiling walk asserts on the failure it found | 09 #2 | S | D9 |
| 0.2 | `region_test` reads its seeds from `walk/seeds`; then one shared failure report | 09 #5 | S, M | – |
| 0.3 | `^:os-specific` unit tests run on every OS | 10 #1 | S | – |
| 0.4 | Fake DACs on ports the OS never hands out; print them on failure | 09 #1 | S | – |
| 0.5 | One list of what the safety stage is | 10 #5, 09 § 4 | S | – |
| 0.6 | `press-node!` presses on the node it names | 09 #4 | S–M | – |

### Phase 1 · Quick correctness wins

| # | Item | From | Effort | Needs |
|---|---|---|---|---|
| 1.0 | Land `timeline-walk-fixes/integration` | 02 #1 | – | its own gate |
| 1.1 | **Cut, Copy, Duplicate and Alt-drag act on the selected clips only (High)** | 06 #1 | S–M | 1.0 |
| 1.2 | Selecting clips, time or a loop clears the automation selection | 01 #1 step 1 | S | 1.0, same lane as 1.1 |
| 1.3 | SHOW LOCK compares a cell's Reroutes before and after, stored and running | 03 #1 | S | – |
| 1.4 | A While-held key leaves a cell that was already on, the Master included | 12 #4 | S | – |
| 1.5 | Paste appends when the selected item is gone; selections drop gone items | 12 #1 | S | – |
| 1.6 | The cue editor closes when its cell goes | 12 #2 | S | – |
| 1.7 | A held arrow key is one undo step, on canvases and sliders | 01 #3 | S | – |
| 1.8 | A second window doesn't overwrite settings; a good write clears its problem row | 04 F1 | S | D10 |
| 1.9 | "Recover unsaved work?" doesn't open on Don't restore | 02 #3 | S | – |
| 1.10 | Add Manual checks IDN's port, trims the host and offers the output number | 07 F1 | S | – |
| 1.11 | The rekordbox preview applies the rules Apply does | 08 #3 | S | – |
| 1.12 | A hold's release ends only its own hold | 08 #1 | S | D7 |
| 1.13 | ⌘R closes properly; the timeline gives back 15 keys it doesn't use | 06 #3, 01 #5 | S | 1.0 |
| 1.14 | Corner Pin's handles fit the canvas; angle editors keep their turns | 01 #2, #4 | S | – |
| 1.15 | The recovery copy is written only when unsaved work changed | 04 F3 | S | – |
| 1.16 | Log keys that clear only after success | 11 #2 | S | – |
| 1.17 | Reload Styles in dependency order; `(stop)` works after `start-test!`; one switch keeps a run off the owner's files | 10 #2–#4 | S–M | – |

### Phase 2 · Structural

| # | Item | From | Effort | Needs |
|---|---|---|---|---|
| 2.1 | Input settings live once | T4 | M | – |
| 2.2 | One address for each list, written in one event | 03 #2, 12 #2 | M | after 1.5, 1.6 |
| 2.3 | Errors as data, one place for their words, one way to write a file | T5, T6 | M | – |
| 2.4 | One `render-cues` for the clock, exports and previews | T8 | M | D5; before `editor-preview` P2 |
| 2.5 | Effects after a point-changing effect get the real count | 05 #1 | M | D8 |
| 2.6 | One set of rules for playing a show, "any cue start" included | 03 #9, 12 #3 | M | D4 |
| 2.7 | Clip ops share the overlap and press rules, and say which clips they made | 06 #2, #4, #5 | M | D2, D3 |
| 2.8 | Take ranges become the time selection | 01 #1 step 2 | M | D1 |
| 2.9 | One reader of control values, one live text field | 03 #3, 02 #2, 11 #5 | M | – |
| 2.10 | A device records what should be open, so all reconnect alike | 08 #5 | M | – |
| 2.11 | Each state field declares when it resets | 04 F5, F6 | M | – |

### Phase 3 · Tidying, when the code is next touched

- **Simplify:** the compiled keyframe reader only (05 #2), the zone stage as Reroute's own (05 #3), the test-only composition path moved to its test (05 #4), statistics nobody reads (07 F4).
- **Share:** cue and effects cell handlers (03 #8), the Target menu's rows (02 #4), modulator controls (02 #5), "run an event and what it dispatches" in tests (09 #3), "restart on a press" (05 #5), CI set-up (10 #6), small caches (11 #6, 05 #8).
- **Group edits of keyframes** (01 #6), after D6.
- **With buffered pacing:** the add-ons' queue estimate (07 F5).
- **Not now:** the "this lets light out" question (03 #7: no disagreement found, and it needs the full safety gate), the effect cell redesigns (08 #2, 04 F2), IDN's full move (07 F1, D11), and the rest of the Low findings.

## 4. Dependencies

- 1.1, 1.2, 1.13, 2.7 and 2.8 edit the same timeline files: one lane, in that order.
- 1.4 and 1.12 both edit how a key's release works: one lane.
- 1.5 and 1.6 come before 2.2, which replaces part of them.
- 2.3 touches `output_errors`; `status-errors` and `config-errors` are safety stage and stay as they are.
- 2.5 runs calibration chains: take it through the whole safety gate, though its fns aren't on the list.
- `plans/2026-12-24-buffered-pacing` still waits on BP1 to BP3. Until then a buffered DAC is overfilled on heavy pictures.

## 5. Decisions for the owner

- **D1 · Clicking a take.** A *take* is one recording pass under a track; clicking one can put it in the final track. Once a plain drag selects time on takes, a plain click could do that by accident. Blocks 2.8.
  - ★ A: Alt+click puts it in. Nothing changes by accident; one more key to know.
  - B: a plain click does. Quicker, easier to do by mistake.
- **D2 · Quantize onto another clip.** *Quantize* moves clips to the beat, which can leave two on top of each other, both playing. Dragging cuts the one underneath. Blocks part of 2.7.
  - ★ A: cut it, as dragging does. One rule; quantizing can shorten a neighbour.
  - B: leave the overlap. Nothing is cut, and both play.
- **D3 · Deactivating a recorded clip.** A recorded clip has the key press that started it. Deleting the clip removes the press; deactivating it leaves the press playing its pulse. Blocks part of 2.7.
  - ★ A: silence the press too, as deleting does.
  - B: leave it.
- **D4 · Two shows at once.** Play one from the Shows tab and another in the editor, and both run; the tab's Stop ends only the first. Blocks 2.6.
  - ★ A: a hand press on Play stops the other show; a held trigger may still overlap.
  - B: both keep running, and Stop ends both.
- **D5 · What an export contains.** With the editor open, an export follows the take you're trying out but ignores Solo. Blocks 2.4.
  - ★ A: neither. An export is the show as saved, whatever is open. To export one track you'd mute the others.
  - B: both. It matches what you see, and a forgotten Solo gives an incomplete file.
- **D6 · Editing several keyframes at once.** On the timeline, a drag moves all the selected ones. In the effect's card it moves one. Blocks 01 #6.
  - ★ A: the timeline's rules in both places.
  - B: the card's.
  - C: leave them different.
- **D7 · Two keys on one cue.** Today letting go of the first key stops the cue while the second is down. Blocks 1.12.
  - ★ A: it stays on until every key is up. Fixes both orders.
  - B: the last key pressed decides. Slightly smaller; light can still go out under a held key.
- **D8 · Effects after Warp, Clip or Decimate.** The fix gives them the right point count, so some pictures change, including a laser whose calibration has such a chain. Blocks 2.5.
  - ★ A: fix it, with the safety stage's full checks.
  - B: leave it, and say so in the docs.
- **D9 · Checks for a stricter safety test.** Your rule asks for a model check and several reviewers before any safety-stage change lands, tests included. Blocks when 0.1 lands, not building it.
  - ★ A: keep the rule, and land the safety-walk changes together so it runs once.
  - B: exempt changes that only make a test stricter; one reviewer confirms that.
- **D10 · Settings in a second window.** Its settings can overwrite the first window's. Blocks 1.8.
  - ★ A: a second window doesn't save settings, and its banner says so. Small; its changes are lost on exit.
  - B: save only what changed there. Keeps both; more code.
- **D11 · IDN like every other driver.** Moving IDN's settings into the shape other drivers use removes special cases in about 15 files. It reverses the output-drivers plan's OD-3, whose main reason (saved shows) has lapsed. Blocks nothing.
  - ★ A: not now; do the small form fix (1.10).
  - B: plan the full move. Large, and it touches how a found laser keeps its calibration.

**Owner answers (2026-12-30): all ★.** Every D above is its A.

## 6. Since the last reviews

Nothing the earlier reviews fixed was reported as broken again. Still open and worth doing, with today's lines in each area file: `events/core.clj` is 997 lines (tech-debt 04), a new event needs three lists edited by hand (tech-debt 10), a DAC that has gone reads "Streaming" (12-22 04 #11), the pull loop overfills a queue (12-22 04 #1, #2), and 129 fixed sleeps in tests (tech-debt 09).
