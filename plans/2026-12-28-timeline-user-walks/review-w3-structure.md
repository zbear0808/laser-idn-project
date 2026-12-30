# Structure review: timeline-panel/integration (wave 3)

Paths are under `src/laser_show/`; `tl/` is `views/components/visual_editors/timeline/`. Read at `d60be2e20`, `git diff origin/master...HEAD`, 94 files. Everything below is *Read*; no JVM and no probe was run, as the suites had the machine. The answers in the plans were taken as given. **No blocker.**

## Should-fix

**1. A compiled Python file is committed.** `.agents/skills/ui-walk/__pycache__/walks.cpython-312.pyc` (37 KB), added by `2f7a84658`. `.gitignore` has no `__pycache__` line. Once `walks.py` changes, any run that imports it with Python 3.12 rewrites a tracked file, so checkouts go dirty for no reason, and `scripts/lanes --prune` keeps dirty worktrees.
Fix: `git rm --cached` it and add `__pycache__/` to `.gitignore`.

**2. Two writers of "bar.beat.sixteenth", in two places, that round differently.** (checks 2, 8)
`timeline/bars.clj:17-31` (`sixteenth`, `place`) is new and rounds to the nearest. `toolbar/bar-beat-sub` (`tl/toolbar.clj:30`) does the same sum and rounds down. At beat 33.2 the cursor label says 9.2.1 and a loop starting there says 9.2.2.
It is also why `views/components/editor_preview.clj:10` and `tl/inspector.clj:30` now require the whole toolbar, for one pure function. The toolbar in turn requires `loop-range` and `loop-toggle`, so the next thing the toolbar wants from the inspector or the preview is a cycle.
Fix: move `bar-beat-sub` into `timeline/bars.clj`, over `place`, with its floor kept and named in the docstring (a readout names the sixteenth it is in; a range takes the nearest). Point its callers there (toolbar, inspector, device chain, editor, preview) and drop the toolbar require from the inspector, the device chain and the preview.

**3. An effect whose keyframes were switched on and off again can't be edited together any more.** `timeline/shared_effects.clj:45`
`:editable?` compares the whole effect maps but for `:id`. `keyframe/handle-toggle-enabled` (`events/handlers/keyframe.clj:105`) leaves `:keyframe-modulator {:enabled? false …}` behind, and the card has nothing that removes it. So on two clips with the same effect, a look at Keyframes on one of them makes the shared card say "Set differently, or automated" for good, though both cards look the same. `drawn?`, four lines up, already treats switched-off keyframes as nothing.
Fix: leave a switched-off `:keyframe-modulator` out of the comparison. Row: `shared-effects-test`, "keyframes off on one only", editable. Its present row has them off on both, so nothing catches this. (Enabling keyframes also turns off modulators; an effect that had some does differ, rightly.)

**4. "Which clips have a colour" is decided twice.** (check 2)
The panel counts with `clip-settings/has-color?` over its own `parameters` (`timeline/clip_settings.clj:19-26`); the edit picks with `(:color-group? (params/item-param-spec % :red))` (`events/handlers/timeline.clj:436`). They agree today. They are two because `item-param-spec` is pure but sits in `events/handlers/chain/params.clj:167-178`, which a pure dir can't require. Change one, and "7 of 9 clips" stops matching what a pick changes, which is the plan's first invariant.
Fix: move `item-parameters` and `item-param-spec` to a pure namespace under `animation/`, and read both sides from there, with one `has-color?`.

## Nits

**5. "The selected clips that can take an effect" is written out three times** as `(region/clips-to-edit cue nil ids nil takes/takes-effects?)`: `tl/browser.clj:40`, `tl/drop.clj:79`, `tl/device_chain.clj:418`. `shared_effects.clj:32` filters for it a fourth way. The two nils say nothing to a reader. Fix: one named fn in `timeline/region.clj` for the three calls.

**6. `editor-picture/moment` reads the editor's view raw** (`services/editor_picture.clj:30`), with its own 0.0 for the cursor. The other readers of the cursor go through `editor-defaults/view` (`recording.clj:120`, `chain/core.clj:49`, `subs/timeline.clj:28`). Fix: the same here; `finite-or` stays for a NaN.

**7. The » menu's Loop takes its tick from a prop and its range from the sub.** `tl/toolbar.clj:422` uses `:loop-enabled?`, passed from `timeline_editor.clj:471`, beside `loop-state`, which has `:on?` and is read 130 lines up. Fix: keep the whole `loop-state`, use `:on?`, drop the prop.

**8. "and 40 more, on the track" is wrong for a clip's own list.** `tl/inspector.clj:302` says it for every kind. A consolidated clip can hold over 100 cues, and those are not on the track. Fix: the last three words for `:clips` only.

**9. Small slop.** `dev/laser_show/builtin_show.clj:163`, `(if clip-id clip-id track-id)`, is an `or` spelled out. `target_control.clj:153` writes "Mixed" though `param-controls/mixed-text` names it.

## Checked, nothing to report

- **`region/clips-to-edit`:** the menu, the outline, Replace, Convert and Deactivate all use it, and the handlers take the ids it gives.
- **`clip_settings` and `shared_effects`:** different questions, no shared code worth pulling out. Two files is right.
- **`loop_toggle`, `loop_range`, `shows/loop-range`:** one button and one field, each used twice, and one rule for the range, which the handler reads too. The now-playing bar's own copy is gone.
- **The preview and its editor's:** both draw through `preview/draw-pane!`; `stale?` is now `clock-view/fresh-tick`'s rule.
- **`wrap-shared-effect`:** a pipeline step of its own, no feature logic in the handlers but `marker-edit`'s one line. Live edits run through the same `inner-pipeline`.
- **`or` defaults:** none new but 6 and 9. **Pure dirs:** no `events.handlers`, device or `state.core` require added.
- **Tests:** a rule's cases are at one layer, with one check of the wiring above it (the loop's tooltip, several clips' add, colour and "Mixed" each have this shape). Nothing to fold. The old op shapes are gone from `src/`, `dev/` and `test/`.

## Files over 1,000 lines

None crossed it. Already over, and grown: `timeline/model.clj` 1,477 to 1,510; tests `timeline_editor_test.clj` 1,593 to 1,808, `timeline_handlers_test.clj` 2,002 to 2,061, `model_test.clj` 1,365 to 1,402. `events/core.clj` is at 998. For a plan, not this branch: the clip moves in `model.clj` (`lane-shift`, `shifted-track`, `landing-track`, `move-clips` and the partners they use) are a subject of their own.

## Copies, by what they copy

| What | Where | Finding |
|---|---|---|
| A beat as bar.beat.sixteenth | `bars/place`, `toolbar/bar-beat-sub` (disagree on rounding) | 2 |
| A clip has a colour | `clip-settings/has-color?`, `handle-update-clip-color` | 4 |
| Selected clips that take an effect | browser, drop, device chain | 5 |
| Loop is on | `loop-state`, the `:loop-enabled?` prop | 7 |

**Verdict: LAND AFTER FIXES:** 1, 2, 3 and 4. 5 to 9 are worth doing in the same pass and hold nothing up.
