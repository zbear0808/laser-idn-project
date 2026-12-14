# Release build P4–P5: as built

Branch `release-build/p4-p5`, from master `a59fc769`, in `../laser-idn-worktrees/release-build-p4p5`. Pushed to origin (the brief's exception); not merged, nothing tagged or released.

## Commits

| Commit | Phase | What |
|---|---|---|
| `85466a30` | P4 | NEW `scripts/launcher-smoke`; `release.yml`'s legs install the installer, check it, start the installed launcher, uninstall it |
| `2e006010` | P4 | NEW `packaging/linux/postinst` and `prerm`, `--resource-dir packaging/linux`: the deb installs and uninstalls with no desktop menu. This commit also carries P5's deletion of `linux-install.sh` and the upload job's release-notes wiring (staged with it by mistake) |
| `25d5f563` | P5 | NEW `INSTALL.md`; README § Installation points to it; the docs test reads it and checks its Laser safety and Known issues |
| `16992040` | P5 | NEW `scripts/release-notes TAG`: INSTALL.md's Laser safety and Known issues, appended to the release's description by the upload job |
| `e15bea1d` | P5 | manual-checks H23 · Installing the alpha |
| `944f5ae6`, `a4b41dc8`, `44a36546` | P4 | fixes to the deb check from runs 49269011307 and 49270000942 (both menu folders; the entry lands in `/usr/local/share/applications`; `find` on a missing folder) |

## What the launcher smoke does

`scripts/launcher-smoke APP_DIR LAUNCHER` sets `JAVA_TOOL_OPTIONS` to `-Dlaser-show.app-dir=APP_DIR` plus the headless JavaFX flags, starts the launcher, waits up to 120 s for `Laser Show application started` in `APP_DIR/logs/laser-show.log`, checks the start line names `VERSION` (`LAUNCHER_SMOKE_VERSION`), stops it and prints the log. Per OS in `release.yml`:
- Windows: `msiexec /i … /qn`; `LaserShow.exe`, the Start-menu `Laser Show\LaserShow.lnk` and the Public desktop `LaserShow.lnk` exist; smoke; `msiexec /x`, and all three are gone.
- macOS (both legs): the DMG's `.app` copied out; `NSLocalNetworkUsageDescription` and `NSMicrophoneUsageDescription` non-empty, `NSAppSleepDisabled` true, `codesign --verify --deep --strict`; smoke; the copy removed and the DMG detached.
- Linux: install and remove on the bare runner (no desktop menu), then with `/etc/xdg/menus` and `/usr/share/desktop-directories` made: `/opt/lasershow/bin/LaserShow` and a `lasershow*.desktop` exist; smoke; `apt-get remove`, and the entry and `/opt/lasershow` are gone.
- On failure the leg uploads `launcher-smoke-<os>` (the MSI logs, the app folder with the log).

## Runs

- Release [49267669836](https://github.com/zbear0808/laser-idn-project/actions/runs/49267669836) at `85466a30`: Windows, macOS arm64 and Intel green (installed, checked, started, uninstalled; `JAVA_TOOL_OPTIONS` reaches a jpackage launcher's JVM on every OS, settling §4's *unverified*). Linux red: the deb's postinst failed, `xdg-desktop-menu: No writable system menu directory found`, exit 3: a deb that won't install on a server or WSL. Fixed in `2e006010`.
- Release [49269011307](https://github.com/zbear0808/laser-idn-project/actions/runs/49269011307) and [49270000942](https://github.com/zbear0808/laser-idn-project/actions/runs/49270000942): the no-menu install and remove pass; the desktop leg's check was wrong twice (fixed as above).
- Release [49271471546](https://github.com/zbear0808/laser-idn-project/actions/runs/49271471546) at `44a36546`: all four legs green, upload skipped. The started line came 0.05–0.22 s after the version line on each OS.
- Build and Test [49270042320](https://github.com/zbear0808/laser-idn-project/actions/runs/49270042320) at `944f5ae6`: all 14 jobs green (lint with build-test, unit tests with the docs test, the Linux jar smoke, every UI shard). The two later commits touch only `release.yml`.

## Tests run locally (mac-arm, JDK 25.0.5)

- `scripts/launcher-smoke` against fake launchers: one that logs the lines (exit 0), one with another version (1), one that dies (1, its stderr printed), one that hangs (1 after `LAUNCHER_SMOKE_TIMEOUT=3`), an existing app folder (2), no launcher (1). shellcheck and actionlint clean.
- `clojure -T:build build-test/run`: red at `2e006010`'s new assertions (no `--resource-dir` for `:linux`, no `packaging/linux` scripts: 2 failures), then 5 tests, 28 assertions, green.
- `laser-show.docs-test`: red with INSTALL.md moved away (README.md:38 `INSTALL.md doesn't exist`, and the new test's `FileNotFoundException`), then 7 tests, 12 assertions, green. `laser-show.comments-test` green.
- `scripts/release-notes v0.1.0-alpha.1` prints both sections and the tag's link; no argument prints the usage, exit 2.
- kondo on `src test scripts` and on `build.clj build_test.clj`: 0 errors, 0 warnings. No type-hinted dir touched, so no reflection check.

## Deviations

- The release notes are generated (`scripts/release-notes`, appended with `append_body`), not copied by hand: whatever the release's own description says comes first, so a release created with an empty description starts with Laser safety.
- `packaging/linux/` is new (the plan named only `packaging/macos/`): jpackage's deb scripts fail the install, and the uninstall, where xdg-utils finds no menu folder.
- INSTALL.md copies README's Where your files are table rather than linking to it; the docs test doesn't check the two agree.
- The smoke doesn't use `xvfb-run` on Linux: the headless glass platform needs no display, as the jar smoke already shows.

## Left

- **Gamepads never start** (found by the smoke, every OS): `Gamepad input unavailable: org/libsdl/SDL`. `com.github.WilliamAHartman/Jamepad 1.4.0` (`deps.edn:31`, from jitpack) is 14 classes with no SDL classes or natives. Not this lane's file; INSTALL.md lists it as a known issue, and README's intro still says gamepads work.
- Known issues are written as of `a59fc769` plus wave 2's lanes landing: no line for crash recovery (show-recovery) or sleep and wake (guard). The integrator checks the list at the last land, and drops the OSC, add-on and gamepad lines if those get fixed.
- Help → Documentation still opens README's tour (`menu.clj:401`); it could open INSTALL.md.
- `linux-install.sh`'s deletion rides in `2e006010`, not a commit of its own.
- H23 needs real desktops.
