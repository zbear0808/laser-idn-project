# Errors as data, one place for their words, one way to write a file

**Status:** Ready (2026-12-30)   **Last verified against:** `b24dbffcf` (code as at `c2fa05547`)
**Depends on:** none   **Supersedes:** none   **Related findings:** sweep 07 F3, 11 #1, #3, #4, 04 F7, 06 #7; `01-build-phase-0-1.md` § 11

## Start here

Five phases, each green and useful alone. **Next is** P1. P3 needs P2 (it rewords the effects P2 moves); P1, P4 and P5 can go in any order. There are no open decisions. P2 builds phase 4 of `plans/2026-12-04-tech-debt/04-effects-namespaces.md`; that plan's phases 3 and 5 stay open.

Tier 2, because P1 changes what an engine's status carries and P3 touches how shows and the rig are saved. § 7 is the contract.

**Safety stage:** no listed file or fn is edited. `status-errors` (`backend/output_runtime.clj`) and `config-errors` (`backend/multi_engine.clj`) go on giving `{:message …}`, which P1 still reads. P1 changes one `throw` in `create-engine-for-projector` (`backend/multi_engine.clj:356`), which isn't on the list, in a file where other fns are.

Paths are under `src/laser_show/` unless they start with `test/`, `docs/` or `dev/`.

## 1. Current behaviour

- **Engine errors become text, then are parsed.** `output-errors/message` (`backend/output_errors.clj:31`) makes `"java.net.SocketException: Host is down"`. `words/class-and-message` (`status/words.clj:12`) splits it with a regex. `laser-error` (`:61`) also gets the driver id by regex and compares with "The streaming thread ended" and "No host". Nothing in `src/` produces "No host".
- **A wrapped error loses its advice.** LSPS throws `(ex-info "LSPS can't find host x" … e)` (`output/lsps.clj:132`). The status keeps only that sentence, so the card has no "Check its host name." IDN's card has it. An add-on that wraps its exceptions loses it too.
- **Two ways to word a file error.** `u/file-error-text` (`common/util.clj`) names the file and the reason; only the show zip and the rig use it. The rest use `u/error-text`, which for a `java.nio` exception is just a path, often a hidden temp file's. "An ex-info's own sentence, else *Couldn't … : reason.*" is written in `ilda-files/write-failure` and again in `read-error-sentence` (`events/core.clj:558`).
- **Five copies of "write beside it, then move":** `rig-store/write-text!` (`state/rig_store.clj:109`), `write-project!` (`state/persistent.clj`, with `staging-file` and `publish-project!`), `ilda-files/write-file!`, `addons/install!` (`output/addons.clj:391`), `move-folder!` (`services/export.clj:227`). Exports and add-on installs aren't forced to disk. The show zip and exports fail where an atomic move isn't supported; the others fall back.
- **`events/core.clj` is 1,001 lines.** 22 of its effect fns read or write files (`:165`–`:250`, `:372`, `:564`–`:668`).
- **An IDN laser's card has no Service field.** `idn-cells` (`views/tabs/projectors.clj:42`) is a hand-made Host and Port. `:projectors/update-settings` (`events/handlers/projector.clj:385`) would store a `:service-id` unchecked and leave the old number in `:stable-id`, so the next scan would add the laser again.
- **Settings doesn't say it isn't saving.** `settings-autosave/write-request` is nil in a second window (`[:rig-file :read-only?]`), but only the Projectors tab says so (`views/components/rig_file_status.clj:13`).
- **The show table reads a notice's timer as "refused"** (`(:dispatch-later effects)`, three times in `events/handlers/shows.clj:258`–`:301`). No user-visible bug today: no successful edit shows a notice yet.

## 2. Root cause

A failure is turned into a sentence where it happens, and the next layer needs the facts back. For files, the general helper has the shorter name and takes a file exception without complaint, and each writer was added beside the last.

## 3. Reuse

