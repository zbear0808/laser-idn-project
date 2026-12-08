# Dead and test-only code: timeline and views (area 10, timeline/views)

**Scope:** the 17 rows of `dead-vars.tsv` under `src/laser_show/timeline/**` and `src/laser_show/views/**`, at `998732ea` (worktree `consolidation-review`). This builds on 04 #2, #16 and its "Rejected" list, 01, and 08 F10, and doesn't repeat them. Paths are under `src/laser_show/` unless they start with `test/` or `plans/`.

## 1. Summary

| Class | n | Vars |
|---|---|---|
| A incomplete feature | 0 | none. Folder nesting and Quantize are finished and wired, just through other functions (below). |
| B superseded | 6 | `model/parent-track`, `model/flatten-visible-tracks`, `drag-drop-cell/parse-payload`, `driver-fields/driver-fields`, `gesture/cancel`, `zone-pattern-editor/fold-text` |
| C test seam | 7 | `recording/pass-spans`, `shows/invariant-violations`, `takes/subtract`, `applied-value/attached-count`, `clock-view/running-timers`, `drag-drop-cell/encode-payload`, `list-dnd/drag-content` |
| D spec / public API | 0 | none |
| E false positive | 0 | none. *Ran* `rg` over `dev/`, `.agents/`, `docs/`, `.clj-kondo/` and `AGENTS.md`, and for `requiring-resolve`/`resolve` in timeline and views: no hits. |
| F dead leftover | 4 | `recording/recording?`, `replay/sources`, `model/quantize-items`, `zone-pattern-editor/cycle-rows` |

**Lines:** about **100 src / 65 test** delete. The test figure is net, after `subtract` moves into the takes walk test (+10). None of this is safety-stage or oracle code.

**Features worth finishing:** none. The two candidates the brief named are both done another way:
- **Track nesting:** `layout/rows` (`timeline/layout.clj:94-129`) draws folders, collapse and inherited targets. `routing/targets` explain's `:track-inherits` names the parent. The UI uses both.
- **Quantize:** the `:quantize` op runs `quantize-clips` and then the private `quantize-item` (`timeline/model.clj:814-857`). Record Quantization goes through the same op with `:pass`.
- **`cycle-rows`:** the only "finish" option. Wiring it into `map-cycle-visual` is S effort and saves nothing.

## 2. Table

