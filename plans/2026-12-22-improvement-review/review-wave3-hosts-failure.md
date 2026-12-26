# Review: wave 3 hosts lane (D10), failure, threads and cost

Commit `1bc37b01`, diff `c9fbfdb4..1bc37b01`. Read-only. Probes ran outside the repo on loopback, with sends to any other address stubbed out; no name was looked up on the network. Machine: Apple-silicon Mac mini, macOS, JDK 25, 12 interfaces, shared with other agents (load average 5 to 25), so timings are indications, not benchmarks.

**Verdict: LAND AFTER FIXES** (F1, a few lines). `idn.driver-test` is green here (14 tests, 64 assertions). No finding lets a packet out to a refused address, leaks a socket or holds Stop longer than before.

## Findings

### F1 · should-fix · Stream on tells the operator to check the cable of a refused laser
`src/laser_show/events/handlers/projector.clj:434-451` (`silent-at-stream-on`, `stream-on-notice`). *Ran.*

A refused host never counts as answering: `check-unit` only takes a reply from the address it asked, and no unit replies from a broadcast address. So every Stream on with such a laser ends in the notice. The same check result gives two different reasons:

- notice: "Truss (10.0.0.255) didn't answer at Stream on. It may not get the show: check its cable, or a firewall."
- the card's check line: "10.0.0.255 is a broadcast address"

The notice is the louder one and sends the operator to the wrong place during a show. The brief asks for "a sentence that says why". The as-built note lists it under Left; the file is this lane's own.

**Fix:** split the refused ones out in `silent-at-stream-on` with `idn-host/typed-refusal` over the reach's `:address` (or `:host`) and `:networks`, as `words/refused-line` does. Say `refused-host-text` for one of them, and leave them out of the "didn't answer" count. Test: a batch with one silent and one refused laser.

### F2 · nit · After any failed send, the interfaces are listed before the dark frame goes out
`src/laser_show/idn/driver.clj:69-84` (`check-address!`, `target-address!`), called from `recover!`'s `[]` (`backend/streaming_engine.clj`). *Ran.*

`on-error` clears the address, so the `[]` that blanks the beam (C-2) waits for the look-up and, when the last check is over 1 s old, a listing. On a healthy laser that is always the case at its first error, so one "No buffer space available" costs a listing between the throw and the dark frame.

