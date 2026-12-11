# Status check a: plans 01 and 12 (2026-12-09)

Reviewer a, read-only, at `e842569c` (worktree `tech-debt-status`, HEAD `d81142f0` = `e842569c` plus the brief). Done. Paths are under `src/laser_show/` unless they start with `test/`, `plans/` or `test-resources/`. *Ran* means a command ran here: the colour gate (`clj -M:mac-arm:test -n laser-show.css.colour-literals-test`, 5 tests, 58 assertions, green), and two scratch probes in `/tmp/status-a/` that load the gate's own reader: per-file literals, and controls without an `:id`. Everything else is *Read* (grep, `git log`).

Neither plan has been built as a plan: no `tech-debt/01-*` or `tech-debt/12-*` branch or commit exists, and neither file changed after `08114423`. Other work did parts of 01 without updating it: helper-reuse's review 04 B3 (`fbe17893`) and D (`7a2579a3`), the comment strip (`0df78176`), and the T2 and zone-parameter deletions (`54daa5d5`, `84e083f5`, `017e7384`, `b2fcfd82`, `4f228f76`).

---

## Plan 01: Colours through the theme, token by token

**Verdict:** partly done. 90 of the 298 literals are gone, all from views: the visual-editor and safety canvases were tokenised (B3) and the status dots were merged (D). The plan's own phases (tour, gate gaps, reload order, dead classes, CSS modules, most views, fallbacks) haven't started, and the 121 CSS literals haven't moved.

Counts (*Ran*, the gate's reader): **208 literals in 34 files**: 121 in 11 css files (unchanged) and 87 in 23 view files (was 177 in 32). The gate is green at those counts.

### Phases
| Phase | Verdict | Evidence (at e842569c) | What's left |
|---|---|---|---|
| P1 tour, gate gaps, timeline tokens, reload order | **Open** (one sub-item moot) | No `theme_visual_test.clj` (`ls test/laser_show/ui_test/`). Gate gaps *Ran*: `(Color/rgb 255 255 255 a)` → [], `{:fill (if on? :green :red)}` → [], `(Color/web "WHITE")` → [], `-fx-border-color: white black;` → only `white`. That is still four gaps. `css/timeline.clj` 34 and `css/canvas.clj` 17 literals (`canvas.clj:45-73`). `css/reload.clj:19-36` still sorts alphabetically, so `buttons`, `canvas`, `components`, `cue-chain-editor`, `forms`, `grid-cells`, `layout`, `list`, `rekordbox-import` and `shows` load before `theme`. No `theme-test/every-token-is-a-colour-test` (theme_test has 1 deftest). | All of it. "Before PR-T2" is moot: T2 landed (`c9cd9233`, merged in `31ba1f0d`), and its `tl-take-lane` is made from a theme value (`canvas.clj:77`, `(web bg-base)`) |
| P2 unused-class test, dead classes, unread computed colours and constants | **Open** | No `unused_classes_test.clj`. Still defined and named nowhere: `.button-primary-sm` `css/buttons.clj:169`, `.button-info` `:230`, `.visual-editor-mode-btn*`, `-description`, `-selected-text`, `-info-title`, `-info-text` (`css/visual_editors.clj:62-103`), `.badge*` (`css/components.clj:33-54`). The consolidation review adds the `preset-*`/`mini-effect-*` block (`css/cue_chain_editor.clj:100-328`, ~230 lines) and `.panel-surface` (`css/layout.clj:36`). Unread computed colours are now **8**: the plan's 6 plus `:bg-interactive-hover` and `:selection-hover`. Of the 18 theme constants only `::bg-primary` is read (`tabbed_bank.clj:94`) | All of it; take the larger list |
| P3 CSS modules | **Open** | css counts unchanged since `70b87435` (buttons 14, components 6, forms 3, list 7, rekordbox_import 5, shows 13, typography 2, visual_editors 17, zones 3) | All of it. The what-comments it was to delete are gone already (`0df78176`) |
| P4 views' styles, #808080 fallbacks | **Open** | modulator_param_control 14, preview 21, projectors 12, tabs/zones 4, zone_group_editor 4, rig_strip 3, one each in grid_cell, grid_tab, group_matrix, rig_file_status, target_control, rig_report, toolbar; `preview.clj:372` `(str zone-color "40")` (was `:433`) | All of it. `target_control.clj:274` now reads `(:blue theme/base-colors)` directly, not through `css/blue`: fold it in here |
| P5 safety editor, preview canvas, step grid | **Partly done** | Safety canvas: 9 colours are now `cc/safety-*` (`canvas.clj:116-124`; `safety_editor.clj:138-167`), checked by `fbe17893`'s one-off `Color` equality probe, with no pixel pin. 2 literals left in its labels: `safety_editor.clj:261` #808080, `:265` #E57373. Preview untouched: `(Color/rgb 40/70/80 …)` and 21 literals. `step_grid.clj:213-214`: two hoisted `Color/web` literals | The preview and step-grid tokens; the two safety labels; the pin (`canvas-draws-the-limit-green-and-blocked-areas-red-test`), which now guards no change still to come and could follow the change |
| P6 visual editors' colours and fonts | **Changed, mostly done** | `fbe17893`: rotate, scale, spatial, curve, hue, hue_shift and keyframe canvases draw `cc/ve-*`/`kf-*` from `:canvas-*`/`:keyframe-*` keys in `theme/semantic-colors` (`theme.clj:66-94`). Their baseline entries are gone; `keyframe_timeline.clj` no longer requires `css.theme`. Left: `custom_param_renderers.clj` 8 (`:68`, `:137-145`, `:296-299`, two of them on `palettes`); `scale_canvas` `draw-handle` still on `palettes`; **11 `Font` constructions in draw fns** (`keyframe_timeline.clj:59,133`, `rotate_canvas.clj:87`, `curve_canvas.clj:69,113`, `hue_canvas.clj:70`, `hue_shift_canvas.clj:64,77`, `spatial_canvas.clj:65,102`) | Fonts into `cc/`; handle colours off `palettes`; custom_param_renderers' literals. The token names differ from § 7 (`ve-*` and `:canvas-*` roles, not `cc/ed-*` and `:grey-NN` bases), and 30 raw hex values now sit in `semantic-colors`, against the plan's rule that a raw value goes in `base-colors` (§ 3, § 4) |
| P7 one status accessor (D2) | **Mostly done** | `7a2579a3`: `views/components/status_dot.clj` has one `status-indicator` with a private `status-color` over the theme accents. Link, MIDI and OSC call it, and the three private copies are gone. A test exists: `test/laser_show/views/components/status_dot_test.clj` | `identify_input.clj:67` `#2196F3` dot; `osc_settings.clj:131` "Listening" text `#4CAF50`; the plan's `css/status-color` and `status-colors` map (or accept `status_dot`'s private one); ids `link-carabiner-dot`, `link-status-dot`, `osc-server-dot` |
| P8 merges, fallbacks, baseline deleted | **Open**, unblocked | No moves made. Stand-ins at HEAD: `timeline_editor.clj:82` #5BA5F5, `:259` #808080; `timeline/header.clj:273` #555555; `zone_chips.clj:23` #808080. The #888888/#666666 stand-ins in `keyframe_timeline` and `custom_param_renderers` are gone (`fbe17893`, `4f228f76`) | D1, D3, then delete the baseline |

