# Laser & Lighting Protocols Plan (Art-Net, DMX, sACN, SMPTE, MIDI, CITP, OSC, ILDA, NDI, GDTF)

**Status:** In progress: wave 1 landed on master (`5ef3d8be`: P1 S8–S10, P2 S1–S9 and C1–C3, P3a-1–3, P5a 1–3; as-built/); the rest open, and halve-review H-3 (park or freeze the open phases) awaits the owner; (owner answered all ★ 2026-12-12, with "abide strictly by the specifications" (§7.7); audited 2026-12-10, `audit/round-2-reconcile.md`)   **Last verified against:** 5ad5a88d (the header; the body is e8e8c886's)
**Depends on:** 2026-12-04-tech-debt/08-device-sessions/A, 2026-12-04-tech-debt/03-input-mapper/P2, 2026-12-03-controls-map, 2026-12-03-dark-means-dark   **Supersedes:** none   **Related findings:** 13-features-registries #4 (F-5, built: `63d229e6`), ux-review 03-timeline-and-sync, ux-review 06-input-mapping IN-7 (§5 feature 5)

Paths are under `src/laser_show/` unless they start with `test/`, `docs/`, `.clj-kondo/` or `plans/`.

**Deleted once finished (2026-12-24):** `audit/00-overview.md`, `audit/01-phase-p1-midi-osc-ilda.md`, `audit/02-phase-p2-smpte-timecode.md`, `audit/03-phase-p3-dmx-artnet-sacn.md`, `audit/04-phase-p4-gdtf.md`, `audit/05-phase-p5-raster-ndi-citp.md`, `audit/round-2-reconcile.md`, `brief-audit.md`, `brief-wave1.md`, `review/wave1-dmx-codecs.md`, `review/wave1-ilda-export.md`, `review/wave1-p2-quality.md`, `review/wave1-p2-runtime.md`, `review/wave1-p2-specs.md`, `review/wave1-quality.md`, `review/wave1-rasterizer.md`. Read one with `git show 3feab830:plans/2026-12-09-protocols/<file>`.

## Start here
Wave 1 is built and on master (as-built/): P1 S8–S10 (`.ild` export), P2 S1–S9 and C1–C3 (the timecode hub, LTC, MIDI Clock, MMC), P3a-1–3 (the `dmx/` codecs, merge and edges) and P5a 1–3 (the rasterizer, which the tech-debt review then moved to `test/laser_show/test_support/rasterizer.clj` until P5b needs it: `plans/2026-12-13-tech-debt-review/00-overview.md` Q4). §1 shows which parts of **MIDI**, **OSC**, **ILDA** and **SMPTE** shipped before this plan, and which protocols are new: **Art-Net**, **DMX**, **sACN**, **CITP**, **NDI** and **GDTF** (the owner wrote "GTDF": `Q-PR-2`).

**Staged, not connected:** nothing in the app calls `dmx/` or the hub's Art-Net timecode (`input/timecode_hub.clj` `step-artnet`, `on-artnet-tc!`), and Settings' Art-Net timecode choice has no source behind it. `scripts/callgraph.edn`'s `:staged` names both, so `clj -M:callgraph dead` leaves out their 106 vars. The next protocols step connects them: P3a-4 (the `input.dmx-node` receive loop feeding the store), P3a-5 (its handlers and app hooks) and P3a-9 (`OpTimeCode` → `timecode-hub/on-artnet-tc!`), in `03-phase-p3-dmx-artnet-sacn.md` §8. The step that wires a `:staged` pattern's code deletes that pattern, and `dead` must then list none of its vars.

The work is five phases. They share transport, timecode, rasterizing and universe layers, and none of them changes the laser output contract (API 1, `Q-PR-1`):
- **P1** ([01](01-phase-p1-midi-osc-ilda.md)): **MIDI** and **OSC** feedback to controllers (pad LEDs, TouchOSC), OSC address patterns, and **ILDA** `.ild` export. Hardware ILDA DACs stay add-on jars (`Q-PR-5`).
- **P2** ([02](02-phase-p2-smpte-timecode.md)): every incoming clock: one timecode hub for **SMPTE** (MTC, shipped; **LTC** from an audio input, NEW; Art-Net timecode, fed by P3), plus **MIDI Clock** and **MMC** (tempo and transport from a DAW).
- **P3** ([03](03-phase-p3-dmx-artnet-sacn.md)): **DMX512** universes over **Art-Net 4** and **sACN (ANSI E1.31)**. **P3a** receive: a lighting console controls this app. **P3b**: a versioned DMX personality a desk patches. **P3c** send: this app drives DMX fixtures (safety-stage, `Q-PR-0-b`).
- **P4** ([04](04-phase-p4-gdtf.md)): **GDTF (DIN SPEC 15800)**: export a `.gdtf` of P3b's personality, import `.gdtf` profiles to patch P3c's fixtures.
- **P5** ([05](05-phase-p5-raster-ndi-citp.md)): one off-clock rasterizer (**P5a**) feeding **NDI®** video out (**P5b**) and **CITP** (PINF discovery, MSEX thumbnails and stream, **P5c**). NDI video *in* is a plan of its own (`Q-PR-5-a`).

**Order and what each phase needs first** (each row matches its file's **Depends on**):

| Phase / lane | Needs first | Why |
|---|---|---|
| P1 `p1-ilda-export` | nothing (S9 waits for `Q-PR-1-e`) | a pure encoder, a moved renderer and a file effect |
| P1 `p1-feedback` | controls-map; tech-debt/08 A (order only) | feedback reads the bindings and labels controls-map reshapes (`controls-map/00-plan.md:427` leaves feedback to this plan); MIDI outputs join `input/devices.clj`, which 08 A rebuilds |
| P2 `p2-smpte` | tech-debt/08 A (order only) | the LTC line is a new op on the same device worker |
| P3a | tech-debt/03 P2, tech-debt/08 A, dark-means-dark; P2 for step P3a-9 only | unbound DMX presses stop at 03 P2's `press-matters?`; the node sits on 08 A's `input.owner`; DMX's BLACKOUT rule (`Q-PR-7`) builds on dark-means-dark's decisions 4 and 5; P3a-9 calls P2's `timecode-hub/on-artnet-tc!` |
| P3b | P3a | the personality reads P3a's store keys |
| P3c | P3a, `Q-PR-0-b` | sends on the same sockets; safety-stage |
| P4 | P3 (export: P3b's channel table; import: P3c's fixtures) | |
| P5 | tech-debt/08 A (order only); P5c after P3b (order only) | P5 reads the published snapshot (`animation/show_time.clj:693`), not the streaming loop, so tech-debt/06 isn't needed; CITP's cue numbers are P3b's cue slot channel (`Q-PR-5-e`), with no shared code |

P2 doesn't wait for P3: its hub has an Art-Net source that P3's `OpTimeCode` reader feeds, and P2's tests feed it decoded fields by hand (§6, `Q-PR-2-b`).

Next is connecting the staged code (P3a-4, P3a-5, P3a-9, above), once tech-debt/08 A, tech-debt/03 P2 and dark-means-dark are in (the P3a row).

## Decisions for the owner

> **Tier-2 opening question (`planning-guide.md`):** *"Must files, add-ons or bridges made before this change still work?"*
> ★ **No** for saved shows and settings (the owner's answer on 2026-11-25, 2026-12-03 and 2026-12-04); nothing here needs a break anyway: every new saved key is additive (`[:config]` and `[:rig]` merge over their defaults, `state/persistent.clj:75`, `:84`). Add-on output jars and LSPS bridges live in other repos (`laser-show-pangolin-addon`, `laser-show-ildawave-addon` and others): `Q-PR-1` asks about them.

Every phase is Tier 2: P1, P3, P5 add wire formats (MIDI/OSC out, Art-Net, sACN, CITP, NDI), P1 and P4 file formats (`.ild`, `.gdtf`), P2 audio timecode; all add saved keys; P2, P3 and P5 add device lifecycles; P1 (S9), P3 and P4 touch the safety stage. Each phase's frozen contract (contract doc, pin committed first, version) is in its file.

This is the one list the owner answers: 31 decisions, deduplicated across the six files. Decisions that belong to one phase are summarised here with their ★; their context and full costs are in the phase file named. Cross-phase ones are written out here only.

**Retired ids** (merged, so a reply needn't name them): `Q-PR-1-b` → `Q-PR-0-c`; `Q-PR-3-c` → `Q-PR-7`; `Q-PR-3-d` → `Q-PR-0-b`; `Q-PR-3-f` → `Q-PR-0-a`; `Q-PR-3-i` → `Q-PR-1`; `Q-PR-4-b` → `Q-PR-0-b`; `Q-PR-5-d` → `Q-PR-0-a`.

### A. Safety stage (AGENTS.md § Safety Stage: each needs your yes; the commit that builds it carries `Safety-reviewed:`)

- **Q-PR-0-b — What may the app's outgoing DMX drive, and what is "dark" for a fixture?** *(blocks all of P3c, P4 steps 3–4)*
  Context: the safety zone clips the points this app sends its lasers (`backend/multi_engine.clj:119`, `guard-safety`). A DMX-controlled laser draws its own beams from channel values, so no safety zone of ours sees where its light goes; many DMX nodes and fixtures hold their last values when the signal stops (Art-Net 4, Data Merging); and on many fixtures DMX 0 on the shutter channel is *open* (a GDTF shutter's states are channel sets, GDTF Table 61).
  - **A ★** Non-laser fixtures (dimmers, LEDs, hazers), and on a laser (a DMX laser head, or an IDN projector's external shutter) only its blanking channels (shutter, dimmer). Every patched fixture holds a **confirmed dark state** `{channel-offset dmx-value}` (`:dark`, `:dark-confirmed?` in `[:rig :dmx-fixtures]`): typed by the operator in P3c, proposed from the GDTF profile in P4. The app sends it on BLACKOUT, streaming off, a stale snapshot, a send-loop throw and quit (03 §7.3.7), and sends nothing else until it is confirmed. A fixture marked as a laser head, or whose profile has a `Laser` geometry, gets its blanking channels only; positioning a DMX laser's beam waits for a plan of its own through the safety stage. *Cost:* a DMX-only laser can't be programmed from this app yet; one confirm step per fixture; a hardware check per fixture model.
  - **B** Any channel of any fixture, laser heads included, with an operator acknowledgement per head. *Cost:* light reaches places no safety zone checks, by design; a hardware check per head.
  - **C** As A, but "dark" is the attribute rule (`Dimmer`/`Shutter1` → 0), with no confirm step. *Cost:* BLACKOUT lets light out of any fixture whose closed shutter isn't 0.
  - (No DMX out at all is `Q-PR-3` B.)

- **Q-PR-7 — What may a console's DMX, OSC or MIDI do to BLACKOUT?** *(blocks P3a-5, P3b-3)*
  Context: BLACKOUT is `[:vibe-runtime :blackout?]` (`state/domains.clj:122`), set by `:vibe/press :role :blackout` (`vibes/engine.clj:396-413`) from a pad or a learned binding `{:type :vibe :role :blackout}` (`events/handlers/triggers.clj:171`). Today a cue trigger from any source during BLACKOUT lights the lasers again (`:grid/trigger-cell`, `events/handlers/grid.clj:52-69`, never reads it; `activate-cue` sets `:playing? true`, `animation/cue_timing.clj:337`); dark-means-dark plans that nothing lights during BLACKOUT (its decision 4) and that a 1 s hold brings the light back (its decision 5). A console repeats its last values up to 44 times a second, so a DMX channel left up is a hold. Whatever comes in, a laser's points still end in the safety zone and the sanitizer (`backend/streaming_engine.clj:371`): not asked here.
  - **A ★** DMX (sACN, Art-Net) can turn BLACKOUT **on**, never off: its press never counts as the restore hold. MIDI and OSC follow dark-means-dark's rule, as keys do. A DMX cue select or press follows the same rule as every other source (under dark-means-dark's decision 4, a cue start during BLACKOUT joins the held cues). A personality's Master only scales down (≤ 1.0). *Cost:* the operator brings the light back on the laptop or a MIDI/OSC pad.
  - **B** As A, but DMX's hold can also bring the light back. *Cost:* a console that crashes or reloads a show with that channel up relights the lasers.
  - **C** As A, but DMX cue selects and presses are dropped while BLACKOUT is on. *Cost:* the one source that behaves differently; the desk operator sees nothing happen and doesn't know why.

- **Q-PR-3-g — What happens when a console's data stops?** *(blocks P3a-4)*
  Context: sACN declares a source lost after 2.5 s of silence or on Stream_Terminated (ANSI E1.31-2018 §6.7.1, Appendix A); P3 uses the same 2.5 s for Art-Net. An unplugged MIDI controller today leaves its values in the input store (`input/store.clj` has no per-source clear).
  - **A ★** Dark: every held press from that universe is released (`:trigger/retire`), and every input-store value it wrote goes to 0.0 in one swap, so a fader, a `:dmx` modulator or the personality's Enable/Master driven from it goes dark; Settings says "No data from <source> since hh:mm:ss". *Cost:* a pulled cable dims the show, and a position bound to it jumps to its minimum while dark.
  - **B** Hold: presses released, values kept, as DMX gear and MIDI unplug do. *Cost:* a failure keeps light up, against AGENTS.md's "a failure goes dark".

- **Q-PR-1-e — What does Export .ild write?** *(blocks P1 S9–S10)* An `.ild` file carries no safety zone. ★ **A** one laser's frames as it is sent them (calibration, safety zone, sanitizer applied; makes `multi-engine/projector-frame` public, a safety-stage file) · B the cue as drawn, before the safety zone · C the operator picks. Detail: [01 § Decisions](01-phase-p1-midi-osc-ilda.md).

### B. Outside APIs, file formats and licences

- **Q-PR-1 — Keep existing API-1 add-on jars and LSPS v1 bridges working?** *(blocks P3, P5)*
  Context: Art-Net, DMX, sACN, NDI and CITP don't need a change to the per-projector `[x y r g b]` driver contract (`output/api.clj`, `docs/OUTPUT_DRIVERS.md` C-1…C-12) unless DMX or video go into it.
  - **A ★** Keep `output.api` (`api-version` 1) and LSPS v1 as they are; DMX/Art-Net/sACN, CITP and NDI run as services of their own beside `backend/output_runtime.clj` and `input/devices.clj`; a USB-DMX interface (Enttec and the like) is reached through an Art-Net or sACN node, with no DMX add-on kind. *Cost:* one more settings and status surface; nothing breaks.
  - **B** `api-version` 2 with DMX and raster frame kinds in `backend/streaming_engine.clj` (and a USB-DMX add-on kind). *Cost:* every add-on jar needs a rebuild, and non-laser data runs through the stage that ends in the safety zone and the sanitizer (`streaming_engine.clj:371`).

- **Q-PR-2 — Is "GTDF" GDTF (DIN SPEC 15800:2022-02, GDTF 1.2), and which way?** *(blocks P4)*
  Context: GDTF is the lighting world's fixture description, a `.gdtf` zip holding `description.xml`. No format is named GTDF, and GDTF is not ANSI E1.73 (that is ESTA's Uniform Device Representation).
  - **A ★** Both ways: **export** a `.gdtf` of P3b's personality so grandMA3 or ChamSys MagicQ patch this app in one step, and **import** `.gdtf` files to patch P3c's fixtures. *Cost:* two mappers over one GDTF model.
  - **B** Export only. *Cost:* P3c's fixtures are patched by channel number.
  - **C** Import only. *Cost:* a lighting tech builds this app's profile by hand on the desk.
  - **D** No GDTF in this roadmap.

- **Q-PR-5 — Hardware ILDA DACs:** *(scopes P1)*
  Context: `.ild` import ships; EtherDream, Helios, LaserCube or a DB-25 ILDA interface would each need a driver. The frame cut to a DAC's `:max-points-per-frame` is built (F-5, `63d229e6`: `output/driver.clj:228` `frame-limit`, `output/api.clj:82` `cut-frame`, contract C-12), and the owner's `laser-show-pangolin-addon` (FB3 over libusb, FB4 over TCP) and `laser-show-ildawave-addon` already show the add-on model.
  - **A ★** They stay add-on jars on API 1 (`output/addons.clj`, `docs/OUTPUT_DRIVERS.md`); core adds `.ild` export only. *Cost:* the user drops a `.jar` into the add-ons folder; no `libusb` in core.
  - **B** EtherDream and Helios drivers in core `src/`. *Cost:* core releases and CI carry vendor SDKs and USB natives.

- **Q-PR-6 — NDI: how the library loads (P5b):** *(blocks P5b)*
  Context: NDI needs the vendor's `libndi` runtime (Vizrt NDI AB, closed source; no pure-Java NDI). NDI's docs describe loading it dynamically and allow open-source projects the SDK headers under MIT ([Software Distribution](https://docs.ndi.video/all/developing-with-ndi/sdk/software-distribution), [Dynamic Loading](https://docs.ndi.video/all/developing-with-ndi/sdk/dynamic-loading-of-ndi-libraries)). The GPL question is `Q-PR-5-b`; video in is `Q-PR-5-a`.
  - **A ★** Load an installed NDI Runtime through JDK 25's `java.lang.foreign` (the app already runs with `--enable-native-access=ALL-UNNAMED`, `deps.edn:40`, `.github/workflows/release.yml:201`). Without it Settings says "NDI Runtime not found" and links the vendor's download. *Cost:* an FFM binding of our own (size *unverified*), and NDI's naming and trademark terms in Settings and the About box.
  - **B** Bundle the NDI runtime in the installer. *Cost:* the app's licence must carry the NDI SDK EULA's terms, and the bundled runtime must be kept current (Software Distribution page).

- **Q-PR-5-b — A GPLv3 linking exception for the NDI runtime?** *(blocks P5b)* The app is GPLv3 and libndi is closed. ★ **A** add a GPLv3 § 7 additional permission naming the NDI runtime to `LICENSE` and the README before NDI code lands · B ship without one (redistributors may be in breach) · C no NDI, CITP only. Detail: [05 § Decisions](05-phase-p5-raster-ndi-citp.md).
- **Q-PR-3-e — Apply for an Art-Net OEM code?** *(blocks P3a-6's release, not its code)* ★ **A** the owner applies at art-net.org.uk (free) before P3a ships; a placeholder until then; the About text carries "Art-Net™ Designed by and Copyright Artistic Licence" · B ship without one. Detail: [03 § Decisions](03-phase-p3-dmx-artnet-sacn.md).
- **Q-PR-4-c — Vendor the GDTF 1.2 XSD (no declared licence) as an outside oracle?** *(blocks P4 step 5's test)* ★ **A** yes, pinned in `test-resources/gdtf-reference/` under `Oracle-change:` · B round trip plus a manual import into grandMA3 onPC / MagicQ PC. Detail: [04 § Decisions](04-phase-p4-gdtf.md).
- **Q-PR-1-f — Which ILDA formats does export write?** *(blocks P1 S8)* ★ **A** Format 5 by default, Format 1 with a Format 2 palette as an option · B Format 5 only · C also 3D Formats 4 and 0. Detail: [01 § Decisions](01-phase-p1-midi-osc-ilda.md).

### C. Saved-file shape

- **Q-PR-0-a — Where are a machine's device choices saved?** *(blocks P2 S2, P3a-5, P3c-3, P5b step 5)*
  Context: the audio input LTC listens on (P2), the network interface Art-Net, sACN and CITP use (P3, P5) and the NDI source name (P5) differ between computers, and sACN wants one source id (CID) per machine for its lifetime (E1.31 §5.6). Today the MIDI inputs, the OSC port and the CDJ switch are saved with the show as prefs, saved but not undoable (`[:config]`, `state/domains.clj:285-289`; `prefs-config-keys`, `state/history.clj:63-65`), and kept out of the default show (`machine-config-keys`, `state/persistent.clj:445-446`); the projectors are saved with the rig (`state/rig_file.clj:24-28`).
  - **A ★** With the show, as MIDI's `:devices` are: `[:config :timecode]`, `[:config :dmx]` and `[:config :media]` join `prefs-config-keys` and `machine-config-keys`, and a show opened on a computer without the device reports "not found". The sACN CID is derived, never saved: `java.util.UUID/nameUUIDFromBytes` of the bound interface's MAC and `"laser-show"`. *Cost:* a touring show opened on a new laptop needs its devices picked again; a new network card gives a new CID.
  - **B** With the rig (`[:rig …]` in `rig.edn`), the machine's file, and a CID generated once and saved there. *Cost:* two homes for input settings (MIDI and OSC stay with the show), and `[:rig]` is undoable (`state/history.clj:181-188`), so a device pick becomes an undo step and undo can restore an old CID.

- **Q-PR-2-a — What does a show's "Sync: TC" mean once there are three timecode sources?** *(blocks P2 S2, S5)* ★ **A** keep the saved `:timeline/chase :mtc`, read as "follows the source picked in Settings"; only words change · B rename to `:timecode` with a migration (~20 files) · C a source per show. Detail: [02 § 0](02-phase-p2-smpte-timecode.md).
- **Q-PR-4-a — Where is an imported GDTF profile kept?** *(blocks P4 steps 2, 4)* ★ **A** only the parsed profile, as EDN in the rig at `[:rig :dmx-profiles <sha>]` · B the `.gdtf` bytes too, content-addressed beside `rig.edn` and in the show zip. Detail: [04 § Decisions](04-phase-p4-gdtf.md).

### D. Behaviour and scope

- **Q-PR-0-c — Who sets the tempo, and may MIDI Clock and MMC drive the transport?** *(blocks P2 C2–C3)*
  Context: the BPM comes from the BPM field, tap tempo and Ableton Link, and the first two do nothing while Link sync is on (`events/handlers/timing.clj:49-65`, `:103-123`). A DAW or drum machine sends MIDI Clock (24 pulses a beat, `0xF8`), Start/Continue/Stop (`0xFA`/`0xFB`/`0xFC`) and MMC (`F0 7F <dev> 06 <cmd> F7`); today all are dropped (`input/midi.clj:66-110`).
  - **A ★** Three switches in Settings' EXTERNAL SYNC (`views/tabs/settings.clj:45-52`), all off by default. **Follow MIDI Clock** sets the BPM (the mean of the last 24 intervals, rounded to 0.1 BPM); it and Link sync exclude each other (turning one on turns the other off), and while it is on the BPM field and tap do nothing, as under Link. **MIDI Clock transport**: Start and Continue play (Start also aligns the beat), Stop stops. **MMC**: Play, Stop and Pause do the same. Song Position Pointer and MMC Locate are ignored. *Cost:* three switches.
  - **B** Tempo only, no transport. *Cost:* a DAW's Play doesn't start the show.
  - **C** The newest tempo source wins. *Cost:* the BPM jumps when a second device starts.
  - **D** A, and Song Position Pointer and MMC Locate also move a playing timeline show through P2's hub. *Cost:* much harder to test.

- **Q-PR-3 — Which DMX direction, and how much?** *(blocks P3, P4)*
  Context: "controlling lasers over DMX" can mean a console drives this app (cues, intensity, X/Y, size, rotation, colour), or this app drives DMX fixtures.
  - **A ★** **P3a** console → app first (Art-Net and sACN channels learnable in `trigger-map` and `macro-map`, and a `:dmx` modulator), **P3b** a versioned personality a desk patches, then **P3c** app → fixtures (bounded by `Q-PR-0-b`), all on one packet layer. *Cost:* three sub-phases.
  - **B** P3a and P3b only. *Cost:* no DMX out; P4 is export only.

- **Q-PR-4 — How does LTC come in (P2)?** *(blocks P2)*
  Context: the app has 24, 25, 29.97 DF and 30 fps timecode maths (`timeline/timecode.clj:9-92`) and MTC (`input/mtc.clj`), but no LTC, the timecode a sound desk sends as audio.
  - **A ★** A pure Java decoder of LTC's bi-phase mark audio (SMPTE ST 12-1) read through `javax.sound.sampled.TargetDataLine`. *Cost:* Settings gets an audio input selector and a level readout; the packaged macOS app needs the microphone usage description (jpackage adds it since JDK 17.0.2, [JDK-8272639](https://bugs.openjdk.org/browse/JDK-8272639)), a check for `plans/2026-11-25-manual-checks.md`.
  - **B** Bundle `libltc` natives per OS. *Cost:* native builds for macOS arm64/x64, Windows and Linux.

- **Q-PR-1-a — Which controller gets which light?** *(blocks P1 S4, S5)* ★ **A** the operator ticks MIDI outputs; every ticked output gets feedback, two levels (playing 127, else 0) · B A plus controller templates with IN-7's full light language · C pair outputs with inputs by name. Detail: [01](01-phase-p1-midi-osc-ilda.md).
- **Q-PR-1-c — What does an OSC address pattern mean?** *(blocks P1 S6)* ★ **A** OSC 1.0's meaning: wildcards in the incoming message match the mapped addresses · B wildcards in the app's mappings · C both. Detail: [01](01-phase-p1-midi-osc-ilda.md).
- **Q-PR-1-d — Where does OSC feedback go?** *(blocks P1 S7)* ★ **A** to the last sender's host at a set port, or a typed host · B a fixed host and port only. Detail: [01](01-phase-p1-midi-osc-ilda.md).
- **Q-PR-2-b — Who opens UDP 6454 for Art-Net timecode?** *(blocks P2 S7)* ★ **A** P3's node (the one 6454 socket) decodes ArtTimeCode and calls P2's `timecode-hub/on-artnet-tc!`; Settings shows Art-Net once P3 lands · B P2 opens its own receiver now. Detail: [02 § 0](02-phase-p2-smpte-timecode.md).
- **Q-PR-2-c — Can the app pick the timecode source by itself?** *(blocks P2 S2)* ★ **A** no, one source picked in Settings · B "Auto". Detail: [02 § 0](02-phase-p2-smpte-timecode.md).
- **Q-PR-2-d — Timecode offset and freewheel ranges?** *(blocks P2 S2, S6)* ★ **A** offset −500…500 ms (+ runs the show earlier, as the CDJ latency), freewheel 0.5…5 s · B offset in frames. Detail: [02 § 0](02-phase-p2-smpte-timecode.md).
- **Q-PR-2-e — Which MIDI input feeds MTC?** *(blocks P2 S6)* ★ **A** a choice, "Any input" by default · B leave as is. Detail: [02 § 0](02-phase-p2-smpte-timecode.md).
- **Q-PR-3-a — Where does the DMX code live?** *(blocks P3a-1)* ★ **A** a pure `dmx/` dir (codecs, merge, edges, personality, fixture frames) and one socket owner `input.dmx-node` · B everything in `input/`. Detail: [03](03-phase-p3-dmx-artnet-sacn.md).
- **Q-PR-3-b — Which DMX channels can be presses?** *(blocks P3a-5)* ★ **A** every listened channel, by hysteresis edge · B a range set in Settings. Detail: [03](03-phase-p3-dmx-artnet-sacn.md).
- **Q-PR-3-h — What does one personality control?** *(blocks P3b)* ★ **A** one for the whole show, like the Master fader · B one per zone group (needs zone-targeted effect cells first). Detail: [03](03-phase-p3-dmx-artnet-sacn.md).
- **Q-PR-5-a — Video in (an NDI source drawn as laser)?** *(blocks nothing under A)* ★ **A** its own plan, after P5b · B colour sampling only · C sampling and outline tracing in P5. Detail: [05](05-phase-p5-raster-ndi-citp.md).
- **Q-PR-5-c — What does an NDI or CITP stream show?** *(blocks P5b step 5, P5c step 11)* ★ **A** what the preview cells show (before calibration and the safety zone) · B what each laser was last sent. Detail: [05](05-phase-p5-raster-ndi-citp.md).
- **Q-PR-5-e — Which cues a desk sees over CITP, and their numbers?** *(blocks P5c step 10)* ★ **A** one MSEX library of the grid's cells, numbered row-major from 1 as P3b's cue slot channel · B the grid and the Shows library. Detail: [05](05-phase-p5-raster-ndi-citp.md).

**Answered 2026-12-12:** the owner took every ★ ("i trust your recommendations"), the four safety-stage ones included, so each commit that builds `Q-PR-0-b`, `Q-PR-7`, `Q-PR-3-g` or `Q-PR-1-e` carries `Safety-reviewed: owner took Q-PR-… ★ 2026-12-12`. The owner added one rule for everything new: abide strictly by the specifications (§7.7).

**Answered 2026-12-12, round 2** (questions the wave-1 lanes raised; the owner: "go with all your recommendations"):
- **Q-PR-3-j — Art-Net data-loss timeout:** 10 s, Art-Net 4's own source timeout for merging (an unchanging Art-Net source may re-send only every 4 s, so 2.5 s would flap dark); sACN keeps E1.31's 2.5 s. Amends `Q-PR-3-g`'s timing only (still dark on loss); its commit carries `Safety-reviewed: owner took Q-PR-3-j 2026-12-12`.
- **Q-PR-3-k — Art-Net Port-Address 0:** accepted on receive (the spec calls it deprecated, not invalid; desks default to it), never sent; written in `docs/DMX_ARTNET_SACN.md`.
- **Q-PR-3-l — E1.31 edition:** build on ANSI E1.31-2018; check 2025 when someone with a TSP sign-in fetches it (P3a-4 lists it; not a blocker).
- **Q-PR-2-f — MMC device ID:** the app answers the all-call ID 7F by default, plus an optional device ID (0–7E) in Settings; any other ID is ignored (MIDI 1.0 MMC).
- **Q-PR-2-g — LTC timing tolerance:** the spec's 1 % binds the source; the decoder stays looser so a sound card's resampling loses no frames, written in P2's as-built note and the decoder's docstring.
- **Q-PR-2-h — Art-Net timecode:** a packet carries the current frame (one locates, two consecutive play).
- **Prerequisites:** controls-map and dark-means-dark, all ★ (their Status headers); tech-debt/08 and 03 were answered 2026-12-12 (tech-debt overview).

---

## 1. Current behaviour (`file:line` at `e8e8c886`)

Already shipped and not in this plan's scope: **IDN**, ILDA's own network protocol (`idn/`), **LSPS** (`output/lsps.clj`), **Ableton Link** (`input/link.clj`) and **Pro DJ Link** (`input/djlink.clj`).

| Protocol | Status | What exists | Gaps |
|---|---|---|---|
| **MIDI** | **Input only** | `input/midi.clj:66-80` (`overtone/midi-clj` 0.5.0, `deps.edn:18`): Note On/Off, CC, Program Change; CC 120/123 let go of held keys (`events/handlers/input_mapper.clj:55-70`); MTC quarter-frames and full-frame SysEx go to `input/mtc.clj` (`midi.clj:103-104`, `:112-122`); saved per show in `[:config :midi]` (`state/domains.clj:287`, applied by `:input/sync`, `events/handlers/input.clj:263`). | No MIDI out or feedback (pad LEDs, motor faders; IN-7, `ux-review/06-input-mapping.md:132`, `:299`). MIDI Clock and Start/Continue/Stop meet the channel filter and are dropped (midi-clj gives them channels 8–12, `create-midi-handler`, `midi.clj:82-110`); MMC SysEx is dropped (`:112-122`). No MIDI Show Control. |
| **OSC** | **Input only** | `input/osc.clj` (`overtone/osc-clj` 0.9.0, `deps.edn:19`): one UDP server, exact lookup in `:address-mappings` (`osc.clj:78`), TouchOSC defaults (`:16-54`), an unmapped address becomes a trigger named by its address (`:104-108`), non-finite numbers dropped (`:63-65`, `:119`); saved in `[:config :osc]` (`domains.clj:285`). | No OSC out; incoming address patterns (`*`, `?`, `[…]`, `{…}`) are looked up as literal strings; no OSCQuery. |
| **ILDA** | **`.ild` import only** | `animation/ilda.clj:29` (record sizes for formats 0, 1, 2, 4, 5), `standard-palette` (`:44`), `index` (`:110`), `decode-frame` (`:165`); files kept by SHA-256 (`animation/ilda_store.clj`, `state/ilda_files.clj`), embedded in the show zip as `ilda/<sha>.ild` (`ilda_files.clj:77-96`); the reader is pinned by outside files (`test-resources/ilda-files/SOURCES.md`, `laser-show.animation.ilda-oracle-test`). | No `.ild` export; the only offline render is test support (`test/laser_show/test_support/contact_sheet.clj:257-293`). DB-25 "ILDA" needs a DAC: `Q-PR-5`. |
| **SMPTE** | **MTC only** | `timeline/timecode.clj:9-92` (24, 25, 29.97 DF, 30 fps; `{:h :m :s :f :drop?}`), `input/mtc.clj:142-166` (`position`: `{:state :seconds :fps :tc}`, freewheel 500 ms because `current` passes no option, `:200-203`), `services/show_clock.clj:244-249` (`(mtc/current)` into `chase-inputs`), `animation/show_time.clj:305-334` (`chase`), `timeline/playback.clj:87-92` (`chases?`, `#{:mtc :djlink}`), status at `[:backend :input :mtc]` (`domains.clj:547`, `show_time.clj:109`, `subs.clj:317-321`). | No LTC, no Art-Net timecode, no offset, no freewheel setting, no source choice (`ux-review/03-timeline-and-sync.md`). |
| **DMX** | **None** | `idn/hello.clj:262` names IDN's DMX512 service type (`0x05`), and `filter-laser-services` (`:373-388`) drops it. | No universe model, no DMX in or out. |
| **Art-Net** | **None** | nothing in `deps.edn`, `src/` or other plans | No UDP 6454 node: `OpPoll` 0x2000, `OpPollReply` 0x2100, `OpDmx` 0x5000, `OpSync` 0x5200, `OpTimeCode` 0x9700, `OpTrigger` 0x9900 (Art-Net 4, protocol version 14, [art-net.pdf](https://art-net.org.uk/downloads/art-net.pdf)). |
| **sACN** | **None** | nothing | No ANSI E1.31 UDP 5568 receiver or source (multicast `239.255.<hi>.<lo>` of the universe, E1.31-2018 §9.3.1), no priority merge, no source-loss handling (§6.7.1). |
| **CITP** | **None** | nothing | No PINF `PLoc` discovery on UDP multicast `239.224.0.180:4809` (and the legacy `224.0.0.180:4809`, kept during the 2014 move), no TCP peer link, no MSEX thumbnails or streams ([docs.rs citp PINF](https://docs.rs/citp/latest/citp/protocol/pinf/index.html), [MA: Using CITP](https://help.malighting.com/grandMA2/en/help/key_network_citp.html)). |
| **NDI** | **None** | nothing | No `libndi` binding, no video out. |
| **GDTF** | **None** | nothing (`rg -i "gdtf\|mvr" src test deps.edn`) | No `.gdtf` reader or writer, no DMX patch. |

## 2. Root cause & architectural constraints

1. **The output contract carries points only.** `backend/streaming_engine.clj:371` cleans and cuts each frame (`frame-rules/sanitize-frame`, to `driver/frame-limit`, `output/driver.clj:228`, C-12) before `:send-frame!`; drivers see no app state (C-6) and have no universe, fixture or pixel concept (`docs/OUTPUT_DRIVERS.md:140-151`).
2. **Input runs one way.** A device thread calls `router/dispatch!` (`input/router.clj:66`); the input mapper writes continuous values to `input/store` (`store.clj:15-20`, one `swap!` per key) or queues trigger events. Nothing sends `:playback`, the faders or `[:timing :bpm]` back to a device. The path is already source-generic: a source other than MIDI and OSC gets store key `[source channel control]` (`input_mapper.clj:44`) and trigger key `{:source :id}` (`triggers/bindings.clj:19-21`).
3. **The show clock reads one timecode by name.** `chase` takes a source-free `{:state :seconds}` position (`timeline/playback.clj:164-187`), but `show_clock/tick!` reads only `(mtc/current)` for it (`show_clock.clj:244-249`), and its status path and sub are MTC's.
4. **No rasterizer off the UI.** `services/frame_service.clj:598` builds vector preview data for the JavaFX canvas only; the only Java2D drawer is test support (`contact_sheet.clj:35-71`). CITP and NDI need pixels made away from the 60 Hz show clock (`show_clock.clj:77`).
5. **The lint groups don't know the new directories.** kondo's `core-code`, `pure-code`, `handler-free` and `device-io` groups (`.clj-kondo/config.edn:142-156`) list today's directories and device namespaces by name; new `dmx/`, `citp/`, `ndi/` directories and new device namespaces fall outside every ban until each phase adds them.

## 3. Reuse / extend

| Existing thing (`file:line`) | How it's reused |
|---|---|
| `input/devices.clj:155-218` (`perform`, `submit!`, `release!`), `events/core.clj:464-467` (`device-request`); `input.owner` (NEW in tech-debt/08 A); `common/worker.clj:17-30`, `common/timing.clj:23` (`park-until`) | MIDI outputs, the OSC client (P1) and the LTC line (P2) are ops on the devices worker; the DMX node (P3), NDI and CITP owners (P5) follow `input/djlink.clj:495-542`'s owner shape; every thread parks on `park-until`, never `Thread/sleep`. |
| `input/events.clj:7-70`, `input/router.clj:66`, `input/store.clj:15`, `input/learn.clj:54-78` | DMX values become `control-change` and `trigger` events through `router/dispatch!`; faders and learn work unchanged. |
| `input/mtc.clj:189-197` (a lock-free decoder on the receiver thread), `services/show_clock.clj:162-185` (`status-step`) | The pattern for the MIDI Clock decoder and the timecode hub: read once a tick, reported only on change, no event per byte. |
| `timeline/timecode.clj:9-92`, `input/mtc.clj:142-185` (`position`, `status`, `mirror-status`), `timeline/playback.clj:164-187` | MTC, LTC and Art-Net timecode share one position model in the hub (P2 S1). |
| `animation/modulator_evaluators.clj:149-166`, `animation/modulators.clj:285-305` | The pattern for P3's `:dmx` modulator. |
| `animation/ilda.clj:23-48`, `:fx/show-file-chooser` (`events/core.clj:642`), `:ilda/read` (`:679-684`, `:970`) | `.ild` export's offsets and palette; the chooser → future effect → result chain for `.ild` export and `.gdtf` import/export. |
| `test/laser_show/test_support/contact_sheet.clj:35-71` (drawer), `:257-293` (`cue-ticks`) | Move into `src/`: the drawer as P5a's `services.rasterizer`, `cue-ticks` as P1's `services.offline-render`, which P5c's thumbnails reuse. |
| `rekordbox/xml.clj:39-48`, `:104-127`; `state/serialization.clj:148-165` (`member-bytes`); `state/ilda_files.clj:45-59` | P4's hardened XML reader (moved to `common/xml.clj`), bounded zip read and file-reader shape. |
| `backend/multi_engine.clj:119` (`guard-safety`), `vibes/engine.clj:396-413` (`toggle-blackout`), `events/show_lock.clj:34-69` | Every laser point still ends in the safety zone; BLACKOUT stays one state key; the show lock refuses rig edits by event key. |
| `animation/show_time.clj:682-696` (`publish!`, `latest`), `:710` (`stale?`), `:763` (`frame-signal`) | The feedback thread (P1), DMX send loop (P3c), NDI and CITP (P5) read the published snapshot, never the show clock's thread. |
| `views/tabs/settings.clj:45-52` (EXTERNAL SYNC), `state/domains.clj:270` (`config`), `:521` (`backend`), `:475-486` (`rig`) | New settings sections; new keys in the existing domains. |

## 4. Changes per namespace (index)

Each phase file has its namespaces, EDN shapes and call paths; this index matches their §4 and §10. Every phase also, in its first commit:
- adds its new directories and device namespaces to `.clj-kondo/config.edn`'s groups (`:142-156`) so the dependency bans hold from the start: P1 `services\.(feedback|offline-render)` → `device-io`; P2 `input\.(ltc|timecode-hub|midi-clock)` → `device-io`; P3 `dmx` → `core-code`, `pure-code`, `handler-free`, and `input\.dmx-node` → `device-io`; P5 `citp`, `ndi` → `core-code`, and `ndi\.(ffi|service)`, `citp\.server` → `device-io`;
- lists, as a build-time step for the integrator, its rows in AGENTS.md's directory table and type-hint list (P3 `dmx/`; P5 `citp/`, `ndi/`), its Outside Oracles entries (P4 `test-resources/gdtf-reference/`, P5 `test-resources/citp-reference/`) and its rows in `plans/2026-11-25-manual-checks.md`;
- keeps per-tick and per-packet code type-hinted and under the reflection baseline.

- **P1** ([01](01-phase-p1-midi-osc-ilda.md)): `input/midi.clj` (outputs), `input/osc.clj` (patterns, client), `input/devices.clj` (outputs, OSC client, `send-feedback!`), `triggers/feedback.clj` (**NEW**, pure), `services/feedback.clj` (**NEW**, the 30 Hz feedback thread), `services/offline_render.clj` (**NEW**, moved from the contact sheet), `backend/multi_engine.clj` (`projector-frame` public, `Q-PR-1-e`), `animation/ilda.clj` (`encode`), `events/handlers/ilda.clj`, `events/handlers/input.clj`, `events/handlers/triggers.clj` (`still-holds?`'s check moves to `triggers/`), `views/components/midi_settings.clj`, `osc_settings.clj`, `views/dialogs/ilda_export.clj` (**NEW**).
- **P2** ([02](02-phase-p2-smpte-timecode.md)): `input/timecode_hub.clj` (**NEW**), `input/ltc.clj` (**NEW**), `input/midi_clock.clj` (**NEW**), `input/mtc.clj`, `input/midi.clj` (system real-time, MMC, MTC input), `input/devices.clj` (LTC ops), `services/show_clock.clj`, `animation/show_time.clj`, `events/handlers/timecode.clj` (**NEW**), `events/handlers/timing.clj`, `subs.clj`, `views/components/timecode_settings.clj` (**NEW**), `views/components/midi_clock_settings.clj` (**NEW**).
- **P3** ([03](03-phase-p3-dmx-artnet-sacn.md)): `dmx/artnet.clj`, `dmx/sacn.clj`, `dmx/merge.clj`, `dmx/edges.clj`, `dmx/personality.clj`, `dmx/fixtures.clj` (all **NEW**, pure), `input/dmx_node.clj` (**NEW**, the only socket owner), `input/store.clj` (**NEW** `set-continuous-values!`), the `:dmx` modulator in `animation/modulator_evaluators.clj` and `modulators.clj`, `events/handlers/triggers.clj` (`vibe-event` passes the input's source) and `vibes/engine.clj` (a DMX hold never restores BLACKOUT, `Q-PR-7`), `events/show_lock.clj` (fixture edits), `events/handlers/dmx.clj` (**NEW**), `views/components/dmx_settings.clj` (**NEW**), `docs/DMX_PERSONALITY.md` (**NEW**).
- **P4** ([04](04-phase-p4-gdtf.md)): `common/xml.clj` (**NEW**, moved from `rekordbox/xml.clj`), `dmx/gdtf.clj` and `dmx/gdtf_export.clj` (**NEW**, pure), `state/gdtf_files.clj` (**NEW**, the file reader, beside `state/ilda_files.clj`), `events/handlers/dmx.clj` (P3's, extended), `events/show_lock.clj`, `views/dialogs/dmx_patch.clj` (**NEW**).
- **P5** ([05](05-phase-p5-raster-ndi-citp.md)): `services/rasterizer.clj` (**NEW**), `ndi/ffi.clj`, `ndi/service.clj`, `citp/codec.clj`, `citp/library.clj`, `citp/server.clj` (all **NEW**), `events/handlers/media.clj` (**NEW**), `views/components/ndi_settings.clj`, `citp_settings.clj` (**NEW**), `views/dialogs/about.clj`.

## 5. State placement (summary)

| Key / path | Lives in | Written by | Undo/dirty? |
|---|---|---|---|
| `[:config :midi :outputs]` (P1); `:clock-follow?`, `:clock-transport?`, `:mmc?` (P2) | Show prefs (`[:midi]` is in `prefs-config-keys`, `state/history.clj:63-65`) | `events/handlers/input.clj` (P1), `events/handlers/timing.clj` (P2) | Saved, dirty, not undoable |
| `[:config :osc :feedback]` (P1) | Show prefs | `events/handlers/input.clj` | Saved, dirty, not undoable |
| `[:config :timecode]` (P2) | Show prefs: `:timecode` joins `prefs-config-keys` and `machine-config-keys` (`Q-PR-0-a`) | `events/handlers/timecode.clj` | Saved, dirty, not undoable |
| `[:config :dmx]` (P3) | Show prefs: `:dmx` joins both lists (`Q-PR-0-a`) | `events/handlers/dmx.clj` | Saved, dirty, not undoable |
| `[:config :dmx-personality]` (P3b) | Show content | `events/handlers/dmx.clj` | Saved, undoable |
| `[:config :media :ndi]`, `[:config :media :citp]` (P5) | Show prefs: `:media` joins both lists (`Q-PR-0-a`) | `events/handlers/media.clj` | Saved, dirty, not undoable |
| `[:rig :dmx-fixtures]` (P3c; P4 adds `:profile-id`, `:mode`), with each fixture's `:dark` and `:dark-confirmed?` (`Q-PR-0-b`) | The rig: already saved in `rig.edn` and the show zip's copy, undone and rig-owned through `[:rig]` (`state/rig_file.clj:24-28`, `state/persistent.clj:84`, `state/history.clj:181-188`); only the `rig` defstate (`state/domains.clj:475-486`) gains the key | `events/handlers/dmx.clj` | Saved (rig autosave), undoable, never marks the show unsaved |
| `[:rig :dmx-profiles <sha>]` (P4) | The rig, as above (parsed EDN only, `Q-PR-4-a`) | `events/handlers/dmx.clj` | As above |
| `[:backend :timecode]` (P2) | Session; replaces `[:backend :input :mtc]` (`domains.clj:547`): one readout, moved, with `:source` and the LTC `:level` | `:show-clock/status` (`timing.clj:214-218`, via `show-time/status-paths`) | Never saved |
| `[:backend :input :midi :clock]` (P2), `[:backend :input :ltc]` (P2), `[:backend :input :midi :available-outputs]`, `:connected-outputs`, `[:backend :input :osc :feedback-target]` (P1) | Session (`domains.clj:536-547`) | the show clock's status; the devices worker's results | Never saved |
| `[:backend :dmx]` (P3), `[:backend :ndi]`, `[:backend :citp]` (P5) | Session (`domains.clj:521`) | each service's result and status events | Never saved |
| `[:ui :dialogs :dmx-patch]` (P4) | UI state (`domains.clj:168`) | `events/handlers/dmx.clj` | Never saved |
| MIDI Clock and LTC decoders, the hub's Art-Net decoder, feedback last-sent, DMX node registry, CITP peers, NDI handles | Runtime atoms in their device namespaces | their worker threads | Never saved |

Every new saved number goes into `laser-show.services.open-sweep-test`'s fixture. Additions need no migration (`[:config]` and `[:rig]` merge over their defaults, `persistent.clj:75`, `:84`); a renamed or reshaped key does (`Q-PR-2-a` B would). `[:rig]` is part of the routing cache's key (`routing/rig.clj:359-370`, `:528-543`), so a fixture edit recomputes the routing once: edit time only.

## 6. Events and effects (summary)

Handlers stay pure and return registered effects (`events/core.clj:857`, `effects`; the map at `:939-981`). Events route by their keyword's namespace (`events/handlers.clj:51-97`): P2 adds a `"timecode"` route, P3 `"dmx"`, P5 `"media"`, `"ndi"` and `"citp"`. New effects per phase:
- **P1:** `:input/midi-output-connect`, `:input/midi-output-disconnect`, `:input/osc-feedback` (each a `device-request`), `:ilda/write`. Feedback sends are neither events nor effects: the feedback thread sends them.
- **P2:** `:input/ltc-list`, `:input/ltc-open`, `:input/ltc-close` (`device-request`), answered by `:timecode/ltc-listed`, `-opened`, `-closed`; `:timecode/sync` at start-up, New and Open; MIDI Clock and MMC ride in `:show-clock/status`, never an event per byte.
- **P3:** `:dmx/start`, `:dmx/stop`, `:dmx/send-config` (a `dmx-request`, like `djlink-request`, `events/core.clj:469-472`); `:dmx/sync` at start-up, New and Open. Art-Net `OpTimeCode` reaches P2 as a direct call to `laser-show.input.timecode-hub/on-artnet-tc! [fields now-ns]`, `fields` `{:stream-id :frames :seconds :minutes :hours :type}` as `dmx.artnet/decode` returns them, no event.
- **P4:** `:dmx/read-gdtf`, `:dmx/write-gdtf` (futures, like `:ilda/read`). If P1's `:ilda/write` lands first, the second to merge may share its write helper.
- **P5:** `:ndi/start`, `:ndi/stop`, `:citp/start`, `:citp/stop`; `:media/sync` at start-up, New and Open.

Names and dispatchers are in each phase file.

## 7. Cross-cutting invariants

1. **Safety stage (AGENTS.md § Safety Stage).** Every laser point ends in `guard-safety` (`backend/multi_engine.clj:119`) and `sanitize-frame` (`backend/streaming_engine.clj:371`). No step moves them; a step that touches either file, `animation/safety.clj` or `idn/frame_rules.clj` stops for the owner (P1 S9 under `Q-PR-1-e` A; P3c and P4 steps 3–4 under `Q-PR-0-b`). Incoming dimmers only scale down (≤ 1.0). Outgoing DMX sends each fixture's confirmed dark state on BLACKOUT, streaming off, a stale snapshot, a throw and quit (`Q-PR-0-b`).
2. **A failure goes dark.** A lost console (sACN §6.7.1's 2.5 s; Art-Net 10 s, `Q-PR-3-j`) releases its presses and zeroes its values (`Q-PR-3-g` ★); a dead LTC or MTC signal past the freewheel stops a chased show (`playback/apply-chase` goes dark when stopped); a closed DMX socket sends dark first.
3. **Bad values.** Every number from OSC, DMX, Art-Net, sACN, LTC, a `.gdtf` file, a CITP packet or a saved setting is read with `cue-timing/finite` / `finite-in` or clamped as a byte (0..255, 0..65535) before it reaches the input store or app state.
4. **Threads.** Continuous values (DMX channels, OSC floats, MIDI CCs, MIDI Clock) go to the input store or a lock-free decoder, never the event agent. The DMX node dispatches only the channels that changed; whether a full-universe crossfade (512 channels at 44 Hz) needs one store `swap!` per packet instead of one per channel is *unverified*: P3a-4 measures it with the allocation scorecard, and the batch writer `store/set-continuous-values!` (built for `Q-PR-3-g` anyway) takes the packet path only if the numbers say so. The show clock (60 Hz) only reads; sockets, audio and rasterizing run on their own workers.
5. **Lifecycles.** Each new service (MIDI out, OSC client, LTC, DMX node, CITP, NDI) opens on its worker, closes once on stop and on quit, survives an unplug and reconnects, never opens under `start-test!`, and gets a seeded walk of start/stop/fault steps (AGENTS.md § Seeded walks). None of them goes through `backend/output_runtime.clj` (`Q-PR-1` ★), so `output-runtime-walk-test` doesn't cover them.
7. **Specifications, strictly (owner, 2026-12-12).** Every new wire or file format follows its specification exactly, not a library's or a blog's reading of it:
   - **Read the spec itself** before writing a codec, and name its edition: Art-Net 4 (Artistic Licence, the revision read), ANSI E1.31-2018 (the current ESTA edition checked first; P3a-1), ILDA IDTF rev. 011 (2014), SMPTE ST 12-1 (where paywalled: EBU Tech 3097 and libltc as the stated secondary source), MIDI 1.0 Detailed Specification with the MMC and MTC RP, OSC 1.0, CITP/MSEX 1.2 (and the PINF/MSEX versions negotiated), DIN SPEC 15800:2022-02 (GDTF 1.2), the NDI SDK documentation. Keep the PDF or URL and edition in the phase's contract doc.
   - **Each constant cites its section** in the one comment AGENTS.md allows (`; Art-Net 4 §ArtDmx: Length SHALL be even, 2..512`).
   - **Every SHALL/MUST the app is subject to gets a test**, named after the clause; a SHOULD we don't follow is written down in the contract doc with the reason. Received data that breaks a MUST is dropped and counted, never "fixed up".
   - **Outside oracles** (§8) pin every encoder; where the spec prints an example packet or table, that example is a test.
   - **Ambiguity stops the step:** where the spec is silent or two editions disagree, write the case in the contract doc and pick the conservative reading (refuse, or go dark); don't invent behaviour. A spec the lane can't obtain is a stop and report, not a guess.
8. **Reflection.** Per-packet and per-tick code in `services/`, `backend/`, `output/`, `routing/`, `animation/`, `input/` and the new `dmx/`, `citp/`, `ndi/` directories is type-hinted; the baseline never goes up.

## 8. Tests (overview)

Each phase file names its test vars (`ns/test-name`) and fixtures. Cross-phase rules:
- **Pins from outside the repo.** A wire or file encoder is checked against bytes this repo didn't write (AGENTS.md § Outside Oracles), not only against our own decoder: spec-table packets for Art-Net and sACN, outside `.ild` files (`laser-dac-test.ild` is format 5; there is no outside format-1 or format-4 file yet), the GDTF XSD (`Q-PR-4-c`), a CITP capture (P5c step 9). Each oracle file is listed with its source and sha256, like `test-resources/ilda-files/SOURCES.md`.
- Sockets and audio are tested on loopback or byte arrays (unicast loopback where CI multicast is unreliable); no test needs hardware.
- New UI gets headless TestFX tests with stable `:id`s; new saved numbers go into `open-sweep-test`; `rig-file-test` and `persistent-test` stay green with the new `[:rig]` keys.
- What needs hardware (a real console, an LTC feed, a DAW's clock, an NDI receiver, a DMX fixture's signal-loss behaviour, macOS microphone permission, a desk importing the `.gdtf`) goes to `plans/2026-11-25-manual-checks.md`, never reported as verified.

## 9. Out of scope / alternatives considered

- **Replace or refactor (rule 12):** refactor in place for `input/midi.clj`, `input/osc.clj`, `input/mtc.clj`, `timeline/playback.clj`, `services/show_clock.clj`, `animation/show_time.clj`; test-support code moves into `src/` behind its own tests (the contact sheet's drawer and `cue-ticks`); new namespaces only for new codecs and transports. Folding DMX or video into `output/driver.clj` was rejected (`Q-PR-1` ★).
- **Out of scope:** MVR (DIN SPEC 15801; a follow-up to P4), RDM beyond ArtPollReply, sACN universe sync, OSCQuery, LTC and MTC out, MIDI Show Control (a candidate for P2 if the owner wants desk cue GO over MIDI), Song Position Pointer and MMC Locate (`Q-PR-0-c` D), USB-DMX interfaces (`Q-PR-1` ★), bundled USB ILDA drivers (`Q-PR-5` ★), positioning DMX lasers (`Q-PR-0-b` ★), NDI video in (`Q-PR-5-a` ★).
- **MIDI Clock and MMC in P1** (the first draft): moved to P2, which owns every incoming clock and the External Sync settings, so one lane owns `services/show_clock.clj`, `animation/show_time.clj`'s status paths and the system-message routing in `input/midi.clj`.
- **Timecode status under `[:backend :input :mtc]`:** rejected for `[:backend :timecode]`: the status now names its source (MTC, LTC, Art-Net), and it moves rather than adding a second readout.
- **The DMX patch and profiles in a new `[:dmx]` root:** rejected for `[:rig :dmx-fixtures]` and `[:rig :dmx-profiles]`, which need no new `rig-paths`, persistent-mapping, `document-roots` or `rig-content-changed?` entry.

## 10. Lanes and merge order (once the decisions are answered)

| Lane | Branch | Owns (files, interfaces) | Focused tests | Merges after |
|---|---|---|---|---|
| `p1-ilda-export` | `protocols/p1-ilda-export` | `animation/ilda.clj` (encode), `services/offline_render.clj`, `test_support/contact_sheet.clj` (`cue-ticks` moved), `backend/multi_engine.clj` (visibility only), `events/handlers/ilda.clj`, `views/dialogs/ilda_export.clj` | `ilda-export-test`, `offline-render-test`, `contact-sheet-test`, `ilda-handlers-test`, `ui-test.ilda-export-test` | — (S9 after `Q-PR-1-e`) |
| `p1-feedback` | `protocols/p1-feedback` | `input/midi.clj` (outputs), `input/osc.clj`, `input/devices.clj` (outputs, client), `triggers/feedback.clj`, `services/feedback.clj`, `events/handlers/input.clj`, `events/handlers/triggers.clj`, MIDI/OSC settings | `midi-test`, `osc-test`, `devices-test`, `triggers.feedback-test`, `services.feedback-test`, `settings-test` | controls-map; tech-debt/08 A if in flight |
| `p2-smpte` | `protocols/p2-smpte` | `input/timecode_hub.clj`, `input/ltc.clj`, `input/mtc.clj`, `input/midi_clock.clj`, `input/midi.clj` (system messages), `input/devices.clj` (LTC ops), `services/show_clock.clj`, `animation/show_time.clj`, `events/handlers/timecode.clj`, `events/handlers/timing.clj`, `subs.clj` (timecode subs), timecode and MIDI Clock settings | `mtc-test`, `ltc-test`, `ltc-property-test`, `timecode-hub-test`, `midi-clock-test`, `show-time-test`, `show-clock-test`, `devices-test`, `timecode-handlers-test`, `timing-handlers-test`, `timecode-settings-test` | tech-debt/08 A if in flight |
| `p3a-codecs` | `protocols/p3a-codecs` | `dmx/artnet.clj`, `dmx/sacn.clj`, `dmx/merge.clj`, `dmx/edges.clj`, kondo groups | `dmx.*-test` | — |
| `p3a-node` | `protocols/p3a-node` | `input/dmx_node.clj`, `input/store.clj` (batch writer), `events/handlers/dmx.clj`, effects, `app.clj`, `menu.clj`, domains, history, persistent, `input/status.clj`, `events/handlers/triggers.clj` (`vibe-event`), `vibes/engine.clj` (BLACKOUT source rule) | `dmx-node-test`, `store-test`, `dmx-handlers-test`, `vibes.engine-test` | `p3a-codecs`, tech-debt/08 A, tech-debt/03 P2, dark-means-dark; its step P3a-9 after `p2-smpte` |
| `p3a-ui` | `protocols/p3a-ui` | `:dmx` modulator, trigger-bank labels, `dmx_settings.clj`, subs | `modulation-test`, `trigger-bank-test`, `dmx-settings-test` | `p3a-node` |
| `p3b` | `protocols/p3b-personality` | `dmx/personality.clj`, `docs/DMX_PERSONALITY.md` | `personality-test` | `p3a-ui` |
| `p3c` | `protocols/p3c-dmx-out` | `dmx/fixtures.clj`, the node's send loop, `[:rig :dmx-fixtures]`, `events/show_lock.clj` (fixture edits) | `fixtures-test`, `dmx-node-test`, `show-lock-test` | `p3a-node`, `Q-PR-0-b` |
| `p4-gdtf` | `protocols/p4-gdtf` | `common/xml.clj`, `rekordbox/xml.clj` (helpers moved), `dmx/gdtf.clj`, `dmx/gdtf_export.clj`, `state/gdtf_files.clj`, `[:rig :dmx-profiles]`, `events/show_lock.clj`, `views/dialogs/dmx_patch.clj` | `common.xml-test`, `gdtf-test`, `gdtf-export-test`, `dmx-gdtf-test`, `dmx-patch-test` | `p3b` (export), `p3c` (import) |
| `p5a` | `protocols/p5a-raster` | `services/rasterizer.clj`, `test_support/contact_sheet.clj` (drawer moved) | `rasterizer-test`, `contact-sheet-test` | — |
| `p5b` | `protocols/p5b-ndi` | `ndi/*`, `events/handlers/media.clj` (NDI part), `ndi_settings.clj`, `about.clj`, `LICENSE` exception | `ndi.ffi-test`, `ndi.service-test`, `media-handlers-test`, `ndi-settings-test` | `p5a`, `Q-PR-5-b` |
| `p5c` | `protocols/p5c-citp` | `citp/*`, `test-resources/citp-reference/`, `events/handlers/media.clj` (CITP part), `citp_settings.clj`, `docs/CITP.md` | `citp.codec-test`, `citp.library-test`, `citp.server-test`, `citp-settings-test` | `p5a`, `p3b` (order only) |

**Shared files.** One lane owns `services/show_clock.clj` and `animation/show_time.clj`'s status paths: `p2-smpte` (no other phase edits them; P3's modulator reads the store the clock already reads, `show_clock.clj:241`). `input/midi.clj` and `input/devices.clj` are edited by `p1-feedback` (outputs) and `p2-smpte` (system messages, LTC ops) in different functions, and by tech-debt/08 A: the second to merge keeps both. `test_support/contact_sheet.clj` is edited by `p1-ilda-export` (`cue-ticks` out) and `p5a` (the drawer out). `events/core.clj`'s effects map, `events/handlers.clj`'s routing, `state/domains.clj`, `state/history.clj`'s `prefs-config-keys`, `state/persistent.clj`'s `machine-config-keys`, `views/tabs/settings.clj` (one card per lane), `app.clj` and `events/handlers/menu.clj` get a few lines per lane; the integrator resolves them.
