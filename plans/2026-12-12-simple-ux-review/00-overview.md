# Simple-UX review of every screen (2026-12-12)

**Status:** Review (2026-12-12)   **Last verified against:** e0d107f1
**Depends on:** none   **Supersedes:** none   **Related findings:** 2026-12-03-ux-review FR-4, FR-10, FR-13, HX-1, HX-3, HX-7, HX-9, HX-10, HX-12, HX-13, TA-3, TA-7, TA-11, TA-12

## Start here

The owner's lens: **a simple UX first**, with every important feature still easy to change, for a lighting or VJ user who isn't a programmer. Six read-only reviewers (main tabs ×2, menus and toolbar, editors, small dialogs, consistency across screens) and the orchestrator went through 40 headless screenshots of the app in test mode, taken by the UI gallery (`clj -M:<platform>:dev:test-ui-headless:ui-gallery`, `dev/laser_show/ui_gallery.clj` on branch `ui-gallery/tool`; `index.md` there says what each shows). They judged pixels, and read code only to name a control.

Two corrections to what the reviewers reported, checked in the code:
- The µs frame times in the status bar and the preview header, and Help's two Reload items, are dev mode only (`views/status_bar.clj:238`, `views/components/preview.clj:422`, `views/components/title_bar.clj:200`). The gallery ran with `laser-show.dev=true` then; it now runs with dev mode off. Those findings are dropped.
- "IDN Stream Logging", "Zone Routing Debug" and "Save State Debug…" do show to users (`title_bar.clj:174-200`).

Much of this agrees with the 2026-12-03 review and its five plans; §2 marks what is already planned, what was seen there but has no plan, and what is new. **Next:** the owner's answers to §5, then the Tier 0 list (§4), which needs none.

## 1. The five things that most hurt a simple UX

| # | Problem | Screens | Seen before | Planned |
|---|---|---|---|---|
| S1 | **No obvious path to light.** Light needs a laser's On box (Projectors), the small grey Stream at the far right, and a playing cue. ▶ is large at the left and lights nothing on its own; "Not streaming" is an error-red pill at every launch | `tab-grid`, `tab-projectors`, every toolbar | FR-4, FR-10 | the red: honest-status P1 ("grey for off"); the words: dark-means-dark P4; a Go Live control and a first-run checklist: **none** |
| S2 | **Eight flat tabs, setup last, and Zone Groups overlaps Projectors.** The Projectors strip already holds the group matrix and "+ Group"; the Zone Groups tab opens about 75 % empty ("Select a group…" twice) | `tab-zones`, `tab-projectors-none-selected` | FR-13, TA-12 | **none** |
| S3 | **One thing, many names.** Where a cue draws: Zone Groups / Target / Inherit / Reroute / default target. Laser / projector / output. Sync / Follow / TC / MTC / Timecode. Pattern / STEP / ZONE PATTERN under a "KEYFRAME ANIMATION" header. Project vs show | all | HX-3, TA-7 | the glossary pass, waiting on 2026-12-03 Q14 |
| S4 | **Colours don't mean one thing.** The destructive "Remove Intro?" confirm has a green OK; Close is green in most dialogs (two green buttons in one); red and green are also the Right and Center group colours; Settings turns things on five ways (buttons, checkboxes, Start Server) | `dialog-confirm`, `dialog-trigger-editor`, `tab-settings--scroll-1` | HX-1, HX-10 | partly in honest-status P1; the button rule: **none** |
| S5 | **Dense panels that put rare settings beside common ones.** The selected laser's three columns (Configure, Test & calibration, Safety zone; "Copy to…" cut off), the Vibes editor (vibes, global controls and faders, ten option rows), the timeline editor's ~25 unlabelled icons | `tab-projectors`, `tab-vibes`, `dialog-timeline-cue-editor` | HX-7, TA-11 | **none** |

## 2. Findings by screen

Severity is how much it hurts a new user. "Seen" names the 2026-12-03 finding where one matches.

