# IDN conformance: sequel fragments, config cadence, Hello replies

**Status:** Done (2026-12-02, 3be19b80…0c9c8e05; round 2 3ffcc510; round 3 7e21e7f2…a95b6387)   **Last verified against:** af7e3825 (§1 describes the code before the change)
**Depends on:** none   **Supersedes:** none   **Related findings:** agent practices follow-ups #1, #2, #3 (`plans/2026-12-01-agent-practices-review/00-overview.md`, "Follow-up decisions"); as-built d1, "Where the outside sources and this repo differ", items 1, 3-7; 07 §5.4 (MR1)

Tier 2 (planning guide: wire formats, config resend). The owner's rule for this plan: **the spec documents are the source of truth**, `docs/ILDA-IDN-Stream-rev002.pdf` and `docs/IDN-Hello-2022-03-27-draft.pdf`. Wireshark's dissector (`epan/dissectors/packet-idn.c` at `ae9af7ff`), OpenIDN and DexLogic only back them up.

## The owner's question

**Must files, add-ons or bridges made before this change still work?** Yes, and nothing here needs a version bump:

- **Saved files:** nothing in `persistent-state-mapping`, the rig file or `state/migration.clj` changes. A rig saved after a scan can hold a name read with its zero padding (`:service-name`, and the projector `:name` taken from it, `events/handlers/projector.clj:179`, `:185`). It loads and keeps that name. Identity is `:stable-id` (`routing/rig.clj:161`), not the name, so a new scan still finds it. A rig saved after scanning a unit that reports service type 0x01 has one projector for its default service, because no service passed the filter (`routing/rig.clj:772` gives a device without services one output). A new scan keeps it and adds one projector per service, each switched off, as for any new output.
- **Add-ons:** the driver API (`laser-show.output.api`, the driver map, C-1…C-11 in `docs/OUTPUT_DRIVERS.md`) doesn't change. The `:idn` driver's `:open` takes the same config and ctx.
- **Receivers (bridges, DACs):** fragmentation stays off by default (`backend/streaming_engine.clj:169-172`). The default stream is one 0x02 message per frame, as before. The only change on the wire by default is when the configuration goes out: never less often than now, and at 60 fps every 12th frame, as now. With fragmentation on, the sequels change layout. That is the fix: Wireshark and OpenIDN read sequels with no chunk header, and DexLogic's sender writes none (d1 item 1), so a receiver that follows them misreads ours today.
- **Parsing gets more lenient:** services of type 0x01 are listed, names lose their padding, a longer struct or entry from a later version is read, and a reply that is too short returns nil where it threw before.

## Start here

All three phases are built on this lane's branch, `idn-conformance/p1`, as the lane brief asks (instead of one branch per phase); the commits are in "Phases and status", and "As built" is the lane's note, with rounds 2 and 3 after it. Next is the integrator's: merge into `agent-practices-review/followups`, run the full suites and the 200-seed output walk once on the merged tree. Then delete this plan (rule 11), pinning the code's links to it first: `clj -M .agents/skills/next-plan/plan_links.clj plans/2026-12-02-idn-conformance`. Read the Contract first, then §1 and §7.

## Contract

### C1. A sequel fragment (Stream §2.1, §6)

What the spec says (`docs/ILDA-IDN-Stream-rev002.pdf`):

- §2.1, CCLF: "Since messages carrying fragments other than the first one can't have channel configuration headers, this bit, if set to '1' indicates the message with the last fragment of the data chunk."
- §2.1, Chunk Type: "Types 0x00 to 0xBF are used for single message data chunks and for the first fragment of large data chunks which are split across multiple messages. Types with the two most significant bits set, 0xC0 to 0xFF, are used for the remaining fragments of large data chunks."
- §2.1, Timestamp: "the timestamp is shared with the fragment number and must be equal to the timestamp used for the first fragment plus the (0-based) number of the fragment."
- §6: "In case of fragmentation, the chunks can be split and spread across data sections of multiple messages."
- §6.2: "The data chunk starts with a header and is followed by an array of samples." And: "It SHOULD use transport/medium layer fragmentation rather than (IDN) application layer fragmentation."

So a chunk is one chunk header and its samples. A sequel (0xC0) is the 8-octet channel message header followed directly by the chunk's next octets: no configuration and no chunk header. The split may fall anywhere; ours stays on sample boundaries.

**Byte example.** Five points, 8-bit X/Y and colour (`compact-config`: X Y R G B NOP, 6 octets a sample), channel 0, service 1, timestamp 4 096 µs, duration 160 µs, sent with its configuration at a 44-octet target MTU. The points are `[-1 -1 0 0 0] [0 0 1 1 1] [0.5 0.5 1 0 0] [1 1 0 1 0] [-0.5 0.5 0 0 1]`. The first fragment has room for 2 samples, (44 − 32) / 6.

First fragment, 44 octets (unchanged by this plan):

```
40 00 00 01            IDN-Hello: 0x40 channel message, flags 0, sequence 1
00 28 C0 03            total size 40, CNL 0xC0 (configuration follows, channel 0), chunk type 0x03 (first fragment)
00 00 10 00            timestamp 4096
03 01 01 02            SCWC 3, CFL 0x01 (Routing), service 1, mode 0x02 (graphic, discrete)
42 00 42 10 52 7E 52 14 51 CC 40 00    tags X Y R G B NOP
00 00 00 A0            chunk header: flags 0, duration 160 µs
81 81 00 00 00 00      sample 0 (dark)
00 00 FF FF FF 00      sample 1
```

Last (and only) sequel. Today it is 34 octets:

```
40 00 00 02  00 1E C0 C0  00 00 10 01  00 00 00 00  40 40 FF 00 00 00  7F 7F 00 FF 00 00  C0 40 00 00 FF 00
```

After this plan it is 30 octets: total size 26, CNL 0xC0 (here CCLF means the last fragment), chunk type 0xC0, timestamp 4 096 + 1, then samples 2-4.

```
40 00 00 02  00 1A C0 C0  00 00 10 01  40 40 FF 00 00 00  7F 7F 00 FF 00 00  C0 40 00 00 FF 00
```

