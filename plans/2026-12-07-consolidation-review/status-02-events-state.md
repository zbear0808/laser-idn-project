# Status at HEAD: 02 events/state and 09 common/util

**Status:** Review (2026-12-11)   **Read at:** `60f1626e` (origin/master), worktree `consolidation-status`, branch `consolidation-status/review`
**Reviewer:** read-only. *Read* each site at HEAD; *Ran* `rg`, `git log -S`, and the 09 § 6 fn-body script (`/tmp/dupfns09/dupfns.clj exact 15`, output in `/tmp/status02-exact.txt`). No tests, no kondo: no claim here hangs on a test result.
**Sources:** `02-events-state.md`, `09-common-util.md`, `verify-b.md` (02 part), `00-overview.md` § 3, and the shrink review's prior-findings tables (`git show cd9ee11f:plans/2026-12-09-shrink-review/0{1,2,3,5}-*.md`).

## 1. Summary

Most of 02's big deletions have landed. That covers the `Parameters:` blocks (F1), the strict zip reader (F3), the 14 dead subs (F6), `list.clj`'s fallbacks (F9) and the dead `defstate` keys (F10). Zone maps removal deleted the zone-map half of F7, and part of F5 and F14 went with other work. What's left is mostly 02 F2 (`effect_params.clj` under `chain/params`, about 80 lines, now the biggest single item), the leftover F5 extractors (about 40, 13 of them now fully dead), and a batch of small parallel copies in handlers (F8, F12–F15, about 70). On the 09 side, every finding but F2's two moved copies is still open, and all of them are small. **Open saving at HEAD: ~220 src (02) + ~45 src / ~10 test (09) ≈ 265 src / 10 test**, down from ~610 src / ~50 test. The only owner question still standing in this area is Q10 (F11). 02 F2 has to be sequenced with `param-automation/p2` (its P2.5 edits `chain/core.clj`'s `:chain/update-param` arms).

## 2. Table

Line counts are source lines that would go, counted by reading the site: body plus docstring plus blank, minus what replaces it.

| Finding | Status | Evidence at HEAD | Open saving | Waits on |
|---|---|---|---|---|
| 02 F1 `Parameters:`/`Returns:` blocks | **done** | `9bc4f96d` (events), `5e223431` (elsewhere). `rg "Parameters:\|Returns:"` over events/state/common gives 0; only `subs.clj:136` (`global-trigger-mode`, which lists the three modes, so it's informative) is left. The `Example:` blocks left in `state/core.clj`, `events/helpers.clj` and `chain/helpers.clj` show behaviour (clamping, a path), so they stay | 0 | — |
| 02 F2 `effect_params.clj` under `chain/params` | **still open** | `events/handlers/effect_params.clj` 113 lines (was 152; the trims took its docstrings), one requirer `chain/params.clj:17`; seven wrappers `chain/params.clj:23-69`; `chain/core.clj:16-71` is now a **15**-arm `case` (+`:chain/set-clamp-after`, `:chain/edit-ref-table`); `color_picker_test.clj:131` `with-redefs [params/handle-update-color-param …]` still there | ~80 (≈ 113 + 47 wrappers − ~85 moved bodies + ~12 case→map + ~5 the `items-vec` let ×4) | `param-automation/p2` P2.5 (edits `chain/core.clj:52`, `:59`) |
| 02 F3 non-strict zip reader, `deserialize` options | **done** | `fc2396ba`; `clipboard.clj:128-130` catches `Exception` as verify-b asked | 0 | — |
| 02 F4 four keyframe setters | **still open (smaller)** | `keyframe.clj:131-136` `handle-update-setting`, `:289-302` set-driver/edge/normalize (docstrings gone in `9bc4f96d`, made private in `5efaf050`); arms `:321-324`, `:365-372` | ~12 | — |
| 02 F5 + 08 F2 one-line extractors | **partly done** | `3c52f52c` took `preview-config`, `link-connected?`, `link-bpm`, `project-file`; `7b6a5927` took `chain-items`/`chain-ordered-ids`/`resolve-items-path` (F9); `3d3554b7` took `beat-index`. Left at `state/extractors.clj`: **dead (0 callers):** `projectors :71`, `projectors-items :77`, `streaming-data :83`; **subs-only pass-throughs:** `window-config :22`, `playing? :39` (×3), `grid-size :56`, `active-tab :62`, `clipboard :65`, `dialogs :68` (×2), `project :96` (×2), `project-dirty? :99`; private helpers `config`, `grid`, `ui`; ns docstring `:1-16` ("single source of truth") | ~40 (13 of it dead) | — |
| 02 F6 dead subs | **done** | `3c52f52c` (all 14, with their `subs_test` cases and the manual-checks line) | 0 | — |
| 02 F7 pad handler families, binding subs | **mostly gone** | the zone-map half went in `96f35a83` (zone maps removal: `handlers/zone_maps.clj`, `map-pad-bindings` deleted). Left: `zone_patterns.clj:124-128` `pad-binding?` = body at `subs.clj:1310-1312`; the "keys whose action matches, by `pr-str`" shape ×3 (`subs.clj:1306`, `:1759`, `:2134`). Step 3 (handler table) is moot | ~8 | — |
| 02 F8 who-uses-this-ref, laser-remove confirm | **still open** | triple at `zone_groups.clj:175-177`, `:213-215`, `projector.clj:412-414`, `:446-448`, `rig.clj:242-244`; confirms `projector.clj:407-427` and `rig.clj:237-257`, the same but for title verb, message, label, event | ~15–20 | — |
| 02 F9 `list.clj` item resolution | **done** | `7b6a5927` (`list.clj:20-22`: `resolve-ordered-ids` reads `:items-path` only) | 0 | — |
| 02 F10 dead `defstate` keys | **done** | `38318c48` | 0 | — |
| 02 F11 atomic EDN writes ×3 | **still open** | `persistent.clj:484-486` `publish-project!` bare `ATOMIC_MOVE`; `rig_store.clj:132-137` `move-into-place!` with fallback; `recent_file.clj:85-86` reuses it; `binding [*print-length* …]` at `rig_store.clj:154`, `persistent.clj:523` | ~15 | **Q10** |
| 02 F12 chase stop/follow ×2 | **still open** | `grid.clj:38-50`, `shows.clj:45-57`; hand dissocs `shows.clj:381`, `timing.clj:182` | ~12 | — (home `timeline/playback.clj`, area 04) |
| 02 F13 `pop-undo`/`pop-redo` | **still open** | `state/history.clj:576-593`, `:595-614` | ~12 | — |
| 02 F14 small copies | **partly done** | `chosen-target` is one `h/chosen-target` (`events/helpers.clj:54`, `adda9f72`; the zone-maps copy went in `96f35a83`). Left: `event-show` `recording.clj:46-48` = `timeline.clj:71-73`; set-name ×3 (`cue_chain.clj:151`, `effects.clj:100`, `timeline.clj:400-404`); cell move/clear `grid.clj:83-132` vs `effects.clj:42-73` | ~15 | `param-automation/p2` touches `timeline.clj` (small overlap) |
| 02 F15 `app.clj` try blocks | **still open** | 5 copies now, as shrink 05 found: `app.clj:254-283` (`stop-streaming!`, `release-devices!` ×3, `stop-rig-file!`); `0de30139` changed the error logging, not this | ~10 | — (`protocols/plan`, Proposed, names `app.clj` 16×) |
| 09 F1 `differs?` is `not=` | **partly done** | `6bab27f2` merged the two private copies into one public `state/domains.clj:619-623` (`(and (not (identical? a b)) (not= a b))`), used at `history.clj:153`, `:180`, `:190`, `rig_file.clj:71`; the inline copy at `djlink.clj:76` and `model.clj:1463` `(or (identical? …) (= …))` remain | ~5 | — |
| 09 F2 private fns copied across nss | **partly done** | `state-text` → `views/components/switch_pad.clj:24` (`7546ce77`); `known?` gone with `96f35a83` (now `rig/known-ref?`). Left: `on-fx-event` `list.clj:56` = `list_dnd.clj:94`; `primary?`/`seek-release!` `now_playing.clj:59`, `:72` = `gesture.clj:106`, `:128`; `spatial-driver?` `keyframe_modulator_panel.clj:73` = `animation/keyframes.clj:75`; `lane-refs` `zone_pattern_editor.clj:42` = `routing/step_grid.clj:30` `rows` | ~19 | area 01 (views) |
| 09 F3 `cue-timing/tempo` = `positive` | **still open** | `animation/cue_timing.clj:71-76`; 23 calls in 15 files, `positive` 11 in 7; 04 #6 (`model/locked-tempo`) hasn't landed | ~6 | owner taste (no Q); after 04 #6 |
| 09 F4 tech-debt/13 P3 stale; `keepv-indexed`, `max-park-nanos` | **still open** | `common/util.clj:40` (one caller `show_table.clj:100`); `common/timing.clj:18-21` public `^:const` read only at `:34`; `plans/2026-12-04-tech-debt/13-lint-gates.md:180`, `:229` still list phase 3; `05-pure-dirs-runtime.md:76` still names `u/exception->map` | ~6 src + a plan edit | — |
| 09 F5 `walk/pick` for the seeded "nth at random index" | **still open** | 7 private copies as listed (`registry_property_test.clj:64`, `engine_fuzz_test.clj:154`, `transport_walk_test.clj:268`, `trigger_walk_test.clj:639`, `recording_spans_test.clj:155`, `compose_test.clj:361`, `scale_test.clj:65`), plus an 8th that 09 missed, `recording_property_test.clj:28`. The `p4-pick` copies in the encode/sample-format as-before pins went with `98348200` (Q1); `frame_rules_as_before_test.clj:53` and `safety_as_before_test.clj:46` remain (safety stage: leave) | ~10 test | — (area 07) |
| 09 F6 small swaps | **still open** | `rig_store.clj:61-63` (`reason`), `safety_editor.clj:169-171` (`parse-coord`), `modulator.clj:126` (`parse-number-list`) | ~2 | — |
| 09 F7 counted nouns, 4 more copies | **still open** | `subs.clj:699`, `status_bar.clj:199`, `djlink_settings.clj:20`, `tabs/zones.clj:276`; 08 F5 (`count-text` into `common/util`) not done: it's still `views/components/text.clj:19`, with a copy `zone_groups.clj:80` `plural` | 0 | 08 F5 |
| 09 F8 `h/current-time-ms` fallback | **still open** | `events/helpers.clj:14-21` `(or (:time event) (System/currentTimeMillis))`; 21 src calls now (was 40); `vibes/engine.clj:414` stacks `(or (:input-time event) …)` on it. This is the `or`-default shape AGENTS.md § Defaults bans, so it's a bit stronger than 09 rated it | ~8 | count the handler tests that call without `:time` first |

## 3. Still worth doing (ranked by saving / risk)

1. **02 F2: merge `effect_params.clj` into `chain/params.clj`, and turn `chain/core`'s `case` into a table** (~80, M, low).
   - Steps:
     1. Move the seven bodies into `chain/params.clj` with the `(state config event)` signature, and delete `effect_params.clj`.
     2. Make `chain/core`'s dispatch a map of `#'params/…` **vars**, so `color_picker_test.clj:131`'s `with-redefs` still works. Keep `:chain/set-items` and `:chain/set-clamp-after` (its `:history/description`) as arms.
     3. Give one private `edit-items` the `items-vec` let that is now written four times (`params.clj:97`, `:109`, `:123`, `:195`; the fourth, `:chain/edit-ref-table`, arrived with Reroute).
   - Tests: `cue-chain-handlers-test`, `chain-params-handlers-test`, `keyframe-handlers-test`, UI `color-picker-test`.
   - **Sequencing:** `param-automation/p2` step 2.5 adds `automation/override-on-edit` into `:chain/update-param` and `-from-text` (`chain/core.clj:52`, `:59`). Land this first, as one small commit that P2 then builds on, or hand it to the P2 lane. Don't run the two in parallel.
2. **02 F5: the extractor leftovers** (~40, S, nil).
   - Delete the dead `projectors`, `projectors-items` and `streaming-data`.
   - Inline `window-config`, `grid-size`, `active-tab`, `clipboard`, `dialogs`, `project-dirty?`, `project` and `playing?` as `(fx/sub-val context get-in […])`. Each site keeps its line count. `playing?`'s two plain-state uses become `get-in`.
   - Drop the private `config`, `grid` and `ui`, and the ns docstring's "single source of truth" claim. Keep `bpm`, `active-cues`, `resync-rate`, `link-data` and `link-sync-enabled?`.
   - Tests: `subs-test`, `state.extractors-test`.
3. **"Parallel copies in handlers" batch: 02 F8 + F12 + F13 + F14 + F15** (~65, S each, low).
   - F8: a private `users` in `zone_groups.clj` (projector and rig already require it) and one `laser-remove-confirm`.
   - F12: `stop-chase`, `chase-stopped?` and `follow-again` beside `playback/chases?`.
   - F13: one private `pop-onto`.
   - F14: `event-show` into `events/helpers.clj`, plus the set-name and cell move/clear copies.
   - F15: a `doseq` over `[f label]` pairs for the five `app.clj` try blocks, without dropping the throwable.
   - Tests: the `*-handlers-test` of each file, `history-test` and `history-walk-test` (default seed), `grid-handlers-test`, `shows-handlers-test`.
   - Overlaps: F14's `timeline.clj` edit overlaps `param-automation/p2`, so take `event-show` from `timeline.clj` only after P2 or with it. F15 overlaps `protocols/plan` if that starts.
4. **09 F2's four leftover view copies** (~19, S, low, area 01).
   - Make `list_dnd/on-fx-event` and `gesture/primary?` and `slider-release!` public. Call `keyframes/spatial-driver?` and `step-grid/rows`.
   - UI tests: `cue-chain-list-test`, `now-playing-test`, `modulator-editor-test`, `zone-patterns-test`.
5. **Small, any time** (~45 together, S, nil to low):
   - 02 F4, the keyframe setter table (~12);
   - 02 F7, `pad-binding?` into `routing/zone_patterns.clj` (subs may not require `events.handlers.*`), plus a `u/keys-where` for the three binding subs (~8);
   - 09 F1, delete `domains/differs?` and write `not=` at 4 sites (~5);
   - 09 F4, inline `keepv-indexed`, make `max-park-nanos` private, and mark tech-debt/13 phase 3 done (~6, plus the plan edit);
   - 09 F3 (~6, the owner's taste);
   - 09 F6 (~2): check that `parse-double`'s grammar matches `Double/parseDouble`'s for these inputs, since it rejects surrounding whitespace;
   - 09 F5, `walk/pick` for the 8 copies (~10 test).
6. **02 F11** (~15, S): one atomic EDN writer, once Q10 is answered.
7. **09 F8** (~8, M, medium): count the tests that rely on the fallback, then make `:time` required.

**New copies since `998732ea`** (from the lands, all small):
- the `items-vec` let in `chain/params.clj`, now ×4 (Reroute's `handle-edit-ref-table`);
- `chain/core`'s `case`, +2 arms;
- `events/handlers/step_grid.clj:116` `lasers` = `routing/zone_patterns.clj:231` `e-lasers` (`96f35a83`, 2 lines: make the routing one public);
- `domains/differs?` was made public, not deleted.

**Long-standing copies the fn-body scan shows** (area 01's port theme, not new):
- `events/handlers/input.clj:204` `port?` = `projector.clj:293` `valid-port?`;
- `input_mapper.clj:25` `set-dispatch-fn!` = `events/core.clj:1061`.

## 4. Owner questions

**Still matter (rule 13, today's terms):**
- **Q10. A show that can't be saved where the rig still writes.** On a disk or network share that can't swap a file in one step, Save fails, while the rig and the recent-files list fall back to a plain replace and still write. (a) ★ Save falls back the same way, through one shared writer (02 F11, −15). (b) Keep Save strict: it never half-writes, but it can't save on such a disk.

**This area's taste call (not a numbered Q):**
- 09 F3: is `cue-timing/tempo` worth keeping as a second name for `positive`? (a) ★ Keep it (it says "a BPM"); (b) rename its 23 calls to `positive`.

**Moot or not this area's:**
- Q1 (as-before pins) is partly done: the encode and sample-format pins went in `98348200`. That's area 07's.
- No other Q blocks 02 or 09. Q13 is 06's; Q5 is 04's; Q2/Q3 are 05's.