| Existing | How |
|---|---|
| `:kind`, `:busy?` on a status (`projector-status`, `output_runtime.clj`) | P1 adds two more kinds the same way |
| `words/network-error` (`status/words.clj:21`) | Unchanged: it already takes `{:class :message}` |
| `async/submit!`, `timers` (`events/effects/`) | P2's namespace sits beside them, in the same style |
| `driver-fields/grid-cells` with `:ids`, `driver/coerce-field` | P4, as Add Manual does since `e1154961d` |

## 4. Phases

### P1 · Engine errors as data · S–M
- `backend/output_errors.clj`: NEW `failure [e]` gives `{:message :cause}` (§ 7). An entry keeps both, replaced together at each report, and `snapshot` returns both. `message` stays for the log.
- `output/driver.clj:176` and `backend/multi_engine.clj:356`: the ex-data gains `:kind :not-installed`. (`:driver` alone isn't enough: bad settings carry it too.)
- `backend/output_runtime.clj`: `create-engine` keeps a status map in `[:failed id]` instead of a string, and `status` returns it. `projector-status` takes the first failing entry, not its message, and passes `:cause` on. The ended thread gets `:kind :ended`.
- `status/words.clj`: `laser-error` reads `:kind`, `:driver` and `:cause`. `class-and-message`, the driver regex, the "thread ended" comparison and the "No host" branch go.
- `docs/OUTPUT_DRIVERS.md` § 1.8: a wrapped `java.net` exception keeps the card's advice if it is passed as the `ex-info`'s cause.
- **Could go wrong:** a hand-made status in a test or the gallery that has only the old string now shows raw text. They are listed in § 8.

### P2 · The file effects move · S–M
- NEW `events/effects/files.clj`: `:project/save`, `:project/load`, `:example/load`, `:recent/remember`, `:recent/read`, `:settings/write`, `:debug/save-state`, `:rig/write`, `:rig/flush`, `:recovery/write`, `:recovery/clear`, `:recovery/set-aside`, `:addons/install`, `:rekordbox/read`, `:ilda/read`, `:ilda/write`, `:midi-file/read`, `:cell-file/read`, `:cell-file/write`, `:browser/list`, `:browser/read-item`, `:export/write`.
- Names and bodies stay the same, so `git diff --color-moved` shows a move. They become public, with a one-line docstring each.
- Save, load, example and settings-write go on inside the same turn. They take a third argument, `continue`; core passes its own `effect-dispatch` (`events/core.clj:128`). The new namespace never requires `events.core`.
- `events/core.clj` keeps the one literal registry and drops about 14 requires: about 770 lines.
- `.clj-kondo/config.edn`: the views' message names `events/effects/` instead of `events/core.clj`.
- **Could go wrong:** the `continue` effects must stay on the event thread. Don't send them through `submit!`.

### P3 · One wording, one writer · M
- NEW `common/files.clj`: `reason`, `failure`, `replace!` (§ 7). `u/file-error-text` moves there as `reason`; `u/error-text` stays for everything that isn't a file.
- **`replace!` takes over from** `rig-store/write-text!` (rig, settings, recent shows, recovery's `show.edn`), `write-project!`'s staging and move, `ilda-files/write-file!` (its callers are the ILDA export and `export/write-one!`) and `install!`'s copy. Those helpers are deleted. The rig's backup copy and the show's read-back run in `:before-move!`.
- `ser/save-to-zip!` writes to an `OutputStream` it is given and no longer forces it; `replace!` does.
- **`reason` or `failure` replaces `error-text` or the raw message in** `state/settings_file.clj`, `state/recent_file.clj`, `state/recovery_store.clj:82`, `state/cell_file.clj:196`, `:209`, `:262`, the outer catch of `ser/load-strict`, `output/addons.clj:101`, `:171`, `:290`, `:308`, `:368`, and `events/effects/files.clj`. `write-failure`, `read-failure` and `read-error-sentence` go.
- In `events/effects/files.clj`, NEW private `job!` holds the "merge the result, or `:error`, into `on-result`" that about ten effects repeat.
- `settings_file`, `recent_file` and `recovery_store` stop requiring `rig-store`.
- **Left apart:** `cell_file/write-edn!` (must never replace a file), `move-folder!` (a folder), the two `keep-aside!`.
- **Could go wrong:** this is the save path. `:before-move!` must run after the stream is closed, or the zip can't be read back on Windows.

### P4 · A Service field on an IDN laser's card · S
- `views/tabs/projectors.clj`: `idn-cells` goes. IDN uses `driver-fields/grid-cells` in `:commit` mode with `:ids` `projector-host-field`, `projector-port-field` and `projector-service-field`. The "Output:" row shows only the scanned name, when there is one.
- `views/components/driver_fields.clj`: each label gets the id `<field id>-label`, which replaces `projector-port-label`.
- `events/handlers/projector.clj`: `:projectors/update-driver-config` stops refusing `:idn`. It coerces with the field's spec and goes through `handle-projectors-update-settings`, which keeps its host and port rules and gains the Service rules in § 7.
- **Could go wrong:** the fields come from `[:backend :output :drivers]`, filled at start by `:addons/loaded`. A test state without it shows none.

### P5 · Settings says it isn't saving; the show table's refusal · S
- `views/tabs/settings.clj`: under the title, while `[:rig-file :read-only?]`, a wrapped `label-warning` label, id `settings-not-saved`: "Another Laser Show window is using this computer's settings. Changes you make here work in this window, but aren't saved."
- `events/handlers/shows.clj:235`–`:301` only: `commit-current` asks `edited` for `:problem` before it builds effects, and its two callers ask whether the edit is still open (`[:ui :shows :editing]`). No read of `:dispatch-later` is left.

## 5. State placement

| Key | Lives in | Written by | Undo/dirty? |
|---|---|---|---|
| `:cause`, `:kind`, `:driver` in `[:backend :streaming :status :projectors id]` | Runtime state | `:output/status`, from the status thread, as today | no |
| `[:failed id]` in `!intent` | Runtime atom, `output_runtime` | The lifecycle thread, as today | no |
| `:service-id`, `:stable-id`, `:service-name` of a projector | The rig document | `:projectors/update-driver-config` (P4) | yes, as Host is |

## 6. Events and effects

No key is added, renamed or removed. P4 changes which event the card's Host and Port send, from `:projectors/update-settings` to `:projectors/update-driver-config` (dispatched from `driver_fields.clj`'s `control`). Both are already under the show lock (`events/show_lock.clj:30`–`:31`).

## 7. Contracts

**P1, `(output-errors/failure e)`.** `:cause` is the first `java.net` exception in the chain (at most ten deep), and is left out when there is none. The class alone won't do: "Host is down" is only in that exception's own message.

| `e` | `:message` | `:cause` |
|---|---|---|
| `(SocketException. "Host is down")` | `"java.net.SocketException: Host is down"` | `{:class "java.net.SocketException" :message "Host is down"}` |
| `(ex-info "LSPS can't find host x" {} (UnknownHostException. "x"))` | `"LSPS can't find host x"` | `{:class "java.net.UnknownHostException" :message "x"}` |
| `(ex-info "E-stop active" {})`, or a string | as it is | – |

```clojure
{:state :error :error "LSPS can't find host x" :cause {:class "java.net.UnknownHostException" :message "x"}}
{:state :error :kind :not-installed :driver :acme/nova :error "Output driver :acme/nova is not installed"}
{:state :error :kind :ended :error "The streaming thread ended"}
```

**P3, `(files/reason op file-name t)`**, `op` being `:read` or `:write`:

| `t` | `:read` | `:write` |
|---|---|---|
| `AccessDeniedException` | `no permission to read x.ild` | `no permission to write x.ild` |
| `NoSuchFileException` | `x.ild doesn't exist` | `its folder isn't there` |
| `FileAlreadyExistsException` on `/a/B` | `B is in the way` | the same |
| `FileSystemException` with a reason | the reason | the reason |
| `FileNotFoundException` `"/a/x.mid (Permission denied)"` (`ZipFile`, MIDI and `slurp` throw this; *Ran* on JDK 27) | `Permission denied` | `Permission denied` |
| anything else | `u/error-text` | `u/error-text` |

`(files/failure op file-name t)` is an ex-info's own message when it has one, else `"Couldn't read x.ild: <reason>."` or `"Couldn't write …"`.

**P3, `(files/replace! path write! {:keys [no-atomic-move before-move!]})`:**
1. Makes the folder, then a new `.<name>.<uuid>.tmp` beside `path`.
2. `(write! out)` with a buffered `OutputStream`; then flush, force to disk, close.
3. `(before-move! temp)`, when given. A throw here refuses the write.
4. Moves in one step. On `AtomicMoveNotSupportedException`, `:no-atomic-move` decides, and every caller gives it: `:replace` is a plain replace, `:refuse` throws an `ex-info` that says so. Only the show file (`write-project!`) refuses; its recovery copy (`write-recovery-zip!`) replaces.
5. On any throw, `path` is as it was, the temp file is deleted (a failed delete is logged, never thrown) and the throw goes on.

**P4, the Service field:**

| Typed | `:service-id` | `:stable-id` was `[:unit U 1]` | was `[:host H 1]` |
|---|---|---|---|
| `2` | 2 | `[:unit U 2]` | `[:host H 2]` |
| blank, or `0` | nil | `[:host H 0]` | `[:host H 0]` |
| `300`, `x` | unchanged, the old text comes back | unchanged | unchanged |

- A typed `0` is kept as a blank is, here and in Add Manual: IDN's service 0 is the default service, never an output of its own (IDN-Stream § 2.2; IDN-Hello lists outputs 1–255). A number a scan found, 0 included, stays as the scan gave it.
- Blank is what a laser added by hand has, so the next scan takes it over (`rig/match-discovered`) instead of adding it twice.
- A changed Service drops `:service-name` and checks the address again, since "has no output 2" depends on it. The engine restarts (`fingerprint` has `:service-id`).
- Two lasers on one output isn't refused: `rig-check` already warns.

**What the user will notice:**

| Phase | Before | After |
|---|---|---|
| P1 | LSPS or an add-on with an unknown host: the raw text, no advice | "Can't find host", "Check its host name." |
| P3 | "Couldn't write out.ild: /…/.out.ild.118.part." | "Couldn't write out.ild: no permission to write out.ild." |
| P3 | Settings, cue files, add-ons and Open: a path as the reason | The reason in words |
| P3 | An export into a folder deleted meanwhile fails | The folder is made |
| P3 | A show can't be saved where atomic moves aren't supported, and the reason is the system's | Still refused, never a plain replace: "its disk can't replace a file in one step, so it wasn't saved, and the old file is untouched" |
| P4 | Service only when adding | On the card. Port is as wide as Host |
| P5 | Only the Projectors tab says settings aren't saved | Settings says so too |

## 8. Tests

- **P1:** `status.words-test/laser-error-sentences-test`: its `raw` helper builds the status with `output-errors/failure`, which joins the two ends; add the LSPS row, drop "No host". `output-errors-test/message-says-what-a-driver-said-test` gets `failure`'s rows. `output-runtime-test/projector-status-picks-the-first-that-holds-test`: `:kind :ended`, and `:cause` passed on. `output-lifecycle-test/missing-driver-reports-error-test`: the new map. Hand-made statuses to update: `subs/status_test.clj:26`, `status/problems_test.clj:23`, `status/band_test.clj:30`, `:65`, `views/tabs/projectors_test.clj:39`, `:51`, `:85`, `ui_test/status_band_test.clj:14`, `ui_test/problems_test.clj:58`, `ui_test/streaming_status_test.clj:87`, `dev/laser_show/ui_gallery.clj:180`, `:185`. The integrator runs the output walk at 200 seeds (AGENTS.md § Testing).
- **P2:** no new test. `events.core-test/effects-and-co-effects-are-shared-maps-test` pins the key set. Private refs to update: `ilda_handlers_test.clj:31`, `:170`, `:223`, `export_handlers_test.clj:100`, `timeline/notes_test.clj:209`. Also run the menu-file, menu-system, rig-autosave, addons and rekordbox-import handler tests, `open-recent`, `save-state-debug` and `browser-handlers`.
- **P3:** NEW `common.files-test`: `reason-test` (moved from `util-test/file-error-text-test`, plus the read and `FileNotFoundException` rows), `failure-test`, and `replace-is-whole-or-nothing-test` (moved from `ilda-handlers-test/write-file-is-whole-or-nothing-test`, plus a throwing `:before-move!`, force before move, and the fallback). Existing vars keep their assertions and only change what they stub: `rig-store-test/write-is-atomic-test` (its fixed `rig.edn.tmp` goes), `persistent-test` (`a-save-is-forced-to-disk-before-it-replaces-the-show-test`, `write-project-says-why-test` and the one that stubs `publish-project!`), `menu_file_handlers_test.clj:623`, `:640`, `:652`, `serialization_test.clj:55`. One "it is connected" row each: `settings-file-test`, `cell-file-test`, `addons-test/unreadable-jar-fails-test`. `ilda_handlers_test.clj:253` needs a path whose parent is a file, since a missing folder is now made.
- **P4:** `projector-handlers-test`: NEW `a-lasers-service-can-be-changed-test`, § 7's table, then a scan after `2` and after blank that adds no second card for it. `applied_controls_test.clj:153`: the new event, plus a Service row. `setup-dialogs-test/projector-port-label-shows-whole-test`: the new id. `projector_drivers_test.clj:178`: Service in the same column.
- **P5:** `views.tabs.settings-test`: NEW `a-second-window-says-its-settings-arent-saved-test`, with and without `:read-only?`. The show table is held by `shows-handlers-test/edit-lifecycle-test`, unchanged.

## 9. Out of scope

- **A `:class` on a scan's error** (11 #3): the macOS check reads the text, which works. No bug, so no change.
- **The rest of `events/core.clj`** (tech-debt 04 phases 3 and 5): the desktop and device effects. The file effects alone bring it well under 1,000 lines.
- **`output-errors`' other throttles** (11 #2), **the small copies** (04 F8), and **undo labels read as "it changed"** in the timeline (06 #7's milder form, batch 2).
- **Replace or refactor:** refactor in place. `replace!` is new, and each old writer is deleted in the phase that moves its callers.
- **Alternative to P1's `:cause`:** a keyword per failure (`:unknown-host`, `:no-answer`), chosen in the backend. It needs the same matching on the OS's text, moved to a second file, for no gain now.

## 10. Files, and who else wants them

One lane, `tech-debt-phase2/errors`. It owns `backend/{output_errors,output_runtime}.clj` (not `status-errors`), `status/words.clj`, `common/files.clj`, `events/effects/files.clj`, `state/{rig_store,settings_file,recent_file,recovery_store,ilda_files,cell_file,serialization}.clj`, `write-project!` in `state/persistent.clj`, `output/addons.clj`, `write-one!` in `services/export.clj`, and `views/components/driver_fields.clj`.

| Shared file | This plan's part | The other |
|---|---|---|
| `events/core.clj` | The file effects, their requires and registry rows | 01 and 02 may edit device effects or the middleware chain; `timeline-panel` adds one line to `inner-pipeline`. Land P2 early |
| `events/handlers/shows.clj` | `:235`–`:301` | 05 owns the rest |
| `views/tabs/projectors.clj`, `events/handlers/projector.clj` | The connection rows; the two update handlers | 02 may edit the calibration list |
| `views/tabs/settings.clj` | One label under the title | 01 may edit the sections |
| `backend/multi_engine.clj`, `output/driver.clj` | One `throw` each | 04 may edit the calibration chain |
