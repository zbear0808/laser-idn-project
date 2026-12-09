# Phase P3: DMX512, Art-Net 4 & sACN (ANSI E1.31)

**Status:** Proposed (2026-12-09)   **Last verified against:** e8e8c886
**Depends on:** 2026-12-04-tech-debt/03-input-mapper, 2026-12-04-tech-debt/08-device-sessions, 2026-12-09-protocols/02-phase-p2-smpte-timecode   **Supersedes:** none   **Related findings:** 10-dead-output (`SERVICE_TYPE_DMX512`)

## Start here
Builds the shared 512-channel universe layer for **DMX512**, **Art-Net 4**, and **sACN (ANSI E1.31)** in both directions:
- **P3a (Direction A — Console → App):** Lighting consoles (grandMA3, Hog, ChamSys, Avolites) control laser cues, intensity, X/Y position, size, rotation, speed, colour, and shutter/blackout in this app via a structured DMX Personality **or** generic learnable DMX channels in `trigger-map` / `macro-map`.
- **P3b (Direction B — App → DMX Fixtures):** This app outputs DMX universes over Art-Net 4, sACN, or USB-DMX bridge add-ons to control DMX-capable laser projectors, shutters, beam-table mirrors, or auxiliary stage fixtures.

Ready after `Q-PR-1`, `Q-PR-3`, and `Q-PR-7`.

## 1. Current behaviour (`file:line`)
- `src/laser_show/idn/hello.clj:262,373-407` defines `SERVICE_TYPE_DMX512 0x05` only to filter it out of IDN laser discovery.
- `src/laser_show/output/driver.clj:28-110` & `backend/streaming_engine.clj:322-422` handle per-projector `[x y r g b]` point streams only (`docs/OUTPUT_DRIVERS.md:140-150`).
- `src/laser_show/input/router.clj:18-79`, `input/store.clj:6-36`, and `triggers/bindings.clj:10-58` support `:midi`, `:osc`, `:keyboard`, and `:gamepad` sources; there is no `:dmx` source, Art-Net socket (`UDP 6454`), or sACN socket (`UDP 5568`).

## 2. Root cause
DMX/Art-Net/sACN operate on flat 512-byte universes (`universe 0..63999` / `net:subnet:universe`) with HTP/LTP merging and fixture addressing, which is orthogonal to per-projector `[x y r g b]` point streaming.

## 3. Reuse / extend
| Existing thing (`file:line`) | How it's reused |
|---|---|
| `input/events.clj:7-70`, `input/router.clj:66-79`, `input/store.clj:6-36` | Incoming DMX channels feed `control-change :dmx` / `trigger :dmx` on threshold edges into `router/dispatch!` & `store/set-continuous-value!`. |
| `triggers/bindings.clj:10-29`, `events/handlers/input_mapper.clj:30-87` | Extend `lookup-key` for `{:source :dmx :universe u :channel ch}` and `store-keys` for `[:dmx universe channel]`. |
| `services/show_clock.clj:240-265`, `vibes/faders.clj` | Sample DMX personality slot values lock-free from `dmx/!universes` at 60 Hz (zero event-queue flood). |
| `events/safety_guard.clj`, `events/show_lock.clj`, `backend/multi_engine.clj:119-130` | Enforce `BLACKOUT`, safety zones, and show-lock over all incoming DMX controls (`Q-PR-7 ★`). |
| `output/addons.clj`, `common/worker.clj`, `common/timing.clj` | Optional USB-DMX (Enttec Pro / FTDI) bridge add-ons; `common.worker` + `park-until` for 44 Hz DMX refresh loop. |
| `input/timecode_hub.clj` (**P2**) | Art-Net `OpTimeCode` (`0x9700`) packets received on UDP `6454` feed straight into `timecode-hub/on-artnet-tc!`. |

