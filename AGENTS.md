# Laser Show: agent instructions

Clojure 1.12 desktop app that drives laser projectors over ILDA Digital Network (IDN, UDP) and add-on output drivers. The UI is **cljfx** (functional JavaFX) with a re-frame-like event loop. This file is an index: one line per rule, with the detail in the doc or skill it names.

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
| `profiling/` | Frame profiler, JFR and clj-async-profiler wrappers (`docs/PROFILING.md`) |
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
- **Comments** say why, not what. No section-header or history comments in new code. When behaviour changes, fix or delete the comments and docstrings about it in the same commit. A workaround names its cause and a plan or finding id, or the cause gets fixed; CI fails a TODO, FIXME, XXX, HACK, "workaround" or "for now" comment in `src/` that names neither. In old, comment-heavy files this rule overrides "match the surrounding comment density".
- **File names:** the namespace `laser-show.css.grid-cells` is `src/laser_show/css/grid_cells.clj`.

## Development Commands

`<platform>` is `win`, `mac`, `mac-arm` or `linux`. Always add one: without it the JavaFX version differs from the one the app ships with.

```bash
clj -M:<platform>:dev:laser-show      # the app (Calva's jack-in adds :repl and runs (start))
clj -M:kondo --lint src test --parallel --fail-level warning   # lint, as CI runs it
clj -M:<platform>:reflection          # reflection check, about 15 s

clj -M:<platform>:test                # unit tests (no TestFX, no ^:timing tests)
clj -M:<platform>:test -n laser-show.events.grid-handlers-test   # one namespace
clj -M:<platform>:test history        # tests whose ns/name contains "history"

# TestFX UI tests, headless: no windows, no mouse movement, no display needed
clj -M:test-ui:<platform>:test-ui-headless --list      # list them
clj -M:test-ui:<platform>:test-ui-headless tap-tempo   # by part of a name
clj -M:test-ui:<platform>:test-ui-headless -n laser-show.ui-test.toolbar-test   # one namespace
clj -M:test-ui:<platform>:test-ui-headless             # the whole suite (see Parallel agents)
```

Drop `:test-ui-headless` to watch a UI test in real windows: it moves the mouse, and on macOS the terminal needs Accessibility permission.

**Type hints:** in `idn/`, `backend/`, `output/`, `animation/`, `routing/`, `services/` and `views/components/preview.clj`, type-hint all interop. Never raise the reflection baseline (`test-resources/reflection-baseline.edn`): hint the call.

### UI Regression Requirement

Any change to `src/laser_show/views/`, UI event handlers, subscriptions, state
used by the UI, CSS, or application lifecycle must preserve the headless
TestFX suite. It uses JavaFX's built-in headless platform
(`-Dglass.platform=headless`), so it behaves the same locally and in GitHub
Actions (Linux, macOS, Windows jobs). During development, first run the smallest
relevant UI test namespace or test var, along with related unit tests. Do not
rerun the complete TestFX suite after every edit when a focused test can cover
the change. Before considering UI work complete, after focused checks pass:

1. Run the relevant unit tests.
2. Run `clj -M:test-ui:win:test-ui-headless` (or your platform alias).
3. Run `clj -M:win:test` (or your platform alias) for the complete unit suite.
4. Ensure the GitHub Actions headless UI test jobs pass.

Wrap every state assertion after an interaction in `ui/wait-for!`.
On failure, a screenshot is saved to `test-results/<ns>/<test>.png`.

New interactive controls should have stable JavaFX `:id` values so they can be
queried by CSS selectors. Add or update a TestFX regression test for every
new user workflow, dialog, navigation path, or interaction whose behavior
could regress. Keep hardware, network discovery, MIDI, OSC, Link, and gamepad
services disabled or mocked in UI tests.

### REPL Utilities (in `user` namespace)
```clojure
(start)           ; Start app
(stop)            ; Stop app
(watch-styles!)   ; CSS hot-reload
(help :label)     ; cljfx component docs
```

## Key Documentation
- `docs/CLJFX_STATE_MANAGEMENT.md` - Context vs atoms, subscription patterns
- `docs/STALE_CLOSURES.md` - Common cljfx pitfall and solutions
- `docs/CSS_COLOR_SYSTEM.md` - Theme architecture
- `docs/PROFILING.md` - clj-async-profiler and JFR usage
