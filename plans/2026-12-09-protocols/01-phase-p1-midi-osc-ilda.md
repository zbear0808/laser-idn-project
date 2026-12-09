# Phase P1: MIDI Feedback & Clock, OSC Feedback & Wildcards, ILDA Export

**Status:** Proposed (2026-12-09)   **Last verified against:** e8e8c886
**Depends on:** 2026-12-04-tech-debt/03-input-mapper, 2026-12-04-tech-debt/08-device-sessions, 2026-12-03-controls-map   **Supersedes:** none   **Related findings:** 06-input-mapping UX IN-7, 13-features-registries #4 (F-5)

## Start here
Completes the three protocols already partially shipped (**MIDI**, **OSC**, **ILDA**). Ready to implement once `Q-PR-1`, `Q-PR-5`, and `Q-PR-7` are confirmed.

## 1. Current behaviour (`file:line`)
- **MIDI:** `src/laser_show/input/midi.clj:19-161` opens `javax.sound.midi.MidiDevice` transmitters for input only (`midi-msg->event` `:66-80`, `open-input!` `:139-161`). `input/devices.clj:45-203` stores only `:midi` input transmitters in `!registry`. No `MidiDevice` receivers (`MidiSystem/getMidiDeviceInfo` with `maxReceivers != 0`) are listed or written to. MIDI Clock (`0xF8` / `0xFA` / `0xFB` / `0xFC`) and MMC (`7F <id> 06 <cmd> F7`) are ignored (`midi.clj:66-122`).
- **OSC:** `src/laser_show/input/osc.clj:14-171` runs `overtone.osc/osc-server` for UDP receive only (`open-server!`). `osc-msg->events` (`:110-122`) performs exact lookup `(get address-mappings (:path msg))` (`:78`); OSC glob patterns (`/grid/*/*`, `/cue/?/fire`) are ignored as unmapped. No `osc-client` / feedback sender exists.
- **ILDA:** `src/laser_show/animation/ilda.clj:23-332` decodes `.ild` formats `0, 1, 2, 4, 5` (`:29`) into clips (`state/ilda_files.clj:16-74`, `events/handlers/ilda.clj:14-50`). There is no `.ild` encoder/export, and hardware DB-25/USB ILDA DACs rely on external API-1 add-on jars (`output/addons.clj`, `docs/OUTPUT_DRIVERS.md`).

## 2. Root cause
1. Input-only assumptions in `input/devices.clj` (`!registry` has no output endpoints) and `events/handlers/input.clj` (no state-diff feedback emitter).
2. `osc.clj` lacks an OSC address pattern matcher (`*`, `?`, `[a-z]`, `{a,b}`) and outbound UDP client lifecycle.
3. `animation/ilda.clj` was scoped to clip import (`c2c27610`), leaving `.ild` export unbuilt.

## 3. Reuse / extend
| Existing thing (`file:line`) | How it's reused |
|---|---|
| `input/midi.clj:19-34`, `input/devices.clj:179-203` | Mirror `list-devices` for `MidiDevice` receivers (`maxReceivers != 0`) and register outbound endpoints in `devices/!registry`. |
| `input/osc.clj:12-54,110-122` | Reuse `overtone.osc` (`o/osc-client`, `o/osc-send`) and extend `osc-msg->events` with compiled pattern matching when exact lookup misses. |
| `triggers/bindings.clj:25-29`, `vibes/faders.clj:22-40` | Derive LED/pad/fader feedback values directly from `[:playback :active-cues]`, `[:config :input :trigger-map]`, `[:config :input :macro-map]`, and `[:timing :bpm]`. |
| `triggers/tap_tempo.clj`, `events/handlers/timing.clj:283` | Feed MIDI Clock `0xF8` (24 PPQN) into tap/clock follower when MIDI Clock Sync is enabled; feed MMC Play/Stop/Locate to `:transport/*`. |
| `animation/ilda.clj:23-48`, `state/ilda_files.clj`, `events/core.clj:895-925` | Reuse 32-byte ILDA header layout, `standard-palette`, and file chooser / write-file effects for `.ild` Format 4/5 export. |
| `output/api.clj:26-103`, `output/sample_format.clj:25-185` | Reused unchanged (`api-version` 1) for external USB/network ILDA DAC add-on jars (plus consolidation F-5 `:max-points-per-frame`). |

