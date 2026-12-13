# DMX in: Art-Net 4 and sACN (E1.31)

How the app reads Art-Net 4 and sACN (ANSI E1.31), and where it reads the specifications one particular way. This is the contract for the pure DMX code in `src/laser_show/dmx/`: `laser-show.dmx.artnet/decode`, `laser-show.dmx.sacn/decode`, `laser-show.dmx.merge/step` and `laser-show.dmx.edges/step`. The plan is `plans/2026-12-09-protocols/03-phase-p3-dmx-artnet-sacn.md` (P3a).

The owner's rule (2026-12-12) is to abide strictly by the specifications. Received data that breaks a MUST or SHALL is dropped and counted, never fixed up: decode returns `{:op :rejected :reason …}`. A reading taken where a spec is silent, or a SHOULD the app doesn't follow, is listed below with its reason.

## 1. Editions read

| Spec | Edition | Source | sha256 |
|---|---|---|---|
| Art-Net 4 | Protocol Release V1.4, Document Revision 1.4dp, 23/10/2025 (Artistic Licence) | https://art-net.org.uk/downloads/art-net.pdf | `1df8ce6571482b2b6ac53a334f3ce422dd5b19af14893fbfccd37bf144f8ca6a` |
| ANSI E1.31 | 2018, CP/2014-1009r6a (ESTA), stamped SUPERSEDED | https://tsp.esta.org/tsp/documents/docs/E1-31-2018.pdf | `00f1569700fd99137ddfa25cdffda5fb5f6d42f651f566bbc8305cb21dff1a9c` |

**ANSI E1.31-2025**, the current edition (published 2026-01-05), is not yet checked. The owner decided to stay on 2018 and check 2025 later (Q-PR-3-l, 2026-12-12). ESTA serves 2025 only after an email sign-in.

Neither PDF is in the repo, because both are copyright. Agents keep them in the shared specs folder beside the worktrees.

Art-Net™ Designed by and Copyright Artistic Licence. Art-Net 4 requires this credit in the user guide (Credits).

## 2. What each packet decodes to

- **Art-Net** (`laser-show.dmx.artnet/decode`):
  - Decoded: ArtDmx (`:dmx`), ArtPoll (`:poll`), ArtTimeCode (`:timecode`), ArtSync (`:sync`) and ArtTrigger (`:trigger`, without its Payload).
  - `:ignored` with its opcode: OpNzs, OpPollReply and every other opcode.
  - Checked: the ID, ProtVer 14 or more, and only the minimum lengths (General Notes); extra bytes at the end are ignored.
  - `:timecode` without `:op` is exactly the fields `laser-show.input.timecode-hub` takes, unchecked: the hub range-checks them.
- **sACN** (`laser-show.dmx.sacn/decode`):
  - Decoded: Data packets (`:dmx`) and Universe Discovery packets (`:discovery`).
  - `:ignored`: Synchronization Packets (the app does no universe synchronization; §6.5 allows this), and data under an alternate START Code.
  - Discarded as every receiver SHALL: §5.1–5.3, §5.5, §6.5, §7.2–7.5, §8.2. Also refused: what a source SHALL NOT send (below).

## 3. Readings where the spec is silent, and SHOULDs not followed

### Art-Net 4

- **Port-Address 0 is read, and never sent** (owner, Q-PR-3-k, 2026-12-12). Universe Addressing: "The Port-Address valid range is 1 – 32,767. The value of zero is deprecated to enhance sACN compatibility." Deprecated is not invalid, and many desks still default to 0:0:0, so decode reads it and the merge takes it like any other universe. `laser-show.dmx.artnet/encode-dmx` sends only 1 to 32,767.
- **A Net byte with bit 7 set is refused.** The Port-Address is 15 bits, and Net is "the top 7 bits".
- **An odd ArtDmx Length is read.** ArtDmx says the Length "should be an even number in the range 2 – 512". The SHOULD binds the sender. The encoder (`laser-show.dmx.artnet/encode-dmx`) only sends even lengths of 2 to 512. A received Length of 0, more than 512, or longer than the packet is refused.
- **ArtTrigger needs all 530 bytes.** Its Payload is "a fixed length array of 512 bytes".
- **A universe whose sources all stop goes dark, not "holds the last merge result".** Data Merging: "If both sources of ArtDmx fail, the output holds the last merge result." The app instead goes dark (Q-PR-3-g, a failure goes dark): it releases the universe's presses and sets its values to 0.
- **The loss timeout is 10 s** (owner, Q-PR-3-j, 2026-12-12). Art-Net 4 names no receiver timeout. ArtDmx lets an unchanging input re-send only "at approximately 4-second intervals" (800–1000 ms is only recommended), so sACN's 2.5 s would flap such a node between lost and live. `laser-show.dmx.merge/artnet-loss-timeout-ms` therefore takes Data Merging's "the failed source is held in the merge buffer for 10 seconds". A source silent for 10 s leaves the merge, and a universe with no source left is lost (dark). sACN keeps its 2.5 s.
- **HTP merge only.** LTP is chosen by ArtAddress, which the app doesn't read.
- **ArtAddress AcCancelMerge is not read.** Merge mode never ends by command; a third source is refused until one of the two leaves the merge.
- **ArtSync is decoded but not acted on.** "When a node receives an ArtSync packet it should transfer to synchronous operation." This is a SHOULD for a DMX output node; the app takes channel values as controls and outputs no DMX.
- **The ArtDmx Sequence isn't used to re-order packets.** Art-Net 4 offers it to receivers and requires nothing; packets are used in the order they arrive.

