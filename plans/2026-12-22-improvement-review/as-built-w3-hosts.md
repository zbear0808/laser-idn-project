# As built: hosts lane, wave 3 (D10, 04 #5, M3 step 2)

> Taken back by wave 4 (`as-built-w4-hosts.md`): a broadcast or multicast host is sent to, with a warning. The refusal, the typed check and `SO_BROADCAST` off below are gone.

## The contract

An IDN laser is sent to one unit's own address. `10.0.0.176/24` is this computer's network in the examples.

| Host | Typed | At open, and at each later look-up |
|---|---|---|
| `10.0.0.5`, `127.0.0.1`, `::1`, `fe80::1`, `localhost`, `truss.local` | stored | sent to |
| `255.255.255.255`, `4294967295`, `::ffff:255.255.255.255` | refused | refused: limited broadcast |
| `10.0.0.255`, `10.0.0.0` (the old form) | refused when the newest interface list the app has read holds that network | refused: directed broadcast |
| `224.0.0.1`, `239.255.0.1`, `ff02::1` | refused | refused: multicast |
| a name that resolves to one of those | stored: a handler looks no name up | refused |
| `192.168.7.255`, on no network of this computer | stored | sent to: only that network's router knows what it is |
| an interface list that can't be read | limited and multicast refused | limited and multicast refused; the OS refuses the rest |

- **A point-to-point link with a wide prefix** (a VPN that reports `/24`) counts as a network with a broadcast address: the interface data doesn't say it is point-to-point. Its first and last address are refused, though a remote unit could have one. A usual VPN is a /32 and is fine.
- **Both ends of a /31** are units' and are accepted. macOS itself refuses to send to them while `SO_BROADCAST` is off (*Read*): use a /30 there.
- **Refused, typed:** the old host stays (Add Manual adds nothing), and a notice says why (in Add Manual, a line in its dialog).
- **Refused, at open:** no packet goes out, the laser's status is an error with a sentence, and the open is tried again every `REOPEN_MS`.
- **Rig files, a show's rig copy, a paste and a scan** keep the host as it came. The open refuses it.

## Commits

| Commit | What |
|---|---|
| `fe5a470c` | this contract, and the pin of the hosts that stay allowed |
| `93501b6c` | the driver's refusal, the status words, the address check's line, the docs |
| `83a50108` | the refusal where a host is typed |

## How it works

- **`idn/host.clj`** (new, pure) holds the rule. It reads an address and the interfaces as data. A directed broadcast needs an interface that is up and a prefix of 1 to 30, or the interface's own broadcast address.
- **The driver** looks the host up at `:open`, checks that address and sends to that same address, so nothing can change between the check and the send. A refusal throws `{:reopen? true}`, so the engine reopens once a second.
- **After an error** the driver looks the host up again. A different address is always checked before any packet. The same one is checked again only when the OS refused the send, at most every `RECHECK_MS` (1 s): see "Third round".
- **`SO_BROADCAST` is off** on the stream's socket. This is what covers a network joined after the check and a list that couldn't be read. *Ran* on macOS: with it off, `255.255.255.255` and `10.0.0.255` gave `BindException: Permission denied`, and `127.0.0.1` went out. Linux and Windows are *unverified*: a step is in H1 of `plans/2026-11-25-manual-checks.md`.
- **The close pair** goes to the address the last frame was sent to. A name that moves from a unit to a broadcast address still closes the unit.
- **The words** knew "Permission denied" only as a `SocketException`. The JDK reports it as a `BindException`, so the card showed the raw text; both are worded now.

## Considered and ruled out

- **Refusing in `projector-config` or `output-runtime/wanted`:** neither knows the resolved address, so the driver would need the check anyway. One place decides.
- **Removing or changing the host when a rig file or a paste comes in:** it would edit the user's document, and a broadcast address there may be a unit's on the show's network.
- **Reading the interfaces while handling the typed edit:** handlers are pure. They use the newest list in app state. A stale list can refuse an address that has since become a unit's; Scan reads a new one.
- **Any `x.x.x.255`:** on a /16 that is a unit's address. Only this computer's networks are certain.
- **Another network's broadcast address, through a router:** can't be told from a unit's. Routers drop these by default (RFC 2644). It stays allowed.
- **`0.0.0.0`:** it isn't refused, and it reaches no other computer. On macOS the send fails (`NoRouteToHostException`), so the laser is dark with an error; on Linux it is this computer (*Read*).
- **The address check still asks a refused host** (one Hello scan request and no stream packet, as Scan sends). Its line now says it is a broadcast address.
- **Turning such a laser on** isn't refused: it goes dark and says why.
- **LSPS and add-on `:host` fields** aren't checked. D10 is about IDN hosts, and an add-on may broadcast on purpose.
- **`events/safety_guard.clj`** didn't need a change, and no file of the safety stage is touched. The frames aren't touched either, so there is no contact sheet.
- **A TLA+ model:** none was made. The check and the send are on one thread and use one address object. The models we have don't cover `idn/driver.clj`. The integrator decides whether AGENTS.md's rule asks for one here.

## Deviations

- **A name that isn't found** now fails `:open`, so it is retried every second instead of on every frame. The status and its words are the same.
- **`output/driver.clj` isn't changed:** its `:host` coercion serves the other drivers only. IDN's host edits go through the handler.
- **Files outside the list:** two new ones (`idn/host.clj`, `output/networks.clj`), a test in `output_lifecycle_test.clj`, one in `rig_strip_test.clj`, and the H1 step.
- **The interface reader:** this lane couldn't move it, since `events/core.clj` and `output/discovery.clj` weren't its files. The integrator applied the lane's patch in `1bc37b01`, so there is one reader, `output/networks.clj`.

## Checks

