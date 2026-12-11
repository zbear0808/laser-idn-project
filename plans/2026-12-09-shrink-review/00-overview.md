# Shrink review: overview

**Status:** Review (2026-12-09)   **Last verified against:** e842569c

Paths are under `src/laser_show/` unless they start with `test/`, `plans/`, `docs/` or `.clj-kondo/`.

## Start here

- **What this is.** The owner asked for the codebase to be read through each cleanup skill's lens, to find where it can shrink. Six read-only reviewers ran one lens each (brief: `brief.md`), and two fresh verifiers checked the High finding and every claimed bug or disagreeing copy (`verify-a.md`, `verify-b.md`).
- **Base.** `origin/master` at `e842569c`. This builds on `plans/2026-12-07-consolidation-review/` (two days old); each report ends with a table of that review's findings, marked fixed / still open.
- **The honest size.** These lenses found about **~990 src / ~690 test / ~100 CSS lines** of new saving: about 1.3 % of src. **~305 src / ~450 test** of it is one deletion (IDN fragmentation, Q1). Without Q1 it's ~685 src / ~240 test. The consolidation review's still-open items are worth more (~2,000+ src); most of them have not landed.
- **Also found:** two confirmed bugs (`app/stop!` on an interrupted thread, the driver registry on reload) and three disagreeing copies a user can reach.
- **Next is** the owner's answers in § 5, then the phases in § 3.

## 1. Lens reports

| # | Lens | File | Findings | New saving (claimed → verified) | Bugs / disagreeing copies |
|---|---|---|---|---|---|
| 01 | deslop | `01-deslop.md` | 8 | ~150 src / ~170 test | `:step-on` readers disagree (confirmed); ruler label (overstated) |
| 02 | quality-review | `02-quality-review.md` | 10 | ~105 → ~115 src / ~45 test | projector name (confirmed, reachable) |
| 03 | architecture: UI read side, events/state | `03-architecture-ui-events.md` | 5 + strengthened priors | ~130 src / ~15 test | `list.clj` fallback builds a wrong path (dead) |
| 04 | architecture: pure dirs + output path | `04-architecture-pure-output.md` | 5 | ~465 → ~455 src / ~450 test | — |
| 05 | clojure-practice | `05-clojure-practice.md` | 7 + L1–L5 | ~60 src | L1, L2 (both confirmed) |
| 06 | cljfx | `06-cljfx.md` | 9 | ~185 src / ~15 test / ~100 CSS | param-row `:min-width` (effect overstated); MIDI check box (confirmed) |

**High findings:** one (04 F1), **confirmed**. Other verified items: 04 F2 overstated (double count; two vars must stay public), 02 F2 understated (~27 not ~18), 01 F4 overstated, 06 F1/F9 partly overstated. None refuted.

## 2. Cross-cutting themes (found by two or more lenses)

