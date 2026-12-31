# Check A · 01 #1, 06 #1, 01 #3

Checked at `120e3daba`. Paths are under `src/laser_show/`; `tl/` is `views/components/visual_editors/timeline/`. *Ran* means my own scratch script outside the repo: the real `on-press`, `on-drag`, `on-release` and `on-key`, then the real event pipeline (`pipeline/run-event`), headless. No app, suite or UI test was run.

| Finding | Verdict | Its severity | Mine |
|---|---|---|---|
| 01 #1 three time selections | **Confirmed but overstated.** One of its two Delete cases is rare; a common one is missing | High | **Med** |
| 06 #1 Cut, Copy, Duplicate, Alt-drag use the rectangle | **Confirmed** | High | **High** |
| 01 #3 a held arrow key fills the undo history | **Confirmed** | Med | **Med** |

**One change for 01 #1 and 06 #1? No, two separate fixes** (see the end). **No open plan owns any of the three.**

## 01 #1. Three time selections

### What holds
- **Ctrl/Cmd+↓ after a plain drag on a take does nothing** (*Ran*). The drag gives `:time-selection {:from 0.5 :to 4.0 :lanes [{:track :t :take :k1}]}`; `on-key` returns nil (`tl/canvas_input.clj:556`). Enter works. README line 197 promises both.
- **Delete can act on the older selection** (*Ran*). Main lane 3.5 to 8 dragged, then Alt-drag 1 to 3 on Take 1 from an empty spot: both are live, and Delete removes the main lane's clip.
- **Select Loop leaves the automation selection live** (*Ran*; the finding only read it). Delete then removes automation points, not the loop's clips.

### What's wrong or missing in its text
1. **Alt-drag makes a `:range` only when it starts on empty lane** (*Ran*). On a clip's body, `gesture/start` never looks at Alt (`tl/gesture.clj:257`) and makes a time selection. So:
   - The Delete case needs an Alt-drag from a gap in a take. That's rare.
   - The swap is worse than stated: on a stretch a take's clip fills, no drag that starts there makes Ctrl/Cmd+↓ work, with or without Alt.
