# UX review 09: Task analysis and information architecture
**Status:** Review (2026-12-03)   **Last verified against:** 426648c2

## 1. Summary

Tasks on one object are cheap. Learning a trigger for a cue, setting a column's default target, renaming a laser, filling a vibe's HIT pool and making a show follow timecode each take 2–6 clicks in the main window. Costs explode once a task covers several objects or several places. Making the six cues of row B follow fader 2 takes about 40 clicks and six editor openings. A show for a rekordbox track takes 15+ clicks over four windows. The only list of the cues that use a laser is inside its Remove… confirmation. The cause is an information architecture that spreads each core concept over several places, with few links between them. A target can be set in 10 scopes, in the main window (on two tabs and the preview) and in three editor windows; controls are learned from 8 places and listed nowhere; a vibe's parts live on three tabs; and show sync has three names. Several of the cheapest actions are hidden: a column number that is an unmarked menu, Open in Editor only on right-click or ⌘E, and renaming by double-clicking a window's title. The features that most need a better UX are routing ("where does this go, and what uses that?"), building a show, and a map of the learned controls.

## 2. Persona and method

**Persona.** A UX researcher measuring how much work common tasks take, and whether features live where users look for them. Two users stand behind the numbers: an operator setting up a rig and a set (before every gig), and a performer making late changes.

**Method.**
- **(a) Tasks.** 18 tasks across the whole app, each traced from the view to the event it dispatches. Start state: the populated project (3 lasers), main window on the Grid tab, nothing selected.
- **Counting.** C = pointer actions (a double-click is 2; a menu item or submenu is 1). K = keys typed. W = windows opened (app windows and OS file choosers). T = main-window tabs visited, the start tab included. The last column lists the concepts the user must already know. These are keystroke-level estimates, not timings.
- **(b) IA map.** What each tab, menu and window holds (§2.2), and the concepts split over several places (§2.3).
- **(c) Dead ends.** Places that show a thing but give no way to where it is edited (TA-1, TA-5, TA-8, TA-9, TA-12).

Code paths are under `src/laser_show/`; screenshot paths are under `plans/2026-12-03-ux-review/screens/@3feab830`.

### 2.1 Tasks

