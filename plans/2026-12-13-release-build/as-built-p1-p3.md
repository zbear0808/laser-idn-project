# Release build P1–P3: as built

Branch `release-build/p1-p3`, from master `be9706c8`, in `../laser-idn-worktrees/release-build-p1p3`. Pushed to origin (the brief's exception); not merged.

## Commits

| Commit | Phase | What |
|---|---|---|
| `212c6d5b` | P1 | `release.yml` as it was, plus the jar smoke on all four jars |
| `427a1cc3` | P2 | `build.clj` `package` (every jpackage argument), `package-version` (Q1 A), `release-java-options`, the manifest's `Enable-Native-Access` and `Laser-Show-Commit`; `VERSION` 0.1.0-alpha.1; `release.yml` as a `version` job plus one job per OS (uber, jar smoke, package, upload), the WiX guard, the tag check; `build_test.clj`, run in the `version` job and build-and-test's lint job |
| `4e4bf458` | P3 | `packaging/macos/Info.plist` (Local Network, microphone, `NSAppSleepDisabled`, Q2 A); licence files in the jar's `META-INF/` and the app image's `legal/`, `--license-file LICENSE-EXCEPTIONS.md`; `shipped-basis` leaves javafx-web, -media and -swing out of the jar |
| `a6324b42` | – | `package` names the JDK when it has no jpackage |

## Runs

- **P1:** release run [49234604824](https://github.com/zbear0808/laser-idn-project/actions/runs/49234604824), `release.yml` unchanged from master: all eight legs green (four jars, four jpackage builds), upload skipped. Nothing failed, so P1's only change is the jar smoke on every jar.
- **P2 + P3:** release run [49237136462](https://github.com/zbear0808/laser-idn-project/actions/runs/49237136462) at `4e4bf458`: `version` (build-test 5 tests, 24 assertions; "Display version 0.1.0-alpha.1, package version 26.12.32") and all four OS legs green; upload skipped.
  - Windows: WiX found at `C:\Program Files (x86)\WiX Toolset v3.14\bin\candle.exe`; jar smoke green; `LaserShow-26.12.32.msi`. The `'"msi"'` quoting reaches `-T` intact under Git Bash.
  - macOS arm64 and Intel: jar smoke green; jpackage logs "Using custom package resource [Application Info.plist]"; `LaserShow-26.12.32.dmg`.
  - Linux: `lasershow_26.12.32_amd64.deb`. Its contents (downloaded and unpacked): `opt/lasershow/lib/legal/{LICENSE,LICENSE-EXCEPTIONS.md,THIRD-PARTY-NOTICES.md,licenses/}`, `share/doc/copyright` (the licence file), `LaserShow.cfg` with one `java-options` per `deps.edn` flag and no `-Xmx`, and a desktop entry with `Categories=AudioVideo`.
- build-and-test run [49237330377](https://github.com/zbear0808/laser-idn-project/actions/runs/49237330377) dispatched on the branch: every job green at `4e4bf458`: lint (its new build-test step ran 5 tests, 24 assertions), unit tests and the Linux jar smoke (with the new manifest, licence and JavaFX checks), and all twelve UI shards on Linux, Windows and macOS.

## Tests run locally (mac-arm, JDK 25.0.5)

- `clojure -T:build build-test/run`: red first in each phase (P2: `No such var: build/package-version` against master's `build.clj`; P3: `No such var: build/shipped-basis` against P2's), then 5 tests, 24 assertions, green.
- Jar smoke: red on run 49234604824's mac-arm jar (`The manifest's Enable-Native-Access is nil`); green on a local mac-arm jar built at P3 (version 0.1.0-alpha.1, `META-INF/LICENSE` byte-identical to `LICENSE`, no WebView, Media or SwingFXUtils class).
- `package :platform :mac-arm :type "dmg"` locally: the DMG's `.app` has `plutil -lint` OK, jpackage's keys substituted into our file (`CFBundleExecutable` LaserShow, `CFBundleIdentifier` com.zubair.lasershow, `CFBundleVersion` 26.12.1), our three keys, and `codesign --verify --deep --strict` passes with `Contents/legal/` in place. So §9's fallback (drop `--app-content` on macOS) isn't needed.
- `laser-show.comments-test`, `laser-show.docs-test`: green. kondo on `src test scripts` and on `dev`: 0 errors, 0 warnings. No type-hinted dir touched, so no reflection check.

## Deviations

- `package-version` takes `[display-version run-date run-number]`, the run date as `yyyy-MM-dd`, not `yymm`: `LocalDate` parses and checks it, and the workflow passes `date -u +%F`.
- `META-INF/LICENSE` needed a conflict handler (`keep-own-license`): tools.build's default appends every lib's `LICENSE` to the first one, and the class dir isn't always first. Ours wins and other libs' copies are dropped; their licences are in `THIRD-PARTY-NOTICES.md` and `licenses/`.
- Installers land in `target/dist/`, not `dist/`, so they're gitignored and `uber`'s clean sweeps them.
- Artifacts are `jar-<os>` and `laser-show-<os>-<type>` (`windows`, `macos-arm64`, `macos-intel`, `linux`), so release files read `laser-show-windows-msi-LaserShow-<v>.msi` and the like. P5's INSTALL.md should use these.
- Touched outside the brief's list, because the plan's P2 names them and no lane owns them: `build-and-test.yml` (the lint job's build-test step), `source_comments.clj` `roots` (adds `build_test.clj`), and `QUICKSTART.md`'s line on installer versions.
- The upload job also checks `startsWith(github.ref, 'refs/tags/')`, as the brief asks. A dispatch never publishes.

## Left

- P4 (launcher smoke) and P5 (INSTALL.md) are wave 2.
- AGENTS.md's comment rule lists `build.clj` but not `build_test.clj`. The test covers it now, so the list could name it.
- `-Djavafx.enablePreview` stays (§1); `-Xmx2048m` is gone, and whether the JVM's default heap is enough is unverified (§9).
