# Phase P2: Unified SMPTE Timecode & LTC Input

**Status:** Proposed (2026-12-09)   **Last verified against:** e8e8c886
**Depends on:** 2026-12-04-tech-debt/08-device-sessions   **Supersedes:** none   **Related findings:** 03-timeline-and-sync UX

## Start here
Adds native **SMPTE LTC** (Linear Timecode over audio input) and **Art-Net Timecode (`OpTimeCode`)** alongside existing MTC (`input/mtc.clj`), generalizing timeline chase from MTC-only to a unified timecode hub. Ready after `Q-PR-4`.

## 1. Current behaviour (`file:line`)
- `src/laser_show/timeline/timecode.clj:9-122` already implements full SMPTE math (`frame-rates` `[24 25 29.97 30]`, `drop-frame?`, `seconds->tc`, `tc->seconds`, `format-tc`, `parse-tc`, `tc-start`).
- `src/laser_show/input/mtc.clj:19-205` decodes MIDI quarter-frames and full-frame SysEx into `!state` and exposes `(mtc/current)` returning `{:state (:running|:freewheel|:stopped) :seconds double :fps 24|25|29.97|30 :tc {:hh :mm :ss :ff}}` (`:142-203`).
- `src/laser_show/timeline/playback.clj:76-92,164-187` checks `chases-mtc?` (`= :mtc (:timeline/chase cue)`) and runs `apply-chase` against that `{:state :seconds}` map.
- `src/laser_show/services/show_clock.clj:244-252` only samples `(mtc/current)` into `chase-inputs {:mtc mtc-pos ...}`.
- No audio capture (`javax.sound.sampled.TargetDataLine`), LTC bi-phase mark decoder, or timecode offset/freewheel UI exists (`03-timeline-and-sync.md:56,123`).

## 2. Root cause
Timecode chase math in `timeline/playback.clj` and `timeline/timecode.clj` is already source-agnostic, but `show_clock.clj:244` and `playback.clj:76-92` hardcode `:mtc` instead of reading a unified timecode hub (`:mtc | :ltc | :artnet`).

## 3. Reuse / extend
| Existing thing (`file:line`) | How it's reused |
|---|---|
| `timeline/timecode.clj:9-122` | Reuse `frame-rates`, `drop-frame?`, `tc->seconds`, `format-tc`, `parse-tc`. |
| `input/mtc.clj:142-203` | Keep MTC lock-free decoder; `timecode_hub` wraps `(mtc/current)` as the `:mtc` source. |
| `timeline/playback.clj:76-92,164-187` | Extend `chases-mtc?` / `chases-timecode?` (`#{:mtc :timecode}`) and `apply-chase` without changing `chase-beat` math (`:137-143`). |
| `services/show_clock.clj:244-280` | Replace `(mtc/current)` with `(timecode-hub/current config)` (applies `:offset-ms` and `:freewheel-ms`). |
| `common/worker.clj`, `common/timing.clj` | Host the `TargetDataLine` audio reader thread cleanly without `Thread/sleep`. |

## 4. Changes per namespace
- `laser-show.input.ltc` (**NEW**):
  - Pure SMPTE LTC frame decoder: zero-crossing edge detector + adaptive half-bit / full-bit period tracker for bi-phase mark (Manchester) encoding (`24/25/29.97/30 fps`, 80 bits/frame), sync word `0xBFFD` (`0011 1111 1111 1101` bit pattern) forward/reverse detection, BCD frames/seconds/minutes/hours + drop-frame bit (`bit 10`) + colour-frame bit (`bit 11`).
  - `list-audio-inputs` (`AudioSystem/getMixerInfo` supporting 16-bit signed PCM mono/stereo `TargetDataLine`), `start-capture!` / `stop-capture!` on a dedicated `common.worker` thread, writing decoded frames to private lock-free `!state` (matching `mtc/position` `{:state :seconds :fps :tc}`).
- `laser-show.input.timecode_hub` (**NEW**):
  - Pure `resolve-position [source mtc-pos ltc-pos artnet-pos {:keys [offset-ms freewheel-ms]} now-ns]` selecting `:mtc`, `:ltc`, `:artnet`, or `:auto` (most recent active running stream) and applying finite `:offset-ms` (clamped `-5000..5000`) and `:freewheel-ms` (`0..5000`).
