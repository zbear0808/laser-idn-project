# ILDAWave add-on: Laser Show streams to ILDAWaveX16 boards over ILW

**Status:** Done (2026-12-06; laser-show-ildawave-addon `4a3727b`)   **Last verified against:** `3a4b5257` (host), ILDAWaveX16V2 `c545ef3`, laser-show-pangolin-addon `8521df4`
**Depends on:** none (output API 1 as it is)   **Supersedes:** none   **Related findings:** ILDAWave `docs/galvo-safety-review.md` F11; ILDAWave `docs/research/protocols.md` §7 items 2, 9 and 10

| Doc | What |
|---|---|
| `00-overview.md` | This doc: current behaviour, design, decisions, state, data examples, tests, risks |
| `01-ilw-contract.md` | **The contract**: ILW v1 as the board's firmware reads it (outside facts, with `file:line`), the rules the add-on sends by (S-1…S-10), byte examples, invariants (W-1…W-6), the pin |
| `02-phases.md` | Phases P0–P5: files, tests and the done check for each |

Paths: `src/…` and `docs/…` are this repo's. `ILW/` is the sibling checkout `../ILDAWaveX16V2`; `FB/` is `../laser-show-pangolin-addon`; `ADDON/` is the add-on's repo, **NEW**: `../laser-show-ildawave-addon`. Everything under `ADDON/` is **NEW**.

## Start here

**The goal.** An add-on jar, like the Pangolin one, whose driver `:ildawave/ilw` sends a projector's frames to an ILDAWaveX16 V2 (or V1) board in the board's own UDP protocol, **ILW** (`ILW/tools/ilw_sender.py`, `ILW/firmware/ESP32S3/main/ilw_protocol.c`). The board also speaks IDN, which the app already drives. ILW carries 16-bit colour and an intensity channel, and it takes a plain point stream at a fixed rate.

**Nothing in this repo's `src/` changes.** API 1 (`src/laser_show/output/api.clj`, `docs/OUTPUT_DRIVERS.md`) already has all the add-on needs. This repo gets a hardware check (H13 in `plans/2026-11-25-manual-checks.md`, phase P5).

**The hard part** (§2): the app sends whole frames at 60 fps. ILW wants an unbroken stream at exactly the configured rate, and it never replies. The driver keeps the board's buffer topped up from an estimate, as the FB4 driver does (`FB/src/pangolin/flashback/pacing.clj:1-68`). It reads the board's web API to clamp the rate to the board's scanner limit and to notice a board that stopped taking points.

**Answered 2026-12-06:** every ★, except that the repo is **public** (IW-1), under GPLv3 like this app and the board's firmware.