| # | Task | Shortest path today | C | K | W | T | Must know |
|---|---|---|---|---|---|---|---|
| 1 | C3 plays only on Stage Left | double-click C3 → footer Target chip → Stage Left → Close (`views/dialogs/cue_chain_editor.clj:420-428`) | 5 | 0 | 1 | 1 | target, inherit, group vs laser ("Left" is the left half, including half of a split middle laser: `views/tabs/zones.clj:126-136`) |
| 1b | the same for C1, whose items have their own targets | select each item → its Target chip → Stage Left (×2); the footer chip changes nothing (`routing/targets.clj:14-19`) | 9 | 0 | 1 | 1 | + item vs cue target, "pinned" |
| 2 | the 6 cues of row B follow fader 2 | no row or multi-cell action (one selected cell: `events/handlers/grid.clj:138-141`). For each cue: double-click → item → Scale → ∿ → Fader → "2: Morph", for both size parameters → Close. Then Copy/Paste the effect into the other five | ≈40 | 0 | 6 | 1 | item effect, modulator, fader slot, Until moved; the fader learned on Vibes |
| 3 | zone chase over 3 lasers, for every cue | Effects → right-click an empty cell → New zone pattern ▸ → Chase → Active (it starts off: `events/handlers/zone_patterns.clj:51-57`) → Close | 6 | 0 | 1 | 2 | effect cell, zone pattern, places, "Moves" (3 choices), pattern pads |
| 3b | … for one cue only | double-click → Pattern chip → Chase → Close (`views/components/zone_pattern_editor.clj:531-576`) | 5 | 0 | 1 | 1 | a cue's pattern ≠ an effect cell's pattern |
| 4 | a MIDI pad plays B3 (toggle / while held) | right-click → Learn Trigger… → pad (`views/components/grid_cell.clj:353-357`) / right-click → Configure Triggers… → Behavior ▾ → While held → Learn Next Input → pad → Close | 2 / 6 | 0 | 0 / 1 | 1 | binding vs trigger mode vs behaviour |
| 5 | a show for one rekordbox track, from a grid cue | double-click cue → New Show from Cue → Close → File ▸ Import from rekordbox… → Choose XML… → (OS chooser) → playlist → the track's Show ▾ → the new show → Apply | ≥15 | 0 | 4 | 2 | cue vs show, playlist, match, 4 sync choices |
| 6 | dim everything by half, with no controller | Effects → double-click Master → Fader "Until moved" 0.5 → Close; Perform's meters are read-only (`views/components/slider_meters.clj:35-58`) | 5 | ≈5 | 1 | 2 | effect cell, Intensity, modulator, Fader, Until moved |
| 7 | which cues use Stage Left, before removing it | Zone Groups → Stage Left says "Used by N cues", with no list (`views/tabs/zones.clj:359-362`) → Projectors → card → Remove… → read at most six names → Cancel | 6 | 0 | 1 | 2 | laser group, pinned, retarget |
| 8 | one cue into another project | right-click → Copy Cue → File ▸ Open… → Save/Don't Save → (OS chooser) → right-click → Paste Cue | ≥9 | 0 | 2 | 1 | only single cells copy (`state/clipboard.clj:4-9`) |
| 9 | change the HIT pool of the vibe playing now | Vibes → its "· now" card (the tab opens the vibe last selected there, or the first: `subs.clj:2537-2541`) → click cells | 2+n | 0 | 0 | 1 | vibe, slot, pool |
| 10 | a strobe on FLASH, then change its rate | Vibes → vibe → FLASH effects → Tap reactions ▾ → Strobe; then Effects → find "<vibe> · Strobe" → double-click → rate → Close | 10 | n | 1 | 2 | tap reaction, flash FX, effect cell |
| 11 | what each laser draws now | each preview pane ▾ → a laser (×3). That shows the frame before calibration and safety (`views/components/preview.clj:4-10`); the frame after safety is only on Projectors | 6 | 0 | 0 | 1–2 | pane targets; before vs after safety (not labelled) |
| 12 | rename a laser | Projectors → card → Name → type ↵ | 3 | n | 0 | 1 | — |
| 13 | rename a cue | double-click cell → double-click the window's title (no hint: `views/components/inline_edit.clj:56-62`) → type ↵ → Close | 5 | n | 1 | 1 | other names change other ways: a show by a slow second click or F2, a group in an Edit… window |
| 14 | lock a show's tempo and follow MTC | Shows → row → BPM cell (slow click) → 128↵ → TC start cell → time↵ → TC | 5 | ≈16 | 0 | 1 | BPM = the locked tempo; TC = MTC = Timecode |
| 15 | every cue in column 3 goes to Right | click the plain "3" → Right (`views/components/target_control.clj:258-291`) | 2 | 0 | 0 | 1 | column default; cues with their own targets ignore it |
| 16 | why one laser is dark ("1 error") | hover the toolbar text (tooltip only: `views/toolbar.clj:292-297`) → Projectors → find the red card | 2 | 0 | 0 | 2 | — |
| 17 | check every learned control | there is no list: each ⚡ cell's Configure Triggers…, Vibes Controls, pad menus, Settings OSC | 2 per cell | 0 | 1 per cell | 3 | binding, behaviour, fader slot, OSC → CC |
| 18 | go dark now, then come back | BLACKOUT pad (press again to come back), or ■ "Stop (blackout)" / Space (then Play) | 1 | 0–1 | 0 | 0–1 | two blackouts, with two ways back |

**What the table says.** The 2-click tasks (4 and 15) are the ones whose way in is hidden: a right-click, and a column number styled as a label with its arrow removed (`css/zones.clj:83-104`). 10 of the 18 tasks open a window, and 7 cross tabs. The expensive tasks cover several objects (task 2), two projects (task 8) or several places (tasks 5, 7, 10 and 17). Nothing can be selected beyond one cell, and few links join the places where a concept lives.

### 2.2 What each place holds

| Place | Holds |
|---|---|
| Menus (`views/components/title_bar.clj:61-234`) | File: New, Open, Save, Save As, Import from rekordbox…, Exit · Edit: named Undo/Redo, Copy, Paste, Clear Cell (these three act on Grid and Effects only) · Transport: Play/Stop (blackout), Retrigger · View: Show Preview, Fullscreen · Help: Documentation, About, IDN Stream Logging, Zone Routing Debug, Save State Debug… |
| Toolbar (`views/toolbar.clj:319-334`) | Play/Stop (blackout), Retrigger, global Trigger mode, BPM, beats, TAP, Link, the OUTPUT OFF and LOW FPS chips, stream status, Stream/Stop |
| Grid | 32 cue cells; column numbers that are default-target menus; map and pattern pads once they are used |
| Vibes | checklist; vibe list; CONTROLS (5 learns) and FADERS (2 learns, Add master intensity, Add Morph); the edited vibe (6 slot tabs, options, tap reactions, picker); lint; rules of thumb. No preview |
| Perform | vibe header with AUTO and SHOW LOCK; vibe strip; 5 pads (right-click: learn); 2 read-only meters; map and pattern pad rows; status line |
| Shows | + New Show, search, the table (inline editing, Sync), now-playing bar |
| Effects | 32 effect cells: Master, your own cells, and the cells the Vibes tab makes |
| Projectors | Scan, Add Manual…, Middle laser, split width; rig strip and group rows; inspector (connection, identity, tags, Exclude from All, fit guard, test pattern, calibration, Remove…, safety zone). No preview |
| Zone Groups | groups, their lasers, "Used by"; zone labels, maps; the **Show default target**. No preview |
| Settings | Link, CDJ network, MIDI, OSC (address → CC mappings), Keyboard switch, Add-ons. No preview |
| 13 windows (`views/root.clj:237-253`) | cue chain, effect chain, timeline, zone pattern, step grid, add projector, zone group, triggers, unsaved changes, rig report, rekordbox import, confirm, about |

