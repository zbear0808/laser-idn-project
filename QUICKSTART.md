# Quick start from source

To install the app instead, see [`INSTALL.md`](INSTALL.md). To use it, see the [README](README.md#first-light), and read [Laser safety](README.md#laser-safety) before you connect a laser.

## Install

| | JDK 27 (25 or newer works) | Clojure CLI |
|---|---|---|
| Windows | https://adoptium.net/ | [the Windows installer](https://clojure.org/guides/install_clojure#_windows), or `scoop install clojure` |
| macOS | [docs/MACOS_SETUP.md](docs/MACOS_SETUP.md) | the same |
| Linux, WSL | [docs/LINUX_SETUP.md](docs/LINUX_SETUP.md) | the same |

## Run

JavaFX has a build for each system, so every command takes your platform's alias, `<platform>` below: `win`, `mac-arm` (Apple silicon), `mac` (Intel) or `linux`.

```bash
clj -M:<platform>:laser-show
```

## Work on it

`:repl` starts an nREPL server in place of the app, so put it last. Connect your editor and evaluate `(start)`:

```bash
clj -M:<platform>:dev:laser-show:repl
```

- `:laser-show` has the app's JVM flags, and starts it when nothing comes after it.
- `:dev` adds dev mode, the profiler and the dev tools ([docs/CLJFX_DEV_TOOLS.md](docs/CLJFX_DEV_TOOLS.md)).
- `:jfr` (before `:repl`) keeps the last five minutes as a Java Flight Recording ([docs/PROFILING.md](docs/PROFILING.md)).

**VS Code with Calva:** run **Calva: Start a Project REPL and Connect (Jack-In)** and pick your platform, `dev`, `laser-show` and `repl`. This repo's settings then run `(start)`, the full app, which scans the network and opens your MIDI and OSC inputs.

## Test

```bash
clj -M:<platform>:test                           # unit tests
clj -M:<platform>:test history                   # those with "history" in the name
clj -M:<platform>:test -n laser-show.events.grid-handlers-test   # one namespace
clj -M:<platform>:test-timing                    # timing tests, which a busy machine fails
clj -M:test-ui:<platform>:test-ui-headless       # UI tests, with no windows
```

- Every test alias takes name patterns and `-n`. `--list` shows what would run, `--shard K/N` runs part K of N, and a pattern that matches nothing fails.
- A failing UI test saves a screenshot at `test-results/<namespace>/<test>.png`.
- Without `:test-ui-headless` the UI tests run in real windows and move your mouse. On macOS your terminal or IDE then needs Accessibility permission (System Settings → Privacy & Security), or the clicks are silently dropped.
- `^:flaky-mac`, `^:flaky-windows` and `^:flaky-linux` mark a test that fails on that system's CI runner, for the reason noted above it. CI skips it there. `--list -i :flaky-mac` lists them.

The code conventions, and the rules coding agents follow, are in [`AGENTS.md`](AGENTS.md).

## Build a JAR

```bash
clj -T:build uber :platform :mac-arm             # or :win, :mac, :linux
```

It makes `target/laser-show-<version>-standalone.jar`, with the version from the `VERSION` file. The installers carry `<yy>.<month>.<run>` instead (`package-version` in `build.clj`), so each one upgrades the last.

## Troubleshooting

btw, i've mostly tested on Windows, if you're not on it maybe it'll cause issues

- **The app won't start on Windows 10:** install the latest [Microsoft Visual C++ Redistributable](https://learn.microsoft.com/en-us/cpp/windows/latest-supported-vc-redist?view=msvc-170).
- **"clj: command not found":** the Clojure CLI isn't installed, or not on your `PATH`.

## Support

This is an independent project. Ask in the Discussions first. Once you have REPL commands that reproduce a problem, post an issue on GitHub. i would also gladly accept a PR.
