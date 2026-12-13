# 02 Views and CSS: halve review

**Status:** Review (2026-12-12)   **Last verified against:** 5ef3d8be (worktree head a46c50bd adds only the brief)
**Depends on:** none   **Supersedes:** none   **Related findings:** consolidation review 01 F1–F16 (`plans/2026-12-07-consolidation-review/01-views.md`), shrink review 06 (`git show cd9ee11f:plans/2026-12-09-shrink-review/06-cljfx.md`), slice 01 (domain lines of each K4 item), slice 03 (handlers a K2 here needs), slice 06 (`ui_test/` lines each K4 item takes)

Paths are under `src/laser_show/` unless they start with `test/`. *Ran* = a command or a probe outside the repo (`/tmp/hr02/`); the rest is *Read*.

## Start here

- **Slice today** (non-blank lines, `git ls-files … | xargs cat | grep -cv '^\s*$'`, *Ran*): `views/` **23,178**, `css/` **2,869**, `test/laser_show/views/` **5,629**, `test/laser_show/css/` **240**: **31,916**. Half is **15,958**.
- **Honest answer:** tidying (K1–K3) reaches about **5,300 (17 %)**. The ★ feature cuts add about **2,600 (→ 25 %)**. Every K4 option below but the whole timeline reaches about **15,000 (47 %, net of overlaps: docstrings and F3 items inside cut files)**, and the whole timeline (Q02-12) takes it past half (~60 %). Half of this slice is only reachable by cutting features the owner decides on.
- **Next is** the owner's answers in § 5. Then the Quick wins in § 3, which need none.

## 1. Summary

| Kind | src | test | Evidence |
|---|---|---|---|
| K1 dead | ~340 (CSS) | 0 | class probe (*Ran*), `clj -M:callgraph dead` (*Ran*: no dead view var) |
| K2 same behaviour, less code | ~4,400 | 0 | docstring probe (*Ran*), the open consolidation items, desc-map counts (*Ran*) |
| K3 fewer tests | 0 | ~550 | read; `test-pyramid tests` ranks no view test (they use no machinery) |
| K4 ★ set | ~2,250 | ~350 | per-file counts (*Ran*) |
| K4 every option but Q02-12 | ~9,250 | ~1,300 | per-file counts (*Ran*) |

The views are not padded. `callgraph dead` finds no dead view var: its 6 test-only vars are test diagnostics (`applied-value/attached-count` `views/components/applied_value.clj:56`, `clock-view/running-timers` `clock_view.clj:114`, the two `drag-content` and `running-pumps`) and its one internal var is `header/re-enable-button` (`visual_editors/timeline/header.clj:270`). A probe that puts every short map on one line at 100 columns saves only 282 view lines (*Ran*, `/tmp/hr02/pack.py`), so the bulk is not formatting. The view tests (5,629) are already table tests of pure fns (`canvas_input_test.clj:59` `on-key-table-test`, `applied_controls_test.clj:183` `check-view!` rows). The lines are in features (§ 2 K4), docstrings (3,091 lines in views, *Ran*) and repeated desc shapes.

## 2. Findings

### K1: delete what nothing needs

**F1. Dead CSS, ~340 lines. High · S · no risk.** A class probe (*Ran*: every `".class"` in `css/`, then `git grep -w` in `src test dev` outside `css/`, then a second exact-string pass) finds these named nowhere:
- `css/cue_chain_editor.clj:80-317`: `.cue-chain-hint`, the whole `.preset-*` and `.mini-effect-*` family, `.cue-chain-separator` (~225).
- `css/components.clj:33-59`: `.badge` and its 7 variants (~25).
- `css/visual_editors.clj:57-98`: the `-mode-btn`, `-section-label`, `-description`, `-selected-text` and `-info-*` rules (~35).
- `css/layout.clj:36` `.panel-surface`, `css/buttons.clj:156` `.button-primary-sm`, `:217` `.button-info` (~30).
- Not dead, though the probe lists them: `rk-chip-*` and `group-name-depth-*` are built with `str`.
- This is tech-debt/01 P2's item (consolidation 01 "Already planned"). **Still open at HEAD.** Pinned by `laser-show.css.colour-literals-test` (its counts only fall) and a generated-CSS diff probe.