### 2.3 One concept, many places

| Concept | Where it is set or seen |
|---|---|
| Target: 10 scopes, 13 places in the code (`views/components/target_control.clj:1-13`) | item and group, cue (cue editor); item, track or folder, clip, cue (timeline editor); grid column (Grid); show default and map lanes (Zone Groups); preview pane; a pattern's places |
| Group membership | the middle panel of Zone Groups; the group rows on Projectors; Exclude from All (in the inspector and in the All group); the tags Graphics and Scans the audience, which are not the groups Graphics and Crowd Scanning (TA-6) |
| A vibe | built on Vibes, played on Perform; its reactions, Master and Morph are cells on Effects; its controls are learned on Vibes and on the Perform pads |
| Learned controls | cue and effect cell menus, the Triggers window, the editors' ⚡, Vibes Controls, Perform pads, map pads, pattern pads, Settings OSC (TA-4) |
| Tempo and show sync | toolbar (BPM, TAP, Link), Settings (Link, CDJ), Shows table (BPM, Sync, TC start), row menu, timeline inspector (Tempo, Starts at, Follow), import window, two MTC chips |
| Moving pictures between lasers | maps and map pads, a cue's Pattern chip, pattern cells and pattern pads, step grid, Map cycle, vibe zone reactions (P5, still open) |
| Going dark | ■ / Space / Escape (holds the cues), the stream's Stop, the BLACKOUT pad, the show bar's ■ |
| What a laser draws | preview panes (before calibration and safety); card thumbnails (after them, on Projectors only) |

**Sources.**
- Screenshots: all 62 in the tour, at both sizes: first-run, populated, small-1280x800, dialogs, menus and extra.
- Code: `views/root.clj`, `title_bar.clj`, `toolbar.clj`, every tab in `views/tabs/`, every dialog and the events that open them (`:ui/open-dialog`, `*/open-editor`), `events/handlers.clj`, `target_control.clj`, `grid_tab.clj`, `grid_cell.clj`, `routing/targets.clj`, and the handlers each finding names.
- Prior work: P1–P8 (`plans/2026-11-21-live-performance-ux/designs/00-pain-points.md@5257d6b5`), design C, r04, `plans/2026-11-07-improvement-review/01-views-ui.md@e842569c`, `plans/2026-11-19-zones-needs/08-rig-setup-ux-future.md@5ad5a88d`.

## 3. Findings

**TA-1. Only the delete dialog can say what uses a laser or a group.**
- **What the user meets.** Zone Groups → Left says "Used by 1 cue" as plain text (`populated/zones-left.png`), and nothing lists or opens that cue. On the Grid, the user would have to scan 32 badges and their tooltips.
- **Code.** The label is `views/tabs/zones.clj:359-362`, fed by counts from `subs/ref-usage`. The only list of the cues is the Remove… confirmation (`events/handlers/projector.clj:669-693`). It shows at most six names, then "and n more" (`events/handlers/zone_groups.clj:96-106`), and "Replace references with:" is preset to All (`projector.clj:692-693`).
- **Why it matters.** Before removing a laser, deleting a group or changing a map, the operator needs to know what will move. Task 7 takes 6 clicks, 2 tabs and a destructive dialog that is opened only to be cancelled. With more than six cues, the list can't be read at all, and the preset choice sends those cues to every laser in All.
- High · seen + code · new (P4 and P5 cover the strip and zone effects, not usage).

**TA-2. The cue's Target chip shows the fallback, not where the light goes.**
- **What the user meets.** In the editor for C1 Left / Right, the footer says "Target: (All)", but its items are "Triangle [Left, pinned]" and "Circle [Right, pinned]" and nothing goes to All (`dialogs/cue-chain-editor.png`).
- **Code.** Setting the footer chip changes nothing that plays, because an item's own target wins (`routing/targets.clj:14-19`; the chip is `cue_chain_editor.clj:420-428`). Only a tooltip says so (`cue_chain_editor.clj:101-102`).
- **Why it matters.** Task 1, making a cue play somewhere, is the most common routing task, and the footer chip is the first Target control the user sees. Task 1b, the same task on a cue whose items set their own targets, takes 9 clicks and the concept "pinned".
- High · seen + code · new.

