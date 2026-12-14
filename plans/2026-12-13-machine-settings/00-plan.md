# Machine settings leave the show; per-OS app folders; MIDI bindings name their controller

**Status:** Done (P1–P3, landed with alpha wave 1) progress (P1 `6909788b`, P3 `4a5a1ae9`, P2 `1a05252b` `7ae2205d` on `machine-settings/p1-p3`; as built: `as-built-p1-p3.md`)   **Last verified against:** ae55a75c (`src/` and `test/` unchanged at 2779e7f0)
**Depends on:** none   **Supersedes:** none   **Related findings:** alpha-readiness 03 A4, A5, A6; 02 F9; 06 F10; consolidation-review 12 F-2 (`plans/2026-12-07-consolidation-review/12-dead-code-plan.md:231`, built as `as-built-w3-input-state.md`); improvement-review 05 #5, #7

Tier 2: it changes the saved files (`persistent-state-mapping`, `[:config :input :trigger-map]`'s key shape, `rig.edn`'s and `recent.edn`'s place, a NEW `settings.edn`). The contract is `01-contract.md`.

## Start here

**Owner (2026-12-13):** every question in this plan is answered ★. 

P1, P2 and P3 are built on `machine-settings/p1-p3` (`as-built-p1-p3.md`), not merged. Next is the integrator's merge, the gate and the 200-seed trigger walk.

- **P1 `machine-settings/p1-app-dirs`:** one place names every folder. `rig.edn`, `recent.edn`, `addons/` and `debug-output/` move to a per-OS app folder. Logs get a folder of their own, and shows default to `Documents/LaserShow`.
- **P2 `machine-settings/p2-settings-file`:** the MIDI, OSC, DJ Link, timecode and window settings leave the show for `settings.edn`. Open and New no longer sync devices. The dead `[:config :grid]` and `[:config :idn]` go.
- **P3 `machine-settings/p3-midi-device`:** MIDI events, trigger-map keys, activations and learned fader keys carry the input's name.

P1 and P3 share no file, so they can run as parallel lanes (§10). P2 needs P1's `settings-file` path.

**Ordering with file-format-versions** (the plan that stamps `:format` on saved files; 02 F8, 03 A1): both edit `state/persistent.clj`. Land P1 and P2 first, so the first stamped show format carries no machine keys. The stamp plan then stamps `project-metadata.edn`, `rig.edn`, `recent.edn` and `settings.edn` in one phase. If the stamp lands first, P2 adds `:format` to `settings.edn` itself, and no old-show reader is needed: this all lands before the alpha, while AGENTS.md § No Users Yet still holds. The two conflict only as text: P2 edits `with-setup-in-use`, `default-show-files` and `domains/document-paths`, and the stamp edits `project-files`, `read-project` and `write-project!`. `honest-status` P2 (`read-project-or-reason`) touches the same file the same way.

**The owner's own files:** nothing migrates (No Users Yet). After P1, move `~/LaserShowProjects/rig.edn` and `recent.edn` into the app folder by hand, or start from an empty rig.

Read first: `state/persistent.clj` (all of it), `state/domains.clj:231-271` and `:467-482`, `state/history.clj:30-32`, `:149-182` and `:305-321`, `events/handlers/menu.clj:107-116` and `:197-216`, `events/handlers/input.clj:233-248` and `:320-410`, `triggers/bindings.clj`, `input/midi.clj:146-170`.

## 1. Current behaviour (file:line)

**Files and folders.** Each place builds its own path from `user.home`:
- `persistent/default-projects-dir` = `~/LaserShowProjects` (`state/persistent.clj:24-26`).
- `persistent/default-rig-file` = its `rig.edn`, unless the `laser-show.rig-file` property is set (`:28-36`).
- `recent-file/default-path` = its `recent.edn`, unless `laser-show.recent-file` is set (`state/recent_file.clj:24-32`).
- `addons/addons-dir` = `~/LaserShowProjects/addons`, unless `laser-show.addons-dir` is set. It builds the path again instead of using `default-projects-dir` (`output/addons.clj:33-41`).
- Help ▸ Save State Debug writes `default-projects-dir`/debug-output (`events/handlers/menu.clj:439`; `dev/user.clj:156-161` builds the path again).
- The Open and Save As choosers start in `default-projects-dir` (`menu.clj:138`, `:257`).
- No log file exists (02 F2, 06 F5).
- The test runner points the three properties at temp folders (`test/laser_show/test_support/isolation.clj:26-28`).
- README (`:116`, `:240-241`) and `docs/OUTPUT_DRIVERS.md:659-663` tell users these paths.
- *Confirmed* 03 A6 and 06 F10.

**Machine settings saved in the show.**
- `[:config]` is one document row: `:owner :show`, `:merge-defaults? true`, `:document :whole` (`state/domains.clj:471`).
- It holds these device, network and screen settings, documented at `domains.clj:235-254`:
  - `:window`: size, `:grid-split`;
  - `:osc`: `:enabled?`, `:port`, `:address-mappings`;
  - `:midi`: `:enabled?`, `:devices`, `:channel-filter`, the clock and MMC switches, `:clock-input`;
  - `:djlink`: `:enabled?`, `:latency-ms`;
  - `:timecode`: `:source`, `:offset-ms`, `:freewheel-ms`, `:ltc {:device :channel}`, `:mtc-input`.
- `:grid` (`:233`) and `:idn` (`:244`) are saved too, but nothing in `src/` reads them (grep of `[:config :grid` and `[:config :idn`: 0 hits outside `domains.clj`). The only other use is `default-show/project-metadata.edn:69`.
- This was the owner's F-2 ★ (a) on 2026-12-07, over (b) "a machine file next to `rig.edn`" (`12-dead-code-plan.md:231`).
- *Confirmed* 03 A4.

**Opening a show acts on them.**
- `handle-file-project-loaded` returns `:dispatch-n [:djlink/sync, :input/sync {:opened? true}, :timecode/sync]` (`menu.clj:212-213`). `new-project` sends `:djlink/sync` and `:timecode/sync` (`menu.clj:116`).
- `:djlink/sync` joins or leaves the Pro DJ Link network to follow `[:config :djlink :enabled?]` (`events/handlers/djlink.clj:76-101`).
- `:input/sync` connects the saved MIDI inputs and starts the OSC server when the show has it on (`events/handlers/input.clj:233-248`).
- `:timecode/sync` opens the saved LTC audio line (`events/handlers/timecode.clj:113-117`).
- The OSC server binds every interface and takes any sender (`input/osc.clj:165-178`; improvement-review 05 #5, still open).
- So opening a stranger's show can start an OSC listener for the whole LAN, join the DJ's CDJ network, and open an audio input.
- `with-setup-in-use` keeps the outgoing `:midi` and `:osc` only when the file has no map there (`persistent.clj:191-202`).
- `default-show-files` strips `machine-config-keys` [:window :idn :djlink :timecode :input] and the setup keys from the default show (`:342-355`).
- *Confirmed* 02 F9 and 03 A4.

**Undo and unsaved.**
- `history/prefs-config-keys` #{:preview :window :idn :osc :midi :cue :djlink :timecode} are "saved and mark the project unsaved, but are not undoable" (`state/history.clj:30-32`).
- So toggling OSC in Settings marks the show unsaved, and only Save keeps it.
- `restore-document` keeps the current prefs and restores the rest of `[:config]` (`:305-321`).

**The window.**
- `project-files` writes `[:ui :window-size]` into the show's `[:config :window]` (`persistent.clj:150-162`).
- `app/startup-show` opens at the reopened show's size (`with-saved-window-size`, `persistent.clj:327-340`; `app.clj:141-168`).

**MIDI bindings have no device.**
- `midi/create-midi-handler` knows the input's name (`device-name`) but dispatches `midi-msg->event`'s map without it (`input/midi.clj:146-170`, `:60-72`).
- `input-events/note-on` and the other constructors have no device field (`input/events.clj:18-35`).
- `bindings/lookup-key` is `{:source :channel :note}` (`triggers/bindings.clj:10-23`), and learn builds the same key (`events/handlers/input.clj:320-327`, `:364-398`).
- Activations are keyed the same way (`domains.clj:64`).
- Faders learn a store key `[source channel control]` (`input/store.clj:6-10`, `events/handlers/input_mapper.clj:18-28`, `input.clj:400-410`) into `[:config :input :macro-map]`.
- The bindings list says "MIDI Ch 1 Note 36" (`views/components/trigger_bank.clj:35-44`).
- So two controllers on channel 1 fire each other's bindings, and a fader learned on one moves with the other. *Confirmed* 03 A5.

## 2. Root cause

- **One root, two owners.** `[:config]` is a single `:owner :show` row, so anything placed under it travels in the zip. The persistence model already has owners (`:show` and `:rig`) and `:keys` rows (`persistent.clj:44-52`, `:173-189`), but `[:config]` doesn't use them.
- **Open had to sync.** Because the setup came from the show, Open had to apply it, and F-2 made that true on purpose.
- **No folder module.** No one module names the app's folders, so each caller builds its own path under home.
- **MIDI events drop the device.** The input's name is known in the handler closure but never reaches the event, so no key can carry it.

## 3. Reuse / extend

| Existing thing (file:line) | How it's reused |
|---|---|
| `domains/document-paths` rows `:owner`/`:keys` (`state/domains.clj:467-482`), `persistent-state-mapping` (`persistent.clj:44-52`) | `[:config]` becomes two `:keys` rows: `:owner :show` to the zip, `:owner :machine` to `:file :settings`. `project-files` and `checked-project-files` walk only `zip-filenames`, so the machine row never enters a zip |
| `replace-at-path`, `collect-data-for-paths`, `replace-document` (`persistent.clj:126-189`) | read and write the machine row (owners `#{:machine}`); `replace-at-path`'s `:keys` branch learns `:merge-defaults?` |
| `history/extract-document-state` `:document [keys]` support (`history.clj:43-62`) | the show row's `:document` lists only show keys, so the machine keys leave undo snapshots and the unsaved check |
| `recent-file/read-file`, `write!` (`recent_file.clj:38-83`) and `rig-store/write-text!` (`rig_store.clj:119-131`) | `settings-file` reads and writes the same way: tolerant read, atomic write through a temp file of its own |
| `rig-autosave/wrap-rig-autosave` (`events/handlers/rig_autosave.clj:34-48`), pipeline `events/core.clj:650-662` | the pattern for NEW `wrap-settings-autosave`, placed beside it |
| `effect-remember-recent` (`events/core.clj:213-215`), registry `:736-770` | the pattern for NEW `:settings/write` (inline, a small file) |
| `persistent/with-saved-window-size` (`persistent.clj:327-340`) | applied to `settings.edn`'s `:window` at start, not to the show's |
| `:input/sync`, `:djlink/sync`, `:timecode/sync` and their checks (`input.clj:233-248`, `djlink.clj:76-101`, `timecode.clj:113-117`) | unchanged; still sent once by `app/start!` (`app.clj:219-223`), now from `settings.edn`'s values |
| `addons/current-platform` OS detection (`output/addons.clj:68-80`) | moved into NEW `common.app-dirs` as `platform`, and called from `addons` (one copy) |
| `midi/create-midi-handler`'s `device-name` (`input/midi.clj:150`) | stamped on each event as `:device` |
| `isolation/isolated-properties` (`test_support/isolation.clj:26-28`) | gains `laser-show.settings-file` |

## 4. Changes per namespace

**P1**
- `laser-show.common.app-dirs` (NEW: today no module owns folders, and four callers build paths by hand):
  - `platform []`: moved from `addons/current-platform`, giving `{:os :arch}`.
  - `dirs [{:os :home :env :documents?}]`: pure, returns `{:app :logs :shows}` (contract §1).
  - `app-dir []`, `logs-dir []`, `shows-dir []`: read `System` props and env once, then call `dirs`. The `laser-show.app-dir` property overrides `:app` and `:logs`.
- `laser-show.state.persistent` (existing):
  - `default-projects-dir` (`:24-26`) becomes `(app-dirs/shows-dir)`.
  - `default-rig-file` (`:28-36`) becomes `app-dir`/rig.edn; the `laser-show.rig-file` property stays.
- `laser-show.state.recent-file` (existing): `default-path` (`:24-32`) becomes `app-dir`/recent.edn; its property stays.
- `laser-show.output.addons` (existing): `addons-dir` (`:33-41`) becomes `app-dir`/addons; its property stays. `current-platform` calls `app-dirs/platform`.
- `laser-show.events.handlers.menu` (existing): `:439`'s debug dir becomes `app-dir`/debug-output. `dev/user.clj:161` uses the same fn.
- `laser-show.views.components.rig-file-status` (existing, `:43`): `path-text` keeps its `~` shortening. Only its test's expected paths change.
- `test/laser_show/test_support/isolation.clj` (`:26-28`): gains a `laser-show.app-dir` row (a temp folder), so no test or probe reaches the user's app or log folder.
- If `2026-12-13-diagnostics` P2 landed first: delete its stopgap `persistent/default-log-dir` and the `laser-show.log-dir` property, including its isolation row. Its callers (`-main`, Help ▸ Open Log Folder, the start-failure text) call `app-dirs/logs-dir` instead.
- Docs: README `:116`, `:240-241`, plus a "Where your files are" table; `docs/OUTPUT_DRIVERS.md:659-663`.

**P2**
- `laser-show.state.domains` (existing):
  - `document-paths` (`:471`) splits `[:config]` into the show row and the machine row (contract §2).
  - Delete `:grid` (`:233`) and `:idn` (`:244`), and with `:idn` the `idn.stream` require.
  - Each machine key's `:doc` says "this machine's settings.edn, never a show's".
  - NEW `defstate settings-file {:path nil :error nil}`, beside `recent` (`:458-465`).
- `laser-show.state.persistent` (existing):
  - Delete `setup-keys`, `with-setup-in-use` (`:191-202`) and `machine-config-keys` (`:342`).
  - `default-show-files` (`:345-355`) keeps only its rig reset.
  - `project-files` (`:150-162`) stops merging `[:ui :window-size]`.
  - `replace-at-path` (`:173-183`) applies `loaded-value` per key on a `:keys` row with `:merge-defaults?`.
  - NEW `settings-document [state]`: the machine row's keys, with `:window` merged with `[:ui :window-size]`.
  - NEW `apply-settings [state doc]`: `replace-document` for `#{:machine}`, then `with-saved-window-size`.
- `laser-show.state.settings-file` (NEW, the recent-file shape; it does I/O, so it isn't in persistent):
  - `default-path []`: `app-dir`/settings.edn, overridden by the `laser-show.settings-file` property.
  - `read-file [path]`: a missing file gives `{}`, logged. A non-map gives `{}`, logged, and the file is kept aside as `settings.edn.unreadable` (contract §3).
  - `write! [path doc]`: `{:at}` or `{:error}`, through `rig-store/write-text!`.
- `laser-show.state.history` (existing):
  - `prefs-config-keys` (`:30-32`) becomes `#{:preview :cue}`.
  - `restore-document` (`:305-321`) merges the snapshot's undoable show keys over the current `[:config]`, so a machine key is never restored.
- `laser-show.events.handlers.settings-autosave` (NEW, the middleware's own ns as rig-autosave has): `wrap-settings-autosave [handler]` adds `:settings/write {:path :doc}` when `settings-document` minus the live window size changed and `[:settings-file :path]` is set. It goes into `handle-event-pipeline` next to `wrap-rig-autosave` (`events/core.clj:659`).
- `laser-show.events.core` (existing): NEW effect `:settings/write`. It writes inline, as `:recent/remember` does, and on `{:error}` dispatches `:settings/write-failed`.
- `laser-show.events.handlers.settings` (NEW, or a case in an existing handler; the lane picks the smaller file): `:settings/write-failed` shows a notice naming the path and the reason, and keeps `[:settings-file :error]`.
- `laser-show.events.handlers.menu` (existing):
  - `new-project` (`:107-116`) and `handle-file-project-loaded` (`:212-213`) send no `:djlink/sync`, `:input/sync` or `:timecode/sync`.
  - `handle-file-exit`'s final branch (`:305`) adds `:settings/write` with the window size now.
- `laser-show.events.handlers.input` (existing): `handle-sync` (`:233-248`) loses `opened?`, which only Open sent.
- `laser-show.app` (existing):
  - `start!` reads `settings.edn` after `load-rig` and before `startup-show` (`:188-189`): `persistent/apply-settings`, and `[:settings-file :path]` set.
  - `startup-show` (`:141-168`) drops `with-saved-window-size` on the show.
  - `start-test!` sets no path unless its state names one, as with `[:rig-file :path]`.
- `resources/default-show/project-metadata.edn`: exported again (`laser-show.default-show/export!`). Its `:config` loses `:djlink :grid :window :timecode :idn`.
- Docs: README `:125` rewritten ("saved on this computer, not in the show"); `docs/CLJFX_STATE_MANAGEMENT.md:104` becomes "Machine settings stay".

**P3**
- `laser-show.input.midi` (existing): `create-midi-handler` (`:146-170`) dispatches `(assoc event :device device-name)`. The name is as Java Sound gives it (`overtone.midi/midi-sources` `:name`), the same text `[:config :midi :devices]` holds.
- `laser-show.triggers.bindings` (existing): `lookup-key` (`:10-23`) adds `:device` for a MIDI note.
- `laser-show.events.handlers.input` (existing):
  - `learn-lookup-key` (`:320-327`) adds the same `:device`. It calls `bindings/lookup-key` instead, so there is one key builder.
  - `shown-fields` (`:353`) gains `:device`.
- `laser-show.input.store` (existing): NEW `device-store-key [source device channel control]` builds `[source device channel control]`.
- `laser-show.events.handlers.input-mapper` (existing): `store-keys` (`:18-28`) returns `[device-key any-key]` for a MIDI CC with a device. Fader learn takes the first that moved, so it learns the device key. The `:midi` modulator keeps reading the any-device key (`animation/modulator_evaluators.clj:156-162`).
- `laser-show.views.components.trigger-bank` (existing): `binding-label` (`:35-44`) gives "APC40 mkII · Ch 1 Note 36".
- `laser-show.events.handlers.triggers` (existing): no change. `:trigger/retire {:source :midi}` still retires every MIDI key (`:162-185`).

## 5. State placement

| Key / path | Lives in | Written by | Undo/dirty? |
|---|---|---|---|
| `[:config :window :midi :osc :djlink :timecode]` | app state; saved in `settings.edn` (the machine row) | the existing Settings handlers (`input.clj`, `djlink.clj`, `timecode.clj`, `timing.clj`, `ui.clj:94-98`); `app/start!` from the file | no / no (was: dirty) |
| `[:config :preview :cue]` | app state; saved in the show | as now (`ui.clj:115-135`, `timing.clj:315`) | no / yes (unchanged) |
| `[:config :input :pattern-pads :default-target :vibes]` | app state; saved in the show | as now | yes / yes (unchanged) |
| `[:config :grid]`, `[:config :idn]` | deleted | — | — |
| `[:settings-file :path :error]` (NEW) | app state, runtime: not a document root, never reset by New or Open | `app/start!` (path); `:settings/write-failed` (error) | no / no |
| `settings.edn` | disk, `app-dir` | the `:settings/write` effect (event thread, inline) | — |
| `[:config :input :trigger-map]` keys with `:device` (P3) | the show | the learn handlers (`input.clj:364-398`) | yes / yes (unchanged) |
| `[:trigger-runtime :activations]` keys with `:device` (P3) | app state, session | `events/handlers/triggers.clj` | no / no |
| input store `[:midi device ch cc]` (P3) | `input.store` runtime atom | the input-mapper thread (`input_mapper.clj:35-51`) | — |

Checked against `docs/CLJFX_STATE_MANAGEMENT.md` § Reactive state. Views read `[:config :midi …]` through their existing subs (`subs.clj`, the settings components). No path a view reads moves.

## 6. Events and effects

| Event / effect key | Exists? | Dispatched from (file:line) | Pure? |
|---|---|---|---|
| `:file/project-loaded` | yes | `:project/load` effect (`events/core.clj:206-211`) | yes; loses its three syncs |
| `:file/new-project` → `new-project` | yes | `title_bar.clj` File ▸ New; `menu.clj:107-116` | yes; loses its two syncs |
| `:input/sync`, `:djlink/sync`, `:timecode/sync` | yes | `app.clj:219-223` only, after P2 | yes |
| `:file/exit` | yes | `views/root.clj:208-210`, File ▸ Exit | yes; adds `:settings/write` |
| `:settings/write` (effect) | NEW | `wrap-settings-autosave`; `handle-file-exit` | effect: one file write, inline |
| `:settings/write-failed` | NEW | the `:settings/write` effect | yes: notice and `[:settings-file :error]` |
| `:recent/remember`, `:rig/write` | yes | unchanged; their paths come from `app-dirs` | — |
| MIDI `:note-on`/`:note-off`/`:control-change` with `:device` | changed | `midi/create-midi-handler` (`input/midi.clj:146-170`) on the MIDI receiver thread | data |

## 7. Data examples and invariants

See `01-contract.md` §1 to §4 for the dirs table, the two `[:config]` rows, `settings.edn` and the MIDI keys.

Examples (each becomes a test, §8):
1. A show saved by today's build has `:config {:osc {:enabled? true :port 9001} :djlink {:enabled? true} :midi {:devices #{"X"}} …}`. Open gives `[:config :osc]`, `:djlink` and `:midi` exactly as before the Open, and the effects hold no `:input/sync`, `:djlink/sync`, `:timecode/sync` or `:input/osc-start`.
2. Settings ▸ OSC on (`:input/osc-enable`) with `[:settings-file :path]` "/a/settings.edn": `:settings/write {:path "/a/settings.edn" :doc {… :osc {:enabled? true …}}}`, and `[:project :dirty?]` stays false.
3. An undo after an OSC toggle and a cue edit restores the cue and leaves `:osc` on.
4. The default show (`project-files`) writes a `project-metadata.edn :config` whose keys are exactly `#{:preview :input :cue :pattern-pads :default-target :vibes}`.
5. `settings.edn` holds `{:djlink {:enabled? true}}` only. Start gives `:djlink {:enabled? true :latency-ms 0}`, the other machine keys at their defaults, and `:djlink/sync` joins.
6. (P3) Controllers "APC40 mkII" and "Launchpad X", both ch 0 note 36, learned to cells [0 0] and [1 0]: each press plays its own cell, and releasing one doesn't end the other's hold.

Invariants:
- No zip member written by `project-files` holds a machine key.
- Open and New never change a machine key and never send a device sync.
- A machine key is never in an undo snapshot and never makes the show unsaved.
- `settings.edn` is written only by `:settings/write`, and never half (atomic move).
- Every learned MIDI key has a `:device` string. A keyboard, OSC or gamepad key is unchanged.
- A machine key missing from `settings.edn` is its domain default (`loaded-value`).

## 8. Tests (named test vars + fixtures)

**Pins first (committed green on today's code, before each phase changes anything):**
- `laser-show.state.persistent-test/a-filled-show-round-trips-test` (exists): kept. It is the show content that must survive.
- `laser-show.state.persistent-test/show-config-keys-pin-test` (NEW): it records today's `:config` key set of `default-show-files` (contract §2 "before"). P2 changes it in the same commit to the "after" set.
- `laser-show.state.rig-store-test` (exists, all): green before and after P1. Only the default-path test's expected path changes.
- `laser-show.events.trigger-walk-test/trigger-layer-invariants-hold-test` (exists): green before P3. P3 gives the walk's MIDI events a `:device` from two named inputs.

**P1**
- `laser-show.common.app-dirs-test/dirs-per-os-test` (NEW): the contract §1 table, rows 1 to 7.
- `…/xdg-must-be-absolute-test`, `…/no-documents-folder-falls-back-to-home-test`, `…/app-dir-property-overrides-test` (NEW).
- `laser-show.state.rig-store-test`: the `default-rig-file` test (`:355-368`) is updated.
- `laser-show.output.addons-test/addons-dir-is-built-from-user-home-test` (`:398-415`) is renamed `addons-dir-is-in-the-app-dir-test`.
- `laser-show.events.save-state-debug-test` (`:20-28`) and `laser-show.views.components.rig-file-status-test` (`:53-54`) are updated.
- `laser-show.test-support.isolation-test` gains `laser-show.settings-file`.

**P2**
- `laser-show.state.controller-setup-test`, rewritten:
  - `open-never-changes-the-machine-settings-test` (example 1; fixture: a zip written with today's `:config`);
  - `new-never-changes-the-machine-settings-test`;
  - `settings-changes-write-the-settings-file-test` (example 2);
  - `settings-come-back-at-the-next-start-test` (example 5, through `app/startup-show`'s caller);
  - `exit-writes-the-window-size-test`;
  - `the-start-opens-the-window-at-the-saved-size-test` (from `settings.edn`).
  - Delete `a-show-with-a-setup-part-at-all-has-its-own-test`, `open-never-turns-midi-off-test` and `a-show-with-its-own-setup-opens-with-it-test`: what they pin is gone.
- `laser-show.state.settings-file-test` (NEW):
  - `round-trip-test`;
  - `missing-and-garbage-read-as-empty-test`;
  - `unreadable-file-is-kept-aside-test`;
  - `failed-write-keeps-the-file-test`;
  - `every-bad-number-reads-safe-test`: `##NaN`, `##Inf` and text in `:latency-ms`, `:offset-ms`, `:freewheel-ms`, `:port`, `:width`, `:grid-split`, with one show-clock tick, as `open-sweep-test` does.
- `laser-show.state.history-test/undo-never-changes-a-machine-setting-test` (example 3) and `…/machine-setting-change-is-not-unsaved-test` (NEW).
- `laser-show.state.document-paths-test`: `project-zip-mapping-test` and `undoable-and-unsaved-test` (`:73`, which uses `[:config :grid]`) are moved to `[:config :vibes …]`.
- `laser-show.state.persistent-test`:
  - `show-config-keys-pin-test` (example 4);
  - `the-machines-timecode-never-ships-in-the-default-show-test` becomes `no-machine-key-ships-in-a-show-test`;
  - `default-show-round-trips-test` is kept, after the re-export.
- `laser-show.events.menu-file-handlers-test/open-sends-no-device-sync-test` (NEW).
- `laser-show.events.settings-autosave-test` (NEW):
  - `machine-change-writes-test`;
  - `show-edit-writes-nothing-test`;
  - `no-path-writes-nothing-test`;
  - `write-failure-shows-a-notice-test`.
- `laser-show.app-startup-test/reopens-the-last-show-test` keeps its show and gains a `settings.edn` fixture.
- `laser-show.services.open-sweep-test/every-saved-number-made-bad-keeps-the-clock-running-test`: its fixture's machine fields move to the settings test above.
- UI, headless: `laser-show.ui-test.settings-test/machine-settings-never-mark-the-show-unsaved-test` (NEW). It toggles the CDJ switch and the OSC switch, then `ui/wait-for!` that the title shows no unsaved mark. `laser-show.ui-test.window-size-test` is updated (`^:os-specific`).

**P3** (MIDI fixtures through `test/laser_show/input/fixtures.clj`'s midi-clj messages):
- `laser-show.input.midi-test/handler-events-name-their-input-test` (NEW): `create-midi-handler "APC40 mkII"` with `fixtures/note-on` dispatches `:device "APC40 mkII"`.
- `laser-show.triggers.bindings-test` (NEW ns):
  - `two-controllers-one-channel-test` (example 6);
  - `keyboard-osc-gamepad-keys-unchanged-test`.
- `laser-show.events.handlers.input-test`: `learn-records-the-device-test` and `fader-learn-records-the-device-key-test` (NEW).
- `laser-show.input.store-test` / `laser-show.events.handlers.input-mapper-test`: `cc-writes-device-and-any-keys-test` (NEW).
- `laser-show.views.components.trigger-bank-test/binding-label-names-the-controller-test` (NEW).
- UI, headless: `laser-show.ui-test.learn-controls-test` (exists) stays green, with its MIDI events given a `:device`.

The integrator also runs `TRIGGER_FUZZ_SEEDS=200 clj -M:<platform>:test -n laser-show.events.trigger-walk-test`.

## 9. Out of scope / alternatives considered

- **Replace or refactor (rule 12):** refactor in place. `[:config]`'s paths stay where they are: 124 references in 37 files read `[:config :midi …]` and the rest, and only the saved row's owner moves.
  - A NEW `[:machine]` root would rename all 124 for no change in behaviour.
  - `settings-file` is NEW only because no existing module reads or writes a machine file other than the rig's. The rig file has its own lock, backup and writer, which settings don't need.
- **OSC bound to loopback, and a "listen on network" switch** (02 F9's other half; improvement-review 05 #5): a tier-1 brief in `input/osc.clj`, not here. After P2 a show can no longer turn OSC on, which was the alpha concern. The switch's value, when it's built, is one more key in `settings.edn`.
- **Other machine state that saves nothing today:** `[:backend :input :keyboard :enabled?]`, `:gamepad`, `[:backend :link]` (auto-connect, latency, beat sync) and `[:projector-ui :broadcast-address]`. Each is later one more key in `settings.edn`: an additive key needs no migration, since a missing key is its default.
- **`:preview` as a machine setting:** its cells name the show's groups, which `routing/refs.clj:281-288` rewrites with the show. So it stays with the show.
- **OSC `:address-mappings` with the show:** they describe the controller's layout (a TouchOSC page), not the show, so they are machine.
- **Linux add-ons in `$XDG_DATA_HOME`:** one folder per OS is easier to explain and to open (Settings ▸ Add-ons ▸ Open add-ons folder).
- **Windows `Documents` behind OneDrive redirection:** `user.home\Documents` can be the wrong folder there. That goes in a manual-checks row, not in code.
- **The `:midi` modulator with a device param:** later. It reads the any-device store key, so it behaves as today.
- **Retiring only one controller's keys on its disconnect:** later; all MIDI keys retire, as today.

## 10. Lanes and merge order

| Lane | Branch | Owns (files, interfaces) | Focused tests | Merges after |
|---|---|---|---|---|
| A | `machine-settings/p1-app-dirs` | `common/app_dirs.clj` (NEW), `persistent.clj:24-36`, `recent_file.clj:24-32`, `addons.clj:33-80`, `menu.clj:138,257,439`, `dev/user.clj`, `test_support/isolation.clj`, README and OUTPUT_DRIVERS paths | P1's list | — |
| B | `machine-settings/p3-midi-device` | `input/midi.clj`, `input/store.clj`, `triggers/bindings.clj`, `input_mapper.clj`, `input.clj:320-410`, `trigger_bank.clj`, their tests, the trigger walk | P3's list | — |
| C | `machine-settings/p2-settings-file` | `domains.clj`, `persistent.clj` (the rest), `history.clj`, `settings_file.clj` and `settings_autosave.clj` (NEW), `events/core.clj`, `menu.clj:107-216,305`, `input.clj:233-248`, `app.clj`, the default show, docs | P2's list | A (and B if it landed: both touch `input.clj`, in different fns) |

## 11. Questions for the owner

- **Q1. Where do the controller, CDJ, timecode and window settings live?** Today they're saved inside every show, and opening a show applies them: it can start the OSC listener, join the DJ's CDJ network and open an audio input on someone else's computer. You chose this on 2026-12-07 (F-2 ★a).
  - (a) ★ A file on this computer (`settings.edn` in the app folder). A show never carries them, and Open and New never change them. Settings changes save themselves and don't make the show unsaved. **Why:** strangers will swap shows at the alpha, and the alternative turns their network settings on. Cost M (P2).
  - (b) Keep them in the show, but Open ignores them: the show carries dead data and the next start still applies the last show's. Cost S.
  - (c) Keep F-2 as built, plus a known-issues line.
  - Blocks P2.
- **Q2. Do learned controls (the trigger map and the fader map) stay with the show?**
  - (a) ★ Yes. They name the show's cells, shows and vibes, so a show keeps its controls on another computer. With another controller you learn again. Cost 0.
  - (b) On this computer, one map for every show: a pad bound to cell A1 plays whatever A1 is in the open show. Cost M, and the vibe-role bindings would need a home.
  - (c) Both: computer-wide keys (Stop, BLACKOUT, tap tempo) plus the show's own. Cost M–L, later.
  - Blocks P2's table.
- **Q3. How does a MIDI binding name its controller?** Two controllers on one channel trigger each other's pads today.
  - (a) ★ The input's name as the computer reports it ("APC40 mkII"), on every learned MIDI key, with no fallback. The bindings list shows the name. A show from a computer where that controller has another name needs a re-learn. **Why:** what you see is what matches. Cost S–M (P3).
  - (b) (a), plus: a press from a controller with no binding of its own plays a binding learned on a controller that isn't connected now. A borrowed show then works with one controller, but what a pad does depends on what else is plugged in. Cost M.
  - (c) No device: a known issue.
  - Blocks P3.
- **Q4. Which Windows folder?**
  - (a) ★ `%LOCALAPPDATA%\LaserShow`. **Why:** the rig's safety zones and calibration belong to this PC, and the Local folder doesn't copy them to another PC at a domain login.
  - (b) `%APPDATA%\LaserShow` (Roaming), as the review wrote.
  - Same cost either way. Blocks P1.
- **Q5. Where do shows save by default?**
  - (a) ★ `Documents/LaserShow` (your home folder when there's no Documents), with the app's files out of it. **Why:** it looks like a documents folder, and it is one.
  - (b) Keep `~/LaserShowProjects`, holding only shows.
  - Same cost either way. Blocks P1.

Reply all ★, or name the ids you'd change.
