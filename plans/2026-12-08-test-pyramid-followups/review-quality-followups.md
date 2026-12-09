# Quality review: test-pyramid-followups integration (structure, copies, dead code)

Branch `test-pyramid-followups/integration` @ `a3ce4cbc` (target-zone, timeline-closures and desc-tier merged on `origin/master` `0e81b1ab`). Diff: `git diff origin/master...HEAD -- . ':!plans'`, 46 files, +986 / -826. Reviewer: quality-review skill plus the reviewer checklist. Severity: blocker / should-fix / nit.

## What I ran

- `clj -M:callgraph dead` at HEAD and on an `origin/master` export (`git archive`, in `/tmp`): the same 62 rows, compared on kind, reach and var. **No new dead or test-only var.** *Ran*
- kondo on every added or modified src and test file, `--fail-level warning`: 0 errors, 0 warnings. The two `info` lines (`timeline.clj:378`, `timeline_handlers_test.clj:1132`) are on lines this diff doesn't touch. *Ran*
- Focused unit namespaces: `comments-test`, `timeline-handlers-test`, `applied-controls-test`, `helpers-test`, `effects-handlers-test`, `list-handlers-test` (138 tests, 1247 assertions), then `zones-desc`, `cue-load-desc`, `step-grid-desc`, `vibes-desc`, `now-playing`, `show-table`, `timeline.recording`, `timeline-editor` (views), `inspector`, `grid-handlers`, `keyframe-handlers`, `child-context-retention`, `effects-coverage` (74 tests, 729 assertions). All green. *Ran*
- Files over 1,000 lines: the diff takes no src file past 1,000. It grows three test files that were already past it: `projector_handlers_test.clj` (1949 → 1948), `timeline_handlers_test.clj` (1137 → 1165) and `ui_test/timeline_editor_test.clj` (1330 → 1356). None crosses the line, so none is flagged. *Ran*

## Findings

### S1 (should-fix, check 2: one migration picked at four sites). *Read*

**The four sites.** The fix-up for an older build's pasted data is now picked by clip type in four handler sites:
- `events/handlers/grid.clj:122`: `cue-z4` on a cue cell. This one predates the diff.
- `events/handlers/effects.clj:62`: `#(update % :items migration/effects-z4)` on an effects cell. New.
- `events/handlers/list.clj:223-224`: `effects-z4` for `:item-effects`. New.
- `events/handlers/list.clj:227-228`: `items-z4` for `:cue-chain-items`. This one predates the diff.

On top of those, `events/helpers.clj:223-225` gained a second `empty-cell?` check after the transform, because only the transform can empty a cell.

**Why it matters.**
- **One entry point.** Such a clip reaches the app in one place: `state/clipboard.clj:110-123` `<-system-text`, the reader of the OS clipboard's text. That reader already fixes an older build's keyframes (`kf/filled`). An internal copy from this build never holds a selector, because Open runs `zones-z4`.
- **`accepts?` sees the raw clip.** So Paste is offered for a clip of selectors alone, and the paste then finds nothing.
- **A new paste target has to remember the fix-up.** The four sites already put it in different places: before the empty check in one, after `deep-copy-items` in another.

**The fix.** In `<-system-text`, after `kf/filled`, migrate by `:type`:
- `:cue-chain`: `cue-z4` on `:data`
- `:cue-chain-items`: `items-z4` on `:items`
- `:item-effects`: `effects-z4` on `:effects`
- `:effects-cell`: `effects-z4` on `[:data :items]`

Then drop the four handler sites and the second empty check in `handle-paste-from-clipboard`, since `accepts?` covers emptiness again. Point the two new paste tests at `<-system-text`.

There is no require cycle. `state.migration` requires chains, keyframes, util, refs, rig, targets and vibes.library, and nothing under animation, routing, vibes or common requires `state.clipboard` (grep). Moving grid's site touches code from before this diff. If the integrator would rather not, this becomes a plan item naming those four lines.

### N1 (nit, check 7): `handle-paste-from-clipboard` has one caller. *Read*

`events/helpers.clj:211-225`. Its one caller is `effects.clj:59`. Now that `transform-fn` is required, the helper is that caller's body living in a shared namespace. The grid's cell paste (`grid.clj:112-123`) writes the same thing inline. Inline it into `effects.clj`, or leave it. After S1, the helper shrinks back to its old shape.

### N2 (nit): a bare `is` in the snap combo's UI test. *Read*

`ui_test/timeline_editor_test.clj:197-199`, the 90 BPM step: `wait-for!` on `[:timing :bpm]`, then `sync-fx!`, then `(is (= ["2.00" -1] (snap-combo-shows)))`. That is the same result the 60 BPM step already produced. So the check passes if the 90 BPM render hasn't landed yet, and that render is the one the step exists for: new items, the same value desc. `sync-fx!` most likely covers it.

Fix: wait for proof that the 90 BPM render landed first. For example, wait until the combo's "1 s" item holds 1.5 beats, then assert.

### N3 (nit): a docstring now ends in a newline. *Read*

`views/components/visual_editors/keyframe_modulator_panel.clj:31`. After the zone paragraph was cut, the ns docstring ends `└───┘\n"`, with the closing quote alone at column 0. Close the quote after the box.

### N4 (nit): a blank line at the end of a file. *Read*

`test/laser_show/views/child_context_retention_test.clj` ends with an extra blank line (`)))))))\n\n`), left behind by the deleted zone-picker block.

### N5 (nit, check 2 in tests): small helpers made twice. *Read*

