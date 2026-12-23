# 05 · Input / triggers (MIDI, OSC, keys, gamepad, timecode, DMX, CDJ, rekordbox, vibes)

**Reviewed at:** `853fac6b`, 2026-12-22. Paths are under `src/laser_show/` unless they start with `test/`, `docs/` or `plans/`.

## 1. Summary

The area is in much better shape than on 2026-12-03: stale holds, the pulse watchdog, the trigger walk, saved input settings and the old trigger engine are all dealt with. One High finding from that review is still open: an OSC fader learned as a cue's key flashes the cue on every message. The new MIDI Clock code has two tempo faults (Open leaves the wrong BPM with the field locked, and the beat isn't re-aligned after Start) and a slow memory leak. The `dmx/` codecs held up: 200,000 cut and mutated packets gave no throw. They and Art-Net timecode are still unconnected, so their one real fault, a single lost Art-Net packet stopping the show, hasn't reached a user yet. Lost releases still have three open paths: a pulled MIDI cable, a channel-filter change and an OSC mapping change.

## 2. Findings

Counts: 1 High, 7 Med, 8 Low.

### High

**1. An OSC fader learned as a cue's key flashes the cue on every message.** `input/osc.clj:98-102`, `input/learn.clj:41-49`, `events/handlers/triggers.clj:124-148` · *Ran*
- **Checked ([verify-b](verify-b.md)): confirmed for toggle cues (the default), lowered to Med.** It shows at once and can be undone. The likely way in is an audio-analysis stream winning a learn. M1 step 1 needs no decision; step 2 must not land without step 3.
- **Problem:** an unmapped address is a press whenever its first argument is above 0, and a press learn takes any trigger. A toggled cue holds nothing (`still-holds?`), so each press plays as new.
- **Evidence:** `/1/fader5` bound to a cue, then 8 moves from 0.3 to 0.6: the cue went on, off, on, off, on, off, on, off. `learn/takes?` accepts the fader at 0.37.
- **Why it matters:** a beam flashing at the controller's message rate. "Learn Next Input" also binds whichever fader, XY pad or `/accxyz` stream moves first.
- **Tried to refute:** the `:learn-only?` mark covers only the learn's own press, the router and mapper pass every event on, and the handler has no rate limit or level memory. The trigger walk doesn't check it: its I-3 allows these presses.
- **Prior:** 2026-12-03 05 #1; overview item 1.7, decision 11. Not built.

### Med

