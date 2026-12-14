# A default show, and reopening the last show at start

**Status:** Done (p1 3d24ccef, p2 d5d273e3, review fixes 0c6398ac, p3 a59107ef with review fixes 26505810)   **Last verified against:** d525081a
**Depends on:** none   **Supersedes:** none   **Related findings:** none (no plan in `plans/` covers a default show, recent files or reopening at start)

Tier 2: it adds two saved files, the default show (read on every start and every New) and `recent.edn`, and it changes what start and File > New load.

**First question for the owner (tier 2):** must files, add-ons or bridges made before this change still work? ★ No for saved shows and settings (your answer on 2026-11-25, 2026-12-03 and 2026-12-04). Add-ons and bridges aren't touched: no API, driver or wire change.

## Start here

The owner answered all ★ on 2026-12-04, and added: **no starter in the app's code**, the app reads the default show's EDN and nothing else, from a checkout and from the jar alike.

- **Phase 1: built** (`3d24ccef`). Seen red: the six `default-show-*` tests with `resources/default-show` moved aside (6 failures, 2 errors). The jar: `dev/jar_smoke.clj` on a local uberjar read the show from `jar:…standalone.jar!/default-show/content.edn`.
- **Phase 2: built** (`d5d273e3`). Not checked live with `start!` (it scans the network and opens devices); `app-startup-test` covers `startup-show`, which is all `start!` adds.
- **Review** (a reviewer on the whole diff): Save's `:dispatch then` ran before `:recent/remember`, so Exit after Save quit before remembering, and a parked Open was put behind the saved show. Fixed in `0c6398ac`, seen red first. `default-show-files` also leaves the machine's `[:config]` (devices, learned controls) at its defaults now.
- **Gate:** CI green on `e4df566d` (run 47474501880, 14 jobs). The run before, on `0c6398ac`, was red only in `rig-card-test/thumbnail-sampler-stops-with-its-node-test` (macOS 3/4), which passed 5 of 5 times locally and on the merged tree's CI. It's in code this plan doesn't touch.
- **Phase 3: built** (`a59107ef`), approved by the owner on 2026-12-14 from the screenshots and contact sheets (§8 Phase 3). The owner changed Q1 on 2026-12-13: the default show is 32 cues converted from BEYOND's stock 5.8 workspace, hand-picked, with none of the starter shapes; all eight converted BEYOND pages ship as example shows behind a new **File > Open Example** menu; and the cues drop their BEYOND zone targets (Q6; Q7 built with ★, still open).
- **Local gate on `a2e9f440`** (mac-arm): kondo, the reflection check, the unit suite (3474 tests), the whole headless UI suite (586), the dev-mode unit and menu-bar suites, and the jar smoke on a local uberjar, all green. Fixed on the way: the UI gallery's empty-cell scenes empty B3 first (`dev/laser_show/ui_gallery.clj`), and `show-clock-test/new-and-open-give-a-full-master-test` measures the Master on the starter's circle. CI on the branch: run 49239295191.
- **Review** (a reviewer on the whole diff): Undo after Open Example brought back the replaced show, and the unsaved-changes question said "closing"; fixed in `26505810`, seen red first. Gate on the branch after merging master: every local suite and CI's Linux and Windows jobs (run 49360203953), green.

- **Phase 1:** the default show is EDN shipped in `resources/` (so in the jar). Today's starter is exported into it unchanged, so nothing on screen changes. Start and File > New open it. `state/templates.clj` leaves `src/`: it becomes the test fixture `laser-show.test-support.starter`.
- **Phase 2:** the app remembers the last show opened or saved (`recent.edn`), and start! reopens it. When it can't, the app starts on the default show and a notice says why.
- **Phase 3 (Q1):** richer content for the default show, made in the app and reviewed by the owner before it ships.

Read first: `state/persistent.clj` (all of it), `app.clj:174-300`, `events/handlers/menu.clj:178-300`.

## 1. Current behaviour