- `laser-show.timeline.playback` (existing, `src/laser_show/timeline/playback.clj:76-92,164-187`): Accept `:timecode` alongside legacy `:mtc` in `chases-timecode?` / `chases?`.
- `laser-show.services.show_clock` (existing, `src/laser_show/services/show_clock.clj:244-283`): Sample `(timecode-hub/current ...)`, pass into `chase-inputs {:mtc ...}` (or `:timecode`), and emit throttled `:timecode/status` (replacing `:mtc/status`).
- `laser-show.events.handlers.timing` (existing, `src/laser_show/events/handlers/timing.clj:283`): Add `:timecode/set-source`, `:timecode/set-offset`, `:timecode/set-freewheel`, `:timecode/ltc-start`, `:timecode/ltc-stop`, `:timecode/ltc-refresh-devices`.
- `laser-show.views.components.timecode_settings` (**NEW**): Settings section under `EXTERNAL SYNC` (`views/tabs/settings.clj:45`) for source (`MTC` / `SMPTE LTC` / `Art-Net TC` / `Auto`), audio input selector, channel L/R selector, signal level indicator, offset ms, freewheel ms, and live `HH:MM:SS:FF @ fps` readout.

## 5. State placement
| Key / path | Lives in | Written by | Undo/dirty? |
|---|---|---|---|
| `[:config :timecode]` `{:source :mtc :ltc-device nil :ltc-channel 0 :offset-ms 0 :freewheel-ms 500}` | Document prefs (`persistent.clj:75`) | `events/handlers/timing.clj` | Saved, not undoable |
| `[:backend :timecode]` `{:active-source nil :state :stopped :fps nil :text nil :ltc {:running? false :devices [] :peak 0.0 :error nil}}` | Session (`domains.clj:521`, replaces/aliases `:mtc` readout) | `events/handlers/timing.clj` | Never saved, never undone |
| `ltc/!state` & `timecode-hub/!artnet-state` | Runtime atoms | Audio thread / Art-Net `OpTimeCode` callback | Never saved |

## 6. Events and effects
| Event / effect key | Exists? | Dispatched from (`file:line`) | Pure? |
|---|---|---|---|
| `:timecode/set-source`, `:timecode/set-offset`, `:timecode/set-freewheel` | **NEW** | `views/components/timecode_settings.clj` | Pure handler |
| `:timecode/ltc-start`, `:timecode/ltc-stop`, `:timecode/ltc-list` | **NEW** | `views/components/timecode_settings.clj` + `:input/sync` | Pure handler → `:timecode/ltc-open` / `:close` / `:list` effects |
| `:timecode/ltc-open`, `:timecode/ltc-close`, `:timecode/ltc-list` | **NEW** | `events/core.clj:950` | Side effect (`AudioSystem` / `ltc` worker) |

## 7. Data examples and invariants
- **LTC decoder input → output:**
  1. Synthetic 48 kHz PCM `short[]` encoding 10 consecutive 25 fps LTC frames (`01:02:03:00`..`01:02:03:09`, `0xBFFD` sync word) → `{:state :running :fps 25 :tc {:hh 1 :mm 2 :ss 3 :ff 9} :seconds 3723.36}`.
  2. 29.97 DF stream with bit 10 = 1 → `:fps 29.97`, drop-frame math via `tc/tc->seconds` (`timecode.clj:76`).
  3. Signal drops for 300 ms with `:freewheel-ms 500` → `:state :freewheel`, extrapolated `:seconds`; at 600 ms → `:state :stopped` (chased cue goes dark in `playback/apply-chase`).
- **Invariants:**
  - Audio thread never touches app state or cljfx event queue (`mtc.clj:10-12` pattern).
  - Non-finite `:offset-ms` / `:freewheel-ms` sanitized with `cue-timing/finite`.
  - No `Thread/sleep` (`AGENTS.md`); `TargetDataLine/read` blocks naturally on audio DMA buffer and exits promptly on `.stop`/`.close`.

## 8. Tests
- `laser-show.input.ltc-test/biphase-decode-all-framerates-test` (fixture: pure Clojure synthetic 48 kHz PCM generator for 24, 25, 29.97 DF, 30 fps + phase inversion + ±3% varispeed)
- `laser-show.input.ltc-test/freewheel-and-stop-test` (fixture: gap > `:freewheel-ms` transitions `:running -> :freewheel -> :stopped`)
- `laser-show.input.timecode-hub-test/source-selection-and-offset-test` (fixture: MTC + LTC + Art-Net positions with positive/negative `:offset-ms`)
- `laser-show.timeline.playback-test/timecode-chase-source-test` (fixture: cue with `:timeline/chase :timecode` chasing LTC position)

## 9. Out of scope / alternatives considered
- **LTC generation (timecode output):** Deferred; app acts as timecode follower (`Q-PR-4`), though pure LTC byte/PCM synthesis in `input/ltc.clj` makes future LTC out straightforward.
- **Native `libltc` JNI:** Rejected (`Q-PR-4 ★`); pure Java bi-phase mark decoding on 48 kHz PCM requires ~180 lines and works on every JVM platform.
