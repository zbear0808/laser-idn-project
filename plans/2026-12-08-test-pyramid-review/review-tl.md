# Review: lane `tl` (fc4caa0a..test-pyramid/tl)

Reviewer, read-only. Range `git diff fc4caa0a..test-pyramid/tl` (as-built-tl.md), read at `22d3ddbe`. Severity: blocker / should-fix / nit.

**Verdict: ship.** No blocker and no should-fix. Five nits below, none of which changes behaviour a user would hit.

## Findings

### N1 (nit): `handle-set-effect-enabled` applies whatever `:op` the event carries
`src/laser_show/events/handlers/timeline.clj:149-151`. The handler does `(op-effects state show-id (assoc op :enabled? (boolean (:fx/event event))))`, so the event's type promises a switch, but the handler runs any op the map carries: `{:op :remove-effect}` would remove the effect. And an event sent without `:fx/event` turns the effect off. The only sender today is `device_chain.clj:60`, which builds the right op, so nothing is wrong now. It is only a loose event shape.
**Fix:** pin the op in the handler: `(assoc op :op :set-effect-enabled :enabled? …)`. Better, flatten the event to `{:event/type :timeline/set-effect-enabled :show-id … :clip-id|:track-id … :effect-instance-id …}` and build the op in the handler. *Read.*

### N2 (nit): in time-ruler mode the snap combo's highlighted item can go stale after a tempo change
`src/laser_show/views/components/visual_editors/timeline_editor.clj:608-613`. In time mode the items are now doubles that depend on the tempo (`snap-options`, `:378-383`), where before they were constant labels. I probed a JavaFX ComboBox, headless, in a scratch script outside the repo:
- Setup: items `[0.08 0.5 2.0 10.0]`, value `2.0`, then `.setAll` with the 60 BPM items `[0.04 0.25 1.0 5.0]`.
- Result: the value stays `2.0`, which is right, and the button cell shows `"2.00"` as before. But the selected index stays 2, so the popup highlights "1 s". Before, the index was -1.
- No value-changed event fires, so no state changes. Going back to bar mode fires none either.

This is cosmetic only. **Fix:** accept it, or clear the selection index when the value isn't among the items. *Ran (probe).*

### N3 (nit): the new public `clock-texts` keeps `(or length 0.0)` and `(or tc-start 0.0)` defaults
`src/laser_show/views/components/now_playing.clj:36-43`. This is moved code, and the as-built note says why it stayed. But the moved code is now a public fn whose defaults are hidden, and AGENTS.md says to clean these up in code you touch. Its unit test never passes nil.
**Fix:** put the default once, where the map is made, in `subs.clj:2724,2727` (`now-playing-show`). Nothing else reads the map's `:tc-start`: it goes only to the bar's `:user-data` (`now_playing.clj:105`). *Read.*

### N4 (nit): two new UI undo-count assertions catch little
Neither assertion pins the "same value, nothing sent" rule. The unit tests do that. Name what each one catches in the as-built note, or drop it.
- `test/laser_show/ui_test/timeline_editor_test.clj:512-517`: the card switch's `(= (inc steps) (undo-count))`. Only a double dispatch from one click would fail it. When the click's own re-render sets `:selected false`, the check box is already false, so the listener doesn't fire again.
- `:175`: the snap combo's `(= steps (undo-count))`. Snap prefs are under `[:ui]`, not the document, so no plausible src change makes it fail.

The button-cell text check at `:171-173` is the one that tests the new risk, the display by name, and it is good. *Read.*

### N5 (nit): docstring line break
`src/laser_show/views/tabs/perform.clj:84-85`: "(subs/recording-\n status)" reads as `subs/recording- status`. Keep `subs/recording-status` on one line. *Read.*

## Checked and holding

