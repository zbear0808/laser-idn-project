# Wave 4 review, part 1: behaviour

Read at `0cb33015`; the branch was fast-forwarded to `497d90f3` during the review, with the same tree. Diff: `git diff 66bbba55 HEAD`. The probes were scratch scripts outside the repo, ticking the real `show-clock/tick!` by hand with a made-up MIDI Clock. No device, no network.

**Verdict: LAND AFTER FIXES.** No blocker. F1 and F2 are small, and neither is worse than master, but both break what the README now says of a followed MIDI Clock. If they aren't fixed, write them down as limits (README, as-built).

## Findings

### F1 (should-fix, Ran): a cue started while the beat is still gliding stays off the beat for good
`src/laser_show/animation/show_time.clj:183` and `:197`. `run-for` aims a new or restarted cue at the global clock's beat *now* (`effective-beats`), not at where its phase will settle. The global clock then finishes its glide and the cue doesn't follow. The next checks find the global clock in the deadband, so nothing ever corrects the cue.

Probe, 120 BPM, Follow on, a Start half a beat off the app's beat, a cue started this long after it and read about 40 s later:

| Started after | Cue against the global clock |
|---|---|
| 0.5 s | -0.448 beat |
| 1 s | -0.366 |
| 2 s | +0.173 |
| 4 s | +0.043 |
| 9 s | -0.033 (the one-tick lag the as-built note names) |

`run-for` is older than this branch, and a tap or Link's correction leaves the same gap. But every MIDI Start now begins such a glide, just when cues get started, and `shift-beats` keeps the gap instead of closing it. The lane's tests start their cue while the global clock is settled, so they can't see it.

**Fix:** pass `(+ effective (- phase-offset-target phase-offset))` of the global clock to `start-timing` and `restart`. I tried it for `start-timing` in the probe: every row became -0.022 to -0.033. Add a test that starts a cue in mid-glide.

### F2 (should-fix, Ran): with no downbeat known, BLACKOUT, E-STOP or Stop loses the beat Follow was keeping
`src/laser_show/services/show_clock.clj:207` keys the kept offset on `[:applied :restart]`. Stop, BLACKOUT and E-STOP send `:restart` too (`events/handlers/timing.clj:65`), not only Retrigger. The global clock goes to 0 at the moment of the press, and that moment becomes the beat to keep.

Probe: joined mid-song on the beat, BLACKOUT pressed off the beat at 10.18 s: error 0.0 before, -0.333 beat 20 s later, and it stays. Transport Stop gives the same. TAP does nothing while following, so the only way back is Retrigger on a beat. The README says the app "keeps the beat it has". Master resets the beat there too. After a Start (downbeat known) the beat comes back by itself.

**Fix:** let only Retrigger give a new beat: mark its request, and after any other restart keep the old offset (`shift-beats` then glides back). Test: joined, BLACKOUT, same beat.

### F3 (nit, Ran on the decoder): changing "Clock and MMC input" keeps the old input's downbeat
`events/handlers/timing.clj:154` stores the choice; nothing resets `input/midi_clock.clj`'s decoder. If the new input's clock arrives within 500 ms, its clocks are counted on from the old one's song: `:downbeat? true` on the same `:grid`. The app glides to a beat that isn't the new song's until its next Start. Unplugging one of two clocks under "Any input" does the same.
**Fix:** forget the grid (not the command number) when the input the clocks come from changes.

### F4 (nit, Ran): Threshold cells pass light they used to cut
`services/frame_service.clj:62` and `:436`. A live Threshold cell now sees the picture before the dims, so a level it used to cut to black goes out dimmed. Example: Master 0.8, curve 0.2, Threshold 0.3: 0 before, 0.16 now. This follows from D19's order, and a lone Master already ran after Threshold. It is never above live × recorded. Worth a line in the as-built note.

### F5 (nit, Ran): an LTC line's `available()` is trusted as it is
`input/ltc.clj:286`. `-5000` stamps a chunk 26 ms in the future; `1000000` stamps it 5.2 s ago, which reads as stopped timecode. `-1` and counts that aren't whole frames are harmless. An exception ends the reader with a warning, as a failed read does. A line that keeps to Java's contract can't report more than its buffer.
**Fix:** clamp the count to 0 and the line's buffer size.