- **Start.** `start!` (`app.clj:220`) builds `starter-state` (`app.clj:174`): `domains/build-initial-state` plus the code templates (`templates/apply-starter-cue-chains` `state/templates.clj:43`, `apply-starter-vibes` `:85`, `apply-starter-effects` `:98`), clean, with a new document id (`persistent/begin-document` `state/persistent.clj:292`). Then it loads the rig onto it (`load-rig` `app.clj:185`, called at `:243`) and calls `state/init-state!` (`:246`). Nothing about a previous session is read: every start shows the starter show, with `[:project :current-file]` nil (`state/domains.clj:295`).
- **The starter show** is made in code: eight shapes on row 0 (`templates.clj:19-40`), the vibes "Shapes" and "Lines" (`:64-83`), and the Master at `[0 3]` (`:98-103`). Its UUIDs are new each time.
- **File > New** (`:file/new-project`, dispatched from `views/components/title_bar.clj:68`, handled at `menu.clj:178`) calls `persistent/new-project-state` (`persistent.clj:412`). That runs the same three templates over the current rig and merges in the rig's groups (`rig-file/group-copy`).
- **File > Open** goes `:file/open` (`menu.clj:193`) → chooser → `:file/open-result` (`:214`) → effect `:project/load` (`events/core.clj:432`, registered at `:1254`; `persistent/read-project` `persistent.clj:433`) → `:file/project-loaded` (`menu.clj:263`) → `prepare-open` (`:235`), which calls `persistent/apply-loaded-project` (`persistent.clj:373`) and sets up the rig report. The success branch is `menu.clj:289-292`. A failure goes to `:file/project-load-failed` (`:295`), which shows a notice.
- **Save** goes through the effect `:project/save` (`core.clj:415`), which writes inline on the event thread, then `:project/mark-clean` with `:file-path` (`events/handlers/files.clj:12-24`, `persistent/mark-saved` `persistent.clj:249`).
- **Files outside a show.** Only `~/LaserShowProjects/rig.edn` exists (`persistent/default-rig-file` `persistent.clj:33`, read and written by `state/rig_store.clj`), plus the add-ons folder (`output/addons.clj:50`). Nothing records which show was open last.

## 2. Root cause

- **Remembering:** there is nowhere to keep it. The show zip is the art, and `rig.edn` is the venue's rig (D-30). No file belongs to the app's own session.
- **The default show:** it exists only as Clojure (`templates.clj`). It can't be designed in the app, and nothing can ship a show made in the app.

## 3. Reuse / extend

| Existing thing (file:line) | How it's reused |
|---|---|
| `persistent/apply-loaded-project` (`persistent.clj:373`) | Opens the default show exactly as Open does: checks the contents (`checked-project-files` `:150`), migrates, resets the session, marks it clean. It is called with path nil, so Save asks where to save. |
| `persistent/checked-project-files` (`:150`) | Checks the default show's members, as for any zip. |
| `ser/read-one-edn` (`state/serialization.clj:303`, private) | Reads each default-show member strictly. It becomes public, as `ser/read-edn-member`. |
| `persistent/project-files` (`:238`), `owned-paths` (`:198`) | Export: the show-owned paths of a state, written as the default show's members. |
| `menu/prepare-open` (`menu.clj:235`, public) | Reopening at start runs the same function as Open, so the rig report and its set-up question behave the same. |
| `rig_store` `force-write!` (`rig_store.clj:138`) and `move-into-place!` (`:150`), both private | Write `recent.edn` safely: a temp file, forced to disk, then an atomic move. Both become public. |
| `:rig/startup-notice` (`events/handlers/rig.clj:144`, routed at `:382`) | Shows the "couldn't reopen" notice once the window is up, the way `after-rig-loaded!` (`app.clj:211`) already shows the rig file's notice. |
| The `[:rig-file :path]` pattern (`domains.clj:646-651`) | nil means no file is read or written. `start!` sets the path, and `start-test!` (`app.clj:407`) leaves it nil, so no test and no test-mode REPL reaches the user's file. |
| `test-support.isolation/isolate-rig-file!` (`test/laser_show/test_support/isolation.clj:20`) | The same for `laser-show.recent-file`. |
| `dev/jar_smoke.clj` | Also checks that the default show reads from inside the jar. |
| `templates.clj` | Phase 1 exports it as the first default show, then moves it to `test/laser_show/test_support/starter.clj` (ns `laser-show.test-support.starter`): the fixture the unit tests and the UI fixture (`test/laser_show/ui_test/fixtures.clj:251-256`, which already redefines `app/starter-state`) start on, so the default show's content can change without moving 40 test namespaces. Nothing in `src/` requires it. |
| `io/resource` and the classpath | `resources/` is on `:paths` (`deps.edn:1`) and the jar copies it (`build.clj:83`), so one lookup by name serves a checkout and the jar. A jar's folder can't be listed, so each member is looked up by its name from `zip-filenames` (`persistent.clj:45`). |

