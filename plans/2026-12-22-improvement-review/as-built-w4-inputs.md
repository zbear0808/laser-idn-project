# As built: wave 4, inputs lane (D21, 2.5)

| Commit | Item |
|---|---|
| `c44b36b3` | D21: SHOW LOCK refuses a learn that would take another's control |
| `23e96295` | 2.5, 05 M3: a followed MIDI Clock keeps the beat |
| `3bf77394` | 2.5, 05 M4: LTC stamps count the audio still queued |
| the next one | Docstrings within their cap, `beat` without its unused `:grid`, this note |

Both 05 M3 and M4 still held at the base (`66bbba55`). Each commit body has its red run.

## D21 · How it works

- The lock runs the capture and compares the bindings. If a control now belongs to something else, nothing changes, the learn is over, and the notice reads "Learn refused, that control belongs to cue A1".
- **"Another cell's or show's" is read as any owner:** a cue, an effect cell, a show, a vibe pad, or the other fader.
- An unused control, or the target's own again, is learned as before. A pad that learns a new key still drops its own old one, locked or not.
- **Learn all** stops at a control it can't take and keeps what it had learned.

## M3 · How it works

- **The decoder** counts clocks from Start. Stop keeps the place, a Song Position Pointer moves it, and Continue goes on from it. A 500 ms gap while playing loses it.
- **The show clock** checks once a second (Link's interval and 2 % deadband) and moves the phase targets of the global clock and the grid cues, so they glide. A new Start, a known Continue, Retrigger or Stop is checked at the next tick (Round 3 has what each does).
- **No downbeat known** (joined mid-song): the beat the app has when following begins is kept, so it doesn't drift. Retrigger gives it a new one. The README says to tap first.
- **Start** asks for the old nearest-beat align only while the clock has no tempo yet, or isn't followed.

## Deviations

- **No `:shift` event.** The show clock moves its own runtime, by the rule `:shift` uses (Round 2).
- **Song Position Pointer is read now.** The README said it was ignored. Without it a Continue after a locate would be put confidently on the wrong sixteenth.
- **MMC between Start and its first clock** used to drop the Start. It still takes the command's place, but the song's start is kept. The walk found it.
- Files outside the lane's list: `README.md`, `plans/2026-11-25-manual-checks.md` (H17 step 5, H18 step 4).

## Round 2 · One rule for Link's and MIDI Clock's corrections

- **The fault:** `:shift` (Link) set every target to *that clock's phase + offset*, so a cue still gliding to the beat lost its glide and stayed off by what was left of it.
- **The rule, `show-time/shift-beats`:** the offset is from the global clock's phase now, as `link/beat-correction` gives it. The global target goes there, and every run's target moves by as much. Timelines aren't moved. `:shift` and the MIDI Clock step both call it, and the show clock's own copy is gone.
- Because the offset is from the phase now, a correction applied twice, or a newer one mid-glide, isn't added up.
- **Red:** with the old rule behind the new name, 5 failures: a target of 0.5 shifted by 0.03 gave 0.03; three shifts in one glide ended half a beat apart (8.5 beats); and Link end to end (the loopback Carabiner, the real handler, a cue started half way through a beat) left the cue off Link's beat.
- `:shift` no longer defaults a missing offset to 0 (its only sender always gives one), so that line left the `or` baseline.
- `!runtime`'s docstring lists `:midi-beat`.

### Allocation scorecard

Bytes a call, escape analysis off, JDK 25, macOS arm64. The middle column is this lane alone, before round 2 (`c6067a73`).

| Row | origin/master (`5ee1aba6`) | Lane alone | Wave 4 + round 2 |
|---|---|---|---|
| tick | 437,854 | 437,942 | 438,334 |
| tick-show-plain | 143,463 | 143,551 | 143,551 |
| tick-show-param-curves | 240,322 | 240,390 | 240,414 |
| tick-show-takes | 167,218 | 167,306 | 167,305 |
| tick-recording | 182,028 | 182,116 | 181,988 |
| tick-show | 171,071 | 171,159 | 194,956 |
| tick-capture | 143,462 | 143,550 | 143,550 |
| tick-ilda | 37,335 | 37,423 | 37,422 |
| tick-pictures-200 | 1,010,954 | 1,010,954 | 1,010,954 |
| tick-stress-10 | 292,794 | 292,882 | 292,882 |
| tick-static-200 | 435,949 | 436,037 | 436,037 |

- **This lane costs about 88 bytes a tick.** The rise in `tick-show` isn't in the lane-alone column; `82ef9f4f` (brightness) raised that baseline.
- No row follows a MIDI Clock, so the cost while following isn't measured.

## Round 3 · Fixes from the wave's reviews (R1, R2)

| Finding | What changed |
|---|---|
| F1 | A cue started, or restarted alone, while the global clock glides aims at the beat that clock will settle on (`show-time/settled-beats`). With no glide the aim is the same, bit for bit |
| F2 | Only Retrigger gives a joined clock a new beat: its request carries `:new-beat? true`. After Stop, BLACKOUT or E-STOP the kept beat is checked at the next tick, and the phase glides back to it |
| F3 | The decoder knows which input each message came from (`heard-from`). A Timing Clock from another input than the last one's starts a grid with no downbeat and a new tempo; where the old input stopped is no place for the new one's Continue. The command number goes on |
| F5 | `available()` is read within 0 and the line's buffer |
| S5 | The Follow tooltip says it keeps the beat, and to tap first when joining mid-song |
| S6 | The Link glide test sets the cue half a beat off instead of waiting for the moment, and writes app state on the event thread. It passed with pauses of 60 and 400 ms put in, and still fails with the old rule |
| F4 | Docs only: README and `as-built-w4-brightness.md` |

- **Red:** 21 failures before the source changed, in 7 tests over F1, F2, F3 and F5. A Start half a beat off left a cue started 0.5 to 4 s later 0.33 to 0.06 beat out; now under 0.01.
- **Start from one input, clock from another** still works: only a Timing Clock changes the input. A Song Position counts for its own input's Continue.
- **Changed on purpose:** under "Any input", two clocks at once used to be counted together, giving a wrong tempo. Now they give none, and the BPM stays. `clock-from-the-chosen-input-only-test` pinned the old count (20 ticks), so I changed it; the README says to pick one.
- **Scorecard:** no tick row moved by more than 24 bytes against `87ac3400` (`tick` 438,334 both; `tick-show-param-curves` 240,390 to 240,414, which round 2 also counted).
- **Follow-up (S4), not built:** the rules in `show_clock.clj` (`on-clock-beat`, `followed-beat`: which offset to keep, when to check) could be a pure fn in `input/midi_clock.clj` that takes the decoder's beat, the app's beats and what was kept, and returns `{:midi-beat :correction}`. `tick!` would only apply it through `shift-beats`.

## Limits

- A timeline show takes the clock's rounded tempo but isn't moved, as with Link, so it can still drift.
- A cue whose speed isn't 1 is moved by the same number of beats as the others, as with Link.
- A cue starts one tick behind the global clock's beat (`run-for` reads the last tick's): about 0.035 beat at 128 BPM. Older than this lane.
- A clock byte lost, or doubled, inside 500 ms moves the beat by 1/24 until the next Start, and they add up (R1: 0.25 beat after 2 minutes at 1 %).
- LTC: only Java's own queue is counted, not the interface's or the driver's.
- No DAW, MIDI port or audio input was used: H17 and H18.

## Checks

- Focused unit namespaces, green: `show-lock`, `history-handlers`, `events.core`, `timing-handlers`, `midi-clock`, `midi`, `ltc`, `ltc-property`, `devices`, `link`, `show-clock`, `show-clock-replay`, `show-time`, `trigger-walk`, `open-sweep`, `settings-autosave`, `recording-handlers`, `subs.input`, `comments`, `docs`, `or-defaults`.
- Headless UI, green: `midi-clock-settings`, `trigger-editor`, `perform` (37 tests).
- The MIDI Clock walk now checks the beat against a small model of the song. I ran it once on seeds 1 to 200 (green), which the brief leaves to the integrator; it takes seconds.
- kondo on `src test`: clean. Reflection: at its baseline.

## For the integrator

- `tick!` in `services/show_clock.clj` is on the `verify-safety-stage` Covers list, so the runner will list `23e96295`. It changes only phase targets, before the render; it adds no read of app state and no stage. The sync commit wasn't moved.
- Round 2 changes `:shift` in `show-time/step`, which `tick!` calls: phase targets only, as before.