## Brightness: what I checked
The same 2,916 cases through the show clock at the base and at HEAD: two curves and the full replay fixture; Master, a Master edited up to 3.0, Master off; the other effect before, after, or in the Master's cell, or between two Masters; seven other effects or none; three fader levels; nothing, fader 1 or the look handed back.

- **With a plain Master, nothing is above live × recorded**, on the show or on the grid cue beside it. (Ran)
- **Brighter than base in 131 cases, of two kinds:** 113 with a Threshold (F4), and 18 with a Master whose own maximum was edited to 3.0, in one cell with a Set Color or an Intensity: it now brightens them, as such a Master in its own cell always did. The curve still dims after it. The as-built note covers this one only for the curve.
- **Curve handed back:** the live fader alone. **Look handed back:** the curve still dims. **Master off:** the curve alone; the replayed look never holds a Master (`timeline/replay.clj:27`, Read).
- **Groups off:** a disabled Master or group does nothing. FX sets and While-held cells reach the chain through the cell's `:active?`, so they get the same order. No path orders cells any more. (Read)
- **A live effect that throws** is skipped alone, so the curve's dim, now in the same chain, survives. An unknown effect still darkens the picture. (Read)
- **Preview and offline export:** both read the same composed frames through `cue-render`. (Read)

## MIDI Clock's beat: what I checked (Ran)

| Case | Result |
|---|---|
| Tempo ramp 120 to 150 over 30 s | at most 0.052 beat off, 8 small corrections |
| ±4 ms of jitter, 5 min | at most 0.024 off, 14 corrections |
| Clock halts on Stop, Start 4 s later, transport followed | the nearest-beat align, then one correction the same way; ends at 0.0 |
| Clocks blocked 400 ms, then a burst | the app's BPM jumps for a moment, as before; the beat now recovers |
| 1 % of clocks lost, or doubled, for 2 min | 0.25 beat off either way: the documented limit, but it adds up until the next Start |
| Follow off for 10 s, then on | back on the song's beat |

- **Start, Continue, Song Position, Stop before the first clock, MMC between:** right by the MIDI rules as I read `count-tick` and `stop`. (Read)
- **Corrections don't fight:** a check looks at the settled beat, so one in progress isn't added to. Link's and MIDI Clock's can't both run (`followed?`, `aligning?`). (Read)
- **No jump:** only phase targets move; a cue's place changes through the glide. (Read)
- **A show clock restart** starts with no kept beat and works it out again. (Read)

## Link's shift
`shift-beats` moves every run by as much as the global target, so a cue's own glide is kept, and the same offset twice isn't added up. Right as written; F1 is the gap left. An offset measured before a glide step is applied a tick or two later, a small error the next check removes, as before. (Read)

## SHOW LOCK's learn
Right for cues, effect cells, shows, vibe pads, zone steps and both faders. (Read, with `show-lock-test`'s cases)
- A press learn never takes a CC, and trigger keys and fader keys have different shapes, so a press can't take a fader's control unseen.
- A refused learn is over, its listener goes, and no undo step is made. A capture for a cancelled or replaced learn does nothing and shows no notice.
- Re-learning a pad or a fader still frees its own old control under the lock, as the as-built note says.
- Clearing a cell or deleting a show removes its bindings, so no refusal names something that is gone.

## Does this change what the verify-safety-stage model describes?
**No.** (Read)
- `tick!` still reads app state once and publishes one snapshot from it, with `:engine-inputs` and `:composed` from that state. The MIDI decoder, read once a tick before, is read earlier in the tick.
- `midi-beat-step` changes only phase targets, which the frames of this tick don't read, and its own `try` keeps a throw from stopping the tick. It adds no stage, no branch that darkens or lights, and no safety error key (`[:midi-beat]` is new and isn't one the model reads).
- `show_time.clj` isn't on the Covers list, and its change is the same kind.
- So the runner will list `23e96295` for `show_clock.clj`: move the `Sync:` commit and nothing else. I didn't run TLC.

## Runs
- `clj -M:mac-arm:test -n laser-show.services.show-clock-test`: 69 tests, 498 assertions, green.
- Scratch probes: the beat, a cue in mid-glide with and without the fix, `read-loop!` with a fake line, and the brightness comparison against an export of `66bbba55`.
- Not run: UI tests, full suites, sweeps, timings, TLC, real MIDI, audio or Link.