**2. With Follow MIDI Clock on, opening a show leaves the wrong tempo and locks the BPM field.** `services/show_clock.clj:141-160`, `events/handlers/timing.clj:103-111`, `state/persistent.clj:291` · *Ran*
- **Problem:** the tempo is applied only when a `:show-clock/status` event goes out, and that is sent only when the status changed. Open replaces `[:timing :bpm]` with the show's, and the clock's status hasn't changed.
- **Evidence:** a steady 128.0 clock, followed; the default show opened. BPM read 120.0, and after 1,000 more ticks (16 s) it was still 120.0 with 0 status events. The probe called `apply-loaded-project` and `status-step` directly.
- **Why it matters:** cues run at the wrong tempo until the clock moves by 0.1 BPM or the switch is toggled. The field and TAP are disabled meanwhile (`ex/tempo-followed?`). Link handles this case (`create-status-listener`'s `correct?`, `input/link.clj:48-53`).

**3. MIDI Clock sets a rounded tempo, and nothing corrects the beat after Start.** `input/midi_clock.clj:54-62`, `events/handlers/timing.clj:116-137` · *Read*; the rounding *Ran*
- **Problem:** the BPM is rounded to 0.1. Only Start asks for an `:align`, which glides to the *nearest* whole beat when the event is handled, not at the clock byte's arrival. An app that joins mid-song, or gets Continue, is never aligned.
- **Evidence:** a 127.95 BPM clock reads 128.0. That is 0.05 beats a minute of drift, so half a beat after 10 minutes. An integer-BPM DAW hides it.
- **Why it matters:** steps and strobes slide off the music, with the readout looking right. Link checks its phase every second (`alignment-interval-ms`).
- **Not hardware-checked:** H18 checks tempo only; add a 10-minute beat check at a fractional tempo.

**4. A clock-driven memory leak: the MIDI Clock window keeps every tick.** `input/midi_clock.clj:27-28` · *Ran*
- **Checked ([verify-c](verify-c.md)): all three sites confirmed.** LSPS is Med (about 200 MB per projector in 8 h; two numbers an entry, not a frame), undo and MIDI Clock are Low. No other site in `src/`.
- **Problem:** `(subvec clocks 1)` followed by `conj` grows the vector underneath, and the view keeps all of it alive. It resets only after a 500 ms gap.
- **Evidence:** one hour at 120 BPM left a 25-entry window over a 172,800-entry vector.
- **Why it matters:** small here (a few MB an hour), but the same pattern is worse in two places outside this area:
  - `output/lsps.clj:213-216` (area 04): `record-sent!` runs on every frame, replies on or off. 36,000 frames (10 min at 60 fps) left 64 entries over 36,000, so about 1.7 million in an 8 h show, per LSPS projector.
  - `state/history.clj:376-380` (area 02): the undo cap of 50 doesn't free anything. 500 pushes left 50 entries over 500 snapshots.
- `common/util.clj:164` already warns of this for its own helper.

**5. A release that can't arrive still leaves a While-held cue lit, on three paths.** · filter path *Ran*, the others *Read*
- **MIDI cable pulled mid-press:** inputs are listed only on Refresh or connect (`input/devices.clj:99-107`, `:205`), so nothing notices.
- **Channel filter changed mid-press:** `events/handlers/input.clj:127-131` retires nothing, and the filter then drops the note-off (`input/midi.clj:165-170`). In the probe the cue stayed on with its activation.
- **OSC mapping removed, or Load Defaults:** `events/handlers/input.clj:187-193`. The release arrives under another key.
- **Why it matters:** the watchdog covers vibe roles and E-STOP only (`vibes/watchdog.clj:30-59`), so the cue stays on until something else stops it. The README says so for OSC presses with no release (`README.md:167`); it doesn't mention these three.
- **Prior:** 05 #6; item 2.5, decision 20. Not built.

**6. One lost Art-Net timecode packet stops the show, whatever the freewheel says (staged code).** `input/timecode_hub.clj:116-130` · *Ran*
- **Problem:** a packet runs only when it is exactly one frame after the last. After a gap of one, `:synced?` goes false, and `position` reads `:stopped` at once, skipping the freewheel.
- **Evidence:** 25 fps frames 0 to 3, then 5: `:running` became `:stopped`. `apply-chase` drops the cue on `:stopped` (`timeline/playback.clj:134-150`).
- **Why it matters:** once connected (P3a-9), each lost, doubled or reordered UDP packet gives a dark frame and a new chase episode. Nothing reaches it today, so it must be fixed before wiring, not after.

**7. OSC values are guessed.** `input/osc.clj:50-55` · *Ran*
- Int `1` reads 0.0079 and int `100` reads 0.787. The string `"off"` is a press at 1.0.
- osc-clj 0.9.0, still pinned (`deps.edn:16`), has no decode clause for `T`/`F` booleans (the earlier review's reading of its source; not rechecked).
- **Why it matters:** an integer 0/1 or 0–100 sender can't drive a fader or modulator over its range.
- **Prior:** 05 #9; part of item 1.7.

**8. LTC read after a stall is stamped as if it were new.** `input/ltc.clj:283-292` · *Read*, effect *unverified* on hardware
- **Problem:** `end-ns` is `nanoTime` after each 256-frame read. When the reader falls behind, or the mixer hands over a larger block, several chunks are read back to back and all stamped "now", although audio is still queued behind them.
- **Why it matters:** the anchor lands late by up to the 2,048-frame buffer (43 ms at 48 kHz), and `apply-chase` seeks to it directly, so the show can jump back and then forward by a frame or so. The tests pass `end-ns` exactly, so they can't see it.

### Low

**9. An MTC locate just after a stop plays on, then jumps back.** `input/mtc.clj:97-116` · *Ran*
- `step-full-frame` leaves `:synced?` true. A locate to 01:05:00:00 80 ms after the last quarter-frame read 3900.2 s, then 3900.44 s in `:freewheel`, then 3900.0 s stopped. With freewheel at its 5 s maximum it runs for up to 5 s from a place the DAW isn't playing.

**10. The show lock doesn't guard a cell's bindings.** `events/show_lock.clj:15-49` · *Ran*
- `:input/clear-cell-triggers`, `:input/remove-trigger` and `:input/update-cell-trigger-action` aren't in `blocked-events`; `:vibe/clear-control` is. Undo is refused under the lock, so a mis-click can't be taken back mid-show. Prior: 05 #10, decision 7.

**11. A vibe setting saved as text or nil makes key releases throw.** `vibes/engine.clj:257`, `:353` · *Ran*
- With `:quick-tap-ms` as `"200"` or `nil`, a HIT release throws, so HIT stays held until the 60 s watchdog. `:lock-hold-ms` is read the same way. NaN is harmless. No view writes these two settings, so it takes a hand-edited show. `services.open-sweep-test` covers ticks, not presses.

**12. rekordbox: a damaged value can still fail a whole read.** · *Ran*
- `rekordbox/pdb.clj:106-116`: a folder that contains itself gives a `StackOverflowError`. `read-one` catches only `Exception` (`rekordbox/read.clj:22-28`), so a good OneLibrary on the same stick isn't used either. OneLibrary's own tree guards against this.
- `rekordbox/onelibrary.clj:34-39`: `->long` throws on a REAL such as 1e30. Only `content->track` is guarded per row, not the names, playlists or histories.
- `rekordbox/xml.clj:65`: `Metro="9223372036854775807/4"` throws `long overflow` from `(inc n)`.
- The XML half of 05 #12 is fixed. No property test pins any of this.

**13. Unbound inputs still cost an event each, for a set nothing uses.** `input/mapper.clj:39-54`, `events/handlers/triggers.clj:88-95`, `:135` · *Read*
- Every unbound press and release is queued to the event thread and written to `[:trigger-runtime :held-inputs]`, which is read only to clear itself. Prior: 05 #14. Covered by `plans/2026-12-04-tech-debt/03-input-mapper.md` P2, already answered.

**14. An OSC address gives a different key with and without its mapping.** `input/osc.clj:68-102` · *Ran*
- `/play` is `{:id :play}` with Load Defaults and `{:id "/play"}` without. Mappings now live on the computer and bindings in the show, so a show learned on one laptop is silent on another. Rest of 05 #7.

**15. Connecting one MIDI input forgets saved ones that are absent.** `events/handlers/input.clj:95-103` · *Read*
- `:devices` is saved as what is connected now. Start with the pad unplugged, connect the keys, and the pad no longer reconnects next time.

**16. Names, logs and docstrings.** *Read*
- `input/router.clj:53`, `:71` log a handler's message with no stack, handler id or rate limit.
- `input/mapper.clj:2-5` says it looks up the trigger map and runs the action; it only dispatches `:trigger/input`. Its `:time` is overwritten by the pipeline.
- `input/link.clj:374-393`: `enable-link!` and `disable-link!` return a map and change nothing.
- `input/timecode_hub.clj:135` names `laser-show.input.dmx-node`, which doesn't exist yet. `dmx/merge.clj:22-24` has a broken sentence.

### Checked and sound

- **DMX codecs:** 200,000 cut or mutated ArtDmx, ArtTimeCode, sACN data and extended packets through `decode`, `merge/step` and `step-artnet`: no throw. A merge with one source allocates about 4.5 kB a packet, which is fine at 44 Hz a universe. (*Ran*, one seed.)
- **sACN and Art-Net merge:** sequence window, termination, preview, priority and the 16-source rule match `docs/DMX_ARTNET_SACN.md`. (*Read*; the spec itself wasn't reopened.)
- **Non-finite OSC** drops the whole message (`input/osc.clj:57-59`, `:104-112`). MIDI and LTC values are integers by construction.
- **Threads:** no device thread writes app state or waits on the event thread. A token mutes a MIDI handler after its disconnect.

## 3. Proposed improvements

### Quick wins

| # | Steps | Files | Effort | Risk |
|---|---|---|---|---|
| QW1 | Fixes 2. Send the status while following when `[:timing :bpm]` differs from a running clock's tempo, at most every 250 ms. Test: follow 128, Open a 120 show, tick, BPM is 128 | `services/show_clock.clj`, `timing_handlers_test.clj` | S | Low |
| QW2 | Fixes 4. Copy the window (`(into [] (subvec …))`), or keep a fixed `long[]`. Test that the backing doesn't grow. Hand the LSPS and undo sites to 04 and 02 with one shared "last n" helper beside `common/util.clj:164` | `input/midi_clock.clj`, `common/util.clj` | S | Low |
| QW3 | Fixes the filter and mapping parts of 5. Those three handlers also dispatch `:trigger/retire` for `:midi` or `:osc`, as Disconnect does. Add both steps to the trigger walk | `events/handlers/input.clj`, `trigger_walk_test.clj` | S | Low |
| QW4 | Fixes 9. A full frame sets `:synced? false`; eight quarter-frames sync it again | `input/mtc.clj`, `mtc_test.clj` | S | Low |
| QW5 | Fixes 10. Add the three events to `blocked-events` (decision 7 needs the owner's yes) | `events/show_lock.clj`, `show_lock_test.clj` | S | Low |
| QW6 | Fixes 12. A `seen` set in the pdb tree; a range check in `->long`; cap beats-per-bar. One seeded property test over all three readers: a library or an ex-info with `:reason` | `rekordbox/{pdb,onelibrary,xml}.clj` | S | Low |
| QW7 | Fixes 11. Read both settings through one finite reader that falls back to `empty-library` | `vibes/library.clj`, `vibes/engine.clj` | S | Low |
| QW8 | Fixes 15 and 16. Saved `:devices` gains or loses only the device asked for | `events/handlers/input.clj`, `input/router.clj`, `input/mapper.clj`, `input/link.clj` | S | Low |

### Medium refactors

**M1. OSC values as levels** (1, 7). Effort M, risk Med: it changes what an OSC binding does.
1. The OSC handler remembers each unmapped address's last value; the memory goes with the server. It presses on a rise from 0, releases at 0, and sends nothing in between.
2. The learn skips an OSC press whose value lies strictly between 0 and 1 (decision 11).
3. Ints 0 and 1 read as 0.0 and 1.0; a string or blob presses nothing.
4. Clear an address's memory on `:trigger/retire :osc`, so a lost release doesn't leave a dead key.
5. Add to the trigger walk: an address toggles a cue at most once per rise from 0.
- Files: `input/osc.clj`, `input/learn.clj`, `test/laser_show/input/fixtures.clj`, `trigger_walk_test.clj`.

**M2. The rest of the hold guards** (5). Effort M, risk Med.
1. While an input is connected, the device worker lists inputs every few seconds and disconnects one that has gone, which retires its holds.
2. The owner's decision 20: a 60 s limit for While-held cells too.
3. First check on macOS and Windows that a pulled input leaves `MidiSystem`'s list (*unverified*, needs hardware).
- Files: `input/devices.clj`, `events/handlers/input.clj`, `vibes/watchdog.clj`.

**M3. MIDI Clock keeps the beat** (3). Effort M, risk Med: it steers show time.
1. Count clocks since Start; expose the beat phase at a clock's arrival time.
2. Once a second while following, send Link's kind of `:shift` correction, with Link's deadband (`link/beat-correction` is pure and fits).
3. Without a Start there is no downbeat, so align to the nearest beat boundary only, and say so in the README.
4. Extend `clock-decoder-walk-test`, and add the 10-minute check to H18.
- Files: `input/midi_clock.clj`, `services/show_clock.clj`, `events/handlers/timing.clj`.

**M4. LTC stamps account for queued audio** (8). Effort S, risk Low.
- Subtract `(.available line)`, in frames, from `end-ns`. Test it with a fake line that hands over 2,048 frames at once. Confirm in H17.

### Larger efforts

**L1. Connect or park the staged DMX code.** Effort L, risk Med.
- `plans/2026-12-09-protocols/03-phase-p3-dmx-artnet-sacn.md` owns this, and its header says halve-review H-3 (park or freeze) awaits the owner. That review was deleted in `fd2cefaa`, so the header is stale. Ask the owner directly.
- Before P3a-9: fix 6. Accept a small forward gap as running, keep freewheeling through a lost packet, and stop only on a repeat or a jump. Test one lost, one doubled and one swapped packet.
- For P3a-4: when a universe is lost, the node must also forget the previous bytes it hands to `edges/step`. Otherwise channels that come back unchanged aren't sent again after their values were zeroed.
- Move the mutation probe into a seeded codec test (`DMX_FUZZ_SEED`).

**L2. One key per OSC control** (14). Effort M. Key every OSC trigger by its address and let a mapping only shape its value. No migration is needed (AGENTS.md § No Users Yet).

## 4. Suggested order of work

1. **M1**, the only High.
2. **QW1, QW3, QW4**: small, and each is a wrong tempo or stuck light.
3. **QW2**, with 04 and 02 taking their two sites.
4. **M3**, after QW1 (both touch `follow-midi-clock`), then **M4**.
5. **QW5** and **M2**, once decisions 7 and 20 are answered.
6. **QW6 to QW8**, and tech-debt 03 P2 for 13.
7. **L1 and L2**, after the owner says whether the protocols plan goes on.

**Dependencies:**
- **Events/state (02):** the undo stack in 4; `events/show_lock.clj`; `one-at-a-time/build` changes how a grid press starts a cue, so rebase M1's walk step on it.
- **Output pipeline (04):** the LSPS leak in 4.
- **Animation (03):** M3 uses the show clock's `:shift` request.
- **Views (01):** M2 changes the MIDI card; L2 changes the OSC card.
- **Testing (06):** the new walk steps and two property tests.
- None of this touches the safety stage. None of the other branches named in the brief changes a file in this area.

## 5. Earlier findings

From `plans/2026-12-03-improvement-review/05-input-triggers.md`.

| # | Finding | Now | Evidence |
|---|---|---|---|
| 1 | OSC fader flashes a cue | **open** | Finding 1 |
| 2 | A control with no release; the dead key | fixed for the dead key; While-held cues stay lit | `still-holds?`, the no-argument tap; finding 5, M2 |
| 3 | BLACKOUT and keyed cues | no longer relevant | Settled by design: playing ends BLACKOUT, E-STOP holds (`timing/wrap-dark`) |
| 4 | Watchdog on the wall clock | mostly fixed | HIT, ACCENT and FLASH use pulse age; VIBE, E-STOP and rotation still use wall time |
| 5 | OSC takes any sender | open, documented | `INSTALL.md:85` |
| 6 | Releases that can't arrive | **open** | Finding 5 |
| 7 | Input setup lost at restart | fixed; the key mismatch is open | `:input/sync`; finding 14 |
| 8 | No trigger walk | fixed | `test/laser_show/events/trigger_walk_test.clj` |
| 9 | OSC values guessed | **open** | Finding 7 |
| 10 | Show lock and cell bindings | **open** | Finding 10 |
| 11 | Two dead saved actions | fixed | Both are gone from `action-event` |
| 12 | rekordbox odd numbers | partly | XML fixed; finding 12 |
| 13 | Enter answers a safety question | fixed | `views/dialogs/confirm.clj:49` puts the default on the safe button |
| 14 | Unbound inputs commit state | partly | One set left; finding 13 |
| 15 | osc-clj looks up host names | open | Same osc-clj 0.9.0; not rechecked |
| 16 | Old trigger engine | fixed | `:held-inputs` is the remnant |
| 17 | Router and schema leftovers | mostly fixed | Finding 16 |
| 18 | Event model gaps | fixed | Scaling helpers and `:pitch-bend` are gone; MTC has an input choice. Pitch bend is still dropped |
| 19 | Gamepad keys follow the slot | open | `input/gamepad.clj:88-99`; needs real pads |
| G1, G2 | CDJ retry; follow without caps | retired | The owner deleted `cdj-follow-gaps` in `fd2cefaa`. The code is unchanged: after an error the CDJ switch must be turned off and on (`events/handlers/djlink.clj:77-93`) |

**Stale plans:**
- `plans/2026-12-04-tech-debt/08-device-sessions.md` still depends on the retired `cdj-follow-gaps/G1` in its header and phase D.
- `plans/2026-12-09-protocols/02-phase-p2-smpte-timecode.md` says "Nothing is built" in its Start here, under a header that lists S1–S9 as built.

## 6. How this was checked

One headless probe outside the repo (plain JVM, no app, no devices) ran everything marked *Ran*. The probe allocates and counts; nothing here is a timing.

**A mistake to know about:** my first try at the probe used the `:test` alias, which started the full unit suite in this worktree from 23:15 to 23:22, until the shell's timeout stopped it. No repo file changed. Its log is `test-results/logs/20261222-231547-520.log`. Discard any timing another agent took in those minutes.
