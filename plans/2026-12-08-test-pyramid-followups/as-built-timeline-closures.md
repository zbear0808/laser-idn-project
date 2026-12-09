# As built: lane timeline-closures (follow-ups item 4, and item 3's now-playing and timeline F9 tests)

**Branch:** `test-pyramid-followups/timeline-closures`, from `origin/master` @ `d3a33a59`. **Plan:** `plans/2026-12-08-test-pyramid-followups.md` items 4 and 3 (the F9 render-only tests in this lane's files). Citations re-checked at `d3a33a59`: review-tl N2's snap combo is `timeline_editor.clj:601-613`, the fps combo `inspector.clj:391-398`, the release `timeline_editor.clj:670-677`.

## Commits

| Hash | Subject |
|---|---|
| `c5daf5a8` | fix(timeline): the snap combo keeps showing its value after a tempo change in time mode |
| `8e6717c2` | fix(timeline): the inspector's frame rate and the detail panel's height drop the same value in the handler |
| `0d7f65a9` | test(now-playing): the TC chip and HELD move to the description tier |
| `91cd03fe` | test(timeline): the tempo readout on a bad lock moves to the description tier |
| `36e464ef` | refactor: deslop test-pyramid-followups/timeline-closures |

## What was built

### (a) The snap combo after a tempo change (review-tl N2)

The bug was worse than the review's probe showed. The probe used a plain ComboBox. In the app, a tempo change in time mode left the combo's **value nil**: the box went blank and showed no grid. cljfx never set the value again, because the desc's `:value` (2.0) hadn't changed. The state kept 2.0, so snapping still worked.

- **Fix.** The items are now the `[label beats]` options. The value is the option it matches, or a `[text beats]` of its own, so the value changes whenever the items do. A `StringConverter` shows the label. This replaces the button cell and cell factory, because JavaFX draws a value that isn't among the items through the converter and never calls the cell. `handle-set-snap` takes the beats from the item (`cue-timing/finite`) and ignores anything else, such as the nil the combo sends while its items change.
- **Red first:**
  - The new UI test `snap-combo-highlights-what-it-shows-after-a-tempo-change-test` timed out at 60 BPM: the box showed nil, not "2.00". I ran it again with the new text reader on the old src, and it was still red.
  - `set-snap-from-the-combo-test` had 2 failures: the item was ignored, and a bare number was taken.
  - Both are green after the fix. The test covers 120 → 60 → 90 → 120 BPM, checks the highlight index (-1 when the value isn't an item), and checks that the value stays.

### (b) Closures to event maps whose handler drops the same value

- **The fps combo** sends `{:event/type :timeline/set-tc-fps :show-id …}`. NEW `handle-set-tc-fps` is a show handler. It reads the pick from `:fx/event`, and does nothing for the rate the show already has (the default included, `==`), for nil, or for anything that isn't a frame rate.
- **The detail panel's release** always dispatches its height. `handle-set-detail-height` leaves state identical when the clamped height equals the current one. The old guard compared against the height at the press.
- **Red first:**
  - `set-tc-fps-from-the-combo-test`: 10 failures (no such event).
  - `set-detail-height-clamps-test`: 3 failures (the same height wrote new state).
  - `inspector-test/frame-rate-combo-sends-the-show-and-its-pick-test`: 1 failure (the handler was a fn).
  - All green after.
- The inspector UI test gains one pick through the combo: one undo step. This is a wiring check, not red first.

### (c) F9 render-only tests moved to the desc tier

| UI test (deleted) | Desc test now | What fails it |
|---|---|---|
| `ui-test.now-playing-test/timecode-show-disables-transport-test` | `views.components.now-playing-test/timecode-show-disables-transport-test` | ⏭ never disabled (checked, reverted) |
| `ui-test.now-playing-test/held-chip-while-stopped-test` | `…now-playing-test/held-chip-while-stopped-test`: ⏯, Stop and Play through `desc/run` | HELD always visible (checked, reverted) |
| `ui-test.timeline-editor-test/timeline-tempo-readout-agrees-with-the-ruler-on-a-bad-lock` | `…timeline-editor-test/tempo-readout-agrees-with-the-ruler-on-a-bad-lock-test`: renders `timeline-editor` on a context; checks the label, the approx class and the readout's ≈ timecode | the label's approx class dropped (checked, reverted) |

CI times for these weren't at hand in this worktree. Each deleted test cost one `with-app` mount.

## Tests run

- **Unit:** `timeline-handlers-test`, `inspector-test`, `now-playing-test`, `timeline-editor-test` (views), `routing-contract-test`, `comments-test` and `desc-test`: 95 tests, 902 assertions, 0 failures.
- **UI:** `-n laser-show.ui-test.timeline-editor-test -n laser-show.ui-test.now-playing-test`: 47 tests, 358 assertions, 0 failures.
- **Checks:** kondo on `src test scripts` at `--fail-level warning`: 0 errors, 0 warnings. The reflection check passed.

## Deviations

- **Handler files.** `events/handlers/timeline.clj` and `test/laser_show/events/timeline_handlers_test.clj` were edited. The brief names timeline views and two tests, but (b) needs a handler that drops the same value.
- **The release is still a fn.** The height comes from the gesture (the press atom and the MouseEvent), which a pure handler can't read. The fn now dispatches unconditionally, and the same-value rule lives in the handler.
- **`footer-target-and-pattern-on-a-show-test` stays.** It fires the Target chip's items and checks the undo label, so it needs its mount anyway. Moving its render-only blocks would save nothing.

## Left

- `ui-test.shows-cdj-views-test` holds the other two F9 tests on these views: `now-playing-shows-cdj-deck` and `inspector-alignment-without-track-or-tempo` (all but its clicks). That file isn't this lane's. The now-playing one fits the `bar` helper in `views.components.now-playing-test`.
- The inspector's other closures that dispatch (the track combo, Muted, Loop, the swatches, Auto, Lock and Follow) are outside item 4.
