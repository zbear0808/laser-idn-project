# One look: VS Code tabs, Ableton timeline, Photoshop fields

**Status:** Done (2026-12-24)   **Last verified against:** `dc7a1a80`
**Depends on:** none   **Supersedes:** none   **Related findings:** `plans/2026-12-22-improvement-review/01-views-ui.md` #12, L2

## Start here

- **Decided (the owner, 2026-12-24):** all ★, and every size change has to look good at different window sizes too.
- **As built:** all five phases on `ui-consistency/build`, one land. The gallery takes window sizes and lists what is cut off; before and after at 1000x640, 1024x700, 1366x740, 1920x1050 and 2560x1400.
  - Before, the toolbar cut E-STOP to "E-S…" and BLACKOUT to "BLACK…" at 1024 px on every tab. It now fits at 1000. Perform fits at 640 px high; it ran past the window's foot.
  - The size check caught three breaks of this change's own, fixed before landing: the safety zone's coordinates, the Shows tab's Sync buttons, and the fit guard pushed below the fold at 1200x800 (the inspector is `dense`).
  - Left cut off below 1366 px: the Shows table's TC start and duration, as before.
  - Kept: `.target-chip`, `.rig-badge`, the timeline's track rows and the status bar's computed styles; `chain-item` and `group-header` keep their drag states over `.row`.
- **Kept as they are, and used as the reference:** the main tabs (`.tab-btn`), the timeline editor, and the dropdowns, menus and sliders (`css/forms.clj`, `css/title_bar.clj`). E-STOP, BLACKOUT and the cue grid's pads also stay.
- Once approved, this replaces what is left of `plans/2026-12-04-tech-debt/01-theme-tokens.md` (§ 8 says why); P1 marks that one Superseded.
- Tier 1 by path (CSS and view styling). It is longer than a brief because § 3 and § 4 are tables.
- Evidence: the UI gallery (41 screens) taken at the commit above with `clj -M:mac-arm:dev:test-ui-headless:ui-gallery`, and a read of all of `css/`. File names in § 2 are gallery screens. Causes marked *unverified* were read, not tried.

## Decisions for the owner

1. **D1 · What does a green button mean?** Today green is Close, New Show, Scan, OK, "I understand", and also "connected" and "running". Close is green in eight dialogs but grey in Quantize.
   - ★ **Green means running or connected, never a button.** The one main action in a window is blue (as in VS Code); Close is grey, because it commits nothing. Costs: the most visible change here.
   - Keep green for main actions, and only make Close grey. Costs: green keeps two meanings.
   - Blocks P2.
2. **D2 · How does a selected row look?** Today there are three ways: solid bright blue (chains, zone groups), a blue tint (Shows, timeline tracks, rekordbox), a blue outline (vibes, laser cards).
   - ★ **The timeline's: a blue tint with a blue bar on the left; cards keep an outline.** Costs: less loud in the chain editors.
   - Solid blue everywhere. Costs: the timeline and Shows change, and a selected row looks like a playing cue.
   - Blocks P3.
3. **D3 · How does a switched-on toggle look?** Today: blue tint (timeline), solid blue (vibes, steps), green (modulator).
   - ★ **The timeline's blue tint with blue text.** Mute stays orange and record stays red, as in Ableton.
   - Solid blue. Costs: the timeline changes.
   - Blocks P2.
4. **D4 · How far does Perform go?** It is sized to read from two metres, with round corners (6 to 18 px) and white outlined buttons found nowhere else.
   - ★ **Keep its sizes and layout; take the shared corners, fills and borders.**
   - Leave Perform alone. Costs: it stays the odd screen out.
   - Blocks P5.

Reply "all ★", or name the ids you'd change.

## 1. Current behaviour

- 16 stylesheets, 2,843 lines in `css/` with its helpers. On top of them, about 200 inline `:style` props in `views/`, and 158 colour literals outside the theme (93 css, 65 views).
- **Twelve button families** do the job of about four (§ 4).
- Corners come in 1, 2, 3, 4, 5, 6, 8, 9, 10, 12 and 18 px. Text comes in 8, 9, 10, 11, 12, 13, 14, 16, 18, 22, 24, 28 and 40 px.

## 2. What clashes, worst first

