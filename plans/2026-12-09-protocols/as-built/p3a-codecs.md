# As built: lane `p3a-codecs` (P3a-1, P3a-2, P3a-3)

Branch `protocols/p3a-codecs`, based on `protocols/plan` 89d2dd63. Plan: `03-phase-p3-dmx-artnet-sacn.md` §7.1, §7.3, §8 P3a.

## Commits

| Commit | Subject |
|---|---|
| 90d3d3ed | lint: dmx/ joins core-code, pure-code and handler-free; Art-Net 4 and E1.31 citations stay |
| 97a708fe | feat(dmx): Art-Net 4 and E1.31 codecs, pinned to the specs' tables (P3a-1) |
| 620a73ff | feat(dmx): merge a universe's sACN and Art-Net sources, and say when it is lost (P3a-2) |
| 460c6f59 | feat(dmx): a universe's bytes as control changes and hysteresis presses, with a seeded walk (P3a-3) |
| f8a61907 | refactor: deslop protocols/p3a-codecs |
| 7304c53b | fix(dmx): the merge never refuses a higher priority, discards a stale Stream_Terminated, and doesn't lose what it brings back (fix round) |
| 26751115 | refactor(dmx): one dmx.bytes for the codecs' readers, rejected and check!; cite each constant (fix round) |
| a4ea53a7 | refactor(dmx): the merge's protocol differences in one policy map; Art-Net flags a refused third source (fix round) |
| 1b0db208 | docs: DMX_ARTNET_SACN.md, the contract for reading Art-Net 4 and E1.31 (fix round) |

## Fix round (integrator; reviews `review/wave1-dmx-codecs.md` and `review/wave1-quality.md`)

| Finding | What changed | Test, red then green |
|---|---|---|
| codecs 1: a higher priority refused at the 16-source cap (§6.2.3) | The cap counts only sources at or above the new packet's priority. Below it, the lowest priority's oldest source (then the smallest CID) is let go to make room. | `merge-test/sources-exceeded-test`, two new cases |
| codecs 2: an out-of-sequence Stream_Terminated acted on (§6.7.2) | The sequence check runs before termination. | `stream-terminated-is-loss-test` |
| codecs 3: a universe in both `:lost` and `:universe-bytes` | A universe the same step brings back is dropped from `:lost`. `step`'s docstring says expiry comes first. | `data-loss-after-2500ms-test`, two cases |
| codecs 9: Terminated with Preview set was ignored | Termination comes before the Preview check, so it is data loss. | `stream-terminated-is-loss-test` |
| codecs 10: per-universe sequences | Test only; already keyed per universe. | `sacn-sequence-test` |
| codecs 11: `in-sequence?` threw on nil | nil means no packet before, so it returns true. | `sacn-test/sequence-window-test` |
| quality 5: protocol branches spread through merge | A `policies` map (universe and source keys, the entry kept, the rank, sequencing, the cap, loss and drop timeouts), plus `put-universe` and `lose-universe`. Art-Net now flags `:exceeded?` when it refuses a third source, as sACN does. A source entry keeps `:source-name`. | the Art-Net flag: `artnet-two-sources-third-ignored-test` |
| quality 6: copied readers | `dmx/bytes.clj`: `u8`, `u16be`, `u16le`, `u32be`, `rejected`, `check!` (names the packet). | none: no behaviour change |
| codecs 8 and the edges nit | Each length and option-bit constant cites its section; edges binds its press and release conditions once. | none |
| codecs 6: contract doc | `docs/DMX_ARTNET_SACN.md` | `laser-show.docs-test` |

`artnet-loss-timeout-ms` is now its own public constant in `laser-show.dmx.merge`, still 2500 (owner question 3).

