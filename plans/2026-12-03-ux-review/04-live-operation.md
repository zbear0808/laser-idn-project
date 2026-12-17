# UX review 04: Running the show live (Grid, Effects, toolbar and status)

**Status:** Review (2026-12-03)   **Last verified against:** 426648c2

## 1. Summary

Busking from the Grid gets the basics right. One click plays or stops a cue, cues held by Stop are drawn honestly, Escape stops from anywhere, and the toolbar counts the lasers that stream and turns red on an error. The weak spot is the stop path. The two visible stop controls (■ and Space) are toggles, the one stop-only key (Escape) is hidden, and BLACKOUT is only on Perform. Worse, after any Stop or BLACKOUT, a single new cue start (a click, a key, a pad, or Space) relights every cue that was held (LV-1, LV-2).

What a click will do is also hidden. Double-clicking to edit plays or stops the cell first. A Retrigger cue can't be stopped from its cell. Cells fire on mouse release. Undoing a mid-show slip changes what plays (LV-4 to LV-6, LV-8). The states Jo must see from the booth show only on Perform, only in a tooltip, or not at all: BLACKOUT, Show Lock, no output, a learn waiting, a lost laser or MIDI pad (LV-3, LV-7, LV-9, LV-12).

Of the earlier pain points, P1, P3, P5 and P8 are still open, and P6 is half fixed.

## 2. Persona and method

**Jo** runs lasers for a 3-hour club night from a dark booth. Jo has a mouse, a keyboard and a MIDI pad, and busks mostly from the Grid and Effects tabs, glancing at the screen between looks at the room. At a glance, Jo needs to know what is lit, what a press will do, and how to go dark now.

**Journeys walked** (in code, checked against the screenshots):
- (a) Start of the night: are all the lasers out, what plays, what does a click do.
- (b) Busking: start, stop, layer, switch effects on and off, type and tap the BPM, retrigger, the trigger modes.
- (c) A slip: the wrong cell, the wrong effect, an accidental drag or Delete, and its undo.
- (d) Emergency dark, from the Grid and from Perform.
- (e) A laser and a MIDI pad lost mid-set.
- (f) Perform and vibe mode as they are today (a re-check only).

**Screens read:**
- populated/: grid.png, effects.png, perform.png, perform-hit-held.png
- small-1280x800/: grid.png, effects.png, perform.png
- first-run/: grid.png, perform.png, menu-transport.png
- menus/: grid-cell-filled.png, grid-cell-empty.png, effect-cell-filled.png, effect-cell-empty.png
- extra/: grid-with-one-laser-erroring.png, projectors-laser-error.png, grid-learn-in-progress.png, preview-pane-target-picker-inline.png, open-broken-project.png
- the 979c6c8 captures in mockups/today/: 01-grid.png, 03-perform.png, 03b-perform-hit-held.png, 04-effects.png

Two caveats about the captures:
- They come from a `:dev` build. The status bar's frame times are hidden in a release build (status_bar.clj:274), so some of the truncation in the screenshots won't happen there.
- The per-laser preview panes in populated/ were set by the tour script, not by default (plans/2026-12-03-ux-review/screens/scripts/02-populate.clj@0a8f7d78:60-64).

**Code read:**
- Views: toolbar, status_bar, root, and the menus in components/title_bar.clj. Components: grid_tab, grid_cell, drag_drop_cell, preview, vibe_pads, vibe_strip, slider_meters, target_control, key_triggers, keys. Tabs: grid, effects, perform.
- Event handlers: grid, effects, timing, history, input, menu, connection, triggers, vibes; also events/show_lock.clj.
- Engine and state: vibes/engine, faders, watchdog; animation/cue_timing; state/history.
- Output: backend/multi_engine, output_runtime, output_errors; idn/driver, hello.
- Input: input/keyboard, learn, devices.
- CSS: css/grid_cells, layout, vibes.

**Click counts for journey (b)** (Grid tab, mouse):

