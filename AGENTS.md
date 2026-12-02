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

### State Management Pattern
- **UI reads**: Subscribe through the component's supplied `:fx/context`: `fx/sub-val` for cheap lookups, `fx/sub-ctx` for derived values. Child components get their own context. See [Reactive state in this app](docs/CLJFX_STATE_MANAGEMENT.md#reactive-state-in-this-app).
- **Backend reads**: Use `state/get-raw-state` with extractors (thread-safe, no memoization)
- **Writes**: Only through events: a handler returns `{:state new-state}` and the event pipeline writes it on the event thread. Never call `state/swap-state!`, `assoc-in-state!` or `reset-state!` directly: while an app runs they throw off the event thread (dev mode, tests) or log an ERROR (production), and kondo flags them in `src/`. From another thread, dispatch an event. Tests and the REPL use `events/write-state!` and `events/flush!` (see `docs/CLJFX_STATE_MANAGEMENT.md`)
- **Vibe presses are pure events** (`:vibe/press`, `:vibe/release`, handled by `vibes/engine.clj`); **faders never go through the agent**: a CC goes to the input store, and the render derives each fader from it every tick

```clojure
;; UI component pattern
(defn my-component [{:keys [fx/context]}]
  (let [bpm (fx/sub-ctx context subs/bpm)]  ; Memoized subscription
    {:fx/type :label :text (str bpm " BPM")}))

;; Event handler pattern (pure function)
(defn handle [{:keys [state] :as event}]
  {:state (assoc-in state [:timing :bpm] 120.0)})  ; Return effects map
```

### Event Routing
Events use namespaced keywords routed by domain in `events/handlers.clj`:
```clojure
{:event/type :grid/trigger-cell :col 0 :row 0}  ; → grid handler
{:event/type :timing/set-bpm :bpm 140.0}        ; → timing handler
```

## Critical Conventions

### Avoid Stale Closures (see `docs/STALE_CLOSURES.md`)
Prefer event maps carrying a stable target ID and typed input. The handler reads current `:state`; a queued map can carry a stale value just like a closure. A native handler installed once on a retargetable node can read the current ID from declarative `:user-data` when the event arrives:
```clojure
;; ❌ BAD - stale closure
:on-created (fn [node] (.setOnKeyPressed node (fn [_] (do-something items))))

;; ✅ GOOD - dispatch event
:on-key-pressed {:event/type :my/action}
```

### CSS Colors
Use accessor functions from `laser-show.css.core`, never hardcode hex values:
```clojure
(require '[laser-show.css.core :as css])
(css/bg-primary)     ; => "#1E1E1E"
(css/text-primary)   ; => "#E0E0E0"
```

### Animation Types
LaserPoint is `[x y r g b]` vector with **normalized values** (-1.0 to 1.0 for coords, 0.0 to 1.0 for colors). Conversion to hardware format happens at IDN output stage.

## Development Commands

### Running the App
```bash
# Windows (add :mac or :linux for other platforms)
clj -M:win:dev:laser-show

# VS Code + Calva: Jack-in auto-selects correct aliases and runs (start)
```

### Testing
```bash
clj -M:win:test  # unit tests; use :mac/:mac-arm/:linux on other platforms. Coverage is incomplete
clj -M:win:test -n laser-show.events.grid-handlers-test  # one unit test namespace

clj -M:win:test history  # unit tests whose ns/name contains "history"

# TestFX UI tests. Headless by default: no windows, no mouse movement, no
# display needed (any OS, incl. CI). Run only what you need:
clj -M:test-ui:win:test-ui-headless --list                              # list UI tests
clj -M:test-ui:win:test-ui-headless tap-tempo                           # tests matching a name
clj -M:test-ui:win:test-ui-headless -n laser-show.ui-test.toolbar-test  # one feature namespace
clj -M:test-ui:win:test-ui-headless                                     # whole UI suite

# Visible mode (drop :test-ui-headless) shows real windows and moves the mouse.
# On macOS it needs Accessibility permission for the terminal/IDE.
clj -M:test-ui:win tap-tempo
```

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

Use `KeyCode/SHORTCUT` (not `CONTROL`) for shortcut modifier clicks in UI
tests, and wrap every state assertion after an interaction in `ui/wait-for!`.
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

## File Naming
- Clojure: `kebab-case` namespaces → `snake_case` filenames
- Example: `laser-show.css.grid-cells` → `css/grid_cells.clj`

## Key Documentation
- `docs/CLJFX_STATE_MANAGEMENT.md` - Context vs atoms, subscription patterns
- `docs/STALE_CLOSURES.md` - Common cljfx pitfall and solutions
- `docs/CSS_COLOR_SYSTEM.md` - Theme architecture
- `docs/PROFILING.md` - clj-async-profiler and JFR usage