**TA-3. Batch edits have no home: no multi-select, no row actions, a hidden column menu.**
- **What the user meets.** The row letters A–D are plain labels. The column numbers look like labels too, but each is a menu (`populated/grid.png`; `css/zones.clj:83-104` calls it "a label, until it is clicked").
- **Code.** The Grid keeps one selected cell (`events/handlers/grid.clj:138-141`). A column default loses to any cue or item that has its own target, and the column's tooltip doesn't say how many do (`target_control.clj:251-256`).
- **Why it matters.** Task 2 takes about 40 clicks and 6 editor openings, while task 15 takes 2. The only batch action the app has is the one nobody can see. The persona builds sets of dozens of cues, so this cost comes back every time a set is built.
- High · seen + code · new. Design C groups cues into vibes by row; it doesn't cover editing cues in a batch.

**TA-4. Learned controls are made in eight places and listed in none.**
- **What the user meets.** Controls are learned from eight places:
  1. cue cell menus (`grid_cell.clj:353-370`);
  2. effect cell menus (`grid_cell.clj:504-526`);
  3. the Triggers window, opened from those menus and from the editors' ⚡ (`cue_chain_editor.clj:437-447`, `effect_chain_editor.clj:176-177`);
  4. Vibes CONTROLS, the five keys and Learn all (`views/components/vibe_controls.clj:21-100`);
  5. Vibes FADERS (`vibe_controls.clj:102-143`);
  6. Perform pad menus (`views/components/vibe_pads.clj:91-108`);
  7. map pads (`zone_map_pads.clj:121, 228`);
  8. pattern pads (`pattern_pads.clj:97`).
- **Code.** Settings lists OSC address → CC mappings (`extra/settings-full-with-osc-defaults-and-cdjs.png`). Its Keyboard card lists only the built-in shortcuts that a binding overrides: "No built-in shortcuts overridden" (`views/components/keyboard_settings.clj:20-25`). A grid cell shows only a ⚡ (`grid_cell.clj:204-207`).
- **Why it matters.** Before a gig the persona asks: what does this pad do, is every cue I need bound, did I bind a key twice? Answering means opening one window per ⚡ cell (task 17).
- High · seen + code · new (P1 covers what the pads show, not the bindings).

**TA-5. Building a show crosses four windows, and its main actions are hidden.**
- **What the user meets.** Open in Editor is only in a row's right-click menu or on ⌘E (`views/components/show_table.clj:554-558, 597`). A double-click plays the show (`show_table.clj:538`), while on the Grid and Effects a double-click opens the editor (`grid_cell.clj:161-164`).
- **Code.**
  - Import from rekordbox is only in the File menu (`title_bar.clj:90-93`); the Shows header has no button for it (`views/tabs/shows.clj:84-134`).
  - The inspector points to the File menu in words (`views/components/visual_editors/timeline/inspector.clj:211, 238`), and that line is cut off at 1440 × 860 (`dialogs/timeline-editor.png`).
  - The timeline's browser offers presets and effects, not the grid's cues (`timeline/browser.clj:1-10`), and New Show from Cue always makes a new show (`cue_chain_editor.clj:450-462`).
  - The CDJ table says "no show" and offers no action (`subs.clj:2211-2212`; `extra/settings-full-with-osc-defaults-and-cdjs.png`).
- **Why it matters.** Task 5 takes 15+ clicks and 4 windows. A look from the grid can't be added to a show that already exists.
- High · seen + code · new.

**TA-6. Two "Graphics" and two audience switches that aren't linked.**
- **What the user meets.** The inspector's tags, Graphics and Scans the audience (`views/tabs/projectors.clj:293-295`), are separate from the zone groups Graphics and Crowd Scanning (`state/domains.clj:437-449`). Both appear on one screen: the tags under CONFIGURE, the groups as rows under the cards (`extra/projectors-selected-full-inspector.png`).
- **Code.** The handler only changes `:tags` (`events/handlers/projector.clj:568-580`), so ticking Graphics leaves the Graphics group empty ("Graphics 0", `populated/zones.png`), and a cue sent to Graphics plays nowhere. Both the tag and the group mark cues as audience cues (`vibes/library.clj:90-100`): there are two ways to say one thing that matters for safety, and only one of them routes.
- **Why it matters.** The operator sets up a graphics laser or an audience laser once per rig, and either half of the pair looks right on its own.
- Med · seen + code (the empty Graphics group is seen; that a cue sent there draws nothing is inferred). P-2 (08-rig-setup) said the tags had no editor; they have one now, and this split is new. Merging them touches the audience rule: needs the owner's yes.

