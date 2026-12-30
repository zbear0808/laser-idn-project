# Review, wave 1: loop, time menu, keyframes, Master, and the merge

Read at `b3c956c0d` against merge base `d6a9b1f42`. Lens: correctness, and where the lanes meet.

## Findings

### 1. should-fix: with Loop on over the whole show, "Loop start" in the inspector does nothing
*Ran* (a probe of `apply-op` and `loop-inside`; no test namespace run).

- **Where:** `src/laser_show/views/components/visual_editors/timeline/inspector.clj:358` (`loop-event`) and the "Loop start" field below it, with `timeline/model.clj:1277` (`loop-inside`).
- **What:** on a 64-bar show, press Loop (`{:start 0.0 :duration 256.0}`), then type 32 in Loop start. The op is `:start 32 :duration 256`, which ends past the show. `loop-inside` sees the same duration and a new start, takes it for a moved loop, and moves it back to 0. The result equals the old loop, so there is no edit and no undo step, and the field goes back to 0.00.

| Loop before | After typing 32 in Loop start |
|---|---|
| on, `[0, 256)` | `[0, 256)`, unchanged |
| switched off again, `[0, 256)` | `[0, 256)`, unchanged |
| no range yet | `[32, 256)` |
| the old default, `[0, 4)` | `[32, 36)` |

- **Why it matters:** the rule in `loop-inside` is older than this branch, but before it the first Loop was 4 beats long, so the field worked. Now the whole show is what the first Loop gives, so the field fails in the commonest case. Until P2's range field lands, it is the only place to type where a loop starts. Typing the length first does work.
- **Fix:** have the start field keep the loop inside the show: send `:duration` as the smaller of the present duration and `effective-length` − start (at least `takes/min-clip-length`). `[0, 256)` then gives `[32, 256)`, as with no range yet, and `[0, 4)` still gives `[32, 36)`. Leave `loop-inside` alone: dragging the brace needs its rule.
- **Test:** a row in `inspector-test`, beside the `timeline-loop-start` row, with a whole-show loop and "32" typed. The present rows start from `[2, 6)` and miss it.

### 2. nit: `docs/VISUAL_EDITORS.md` still says a Master lane needs Automation Mode
*Read.* Its "Lanes" paragraph (about line 245) says Automation Mode shows "one for each Master fader with points, last". Since `ad9996c11` that lane shows with the mode off too, a track high (`timeline/layout.clj:403`). Add that sentence.

## Checked, nothing found (*Read*, except where it says *Ran*)

- **The hand merges.** `now_playing.clj` has both the new ⏮ and Loop and the held ▶. `canvas_input.clj` has one `active-time-selection?`, used by the menu, and `escape-event`. `number_spinner.clj` and `commit_field.clj` share `undo-filter` and both go home. The README's Escape row says BLACKOUT. `QUICKSTART.md` equals master's and names no key that changed. No caller is left of `:shows/previous`, `escape-or-estop` or `numeric-value-factory`.
- **Bad numbers.** *Ran:* `whole-loop` is nil for a length of NaN, Inf, −4 or text, and `clip-past-end?` is false for a NaN clip under a NaN, Inf or −4 length. *Read:* a NaN Master level is not dark, and the preview scans points only while a Master is at 0.
- **Undo.** Loop, the time commands, Group and the Keyframes tick are one step each. A click on the end marker only seeks.
- **New and Open.** `time-selection-at` reads the selection only while the editor is open on that show. The preview's dark timer is on its canvas and clears once the pane isn't dark.
- **An empty show.** Both Loop buttons, the checkbox and Ctrl+L with nothing selected write nothing.
- **A chased show.** The player's Loop and ⏮ are disabled, and `:timeline/seek` from the end marker is refused.
- **Take lanes.** The time selection's lane must match the clip's lane for the menu to keep it, and a take's items don't raise "Past the end".
- **Recording with Loop on.** The handler changes only the range the first press writes; the recorder's loop code is untouched.
- **Keyframes.** The tick uses the top-level clip's window for a child's effect too, which is the beat it plays on. Tracks keep 4 beats, looping.

**Tests if a change is taken back:** each handler, menu, layout, pose and spinner change has an assertion that would fail. The one exception is the drawing of "Past the end: doesn't play" (`timeline_editor.clj:193`): only its rule is tested, as the plan says.

## Not run
No test namespace, UI suite or app. Two scratch probes ran under the lock, outside the repo.

**Verdict: LAND AFTER FIXES** (1; 2 can go in the same commit)
