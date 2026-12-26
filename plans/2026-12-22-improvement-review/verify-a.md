# Verification A: the two High findings, and decisions 1, 2, 3, 13, 22

**Status:** Review (2026-12-22)   **Verified against:** `853fac6b` (`src/`, `test/`, `dev/` unchanged on this branch)
**Checks:** `01-views-ui.md` #1, `03-animation-effects.md` #1, and both reports' "no recorded answer".

Paths are under `src/laser_show/` unless they start with `test/`, `plans/` or `README.md`.

**How it was run.** One script of my own through `clj -M:mac-arm:dev:test-ui-headless:probe`, on the app's default show. It clicked the real cells and called `show-clock/tick!` twice before each reading. "Brightest" is the largest colour channel in the playing cue's frames from that tick. The default show has no lasers, so this is the frame before a laser's composition, calibration and safety zone. No suite was run.

| # | Item | Verdict | My severity |
|---|---|---|---|
| 1 | A double-click on a filled cell does the click first | **Confirmed** | High, at the low end |
| 2 | The Master doesn't dim cells after it | **Confirmed**, with a narrower scope than the title | High |
| 3a | Decision 1 has no recorded answer | **Refuted**: answered yes, in two places | – |
| 3b | Decisions 2, 3, 13, 22 have no recorded answer | **Confirmed**: none found | – |

## 1. A double-click on a filled grid cell does the click first: confirmed

**Read**
- `views/components/grid_cell.clj:101-120`: count 1 dispatches `on-click`, count 2 or more dispatches `on-right-click` (the editor). Nothing waits and nothing undoes the first.
- Cue cell: `:grid/trigger-cell` goes to `trigger-key` (`events/handlers/grid.clj`), which starts a Toggle or Retrigger cue, or stops a playing Toggle cue.
- Effects cell: `:effects/toggle-cell` goes to `toggled` (`events/handlers/effects.clj:19-34`), which flips any cell. There is no Master exception.
- The show lock doesn't list either event (`events/show_lock.clj:15-54`).

**Ran**

| Gesture | Before | After |
|---|---|---|
| Double-click A1, transport stopped | nothing playing, `:playing?` false | A1 playing, `:playing?` true, editor open, brightest 1.0 |
| Double-click A1 while it plays | playing | stopped |
| Double-click the Master, fader 1 at 25 % | on, brightest 0.25 | **off, brightest 1.0**, editor open |
| Then Undo | off | still off: an effect cell's on/off isn't undone |