### K2: same behaviour, less code

**F2. Docstrings, ~1,940 lines. High · S · no risk (owner: Q02-1).** *Ran* (`/tmp/hr02/ds3.clj`, reading every `ns`/`def`/`defn` docstring):
- `views/`: 112 namespace docstrings hold 1,123 lines, and 369 fn docstrings hold 1,857. 865 of those lines are `Props:`/`Usage:`/`Features:`/`Example` blocks that repeat the destructuring vector (e.g. `visual_editors/hue_canvas.clj:2-15` and `:89-95`, `effect_param_ui.clj:38-74`).
- A namespace docstring of at most 2 lines saves 905. A fn docstring of at most 3 lines saves 902. `css/` saves 136 more.
- AGENTS.md § Comments allows docstrings on public vars but doesn't require them. No lint asks for them: `laser-show.comments-test` (`test/laser_show/comments_test.clj:83`) only keeps a public one from being stripped. The rule "when behaviour changes, fix the docstring" also costs less with fewer of them.
- This overlaps shrink 01 F2 (`Parameters:`/`Returns:` blocks outside `events/`, ~80–120), which it would absorb.

**F3. Consolidation 01 items still open, ~850 (700 view, 150 CSS). High · S–M · low.** Checked at HEAD (*Read*/`grep`):

| Item | State at 5ef3d8be | Evidence |
|---|---|---|
| F1 list senders, toolbar buttons, `with-menu` | open | `views/components/list.clj:82-185`: ten `dispatch-*!` fns |
| F2 CSS variants | open | duplicate `.group-header.group-header-drop-*` at `css/list.clj:130-145`; hand-written depth rules at `:148-157` and `:268-277`; button and zones families |
| F3 learn menus | **landed** for pads and cells (`trigger_bank.clj:64` `learn-menu-items`, `grid_cell.clj:224`); rows still open | `vibe_controls.clj:21` `control-row` and `:98` `fader-row` |
| F4 `effect_param_ui` pass-throughs | open | aliases at `effect_param_ui.clj:24-32` |
| F5 settings card | open | inline card style, e.g. `osc_settings.clj:69-75` |
| F6 modulatable editor shell | open | `custom_param_renderers.clj:257`, `:467`, `:529` (moot under Q02-2 (a)) |
| F7 labelled rows | open | `#909090` label ×5 in `modulator_param_control.clj` |
| F8 `text-cells` | open | 27 `:button-cell` sites, no `text-cells` |
| F9 `unsaved_confirm` question | open | `unsaved_confirm.clj:28`, `:68` |
| F10 `icon-button` | open | two private `icon-button`s (`now_playing.clj:110`, `timeline/toolbar.clj:106`), 16 `tl-icon-button` sites |
| F11 MTC chip | open | `tabs/shows.clj:56`, `timeline/toolbar.clj:137` |
| F12 inspector `timing-grid` | open | `timeline/inspector.clj:110-150` copies `:178-199` |
| F13 effect placeholder | open | "Select an effect from the chain" ×3 (`effect_parameter_editor.clj:202`, `cue_chain_editor.clj:71`, `effect_chain_editor.clj:55`) |
| F14 `show_table` defs | open | `show_table.clj:385-392` |
| F15, F16 | open, small | — |

**F4. A small desc vocabulary, ~1,500 (*unverified*: measure on two files first). Med · M · low.** *Ran* (`/tmp/hr02`, desc-map spans in `views/`):

| Desc | Count | Lines | Average |
|---|---|---|---|
| `:label` | 423 | 1,900 | 4.5 |
| `:h-box` (up to `:children`) | 219 | 954 | 4.4 |
| `:v-box` (up to `:children`) | 186 | 867 | 4.7 |
| `:button` | 132 | 935 | 7.1 |
| `:menu-item` | 101 | 362 | 3.6 |
| `:tooltip` | 115 | 160 | — |

