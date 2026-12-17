# UX review 07: Consistency, visual design and accessibility (a heuristic audit)

**Status:** Review (2026-12-03)   **Last verified against:** 426648c2

## 1. Summary

Laser Show has the parts of a design system: a token theme (`css/theme.clj`), one dialog shell (`views/dialogs/common.clj`) and one good text-field model (`commit_field.clj`). But no rule says what a colour, a word or a gesture means, so each tab decides for itself. Red marks an idle stream, a failure, BLACKOUT, the show lock, a group, a vibe and every Delete. Blue marks playing, selected, held, "in this pool" and the Left group (HX-1). The Perform header paints the vibe's own colour behind fixed white and orange text, so on an orange vibe AUDIENCE ALLOWED drops to 1.3:1 (HX-2). The words drift the same way. One setting is Sync on one screen and Follow on the next. Target, Trigger, Control, Stop and Output each mean two or three things, and one laser is a projector, a laser and an output in the Projectors tab's header (HX-3). Four rename gestures disagree about what clicking away does (HX-4). Themed fields, check boxes and buttons show no keyboard focus (HX-5), and nothing on the keyboard reaches the tabs or Stream (HX-6). Most of the fixes are Tier 0 or Tier 1: a state-colour table, a glossary, one editing grammar, a focus ring and a type scale. Together they would make the design language's rules (`designs/01-design-language.md`) true in the app.

## 2. Persona and method

**Persona:** a senior product designer doing a Nielsen-style heuristic evaluation and a design-system audit, as if writing the app's first style guide. They read every screen rather than one journey, and ask one question: is the same thing shown, named and done the same way everywhere?

**Method:**
- **(a) Vocabulary.** I grepped the user-visible strings (`:text "`, `:prompt-text`, `:tooltip`, `str`-built labels) in `src/laser_show/views/**`, the status texts in `subs.clj` and `vibes/library.clj`, and README's tour, then built the glossary in HX-3.
- **(b) Patterns.** I traced rename, commit, cancel, close, confirm, reorder, learn and modality through `inline_edit.clj`, `commit_field.clj`, `list.clj`, `show_table.clj`, `dialogs/common.clj` and every `dialogs/*.clj`, plus `grid_cell.clj`, `vibe_pads.clj`, `rig_strip.clj` and the handlers they dispatch to.
- **(c) Visual.**
  - Read the CSS modules `theme`, `typography`, `buttons`, `components`, `forms`, `layout`, `grid_cells`, `vibes` and `title_bar`.
  - Computed WCAG 2.x contrast from the token hexes (relative luminance; AA is 4.5:1 for text, 3:1 for large text and for UI parts).
  - Simulated deuteranopia on the group palette by hand (Machado 2009, full severity).
  - Counted every font-size declaration in `css/` and `views/`.
- **(d) Layout.** I compared each `small-1280x800/` capture with its `populated/` 1440 × 900 twin, plus the tall `extra/` captures.
- **(e) Keyboard.** I checked every `:focus-traversable` use, the accelerator list (`title_bar.clj`), every `:focused` CSS rule, and the key handlers in `list.clj`, `show_table.clj`, `rig_strip.clj`, `keys.clj` and `key_triggers.clj`.

**Screenshots:** all 62: `first-run/` (13), `populated/` (13), `small-1280x800/` (8), `dialogs/` (14), `menus/` (4) and `extra/` (10).

**Prior work checked:**
- P1–P8 and the shared design language (`plans/2026-11-21-live-performance-ux/designs/00-pain-points.md@5257d6b5`, `01-design-language.md`), and r04 §8's rules.
- 01-views-ui F20, F23 and F24.
- The deleted keyboard plan's D6 (`git show 61577347^:plans/2026-11-13-keyboard-focus-window-lifecycle/03-phase3-key-handling.md`, lines 276-282).
- Reports 01–06 and 08 in this folder. Where one of them already found an instance, I cite its ID. This report adds the app-wide rule the instances break.

## 3. Findings

**HX-1 · Colour has no stable meaning: red, blue and green each mark unrelated states** (High · seen + code · ER-11, LV-16, design language not built)
- **What the user meets:**
  - **Red** marks:
    - an idle stream's pill ("Not streaming", `first-run/grid.png`) and a failing laser's (`extra/grid-with-one-laser-erroring.png`);
    - the NO OUTPUT banner, which has the BLACKOUT banner's style (`perform.clj:29-50`, both `vibe-banner`; `css/vibes.clj:125-131`);
    - BLACKOUT on (`css/vibes.clj:162-163`) and SHOW LOCK on (`:101-102`);
    - the buttons Delete, Remove…, Don't Save, a binding's Remove, Cancel Learning and Hide test pattern (`button-danger`: `vibes.clj:110`, `projectors.clj:619, 746`, `unsaved_confirm.clj:62`, `trigger_bank.clj:69, 176`);
    - the Right group and a vibe in the fifth palette colour (both `#D94A4A`: `routing/rig.clj:107`, `vibes/library.clj:265`);
    - error text.
  - **Blue** marks:
    - a playing cue or an effect cell that's on (`grid_cells.clj:68-70`);
    - the selected cell's border (`:53-55`) and a held cue's dashed border (`:74-77`);
    - a cue in the vibe's pool (`vibe_picker.clj:6`) and a held pad (`css/vibes.clj:159-160`);
    - every selected list row (`components.clj:105-112`), the active tab, the downbeat, links, and the ⚡ binding mark, which disappears on a playing cell (`grid_cells.clj:113-115`);
    - the Left group (`#4A90D9`), each laser's own group (`#4A6FA5`, `routing/rig.clj:112`) and the first vibe.

    Selecting Left on Zone Groups puts a blue dot on a blue row (`populated/zones-left.png`).
  - **Green** marks:
    - the main button of each form and editor: Close, Scan, Show test pattern, and Learn Next Input next to a green Close (`dialogs/trigger-editor.png`);
    - a healthy stream, AUTO on and the transport while it plays;
    - the Center group.
