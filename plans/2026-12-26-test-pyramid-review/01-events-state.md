# Test review 01: `events/` and `state/`

**Status:** Review (2026-12-26)   **Last verified against:** 1bee69153

*Ran* = in a scratch copy (`git archive HEAD`) I deleted the tests, checked that the other tests of those namespaces pass (797 tests, 0 failures), then broke the src and saw a remaining test go red. *Read* = by reading only. Line counts are the forms' own lines (a script over the top-level forms), without the blank line after each.

## 1. Summary

- **Read:** 76 files, 29,785 lines, 1,380 tests, 10.6 s of CI. About 85 % of the lines read in full; the rest by test name and candidate row (`rekordbox_import`, `ilda`, `rig_autosave`, `rig_store`, `recovery_store`, `addons`, `safety_guard`, most of `rig_handlers`, the safety part of `show_lock`, about 680 lines of `projector_handlers`).
- **Could go:** about **1,750 lines net, 6 %** of the area, and under 0.2 s. No src guard goes with them.
- **About 1,150 of those lines are proved by a mutation** (§ 2, *Ran*).
- **The month isn't the main cause here.** The area grew by 5,481 net lines since `994474552` (+15,688, -10,207). By `git blame`, of the 1,561 lines I could date, 39 % (607) were written after 2026-11-25 and 61 % before. Most of the month's growth is the first test of a new feature (recording, timeline automation, file browser, settings, recovery, one at a time) and should stay.
- **Pyramid:** nothing to convert for time. The top 25 rows hold 6 of the 10.6 s: walks, the routing contract, and real file or timer waits.
- **Rare failures since `ecb965d73`:** 44 new tests, none rare with minor harm.

## 2. Findings, largest first

| # | Where | Lines | Kind | Verdict | How | Conf. |
|---|---|---|---|---|---|---|
| 1 | persistent | 228 | restates, layers, legacy | delete, fold | part *Ran* | Med |
| 2 | undoable / unsaved policy | 207 | one rule, 4 layers | fold into the table | *Ran* | High |
| 3 | timing, Link, tap tempo | 154 | layers | delete | part *Ran* | High |
| 4 | keyframe handlers | 148 | layers | delete | *Ran* | High |
| 5 | addressing pin | 103 | landed-refactor pin | delete the file | *Ran* | Med |
| 6 | modulator save and reopen | 96 | long-path regression | delete | *Ran* | High |
| 7 | event types are routed | 80 | table checked by hand | convert | *Ran* | High |
| 8 | grid press and clear | 79 | layers | delete | *Ran* | High |
| 9 | shows transport | 76 | near-copies | delete | *Ran* | High |
| 10 | enable-all, projector defaults | 74 | layers | delete | *Ran* | High |
| 11 | show lock, one event per test | 64 | per caller | fold | *Read* | High |
| 12 | Edit menu | 56 | layers | delete | *Ran* | High |
| 13 | timeline ops via the handler | 56 | layers | delete | part *Ran* | Med |
| 14 | cue chain | 54 | restates, layers | delete | *Ran* | High |
| 15 | small ones | 54 | mixed | delete | *Read* | Med |
| 16 | one-at-a-time pin | 52 | landed-refactor pin | delete | *Ran* | High |
| 17 | lock on a reordered effect | 40 | near-copies | one table | *Read* | Med |
| 18 | list setters | 38 | per caller | one table | *Read* | Low |
| 19 | trigger holds | 37 | layers | delete | part *Ran* | Med |
| 20 | unsaved-changes question | 33 | per caller | one table | *Read* | Med |
| 21 | New and Open, handler layer | 25 | layers | shrink | *Read* | Low |