A receiver that appends each sequel's data section to the chunk (OpenIDN's `reassemble`) reads today's sequel as `00 00 00 00 40 40 | FF 00 00 00 7F 7F | 00 FF 00 00 C0 40 | 00 00 FF 00`: every sample after the first fragment is shifted by 4 octets, and 4 octets are left over. After the change, the two data sections joined are byte for byte the data section of the same frame sent as one 0x02 message: `00 00 00 A0 81 81 00 00 00 00 00 00 FF FF FF 00 40 40 FF 00 00 00 7F 7F 00 FF 00 00 C0 40 00 00 FF 00`.

### C2. Config cadence (Stream §2.2)

§2.2: "on unreliable connections, where messages could be lost, the configuration SHALL be present every 200ms or 250ms for recovery and plug and play. On the other hand, configuration processing like decoder set up may consume significant resources. For this reason, changes SHALL not be done faster than 100ms per channel. Consumers may use binary comparisons before processing new configurations."

The measure (`fake-dac/check`): on each sender's channel, **from one message with the configuration to the next, at most 250 ms by the messages' own timestamps**. A message without one more than 250 ms after the last one breaks the rule too. Sequel fragments are left out (their timestamp is a fragment number, §2.1). So is the message that closes the channel, which needs no configuration. Resending an unchanged configuration is not a change, so the 100 ms limit doesn't apply to it.

The driver's rule. I is the frame interval, `idn-stream/frame-duration-us` of the projector's fps (16 666 µs at 60). The driver already uses it as an empty frame's duration (`idn/driver.clj:131`).

- Today (`idn/driver.clj:110-117`): send the config with the first frame 200 ms or more after the last one. From config to config: less than 200 ms + g, where g is the gap before the frame that carries it.
- Planned: send the config with a frame when it is the first, or when **its age plus I is 200 ms or more**, that is, when the next frame (one interval later) would come 200 ms or more after the last config. From config to config: at most 200 ms − I + g. That is at most 250 ms whenever each frame comes within I + 50 ms of the one before, which covers jitter and the engine's keepalive at 60 fps (3 intervals, `backend/streaming_engine.clj:96-101`). With I ≥ 200 ms every frame carries it.

Timelines. Each is a list of frame times in ms; **bold** frames carry the config.

