# 06 · Timeline domain

Read at `120e3daba`. Paths are under `src/laser_show/`; `tl/` is `views/components/visual_editors/timeline/`. *Ran* means a scratch script outside the repo that called the real handlers and `model/apply-op` on small shows.

## 1. Summary

The domain is sound where it is hardest: recording's boundaries and its one fold, takes, replay, the point edits and the chase are pure, layered and pinned. The debt is in clip and region editing, which arrived on 2026-12-25 (`7b54c7a83`) beside the older op model and never joined it. So there are two sets of clip arithmetic, two ways to apply an edit, and rules that hold for one command and not the next. That has produced real bugs: **Cut deletes clips you didn't select**, and ⌘R opens a rename field that can't be closed. `model.clj` (1,434 lines, up from 1,247 on 2026-12-13) isn't worth splitting for its size; findings 2, 5, 6 and 8 take out what doesn't belong there.

## 2. Findings

### 1. Cut, Copy, Duplicate and Alt-drag act on the rectangle around the selected clips, not on the clips
**Parallel concept, a bug · High · Ran**

- **Where:** `timeline/region.clj` `selection-for-clips` (one span, every lane) → `events/handlers/timeline/common.clj` `effective-regions` → `handle-cut-region`, `handle-copy-region`, `handle-duplicate-region` in `events/handlers/timeline/region.clj`; `handle-copy-move-clips` there does the same itself.
- **What happens:** track 1 has A at 0–4 and X at 6–10; track 2 has Y at 0–4 and B at 8–12. Select A and B only:

| Command | Result |
|---|---|
| Delete, move, nudge, quantize, deactivate | A and B only |
| Cut | **all four clips are gone** |
| Duplicate, Alt-drag | all four are copied |

- **Why it matters:** Cut loses unselected work, and the screen highlights only A and B. A long unselected clip that crosses the rectangle is cut in pieces.
- **Root cause:** a clip selection is turned into a time selection, a different thing, so the region code can be reused.
- **Fix:** in `region.clj`, a `clips->regions` that gives one region per selected clip (`{:track :take :from :to}`). `copy`, `clear` and `paste-result` already take regions of different spans. Consolidate keeps the rectangle, since it merges a stretch. A clip that overlaps a selected one on the same lane still needs an id filter in `copy` and `clear-items`.
- **Cost:** `timeline/region.clj`, `handlers/timeline/common.clj`, `handlers/timeline/region.clj` · S–M · medium risk. **Tests:** `cut-copy-paste-region-round-trip-test` uses a time selection only; add a row for two clips on two tracks with others between. `region_test.clj` holds the rest.
- **Tried to refute:** in Live a clip selection is a time range, so a rectangle could be meant. But here clips toggle one by one and Delete takes only those. `docs/VISUAL_EDITORS.md` says C copies "the clips". `plans/2026-12-29-edit-many-clips@98bd263f` knows Alt-drag copies whole regions, but says Cut and Duplicate "already act on every selected clip", which misses that they act on more.

### 2. Four handlers edit the show around `apply-op`
**Architecture · Med · Read**

- **Where:** `handle-paste-region`, `handle-duplicate-region`, `handle-copy-move-clips` (`handlers/timeline/region.clj`) and `handle-add-grid-cue-to-track` (`handlers/timeline.clj:364`). Each calls `region/…-result` or `overwrite-for-items`, normalizes, writes the show, prunes the selection and types its own undo label.
- **Cost:**
  - The model has `:paste-region` and `:duplicate-region` ops that nothing in `src/` sends (only tests do), so the tested path isn't the one that runs. `:duplicate-clips`, `:move-tracks` and `:rename-clip` have no sender either.
  - The "one row, so land it on `to-track`/`to-take`" rewrite is in both `region/move-result` and `handle-copy-move-clips`.
  - `model/apply-op`'s guard against non-finite numbers and its `:snap?` rule are skipped, so each handler snaps by hand.
- **Root cause:** `apply-op` returns only the cue, and these handlers need to know what was made, to select it.
- **Fix:** `model/apply-op-result` returning `{:cue :made-ids :selection}`, with `apply-op` as its `:cue`. `tc/op-effects` takes the result and selects. Add a `:copy-clips` op for Alt-drag and an `:add-content` op for a grid cue. Delete the ops with no sender.
- **Cost:** `model.clj`, `region.clj`, `handlers/timeline.clj`, `handlers/timeline/{common,region}.clj` · M · medium risk: undo labels must stay. **Tests:** `timeline_handlers_test.clj`, `region_test.clj`, `ghost-matches-committed-clip-test`. Do it with finding 1.

