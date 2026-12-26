# As built: the clips lane of wave 2 (2.4, D4 A)

**Status:** Done, not integrated (2026-12-23)   **Branch:** `improvement-review/w2-clips`, from `34dec829`

## Brief: what a clip's time is

A clip's time in seconds is the real time its show has played since the clip's first beat (its start less its offset). A seek, a restart and a loop wrap set it from the beats: the tempo at that moment counts as if it had always been the tempo. Beats are as they were, bit for bit, and so are seconds while the tempo doesn't change.

120 BPM is 500 ms a beat, 60 is 1,000, 128 is 468.75. Clip C starts at beat 8, in a show with no locked tempo, played from beat 0 at 120.

| What happens | C's time |
|---|---|
| Beat 40, then the tempo goes to 128 (a tap, a typed tempo) | 16,000 ms before and after (today: 15,000) |
| It plays on to beat 48 | 16,000 + 8 × 468.75 = 19,750 |
| Beat 40, Link nudges the tempo to 120.1, then back | 16,000 through both |
| The tempo goes to 60 at beat 4, before C starts; beat 10 | 2 × 1,000 = 2,000 |
| Paused at beat 40, the tempo goes to 60 | 16,000 while paused |
| Resumed, one beat later | 17,000 |
| Seek to beat 24 at 128, whatever came before | 16 × 468.75 = 7,500 |
| Seek to beat 24 at 120 while paused, then the tempo goes to 60 | 8,000, held |
| Loop 0 to 16, the tempo went to 60 at beat 12; it wraps and is at beat 10 | 2 × 1,000 = 2,000 |
| Loop 16 to 32, 60 BPM since beat 20; it wraps to 16 | 8 × 1,000 = 8,000 |
| Retrigger, or the show's restart | from the show's top: 0 at beat 8 |
| Locked at 100 BPM, the global tempo changes | nothing: 600 ms a beat throughout |
| The lock itself is changed | as a tempo change |
| Timecode or a CDJ drives it, at any beat, after any jump | its beats at the show's tempo, as today: the position is set each tick, not played |
| The clip is moved or trimmed while it plays | the time since its new first beat |

- **Look clock.** An FX item with beat offset 4 counts from 4 beats before the show's top. At beat 8 at 120 it's at 6,000 ms, stays there when the tempo goes to 60, and after a seek to beat 2 at 60 it's at 6 × 1,000.
- **Recorded presses.** A press's age in ms is the real time since it, by the same rule.
- **Offline render.** It steps the same clock at one tempo, so its frames are the clock's.
- **How.** The run keeps the tempos it has played at since the last seek, restart or wrap (`:tempos`: the beat each began at, its ms there, ms a beat). A clip's time is the difference of two reads of that line.

## What changed
- `cue_timing.clj`: `:tempos` on a timeline's run, `played-ms` (NEW); `seek` and `reset-cue-timing` forget the tempos, and so does a paused show cut shorter than its playhead. The timing context carries them.
- `playback/clip-timing-ctx`, `replay/look-ctx`, `replay/pulses-at`: ms from `played-ms`. `frame_service.clj` hands `pulses-at` the tempos.
- `show_time.clj` and `offline_render.clj` needed no change: both go through `update-cue-timing`.