## 4. Changes per namespace
- `laser-show.dmx.universe` (**NEW**): Pure 512-byte universe buffer, 8-bit/16-bit channel read/write (`ch` 1-based externally, 0-based internally), HTP/LTP priority merge (for sACN priority `0..200` + Art-Net merge), and edge hysteresis (`threshold-on 128`, `threshold-off 64`) for DMX-to-trigger events.
- `laser-show.dmx.artnet` (**NEW**): Pure Art-Net 4 packet codec + UDP `6454` transport:
  - `OpPoll` (`0x2000`) / `OpPollReply` (`0x2100`, announces node name, Net/Sub-Net/Universe ports, MAC/IP)
  - `OpDmx` (`0x5000`, sequence `1..255`, physical, Net/Sub-Uni, 2..512 even length)
  - `OpSync` (`0x5200`), `OpTimeCode` (`0x9700` → P2 timecode hub), `OpTrigger` (`0x9900` → `input/events/trigger :dmx`), `OpNzs` (`0x5100`, ignored/dropped cleanly).
- `laser-show.dmx.sacn` (**NEW**): Pure ANSI E1.31 (sACN) packet codec + UDP `5568` transport:
  - Root Layer (`ACN-PID`, `VECTOR_ROOT_E131_DATA 0x00000004`), Framing Layer (`CID` UUID, `Source Name`, `Priority 0..200`, `Seq`, `Universe 1..63999`, preview/terminated flags), DMP Layer (`0x02`, property values up to 513 bytes incl. start code `0x00`).
  - Multicast group `239.255.(u >> 8).(u & 0xFF)` join/leave + unicast destination list.
- `laser-show.dmx.personality` (**NEW**): Pure **Laser Console Personality** mapper (e.g., 24-ch Extended / 12-ch Basic mode per target zone or projector):
  - Channels: `Shutter/Enable`, `Master Dimmer`, `Cue Bank / Page`, `Cue Slot`, `X Pos` (16-bit), `Y Pos` (16-bit), `Size X/Y`, `Z Rotation` (16-bit), `Colour R/G/B` or `Hue`, `Speed`, `Scan Rate Scale`, `Zone Map Select`.
  - Pure fn `apply-personality [dmx-bytes personality-cfg state]` returns per-target transform/dimmer multipliers read at 60 Hz on `show_clock/tick!` (`<= 1.0` attenuation; `BLACKOUT` forces effective dimmer `0.0`).
- `laser-show.dmx.fixture_output` (**NEW**): Pure composer for Direction B: renders patched fixtures (`[:dmx :patch]`) from active show cues/dimmer/color/effects or direct DMX sliders into outgoing 512-byte universes (`BLACKOUT` or streaming stopped zeros dimmer/shutter slots marked `:safety-blank? true`).
- `laser-show.dmx.service` (**NEW**): Owns Art-Net socket, sACN socket, USB-DMX bridge, `dmx/!universes` atom, and 44 Hz transmit worker (`common.worker` + `common.timing/park-until`). Calls `router/dispatch!` & `store/set-continuous-value!` on incoming channel changes without touching the cljfx event thread continuously.
- `laser-show.triggers.bindings` (existing, `src/laser_show/triggers/bindings.clj:10-23`): Handle `:dmx` keys `{:source :dmx :universe u :channel ch}`.
- `laser-show.events.handlers.input_mapper` (existing, `src/laser_show/events/handlers/input_mapper.clj:30-49`): Map `:dmx` continuous events to `[:dmx universe channel]` in `input/store`.
- `laser-show.events.handlers.dmx` (**NEW**) & `laser-show.events.core` (existing, `src/laser_show/events/core.clj:950`): Handle `:dmx/*` events and register `:dmx/sync-runtime` effect.
- `laser-show.views.components.dmx_settings` (**NEW**): Settings section + DMX Universe Monitor / Personality Patch table.

