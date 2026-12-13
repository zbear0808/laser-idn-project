# Audit: 01-phase-p1-midi-osc-ilda.md

Read at `e8e8c886` (worktree `protocols-plan`, branch `protocols/plan`). Code read from the worktree; library behaviour read from the jars in `~/.m2` (midi-clj 0.5.0, osc-clj 0.9.0, unpacked to `/tmp/p1audit`). No suites, REPL or app run. `clj -M .agents/skills/next-plan/plans_check.clj` ran: the file's Depends-on targets resolve.

## Findings (most severe first)

### Blockers (fixed in the plan)

- **B1 (Read)**: the MIDI Clock design dispatched one event per `0xF8` (`:timing/midi-clock-tick`). That's 48–72 events a second on the event agent at 120–180 BPM, which AGENTS forbids for high-rate input. MTC already does it the right way: `input/midi.clj:103-104` sends quarter-frames to `mtc/on-quarter-frame!` (`input/mtc.clj:189-192`, a lock-free atom), and the show clock polls `mtc/current` (`services/show_clock.clj:244`). **Fix:** a lock-free `input.midi-clock` decoder, read each tick and mirrored in `:show-clock/status` (`show_clock.clj:162-183`, `show-time/status-paths`). Its handler follows the tempo and applies Start/Stop/MMC by command number. Nothing dispatches from the MIDI thread.
- **B2 (Read)**: clock bytes never reach a parser. midi-clj hands `0xF8` over as `{:status :timing-clock :command nil :channel 8}` (`overtone/midi.clj:167-178`, `:201-220`; `getChannel` is the low nibble). `create-midi-handler` lets only `:midi-time-code` skip the channel filter (`input/midi.clj:103-108`). So with a filter of `#{0}`, Clock (ch 8), Start (10), Continue (11) and Stop (12) are all dropped. **Fix:** route system real-time before the filter. Pin test S1 uses midi-clj's own `midi-msg`.
- **B3 (Read)**: `render-cue->ilda-bytes` in `animation/` can't be built. The only offline render is test-only `contact-sheet/cue-ticks` (`test/laser_show/test_support/contact_sheet.clj:257-293`). It copies `show_clock/tick!`, needs `services.frame-service` and `backend.multi-engine` (kondo `device-io`, banned in `pure-code`: `.clj-kondo/config.edn:156`, `:180-181`), and calls private `#'me/projector-frame` (`:301-307`). **Fix:** move it into a NEW `services.offline-render` and have the contact sheet call it. The encoder stays pure in `animation/ilda.clj`. Exporting "as sent" makes `projector-frame` public, which is safety-stage and needs the owner's yes (Q-PR-1-e).
- **B4 (Read)**: feedback ran as an `events/core` post-middleware diff, with `feedback/!last-sent` in `events/handlers/feedback.clj`. kondo bans `swap!`/`reset!` in handlers (`.clj-kondo/config.edn:183-190`). The faders live in the input store and the beat in `show-time/latest`, so neither is in event state, and the diff would run on every event. **Fix:** a pure `triggers.feedback` plus a 30 Hz `services.feedback` thread (park-until) that reads state and the snapshot. It sends through `devices/send-feedback!`, not the request queue.

### Should-fix (fixed in the plan)

- **S1 (Web + Read)**: the OSC wildcards were backwards. OSC 1.0 puts patterns in the incoming message and forbids `* ? [ ] { }` in method names (https://opensoundcontrol.stanford.edu/spec-1_0.html). The draft globbed the app's own mappings. osc-clj already ships the matcher (`overtone/osc/pattern.clj:252-333`), so "NEW `compile-address-pattern`" duplicated it. Now an owner question, Q-PR-1-c. Unmapped pattern messages become triggers with a pattern id today (`input/osc.clj:104-108`).
- **S2 (Read + Web)**: the MMC fixture `F0 7F 7F 06 02 F7` doesn't match the library. midi-clj's sysex `:data` has no `F0` (`overtone/midi.clj:235-241`; `mtc/full-frame?` reads it that way, `input/mtc.clj:110-117`). Command bytes checked against http://midi.teragonaudio.com/tech/mmc.htm.
- **S3 (Read)**: the F-5 dependency was stale. `:max-points-per-frame` is built (C-12: `docs/OUTPUT_DRIVERS.md:151`, `output/driver.clj:228-242`, `streaming_engine.clj:371`). The DAC stance should cite the add-ons that already exist: `laser-show-pangolin-addon` (FB3 over libusb, FB4 over TCP) and `laser-show-ildawave-addon` (H13). "ShowNET" was removed.
- **S4 (Read)**: wrong citations:
  - `events/core.clj:895-925` is the effect docstring, not a write-file effect. No write effect exists; `:ilda/write` is NEW.
  - `:ilda/write` was said to be dispatched from `events/core.clj:970`, which is `:ilda/read`'s registration.
  - "follow `wrap-safety-versions`" is about safety-zone versions (`events/core.clj:786`) and has nothing to do with clock ticks.
  - `events/handlers/timing.clj:283` is the `handle` dispatcher.
  - Test namespaces were wrong: they are `timing-handlers-test`, `events.handlers.input-test`, `ilda-handlers-test`.
- **S5 (Read)**: ILDA byte invariant: "bytes 30..31 = 0 (projector 0)" conflated projector (byte 30) and reserved (31). The blanking bit (§5.2.4, "SHALL write") and the last-point bit were missing, as were the 65,535-record and 65,535-frame limits (§4.2.6, §4.2.8) and the export fps (no IDTF field; the re-import plays at `ilda/default-fps` 30). IDTF §3.3 says a writer SHOULD also be able to write an indexed format, but the draft offered 4/5 only. That is now Q-PR-1-f.
- **S6 (Read)**: MIDI feedback can't pick a device. Binding keys carry no device (`triggers/bindings.clj:10-22`), and IN-7 already designed a richer light language (`ux-review/06-input-mapping.md:299-308`, Q7). The draft re-planned it without pointing there. Now Q-PR-1-a.
- **S7 (Read)**: planning-guide shape was missing:
  - no tier or contract statement;
  - no steps with checks, and no exit criteria;
  - no TestFX tests or `:id`s for the new Settings controls and the export dialog;
  - no seeded walks for the clock decoder or the feedback diff;
  - no `open-sweep-test` fixture for the saved feedback port;
  - no manual-checks list.

  All added.
- **S8 (Read)**: the clock tempo threshold. Link's `bpm-change-threshold` is 0.01 BPM (`input/link.clj:74`), so reusing it would follow every jitter. The plan now rounds the clock's mean tempo to 0.1 BPM.

### Nits

- `input/devices.clj` `submit!` runs listing and opening on one thread. Sending through it would put lights behind a slow listing. The plan now sends directly from the feedback thread (Read).
- osc-clj's `dispatch-msg` calls `.getHostName` on every message (`overtone/osc/peer.clj:122`): reverse DNS on the listener thread. That cost already exists today. Q-PR-1-d ★ relies on `:src-host`, so a lane should check it doesn't stall. *Unverified* (Read).
- I didn't verify TouchOSC's default ports (search hit a rate limit), so the plan's feedback port default is the app's own 9000 (`domains.clj:25`), not a TouchOSC claim.

## What I changed in `01-phase-p1-midi-osc-ilda.md`

- I rewrote it against the code:
  - Current behaviour now cites lines and library behaviour.
  - Depends-on: dropped tech-debt/03 (P1 doesn't touch the mapper or router). Tech-debt/08 is a soft dependency.
  - Related now points at IN-7 and at the ILDA import plan's out-of-scope note (`ea98ff56`).
- New owner questions Q-PR-1-a … f:
  - a: feedback target and light levels;
  - b: what MIDI Clock drives;
  - c: the meaning of an OSC pattern;
  - d: the OSC feedback target;
  - e: what Export writes, which touches the safety stage;
  - f: ILDA formats.
- New §7 tables: MIDI Clock, MMC, OSC, feedback, and ILDA bytes with worked records.
- §8 now names test vars, the pins first (oracle re-encode, a midi-clj-shaped message).
- §10 now has steps S1–S10 with checks, two lanes, merge notes and exit criteria.

## Cross-file changes (for the integrator)

- `00-overview.md`:
  - §1's ILDA row and Q-PR-5's context still say C-12 depends on "open consolidation F-5". It is built (`output/driver.clj:228-242`).
  - Q-PR-5 should name the existing Pangolin and ILDAWave add-ons and drop "ShowNET".
  - §4's P1 index lists `input/midi_out.clj`, `input/osc_out.clj` and `events/handlers/feedback.clj`. Replace them with `input/midi_clock.clj`, `triggers/feedback.clj`, `services/feedback.clj` and `services/offline_render.clj`. `animation/ilda_export.clj` becomes `animation/ilda.clj` (encode).
  - §5 needs `[:config :midi :outputs :clock-follow? :clock-transport? :mmc?]`; §6 should replace `:input/midi-send`/`:input/osc-send` (no longer effects).
  - §10's P1 lanes should take the file lists from P1 §10.
  - §9 still says "OSC wildcards" with mapping-side meaning.
- `02-phase-p2-smpte-timecode.md`: P2 replaces `(mtc/current)` at `services/show_clock.clj:244`, and P1 S3 adds `(midi-clock/current)` on the same line, so whichever merges second keeps both. MMC Locate and Song Position Pointer are left to P2's hub (P1 Q-PR-1-b C).

## New owner questions

Q-PR-1-a, Q-PR-1-b, Q-PR-1-c, Q-PR-1-d, Q-PR-1-e (safety-stage: makes `multi-engine/projector-frame` public under ★ A), Q-PR-1-f. Their text is in the plan's "Decisions for the owner (P1)".

## Remaining risks

- Java Sound on macOS has known SysEx and hot-plug problems, so MMC on macOS is *unverified*. It is on the manual-check list, along with every hardware check.
- Windows MIDI ports are exclusive to one app at a time, so opening an output another app holds will fail. Settings must show that error (S4 has it via the result's `:error`).
- Echo loops: a motorized fader or TouchOSC that echoes what it gets. The feedback sends only changes, but a device echoing back a CC also writes the input store. It is idempotent for absolute values; *unverified* on hardware.

VERDICT: 01-phase-p1-midi-osc-ilda.md needs-owner