## 4. Changes per namespace
- `laser-show.input.midi_out` (**NEW**): `list-output-devices`, `open-output!`, `close-output!`, `send-note!`, `send-cc!`, `send-clock-tick!` (using `javax.sound.midi.ShortMessage`). Pure message builders `note-bytes`, `cc-bytes`, `feedback-messages`.
- `laser-show.input.midi` (existing, `src/laser_show/input/midi.clj:66-122`): Parse MIDI Real-Time `0xF8`/`0xFA`/`0xFB`/`0xFC` (when `:clock-sync?` enabled) and MMC SysEx (`7F <dev> 06 <cmd> F7`) into transport/clock events; preserve MTC path (`mtc.clj`).
- `laser-show.input.osc` (existing, `src/laser_show/input/osc.clj:76-122`): Add `compile-address-pattern` & `match-address-mappings` (exact match first O(1), then compiled OSC pattern match).
- `laser-show.input.osc_out` (**NEW**): `open-client!`, `close-client!`, `send-osc!` via `overtone.osc`, plus pure `feedback-packets` (cue active state, fader 1/2, BPM, tap pulse, blackout, current vibe name).
- `laser-show.events.handlers.feedback` (**NEW**): Pure diff fn `diff-feedback` comparing previous vs current `{:active-cues :vibes :blackout? :bpm :faders}` against `trigger-map` / `macro-map` / OSC feedback target; emits `:input/midi-send` and `:input/osc-send` effects throttled (`<= 30 Hz` for faders, immediate on cue/blackout edges).
- `laser-show.input.devices` (existing, `src/laser_show/input/devices.clj:45-203`): Track `:midi-out {}` and `:osc-client nil` in `!registry`; close cleanly in `release!`.
- `laser-show.animation.ilda_export` (**NEW**): Pure `encode-frame` (Format 4 3D or Format 5 2D true colour, BGR order, 32-byte header, `XY` clamped to `[-32768, 32767]`), `encode-frames` (all frames + mandatory 0-point EOF header), and `render-cue->ilda-bytes` (samples a cue/timeline at `export-fps` over `length-beats`, passing through `safety/apply-safety` and `frame_rules/sanitize-frame` when `:apply-safety? true`).
- `laser-show.events.handlers.ilda` (existing, `src/laser_show/events/handlers/ilda.clj:50`): Handle `:ilda/export` and `:ilda/exported`.
- `laser-show.views.components.midi_settings` & `osc_settings` (existing): Add output device / feedback host+port, clock/MMC toggles, and "Send test feedback" button; add File/Cue menu item "Export .ild…".

## 5. State placement
| Key / path | Lives in | Written by | Undo/dirty? |
|---|---|---|---|
| `[:config :midi :output-devices]` (`#{name ...}`) | Document prefs (`domains.clj:287`) | `events/handlers/input.clj` | Saved, not undoable |
| `[:config :midi :feedback-enabled? :clock-sync? :mmc-enabled?]` | Document prefs (`domains.clj:287`) | `events/handlers/input.clj` | Saved, not undoable |
| `[:config :osc :feedback {:enabled? false :host "127.0.0.1" :port 9001 :rate-hz 30}]` | Document prefs (`domains.clj:285`) | `events/handlers/input.clj` | Saved, not undoable |
| `[:backend :input :midi :connected-outputs]` / `:available-outputs` | Session (`domains.clj:536`) | `events/handlers/input.clj` | Never saved, never undone |
| `[:backend :input :osc :client-target]` | Session (`domains.clj:541`) | `events/handlers/input.clj` | Never saved, never undone |
| `feedback/!last-sent` | Runtime atom in `feedback.clj` | `events/core.clj` post-middleware / `show_clock` | Never saved |