**1. `state/persistent_test.clj` (228).**
- *Restates the code* (90): `test-file-structure` :87 (6), `test-persistence-mapping` :94 (22), `show-config-keys-pin-test` :186 (4) and `test-obsolete-domains-removed` :271 (6, absence) are held by `document-paths-test/project-zip-mapping-test`, which states the whole mapping as one literal. *Ran*: `:shows` unsaved, red there. `recorded-show-holds-the-record-keys-test` :360 and `-replay-shapes-test` :382 (38) test a checked-in fixture, and that a doc contains five strings. `default-show-fills-the-grid-test` :1059: keep the structure (a cue on every pad, vibes name cells that exist), drop the 32 literal names (-14).
- *Already checked by another round trip* (70): `test-save-project` :117 (37) by `a-filled-show-round-trips-test`. *Ran*: BPM left out of the zip, red in 7 places. `rig-is-saved-with-the-hardware-test` :254 (16) by `open-keeps-the-rig`, `new-project-keeps-the-rig` and `save-still-writes-the-rig-copy`. `new-keeps-the-rig-and-its-groups-test` :1098 (7) by the last two `new-project-*` tests. `takes-shown-is-saved-test` :400 (10) by `recorded-show-round-trips-test`, which compares the whole show.
- *One reset per test* (-27): `session-reset-clears-the-vibes-tab-selection` :494, `-the-calibration-editors-ui-state` :504, `-ends-learning` :512, `-the-zone-step-count` :736 and `zone-step-presses-are-not-saved` :731 become one table, [path, busy value] × New and Open. Keep the BLACKOUT and test-pattern ones as they are (light).
- *Files this build never writes* (41): `a-file-without-targets-has-none` :201, `a-file-without-vibes-gets-the-default-vibes` :435, "without the library" in `shows-survive-save-and-load` :316, "a file without the key" in `opened-columns-keeps-only-columns` :223, and `menu-file-handlers-test/project-loaded-fills-missing-config-defaults-test` :221. AGENTS.md § No Users Yet. `corrupt-open-keeps-current-show-test` still opens a show with only `content.edn`. **Med**: the owner may want hand-made files to open.

**2. What is undoable and what is unsaved (207).** `document-paths-test/undoable-and-unsaved-test` states the policy as 17 rows. The same rule is asserted again in `history-test` (rig :58, :70, :101; show :83; policies :115, :134; machine :171; vibes :459; zone step :494; column targets :470, shrink to the restore half) and through the pipeline in `history-handlers-test` (BPM :115, effect toggle :129, preview :149, runtime :109, track mute :755, :771, live :712, transport :790, prefs :800, shows transport :968). `history-walk-test` also checks that BPM, effect toggles, track mute and transport leave the stacks alone.
*Ran*: rig edits unsaved; BPM, effect on/off, track mute and prefs undoable. All five red in the table, `history-test`'s restore tests or the walk. **First** add rows to the table: `[:config :input :trigger-map]`, an item's `:collapsed?`, a track's `:muted?`. Keep `folder-collapse-is-not-undoable-test` or make it that row.

**3. `events/timing_handlers_test.clj`, `timing_handlers_link_test.clj` (154).**
- `play-is-refused-during-estop` :222, `play-after-blackout-ends-it` :233, `stop-turns-the-test-pattern-and-identify-off` :240, `the-pipeline-keeps-estop-dark` :247 (45): rows r09, r20, r01 and r11 of `dark-contract-test`, twice each since every row also runs with one-at-a-time columns. *Ran*: four mutations, one per rule, red in the contract each time.
- `global-clock-smooth-decay-test` :407 (13) calls `cue-timing`, no handler; `cue-timing-test` :116 has it. *Read*.
- `timing-tap-tempo-test` :38 and `tap-history-keeps-the-last-5-test` :87 (59, keep 15): the series rules are `tap-tempo-test`'s. Keep "two taps set the BPM in the same state, one tap doesn't". *Read*.
- Link: sync enable :17, connected :34, disconnected :44, BPM :100, `test-link-settings-workflow` :154 (52): `carabiner-connected-is-plain-status` (*Ran*), `steady-link-bpm-applies-on-sync-enable`, and `settings-autosave-test`'s switch table. **Keep `test-toggle-link-sync-disable` :25**: a toggle that only turns on passes everything else (*Ran*, green).

**4. `events/keyframe_handlers_test.clj` (148).** Each `handle-*` fn is tested, then its event through `handle`, then the same again in newer tables. Delete `handle-dispatch-test` :526 (83), `handle-dispatch-set-interpolation` :644 (14), `handle-set-interpolation` :610 (17), `handle-add-keyframe-with-interpolation` :628 (7), `create-default-keyframes-with-interpolation` :636 (7), `clamp-position-test` :65 (8, a private var), `handle-update-keyframe-param` :244 (13). Stays: `keyframe-control-payloads-…`, `update-param-commits-only-numbers…`, `undo-and-redo-select-…`, `move-by-value`, and `cue-chain-handlers-test/item-effect-edits-find-their-effect` for toggle.
*Ran*: wrong frame written (two), toggle, delete and move routes gone: all red. The default frames' `:linear` was **not** caught: add that one assertion to `handle-toggle-enabled-test`.