**TA-7. One setting, several names: sync, trigger, zone, show, stop.**
- **Sync.** The Shows column is "Sync: Off | TC | CDJ" (`show_table.clj:438, 472`), the row menu says "Sync: Timecode" (`:562`), the inspector says "Follow: Off | MTC | CDJ" (`inspector.clj:196, 328`), and the import window says "Timecode… / Follow the CDJs". "TC start" (`show_table.clj:480`) is "Starts at" in the inspector (`inspector.clj:311`), and the same inspector's Tempo button also reads Follow/Lock (`inspector.clj:308`).
- **Trigger.** The word means three things: the toolbar's global mode (`toolbar.clj:69-103`), the cue's Toggle/Retrigger (`views/dialogs/common.clj:37-73`), and "⚡ Triggers…", the input bindings with a "Behavior" (`views/components/trigger_bank.clj:20-37`).
- **Zone.** Zone Groups (sets of lasers), zones A and B (places), the Safety Zone, zone patterns and maps. The New Zone Group window says "Zone groups help organize zones into categories" (`views/dialogs/zone_group_editor.clj:109`), against the tab's "Groups are where cues draw" (`views/tabs/zones.clj:426`).
- **Show.** "Show default target" on Zone Groups means the project (`views/components/zone_maps_panel.clj:30-43`); the Shows tab holds timelines.
- **Stop.** ■ "Stop (blackout)" holds the cues (`toolbar.clj:42-63`), the "Stop" by the stream status stops the output (`toolbar.clj:305-315`), and BLACKOUT on Perform is a third control (`populated/grid.png`, `populated/perform.png`).
- **Pinned.** It means "sent to a group, not a zone" (`target_control.clj:162-170`).
- Med · seen + code · extends P7 (still open) with words P7 didn't list.

**TA-8. A vibe's parts live on another tab, and the Vibes tab can't open them.**
- **What the user meets.** The Vibes tab lists a vibe's tap reactions as plain text (`views/tabs/vibes.clj:190-203`). Changing a strobe's rate means going to the Effects tab and finding "<vibe> · Strobe" (task 10).
- **Code.**
  - Tap reactions, Master and Morph are made as effect cells, "the first empty effect cell from the bottom row up" (`vibes/reactions.clj:173-208`; `events/handlers/vibes.clj:21-23`).
  - When the effects grid is full, the Tap reactions items stay enabled and a click silently does nothing (`events/handlers/vibes.clj:183-193`). Add Morph is disabled in that case (`vibe_controls.clj:158-165`).
  - Picker cells have no menu (`views/components/vibe_picker.clj:79-82`), so a vibe can't open one of its cues, and a right-click toggles the cell where on the Grid it opens a menu.
  - The tab edits "the one selected, or the first", not the vibe that plays (`subs.clj:2537-2541`), and it hides the preview (`root.clj:141-142`). Perform has no link to edit the vibe it plays (`views/tabs/perform.clj:190-207`).
- **Why it matters.** Building a vibe means visiting three tabs, and some of its parts can only be reached by searching the Effects grid.
- Med · seen + code · P2 and P3 related (both open); the split across tabs is new.

**TA-9. The output picture is split by stage and by tab, and an error doesn't lead to its laser.**
- **What the user meets.** With a laser in error, the Grid shows only "Streaming to 3 of 4 · 1 error" (`extra/grid-with-one-laser-erroring.png`). The default panes are Master, Left, Right and Center (`first-run/grid.png`; `state/domains.clj:293-297`), and adding a laser doesn't give it a pane: only the pane picker and the layout change them (`events/handlers/ui.clj:144-174`).
- **Code.**
  - Each laser's pane shows its frame before calibration and safety (`preview.clj:4-10, 148-161`), with no caption saying so (`preview.clj:163-181`).
  - The frame after safety is the card thumbnail (`preview.clj:184-223`), on the one tab that hides the preview (`root.clj:141-142`).
  - The error text has a tooltip but no click action (`toolbar.clj:292-297`), while the LOW FPS chip opens the laser's card (`toolbar.clj:259-275`).
- **Why it matters.** Task 11 shows a picture that differs from what reaches the wire whenever a safety zone or calibration changes it. Task 16 ends with a hunt for the red card.
- Med · seen + code · P6 still partly open (the thumbnails are only on Projectors).

**TA-10. There is no master dimmer on screen.**
- **What the user meets.** Perform's Intensity and Morph are progress bars (`slider_meters.clj:35-58`). The main window's sliders set the split width, a show's position and the test pattern's brightness (`projectors.clj:637-639`); none dims the show.
- **Code.** Without a controller, "dim by half" means editing "Until moved" on the Master cell's Fader modulator (`animation/modulators.clj:136-144`; `dialogs/effect-chain-editor-master.png`). That is six concepts for one of the most basic live actions (task 6).
- **Why it matters.** A performer with only a laptop can't dim the show.
- Med · seen + code · new. Two faders are kept (V5); this would put fader 1 itself on screen.

