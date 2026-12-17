# IDN Hello: the dead half out, the codec apart from the sockets

**Status:** P1's deletions built (consolidation wave 3, `consolidation2/idn`, 2026-12-08); the rest of P1, P2 and P3 proposed   **Last verified against:** `70b87435`
**Depends on:** none   **Supersedes:** none   **Related findings:** B5; B6; B7, B8 (their IDN parts); 04 #8, #16, #17 (its IDN parts); 04 MR4 (item 2.2, built here as P3); 04 QW5's dead code and IDN leftovers (item 3.9); 06 #14, 06 Q7's Hello and integration-suite part (item 3.10); theme T10

Tier 2 by the planning guide's path rule 2: IDN is a wire format. P1 and P2 are refactors that change no byte. P3 is item 2.2 (tier 1 in the review), under the same contract. Paths are under `src/laser_show/` unless they start with `test/`, `docs/`, `plans/` or `.github/`. Findings are *Read* at `70b87435` unless marked *Ran*.

## Decisions for the owner

"All ★" is a complete answer.

1. **What the DACs are sent.** The tier-2 question is answered No (the owner, 2026-12-09; AGENTS.md § No Users Yet): no DAC that worked before has to keep working, but the IDN spec and its oracles still bind. ★ Every datagram the app sends keeps its bytes, as the behaviour these refactors keep, pinned by a golden recorded on today's code (§ 7.1). P3 sends more of the same scan request (one per network), and no new kind. `laser-show.idn.reference-test`, `test-resources/idn-reference/` and the idn-mock-receiver pin stay untouched, so no commit needs `Oracle-change:`.
2. **Where Hello's network code goes (P2).** ★ `laser-show.idn.hello` keeps the packets, where the reference test calls them. **NEW** `laser-show.idn.udp` takes the four socket calls the driver and discovery use, and **NEW** `laser-show.idn.discovery` takes the scan. idn-mock-receiver's interop test (`interop/idn_mock/laser_show_test.clj` in that repo, not on this classpath) calls `hello/discover-devices-with-services`, so it follows in its own repo: one require, and P3's arguments. *Otherwise:* see § 9.
3. **The integration suite (P1).** ★ Delete `test/integration/`, the `:test-integration` alias, its CI step and the three doc lines that name it. `:test-all` keeps its idn-mock-receiver line and drops `test/integration`, so it then runs what `:test` runs. *Otherwise:* keep the alias for a real loopback test. That test needs the receiver in the alias's deps, which means a `deps.edn` line naming idn-mock-receiver, and CI reads that as moving the oracle (`commit-trailers.yml:86-92`). *Or* delete `:test-all` too: that needs the same trailer, and `encoder-wire-test/one-receiver-in-every-alias-test` expects five aliases (`encoder_wire_test.clj:106-112`).
4. **`MAX_FRAGMENTS_PER_FRAME` (P1).** ★ Delete it and `fragment-count`'s cap. Stream rev 002 §2.1 sets no limit and the split never applied it, so no byte changes. *Otherwise:* apply the cap in the split. That cuts a frame past 256 fragments after the safety stage, which drops the stage's dark hold (04 #1). It would be tier 2 safety work, needing your yes and `Safety-reviewed:`.
5. **Item 2.2 here (P3).** ★ Yes, after P1 and P2. It rewrites the code that P2 moves, and changes the three call assertions that P2 re-points. *Otherwise:* its own brief after P2, on the same files.
6. **When a scan ends (P3).** ★ At the budget (the scan's 3 s less 200 ms), or once a second passes with nothing sent or received. One unit is still found in about 1 s, as today. *Otherwise:* always at the budget. Every Scan then takes 2.8 s, but it also finds a unit that first answers after a second.

## Start here

- **Built:** P1's deletions, by consolidation wave 3 (`consolidation2/idn`; see As built). Every IDN spec constant stays, used or not (the owner, consolidation 12 § 10b), so § 1 and § 4's deletion of `LINK_TIMEOUT_MS`, the service-type constants and `service-type-names`/`service-type-name` no longer applies.
- **Next:** the rest of P1 (As built, *Left*), whose first commit is the golden, recorded on today's code; then P2.
- Read first: § 1, § 7.1, AGENTS.md § "Outside Oracles", and `test/laser_show/idn/reference_test.clj:1-23`.
- This plan builds 04 MR4 (item 2.2) as P3. It also builds the dead-code part and IDN leftovers of 04 QW5 (item 3.9; not its profiling part), and the Hello and integration-suite part of 06 Q7 (item 3.10).
- Item 2.1 (IDN acknowledgements) comes after P3.

## 1. Current behaviour

**`idn/hello.clj` is 897 lines (B5).** It mixes three jobs:
- **The codec:** the constants (`:12-33`, `:497-499`), `create-packet-header` (`:39-53`), `bytes-to-hex` (`:55-58`), `wrap-channel-message` (`:312-336`), the reply parsers (`:347-485`) and `filter-laser-services` (`:769-783`).
- **The sockets:** `:64-104`.
- **Discovery:** `send-scan-request` and `send-service-map-request` (`:128-152`), `discover-devices` (`:630-666`), `enumerate-device-services` (`:717-767`) and `discover-devices-with-services` (`:785-806`).

**Dead code, with no caller in `src/` or `dev/`.**
- **04 #16's ranges, confirmed:** `send-ping` and the `send-rt-*` helpers (`:110-126`, `:154-221`); the global counter, the DAC registry and its per-DAC counters (`:227-310`); `reset-sequence-counter!` (`:338-341`); ping and the DAC sends (`:520-624`); `discover-and-register!` and `get-available-dacs` (`:668-710`); `discover-and-register-with-services!` and a `-main` that only prints (`:808-897`).
- **Also dead, and not in 04 #16:** ~~`LINK_TIMEOUT_MS` (`:13`); five service-type constants~~ (deleted by consolidation D1, `ccb66525`, then restored: the owner keeps every spec constant, consolidation 12 § 10b); ~~`service-type-names` and `service-type-name` (`:493-496`, `:498`, `:501-514`)~~ (kept as the spec's service-type table); and three arities: `create-udp-socket [port]` (`:69-70`), `send-packet`'s `log-fn` (`:83-86`) and `receive-packet`'s 5 s default (`:90-91`).
- **Who uses it:** only tests (`hello_test.clj:196`, `:206-210`, `:233-323`; `test/integration/idn_hello_test.clj:12-34`).
- **Why nobody noticed:** clojure-lsp's `:clojure-lsp/unused-public-var` skips `laser-show.idn.hello` entirely (`.clj-kondo/config.edn:15-16`).

**Two of the lead's sizes are wrong:**
- `parse-service-map-response` is 43 lines, 20 of them docstring. The lead's 68 counted on to the next form.
- `enumerate-device-services` is 51 lines, half of them debug logging.

**Live callers.**
- **`idn/driver.clj`:** `create-udp-socket` (`:65`); `wrap-channel-message`, always with `:sequence` (`:223`, `:258-259`); `send-packet-to` (`:233`, `:262-263`); and the RT close header (`:260`).
- **Elsewhere:** `output/discovery.clj:80` calls `discover-devices-with-services broadcast timeout-ms 1000`, and `dev/laser_show/output_watch.clj:116` and `:119` read two constants.
- **Tests that redefine them:**
  - `send-packet-to` and `send-packet`: `streaming_engine_test.clj:68-70`, `:430-431`; `engine_wire_test.clj:232-233`, `:252-253`.
  - `discover-devices-with-services`: `output/discovery_test.clj:47`, `events/core_test.clj:980`, `ui_test/discovery_drivers_test.clj:77`.
  - `send-scan-request` and `receive-packet`: `hello_test.clj:186-187`.
- **Tests that pin today's call** `["255.255.255.255" 3000 1000]`: `core_test.clj:1019`, `:1135` and `discovery_drivers_test.clj:131`.

**Outside names.**
- `reference_test.clj:28` and `:80-142` call `hello/wrap-channel-message`, `parse-packet-header`, `parse-scan-response`, `parse-service-map-response` and `filter-laser-services`. Any edit to that file needs `Oracle-change:` (`commit-trailers.yml:41`).
- idn-mock-receiver's interop test, at the pinned `eb3a1aa`, calls the driver map and `hello/discover-devices-with-services "127.0.0.1" 1000 1000`. The library's `:paths` are `src` and `resources`, so this repo never loads that test.

**Three sequence counters (B6).**
- **hello's global counter** (`:227`) numbers a `wrap-channel-message` call made without `:sequence` (`:331`). No call in `src/` makes one. `streaming_engine_test.clj:38-39` calls the one-argument arity 500 times, so that a regression to the global counter would show.
- **The per-DAC counters** (`:291-310`) number only the dead DAC sends.
- **The session's counter** (`idn/driver.clj:94`, `:183-187`) is the one on the wire (`close-uses-engine-sequence-test`, `streaming_engine_test.clj:35`).
- Only the dead counter's 16-bit wrap is tested (`hello_test.clj:291-297`).

**The driver's debug log (B7, 04 #17).**
- `stream-log-counter` (`idn/driver.clj:198`) is one atom shared by every session. It is bumped once a frame, whether logging is on or off (`:218`).
- Its guard `(= service-id (or service-id 0))` (`:228`) is always true, because `open` sets `:service-id (or service-id 0)` (`:70`). Since repo-deslop (2026-12-07) `open` reads it bare: both config builders set it (`output/driver.clj` `idn-config` through `rig/output-number`, `streaming-engine/create-engine`'s `:or`), so the guard is still always true.

**Fragmentation (04 #17).**
- `MAX_FRAGMENTS_PER_FRAME` (`idn/fragmentation.clj:41-43`) caps only `fragment-count` (`:120`). The split (`:122-156`) and `frame->fragmented-packets` (`:286-346`) never apply it.
- Stream rev 002 §2.1 sets no limit: a sequel's timestamp is the first fragment's plus its 0-based number.
- So the two disagree. At standard config and a 100-octet MTU, a 3,000-point frame splits into 273 fragments (8 points in the first, 11 in each sequel), while `fragment-count` says 256.
- `fragment-count` and `fragmentation-stats` (`:352-375`) have no caller in `src/`, and `fragmentation_test.clj:361-364` checks the cap against itself.
- The driver fragments only when an engine is made with fragmentation on (`fragmentation.clj:14-18`).

**The integration suite (06 #14).**
- Since `61dbd344` moved the keyframe checks out, `test/integration/` holds only `idn_hello_test.clj`. Its two tests exercise the dead registry, sending real UDP to 127.0.0.1:7255 and :7256 (`:15`, `:29-30`). So the suite is now all dead code, not "mostly".
- CI runs it (`build-and-test.yml:277-278`). The runner fails when no test is selected (`test_runner.clj:144-149`), so the alias can't be left empty.
- `AGENTS.md:85`, `README.md:249-250` and `docs/MACOS_SETUP.md:215-218` name the alias, and `docs-test/instruction-aliases-are-in-deps-edn` checks them (`docs_test.clj:127-135`).

**Discovery (04 #8).**
- `discover-devices` ignores `timeout-ms`. Each receive waits 1 s, and every reply is kept, duplicates included (`hello.clj:638-664`).
- Re-read 2026-12-07 at `repo-deslop/integration` `6e5f5a31` (lane output): the 2-arity `discover-devices` (`hello.clj:526-555`) never reads `timeout-ms`; its loop's `receive-packet socket 1024 1000` (`:534`) ends the scan the first time 1 s passes with no reply. So a scan lasts 1 s after the last reply, whatever `timeout-ms` discovery passes (`output/discovery.clj` `idn-devices`): a DAC slower than 1 s to answer is never found, and a longer timeout changes nothing. kondo's `:unused-binding` (repo-deslop D1) is on at warning, with `laser-show.idn.hello` exempt in `.clj-kondo/config.edn` `:config-in-ns` for this binding and `-main`'s `args` (`:747`): the fix belongs here, and removes that exemption.
- Then each unit's service map is asked for in turn, each on its own socket, with up to 1 s for each (`:731-767`, `:799-806`).
- IDN scans only the selected address (`output/discovery.clj:67`, `:80`), not `:broadcast-addresses` (`:186`).
- The scan drops a late discoverer whole (`:156-165`).

**Section headers (B8):** `hello.clj` has 18, `idn/driver.clj` 6 and `idn/fragmentation.clj` 5.

**Lint (*Ran*):** `clj -M:kondo --lint` over `src/laser_show/idn`, `output/discovery.clj`, `test/laser_show/idn` and `test/integration` finds 0 errors and 0 warnings.

## 2. Root cause

- `hello.clj` was written as a Hello library of its own, with its own registry and counters. Its `-main` reads "Example usage of the IDN-Hello protocol implementation" (`:868`).
- The `:idn` driver took over streaming with its own session (`idn/driver.clj:14-17`), and used only the header, the wrap and the socket calls. The rest stayed, with its tests, and the lint exclusion hid it.
- Discovery then grew in the same namespace, so the codec, the sockets, the waits and the logging share one file and one test namespace.
- Discovery ends on silence rather than at a deadline, and asks the units in turn. The scan, though, gives every discoverer one deadline (04 #8).

## 3. Reuse / extend

| Existing thing (file:line) | How it's reused |
|---|---|
| `create-packet-header`, `wrap-channel-message` (`hello.clj:39-53`, `:312-336`) | every builder stays; the golden records their bytes |
| a session's `:sequence-counter` (`idn/driver.clj:94`, `:183-187`) | the only counter left |
| `dev-config/idn-stream-logging?` (`dev_config.clj:24-28`); the packet's sequence number (`idn/driver.clj:222`) | the log checks the flag first, then throttles on the sequence number: no counter, and no shared helper from tech-debt/06 |
| `stream-at!`'s fake clock (`driver_test.clj:19-41`); `receive-all` (`streaming_engine_test.clj:17-27`) | the golden's sessions |
| `rig-shows-test/record-golden!` (`test/laser_show/routing/rig_shows_test.clj`) | how the golden is written, once |
| the redefined replies of `hello_test.clj:181-188` | P3's scripted replies |
| `broadcast-addresses` and the `:broadcast-addresses` opts (`output/discovery.clj:50-57`, `:185-186`) | P3's addresses |
| `timing/nanotime` (`common/timing.clj:9`) | P3's clock, which tests redefine |
| the rig pairs one unit seen at two addresses (`routing/rig.clj:832-836`; 04 MR4's `:772` has drifted) | a dual-homed unit stays two rows |

## 4. Changes per namespace

**P1: the dead code out**
- **`laser-show.idn.hello` (existing):** § 1's dead code goes. `wrap-channel-message` keeps `[msg {:keys [client-group sequence]}]`, with `:sequence` now required. Its one-argument arity goes, and so does the global counter. All 14 command constants stay: `hello-test/command-words-test` pins them as the spec's words, and item 2.1 needs 0x41 and 0x47.
- **`laser-show.idn.driver` (existing):** `stream-log-counter` and its `swap!` go. With the flag on, the debug line is written for each packet whose sequence number is a multiple of `STREAM_LOG_INTERVAL`. The always-true guard and the section headers go.
- **`laser-show.idn.fragmentation` (existing):** `MAX_FRAGMENTS_PER_FRAME`, `fragment-count`'s `min` (★ D4) and the section headers go.
- **Tests and tooling:**
  - `hello_test.clj` loses the dead code's tests, and `streaming_engine_test.clj:38-39` (the global counter's lines) goes.
  - `test/integration/` goes (★ D3), and with it:
    - in `deps.edn`: the alias at `:187-195`, `:test-all`'s `test/integration` (`:211`, `:216`) and its comment (`:197`);
    - in `build-and-test.yml`: the step at `:277-278`, and the comments at `:229` and `:253`.
  - The alias leaves `AGENTS.md:85`, `README.md:249`, `docs/MACOS_SETUP.md:215-218` and the docstring at `test_runner.clj:2-3`. `README.md:250` then describes `:test-all` as "the unit tests, as :test".
  - `.clj-kondo/config.edn:15` stops excluding `laser-show.idn.hello`.

**P2: the codec apart from the sockets (★ D2)**
- **`laser-show.idn.udp` (NEW):** `create-udp-socket []`, `send-packet-to [socket data address port]`, `send-packet [socket data host port]` and `receive-packet [socket buffer-size timeout-ms]`. They move from `hello.clj:64-104` with their bodies and hints unchanged.
  - Why a new namespace: the driver and discovery both send through it, and the engine tests redefine `send-packet-to` there. Left in `hello`, the codec stays impure. Put in discovery, it would make the driver require the scan.
- **`laser-show.idn.discovery` (NEW):** `send-scan-request`, `send-service-map-request`, `discover-devices`, `enumerate-device-services` and `discover-devices-with-services`. They move from `hello.clj:128-152`, `:630-666`, `:717-767` and `:785-806`; only their aliases change.
  - Why a new namespace: this is the only Hello code that waits on the network and logs, and it is what P3 rewrites.
- **`laser-show.idn.hello` (existing):** the codec only, with no `java.net` import and no logging. Its ns docstring says so and names the two new namespaces. Its section headers go.
- **`laser-show.idn.driver` (existing):**
  - It requires `udp` for its socket calls (`:65`, `:233`, `:262-263`).
  - `DEFAULT_PORT` (`:32`) and `DEFAULT_TARGET_MTU` (`:43`) refer to `hello/IDN_HELLO_PORT` and `fragmentation/DEFAULT_TARGET_MTU` instead of repeating 7255 and 1400. `backend/streaming_engine.clj:226-230` keeps reading the driver's names.
- **`laser-show.output.discovery` (existing):** requires `laser-show.idn.discovery` (`:18`, `:80`).
- **Lint and docs:**
  - The `device-io` group (`.clj-kondo/config.edn:64`) gains `idn.udp` and `idn.discovery`. `idn.hello` stays in it, since nothing outside the output path needs the codec.
  - The `idn/` row of `AGENTS.md:28` names `discovery.clj` and `udp.clj`.
- **Tests:** § 1's redefinitions are re-pointed, and `hello_test.clj:181-188` moves to **NEW** `test/laser_show/idn/discovery_test.clj`.

**P3: discovery inside the scan's deadline (item 2.2; ★ D5, D6)**
- **`laser-show.idn.discovery`:** `discover-devices-with-services [addresses timeout-ms]` replaces the 1- to 3-arities. `discover-devices` and `enumerate-device-services` fold into it. It:
  - opens one socket with broadcast on, and sends one scan request to each distinct address;
  - asks for each unit's service map on that socket as soon as the unit's scan reply arrives;
  - reads replies until the budget runs out, or until **NEW** `QUIET_MS` (1,000 ms, today's wait at `hello.clj:646`) passes with nothing sent or received;
  - keeps each `[unit-id address]` once, and lists a unit whose map never comes with `:services []` and `:relays []`, as today;
  - skips a scan request whose send throws while another goes out, and rethrows the first error if every send throws, as today.
- **`laser-show.output.discovery` (existing):** `idn-devices` passes `(into [broadcast-address] broadcast-addresses)` and `(max 0 (- timeout-ms IDN_MARGIN_MS))`. **NEW** `IDN_MARGIN_MS` is 200, so IDN answers inside `start-discoverer`'s deadline check (`:165`).

## 5. State placement

| Key / path | Lives in | Written by | Undo/dirty? |
|---|---|---|---|
| `sequence-counter`, `!dac-registry`, `!dac-sequence-counters` (`hello.clj:227`, `:233`, `:291`) | runtime atoms | deleted in P1 | no |
| `stream-log-counter` (`idn/driver.clj:198`) | runtime atom | deleted in P1 | no |
| a session's `:sequence-counter` (`idn/driver.clj:94`) | runtime atom in the session map | `get-next-sequence!` (`:183-187`), on the engine's streaming thread | no; unchanged |
| P3's units seen, and the time of the last datagram | the scan loop's locals | IDN's discoverer, in the scan's future (`output/discovery.clj:156-165`) | no |

No app state changes.

## 6. Events and effects

| Event / effect key | Exists? | Dispatched from (file:line) | Pure? |
|---|---|---|---|
| `:projectors/scan-network` | yes (`events/handlers/projector.clj:115-125`, routed at `:979`) | Scan (`views/components/rig_strip.clj:130`); start-up (`app.clj:284`) | yes; unchanged |
| `:projectors/scan` effect | yes (`events/core.clj:551-563`, registered at `:1264`) | that handler | an effect; P3 changes how long IDN's discoverer waits inside it |
| `:projectors/scan-complete`, `-failed` | yes | the effect (`events/core.clj:557-563`) | yes; same shape |

No new event or effect.

## 7. Data examples and invariants

### 7.1 The contract: the bytes that stay

| Datagram | Octets | Built by | Sent by |
|---|---|---|---|
| scan request | `10 00 00 01` to each address, port 7255 | `create-packet-header` | `send-scan-request` (`hello.clj:128-139`), from `:643` |
| service map request | `12 00 00 01` to the unit, port 7255 | `create-packet-header` | `send-service-map-request` (`:141-152`), from `:737` |
| IDN-RT channel message | `40 00` + sequence + IDN-Stream message | `wrap-channel-message` | `send-frame!` (`idn/driver.clj:221-233`) |
| channel close, then RT close | `40 00 n` + close message; `44 00 n+1` | `wrap-channel-message`, `create-packet-header` | `send-close-pair!` (`:248-266`) |

The golden is **NEW** `test/laser_show/idn/hello_golden.edn`. `record-golden!` writes its hex; none is typed by hand.

```clojure
{:headers  {[0x10 0 1] "10000001" [0x40 5 258] "40050102" [0x40 0xFF 1] "400F0001" [0x44 0 0xFFFF] "4400FFFF" …}
 :wrapped  {[{:sequence 270} "AABBCC"] "4000010EAABBCC" [{:client-group 5 :sequence 1000} "AABBCC"] "400503E8AABBCC"}
 :requests [{:call :scan :address "192.168.1.255" :port 7255 :bytes "10000001"}
            {:call :service-map :address "10.0.0.5" :port 7255 :bytes "12000001"}]
 :sessions {:standard ["40000001…" "40000002…" "40000003…" "40000004…" "44000005"] ; 3 frames, then the close pair
            :fragmented […]   ; default config, MTU 200: a 40-point frame in 3 fragments, then the close pair
            :empty […]}}      ; [] then the close pair
```

**`wrap-channel-message` (P1)**

| Call | Today | After P1 |
|---|---|---|
| `(wrap-channel-message m {:sequence 270})` | `40 00 01 0E` + m | the same |
| `(wrap-channel-message m {:client-group 5 :sequence 1000})` | `40 05 03 E8` + m | the same |
| `(wrap-channel-message m {})` | numbered by the global counter | throws (`unchecked-short` of nil) |
| `(wrap-channel-message m)` | the same as `{}` | arity error |

**The driver's log (P1),** with `STREAM_LOG_INTERVAL` at 300 (`idn/driver.clj:199`)

| Logging | Packet's sequence | Today | After P1 |
|---|---|---|---|
| off | any | one `swap!` on the shared counter each frame | nothing |
| on | 300, 600, … | a line for every packet of each 300th frame, counted across all sessions | one line, for that packet |
| on | anything else | as above | nothing |

**`fragment-count` (P1).** For `(fragment-count n standard-config :target-mtu 100)`, 8 points give 1 and 9 points give 2. 3,000 points give 256 today and 273 after P1, which is what `(count (split-frame-into-fragments …))` gives.

**P3's scan,** with a 2,800 ms budget. Times are in ms after the scan requests go out.

| Replies | Today | After P3 (★ D6) |
|---|---|---|
| none | `[]` at 1,000 | `[]` at 1,000 |
| unit A at 5, its map at 10 | A, at about 1,010 | A, at about 1,010 |
| A at 5, no map | A with `:services []`, at about 2,005 | the same, at about 1,005 |
| A's scan reply every 600 ms (04's P6) | A seven times, after about 4,900 | A once, at 2,800 |
| A, B and C at about 5, no maps (04's P11) | all lost: "no answer within 3 s" | all three with `:services []`, at about 1,005 |
| A twice from one address (two networks scanned) | A twice | A once |
| one unit id from two addresses | two rows | two rows, one per address |
| A alone, at 1,500 | none: the socket closed at 1,000 | none, as today (D6's other option finds it) |

**Invariants.**
- **P1 and P2:**
  - every golden datagram stays the same;
  - `reference_test.clj`, `test-resources/idn-reference/` and every `deps.edn` line naming idn-mock-receiver stay unchanged, and five aliases still carry the receiver;
  - from P2 on, `laser-show.idn.hello` imports no `java.net` class;
  - `idn/` has no reflection.
- **P3:**
  - a scan returns by its budget, plus at most one receive;
  - every receive timeout is at least 1 ms, since `setSoTimeout 0` would wait forever;
  - each `[unit-id address]` is listed once, in the order of its first reply;
  - every request is one of § 7.1's 4-octet requests; only their number grows;
  - a unit that answered the scan is listed whether or not its map comes.

## 8. Tests (named test vars + fixtures)

The fixtures are a loopback `DatagramSocket` on port 0 and a redefined `timing/nanotime`, as `driver_test.clj:19-41` uses. No test binds port 7255, and none needs a display or a DAC.

**P1**
- **NEW** `laser-show.idn.hello-golden-test/bytes-are-the-golden-test` records the bytes three ways:
  - it calls the header and wrap builders directly;
  - it captures the requests with a recording `proxy` of `DatagramSocket`, so no datagram leaves;
  - it runs the sessions through `idn-driver/driver` to a loopback socket.
  - It encodes hex itself, not with `hello/bytes-to-hex`. **NEW** `…/record-golden!` writes the EDN once, in the pin commit, on today's code.
- **NEW** `laser-show.idn.driver-test/sequence-wraps-at-16-bits-test`: a session whose counter starts at 65534 numbers two frames and the close pair 65535, 0, 1 and 2. It goes in the pin commit, replacing `hello-test/dac-sequence-wrap-test`.
- **NEW** `laser-show.idn.fragmentation-test/fragment-count-is-the-splits-count-test`: n of 0, 1, 8, 9, 3,000 and 50,000, at MTUs 100, 576 and 1,400, in the three configs. It fails today at (3,000, 100), so it lands with the fix. It replaces `edge-cases-test`'s cap check (`fragmentation_test.clj:361-364`).
- **Deleted with their code:**
  - from `laser-show.idn.hello-test`: `dac-registry-test`, `dac-sequence-counter-test`, `dac-sequence-wrap-test`, `get-available-dacs-test`, `create-udp-socket-test`, and the auto-increment half of `wrap-channel-message-test`;
  - from `integration.idn-hello-test`: `send-to-dac-test` and `send-to-all-dacs-test`.
- **Green and unchanged:**
  - `laser-show.idn.reference-test`, `laser-show.idn.encoder-wire-test`, `laser-show.idn.wire-property-test`, `laser-show.idn.driver-test` and `laser-show.idn.fragmentation-test`;
  - `laser-show.backend.streaming-engine-test`, `laser-show.backend.engine-wire-test`, `laser-show.output-watch-test` and `laser-show.docs-test`;
  - `laser-show.backend.output-runtime-walk-test`, at its default seeds.
- **Run:**
  - `clj -M:mac-arm:test laser-show.idn laser-show.backend.streaming-engine-test laser-show.backend.engine-wire-test laser-show.output-watch-test laser-show.docs-test laser-show.backend.output-runtime-walk-test`
  - `clj -M:kondo --lint src test --parallel --fail-level warning`
  - `clj -M:mac-arm:reflection`

**P2**
- **The golden:** its EDN is unchanged (`git diff --stat` shows nothing for it). Only its two request calls move to the `discovery` alias.
- **NEW** `laser-show.idn.hello-test/hello-opens-no-sockets-test`: `(ns-imports 'laser-show.idn.hello)` holds no `java.net` class.
- **NEW** namespace `laser-show.idn.discovery-test`, holding the moved `discover-devices-leaves-out-malformed-replies-test`.
- **Re-pointed, with their assertions unchanged:**
  - `streaming-engine-test/target-address-resolved-once-test` and `…/failing-sends-wait-for-the-next-tick-test`;
  - `engine-wire-test/send-error-keeps-the-engine-alive-test` and `…/failed-sends-leave-the-config-due-test`;
  - `output.discovery-test/idn-device-names-test`;
  - `events.core-test/scan-runs-every-discoverer-test`, `…/idn-only-scan-unchanged-test`, and the other tests through `scan!` (`core_test.clj:972-990`);
  - `ui-test.discovery-drivers-test`, via `clj -M:test-ui:mac-arm:test-ui-headless -n laser-show.ui-test.discovery-drivers-test`.
- **Then** kondo, the reflection check, and the walk at its default seeds.

**P3**
- **NEW, in `laser-show.idn.discovery-test`.** Each test scripts its replies through a redefined `udp/receive-packet` that moves the fake clock, and records both request functions:
  - `scan-stops-at-its-budget-test` (P6);
  - `each-unit-is-listed-once-test` (the two "twice" rows);
  - `units-whose-maps-never-come-are-kept-test` (P11);
  - `a-quiet-second-ends-the-scan-test` (the first three rows, and the 1,500 row);
  - `every-address-gets-one-scan-request-test`;
  - `one-unreachable-network-skips-only-itself-test`;
  - `no-receive-waits-forever-test`.
- **NEW** `laser-show.output.discovery-test/idn-scans-every-interface-test`: `idn-devices` asks for the selected address, then each interface's, with 2,800 ms.
- **Changed on purpose, since they pin the call:** `core_test.clj:1019`, `:1135` and `discovery_drivers_test.clj:131` now expect `[["255.255.255.255" …] 2800]`.
- **The golden:** unchanged.
- **For the integrator to add beside H1** (`plans/2026-11-25-manual-checks.md`): with a DAC on Ethernet and the laptop also on Wi-Fi, Scan finds the DAC once, in about 1 s.

**Not needed:**
- **A contact sheet:** no frame changes.
- **A speed claim:** the driver loses one `swap!` a frame. That's *unverified*, and the scorecard's `:encode` doesn't include `send-frame!`.
- **A `Safety-reviewed:` trailer:** no safety-list file or function is touched, and the driver still sends only the engine's sanitized frames. CI's safety pattern (`commit-trailers.yml:43-56`) matches none of the edited lines.

## 9. Out of scope / alternatives considered

**Replace or refactor (rule 12).**
- P1 only deletes.
- P2 moves bodies unchanged: a refactor in place, with § 1's callers.
- P3 replaces `discover-devices` and `enumerate-device-services`. The seam is narrow: one caller (`output/discovery.clj:80`) plus the library's interop test. The moved malformed-replies test and the golden's request bytes pass on the old code first. No saved file, add-on API or driver map changes, so the persistent, rig-shows and add-on tests aren't at risk.

**D2's other homes, rejected.**
- Sockets kept in `hello`: the codec keeps `java.net` and logging.
- IDN's scan in `output/discovery.clj`: that file is every driver's scan, beside the add-on loader.
- One new namespace for both sockets and scan: the driver would have to require the scan.
- A re-export from `hello`: impossible, because the new namespaces require `hello`.

**Other alternatives.**
- If `proxy` can't subclass the JDK's `DatagramSocket`, the golden records the requests through a redefined `udp/send-packet-to`.
- `-main` doesn't become a REPL helper in `dev/`: it only prints.

**Not here.**
- `last-truncation-warn-ms`, the cut warning's shared throttle (`idn/stream.clj:331-345`). Its file is frame-copying/p4-encode's now, and item 1.3 (04 MR1) replaces `limit-points`; it waits for both.
- B7's other half (`backend/multi_engine.clj:55`, `:229`): tech-debt/06's.
- IDN's two default configs (04 #15), and LSPS's own socket (`output/lsps.clj:143`).
- The rounding (04 #12, item 3.7) and the acknowledgements (item 2.1). They change bytes on purpose, so each one re-records this golden in its own pin commit.

## 10. Lanes and merge order

One lane: each phase branches from master after the previous one merges.

| Lane | Branch | Owns (files, interfaces) | Focused tests | Merges after |
|---|---|---|---|---|
| P1, the dead code out (S) | `tech-debt/07-p1` | `idn/hello.clj`, `idn/driver.clj`, `idn/fragmentation.clj`, `hello_test.clj`, `test/integration/`; the suite's lines in `deps.edn`, `build-and-test.yml`, `AGENTS.md`, `README.md`, `docs/MACOS_SETUP.md`, `test_runner.clj:2-3`; `streaming_engine_test.clj:38-39`; `.clj-kondo/config.edn:15` | § 8 P1 | the owner's answers |
| P2, the split (S) | `tech-debt/07-p2` | **NEW** `idn/udp.clj`, `idn/discovery.clj`, `discovery_test.clj`; `hello.clj`, `idn/driver.clj`, `output/discovery.clj:18`, `:80`; § 1's redefinitions; `.clj-kondo/config.edn:64`; `AGENTS.md:28` | § 8 P2 | P1 |
| P3, item 2.2 (S–M) | `tech-debt/07-p3` | `idn/discovery.clj`, `idn-devices` in `output/discovery.clj`, the three call assertions | § 8 P3 | P2 |

**Seams.** Whichever change lands second rebases its own lines.
- **tech-debt/06:** `streaming_engine_test.clj` (`:38-39` in P1; `:9`, `:68-70` and `:430-431` in P2) and `engine_wire_test.clj` (`:8`, `:232-233` and `:252-253` in P2). All of it is mechanical, and `streaming_engine.clj:226-230` keeps the driver's constant names.
- **tech-debt/04:** if it moves the scan effect's tests out of `core_test.clj`, the re-pointed redefinition (`:980`) and P3's two assertions (`:1019`, `:1135`) go wherever those tests land.
- **tech-debt/09:** the lines this plan changes in `hello_test.clj`, `test/integration/` and `discovery_drivers_test.clj:77` and `:131` are this plan's.
- **tech-debt/13:** `.clj-kondo/config.edn:15` and `:64`, and the command block in `AGENTS.md`. This plan removes the section headers in its own three files, so 13's comment gate needn't touch them.
- **tech-debt/02, 05 and 08:** they edit other groups in `.clj-kondo/config.edn`. 08 may also widen the `device-io` regex at `:64`.
- **frame-copying/p4-encode:** no shared file. The golden does hold the encoder's bytes inside the driver's datagrams, so if p4 lands after P1, it must keep the golden green. p4's own pins (`encode_as_before_test.clj`) already demand that.
- **ci-macos-timing:** the docstring at `test_runner.clj:2-3`.
- **honest-status (ux-review/analysis):** it cites `hello.clj:29`, `:33` and `ping-device` (`:520`), and P1 deletes `ping-device`. It reads `discovery/interfaces`, which doesn't change.
- **idn-mock-receiver (outside this repo):** its interop test follows P2's namespace and P3's arguments, in its own repo. No pin moves here.
- **Item 2.1 (04 LE1), after P3:** `hello/parse-acknowledge` and the 0x41 command go into P2's `hello.clj`, and its pin commit re-records this golden.

## As built

**P1's deletions (consolidation wave 3, branch `consolidation2/idn`, 2026-12-08).** As-built note: `plans/2026-12-07-consolidation-review/as-built-w3-idn.md@5257d6b5`.

- **Deleted from `idn/hello.clj`:** `send-ping`, `send-rt-close`, `send-rt-abort`, the DAC registry and its per-DAC sequence counters, `ping-device`, `send-to-dac!`, `send-to-all-dacs!`, `ping-dac!`, `close-dac-connection!`, `abort-dac-connection!` (consolidation D-3 ★), `discover-and-register!`, `get-available-dacs`, `discover-and-register-with-services!` and `-main`. Their tests in `hello_test.clj` went with them.
- **Deleted from `idn/fragmentation.clj`:** `MAX_FRAGMENTS_PER_FRAME` (a practical limit, not a spec value), `fragment-count` and `fragmentation-stats` (★ D4). `edge-cases-test`'s MTU check counts `split-frame-into-fragments`' fragments instead.
- **The integration suite (★ D3):** `test/integration/`, the `:test-integration` alias, its CI step and the doc lines are gone; `:test-all` runs what `:test` runs.
- **NEW** `driver-test/sequence-wraps-at-16-bits-test`, the pin that replaces `dac-sequence-wrap-test`.
- **Kept, by the owner (consolidation 12 § 10b):** every constant (the 14 command words, the service types, `LINK_TIMEOUT_MS`), `service-type-names` and `service-type-name`. clojure-lsp's `:unused-public-var` (an `:exclude-regex` in `.clj-kondo/config.edn`) and `scripts/callgraph.edn` (a `:keep-regex`) leave public upper-case `laser-show.idn.*` vars alone.
- **No byte changed:** `idn.reference-test`, `encoder-wire-test` and `wire-property-test` are green and unedited.

**Left of P1:**
- Hello's global counter, `wrap-channel-message`'s one-argument arity and `reset-sequence-counter!`: `streaming_engine_test.clj:37` calls that arity, and the backend lane owned the file in wave 3. Drop that line, then the arity, the counter, `reset-sequence-counter!` and `wrap-channel-message-test`'s auto-increment half.
- The driver's `stream-log-counter` and its always-true guard, the section headers, and the three dead arities (`create-udp-socket [port]`, `send-packet`'s `log-fn`, `receive-packet`'s 5 s default): refactors, not deletions, so wave 3 left them.
- The golden (§ 7.1, `hello-golden-test`): not recorded. The deletions touched no builder, and the three wire tests above stayed green unedited.