### Findings and items not tied to a phase
| Item | Verdict | Evidence | What's left |
|---|---|---|---|
| V12 what-comments beside literals | **Done** | `0df78176` stripped comments; `css/list.clj` and `css/forms.clj` have 0 `;` | – |
| Handed over from tech-debt/13 (forms headers, narration at `css/forms.clj:52`, `css/list.clj:11`) | **Done** (by the strip) | `0df78176` | – |
| 01 #12 canvas colours made once | **Mostly done** | `fbe17893`, besides the preview, step grid and fonts above | as P5 and P6 |
| Lead G1 / § 1 counts | **Changed** | 208 / 34 files (*Ran*); views 87 | – |

### Dependencies and blockers
| Depends on | Landed? | Evidence |
|---|---|---|
| None formally. Order: P1 before performance-recording T2 | T2 landed first | `c9cd9233`, `61480b4f`, `f6bdbd20`, merged in `31ba1f0d` (after `70b87435`). Its take lane is a theme value; the gate would have refused a literal |
| P8 after `performance-recording/q2` and `/build` | **Yes** | `31ba1f0d`; the performance-recording overview says Q1–Q4, T1–T2, R1–R2 and P1–P2 are done |
| tech-debt/13 phase 1 (for the handover) | Moot | the comments are gone |
| Consolidation review | No contradiction | `consolidation-review/00-overview.md` § 3 Phase 1 gives the dead `cue_chain_editor` block (~235 lines) to 01 P2; `01-views.md` F2's buttons wait for P2, and F5/F7 should land before P4. Of the consolidation views findings only F3 (learn menus, `e842569c`) has landed |

### Decisions
| Id | Still open? | Evidence of an answer |
|---|---|---|
| D1 second grey ramp | Open | no answer in `plans/` or commits. Its moves now also hit the new `:canvas-grid` #303030, `:keyframe-bar-border` #444444, `:keyframe-tick-label` #888888, `:keyframe-marker` #AAAAAA and `:canvas-outline` #555555 keys |
| D2 status colours | **Answered ★ in effect** | `7a2579a3` moved the dots to #3D8B40/#FF9800/#4992db. Helper-reuse asked QH6 "★ keep them", and `3fedf417` records "QH6 kept as they were" |
| D3 `:group-default` | Open | none |
| D4 unused-class test | Open | none |