150 of the boxes are `:alignment :center-left`. These are plain data builders, not components, so cljfx sees the same descs, subs keep their granularity, and kondo lints them as fns with no hook. The NEW fns go in `views/components/text.clj` (it already holds shared text helpers):
- `(row spacing & children)` and `(column spacing & children)`, taking an optional leading props map;
- `(label text class)` and `(label props)`;
- `(button {:id :text :icon :tip :on-action :class})`, which absorbs F10;
- `(menu-items [[id text event] …])`;
- `(tip text)`.

Do it per file, after F3's items, and count net lines. **Example:** `osc_settings.clj` is 172 lines, about 100 with F5's card plus these.

**F5. Parameter rows written twice, ~150. Med · M · low (needs slice 03).**
- `modulator_param_control.clj:101-230` (slider, choice, number list, text, boolean) repeat `parameter_controls.clj:143-237` (`param-slider`, `param-choice`, `param-checkbox`). They differ by the event key (`:mod-param-key` + `:mod-param-min/max` vs `:param-key` + `:min/max`), the widths and the label style.
- If the modulator handlers read `:param-key`/`:min`/`:max` (the `:chain/…` modulator handlers, slice 03), `param-control` (`parameter_controls.clj:513`) serves both with a `:widths` prop.
- Consolidation 01 § 5 rejected merging only the sliders, at ~10 props. Merging the whole family by one event-key change is the larger, cheaper version.

**Rejected:**
- Inline `:style` strings to classes: 145 `(str …)` styles over 253 lines (*Ran*); net ~110 view lines, which CSS rules give back.
- CSS-in-Clojure to a `.css` resource: it only moves lines to the CSS row of `count-loc.sh`. JavaFX looked-up colours could replace `theme.clj`'s plumbing, but that is no saving on the measure.
- The 17 `css/core.clj` accessors (consolidation 01 § 5, still right).

### K3: fewer tests, same guarantees (~550 test)

- **T1. The cljfx reactivity guards share one harness, ~250.** They are `child_context_retention_test.clj` (371), `chain_editor_subscriptions_test.clj` (206), `whole_map_reads_test.clj` (68) and `chrome_reads_test.clj` (89), all over `views/harness.clj:42` `mount!`. One table of `{:view desc :state … :changes […] :expect …}` rows keeps each guarantee: a child gets no stale context, an unchanged prop doesn't re-run a body, no view reads a whole map. Keep every row; only the per-file scaffolding goes.
- **T2. Desc test helpers copied, ~60.** `hint`/`text-of`/`chip-item-*` in `zones_desc_test.clj:16-37`, `grid_desc_test.clj:9`, and `through-pipeline` ×3 in `test/` go into `test-support.desc`. Each guarantee stays.
- **T3. Test namespace docstrings over 2 lines, ~140.** *Ran*: 223 lines in `test/laser_show/views`, 17 in `test/css`.
- **T4. `sizing_test.clj` (164) and `drag_preview_test.clj` (105) as tables, ~100.** Both pin each editor's dims and its preview-equals-commit rule; mostly moot under Q02-2.
- Not cut: `test/laser_show/css/colour_literals_test.clj` (264) is the colour-system guard, and `canvas_input_test`/`gesture_test` (~840) are already tables of pure fns.

### K4: feature cuts (view side; the domain and `ui_test` lines are named for slices 01 and 06)

