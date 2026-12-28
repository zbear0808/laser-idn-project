# 07: diff review, UI tests, views, subs, css, status

**Status:** Done (2026-12-28): fix first   **Last verified against:** a81e778e8 (lane commit 5789150fa)

Breaks were made in a scratch copy of a81e778e8, never in the worktree. *Ran* means the break was made and the named suites ran.

## Findings

### 1. should-fix: a mount failure can now pass silently. *Ran*
- **Where:** `ui_test/fixtures_test.clj`, deleted `a-mount-that-throws-is-an-error-of-its-test-test` (F9). It guards `skip-unmounted`, `ui_test/fixtures.clj:165`.
- **Lost:** with the "Its app didn't mount" report removed, `fixtures-test` and `testfx-test` stay green (3 tests, 0 failures). The old file goes red (2 failures). With every mount also throwing, `toolbar-test` prints "Ran 0 tests, 0 failures" and exits 0.
- **Why it matters:** F9 says a broken helper fails its users. This one doesn't, so by AGENTS.md § Testing it earns its test.
- **Fix:** restore that deftest, its `laser-show.app` require and its line of the ns docstring.

### 2. should-fix: Insert Silence and Delete Time have no test above the model. *Ran*
- **Where:** `ui_test/timeline_automation_test.clj`, deleted `time-commands-move-the-master-lane-test` (F8). `timeline/region_test.clj:239` stays, but it calls `model/apply-op`, not the handlers or keys.
- **Lost:** in `events/handlers/timeline/region.clj`, `handle-insert-silence` with duration 0.0 and `handle-delete-time` with an empty span: all `timeline` unit tests (553) and UI tests (109) stay green for both. The old test goes red.
- **Also:** no test names either event or their keys (*Read*).
- **Fix:** two rows in `on-key-table-test` (`canvas_input_test.clj:59`): Shortcut+I and Shift+Shortcut+Backspace. One handler test that sends both events with a time selection and checks the clip's start.

### 3. should-fix: an effects cell can show the cue cell's ⚡ and LEARN. *Ran*
- **Where:** `views/components/grid_tab_test.clj`, shrunk by F3.
- **Lost:** in `effects-cell` (`grid_cell.clj`), reading `:trigger-cue` instead of `:trigger-effect` for `has-trigger?` and `learning?`: `grid-tab-test` and `grid-test` stay green. The old test goes red.
- **Fix:** put back two walk rows: the last key moved to the effects cell at the same place, and that cell's learn.

### 4. nit: an empty Export submenu goes unnoticed. *Ran*
- **Where:** `ui_test/export_test.clj`, deleted `no-exporter-no-menu-test` (F4).
- **Lost:** `export_menu.clj` always returning the submenu leaves the view tests and `export-test` green.
- **Fix:** a pure check that `export-menu/menu-items` is `[]` with no exporters.

### 5. nit: a nil canvas `:id` goes unnoticed. *Ran*
- **Where:** deleted `canvas_interaction_desc_test.clj` (F4 calls it "an unset key is unset").
- **Lost:** always setting `:id` leaves the view tests, `compact-editors-test` and the dev-validate gallery green, though cljfx.dev's spec rejects a nil `:id`. Only a dev REPL with validation breaks.
- **Fix:** restore the first `testing` block, or accept the loss.

### 6. nit: one new assertion can't fail. *Ran*
- **Where:** `views/applied_controls_test.clj`, `reroute-window-test`, the `unwrapped-refused` check. The window renders none of the native controls it scans for.
- The rest of the test, + Add refused and then applied, is real.
- **Fix:** drop that line.

### 7. nit: leftovers. *Read*
- `ui/start-test-drag!` (`testfx.clj:598`) has no caller.
- Docstrings that describe cut tests: `preset_param_editor_test.clj:2`, `calibration_editor_test.clj:2`, `timeline_automation_test.clj:2` ("the time commands"), `grid_test.clj:2` (says `grid-tab-test` holds LEARN, ⚡ and the trigger items).

## Checked and held

- F2: dropping the column targets turns `audience-indicators-follow-routing-edits-test` red. *Ran*
- F3, meters: a whole-map read turns `vibe-meters-read-the-cues-of-the-vibe-that-plays-test` red. *Ran*
- F4: the Reroute rows were added first; letting zone effects into the browser turns `browser-items-omits-reroute-test` red. *Ran*
- F3, Clear: a nil target turns `cell-learn-and-trigger-badges-follow-the-target-test` red. *Ran*
- F12, the Effects Chain row: a handler that stores no name turns `dialogs_test.clj:452` `a-chain-name-typed-then-clicked-away-is-kept-test` red. *Ran*
- F11, the preset colour: the picker sending the wrong event turns `every-branch-is-sent-test` (`routing_contract_test.clj`) red, though no UI test does. `cue_chain_handlers_test.clj:288` holds the handler. *Ran*
- F5 and F6: the Reroute row and the three tone classes were added. *Read*
- kondo on the area: 0 errors, 0 warnings. The 11 changed unit namespaces pass (88 tests). *Ran*

## Verdict

**Fix first:** findings 1 to 3. The nits can go with them or be left.
