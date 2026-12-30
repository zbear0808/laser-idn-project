# 02: New tests: keyframe editor, keyframes to automation, MIDI import

**Status:** Review (2026-12-30)   **Last verified against:** 120e3daba

## 1. Summary

**Read in full:** every new test in the namespaces of my brief, with the src behind them (`keyframes`, `interpolation`, `param_curves`, `keyframe_curves`, `midi_import`, `keyframe_timeline`, `keyframe_modulator_panel`, `handlers/keyframe`, `timeline/notes`), and the assertions added to old tests there. **By name only:** the older tests of `sizing_test`, `canvas_input_test`, `drop_test`, `inspector_test`, `clipboard_test`, `list_handlers_test`.

82 new tests judged: **66 useful, 16 not** (9 drop, 6 fold, 1 shrink). 4 of the useful ones could lose some lines. No test is broken in the sense of a race or a wait that passes; two can't fail for the reason they give (§ 3).

| | Tests | Lines | CI seconds (slowest OS) |
|---|---|---|---|
| Could go, net of what replaces it | 19 go, 1 comes | **about 380** | **about 7.4** |
| of that, older tests the new ones make redundant | 4 | about 60 | 1.4 |

**How I checked:** a scratch copy, 5 rounds of breaks (26 different ones), up to 21 unit namespaces a round (458 tests at the end), plus the clean tree. No UI test was run. The replacement tests named below were written there and pass on the clean tree.

## 2. Findings, largest first

Paths are under `test/laser_show/`. "Ran" names the break.

### F1. `keyframe-screenshot-tour`: drop. High, *Read*
- `ui_test/keyframe_visual_test.clj`, the whole file: **179 lines**, 0.12 s.
- Without `LASER_SHOW_VISUAL=1` its one assertion is `(is true "skipped…")`. No CI job sets the variable, and with it the test asserts nothing either. Three later commits had to keep it compiling (`df8265a3e`, `7f76c9ac6`, `229403089`).
- The last review deleted the same kind (`timeline_visual_test`). `clj -M:<platform>:dev:test-ui-headless:ui-gallery` is the tool for screenshots. If the owner wants the lane's looks there, that is a gallery entry, not a test.

### F2. The keyframe panel's settings, one TestFX test per control: fold into one description table. High, *Ran* in part
- `ui_test/modulator_editor_test.clj`, new: `period-unit-and-loop-are-stored-test` (:580, 16 lines, 0.42 s), `edge-choice-is-stored-test` (:597, 9, 0.34 s), `a-spatial-animation-turns-off-test` (:455, 8, 0.35 s), `each-driver-shows-its-own-settings-test` (:555, 24, 1.60 s).
- Older, same rule: `moves-shows-for-a-spatial-driver-test` (:955, 15, 0.31 s), `repeats-and-scroll-show-for-a-spatial-driver-test` (:971, 21, 0.39 s), `keyframe-restart-on-combo-test` (:716, 13, 0.32 s), `new-keyframes-show-normalize-as-they-play-test` (:74, 11, 0.38 s).
- They check two things: which settings each driver shows, and which event each control sends. Both are in the panel's description. `test-support.desc/render` reads it with no scene.
- **Replace with** one table in `keyframe_modulator_panel_test` (about 32 lines, milliseconds): driver → the ids shown; control → its `:value` and the event its `:on-change` makes. I wrote it (without the `:value` column) and it passes.
- **Breaks it caught:** Normalize shown for the wrong driver, Edge sending Normalize's event, Loop storing under `:restart-on`.
- **What else stays:** `driver-edge-and-normalize-are-stored-test` and `handle-update-setting*-test` (the handler), `new-config-normalizes-as-shown-test` (a new animation is stored normalized), `applied_value_test/each-control-kind-shows-the-applied-value-test` (a native control shows what Undo stored).
- **Keep one TestFX round trip:** shrink `each-driver-shows…` to Driver → Radial, then a click on Normalize (about 9 lines).
- Net: **about 83 lines, 3.6 s**.

### F3. `a-copied-effect-keeps-its-keyframes-test`: drop. High, *Ran*
- `state/clipboard_test.clj:72-93` and its two requires: **24 lines**.
- A copy is `fresh-ids` on a map, and nothing in it knows keyframes. The test pins "what copy does today" from before the editor was rebuilt, and drives `events.handlers.list` from a test of the clipboard's pure helpers.
- **What stays:** `keyframe_handlers_test/which-keyframe-is-selected-is-no-part-of-the-show-test` ("a pasted copy", :428), `system-text-round-trip-test`, `system-text-fills-keyframe-settings-test`, and `list_handlers_test`'s copy and paste.
- **Breaks, both red:** `fresh-ids` dropping `:keyframe-modulator`; `->system-text` dropping it.

