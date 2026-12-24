# Wave 5 review: everything but c583331d

**Status:** Done (2026-12-24)   **Read at:** `6f612fd9`, `improvement-review/wave5`, against `origin/master` (`65bae341`)

**Verdict: LAND AFTER FIXES** (1 and 2, both in saved MIDI inputs). No blockers. The views lane wasn't in.

Paths are under `src/laser_show/` unless they start elsewhere.

## Should-fix

### 1. An input the operator disconnected comes back at the next start
`events/handlers/input.clj:113` with `input/midi.clj:37`. *Ran* (scratch probe through the real handlers and `find-device`; the device worker's answers were made by hand).

The start asks for the saved names, and `find-device` falls back to the first input whose name contains one. Saved `#{"Pad"}` with only "Pad Pro" plugged in connects "Pad Pro". Disconnect on "Pad Pro" removes that name, which was never saved, so `"Pad"` stays and the next start connects "Pad Pro" again. On master the saved list became what was still connected, so Disconnect held. This is new in `22bfd741`.

"Pad" has no row either (finding 2), so the operator can't see why.

**Fix:** match saved names exactly at start (`connect!`'s `:device-names` branch, `input/devices.clj`): they were saved from real source names. If the loose match is wanted at start, the answer has to replace the saved name with the one it opened. Add a handler or devices test: saved "Pad", source "Pad Pro", disconnect, sync asks for nothing.

### 2. An absent saved input often can't be forgotten
`views/components/midi_settings.clj:144`, with `device-rows` at `:46`. *Read.*

`as-built-w5-readers.md` says a sold or renamed input is reported at each start "until Disconnect All". That button is disabled while nothing is connected or pulled out, and an input absent since the start is neither. It has no row. With no other input connected, each start shows the "not found" error and the UI offers no way to stop it. With another connected, Disconnect All works but drops the good one too.

The new test, `controller_setup_test.clj`, "Disconnect All forgets it too", sends the event directly, so it doesn't see the disabled button.

**Fix:** give each saved, absent input a row with Disconnect, reading `[:config :midi :devices]` through a sub. At the least, enable Disconnect All when that set isn't empty. The file belongs to the views lane. Add a UI test that forgets an absent input by clicking.

## Nits

3. **`rekordbox/library.clj:13`, `->long` throws for a BigInt of 2^63.** *Ran:* `IllegalArgumentException`, where the docstring says nil. The range test compares as doubles, and 2^63 equals `(double Long/MAX_VALUE)`. The double itself saturates, which is fine. I found no reader that hands it a BigInt today. Fix: test the range on the exact number, or say "a double or a long" in the docstring.
4. **`rekordbox/onelibrary.clj`, `length->ms`: a huge length drops its track.** *Read.* `(* 1000 length)` overflows for a length near `Long/MAX_VALUE`; the per-row catch then skips the whole track. The namespace says a bad value is nil. Fix: treat a length past a sane bound as missing, as `max-beats-per-bar` does in `xml.clj`.
5. **`animation/show_time.clj:248`, `show-cfg` builds `{:length …}` by hand,** the shape `playback/timeline-cfg` owns. A second key there would be missed on the indexed path. Fix: store `(delay (playback/timeline-cfg cue))` in the index and return it.
6. **`app.clj:241`, two `start!` calls at once.** *Read.* If a second starts from another thread while the first loads, its `stop!` finds no `*app`, unlocks the first's rig and unloads its add-ons; the first then carries on, and both mount. Only the REPL can do this, and master mounted two apps as well. Fix, if wanted: one lock round `start!`, `start-test!` and `stop!`.
7. **`test/laser_show/events/rekordbox_import_handlers_test.clj:58`** compares `closed` with the value it is now read from, so it can only fail if the path is wrong, which the new `false?` line already catches. Drop it.
8. **`.github/workflows/commit-trailers.yml:10`** has two sentences run together on one long comment line.

## What I checked and found right

**Effects lane**
- **Spreading wave** (*Read*): the same operations in the same order; only the boxing goes. `shifted`'s nested `if` is the old `cond`. The bits, pin and packed goldens aren't in the diff.
- **One modulation context** (*Read*): the shared one has no `:point-count`, but every compiler takes it as an argument, and scroll phase and wave phase read only the clock. Nothing reads `:time-ms` or `:bpm` from a modulation context. The generators' `:time-ms` comes from the timing context, which is untouched.
- **A show's end** (*Read*, and *Ran* `show-time-test`: 73 tests, green): not stale. The index is used only when its cue is `identical?` to the one in this tick's state; otherwise the end is worked out afresh. That covers edits, undo, Open, live edits and a pass that writes the show. The show being recorded still gets a nil length. A bad `:timeline/length` throws inside the same per-run catch as before.
- **`timeline/` compiler flags** (*Read*): the new `^double` returns and casts keep the values. No test redefines a var that became `^:const`.
- **`:bool`** (*Read*): a param's type is never saved, so shows aren't affected. `parameter_controls.clj:368` takes both; only its `:bool` half is left, for the views lane.

**Readers lane**
- **`start!` begins with `stop!`** (*Read*; the UI suites not run):
  - First start: nothing to stop, and the rig writer isn't created. `start-test!` has always begun this way.
  - Test mode ends, and the dark latch is released after the engines are drained, not before.
  - Half-way failure: the next `start!`, or `-main`'s catch, stops what was opened, and the rig lock is let go.
  - Restart: cljfx turns implicit exit off when it starts JavaFX, so closing the first window doesn't end the toolkit. `show-clock/start!` resets show time.
  - The jar smoke uses `start-test!` and isn't affected; the launcher smoke covers `-main`.
- **MIDI races** (*Read*; *Ran* `controller-setup-test`: 11 tests, green): one worker runs requests in order, only the newest answer counts, and it carries everything connected and pulled. So Connect A then B saves both, and a Connect overtaken by its Disconnect doesn't come back. Disconnect clears a pulled input's wait on that same worker.
- **History keys** (*Read*): two handlers give a coalesce key, the split width and the timeline nudge. No view or handler puts one on an event, so nothing relied on the event's winning. Descriptions already preferred the effects.
- **`:trigger/input` without `:time`** (*Read*): the `:time` co-effect overwrote it anyway.
- **rekordbox** (*Read*): a playlist cycle ends, and each folder is listed once. NaN and infinities read as missing.
- **Vibe hold times** (*Read*): both readers go through `hold-ms`.
- **Router log limit** (*Read*): the check and the write are one `swap-vals!`, so two threads can't both log.
- **Workflows** (*Read*; not run on GitHub): `.agents/` is linted on both kinds of push. The safety replay registers its stub in `-main`, so loading it in `replays-test` leaves the registry alone. No test has a `:flaky-mac` tag, so the nightly step that was removed ran nothing.

## Quality review

- **Files over 1,000 lines:** none crosses it. `timeline/model.clj` was over already and grows by 4 (1,249 to 1,253).
- **Copies:** the diff removes four (request ids, sync-problem words, clock text, the closed dialog) and the homes chosen own the data. Finding 5 is the one it adds.
- **`or` defaults:** the baseline shrinks by four. `saved-inputs` has the only new one, at the one reader of a saved value.
- **Decide-and-act tangles, dependency direction, pass-throughs, slop:** nothing to report. kondo on `app.clj`, `events`, `input`, `rekordbox`, `timeline` and `animation`: 0 warnings (*Ran*).

## Not checked

The full, UI, sweep and timing suites, the scorecard, the reflection check and TLC. The allocation numbers are the lane's own.
