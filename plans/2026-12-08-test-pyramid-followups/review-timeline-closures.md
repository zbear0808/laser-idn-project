# Review: lane timeline-closures (follow-ups item 4, item 3's now-playing/timeline F9 tests)

**Range:** `git diff 0e81b1ab...test-pyramid-followups/timeline-closures` (commits c5daf5a8…36e464ef), read on `test-pyramid-followups/integration` @ `a3ce4cbc`. The lane's files are the same on the integration tip (no merge drift in them).
**Severity:** blocker / should-fix / nit.

## Ran

- `clj -M:mac-arm:test -n laser-show.events.timeline-handlers-test -n laser-show.views.components.now-playing-test -n laser-show.views.components.visual-editors.timeline-editor-test -n laser-show.views.components.visual-editors.timeline.inspector-test`: 78 tests, 757 assertions, 0 failures.
- kondo on the 9 changed src/test files, `--fail-level warning`: 0 errors, 0 warnings. The two infos are older code.
- No UI suites (brief).

## Findings

### S1 (should-fix, Read): the 90 BPM snap check can pass before the render arrives
`test/laser_show/ui_test/timeline_editor_test.clj:197-200` (`snap-combo-highlights-what-it-shows-after-a-tempo-change-test`). After `:timing/set-bpm 90`, the test waits on **raw state** (`[:timing :bpm]` = 90), runs `ui/sync-fx!`, and then makes one bare `is` that the box still shows `["2.00" -1]`. That is the 60 BPM rendering, so the check passes whether or not the 90 BPM render has happened. It would also pass if the items didn't follow the tempo at all.
This is the step that matters most. At 60 → 90 the desc's `:value` (`["2.00" 2.0]`) doesn't change while `:items` do, which is exactly the shape of the original N2 bug. At 120 → 60 the value desc changes too, so that step can't show the bug.
**Fix:** wait for something only the 90 BPM render produces, then assert. For example, the combo's items hold the 90 BPM options (`["1 s" 1.5]` at index 2: `(ui/on-fx-thread #(vec (.getItems combo)))`). Then check `["2.00" -1]`.

### N1 (nit, Read): `disabled?` sees only the node's own `:disable`
`test/laser_show/views/components/now_playing_test.clj:40,56`. `(not (disabled? chased "now-playing-edit"))` is close to vacuous: the edit button's desc has no `:disable` key (`now_playing.clj:206-208`), so the check holds for any disable set on an ancestor, such as the bar's h-box. The deleted UI test's `ui/assert-enabled!` read `isDisabled`, which includes ancestors. The positive checks (seek, ⏮, ⏭, Stop disabled) are held. What fails them is dropping `:disable chased?` or `:disable tc?` (`now_playing.clj:109,149,173,177`).
**Fix (optional):** an ancestor-aware helper in `test-support.desc` (like `showing` for `:visible`), or accept the weaker check.

### N2 (nit, Read): the snap combo is picked by the item's `str`
`timeline_editor_test.clj:179` selects with `(str ["1/8" 0.5])`. `testfx/select!` matches `(str item)` or `:name`, although its docstring says "by its displayed value". The test reads as data, not as what the user picks ("1/8"). **Fix (optional):** let `select!` also match the combo's converter text (`(.toString (.getConverter combo) %)`), then select "1/8".

## Checked, no finding

- **Snap combo `[label beats]` + StringConverter** (`timeline_editor.clj:386-395,613-616`):
  - Equality: `snap-item` returns the option vector itself, so `.equals` with the item holds. The fallback `[(format "%.3g" v) v]` is in no list, which gives index -1.
  - Whenever the matched item leaves the list (a tempo, fps or mode change), the value desc changes too, so cljfx sets it again. Mode switches always change the label.
  - When the item stays (an fps change with "1 s" picked), JavaFX's setAll path keeps it.
  - The nil and the re-sent items the combo fires go to `handle-set-snap`, where `snap-item-beats` maps nil to nil. A re-sent item carries the same beats: identical state, no loop.
  - A value within 1e-9 of an option is rewritten once to the option's beats (a pref, no undo step), then it settles.
  - A NaN or Inf snap value renders as `["NaN" NaN]` and doesn't throw. The prefs are session-only (`domains.clj:218`, "not saved"), so no file value reaches it.
  - The converter's `toString` on nil gives "".
- **`handle-set-snap`** (`timeline.clj:79-92`). An item with NaN, text or no beats, a bare number, or nil changes nothing. What fails the tests:
  - reverting to `number?`: the bare 0.5 is then taken;
  - dropping `finite`: the NaN item is then taken.
- **`handle-set-tc-fps`** (`timeline.clj:164-169`):
  - `frame-rate?` guards `==`, so nil, "25", NaN and 48 neither throw nor edit.
  - The default 30 with no key would `assoc` a new key without the `==` guard. The `[s0 30]` and `[s25 25.0]` cases fail if the guard goes; `[s25 25]` alone wouldn't, because small Longs are identical.
  - Undo: one step, through `op-effects` and `:history/description`. The UI test adds a wiring check.
  - Show lock: not in `blocked-events`, like `:timeline/apply-op`, which the closure dispatched before. Behaviour is unchanged.
  - A missing show is refused by `handle-show-event`.
- **`handle-set-detail-height`** (`timeline.clj:98-101`): clamps first (`finite-in`, so NaN gives the default), then leaves state identical when the height equals the pref. Dropping the guard fails `[base-state 300.0]` (a new boxed Double). The release now always dispatches, and a click with no drag is a no-op in the handler.
- **The moved desc tests hold the same facts:**
  - The TC chip and transport test: all of the UI test's checks, plus the title.
  - HELD: the same `:shows/toggle-play`, `:transport/stop` and `:transport/play` events, through `desc/run` with no pipeline. "Stop holds the show" reads the same active-cue.
  - The bad-lock tempo: the editor gets the raw `subs/show-cue` in the app (`timeline_cue_editor.clj:61,78`), just as the test passes it. It adds a locked case for contrast, and asserts the exact `≈00:00:00:00` where the old test used a regex. What fails it: dropping `tl-readout-approx`, or reading the raw lock.
- AGENTS.md: no comments, no private docstrings, no new `or` default, no kondo bans, and the dependency direction is kept.

Verdict: ship after fixes (S1).