Runs:
- Red: `-n laser-show.dmx.merge-test -n laser-show.dmx.sacn-test` gave 8 failures and 1 error; then `merge-test` with the Art-Net flag assertion gave 1 failure.
- Green: all five `dmx.*` namespaces with `comments-test`, 58 tests, 317 assertions. `docs-test`: 5 tests.
- kondo `src test scripts` at warning: 0/0. `clj -M:mac-arm:reflection`: passed.
- Deslop on the round's diff (kondo with `:unused-binding` on, comments) found nothing more.

## Specifications used

Kept in `/Users/zubair/Documents/github/laser-idn-worktrees/specs/`, not committed (both are copyright, all rights reserved).

| Spec | Edition | Where from | sha256 |
|---|---|---|---|
| Art-Net 4 | Protocol Release V1.4, Document Revision 1.4dp, 23/10/2025 (Artistic Licence) | `https://art-net.org.uk/downloads/art-net.pdf` | `1df8ce6571482b2b6ac53a334f3ce422dd5b19af14893fbfccd37bf144f8ca6a` |
| ANSI E1.31 | 2018, CP/2014-1009r6a (ESTA), stamped SUPERSEDED | `https://tsp.esta.org/tsp/documents/docs/E1-31-2018.pdf` | `00f1569700fd99137ddfa25cdffda5fb5f6d42f651f566bbc8305cb21dff1a9c` |

**E1.31-2025 (the current edition, published 2026-01-05) was not read.** ESTA's TSP serves it only after an email sign-in (`downloaddoc.php`, standard id 751). I didn't sign in for the owner. Its listing says "This revision includes support for IPv6 as well as IPv4", but 2018 already has IPv6 (§9.3.2), so whether any IPv4 field changed is unknown. The codecs follow 2018; see Questions.

## What was built