| Task | Actions | What Jo sees |
|---|---|---|
| Start a cue | 1 click (fires on release) | the cell turns blue with a glow; "Playing: B2 Spin star" at the bottom left; the preview |
| Stop it (a Toggle cue, the default) | 1 click | the cell goes grey again |
| Stop it (a Retrigger cue, or Trigger: Retrigger) | Trigger ▾ → Toggle, click the cell, Trigger ▾ → Default: 5 | the first click restarts it, and nothing says why |
| Layer two cues | 2 clicks | both blue; the status bar names two cues, then "+N" |
| Switch look A → B | 2 clicks (stop A, start B) | a dark gap or a doubled frame between them |
| An effect on or off while busking the Grid | Effects tab, click, Grid tab: 3 | the cell turns blue on the Effects tab only |
| Type a BPM | click the 60 px field, type, Enter: 3 | the field |
| Tap the tempo | 2 or more clicks on TAP | the BPM changes from the 2nd tap; the beat squares jump |
| Retrigger everything | 1 click on ↻, or R | every cue and the beat restart at the click |

**Prior work re-checked** (IDs from plans/2026-11-21-live-performance-ux/designs/00-pain-points.md@5257d6b5 and plans/2026-11-07-improvement-review/01-views-ui.md@e842569c):

| ID | Then | Today | Evidence |
|---|---|---|---|
| P1 | grey look-alike pads, "Right-click to learn a control" on each, "BLACKO…", nothing says what's next | open, except that BLACKOUT now fits at 1440 and 1280 | perform.png, small-1280x800/perform.png; vibe_pads.clj:42-51, 139-145; css/vibes.clj:149-170 |
| P3 | reactions are a line of text on the pad | open | vibe_pads.clj:132-138 |
| P5 | hard to see what moves the picture | open: a ⇄ on the cue's badge, the map and pattern strips only once used, no single readout (not captured) | grid_cell.clj:257-278; zone_map_pads.clj:299-316; pattern_pads.clj:233-251 |
| P6 | "No Preview" group panes by default; laser thumbnails only on Projectors | half fixed: any pane can show a laser, but the default is still Master, Left, Right and Center, and each pane shows the composed frame, not what reached the laser | extra/preview-pane-target-picker-inline.png; state/domains.clj:293-297; preview.clj:148-161 |
| P8 | Show Lock is a small button beside AUTO | open, and it shows on Perform only (LV-7) | perform.png; perform.clj:52-71 |
| 01 F1 | TAP did nothing | fixed | toolbar.clj:156 |
| 01 F2 | "0 FPS" in the preview header | fixed (µs/frame, dev builds only) | preview.clj:546-578 |
| 01 F5 | read-string on drops | fixed | drag_drop_cell.clj:50-60 |
| 01 F10 | Retrigger's id was play-btn | fixed | toolbar.clj:21-25 |
| 01 F20 | single-key accelerators | half fixed: safe in text fields, but Delete, R and Space still act on the grid (LV-6, LV-8) | title_bar.clj:143, 153, 167; toolbar_test.clj:410-425 |

## 3. Findings

### LV-1. One input relights every held cue after an emergency Stop or BLACKOUT

- **What Jo meets.** Jo hits ■ or Esc. The output goes dark, the playing cells turn dashed, and the toolbar says "OUTPUT OFF · 2 cues held". From then on, anything that starts a cue brings back every held cue at once, plus the new one: a click on another cell, a bound key or MIDI note, HIT or ACCENT (or a FLASH with a flash cue) on Perform, Space, or ▶.
  - After Perform's BLACKOUT, the vibe keys stay off. But a grid click, Space or ▶ still relights every grid cue that was up when BLACKOUT began. Only Perform's banner says so ("BLACKOUT · vibe keys off · 3 grid cues are playing").
  - The only way to clear held cues while dark is to click each dashed cell, and only in Toggle mode. In Retrigger mode that click relights everything too.
- **Code.**
  - cue_timing.clj:343-351: activate-cue sets `:playing? true` for the whole transport.
  - Every start goes through it: grid.clj:36-53, and vibes/engine.clj:65.
  - Play has no blackout check (timing.clj:78-83).
  - BLACKOUT stops the vibe voices and the transport, but ignores only vibe presses (engine.clj:471-490, 505-507).
  - ■ and Space are toggles (toolbar.clj:51-58; title_bar.clj:151-154).
  - The banner counts the relit cues (subs.clj:2312-2341).
- **Why it matters.** Jo went dark because something is wrong in the room. A reflexive second Space or a bumped pad restores the full look, including cues pinned to audience-scanning lasers, while Jo is still dealing with the problem. Research r04 rules 9 and 10 ask that leaving dark take a different, deliberate gesture.
- **Severity:** Critical · code (traced; not captured) · **Prior:** V2 A decides that a grid cue may light the room during BLACKOUT. Its test pins a single cue (perform_test.clj:217-220), not the relighting of every held cue. Any change **needs the owner's yes** (safety: BLACKOUT, Tier 2).

