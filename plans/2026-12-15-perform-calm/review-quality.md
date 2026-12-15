# Quality review: perform-vibes/integration (perform-vibes/plans..54fc2b22)

Reviewer: quality-review across the whole diff (both lanes plus the merge fix), with the brief's extra checks.

**Ran:** kondo on every changed src and test file (0 errors, 0 warnings); `laser-show.comments-test`, `laser-show.docs-test` and `laser-show.views.vibes-desc-test` (24 tests, 164 assertions, all green).
**Read:** the whole src and test diff, both As built sections, README's Vibe Mode section, `docs/images/vibes.png`, and `dev/laser_show/ui_gallery.clj`.

## Findings

### 1. should-fix: a bare `is` on a UI class right after a state wait, so the check races the render
`test/laser_show/ui_test/vibes_test.clj:408` and `:419` (flash-tab-switches-cue-and-effects-test). Each one is a `(ui/wait-for! #(= :flash-cue (… [:ui :vibes :slot])))` followed by a bare `(is (ui/has-style-class? "#vibe-slot-flash-cue" "vibe-option-active"))`. The render runs after the state write. At :419 the test comes from the HIT tab, which has no switch, so `#vibe-slot-flash-cue` doesn't exist until that render runs. `has-style-class?` on an empty query returns false, so this check can flake on a slow runner. **Fix:** wrap both checks in `ui/wait-for!`. **The assertion fails if** `tab-slot` stops picking `:flash-cue` for a vibe with a cue, or `slot-switch` marks the wrong button active. *Read.*

### 2. should-fix: the "every role learned" check is written twice
`src/laser_show/subs/vibes.clj:484` (`vibe-perform-status` `:all-learned?`) re-implements `library/heard-roles` and `learned` (`src/laser_show/vibes/library.clj:409-416`) as `(every? (fn [role] (some #(library/binds-role? % role) actions)) library/roles)`. Perform's hint and the Vibes checklist step each decide "learned" on their own, so the next change to what counts as a role's binding has to find both. The two copies agree today. **Fix:** make `heard-roles` public, or add a `library/roles-learned?` over the trigger-map actions, and call it from both. *Read.*

### 3. should-fix: the view reads the vibe's slot paths by hand
`src/laser_show/views/tabs/vibes.clj:183` `one-and-fx` reads `[:flash :cue]`, `[:flash :fx]`, `:bed` and `:fx`. That copies `library/slot-paths` (`library.clj:165`), which `slot-cells` already reads, and `tab-text` uses `slot-cells` for HIT and ACCENT. `tab-slots` already names the two slots of each tab. **Fix:** use `(mapv #(library/slot-cells vibe %) (tab-slots tab))`, and test the cue for a non-empty vector instead of nil. *Read.*

### 4. should-fix: README's screenshots show the removed UI
`docs/images/vibes.png` and `docs/images/perform.png` (README.md:247, 249) were last shot in 96e8f3d1. The Vibes image shows the Controls panel, energy dots, "One per grid row", the ↑ ↓ Duplicate Delete buttons, the FLASH cue, BED, FX set and FLASH effects tabs, the Decay/Gate/Sustain row, Rules of thumb and "0 of 5 controls learned". The Perform image's caption still says "zone pattern pads below". **Fix:** re-shoot both from the ui-gallery. *Read.*

### 5. should-fix: a docstring still names the removed Controls panel
`src/laser_show/views/tabs/vibes.clj:339`: the `vibes-tab` docstring says "the vibes and the controls on the left". The merge fixed the ns docstring but missed this one. **Fix:** "the vibes on the left". *Read.*

### 6. should-fix: the role and fader display names are kept in several maps
- `views/tabs/perform.clj:114` `slot-names` (`"INTENSITY"`, `"MORPH"`) is the old `fader-labels`, moved out of subs. It sits beside `subs/vibes.clj:431` `meter-labels` (`"Intensity"`, `"Morph"`).
- `perform.clj:116` `role-name` upper-cases the role. `subs/vibes.clj:99` `vibe-role-labels` already names each pad's role, and `vibes.clj:104` `role-names` is a third map.

They agree today, and the copy was born in this diff. **Fix:** let `vibe-header`'s `:learning` and `vibe-wizard` carry the label from the subs' maps, and delete the view's copies. *Read.*

### 7. nit: `bindings-text`'s `empty-hint` argument is now dead
`views/components/trigger_bank.clj:63`: after this diff every caller passes `""` (`pattern_pads.clj:33`, `toolbar.clj:65`). `vibe_pads.clj:115` now copies its join by hand. **Fix:** drop the argument, and call it from `vibe_pads`. *Read.*

### 8. nit: `switch_pad` fails the deletion test
`views/components/switch_pad.clj`: with `large` and `row` gone, `pattern_pads` is its only caller.
- `strip`'s h-box branch is dead: its only call passes `:flow? true`.
- `strip`'s docstring says "The Grid tab's strip", but Perform shows it too.
- `small` and `small-text` are named against a large pad that no longer exists.

**Fix:** fold it into `pattern_pads` (about 180 lines together), or at least drop the dead branch and fix the docstring. *Read.*

### 9. nit: small leftovers
- `views/tabs/vibes.clj:358-361`: the left scroll-pane's v-box (spacing 18) now wraps one child. Make `vibe-list` the content.
- `vibes/library.clj:161`: the `slots` docstring says "in the Vibes tab's order", but the tab now orders by `tabs`.
- `vibes/library.clj:536, :541`: the lint still says "FLASH cue A6 …" and "BED B1 …", but the tabs are now FLASH (A cue) and BACKGROUND.
- `test/laser_show/routing/rig_shows/starter.edn:31, 47`: still saves `:energy`, and nothing reads it. The no-compat rule says delete it.

## Checks with nothing to report
- **Files past 1,000 lines:** none in src. `test/laser_show/subs/vibes_test.clj` went from 977 to 1,010 lines; the 1,000-line rule only covers src.
- **Comments:** none (comments-test green).
- **`or` defaults:** only boolean `or`s on `:disable`.
- **Hand-made finite checks:** none.
- **A bad saved `:beats`:** `vibe-role-defaults` fills it on open, so `length-text` is safe.
- **New session state:** none. `[:ui :vibes :slot]` defaults to `:hit`, `set-slot` validates it, and `slot-tab` covers all six slots.
- **Stale closures:** every event map carries stable ids. The `applied-control` `on-change` fns close over stable ids only, and are keyed `[id role]`.
- **Leftover references** to vibe-control, energy dots, Rules of thumb, pattern-pad-row and vibe-output: none in src, test, dev or docs, apart from items 4, 5 and 9.
- **Copied test helpers between the lanes:** none. perform-learn-test prefixes its helpers `pc-` and vibes-test prefixes its helper `vc-`; `pc-role-name` is a test oracle, so it may copy the map.

## Copies, grouped
- **Role learned:** `library/heard-roles` and `vibe-perform-status` (item 2).
- **Slot paths:** `library/slot-paths` and `vibes-tab/one-and-fx` (item 3).
- **Display names:** `perform/slot-names` and `subs/meter-labels`; `perform/role-name`, `subs/vibe-role-labels` and `vibes-tab/role-names` (item 6).
- **Binding text join:** `trigger-bank/bindings-text` and `vibe_pads.clj:115` (item 7).

VERDICT: fix first (0 blockers, 6 should-fix)