- **Code:** the theme defines four accents by intent (`theme.clj:79-86`: success, info, warning, danger), and no tokens for state: live, degraded, safety, off, selected, playing, held, learning. `buttons.clj:253-254` defines a dark-orange style "for stopping or leaving something (Stop Server, Disconnect, Cancel Learn, Disable Link)". `trigger_bank.clj:176` (Cancel Learning) and `projectors.clj:619` (Hide test pattern) use red instead.
- **Why it matters:** no legend can be written. An operator learns from the idle pill that red is normal, and blue has four meanings on one grid. r04 rule 20 (red for safety, amber for degraded, neutral for info) and the design language ("BLACKOUT is the only red-family control", SHOW LOCK violet, DEGRADED amber) exist only on paper.

**HX-2 · The Perform header puts fixed white and orange text on the vibe's own colour** (High · code + inferred: ratios computed, no capture of a non-blue vibe · new)
- **What the user meets:**
  - Perform paints the header in the current vibe's colour (`perform.clj:110-111`). It shows the name in white 40 px, the tempo and energy in white 18 px, and AUDIENCE ALLOWED and the learn prompt in orange (`css/vibes.clj:36-58, 111-118`).
  - The tour shows only the blue vibe, at 3.3:1 (`populated/perform.png`).
  - The populated project's own Row A and Row B vibes are orange and teal (`populated/vibes.png`); **One per grid row** made them.
- **Computed,** for the eight colours new vibes take in turn (`vibes/library.clj:263-265`):

  | Vibe colour (its place in the palette) | White text: the 40 px bold name needs 3:1, the 18 px line 4.5:1 | AUDIENCE ALLOWED, #FF9800 16 px bold |
  |---|---|---|
  | blue #4A90D9 (1st) | 3.3:1 | 1.6:1 |
  | orange #E67E22 (3rd) | 2.8:1 | **1.3:1** |
  | teal #1ABC9C (4th) | 2.4:1 | 1.1:1 |
  | yellow #F1C40F (6th) | **1.7:1** | 1.3:1 |
  | green #4AD94A (8th) | **1.9:1** | 1.2:1 |
  | purple #9B59B6, red #D94A4A, pink #E91E63 (2nd, 5th, 7th) | 4.7, 4.2 and 4.3:1 | 2.2, 1.9 and 2.0:1 |

  - The name fails even the 3:1 minimum for large text on four of the eight colours; the 18 px line fails on seven.
  - AUDIENCE ALLOWED is below 2.3:1 on every colour.
  - The pads have the same problem: the orange AUDIENCE tag on a held (blue) pad is 1.5:1 (`css/vibes.clj:120-123, 159-160`).
- **Why it matters:**
  - The header is the "where am I" answer from two metres (`perform.clj:2`).
  - AUDIENCE ALLOWED is a safety state (P8, V6).
  - The colour is the user's data, so the text on it has to adapt.

**HX-3 · One word for several things, and several words for one** (High overall; each row Low–Med · seen + code · P7 open; rows also in IN-19, TS-12, RS-10, RS-16, FR-8, FR-10, BL-18)