### LV-2. There is no single "dark now" control on the Grid and Effects tabs

- **What Jo meets.** The toolbar has two Stops (populated/grid.png): a green ■ (icon only; its tooltip says "Stop (blackout)"), and at the far right a text button "Stop" that turns streaming off. The Transport menu lists only "Play Space" and "Retrigger R" (first-run/menu-transport.png), so Escape is undiscoverable. BLACKOUT is a pad on Perform.

  | Control | Where | What it does | Does it stay dark? |
  |---|---|---|---|
  | ■ | toolbar, every tab | `:transport/stop`: dark, cues held, clocks restarted | no: the same button, Space or any new start resumes everything (LV-1) |
  | Space | every tab, except in text fields | toggles Play and Stop | no |
  | Esc | every tab, text fields too; in no menu or tooltip | Stop only | until the next start (LV-1) |
  | BLACKOUT pad | Perform only, or a learned key | vibe voices and vibe effects off, transport stopped, test pattern dark | only against the vibe keys (LV-1) |
  | "Stop" text button | toolbar, far right | turns streaming off and closes every output | yes, but coming back shows "Starting…" |
  | SHOW LOCK | Perform header | refuses edits; changes no light | – |

- **Code:** toolbar.clj:51-58, 305-315; title_bar.clj:151-163 (the Escape item is `:visible false`); connection.clj:22-26 (the stream stop asks nothing); engine.clj:471-490. A Stop also leaves a test pattern or Identify lit, since only BLACKOUT darkens it (multi_engine.clj:205-211).
- **Why it matters.** In an emergency, Jo must choose between a green icon that flips under the finger and the only button whose label says "Stop". That button cuts the network output and is slow to undo.
- **Severity:** High · seen + code · **Prior:** P8; Q5 in §5 of plans/2026-11-21-live-performance-ux/README.md@5257d6b5 ("Should BLACKOUT stay one control?", from r04 §10); design A's guarded BLACKOUT (not built). Darkening the test pattern on Stop **needs the owner's yes** (`projector-frame` is part of the safety stage).

### LV-3. "Streaming to 3 of 3" means frames were sent, not that the lasers are lit

- **What Jo meets.** At the start of the night (journey a), the proof is a green pill, "Streaming to 3 of 3", and panes that show each laser's picture (populated/grid.png).
  - With one laser failing, the pill turns red and the toolbar says "Streaming to 3 of 4 · 1 error"; the status bar's red "Output: 59.4–59.7 …" is cut short (extra/grid-with-one-laser-erroring.png). Which laser failed, and why, appears only in a tooltip. The preview has no pane for that laser: the tour set the panes to the first three lasers, and by default there are no laser panes at all (LV-15). Its card reads "Error: java.net.UnknownHostException: …" (extra/projectors-laser-error.png).
  - A laser that is switched off or unplugged but has a valid IP raises no error at all (inferred). The IDN driver sends UDP, reads nothing back, and has no `:status` function (idn/driver.clj:201-236, 280-299), so the toolbar stays green.
  - The panes draw what the show clock composed for each laser, before calibration and the safety zone (preview.clj:148-161). The card's own tooltip admits "Device delivery is not reported" (preview.clj:225-227).
- **Code, also:** subs.clj:663-728 (the status text); status_bar.clj:214-229; output_errors.clj:23-34 and rig_strip.clj:83 (the raw message). A Hello ping request exists but isn't used while streaming (hello.clj:110).
- **Why it matters.** This is the first question of every night, and the screen can show three healthy lasers while one stage wing is dark.
- **Severity:** High · seen + code + inferred (the switched-off case) · **Prior:** P6 (in part); r04 rule 16; the honest tiles in design E.

### LV-4. Double-clicking to edit plays or stops the cell first

