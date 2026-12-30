# As built: lane `clips`

**Branch:** `tech-debt-sweep/clips`, from `b5e9232e4`. Items 1.1, 1.2 and 1.13 are done.

## Commits

| Commit | Item |
|---|---|
| `56b2a9264` | 1.1 Cut, Copy, Duplicate and Alt-drag take the selected clips alone |
| `c38b98b61` | 1.2 A new selection takes the place of the old one |
| `49ffd9a4c` | deslop (a docstring) |
| `c7359bb8e` | 1.13 Ctrl+R closes, and 15 keys play again |
| the commit with this note | the docstring again, a gap row in `region_test`, this note |

## What was already fixed

- **`1a4b11d26`** made every way of selecting a clip drop the time selected. It left automation selected, and left time selected when a clip was added to the show or its effect revealed.
- **`timeline-walk-fixes`** moved Escape's code. It fixed none of 1.1, 1.13 or the rest of 1.2.

## How it works

- **1.1:** a region can carry a `:clip-id` and then reaches that clip alone (`region/clips->regions`). `tc/selected-regions` gives the time selected on its lanes, else one region a clip. Consolidate builds its rectangle itself.
- **1.2:** `tc/select-clips`, `select-time`, `select-range` and `select-automation` each clear what they replace.
- **1.13:** the name being edited is only in the editor's local state. `:timeline/start-rename` is gone.

## Behaviour to know about

- **A paste of selected clips selects them and no time.** Before, it also selected the time they span, so a Cut straight after took what lay between. As a result, a second paste lands after the first; it used to land on top of it. A paste copied from a time selection still selects time, as before.
- **A recorded clip's press goes with it** in Cut, Copy, Duplicate and Alt-drag, when the press is on the clip's own lane. The old rectangle took it too. FX partners on other tracks don't go (06 #4 is still open).
- **Automation in the gaps** between the selected clips stays. The old Cut flattened it.
- **Time and a take's range replace each other.** The contract names only the automation half. Without this, Delete and Enter could use the older of the two (verify-a, 01 #1).
- **Adding a clip with Shift or Ctrl still keeps a take's range:** `select-items-clears-the-range-test` pins it.

## Deviations

- **1.13:** 06 #3 suggested keeping the show's view state and dropping the local one. I kept the local one: the menu and the double-click already use it, it resets with the show, and it needs no event.
- **Ctrl+R with a clip selected** renames the track selected, as the README says. There is no clip name field to open.

## Tests changed

- **New:** `clip-commands-take-the-picked-clips-alone-test` and `the-canvas-keeps-only-the-bare-keys-it-uses-test`.
- **Rewritten:** `one-time-selection-at-a-time-test` is now `one-current-selection-test`. `escape-cancels-a-track-rename-test` is now `a-rename-by-shortcut-ends-on-escape-test` (`^:os-specific`) and opens the field with Ctrl+R; the other rename test still double-clicks.
- **Old rule removed:** one line of `prune-drops-a-gone-lane-from-the-selection-test` said that selecting a clip keeps the automation selected.
- **Old claim changed:** `timeline-delete-key-removes-selected-clip` said the canvas claims D for the Duplicate chord. A chord is never a trigger, so it needs no claim.

## Red runs

- 1.1: 10 failures. 1.2: 13 failures.
- 1.13: the claims test named the 15 keys; the UI test timed out waiting for the field to go.

## Green runs

- Unit, on the final code: `timeline-handlers`, `region`, `model`, `take-edits`, `takes-walk`, `timeline-editor` (views), `canvas-input`, `show-lock` and `comments`: 278 tests, 0 failures. `docs-test` too.
- `gesture` and `clipboard` passed after 1.2; their code hasn't changed since.
- Headless UI: `timeline-editor`, `takes`, `timeline-automation` and `timeline-toolbar`: 99 tests, 1 failure, the D claim above. With that assertion changed, `timeline-editor` passed again (55 tests).
- kondo on `src test`: 0 warnings. The reflection check passed.
- Not run: the full suites and the 200-seed sweeps, which are the integrator's.

## Left

- The `:rename-clip` op in `timeline/model.clj` still has no sender (06 #2 lists it with others).
- Ctrl/Cmd+↓ after a plain drag on a take still does nothing: 01 #1 step 2, not in this plan's phases.

## Fix round

From `review-clips.md`, on the merged tree `47950b0ad`. All four findings hold; each was red before its fix.

| Commit | Finding | Fix |
|---|---|---|
| `c4cc7ee90` | 1 | `region/clips->regions` gives a press the span of the clip that starts with it on its lane. This also covers a press picked together with its clip. A press picked without its clip keeps its own span. |
| `dc90b2573` | 2, 3 | `tc/select-point` drops the time and the take range, and keeps the clips and the automation selected. Add Automation's first point goes through it too. Shift+arrow sets its time through `tc/select-time`. |
| `201f3ffc0` | 4 | Ctrl+R does nothing when the track has no row on screen. Opening the folder would be an edit of the show, with an undo step. |

**Tests:** rows in `one-current-selection-test` and `clip-commands-take-the-picked-clips-alone-test`, whose press is now 6 beats under a clip of 4. Finding 4 has a small deftest of its own, `the-rename-shortcut-opens-only-a-name-on-screen-test`: no existing test looks at what the shortcut sets.

**Runs on the final code:** 254 unit tests (`timeline-handlers`, `timeline-editor`, `region`, `model`, `takes-walk`, `canvas-input`, `comments`, `docs`) and 88 headless UI tests (`timeline-editor`, `takes`, `timeline-automation`), 0 failures. kondo and the reflection check are clean.
