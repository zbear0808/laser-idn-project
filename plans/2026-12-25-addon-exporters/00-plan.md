# Exporter add-ons: write a cue or effects in any file format

**Status:** Proposed (2026-12-25)   **Last verified against:** c5924d42
**Depends on:** none   **Supersedes:** none   **Related findings:** none

Tier 2: it changes the add-on descriptor (`laser-show-addon.edn`) and what an add-on may be. The contract is [`01-contract.md`](01-contract.md). Paths are under `src/laser_show/` unless they start with `test/`, `docs/`, `test-resources/` or `plans/`. NEW marks what doesn't exist yet.

## Start here

Nothing is built. Next is the owner's answers to §11, then P1.

The owner asked (2026-12-25) for a new kind of add-on that exports cues and effects in formats other than EDN, then for three separate exporters built on it: data formats, ILDA files and Pangolin files.

**In one paragraph:** today an add-on can only bring output drivers. This plan lets one bring **exporters** too. An exporter is a map with a name, a file extension, some settings and one function, `:export!`. The app finds the cue, asks for the settings, renders the frames if the exporter wants frames, and writes the file safely. The exporter only turns what it is given into bytes.

Phases, each of which ships alone:
- **P1** The contract, the registry and the loader. A jar with `:exporters` loads and is listed in Settings → Add-ons.
- **P2** The Export dialog and the write. The built-in `.ild` export becomes the first exporter (Q1), and its own dialog and events go.
- **P3** `docs/EXPORTERS.md`, README, and a sample exporter in the test fixtures.

**The add-ons themselves aren't here.** Each has its own private repo and its own plan. They share no code with each other. Each needs P1 to load and P2 to be used.

## 1. Current behaviour (file:line)

**Add-ons bring drivers and nothing else.**
- `jar-problem` (`output/addons.clj:109`) refuses a descriptor whose `:drivers` isn't a non-empty vector of qualified symbols. A jar with no driver can't load.
- `load-source` (`:296`) resolves the vars (`resolve-drivers` `:185`), checks them (`drivers-problem` `:219`) and registers all or none (`register-all!` `:229`). `unload-all!` (`:391`) finds the classloaders to close through the registered drivers.
- `app/load-addons` (`app.clj:110`) runs at startup, and `dispatch-drivers-loaded!` (`:120`) puts a function-free copy in state (`:addons/loaded`, `events/handlers/addons.clj:17`, into `[:backend :output]`, `state/domains.clj:380`).
- `laser-show.output.api` is the only namespace an add-on may use. Its frame readers (`output/api.clj:19-56`) already do all an exporter of frames needs.

**A cue leaves the app in two ways.**
- *Save to Project Folder* writes EDN: `cell-file/write!` (`state/cell_file.clj:209`), whose documents are `cue-doc` (`:72`) and `effects-doc` (`:77`). The menu items are in `views/components/grid_cell.clj:316` and `:436`.
- *Export .ild…* writes one laser's frames of a cue, effects applied, in ILDA format 5 or 1. It is on a cue's menu (`grid_cell.clj:312`) and a show row's (`views/components/show_table.clj:464`). The events are `:ilda/export`, `-set`, `-save`, `-chosen` and `:ilda/exported` (`events/handlers/ilda.clj:76-139`), the dialog is `views/dialogs/ilda_export.clj`, and the effect is `:ilda/write` (`events/core.clj:606`).

**How the frames are made.** `offline-render/ilda-export!` (`services/offline_render.clj:171`) plays the cue away from the show clock (`play!` `:111`). For each beat it takes `sent-frame` (`:149`): the frame after calibration, the safety zone and the sanitizer. It pushes bytes through `write!`, one frame at a time, so a long export never holds every frame. `ilda-files/write-file!` (`state/ilda_files.clj:53`) writes a temp file and swaps it in only when all of it is written.

## 2. Root cause

The rendering and the safe write are general, but `ilda-export!` calls the ILDA encoder itself, and the dialog, events and effect are ILDA's own. The loader has the same shape: "an add-on" means "drivers". There is no seam where another format could plug in.

## 3. Reuse / extend