### E1.31 (2018)

- **What a source SHALL NOT send is refused on receipt:**
  - a priority above 200 (§6.2.3);
  - a universe outside 1..63999, so a data packet on the discovery universe 64214 too (§6.2.7);
  - a Source Name with no null in its 64 octets (§6.2.2);
  - more than 512 data slots (§7.7);
  - an unsorted Universe Discovery list (§8.5);
  - a PDU whose Flags aren't 0x7 or whose length doesn't run to the packet's end (§5.4, §6.1, §7.1, §8.1), or a Property value count other than the slots present (§7.6).
- **An alternate START Code is ignored** (§7.7, E1.11 §8.5.3.3). This includes 0xDD per-address priority, which some desks send beside their 0x00 packets. Its data never reaches the merge as levels.
- **Stream_Terminated is data loss whatever else is set** (§6.2.6 and §6.7.1: "upon receipt … shall enter network data loss condition"):
  - with Preview_Data set too;
  - under an alternate START Code.

  A packet with Preview_Data alone is not used (§6.2.6).
- **Out-of-sequence packets are discarded first** (§6.7.2). Sequences are kept per source and per universe. An out-of-sequence Stream_Terminated is discarded like any other. A discarded packet doesn't renew its source's data-loss timer.
- **Synchronization Addresses are ignored and the data is processed at once** (§6.2.4.1), since the app doesn't do universe synchronization (§11).
- **HTP among the sources at the highest priority** (§6.2.3). §6.2.3.2 leaves the merge algorithm open.
- **At most 16 sources per universe** (`laser-show.dmx.merge/max-sacn-sources`).
  - A new source is refused, and the universe flagged `:exceeded?`, only when 16 sources at or above its priority are already there.
  - Otherwise the lowest-priority source is let go to make room: among those, the one whose last packet is oldest, then the one with the smallest CID. So a higher priority is never refused.
  - The rule depends on start-up order only when 16 sources at the highest priority are already there. §6.2.3.3 discourages that kind of rule, and no other rule would bound the memory.
- **IPv4 only** (§9.4: a receiver SHALL support IPv4 and may support IPv6).

## 4. User documentation (E1.31 §6.2.3.4–5: SHALL be declared)

The DMX Settings help (or the README) states:

> sACN: the app merges up to 16 sources per universe. The highest priority wins, and sources at the same priority merge HTP (highest level per channel). If 16 sources at or above a new source's priority are already sending, the new one is ignored and Settings shows "sources exceeded" for that universe. A source that stops for 2.5 s, or ends its stream, leaves the merge; when none is left, the universe's channels go to 0 and its held presses are released.
>
> Art-Net: the first two sources of a universe merge HTP; a third is ignored, and Settings shows "sources exceeded". A source that stops for 10 s leaves the merge; when none is left, the universe goes to 0 as for sACN.

## 5. Decided by the owner (2026-12-12, round 2)

- **Q-PR-3-j, the Art-Net loss timeout: 10 s.** An unchanging Art-Net 4 source may re-send only every 4 s. Data Merging's 10 s is the spec's own timeout for a failed source. sACN keeps E131_NETWORK_DATA_LOSS_TIMEOUT, 2.5 s, and both still go dark on loss.
- **Q-PR-3-k, Port-Address 0: accepted on receive, never sent.** It is deprecated, not invalid, and desks still default to it.
- **Q-PR-3-l, the E1.31 edition: 2018.** 2025 is checked later.
