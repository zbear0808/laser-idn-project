# Review: inputs (01)

Read at `tech-debt-phase2/integration`, `ee4da8581`. *Ran* means a headless probe on this machine, with other agents busy; no device was real. I didn't re-run the lane's test namespaces.

## Findings

### 1. Blocker: every failed try at a busy OSC port leaks two threads and a socket, now every 3 s

`input/osc.clj:178`, called from `input/devices.clj:167` (`open-server!`) by `check-server!` (`:183`). *Ran.*

`o/osc-server` (osc-clj 0.9.0, `overtone/osc/peer.clj`, `peer` and `server-peer`) opens its channel and starts its send and listen threads before it binds. When the bind throws, the caller gets nothing to close. The listen thread then loops on `(while (not (.isBound …)) (Thread/sleep 1))` for good, and the threads aren't daemons. Before this build that happened once per press of Start; now it happens on every check while the port is taken.

Probe, 50 calls on a port in use (49 failed, one got through when the probe's own socket was collected):

| | Before | After |
|---|---|---|
| Threads | 6 | 107 |
| Open files | 59 | 108 |
| CPU while idle | not measured | 3.8 s in 5 s, about three quarters of a core |

50 tries is 2.5 minutes of a busy port. An hour is about 2,400 threads and 1,200 sockets, in the process that drives the lasers.

**Fix:** in `osc/open-server!`, bind and close a plain `DatagramSocket` on the port first, so a busy port throws before osc-clj starts anything. Closing the channel after the failure isn't enough: a closed socket that was never bound still reads as unbound, so the listen thread keeps looping.

**Test:** `devices-test/osc-start-failure-shows-a-notice-test` replaces `osc/open-server!`, so it can't see this. Add one check with a real loopback socket holding the port: `open-server!` throws `BindException` and starts no thread. It goes red if the first bind is taken out.

### 2. Should-fix: an LTC input that opens but stops reading at once is reopened, logged and reported every 3 s

`input/devices.clj:273` (`check-ltc!`), `:231` (`start-reader!`). *Ran*, with a fake line whose read ends at once: 11 passes gave 11 opens, 11 "Reading LTC from…" lines and 11 identical `:input/devices-checked` events.

A successful open clears `:failed`, so nothing remembers that the last reader died. If the read throws, there is a warning each time too. Each reopen also calls `reset-decoder!`, which drops the position the show is freewheeling on. Before, the input stayed "lost" until Refresh. Whether a real interface does this is *unverified*; a driver that still lists a dying device would.

**Fix:** count a reader that ended before its first chunk as a failure of that line (`[ltc-line :ended]` in `:failed`), report it once, and clear it when a chunk arrives. Keep retrying, but don't log or report again.
**Test:** a case in `an-unplugged-ltc-input-reads-lost-and-reopens-test`.

### 3. Should-fix: a `:sync-enabled?` left in settings.edn makes Link's switch always read that value

`subs/input.clj:153` (`link-status`). *Ran.*

The derived `:sync-enabled?` is merged first and `[:config :link]` over it. `[:link]` is loaded whole, so an old `:sync-enabled? false` stays in the config and is written back at every save. In the probe, with Link chosen as the tempo source, the card still showed off. The switch then can't turn sync off (each click sends "on"), and Align beats stays disabled.

Old files needn't work, so this isn't a migration request. But every settings.edn written before P2 has the key, the owner's included, and the wrong switch never corrects itself.

**Fix:** merge the derived value last. One line, no migration.
**Test:** a stale key in the state `subs/input_test.clj` already builds for `link-status`.

### 4. Nit: a MIDI list that fails outright is logged every 3 s

`input/midi.clj:14` (`list-devices`). *Read.* The as-built note lists it as left; you asked for the smallest fix.

`list-devices` catches the exception, logs an ERROR and returns nil, so `checked` (`devices.clj:285`), which logs a failing check once, never sees it.

**Fix:** do what the lane did for LTC.
1. `list-devices` drops its `try` and throws. The check then logs once and again only after a success. A failed listing still closes nothing, because `check-midi!` throws before it takes any input.
2. A private `list-midi` in `devices.clj`, beside `list-ltc`, catches, warns and returns `[]`. `connect!` (`:126`) and `:midi/list` (`:335`) use it. Without it they would throw past `perform`, and the request would never be answered.
3. `app.clj:219`, the other caller, already has a `:failed` branch.

**Test:** in `a-pulled-input-is-closed-and-one-back-connects-again-test`, the "a listing that failed" step throws instead of returning nil, and counts one warning.

## Checked, no finding

**P5.** *Ran:* the same probe on the old and new `src` marked every declared field, an undeclared key in each domain, and each key of `:shows`, `:browser`, `:dialogs`, `:vibes` and `:input-learn`, one at a time, through New and Open.
- E-STOP, BLACKOUT, `:latch-gen`, SHOW LOCK and its notice stay. The test pattern and Identify stop. The test pattern's brightness stays.
- The only declared field that changed is `:preview-zone-selector-open`, the row the plan names. Undeclared keys in `:trigger-runtime`, `:effects` and `[:ui :browser]` are now dropped; I found none in `src/`.

**P3.** *Read.*
- **Disconnected by hand stays off:** the name leaves `[:config]` before the request goes out, and a check already running is followed by that request on the same thread. A check writes no setting.
- **Comes back:** pulled out, absent at launch and held by another program all reach `open-input!` on a later pass.
- **Held keys:** a pulled input's report always goes out, since the connected set changed, and retires that input's keys only.
- **Piling up:** one thread, a fixed delay after each pass, one schedule per `open!`. Finding 1 is what piles up.
- **Blocking the worker:** what listing audio inputs costs is still *unverified*, as the as-built note says.
- **Settings changes:** a port typed while waiting is tried at once. Stop, a new LTC source and Disconnect each queue behind the check and win.

**P1 and P2.** *Read.* Bad switches, port, channels, mappings, latency (NaN, Inf, text) and tempo source go to their defaults, and a setting that isn't a map does too. The four rows of the tempo table hold with Link or MIDI Clock running, and BPM is taken from the new source at once. HIT no longer taps under MIDI Clock.

**P4.** *Read.* The fold restores the same paths as before.

VERDICT: land after fixes