| Theme | Lenses | One central fix |
|---|---|---|
| **Switch pads copied** (`zone_map_pads` writes `pattern_pads`' shell twice; `state-text`, rows, strips; pending/bar status ×3 in subs) | 03 A1, 06 F2 | One `views/components/switch_pad.clj`; ~70 view + ~6 subs lines |
| **Dialog header and "one selected item" copied** (cue, effect, timeline-cue editors; projectors tab) | 02 F4, 06 F3 | `inline-edit-text` takes `:dialog-id`; one pure `sole-selected`; in tech-debt/12 P3's branch; ~40 |
| **IDN special-cased everywhere** (`(:driver p :idn)` ×8–9, duplicate `DEFAULT_TARGET_MTU`, fragmentation keys and kwargs) | 01 F5, 02 F8, 04 F1, F3 | Delete fragmentation (Q1) first; then one `driver/projector-driver-id` reader; the full identity migration is Q2 |
| **Errors printed twice** (`app.clj:50-59`, `:84-87`) | 01, 05 F3 | Drop the `println`s; pass `ex-data` to `log/error`; ~7 |
| **Device namespaces reached from code that shouldn't** (handlers → `input.link`/`input.osc`; subs → IDN/LSPS via `output.driver`; `triggers` not in kondo's `pure-code`) | 02 F5, 03 A5, 04 F4 | kondo rules: `handlers` group bans device ns; `output/driver.clj` in `ui-input-reads` after built-ins register at output start; add `triggers` to `pure-code` now |
| **Copied test helpers** (9 context-menu firers, `bank-button`, `stage-titled`, …) | 01 F1, 06 F8 | Into `testfx` in one lane with consolidation 06 F4, after tech-debt/09 P1; ~165 test |
| **Public only by accident** (57 fns with no outside caller; ~105 private vars reached by `#'`) | 04 F2, 02 F9 | Make them private (deletes their docstrings); add an `internal` kind to `callgraph dead`; check macro/inline uses first |
| **Stale plan lists** | 02, 03, 04 | tech-debt/11 P2 done (close it); tech-debt 11.1's `subs.clj` size; tech-debt/12 scroll fix superseded by 02 F2; tech-debt/05 gate list misses `ilda_store`; tech-debt § 6's `model.clj` reason stale; tech-debt/01 P2's dead CSS ≈330 not ≈227 |

## 3. Ranked work

### Phase 0: bugs and safety net (S each)

1. **`app/stop!` on an interrupted thread stops half way** (05 L1, confirmed by probe): `events/flush!` and `rig-store/flush!` catch `InterruptedException`, restore the flag, return false. Failing test first. +6 lines.
2. **Driver registry `def` → `defonce`** (05 L2, confirmed): a dev reload drops add-on drivers.
3. **A blank projector name** shows `": <error>"` and `"CONFIGURE: "` (02 F3, confirmed, user-reachable): all four readers use `rig/projector-name` (the copy in `safety_guard.clj:33` is safety stage: report only). ~10.
4. **MIDI Enabled check box** sends the event from its last render (06 F9): `applied-control`.
5. **`:step-on`** read once by a `zone-remap/step-on` reader (01 F5); a number throws in `describe`. The per-tick site needs the scorecard.

### Phase 1: delete (S, low risk)

| Item | Lens | Saves |
|---|---|---|
| IDN application-layer fragmentation, per Q1 (+ kondo alias, 4 docstrings) | 04 F1 | ~305 src / ~450 test |
| Dead `:on-scroll`/`:on-exit` on `interactive-canvas` (keep the key and bubbling checks) | 02 F2 | ~27 src / ~45 test |
| `events/handlers/files.clj` into `menu.clj` (its nil-path branch is test-only) | 03 A3 | ~20 |
| Pass-through handlers (`projector.clj:553-582` ×4 as one `case` arm; two cancel wrappers; `group-name`) | 01 F3 | ~25 |
| The dead wrong-path fallback in `handlers/list.clj:21-43`, with consolidation 02 F9 | 03 | (in 02 F9) |
| Duplicate error printing | 01, 05 F3 | ~7 |
| Smaller: unused keys, `(or state :stopped)`, duplicate MTU, `(is true)` | 01 F5/F7 | ~15 |

### Phase 2: consolidate (one lane per area, S–M)

