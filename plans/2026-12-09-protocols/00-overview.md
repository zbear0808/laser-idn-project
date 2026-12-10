# Laser & Lighting Protocols Plan (Art-Net, DMX, sACN, SMPTE, MIDI, CITP, OSC, ILDA, NDI, GDTF)

**Status:** Proposed (2026-12-09)   **Last verified against:** e8e8c886
**Depends on:** 2026-12-04-tech-debt/08-device-sessions (phase A, `input.owner`), 2026-12-04-tech-debt/03-input-mapper, 2026-12-03-controls-map, 2026-12-03-dark-means-dark   **Supersedes:** none   **Related findings:** 13-features-registries #4 (F-5, built: `63d229e6`), ux-review 03-timeline-and-sync, ux-review 06-input-mapping IN-7 (§5 feature 5)

Paths are under `src/laser_show/` unless they start with `test/`, `docs/`, `.clj-kondo/` or `plans/`.

## Start here
Nothing from this plan is built. §1 shows which parts of **MIDI**, **OSC**, **ILDA** and **SMPTE** already ship at `e8e8c886`, and which protocols are new: **Art-Net**, **DMX**, **sACN**, **CITP**, **NDI** and **GDTF** (the owner wrote "GTDF": `Q-PR-2`).

The work is five phases. They share transport, timecode, rasterizing and universe layers, and none of them changes the laser output contract (API 1):
- **P1** ([01](01-phase-p1-midi-osc-ilda.md)): **MIDI** and **OSC** feedback to controllers (pad LEDs, TouchOSC), OSC address patterns, and **ILDA** `.ild` export (formats 4 and 5). Hardware ILDA DACs stay add-on jars (`Q-PR-5`).
- **P2** ([02](02-phase-p2-smpte-timecode.md)): one timecode hub for **SMPTE**: MTC (shipped), **LTC** from an audio input (NEW), and a slot for Art-Net timecode, which P3 fills.
- **P3** ([03](03-phase-p3-dmx-artnet-sacn.md)): **DMX512** universes over **Art-Net 4** and **sACN (ANSI E1.31)**. P3a: a lighting console controls this app. P3b: this app sends DMX to fixtures.
- **P4** ([04](04-phase-p4-gdtf.md)): **GDTF (DIN SPEC 15800)**: export a `.gdtf` for P3a's personality, import `.gdtf` profiles to patch P3b's fixtures.
- **P5** ([05](05-phase-p5-raster-ndi-citp.md)): one off-clock rasterizer feeding **CITP** (PINF/MSEX thumbnails and preview stream) and **NDI** video out (P5a), then NDI video in (P5b).

**Order and what each phase needs first:**

| Phase | Needs first | Why |
|---|---|---|
| P1 feedback | tech-debt/08 A, tech-debt/03, controls-map | MIDI out is a new port on the device worker 08 A rebuilds on `input.owner`; feedback reads the bindings and labels controls-map reshapes (`controls-map/00-plan.md:427` leaves feedback to a later plan: this one) |
| P1 ILDA export | nothing | a pure encoder and a file effect |
| P2 | tech-debt/08 A | the LTC audio reader is a new worker |
| P3a | tech-debt/08 A, tech-debt/03, dark-means-dark, `Q-PR-7` | DMX keys go through the input mapper 03 moves; a DMX BLACKOUT channel follows dark-means-dark's restore rule (its decision 5) |
| P3b | P3a's transport, `Q-PR-0-b` | sends on the same sockets |
| P4 export / import | P3a / P3b | export describes P3a's personality; import patches P3b's fixtures |
| P5 | tech-debt/08 A; tech-debt/06 only if the rasterizer reads the engines | it reads the published snapshot (`animation/show_time.clj:693`), not the streaming loop |

P2 doesn't wait for P3: its hub takes an `:artnet` position that P3's `OpTimeCode` reader feeds, and P2's tests feed it by hand. P3's transport lane merges after P2 only for that hook.

Next is the owner's answers to the Tier-2 question and the decisions below (`Q-PR-0-a`…`Q-PR-0-c`, `Q-PR-1`…`Q-PR-7`, plus each phase file's `Q-PR-<n>-<letter>`), then tech-debt/08 phase A, then P1's ILDA lane (it needs nothing) on `protocols/p1-ilda-export` off `origin/master`.

