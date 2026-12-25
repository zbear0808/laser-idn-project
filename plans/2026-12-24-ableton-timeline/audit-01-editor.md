# Audit 01: the timeline editor today (not automation, not Ableton itself)

Read and grep only, at 3feab8305. Nothing was run, so behaviour below is what the code says.

Short paths: `T/` = `src/laser_show/views/components/visual_editors/timeline/`, `E.clj` = `.../visual_editors/timeline_editor.clj`, `H.clj` = `src/laser_show/events/handlers/timeline.clj`, `M.clj` = `src/laser_show/timeline/model.clj`, `L.clj` = `src/laser_show/timeline/layout.clj`, `KT` = `src/laser_show/views/key_triggers.clj`, `KB` = `src/laser_show/input/keyboard.clj`, `DLG` = `src/laser_show/views/dialogs/timeline_cue_editor.clj`, `COMMON` = `src/laser_show/views/dialogs/common.clj`.

The editor is its own non-modal window: `dialog-stage` with its own Scene (COMMON:155-174), opened per library show (DLG:120-129).

## 1. Keyboard

### 1.1 Routing order
1. **Scene capture filter** (KT:75-76, installed on this window too, COMMON:174). `keyboard/decide` (KB:37-57) makes a press a *perform trigger* (consumed) when the key is bound and not claimed (KB:53). It passes it on when: typing in a text input, triggers off, or Ctrl/Alt/Meta held (KB:50-51). **Shift is not in that list**, so Shift+bound-key still triggers.
2. **Claimed** = the window keys `#{:space :f9}` (DLG:127, KT:42) or a key claimed by the focus owner or an ancestor. The lane canvas claims `space escape delete back_space left right enter b` (E.clj:531). A key learn (`:press`) captures even claimed keys (KB:53).
3. **Canvas `on-key`** (T/canvas_input.clj:248-319). Only while the canvas has focus: it takes focus on press (`.../canvas_interaction.clj` `:on-mouse-pressed`). Right after opening the window, canvas shortcuts do nothing until a click.
4. **Scene bubbling handler**: undo/redo (COMMON:95-105) then `handle-transport-key` (DLG:107-117), which skips typing targets and Ctrl/Cmd.

