# 04 · Timeline and Shows: UI consolidation review

**Base:** 4e9fd7bd · **Scope:** `views/components/visual_editors/timeline_editor.clj`, `visual_editors/timeline/*` (11 files), `views/tabs/shows.clj`, `views/dialogs/timeline_cue_editor.clj`, `views/dialogs/rekordbox_import.clj`, `views/components/now_playing.clj`, `views/components/clock_view.clj`, `css/timeline.clj`, `subs/timeline.clj`, `subs/shows.clj` (5,512 lines). Paths are under `src/laser_show/`. I read every file in scope. No code was run apart from `rg`/`grep` and one `callgraph callers`.

## 1. Summary

The timeline stack already reuses the shared parts that matter: the lane canvas runs on 03's `ci/interactive-canvas`, the clock widgets share `clock-view/ext-clock-redraw`, sync and nudges share `show_sync.clj`, and the inspector's fields use `commit-field`. What's left is small copies of the same widget shapes, mostly inside `timeline/header.clj` and across the four timecode/CDJ "chips". Only two of these copies are bugs: the toolbar's chase tooltip says "MIDI timecode" even when the source is LTC, and the track-header rename field never takes focus or commits on blur. The verified saving with no owner decision is **about 150 src lines** (T-1…T-12). Two owner questions are worth another **~280 src lines**: the toolbar's overflow menu, which is the halve review's Q02-11, still unanswered, and the duplicate Add Track button. Of the earlier findings, F12 is fixed, F11 and F15 are partly fixed, and F10 is still open.

### Status of earlier findings in scope (at 4e9fd7bd)

| Finding | Status | Evidence |
|---|---|---|
| 12-07 F10 icon buttons | **Open** | `timeline/toolbar.clj:104` `icon-button`, `now_playing.clj:101` `icon-button`, `timeline/device_chain.clj:28` `card-button`; 15 `"tl-icon-button"` sites (*Ran* `grep`) → T-2 |
| 12-07 F11 MTC chip | **Partly fixed** | `subs.timeline/timecode-chip` (`subs/timeline.clj:151`) now feeds both chips, but the views are still two copies (`tabs/shows.clj:58-65`, `timeline/toolbar.clj:135-142`) and so are the CSS families (`css/shows.clj:73-86` = `css/timeline.clj:65-77`) → T-1 |
| 12-07 F12 inspector `timing-grid` | **Fixed** | `clip-section` calls `(timing-grid show-id clip "Length")` (`timeline/inspector.clj`, in `clip-section`) |
| 12-07 F15 rename fields | **Partly fixed** | the track and take rename now share the private `rename-field` (`timeline/header.clj:144`), but it still isn't `inline_edit`'s field, and its behaviour differs from it → T-4 |
| 12-07 §4 `apply-op!`/`op-event` pairs | **Open** (left on purpose then) | `header.clj:27`, `:54`; `inspector.clj:25-29`; `device_chain.clj:22`. T-10 only removes the header's closures |
| halve Q02-11 tuck-bar overflow | **Unanswered** | → T-13 |

## 2. Findings

### T-1. Four "chase chips" across two CSS families · Med · ~28 src · *Read*
- **Copies:**
  - The timecode chip: `tabs/shows.clj:58-65` (`shows-mtc-chip`, classes `shows-tc-chip shows-tc-<state>`) and `timeline/toolbar.clj:135-142` (`timeline-mtc-chip`, `tl-mtc-chip tl-mtc-<state>`). They are byte-identical except the id and the class prefix.
  - Fixed "running" chips: `now_playing.clj:139-145` (TC), `:146-155` (CDJ n), `show_table.clj:287-291` (the `chip` fn: TC / CDJ / CDJ n).
  - The CSS: `css/shows.clj:73-86` is the same 14 lines as `css/timeline.clj:65-77`.
- **Fix:**
  - Make the toolbar's `mtc-chip` public as `timecode-chip [{:keys [fx/context id]}]`, and delete `shows.clj`'s copy.
  - Add `(chip {:keys [id text tooltip state visible]})`, returning a label with `["label" "tl-mtc-chip" (str "tl-mtc-" (name state))]`, for now_playing's two chips and show_table's status chip.
  - Delete `.shows-tc-chip*`. Keep the `tl-mtc-*` family, because `timeline_editor_test.clj:514` asserts `tl-mtc-running`.
  - Home: `show_sync.clj`, which `now_playing`, `inspector` and `show_table` already require, or the `text.clj`/`buttons.clj` home from T-2.
