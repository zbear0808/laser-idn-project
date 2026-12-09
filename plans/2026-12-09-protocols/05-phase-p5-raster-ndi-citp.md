# Phase P5: Shared Frame Rasterizer, CITP (PINF/MSEX) & NDI

**Status:** Proposed (2026-12-09)   **Last verified against:** e8e8c886
**Depends on:** 2026-12-04-tech-debt/06-streaming-loop, 2026-12-04-tech-debt/08-device-sessions   **Supersedes:** none   **Related findings:** none

## Start here
Builds one shared off-clock 2D laser frame rasterizer (`[x y r g b]` → `int[]` / `ByteBuffer` BGRA/RGB) that powers both:
- **CITP** (`224.0.0.180:4809` UDP multicast + TCP PINF/MSEX) so lighting desks & visualizers (Capture, Depence, Wysiwyg, grandMA3) see live cue thumbnails and laser preview streams; and
- **NDI** (`libndi` loaded dynamically via JDK 25 `java.lang.foreign`) for sending live laser output as an NDI video stream (P5a), plus optional NDI video-to-laser colour sampling / contour tracing (P5b).

Ready after `Q-PR-1` and `Q-PR-6`.

## 1. Current behaviour (`file:line`)
- `src/laser_show/services/frame_service.clj:569-624` computes per-projector `laser-frames` delays (`:composed`) and JavaFX preview strokes (`:preview`) inside `show_clock/tick!` (`services/show_clock.clj:265-279`).
- `src/laser_show/backend/streaming_engine.clj:609` maintains low-rate projector thumbnails only for in-app UI cards.
- No raster framebuffer encoder, no CITP protocol codec/socket, and no NDI binding exist anywhere in `src/` or `deps.edn`.

## 2. Root cause
Laser frames are 1D lists of `[x y r g b]` vector vertices (`[-1..1]` XY, `[0..1]` RGB), whereas CITP/MSEX and NDI require 2D pixel buffers (JPEG/RGB888/BGRA8888) produced asynchronously off the 60 Hz `show-clock` thread so video encoding never drops projector scan frames.

## 3. Reuse / extend
| Existing thing (`file:line`) | How it's reused |
|---|---|
| `animation/show_time.clj:682-695` (`latest`) & `show_clock.clj:265-279` | Media worker reads the already-published snapshot (`:composed` / `:cues` / `:preview`) without touching or slowing `show-clock`. |
| `animation/types.clj` (`X Y R G B` constants), `output/api.clj:30-34` | Reuse point coordinates and blanking checks (`blanked?`) for Bresenham / anti-aliased line rasterization + beam glow. |
| `routing/targets.clj` & `state/domains.clj:410-519` | CITP MSEX element library exposes grid cues (`[:chains :cue-chains]`) and shows (`[:chains :shows]`) with stable IDs and names. |
| `common/worker.clj`, `common/timing.clj` | Dedicated `citp-worker` and `ndi-worker` threads using `park-until` (no `Thread/sleep`). |

## 4. Changes per namespace
- `laser-show.services.rasterizer` (**NEW**):
  - Pure, type-hinted (`^floats`, `^ints`, zero-reflection) 2D laser vector-to-BGRA rasterizer: clears reusable `int[]` buffer (`BGRA` / `RGB`), draws lit segments (`not blanked?`) with optional bloom/beam-dot pass, and encodes JPEG (`javax.imageio.ImageIO`) for CITP thumbnails/MSEX `StFr` frames.
  - Supports arbitrary target resolution (e.g. `160x120` CITP thumbnails, `320x240` MSEX preview, `1280x720` / `1920x1080` NDI).
- `laser-show.citp.codec` (**NEW**):
  - Pure CITP 1.0 packet encoder/decoder (little-endian `"CITP"` header: cookie, version `1.0`, request index, total size, message part count/index, content type `"PINF"` / `"MSEX"`):
    - **PINF:** `PNam` (Peer Name over UDP multicast `224.0.0.180:4809` + TCP listener port).
    - **MSEX (1.0 / 1.2):** `CInf` (Server Info), `LSta` (Layer Status), `GElI` / `ElIn` (Element Library & Cue Thumbnails), `GETh` / `ElTh` (Element Thumbnail JPEG), `GVSr` / `VSrc` (Video Sources: Master + per-projector/zone streams), `RqSt` / `StFr` (Streaming Frame JPEG/RGB8).
- `laser-show.citp.server` (**NEW**):
  - Manages UDP `224.0.0.180:4809` PINF beacon (`1 Hz` via `park-until`), TCP listener for console/visualizer connections, and per-client frame stream throttle (`<= 30 fps`).
- `laser-show.ndi.ffi` (**NEW**):
  - Thin JDK 25 `java.lang.foreign` (`Linker`, `SymbolLookup`, `Arena`) wrapper searching standard OS `libndi` paths (macOS `/Library/NDI SDK for Apple/lib/...`, Windows `Processing.NDI.Lib.x64.dll`, Linux `libndi.so`).
  - Exposes `available?`, `initialize!`, `create-send`, `send-video-bgra!`, `destroy-send`, `create-find`, `find-sources`, `create-recv`, `capture-video-bgra!`. Fails gracefully (`{:available? false :reason ...}`) if NDI Runtime is absent.