### F4. `the-lane-menu-and-keys-test` and `interp-sets-every-selected-keyframe-test`: fold into one. Med, *Read*
- `ui_test/modulator_editor_test.clj:521-553`, 32 lines, `^:os-specific`, so on every OS on each push: 1.68 s and 1.98 s on the slowest, about 0.6 s and 0.7 s on Linux.
- Below them: `menu-test`, `keys-test` and `shift-click-and-sweep-select-test` (what each press, key and menu item sends), `shape-and-delete-many-test` (what the events do, and one undo step).
- **Keep one test, about 18 lines:** a menu item fired (Step), a second keyframe Shift-clicked, Interp set on both, the shortcut with A, Interp blank while they differ. That is the OS part (menu, shortcut) and the only check of `shape-choice` with several selected.
- **Goes:** the menu's Add and Delete, the Right key, the second Interp choice, the Undo, the last click. Net: **14 lines, about 1.8 s** on the slowest OS.

### F5. `the-keyframe-lane-shows-in-its-card-without-scrolling-test`: fold into `compact-keyframes-fit-the-card-width-test`. Med, *Read*
- `ui_test/compact_editors_test.clj:228-239`, 12 lines, 1.08 s.
- The test above it (:208) already opens the same card, on the same track, with keyframes on for the same effect (Rotation). Put the lane's bottom edge in its report as one more `is`.
- What it catches stays caught: a card or lane too tall. Net: **9 lines, 1.0 s**.

### F6. `a-value-drag-sets-the-shown-parameter-test`: drop. Med, *Ran*
- `ui_test/modulator_editor_test.clj:506-512` and `keyframe_lane/drag-value!`, which only it uses: **15 lines**, 0.37 s.
- **What stays:** `gesture-examples-test` (what the drag sends), `move-with-a-value-test` and `timeline_handlers_test/a-reordering-value-drag-overrides-only-its-parameter-test` (what the event does), and `a-keyframe-drag-is-one-undo-step-test` (a real mouse drag gets there).
- **Breaks:** the drag not sending its value (`gesture-examples` red); the handler ignoring it (the other two red).

### F7. `a-keyframe-holding-no-number-still-shows-test`: drop. High, *Ran*
- `ui_test/modulator_editor_test.clj:514-519`, **6 lines**, 0.56 s.
- It opens the editor four times to see that bad values don't throw. `views.open-render-sweep-test/every-saved-number-made-bad-still-draws-test` mounts the same editors with every saved keyframe number made NaN, Inf and text, and `a-value-that-is-no-number-is-its-default-test` checks what is drawn.
- **Break, both of those red:** `shown-value` returning the stored value as it is.

### F8. A formula or a delegation tested again. High, *Ran*

| Test | Lines | Goes to | Break, both red |
|---|---|---|---|
| `animation/param_curves_test/onward-preserves-curved-keyword-segment-test` | 8 | `timeline/region_test/cutting-a-bent-segment-keeps-what-follows-test`: add `:sine` to its shapes. Same assertion, same 0.006 | a named shape held instead of bent |
| `animation/interpolation_test/interpolation-fns-sine-test` | 7 | `two-wrapped-sine-keyframes-play-the-sine-wave-test`, against the Sine modulator; `apply-interpolation-test` has the ends | half a cosine made a smoothstep |
| `animation/param_curves_test/apply-curve-interpolation-modes-test` | 6 | `converted-curves-play-the-keyframes-property-test`. The expected value here is the fn `apply-curve` calls | named shapes read as straight |
| `views/…/keyframe_timeline_test/the-lane-fits-its-canvas-test` | 4 | `the-lane-maps-positions-and-values-test`, `gesture-examples-test` | the row 12 px shorter |
| `events/handlers/timeline/notes_test/a-note-takes-no-effect-test` | 4 | `timeline_handlers_test/effects-refuse-items-that-make-no-light-test`: add a `:note` item | `:note` out of `no-light-types` |
| `timeline/keyframe_curves_test/a-stale-override-does-not-silence-the-curve-test` | 3 | the same property, which gives every case `:automation-off #{:x-scale}` | the override kept |

Net: **about 29 lines**.

### F9. Examples the new walk covers. Med, *Ran*
- `animation/keyframes_test.clj`: "compiled per point, as evaluated" in `repeats-and-scroll-test` and "compiled, as interpreted" in `moving-profile-scrolls-along-the-shape-test`. Older tests, **about 13 lines**.
- **What stays:** `compiled-and-interpreted-spatial-keyframes-agree-test`, which draws Repeats, Scroll and Moves at random. **Break, all three red:** the compiled fn ignoring the scroll's phase.
- AGENTS.md says a commit that adds a walk deletes the examples it covers. `7019971c3` added the walk and kept them.

