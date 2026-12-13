# As built: halve review P0, views lane

**Branch:** `halve-review/p0-views` from `halve-review/integration` at daee4a3f. **Plan:** `p0-plan.md` § 3 views.

## Line counts (non-blank, `git ls-files <dir> | xargs cat | grep -cv '^\s*$'`)

| Path | Before | After | Saved |
|---|---|---|---|
| `src/laser_show/views` | 23,258 | 21,057 | 2,201 |
| `src/laser_show/css` | 2,874 | 2,369 | 505 |
| `test/laser_show/views` | 5,646 | 5,550 | 96 |
| `test/laser_show/css` | 240 | 229 | 11 |
| `test/laser_show/ui_test` | 18,739 | 18,438 | 301 |
| **Total** | **50,757** | **49,643** | **3,114** |

NEW Markdown: `docs/VISUAL_EDITORS.md` (~150 lines, not on the Clojure measure).

## Commits

- 0a8fc954 dead CSS (67 rules; 02 F1 minus `.visual-editor-reset-btn`); colour baseline lowered (buttons, components, visual_editors).
- fdc00370 CSS families built from one map (consolidation 01 F2): buttons, transport, modulator toggle, list depth/indent rules, vibe header buttons.
- 50baa735 F1 list senders, toolbar buttons, `with-menu`, `cond->` style classes.
- e4777b9c F3 vibe control and fader learn rows.
- 80f5ac33 F4 effect-param pass-throughs and aliases; one props map for the visual editors.
- 20551182 F5 `views/components/settings_card.clj` (NEW) and the group titles.
- 194ad3fa F6 modulator header/params/readout of rotate, hue, hue-shift (each keeps its layout and child order).
- f47d34ad F8 `text/cells` (NEW) at 26 combo boxes.
- e42f4d94 F7 keyframe panel `labelled-choice`, modulator `field-row`; colour baseline lowered.
- 8d7c11fe F9, 3a3dd567 F12, d56c1547 F14, dc31f304 F15, f876040d F16 (`ci/draw-axes!`, NEW).
- 99646f69 docstring cap in every owned file (308 long docstrings → 0); contracts moved to `docs/VISUAL_EDITORS.md`.
- 4d1d96e5 copied TestFX helpers → `ui/tooltip-text`, `ui/texts`, `ui/node-text`, NEW `fixtures/undo-depth`, `fixtures/undo-labels`; `app-state` wrappers inlined.
- c0cb5f48 integrator's request: `vibe-starter/state` in chrome_reads, whole_map_reads, vibe_pads, rig_report tests.
- 7c517e5c verify-c deletions (see below).

No trailing `set! … false` lines were in the owned files.

## Tests run (all green)

- Unit: `css.colour-literals-test`, `views.child-context-retention-test`, `osc-settings-test`, `link-settings-test`, `midi-settings-test`, `inspector-test`, `parameter-controls-test`, `modulator-param-control-test`, `keyframe-modulator-panel-test`, `text-test`, `custom-param-renderers-test`, `show-table-test`, canvas tests, `chrome-reads`, `whole-map-reads`, `vibe-pads`, `comments-test`, `docs-test`.
- UI (headless), per change: cue-chain-list, clipboard, item-effects, vibes, preset-param-editor, modulator-editor, transform-clamp, settings, djlink-settings, addons-settings, keys, compact-editors, rekordbox-import, toolbar, dialogs, ilda-export, timecode-settings, midi-clock-settings, setup-dialogs, projector-drivers, shows-tab, zone-groups-tab, keyboard-trigger, timeline-editor, timeline-toolbar, zones, main-window, rig-report, takes, canvas-interaction; after the helper change the 27 touched ui_test namespaces at once (361 tests, 2,375 assertions).
- `clj -M:strip-comments --check` on the owned paths: prints nothing. kondo `src test scripts` at warning: clean. `clj -M:mac-arm:reflection`: passed, baseline unchanged.
- CSS probe (`/tmp`, not committed): every module's generated CSS before and after. The dead-CSS commit removes exactly the 67 rules; every later CSS commit leaves the text byte-for-byte equal.

## Deviations

- **02/consolidation F2, duplicate `.group-header.group-header-drop-*` kept.** cljfx.css writes hash-ordered rules; the probe shows the top-level copies come after `.group-depth-1/2/3`, so they win the border colour on a drop target. Deleting them changes what a user sees.
- **F2 zones pad families:** gone at HEAD (no `.zone-map-pad`); nothing to do.
- **F3 cell trigger menus:** landed (`cell-learn-items`); only the vibe rows were open.
- **F10 icon buttons, F11 MTC chip:** skipped. The sites differ in `:min-width`, `:disable` (absent vs false), `:visible/:managed` and icon size; one fn would change descs or take as many props as it saves. F11 is already two 7-line wrappers over `subs/timecode-chip`; merging the CSS families renames classes UI tests assert.
- **F13 placeholder:** skipped: `effect-parameter-editor` with no effect uses compact dims (no title, other spacing), a visible change.
- **List events keep their key sets** (copy has no on-change keys; toggle-collapse and set-enabled no component-id), rather than F1's one key set for all.
- **verify-c deletions, narrower than "23 tests":** a re-run classifier didn't reproduce verify-c's 11/12 lists, and most candidates read UI text through local helpers (tooltips, combo text). Deleted only what I checked a handler test pins: `setup-dialogs-test/axis-transform-boxes-stick-test` and the add-track and loop halves of `timeline-editor-controls-and-canvas-respond-to-clicks`. `start-from-chase-test` kept (it pins a tooltip's words), the snap toggle kept (its second half reads the combo).
- Docstring wraps at 88 columns (the old ones ~75), to fit the caps.
- `docs/VISUAL_EDITORS.md` is NEW (views' doc): `interactive-canvas`'s options and contract, `sizing/dims`, and the timeline canvas's press, release and key rules, which lived in docstrings far over the cap.

## Left

- The integrator may list `docs/VISUAL_EDITORS.md` in AGENTS.md's Key Documentation.
- F10, F11, F13 as above; 02 F4 (desc vocabulary) and T1 (reactivity harness table) were never in P0.
- `safety_editor_test.clj` left untouched (its local `app-state`, `undo-depth`).