### Stale in the plan
- "Nothing is built"; 298 literals in 43 files → 208 in 34 (css 121 in 11, views 87 in 23). The "Literals after" column is wrong from P4 on.
- `theme.clj`: base `:22-39`, semantic `:41-96` (now with 30 raw canvas, keyframe and safety hex values), computed `:98-123`, category `:125-136`, theme `:138`. `css/core.clj` has 15 accessors (`:59-117`), not 17. `colors/with-alpha` is at `colors.clj:130`. `canvas.clj`: `web`/`web-a` at `:12-14`, cache `:16-25`, `tl-*` `:44-77`, `ve-*`/`kf-*`/`safety-*` `:85-124`. `reload.clj:19-36`.
- `rig_strip/status-indicator` is now `status_dot/status-indicator`; the Link, MIDI and OSC rows of § 1 and § 7.3 are built.
- § 7.1, § 7.2 and § 7.4: every row for curve, rotate, scale, spatial, hue, hue_shift and keyframe, and safety_editor's canvas rows, is built under other names. The keyframe:181/182 and custom:507 fallbacks are deleted; `tabbed_bank.clj:125` is `:94`; `preview.clj:433` is `:372`; `timeline_editor.clj:98,136,200,299` are `:82,259`; `header.clj:218` is `:273`.
- Unread computed colours: 8, not 6. Dead classes: add `cue_chain_editor.clj:100-328` and `.panel-surface`.
- § 10's T2 ordering and P8's wait are satisfied.

### Recommended next step
P1 without its T2 framing: the four gate gaps, theme-first reload order, and `css/timeline.clj` plus `canvas.clj`'s 51 literals. Then P2, which the consolidation review's CSS work waits on. Refresh § 7 first: about a third of its rows are built under other names.

---

## Plan 12: Views that follow cljfx

**Verdict:** open. Of its seven phases, only P7's two reflection hints are built (by T2), and P5's keyframe half is obsolete. P7 is now unblocked, and T2 added more toggles of the 01 #8 kind.

### Phases
| Phase | Verdict | Evidence (at e842569c) | What's left |
|---|---|---|---|
| P1 gates (kondo `ui-code` ✗ `app-state`; control-id baseline) | **Open** | `.clj-kondo/config.edn:174-175`: `ui-code` still bans only `device-io`. No `test/laser_show/views/control_ids_test.clj` and no `control-id-baseline.edn`. Only `views/key_triggers.clj:36` and `list_dnd.clj:68` read `get-raw-state` (unchanged) | All of it. Probe (*Ran*; maps with an `:on-action`/`-selected-changed`/`-value-changed`/`-text-changed` prop): 108 of 292 have no literal `:id`. Top files: title_bar 21, timeline/header 18, grid_cell 11, step_grid 10. Not the plan's 121/345 rule, so not comparable |
| P2 toggles send what the user did | **Open** | `vibe_rotation.clj:67-68` `:on-action … :auto? (not auto?)`; `custom_param_renderers.clj:282-286` Uniform: `:on-selected-changed … :value (not uniform?)`, no `:id`; `transform_advanced.clj:27-28` `:value (not clamp?)`; SHOW LOCK `perform.clj:57-58` (D1) | All of it |
| P3 typed names kept on blur | **Open** | `inline_edit.clj:20-50`: blur dispatches `on-cancel`, and the listeners are made in `:on-created` from the first render's props. `list.clj:309-331`: blur calls `cancel-rename-in!`. cue_chain_editor and effect_chain_editor footers: 3/3 controls without ids each (probe) | All of it. Consolidation 01 F15 and F1 wait on it |
| P4 timer, hints, dead code | **Open** | `show_table.clj:605-606` lifecycle has only `:on-created` (slow click `:440-455`). `canvas_interaction.clj:419` still retries on `ArityException`. `root.clj:8,55,226-227` keeps `layout-config` and `ext-set-env`, and nothing calls `ext-get-env`. `title_bar.clj:35-38` `:leading`/`:trailing` have no user. Reflection baseline: `canvas_interaction.clj` 5 | All of it |
| P5 children subscribe for themselves | **Partly obsolete** | `projectors.clj:553-564`: `projector-config-panel` still reads `list-ui-state`, `projector-effect-ui-state` and `projector-effect-chain` for the right column. `keyframe_modulator_panel.clj` no longer reads `target-groups`: the zone path is deleted (`4f228f76`) | The projectors split and its render-count pin. The keyframe half is gone |
| P6 tests for controls nobody drives | **Partly done** | No test names `#vibe-duplicate`/`-move-up`/`-move-down` (`tabs/vibes.clj`), `rekordbox-import-choose-usb`/`-xml`, `keyframe-edge`, `keyframe-time-unit`, `trigger-clear-all`, `trigger-cancel-learn-button` or `zone-map-duplicate`. Covered now: `#keyframe-driver` (`modulator_editor_test.clj:101-102`), `step-grid-follow-pads` (`views/applied_controls_test.clj:411`, a desc test) | Five of the six tests (the keyframe one needs only edge and time unit) |
| P7 the timeline, after T2 | **Open, unblocked; changed** | Hints **done**: `f6bdbd20` "header.clj reflection-free, its baseline gone". Mute `timeline/header.clj:303-312` is a `fn` closing over the render's `r`, sending `(not …)`. Tempo lock `timeline_editor.clj:561-574` sends `(when-not locked global-bpm)`. `detail-drag` defonce `:650`. `editor-body` `:698` still reads `bpm`/`timeline-transport` for the toolbar (`:523`). **New from T2, same bug:** Arm `header.clj:231` `:armed? (not armed?)`, take lanes `:300` `:shown? (not shown?)`, Records ▸ `:62-63` `:on? (not …)`. New view store: `comp-regions-cache` atom (`timeline_editor.clj:123`), not in the § 1 V6 table | The toggles (now 5), `detail-drag` into ext-state, the toolbar reads, the toolbar-ids test. `timeline_editor.clj` is 878 lines (was 1,069) |

