# Diagnostics: a log a stranger can send, and failures that say why

**Status:** Done (P1–P4, landed with alpha wave 1) progress: P1–P4 built on `diagnostics/p1-p4` (`4a380376`…`1951bbf2`, as-built-p1-p4.md), not merged (owner: all ★, 2026-12-13)   **Last verified against:** 2779e7f0 (`src/` and `resources/` unchanged since `ae55a75c`)
**Depends on:** machine-settings/P1 (`app-dirs/logs-dir`; P2 here runs without it, on a stopgap)   **Supersedes:** none   **Related findings:** 02 F2, F4, F5, F6; 05 #4, #5; 06 F4 (the visible-version half), F5; 2026-12-03-ux-review ER-5, FR-6; 2026-12-03-improvement-review 02 Q5 (logback at INFO), 06 #2; 2026-12-12-simple-ux-review U3

## Start here

**Owner (2026-12-13):** every question in this plan is answered ★. 

A stranger who meets a bug has nothing to send today: a packaged build logs only to a console it doesn't have, About shows no version, a failed start quits with nothing on screen, and Save/Open failures say "Could not save friday.zip" with the reason only in that lost log. This plan gives the app a rolling log file at INFO with its version on the first line, logs uncaught exceptions and a failed start (and shows the latter), adds Help › Open Log Folder, shows the version in About, hides the three debug items outside dev mode, points Help › Documentation at user docs, and puts the reason in the Save and Open notices.

Nothing here changes a saved file's format, the wire, the engines or the safety stage. All four phases are Tier 1.

Nothing is built. Next is the owner's answers to the questions below, then P1. Read §1, then §7.

**Where the log lives.** `2026-12-13-machine-settings` P1 (`machine-settings/p1-app-dirs`) adds NEW `laser-show.common.app-dirs` with `logs-dir` (a per-OS log folder; its contract §1 decides where, and its `laser-show.app-dir` property overrides it for tests). If that lands first, P2 here calls `app-dirs/logs-dir` and builds no stopgap. If P2 lands first, it adds the stopgap NEW `persistent/default-log-dir` beside `default-rig-file` (`state/persistent.clj:28-36`): the `laser-show.log-dir` property, else `~/LaserShowProjects/logs`. machine-settings P1 then deletes it and its property, and its three callers (`-main`, Help › Open Log Folder, the start-failure text) call `app-dirs/logs-dir`. No user has a log yet, so nothing moves.

**Shared files.** P4 edits `write-project!` and `read-project`'s neighbour `open-project` in `state/persistent.clj`, as file-format-versions does (`write-project!`, `read-project`); the two conflict as text only, and the second to land merges by hand.

**Coordination with honest-status P2.** P4 here builds the reasons honest-status P2 plans (`2026-12-03-honest-status/00-plan.md` §4 P2, §6 rows `:file/save-failed {:reason}` and `:file/project-load-failed {:reason}`), so the alpha gets them without the status band. P2 then only moves the text from the notice into its problems list. P4's fns change `write-project!`'s and `open-project`'s return values instead of adding P2's `…-or-reason` wrappers (a pass-through each); P2's §4 persistent bullet should cite these when its owner next edits it. Question D1.

### Questions for the owner

- **D1. Who builds the Save/Open reasons?** Today a failed save or open says only "Could not save friday.zip"; the why is in the log. ★ **A:** this plan's P4 builds them now (S), and honest-status P2 later moves the same sentences into its problems list. *B:* wait for honest-status P2 (M, after its P1 band), so the alpha ships with reasonless notices. *Cost of A:* P2's plan text is a little stale until its owner edits it. Blocks P4.
- **D2. Save State Debug…** (with simple-ux U3, the same question: answering one answers both). It writes the whole app state as EDN into `~/LaserShowProjects/debug-output`. ★ **A:** dev mode only, with IDN Stream Logging and Zone Routing Debug: the log is what a stranger sends, and a state dump holds every path and setting, to ask for by hand when a bug needs it. *B:* keep it for users, under Help › Troubleshooting with Open Log Folder. *C:* as today. Blocks P3.
- **D3. How much log to keep.** ★ **A:** `laser-show.log` plus 4 rolled files of 5 MB each, 25 MB at most; a run starts appending to the current file with a header line. *B:* 10 × 10 MB (100 MB, weeks of shows, more to attach). *C:* one file per run, the last 10 runs (easy to find "the run that broke", but a long show is one huge file). Blocks P2.
- **D4. What Help › Documentation opens.** There is no user guide; `README.md` §"A Tour of the App" (`README.md:44`) is the nearest. ★ **A:** `https://github.com/zbear0808/laser-idn-project#a-tour-of-the-app` (the repo is public), until a user guide or INSTALL doc exists, which then changes one constant. *B:* `QUICKSTART.md`, which starts with installing a JDK and the Clojure CLI (06 F13): developer steps. *C:* a link pinned to this build's tag, once the version scheme has tags. Blocks P3.
- **D5. Where the log folder ends up** is machine-settings' contract §1 (`logs-dir`), not asked here. This plan needs only that Help › Open Log Folder and the start-failure text name whatever folder `logs-dir` gives.

Reply all ★, or name the ids you'd change.

