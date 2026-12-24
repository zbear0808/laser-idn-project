# As built: hosts lane, wave 4 (D10 taken back: B, a broadcast or multicast host is allowed, with a warning)

## The contract

`10.0.0.176/24` is this computer's network in the examples. "Shared" is a limited or directed broadcast address or a multicast one, by the arithmetic wave 3 left in `idn/host.clj`.

| Host | Stored | Sent to | Warned about |
|---|---|---|---|
| `10.0.0.5`, `127.0.0.1`, `::1`, `truss.local` | yes | yes | no |
| `255.255.255.255`, `4294967295`, `224.0.0.1`, `239.255.0.1`, `ff02::1` | yes, as typed | yes | always |
| `10.0.0.255`, `10.0.0.0` | yes, as typed | yes | once a scan or an address check has read the interfaces |
| a name that resolves to one of those | yes | yes | once its address check has looked it up; not in Add Manual, which looks nothing up |
| `192.168.7.255`, on no network of this computer | yes | yes | no: it can't be told from a unit's |

- **The warning never blocks.** It is on the card's check line (after a check, and after the fps while it streams), under Add Manual's host with Add on, and a Check rig row while the laser is on.
- **Stream on** says nothing of a shared host that didn't answer: no unit answers from such an address, so "check its cable" would be wrong. A check that failed is still named.
- **A name that isn't found** still fails `:open`, which leaves no socket and is tried again every `REOPEN_MS`.

## How it works

- **`idn/host.clj`** keeps wave 3's arithmetic and says which addresses are shared (`typed-shared`, `reach-shared`). It refuses nothing.
- **The driver** looks the host up at `:open` and after a failed send, and sends there. `SO_BROADCAST` is on for every session: a name may move to a broadcast address, a network may be joined later, and macOS wants it for both ends of a /31. So the /31 limit of wave 3 is gone too. The close pair still goes where the last frame went.
- **Check rig's row** (`:shared-address`, a warning) reads the host as written, or what the last check of that same host resolved it to, against the newest interface list. Its fix turns the laser off; the row itself opens the card.
- **While it streams** the card says "Streaming · 60.0 fps · broadcast address" where it would have said "no answer".
- **Gone:** the refusal at open and where a host is typed, `RECHECK_MS`, the driver's interface listing, the "is dark" notice, the card's "Broadcast address" error and the OS-refusal hint about one.
- **Kept from wave 3:** the arithmetic, the one interface reader and its log-once, the socket closed when `:open` fails, the once-a-second retry of a name that isn't found, no close pair from a session that sent no frame.

## macOS and a large frame

*Read*, not run, in Apple's `bsd/netinet/ip_output.c` (`DROP_REASON_IP_BROADCAST_TOO_BIG`): macOS doesn't fragment a packet to a broadcast address, and a send larger than the MTU fails with "Message too long". A frame is one packet, so on Ethernet one over about 200 points at 8-bit colour fails there, as it did before wave 3. A 1,000-point cue is therefore dark or broken up on a macOS broadcast host. Multicast and unicast packets are fragmented, so they work. The card now says "Frame too big" with what to do, and H1 has the step for all three OSes. Splitting a frame over several IDN messages would lift the limit; that changes the wire, so it isn't done here.

## Deviations

- **`views/components/rig_strip.clj`** is edited though wave 3's list doesn't have it: the streaming line is there.
- **Stream on's notice** leaves a shared host out, which the brief doesn't name: "check its cable" would be a false alarm at every Stream on.

## Checks

- **Red first:** 35 failures and 1 error in `idn.driver`, `projector-handlers`, `output-lifecycle`, `rig-check` and `subs.projectors`; 7 of the failures were the new test's own mistake (its state had no port), fixed after. `host_test` and `words_test` name the new fns, so they had no red run, and nor did the card's streaming line or the UI tests.
- **Unit, focused:** the driver, host, reference, words, networks, discovery, handlers, subs, Check rig, card, `events.core`, engine, lifecycle, `docs`, `comments` and `or-defaults` namespaces and the output walk at its default seeds, green.
- **UI, headless:** `rig-strip-test`, `setup-dialogs-test` and `projector-drivers-test`: 65 tests, green.
- **kondo** and the **reflection check:** clean.
- **No packet was sent to a real broadcast or multicast address:** the tests catch the send and read the address and the socket's option.
- No safety-stage file is touched, and no frame changes, so there is no contact sheet.

## Left

- H1's step, on each OS.

## Second round: the review (`review-wave4-r2-hosts-structure.md`, S1 to S3 and the README)

This replaces what "How it works" says of `reach-shared`, `unanswered-note` and Check rig's own reader.

- **S1, one reader:** `idn-host/shared-host` takes the laser's host now, its last check and the newest interface list. A check of another host counts for nothing (`check-of`). The card, Check rig, Stream on's notice and the scan all use it. The cards also drop such a check whole, so a stale "No answer from ..." or "Answers" goes after an undo too.
- **The card needs no check to warn:** an undo back to a broadcast host shows the warning at once, and so does one loaded from a file, once the address is known to be shared. A running check still shows "Checking ...", and a unit that answers wins.
- **S3:** the sentence is `idn-host/shared-text`, used by the card, Add Manual and Check rig.
- **S2, the scan:** a laser on a shared host keeps its host and port, with no "moved" notice and no second card. `:last-scan :moved` leaves it out. The scan's own interface list decides, or the last one read when the scan's is empty. A name counts when its check found it shared.
- **Undo and Redo after a scan:** a scan also writes a unit's new address into the undo history. That is kept, but decided per history step (`found-in-scan`): Undo of a typed broadcast host goes to the unit's new address, and Redo goes back to the broadcast. So `match-discovered` still lists the unit's address under `:moves`, and the handler leaves the hosts that stay. The reviewer's fix would have dropped the move, and Undo would have gone to the old address.
- **"Wasn't found":** a scan can't find a shared host by its address, and before this fix the move hid that. Such a laser is no longer called missing on its card or in the header. This closes the item that was under Left.
- **README:** First light, step 2, says such an address works and what the warning means.

**Red first:** 17 failures in 2 new tests, `scan-leaves-a-broadcast-host-test` (13) and `a-card-warns-of-the-host-it-has-now-test` (4). `host-line-test`, `host-note-test` and `shared-host-test` came with the new fns and have no red run; they replace `check-of-a-shared-address-test` and `unanswered-note-test`.

**Green:** 12 focused unit namespaces, and `rig-strip-test`, `setup-dialogs-test` and `discovery-drivers-test` headless; kondo and the reflection check are clean.