- **canvas-input moved unchanged** (*Ran*). I read all 12 moved vars as forms, from `fc4caa0a:timeline_editor.clj` and from `test-pyramid/tl:canvas_input.clj`, then dropped the docstrings and treated `defn-` as `defn`. All 12 are equal: `gesture-view`, `preview-value`, `hit`, `row-track-id`, `main-range-on`, `on-press`, `on-drag`, `on-release`, `on-hover`, `clip-menu-items`, `on-context-menu` and `on-key`. The 3 private ones have no docstring. `drop-at` now calls `input/hit`, and the canvas passes `input/on-*`. The namespace is in `views/`, not `timeline/`, and the as-built note explains why: it needs `KeyCode` and `shortcuts`.
- **`:timeline/set-effect-enabled`** (*Read*, *Ran*):
  - Routing: it is a show handler, so `handle-show-event` checks that the show exists.
  - Undo label: `op-effects` sets "Toggle Effect" (`model.clj:1412`), the same label as before. A same-value event returns the identical state, so it adds no undo step and doesn't clear the redo stack. That makes the undo echo, where re-rendering `:selected` fires the listener, harmless.
  - Show lock: `:timeline/apply-op` isn't in `show-lock/blocked-events`, so timeline edits go through under the lock. Leaving the new event out of the list is consistent.
  - Never-sent check: `routing-contract-test/every-branch-is-sent-test` and the literal-branch tests pass, because `device_chain.clj:60` sends the type as a literal inside an `assoc`.
  - Stale closures: the event map carries stable ids (show, clip or track, effect instance), and the card is keyed by the effect instance id (`device_chain.clj:181`). Compared with the old closure, the behaviour is the same: the old one compared against the render's `enabled?`, and the handler now compares against the current state.
- **`handle-set-snap`** (*Read*, *Ran*): `(number? e)` only sees combo items, and the snap prefs aren't saved (domains `:timeline-prefs`, "not saved"), so neither a file nor a device can feed it a NaN. `first-some` replaces `(or value current)` with the same result. The `setValue(null)` and `setValue(item)` pair that JavaFX's `setAll` can fire comes out as two no-ops. The `set-snap-from-the-combo-test` assertions fail if the number `:fx/event` is ignored or the identical-state check is dropped (red first, as the as-built note says).
- **Fired-drag tests can still fail** (*Read*):
  - The held drag's `(= 300.0 pref)` fails if the height commits during the drag rather than on release.
  - Both tests wait for the pref at 380 after a fired drag, which fails if the strip's drag or release handler breaks.
  - The real robot drag at the end, 20 px in 2 px steps to 400, fails if the 5 px strip is missed. The test is `^:os-specific`.
- **Deleted UI assertions: each rule is held, and each claimed src change fails its unit test** (*Read*):
  - Shortcut+Up: the `on-key-table` `:prev` row, against a `:direction` change.
  - The clip-click comp and the no-range cursor: the `on-release` rows, with `on-press` through the real `gesture/start`/`finish`.
  - Select All leaving hidden lanes: the `(value-with false …)` case gives `[:m1 :c2]` without `(filter shown)`, so it fails.
  - The press mark: `layout-test/hit-test-lane-rows-and-marks-test`.
  - The main-lane menu: `clip-menu-items-test`.
  - No menu off a clip: `on-context-menu-test`, and `canvas_interaction.clj:323` opens a transaction only with `:drag-start` and `history-transaction?`, which is false here. So the deleted "no open transaction" check is held by construction.
  - The inspector fields: `number-fields-refuse…` covers loop start, tempo and clip start against NaN, ±Infinity, 1e999 and text; tc-start: the new test (dropping the `parse-tc` guard → fails).
  - The count-in "replaced": dropping `(= session-id session)` makes `counting-in?` return true through `(some? count-in-at)`, so it fails.
- **Painter text** (*Read*): `clock-texts`, `rec-texts`/`rec-text` and `count-in-text` are pure and match the code they replaced. `:user-data` has the same keys through `merge`.
- **Rules** (*Read*): no comments; no new `:or`; no safety-stage file touched; kondo and the comments test are green per the as-built note. `timeline_editor.clj` is at 877 lines.

## Ran

`clj -M:mac-arm:test` on the merged tree (HEAD `97dd88ac`, which contains tl):
- Namespaces: `timeline-handlers-test`, `canvas-input-test`, `routing-contract-test`, `inspector-test`, `now-playing-test`, `perform-test`, `timeline-editor-test`.
- Result: 83 tests, 784 assertions, 0 failures.

I also ran one scratch JavaFX ComboBox probe for N2. I ran no UI suites.
