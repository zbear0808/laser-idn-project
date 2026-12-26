# As built: the views lane of wave 5 (3.1; the views half of 3.7)

**Status:** Done, not integrated (2026-12-24)   **Branch:** `improvement-review/w5-views`, from `d2946e5c`

## Commits

| Commit | Item |
|---|---|
| `083ed924` | 01 Q4: a combo keeps its cell |
| `80467a56` | 01 Q5: narrower subs and props |
| `25b6d096` | 01 M2: a stable timeline toolbar and header |
| `44846ae2` | the footer test leaves out a combo's empty list cells |
| `e49925e7` | the RGB curves' tab from `:ui-mode` |
| `f7d8c278` | 01 Q6: dead code, the gradient's width, the docs |
| `879d7718` | `:bool` is `:boolean`, asked for by the integrator |

## What changed

- **Q4.** `text/cells` is `text/combo`: a converter in place of `:button-cell` and `:cell-factory` (reworked in the fix round). The modulator types have icons, so that combo takes its shown cell from its own cell factory, which cljfx updates in place.
- **Q5.** `cell-display-data` has no `:cue-chain`. An effects cell's tooltip lines are a sub. The parameter editor takes `:effect-ui` (`subs/effect-editor-ui`), not `:dialog-data`. `:selected-keyframes` is in it as well as `:ui-modes`: it moved there after the review.
- **M2.** NEW `timeline/viewport.clj` has the zoom, scroll, fit and wheel fns. The header's rows are a component that doesn't get the scroll.
- **Q6.** `layout-config` and `ext-set-env`, `:color-fn` and two copied hue fns are gone.

## Body counts (the harness, before → after)

| Change | Before | After |
|---|---|---|
| A parameter edit in a cue's, an effect's, a Reroute cell's other effect: that cell | 1, 1, 1 | 0, 0, 0 |
| A bank tab, or the name's edit: the open parameter editor (both chain editors) | 1, 1 | 0, 0 |
| A by-hand show's edit, 4 shows: timecode problems worked out | 4 | 1 |
| A wheel tick along the timeline: toolbar, header | 1, 1 | 0, 0 |
| A wheel tick down: toolbar, header (its rows) | 1, 1 (all) | 0, 1 (none) |
| A zoom: toolbar, header | 1, 1 | 1, 0 |

No timing was taken: any gain in time is *unverified*.

## What a user could notice

- A combo's value that isn't among its items is listed after them and shows its text (see the fix round). One without a text shows as itself.
- The full-size hue strip is no longer stretched from the compact one when that was drawn first.

## Dropped, and why

- **`with-alpha` in the preview:** it throws on a six-character colour that isn't hex, where CSS ignores it, so a bad saved group colour would stop the preview drawing.
- **`.setStyle` for the canvas cursor:** the inline `-fx-cursor` would win over `.setCursor`, and a `:cursor` prop would have the same two owners.
- **The ILDA dialog's lasers and title from subs:** it changes behaviour, and the title rule is in an event handler, so a sub would copy it.
- **One `timecode-problems` sub:** it needs a new fn in `timeline/shows.clj`. An edit of a show that follows timecode still works out every row.
- **The keyframe log:** already gone.

## Requests for other lanes

- **readers**, dead state nothing reads now: `:selected-effect-id` and `:item-effects-ui` (`state/domains.clj:157-158`, `events/handlers/cue_chain.clj:48-49`), and `[:ui :drag]`, `[:ui :preview]` and `[:ui :components]` in `domains.clj`.
- **readers**, `reset-session` (`state/persistent.clj`) doesn't reset `[:ui :projector-effect-ui-state]`, so it survives New and Open.
- **readers**, `state/core.clj:33` says `fx/create-app`; it is `fx/create-renderer`.

## Tests