**As built (2026-12-06).** All six phases are on [laser-show-ildawave-addon](https://github.com/zbear0808/laser-show-ildawave-addon) `main` (`4a3727b`; CI green against this repo's master): 33 tests, 276 assertions, loopback only. The contract moved there as `docs/ilw-contract.md`, updated to what was built. Three changes from this plan, all found while building:
- **No whole-frame copies (S-5).** Each send tops the board's queue up to the lead from a stream cursor: the current frame continues and repeats, and the newest frame takes over at the current one's end. Copies would have left gaps over the board's 100 ms timeout whenever a frame was long, and a frame is never cut now. `:ready?` went with them: every tick tops up.
- **CONFIG, not OUTPUT_ON, after an own gap (S-7).** The fake board showed OUTPUT_ON can't undo the firmware's 500 ms timeout: it doesn't restart the timer, so the next datagram's check disables ILW again. After an own gap of 400 ms the session's CONFIG goes out again instead.
- The status warns below 20 fps, where the app's sends would come further apart than the board's 100 ms timeout.

Live acceptance: the app in test mode with the built jar in its add-ons folder; Add Manual listed "ILDAWaveX16 ILW (UDP)" with its six fields; streaming the starter circle for 3 s put 90,387 points (30.1 k a second) into the fake board with no underrun, drop or ignored packet, two CONFIGs first and two STOPs last; the card read "ILW · 127.0.0.1:…", Streaming 60.2 fps, with the web-page warning (the fake's web API wasn't on port 80). The firmware drafts (IW-8) are on the ILDAWave fork's local branch `ilw/issue-drafts` (`caacfad`), five of them, unpushed: that branch carries `feature/transformers`, which isn't on GitHub. H13 in `plans/2026-11-25-manual-checks.md` holds the hardware checks.

### Questions for the owner

**IW-0. Must files, add-ons or bridges made before this change still work?** Nothing here changes the host or API 1, so every existing add-on, bridge and saved show is untouched. ★ Yes, by construction. The add-on's own `:driver-config` keys (§5) become a saved format once anyone saves a rig with an ILW projector.

**IW-1. Where the add-on lives.** It needs a repo and a jar.
- ★ **A new repo, `zbear0808/laser-show-ildawave-addon`, cloned next to this one** (answered: public, GPLv3). It copies the Pangolin repo's build, CI and jar-load test (`FB/build.clj`, `FB/.github/workflows/build.yml`, `FB/test/pangolin/flashback/jar_load_test.clj`). One jar per vendor, as OD-8 intended. Costs a repo.
- A second driver in the Pangolin add-on: no new repo, but one jar mixing two vendors, and Pangolin's private research travels with it.
- A built-in `:ilw` driver in this repo: `output-watch` could cover it, but it is a tier-2 change to `src/`, and the plan for drivers keeps vendor protocols out of the app.
Blocks P0.

**IW-2. Point format.** The board takes seven formats (`01` A.5). Formats without intensity leave it at full on dark points.
- ★ **A setting with two choices: 16-bit colour + intensity (12 bytes a point, the default) and 8-bit colour + intensity (8 bytes, for Wi-Fi).** Intensity is the brightest colour, 0 on dark points. That is what the board's own IDN path does when a sender sends no intensity (ILW `docs/issue-drafts/idn/05-…`).
- 16-bit RGB only (10 bytes): intensity stays at full when dark. A projector that blanks on the intensity line would not blank.
- All seven formats: XY-only and the user channels have no source in a `[x y r g b]` frame; seven times the test matrix.
Blocks P1.

**IW-3. What "dark" sends.** The app sends an empty frame to say "dark now" (`docs/OUTPUT_DRIVERS.md` C-2). Points already queued on the board would keep drawing for up to the buffer lead (60 ms).
- ★ **Clear the board's buffer at once (CONTROL CLEAR_BUFFER, twice for UDP loss), then stream blank points at the centre.** Dark within milliseconds (*unverified* on a board). The scanners ramp to the centre in 10 ms. The stream never goes quiet, so the board's 0.5 s timeout never disables it (`01` A.4) and the driver needn't re-enable it (IW-5). Costs blank traffic while idle: 360 kB/s at 30 k pts/s.
- Clear only, then send nothing: no idle traffic, but after 0.5 s the board disables ILW, so the next lit frame needs OUTPUT_ON, which also overrides a Stop pressed on the board (IW-5).
- Blank points only, no clear: no scanner move to the centre, but dark only once the queue drains, up to the lead late.
Blocks P2.

**IW-4. Using the board's web API.** ILW never replies. The board's web page (HTTP) says whether ILW is on, its scanner rate limit, and how many ILW points it took (`01` A.6).
- ★ **At open, read it once (ILW on? its rate limit? SD playback or a test pattern running?), and while streaming, poll it every 2 s, as the board's own page does.** A projector set above the board's limit is lowered to it (otherwise the board plays slower than the app sends, its buffers fill within about 6 s at 30 k against a 25 k limit, and it drops whole packets). The poll tells a board that stopped taking points from one that rebooted (§7.4). A setting turns it off. If the web API doesn't answer, streaming goes on and the status warns.
- At open only: the limit and the checks, but a rebooted board stays dark, silently, until the projector is stopped and started.
- UDP only: simplest, but the user must set the scan rate at or below the board's limit by hand, and nothing notices a stopped or rebooted board.
Blocks P3.

**IW-5. A Stop pressed on the board while Laser Show streams.** The board's web page has a Stop, which disables ILW (`01` A.3). The driver can't tell that from the board's own 0.5 s timeout.
- ★ **The board's Stop holds.** The driver sends OUTPUT_ON only after a gap of its own of 0.4 s or more (an app stall), never because the board stopped taking points. The card shows "The board isn't taking points (stopped from its web page?). Stop and start this projector to resume." With IW-4 ★ a reboot is told apart and reopens by itself.
- Laser Show wins: the driver re-enables whenever the board stops taking points. A board Stop lasts at most 2 s while the show runs.
Blocks P2 and P3.

**IW-6. Finding boards with Scan.** ILW has no discovery. The board answers IDN's discovery as "ILDAWaveX16" with its MAC (`ILW/firmware/ESP32S3/main/idn_protocol.c:805-822`), when IDN is on.
- ★ **Scan sends IDN's discovery request itself, keeps the replies named "ILDAWave…", checks each board's web API for ILW, and lists one ILW output per board, keyed by its MAC.** A board then shows two cards after Scan, IDN and ILW, both off. Use one of them.
- Add Manual only (host name or `ildawavex16v2.local`): nothing to build, but no Scan, and a new DHCP address needs editing by hand.
- mDNS (`_http._tcp`): finds boards with IDN off, but bundles an mDNS library, which clashes with other add-ons' (`docs/OUTPUT_DRIVERS.md` §4.4).
Blocks P4.

**IW-7. Buffer lead.** How much the driver keeps queued on the board. More lead is more latency between the show and the beam, and more margin against clock drift and network hiccups (§9 risk R-1).
- ★ **60 ms by default, a setting from 20 to 250.** The board starts only once 1,024–3,072 points are queued (102 ms at 10 k pts/s, 34 ms at 30 k; `01` A.4), so the driver raises the lead to that at low rates (128 ms at 10 k pts/s, §7.2).
- 40 ms, as the board's IDN path and the FB drivers use: less latency, half the drift margin.
- 100 ms: more margin, latency you can see against music.
Blocks P2.

**IW-8. Firmware follow-ups.** Three firmware changes would make ILW sturdier: CONFIG that doesn't write flash when nothing changed (F11), a status reply with the buffer fill (fixes R-1), and the ILW enabled state in `/api/rp/status` (IW-5).
- ★ **Write them up as issue drafts in your ILDAWave fork (`ILW/docs/issue-drafts/ilw/`), and don't wait for them.** The add-on works with firmware 0.2.0 as it is.
- Change the firmware as part of this plan: fixes R-1 properly, but needs a board to test on, and ties the add-on to a fork's firmware.
- Neither.
Blocks P5 only.

Reply all ★, or name the ids you'd change.

## 1. Current behaviour

**This app.** Drivers other than IDN come from add-on jars, loaded at startup by `laser-show.output.addons/load-all!` (`src/laser_show/output/addons.clj:430`) and checked by `validate-addon-driver` (`src/laser_show/output/driver.clj:112`). A projector's engine calls the driver on its own thread: `:open` (`src/laser_show/backend/streaming_engine.clj:700`), `:ready?` polled every `READY_POLL_US` = 500 µs for up to one frame interval (`:54`, `:438-455`), `:send-frame!` (`:432`), `:close!` on `output-close-<id>` (`:670`), `:status` every 250 ms (`:852`). A frame goes out on every show-clock tick, and again at least every `MAX_GAP_MS` = 200 ms (`:106`). A change of `:driver-config` or `:scan-rate` restarts the engine (`src/laser_show/backend/output_runtime.clj:48-55`). The point encoder writes little-endian s16/u16/u8 records with intensity (`src/laser_show/output/api.clj:45-80`, `docs/OUTPUT_DRIVERS.md` §2).

**The board.** ILW v1 is in `01` Part A. In short: UDP 45457; one CONFIG sets the format and a fixed rate; then POINTS packets of up to 255 points; the board buffers 16,384 points, starts once 1,024–3,072 points are queued, blanks after 100 ms without points and disables ILW after 500 ms; no replies at all. The reference sender (`ILW/tools/ilw_sender.py:242-293`) paces packets by wall clock and repeats a point list.

**The nearest driver.** FB4 faces the same shape, a DAC that plays a host-filled buffer at a set rate. Its driver sends whole copies of each frame until a local estimate of the device's fill reaches a lead, and `:ready?` says when the estimate has drained to the lead (`FB/src/pangolin/flashback/pacing.clj:14-68`, `FB/README.md` "Flow control").

## 2. Root cause

The app thinks in frames that repeat, the board in a stream of points at one fixed rate. If the driver sends each frame once per tick, the board gets 60 × n points a second, rarely its rate, and it underruns (flicker) or overflows (whole packets dropped: cut lines, and lit jumps the galvos must follow). The driver has to turn frames into an unbroken stream at exactly the board's rate, and with no feedback it can only estimate the board's fill. It must also not trip the board's own rules: CONFIG empties the buffer and can write flash, and the 100 ms and 500 ms timeouts stop and disable it.

## 3. Reuse / extend

| Existing thing (file:line) | How it's reused |
|---|---|
| `laser-show.output.api/compile-layout`, `encode-points!`, `scan-duration-us`, `log` (`src/laser_show/output/api.clj:45`, `:58`, `:82`, `:94`) | The point records (S-3), the frame duration, logging. The add-on uses no other host namespace (`docs/OUTPUT_DRIVERS.md` §4.4) |
| `FB/src/pangolin/flashback/pacing.clj:14-68` (`make`, `fill`, `ready?`, `copies`, `sent!`, `forget!`) | **Copied** into `ADDON/src/ildawave/ilw/pacing.clj` under its own root, credited. Add-ons can't share a namespace: Clojure's are global, and two jars with one would clash (§4.4). Adds the start floor (W-5) |
| `src/laser_show/output/lsps.clj:135-235` (open, send, the close that survives a stuck send) | The UDP socket handling and `close!` (S-8) |
| `FB/build.clj`, `FB/deps.edn`, `FB/.github/workflows/build.yml`, `FB/test/pangolin/flashback/jar_load_test.clj` | The repo scaffold, the source-only jar check, CI, and the test that loads the built jar through `load-all!` in a fresh JVM |
| `FB/src/pangolin/flashback/fb4/discovery.clj` (broadcast to every `:broadcast-addresses` entry) | The shape of `:discover` over UDP broadcasts |
| `ILW/tools/ilw_sender.py:148-245` | The outside oracle for bytes (`01` Part C) |
| `src/laser_show/idn/hello.clj:12`, `:22`, `:138` (port 7255, `CMD_SCAN_REQUEST` 0x10, the header) | Read for the scan request's bytes; the add-on writes its own 4-byte header, since it may not require `laser-show.idn.*` |

## 4. Changes per namespace

This repo: **no `src/` change.** P5 adds H13 to `plans/2026-11-25-manual-checks.md`.

The add-on, `ADDON/` (all **NEW**; why each exists):

- `ildawave.ilw.wire`: ILW v1's bytes, pure. `config-packet [format-id pps100 flags]`, `control-packet [command]`, `layout [format]` (the compiled S-3 layout), `pps100 [rate rate-limit]` (S-2), `send-points! [send-fn buf layout frame n copies points-per-packet]` (encodes one datagram into the session's one buffer, hands it to `send-fn`, repeats; returns the datagram count). Exists because the codec is the pinned part and must be testable without sockets.
- `ildawave.ilw.pacing`: the copied pacer plus `start-floor [rate]` = `(prefill(rate) + 1) × 256` (W-5).
- `ildawave.ilw.json`: a small JSON reader (objects, arrays, strings, numbers, booleans, null) for the board's replies. Exists because an add-on may not rely on the app's JSON library, and bundling one risks a clash (§4.4).
- `ildawave.ilw.board-api`: the web API (IW-4). `get-json [host path timeout-ms]`, `preflight [host]` → §7.3's map, `start-monitor! [session]`, `stop-monitor! [session]`. HTTP through `java.net.HttpURLConnection` on the caller's or the monitor's own thread, so no hidden client threads outlive `:close!`.
- `ildawave.ilw.discovery`: `:discover` (IW-6). `scan-request [sequence]`, `parse-scan-reply [bytes]`, `discover [opts]`.
- `ildawave.ilw.driver`: the driver map (§7.1), `open [config ctx]`, `send-frame! [session frame]`, `ready? [session]`, `close! [session]`, `status [session]`, `describe [config]`.
- `ADDON/resources/laser-show-addon.edn`: `{:id :ildawave/addon :name "ILDAWaveX16 (ILW)" :version "0.1.0" :api 1 :drivers [ildawave.ilw.driver/driver]}`. No `:platforms`: pure JVM.
- Tests and fixtures: §8.

