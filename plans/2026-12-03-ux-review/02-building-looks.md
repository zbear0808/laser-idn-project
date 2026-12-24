# UX review 02: Building looks (cues, effects and modulation)
**Status:** Review (2026-12-03)   **Last verified against:** 426648c2

Paths are under `src/laser_show/` unless they start with `debug-output/`, `plans/`, `resources/` or `test/`. Screenshots are under `plans/2026-12-03-ux-review/screens/@3feab830`.

## 1. Summary

Building one look works: a single non-modal editor follows whichever cell you double-click, a click in the bank adds an item and selects it, every effect parameter can follow a modulator, the clipboard carries items between cues, effect cells and projectors, and every step undoes by name. Building a festival library doesn't: the grid holds 32 cues with no pages, there's no Duplicate, and dropping a cue on a filled cell replaces it. Rae also edits blind: the editor has no preview or play button, and the double-click that opens a cue first plays or stops it. Nothing shows what a modulator or keyframe is doing, and ticking keyframes' **Enable** silently switches the effect's modulators off for good (on the Master cell, it disconnects fader 1). The features that most need work are the cue library at scale, auditioning inside the editor, and modulation you can see and shape.

## 2. Persona and method

**Rae** is a show programmer. The week before a festival set she builds 30–60 cues and a dozen effect cells. She works fast with mouse and keyboard, knows what she wants to see, and hates waiting on windows. She makes variations by the dozen and names everything.

**Journeys walked, and what they cost today.** Clicks are counted along the code paths cited in §3.

| Journey | Steps today | Cost |
|---|---|---|
| (a) A two-shape cue, one shape left and one right, spun as a group | double-click an empty cell; Circle; Star (it lands *above* Circle, BL-15); for each item: select it, open the Target chip, pick; click, ⌘-click, ⌘G; Rotation | 1 double-click + 12 clicks |
| (b) A sine on rotation, ±20° every 2 beats | double-click the cell (it starts or stops, BL-2); Rotation; **∿ Modulate**; type Min, Max, Period | 1 double-click + 5 clicks + 3 typed numbers; then play the cue to see it |
| (c) Duplicate, recolour and rename a one-item cue | right-click → Copy Cue; right-click → Paste Cue; double-click; colour picker (2); double-click the title; type; Enter; Close | ≈ 9 actions in 2 windows; a two-item cue adds 3 |
| (c) Copy two items from cue A to cue B | click, ⌘-click, ⌘C; double-click B on the grid; click a row; ⌘V | 6, smooth |
| (d) A new effect cell, and see it | double-click an empty cell; an effect; ∿; 3 numbers; tick **Active** | then it changes every playing cue on every laser |
| (e) The 33rd cue | (nowhere to put it) | not possible (BL-1) |
| (f) See the cue being edited | go to the main window, click the cell, find the preview behind the editor | 1 click and window juggling; it plays on the lasers |

**Screenshots, all looked at:**
- `dialogs/cue-chain-editor.png` and `dialogs/cue-chain-editor-effects.png` (1300 × 860)
- `dialogs/effect-chain-editor-master.png` and `dialogs/effect-chain-editor-zone-chase.png` (1200 × 860)
- `populated/grid.png` and `populated/effects.png` (1440 × 900), and the same two in `small-1280x800/`
- `first-run/effects.png` and `first-run/menu-edit.png`
- all four `menus/*.png`
- for comparison, `dialogs/timeline-editor.png` and `extra/vibes-full.png`

At 1280 × 800 the grid cells shrink from about 104 px to 88 px and "horizontal line" wraps, but nothing is cut. The editors were captured only at 1300 × 860 and 1200 × 860 (see §7).

**Code read:**
- the editor windows: `views/dialogs/{cue_chain_editor,effect_chain_editor,common}.clj`
- the editors' parts in `views/components/`: `list`, `list_dnd`, `preset_bank`, `effect_bank`, `tabbed_bank`, `parameter_controls`, `modulator_param_control`, `effect_param_ui`, `effect_parameter_editor`, `preset_param_editor`, `transform_advanced`, `target_control`, `inline_edit`, `zone_pattern_editor`, `clock_view`
- the grid: `grid_tab`, `grid_cell`, `drag_drop_cell`, `views/tabs/{grid,effects}.clj`, `css/{grid_cells,list}.clj`
- `visual_editors/{custom_param_renderers,keyframe_modulator_panel,keyframe_timeline}.clj`
- handlers in `events/handlers/`: `cue_chain`, `chain/`, `effects`, `modulator`, `keyframe`, `list`, `grid`, `menu`, `history`
- `vibes/{refs,faders}.clj`, `state/{clipboard,domains}.clj`, `animation/{presets,modulators,modulator_defs,modulator_registry,time}.clj`, `services/frame_service.clj`, `resources/effect-presets/`

