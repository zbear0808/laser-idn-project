# Exporter add-ons: write a cue, page, show or effects in another file format

**Status:** In progress (2026-12-25)   **Last verified against:** c5924d42
**Depends on:** none   **Supersedes:** none   **Related findings:** none

Tier 2: it changes the add-on descriptor and what an add-on may be. The contract is [`01-contract.md`](01-contract.md). Paths are under `src/laser_show/` unless they start with `test/`, `docs/`, `test-resources/` or `plans/`. NEW marks what doesn't exist yet.

## Start here

Next is P1. The owner's decisions (2026-12-25):
- **The existing `.ild` export stays exactly as it is.** The ILDA add-on does all it does, and more, on its own.
- **Exports leave out calibration and safety zones.** There is no choice in the dialog. This is the owner's yes for a file with no safety zone in it.
- **One thing per export.** A timeline show makes a file per zone. A page of cues is one file, for formats that have pages.
- **No JSON or YAML add-on:** EDN already does that job.

An add-on can only bring output drivers today. Here it can bring **exporters** too: a name, an extension, some settings and one function. The app finds the content, renders the frames, and writes the file safely. The exporter turns it into bytes. The add-ons live in private repos of their own and share no code.

- **P1** Registry and loader: a jar with `:exporters` loads and is listed.
- **P2** Rendering, the dialog and the write.
- **P3** `docs/EXPORTERS.md`, README, AGENTS.md.

## 1. Current behaviour (file:line)

- `jar-problem` (`output/addons.clj:109`) refuses a descriptor without `:drivers`. `load-source` (`:296`) registers all of a jar's drivers or none. `unload-all!` (`:391`) finds the loaders to close through the drivers.
- `app/dispatch-drivers-loaded!` (`app.clj:120`) puts a function-free copy in `[:backend :output]` (`events/handlers/addons.clj:17`, `state/domains.clj:380`).
- `offline-render/play!` (`services/offline_render.clj:111`) plays a cue away from the clock, a tick per beat. A tick's `:preview` (`frame-service/preview-data`) already holds the picture before routing to lasers: `:points` for the whole cue and `:ref-frames` for each zone.
- `ilda-files/write-file!` (`state/ilda_files.clj:53`) writes through a temp file.
- The `.ild` export (`events/handlers/ilda.clj`, `views/dialogs/ilda_export.clj`, `:ilda/write` in `events/core.clj:606`) writes one laser's frames as sent, calibrated and clipped.

## 2. Root cause

The loader knows one kind of add-on, and the one export is written around ILDA and a laser.

## 3. Reuse

`play!`, `frame-beats`, the tick's `:preview`, `frame-rules/sanitize-frame`, `ilda-files/write-file!` and `write-failure`, `cell-file/unique-name`, `driver/coerce-config`, `driver/with-loader`, `driver-fields/grid-cells`, `effects/resolve-effect-params`, `:fx/show-file-chooser`.

## 4. Changes per namespace

- `export.registry` (NEW): `validate`, `register!`, `unregister!`, `lookup`, `registered`, `descriptors`.
- `output.fields`: takes the field checks from `output/driver.clj:39-62`, public.
- `output.addons`: either kind or both, all or nothing across both; `:exporters` in the status.
- `services.export` (NEW): `requests [state exporter opts inputs]`: the contract's requests; `export! [state exporter opts inputs path]`: runs them and writes.
- `services.offline-render`: `play!` stops on `reduced`; NEW `pictures`.
- `events.handlers.export` (NEW), effect `:export/write` (NEW), `views.dialogs.export` (NEW), `subs.export` (NEW).
- `grid_cell.clj`, `show_table.clj`, the File menu: an Export submenu, shown only when an exporter takes that kind. "Export .ild…" stays beside it.

## 5. State placement

| Path | Lives in | Written by | Undo/dirty? |
|---|---|---|---|
| exporter registry | runtime atom | `load-all!`, `unload-all!` | no |
| `[:backend :output :exporters]` | app state, runtime | `:addons/loaded` | no |
| `[:ui :dialogs :export]` | UI state | `:export/*` | no |

## 6. Events and effects (all NEW, pure but the last)

`:export/open {:exporter :kind :key}`, `:export/set {:field :value}`, `:export/set-field {:key :value}`, `:export/save` (the chooser), `:export/chosen {:file-path}`, `:export/done`, and the effect `:export/write` on the pool. `:export/chosen` looks everything up again: content or an exporter that is gone writes nothing and says so.

## 7. Invariants

- **X-1.** An exporter gets a request and `write!`: no state, device or path.
- **X-2.** A file is whole or absent.
- **X-3.** An export changes nothing: no undo step, dirty mark, live error status or output.
- **X-4.** Frames are made as they are read.
- **X-5.** Contract §2's limits hold for every frame.
- **X-6.** The picture has no calibration, safety zone or laser fit in it.
- **X-7.** An add-on loads all or nothing.

## 8. Tests

`addons-test` (exporter-only jar, neither kind, a bad exporter registers no driver, unload), `export.registry-test`, `services.export-test` (each kind's request, X-2 to X-6, a show's zones and folder, effects samples and by-point), `events.export-handlers-test`, `ui-test.export-test`. The existing `.ild` tests stay as they are.

## 9. Out of scope / alternatives considered

Import add-ons; cancel and progress; moving the built-in `.ild` export onto this (the owner: not now). No file in AGENTS.md § Safety Stage changes.
