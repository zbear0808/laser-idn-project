# As built: lane ui-b (description tier and the show lock)

**Branch:** `test-pyramid/ui-b`, from `test-pyramid-review/review` @ `fc4caa0a`. **Plan:** `10-build.md` § 4 (ui-b), 01 F3, F9, F10, verify-a F3.

## Commits

| Commit | What |
|---|---|
| `c73e9fd2` | `test-support.desc` (render, by-id, components …) and its own test |
| `71d51d72` | `applied-value-test`: the refusal and the applied edit on each control kind, and a gesture/slider |
| `ca819d5c` | `views.applied-controls-test`: the table of show-lock refused controls and the unwrapped-control guard |
| `9b796307` | The show-lock refusal family shrunk to one refusal per feature, plus verify-a's extra checks |
| `7e86d6ef`, `8d69b8f3` | Render-only UI tests moved to `views/*-desc-test` (Perform rows and audience marks; toolbar status, grid hints, the Pattern chip, stored-pattern pads, the Vibes lint count) |
| last | `refactor: deslop test-pyramid/ui-b` |

## What was built

- **`test/laser_show/test_support/desc.clj`.** `render` calls each function component on a real `fx/create-context` and puts its result in its place. It walks through `:children :content :graphic :tooltip :context-menu :items :menus :tabs :buttons :top :bottom :left :right :center :header :placeholder :root :scene`. An ext (anything whose `:fx/type` is neither a keyword nor a fn) stays in the tree. None of its callbacks run, and only the descriptions it wraps (`:desc`, `:refs`) are rendered. A cell factory's `:describe`, an `ext-instance-factory`'s `:create` and `ext-get-env` are never called. `starter-state` is the UI tests' starter with the registries published. `run` applies handlers and follows `:dispatch`/`:dispatch-n`, with no pipeline. The readers are `by-id`, `components` (which reads `::from` metadata, innermost first), `showing`, `visible?`, `texts`, `tooltip`, `classes`, `style-classes` and `with-class`. `desc-test` pins what is expanded and what stays.
  - *Deviation:* the plan says to leave exts opaque. I render the descriptions an ext wraps, but never its callbacks. Without that, `main-layout`, `applied-control` and `gesture/slider` (all `ext-on-instance-lifecycle`) would hide the whole tree. The test pins the rule.
- **`ui-test.applied-value-test`.**
  - `each-control-kind-shows-the-applied-value-test` covers check box, radio button, toggle button, check menu item, radio menu item, combo, choice box, slider, text field and colour picker (which sends its own pick). All ten are in one window, so the whole table costs one settle. Each one: the edit is sent once, then it shows what applies and that sends nothing; an edit that applies stays, and its render sends nothing; the listeners go when the controls do.
  - `gesture-slider-shows-the-applied-value-after-its-press-test`: the slider is held past settle-ms while pressed, then shows what applies; the begin, edit and commit are sent once each.
  - *Red check:* binding the ChoiceBox's `:value` to `showingProperty` in `applied_value.clj` failed `each-control-kind` (I reverted it).
- **`views.applied-controls-test`** (unit, about 0.7 s). It renders the Projectors tab (strip On box, tags, Exclude, name, middle, split width), an add-on driver's choice and check box and LSPS's port, the Zone Groups tab (All, a custom group, a virtual projector), the Vibes tab (Allow audience, the name field, Solo), the pattern window (follow pads, the gesture rate slider, step-on, path, ∿, a modulator's toggle/period/unit/type, the keyframe settings and a keyframe's value), the Map cycle's Every, the grid's pad-bar menu items, the cue editor's target chip and Combine, and a zone map's override.
  - Each row checks that the control is wrapped in `applied-control` (or is a `commit-field`), at its address or id, shows the stored value, and that its edit is an event of the expected type that `show-lock/wrap-show-lock` refuses.
  - Each view also checks that no native control sends a refused event map unwrapped.
  - *Red check:* replacing Vibes' Allow audience with a plain check box carrying `:on-selected-changed {:event/type :vibe/set-option …}` failed both the guard and its row (I reverted it).

## Tests shrunk or deleted, and where their assertions went

The holders are the same for every refusal I removed:
- **(a) Notice text, (b) value unchanged, (c) no undo step.** `events.show-lock-test/locked-blocks-structure-edits-test` asserts that a refused event changes only the notice, for every blocked event it lists. `locked-zone-pattern-edits-are-refused-test` does the same for `pattern-edit?`. `applied-controls-test`'s row asserts that the lock refuses this control's event. Removing the type from `show-lock/blocked-events`, or `"keyframe"` from `chain-edit-namespaces`, fails the row.
- **(d) The control shows what applies.** The kind's `applied-value-test` case, plus the row's "wrapped" and "shows the stored value" checks. Unwrapping the control in its view fails the row and the guard. Breaking the kind's branch in `applied_value.clj` fails the kind's case.
- **(e) Unlocked, it applies once with one undo step.** `applied-value-test`'s "one that applies stays, sent once" holds the adapter's part. `events.history-handlers-test/discrete-event-automatic-history-test` and `state.history-walk-test` hold the one undo step.

