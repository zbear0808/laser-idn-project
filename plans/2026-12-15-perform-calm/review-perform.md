# Review: Perform tab (perform-vibes/integration, diff perform-vibes/plans..54fc2b22)

Reviewer: the Perform area (perform.clj, slider_meters, vibe_pads, pattern_pads, switch_pad, trigger_bank, the Perform subs in subs/vibes.clj, css/vibes.clj and css/zones.clj, their tests).

Ran: kondo on the nine touched src/test files (0 errors, 0 warnings); `clj -M:test-ui:mac-arm:test-ui-headless -n laser-show.ui-test.perform-learn-test` (5 tests, 82 assertions, green).

## Findings

### 1. should-fix: the meter's layout runs in its clock painter (*Read*)
`src/laser_show/views/components/slider_meters.clj:28-37`. `fill-width!` sets the graphic's pref width to the label's width from `redraw-meter!`. `ext-clock-redraw`'s default mode (`clock_view.clj:139-148`) only calls the painter when the tick, its staleness or `:user-data` changes. So layout depends on the show clock: with no new tick (test mode, `start-test!` with no clock, or after `show-clock/stop!`) a window resize or a split-pane drag leaves the bar at its old width. A first draw before layout (width 0) skips, and nothing redraws until the next tick. In the app the clock ticks at 60 Hz, so this works there, but only because of the clock. Also `(not= width (.getPrefWidth graphic))` calls the non-inlined `not=` and boxes two doubles per meter per tick (*unverified*, the JIT may remove them).
**Fix:** size it once, outside the painter. Wrap the label in `fx/ext-on-instance-lifecycle` and, in `:on-created`, add one listener on the label's `widthProperty` and `insetsProperty` that sets the graphic's pref width (the node is the target, so it can't go stale). Or bind `prefWidthProperty` to a `Bindings/createDoubleBinding` over the two. Then drop `fill-width!` from `redraw-meter!`. If you keep the compare, write it `(not (== width (.getPrefWidth graphic)))`.

### 2. nit: `midi-bound?` is a whole-state `sub-val` (*Read*)
`src/laser_show/subs/vibes.clj:469-473,483`. `(fx/sub-val context midi-bound?)` runs again on every context change, including the show clock's status events (`show_clock.clj:244`), and walks every trigger-map and macro-map key each time. `vibe-perform-status` already subscribes to the trigger-map (`input-trigger-map`) and the macro-map. **Fix:** compute `:midi-bound?` from those two values in `vibe-perform-status`, which is memoised on their identity.

### 3. nit: learning makes the meter's contents jump (*Read*)
`src/laser_show/css/vibes.clj:208-212`. The 3 px border appears only while a meter learns, so its insets grow by 3 px a side and the bar shrinks (resized on the next tick, see 1). **Fix:** give `.vibe-meter` a transparent 3 px border always, and only change its colour while learning.

### 4. nit: stale docstring (*Read*)
`src/laser_show/views/components/switch_pad.clj:54` says "The Grid tab's strip". Perform mounts it too now.

### 5. nit: README screenshot (*Read*)
`README.md:249`: `docs/images/perform.png` and its caption "with the zone pattern pads below" show the old large row, the energy dots and the Output line.

### 6. nit: test name prefix (*Read*)
`test/laser_show/views/tabs/perform_test.clj:89`: `pc-meter-menus-learn-and-add-test`. The lane-unique prefix rule is for private helpers. On a deftest, `pc-` is noise. **Fix:** name it `meter-menus-learn-and-add-test`.

## Checked, fine
- **Learn flows:** a fader learn ends through the meter's Cancel Learning (learn-for-target matches, as the test checks with "Cancel Learning" enabled) or Esc (`input/keyboard.clj:48`). Learn all's Cancel ends it (*Ran*: `learn-all-cancel-ends-it-test`). Learn all ends with no listener left.
- **Meter menu:** matches §7. Its items are event maps with stable ids. The meter has no press handler, so the pads' `:on-mouse-pressed` is untouched.
- **Add Morph:** it reads `vibe-current-id`. `fader-buttons-add-the-master-and-a-morph-test` selects vibe-2 while the Vibes tab edits vibe-1, so building it on `vibe-editor` would fail with "Add Morph to Shapes".
- **§7 tables:** `learn-prompt-text`, `midi-text` and the hint's `all-learned?` (five roles plus two slots) match. Each case has a unit test, and the UI test drops the hint only once the faders are learned.
- **Pattern strip ids:** there is no clash. `root.clj` `tab-content` mounts only the active tab, so `#pattern-chip-*` exists once at a time. The strip stays mounted while hidden (`switch_pad/strip`).
- **Re-renders:** `whole-map-reads-test` still pins the meters at 0 view runs for unrelated edits. The pads' sub is unchanged.
- **Tests:** they fail without the change (the Perform chips, the hidden Back to show, Add Morph to Lines, the hint). Back to show's fills call `.applyCss`, so there's no CSS race.

VERDICT: fix first (0 blockers, 1 should-fix)
