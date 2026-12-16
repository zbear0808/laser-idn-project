# QuickFX effects: spatial repeats and scroll, effect files, and a file browser

**Status:** Review (branch `quickfx-effects/p1-p2`: P1 89dfa5df 83b4a235, P2 f793cb63 2baf0539 18430721 dbefa374)   **Last verified against:** f0c2a472
**Depends on:** cue-browser/P3   **Supersedes:** none   **Related findings:** none

Tier 2: it adds two saved keyframe settings and a saved file (an effects cell as plain EDN), and changes the default show.

## Start here

The owner approved this direction (2026-12-16) and answered its decisions in the brief; no question is open. `proj-beyond-fb`'s `convert-quickfx-idn` turned BEYOND 5.8's QuickFX bank into one project per bank layer (`proj-beyond-fb/_temp/quickfx/out/NN-<layer>.zip`, each with an `.import-report.json` giving every cell's fidelity). This branch makes those effects play as BEYOND plays them, keeps them as files, and ships them.

- **P1** spatial keyframes gain `:repeats` and `:scroll`.
- **P2** effect files, a general file browser on both grid tabs, the converted effects as examples, a subset in the default show, docs.

Both phases are built on `quickfx-effects/p1-p2` and wait for the integrator. Next is the integrator's review and gate. When the converter writes its zips or reports again, run `(laser-show.quickfx-import/import! "<proj-beyond-fb>/_temp/quickfx/out")` then `(laser-show.quickfx-import/default-show!)` in a `:dev` REPL, and commit what changes.

- **P1: built** (pin `89dfa5df`, change `83b4a235`). As built: `kf/setting` (a setting as it plays: its value, or the default), `kf/repeats`, `kf/repeated?`, `kf/scroll-phase`, `kf/wrap-position`; `effects.clj` puts each per-point modulator's `:phase` (the frame's `scroll-phase`); both unified readers wrap with it. The panel's Period, Repeats and Scroll share one spinner (`number-setting`). `kf/filled` gives every opened animation the two settings, so the default show and Sheets 1 were written again with them (no value changed: the pin is `keyframes-test/defaults-change-nothing-test`). Tests: `keyframes-test` (pin, `repeats-and-scroll-test`, `scroll-follows-restart-on-test`, the filled sweep), `applied-controls-test` (Repeats, Scroll), `open-sweep-test` (both swept), UI `modulator-editor-test`, `compact-editors-test`.
- **P2: built** (`f793cb63` files, browser and events; `2baf0539` examples, importer, default show; `18430721` docs; `dbefa374` the import again, with the converter's `:repeats` and `:scroll`). Changed from §4 and §7: an effect file is saved and loaded **off** (`:active?` dropped on save, false on load), so a drop never changes what plays; a cue file names its kind `:cue`, an effect file `:effect` (the browser's `:effect` and `:example-effect`); the index holds `{:file :cell}`, the names come from the files. The importer needs `org.clojure/data.json`, added to `:dev` only. Tests: `cell-file-test` (17), `effects-handlers-test` (save, load undoably and off, the example drop), `browser-handlers-test/file-saved-names-the-file-and-lists-its-folder-test`, `examples-test` (`every-effect-example-reads-test`, `default-show-effects-come-from-the-examples-test`, `browser-lists-each-effect-bank-test`), `persistent-test` (the new-project tests, `default-show-fills-the-grid-test` with the layout below), `open-sweep-test/every-effect-file-number-made-bad-keeps-the-clock-running-test`, UI `file-browser-test` (10: the effects tab, an effect file and an example dragged onto effects cells, refused by the other grid, a cell into a folder, Save to Project Folder).

The default show's effects grid, every cell off but the Master:

| Row | 0 | 1 | 2 | 3 | 4 | 5 | 6 | 7 |
|---|---|---|---|---|---|---|---|---|
| 0 | Red | Orange | Yellow | Green | Cyan | Blue | Magenta | White |
| 1 | L / R | Up / down | Rock | Throb | Zoom | Bounce | Circle | Beat Bounce |
| 2 | Pulse | Flash | Strobe | Hue Scroll | RGB Cycle | RGB | Red White | Red Green |
| 3 | Master (on) | | | | | | | |

## 1. Current behaviour (file:line)

