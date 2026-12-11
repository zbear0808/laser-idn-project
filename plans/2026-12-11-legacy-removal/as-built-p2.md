# Legacy removal, lane B (P2): as built

**Branch:** `legacy-removal/p2` (worktree `../laser-idn-worktrees/legacy-removal-p2`), forked from `legacy-removal/plan` at `538588ca`. Not merged; the integrator merges it.

## Commits

| Commit | What | Items |
|---|---|---|
| `63f0b226` refactor(preview): a preview cell is {:target ref} only | `subs/preview-cell-config`, `preview/cell-points` and `:preview/set-cell-zone` read `:target` only; `domains.clj` `:preview` doc loses the old-cell and `retired-keys` sentence; `old-preview-cell-reads-as-a-target-test` becomes `preview-cell-config-reads-the-cells-target-test`; TestFX `old-cell-still-shows-its-group-test` deleted | 5 |
| `d399293f` refactor(targets): a track's folders are the ones it is nested in | `index-tracks` uses only the walk's parent; `:type :folder` no longer counts as a folder; the `:path`/`:parent-id` test rows replaced by one for a track with its folder's id (the `seen` guard stays for that) | 6 |
| `d2606c3a` refactor(timeline): delete migrate-track-enabled | the fn, its call and its docstring sentence; `model_test`'s migration test; `persistent_test`'s load test now saves a `:muted? true` track | 7 |
| `edcce263` refactor(history): restore-snapshot reads :rig-only-group-definitions | the fallback branch and its test case | 12 |
| `410f69d8` feat(persistent): a show has its own MIDI or OSC setup if it has the part at all | Q4 A: `with-setup-in-use` asks `(map? saved)`; `setup-markers` becomes `setup-keys`; `default-show-files` drops them by name; docstrings in `persistent.clj` and `domains.clj` (`:osc`, `:midi`); `pre-f2-show.edn` and its two tests deleted; the window test is now based on a show of today's | 9 |
| `7103bd12` test(bindings): drop the pins of old binding behaviours and of projects without :macro-map | `learn_attempt/cell-behavior` docstring; `subs_test` binds `:follow`; `trigger_editor_test`'s old-behaviour block; `triggers_test` renames and `:follow`; `unknown-action-plays-nothing-test` reworded (a hand-edited type); `input_mapper_test`'s `::none` branch and `missing-macro-map-is-empty-test`; `persistent_test/old-project-without-macro-map-loads-test`; the `:input` doc's sentence | 13 |
| `f51e3127` docs(domains): the rig store has no :newer state | Lane C's relay: the `:status` and `:locked` docs | (P3) |
| `4d73f311` refactor(triggers): delete the binding types no build offered, and :active-triggers | Q5 A: `:blackout`, `:start-timeline`, `:stop-timeline` and `:apply-preset` go from `action-event`; `:active-triggers` from `update-runtime`, `forget-holds`, `domains.clj` and `persistent/clear-input-holds`; the `log` require and the unused `time` arguments go; `start-timeline-action-emits-play-test` deleted; the sweep now runs types without those four and behaviours `[nil :momentary :follow]`; `:preset/apply` leaves the performer list; `routing_contract_test` loses its now-empty `a-known-exceptions`; the recording tests' `{:type :blackout}` binding becomes `{:type :stop-all}` (it was a plain Stop; the walk step is now `:binding-stop`) | D1, D3 |

## The Q4 red run

`a-show-with-a-setup-part-at-all-has-its-own-test` was written first and ran red before the code changed: `test-results/logs/20261211-131348-697.log`. It had two failures. A show whose MIDI part was `{}`, and one whose OSC part had no mappings, both kept the setup in use. With the change it's green. It checks four things:
- an empty MIDI part replaces MIDI's setup;
- an OSC part without mappings replaces OSC's;
- a show with neither part keeps both, and nothing gets synced;
- File ▸ New keeps both.

## Tests (all on the final tree; mac-arm; one namespace at a time)

These all passed with 0 failures:
- **Unit tests:**
  - `subs-test`, `ui-handlers-test`, `targets-test`, `model-test`;
  - `controller-setup-test`, `persistent-test`, `history-test`, `history-handlers-test`;
  - `triggers-test`, `input-mapper-test`, `input.trigger-test`, `events.handlers.input-test`;
  - `trigger-walk-test` and `recording-walk-test` (default seeds);
  - `views.components.preview-test`, `routing-contract-test`, `recording-handlers-test`;
  - `zone-shows-test`, `open-sweep-test`, `docs-test`, `comments-test`.
- **Headless UI:** `laser-show.ui-test.preview-test` and `laser-show.ui-test.trigger-editor-test`.
- **Lint and reflection:** kondo as CI runs it (0 errors, 0 warnings), and `clj -M:mac-arm:reflection`, which passed at the baseline.

**One test is red, and that's expected:** `laser-show.routing.legacy-shows-test`, on `timeline [1 0]` "Old flat tracks" only (log `test-results/logs/20261211-132328-117.log`, sheet `test-results/legacy-shows/timeline-1-0.png`). That fixture stores tracks in the flat shape, and migration never converted it. Lane A was told through the coordinator while it was still on P0: when it re-saves `timeline.edn`, cue [1 0]'s tracks get nested (`pf` a `:group` holding `pt` and `pu`), with `golden.edn` unchanged. Once both branches are merged, the golden must be green.

## Contact sheets (`debug-output/`, not in git; script `debug-output/lane_b_sheet.clj`)

| Sheet | Before → after |
|---|---|
| `lane-b-timeline-00-{before,after}.png` (timeline [0 0], nested folders) | byte-identical |
| `lane-b-nested-10-{before,after}.png` ([1 0] with its tracks nested) | byte-identical, and the same picture as the flat cue before |
| `lane-b-flat-10-{before,after}.png` ([1 0] as stored, flat) | differs. Before, lasers 1 and 2 drew only the folder's `:auto/right` share. After, every laser draws all three shapes at the cue's `:all`, because the flat folder no longer reaches its tracks |

## Deviations

- **More files than the lane's list.** `recording_handlers_test`, `recording_walk_test` and `routing_contract_test` used `:blackout` or `:preset/apply`, and they had to change in the same commit as D1. `views/components/preview_test.clj` is `preview.clj`'s own test.
- **`persistent.clj` outside my hunks.** I also edited the `:active-triggers` in `clear-input-holds` (now at `:265`, next to my hunk). It's D3's.
- **`domains.clj`'s `:preview` doc.** I also dropped its "`:zone-group-filter` … `state.migration/retired-keys`" clause. It sat in the same sentence as the old cell, and it would point at lane A's deleted namespace.
- **Kept:** the `seen` guard in `track-target`. A track whose id is the same as its folder's would otherwise loop on the render path.

## What's left

- **The integrator:** check `legacy-shows-test` (or the renamed `rig-shows-test`) on the merged tree, and run the trigger and recording sweeps.
- **Lane A:** has `zone_shows_test.clj:222`'s message "a show saved before F-2 takes the one in use". It's still true for its re-saved `zones.edn`, which has no `:midi`/`:osc`.