## 5. State placement
| Key / path | Lives in | Written by | Undo/dirty? |
|---|---|---|---|
| `[:config :dmx :artnet]` `{:enabled? false :bind-ip nil :net 0 :subnet 0 :broadcast? true :targets [...]}` | Document prefs (`persistent.clj:75`) | `events/handlers/dmx.clj` | Saved, not undoable |
| `[:config :dmx :sacn]` `{:enabled? false :cid nil :multicast? true :unicast-targets [...] :priority 100}` | Document prefs (`persistent.clj:75`) | `events/handlers/dmx.clj` | Saved, not undoable |
| `[:config :dmx :in-personalities]` `[{:id :mode :expanded :universe :start-ch :target}]` | Document (`content.edn`) | `events/handlers/dmx.clj` | Saved, undoable |
| `[:dmx :patch]` `{fixture-id {:name :profile-id :mode :universe :address :zone-target}}` | Rig (`rig_file.clj:28`) & show zip | `events/handlers/dmx.clj` | Saved, undoable |
| `[:backend :dmx]` `{:artnet-running? false :sacn-running? false :active-universes #{} :rx-fps {} :tx-fps {} :error nil}` | Session (`domains.clj:521`) | `events/handlers/dmx.clj` | Never saved |
| `dmx/!universes` | Runtime atom in `dmx/service.clj` | UDP RX/TX threads | Never saved |

## 6. Events and effects
| Event / effect key | Exists? | Dispatched from (`file:line`) | Pure? |
|---|---|---|---|
| `:dmx/start`, `:dmx/stop`, `:dmx/update-config` | **NEW** | `views/components/dmx_settings.clj` + `:input/sync` | Pure handler → `:dmx/sync-runtime` effect |
| `:dmx/add-in-personality`, `:dmx/remove-in-personality` | **NEW** | `views/components/dmx_settings.clj` | Pure handler (undoable) |
| `:dmx/patch-fixture`, `:dmx/unpatch-fixture` | **NEW** | `views/dialogs/dmx_patch_dialog.clj` (**P4**) | Pure handler (undoable, triggers rig autosave) |
| `:dmx/sync-runtime` | **NEW** | `events/core.clj:955` | Side effect (`dmx/service/sync!`) |

## 7. Data examples and invariants
- **Art-Net `OpDmx` packet (`530` bytes for 512 ch):**
  - `0..7`: `"Art-Net\0"`, `8..9` LE: `0x5000`, `10..11` BE: `14` (protocol v14), `12`: seq `1..255`, `13`: physical `0`, `14..15` LE: `(net << 8) | (subnet << 4) | universe`, `16..17` BE: `512`, `18..529`: channel bytes.
- **sACN E1.31 Data packet:**
  - `4..15`: `"ASC-E1.17\0\0\0"`, `113..114` BE: `universe` (`1..63999`), `108`: `priority` (`0..200`), `125`: start code `0x00`, `126..637`: slot values.
- **Trigger hysteresis invariant:**
  - Channel `ch` rising from `0 -> 130` emits `:trigger :pressed`; jittering `130 -> 90 -> 200` emits nothing; falling `90 -> 40` emits `:trigger-release :released`.
- **Safety invariant (`Q-PR-7 ★`):**
  - If `BLACKOUT` is active, incoming DMX personality dimmer/shutter cannot unblank output, and outgoing `:safety-blank? true` fixture channels output `0`.

## 8. Tests
- `laser-show.dmx.artnet-test/opdmx-oppoll-optimecode-roundtrip-test` (fixture: byte arrays verified against Art-Net 4 spec offsets)
- `laser-show.dmx.sacn-test/e131-packet-encode-decode-priority-test` (fixture: byte arrays + two sources at priority 100 vs 150)
- `laser-show.dmx.universe-test/trigger-hysteresis-and-16bit-test` (fixture: `[0 127 128 90 64 63]` sequence)
- `laser-show.dmx.personality-test/blackout-and-transform-bounds-test` (fixture: DMX personality 255 dimmer under `BLACKOUT` stays 0.0)
- `laser-show.dmx.service-test/loopback-artnet-and-sacn-roundtrip-test` (fixture: localhost UDP socket loopback)

## 9. Out of scope / alternatives considered
- **Serial/USB DMX in core vs add-on:** Keep FTDI/Enttec USB drivers out of core deps; expose a thin `laser-show.dmx.bridge` driver protocol or add-on hook if USB-DMX is needed without an Art-Net/sACN node.
- **Full RDM management:** Deferred; `OpPollReply` only for Art-Net node visibility.
