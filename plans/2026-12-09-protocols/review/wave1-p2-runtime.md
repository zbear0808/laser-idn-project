# Wave 1 review: p2-smpte runtime (show clock, LTC line, handlers, settings, state, UI tests)

Read at `protocols/integration` 8234e6bd (the P2 merge; P2 tip e7532b50). Line numbers are at e7532b50. HEAD has since moved (807238cc: toolbar BPM/TAP off under MIDI Clock, the lane's own request; 6c153d52: docs), and neither touches what is below. Probes ran outside the repo (`/tmp/p2probe/*.clj`, `clj -M:mac-arm -i`). No suites ran.

## Findings

### 1. blocker: MIDI Clock Start/Continue and MMC Play turn the light back on during BLACKOUT (Ran)
`src/laser_show/events/handlers/timing.clj:129-144` (`apply-clock-command`) calls `handle-transport-play` for `:start :continue :mmc-play` whenever `[:playback :playing?]` is false, and never reads `[:vibe-runtime :blackout?]`. BLACKOUT (`vibes/engine.clj:396-411`) works by stopping the vibe voices and setting `:playing? false`. `multi_engine/projector-frame` draws `show-frame` whenever `(:playing? snapshot)`, and grid or timeline cues stay in `:active-cues` (`:restart` only resets their timing). Probe: a state with BLACKOUT on, `:playing? false` and `:clock-transport? true` / `:mmc? true` takes a `:show-clock/status` with `[1 :start]`, or `[1 :mmc-play]`, and ends with `:playing? true` while `:blackout? true`.
Why it matters: a DAW pressing Play, or looping back to bar 1, re-lights the lasers while the operator holds BLACKOUT, and nothing on the laptop changes. The manual play button has the same gap today (dark-means-dark isn't built yet; overview Q-PR-7's context names it). This change adds a remote, automatic path into that gap, and overview §7.2 / Q-PR-7 A say MIDI follows the rule that nothing lights during BLACKOUT.
Fix: in `apply-clock-command`, skip the play kinds while `(true? (get-in state [:vibe-runtime :blackout?]))`. Stop, MMC Stop and MMC Pause still apply. Then add a `timing-handlers-test` case: blackout plus `[1 :start]` / `[1 :mmc-play]` leaves `:playing? false`. That case fails if the guard is removed. (A pending Start isn't worth replaying after BLACKOUT ends: BLACKOUT's own release already dispatches `:transport/play`.)

### 2. should-fix: the Timecode card throws, or builds a huge list, on a bad saved LTC channel (Ran)
`src/laser_show/views/components/timecode_settings.clj:89,110`: `channel-item` does `(inc (long %))`, and `:items` does `(range (max (long channels) (inc (long channel))))`, on the saved `[:config :timecode :ltc :channel]`. Probe through `ltc-rows` with a real `fx/create-context`: `##Inf` → IllegalArgumentException, `"1"` → ClassCastException, `nil` (a show whose `:ltc` map has no `:channel`) → NPE. `##NaN` passes. A large integer (say 10^9) would build a ten-figure list of combo items. The handler guards the value (`timecode.clj:36`, `channel?` 0..63), and `saved-line` falls back to channel 0, but the view reads the raw value. `open-sweep-test` only ticks the show clock; it never renders this card.
Fix: let the view take its channel from one reader, e.g. a public `timecode/saved-channel` (or a sub) that returns 0 unless `channel?`. Add a `subs-test` or view-desc test with a bad channel.

### 3. should-fix: an unplugged LTC input is never noticed as gone, and can't be reopened in place (Read)
`input/devices.clj:180-189` and `input/ltc.clj:294-318`: when the read throws or returns 0, `read-loop!` returns and the thread calls `ltc/silent!` and exits. The registry still holds the entry, with a dead thread and a line that was never closed. `[:backend :input :ltc :open]` still names the device, and the card says "No signal", which looks the same as a muted cable. To reopen, the operator has to pick a different device or source and then pick it back: picking the same device again doesn't fire `on-change`, and Refresh (`timecode.clj:120`) only lists. Overview §7.5 asks that each new service "survives an unplug and reconnects". `open-ltc!` already reopens when the thread is dead (`:191-195`), so the fix is small.
Fix: have Refresh (and `:timecode/sync`) also send `line-effects` when the source is `:ltc`. Have `silent!` from the reader's own exit mark the decoder (e.g. `:line :lost`) so the status and card can say "Input lost: Refresh". Add a walk step: unplug, then refresh, then exactly one live reader and one open line.

### 4. nit / owner question: MIDI Clock has no input choice (Read)
`input/midi.clj:144` sends real-time messages from every connected input to one decoder. MTC got an input choice (Q-PR-2-e), but MIDI Clock didn't. Two clock sources (a DAW plus a drum machine) interleave their ticks, so the averaged tempo roughly doubles (or the follow drops out of the 40–300 range), and either device's Start/Stop drives the transport. Ask the owner whether to add a clock-input setting like `:mtc-input`.

### 5. nits (Read)
- `test/laser_show/ui_test/timecode_settings_test.clj:52-53`: `(is (nil? (:mtc-input …)))` after picking "Any input" is vacuous. The value was already nil and no input is listed, so no source change can make it fail. Set an input first, then wait with `ui/wait-for!` for it to go back to nil.
- `timecode_settings.clj:88`: `(or (:channels …) 2)` is an `or` default (AGENTS "Defaults, not `or`").
- `devices.clj:168-178`: `stop-ltc!` joins for a fixed 1000 ms, outside `release!`'s `timeout-ms`. `:291`'s release log doesn't mention the LTC line.
- `devices_test.clj:516-519`: the walk prints a failing seed's prefix but doesn't shrink it with `test-support.walk/shrink`, and it uses `Thread/sleep 20` to let an unplug land.

## Checked, fine
- The show clock reads three lock-free decoders once per tick (`show_clock.clj:250`). `resolve-position` reads the offset and freewheel with `finite-in`, and the source with `seek`. The Art-Net fields are checked with `int?`.
- The status handler applies each command once, against the stored `[:backend :input :midi :clock]`. New and Open keep `:backend` (`persistent/default-show-state`, `reset-session`), so an old command isn't replayed.
- `:timecode` is in prefs and the machine keys: saved, marks the show dirty, not undoable, and the default show ships the default. `start-test!` dispatches no `:timecode/sync`. New and Open sync only when LTC is or was open. `app/stop!` → `devices/release!` closes the line once (`devices-test`). Stale results are dropped by `:request-id`.
- No `Thread/sleep` in `src`. The reader is a `worker/daemon-thread` and `close-line!` unblocks it. The views use event maps with no captured state. The UI tests wrap interactions in `wait-for!` and `assert-text!`, and the ids are stable.

VERDICT: p2-runtime fix-first (finding 1; 2 and 3 are cheap and should go with it)