| Existing thing (file:line) | How it's reused |
|---|---|
| `play!`, `sent-frame`, `frame-beats` (`offline_render.clj:111`, `:149`, `:157`) | The frames an exporter is given. |
| `ilda-files/write-file!`, `write-failure` (`ilda_files.clj:53`, `:70`) | Every export is written whole or not at all, and a refusal's own sentence is the notice. |
| `cell-file/cue-doc`, `effects-doc`, `cue-name`, `effects-name` (`cell_file.clj:72`, `:77`, `:32`, `:38`) | The document and name an exporter of data is given: the same map the EDN file holds. |
| `driver/coerce-config`, `field-defaults` (`output/driver.clj:271`, `:158`), `driver-fields/grid-cells` (`views/components/driver_fields.clj:77`) | An exporter's settings use a driver's field specs, so the controls and checks exist. |
| `driver/with-loader` (`output/driver.clj:438`) | Runs `:export!` with the add-on's classloader. |
| `resolve-drivers`, `register-all!`, `jar-problem` (`output/addons.clj`) | Generalised to both kinds, still all or nothing. |
| `export-lasers`, `exportable?`, `export-title` (`handlers/ilda.clj:58-65`) | Move to the new handler unchanged. |
| `:fx/show-file-chooser` (`events/core.clj:519`), `async/submit!` | Where to save; the work runs on the pool. |

## 4. Changes per namespace

