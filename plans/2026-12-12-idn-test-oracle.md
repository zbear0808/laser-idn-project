# IDN tests read the wire with the mock's words

**Status:** Proposed (2026-12-12)   **Last verified against:** `de433e84` (laser-idn-project), `eb3a1aa` (idn-mock-receiver)
**Depends on:** none   **Supersedes:** none   **Related findings:** tech-debt/07 (§ 4 of that plan keeps all 14 command constants), tech-debt/09 P5 (the wait helpers), consolidation-review `07-tests-b.md:173`

Tier 1 by the planning guide: test code, `dev/laser_show/output_watch.clj`, two new public fns in idn-mock-receiver and a move of its pin. Not one byte the app sends changes, and no file under `src/` is touched. Paths are under laser-idn-project unless they start with `idn-mock:`, which means the idn-mock-receiver repo (`~/Documents/github/idn-mock-receiver`, `main`, `eb3a1aa`).

## Start here

Nothing is built. Next is P1 (laser-show only, no pin move). P2 is the mock repo's commit; P3 moves the pin and uses it. Read § 1, then § 7's table, which becomes P2's tests.

Why: some IDN tests decode our encoder's output with our own parser, or expect our own constants. If one of those constants were wrong, the encoder and the test would agree. The mock is the independent reader (AGENTS.md § Outside Oracles), so tests should ask it, in its own words. The same "did this sender close" check is also copied four times.

## Decisions for the owner

1. **Who owns the close check.** Four tests and `output-watch` each work out "this sender closed its stream properly" in their own way. ★ The mock gets one function for it (P2), and laser-show's pin moves to that commit with an `Oracle-change:` trailer. *Or* keep it in laser-show: one copy in the NEW test-support namespace (P1), and no pin move. That's cheaper, but the check stays in laser-show's words. Blocks P2 and P3.
2. **The mock's version number.** ★ No `VERSION` bump or `v*` tag: laser-show pins by commit. *Or* 1.0.0 → 1.1.0 with a release, which costs a CI release run and adds nothing for us. Blocks nothing.

Reply all ★, or name the ids you'd change.

## 1. Current behaviour

**A. The close check, ×4.** Each checks that a sender's last two decoded messages are a channel message with a void chunk and the close bit, then an IDN-RT close. Each uses laser-show's `hello/CMD_RT_CLOSE`, `hello/CMD_RT_CHANNEL_MESSAGE` and `stream/CHUNK_TYPE_VOID`:
- `test/laser_show/backend/engine_wire_test.clj:64-69` `close-pair?` (also checks `0x40` and a nil payload). Used at `:75`, `:152`, `:260`.
- `test/laser_show/backend/output_lifecycle_test.clj:96-107` `closed-ports`, and `every-sender-closed?` (`:109-111`). Used at `:206`, `:261`, `:272`, `:276`, `:299`, `:707`, `:857`.
- `test/laser_show/backend/output_runtime_walk_test.clj:468-478` `closed-ports`, the same code. Used by `unclosed` (`:480-485`) and the report (`:683`).
- `dev/laser_show/output_watch.clj:97-104` `close-pair?`, on raw datagrams. Used by `stop-streaming!` (`:106-109`) and `summary` (`:135`).
- A fifth form: `test/laser_show/backend/streaming_engine_test.clj:480-482` counts `hello/CMD_RT_CLOSE` messages, and `test/laser_show/idn/encoder_wire_test.clj:99` waits for the last `:cmd` to be `hello/CMD_RT_CLOSE`.

