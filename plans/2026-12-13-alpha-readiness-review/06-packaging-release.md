# 06 · Packaging and release engineering: alpha-readiness review

**Reviewer:** packaging/release perspective · **Base:** `ae55a75c` (worktree `alpha-readiness`, branch `alpha-readiness/review`) · **Date:** 2026-12-13
Paths are relative to the repo root. *Read* = from reading code/config/API; *Ran* = a command I ran (listed per finding).

## 1. Summary

The app can't be downloaded today. The repo has zero GitHub releases, and the Release Build workflow has **never run** (`gh api …/actions/workflows/218131527/runs` → `total_count 0`), even though README §Installation sends users to the releases page. CI does build the Linux uberjar and start it headless (`build-and-test.yml:333-353`), so the jar is real. But nothing has ever built or run jpackage, and the jpackage setup has defects a first run would hit: no Start-menu or desktop entry on Windows or Linux, probably no WiX on the Windows runner, and no Local Network text or signing on macOS. A packaged build also writes its logs only to a console it doesn't have, so an alpha tester has no log to send. Licensing has to be settled before outsiders contribute: it is GPL-3 in `LICENSE` and About but "agplv3" in the README, and the app links EPL-1.0 code (Clojure, beat-link) with no GPL §7 exception. **One line:** what limits the alpha from this side is a release that has been built, installed and launched once on each OS, plus a log file and a consistent licence. The code isn't the limit.

## 2. Findings

### F1. The release pipeline has never run, and no artifact exists. **Alpha-blocker** · *Ran*
- `.github/workflows/release.yml` (whole file). `gh api repos/zbear0808/laser-idn-project/actions/workflows/218131527/runs` returns `total_count 0`, and `gh api …/releases` returns `0`. README:28-42 promises `.msi`/`.dmg`/`.deb`/jars "from the releases page" and says the macOS/Linux builds are "only partly tested".
- This is improvement-review 06 #1 and L1 (overview row 2.11 / 12): **still open**. Its half "0.2 start the shipped jar in CI" is **fixed** (`build-and-test.yml:352`, `dev/jar_smoke.clj`), but only for Linux, and only with `-cp … clojure.main`, never `java -jar` or the jpackage launcher.
- **Why it matters:** a stranger can't install anything. Every other packaging defect below is a guess until the workflow runs.
- **Fix (M):** run `gh workflow run release.yml` on a branch. Fix what fails. Then add a job that runs the installed launcher headless on each OS (the jpackage `--type app-image` launcher with `JDK_JAVA_OPTIONS` glass flags), as 06 L1 steps 1-4 say.

### F2. The Windows MSI and Linux DEB create no menu entry or shortcut. **Alpha-blocker** · *Read*
- `release.yml:190-206`: the jpackage args have no `--win-menu`, `--win-shortcut`, `--win-dir-chooser`, `--win-upgrade-uuid` or `--win-per-user-install`, and no `--linux-shortcut`, `--linux-menu-group` or `--linux-package-name`.
- **Why it matters:** jpackage's default MSI installs silently into `C:\Program Files\LaserShow` with no Start-menu item, so the user can't find what they just installed. On Linux it installs `/opt/lasershow/bin/LaserShow`, with no `.desktop` file.
- **Fix (S):** add `--win-menu --win-shortcut --win-menu-group "Laser Show" --win-upgrade-uuid <fixed uuid>` and `--linux-shortcut --linux-app-category AudioVideo`.

### F3. The Windows MSI build probably has no WiX on `windows-latest`. **Alpha-blocker (until a run disproves it)** · *Read*
- `release.yml:113-118` uses `windows-latest` (Windows Server 2025). Its runner-image readme lists no WiX Toolset (web check), and other projects add an install step for it. jpackage MSI needs WiX 3, or WiX 4/5 since JDK-8319457.
- **Fix (S):** a step such as `dotnet tool install --global wix --version 5.*` (plus `wix extension add -g WixToolset.UI.wixext WixToolset.Util.wixext`), or `choco install wixtoolset`. Alternatively build `--type exe`, which also needs WiX.

### F4. Versioning: `VERSION` is `1.0.0`, and jpackage 25 rejects `0.x` on macOS. **Alpha-blocker (lock-in)** · *Read* (JDK bug checked on the web)
- `VERSION:1` = `1.0.0`, which `release.yml:177` passes as `--app-version`. Calling the first public alpha "1.0.0" sets expectations you can't take back. JDK 25's jpackage on macOS throws on a version starting with 0 (JDK-8380634, fixed only in JDK 27), and MSI needs a purely numeric `major.minor.build`, so `0.1.0-alpha` fails on both.
- The version also appears nowhere a user can see it. The About dialog (`src/laser_show/views/dialogs/about.clj:24-36`) shows no version, so bug reports can't name a build.
- **Fix (S):** pick a scheme now, e.g. tag `v0.1.0-alpha.1` with display version `0.1.0-alpha.1`. Pass a numeric package version that is `1.<n>.0` on macOS under JDK 25 (or move release.yml to JDK 27 when it is GA), or `0.1.<build>` on Windows. Read `Implementation-Version` (already in the manifest, `build.clj:73`) into About and into the first log line.