**5. `events/grid_addressing_test.clj` (103, whole file).** Recorded as P0 of the grid-addressing refactor, so its helper reads both the old and the new key shapes. `state/grid-test` now holds every rule: a move edits only the layout, a playing cue keeps its run, a delete lets go of the binding, the pool and the run. Effect bindings: `effects-handlers-test/move-onto-a-filled-cell…`. *Ran*: a move that drops the bindings, red in three places. **Med**, because the rare-failure audit folded a copy into this file (04, line 136). Milder: keep the first and last tests (17 lines).

**6. `events/modulator_handlers_test.clj` (96).** `typed-numbers-save-and-reopen` :249 (40) and `field-patches-save-and-reopen` :290 (42) save a zip to check that a number was stored. `update-static-value-commits-only-a-number` and `history-handlers-test/typed-number-is-one-undo-step` and `modulator-field-undo-boundaries` hold it. *Ran*: an ActionEvent stored, 8 failures; text stored, 11. `test-build-square-modulator` :368 and `-random-` :376 (14) restate the registry's defaults.

**7. "Every named event is routed" (80).** `history-labels-name-real-events` (:328 and its fixtures, 38 of 53 lines counted), `show-lock-test/blocked-events-name-real-events` :386 (first half, and `grid-press-events`), `vibes-test/edit-events-return-state-without-arguments` :444, and `shows-handlers-test` `bare-events-…` :338, `table-events-…` :566, `transport-events-are-routed` :989 (22) build a state per event, call the handler, and accept a throw. **Convert:** one 10-line test in `routing-contract-test`: every key of `event-descriptions`, `history-excluded-events` and `blocked-events` is in `a-branches`. *Ran*: written, green on HEAD, red for a label no handler has. The docstring of `event-descriptions` (`handlers/history.clj:205`) names the old test. Keep "every labelled vibe edit is refused under the lock".

**8. Grid press and clear (79).** `grid-handlers-test` `handle-grid-trigger-cell-with-content` :143, `-empty` :168, `trigger-cell-plays-the-cue-there-now` :187 with two helpers (56): `grid-trigger-test/grid-trigger-cell-test` and `history-handlers-test/grid-press-keeps-document-history`. `grid-trigger-test` `grid-cell-clear-removes-triggers` :150, `effects-cell-clear-…` :164 (23): `grid-test/delete-lets-go-of-every-name`, and the effects move test. *Ran*: three mutations, red.