Every NEW name is justified in §4.

## 4. Changes per namespace

**Phase 1: the default show as a shipped file**
- `resources/default-show/{content,project-metadata,hardware}.edn` (NEW): the show's members, pretty-printed so diffs are readable. `hardware.edn` holds an **empty rig** (`persistent/default-show-files`): the rig at its defaults, with no projector. With no lasers it never asks the set-up question (`rig-file/set-up-question` `rig_file.clj:238` returns nil) and renames no pin.
- `laser-show.state.serialization` (existing): `read-one-edn` (`:303`) becomes public as `read-edn-member`. The callers inside this namespace are renamed to match.
- `laser-show.state.persistent` (existing):
  - NEW `default-show-resource` = `"default-show/"`.
  - NEW `read-default-show ([] [resource-fn])` → `{filename data}`, each member looked up with `resource-fn` (default `io/resource`) under `default-show-resource`, read with `ser/read-edn-member`, then checked (`checked-project-files`). A member that isn't there is left out, as a zip's would be. nil plus a logged error when content.edn is missing or a member doesn't read. `resource-fn` lets a test read from a jar it builds.
  - NEW `default-show-state [state]`: `apply-loaded-project` with the default show and path nil, the rig's groups merged in, then `history/mark-clean`. When `read-default-show` is nil (a broken build: the tests make that impossible to ship), an empty show (the persisted paths at their defaults) with `[:ui :notice]` saying "The default show couldn't be read: starting with an empty show." There is no starter in code to fall back on.
  - `new-project-state` (`:412`) becomes `default-show-state`. Its docstring is updated.
  - NEW `default-show-files [state]`: `project-files` on an empty rig (so `hardware.edn` holds no laser and the rig-owned `[:chains :projector-effects]` is empty), with the machine's `[:config]` entries (window, IDN, OSC, MIDI, CDJs, learned controls) at their defaults. Export and the pin test use it.
- `laser-show.app` (existing): `starter-state` (`:174`) becomes `(persistent/default-show-state (domains/build-initial-state))` plus `begin-document`, for `start!` (`:243`) and `start-test!` (`:434`, `:439`). The `templates` require (`:24`) goes.
- `laser-show.state.templates` (existing, `state/templates.clj`) **moves** to `test/laser_show/test_support/starter.clj` as `laser-show.test-support.starter`, unchanged; its test (`test/laser_show/state/templates_test.clj`) becomes `laser-show.test-support.starter-test`. Every test require is renamed (one `sed`). `persistent.clj:23` and `app.clj:24` drop the require; the docstrings that name it (`domains.clj:561`, `vibes/faders.clj:13`) name the default show.
- `test/laser_show/ui_test/fixtures.clj` (existing, `:251-256`): its redefined `app/starter-state` builds from `test-support.starter`, so UI tests start where they do today.
- `dev/laser_show/default_show.clj` (NEW, dev only, ns `laser-show.default-show`): `export! []` writes `default-show-files` of the running app's state into `resources/default-show/`. It's how the owner, or an agent, ships a show they made in the app. It refuses while `[:project :dirty?]` is true.
- `dev/jar_smoke.clj` (existing): adds a check that `persistent/read-default-show` is non-nil from the jar, with its URL a `jar:` one, and that `start-test!` with no state mounts on the default show (its cue at `[0 0]`).

**Phase 2: remember and reopen**
- `laser-show.state.recent-file` (NEW: one small file format with its own reader and writer, the way `rig_store` is for the rig):
  - `default-path []`: the JVM property `laser-show.recent-file`, else `recent.edn` in `persistent/default-projects-dir`.
  - `read [path]` → `{:projects [abs-path …] :newer? bool}`. A missing or unreadable file gives `{:projects []}`, logged at WARN when unreadable.
  - `remember [projects file-path]` (pure).
  - `write! [path doc]`: uses `rig-store/force-write!` and `move-into-place!`. Returns `{:at}` or `{:error}`.
