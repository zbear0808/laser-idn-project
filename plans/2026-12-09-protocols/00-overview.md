# Laser & Lighting Protocols Plan (Art-Net, DMX, sACN, SMPTE, MIDI, CITP, OSC, ILDA, NDI, GDTF)

**Status:** Proposed (2026-12-09)   **Last verified against:** e8e8c886
**Depends on:** 2026-12-04-tech-debt/03-input-mapper, 2026-12-04-tech-debt/08-device-sessions, 2026-12-03-controls-map   **Supersedes:** none   **Related findings:** 13-features-registries #4 (F-5), 03-timeline-and-sync UX, 06-input-mapping UX IN-7

## Start here
Nothing from this plan is built yet. Read §1 first to see which parts of **MIDI**, **OSC**, **ILDA**, and **SMPTE** are already shipped on `origin/master` (`e8e8c886`) and which parts are missing, alongside the greenfield protocols (**Art-Net**, **DMX**, **sACN**, **CITP**, **NDI**, **GDTF** — referred to as "GTDF" in the prompt).

Execution splits into five phases that share transport, timecode, rasterization, and universe abstractions without breaking the existing API-1 laser output pipeline:
- **P1** ([01-phase-p1-midi-osc-ilda.md](01-phase-p1-midi-osc-ilda.md)): Complete **MIDI** (output feedback, MIDI Clock, MMC), **OSC** (output feedback, address wildcards), and **ILDA** (`.ild` format 4/5 export; hardware DACs stay on the API-1 add-on contract).
- **P2** ([02-phase-p2-smpte-timecode.md](02-phase-p2-smpte-timecode.md)): Unified **SMPTE** timecode hub adding **LTC** (audio-line bi-phase mark) and Art-Net `OpTimeCode` alongside existing MTC (`input/mtc.clj`).
- **P3** ([03-phase-p3-dmx-artnet-sacn.md](03-phase-p3-dmx-artnet-sacn.md)): **DMX512**, **Art-Net 4**, and **sACN (ANSI E1.31)** — shared universe engine supporting both **console-to-app** laser control (DMX personality + learnable DMX triggers/faders) and **app-to-fixture** DMX output.
- **P4** ([04-phase-p4-gdtf.md](04-phase-p4-gdtf.md)): **GDTF (DIN SPEC 15800)** `.gdtf` fixture profile import (for DMX laser heads/shutters/fixtures) and `.gdtf` profile export (for patching this app on grandMA3 / ChamSys / Capture).
- **P5** ([05-phase-p5-raster-ndi-citp.md](05-phase-p5-raster-ndi-citp.md)): Shared off-clock frame rasterizer feeding **CITP** (PINF + MSEX thumbnails & visualizer stream) and **NDI** (native `libndi` via JDK 25 FFM for video out + video-to-laser sampling).

Next is owner review of the Tier-2 compatibility question and `Q-PR-1`…`Q-PR-7` below before starting `protocols/p1` off `origin/master`.

## Tier-2 Compatibility Question & Decisions for the Owner

> **Tier-2 opening question (`planning-guide.md`):** *"Must files, add-ons or bridges made before this change still work?"*
> Prior owner answers (2026-11-25, 2026-12-03, 2026-12-04) established **No** for saved shows and settings. Add-on output jars and LSPS bridges live in external repos (`laser-show-ildawave-addon`, etc.), so `Q-PR-1` asks specifically about them.

- **Q-PR-1 — Keep existing API-1 add-on jars and LSPS v1 bridges working?**
  Context: Adding Art-Net/DMX/sACN/NDI/CITP does not require changing the per-projector `[x y r g b]` point-driver contract (`src/laser_show/output/api.clj:26`, `docs/OUTPUT_DRIVERS.md`), unless we fold DMX/video into `output.api`.
  - Option A ★ **(Recommended)** Keep `output.api` (`api-version` 1) and LSPS v1 intact as the laser-point output contract, and run DMX/Art-Net/sACN, CITP, and NDI as dedicated protocol services alongside `output_runtime` and `input/devices`. *Cost:* one more settings/status surface for non-point outputs, zero breakage to existing add-on jars or hardware bridges.
  - Option B — Bump `output.api` to `api-version` 2 to add DMX/raster frame kinds inside `streaming_engine`. *Cost:* breaks existing add-on jars until rebuilt and tangles vector safety guarantees (`multi_engine.clj:119-187`) with non-laser protocols.
  - *Blocks:* P1 (ILDA DAC add-on contract), P3, P5.

