# Review: model and playback (`ableton-timeline/qa1-qa3`, b6c6bcfcf)

"Ran" = a scratch probe on the branch's classpath (`/tmp/mprobe/`), calling the pure functions. No suites were run.

## Blocker

### 1. The time commands leave Master automation behind. Ran
`src/laser_show/timeline/region.clj:529` `insert-silence` and `:551` `delete-time` (and `paste-time`, `duplicate-time`, built on `insert-silence`) shift items, track envelopes, loop and length, but never `[:master :automation]`.

Input: clip at 8, track Hue points at 0/8/16, Master `:slider-1 [[0 1] [8 0] [16 1]]`.

| Op | Clip | Hue | Master |
|---|---|---|---|
| insert 4 beats at 4 | 8 -> 12 | `[0 12 20]` | unchanged, `[0 8 16]` |
| delete `[0 4)` | 8 -> 4 | `[0 4 12]` | unchanged, `[0 8 16]` |

So one Insert Silence puts every later fade at the wrong place. On origin/master a recorded fader curve was an item on a leaf track, which these commands split and shifted, so this is a regression.
Fix: apply the same point functions to each Master slot. No test covers it: add one for each of the four ops.

## Should-fix

### 2. A fader-only pass no longer extends the show. Ran
`src/laser_show/timeline/recording_takes.clj:300-301` `write-pass`: `lay-takes` extends `:timeline/length`, but `laid` is `show'` only when `took?`, and a fader-only pass now lays no take. `model/content-end` doesn't count Master points either.
- `:timeline/length 8`, pass `[0 32)` of Intensity: length stays 8, so 24 beats of the recording never play.
- A show with no items and no length, pass `[16 32)`: points are written, `effective-length` is 0.0.

Before, the take's span or the item's end counted. Fix: extend the length when Master points were written, count Master points in `content-end` if the owner wants that, and update C-2's **Length** rule.

### 3. A second pass over the same span leaves the first pass's last value holding for the rest of the show. Ran
Pass 1 `[16 32)` fades 1 -> 0. Pass 2 over the same span ends at 1.0. Result: `[[16 1.0] [16 0.0] [24 1.0] [32 1.0] [32 0.0]]`, and Intensity at beat 40 is 0.0: the show is dark after 32 although the last pass ended at full. This is the normal loop or punch retake.
Cause: `automation/replaced` (`timeline/automation.clj:403`) keeps the old point at `hi`, and curves now hold for ever, where a recorded curve used to hand back to the live fader at its end.
Fix: when no old point lies after `e`, drop the old point at `e`, so the new end value holds. Also say in C-2 that Master holds before its first and after its last point; it doesn't today.

### 4. A still fader over existing points is heard but not recorded. Ran
Existing Morph or Intensity points over `[16 32)`, a pass with the fader resting at 0.3: `automation-items` drops it (`moved?`), so nothing is written. During the pass the slot is quiet and the live 0.3 plays; afterwards the old fade plays again. A fader-only pass did the same before, but a Replace pass whose track also got other items cleared the old curve.
Fix: when the slot already has points in the span, write the held value; keep `moved?` for an empty slot.

### 5. Curved segments on the Master lane draw bent and play straight. Ran
`replay/automation-index` (`timeline/replay.clj:121`) keeps only beat and value, and `curve-at` (`:301`) is linear. The lane's Option-drag writes a tension through `:set-master-envelope :edit :curve`, and drawing applies it. `[[0 1.0 0.9] [8 0.0] ...]` at beat 4: drawn 0.108, played 0.5. The linear reader is older than this branch, but the Master lane now offers the edit.
Fix: read Master with `param-curves/value-at`, as track envelopes are, and drop the arrays and `curve-at`. Quote the scorecard for it.

### 6. `replay-show.edn` was converted wrongly, and a golden and a test were changed to fit. Ran
Old `a2`: start 4, offset 2, points `[[0 0] [4 1]]`, so Morph 0.5 at beat 4 and 1.0 at beat 6. The new curve (`replay-show.edn:22`) `:slider-2 [[6.0 0.5] [8.0 1.0]]` is two beats late. It should be `[[4.0 0.5] [6.0 1.0]]`.
- `replay-golden.edn`: `:slider-2` changed on 15 rows (4.25 to 7.75) where nothing should have changed. The added values before 4 and after 12 are the new hold rule and are right. No non-fader value changed in any of the 65 rows.
- `show_clock_replay_test.clj:568,571` `morph-automation-reaches-the-look-test` was loosened from 2.5x to 1.5x wider, and its expected Morph from 1.0 to 0.633333. `replay_test.clj`'s expected values at 5.0 and 6.5 moved too.

Fix the fixture, re-record the golden, and put 2.5x and 1.0 back.