- **Saves:** −8 (shows.clj), −6 (now_playing), −2 (show_table), −14 CSS ≈ **28**.
- **Risk:** low. The ids stay. Pinned by `timeline-editor-test` (`#timeline-mtc-chip`), `timeline-toolbar-test:180`, `shows-tab-test`, `shows-cdj-views-test:171,187`, `now-playing-test:50-52`.

### T-2. Three private icon-button builders (12-07 F10, still open) · Med · ~29 src · *Read*
- **Copies:** `timeline/toolbar.clj:104-113` (11 lines, size 12), `now_playing.clj:101-112` (12 lines, with `:visible` and an `:or {visible true}` default that AGENTS.md bans), `timeline/device_chain.clj:28-36` (9 lines, size 10).
- **Hand-built buttons with the same shape:** `timeline/header.clj:527-534` (`timeline-header-add-track`), `timeline/recording.clj:95-102` (`timeline-record-capture`).
- **Fix:** one public `icon-button [{:keys [id icon size tooltip disable on-action]}]` (style `["button" "tl-icon-button"]`, focus-traversable false, `:min-width :use-pref-size`). `now_playing`'s one hidden toggle `assoc`s `:visible`/`:managed` at its call site. Keep the toolbar's `toggle` local (one file).
  - Home: a new `views/components/buttons.clj` (~13 lines), or `text.clj`. 05 (chrome) may want the same helper for its own icon buttons, so agree on one home with them.
- **Saves:** −32 deleted, +13 added, −5 header, −4 recording ≈ **29**.
- **Risk:** none for ids (the sites keep theirs). Pinned by `now-playing-test`, `timeline-editor-test`, `shows-cdj-views-test`, `timeline-record-test`.

### T-3. `timeline/header.clj`: three row shells and five hand-built 18 px lane buttons · Med · ~30 src · *Read*
- **Row shells:**
  - `header-row` (`:301-386`) and `take-header-row` (`:436-476`) each build the same outer label: `:content-display :graphic-only :padding 0`, min/pref/max height `(:h r)`, min/pref/max width `header-w`, a `:context-menu`.
  - Inside it they build the same inner h-box: the same heights and widths, the `tl-header-row` classes and a click handler.
  - `envelope-header-row` (`:478-500`) repeats the h-box part.
  - The colour stripe region is built twice (`:338-341`, `:461-464`) and the indent region three times (`:342-344`, `:465-467`, `:488-490`).
- **Lane buttons:** the takes `≡` (`:366-375`), mute `M` (`:376-386`), audition `▶` (`:469-476`), arm `●` (`:246-256`) and the envelope close `×` (`:494-500`) are each 7–10 lines of `{:fx/type :toggle-button :style-class ["toggle-button" "tl-mute"] :focus-traversable false …}`.
- **Fix:**
  - `(row-shell r {:keys [id key classes context-menu on-click children]})`, plus `(stripe color opacity)` and `(indent depth)`.
  - `(lane-toggle {:keys [id text tooltip selected on-action]})`, also used by `lane-re-enable` for the button form.
- **Saves:** ~14 (shells) + ~8 (stripe/indent) + ~10 (toggles) ≈ **30**.
- **Risk:** low. Every `:id` (`timeline-track-header-<i>`, `timeline-take-header-<i>-<lane>`, `timeline-track-mute-<i>` …) is kept. Pinned by `timeline-editor-test`, `takes-test`, `timeline-automation-test`, `timeline-record-test`.

### T-4. Track/take rename is a third rename field, and it behaves differently · Med · ~5 src net · *Read*
- **The copy:**
  - `header.clj:144-157` `rename-field`: Enter commits and Escape cancels. It never calls `requestFocus`, so after a double-click the field appears unfocused. `testfx/type!` focuses it itself (`test/…/ui_test/testfx.clj:702`), which is why the tests pass.
  - It has no commit on focus loss either: clicking elsewhere leaves it open.
  - `inline_edit.clj:22-50` (`rename-text-field`: focus, select-all, commit on blur) and `list.clj:197-215` have that rule.
  - The header's `:renaming-id` lives in the editor's `fx/ext-state`, and the commit is a closure (`:163-166`, `:390-393`).