2. **The common stale case is missing** (*Ran*). Drag time on an automation lane, click a clip (title or body), press Delete: **the automation points go and the clip stays**. Copy takes the automation too. `handle-select-items` and `handle-clear-selection` (`events/handlers/timeline.clj:98`, `:114`) never clear `:auto-selection`, and `on-key` asks for it first.
3. **Enter has the same fault** (*Ran*). Take 2 dragged, then Alt-drag on Take 1 from a gap: Enter comps Take 2, the older one.
4. **The design was already decided.** The finding found no reason to keep both. The approved, since deleted `plans/2026-12-24-ableton-timeline/00-overview.md` (`git show d74c3ed6c^:…`) says in P1 "The take comp range becomes the same time selection on a take lane", and in §5 that `:time-selection` replaces `:range` and `:auto-selection`. So step 2 finishes an approved change.
5. `docs/VISUAL_EDITORS.md:169` still describes the old drag (a take row's background starts a range).

### Severity: Med
No case loses work for good. The clip you picked is still on screen, and one Undo brings back what went. The swap fails without harm. It would be High only if a wrong Delete were hard to notice.

### The fix
- **Step 1 is right, but "clears the others" is too strong.** The detail panel and effect cards follow the clip selection (`tl/inspector.clj:54`). If selecting automation cleared it, dragging on a clip's own lane would close that clip's card. The rule should be:
  - selecting clips, time, a loop or a range clears the automation selection;
  - selecting automation clears time and range, and **keeps the clips**.
- **What step 1 must keep:** `canvas_input_test/delete-clears-the-automation-selection-test` pins "its automation, not the selected clip", which is this order (clip first, then automation). It stays green under the rule above.
- **Step 1 doesn't fix the swap.** That needs step 2, or a small stopgap: `handle-swap-take` and `on-key` read a one-lane time selection, as Enter does.
- **Step 2 is right,** and so is its question about clicking a take. Today a click comps only after an Alt-drag on the main lane, so without a modifier every ordinary main-lane selection would arm it.
- **Tests:** none covers a clip click after an automation selection. Add that row to the handler test at `timeline_handlers_test.clj:1332`, which already checks that time and automation replace each other. `takes_test.clj:138` should select by dragging, as the Enter test above it does.

## 06 #1. The rectangle around the selected clips

### Evidence (*Ran*, clips picked by click and Shift-click on their titles)

| Picked | Command | Result |
|---|---|---|
| A and B of A, X (track 1) and Y, B (track 2) | Delete, nudge | A and B only |
| | Cut | nothing left; X and Y are gone too |
| | Duplicate, Alt-drag | all four copied |
| A and B of A, M, B on **one** track | Delete | M stays |
| | Cut | M is gone too |
| | Duplicate, Alt-drag | M is copied too |

- The path is as described: `effective-regions` (`events/handlers/timeline/common.clj:165`) calls `selection-for-clips` (`timeline/region.clj:211`), and `handle-copy-move-clips` does the same itself.
- **The one-track case is the ordinary one,** and the finding doesn't give it: pick two clips with another between them, and Cut takes all three.
- **Overlap** (*Ran*): with L at 0 to 8 under A at 2 to 4, cutting A also cuts 2 to 4 out of L.
- **Track automation** (*Read*): the Cut also flattens the track's automation across the whole rectangle (`region/clear`), gaps included.

### Is it meant? No
- `edit-many-clips` calls Alt-drag's whole regions a fact and works around it. It also says Cut and Duplicate "already act on every selected clip", so its author hadn't seen this.
- The ableton-timeline reference marks "whether clicking a title bar selects exactly the clip's time span" as UNCONFIRMED, and has nothing on several clips.
- No test pins the rectangle for a clip selection.

### Severity: High
It takes unselected work in a common edit, and what goes can be off screen. Undo restores the show (*Ran*), and the clipboard holds all of it, so it can be recovered if noticed.

### The fix
- **A region per clip is the right root fix.** *Ran* on the existing functions, with A and B picked: `region/copy` returns A and B, `region/clear` leaves M, and `region/duplicate` keeps the spacing and copies only A and B.
- **The id filter isn't optional.** Without it, a clip or press overlapping a picked one on its lane is still cut. `copy` and `clear-items` need to take the ids.
- **Where overlap comes from** (*Read*): most edits keep light clips on a main lane apart, but take lanes, presses and FX items may overlap, and 06 #4 lists edits that let main-lane clips overlap too.
- **Keep the rectangle for Consolidate,** as the finding says. `effective-regions` also serves Consolidate, so the change belongs in its callers or a second function.
- **Not covered:** Delete takes a recorded clip's press with it (`with-partners`), Cut doesn't. That's 06 #4's subject; decide it there.
- **Tests:** a row for each of the two layouts, next to `cut-copy-paste-region-round-trip-test`. `region-edits-carry-a-main-lanes-envelopes-test` holds the automation.

## 01 #3. A held arrow key fills the undo history

### Evidence (*Ran*: 60 repeats, 33 ms apart)

| Held key | Undo steps after |
|---|---|
| Rotation dial, Right | 50, all "Update param"; two earlier "Add Track" steps are gone |
| Translate, Right | 50, for a move of 0.3 |
| Pose nudge | 50, all "Move Pose" |
| Clip nudge | 1 |
| Rotation dial with `:history/coalesce-key` on the event | 1, and the two earlier steps are kept; one Undo returns to 0° |

I ran two of the six canvases. The other four return the same kind of untagged event (*Read*).

### What's wrong or missing in its text
- **"No doc says one step a key press is wanted" is true of canvases only.** `views/components/gesture.clj:169` says it for sliders: "a key's change is a discrete edit". By reading, a held arrow on any slider fills the history the same way, and sliders are far more common than these canvases. *Not run.*
- The rig strip's Alt+arrow (`views/components/rig_strip.clj:546`) has no key either, but it stops at the end of the row.

### Severity: Med
The edit itself is right. What's lost is the way back: every earlier Undo step, after about two seconds of holding a key.

### The fix
- **The cause is right; the fix is bigger than it needs to be.** `:on-nudge` rewrites six canvases, the keyframe lane and a doc.
- **Smaller:** `interactive-canvas`'s `:on-key-pressed` adds `:history/coalesce-key [:canvas-nudge (source-id canvas)]` to what an arrow key without Ctrl/Cmd or Alt dispatches. One place covers all six canvases, the keyframe lane and the pose nudge. The clip nudge keeps its own key, because a handler's key wins over the event's (`events/handlers/history.clj:395`). Leaving out Ctrl/Cmd keeps each Ctrl/Cmd+↓ swap its own step.
- **Effect:** nudging one point, then Tab and another within a second, becomes one step. Add the selected point to the key if that matters.
- `:on-nudge` is still a fair tidy-up of repeated arrow code, but as its own change.
- **Sliders need the same key** in `slider-key!`, or the same complaint returns. That reverses a documented choice, so say so in the commit.
- **Tests:** no existing test counts undo steps for a held canvas key. Add one to `ui_test/canvas_interaction_test`, which already fires arrow keys at a canvas.

## One change or two?

**Two.** They sit side by side in the code but have different causes:
- **01 #1 is about which selection is current.** Several can be live at once, and each command picks its own.
- **06 #1 is about what a clip selection means.** Even with exactly one selection live, `selection-for-clips` would still turn {A, B} into a rectangle.

A single selection value (`{:kind :clips …}` or `{:kind :time …}`) would fix the first and leave the second as it is. It would also have to let clips and automation be selected together, for the effect cards.

**Order:** 06 #1 first. It's smaller, worse, and needs no decision. Then 01 #1 step 1, then step 2 once the click question is answered. All three edit `events/handlers/timeline/{common,region}.clj`, so one lane should have them.

## Plans and branches

- **No plan under `2026-12-29-*` or `2026-12-28-timeline-user-walks` owns any of this.** The nearest are `edit-many-clips` (names Alt-drag's regions, leaves them) and `time-commands-menu` (what a right-click selects).
- **`origin/timeline-walk-fixes/integration` isn't merged, and has already built `time-commands-menu`, `loop-that-fits` P1 and `escape-blackout`.** By its diff it fixes none of the three findings. It does move the code 01 #1 would edit: `handle-escape-or-estop` is gone, and a new `escape-event` in `tl/canvas_input.clj` lists every selection key, `:range` included. **Start these fixes after it lands.**
- `edit-many-clips` phases 1 and 2 are next in that work and touch `tl/gesture.clj`. Its line that Cut and Duplicate "already act on every selected clip" should be corrected when 06 #1 is fixed.
