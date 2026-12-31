# Build review: lane `clips` (1.1, 1.2, 1.13)

Read at `47950b0ad`. Paths are under `src/laser_show/`. *Ran* means a headless script outside the repo that calls the real handlers and `on-key`; for finding 1 it then loaded the merge base's versions of the same files and ran again. I ran no test namespace.

## Findings

### 1. should-fix · A press longer than its clip stretches Duplicate, Copy, Paste and Cut (new in this branch)

`events/handlers/timeline/common.clj:198` (`picked-clips`), `timeline/region.clj:236` (`clips->regions`). *Ran.*

A recorded clip's press gets a region over the press's own length. A press can outlast its clip: dragging a clip's right edge shortens the clip and leaves the press alone (`gesture.clj:227`, `trimmed-ids`).

A HIT clip at 0 to 2, whose press is 0 to 6, on a track with automation:

| Command | Merge base | Now |
|---|---|---|
| Duplicate | the copy starts at 2 | the copy starts at 6 |
| Copy | 2 beats long; Paste leaves the cursor 2 further on | 6 beats long; the cursor goes 6 further on |
| Cut | the automation from 2 to 6 is untouched | the automation from 0 to 6 becomes a straight line, so a point at 5 is lost |

So a second Paste also leaves a gap, and Cut changes automation outside the picked clip.

**Fix:** the press goes along, but adds no time of its own. For example, give a partner press the span of the clip it started (they share a start, and a mark is taken whole when its start is inside).

**Test:** in `clip-commands-take-the-picked-clips-alone-test`, the press is 0.5 beats under a 4-beat clip, so it can't see this. Make it longer than the clip and check where the copy lands and the automation after the clip.

### 2. should-fix · Clicking an automation point doesn't replace the time selected, so Delete removes clips

`events/handlers/timeline/automation.clj:264` (`handle-select-point`). *Ran.* Not new, but it is the 1.2 rule: selecting automation clears time and range.

1. Drag time over a clip.
2. Click a point on an automation lane. Both are now live.
3. Press Delete. It sends `:timeline/delete-selection`: the clip goes and the point stays.

A range for takes also stays live. Delete then takes the point, but Enter and Ctrl/Cmd+↓ still use the range. The pose lane already gets this right (`poses.clj:36`, `in-lane`).

**Fix:** `handle-select-point` drops `:time-selection` and `:range`, and keeps the clips. Leave `:auto-selection`: a click on a point inside it may be the start of dragging it.

**Test:** a row in `one-current-selection-test`. `delete-removes-the-selected-point-test` can keep its row for both being live; it tests `on-key` alone.

### 3. should-fix · Shift+→ can select time beside the clips selected

`events/handlers/timeline/region.clj:319` (`handle-nudge-selection`). *Ran.* Not new, but it is a key that should replace a selection and doesn't.

1. Select clip A.
2. Shift-click an empty part of the track. This leaves a time selection with no length, and `select-time` keeps A selected on purpose.
3. Press Shift+→. The time now has a length, and A is still selected.

Cut and Delete then act on the time, while 0 (deactivate) acts on A.

**Fix:** set the new time through `tc/select-time`, which clears the clips once the time has a length.

**Test:** one row in `one-current-selection-test`.

### 4. nit · Ctrl+R on a track that isn't shown opens its name field later

`views/components/visual_editors/timeline_editor.clj:429`. *Read.*

With the selected track inside a collapsed folder, Ctrl+R sets `:renaming-id`, but no row draws the field. Opening the folder later shows the field, and it takes the keyboard. **Fix:** set it only when the track is among `(:rows value)`.

## Checked, nothing found

- **Overlaps:** a clip over or under a picked one stays whole, on main and take lanes. Two picked clips that overlap don't cut each other.
- **A copied clip's press:** its group includes the start beat, so cutting the original leaves the copy's press.
- **FX items** go alone; their partners on other tracks are listed as left. Master automation isn't reached by the clip commands.
- **Automation between picked clips** stays in Cut, and Paste and Duplicate lay one run per clip and leave the gap. Under a picked clip, Cut still flattens the track's automation, also where another clip overlaps it: as before.
- **Paste:** `:clips?` survives the clipboard, and Paste Time ignores it. A copy of a time selection still selects time.
- **Consolidate** and every command on a time selection take the same regions as before.
- **Claimed keys:** a press with Ctrl/Cmd or Alt is never a trigger (`input/keyboard.clj`, `decide`), so dropping the 15 keys loses no shortcut.

VERDICT: land after fixes