So **any bound letter, digit, Up/Down, Home etc. fires a cue while the timeline has focus** (tested on purpose: `test/laser_show/ui_test/keyboard_trigger_test.clj` `bound-key-works-in-the-timeline-window-test`). Any new single-key editor shortcut (Ableton's 0, Z, X, A, F) must be claimed, or it collides with a user binding. No default keyboard bindings were found in `src/`.

### 1.2 Shortcuts in the editor
(⌘ means Shortcut: ⌘ on macOS, Ctrl elsewhere.)

| Key | Does | Handled at | Focus rule |
|---|---|---|---|
| Space | toggle play/pause | canvas_input:256; DLG:112 | window key, never a trigger; not while typing |
| F9 | record toggle | DLG:113 | window key |
| Esc | cancel drag → clear automation time selection → close envelope lane → clear clip selection and range | canvas_input:259-264 | canvas; header/take rename fields cancel their own (T/header.clj:191-194) |
| B | draw mode (no modifiers) | canvas_input:266 | canvas |
| ⌘D | duplicate selected clips | canvas_input:269 | canvas; not consumed with no selection |
| ⌘U / ⇧⌘U | quantize / quantize settings | canvas_input:275-279 | canvas |
| ⌘E | split selected clips **at the insert cursor**, unsnapped | canvas_input:281-285 | canvas |
| ⌘↑ / ⌘↓ | swap take in the time range | canvas_input:287-291 | canvas; needs a range |
| Enter | comp the take-lane range into main | canvas_input:293-295 | canvas |
| ⌘A | select all *shown* items | canvas_input:297-302 | canvas |
| Delete / Backspace | delete automation time selection, else selected clips | canvas_input:304-307 | canvas |
| ← / → | nudge selected clips 1 beat; Shift: 0.25 beat | canvas_input:309-317 | canvas |
| ⌘Z, ⇧⌘Z, ⌘Y (Ctrl too on mac) | undo / redo | COMMON:95-124 | scene bubbling; text fields undo themselves first (`views/components/commit_field.clj:26-40,97`) |

### 1.3 Main-window shortcuts that do *not* exist here
Menu accelerators belong to the main window's scene (`views/components/title_bar.clj:61-228`): ⌘N, ⌘O, **⌘S/⇧⌘S**, ⌘C, ⌘V, Delete (Clear Cell), Space, **Esc = E-STOP** (:160), R (Retrigger), ⌘P, F11. The editor scene only adds undo/redo and Space/F9 (COMMON:155-168). So Save and keyboard E-STOP don't work while the editor window has focus. This needs a live check, and matters for any plan that reassigns Esc.

**Nudge quirk (from code):** nudge goes through `:move-clips` with the snap options (H.clj:407-411, :149-157), and `move-clips` snaps the target (M.clj:691-704). With snap on and a grid coarser than twice the step (e.g. 1 bar), ←/→ round back and nothing moves. No test found.

## 2. Mouse

### 2.1 Selection model
Three separate things:
- **Item selection**: a set of clip ids (H.clj:282-296).
- **`:range`**: one track or one take lane only (H.clj:349-366). It clears the item selection. It is used only to comp and swap takes. Delete, ⌘D, ⌘E and copy don't act on it.
- **`:auto-selection`**: a time span across several *automation* lanes only (H.clj `handle-select-automation`).

Plus the **insert cursor** `:cursor-beat` and one selected track (H.clj:323).

**There is no Ableton-style time selection across tracks for clips.**

### 2.2 Canvas (T/gesture.clj, T/canvas_input.clj)
| Gesture | Result |
|---|---|
| Click clip | select + select its track (canvas_input:92-98). **Does not move the insert cursor** |
| ⇧ / ⌘ click clip | add / toggle (gesture:~206-212) |
| Drag clip body | move (multi-clip if selected); ⇧ = no snap (gesture:354). Changing track/take lane works only for a single clip (gesture:359-374) |
| Drag clip edge (6 px) | trim start/end, content stays put (M.clj:233-254) |
| Alt-drag on a lane or clip; drag in a take lane | one-track time range (gesture:27-38, :188-192) |
| Drag from empty lane | marquee over items; ⇧/⌘ additive (gesture:229, :239-257) |
| Click empty lane | clear selection (unless ⇧/⌘), set snapped cursor, select track (canvas_input:101-105; H.clj:327) |
| Click take lane with no drag | comp that take into an existing main range, else set cursor (canvas_input:137-163) |
| Double-click | only adds automation points. On a clip or empty lane: nothing |
| Right-click clip | Quantize, Quantize Settings, Split at Cursor, Copy to Main Lane (take clips), Delete (canvas_input:199-246). "Split at Cursor" uses the cursor, not the clicked beat |
| Right-click elsewhere | nothing (canvas_input:228-246) |
| Hover | cursor shape, automation readout (canvas_input:178-197) |
| Drag under 3 px | a click (gesture:14) |

Not present: ⌥-drag copy, ⌘-drag to bypass snap on clips (⇧ does it; automation lanes use ⌘, gesture `moved-beat`/`snapped`), slip content, stretch, fades, clip activator, rename clip.

Clips may **overlap** on one track, drawn hatched and both playing (`T/draw.clj:151-168`). Ableton replaces the overlapped part.

### 2.3 Ruler, loop brace, end marker
- Click or drag the ruler: seeks, unsnapped, including during playback (canvas_input:100; gesture `:scrub`; H.clj:593-600). The cursor follows.
- Loop brace: the 6 px bottom strip of the ruler (L.clj:16-32, `hit-test` :687). Drag to move or trim, snapped. No drag-to-create: the brace appears after the Loop toggle (default 0-4 beats, M.clj:256-258) or inspector fields.
- End marker (only when not looping): drag sets `:timeline/length`.
- No ruler drag-zoom, no locators/markers, no ruler context menu.

### 2.4 Scroll and zoom (E.clj:408-420)
⌘/Ctrl+wheel zooms at the pointer (±15 %). ⇧+wheel or mostly-horizontal scrolls horizontally, otherwise vertical. Two scroll bars. No pinch (ZoomEvent) handler, no middle-drag pan, no zoom keys.

### 2.5 Track headers (T/header.clj)
- Click selects one track (:367-373); double-click renames.
- Controls per row: colour strip, indent, folder chevron, name, automation re-enable, Target chip, takes toggle ≡, arm ●, mute M (:346-420).
- Drag reorders: before/after, or into a folder (:347-348; `views/components/list_dnd.clj:144-195`).
- Track menu (:121-154): Rename, Mute, Target, Records, Colour, take-lane items, Add Fader Curve, Add Track Inside (folder), Delete.
- Curve-track menu (:106). Take menu (:439-475): Rename, Audition, Use Whole Take, Duplicate, Insert, Move Up/Down, Delete.
- Header column corner: Automation Arm, Re-Enable All, + track (:539-575).

## 3. Transport, loop, grid, follow, zoom

- **Play**: toggle = pause/resume (H.clj:582-587). A fresh start plays from the cursor (`start-beat`, H.clj:554-561). Resume continues from the pause position, so a lane click made while paused is ignored (only a ruler seek moves it). Ableton's Space stops and restarts from the insert marker, with ⇧Space to continue. Neither exists here.
- Toolbar: back to start, play/pause, stop, record controls (T/toolbar.clj:300-314). Play, stop and seek are disabled for shows that chase MTC or CDJs (H.clj `unless-chasing`).
- **Loop**: toolbar toggle (:407) and inspector start/length. No ⌘L "loop the selection", no key.
- **Snap**: magnet toggle plus combo: 1 bar … 1/64, or 1 frame / 1/4 s / 1 s / 5 s in time mode (toolbar:33-41). Default 1/16 = 0.25 beat (`timeline/editor_defaults.clj`). No keys, no triplets in snap, no adaptive or fixed-width grid.
- **The drawn grid ignores the snap value.** Grid lines come from zoom-based ruler ticks (L.clj:335-343, :388-420).
- Ruler Bars or Time; 4/4 only (L.clj:344-352).
- **Quantize**: ⌘U or menu, with grid (incl. triplets), amount, starts/ends; Record Quantization (`timeline/quantize.clj`; H.clj `quantize-selection`; M.clj:744).
- **Follow**: on by default, page-flips with a 10 % lead (E.clj:337-349). A wheel or scrollbar scroll turns it off until re-toggled (E.clj:445-448). Toolbar only (:412).
- **Zoom**: 2-400 px/beat (L.clj:34), starts at 50; slider, −/+, Fit (toolbar:422-440; L.clj:282-306). No zoom-to-selection or zoom-back.
- View zoom and scroll are view-local and reset on show change or reopen (E.clj:38, :593-595). Prefs (snap, panels, detail height) are session-only (`state/domains.clj:203`).

## 4. Edit operations

| Operation | Exists | Works on | Pure fn |
|---|---|---|---|
| Split | ⌘E, clip menu | selected items at the cursor | `split-clips`/`split-clip` M.clj:769-803 |
| Cut / Copy / Paste | **none** in the timeline (`state/clipboard.clj:6`; no key at canvas_input:248-319) | n/a | n/a |
| Duplicate | ⌘D only (not in the clip menu) | selected items, offset by their span | `duplicate-clips` M.clj:760-767 |
| Delete | Delete, menu, inspector | selected items (+ partners), or automation time | M.clj:1013; H.clj:303 |
| Move / nudge | drag, arrows, inspector Start | items | `move-clips` M.clj:691 |
| Trim | edges, inspector Length | one item | M.clj:233-254 |
| Quantize | ⌘U | items | M.clj:744 |
| Consolidate | **none** | | |
| Mute | track or folder only (`:set-track-muted` M.clj:1058). No clip deactivate (`:enabled? false` dims, T no op) | track | M.clj:144 |
| Solo | **none** | | |
| Group | **no** ⌘G; "+ folder" and drag into it | tracks | `add-track` M.clj:818, `move-tracks` :834 |
| Delete track | header menu only, no key | track/folder | `delete-tracks` M.clj:805 |
| Duplicate track | **none** | | |
| Insert/delete time, loop selection | **none** | | |

**⌘D quirk (from code):** the selection stays on the originals (H.clj `prune-selection` :121-147 only filters it; `duplicate-clips` sets none). A second ⌘D puts more copies on top of the first ones instead of chaining them. Ableton moves the selection to the copy. No test of a repeat found.

**Split gap:** clicking a clip doesn't move the cursor, so "click in a clip, ⌘E" doesn't split there. The user must set the cursor first (empty lane or ruler), then select the clip. ⌘E with only a range selected does nothing.

Every edit goes through `model/apply-op` (M.clj, ops listed at :1094-1110) as one `:timeline/apply-op`, one undo step.

## 5. Browser, device chain, inspector

Layout: `border-pane` with toolbar on top; centre = header column (220 px, L.clj:22) + lane canvas + scroll bars; **right = browser; bottom = detail panel** (E.clj:~459-588). Ableton has the browser on the left.

**Browser** (`T/browser.clj:18-60`)
- Fixed 280 px (`css/timeline.clj:221-223`). Toggled by one toolbar button (toolbar:444); no key, not resizable; auto-opens for an empty show (`events/handlers/shows.clj:49`).
- Two stacked sections: PRESETS tabs Geometric/Wave/Beam/ILDA/Text/Abstract (`views/components/preset_bank.clj:12-20`), and EFFECTS tabs (`views/components/effect_bank.clj`). ILDA tab: import, built-in test patterns, files in use.
- Buttons in a flow pane (`views/components/tabbed_bank.clj`): **no search, no tree, no favourites, no preview, no list of shows, grid cues, saved clips or files.**
- Click preset: clip at the cursor on the insert track; cursor moves to its end (H.clj:469-489). Click effect: adds to the selected clip/track.
- Drag preset onto lane/clip/header; effect onto clip/lane/header/device chain (`T/drop.clj:26-80`), with ghost/highlight preview (E.clj `draw-drop-preview!`).

**Detail panel** (E.clj `detail-panel`, ~375-405): height 160-600 px by dragging its top edge, default 300 (L.clj:307-333); one toolbar toggle; no key, no Clip/Device view switch.
- **Inspector**, left, fixed 300 px (`T/inspector.clj:408-426`): clip (name label, start, length, track, Target, preset params), multi-clip (count + Delete), track/folder (Target, Muted, colour swatches), or timeline (length, tempo lock, timecode, sync, loop) (:125-200, :201-229, :327-406).
- **Device chain** (`T/device_chain.clj`): effect cards with on/off, Automate menu, move left/right, remove, params; drop inserts at position. Effects on clip, track or folder; no master chain. Cards can't be collapsed, copied or dragged to reorder.

**Toolbar** tucks units into a » menu when narrow (T/toolbar.clj:`toolbar-units`, `tuck-bar`).

## 6. Track model

- Shape: `{:id :type :name :collapsed? :target :color}` (M.clj:30-41), folders `{:type :group :items []}` nested (M.clj:818-832), plus `:muted?`, `:effects`, `:takes`, `:takes-shown?`, `:record {:input}`, `:curve-of`.
- Items are a flat list with `:track-id`, `:timeline/start`, `:timeline/duration`, `:timeline/offset`, `:take-id` (M.clj ns doc).
- Colour from an 8-colour palette (M.clj:21); **clip colour = track colour**, no per-clip colour. Folders have no colour control.
- Arm: per leaf track, needs a Records input first, locked while recording (T/header.clj:265-290). No exclusive arm.
- Mute: track or folder (folder mutes descendants, M.clj:144). No solo.
- Rows: fixed heights 36 track, 26 folder, 30 take, 96 automation (L.clj:16-32). **No resize, no unfold per track** (only folder collapse; folder row shows summary bars). No master or return tracks. One automation "envelope" lane at a time for clips (`L.clj:175` `with-envelope-row`).
- Takes: lanes, audition ▶, comp by range + Enter or click, ⌘↑/↓ swap.

## 7. Tests

| Area | Namespace (deftests) |
|---|---|
| Keys, menus, press/release/hover (pure) | `views/components/visual_editors/timeline/canvas_input_test` (27) |
| Gestures (pure) | `.../gesture_test` (23), `.../drop_test` (14), `.../inspector_test` (12), `.../param_readout_test` (1), `.../recording_test` (2), `.../timeline_editor_test` (3) |
| Edit ops | `timeline/model_test` (68), `take_edits_test` (13), `takes_test` (8), `takes_walk_test`, `quantize_test` (7) |
| Layout, hit-test, zoom maths | `timeline/layout_test` (35) |
| Events | `events/timeline_handlers_test` (79) |
| Transport, chase | `timeline/playback_test` (27), `transport_walk_test` (3) |
| UI (TestFX) | `ui_test/timeline_editor_test` (47), `takes_test` (11), `timeline_toolbar_test` (9), `timeline_automation_test` (8), `timeline_record_test` (22), `timeline_visual_test` (1 screenshot), `keyboard_trigger_test` (`bound-key-works-in-the-timeline-window-test`, `timeline-window-keeps-its-own-space-test`) |

Not found in a grep of the editor UI tests: wheel zoom/scroll, follow page flips, ⌘D from the UI, arrow nudge.

## 8. Gaps versus Ableton, in short
1. No clip time selection (across tracks or within one), so no split-at-selection, loop-selection, consolidate, insert/delete/duplicate time.
2. No cut/copy/paste of clips or tracks; no ⌥-drag copy.
3. Insert marker isn't set by clicking in a clip; ⌘D doesn't advance the selection; overlaps stack instead of replacing.
4. Space = pause/resume, not stop/restart; no ⇧Space.
5. Grid drawing ignores snap; no ⌘1-4 grid keys, ⌘L, 0, Z/X, +/−, follow key, ⌘R, ⌘G, ⌘J, ⌘T.
6. Browser: right side, fixed width, button grid, no search or library tree.
7. No solo, clip deactivate, track height resize or per-track unfold.
8. Bound perform keys share the keyboard with the editor; no ⌘S or Esc E-STOP in the editor window.