- Red first: the combo cell, the parameter editors, the cells, the timecode problems and the wheel tick; the failures are in the commit bodies. The gradient's width test is new and was not run red.
- Unit, on the code before the `:boolean` commit: `laser-show.views`, `laser-show.subs`, comments, docs, or-defaults: 420 tests, 0 failures. After it: `parameter-controls-test`, 0 failures.
- Headless UI, focused, all green at their last run: combos, rekordbox import, modulator editor, preset params, projector drivers, timeline (editor, toolbar, automation), takes, item effects, reroute, calibration, compact editors, grid, shows tab, dialogs, settings, keys, vibes, preview, main window, menu bar, app lifecycle. Not every one ran again after the last commits.
- One failure on the way: `cue-chain-editor-footer-fits-test` compared a combo's empty measuring cell, nil against "". The check now leaves out labels without text, and also asks for the Trigger's choice.
- kondo: 0 warnings (`src test scripts`, and `dev`). Reflection: at its baseline.
- Left to the integrator: a `:boolean` param drawn on the merged tree. Here a `:bool` one draws as a slider.

## Fix round (`review-wave5-views.md`)

| Item | Done |
|---|---|
| S1 | `text/combo` makes a `text/combo-box`, a lifecycle that sets items, then value, then converter, and only when one of them (or the text spec) changes. It is under `applied-control` too, so there is one order for both |
| S1, unlisted values | A value that isn't among the items is listed after them, for every `text/combo`. JavaFX blanks an unlisted value on a later change, so listing it is what holds on every render, and after a refused edit |
| N1 | `trigger_bank.clj` uses `text/combo`; so do the preview's layout and the modulator types, which had the same order fault |
| N2 | A text spec may be `[f & args]`, as the lists' labels are (`text/call-spec`, moved from `list.clj`). No caller passes a closure made per render |
| N3 | `zoom-view!` is private |
| N4 | The calibration editors' reset is tested through File > New and File > Open |

- **Cases it can't cover:** a nil value shows the prompt, or nothing.
- **Now a choice where it wasn't:** the unlisted value itself, in the snap combo, a parameter's or a driver's choice, and the preview's layout. `snap-combo-highlights-what-it-shows-after-a-tempo-change-test` said such a snap value highlights nothing; it now expects the value listed last and highlighted.
- **Red first,** on the shown cell: LTC input, LTC channel, timecode source, MTC input, MIDI clock input, snap (ruler change, and an unlisted value) and the rekordbox row. The rekordbox row's first red run had a test fault (the show was taken by another row); its red was run again with the old converter. N4's test passes on the code as it was.
- **Tests:** headless UI, 279 tests in 22 patterns: 2 failures, both the snap assertion above, and that namespace's snap tests green after the change. Unit `laser-show.views`, persistent, comments, docs, or-defaults: 378, 0 failures. Settings and timecode with `:dev-validate`: 18, 0 failures. kondo 0 warnings, reflection at its baseline.
- **Requests:** none; `midi_settings.clj` has no combo.

## Merge of master `3feab8305` (ui-consistency)

Where the two disagreed, the look is master's and the behaviour is this wave's:

| File | Decided |
|---|---|
| `midi_settings.clj` | Master's classes; Disconnect All is enabled for a saved input too, and the rows and their ids are the readers lane's |
| `preview.clj` | The layout picker stays `text/combo`, without its 10 px inline style |
| `timeline/header.clj` | The split column, `:scroll-y` and the viewport stay; TRACKS is `section-title`, its buttons are `quiet` |
| `dialogs/common.clj` | `text/combo` under a `field-label` |
| `modulator_editor_test.clj` | Master's `#modulate-amount`, this wave's `ui/combo-text` |

- **Past the markers:** every `:combo-box` in `views/` goes through `text/combo`, and nothing calls `text/cells`. Master's shared controls take no whole state and no new closure. No class master deleted is left in a view. `midi_settings.clj` is the only settings view the readers lane changed, and its changes are all there.
- **Baselines:** the inline-style and colour-literal counts are master's, unchanged.
- **Gallery** at 1024x700 and 1920x1050 (`debug-output/w5-merge/`), against one of master: the same controls are cut off in both (the Shows tab at 1024; the trigger editor's Behavior at both, which ui-consistency's plan doesn't list).
- **Tests:** unit `laser-show.views`, subs, css, comments, docs, or-defaults, persistent: 494, 0 failures. Headless UI, 60 of the UI namespaces, asked for by the integrator since the merge touches nearly every view: 669, 0 failures. `ui-gallery-test` and `renderer-wiring-test` with `:dev-validate`: 6, 0 failures. kondo 0 warnings (`src test scripts`, `dev`); reflection at its baseline.