- `laser-show.dmx.artnet`: `decode [b len]` → `:dmx` (with `:protocol :artnet`), `:poll`, `:timecode`, `:sync`, `:trigger`, `:ignored {:opcode}` (OpNzs, OpPollReply, every other opcode), or `:rejected {:reason}` (`:short :id :prot-ver :length :port-address`). `encode-dmx`. Constants `port`, `op-poll`, `op-poll-reply`, `op-dmx`, `op-sync`, `op-time-code`, `op-trigger`.
  - `:timecode` without `:op` is exactly `{:stream-id :frames :seconds :minutes :hours :type}`, unchecked (P2's hub checks the ranges; pinned in `art-timecode-decode-test`).
- `laser-show.dmx.sacn`: `decode [b len]` → `:dmx` (`:protocol :sacn`, `:cid` a UUID, `:source-name`, `:priority`, `:sync-address`, `:seq`, `:preview?`, `:terminated?`, `:force-sync?`, `:universe`, `:data`), `:discovery`, `:ignored` (a Synchronization Packet; an alternate START Code, unless Stream_Terminated), or `:rejected {:reason}`. `encode-data` (every key required), `multicast-group`, `in-sequence?`, `port`, `discovery-universe`, `network-data-loss-timeout-ms`.
- `laser-show.dmx.merge`: `empty-state`, `step [state packet now-ms]`, `expire [state now-ms]` → `{:state :universe-bytes {[:sacn 1] <512 bytes>} :lost [[:sacn 2]]}`; `max-sacn-sources` 16.
- `laser-show.dmx.edges`: `step [prev bytes pressed]` → `{:changed [[ch value]] :presses :releases :pressed}`, value byte/255; `release-all`; `press-level` 128, `release-level` 64.
- kondo: `dmx` in the `core-code`, `pure-code` and `handler-free` filename patterns.

## Tests run (focused only)

| Run | Result |
|---|---|
| `clj -M:mac-arm:test -n laser-show.dmx.artnet-test`, before the ns | red: Could not locate `laser_show/dmx/artnet.clj` |
| same, after | 10 tests, 51 assertions, green (after the deslop: same tests, one opcode fewer) |
| `-n laser-show.dmx.sacn-test`, before / after | red (no ns) / 25 tests, 92 assertions, green |
| `-n laser-show.dmx.merge-test`, before / after | red (no ns) / 10 tests, 48 assertions; one failure first, a wrong expected value in the test (200 for the in-sequence packet's 7), fixed in the test |
| `-n laser-show.dmx.edges-test -n laser-show.dmx.edges-fuzz-test`, before / after | red (no ns) / 4 tests, 14 assertions, green |
| walk mutation check: release at `< 64` | all three default seeds fail, shrunk to 2 steps; reverted |
| all five `dmx.*` namespaces with `laser-show.comments-test` | 58 tests, 300 assertions, green |
| `clj -M:kondo --lint src test scripts --parallel --fail-level warning` | 0 errors, 0 warnings |
| `clj -M:mac-arm:reflection` | passed; no warning in `dmx/` |

The merge and edges commits left `comments-test` red (private docstrings on test helpers) until f8a61907.

## Deviations, and why

1. **`test/laser_show/test_support/source_comments.clj` edited (one line)**, a file the brief doesn't give this lane: the spec-citation pattern gains `Art-Net 4|ANSI E1\.31-\d{4}`. Without it `comments-test` fails on every constant's citation, and the brief says each constant cites its section. If `p2-smpte` widens the same pattern, the integrator merges the two alternations.
2. **merge's result**: `:universe-bytes` is a map `{universe-key bytes}` and `:lost` a list of universe keys, not `[source …]`. Data loss is per source *and* universe (E1.31 §6.7.1), one packet's expiry can touch other universes, and the app goes dark per universe (Q-PR-3-g). Each universe's sources, with name, priority and last packet, stay in `:state` for the status line.
3. **`expire`** is public beside `step`: a silent source sends no packet, so the node has to call it on a timer.
4. **edges' value** is the byte over 255 (0.0..1.0), not the raw byte, so the conversion has one home and a test (128 → 0.50196).
5. **Not built, left to their steps:** `encode-poll` and `encode-poll-reply` (P3a-6, P3c-2), `encode-discovery` (P3c-3), an OpPollReply decoder (P3c-2; it decodes as `:ignored` today), ArtTrigger's 512-byte Payload (read for length only, not returned).
6. **An alternate START Code** (such as 0xDD, per-address priority, which ETC desks send beside their 0x00 packets) is `:ignored` in `decode`, not in the merge, so it never reaches the merge as levels. A Stream_Terminated packet is data loss whatever its START Code.

## Readings the specs leave to the receiver (conservative, each tested)

- **Art-Net Port-Address 0** is refused (`:port-address`): "valid range is 1 – 32,767. The value of zero is deprecated" (Universe Addressing). Many desks still default to 0:0:0. See Questions.
- **An odd ArtDmx Length** is read: "should be an even number" binds the sender. The encoder only sends even lengths of 2 to 512. Length 0, past 512, or past the packet is refused.
- **ArtTrigger** needs its full 530 bytes (the Payload is "a fixed length array of 512").
- **E1.31 PDU lengths** must run exactly to the packet's end, with flags 0x7 (§5.4, §6.1, §7.1, §8.1), and the Property value count must equal the slots present (§7.6).
- **E1.31 source-SHALLs refused on receipt:** a priority past 200 (§6.2.3), a universe outside 1..63999 (§6.2.7, so a data packet on 64214 too), a source name with no null in its 64 octets (§6.2.2), more than 512 slots (§7.7), an unsorted discovery list (§8.5).
- **An out-of-sequence sACN packet** (§6.7.2) doesn't refresh its source's data-loss timer: it is discarded whole.
- **Art-Net loss** uses sACN's 2.5 s (the plan's choice, overview §7.2). Art-Net 4 lets an unchanging input re-send every ~4 s (ArtDmx; 800–1000 ms only recommended), so a compliant node at 4 s would flap between live and lost. See Questions.
- **Art-Net's 10 s hold** is counted from the failed source's last packet. The spec doesn't say when a source "fails". Merge is HTP: LTP needs ArtAddress, which is out of scope. ArtAddress AcCancelMerge isn't read.
- **sACN sources past 16 a universe** (superseded by the fix round: the cap counts only sources at or above the new one's priority) are refused, and the universe is flagged `:exceeded?` until one leaves. §6.2.3.3 discourages arbitration that depends on start-up order, and §6.2.3.4–5 say the limit and resolution SHALL be declared in user documentation (see Requests).
- **ArtSync** is decoded but not acted on ("should transfer to synchronous operation" is a node's SHOULD). The app isn't a DMX output.

## What's left (other lanes)

- p3a-node: the sockets, filtering to the listened universes before `merge/step` (the merge keeps every universe it is fed), `:from` on Art-Net packets, a timer for `merge/expire`, counting `:rejected`, and P3a-9 (`:timecode` → `timecode-hub/on-artnet-tc!`).
- The integrator: the AGENTS rows and the reflection `hot` pattern (Requests), `DMX_FUZZ_SEEDS=200`.

## Requests for other lanes (integrator)

- AGENTS.md directory table, after `djlink/`: `| \`dmx/\` | Art-Net 4 and sACN (E1.31) as data: the codecs, merging a universe's sources, the press edges. Pure |`
- AGENTS.md Type hints list: `idn/`, `backend/`, `output/`, `animation/`, `routing/`, `services/`, **`dmx/`** and `views/components/preview.clj`.
- `test/laser_show/reflection_check.clj` `hot`: `laser_show/(idn|backend|output|animation|routing|services|dmx)/.*`. It passes today with `dmx/` outside `hot` (0 warnings).
- User documentation (p3a-ui's DMX Settings help or the README), E1.31 §6.2.3.4–5: the statement in `docs/DMX_ARTNET_SACN.md` §4. Its 16-source rule now counts only sources at or above the new one's priority, and the statement says so.

## Questions for the owner

1. **E1.31-2025:** sign in at tsp.esta.org (free, an email) and drop the PDF into `specs/`, so a lane can check it against 2018 before the node ships? Until then the codecs follow 2018.
2. **Art-Net Port-Address 0:** refuse it, as the spec's "valid range 1 – 32,767" reads (the current build), or accept it as merely "deprecated"? Refusing means a desk left on 0:0:0 sends nothing the app hears.
3. **Art-Net data-loss timeout:** keep 2.5 s, which goes dark on a node that re-sends every 4 s as Art-Net 4 allows, or use more than 4 s for Art-Net only?

## Fix round 2 (the owner's answers, 2026-12-12 round 2)

| Decision | What changed | Test, red then green |
|---|---|---|
| Q-PR-3-j: Art-Net loss timeout 10 s | `laser-show.dmx.merge/artnet-loss-timeout-ms` is 10000, citing Art-Net 4 Data Merging. It is the Art-Net policy's loss and drop timeout, replacing the separate 10 s hold. sACN keeps 2.5 s. Still dark on loss. | `merge-test/data-loss-after-2500ms-test`: a source re-sending every 4 s stays live; lost at 10 s, not 9,999 ms |
| Q-PR-3-k: Port-Address 0 read, never sent | decode reads it; the merge takes `[:artnet 0]`; `encode-dmx` still refuses 0 | `artnet-test/port-address-range-test`; merge-test's Port-Address 0 case |
| Q-PR-3-l: E1.31-2018 | none | none |

The encoder already refused 0 (`art-dmx-encode-fields-test`); `port-address-range-test` now pins it too.

Runs:
- Red: `-n laser-show.dmx.merge-test -n laser-show.dmx.artnet-test` gave 4 failures. Green after: 20 tests.
- `docs/DMX_ARTNET_SACN.md`: the three questions are now decided (§5), with their reasons.

Questions for the owner 2 and 3 above are answered: Port-Address 0 is accepted, and the Art-Net timeout is 10 s. Question 1 is deferred: stay on 2018.
