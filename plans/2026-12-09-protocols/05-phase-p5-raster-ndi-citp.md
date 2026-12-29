# Phase P5: Shared Frame Rasterizer, NDI® Out & CITP (PINF/MSEX)

**Status:** In progress: P5a built (as-built/p5a-raster.md); P5b, P5c open; (owner answered all ★ 2026-12-12, with "abide strictly by the specifications" (§7.7); 2026-12-09; audited 2026-12-09; reconciled 2026-12-10, `audit/round-2-reconcile.md`)   **Last verified against:** e8e8c886
**Depends on:** 2026-12-04-tech-debt/08-device-sessions/A (order only), 2026-12-09-protocols/03-phase-p3-dmx-artnet-sacn (P5c only: after `p3b`, order only)   **Supersedes:** none   **Related findings:** none

Paths are under `src/laser_show/` unless they start with `test/`, `plans/` or `docs/`. **NEW** marks what doesn't exist yet. "NDI® is a registered trademark of Vizrt NDI AB."

## Start here

Nothing is built. This phase draws the frames the app already makes into pictures, off the show clock, and sends them out two ways:
- **P5a, the rasterizer:** one Java2D drawer of `[x y r g b]` frames, the one the frame contact sheet already uses (`test/laser_show/test_support/contact_sheet.clj:59-71`), moved into `src/`.
- **P5b, NDI® out:** the master view and each laser's view as NDI video sources (OBS, vMix, Resolume, a video wall), through the user's own NDI runtime, loaded with the JDK's `java.lang.foreign` (FFM). The app runs the same without it.
- **P5c, CITP:** the app joins a lighting network as a media server, so a desk or visualizer (grandMA, Capture, Depence, WYSIWYG) finds it (PINF), sees the grid's cues as thumbnails, and can request the live view as a stream (MSEX).

**Video in (an NDI source drawn as laser) is not in this phase** (Q-PR-5-a ★): it is a new content source in `animation/`, not a protocol, and gets its own plan.

**Tier 2:** CITP is a wire format on someone else's network, like Pro DJ Link, and NDI is an outside native API (planning guide, tiers 2 and 3). The opening question, *"Must files, add-ons or bridges made before this change still work?"*, gets ★ **Yes, and they do**: nothing saved changes shape. The new `[:config :media]` keys get their defaults when an old show opens (`state/persistent.clj:75`, `:merge-defaults? true`), so no migration is needed. No add-on or LSPS bridge sees any of it (`Q-PR-1` ★). The frozen contract: § 7's byte examples become `docs/CITP.md` (**NEW**); the pin is a CITP outside oracle, real packets captured between an MA Lighting grandMA2 and an Mbox (P5c step 9); the version is MSEX's own, settled per connection (CInf/SInf).

**What it doesn't touch:** the safety stage, the streaming engine, `output.api`, the show clock's tick. The workers only read the published snapshot (`animation/show_time.clj:693-696`, `latest`). Nothing new reaches a laser. So this phase doesn't depend on `tech-debt/06-streaming-loop` (the draft said it did).

**Order:** P5a, then P5b and P5c as two lanes. P5c's thumbnails only help a desk once P3b's personality picks cues by the same numbers (its cue slot channel, Q-PR-5-e), so P5c merges after `p3b`; it shares no code with P3.

