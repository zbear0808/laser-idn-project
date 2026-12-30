# Time commands in a menu

**Status:** Done (2026-12-29, on `timeline-walk-fixes/loop`)   **Last verified against:** 689221b04
**Depends on:** none   **Supersedes:** none   **Related findings:** 2026-12-28-timeline-user-walks #7; 2026-12-03-ux-review TS-9, TS-10

Tier 1: menus, two small handler fixes and the README. No saved format changes. Both phases are built (As built, at the end); what's left is the walk again. Paths are under `src/laser_show/`; `canvas_input.clj` is `views/components/visual_editors/timeline/canvas_input.clj`.

## What happens now
- **The commands work but only as keys** (`canvas_input.clj:490-577`): Cut, Copy, Paste, Duplicate and Delete Time, Insert Silence, Loop Selection, Select Loop, Consolidate, Group and Ungroup. `on-context-menu` (`:390`) answers on a clip, an automation lane, a wave or a pose; on the ruler or an empty lane it returns nil. The README has only a passing "Ctrl+J consolidates".
- **They act on a span** (`region/span-of`, `timeline/region.clj:98`): the time selection, else the extent of the selected clips. Insert Silence with neither puts one grid step at the cursor (`events/handlers/timeline/region.clj:17`).
- **The report's cause and fix hold.** Three faults it doesn't mention would bite once the menu exists (all *Read*, none run):
  1. Right-clicking a clip's **title** inside a time selection replaces the selection with that clip, so Insert Silence would insert the clip's length, not the 8 bars.
  2. Right-clicking the **body** of an unselected clip selects nothing (a body press has no `:press-select`, `gesture.clj` `start`), so the menu acts on whatever was selected before.
  3. A ruler click puts the cursor between grid lines (`:timeline/seek` doesn't snap), and `handle-paste-time` (`region.clj:54`) uses it as it is, where Paste snaps (`handle-paste-region`). Paste Time would cut clips just beside the bar line.

## Phase 1: the time menu (ships alone)
- **`canvas_input.clj`:** NEW private `time-menu-items [value span]`. `on-context-menu` shows it as `:timeline-time-menu` on `:ruler`, `:loop`, `:end`, `:lane` and `:empty` hits, and `clip-menu-items` gets it as a **Time** submenu before Delete. Every item sends the event its key sends, with the key in its text as the clip menu does (`shortcuts/shortcut-text-with`).
- **What a right-click on a clip acts on** (replaces the `gesture/start` call there): inside the active time selection (its beats and the clip's lane), or on a selected clip, keep the selections; otherwise select that clip alone. In that last case the span is the clip's own, since `select-items :replace` clears the time selection.
- **`handle-paste-time`:** snap the cursor with `model/snap` and `tc/snap-opts`, as Paste does.
- **README, "Timeline Shows":** one bullet: drag across a track to select time, then right-click it or the ruler; name the commands and keys.

| Span | Menu, top to bottom |
|---|---|
| `[128.0 160.0]` | *From bar 33 to 41 · 8 bars* (a disabled line; `layout/bar-beat-label`, `timeline/layout.clj:592`), Insert Silence (Ctrl+I), Duplicate Time (Ctrl+Shift+D), Delete Time (Ctrl+Shift+Delete), separator, Cut Time (Ctrl+Shift+X), Copy Time (Ctrl+Shift+C), Paste Time at Bar 5 (Ctrl+Shift+V), separator, Loop Selection (Ctrl+L), Select Loop (Ctrl+Shift+L) |
| `[4.0 6.0]` | the first line reads *From bar 2 to 2.3 · 2 beats* |
| nil | *Drag across a track to select time*; only Paste Time, and Select Loop when the show has a `loop-brace`, are enabled |

## Phase 2: the other hidden commands
- **Consolidate (Ctrl+J)** in the clip menu, after Split. **Group Track (Ctrl+G)** on a track header's menu, **Ungroup Folder (Ctrl+Shift+G)** on a folder's (`header.clj:120`). A header right-click doesn't select, so Group sends its `:track-id` and `handle-group-selected-tracks` takes it as `handle-toggle-solo` does; Ungroup sends the existing `:ungroup-track` op.
- **README:** a "Keys in the timeline editor" table of every key in `canvas_input/on-key` and `timeline_editor.clj` `make-on-key` (`:371`). View and grid keys (Z, X, H, W, Ctrl+1 to 5, Alt+Plus and Minus) go only there: they change nothing in the show, and would bury the commands that do.

## Tests (rows in existing vars)
- `canvas-input-test/on-context-menu-test`: its "off a clip: no menu" rows become the table above (ids, events, disabled). New rows: a clip's title inside a time selection sends no select; an unselected clip's body selects it, and its Time span is its own.
- `canvas-input-test/clip-menu-items-test`: the new ids. Phase 2 adds Consolidate.
- `timeline-handlers-test/time-commands-take-the-time-selection-test`: Paste Time with the cursor at 128.1 and snap at 1 beat lands at 128.0. `solo-and-group-ungroup-test` (phase 2): Group with a `:track-id` and nothing selected.
- `ui-test.timeline-editor-test/ruler-menu-inserts-silence-test` **NEW**: select time, `fire-at-canvas!` `:menu` on the ruler, fire Insert Silence, wait for the clip to move. It is the one check that the menu opens on the ruler in a real scene.

## Out of scope, and the walk again
- How Loop behaves and shows its range: `2026-12-29-loop-that-fits`. Clicks and Shift-clicks on a clip's body: `2026-12-29-edit-many-clips`. Ctrl+I with nothing selected keeps its one grid step. On a Mac, Control-click on the ruler also seeks, as its press does today; a two-finger click doesn't.
- **Walk again:** **L1**, 29 inputs on the second try, to about 10. **L2**, 13, to about 8 with this plan alone. Both walkers should find the command without being told a key.

## As built

**Phase 1, `f5ef1a37b`; phase 2, `4d6e1cb62`,** both 2026-12-29 on `timeline-walk-fixes/loop`. All three faults read in the code were there: a clip's title replaced the time selected, a clip's body selected nothing, and Paste Time at 8.1 left clips at 8.0, 8.1 and 12.1. Red first: 21 assertions, then 6.

What differed:
- `clip-menu-items` works out its span from the value it's given, so `on-context-menu` hands it one without the time selection when the click selects the clip alone.
- A span off the beat reads *From bar 2 to 2 · 0.5 beats*: `bar-beat-label` drops what's under a beat.
- The menus' Group and Ungroup have one wiring test of their own, `timeline-editor-test/track-menus-group-and-ungroup-test`.
- The README's key table says what the keys do today: H scrolls to the top track, U folds a folder, not a track, and Ctrl+5 changes only the grid lines.

**Tests, all green:** canvas-input, timeline-handlers, gesture, timeline-editor, comments, or-defaults and docs; headless UI: `ruler-menu-inserts-silence-test`, the clip menu tests, loop-selection, timeline-automation and takes.

**Where it meets lane A:** the README's Escape row says E-STOP with nothing selected. Once escape-blackout P2 lands it is *cancel a drag, or clear the selection; with nothing selected, BLACKOUT*.

**Left:** walk L1 and L2 again.
