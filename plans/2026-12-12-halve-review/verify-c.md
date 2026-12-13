# Halve review: verify-c (claims from 06 K3-1, K3-4, K3-6, K3-7 and 07 Q07-1)

**Status:** Review (2026-12-12)   **Last verified against:** f4f66c5e (branch halve-review/review)

Read-only. *Ran:* `grep -cv '^\s*$'` line counts, python form splitters in /tmp/vc (`isforms.py` sums the `(is …)` forms matching a pattern, `deftests.py` sums a top-level form's non-blank lines, `ui2.py` sorts `ui_test/` deftests by gesture / `get-raw-state` / non-gesture `ui/` calls, `ev.py` lists the deftests that send an event). No tests run. *Read:* the files cited below.

## 1. 06 K3-1: handler contract table, −800. **Overstated: −50 to −150 net**

- Unknown id (`:nope|:missing|:gone`): 50 uses in `test/laser_show/events/`, not 62. 29 of them are in `projector_handlers_test.clj`. Only 26 sit in `is` forms (39 lines). The rest are in `let`/`doseq` bindings.
- Bad value (`"yes"|##NaN|##Inf`): 39 uses, but only 8 `is` forms (10 lines). Most are already `doseq [bad [##NaN ##Inf "3"]]` tables (e.g. `timing_handlers_test.clj:510`, `ilda_handlers_test.clj:187`, `rig_handlers_test.clj:71`).
- "it sets, never toggles": 3 lines.
- Undo label: 132 lines confirmed (119 `is` forms, 131 lines). Many check a label a gesture or count builds, not a setter's fixed label: "Delete 2 Shows" `shows_handlers_test.clj:559`, `["Record Take 1" "Record Quantization"]` `recording_handlers_test.clj:383`. Those stay as examples.
- The 10 "not undoable" deftests come to 103 lines. About half of that is undo-interaction checks a row can't hold ("undoing a later edit keeps the effect on", `history_handlers_test.clj:140-158`).
- A table row can replace at most about 250–330 lines. The table itself costs about 300 by the report's own figure. "~1,100 assertion lines" doesn't match these counts.
- Missed: `history-labels-name-real-events-test` (`history_handlers_test.clj:328`) already checks every labelled event table-wise for routing. `routing_contract_test` already reads the event literals in `src/`.

## 2. 06 K3-6: UI wiring table, −2,600. **Overstated counts; outcome partly refuted**

- **The "no UI read" group is much smaller than reported.**
  - Gesture → state with no non-gesture `ui/` call: **11 deftests, 190 lines**, plus 3 `^:os-specific` (54).
  - Dispatch → state with no UI read: **12 deftests, 347 lines**, and 5 of the sampled ones are `app_lifecycle_test`, which is kept anyway.
  - Most tests that click and read state also read the UI: 138 deftests (3,530 lines), through `assert-text!`, `has-style-class?`, `assert-disabled!` and similar.
  - I couldn't reproduce the report's 129 (2,557) and 75 (1,829).
- **Sample of 10, does a handler test pin the same outcome?** Yes for 4, no for 6.
  - **Yes (4):** `step_grid_test.clj:470` start-from-chase (`step_grid_handlers_test.clj:344-351`); `timeline_editor_test.clj:186` snap toggle (`timeline_handlers_test.clj:203`), though its second half reads the combo's display; `:94` add track / add content / loop; `setup_dialogs_test.clj:314` axis boxes (`chain_params_handlers_test.clj:172`).
  - **No (6):** these pin what only a mounted UI shows:
    - `settings_test.clj:218`: commit on focus loss, and the field reverts after a bad port.
    - `toolbar_test.clj:300` and `:336`: focus, and keys staying in the BPM field.
    - `toolbar_test.clj:218`: real tap spacing.
    - `step_grid_test.clj:212`: the cell's CSS class and the cursor.
    - `timeline_editor_test.clj:447`: play from the cursor with the clock ticking.
- **Would a wiring table still catch stale closures?** Only partly.
  - The desc variant runs `on-action` as a pure function of a given context, so it can't see a stale value at all.
  - `fixtures/record-dispatches!` (`ui_test/fixtures.clj:258`) uses `with-redefs` on `events/dispatch!`. A cljfx event map goes through `app.clj:93`'s `:event-handler` (`instance-handler`), not that var. So it records only native listeners' dispatches, and its 9 uses today are all of that kind.
  - A TestFX wiring table therefore needs a new hook in the pipeline.
  - To catch a stale event map, a row must change state between render and gesture.
- **Realistic saving:** a few hundred lines, not 2,600.

## 3. 06 K3-7: per-event floor, −7,000. **Count confirmed; saving overstated**

- 434 distinct event types in `events/` tests: confirmed. 21,156 / 434 ≈ 49 lines each: confirmed as arithmetic.
- The average is misleading. Literals per event: median 3, and 175 events have ≤ 2. The lines sit in a long tail.
- **Sample of 5 heavy events.** Each extra test pins something:
  - `:file/exit` (29 deftests): retired-instance and rig-write races, exit while a save is in flight. Mostly in `core_test` and `menu_file`/`menu_system`, which the report keeps.
  - `:projectors/remove` (22): orphan calibration from late writes, pin retargeting, engine stop, and blocked-area questions.
  - `:projectors/scan-complete` (14): discoverer timeout and failure, moved driver devices.
  - `:shows/set-sync`: random-edit invariant (`shows_handlers_test`).
  - `:zone-patterns/set-cue-pattern` (6): which item a pattern edits.
- **Missed:** 46 deftests (1,230 lines) in `events/` touch safety (blocked areas, coordinates, `safety_guard`). They can't go into a floor without the owner's yes, and the report doesn't subtract them.
- **Realistic saving:** about −5,000 or less. It loses race and data-loss pins.

## 4. 07 Q07-1: old-code pins, −550. **Overstated (~470) and partly refuted; not safety stage**

- **Re-measured lines (~470 net):**
  - `effects_pin_test.clj:211-459`: 223
  - `fit_guard_test.clj:344-422`: 75
  - `takes_pin_test.clj`: 64
  - `pre_takes/{show,golden}.edn`: 100
  - `model_test.clj:330-347`: 19 (−12 net as a table)
- **The pins aren't duplicates of current tests.**
  - `thin-takes-out-the-points-it-did-test` compares exactly against an independent copy over 2,000 random frames. The invariants and goldens don't do that.
  - Frame-copying phase 6 (primitive points), still Future (`plans/2026-12-04-frame-copying/00-overview.md:3,26`), rewrites these exact functions. Its earlier phases leaned on this pin ("equivalence pinned", `:129`). Deleting the pins now means phase 6 has to rebuild them.
- **takes_pin:** its render is largely covered by `rig_shows_test`, whose `timeline` show has no takes and is played through `:shows/play` (`test_support/rig_shows.clj:126`). But `pre-takes-show-normalizes-identical-test` (identity under normalize) isn't covered there.
- **Safety:** `fit_guard` isn't on AGENTS.md's safety list. It runs before projector effects and the safety zone (`fit_guard.clj` ns doc). `takes_pin` calls `routing.compose/projector-frame`, not the safety-listed `backend.multi-engine/projector-frame`. Neither touches `effects_pin`.

## 5. 06 K3-4: persistent round trips, −250. **Overstated: −80 to −120**

- The 12 cited deftests are **202 lines** in total, so −250 is impossible.
- At least 4 pin more than equality on mapped paths:
  - `:728` pins across rigs: re-pinned on open, clean, no undo.
  - `:649` unknown driver: `rig.edn` and `set-up-from-show`.
  - `:305` `#uuid` keys; a missing member resets; mute saved though live.
  - `:1029` ILDA.
- The pure-equality ones (`:192,210,331,427,492,673,692,967`, about 101 lines) become one test of about 30 lines.