## Red runs
- Before the fix, 15 assertions failed (the commit body says 16: one was the taps test's own mistake): tempo set mid-clip, Link nudges, a changed lock, pause, seek while paused, wrap, a moved clip, the look clock, a recorded press's age. The taps case was not seen red: my test didn't deliver the taps until after the fix.
- Green before and after, as guards: locked show, timecode with and without a lock, Retrigger, offline render against the clock, beats and one-tempo seconds bit for bit.

## Checks
- Focused unit: 27 namespaces named (show time, cue timing, playback, replay, frame service, show clock, offline render, open sweep, recording, transport and takes walks, rig shows, comments): 546 tests, 1 failure, two docstrings a line too long. Fixed; comments and playback re-run green.
- kondo on `src test`: 0 warnings (before that docstring fix; the touched directories again after it). Reflection check passed, baseline unchanged.
- Not run: full suites, sweeps, timings, UI tests (no view changed).

## Allocation scorecard (bytes per call, macOS arm64)

| Metric | Before | After |
|---|---|---|
| tick | 437,703 | 437,702 |
| tick-show-plain | 142,750 | 143,311 |
| tick-show-param-curves | 239,586 | 240,174 |
| tick-show-takes | 166,505 | 167,065 |
| tick-recording | 181,371 | 181,876 |
| tick-show | 169,152 | 170,920 |
| tick-capture | 142,749 | 143,310 |
| tick-ilda | 37,182 | 37,182 |

A show's tick costs about 560 bytes more, 1,770 with a look. All within the baselines, which stay. No timing was measured.

## Contact sheets
In this worktree's `debug-output/` (gitignored), made by `sheets.clj` there:
- `tempo-change-before.png`, `-after.png`: 120 to 240 BPM at beat 8. Before, the ILDA clip, the seconds rotation and the seconds look jump back at beat 8; after, they go on from beat 7.75. The rotation in beats is the same in both.
- `one-tempo-*.png` (the same shows at 120) and `offline-*.png` (`cue-sheet!` of the ILDA show): byte for byte the same before and after.

## Decisions and limits
- **A look's seconds now follow the playhead.** Before, they counted since the show was started, so a seek or a loop wrap left them running on. Now both set them from the beats, as a clip's and as under timecode.
- **A track's own effects and a show's Reroutes** still count real seconds since the show was started or restarted. A tempo change never moved them, and a seek or wrap still doesn't. Left alone: D4 is about clips.
- A show that follows timecode or a CDJ without a locked tempo still jumps when the global tempo changes: its beats jump too.
- `:tempos` grows by one entry a tempo change, until a seek, restart, wrap or the end. Reading it is a binary search.
- Left as they are (`review-wave2-r1-clips.md`): a loop switched on behind a paused playhead after a tempo change moves the clip's ms when it resumes; a recorded press still ringing over a loop wrap changes age there; a hand-edited lock of 1e-310 BPM leaves NaN ms until a seek.
- Nothing here needs hardware.

## Follow-up: RECORD_FUZZ_SEED=1 (2026-12-23)
**The walk's ledger was wrong, not the recorder.** The shrunk case: Record resumes the show at beat 0, a tap, 26 ticks at 120 BPM, a second tap, then FLASH stamped 300 ms back, which the recorder cuts to 250 ms before the next tick.

| | |
|---|---|
| The two taps are 26 × 16.667 = 433.33 ms apart | 60,000 / 433.33 = 138.46 BPM from now on |
| The show's beat at the press | 433.33 × 120 / 60,000 = 0.86667 |
| How far back it lands | 250 − 16.667 = 233.33 ms, all of it played at 120 |
| Recorder | 0.86667 − 233.33 × 120 / 60,000 = **0.4000** |
| Old ledger | 0.86667 − 233.33 × 138.46 / 60,000 = **0.3282** |

- The recorder keeps the rate each stretch played at (its anchors), so the press lands on the beat that was playing. The ledger took the tempo the tap had just set back over time already played.
- Fix, test only: the walk keeps the last 20 ticks' tempos and adds up what each played (`played-back`), without reading the recorder's anchors. The tolerance is still 0.05 beats. The shrunk steps are a test of their own, `a-press-dated-back-past-a-tap-is-on-the-beat-that-was-playing-test`.
- Red before on seed 1 (the shrunk case and the full walk, step 438). Green after: seed 1, the default seeds, and `RECORD_FUZZ_SEEDS=30` (54 presses checked against the ledger); nothing else turned up. kondo on `src test`: 0 warnings.

## Follow-up: RECORD_FUZZ_SEED=52 (2026-12-23)
**The product was wrong: a FLASH pressed in a very short pass was lost.** The recorder stamped it right; writing the pass threw it away.

| | |
|---|---|
| The show at Record, 53 ticks at 120 BPM | 883.33 ms × 120 / 60,000 = beat 1.7667 |
| The taps are 54 ticks, 900 ms, apart | 66.67 BPM from Record on |
| FLASH, 3.67 ms after Record | 1.7667 + 3.67 × 66.67 / 60,000 = **1.7707**, the ledger's beat and the recorder's stamp |
| The pass: 51 ms (3 ticks and 1 ms of clock jitter) | [1.7656, 1.8222], **0.0567** beats |
| The shortest span a take may have | 1/16 = **0.0625** beats |

- `takes/add-take` refuses a span under 1/16 beat, so the whole pass was dropped without a word. That is 31 ms at 120 BPM, 56 at 66.7.
- **Fix** (`recording_takes.clj`, `lay-takes`): in a pass that short, each track with a press or a vibe change in it gets a take of 1/16 beat from the pass's start. Tracks with nothing pressed are left alone, and a locked show length doesn't grow. `docs/RECORDED_SHOWS.md` C-3 says so.
- **A second loss, found by reading, not by the sweep:** a press in the last tick (up to 16.7 ms) before a seek. `stamp` put it at exactly the pass's end, and a take holds only what starts before its end. The walk missed it because its ledger marks a press as uncertain when the pass changes before the next tick. **Fix** (`recording.clj`, `stamp`): a closed pass's entry is always just under its end.
- Red first: `a-press-in-a-pass-under-a-sixteenth-is-kept-test`, `a-press-just-before-a-seek-is-in-the-pass-it-ended-test` (7 failures between them), and seed 52. The shrunk steps are `a-press-in-a-pass-under-a-sixteenth-is-in-its-take-test`.
- `RECORD_FUZZ_SEEDS=200`, once: 211 assertions, 0 failures, 1,306 passes, 313 presses checked against the ledger. Nothing else turned up. The walk's rules and tolerance are unchanged.

**Limits**
- In a short pass the press is kept, but its picture (the FLASH cue's clip) isn't when it is under 1/16 beat. That is C-3's rule for any pass, and holds for a press right at the end of a long one too.
- A Replace pass that short clears 1/16 beat of the pressed track's main lane, not only what it covered. What no take backs is kept in a "Kept" take, as always.
- A key still held from the pass before, with nothing new pressed, makes no take in a short pass, as before.
