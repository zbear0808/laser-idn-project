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

- **Held shows have the limit too**, not only cues. Effect cells had it at first; the fix round took them out.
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

## Fix round (review R3)

| Finding | What changed |
|---|---|
| 1 | On macOS `app/start!` lists the MIDI inputs once on the FX thread (`events.effects.async`), asked for before the rig and the add-ons load, and waits up to 2 s for it before `:input/sync`. A throw or a timeout is logged and the worker carries on. Other systems and test mode don't do it |
| 2 | A While-held effect cell has no limit; its release and a pulled input still end it. Pinned with the Master and an Intensity |
| 5 | `[:backend :input :midi :pulled-devices]`: a pulled input keeps a row ("Unplugged: connects when it is back", or "Couldn't open it: trying again") whose Disconnect stops the wait, and Disconnect All does too. A failed reconnection is logged once. A waited-for input stays in the saved list when another one is connected or disconnected (part of 05 #15) |
| 6 | "A1 was held for 60 s: switched off", a warning notice, only when something went off |
| 3 | Was already fixed on the base |

**Nothing earlier in `start!` touches MIDI:** `javax.sound.midi` is used only by `input/midi.clj`, through `list-devices` and an open; the audio inputs (`input/ltc.clj`) are listed by the same worker, on request. An add-on jar could call it, so the listing is asked for before they load.

**Probe, the real `start!` on this Mac** (JDK 25.0.5, native JavaFX, a virtual CoreMIDI source; the app's files in temp folders, no window, the scan, Link, gamepad and show clock stood in, and only the virtual source opened):

| First listing | Source removed | Source back |
|---|---|---|
| On the worker, as before | not noticed in 12 s | – |
| On the FX thread, as now | noticed after 4.0 s, port closed | connected again after 3.0 s |

**Red runs:** with the FX listing off, both new start tests failed (the threads were `input-devices` only). For the rest, 15 failures in 5 namespaces before the change.

**Green:** the runs are in the commit's body.

**Limits**
- The start doesn't wait for a hung MIDI system, but the FX thread is inside that call, so the window would stay frozen until it returns. A run loop pumped on the worker before each listing (`CFRunLoopRunInMode`, which R3's probe showed works) would avoid that; it needs a native call through FFM.
- Nit 4: inputs are compared by name. Pulling one of two with the same name, or a pull and replug between two checks, isn't noticed. Both are in H31.
- A real cable and Windows are *unverified* (H31).