**Limits the report leaves out**
- The Master jump needs fader 1 learned and below full. At full, or with nothing learned, switching it off changes nothing.
- A While-held cue ignores the click (`trigger-key`'s `:held`) but plays from each press to its release (`pad-press`), so a double-click flashes it twice (*Read*).
- Right-click, then Edit, opens the same editor without playing.
- One plain click also switches the Master off. That is decision 3, and fixing only the double-click leaves it.

**Severity.** High by the brief's bar: it is the gesture both hints and `README.md:78` and `:84` teach, and a performer sees the result. It is at the low end because it isn't light outside a zone and right-click avoids it.

**Tests.** `test/laser_show/views/grid_desc_test.clj:18-26` pins the hint's words only. I found no test that pins what the first click of a double-click does.

## 2. The Master doesn't dim cells after it: confirmed, narrower than the title

**Read**
- `services/frame_service.clj:46-62`: the lit cells go into one chain in `grid/reading-order`. No Master exception.
- `faders/master-only?` (`vibes/faders.clj:111`) is used only for the empty-grid hint (`subs.clj:340`).
- No later stage reapplies the fader: `apply-global-effects-once` (`frame_service.clj:319`) runs this chain once.
- `test/laser_show/services/frame_service_test.clj:905` pins reading order with Translate, Rotation and Hue Shift, and no Master. `live-master-caps-a-replayed-show-test` (`test/laser_show/services/show_clock_replay_test.clj:239`) lights only the Master. So no test pins today's Master order as intended.

**Ran.** The default show fills rows A to C and puts the Master at `[0 3]`, so all seven free cells come after it. A bank-made cell starts off; each was switched on.

| Lit after the Master | Fader 1 | Brightest |
|---|---|---|
| nothing | 25 % | 0.25 |
| Set Color white at `[1 3]` | 25 % | **1.00** |
| Set Color at `[7 3]` | 25 % | **1.00** |
| Intensity 3.0 | 25 % | **0.75** |
| Threshold 0.04 | 3 % | **0.00** |
| Intensity 0.5 | 25 % | 0.125 (right) |
| Hue Shift 60° | 25 % | 0.25 (right) |
| Set Color | 0 % | 0.00 (right) |
| Set Color at `[1 3]`, Master moved to `[7 3]` | 25 % | 0.25 (right) |

The report's Set Color, Intensity and Threshold numbers hold. I didn't run its Color Filter × 2 row.

**Overstated**
- The title and the summary ("the first colour cell a user adds ignores the intensity fader"). It affects effects that don't commute with a dimmer: a colour write, a gain above 1, a threshold. Hue Shift and an Intensity of 1 or less are dimmed as they should be.
- "Needs decision 1": see 3a. The fix isn't blocked.

**Severity.** High: Set Color in the first free cell is an ordinary thing to do, and it leaves the operator's dimmer without effect at every level but zero. BLACKOUT, E-STOP and the safety zone are separate.

## 3. The decisions

**Searched** (*Ran*): `plans/`, `docs/`, `README.md` and tests at HEAD; `git log --all` with `-S` and `--grep`; the patches to plans since 2026-12-03; deleted plans, including vibe-mode, ux-improvements, show-clock, modulator-time-base, ilda-import, grid-addressing, audition, simple-ux and ui-consolidation; and the plans on the live branches.

### 3a. Decision 1 (the effects grid's order, the Master last): answered, so the claim is refuted
- **The Master last: yes.** `plans/2026-12-02-performance-recording/00-overview.md:302` (F-1), still at HEAD: "Should the Master be forced last, in a plan of its own? **Yes (2026-12-04)**: a plan of its own, not part of this work." Commit `304158db` recorded it, with #30, answered the same day by "go with your recommendations".
- **Reading order: yes.** Grid-addressing G2 ★ (a) said point effects "would combine in reading order (row, then column)". The owner answered every question in that plan ★ on 2026-12-13 (`661d158f`; read the plan at `d7f167f3^:plans/2026-12-13-grid-addressing/00-plan.md`). `563d8d8e` built it.
- Together they are decision 1's ★. G2 doesn't mention the Master, so it doesn't take the earlier yes back. I found no plan that picked F-1 up.
- **Caveat:** F-1's line doesn't name who said yes. That it was the owner is my inference from the question and the commit.
- **So:** build 03's Q1 without asking again. Point the 2026-12-03 table's row 1 at these two answers.

### 3b. The other four: no answer found

| Decision | Nearest thing on record | Does it settle it? |
|---|---|---|
| 2, how a filled cell is edited | The audition plan's decision 1 asked it again (★ ⇧-click or the menu). It stayed Proposed, wasn't in the 2026-12-13 "all ★" batch (`661d158f`), and the owner retired the plan on 2026-12-18 (`fd2cefaa`) | No. Retiring that plan isn't a ruling that today's double-click is right, but the question should say so, and should drop its ⌥ or ⇧ detail if the owner wants none of it |
| 2, today's behaviour intended? | The hints come from the 2026-11-18 ux-improvements plan (`b9b9d557`); `README.md:78`, `:84` and `grid_desc_test.clj:18-26` repeat them | No. They promise that a double-click edits, and don't mention that it plays first |
| 3, can a click switch the Master off | Audition's table said a plain press toggles the Master too, and ⇧-click leaves it as it is. Proposed, then retired | No |
| 13, Retrigger | Vibe-mode Phase 4 § out of scope: "The Retrigger button restarting only its own modulator: unchanged here", since "Restart on" is the targeted restart (`6bedf257^:plans/2026-11-18-vibe-mode/04-phase4-tap-reactions.md:284`) | No. It deferred the change. No test names `:modulator/retrigger` at HEAD |
| 22, a clip's seconds | ILDA import Q3, answered 2026-12-08: 30 fps by default, with Timing switchable to beats (`ea98ff56:plans/2026-12-07-ilda-import.md:340`). `ilda-item-follows-cue-time-test` checks a clip at 120 BPM only | No. The answer doesn't cover a tempo change. A separate beats option does suggest that a frame rate was meant as real time, which supports the ★ |