## 5. State placement

The add-on has no app state and sends no events (C-6).

| Key / path | Lives in | Written by | Undo/dirty? |
|---|---|---|---|
| A projector's `:driver-config` `{:host :port :format :lead-ms :points-per-packet :web-api?}` | the rig file, through the host | the host: Add Manual, the settings fields and Scan (`src/laser_show/events/handlers/projector.clj:510`, `:167`) | yes, the host's |
| `(:socket session)`, `:address`, `:port`, the datagram buffers | the session (runtime) | `open`; closed by `close!` | no |
| `(:pacer session)` (its atom `{:fill :at-ns :last-n}`) | the session | the streaming thread: `send-frame!`, `ready?` | no |
| `(:state session)` atom `{:lit? :last-send-ns :points-sent :datagrams :clears :reopen-reason}` | the session | the streaming thread; `:reopen-reason` also by the monitor | no |
| `(:board session)` atom: §7.3's preflight map, then `{:accepted :accepted-at-ns :taking? :rebooted?}` | the session | `open`, then the monitor thread `ildawave-ilw-monitor-<host>` | no |

`:status` only reads these atoms (C-9).

## 6. Events and effects

None in the host. The host's calls into the driver, and what each does:

| Call | From (host, file:line) | Thread | Does I/O? |
|---|---|---|---|
| `:open` | `src/laser_show/backend/streaming_engine.clj:700` | streaming | DNS, two HTTP GETs (IW-4), two CONFIGs, starts the monitor |
| `:ready?` | `:438-455` | streaming | no: the pacer |
| `:send-frame!` | `:432` | streaming | UDP datagrams |
| `:close!` | `:670` | `output-close-<id>` | two STOPs, stops the monitor, closes the socket |
| `:status` | `:852` | `output-status` | no |
| `:discover` | `src/laser_show/output/discovery.clj:177` | a discovery future | UDP broadcast, an HTTP GET per board |

