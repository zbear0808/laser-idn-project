# Ableton Live 12: Arrangement View editor reference

Source: the official Reference Manual (version 12), fetched for this document. Base URL `https://www.ableton.com/en/manual/`.

Pages: [K] `live-keyboard-shortcuts/` · [A] `arrangement-view/` · [E] `automation-and-editing-envelopes/` · [B] `working-with-the-browser/` · [R] `recording-new-clips/` · [F] `managing-files-and-sets/` · [C] `clip-view/` · [L] `live-concepts/` · [T] `tracks/` · [M] `mixing/` · [I] `working-with-instruments-and-effects/` · [CE] `clip-envelopes/`

**UNCONFIRMED** = not stated on the pages read. Check it in real Live before depending on it.

Keys: **Cmd/Opt** are macOS, **Ctrl/Alt** Windows. ←→↑↓ are arrow keys.

## 1. Shortcuts [K]

### Transport
| Action | macOS | Windows |
|---|---|---|
| Play from start marker / stop | Space | Space |
| Play Arrangement selection | Space | Space |
| Continue from stop point | Shift+Space | Shift+Space |
| Stop playback at end of selection | Opt+Space | Ctrl+Space |
| Play from insert marker in selected clip | Opt+Space | Ctrl+Space |
| Move insert marker to playhead | Cmd+Shift+Space | Ctrl+Shift+Space |
| Insert marker to beginning | Home or Fn+← | Home |
| Arrangement record | F9 | F9 |
| Arm recording in Arrangement | Shift+F9 | Shift+F9 |
| Back to Arrangement | F10 | F10 |
| Track 1–8 on/off | F1–F8 | F1–F8 |
| Metronome | O | O |

### Arrangement editing
| Action | macOS | Windows |
|---|---|---|
| Cut / Copy / Paste | Cmd+X / C / V | Ctrl+X / C / V |
| Duplicate | Cmd+D | Ctrl+D |
| Delete | Delete | Delete |
| Undo / Redo | Cmd+Z / Cmd+Shift+Z | Ctrl+Z / Ctrl+Y |
| Select all | Cmd+A | Ctrl+A |
| Rename (Tab = next) | Cmd+R | Ctrl+R |
| Split clip at selection | Cmd+E | Ctrl+E |
| Consolidate | Cmd+J | Ctrl+J |
| Crop selected clips | Cmd+Shift+J | Ctrl+Shift+J |
| Deactivate selection | 0 | 0 |
| Nudge selection | ← → | ← → |
| Resize clip when insert marker is at its edge | Enter + ← → | Enter + ← → |
| Quantize / Quantize settings (clip *contents*, see §2) | Cmd+U / Cmd+Shift+U | Ctrl+U / Ctrl+Shift+U |
| Loop selection / toggle loop brace | Cmd+L | Ctrl+L |
| Select loop contents | Cmd+Shift+L | Ctrl+Shift+L |
| Lengthen/shorten loop by grid | Cmd+← → | Ctrl+← → |
| Create fade / crossfade | Cmd+Opt+F | Ctrl+Alt+F |
| Delete fades in selected clips | Cmd+Opt+Delete | Ctrl+Alt+Backspace |
| Momentary fade handles | F (hold) | F (hold) |
| Reverse audio selection | R | R |
| Slip contents | Shift+Opt+drag [K] [A] | Shift+Alt+drag [K]; **Ctrl+Shift+drag [A]** (the pages disagree) |
| Stretch warped clip | Shift+drag title bar | Shift+drag title bar |
| Select time within clip from title bar | Shift+Opt+drag | Shift+Alt+drag |
| Bypass snapping while dragging | Cmd | Alt |

### "… Time" commands (all tracks)
| Action | macOS | Windows |
|---|---|---|
| Cut Time | Cmd+Shift+X | Ctrl+Shift+X |
| Copy Time | Cmd+Shift+C | Ctrl+Shift+C |
| Paste Time | Cmd+Shift+V | Ctrl+Shift+V |
| Duplicate Time | Cmd+Shift+D | Ctrl+Shift+D |
| Delete Time | Cmd+Shift+Delete | Ctrl+Shift+Delete |
| Insert Silence | Cmd+I | Ctrl+I |