## 6. Events and effects
| Event / effect key | Exists? | Dispatched from (`file:line`) | Pure? |
|---|---|---|---|
| `:input/midi-out-connect`, `:input/midi-out-disconnect` | **NEW** | `views/components/midi_settings.clj` | Pure handler → `:input/midi-out-open` / `:close` effects |
| `:input/osc-set-feedback` | **NEW** | `views/components/osc_settings.clj` | Pure handler → `:input/osc-client-sync` effect |
| `:input/midi-send`, `:input/osc-send` | **NEW** | `events/handlers/feedback.clj` (effect) | Side effect on `devices/submit!` |
| `:timing/midi-clock-tick`, `:transport/mmc` | **NEW** | `input/midi.clj` callback | Pure handlers (follow `wrap-safety-versions`, ignore clock when Link sync active) |
| `:ilda/export` | **NEW** | Cue context menu / Timeline toolbar | Pure handler → file save chooser + `:ilda/write` effect |
| `:ilda/write` | **NEW** | `events/core.clj:970` | Side effect (writes `.ild` bytes to disk) |

## 7. Data examples and invariants
- **OSC wildcard matching examples:**
  1. `"/grid/2/3"` against `{"/grid/*/*" {:type :trigger :id :grid-cell}}` → matches, binds `[:osc "/grid/2/3"]` / `:trigger :grid-cell`.
  2. `"/cue/0/fire"` with exact entry in `address-mappings` → exact entry wins over `"/cue/*/fire"`.
  3. `"/fader/1"` with `[##NaN]` → dropped (`nil`), never reaches `input/store`.
- **MIDI feedback examples:**
  1. Binding `{:source :midi :channel 0 :note 36} {:type :trigger-cue :target [0 0]}` while `[0 0]` active → `ShortMessage(NOTE_ON, 0, 36, 127)`.
  2. `[0 0]` stops → `ShortMessage(NOTE_ON, 0, 36, 0)`.
- **ILDA Format 5 2D frame export invariant:**
  - Frame header bytes `0..3 = "ILDA"`, byte `7 = 5`, bytes `24..25 = point-count`, bytes `30..31 = 0` (projector 0); final section has `point-count = 0` (EOF).
  - Every exported frame passes `cue-timing/finite` clamping and `frame_rules/sanitize-frame` when safety export is enabled; `animation/ilda/decode-frame` round-trips exported points within `1/32768` XY and `1/255` RGB tolerance.
- **USB-ILDA DAC invariant (`Q-PR-5 ★`):** Any external ILDA DAC add-on (EtherDream/Helios/ShowNET) implements `output.api/api-version 1` (`output/api.clj:26`), uses `compile-layout` / `encode-points!` (`output/sample_format.clj`), and caps frames via F-5 `:max-points-per-frame` (`13-features-registries.md:34-36`).

## 8. Tests
- `laser-show.input.midi-out-test/feedback-note-encoding-test` (fixture: mocked `MidiDevice$Receiver` recording `ShortMessage` bytes)
- `laser-show.input.midi-out-test/midi-clock-and-mmc-test` (fixture: `0xF8`/`0xFA`/`0xFC` and `F0 7F 7F 06 02 F7` byte arrays)
- `laser-show.input.osc-test/wildcard-pattern-matching-test` (fixture: `/grid/*/*`, `/cue/?/fire`, exact override, `##NaN` drop)
- `laser-show.input.osc-out-test/feedback-diff-throttle-test` (fixture: state transitions + UDP loopback receiver)
- `laser-show.animation.ilda-export-test/format4-and-5-roundtrip-test` (fixture: exported cue bytes fed back into `laser-show.animation.ilda/index` & `decode-frame`)

## 9. Out of scope / alternatives considered
- **OSCQuery HTTP/mDNS server:** Deferred beyond P1; wildcard + feedback covers TouchOSC/Lemur/ShowCockpit/MA3 immediately.
- **Bundling native `libusb` DAC drivers in core:** Rejected (`Q-PR-5 ★`); external add-on jars already isolate platform binaries (`output/addons.clj:129-159`).
