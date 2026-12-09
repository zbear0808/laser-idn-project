# As built: consolidation2/input-state (wave 3)

**Branch:** `consolidation2/input-state`, base `086de549`. **Brief:** `brief-wave3.md`, lane `input-state`: D2 / tech-debt/08 § 1.5's deletions and consolidation 04 #3's setters; F-2 ★ (the controller setup kept with the show, and the window size).

## Commits

| Commit | What |
|---|---|
| `44593116` | Link: `enable-sync`/`disable-sync` inlined as the handler's own `assoc` (`events/handlers/timing.clj`, the only caller); `carabiner-connected?`, `link-enabled?`, `sync-enabled?`, `initial-state` and link-test's five tests of them deleted |
| `2fc44fba` | MIDI `enable`, `disable`, `set-channel-filter`, `connected-devices`, `initial-state` (with `:note-mappings`/`:cc-mappings`); OSC `server-running?`, `remove-address-mapping`, `set-mappings`, `load-default-mappings`, `initial-state`. Each handler does its own `assoc` |
| `8de65fb7` | **The pin** (tier 2, saved files), green on the old code: `controller_setup/pre-f2-show.edn`, an old show with the slots every build before F-2 saved; it opens clean, with its bindings, changing nothing in the setup in use; a show's three slots come back as saved at the next start |
| `2111f25f` | Device worker: `:midi/connect` takes `:device-names`; a request's `:save?` comes back with its result. (Its `:only?`, which closed every input not named, went in the fix round.) |
| `cb3522e7` | F-2 itself (below) |
| `e415edff` | The window's size: Save writes the size it has now; the next start opens at it |
| `79a3885a` | README's input section; tech-debt/08's decision 4 and § 1.5 marked done |
| `c575e2cb` | deslop: one `osc-start`/`osc-stop` for Settings and `:input/sync` |

## Fix round (review-w3-input-state.md)

