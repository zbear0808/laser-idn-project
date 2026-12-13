# As built: lane `p2-smpte` (P2 S1–S9, C1–C3)

**Branch:** `protocols/p2-smpte`, worktree `protocols-p2-smpte`, based on `protocols/plan` `89d2dd63` (origin/master `564541e4`). **Plan:** `02-phase-p2-smpte-timecode.md`. Not merged, not pushed.

## Commits

| Commit | Step | What |
|---|---|---|
| `d05d26fd` | S1 | The position model (`position`, `status`, `mirror-status`, `stopped-seconds`) moves from `input.mtc` to the new `input.timecode-hub`; `:last-qf-ns` → `:heard-ns`; kondo `device-io` gains `input\.(ltc|timecode-hub|midi-clock)` |
| `6651b172` | S2 | `[:config :timecode]` (prefs; `prefs-config-keys`, `machine-config-keys`; default show regenerated), `resolve-position` (source, offset, freewheel read with `finite-in`), chase input `:timecode`, readout at `[:backend :timecode]` with `:source` and `:level`, `subs/timecode-status` |
| `474166cb` | C1, C2 | System real-time reaches the new `input.midi-clock` before the channel filter; `midi/mmc-command`; MMC from the SysEx handler |
| `4a62fe5e` | C3 | The show clock mirrors the clock (`:midi-clock`, `[:backend :input :midi :clock]`); the status handler follows tempo and applies each command once; `:timing/midi-clock-sync`; three switches in `[:config :midi]`; the MIDI Clock card |
| `e3fd48cd` | S3 | The pure LTC decoder `input.ltc/step-samples`; the encoder `test-support.ltc` |
| `4fae83b3` | S4 | The audio line (`list-inputs`, `open-line!`, `read-loop!`, `close-line!`) and `:ltc/list`, `:ltc/open`, `:ltc/close` on the devices worker, reader thread `ltc-capture` |
| `a9a836d7` | S5 | `events/handlers/timecode.clj` (routed `"timecode"`), the three effects, `:timecode/sync` at start-up, New and Open |
| `c28ba597` | S6 | The Timecode card; MTC from the chosen input only (Q-PR-2-e) |
| `8d10d664` | S7 | `timecode-hub/on-artnet-tc! [fields now-ns]` and `step-artnet`; the show clock hands the hub LTC's decoder |
| `d9644ac8` | S8 | `subs/timecode-chip`; chips and tooltips say timecode and name the source |
| `a71ca7ee` | S9 | README; manual checks H17 (LTC) and H18 (MIDI Clock and MMC) |
| `ed422cbd`, `572b1198` | — | Deslop: `next-frame` and `missing-drop-frame?` in one place; `ltc/level` dropped (the hub reads `:level`) |

## Tests run (focused, `mac-arm`; all green at `572b1198`)

