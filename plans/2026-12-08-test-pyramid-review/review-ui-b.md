# Review: lane ui-b (desc helper, applied-control per kind, lockable-controls table)

Diff `fc4caa0a..test-pyramid/ui-b`, read at the integration tree `test-pyramid/integration` @ `97dd88ac`. Line numbers are at `97dd88ac`.

**Ran:** `clj -M:mac-arm:test` with `-n` for `desc-test`, `applied-controls-test`, `grid-desc-test`, `perform-desc-test`, `toolbar-desc-test`, `vibes-desc-test` and `zone-patterns-desc-test`: 19 tests, 268 assertions, all green. kondo on the 18 changed test files: 0 errors, 0 warnings. I ran no UI namespace (the brief rules them out).

## Summary

`test-support.desc` does what its namespace says. It expands fn components on a real context and keeps exts, rendering only their `:desc` and `:refs`. Only the active tab renders (`root.clj:62-66`), so `visible?` doesn't see other tabs' nodes. Perform's rows sit in one `:v-box` (`perform.clj:220-232`), so description order is scene order. The render-only conversions assert the same facts (checked one by one; see F6 for the two differences). The per-kind TestFX tests can fail: each edit is proven to have fired, because `sends` is `[after]`, before the revert is awaited.

The lockable-controls table does fail on a newly unwrapped control, but only in limited cases:
- the control has to render in one of the table's states;
- its event has to be a map, not a fn.

It also checks only an event's type, never that the event does what it should. The visual-mode pattern window dropped out of every test. See F1–F3.

## Findings

### F1. The visual pattern window's "Follows the pattern pads" is no longer tested anywhere (should-fix, *Read*)
- **Where:**
  - `test/laser_show/views/applied_controls_test.clj:107-113`: `pattern-window` forces `:mode :numeric`.
  - The removed UI check was on `#zone-pattern-follow-pads`, the visual editor's check box (`src/laser_show/views/components/zone_pattern_editor.clj:372-385`, in `pattern-visual`).
  - The table's row `param-follow-pads-check` is a different control: the Numeric list's generic `param-check` (`parameter_controls.clj:248-255`).
- **Why it matters:**
  - `grep zone-pattern-follow-pads test` now finds nothing. Unwrapping it, or sending the wrong event type from it, fails no test.
  - The guard doesn't render `pattern-visual` either, so it can't see that control or the Moves radios.
  - as-built's table (row 1, "follow pads → row") claims coverage that isn't there.
- **Fix:** add a `check-view!` of the pattern window in visual mode (no `:chain/set-ui-mode`), with these rows:
  - `zone-pattern-follow-pads`, `true → false`, `:chain/update-param`;
  - `zone-pattern-source-picture`, `false → true`, `:chain/update-param`.

### F2. The table checks an edit's event type, not that the edit applies; the deleted "unlocked, applies once" sections were the only per-control check of that (should-fix, *Read*)
- **Where:**
  - `applied_controls_test.clj:76`, `:83`: `(= event (:event/type e))` plus `refused?`.
  - Removed: `zone_patterns_test` numeric (rate, step-on, path, ∿, type) and keyframe (period, restart-on, interp, enable) unlocked `once!` blocks, `vibes_test`'s unlocked clicks, `zone_groups_tab_test`'s unlocked toggles, and `projector_drivers_test`'s unlocked section.
- **Why it matters:**
  - A payload regression on any of these controls now passes every test. Examples: a wrong `:param-key`, or `:value` where the handler reads `:fx/event` (`param-check` sends `:fx/event`, `parameter_controls.clj:253`, while its neighbours send `:value`).
  - as-built holder (e) covers the adapter and history, not "this control's event changes this field".
- **Fix:** in `check-view!`, for each row, do three steps:
  1. `(desc/run state e)` with the lock off;
  2. re-render;
  3. assert that the same wrapped control (by id or address) now has `:value` = `edit`.

  It stays a unit test, and it restores (e) per control.

### F3. The table's reach is smaller than "every lockable control" (10-build §4), and the namespace docstring doesn't say so (should-fix, *Read*)
- **Lockable controls the table never renders:**
  - the timeline's target chips: `timeline/inspector.clj:148`, `:223`, `dialogs/timeline_cue_editor.clj:108`;
  - `show_sync/sync-segments` (`:shows/set-sync`, `show_sync.clj:31`), in the Shows table cell and the timeline inspector;
  - the step grid window: length `step_grid.clj:404-413`, row menu `:287`;
  - the visual pattern window (F1).
- **Guard only, no row:** the zones tab's map lanes, default target, past lanes, labels and rename.
- **Guard blind spots:**
  - fn change handlers (`(map? event)` at `:60`). For example `custom_param_renderers.clj:417` dispatches `:chain/update-param` from a fn.
  - cell factory `:describe`, and `:on-created` listeners.