After merging `consolidation2/integration` (`df85a1fb`, which has Open's `:input/sync`, `15ae89f3`):

- `1b73d32c` fixes S1–S4, N1 and N4:
  - **S1:** a show whose `[:config :window]` isn't a map opens again, with the size in use.
  - **S2:** `mapping?` checks `map?` before it reads the fields.
  - **S3:** the operator's device requests are stamped with `h/for-document`. The worker echoes `:document-id`, and a result after a New or an Open updates only the status.
  - **S4:** `:input/sync` never disconnects or stops anything, and the worker's `:only?` goes.
  - **N1:** the start opens the window at least 400×300.
  - **N4:** 08's doubled blank line.
- **Red first:** 13 failures and 2 errors in `controller-setup-test`, `devices-test` and `open-sweep-test`.
- **Green:**
  - unit: `controller-setup-test`, `devices-test`, `open-sweep-test`, `input-test`, `persistent-test`, `app-startup-test`, `menu-file-handlers-test`, `zone-shows-test`, `migration-test`, `history-test`, `legacy-shows-test`, `osc-test`, `ui-handlers-test`, `comments-test`;
  - UI, headless: `settings-test`, `window-size-test`;
  - `TRIGGER_FUZZ_SEEDS=200` on `trigger-walk-test`: 0 failures;
  - kondo: 0 errors, 0 warnings.
- **Deslop:** nothing more to change.
- **Not done:** review N2 (the `:only?` it was about is gone; a saved name matched by substring only asks to connect again, which opens nothing) and N3 (the sync retires only when the MIDI switch goes off, before the worker answers, as Settings' switch does).
- **Still applied on Open:** the saved MIDI switch. A show saved with MIDI off turns it off when opened. That isn't a disconnect, but it does silence the controller.

## What F-2 does

- **Saved slots** (`state/domains.clj`): `[:config :midi] {:enabled? true :devices #{} :channel-filter nil}`, `[:config :osc] {:enabled? false :port 9000 :address-mappings {}}`. `default-osc-port` is 9000 now, the live default too, so the 8000/9000 mismatch is gone.
- **Writes:** each Settings change writes the live status and the slot together. The saved `:devices` are the inputs connected after the operator's Connect, Auto-Connect or Disconnect: those requests carry `:save?`, and only their results save.
- **`:input/sync`** (`events/handlers/input.clj`) applies the slots to the live setup: the switch, the filter, the port and the mappings. It connects the saved inputs that aren't connected yet and starts the server when the show has it on. It never disconnects an input or stops a running server: what the operator has running stays (the integrator's decision on review S4). It asks the worker for nothing when there is nothing to connect or start. Its results save nothing, so an input that is missing at start-up stays saved, and its "not found" notice shows. A saved value Settings couldn't have made is left out: a non-boolean switch, a port outside 1–65535, a channel outside 0–15, a mapping without valid numbers. `app/start!` sends it after `:djlink/sync`.
- **Open and New** (`persistent/with-setup-in-use`): a show with no setup of its own keeps the one in use. That covers every show saved before F-2 (no `:devices` or `:address-mappings` in the file) and the default show, which no longer ships the two slots (re-exported: `resources/default-show/project-metadata.edn`). So opening an old show, or File > New, changes nothing. Open and New keep the window's size too.
- **Window** (`views/root.clj`, `events/handlers/ui.clj`): `:on-width-changed`/`:on-height-changed` write `[:ui :window-size]`, a session key, outside full screen. `project-files` writes it as `[:config :window]`'s size. The stage still takes `[:config :window]`, the size it opened at, so nothing sets it back while the user drags, and a resize doesn't make the show unsaved. `app/startup-show` opens the window at the reopened show's saved size (`persistent/with-saved-window-size`, finite and positive only). `[:ui :window]`, which nothing read, is gone.

## Tests run (all green at `c575e2cb`)

- **Unit:** `laser-show.state.controller-setup-test` (NEW, 11 tests), `state.persistent-test`, `app-startup-test`, `state.migration-test`, `state.history-test`, `routing.legacy-shows-test`, `services.open-sweep-test`, `events.handlers.input-test`, `events.ui-handlers-test`, `events.trigger-walk-test`, `events.timing-handlers-link-test`, `input.devices-test`, `input.link-test`, `input.osc-test`, `comments-test`.
- **UI, headless:** `window-size-test` (NEW, `^:os-specific`), `settings-test`, `main-window-test`, `app-lifecycle-test`, `projectors-layout-test`, `menu-bar-test`, `grid-test`, `preview-test`, `streaming-status-test`: 0 failures.
- **Red runs:**
  - `controller-setup-test`'s new tests on `2fc44fba` plus the pin: 31 failures in 8 of 9 tests. The window-reader test was left out of that run because it doesn't compile without the fn.
  - `a-shows-inputs-connect-and-the-others-disconnect-test` on the old `devices.clj`: 5 failures (it became `a-shows-inputs-connect-and-the-others-stay-test` in the fix round).
  - `save-writes-the-window-size-now-test`: no handler.
  - `window-size-test` with the old `root.clj`: an error (`wait-for!` timed out).
- **open-sweep-test:** its fixture holds OSC mappings and a channel filter. Each bad value is also applied with `:input/sync`, and it checks that `:osc :address-mappings`, `:osc :port` and `:window :width` are swept.
- **kondo:** `src test scripts` gives 0 errors and 0 warnings. **Reflection:** passed, with no baseline change.

## Deviations

- **Files outside the brief's list, each the only place the change could go:**
  - `events/handlers/timing.clj:113`: the one caller of `enable-sync`/`disable-sync`.
  - `events/handlers/ui.clj`: `:ui/window-resized`, beside `:ui/set-grid-split`.
  - `resources/default-show/project-metadata.edn`: `default-show-round-trips-test` asks for a re-export after a domain change.
  - `README.md`: the input section.
  - No other lane owns these.
- **A resize doesn't mark the show unsaved.** The size goes with the next Save. The divider (`grid-split`) does mark it unsaved. I first wrote the size into `[:config :window]` after a debounce. That marked the show unsaved and broke `projectors-layout-test`'s "and the show isn't unsaved" check, so I replaced it with the session key.
- **New keeps the setup in use**, instead of the default show's (which would be MIDI on with nothing connected, and OSC off). The CDJ switch still resets on New, as before.
- **The keyboard and gamepad switches aren't saved.** IN-4 asks for them, but the brief names only the two slots, and saving them needs a new `[:config]` key in `history/prefs-config-keys`.

## Left

- Open sends `:input/sync` since `15ae89f3` (on integration, merged here). New needs nothing: it keeps the setup.
- **M4 step 4 isn't built:** an OSC binding learned through a default mapping doesn't also match by address. The saved mappings make this rarer.

## Requests done for other lanes (relayed by the integrator)

| Commit | For | What |
|---|---|---|
| `07f38d74` | file-menu | `[:recent :shows]` (runtime, never saved), and the `recent` domain's docstring names File > Open Recent |
| `90967491` | learn-controls | `action-name` names `:toggle-show` "show <title>" and `:stop-all` "Stop"; red first: `learning-over-a-show-or-stop-names-it-in-the-undo-label-test`, 2 failures |
| `21d10229` | misc | the `triggers` defstate goes. No saved file maps `:triggers`. `consolidation2/misc` and `/integration` have no `:triggers` reference; this branch still has misc's readers (`subs/trigger-definitions`, `bindings/definition-action`, two UI tests), which read a missing map as `{}`: `triggers-test`, `trigger-walk-test`, the persistent, history, core, open-sweep and controller-setup tests, and the headless `keyboard-trigger-test` and `settings-test` pass |

## Requests for other lanes

None open: Open's `:input/sync` landed on integration as `15ae89f3`.