## Tier-2 Compatibility Question & Decisions for the Owner

> **Tier-2 opening question (`planning-guide.md`):** *"Must files, add-ons or bridges made before this change still work?"*
> ★ **No** for saved shows and settings (the owner's answer on 2026-11-25, 2026-12-03 and 2026-12-04). Add-on output jars and LSPS bridges live in other repos (`laser-show-ildawave-addon` and others): `Q-PR-1` asks about them.

Every phase is Tier 2: P1 and P3–P5 add wire formats (OSC/MIDI out, Art-Net, sACN, CITP, NDI) and P1/P4 file formats (`.ild`, `.gdtf`); P1–P5 add saved keys; P3 and P5 add device lifecycles; P3 touches BLACKOUT. Each phase's frozen contract (contract doc, pin committed first, version) is in its file.

- **Q-PR-0-a — Where are a machine's device choices saved?**
  Context: the audio input LTC listens on (P2), the network card Art-Net/sACN/CITP use (P3, P5) and the NDI source (P5b) differ between computers. Today the MIDI inputs and OSC port are saved with the show (`[:config :midi]`, `[:config :osc]`, `state/domains.clj:285-288`; F-2), and the projectors with the rig (`rig.edn`, `state/rig_file.clj:24`).
  - Option A ★ With the show, as MIDI's `:devices` are: one rule for every input, and a show opened on another computer reports "not found" for a device it lacks, as MIDI does. *Cost:* a touring show opened on a new laptop needs its devices picked again.
  - Option B — With the rig (`rig.edn`), the machine's file. *Cost:* two homes for input settings; the rig file grows paths, and `rig-file-test` and the persistent mapping change with it.
  - *Blocks:* P2, P3, P5.

- **Q-PR-0-b — What may the app's outgoing DMX drive (P3b)?**
  Context: the safety zone clips the points this app sends to its lasers (`backend/multi_engine.clj:119`, `guard-safety`). A DMX-controlled laser draws its own beams from channel values, so the safety zone can't see or clip where its light goes. Many DMX fixtures also hold their last values when the signal stops.
  - Option A ★ P3b drives non-laser fixtures and the shutters and dimmers of lasers (only towards dark: a shutter channel the app opens only while that projector streams, and closes on BLACKOUT, Stop, quit and a failure). Positioning a DMX laser's beam stays out until a plan of its own is approved through the safety stage. *Cost:* a DMX-only laser can't be programmed from this app yet.
  - Option B — P3b drives any channel of any fixture, DMX lasers included, with a warning in the patch dialog. *Cost:* light reaches places no safety zone checks (AGENTS.md § Safety Stage: needs the owner's yes and a `Safety-reviewed:` trailer).
  - *Blocks:* P3b, P4 import.

- **Q-PR-0-c — Who sets the tempo when MIDI Clock arrives?**
  Context: BPM can come from tap tempo, Ableton Link, the CDJs (Pro DJ Link) and, after P1, MIDI Clock (24 pulses a beat). Two sources at once would fight.
  - Option A ★ MIDI Clock is a choice in Settings' EXTERNAL SYNC (`views/tabs/settings.clj:45`), off by default; when Link sync or a driving CDJ is on, MIDI Clock is ignored and Settings says so. *Cost:* one selector.
  - Option B — The newest source wins. *Cost:* the BPM jumps when a second device starts.
  - *Blocks:* P1's MIDI Clock step (or P2's, see Cross-phase note in §10).

- **Q-PR-1 — Keep existing API-1 add-on jars and LSPS v1 bridges working?**
  Context: Art-Net, DMX, sACN, NDI and CITP don't need a change to the per-projector `[x y r g b]` driver contract (`output/api.clj`, `docs/OUTPUT_DRIVERS.md` C-1…C-12) unless DMX or video go into it.
  - Option A ★ Keep `output.api` (`api-version` 1) and LSPS v1 as they are, and run DMX/Art-Net/sACN, CITP and NDI as services of their own beside `backend/output_runtime.clj` and `input/devices.clj`. *Cost:* one more settings and status surface; nothing breaks.
  - Option B — `api-version` 2 with DMX and raster frame kinds in `backend/streaming_engine.clj`. *Cost:* every add-on jar needs a rebuild, and non-laser data runs through the stage that ends in the safety zone and the sanitizer (`streaming_engine.clj:371`).
  - *Blocks:* P3, P5.

- **Q-PR-2 — Is "GTDF" GDTF (DIN SPEC 15800), and which way?**
  Context: GDTF is the lighting world's fixture description: a `.gdtf` zip holding `description.xml`. No other format is named GTDF.
  - Option A ★ GDTF, both ways: **export** a `.gdtf` of P3a's personality so grandMA3, ChamSys or Capture patch this app in one step, and **import** `.gdtf` files to patch P3b's fixtures. *Cost:* two mappers over one GDTF model.
  - Option B — Export only. *Cost:* P3b's fixtures are patched by channel number.
  - Option C — Import only. *Cost:* a lighting tech builds this app's profile by hand on the desk.
  - Option D — No GDTF in this roadmap.
  - *Blocks:* P4.

- **Q-PR-3 — Which DMX direction first (P3)?**
  Context: "controlling lasers over DMX" can mean a console drives this app (cues, intensity, X/Y, size, rotation, colour), or this app drives DMX fixtures.
  - Option A ★ **P3a, console → app**, first (a DMX personality per zone or projector, and DMX channels learnable in `trigger-map` and `macro-map`), then **P3b, app → fixtures** (bounded by `Q-PR-0-b`) on the same Art-Net/sACN layer. *Cost:* two steps; one packet layer.
  - Option B — P3a only. *Cost:* no DMX out; P4 is export only.
  - *Blocks:* P3, P4.

- **Q-PR-4 — How does LTC come in (P2)?**
  Context: the app has 24, 25, 29.97 DF and 30 fps timecode maths (`timeline/timecode.clj:9-122`) and MTC (`input/mtc.clj`), but no LTC, the timecode a sound desk sends as audio.
  - Option A ★ A pure Java decoder of LTC's biphase-mark audio (SMPTE ST 12-1) read through `javax.sound.sampled.TargetDataLine`. *Cost:* Settings gets an audio input selector and a level meter; the macOS package needs a microphone usage description, or macOS hands the app silence (risk: jpackage's microphone handling, [JDK-8272639](https://bugs.openjdk.org/browse/JDK-8272639), a check for `plans/2026-11-25-manual-checks.md`).
  - Option B — Bundle `libltc` natives per OS. *Cost:* native builds for macOS arm64/x64, Windows and Linux.
  - *Blocks:* P2.

- **Q-PR-5 — Hardware ILDA DACs (P1):**
  Context: `.ild` import ships; EtherDream, Helios, LaserCube, FB3 or a DB-25 ILDA interface would each need a driver. The frame cut to a DAC's `:max-points-per-frame` they rely on is built (F-5, `63d229e6`: `output/driver.clj:228` `frame-limit`, `output/api.clj:82` `cut-frame`, contract C-12).
  - Option A ★ They stay add-on jars on API 1 (`output/addons.clj`, `docs/OUTPUT_DRIVERS.md`); core adds `.ild` export only. *Cost:* the user drops a `.jar` into the add-ons folder; no `libusb` in core.
  - Option B — EtherDream and Helios drivers in core `src/`. *Cost:* core releases and CI carry vendor SDKs and USB natives.
  - *Blocks:* P1 (scope only).

- **Q-PR-6 — NDI: how the library loads, and which way first (P5):**
  Context: NDI needs the vendor's `libndi` runtime (Vizrt NDI AB, royalty-free under the NDI SDK licence; there is no pure-Java NDI). NDI's docs describe loading it dynamically, and allow open-source projects the SDK headers under MIT ([Software Distribution](https://docs.ndi.video/all/developing-with-ndi/sdk/software-distribution), [Dynamic Loading](https://docs.ndi.video/all/developing-with-ndi/sdk/dynamic-loading-of-ndi-libraries)).
  - Option A ★ Load an installed NDI Runtime through JDK 25's `java.lang.foreign` (the app already runs with `--enable-native-access=ALL-UNNAMED`, `deps.edn:40`, `.github/workflows/release.yml:201`). Without it Settings says "NDI Runtime not found" and links the vendor's download. **NDI out** first (P5a), **NDI in** to lasers later (P5b). *Cost:* an FFM binding of our own (size *unverified*), and NDI's naming and trademark terms in the About box and docs.
  - Option B — Ship the NDI runtime in the installer. *Cost:* the app's EULA must carry the NDI SDK EULA's terms, and the bundled runtime must be kept current (Software Distribution page).
  - *Blocks:* P5.

- **Q-PR-7 — What may a console's DMX, OSC or MIDI do to BLACKOUT, and what happens when it goes quiet?**
  Context: a DMX console repeats its last values up to 44 times a second for as long as it runs, and sACN declares a source lost after 2.5 s of silence (ANSI E1.31-2018 §6.7.1). BLACKOUT today is `[:vibe-runtime :blackout?]` (`state/domains.clj:122`), toggled by `:vibe/press :role :blackout` from a pad or a learned key or note bound to `{:type :vibe :role :blackout}` (`events/handlers/triggers.clj:171`); dark-means-dark plans a 1 s hold to bring the light back (its decision 5). Whatever comes in, a laser's points still end in the safety zone (`backend/multi_engine.clj:119`) and the sanitizer (`backend/streaming_engine.clj:371`): that is not optional and not asked here.
  - Option A ★ DMX and sACN can turn BLACKOUT **on**, never off (a DMX level held for 1 s would otherwise restore the light by itself); MIDI and OSC follow dark-means-dark's rule as keys do. A DMX personality's dimmer only scales down (≤ 1.0). When the console's source is lost, every value it drove goes to dark (dimmer 0, shutter closed), not hold-last. *Cost:* the operator brings the light back on the laptop or a MIDI/OSC pad.
  - Option B — As A, but DMX's BLACKOUT channel can also turn it off (falling below the release threshold). *Cost:* a console that crashes or reloads a show can relight the lasers.
  - Option C — As A, but on source loss the last values hold for the personality's dimmer, as many fixtures do. *Cost:* a failure keeps light up, against AGENTS.md's "a failure goes dark".
  - *Blocks:* P1 (MIDI/OSC bound to BLACKOUT), P3a.

reply all ★, or name the ids you'd change.

---

## 1. Current behaviour (`file:line` at `e8e8c886`)

Already shipped and not in this plan's scope: **IDN**, ILDA's own network protocol (`idn/`), **LSPS** (`output/lsps.clj`), **Ableton Link** (`input/link.clj`) and **Pro DJ Link** (`input/djlink.clj`).

| Protocol | Status | What exists | Gaps |
|---|---|---|---|
| **MIDI** | **Input only** | `input/midi.clj:66-80` (`overtone/midi-clj` 0.5.0, `deps.edn:18`): Note On/Off, CC, Program Change; CC 120/123 let go of held keys (`events/handlers/input_mapper.clj:55-70`); MTC quarter-frames and full-frame SysEx go to `input/mtc.clj` (`midi.clj:103-104`, `:112-122`); saved per show in `[:config :midi]` (`state/domains.clj:287`, applied by `handle-sync`, `events/handlers/input.clj:263`). | No MIDI out or feedback (pad LEDs, motor faders); MIDI Clock (`0xF8`, Start `0xFA`, Continue `0xFB`, Stop `0xFC`) and MMC (`F0 7F <dev> 06 <cmd> F7`) are dropped (`midi-msg->event` returns nil for them); no MIDI Show Control (`F0 7F <dev> 02 …`, the cue GO/STOP lighting and laser desks send). Feedback was left to a later plan by `controls-map/00-plan.md:427` and is IN-7 (`ux-review/06-input-mapping.md:132`, `:299`). |
| **OSC** | **Input only** | `input/osc.clj` (`overtone/osc-clj` 0.9.0, `deps.edn:19`): one UDP server, exact lookup in `:address-mappings` (`osc.clj:78`), TouchOSC defaults (`:16-54`), an unmapped address becomes a trigger named by its address (`:104-108`), non-finite numbers dropped (`:63-65`, `:119`); saved in `[:config :osc]` (`domains.clj:285`). | No OSC out (state, labels, BPM to TouchOSC); no address patterns (`*`, `?`, `[…]`, `{…}`) in mappings; no OSCQuery. |
| **ILDA** | **`.ild` import only** | `animation/ilda.clj:29` (record sizes for formats 0, 1, 2, 4, 5), `standard-palette` (`:44`), `index` (`:110`), `decode-frame` (`:165`); files kept by SHA-256 (`animation/ilda_store.clj`, `state/ilda_files.clj`), embedded in the show zip as `ilda/<sha>.ild` (`ilda_files.clj:77-96`); the reader is pinned by outside files (`test-resources/ilda-files/SOURCES.md`, `laser-show.animation.ilda-oracle-test`). | No `.ild` export. No hardware ILDA DAC in core (add-ons, `Q-PR-5`). "ILDA" can also mean the DB-25 analogue interface: that needs a DAC, so it is `Q-PR-5`'s add-on. |
| **SMPTE** | **MTC only** | `timeline/timecode.clj:9-122` (24, 25, 29.97 DF, 30 fps), `input/mtc.clj:142-166` (`position`: `{:state :seconds :fps :tc}`, a fixed 500 ms freewheel, `:35`), `services/show_clock.clj:244-245` (`(mtc/current)` into `chase-inputs`), `timeline/playback.clj:76-92` (chase sources `#{:mtc :djlink}`), status in `[:backend :input :mtc]` (`domains.clj:547`). | No LTC, no Art-Net timecode, no offset, no freewheel setting, no source selector (`ux-review/03-timeline-and-sync.md`). |
| **DMX** | **None** | `idn/hello.clj:262` names IDN's DMX512 service type (`0x05`), and `filter-laser-services` (`:373`) drops it. | No universe model, no DMX in or out. |
| **Art-Net** | **None** | nothing in `deps.edn`, `src/` or other plans | No UDP 6454 node: `OpPoll` 0x2000, `OpPollReply` 0x2100, `OpDmx` 0x5000, `OpNzs` 0x5100, `OpSync` 0x5200, `OpTimeCode` 0x9700, `OpTrigger` 0x9900 (Art-Net 4, protocol version 14, [art-net.pdf](https://art-net.org.uk/downloads/art-net.pdf) Table 1). |
| **sACN** | **None** | nothing | No ANSI E1.31 UDP 5568 sender or receiver (multicast `239.255.<hi>.<lo>` of the universe, E1.31 §9.3.1), no priority merge, no universe sync, no source-loss handling (§6.7.1). |
| **CITP** | **None** | nothing | No PINF `PLoc` discovery on UDP multicast `239.224.0.180:4809` (and the pre-2014 `224.0.0.180`, which grandMA2 still offers), no TCP peer link, no MSEX thumbnails or streams ([MA: Using CITP](https://help.malighting.com/grandMA2/en/help/key_network_citp.html)). |
| **NDI** | **None** | nothing | No `libndi` binding, no video out, no video in. |
| **GDTF** | **None** | nothing | No `.gdtf` reader or writer, no DMX patch. |

## 2. Root cause & architectural constraints

1. **The output contract carries points only.** `backend/streaming_engine.clj:371` cleans and cuts each frame (`frame-rules/sanitize-frame`, to `driver/frame-limit`, `output/driver.clj:228`) before `:send-frame!`; drivers see no app state (C-6) and have no universe, fixture or pixel concept (`docs/OUTPUT_DRIVERS.md:140-151`, C-1…C-12).
2. **Input runs one way.** A device thread calls `router/dispatch!` (`input/router.clj:66`); the input mapper writes continuous values to `input/store` (`store.clj:15`) or queues trigger events. Nothing sends `:playback`, the faders or `[:timing :bpm]` back to a device, and there is no DMX source.
3. **Chase sources are a closed set.** `playback/chases?` accepts `#{:mtc :djlink}` (`timeline/playback.clj:87-92`); `apply-chase` takes a source-free `{:state :seconds}` map (`:164-187`), but `show_clock/tick!` reads only `(mtc/current)` for it (`show_clock.clj:244-245`).
4. **No rasterizer off the UI.** `services/frame_service.clj:598` builds vector preview data for the JavaFX canvas only; CITP and NDI need pixels made away from the 60 Hz show clock (`show_clock.clj:77`).
5. **The lint groups don't know the new directories.** kondo's `core-code`, `pure-code` and `device-io` groups (`.clj-kondo/config.edn:142-156`) list today's directories and device namespaces by name. New `dmx/`, `citp/`, `ndi/` directories and new device namespaces (`input.ltc`, the MIDI and OSC senders, `dmx.service`, `citp.server`, `ndi.*`) fall outside every ban until each phase adds them.

## 3. Reuse / extend

| Existing thing (`file:line`) | How it's reused |
|---|---|
| `input/devices.clj:179-203` (`submit!`, `open!`, `release!`); `input.owner` (NEW in tech-debt/08 A); `common/worker.clj`, `common/timing.clj` | Every new device thread (MIDI out, LTC reader, Art-Net/sACN sockets, CITP, NDI) is an owner worker that parks on `park-until`, never `Thread/sleep`. |
| `input/events.clj:7-70`, `input/router.clj:66`, `input/store.clj:15` | DMX and OSC values become `control-change` and `trigger` events through `router/dispatch!`; continuous values land in the input store. |
| `triggers/bindings.clj:10` (`lookup-key`), `events/handlers/input_mapper.clj:30` (`store-keys`) | Extended for a `:dmx` source; `[:config :input :trigger-map]` and `:macro-map` unchanged in shape. |
| `timeline/timecode.clj:9-122`, `input/mtc.clj:142` (`position`), `timeline/playback.clj:164` (`apply-chase`) | LTC and Art-Net timecode produce the same `{:state :seconds :fps :tc}` map (`:tc` is `{:h :m :s :f}`, `timecode.clj:38-62`). |
| `animation/ilda.clj:23-48`, `state/ilda_files.clj:77-96`, `:fx/show-file-chooser` (`events/core.clj:857` `effects`) | The header layout and palette for `.ild` export; the file chooser effect exists. |
| `output/api.clj`, `output/sample_format.clj`, `output/addons.clj` | Unchanged (API 1) for add-on DACs and any USB-DMX bridge. |
| `backend/multi_engine.clj:119` (`guard-safety`), `vibes/engine.clj:396` (`toggle-blackout`), `events/show_lock.clj` | Every laser point still ends in the safety zone; BLACKOUT stays one state key; the show lock still refuses edits that come as events. |
| `animation/show_time.clj:682-695` (`publish!`, `latest`), `services/frame_service.clj:569-598` | CITP and NDI workers read the published snapshot, never the show clock's thread. |
| `views/tabs/settings.clj:45` (EXTERNAL SYNC), `state/domains.clj:270` (`config`), `:521` (`backend`) | New settings sections; new `[:config …]` and `[:backend …]` keys in the existing domains, following F-2 (`domains.clj:285-288`). |

## 4. Changes per namespace (index)

Each phase file has its namespaces, EDN shapes and call paths. Every phase also:
- adds its new directories and device namespaces to `.clj-kondo/config.edn`'s groups (`:142-156`) in its first commit, so the dependency bans hold from the start;
- adds its rows to AGENTS.md's directory table (`/doc-audit` checks it);
- keeps per-tick and per-packet code type-hinted and under the reflection baseline.

- **P1** ([01](01-phase-p1-midi-osc-ilda.md)): `input/midi.clj`, `input/osc.clj`, MIDI and OSC senders (**NEW**), a pure feedback diff (**NEW**: under `input/` or `triggers/`, not `events/handlers/`, which can't hold a runtime atom), `animation/ilda_export.clj` (**NEW**), `events/handlers/ilda.clj`, `views/components/midi_settings.clj`, `views/components/osc_settings.clj`.
- **P2** ([02](02-phase-p2-smpte-timecode.md)): `input/ltc.clj` (**NEW**), a timecode hub (**NEW**), `input/mtc.clj`, `timeline/playback.clj`, `services/show_clock.clj`, `events/handlers/timing.clj`, a timecode settings view (**NEW**).
- **P3** ([03](03-phase-p3-dmx-artnet-sacn.md)): `dmx/` (**NEW**: universe, Art-Net and sACN codecs, personality, fixture output, service), `triggers/bindings.clj`, `events/handlers/input_mapper.clj` (or where tech-debt/03 moves it), `events/handlers/dmx.clj` (**NEW**, routed in `events/handlers.clj`), a DMX settings view (**NEW**).
- **P4** ([04](04-phase-p4-gdtf.md)): GDTF reader and writer (**NEW**), a profile store (**NEW**), a patch dialog (**NEW**).
- **P5** ([05](05-phase-p5-raster-ndi-citp.md)): `services/rasterizer.clj` (**NEW**), `citp/` (**NEW**), `ndi/` (**NEW**), a media handler and settings view (**NEW**).

## 5. State placement (summary)

| Key / path | Lives in | Written by | Undo/dirty? |
|---|---|---|---|
| `[:config :midi …]` new keys (outputs, feedback, clock) | Show settings (`[:config]` is `:owner :show`, `state/persistent.clj:75`) | `events/handlers/input.clj` | Saved, not undoable (as `[:config :midi]`) |
| `[:config :osc :feedback …]` | Show settings | `events/handlers/input.clj` | Saved, not undoable |
| `[:config :timecode …]` | Show settings | `events/handlers/timing.clj` | Saved, not undoable |
| `[:config :dmx …]` | Show settings (or the rig, `Q-PR-0-a`) | `events/handlers/dmx.clj` | Saved, not undoable |
| `[:config :media …]` (CITP, NDI) | Show settings | P5's handler | Saved, not undoable |
| DMX patch, GDTF profile refs | The rig: a NEW domain in `state/domains.clj`, a NEW entry in `rig-paths` (`state/rig_file.clj:24`) and in `persistent-state-mapping` (`persistent.clj:75-85`; `rig-file-test` checks they agree). `rig.edn` is EDN (`persistent.clj:45`): `.gdtf` bytes live beside it or in the show zip, never in it | `events/handlers/dmx.clj` | Saved, undoable |
| `[:backend :input :mtc]` → the timecode status | Session (`domains.clj:547`): extend it rather than add a second readout | the show clock's status step | Never saved |
| `[:backend :dmx]`, `[:backend :citp]`, `[:backend :ndi]` | Session (`domains.clj:521`) | each service's completion events | Never saved |
| LTC decoder, DMX universes, CITP peers, NDI handles | Runtime atoms in their device namespaces | their worker threads | Never saved |

Every new saved number goes into `laser-show.services.open-sweep-test`'s fixture. Additions need no migration (`[:config]` merges over its defaults, `persistent.clj:65-69`); a renamed or reshaped key does.

## 6. Events and effects (summary)

Handlers stay pure and return registered effects (`events/core.clj:857`, `effects`). New effects per phase: P1 MIDI/OSC send and connect, `:ilda/write`; P2 LTC open/close/list; P3 `:dmx/sync-runtime`; P4 `:gdtf/read`, `:gdtf/write`; P5 `:citp/sync`, `:ndi/sync`, `:ndi/find`. Names and dispatchers are in each phase file.

## 7. Cross-cutting invariants

1. **Safety stage (AGENTS.md § Safety Stage).** Every laser point ends in `guard-safety` (`backend/multi_engine.clj:119`) and `sanitize-frame` (`backend/streaming_engine.clj:371`). No step moves them, and a step that touches either file, `animation/safety.clj` or `idn/frame_rules.clj` stops for the owner. Incoming dimmers only scale down (≤ 1.0). Outgoing DMX closes shutters and zeroes dimmers on BLACKOUT, Stop, quit and a failure (`Q-PR-0-b`, `Q-PR-7`).
2. **A failure goes dark.** A lost console (sACN §6.7.1's 2.5 s; the same timeout for Art-Net), a dead LTC signal past freewheel, or a closed socket drives every value it controlled to dark, never hold-last (`Q-PR-7` ★).
3. **Bad values.** Every number from OSC, DMX, Art-Net, sACN, LTC, a `.gdtf` file or NDI is read with `cue-timing/finite` or clamped as a byte (0..255, 0..65535) before it reaches the input store or app state.
4. **Threads.** Continuous values (DMX channels, OSC floats, MIDI CCs) go to the input store, never the event agent. A DMX packet writes the store in one swap, not one per channel (`store.clj:20` is a `swap!` per call). The show clock (60 Hz) only reads; sockets, audio and rasterizing run on their own workers.
5. **Lifecycles.** Each new service (MIDI out, LTC, DMX, CITP, NDI) opens on its worker, closes once on stop and on quit, survives an unplug and reconnects, and gets a seeded walk of start/stop/fault steps (AGENTS.md § Seeded walks). None of them goes through `backend/output_runtime.clj` (`Q-PR-1` ★), so `output-runtime-walk-test` doesn't cover them.
6. **Reflection.** Per-packet and per-tick code in `services/`, `backend/`, `output/`, `routing/`, `animation/` and the new device directories is type-hinted; the baseline never goes up.

## 8. Tests (overview)

Each phase file names its test vars (`ns/test-name`) and fixtures. Cross-phase rules:
- **Pins from outside the repo.** A wire or file encoder is checked against bytes this repo didn't write (`AGENTS.md § Outside Oracles`), not only against our own decoder, which would share a symmetric mistake: spec-table packets for Art-Net and sACN, a third-party `.ild` for formats 4/5 (only format 5 has one today: `laser-dac-test.ild`), a published `.gdtf`. Each oracle file is listed in a `SOURCES.md` with its sha256, like `test-resources/ilda-files/SOURCES.md`.
- Sockets and audio are tested on loopback or byte arrays; no test needs hardware.
- New UI gets TestFX tests with stable `:id`s; new saved numbers go into `open-sweep-test`; the rig's new paths keep `rig-file-test` and `persistent-test` green.
- What needs hardware (a real console, an LTC feed, an NDI receiver, a DMX fixture's signal-loss behaviour, macOS microphone permission) goes to `plans/2026-11-25-manual-checks.md`, never reported as verified.

## 9. Out of scope / alternatives considered

- **Replace or refactor (rule 12):** refactor in place for `input/midi.clj`, `input/osc.clj`, `timeline/playback.clj`, `services/show_clock.clj`, `triggers/bindings.clj`; new namespaces only for new codecs and transports. Folding DMX or video into `output/driver.clj` was rejected (`Q-PR-1` ★).
- **Out of scope:** MVR (3D stage files), RDM beyond Art-Net node visibility, OSCQuery, LTC and MTC out, MIDI Show Control (a candidate for P1 if the owner wants desk cue GO over MIDI), bundled USB ILDA or USB-DMX drivers (`Q-PR-5` ★), positioning DMX lasers (`Q-PR-0-b` ★).

## 10. Lanes and merge order (once the decisions are answered)

| Lane | Branch | Owns (files, interfaces) | Focused tests | Merges after |
|---|---|---|---|---|
| `p1-ilda-export` | `protocols/p1-ilda-export` | `animation/ilda_export.clj`, `events/handlers/ilda.clj` | `ilda-export-test` | — |
| `p1-feedback` | `protocols/p1-feedback` | MIDI/OSC senders, the feedback diff, `input/midi.clj`, `input/osc.clj`, MIDI/OSC settings | `midi-out-test`, `osc-test`, `osc-out-test` | tech-debt/08 A, controls-map |
| `p2-smpte` | `protocols/p2-smpte` | `input/ltc.clj`, the timecode hub, `timeline/playback.clj`, `services/show_clock.clj` (chase inputs) | `ltc-test`, `timecode-hub-test`, `playback-test` | tech-debt/08 A |
| `p3-dmx-transport` | `protocols/p3-dmx-transport` | `dmx/` universe, codecs, service | `artnet-test`, `sacn-test`, `universe-test`, `service-test` | `p2-smpte` (the `OpTimeCode` hook only) |
| `p3-dmx-control` | `protocols/p3-dmx-control` | personality, fixture output, `triggers/bindings.clj`, the input mapper, `events/handlers/dmx.clj` | `personality-test`, the DMX trigger tests | `p3-dmx-transport`, tech-debt/03 |
| `p4-gdtf` | `protocols/p4-gdtf` | GDTF reader/writer, profile store, patch dialog | `gdtf-test`, `gdtf-export-test` | `p3-dmx-control` |
| `p5-media` | `protocols/p5-media` | `services/rasterizer.clj`, `citp/`, `ndi/`, media settings | `rasterizer-test`, `citp-codec-test`, `ndi-ffi-test` | tech-debt/08 A |

**Shared files.** `services/show_clock.clj` is touched by P2 (chase inputs), P3a (reading the personality each tick) and maybe P1 (feedback): one lane at a time owns it, in the order above. `events/core.clj`'s `effects` map and `events/handlers.clj`'s routing get one line per lane; the integrator resolves them.

**Cross-phase note.** MIDI Clock and MMC are sync, like MTC and LTC: they could move from P1 to P2 so one phase owns every incoming clock and transport source and `Q-PR-0-c`'s selector. Until the phase files say otherwise they stay in P1.