### Findings and items not tied to a phase
| Item | Verdict | Evidence | What's left |
|---|---|---|---|
| Handed over from tech-debt/13 (list.clj's 16 header lines, `parameter_controls.clj:17` narration) | **Done** (by the strip) | `0df78176`: neither file has a `;` comment line | – |
| 01 #13 `inline_edit.clj:72` "on every render" comment | **Done** | comment gone (`0df78176`) | the stale callbacks are still P3's |
| V5, V6, V7, V8 verdicts | Still hold | the same two `get-raw-state` readers; list_dnd stores `:99`, `:140`, `:196` | add `comp-regions-cache` to V6's table |

### Dependencies and blockers
| Depends on | Landed? | Evidence |
|---|---|---|
| performance-recording/T2 (P7 only) | **Yes** | `c9cd9233`, `61480b4f`, `f6bdbd20`; merged in `31ba1f0d` |
| Seam with tech-debt/01 (literals in projectors and custom_param_renderers) | 01's commits there not made | baseline projectors 12, custom_param_renderers 8 |
| Consolidation review | No contradiction | `01-views.md` § 4: F1 leaves `rename-text-field` alone, F15 waits for P3, and F6 edits other hunks of `custom_param_renderers`. 00-overview § 4: "tech-debt/12 P3 before `list.clj`'s rename field". None of those has landed |
| audition/p1, p6, controls-map/p4, decision 30 (§ 9) | Not landed | the audition and controls-map plans are still `Proposed (2026-12-03)` |

### Decisions
| Id | Still open? | Evidence of an answer |
|---|---|---|
| D1 SHOW LOCK | Open (★ is "do nothing") | none |
| D2 id gate | Open | none |
| D3 keep a name on blur | Open | none |
| D4 split only where a parent reads for a child | Open | none |

### Stale in the plan
- Line drift: `vibe_rotation.clj:63-69` → `:67-68`; `custom_param_renderers.clj:392-397` → `:282-286`; `transform_advanced.clj:19-27` → `:21-28`; `perform.clj:65-71` → `:57-58`; `show_table.clj:517-525` → `:448-455` and lifecycle `:700-701` → `:605-606`; `canvas_interaction.clj:371-383` → `:412-424`; `root.clj:57-62,264-266` → `:55,226-227`; `title_bar.clj:39-43` → `:35-38`; `projectors.clj:695-797` → `:553`; `list.clj:401-426` → `:309-331`; `list_dnd.clj:81-86` → `:68`; `key_triggers.clj:38` → `:36`; `timeline_editor.clj` `editor-body` `:872` → `:698`, toolbar `:674` → `:523`, `detail-drag` `:806` → `:650`, tempo lock `:710-721` → `:561-574`; `header.clj:236-245` → `:303-312`.
- P5's `keyframe_modulator_panel` rows (§ 1 V10, § 4, § 7, § 8's second test) are obsolete.
- P7's "two reflective calls hinted" is done; the plan should drop it, and the reflection baseline seam (§ 4.2 of the overview) is `canvas_interaction.clj` only.
- P7's toggle list should add Arm, take lanes and Records ▸; § 2.8 of the overview says "three toggles" (plus SHOW LOCK and P7's two); with T2's three there are now eight besides SHOW LOCK.
- § 1's control-id count (121/345) needs a recount with P1's own reader.

### Recommended next step
P2 (the three toggles, size S, with its double-press tests) together with P1's kondo half. Then P7, now unblocked, folding in T2's three new toggles. Before that, refresh the line numbers and drop P5's keyframe half.