**9. `events/shows_handlers_test.clj` (76).** `play-replaces-previous-manual-show` :831 is `play-rules-test` :242 again, from two steps of one plan on one day; keep its last block (a pad's show stays, 5 lines). Also the first block of `play-refused-while-following-timecode` :859 (9), `play-after-stop-plays-alone` :924 (12), `info-bpm-and-tc-start-edits` :501 (`edit-lifecycle-test`), `set-sync-from-row-uses-selection` :996 (`set-sync-test`, `from-row-uses-selection`). *Ran*: Play leaves the old show on; a start keeps held cues; set-sync ignores the row. All red.

**10. `events/projector_handlers_test.clj` (74).** Both `…-enable-all-by-ip-…-refresh-…` tests :382, :420 with their fixtures (57): `output-sync-test` has the event streaming, stopped and with no match. *Ran*: three mutations, red. `new-projectors-default-to-25k` :363 (3) and the second half of `handle-projectors-add-effect` :198 (14) repeat their neighbours.

**11. `events/show_lock_test.clj` (64).** `locked-blocks-structure-edits-test` is a table of 46 events. Driver config :686, add form :700, enable device :743, steps :757 and set-sync :1007 (78) are five more rows with their own setup.

**12. `events/menu_handlers_test.clj` (56).** Copy :35, :46, :71, paste :82, :94, clear :103: rows of `edit-cell-commands-test` :123. *Ran*: three mutations, red. `copy-fallback-skips-show-keys` stays.

**13. `events/timeline_handlers_test.clj` (56).** `trim-ops-keep-the-other-edge` :363 (`model-test`'s trim tests; *Ran*), `set-clip-track-op` :171 (`model-test` :1017), `add-effect-looks-up-definition` :788 (`add-effect-to-track`; *Ran*), `set-snap-uses-fx-event-false` :205. For the last, first add "the checkbox's false turns the magnet off" to `set-snap-from-the-combo`: nothing else holds it (*Ran*, green). **Move, don't delete:** `automation-mode-and-shape-and-curve` :1677 and `clip-modulation-op` :1691 call `automation` and `model` directly, and are the only unit tests of `:insert-shape`, `:curve` and `:set-clip-modulation`.

**14. `events/cue_chain_handlers_test.clj` (54).** `list-editor-component-rendering-test` :497 (16) builds a map and checks that it is that map: no src change can fail it. Spatial params centre :101 and multiple :115 (38): `calibration-edits-find-their-effect`. *Ran*: y not written, red.

**15. Small ones (54, *Read*).** `menu-handlers` `export-and-check-for-updates-are-gone` :192 (absence); `history-handlers` `safety-events-have-undo-labels` :905 (a map's literals; two are asserted through real edits at :914); `menu-file` `open-missing-file-keeps-state` :245 (`corrupt-open-…`); `menu-system` `exit-handler` :26 and `exit-effect-is-registered` :30; `core` `fallback-runs-every-effect` :280 (`exit-effect-calls-the-registered-exit-fn`); `step-grid` `a-paste-asks-the-os-clipboard-for-its-own-cue` :413 (:351 has it, but for its last row); `list` `empty-component-state` :276.

**16. `events/one_at_a_time_test.clj` (52).** `a-plain-column-layers-test` :92 and its four private helpers are P0's pin through the real router. `o13` states the rule, `o06` the inputs, `trigger-walk-test` I-5 the invariant; `o01` is in `o02`. *Ran*: every column one at a time, `o13` and `o16` red.

**17. `show-lock-test` :847, :884, :906 (102 to about 60).** Three "lock classifies the reordered effect" tests with one body over different events.

**18. `list-handlers-test` (63 to 25).** Start and cancel rename, set and clear the drop target, and two start-drag tests: one lifecycle each.

**19. `handlers/triggers_test.clj` (37).** `new-or-open-forgets-previous-shows-keyboard-activations` :137 is in `new-or-open-retires-every-hold` :591 (*Ran*). `keyboard-release-balances-a-momentary-cue-press` :110 and `trigger-release-removes-held-input` :53 are in the four-source tables :434 and :687 (*Read*).

**20. The unsaved-changes question (55 to 22).** New, Open and Exit (`menu-file` :521 to :538), Open Recent :65, :79 and Open Example :33, :46 each test the one guard and the one recording wait. One table of events × {dirty, forced, recording}.

**21. `menu-file-handlers-test` :166, :370 (-25).** The document half repeats `persistent-test`'s New and Open tests. Keep the runtime state, the engines and the wiring.

**Earlier findings (`05-test-debt.md`, F10):** K3-4 (persistent round trips) is **half fixed** (`aaa947043` made one filled show; the older ones above were left). K2-1 (private event runners) is **mostly fixed**: 20 `events/` files use `pipeline/run-event`, 8 still have their own `run`. K3-1 (a handler contract table) is **open** in part: finding 7. F11: 61 `with-redefs` in this area.

## 3. Keeps that look like bloat

- `dark_contract_test` (531): the one place that says what each stop control does. It is why finding 3's copies can go.
- `trigger_walk_test` (879), `history_walk_test` (393), `invariant-holds-after-random-edits-test`: walks.
- `projector_handlers_test` :846 to :1260, `show_lock_test` :446 to :684, `history_handlers_test` :818 to :1074, `a-forged-safety-question-…`: safety zones and their questions.
- `*-find-their-*` tests and `field-patches-use-stored-config`: folded and judged in the 2026-12-23 audit.
- `routing_contract_test` (1.7 s): reads all of `src/`; finding 7 leans on it.
- `audience_rig_test` and its golden (136 lines with the data): a landed-refactor pin too, but it says which lasers count as the audience. An owner question, not a cut.
- `recovery_store_test`, `rig_store_test` (1.9 s): real waits, already cut to 0.1 to 0.4 s.
- `core-test/slow-discoverer-times-out-test` (0.4 s): two real 200 ms deadlines; 50 ms would do.
- `grid-handlers-test` and `effects-handlers-test`'s file save, load and example twins: src has the code twice (`handlers/grid.clj:130`, `handlers/effects.clj:90`), so both are needed until it is shared.
- `a-new-show-drops-what-the-browser-was-starting`, `play-on-the-lasers-is-refused-in-the-dark` (new): a narrow window, but the harm is light.
- `a-step-is-one-undo-step` tests (20 by name): each pins its own label and grouping; only the policy half is shared.

## 4. Causes

| Kind | Lines | Share | Findings |
|---|---|---|---|
| The same rule again at another layer | about 1,000 | 57 % | 2, 3, 4, 8, 10, 12, 13, 19, 21, parts of 1, 14, 15 |
| One rule tested once per caller, near-copies | about 280 | 16 % | 9, 11, 17, 18, 20, part of 1 |
| Pins of a refactor that landed | 155 | 9 % | 5, 16 |
| Restates the code, or can't fail | about 105 | 6 % | parts of 1, 14 |
| A bug's regression through the longest path | 96 | 5 % | 6 |
| A table's keys checked by calling handlers | 80 | 5 % | 7 |
| Files no build writes | 41 | 2 % | part of 1 |

**The same rule at another layer.**
- *Who:* `d55f24a0e` (rig changes save themselves) added its policy tests to `history-test` ten days after `c46dcbd0e` had put the policy in a table. `cfb936218` (E-STOP with no hold) added r11 to the dark contract **and** `the-pipeline-keeps-estop-dark-test` to the timing tests, in one commit. `e4b31e13a` (January) tested each keyframe fn, then each event.
- *Why:* the planning guide's rule 10 has a plan name its acceptance tests, and rule 7 turns every example and invariant into one. Nothing asks what already holds the rule. AGENTS.md § Testing says what to add and never what to extend or remove.
- *Rule:* "Before you add a test, grep for the test that would fail for the same src change; add a row there, and don't assert the rule again at a second layer beyond one wiring check."

**Once per caller.**
- *Who:* `bc594a954` and `410119565`, steps S2 and S5 of one plan, both on 2026-11-25, wrote the Play rules twice. `5a9a41c2f` and `4b2236811` each added a lock test beside the 46-row table.
- *Why:* each plan phase lists its own test vars, so a new var is the deliverable, not a row.
- *Rule:* "A new event under an existing rule (the show lock, undo, the unsaved-changes question, a session reset) is a new row in that rule's table, not a new `deftest`."

**Landed pins.**
- *Who:* `eb69669d7` "pins … (grid-addressing P0)", `d69046715` "One at a time P0: pin today's layering". Each message says the pin is for the next phases.
- *Why:* AGENTS.md § No Users Yet calls a golden "a good pin", and no rule says when it goes. 33 of the 629 commits since 2026-11-25 that touch this area say "pin".
- *Rule:* "A pin written for a refactor is deleted in the refactor's last phase, unless it is the only test of its rule; the plan's last phase names it."

**A regression through the longest path.** `225daa59a` and `2e5703af1` fixed the ActionEvent bug and tested it at the handler, in history and through a saved zip. The planning guide's Tier 0 asks for "the failing test first", and the first failing test was the symptom's. *Rule:* "Once the cause is fixed, keep the regression test at the fn that was wrong, and drop the one that reproduced the symptom."

**A table's keys checked by calling handlers.** `38f92ad70` says so in its test: "the history-label test calls every labelled event with none", so each new domain needed a test that bare events return a state. The routing contract came later and nobody went back. *Rule:* none would have helped at the time; the rule for landed pins, read as "a new contract test deletes what it replaces", would have since.

**Restates the code.** Half is from January (`d88bfc139`) and October (`db60858bd`), before the present rules. AGENTS.md's reviewer role already asks "name the source change that would make it fail"; the author isn't asked. *Rule:* move that line into AGENTS.md § Testing.

**Files no build writes.** `dcd6515ba` ("tests say what they pin today") renamed legacy tests when the readers went instead of deleting them. The rule exists (§ No Users Yet). None needed.

**Where no rule would help:** most of the area's growth. The files that are new since `994474552` (recording, the browser, settings, recovery, the dark contract, the walks) hold most of it (7,224 lines), and lose only findings 5, 16 and part of 20.