### F5. A packaged build writes no log file, and its debug logging is on. **Alpha-blocker** (no diagnosability) · *Read*
- `resources/logback.xml:4-15` has a single `ConsoleAppender`. A jpackage GUI launcher on Windows has no console, and a macOS `.app` sends stdout nowhere. `start!` raises timbre to `["*" :debug]` (`src/laser_show/app.clj:180-182`), and logback puts `laser_show` at DEBUG.
- There is no default uncaught-exception handler (`grep setDefaultUncaughtExceptionHandler src` → none). A thread that dies leaves no trace.
- Help → Save State Debug writes `~/LaserShowProjects/debug-output/` (`events/handlers/menu.clj:436-440`), but no log goes with it.
- This is improvement review 06 #2: the slf4j half is **fixed** (`deps.edn` excludes slf4j-timbre, and `jar_smoke` checks logback). 02 Q5 / row 3.2, which puts logback at INFO, is **still open**.
- **Fix (S):** add a `RollingFileAppender` to `<data dir>/logs/laser-show.log` (5 × 5 MB) at INFO, with DEBUG behind a Help toggle. Set a default uncaught-exception handler that logs ERROR. Add "Help → Open log folder". Drop the timbre `*` debug.

### F6. Licence: the docs disagree, the app links EPL code into GPL with no exception, and there are no third-party notices. **Alpha-blocker (lock-in)** · *Ran* (`clj -A:mac-arm -Stree`, the poms in `~/.m2`)
- `LICENSE` is GPL-3.0, and GitHub reports `GPL-3.0`. About says "GNU General Public License v3" (`about.clj:35`). README:350-352 says **"agplv3"**.
- Deps found: Clojure 1.12 (EPL-1.0), beat-link, crate-digger and electro (EPL-1.0), lib-carabiner (EPL-2.0), timbre (EPL-1.0), edn-java (EPL-1.0), logback (EPL-1.0/LGPL-2.1), JavaFX (GPLv2+CPE), Jamepad (zlib, bundles SDL), clj-font-awesome (MIT + **SIL OFL 1.1** font), cljfx (MIT), sqlite-jdbc (Apache-2.0, native), jmdns (Apache-2.0), and remotetea-oncrpc (the pom names no licence; its project says LGPL, *unverified*).
- The FSF treats EPL-1.0 and GPL as incompatible. A GPL-3 Clojure app needs a GPL §7 "additional permission" to link EPL libraries. That is easy to add now, while one person holds the copyright, and needs every contributor's consent once outsiders send patches (CONTRIBUTING.md invites forks). No NOTICE or THIRD-PARTY file exists (`git ls-files | grep -i notice` → none). EPL requires saying where the source is, and OFL, zlib and MIT require their texts to ship with the binaries.
- **Fix (S):** pick GPL-3 or AGPL-3 and make LICENSE, README and About say the same. Add the Clojure-style linking exception to LICENSE. Generate `THIRD-PARTY-NOTICES.txt` from the basis (license-maven-plugin equivalent, or a short script over the poms), put it in the jar (`resources/`) and in jpackage `--license-file`, and link it from About.

### F7. macOS: unsigned and unnotarized, and no Local Network usage text. **Alpha-should** · *Read*
- `release.yml:209-211` sets only `--mac-package-identifier`: no `--mac-sign`, no notarization, no `--resource-dir` Info.plist. On macOS 15+, an unnotarized DMG shows "Apple could not verify…", and the only way past it is System Settings → Privacy & Security → Open Anyway (Sequoia removed the right-click bypass). Local Network privacy will prompt on the first IDN scan or Pro DJ Link bind. There is no `NSLocalNetworkUsageDescription`, and an ad-hoc-signed app may be asked again after each update.
- Already tracked as 06 L1 step 4 and manual-checks H9 step 4 (`plans/2026-11-25-manual-checks.md:98`): **still open**.
- **Fix:** S for an alpha (an Info.plist with `NSLocalNetworkUsageDescription` and `NSAppSleepDisabled` via `--resource-dir`, plus README steps for Open Anyway). M for real signing and notarization (Apple Developer ID, `--mac-sign`, `notarytool` in CI): do that by beta.