- **Fix:**
  - Make `inline-edit/rename-text-field` public, with `{:id :value :placeholder :on-commit :on-cancel}` as event maps.
  - Move `:renaming-id` into `[:ui :timeline-editor show-id]`; `timeline-subs/timeline-ui` already reads that map.
  - Add a `:timeline/rename-row` event that takes `:name` and applies `:rename-track` or `:rename-take`.
  - The header deletes `rename-field` and the `swap-state` renaming plumbing (`timeline_editor.clj:… :renaming-id`, `header.clj:123`, `:333`, `:409`, `:459`).
- **Saves:** ~−15 view, +~8 handler ≈ **5 net**, plus one rename behaviour app-wide.
- **Risk:** medium, because it moves view state into app state. Pinned by `timeline-editor-test/escape-cancels-a-track-rename-test` and `takes-test:104-108` (ids kept). Do it after 02 settles `list.clj`'s rename (the 12-07 F15 note).

### T-5. The chase tooltip names the wrong source, and three texts say one thing · Low · ~2 src · *Read*
- **The bug:** `timeline/toolbar.clj:264`: `chase-tip (if cdj? "Follows the CDJs" "Following MIDI timecode")`. An `:mtc` chase follows whatever source Settings → Timecode picks (MTC, LTC or Art-Net: `inspector.clj` `chase-tooltips`, `subs/timeline.clj:148` `timecode-source-words`), so the toolbar's Play/Stop/To-start tooltips are wrong with LTC.
- **The same meaning, worded three ways:** "Timecode drives this show" (`now_playing.clj:122`, `show_table.clj:300`), "Following MIDI timecode" (toolbar), and the chip's "Following <source> (Settings → Timecode)".
- **Fix:** the toolbar takes its tip from `(:tooltip (fx/sub-ctx context timeline-subs/timecode-chip))`, or one `show-sync/timecode-drives-tip` constant used by all three.
- **Risk:** none. No test asserts "Following MIDI timecode" (*Ran* `grep`).

### T-6. Three different fallback colours for one track, and hex literals in views · Low · ~4 src · *Read*
- **The fallbacks:** `header.clj:341` `(or (:color r) "#555555")`, `timeline_editor.clj:66` `(or (:color r) "#5BA5F5")` (the insert marker) and `:249` `(or (:color r) "#808080")` (the drop ghost) pick three different colours for a row with no `:color`. This is the `or`-default drift AGENTS.md warns about.
  - `layout/track-colors` (`timeline/layout.clj:37-43`) colours only leaf tracks, so a folder row reaches these `or`s.
- **Other literals and defaults:**
  - Inline style hex: `inspector.clj:417` (`#161616`) and `device_chain.clj:219` (`#121212`) repeat the `.tl-inspector` and `.tl-device-chain` backgrounds already in `css/timeline.clj`.
  - Redundant defaults: `timeline_editor.clj:441` `(:follow? state true)`, which `:initial-state` already sets, and `timeline_cue_editor.clj:56` `(:editing-name? dialog-data false)`.
- **Fix:**
  - `layout/rows` gives folder rows a colour once, a named `cc/tl-folder` or the palette. Delete the three `or`s.
  - Move the two scroll-pane backgrounds to a `.tl-detail-scroll` class.
  - Drop the two defaults.
- **Risk:** the folder stripe colour may change. That's visual only, and a contact-sheet check is enough.

### T-7. Bank-item drop handling, written twice by hand · Low · ~15 src · *Read*
- **Copies:** `header.clj:209-232` `bank-drop-target!` and `device_chain.clj:198-210`. Each checks `has-payload? :bank-item`, works out a target, accepts COPY, marks a pseudo-class, dispatches `(:event t)` on drop and calls `setDropCompleted`.
  - `drag_drop_cell.clj` has `make-drag-over-handler` and `make-drag-dropped-handler`, but only for MOVE and cell coordinates (`:199-219`).