- **Q-PR-2 — Confirm "GTDF" means GDTF (DIN SPEC 15800) and choose direction:**
  Context: GDTF (`.gdtf` zip + `description.xml`) is the lighting standard for DMX fixture descriptions; "GTDF" is assumed to be a typo for GDTF.
  - Option A ★ **(Recommended)** Confirm GDTF, and build both **import** (load `.gdtf` files to patch DMX laser heads/shutters/fixtures in P4) and **export** (export a `.gdtf` describing this app's P3 incoming DMX personality so grandMA3/ChamSys/Capture patch the app in one step). *Cost:* two XML mappers sharing one GDTF model.
  - Option B — GDTF import only (manual fixture patching on the lighting desk for controlling this app). *Cost:* saves ~2 days; lighting techs still build profiles by hand on MA3/Hog.
  - Option C — Defer GDTF out of this roadmap. *Cost:* P3 outgoing DMX uses raw channel offsets only.
  - *Blocks:* P4.

- **Q-PR-3 — Art-Net / DMX / sACN direction priority in P3:**
  Context: "Controlling lasers in this app" over DMX/Art-Net/sACN can mean a lighting console driving this app (cue triggers, intensity, X/Y/scale/rotation/colour), or this app driving DMX-controlled laser projectors/shutters.
  - Option A ★ **(Recommended)** Ship **Direction A (Console → App)** first (DMX Personality per zone/projector + learnable DMX channels in `trigger-map`/`macro-map`), followed immediately by **Direction B (App → DMX Fixtures)** on the same Art-Net 4 / sACN / USB-DMX universe engine. *Cost:* staged delivery; both directions share one universe packet layer.
  - Option B — Direction A only (console controls this app; no outgoing DMX fixture control). *Cost:* blocks DMX-only laser fixtures, shutters, and GDTF import (P4).
  - *Blocks:* P3, P4.

- **Q-PR-4 — SMPTE LTC capture method (P2):**
  Context: The app already has 24/25/29.97 DF/30 fps SMPTE math (`timeline/timecode.clj:9-92`) and MTC (`input/mtc.clj`), but no audio-line LTC or Art-Net timecode.
  - Option A ★ **(Recommended)** Pure Java `javax.sound.sampled.TargetDataLine` bi-phase mark (Manchester) LTC decoder + Art-Net `OpTimeCode` (`0x9700`), with zero new native dependencies. *Cost:* requires audio interface selection + threshold/gain calibration in Settings; works cross-platform on macOS/Windows/Linux.
  - Option B — Bundle `libltc` JNI native binaries per OS. *Cost:* cross-platform native build/packaging complexity across macOS arm64/x64, Win64, Linux.
  - *Blocks:* P2.

- **Q-PR-5 — Live ILDA hardware DAC support (P1):**
  Context: `.ild` file import is shipped (`2cbe02a1`), but live DB-25/USB ILDA DACs (EtherDream, Helios, ShowNET, FB3, LaserCube) are not built in.
  - Option A ★ **(Recommended)** Keep live hardware DACs (USB/proprietary network) as external **API-1 add-on jars** (`output/addons.clj`, `docs/OUTPUT_DRIVERS.md`), add `.ild` Format 4/5 **file export** in core (P1), and depend on consolidation **F-5** (`13-features-registries.md:34-36`) for `:max-points-per-frame` enforcement. *Cost:* users drop an add-on `.jar` in `~/LaserShowProjects/addons/` for USB/proprietary DACs; keeps main repo free of native USB drivers (`libusb`).
  - Option B — Bundle EtherDream / Helios drivers directly in core `src/`. *Cost:* couples core releases and CI to vendor SDKs / `libusb` natives.
  - *Blocks:* P1.

- **Q-PR-6 — NDI native library loading & direction (P5):**
  Context: NewTek NDI requires `libndi` (proprietary runtime; no pure-Java implementation exists).
  - Option A ★ **(Recommended)** Load user-installed NDI Runtime (`libndi`) dynamically via JDK 25 `java.lang.foreign` (FFM) so the app runs cleanly without NDI installed (showing a "NDI Runtime not found" notice in Settings), starting with **NDI Video Out** (live rasterized preview/zone stream) and adding **NDI Video-to-Laser In** (colour sampling / edge trace) as P5b. *Cost:* thin FFM binding layer (~200 lines) with no bundled native blobs.
  - Option B — Bundle `ndi-java` / JavaCV native artifacts in `deps.edn`. *Cost:* large binary artifacts (~50–150 MB) and NDI redistribution license obligations.
  - *Blocks:* P5.

- **Q-PR-7 — Safety & BLACKOUT precedence over incoming DMX / OSC / MIDI:**
  Context: External consoles can drive dimmer/shutter/cue triggers continuously at 44 Hz.
  - Option A ★ **(Recommended)** Incoming DMX/Art-Net/sACN/OSC/MIDI **never** bypasses `events/safety_guard.clj`, `events/show_lock.clj`, software `BLACKOUT`, or `multi_engine/guard-safety` (`backend/multi_engine.clj:119-130`). DMX master/shutter acts as an additional attenuator (`<= 1.0`) below the projector's safety ceiling. *Cost:* none; preserves all safety invariants (`AGENTS.md § Safety Stage`).
  - *Blocks:* P1, P3, P4.

reply all ★, or name the ids you'd change.

---

## 1. Current behaviour (`file:line` against `e8e8c886`)

| Protocol | Current status | Existing implementation | Gaps for controlling lasers |
|---|---|---|---|
| **MIDI** | **Input only** | `input/midi.clj:66-161` (`overtone/midi-clj` `0.5.0`): Note On/Off, CC, Program Change, CC 120/123 panic (`input_mapper.clj:55-70`), MTC quarter-frame + full-frame SysEx (`mtc.clj:62-140`), saved per-show `[:config :midi]` (`domains.clj:287-288`, `input.clj:263-278`). | No **MIDI Output / Feedback** (controller LEDs, motorized faders, `javax.sound.midi.Receiver`), no **MIDI Clock** (`0xF8`/Start/Stop/Continue), no **MMC**, no generic SysEx. (`2026-12-03-controls-map/00-plan.md:427` left feedback out of scope.) |
| **OSC** | **Input only** | `input/osc.clj:12-171` (`overtone/osc-clj` `0.9.0`): UDP server, exact `address-mappings` lookup (`osc.clj:78,160`), TouchOSC defaults (`:16-54`), unmapped triggers (`:104-108`), `cue-timing/finite` filtering, saved `[:config :osc]` (`domains.clj:285-286`). | No **OSC Output / Feedback** (state/fader/BPM/label sync to TouchOSC/consoles), no **OSC wildcards** (`/cue/*/fire`, `/zone/?/dim`), no **OSCQuery** discovery. |
| **ILDA** | **`.ild` Import only** | `animation/ilda.clj:29-332` decodes formats **0, 1, 2, 4, 5** (`:29`), pads palettes (`:31-47`), streams clips from SHA-256 cache (`animation/ilda_store.clj`, `state/ilda_files.clj`, `events/handlers/ilda.clj:14-50`), embedded in show `.zip` (`ilda_files.clj:55-74`). | No **`.ild` file export** (rendered cues/shows → format 4/5 `.ild`), no built-in **USB/DB-25 ILDA DAC** add-on driver (relies on external API-1 add-on jars + open consolidation **F-5** `:max-points-per-frame`). |
| **SMPTE** | **MTC only** | `timeline/timecode.clj:3-122` (24, 25, 29.97 DF, 30 fps math), `input/mtc.clj:62-205` (lock-free decoder + freewheel), `timeline/playback.clj:76-187` & `services/show_clock.clj:244-252` (`:timeline/chase :mtc`). | No **SMPTE LTC** audio-line input (`javax.sound.sampled`), no **Art-Net Timecode** (`OpTimeCode`), no per-show/global timecode offset or configurable freewheel/source selector (`03-timeline-and-sync.md:56,123`). |
| **DMX** | **None** | Only constant `SERVICE_TYPE_DMX512 0x05` in `idn/hello.clj:262`, explicitly discarded by `filter-laser-services` (`:373-407`). | No 512-byte universe model, no console-to-app DMX personality or DMX-to-trigger/fader input, no app-to-fixture DMX output (USB-DMX / Art-Net / sACN). |
| **Art-Net** | **None** | Zero references in `deps.edn`, `src/`, `plans/`. | No UDP `6454` Art-Net 4 node (`OpPoll`/`OpPollReply`, `OpDmx`, `OpSync`, `OpTimeCode`, `OpTrigger`, `OpNzs`). |
| **sACN** | **None** | Zero references in `deps.edn`, `src/`, `plans/`. | No ANSI E1.31 multicast/unicast UDP `5568` sender/receiver, HTP/priority merge, or universe sync. |
| **CITP** | **None** | Zero references in `deps.edn`, `src/`, `plans/`. | No UDP multicast `224.0.0.180:4809` + TCP PINF/MSEX peer discovery, cue thumbnails, or live visualizer streaming. |
| **NDI** | **None** | Zero references in `deps.edn`, `src/`, `plans/`. | No `libndi` FFM binding, no rasterized video output stream, no video-to-laser colour sampling/tracing. |
| **GDTF** | **None** | Zero references in `deps.edn`, `src/`, `plans/`. | No `.gdtf` zip/`description.xml` fixture profile parser/patching, no `.gdtf` export for this app's DMX personality. |

## 2. Root cause & architectural constraints

1. **Output driver contract (`output/driver.clj:28-110`, `docs/OUTPUT_DRIVERS.md:140-150`) is point-stream-only:** `streaming_engine.clj:418-422` passes safety-sanitized `[x y r g b]` laser point vectors (`frame_rules/sanitize-frame`) into `:send-frame!`. Drivers cannot read app state, cues, or parameters (C-6), and have no universe, fixture-attribute, or raster framebuffer abstraction.
2. **Input pipeline (`input/router.clj`, `input/store.clj`, `triggers/bindings.clj`) is one-way:** Events flow `device thread -> router/dispatch! -> input_mapper/process-input-event! -> input/store` (continuous) or `:trigger/input` (discrete). There is no outbound feedback path pushing `:playback`, `vibes/faders`, or `:timing/bpm` changes back to connected MIDI/OSC devices, nor a universe-backed DMX input adapter.
3. **Timecode chase is hardcoded to `:mtc` (`playback.clj:76-92,164-187`, `show_clock.clj:244-245`):** `apply-chase` already consumes a generic `{:state :seconds :fps :tc}` map, but `show_clock/tick!` only polls `(mtc/current)` and `chases-mtc?` checks `(= :mtc (:timeline/chase cue))`.
4. **No rasterization pipeline off the UI:** `frame_service.clj:598-624` builds vector preview data for JavaFX canvas rendering only; CITP/MSEX thumbnails, CITP streaming frames, and NDI video output all require a shared headless `[x y r g b] -> BGRA/RGB` rasterizer running outside the 60 Hz `show-clock` thread.

## 3. Reuse / extend

| Existing thing (`file:line`) | How it's reused |
|---|---|
| `input/devices.clj:179-203`, `common/worker.clj`, `common/timing.clj` | Device worker lifecycle & `park-until` timing (aligned with `tech-debt/08-device-sessions.md` `input.owner`; never `Thread/sleep`). |
| `input/events.clj:7-70`, `input/router.clj:18-79`, `input/store.clj:6-36` | Incoming MIDI, OSC, and DMX triggers/faders reuse `control-change`, `trigger`, `router/dispatch!`, and lock-free `store/set-continuous-value!`. |
| `triggers/bindings.clj:10-58`, `events/handlers/input_mapper.clj:30-98` | Extend `lookup-key` and `store-keys` for `:dmx` universe/channel sources; reuse `[:config :input :trigger-map]` & `:macro-map`. |
| `timeline/timecode.clj:9-122`, `input/mtc.clj:142-200`, `timeline/playback.clj:137-187` | Reuse SMPTE 24/25/29.97/30 conversions and `{:state :seconds :fps :tc}` chase contract for LTC and Art-Net timecode. |
| `animation/ilda.clj:29-259`, `state/ilda_files.clj:16-74` | Reuse `appendix-a` / `standard-palette`, header layout, and file chooser/write effects for `.ild` Format 4/5 export. |
| `output/api.clj:26-103`, `output/sample_format.clj:25-185`, `output/addons.clj:294-454` | Reuse unchanged (`api-version` 1) for USB/network ILDA DACs and USB-DMX bridge add-ons. |
| `backend/multi_engine.clj:119-192`, `events/safety_guard.clj`, `events/show_lock.clj` | Reuse safety zone, BLACKOUT, and show-lock guards across all incoming DMX/OSC/MIDI control paths. |
| `services/frame_service.clj:569-624`, `animation/show_time.clj:682-695` | Read published snapshot `:composed` / `:cues` off-clock for CITP/MSEX and NDI rasterization. |
| `views/tabs/settings.clj:22-77`, `state/domains.clj:270-310,521-573` | Add protocol settings sections and persisted `[:config ...]` / session `[:backend ...]` domains following the F-2 pattern (`domains.clj:285-288`). |

## 4. Changes per namespace (index)

Detailed per-namespace breakdowns, EDN shapes, and call paths live in the phase docs:
- **P1** ([01-phase-p1-midi-osc-ilda.md](01-phase-p1-midi-osc-ilda.md)): `input/midi.clj`, `input/midi_out.clj` (**NEW**), `input/osc.clj`, `input/osc_out.clj` (**NEW**), `events/handlers/feedback.clj` (**NEW**), `animation/ilda_export.clj` (**NEW**), `events/handlers/ilda.clj`, `views/components/midi_settings.clj`, `views/components/osc_settings.clj`.
- **P2** ([02-phase-p2-smpte-timecode.md](02-phase-p2-smpte-timecode.md)): `input/ltc.clj` (**NEW**), `input/timecode_hub.clj` (**NEW**), `input/mtc.clj`, `timeline/playback.clj`, `animation/show_time.clj`, `services/show_clock.clj`, `events/handlers/timing.clj`, `views/components/timecode_settings.clj` (**NEW**).
- **P3** ([03-phase-p3-dmx-artnet-sacn.md](03-phase-p3-dmx-artnet-sacn.md)): `dmx/universe.clj` (**NEW**), `dmx/artnet.clj` (**NEW**), `dmx/sacn.clj` (**NEW**), `dmx/personality.clj` (**NEW**), `dmx/fixture_output.clj` (**NEW**), `dmx/service.clj` (**NEW**), `triggers/bindings.clj`, `events/handlers/dmx.clj` (**NEW**), `views/tabs/settings.clj` / `views/components/dmx_settings.clj` (**NEW**).
- **P4** ([04-phase-p4-gdtf.md](04-phase-p4-gdtf.md)): `dmx/gdtf.clj` (**NEW**), `dmx/gdtf_export.clj` (**NEW**), `state/gdtf_store.clj` (**NEW**), `events/handlers/dmx.clj`, `views/dialogs/dmx_patch_dialog.clj` (**NEW**).
- **P5** ([05-phase-p5-raster-ndi-citp.md](05-phase-p5-raster-ndi-citp.md)): `services/rasterizer.clj` (**NEW**), `citp/codec.clj` (**NEW**), `citp/server.clj` (**NEW**), `ndi/ffi.clj` (**NEW**), `ndi/service.clj` (**NEW**), `events/handlers/media_protocols.clj` (**NEW**), `views/components/media_settings.clj` (**NEW**).

## 5. State placement (summary)

| Key / path | Lives in | Written by | Undo/dirty? |
|---|---|---|---|
| `[:config :midi :feedback-enabled? :clock-sync? :mmc-enabled?]` | Document prefs (`persistent.clj:75`) | `events/handlers/input.clj` | Saved, not undoable (like `[:config :midi]`) |
| `[:config :osc :feedback {:enabled? :host :port}]` | Document prefs (`persistent.clj:75`) | `events/handlers/input.clj` | Saved, not undoable |
| `[:config :timecode {:source :offset-ms :freewheel-ms :ltc-device}]` | Document prefs (`persistent.clj:75`) | `events/handlers/timing.clj` | Saved, not undoable |
| `[:config :dmx {:artnet {...} :sacn {...} :usb-dmx {...} :in-personality {...}}]` | Document prefs (`persistent.clj:75`) | `events/handlers/dmx.clj` | Saved, not undoable |
| `[:dmx :patch]` / `[:gdtf :profiles]` | Rig (`rig_file.clj:28`) & show/rig zip | `events/handlers/dmx.clj` | Saved, undoable for patch |
| `[:config :media {:citp {...} :ndi {...}}]` | Document prefs (`persistent.clj:75`) | `events/handlers/media_protocols.clj` | Saved, not undoable |
| `[:backend :timecode]`, `[:backend :dmx]`, `[:backend :citp]`, `[:backend :ndi]` | Runtime status (`domains.clj:521`) | Respective service completion events | Never saved, never undone |
| `ltc/!state`, `dmx/!universes`, `citp/!peers`, `ndi/!native` | Runtime atoms in service modules | Audio / UDP / TCP / NDI threads | Never saved, never undone |

## 6. Events and effects (summary)

Every handler remains pure and returns named effects registered in `events/core.clj:945-975` (`tech-debt/02-pure-handlers.md`):
- **P1:** `:input/midi-send` (effect), `:input/osc-send` (effect), `:ilda/export` (event) → `:ilda/write` (effect).
- **P2:** `:timecode/set-source`, `:timecode/ltc-start`, `:timecode/ltc-stop`, `:timecode/ltc-status`.
- **P3:** `:dmx/start`, `:dmx/stop`, `:dmx/set-personality`, `:dmx/patch-fixture` + effects `:dmx/sync-runtime`, `:dmx/send-test-frame`.
- **P4:** `:gdtf/import` → `:gdtf/read` (effect), `:gdtf/export` → `:gdtf/write` (effect).
- **P5:** `:citp/start`, `:citp/stop`, `:ndi/start`, `:ndi/stop` + effects `:citp/sync`, `:ndi/sync`, `:ndi/list-sources`.

## 7. Cross-cutting invariants

1. **Safety stage & BLACKOUT (`AGENTS.md § Safety Stage`):** Outgoing laser points always end in `multi_engine/guard-safety` (`backend/multi_engine.clj:119-130`) and `frame_rules/sanitize-frame` (`streaming_engine.clj:418`). Incoming DMX/OSC/MIDI personality dimmer/shutter values scale ≤ 1.0 and obey `BLACKOUT` (`events/safety_guard.clj`) and `events/show_lock.clj`. Outgoing DMX shutters close (0 / dark) when `BLACKOUT` is active or `[:backend :streaming :running?]` is false.
2. **Finite & clamped reads (`AGENTS.md § Bad values`):** Every number read from OSC, DMX, Art-Net, sACN, LTC, GDTF XML, or NDI passes through `cue-timing/finite` or integer byte clamping (`0..255` / `0..65535`) before reaching `input/store` or app state.
3. **Real-time thread discipline:** Continuous inputs (DMX channels, OSC floats, MIDI CCs) write to `input/store` or `dmx/!universes` lock-free; **never** enqueue per-frame or 44 Hz channel updates onto the cljfx event agent. `show-clock` (`60 Hz`, `show_clock.clj:77`) reads snapshots only; rasterization (CITP/NDI), audio LTC decoding, and Art-Net/sACN sockets run on dedicated `common.worker` threads using `common.timing/park-until` (no `Thread/sleep`).
4. **Zero reflection (`test-resources/reflection-baseline.edn`):** Any per-frame code touching `services/`, `backend/`, `output/`, `routing/`, or `animation/` must carry full type hints and keep reflection counts ≤ baseline.

## 8. Tests (overview)

Each phase doc names exact test vars (`ns/test-name`) and wire/file fixtures (`clj -M:<platform>:test`, `clj -M:kondo`, `clj -M:<platform>:reflection`). No live hardware (IDN DAC, DMX console, NDI network) is assumed in automated tests: UDP/TCP/audio/byte streams use loopback or byte-array fixtures, and hardware checks go to `plans/2026-11-25-manual-checks.md`.

## 9. Out of scope / alternatives considered

- **Replace vs refactor (`planning-guide.md` rule 12):** **Refactor in place** for `input/midi.clj`, `input/osc.clj`, `timeline/playback.clj`, `services/show_clock.clj`, and `triggers/bindings.clj`; add **new namespaces** only for genuinely new protocol codecs/transports (`dmx/*`, `citp/*`, `ndi/*`, `input/ltc.clj`, `services/rasterizer.clj`, `animation/ilda_export.clj`). Replacing `output/driver.clj` (API 1) to carry non-point protocols was rejected (`Q-PR-1 ★`) to preserve add-on jar compatibility and safety isolation.
- **Out of scope:** MVR (My Virtual Rig 3D stage import), RDM responder/discovery beyond Art-Net `OpTodData` stubbing, OSCQuery HTTP server (optional follow-up after P1), and bundled native USB-ILDA drivers (`Q-PR-5 ★`).

## 10. Lanes and merge order (once `Q-PR-1`…`Q-PR-7` are answered)

| Lane | Branch | Owns (files, interfaces) | Focused tests | Merges after |
|---|---|---|---|---|
| `p1-midi-osc` | `protocols/p1-midi-osc` | `input/midi_out.clj`, `input/osc_out.clj`, `events/handlers/feedback.clj`, MIDI/OSC settings | `midi-out-test`, `osc-out-test` | — |
| `p1-ilda-export` | `protocols/p1-ilda-export` | `animation/ilda_export.clj`, `events/handlers/ilda.clj` | `ilda-export-test` | — |
| `p2-smpte` | `protocols/p2-smpte` | `input/ltc.clj`, `input/timecode_hub.clj`, `timeline/playback.clj`, `show_clock.clj` | `ltc-test`, `timecode-hub-test`, `playback-test` | — |
| `p3-dmx-transport` | `protocols/p3-dmx-transport` | `dmx/universe.clj`, `dmx/artnet.clj`, `dmx/sacn.clj`, `dmx/service.clj` | `artnet-codec-test`, `sacn-codec-test`, `dmx-universe-test` | P2 (`OpTimeCode` hook) |
| `p3-dmx-control` | `protocols/p3-dmx-control` | `dmx/personality.clj`, `dmx/fixture_output.clj`, `triggers/bindings.clj`, `events/handlers/dmx.clj` | `dmx-personality-test`, `dmx-triggers-test` | `p3-dmx-transport` |
| `p4-gdtf` | `protocols/p4-gdtf` | `dmx/gdtf.clj`, `dmx/gdtf_export.clj`, `state/gdtf_store.clj`, `dmx_patch_dialog.clj` | `gdtf-test`, `gdtf-export-test` | `p3-dmx-control` |
| `p5-raster-citp-ndi` | `protocols/p5-media` | `services/rasterizer.clj`, `citp/*`, `ndi/*`, `media_settings.clj` | `rasterizer-test`, `citp-codec-test`, `ndi-ffi-test` | — (independent after `Q-PR-6`) |