- **What Jo meets.** Both grids' hints say "Double-click or right-click: edit" (populated/grid.png, effects.png). The first click of a double-click is an ordinary click: a stopped cue starts in front of the audience, a playing one stops, or an effect toggles. Then the editor window opens over the grid.
- **Code:** grid_cell.clj:157-179 (a click count of 1 dispatches `:grid/trigger-cell` or `:effects/toggle-cell`; a count of 2 opens the editor); tabs/grid.clj:34; tabs/effects.clj:26.
- **The Master cell.** Double-clicking Master (D1) to adjust it switches the dimmer off, because its Intensity follows fader 1 (faders.clj:68-74). With the fader down, the output jumps to full until the cell is clicked again (effects.clj:30-51). An effect cell's on/off state isn't undoable, so Ctrl+Z won't put it back (state/history.clj:31).
- **Severity:** High · code (the hint is seen) · **Prior:** none found.

### LV-5. Nothing says what a cue click will do, and a Retrigger cue can't be stopped from its cell

- **What Jo meets.** The toolbar's "Trigger: Default" has no tooltip (populated/grid.png). "Default" means each cue's own mode: Toggle, unless the cue's editor footer says Retrigger. The cells look the same either way.
  - In Retrigger mode (global or per cue), a click restarts the cue and never stops it, and the cell's menu has no Stop (menus/grid-cell-filled.png). Dropping one such cue from the mix takes 5 actions (the dropdown twice and a click), or ■, which holds everything.
  - The word "Retrigger" also labels the ↻ button beside the dropdown, which restarts every cue and the beat.
- **Code:** toolbar.clj:59-63, 69-103; grid.clj:20-34, 111-118; dialogs/common.clj:37-71; cue_chain_editor.clj:433-436; grid_cell.clj:181-214 (no mode glyph), 323-370 (the menu); timing.clj:113-120.
- **Severity:** High · seen + code · **Prior:** the press glyphs in designs/01-design-language.md (not built).

### LV-6. Undoing a mid-show slip changes what plays

What Jo meets in journey (c):
- **An accidental drag onto an empty cell.** The cue keeps playing there, which is good. But Ctrl+Z puts it back stopped.
- **An accidental drag onto a filled cell.** The drop silently overwrites that cell, with no swap and no highlighted drop target. Ctrl+Z restores both cells, and the cell Jo dropped on now plays its own cue, which nobody started.
- **Delete** (Edit → Clear Cell) clears the last cell clicked, which is usually a playing one, along with its triggers. Ctrl+Z brings it back stopped.
- **Show Lock.** The lock refuses all three slips, which is good. But it also refuses every undo, including the undo of a Learn, which the lock allows (LV-12).

**Code:**
- grid.clj:143-165: the move overwrites the destination, and the playing intent moves with the cue.
- state/history.clj:374-394: a restore leaves `[:playback]` alone.
- handlers/history.clj:124-144: `prune-active-cues` stops a cue whose cell is now empty, and keeps one whose cell has a cue again.
- Delete: title_bar.clj:141-144, menu.clj:512-530, grid.clj:198-208.
- effects.clj:80-95: effect cells overwrite on a drop too.
- drag_drop_cell.clj:270-305: no drag-entered or drag-exited styling.
- show_lock.clj:37-42.

**Severity:** High · code (traced; not captured) · **Prior:** 01 F20; r04 rule 21 (undo instead of confirmation) assumes undo is safe.

### LV-7. BLACKOUT, Show Lock, "no output" and learn prompts show only on Perform

- **What Jo meets.** Busking from the Grid, Jo can't see:
  - That BLACKOUT is on. The toolbar shows only ▶, or the 11 px amber "OUTPUT OFF · N cues held" chip.
  - That Show Lock is on, until something is refused. Then a 6 s status-bar notice says "Show lock is on: Move Cell refused. Unlock it on the Perform tab".
  - That nothing streams. There is only the grey "Not streaming" text (first-run/grid.png).

  Perform has 28 px red banners for BLACKOUT and NO OUTPUT, and the SHOW LOCK switch turns red. Even there, the NO OUTPUT banner stays silent when every laser errors ("0 of 3 streaming · 3 errors").
- **Code:** perform.clj:25-71, 138-147; subs.clj:2323-2342, 2920-2931 (only the stopped, stopping and idle states); toolbar.clj:245-257; css/layout.clj:66-72; show_lock.clj:180-185; events/helpers.clj:69-71 (6 s).
- **Severity:** High · seen + code · **Prior:** P8; the status band in the design language (not built); r04 rule 20.

### LV-8. Cells and TAP act on mouse release, and Stop and Retrigger put beat 1 at the click

