# Tech debt sweep: building Phases 0 and 1

**Status:** Done (2026-12-30)   **Last verified against:** `a80a38161`
**Depends on:** none   **Supersedes:** none   **Related findings:** [00-overview.md](00-overview.md) § 3, by item number

## Start here

The owner answered every decision ★ on 2026-12-30, so this goes to master without another ask. Six lanes build it in parallel from `tech-debt-sweep/integration`; one integrator merges, reviews and lands them. **Built, reviewed and gated; it lands with this commit.** What's left over is § 11, for Phase 2's plan. As built: `as-built-<lane>.md`; reviews: `review-*.md`.

1.11 (rekordbox) was fixed on master by another branch in the meantime, more completely: that version is kept, with one test row from here.

Since the review, `timeline-walk-fixes` (item 1.0) and `deslop-repo` landed. Item 0.2 is dropped here: `test-audit-review` § 3 row 12 moves `region_test` into the sweep.

**Where a verify file and an area report differ, the verify file wins.** Line numbers in the reports are from `120e3daba`: find the code again before you edit.

## 1. Current behaviour and root causes

In the reports each lane's row names. Still in the code at `a80a38161`: 1.1 (`timeline/region.clj:211`, `events/handlers/timeline/common.clj:165`), 1.3 (`events/show_lock.clj:54`), 1.4 (`events/handlers/triggers.clj:17`, `vibes/refs.clj:99`), 1.5 (`animation/item_tree.clj:153`), 1.8 (`events/handlers/settings_autosave.clj:12`), 1.10 (`events/handlers/projector.clj:347`), 1.15 (`events/handlers/recovery.clj`), 1.16 (`services/show_clock.clj:148`, `:357`), 0.1 (`test_pattern_ceiling_test.clj`, `check-cases`). `1a4b11d26` changed part of 1.2: check what is left first. Each lane confirms its other items before it edits; one that's already fixed is a result, not a failure.

## 7. Contracts

Each table's rows are the tests. A row that is wrong today goes in red before its fix.

**1.1 · Clip commands take the picked clips only.** Picked: A and B. M lies between them on the same track, X beside them on another.

| Command | Result |
|---|---|
| Cut | A and B go. M and X stay, whole, and also where they overlap A or B |
| Copy, then Paste | A and B, with their spacing |
| Duplicate, Alt-drag | copies of A and B only |
| Consolidate | unchanged: it still takes the rectangle |
| Any of them after a time selection was dragged | unchanged: everything in that time |

**1.2 · One current selection.** Selecting clips, time, a loop or a take range clears the automation selection. Selecting automation clears time and range and **keeps the clips**, so the clip's effect card stays open.

**1.3 · SHOW LOCK and Reroute in an effects cell.** Compare the cell's items before and after: the stored Reroutes (groups searched) and the running ones (`chains/flatten-chain`).

| Under the lock | Result |
|---|---|
| Delete, Cut, Paste or bank-add a Reroute; switch it or its group off or on | refused, with the notice |
| Collapse a group; add, edit or delete any other effect | goes through, as today |
| Everything the lock refuses today | still refused |

The lock may only refuse more. No row of `show_lock_test` that expects a refusal changes.

**1.4 · A While-held key and an effect cell.** The press records that it switched the cell on; only then does its release switch it off.

| Before | Steps | After |
|---|---|---|
| on by a click | key down, up | on |
| Master on | key down, up | on |
| off | key down, up | off |
| on by a click | key down, move another cell onto it, key up, Undo | on |
| off | key down, Save | saved as off |

**1.12 · A cue plays until every hold on it is let go (D7).** A and B are While-held keys on one cue; HIT may have picked that cue.

| Steps | Lit after each |
|---|---|
| A down, B down, A up, B up | on, on, on, off |
| A down, B down, B up, A up | on, on, on, off |
| A down, HIT down, A up, HIT up; and the other order of release | on, on, on, off |
| HIT on two keys: H down, J down, J up, H up | on, on, on, off |
| BLACKOUT, E-STOP or Stop with keys down | dark at once, as today |
| A held past the time limit, B not down | off, as today |

`:src` on a hold keeps its values: recording and `release-all` read it. `triggers_test`'s "held twice, emptied, let go twice" pins the old rule: change it in the same commit and say so.

## 8. Tests