- Red first, then green, per step (each commit body names its red run): `timecode-hub-test` (S2, S7: no var), `midi-test` C1 and MMC tests (5 assertions: the decoder never heard them), `timing-handlers-test` C3 (10 assertions), `ltc-test` (S3: no namespace), `devices-test` LTC tests (S4: 7 assertions, from a 1-channel fake and before `:ltc/*` behaved), `timecode-handlers-test` (S5: no route), `midi-test/mtc-from-the-chosen-input-only-test` (S6). S1 is a refactor: its pins were green before and after. The two TestFX namespaces were written after their views, not red first.
- Unit: `input.mtc-test`, `input.midi-test` (19), `input.midi-clock-test` (4, walk `MIDI_CLOCK_FUZZ_SEED(S)`, 20 default seeds), `input.timecode-hub-test` (5), `input.ltc-test` (11), `input.ltc-property-test` (12 default seeds; 40 by hand once), `input.devices-test` (16, walk `LTC_LINE_FUZZ_SEED(S)`, 5 default seeds), `events.timecode-handlers-test`, `events.timing-handlers-test`, `timing-handlers-link-test`, `events.core-test`, `menu-file-handlers-test`, `menu-handlers-test`, `menu-system-handlers-test`, `open-recent-handlers-test`, `history-handlers-test`, `step-grid-handlers-test`, `services.show-clock-test`, `show-clock-replay-test`, `open-sweep-test` (fixture gains the timecode offset, freewheel and LTC channel, read through the real hub), `frame-service-test`, `animation.show-time-test`, `timeline.playback-test`, `transport-walk-test`, `state.persistent-test`, `state.history-test`, `subs-test`, `views.chrome-reads-test`, `docs-test`, `comments-test`.
- TestFX headless: `timecode-settings-test` (2), `midi-clock-settings-test` (1), `settings-test`, `app-lifecycle-test` (16), `shows-tab-test`, `timeline-editor-test`, `shows-cdj-views-test`, `timeline-toolbar-test`, `rekordbox-import-test`.
- kondo `src test scripts` and `dev` at `--fail-level warning`: 0 warnings. `clj -M:mac-arm:reflection`: passed, no baseline change.
- Not run (the integrator's): the full unit and UI suites, `LTC_FUZZ_SEEDS=200`, `MIDI_CLOCK_FUZZ_SEEDS=200`, `LTC_LINE_FUZZ_SEEDS=200`.

## Specifications used (kept in `/Users/zubair/Documents/github/laser-idn-worktrees/specs/`, not committed)

- **ITU-R BR.780-2 (04/2005)**, free from itu.int (`R-REC-BR.780-2-200504-W!!PDF-E.pdf`; withdrawn 2019, the free text of SMPTE ST 12-1's LTC): §1.3 drop frame, §5.2 BCD time address, §6.1 80-bit codeword, §6.6 sync word, §6.8 biphase mark, §6.10 reference datum, Tables 2, 4, 5. **EBU Tech 3097** (tech.ebu.ch) downloaded as a cross-check. SMPTE ST 12-1 itself (paywalled) not read; libltc not used.
- **MIDI 1.0 Detailed Specification 4.2.1 (1996)** (ccrma.stanford.edu mirror): System Real Time Messages, Start or Continue Messages, Stop Message, Priority of Commands. **The Complete MIDI 1.0 Detailed Specification 96.1, 3rd ed.**: Universal SysEx Device ID (7F all-call), Table VIIa (06 nn MMC Commands).
- **MIDI Machine Control 1.00, RP-013 (January 1992)**: in `complete-midi-96-1-3.pdf`, PDF pages 196–305, as scanned pages with no text layer (the lane first missed it and took the command bytes from secondary sources; they match). Read rendered: §2 Device Identification (p. 3), Data Lengths (p. 5), Command Message Syntax (p. 6), §5's command list and 01 STOP, 02 PLAY, 03 DEFERRED PLAY (p. 20). PDF page = RP page + 201.
- **Art-Net 4, Protocol Release V1.4, Document Revision 1.4dp, 23/10/2025** (art-net.org.uk/downloads/art-net.pdf): ArtTimeCode packet definition (StreamId 0 master, field ranges, Type 0–3).

Clauses with a test: biphase mark polarity-free (§6.8, `inverted-signal-decodes-test`); sync word both ways (§6.6, `reverse-play-decodes-test`); the frame begins at bit 0 (§6.10, `decodes-every-rate-test`); BCD (§5.2, `invalid-bcd-is-dropped-and-counted-test`); drop frames 00/01 omitted (§1.3, `drop-frame-flag-reads-29.97-test`, and the Art-Net DF case); Start/Continue wait for the next clock, Stop at once, a Stop cancels a pending Start (`start-waits-for-the-next-clock-test`); redundant commands ignored (Priority of Commands, `a-transport-command-applies-once-test`); real-time has no channel (`system-real-time-passes-the-channel-filter-test`); ArtTimeCode ranges, Type, StreamId (`artnet-timecode-test`). Received data out of range is dropped and counted (`:dropped` in the LTC and Art-Net decoders).

## Deviations and why

- **`current` takes the decoders** (`timecode-hub/current [config decoders]`, the show clock passes `{:mtc (mtc/decoder) :ltc (ltc/decoder)}`; the hub adds its own Art-Net one). `input.mtc` needs the hub's `stopped-seconds` for its gap re-anchor and `input.ltc` its `next-frame`, so the hub can't require them: the plan's `current [config]` reading `@mtc` and `@ltc` would be a require cycle.
- **Start/Continue apply at the next Timing Clock** (MIDI 1.0), not at once as §7.4's row 3 shows. **Redundant commands are ignored** against the app's transport (a Start while playing, a Stop while stopped), per Priority of Commands.
- **The MIDI Clock tempo is reported at most every 250 ms** (a new state or command at once): a mean of 24 USB-jittered ticks moves by ±0.2 BPM, and a report per change would send a status every tick. Tempos outside tap tempo's 40–300 BPM read nil.
- **Art-Net: one packet locates (stopped), two in a row (one frame apart, within 250 ms) run.** The plan says each packet is the frame now (+0) but not when a lone packet plays; this is the conservative reading.
- **LTC reverse anchor:** a reversed codeword is seen 16 bits after its bit 0 (when the next sync word arrives), so its anchor is the frame's start less 16 bits; §7.1 row 4's "+0" is at bit 0.
- **Fake audio line:** tests stand in for the line with `with-redefs` on `ltc/list-inputs`, `open-line!`, `read-loop!`, `close-line!` (as `devices-test` does for OSC), not the plan's private `!line-source`. `devices/open-ltc` is new (what LTC line is open); `open-ports` is unchanged.
- **No list on the card's first show:** the Refresh button lists, and picking LTC lists too (as MIDI's card does it, by button).
- **Manual checks H17 and H18**, not H16 and H17: H16 is taken.
- **Files outside the lane table:** `timeline/playback.clj` (one docstring naming the moved fn), `views/components/show_table.clj` and `views/components/visual_editors/timeline/{toolbar,inspector}.clj` (S8's words; the plan named `timeline_editor.clj`, whose chip moved to `toolbar.clj`), `resources/default-show/project-metadata.edn` (regenerated: the new `:timecode` default), `test/laser_show/test_support/source_comments.clj` (spec names `ITU-R BR.780-2` and `Art-Net 4` in the citation regex), and the tests whose pins moved to `[:backend :timecode]`.

## Fix round (after the wave-1 reviews, `review/wave1-p2-*.md`)

Merged `protocols/integration` at `7cd2209c`. Each fix test-first (the red run is in its commit):

| Commit | Fix |
|---|---|
| `9420d0ca` | Clock Start/Continue and MMC Play (and Deferred Play) never play while BLACKOUT holds; Stop, MMC Stop, Pause still stop (`Safety-reviewed:`) |
| `3b25b557` | MMC answers all-call 7F and an optional device ID 0–126 (Q-PR-2-f, RP-013 §2 Device Identification): `[:config :midi :mmc-device-id]`, `midi/mmc-device-id`, the field `midi-mmc-device-id-field`, the open-sweep fixture |
| `535557cd` | `midi/mmc-commands` reads the whole command string by RP-013 §2's Data Lengths; Deferred Play is Play (§5 03); the spec's `<RECORD EXIT> <PLAY>` is a test |
| `f8794cfc` | A MIDI Clock and MMC input, Any input by default (Q-PR-2-i): `[:config :midi :clock-input]`, the combo `midi-clock-input` |
| `9ad09750` | One reader of the saved LTC channel (`input.status/ltc-channel`, `saved-ltc-line`) for the handler, the worker and the card |
| `0d421465` | An unplugged LTC input reads `:lost` ("Input lost: press Refresh"); Refresh reopens the saved line while LTC is the source; the line walk gains a refresh step and a shrink, and loses its sleeps |
| `dac3a7d9` | The show clock reads the sources at the tick's `now-ns`; `timecode-hub/current` and `midi-clock/current` are gone |
| `12f3f56a` | The offset and freewheel ranges are named once, in `input.status` (the card can't require the hub, a device namespace) |
| `d8d4725b` | `next-frame` and `missing-drop-frame?` move to `timeline/timecode.clj`; `next-frame` wraps at 24 h |
| `43b42319` | Quality nits (stop-ltc!'s join time, open-ltc! split, `subs/link-sync-enabled?` deleted, the UI assertion that couldn't fail) |

Departures the owner took (as built):
- **LTC timing tolerance (Q-PR-2-g):** ITU-R BR.780-2 §6.14.3's 1 % binds the source; the decoder is looser so a sound card's resampling loses no frames (a half bit under 0.75 of the tracked period, a whole one under 1.5, the bit rate within 1728–2640 bit/s). Written in `ltc.clj`'s docstring too.
- **Start is Continue plus a beat align (Q-PR-0-c ★):** MIDI 1.0's Song Position Pointer section has Start set the song position to 0; the app has no song position to reset (SPP and MMC Locate are out of scope), so Start plays from where the transport is and lines up the beat; Continue plays without aligning.
- **MMC device ID:** a saved ID out of 0–126 is no ID (not clamped onto another device's).
- **MMC segmentation** (RP-013 §2 Segmentation, COMMAND SEGMENT) isn't reassembled: a segment is a variable-length command, skipped by its count.

## What's left

- Art-Net appears in the source list only when a show already picked it; P3's node should show it once it exists, and call `on-artnet-tc!`.
- No contract doc: P2's phase file names none; the spec editions and the SHOULDs not followed are here.
- SHOULDs not followed: MIDI Active Sensing (optional for receivers) isn't tracked; LTC polarity-correction and unused flag bits aren't checked (transmitter rules).
- H17, H18 need hardware.

## Requests for other lanes (the integrator)

- `p3a-codecs` and `p3a-node`: `test/laser_show/test_support/source_comments.clj`'s `spec-citation` now names `Art-Net 4`; keep it when both add names. P3a-9 calls `(laser-show.input.timecode-hub/on-artnet-tc! fields (System/nanoTime))`; `timecode_settings.clj`'s `source-row` lists `:artnet` only when picked: change `(cond-> [:mtc :ltc] (= :artnet source) (conj :artnet))` to `[:mtc :ltc :artnet]` when the node lands.
- AGENTS.md directory table, `input/` row: add "the timecode hub (`timecode_hub.clj`: MTC, LTC, Art-Net timecode, one position), LTC from audio (`ltc.clj`), MIDI Clock and MMC (`midi_clock.clj`)".

## Questions for the owner

All answered (round 2, `00-overview.md`: Q-PR-2-f, g, h, i). Open from the spec review, not built: an outside LTC clip as an oracle (review specs #9), and stamping Start's align at its clock's time rather than one event round trip later (review specs #10).
