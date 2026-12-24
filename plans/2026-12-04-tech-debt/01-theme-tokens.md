# Colours through the theme, token by token

**Status:** Superseded (2026-12-24)   **Last verified against:** `70b87435`
**Depends on:** none   **Supersedes:** none   **Related findings:** 01 #9, #10, #12, #13 (its first bullet); 01 MR1 steps 2–3 (review item 3.8); lane E § 5 #5; leads V1, V2, V3, V4, V12, G1

## Start here

- Superseded: the css files' greys were merged into a few surfaces instead of named one by one (`docs/CSS_COLOR_SYSTEM.md` § Controls and shared classes). The canvases' literals are what is left, held by the colour baseline.

- This plan builds review item 3.8 (`plans/2026-12-03-improvement-review/00-overview.md` § 3): theme tokens file by file, the unused CSS classes deleted, canvas colours made once (01 MR1 steps 2–3). The gate it needs (item 0.7) is built. It also closes the gate's counting gaps, which lane E left for 3.8 (`plans/2026-12-03-improvement-review/lane-e-views.md@e842569c` § 5 #5), and takes 01 #13's alpha-suffix bullet (item 3.10's 01 QW5), as P4 edits that line.
- **Tier 1.** By path almost every file is tier 0 (CSS and view styling: "CSS, labels, layout", `.agents/rules/planning-guide.md` § How much plan), and none is on tier 2's list: no saved file, wire format, outside API, lifecycle or safety-stage file. What makes it a brief, as the review judged: new gate rules (P1, P2) and visible value changes the owner chooses (D1–D3). It is longer than 40 lines because § 7 is the literal-to-token table, which is data; each phase is a brief of its own.
- **The shape.** P1–P6 replace each literal with a token of exactly its value, so every screen stays pixel-identical, and screenshot pairs prove it byte for byte. Only P7 (D2) and P8 (D1, D3) change what anyone sees, each in one reviewed diff. The count goes 298 → 0, and the baseline file goes with it.
- **Order.** P1 first, before performance-recording T2, so T2's take-lane colours land as tokens (the gate then refuses anything else in `css/canvas.clj`). P2 deletes dead classes before P3 would tokenise their literals. P4, P5 and P6 can run as parallel lanes. P7 and P8 wait on the decisions.
- Nothing is built. **Next is** P1. Read § 1, then § 7.1.

| Phase | Branch | What | Literals after | Needs |
|---|---|---|---|---|
| P1 | `tech-debt/01-p1` | NEW theme tour; the gate counts its four gaps; the timeline's tokens; Reload styles reloads the theme first | 243 | – (before PR-T2) |
| P2 | `tech-debt/01-p2` | NEW unused-class test; the classes, computed colours and constants nothing uses, deleted | ≈ 227 | D4 |
| P3 | `tech-debt/01-p3` | the CSS modules | 173 | P2 |
| P4 | `tech-debt/01-p4` | the views' styles, and their #808080 fallbacks | 112 | P3 |
| P5 | `tech-debt/01-p5` | the safety editor, the preview canvas and the step grid, made once | 94 | P3; its pin first |
| P6 | `tech-debt/01-p6` | the visual editors' colours and fonts, made once; handle colours off `palettes` | 22 | P3 |
| P7 | `tech-debt/01-p7` | one status accessor (visible) | 9 | D2 |
| P8 | `tech-debt/01-p8` | the merges and fallbacks (visible); the baseline file deleted | 0 | D1, D3; after `performance-recording/q2` and `/build` merge |

## Decisions for the owner

"All ★" is a complete answer. Alternatives in § 9 too.

1. **D1 · The second grey ramp (01 #9).** ★ P8 moves the near-duplicates in § 7.1's D1 column onto a neighbour: twelve by 1–8 levels (of 255), the rig-file warning's dark text by 12 to the theme's #121212 that the other chips use, and the group matrix's "not a member" mark by 16 to the #808080 the Zone Groups tab draws for the same mark (`views/tabs/zones.clj:191`). That deletes 12 of the 30 new greys. The 18 left are the timeline spec's, the safety editor's or the safety limit's outline (#464646), or used three times or more, but for #A0A0A0 and #C8C8C8, which are 16 or more levels from any neighbour. *Otherwise:* no moves, so all 30 stay and nothing visible changes; or the review's six-step ramp.
2. **D2 · Status colours.** ★ One accessor, `css/status-color` (§ 7.3), over the theme's accents, as the rig strip's dots already are: the Link, MIDI and OSC cards' dots and the identify dot move from Material colours (#4CAF50, #FFA500, #2196F3) to #3D8B40, #FF9800 and #4992db. If honest-status's state tokens (its decision 3) are accepted, they re-value this one map. *Otherwise:* the map keeps the cards' Material values, so the rig strip's dots change instead; or the cards wait for honest-status P1.
3. **D3 · The colour of a group, zone or item that has none.** ★ One token, `:group-default`, #808080: All's colour (`routing/rig.clj:103-106`) and a new group's (`state/domains.clj:200`). The stand-ins #888888 (twice), #666666 (twice) and #5BA5F5 (never drawn: every track gets a palette colour, `timeline/layout.clj:39-45`) move to it (§ 7.4). *Otherwise:* each keeps its value as a token of its own.
4. **D4 · How dead classes stay dead (01 #10).** ★ A permanent test, as the colour gate is (§ 7.6). *Otherwise:* a one-off probe in P2, its list in the commit message.

## 1. Current behaviour (file:line)

Paths are under `src/laser_show/`; a bare view file is under `views/components/`, an editor under its `visual_editors/`.

- **The theme.** `css/theme.clj` has `base-colors` (`:32-52`: five greys, four accents, four category colours), `semantic-colors` (`:59-86`; `:text-primary` #ffffff and `:text-secondary` #B0B0B0 are values of their own), `computed-colors` (`:93-125`) and `category-colors` (`:132-144`). Views read it through `css/core.clj`'s 17 accessors (`:64-126`); CSS modules destructure it; `css/canvas.clj` turns some into `Color`s once (`:44-75`, with private `web` and `web-a` at `:13-15` and a cache for data colours at `:17-32`).
- **The gate** (`test/laser_show/css/colour_literals_test.clj:212-214`) holds each file to its count in `test-resources/colour-literal-baseline.edn`: 298 literals in 43 files, 121 in 11 css files and 177 in 32 view files. *Ran:* `clj -M:mac-arm:test -n laser-show.css.colour-literals-test` at `70b87435`: 5 tests, 58 assertions, green. Its `palettes` (`:29-42`) exempt the zone-group presets, the corner-pin corners, the curve channels and the scale handles.
- **The second ramp (V1, V3).** 37 grey values in literals, black and white aside, 31 of them not in the theme (§§ 7.1, 7.4). `css/timeline.clj` has 34 literals (lead V1: about 30), `css/shows.clj` 13 (V1: 12), `css/visual_editors.clj` 17 (14 hex and three `"white"`), `css/buttons.clj` 14: six disabled pairs #404040/#606060 at `:200-283` (V1: `:200-266`), #663333 at `:239`, #1976D2 at `:279`. *Read.*
- **Status palettes (V3).** `link_settings.clj:27-39`, `midi_settings.clj:20-30` and `osc_settings.clj:23-33` (and `:172-175`) each have a private `status-indicator` over Material colours; `identify_input.clj:66-68` draws its own blue dot. `rig_strip.clj:52-66` has a public one over the theme's accents, pinned by `laser-show.ui-test.streaming-status-test` (`:150-159`). No caller passes Link's `:syncing`. *Read.*
- **Canvases (V2, V4; 01 #12).** `safety_editor.clj:154-194` parses nine colours on every render. The visual editors (`curve_canvas.clj`, `rotate_canvas.clj`, `scale_canvas.clj`, `spatial_canvas.clj`, `hue_canvas.clj`, `hue_shift_canvas.clj`, `keyframe_timeline.clj`, under `views/components/visual_editors/`) parse theirs too and make 10 `Font`s in draw fns. They redraw on renders and input (`canvas_interaction.clj:100-132`, `:236-414`), not on the show clock. `preview.clj:46-48`, `:188-190` and `step_grid.clj:238-239` hoist theirs as private defs. *Read.*
- **Fallbacks (V3).** #808080 stands for a missing group or track colour in 11 places (V3: about 8). Other stand-ins: #888888 (`zone_chips.clj:52`, `keyframe_timeline.clj:181`), #666666 (`keyframe_timeline.clj:182`, `custom_param_renderers.clj:507`), #5BA5F5 (`timeline_editor.clj:98`), and #555555 for a folder's swatch (`timeline/header.clj:218`). *Read.*
- **What-comments (V12)** beside literals: `css/list.clj:97,103,108`, `css/forms.clj:78,83,88`, `link_settings.clj:32-35`, `scale_canvas.clj:170-172`. *Read.*
- **Lead G1** (162 grep matches in views) undercounts: the gate counts 177, named and numeric colours too. *Ran* (above).
- **Dead CSS (01 #10).** The review's probe found about 75 unused classes (*Ran* there, at `426648c2`). Confirmed here, with literals in them: `.button-primary-sm` and `.button-info` (`css/buttons.clj:205-219`, `:271-284`), `.visual-editor-mode-btn`, `-mode-btn-active`, `-description`, `-selected-text`, `-info-title`, `-info-text` (`css/visual_editors.clj:83-94`, `:119-143`) and the `.badge*` family (`css/components.clj:37-63`). Computed `:bg-interactive-active`, `:accent-success-active`, `:accent-danger-active`, `:selection-focus`, `:text-disabled-muted` and `:bg-disabled` (`theme.clj:100-121`) are read nowhere, and of `theme`'s 18 constants (`:172-197`) only `::bg-primary` is (`tabbed_bank.clj:125`). *Read* (grep).
- **A theme edit in dev** reaches only some modules: `discover-css-namespaces` (`css/reload.clj:21-39`) reloads alphabetically, so `buttons`, `canvas`, `components`, `cue-chain-editor`, `forms`, `grid-cells`, `layout`, `list`, `rekordbox-import` and `shows` are made again before `theme` and keep its old values until a second Reload styles. There is no theme switch at runtime. *Read;* new.
- `preview.clj:433` appends "40" to a group's own colour (01 #13), which breaks for #RGB and #RRGGBBAA. *Read.*

## 2. Root cause

The theme has no tier for chrome, canvas or status colours, so each screen picked its own, and nothing stopped a new one until the gate. The gate holds the line; nothing yet moves the 298 into the theme.

## 3. Reuse / extend

| Existing thing (file:line) | How it's reused |
|---|---|
| `base-colors`, `semantic-colors` (`theme.clj:32-86`) | every new raw value goes in `base-colors`, as the doc says; a role that views or two modules share goes in `semantic-colors` |
| `:bg-disabled` (`theme.clj:121`), read nowhere | the disabled buttons' background |
| `colors/with-alpha` (`colors.clj:155-166`) | the black overlays and shadows; `preview.clj:433` |
| `web`, `web-a`, the `tl-*` defs, `color`, `with-alpha` (`canvas.clj:13-75`) | every canvas colour a def made as the `tl-*` are; data colours through the cache |
| `.header-section`, `.header-primary`, `.label-secondary`, `.text-description` (`typography.clj:19-71`) | the inline styles equal to one of them |
| `rig-strip/status-indicator` (`rig_strip.clj:52-66`) | the one status dot |
| the gate's reader (`colour_literals_test.clj:103-174`) | P1's rules; the unused-class test |
| `ui/screenshot!`, `ui/node-pixels` (`test/laser_show/ui_test/testfx.clj:747`, `:761`); `timeline-screenshot-baseline` (`timeline_visual_test.clj:65`) | the screenshot pairs, the theme tour, the safety pin |

## 4. Changes per namespace

- `laser-show.css.theme` (existing): `base-colors` gains §§ 7.1–7.2's NEW values, greys named by the hex pair they repeat (`:grey-16` is #161616); `semantic-colors` gains their roles. NEW `handle-colors` (P3, P6): corners, axes, channels and the edited shape's point, line, polygon and outline, as hex strings, since editors pass them as data. NEW `status-colors` (P7). Computed `:shadow` (P4); `:bg-disabled` becomes `:grey-40` (P3, back to `:interactive` in P8). P2 deletes the other five unread computed colours and the theme's 18 constants.
- `laser-show.css.core` (existing): an accessor of its name for each role a view reads: `bg-chrome`, `bg-raised`, `bg-chip`, `border-subtle`, `border-swatch`, `text-emphasis`, `text-soft`, `text-number`, `text-label`, `text-dim`, `text-faint`, `text-on-warning`, `group-default`, `accent-check`, `blocked-text`, `shadow`; NEW `status-color [status]` (P7).
- `laser-show.css.canvas` (existing): its 17 literals become theme values (P1); NEW defs for each canvas colour of §§ 7.1–7.2 (P5, P6) and the editors' fonts (P6, § 7.4), each made with the call it replaces. No draw fn calls `Color/web` with a literal or makes a `Font`.
- `laser-show.css.reload` (existing, P1): `discover-css-namespaces` puts `colors` and `theme` first, `core` last.
- CSS modules (P1 `timeline`; P3 `shows`, `rekordbox-import`, `buttons`, `components`, `forms`, `list`, `typography`, `visual-editors`, `zones`): destructure the tokens; each literal's what-comment goes with it.
- Views (P4–P8, § 7): a label that takes a typography class keeps JavaFX's `label` class first (`["label" "header-section"]`, as `grid_cell.clj:274` does). `keyframe_timeline.clj` stops requiring `css.theme`; `tabbed_bank.clj:125` takes `(css/bg-primary)` (P2).
- `docs/CSS_COLOR_SYSTEM.md`: each phase's keys; in P8 its Best practices 1 loses the baseline file's path (`laser-show.docs-test` checks paths).

## 5. State placement

None. Tokens are vars made when their namespace loads: nothing in app state, nothing saved, nothing in undo.

## 6. Events and effects

None change. Reload styles stays `effect-dev-reload` (`events/core.clj:752-762`) calling `reload-all-styles!`, which dispatches `{:event/type :dev/reloaded :kind :styles}` (`css/reload.clj:66-67`).

## 7. Data examples and invariants

Short names: `css/x` is `src/laser_show/css/x.clj`; `projectors` and `tabs/zones` are under `views/tabs/`, `rig_report` and `zone_group_editor` under `views/dialogs/`, `toolbar` is `views/toolbar.clj`; `inspector`, `device_chain` and `header` are under `views/components/visual_editors/timeline/`; `curve`, `rotate`, `scale`, `spatial`, `hue`, `hue_shift` (`*_canvas.clj`), `keyframe` (`keyframe_timeline.clj`), `custom` (`custom_param_renderers.clj`) and `timeline_editor` under `views/components/visual_editors/`; the rest under `views/components/`. A key the theme doesn't have yet is NEW: all but `:bg-base`, `:interactive`, `:border`, `:hover`, `:text-muted`, `:text-secondary`, `:text-primary`, `:blue`, `:border-subtle`, `:bg-disabled` and the accents. `base · roles` gives a base value and the roles that name it; `cc/` is a `css.canvas` def. "(0.8)" is an alpha. "D1" gives P8's move and its size in levels.

### 7.1 Greys

| Value | Token | Literals (phase) | D1 |
|---|---|---|---|
| #000000 | NEW `:black`; `:shadow` (0.5); `cc/preview-bg`, `cc/ed-bg`, `cc/ed-marker-edge`, `cc/ed-tip-bg` (0.8), `cc/kf-tip-bg` (0.9) | css/canvas:74 (P1); css/zones:71,162,280, css/list:156,327 (P3); preview:408 (P4); preview:75,200 (P5); curve:62,162, rotate:69, scale:96, spatial:244, hue:63,76, keyframe:171 (P6) | – |
| #101010 | NEW `:grey-10` · `:text-on-chip` | css/timeline:39 (P1); css/shows:78 (P3) | → `:bg-base` (2) |
| #121212 | `:bg-base` | css/timeline:150,165, css/canvas:70, device_chain:181 ×2 (P1); preview:495,586 (P4) | – |
| #141414 | NEW `:grey-14`; `cc/safety-bg` | css/timeline:89 (P1); safety_editor:159 (P5) | – |
| #151515 | NEW `:grey-15` · `:bg-row-odd` | css/shows:48 (P3) | → `:grey-16` (1) |
| #161616 | NEW `:grey-16` · `:bg-chrome` | css/timeline:17,96,154,160,196, css/canvas:54, inspector:369 ×2 (P1); css/shows:28,32,34,37, css/rekordbox_import:29,33 (P3) | – |
| #181818 | NEW `:grey-18` | css/timeline:102, css/canvas:47 (P1) | – |
| #1C1C1C | NEW `:grey-1c` | css/timeline:158,170, css/canvas:48 (P1) | – |
| #1E1E1E | NEW `:grey-1e` · `:border-row`, `:text-on-warning` | css/shows:46, css/rekordbox_import:60 (P3); rig_file_status:65 (P4) | `:border-row` → `:grey-1c` (2); `:text-on-warning` → `:bg-base` (12) |
| #222222 | NEW `:grey-22` | css/timeline:107,109, css/canvas:49,53 (P1) | – |
| #262626 | NEW `:grey-26` · `:border-chrome` | css/timeline:23,68,76,91,155,168,198 (P1); css/shows:29,30,35 ×2, css/rekordbox_import:30,101 (P3) | – |
| #282828 | NEW `:grey-28`; `cc/preview-grid` | preview:46 (P5) | → `:grey-2a` (2) |
| #2A2A2A | NEW `:grey-2a`; `cc/kf-bar` | css/timeline:47, css/canvas:52 (P1); css/shows:86, css/forms:78 (P3); keyframe:36 (P6) | – |
| #2D2D2D | NEW `:grey-2d` · `:bg-raised` | preview:408, rig_strip:424 (P4) | → `:grey-2e` (1) |
| #2E2E2E | NEW `:grey-2e` | css/timeline:25,171,179 ×3,182 ×3,188 (P1) | – |
| #303030 | NEW `:grey-30`; `cc/ed-grid` | curve:68, rotate:82,91, scale:102, spatial:54 (P6) | → `:grey-2e` (2) |
| #333333 | NEW `:grey-33`; `cc/safety-frame`, `cc/kf-segment-edge` | safety_editor:162 (P5); keyframe:204 (P6) | – |
| #3A3A3A | NEW `:grey-3a` | css/canvas:51 (P1) | – |
| #3D3D3D | `:interactive` · `:border-subtle` | rig_strip:428 (P4) | – |
| #404040 | NEW `:grey-40` · `:bg-disabled`, `:bg-chip`, `:border-divider`; `cc/ed-guide` | css/buttons:200,233,249,266, css/visual_editors:186,195 (P3); modulator_param_control:290,586, preview:357 (P4); curve:86, rotate:76 (P6) | → `:interactive` (3) |
| #444444 | NEW `:grey-44`; `cc/kf-bar-edge` | keyframe:37 (P6) | → `:grey-46` (2) |
| #464646 | NEW `:grey-46`; `cc/limit-outline` | preview:190 (P5) | – |
| #4A4A4A | NEW `:grey-4a` | css/forms:83 (P3) | → `:grey-46` (4) |
| #505050 | `:border`; `cc/preview-message`, `cc/ed-axis` | projectors:594, modulator_param_control:366 (P4); preview:48 (P5); rotate:105, scale:117, spatial:69 (P6) | – |
| #555555 | NEW `:grey-55` · `:border-swatch`, `:folder-swatch`; `cc/ed-tick` | keyframe:86, hue:43, hue_shift:68,79, custom:753 (P6); header:218 (P8) | → `:border` (5) |
| #5A5A5A | NEW `:grey-5a` | css/timeline:40, css/canvas:73 (P1); css/shows:79 (P3) | – |
| #606060 | `:hover` · NEW `:text-faint`; `cc/ed-label-faint` | css/buttons:201,234,250,267, css/typography:75, css/visual_editors:174 (P3); projectors:797 (P4); curve:97, rotate:150 (P6) | – |
| #707070 | NEW `:grey-70` · `:text-dim`; `cc/ed-label-dim` | modulator_param_control:372, group_matrix:105 (P4); scale:124, spatial:73 (P6) | group_matrix:105 → `:text-muted` (16) |
| #808080 | `:text-muted`; `cc/ed-label` | css/typography:35 (P3); projectors:397,548,635,662,675,757,914, preview:383,444,578, tabs/zones:191, zone_chips:24 (P4); safety_editor:300 (P5); rotate:118,152, hue_shift:72,83, spatial:80 (P6); as `:group-default` § 7.4 | – |
| #888888 | NEW `:grey-88`; `cc/kf-label` | keyframe:88 (P6) | → `:text-muted` (8) |
| #909090 | NEW `:grey-90` · `:text-label` | modulator_param_control:163,215,255,284,311 (P4) | – |
| #9E9E9E | NEW `:grey-9e`; `cc/safety-stored` | safety_editor:192 (P5) | – |
| #A0A0A0 | NEW `:grey-a0` · `:text-number` | rig_strip:157, tabs/zones:183 (P4) | – |
| #AAAAAA | NEW `:grey-aa`; `cc/kf-normal` | keyframe:34 (P6) | → `:text-secondary` (6) |
| #B0B0B0 | `:text-secondary` | css/visual_editors:196 (P3); target_control:133, modulator_param_control:544,647 (P4) | – |
| #C8C8C8 | NEW `:grey-c8` · `:text-soft` | rig_report:151 (P4) | – |
| #E0E0E0 | NEW `:grey-e0` · `:text-emphasis`; `cc/ed-text` | css/timeline:120,213 (P1); grid_cell:275, modulator_param_control:367 (P4); spatial:133 (P6) | – |
| #FFFFFF, `white`, `Color/WHITE`, `:white` | `:text-primary`; `cc/ed-outline` (0.8), `cc/ed-tip-text`, `cc/ed-marker`, `cc/kf-hover`, `cc/step-playhead-edge` (0.9) | css/canvas:63,64,71,75 (P1); css/components:71,83, css/forms:88, css/list:244,360, css/visual_editors:169,205 (P3); grid_tab:248, toolbar:220, zone_group_editor:44, projectors:594,736,910, preview:367,441,566, modulator_param_control:290,586 (P4); step_grid:239 (P5); curve:137,164,204, rotate:178, scale:182, spatial:128, keyframe:35,134,173,204, hue:54,73,82, hue_shift:87, custom:416 (P6) | – |

### 7.2 Accents

| Value | Token | Literals (phase) |
|---|---|---|
| #4CAF50 | NEW `:green-bright`; `handle-colors` `:corner-tr`, `:axis-x`, `:point`; `cc/safety-limit`, `cc/safety-limit-fill` (0x22), `cc/ed-handle` | css/visual_editors:64 (P3); safety_editor:169,171 (P5); custom:105,198, scale:170, rotate:167 (P6); the status dots § 7.3 |
| #2196F3 | NEW `:blue-bright`; `:corner-bl`, `:axis-y` | css/visual_editors:69 (P3); custom:199, scale:171 (P6); the status dots § 7.3 |
| #FFC107, #FF5722 | NEW `:amber`, `:orange-deep`; `:corner-br`, `:axis-both`, `:corner-tl` | css/visual_editors:74,59 (P3); custom:200,197, scale:172 (P6) |
| #FF5555, #55FF55, #5555FF | NEW `:channel-red`, `-green`, `-blue`; `:channel-r`, `-g`, `-b` | custom:413-415 (P6) |
| #E53935 | NEW `:red-bright`; `cc/safety-blocked`, `-blocked-fill` (0x33), `-blocked-hatch` (0x88) | safety_editor:178,180,183 (P5) |
| #E57373 | NEW `:red-light` · `:blocked-text`; `cc/safety-blocked-label` | safety_editor:188,304 (P5) |
| #663333; #803030, #A54040, #503030 | NEW `:red-dim`; `:maroon`, `:maroon-light`, `:maroon-dark` | css/buttons:239; css/list:97,103,108 (P3) |
| #4A6FA5 | NEW `:steel`; `:line`, `:polygon` (32/255); `cc/ed-shape`, `-shape-arc` (0.6), `-shape-fill` (0.15) | rotate:140,159, scale:144, spatial:94,109, custom:205 (P6) |
| #7AB8FF, #6A9FD5 | NEW `:sky`, `:sky-dim`; `:outline`; `cc/ed-shape-outline`, `cc/ed-handle-active` | custom:201-204, scale:147, rotate:167 (P6) |
| #FF6B6B, #FFFF00 | NEW `:coral`, `:yellow`; `cc/ed-reference` (0.5), `cc/ed-point-selected` (0.9) | scale:152,157, spatial:125 (P6) |
| #FFD700, #00BFFF | NEW `:gold`, `:cyan`; `cc/kf-playhead`, `cc/kf-selected` | keyframe:32,33 (P6) |
| #4C9AFF | NEW `:blue-light`; `cc/step-playhead-fill` (0.35) | step_grid:238 (P5) |
| #4AD94A; #4992db | NEW `:green-light` · `:accent-check`; `:blue` | preview:373, preview:378 (P4) |
| #2EAD8F | NEW `:teal` | css/canvas:59-61 (P1) |
| #4A6FA5, #9B59B6, #E67E22, #1976D2, #7A9EC2, #909090 and the mode buttons' | none: their classes go | css/components:38,45,60,63, css/buttons:217-218,279,282-283, css/visual_editors:86-87,94,120,125,138,142 (P2) |

### 7.3 Status (P7, D2)

| Status (who) | Today | ★ `status-colors` |
|---|---|---|
| `:connected` (Link, MIDI), `:running` (OSC; its "Listening" text, `osc_settings.clj:174`), `:online` (rig strip) | #4CAF50 in the cards, #3D8B40 in the rig strip | `:ok` → `:accent-success` #3D8B40 |
| `:syncing` (Link), identify's waiting dot, `:connecting` (rig strip) | #2196F3; #4992db | `:busy` → `:accent-info` #4992db |
| `:partial` (Link), `:occupied` (rig strip) | #FFA500; #FF9800 | `:partial` → `:accent-warning` #FF9800 |
| `:offline` (rig strip) | #fd3636 | `:error` → `:accent-danger` |
| `:disconnected`, `:stopped`, anything else | #808080 | `:off` → `:text-muted` |

`(css/status-color :running)` → "#3D8B40"; `(css/status-color :syncing)` → "#4992db"; `(css/status-color nil)` → "#808080". The three private `status-indicator`s go: the cards render `rig-strip/status-indicator`, whose case map becomes `status-color`. NEW ids `link-carabiner-dot`, `link-status-dot`, `osc-server-dot`.

### 7.4 Fallbacks (D3) and fonts

- `:group-default` (#808080, `:text-muted`'s value): exact in P4 for tabs/zones:51,348, preview:414,421,487, zone_group_editor:74,83,99; in P8 for timeline_editor:136,200,299. Moves in P8 (D3): zone_chips:52 and keyframe:181 #888888 (8), keyframe:182 and custom:507 #666666 (26), timeline_editor:98 #5BA5F5. header:218's #555555 is a folder's swatch: `:folder-swatch`, under D1.
- Fonts (P6), each a `cc/` def made with the call it replaces: `ed-font-axis` `(Font/font "System" 9.0)` ← curve:98, keyframe:89, spatial:81; `ed-font-label` `(Font/font "System" FontWeight/BOLD 10.0)` ← rotate:119, spatial:134; `ed-font-mono` (Consolas, normal, 10) ← curve:165, keyframe:174; `ed-font-hue` `(Font. "System" 10)` ← hue_shift:73; `ed-font-code` `(Font. "Monospace" 11)` ← hue_shift:88; `ed-font-code-small` `(Font. "Monospace" 10)` ← hue:83.

### 7.5 Where canvas colours are made, and how a theme edit reaches them (01 #12)

- A theme colour is a `cc/` def, made once when `css.canvas` loads, as the `tl-*` are; a draw fn reads a var. A colour from data (a group's, a curve's, a corner's) goes through `cc/color`'s cache, keyed by hex and alpha (`canvas.clj:17-25`); a token at another alpha through `cc/with-alpha`.
- `cc/safety-blocked-fill` is `(web-a red-bright (/ 0x33 255.0))`, equal to `(Color/web "#E5393533")`; `cc/ed-outline` is `(web-a text-primary 0.8)`.
- A theme edit reaches them in dev only: Reload styles re-requires every `laser-show.css.*` (`css/reload.clj:43-72`), `colors` and `theme` first from P1, so `canvas`'s defs are made again from the new values, and a canvas shows them on its next draw. The cache is keyed by hex, so it needs no reset. After P6 no view keeps a `Color` def of its own.
- Speed: no claim, *unverified*. These canvases redraw on renders and input; the per-tick ones (preview cells, the step grid's playhead) already hoist theirs, and no scorecard row covers them.

### 7.6 Unused classes (P2, D4)

NEW `laser-show.css.unused-classes-test` reads files and loads none, as the gate does:
- **Defined:** each `.name` in a string key, at any depth, of a `css/register` map in `src/laser_show/css/*.clj`.
- **JavaFX's own:** a class Modena's stylesheet names (`com/sun/javafx/scene/control/skin/modena/modena.css` in the javafx-controls jar; *Ran:* `unzip -l` lists it at 28-ea+11) counts as used: `.check-box`, `.box`, `.viewport`, `.label`.
- **Named:** in `src/` outside `css/`, each whitespace-separated word of a string and each keyword's name; a string ending in `-` names every class it begins, which is how a class built with `str` is found. Tests name nothing.
- **Fails** on a defined class that is neither, with its file and selector. Its allow-list, for names only data builds, starts empty; a test like `palettes-name-what-is-there-test` keeps it current.

| Source | Names |
|---|---|
| `:style-class [(if … "chip-selected" "chip")]` (`effect_param_ui.clj:170`) | `chip-selected`, `chip` |
| `(str "group-name-depth-" (depth->class depth))` (`list.clj:288`) | every class beginning `group-name-depth-` |
| `".check-box > .box"` (`css/forms.clj:74-77`) | Modena's: used |
| `.badge-purple` (`css/components.clj:59`) | nothing: deleted |

### 7.7 Invariants

1. P1–P6 change no pixel: each token holds exactly the value it replaces, alpha included; every tour pair is byte-identical. One flagged exception: preview:408's shadow, `rgba(0,0,0,0.5)` → `:shadow` #0000007F (127/255; whether a pixel moves is *unverified*).
2. Only P7 and P8 change values, and only § 7.1's D1 rows and §§ 7.3–7.4's.
3. A count only goes down. P1's rules may raise one only for what the gate let through, said in the commit, as `f455396b` did.
4. Through every phase the safety editor draws its limit #4CAF50 and its blocked areas #E53935.
5. The zone-group presets (`zone_group_editor.clj:19-28`) stay data, on `palettes`.
6. From P2, every class the CSS defines is named by the app or is Modena's.

## 8. Tests

Every phase: `laser-show.css.colour-literals-test` (set each entry to the number it prints), `laser-show.css.theme-test`, `laser-show.docs-test`, kondo over `src test`. Before its first edit and after its last, the theme tour (and in P1 and P8 the timeline tour, `LASER_SHOW_VISUAL=1 … timeline-screenshot`), each pair compared with `cmp`: identical in P1–P6 but for invariant 1's; in P7–P8 different only on the screens their rows name. The PNGs stay outside the repo.

- **P1:** NEW `laser-show.ui-test.theme-visual-test/theme-screenshot-tour` (`^:visual`, skipped unless `LASER_SHOW_VISUAL=1`, as `timeline-visual-test` is; PNGs to `test-output/theme/`; committed first, so its first run is the old code's): Projectors with a laser selected (a blocked area in its safety zone) and without; Zone Groups and its group editor; Shows with two shows; the rekordbox import (`test-resources/rekordbox/`); Settings; Grid with the preview picker open; a cue chain editor; each visual editor and a keyframe modulator; the step grid; the rig report. `…colour-literals-test/what-counts-as-a-colour-literal-test` gains rows, watched failing first: `(Color/rgb 255 255 255 a)` counts; `{:fill (if on? :green :red)}` counts both; `-fx-border-color: white black;` counts both; `(Color/web "WHITE")` counts; still not `(Color/color r g b 1.0)` or `{:label "Red"}`. None of the four is in `views/` or `css/` today (*Read*), so no count moves. NEW `laser-show.css.theme-test/every-token-is-a-colour-test` (every value of every theme map is #RRGGBB or #RRGGBBAA). UI: `laser-show.ui-test.timeline-editor-test`, `shows-tab-test`, `now-playing-test`, `shows-cdj-views-test`.
- **P2:** NEW `laser-show.css.unused-classes-test/every-class-the-css-defines-is-used-test`, `…/what-names-a-class-test` (§ 7.6's table), `…/allowed-names-are-there-test`. UI: `cue-chain-list-test`, `modulator-editor-test`, `preset-param-editor-test`, `dialogs-test`.
- **P3:** pins that must not move: `laser-show.ui-test.settings-test/disconnect-all-is-a-button-test` (#404040 and #505050, `:104-113`) and `grid-test`'s cell fills. UI: `shows-tab-test`, `rekordbox-import-test`, `settings-test`, `cue-chain-list-test`, `modulator-editor-test`, `zone-patterns-test`, `step-grid-test`.
- **P4:** UI: `projectors-layout-test`, `rig-card-test`, `rig-strip-test`, `zone-groups-tab-test`, `zones-test`, `setup-dialogs-test`, `rig-report-test`, `preview-test`, `toolbar-test`, `grid-test`, `modulator-editor-test`. Unit: `laser-show.views.components.zone-chips-test`, `…rig-file-status-test`, `…target-control-test`, `…grid-tab-test`, `…preview-test`. NEW `laser-show.css.theme-test/alpha-tokens-equal-their-literals-test`: `:shadow` "#0000007F"; P6 adds `:polygon` "#4A6FA520"; the zone label's `(colors/with-alpha "#4992db" (/ 64 255.0))` "#4992DB40", which keeps a six-digit colour's look.
- **P5, its pin first:** NEW `laser-show.ui-test.safety-editor-test/canvas-draws-the-limit-green-and-blocked-areas-red-test` (`^:os-specific`), committed and green on the old code: with one blocked area, `ui/node-pixels "#safety-canvas"` has #4CAF50 pixels (the full-range limit's 2 px stroke falls on whole pixels) and a #141414 corner; a point inside the limit off its axes is greener than red, and one inside the blocked area redder than green. Then `safety-editor-test`, `calibration-editor-test`, `preview-test`, `step-grid-test`, `streaming-status-test`; `clj -M:mac-arm:reflection` (`preview.clj` allows none).
- **P6:** UI: `preset-param-editor-test`, `calibration-editor-test`, `modulator-editor-test`, `keys-test`, `color-picker-test`, `canvas-interaction-test`. Unit: `laser-show.views.components.visual-editors.canvas-interaction-desc-test`, `…set-color-picker-test`. The gate's `palettes` lose the corner, channel and handle entries, and `a-palette-is-exempt-only-as-often-as-it-is-listed-test` moves onto `color-presets`. The reflection check: lower any entry it reports under its count (`keyframe_timeline`, `scale_canvas`, `spatial_canvas`).
- **P7:** NEW `laser-show.css.theme-test/status-colour-per-status-test` (§ 7.3's table); NEW `laser-show.ui-test.settings-test/status-dots-take-the-status-colours-test` (the three ids); `streaming-status-test` green unchanged; unit `laser-show.views.components.link-settings-test`, `…osc-settings-test`, `…identify-input-test`.
- **P8:** `settings-test/disconnect-all-is-a-button-test`'s #404040 becomes #3D3D3D (D1, said in the commit); `laser-show.views.components.zone-chips-test/zone-options-list-all-once-test` gains the stand-in All's #808080; the UI namespaces of every screen in the rows; the gate with no baseline file.

## 9. Out of scope / alternatives considered

- **Refactor in place** (rule 12): literals become tokens site by site; nothing is replaced.
- **The review's six-step ramp** (01 MR1 step 2): about 40 more sites move, by up to 24 levels, the timeline spec's values (`plans/2026-11-08-timeline-rework/05-visual-design.md@779b0cf8` § 3.1) among them. A design pass, not debt. **No moves** (D1's otherwise): the 30 new greys stay.
- **Merged values straight away in P3–P6:** no byte check per phase, and each visible change would hide among hundreds of exact ones.
- **A generic `(css/token :k)`:** fewer fns, but a mistyped key fails only at render; a named accessor fails in kondo.
- **A NEW namespace for the status dot:** `rig-strip/status-indicator` is public and already generic.
- **Merging the editors' Material accents into the theme's:** visible, a design choice for later. The toolbar's `.status-indicator-*` (`css/layout.clj:53-63`) is themed already, and honest-status P1's.
- **`(str blue "33")` alphas** on theme tokens (`css/timeline.clj:77,111,116`, `css/shows.clj:50`, `css/rekordbox_import.clj:46,48,85,87`, `css/zones.clj:33,185`): right for #RRGGBB tokens, and `with-alpha` truncates, so some would move by one level. They stay.
- **`cc/color`'s key**, a fresh vector a call (01 #12): polish until a scorecard row says otherwise.

## 10. Lanes and merge order

- P1, P2, P3 in order; then P4, P5 and P6 in parallel, each owning its view files (`theme.clj`, `core.clj`, `canvas.clj`, the baseline and the doc get additive hunks, merged by the integrator); P7 after P4 (`rig_strip.clj`); P8 last.
- **performance-recording T2:** P1 lands first. T2's `tl-take-lane` and its neighbours are "made as its neighbours are" (`03-takes-and-comping.md:201`), so from theme values: the gate holds `css/canvas.clj` at 0. P1 edits no file `performance-recording/build` or `/q2` edits. In the timeline editor P8 changes only colour literals (`timeline_editor.clj:98,136,200,299`, `timeline/header.clj:218`), after those branches merge; T2 can land before or after it.
- **tech-debt/12** splits `projectors.clj`, `grid_cell.clj`, `modulator_param_control.clj` (P4 here) and `custom_param_renderers.clj` (P6). The gate counts per file: a literal moved into a NEW file fails there (no entry means 0) and leaves the old file under its count. Recommended: P4 and P6 first, so the splits move tokens; P6 also drops the `palettes` entries keyed by `corner-pin-visual-editor` and `curve-channel-color`, which a split would otherwise have to move. If 12 goes first, the commit that moves literals gives the new file an entry of that many and lowers the old one by as many ("moved from …").
- **tech-debt/09:** this plan adds `test/laser_show/css/unused_classes_test.clj` and `ui_test/theme_visual_test.clj` and edits the two css tests, `safety_editor_test.clj`, `settings_test.clj` and `zone_chips_test.clj`; the css tests' rules stay this plan's.
- **tech-debt/13:** each phase deletes the what-comments beside the literals it replaces (V12). If 13's comment gate counts them, whichever lands second fixes the other's lines.
- **tech-debt/11:** P4–P7 add `css.core` or `css.canvas` requires to view ns forms that 11 also edits: line-local.
- **honest-status** (proposed): its state tokens (decision 3) go in P7's `status-colors`; recommended P7 first, then its P1 re-values the map and adds its states. **safe-by-default** (proposed): `safety_editor.clj:299-305` and `draw-thumbnail!` (`preview.clj:192-208`): after P5 its colours are theme tokens and its blocked outline `cc/limit-outline`. **audition** (proposed): `tl-audition-playhead` from a theme value. **dark-means-dark** (proposed): its `.blackout-btn*` in `css/buttons.clj` meet P2–P3 line-locally, and the unused-class test wants a view to name them.
- **Safety stage:** no phase touches a file or fn on AGENTS.md's ask-first list (`safety_editor.clj` and `preview.clj`'s `limit-color` are views), and nothing changes what reaches a laser, so no `Safety-reviewed:` trailer. The safe and blocked colours keep their values (invariant 4); changing them would need the owner's yes on its own.

## Handed over by sibling plans

Added by the integrator on 2026-12-04, so each item has one home (rule 8).

- **From tech-debt/13:** when P3 touches `css/forms.clj` and `css/list.clj`, delete the five section headers in `css/forms.clj`. Rewrite the narration comments at `css/forms.clj:52` and `css/list.clj:11` to say what the code does. Lower tech-debt/13's header baseline in the same commit. Do this only if 13's phase 1 has landed; otherwise the gate isn't there yet.

## As built

Nothing yet.