- `laser-show.state.rig-store` (existing): `force-write!` and `move-into-place!` become public.
- `laser-show.state.domains` (existing): NEW `(defstate recent {:path …})`. Runtime only: like `rig-file`, it is never saved, never undone and not reset by New or Open.
- `laser-show.events.core` (existing): NEW effect `:recent/remember {:path :file-path}`. It runs inline on the event thread, as `:project/save` does (`core.clj:415`), because the file is one line. It reads the file, applies `remember`, and writes it with `write!`. If the write fails, it logs at WARN and the show carries on.
- `laser-show.events.handlers.menu` (existing): the success branch of `handle-file-project-loaded` (`:289-292`) also returns `:recent/remember` when `[:recent :path]` is set.
- `laser-show.events.handlers.files` (existing): `handle-project-mark-clean` (`:12`) with `:file-path` does the same.
- `laser-show.app` (existing):
  - NEW public `startup-show [state recent-path]` → `{:state :notice}`. It reads `recent.edn`, takes the first path, `persistent/read-project`s it, and runs `menu/prepare-open` on the rigged state. If any step fails it returns `state` unchanged (the default show) with a notice.
  - `start!` calls it after `load-rig` and before `init-state!`, and sets `[:recent :path]`. Because the show is in place before mounting, the dispatches `start!` already makes (`:djlink/sync` `:280`, Carabiner) read the reopened show's switches, and the window never flashes the default show first.
  - `after-rig-loaded!` (`:211`) shows the reopen notice too. When the rig also has one, both sentences go in one notice.
- `test-support.isolation` (existing): NEW `isolate-recent-file!`, called from `isolate!`. `probe_test.clj:31`'s property list gains `"laser-show.recent-file"`.

**Phase 3: the default show's content, and the BEYOND examples** (Q1 as changed on 2026-12-13, Q6, Q7)
- Source: `proj-beyond-fb`'s `convert-workspace-idn --base-shapes` (`851124c`) run against this branch's base, which wrote 142 cues on eight pages of the stock 5.8.0.2193 workspace. Each page was opened (`default-show-state` with its contents), its `:target`s naming a `:beyond-…` group and those groups removed, and exported. Provenance, the counts and what the conversion drops are in `resources/examples/SOURCES.md`.
- `resources/examples/<id>/{content,project-metadata,hardware}.edn` (NEW): the eight pages, each on its BEYOND page's 10 × 6 grid, written by `export-example!`.
- `resources/default-show/*.edn`: 32 of those cues on the 8 × 4 grid, renamed (row A Classic Statics, B moving shapes from Boxes 1 and Mixed 2, C rings from Cones 1, D lines from Sheets 1; the table is in SOURCES.md), the vibes Shapes, Lines and the NEW Rings over them, and the Master as before. Written by `export!`.
- `laser-show.state.persistent` (existing): `read-default-show`'s body becomes NEW `read-show-resource [folder resource-fn]`, which it now calls with `default-show-resource`; the examples read through it too.
- `laser-show.state.examples` (NEW): `examples`, the list in menu order (`{:id :sheets-1 :name "Sheets 1"}`…), since a jar's folder can't be listed; `resource-folder` `"examples/"`; `example [id]`; `folder [id]`; `read-example ([id] [id resource-fn])`, nil for an id not in the list.
- `laser-show.events.handlers.menu` (existing): NEW `:file/open-example {:example id}`: an unlisted id does nothing; a recording waits; unsaved changes ask New's question (`parked-request` now keeps `:example`, so Don't Save re-dispatches it); else the effect `:example/load`. NEW `:file/example-loaded {:contents}` calls `new-project` with them (no file, clean, as New). The three show-replacing events join `history-excluded-events` (`events/handlers/history.clj`), so no Undo step brings back the replaced show, and the unsaved-changes question names the example (`views/dialogs/unsaved_confirm.clj`). NEW `:file/example-load-failed` says "Could not open the example <name>".
- `laser-show.events.core` (existing): NEW effect `:example/load {:example :on-loaded :on-failed}`, inline as `:project/load` is.
- `laser-show.events.show-lock` (existing): `:file/open-example` and `:file/example-loaded` join `blocked-events`.
- `laser-show.views.components.title-bar` (existing): NEW submenu **Open Example** (`#menu-open-example`, an item `#menu-open-example-<id>` per example) after Open Recent.
- `dev/laser_show/default_show.clj` (existing): NEW `export-example! [id]`, sharing `export!`'s writer. `dev/jar_smoke.clj` also reads every example from the jar.

## 5. State placement

