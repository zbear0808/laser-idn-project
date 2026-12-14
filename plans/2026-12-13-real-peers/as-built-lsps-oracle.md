# As built: lane B, the LSPS oracle

Branch `real-peers/lsps-oracle`, base `real-peers/integration` (`69a99374`). Plan: `00-plan.md` §4 B.

## Step 1: the clean-room reading of §3

Written from `docs/OUTPUT_DRIVERS.md` §3 (and the §1.4 and C-12 it cites) before reading `src/laser_show/output/lsps.clj`, `sample_format.clj` or the old `lsps_receiver.clj`. Each place below is one where §3 made the receiver guess; the guess the new receiver makes is after the arrow.

1. **Unknown flag bits.** "The other bits are 0" says what the sender does, not what a receiver does with a 1 there (ignore the bit, ignore the packet, or fail). → the decoder keeps the byte; any bit other than 0 and 1 is a `:flags` violation. Also unsaid: whether `LAST` and `CLOSE` can be set together. → no: a `:flags` violation.
2. **A count that disagrees with the datagram length.** §3.2 says a datagram is "a 20-byte header followed by points", and the Python reads `count` points and ignores what's after. Whether trailing bytes are allowed, and what a datagram too short for its count means, is unsaid. → the datagram is exactly `20 + 10 × count` bytes; shorter or longer is a `:length` violation, and decode returns it rather than throwing.
3. **Total and duration within a frame.** Only example 2 says "each one says total 600 and duration 23,960 µs". → both stay put across a frame's packets (`:total`, `:duration` violations).
4. **Frame numbers.** The header says +1 for every frame sent, but §3.4 says "frame numbers may skip". → on loopback with no loss, consecutive frames' numbers go up by exactly 1 mod 65,536 (`:frame-number`), and every packet of a frame has the same number. "Wraps" doesn't say at what: → at 16 bits, 0xFFFF to 0, like the sequence.
5. **First values.** "Both counters start at 0 each time the stream starts", but §3.6 says a bridge may start at any time. → the first packet the receiver sees sets both counters (tests reset them to 0xFFFE or 41); after a CLOSE the next packet must have sequence 0 and frame 0.
6. **A sender restart without CLOSE** (a crash, or a reopen whose close packet was lost). Whether the receiver should treat a sequence back at 0 as a new stream is unsaid. → on loopback it's a `:sequence` violation; only CLOSE starts a session.
7. **Sequence reordering and duplicates.** L-2 says "+1 per packet", but UDP may reorder or repeat, and §3.2 says a close sent from a second socket may come from another port. → loopback keeps order; any step other than +1 mod 65,536, a repeat included, is a `:sequence` violation. The receiver doesn't key sessions by source port.
8. **Liveness, 200 ms vs 1 s.** §3.2 says the sender is never quiet for much more than 200 ms; §3.4 says go dark after 1 s. Which one a bridge should rely on is unsaid. → 1 s is the bridge's timeout and 200 ms is what the sender does; the oracle checks neither (it's timing, not wire layout).
9. **IPv6 sizes.** 65,507 is IPv4's largest UDP payload; IPv6's is 65,527 without jumbograms. → the same 120–65,507 bounds whatever the address family.
10. **Packet fill.** "Up to" `floor((max-packet-bytes − 20) / 10)` points: whether every packet but the last is full is unsaid (example 2 shows it). → the oracle checks only L-3's size bound, not fill.
11. **A non-empty frame's packets with count 0, or an index past the total.** → a `:count` / L-1 violation.
12. **Duration values.** An empty frame lasts one frame interval at an fps the receiver doesn't know; "at least 1" for a non-empty frame. → a frame's duration is at least 1 µs (`:duration`); its exact value isn't checked by the oracle.
13. **Coordinate −32768.** The range is −32767 … 32767, so the signed 16-bit value −32768 never comes. → a `:point` violation (L-4, E-2's exact endpoints).
14. **Bad magic or version.** §3.4 tells a bridge to ignore them; our sender never sends them. → the oracle decodes them to a `:magic` / `:version` violation, and drops nothing silently.
15. **The close packet's fields.** Example 4 lists frame number, total, count and duration as 0 but not the index; §3.2 says index 0 too. → all five 0 and no points, else `:close`.
16. **After CLOSE.** "It is the last packet of the stream." → a packet after CLOSE starts a new stream at sequence 0 and frame 0.
17. **The stuck send and the close from another socket.** If the stuck packet goes out after the close, the receiver sees a packet after CLOSE whose sequence isn't 0. → a `:sequence` violation: tests don't drive that path through the receiver.

## Step 2: the sender and the old receiver, read after

`src/laser_show/output/lsps.clj` against the guesses above. The doc wasn't wrong anywhere; it was silent. One place, the duration cap, the sender does something §3 didn't say.

| # | The sender | Doc or sender? |
|---|---|---|
| 1 | Flags are `FLAG_LAST`, `0` or `FLAG_CLOSE`, never both | doc silent; now says so |
| 2 | `send-buffer!` sets the datagram's length to the buffer's position: exactly 20 + 10 × count | doc silent; now says so |
| 3 | total and duration are computed once per `send-frame!` | doc silent (example 2 only); L-1 now says so |
| 4 | `next-frame!` is taken once per `send-frame!`, before the lock, empty frames included; a send that throws still used it. Wraps at 0xFFFF | doc silent on failed sends; now says a failed send leaves a gap |
| 5 | `:next-sequence` and `:next-frame` start at 0 in `open` | as the doc says |
| 6 | Every `:close!` sends CLOSE once, no retry: on Stop, and when the projector restarts because its `fingerprint` (`output_runtime.clj`) changes. `lsps.clj` never throws `{:reopen? true}`, so a failed send takes §1.4's error path and the same session goes on (a sequence gap, no CLOSE). No CLOSE only when the app dies, or the packet is lost or its send throws. Each `open` has a new unbound `DatagramSocket`, so a new ephemeral source port | doc silent; now says so |
| 7 | `next-sequence!` is taken before `.send`; a failed send's number is skipped, a stuck one's may be (not if it finishes as `close!` times out); no packet is resent, a frame sent again gets new numbers. The stuck-close path closes the socket first, then sends CLOSE from a new socket, so CLOSE still comes last | doc silent; now says so |
| 8 | the keepalive is the engine's (§1.4), not the driver's; a slow frame provider holds the stream | doc now says 1 s is the bridge's timeout over a 200 ms keepalive that holds while frames come in time |
| 9 | `MAX_PACKET_BYTES` 65,507, "the largest UDP payload over IPv4", for any host; `InetAddress/getByName` can return IPv6 | doc now says the same bounds hold for IPv6 |
| 10 | each packet but the last carries `points-per-packet` | doc now says so |
| 12 | duration is `stream/frame-scan-duration-us`: `scan-duration-us` is capped at 0xFFFFFF (IDN's 24-bit field), though LSPS's field is 32 bits | **the sender does something the doc didn't say**; doc now states the cap, and the owner is asked whether LSPS should keep IDN's cap (below) |
| 13 | `sample-format` clamps to ±32767 | as the doc says |
| 15 | the close packet's frame, total, index, count, duration are 0 | example 4 now names the index and gives the bytes |

The old receiver, compared: it required `laser-show.output.lsps` (for `POINT_BYTES`); `decode` threw under 20 bytes and counted points from the bytes left, so a truncated or padded datagram decoded silently; `frames` removed CLOSE packets and grouped by frame number, so session 1's partial frame 0 and session 2's frame 0 merged into one; `violations` had no frame-number, duration-within-a-frame, close-fields, LAST+CLOSE or −32768 check, and accepted any sequence after a CLOSE. It recorded each datagram's source `:port` and `:ns`; no user reads either, so the new one records `:bytes` only.

## Commits

- `25c079a5` test(lsps): a receiver written from docs/OUTPUT_DRIVERS.md §3 alone
- `1fb4378e` test(lsps): expected points and headers as literals from §3.2 and §3.3
- `efccbfe5` docs(lsps): §3 says what the sender does where a receiver had to guess
- `92e35ead` refactor: deslop real-peers/lsps-oracle

## Tests run

- Red: `laser-show.output.lsps-test` with the new tests and the old receiver put back: 33 failures, 5 errors (decode throws on short datagrams, no `:violation`, the rule cases, two sessions' frames merged).
- Green: `laser-show.output.lsps-test` 18 tests, 932 assertions; `laser-show.backend.output-lifecycle-test/lsps-projector-streams-test`; headless `laser-show.ui-test.projector-drivers-test/lsps-projector-streams-from-the-ui-test`, `laser-show.ui-test.discovery-drivers-test/discovered-driver-streams-test`, `laser-show.ui-test.addons-settings-test/addon-driver-appears-and-streams-from-the-ui-test` (reads `:received`); `laser-show.docs-test`; `laser-show.comments-test`; kondo on `src test scripts` at warning: 0. No src touched, so no reflection check; the receiver loads with `*warn-on-reflection*` and no warning.

## Deviations

- `output_lifecycle_test.clj`'s LSPS test needed no change: its expected points were already literals.
- Violation maps are `{:rule :packet :detail}` (plus `:sequence` or `:frame` where they apply); the old `{:rule :sequence :sequence :detail "after n"}` changed, and the one test that pinned it with it.
- New `duration-is-capped-at-24-bits-test` pins the sender's 0xFFFFFF cap, so a change to it (question 1) shows.
- The receiver's checks are listed in its tests (`violations-name-each-rule-test`), not its docstring: the comments test caps a var's docstring at 3 lines.

## What's left

- The owner's questions below. §3.5's Python reads `count` points without checking the datagram's length, so a short datagram from elsewhere raises `struct.error` in it; it waits on question 2.

## Questions for the owner

1. **The duration cap.** The sender caps LSPS's duration at 0xFFFFFF µs (16.8 s) because it reuses IDN's `stream/scan-duration-us`, though LSPS's field is 32 bits. It only bites below about 3,906 pts/s with a frame of over 16,778 points (at 1,000 pts/s, 65,535 points say 16,777,215 µs, not 65,534,000). Keep it (§3.2 says so now), or give LSPS the uncapped value (a sender change)?
2. **A size that isn't 20 + 10 × count.** The sender never sends one. Should §3.4 tell a bridge to ignore such a datagram, and §3.5's Python check `len(data)` before it unpacks (it raises `struct.error` on a short one today)?
3. **A stream that restarts without CLOSE** (the app was killed). §3.4 leaves it to the 1 s timeout. Should it also tell a bridge that sequence 0 with frame 0 at index 0, from a new source port, is a new stream?
4. **Unknown flag bits.** Should §3.4 say what a bridge does with one: ignore the packet, or ignore the bit?

## Fix round 1 (the integrator's review)

- `e98606fe` docs(lsps): §3.2 says CLOSE comes on Stop and when the projector restarts (its `fingerprint` in `output_runtime.clj` changes), not before a reopen: `lsps.clj` never throws `{:reopen? true}`, so after a failed send the same stream goes on with a sequence gap. A stream also ends without CLOSE when the close packet can't be sent (once, no retry). "Nothing is sent twice" is now "No packet is resent: a frame sent again gets new numbers". A stuck send's sequence number "may be" skipped. Table rows 6 and 7 above say the same.
- `eaed9cf5` fix(test): `receive-loop` ended on any `SocketException`; it now ends only on a closed socket. Red first: `receiver-outlives-a-socket-error-test` (a proxied socket that throws once on an open socket) received `[]`, not `[[1 2 3]]`. The scan-rate and 24-bit-cap tests assert their packet count, so `every?` can't pass on none. `violations` binds `close-problems` once; the rule test's `rules` arities share one body.
- `92c6d5b1` deslop: lsps-test imports `DatagramPacket`, `InetAddress`, `SocketException`.
- Green: `lsps-test` (19 tests, 939 assertions), `output-lifecycle-test/lsps-projector-streams-test`, headless `projector-drivers-test/lsps-projector-streams-from-the-ui-test`, `docs-test`, `comments-test`, kondo on `src test scripts` at warning (0).