| file:line | var(s) | class | evidence | recommendation | src / test |
|---|---|---|---|---|---|
| `timeline/model.clj:127` | `parent-track` | B | *Ran* `git log -G'model/parent-track'`. In `79f9509f` (2026-11-20, the Target chip), the inspector and header stopped calling it: the "Inherit from Folder (…)" text now comes from `targets` explain `:track-inherits` (`routing/targets.clj:256-293`, read at `inspector.clj:206`, `header.clj:48`, `:160`). | **Delete.** `parent-track-test` (`model_test.clj:372-376`) goes. `move-tracks-keeps-takes-test` (`:1450`) checks `:t` is in `(:items (model/find-track tracks :f))` instead. | −7 / −5 |
| `timeline/model.clj:152` | `flatten-visible-tracks` | B | *Ran* `git show ad190728` (2026-11-11, TL-15/16). It replaced the editor's `model/flatten-visible-tracks` with `layout/rows`. *Read* `layout_test.clj:22-35`, `:174-179`, which pin collapse, `:target` and `:target-inherited?`, and a collapsed folder's summary clips. | **Delete.** Keep the private `descendant-ids` (still used at `:1159`). `flatten-visible-tracks-test` and `-hidden-descendants-test` (`model_test.clj:16-50`) go; `layout-test` pins the same. | −25 / −35 |
| `timeline/model.clj:833` | `quantize-items` | F | *Read*. Plan 01-quantize §4 (`:84`) listed it as the op's engine, but Q1 (`0e7fea4a`) built `quantize-clips` on the private `quantize-item` (`:857`), so it never had a src caller. Its other planned use, quantizing a pass before `add-take`, was rejected (01 §`:321`, Q-1). | **Delete.** The `quantize-items` loop in `quantize-never-moves-automation-test` (`model_test.clj:845-847`) goes; the same test's `apply-op :quantize` loop (`:839-843`) pins the same thing. Fix the ns docstring of `timeline/quantize.clj:5`. | −6 / −3 |
| `timeline/recording.clj:105` | `recording?` | F | 04 #16, verify-d. *Ran* `git log -S`: added in `9ac8fb6f` (R1.2) and never called. The UI reads `subs/recording-status`. | **Delete.** | −6 / 0 |
| `timeline/replay.clj:38` | `sources` | F | 04 #16, verify-d. Added in `80e62a3c` (P1.2) with no caller. | **Delete.** | −4 / 0 |
| `timeline/recording.clj:1615` | `pass-spans` | C | *Read*. It is the whole-pass oracle behind `recording_spans_test.clj:140`, `:266-302` and `:330`: the overlay's span fold against `pass-takes` (02-record `7d5e1530`, `1c2edd1f`). It needs the private `sp-fold` and `carry-of`, so it can't move to test-support. | **Keep public** until 04 #2 builds `pass-takes` on `sp-fold`. Then it and the agreement tests go together (that is 04 #2's test −150). | 0 |
| `timeline/shows.clj:272` | `invariant-violations` | C | *Read*. Its docstring says "For tests". It is the whole-library TS-6 oracle for 4 test namespaces (18 uses). src checks only the shows an edit changed (`invalid-sync-ids`, `handlers/timeline.clj:581`). Opening a file keeps its shows as they were on purpose: `open-never-turns-timecode-off-test` (`shows_handlers_test.clj:770-777`) asserts violations *survive* open with no notice, and the next edit turns sync off. So running it on open goes against a tested decision. It uses private `by-id-str`, `problem-against` and `follows-*`. | **Keep public** (the deslop's "Left" call, `as-built-timeline.md:43`). | 0 |
| `timeline/takes.clj:100` | `subtract` | C | *Read*. PR-T §5 (`03-takes-and-comping.md:167`) specified it beside `merge-spans`/`intersect`, but `b8bfdac5` never gave it a src caller. Its one real use is the takes walk's oracle (`takes_walk_test.clj:292`). | **Move to test-support**: a private helper in `takes_walk_test`. Drop `takes_test.clj:19-21`. | −12 / +7 |
| `views/components/applied_value.clj:56` | `attached-count` | C | *Read*. It reads the private `!attached` counter that src increments; 4 UI namespaces check listeners go with their node. | **Keep public.** The counter has to live where src updates it. | 0 |
| `views/components/clock_view.clj:56` | `running-timers` | C | The same pattern over `!running` (`preview_test`, `rig_card_test`). | **Keep public.** | 0 |
| `views/components/drag_drop_cell.clj:67` | `parse-payload` | B | *Ran* `git log -G`. `4314dba0` (2026-11-16, generic drag payloads) replaced it with `parse-drag-payload` plus `cell-coords?` through `read-payload` (`:206-210`, `:265`). | **Delete.** `payload-round-trips` and the cell half of `payload-rejects-foreign-or-malformed-input` (`drag_drop_cell_test.clj:5-35`) go. The bank tests (`:46-70`) pin reader eval, tagged literals, size and untagged maps on the same parser. `grid_test.clj:677` pins bad coordinates on a real drop. | −8 / −28 |
| `views/components/drag_drop_cell.clj:62` | `encode-payload` | C | Used only by `grid_test.clj:653`, `:677` and the unit tests. src calls `start-drag!` with `{:col :row}` (`:224`). | **Delete with parse-payload.** `grid_test` writes `(dd/encode-drag-payload drag-type {:col col :row row})`. | −5 / 0 |
| `views/components/driver_fields.clj:113` | `driver-fields` | B | *Ran* `git log --all -S`. `74762255` and `a11dee34` (landed in `5a9a41c2`, 2026-11-20) moved Add Manual and the projector settings to `grid-cells` (`add_projector_manual.clj:120`, `tabs/projectors.clj:140`). | **Delete.** `grid-cells`' docstring, which says "driver-fields' grid" and "Props as driver-fields'", takes over the props list. | −12 / 0 |
| `views/components/list_dnd.clj:49` | `drag-content` | C | Built for the tests on purpose (lane-e-views `924cb31d`, `:84`): 6 test namespaces fake a list drag with the private drag type and payload shape. | **Keep public.** It keeps the payload shape next to its reader. | 0 |
| `views/…/timeline/gesture.clj:209` | `cancel` | B | *Read*. It is `(constantly nil)`. Escape during a drag goes `timeline_editor.clj:436-438` → `:cancel-drag?` → `canvas_interaction.clj:399-406` (clears the drag, aborts the transaction), and the UI test `timeline-escape-cancels-drag` (`timeline_editor_test.clj:241`) pins it. It has been there since `205c054f` (TL-14). | **Delete.** Its `testing` block in `gesture_test.clj:58-59` goes. | −5 / −2 |
| `views/components/zone_pattern_editor.clj:191` | `cycle-rows` | F | *Read*. `map-cycle-visual` lays out its rows by hand (`:463-482`), the same five. Since `77614846` the only reader is `zone_pattern_editor_test.clj:73-74`. | **Delete** ★, or have `map-cycle-visual` build from it (S; `:rate` has a special row, so it saves nothing). | −5 / −2 |
| `views/components/zone_pattern_editor.clj:196` | `fold-text` | B | An alias of `zone-patterns/fold-text` since `77614846`. Since `8315b073` (2026-11-24) the window reads `subs/pattern-fold`, which calls `zone-patterns/fold-text` (`subs.clj:1547`). | **Delete.** `fold-text-test` (`zone_pattern_editor_test.clj:80-94`, 8 assertions, more than `zone_patterns_test`'s 3) calls `zone-patterns/fold-text` instead. Fix the ns docstring at `:14`. | −6 / 0 |

## 3. Clusters to decide

- **Folder tree queries (`parent-track`, `flatten-visible-tracks`).** These were written for the first timeline editor's flat track list and zone menu. `layout/rows` (2026-11-11) replaced the flat list, and the Target chip's explain (2026-11-20) replaced the parent lookup. Nesting itself is complete. **Finish** isn't an option. **Delete:** −32 src and −40 test, with the behaviour pinned by `layout-test` and the header/inspector UI tests. ★ Delete.
- **Quantize's planned API (`quantize-items`).** The plan put a public batch fn at the op's centre. Q1 built the op around a private per-item fn instead, and the one other caller the plan had in mind (Record Quantization inside the pass) was rejected by Q-1. **Delete:** −6 src, −3 test. The proposed param-automation plan (`plans/2026-12-04-param-automation/00-overview.md:84`) still names `quantize-items (:946)`; its author should read that as `quantize-item`/`quantize-clips`. ★ Delete.
- **Cell drag payload (`parse-payload`, `encode-payload`).** These are the 2026-11-08 security fix's cell-only parser. `4314dba0` generalised it to `parse-drag-payload` with a validator, and the generic tests and the grid UI test already cover what the old unit tests pinned. **Delete:** −13 src, about −28 test. **Keep** costs nothing but duplicates the pins. ★ Delete.
- **Map cycle rows (`cycle-rows`).** This was meant as the Map cycle twin of `rows`, which drives which pattern rows are shown. The Map cycle's rows never vary, so nothing needs it. **Finish** (S) means the visual maps over it, with gain zero. **Delete:** −5 src, −2 test. ★ Delete.
- **`invariant-violations` on open.** The owner asked whether it should run in src. It would contradict `open-never-turns-timecode-off-test`: a file opens as saved, and only an edit enforces TS-6. A "this file's timecode shows overlap" notice on open would be a new UX decision, not dead-code cleanup. ★ Keep as the test oracle; ask only if that notice is wanted.

## 4. Order

1. **First, no dependencies:** `recording?`, `replay/sources` (04 #16), `gesture/cancel`, `driver-fields`, `cycle-rows`, the `fold-text` alias, and `parse-payload`/`encode-payload`. Each is one commit with its tests; the focused tests are `gesture-test`, `zone-pattern-editor-test`, `drag-drop-cell-test`, the UI `grid-test` hidden-drop test and the `projectors`/add-manual UI tests.
2. **Then `model.clj`:** `parent-track`, `flatten-visible-tracks`, `quantize-items`. Survey-followups item 1 (`plans/2026-12-07-survey-followups.md:14`) splits `model.clj`/`recording.clj`, so either delete these before the split (less to move) or let the split's lane do it. Tests: `model-test`, `layout-test`.
3. **`takes/subtract` to the walk test:** any time. Focused: `takes-test`, `takes-walk-test` default seeds.
4. **`pass-spans` waits for 04 #2** (one fold for `pass-takes` and the overlay), which is itself the first seam of the survey-followups split.
5. **Kept for good:** `invariant-violations`, `attached-count`, `running-timers`, `list-dnd/drag-content`. 08 F10's re-run will keep listing them; mark them as known seams so the next pass skips them.

VERDICT: A 0, B 6, C 7, D 0, E 0, F 4; ~100 src / ~65 test lines delete