| Id | Feature | views + css | view tests | Takes with it elsewhere (*Ran* counts) |
|---|---|---|---|---|
| Q02-2 | Visual param editors: rotate dial, hue and hue-shift strips, scale, translate and corner-pin, RGB curves | (a) all: 2,045 + ~150 css; (b) ★ single-value ones: ~1,070 | 241 / ~120 | `ui_test` compact_editors 326, keys 150, color_picker 151, transform_clamp 45 (parts) |
| Q02-3 | Keyframe modulator panel and timeline | 678 | 13 | handlers + animation ~557 / ~900 test; modulator_editor_test (parts of 711) |
| Q02-4 | Takes (comping) and performance recording | (a) all ~750; (b) ★ takes only ~450 | ~150 | `timeline/recording.clj` + `takes.clj` 1,808 / 3,027; takes_test 212, timeline_record_test 544 |
| Q02-5 | Timeline automation lanes (envelopes, curve rows, breakpoints) | ~500 (gesture, canvas_input, draw) | ~300 | `timeline/automation.clj` 521 / 373; timeline_automation_test 283 |
| Q02-6 | Vibe mode | 1,223 | 130 | `vibes/` + handlers 2,087 / 3,347; vibes_test 478 |
| Q02-7 | rekordbox import | 375 | 0 | `rekordbox/` 1,501 / 1,189; rekordbox_import_test 140 |
| Q02-8 | Sync and input protocols' settings: OSC 172 (+ `identify_input` 73, shared with MIDI), gamepad 25, MIDI clock 114, timecode 172, Link 194, Pro DJ Link 145 (+ `now_playing`/`show_sync` ~290) | all ~1,100; ★ OSC + gamepad ~200 | ~130 | `input/` (slice 05); settings 305, djlink 80, midi_clock 46, timecode 79 |
| Q02-9 | Step grid; zone patterns | 563; 751 | 107; 182 | step grid 608 / 996; zone_patterns_test 577, step_grid_test 548 |
| Q02-10 | Groups inside effect and cue chains | ~350 (`list.clj` group code, 85 mentions; `css/list.clj` depth rules; group drops in `list_dnd.clj`) | ~40 | `animation/item_tree.clj`, group handlers in `events/handlers/list.clj` (slices 03, 04); cue_chain_list_test parts |
| Q02-11 | `tuck_bar` (overflow menu) → JavaFX `:tool-bar` | 187 | 60 | `test_support/desc.clj` use |
| Q02-12 | The whole timeline and Shows library | 5,406 (timeline views 3,768, shows table/tab/now playing/sync/clock 1,261, css 377) | 1,495 | `timeline/` 6,521 / 8,328; ~3,500 `ui_test` |
| Q02-13 | Rig report dialog; ILDA export dialog | 235; 99 | 0 | rig_report_test 229, ilda_export_test 77 |

## 3. Proposed work

**Quick wins (S, no owner input; one commit each; focused tests only):**
1. F1 dead CSS. Run a generated-CSS diff probe (`(slurp (::css/url m))` per module, before and after) and `colour-literals-test`.
2. F3 rows F12, F14, F9, F4 (aliases), and F2's list part. Run `-n laser-show.views.components.visual-editors.timeline.inspector-test`, `show-table-test`, and `child-context-retention-test`.
3. T2 and T3 (test docstrings and helpers).

**Medium (one views lane):**
4. F2 docstrings, after Q02-1. Per namespace; `comments-test` stays green.
5. F3's F8 → F7 → F5 → F10/F11 → F1, then F4's vocabulary on top, file by file (biggest first: `list.clj`, `projectors.clj`, the settings sections, `timeline/header.clj`). Each file's UI test namespace runs (`targeted-ui-testing`).
6. T1, the reactivity table.

**Larger (each after its Q):**
7. Each K4 cut as its own branch, the view side first (its `ui_test` namespaces are deleted with it, slice 06), then the domain (slices 03, 04, 05).
8. F5 parameter rows, with slice 03's handler change.

No item touches `animation/`, `routing/` or `services/` render paths, so no contact sheet is needed, except where a K4 cut removes a domain feature (slice 04 says). No item touches the safety stage. `safety_editor.clj` (320) is safety UI and is not listed as a cut.

## 4. Order and dependencies

- F1 is tech-debt/01 P2's item: do it there or here, once. F3's F2 buttons part goes after it.
- Q02-2 (a) makes F3's F6 and T4 moot. Q02-12 contains Q02-4 and Q02-5. Q02-10 removes F3's F1 group senders (`dispatch-create-empty-group!` etc.).
- F4's vocabulary goes after F3's F8/F10, so `text.clj` holds one set of helpers.
- Slice 03: F5 needs the modulator handlers to read `:param-key`. Slices 01, 04, 05, 06 own the non-view lines each K4 row names.

## 5. Questions for the owner

