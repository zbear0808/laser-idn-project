# Review: lane desc-tier (test pyramid follow-ups, item 3)

Range: `git diff 0e81b1ab...test-pyramid-followups/desc-tier` (9 test commits + as-built), read on `test-pyramid-followups/integration` @ `a3ce4cbc`. The lane's files are the same on the integration tree as on the lane tip (`git diff test-pyramid-followups/desc-tier HEAD` touches none of them).
Severity: blocker / should-fix / nit.

## Ran

- `clj -M:mac-arm:test` with `-n` for show-table-test, timeline.recording-test, zones-desc-test, vibes-desc-test, step-grid-desc-test, cue-load-desc-test, grid-handlers-test: 31 tests, 196 assertions, 0 failures (log `test-results/logs/20261208-182434-428.log`).
- kondo on the 16 changed files: 0 errors, 0 warnings. Every private helper the deleted UI tests used is still used by a remaining test (grep).
- A scratch probe (`/tmp/desc-probe/probe.clj`, outside the repo) of `vibes-desc-test`'s helpers on the starter state: every named cell has a context menu (6, 6, 6, 4 items; the effects cell 6), the labels are found (`[circle]`, `[beam fan]`, `[spiral]`, `[]` for the empty A2, `[scale]`), and the Grid window has 243 classes. The negative checks look at real nodes, not at nothing.

## Per moved test: is the fact still held?

| Removed UI test | Holder | Same fact? | The src change that fails the holder |
|---|---|---|---|
| `shows-cdj-views/sync-column-shows-each-source` | `show-table-test/sync-column-shows-each-source-test` | Yes. The selected segment is read as `applied-control`'s `:value`, not the ToggleButton's `selected?`, and applied-value's own tests cover that mapping. `driven-by` writes the same `[:backend :djlink]` shape as the UI's `drive!`. | `show_sync.clj` segments' `:value`; `show_table.clj` status cell's text or class; dropping the `shows-cdj-problem-` label |
| `timeline-record/disabled-record-and-capture-say-why-test` | `timeline.recording-test/` same | Yes. `stopping` is the UI's `tr-session!` map with `:stop`. Arming goes through the view's own Add performance tracks `:on-action`. | `recording.clj` `record-tooltip` or `capture-tooltip` cond order; the buttons' `:disable` |
| `zones/chip-says-where-an-inherited-target-comes-from-test` | `zones-desc-test/` same | Yes. The menu item's `:on-action` runs through `handle-event-pipeline`. | `target_control.clj` from-text or the inherit label |
| `zones/footer-says-target-test` | `zones-desc-test/` same | Yes, undo label included (wrap-history is in the pipeline) | the cue-target handler's undo label; the footer chip's tooltip |
| `zones/past-lanes-chip-sends-the-rest-test` | `zones-desc-test/` same | Yes | `zone_maps_panel.clj` Past the lanes `:on-set`; the map-warnings text |
| `vibes/grid-and-effects-tabs-show-no-vibe-marks-test` | `vibes-desc-test/` same | Yes for classes in descriptions. A class added by a node hook at runtime would not be seen (none exists today). | a `vibe-*` style class or a vibe word in `grid_cell.clj`'s cell or menu |
| `step-grid/rows-say-where-they-go-test` | `step-grid-desc-test/` same | Yes. The hints check is stricter: exactly `[words words]` across both windows. | `step_grid_editor.clj` the body's `:disable`; the fold asked with `(:params grid)` |
| `cue-load/warning-goes-when-the-cue-stops-test` | `cue-load-desc-test/` + `show-clock-test/cue-warnings-reach-app-state-test` ("gone once the cue stops") | Yes, split between the clock (drops the warning) and the view (no ⚠ without one) | grid-cell's ⚠ ignoring the warning; show_clock keeping a stopped cue's warning |
| `cue-load/cue-editor-names-the-laser-and-the-heaviest-item-test` | `cue-load-desc-test/` + `show-clock-test/edited-cue-names-its-heaviest-item-test` | Yes, but see N1 | `cue_chain_editor.clj` cue-load-warning key or text |
| `cue-load/timeline-editor-shows-the-same-line-test` | `cue-load-desc-test/` + the same show-clock test (play key) | Yes, see N1 | `timeline_cue_editor.clj` keyed by the wrong key |

