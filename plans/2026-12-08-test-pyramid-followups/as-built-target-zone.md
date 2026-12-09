# As built: the Target Zone combo (followups item 2)

Branch `test-pyramid-followups/target-zone`, base `origin/master` @ `d3a33a59`.

## What reads `:target-zone` (evidence, at `d3a33a59`)

- **The effect:** `animation/effects/zone.clj` registers `:zone-selector` hidden, with `no-point-xf` (identity): no transducer reads its params. `effects/zone-stage-effect?` is false for it (`effects_test.clj:632`), so the zone stage doesn't either.
- **Routing:** reads `:target` since zones Z4. `routing/refs.clj:30-32` lists `:target-zone` among the keys that are no places.
- **Migration:** reads it only from saved or pasted data (`state/migration.clj` `selector-target`, `old-effect`): it turns an item's first enabled selector into `:target`, then `effects-z4` takes every selector out (`zones-z4` on Open, `items-z4` and `cue-z4` on a cue paste).
- **Saved presets:** `resources/` has no `zone-selector` and no `:target-zone`.
- **Renderer:** `effect_param_ui.clj:101` picked `custom-param-renderers/zone-selector-visual-editor` (the combo, `:417`) for `:ui-hints {:renderer :zone-selector}`. The keyframe panel's `:zone-group-id` path (`keyframe_modulator_panel.clj`, `keyframe_timeline.clj`, `:keyframe/set-zone-value`) served this one parameter, the only `:zone-group-id` one.
- **Gap found:** an effect list's paste (`list.clj` `handle-paste-items`, `:item-effects`) and an effects cell's paste (`effects.clj` `handle-effects-paste-cell`) didn't run `effects-z4`. Text an older build left on the OS clipboard could still put a selector into a chain. That was the only way one reached the editor.
- **The lock:** it never refused the combo's `:chain/update-param`. `show-lock/pattern-edit?` refuses chain edits only on zone patterns and Map cycles, and `:chain/update-param` isn't in `blocked-events`. Checked with the new guard on an effects cell holding a selector: `refused?` was false, and `refused?` was false in the cue chain too. The review's "it keeps showing a refused zone" didn't happen: the combo edited a value nothing reads.

So the combo and the parameter were dead. They are deleted (tier 0/1), and the registration stays, hidden (Z4 decision 13).

## Commits

| Hash | Subject |
|---|---|
| `6ececfa1` | test(applied-controls): the guard calls a function change handler |
| `a4416bb0` | fix(paste): an older build's effects paste without their Zone Selectors |
| `586efb59` | refactor(views): the hidden Zone Selector loses its editor and its parameter |
| `4f228f76` | refactor(views): the keyframe panel's zone path goes with the last zone parameter |
| `10e7978a` | test(applied-controls): the guard's own test pins the probe's other item |

## The guard and fn handlers (how)

`applied_controls_test`'s `unwrapped-refused` now reads what each change prop sends (`sent`). An event map is read as it is. A function is called once, with `events/dispatch!` redefined to record, on a value from `probe`: another item of a combo or choice (or `inc` of a number), the box unticked, the text plus one character, nil for `:on-action`. A function that throws is treated as sending nothing. Cost: no measurable change (the namespace runs in about 0.7 s, as before).

- **Limit, in the ns docstring:** it misses a function that sends only for some other value, one that reads the JavaFX event it gets (commit-field's text fields throw on the nil probe, and commit-field has its own rows), and `:on-created` listeners.
- **It reaches more now.** An instrumented run listed every function handler it calls. The timeline's fps combo, the track mute toggle and the track check boxes send `:timeline/apply-op`, which the lock lets through, so nothing is flagged.

## Tests run (all green at the end)

- **Red, `6ececfa1`:** `the-guard-sees-a-function-change-handler-test` expected the combo and the text field and got `[]`.
- **Red, `a4416bb0`:** `effects-handlers-test/an-old-builds-effects-cell-pastes-without-its-zone-selectors-test` failed twice (`[:zone-selector :scale nil]`). `list-handlers-test/an-old-builds-effects-paste-without-their-zone-selectors-test` failed 8 times, once for each list and clip kind. The two "a paste of selectors alone pastes nothing" checks failed with the empty checks taken out.
- **Unit:** `applied-controls`, `list-handlers`, `effects-handlers`, `menu-handlers`, `helpers`, `state.clipboard`, `keyframe-handlers`, `projector-handlers`, `zone-chips`, `child-context-retention`, `registry-property` (default seeds), `effects-coverage`, `effects-pin`, `effects-test`, `migration`, `persistent`, `legacy-shows`, `subs-test`, `theme`, `comments-test` and `show-lock`.
- **Old shows still open:** `migration-test`, `persistent-test` and `legacy-shows-test` pass unchanged.
- **UI (headless):** `modulator-editor-test` (20 tests) and `clipboard-test` (15 tests).
- **Checks:** kondo `src test --parallel --fail-level warning` finds 0 errors and 0 warnings, and the reflection check passes. In `callgraph dead`, nothing new is test-only: `zone-chips/zone-options` and `with-lock` went test-only, so I deleted them.

## Deviations

- **Beyond the combo:**
  - closing the paste gap (`a4416bb0`), so that no path puts a selector in a live chain;
  - the keyframe `:zone-group-id` path, the five `kf-zone`/segment colours and two theme keys;
  - `zone-chips/zone-options` and `with-lock`. The deleted parameter was all that reached any of these.
- **`handle-paste-from-clipboard`:** its transform is required now (its one caller passes one), and a result that is an empty cell pastes nothing.
- **`child-context-retention-test`:** its custom, keyframed fixture is Set Hue now. Its "a new group reaches both zone pickers" block went with both pickers.
- **No applied-controls row:** the combo is gone, so it gets none.

## Left

- Plan item 2 can be marked done by the integrator.
- The guard's limits above, in the ns docstring.