### P1: contract, registry, loader
- `laser-show.export.registry` (NEW, a runtime atom like `output.driver`'s, with no UI or app state): `validate [exporter]`, `register! [exporter]`, `unregister! [id]`, `lookup [id]`, `registered []`, `descriptors []` (no functions). It is its own namespace because an exporter shares only its fields with a driver.
- `laser-show.output.fields` (existing): takes `field-problems` and `fields-problems` from `output/driver.clj:39` and `:56`, made public. Two registries now check fields.
- `laser-show.output.addons` (existing):
  - `jar-problem` (`:109`) takes `:drivers`, `:exporters` or both, and refuses a descriptor with neither.
  - `resolve-drivers` (`:185`) becomes `resolve-vars`, for either kind.
  - `load-source` (`:296`) checks both kinds before it registers any, and undoes both on a failure. The status gains `:exporters [id …]`.
  - `unload-all!` (`:391`) unregisters both, and closes each jar's loader once.
- `laser-show.app` (`app.clj:120`): the dispatch also carries `:exporters (registry/descriptors)`.
- `laser-show.events.handlers.addons` (`:17`), `state/domains.clj:380`: keep `:exporters` beside `:drivers`.
- `laser-show.subs.projectors/addon-rows` (`subs/projectors.clj:226`) and `views/components/addon_settings.clj`: an "Exporters: JSON (:acme/json)" line, and folder text that says add-ons rather than output drivers.

### P2: dialog and write
- `laser-show.services.offline-render` (existing):
  - `play!` (`:111`) stops when `f` returns a `reduced`.
  - NEW `drawn-frame [pid tick max-points]`: the laser's composed frame from the tick's `:composed`, sanitized and cut, before calibration and the safety zone (Q2). `sent-frame` takes `max-points` too.
  - NEW `export-frames [state opts inputs on-dark]`: the frames as a one-shot reducible (contract §3). `on-dark` gets the calibration failure when no frame was lit.
  - `ilda-export!` (`:171`) goes. Its ILDA half moves to the built-in exporter below.
- `laser-show.export.ild` (NEW): the built-in `.ild` exporter: `file-start`, `frame-section` and `file-end` (`animation/ilda.clj:296-327`) behind the contract. Registered at load, as `driver.clj` registers IDN and LSPS (Q1).
- `laser-show.export.request` (NEW, pure): `document [state kind key]` and `file-path [path extension]`.
- `laser-show.events.handlers.export` (NEW): the events in §6. `handlers/ilda.clj` keeps import only.
- `laser-show.events.core`: NEW effect `:export/write`; `:ilda/write` goes.
- `laser-show.views.dialogs.export` (NEW, replacing `ilda_export.clj`): title, the rows the exporter's `:input` needs (Laser, Picture, Beats, Frames per second), then its own fields through `driver-fields/grid-cells`.
- `grid_cell.clj:312` and `:436`, `show_table.clj:464`: "Export .ild…" becomes an **Export** submenu, one item per exporter that takes that kind (ids `export-menu`, `export-<id>`). With no exporter for a kind, no submenu.

### P3: docs and sample
- `docs/EXPORTERS.md` (NEW): contract §1–§5 for authors, named there as an interface for add-ons. `LICENSE-EXCEPTIONS.md` already covers "any other interface that the Program's documentation names", so it doesn't change.
- `docs/OUTPUT_DRIVERS.md` §4.2 and §4.6: `:exporters` in the descriptor, and the new failure reasons.
- `README.md` (§ add-ons), `AGENTS.md` (the `export/` row; the add-on rule).
- `test-resources/addons/exporter/` (NEW fixture): a tiny exporter of each input.

## 5. State placement

| Key / path | Lives in | Written by | Undo/dirty? |
|---|---|---|---|
| exporter registry | runtime atom in `export.registry` | `addons/load-all!`, `unload-all!` | no |
| `[:backend :output :exporters]` `{id descriptor}` | app state, runtime | `:addons/loaded` | no, never saved |
| `[:ui :dialogs :export]` (shape in contract §6) | UI state, replaces `:ilda-export` (`domains.clj:183`) | `:export/open`, `:export/set`, `:export/set-field` | no |

Consumers: the dialog through `subs/dialog-data :export`; the menus through a NEW `subs/exporters-for [context kind]`. No request id is needed: `:export/done` only shows a notice for the path it carries, as `:ilda/exported` does.

## 6. Events and effects

| Event / effect key | Exists? | Dispatched from | Pure? |
|---|---|---|---|
| `:export/open {:exporter :kind :key}` | NEW | the Export submenus | yes |
| `:export/set {:field :value}` | NEW | the dialog's own rows | yes |
| `:export/set-field {:key :value}` | NEW | `driver-fields/grid-cells` | yes |
| `:export/save` | NEW | the Export… button | yes; opens the chooser |
| `:export/chosen {:file-path}` | NEW | the chooser | yes; returns `:export/write` |
| `:export/done {:path :error :warning :dark-reason}` | NEW | the effect | yes; a notice |
| `:export/write` effect | NEW | `:export/chosen` | file I/O and rendering, on the pool |
| `:ilda/export`, `-set`, `-save`, `-chosen`, `:ilda/exported`, `:ilda/write` | exist, removed in P2 | – | – |

For an effects cell, `:key` is the cell's id, not its slot, so a cell moved while the dialog is open still exports. `:export/chosen` looks everything up again: a cue, laser or exporter that is gone writes nothing and says so.

## 7. Data examples and invariants

The full tables are in the contract. The invariants, which become tests:
- **X-1.** An exporter never gets the app's state, a device or a path. It gets a request and `write!`.
- **X-2.** The file is whole or absent: a throw at any point leaves what was at that path.
- **X-3.** An export changes nothing: no undo step, no dirty mark, no live error status, no output.
- **X-4.** Frames are made one at a time as they are read. One that stops reading stops the render.
- **X-5.** Every frame has at least one point, at most `:max-points`, and only finite values inside −1..1 and 0..1.
- **X-6.** With "As this laser is sent it", the frames equal what `sent-frame` gives today.
- **X-7.** An add-on loads all or nothing, across both kinds.

## 8. Tests (named test vars + fixtures)

Pins that must pass before and after P2: `ilda-export-test` (`test/laser_show/animation/`), and `offline-render-test/ilda-export-is-the-laser-as-it-is-sent-test`, `ilda-export-writes-each-frame-before-it-renders-the-next-test`, `ilda-export-leaves-the-live-error-status-alone-test`, `ilda-export-says-why-a-failed-calibration-left-it-dark-test` (`offline_render_test.clj:85-144`), pointed at the built-in exporter with the same expected bytes.

- P1: `addons-test/exporter-only-jar-loads-test`, `neither-kind-is-refused-test`, `bad-exporter-registers-no-driver-test`, `unload-closes-an-exporter-jar-test`; `export.registry-test/validate-test`; `addons-handlers-test/loaded-keeps-exporters-test`; `ui-test.addons-settings-test/lists-exporters-test`.
- P2: `offline-render-test/export-frames-stops-when-reduced-test`, `export-frames-reads-once-test`, `drawn-frame-has-no-calibration-or-zone-test`, `drawn-frame-is-sanitized-test`; `export.request-test/documents-are-plain-edn-test` (every cue, effects cell and show of the shipped examples holds only contract §2's types); `events.export-handlers-test/*` (open, set, chosen with each thing gone, done with each result); `events.core-test/export-throw-leaves-the-old-file-test`; `ui-test.export-test/export-from-a-cell-menu-test`, `export-from-an-effects-cell-menu-test`, `export-from-a-show-row-menu-test` (replacing `ui_test/ilda_export_test.clj`, `^:os-specific`).
- P3: `addons-test/sample-exporter-writes-both-inputs-test`.

No file in AGENTS.md § Safety Stage changes. `drawn-frame` reads what the tick already holds. If P2 finds it must touch `multi_engine.clj`, it stops and asks.

## 9. Out of scope / alternatives considered

- **Import add-ons.** The same loader could take them later. Not asked for.
- **An exporter's own window, or preview.** Its settings are field specs, as a driver's are.
- **A list of points per frame in the document**, so one input would do. Rejected: a long cue would sit in memory whole, and a data exporter doesn't want points.
- **`:frame!`, `:start` and `:end` functions** instead of one `:export!` with a reducible. Rejected: some formats write a total length first, so they would keep state between three calls. One function can keep it in a `let`.
- **A separate export process or LSPS bridge.** Rejected: it can't see the cue.
- **Cancel and progress.** Today's `.ild` export has neither. Future.
- **Replace or refactor (rule 12):** the loader is refactored in place. The ILDA export's dialog, events and effect are replaced in P2: the seam is narrow (two menu items, one effect), the callers are in §1, and the pins above hold its bytes.

## 10. Lanes and merge order

One lane, in order: `addon-exporters/p1`, `p2`, `p3`. P1 and P2 both edit `output/addons.clj`'s status shape and `domains.clj`. Once P1 lands, the three add-on repos can start in parallel, since each touches only its own repo.

## 11. Questions for the owner

**Q1. The app can already export `.ild`.** A cue's right-click menu has "Export .ild…", with its effects applied, in true colour or indexed. What happens to it once there is an ILDA add-on?
- *a* ★ **Keep it, as the built-in exporter.** Everyone can export `.ild` with nothing installed. The add-on adds what it lacks (3D formats, the standard palette, file naming). With the add-on installed, the menu shows two ILDA items.
- *b* Take it out, so `.ild` export needs the add-on. One item in the menu, but the public app loses a feature to a private jar.
- *c* Skip the ILDA add-on, and add those options to the built-in one. The least code, but not the separate add-on you asked for.

★ a: nothing is lost, and the built-in one proves the contract. Blocks P2 and the ILDA add-on.

**Q2. Which picture goes in the file?** Today's `.ild` holds what one laser is sent: bent by that laser's calibration and cut by its safety zone. In another program, that program's own calibration would then bend it a second time.
- *a* ★ **A choice in the dialog, starting on "As this laser is sent it".** The other is "Before calibration and safety zone", with a line saying the file has no safety zone in it.
- *b* Only as sent. The safest file, but the wrong shape in BEYOND or on another rig.
- *c* Only before calibration. Right for other programs, but a file played straight to this laser ignores its zone.

★ a. This needs your yes in particular: a file made the second way can put light where this app's safety zone would have blocked it. Blocks P2.

**Q3. How much goes in one export?**
- *a* ★ **One cue, one effects cell or one show at a time**, from its right-click menu.
- *b* Also "Export every cue…" into a folder, one file each. It adds a folder chooser, file naming and a report of what failed, as a P4.

★ a: b can be added later without changing the contract. Blocks nothing.

Reply all ★, or name the ids you'd change.