- **Cells.** Cells fire on MOUSE_CLICKED, that is, on release (grid_cell.clj:157), while Perform's pads fire on press (vibe_pads.clj:87-90). A click that moves a few pixels starts a drag instead (drag_drop_cell.clj:238-251). A hurried click then does nothing (the cell is dropped on itself) or moves the cue into the next cell (LV-6).
- **TAP.** TAP is a Button: it fires on release, and the tap is timed when the event thread handles it (toolbar.clj:141-156; events/core.clj:20). Only keys and MIDI carry `:input-time` (timing.clj:53-71). Every counted tap realigns the beat phase (timing.clj:66-71), so a mouse tap lands the downbeat late by the click's length (inferred; not measured).
- **Stop and Retrigger.** Both restart every clock, the global one included (timing.clj:85-120). After Stop → Play, beat 1 falls wherever Play was clicked, off the music until a TAP or Link pulls it back.
- **Severity:** Med · code; the latency is inferred · **Prior:** the Feel engine, X1 (forgiving presses, a beat clock that never stops), not built.

### LV-9. An unplugged MIDI pad is never noticed

- **What Jo meets.** Perform keeps saying "MIDI: <name> ✓" (perform.clj:177-182). The Grid says nothing.
- **Code.** The list of connected inputs changes only when Settings connects or disconnects one (input/devices.clj:6-17; input.clj:127-165), and nothing lists the devices again. The stuck-key watchdog covers only the five vibe roles (vibes/watchdog.clj:1-18), so a grid cue bound "While held" whose note-off never comes stays on.
- **Recovery** takes a trip to Settings, where the preview is hidden (root.clj:141-142): MIDI → Refresh → connect → back to the Grid.
- **Severity:** Med · inferred (no unplug captured) · **Prior:** none.

### LV-10. Effects can't be seen from the Grid, and the two grids look alike

- **Two identical-looking grids.** Compare populated/grid.png with effects.png: same layout, same blue for "playing" and "on", same 16 px title. The tab strip is the only clue to which grid Jo is on.
- **Effects are invisible elsewhere.** "Playing:" lists cues and shows, never effect cells (status_bar.clj:92-118). Layering a cue and an effect costs 3 clicks with two tab switches, and there are no tab shortcuts (title_bar.clj, accelerators).
- **Blue means too many things.** It also marks the selected cell (a solid 2 px border) and a held cue (a dashed 2 px border): css/grid_cells.clj:53-77.
- **Master is unprotected.** It is an ordinary cell: one click switches the dimmer off, Delete clears it, and a drop overwrites it (LV-4, LV-6).
- **Severity:** Med · seen + code.

### LV-11. Changing the look takes two timed clicks