| Probe | Result |
|---|---|
| one listing, alone, 300 calls | p50 2.9 ms, p95 3.2 ms, max 13 ms; first call 10.6 ms; 27 KB allocated |
| of which `getNetworkInterfaces` itself | p50 2.8 ms |
| 10 threads listing at once (10 lasers losing the network together) | p50 30 ms, p95 43 ms, max 69 ms each |
| failed send to dark frame, real listing | 8 ms (half an interval of that is the engine's own gap) |
| the same, listing stubbed at 200 ms / 1,500 ms | 211 ms / 1,505 ms, the second with "The output driver is not responding" |
| loopback send on another thread while 10 threads list once a second | no change: p50 208 and 192 µs against 193 µs, p99 479 and 476 µs against 523 µs |

On macOS this is under a frame alone and a few frames when everything fails at once, and other lasers don't feel it. Windows is *unverified*. Its listing was notoriously slow before the JDK's native rewrite ([openjdk/jdk#12593](https://github.com/openjdk/jdk/pull/12593), merged March 2023, so in JDK 25); I found no figure for it after that.

**Fix, cheap:** list again for the same address only when the OS refused the send. `on-error` gets the throwable, and "Permission denied" is what a newly joined network causes, since `SO_BROADCAST` is off (the lane ran that on macOS; Windows and Linux are H1's step). "No route to host" and "No buffer space" would then never list. Keep `RECHECK_MS` as the throttle for a firewall that refuses every send. Otherwise, add "time one listing" to H1's Windows step.

### F3 · nit · Two copies of the IPv4 network arithmetic
`src/laser_show/idn/host.clj:23-35` (`ipv4-bits`, `ends-network?`), new, and `src/laser_show/status/words.clj:155-166` (`ipv4-bits`, `same-network?`). quality-review check 2. *Read.*

Both turn an address into 32 bits and compare it under an interface's `:prefix`, from the same `networks/interfaces` maps, and `words.clj` now requires `idn.host`. They agree on what the OS reports, but differ on odd data: `same-network?` throws on a nil `:prefix`, `ends-network?` skips it. A later change to the interface maps has two readers to find.

**Fix:** one pure "is this address on this network" fn beside the reader in `output/networks.clj`, used by both. It can wait.

### F4 · nit · The refusal's text is written in one file and parsed in another
`src/laser_show/idn/host.clj:63-69` (`refusal-message`) and `src/laser_show/status/words.clj:41-46` (`refused-address`'s regex). *Read.*

The words test and the driver test each pin their own literal, so rewording the message and its driver test leaves the card showing raw text with every test green. **Fix:** feed `idn-host/refusal-message` to `laser-error` in `words_test.clj`.

### F5 · nit · An unreadable interface list warns once a second per laser
`src/laser_show/output/networks.clj:23-28`. *Read.*

`interfaces` logs a WARN on each failure. It ran on a scan or a check; it now also runs once a second for each refused or failing laser, past `output-errors`' one-in-10-s limit. **Fix:** log it at debug from the driver's path, or through a key of its own.

### F6 · nit · Socket checks that can pass with no socket, and one call outside the `try`
*Read.*

- `test/laser_show/idn/driver_test.clj`, `a-host-more-than-one-unit-takes-is-refused-at-open-test`: `every?` closed is true for no sockets. Assert that five were made. `a-name-that-is-not-found-leaves-no-socket-test` accepts `nil` the same way.
- `src/laser_show/idn/driver.clj:112-115`: a throw from `.setBroadcast` leaks the socket, since `open`'s `try` starts after it. Very unlikely; move the call inside.

### F7 · nit · The as-built note still says the patch is to be applied
`plans/2026-12-22-improvement-review/as-built-w3-hosts.md`, Deviations and Left. `1bc37b01` applied it and the patch file is gone. *Read.*

## What was checked and holds

**A name that is slow or not found.** *Ran* on this commit and on the old driver, with the look-up stubbed.

| Case | Before | Now |
|---|---|---|
| look-up fails after 2.5 s, then fails at once while cached | "starting", "not responding" from 1 s, "Can't find host" from 2.5 s | the same, at the same times |
| when the cached failure expires (10 s in the JDK, 5 s in the stub) | "not responding" again for about 1.5 s | the same |
| retries while it fails | about 90 a second | 1 a second, 1 socket each, all closed |
| Stop during the look-up | 1.05 s, then one send attempted on the closed socket | 1.0 s, nothing sent; the late session is closed when the look-up returns |

- The flicker between "not responding" (whose advice is "Turn it off") and "Can't find host" is old behaviour, not this diff's. A plan item if anyone wants it: `:open` could say it is looking the name up.
- Recovery once a name resolves is at most `REOPEN_MS` later than before.

**Contract.**

- C-3, C-7: every look-up and check is on the streaming thread. `:close!`, on its own thread, only reads `:last-address`, which is only ever set to a checked address, so C-4's close under a stuck send is safe too.
- C-5: covers a slow look-up in `:open` (`opening-since-ns`) as it did in a send.
- C-8: after a refusal mid-stream, only the close pair followed (*Ran*), to the last address used (*Read*; `driver_test.clj` pins it).
- C-10: `:open` doesn't ask `:cancelled?` after the look-up. The engine closes the late session, so nothing is needed.
- C-13: no tail after a refusal, as for any reopen; the close pair covers it.

**Sockets.** None left open after 9 failed opens, a stop during a look-up, or 4 refused reopens (*Ran*). A throw while building the session now closes the socket too, which it didn't before.

**A throw inside a send.** The address is settled before the sequence number is taken, so a refusal uses up no number (*Read*).

**An unplugged laser.** 120 attempts a second as before, and one listing a second (at 1, 1009, 2025, 3041 and 4041 ms) (*Ran*).

**What the operator sees, and when it clears.** Refused mid-stream: "Not allowed" for 6 ms, then "Broadcast address", steady across reopens. It cleared within a second of the network going away. A new host on the card clears it at once, since the engine is rebuilt (*Ran* for the first two, *Read* for the last).

**Words.** "Permission denied" reads well as a `BindException`, a `SocketException`, and with a longer text after it. Still raw on the card, and older than this diff: "Network is down", "Can't assign requested address", "No buffer space available". The first is what a dropped interface can give, so it is worth a line in a later pass.

## The walk and the models

- **The walk needs no new step.** Failing and blocking opens and a `{:reopen? true}` send are already its faults, and the engine, the runtime and C-1 to C-14 didn't change. It never makes the recovery `[]` itself ask for a reopen, which is how a mid-stream refusal arrives. If that branch were lost, the next frame's send would throw the same refusal and reopen anyway.
- **`verify-output-lifecycle` needs no change.** `SendRecovery` already has the `throwsReopen` outcome, and an `:open` that throws goes back to the state before it. `docs/OUTPUT_DRIVERS.md` is on its coverage list, so the runner will name it; the edit is in the projector config table, outside the sections it covers.
- **A TLA+ model of the check isn't worth having.** The check and the send are on one thread and use one immutable address object, so there is no order to explore: the invariant "every address sent to was accepted" holds by construction. What can go wrong is which addresses are broadcast (arithmetic: `host_test.clj` covers /22 to /32 in full), a network joined after the check, and whether each OS enforces `SO_BROADCAST` off. A model would have to assume the last two. H1's Windows and Linux step is what tests them, so that step matters more than a model. No file on AGENTS.md's safety-stage list changed, so its rule doesn't require one either.

## quality-review

- Files taken past 1,000 lines: none. `projector_handlers_test.clj` (2,306) and `core_test.clj` (1,223) were over already.
- Copies: the IPv4 arithmetic (F3), the refusal text (F4). The interface reader is one again.
- `or` defaults, hand-made finite checks, dependency direction, pass-throughs: nothing to report. `idn/host.clj` is pure and is the only place that decides.