- **`through-pipeline`** is identical in `events/grid_handlers_test.clj:231-233` and `views/zones_desc_test.clj:15-17`. The desc-tier as-built names this copy and defers it to tech-debt/09 P1's `test-support.pipeline/run-event`. That's fine as a plan item; it should be named in that plan.
- **The label texts under an id** are the same code in `views/vibes_desc_test.clj:33-35` (`cell-label-texts`) and `views/zones_desc_test.clj:84-86` (`warnings`). One `desc/label-texts tree id` in `test-support.desc`, beside `desc/texts`, would serve both.

### N6 (nit, check 8): a test reads a private var. *Read*

`ui_test/vibes_test.clj:381-389` `tap-menu-texts` reads the private `@#'vibes-tab/role-names`, and rebuilds the view's menu order: a header, then each template's `:menu`, then the hint. The as-built says so. A small pure fn in `views/tabs/vibes.clj` that returns the menu's texts for a role and its hints would let the test call it, and the view use it.

## Checked, no finding

**Moved or deleted assertions.** For each one: where the fact is held now, and the src change that fails the new holder. *Read*, using the as-built red runs, re-read against the code.
- **Shows' Sync and status cells:** `show-table-test/sync-column-shows-each-source-test` renders each column's `:describe`. Red: `show_sync.clj` `:value (= s :mtc)`, or a status cell reading "CDJ" with no deck number.
- **Record and Capture tooltips:** `timeline.recording-test`. Red: the hint's tooltip text in `recording.clj`.
- **Zones (three tests):** `zones-desc-test`. The menu items run through `handle-event-pipeline`, so the undo labels are the app's own. Red: the from-label in `target_control.clj`; Past the lanes' `:on-set` in `zone_maps_panel.clj`.
- **No vibe marks on Grid and Effects:** `vibes-desc-test`. It checks classes across the whole description, and each cell's labels and menu. Red: a `vibe-*` class on `grid_cell.clj`'s stack pane.
- **Step grid:** `step-grid-desc-test` keeps the `fx/sub-ctx` probe of the fold's argument. Red: the fold asked with `(:params grid)`, or the body's `:disable false`.
- **Cue load (three tests):** `cue-load-desc-test`. That the warning is dropped once the cue stops is `show-clock-test`'s, and `decimate-that-keeps-the-count-is-named-test` stays end to end (the as-built explains why).
- **Now-playing TC chip and HELD:** `views.components.now-playing-test`, through `desc/run` with toggle-play, stop and play.
- **Tempo readout on a bad lock:** `views…timeline-editor-test`. Red: dropping the approx class.
- **Grid primary click:** `grid-handlers-test/trigger-cell-plays-the-cue-there-now-test`, through the pipeline. Red: a rename in trigger-cell's start fails "no undo step".
- **Learn badges:** `grid-tab-test/cell-wrappers-rerun-only-for-changed-indicators-test` holds the per-state `:learning?`, `:has-trigger?` and trigger items for C and E. That covers the dropped checks: "effects cell unmarked while cue A2 is bound" and "cleared: neither".
- **Vibes checklist and lint:** the words and done flags stay pinned in `subs-test/vibe-checklist-test` and in `library-test` (`"0 of 5 controls learned"`).
- **Tap menus and pads:** `reactions-test`, `pattern-pads-test`, `zone-map-pads-test` and `zone-pattern-editor-test` pin the strings. Their UI tests now go through those fns.
- **`keyframe-zone-value-commits-id-once-test` and `child-context`'s "new group reaches both zone pickers":** deleted with their feature. The combo, `:keyframe/set-zone-value` and the `:zone-group-id` path are gone. Grep finds no `zone-selector-visual-editor`, `set-zone-value`, `kf-zone`, `zone-options` or `with-lock` left in src, test, docs or resources.
- **`effects-coverage-test`'s new `(= [] (:parameters …))`:** re-adding a parameter to `:zone-selector` fails it.
- **`the-guard-sees-a-function-change-handler-test`:** taking out `sent`'s `fn?` branch fails it.

**Behaviour changes.**
- **Snap combo** (`timeline_editor.clj:386-395`, `timeline.clj:79-91`). The items are `[label beats]`, and the value is the matching item or one of its own. The handler reads the beats through `cue-timing/finite`, and its test includes nil, `0.5`, `["1/8" ##NaN]` and a string. `snap-item`'s `number?` reads a preference that is session-only (`domains.clj:217`, "not saved"), so it's no file value. Its `or` is a real fallback to the value's own item, not a default.
- **The fps combo:** an event map now, handled by `handle-set-tc-fps` with `tc/frame-rate?` and `==` against `tc/cue-fps`. That fixes the old `not=` 30 vs 30.0 slip, and a test pins it.
- **Detail height:** the release always dispatches, and the handler keeps state identical for the same clamped height.
- **Paste:** see S1. The new tests check selectors inside groups, and that selectors alone paste nothing.

**Other checks.**
- **Bad values:** no new per-tick read.
- **`or` defaults and finite checks:** grep over the added lines finds only `snap-item`'s fallback.
- **Comments:** `comments-test` is green.
- **Docstrings:** these were updated with their code and match it: `zone.clj`, `effect_param_ui.clj`, `custom_param_renderers.clj`, `keyframe_timeline.clj`, `zone_chips.clj`, `helpers.clj`, the `applied_controls_test` ns, and each UI or desc ns that names where a moved fact lives. Every test named in them exists.
- **New state:** none. No runtime atom was added.

## Copies, grouped

- **Which fix-up an old clip needs:** grid, effects, list ×2 (S1).
- **Pipeline runner in tests:** grid-handlers-test, zones-desc-test (N5). This is one of many inline `handle-event-pipeline` calls in `test/events`.
- **Label texts under an id:** vibes-desc-test, zones-desc-test (N5).

Verdict: ship after fixes. S1 can be fixed here or tracked as a plan item. The nits are optional.