- `laser-show.ndi.service` (**NEW**):
  - **P5a (NDI Out):** Dedicated `common.worker` rasterizing selected source (`:master` or `:projector/<id>`) at configured resolution/FPS (`30` or `60`) into reusable off-heap `MemorySegment` passed to `ndi.ffi/send-video-bgra!`.
  - **P5b (NDI In — Video-to-Laser):** Optional NDI receiver sampling downscaled `64x64` / `128x128` BGRA frames into lock-free `!ndi-frames` atom, usable by a new `:ndi-sample` colour modulator/effect or simple luminance-contour trace preset in `animation/`.
- `laser-show.events.handlers.media_protocols` (**NEW**) & `laser-show.views.components.media_settings` (**NEW**): Settings cards for CITP (Enable, Peer Name, Connected Consoles count, FPS) and NDI (Runtime status, Enable Send, Source Name, Resolution, FPS, Enable Receive source picker).

## 5. State placement
| Key / path | Lives in | Written by | Undo/dirty? |
|---|---|---|---|
| `[:config :media :citp]` `{:enabled? false :peer-name "LaserShow" :fps 25 :thumb-size 128}` | Document prefs (`persistent.clj:75`) | `events/handlers/media_protocols.clj` | Saved, not undoable |
| `[:config :media :ndi]` `{:send-enabled? false :source-name "LaserShow" :target :master :width 1280 :height 720 :fps 30 :recv-source nil}` | Document prefs (`persistent.clj:75`) | `events/handlers/media_protocols.clj` | Saved, not undoable |
| `[:backend :citp]` `{:running? false :tcp-port nil :peers [] :error nil}` | Session (`domains.clj:521`) | `events/handlers/media_protocols.clj` | Never saved |
| `[:backend :ndi]` `{:runtime-available? false :sending? false :sources [] :error nil}` | Session (`domains.clj:521`) | `events/handlers/media_protocols.clj` | Never saved |
| `citp/!peers` & `ndi/!native` & `ndi/!ndi-frames` | Runtime atoms | `citp-worker` / `ndi-worker` | Never saved |

## 6. Events and effects
| Event / effect key | Exists? | Dispatched from (`file:line`) | Pure? |
|---|---|---|---|
| `:citp/start`, `:citp/stop`, `:citp/set-config` | **NEW** | `views/components/media_settings.clj` | Pure handler → `:citp/sync` effect |
| `:ndi/start-send`, `:ndi/stop-send`, `:ndi/refresh-sources`, `:ndi/set-recv` | **NEW** | `views/components/media_settings.clj` | Pure handler → `:ndi/sync` / `:ndi/find` effects |
| `:citp/sync`, `:ndi/sync`, `:ndi/find` | **NEW** | `events/core.clj:955` | Side effects |

## 7. Data examples and invariants
- **CITP PINF `PNam` header:**
  - `Cookie = "CITP"`, `Version = 1.0`, `ContentType = "PINF"`, `PINF ContentType = "PNam"`, `ListeningPort = uint16`, `Category = "Media Server"`, `Name = "LaserShow\0"`.
- **Rasterizer input → output:**
  - Frame `[[-1.0 0.0 0 0 0] [0.0 0.0 1 0 0] [1.0 0.0 1 0 0]]` on `4x4` buffer → middle scanline pixels set to `0xFFFF0000` (opaque red), non-lit first segment stays background `0x00000000`.
  - Non-finite point `[##NaN 0.0 1 1 1]` → skipped safely, never throws.
- **Performance & isolation invariants (`planning-guide.md` rule 9):**
  - Rasterization + JPEG/NDI submission runs strictly on `citp-worker` / `ndi-worker`, **never** on `show-clock` (`60 Hz`) or `streaming-engine` threads.
  - Per-frame rasterization reuses preallocated `int[]` / off-heap `MemorySegment` buffers (zero per-frame large array allocations; exact allocation benchmarked once implemented, *unverified* until measured).

## 8. Tests
- `laser-show.services.rasterizer-test/draws-lit-segments-and-skips-blanked-test` (fixture: synthetic laser point frames + non-finite guard)
- `laser-show.citp.codec-test/pinf-and-msex-packet-roundtrip-test` (fixture: byte buffers for `PNam`, `CInf`, `GElI`, `ElTh`, `StFr`)
- `laser-show.citp.server-test/loopback-tcp-msex-handshake-test` (fixture: localhost TCP client requesting `CInf` + `GVSr` + `StFr`)
- `laser-show.ndi.ffi-test/missing-runtime-reports-unavailable-test` (fixture: nonexistent `libndi` path returns `{:available? false}` cleanly without `UnsatisfiedLinkError` escaping)

## 9. Out of scope / alternatives considered
- **Spout / Syphon:** Excluded (not requested; NDI covers cross-platform video transport across macOS/Windows/Linux).
- **Bundling NDI binaries in repo:** Rejected (`Q-PR-6 ★`) due to footprint and license redistribution terms.