- Handler and pure tests first; one row in an existing test before a new `deftest` (AGENTS.md § Testing). `test-audit-review/*` is deleting tests now: before you extend one, check that `git diff origin/master...test-audit-review/integration -- <file>` and the audit's lane branches don't delete it, and pick another home if they do.
- **Memory is short** (16 GB, and another session's lanes run here too), so no lane keeps a warm JVM. Run focused namespaces, several in one run, behind one of two shared slots: `lockf -k /tmp/tech-debt-sweep/slot1.lock clj -M:mac-arm:test -n <ns> -n <ns>`. `clips`, `canvases` and `tools` use `slot1`; `holds`, `lists` and `files` use `slot2`. UI tests (`clj -M:test-ui:mac-arm:test-ui-headless -n <ns>`), kondo, the reflection check and probes go behind the same slot. Allow for the wait in your command's timeout. Kill only what you started, by pid. The integrator runs the full gate, and 200-seed sweeps of the trigger, vibe engine, recording and region walks.

## 9. Out of scope

Phases 2 and 3. Don't build the "full" version where a check named a smaller one: 01 #3's `:on-nudge`, 01 #2's `plane.clj`, 01 #5's keymap, 04 F1's `machine_file.clj`, 07 F1's move, 08 #1's hold table, 09 #5's `walk/check`, 12 #2's re-keying.

## 11. Follow-ups found while building

- A laser's settings card has no Service field, so a hand-added laser's output number can only be set when it is added (`files`).
- Holds left as they were: FLASH's or ACCENT's release ends HIT's when both are on one cue; the first of two keys' releases ends a show or an effect cell; a Perform pad and a key on one role go to the last press (`holds`).
- `ui_test/{rig_strip,toolbar,streaming_status}_test.clj` still start the fake DAC on the OS's own ports, and `cue_chain_list_test.clj` builds its own mouse events (`tools`). Wait for the test audit's deletions.
- "Configuration sent after 260 ms, limit 250" went red once in each of two lanes, with the machine busy: `renders-once-per-tick-test` (`files`) and `output-lifecycle-test` (`tools`). Look at it in the full run.
- The other plain sliders (calibration brightness, quantize amount, zoom, seek) change nothing Undo keeps, and Split width already coalesces: nothing to fix.
- **Answered by the owner (2026-12-30), built:** the editor stays open on the empty cell when Undo takes back the first item, name or trigger mode of a slot opened empty (`events/cell_editors.clj`). One opened on a cell that already held something still closes when Undo takes the cell.

- A key whose release was lost, then pressed again and really held, keeps its first press's hold limit, so it can go off early. It fails dark, and While-held keys do the same (`review-holds-2.md`).
- `hello-test/scan-finds-units-over-loopback-test` went red once in a full run (2026-12-30, another JVM busy): it found neither fake DAC in its real 500 ms. Green 5 of 5 alone, in the next full run and in CI. Likely timing, not proved; if it comes back, give the scan a longer window.
- A second window says its settings aren't saved only on the Projectors tab, not in Settings (`files`; D10's wording is met).
- `events/core.clj` is at 1,001 lines; its file effects are the part to move out (tech-debt 04).

## 10. Lanes

| Lane | Items | Read | Owns (`src/laser_show/`, and the tests that mirror it) |
|---|---|---|---|
| `clips` | 1.1, then 1.2, then 1.13 (⌘R; the 15 unused keys) | verify-a; 06 #1, #3; 01 #1, #5 | `timeline/region.clj`, `events/handlers/timeline.clj`, `events/handlers/timeline/**`, `views/components/visual_editors/timeline/**`, `timeline_editor.clj` |
| `holds` | 1.4, then 1.12, then 1.3, then 1.11 | verify-c; 08 #1, #3; 12 #4; 03 #1 | `events/handlers/{triggers,grid,effects,vibes,rekordbox_import}.clj`, `events/show_lock.clj`, `vibes/**`, `triggers/**`, `rekordbox/**`, `vibe-switches-off` in `state/persistent.clj` |
| `lists` | 1.5, 1.6, 1.9 | verify-b; 12 #1, #2; 02 #3; and Enter on an untouched name (`inline_edit.clj`) | `animation/item_tree.clj`, `events/handlers/{list,cue_chain}.clj`, `views/components/{list,inline_edit}.clj`, `views/dialogs/**`, the middleware chain in `events/core.clj` |
| `canvases` | 1.7, 1.14 | verify-a (01 #3); 01 #2, #3, #4 | `views/components/visual_editors/*.clj` but `timeline_editor.clj`, `views/components/gesture.clj` |
| `files` | 1.8, 1.15, 1.10, 1.16 | verify-d; 04 F1, F3; 07 F1; 11 #2 | `events/handlers/{settings_autosave,recovery,history,projector,menu}.clj`, `effect-settings-write` in `events/core.clj`, `subs/{projectors,status}.clj`, `views/tabs/projectors.clj`, `views/dialogs/add_projector_manual.clj`, `services/show_clock.clj` |
| `tools` | 0.1, 0.3, 0.4, 0.5, 0.6, 1.17 | verify-e; 09 #1, #2, #4; 10 #1 to #5 | `test/laser_show/test_support/**`, `ui_test/testfx.clj`, `test_pattern_ceiling_test.clj`, the output walk and lifecycle tests, `scripts/**`, `.github/**`, `dev/**`, `.agents/**`, `css/reload.clj`, `dev/reload.clj`, `app.clj`, the path overrides in `state/{persistent,recent_file,settings_file}.clj` |

Merge order: `tools`, `files`, `lists`, `canvases`, `holds`, `clips`. Notes:
- **D10:** a second window doesn't save settings, and its banner says so.
- **0.1** is a safety test and is only tightened: no expected value, tolerance, seed or trial count changes. If it then finds a failure, stop and report. The commit carries `Safety-reviewed: tightens the ceiling walk; no limit or expected value changes`. D9: the integrator runs the whole safety gate for it once.
- **0.3** needs a Windows CI run, which only the integrator can start: the lane says what to look for.
- **1.16:** `ok!` only after the work itself succeeded (verify-d), not just a key of its own.
- `linux-priority/build` is changing `show_clock.clj` and `.github/`: keep those edits small.