### F10. Three importers, each with the whole conversion checked. Low, *Read*
- `new-from-cue-converts-keyframes-test` (19 lines), `add-grid-cue-converts-keyframes-test` (23), `a-grid-cues-keyframes-become-automation-over-each-note-test` (17).
- Each handler sends its own notice and gives its own clip length, so each needs a test: dropping the notice in `shows.clj` turned only the first one red. But all three repeat the notice's full sentence, which `notice-text-test` owns, and the first repeats the undo depth, the untouched cell and the open editor from `new-from-cue-copies-and-keeps-cell-test`.
- Check `some?` notice, and drop the repeats: **about 10 lines**.

## 3. Broken or missing tests

**Can't fail for the reason they give**
- `keyframe-screenshot-tour` (F1).
- `the-lane-fits-its-canvas-test` (F8): it adds the ruler to a row height that `lane` computes as `lane-height` less the ruler, then compares with `lane-height`. A wrong `lane-height` passes.

**Missing.** *Ran*: each break left the namespaces I ran green. With the row added, 1, the selecting half of 2, and 3 for `:muted?` were red.
1. **A keyframe added between two whole numbers.** `keyframes/playing-params` rounds an `:int` parameter. Without it, a click on Decimate's line stores 25.25. Row for `add-on-the-curve-plays-the-same-test`: `:decimate`, `:kpps` 20 to 41, at 0.25 → 25.
2. **Which keyframe is edited after several are selected or deleted.** `handle-select-many` keeps the one being edited if it is among them, and `handle-delete-marked` picks the one before. Always taking the first, for either, turned nothing red. Rows for `shape-and-delete-many-test`. The delete needs four keyframes to tell the two apart.
3. **A muted note that becomes a clip stays muted.** `model/note-place-keys` carries `:muted?` and `:take-id`. With both gone, nothing was red, and the converted clip makes light where the note was muted. Row for `a-note-becomes-a-clip-where-it-is-test`: *Ran* for `:muted?`, *Read* for `:take-id`, whose row needs a track with that take.

## 4. Verdict table

