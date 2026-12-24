# Rare-failure audit: output/, idn/, dmx/, input/

Read at `5ee1aba6` (tests and src). Everything here is *Read*; nothing was run. Seconds are the slowest OS in CI.

## 1. Summary

443 deftests in the area. I read the bodies of about 340: every scored row and most of the rest. The others I judged by name (codec tables, goldens, sample formats).

| Verdict | Tests | Test lines | Seconds | src lines |
|---|---|---|---|---|
| cut both | 7 | 123 | 0.4 | about 21 (5 of them only together with `worker_test`'s own test) |
| cut test | 10 | 166 | 0.1 | 0 |
| shrink | 6 | 81 | 0.1 | about 17 |
| fold | 0 | | | |
| **total** | **23** | **370** | **about 0.6** | **about 38** |
| keep | 420 | | | |

The area is mostly healthy. The bloat is in one place: what happens around `release!` at Quit. The same few conditions are staged again for each owner (devices, Link, CDJ, gamepad), though `common/worker.clj` holds the mechanism and has its own tests. Seconds don't matter here; lines and staging do.

Three facts carry most of the verdicts:
- **Nothing interrupts a thread that calls `release!` or `gamepad/stop!`.** I grepped `src` and `dev` for `.interrupt`, `shutdownNow`, `future-cancel` and `.cancel … true`. What gets interrupted is the gamepad's poll thread, the workers' and output runtime's own executor threads, and discovery's jobs. The other `.interrupt` calls only set a flag again. None of those threads calls `app/stop!`.
- **The shipped app never starts twice in one JVM.** `exit!` is `stop!` and then `System/exit` (`app.clj:369`). A "successor app" exists only in a dev REPL and in tests.
- **`release!` runs once per app.** `stop!` takes `*app` with `reset-vals!` and releases only `when app`.

## 2. Findings

### F1. `release!` or `stop!` on an interrupted thread: cut, 102 lines, 0.37 s

| Test | Lines | Secs | Verdict |
|---|---|---|---|
| `input.devices-test/release-on-an-interrupted-thread-still-closes-everything-test` (devices_test.clj:456) | 28 | 0.00 | cut both |
| `input.djlink-test/interrupted-start-leaves-the-interrupt-set-test` (djlink_test.clj:146) | 21 | 0.05 | cut both |
| `input.djlink-test/release-on-an-interrupted-thread-still-shuts-down-test` (djlink_test.clj:126) | 19 | 0.01 | cut both |
| `input.link-test/release-on-an-interrupted-thread-still-closes-everything-test` (link_test.clj:495) | 17 | 0.31 | cut both |
| `input.gamepad-test/stop-on-an-interrupted-thread-still-shuts-down-sdl-test` (gamepad_test.clj:207) | 17 | 0.00 | cut test |

- **Conditions:** Quit (ordinary) + the quitting thread is already interrupted (**unreachable**, first fact above). The Link test adds a beat query in flight, the devices test a request still running.
- `interrupted-start…` differs: `release!` does interrupt the worker after 1 s, so a slow CDJ start at Quit reaches it. But it asserts only that the flag is still set while the start undoes itself. Its own commit says no step of that undo is interruptible, so losing the flag changes nothing.
- **Harm:** minor. The process is about to exit, and `release-devices!` catches and logs a throw.
- **Origin:** fbd09a0e, d318433a, 2ee42166 (all 2026-12-07), found by reading. The djlink release test was green when written ("a guard test").
- **Covered by:** `worker-test/stop-on-an-interrupted-thread-…` for the mechanism; the ordinary release tests of each owner; `release-closes-the-query-connection-test`; `bind-exception-becomes-sentence-test` for "what started is undone".
- **src that goes:** `djlink.clj:388` (keep the catch: it returns `:cancelled?`). `worker.clj:85-90`'s try/catch, about 5 lines, only if `worker_test`'s test goes too: another reviewer's area, so decide them together. Only devices, djlink and link call `worker/stop!`. `worker/join-fully` stays (show clock, LTC and gamepad use it).
- **Confidence:** high. **Refuted by** any code that interrupts the thread `:system/exit` runs on.
- The same condition is staged in `show_clock_test`, `app_lifecycle_test` and `output_lifecycle_test` (other areas).

### F2. The IDN driver's re-check of an address it had accepted: shrink, 41 lines and about 17 src lines

`idn.driver-test/a-host-is-looked-at-again-after-an-error-test` (driver_test.clj:211, 55 lines, 0.01 s). Drop the first two blocks, lines 213-253. Keep the third (a name that moves to a broadcast address, and the old unit gets the close pair).

- **Conditions:** the saved host is a broadcast address (uncommon) + this computer wasn't on that network at `:open`, so it was accepted (uncommon) + it joins that network while streaming (uncommon).
- **Harm:** minor. The socket has `SO_BROADCAST` off, so the OS refuses every packet either way, as commit 8ad63a8b says. The re-check only changes the message from "Permission denied", and `status/words.clj:37` already tells the user it may be "a network's broadcast address". The second block tests how often the re-check lists the interfaces, so it goes with it.
- **Origin:** 93501b6c and 8ad63a8b (2026-12-23), from reviews.
- **Covered by:** `a-session-never-asks-the-os-to-broadcast-test` (keep: it is what makes this cut safe) and `a-host-more-than-one-unit-takes-is-refused-at-open-test`.
- **src that goes** (`idn/driver.clj`): `RECHECK_MS`, `os-refused?`, `recheck-due?`, the `when` in `on-error`, and `:at-ns` in `:accepted`. `check-address!` stays. `docs/OUTPUT_DRIVERS.md:393` changes too.
- **Confidence:** medium. The commits carry `Safety-reviewed`, so **this needs a decision of its own**. **Refuted by** an OS that delivers to a directed broadcast with `SO_BROADCAST` off.

### F3. A result for an app that was stopped while another started: cut test, 51 lines, 0.07 s

- `input.devices-test/a-stopped-apps-device-result-is-dropped-test` (devices_test.clj:358, 22 lines)
- `input.link-test/a-stopped-apps-link-reports-are-dropped-test` (link_test.clj:201, 18 lines)
- `input.link-test/a-stopped-apps-late-beat-correction-is-dropped-test` (link_test.clj:513, 11 lines, 0.06 s)

- **Conditions:** a second app in the same JVM (**unreachable** when shipped; ordinary in a dev REPL) + a result in flight across the restart (rare).
- **Harm:** minor: a stale label, or one beat correction.
- **Origin:** 797d44ef, 141b9d9a, 54af2c61, by design and reading.
- **Covered by:** `events.core-test/a-retired-instance-does-nothing-test`, which checks the drop, its log line and a new instance retiring the old. These three check the same drop with another event.
- **Guard stays:** the instance check is in `events/core.clj` and serves every effect.
- **Confidence:** high. What is lost is a check that each owner uses the asking effect's `dispatch`, not the global one; the fns take it as an argument.

### F4. Quit in the moment a port or connection opens: 56 lines

| Test | Lines | Verdict |
|---|---|---|
| `input.link-test/a-connect-that-finishes-after-release-is-undone-test` (link_test.clj:145) | 20 | cut both |
| `input.link-test/release-during-a-repeated-connect-disconnects-once-test` (link_test.clj:166) | 19 | cut test |
| `input.devices-test/a-port-opened-during-release-is-closed-test` (devices_test.clj:438) | 17 | cut test |

- **Conditions:** Quit (ordinary) + a connect or open running at that instant (rare: a short window, about once a session). The repeated connect needs a third: a connect asked for while connected, which no control sends (toolbar and Settings offer Connect only when not connected, and auto-connect is sent once, at start).
- **Harm:** minor: a port or socket open until the JVM exits. At worst Carabiner's helper process outlives the app and the next launch reuses it.
- **Origin:** 141b9d9a, 797d44ef (2026-11-24), by design.
- **src that goes:** `link.clj:312-315`; the `not current?` branch just gives `false`. `keep!`'s generation check in `devices.clj` stays: MIDI, OSC, LTC and the plug check all use it.
- **Confidence:** medium for the first, high for the second, medium for the third. **Refuted by** a leaked Carabiner that blocks the next launch.

### F5. `release!` twice, and requests after it, once per owner: shrink, 32 lines, about 0.1 s

- `input.devices-test/release-closes-each-port-once-test`: drop devices_test.clj:402-414 (13).
- `input.link-test/release-closes-the-connection-once-test`: drop link_test.clj:134-143 (10).
- `input.djlink-test/release-stops-finders-once-test`: drop djlink_test.clj:114 and 119-124 (7).
- `input.devices-test/ltc-line-opens-once-and-closes-on-release-test`: drop devices_test.clj:537-538 (2).

- **Conditions:** a second release (**unreachable**, third fact), or a request between the release and `events/retire!` at Quit (rare).
- **Harm:** minor.
- **Covered by:** `worker-test/close-refuses-until-open-test` and `close-and-stop-are-idempotent-test`. Each file's fixture already releases and reopens around every test.
- **Guard stays:** one `closed?` check per owner.
- **Confidence:** high for the second release, medium for the dropped requests.

### F6. The recording driver's exceptions to C-13: shrink, 8 lines

`output.recording-driver-test/c-13-dark-tail-before-close-test` (recording_driver_test.clj:156, 47 lines, 0.01 s). Drop lines 172-179: a send still in flight at the close.

- **Conditions:** a send outlasts Stop's join (uncommon) + the last frame was lit (ordinary). It is also a test of a test helper.
- **Harm:** none on stage. The block asserts that the checker stays quiet. If it didn't, engine tests would fail and say so.
- **Origin:** 8176e89e, with the feature.
- **Covered by:** `streaming-engine-test`, whose fixture `keeps-the-contract` checks every recorder: `stuck-send-gets-its-close-without-a-tail-test` closes under a send in flight.
- **Keep** the rows that expect a violation: only they prove the checker sees one. Keep lines 180-195 too (a close under a sender that is alive but not in a send): I found no engine test that surely reaches it.
- **Confidence:** medium.

### F7. A MIDI port whose detach and close all throw: cut test, 23 lines, 0.04 s

`input.devices-test/a-port-that-outlives-its-disconnect-delivers-nothing-test` (devices_test.clj:249).

- **Conditions:** the operator disconnects an input (ordinary) + the driver throws from `setReceiver`, the transmitter's close and the device's close, and still delivers (rare: one broken driver, never seen).
- **Harm:** minor: an input that was turned off still plays.
- **Origin:** 797d44ef, by reading.
- **Covered by:** `midi-test/stale-handler-ignored-after-disconnect-test` (6 lines): a handler whose device isn't connected sends nothing.
- **Guard stays:** `registered?` is 3 lines and also covers a note in flight during a disconnect.
- **Confidence:** medium.

### F8. Word of a drop that comes after the reconnect: cut test, 18 lines, 0.01 s

`input.link-test/a-close-heard-after-a-reconnect-changes-nothing-test` (link_test.clj:276).

- **Conditions:** Carabiner drops (uncommon) + a connect runs between beat-carabiner clearing `:running` and calling its listeners, a few lines later on the same thread (rare). In that window the app still shows "connected", so no control offers Connect.
- **Harm:** minor: a wrong label; the next Connect click mends it.
- **Origin:** 65d92e0c. The commit's subject, an unreported drop, is real and has its own tests; this branch was reasoned out.
- **Covered by:** `a-dropped-connection-is-reported-test` and `a-connect-after-a-drop-connects-again-test`.
- **Guard stays:** `(not (bc/active?))` in `closed!` is half a line.
- **Confidence:** high.

### F9. A note-off after All Notes Off, with the cue clicked in between: cut test, 13 lines

`input.mapper-test/a-note-off-after-all-notes-off-ends-nothing-test` (mapper_test.clj:312).

- **Conditions:** CC 123 arrives while the key is down (uncommon) + the operator clicks that same cue before letting the key go (uncommon).
- **Harm:** minor: the cue stops; click it again.
- **Origin:** 380edfbd, by reading.
- **Covered by:** `all-notes-off-ends-what-midi-keys-hold-test`, which checks the activations are empty; `triggers-test` checks that a release nobody saw pressed ends nothing.
- **Guard stays:** there is none of its own.
- **Confidence:** high.

### F10. The interface list's log-once flag: cut both, 10 lines and about 5 src lines

`output.networks-test/an-unreadable-list-is-logged-once-until-it-reads-again-test` (networks_test.clj:7). It is the file's only test, so the 16-line file goes.

- **Conditions:** the OS can't list its interfaces (rare: never seen) + it keeps failing (same cause).
- **Harm:** minor: more log lines, about one per open that is retried.
- **Origin:** 8ad63a8b, from a review.
- **src that goes** (`output/networks.clj`): `!unreadable?`, its `reset!` and `compare-and-set!`. The catch that returns `[]` and logs stays; `an-unreadable-interface-list-refuses-only-what-is-certain-test` covers what `[]` means.
- **Confidence:** high.

### F11. A broken add-on's reason after a restart in the same JVM: cut both, 8 lines and about 6 src lines

`output.addons-test/broken-namespace-fails-the-same-after-a-restart-test` (addons_test.clj:241, 0.04 s).

- **Conditions:** an add-on that doesn't compile (uncommon) + the app started again in the same JVM (**unreachable** when shipped). Two copies of the same broken jar would also reach it (uncommon + uncommon).
- **Harm:** minor: the row still says failed, with a less useful reason.
- **Origin:** 5a9a41c2, with the feature.
- **src that goes:** `forget-failed-load!` and its call in `resolve-drivers` (`output/addons.clj`).
- **Confidence:** medium. It helps an add-on author who restarts from a REPL; if that is a workflow the owner wants, keep both.

### F12. `setBroadcast` throws on a new socket: cut test, 8 lines

`idn.driver-test/a-socket-that-can-not-be-set-up-is-closed-test` (driver_test.clj:178).

- **Conditions:** a fresh UDP socket refuses an option (rare, never seen).
- **Harm:** minor: a socket leaked per retry.
- **Origin:** 8ad63a8b, from a review.
- **Covered by:** `a-name-that-is-not-found-leaves-no-socket-test` and `a-host-more-than-one-unit-takes-is-refused-at-open-test`, through the same try/catch.
- **Guard stays:** the call is inside a try that is needed anyway.
- **Confidence:** high.

## 3. Keeps

Scoring 5 or more:
- `recording-driver-test/c-3-sessions-test` (6.0): proves the contract checker sees a violation; the output walk depends on it.
- `recording-driver-test/c-13-…` (7.0): the table stays (F6).
- `devices-test/release-closes-each-port-once-test` (5.0): Quit closes the ports; the first half stays (F5).

Close calls:
- `link-test/a-close-before-its-listener-is-in-is-reported-test`: looks like a race, but another program on Carabiner's port that hangs up at once gives it every time: one uncommon condition. The Connect button would stay hidden.
- `devices-test/an-input-back-that-wont-open-is-logged-once-test`: another program has the port. One condition, and it also checks that it connects in the end.
- `devices-test/an-unplugged-ltc-input-…` and `a-pulled-input-…`: a pulled cable.
- `lsps-test/close-while-a-send-is-stuck-test`: rare, but it is about going dark at Stop, and it is the only test of LSPS's lock timeout.
- `lsps-test/receiver-outlives-a-socket-error-test`: tests a test helper, but one uncommon condition would make other tests flaky.
- `merge-test/sources-exceeded-test`: more than 16 sACN sources on a universe is very rare, but `docs/DMX_ARTNET_SACN.md:65-68` records the rule on purpose and the owner asked for strict E1.31. Cutting it would let a lower priority shut out a higher one.
- `hello-test`'s scan tests (a lost map, a receive error, a request that can't be sent): lost packets and a network going down, one condition each, and short.
- `mtc-test/a-locate-just-after-a-stop-…`: a DAW does this on every locate.
- `osc-test/a-mapping-removed-mid-fader-…`: needs only a fader left above 0 when its mapping is removed.
- `djlink-sim-test/never-alongside-the-real-connection-test`: overlaps `simulation-and-real-exclude-each-other-test`, but it checks that the simulator sets the flag.
- `djlink-test/stop-while-waiting-for-devices-test`: turning it off during a 5 s wait is ordinary.
- `ltc-lifecycle-walk-test`, `clock-decoder-walk-test`, `presses-pair-up-test`: seeded walks.

## 4. Where the script misled

- **High but keeps:** `recording_driver_test` (8 rows from 2.5 to 7.0). It stages throws and threads to test the checker, not the app. A "tests a test helper" mark would help: the namespace under test lives in `test/`.
- **Low but finds:** `a-note-off-after-all-notes-off-…` (2.0), `a-close-heard-after-a-reconnect-…` (2.0), `broken-namespace-…-after-a-restart-…` (below 2), `a-stopped-apps-link-reports-…` (below 2).
- **Signals to add:** `successor`, `app-dispatcher` called twice in one test, "restart" and "stopped app": a second app in one JVM is never a stage condition. Also `release!` or `stop!` called twice in a row.
- **"again" and "after"** are weak: about half the rows they lift are ordinary replugs and reconnects.