F10:
- **grid trigger-cell:** the new `grid-handlers-test/trigger-cell-plays-the-cue-there-now-test` holds the playback shape, the selection, the pulse, no undo step and the dirty flag, for cases 1 and 2, through `handle-event-pipeline` (the same wrap-history and wrap-dirty the app's `ordered-pipeline` wraps). Case 1 starts from an empty `[2 1]` rather than "shown, then cleared". The handler sees an empty cell either way, so it is the same fact. The UI test keeps the click → event and the classes. `through-pipeline` is the same one-liner as `registries_handlers_test.clj:25` and others. It is not a new copy pattern, so not a finding.
- **The learn badges:** `grid-tab-test/cell-wrappers-rerun-only-for-changed-indicators-test` holds `:learning?`, `:has-trigger?` and the trigger items for both C and E, and the cue and effects wrappers feed the same badge code (`grid_cell.clj:175-180`). The UI test still checks one full LEARN triple and one ⚡ triple. Nothing is lost.
- **vibes / zone-patterns:** the expected values go through `library/checklist`, `library/lint`, `reactions/templates`, `reactions/zone-hint`, `reaction-cell`, `chip-text`, `chip-tooltip`, `style-lanes`, `pattern-pads/tooltip`, `cycle-tooltip` and `describe-cycle`. The view really calls each of these with the same arguments: I checked `vibes.clj:144-167` and `zone_map_pads.clj:187-243`. See N2 for the words this leaves pinned nowhere.

## Findings

No blocker, no should-fix.

### N1. nit: the clock's `:item` reaches the editor line end to end nowhere now
- **Where:** `test/laser_show/views/cue_load_desc_test.clj:22-23`, `:64`, `:78`.
- **What's wrong:** the desc tests write a hand-built warning, `{:projector :points :fps :min-fps :scan-rate :item}`. `show-clock-test:785` pins `:item` on the clock side. The only end-to-end editor check left, `decimate-that-keeps-the-count-is-named-test`, has no "Most points" part.
- **Why it matters:** renaming `:item` in `show_clock.clj` and its test leaves both editors dropping "Most points: Circle (3,000)" with every test green. `:fps`, `:min-fps` and `:projector` still go end to end through `heavy-cue-shows-a-warning-on-its-cell-test`'s tooltip.
- **Fix:** do one of these:
  - In `heavy-cue-shows-a-warning-on-its-cell-test`, open the editor once and check `str/includes? "Most points: Circle"`.
  - Build `heavy` from `#'show-clock/cue-warnings` with `compose/cue-warnings` redefined, as `cue-warnings-round-only-finite-numbers-test` does.
- *Read.*

### N2. nit: some user-facing words are now pinned by no test
- **Where:** `test/laser_show/ui_test/vibes_test.clj:381-396`, `:78-81`.
- **What's wrong:** these words are now pinned by no test:
  - the tap menus' `:menu` texts (`reactions.clj` templates: "Punch: size" and the rest);
  - the role headers (`vibes.clj:144` `role-names`, "HIT, ACCENT or FLASH"; the UI test reads the private var with `@#'`);
  - three of the checklist's four texts (`library.clj:636-640`; `subs_test:657` pins only "Learn the five controls").
- **Why it matters:** F10 (01-ui-tests.md:161) asks that "a copy change edits one test". Here it edits none. The as-built calls this "the point". `tap-menu-texts` and zone-patterns' `style-item` also repeat the view's arrangement: the as-built names this.
- **Fix:** add one table test of `(map (juxt :kind :menu) reactions/templates)` to `reactions_test`, and one of the checklist texts to `library_test`. Or accept it and say so in the plan.
- *Read; grep for each string under `test/` outside `ui_test`.*

### N3. nit: two `testing` strings carry a cross-reference, not a case
- **Where:**
  - `test/laser_show/ui_test/grid_test.clj:176-177`: a two-line string with a newline and 14 spaces inside it;
  - `:485-486`: the whole deftest wrapped in a `testing` that only names grid-tab-test.
- **What's wrong:** every failure message in the learn test starts with that pointer. The ns docstrings already carry the same pointer, which is the repo's usual place for it.
- **Fix:** drop the wrapper `testing` in the learn test, and put the case 2 string back on one line. The pointer can go in the ns docstring.
- *Read.*

### N4. nit: a copied session builder
- **Where:** `test/laser_show/views/components/visual_editors/timeline/recording_test.clj:16-22`.
- **What's wrong:** `stopping` is `timeline_record_test.clj:209-220` `tr-session!`'s map. Likewise `show_table_test`'s `sync-show` and `driven-by` copy `shows_cdj_views_test`'s library and `drive!`.
- **Why it matters:** when the session shape changes, both copies must change. A missed copy fails loudly, so the risk is low.
- **Fix:** none required. If the session shape gains a required key, lift a `recording-session` builder into test-support.
- *Read.*

## AGENTS.md checks
- No `;` comments, no private docstrings, no `or` defaults in the diff. No src or safety-stage files touched. No `^:os-specific` test was moved.
- The UI changes that remain wait with `ui/wait-for!` (it throws on timeout, `testfx.clj:216-233`). The bare `(is (chip-says? nil))` at `zone_patterns_test.clj:90` runs after the chip's node is waited for, on first mount, where the old `assert-text!` was the only wait. That is fine.
- The as-built's commit table matches `git log`, and its F9 table's red runs match the assertions above.

Verdict: ship