- A keyframe animation's settings are `kf/default-config` (`animation/keyframes.clj:19`), checked by `setting-valid?` (`:28`) and filled on open by `kf/filled` (`:43`; called from `state/persistent.clj:266`, `state/clipboard.clj:110`, `state/rig_file.clj:389`).
- A spatial driver's position is `calculate-spatial-position` (`keyframes.clj:76`), 0..1, never wrapping; `get-keyframe-position` (`:98`) and `eval-keyframe` (`:153`) read it. The per-point path is `effects.clj:164` `create-spatial-keyframe-params`, which builds `{:type :unified-keyframe-param :keyframe-mod … :param-key k}` modulators, compiled per frame by `compile-unified-keyframe-param` (`modulator_evaluators.clj:272`) or evaluated by `eval-unified-keyframe-param` (`:180`). Both clamp to the first and last keyframes. Nothing in the spatial path reads time, so a palette can't repeat across a frame or move.
- BEYOND's colour chases are palettes read at `q = frac(repeats·s + scroll·t)`. The converter reports each such cell `approximate`: "The palette scrolls 0.5 cycles per beat. A Laser IDN without spatial keyframe scroll holds it still".
- A cue cell saves as a file through `state/cue_file.clj` (`write!` `:162`, `read-file` `:208`, `cue-of` `:73`, `list-folder` `:220`); effects `:cue-file/read` and `:cue-file/write` (`events/core.clj:622`, `:632`, registered `:865`); events `:grid/save-cue-to-project`, `:grid/save-cue-file`, `:grid/cue-file-saved`, `:grid/drop-file` (`events/handlers/grid.clj:130`–`:185`). Effects cells have copy and paste (`events/handlers/effects.clj:35`, `:42`) and no file.
- The cue browser (`views/components/cue_browser.clj`) sits left of the cue grid only (`views/tabs/grid.clj:34`); it lists folders, cue `.edn`s, `.ild`s and show zips, and Examples' cues (`state/examples.clj:58` `list-folder`). Its drags use `dd/file-drag-type` (`views/components/drag_drop_cell.clj:39`); cue cells take them (`grid_cell.clj:54`–`:72`), effects cells don't.
- The default show's effects grid is the Master at `[0 3]` (`resources/default-show/content.edn`), written by `dev/laser_show/default_show.clj:48` `export!`. Its vibes' `:fx` and `:flash :fx` are empty (`resources/default-show/project-metadata.edn:31`–`:67`).

## 2. Root cause

The spatial readers have no time input and no wrap, and an effects cell has no file form and no place in the browser.

## 3. Reuse / extend

| Existing thing (file:line) | How it's reused |
|---|---|
| `kf/default-config`, `setting-valid?`, `filled` (`keyframes.clj:19`–`:56`) | the two settings join them; a missing or bad one opens as the default |
| `time/get-loop-time-from-context` (`animation/time.clj:44`), `pulses/rebase` (`animation/pulses.clj:140`) | `t` for `:scroll`, as `calculate-time-position` (`keyframes.clj:64`) reads it |
| `state/cue_file.clj` | becomes `state/cell_file.clj`: the same checks, `unique-name`, `claim!`, temp-and-move write, for both kinds |
| `clipboard/<-system-text`, `payload` (`state/clipboard.clj:99`, `:126`) | an effect file is the `:effects-cell` clip `{:type :effects-cell :name :data}` |
| `h/for-document`, `h/same-document?` (`events/helpers.clj`) | stamp an effect file's read, as a cue file's |
| `persistent/read-project` | the dev importer reads the converter's zips with it |
| `default-show/export!` (`dev/laser_show/default_show.clj:48`) | writes the default show with its new effects grid |

## 4. Changes per namespace

