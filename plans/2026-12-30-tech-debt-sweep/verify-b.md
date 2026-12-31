# Check of 02 #1, 12 #1 and 12 #2

**Read at:** `120e3daba` (branch `tech-debt-sweep/review`). Paths are under `src/laser_show/` unless they start with `test/` or `plans/`.
***Ran*:** two one-shot headless probes of the test-mode app (`/tmp/tdsweep-vb/probe.clj`, `probe2.clj`; output in `out.log`, `out2.log`), macOS. Real key taps for the renames and a real click for the preset in 12 #2; the other steps are dispatched events. Dragging one cell onto another was sent as its event, not dragged.

| Finding | Verdict | Severity: theirs → mine |
|---|---|---|
| 02 #1 | Bug confirmed; its account of the Escape plan is wrong, and the fix is already built, unmerged | High → Med now, Low once that branch lands |
| 12 #1 | Confirmed, and easier to hit than it says | High → Med |
| 12 #2 | Confirmed, and the effects editor does it differently | High → Med |

## 02 #1. The rename field, and Escape that is also E-STOP

**Verdict: confirmed but overstated. Med.**

### What happens (*Ran*)
Projectors tab, one calibration effect, a cue playing, the row's rename field focused, Escape:

| | Rename | E-STOP | Cues |
|---|---|---|---|
| Before | open | off | 1, playing |
| After | closed | **on** | **0**, stopped |

- **Path:** `views/components/list.clj:225-228` handles Escape and doesn't consume it. The accelerator at `views/components/title_bar.clj:162` then sends `:vibe/estop-on`.
- **Cause checked:** with a handler added to the same field that only consumes the key, the rename closes, E-STOP stays off and the cue keeps playing.
- **Severity:** the result is as bad as it says. But it takes renaming a calibration effect while a show plays, and that is set-up work, so not "ordinary use".

### Does `plans/2026-12-29-escape-blackout` fix it?
**Yes, in the design and in code. The calibration rename needs nothing more.**

- **Design:** §4 P2 names both fields, `inline_edit.clj:47` and `list.clj:226`, says the main window's one reaches E-STOP today, and says to consume the key. Contract row X10: "any rename field … cancels the rename only".
- **Built:** `87134e821` adds `(.consume e)` to both. It is on `origin/timeline-walk-fixes/integration`, not on master or this branch. That branch's copy of the plan says "Built … not merged".
- **Tested there:** `escape-keeps-a-rows-old-name-test` and `escape-keeps-a-chains-old-name-test` now assert no BLACKOUT. The first uses the same `rename-text-field` as the calibration list, in a window where an unconsumed Escape is now BLACKOUT, so it fails if the consume goes. *Read*, not run.

### Wrong in the finding
- "The double meaning would stay": no, P2 removes it.
- "That plan's list … doesn't have this one": true of the table in §1.1 only. §4 has it.
- The extra test row (Escape in a calibration rename leaves E-STOP off) repeats a rule those two tests hold.

### Bug 2: Enter on an untouched name (*Ran*)
Confirmed, on the cue editor's header (the finding ran the effects one):

| Cell | After Enter with nothing typed |
|---|---|
| Empty slot, editor open | `{:items []}` becomes `{:items [] :name nil}`: **one undo step, the show is unsaved, and the empty cell is no longer pruned on save** |
| A cue with a name | no change, no undo step |

- "So it makes a cell" isn't quite the cause: opening the editor already placed one. The `:name nil` key makes `empty-chain?` (`state/grid.clj:223`) stop treating it as empty.
- Low. The Escape branch doesn't fix this one.

### The fix
- **Don't fix Escape here.** Land the other branch; a second edit to the same lines only conflicts.
- **Bug 2 alone is one line:** `:on-action` in `inline_edit.clj` makes the same comparison as `on-blur!`.
- **The shared `rename_field.clj`** is reasonable but is then Low clean-up, after that branch lands. Leaving the Shows cell out is right. The track rename keeps its state locally (`swap-state`), so the component must take functions or events for commit and cancel, not only event maps.

## 12 #1. Paste in a chain list does nothing when the selected id is gone

**Verdict: confirmed. Med.**

### What happens (*Ran*)

