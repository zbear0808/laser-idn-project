# Learn menus: one builder, one set of labels (tier 0: labels and view code)

**Status:** In progress (2026-12-09)   **Last verified against:** fa1a8ac8
**Related findings:** consolidation-review 01 F3, review-w3-ui S-3

## Start here
Every right-click menu that learns a control must be built by `trigger-bank/learn-menu-items` (`src/laser_show/views/components/trigger_bank.clj:64`) and read the same. Today the pads and cells write their own items, and their labels disagree:

| Where | Learn | Cancel | Clear |
|---|---|---|---|
| Shows row, toolbar Stop (the builder) | Learn Control… | Cancel Learning | Clear Control (MIDI Ch 1 Note 36) |
| pattern pads `pattern_pads.clj:85-100` | Learn control… | Cancel learning | Clear control |
| zone-map pads `zone_map_pads.clj:95-110`, `:195-216` | Learn control… | … | Clear control |
| vibe pads `vibe_pads.clj:88-105` | Learn control… | … | Clear control (with a separator first) |
| grid and effect cells `grid_cell.clj:300-320`, `:444-456` | Learn Trigger... | Cancel Learning Trigger (replaces Learn) | Clear Triggers (only when bound) |
| Record / Capture `visual_editors/timeline/recording.clj:141-154` | Learn Record control… | — | Clear Record control |

`fa1a8ac8` made the builder take `:clear`, the event its Clear item sends, so each pad's own clear event still works (`:pattern-pads/clear-control`, `:zone-map/clear-control`, `:vibe/clear-control`, `:recording/clear-control`, `:input/clear-cell-triggers`). It also names two or more controls in the plural: "Clear Controls (A, B)".

## The rule (the owner, 2026-12-09: "align the labels, and make sure that code isn't copied")
- **Labels:** "Learn Control…", "Cancel Learning", "Clear Control (…)". The noun may say what is learned where one menu has more than one target: "Learn Record Control…", "Clear Capture Control". Always use title case and an ellipsis (…), never "...". "Trigger" no longer names a learned control in any menu.
- **Shape:** always the three items: Learn, then Cancel (disabled unless a learn waits), then Clear (disabled unless bound, naming the controls). Item ids are `<id-prefix>-learn`, `-cancel-learn`, `-clear`. Where a menu has existing ids that tests or plorer use, keep its id prefix.
- **No copies:** each menu calls `learn-menu-items`. No view writes its own `:input/start-learn` or `:input/cancel-learn` menu item. Each lane checks this with `rg -n ":input/start-learn|:input/cancel-learn" src/laser_show/views` (the learn bars and buttons outside menus may stay; list each one you keep in the as-built, with the reason). A two-line wrapper that passes one view's props is fine; a second builder isn't.
- **Events and handlers don't change,** except the undo label (lane `cells`). Only text, ids and structure change. This is tier 0: no plan beyond this brief.

## Lanes
Each lane's worktree is `../laser-idn-worktrees/learn-menus-<lane>`, on `learn-menus/<lane>`, from this commit. The lane rules are `plans/2026-12-07-consolidation-review/brief-wave1.md` § Lane rules, word for word; the as-built goes in `plans/2026-12-09-learn-menus/as-built-<lane>.md`. Load the `targeted-ui-testing` skill first. Change the label assertions in the UI and unit tests to the new text; don't delete a test.

| Lane | Owns |
|---|---|
| `pads` | `pattern_pads.clj`, `zone_map_pads.clj`, `vibe_pads.clj`, the vibe role learn rows in `vibe_controls.clj` (and its "Learn all" only if it's a menu copy), and their tests (`ui_test/zone_patterns_test`, `zones_test`, `vibes_test`, `perform_test`, any view unit tests) |
| `cells` | `grid_cell.clj` (both menus; keep "Configure Triggers…" as is, it opens the editor, not a learn), `visual_editors/timeline/recording.clj` (Record and Capture), the undo label "Learn Trigger" → "Learn Control" (`events/handlers/input.clj` `action-name` and its callers, `events/handlers/history.clj` `event-descriptions`), and their tests (`ui_test/grid_test`, `app_lifecycle_test`, `views/components/grid_tab_test`, `events/handlers/input_test`, `events/history_handlers_test`, the recording UI tests) |

`trigger_bank.clj` belongs to neither lane. A change the builder needs goes under "Requests" in your reply, with the exact text. Focused tests: your namespaces, `laser-show.views.components.trigger-bank-test`, kondo, and `comments-test`.
