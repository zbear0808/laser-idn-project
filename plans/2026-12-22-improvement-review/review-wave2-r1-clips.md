# Wave 2 review, r1: the clips lane (2.4, D4 A)

Read at `0680f205` (the worktree's HEAD is `3c175acc`; the clips files are the same in both). *Ran* = scratch probes in `/tmp/w2clips` calling the real functions. No test suite or namespace was run. Not reviewed: the inputs lane, and the other wave 2 lanes.

**Verdict: LAND.** No bug found that a show would meet. One test should be made stronger; it can go in with the merge.

## Findings

### 1. should-fix: the pinned ledger case doesn't cover the recorder's open pass
`test/laser_show/timeline/recording_walk_test.clj:658-660`. *Ran.*
- The steps end at the press, so `run-walk` presses Stop before the next tick. That tick closes the pass first (`boundary`, then `re-anchor`, `recording.clj` `clock-step`), and the press is dated from the closing pass's old anchors.
- I made `re-anchor` keep one anchor, at the newest tempo: the very mistake the test's message describes. The pinned test stays green, and so do walk seeds 1 to 20 at 500 steps.
- With `[:tick 3]` added after the press, the mutant fails (item at 0.328, ledger 0.400) and the real recorder passes.
- Fix: also run the steps with `[:tick 3]` at the end. Keep the current case, which covers the closing pass.

### 2. nit: a show paused past a loop that is then switched on jumps in ms when resumed
`cue_timing.clj:200-207`, `frame_service.clj:512-514`. *Ran.*
- 120 BPM to beat 20, 60 BPM to beat 40, pause, switch on a loop 0 to 16. The render folds the position to beat 8 (`window-beat`) and reads the old tempos there: 4,000 ms. The first tick after resuming wraps and gives 8,016 ms.
- The brief's rule is that a paused clip is held, then goes on. It needs a tempo change, a pause and that edit, and lasts until resume.
- Fix, if wanted: in the paused branch, forget the tempos when the playhead is past the loop's end, as is done for a show cut shorter.

### 3. nit: a recorded press still ringing over a loop wrap changes age there
`replay.clj` `source-view`, with `one-tempo` at `cue_timing.clj:235-238`. *Ran.*
- Loop 0 to 16, a press at 14, 120 BPM until beat 15.5, then 60. Its age is 1,246 ms before the wrap and 2,012 ms after, one 16 ms tick later. With a tempo that rises, the age goes back instead.
- This follows from the brief ("by the same rule": a wrap sets the time from the beats), so it isn't a departure. But the brief also calls it "the real time since it", which isn't so here. It needs a big tempo change between the press and the wrap; MIDI Clock's or Link's drift is too small to see.
- Fix: say it in the as-built's limits.

### 4. nit: an absurdly small tempo poisons the ms until a seek
`cue_timing.clj:149-172`. *Ran.*
- `tempo` accepts any finite number above 0. A lock of `1e-310` in a hand-edited file gives infinite ms a beat. Once the lock is corrected mid-run, clips that began before the correction read NaN until a seek, restart or wrap; before this change they recovered at once.
- The app's own edit keeps a lock to 20 to 999 BPM, so only a hand-edited file gets there. Nothing on the tick throws in the timing code. 0, negative, NaN, Inf and text are all refused before they reach `:tempos` (*Read*: `ex/bpm`, `playback/cue-bpm`).
- Fix, if wanted: read a lock with a floor where it's read.

## Tried, and it held

| Asked about | Result | |
|---|---|---|
| The core sum | 240,000 random ticks (tempo changes, seeks, pauses, loops of 0.02, 3 and 16 beats) against a separate per-tick sum: worst error 2e-11 ms | *Ran* |
| Wraps longer than one loop | Covered above by the 0.02-beat loop: a tick covers many loops, and the tempos start again once | *Ran* |
| Seek or restart in the same tick as a tempo change | Requests and seeks clear `:tempos` before `advance`, so the new line is at the new tempo, as the brief says | *Read*; seeks also *Ran* |
| Paused: tempo or lock changed, seek, show cut shorter | Held, then real time on. A seek while paused fixes the tempo at the next tick | *Read* |
| Timecode takes over and lets go | `reconcile-runs` drops the run; `chase-at` seeks each tick, so a chased cue never has `:tempos` and uses its beats at the show's tempo; Play afterwards starts a new run | *Read* |
| A run without `:tempos` | Runs aren't saved. After a clock restart or a reload, nil is read at the current tempo, then the next tick sets it | *Read* |
| Takes and capture | They date by beats and the recorder's own anchors, and read none of the ms this lane changed | *Read* |
| A long show under MIDI Clock | The clock's tempo is stored at most 4 times a second, in 0.1 BPM steps. Four hours of a change every time: 57,600 entries, 8.6 MB, 1e-6 ms of drift. At most one `conj` a change, none on a steady tick | *Ran* (time per tick not measured) |
| Offline render | Same `update-cue-timing`, one tempo throughout | *Read* |

**Is the ledger still independent?** Yes. It adds up the app state's BPM tick by tick and never reads the recorder's anchors. 20 ticks back is 333 ms, over the 250 ms cap. It fails the mutant recorder once a tick follows the press, and the old ledger fails on the real one, as the as-built says. The tolerance is unchanged.

**Structure.** No file taken past 1,000 lines in `src`, no copied reader. `played-ms` is the one place ms come from beats for clips, looks and presses.