### F8. Windows SmartScreen and the firewall prompt are undocumented. **Alpha-should** · *Read*
- The MSI is unsigned (no signtool step), so SmartScreen shows "Windows protected your PC". The OSC server (port 9000) and Pro DJ Link's UDP binds will raise a Defender Firewall prompt. If the user clicks Cancel or picks only "Private", devices on a "Public" network stay unseen, and nothing tells them why. README and QUICKSTART mention neither.
- **Fix (S):** an "Installing the alpha" section with screenshots-in-words for SmartScreen "More info → Run anyway" and for allowing LaserShow on private networks. Code signing is Later (an M job, needs a cert).

### F9. JavaFX is an early-access build, the API is preview, and unused heavy modules ship. **Alpha-should** · *Ran* (`-Stree`, grep)
- `deps.edn` pins `org.openjfx/*$<os> "28-ea+11"` for all four platforms and adds `-Djavafx.enablePreview=true` because the title bar uses the preview `HeaderBar` / `:style :extended` (`views/components/title_bar.clj:12`, `views/root.clj:199`). EA builds aren't supported for production, and a preview API can change or disappear in the GA release, breaking the window chrome.
- `javafx-web`, `javafx-media` and `javafx-swing` are bundled but unused (`grep javafx.scene.web|javafx.scene.media|SwingFXUtils src` → none). WebKit and GStreamer add tens of MB per installer and bring LGPL components into the notices.
- **Fix:** S to drop web, media and swing. M to move to the GA JavaFX that has HeaderBar (or keep a fallback non-extended stage), and to list "built on JavaFX 28 EA" as a known issue.

### F10. Data lives in a visible `~/LaserShowProjects` on every OS, mixing machine settings with user files. **Alpha-should (lock-in)** · *Read*
- `src/laser_show/state/persistent.clj:24-26` (`user.home/LaserShowProjects`). `rig.edn` (`:28-36`), `recent.edn` (`state/recent_file.clj:24-31`), add-ons (`output/addons.clj:38-40`) and debug-output all go there. These are machine config, not projects.
- **Why it matters:** once strangers have files there, moving them needs exactly the migration AGENTS.md forbids. Platform conventions (`%APPDATA%\LaserShow`, `~/Library/Application Support/LaserShow`, `$XDG_CONFIG_HOME/lasershow`) keep config out of Documents, and a log folder needs a home anyway (F5).
- **Fix (S-M):** before the alpha, decide one config dir per OS (rig, recent, add-ons, logs) and keep the projects default under Documents. One function in `persistent.clj` serves every caller.

### F11. Manifest and JVM flags differ between the jar, the installer and dev. **Later** · *Read*
- `build.clj:72-74`: the manifest has no `Enable-Native-Access: ALL-UNNAMED`, so `java -jar` (README:37) warns about restricted methods and runs G1, not ZGC (06 #16, **still open**). `release.yml:198-204` hard-codes `-Xmx2048m`. `jar_smoke` runs neither the manifest's `Main-Class` nor the jpackage options.
- **Fix (S):** add the manifest attribute. Keep one list of release JVM flags, read by both build.clj and release.yml. Smoke-test with `java -jar`.

### F12. No update check and no crash reporter. **Later** · *Read*
- No update mechanism exists (expected), so alpha testers will run stale builds and report fixed bugs.
- **Fix (S):** at startup, compare against the GitHub latest-release API and show a banner; the user can opt out. No auto-install for the alpha.

### F13. User-facing install docs are developer docs. **Alpha-should** · *Read*
- QUICKSTART.md:3-13 starts with "Install JDK 25 and the Clojure CLI". `linux-install.sh` at the repo root is the Clojure CLI's installer, not the app's, which will confuse a stranger (06 #15 kept it). README has no system requirements (RAM, GPU, network: wired LAN for IDN), no uninstall steps, no "where are my files" section, and no known-issues list.
- **Fix (S):** a user-only `INSTALL.md` (per-OS steps, Gatekeeper/SmartScreen/firewall, data and log locations, uninstall). Move `linux-install.sh` under `scripts/ci/` or delete it.

## 3. Alpha cut line

**Must be done before the alpha:** F1 (the workflow runs green and each installer is launched once on its OS, the manual part going into `plans/2026-11-25-manual-checks.md`), F2, F3, F4 (version scheme plus a visible version), F5 (a log file, INFO level, uncaught handler), F6 (one licence, the EPL exception, third-party notices). Also decide F10's directories, since moving them later costs a migration.

**Can ship as known issues:** F7 and F8, provided the install doc gives the Gatekeeper, SmartScreen and firewall steps; F9 (the EA JavaFX note), though dropping web/media/swing is cheap; F13 (README notes). F11 and F12 go on the beta list.

Counts: Alpha-blocker 6 (F1-F6), Alpha-should 5 (F7-F10, F13), Later 2 (F11, F12).