### Selection
| Action | macOS | Windows |
|---|---|---|
| Add adjacent clips/tracks | Shift+click | Shift+click |
| Add non-adjacent | Cmd+click | Ctrl+click |
| Extend time selection | Shift+click, Shift+arrows [A] | same |
| Add items by click or drag | Shift | Shift |
| Apply edit command to the envelope part only | Opt | Alt |

### Grid
| Action | macOS | Windows |
|---|---|---|
| Narrow (2× denser) / Widen | Cmd+1 / Cmd+2 | Ctrl+1 / Ctrl+2 |
| Triplet | Cmd+3 | Ctrl+3 |
| Snap on/off | Cmd+4 | Ctrl+4 |
| Fixed / zoom-adaptive | Cmd+5 | Ctrl+5 |
| Bypass snap (or enable it when off) | Cmd | Alt |

(Cmd/Ctrl+6…0 set *global launch quantization*, not the grid.)

### Zoom, scroll, follow
| Action | macOS | Windows |
|---|---|---|
| Zoom time in/out | + / − | + / − |
| Zoom with wheel [A] | Cmd+wheel | Ctrl+wheel |
| Zoom to time selection / back (stacked) | Z (hold = momentary) / X | Z / X |
| Scroll horizontally | Shift+wheel | Shift+wheel |
| Pan by drag | Cmd+Opt+drag | Ctrl+Alt+drag |
| Zoom track height with wheel [A] | Opt+wheel | Alt+wheel |
| Selected track height | Opt+= / Opt+− | Alt+= / Alt+− |
| Fit height / width | H / W | H / W |
| Follow | Opt+Shift+F | Alt+Shift+F (K zoom table); **Ctrl+Shift+F** (K Arrangement table) |
| Zoom whole window | Cmd + / Cmd − | Ctrl + / Ctrl − |

### Tracks
| Action | macOS | Windows |
|---|---|---|
| Insert audio / MIDI / return track | Cmd+T / Cmd+Shift+T / Cmd+Opt+T | Ctrl+T / Ctrl+Shift+T / Ctrl+Alt+T |
| Group / ungroup | Cmd+G / Cmd+Shift+G | Ctrl+G / Ctrl+Shift+G |
| Fold/unfold selected | U or ← → | U or ← → |
| Unfold all | Opt+U | Alt+U |
| Show / hide grouped tracks | + / − | + / − |
| Move non-adjacent tracks | Cmd+arrows | Ctrl+arrows |
| Arm / Solo / Deactivate (mute) | C / S / 0 | C / S / 0 |
| Delete (title bar selected) | Delete | Delete |
| Jump to track title bar | Esc | Esc |

### Views
| Action | macOS | Windows |
|---|---|---|
| Session/Arrangement | Tab | Tab |
| Device/Clip view | Shift+Tab or F12 | same |
| Show/hide Clip view / Device view | Cmd+Opt+3 / 4 | Ctrl+Alt+3 / 4 |
| Browser | Cmd+Opt+B or Cmd+Opt+5 | Ctrl+Alt+B or Ctrl+Alt+5 |
| Overview / Mixer | Cmd+Opt+O / M | Ctrl+Alt+O / M |
| Info View | ? (Shift+?) | ? |
| Automation Mode | A | A |
| Draw Mode (hold B = momentary) | B | B |
| Hot-swap | Q | Q |
| Focus Arrangement / Clip / Device / Browser | Opt+2 / 3 / 4 / 5 | Alt+2 / 3 / 4 / 5 |
| Close dialog | Esc | Esc |

Momentary latching (hold about 500 ms, release to revert): A, B, S, Z, Tab, F1–F8.

