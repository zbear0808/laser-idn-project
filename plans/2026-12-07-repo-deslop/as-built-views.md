# As built: lane views (`repo-deslop/views`)

Base `fdf46b50` (`repo-deslop/integration`). Report `01-views.md` § 5 batches 2, 4, 5, 7, 8, 9, bug P1 (B3), and D1 for this lane's files.

## Commits

| Commit | Batch | What |
|---|---|---|
| `c585e61e` | 2 bank tabs | tabbed-bank loses its item-key and button-class options (every caller passed the same values); gaps, padding and empty text are required (the effect bank passes the 4/4/8 it fell back on). The banks and both chain editors read tab and scope bare. tabbed-bank keeps its "first tab" fallback (a documented prop default) |
| `5a36e95c` | 4 visual editors | the renderers' dead options (`:params`, `:bounds`, `:width/:height` → one `canvas-size` 280, `:hint-text` but the corner pin's, the fx-key and param-spec fallbacks, the ±2.0 bounds); the projectors tab's corner pin passes `:current-params`; the inner canvases read their caller's values bare; the spatial canvas always draws grid, axes, labels; the RGB curves use `curves/identity-points` |
| `25bf7332` | P1 (B3) fix | `param-controls/static-value` and `int-text` (public), used by the param slider, the modulator param, its sliders and the translate/rotate/hue/hue-shift editors |
| `d0dd0152` | 5 param controls | `default-label-width` (80), given by the two lists (no caller passed a width or spacing); the leaves require `:label-width`. `param-label` for the 11 copies. The modulator editor's `:min`/`:max` rows share one case |
| `4fe18269` | bug found (7) | subs' `show-title` threw on a non-string `:name`; now reads it as `shows/title` does, and now-playing/playing-shows use `shows/title` |
| `0a30318b` | 7 timecode, titles | fps and the import gap read bare (show_table, now_playing, rekordbox_import, subs import-sync); the timeline editor's, zone pattern's and step grid's show titles are `shows/title`'s; `show-table-ui` and `show-selection` read the domain default bare |
| `5c82a39b` | 8 subs | 13 `get-in` defaults that copied `state/domains.clj` (calibration brightness included: no test saw it), 10 dead subs |
| `67f1fd4b` | 9 docstrings | 17 docstrings that restated the name |
| `e2627d0a` | 9 small items | cell/trigger mode, driver-fields start-row, list-sidebar's `:or`, Link/CDJ latency and peers, vibe role mode/beats, `text/optional-label` ×9, zone-maps-panel's `id-text`, list-dnd's nesting (`item-drop-target`, `drop-position`), rig-strip's nested `+`; the integrator's two requests (below) |
| `c2e4195f` | D1 | `:unused-binding` over views/, css/, subs.clj (not `visual_editors/timeline*`): 32 warnings to 0 |
| `b2fcfd82` | 4's ratchet | `test-resources/colour-literal-baseline.edn`: curve_canvas.clj's entry goes (its `"#FFFFFF"` was 4's dead default) |

## Tests (all green)

- P1, red first: `parameter-controls-test` (NEW) `slider-reads-a-bad-stored-value-as-the-default-test` (4 failures, 1 error) and `an-int-slider-past-the-int-range-doesnt-throw-test` (2 errors).
- Show title, red first: `subs-test/show-list-rows-test` (2 errors), `now-playing-examples-test` (1 error), both ClassCastException.
- Unit: tabbed-bank, chain-editor-subscriptions, published-effects, child-context-retention, canvas-interaction-desc, hit-test, keyframe-modulator-panel, set-color-picker, modulator-param-control, zone-pattern-editor, show-table, rekordbox-import-subs, subs, whole-map-reads, status-bar, show-sync, projectors, zones, registry, trigger-bank, list-dnd, link-settings, common, load-warning, grid-tab, vibe-pads, text, colour-literals, theme, comments.
- Headless UI: cue-chain-list, item-effects, dialogs, canvas-interaction, transform-clamp, calibration-editor, color-picker, keys, projectors-layout, preset-param-editor, modulator-editor, now-playing, shows-tab, rekordbox-import, zone-patterns, step-grid, main-window, setup-dialogs, preview, vibes, trigger-editor, djlink-settings, toolbar, perform, cue-load, projector-drivers, zone-groups-tab, zones, grid.
- A probe mounted every visual-mode renderer (translate … set-color) after batches 4 and 5.
- `clj -M:kondo --lint src test --parallel --fail-level warning`: 0 errors, 0 warnings. No type-hinted directory touched, so no reflection run.

UI tests' setup changed, no assertion: `keys_test.clj` canvas descs pass `:hue`/`:width`/`:height`; `modulator_editor_test.clj`'s six directly mounted controls pass `:label-width 80`.

## Left, and why

- `views/tabs/projectors.clj` `(or port stream/IDN_PORT)` and the scan-rate field's `(or scan-rate DEFAULT_SCAN_RATE)`: a hand-edited rig file can lack them, and the view shows what the driver sends (`output/driver.clj:194`, `idn/driver.clj:46` keep the same fallback). Their home is the rig-file read (lane output/events).
- `add_projector_manual.clj` port prefill: a field's text before the user types.
- `show_table.clj:144` "Untitled": the row's `:title` is nil by design (`shows/rows`).
- `subs.clj:139` grid-split (KEEP-READER), `vibes.clj`'s `(or select :shuffle)` (the engine reads nil as shuffle), `modulator_param_control` ±10 bounds (a spec without a range).
- rig_strip's key handler nesting: one `if` under a `when`; flattening it adds a helper for no gain.
- D7: no `defn-` changes. Batch 6 colours (tech-debt/01), the timeline editor files (lane timeline).

## Requests for other lanes

- Integrator (done here): `views/tabs/projectors.clj` calls `scan-rate/clamp-to-range`, so `output/driver.clj`'s `clamp-scan-rate` pass-through can go; `subs/link-connected?` deleted; the calibration brightness `0.1` dropped (`5c82a39b`).
- Lane events: `events/handlers/cue_chain.clj:53`, `:124` and `effects.clj:93` still default the bank tabs (`:geometric`, `:shape`) that domains now hold; `events/handlers/timing.clj:252` `(int (or event 0))`.
