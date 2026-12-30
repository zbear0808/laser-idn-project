# Keyframe Period: type it, and start it at the clip's length

**Status:** Built, not merged (2026-12-29)   **Last verified against:** 689221b04
**Depends on:** none   **Supersedes:** none   **Related findings:** 2026-12-28-timeline-user-walks #8; 2026-12-03-ux-review BL-12 (its beat buttons stay there)

Tier 1. Two phases, both built on `timeline-walk-fixes/keyframes` ([As built](#as-built)). **Next is the merge**, then walk P2 again. No owner questions. Saved shows keep their shape. Paths are under `src/laser_show/`; `panel` is `views/components/visual_editors/keyframe_modulator_panel.clj`. The plan was read, not run; As built says what running it showed.

## What happens now
- **Typing.** cljfx's `:spinner` isn't editable unless told, and none of the five in `src/` is: Period, Repeats and Scroll (`panel:158`), a keyframe's Value (`panel:303`), Link latency (`views/components/link_settings.clj:91`), Grid Warp's Columns and Rows (`views/components/visual_editors/custom_param_renderers.clj:308`).
- **The start.** The report blames every new animation; only the **Keyframes** tick does it (pictures 49 and 50 of P2). `handle-toggle-enabled` (`events/handlers/keyframe.clj:93`) copies `kf/default-config` (`animation/keyframes.clj:20`): 4 beats, looping. **+ Automation → Poses** already plays once over the clip (`first-pose`, `timeline/poses.clj:74`), but only effects that set several values at once offer it, so not Intensity.

## P1 · Type in every spinner
- **NEW** `views/components/number_spinner.clj`, `number-spinner` `{:id :address :value :min :max :step :whole? :pref-width :disable :on-change}`: an `applied-control` (`views/components/applied_value.clj:157`) over an editable spinner. All five sites use it. `:editable true` alone isn't enough: in JavaFX 28, leaving the box commits its rounded text (1.3333 becomes 1.33, an edit nobody made), and "abc" with Enter throws.
- Its converter shows `phrases/number-text` (`common/text.clj:31`), and nil as "". It reads with `phrases/parse-number-text` (`:52`), clamped to min and max, an int for `:whole?`. It gives nil, no edit, for text that isn't a number or that reads the same as `:value`; `applied-control` then puts the stored value back.
- Period from 4, range 0.25 to 64: `"0.5"` → 0.5 · `"100"` → 64 · `"abc"`, `""`, `"4.00"` → no edit, shows 4. From 1.3333, `"1.33"` → no edit.
- `rebound!` (`applied_value.clj:125`) also calls the spinner's `.cancelEdit`, so half-typed text never lands on the next effect selected.
- ⌘/Ctrl+Z with nothing half-typed is the app's Undo: `commit-field`'s `undo-filter` (`views/components/commit_field.clj:31`) made to serve both.
- Keep: one undo step per edit, the arrows, the show lock putting a refused value back.
- **Tests** (TestFX, headless): `applied-value-test/spinner-shows-the-applied-value-test` gets the table above, on Enter and on leaving, and a new address dropping typed text. `modulator-editor-test/period-unit-and-loop-are-stored-test` gets 0.5 typed with Enter, then Undo. `applied-controls-test` and `calibration-editor-test` stay green.

## P2 · Ticking Keyframes on a clip plays once over the clip
- `first-pose` takes a list of beats. **NEW** `poses/started [fx window]` uses it to put a pose at each end of the clip, both holding the effect's values now. `handle-toggle-enabled` calls it when `config`'s `:domain` is `:timeline-items`, with `automation/envelope-window` (`timeline/automation.clj:207`) of the clip at `(first effect-path)`.
- A clip's own beats → period, poses at: `[0 1]` → 1, 0 and 1 · `[0 8]` → 8, 0 and 8 · trimmed `[2 3]` → 3, 2 and 3 · half a beat `[0 0.5]` → 1 (`first-pose`'s floor), 0 and 0.5. All `:once`.
- Unchanged: effects on tracks, folders, cues, the grid and lasers (4 beats, looping: they have no clip to fit), and keyframes switched back on. A clip made longer later keeps its period.
- `spatial-driver-settings-row` (`panel:197`) shows **Loop** whenever it shows Period. Moves obeys the loop mode (`animation/keyframes.clj:137`), so without it a ticked clip switched to Position X and Forward would stop after one pass, with no control to say why.
- **Tests:** `poses-test/first-and-last-pose-test` gets the four windows. `timeline-handlers-test/add-pose-at-the-marker-test` gets the tick on a clip, through the pipeline. `keyframe-handlers-test/handle-toggle-enabled-test` holds the grid's 4 beats as it is. `modulator-editor-test/moves-shows-for-a-spatial-driver-test` gets Loop. `docs/VISUAL_EDITORS.md:207` says what a tick makes.

## Then, and not here
- Walk **P2** again: 118 inputs on its second try, about 25 of them on Period and Loop, so **about 93**. Setting Period should take none.
- Where the keyboard goes after Enter: `2026-12-29-editor-keyboard-focus`, which must hook `number-spinner` as well as `commit-field`. One effect or setting on many clips: `2026-12-29-edit-many-clips`.
- Rejected: `commit-field` in place of the spinners. It's less code, but loses the arrows, which nudge a value while you watch the picture.

## As built

| Phase | Commit | |
|---|---|---|
| P1 | `0b2059d99` | `number-spinner` on all five sites |
| P2 | `ef12c26a0` | The tick on a clip; Loop beside Period for a driver that moves |
| P1 | `eb00bbc5e` | A type hint the reflection check asked for |

**Red first** (Linux, headless)
- P1: Period took no typing, so 0.5 was never stored. With `:editable true` alone, "100" over 4 sent 100 and then 64, and "abc" with Enter threw a `ParseException`, as the plan said.
- P2: the tick put poses at 0 and 4, looping, on an 8-beat clip. Position X's Forward showed no Loop.

**Green:** the unit tests `number-spinner-test`, `poses-test`, `timeline-handlers-test`, keyframe, chain-params, `applied-controls-test`, `show-lock-test`, comments, `or` defaults and docs (275 tests); the UI namespaces applied-value, modulator-editor, calibration-editor, compact-editors and keys (58 tests). kondo and the reflection check pass. The full suites weren't run.

**What differs**
- **No nil.** The converter gives back the number shown when the text is no edit, and the spinner then redraws its text. Going through nil would put the *stored* value back, which is a step behind while an arrow is held down.
- **"Reads the same" compares text with the number shown,** so "1.334" over 1.3333 is an edit, though both would be labelled 1.33.
- **The table is a unit test,** `number-spinner-test/typed-value-test`. The TestFX test keeps four rows, two on Enter and two on leaving: with all of them it took 14 s, now 6 s.
- **Link latency has an id,** `link-latency`. Nothing tests typing in it, or in Repeats, Scroll, Value and Grid Warp's sizes: they share the one component.

**Left for the integrator**
- `keys/go-home!` after Enter: in `make-typable!` (`views/components/number_spinner.clj`), last in the editor's `.setOnAction` handler, after `.cancelEdit`. If Escape should drop half-typed text here as in `commit-field`, it is `.cancelEdit` too; what Escape does here today was not tested.
- `commit-field/undo-filter` is public and takes a predicate, `(unedited? field)`.