P1
- `laser-show.animation.keyframes` (existing): `default-config` gains `:repeats 1.0 :scroll 0.0`; `setting-valid?` gains `:repeats` positive finite, `:scroll` finite. NEW `scroll-phase [config context]` (frac(scroll·t), t the loop time in `:time-unit` from `:restart-on`'s newest press, 0.0 when `:scroll` is 0); NEW `repeats?`, `repeated [config]` and `wrap-position [repeats phase s]`; `get-keyframe-position` applies them for a spatial driver.
- `laser-show.animation.effects` (existing, `:164`): each `:unified-keyframe-param` modulator carries `:phase`, `scroll-phase` at the frame's time.
- `laser-show.animation.modulator-evaluators` (existing, `:180`, `:272`): both readers wrap the spatial position by `:repeats` and `:phase`.
- `keyframe_modulator_panel.clj` (existing, `:205`): spatial drivers show Repeats and Scroll spinners (`#keyframe-repeats`, `#keyframe-scroll`), through `:keyframe/update-setting`.

P2
- `laser-show.state.cell-file` (renamed from `state.cue-file`): `read-file [kind path]`, `write! [kind folder cell]`, `cue-of`, NEW `effects-of [text file-name]`, NEW `effects-doc [cell name]`, NEW `effects-name [cell]`; `list-folder` lists effect files as `:effect`.
- `laser-show.events.core`: effects `:cell-file/read` and `:cell-file/write` (renamed from `:cue-file/*`), with `:kind`.
- `laser-show.events.handlers.effects`: NEW `:effects/save-to-project`, `:effects/save-file`, `:effects/drop-file`, `:effects/file-read`. `:grid/cue-file-saved` becomes `:browser/file-saved` (`events/handlers/browser.clj`), for both.
- `laser-show.views.components.file-browser` (renamed from `cue-browser`): ids `browser-*`, classes `browser-*`; effect files and Examples' effects with glyph `✦`; cue-side files drag as `dd/file-drag-type`, effect files as NEW `dd/effect-file-drag-type`; a folder takes a cue cell or an effects cell. On the Effects tab too (`views/tabs/effects.clj`).
- `grid_cell.clj`: an effects cell takes effect-file drags (`:effects/drop-file`), a cue cell only cue-side ones; its menu gains **Save to Project Folder** (`#save-effects-to-project-menu-item`).
- `laser-show.state.examples`: NEW `effect-banks` (read from `examples/effects/index.edn`), Examples' effect folders listed as `:example-effect` entries.
- NEW `dev/laser_show/quickfx_import.clj`: `import! [out-dir]` reads each converter zip and report, writes one effect file per non-blocked cell under `resources/examples/effects/<bank>/`, the index, and `resources/examples/effects/SOURCES.md`; `default-show-effects! []` puts the chosen subset into the default show and exports it. Dev only.

## 5. State placement

| Key / path | Lives in | Written by | Undo/dirty? |
|---|---|---|---|
| `:repeats`, `:scroll` on a `:keyframe-modulator` | document (saved) | `:keyframe/update-setting` (`events/handlers/keyframe.clj:290`); `kf/filled` on open | yes |
| `[:chains :effect-chains [col row]]` from a file | document | `:effects/file-read`, `:effects/drop-file` (example) | yes ("Load Effects"), show-locked |
| `[:ui :browser …]` | UI state, session | `events/handlers/browser.clj` as now | no |

## 6. Events and effects

| Event / effect key | Exists? | Dispatched from | Pure? |
|---|---|---|---|
| `:effects/save-to-project` | NEW | effects cell menu (`grid_cell.clj` effects-cell) | yes, returns `:cell-file/write` |
| `:effects/save-file {:col :row :folder}` | NEW | a browser folder's drop of an effects cell | yes |
| `:effects/drop-file {:col :row :path :kind :example-cell}` | NEW | an effects cell's drop of an effect-file drag | yes, returns `:cell-file/read` |
| `:effects/file-read` | NEW | `:cell-file/read`'s `:on-result` | yes |
| `:browser/file-saved` | renamed from `:grid/cue-file-saved` | `:cell-file/write`'s `:on-result` | yes |
| `:cell-file/read`, `:cell-file/write` | renamed from `:cue-file/*`, gain `:kind` | handlers above and `grid.clj` | effects (pool) |

## 7. Data examples and invariants

`:scroll` and `:repeats` (s the driver's position, t the loop time in `:time-unit`):

| repeats | scroll | s | t | read at |
|---|---|---|---|---|
| 1.0 | 0.0 | 1.0 | any | 1.0 (today's, clamped, no wrap) |
| 2.0 | 0.0 | 0.75 | any | 0.5 |
| 1.0 | 0.5 | 0.25 | 1.0 beat | 0.75 |
| 1.0 | -0.5 | 0.25 | 1.0 beat | 0.75 |
| 3.0 | 0.25 | 0.5 | 2.0 beats | 0.0 |

Invariants: defaults give exactly today's value at every point; otherwise the read position is in [0, 1); the keyframe lookup stays clamp.

An effect file (`Red.edn`): `{:type :effects-cell :name "Red" :data {:name "Red" :active? false :items [{:type :effect :effect-id :set-color …}]}}`. It reads with `clipboard/<-system-text`'s checks; loaded, its ids are fresh and `:active?` is kept as saved.

The examples index (`resources/examples/effects/index.edn`): `[{:id :color-1 :name "Color 1" :effects [{:file "Red.edn" :cell [0 0]} …]} …]`, grid order (row, then column).

## 8. Tests (named test vars + fixtures)

P1: `keyframes-test/defaults-change-nothing-test` (pinned before the change: today's values on each spatial driver), `repeats-and-scroll-test` (the table above), `scroll-follows-restart-on-test`, `filled-replaces-settings-no-edit-makes-test` (extended); `modulation-test` per-point compile with repeats and scroll; UI `modulator-editor-test` or a keyframe panel test for `#keyframe-repeats`.
P2: `cell-file-test` (the cue tests renamed, plus `effects-round-trip-test`, `effects-refuses-a-cue-test`, `list-folder-test` with an effect file); `effects-handlers-test` save, load undoably and show-locked; `browser-handlers-test` `file-saved`; `examples-test/every-effect-example-reads-test`, `browser-lists-each-effect-bank-test`; `persistent-test/default-show-round-trips-test` and the new-project tests (new layout); `open-sweep-test/every-effect-file-number-made-bad-keeps-the-clock-running-test`; UI `file-browser-test` (renamed, plus an effect file and an example effect dragged onto effects cells, an effect file refused by a cue cell, an effects cell dragged into a folder); docs-test, comments-test.

## 9. Out of scope / alternatives considered

- Refactor, not replace: `cue_file.clj` and `cue_browser.clj` are renamed and extended in place.
- A NEW `state.effect-file` beside `state.cue-file` was rejected: `list-folder` needs both, and the two would share every helper.
- Listing the classpath for examples was rejected: a jar can't be listed, so the importer writes an index.