| # | What you see | Where | Cause |
|---|---|---|---|
| C1 | Text boxes are squashed, the text touching the edge, beside roomy dropdowns; the timeline's own boxes look right | `tab-projectors`, `tab-shows`, `dialog-add-projector-manual`, `dialog-zone-group-editor`, Settings | `:style-class ["text-field"]` replaces JavaFX's `text-input` class, which holds the padding (4 7 4 7). `css/forms.clj:39-42` sets none. The timeline passes both (`timeline/inspector.clj:34`) |
| C2 | Bevelled stock JavaFX buttons | Browser (`file_browser.clj:220`), its header icons (`:130`), + Row (`step_grid.clj:289`, `:293`), × in Reroute (`parameter_controls.clj:293`), Automate (`device_chain.clj:56`), LTC Refresh (`timecode_settings.clj:100`) | Nothing styles `.button`, `.menu-button`, `.toggle-button` or `.split-menu-button`, so a button with no app class gets JavaFX's look |
| C3 | Green everywhere, including Close | every dialog | D1. `dialogs/common.clj:46`, `reroute_editor.clj:61`, `step_grid_editor.clj:84`, `rig_report.clj:232`, `about.clj:57`; grey in `quantize_settings.clj:98` |
| C4 | Rounded, filled tabs right under the VS Code tabs | `tab-vibes`: HIT, ACCENT, FLASH, BACKGROUND | `.vibe-slot` (`css/vibes.clj`), used at `tabs/vibes.clj:217` |
| C5 | Tiny 8 and 9 px toolbars and hints above 12 px rows; dark red Delete | `dialog-cue-chain-editor`, `dialog-effect-chain-editor`, `tab-projectors` | `.chain-toolbar-btn*`, `.chain-hint-text` (`css/list.clj`) |
| C6 | Perform's pills, 12 px corners and white outlines | `tab-perform` | D4. `css/vibes.clj` |
| C7 | Three kinds of selected row | chains, Zone Groups, Vibes, Shows | D2 |
| C8 | Buttons of many heights and two greys in one window: 29 px #505050 beside 17 px #3D3D3D | cue editor, `dialog-step-grid-editor` | `.button-secondary` uses `border`; the others use `bg-interactive` |
| C9 | Two dropdown arrows: a thin chevron on dropdowns, a solid triangle on menu buttons | `dialog-cue-chain-editor` (Color), `tab-vibes`, `tab-projectors` | the chevron is on `.combo-box` only (`css/forms.clj`) |
| C10 | Bevelled split bars, double separator lines, round stock radio buttons | main window, `tab-projectors`, `dialog-rekordbox-import` | unstyled: 2 split panes, 9 separators, 1 radio button |
| C11 | Courier-like numbers beside the clean UI font | timeline readouts, Shows, Add-ons path | `monospace` in some rules, `Consolas, Monaco` in others |
| C12 | Boxes with 4 to 8 px corners, and boxes inside boxes | Settings, cue editor panels | cards styled inline (`settings_card.clj:11`, `timecode_settings.clj:150`), `.dialog-section`, `.panel-*`, `.card` |
| C13 | The streaming light is a tall grey pill, not a dot | toolbar | `toolbar.clj:231` sets a preferred size and no maximum, so it stretches (*unverified*) |
| C14 | Beat boxes and the load meter's track have no fill | toolbar, Perform, laser cards | `css/layout.clj:10` reads `bg-subtle`, which the theme doesn't have, so it is nil |

## 3. The shared look

Every value below already exists in one of the three references.

| Thing | Rule |
|---|---|
| Corners | 2 px for controls, 4 px for cards and pads, round for chips and dots, 0 for tabs and panels |
| Text | 10 hint, 11 label, 12 control and row, 13 body, 16 title. Perform alone adds 18, 22, 28, 40 |
| Heights | 26 px normal (the dropdowns' and the timeline toolbar's), 20 px compact |
| Surfaces | NEW `:bg-panel` #161616, `:bg-raised` #1E1E1E, `:border-panel` #262626, `:border-raised` #2E2E2E, taking in #141414, #151515, #181818, #1C1C1C, #222222 and #2A2A2A |
| Edges | flat: no bevel or gradient; one 1 px line between panels, no box inside a box |
| Blue | selected, focused tab, switched on, the main action (D1–D3) |
| Green / orange / red | running or connected / warning, mute, automation / danger, record, dark controls |
| Numbers | one NEW `:mono-family` token. P1 checks how JavaFX resolves it on each OS |

## 4. Fewer classes

One NEW stylesheet, `laser-show.css.controls`, replaces `css/buttons.clj`. It styles JavaFX's own classes as the base, so a button with no app class already looks right. Variants are added to the base class.

| Kit class | Replaces |
|---|---|
| `.button`, `.menu-button`, `.toggle-button`, `.split-menu-button` (base) | `.button-secondary`, `.transport-btn`, `.step-grid-button`, `.vibe-option`, stock JavaFX |
| `.primary`, `.danger`, `.warning` | `.button-primary`, `.button-danger`, `.button-warning`, `.vibe-add`, `.chain-toolbar-btn-danger` |
| `.compact` | `.btn-sm`, `.bank-item-btn`, `.retrigger-button`, `.chain-toolbar-btn`, `.visual-editor-reset-btn` |
| `.quiet` (no fill until hover) | `.button-icon`, `.button-close`, `.tl-icon-button`, `.group-ungroup-btn` |
| `.toggle-button:selected` | `.tl-toggle`, `.modulator-toggle(-active)`, `.visual-editor-modulator-toggle`/`-active`, `.vibe-option-active`, `.step-grid-button-selected`, `.transport-btn-active` |
| `.tab-btn` | `.vibe-slot(-active)` |
| `.row`, `.row.selected` | `.list-item(-selected)`, `.chain-item`, `.group-header`, `.tl-header-row(-selected)`, `.rk-playlist(-selected)` |
| `.card`, `.card.selected` | `.vibe-card`, `.panel-primary`, `.panel-elevated`, `.dialog-section`, the inline settings and laser cards |
| `.section-title` | `.header-section`, `.tl-section-label`, `.tl-inspector-title`, `.rk-section-label`, `.vibe-section-title`, 4 inline copies of "#808080, 11, bold" |
| `.hint` | `.label-hint`, `.text-description`, `.tl-hint`, `.zone-hint`, `.chain-hint-text`, `.visual-editor-hint` |
| `.chip` + a tone | `.tl-mtc-chip`, `.shows-tc-chip` (the same rules twice), `.rk-chip`, `.output-held-chip`, `.low-fps-chip`, `.rig-badge` |

