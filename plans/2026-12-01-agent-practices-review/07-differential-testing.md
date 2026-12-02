# 07. Differential testing and outside oracles

**Status:** Review, no decisions yet   **Last verified against:** 0bb4814d
**Verdict:** ADAPT   **Confidence:** High   **Effort if done:** M (1–3 days); steps 1–3 alone are S
**In one line:** Every IDN test checks the encoder against the same reading of the spec. Add outside fixtures and one outside receiver, compare decoded fields rather than bytes, and fence the fixtures off from agents.

## 1. The idea, for this repo

The Art-Net loopback is the fake DAC; the QLC+ pcaps are captures from other IDN senders and devices. "Byte for byte" doesn't carry over: correct senders differ in timestamps, config cadence, even padding (VOID with 7-octet samples and NOP with 8 are both legal). Compare decoded fields and samples, with a decoder someone else wrote.

## 2. What already exists (file:line)

- The fake DAC decodes and checks every wire test's stream (`test/laser_show/idn/fake_dac.clj:133-151`, `:291-348`), but with the encoder's own constants and parser: `stream/TAG_*` (`:66-75`), `stream/CHUNK_TYPE_FRAME_SAMPLES` (`:121`), `hello/parse-packet-header` (`:140`). It decodes no fragment's samples.
- `idn_stream_test.clj:109-129` compares tags with `stream/TAG_*`. No file in `test/` holds a literal tag word (grep for `0x4200`, `0x4010`, `0x527E`). A wrong `TAG_COLOR_RED` passes every test.
- The one hand-made Hello fixture says struct size 36 (`hello_test.clj:11-24`). The Hello draft (§4.1.2, p. 13) and a real device's reply in the Uni Bonn trace say 40.
- No capture from other software or hardware; the real-DAC check H1 is open (`plans/2026-11-25-manual-checks.md:12,20-34`).
- Pins that work: `golden.edn`, recorded before Z4 under a "never again unless" docstring (`legacy_shows_test.clj:151-161`), and planning-guide rule 10 on MIDI/OSC fixtures (`.agents/rules/planning-guide.md:29`).

## 3. Evidence of need

No IDN oracle here is independent of the encoder's reading. Three times the encoder and its test expectations changed in one commit after a re-read of the spec; twice the old tests had pinned a misreading:

- `2ffc38b1`: the encoder put the config flag in CNL bit 7 and the repo's parser read it there. Bit 7 must always be set, so no frame without a config was a channel message.
- `30eea6a4`: 8-bit XY was unsigned. "The old output_config_test cases locked in the unsigned mapping" (found by `plans/2026-11-07-improvement-review/04-output-pipeline.md:18`).
- `2cc2abfe`: VOID padding became NOP (7 → 8 octets per sample), test sizes changed to match. Both are legal; the spec author's own sender keeps VOID and 7 octets (DexLogic `idn-C-idtfPlayer/src/main.c:73,280-287`), as does the Uni Bonn trace.

MR1 (do sequel fragments carry a chunk header?) waits for "a reference receiver or hardware" (`plans/2026-11-16-output-runtime/00-overview.md:138,157`). Two outside sources already say no: Wireshark's `packet-idn.c` (`dissect_idn_message`) skips it for 0xC0, and the DexLogic sender sends raw continuation octets (`main.c:439-472`). `fragmentation.clj:282` writes one into every sequel.

Outside oracles (looked up 2026-12-01; none built or run):

| Oracle | Licence | Use here |
|---|---|---|
| Wireshark IDN dissector (Uni Bonn, since 3.4) | GPL-2.0+ | `tshark -r` on a pcap, offline, as an external process; not installed here |
| Uni Bonn's "Understanding IDN – Wireshark Traces" and its four pcapng traces | none stated | offline once downloaded (share link live, files not fetched) |
| OpenIDN-Laser-DAC-Framework with `VISUALISATION=1` (Uni Bonn, Dirk Apitz) | BSD-2-Clause | a real receiver; re-sends decoded frames as 7-octet points on UDP 7355; Linux and Windows builds |
| DexLogic idtfPlayer, serverList | MIT | reference sender and Hello client |
| IDN-Toolbox (Uni Bonn) | free binaries | visual, manual only |

The dissector prints values unsigned, so it wouldn't have caught `30eea6a4`; a real receiver's points would.

Checked by running `git log`/`show`, grep and fetching those sources; the rest is from reading.

## 4. Cost and risks here

- Fixtures and a reference test: a few hours. The OpenIDN job: a C++ build on Linux (Docker on the Mac), about a day.
- The traces carry no licence: commit short extracts citing the source, or ask laser-light-lab@uni-bonn.de.
- An outside oracle can be wrong: a disagreement means "read the spec again", not "change the code". OpenIDN also truncates colours to 8 bits.

## 5. Recommendation

1. **Fixtures** in `test-resources/idn-reference/` (on no classpath): a discrete frame with config and one without, the `Graphics1` scan response, the `Center` and 10-service maps, from the Uni Bonn traces. A README gives each file's source, frame number, date, licence and SHA-256.
2. **`laser-show.idn.reference-test`:** the fake DAC and `hello/parse-*` decode those bytes to what the trace document shows (SCWC 4, X P Y P R G B VOID, 404 samples, 13 433 µs; struct size 40, `Graphics1`). The trace repeats its config about every 300 ms (frames 109, 115, 121); `dac/check` allows 250 (`fake_dac.clj:200-203`). Settle from the spec whether that is a SHALL. Pin tag words, commands and chunk types as literals citing Stream § and `packet-idn.c`; give `fake_dac.clj` its own literals; fix the 36.
3. **Fence:** add to `.github/copilot-instructions.md`: "Files in `test-resources/idn-reference/` and the literals in `idn.reference-test` come from outside this repo. Don't edit, regenerate or loosen them to make a test pass; stop and report the mismatch." The test checks the SHA-256 list; CI fails a commit touching both `src/laser_show/idn/` and those files without an `Oracle-change:` trailer.
4. **Then (M):** settle MR1 from the sources above before fragmentation goes on. Add a `:test-oracle` Linux job for changes under `src/laser_show/idn/`: the real engine streams known 16/8 and 16/16 frames to OpenIDN on loopback, and the points on UDP 7355 must match.
5. H1 stays the last word; when a DAC turns up, add a capture of its stream to step 1.

Not worth it: byte-for-byte pcap equality, testing LSPS against the doc's Python receiver (same author).

## 6. Overlaps

- 08 (fuzzing): `dac/check` as its oracle inherits the encoder's reading until step 2 lands.
- 10 (runtime harness): its output watcher reuses the same decoder.
