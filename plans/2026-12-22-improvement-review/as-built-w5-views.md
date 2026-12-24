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

- **Q4.** `text/cells` is `text/combo`: a converter, equal for equal text fns, in place of `:button-cell` and `:cell-factory`. The modulator types have icons, so that combo takes its shown cell from its own cell factory, which cljfx updates in place.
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

- A combo's value that isn't among its items shows its text, where JavaFX showed the raw value. One without a text still shows as itself.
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