Rules the build keeps:
- **A variant is a compound selector** (`.button.primary`). cljfx.css writes a map of more than eight rules in hash order (`css/zones.clj:1-6`), so order can't decide a winner.
- **A view keeps the JavaFX class:** `["button" "primary"]`, never `["primary"]`. Dropping it is the cause of C1.
- Drag, drop, disabled and depth states in `css/list.clj` stay, on `.row`.
- Colours that are data (vibes, zone groups, tracks) stay inline.

## 5. Phases

Each phase is a branch `ui-consistency/p<n>`, leaves the app consistent, and deletes what it replaces in the same phase.

| Phase | What | Fixes | Needs |
|---|---|---|---|
| **P1 Base** | `theme.clj`: § 3's tokens, `bg-subtle`. NEW `css/controls.clj` with the base only. `forms.clj`: field padding, radio button, chevron on menu buttons. Split bars and separators. The streaming dot. The guard tests | C1, C2, C9, C10, C11, C13, C14 | – |
| **P2 Buttons** | variants, compact, quiet, toggles, chips; every button site; delete `css/buttons.clj`, moving E-STOP and BLACKOUT unchanged | C3, C5, C8 | P1, D1, D3 |
| **P3 Rows, tabs, panels** | `.row`, `.card`, `.section-title`, `.hint`; the vibe slots become tabs; greys in `timeline.clj`, `shows.clj`, `rekordbox_import.clj` onto tokens | C4, C7, C12 | P2, D2 |
| **P4 Inline styles** | `projectors.clj`, `preview.clj`, `modulator_param_control.clj` and the settings cards onto classes; every settings section through `settings-card/card` | the rest of C12 | P3 |
| **P5 Perform** | `css/vibes.clj` onto the kit, keeping its sizes | C6 | P3, D4 |

P4 and P5 can run side by side. P1 alone fixes the most for the least: mostly CSS, few view edits.

**Other work in the same files:** `projectors-cleanup/ui` (no commits yet) is likely to touch the Projectors tab, and `rare-failure-review/ui` edits `drag_drop_cell.clj` and UI tests. P4's Projectors part waits for the first.

## 6. Tests

- NEW `laser-show.css.control-classes-test/controls-keep-their-javafx-class-test` (P1): a button, menu button, toggle or text field whose `:style-class` drops the JavaFX class fails. A baseline that only shrinks, empty after P2.
- NEW `laser-show.css.inline-style-test/inline-styles-only-shrink-test` (P1): `:style` props per view file against a baseline, as `colour_literals_test` does.
- NEW `laser-show.css.stylesheets-test/no-rule-has-an-empty-value-test` (P1): catches C14's nil colour.
- NEW `laser-show.ui-test.controls-look-test/fields-and-dropdowns-are-one-height-test` (P1, `^:os-specific`).
- Existing: `stylesheets-test`, `colour-literals-test` (lower its counts), and the UI namespace of each screen touched. Tests that name a replaced class change with it: `confirm_test.clj:12-32`, `settings_test.clj:118`, `trigger_editor_test.clj:94-179`, `timeline_editor_test.clj:1006`, `list_test.clj`.
- Each phase takes the gallery before and after and compares every screen; the as-built note lists the ones that changed.
- `docs/CSS_COLOR_SYSTEM.md` gains § 3 and § 4 as the rule for new UI (P1, then each phase).

**Done when:** `css/buttons.clj` is gone, § 4's right-hand column no longer exists, the only inline styles left carry data or a computed size, and the colour baseline has no entry for `timeline.clj`, `shows.clj` or `rekordbox_import.clj`.

## 7. State, events, effects

None change.

## 8. Out of scope / alternatives considered

- **Refactor in place** (rule 12), screen by screen; no view is regenerated.
- **The older token plan** keeps every grey pixel-identical under its own name (about 30). This plan merges them into § 3's surfaces instead, so doing both would tokenise values P3 then deletes.
- **Moving or renaming controls**, new layouts and a light theme.
- **The canvases' colours** (visual editors, safety editor): drawings, not controls. The safety editor's green and red stay.
- **The cue grid's glow:** it marks what is playing and reads from a distance.