### Toolbar and tab bar
- **High** · Play and Stream are two "go" controls far apart (S1) → a large, labelled **Go Live** toggle beside ▶; grey dot when idle, red only for a fault. Seen FR-4.
- **Med** · The Link button is an icon only (`||||≡`, reads as ☰); "Trigger: Default" is jargon (Default = each cue's own mode); Stop turns green while playing; Retrigger's ⟳ reads as refresh. → Labels: "Link", "Pad mode: Per cue / Toggle / Restart", a neutral Stop. Seen FR-10.
- **Med** · The trigger-mode list opens in light system styling, unlike every other menu (`menu-trigger-mode`).
- **Med** · The active tab shows only as a thin line and a slightly lighter fill.
- **Low** · A divider after the Link button has nothing beside it.

### Grid and Effects
- **Med** · The Pattern chip bar wraps to two rows of jargon, with "STEP" alone in capitals → one "Pattern: As set ▾" with a line per choice.
- **Med** · Empty cells don't look fillable; the hint line is tiny grey → a faint "+" on hover.
- **High** · The column number opens an untitled target menu, and nothing shows the number can be clicked (`menu-grid-column`) → header "Column 1 plays on:", "Default (all lasers)" for "Inherit (All)", a ⚠ on Crowd Scanning, a hint for "Combine". Seen TA-3.
- **Med** · The cell menu puts Edit Cue… third, after Copy and Paste, and four learn items fill half of it → Edit first, then Copy / Paste / Clear, then one "Controls ▸" submenu. Its shortcuts sit in the labels ("Copy Cue (⌘C)") where the Edit menu right-aligns them. Seen HX-13.
- **Med** · The starter effect chain sits in D1 with rows A–C empty, and the Effects grid looks exactly like the cue grid → effect cells get their own tint.

### Perform and Vibes
- **Med** · "Right-click to learn" is printed on all 14 pads → once, or on hover. Intensity and Morph look like flat buttons; "not wired" is jargon. "Back to show" looks disabled and its tooltip says "Re-Enable Automation".
- **High** · The Vibes editor holds the vibe list, the global CONTROLS and FADERS learning (not per vibe, and on Perform already), and about ten option rows; its left column overflows → keep the list and the editor, move the learning to Perform.
- **Med** · "Tap reactions ▾" appears twice (the vibe's and the slot's); "BED", "FX set", "Decay / Gate / Sustain" are jargon; the cells' vibe dots have no legend.
- **Med** · "Allow audience cells" is a safety setting worded vaguely as a small checkbox → "Allow cues aimed at the audience (needs an audience-safe setup)". (Wording only: the gate itself is safe-by-default's.)

### Shows
- **High** · Edit and Delete exist only in the row's right-click menu (`views/components/show_table.clj:462-500`) → an Edit button for the selected row, or "double-click to edit".
- **Med** · The Sync column is three tiny toggles and a ⚠ on every row; Duration and TC start are cut off ("≈0:..", "00..."); the empty state is small grey text under ten column headers.

### Projectors, Zone Groups, Settings
- **High** · Empty rig: ◀ ▶, nine groups, "+ Group", Middle laser and Split width crowd out Scan and Add Manual… → one centred empty state. Seen FR-13.
- **High** · Selecting a laser covers the group matrix with its setup panel, so its groups can't be seen → group checkboxes inside the laser's panel (S2).
- **High** · The setup panel is three dense columns, with "Copy to… / Mirror to…" cut off → sections, common first (Connection, Test, Safety zone), rare folded (Fit guard, Identity).
- **Med** · Red "Remove…" sits under the calibration effects, as if it removed one → "Remove laser" in the panel's header. The two-item calibration list carries a full Copy/Cut/Paste/Delete/Group bar.
- **Med** · The group matrix marks membership with 8 px squares and 1 px dots, and doesn't say which cells can be clicked. Seen HX-7.
- **High** · Zone Groups opens with nothing selected, about 75 % empty; "Show default target: [All]" is a pill with no affordance → select All by default, "Cues with no target play on: All ▾".
- **High** · Settings is one 2,400 px page with faint section headers → a section list (Sync, Inputs, Output). Ableton Link leads with "Connect Carabiner" → one "Sync with Ableton Link" switch.
- **Med** · Five ways to turn a card on; three latency fields with different sign rules; the add-ons card shows a raw temp path.

### Editors
- **High** · The cue editor has two "Target:" controls (the preset's, and the cue's in the footer) → "This shape draws on" and "Whole cue draws on".
- **High** · The item effects list is bottom left and the bank it adds from is right, under the preset's settings → "+ Add effect" in the list.
- **Med** · Each list has six tiny buttons (New, Group, Copy, Cut, Paste, Delete), with red Delete the loudest thing on screen → "+ Add" and Group; the rest in a right-click menu. Seen HX-10.
- **Med** · The effect editor's "∿" toggle has no label; "Until moved" means the value before the fader is touched; Keyframes sits far from its parameter.
- **High** · The timeline editor's toolbar is about 25 controls, mostly unlabelled icons; its properties column is cramped and cut off beside a mostly empty Effects pane; "Lock the tempo to follow timecode." shows in orange with Follow off.
- **High** · The zone pattern editor leads with "KEYFRAME ANIMATION [Enable]"; "Moves: Automatic / The All picture / What's already in those places" can't be read without the docs; the Step Grid editor repeats its settings (Rate, Offset, Step on, Restart on, Moves) → fold the step grid into the pattern editor; "Start from" becomes "Fill with…".

### Small dialogs
- **Med** · Main buttons disabled with no reason: Add Projector, Create Group, Quantize. Seen HX-9.
- **High** · The trigger editor's "No controls learned yet" says nothing about what to do → "Click Learn, then press a pad, key or OSC control". Its two green buttons (Learn, Close).
- **High** · rekordbox import starts with two empty tables, the Sync choices and a disabled "Copy offset list" before any library is read; its Tracks placeholder names the wrong pane; "Apply" → "Import shows".
- **Med** · Unsaved changes is cramped (buttons on the subtitle's row); Quantize has no heading; the ILDA export's copy is written for engineers; "It goes from the grid." on the confirm.
- Fine: About (add the version), New Zone Group (hide "Hex" behind Custom…), Add Projector's layout.

### What works
Cancel left and the main button right in every dialog; one dark theme; Perform's hierarchy; the Vibes checklist ("✓ Make cues… ○ Learn the five controls"), the model for a first-run checklist.

## 3. Features ranked (unplanned only)

| # | Feature | Fixes | Size | Tier |
|---|---|---|---|---|
| 1 | **Go Live and a first-run checklist:** a labelled output toggle beside ▶, and the Vibes checklist's pattern on every tab until first light (Add a laser → Turn it on → Go live → Click a cue) | S1 | M | 1 (views, a sub over existing state) |
| 2 | **Lasers tab:** Zone Groups merged into Projectors, group checkboxes in the laser's panel, sectioned setup, one empty state; tabs ordered Setup · Build · Play | S2, S5 | L | 1 (views; `[:ui :active-tab]` values change) |
| 3 | **One button rule:** green = the one main action, red = destroy and named for it, neutral Close; one on/off switch per Settings card | S4 | M | 0–1 |
| 4 | **Lighter editors:** one Target per level, "+ Add" beside each list, clipboard actions to right-click, the step grid inside the pattern editor, a grouped timeline toolbar | S5 | L | 1 |
| 5 | **Vibes split:** global learning to Perform, plain slot names, one Tap reactions | S5 | M | 1 |
| 6 | **Settings navigation** and one Link switch | S5 | M | 0–1 |

## 4. Tier 0 quick wins (labels, layout, CSS)

- `dialog-confirm`: the confirm button names the action and is red.
- Disabled main buttons say what's missing (Add Projector, Create Group, Quantize).
- Trigger editor: the empty text says how to learn; Close not green.
- Quantize gets a heading and one line; the timeline's "1 clips"; "Lock the tempo…" only when Follow is MTC or CDJ.
- rekordbox import: the Tracks placeholder; "Apply" → "Import shows".
- Cell menu: Edit Cue… first; "Export .ild…" → "Export as ILDA file…"; one shortcut style.
- Column menu: a title and "Default (all lasers)".
- The trigger-mode list in the dark menu style; "STEP" in the chips' case.
- Perform: "Right-click to learn" once, not on every pad.
- Help: the three debug items only in dev mode.
- Unsaved changes: buttons on their own padded row.

## 5. Questions for the owner

| # | Question | Options | ★ | Blocks |
|---|---|---|---|---|
| U1 | Should **Zone Groups** become part of the Projectors tab (renamed **Lasers**), with the tabs ordered Setup (Lasers, Settings) · Build (Grid, Effects, Vibes, Shows) · Play (Perform)? | A merge and reorder (a larger Lasers tab, one place for groups); B reorder only; C as today | ★ A: one place to see a laser and its groups | feature 2 |
| U2 | What should start output? | A one **Go Live** toggle beside ▶, Stream's job, labelled (▶ still plays cues); B ▶ also turns output on (one button, but playing without lasers needs another way); C as today | ★ A: keeps ▶ safe to press with nothing connected, and makes the one step that lights the room visible | feature 1 |
| U3 | Where do IDN Stream Logging, Zone Routing Debug and Save State Debug go? | A dev mode only; B Settings › Diagnostics; C as today | ★ A: users never need them | Tier 0 list |
| U4 | The button rule: green only for the one main action, red for destroy (named for it), Close neutral? | A yes; B green for every confirm, as today | ★ A | feature 3, Tier 0 list |
| U5 | Move the five controls' and two faders' learning off the Vibes editor to Perform, where the pads already are? | A move; B keep both; C keep on Vibes only | ★ A: the Vibes tab is then only about the vibes | feature 5 |
| U6 | Fold the Step Grid editor into the Zone Pattern editor? | A one editor; B keep two, each setting in only one | ★ A: one place for a pattern's settings | feature 4 |

Reply all ★, or name the ids you'd change.
