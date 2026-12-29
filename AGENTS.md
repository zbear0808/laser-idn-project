# Laser Show: agent instructions

Clojure 1.12 desktop app that drives laser projectors over ILDA Digital Network (IDN, UDP) and add-on output drivers. The UI is **cljfx** (functional JavaFX) with a re-frame-like event loop. This file is an index: one line per rule, with the detail in the doc or skill it names. Short paths such as `backend/streaming_engine.clj` are under `src/laser_show/`.

## No Users Yet: No Backward Compatibility

The app is still in development and has no users (the owner, 2026-12-09). Nothing made by an earlier build of this app has to keep working: saved shows, settings, rig files and bindings, add-ons and LSPS bridges, the bytes a DAC was sent, or what the CDJ network saw.
- Change a format, API or wire layout outright, and delete the old reader. Add no migrations, legacy-file fixtures, compatibility shims, deprecated aliases, an add-on API version number, or LSPS version bumps. Delete an old migration or legacy test when it gets in the way.
- Don't ask the owner whether old files, add-ons, DACs or bridges must still work: the answer is no.
- What still binds: the outside specs and oracles (IDN, Pro DJ Link, beat-link's API, the rekordbox files we only read; § Outside Oracles), and the safety stage (§ Safety Stage). A golden recorded before a refactor is still a good pin for behaviour you mean to keep, but it isn't a promise to the past: when a change means to alter the output, change the golden with it.

## Architecture

### Core Data Flow
```
UI Events → Event Handlers (pure) → Effects → State Update → Subscriptions → UI Re-render
```

### Key Directories (`src/laser_show/`)
| Path | Purpose |
|------|---------|
| `app.clj` | Entry point: `start!` (the full app), `start-test!` (the UI with no devices), `stop!` |
| `state/` | App state: `core.clj` (context atom), `extractors.clj` (pure queries), `history.clj` (undo), `persistent.clj` and `rig_file.clj` (saved files), `ilda_files.clj` (ILDA files read from disk) |
| `events/` | `core.clj` (the pipeline, effects, co-effects), `effects/` (`async.clj`: off-thread work; `timers.clj`: the one scheduler), `handlers/` (pure handlers, routed by domain in `handlers.clj`), `safety_guard.clj` and `show_lock.clj` (refuse unsafe or locked edits), `latching.clj` (the kill latch's dispatch side) |
| `subs.clj`, `subs/` | Memoized subscriptions for the UI (`fx/sub-val`, `fx/sub-ctx`): app, grids and effects in `subs.clj`, one namespace per domain in `subs/` |
| `views/` | cljfx components: `root.clj`, `tabs/`, `dialogs/`, `components/` |
| `css/` | CSS in Clojure (cljfx/css): colours in `theme.clj`, accessors in `core.clj` |
| `animation/` | Frames, effects, modulators, presets, show time, the safety zone (`safety.clj`). No I/O (registries and caches only) |
| `routing/` | The rig as data, zones, zone groups, target steps and Reroute, the step grid; composes what each laser draws. No I/O |
| `timeline/` | The timeline document, playback, the Shows library, timecode. Pure |
| `vibes/` | Vibe mode: the vibes (`library.clj`), cue groups and what a group vibe plays (`groups.clj`), the five keys' engine (`engine.clj`), tap reactions, faders, auto-advance (`rotation.clj`), the stuck-key watchdog. Pure |
| `services/` | `show_clock.clj` (the 60 Hz thread that owns show time), `frame_service.clj` (renders cues into frames, and the preview's data), `offline_render.clj` (a cue played away from the clock: the .ild export and the contact sheet), `export.clj` (what an add-on's exporter is given, and the file it writes), `warm_up.clj` (at launch, lit frames through real engines into sessions that reach no device, `docs/OUTPUT_DRIVERS.md` §1.15) |
| `backend/` | `output_runtime.clj` (owns every engine), `streaming_engine.clj` (a thread per projector, sending through its output driver), `multi_engine.clj` (each projector's frame, ending in the safety stage) |
| `output/` | Output drivers: the registry (`driver.clj`), the add-on API (`api.clj`) and loader (`addons.clj`), LSPS, discovery; the exporters add-ons bring (`exporter.clj`) |
| `idn/` | The built-in IDN driver: Hello, Stream encoding, bit depths, the frame sanitizer (`frame_rules.clj`) |
| `input/` | Keyboard, MIDI, OSC, gamepad, Link, MIDI timecode and Pro DJ Link; the timecode hub (`timecode_hub.clj`: MTC, LTC, Art-Net timecode, one position), LTC from audio (`ltc.clj`), MIDI Clock and MMC (`midi_clock.clj`); the input router and mapper, learn, the store for continuous values |
| `djlink/` | CDJ decks as plain data. Pure |
| `dmx/` | Art-Net 4 and sACN (E1.31) as data: the codecs, merging a universe's sources, the press edges (`docs/DMX_ARTNET_SACN.md`). Pure |
| `rekordbox/` | Reads a rekordbox stick or XML export, matches tracks to shows, applies an import |
| `status/` | What state the show is in: the status band (`band.clj`), the problems (`problems.clj`), the words for what went wrong (`words.clj`). Pure |
| `triggers/` | Trigger helpers: bindings, expiry, shuffle bag, tap tempo. Pure |
| `common/` | `util.clj` (collection and number helpers), `timing.clj` (clock reads and the timing primitives), `worker.clj` (named daemon threads and the open/release lifecycle of a worker thread), `process_priority.clj` (Windows: the app above other programs, unthrottled) |
| `profiling/` | Frame profiler and JFR (`docs/PROFILING.md`) |
| `dev/`, `dev_config.clj` | Code reload; dev-mode flags |

**Dependency direction** (kondo errors): only views, css, subs and `app` require UI code; views and the pure dirs (animation, routing, timeline, vibes) don't require device namespaces (`idn.driver`, `output.lsps`, `backend.streaming-engine`, `input.midi` …); the pure dirs don't require `state.core`; neither they, nor triggers, djlink, views, css or `subs.clj`, require `events.handlers.*` (a handler calls the domain fn, never the reverse).

### State
- **UI reads:** through the component's supplied `:fx/context`: `fx/sub-val` for cheap lookups, `fx/sub-ctx` for derived values. Child components get their own context. See [Reactive state in this app](docs/CLJFX_STATE_MANAGEMENT.md#reactive-state-in-this-app).
- **Backend reads:** `state/get-raw-state` with extractors (thread-safe, no memoization).
- **Writes:** only through events: a handler returns `{:state new-state}` and the event pipeline writes it on the event thread. kondo bans the direct writers (`state/swap-state!` and the rest) in `src/`, and while an app runs they throw off the event thread. From another thread, dispatch an event. Tests and the REPL use `events/write-state!` and `events/flush!`.
- **Vibe presses are pure events** (`:vibe/press`, `:vibe/release`, handled by `vibes/engine.clj`); **faders never go through the event agent**: a CC goes to the input store, and the render derives each fader from it every tick.

```clojure
;; A component subscribes through its supplied context
(defn my-component [{:keys [fx/context]}]
  (let [bpm (fx/sub-ctx context subs/bpm)]
    {:fx/type :label :text (str bpm " BPM")}))

;; A handler is pure: it returns effects, here the new state
(defn handle [{:keys [state] :as event}]
  {:state (assoc-in state [:timing :bpm] 120.0)})

;; Events are namespaced keywords, routed by domain in events/handlers.clj
{:event/type :timing/set-bpm :bpm 140.0}
```

## Conventions

- **kondo bans** (errors whose message names the replacement): `fx/on-fx-thread` (from an effect, run the work with `events.effects.async/submit!` `:on :fx` and dispatch the result); `Thread/sleep` (a thread waits with `common.timing`'s `park-until`; a delayed event is `:dispatch-later`; the device pollers' exemptions are in `.clj-kondo/config.edn`); blocking or mutating calls in `events/handlers/` (return a registered effect); `Platform/runLater` outside views and `events.effects.async`; `future` in `events.core` and `events/effects/` (use `submit!`); `KeyCode/CONTROL` in tests (use `SHORTCUT`).
- **Stale closures** (`docs/STALE_CLOSURES.md`): an event map carries a stable target id and typed input, and the handler reads the current `:state`; a queued map can carry a stale value just like a closure. A native listener installed once reads its target from the node's `:user-data` when the input comes.
  ```clojure
  :on-created (fn [node] (.setOnKeyPressed node (fn [_] (do-something items))))  ; ❌ items is stale
  :on-key-pressed {:event/type :my/action}                                       ; ✅ an event map
  ```
- **Colours:** the `laser-show.css.core` accessors in views, `theme/semantic-colors` in CSS modules; never a hex literal (`docs/CSS_COLOR_SYSTEM.md`).
- **Points:** a LaserPoint is `[x y r g b]`, x and y in -1..1, colours in 0..1: the unit of `frame/from-vectors`, `frame/->vectors` and the REPL. A frame is a packed `Frame` (or `[]` for none), read and built only through `laser-show.animation.frame` (`frame/x f i`, `frame/builder`), never a vector of points; drivers read it through `laser-show.output.api`, which converts it for the wire (`docs/OUTPUT_DRIVERS.md` §1.1, §2).
- **Comments:** none. Clojure code (`src/`, `test/`, `dev/`, `build.clj`, `.clj-kondo/hooks/`, `test-resources/addons/`, `scripts/`, `test-resources/callgraph-fixture/`, `test-resources/test-pyramid-fixture/`, the skills' scripts) has no `;` comment, except one on a value that comes from a spec, citing it by name and section: `; IDN-Stream §2.1: Total Size SHALL be 0x0008 to 0xFF00`. Only public vars and namespaces get docstrings, and no private var has one, as a string or as `:doc` metadata. `(comment …)` blocks live only in `dev/user.clj`. A header over a block of spec constants may cite their section (`;; IDN-Stream §2.1: chunk types`). No docstring, comment or test string in `src/` or `test/` cites a plan, a doc or a branch: say the rule, not where it's written. No comment or docstring talks about a workaround, a TODO or a temporary fix: it invites the next one. Fix the cause, or track it in a plan that names the `file:line`. `laser-show.comments-test` fails on each of these, and `clj -M:strip-comments <paths>` removes them (it refuses a file whose code would read differently after). When behaviour changes, fix or delete the docstrings about it in the same commit.
- **Defaults, not `or`:** don't default a function's argument with `:or`, or a binding with `(or x default)`. A value that may be the caller's or may be a fallback acts like hidden state: the reader can't tell where it came from, and two sites drift to different defaults. Make the argument required, or give the default once where the data is made: a constructor, `state/domains.clj`, or the one reader where a value enters from a file or device (`(or (cue-timing/finite x) default)`). `or` stays for a real fallback chain (the cue's value, then the show's), named in the docstring of the public fn it serves. Clean up old ones in code you touch (`deslop` skill). `laser-show.or-defaults-test` holds the pure dirs to `test-resources/or-default-baseline.edn`, which only shrinks.
- **File names:** the namespace `laser-show.css.grid-cells` is `src/laser_show/css/grid_cells.clj`.

## Development Commands

`<platform>` is `win`, `mac` (Intel), `mac-arm` (Apple silicon) or `linux`: the machine you're on. Always add one: without it the JavaFX version differs from the one the app ships with.

```bash
clj -M:<platform>:dev:laser-show      # the full app, which scans the network and opens devices: ask first
clj -M:kondo --lint src test scripts --parallel --fail-level warning   # lint, as CI runs it
clj -M:kondo --lint dev --parallel --fail-level warning   # and dev/, in a run of its own, as CI does
clj -M:kondo --lint .agents/skills --parallel --fail-level warning   # and the skills' scripts, the same way
clj -M:callgraph dead                 # the var call graph (scripts/callgraph.clj): also graph, why, callers, callees, ns-single
clj -M:tlc .agents/skills/verify-<area>   # model-check a verify skill's TLA+ specs with TLC (scripts/tlc.clj; docs/FORMAL_VERIFICATION.md)
clj -M:<platform>:reflection          # reflection check
clj -M:<platform>:dev:test-ui-headless:ui-gallery   # headless screenshots of every tab, menu and dialog, with an index.md, for UI audits (app-repl skill)

# Focused unit and headless UI tests while you work: a JVM per checkout that stays up and reloads what changed
clj -M:warm -n laser-show.events.grid-handlers-test   # also -v, or part of a name after -n; the first run starts the JVM
clj -M:warm --stop                    # when you finish (about 1 GB; it also quits after 30 idle minutes)

clj -M:<platform>:test                # unit tests (no TestFX, no ^:timing tests)
clj -M:<platform>:test -n laser-show.events.grid-handlers-test   # one namespace
clj -M:<platform>:test history        # tests whose ns/name contains "history"
clj -M:<platform>:test-timing         # ^:timing and ^:performance tests only (see Parallel agents)

# TestFX UI tests, headless: no windows, no mouse movement, no display needed
clj -M:test-ui:<platform>:test-ui-headless --list      # list them
clj -M:test-ui:<platform>:test-ui-headless tap-tempo   # by part of a name
clj -M:test-ui:<platform>:test-ui-headless -n laser-show.ui-test.toolbar-test   # one namespace
clj -M:test-ui:<platform>:test-ui-headless -i :os-specific   # only the ^:os-specific tests
clj -M:test-ui:<platform>:test-ui-headless             # the whole suite (see Parallel agents)
```

`clj -M:warm` is for the edit loop: it takes no `*_SEED`, `*_SEEDS` or `LASER_SHOW_*` variable and no `^:timing` test, and never counts as the gate. A result you can't explain gets one run in a fresh JVM (`clj -M:<platform>:test`, or the `:test-ui` aliases) before you act on it: a warm one can hold state a fresh one wouldn't.

Drop `:test-ui-headless` to watch a UI test in real windows: it takes over the mouse and keyboard, and the OS may need to grant the terminal permission to do that.

Linting some files reads the rest from `.clj-kondo/.cache`, which can be older than the code after a merge or a branch switch: an error in code you didn't touch means lint `src test` again.

**Type hints:** in `idn/`, `backend/`, `output/`, `animation/`, `routing/`, `services/`, `dmx/` and `views/components/preview.clj`, type-hint all interop. Never raise the reflection baseline (`test-resources/reflection-baseline.edn`): hint the call, and lower the baseline in the same commit as the fix (the check fails on a file under its count too).

## Testing

- **What earns a test:** a plausible change to `src/` that breaks something a user or a caller relies on, and that no test catches today. Look first (`clj -M:callgraph callers '<ns/var>'`, grep), then add an assertion or a row to an existing test before a new `deftest`. No test that a removed thing is gone, or that repeats a label, default or list from `src/`. A test helper or script gets one only if breaking it could make a test or gate pass wrongly, or delete work. A commit that adds a walk, property or table deletes the examples it covers. A refactor's pin is deleted in the refactor's last phase, after any case only it catches has moved to a lasting test, and a golden must run on CI's CPU (x64). None of this cuts or holds back a safety-stage test, an oracle, a walk or a bad-value row.
- **One rule, one layer:** test a rule's cases once, at the lowest layer that can see them: the pure fn, else the handler or sub, else the view's description, else TestFX. Each layer or caller above gets at most one check that it is connected. A review's findings about one rule share one test.
- **UI changes** (views, UI event handlers, subscriptions, state the UI uses, CSS, the app's lifecycle) keep the headless TestFX suite green. While you work, run the smallest UI test namespace or var and the related unit tests (`targeted-ui-testing` skill), not the whole suite after each edit. Before a land the integrator runs every suite locally and CI's Linux and Windows jobs gate it, not macOS's (see Merging); CI runs the full matrix after each push to master; `.github/workflows/build-and-test.yml` says which suites run on which OS, and when. A test whose outcome can differ by OS (shortcuts, the clipboard, drag and drop, menus, files, window sizes) gets `^:os-specific`, so every OS runs it on each push (`targeted-ui-testing` skill). A red run gets looked at, not re-run.
- A new workflow or dialog gets one TestFX test of its main path, and more only for what needs a real scene (focus, keys, drag and drop, windows, a native control's own state) or the OS; every new control gets a stable `:id`. Wrap each state assertion after an interaction in `ui/wait-for!`. Keep hardware, discovery, MIDI, OSC, Link and gamepad services off or mocked. A failing UI test saves `test-results/<ns>/<test>.png`.
- **Seeded walks and properties:** a fixed default seed; `<AREA>_FUZZ_SEED=<n>` runs one seed and `<AREA>_FUZZ_SEEDS=<n>` seeds 1 to n; a failure prints the seed and its input, shrunk with `laser-show.test-support.walk/shrink`. A hand sweep of 200 seeds by the integrator, before merging, catches what the default seeds miss. Examples: `test/laser_show/vibes/engine_fuzz_test.clj`, `test/laser_show/animation/registry_property_test.clj`. `nightly.yml` sweeps every walk at 200 seeds on master (`scripts/sweep-walks`): read a red one with `scripts/ci-failures <run id>`.
- **Output lifecycle:** a change to `backend/output_runtime.clj`, the streaming engine or the driver contract (C-1…C-13 in `docs/OUTPUT_DRIVERS.md`) adds its step or fault to `laser-show.backend.output-runtime-walk-test` and the integrator, before merging, runs `OUTPUT_WALK_SEEDS=200 clj -M:<platform>:test -n laser-show.backend.output-runtime-walk-test` (it takes many minutes: run it in the background).
- **Bad values:** a number from a show, a file or a device can be `##NaN`, `##Inf` or text; `number?` and `pos?` let the first two through. Read it with `cue-timing/finite`. `laser-show.services.open-sweep-test` opens every saved number made bad and fails if a tick throws: a new saved field goes into its fixture (or `replay-show.edn`).
- **Speed claims:** a claim of faster code, less garbage or no allocation quotes the allocation scorecard before and after (`clj -M:<platform>:test scorecard`: bytes per call with escape analysis off), or a probe naming the machine and its load, or says *unverified*. Lower a baseline in the commit that claims the gain; raising one needs a reason in the commit.
- **Test output:** a run prints only clojure.test's report: its failures, what a failing test logged at WARN or ERROR, the five slowest tests, and `Log: test-results/logs/<run>.log`, which has every log line, with a `>>> ns/test` line where each test starts (a hung run's last one names the test). Read the output whole; to see more, grep that file instead of running the tests again. Every test's time is in `test-results/test-times.tsv`, and CI's are its `test-times-*` artifacts.
- **Frames:** a change to `animation/`, `routing/`, `services/frame_service.clj` or an effect looks at a frame contact sheet before and after (`laser-show.test-support.contact-sheet`; see the `targeted-ui-testing` skill), and the as-built note names both.

## Plans, Branches and Merging

- **Plans:** read `.agents/rules/planning-guide.md` before you plan; not every agent harness loads it by itself. It decides how much plan a change needs, and how a plan is written.
- A plan's live copy lives on its branch, never untracked on master.
- **Merging:** no PRs. Whoever integrates reviews the branch's whole diff (`reviewer` agents can fan out by area, plus one across it with the `quality-review` skill) and fixes what the review finds, merges master into the branch and resolves any conflicts there, and runs the gate once on that tree: `scripts/check-trailers origin/master HEAD --message <the merge message>`; locally, one suite at a time, kondo, the reflection check, the unit, whole headless UI and dev-mode suites, and the sweeps, timing tests and contact sheets the diff calls for; in CI on the branch (`gh workflow run --ref`), the Linux and Windows jobs (`scripts/ci-failures --watch --no-macos`). The macOS jobs don't block the land: read them after it. Then they land it on master with `git merge --no-ff` and push, exactly as the `integrate` skill says. After the push, `scripts/ci-failures --watch --no-macos <sha>` waits for the push's two runs, Build and Test and Commit trailers, and prints what failed (full logs in `test-results/ci/<run>/`); a docs-only land starts only the second, so check it too. A red Linux or Windows run on master gets fixed there before anything else lands; a macOS-only red gets looked at and fixed or tracked (a plan or `:flaky-mac`), without stopping other lands. Then delete the merged branch and its worktree (`scripts/lanes --prune`, below) and a done plan (planning guide rule 11).
- **Standing approval:** once the owner approves a plan (answers its decisions, or says go), carry it to master without asking again: each phase after the last, commits as you go, the merge, the push and the cleanup above. Stop only for a new decision, the safety stage, a red test you can't fix, or work that needs hardware; a macOS-only red CI job is none of these. Pushing master is always fine. A lane still leaves the merge to its integrator.
- **Where it is:** `scripts/lanes [filter]` lists every branch and worktree: merged into origin/master or not, dirty, pushed, last activity, processes running in it, and its plan paths. Run it before you answer "is it merged, pushed, still running, where are the plans", and before any cleanup. End a turn that changed git with one line: branch and commit, whether it's merged into master and pushed, CI's state, the paths of plans you wrote, and any worktree or agent still running.

## Parallel Agents

- Read-only work (reviews, research, plan surveys, audits) fans out by default, without being asked, to `reviewer` agents, as the `review-plan` skill does. Research that times code is not read-only: it goes to the one agent alone on the machine.
- Implementation fans out only after the plan's open decisions are answered. Split lanes by the files and interfaces each one owns. A lane runs its focused tests on every commit, never the full unit or UI suite, a 200-seed sweep, `^:timing` tests or a benchmark, even if its brief or plan says so: the integrator runs them once on the merged tree, so a brief asks a lane for focused tests only.
- **Briefs:** delegate to the `reviewer` or `lane` agent (`.opencode/agent/`; with paseo, `settings.modeId`). Each carries its role's rules and every agent loads this file, so a brief holds only the task: where (worktree, branch, base), what to read, the files it owns, what to look for or build, how it's checked, and the report path. Outside opencode (Claude Code, Copilot), paste the agent file's body into the brief. Context two or more agents share goes once in `plans/<folder>/brief-<batch>.md`, committed on the branch they start from; each brief names it, and a later round message says only what changed.
- **Starting a lane:** start it in its worktree (`../laser-idn-worktrees/<slug>-<lane>`), with paseo from a top-level session or as a `lane` agent that moves itself (the `integrate` skill); don't brief it to `cd`, and don't move it from outside. Its first shell call checks `git rev-parse --show-toplevel` and `git branch --show-current`.
- One owner integrates: merges the lanes, fixes what breaks where they meet, and runs the gate once on the merged tree: every suite locally, one at a time, and CI's Linux and Windows jobs (`integrate` skill). `^:timing` tests and performance numbers wait until no lane is running.
- One long-lived agent, alone on the machine, does profiling, flaky or timing tests, live acceptance with plorer, and any phase whose steps share one function or state shape. The test runner's `Machine:` line, printed before a `^:timing` or `^:performance` run and after a red run, says whether it was alone (no other busy JVM). Don't use the load average to decide that: on macOS it reads about 4× the cores in use.
- Name new test helpers uniquely per lane: two lanes' same-named private helpers merge cleanly and one silently replaces the other (kondo's `:redefined-var` is an error).
- Keep worktrees, lane briefs and lane contracts out of the temp folder, which gets wiped: the lanes table goes in the plan's §10 and shared context in its brief file, both on the branch the lanes fork from. Once a branch is merged, `scripts/lanes --prune` (a dry run; then `--yes`) removes its worktree and branch, and never deletes unmerged or dirty work. Never `worktree remove --force` or `branch -D` a lane.

## Safety Stage: Ask First

The safety stage decides where light may go and what reaches the wire. Stay bold elsewhere on the output path; here:
- **Files:** `animation/safety.clj`, `idn/frame_rules.clj`, `events/safety_guard.clj`, `guard-safety`, `projector-frame`, what darkens a failed calibration (`run-chain`, `chain-failed`, `calibrate`, `apply-projector-effects`; what reads its saved chain and finds unknown effects: `calibration-of`, `chain-of`, `chain-of-maps?`, `unknown-calibration`, `unknown-in`; what says so on the card: `report-chain-failed!`, `calibration-error`, `config-errors`, `undrawn`), `test-pattern-frame` and the test pattern's brightness clamp in `engine-inputs` in `backend/multi_engine.clj`, `min-brightness`, `max-brightness`, `clamp-brightness` and `hold-to-ceiling` in `animation/test_pattern.clj`, `make-effect-stage` and `chain-run`'s `:clean?` in `animation/effects.clj` (false when an effect is unknown, can't be made or throws: it darkens a laser's calibration), `status-errors` in `backend/output_runtime.clj`, the sanitize call in `backend/streaming_engine.clj`, and their tests.
- **Invariants:** the safety zone is the last stage, every driver gets sanitized frames, and a failure goes dark.
- **Free:** tightening, new tests, and refactors that leave the safety assertions alone.
- **Needs the owner's yes:** a limit's value (the scan-rate bounds, the test pattern's 50 % ceiling, `edge-dwell`); a safety test's expected value, tolerance or seed count; deleting a safety test; moving a stage; anything that lets light reach somewhere new.
- When a safety test fails: fix the code, or stop and report.
- An approved change carries a `Safety-reviewed: <reason>` commit trailer (CI warns without one).
- **Before any change to the safety stage lands** (the owner, 2026-12-18), even an approved one or a tightening: model-check it (a `verify-<area>` skill run with `clj -M:tlc`, made with the `create-formal-verification-skill` skill when none covers it); have it reviewed by several `reviewer` agents, each through a different lens (correctness, light reaching somewhere new, failure and fail-dark paths, concurrency, structure); and show its cost on the per-frame path with the allocation scorecard and a timing probe on a quiet machine. A text-only change (docstrings, strings) needs none of these.

## Outside Oracles

Files in `test-resources/idn-reference/` and the literals in `laser-show.idn.reference-test` come from outside this repo. Don't edit, regenerate or loosen them to make a test pass: stop and report the mismatch. So does the decoder the IDN tests check our encoder against: [idn-mock-receiver](https://github.com/zbear0808/idn-mock-receiver), pinned to one commit in `deps.edn`; a failing test is not a reason to move the pin or change the library. A deliberate change to any of them carries an `Oracle-change: <reason>` commit trailer (CI fails without one).

## REPL and the Live App

- **No hardware here:** agents have no IDN DAC, CDJs, rekordbox stick or real display. Check output on loopback (`output-watch`, the fake DAC) and the UI headless; add anything that needs hardware to `plans/2026-11-25-manual-checks.md` instead of asking.
- Evaluate in the app's nREPL with the `app-repl` skill, and drive the UI with the `plorer` skill.
- Default to a REPL you started, in test mode: `(laser-show.app/start-test!)` mounts the UI with no network scan, MIDI, OSC, gamepad, Link or show clock (start the clock with `laser-show.services.show-clock/start!`), and `laser-show.app/test-mode?` is true until `start!` or `stop!`. Ask before using the owner's REPL, and before `start!` or `(start)`: they scan the network and open devices.
- To see what reaches the lasers, use `laser-show.output-watch/watch!` (loopback, bounded, test mode only; the `app-repl` skill shows how) rather than a hand-made receiver.
- In a `:dev` REPL, `(help :label)` lists a cljfx type's props, and a library's source is read from its jar (the `app-repl` skill).

## Skills and Commands

The skills live in `.agents/skills/`; Claude Code reads them through the `.claude/skills` link.

- `app-repl` (`.agents/skills/app-repl/`): start or reuse the app's nREPL, evaluate forms, read state, dispatch events.
- `plorer`: inspect and drive the live UI: find controls, click, type, wait for results, take screenshots.
- `targeted-ui-testing`: which UI tests to run while working, how to write them, and the frame contact sheet.
- `next-plan`: survey `plans/` and recommend the next plan, phase or step.
- `review-plan` (also `/review-plan`): parallel read-only reviews of the codebase, by area or through a lens, with each High finding checked, merged into one improvement plan.
- `clojure-practice`: diagnosing a bug, reloading into a running app, code on the per-frame path, a style-drift review, interrupts and shutdown.
- `deslop`: clean slop out of a branch's own diff before review (comments, `or` defaults, dead code, copies), keeping what the repo's rules require.
- `quality-review`: read-only structural review of a branch's diff: files past 1,000 lines, copied checks and readers, decide-and-act tangles, feature logic in shared paths.
- `test-pyramid`: which machinery tests (TestFX, the pipeline, threads, clocks, sockets, files) check what a pure fn computes, and which src fns could be pure: `clj -M:test-pyramid tests|leads|impure` ranks them by CI seconds; judge each as convert, shrink to wiring, delete or keep.
- `rare-failure-audit`: tests for failures that need several independent things to go wrong at once, and the src guards that exist only for them: a script ranks them, each is judged by conditions × harm × where it came from; a report, never code.
- `architecture-review`: review-plan's architecture lens: deep and shallow modules, the deletion test, churn-first scoping; findings and owner questions, never code.
- `integrate`: merge the lanes, run the gate (every suite locally, CI's Linux and Windows jobs on the branch), land on master, then check CI and clean up.
- `create-formal-verification-skill`: only when asked; pick where a race or ordering bug costs most, model it in TLA+, check it with TLC (`clj -M:tlc`), and leave a `verify-<area>` skill with its step table, coverage list and sync commit.
- `maintain-formal-verification-skill`: bring a verify skill's model back in line after covered code changed without it (the runner lists those commits), and tell drift in the model from a bug in the code.
- `verify-output-lifecycle`: `clj -M:tlc .agents/skills/verify-output-lifecycle` model-checks the streaming thread, Stop's join and close, the status poll and `drain!` against C-3, C-4, C-8 and C-13 and "nothing runs after drain!"; run it before changing `backend/streaming_engine.clj` or `backend/output_runtime.clj`, exit 1 with every row `as recorded` is today's known findings, 3 means a result CHANGED from its Recorded cell; `clj -M:<platform>:test:fv-replay` replays each finding against the real engine.
- `verify-safety-stage`: `clj -M:tlc .agents/skills/verify-safety-stage` model-checks the safety stage's fail-dark wiring (calibration, then the safety zone, then the sanitizer; an unreadable zone, an unknown or failing calibration effect, a saved calibration of the wrong shape or a calibration chain that throws dark from the first frame; the test pattern never above its ceiling; the status an error when it is dark): run it before changing `backend/multi_engine.clj`, `animation/safety.clj`, `idn/frame_rules.clj`, `chain-run` in `animation/effects.clj` or the calibration and test-pattern paths; exit 0 today (FS1 to FS9 are fixed), 3 means a result CHANGED from its Recorded cell.
- `/doc-audit`: run the docs test, then check what it can't (this file's directory table, harness files that disagree, plan status headers).

## Key Documentation
- `docs/CLJFX_STATE_MANAGEMENT.md`: context vs atoms, subscriptions, where state lives
- `docs/STALE_CLOSURES.md`: the cljfx stale-closure pitfall and its fixes
- `docs/OUTPUT_DRIVERS.md`: the output driver contract (C-1…C-13), LSPS, add-on jars
- `docs/EXPORTERS.md`: the exporter contract: what an add-on that writes other file formats gets and gives back
- `docs/CSS_COLOR_SYSTEM.md`: the theme's colours and their accessors
- `docs/PROFILING.md`: the frame profiler, clj-async-profiler and JFR
- `docs/PROCESS_PRIORITY.md`: why the Windows app runs above normal priority, how to check it, what it measured
- `docs/VISUAL_EDITORS.md`: the drawn parameter editors and the canvas they share
- `docs/FORMAL_VERIFICATION.md`: what a TLA+ model is here, when and why it has to change with the code, and what to do when TLC goes red