| Key / path | Lives in | Written by | Undo/dirty? |
|---|---|---|---|
| `resources/default-show/*.edn` NEW | the jar, read only | `laser-show.default-show/export!` (dev) | n/a |
| `~/LaserShowProjects/recent.edn` NEW | a file of its own, the machine's | effect `:recent/remember` | n/a |
| `[:recent :path]` NEW | runtime domain (like `:rig-file`, `domains.clj:646`) | `start!` before `init-state!`; nothing else | no: not in `persistent-state-mapping` (`persistent.clj:53`) and not a document root (`history.clj:21-38`) |
| `[:project :current-file]` (`domains.clj:295`) | existing | nil after the default show opens; the path after a reopen (`apply-loaded-project` `:410`) | no change |

## 6. Events and effects

| Event / effect key | Exists? | Dispatched from (file:line) | Pure? |
|---|---|---|---|
| `:file/new-project` | yes (`menu.clj:178`) | `title_bar.clj:68` | yes. Now opens the default show. |
| `:file/project-loaded` | yes (`menu.clj:263`) | effect `:project/load` (`core.clj:438`) | yes. On success it also returns `:recent/remember`. |
| `:project/mark-clean` | yes (`files.clj:12`) | effect `:project/save` (`core.clj:426`) | yes. With `:file-path` it also returns `:recent/remember`. |
| `:recent/remember` | NEW effect | those two handlers | effect (file I/O) |
| `:rig/startup-notice` | yes (`rig.clj:144`) | `after-rig-loaded!` (`app.clj:211`) | yes |

Startup I/O (reading `recent.edn`, the zip and the resource) happens in `start!`, before mounting, as `load-rig` already does. No handler does I/O.

## 7. Data examples and invariants

`recent.edn` (a list, so Open Recent can come later in the same shape):
```clojure
;; Written by Laser Show: the shows opened or saved last, newest first
{:projects ["/Users/dj/LaserShowProjects/club-set.zip"
            "/Users/dj/LaserShowProjects/festival.zip"]}
```

`remember` (at most 10 paths, newest first, each path once):

| projects | file-path | → |
|---|---|---|
| `[]` | `"/a.zip"` | `["/a.zip"]` |
| `["/b.zip" "/a.zip"]` | `"/a.zip"` | `["/a.zip" "/b.zip"]` |
| 10 paths, `/z.zip` not among them | `"/z.zip"` | `/z.zip` first, the oldest dropped |
| `["/a.zip"]` | `"shows/../a.zip"` (with cwd `/`) | `["/a.zip"]`: the path is made absolute and normalized first |

`startup-show`:

| `recent.edn` | first path | result | notice |
|---|---|---|---|
| missing | – | default show, `current-file` nil | none |
| `{:projects ["/a.zip"]}` | reads | `/a.zip`, clean, `current-file "/a.zip"`, its rig report as Open gives it | none |
| `{:projects ["/a.zip"]}` | file gone (USB stick out) | default show | "Couldn't reopen a.zip: it isn't there. Started on the default show." (Q4: the path is kept) |
| `{:projects ["/a.zip"]}` | doesn't read | default show | "Couldn't reopen a.zip. Started on the default show." |
| not EDN | – | default show | none (logged at WARN); the next remember overwrites it |

Invariants:
1. Start opens nothing that File > Open of the same file wouldn't. Safety zones and calibration are the rig's and stay as they are (D-30). No cue plays until it's triggered.
2. The show the app starts on is clean (`[:project :dirty?]` false) and has an undo history of none.
3. The default show never gets a `current-file`: Save on it is Save As, so the jar is never written.
4. Only a write that succeeded (Save) or a read that succeeded (Open) is remembered. A failed Open or Save changes nothing in `recent.edn`.
5. With `[:recent :path]` nil (`start-test!`, unit tests), no file is read or written.
6. The pin (phase 1): `(default-show-files (default-show-state (build-initial-state)))` equals the shipped members. When a format change makes them differ, the test fails and names `export!`, so the shipped show never drifts from what this build writes. It is the old-file fixture with an idempotent round trip that the planning guide's tier 2 asks for.

## 8. Tests