### 3. ⌘R opens a track's rename field for good, and does nothing for a clip
**Jank, a bug · Med · Read**

- **Where:** `handle-start-rename` (`handlers/timeline.clj:687`) sets `:renaming-id` in the editor's view state. The header keeps its own in local state (`tl/header.clj:125`, `:397`, `:508`, `:558`), and `timeline_editor.clj:499` reads `(or local session)`.
- **What happens:** the field's `close!` (`tl/header.clj:187`) clears only the local one, and nothing in `src/` clears the session one. After ⌘R, Enter and Escape leave the field open. With a clip selected, ⌘R stores the clip's id, which no row header matches; the `:rename-clip` op that was to follow has no sender.
- **Root cause:** one fact in two places, joined by `or`.
- **Fix:** one store. Keep the session one, and have the menu, double-click and `close!` dispatch to it. For a clip, focus the inspector's name field or drop the case.
- **Cost:** `handlers/timeline.clj`, `timeline_editor.clj`, `tl/header.clj` · S · low risk. **Tests:** a handler row for close; one key press in the header's existing rename UI test. Fits with 02's shared rename field.
- **Tried to refute:** searched all of `src/` for `renaming-id`; every other hit is the chain list's own.

### 4. Clip ops don't agree on two rules: no overlap on a main lane, and a press goes with its clip
**Parallel concept · Med · Ran**

