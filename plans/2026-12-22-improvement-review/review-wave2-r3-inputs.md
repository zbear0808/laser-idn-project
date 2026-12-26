# Review: wave 2, inputs lane (1.9, 1.17)

Read at `18b34c38` (`git diff 18b34c38^1...18b34c38`). No test suite was run. Three probes outside the repo: a virtual CoreMIDI source made and disposed while a JVM lists MIDI inputs, the same with the first listing on the FX thread, and the trigger handlers on a default show.

**Verdict: LAND AFTER FIXES** (1 and 2; 3 to 6 are nits).

## Findings

### 1. should-fix · On macOS a pulled MIDI input is never noticed · *Ran*

`src/laser_show/input/devices.clj:124-138` (`check-plugs!`), `:139-151` (`watch-plugs!`); `README.md:165`

- **What:** Java's macOS list of inputs changes only when a CoreMIDI notification arrives. From the probes, it arrives on the run loop of the thread that made the process's first MIDI call. Here that is the `input-devices` worker, which has no run loop, so `midi/list-devices` returns its first answer for the life of the app.
- **Probe** (JDK 25.0.5, Apple silicon; a virtual source listed once a second from a plain thread named `input-devices`, opened by the JVM):

  | First MIDI call | After the source was disposed | After it came back |
  |---|---|---|
  | On the worker, as now | Still listed 4+ s later, `isOpen` true; a fresh JVM and native CoreMIDI both saw 0 | Not tried |
  | On the worker, with `CFRunLoopRunInMode` called before each listing | Gone at the next listing | Listed, as a new device object |
  | On the JavaFX Application Thread, later ones on the worker | Gone within about 1 s | Listed, as a new device object |

- **Why it matters:** on macOS half of 1.17 does nothing: no notice, no early let-go, no reconnection. Only the 60 s limit ends the hold. Vibe roles wait for their own watchdog, as before. The README says it works. An input plugged in after the first listing isn't found by Refresh either; that part is older than this lane.
- **Why the tests pass:** `devices_test.clj` replaces `midi/list-devices` with an atom.
- **Fix:** make the first MIDI listing of the process on the FX thread, before `:input/sync` and before any Refresh or Connect (from `app/start!`, not `start-test!`). Keep every later one on the worker. That one call blocks the FX thread for one listing; its cost wasn't measured. If it isn't fixed before landing, the README and H31 must say macOS has only the 60 s limit.
- **Limits of the probe:** a virtual source, not a USB cable. H31 still has to confirm a real one, and Windows is *unverified*.

### 2. should-fix, owner's question · The limit also ends While-held effects, which can make more light with nobody touching anything · *Ran*

`src/laser_show/triggers/bindings.clj:50-54` (`while-held?` includes `:trigger-effect`), `events/handlers/triggers.clj:198-206` (`handle-expire`), `events/handlers/effects.clj:41-45`

