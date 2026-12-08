# 10 · Dead and test-only code: idn / output / backend / profiling

**Status:** Review (2026-12-07)   **Code at:** `998732ea` (branch `consolidation-review/review`)
**Scope:** the 69 rows of `dead-vars.tsv` under `src/laser_show/{idn,output,backend,profiling}/`, plus the vars in these paths the script misses (§ 5).
**Method:** *Read* (the code, the tests, `plans/`, `docs/`, `test-resources/addons/`), *Ran* (rg, `git log -S`, the spec PDFs as text via pypdf, and a transitive dead-var pass of my own over clj-kondo's analysis: `/tmp/dead-output/trans.clj`, which drops self-calls and calls from other dead vars). No tests were run.
**Builds on:** `05-output-tooling.md` (F1 JFR, F10 packet writers), tech-debt/06 (B2, P3) and tech-debt/07 (P1). It doesn't repeat them: where a row is already theirs, the row says so and gives the evidence again at this sha.

## 1. Summary

| Class | Rows | What they are |
|---|---|---|
| A, incomplete | 0 | (one hidden var, `hello/ping-device`, is A: § 3.1) |
| B, superseded | 10 | Hello's DAC registry and its sends/close/abort/ping; `create-engines`; stream's `DEFAULT_CHANNEL_ID` and `max-points-for-size` |
| C, test seam | 5 | `output-errors/clear!`, `se/create-engine`, `se/stop!`, `compact-config`, `validate-packet` |
| D, spec / public API | 45 | 12 add-on API vars (keep); 5 Hello command words (keep, pinned); 28 unused spec constants (stream tables, service types, `LINK_TIMEOUT_MS`, `CONTENT_ID_CHANNEL_MSG_BASE`) |
| E, false positive | 4 | `OutputConfig`/`map->OutputConfig` (made by `defrecord`); `jfr/print-status`, `print-recordings` (`resolve` in `dev/user.clj`) |
| F, dead leftover | 5 | `fragment-count`, `fragmentation-stats`, `service-type-name`, `point->output-values`, `default-graphic-tags` |

**Lines deleted, est.:** ~620 src / ~160 test, with ~25 test lines added (a test-support engine builder). Of the src lines, **~365 are already tech-debt/07 P1's** (the Hello cluster) and ~18 are tech-debt/06 P3's (`create-engines`). That leaves **~240 src lines that no plan owns yet**: the stream constants and self-decoder, fragmentation's counters, `point->output-values`, and the `create-engine` move.

**Worth finishing:** none of my rows. One hidden var is a seed: `hello/ping-device` is the "Test" button that `plans/2026-12-03-ux-review/01-first-run.md:81`, `:204` proposes, and tech-debt/07 P1 deletes it (§ 3.1). The two ACK words (0x41, 0x47) are needed by tech-debt item 2.1 and honest-status, and they stay anyway.

**Safety stage:** none of these rows are in it (`frame_rules.clj`, `safety.clj`, `guard-safety` don't appear). **Oracles:** nothing here touches `reference_test.clj` or `test-resources/idn-reference/`. The Hello parsers that the reference test calls are live and stay.

## 2. Table

Paths are under `src/laser_show/`. "tests" counts the test lines that go, or `→` for tests that are moved to something else.

| file:line | var(s) | class | evidence | recommendation | src / test lines |
|---|---|---|---|---|---|
| `output/api.clj:28-78` | `X Y R G B`, `blanked?`, `compile-layout`, `bytes-per-point`, `encode-points!`, `scale-xy`, `scale-color`, `scan-duration-us` | D | *Read*: the ns docstring says it's "the only namespace an add-on may depend on". `docs/OUTPUT_DRIVERS.md:35`, `:286-308`, `:379`, `:610` document each var by name. `test-resources/addons/udp/…/driver.clj:17`, `:21` uses `blanked?` and `scan-duration-us`. `api_test/api-reexports-test` pins each var against the namespace it re-exports. Add-on jars outside the repo can use any of them, so they're public API, not dead code | **keep public** | 0 / 0 |
| `idn/hello.clj:15-16`, `:24`, `:26`, `:28` | `CMD_CLIENT_GROUP_REQUEST/RESPONSE`, `CMD_RT_CHANNEL_MESSAGE_ACK`, `CMD_RT_CLOSE_ACK`, `CMD_RT_ACKNOWLEDGE` | D | *Read*: `hello_test/command-words-test` pins all 14 words, citing Hello §2.1 and Wireshark's `packet-idn.c`. tech-debt/07 §4 P1 keeps them, since item 2.1 (ACKs) needs 0x41 and 0x47 (honest-status 00-plan:50 also cites them) | **keep public**. Optionally one `;; IDN-Hello §2.1: commands` header over `:13-28`, which AGENTS allows | 0 / 0 |
| `idn/hello.clj:11` | `LINK_TIMEOUT_MS` | D | *Ran* (pypdf): Hello §7.2, "the link SHALL time out after 1 second". Nothing reads it. The live bound is `streaming_engine.clj:91` `MAX_GAP_MS` 200 | **delete** (tech-debt/07 P1 lists it) | 2 / 0 |
| `idn/hello.clj:392-395`, `:397`, `:410` | `SERVICE_TYPE_VOID/UART/DMX512/MIDI/AUDIO`, `service-type-name` (+ hidden `service-type-names` `:400`) | D / F | *Ran*: no reader. `filter-laser-services` (`:664`) uses only the two laser types, which stay | **delete** (07 P1) | 20 / 0 |
| `idn/hello.clj:195`, `:233`, `:238`, `:269`, `:486`, `:497`, `:507` | `unregister-dac!`, `reset-dac-sequence!`, `reset-all-dac-sequences!`, `reset-sequence-counter!`, `ping-dac!`, `close-dac-connection!`, `abort-dac-connection!` | B | The registry came with the initial Hello library (`060f92ac`/`2ef31a2c`, 2025-12). It was superseded by the `:idn` driver's session (`5a9a41c2`, 2026-11-20): `idn/driver.clj:59` has its own `:sequence-counter`, and `:162-163` sends the channel close and then RT close (Hello §6.2.2), which is what `close-dac-connection!` would have done. No plan asks for abort (*Ran* rg `plans/`). This is the visible tip of the ~365-line cluster in § 3.1 | **delete** with the cluster (07 P1) | in § 3.1 |
| `idn/stream.clj:19`, `:25-31`, `:36-42`, `:46-56`, `:69-71` | `CONTENT_ID_CHANNEL_MSG_BASE`; 5 chunk types, 6 service modes, 7 tags (`BREAK`, two shutter hints, `Z`, `INTENSITY`, `BEAM_BRUSH`, `WAVELEN_PREFIX`), 3 colour wavelengths | D | *Ran*: no reader anywhere, and no test. Each sits under a `;; IDN-Stream §…` header (CONTENT_ID: §2.1, *Ran* pypdf). Only DMX/audio/effects/intensity/extra-colour output would need them, and no plan builds those (*Ran* rg `plans/`). The encoder writes the channel-message bit as a literal `0x80` (`stream.clj:226`, `fragmentation.clj:148`). `idn-mock.wire` decodes with its own words by design (`encoder_wire_test` ns docstring), so nothing pins these | **delete** ★, or keep the tables complete (§ 3.2) | 25 / 0 |
| `idn/stream.clj:77` | `DEFAULT_CHANNEL_ID` | B | A copy of `idn/driver.clj:27` (same name, 0), and only the driver's has a reader (`streaming_engine.clj:189`, inside the test-only `create-engine`) | **delete**. The driver's copy goes with the `create-engine` move (§ 3.4) | 1 / 0 |
| `idn/stream.clj:181` | `max-points-for-size` | B | Superseded by `max-points-per-message` (`:192`), which also handles the config header. Both date from `2ef31a2c` | **delete** | 7 / 0 |
| `idn/stream.clj:118` | `default-graphic-tags` | F | *Read*: an alias of `tags-16bit-xy-8bit-color`. Only `idn_stream_test.clj:90` reads it, to pin the tag words | **delete**; the test names `tags-16bit-xy-8bit-color` (the pin stays) | 2 / 0 (1 edit) |
| `idn/stream.clj:477` (+ hidden `:423`, `:450`, `:463`) | `validate-packet`, `parse-channel-message-header`, `parse-channel-config-header`, `packet-info` | C | *Ran*: src never decodes a Stream message. These serve only tests: 6 + 4 + 7 uses in `idn_stream_test`, `fragmentation_test`, `streaming_engine_test.clj:50`. `validate-packet` checks one thing (total size = length). The encoder is then checked by its own decoder and constants. `idn-mock.wire/check` and `decode-all` (on every test alias, `deps.edn:193`, `:234`, `:260`, `:311`) do it from outside | **move**: tests to `idn-mock.wire` ★, or into `test_support/` (§ 3.3) | 75 / → |
| `idn/stream.clj:399` (hidden) | `empty-frame-packet` | F | Its two arities make it look used. Only `idn_stream_test.clj:27` calls it | **delete**; the test calls `frame->packet` with `(t/empty-frame)` | 9 / → |
| `idn/output_config.clj:18` | `OutputConfig`, `map->OutputConfig` | E | Made by `defrecord`. `->OutputConfig` builds `default-config`, `standard-config`, `compact-config` and `make-config` (`:25-43`) | **keep**. A plain map would work, but this is the per-point path: not worth a scorecard run | 0 / 0 |
| `idn/output_config.clj:33` | `compact-config` | C | It's the 8/8 config, which the app can reach (`output/driver.clj:197-200` accepts 8-bit XY). Tests use it as the third named fixture (11 uses: `encoder_wire_test`, `engine_wire_test`, `wire_property_test` …) | **keep public**, beside its two siblings | 0 / 0 |
| `idn/output_config.clj:94` | `point->output-values` | F | *Ran*: `git log -S` shows one commit (`6ca597e1`, 2026-01-02), and it only ever had tests. `stream/write-point!` inlines the conversions without boxing. `normalized->output-*` have tests of their own (`output_config_test` clamping tests, `encoder_wire_test` expected samples) | **delete** with `output_config_test.clj:49-66` | 16 / 18 |
| `idn/fragmentation.clj:90`, `:308` (+ hidden `MAX_FRAGMENTS_PER_FRAME` `:37`) | `fragment-count`, `fragmentation-stats` | F | No src caller. `fragment-count` is wrong: it caps at 256, where the split doesn't (tech-debt/07 §1: 273 vs 256). The split's own counts are pinned by `fragmentation_test.clj:60`, `:82-86` | **delete** both ★; 07 D4 deletes only the cap (§ 3.5) | 48 / 35 |
| `backend/multi_engine.clj:248` | `create-engines` | B | Superseded by `output_runtime/wanted` and `sync!` (`output_runtime.clj:58-70`, `:162`; `5dce1326`, 2026-11-16). It is the namespace's only read of app state. tech-debt/06 P3 deletes it, and its 2 tests move to `create-engine-for-projector` | **delete** (06 P3) | 18 / → |
| `backend/streaming_engine.clj:157`, `:612` | `create-engine`, `stop!` | C (B) | The IDN constructor from `2ef31a2c`, a wrapper over `create-driver-engine` since `5a9a41c2`. The app builds engines through `driver/projector-config` and then `create-driver-engine` (`multi_engine.clj:243`). Tests use them 18× and 39×. They carry six `:or` defaults (AGENTS § Defaults) and are the only reader of the driver's `DEFAULT_CHANNEL_ID`. tech-debt/06 B2 keeps them | **move to test-support** ★ (§ 3.4), or keep per 06 B2 | 55 / +25 |
| `backend/output_errors.clj:112` | `clear!` | C | It resets the namespace's private `errors` atom. 53 uses in 16 test files | **keep public**: test-support can't reach the private atom without `#'`, and it's one line | 0 / 0 |
| `profiling/jfr_profiler.clj:333`, `:370` | `print-status`, `print-recordings` | E | `dev/user.clj:305`, `:311` call them through `resolve`. They're documented as `(jfr-status)` and `(jfr-recordings)` in `docs/PROFILING.md:52-53` | **owner's Q2 / 05 F1**: option (a) deletes them with the recording layer | (in 05 F1) |

## 3. Clusters to decide

### 3.1 Hello's DAC registry: superseded, not an incomplete lifecycle
**What it was for:** the first IDN code (2025-12) was a stand-alone Hello library. It kept a registry of DACs, per-DAC sequence counters, sends to one or all DACs, ping, graceful close and abort, plus discover-and-register and a printing `-main`.

**What replaced it:** the `:idn` output driver (`5a9a41c2`). It has one session per projector and its own counter (`idn/driver.clj:59`, `:115`), and its close pair is the Hello §6.2.2 graceful close (`:162-163`). The projector list is the rig. So "close" is finished, in the driver. "Abort" is asked for by no plan or review (*Ran* rg), and the safety rule "a failure goes dark" is met by the stream itself.

**Size:** *Ran* spans at `998732ea` give ~365 src lines. Most of it isn't in the TSV, because the script counts a self-call (multi-arity) or a call from another dead fn as a use (§ 5). Tests: `hello_test.clj:216-280` and parts of `:172-188`, about 75 lines; `test/integration/idn_hello_test.clj`, 29 lines; `streaming_engine_test.clj:38-39`.

**Owner:** tech-debt/07 P1 already lists every piece; its § 1 list still holds at this sha.

**Conflict to answer:** P1 deletes `ping-device` (with `send-ping`), while ux-review 01-first-run (`:81`, `:204`, `:210`) wants a "Test" button built on it.
- **Delete with P1 ★:** if the button is built, a new ~15-line ping goes into P2's `idn.discovery`, using `idn.udp` and `timing/nanotime`. Today's version is the wrong shape for an effect anyway: a fixed 5 s blocking receive, sequence 100, `log/info` per call.
- **Keep:** `ping-device` and `send-ping` (~50 lines) move with P2 into `idn.discovery`, and the button calls them.

### 3.2 Stream's unused spec constants (25 lines)
They're spec values under `§`-cited headers, which AGENTS allows. But nothing reads them or pins them. No plan sends DMX, audio, effects, intensity or extra colour lines. The decoder the tests trust, `idn-mock.wire`, deliberately doesn't use them. The spec PDF is in `docs/`.
- **Delete ★:** the deletion test passes, and the used constants stay in their headed blocks.
- **Keep:** every table stays complete, at a cost of 25 lines with no runtime effect. That matches how Hello's command table is kept, but that table is pinned by `command-words-test` and is needed by item 2.1.

### 3.3 The Stream self-decoder (`validate-packet`, `packet-info`, two parsers: ~75 lines)
Nothing in the app decodes a Stream message. The tests use these to read what the encoder wrote, with the same constants the encoder used.
- **To `idn-mock.wire` ★ (M):** re-point about 17 assertions in `idn_stream_test` (`:220-264`, `:336-367`), `fragmentation_test` (`:233-251`, `:286`, `:323`) and `streaming_engine_test.clj:50` to `wire/decode-all` / `wire/check`. `parse-sequel-header-test` tests the parser itself, so it goes. The encoder is then checked from outside, as `encoder_wire_test` already is.
- **To `test_support/idn_decode.clj` (S):** the same code, out of `src`.
- Either way, src loses ~75 lines.

### 3.4 `se/create-engine` and `se/stop!`
- **Move ★ (S):** **NEW** `test/laser_show/test_support/engines.clj`, with `idn-engine` building the driver config explicitly and calling `se/create-driver-engine`, and `stop!`. Then:
  - src loses 55 lines, six `:or` defaults and `idn/driver/DEFAULT_CHANNEL_ID`;
  - there are 57 call-site renames in 6 test files.
- **Keep (06 B2):** it duplicates no setup, and the cost is a public fn only tests call.
- **Timing:** land the move with or after tech-debt/06 P1, whose backend fake-DAC helpers (00-overview "~50 after tech-debt/06") touch the same tests.

### 3.5 `fragment-count` and `fragmentation-stats`
07 D4 ★ deletes only `MAX_FRAGMENTS_PER_FRAME` and the `min`. That leaves a public counter nothing calls, which merely agrees with the split now.
- **Delete both ★:** 48 src / 35 test lines. The split's own counts are pinned (`fragmentation_test.clj:60`, `:82-86`).
- **Keep `fragment-count` without the cap:** 07 D4 as written.
- Fold this into 07 P1, which owns `fragmentation.clj`.

## 4. Order

1. **Now, no plan in the way:** delete `point->output-values`, stream's unused constants (★ § 3.2), `DEFAULT_CHANNEL_ID`, `max-points-for-size`, `default-graphic-tags` and `empty-frame-packet`. Focused tests: `idn.output-config-test`, `backend.idn-stream-test`, `idn.reference-test`, `idn.encoder-wire-test`. This is about 60 src lines. It touches the top and the tail of `stream.clj`, not 05 F10's writers.
2. **tech-debt/07 P1**, after the owner answers D1, D3 and D4, and the ping conflict in § 3.1. It takes the Hello cluster (~365 src / ~106 test lines), and ★ `fragment-count` and `fragmentation-stats` (§ 3.5). 05 F10 (packet writers) lands after it.
3. **tech-debt/06 P3:** `create-engines`.
4. **§ 3.3, the self-decoder → `idn-mock.wire`:** after 07 P1, since both edit `fragmentation_test`.
5. **§ 3.4, the `create-engine` move:** with or after 06 P1 and P3.
6. **JFR `print-*`:** with 05 F1, per Q2.

## 5. What `dead-vars.tsv` misses here

The script counts any use from the var's own namespace as live. That includes a multi-arity fn calling itself, and a call from a var that is itself dead. My transitive pass (*Ran*) finds these extra dead or test-only vars in my paths. Each is covered above or in § 3.1:
- **`idn/hello.clj`:**
  - `send-ping`, `send-rt-close`, `send-rt-abort`;
  - `get-dac-registry`, `register-dac!`, `clear-dac-registry!`, `get-dac`, `list-dacs`, `update-dac!`, `get-dac-sequence`;
  - `service-type-names`, `ping-device`, `send-to-dac!`, `send-to-all-dacs!`;
  - `discover-and-register!`, `get-available-dacs`, `discover-and-register-with-services!`, `-main`;
  - `CMD_PING_REQUEST/RESPONSE` and `CMD_RT_ABORT`, which are kept as pinned spec words.
- **`idn/driver.clj:27`:** `DEFAULT_CHANNEL_ID`, read only by test-only `create-engine`.
- **`idn/fragmentation.clj:37`:** `MAX_FRAGMENTS_PER_FRAME`.
- **`idn/stream.clj`:** `empty-frame-packet`, `parse-channel-message-header`, `parse-channel-config-header`, `packet-info`.

The pass also flags vars that are live: `output_runtime/install-shutdown-hook!` (through `app/start!` from `-main`), `jfr_profiler`'s recording fns (`resolve` in `dev/user.clj`) and `sample_format` (behind the API). The re-run in 00-overview § 6 should drop self-calls and iterate to a fixed point.

## 6. Remaining risks
- Add-on jars outside the repo can't be searched. Every `output/api.clj` var stays for that reason.
- idn-mock-receiver's own interop test calls `hello/discover-devices-with-services` (tech-debt/07 §1). That fn is live and not in this list.
- § 3.3's line counts for re-pointed assertions are estimates from reading, not from running the tests.