## 7. Data examples and invariants

### 7.1 The driver map's data

```clojure
{:id :ildawave/ilw
 :name "ILDAWaveX16 ILW (UDP)"
 :short-name "ILW"
 :api 1
 :transport :network
 :fields [{:key :host :label "Board address" :type :host :required? true :summary? true
           :hint "192.168.1.50 or ildawavex16v2.local"}
          {:key :port :label "ILW port" :type :int :min 1 :max 65535 :default 45457 :summary? true}
          {:key :format :label "Point format" :type :choice :default :xyrgbi16
           :options [[:xyrgbi16 "16-bit colour + intensity"] [:xyrgbi8 "8-bit colour + intensity"]]}
          {:key :lead-ms :label "Buffer lead (ms)" :type :int :min 20 :max 250 :default 60}
          {:key :points-per-packet :label "Points per packet" :type :int :min 16 :max 120 :default 80}
          {:key :web-api? :label "Read the board's settings" :type :boolean :default true}]
 :capabilities {:scan-rate {:min 1000 :max 100000 :default 30000}
                :max-points-per-frame 12288}}
```

The card reads "ILW · 192.168.1.50:45457". A `.local` name resolves natively on macOS and Windows 10+, and on Linux with nss-mdns.

### 7.2 Pacing (lead 60 ms, 80 points a packet, capacity 16,384)