| | Frames | Today | Planned |
|---|---|---|---|
| A | 60 fps: 0, 16.7, … | **0**, **200.0**, **400.0** (every 12th) | the same |
| B | 150 ms apart: 0, 150, 300, 450 | **0**, 150, **300**: 300 ms ✗ | every one: 150 ms ✓ |
| B′ | B with empty frames (each lasts 150 ms on the wire) | 300 ms ✗ | 150 ms ✓ |
| C | at most 120 ms apart: 0, 80, 199, 319 | **0**, 80, 199, **319**: 319 ms ✗ | every one: 80, 119, 120 ✓ |
| D | 60 fps; the config's frame went out 1 ms late, then the clock stalls and a keepalive comes 52 ms after the last tick: …, 182.3, 199.0, 251.0 | **0** … 199.0, **251.0**: 251 ms ✗ | **0** … **199.0**, 251.0 ✓ |
| E | 60 fps, each frame 120 or 300 ms to draw (300 ms is 7 501 points at 25 000 pts/s) | as A: a frame's draw time doesn't change when frames go out | as A |
| F | 300 ms apart (an engine below 4 fps) | every one: 300 ms ✗ | every one: 300 ms ✗, which no rule in the driver can close. Round 3 (decision #22): no engine sends frames more than 200 ms apart |

The Uni Bonn trace's producer sends the config with every third 100 ms frame, 301 680 µs apart (`test-resources/idn-reference/README.md`, frames 121 and 127). `check` now reports exactly that, and the reference test records it as that producer's deviation, not a tolerance.

### C3. Hello replies (Hello §2.1, §4.1.2, §4.2.2, §4.2.3)

What the draft says (`docs/IDN-Hello-2022-03-27-draft.pdf`):

- §2.1: the packet header is 4 octets, a one-octet command, flags, and a 16-bit sequence number.
- §4.1.2: the scan response is a 40-octet struct (struct size, version, status, a reserved octet, a 16-octet unit ID, a 20-octet host name). "Struct Size … The value SHALL be checked upon reception. Later versions may add fields and the size is used to distinguish." Host name: "The field type is a non-terminated UTF-8 string. For strings that are shorter than the field size, the field SHALL be padded with binary zeros (0x00)."
- §4.2.2: Struct Size and Entry Size "SHALL be checked upon reception".
- §4.2.3: an entry is 24 octets (service ID, service type, flags, relay number, a 20-octet name padded as above). Service type: "Please refer to the IDN-Stream standard for the individual service types." Stream §1.2 defines 0x80 as "Standard laser projector", and its revision history (§7.2) dates service types to rev 002.

Byte example, `scan-single-9.bin` octets 24-43, the host name field:

```
47 72 61 70 68 69 63 73 31 00 00 00 00 00 00 00 00 00 00 00
```

Today `hello/parse-scan-response` gives `"Graphics1\u0000…"` (9 letters and 11 U+0000; `str/trim` leaves U+0000). Planned: `"Graphics1"`, the text up to the first 0x00. A full 20-octet name with no 0x00 is all 20 octets.

| Reply (octets after the 4-octet header) | Today | Planned |
|---|---|---|
| 36, struct size 40 (a 40-octet datagram) | throws BufferUnderflowException | nil |
| 40, struct size 36 (the old hand-made fixture) | parsed | nil: shorter than §4.1.2's struct |
| 40, struct size 40 | parsed | parsed, name cut at its first 0x00 |
| 44, struct size 48 (it says more than arrived) | parsed | nil |
| 48, struct size 48 (a later version) | parsed | parsed, the 40 octets §4.1.2 knows |
| a service map with entry size 2 and one service | throws BufferUnderflowException | nil |
| a service map with entry size 28 | names 24 octets long, picking up the extra fields | names are octets 4-23 of each entry |
| command octet 0x80 or more | `:command` negative | 0x80-0xFF |
| sequence 0x8000 or more | `:sequence` negative | 0x8000-0xFFFF |
| services of type 0x80, 0x01, 0x05 | 0x80 kept | 0x80 and 0x01 kept |

### C4. Pins committed before each change

Each pin passes on the old code and must still pass after:

- P1: `fragmentation-test/first-fragment-octets-test` holds C1's first fragment octet for octet. The unfragmented 0x02 message stays pinned by `idn-stream-test`, `reference-test/encoder-writes-what-the-producer-wrote-test` and `wire-property-test/idn-wire-round-trip-test`.
- P2: `driver-test/config-every-12th-frame-at-60-fps-test` holds timeline A on a fake clock. It is committed with P2 step 1, which makes the driver read its clock through `timing/nanotime` without changing the rule, and passes on today's rule.
- P3: `reference-test/scan-response-test` and `hello-test/parse-scan-response-test` already hold the fields that don't change (struct size, version, status, unit ID).

## 1. Current behaviour (file:line)

**Sequels** (`src/laser_show/idn/fragmentation.clj`):
- `write-sequel-fragment-packet!` (`:250-289`) sizes a sequel with `stream/packet-size-without-config` (`:271`, which counts the 4-octet chunk header, `idn/stream.clj:189-195`) and writes a chunk header with flags 0 and duration 0 (`:282`) before the samples.
- `calculate-max-points-per-fragment` (`:52-82`) counts that header in a sequel's overhead (`:76-78`, 16 octets with the Hello header). Its `:include-config? false` means "a sequel" to its callers (`:116-118`, `:142-144`).
- The namespace docstring (`:1-23`) cites §6.2 for the mechanism and says application-layer fragmentation is preferred to IP fragmentation. §6.2 says the opposite, and the mechanism is in §2.1.
- `MIN_POINTS_PER_FRAGMENT` (`:40-42`) says the spec needs 2 points a fragment. §6.2's 2-sample minimum is for a frame.
- `stream/parse-channel-message-header` (`idn/stream.clj:460-481`) reads CCLF as `:has-config?` on every chunk type (`:478`), so `packet-info` (`:496-508`) would read a last sequel's samples as a configuration. `fragmentation-test` reads the last-fragment bit as `:has-config?` (`:205-214`).
- The fake DAC (`test/laser_show/idn/fake_dac.clj`) reads CCLF on a sequel as "config present" (`decode-channel-message`, `:153`), decodes samples only for chunk type 0x02 (`:169`), and `frames` keeps only 0x02 (`:214-218`). `check` leaves sequels out of the timestamp and config rules (`:272-275`) but checks nothing about fragments.
- `services/reproduction_test.clj:110-112` expects a 12-octet sequel overhead (8 + the chunk header).
- `streaming_engine/create-engine`'s docstring (`backend/streaming_engine.clj:169-172`) says the sequel layout "has not been checked against a reference receiver".

**Config cadence:**
- `idn/driver.clj:36-39`: `CONFIG_RESEND_INTERVAL_MS` 200, with a comment that the config "must be present at least every 200ms".
- `should-resend-config?` (`:110-117`): due when none went out yet, or the last is 200 ms old, on `System/nanoTime`. `send-frame!` (`:189-221`) reads the clock three times: for that decision (`:197`), for the message timestamp (`create-idn-stream-packets`, `:148`, through `current-timestamp-us`, `:104-108`) and for the config time (`:203`, stored at `:219-220` once every packet went out).
- The engine calls `:send-frame!` (`backend/streaming_engine.clj:388-389`) from its loop (`:540`, and `:567` for the empty frame after an error). It sends every frame interval, or on each show-clock tick and again after `KEEPALIVE_INTERVALS` (3) intervals without one (`:96-101`, `:498`). The app's engines run at the default 60 fps (`:52`; `backend/multi_engine.clj:320-323` passes no `:fps`).
- `fake-dac/check` (`fake_dac.clj:251-254`, `:293-297`) flags only a message *without* the config that comes more than 250 ms after the last one with it. A config 300 ms after the last passes.
- `reference-test/a-real-producers-stream-keeps-the-rules-test` (`test/laser_show/idn/reference_test.clj:130-142`) expects `check` to find nothing in the trace's 301 680 µs cycle.
- `engine-wire-test/config-repeats-within-250ms-test` (`test/laser_show/backend/engine_wire_test.clj:101-115`) checks the same weaker rule at 60 fps.

**Hello replies** (`src/laser_show/idn/hello.clj`):
- `parse-packet-header` (`:346-357`) reads `:command` (`:353`) and `:sequence` (`:355`) signed.
- `parse-scan-response` (`:359-384`) accepts 40 octets or more (`:363`) and then reads 40 octets after the header, so a 40-43-octet reply throws. It reads the struct size signed (`:366`), never checks it, and trims the host name with `str/trim` (`:384`).
- `parse-service-map-entry` (`:391-416`) makes the name `entry-size − 4` octets long (`:409`) and trims it (`:416`). `parse-service-map-response` (`:418-461`) checks neither size, and copies the whole datagram once per entry (`(byte-array data)`, `:454`, `:459`).
- `filter-laser-services` (`:738-745`) keeps type 0x80 only, though its docstring says "type 1". `enumerate-device-services`' docstring says "1 = laser output" (`:697`), and it masks the signed command (`:714`).
- `discover-devices` (`:604-636`) `assoc`s the address onto whatever `parse-scan-response` returns (`:627-630`).
- `output/discovery.clj:69-70` falls back to the address for a blank host name. With the padding a nameless unit's name isn't blank, so the fallback never fires. Service names pass through (`:75`). `discovered-idn-projector` names a new projector after its service name when it has one (`events/handlers/projector.clj:179`), and `""` counts as one.
- `reference-test` compares names through `unpadded` (`:56-62`, `:186`, `:198`, `:207`).

## 2. Root cause

- **Sequels:** the encoder treated each fragment as a chunk of its own, with a header each. The spec splits one chunk, with one header, across the data sections of several messages (C1). The old plans left this open as MR1, "until a reference receiver"; the owner settled it from the spec.
- **Cadence:** the rule counts from the last config to *this* frame, but whether the next frame is late enough to break 250 ms depends on the gap to the next frame. Only a gap of at most 50 ms keeps 200 ms plus one gap under 250 ms. `check` hid it by measuring from the last config to frames without one.
- **Hello:** fields were read as Java's signed bytes and shorts. Names were trimmed as if padded with spaces. The sizes the draft says SHALL be checked were assumed. The service type 0x01 that units made before Stream rev 002 report (d1 item 6) was never seen in a test until the Uni Bonn fixtures came.

## 3. Reuse / extend

| Existing thing (file:line) | How it's reused |
|---|---|
| `stream/write-channel-message-header!`, `write-frame-chunk-header!`, `write-point!` (`idn/stream.clj:232-255`, `:277-287`, `:289-325`) | the fragments are still written with them; the sequel just skips the chunk header |
| `fragmentation/split-frame-into-fragments` (`:125-160`) | unchanged: cuts at sample boundaries, the first fragment smaller |
| `stream/frame-duration-us` (`idn/stream.clj:538-541`) | I, the frame interval, in the driver's rule |
| `timing/nanotime` (`common/timing.clj:9-17`) | the driver's one clock read a frame; tests redefine it, as `backend/output_thumbnail_test.clj:52` does |
| `fake-dac/decode-samples`, `field-layout`, `check` (`fake_dac.clj:111-142`, `:336-393`) | the fake DAC decodes and checks a reassembled chunk with the same code as a whole one |
| `wire-property-test` cases and `value-problems` (`wire_property_test.clj:44-97`, `:130-172`) | the fragmented round trip draws frames the same way and checks values the same way |
| `discovery.clj:69-70` blank-name fallback | now fires for a nameless unit; the same rule drops a blank service name |

## 4. Changes per namespace

**P1, sequel fragments**
- `laser-show.idn.fragmentation` (existing):
  - `write-sequel-fragment-packet!` (`:250-289`): total size 8 + samples, no chunk header.
  - `calculate-max-points-per-fragment` (`:52-82`): option `:sequel? true` replaces `:include-config? false`. A sequel's overhead is 12 octets (channel message header and Hello header). The first fragment's stays as is, with room for the config. `fragment-count` and `split-frame-into-fragments` pass `:sequel? true`.
  - Docstrings: the namespace's (§2.1, §6; §6.2 prefers IP fragmentation, so it's off by default) and `MIN_POINTS_PER_FRAGMENT`'s.