- **What:** at 60 s an effect cell is switched off. If it dims (an Intensity, a strobe's dark part, the Master), the picture gets brighter while the operator still holds the key.
- **Probe:** default show, two keys bound to the Master's cell as While held. H pressed at 0 s, J at 30 s. At 60 s H's report switched the Master off (`:active?` true to false) with J still held. With its cell off the Master fader dims nothing, so a show at 20 % would go to full (*Read*: no frame was rendered).
- **On a normal release?** The same switch-off happens: a release sends `:active? false`, whatever the cell was before the press and whoever else holds it. What's new is that it comes by itself, at a moment nobody chose. A click is already refused on the Master for this reason (`effects.clj:24-29`).
- **The ruling:** D9 asks about "a While-held **cue**", and its cost is "a cue you really hold for longer". Ending a cue only removes light. The as-built note lists effects as a deviation but doesn't mention brightness.
- **It doesn't touch the safety zone:** the light stays where it was allowed.
- **Fix:** limit cues only until the owner answers (leave `:at` off a `:trigger-effect` hold), and correct `README.md:262` and the test. Or ask: "Should a held effect also switch off after 60 s? If it dims, the light gets brighter." If yes, at least skip a cell that `faders/holds-master?`, and one another key still holds.

### 3. nit · README still calls the keyboard switch a session setting · *Read*

`README.md:173`: "**Settings → Keyboard** turns keyboard controls on or off for the session." It is saved now, as `README.md:168` says. Drop "for the session".

### 4. nit · Two inputs with one name, or a fast replug, hide a pull · *Read*

`devices.clj:128-133` compares names only.
- With two identical controllers listed under one name, pulling the connected one leaves its name in the list: nothing is let go of, and the dead port stays open. The registry is keyed by name, so only one can be open anyway.
- An input pulled and back between two checks looks unchanged. Whether its open port still delivers is *unverified*.
- **Fix:** add both to H31. Comparing device objects as well isn't safe yet: Java made new objects after a change in the probe, and may do so for inputs that stayed.

### 5. nit · A pulled input can't be told to stay out from the UI, and a failed reconnection is silent · *Read*

`views/components/midi_settings.clj:81-89`, `:133`; `devices.clj:133`
- Once pulled, its row (and Disconnect) is gone, and **Disconnect All** is disabled if it was the only one. The worker's `:midi/disconnect` handles the case, and its test passes, but the operator can't send it.
- If the port won't open when it returns (another program has it), `connect-source!`'s error text is dropped, and the log gets a WARN every 3 s for as long as it stays that way.
- **Fix:** show pulled inputs as a row ("unplugged", with Disconnect), and log a failed reconnection once.

### 6. nit · A cue switched off by the limit says nothing · *Read*

`events/handlers/triggers.clj:198-206`. A vibe pad says its key was let go of, and a pulled input gives a notice. Here a cue goes dark under a held key with no word. **Fix:** a notice such as "A1 was held for 60 s: switched off".

## The show clock and the verify-safety-stage model

**The `show_clock.clj` change alters nothing the model describes.** *Read*
- `Tick` models one read of app state and the publish of a snapshot with `:engine-inputs` and `:composed` from that state. The change is inside `vibe-step`, which runs after `publish!`, on the `state` the tick already read. It adds no read of app state or of the snapshot, and `:held-since` goes in the runtime, not the snapshot.
- It adds no stage, error key or branch of `projector-frame`. None of the skill's triggers is met.
- `vibe-step` runs before `dark-latch/release!`, but its catch covers the new calls, so a throw can't skip the release. The model leaves the latch out anyway.
- `show_clock.clj` is on the skill's Covers list, so the runner will list `7a831fd0`. Confirm and move the sync commit, in a commit of its own.

## The 60 s limit, case by case · *Read*

| During the hold | At 60 s | Same as a normal release? |
|---|---|---|
| The same key again | Still held: ignored. Released first: a new `:at`, timed anew | n/a |
| A click stops the cue | Nothing to stop; the hold is forgotten | Yes |
| A click or another key restarts it | The new run plays on, and the first key's later release does nothing | No: a release stops it. Intended, tested |
| Two keys on one cue | The second press's run has its own 60 s | No: either release stops it |
| Two keys on one effect | The first to expire switches it off for both (2) | Yes |
| Moved | Follows the cue's id: switches off | Yes |
| Cleared or replaced | Nothing happens to the new cue | Yes |
| Another cue takes a one-at-a-time column | The old hold is forgotten, the new cue untouched | Yes |
| Stop, then nothing | The held cue is dropped, so Play doesn't bring it back | Yes |
| BLACKOUT | The same: less light later, never more | Yes |
| Clock stopped and started | Timed from 0 again: up to 60 s more | n/a |
| Keyboard repeat after 60 s | The window swallows repeats, so it doesn't start again | n/a |
| New or Open | Holds are cleared, and the next tick forgets them | n/a |
| A While-held show | It would stop, but no control in the UI makes one | Yes |

## Checked and sound · *Read*

- **Bad, missing or odd settings:** a value that isn't a map, true/false or a finite number becomes its default, and the latency is clamped before it is live, so `link/phase-query` can't throw. New and Open keep the keys. They make no undo step and don't mark the show unsaved.
- **Two switches at once:** Follow MIDI Clock and Link sync turn each other off in one event, so one write. A hand-edited file with both on follows Link while Link is on (`midi_clock.clj:97`).
- **Link sync saved on with Link off:** every reader asks for both, so tap tempo and the BPM field still work.
- **Start order:** settings are applied before `init-state!`, the window, auto-connect, the gamepad poller and the device worker's first request.
- **Test mode:** `start-test!` sends no auto-connect or `:input/sync`, and the check runs only after a Connect or Disconnect request.
- **The worker:** requests and checks share one thread and dispatch in order, so a pull can't overwrite a later Connect's answer. A failed listing changes nothing: `midi-sources` is lazy, so its error escapes `list-devices`' catch, but `watch-plugs!` catches it before anything is closed. `release!` cancels the check.
- **A pull during a learn:** the learn keeps waiting, as after a Disconnect.
- **Only its own holds:** cues, effects and held inputs are matched by device. A vibe role is let go of even if a second controller holds it too, as a release from the first would do.