`lead = max(round(rate × lead-ms / 1000), start-floor(rate))`, `start-floor = (prefill + 1) × 256`.

| Rate | prefill (`01` A.4) | start floor | Lead |
|---|---|---|---|
| 10,000 | 4 | 1,280 | **1,280** (128 ms) |
| 30,000 | 4 | 1,280 | 1,800 |
| 100,000 | 12 | 3,328 | 6,000 |

At 30,000 pts/s (lead 1,800):

| Send | Estimated fill before | Frame | Copies | Points out | Datagrams | Fill after |
|---|---|---|---|---|---|---|
| first lit | 0 | 500 | 4 | 2,000 | 25 | 2,000 |
| next tick, 16.7 ms on | 1,500 | 500 | 1 | 500 | 7 | 2,000 |
| big frame | 0 | 3,000 | 1 | 3,000 | 38 | 3,000; `:ready?` false for the next 40 ms |
| huge frame | 0 | 20,000 → cut to 12,288 | 1 | 12,288 | 154 | 12,288 |
| `[]` after lit | 1,900 | 0 | — | CLEAR ×2, the pacer forgets, 2,048 blank (8 × 256) | 2 + 26 | 2,048 |
| `[]` again | 1,700 | 0 | 1 × 256 | 256 blank | 4 | 1,956 |