### Phases

| Phase | Branch | What the user gets | Size | Tier |
|---|---|---|---|---|
| P1 | `diagnostics/p1` | the version in About; one fn that reads it | S | 1 |
| P2 | `diagnostics/p2` | a rolling log file at INFO, the version first; uncaught exceptions logged; a failed start logged and shown | S | 1 |
| P3 | `diagnostics/p3` | Help › Open Log Folder; debug items dev-only; Documentation → user docs; "see the log" names the menu | S | 1 |
| P4 | `diagnostics/p4` | Save and Open failures say why, in the notice and at start-up | S | 1 |

P3 needs P2 (the log dir and the file it names). P1, P2 and P4 are independent.

## 1. Current behaviour (file:line)

Each claim from reports 02, 05 and 06 was checked at HEAD; "confirmed" below means read in the code now.

**Logging.** `resources/logback.xml:4-24`: one `ConsoleAppender` (`:4-8`), root INFO (`:11-13`), `laser_show` and `laser-show` at DEBUG (`:16-17`), `beat-carabiner.core` WARN (`:24`) (confirmed 02 F2, 05 #4, 06 F5). `.github/workflows/release.yml:188-219` passes no `--win-console`, and a macOS `.app` has no terminal, so a packaged build's lines go nowhere (confirmed). The tests log to a file of their own (`test-resources/logback-test.xml`, `-Dlogback.configurationFile` in `deps.edn:200`, `:227`, `:255`, `:325`), pinned by `laser-show.logging-test/tests-log-to-a-file-test` (`test/laser_show/logging_test.clj:22-31`). SLF4J has one provider, logback's (`deps.edn:20-26`, `logging_test.clj:17-20`; improvement-review 06 #2 is fixed), and `dev/jar_smoke.clj:51-62` checks the jar reads `logback.xml`.

**Timbre.** beat-carabiner logs through timbre, not SLF4J (`deps.edn:20-26`). Timbre's default config is `:min-level :debug` with a `println` appender to stdout (timbre 6.7.1 `default-config`, read from the jar), so its lines never reach logback or a file. `start!` merges `{:min-level [["beat-carabiner.*" :info] ["*" :debug]]}` (`src/laser_show/app.clj:180-182`, confirmed 06 F5); `app_lifecycle_test/test-mode-from-start-test-until-start-or-stop-test` (`test/laser_show/ui_test/app_lifecycle_test.clj:194-205`) uses that call as `start!`'s first step. Removing `"*"` alone would make the rest `:trace` (timbre's `may-log?` defaults to `:trace`), so it becomes `:info`, not nothing.

**Noise at INFO.** Every grid press logs two INFO lines: "Trigger mode resolution:" (`events/handlers/grid.clj:23`) and "Grid cell pressed:" (`:44`). With a file at INFO, a show writes two lines per press, and improvement-review 02 Q5 already asks for them at DEBUG. `log/info` elsewhere in `events/handlers/` (16 in `menu.clj`, 2 in `projector.clj`, 2 in `history.clj`, 1 each in `input_mapper.clj`, `keyframe.clj`, `timing.clj:314`) are one per user action: kept.

**No uncaught handler.** `grep -rn UncaughtExceptionHandler src test dev` finds nothing (confirmed 06 F5). The event agent has its handler (`app.clj:76-78`, `:90`) and the renderer its own (`:42-44`, `:89`); a thread that dies otherwise, including an exception thrown on the FX thread outside cljfx's renderer, goes to the JVM's default, stderr.

**Start-up.** `-main` (`app.clj:338-343`) calls `start!` with no `try` (confirmed 02 F5). `start!` (`:174-234`) loads the rig, the recent show and add-ons, opens the output runtime and devices, and mounts the UI; a throw ends the JVM's main thread with a stack trace on stderr, and the window, if any, stays without services. The steps that catch their own errors (`load-rig` `:131-139`, `startup-show` `:141-165`, `load-addons` `:95-103`) are unchanged.

**Version.** `VERSION:1` is `1.0.0`; `build.clj:6` reads it and writes it as the jar manifest's `Implementation-Version` (`build.clj:75-76`); `release.yml:179` passes it to jpackage. Nothing in `src/` reads it: `grep -rn getImplementationVersion src` finds nothing, and About (`views/dialogs/about.clj:8-52`) shows the name, a description and the licence (confirmed 02 F4, 05 #5, 06 F4). On the dev classpath `VERSION` is outside `src`/`resources` (`deps.edn:1`), so only the jar can know its version.

**Help menu.** `title_bar.clj:170-215` `help-menu-items`: Documentation (`:176-178`), About (`:182-185`), then **IDN Stream Logging** (`:189-192`) and **Zone Routing Debug** (`:194-197`) for everyone, Reload Styles and Reload App Code behind `dev-mode?` (`:200-209`), then **Save State Debug…** for everyone (`:211-215`) (confirmed 02 F6, 05 #5). Their handlers: `menu.clj:408-414`, `:416-424`, `:436-440` (Save State Debug writes `persistent/default-projects-dir` + `/debug-output`). `subs/dev-mode?` (`subs.clj:1535-1539`) reads `dev-config/dev-mode?` (`dev_config.clj:20-23`), constant per JVM. The UI tests run with dev mode off (`:test-ui` sets no `laser-show.dev`, `deps.edn:320-333`), so they see the user's menu; no test clicks the three debug items (`grep` of `test/`).

**Documentation.** `menu.clj:395-401`: `:help/documentation` opens `https://github.com/zbear0808/laser-idn-project/tree/master/docs`, the developer docs (STALE_CLOSURES, CLJFX_STATE_MANAGEMENT, the IDN PDFs) (confirmed 02 F6, 05 #5). About's Documentation button sends the same event (`about.clj:41-45`). `laser-show.events.menu-system-handlers-test/documentation-handler-test` (`test/laser_show/events/menu_system_handlers_test.clj:417-420`) checks only `^https://`.

**Opening a folder.** `:system/open-folder {:path :on-failed}` exists (`events/core.clj:430-450`, registered `:767`): it makes the folder, opens it with `Desktop`, else `xdg-open` on Linux, and dispatches `:on-failed` with `:path` when it can't. Tests swap the platform calls with `events/set-folder-opener!` (`:415-420`; used in `test/laser_show/ui_test/addons_settings_test.clj:174-185`). Settings › Add-ons › Open folder is the one user (`events/handlers/addons.clj:51-58`), and its failure notice says "Couldn't open the add-ons folder. It is at <path>".

**"See the log".** Every failed handler or effect shows "Something went wrong with <event>; see the log" (`events/core.clj:166-170`, via `failure-notice` `:176-181` and `effect-failed!` `:183-193`; confirmed 02 F2). Pinned by `test/laser_show/ui_test/status_bar_test.clj:54` and `test/laser_show/events/core_test.clj:629`.

**Save and Open failures.** (confirmed 02 F2; honest-status §1's table at older line numbers)

| Failure | Where | What the notice says | Why is only in |
|---|---|---|---|
| `write-project!` false | `events/core.clj:195-204` → `menu.clj:240-243` | "Could not save friday.zip", plus `save-problem`'s text only for an unread ILDA file (`persistent.clj:398-409`) | `persistent.clj:419-459`'s `log/error` (missing member, zip write, read-back, any exception) |
| zip write throws (disk full) | `serialization.clj:30-51` catches, returns false | "Could not save friday.zip" | `serialization.clj:50` |
| this build can't reopen it | `menu.clj:222-238` (`prepare-open` throws) | "Could not save friday.zip" | `menu.clj:231` |
| `open-project` nil | `events/core.clj:206-211` → `menu.clj:217-220` | "Could not open friday.zip" | `persistent.clj:362-375`, `:384-396` |
| `prepare-open` throws on Open | `menu.clj:205-215` | "Could not open friday.zip" | `menu.clj:209` |
| the last show can't reopen at start | `app.clj:150-165` | "Couldn't reopen friday.zip. Started on the default show." | `app.clj:155`, `persistent.clj` |

The read path already makes sentences: `serialization/load-strict` throws ex-info such as "it isn't UTF-8 text", "content.edn is empty", "its CRC-32 isn't the one its zip records" (`serialization.clj:61-138`), and `checked-project-files` throws "content.edn is missing" (`persistent.clj:97-112`). The rig writer already turns a file exception into a reason (`rig_store.clj:44-52`, private `reason`: "no permission to write rig.edn", "rig.edn doesn't exist", the `FileSystemException`'s reason, the message, else the class).

## 2. Root cause

1. **Logging was set up for a developer at a terminal**: console only, DEBUG, and timbre's own println beside it. Nothing ever decided where a packaged build's lines go.
2. **The version reaches the manifest and stops**: nothing reads it back.
3. **`-main` trusts `start!`**, and no default handler catches what other threads drop.
4. **Help mixes the user's and the developer's items**: only the reload items were gated when dev mode came.
5. **The project I/O answers true/false and nil**, and its effects forward only the path, so the reason dies in a `log/error` below the handler.

## 3. Reuse / extend

| Existing thing (file:line) | How it's reused |
|---|---|
| `persistent/default-rig-file` (`state/persistent.clj:28-36`), `addons/addons-dir` (`output/addons.clj:33-41`), `recent-file/default-path` (`state/recent_file.clj:24-31`) | the stopgap `persistent/default-log-dir` follows their pattern (a JVM property, `laser-show.log-dir`, else under `default-projects-dir`) until machine-settings P1's `app-dirs/logs-dir` replaces all four |
| `isolation/isolated-properties`, `isolate!` (`test/laser_show/test_support/isolation.clj:25-41`) | gains `["laser-show.log-dir" "laser-show-test-logs" "logs"]` with the stopgap (machine-settings' `laser-show.app-dir` row replaces it), so no test or probe opens or makes the user's log folder |
| `:system/open-folder`, `events/set-folder-opener!` (`events/core.clj:415-450`) | Help › Open Log Folder; the tests' fake opener |
| `addons/handle-open-folder-failed` (`events/handlers/addons.clj:56-58`) | the log folder's failure notice, same words |
| `subs/dev-mode?` and its `(when dev-mode? …)` group (`subs.clj:1535-1539`, `title_bar.clj:200-209`) | the three debug items join the group |
| `isolation/with-system-properties` (`isolation.clj:10-18`) | the desc test flips dev mode |
| `handle-file-save-failed`'s `:reason` (`menu.clj:240-243`) | already prints "Could not save X: <reason>"; P4 only fills `:reason` for every failure |
| `rig_store`'s private `reason` (`state/rig_store.clj:44-52`) | moves to `common/util.clj` as `file-error-text`, beside `error-text` (`util.clj:233-237`); the rig writer (`rig_store.clj:147`) and the project writer both call it |
| `serialization/load-strict`'s and `checked-project-files`' ex-info messages (`serialization.clj:61-138`, `persistent.clj:97-112`) | the Open reasons, as they are |
| `jar_smoke/smoke!` (`dev/jar_smoke.clj:77-99`), CI's jar job (`.github/workflows/build-and-test.yml:333-353`) | checks the jar's version and that a log file gets written, on the jar that ships |
| `clojure.tools.logging.test/with-log`, as in `test/laser_show/app_logs_test.clj:23-35` | every logging assertion |

## 4. Changes per namespace

**P1, the version**
- `laser-show.common.build-info` (NEW): `(version)` → the `Implementation-Version` of the package its own AOT class came from (the uberjar, `build.clj:75-76`), else `"dev"`; read once (a `delay`). Why NEW: views and `app` both need it, and neither may require the other. It reads no file at run time.
- `laser-show.subs` (existing): NEW `app-version [_context]` → `(build-info/version)`, constant per JVM, as `dev-mode?` (`subs.clj:1535-1539`).
- `laser-show.views.dialogs.about` (existing, `about.clj:28-37`): NEW label `#about-version`, "Version 1.0.0" (or "Version dev"), between the description and the licence, from `subs/app-version`; its docstring names it.
- `dev/jar_smoke.clj` (existing): NEW private `check-version!`: `(build-info/version)` equals `(str/trim (slurp "VERSION"))` (the smoke runs from the repo root), called from `smoke!` (`:77-99`).

**P2, the log file and the crashes**
- `resources/logback.xml` (existing): `laser_show` and `laser-show` at `${laser-show.log-level:-INFO}` (`:16-17`); the console appender stays (dev and `clj -M:laser-show` read it). No file appender in XML: `-main` attaches it, so the tests and a REPL `(start)` write no user log.
- `deps.edn` (existing): `:dev`'s `:jvm-opts` (`:78`) gain `-Dlaser-show.log-level=DEBUG`, so dev keeps today's level.
- `laser-show.common.log-file` (NEW): the file appender and the JVM-wide hooks. Why NEW: logback and timbre interop that neither `app.clj` (lifecycle) nor `persistent` (files of the show) should hold; type-hinted.
  - `(attach! {:dir :file-name :max-file-bytes :rolled-files})` → the log file's absolute path. Adds a `RollingFileAppender` named `"LASER-SHOW-FILE"` (`FixedWindowRollingPolicy` 1..`rolled-files`, `SizeBasedTriggeringPolicy` at `max-file-bytes`, the console's pattern without colour) to logback's root logger; a second call with an appender of that name attached changes nothing and returns the same path. Synchronous, so a line is on disk before a crash (§9).
  - `standard` (NEW def): `{:file-name "laser-show.log" :max-file-bytes 5242880 :rolled-files 4}` (D3), the one place these values live.
  - `(route-timbre!)`: merges into timbre's config `{:min-level [["*" :info]] :appenders {:println {:enabled? false} :tools-logging <appender>}}`, whose `:fn` logs each record through `clojure.tools.logging` under its `:?ns-str`, so beat-carabiner's lines reach logback, its levels (`beat-carabiner.core` WARN, `logback.xml:24`) and the file.
  - `(log-uncaught!)`: `Thread/setDefaultUncaughtExceptionHandler` to a handler that logs ERROR "Uncaught on thread <name>" with the throwable. Nothing else: the thread is already gone, and the FX thread carries on.
- `laser-show.state.persistent` (existing), only if machine-settings P1 hasn't landed: NEW stopgap `(default-log-dir)` beside `default-rig-file` (`:28-36`): the `laser-show.log-dir` property, else `default-projects-dir` + `/logs`. Below, "the log dir" is this or `app-dirs/logs-dir`.
- `laser-show.app` (existing):
  - `start!` (`:180-182`): the merge becomes `{:min-level [["*" :info]]}`; it stays the first step.
  - `-main` (`:338-343`): `attach!` on the log dir with `log-file/standard`, `route-timbre!`, `log-uncaught!`, then logs NEW private `(start-line path)` at INFO, then `start!` in a `try`. On a `Throwable`: log ERROR "Laser Show couldn't start" with it, `stop!` (its own errors logged, `app-logs-test` pins that), NEW private `show-start-failure!`, then NEW private `exit-jvm!` with 1. Its docstring says so.
  - NEW private `start-failure-text [throwable log-dir]` → the dialog's words (§7.2), pure.
  - NEW private `show-start-failure! [text detail]`: a plain JavaFX `Alert` (ERROR, "Laser Show couldn't start", the text, the stack trace as expandable content), shown with `showAndWait` on the FX thread: `Platform/startup` when the toolkit isn't up, else `Platform/runLater` (kondo allows both in `app`), waited for with a promise. If the toolkit can't start (no display), the text goes to stderr and the exit goes on.
  - NEW private `exit-jvm! [code]` → `System/exit`; `exit!` (`:293-298`) calls it with 0, so the tests redefine one var.
  - the "Laser Show application started." line (`:233`) gains `javafx.runtime.version`, which exists only once the toolkit is up.
- `laser-show.events.handlers.grid` (existing): the two INFO lines (`grid.clj:23`, `:44`) become DEBUG (improvement-review 02 Q5's first bullet).
- `test/laser_show/test_support/isolation.clj` (existing): the `laser-show.log-dir` row (§3).

**P3, the Help menu and the words**
- `laser-show.views.components.title-bar` (existing, `help-menu-items` `:170-215`): users get Documentation, NEW **Open Log Folder** (`:id "help-open-log-folder"`), a separator, About. IDN Stream Logging, Zone Routing Debug and Save State Debug… move inside the `(when dev-mode? …)` group, after a separator, with Reload Styles and Reload App Code (D2 ★ A).
- `laser-show.events.handlers.menu` (existing): NEW `:help/open-log-folder` → `{:system/open-folder {:path <the log dir> :on-failed {:event/type :help/open-log-folder-failed}}}`; NEW `:help/open-log-folder-failed {:path}` → notice "Couldn't open the log folder. It is at <path>", `:info` (as `addons.clj:56-58`). `documentation-url` (`:395-396`) becomes the README tour (D4 ★ A). `handle` (`:448-489`) routes both new types; `events/handlers.clj:66` already routes `"help"`.
- `laser-show.events.core` (existing, `failure-text` `:166-170`): "; see the log" becomes ". Help › Open Log Folder has the details".
- `README.md` (existing): NEW short section "Reporting a problem" after "Saving Your Work" (`README.md:238`): the version from Help › About, the file from Help › Open Log Folder, what to attach.

**P4, reasons for Save and Open**
- `laser-show.common.util` (existing): NEW `(file-error-text throwable fallback-name)`, moved from `rig_store`'s private `reason` (`rig_store.clj:44-52`) with the file's name fallback as an argument ("the rig file", "the show"). `rig_store.clj:147` calls it; the private `reason` goes.
- `laser-show.state.serialization` (existing, `save-to-zip!` `:30-51`): drops its catch and returns nil; a failure throws, so `write-project!` words it. Its docstring says so.
- `laser-show.state.persistent` (existing):
  - `write-project!` (`:419-459`) → `{:saved? true}` or `{:saved? false :reason s}`, each refusal's sentence as in §7.3, an exception through `u/file-error-text`. It still logs each refusal once. Docstring updated.
  - `open-project` (`:384-396`) → `{:files m}` or `{:reason s}`; private `read-project-and-ilda` (`:362-375`) carries the reason out instead of nil: "it isn't there" for a missing file, "it isn't a show file (not a zip)" when the ex-info's cause is a `java.util.zip.ZipException` (`serialization.clj:119-122` wraps it, message "zip END header not found" or the like), else the ex-info's message as `load-strict` and `checked-project-files` word it. `read-project` (`:377-382`) keeps returning files or nil: its one src caller is `write-project!`'s read-back, which needs only equality.
- `laser-show.events.core` (existing): `effect-save-project` (`:195-204`) passes the write's `:reason`, so `save-problem` is no longer called twice (`write-project!` already refuses with it); `effect-load-project` (`:206-211`) passes `:reason` with `:on-failed`.
- `laser-show.events.handlers.menu` (existing): `handle-file-project-load-failed` (`:217-220`) shows "Could not open X: <reason>" when there is one; `save-to`'s catch (`:224-231`) and `handle-file-project-loaded`'s (`:205-210`) dispatch their failure with `:reason` "this build couldn't open it again: <message>" and "<message>".
- `laser-show.app` (existing, `startup-show` `:141-165`): reads `open-project`'s new shape; its notice becomes "Couldn't reopen X: <reason>. Started on the default show."

## 5. State placement

| Key / thing | Lives in | Written by | Undo/dirty? |
|---|---|---|---|
| the file appender `"LASER-SHOW-FILE"` on logback's root logger | runtime, logback's `LoggerContext` | `log-file/attach!`, from `-main` only | — |
| timbre's `:min-level`, `:appenders` | runtime, timbre's `*config*` root | `start!` (levels); `log-file/route-timbre!` from `-main` (appenders) | — |
| the JVM's default uncaught handler | runtime, JVM-global | `log-file/log-uncaught!`, from `-main` only | — |
| the version | constant per JVM (`build-info`'s delay) | the build (`build.clj:75-76`) | — |
| the log folder | computed per call: `app-dirs/logs-dir`, or the stopgap `persistent/default-log-dir` | its JVM property (tests), else the user's folder | — |
| `[:ui :notice]` with the reason | UI state (`state/domains.clj:168-169`) | `h/show-notice` from `:file/save-failed`, `:file/project-load-failed`, `:help/open-log-folder-failed`, `failure-notice` | no: `:ui` isn't a document root |

No new app-state key. The handlers stay pure: the log dir is read from JVM properties, as `default-rig-file` does where handlers already read it.

## 6. Events and effects

| Event / effect key | Exists? | Dispatched from (file:line) | Pure? |
|---|---|---|---|
| `:help/open-log-folder` | NEW | Help › Open Log Folder (`title_bar.clj`, P3) | yes: returns `:system/open-folder` |
| `:system/open-folder {:path :on-failed}` | exists (`events/core.clj:430-450`, `:767`) | `:help/open-log-folder`; `addons.clj:53` | effect: the pool |
| `:help/open-log-folder-failed {:path}` | NEW | `:system/open-folder`'s `:done`/`:failed` (`core.clj:442-447`) | yes |
| `:help/documentation` | exists (`menu.clj:398-401`), new URL | `title_bar.clj:176-178`, `about.clj:41-45` | yes: returns `:system/open-url` (`core.clj:379-391`) |
| `:help/toggle-idn-stream-logging`, `:help/toggle-zone-routing-debug`, `:help/save-state-debug` | exist, unchanged (`menu.clj:408-440`) | the Help items, now in dev mode only | as today |
| `:file/save-failed {:file-path :reason}` | exists; `:reason` now always set | `effect-save-project` (`core.clj:195-204`); `save-to` (`menu.clj:238`) | yes |
| `:file/project-load-failed {:file-path :reason}` | exists; `:reason` NEW | `effect-load-project` (`core.clj:206-211`), template at `menu.clj:152`; `handle-file-project-loaded` (`menu.clj:215`) | yes |
| `:project/save`, `:project/load` | exist (`core.clj:195-211`) | `menu.clj:233-236`, `:149-152` | effects: run inline on the event thread, as today |

No new effect. `-main`'s log set-up, dialog and exit aren't events: no app is running yet, or it has failed.

## 7. Data examples and invariants

### 7.1 The log

The first line of every run, logged by `-main` right after `attach!` (paths from a Mac):

```
2026-12-20 21:04:11.512 [main] INFO  laser-show.app - Laser Show 1.0.0 · Mac OS X 15.2 aarch64 · Java 25.0.1 (Oracle Corporation) · log /Users/ana/LaserShowProjects/logs/laser-show.log
```

| Input | Reaches the file? | Level |
|---|---|---|
| `(log/debug "Grid cell pressed:" …)` (after P2) | no; yes with `-Dlaser-show.log-level=DEBUG` (`:dev`) | — |
| `(log/info "Opening project:" path)` (`menu.clj:147`) | yes | INFO |
| `(timbre/debug …)` from `beat-carabiner.core` (a read timeout) | no: timbre `*` :info | — |
| `(timbre/warn "Lost Carabiner")` from `beat-carabiner.core` | yes, as logger `beat-carabiner.core` | WARN |
| a `RuntimeException` escaping a `Thread` named `rig-writer` | yes: "Uncaught on thread rig-writer" + stack trace | ERROR |
| a test run (`:test`, `:test-ui`) or a REPL `(start)` | no user log: `-main` alone attaches | — |

Invariants:
1. Only `-main` attaches the file, routes timbre and sets the uncaught handler; `start!`, `start-test!`, `stop!` and every test leave the user's log folder alone (the isolation row keeps even Open Log Folder off it).
2. `attach!` is idempotent: one appender, one path.
3. The file never exceeds `max-file-bytes` × (1 + `rolled-files`) by more than one line: 25 MB with D3 ★.
4. The first line of each run names the version, the OS, Java and the file.

### 7.2 A failed start

| What `start!` throws | Logged | Shown, then exit 1 |
|---|---|---|
| `(ex-info "The output runtime couldn't open: Address already in use" {})` | ERROR "Laser Show couldn't start" + the trace | "The output runtime couldn't open: Address already in use\n\nThe log is in /Users/ana/LaserShowProjects/logs (laser-show.log)." |
| `(NullPointerException.)` (no message) | same | "NullPointerException\n\nThe log is in …" (`u/error-text`, `util.clj:233-237`) |
| the toolkit can't start (no display) | same, plus "Couldn't show the start-up error" | stderr: the same text |

Invariants: `stop!` runs before the dialog (the rig lock and devices are let go even if the dialog hangs); the exit code is 1 whatever the dialog does; a `start!` that returns never reaches the dialog.

### 7.3 Save and Open reasons

| Case | Notice (`[:ui :notice :text]`) |
|---|---|
| folder not writable (`AccessDeniedException`, raised on the staging file `friday.zip.<uuid>.tmp`) | "Could not save friday.zip: no permission to write friday.zip" (`write-project!` passes the target's name, not the staging file's) |
| disk full (`IOException "No space left on device"` from the zip) | "Could not save friday.zip: No space left on device" |
| an unread ILDA clip | "Could not save friday.zip: its clips play beam.ild, not read in this session; import it again, or delete those clips" (today's `save-problem`) |
| the read-back differs (02 F1's NaN, until its own fix names the field) | "Could not save friday.zip: what was written didn't read back the same, so the old file was kept" |
| this build can't reopen it (`prepare-open` throws "… is not a map") | "Could not save friday.zip: this build couldn't open it again: content.edn :chains is not a map" |
| Open a missing file | "Could not open friday.zip: it isn't there" |
| Open a text file renamed `.zip` (`ZipException`) | "Could not open friday.zip: it isn't a show file (not a zip)" |
| Open a zip without `content.edn` | "Could not open friday.zip: content.edn is missing" |
| Open a zip whose member's CRC is wrong | "Could not open friday.zip: content.edn: its CRC-32 isn't the one its zip records" |
| the last show can't reopen at start (missing) | "Couldn't reopen friday.zip: it isn't there. Started on the default show." (today's words) |
| the last show can't reopen at start (bad zip) | "Couldn't reopen broken.zip: it isn't a show file (not a zip). Started on the default show." |

Invariants: every failed Save or Open names a reason; a failed save leaves the old file as it was (unchanged from today: `persistent-test` pins it); each reason is logged once, where it arises.

### 7.4 Help, as users and dev mode see it

| Dev mode | `(ui/menu-texts "#help-menu")` |
|---|---|
| off (users, the UI tests) | `["Documentation" "Open Log Folder" "About"]` |
| on (`:dev`) | `["Documentation" "Open Log Folder" "About" "IDN Stream Logging" "Zone Routing Debug" "Reload Styles" "Reload App Code" "Save State Debug..."]` |

## 8. Tests (named test vars + fixtures)

Fixtures: unit tests with `clojure.tools.logging.test/with-log`, temp folders from `laser-show.test-support.files/with-temp-dir`, `isolation/with-system-properties`; UI tests with `laser-show.ui-test.fixtures` (dev mode off, isolated folders) and `events/set-folder-opener!`. No hardware, network or real exit.

**P1**
- NEW `laser-show.common.build-info-test/version-is-dev-off-the-jar-test` (the test classpath has no manifest version).
- Changed UI `laser-show.ui-test.dialogs-test/help-about-opens-the-about-dialog-test` (`dialogs_test.clj:309-319`): `#about-version` reads "Version dev".
- `dev/jar_smoke.clj` `check-version!`, run by CI's jar job; `laser-show.jar-smoke-test/loading-the-jar-smoke-only-defines-test` stays green.

**P2**
- NEW `laser-show.common.log-file-test/attach-writes-info-and-not-debug-test` (temp dir; an INFO and a DEBUG line through `clojure.tools.logging`; the file holds the first only; the appender detached in `finally`), `attach-twice-adds-one-appender-test`, `standard-rolls-at-5-mb-keeping-4-test` (reads the attached appender's policies, not a 25 MB write), `timbre-records-reach-tools-logging-test` (the appender's `:fn` on `{:level :warn :?ns-str "beat-carabiner.core" :vargs ["Lost Carabiner"]}` logs WARN under that name), `uncaught-exceptions-are-logged-test` (a thread that throws; joined; logged ERROR with it; the old handler put back).
- NEW `laser-show.logging-test/shipped-logback-is-info-test` (`resources/logback.xml` read into a fresh `LoggerContext` with `JoranConfigurator`: `laser-show` INFO; with `laser-show.log-level=DEBUG`, DEBUG).
- NEW `laser-show.app-logs-test/a-failed-start-is-logged-stopped-shown-and-exits-1-test` (redefs `app/start!` to throw, `#'app/show-start-failure!` and `#'app/exit-jvm!` to record, `app/stop!` to count, the log-file fns to no-ops; calls `-main`), `start-failure-text-test` (§7.2's rows), `start-line-names-the-version-os-and-java-test`.
- NEW `laser-show.events.grid-handlers-test/a-press-logs-nothing-at-info-test`.
- Unchanged and green: `logging_test/one-slf4j-provider-test`, `tests-log-to-a-file-test`; `app_lifecycle_test/test-mode-from-start-test-until-start-or-stop-test` (`start!`'s first step is still `timbre/merge-config!`); `app-logs-test/a-failed-stop-logs-what-it-caught-test`; `test-support.isolation-test`.
- `dev/jar_smoke.clj` NEW `check-log-file!`: `attach!` into the smoke's temp dir, one INFO line, the file holds it, so the jar's logback has the rolling classes.

**P3**
- NEW `laser-show.events.menu-system-handlers-test/open-log-folder-opens-the-log-dir-test` (with `laser-show.log-dir` set: the effect's `:path` is it), `open-log-folder-failed-names-the-path-test`.
- Changed `menu-system-handlers-test/documentation-handler-test` (`:417-420`): the URL is the README tour, never `/tree/master/docs`.
- NEW `laser-show.views.title-bar-help-test/help-items-follow-dev-mode-test` (`#'title-bar/help-menu-items` on `fx/create-context` of the default state, dev mode on and off: §7.4's texts).
- NEW UI `laser-show.ui-test.menu-bar-test/help-menu-is-the-users-test` (§7.4's first row), `open-log-folder-opens-it-test` (`set-folder-opener!` records the folder: the isolated log dir).
- Changed: `status_bar_test.clj:54` and `core_test.clj:629` ("Something went wrong with Trigger cell. Help › Open Log Folder has the details"); `laser-show.docs-test` stays green with the README section.
- Unchanged and green: `menu_bar_test/unimplemented-menu-items-are-gone-test` (`:139-144`), `events.save-state-debug-test` (handler and effect, not the menu).

**P4**
- Pins first, on the old code: `laser-show.state.persistent-test` and `rig_store_test` as they are, green.
- NEW `laser-show.common.util-test/file-error-text-test` (`AccessDeniedException`, `NoSuchFileException`, a `FileSystemException` with a reason, a bare `IOException`, the fallback name).
- NEW `laser-show.state.persistent-test/write-project-says-why-test` (a read-only temp folder; a redefined zip writer that throws "No space left on device"; a read-back that differs: each `{:saved? false :reason …}`, and the old file unchanged), `open-project-says-why-test` (missing, not a zip, no `content.edn`, bad CRC: §7.3's rows).
- Changed: `persistent_test`'s `write-project!` and `open-project` assertions (the 42 references; `:773`, `:828-841` for `save-to-zip!`'s new contract), `menu_file_handlers_test` (`:127`, `:235`, `:242`, `:275`, `:350`, `:583`, `:599`, `:757`: the reasons), `open_recent_handlers_test.clj:96`, `app_startup_test.clj:77`, `:91`, `app_logs_test.clj:23-35` (`open-project`'s shape), `core_test`'s three `write-project!`/`open-project` redefs, `show_clock_test`, `projector_handlers_test`, `controller_setup_test` where they stub those fns.
- NEW `laser-show.events.menu-file-handlers-test/open-failure-says-why-test`, `save-failure-says-why-test` (the same names honest-status P2 lists, so P2 changes them rather than adding twins).
- UI changed: `status_bar_test.clj:39`, `:71-82` ("Could not open no-such-show.zip: it isn't there").

## 9. Out of scope / alternatives considered

- **Out of scope:** the problems list that keeps failures (honest-status P2); the NaN that makes a show unsavable (02 F1; its fix may replace §7.3's read-back sentence with the field's name); show crash recovery (02 F3); Save off the event thread (02 F7); the version scheme and what `VERSION` holds (06 F4, an owner question in the release plan: `build-info` reads whatever the build writes); the licence line in About (license-exception); an in-app log viewer (`2026-11-24-plugins/00-overview.md:95`); an update check or crash reporter (06 F12).
- **A file appender in `logback.xml`** with `${laser-show.log-dir}`: logback reads its XML before `-main` can set a property, and the tests and REPL would write a user log. Rejected for `attach!` from `-main`.
- **An `AsyncAppender`** so a slow disk never blocks the event thread: it can drop lines under load and loses its queue on `System/exit` without a shutdown hook ordered after every other hook that logs. Rejected for the alpha; the file write's cost per line is *unverified* (P2's as-built note times 10,000 INFO lines to the file on the dev Mac and names its load). The per-frame threads log only on errors.
- **The version from a `VERSION` resource** (moving `VERSION` under `resources/`): it would show in dev too, but `release.yml:179` and `build.clj:6` read the root file; the manifest is already written. Rejected; dev says "dev".
- **Hiding the debug items behind a Troubleshooting submenu**: D2's B.
- **`read-project-or-reason` / `write-project-or-reason!` wrappers** (honest-status P2's names): two pass-throughs kept for callers that can change. Replace or refactor (rule 12): **refactor in place**. `write-project!` and `open-project` keep their names and change their return values; their src callers are `events/core.clj:197`, `:208` and `app.clj:151`, and the tests that call them change in the same commit (AGENTS.md § No Users Yet: no shim).

## 10. Lanes and merge order (optional)

One agent can build P1 → P2 → P3 → P4 in a day; each is S. If split:

| Lane | Branch | Owns (files, interfaces) | Focused tests | Merges after |
|---|---|---|---|---|
| version | `diagnostics/p1` | `common/build_info.clj`, `subs.clj` (`app-version`), `views/dialogs/about.clj`, `dev/jar_smoke.clj` (`check-version!`) | `build-info-test`, `dialogs-test/help-about-…` | — |
| log | `diagnostics/p2` | `common/log_file.clj`, `app.clj`, `resources/logback.xml`, `deps.edn` `:dev`, `grid.clj:23,44`, `isolation.clj`, `persistent.clj` stopgap `default-log-dir` (if machine-settings P1 hasn't landed), `dev/jar_smoke.clj` (`check-log-file!`) | `log-file-test`, `logging-test`, `app-logs-test`, `grid-handlers-test/a-press-…` | P1 (both touch `jar_smoke.clj`) |
| reasons | `diagnostics/p4` | `common/util.clj`, `rig_store.clj`, `serialization.clj`, `persistent.clj` (`write-project!`, `open-project`), `events/core.clj` (the two effects), `menu.clj` file handlers, `app.clj` `startup-show` | `util-test`, `persistent-test`, `menu-file-handlers-test`, `app-startup-test` | P2 (`app.clj`, `persistent.clj`) |
| help | `diagnostics/p3` | `title_bar.clj`, `menu.clj` help handlers, `events/core.clj` `failure-text`, `README.md` | `menu-system-handlers-test`, `title-bar-help-test`, `menu-bar-test` | P2 |

The integrator runs the gate once on the merged tree (`integrate` skill), including the headless UI suite (P1, P3 change views) and CI's jar job (P1, P2 change `jar_smoke`).