**Prior work, checked against the code today:**
- **Fixed since the reviews:**
  - 01 F3: a right-click keeps a multi-selection (`events/handlers/list.clj:93-102`).
  - 01 F7: no clipboard read during render; views use `subs/can-paste?` (`views/components/list.clj:729-732`).
  - 01 F12: the editors subscribe to their own cell only (`subs.clj:245-249,409-413`).
  - 01 F21: parameters show in their defined order (`views/components/parameter_controls.clj:48-59`).
  - 03 #1 and #2: once mode and seconds now work (`animation/time.clj:135-169,203-210`).
  - 03 #3: Random varies (SplitMix, `animation/modulator_evaluators.clj:152-168`).
  - 03 #4: Decay reads its settings (`:136-140`).
  - 03 #5: Blackout reads `:enabled` (`animation/effects/intensity.clj:36-47`).
  - 03 #8: the internal modulator is hidden (`views/components/modulator_param_control.clj:75-86`).
- **Still open:**
  - 01 F23: hex colours remain in `modulator_param_control.clj`, e.g. `:163,215,544,586`.
  - 03 #20: the effect presets have no loader (BL-19).
  - 03 #23: a preset's own parameters can't be modulated (BL-9).
  - P3 (what reacts to what) bears on BL-11; P6 (the screen must tell the truth) on BL-3; P7 (too many words) on BL-18.

## 3. Findings

**BL-1 · The cue grid stops at 32 cues: no pages, no banks, no way to grow it** (Critical · seen + code · new)
- **Meets:** an 8 × 4 grid at both sizes (`populated/grid.png`, `small-1280x800/grid.png`). A new project fills row A with the starter shapes, so 24 cells are free. There's no place for a 33rd cue.
- **Code:** the grid draws `subs/grid-size` (`views/components/grid_tab.clj:108-128`, `subs.clj:84-85`, `state/extractors.clj:127-128`). That is `[:grid :size]`, default `[8 4]` (`state/domains.clj:27-28,155`), and nothing writes it. Its only readers are `vibes/reactions.clj:179`, `events/handlers/vibes.clj:251` and the undo restore (`state/history.clj:386`). Nothing reads `[:config :grid]` (`state/domains.clj:289`).
- **Why it matters:** the library is the week's whole job. Shows can hold more looks, but they play only from the Shows tab, never from a cell, a key or a vibe. BEYOND has up to 250 pages of cues, filtered by category (`plans/2026-11-21-live-performance-ux/research/01-laser-and-lighting-software.md@5257d6b5:14-17`).