| Steps | Paste | Notice, undo step |
|---|---|---|
| Copy an item, add a preset, Undo, Paste | nothing | none, none |
| Paste a second time | nothing | |
| Click a row, then Paste | works | |
| **Paste, Undo, Paste** | nothing | |
| Copy, clear the cell, new cue in that slot, Paste | nothing | none |
| The same, after clearing the selection (what Escape in the list sends) | works | |

- After the Undo the header says "1 selected" (*Ran*; the finding only read it).
- **Path:** `events/handlers/list.clj:199` → `insert-after-id` (`animation/item_tree.clj`) returns the tree unchanged.

### What the finding missed
- **Paste, Undo, Paste** is the most ordinary way in, and needs no other edit.
- **It doesn't recover by itself.** The failed paste selects the ids it didn't insert, so the next one fails too, until the user clicks a row or clears the selection. An empty list has no row to click.

### Severity
Nothing is lost: the clip stays on the clipboard and the chain is unchanged. The user meets a dead Paste with no message. That is Med, not "loses work".

### The fix
- **Step 1 is right, small, and enough for Paste.** Append in the public `insert-after-id` (or in `handle-paste-items`), not in `insert-relative-to-id`: that one recurses into groups and would append in each. `move-items` already checks before it calls, so it doesn't change.
- **Step 2 (`live-selection` on read)** is the root-cause half, and corrects the header and the enabled Copy, Cut and Delete buttons. Worth doing with step 1.
- **Step 3** (key by cell id) only stops a new cue inheriting the old selection. Steps 1 and 2 already make that harmless, so it can wait for 12 #2.
- **A gone cell must stay a no-op:** `a-late-paste-for-a-cell-that-is-gone-writes-nothing-test` holds that. Step 1 doesn't touch it, because `:chain/set-items` refuses a gone cell.
- **Tests:** one row in `list_handlers_test` (selection not in the items: appended). No test covers it today; `insert-after-id-test` has only targets that exist.

## 12 #2. An open cue editor can edit a different cue

**Verdict: confirmed. Med.**

### What happens (*Ran*)
Cue A's editor open, on A's slot:

| Then | Result |
|---|---|
| Cue B is moved onto A's slot | A is deleted; the editor stays open, still naming A's id |
| Click "Square" in the open editor | **B gets the preset**; the editor's list shows 0 rows |
| Send the editor's rename event | **B is renamed** (not in the finding) |
| Undo twice | B is as it was |
| Clear the slot, add a preset | a **new cue** in the slot; the editor shows 0 rows |
| Move A to a free slot | the editor follows, its selection stays under the old slot |

- **Path:** `views/dialogs/cue_chain_editor.clj:29-34` falls back to the stored slot. `handle-cue-chain-add-preset`, `-set-name` and `-set-trigger-mode` then go through `placed` (`events/handlers/cue_chain.clj:28`), which takes whatever is in the slot or makes a cell.
- **By reading:** target, Speed, "New Show from Cue" and Controls carry the slot too, so they also reach B. Events that name an item of A do nothing.

### What the finding missed: the effects editor
It doesn't go blank. It reads its cell by slot (`effect_chain_editor.clj:63`), so after the same move it **shows B's chain** (*Ran*: B's one effect listed). Its add, name and Active events go to B, which is at least what it shows. Its list edits still name A and do nothing (*Read*: `cell-gone?` in `handlers/chain/core.clj`). So half the window works.

### Severity
The user must first replace or clear the very cell whose editor is open, and Undo takes the edit back. After that it edits B without showing it, and B may be playing. Med.

### The fix
- **The direction is right:** hold the key, look the slot up for the title only, close when the cell goes. It is the root cause, and `:step-grid/*` already names its cue by `:cue-key`.
- **Smallest useful version, S:** close the editor when its cell goes. That ends every wrong edit above, because each needs the cell gone. Carrying the key through every event and list id is the M part. Alone it would leave an open window whose buttons do nothing.
- **Where to close:** not only in `grid/delete`. Undo can also remove a cell (paste a cue into an empty slot, open its editor, Undo), and `keep-empty` puts back only empty ones (*Read*). One check after each event, for both editors, covers move, clear, undo and redo.
- **What it breaks:** little for the small version. For the full one, slot-keyed list ids appear in about 20 test files, most in `list_handlers_test` (52 lines) and `cue_chain_list_test` (29).
- **Tests:** none covers it today. One handler test with rows for move, clear and undo, on both grids.
- **Order:** 12 #1 steps 1 and 2 first, then the close. The re-keying is optional after that.