| Op | Cuts what it lands on | Takes the press along |
|---|---|---|
| `:move-clips`, `:add-clip`, paste, duplicate and move region | yes | yes for `:move-clips` |
| `:set-clip-track` (the inspector's Track combo, `tl/inspector.clj:129`) | **no** | yes |
| `:quantize` | **no** | yes |
| `:trim-start`, `:trim-end` | no (kept so by `edit-many-clips`) | no |
| `:delete-clips` | n/a | yes |
| `:set-clips-muted` | n/a | **no** |

- **Examples:** dragging C onto track 1 cuts the clips under it; choosing track 1 in the inspector leaves C on top of both, and all play. Deleting a recorded clip removes its press; deactivating it leaves the press playing its pulse. `with-partners`' docstring says "An edit to one is an edit to all".
- **Fix:** the inspector sends `:move-clips` with `:delta 0.0 :to-track :snap? false`, and `:set-clip-track` goes: `docs/RECORDED_SHOWS.md` C-3 already describes the two as one move. `:quantize` ends with `region/overwrite-for-items`, as `:move-clips` does. `:set-clips-muted` uses `with-partners`.
- **Ask the owner:** whether quantize should cut a neighbour, and whether deactivating a clip should silence its press.
- **Cost:** `model.clj`, `tl/inspector.clj`, C-3 · S · medium risk for quantize: Record Quantization uses it. **Tests:** `model_test.clj` (`set-clip-track-moves-off-the-lane-test`, the partner tests), `takes_walk_test.clj`. `no-overlap-invariant-region-walk-test` covers region ops only; give it these.

### 5. Cutting and shifting a clip is written twice
**Reuse · Med · Read**

| Job | `region.clj` | Already there |
|---|---|---|
| does it meet [a b)? | `overlaps-span?` | `takes/touches?` |
| cut a span out | `cut-span-out` | `takes/cut-out` |
| split at a beat | `split-at-beat` | `model/split-clip` |
| shift nested starts | `shift-nested` | `model/shift-nested-starts` |
| move by a delta | `shift-item` | `model/move-clip` with no snap |
| span of clips | `span-of`, `selection-for-clips` | `model/clips-span` |

- **Difference that matters:** `model/shift-nested-starts` tests `number?`, so it shifts a NaN start; `region/shift-nested` tests `finite`. The second is right (AGENTS.md, Bad values).
- **Root cause:** `model` requires `region`, so `region` couldn't require `model`, and the private ones in `takes` weren't made public.
- **Fix:** put them once in `takes.clj`, which already owns `clip-to`, `start-of`, `end-of` and `min-clip-length`; or move that clip arithmetic to a new `timeline/clips.clj` below all three, which is the clearer name.
- **Cost:** `region.clj`, `takes.clj`, `model.clj`, plus aliases in callers · S–M · low risk. **Tests:** `region_test.clj`, `take_edits_test.clj`, `takes_walk_test.clj`.

### 6. `model.clj` still re-exports and copies the track tree
**Reuse · Low · Read**

- **Where:** `timeline/tracks.clj` was made to own it (`45eacaea4`, "delegate model to tracks"), but `model.clj` keeps 12 fns of the same names, 61 lines. Seven delegate; `find-track`, `track-group?`, `leaf-track?`, `leaf-track-ids` and `muted-track-ids` are whole copies (the last is identical). `region/lane-order` is one more wrapper.
- **Also:** walks written out again at `recording.clj:79`, `layout.clj:51` and `:133`, `handlers/timeline/common.clj:49` and `:118`, `tl/inspector.clj:52` and `tl/recording.clj:153`. The `recording/leaf-tracks` copy was noted on 2026-12-13 and is still open.
- **Fix:** callers require `timeline.tracks`; delete the wrappers; add `tracks/leaf-tracks`. 45 lines in `src/` call the wrappers.
- **Cost:** about 15 files, aliases only · S · low risk. **Tests:** the compiler and the existing suites.

### 7. The Shows table learns that an edit was refused from the notice's timer
**Jank · Med · Read**

- **Where:** `commit-current`, `start-edit` and `handle-commit-edit` (`handlers/shows.clj:262`, `:273`, `:299`) test `(:dispatch-later effects)`.
- **Why it matters:** that key is there only because `notice/show-notice` schedules its own clearing. A successful edit that shows a notice would count as refused, and a notice that stays up would make a refusal count as saved, closing the field on the bad text.
- **Milder form:** five places in the timeline handlers read `:history/description` to ask "did the op change anything?" (`handlers/timeline.clj:267`, `:453`; `handlers/timeline/region.clj:317`, `:330`; and `handle-add-effect-to-timeline-item` compares states instead).
- **Fix:** `apply-edit` returns `{:effects … :refused? true}`, or `commit-current` asks `edited` for `:problem` before it builds effects. For the ops, finding 2's result says `:changed?`.
- **Cost:** `handlers/shows.clj` · S · low risk. **Tests:** `shows_handlers_test.clj`, which already covers the refused draft.

### 8. "Where does this curve live" is answered in five shapes
**Parallel concept · Med · Read**

- **Where:**
  - Setters: `set-envelope`, `set-track-envelope`, `set-master-envelope`, `set-clip-modulation` in `model.clj`: get the points, `edit-points` in a window, write back if changed.
  - Finders: `automation/envelope-of`, `track-envelope-of`, `master-envelope-of`, joined by `automation/lane-target`; and `marker/place`, which finds the same op and origin from an effect id alone.
  - `param-recording/pass-writes` branches clip against track for the same steps, and builds the `:set-track-envelope` op by hand where its clip branch asks `lane-target`.
- **Cost:** a rule about curves is made up to four times. `edit-automation` needs its own `case` and set of the four op names, and `op-label` lists them again.
- **What really differs:** the origin (a clip's own beat 0, or 0.0), the window, and that a clip or track edit re-enables an overridden parameter while the Master has no override.
- **Fix:** let `lane-target` also return `:window`, and add its inverse `automation/with-points [cue lane pts]`. One `:edit-curve {:lane … :edit …}` op replaces the four. `marker/place` finds the lane and calls `lane-target`. The lane ids exist and are already what the editor selects by.
- **Cost:** `automation.clj`, `model.clj`, `marker.clj`, `param_recording.clj`, the handlers and gestures that build ops, `docs/RECORDED_SHOWS.md` C-4.4 · M–L · medium risk. **Tests:** `automation_test.clj`, `model_test.clj`, `param_recording` tests, `preview-equals-commit-test`.
- **Tried to refute:** most callers already go through `lane-target`, so the pain is inside the domain. Do it when a fifth kind of lane comes, or with finding 9; not on its own.

### 9. Clip modulation has an op and a render path, and no way to use it
**Jank · Low · Read**

- **Where:** `:set-clip-modulation` (`model.clj`, about `:960`), `:modulation` in `automation/normal-effect`, and `modulated` with its checks in `animation/effects.clj:151`–`:190`, which every playing effect goes through.
- **Evidence:** nothing in `src/` sends the op; `git log -S` finds no view or handler that ever did. It came with `b1a051ffc` and appears in no doc. Two tests keep it alive.
- **Fix:** delete it, or plan its UI. Waves on a clip now do a similar job. **The owner decides:** it may be a feature half built.
- **Cost:** 3 files and 2 tests · S · low risk. A dead-var search can't find it, because the op is data.

### 10. Small reuse
**Reuse · Low · Read**

- **Beats and ms:** `60000.0` is written out nine times in `timeline/` (`recording.clj:322`, `:408`, `:417`; `recording_capture.clj:177`; `recording_takes.clj:325`; `playback.clj:152`, `:185`; `waves.clj:107`, `:123`) and in `services/`, `animation/`, `routing/` and views. One `cue-timing/ms-per-beat` would do. `layout.clj:620` writes out `timecode/beats->seconds`. No copy is wrong today.
- **`mapv-same`:** `model.clj` `mapv-identical` and `automation.clj` `mapv-same` still copy `common/util.clj:194`. Still open from 2026-12-22 (03, "written three times").
- **Why a show can't sync:** three tables of words for one set of reasons: `turn-off-text` (`handlers/timeline.clj`), `refusal-text` (`handlers/shows.clj`), `sync-problem-words` (`events/helpers.clj:78`). They belong together, by `shows/sync-problem` or in `status/words.clj`.
- **`recording.clj` requires `layout`** only for `bar-beat-label` (`:232`). The label belongs in `timecode.clj`, beside `format-clock`.

## 3. Looked at and left alone

- **Recording: session, capture, takes.** The 2026-12-13 split holds. `boundary-kind` decides and `apply-boundary` acts.
- **Two folds of look changes** (`replay/fx-items` and `sp-look-change`). The overlay must commit looks as they arrive and the write sorts them at the end; `spans-agree-with-pass-takes-test` holds them together.
- **`clock-step` keeping identical values.** It is what lets a quiet tick allocate little.
- **Capture's own stamps beside the session's.** One is in global beats with no passes, the other in show beats with them.
- **Record Quantization as a second dispatched op.** Decided: its own undo step, as in Live.
- **Keyframes, automation and modulators.** Different things: whole poses over a period, one parameter over beats, a live source. `keyframe_curves.clj` is the one bridge.
- **Loop edits turned into a clip and back** (`loop->clip`). Two lines that reuse the trim rules.
- **Normalizing in `apply-op` and again in the middleware.** The first is needed to prune the selection, the second catches edits by other handlers, and a valid cue comes back identical.
- **`apply-chase` and `apply-djlink-chase`.** Same loop, different sources; they already share `chase-at` and `inside?`.
- **An op in three lists** (`op-types`, `apply-op*`, `op-label`; 70 ops). A table would be tidier, but a missed entry only logs or gets a plain label.
- **Automation Arm skips a clip's grouped effects but records a track's.** Uneven, but C-4.6 states it.
- **`layout.clj` at 890 lines.** Rows, viewport, ticks and curve geometry, all pure and all read by the same canvas.
- **Cut clears a track's envelope under a clip and Delete leaves it** (*Ran*). C-4.8 says both. Ask again when finding 1 is fixed.

## 4. For other areas

- **01 (visual editors), its finding 1:** I ran its Select Loop case. With an automation selection showing, Select Loop then Delete flattens the curve from beat 1 to 3 and leaves the clips. `handle-paste-region` also sets `:time-selection` without clearing `:auto-selection`.
- **02 (views):** finding 3 here touches the timeline copy of the rename field.
- **03 (events):** agrees with its finding on two sets of show transport events. `:timeline/update-tracks` also doesn't call `prune-selection`, so an audition or solo of a deleted track stays in the view state.
- **05 (animation):** finding 9's render half is in `animation/effects.clj`.

## 5. Not read

- All of `timeline/**`, `events/handlers/timeline.clj`, `events/handlers/timeline/*.clj` and `events/handlers/shows.clj` were read.
- Views were read only where a finding needed them. `handlers/recording.clj` was read in part.
- Tests were searched, not read through. The proposed fixes weren't built or tried.
