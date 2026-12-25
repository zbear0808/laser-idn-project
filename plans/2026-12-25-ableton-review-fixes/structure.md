# Structure review: `ableton-timeline/qa1-qa3` at `b6c6bcfcf`

Scope: `git diff origin/master...b6c6bcfcf`, plus a whole-tree grep of src, test, docs, test-resources, README and skills for the old format. "Ran" means a scratch probe outside the repo (`/tmp/qa-structure/p.clj`, `q.clj`), kondo with `:unused-binding`, or `clj -M:callgraph dead`. No suite was run.

## Bugs found while checking the copies

**S1. should-fix. Time commands leave the Master lane behind.** `src/laser_show/timeline/region.clj:529` (`insert-silence`), `:551` (`delete-time`), and `paste-time` / `duplicate-time` through them. They shift items, track envelopes, loop and length, but never `[:master :automation]`. Before this branch fader curves were items, so they moved. The plan's P6 says these commands act on all tracks.
- Input: length 16, `:slider-1 [[0.0 0.0] [8.0 1.0]]`, `{:op :delete-time :from 0.0 :to 4.0}`.
- Got: length 12, points unchanged. Intensity now runs 4 beats late against the clips. Insert Silence and Duplicate Time also leave the points unchanged.
- Fix: one helper in `region.clj` that applies the point fn to track envelopes and Master slots; use it in both commands. Add a test for each. *Ran.*

**S2. should-fix. Simplify Automation silently does nothing on an envelope with a curved or stepped point.** `src/laser_show/events/handlers/timeline/automation.clj:193-216`. `replay/thin` keeps the third element, but the `:replace` edit (`timeline/automation.clj:407`, `every? two-numbers?`) refuses any 3-element point and returns the points unchanged.
- Input: `[[0 0] [2 0.5] [4 1 0.5] [8 0]]` comes back unchanged (also with `:step`). Without the shape, the same points thin to 3.
- `thin` also measures against straight lines, so dropping the shape is not the fix.
- Fix: a pure `:simplify` edit in `automation/edit-points` that thins each run of straight segments and keeps shaped points; the handler only picks lanes and spans. *Ran.*

**S3. should-fix. The readout ignores track mute; playback does not.** `src/laser_show/timeline/automation.clj:575-581`. `param-value-at` walks from a synthetic root group with no id. The root is never muted, and `effects-in` flattens every track under it, so the mute check never applies. A muted folder or track is found through any unmuted ancestor too.
- Input: a muted track with `:hue [[0.0 0.5]]`: `param-value-at` gives 0.5, `replay/param-index` gives nil.
- This is a second reader of the data `param-index` reads (`timeline/replay.clj:332`).
- Fix: use `tracks/track-effect-owners` with `muted-track-ids` in both, through one helper. *Ran.*

**S4. should-fix. "−" on a Master lane that has points does nothing.** `src/laser_show/events/handlers/timeline/automation.clj:44` removes the slot from `:shown-lanes`, but `timeline/layout.clj:267-268` shows every slot with points anyway. After `:timeline/hide-master-lane` the row is still there. Track lanes already had this problem (`layout.clj:207-210`); the branch copies it to a new button.
- Fix: a hidden-lanes set in the view state, read by both, or no "−" on a lane with points. *Ran for Master, Read for tracks.*

## Left over from curve tracks, `:param` items and fader blocks