**B. Our parser checking our encoder.**
- `streaming_engine_test.clj:19-28` `receive-all` (a raw `DatagramSocket`) and `:30-34` `header` (laser-show's `hello/parse-packet-header`). `close-uses-engine-sequence-test` (`:36-58`) checks sequence numbers and the close commands with them. `target-address-resolved-once-test` (`:60-77`) and `stats-keep-the-frames-fit-record-test` (`:189-`) use a raw socket only as somewhere to send to.
- `test/laser_show/idn/driver_test.clj:136` maps `hello/parse-packet-header` over the mock's raw `:received` bytes.

**C. Expected values in our own constants**, on messages the mock decoded:
- `encoder_wire_test.clj:54-57` (`hello/CMD_RT_CHANNEL_MESSAGE`, `stream/SERVICE_MODE_GRAPHIC_DISCRETE`, `stream/CHUNK_TYPE_FRAME_SAMPLES`), `:66-67` (`…CHANNEL_MESSAGE`, `stream/CHUNK_TYPE_VOID`), `:70` (`hello/CMD_RT_CLOSE`), `:78` (`…FRAME_SAMPLES`), `:99` (`…RT_CLOSE`)
- `engine_wire_test.clj:92` (`stream/SERVICE_MODE_GRAPHIC_DISCRETE`)
- the § 1.A sites

The mock already exports the spec's words: `idn-mock:src/idn_mock/wire.clj:25-31` (`cmd-channel-message`, `cmd-close`, …), `:38-42` (`chunk-void`, `chunk-frame-samples`, …), `:46-47` (`mode-graphic-discrete`).

**D. The same command set written 24 times.** `:commands #{0x40 0x44}` is the commands laser-show sends, which `idn-mock.receiver/violations` and `idn-mock.wire/check` judge against:
- `output_watch_test.clj:60`
- `engine_wire_test.clj:34`
- `output_lifecycle_test.clj:46`, `:278`, `:561`
- `idn_stream_test.clj:425`
- `streaming_engine_test.clj:265`, `:385`, `:498`, `:535`
- `output_runtime_walk_test.clj:662`
- `wire_property_test.clj:188`
- `driver_test.clj:69`, `:83`, `:91`, `:95`, `:100`, `:106`, `:115`, `:163`
- `encoder_wire_test.clj:73`, `:100`
- `show_clock_test.clj:280`
- `dev/laser_show/output_watch.clj:134`

**E. The fixture, ×2.** `engine_wire_test.clj:25-36` and `output_lifecycle_test.clj:39-48` are the same `with-fake-dac`: start a mock, bind `*dac*`, reset a skip atom (`:19`, `:37`), check `violations` in `finally`, stop.

## 2. Root cause

The fake DAC moved out to idn-mock-receiver (`d6e6e23f`), and the tests were changed only as far as their requires. The helpers they had grown stayed where they were, still in laser-show's own words.

## 3. Reuse / extend

| Existing thing | How it's reused |
|---|---|
| `idn-mock:wire.clj:25-47` public constants | Expected values and the command set (§ 1.C, D) |
| `idn-mock:receiver.clj:183` `messages`, `:195` `senders` | `closed-senders` (P2) is built like `senders`, with the same options |
| `idn-mock:wire.clj:596` `decode-step`: a 0x44/0x45 is a graceful close, 0x46 an abort (`:34`); `:payload` is nil when empty (`:621-623`) | `closed?` (P2) reads `:cmd` only |
| `test/laser_show/test_support/engines.clj` | Unchanged; the converted streaming tests keep `create-engine` and `stop!` |
| `idn-mock:test/idn_mock/packets.clj` `packet`, `message` | P2's tests build datagrams with them |

## 4. Changes per namespace

**P1, laser-idn-project (no pin move):**
- `laser-show.test-support.fake-dac` (**NEW**, `test/laser_show/test_support/fake_dac.clj`). § 1.D and E name one place for them:
  - `app-commands`: `#{wire/cmd-channel-message wire/cmd-close}`, the IDN-RT commands laser-show sends.
  - `with-checked-dac [skip f]`: starts a mock, resets the `skip` atom, calls `(f fake)`, and in `finally` asserts `(dac/violations fake :commands app-commands :skip @skip)` is empty, then stops the mock.
- `engine_wire_test.clj:25-36`, `output_lifecycle_test.clj:39-48`: each fixture becomes a call to `with-checked-dac`. Engine_wire's stops its engines inside `f`, before the check, as now.
- The 24 sites of § 1.D: `:commands fake-dac/app-commands`.
- § 1.C: the mock's constants (`wire/cmd-channel-message`, `wire/cmd-close`, `wire/chunk-void`, `wire/chunk-frame-samples`, `wire/mode-graphic-discrete`). The *inputs* built with our encoder (`encoder_wire_test.clj:41`, `wire_property_test.clj:103`) keep laser-show's constants: they are the thing under test.
- `streaming_engine_test.clj`: `receive-all` and `header` go, along with the `DatagramSocket`/`DatagramPacket`/`SocketTimeoutException` imports they need. The three tests send to `(dac/start!)`. `close-uses-engine-sequence-test` reads `(dac/messages fake)`: `:seq` counts 1…n, the last two `:cmd`s are `wire/cmd-channel-message` (void chunk, `:close?`, channel 3) and `wire/cmd-close` with a nil `:payload`. It keeps the whole close shape, so the shape stays pinned after P3.
- `driver_test.clj:136`: `(mapv (juxt :cmd :seq) (dac/messages fake))`, the same expected `[[0x40 65535] [0x40 0] [0x40 1] [0x44 2]]`.

**P2, idn-mock-receiver (`main`):**
- `idn-mock.wire` (existing, `idn-mock:src/idn_mock/wire.clj`): **NEW** `closed? [msgs]`. True when one sender's decoded messages, in order, end with a graceful close (`cmd-close` or `cmd-close-ack`, Hello §6.2.2). An abort, a channel close alone, a time-out and anything after the close are not one. It goes after `decode-all` (`:747`).
- `idn-mock.receiver` (existing, `idn-mock:src/idn_mock/receiver.clj`): **NEW** `closed-senders [rx & opts]`. The set of source ports whose messages are `closed?`, with `messages`' options (`:since-ns`). It goes after `senders` (`:195`).
- Tests (§ 8), and one line under README's "What it does" (`idn-mock:README.md:39`).
- `interop/idn_mock/laser_show_test.clj`: unchanged.

**P3, laser-idn-project (moves the pin):**
- `deps.edn:105`, `:200`, `:227`, `:252`, `:322`: all five go to P2's sha, in one commit with the trailer `Oracle-change: idn-mock-receiver gains closed?/closed-senders; the decoder and its rules are unchanged` (`.github/workflows/commit-trailers.yml:86-92`). `encoder-wire-test/one-receiver-in-every-alias-test` (`encoder_wire_test.clj:105-109`) keeps the five equal.
- § 1.A's four copies go:
  - `engine_wire_test.clj:75`, `:152`, `:260`: `(contains? (dac/closed-senders *dac*) port)`, or `(seq …)` where the test has one engine.
  - `output_lifecycle_test.clj`: `closed-ports` becomes `dac/closed-senders` at each call site, and `every-sender-closed?` becomes `(= (dac/senders *dac*) (dac/closed-senders *dac*))`.
  - `output_runtime_walk_test.clj:468-478`: deleted; `unclosed` and `:683` call `dac/closed-senders`.
  - `output_watch.clj:97-104`: deleted. `stop-streaming!` waits on `(seq (dac/closed-senders fake))`; `:close-arrived?` is the same test.
  - `streaming_engine_test.clj:480-482`: `(= (count engines) (count (dac/closed-senders fake)))`.
  - `encoder_wire_test.clj:99`: `(seq (dac/closed-senders fake))`.

## 5. State placement

No app state. `app-commands` is a constant in test code. The mock's new fns read `:received`, the receiver's own atom (`idn-mock:receiver.clj:122`), and write nothing.

## 6. Events and effects

None.

## 7. Data examples and invariants

`idn-mock.wire/closed?`, one sender's messages (`:cmd` and the fields that matter):

| Messages, in order | `closed?` |
|---|---|
| `0x40` frame…, `0x40` void with close bit, `0x44` with no payload (laser-show's pair) | true |
| `0x40` frame…, `0x44` carrying a close message (Hello §6.2.2) | true |
| `0x40` frame…, `0x45` | true |
| `0x40` frame…, `0x46` (abort) | false |
| `0x40` frame…, `0x40` void with close bit, nothing after | false |
| `0x40` frame…, `0x44`, `0x40` frame (reopened) | false |
| `[]` | false |

`closed-senders`: client A sends a frame then `0x44`; client B sends a frame only → `#{A}`. With `:since-ns` after A's close → `#{}`.

Invariants:
- `closed-senders` ⊆ every port in `messages`. A port that closed without a frame is in it and not in `senders`.
- laser-show's exact two-packet close shape stays pinned twice: `encoder-wire-test/decodes-what-stream-encodes-test` (the encoder) and `streaming-engine-test/close-uses-engine-sequence-test` (the engine). `:commands app-commands` still refuses a `0x45` or `0x46` from laser-show.
- No assertion is loosened: every converted test checks what it checked before.

## 8. Tests

- **P1:**
  - `laser-show.test-support.fake-dac-test/with-checked-dac-fails-on-a-broken-stream-test` (**NEW**): a datagram with a bad sequence fails the check; the same rule in `skip` passes.
  - Then the touched namespaces, unchanged in what they assert: `laser-show.backend.engine-wire-test`, `output-lifecycle-test`, `streaming-engine-test`, `idn-stream-test`, `output-runtime-walk-test` (default seeds), `laser-show.idn.encoder-wire-test`, `driver-test`, `wire-property-test`, `laser-show.services.show-clock-test`, `laser-show.output-watch-test`.
- **P2** (mock repo, `clj -M:<platform>:test`, then `clj -M:<platform>:test:interop`):
  - `idn-mock.wire-test/closed-test` (**NEW**): § 7's table, built with `idn-mock.packets`.
  - `idn-mock.receiver-test/closed-senders-test` (**NEW**): the two clients, on loopback.
- **P3:** P1's list again, plus `encoder-wire-test/one-receiver-in-every-alias-test`. The integrator runs `OUTPUT_WALK_SEEDS=200 clj -M:<platform>:test -n laser-show.backend.output-runtime-walk-test` before the land: the walk's close check changes hands.
- Kondo on `src test scripts` and on `dev`.

## 9. Out of scope / alternatives considered

- **Deleting the eight command constants `src/` doesn't use** (`src/laser_show/idn/hello.clj:14-29`: ping, client group, `…_ACK`, abort, acknowledge): not done. tech-debt/07 § 4 keeps all 14 (`plans/2026-12-04-tech-debt/07-idn-hello.md:114`): `hello-test/command-words-test` pins them as the spec's words, and its item 2.1 needs 0x41 and 0x47.
- **`dac/wait-for!` used for waits that aren't on the DAC** (about 119 calls) and `test/laser_show/output/lsps_receiver.clj:122`'s copy: tech-debt/09 P5 moves them to `test-support.wait/until` (consolidation-review `07-tests-b.md:173`). Not duplicated here.
- **Never from the mock:** `src/` never requires idn-mock (it's on the `:dev` and test classpaths only, and the encoder sharing the checker's constants would end the check). The mock's `src/` and `test/` never require laser-show; laser-show's encoder tests stay here.
- **Kept as they are:** `hello_test.clj:8` `valid-scan-response` (an independent byte literal the parser tests edit), `test_support/idn_datagrams.clj` (wraps with our encoder on purpose), the scan-rate and port constants in `lsps_test.clj:57` and `engines.clj:26` (laser-show's settings, not the spec's), `recording_driver.clj` and `lsps_receiver.clj` (not IDN), `reference_test.clj` (an outside oracle).
- **Alternative to P2:** decision 1's other option.
- **The projector simulation** (scanner model, profiles, several units) would move the pin again. It's a separate plan, not written yet; P2 doesn't wait for it.
- Refactor in place (rule 12): no module is replaced.

## 10. Lanes and merge order

One agent, in order: three small phases that share files.

| Phase | Branch | Owns | Merges after |
|---|---|---|---|
| P1 | `idn-test-oracle/p1` (laser-idn-project) | `test_support/fake_dac.clj` and its test, § 1.B–E sites | — |
| P2 | idn-mock-receiver `main` | `wire.clj`, `receiver.clj`, their tests, README | — (independent of P1) |
| P3 | `idn-test-oracle/p3`, from P1 | `deps.edn`'s five pins, § 1.A sites, `output_watch.clj` | P1 and P2 |

Overlap: tech-debt/06 (streaming loop) names `engine-wire-test` and `output-lifecycle-test` as its pins, and tech-debt/07 P2 renames `hello/send-packet-to`, which `target-address-resolved-once-test` redefines. Whichever lands second rebases its test edits. Neither changes what these tests assert.
