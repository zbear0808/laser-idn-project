# A downloadable alpha build per OS

**Status:** In progress: P1–P3 on master (`212c6d5b`, `427a1cc3`, `4e4bf458`, `a6324b42`; [as built](as-built-p1-p3.md)); P4, P5 built on `release-build/p4-p5` (`85466a30` … `44a36546`; [as built](as-built-p4-p5.md)), to merge (owner: all ★, 2026-12-13)   **Last verified against:** 2779e7f0
**Depends on:** diagnostics/P1 (the About version line, which reads `Implementation-Version`), diagnostics/P2 (the log file the launcher smoke reads), machine-settings/P1 (`laser-show.app-dir` and the per-OS folders INSTALL.md names); the licence files on master since `853b99f6` (LICENSE, `LICENSE-EXCEPTIONS.md`, `licenses/`, `THIRD-PARTY-NOTICES.md`; P3); alpha-safety-gaps/P2 (the laser-safety text, P5)   **Supersedes:** none (carries `plans/2026-12-03-improvement-review/06-testing-build-tooling.md` L1 and #16's manifest half)   **Related findings:** alpha-readiness 06 F1–F4, F7–F9, F11, F13; 01 F12

**Tier 1 by its paths:** it touches `build.clj`, `.github/workflows/release.yml`, `dev/jar_smoke.clj`, docs and one docs test. No saved file, wire format, outside API, engine lifecycle or safety path, so no contract file. It's on the template because it has five phases.

## Start here

**Owner (2026-12-13):** every question in this plan is answered ★. 

Nothing is built. Read §1, then answer Q1–Q2 (Questions for the owner, after §8). P1 needs no answer and can start now: it runs `release.yml` as it is and fixes what breaks. Next is P1.

Phases (one branch each, `release-build/<phase>`):
- **P1. First green run.** Dispatch `release.yml` on a branch, fix what fails, and run the existing jar smoke on all four jars.
- **P2. One packaging task.** A NEW `build.clj` `package` task holds every jpackage argument: Start-menu and desktop shortcuts, a fixed upgrade UUID, the Linux menu entry, one list of JVM flags, the version scheme (Q1), and a WiX guard. The manifest gets `Enable-Native-Access`.
- **P3. What ships.** The macOS `Info.plist` through `--resource-dir` (Local Network, microphone, Q2). The jar leaves out javafx-web, -media and -swing. The licence files go into the jar and the app image, with `--license-file`.
- **P4. Launcher smoke.** On each OS: install the installer, check its shortcuts or plist, start the installed launcher headless, wait for the started line in the log, then uninstall.
- **P5. User docs.** A NEW `INSTALL.md` with a Known issues section, a pointer to it from README, `linux-install.sh` deleted, `INSTALL.md` added to the docs test, and a manual-checks row.

## 1. Current behaviour (file:line)

What I checked at HEAD (`2779e7f0`):

- **The workflow has never run** (06 F1, 01 F12; *Ran*). `gh run list --workflow release.yml` and `gh release list` both print nothing.
  - It triggers on `release: created` and on `workflow_dispatch` (`release.yml:3-6`).
  - Job `build-platform-jars` (`:19-93`) runs `clojure -T:build uber` on four runners. On Linux it uses a hand-started Xvfb plus `sleep 3` (`:69-82`).
  - Job `build-jpackage` (`:104-229`) downloads each jar and runs jpackage in bash (`:182-219`).
  - Job `upload-release-assets` (`:238-276`) runs only on `release` events.
  - CI builds only the Linux jar and starts it (`build-and-test.yml:333-353`), through `-cp … clojure.main -i dev/jar_smoke.clj`. That smoke is `start-test!` in a temp folder (`dev/jar_smoke.clj:21-26`, `:76-95`). Nothing runs `java -jar` or a jpackage launcher.
- **No shortcuts** (06 F2; *Read*). The jpackage arguments (`release.yml:188-206`) have no `--win-menu`, `--win-shortcut`, `--win-menu-group`, `--win-upgrade-uuid`, `--linux-shortcut` or `--linux-menu-group`.
  - With no upgrade UUID, jpackage makes a new one each build, so a newer MSI installs beside the old one rather than replacing it.
- **WiX** (06 F3): **contradicted.** The `windows-latest` image's readme (actions/runner-images `images/windows/Windows2025-Readme.md`, image 20261129.346.1, fetched 2026-12-13) lists *WiX Toolset 3.14.1.8722*. jpackage 25 can use WiX 3, 4 or 5 (JDK-8319457, in 24). What's left is a guard step that fails clearly if the image ever drops WiX.
- **Version** (06 F4; *Read*, JDK bug checked on the web).
  - `VERSION:1` is `1.0.0`. `build.clj:6` reads it into `Implementation-Version` (`:75-76`), and `release.yml:179,195` passes it as `--app-version`.
  - JDK-8380634 says jpackage on macOS rejects a version starting with 0. It affects 24–26 and is fixed in 27; Temurin 27 has been GA since 2026-10-01.
  - An MSI version must be numeric `major.minor.build` (≤255.≤255.≤65535), and Windows only upgrades over a lower version.
- **Manifest and JVM flags** (06 F11; *Read*).
  - `build.clj:75-76` writes only the title and the version, with no `Enable-Native-Access`.
  - The release flags are typed out in `release.yml:198-204`, including a `-Xmx2048m` that nothing else uses. The same flags are typed out again in `deps.edn:38-45` (`:laser-show`).
  - `-Djavafx.enablePreview` may no longer be needed. In `javafx-base-28-ea+11` the `PreviewFeature` enum names no feature, `HeaderBar.class` names none, and CI's jar smoke runs without the flag (*Read*, from the strings in those class files). The flag stays in the list; removing it is out of scope.
- **macOS** (06 F7; *Read*).
  - `release.yml:215-217` sets only `--mac-package-identifier`. It has no `--resource-dir`, so the bundle has no `NSLocalNetworkUsageDescription`.
  - New: it has no `NSMicrophoneUsageDescription` either, although the LTC input opens a `TargetDataLine` (`input/ltc.clj:9,224`), and manual-checks H17 step 4 expects the microphone prompt.
  - No `NSAppSleepDisabled`: manual-checks H1 names App Nap throttling as step 2's suspect (`plans/2026-11-25-manual-checks.md:44,59`).
- **Unused JavaFX modules** (06 F9; *Ran* grep).
  - The platform aliases add javafx-media, -swing and -web (`deps.edn:145-177`), and `src/` uses none of them.
  - The deps can't just be dropped. The UI tests' snapshot writes through `SwingFXUtils` (`test/laser_show/ui_test/testfx.clj:22,940`), and cljfx.dev's help window, the `:dev` alias's `help-ui` (`dev/user.clj:130-135`), mounts a `:web-view` (`cljfx/dev/ui.clj:237` in `io.github.cljfx/dev 1.10.6.42`).
  - cljfx itself loads web and media lazily (`cljfx/fx.clj` `lazy-load`), so leaving them out of the jar breaks nothing the app runs.
  - `b/uber` explodes `(:libs basis)` (tools.build 0.10.6 `tasks/uber.clj:276-287`), so the build can leave them out of the jar without touching `deps.edn`.
- **Licence files** (06 F6's shipping half): the jar copies `src` and `resources` only (`build.clj:62-63`). The root `LICENSE` reaches no artifact, and jpackage gets no `--license-file`.
- **User docs** (06 F8, F13; *Read*).
  - README §Installation (`README.md:26-42`) sends users to an empty releases page and says "only partly tested".
  - No document covers SmartScreen, Gatekeeper, the firewall, where files live, or uninstalling. Files live in `~/LaserShowProjects` (`state/persistent.clj:24-26`, `output/addons.clj:34-40`).
  - `linux-install.sh` (59 lines) is a copy of the Clojure CLI's installer. Nothing uses it: `docs/LINUX_SETUP.md:57-59` downloads the upstream copy. Improvement-review decision 31 already proposed deleting it.
- **No way to stop the full app from outside:** `-main` calls `start!` and ignores its arguments (`app.clj:338-342`). `start!` logs `"Laser Show application started."` once it's up (`app.clj:233`). The launcher smoke has to watch for that line and then kill the process.

## 2. Root cause

The release path was written once and never run. Its arguments live in YAML that no test reads, and the dev flags, the manifest and the release flags are three separate lists. jpackage's defaults (no menu entry, a new UUID per build, its own Info.plist) were never overridden because no build was ever installed.

## 3. Reuse / extend

| Existing thing (file:line) | How it's reused |
|---|---|
| `build.clj` `uber` (`:42-81`), `make-platform-basis` (`:13-15`), `version` (`:6`) | Extended: the manifest attributes, the legal files, the jar's libs filter, and a NEW `package` task beside it |
| `deps.edn` `:laser-show` `:jvm-opts` (`:38-45`) | The one list of release JVM flags, read by `build.clj` |
| `dev/jar_smoke.clj` `smoke!` (`:76-95`), `isolate!` (`:21-26`) | Extended with manifest, legal-file and no-unused-JavaFX checks; run on all four jars |
| `release.yml` jobs (`:19-229`), upload job (`:238-276`) | Refactored in place: one job per OS (uber → jar smoke → package → launcher smoke → upload); the upload job is kept |
| System properties `laser-show.rig-file`, `laser-show.addons-dir`, `laser-show.recent-file` (`state/persistent.clj:33`, `output/addons.clj:38`, `state/recent_file.clj:29`) | The launcher smoke points them at a temp folder, as `isolate!` does |
| `laser-show.docs-test/instruction-paths-exist` (`test/laser_show/docs_test.clj:94`), `instruction-files` (`:40-46`) | `INSTALL.md` joins the list |
| `scripts/callgraph_test.clj` `run` (`:126`), run by CI as `clojure -X:callgraph callgraph-test/run` (`build-and-test.yml:89`) | The pattern for NEW `build_test.clj`, run as `clojure -T:build build-test/run` |

## 4. Changes per namespace / file

- **`build`** (`build.clj`, existing):
  - `uber`: the manifest adds `"Enable-Native-Access" "ALL-UNNAMED"` and NEW `"Laser-Show-Commit"` (short sha, from `b/git-process`). `Implementation-Version` stays as `VERSION`.
  - `uber` copies `LICENSE`, `LICENSE-EXCEPTIONS.md`, `THIRD-PARTY-NOTICES.md` and `licenses/` into `META-INF/` of the class dir (the names license-exception lands).
  - `uber` passes `b/uber` the basis with the unused JavaFX libs removed from `:libs` (NEW private `shipped-basis`). `compile-clj` keeps the full basis.
  - NEW `release-java-options` []: `[:aliases :laser-show :jvm-opts]` read from `deps.edn`.
  - NEW `package-version` [display-version yymm run-number] → string (Q1 ★, examples in §7); throws on a bad input.
  - NEW `package` [{:keys [platform type package-version]}], all required: stages the jar and the legal dir, and runs `jpackage` through `b/process` with every argument (§7). It throws on a non-zero exit.
- **`build-test`** (NEW `build_test.clj`, repo root next to `build.clj`, so `-T:build` finds it): the tests in §8. It needs no app classpath, which is why it isn't under `test/`.
- **`.github/workflows/release.yml`** (existing, refactored in place):
  - NEW job `version`: computes `package-version` once from the run's date and `github.run_number`, and outputs it. On a `release` event it fails unless the tag is `v` + `VERSION`.
  - The jar and jpackage jobs become one job per OS: `xvfb-run -a` on Linux (as `build-and-test.yml:334`), uber, jar smoke, `clojure -T:build package …`, launcher smoke (P4), then upload of the jar and the installer.
  - A Windows step fails before jpackage, naming the image, if no `candle.exe` is found.
  - `upload-release-assets` is unchanged.
- **`packaging/macos/Info.plist`** (NEW): jpackage 25's default template, extracted from its `jdk.jpackage` module, plus `NSLocalNetworkUsageDescription`, `NSMicrophoneUsageDescription` and (Q2 ★) `NSAppSleepDisabled`. The template's substitution keys stay, so jpackage still fills in the name and version. Whether it substitutes into a custom file is *unverified*; P3 checks it with `plutil`.
- **`dev/jar_smoke.clj`** (existing): NEW private checks `check-manifest!`, `check-legal-files!` and `check-no-unused-javafx!`, called from `smoke!`.
- **`scripts/launcher-smoke`** (NEW, bash, like `scripts/ci-failures`):
  - It takes a launcher command and a log path, and sets `-Dlaser-show.app-dir=<temp>` (machine-settings contract §1: rig, recent, add-ons and `<temp>/logs`) and `-Dglass.platform=headless -Dprism.order=sw` through `JAVA_TOOL_OPTIONS`. A jpackage launcher doesn't read `JDK_JAVA_OPTIONS`, which only the `java` launcher's `main` reads; that's *Read, unverified*, and P4's first run settles it.
  - It waits up to 120 s for `Laser Show application started.` and fails if the process exits first. Then it kills the process and prints the log.
- **`INSTALL.md`** (NEW), **`README.md:26-42`** (reduced to the download table plus a link to `INSTALL.md`), **`linux-install.sh`** (deleted), **`test/laser_show/docs_test.clj:41`** (`INSTALL.md` added), **`plans/2026-11-25-manual-checks.md`** (NEW row "H20 · Installing the alpha", or the next free number).

## 5. State placement

None. No app state, document key, UI key or runtime atom changes. The manifest's `Implementation-Version` and `Laser-Show-Commit` are read by the diagnostics plan's About line and its first log line. That's the interface this plan owes it.

## 6. Events and effects

None.

## 7. Data examples and invariants

**Version (Q1 ★ A):** `package-version` is used by jpackage only. The jar, the tag and About carry `VERSION`.

| `VERSION` | run date (UTC) | `github.run_number` | `package-version` | jar `Implementation-Version` | tag |
|---|---|---|---|---|---|
| `0.1.0-alpha.1` | 2026-12-20 | 7 | `26.12.7` | `0.1.0-alpha.1` | `v0.1.0-alpha.1` |
| `0.1.0-alpha.2` | 2027-01-09 | 12 | `27.1.12` | `0.1.0-alpha.2` | `v0.1.0-alpha.2` |
| `0.1.0` | 2027-03-02 | 40 | `27.3.40` | `0.1.0` | `v0.1.0` |
| `0.1.0-alpha.1` | 2026-12-20 | 70000 | throws: MSI build > 65535 | – | – |
| `1.0` | – | 3 | throws: `VERSION` isn't `x.y.z[-pre]` | – | – |

Invariants:
- `package-version` is three integers: the first ≥ 1 (macOS on JDK 25) and ≤ 255, the second 1–12, the third ≤ 65535.
- It strictly increases from one run to the next, so each MSI upgrades over the last.
- Every OS leg of a run uses the same value, because it's computed once in job `version`.
- A `release` event's tag equals `v` + `VERSION`.

**JVM flags:** `release-java-options` is `deps.edn:38-45`'s list. Each element becomes one `--java-options`, and `-Xmx2048m` goes.

```clojure
["-Djavafx.enablePreview=true" "-Djavafx.suppressPreviewWarning=true"
 "--enable-native-access=ALL-UNNAMED" "-XX:+UseZGC" "-XX:NewRatio=1"
 "-XX:CompileThresholdScaling=0.1"]
```

**`package`'s arguments** (common, then per OS):

```
--type <msi|dmg|deb> --input target/jpackage-input --main-jar <uber> --main-class laser_show.app
--name LaserShow --app-version <package-version> --vendor "Zubair Ahmed"
--description "Laser show control over IDN" --about-url https://github.com/zbear0808/laser-idn-project
--license-file LICENSE-EXCEPTIONS.md --app-content target/legal --icon <per-OS icon> --dest dist
win:   --win-menu --win-menu-group "Laser Show" --win-shortcut --win-dir-chooser
       --win-upgrade-uuid FDD4A622-4D6A-4929-8DAC-65B8BC040542
mac:   --mac-package-identifier com.zubair.lasershow --resource-dir packaging/macos
linux: --linux-shortcut --linux-menu-group AudioVideo --linux-app-category misc
       --linux-package-name lasershow --linux-deb-maintainer zahmed0808@gmail.com
```

The upgrade UUID was made once for this plan and never changes. The `--license-file` is `LICENSE-EXCEPTIONS.md` (on master since `853b99f6`): the GPL permissions and a one-sentence hazard line. The full laser-safety text is alpha-safety-gaps P2's README section; P5 copies it into INSTALL.md and the release notes.

**What ships in the jar:**

| Lib in the platform basis | In the jar? |
|---|---|
| `org.openjfx/javafx-base$<c>`, `-controls$<c>`, `-graphics$<c>` | yes |
| `org.openjfx/javafx-web$<c>`, `-media$<c>`, `-swing$<c>` | no |
| every other lib | yes (unchanged) |

**The plist's text:**
- `NSLocalNetworkUsageDescription`: "Laser Show finds and drives laser DACs (IDN), CDJs (Pro DJ Link) and OSC controllers on your local network."
- `NSMicrophoneUsageDescription`: "Laser Show reads SMPTE timecode (LTC) from the audio input you pick."
- `NSAppSleepDisabled`: `true` (Q2 ★).

**What the launcher smoke checks after install (P4):**

| OS | Install | Checks | Uninstall |
|---|---|---|---|
| Windows | `msiexec /i <msi> /qn /l*v msi.log` | `%ProgramFiles%\LaserShow\LaserShow.exe` exists; `…\Start Menu\Programs\Laser Show\LaserShow.lnk` and the Public desktop `LaserShow.lnk` exist; the launcher reaches the started line | `msiexec /x <msi> /qn`, and the folder is gone |
| macOS | `yes \| hdiutil attach -nobrowse` (the licence screen waits for "agree"), copy the `.app` to a temp dir | `plutil -extract NSLocalNetworkUsageDescription raw` is non-empty; `codesign --verify --deep --strict` passes; `Contents/MacOS/LaserShow` reaches the started line | `hdiutil detach` |
| Linux | `sudo apt-get install -y ./<deb>` | `/opt/lasershow/bin/LaserShow` and a `lasershow*.desktop` in `/usr/share/applications` exist; the launcher reaches the started line under `xvfb-run` | `sudo apt-get remove -y lasershow`, and `/opt/lasershow` is gone |

The started line is read from diagnostics P2's log file, `<temp>/logs/laser-show.log` under `laser-show.app-dir`. On Windows the GUI launcher has no console, so stdout isn't enough there.

## 8. Tests (named test vars + fixtures)

- `build-test/package-version-examples-test`: §7 table rows 1–3.
- `build-test/package-version-rejects-test`: rows 4–5, plus month 13 and a first field of 0.
- `build-test/release-java-options-test`: equals `deps.edn`'s `:laser-show :jvm-opts`, and has no `-Xmx`.
- `build-test/shipped-basis-test`: the `:linux` basis's shipped libs have no `org.openjfx/javafx-(web|media|swing)` and do have base, controls and graphics.
- `build-test/run`: runs the namespace's tests and exits non-zero on a failure. It's a NEW CI step in the lint job beside `callgraph-test` (`build-and-test.yml:86-89`).
- `jar-smoke/-main` (run in `release.yml` on all four jars and in `build-and-test.yml:353`), with the NEW checks:
  - `check-manifest!`: `Enable-Native-Access` is `ALL-UNNAMED`, and `Implementation-Version` equals `VERSION`;
  - `check-legal-files!`: `META-INF/LICENSE`, `META-INF/LICENSE-EXCEPTIONS.md` and `META-INF/THIRD-PARTY-NOTICES.md` resolve from the jar;
  - `check-no-unused-javafx!`: `javafx/scene/web/WebView.class`, `javafx/scene/media/Media.class` and `javafx/embed/swing/SwingFXUtils.class` don't resolve.
- `laser-show.docs-test/instruction-paths-exist` and `prose-names-resolve`: now cover `INSTALL.md`.
- `laser-show.comments-test`: covers `build_test.clj`, since the comment rule names `build.clj`'s kind of file.
- `laser-show.logging-test`: unchanged; it guards logback in the jar.
- The `release.yml` run on the branch is P1–P4's acceptance: all four legs green, artifacts uploaded, launcher smoke green.
- Manual (no automated test can do this): NEW manual-checks H20.
  - SmartScreen "More info → Run anyway", Gatekeeper "Open Anyway", and the firewall prompt, each on a real desktop.
  - Installing build N+1 over build N replaces it.
  - Uninstall leaves the app folder and the shows folder (machine-settings contract §1) in place.

## Questions for the owner (rule 13)

**Q1. The version number on the alpha.** Each installer carries a version number. Windows shows it in Installed apps and macOS in Get Info, and Windows upgrades only when the number goes up. jpackage on JDK 25 refuses a macOS number starting with 0, and an MSI number must be three plain numbers. The *display version* is the one in About, the tag and the bug reports.
- **★ A.** Display version `0.1.0-alpha.1` (`VERSION`, the tag `v0.1.0-alpha.1`, About). Installers carry `<yy>.<month>.<run>`, for example `26.12.7`. Cost: Installed apps shows `26.12.7`, so INSTALL.md says to report About's version. JDK 25 stays everywhere and nothing else changes. Why ★: it's honest about being an alpha, every build upgrades the last, and it adds no second JDK.
- **B.** Display `0.1.0-alpha.1`, installers `0.1.<run>`. jpackage comes from JDK 27 (JDK-8380634 is fixed there), with the app's runtime made from JDK 25 by our own `jlink`. Cost: two JDKs in the release job, a module list we own, and a JDK 27 launcher over a JDK 25 runtime, which is unverified.
- **C.** Call the alpha `1.0.0-alpha.1`, with installers `1.0.<run>` on JDK 25. Cost: the alpha is "1.0", so the real 1.0 needs another number.
- **D.** Keep `1.0.0` everywhere, as today. Cost: every build is 1.0.0, so a newer MSI won't install over an older one, and the alpha claims 1.0.
- *Blocks P2.*

**Q2. Keep macOS from napping the app.** When Laser Show's window is behind the DJ software or minimised, macOS's App Nap can slow its timers, and the lasers may stutter (manual-checks H1 step 2's suspect).
- **★ A.** Set `NSAppSleepDisabled` in the bundle now. Cost: a little more battery use while the app is in the background. Why ★: a show app must never be throttled, and it costs one plist key.
- **B.** Leave it out until H1 step 2 shows throttling on a real Mac. Cost: the first alpha testers may hit it first.
- *Blocks P3's plist only.*

Reply all ★, or name the ids you'd change.

## 9. Out of scope / alternatives considered

- **Refactor, not replace (rule 12):** `release.yml` and `build.clj` are refactored in place. The upload job and its SHA-pinned action stay.
- **Drop javafx-web, -media and -swing from `deps.edn`** instead of from the jar. Rejected: it breaks `help-ui` (`:web-view`) and the UI-test snapshot (`SwingFXUtils`), for no gain in what ships.
- **`b/uber :exclude` path patterns** for the same purpose. Rejected: a dozen package and native-library regexes are brittle, where a filter on `:libs` names three libs.
- **A `--smoke` argument in `-main`.** Rejected: it puts test code in `src/`. The log line is enough.
- **Per-user Windows install** (`--win-per-user-install`, no UAC prompt). Per-machine is jpackage's default, and the firewall prompt needs an administrator either way. Revisit if testers report UAC trouble.
- **`-Xmx2048m`:** dropped, so the JVM's default of a quarter of RAM applies. That it's enough on a 4 GB machine is *unverified*; a heap profile on the smallest supported machine would decide it, which is outside this plan.
- **Signing and notarization** (Apple Developer ID, Authenticode): beta (06 F7, F8). The alpha documents the Open Anyway and Run anyway steps instead.
- **macOS `--app-content`:** if `codesign --verify --deep --strict` fails with the legal dir in `Contents/`, the mac leg drops `--app-content`, and the legal files ship in the jar only (`META-INF/`). P3 decides this on its first run.
- **Not this plan:**
  - the About version line, the file log and its folder (diagnostics P1–P3). Once INSTALL.md exists, diagnostics D4's Help › Documentation constant can point to it;
  - the licence texts and the About licence line (license-exception);
  - the folders per OS (06 F10; machine-settings P1). INSTALL.md copies its contract §1 table;
  - an update check (06 F12);
  - moving off JavaFX 28 EA (06 F9's second half; listed as a known issue).

## 10. Lanes and merge order

| Lane | Branch | Owns (files, interfaces) | Focused tests | Merges after |
|---|---|---|---|---|
| build | `release-build/p1` … `p4`, in order | `build.clj`, `build_test.clj`, `release.yml`, `dev/jar_smoke.clj`, `scripts/launcher-smoke`, `packaging/macos/` | `clojure -T:build build-test/run`; `gh workflow run release.yml --ref <branch>` | P3 after `license-exception/notices`; P4 after diagnostics/P2 and machine-settings/P1 |
| docs | `release-build/p5` | `INSTALL.md`, `README.md:26-42`, `linux-install.sh`, `test/laser_show/docs_test.clj:41`, manual-checks H20 | `clj -M:<platform>:test -n laser-show.docs-test` | P4 (the asset names from the first real run) and machine-settings/P1 (the folders) |

## P5's INSTALL.md outline (data, not prose)

- **Download:** which asset is for which OS (the upload job's `<artifact>-<file>` names, `release.yml:255-265`); system needs (wired LAN for IDN, a 64-bit OS; RAM *unverified*).
- **Windows:** run the MSI → SmartScreen "More info → Run anyway" → pick the folder → Start menu "Laser Show". On first launch, the Defender Firewall prompt: tick Private networks, or devices stay unseen. Uninstall from Settings → Apps.
- **macOS:** open the DMG → drag to Applications → the first open is refused → System Settings → Privacy & Security → Open Anyway. Allow Local Network (needed for IDN and CDJs) and Microphone (for LTC only). Uninstall by dragging to the Trash.
- **Linux:** `sudo apt install ./lasershow_<v>_amd64.deb` → the menu's AudioVideo → Laser Show; on the network, allow UDP 7255 and the Pro DJ Link ports if a firewall runs. Uninstall with `sudo apt remove lasershow`.
- **JAR:** `java -jar …` on JDK 25+, for each OS's jar.
- **Where your files are:** machine-settings contract §1's table, per OS: shows in `Documents/LaserShow`; `rig.edn`, `recent.edn`, `settings.edn` and `addons/` in the app folder; logs in the logs folder; Help › Open Log Folder (diagnostics P3). Uninstalling keeps them all.
- **Which version you have:** Help → About (the display version and commit); report that one, not the installer's number (Q1 A).
- **Known issues in this alpha** (copied into each release's notes):
  - the builds are unsigned (the steps above);
  - edits go live, so keep Stream off while programming;
  - no point optimisation or corner dwell;
  - up to 100 kpps (a warning above 40k once alpha-safety-gaps P4 lands);
  - a fixed 32-cue grid, unless that changes;
  - little content;
  - no audio playback;
  - built on JavaFX 28 early access;
  - no update check: watch the releases page.