**TA-11. Cells and rows that look alike answer the same gesture differently.**
- **Double-click.** It edits on the Grid and Effects (`grid_cell.clj:161-164`), plays on Shows (`show_table.clj:538`), and toggles twice in the vibe picker (`vibe_picker.clj:79-81`).
- **Right-click.** It opens a menu on the Grid and Effects, toggles in the picker, and opens a learn menu on the Perform pads (`vibe_pads.clj:91-108`).
- **Rename.** A cue or effect cell is renamed by double-clicking the window's title, with no hint (`inline_edit.clj:56-62`; `cue_chain_editor.clj:308-323`). A show takes a slow second click or F2 (`show_table.clj:512-544, 596`), a group the Edit… window, and a vibe or a laser a plain field.
- **Cell menus.** An empty effect cell offers Copy Effects and Clear Cell; an empty cue cell offers neither. Clear Cell is in the middle of the cue menu but last on effects (`grid_cell.clj:323-344` vs `488-530`; `menus/*.png`).
- Med · seen + code · new.

**TA-12. Some places mix unrelated things, and Help leads to developer notes.**
- **Show default target.** The project-wide default sits under Zone Groups → Zones and maps (`zone_maps_panel.clj:30-43`). A user who wants "where cues go by default" won't look there.
- **Help menu.** It mixes user items with IDN Stream Logging, Zone Routing Debug and Save State Debug…, in release builds too (`title_bar.clj:207-215, 230-234`). Help → Documentation, and the About window's button, open `docs/`, which holds developer notes such as `STALE_CLOSURES.md` and `PROFILING.md` (`events/handlers/menu.clj:563-570`), not the README's tour.
- **Edit menu.** Copy and Clear Cell are always enabled, but they act only on the Grid and Effects tabs (`title_bar.clj:128-144`; `menu.clj:467-487`).
- Low · seen + code. 01 F20's Reload items are now dev-only: fixed.

**TA-13. At 1280 × 800, the parts that link places together are the first to be cut.**
- **Projectors.** The group rows, which hold membership and the links to Zone Groups, are hidden under the divider (`small-1280x800/projectors.png` vs `populated/projectors.png`). With 4 lasers, Copy to… and Mirror to… are cut too (`extra/projectors-laser-error.png`).
- **Vibes.** FADERS, Add master intensity, Add Morph and Rules of thumb fall below the fold (`small-1280x800/vibes.png`).
- **Status bar.** The notice reads "Could no…", with the full text only in its tooltip (`extra/open-broken-project.png`).
- Low · seen · P4 (clipped strip) and P2 still open.

## 4. What works well (keep these)

- **One Target control everywhere.** It shows "Inherit (… · from column 3)" and "from column 3" (`target_control.clj:28-33, 234-246`), and cue list rows say where each item goes (`cue_chain_editor.clj:104-110`). The badges on grid cells and their tooltips do the same for each cue (`grid_cell.clj:248-278`).
- **The cross-links that exist:**
  - Zone Groups' "Projectors tab" button (`views/tabs/zones.clj:268-278`);
  - group row names on Projectors open the group (`group_matrix.clj:130-144`);
  - a map pad's Edit maps… (`zone_map_pads.clj:137`);
  - the toolbar's Projectors… link when no projector is on (`toolbar.clj:298-304`);
  - the LOW FPS chip opens the laser's card (`toolbar.clj:259-275`);
  - New Show from Cue lands on Shows with the editor open (`cue_chain_editor.clj:456-462`).
- **Cheap common actions.**
  - A trigger is learned in two clicks, with a LEARN badge, and cancelled from the same menu (`extra/grid-learn-in-progress.png`, `extra/grid-cell-menu-while-learning.png`).
  - A column target takes two clicks.
  - Sync, BPM and TC start are edited inline in the Shows table, and a refusal is a notice, not a modal window.
- **Honest consequences.** Remove and Delete count the references and offer a replacement (`projector.clj:669-693`). The rig report names each mismatch with a fix (`dialogs/rig-report-on-open.png`).
- **Vibes guidance.** The checklist, the lint and the tab label that counts errors (`views/tabs/vibes.clj:31-40, 322-338`; `root.clj:100-108`). The zone pattern window states the rig in words: "This rig (3 lasers): …" (`dialogs/effect-chain-editor-zone-chase.png`).
- **Named undo.** Undo and Redo name the edit (`title_bar.clj:108-124`).

## 5. Features that most need a better UX