- `laser-show.idn.stream` (existing): `parse-channel-message-header` (`:460-481`) gives `:has-config?` false on chunk types 0xC0-0xFF, and NEW `:last-fragment?` from CCLF.
- `laser-show.backend.streaming-engine` (existing, docstring only, `:169-172`): off by default because §6.2 prefers transport fragmentation; the sequel layout is Stream §2.1 and §6's, checked by `laser-show.idn.wire-property-test` through the fake DAC's reassembly.
- `laser-show.idn.fake-dac` (existing, test):
  - `decode-channel-message`: on 0xC0-0xFF no config, and `:last-fragment?`.
  - `decode-all`: reassembles each sender's channel's fragments. The 0x03 entry gets the whole frame's `:samples`, `:duration-us`, `:once?` and NEW `:fragments` (how many messages it took) when its last sequel arrives. Each sequel stays one entry with no samples.
  - `frames`: keeps 0x02 and 0x03.
  - `check`: NEW rule `:fragments`. A sequel's timestamp is the first fragment's plus its number, mod 2^32. A sequel needs a first fragment before it. A chunk must get its last fragment before the next message on the channel, and before the stream ends. The `:frame` rules apply to the reassembled chunk.
- `laser-show.services.reproduction-test` (existing, outside this lane's files): the sequel overhead it expects goes from 12 to 8 (`:110-112`).

**P2, config cadence**
- `laser-show.idn.fake-dac` (existing, test): `check`'s `:config` rule measures config to config (C2), with the gap in µs in its `:detail`.
- `laser-show.idn.driver` (existing):
  - `open` (`:48-90`) adds the session key `:frame-interval-us` (NEW).
  - `should-resend-config?` (`:110-117`) takes the frame's time and adds the interval (C2).
  - `send-frame!` reads `timing/nanotime` once, for the decision, the timestamp and the config time. `create-idn-stream-packets` takes the timestamp.
  - `wire-duration-us` uses `:frame-interval-us` for an empty frame.
  - `current-timestamp-us` takes a time; `send-close-pair!` reads `timing/nanotime`.
  - The comment on `CONFIG_RESEND_INTERVAL_MS` says what the rule guarantees.
- `laser-show.backend.engine-wire-test` and `laser-show.backend.streaming-engine-test` (existing; the second outside this lane's files): a test that cuts the network for 300 ms on purpose now says it breaks `:config` too (`failed-sends-leave-the-config-due-test`'s `breaks!`, `failing-sends-wait-for-the-next-tick-test`'s `:skip`).

**P3, Hello replies**
- `laser-show.idn.hello` (existing):
  - NEW private `name-text`: the text of a name field up to its first 0x00.
  - `parse-packet-header`: command and sequence unsigned.
  - `parse-scan-response`: nil unless the struct is 40 octets or more and all of it arrived; reads the 40 octets it knows.
  - `parse-service-map-response` and `parse-service-map-entry`: nil unless the header is 4 octets or more, entries are 24 or more (when there are any) and all of them arrived; names are octets 4-23.
  - `filter-laser-services`: types 0x80 and NEW `SERVICE_TYPE_LASER_OUTPUT_PRE_REV002` (0x01), with the docstring saying why.
  - `service-type-names` names 0x01.
  - `discover-devices` skips a reply `parse-scan-response` returns nil for.
  - `enumerate-device-services` drops its mask, and its docstring names both types.
- `laser-show.output.discovery` (existing): `idn-devices` drops a blank service `:name`, so `discovered-idn-projector` names the projector after its host, as it does for a service without a name.

## 5. State placement

| Key / path | Lives in | Written by | Undo/dirty? |
|---|---|---|---|
| `:frame-interval-us` | the `:idn` driver's session map (runtime, one per stream) | `idn.driver/open`, on the projector's streaming thread | no |
| `:last-config-ns` (existing, `idn/driver.clj:88`) | the session's atom | `send-frame!`, now with the frame's own clock reading | no |
| `:pending` per `[port channel]` | the fake DAC's `decode-all` and `check` reductions (test only, local values) | those functions | no |

No app state, saved file, subscription or view changes.

## 6. Events and effects

None. No event, effect or handler changes. The driver's `:send-frame!` is called by `streaming-engine/send-frame!` (`backend/streaming_engine.clj:388-389`) from the streaming loop (`:540`, `:567`). Discovery runs in `discovery/scan`'s futures (`output/discovery.clj:154-163`) for the `:projectors/scan` effect, which doesn't change.

## 7. Data examples and invariants

**Fragment budget** (samples per fragment; the datagram includes the 4-octet Hello header):

| Config (octets a sample) | MTU 1400: first / sequel, today → planned | MTU 0xFF04: first / sequel, today → planned |
|---|---|---|
| 16/16 (10) | 136 / 138 → 136 / 138 | 6 524 / 6 526 → 6 524 / 6 527 |
| 16/8 (8) | 170 / 173 → 170 / 173 | 8 156 / 8 158 → 8 156 / 8 159 |
| 8/8 (6) | 228 / 230 → 228 / 231 | 10 875 / 10 878 → 10 875 / 10 878 |
| 8/16 (8) | 170 / 173 → 170 / 173 | 8 156 / 8 158 → 8 156 / 8 159 |

**Invariants:**
- Fragments: the data sections of one frame's fragments, joined in order, are the data section (chunk header and samples) the frame has as one 0x02 message.
- Fragments: a sequel's timestamp is the first fragment's + n (n = 1, 2, …), mod 2^32. Only the last sequel has CCLF set.
- Fragments: no datagram exceeds the target MTU or 0xFF04, and every sequel but the last is full (one more sample wouldn't fit).
- Fragments: the reassembled samples are all the frame's points, uncut, each within one quantization step.
- Cadence: the config never goes out less often than before. From config to config, at most 200 ms − I + g (C2).
- Hello: a parse never throws on a short or malformed reply; it returns nil. A name never contains U+0000.

## 8. Tests (named test vars + fixtures)

P1:
- `laser-show.idn.fragmentation-test/first-fragment-octets-test` (NEW, the pin): C1's first fragment.
- `laser-show.idn.fragmentation-test/sequel-fragment-octets-test` (NEW): C1's sequel. Red today.
- `laser-show.idn.fragmentation-test/fragments-carry-one-chunk-test` (NEW): the join invariant, every config, MTUs 576, 1400 and 0xFF04. Red today.
- `laser-show.idn.fragmentation-test/fragment-budget-test` (NEW): §7's table. Red today on 8/8 at MTU 1400 and on sequels at 0xFF04.
- `laser-show.idn.fake-dac-test/reassembles-fragments-test` (NEW): C1's frame from literal octets, as 2 fragments, and as 3 cut mid-sample (as DexLogic cuts), decodes to its 5 samples. Red on today's fake DAC.
- `laser-show.idn.fake-dac-test/fragment-violations-test` (NEW): a wrong sequel timestamp, a sequel with no first fragment, a chunk cut short by the next frame, and by the end of the stream.
- `laser-show.idn.wire-property-test/idn-fragmented-round-trip-test` (NEW): seeded like `idn-wire-round-trip-test` (`IDN_FUZZ_SEED`, `IDN_FUZZ_SEEDS`). Two frames a case, of 0 to 12 000 points, often just over a config's one-message limit. Target MTU 1400, 576-9 000 or 0xFF04. Fragmentation on, as the driver sends them; checks §7's fragment invariants and `check`. Red today.
- `laser-show.backend.idn-stream-test/parse-sequel-header-test` (NEW): `:last-fragment?`, and no config read from a sequel.

P2:
- `laser-show.idn.fake-dac-test/violations-find-each-broken-rule-test` (existing): adds a config 300 ms after the last (red on today's `check`), configs 250 ms apart and a close 300 ms after the last config (both allowed).
- `laser-show.idn.reference-test/a-real-producers-stream-test` (renamed from `a-real-producers-stream-keeps-the-rules-test`): `check` finds exactly one violation, `:config` at sequence 273, 301 680 µs. Oracle-change.
- `laser-show.idn.driver-test` (NEW namespace). The `:idn` driver streams to a fake DAC on loopback, with `timing/nanotime` redefined to a fake clock, so timestamps are exact:
  - `config-every-12th-frame-at-60-fps-test` (the pin): timeline A.
  - `config-at-most-250-ms-apart-test`: timelines B, B′, C, D and E; `check` finds nothing. Red today on B, B′, C and D.
  - `frames-over-250-ms-apart-test`: timeline F. Every frame carries the config, and `check` reports only the 300 ms gaps.
- `laser-show.backend.engine-wire-test/config-repeats-within-250ms-test` (existing): config to config, at 60 fps and at 6 fps (166.7 ms frames), lit and empty. Red today at 6 fps.
- `laser-show.backend.engine-wire-test/failed-sends-leave-the-config-due-test` (existing): the 300 ms outage now breaks `:config` too, on purpose (`breaks!`).

P3:
- `laser-show.idn.hello-test/packet-header-test` (existing): adds command 0xC5 and sequence 0xFFFE.
- `laser-show.idn.hello-test/parse-scan-response-test` (existing): adds the name cut at 0x00, a full 20-octet name, and C3's short and longer replies.
- `laser-show.idn.hello-test/parse-service-map-response-test` (NEW): names cut, sizes checked, a 28-octet entry.
- `laser-show.idn.hello-test/filter-laser-services-test` (NEW): 0x80 and 0x01 kept, 0x00, 0x02, 0x05 and 0x84 left out.
- `laser-show.idn.hello-test/discover-devices-leaves-out-malformed-replies-test` (NEW): with `send-scan-request` and `receive-packet` redefined (nothing is sent), a 40-octet reply is left out and the next one listed.
- `laser-show.idn.reference-test/scan-response-test` and `service-map-test` (existing): names compared exactly (`unpadded` goes), and `filter-laser-services` keeps the ten-service unit's ten. Oracle-change.
- `laser-show.output.discovery-test/idn-device-names-test` (NEW): with `idn-hello/discover-devices-with-services` redefined, a nameless unit gets its address, and a nameless service loses its `:name`.

Run before merging (lane brief): `reference-test`, `wire-property-test`, `fake-dac-test`, `hello-test`, `fragmentation-test`, `idn-stream-test`, `engine-wire-test`, `discovery-test`, `output-runtime-walk-test` (default seed). Also the other users of the fake DAC: `fake-dac-keep-test`, `show-clock-test`, `streaming-engine-test`, `output-lifecycle-test`, `reproduction-test`, and UI `streaming-status-test`. `clj -M:mac-arm:reflection` stays at zero for `idn/`.

## 9. Out of scope / alternatives considered

- **Config with every frame.** The simplest rule that holds. Rejected: §2.2 calls separating the config from the data "an optimisation", and it would cut frames near 0xFF00 a few samples shorter (`max-points-per-message` with config).
- **The frame's wire duration in the rule.** It says how long the DAC draws, not when the next frame is sent (timeline E). A rule using it fails for short lit frames: a 400 µs frame lets the config go just before 250 ms, and the next frame lands after.
- **A driver thread that sends config-only void messages** (`docs/OUTPUT_DRIVERS.md` §1.10 allows keepalives) would meet 250 ms below 4 fps (timeline F). Rejected by the owner's decision #22: the engine caps its send gap instead (Round 3), so no stream needs a thread and a shared sequence counter, and every driver gets the frames.
- **Padding: VOID with 7 octets or NOP with 8** (d1 item 2): not decided here.
- **Cutting fragments at any octet,** as DexLogic does: legal (§6), but cutting at samples is simpler and also legal. The fake DAC accepts both.
- **The first fragment's budget** always leaves room for the config, even when the config isn't due: unchanged.
- **The service map's 1 024-octet receive buffer** (`hello.clj:707`) holds 42 entries. A larger unit's map would be cut and return nil: unchanged.
- **Service types 0x81-0x83.** Stream §1.2: types 0x80-0xBF "use two LSB … for future extension versioning", so a later laser projector may report 0x81. The owner's decision #23 keeps 0x80 and 0x01 only.
- **Wave samples (chunk type 0x01)** aren't decoded by the fake DAC: unchanged.
- **Replace or refactor:** refactor in place. Each change is local to functions that keep their callers; no module is replaced.

## 10. Lanes and merge order

One lane, agent practices follow-up lane G1, on `idn-conformance/p1`, from `agent-practices-review/followups`. It owns this folder; `src/laser_show/idn/{hello,fragmentation,driver,stream}.clj`; `src/laser_show/output/discovery.clj`; the fragmentation lines of `streaming_engine.clj`'s docstring; `test/laser_show/idn/**`; `test/laser_show/backend/{idn_stream,engine_wire}_test.clj`; `test/laser_show/output/discovery_test.clj`. It merges into `agent-practices-review/followups` with the other follow-up lanes.

## Phases and status

| Phase | Steps | Status |
|---|---|---|
| P1 sequel fragments | 1 pin the first fragment; 2 the fake DAC reassembles; 3 sequels without a chunk header, with the red tests; 4 `:last-fragment?` in the stream parser | Done: 3be19b80, 71ff6aba, b1e9aa6a, 4862a0c9 |
| P2 config cadence | 1 the driver reads one clock a frame, and the 60 fps pin; 2 `check` measures config to config, with the reference test's deviation; 3 the driver's rule | Done: d4eca31f, d3a34fed (Oracle-change), c6f67f90 |
| P3 Hello replies | 1 names, sizes, unsigned header; 2 service type 0x01; 3 the reference test compares exactly; 4 discovery's blank service names | Done: 84582845, c2ebda6c, 4bcb921b (Oracle-change), 0c9c8e05 |

## As built

**Branch:** `idn-conformance/p1`, from `agent-practices-review/followups` at `af7e3825`. The plan is `a0a2a778`.

**What changed, by follow-up:**
- **#2, sequel fragments (P1).** A sequel is its 8-octet channel message header and the chunk's next samples, C1's octets exactly; the budget counts 12 octets for a sequel's datagram, not 16 (§7's table). `calculate-max-points-per-fragment`'s `:sequel? true` replaces `:include-config? false`, which had meant a sequel. `stream/parse-channel-message-header` gives a sequel `:last-fragment?` and no config. The fake DAC puts fragments back together the way a DAC would and checks them (`:fragments`: the first fragment's timestamp plus n, a first fragment before each sequel, the last before anything else); the frame rules run on the joined chunk. Fragmentation stays off by default; the engine's docstring cites §6.2 and the round trip.
- **#3, config cadence (P2).** `check` measures from one config to the next: at most 250 ms by the messages' timestamps, the close left out, the gap in µs. The Uni Bonn trace's 301 680 µs is recorded in `reference-test` as that producer's deviation, and nothing else is found in it. The driver reads its clock once a frame (`timing/nanotime`) and sends the config with a frame when its age plus the frame interval is 200 ms or more (C2). At 60 fps that is every 12th frame, as before.
- **#1, Hello replies (P3).** Names end at their first 0x00; scan replies and service maps whose structs are too small or cut short return nil; command and sequence read unsigned; type 0x01 is a laser output. `reference-test` compares names exactly and keeps all ten services. Discovery drops a blank service name, so a nameless service's projector is named after its unit. `discovery.clj` held nothing else that worked around the padding: its blank-host-name fallback now fires for a nameless unit.

**Tests run** (macOS arm64, Java 25, 8 cores, load average 2-5 from the other lanes):
- Before any change, green: the lane's 10 namespaces (66 tests, 782 assertions) and the other fake DAC users (113 tests, 766 assertions).
- Red first, each recorded in its commit: `fake-dac-test`'s reassembly tests threw on a sequel's CCLF read as a configuration; `fragmentation-test` failed its sequel octets, 32 of 72 joined chunks and 8 of 8 budgets; `idn-fragmented-round-trip-test` failed on case 0 of the default seed ("94932 octets of samples, not a whole number of 10-octet samples"); `parse-sequel-header-test` read a configuration from a sequel's samples; the old `check` passed a config 300 ms after the last and found nothing in the trace; with the stricter `check` and the old rule, `driver-test` failed 8 of 19 (configs 300, 319 and 251 ms apart) and `engine-wire-test` found 333-335 ms at 6 fps, lit and empty; `hello-test` failed 11 and errored 3 of 74; `reference-test` failed 4 against the old `hello.clj`; `filter-laser-services-test` kept [1] of [1 2]; `idn-device-names-test` found `{:name ""}`.
- `IDN_FUZZ`: 100 seeds of the fragmented round trip and 40 of the one-message round trip pass (139 s in the REPL). Warm, the default seed takes 0.8-1.0 s fragmented and 1.1-1.6 s one-message.
- After each phase, the other users of the fake DAC (`show-clock-test`, `streaming-engine-test`, `output-lifecycle-test`, `output-runtime-walk-test` at its default seed, `engine-wire-test`): P1 129 tests, 896 assertions; P2 149 tests, 1 013 assertions, 0 failures. `events.core-test` with the Hello namespaces: 63 tests, 357 assertions. UI `discovery-drivers-test` and `streaming-status-test`: 15 tests, 78 assertions. All green.
- kondo at `--fail-level warning` on every changed file: 0 errors, 0 warnings. `clj -M:mac-arm:reflection` passes, and the changed `src/` namespaces reload with `*warn-on-reflection*` and no warning.
- The final run on the branch's head, in one JVM: 19 namespaces (the lane's list with `driver-test`, `fake-dac-keep-test`, `output-config-test` and `frame-rules-test`, the other users of the fake DAC, `reproduction-test`, `events.core-test` and `docs-test`), 247 tests, 19 094 assertions, 0 failures. kondo on `src test` as CI runs it: 0 errors, 0 warnings. The reflection check passes.

**Deviations:**
- **Two files outside the lane's list, one line each,** that the change would have turned red: `test/laser_show/services/reproduction_test.clj` expected a 12-octet sequel overhead (now 8); `test/laser_show/backend/streaming_engine_test.clj`'s `failing-sends-wait-for-the-next-tick-test` cuts the network for 300 ms on purpose, so it skips `:config` as it already skipped `:sequence` (it failed once at 421 550 µs).
- **A little more than the brief, each from the same spec sections:** the sequence number reads unsigned beside the command (Hello §2.1); the service map's struct and entry sizes are checked and its names read from octets 4-23 (§4.2.2-§4.2.3); `discover-devices` leaves out a reply that doesn't parse instead of ending the scan; `enumerate-device-services` no longer throws on a reply under 4 octets; the stream parser's `:last-fragment?`; discovery's blank service names; and `check` reports a message whose headers don't fit (`:message-size`) instead of throwing.
- **The brief's "long frames (e.g. 120 ms and 300 ms)"** are covered both ways: frames that far apart (timelines C and F) and frames that take that long to draw at 60 fps (E). A frame's draw time doesn't change when frames are sent, so E passed before too. Frames 300 ms apart (F) can't meet 250 ms whatever the driver does (Questions).
- All three phases are on one branch, as the brief asks.

**Left for later:** a flaky-run risk to watch. The stricter `check` holds every test that streams to a fake DAC to 250 ms from config to config, so a streaming thread stalled for more than about 50 ms just as the config falls due shows up as `:config`. It didn't happen in the 4 runs of the streaming suites (`engine-wire-test`, `streaming-engine-test`, `show-clock-test`, `output-lifecycle-test`, `output-runtime-walk-test`) with the new rule, nor in the one with the old rule, whose one failure was the outage test above. If it does on CI, the stall is real: look at the machine before loosening anything.

### Round 2: a false "limited by scan rate"

After the merge into `agent-practices-review/followups` (`266d9828`); the owner approved the fix.
- **Symptom** (`plans/2026-12-01-agent-practices-review/as-built/f1.md`, "Seen, not investigated"): an idle projector, sending empty frames, showed "Streaming · 57.8 fps (limited by scan rate)" while it sent at 59.7.
- **Cause:** `streaming-engine/update-stats` smoothed each frame's max(send interval, duration). An empty frame lasts exactly one interval (16 666 µs), so an early send counted at the duration and a late one at its own interval. Jitter alone then lifted the smoothed value about 5 % above the smoothed interval: 17.5 ms against 16.7 for sends 15.0 and 18.4 ms apart in turn.
- **Fix:** the interval and the duration are smoothed apart (`:interval-us`, and `:frame-time-us`, which now holds the smoothed duration). `:draw-fps` is 10^6 over the larger of the two, and `:scan-limited?` means the duration is more than 2 % over the interval. That is Stream §3.3's model: the projector draws each frame for its duration, then the newest it has, so it keeps up with the sends on average unless frames take longer than the time between them. Nothing in the code needed otherwise: `:frame-time-us` had no reader outside `update-stats`.
- **Test, red first:** `streaming-engine-test/stats-see-past-send-jitter-test`. The idle case was scan-limited, 56.9 fps drawn for 59.6 sent; it now draws at the send rate. 20 ms frames sent every 16.7 ms are scan-limited at about 50 fps, before and after.
- **Comment kept current:** `streaming-status-test`'s `^:flaky-mac` note explained its macOS failures (21-23 fps) by the old formula. It now says the cause is fixed, and that a macOS CI run has to show it before the tag goes.
- **Runs:** `streaming-engine-test`, `engine-wire-test`, `output-lifecycle-test`, `show-clock-test` and `output-runtime-walk-test` (its default seed): 130 tests, 873 assertions, 0 failures. UI `streaming-status-test`, the `^:flaky-mac` test included: 10 tests, 53 assertions, 0 failures. kondo on the changed files: 0 warnings. The integrator runs the 200-seed walk.

### Round 3: a frame at least every 200 ms, at every frame rate

After the merge of round 2 (`223b1859`), on the owner's decisions #22 and #23 (Questions).
- **Problem** (timeline F): the engine sent its keepalive only after 3 frame intervals without a tick, and paced itself at its `:fps`. So a clock-paced engine below 12 fps whose ticks stopped, or any engine below 4 fps, sent frames more than 250 ms apart, and no rule in the driver could keep the configuration within §2.2's 250 ms. At 1 fps the gap also came near Hello §7.2's 1 s link timeout and C-5's `STUCK_MS`.
- **The cap** (`streaming-engine/max-gap-ns`): the next send comes at most 3 intervals, one interval and 35 ms (`KEEPALIVE_SLACK_MS`), or 200 ms (`MAX_GAP_MS`) after the last, whichever is least: 50 ms at 60 fps, 85 at 20, 135 at 10, 200 at 6 and below. Paced by the clock, no tick for that long sends the newest frame again, as the keepalive did. An engine runs at 5 fps or more (`MIN_FPS`; a lower `:fps` counts as 5, in its driver's ctx too), so paced by itself it sends every interval, which is never longer than the cap.
- **Why it always holds:** the driver sends the configuration once its age plus I is 200 ms or more, so from one to the next is less than 200 ms − I + g, g being the gap before the frame that carries it (C2). With g ≤ I + 35 ms that is less than 235 ms. With g ≤ 3I (58 fps and up) it is less than 200 ms + 2I, at most 234.5 ms (233.3 at 60 fps). At 6 fps (g ≤ 200 ms) it is less than 233.3 ms, and at 5 fps (I = 200 ms) every frame carries it, at most 200 ms apart. So less than 235 ms at every rate: 15 ms are left for the thread to wake and build the frame. The integrator's I + 50 ms reaches 250 ms exactly, with nothing left for a late wake-up. The 5 fps floor keeps an engine's empty frames (one interval each) as long as the time between its sends, so its status doesn't read "limited by scan rate".
- **The driver's rule stays.** With the real gap since the last send as its look-ahead, the configuration would go out a frame early whenever a 60 fps frame came late (the 11th, not the 12th), and the look-ahead still couldn't see the longer gap once the ticks stop: the last real gap is a tick's. With the engine's cap as its look-ahead, 60 fps would send it every 9th or 10th frame. Both change the wire at 60 fps; I does the job with the cap.
- **60 fps is unchanged:** the keepalive is 3 intervals, 49 999 998 ns as before (`longest-send-gap-by-frame-rate-test`), the engine paces at 16.7 ms, and every 12th frame carries the configuration (`driver-test/config-every-12th-frame-at-60-fps-test`, unchanged). Only an engine below 58 fps gets a shorter keepalive, and one below 5 fps runs at 5.
- **Every driver** gets the cap and the floor, which are the engine's. `docs/OUTPUT_DRIVERS.md` §1.4 now says how often a frame comes, §1.10 that a driver needs no keepalive thread for that, and LSPS (§3.2) that a stream is never quiet for more than 200 ms. C-1…C-11 hold as they are: a resend goes through the provider, the safety zone and `sanitize-frame` like any frame (C-1, C-11), on the streaming thread (C-3, C-7), and C-5's 1 s no longer comes near a working engine at 1 fps.
- **The walk** (`output-runtime-walk-test`): each seed picks each projector's frame rate (60, 10, 3 or 1 fps) and a ticking show clock or none, from a `SplittableRandom` (`java.util.Random`'s first draws hardly change between nearby seeds). A new step pauses the ticks for 50-230 ms, under `STALE_MS`, so the engines the clock paces send their keepalives. The walk's stream rules then hold the configuration to 250 ms at every rate, through every step. A failure prints the seed's setup.
- **Tests, red first** (each recorded in its commit):
  - `streaming-engine-test/engine-sends-again-before-the-longest-gap-test` (NEW): engines at 1, 3, 5, 10 and 20 fps, paced by themselves and by a clock whose ticks stop after 300 ms, on one fake DAC, then their gaps, the gap to the stop, the pace once the ticks are gone, and `check`. Red: 1 001 ms between frames at 1 fps and 333 at 3 fps paced by themselves; once the ticks stopped, 1 206 ms of silence at 1 fps and 1 003, 602, 302 and 152 ms at 3, 5, 10 and 20 fps; configurations 291-1 003 ms apart. Green in every run since.
  - `streaming-engine-test/longest-send-gap-by-frame-rate-test` (NEW): the cap at 120 to 1 fps, and the floor. Red against the old rule, 3 intervals at every rate.
  - The walk's default seeds on the old engine: seed 1 (the IDN projector at 3 fps, no clock: configurations 333-334 ms apart) and seed 10 (1 fps: 999-1 001 ms) broke the stream rules. 10 of 10 pass now.
  - Two device-paced tests chose 1 and 10 fps for their long keepalives (3 s and 300 ms). Both now run at 5 fps, whose keepalive and interval, 200 ms, are the longest there are.
- **Commits:** `7e21e7f2` (the engine, its tests), `fd0ac26a` (the walk), `a95b6387` (`docs/OUTPUT_DRIVERS.md`), then this note.
- **Runs** (macOS arm64, Java 25), on the final code: `streaming-engine-test`, `engine-wire-test`, `idn.driver-test`, `fake-dac-test`, `output-lifecycle-test`, `show-clock-test` and `output-runtime-walk-test` (its 10 default seeds) in one JVM: 140 tests, 992 assertions, 0 failures. UI `streaming-status-test`: 10 tests, 53 assertions, 0 failures. `docs-test`: 5 tests, 0 failures. kondo on `src test` as CI runs it: 0 errors, 0 warnings. The reflection check passes. The integrator runs the 200-seed walk.

## Requests for other lanes

- **Integrator:** the 200-seed output walk (`OUTPUT_WALK_SEEDS=200 clj -M:<platform>:test -n laser-show.backend.output-runtime-walk-test`) and the full suites, since `check` is stricter for every test that streams to a fake DAC, and the driver's config rule changed. Since round 3 the walk also varies frame rates and the clock (about 4 s a seed here, so about 13 minutes for 200). Mark follow-ups #1-#3 built in `plans/2026-12-01-agent-practices-review/00-overview.md`, #22 built and #23 decided (no change). After the merge, delete this plan, pinning its links first (Start here).
- **No lane owns it:** `dev/laser_show/output_watch.clj`'s `summary` counts frames of chunk type 0x02 only. A fragmented stream's first fragments (0x03) would be missed; `fake-dac/frames` keeps both. It doesn't arise while no projector fragments.

## Questions for the owner

Both answered on 2026-12-02 (`plans/2026-12-01-agent-practices-review/00-overview.md`, Round 2, #22 and #23):

1. Frames more than 250 ms apart (an engine below 4 fps, or one paced by the show clock below 12 fps when ticks stop) can't meet §2.2 by any rule in the driver (timeline F). Should the engine's keepalive cap its gap, or a driver thread send config-only void messages, or is 60 fps the only rate that must hold it? **Decision #22: cap the engine's send gap; every frame rate must meet §2.2.** Built in Round 3.
2. Stream §1.2 keeps the two low bits of types 0x80-0xBF for "future extension versioning", so a later laser projector could report 0x81-0x83. Keep `filter-laser-services` to 0x80 and 0x01? **Decision #23: yes, 0x80 and 0x01 only.** Nothing changes.