- **Fix:** `dd/bank-drop-handlers {:target-fn (fn [node e] t) :mark! (fn [node t])}`, returning `{:on-drag-over :on-drag-exited :on-drag-dropped}`. Both timeline sites then shrink to their `target-fn` and `mark!`.
- **Owner of `dd`:** 02 (lists/banks). Name it there if 02 touches `drag_drop_cell.clj`.
- **Risk:** low. Pinned by the `timeline-editor-test` browser drops and `drop-test`.

### T-8. A show's sync problems are worded twice · Low · ~10 src · *Read*
- **Copies:**
  - `inspector.clj:306` `tc-problem-text` (4 reasons as sentences) and `:261` `cdj-problem-hint`'s `case` (2 reasons).
  - `show_table.clj:307-313` `problem-text` and `:327-330` `cdj-problem-text` handle the same reasons in a shorter register ("needs a BPM" against "Lock the tempo to follow timecode.").
- **Fix:** one `(sync-problem-text problem with-title)` in `status/words.clj` (the app's "words for what went wrong") or in `show_sync.clj`. The table shows the same sentence in its ⚠ tooltip.
- **Risk:** `show-table-test` and `shows-tab-test` may assert the short texts. Check them before changing any wording.

### T-9. Canvas readout boxes: one good copy, two weaker ones (needs 03) · Low · ~12 src · *Read*
- **The good copy:** `timeline/draw.clj:310-334` `readout-box` + `draw-readout!` size the box to its text and flip it to stay inside the canvas.
- **The weaker copies:**
  - `curve_canvas.clj:102-114` `draw-coordinate-tooltip`: a fixed 80 px box at `cx+10`, which clips at the right edge.
  - `keyframe_timeline.clj:118-133` `draw-position-tooltip`: a fixed 40 px box, and the same font code.
- **Fix:** move `readout-box`/`draw-readout!` into `canvas_interaction.clj` with colour and font arguments, and have the other two call it.
- **Owner:** 03 owns `curve_canvas` and `keyframe_timeline`. Name this there.
- **Saves:** ~12 in 03's files. The timeline's copy only moves.

### T-10. The header's `apply-op!` closures where event maps fit · Low · ~5 src · *Read*
- **The closures:** `header.clj:350-355` (folder chevron) and `:381-385` (mute) are `(fn [_] (apply-op! …))`. They read `r` at render time, which is exactly what an `op-event` map built at render time does.
  - The same file already uses `op-event` maps for every menu item, so this is only a leftover.
- **Fix:** use `(op-event show-id {:op :set-collapsed …})` and `(op-event show-id {:op :set-track-muted …})`. `apply-op!` goes once T-4 removes its last use (`:166`).
  - AGENTS.md § Stale closures prefers event maps.
- **Risk:** none. Pinned by `timeline-editor-test` (mute, collapse).

### T-11. `timeline_cue_editor.clj`: `show-gone` repeats the content shell · Low · ~8 src · *Read*
- **The copy:** `:21-43` repeats the `dialog-content` v-box of `:57-64` (five size props and the style class) and builds its own footer row with `common/close-button`.
- **Fix:** a `(shell children)` helper for both branches.
- **Coordinate with 05:** a shared dialog-footer helper (`dialog-footer` is hand-built in 7 dialogs, *Ran* `grep`) belongs to 05. If 05 adds one, use it here.

### T-12. "Add a folder" is a menu button with one item · Low · ~5 src · *Read*
- **The problem:** `toolbar.clj:349-357` is a `:menu-button` `timeline-add-menu` whose only item is `timeline-add-folder` "Folder". That's a click to open a menu with one choice.
- **Fix:** a plain `icon-button` (T-2) with `:id "timeline-add-folder"`.
- **Risk:** `timeline-toolbar-test:33` pins only the unit id `timeline-toolbar-add-folder` and the overflow item (*Ran* `grep`). No test clicks `#timeline-add-menu`.

### T-13. The toolbar's overflow menu: ~270 src lines for one caller · owner (halve Q02-11) · *Read*
- **The size:**
  - `views/components/tuck_bar.clj` (184 lines) has one caller, `timeline/toolbar.clj`.
  - Each toolbar unit lists its controls twice, once as `:children` and once as overflow `:items`. That's `check-item`, `radio-items`, `overflow-items`, `tuck-config`, `overflow-button` (`toolbar.clj:191-251`, 61 lines) plus the `:items` entries (`:316`, `:332-336`, `:346`, `:358`, `:372-381`, `:383-386`, `:391`, `:396`, `:401`, `:419-422`, about 25 lines).
  - Tests: `tuck_bar_test.clj` (60) and most of `timeline_toolbar_test.clj` (309).
- **Options:** (a) JavaFX's own `:tool-bar` overflow: −~270 src and −~300 test, but the overflow then shows the controls themselves, not menu items. (b) ★ Keep, as the halve review recommends. It was built on purpose (`6c401a35`), and the dialog's 960 px minimum is narrower than the full toolbar.
- Pinned by `timeline-toolbar-test` throughout.

### T-14. Two "Add track" buttons, 30 px apart · owner (07) · ~8 src · *Read*
- **The duplicate:** `toolbar.clj:340-346` (`timeline-add-track`, "+ Track", tuck 9) and `header.clj:527-534` (`timeline-header-add-track`, "+", in the TRACKS corner) send the same `{:event/type :timeline/add-track :show-id …}`.
  - This is the duplicate-surface pattern the brief asks about.
  - Other edits are reachable from three places too: the header's M, the right-click Mute and the inspector's Muted box; the Target chip, the right-click Target and the inspector's Target field. That's the usual DAW pattern, and I don't propose cutting it.
- **Fix if the owner agrees:** delete the toolbar unit. The header's + sits next to the list it adds to. That's −8 src, and the tuck unit and its test row go too.
- **Risk:** `views/…/timeline_editor_test.clj:62` asserts `timeline-add-track`'s event. Retarget it to `timeline-header-add-track`, and drop `timeline-toolbar-test:32`'s row.

### Checked and not a finding
- **The timeline canvas against 03's canvases.** It already runs on `ci/interactive-canvas` (press/drag/release/hover/keys/drop callbacks). `gesture.clj` (466) and `canvas_input.clj` (319) are the timeline's own pure state machine, with their own tests (`gesture_test`, `canvas_input_test`); they copy nothing of `canvas_interaction`. `keyframe_timeline.clj` is a 0–1 period strip, not beats, and nothing in it is worth merging with `layout`/`draw` beyond T-9.
- **The header column against `list.clj`.** It already uses `list-dnd` and the list's selection state (`[:timeline-tracks show-id]`). Its rows must match the lanes' heights and carry take and envelope rows, so `list.clj` can't render it.
- **The detail-panel resize** (`timeline_editor.clj` `detail-panel`, ~25 lines). A `:split-pane` works in ratios and needs ~60 lines of default-divider code (`tabs/projectors.clj:635-690`), so swapping would cost lines.
- **`clock_view.clj`.** Every mode (`every-ms`, `sample-every-interval?`, `every-pulse?`) and every public fn has a caller (*Ran* `grep`).
- **`subs/timeline.clj` and `subs/shows.clj`.** Every sub has a src caller (*Ran* `grep` plus `callgraph callers` for `automation-overridden?`). The only small copy: `timeline-transport` (`subs/timeline.clj:30-39`) and the private `show-play-state` (`subs/shows.clj:162-167`) both map an intent to `:stopped/:paused/:playing`. Merging them saves ~4 lines; 06's call.
- **CSS.** I found no dead `tl-*`, `rk-*` or `shows-*` class (*Ran*: every class grepped in views, the `str`-built state classes checked by hand). `css/timeline.clj` does hold 34 hex literals (`#2E2E2E` ×9, `#262626` ×7, `#161616` ×5 …). AGENTS.md wants `theme/semantic-colors` in CSS modules. That's 06's sweep.
- **`rekordbox_import.clj`.** Its fixed-width h-box table and playlist buttons are local and simple. A TableView like `show_table` would be more code. Its UX items (placeholder text, "Apply" → "Import shows") are in simple-ux-review and belong to 07.
- **Pure timeline logic in `views/`.** `gesture.clj`, `canvas_input.clj` and `drop.clj` are pure and could move under `timeline/` for the pure-dir lint rules, and so could `inspector/selection-target`/`target-name` and `toolbar/bar-beat-sub`. That would be a move, not a saving, so I don't propose it here.

## 3. Proposed work

**Quick wins** (S, one commit each, no owner input):
1. T-5: the chase tooltip from the chip sub. Files: `timeline/toolbar.clj`. Test: `-n laser-show.ui-test.timeline-toolbar-test`.
2. T-6 + T-10: the folder colour in `layout/rows`, delete the three `or`s and the two redundant defaults, move the two inline backgrounds to CSS, and use event maps for chevron and mute. Files: `header.clj`, `timeline_editor.clj`, `inspector.clj`, `device_chain.clj`, `css/timeline.clj`, `timeline/layout.clj`, `timeline_cue_editor.clj`. Tests: `timeline-editor-test`, the `layout` unit tests, and a contact sheet for the folder stripe.
3. T-12: add-folder becomes a button. Test: `timeline-toolbar-test`.
4. T-11: the `show-gone` shell. Test: the dialogs test for the show-gone case (`#timeline-show-gone`).

**Medium refactors** (S–M):
5. T-2 then T-1: `buttons.clj` `icon-button`, then `timecode-chip`/`chip` and one CSS family. Files: `toolbar.clj`, `now_playing.clj`, `device_chain.clj`, `header.clj`, `recording.clj`, `tabs/shows.clj`, `show_table.clj`, `css/shows.clj`. Tests: `now-playing-test`, `shows-tab-test`, `shows-cdj-views-test`, `timeline-editor-test`, `timeline-toolbar-test`. Effort S. Risk low.
6. T-3: `row-shell`, `stripe`, `indent`, `lane-toggle` in `header.clj`. Tests: `timeline-editor-test`, `takes-test`, `timeline-automation-test`, `timeline-record-test`. Effort S.
7. T-7: `dd/bank-drop-handlers` (coordinate with 02), then header and device chain. Tests: `timeline-editor-test` (browser drops), `drop-test`. Effort S.
8. T-8: one sync-problem text. Tests: `show-table-test`, `shows-tab-test`, `inspector-test`. Effort S.

**Larger efforts** (M):
9. T-4: one rename field app-wide, with `:renaming-id` in app state. Do it after 02's `list.clj` rename work. Tests: `timeline-editor-test`, `takes-test`, plus the dialog-name tests that use `inline-edit`. Effort M. Risk medium (view state moves into app state).
10. T-13/T-14, only on the owner's answer.

## 4. Order and dependencies

- **01 (settings & forms):** none.
- **02 (lists/banks/grids):** T-7 adds to `drag_drop_cell.clj`. T-4 waits on 02's rename/`list.clj` decisions, so 02 decides whether `inline-edit/rename-text-field` becomes the shared field.
- **03 (parameter & visual editors):** T-9 moves `draw/readout-box` into `canvas_interaction.clj`. 03 owns the two call sites.
- **05 (tabs/dialogs/chrome):** T-2's `icon-button` home, so agree on one `buttons.clj`. T-11 uses 05's dialog-footer helper if there is one.
- **06 (CSS & subs):** T-1 removes the `.shows-tc-chip` family, so do it before 06's colour sweep of `css/timeline.clj`/`css/shows.clj` (34 hex literals). The `timeline-transport`/`show-play-state` merge is 06's call.
- **07 (UX: what to remove):** T-14 (two Add Track buttons) and T-13 (the overflow, halve Q02-11). The simple-ux-review S5 item "a grouped timeline toolbar" touches the same `toolbar-units` as T-12/T-13/T-14, so land T-12 first and let 07's toolbar regrouping absorb T-14.
- **Within this report:** T-2 before T-1 and T-12 (both use `icon-button`). T-4 before deleting the header's `apply-op!` (T-10's last bit).

## 5. Owner questions

- **T-14. Two Add Track buttons** (toolbar "+ Track" and the header's "+"). (a) ★ Keep only the header's "+", next to the list it adds to (−8 src, one test retargeted). (b) Keep both.
- **T-13 = halve Q02-11, still open.** The toolbar's own overflow menu (~270 src, ~300 test). (a) JavaFX's built-in toolbar overflow. (b) ★ Keep. Answer it once for both reviews.