Next is the owner's answers to the overview's decision list (`00-overview.md` § Decisions: `Q-PR-6`, `Q-PR-0-a`, and this phase's `Q-PR-5-a`, `-b`, `-c`, `-e`), then P5a step 1. Read § 1, then § 7.

### Decisions for the owner

- **Q-PR-5-a: Video in (an NDI source drawn as laser).** Moving a video's colours or outlines onto the lasers is a new kind of cue content. It isn't a protocol. It needs edge tracing, a point budget and its own safety review of what video can make a laser draw. An `animation/` effect can't read an NDI socket, because pure code does no device I/O (`.clj-kondo/config.edn:143,180`), so the show clock would have to pass each frame in.
  - ★ **A. Leave it out of P5. It gets its own plan, after P5b ships.** *Cost:* none now.
  - B. Colour sampling only: a modulator gets the average colour of a region of an NDI frame. *Cost:* NDI receive, a show clock input, and a new saved modulator type with a migration and an open-sweep fixture.
  - C. Colour sampling plus outline tracing in P5. *Cost:* the largest part of this phase, with no protocol in it.
  - *Blocks:* nothing in P5 under A.
- **Q-PR-5-b: The licence.** The app is GPLv3 (`LICENSE`), and the NDI runtime is closed source. Loading it at run time still makes one program with it, by the FSF's reading, unless the copyright holder grants a linking exception. FFmpeg removed its NDI support in 2019 over this (https://ffmpeg.org/pipermail/ffmpeg-devel/2019-March/241263.html). `git log` shows one author, so the owner can grant one.
  - ★ **A. Add a GPLv3 § 7 "additional permission" naming the NDI runtime to `LICENSE` and the README, before any NDI code lands** (SPDX `GPL-3.0-linking-exception`: https://spdx.org/licenses/GPL-3.0-linking-exception.html). The NDI SDK's headers are MIT-licensed for open-source projects that load the runtime dynamically (https://docs.ndi.video/all/developing-with-ndi/sdk/software-distribution), so our hand-written struct layouts are fine. *Cost:* one paragraph. A future contributor's code comes in under the exception too.
  - B. Ship NDI without an exception. *Cost:* anyone who redistributes the app may be in breach.
  - C. No NDI, CITP only. *Cost:* OBS, vMix and video walls can't take the laser view.
  - *Blocks:* P5b.
- **Q-PR-5-c: What a stream shows.** The in-app preview shows what is drawn before the safety zone and calibration. What each laser is sent comes after both.
  - ★ **A. What the preview cells show:** the master view (`:points`) and each laser's view before its calibration (`:projector-frames`, `services/frame_service.clj:598-624`), named "LaserShow (Preview)" and "LaserShow (Laser 1)". The stream is black whenever the preview is empty. *Cost:* a masked area still shows in the stream, as it does in the preview.
  - B. What each laser was last sent (`backend/output_runtime.clj:99`, `thumbnail-observation`), after the safety zone and calibration. *Cost:* it exists only while streaming, and it is in the laser's calibrated (warped) coordinates. There is no master view.
  - *Blocks:* P5b step 5, P5c step 11.
- **Q-PR-5-d:** merged into the overview's `Q-PR-0-a` (★ `[:config :media]`, saved with the show, in `prefs-config-keys` and `machine-config-keys`).
- **Q-PR-5-e: Which cues a desk sees, and their numbers.** A desk picks a media server's clip by a library number and an element number, sent over DMX. Its thumbnails only line up when those numbers equal the ones P3b's personality reads (channel 3 "Cue page", reserved in v1 because the grid has no pages, and channel 4 "Cue slot": `03-phase-p3-dmx-artnet-sacn.md` §7.5).
  - ★ **A. The grid's cells as one MSEX library (library 1: the grid has one page, and P3b reserves the page channel), one element per cell (the P3b cue slot), numbered from 1 in row-major order** (`[col row]` → `row × cols + col + 1`; the default grid is 8 × 4, `state/domains.clj:28-29`). Empty cells are left out. Timeline shows aren't offered. *Cost:* moving a cell renumbers it on the desk, as it already does for P3.
  - B. The grid and the Shows library (`[:chains :shows]`, `state/domains.clj:518`), each as its own library. *Cost:* a show's thumbnail needs a timeline render, and P3 has no show-select channel.
  - *Blocks:* P5c step 10.

`Q-PR-6` (the overview's NDI loading question) stands. Its ★ A is assumed here, with video in moved out by Q-PR-5-a.

The owner answers these in the overview's one list (`00-overview.md` § Decisions); this file keeps their context and costs.

## 1. Current behaviour (`file:line`)

- `services/show_clock.clj:228-285` (`tick!`, 60 Hz, `:77`) publishes each tick's snapshot (`show_clock.clj:266-279`). It carries `:composed`, `{pid (delay …)}` (`frame_service.clj:583-596`), whichever thread forces it first composes it, and `:preview`, a delay of `frame-service/preview-data` (`frame_service.clj:598-624`: `:points`, `:ref-frames`, `:projector-frames`, `:cue-destinations`). `show-time/latest` (`animation/show_time.clj:693-696`) reads the newest snapshot from any thread.
- The preview draws a frame on a JavaFX canvas: each segment between two drawn points in the first point's colour, then a dot on each drawn point. A point that is unlit or not finite isn't drawn, nor is a segment to or from one; a point past -1..1 is drawn, clipped at the canvas's edge (`views/components/preview.clj:45-111`, `draw-preview` `:119`). Those drawing rules were also written out in Java2D in the test-support contact sheet (`test/laser_show/test_support/contact_sheet.clj:35-71`, run with `-Djava.awt.headless=true`, `deps.edn:186`); P5a moved them to `services/rasterizer.clj`, and the which-point-is-drawn rule to `animation.types/drawn?`, which the preview calls too.
- A rig card's thumbnail is the engine's last returned frame (`backend/streaming_engine.clj:609-620`; `backend/output_runtime.clj:99`), painted on the FX thread.
- Nothing in `src/` or `deps.edn` speaks CITP or NDI, or turns a frame into pixels off the FX thread. The JVM already has `--enable-native-access=ALL-UNNAMED` in every alias and in the installer (`deps.edn:40,51,120`; `.github/workflows/release.yml:201`), and CI and releases run JDK 25 (`release.yml:12`), where FFM is final.
- The nearest pattern for a switchable network service is the CDJ network. It has an owner with `open!`, `submit!` and `release!` (`input/djlink.clj:495-542`), effects `:djlink/start` and `:djlink/stop` (`events/core.clj:469-472,953-954`), a handler with a session id that stamps its status events (`events/handlers/djlink.clj:100-131`), `:djlink/sync` at start-up and after New or Open (`app.clj:240`; `events/handlers/menu.clj:122,228`), a release on stop (`app.clj:273`), and a Settings section (`views/components/djlink_settings.clj`, placed at `views/tabs/settings.clj:52`).
- `output/discovery.clj:38-48` (`interfaces`) lists the machine's network interfaces as data.

## 2. Root cause

A frame is a list of vector points. CITP thumbnails and streams and NDI video are pictures (JPEG, BGRA), and nothing makes a picture outside the FX thread. It has to be done off the 60 Hz show clock and off the engines' threads, so the encoding never delays a tick or a send.

## 3. Reuse / extend

| Existing thing (`file:line`) | How it's reused |
|---|---|
| `show-time/latest` (`animation/show_time.clj:693-696`), the snapshot's `:preview` (`show_clock.clj:279`) | NDI and CITP streams read the newest tick's preview and never write it. Forcing the delay on a media thread is allowed (`frame_service.clj:583-596` docstring). |
| `contact_sheet.clj:35-71` (`drawn?`, `px-x`, `px-y`, `draw-frame!`) | Moves into `services/rasterizer.clj` as the one Java2D drawer. The contact sheet calls it, leaving one copy. |
| `animation/types.clj:124` (`blanked?`), `:60-64` (`X`…`B`) | The point indices and the dark test. Not `output/api.clj`, which is the add-on API. |
| `cue-timing/finite` (`animation/cue_timing.clj:45`) | Every number read from a saved setting or from a CITP packet (`RqSt` width, height, fps, timeout). |
| `common/worker.clj:17-28` (`daemon-thread`, `daemon-factory`), `common/timing.clj:23` (`park-until`), `:63` (`fps->interval-nanos`) | The NDI and CITP threads, paced without `Thread/sleep`. The worker lifecycle comes from `input.owner` once `tech-debt/08` phase A lands, and from `common.worker` before then. |
| `input/djlink.clj:495-542`, `events/core.clj:469-472`, `events/handlers/djlink.clj:100-131`, `app.clj:221,240,273`, `menu.clj:122,228` | The owner, effect, session, sync and release pattern for `ndi.service` and `citp.server` (§ 4). |
| `output/discovery.clj:38-48` (`interfaces`) | The CITP interface picker's choices. |
| `contact_sheet.clj:257` (`cue-ticks`), which P1 S9 moves into `src/` as `laser-show.services.offline-render/cue-ticks` (`01-phase-p1-midi-osc-ilda.md` §4); audition's off-air render (`plans/2026-12-03-audition/00-plan.md@5257d6b5` § 4, `show-clock/off-air-entries`) | A cue drawn alone, which MSEX thumbnails need (step 10). P5c calls `services.offline-render` if P1 S9 has landed; else it does that move itself, and P1 calls it. |
| `views/dialogs/about.clj:34` (`about-licence`) | Where the NDI® trademark line goes (NDI's terms). |

## 4. Changes per namespace

- `jpeg` and `rasterizer-test` were deleted on 2026-12-28 with nothing using them: `git show b011aba79:test/laser_show/test_support/rasterizer.clj`.
- `laser-show.services.rasterizer` (**NEW**, type-hinted, zero reflection): `canvas [width height]` returns `{:image BufferedImage :pixels int[]}`. The image is `TYPE_INT_ARGB` and `:pixels` is its `DataBufferInt`, reused each frame. `draw! [canvas frame]` clears to black and draws by the preview's rules (§ 1), in Java2D, antialiased, line width `(max 1.5 (/ side 40))` as the contact sheet draws. `jpeg [canvas quality]` returns `byte[]` through `javax.imageio`. As built, the canvas also carries `:rgb` (the alpha-less view `jpeg` encodes), and the one predicate is `animation.types/drawn?`, which the preview and the rasterizer both call. Why NEW: a third copy of the drawing rules would drift, and `services/` is where frame work off the FX thread lives.
- `test/laser_show/test_support/contact_sheet.clj` (existing, `:35-71`): `draw-frame!` calls `rasterizer/draw!`. Its sheets come out the same, held by `contact-sheet-test`.
- `laser-show.ndi.ffi` (**NEW**): the native layer. `candidates [os env]` is pure. It returns the paths to try: Windows `%NDI_RUNTIME_DIR_V6%\Processing.NDI.Lib.x64.dll` (then `_V5`); macOS `/usr/local/lib/libndi.dylib`, where NDI's runtime installs (https://docs.ndi.video/all/developing-with-ndi/sdk/dynamic-loading-of-ndi-libraries); Linux `libndi.so.6` on the loader's path (Linux has no separate runtime: the library comes from the NDI SDK for Linux). `load-runtime [paths]` returns `{:available? true :path :version}` or `{:available? false :reason}`, and never throws (an `UnsatisfiedLinkError` or `IllegalArgumentException` becomes `:reason`). `initialize!`, `send-create [lib name]`, `send-video! [lib sender ^MemorySegment frame]`, `send-destroy! [lib sender]`, `destroy! [lib]`. Each downcall is a `MethodHandle` from `Linker/nativeLinker` and `SymbolLookup/libraryLookup`, called with `.invokeWithArguments`: Clojure can't call `invokeExact`. That cost per call is *unverified* (step 4 measures it). `frame-layout` is a `StructLayout` of `NDIlib_video_frame_v2_t` (`xres`, `yres`, `FourCC`, `frame_rate_N/D`, `picture_aspect_ratio`, `frame_format_type`, `timecode`, `p_data`, `line_stride_in_bytes`, `p_metadata`, `timestamp`; https://docs.ndi.video/all/developing-with-ndi/sdk/frame-types).
- `laser-show.ndi.service` (**NEW**, an owner like `input/djlink.clj`): `open!`, `submit! [request dispatch]` (`:op :start` / `:stop`, with a `:session`), `release! [timeout-ms]`. One daemon thread per source (master, then one per laser named in the config) at the configured fps, parked with `park-until`. Each turn reads `latest`, takes the source's frame from `:preview` (Q-PR-5-c), draws it (`rasterizer/draw!`), copies `:pixels` into a native segment, and hands it to a **sender**. A sender is a map of fns: the real one wraps `ndi.ffi`, and tests pass a fake, so the loop is tested without a runtime. Status goes back as `:ndi/status` events stamped with the session.
- `laser-show.citp.codec` (**NEW**, pure): encode and decode `byte[]` ↔ EDN for the CITP header, PINF `PLoc`/`PNam`, and MSEX `CInf`, `SInf`, `Nack`, `LSta`, `GELI`/`ELIn`, `GETh`/`EThn`, `GVSr`/`VSrc`, `RqSt`, `StFr` (§ 7), MSEX versions 1.0 to 1.2. Rejects a short or oversized packet with `{:error …}`, never throws.
- `laser-show.citp.library` (**NEW**, pure): `libraries [state]` returns the element model of Q-PR-5-e, `{:libraries [{:number 1 :name "Grid" :elements [{:number 1 :cell [0 0] :name "…"}]}]}`. Pure code: it takes state and never requires `state.core`.
- `laser-show.citp.server` (**NEW**, an owner): `open!`, `submit!`, `release!`. A UDP thread sends `PLoc` to `239.224.0.180:4809` and to `224.0.0.180:4809` about once a second, on the chosen interface. A `ServerSocket` on an ephemeral port takes desks' connections, and its port goes in `PLoc`. Each peer gets a thread that answers MSEX and sends `LSta` every second. A stream thread sends `StFr` to the multicast group for each live `RqSt` until its timeout runs out. `release!` closes the sockets, which ends every blocked read.
- `laser-show.events.handlers.media` (**NEW**; routed as `"media"`, `"ndi"` and `"citp"` in `events/handlers.clj:51-97`'s `case`, since `:media/sync` is one of its events): pure handlers for the events in § 6.
- `laser-show.events.core` (existing, `:857-982`): adds `:ndi/start`, `:ndi/stop`, `:citp/start`, `:citp/stop`, each calling its owner's `submit!` as `djlink-request` does (`:469-472`).
- `laser-show.app` (existing): `start!` and `start-test!` call `ndi.service/open!` and `citp.server/open!` beside `djlink/open!` (`:221`, `:390`). `start!` dispatches `:media/sync` after `:djlink/sync` (`:240`). `release-devices!` (`:262-276`) releases both, and `stop!`'s docstring (`:288-300`) names them. `start-test!` never dispatches `:media/sync`, so tests open no socket.
- `laser-show.events.handlers.menu` (existing, `:122`, `:228`): New and Open dispatch `:media/sync` beside `:djlink/sync`.
- `laser-show.state.domains` (existing): `config` (`:270`) gains `:media`, and `backend` (`:521`) gains `:ndi` and `:citp` (§ 5). `state/persistent.clj:445-446` `machine-config-keys` and `state/history.clj:63-65` `prefs-config-keys` gain `:media` (Q-PR-0-a ★).
- `laser-show.views.components.ndi-settings`, `laser-show.views.components.citp-settings` (**NEW**), placed in `views/tabs/settings.clj:52` after the CDJ section. The NDI section names the runtime status, links to `https://ndi.video` beside the switch, and writes "NDI®" with the trademark line (NDI's SDK terms, https://docs.ndi.video/all/developing-with-ndi/sdk/licensing).
- `laser-show.views.dialogs.about` (existing, `:34`): adds "NDI® is a registered trademark of Vizrt NDI AB."
- `.clj-kondo/config.edn` (existing): add `citp` and `ndi` to `core-code`'s dirs (`:142`), so they may not require the UI, and `ndi\.(ffi|service)` and `citp\.server` to `device-io` (`:156`), so views and pure code can't load them.
- Build-time steps for the integrator (files no lane edits): AGENTS.md's directory table gains `citp/` and `ndi/` rows, its type-hint list gains both, and § Outside Oracles names `test-resources/citp-reference/` (step 9); `docs/CLJFX_STATE_MANAGEMENT.md` (Lifetimes) names the two owners; `plans/2026-11-25-manual-checks.md` gains steps 7 and 13's H rows; `plans/2026-12-03-audition/00-plan.md@5257d6b5` notes that CITP thumbnails reuse the single-cue render. `LICENSE` and the README get Q-PR-5-b's exception in `p5b`'s first commit.

## 5. State placement

| Key / path | Lives in | Written by | Undo/dirty? |
|---|---|---|---|
| `[:config :media :ndi]` `{:enabled? false :source-name "LaserShow" :views [:master] :width 1280 :height 720 :fps 30}` | Document prefs (`persistent.clj:75`; prefs and machine key, Q-PR-0-a) | `:ndi/set-config` (`handlers/media.clj`) | Saved, not undoable (like `[:config :djlink]`) |
| `[:config :media :citp]` `{:enabled? false :peer-name "LaserShow" :interface nil :thumb-size 128 :max-fps 25}` | Document prefs (as above) | `:citp/set-config` | Saved, not undoable |
| `[:backend :ndi]` `{:session nil :runtime {:available? false :reason nil} :sending #{} :error nil}` | Session (`domains.clj:521`) | `:ndi/status` (the current `:session` only) | Never saved |
| `[:backend :citp]` `{:session nil :tcp-port nil :peers [] :streams 0 :error nil}` | Session | `:citp/status` (the current `:session` only) | Never saved |
| `ndi.service/!runtime`, `citp.server/!runtime` (threads, sockets, native segments, the `Arena`) | Runtime atoms in their owners | Their owner's threads | Never saved |

Every number read from `[:config :media]` goes through `cue-timing/finite` in the one reader where the file comes in. Width and height are clamped to 16…3840 and made even (NDI's 4:2:2, frame-types page), and fps is clamped to 1…60. `laser-show.services.open-sweep-test`'s fixture gains these keys. The Settings views read `[:backend :ndi]` and `[:backend :citp]` through **NEW** `subs/ndi-status` and `subs/citp-status`.

## 6. Events and effects

| Event / effect key | Exists? | Dispatched from (`file:line`) | Pure? |
|---|---|---|---|
| `:media/sync` | **NEW** | `app.clj:240` (after `:djlink/sync`), `menu.clj:122,228` | Pure: `:dispatch-n` of `:ndi/sync` and `:citp/sync` |
| `:ndi/sync`, `:citp/sync` | **NEW** | `:media/sync` | Pure. Compares config with `[:backend …]`, returns `:ndi/start` with a new `:session` (`random-uuid`, as `handlers/djlink.clj:112` makes its session) or `:ndi/stop` |
| `:ndi/set-config`, `:citp/set-config` | **NEW** | `ndi_settings.clj`, `citp_settings.clj` | Pure; then `:dispatch` of the sync |
| `:ndi/status`, `:citp/status` | **NEW** | the owners' threads (`events/dispatch!`) | Pure: applied only when `:session` is current (like `handlers/djlink.clj:100-102`) |
| `:ndi/start`, `:ndi/stop`, `:citp/start`, `:citp/stop` (effects) | **NEW** | `events/core.clj:944-982` map | Side effects: `submit!` to the owner |

## 7. Data examples and invariants

**Rasterizer** (`draw!` on a 4 × 4 canvas; `px-x = (x+1)/2·w`, `px-y = (1−y)/2·h`, `services/rasterizer.clj` `px-x`, `px-y`; antialiased, so a pixel is the dominant channel, not an exact value):

| Frame | Pixels |
|---|---|
| `[]` or nil | all `0xFF000000` |
| `[[-1 0 0 0 0] [0 0 1 0 0] [1 0 1 0 0]]` | row 2: columns 2-3 red (only red, opaque), column 0 dark but for the dot's antialiased edge. The first segment starts at an unlit point, so it isn't drawn |
| `[[##NaN 0 1 1 1] [0 0 1 1 1]]` | only the dot at (2, 2); no throw |
| `[[0 0 2.0 -1 0.5] …]` | colour clamped to 0…1 (`animation.types/clamp-unit`) |
| `[[-0.5 0 1 1 1] [0.5 0 0 0 0]]` (8 × 8) | the lit point's dot only: no segment to the blanked point, though it would take the lit one's colour |
| `[[5 5 1 1 1] [0 0 1 1 1]]` | the segment is drawn, clipped at the canvas's edge, as the preview clips it; nothing is drawn past the edge |

**NDI:** `:pixels` (ARGB ints) copied into a native segment in native byte order are the bytes B, G, R, A on x86-64 and arm64, so the FourCC is `BGRA` and the stride is `4 × width`. `frame_rate_N/D` = `fps/1`, `frame_format_type` progressive, `timecode` = `NDIlib_send_timecode_synthesize` (`INT64_MAX`). The send is synchronous (`NDIlib_send_send_video_v2`), so the buffer can be reused right after.

**CITP header**, little-endian (dissector offsets, https://github.com/hossimo/CITP-Dissector `citp.lua:165-226`): `"CITP"` cookie (0-3), version major 1, minor 0 (4-5), request index u16 (6-7), message size u32 (8-11), part count u16 (12-13), part u16 (14-15), content type (16-19: `"PINF"`, `"MSEX"`). PINF adds its content type at 20-23. MSEX adds version major and minor at 20-21 and its content type at 22-25.

**PINF:** `PLoc` = listening TCP port u16, then type `"MediaServer"`, name `"LaserShow"` and state `"Running"` as null-terminated strings. It goes by UDP multicast to `239.224.0.180:4809`, the address since 2014, and to `224.0.0.180:4809`, the address before it, which the spec says to keep during the move (https://docs.rs/citp/latest/citp/protocol/pinf/index.html). `PNam` is the first message on each new TCP connection, not the multicast one. The old broadcast port 4810 isn't used.

**MSEX:** the desk sends `CInf` on connect (1.2). The server answers with `SInf` in the highest common version. To a desk that sends no `CInf` in its first second (before 1.2), it sends a 1.0 `SInf`. `SInf`, `CInf`, `LSta` and `Nack` are mandatory. The requests and replies are `GELI` → `ELIn`, `GETh` → `EThn` (JPEG, at most `:thumb-size`), `GVSr` → `VSrc` (source 1 the master view, then one per laser) and `RqSt` → `StFr` on the multicast group. Everything goes over the peer's TCP socket except `StFr`. `RGB8` is BGR in 1.0 and RGB from 1.1, and only JPEG is offered. PNG and fragmented JPEG/PNG (1.2) are out of scope. One `StFr` must fit one datagram (≤ 65,507 bytes), or the frame is dropped and the JPEG quality steps down (https://docs.rs/citp/latest/citp/protocol/msex/index.html).

Invariants:
- No raster, JPEG or native call ever runs on the show clock, an engine or the FX thread. The media threads only read `latest`, and never write app state but through events.
- With NDI's runtime missing, nothing throws, NDI's Settings switch is disabled and says why, and CITP and the rest of the app are unaffected.
- BLACKOUT or Stop leaves the preview empty, so the streams go black within one frame.
- A packet from the network never reaches app state but as a status event. A desk's `RqSt` can't make the app send more than `:max-fps`, nor bigger than 640 × 480.
- Allocation per frame: the canvas and the native segment are reused. `rasterizer/jpeg` makes a new `ImageWriter`, `MemoryCacheImageOutputStream` and `ByteArrayOutputStream` on each call today (`services/rasterizer.clj`, `jpeg`); P5c step 11a reuses them. The JPEG `byte[]` is allocated (*unverified* until step 4 measures it).

## 8. Steps, each with its check

Each step is one commit on its phase's branch (`protocols/p5a-raster`, `protocols/p5b-ndi`, `protocols/p5c-citp`). "Focused" means that namespace's tests (`clj -M:<platform>:test -n <ns>`) plus `clj -M:kondo --lint <files>` and `clj -M:<platform>:reflection`.

**P5a, the rasterizer**
1. `services/rasterizer.clj` and `laser-show.services.rasterizer-test/draws-by-the-preview-rules-test` (§ 7's table, each row), `…/non-finite-points-are-skipped-test` and `…/off-canvas-points-are-clipped-test`. Focused. Done (`as-built/p5a-raster.md`).
2. The contact sheet calls `rasterizer/draw!`. `laser-show.test-support.contact-sheet-test` stays green, with a contact sheet before and after in the as-built note (AGENTS.md, Frames).
3. A probe on macOS, in a REPL with `(laser-show.app/start-test!)`: draw 10,000 frames of 1280 × 720 on a daemon thread while the FX window runs, with no hang and no AWT window. This checks that Java2D off the FX thread works beside JavaFX without `java.awt.headless`, which the app alias doesn't set (`deps.edn:38-45`). If it fails, `draw!` falls back to filling `:pixels` by hand (§ 9). The result goes in the as-built note.

**P5b, NDI® out** (needs Q-PR-5-b A landed first)
4. `ndi/ffi.clj`. `laser-show.ndi.ffi-test/candidates-per-os-test` (pure: the Windows env var, the macOS path, the Linux name), `…/missing-runtime-reports-unavailable-test` (a nonexistent path gives `{:available? false :reason …}`, no throw) and `…/video-frame-layout-test` (byte size and offsets of `frame-layout` on 64-bit: 72 bytes per the header's field order, checked against the SDK's `Processing.NDI.structs.h` when it's written). Focused. Measure `invokeWithArguments` cost with the allocation scorecard once the runtime is installed (*unverified* until then).
5. `ndi/service.clj`, the events, effects and state (§ 4-6). `laser-show.ndi.service-test/sends-the-latest-preview-at-fps-test` (fake sender, a published snapshot, a virtual deadline), `…/black-frame-when-preview-is-empty-test`, `…/release-stops-every-source-and-frees-segments-test`, and a seeded walk `…/start-stop-fault-walk-test` (start, stop, a sender that throws, a stale session, release; `NDI_FUZZ_SEED`, `NDI_FUZZ_SEEDS`). `laser-show.events.media-handlers-test/sync-starts-and-stops-by-session-test`, `…/stale-session-status-is-ignored-test`. Then the open-sweep fixture with the new keys (`laser-show.services.open-sweep-test`). Focused, plus `laser-show.persistent-test` for `machine-config-keys`.
6. The NDI Settings section and the About line. `laser-show.ui-test.ndi-settings-test/runtime-missing-disables-the-switch-test` and `…/changing-fps-writes-config-test`. Stable ids: `ndi-enabled`, `ndi-source-name`, `ndi-views`, `ndi-resolution`, `ndi-fps`, `ndi-runtime-status`, `ndi-link`. Run with `clj -M:test-ui:<platform>:test-ui-headless -n laser-show.ui-test.ndi-settings-test`.
7. Manual checks (H rows in `plans/2026-11-25-manual-checks.md`, written in this step): NDI Studio Monitor sees "LaserShow (Preview)" on macOS, Windows and Linux with the runtime installed; the firewall prompt; a 30 fps stream for 10 minutes. These need a machine with the runtime, so none of them is passed off as verified here.
Line and dot widths: the rasterizer draws the contact sheet's widths (`max(1.5, side / 40)`), which at 1280 × 720 is about five times thicker, for the picture, than the preview's fixed 2 px line and 4 px dot on a 400 px cell. Since Q-PR-5-c ★ says the stream shows what the preview shows, P5b gives `draw!` the preview's fixed pixel widths scaled by (canvas height / preview cell height), and confirms it in P5b's contact sheets (a stream frame beside a preview cell's).
8. Profiling (one agent alone on the machine; `docs/PROFILING.md`): with NDI 1280 × 720 at 30 fps on and two lasers on the loopback (`output-watch`), the show clock's tick time and each engine's `:send-fps` are unchanged from NDI off. The numbers go in the as-built note, or *unverified* if it can't run (no runtime).

**P5c, CITP** (merges after `p3b`, order only)
9. The outside oracle: the PINF and MSEX packets of the dissector's `Example Capture.pcapng` (MIT; Mbox and grandMA2), extracted as bytes to `test-resources/citp-reference/` (**NEW**) with its source and commit in a README, under an `Oracle-change:` trailer. AGENTS.md's Outside Oracles section names it (cross-file). `laser-show.citp.codec-test/decodes-the-reference-capture-test` (each packet decodes, and the 1.0 `SInf`, `ELIn`, `LSta`, `EThn` and `PLoc` re-encode to the same bytes).
10. `citp/codec.clj` and `citp/library.clj`. `laser-show.citp.codec-test/round-trips-every-message-test`, `…/rejects-short-and-oversized-packets-test`, `laser-show.citp.library-test/numbers-cells-as-p3-does-test` (Q-PR-5-e: `[2 1]` on an 8-column grid is element 11; empty cells left out). A cue drawn alone for its thumbnail (§ 3: P1's `services.offline-render/cue-ticks`, or audition's off-air render) moves into `services/` here if neither has landed, with `laser-show.services.cue-still-test`. Focused, plus a contact sheet of three thumbnails.
11. `citp/server.clj`, the events, effects and state. `laser-show.citp.server-test/loopback-desk-session-test` (a test client on `127.0.0.1` connects to the TCP port, sends `CInf`, `GELI`, `GETh` and `RqSt`, and gets `PNam`, `SInf`, `ELIn`, `EThn` and `StFr`; the multicast sender is pointed at a loopback unicast port, as CI runners may not route multicast), `…/rqst-timeout-ends-the-stream-test`, `…/release-closes-every-socket-test`, `…/hostile-rqst-is-clamped-test` (`RqSt` asking 4096 × 4096 at 1000 fps streams 640 × 480 at `:max-fps`), and a seeded walk `…/peer-lifecycle-walk-test` (connects, drops mid-message, `RqSt` timeouts, release; `CITP_FUZZ_SEED`, `CITP_FUZZ_SEEDS`; every socket closed once). Focused.
11a. `rasterizer/jpeg` reuses one `ImageWriter`, its output stream and its `ByteArrayOutputStream` per canvas (one thread at a time, as a canvas is), in place of new ones each call. Measured with the allocation scorecard (`clj -M:<platform>:test scorecard`) before and after, by the one agent alone on the machine, the numbers in the as-built note; `rasterizer-test/jpeg-encodes-the-canvas-test` stays green.
12. The CITP Settings section. `laser-show.ui-test.citp-settings-test/enable-shows-port-and-peers-test`. Ids: `citp-enabled`, `citp-peer-name`, `citp-interface`, `citp-status`. Headless, by namespace.
13. Manual checks (H rows): grandMA3 onPC and Capture find "LaserShow", show the grid's thumbnails, and play the stream on a screen; the Windows firewall prompt.

**Phase exit:** every named test above green; kondo and the reflection check clean; `docs/CITP.md` written; the manual H rows filed; the integrator runs the unit and UI suites on the merged tree, in CI on the branch (no output-walk sweep is needed: the output lifecycle doesn't change).

## 9. Out of scope / alternatives considered

- **Video in (NDI receive → laser):** its own plan (Q-PR-5-a ★).
- **A hand-written `int[]` rasterizer (Bresenham plus glow):** the fallback if step 3's probe fails. Otherwise it is a second set of drawing rules to keep equal to the preview's.
- **A Java shim (`java/`) calling `invokeExact`** for zero-allocation downcalls: `java/` needs `clj -T:build compile-java` (`build.clj:20-38`, `--release 17`, too old for FFM) before tests run, which CI doesn't do. Taken only if step 4 measures `invokeWithArguments` as too costly.
- **Bundling the NDI runtime:** rejected (`Q-PR-6` ★). NDI's terms allow it, but they ask an app that ships the runtime to keep it current and inside its own folder.
- **Spout, Syphon, PNG and fragmented MSEX streams, MSEX 1.2 `ELUp` change notices, CITP's FPTC, SDMX, FSEL and CAEX layers:** not requested. They can follow later.
- **Replace or refactor (rule 12):** refactor. The contact sheet's drawer moves into `src/` behind its test, and everything else is NEW.

## 10. Lanes and merge order

| Lane | Branch | Owns (files, interfaces) | Focused tests | Merges after |
|---|---|---|---|---|
| p5a | `protocols/p5a-raster` | `services/rasterizer.clj`, `test_support/contact_sheet.clj` | `rasterizer-test`, `contact-sheet-test` | – |
| p5b | `protocols/p5b-ndi` | `ndi/*`, `handlers/media.clj` (NDI part), `ndi_settings.clj`, `about.clj`, `LICENSE` exception | `ndi.ffi-test`, `ndi.service-test`, `media-handlers-test`, `ndi-settings-test` | p5a, Q-PR-5-b |
| p5c | `protocols/p5c-citp` | `citp/*`, `test-resources/citp-reference/`, `handlers/media.clj` (CITP part), `citp_settings.clj`, `docs/CITP.md` | `citp.codec-test`, `citp.library-test`, `citp.server-test`, `citp-settings-test` | p5a, `p3b` (order only) |

p5b and p5c both add to `handlers/media.clj`, `events/core.clj`'s effect map, `app.clj` and `domains.clj`. They take separate `case` branches and keys, and the second to merge resolves the conflict.