**1. Routing: where it goes, and what uses it (TA-1, TA-2, TA-3, TA-6).**
- **Problem.** A cue's destination comes from up to seven inheritance levels, set in the cue editor, the timeline editor, the Grid and Zone Groups. The reverse question, what draws on this laser or group, is answered only inside Remove…. The only way to route many cues at once is an unmarked column menu, which any cue's own target silently overrides.
- **Sketch.**
  - Zone Groups' details get a "Used by" list of cue cells, effect cells, shows and columns, each a link that opens its editor. The same list appears on a laser's card.
  - The cue editor's footer chip shows the result ("Left, Right · set by items") and offers "Apply to the whole cue (clear the items' own)".
  - Column numbers get a visible ▾ and a line such as "2 of 4 cues set their own".
  - A multi-cell selection (Shift or ⌘ click) gets Target ▸ and "Paste item effects into all" on right-click.
- **Size and tier.** M. Tier 1: views, subs and existing events (`:cue-chain/set-target`, `:grid/set-column-target`, `routing/refs`' `cues-using`). The selection is UI state and no saved key changes; a saved row default would make it Tier 2.
- **Related.** Zones plan 06 §7 (the Target control), design C, r04 rule 21.

**2. Building a show (TA-5, TA-7, TA-11).**
- **Problem.** A show for a track crosses the Grid, a cue editor, the timeline editor, the File menu and the import window. Its edit action hides behind a right-click or ⌘E, and one setting is called Sync, Follow, TC, MTC and Timecode.
- **Sketch.**
  - The Shows header gets "Import from rekordbox…", and each row an ✎ Edit button. Whether a double-click edits is the owner's call (Q2).
  - The timeline browser gets a Cues tab: a click adds the cue's items as clips at the cursor, converting it as New Show from Cue does.
  - The inspector's "No track" becomes "Bind a track…", which opens the import with this show chosen, and the CDJ table's "no show" offers "Make a show".
  - One set of words everywhere: "Sync: Off · TC · CDJ" and "TC start".
- **Size and tier.** M. Tier 1: views plus one handler that adds clips through the existing timeline ops. The show's saved shape and the rekordbox keys (`:show/track`, `:show/anchor-ms`) stay as they are; changing either would make it Tier 2.
- **Related.** The rekordbox plan `639000ae`, the timeline-shows plan `f4086ea1`.

**3. A map of the learned controls (TA-4, TA-7).**
- **Problem.** Bindings are made in eight places and listed nowhere, so checking a controller before a show means opening a window per cell. Settings, where users look for controllers, has the device switches but not what the controls do.
- **Sketch.**
  - A Controls section in Settings, with one row per binding from the trigger map and the fader map.
  - Each row has Control ("MIDI Ch 1 Note 36", "OSC /1/fader1 → CC 1"), Does ("Cue B3 Pulse square · toggle", "Vibe HIT", "Map pad Odd/Even", "Fader 1"), Behaviour, and Go to, Re-learn and Remove buttons.
  - Filters by device and by kind, and a warning on a control bound twice.
  - "Press a control to find it", reusing Identify.
- **Size and tier.** M. Tier 1 while it reads `[:config :input :trigger-map]` and `:macro-map` and edits only through the existing learn and remove events. Any change to the trigger map's shape makes it Tier 2.
- **Related.** P1, design A4 (controller mirror), `05-input-triggers.md`.

**4. A vibe's hidden parts (TA-8, TA-10).**
- **Problem.** A vibe's reactions and faders are Effects cells that the Vibes tab names but can't open, the picker can't open a cue, and Perform has no link to the editor of the vibe it plays. There is no master dimmer on screen.
- **Sketch.**
  - Each reaction or fader name on Vibes becomes a chip with ✎, which opens its cell through `:effect-chain/open-editor`, and ✕.
  - Picker cells get "Edit cue…".
  - The editor opens on the vibe that plays, and Perform's vibe name links to it. Effects cells made by a vibe carry that vibe's colour dot.
  - Perform's Intensity meter becomes draggable: fader 1 on screen. There are still two faders (V5).
- **Size and tier.** M. Tier 1: views, subs and existing events. The on-screen fader writes the runtime input store as a controller does, with no saved key; check the store's contract first.
- **Related.** P2, P3, design C (one vibe editor), design A.

**5. What goes out to each laser (TA-9, TA-13).**
- **Problem.** The preview everyone sees shows each laser before calibration and safety, unlabelled. The frame after safety is a thumbnail on the one tab that hides the preview, and a laser in error is only a count in the toolbar.
- **Sketch.**
  - Once lasers exist, the panes default to one per laser in rig order.
  - Each pane says "as drawn", or switches to "as sent": the driver frame inside the safety outline, as the cards draw it, read after the safety stage.
  - An erroring or slow laser marks its pane and the toolbar status, both a click to its card.
  - Projectors and Zone Groups get a compact rig strip instead of no preview.
- **Size and tier.** M. Tier 1: views and subs that read the output runtime's existing observations. The output path doesn't change, so the safety stage is untouched.
- **Related.** P6, the design language's honest laser tiles, design E.

## 6. Quick wins (Tier 0)

- **Used by.** Make "Used by N cues" an expander that lists the cells, each opening its editor (`views/tabs/zones.clj:359-362`; `:cue-chain/open-editor`).
- **Toolbar error.** A click on "… · 1 error" reveals the first laser in error, as LOW FPS does (`toolbar.clj:292-297`; `:ui/reveal-projector` at `toolbar.clj:275`; the ids are at `subs.clj:695-698`).
- **Column numbers.** Show the ▾ (`css/zones.clj:99-104`), and say in the tooltip how many of the column's cues set their own target (`target_control.clj:251-256`).
- **Cue footer chip.** When every item sets its own target, say so instead of "(All)" (`cue_chain_editor.clj:420-428`).
- **Sync words.** In the inspector, "Follow"/"MTC"/"Starts at" become "Sync"/"TC"/"TC start" (`inspector.clj:196, 311, 328`), and the row menu's "Sync: Timecode" becomes "Sync: TC" (`show_table.clj:562`).
- **One Stop.** The stream button reads "Stop output" (`toolbar.clj:307`).
- **Zone group text.** In the New Zone Group window, "Zone groups help organize zones…" becomes "A group is a set of lasers cues can draw on" (`zone_group_editor.clj:109`).
- **Graphics tag.** Its tooltip says it doesn't add the laser to the Graphics group, until Q1 is answered (`projectors.clj:293`).
- **Documentation.** Help → Documentation and About's button open the README tour (`menu.clj:563-564`).
- **Rekordbox import.** The Shows header gets "Import from rekordbox…" (`shows.clj:93-98`, `:rekordbox-import/open`), and the inspector's "(File menu)" lines become that button (`inspector.clj:211, 232-238`).
- **Shows hint.** Add a hint under the Shows header: "Double-click: play · ⌘E or right-click: edit" (`shows.clj:84-134`).
- **Full effects grid.** Grey Tap reactions with a reason when no effect cell is free, as Add Morph does (`views/tabs/vibes.clj:179-186`; `vibe_controls.clj:158-165`).
- **Reaction names.** Each reaction name on the Vibes tab opens its cell (`views/tabs/vibes.clj:200-203`).
- **Cell menus.** An empty effect cell drops Copy Effects and Clear Cell, and Clear Cell goes last on cue cells too (`grid_cell.clj:323-344, 488-530`).
- **Renaming.** Editor titles get ✎ and a "Double-click to rename" tooltip (`inline_edit.clj:56-91`). Edit → Copy and Clear Cell are disabled outside the Grid and Effects tabs (`title_bar.clj:128-144`).

## 7. Screens not captured

- **The Target menu, open.** Shows how many rows it has (Inherit, All, zones, New zone, about 12 groups, Combine ▸, Pin). Grid → click "3", or Edit Cue… on C3 → Target chip.
- **Remove… on a laser that cues are pinned to.** Shows the details line and the replacement choice. Send C3 to Stage Left, then Projectors → Stage Left → Remove….
- **A Shows row's right-click menu.** Shows (with two shows) → right-click a row.
- **The timeline editor with its browser open.** In the timeline editor, the browser toggle at the top right.
- **Tap reactions open, and where the new cell lands.** Vibes → Row A → FLASH effects → Tap reactions ▾ → Strobe, then the Effects tab.
- **Pop-ups not seen.** Configure Triggers… with two bindings listed; a Perform pad's right-click menu; a map pad's Edit maps….
- **The Graphics split in action.** Zone Groups → Graphics after ticking the Graphics tag on Stage Left (expected: still "0").

## 8. Questions for the owner

1. Should the Graphics and Scans the audience tags become the same thing as the Graphics and Crowd Scanning groups, with the audience rule unchanged? Or should both stay, with the tags renamed? This needs your yes: it is audience gating.
2. Should a double-click on a show row edit it, as on the Grid and Effects, or play it, as now?
3. Do you want a multi-cell selection on the Grid (target, item effects, copy)? Or should batch work stay with column defaults and vibes? A saved row default would be Tier 2.
4. May Perform's Intensity meter become fader 1 on screen, a virtual controller? There would still be two faders (V5).
5. Removing a laser presets "Replace references with: All". Keep All, or preset "Clear (inherit)"? All widens where those cues draw.
6. Should Help → Documentation open the README tour (the user docs) instead of `docs/`?
7. Which words win: Sync or Follow, TC or MTC? And is "pinned" a word you want users to learn?