| Test | Verdict |
|---|---|
| **animation/keyframes** `eval-keyframe-no-keyframes` | useful |
| `two-wrapped-sine-keyframes-play-the-sine-wave` | useful |
| **animation/spatial_keyframes** `compiled-and-interpreted-…-agree` | useful (walk) |
| `wrap-at-its-edges` | useful: values, where the walk only compares |
| **animation/modulation** `spatial-wrap-joins-the-ends` | useful |
| **animation/interpolation** `a-colour-mixes-in-oklab` | useful: the value is CSS's |
| `interpolation-fns-sine` | drop (F8) |
| **animation/param_curves** `a-colour-parameters-curve-is-tinted-by-its-value` | useful |
| `apply-curve-interpolation-modes` | drop (F8) |
| `onward-preserves-curved-keyword-segment` | fold into `region_test` (F8) |
| **timeline/keyframe_curves** `keyframes-become-a-curve` | useful: exact points, plain params, notes |
| `what-a-curve-cannot-hold-stays-keyframes` | useful |
| `a-still-value-plays-inside-its-range` | useful |
| `a-stale-override-does-not-silence-the-curve` | drop (F8) |
| `a-clip-that-ends-before-its-content-converts` | useful |
| `a-group-clip-converts-all-through` | useful |
| `a-visual-editors-keyframes-come-in-as-poses` | useful |
| `notice-text` | useful |
| `converted-curves-play-the-keyframes-property` | useful (walk) |
| `a-colour-converts-whole-or-not-at-all` | useful |
| `a-colours-curves-play-its-mix` | useful (walk). Its last example too: with the colour check taken out of `still?`, only it was red |
| `shown-curve-is-what-plays` | useful (walk) |
| **timeline/midi_import** `note-name`, `notes-are-in-beats…`, `overlapping-notes…`, `short-and-unclosed-notes`, `tracks-without-a-name…`, `smpte-timing-is-refused` | useful, all 6 |
| **events/keyframe_handlers** `driver-edge-and-normalize-are-stored` | useful: F2 leans on it |
| `add-on-the-curve-plays-the-same` | useful, + row (§ 3.1) |
| `move-with-a-value` | useful: F6 leans on it |
| `shape-and-delete-many` | useful, + rows (§ 3.2) |
| **events/…/notes** `import-asks-for-a-file…`, `loaded-notes-go-in-a-folder…`, `loaded-says-what-is-wrong`, `which-notes-convert`, `grid-cue-notes-hold-their-own-copies`, `what-cant-be-a-clip…`, `read-effect-answers…` | useful, all 7 |
| `a-note-becomes-a-clip-where-it-is` | useful, + row (§ 3.3) |
| `a-grid-cues-keyframes-become-automation-over-each-note` | useful, trim (F10) |
| `a-note-takes-no-effect` | fold into `effects-refuse-items-that-make-no-light` (F8) |
| **events/shows_handlers** `new-from-cue-converts-keyframes` | useful, trim (F10) |
| **events/timeline_handlers** `add-grid-cue-converts-keyframes` | useful, trim (F10) |
| **state/clipboard** `a-copied-effect-keeps-its-keyframes` | drop (F3) |
| **views/…/keyframe_timeline** `the-lane-maps-positions-and-values`, `an-effect-with-nothing-to-draw…`, `a-colour-lane-moves-swatches…`, `gesture-examples`, `shift-click-and-sweep-select`, `the-line-is-hit-where-it-is-drawn`, `shift-and-shortcut-drags`, `alt-drag-picks-a-shape`, `a-drag-out-and-back…`, `keys`, `menu`, `playhead-position`, `a-value-that-is-no-number…` | useful, all 13 |
| `adding-across-a-shape-reads-a-missing-number…` | useful, but it tests `keyframes/added`: it belongs in `keyframes_test` |
| `a-huge-period-draws-no-grid` | useful (a saved period of 1e7 would build millions of ticks), though through a private fn |
| `the-lane-fits-its-canvas` | drop (F8) |
| **views/…/keyframe_modulator_panel** `a-colours-channels-are-one-lane` | useful |
| **views/…/gradient_cache** `a-keyframe-gradient-is-the-colours-that-play` | useful |
| **views/…/sizing** `a-fixed-effect-has-no-keyframe-panel` | useful |
| **views/…/timeline** `note-menu-converts…`, `a-preset-or-grid-cue-on-a-note-converts-it`, `note-section-names-the-note…` | useful, all 3 |
| **ui/modulator_editor** `each-driver-shows-its-own-settings` | shrink to one round trip (F2) |
| `period-unit-and-loop-are-stored`, `edge-choice-is-stored`, `a-spatial-animation-turns-off` | fold into the panel's table (F2) |
| `a-value-drag-sets-the-shown-parameter` | drop (F6) |
| `a-keyframe-holding-no-number-still-shows` | drop (F7) |
| `interp-sets-every-selected-keyframe` | useful, takes one step of the next (F4) |
| `the-lane-menu-and-keys` | drop into the one above (F4) |
| `the-lane-shows-the-picked-parameter` | useful: the only test of `:keyframe/show-param` |
| `a-press-that-selects-another-keyframe-goes-on` | useful: a bug that was seen, and needs a scene |
| `a-keyframe-drag-is-one-undo-step` | useful: F6 leans on it |
| `hovering-a-keyframe-names-it` | useful, trim: the only test that the mouse reaches `on-hover`. The stem, line and empty-lane cases belong in `keyframe_timeline_test` |
| **ui/keyframe_visual** `keyframe-screenshot-tour` | drop (F1) |
| **ui/compact_editors** `the-keyframe-lane-shows-in-its-card…` | fold into the test above it (F5) |
| **ui/timeline_midi_import** `import-then-convert-notes` | useful: the one main path of a new workflow |

## 5. Why it was written

All of these are from 2026-12-28 and 29, after `f389dcbe6`, so "What earns a test" and "One rule, one layer" were in force.

| Kind | Findings | Commit, and what asked for it | Followed? | Wording that would have stopped it |
|---|---|---|---|---|
| Pin of today's behaviour before a rebuild | F2, F3 | `4671c4408`: "tests for what its settings, hover, drag and copy do today … No src change". The rebuild (`ce9b4730c`) landed the same day | No. AGENTS.md says a refactor's pin goes in the refactor's last phase | "A commit of tests before a rebuild lists, in its message, which of them the last phase deletes." |
| One TestFX test per control | F2 | `4671c4408`, next to older tests of the same shape | No: the description could see it | "Which controls a panel shows, and the event each sends, is one table on `desc/render`. TestFX gets one of them." The rule names "the view's description" but not the helper, and nobody used it here |
| Screenshots as a test | F1 | `3ac77e174`, no reason given | No | "A test that asserts nothing isn't a test: screenshots go in the UI gallery." |
| A fix's own UI test, beside the unit test in the same commit | F6, F7 | `bc9a425a7`, a review's fixes | Half: its third UI test needs a scene, these two don't | The rule covers it. For bad values: "a crash on a saved bad value is the sweeps' job: add the field to `open_sweep`, not a test." |
| The same check for each new enum value or caller | F8, F10 | `73c5376b5`, `b61b936a9`, `73614727d` | No: a row in an existing table did it | "A new shape, type or mode is a row in the tables that list the others. Grep one of its siblings first." |
| Examples left beside a new walk | F9 | `7019971c3` | No: the rule says to delete them | None needed. It is a check for the integrator |

The rest followed the rules well. The gestures of the lane are pure functions with one table each, the conversion has three seeded walks, and MIDI import has one TestFX test for its main path.