- **What Jo meets.** Every cell layers on top of the others; no row or column plays one cue at a time (grid.clj:91-120; there's no exclusive or choke group anywhere in grid.clj or cue_timing.clj). A → B means stop A, then start B, which leaves a dark gap or a doubled frame. With three cues up, Jo must also work out which one to stop, and the status bar names only two ("+1").
- **Why it matters.** Vibe pools solve this for vibe mode; the Grid, where Jo busks, doesn't.
- **Severity:** Med · code · **Prior:** design C, Set Grid (a row per vibe).

### LV-12. A forgotten Learn steals the next key or pad press

- **What Jo meets.** Learn Trigger… on B3 shows an orange border and an 8 px "LEARN" (extra/grid-learn-in-progress.png), with nothing in the toolbar. For 30 s, the next key or note binds to B3 instead of playing what it played. If it was HIT's key, HIT loses it, and the undo step reads "Learn Trigger (replaces …)". A Learn is allowed under Show Lock, but its undo isn't.
- **Code:** learn.clj:25-27; key_triggers.clj:35-66; keyboard.clj:54-55; input.clj:539-583; css/grid_cells.clj:108-111; show_lock.clj:2-26, 42.
- **Severity:** Med · seen + code.

### LV-13. The column numbers are live routing menus

- **What Jo meets.** "1"–"8" read as plain numbers (populated/grid.png), but each is a menu button. One click opens the Target menu. A second click sends every cue in that column that inherits its target somewhere else, Crowd Scanning included, live and without asking.
- **Code:** target_control.clj:258-291 (the column scope lists every group); grid.clj:210-219. Only Show Lock refuses it (show_lock.clj:65-68).
- **Severity:** Med · seen (the look) + code · any guard on audience routing **needs the owner's yes**.

### LV-14. The Intensity meter reads empty while the output is at full

- **What Jo meets.** perform.png shows "Intensity –" with an empty bar, yet the Master's dimmer is full until fader 1 first moves (faders.clj:62-74). With no fader value, the meter draws 0 (slider_meters.clj:17-33). The meters are read-only, so a mouse-only busker has no dimmer on screen at all.
- **Severity:** Med · seen + code.

### LV-15. The preview's pane picker pushes panes out of view, and the default panes are groups

- **The picker.** Opening pane 2's picker grows that pane and pushes Truss Center and Stage Right off the bottom (extra/preview-pane-target-picker-inline.png). It closes as soon as the mouse leaves it (preview.clj:385-423, 497-508; :409).
- **The default panes** are Master, Left, Right and Center (state/domains.clj:293-297). A group pane shows only what is sent to that group: it says "No Preview" while the cues go to All (preview.clj:148-161).
- **Severity:** Low · seen + code · **Prior:** P6 (half fixed).

### LV-16. Status bar and toolbar polish

- "Playing:" names two cues, then "+N": "A3 triangle · B2 Spin star · +1" in perform-hit-held.png (status_bar.clj:90-107).
- Notices last 6 s and are the first item to shrink: "Could no…" in extra/open-broken-project.png (status_bar.clj:61-84). This is a dev build; a release build has more room (status_bar.clj:274).
- The pill is red both for the normal "Not streaming" (first-run/grid.png) and for an error (toolbar.clj:239-243).
- The Link button is an icon only. Its click connects Carabiner, enables Link or toggles BPM sync, depending on its state (toolbar.clj:200-227).
- Show Lock turns red when on, "as BLACKOUT is" (css/vibes.clj:88-102), though the design language keeps red for BLACKOUT.
- Before any press, Perform's header names the first vibe "now" (subs.clj:2279-2283; first-run/perform.png).
- **Severity:** Low · seen + code.

## 4. What works well (keep these)

- **Stop holds cues, honestly.** Held cells are dashed, the toolbar says "OUTPUT OFF · N cues held", and ▶ offers to "Resume N cues" (toolbar.clj:245-257; css/grid_cells.clj:72-77; toolbar_test.clj:48-80). It's a good pause and resume. Keep it, separate from emergency dark.
- **The keys keep working.** Escape stops even from inside a text field (toolbar_test.clj:427-435). The toolbar buttons never take the focus, so Space, R and Esc keep working after a click (toolbar.clj:31-34; root.clj:167-183).
- **The output status is concrete.** "Streaming to N of M", red with errors, and a LOW FPS chip that opens the slow laser's card (toolbar.clj:259-275; subs.clj:663-728).
- **Busking is direct.** One click plays and stops a cue in the default Toggle mode, and "Playing:" names the cells (status_bar.clj:92-118). The grid fits 1280 × 800 and its cells grow with the window (grid_tab.clj:48-68; small-1280x800/grid.png).
- **Show Lock draws the right line.** Structure edits are refused with a named reason; what a performer plays never is (show_lock.clj:34-108, 174-185). It refuses the main slips: moving, clearing and pasting cells.
- **Undo names its step** ("Undo Move Cell", title_bar.clj:108-118).
- **Perform's pads behave like an instrument.** They fire on press, never take the focus, and a right-click never presses them (vibe_pads.clj:9-13, 87-90; perform_test.clj:232-238). The BLACKOUT banner admits when grid cues are lit (subs.clj:2337-2341).
- **The preview can show each laser.** The pane picker lists every laser, with lock icons on the automatic groups (extra/preview-pane-target-picker-inline.png).

## 5. Features that most need a better UX

### 1. One sure way to dark, on every tab

- **Problem.** The visible stop controls are toggles, the stop-only key is hidden, and BLACKOUT is only on Perform (LV-2, LV-7). After any Stop or BLACKOUT, one stray start brings back every held cue (LV-1).
- **Sketch.** Put a fixed BLACKOUT button in the toolbar, right of ■, in BLACKOUT red, labelled "BLACKOUT · Esc". It does the same thing as the Perform pad and Escape, and it shows on every tab.
  - While it is on, a full-width band under the toolbar says "BLACKOUT · hold BLACKOUT 1 s to restore" on every tab. Space, ▶ and new cue starts don't leave it: a start joins the held set with a brief "held" flash on its cell.
  - ■ and Space stay the pause and resume, with their held chip.
  - Stop and BLACKOUT also darken the test pattern and Identify (needs the owner's yes).
- **Size:** M. **Tier 2**, because it changes BLACKOUT and Stop semantics (planning guide, tier 2 item 5: safety).
- **Related:** design A (the guarded BLACKOUT, hold 1 s to come back); designs/01-design-language.md (the status band); the live-performance README's Q5; r04 rules 9 and 10; V2 A.

### 2. A status band and a laser strip that tell the truth

- **Problem.** "Streaming" means sent, the failing laser and its reason hide in tooltips, and a switched-off laser or an unplugged MIDI pad goes unnoticed (LV-3, LV-9). BLACKOUT, Show Lock, a learn waiting and no output show only on Perform (LV-7, LV-12).
- **Sketch.** Add one band under the toolbar, on every tab, that reads LIVE, DEGRADED, NO OUTPUT, BLACKOUT, SHOW LOCK or LEARNING B3 · Esc cancels.
  - Add a strip of laser tiles, in rig order, in the preview header. Each tile shows lit, no reply, or a sentence such as "Balcony: can't find its address". A click opens that laser's card.
  - "No reply" comes from a ping each second on the existing Hello ping (hello.clj:110), exposed through the driver's optional `:status` (output_runtime.clj:262-271).
  - The MIDI devices are listed again every few seconds, and a lost one turns DEGRADED: "MIDI: APC40 lost".
- **Size:** M for the band and strip; M for the ping. **Tier 1** for the band, which only uses existing subscriptions. **Tier 2** for the ping, because it changes IDN behaviour on the wire and the driver's status (tier 2 items 2 and 4).
- **Related:** the design language's honest tiles and status band; A1's laser strip; design E; r04 rules 16 and 20.

### 3. A grid that says what a press will do

- **Problem.** A double-click to edit plays the cell, a Retrigger cue can't be stopped, cells fire on release and a wiggle becomes a drag (LV-4, LV-5, LV-8). Effects are invisible from the Grid, and every look change takes two timed clicks (LV-10, LV-11).
- **Sketch.** Cells fire on press. A drag starts only after a 300 ms hold or with Alt, and editing is by right-click or Alt+double-click, never a plain click.
  - Each cell carries a corner glyph from the design language (⟳ toggle, ▶ retrigger), and a playing Retrigger cell shows a small ✕ that stops just that cue.
  - An "FX on" chip row above the grid names the effect cells that are on (Master included) and toggles them in place.
  - The column header menu gains an optional "One at a time" for a column.
- **Size:** M (L with "one at a time"). **Tier 1**: views plus the grid and effects handlers. **Tier 2** only for "one at a time", which is saved with the project (tier 2 item 1, persistent.clj).
- **Related:** the design language's press glyphs; design C, Set Grid; r04 rules 6 and 13.

### 4. Mid-show slips that undo cleanly

- **Problem.** Undoing a drag stops the cue or starts a different one, a drop overwrites a filled cell, and Delete clears the cue that plays (LV-6). A Learn left waiting rebinds the performer's keys, and under Show Lock that can't be undone (LV-12). The column numbers re-route a whole column in two clicks (LV-13).
- **Sketch.**
  - An undo step remembers the playback keys its edit moved, so undoing a move moves the playing intent back.
  - A drag highlights its target cell. Dropping on a filled cell swaps the two, with a one-line notice naming what moved.
  - Delete on the Grid clears only a cell that isn't playing, and otherwise says why it didn't.
  - A Learn shows the LEARNING chip (feature 2). Under Show Lock, either its undo goes through as the Learn itself does, or Learn is refused (Q8).
- **Size:** M. **Tier 1** (the history and grid handlers and views; the trigger map's saved format is unchanged). **Tier 2** for refusing Learn under Show Lock (tier 2 item 5: the show lock).
- **Related:** design A's "N changed from home · Reset"; r04 rule 21; 01 F20.

### 5. A tempo Jo can trust

- **Problem.** A mouse TAP lands the beat late, and Stop → Play or Retrigger moves beat 1 to the click (LV-8). The Link button's click does one of three things, depending on a state shown only in its tooltip (LV-16).
- **Sketch.** TAP fires on press, with the press's own time. ×2, ÷2 and a ±10 ms nudge sit beside it, and the bar counter shows "1 2 3 4" large, with 1 in the downbeat colour.
  - Play after Stop resumes on the running beat; only ↻ restarts on the click, and its tooltip says so.
  - The Link button gets a text state: Off, Link, or Link · sync.
- **Size:** S to M. **Tier 1** (the timing handler, the toolbar, and the show clock's restart request).
- **Related:** design A1's vibe header (TAP ×2 ÷2); the Feel engine, X1.

## 6. Quick wins (Tier 0)

- Give the toolbar's Trigger combo a tooltip, and rename "Default" to "Per cue": toolbar.clj:69-73, 92-103.
- Change the ■ tooltip to "Stop (blackout) · Esc", and the ↻ tooltip to "Restart every cue and the beat (R)": toolbar.clj:53-56, 61.
- Rename the stream button "Stop output" ("Stream output" while off), with a tooltip: toolbar.clj:305-315.
- Show the NO OUTPUT banner too when every wanted output errors: subs.clj:2928-2931.
- Name the failing laser in the toolbar text ("· Balcony: error"): subs.clj:719-728.
- Turn known exceptions into sentences ("can't find host balcony-laser.invalid"): output_errors.clj:23-34; rig_strip.clj:83.
- Make the pill grey for "Not streaming" and keep red for errors: toolbar.clj:239-243; css/layout.clj:56-63.
- Show a full bar with "Intensity – (full until moved)" while fader 1 has no value: slider_meters.clj:17-33.
- Make the LEARN badge 12 px bold, with "press a key" under the label: css/grid_cells.clj:108-111; grid_cell.clj:186-189.
- List a cue's keys in its cell tooltip, using the existing `trigger-bank/binding-label`: grid_cell.clj:248-255.
- Put "Clear Cell" last in the cue menu, as in the effects menu: grid_cell.clj:331-337.
- Hide Copy, Edit and Clear on an empty effect cell's menu (menus/effect-cell-empty.png): grid_cell.clj:488-530.
- Draw the preview picker over the pane instead of inside the layout: preview.clj:497-508.
- Give Show Lock its own "on" colour instead of BLACKOUT red: css/vibes.clj:101-102.
- Mark the Effects tab's title in an accent colour, so it can't be mistaken for the Cue Grid: grid_tab.clj:246-248; tabs/effects.clj:24.

## 7. Screens not captured

- **The relight (LV-1).** Play B2 and C1, click ■: the OUTPUT OFF chip and the dashed cells. Then click A1: all three light.
- **Perform's BLACKOUT with grid cues held, then a grid click:** the banner with its count.
- **A drag over a filled cell and the drop:** no target highlight, and an overwrite.
- **Tooltips:** a cue with ⚡ bound; ■; ↻; the toolbar status with errors; the Trigger combo (it has none).
- **The Grid with the zone map and pattern strips:** a project that uses zones A–D and a zone pattern cell.
- **Show Lock on, then a drag:** the status-bar notice and Perform's notice.
- **A laser switched off at a valid address while streaming:** a fake DAC that stops reading.
- **A MIDI device connected, then unplugged:** Perform's "MIDI:" line.
- **A release (non-dev) build's status bar at 1280 × 800.**
- **Master switched off with fader 1 down:** the brightness jump in the preview.
- **A cue set to Retrigger in its editor:** its cell looks no different.
- **Perform's prompt while learning a vibe role:** "Press the key for HIT".

## 8. Questions for the owner

1. V2 A lets a grid cue light the room during BLACKOUT. Should that bring back every cue that was held, or only the cue pressed? The same question applies to a start after ■ or Esc (LV-1).
2. Do you want a stop-only BLACKOUT in the toolbar, on every tab, separate from ■ and Space (pause and resume)? This is the live-performance README's Q5 again, asked for the Grid (LV-2).
3. Should Stop and BLACKOUT darken a test pattern or Identify that is on (multi_engine.clj:205-211, the safety stage)?
4. May the IDN driver ping each laser while it streams, so a laser that doesn't reply is marked (hello.clj:110) (LV-3)?
5. On the grid: may cells fire on press, with editing by right-click only and a drag only after a short hold (LV-4, LV-8)?
6. Do you want "one at a time" columns or rows? They would be saved with the project, so Tier 2 (LV-11).
7. Should the Master cell be special: always on, not clearable or movable, with its dimmer on screen (LV-10, LV-14)?
8. Should Show Lock also refuse Learn and the column target menus (LV-12, LV-13)?