- **Views:** switch pads (~76), dialog header and selection (~40, in tech-debt/12 P3), `param-row` (~35), `keys/lineage` for 11 parent walks (~30, 05 F1), tab table in `root.clj` (~10), status bar timing table (~10–18), small copies (06 F7, ~25).
- **Subs:** cue/show pairs keyed by playback key (06 F6, ~20; same granularity).
- **Events/state:** Edit ▸ Copy/Paste/Clear as a table with Copy's fallback as a column (02 F1, ~30); chain "projector is gone" guard (05 F2, ~8); document shape as one table, per Q3 (03 A2, ~25 src / ~10 test).
- **Visibility:** 04 F2's private sweep (~150–187 src), each candidate checked for macro and inline uses.
- **Docstrings:** `Parameters:`/`Returns:` blocks outside `events/` (01 F2, ~80–120), after Q1 (fragmentation's go with it) and the consolidation review's Q2 (JFR).
- **IDN driver default** in one reader (04 F3 quick win, ~15).
- **kondo edges** from § 2 (0 lines; prevents regrowth).

### Phase 3: tests

- Copied test helpers into `testfx` (01 F1, 06 F8): ~165 test. With consolidation 06 F4, after tech-debt/09 P1.

### Phase 4: needs evidence (scorecard and contact sheet, before and after)

- Show clock reading editor dialogs per tick; `frame_service/cue-render`'s replay logic into `timeline/replay.clj` (02 F6).
- Whole-frame transducer helper in `points.clj`/`shape.clj` (05 F6).
- IDN per-frame kwargs and `:or` (02 F8): moot if Q1 deletes fragmentation.

### Larger, if the area keeps changing

- `recording.clj` (1,769) overlay spans and `model.clj` (1,437) take ops into their own namespaces (02 F0): no saving alone; the step before consolidation 04 #2's double-fold merge (~80–110).
- IDN projectors as `:driver-config` with a standard `:discover`, per Q2 (~100, needs a rig-file migration).

## 4. Dependencies

- The consolidation review's open phases are still the bigger saving; land its Phase 1 deletions alongside this Phase 1.
- Q1 before 01 F2's docstrings, consolidation 05 F10 and tech-debt/07 P1 (half their fragmentation edits disappear).
- The dialog-header item goes in tech-debt/12 P3's branch; dead CSS goes to tech-debt/01 P2 (update its count).
- Test helpers after tech-debt/09 P1.
- Nothing proposed moves the safety stage. Three safety-stage items are reported only: the projector-name copy in `safety_guard.clj:33`, making `safety/readable` public (05 F7), and whether `multi_engine/projector-frame` should be public (02 F9).

## 5. Questions for the owner

- **Q1. IDN fragmentation.** The app can split one laser frame over several network packets (IDN-Stream §6), but no setting turns it on: every IDN projector is built with it off, so only tests use it. (a) ★ Delete it (−305 src, −450 test); git keeps it if a DAC ever needs it. (b) Add a projector setting so it can be used (adds UI and a saved field). (c) Keep it as is. Blocks Phase 1's largest item.
- **Q2. IDN projectors stored unlike other drivers.** About 25 places treat IDN specially because its projectors save their settings in their own keys. (a) ★ Only the quick win now: one reader for "the projector's driver" (−15). (b) Plan a migration that saves IDN like other drivers (−~100, changes the rig file). (c) Leave it.
- **Q3. What is saved and undone, as one table.** Which state paths are saved in the show, in the rig and in undo is written in three places, with a test that only checks two of them agree. (a) ★ One table in `state/domains.clj` that all three read (−25 src, −10 test; needs the 200-seed history walk). (b) Keep three lists.
- **Q4. Safety-stage visibility.** Three reported-only items: the safety guard's own copy of the projector-name reader; making `safety/readable` public so six readers of a projector's safety agree on what they catch; `projector-frame` public instead of 83 `#'` test reaches. (a) ★ Do the first two (no limit, assertion or stage moves; `Safety-reviewed:` trailer), leave `projector-frame`. (b) All three. (c) None.

Reply all ★, or name the ids you'd change.

## Rejected (carried forward)

Each report's § 5 lists its rejected candidates. In short: no nesting finding (deep forms are per-frame index loops or two-branch `if`s); `cond->` / `update-vals` rewrites save 0 lines; the driver, effect and rekordbox-reader registries have two or more adapters; subscription firewall wrappers stay; small one-event handler namespaces own their routed domain; no coarser subs; the dialog skeleton (sizes differ); the tooltip helper; splitting `subs.clj` or `input.clj` saves nothing.
