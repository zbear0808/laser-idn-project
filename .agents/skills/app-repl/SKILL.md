---
name: app-repl
description: Evaluate Clojure in the running laser show app through its nREPL. Use to start your own REPL (or use one the owner names), start or stop the app in test mode, reload changed code, read app state, watch what a projector is sent, or run live-app work before driving the UI with plorer, and read a library's source from its jar. Without a REPL of your own, as when agents share a worktree, run a one-shot headless probe of the app instead.
---

# Evaluating in the app's REPL

The app runs inside a Clojure REPL started with the `:dev` alias. That REPL is an nREPL server that writes its port to `.nrepl-port` in the repo root (gitignored). Agents evaluate forms through `nrepl_eval.clj` in this folder, which reads that port.

## Use your own REPL

Start your own REPL by default, in your worktree, and run the app there in test mode (`start-test!`). Use a running one, such as the owner's Calva REPL, only when the owner says so: it may hold their unsaved work, and Calva's connect sequence runs `(start)`, the app with hardware.

The start command below writes the REPL's process id to `debug-output/repl.pid`. Before using the REPL that `.nrepl-port` names, check that it is that one:

```sh
clj -M:nrepl-eval .agents/skills/app-repl/nrepl_eval.clj '(.pid (java.lang.ProcessHandle/current))'
cat debug-output/repl.pid
```

- The same number: it is yours.
- "Nothing listens on port": `.nrepl-port` is stale. Delete it and start a REPL.
- No `.nrepl-port`: start a REPL.
- Another number: someone else's REPL. Don't evaluate in it, and don't start a second REPL in this folder, which would overwrite its `.nrepl-port`. Ask the owner, or use a one-shot probe (below), which needs no REPL.

## Start a REPL

Pick the platform alias for this machine: `mac-arm` (Apple Silicon Mac), `mac` (Intel Mac), `win` or `linux`.

- Headless, with no windows (the default for agents): `clj -M:<platform>:dev:laser-show:repl:test-ui-headless`
- Visible, when the owner wants to watch, with the same aliases as Calva's connect sequence in `.vscode/settings.json`: `clj -M:<platform>:dev:laser-show:repl`

Point the rig file and the add-ons folder at a temporary folder, with the JVM properties `laser-show.rig-file` (read by `state.persistent/default-rig-file`) and `laser-show.addons-dir` (read by `output.addons/addons-dir`). Then nothing done in the REPL reaches the owner's `~/LaserShowProjects/rig.edn` or add-ons, even a `start!` by mistake or an add-on installed from Settings.

On macOS, from the repo root:

1. Start the REPL as a background command (the shell tool's `background` option), so it keeps running:

   ```sh
   mkdir -p debug-output
   export LASER_SHOW_TMP="$(mktemp -d)"
   mkdir -p "$LASER_SHOW_TMP/addons"
   echo "$LASER_SHOW_TMP" > debug-output/repl.tmp
   sh -c 'echo $$ > debug-output/repl.pid; exec clj -J-Dlaser-show.rig-file="$LASER_SHOW_TMP/rig.edn" -J-Dlaser-show.addons-dir="$LASER_SHOW_TMP/addons" -M:mac-arm:dev:laser-show:repl:test-ui-headless' > debug-output/repl.log 2>&1
   ```

2. Wait up to two minutes for the port file, then run the check above. If the port never appears, read `debug-output/repl.log`:

   ```sh
   for i in $(seq 1 120); do [ -s .nrepl-port ] && break; sleep 1; done
   ```

3. Start the app in test mode (see "Run the app").

- Java 25 or newer must be the `java` on `PATH` (`java -version`). On this Mac agent shells already have it; if not, `export PATH="/opt/homebrew/opt/openjdk@25/bin:$PATH"`.
- Starting the REPL doesn't start the app. `(laser-show.app/start-test!)` does.
- Stop only the REPL you started: `kill "$(cat debug-output/repl.pid)"`. Never `pkill` by name, which can also kill the owner's REPL. Then delete `.nrepl-port` if it remains, so a stale port file isn't mistaken for a live REPL, and the temporary folder: `rm -rf "$(cat debug-output/repl.tmp)"`.
- The first run downloads dependencies and may print `Downloading:` lines.
- On Windows this skill has no recipe yet for a REPL that keeps running in the background. Until it has one, use a one-shot probe (below), or ask the owner.

## A one-shot probe, no REPL

When another agent's REPL owns this worktree's `.nrepl-port`, or one look is all you need, run a probe: a JVM of its own that mounts the app in test mode, loads your script, and exits. Agents that share a worktree can each run their own.

1. Write the script in a file named for your task, such as `debug-output/probe-zone-labels.clj`: agents in one worktree share `debug-output/`, so don't reuse another's name. It runs in the `user` namespace once the main window is up, with plorer's helpers loaded (the plorer skill), so it needs no `ns` form:

   ```clojure
   (require '[laser-show.output-watch :as watch]
            '[laser-show.probe :as probe])
   (click! "#grid-cell-0-0")                                    ; play A1
   (println (select-keys (watch/watch!) [:frames :fps :violations :close-arrived?]))
   (probe/shot! "after-a1")                                     ; prints the PNG's path
   ```

2. Run it from the repo root, with Java as for a REPL:

   ```sh
   clj -M:mac-arm:dev:test-ui-headless:probe debug-output/probe-zone-labels.clj
   ```

   On Windows, in PowerShell, with the JDK `.vscode/settings.json` names (these lines haven't been run on Windows yet):

   ```powershell
   $env:JAVA_HOME = "C:\Program Files\Eclipse Adoptium\jdk-25.0.4.101-hotspot"
   $env:PATH = "$env:JAVA_HOME\bin;$env:PATH"
   clj -M:win:dev:test-ui-headless:probe debug-output/probe-zone-labels.clj
   ```

- `laser-show.probe` (`dev/laser_show/probe.clj`) points the rig file and the add-ons folder at temp folders itself (`laser-show.test-support.isolation`), unless `-J-Dlaser-show.rig-file=…` or `-J-Dlaser-show.addons-dir=…` says otherwise. It starts the app with `start-test!` (see "Run the app"): no scan, devices, inputs or show clock.
- It prints what the script prints, and the app's log. It stops the app and exits 0, or 1 with the stack trace when the start or the script throws. Leave `stop!` and `System/exit` to it.
- `(laser-show.probe/shot! "name")` saves the main window, and `(laser-show.probe/shot! target "name")` a window, node or selector, as a PNG in the probe's temp folder. Each prints its path for the `read` tool.
- Each probe starts a JVM and loads the app, so put everything you want to see in one script.
- The main window is the app's own default, 1200 × 800, as a user sees it, so it reaches past the 1000 × 1000 headless screen. Going fullscreen there can throw in the headless window's blit (CI run 47019268154); the UI tests' fixture fits its window inside the screen.

## Screenshots of every screen

For a design audit, or to see what a change did across the UI, take the gallery: a probe that walks every main tab (empty, and with lasers and shows), the menus, and every dialog, and saves each as a PNG, with `index.md` saying what each one shows and how it was reached.

```sh
clj -M:mac-arm:dev:test-ui-headless:ui-gallery                       # every scene, into debug-output/ui-gallery
clj -M:mac-arm:dev:test-ui-headless:ui-gallery debug-output/ui-gallery-after dialog menu   # only scenes whose name has dialog or menu
```

- It takes about 35 s, and exits 1 when a scene failed (`index.md` lists it under Failed); the others are still taken.
- A menu is drawn over the window it opens from. A scroll pane whose content doesn't fit also gets `<file>--scroll-<n>.png`, its whole content.
- The scenes are data, `laser-show.ui-gallery/scenes` (`dev/laser_show/ui_gallery.clj`). A new tab or registered dialog needs a scene: `laser-show.ui-gallery-test` fails until it has one.

## Evaluate code

```sh
clj -M:nrepl-eval .agents/skills/app-repl/nrepl_eval.clj '<form>' [namespace]
clj -M:nrepl-eval .agents/skills/app-repl/nrepl_eval.clj @path/to/form.clj [namespace]
clj -M:nrepl-eval .agents/skills/app-repl/nrepl_eval.clj - [namespace] < path/to/form.clj
clj -M:nrepl-eval .agents/skills/app-repl/nrepl_eval.clj --timeout 300 @path/to/slow.clj
```

- The form is the argument, the file after `@`, or stdin for `-`.
- `:nrepl-eval` puts only nREPL on the classpath, so a call starts faster than with `-M:dev`, which also works. A call takes a second or two, so put several forms in one call.
- What comes back prints as it arrives: printed output and each value on stdout, err on stderr.
- A form that throws prints its stack trace on stderr (`clojure.repl/pst`: class, message, ex-data, frames and causes). The later forms in the same call still run; wrap steps that depend on each other in `(do ...)`.
- Exit status: 0 when every form evaluated; 1 when one threw, the namespace isn't loaded or no REPL answers; 2 on a timeout. `--timeout SECONDS` (default 120) bounds the whole call. When it runs out, the client asks the REPL to interrupt the eval and exits 2; an eval blocked in a call such as `Thread/sleep` prints the trace of where it was. A loop that ignores interrupts runs on until nREPL stops its thread about 5 s later; that writes a `WARNING` about a dynamically loaded JVM TI agent to the log, which is expected.
- Output is capped: printed output and err at 20 000 characters each, and each value at 20 000 bytes (nREPL's print quota). The client says on stderr what it cut. To see more, `spit` it to a file under `debug-output/` and read the file.
- Each call evaluates in a session of its own, cloned and closed after, in the `user` namespace. Pass a namespace such as `laser-show.app` as the second argument, or fully qualify symbols. Namespaces, vars and app state persist across calls; `*1` and `*e` don't. A namespace must be loaded before you call into it.
- Code that reads `*in*` gets end of input, instead of waiting for the timeout.
- The examples in this skill are REPL forms. Inside a shell argument's single quotes, write `(quote x)` for `'x`, or put the form in a file and pass `@path`, or pipe it to `-`. Use a file for multi-line code and for code with double quotes, because PowerShell can mangle double quotes in arguments.

## Check the log after each action

The app logs to the console, which is `debug-output/repl.log` in a REPL you started; evaluating doesn't show it. After each action, not only when start-up fails, look for warnings and errors:

```sh
grep -nE "WARN|ERROR" debug-output/repl.log | tail -20
```

The line numbers tell new lines from ones you have seen. The log colours its levels, so a pattern with spaces around the level, or `grep -w`, matches nothing.

## Run the app

Run it in test mode:

```clojure
(require 'laser-show.app)      ; a fresh REPL hasn't loaded it yet
(laser-show.app/start-test!)   ; stops any running app, then mounts the UI from starter state
(laser-show.app/test-mode?)    ; true: start-test! mounted the app running now
(laser-show.app/stop!)         ; unmounts the UI and stops what the app started; safe to call any time
```

`start-test!` mounts the real UI and event pipeline, and starts none of the hardware or background services: no IDN scan, no MIDI, OSC or gamepad input, no Link (Carabiner) or CDJ connection, no rig file or add-ons unless you pass them (see its docstring), and no show clock. `test-mode?` stays true until `start!` or `stop!`.

Without the show clock nothing renders, so streaming engines send empty frames. Start it with `(laser-show.services.show-clock/start!)`; `(laser-show.services.show-clock/running?)` says whether it runs. `stop!` stops it, and so does `start-test!`, which calls `stop!` first. `(laser-show.services.show-clock/stop!)` stops the clock alone.

`start-test!` replaces the app state with the starter state, so unsaved work in the running app is lost.

Loading `laser-show.app` prints a `Reflection warning` from `cljfx/coerce.clj`. It is harmless.

`(start)` from `dev/user.clj` calls `laser-show.app/start!`. That scans the network for IDN laser projectors, connects to the Link (Carabiner) service, and starts MIDI, OSC and gamepad input. Use it only when the task needs real hardware or network behavior, and ask the owner first.

Traps:

- `(stop)` from `dev/user.clj` only stops an app started with `(start)`. After `start-test!` it prints "Stopped." and leaves the window open. Use `(laser-show.app/stop!)`.
- `reload-styles!` and `watch-styles!` check the same flag, so they refuse after `start-test!`. Call `(require 'laser-show.css.reload)` and then `(laser-show.css.reload/reload-all-styles!)` directly. On success it dispatches `:dev/reloaded`; `events/flush!` waits for the event. To verify the stylesheet reached a scene, inspect that scene after the render.
- `start!` does not stop an app that is already mounted. Call `(laser-show.app/stop!)` before `start!`.

## Watch what a projector is sent

`laser-show.output-watch/watch!` (`dev/laser_show/output_watch.clj`) streams one projector to a loopback fake DAC for a set time, then says what arrived: loopback, bounded. It runs only while `(laser-show.app/test-mode?)` is true, on an app `start-test!` mounted; it refuses an app `start!` started, no app, and an app that is already streaming.

```clojure
(require '[laser-show.output-watch :as watch]
         '[laser-show.events.core :as events])
(events/dispatch! {:event/type :grid/trigger-cell :col 0 :row 0})  ; play the starter circle
(watch/watch!)
;; => {:projector-id :output-watch, :ms 2000, :frames 117, :points {:min 0, :max 65, :last 65},
;;     :fps 58.2, :violations [], :close-arrived? true, :status {:state :streaming, :fps 61.5, ...},
;;     :dropped 0}
(watch/watch! {:projector-id :projector-1 :ms 5000})  ; one of the show's IDN projectors
```

- Without `:projector-id` it watches a temporary IDN projector that plays All. With one, that projector's host and port point at the fake DAC meanwhile.
- It starts the show clock if it isn't running, and stops it again after. It turns streaming on and off with the app's own events (`:idn/start-multi-streaming`, `:idn/stop-multi-streaming`), and then puts the projectors back. Meanwhile every other projector is disabled, so nothing is sent off loopback. It never scans.
- With nothing playing, every frame is empty (`:points` all 0).
- `:points` counts samples per frame as sent, with the dark first sample the engine adds to a lit frame. `:fps` is frames a second by arrival. `:violations` is `idn-mock.wire/check`, the IDN stream rules, on what arrived. `:status` is the projector's entry in `[:backend :streaming :status]`, as the app showed it.
- The fake DAC keeps the last 600 datagrams (`:keep`), about 10 s at 60 fps. `:dropped` says how many the cap dropped; the counts then start at the first kept frame that carries a configuration.

The loopback stand-ins are on the `:dev` classpath: `idn-mock.receiver`, from the [idn-mock-receiver](https://github.com/zbear0808/idn-mock-receiver) library (`start!` takes `{:keep n}`), and `laser-show.output.recording-driver` in `test/` (`:keep` caps its `:frames`).

## Reload changed code

Reload an edited namespace with `(require 'the.ns :reload)`. If checking a stale view or callback, reproduce it **before** remounting; a fresh node or cache can hide the bug. In your own test session, `(laser-show.app/start-test!)` gives you a fresh mount and resets the state to the starter state.

To see a function's locals without editing its file, evaluate a copy of it with a temporary `(def x x)` inside (an inline def), call it, and inspect `x` in the namespace you evaluated it in. Then `ns-unmap` the def and re-evaluate the fn from its file (`:reload`). Never commit an inline def. A thread already running the fn, such as a streaming engine or the show clock, keeps the old version until it next resolves the var.

## Read app state

```clojure
(require '[laser-show.state.core :as state]
         '[laser-show.state.extractors :as ex])
(let [snapshot (state/get-raw-state)] (ex/bpm snapshot)) ; one diagnostic read
```

For related values, use pure extractors on the same snapshot. This tells you what the database holds, not what a view subscribes to. In a component or selector, read through its **supplied `:fx/context`**. For a subscription probe, create a small private `fx/create-context`, call the selector with `fx/sub-ctx`, then call it again on a successor from `fx/swap-context`. This exercises dependency tracking without touching the running app. See [Reactive state in this app](../../../docs/CLJFX_STATE_MANAGEMENT.md#reactive-state-in-this-app).

## Change app state

Only the event pipeline writes app state. Dispatch an event, then wait until it has run:

```clojure
(require '[laser-show.events.core :as events])
(events/dispatch! {:event/type :timing/set-bpm :bpm 128.0})
(events/flush!)   ; true once events ahead of this marker have been handled
```

Call `flush!` from the REPL thread: it returns false on timeout or immediately on the event or FX thread. For a worker result or a rendered control, wait for that specific result using `plorer`'s `wait-for`. For REPL or fixture setup, `(events/write-state! assoc-in [:timing :bpm] 128.0)` writes on the event thread and waits; it bypasses normal undo, dirty, output-sync and rig-autosave handling. Exercise an actual edit with its event or control.

## Read a library's source

A library's source is in its jar under `~/.m2`: `unzip -p ~/.m2/repository/cljfx/cljfx/<v>/cljfx-<v>.jar cljfx/api.clj` prints a file, and `unzip -l` lists the jar (`<v>` from `deps.edn`). The `-jdk11` jar holds only `cljfx.jdk.platform`, and `cljfx.dev` is in `~/.m2/repository/io/github/cljfx/dev/`.

For a Java class's members, `javap -cp <jar> <class>` (the JDK's own classes need no `-cp`), or `(clojure.reflect/reflect obj-or-class)` in the REPL after `(require 'clojure.reflect)`. For what a macro generates, `(macroexpand-1 '(the-macro ...))`.

## UI work

To inspect or drive the UI, use the `plorer` skill (`.agents/skills/plorer/`) in the same REPL.

## Ask first

- Use a REPL you didn't start only when the owner says so, and then don't stop, restart or reload their app without asking.
- Don't start the full app (`start!`) or run code that connects hardware, sends laser output or writes project files unless the task needs it. Ask first. Streaming to a real projector is laser output; `watch!` sends only to loopback.