**S5. should-fix. The `:automation` item is no longer saved by anything, but the model still supports it.** `pass-takes` sends fader curves to `:master-curves`, and no op adds such an item. A loaded one is kept by normalization and plays nothing (Ran). Dead document rules:
- `timeline/takes.clj:107` (`quiet?`'s `:slots` test) and `:325` (offset rule)
- `timeline/model.clj:213-218` (`trim-start`) and `:700` (`quantize-item`)
- `inspector.clj:66-71` (`:param` owner), `:181-192` (`:automation` section), docstring `:54-56`
- `device_chain.clj:168-172` (`(or (:owner target) target)`; `:owner` has no other source)
- Keep the drawing path (`draw.clj:94-101`, `layout/automation-points`): the recording overlay's transient spans use it.
- Fix: drop the item type from the document rules, drop such items in normalization, and give the overlay span its own type. *Read; the kept item Ran.*

**S6. should-fix. Fader samples take a round trip through that dead item.** `timeline/replay.clj:416` (`automation-items`) builds an id, name, type, `:recorded` and span-relative points. `recording_takes.clj:268-279` (`master-curve-ops`) reads only `:slot` and `:points` and adds the start back.
- Fix: return `{slot points}` in show beats. *Read.*

**S7. should-fix. The one-curve-per-parameter model still runs the many-curves code.**
- `param-index` wraps each envelope in a one-element vector with `:timeline/start 0.0`; `param-values-at` (`replay.clj:354`) then calls `automation/governing` to choose among one. `governing` (`automation.clj:166`) has no other caller.
- `automation-index` (`replay.clj:121`) builds one entry with `:order`, `:offset`, `:start` and `:end` constants, and `automation-at` (`:315`) searches it.
- Fix: `{[e k] points}` and `{slot {:xs :vs}}`; delete `governing` and its test. This is per-tick code, so quote the scorecard. *Read.*

**S8. should-fix. Unused arguments and branches the removal left.**
- `automation/lane-target`'s `_item-id` (`automation.clj:254`): five `nil`s in the handlers, one each in `lane-targets` and `param_recording.clj:260`. `canvas_input.clj:177` and `gesture.clj:40` pass `(:item-id hit)`, which `layout/hit-test` no longer sets.
- `param_recording/pass-writes`' `_mint` (`:240`): `recording_takes.clj:304` passes `random-uuid`, and its tests pass a counter.
- `drop.clj:42` `_opts`; `header.clj:110` `_r`; `automation/driving`'s `_k` (`automation.clj:558`).
- The one-argument `automated-keys` and four-argument `param-value-at`: no src caller.
- `header.clj:437-438` and `draw.clj:97-99` test `:off?` on track rows; only envelope rows have it now. *Read.*

**S9. nit. Old words in docstrings and names.** `timeline/automation.clj:2-6, 20-27, 204, 290`; `timeline/model.clj:63, 68, 101`; `timeline/region.clj:18-19`; `param_recording.clj:5`; `recording_takes.clj:173-174, 559`; `drop.clj:65`; `header.clj:109` (`fader-curve-items` now makes Show Master Lane items) and `:622`; `device_chain.clj:168`; `param_curves.clj:18`. *Read.*

**S10. should-fix. Tests and fixtures of the old format.**
- `inspector_test.clj:113` (`param-curve-keeps-its-owners-card-test`) tests only `:param` items. Delete it with S5.
- `:automation` items as input: `inspector_test.clj:63`, `model_test.clj:768, 785, 846, 938, 987, 1072`, `take_edits_test.clj:67, 393, 471`, `takes_test.clj:57`, `takes_walk_test.clj:50`, `drop_test.clj:147`, `frame_service_test.clj:884`, `targets_test.clj:218`.
- `test-resources/recorded-shows/recorded-show.edn:5-9` still describes an automation item, a curve track and a `:param` curve. Its Faders track keeps a recorded Take 1 with no items, which a fader-only pass no longer makes.
- `timeline_automation_test.clj:2-3` says "a track effect's curve track". *Read.*

## Docs that no longer match

**S11. should-fix. `docs/RECORDED_SHOWS.md`, the contract, contradicts itself.** Only the intro and examples changed.
- `:72-73`: `:automation` items as a kind of item, and `:slot`, `:param`, `:points` as copied keys.
- `:90, :96`: "the curves of `:slots`" quieted in a take; the automation item's trim rule.
- `:118` (C-4.1): "every segment is read as linear". `param-curves/value-at` plays `:step` and tension.
- `:120` (C-4.2): says a track effect's envelope is inert, which is now the opposite of the truth. Also `:param` curves, curve tracks, and number parameters only (switches and choices are automatable).
- `:122, :127, :130` (C-4.3, C-4.5): `:param` and fader curve `:points`. The Master normal form is missing.
- `:124` (C-4.4): all of it is about choosing among `:param` curves.
- `:137` (C-4.6): writes into a `:param` curve, stretches it, makes a curve track.
- Missing: a pass quiets the Master slots it writes; what time commands do to Master (S1). *Read.*

**S12. should-fix. `docs/VISUAL_EDITORS.md:131-139`** still gives gestures for a curve track's row and its sole selected item. Neither exists. *Read.*

**S13. nit. `plans/2026-12-04-param-automation/@a59b609a`** is marked Landed but kept, and its status names the deleted plan by an unpinned path. Planning guide rule 11: delete it, or pin the link. *Read.*

## Copies and shape

**S14. should-fix. Lane show/hide is written five times.** `events/handlers/timeline/automation.clj`: "add if absent" at `:23`, `:32` and `:177`; "remove, drop the key when empty" at `:44` and `:52`. Master entries are bare slots under `:master`, track entries are `[effect key]` pairs, so each reader needs to know which.
- Fix: `show-lane` and `hide-lane` helpers taking an owner and an entry. S4's fix then lands in one place. *Read.*

**S15. should-fix. The envelope row map is built three times** in `timeline/layout.clj`: `:177` (clip), `:219` (track) and `:281` (Master, inline in a second loop inside `with-track-automation-rows`). The 18 keys must stay in step.
- Fix: one `envelope-row` constructor, and a `master-lane-rows` fn beside `track-automation-lane-rows`. *Read.*

**S16. should-fix. `or` defaults that `editor-defaults/default-view` already gives.** `tc/view-get` merges `default-view`, so these never apply:
- `(or (tc/view-get … :shown-lanes) {})`: `automation.clj:25, 36, 46, 54, 183`. Lines 36 and 46 are new.
- `:folded-lanes` (`automation.clj:63`), `:soloed` and `:track-heights` in `handlers/timeline.clj`, and `:cursor-beat 0.0` throughout the three files.
- `:audition` is not in `default-view`; add it there and drop its `or`. *Read.*

**S17. nit. The handler split itself is clean.** Comparing old and new by function: no function lost, none defined twice, three new; the four whose text changed are `handle-hide-lane`, `handle-toggle-fold-lanes`, `handle-automate-track-param` and `prune-selection`. What the split left:
- `shown-lane-tracks`, `keep-envelope-for`, `prune-time-selection` (`common.clj`) and `time-span-of` (`region.clj`) were private and are now public with no outside caller (Ran: callgraph).
- Continuation lines misaligned by the `tc/` prefix, and doubled blank lines.
- `timecode` is now `tc-mod` in `handlers/timeline.clj`, and `tc` in the inspector. *Ran, Read.*

**S18. plan item. `timeline/model.clj` re-implements `timeline/tracks.clj`:** `track-group?`, `leaf-track?`, `find-track`, `leaf-track-ids`, `muted-track-ids`; the rest are pass-throughs. This predates the branch, but `param-index` now reads `tracks/` while other callers read `model/`. *Read.*

**S19. nit.** `events/handlers/timeline/automation.clj:209`: the literal `0.02` needs a name beside `replay/thin-epsilon`. `scorecard_test.clj`'s `param-curves-show` ends with `(assoc-in [:tracks 2 :id] t2)`, which sets the id it already has. `recording_takes/pass-spans` is used only by tests; it predates the branch.

## File sizes

No src file crosses 1,000 lines.

| File | Before | After |
|---|---|---|
| `events/handlers/timeline.clj` | 1,484 | 836 (+ 229, 178, 337) |
| `timeline/model.clj` | 1,445 | 1,334 |
| `test/…/ui_test/timeline_editor_test.clj` | 1,385 | 1,442 |
| `test/…/services/frame_service_test.clj` | 1,301 | 1,303 |

`model.clj`'s next seam is the envelope ops (`update-fx-curve` to `edit-automation`), which need only `automation` and `tracks`.

## Checked and clean

- No `:curve-of`, `:add-param-curve`, `:add-fader-curve`, `:extend-curve` or `:set-automation-points` remains in src, test or test-resources.
- kondo with `:unused-binding` on the touched src: 0 warnings (it skips `_` names, listed in S8).
- No dependency-direction break.

LAND AFTER FIXES
