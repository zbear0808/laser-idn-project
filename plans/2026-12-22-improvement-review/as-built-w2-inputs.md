# As built: wave 2, inputs lane (1.9, 1.17)

## 1.9 · Contract: three new keys in settings.edn

Written before the code. Defaults shown; each is this computer's, never a show's.

```clojure
{:link {:auto-connect? true   ; connect to Carabiner at start
        :sync-enabled? false  ; Sync BPM from Link
        :beat-sync? true      ; Align beats with Link
        :latency-ms 0}        ; whole ms, -500 to 500
 :gamepad {:enabled? true}
 :keyboard {:enabled? true}}
```

- A change in Settings (or the toolbar's Link button, for `:sync-enabled?`) writes the live switch and the saved one, and so settings.edn.
- `app/load-settings` applies the saved values to the live switches before the app's state is made, so before the window, the gamepad poller and Link's auto-connect. `:auto-connect? false`: no `:link/connect` at start.
- **Bad values:** a latency that isn't a finite number is 0, one out of range is clamped. A switch that isn't true or false is its default. A key that isn't a map is its default.
- **Not saved:** Link on or off itself (`:link-enabled?`), the connection, the peers and Link's tempo. Link starts off, as before; Sync BPM then holds as soon as it is turned on.
- **Pinned by:** `settings-file-test/link-gamepad-and-keyboard-settings-contract-test`.

## Commits

| Commit | Item |
|---|---|
| `3ea66ed8` | Improvement review 1.9: the contract for Link, gamepad and keyboard in settings.edn |
| `8effa14c` | Save Link's, the gamepad's and the keyboard's settings, and apply them at start |
| `7a831fd0` | Switch a While-held cell off after 60 s, whatever holds it |
| `d21f5d23` | Notice a MIDI input that was pulled out, and let go of what it held |

Both findings still held at the base (`34dec829`), except two of finding 5's three paths: a changed channel filter and OSC mappings already retired their holds. Each commit body records its red run.

## 1.17 · How it works

- **The limit** is `[:config :vibes :settings :max-hold-secs]` (60), as for the vibe keys. `triggers.bindings/hold` stamps a While-held press with `:at`, and a cue's with the `:run` it starts. The show clock keeps the tick that first saw each hold (`watchdog/held-since`), so a wall clock that steps changes nothing. At the limit `:trigger/expire` ends the hold as its release would.
- **The run guard:** if the release was lost, and a click stopped the cue and started it again, the old hold ends without stopping the new run.
- **The pulled input:** every 3 s while a MIDI input is connected, the device worker lists the inputs. A missing one is closed and `:input/midi-plugged` retires that input's keys only (`:trigger/retire` takes a `:device`). A failed listing changes nothing.
- **Trigger walk:** I-7 (no While-held activation outlives the limit on the show clock), a count of holds that ended so, and two steps, a MIDI input pulled and back.

## Decisions and deviations

- **Effect cells and held shows have the limit too**, not only cues: 05 M2 says "While-held cells", and a lost release is the same fault. They have no run, so an effect cell clicked off and on again inside the 60 s still goes off at the limit.
- **A pulled input reconnects when it is back.** Not in the brief. Closing it would otherwise leave a controller dead after a cable is knocked, where the open port may have come back by itself.
- **Files outside the lane's list:** `events/handlers/triggers.clj`, `events/handlers/grid.clj` and `triggers/bindings.clj` hold the activations, and `vibe-step` in `services/show_clock.clj` (clips owns `services/`) asks the watchdog. The last is three changed lines and one new one.
- **1.9 applies in `persistent/apply-settings`**, not in `:input/sync`: that way the poller, the window and auto-connect never see a default first.

## Checks

- Focused unit namespaces, by name (1,718 tests, 37,202 assertions): green. Trigger walk on seeds 1 to 12: green.
- Headless UI: keyboard triggers, settings, app lifecycle and trigger editor (60 tests), and the pad and held tests (19): green.
- kondo on `src test scripts`: clean. Reflection: at its baseline.
- **Allocation scorecard** (bytes a tick, no key down), base then branch: `tick` 437,702 and 437,854; `tick-show-plain` 142,751 and 142,903. That is 152 bytes more. No timings were taken.
- Deslop pass: nothing to change.

## Left

- Manual check H31: whether macOS and Windows drop a pulled input from Java's list, and whether listing every 3 s disturbs MIDI. *Unverified.*
- The 200-seed trigger walk is the integrator's.
- 05 #15 is as it was: connecting or disconnecting another input while one is out saves the list without it.
