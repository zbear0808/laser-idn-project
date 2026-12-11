# Review wave 1: L3 views + merge fff2803a

Reviewer (read-only). Code at `shrink-review/integration` `fff2803a`. L3 read as `git diff ac480557 f1196bea` (L3 merge's first parent → result); the merge read as `git show --cc fff2803a` and `git diff 2ac2f5d8 fff2803a` (master → result).

**Ran:** `clj -M:kondo --lint src/laser_show/{views,css,subs.clj,animation/chains.clj} test/laser_show/{views,ui_test,subs_test.clj}`: 0 errors, 0 warnings. `clj -M:mac-arm:test -n laser-show.subs-test`: 98 tests, 1582 assertions, 0 failures.

## Findings

No blocker, no should-fix.

1. **nit**: `src/laser_show/views/components/parameter_controls.clj:168-195, 219-231, 376-382, 424-431`. The maps passed to `param-row` are indented one column off: the first key sits at one column and the rest at the next (e.g. `:fx/type` at col 15, `:property` at col 16; `picker`'s `{:fx/type` and `:id` at 377-378). Nothing changes at runtime, but it is a diff-noise trap for the next edit. Fix: reindent. *Read*
2. **nit**: `plans/2026-12-09-shrink-review/as-built-views.md:32` still says "Status bar timing items as one `mapv`". After fff2803a, master's rewritten `status_bar.clj` replaced the lane's version, so that change is no longer in the tree (master no longer has the five-item copy, so nothing is lost). Fix: add a line to the integration note. *Read*
3. **nit**: `src/laser_show/views/dialogs/common.clj:36-47`. `controls-button` adds `:min-width :use-pref-size` to the effect chain editor's Controls button, which never had it. The as-built note mentions this only for Close. The change is harmless (the button just won't shrink); it only needs noting. *Read*

## Checked, no finding

- **switch_pad:** ids (`zone-map-pad-*`, `zone-map-chip-*`, `-name`, `-state`, `-keys`, `-bar`, `pattern-*`, the strip and row ids), style classes, widths (110/160 and 90/130), spacing (6, 12 and 10, flow 6/4), pointer events, `:user-data`, the `bar-item` addresses and events, and strip/row child order (the `│` label and STEP last) all match the old code. `pad-switch` gives the same `:pending`/`:bar?` for map, pattern and cycle.
- **Subs by play-key:** `cue-zone-refs` and `draw-refs` read `(shows/cue-path k)` by `sub-val`, one sub-ctx entry per cue or show, the same granularity as before. The column target is `column-target col` for a grid key and nil for a show. `target-explain` passes col only for grid keys. `explain-cue` gives the same result for nil and `{:items []}` (for an empty cell). Show ids are uuids on load (`persistent/check-shows!`), so `play-key?` holds.
- **sole-selected:** the result is the same in all three editors. `first-selected-id` is now `(:id selected-item)`, and every use of it sits behind `has-item?`.
- **param-row:** all eight rows keep their spacing, alignment, `label-secondary` and pref-width. The ids on `zone-pattern-lane` and `map-cycle-maps` are kept. `min-width :use-pref-size` is added, as the plan asks.
- **keys/lineage:** all 11 walks keep their stopping conditions: TableRow stops `picked-cell`/`in-text-input?`, `split` and `layout` are excluded by identity, and `request-list-focus!` starts at the parent. `iterate` never calls `.getParent` on nil. `u/seek`'s reduce over `take-while` is lazy.
- **Deleted CSS:** I grepped all 22 selectors in `src test dev resources` outside `css/` on the merged tree (master's new views included): 0 hits. `.btn` is not a prefix of `tab-btn`. `inline-edit-placeholder`, `dialog-name-label` and `dialog-name-field` are kept.
- **MIDI Enabled:** `applied-control :selected`, with `on?` mapped to enable or disable. The handler writes `:enabled?` synchronously, and the new test fails on the old fixed map.
- **op-event:** all seven event maps equal `apply-op!`'s map, with no `:fx/event` read.
- **main-tabs:** `:active-tab` is ui-only (not saved) and only ever set to known ids, so an unknown id showing no preview is unreachable.
- **MTC `(or state :stopped)`:** removing it is safe. `[:backend :input :mtc]` defaults to `:stopped` and `mtc/position` always gives a keyword.
- **Canvas:** the timeline's `:on-scroll` is on the `timeline-lanes` pane, not the canvas. No caller passes `:on-scroll` or `:on-exit`.
- **Merge:** `inline-edit-text` builds start and cancel from `:dialog-id` and takes master's `:id` and `:context-menu`. Master's `start-rename` equals the built start event. Nothing calls `:on-start-edit`, `triggers-button`, `-sized` or `fit-window-to-content!` any more. `controls-button` reads "⚡ Controls…", which matches `main_window_test:224`. `cell_trigger_editor` has master's "Controls —" title and `:fit-to-content? true`, and `#trigger-editor-done` is kept. `toolbar.clj`'s MTC default is dropped.
- **New tests:** each fails on the code it covers. The lane recorded the red runs, and the source checks above confirm them.

VERDICT: land