### Browser
| Action | macOS | Windows |
|---|---|---|
| Search (focus field, switch to "All") | Cmd+F | Ctrl+F |
| Jump to results | ↓ or Enter | ↓ or Enter |
| Move / close-open folder | ↑↓ / ←→ | ↑↓ / ←→ |
| Preview selected | Shift+Enter or → | same |
| Load selected | Enter | Enter |
| History back / forward | Cmd+[ / ] | Ctrl+[ / ] |
| Filter view / Tag editor | Cmd+Opt+G / Cmd+Shift+E | Ctrl+Alt+G / Ctrl+Shift+E |
| Colour collection / clear | 1–7 / 0 | 1–7 / 0 |
| Similar files | Cmd+Shift+F | Ctrl+Shift+F |

### Values, automation, markers
| Action | macOS | Windows |
|---|---|---|
| Step value / fine step | ↑↓ / Shift+↑↓ | same |
| Fine drag | Shift | Shift |
| Reset to default | Delete or double-click | same |
| Type value / next field / confirm / cancel | digits / `.` `,` / Enter / Esc | same |
| Curve segment | Opt+drag | Alt+drag |
| Delete a control's whole envelope | Cmd+Delete | Ctrl+Delete (Ctrl+Backspace [E]) |
| Start marker / loop start / loop end / end marker | Cmd+F9 / F10 / F11 / F12 | Ctrl+F9…F12 |

## 2. Selection and editing semantics [A]

**Insert marker.** A flashing marker on a track. Click anywhere in a track to move it; it sets where playback starts. Home, or double-click Stop, returns to the start. Position fields in the control bar move it too. With an active time selection, playback starts at the selection. A locator or loop-brace "Set Song Start Time Here" overrides this.

**Time selection vs clip selection.**
- Drag in a clip's body (waveform / MIDI display) selects **time**, not the clip.
- Only the clip **title bar** moves the clip.
- Editing is selection-based: select, then run the command (cut, copy, paste, duplicate…).
- Shift+click extends within and across tracks; Shift+arrows extends or shortens.
- ←/→ nudge the selected material. 0 deactivates it, even across several clips (on a selected track header, 0 deactivates the track).
- Clicking the loop brace selects everything in the loop.
- Ordinary commands affect only the selection; "… Time" commands affect **all tracks** (and time-signature markers) and change the Arrangement's length. Insert Silence inserts empty time at the insert marker.
- UNCONFIRMED: whether clicking a title bar selects exactly the clip's time span; what plain arrows do with a zero-length insert marker.

**Split (Cmd+E).** With a click position inside a clip: splits there. With a selection inside a clip: splits at both edges, so the selection becomes its own clip.

**Consolidate (Cmd+J).** Makes one new clip per track from the selected material (several adjacent clips; multi-track selections give one per track).

**Duplicate / Paste.** Duplicate Time places the copy and lengthens the Arrangement by the selection's length. UNCONFIRMED: Cmd+D puts the copy immediately after the selection and moves the selection to it; Cmd+V pastes at the insert marker / selection start on the selected track.

**Overlap.** A track plays only one clip at a time [L]. UNCONFIRMED (not on the pages read): dropping, moving or pasting a clip over another **overwrites** the covered part (trim or split of the underlying clip).

**Move and resize.** Drag a clip to another time or track. Drag the left or right edge to change its length. Snaps to grid, other clips' edges, locators and time-signature changes. Dragging a looped (MIDI) clip's edge creates repetitions. UNCONFIRMED: an unlooped clip can't be dragged past its content.

**Slip.** Modifier-drag in the clip body moves the contents inside fixed bounds (warped audio or MIDI). Cmd+Opt+Shift (mac) / Ctrl+Alt+Shift (Win) while dragging bypasses the grid.

**Deactivate.** 0, clip context menu, or Clip Activator; works on many clips [C].

**Rename.** Cmd+R or context menu [C].

**Quantize.** Documented only for clip contents: MIDI notes and audio warp markers in Clip View (`editing-midi/`, `audio-clips-tempo-and-warping/`). UNCONFIRMED: any command that quantizes clip positions on the timeline.

