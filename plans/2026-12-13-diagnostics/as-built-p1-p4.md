# Diagnostics P1–P4: as built

**Branch:** `diagnostics/p1-p4` (worktree `../laser-idn-worktrees/diagnostics-p1p4`), base master `be9706c8`. Not merged; the integrator merges it into `alpha/integration`.
**Answers used:** all ★: D1 A (the reasons built here), D2 A (Save State Debug… dev-only), D3 A (5 MB × (1 + 4)), D4 A (the README tour).

## Commits

| Commit | Phase | What |
|---|---|---|
| `4a380376` | P1 | NEW `common/build_info.clj` `version` (the manifest's `Implementation-Version`, else `"dev"`); `subs/app-version`; About's `#about-version`; `jar_smoke` `check-version!` |
| `1495c20e` | P2 | the two grid-press lines at DEBUG |
| `b5bc949a` | P2 | `logback.xml` levels `${laser-show.log-level:-INFO}`; `:dev` sets DEBUG |
| `d05b64b9` | P2 | NEW `common/log_file.clj` (`attach!`, `standard`, `timbre-appender`, `route-timbre!`, `log-uncaught!`); `-main` logs the run's first line, and on a failed start logs it, stops, shows an `Alert` and exits 1; `exit-jvm!`; `start!`'s timbre levels `* :info`; the stopgap `persistent/default-log-dir` and its isolation row; `jar_smoke` `check-log-file!` |
| `76321abf` | P3 | Help: Documentation, Open Log Folder, About; the three debug items in the dev-mode group; `:help/open-log-folder(-failed)`; the README-tour URL; "Help › Open Log Folder has the details"; README "Reporting a Problem" |
| `5ea71faf` | P4 | `u/file-error-text`, moved from `rig-store`'s private `reason` |
| `0ede7e98` | P4 | `write-project!` → `{:saved? …}`, `open-project` → `{:files}`/`{:reason}`, `save-to-zip!` throws; the effects, `save-to`, `handle-file-project-loaded` and `startup-show` carry the reason into the notices |
| `1951bbf2` | — | deslop: docstrings down to 3 lines, the start-failure FX hand-off in one helper, test helpers prefixed |

## Tests run (focused, mac-arm, the machine shared with other lanes)

Red first, each recorded in its commit body: `build-info-test` and `dialogs-test/help-about-opens-the-about-dialog-test` (no `#about-version`); `grid-handlers-test/a-press-logs-nothing-at-info-test`; `logging-test/shipped-logback-is-info-test`; `log-file-test` and the new `app-logs-test` vars (they wouldn't load); `title-bar-help-test`, `menu-system-handlers-test`'s three, `core-test`'s notice text, `menu-bar-test/help-menu-is-the-users-test` and `open-log-folder-opens-it-test`; `util-test/file-error-text-test`; `persistent-test/write-project-says-why-test`, `open-project-says-why-test`; `menu-file-handlers-test/open-failure-says-why-test`, `save-failure-says-why-test`.

Green at `1951bbf2` or just before it: the unit namespaces `build-info`, `log-file`, `logging`, `app-logs`, `app-startup`, `grid-handlers`, `persistent`, `serialization`, `rig-store`, `util`, `isolation`, `menu-file-handlers`, `menu-system-handlers`, `open-recent-handlers`, `core`, `modulator-handlers`, `controller-setup`, `projector-handlers`, `show-clock`, `open-sweep`, `docs`, `comments`, `jar-smoke`, `title-bar-help`; and the UI namespaces `menu-bar-test`, `status-bar-test`, `main-window-test`, `rig-report-test`, `app-lifecycle-test`, plus `dialogs-test/help-about-…`. Kondo is clean on `src test scripts` and on `dev`. The reflection check passed (no baseline change).

**On the built jar** (`clj -T:build uber :platform :mac-arm`): `dev/jar_smoke.clj` passes, printing "Its version is 1.0.0 and it logged to …/logs/laser-show.log". A probe ran the jar's `-main` with `start!` redefined to throw, `-Dlaser-show.log-dir=/tmp/…`, under headless glass. `laser-show.log` began with "Laser Show 1.0.0 · Mac OS X 27.2.1 aarch64 · Java 25.0.5.0.3 (Homebrew) · log /tmp/…/laser-show.log", followed by the ERROR with its trace. A thread dump showed the FX thread in `Alert.showAndWait` and `main` waiting on it. No one could close the dialog headless, so the exit after it wasn't seen.

Not run (the integrator's gate): the whole unit, UI and dev-mode suites, CI's jar job.

## Deviations, and why

- **`u/file-error-text`'s second argument is the file's name the text uses**, not a fallback for when the exception names none. Without that, `write-project!` couldn't name `friday.zip` instead of its staging file (§7.3). `rig-store` now passes `rig.edn`, so a failed rig write names `rig.edn`, not `rig.edn.tmp`. It also words a `FileAlreadyExistsException` as "A.zip is in the way". Save As into a path inside a file used to say "Could not save inside.zip", and would otherwise have said the bare path.
- **The start-failure dialog goes through `events.effects.async/submit! :on :fx`** once the toolkit is up, and `Platform/startup` before that. The plan said kondo allows `Platform/runLater` in `app`, but it doesn't (`.clj-kondo/config.edn`). `-main` also sets `Platform/setImplicitExit false` before `stop!`, so unmounting the window doesn't end the toolkit the dialog needs.
- **`stop!` inside `-main`'s failure path is wrapped** (`stop-after-failed-start!`), so the exit-1 invariant holds even if `stop!` throws.
- **`timbre-appender` is a public def**, so `log-file-test` checks its `:fn` directly. A test record carries `:msg_` as real timbre records do.
- **Dropped test case:** `persistent-test`'s "the write said it failed" (a `save-to-zip!` that returned false). `save-to-zip!` now throws or returns nil, so that contract is gone.
- **The 10,000-line file-write timing (§9)** is *unverified*: timing is the lone agent's job, and this machine had other busy JVMs.

## What's left

- machine-settings P1 replaces `persistent/default-log-dir` and the `laser-show.log-dir` isolation row with `app-dirs/logs-dir`. Its callers are `app/-main` and `menu/handle-help-open-log-folder`.
- honest-status P2's plan text (`§4` persistent bullet) should cite `write-project!`'s and `open-project`'s new shapes instead of its `…-or-reason` wrappers, when its owner next edits it.
- A manual check needs a display: the start-failure `Alert` on each OS (its text, the expandable trace, and exit 1 after closing it). Help › Open Log Folder also needs one: it should open the real folder in Finder, Explorer and xdg-open. The safety lane owns `plans/2026-11-25-manual-checks.md`, so this goes in as a request.