### 7. `:replace` silently refuses points that carry a shape. Ran
`automation/replaced` (`timeline/automation.clj:407`) needs every point to be exactly `[beat v]`. Simplify Automation passes thinned points through with their shapes, so a lane with one curved segment isn't simplified at all, and nothing says so. Also, when the first beat has a jump (two points, as a recorded touch writes), Simplify adds points: `[[4 0] [4 .5] [5 .5] [6 .5]]` becomes `[[4 0] [4 .5] [4 0] [4 .5] [6 .5]]`.
Fix: accept shapes in `:replace`, and don't re-add points already at `lo`.

### 8. "Recorded nothing for Fader 1: its track is gone" when it was recorded. Ran
`master-curve-ops` (`recording_takes.clj:268`) checks only that the session's routes name the fader; `dropped` still reports a role whose track was deleted. Delete the armed track mid-session: the notice shows and the Master points are written.
Fix: leave the fader roles out of `dropped`, or don't write them; pick one.

### 9. `docs/RECORDED_SHOWS.md` still specifies the removed format. Read
C-4.2, C-4.3, C-4.4, C-4.5 and C-4.6 describe `:param` curves, `:curve-of` tracks, the "latest start wins" rule, a muted curve track, and a write that adds or stretches a curve. C-4.2 even calls a track effect's envelope inert, the opposite of what now plays. C-2 still lists `:automation` items, `:slot`, `:param` and `:points`; C-3 still has the curves of `:slots` in `:quiet`. C-4.2 also omits switches and choices.
Fix: rewrite those sections; delete C-4.4. `docs/VISUAL_EDITORS.md:133,137` mentions curve tracks too.

### 10. Code and tests for the old format are left. Read
- `:automation` items: `takes.clj` `quiet?` (`:slots`) and the offset rule in `normalize-take-keys`; `model.clj` `trim-start` and `quantize-item`; tests in `model_test.clj` (768-1072), `take_edits_test.clj`, `takes_walk_test.clj`, `inspector_test.clj`. The recording overlay still uses the type for its spans, so keep only what that needs.
- `inspector_test/param-curve-keeps-its-owners-card-test` tests `:param` items.
- `replay/param-index` (`:332`) wraps each envelope in a one-item vector with a start of 0.0, and `param-values-at` picks from it with `automation/governing` every tick. One curve per key needs neither; delete `governing` and its test.
- `automation-index` builds a one-entry vector with constant `:start :end :offset :order`, and `automation-at` reduces over it.
- `replay/automation-items` builds a whole item (id, name, recorded, relative beats) only for `master-curve-ops` to read two keys and add the start back.
- Unused arguments: `_mint`, `_item-id`, `_k`. Stale docstrings: the `automation.clj` namespace, `envelope-lane`, `curve-name`; `model/curve-param-spec`; `pass-takes`, which omits `:master-curves`.

### 11. Region copy and delete don't carry track automation; move carries points, not values. Ran, older than this branch
`region.clj` is unchanged here, but P4 says moving, copying or deleting time takes its points.
- `:clear-region` over `[8 16)` leaves the Hue points there. `region/copy` has no automation, so paste and duplicate lose it.
- `shift-track-pts` (`region.clj:350`) adds no point at the moved range's start. Hue `[[0 0] [10 1] [16 1]]`, move `[8 16)` by 16: the value at the clip's start was 0.8 and is 1.0 at 24.

Fix here, or track it in a plan: the finished plan is deleted by this branch.

## Nits

12. `show_time.clj:430-437` `:quiet-slots` repeats what `:playing` already compares: `model/playing-key` holds the whole `:pass`, `:slots` included. Drop the field and the extra `=`. Ran
13. `open_sweep_test.clj` dropped its `:automation` item kinds without naming `:master :automation` in their place. The sweep does reach Master and track points today; the assertion no longer proves it. Ran

## Checked, no finding

- **Bad saved values:** Master as text, NaN, a vector, or with text, NaN or nil points, and an effect's `:automation` as text, a number, a vector or bad points, all normalize away and index to nil. `param-index` does throw on an unnormalized text `:automation`; I found no path that skips normal form. Ran
- **`index-replays`:** rebuilds when the cue, the playing key or the pass's quiet changes, and otherwise keeps the entry. Read
- **Muted tracks and folders:** `param-index` skips them and everything under a muted folder. Read
- **Pass edges:** punch in and out replace only their span; a pass under 1/16 beat still writes its moves. Undo restores Master with the show, since both are one document. Ran / Read
- **`automated-frames-golden.edn`:** beats 8 and 10 changed only because the fixture's Intensity moved from an unplayed take lane to Master. Without `:master` the branch gives the old hashes at all four beats. Ran
- **Deleted tests:** the curve-track and curve-item tests cover behaviour that is gone.

## Verdict

LAND AFTER FIXES: 1 before landing; 2 to 9 should go in with it.