| On screen | What it means, where | Code |
|---|---|---|
| **Target** | Where a cue draws (the Target chips in the cue editor, its items and the timeline). The trigger editor's "Target: Left / Right" is the *cue* a binding plays, and reads like a routing. | `target_control.clj:202-209`; `cell_trigger_editor.clj:43-45` |
| **Trigger** | 1. The toolbar's override of every cue's mode ("Trigger: Default", no tooltip). 2. One cue's mode ("Trigger: Toggle"). 3. A binding ("⚡ Triggers…", "Learn Trigger…", "Enable keyboard triggers"). The cue editor's footer puts mode and bindings side by side. | `toolbar.clj:69-103`; `common.clj:42-71`; `cue_chain_editor.clj:433-447` |
| **Control** | A role ("CONTROLS", "Learn the five controls (0 of 5)"), and also the physical input ("Right-click to learn a control", "Learn control…", "Clear control"). README calls the roles keys; Perform calls them pads. | `vibes/library.clj:700`; `vibe_pads.clj:94-107, 143` |
| **Stop** | 1. The transport's blackout that holds cues. 2. Stream's "Stop", which closes every stream. 3. The Shows bar's ■, which stops a show. | `toolbar.clj:51-58, 305-315`; `now_playing.clj:184` (ER-12, FR-4) |
| **Output** | 1. A card ("3 outputs · 3 on"). 2. The stream ("Output: Not streaming", "NO OUTPUT: press Stream"). 3. Stop's hold ("OUTPUT OFF · 4 cues held"). 4. Settings' OUTPUT section (add-ons). | `rig_strip.clj:105-114`; `perform.clj:176`; `subs.clj:2929`; `toolbar.clj:252`; `settings.clj:77` |
| **Follow** | 1. The playhead. 2. The global BPM (Tempo's Follow/Lock). 3. The sync source (Off/MTC/CDJ), all in one inspector. | `inspector.clj:308, 328` (TS-12) |
| **Blackout** | 1. The transport's "Stop (blackout)". 2. The BLACKOUT pad. 3. The Intensity tab's Blackout effect. | `toolbar.clj:54`; `title_bar.clj:152`; `animation/effects/intensity.clj:44` |
| One laser | The tab's header says Projectors, "Put your lasers in order" and "3 outputs · 3 on". Elsewhere: "Lane 1 (Left) has no projector", LASERS, "Audience scanning projectors", "Every other projector". | `projectors.clj:872`; `rig_strip.clj:112-114`; `routing/zone_maps.clj:280`; `zones.clj:108`; `state/domains.clj:447`; `safety_editor.clj:273` |
| A show's sync | "Sync · Off/TC/CDJ" in the table, "Sync: Timecode" in its row menu, "Follow · Off/MTC/CDJ" in the inspector, "Timecode: one hour per track / Follow the CDJs" in the import. | `show_table.clj:438, 560-565`; `inspector.clj:196` (TS-12) |
| An effect cell | The tab says Effects, the heading Effects Grid, the menu Edit Effect Chain…, the window "Effects Chain - …", its list CHAIN. Its on switch is labelled **Active**, where the grid's hint says "on or off". On Vibes, **FX set** sits beside **FLASH effects**. | `effect_chain_editor.clj:141, 169, 199`; `vibes.clj:233` |
| Where cues draw | "Groups are where cues draw" (Zone Groups); "zones A, B … that cues draw into" (README); "Zone groups help organize zones into categories" (New Zone Group, stale); "arrange them in zones" (About); "[Left, pinned]" and "pinned to Laser L" (`dialogs/rig-report-on-open.png`). | `zones.clj:426`; `zone_group_editor.clj:109`; `about.clj:30`; `cue_chain_editor.clj:113` |
| The step grid window | "Edit grid…" on a Steps pattern. "Step grid…" on any other, which converts the pattern to Steps as it opens; only the tooltip warns. | `components/zone_pattern_editor.clj:339-360`; `step_grid.clj:247-251` |
| Cell or cue | "Allow audience cells: cues that can reach the crowd…" (one sentence, two words). "Cue Cell C1". The starter cues are "circle" and "horizontal line", beside presets named "Circle" and "Horizontal Line". | `vibes.clj:230`; `cell_trigger_editor.clj:26` |

- **Why it matters:** a style guide starts with its glossary. Today the user translates at each tab boundary, and the worst collisions sit side by side: Target and Trigger in one dialog footer, two Stops in one toolbar.

**HX-4 · Four ways to rename, with opposite rules for clicking away** (Med · code + seen · FR-9, BL-8, BL-17 and IN-11 are single instances; the cross-app rule is new)

| Where | Start | Applies on | Click away | Code |
|---|---|---|---|---|
| A cue's, effect cell's or show's name (window header) | double-click the bold title; nothing says it's editable | Enter | **discards** | `inline_edit.clj:22-50, 72-89` |
| Chain rows (presets, effects, calibration) | double-click | Enter | **discards** | `list.clj:401-426`; F2 is promised (`:15`) but not handled (`:842-866`) |
| Shows table cells | F2 or a slow second click | Enter, Tab | **applies** | `show_table.clj:232-296, 596` |
| Vibe, map and projector names, zone labels, BPM, safety limits | always a field | Enter | **applies**; a refused edit springs back | `commit_field.clj:57-97` |
| MIDI channel filter | always a field | Enter only | **discards** | `midi_settings.clj:161-171` (IN-11) |
| A zone group | Edit… opens a dialog | Save Changes | not applicable | `zones.clj:368-379`; `zone_group_editor.clj:150-169` |

- **The same split runs through other gestures:**
  - **Reordering:**
    - Projector cards take a drag, ◀ ▶, or Alt+←/→ (`rig_strip.clj:587-600`).
    - Vibes take ↑ ↓ buttons only (`vibes.clj:90-101`).
    - Chain rows take a drag only (BL-17).
  - **Learn's feedback:**
    - Perform's header says "Press the key for HIT" (`perform.clj:142-147`).
    - The trigger editor says "Waiting for input..." (`trigger_bank.clj:170-172`).
    - The grid shows only an 8-px LEARN (`grid_cells.clj:108-111`; `extra/grid-learn-in-progress.png`).
    - Nothing says that Esc cancels, or that it also stops the show (IN-2, LV-12).
- **Why it matters:** muscle memory learned on one tab destroys work on the next. Clicking away keeps a new vibe name on the Vibes tab and throws away a new cue name in the cue editor.

**HX-5 · Keyboard focus is invisible on text fields, check boxes and themed buttons** (Med · code + seen for the combo rings; the missing rings inferred from the CSS cascade, see §7 · new)
- **What the user meets:** pressing Tab in Settings, in the Projectors inspector or in any dialog moves a focus that can't be seen. Only combo boxes keep JavaFX's ring: Type in `dialogs/add-projector-manual.png`, Behavior in `dialogs/trigger-editor.png`.
- **Code:**
  - Two mechanisms remove the ring, and the theme adds none back:
    - **The theme paints over it.** `css/forms.clj:21-30` sets `-fx-background-color` on every `.text-field`, and `:74-83` on every `.check-box > .box`. A scene stylesheet outranks Modena's `:focused` rules whatever their specificity (JavaFX's precedence: user agent, then code, then scene).
    - **`:style-class` drops the class Modena keys on.** cljfx sets the list with `setAll` (`cljfx/mutator.clj:61-72`, 1.10.6). So `"button-primary"` alone drops `"button"`, and `["text-field-dark"]` (every commit field, `commit_field.clj:68`) drops `"text-field"` and `"text-input"`. The classes in `css/buttons.clj` define `:hover`, `:pressed` and `:disabled`, but no `:focused`.
  - All of `css/` holds three `:focused` rules: the step grid (`css/zones.clj:281`), menu items (`css/title_bar.clj:81`) and the Shows search (`css/shows.clj:22`).
