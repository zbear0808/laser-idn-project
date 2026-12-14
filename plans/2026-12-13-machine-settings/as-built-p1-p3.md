# Machine settings P1–P3: as built

**Branch:** `machine-settings/p1-p3` (worktree `../laser-idn-worktrees/machine-settings-p1p3`), from master `be9706c8`. One lane built all three phases, in the plan's order P1, P3, P2. Not merged.

## Commits

| Commit | Phase | What |
|---|---|---|
| `6909788b` | P1 | NEW `common.app-dirs` (`platform`, `dirs`, `app-dir`, `logs-dir`, `shows-dir`, `app-file`); the rig, recent.edn, add-ons and debug output move to the app folder, the choosers start in `Documents/LaserShow`; isolation adds `laser-show.app-dir`; README "Where your files are", OUTPUT_DRIVERS §4.5 |
| `4a5a1ae9` | P3 | `:device` on every MIDI event, in `bindings/lookup-key`, learn, activations, `[:midi device ch cc]` store keys, the labels; the trigger walk plays two named inputs |
| `1a05252b` | P2 pin | `persistent-test/show-config-keys-pin-test`, green on today's code (the "before" set) |
| `88ece5c6` | docs | the P1/P3 docstrings cut to comments-test's line limits (they failed `short-docstrings`) |
| `7ae2205d` | P2 | the two `[:config]` rows, NEW `state.settings-file`, NEW `events.handlers.settings-autosave` (the middleware and `:settings/write-failed`), the `:settings/write` effect, start reads settings.edn, Exit writes the window size, New/Open send no device sync, `:grid`/`:idn` deleted, the default show and rig-shows fixtures written again; the pin moved to the "after" set |

## Tests run (focused, mac-arm; never the full suites)

Red first, each recorded in its commit body:
- P1: `common.app-dirs-test` could not load (no namespace).
- P3: `triggers.bindings-test/two-controllers-one-channel-test` (both pads gave `{:source :midi :channel 0 :note 36}`), `input.midi-test/handler-events-name-their-input-test`, `events.handlers.input-test` learn and fader tests, `trigger-bank-test/binding-label-names-the-controller-test`, `input-mapper-test` (no `device-store-key`).
- P2 (src stashed): settings-file, settings-autosave, controller-setup, persistent and app-startup tests could not load; history, document-paths and menu-file-handlers tests failed 39 assertions.

Green at `7ae2205d`:
- unit: app-dirs, rig-store, addons, save-state-debug, rig-file-status, isolation, recent-file, midi, bindings, trigger-bank, input-mapper, input handlers, store, learn, router, trigger-walk (default seeds), triggers, grid-trigger, show-lock, history-handlers, vibes handlers, identify-input, subs, faders, show-clock, settings-file, settings-autosave, controller-setup, history, document-paths, persistent, menu-file-handlers, app-startup, ui-handlers, rig-autosave, open-sweep, djlink-handlers, timecode-handlers, core, open-recent, menu-system, rig-shows, keyframes, show-time, output-sync, projector, recording, rig, shows, recording-walk, takes-pin, vibes engine, show-clock-replay, frame-service, offline-render, comments, docs.
- UI headless: addons-settings, learn-controls, settings (with the NEW `machine-settings-never-mark-the-show-unsaved-test`), window-size, app-lifecycle, menu-bar, djlink-settings, main-window, rig-report, transform-clamp.
- kondo (`src test scripts`, and `dev`): 0 warnings. Reflection check: passed, baseline unchanged.

Left for the integrator: `TRIGGER_FUZZ_SEEDS=200 clj -M:<platform>:test -n laser-show.events.trigger-walk-test`, the full unit and UI suites, CI.

## Deviations, and why

- **`addons/current-platform` is deleted**, not kept as a wrapper: its callers (`addons/load-all!`, `events/core.clj`'s folder opener) call `app-dirs/platform`, and its test moved to `app-dirs-test/platform-test`. `plans/2026-12-13-first-light/00-plan.md` still cites `addons/current-platform` (`:129`, `:149`, `:273`): it should read `app-dirs/platform`.
- **`settings-file/read-file` gives `{:doc :status}`** (`:missing`, `:ok`, `:unreadable`), not a bare map, so the start can show contract §3's notice (`settings-file/unreadable-text`, joined into the rig's startup notice).
- **A machine key of the wrong kind is its default.** `replace-at-path`'s `:keys` branch with `:merge-defaults?` gives the default when the default is a map and the loaded value isn't (`{:midi 5}`, a show's `:pattern-pads "x"`), where the old whole-row merge kept the bad value. `apply-settings` keeps `:grid-split` only when finite in 0..1, and `with-saved-window-size` (now private) the size, so a bad window can't reach the stage.
- **A device result saves the machine's setting whatever show is open**: `input.clj`'s `saving`/`with-saved` lost their `for-document`/`same-document?` check, because the setting is no longer the show's. `controller-setup-test/a-result-after-new-or-open-still-saves-the-machine-setting-test` replaces the old "saves nothing into the new show". `input/devices.clj` still passes a request's `:document-id` through (its own test pins that); nothing sets it on a device request now.
- **Exit's effects are an `array-map`** (`:settings/write` then `:system/exit`), so the write runs before the app goes; `exit-writes-the-window-size-test` pins the order.
- **`a-filled-show-round-trips-test` lost `[:config :timecode]`**: timecode is the machine's now, so it no longer round-trips through a show (the plan's "never changes" pin held one machine key).
- **`learn-controls-test`** gives its own events a `:device` (`lc-note`); `ui-test.fixtures/note` stays device-less, so the vibes, perform and zone-patterns UI tests' hand-written keys still match. Its docstring says so.
- **The trigger walk's second input** ("Walk Keys") holds `:c60` and a new `:k60` on Walk Pad's channel and note; `:midi-disconnect` disconnects Walk Pad only, so Walk Keys' keys retire with every MIDI key, as the plan keeps.
- `fader-label` reads `[:midi device ch cc]` as "APC40 mkII · Ch 1 CC 7" (the plan named only `binding-label`).
- `docs/CLJFX_STATE_MANAGEMENT.md` § Opening a show: "Machine settings stay" replaces "The setup in use".

## What's left

- **diag lane:** after its merge, delete `persistent/default-log-dir` and the `laser-show.log-dir` property (and its isolation row); its callers call `app-dirs/logs-dir`, which is test-only until then (`clj -M:callgraph dead` lists it).
- **safety lane** (owns `plans/2026-11-25-manual-checks.md`): plan §9's row, Windows with Documents redirected to OneDrive: check where the choosers start and that `%LOCALAPPDATA%\LaserShow` holds rig.edn, recent.edn, settings.edn and addons.
- `settings-file/write!` and `recent-file/write!` are the same five lines (header, serialize, `rig-store/write-text!`, `{:at}`/`{:error}`), as the plan asked ("the recent-file shape"); one helper is a later refactor.
- `[:settings-file :error]` is set by a failed write and never cleared by a good one; nothing reads it yet.
- The owner's own files: move `~/LaserShowProjects/rig.edn` and `recent.edn` into the app folder by hand (plan, Start here).