`:duration-us` is `scan-duration-us` of the points sent at the effective rate (`docs/OUTPUT_DRIVERS.md` §1.5); `nil` for `[]`.

**Invariants:** P-1 the fill estimate never exceeds the capacity after a send of a frame that fits; P-2 copies ≥ 1 for a lit frame; P-3 the lead ≥ the start floor (W-5); P-4 `[]` sends no lit point (W-3).

### 7.3 Open, with the web API (IW-4 ★)

`preflight` reads `/api/protocols/config` and `/api/rp/status` (`01` A.6):

```clojure
;; the board answers
{:ilw-active? true :ilw-port 45457 :rate-limit 25000 :product "ILDAWaveX16 V2"
 :esp-fw "0.2.0" :rp-fw "0.2.0" :busy nil :accepted 1234567}
```

| Board says | `:open` |
|---|---|
| ILW on, limit 30,000, projector 30,000 | CONFIG at 300; status `:ok` |
| ILW on, limit 25,000, projector 30,000 | CONFIG at 250; status `:warning` "Scan rate lowered to 25000, the board's limit" |
| `active.ilw_enabled` false | throws "ILW is off on this board: turn on ILW-UDP in its web page (Protocols) and restart it" |
| `ilw_udp_port` 45457, projector's port 45458 | throws "The board listens for ILW on port 45457" |
| `ilda_running` true | throws `{:busy? true :holder "the board's SD player"}` |
| `test_stream_running` true | throws `{:busy? true :holder "the board's test pattern"}` |
| no answer within 300 ms ×2 | CONFIG at the projector's rate; status `:warning` "The board's web page didn't answer: its rate limit wasn't checked" |
| `:web-api? false` | CONFIG at the projector's rate; status `:ok`; no monitor |
| no `rate_limit` key (older firmware) | CONFIG at the projector's rate; `:warning` "This firmware doesn't report its rate limit" |

Each step checks `((:cancelled? ctx))` first.

### 7.4 The monitor (every 2 s, while streaming)

It compares `stream_ilw_samples` with the points the driver sent since the last poll.

| Poll sees | Then |
|---|---|
| accepted went up | `:taking? true`; status as before |
| accepted didn't move, the driver sent > 0, twice running | `:taking? false`; status `:error` "The board isn't taking points (stopped from its web page?). Stop and start this projector to resume" (IW-5 ★) |
| accepted went down (the counters restarted) | `:reopen-reason "The board restarted"`; the next `:send-frame!` throws `{:reopen? true}` and the host reopens, sending CONFIG again |
| no answer | keeps the last values; `:info :web-api "no answer"` after 3 misses |

### 7.5 Discovery (IW-6 ★)

To each `:broadcast-addresses` entry, UDP 7255: `10 00 00 01`. A reply from 192.168.1.50: `11 00 00 01`, then 40 bytes; unit id `07 01 24 6F 28 AA BB CC …`, host name "ILDAWaveX16". Its `/api/protocols/config` says ILW is on, port 45457:

```clojure
[{:device-key "24:6F:28:AA:BB:CC"
  :name "ILDAWaveX16 AABBCC"
  :outputs [{:output-id 0 :name "ILW" :driver-config {:host "192.168.1.50" :port 45457}}]}]
```

A reply named anything else is left out; so is a board whose web API says ILW is off (logged at info); a board whose web API doesn't answer is listed (its ILW may still work).

### 7.6 Status `:info`

`{:scan-rate 30000 :lead-ms 60 :board "ILDAWaveX16 V2" :firmware "0.2.0/0.2.0" :sent-pts 1830000 :accepted-pts 1829920}` reads on the card as its plain entries (`docs/OUTPUT_DRIVERS.md` §1.9).

## 8. Tests

All in `ADDON/test/ildawave/…`, on loopback, no hardware. Fixtures (**NEW**):

- `ildawave.ilw.fake-board`: a UDP receiver on 127.0.0.1 that follows `01` Part A: the lengths and checks, configured and enabled flags, the 16,384-point ring drained on a virtual clock at the configured rate, the start threshold, the 100 ms and 500 ms timeouts, CONTROL's effects, and a log of decoded 8-channel samples (A.5) and of every datagram. With a fake HTTP server (`com.sun.net.httpserver.HttpServer`, in the JDK) serving §7.3's JSON, editable per test.
- `test/ildawave/ilw/sender_vectors.edn`: `01` Part C.
- `ildawave.ilw.fake-idn-responder`: answers a scan request on a loopback port with a canned reply.

| Test var | Checks |
|---|---|
| `ildawave.ilw.wire-test/config-packet-matches-sender-test` | CONFIG bytes = the vectors, both formats; B.1 |
| `ildawave.ilw.wire-test/control-packets-match-sender-test` | the five commands |
| `ildawave.ilw.wire-test/points-packet-matches-sender-test` | POINTS bytes = the vectors; B.1's 27- and 19-byte examples |
| `ildawave.ilw.wire-test/datagrams-split-at-points-per-packet-test` | 2,000 points at 80 → 25 datagrams; across copies; W-1 |
| `ildawave.ilw.wire-test/rate-rounds-to-hundreds-and-board-limit-test` | S-2: 30303 → 303; limit 25000 → 250 |
| `ildawave.ilw.pacing-test/lead-never-below-start-floor-test` | §7.2's first table; W-5 |
| `ildawave.ilw.pacing-test/copies-fill-to-the-lead-test` | §7.2's second table; P-1, P-2 |
| `ildawave.ilw.fake-board-test/fake-follows-the-firmware-test` | the fake against Part A: bad lengths dropped, unconfigured dropped, timeouts, CLEAR keeps enabled, STOP disables |
| `ildawave.ilw.driver-test/open-sends-two-configs-then-points-test` | W-2, S-1 |
| `ildawave.ilw.driver-test/frames-reach-the-board-in-order-test` | the fake's decoded samples = the frame's copies; W-4 |
| `ildawave.ilw.driver-test/output-starts-at-every-rate-test` | 10k, 30k, 100k: the fake starts output; W-5 |
| `ildawave.ilw.driver-test/empty-frame-clears-then-streams-blank-test` | S-6, P-4, W-3 |
| `ildawave.ilw.driver-test/no-output-on-unless-own-gap-test` | S-7: a 450 ms gap sends OUTPUT_ON; a board-side disable doesn't |
| `ildawave.ilw.driver-test/huge-frame-is-cut-test` | S-5 |
| `ildawave.ilw.driver-test/close-sends-two-stops-test` | S-8, W-6 |
| `ildawave.ilw.driver-test/close-ends-a-stuck-send-test` | C-4, within 500 ms |
| `ildawave.ilw.driver-test/status-reads-atoms-only-test` | C-9: `status` returns while the fake's HTTP hangs |
| `ildawave.ilw.json-test/reads-the-boards-json-test` | §7.3's replies, built from `web_server.c`'s format strings |
| `ildawave.ilw.board-api-test/preflight-table-test` | §7.3's table, each row |
| `ildawave.ilw.board-api-test/monitor-table-test` | §7.4's table, each row |
| `ildawave.ilw.board-api-test/monitor-stops-with-close-test` | the thread ends within 500 ms (§1.10) |
| `ildawave.ilw.discovery-test/ildawave-reply-becomes-a-device-test` | §7.5 |
| `ildawave.ilw.discovery-test/other-idn-units-are-left-out-test` | a reply named "Mock IDN" |
| `ildawave.ilw.discovery-test/ilw-off-is-left-out-test` | §7.5 |
| `ildawave.jar-load-test/jar-loads-through-the-host-loader-test` | the built jar loads through `load-all!` in a fresh JVM; `validate-addon-driver` finds no problem; the descriptor's data |