**Crop.** Cmd+Shift+J, "Crop Selected Clips" [K]. UNCONFIRMED: exact effect (presumably trims to the selection).

**Fades** (audio clips): handles at clip edges (start, end, curve); drag over a neighbour to crossfade; or select a range over an edge and press Cmd+Opt+F. Fades belong to the clip, not to automation, and can't overlap each other or cross loop boundaries.

**Loop brace.** Toggle in control bar. Cmd+L sets it to the time selection and turns it on (also toggles it). Drag an edge to set start/end; drag the bar to move. When the brace is selected: ←→ move by grid, ↑↓ move by loop length, Cmd+←→ change length by grid, Cmd+↑↓ double/halve. With nothing selected, turning the loop on covers the whole Arrangement. Punch in/out use the loop's start/end [R].

**Grid.** Adaptive or fixed; width chosen from the lane context menu; current spacing shown in the lower right.

**Locators.** Added via Set Locator button, scrub-area menu or Create menu (at the insert marker / selection start, quantized to launch quantization). Click jumps; drag or arrows move; Cmd+R renames; Delete removes. Context menu: Loop to Next Locator.

**Navigation.** Overview and beat ruler: drag horizontally to scroll, vertically to zoom; double-click the ruler to zoom to the selection (or everything). Click in the scrub area starts playback there.

**Follow.** Control-bar switch. Pauses on an edit, a horizontal scroll or a ruler click; resumes on stop/restart or a click in the Arrangement or clip scrub area.

**Linked tracks.** Move, resize, select, Time commands, split, consolidate, fades and arm apply to all linked tracks together.

## 3. Tracks [T] [M] [R]
- Stacked vertically; drag title bars to reorder; drag edges for height.
- Shift+click / Cmd+click multi-select; a mixer change applies to all selected.
- Group tracks hold no clips; when folded they show an overview of their children's clips. Deleting a group deletes its contents.
- Solo and Arm are exclusive unless Cmd/Ctrl is held (or the Exclusive setting is off). Activator off = mute.

## 4. Browser [B]
- **Layout:** left sidebar with **Collections** (7 colour labels), **Library** (All, Sounds, Drums, Instruments, Audio/MIDI Effects, Modulators, Max for Live, Plug-Ins, Clips, Samples, Grooves, Templates, Tunings) and **Places** (Packs, User Library, Current Project, added folders, Cloud/Push/Splice). Search field on top with back/forward; filter groups with tags; content pane with sortable columns; preview tab at the bottom. Width and panel split are draggable; optional full-height mode.
- **Search:** results match *all* terms; `#tag` searches tags; Esc clears. Keyboard flow: Cmd+F, type, ↓, ↑↓, Esc. Results can be saved as a custom label.
- **Folders:** opening one closes the others unless Cmd/Ctrl is held. Add folders by dropping them on Places or "Add Folder".
- **Preview:** a toggle plays items as you select them; Shift+Enter or → previews with the toggle off. With Raw off, preview starts on the next bar while playing, and loops.
- **Adding:** drag onto a track in Session or Arrangement; drop below the Arrangement tracks to create a track. Double-click/Enter loads onto the selected track. Files can be dropped from Finder/Explorer. Dragging a clip or track *into* Places saves it (Live Clip `.alc` / Set) [F]. UNCONFIRMED: the snapping rule for the drop time.
- **Hot-swap** [I]: Q or a device's Hot-Swap button links that preset/sample to the browser; ↑↓ choose, Enter or double-click loads; exit with Q, Esc, the X, or by leaving the view. Same device type only.
- Dragging a sample from the browser onto Clip View replaces the clip's sample and keeps its settings and envelopes [CE].
- **Show/hide:** Cmd+Opt+B.
- **Saving** [F]: Cmd+S / Cmd+Shift+S; a Set lives in a Project folder; the last ten saves are kept as backups [B].

## 5. Automation [E]