- **Red first:** `idn.driver-test` 16 failures in 5 tests, with only the `resolve-host` seam in; `status.words-test` 6; `projector-handlers-test` 36. `host_test.clj`, the lifecycle test, the UI test, the no-close-pair test and the once-a-second test were written with or after the code and have no red run.
- **A regression caught on the way:** looking up at `:open` first made a session that never sent a frame send a close pair, which failed two lifecycle tests. `a-session-that-sent-no-frame-sends-no-close-pair-test` holds it now.
- **Unit, focused:** the 14 namespaces of the drivers, the engine, the lifecycle, the handlers, the words, `docs`, `comments` and `or-defaults`: 312 tests, 2,389 assertions, green. The output runtime walk at its default seeds and `events.core`: 56 tests, green.
- **UI, headless:** `rig-strip-test` and `setup-dialogs-test`: 44 tests, green.
- **kondo** on `src test` and the **reflection check**: clean.
- **Allocation scorecard,** before and after, the same: `projector-frame` 8,554 bytes, `-blocked` 52,450, `-pin` 52,066, `-limit` 51,042, `encode` 130. It doesn't cover the driver's `send-frame!`, which gained one `reset!` of an address it already holds.
- **The patch,** applied: kondo clean, `output.discovery`, `events.core`, `idn.driver`, `docs` and `comments` (93 tests) and `discovery-drivers-test` green. Then reverted.
- **Not run:** the full suites, `OUTPUT_WALK_SEEDS=200`, timing.

## Left

- The Linux and Windows check in H1.

## Second round: the dialog and the Stream-on notice

The patch is in (`1bc37b01`), so the interface reader exists once. This replaces what the contract and "Considered" above say of Add Manual's notice.

- **Add Manual** says why under the host field (`#add-projector-host-error`), as another driver's fields do, and Add is off meanwhile. The line is worked out from the host as typed (`projector-subs/add-manual-form`), so nothing is stored: an edit or a close clears it. It shows as the host is typed, not after a press of Add. A submit that comes anyway adds nothing and gives no notice.
- **The Stream-on notice** says a refused laser is dark and why, apart from those that didn't answer: "Truss is dark: 10.0.0.255 is a broadcast address, not one laser's. Set its own address on its card." Its words moved to `status.words/stream-on-text`; the text for lasers that didn't answer is as it was.
- **`known-interfaces`** moved from the handler to `state/extractors.clj`, since the form's subscription reads it too.
- **Limit:** a directed broadcast typed before any scan or address check has read the interfaces shows no line. It is stored, and the open refuses it.
- **Red first:** 11 failures in `projector-handlers-test` and `subs.projectors-test`, and the new UI test timed out waiting for the line.
- **The UI tests:** `add-projector-says-why-a-host-is-refused-test` replaces the Add Manual half of `a-broadcast-host-is-refused-where-it-is-typed-test`, which waited for the notice. It also checks that the line shows whole and the button stays in the window.
- **Green:** 10 focused unit namespaces (183 tests) and `setup-dialogs-test`, `projector-drivers-test` and `rig-strip-test` headless (65 tests); kondo and the reflection check are clean.

## Third round: the two reviews (`review-wave3-hosts-light.md`, `review-wave3-hosts-failure.md`)

| Finding | What changed |
|---|---|
| light H1 | a broadcast address an interface reports is ignored when one of its own /31 or /32 networks holds it. `host_test.clj` runs every prefix with the broadcast address the OS reports, and with none. The macOS limit is in `docs/OUTPUT_DRIVERS.md`; the option stays off |
| light H4, failure F6 | `.setBroadcast` is inside `open`'s `try`; the two leak checks need the sockets to have been made, and a new test makes the call throw |
| failure F1 | done in the second round |
| failure F2 | below |
| failure F3 | `idn-host/ipv4-bits` and `on-network?` are the one arithmetic, and `status/words.clj`'s copy is gone. A network without a prefix holds nothing; `words/on-networks?` threw on one |
| failure F4 | `words_test.clj` feeds `idn-host/refusal-message` to `laser-error` |
| failure F5 | an unreadable list is logged once until it reads again, whoever reads it |
| light H2, H3, failure F7 | this note is corrected above; H1's Windows step times one listing |

**F2: what is listed when, and why the rule still holds.** After a failed send the driver lists the interfaces only for a new address, or when the OS refused the send: a `BindException`, or "Permission denied" in the text (Windows gives that as a `SocketException`; a Linux in another language words it otherwise, but as a `BindException`). "No route to host", "No buffer space" and the rest never list, so the dark frame doesn't wait for one.
- An address that was never accepted is still checked before any packet, at open and after every look-up.
- An accepted address turns into a broadcast address only when this computer's networks change. `SO_BROADCAST` is off, so the OS then refuses every packet to it, and that refusal is what brings the check and its sentence.
- So what is lost is only a second look that the OS's refusal already covers. This leans on the OS as before: *Ran* on macOS, *Read* for Linux and Windows, and H1's step tests both.
- When the OS refused the send, the dark frame still waits for a listing, at most once a second. If the address is a broadcast one the OS would refuse the dark frame too; behind a firewall that refuses now and then, it costs one listing (about 3 ms on this Mac, by the review).

**Red first:** `host_test` 1 (`10.0.4.8/31`), `driver_test` 4 (the socket that can't be set up, and "No route to host", "No buffer space" and "Network is unreachable", each of which listed a second time), `networks_test` 1, `words_test` 1 error (the missing prefix). The three OS refusals listed twice before the change as well. F4's test and the stricter leak checks pin what already held.

**Green:** 15 focused namespaces, 351 tests, the output walk at its default seeds among them; kondo and the reflection check are clean. The scorecard wasn't run again: `send-frame!` is unchanged, and only the look-up after an error differs. No UI code changed.