**Phase 1**
- `laser-show.state.persistent-test` NEW `default-show-reads-from-the-classpath-test` (a checkout: the `file:` URL), NEW `default-show-reads-from-a-jar-test` (a jar built in a temp folder from `resources/default-show/`, read through a `URLClassLoader`'s `getResource`), NEW `unreadable-default-show-starts-empty-test`, NEW `default-show-round-trips-test` (invariant 6), NEW `default-show-has-no-file-and-is-clean-test` (invariants 2, 3), NEW `new-keeps-the-rig-and-its-groups-test` (the old `new-project-state` behaviour).
- `laser-show.test-support.starter-test` NEW `default-show-is-the-starter-test`: the default show equals the fixture, ids aside. It is run red before the export and green after (rule 12 b), and deleted in phase 3.
- Nothing in `src/` can require the fixture: `test/` isn't on the jar build's classpath (`build.clj:83` copies `src` and `resources`), so the jar build and `jar_smoke` fail if it does.
- `laser-show.events.menu-file-handlers-test`: the existing New tests stay green.
- `laser-show.services.open-sweep-test`: the default show joins its fixtures, so its numbers are swept as bad values.
- UI: NEW `laser-show.ui-test.dialogs-test/new-opens-the-default-show-test` (File > New, then wait for the row 0 shapes and the "Shapes" vibe).
- `dev/jar_smoke.clj` reads the default show from the jar (CI's "Build JAR" job).

**Phase 2**
- NEW `laser-show.state.recent-file-test`: `remember-test` (the table above), `read-missing-and-garbage-test`, `write-is-atomic-test` (no `.tmp` file is left behind, and an earlier file survives a failed move).
- NEW `laser-show.app-startup-test` (unit, temp folder, no mount): `reopens-the-last-show-test`, `missing-show-starts-on-default-with-notice-test`, `unreadable-show-starts-on-default-test`, `no-recent-file-starts-on-default-test`, `reopened-show-is-clean-test`. Fixtures: a zip saved with `persistent/write-project!` into the temp folder.
- `laser-show.events.menu-file-handlers-test` NEW `open-remembers-the-file-test`, `failed-open-remembers-nothing-test`, `save-remembers-the-file-test`, `no-recent-path-remembers-nothing-test` (each asserts the returned effect map).
- `laser-show.events.core-test` NEW `recent-remember-effect-writes-test` (temp file).
- `laser-show.ui-test.app-lifecycle-test` NEW `test-app-touches-no-recent-file-test`.

**Phase 3**
- Evidence for the owner (in the worktree's git-ignored `debug-output/beyond-default-show/`): `default-show-grid.png` (the 32 cells at beat 1.5), `default-show-time.png` (each cell over 12 beats), `default-show.png` (the Grid tab with Bend and RGB Triangles playing) and `example-classic-statics.png` (Classic Statics opened from the menu). The previous default show's sheet is the 8 starter shapes on row A.
- `laser-show.state.persistent-test`: `default-show-is-the-starter-test` is deleted, as planned, for NEW `default-show-fills-the-grid-test` (a named cue on all 32 pads, the three vibes over filled cells, the Master, only the default groups); `new-project-has-starter-vibes-test` becomes `new-project-has-the-default-shows-vibes-test`; `new-project-keeps-the-rig-test` compares the new show's cues to the default show's.
- NEW `laser-show.state.examples-test`: `every-example-reads-test`, `every-example-folder-is-listed-test`, `examples-round-trip-test` (invariant 6, for each example), `read-example-refuses-what-isnt-listed-test`, `shipped-cues-draw-on-all-test` (no target, only the default groups, and every cue of the default show and the examples renders on All), `default-show-cues-come-from-the-examples-test`.
- NEW `laser-show.events.open-example-handlers-test`: clean, dirty (asks, Don't Save, forced), recording, unlisted id, failed read, and through the pipeline.
- `laser-show.ui-test.menu-bar-test`: NEW `open-example-opens-the-example-test` (lists the examples, asks first with unsaved changes, Don't Save opens Boxes 1 with no file); `unimplemented-menu-items-are-gone-test` lists Open Example.
- `laser-show.events.show-lock-test/blocked-events-name-real-events-test` gets a valid `:file/open-example`.
- The jar: `dev/jar_smoke.clj` on a local mac-arm uberjar read the default show and all 8 examples from `jar:…standalone.jar!/`.

## 9. Out of scope / alternatives considered

- **Out of scope:** crash recovery or autosave of unsaved changes (Exit already asks, `menu.clj:392`); the Open Recent menu (Q5); several windows agreeing on `recent.edn` (the last writer wins, which is harmless for a list of paths).
- **Last path in `rig.edn`:** rejected. The rig file is the venue's rig, it carries a lock, and a second window opens it read only (`app.clj:185`), so that window could never remember anything. A show path doesn't belong in the rig either.
- **`java.util.prefs`:** rejected. On Windows it lives in the registry, it can't be reset by deleting `~/LaserShowProjects`, and tests can't point it at a temp folder.
- **Reopen through events after mounting** (dispatch `:file/open-result`): rejected. The default show would flash first, and the startup dispatches (`:djlink/sync`, Carabiner) would act on the default show's switches before the real show arrived.
- **The default show as a zip in `resources/`:** rejected. A binary diff can't be reviewed, and `ser/load-from-zip` reads files, not classpath entries.
- **Replace or refactor (rule 12):** `new-project-state` is refactored: it keeps its callers and name and changes its body. The code starter is **replaced** in `src/` (the owner's call): its callers are `app.clj:179-181` and `persistent.clj:423-425`, its golden is the exported EDN, and `default-show-is-the-starter-test` passes against it before the require goes. It lives on in `test/` as a fixture.
- **A code starter as the fallback:** rejected by the owner. A build whose default show doesn't read can't pass its tests, and a broken install starts empty, with a notice.

## 10. Lanes and merge order

One agent, in order: phases 1 → 2 → 3, one branch each (`default-project/p1`, `/p2`, `/p3`). Phase 2 touches `app.clj` and the handlers phase 1 also touches, and phase 3 is only content plus owner review. Parallel lanes would save little and conflict in `app.clj`.

## 11. Questions for the owner

**Answered 2026-12-04: all ★** (Q1 b, Q2 a, Q3 a, Q4 a, Q5 a), with no starter in the app's code (§4).


- **Q1. What the default show contains** (blocks phase 3; phases 1 and 2 don't need it).
  - (a) Today's starter only (8 shapes, 2 vibes, the Master). Cost: none; phase 3 is dropped.
  - ★ (b) An agent builds a richer show in the app in test mode: row 0 stays as today, and rows 1–3 add colour and movement variants of the shapes, a few effect cells (strobe, hue shift, a slow rotate), two more vibes, and one short timeline show as an example. You review a screenshot and the contact sheet before it ships. Cost: one phase, and your review. Why ★: new users see what the app can do, and you only have to say yes or no.
  - (c) You build it yourself in the app and run `export!`. Cost: your time. Phase 3 becomes your step.
- **Q1, changed 2026-12-13:** the owner chose BEYOND content instead of (b): hand-picked converted cues fill the default show, without today's starter shapes, and every converted page ships as an example.
- **Q6. Where the converted pages go** (answered 2026-12-13: ★ a). (a) ★ Ship all eight as examples behind File > Open Example. (b) All 142 cues in the default show, on a 10 × 16 grid. (c) Only the examples, the default show unchanged.
- **Q7. The BEYOND zone targets** (open: the owner's 2026-12-13 answer didn't name it, so it's built with ★). ★ Removed, so a cue follows its column and the show, then All, as the starter's did; kept, the cues would draw only on lasers put in groups named after BEYOND's zones.
- **Q2. What File > New opens** (blocks phase 1).
  - ★ (a) The default show, the same as first start. Cost: none. There is one starter to keep up to date, and New gives a show to change rather than an empty grid.
  - (b) The code starter (today's), so only the first start gets the default show. Cost: two starters that drift apart.
  - (c) An empty grid. Cost: New users who press New see nothing to play.
- **Q3. Does New forget the remembered show?** (blocks phase 2)
  - ★ (a) No. The next start reopens the last show you opened or saved, so a New you threw away doesn't lose your set.
  - (b) Yes. After a New, the next start is the default show.
- **Q4. When the remembered show can't be opened at start** (blocks phase 2).
  - ★ (a) Start on the default show with a notice naming the file, and keep remembering it. A USB stick that wasn't plugged in works again on the next start.
  - (b) The same, but forget it. Cost: one missed stick means opening the show by hand next time.
- **Q5. File > Open Recent** (adds a phase 4 if yes).
  - ★ (a) Not now. `recent.edn` keeps a list of 10, so the menu can come later in the same file.
  - (b) Yes: a submenu of the 10, each going through Open's unsaved-changes question. Cost: one phase, with a TestFX test and `^:os-specific` (menus differ by OS).

Reply all ★, or name the ids you'd change.
