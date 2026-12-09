# As built: lane desc-tier (test pyramid follow-ups, item 3)

**Branch:** `test-pyramid-followups/desc-tier`, from `origin/master` @ `d3a33a59`. **Plan:** `plans/2026-12-08-test-pyramid-followups.md` item 3, without the now-playing and timeline inspector tests (the timeline-closures lane's). **Context:** `git show af27a45b:plans/2026-12-08-test-pyramid-review/{01-ui-tests,as-built-ui-b,review-ui-b,as-built-fixes}.md`. Every citation was re-read at `d3a33a59`.

## Commits

| Commit | What |
|---|---|
| `0d3c6515` | Shows: the Sync and status cells' render facts as descriptions |
| `065feb00` | Record: the disabled Record and Capture tooltips as descriptions |
| `b0941268` | Zones: the Target chips' and Past the lanes' render facts as descriptions |
| `f4d0ac91` | Vibes: no vibe marks on the Grid and Effects tabs, as descriptions |
| `89da53d4` | Step grid: what the rows, notes and fold say, as descriptions |
| `9840ed7c` | Cue load: the warning in the cell and both editors, as descriptions |
| `9ca0c394` | F10, grid: playback and learn marks asserted where their logic is |
| `e3ccd83f` | F10, vibes: the tap menus, checklist and lint rows through their fns |
| `52820eb2` | F10, zone patterns: the chip's and the pads' texts through their fns |

There is no deslop commit. The pass (kondo with `:unused-binding` on, no comments, no private docstrings, no double blanks) found nothing to change.

## F9: UI tests moved to the desc tier

Each row names the test that holds the fact now, and the src change I made to see that test go red. I reverted each change after its red run. None of the moved tests was `^:os-specific`, so macOS saves nothing.

| UI test removed | CI s before (Linux / Win, run 48206411260) | Holder now (local s, busy Mac) | Red run: the src change, and what failed |
|---|---|---|---|
| `shows-cdj-views-test/sync-column-shows-each-source` | 1.005 / 1.095 | `views.components.show-table-test/sync-column-shows-each-source-test` (0.014): the cell factories' `:describe`, rendered on a context | The deck chip reading `"CDJ"` with no number (`show_table.clj` status-cell) failed "CDJ 2". Sync-segments' `:value (= s :mtc)` (`show_sync.clj`) failed "each show's own segment" 3 times. |
| `timeline-record-test/disabled-record-and-capture-say-why-test` | 0.488 / 0.530 | `views.components.visual-editors.timeline.recording-test/disabled-record-and-capture-say-why-test` (0.040): `record-controls`, armed through its own Add performance tracks item | hint's tooltip as `"x"` (`recording.clj`) failed all 4 tooltip checks |
| `zones-test/chip-says-where-an-inherited-target-comes-from-test` | 0.683 / 0.713 | `views.zones-desc-test/` same name (0.068) | target-chip-with-from's label as `"x"` (`target_control.clj`) failed 4 from-texts, here and in the footer test |
| `zones-test/footer-says-target-test` | 0.448 / 0.522 | `views.zones-desc-test/` same name (0.034). The menu item's event runs through `events/handle-event-pipeline`, so "Change Cue Target" is the app's own undo label. | the same `target_control.clj` change ("from the cue") |
| `zones-test/past-lanes-chip-sends-the-rest-test` | 0.638 / 0.684 | `views.zones-desc-test/` same name (0.059), through the pipeline | Past the lanes' `:on-set` naming `:map/custom-2` (`zone_maps_panel.clj`) failed its value, text, zones line, warning and "Edit Zone Map" |
| `vibes-test/grid-and-effects-tabs-show-no-vibe-marks-test` | 0.674 / 0.778 | `views.vibes-desc-test/` same name (0.175): every description's classes in the window, and each cell's labels and context menu | grid-cell's stack pane gaining `"vibe-in"` (`grid_cell.clj:134`) failed both tabs |
| `step-grid-test/rows-say-where-they-go-test` | 0.973 / 1.030 | `views.step-grid-desc-test/` same name (0.125). Both windows are rendered, and `fx/sub-ctx` records the fold's argument at each rate, as the UI test did. | The edit area's `:disable false` (`step_grid_editor.clj`) failed "greyed out". Asking the fold with `(:params grid)` failed the fold text, the lanes set and `every? vector?`. |
| `cue-load-test/warning-goes-when-the-cue-stops-test` | 0.493 / 0.477 | `views.cue-load-desc-test/` same name (0.082), plus `services.show-clock-test/cue-warnings-reach-app-state-test` ("gone once the cue stops") | grid-cell's ⚠ as `(when false …)` failed "⚠" |
| `cue-load-test/cue-editor-names-the-laser-and-the-heaviest-item-test` | 0.710 / 0.749 | `views.cue-load-desc-test/` same name (0.061), plus `show-clock-test/edited-cue-names-its-heaviest-item-test` | the cue editor's `cue-load-warning` keyed `[row col]` (`cue_chain_editor.clj`) |
| `cue-load-test/timeline-editor-shows-the-same-line-test` | 0.604 / 0.728 | `views.cue-load-desc-test/` same name (0.037), plus the same show-clock test ("a show's under its play key") | the timeline editor's keyed `[:show nil]` (`timeline_cue_editor.clj`) |
| **Total** | **6.72 / 7.31** | **0.70** (10 unit tests) | |

So each push saves about 6 s on Linux and 6.6 s on Windows. That is the CI UI time removed minus the local unit time added. The local times are from a Mac shared with three other lanes, so they say *unverified* for CI's unit runner.

**Each tab keeps a TestFX smoke test:**
- Shows: `sync-column-dispatches-set-sync`
- Zones: `item-chip-sets-a-zone-test`, which opens the chip's menu and fires an item
- Vibes and Perform: their first tests
- Step grid: `opens-from-a-cue-pattern-test` and the click, drag and key tests
- Record: `record-button-records-a-pass-test`
- Cue load: see the list below

**Kept end to end in `cue-load-test`:**
- `heavy-cue-shows-a-warning-on-its-cell-test`: the clock's estimate reaching the cell.
- `decimate-that-keeps-the-count-is-named-test`: `show_clock.clj`'s `cue-warnings` passes `:decimate` through, and no unit test pins that. `cue-warnings-round-only-finite-numbers-test` compares a map that has no `:decimate`, so a `select-keys` would pass it.

## F10: strings through the fns that own them

- **`grid-test/primary-click-resolves-current-cue-test`** (1.316 / 1.435 s before, 1.63 s locally after).
  - Moved to the new `events.grid-handlers-test/trigger-cell-plays-the-cue-there-now-test` (0.009 s), which runs through `handle-event-pipeline`:
    - the playback shape (`{A {:run run}}`, active cell, playing?, the `:cue` pulse);
    - the selection;
    - "no undo step, and the unsaved flag as it was";
    - the stop on a second click;
    - case 1 (an empty cell only selects it, and another cue plays on).
  - The UI test keeps the click's event, the order (handled later) and the cell's classes.
  - *Red:* trigger-cell's start also renaming the cue (`handlers/grid.clj`) failed "no undo step" twice (`[0 false]` vs `[1 true]`).
- **`grid-test/cell-learn-and-trigger-badges-follow-the-target-test`** (1.833 / 2.060 s before, 1.86 s locally).
  - It keeps one LEARN, one ⚡, the real learns (through `router/dispatch!`), Cancel and Clear.
  - The per-step triples on both tabs are held by `views.components.grid-tab-test/cell-wrappers-rerun-only-for-changed-indicators-test`: `:learning?`, `:has-trigger?` and the trigger items, for C and E.
  - No red run: assertions were removed, and none were added.
- **`vibes-test`**:
  - The checklist goes through `library/checklist`, and the lint rows through `library/lint`.
  - The tap menus go through `reactions/templates`. The greyed hop's hint is `reactions/zone-hint`, and the role headers are the view's `role-names`.
  - The new cells' names go through `reactions/reaction-cell`.
  - *Red:* the tap menu dropping the hint (`views/tabs/vibes.clj`) failed the HIT menu. In the same run, renaming "Punch: size" in `reactions.clj` failed nothing, which is the point.
- **`zone-patterns-test`**:
  - The chip's text and tooltip go through `chip-text` and `chip-tooltip`, and its style items through `style-names` and `style-lanes`.
  - The pattern pads' tooltips go through `pattern-pads/tooltip`, and CYCLE's through `zone-map-pads/cycle-tooltip` and `zone-patterns/describe-cycle`.
  - *Red:* the chip's tooltip made with `chip-text` (`zone_pattern_editor.clj`) failed the first check.

F10 saves no time: the UI tests still mount and click. What it buys is that a copy change edits one test.

## Skipped, and why

- **The Perform meters** (`meters-follow-the-store-and-say-not-wired-test`, `meters-say-a-dash-for-an-unbound-slot-test`, `meter-says-the-show-value-test`).
  - `slider-meters/redraw-meter!` sets the text and the bar on the node, from the clock's snapshot, on each screen refresh (`clock-view/ext-clock-redraw`). The description's label is `""`.
  - The fact they check (a CC through the router, the store, the tick and the snapshot, to the node) needs the redraw timer.
  - Only the `vibe-meter-off` class is in the description.
- **The pending pads** (`zones-test/pending-pad-says-it-waits-test`, `zone-patterns-test/pending-pattern-pad-says-it-waits-test`).
  - "No clock: it stays lit" is the node's blink redraw (`zone-map-pads/redraw-blink!`).
  - Moving the rest would leave the UI test mounted, for about 0.1 s.
- **Smoke tests:** `vibes-tab-shows-the-vibes-and-edits-the-first-test` and `perform-tab-shows-five-pads-test` stay as each tab's TestFX smoke test.
- **The timeline-closures lane's:** now-playing and the timeline inspector (`shows-cdj-views-test`'s `now-playing-shows-cdj-deck` and `inspector-alignment-*`, `now_playing_test`, and `timeline_editor_test` `:933`, `:443`).