| Test (CI Linux s before → local s after, busy Mac) | Kept | Removed → row in `applied-controls-test` |
|---|---|---|
| `zone-patterns-test/locked-pattern-controls-and-pad-timing…` (5.13 → 2.62) | Source radio refused, and a re-click sending nothing; the odd-even pad's bar item refused and re-opened; a pad press going through; no undo step | follow pads, Map cycle Every, the chase and CYCLE bar items |
| `zone-patterns-test/locked-numeric-controls…` (4.02 → 0.72) | modulator period pressed on its track, refused, then applied once | rate slider, step-on, path, ∿, time unit, type, and their unlocked edits |
| `zone-patterns-test/locked-keyframe-settings…` (3.03 → 0.77) | a keyframe's value pressed on its track, refused, then applied once | period, restart on, interp, enable, and their unlocked edits |
| `vibes-test/locked-vibe-options-and-name…` (4.18 → 1.95) | the name (commit-field) refused; the same name spelled otherwise | Allow audience, Solo ×2, unlocked clicks |
| `rig-strip-test/locked-inspector-and-rig-settings…` (3.88 → 2.04) | per-character typing; rebinding to Laser B before the settle | tags on and off, Exclude with the All mark and the offer, middle, split width with its label |
| `zone-groups-tab-test/locked-member-boxes-reflect-the-rig-test` (3.51 → 1.60) | a custom group's box refused; a click on a row's label | All's box, the VP's box, the unlocked toggles with `Thread/sleep` |
| `projector-drivers-test/show-lock-refuses-a-driver-choice-or-check-box-test` (2.16 → 1.61) | both refusals, the box's own notice | unlocked section with `Thread/sleep 400` |
| `zones-test/locked-combine-and-override…` → `locked-combine-shows-applied-targets-test` (1.18 → 0.77) | Combine open: refused and still open | the override's zone |

`rig-strip-test/locked-on-box…` (1.54) and `projector-drivers-test/show-lock-refuses-a-driver-config-edit-test` (1.67) are unchanged. Each is already a single refusal, and the second is commit-field's put-back under the lock, which has no unit test at HEAD (that is ui-a's).

**Render-only UI tests moved (CI Linux s before → unit s after):**
- `perform-test`: `map-row…` (0.62 → 0.016), `pattern-row…` (0.71 → 0.026), `audience-badge-and-pad-mark-test` (0.84 → 0.020). The scene-y order check becomes the order of the rows in the description.
- `toolbar-test/toolbar-follows-published-start-progress-test` (0.88 → 0.043). The status goes straight into `output-runtime/status-path`. The `:output/status` → `:output/write-status` path keeps its tests in `events.core-test` and `output-sync-test`.
- `grid-test/hints-describe-the-clicks-test` (0.62 → 0.060).
- `zone-patterns-test`: `footer-chip-menu-names-the-zones-test` (0.24 → 0.009), `stored-pattern-and-cycle-show-pads-without-running-test` (0.51 → 0.057).
- `vibes-test/vibes-tab-label-counts-lint-errors-test` (0.50 → 0.027).

Each assertion moved, with two differences (review-ui-b F6): Perform's "no zone again: gone" and "none again: gone" transitions went, since for a pure view they are the first "none" case again; and "another vibe" now selects it with `:vibe/select` rather than clicking `#vibe-chip-vibe-2`. The lockable-controls table's row 1 ("follow pads") was the Numeric list's `param-follow-pads-check`, not the visual editor's `#zone-pattern-follow-pads`; the fix round (`as-built-fixes.md`) adds the Visual window's rows.

Linux CI saving, estimated: about 22 s from F3 (35.5 s → about 13 s, plus about 2.3 s of new adapter UI tests) and about 4.9 s from F9. The local times are from a Mac shared with four lanes, so they are not evidence.

## Tests run

- Unit: `desc-test`, `applied-controls-test`, the six `*-desc-test`, `show-lock-test` and `comments-test`: green.
- UI namespaces `applied-value`, `zone-patterns`, `vibes`, `rig-strip`, `zone-groups-tab`, `projector-drivers`, `zones`, `perform`, `toolbar` and `grid`: 154 tests, 0 failures.
- kondo `src test scripts --fail-level warning`: 0. No src change, so no reflection check.

## Skipped, and why

- **F9 tests left as they are:**
  - `shows-cdj-views` sync column: TableView cells come from `:describe`, which `desc` never calls.
  - now-playing and alignment: tl's views; painter text and a click.
  - The Perform meters (`:461`, `:702`): router → input store → tick, not render-only.
  - `cue-load` (all): the show clock's estimate.
  - The zones chip and footer tests, and `past-lanes`: they fire menu items and check undo labels.
  - `step-grid/rows-say-where-they-go`: it counts the fold's `sub-ctx` calls on a mounted tree, and reads a disabled ancestor.
  - The pending pad: "no clock, it stays lit" is the node's blink redraw.
  - `grid-and-effects-tabs-show-no-vibe-marks`: it reads every node's classes, skins included.
  - The Vibes and Perform tabs' first tests stay as each tab's smoke test.
- **Open** (10-build §4 ui-b says so): these F9 vars and F10.
- **F10 (strings through their pure fns) is not done**, for time. Left: `grid_test :169`, `:532`; `vibes_test` reaction menus and checklist; `zone_patterns_test` chip and tooltip text.
