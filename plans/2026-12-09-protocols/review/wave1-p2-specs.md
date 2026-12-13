# Review wave 1: p2-smpte against the specs

Reviewer, read-only. Lane tip `protocols/p2-smpte` @ `e7532b50` (merged into `protocols/integration` at `8234e6bd`; integration HEAD moved to `7088c4fb` during the review, which records the owner's answers Q-PR-2-f/g/h). Line numbers are at `e7532b50`.

Specs read: ITU-R BR.780-2 (`specs/itu-r-br780-2.txt`, §1, §5, §6, Tables 2, 4, 5), MIDI 1.0 Detailed Spec 4.2.1 (System Real Time, Song Position Pointer, Priority of Commands), Art-Net 4 rev 1.4dp pp. 54–55 (ArtTimeCode), and **MMC RP-013 1.00 (January 1992)**, which is in `specs/complete-midi-96-1-3.pdf` PDF pages 196–305 as scanned images (no text layer, so the `.txt` has none of it). I rendered them with PyMuPDF (`/tmp/mmc/`) and read pp. 3–6, 15 and 20 (PDF page = RP page + 201).

Ran: `clj -M:mac-arm:test -n laser-show.input.ltc-test -n laser-show.input.midi-clock-test -n laser-show.input.timecode-hub-test -n laser-show.input.midi-test`: 39 tests, 259 assertions, 0 failures.

## Findings

### 1. blocker: MMC takes every device ID, and a test pins it (Read)
`src/laser_show/input/midi.clj:99-111`: `mmc-command` never reads `(d 1)`. `test/laser_show/input/midi_test.clj:191` asserts that `[0x7F 0x10 0x06 0x01 0xF7]` reads `:stop`. In RP-013 §2, Device Identification (p. 3), a command's `<device_ID>` is the DESTINATION address, and 7F is the all-call. The owner has now decided Q-PR-2-f (`7088c4fb`): answer 7F, plus an optional device ID 0–7E set in Settings, and ignore any other. The code and the test both say the opposite.
**Fix:** `mmc-command [sysex-data device-id]`, true when `(d 1)` is 7F or equals the configured ID. The ID is `[:config :midi :mmc-device-id]`, read with `finite-in` 0..126 or nil; the sysex handler reads it through `get-state-fn`, as `:mtc-input` is read. The test flips to nil for 0x10 when no ID is set, gains a case where 0x10 is the configured ID, and is named after the clause (`mmc-answers-its-own-id-and-all-call-test`). The new setting goes into `open-sweep-test`'s fixture.

### 2. should-fix: Deferred Play is ignored, but it must play here (Read)
`src/laser_show/input/midi_clock.clj:50` maps only `:play :stop :pause`. RP-013 §5 03 (p. 20) says: "If the device is not executing or does not support the LOCATE command, then it should immediately enter playback mode." The app never locates, so 03 is Play. RP-013 p. 15's Guideline Minimum Sets also put DEFERRED PLAY in set 1, and PLAY only in sets 2–4: a minimal controller sends 03 and never 02, so with today's code it can't start the app.
**Fix:** add `:deferred-play :mmc-play` to `mmc-kinds`, with a test named after the clause.

### 3. should-fix: only the first command of an MMC command string is read (Read)
`midi.clj:111` reads `(d 3)` and nothing after it. RP-013 §2 defines the syntax as `<command string> ::= <command> | <command string> <command>` (p. 6). Data Lengths (p. 5) says a receiver "must be able to determine the length of any received message": 01–3F carry no data bytes, 40–77 carry a count byte and that many bytes, 78–7F carry none, and 00 is an extension prefix. The spec's own example, `<RECORD EXIT> <PLAY>` (p. 20), therefore reads as `:record-exit`, and the Play is lost. So is a DAW's LOCATE followed by DEFERRED PLAY.
**Fix:** walk the command string by those length rules and return every command; drop the whole message if a count runs past F7. Test it with the spec's example, `7F 7F 06 07 02 F7` → `[:record-exit :play]`, and with `44 06 01 … 03`.

### 4. should-fix: the LTC docstring lacks the owner's tolerance rule (Read)
Q-PR-2-g asks for this to be written in the decoder's docstring and in the as-built. The decoder (`src/laser_show/input/ltc.clj:1-25`, `:194-214`) accepts any span under 0.75 or 1.5 bit periods, with the bit rate clamped to 1728–2640 bit/s. That is looser than §6.14.3's 1 %, which binds the source. Neither the docstring nor the as-built says so.
**Fix:** one sentence in each.

### 5. nit: the as-built says RP-013 wasn't read (Read)
`as-built/p2-smpte.md`, "Specifications used", and owner question 2 say RP-013 is behind a login. It is in the lane's own `complete-midi-96-1-3.pdf`. I checked the command bytes against RP-013 p. 15 and they are all correct (01 STOP through 09 PAUSE, and 44 LOCATE), so the `; … (RP-013 §5)` citation at `midi.clj:86` holds.
**Fix:** correct the as-built: it is the spec itself, not secondary sources.

### 6. nit: Clock and MMC come from every input, MTC from the chosen one only (Read)
`midi.clj` `create-midi-handler` sends `system-real-time` messages from every connected input. If two sources send clock (a thru port, or two devices), their clocks interleave and the mean interval halves: 120 BPM reads as 240, which is inside 40–300, so the app uses it. The spec is silent; taking every input is invented behaviour.
**Fix:** take clock and MMC from the chosen MTC input, or add a clock-input setting. This is an owner question.

### 7. nit: Start doesn't go to the song's start, and nothing records that (Read)
MIDI 1.0's Song Position Pointer section says SP "is normally set to 0 when the START button is pressed". `timing.clj:140` treats Start as Continue plus a beat align. SPP is out of scope by the plan (§9), but this departure from Start's meaning isn't listed in the as-built's deviations.
**Fix:** write it down.

### 8. nit: a 24 h wrap breaks the run (Read)
`timecode_hub.clj:53` `next-frame` goes through `tc/seconds->tc`, which doesn't wrap at 24 h (`timeline/timecode.clj:36`: `:h` becomes 24). So 23:59:59:29 → 00:00:00:00 isn't consecutive, although ITU-R BR.780-2 §1.1 counts on a 24 h clock. The effects: LTC freewheels and then jumps, and Art-Net locates, stopped, for one packet.
**Fix:** wrap `next-frame` modulo 24 h, and add a test.

### 9. nit: the LTC decoder has no outside oracle (Read)
Every LTC test decodes the lane's own encoder (`test/laser_show/test_support/ltc.clj`). Its constants copy the spec literally (the Table 5 sync bits, the Table 2 fields, the Table 4 polarity bits 27 and 59), so the risk is low.
**Fix:** a short LTC clip from an outside generator (libltc's `ltcgen`, or a published timecode WAV), with its sha256 recorded, would pin the decoder as §8 asks for encoders.

### 10. nit: Start's beat align lands one event round-trip late (Read)
`timing.clj:140`: the `:align` request is applied on the show-clock tick after the status event, about 17–40 ms after the first F8. MIDI 1.0 asks a receiver to "respond immediately to the first F8H after receiving the Start".
**Fix:** stamp the command with its clock's ns and align to that, or record the latency.

## Checked and correct
- **LTC bit layout** (`ltc.clj:115-125`, against Table 2): frame units 0–3, frame tens 8–9, DF flag bit 10, seconds 16–19 and 24–26, minutes 32–35 and 40–42, hours 48–51 and 56–57; BCD values above 9, and h > 23, m or s > 59, f > 29, are dropped and counted.
- **Sync word** (§6.6, Table 5): forward 0x3FFD; reverse 0xBFFC, which also needs the previous reversed sync word 80 bits back (`:166-170`). The reverse anchor of −16 bits is correct, given that bit 0's datum (§6.10) is passed 16 bits before detection. Biphase mark is read by spacing only (§6.8: polarity-free). Ignoring the colour-frame flag, the polarity bit and the BGF bits is correct for a receiver.
- **DF missing frames** (§1.3) in `missing-drop-frame?`.
- **MIDI 1.0:** Start and Continue wait for the next F8 and Stop acts at once (Start or Continue Messages, Stop Message); redundant commands are ignored (Priority of Commands); real-time messages bypass the channel filter.
- **ArtTimeCode** matches Art-Net 4 rev 1.4dp: StreamId 0 is the master; Frames 0–29 by Type; Seconds, Minutes, Hours; Type 0 Film 24, 1 EBU 25, 2 DF 29.97, 3 SMPTE 30. `int?` rejects NaN, text and fractions, which are dropped and counted. A packet as the current frame, one locating and two consecutive playing, is Q-PR-2-h as built.
- **Bad values:** PCM shorts can't be NaN; `finite-in` reads the config's offset, freewheel and channel.

VERDICT: p2-specs fix-first