- **Why it matters:** it fails WCAG 2.4.7 (Focus Visible). Anyone who fills in Add Projector or the safety limits from the keyboard types into a field they can't see.

**HX-6 · Nothing on the keyboard reaches a tab, Stream or a grid cell** (Med · code · D6 A decided; BL-17, IN-13)
- **Code:**
  - D6 A made the tab buttons and toolbar mouse-only (`tabs.clj:39-41`; `toolbar.clj:31-34, 96, 154, 222, 312`). Its stated cost was "No Tab-key navigation across the toolbar and tab bar".
  - Nothing took their place. None of the menus' 16 accelerators (`title_bar.clj:67-227`) selects a tab or starts Stream, and Stream is dispatched only from the toolbar button (`toolbar.clj:313-315`).
  - Grid and effect cells are plain StackPanes that never take focus (`grid_cell.clj:147-179`). Edit → Copy, Paste and Clear Cell act on "the selected cell", and only a click, which also plays or stops the cue, selects one (BL-17).
- **The Shows table shows the model works:** Enter plays, F2 renames, ⌘E opens, Delete deletes and Space pauses (`show_table.clj:581-598`). But no menu, tooltip or hint names those keys.
- **Why it matters:**
  - No tab can be reached from another by keyboard, which shuts out anyone who can't use a mouse and a performer whose hands are on a laptop.
  - D6 traded Tab navigation for a global Space. Menu accelerators don't take the focus, so they could fill the gap within D6.

**HX-7 · Small type and grey-on-grey** (Med · code + seen · BL-18, 01 F23)
- **The scale:**
  - The 254 font-size declarations in `css/` and `views/` use 14 sizes: 8 px ×7, 9 ×15, 10 ×67, 11 ×81, 12 ×38, 13 ×10, 14 ×9, 15 ×1, 16 ×17, 18 ×5, then 22, 24, 28 and 40 once each.
  - 89 of them (35 %) are 10 px or less.
  - 8 px carries meaning: the grid's LEARN (`grid_cells.clj:108-111`), the picker's role and "audience" tags (`css/vibes.clj:320-326`), and the chains' shortcut hints (`css/list.clj:67-70`; `css/cue_chain_editor.clj:109-113`).
