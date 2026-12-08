# Verify A: 01-ui-tests F1, F2, F3

Verifier: reviewer agent. Code read at `test-pyramid-review/review` (code at base 8045f8f9; plans commits on top). Times from `test-results/ci-times/` (CI run 48007269405). I ran no test: every check below is *Read* (code, git history, the time files, greps).

## F1. Detail-panel resize: 80 one-pixel robot steps — **confirmed-with-corrections**

Checked:
- `test/laser_show/ui_test/timeline_editor_test.clj:532-535` `drag-detail-up!` calls `ui/drag-by! … {:steps px}`; both callers drag 80 px (`:540`, `:559`). Both tests are `^:os-specific` (`:537`, `:554`).
- `testfx.clj:578-595` `drag-by!` runs `sync-fx!` (`WaitForAsyncUtils/waitForFxEvents`, `:75-78`) after each `moveBy`: 80 round trips per drag. Confirmed.
- `git show 70e049ef` has the deleted docstring, word for word: "1 px steps: in headless mode a bigger step jumps off the 5 px strip and the rest of the drag is lost." The strip is 5 px (`css/timeline.clj:169-171`).
- Times match exactly: reopen 6.684 Linux / 7.187 Win / 21.056 mac; cell-switch 6.797 / 7.317 / 34.856. These are the two slowest tests in the macOS run (634.1 s over 191 tests).

Is `ui/fire-drag!` usable on `#timeline-detail-resize`? **Yes, as far as reading can tell.**
- The handle is a plain `:region` (`timeline_editor.clj:853-866`) with `:on-mouse-pressed`, `:on-mouse-dragged` and `:on-mouse-released` handlers. They read only `.getScreenY` through the global `detail-drag` atom. They don't check the button or the pick target.
- `fire-drag!` (`testfx.clj:597-618`) fires all three events at the node itself. `fire-mouse-at!` (`:407-419`) sets the screen Y from `localToScreen`, which it recomputes from the scene point on each fire. So the deltas stay right while the node moves up during the preview.
- It already drags small handles 80 px in 4 steps: `projectors_layout_test.clj:233` (`fire-drag! (divider) 0 80 :hold? true`) and `grid_test.clj:381`.
- A probe is still owed, as F1 says. I didn't run one.

Corrections:
1. **The fallback is wrong.** "`drag-by!` with about 8 steps" means 10 px a step, which leaves the 5 px strip: the failure the docstring names. The strip moves up with the cursor, and the press is at y = 2. So a robot drag that stays on the strip needs steps of ≤ 2 px, and the shorter route is a shorter drag (for example 20 px in 10 steps), not fewer steps.
2. **The held test needs a code change.** `timeline-detail-height-survives-reopen` holds the drag and then calls `ui/release! robot`. With `fire-drag! … :hold? true`, it has to call the returned release fn instead, since the robot never pressed.
3. **One small piece of coverage goes.** Fired events skip hit-testing, so "the 5 px strip is the node under the mouse" is no longer checked. Headless glass isn't the OS anyway, so this is minor.
4. **The macOS saving is an upper bound, unverified.** The cell-switch test's 34.9 s also includes `switch-show!`, a zoom and a reopen. Linux ~10 s and Windows ~11 s are plausible: the cheapest `timeline-editor-test` tests take 0.2–2.4 s.

## F2. `intra-cell-motion-dispatches-nothing-test`: 100 motions — **confirmed-with-corrections**

Checked:
- `step_grid_test.clj:309-336`, with the loop at `:320`. `fire-grid!` (`:99-102`) fires one event and then calls `sync-fx!`. Note: the report cites `:94-97`.
- The decision is `step_grid.clj:145-154` `body-dragged!`: `body-cell` → `step-grid/cell-at` → `(not= at last-cell)`. `cell-at` is unit-tested (`test/laser_show/routing/step_grid_test.clj:220-231`).
- Time: 4.717 Linux and 5.136 Windows. The other `step-grid-test` tests take 0.5–1.6 s, so ~3.3–3.5 s saved is right. The test isn't os-specific, so there's no macOS saving.

Corrections:
1. **The loop produces 63 offsets, not 9.** dx = `(mod i 9)-4` and dy = `(mod i 7)-3`, so 100 iterations produce 63 distinct (dx, dy) pairs. Every one is at most 4 px from the centre of a 22×26 cell (`step_grid.clj:37-38`), so none tests a cell edge. All are the same case under `cell-at`, and 1–3 motions prove as much as 9.
2. **The extraction is feasible but thin.** `(paint-event capture at)` would be a pure `not=` plus an `assoc`. `update-capture!` stays in the shell. Its unit test adds little over `cell-at-test`, so shrinking the loop alone gets nearly all of the saving.

## F3. The show-lock refusal family — **confirmed-with-corrections** (mechanism partly misstated; saving overstated)

Checked:
- All 12 `file:line`s name the tests claimed. Times sum to 35.46 s Linux and 37.59 s Windows. None is `^:os-specific`, either the test or its namespace.
- The lock's pure rules are well covered in `show_lock_test.clj`:
  - `:126` covers the `structure-edits` list, `:295` checks that `blocked-events` are routed, and `:656`, `:742`, `:802` cover `pattern-edit?` with "Zone pattern edit refused".
  - `:586` covers the driver config, and `:891` covers set-sync.
  - So (a), (b) and (c) hold for the show-lock tests.

Corrections:
1. **Two tests aren't show-lock refusals.** `timeline_editor_test.clj:971` (MTC "needs a BPM") and `shows_tab_test.clj:345` ("overlaps") are refused by their handlers. Their rules are in `shows_handlers_test.clj:623-743`, not `show_lock_test`. Both go through `show_sync/sync-segments` (`timeline/inspector.clj:248`, `show_table.clj:360`), which is an `applied-control` on toggle buttons.
2. **(d) is two mechanisms, not one.** Several text-field refusals go through `commit-field` and its own `show-applied-later!` (`commit_field.clj:43-70`), not `applied-control`. Examples: the driver port (`driver_fields.clj:66`, `projector_drivers_test:393`) and the vibe name (`vibes_test:526`). Only `projectors.clj:180` uses `applied-control :property :text`. `commit-field` has no direct test at all. The adapter tests must cover it too.
3. **The control-kind list is incomplete.** `applied-control` also handles ToggleButton, RadioMenuItem, ChoiceBox and ColorPicker. It also has a `gesture/slider` path with no `:on-change`, which `pressed?` holds; the `ui/slide!` cases use it.
4. **The tests prove facts the adapter test wouldn't.** These must stay:
   - rebinding to another laser before the settle (`rig_strip:465`, the `:address` path);
   - a Combine menu staying open (`zones:615`);
   - a context-menu check item re-opened (`zone_patterns:522`);
   - a radio re-click sending nothing, and a pad press going through the lock (`:495`, `:526`);
   - a label click on a row (`zone_groups:148`);
   - per-character typing (`rig_strip:448`).

   So "one refusal each" understates what has to remain. ~15–20 s saved is more realistic than ~25 s (unverified estimate).
5. **"`Thread/sleep 400`, 13 sites" is wrong.** The whole test tree has 9, and 5 of them are in F3 tests (timeline 2, shows_tab 2, projector_drivers 1).

The desc-table (step 2) is feasible once F9's walker exists. The menus are descriptions (`zone_map_pads.clj:82-93` `:context-menu`, `target_control.clj:146` `:custom-menu-item` `:content`).