- **Q02-1. Docstring length.** Most view namespaces open with a 10-line description of features and props that the code already shows. (a) ★ Namespace docstrings at most 2 lines and fn docstrings at most 3, with no Props/Usage lists: −1,940 lines, nothing on stage changes; the one-line "what it is" stays, and a docstring that's long because the behaviour is subtle can keep 3 lines. (b) Drop only the Props/Usage blocks: ~−865. (c) Keep. Blocks F2.
- **Q02-2. The drawn parameter editors.** An effect's parameters show as sliders, and some effects also get a drawn editor (a dial for rotation, a colour strip for hue, a box to drag for scale, points to drag for position and corner pin, curves for RGB calibration). (a) Cut them all, sliders only: −2,200 src, −240 view tests, ~−600 UI tests; RGB curves would need a numeric points list. (b) ★ Cut the ones that edit one or two numbers a slider already shows (rotate, hue, hue shift, scale): ~−1,070 src, ~−120 tests; keep position, corner pin and curves, which a slider can't show. (c) Keep.
- **Q02-3. Keyframe modulators.** A cue's parameter can follow keyframes drawn in a small timeline inside the effect editor. (a) Cut: −678 view lines plus ~557 src / ~900 test elsewhere; a cue's parameters could still move by the other modulators (sine, etc.) and by show automation. (b) ★ Keep: it's the only way to draw a parameter's shape over a cue that isn't in a show.
- **Q02-4. Takes and performance recording.** Recording a live pass into a show keeps each pass as a take, and you comp ranges from them. (a) Cut both: ~−750 view lines, −1,808 src / −3,027 test in `timeline/`, ~−750 UI tests. (b) ★ Keep recording, which writes onto the track, but drop takes and comping: ~−450 view lines, and most of `takes.clj` (slice 04 sizes it); comping is the DAW-grade part. (c) Keep.
- **Q02-5. Automation lanes in a show.** A show can draw a parameter's value over time on its own lane. (a) Cut: ~−500 view lines, −521 / −373 in `timeline/`, −283 UI test. (b) ★ Keep: it's what makes a timed show more than a cue list.
- **Q02-6. Vibe mode** (the five-key live mode): (a) cut, ~−1,350 view and ~−5,400 domain lines; (b) ★ keep, it's a whole stage mode with recent work.
- **Q02-7. rekordbox import:** (a) cut, −375 view and ~−2,700 elsewhere; (b) ★ keep, the CDJ workflow depends on it.
- **Q02-8. Input and sync protocols.** (a) Cut OSC, gamepad, MIDI clock, timecode and Link: ~−900 view lines plus `input/` (slice 05). (b) ★ Cut OSC and gamepad only: ~−200 view lines plus their `input/` code; MIDI and the keyboard cover live control. (c) Keep all.
- **Q02-9. Step grid and zone patterns** (sequencing cues across zones): (a) cut the step grid, −670 view lines plus ~−1,600 elsewhere; (b) cut both; (c) ★ keep both, as slice 01 may show the pattern pads depend on them.
- **Q02-10. Groups inside a chain.** An effect or cue chain can fold its items into named, collapsible groups. (a) ★ Cut, and chains become flat lists: ~−350 view lines plus the group tree in `animation/` and `events/` (slices 03, 04); a long chain gets harder to tidy. (b) Keep.
- **Q02-11. The timeline toolbar's overflow.** When the window is narrow, the toolbar folds buttons into a menu of its own. (a) ★ Use JavaFX's own toolbar, which folds the buttons themselves: −187 src, −60 test; the menu shows buttons, not menu items. (b) Keep.
- **Q02-12. The whole timeline and Shows library:** (a) cut, ~−6,900 in this slice and ~−18,000 elsewhere; (b) ★ keep, it's the show workflow.
- **Q02-13. Rig report and ILDA export dialogs:** (a) cut, −334 src, −306 UI tests; (b) ★ keep, they're small and finished.

Reply all ★, or name the ids you'd change.

## Verification (2026-12-12)

- F1 dead CSS: **overstated**, ~270 not 340; `.visual-editor-reset-btn` is live (`custom_param_renderers.clj:226`); lower the colour baseline where a file reaches zero (`verify-b.md` 3).
- F2 docstrings: **confirmed** (1,966; `verify-a.md`).