**BL-2 · Double-clicking a cue to edit it plays or stops it first** (High · code, traced, not run · new)
- **Meets:** the hint reads "Click: play or stop · Double-click or right-click: edit" (`views/tabs/grid.clj:34`; the Effects tab's at `views/tabs/effects.clj:25`). A double-click arrives as a click with a second click after it.
- **Code:** `generic-grid-cell` handles the first click (count 1) as a press, `:grid/trigger-cell` (`views/components/grid_cell.clj:177-179`). The press starts or stops the cue by its trigger mode (`events/handlers/grid.clj:91-120`). Only the second click (count 2) opens the editor (`grid_cell.clj:161-164`). On the Effects grid the same first click switches the cell on or off (`grid_cell.clj:538`, `events/handlers/effects.clj:30-51`). No UI test double-clicks a filled cell.
- **Why it matters:** Rae opens cues dozens of times an hour.
  - A stopped cue goes out to the lasers whenever Stream is on.
  - A playing cue stops, so the preview she meant to watch goes dark.
  - An effect cell flips for every playing cue.
- Resolume splits "select" and "fire" into two click targets for exactly this (`research/02-vj-and-dj-software.md:15`).

**BL-3 · The cue editor can't show the cue it edits** (High · seen + code · related to P6)
- **Meets:** the editor has the bank, the lists and the parameters, but no preview and no Play or Stop (`dialogs/cue-chain-editor.png`, `dialogs/cue-chain-editor-effects.png`). The timeline editor does have a ▶ (`dialogs/timeline-editor.png`). The main window's Master pane shows every playing cue plus every effect cell that's on; in `populated/grid.png`, Spin star and Left / Right draw over each other.
- **Code:**
  - There's no preview or transport anywhere in `views/dialogs/cue_chain_editor.clj:302-468` or `views/dialogs/effect_chain_editor.clj:103-186`.
  - A preview pane shows the master view, a group or a laser, never a single cue (`views/components/preview.clj:148-161`).
  - The editor's preferred size is 1120 × 760 (`cue_chain_editor.clj:305-306`; minimum 960 × 640, `:482-483`). On a 1280 × 800 screen it covers the Preview Grid (inferred; not captured).
- **Why it matters:** every variation is auditioned by switching windows and clicking the cell, which sends it to the lasers while streaming. Then she has to subtract the other cues by eye. The only private way to look is to switch Stream off for the whole rig. Design B's NEXT preview (unbuilt) and Millumin's Silent Edition (`research/02-vj-and-dj-software.md:135`) answer the same need. Review 03 reports the same gap in the timeline editor.

**BL-4 · Nothing shows what a modulator or keyframe is doing** (High · code · new)
- **Modulators:**
  - After ∿, the parameter's slider is replaced by a type menu and rows of Min, Max, Period… (`views/components/modulator_param_control.clj:556-559,590-595`). There's no live value and no curve.
  - The rotation dial freezes at its static angle and reads "Angle: (modulated)" (`visual_editors/custom_param_renderers.clj:310-327`). Hue and Hue shift behave the same (`:611-623,683-697`).
  - Scale, Translate, Corner Pin and Set Color swap their visual editor for sliders as soon as one parameter moves; the label says "(modulators active)" (`views/components/effect_param_ui.clj:107-114,152-180`).
- **Keyframes:**
  - The timeline draws diamonds but not the values between them; only zone keyframes get coloured segments (`visual_editors/keyframe_timeline.clj:279-284`).
  - It never shows a playhead. `:current-phase` is drawn when given (`:101-106,283`), but no editor passes it: the prop is optional in `views/components/effect_parameter_editor.clj:126-128,219`, and nothing sets it.
- **Why it matters:** whether ±20° every 2 beats is too much can only be judged by playing the cue and watching the main preview.
- **Already in the app:** the zone pattern editor has a live **Now** row and a hint in words ("1 step a beat"; `dialogs/effect-chain-editor-zone-chase.png`; `views/components/zone_pattern_editor.clj:441,450-459`). It redraws from the show clock without going through app state (`views/components/clock_view.clj:86`). Modulators have neither.

**BL-5 · Ticking keyframes' Enable switches off the effect's modulators, and unticking doesn't bring them back** (High · code, traced, not run · new)
- **Meets:** a **KEYFRAME ANIMATION** box with an **Enable** checkbox sits above every effect's parameters, the Master's too (`dialogs/effect-chain-editor-master.png`).
- **Code:** enabling sets `:active? false` on every modulator of the effect (`events/handlers/keyframe.clj:118-127,158-182`). Disabling only clears the keyframe flag (`:183-185`). ∿ in turn switches keyframes off (`events/handlers/modulator.clj:66-71`). Neither tells you.
- **On the Master:** one tick disconnects fader 1 and fixes intensity at the Fader modulator's mid-point, 50 % (`animation/modulator_registry.clj:174-191`). Unticking leaves it there. The app then stops counting the cell as a Master (`vibes/faders.clj:100-118`), so the Vibes tab offers **Add master intensity** again (`views/components/vibe_controls.clj:153-159`).
- **Why it matters:** trying out keyframes quietly removes a look's motion, or the performer's intensity fader. Nothing says so until the show plays. Undo restores it, and so does ∿ again on each parameter.

**BL-6 · Making a variation is slow, and a drop or a paste replaces a cue without asking** (High · seen + code · new)
- **Meets:**
  - The cue menu offers Copy, Paste, Edit, Clear, Learn and Configure (`menus/grid-cell-filled.png`): no Duplicate, Rename or Colour.
  - Duplicating, recolouring and renaming a one-item cue takes about 9 actions in two windows (§2).
- **Code:**
  - A drag only moves (`TransferMode/MOVE`, `views/components/drag_drop_cell.clj:248-251,277-281`).
  - A drop on a filled cell replaces it ("replacing what was there", `vibes/refs.clj:79-83`; `events/handlers/grid.clj:143-165`). The replaced cue's keys and vibe slots stay with the cell, so they now play the moved cue (`refs.clj:88-93,292-303`).
  - Paste Cue overwrites a filled cell (`grid.clj:192-194`).
- **Why it matters:** variations are most of the week. Undo saves her ("Move Cell", "Paste Cell", `events/handlers/history.clj:246-248`), but only once she notices.
- **Elsewhere the app duplicates:** ⌘D on timeline clips (`visual_editors/timeline_editor.clj:434-438`), and Duplicate for vibes (`extra/vibes-full.png`), shows and zone maps (`history.clj:272,310`).

**BL-7 · Selecting several items edits none of them** (Med · code · new)
- **Meets:** with two items selected, the panel says "ITEM PROPERTIES · Select a preset or group from the chain", and the effects list says "Select an item above to edit its effects".
- **Code:** the editor picks an item only when exactly one is selected (`views/dialogs/cue_chain_editor.clj:273-280`; placeholders at `:234-243,374-380`).
- **Why it matters:** "make both shapes cyan" or "128 points on all three" means one picker per item. BEYOND edits a multi-selection's properties at once (`research/01-laser-and-lighting-software.md:18`).

**BL-8 · Renaming a cue is hidden, and clicking away throws the new name away** (Med · seen + code · new)
- **Meets:** there's no Rename on the cell's menu (`menus/grid-cell-filled.png`). The only way is to open the editor and double-click its title, which has no hint or tooltip (`cue_chain_editor.clj:311-323`; `views/components/inline_edit.clj:73-89`).
- **Code:** losing focus cancels the edit (`inline_edit.clj:33-38`), and list renames do the same (`views/components/list.clj:408-412`). Only Enter keeps the name.
- **Why it matters:** she types forty names, fast. Each time she clicks the list instead of pressing Enter, the name is lost.

**BL-9 · A preset's own parameters can't follow a modulator** (Med · seen + code · 03 #23 open)
- **Meets:** Turns, Inner Radius, Outer Radius and Point Count have no ∿ (`dialogs/cue-chain-editor-effects.png`), while every item-effect parameter has one.
- **Code:** `views/components/preset_param_editor.clj:74-80` uses `param-controls/param-control`, not the modulatable list the effects use (`effect_parameter_editor.clj:261-272`).
- **Why it matters:** a breathing radius needs an extra Scale effect. A spiral's turns, the point count and a wave's frequency can't move at all.

**BL-10 · Effect cells combine in an order nobody chose** (Med · code; the visible result inferred · new)
- **Code:** the active cells' effects are chained in `(vals effect-chains)` order (`services/frame_service.clj:94-101`). Up to eight cells, that's the order they were made; from the ninth it's hash order, because a Clojure array map becomes a hash map. Zone patterns, by contrast, are sorted into reading order (`:108-119`), and the Zone tab says so (`views/components/effect_bank.clj:34-36`). Point effects get no order, and the screen never mentions one.
- **Why it matters:** with a dozen cells, Set Color and Hue Shift, or Rotation and Translate, can swap places when Rae adds a cell. The same show can then look different after a reload.

**BL-11 · An effect cell can only be tried live, on everything, and its face says little** (Med · seen + code · P3 open)
- **Meets:**
  - A new cell starts off (`events/handlers/effects.clj:160-163`). To see it, Rae ticks **Active** (`effect_chain_editor.clj:168-172`) or clicks the cell, and that changes every playing cue on every laser. There's no preview of the cell alone or on one cue.
  - A cell's face shows its name or its first effect: "Master" (`populated/effects.png`), or "hue shift +1" (`grid_cell.clj:81-90`). It never says "Intensity ← fader 1", nor which vibe or tap reaction switches it on.
  - The line "Effect cells change every playing cue" shows only while the grid is empty (`views/tabs/effects.clj:26-27`).
- **Why it matters:** a dozen cells, each restyling everything, with faces that don't say how, are hard to keep straight a week later.

**BL-12 · Modulator defaults and the Period field work against a programmer** (Med · code · new)
- **Defaults:** ∿ starts a sine over the parameter's whole range. On Rotation that's −360° to 360° every beat (`events/handlers/modulator.clj:61`; `animation/modulator_defs.clj:31-37`), so every new modulator starts out wrong.
- **Period:** an 80 px linear slider from 1/16 to 16, with a two-decimal field (`animation/modulators.clj:51`; `modulator_param_control.clj:172-193`). There are no ¼ ½ 1 2 4 8 buttons, though the Vibes tab has a picker like that ("Beats ½ 1 2 4 8", `extra/vibes-full.png`). Nothing is slower than 16 beats.
- **Rows:** a sine shows eight rows plus a Retrigger button, all at once (`modulators.clj:47-56`; `modulator_param_control.clj:357-372`).
- **Why it matters:** most of journey (b)'s clicks and typing (§2) go to undoing the defaults, and slow sweeps over 8 or 16 bars are out of reach.

**BL-13 · The editor's right side moves around and goes blank** (Med · seen + code · new)
- **No item selected:** a heading over 600 px of nothing (`dialogs/cue-chain-editor.png`).
- **An item but no effect selected:** the effect bank sits over an empty area, with no prompt (`dialogs/cue-chain-editor-effects.png`). The effect's editor appears only once an effect is selected (`cue_chain_editor.clj:401-408`).
- **Every effect:** the keyframe box comes before the parameters (`effect_parameter_editor.clj:214-229`; seen on the Master and the zone chase).
- **Four places for one cue:** a cue's Target, Pattern and Trigger sit in the footer, an item's Target at the top right, and its effects at the bottom left.
- **Why it matters:** Rae has to learn which list drives which panel before she can work fast.

**BL-14 · Double-click means three things, and renaming a preset row seems to fail** (Low · code · new)
- On the grid a double-click opens the editor. In the editor's lists it starts a rename (`list.clj:356-358`), and on the title it renames the cue.
- A renamed preset row still shows the preset's own name: the label puts the preset's definition before the item's name (`cue_chain_editor.clj:117-122`). Groups and effects do show their new names (`list.clj:440-453`).
- **Why it matters:** a habit learnt on the grid ("double-click opens it") starts a rename in the editor, and a rename that seems to fail makes Rae distrust the list.

**BL-15 · Presets added to a new cue stack in reverse** (Low · code, traced, not run · new)
- `:cue-chain/add-preset` adds to a cell that doesn't exist yet with `conj` (`events/handlers/cue_chain.clj:93-97`), which makes a list rather than a vector, so each later preset lands at the top. In an existing cue, presets are added at the bottom.
- The Effects grid creates the cell as `{:items []}` first (`events/handlers/effects.clj:160-163`). The handler test adds only one preset (`test/laser_show/events/cue_chain_handlers_test.clj:310-332`).
- **Why it matters:** every new cue Rae builds lists its shapes upside down from the order she clicked them, while older cues add at the bottom, and the list order is also the order the shapes are drawn.

**BL-16 · Grid faces carry little** (Low · seen + code · new)
- Unnamed cues show the preset id in lower case ("circle", "beam fan"; `populated/grid.png`; `grid_cell.clj:70-73`), while the bank says "Circle" and "Beam Fan" (`animation/presets.clj:44,103`).
- There's no colour per cue (vibes have colours, `extra/vibes-full.png`) and no thumbnail. Nothing shows how many items or effects a cue has, or that it moves. Playing and selected cells are both blue (`css/grid_cells.clj:53-55,68-70`).
- **Why it matters:** with 30+ cues, finding "the slow red fan" means reading every label or opening cues one by one.

**BL-17 · Keyboard gaps** (Low · code · new)
- Lists take ⌘C, ⌘V, ⌘X, ⌘A, ⌘G, Delete and Escape (`list.clj:838-866`). There are no arrow keys, no keys to reorder, no ⌘D, and no F2, though the list's docstring says it handles F2 (`list.clj:15`).
- On the grid, ⌘C and ⌘V act on the selected cell (`events/handlers/menu.clj:467-510`). But selecting a filled cell means clicking it, and the click plays or stops it (`grid.clj:101-120`).
- **Why it matters:** a keyboard-first programmer falls back to the mouse and the right-click menus for every reorder, duplicate and rename.

**BL-18 · Small print, tabs that hold one button, and odd menus** (Low · seen + code · P7)
- Hints are 8 px italic and toolbar buttons 9 px (`css/list.clj:67-70,82-86`).
- The preset bank spends three tabs on eight presets, and one tab holds a single Wave (`views/components/preset_bank.clj:15-19`).
- Bank buttons have no tooltips (`views/components/tabbed_bank.clj:56-59`), and they always add at the end; only the timeline's browser lets you drag them (`preset_bank.clj:47`).
- **New** means "New empty group" (`list.clj:681-687`).
- An empty effect cell's menu offers Copy Effects, Edit Effect Chain… and Clear Cell (`menus/effect-cell-empty.png`; `grid_cell.clj:488-530`), unlike an empty cue cell's (`menus/grid-cell-empty.png`).
- Item rows say "[Left, pinned]" (`cue_chain_editor.clj:104-115`), a zones word Rae has to learn (P7).
- **Why it matters:** each costs a little, many times a day: an extra tab click, squinting at 8 px, a menu item that does nothing.

**BL-19 · No look templates: the shipped effect presets are never loaded** (Low · code · 03 #20 open)
- `resources/effect-presets/` holds nine presets (Strobe, Rainbow by points, Shrink/grow…), and nothing in `src/` reads them.
- **Why it matters:** Rae starts every effect from its defaults and rebuilds the same rainbow by hand, cue after cue.
- Before they're offered, check the Strobe: it flashes 8 times a beat (`resources/effect-presets/strobe.edn:6-10`). That's 16 Hz at 120 BPM, far over the limit of 3 flashes a second that the research cites (`plans/2026-11-21-live-performance-ux/README.md@5257d6b5:147`).

## 4. What works well (keep these)

- **One editor that follows the grid.** It's non-modal (`views/dialogs/common.clj:134`), so double-clicking another cell re-targets the same window (`events/handlers/cue_chain.clj:58-77`). Each cue keeps its own list selection. Flipping between cues is fast.
- **A click in the bank adds and selects** the new preset or effect, and its parameters appear at once (`cue_chain.clj:84-128`, `events/handlers/effects.clj:148-172`). A single item is selected when the editor opens (`events/handlers/list.clj:199-219`).
- **A typed clipboard that crosses windows.** Cue items paste between cues. Effects paste between items, effect cells and projector chains, after the selection. Paste is enabled only for a clip that fits (`state/clipboard.clj:92-102,170-196`; `list.clj:729-732`).
- **Named undo in every editor window:** "Add Preset", "Edit Preset", "Rename Cue", "Move Cell" (`events/handlers/history.clj:242-260`; `views/dialogs/common.clj:77-110`).
- **Groups:** ⌘G, collapse, ungroup, and an on/off box on every row and group, handy for A/B comparisons (`list.clj:487-558,593-596`). Groups carry their own effects and target.
- **Rows say where each item goes**, e.g. "Triangle [Left, pinned]" (`dialogs/cue-chain-editor.png`). Each row has a Target ▸ menu too (`cue_chain_editor.clj:141-167`).
- **Edits name items by their id, not their place**, so a slow click never edits the wrong item after a reorder (`cue_chain.clj:44-52`).
- **Visual editors** with a Visual / Numeric switch: the rotation dial, the scale box, the hue strips (`views/components/effect_param_ui.clj:137-180`).
- **A rich set of modulators:**
  - waves in beats or seconds
  - Envelope, Step and Energy, which follow presses
  - Position, Radial, Point Index and Angle, which vary along the shape
  - Fader, MIDI and OSC (`animation/modulators.clj:162-355`)
- **The zone pattern editor's Now row and plain-words rate** (`views/components/zone_pattern_editor.clj:441,450-459`). This is the model for live feedback in §5.
- **Warnings when a cue is too heavy for a laser:** in the editor (`cue_chain_editor.clj:410-412`) and as ⚠ on the cell (`grid_cell.clj:208-213`).

## 5. Features that most need a better UX

### F1 · A cue library that holds a festival set (BL-1, BL-6, BL-16, BL-17)

- **Problem:** the grid stops at 32 plain grey cells, and a variation costs about 9 actions in two windows. Drops and pastes overwrite without warning.
- **Sketch:**
  - **Pages:** page tabs above the grid ("1 · 2 · 3 · +"), each a full 8 × 4, chosen by click or by ⌘1–⌘9.
  - **Faces:** each cell gets a colour stripe chosen from the vibes' palette, a small still thumbnail of its first frame (rendered once, cached), and glyphs for "moves" (∿) and the number of items.
  - **Cell menu:** adds Duplicate (to the next empty cell, ⌘D), Rename… (in place on the cell, F2) and Colour ▸.
  - **Drag:** Alt-drag copies, and a drop on a filled cell swaps the two cues, each taking its own bindings along.
  - **Search:** a search field dims every cell whose name doesn't match.
- **Size:** L. **Tier 2:** cells are saved by `[col row]`, and so are the trigger map's actions and the vibes' pools. Pages change those keys, and a cue colour adds a saved key (`state/persistent.clj`). A swap also rewrites the trigger map (`vibes/refs.clj:292-303`).
- **Related:**
  - design B's library: "the 8 × 4 grid as thumbnails, with search, tags" (`plans/2026-11-21-live-performance-ux/designs/B-now-next.md@5257d6b5:35`)
  - design C's Set Grid (`C-set-grid.md:38`)
  - BEYOND's pages and categories (`research/01-laser-and-lighting-software.md:14-17`)

### F2 · Audition while you edit (BL-2, BL-3, BL-11)

- **Problem:** the editor can't show the cue it edits, and opening a cue plays or stops it. The only way to see an effect cell is to switch it on for every playing cue.
- **Sketch:**
  - **Preview pane:** at the top right of the cue editor, and of the effect-cell editor too. It renders the edited cue alone every tick, through the same chain, and sends nothing to the lasers. Its menu can show the cue "as Stage Left draws it".
  - **Footer:** adds ▶ and ■ for this cue, which play it for real.
  - **Effect cells:** the editor gets "Preview on: [the selected cue ▾]", which applies the cell's effects in the pane without switching the cell on.
  - **The grid:** opening a cue by double-click stops toggling it. The first click waits out the double-click time, or "open" moves to a target of its own, such as the cell's name strip.
- **Size:** M–L. **Tier 1:** no saved file and nothing on the wire changes. But the pane renders an edited cue a second time per tick, which bends zones invariant 8 ("one render per cue per tick", `designs/00-pain-points.md:22`); that needs the owner's decision.
- **Related:** design B's NEXT preview; Millumin's Silent Edition (`research/02-vj-and-dj-software.md:135`); review 03's timeline audition.

### F3 · Modulation you can see and shape (BL-4, BL-5, BL-12, BL-9)

- **Problem:** a modulated value can't be seen anywhere, and every new modulator starts on a wild default. Keyframes silently switch modulators off.
- **Sketch:**
  - **The ∿ row:** a 160 × 28 strip drawing the wave between Min and Max over its period, with a dot moving at the live value. It's redrawn by `clock-view/ext-clock-redraw`, like the zone pattern's Now row (`views/components/zone_pattern_editor.clj:450-459`). Beside it, a summary in words: "sine −20° → 20°, every 2 beats".
  - **Period:** ¼ ½ 1 2 4 8 16 32 buttons, as on the Vibes tab, plus a free field. Unit, Mode, # Periods, Phase and Restart on fold under **More**.
  - **New ∿:** starts at the current value ± ⅛ of the range, with a 4-beat period.
  - **The rotation dial:** draws the Min–Max arc and a live needle.
  - **Keyframes:** the timeline draws the selected parameter's curve and a playhead. Each parameter is static, ∿ or keyframed, so neither kind turns the other off. Failing that, Enable asks first and gives the modulators back when it's unticked.
  - **Presets:** their parameters get ∿ too.
- **Size:** M. **Tier 1:** views, the keyframe and modulator handlers, and an animation rule for which drives a parameter. Live values come from the show clock's tick, never through app state (`docs/CLJFX_STATE_MANAGEMENT.md`).
- **Related:** 03 #23; "reactions as named beat envelopes" (`research/02-vj-and-dj-software.md:103`); BEYOND's beat-length drop effects (`research/01-laser-and-lighting-software.md:42`).

### F4 · Variations in a few keystrokes (BL-6, BL-7, BL-8, BL-13, BL-14)

- **Problem:** no Duplicate, no editing of a multi-selection, renames that are hidden and easy to lose. A right side that shifts with the selection.
- **Sketch:**
  - **Lists:** ⌘D duplicates the selected items, as in the timeline. Arrows move the selection, and Alt+↑/↓ reorders.
  - **Multi-selection:** shows the parameters its items share (Color, Point Count), with "mixed" where they differ, and edits them all in one undo step.
  - **Rename:** the title shows a pencil, F2 renames, and both Enter and clicking away keep the name. A renamed preset row shows its own name.
  - **Layout:** the right side keeps fixed places: Item at the top, its effects in the middle, the selected effect at the bottom, each with a one-line prompt while it's empty.
- **Size:** M. **Tier 1:** views and list handlers; no saved format changes.
- **Related:** BEYOND's multi-select Cue Properties (`research/01-laser-and-lighting-software.md:18`).

### F5 · Effect cells that explain themselves (BL-10, BL-11, BL-19)

- **Problem:** cells combine in hash order and can only be tried live on everything. Their faces don't say what they change or what drives them.
- **Sketch:**
  - **Order:** point effects run in reading order, row then column, as zone patterns already do (`services/frame_service.clj:108-119`), and the tab says so.
  - **Faces:** each cell shows chips for what it touches ("Intensity ← fader 1", "Rotation ∿ 2 beats"), and a badge for what switches it on: a vibe's FX set, a reaction or a key.
  - **Preview:** the editor's preview from F2 plus "Preview on" lets Rae judge a cell before it goes live.
  - **Templates:** an **Effect presets** tab in the bank offers the shipped templates, once the owner has checked the Strobe (BL-19).
- **Size:** S–M. **Tier 1:** the change of order alters how existing shows with nine or more cells look, so take a frame contact sheet before and after (AGENTS.md, Frames).
- **Related:** P3; SoundSwitch's "looks that declare what they touch" (`research/02-vj-and-dj-software.md:125`).

## 6. Quick wins (Tier 0)

- **Rename keeps its text.** An inline rename commits on focus loss instead of cancelling: `views/components/inline_edit.clj:33-38` and `views/components/list.clj:408-412`.
- **Rename is visible.** The editor title gets a "Double-click to rename" tooltip: `inline_edit.clj:86-89`.
- **Rename from the grid.** "Rename…" on the cue cell's menu opens the editor with `:editing-name? true`: `views/components/grid_cell.clj:323-337`, `events/handlers/cue_chain.clj:66-74`.
- **Preset rows** show the item's own name before the preset's: `views/dialogs/cue_chain_editor.clj:121-122`.
- **Unnamed cue labels** use the preset's display name ("Beam Fan"): `grid_cell.clj:70-73`.
- **"New" reads "New group":** `list.clj:683`.
- **The multi-selection placeholder** says "2 items selected: select one to edit it": `cue_chain_editor.clj:234-243,374-380`.
- **The empty area under the effect bank** says "Select an effect in ITEM EFFECTS to edit it": `cue_chain_editor.clj:401-408`.
- **A new cue starts as `{:items []}`,** as the Effects grid does (`events/handlers/effects.clj:160-163`): `events/handlers/cue_chain.clj:96-97`. Write the test first: two adds to an empty cell keep their order.
- **An empty effect cell's menu** hides Copy Effects and Clear Cell, as the cue grid's does: `grid_cell.clj:488-530`.
- **F2 renames in lists,** as it does in the Shows table (`views/components/show_table.clj:596`): `list.clj:838-866`. Or drop F2 from the docstring at `list.clj:15`.
- **One preset bank row, no tabs,** for the eight presets: `views/components/preset_bank.clj:15-19`.
- **Bank buttons get tooltips:** `views/components/tabbed_bank.clj:56-59`.
- **Theme accessors** replace the modulator rows' hex literals (AGENTS.md, Colours; 01 F23): `views/components/modulator_param_control.clj:163,215,255,284,290,366-371,544,586`.
- **List hints at 10 px, not 8, and toolbar buttons at 10 px, not 9:** `css/list.clj:67-70,82-86`.
- **Effect cells apply in reading order:** sort the cells in `services/frame_service.clj:94-101`, with a contact sheet before and after (AGENTS.md, Frames).

## 7. Screens not captured

- **The cue editor with an item effect selected and ∿ on:** Edit Cue… on B2 (Spin star), then select Rotation under ITEM EFFECTS. Capture it at 1300 × 860, and at 1280 × 800 over the main window, to see whether the dial and the eight modulator rows need scrolling, and whether the editor hides the Preview Grid.
- **The keyframe box enabled:** the same cue, tick Enable. Shows the timeline, Value and Interp, and confirms BL-5: the ∿ control leaves while keyframes are on, and the sine stays off after Enable is unticked.
- **The Master cell after ticking Enable,** and the Vibes tab's Add master intensity button afterwards (BL-5).
- **The cue list with two items selected** (C1, click and ⌘-click), for BL-7's placeholder.
- **An empty cell after adding Circle and then Star,** to confirm BL-15's order.
- **A rename in progress on the editor title,** and after clicking the list instead of pressing Enter (BL-8).
- **A cue dragged onto a filled cell,** before and after, and the bindings of the cell it replaced (BL-6).
- **The Effects tab with nine or more cells on** (BL-10), the New tap reaction ▸ submenu, and the preset colour picker's popup.

## 8. Questions for the owner

1. **Is 8 × 4 = 32 cues a deliberate limit,** sized for a Launchpad, or only the default? If the grid should hold more, pages or a taller grid that scrolls? Either one touches how cells, the trigger map and the vibes are saved.
2. **May an editor preview render a cue that isn't playing?** That's a second render of that cue per tick, never sent to a laser. Does it bend zones invariant 8 too far?
3. **Should keyframes and modulators coexist on one effect,** decided per parameter? Or stay exclusive, with a warning and a restore?
4. **Effect-cell order:** reading order (row, then column), as zone patterns use, or the order cells were switched on?
5. **Should cues get a colour** (a new saved key)? And should the shipped effect presets become a bank tab? If so, is the Strobe's 8 flashes a beat acceptable?
6. **Should a preset's own parameters take modulators** (Radius, Turns, Amplitude), as 03 #23 asked?