- **Why it matters:** a new unwrapped control in any of these places fails nothing. The red check in as-built only proves the case it chose: a map event, in the rendered Vibes tab.
- **Fix:**
  - Render the timeline inspector, the timeline cue editor and the step-grid window as views.
  - In the ns docstring, name the bound (rendered states; map events only).
  - Optionally, have the guard list native value controls with a fn change prop against an allowlist of ids, so a new one has to be looked at.

### F4. The "stays" checks pass without checking anything if the settle timer is late (nit, *Read*)
- **Where:** `ui_test/applied_value_test.clj:211`, `:252`: `Thread/sleep (+ settle-ms 100)`, then a bare `is`.
- **Why it matters:** on a loaded runner, the `PauseTransition` may not have fired by 400 ms. "An edit that applies stays" and "held while pressed" then pass before the revert could arrive. The result is a false pass, not a flake. (The spinner test at `:74` already has the same pattern.)
- **Fix:** add a witness control in the same window that is left at a value that doesn't apply. `wait-for!` its revert, which proves the timer ran, then assert the others held. For the gesture slider, the witness is a second, unpressed slider.

### F5. `ext-get-env` is said to "stay as it is", but its `:desc` is rendered (nit, *Read*)
- **Where:** `desc.clj:14`, `:90` (the `(some? t)` branch renders `:desc`); `desc_test.clj:61-63`. The test's inner `:label` can't tell the two apart.
- **Why it matters:** a fn component under it would be called without its env props. No view uses `ext-get-env` today.
  - Related: `fx/ext-state` (`measured.clj:32`, on the grid tab) gets its `:desc` rendered without `:state`/`:swap-state`, i.e. the first render. That is fine, but it isn't pinned.
- **Fix:** pin both in `desc_test` with a fn component inside each, or leave `ext-get-env`'s `:desc` unrendered.

### F6. as-built over-claims in two places (nit, *Read*)
- **"Each assertion moved one for one; none was dropped"** (`as-built-ui-b.md:56`):
  - Perform's "no zone again: gone" and "none again: gone" transitions went. That is equivalent for a pure view (the initial "none" case), but say so.
  - "Another vibe" now uses `:vibe/select` instead of clicking `#vibe-chip-vibe-2`.
- **Holder (a)–(c), "for every blocked event it lists":** `:projectors/toggle-zone-group`, `:projectors/vp-toggle-zone-group`, `:projectors/update-settings` and `:vibe/rename` aren't in `structure-edits` (`events/show_lock_test.clj:67-117`).
  - They are held by `wrap-show-lock`'s generic `refuse` branch plus the row's `refused?`.
  - Add the four to `structure-edits` so the claim is literal.

### F7. The same render-a-tab line is copied into six test namespaces (nit, *Read*)
- **Where:** `(desc/render (desc/context (assoc-in state [:ui :active-tab] tab)) {:fx/type root/main-layout})` appears in:
  - `grid_desc_test` (`hint`), `perform_desc_test` (`perform`), `vibes_desc_test` (`main`), `zone_patterns_desc_test` (`main`);
  - `applied_controls_test` (`on-tab` + `main`), and inline in `toolbar_desc_test`.
- **Fix:** add `desc/tab`.

### F8. Plan scope left open (nit, *Read*)
- F10 (strings through their pure fns) isn't done.
- These F9 vars were skipped on purpose, with reasons: shows-cdj-views, cue-load, step-grid, meters.
- **Fix:** mark them open in `10-build.md` §4 ui-b (or move them to a follow-up), so the lane doesn't read as complete.

### F9. The colour picker's popup hold is untested (nit, *Read*)
- **Where:** `applied_value.clj:107-110` (`pressed?` uses `ColorPicker.isShowing`). No test shows the popup.
- **Fix:** one case in `each-control-kind`: `.show` the picker, change it, wait past settle and check that it held; `.hide`, then check that it reverts.

## Checked and fine
- Each deleted refusal (verify-a F3 §4's must-keep items: the rebind, Combine open, the menu item re-opened, the radio re-click, the pad press, the label click, per-character typing) is still in its UI test.
- For each table row, the src change that fails it:
  - unwrap it in its view (the row and the guard);
  - drop its type from `blocked-events`, or `"keyframe"`/`"modulator"`/`"chain"` from `chain-edit-namespaces`;
  - change its `:on-change` event type.
- The per-kind cases fail on any missing `native-property` branch: `attach!` throws at create.
- Today no native control in `src/laser_show/views` sends a blocked event map unwrapped (grep).
- No session or runtime state is added (tests only).

Verdict: ship after fixes (F1–F3)