### Showing
- **A** toggles Automation Mode (envelopes over the tracks).
- Touching a mixer/device control shows its envelope on that track.
- Two choosers per lane: **Device** (mixer, a device, or None) and **Control**. An LED marks automated items; "Show Automated Parameters Only" filters.
- The envelope is drawn in the main lane over the clips. A button moves it to its own lane below (Cmd/Alt+click: all automated envelopes). A button hides a lane (Cmd/Alt: it and those after); hiding doesn't disable it. A toggle folds the extra lanes. ←/→ on the track folds/unfolds them.
- Lane header context menu clears envelopes for the track or a device.
- Switches have stepped (discrete) values. Tempo is automated on the Main track.

### Breakpoints (Draw Mode off)
- **Create:** click on a line segment, or double-click empty space.
- **Delete:** click a breakpoint.
- **Move:** drag; if it is in the selection, all selected points follow. Values are shown on hover/drag; a vertical guide line shows time.
- **Segments:** click near a line (or Shift+click on it) to select it, then drag. Inside a time selection, breakpoints are inserted at its edges and the whole section moves.
- **Snapping:** to grid and to neighbouring breakpoints' times; dragging past a neighbour removes it. Cmd/Alt bypasses the grid.
- **Shift:** restricts the drag to one axis; vertical Shift-drag is fine adjustment.
- **Curves:** Opt/Alt-drag a segment; Opt/Alt-double-click straightens it.
- **Exact value:** right-click a point > Edit Value (several selected move relatively); right-click a preview point > Add Value.
- Dragging on the background makes a time selection.

### Stretch and skew
Handles appear around a time selection: top/bottom = scale values (Shift fine; clipped at limits); left/right = scale in time (breakpoints overrun outside the selection are removed; with Shift they move proportionally; Cmd/Alt bypasses grid); corners = skew (Shift fine). Opt/Alt mirrors the opposite handle.

### Shapes and simplify
- Right-click a time selection > shape. Row 1: sine, triangle, saw, inverse saw, square, scaled to the selection's width and the parameter's full range (with no selection, one grid step wide). Row 2: two sets of ramps and ADSR, which join the existing value before/after.
- Simplify Envelope (context menu on a time selection): fewest points, using lines and curves.

### Draw Mode (B)
Drag draws steps as wide as the grid. Shift-drag vertically is fine. Freehand with the grid off (Cmd+4) or while holding Cmd/Alt.

### Clipboard and clips
- Cut/copy/duplicate/delete on a selection **in an automation lane** affects only that envelope (several lanes can be edited together).
- The same commands on the **clip track** affect clip and envelopes, when Lock Envelopes is off.
- Envelopes can be pasted onto a different parameter.
- **Lock Envelopes** (button or Options menu): off (default), automation moves with its clips; on, envelopes stay at song position.

### Recording, override, re-enable
- **Automation Arm** on + Arrangement Record on: manual control changes are written as automation.
- **Touch vs latch** (documented under *Session* recording): mouse changes stop recording on release (touch); MIDI knobs/faders keep writing until the clip loop ends, then punch out (latch). UNCONFIRMED: the Arrangement equivalent.
- **Override:** changing an automated control while *not* recording deactivates its automation (LED off); the manual value wins.
- **Re-Enable Automation** (control bar, lights when anything is overridden) restores all; per parameter via its context menu. UNCONFIRMED: a keyboard shortcut.
- **Delete Automation** (control context menu, Cmd+Delete): removes it everywhere; the value is then constant.
- UNCONFIRMED: how an unautomated parameter's default-value line looks (dotted flat line at the current value) and that clicking it creates the first breakpoint.

## 6. Recording clips [R]
- Arm tracks (C); Record creates new clips on armed tracks. "Start Playback with Record" decides whether it rolls at once (Shift inverts).
- MIDI Arrangement Overdub mixes with existing notes; otherwise UNCONFIRMED that recording replaces.
- Punch in/out at loop start/end; loop recording keeps every pass (Undo steps back).
- Count-in from the metronome menu. Record quantization is a separate undo step.