- **Contrast** (WCAG 2.x, from the theme's hexes):

  | Text | Background | Ratio | Where |
  |---|---|---|---|
  | `text-muted` #808080 | `bg-primary` #121212 | 4.7:1, at 10 px italic | every `.label-hint` (`typography.clj:34-37`) |
  | #808080 | row or button #3D3D3D | 2.8:1 | hints on cards and rows |
  | `.text-count` #606060 | row #3D3D3D | **1.7:1** | how many lasers each zone group reaches (`zones.clj:63-66`; `typography.clj:74-76`) |
  | #606060 | selected row #4992db | 1.9:1 | the same count ("2" on Left, `populated/zones-left.png`) |
  | `.label-hint` "built-in" | selected row | **1.2:1** | `zone_maps_panel.clj:85` (`populated/zones.png`) |
  | `text-secondary` #B0B0B0 | held pad #4992db | **1.5:1** | "Right-click to learn a control" (`populated/perform-hit-held.png`; `css/vibes.clj:181-184`) |
  | white | green #3D8B40 | 4.2:1 | every primary button, 11–13 px |
  | white | blue #4992db | 3.3:1 | selected rows, playing cells |
  | white 16 px bold | red #fd3636 | 3.6:1 | SHOW LOCK on (`css/vibes.clj:89-102`) |
  | disabled #606060 | #404040 | 1.6:1 | Add Projector, Create Group, Apply (`buttons.clj:199-283`) |
- **Why it matters:**
  - r04 rule 3 asks for legibility at two metres, and WCAG 1.4.3 sets the text minimum.
  - The 1.7:1 count is the number that says whether Crowd Scanning reaches 0 lasers or 2.

**HX-8 · Colour alone, in hues that collide** (Med · code + inferred: simulated by hand · design language and r04 rule 5, not built)
- **What collides:**
  - The group colours are `routing/rig.clj:102-112`, plus Crowd Scanning's `#E67E22` (`state/domains.clj:448`).
  - Under deuteranopia (Machado 2009 at full severity), Right `#D94A4A`, Crowd Scanning `#E67E22`, Center `#4AD94A` and Odd `#F1C40F` become about `#948746`, `#B6A221`, `#CCBA57` and `#E7CE24`. That's four olive-to-mustard dots that differ only in lightness, and one of them is the audience group.
  - Left `#4A90D9`, each laser's `#4A6FA5` and the selection `#4992db` are three blues for everyone.
- **Where colour is the only cue:**
  - The Vibes picker's "also in vibe X" dots are 7 × 7 px, mouse-transparent and have no tooltip (`vibe_picker.clj:26-30, 38-56`; `populated/vibes.png`).
  - The vibe palette reuses the group palette (`vibes/library.clj:265`; `zone_group_editor.clj:17-28`). So the Row C chip, the Right pane and BLACKOUT-on are one red.
- **Done well:** the preview headers, the group matrix and the group list name each colour.

**HX-9 · Disabled controls rarely say why** (Med · seen + code · IN-17; design language rule 7, r04 rule 17)
- **The greyed controls, none with a reason:**
  - Use now (`zone_maps_panel.clj:252-257`). Its tooltip can't show on a disabled button, as `projectors.clj:577-578` itself notes.
  - Add Projector (`add_projector_manual.clj:149-151`) and Create Group (`zone_group_editor.clj:159`).
  - Apply and Copy offset list (`rekordbox_import.clj:269-271, 294-296`).
  - Add master intensity (`vibe_controls.clj:146-158`).
  - Enable Link (`link_settings.clj:189-190`) and Disconnect All (`midi_settings.clj:196-198`).
  - The Identify buttons (IN-17).

  Seen in `first-run/vibes.png`, `first-run/settings.png`, `dialogs/add-projector-manual.png`, `dialogs/zone-group-editor-new.png`, `dialogs/rekordbox-import.png` and `populated/zones.png`.
- **The app already does it right in two places:** TEST PATTERN's one-line notes (`projectors.clj:590-604`), and Middle laser's "Used with 3, 5, 7… lasers" (`extra/projectors-laser-error.png`).

**HX-10 · Deletes: four ask, five don't, and the red means different things** (Med · code · ER-13, RS-15)
- **Which deletes ask:**
  - Asking: Remove projector, Delete zone group, Delete map (its docstring says "as every delete asks", `zone_maps.clj:182-195`), Delete show.
  - Not asking: Delete vibe (`vibes.clj:108-113`), Clear Cell (the menus, and the Delete key at `title_bar.clj:141-144`), the chain list's Delete (`list.clj:815-819`), a binding's Remove (`trigger_bank.clj:66-70`), an OSC mapping's ✕ (`osc_settings.clj:83-86`).
  - Of these, Delete vibe, Clear Cell and every confirmed one are undoable (`history.clj:246, 274, 280, 306, 316, 346`).
- **How they look:**
  - Red: Delete (vibe), Remove (binding), Delete… (group), Delete (map), Remove… (projector).
  - Grey: Remove in the zone-pattern window, which also takes something away (`dialogs/zone_pattern_editor.clj:62-71`).
  - A plain menu item: Clear Cell.
  - Red is also used for Cancel Learning and Hide test pattern, which stop something rather than destroy it.
- **Why it matters:**
  - Neither the look nor the question tells the user which deletes are final.
  - r04 rule 21 asks for undo, not confirmation, for reversible edits.

**HX-11 · What 1280 × 800 cuts** (Med · seen · RS-10, IN-20, TS-14, LV-15, ER-5)

| Screen | What gets cut | Seen in | Code · prior |
|---|---|---|---|
| Projectors: the group matrix | At 1440 it shows 4½ rows (Odd cut, Even below); at 1280 it's gone, leaving only the cards | `populated/projectors.png`; `small-1280x800/projectors.png` | RS-10; P4 open |
| Projectors: the inspector | Copy to… and Mirror to… still show at 1280 with three cards, but fall below the fold once a fourth card makes the strip taller | `small-1280x800/projectors.png`; `extra/projectors-laser-error.png` | `projectors.clj:779-784` |
| Vibes: the left column | MORPH half hidden; Add master intensity and Add Morph below the fold | `small-1280x800/vibes.png` vs `populated/vibes.png` | IN-20 |
| Status bar | "Output: 60.1–60.2 …", and an open failure's notice cut to "Could no…" (a dev build, with frame times) | `small-1280x800/projectors-selected.png`; `extra/open-broken-project.png` | `status_bar.clj:77-83` vs `:114-117`; ER-5 |
| Shows: TC start | "00:0. . ." even at 1440 | `populated/shows-with-two.png` | TS-14 |
| Preview pane picker | Pushes the panes down, and the last group (Graphics) doesn't show | `extra/preview-pane-target-picker-inline.png` | `preview.clj:406-409` (shifted 22 px, closes on mouse exit); LV-15 |
| The default window (1200 × 800) | "horizontal line" touches its cell's edges | `first-run/grid.png` | `root.clj:272-273` |

- **What holds up:** Grid, Effects, Perform (the vibe chips wrap and the pads shrink), Shows, Zone Groups and Settings.

**HX-12 · Labels follow no house style** (Low · code + seen · IN-19, BL-18)
- **Casing:** Title Case and sentence case appear on one screen.
  - Settings: "Connect Carabiner", "Auto-Connect" and "Disconnect All" sit beside "Install add-on…", "Open add-ons folder" and "Identify MIDI input".
  - Elsewhere: "New vibe" and "Learn all" against "+ New Show", "Learn Next Input" and "Clear All Triggers".
  - Menus: the menu bar is in Title Case, the pad menus in sentence case ("Learn control…", "Cancel learning").
- **Ellipses:**
  - The view strings use "..." at least 17 times and "…" at least 20 times, mixed even within the File menu ("Open...", "Save As..." beside "Import from rekordbox…", `title_bar.clj:71, 84, 92`).
  - "Learn Trigger..." opens no window (IN-19).
- **Making something new:** a green icon-only "+" (Zone Groups, `zones.clj:94-99`), a green "+ New Show", a green "New vibe", a grey "New map", a "New" that makes an empty group (`list.clj:683-686`), and "Create Cue", which exists only in a menu.
- **Names for one dialog:** the button says Add Manual..., the window's title Add Projector, its heading Add Projector Manually, and its button Add Projector (`rig_strip.clj:133`; `add_projector_manual.clj:99, 149, 172`).
- **Separators in window titles:** "Cue Chain Editor - …" (`common.clj:31`), but "Triggers — …" (`cell_trigger_editor.clj:90`) and "Zone Pattern — …".
- **Spelling:** "Colour" in the timeline's track menu (`timeline/header.clj:66`), "Color" everywhere else.
- **Section headings:** five ways of drawing one: `header-section`, `vibe-section-title`, `zone-maps-section-title`, `tl-section-label`, and inline styles (`projectors.clj:611, 733`). So TEST PATTERN and VIBES differ in grey, size and weight.

**HX-13 · The menus disagree with each other** (Low · seen + code · BL-18)
- **Shortcut display:** context menus write the shortcut into the label ("Copy Cue (⌘C)", `grid_cell.clj:325-328, 490-493`). The menu bar right-aligns its accelerators (`menus/grid-cell-filled.png` vs `first-run/menu-edit.png`).
- **Item order:** Clear Cell comes after Edit Cue… on a cue cell but last on an effect cell (`grid_cell.clj:334-337` vs `:527-530`). An empty effect cell offers Copy and Clear (BL-18).
- **Edit:** Copy and Paste, but no Cut, although the lists take ⌘X (`title_bar.clj:128-137`; `list.clj:851-852`).
- **Transport and View:** Transport has Play and Retrigger but no Stream (`title_bar.clj:146-169`). Show Preview sits on ⌘P, which is Print on macOS.

**HX-14 · The theme breaks its own rules** (Low · code · 01 F23 and F24, ER-16)
- **Missing token:** `bg-subtle` is destructured but never defined (`css/layout.clj:18, 93, 120`; `theme.clj:59-86`), so the beat squares and the load-meter track have no fill.
- **Hex literals:**
  - `docs/CSS_COLOR_SYSTEM.md:14` promises "No hardcoded hex values - All CSS modules use theme references".
  - But `css/` holds raw hexes: `buttons.clj:200-283` (`#404040`, `#606060`, `#663333`, `#1976D2`), `typography.clj:35, 75`, `components.clj:45, 60, 63` and `forms.clj:78, 83`.
  - The views hold about 176 hex or `white` literals. 01 F23 counted about 220, so it's still open.
- **Why it matters:** this is how HX-1 and HX-7 happened. A shade that isn't a token is one nobody checks.

## 4. What works well (keep these)

- **Status in words beside its colour:** "Streaming to 3 of 4 · 1 error", "· now" and "· next" on the vibe chips, and "OUTPUT OFF · 4 cues held" (dark on amber, 8.7:1).
- **Undo names the edit:** for example "Undo Delete Vibe" (`title_bar.clj:110-113`, `history.clj:246-356`).
- **One dialog shell with one footer grammar** (`common.clj:116-151`):
  - Live editors end with Close at the right.
  - Forms end with Cancel and a verb (Add Projector, Create Group, Apply).
  - The unsaved-changes question names its action and makes Save the default.
- **Empty states that teach:**
  - "No shows yet. + New Show, or New Show from Cue in the cue editor."
  - "No lasers yet: Scan finds them, or add one with Add Manual..."
  - "None yet: + makes one" (`zones.clj:112-114`).
- **Reasons for disabled controls where it matters most:** TEST PATTERN's notes (`projectors.clj:590-604`).
- **Built-ins marked the same way everywhere:** a lock on automatic groups (`zones.clj:57-60`), "built-in" on maps, and "Automatic: can't be renamed or deleted."
- **Zone Groups explains itself:** each group gets one sentence and a link to the Projectors tab (`zones.clj:120-149`).
- **The commit field** (`commit_field.clj`), the model for HX-4:
  - Enter or clicking away applies.
  - An edit the show lock refuses springs back.
  - ⌘Z in the field is the app's own Undo.
- **Keyboard models to extend:**
  - The Shows table.
  - The rig strip: ←/→, and Alt+←/→ with tooltips that name them (`rig_strip.clj:587-600`).
- **Status-bar items keep their labels:** only the value marked to shrink gives way, and its tooltip has all of it (`status_bar.clj:20-50`).

## 5. Features that most need a better UX

**1. A state-colour language** (HX-1, HX-2, HX-8, the colours in HX-10)
- **Problem:** colours are chosen per component, so red, blue and green each mean several things, and user-chosen colours sit behind fixed text. The operator can't read the state of the show from colour, and two safety labels can vanish.
- **Sketch:**
  - Add one table of state tokens to `theme.clj`:
    - live/healthy: green;
    - degraded: amber;
    - BLACKOUT, safety and errors: red only;
    - off: neutral grey;
    - selected: a white outline;
    - on/playing: a fill with a ▶ glyph;
    - held: dashed;
    - learning: an amber ring plus words.
  - Pick text on any user colour by luminance (**NEW** `colors/readable-on`).
  - Move the automatic groups and the default vibe palette to Okabe–Ito, and give every coloured dot a second cue (a letter or a shape).
  - On screen:
    - The idle pill turns grey, NO OUTPUT turns amber and SHOW LOCK violet.
    - Perform shows the vibe's colour as a band beside the name, not behind it.
- **Size:** M.
- **Tier:** 1.
  - It's CSS, views and two display constants (`routing/rig.clj:102-112`, `vibes/library.clj:265`).
  - No saved file stores the automatic groups' colours: they're derived. Saved vibe and group colours stay as they are.
  - A brief is still worth having: 30+ files follow one table, and the Perform states need the owner's colours. It doesn't change the safety stage.
- **Related:** design language §Roles and colours and §Status band; design A step 1.

**2. One glossary, applied** (HX-3, HX-12)
- **Problem:** the same thing has three names, and three things share one name, sometimes in a single dialog footer. Every tab boundary costs a translation, and the README and the screens disagree.
- **Sketch:**
  - Write `docs/GLOSSARY.md` (**NEW**): about 25 terms, each with its banned synonyms.
  - Then a rename pass, for example:
    - "laser" on screen ("projector" only where the type of device matters);
    - "Sync: Off · Timecode · CDJs" everywhere;
    - "Blackout" for the transport's Stop, and "Stop output" for Stream;
    - "Target" only for routing; the trigger editor says "Plays:";
    - one name for a learned input, and one for Learn and Clear;
    - sentence case, and "…" only on what opens a window.
- **Size:** M.
- **Tier:** 1. Labels alone would be Tier 0, but the TestFX tests assert many of these texts, README and docs must move with them, and the owner picks the words.
- **Related:** P7, IN-19, TS-12, RS-16.

**3. One editing grammar** (HX-4, HX-9, HX-10)
- **Problem:** renaming, deleting and greyed-out controls behave differently on each tab, and in two places clicking away throws work away. Some deletes ask and others don't, and the user can't tell which are final.
- **Sketch:**
  - Every name edits like the commit field: Enter or clicking away applies, Esc reverts.
  - F2 renames whatever is selected (a cell, a row, a show, a vibe, a group, a map), and every context menu has Rename….
  - A delete that undo can reverse doesn't ask. It posts "Deleted Row C · Undo" through the existing notice (`status_bar.clj:61-84`).
  - A delete that moves references (a projector, a group) asks, and names what moves.
  - Red is only for destroying, amber for stopping or leaving.
  - Every disabled control carries TEST PATTERN's one-line reason.
- **Size:** M.
- **Tier:** 1. Views plus one notice; no saved files.
- **Related:** FR-9, BL-8, BL-17, ER-13, IN-17.

**4. Keyboard and focus** (HX-5, HX-6, HX-13)
- **Problem:** the keyboard reaches only some tabs and controls, and where it does reach, the focus can't be seen. The keys that do exist (Shows, lists, the rig strip) are written down nowhere.
- **Sketch:**
  - A focus token: a 2-px accent ring, from `-fx-focus-color` set in `.root`, with `:focused` rules for `.text-field`, `.check-box` and every button class.
  - View → one item per tab on ⌘1…⌘8. These are menu accelerators, so D6's mouse-only buttons stay as they are.
  - Transport → Stream On/Off, with a shortcut.
  - Arrow keys on the grid once a cell has the focus (Enter plays, F2 renames, Delete clears).
  - Help → Keyboard Shortcuts, listing the Shows, list, step-grid and rig keys.
- **Size:** M.
- **Tier:** 1. It's keyboard behaviour that needs named TestFX tests, and D6 is kept.
- **Related:** D6 A, BL-17, IN-13.

**5. A type and contrast scale** (HX-7, HX-14)
- **Problem:** 14 sizes, a third of them 10 px or less, and greys that fall to 1.2–1.9:1 on the rows they sit on. Nothing stops a new grey slipping in.
- **Sketch:**
  - Five sizes: 10 for hints, 12 for body, 14 for labels and section heads, 18 for titles, 24 and up for live screens. No 8–9 px text.
  - Text tokens per surface (`text-on-accent`, `text-muted-on-row`), each at least 4.5:1.
  - A theme test that computes the WCAG ratio of every text and background pair the CSS uses.
  - Define `bg-subtle`, and turn `css/`'s raw hexes into tokens.
- **Size:** S–M.
- **Tier:** 0. CSS only, plus a new test.
- **Related:** 01 F23 and F24, BL-18.

## 6. Quick wins (Tier 0)

- **Grey pill for "Not streaming".** Give `:stopped` a neutral class and keep red for `:error` (`toolbar.clj:240-243`). ER-11.
- **Readable zone-group counts.** `.text-count` to `text-secondary` (`typography.clj:74-76`), and white on selected rows (`zones.clj:63-66`).
- **Hints on selected rows.** `.list-item-selected .label-hint` to `text-primary` (`components.clj:105-112`); this fixes "built-in" (`zone_maps_panel.clj:85`).
- **The held pad's hint.** Make it `text-primary` (`css/vibes.clj:159-160, 181-184`).
- **Perform header text.** Black or white by the vibe colour's luminance, and AUDIENCE ALLOWED as a light-on-dark chip (`perform.clj:110-131`; `css/vibes.clj:36-49, 111-123`).
- **`bg-subtle`.** Define it (`theme.clj:59-86`), or use `bg-interactive` (`css/layout.clj:93, 120`).
- **New Zone Group's line.** "A group is a set of lasers that cues can draw on." (`zone_group_editor.clj:109`). RS-10.
- **Trigger editor's "Target:".** Change it to "Plays:" (`cell_trigger_editor.clj:44`). IN-19.
- **"Learn Trigger...".** Drop the ellipsis (`grid_cell.clj:354, 511`). IN-19.
- **The effect editor's names.** Window title "Effect Chain Editor - …" (`effect_chain_editor.clj:199`), list heading "EFFECT CHAIN" (`:141`), and the switch "On" instead of "Active" (`:169`).
- **The chain toolbar's New.** Call it "New group" (`list.clj:683`).
- **"Remove...".** Call it "Remove laser…" (`projectors.clj:745`). RS-15.
- **Stop-style buttons.** Cancel Learning and Hide test pattern take `button-warning`, as `buttons.clj:253-254` says (`trigger_bank.clj:176`; `projectors.clj:619`).
- **The notice.** Give it a minimum width so it isn't the first thing to shrink (`status_bar.clj:77-83`). ER-5.
- **Ellipses.** Use "…" throughout (`title_bar.clj:71, 84, 233`; `rig_strip.clj:133`; `grid_cell.clj:332, 365, 497, 521`; `zones.clj:370, 376`; `cue_chain_editor.clj:438`; `effect_chain_editor.clj:174`).
- **Spelling.** "Colour" to "Color" (`visual_editors/timeline/header.clj:66`).
- **F2 in lists.** Handle it, or fix the docstring that promises it (`list.clj:15` vs `:842-866`). BL-17.
- **The toolbar's Trigger combo.** Add a tooltip: "Default: each cue's own mode. Toggle or Retrigger: every cue" (`toolbar.clj:92-103`). FR-10.
- **"Step grid…" on a pattern of another style.** Call it "Convert to steps…" (`components/zone_pattern_editor.clj:355`).

## 7. Screens not captured

- **Keyboard focus** on a text field, a check box and a green button, to confirm HX-5. Projectors → Add Manual… → press Tab twice; then Settings → OSC Port field → Tab.
- **Perform with an orange, teal or yellow vibe** and Allow audience cells ticked (HX-2). Vibes → Row A → tick Allow audience cells → Perform → tap VIBE until Row A is current.
- **Perform's reds side by side** (HX-1): BLACKOUT on, SHOW LOCK on, and the NO OUTPUT banner (press HIT with Stream off).
- **Tooltips:** the toolbar's Trigger combo and Link button, Use now (disabled), and the picker's vibe dots.
- **The Vibes tab label with lint errors** ("Vibes (2)", `subs/vibes-tab-label`).
- **A confirm dialog** (Delete show, Remove projector), for button order and the default button.
- **The Target chip's menu** in the cue editor, and the timeline's track context menu ("Colour").
- **A release build's status bar** at 1280 × 800, without the dev frame times, to see whether "Could no…" still happens.
- **8–9 px text on Windows** at 100 % and 125 % scaling.
- **A deuteranopia simulation** of `extra/projectors-selected-full-inspector.png` (the group matrix) and of the Zone Groups list.

## 8. Questions for the owner

1. **Which words win?** Laser or projector on screen; Sync or Follow; FX or effects; control, key or pad for the five roles; binding, trigger or control for a learned input.
2. **What should green mean?** Keep it as "the main button" (Close, Scan, Show test pattern), or keep it only for "live and healthy" and give the main button a neutral look?
3. **May the automatic groups and the default vibe palette move to Okabe–Ito colours?** Saved group and vibe colours stay; only the defaults change.
4. **Keyboard:** menu accelerators for the tabs (⌘1–⌘8) and for Stream keep D6 A's rule, since the buttons stay mouse-only. Yes?
5. **Contrast target:** is AA (4.5:1) the goal everywhere, or only on Perform and the toolbar?
6. **Deletes:** undo plus a "Deleted … · Undo" notice for anything undoable, with a question only when references move? Or keep asking for shows and maps?
