# Review: test-pyramid-followups/target-zone

Range `0e81b1ab...test-pyramid-followups/target-zone` (5 commits, as-built-target-zone.md), read on the integration tree @ `a3ce4cbc`, where the lane is merged (`c02baec2`). File:line refs are at the lane tip unless they say otherwise.

## Ran

- `clj -M:mac-arm:test -n laser-show.views.applied-controls-test -n laser-show.events.list-handlers-test -n laser-show.events.effects-handlers-test -n laser-show.events.keyframe-handlers-test -n laser-show.animation.effects-coverage-test -n laser-show.views.components.zone-chips-test -n laser-show.views.child-context-retention-test` on the merged tree: 95 tests, 918 assertions, 0 failures. The guard still passes once the timeline-closures lane's handlers are in.
- kondo on the 22 changed src/test files, `--fail-level warning`: 0 errors, 0 warnings.

## Is the deletion safe (Read)

- **Readers of `:target-zone`:** `git grep` over src, resources, docs, .clj-kondo, test-resources and scripts. The only readers left are `state/migration.clj` (`old-effect` :68/:73 remaps it, `selector-target` :177 reads it) and the `routing/refs.clj:30-32` docstring. The add-on API (`output/`), `effects.clj`, `params.clj` and `parameter_controls.clj` never named `:zone-group-id` or `:target-zone`, even at the base. No preset in resources has a selector. `:keyframe/set-zone-value`, `kf-zone-*`, `zone-options`, `with-lock` and `zone-selector-visual-editor` have no reader left.
- **Old shows:** `persistent.clj:359` runs `zones-z4` before `keyframe-defaults`. `old-effect` and `selector-target` read the saved params map, not the effect definition, so the empty `:parameters` doesn't change what migration sees. The legacy `selectors.edn`/`preview.edn`/`timeline.edn` fixtures and `migration_test` are unchanged.
- **A selector left behind** (see F1) is harmless now. Its transducer is the identity. `interpolation.clj:48` holds values that aren't numbers, so a keyframed keyword doesn't throw on the per-tick path. `effect_param_ui` renders the `:else` box, and nothing renders when the effect has no parameters. The keyframe panel's `actual-param-key` is nil, so `value-factory` is nil.
- **Paste paths:** `clipboard/payload` is read in exactly four places: grid (`cue-z4`), list (`items-z4` / now `effects-z4`), the effects cell (now `effects-z4`) and the step grid (no effects). Together they cover every way an older build's OS-clipboard text gets in. `comp` runs `effects-z4` before `fresh-ids`, which is the right order.
- **"An empty cell does nothing":** `handle-paste-from-clipboard` has one caller, and that caller passes a transform. Before the change, `accepts?` already refused an empty cell, and `fresh-ids` can't empty one. So the only new empty case is a cell of nothing but selectors. `with-clipboard` then gives `{:state state'}`, or "Nothing to paste here" after an OS read. That matches the list path's `not-empty`.

## The guard calling fn handlers (Read)

It doesn't dispatch for real, and it isn't flaky:
- Every change-prop fn on a native control in `views/` sends synchronously through `events/dispatch!` (`apply-op!`, `send-picked-color!`, the inline fns), and `with-redefs` records those calls.
- The timeline editor's `swap-state` fns (follow toggle, zoom slider) are no-ops under `test-support.desc` (`desc.clj:96-98`).
- The `Platform/runLater` calls in views are in listeners and `:on-created`, not in change props.
- The test runner runs tests one at a time, so the global `with-redefs` can't swallow another test's dispatch.
- A button isn't in `native-controls`, which is why `fn-button` isn't flagged (`:on-action` is still probed on text fields, where commit-field throws and the throw is caught).

## New assertions: what fails them

- `effects_handlers_test` selector test: fails if `effects.clj:62` drops `migration/effects-z4`. Its last check fails if `helpers.clj:224` drops the `empty-cell?` check, because the cell would be overwritten with `{:items []}`.
- `list_handlers_test` selector test: fails if `list.clj:223-224` drops the `effects-z4` step. "Selectors alone paste nothing" fails if the step stays but `not-empty` comes before it.
- `effects_coverage_test:96`: fails if a parameter is registered on `:zone-selector` again.
- `the-guard-sees-a-function-change-handler-test`: fails if `sent` stops calling functions. It is a test of the guard.
- `projector_handlers_test` `(nth late 13)` is still `:modulator/toggle` after the one event was removed (Read).

## Deleted tests: is the fact still held

- `modulator_editor_test/keyframe-zone-value-commits-id-once-test`, the zone half of `keyframe-control-payloads…`, `zone-options-list-all-once-test` and the `with-lock` checks: what they tested is deleted, so they have nothing left to hold.
- `child_context_retention`'s "a new group reaches both zone pickers": see F3.

## Findings

**F1 (nit, Read). `animation/effects/zone.clj:5-11` claims more than the code does.** The docstring says "loading or pasting anything takes every selector out … so no chain holds one". But `zones-z4` (`migration.clj:225-241`) migrates only `:cue-chains` and `:effect-chains`, not `[:chains :projector-effects]` (rig file) or `[:chains :shows]`. In practice the Shows library dates from after Z4, and a selector left in a projector chain is harmless now (see above). But the docstring isn't true as written. Fix: drop "so no chain holds one", or say which chains it covers.

**F2 (nit, Read). `list.clj:223-224`: an older build's effects pasted into an item's effects list lose their routing.** Opening a show turns an item's first enabled selector into its `:target` (`node-z4`), and a cue-items paste does the same (`items-z4`). A paste of the same effects into `[:item-effects …]` only drops the selector. Before the change the pasted selector also did nothing, so this is no regression. It only matters for old clipboard text. Fix: accept it, and say so in the as-built note's deviations.

**F3 (nit, Read). `child_context_retention_test`: the only test that a change to state other than the selection reaches a child whose props didn't change, in the shared parameter editor shown in a window, is deleted.** The remaining block in `unchanged-child-props-still-track-selection-test` checks the same mechanism through a selection and a clipboard change in the list editor. Fix (optional): point the deleted block at the Map cycle's maps picker (`parameter_controls.clj:457`, `subs/zone-maps-list`), with a new map added.

**F4 (nit, Read). Cosmetic.**
- The `keyframe_modulator_panel.clj:31` ns docstring now ends with `"` alone on a line.
- `child_context_retention_test.clj` ends with an extra blank line.
- An effect group that held only selectors pastes as an empty group (`effects-z4` keeps the group). Opening a show does the same, so it's consistent; mention it at most.

Verdict: ship
