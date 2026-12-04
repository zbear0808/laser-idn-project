# Laser Show: agent instructions

Clojure 1.12 desktop app that drives laser projectors over ILDA Digital Network (IDN, UDP) and add-on output drivers. The UI is **cljfx** (functional JavaFX) with a re-frame-like event loop. This file is an index: one line per rule, with the detail in the doc or skill it names. Short paths such as `backend/streaming_engine.clj` are under `src/laser_show/`.

## Architecture

### Core Data Flow
```
UI Events → Event Handlers (pure) → Effects → State Update → Subscriptions → UI Re-render
```

### Key Directories (`src/laser_show/`)
| Path | Purpose |
|------|---------|
| `app.clj` | Entry point: `start!` (the full app), `start-test!` (the UI with no devices), `stop!` |
| `state/` | App state: `core.clj` (context atom), `extractors.clj` (pure queries), `history.clj` (undo), `persistent.clj`, `rig_file.clj` and `migration.clj` (saved files) |
| `events/` | `core.clj` (the pipeline, effects, co-effects), `handlers/` (pure handlers, routed by domain in `handlers.clj`), `safety_guard.clj` and `show_lock.clj` (refuse unsafe or locked edits) |
| `subs.clj` | Memoized subscriptions for the UI (`fx/sub-val`, `fx/sub-ctx`) |
| `views/` | cljfx components: `root.clj`, `tabs/`, `dialogs/`, `components/` |
| `css/` | CSS in Clojure (cljfx/css): colours in `theme.clj`, accessors in `core.clj` |
| `animation/` | Frames, effects, modulators, presets, show time, the safety zone (`safety.clj`). No I/O (registries and caches only) |
| `routing/` | The rig as data, zones, zone groups, maps and patterns, the step grid; composes what each laser draws. No I/O |
| `timeline/` | The timeline document, playback, the Shows library, timecode. Pure |
| `vibes/` | Vibe mode: the vibes (`library.clj`), the five keys' engine (`engine.clj`), tap reactions, faders, auto-advance (`rotation.clj`), the stuck-key watchdog. Pure |
| `services/` | `show_clock.clj` (the 60 Hz thread that owns show time), `frame_service.clj` (renders cues into frames, and the preview's data) |
| `backend/` | `output_runtime.clj` (owns every engine), `streaming_engine.clj` (a thread per projector, sending through its output driver), `multi_engine.clj` (each projector's frame, ending in the safety stage) |
| `output/` | Output drivers: the registry (`driver.clj`), the add-on API (`api.clj`) and loader (`addons.clj`), LSPS, discovery |
| `idn/` | The built-in IDN driver: Hello, Stream encoding, fragmentation, bit depths, the frame sanitizer (`frame_rules.clj`) |
| `input/` | Keyboard, MIDI, OSC, gamepad, Link, MIDI timecode and Pro DJ Link; the input router, learn, the store for continuous values |
| `djlink/` | CDJ decks as plain data. Pure |
| `rekordbox/` | Reads a rekordbox stick or XML export, matches tracks to shows, applies an import |
| `triggers/` | Trigger helpers: matching, expiry, shuffle bag, tap tempo. Pure |
| `common/` | `util.clj` (collection and number helpers), `timing.clj` (clock reads and the timing primitives) |
| `profiling/` | Frame profiler and JFR (`docs/PROFILING.md`) |
| `dev/`, `dev_config.clj` | Code reload; dev-mode flags |
| `experiments/` | One-off experiments the app doesn't load |

**Dependency direction** (kondo errors): only views, css, subs and `app` require UI code; views and the pure dirs (animation, routing, timeline, vibes) don't require device namespaces (`idn.driver`, `output.lsps`, `backend.streaming-engine`, `input.midi` …); the pure dirs don't require `state.core`.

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

- **kondo bans** (errors whose message names the replacement): `fx/on-fx-thread` (from an effect, call `Platform/runLater` and dispatch the result); `Thread/sleep` outside the timing primitives (`common.timing`; a delayed event is `:dispatch-later`); blocking or mutating calls in `events/handlers/` (return a registered effect); `Platform/runLater` outside views, `events.core` and `app`; `KeyCode/CONTROL` in tests (use `SHORTCUT`).
- **Stale closures** (`docs/STALE_CLOSURES.md`): an event map carries a stable target id and typed input, and the handler reads the current `:state`; a queued map can carry a stale value just like a closure. A native listener installed once reads its target from the node's `:user-data` when the input comes.
  ```clojure
  :on-created (fn [node] (.setOnKeyPressed node (fn [_] (do-something items))))  ; ❌ items is stale
  :on-key-pressed {:event/type :my/action}                                       ; ✅ an event map
  ```
- **Colours:** the `laser-show.css.core` accessors in views, `theme/semantic-colors` in CSS modules; never a hex literal (`docs/CSS_COLOR_SYSTEM.md`).
- **Points:** a LaserPoint is `[x y r g b]`, x and y in -1..1, colours in 0..1. The output driver converts them for the wire (`docs/OUTPUT_DRIVERS.md` §2).
- **Comments** say why, not what. No section-header or history comments in new code. When behaviour changes, fix or delete the comments and docstrings about it in the same commit. A workaround names its cause and a plan or finding id, or the cause gets fixed; CI fails a TODO, FIXME, XXX, HACK, "workaround" or "for now" comment in `src/` that cites no plan or finding id. In old, comment-heavy files this rule overrides "match the surrounding comment density".
- **File names:** the namespace `laser-show.css.grid-cells` is `src/laser_show/css/grid_cells.clj`.

## Development Commands

`<platform>` is `win`, `mac` (Intel), `mac-arm` (Apple silicon) or `linux`: the machine you're on. Always add one: without it the JavaFX version differs from the one the app ships with.

```bash
clj -M:<platform>:dev:laser-show      # the full app, which scans the network and opens devices: ask first
clj -M:kondo --lint src test --parallel --fail-level warning   # lint, as CI runs it
clj -M:<platform>:reflection          # reflection check

clj -M:<platform>:test                # unit tests (no TestFX, no ^:timing tests)
clj -M:<platform>:test -n laser-show.events.grid-handlers-test   # one namespace
clj -M:<platform>:test history        # tests whose ns/name contains "history"
clj -M:<platform>:test-integration    # integration tests (test/integration)
clj -M:<platform>:test-timing         # ^:timing and ^:performance tests only (see Parallel agents)

# TestFX UI tests, headless: no windows, no mouse movement, no display needed
clj -M:test-ui:<platform>:test-ui-headless --list      # list them
clj -M:test-ui:<platform>:test-ui-headless tap-tempo   # by part of a name
clj -M:test-ui:<platform>:test-ui-headless -n laser-show.ui-test.toolbar-test   # one namespace
clj -M:test-ui:<platform>:test-ui-headless -i :os-specific   # only the ^:os-specific tests
clj -M:test-ui:<platform>:test-ui-headless             # the whole suite (see Parallel agents)
```

Drop `:test-ui-headless` to watch a UI test in real windows: it takes over the mouse and keyboard, and the OS may need to grant the terminal permission to do that.

**Type hints:** in `idn/`, `backend/`, `output/`, `animation/`, `routing/`, `services/` and `views/components/preview.clj`, type-hint all interop. Never raise the reflection baseline (`test-resources/reflection-baseline.edn`): hint the call, and lower the baseline in the same commit as the fix (the check fails on a file under its count too).

## Testing

- **UI changes** (views, UI event handlers, subscriptions, state the UI uses, CSS, the app's lifecycle) keep the headless TestFX suite green. While you work, run the smallest UI test namespace or var and the related unit tests (`targeted-ui-testing` skill), not the whole suite after each edit. CI runs the full matrix after each push to master (see Merging); `.github/workflows/build-and-test.yml` says which suites run on which OS, and when. A test whose outcome can differ by OS (shortcuts, the clipboard, drag and drop, menus, files, window sizes) gets `^:os-specific`, so every OS runs it on each push (`targeted-ui-testing` skill). A red run gets looked at, not re-run.
- Every new workflow, dialog, navigation path or interaction that could regress gets a TestFX test, and every new control a stable `:id`. Wrap each state assertion after an interaction in `ui/wait-for!`. Keep hardware, discovery, MIDI, OSC, Link and gamepad services off or mocked. A failing UI test saves `test-results/<ns>/<test>.png`.
- **Seeded walks and properties:** a fixed default seed; `<AREA>_FUZZ_SEED=<n>` runs one seed and `<AREA>_FUZZ_SEEDS=<n>` seeds 1 to n; a failure prints the seed and its input, shrunk with `laser-show.test-support.walk/shrink`. A hand sweep of 200 seeds before merging catches what the default seeds miss. Examples: `test/laser_show/vibes/engine_fuzz_test.clj`, `test/laser_show/animation/registry_property_test.clj`.
- **Output lifecycle:** a change to `backend/output_runtime.clj`, the streaming engine or the driver contract (C-1…C-11 in `docs/OUTPUT_DRIVERS.md`) adds its step or fault to `laser-show.backend.output-runtime-walk-test` and runs `OUTPUT_WALK_SEEDS=200 clj -M:<platform>:test -n laser-show.backend.output-runtime-walk-test` (it takes many minutes: run it in the background) before merging.
- **Speed claims:** a claim of faster code, less garbage or no allocation quotes the allocation scorecard before and after (`clj -M:<platform>:test scorecard`: bytes per call with escape analysis off), or a probe naming the machine and its load, or says *unverified*. Lower a baseline in the commit that claims the gain; raising one needs a reason in the commit.
- **Frames:** a change to `animation/`, `routing/`, `services/frame_service.clj` or an effect looks at a frame contact sheet before and after (`laser-show.test-support.contact-sheet`; see the `targeted-ui-testing` skill), and the as-built note names both.

## Plans, Branches and Merging

- **Plans:** read `.agents/rules/planning-guide.md` before you plan; not every agent harness loads it by itself. It decides how much plan a change needs, and how a plan is written.
- A plan's live copy lives on its branch, never untracked on master.
- **Merging:** no PRs. Whoever integrates reviews the branch's whole diff (read-only reviewers can fan out by area) and fixes what the review finds, merges master into the branch and resolves any conflicts there, and runs the full suites once on that tree. Then they merge it into master with `git merge --no-ff` and push. CI runs on the push; a red run on master gets fixed there before anything else lands.

## Parallel Agents

- Read-only work (reviews, research, plan surveys) fans out freely, as `/review-plan` does.
- Implementation fans out only after the plan's open decisions are answered. Split lanes by the files and interfaces each one owns. A lane runs its focused tests on every commit, never the full UI suite.
- One owner integrates: merges the lanes, fixes what breaks where they meet, and runs the full unit and UI suites once on the merged tree. `^:timing` tests and performance numbers wait until no lane is running.
- One long-lived agent, alone on the machine, does profiling, flaky or timing tests, live acceptance with plorer, and any phase whose steps share one function or state shape.
- Name new test helpers uniquely per lane: two lanes' same-named private helpers merge cleanly and one silently replaces the other (kondo's `:redefined-var` is an error).
- Keep worktrees out of the temp folder, which gets wiped, and remove them once their branch is merged.

## Safety Stage: Ask First

The safety stage decides where light may go and what reaches the wire. Stay bold elsewhere on the output path; here:
- **Files:** `animation/safety.clj`, `idn/frame_rules.clj`, `events/safety_guard.clj`, `guard-safety`, `projector-frame` and the test pattern's brightness clamp in `engine-inputs` in `backend/multi_engine.clj`, `min-brightness`, `max-brightness` and `clamp-brightness` in `animation/test_pattern.clj`, the sanitize call in `backend/streaming_engine.clj`, and their tests.
- **Invariants:** the safety zone is the last stage, every driver gets sanitized frames, and a failure goes dark.
- **Free:** tightening, new tests, and refactors that leave the safety assertions alone.
- **Needs the owner's yes:** a limit's value (the scan-rate bounds, the test pattern's 50 % ceiling, `edge-dwell`); a safety test's expected value, tolerance or seed count; deleting a safety test; moving a stage; anything that lets light reach somewhere new.
- When a safety test fails: fix the code, or stop and report.
- An approved change carries a `Safety-reviewed: <reason>` commit trailer (CI warns without one).

## Outside Oracles

Files in `test-resources/idn-reference/` and the literals in `laser-show.idn.reference-test` come from outside this repo. Don't edit, regenerate or loosen them to make a test pass: stop and report the mismatch. So does the decoder the IDN tests check our encoder against: [idn-mock-receiver](https://github.com/zbear0808/idn-mock-receiver), pinned to one commit in `deps.edn`; a failing test is not a reason to move the pin or change the library. A deliberate change to any of them carries an `Oracle-change: <reason>` commit trailer (CI fails without one).

## REPL and the Live App

- Evaluate in the app's nREPL with the `app-repl` skill, and drive the UI with the `plorer` skill.
- Default to a REPL you started, in test mode: `(laser-show.app/start-test!)` mounts the UI with no network scan, MIDI, OSC, gamepad, Link or show clock (start the clock with `laser-show.services.show-clock/start!`), and `laser-show.app/test-mode?` is true until `start!` or `stop!`. Ask before using the owner's REPL, and before `start!` or `(start)`: they scan the network and open devices.
- To see what reaches the lasers, use `laser-show.output-watch/watch!` (loopback, bounded, test mode only; the `app-repl` skill shows how) rather than a hand-made receiver.
- In a `:dev` REPL, `(help :label)` lists a cljfx type's props.

## Skills and Commands

- `app-repl` (`.agents/skills/app-repl/`): start or reuse the app's nREPL, evaluate forms, read state, dispatch events.
- `plorer`: inspect and drive the live UI: find controls, click, type, wait for results, take screenshots.
- `targeted-ui-testing`: which UI tests to run while working, how to write them, and the frame contact sheet.
- `next-plan`: survey `plans/` and recommend the next plan, phase or step.
- `/review-plan` (`.opencode/commands/`): parallel read-only reviews of the codebase, merged into one improvement plan.
- `/doc-audit`: run the docs test, then check what it can't (this file's directory table, harness files that disagree, plan status headers).

## Key Documentation
- `docs/CLJFX_STATE_MANAGEMENT.md`: context vs atoms, subscriptions, where state lives
- `docs/STALE_CLOSURES.md`: the cljfx stale-closure pitfall and its fixes
- `docs/OUTPUT_DRIVERS.md`: the output driver contract (C-1…C-11), LSPS, add-on jars
- `docs/CSS_COLOR_SYSTEM.md`: the theme's colours and their accessors
- `docs/PROFILING.md`: the frame profiler, clj-async-profiler and JFR