Live acceptance (P5, no hardware): the app in test mode with the add-on on its classpath (`docs/OUTPUT_DRIVERS.md` §4.7), Add Manual → ILW at 127.0.0.1 and the fake board's port, Stream; the fake board's log shows lit samples, Stop shows two STOPs. A plorer screenshot of the card.

## 9. Out of scope, alternatives, risks

**Out of scope:** the user channels (u1, u2) and XY-only formats; SD-card upload and the board's other web API calls (mirror, colour shift, limit); several ILW projectors on one board (it has one output); stopping an IDN card and an ILW card from streaming to the same board at once (they would fight; P5's README says to use one).

**Alternatives considered:**
- *Ether Dream instead of ILW.* The board's Ether Dream server reports buffer fullness on every ack, so a sender paces exactly, with no drift (`ILW/firmware/ESP32S3/main/etherdream_protocol.c:362-395`), and it would drive real Ether Dreams too. Not asked for; worth its own plan if R-1 shows on hardware.
- *Pace by wall clock, as `ilw_sender.py` does,* instead of the pacer: needs a thread of the driver's own sending lit points, which C-11 forbids.
- *Resend CONFIG periodically* for a rebooted board: each one empties the board's buffer (a visible gap) and can write flash (F11).
- *Compile the firmware's `decode_point` into a host test* instead of the fake board: needs ESP-IDF headers stubbed; the Python vectors plus the fake cover the bytes.

**Replace or refactor (rule 12):** neither; everything is new, in another repo.

**Risks:**
- **R-1 Clock drift (*unverified*).** The pacer drains its estimate by the host's clock, the board by its own crystal. Taking 50 ppm between the two (*unverified*; crystals are typically ±10–30 ppm each), at 30,000 pts/s the estimate is off by 1.5 points a second. A faster board empties a 1,800-point lead in about 20 minutes of unbroken lit output, then underruns in bursts; a slower one gains about 180 ms of latency an hour and, once the board's two buffers hold about 31,000 points, drops packets: after about 5 hours. Every dark moment resets it (S-6's CLEAR). H13 measures it; IW-8's status reply is the real fix.
- **R-2 Flash writes (F11).** Each open after IDN or Ether Dream used the board writes its output processor's flash once. Opens come with Stream, a rate change, or a settings edit, not per frame.
- **R-3 UDP loss on Wi-Fi.** A lost packet is a gap in the stream nobody sees: a cut line, and a jump the galvos follow. 8-bit colour, 64-point packets and Ethernet are the README's advice.
- **R-4 Two cards for one board** (IW-6 ★): both off after Scan; README.

## 10. Lanes and merge order

Sequential through P2: the codec, the pacer and the driver share the session's shape. After P2, two lanes in `ADDON/`, each its own branch off `p2`:

| Lane | Branch | Owns (files, interfaces) | Focused tests | Merges after |
|---|---|---|---|---|
| web API | `ildawave-addon/p3` | `ildawave.ilw.json`, `ildawave.ilw.board-api`, the fake HTTP server; in `driver.clj` only the `open` preflight call and `status`'s board entries | `json-test`, `board-api-test`, `driver-test` | P2 |
| discovery | `ildawave-addon/p4` | `ildawave.ilw.discovery`, `fake-idn-responder`; in `driver.clj` only `:discover` | `discovery-test`, `jar-load-test` | P2; uses `json`'s reader, so rebases on P3 if P3 lands first |

P5 runs on the merged tree by the integrator.