## Deviations

- **The pipeline in desc tests.** Where a UI test checked an undo label, the desc test runs the menu item's `:on-action` through `events/handle-event-pipeline`, not `desc/run`. `desc/run` has no history. Tests already call the pipeline directly (`history-walk-test`, `controller-setup-test`).
- **A copied one-line helper.** `through-pipeline` is in both `zones-desc-test` and `grid-handlers-test`. I didn't put it in `test-support.desc`: tech-debt/09 P1's `test-support.pipeline/run-event` is the one that replaces it (`desc/run`'s docstring).
- **The vibes tap-menu helper.** `vibes-test`'s `tap-menu-texts` repeats the view's arrangement: a header, then each template's `:menu`, and a hint after it when greyed. It reads the texts from the fns, but a change to the arrangement fails it, as before.

## Tests run (all green at the end)

- **Unit:** `show-table-test`, `timeline.recording-test`, `zones-desc-test`, `vibes-desc-test`, `step-grid-desc-test`, `cue-load-desc-test`, `grid-handlers-test` and `comments-test`. Together: 40 tests, 291 assertions.
- **UI (headless):**

  | Namespace | Tests | Assertions |
  |---|---|---|
  | `shows-cdj-views` | 5 | 53 |
  | `timeline-record` | 20 | 91 |
  | `zones` | 19 | 144 |
  | `vibes` | 15 | 160 |
  | `step-grid` | 16 | 69 |
  | `cue-load` | 2 | 6 |
  | `grid` | 16 | 198 |
  | `zone-patterns` | 14 | 99 |
- **kondo:** `src test scripts --parallel --fail-level warning`: 0 errors, 0 warnings.
- **Reflection check:** not run. No src file changed.

## Left

- **More render-only tests seen, not in F9's list:**
  - `zones-test/each-laser-map-editor-names-the-lasers-test` (0.336 s)
  - `zones-test/map-editor-says-zones-past-the-lanes-go-nowhere-test` (0.873 s; a click on a map item is `zone-maps-section-edits-a-map-test`'s)
  - `zones-test/compact-chip-marks-a-zone-that-goes-nowhere-test` (0.462 s; the timeline window's, and `target-control-test` has the rule)
- **`:decimate` through the show clock:** a row in `show-clock-test/cue-warnings-round-only-finite-numbers-test` would let `decimate-that-keeps-the-count-is-named-test` go to the desc tier too.
