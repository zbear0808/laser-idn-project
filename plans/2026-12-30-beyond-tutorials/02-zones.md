# Several lasers: jobs in BEYOND's tutorials, and here

**Status:** Review (2026-12-30)   **Last verified against:** 3a7208f7a

## The short version

What is much easier in BEYOND is treating the lasers *differently* while one look plays: a move that ripples from laser to laser, a picture stretched across them, a fader each. Here an effects cell acts on every laser alike, so a difference between lasers has to be built by hand inside each cue. BEYOND also has places on a laser (zones), which are unbuilt here. What is easier here is saying *where* things go: Left, Right, Odd and Even exist without setup, a column or a track takes a target in two inputs, and one effect on a folder covers several tracks. The biggest surprise was the test pattern: it shows on one laser at a time, so it can't be used to lay two lasers on each other. Several "can'ts" below have a slow way round inside one cue, and each entry says so.

**How the counts were made.** Every lesson was read whole. "Pictures" means I looked at a sheet of that stretch. The sheets are a frame every 3 to 7 seconds and some text is too small to read, so those counts can be one or two out. Everything about this app is read from the code; nothing was run. Both sides start with the lasers already set up, unless the job is setting them up. Code paths are under `src/laser_show/`.

## Jobs

### B1. Make one move ripple from laser to laser
- **Job:** four lasers do the same circling move, each a little after the one before. Wanted for most beam looks.
- **BEYOND, 4 inputs** (counted from pictures): with the moving effect made and open, right-click it, open its properties, drag the time shift, OK. It then works on any cue. `6kggJbbt4ds` 0:42, 2020
- **Here, about 26 inputs** (read, not run): with a cue holding one item that already circles: Alt-click the cell, click the item, copy, paste three times (6); right-click each item and pick its laser under Target (8); then for three copies click the item, click Translate, set the X phase and the Y phase (12). Again for every cue. `views/dialogs/cue_chain_editor.clj:103`, `animation/modulators.clj:50`
- **Verdict:** much easier there. No effect here knows which laser it is on. Spread, the nearest-sounding setting, shifts a wave along the shape and not between lasers.
- **How often:** every show
- **A walk could try it:** yes, with four lasers in the rig and a preview pane each
- **Already tracked:** `plans/2026-12-15-space-time-modulation/00-plan.md`, S5 Laser delay, not built

### B2. Stretch one picture across a row of lasers
- **Job:** four lasers side by side draw one wide picture, a quarter each, for a long wall or for less flicker.
- **BEYOND, about 30 inputs once, then 2 a picture** (counted from pictures): add a zone, point it at a projector that isn't there, add the four real zones to it, turn on the window and type each one's edges. Then click that zone and a cue. `Hhtg6zjukUs` 0:26 to 3:20, 2014; `T_B-s139L7Y` 2:38, 2016
- **Here, about 70 inputs for every cue** (worked out from the code): a copy of the item per laser with its own target, each with an Intensity keyframed by Position X to black out the rest, then a Translate and a Scale with clamping off. No setting on a laser or a group does it.
- **Verdict:** much easier there. Every laser in a group draws the whole picture, and nothing on screen leads to the way round.
- **How often:** seldom
- **A walk could try it:** yes, two lasers are enough; expect it to fail
- **Already tracked:** no. The projection-geometry plan places a whole picture in a box; it doesn't cut one up

### B3. Give one laser several places to draw
- **Job:** one laser puts logos on a small screen and beams over the whole room, and any cue can be sent to either.
- **BEYOND, about 11 inputs a place** (counted from narration): Settings, Projection Zones, pick a zone, choose its projector (2), Geometric Correction, drag four corners, OK. `1OjDRpIlfM0` 2:15 to 5:23, 2014
- **Here:** no place to send a cue to. Virtual projectors are in the state but nothing makes one, and the Zone Groups tab would label them as not sent to any laser yet (`views/tabs/zones.clj:242`). Way round, about 7 inputs a cue: Alt-click, click the item, Corner Pin, drag four corners. In a show, one Corner Pin on a track or folder covers all its clips.
- **Verdict:** can't here, as a place. Moving a place at the venue means editing every cue that uses it.
- **How often:** every show with one or two lasers
- **A walk could try it:** yes
- **Already tracked:** `plans/2026-12-15-projection-geometry/00-plan.md`, P5 and P6, waiting for the owner's Q6 and Q7

### B4. Lay a move that differs per laser over whatever is playing
- **Job:** the outer pair swings one way and the inner pair mirrors it, or a zoom runs across, from one button, over any look.
- **BEYOND, about 16 inputs once, then 1** (from pictures and narration): right-click an empty cell, new multi effect, add three layers, open the effect tab, add an effect, click each other layer and shift it, OK. `olfkxPKToRA` 0:25 to 2:16, 2020
- **Here:** an effects cell runs on every picture the same (`services/frame_service.clj:359`). Inside one cue a left and right mirror takes about 11 inputs: copy the item, target one Left and one Right, Scale X at -1 on one.
- **Verdict:** can't here over any look; only cue by cue.
- **How often:** every show with four lasers or more
- **A walk could try it:** yes
- **Already tracked:** partly, S5 of space-time-modulation: a delay on an item, not a different or mirrored effect

### B5. Send what is playing to other lasers with one press
- **Job:** a look runs on everything; on the next phrase it should be on the even lasers, then on the outer ones.
- **BEYOND, 1 input a change** (counted from pictures): press a destination cue beside the content. Making one takes about 7: right-click, New Destination, tick four zones, OK. The groups it needs are more setup, roughly 15. `6-kEb8vFqj4` 2:43 to 4:22, 2020
- **Here, 4 inputs a change** (read, not run): the Effects tab, the old Reroute cell off, the new one on, back to the Grid. Making one takes about 9: the tab, right-click, New Reroute cell, + Add, from All (2), to Even (2), close. `events/handlers/reroute.clj:38`, `views/components/parameter_controls.clj:268`
- **Verdict:** much easier there while playing, easier here to set up. Reroute cells sit on another tab and don't switch each other off. With two on that both move All, the first takes the picture and the second finds nothing to move. A learned key or pad per cell avoids the tab, not the second press.
- **How often:** every show
- **A walk could try it:** yes
- **Already tracked:** no

### B6. A fader for each laser
- **Job:** bring lasers in and out one at a time, or tint them apart, while one cue plays on all of them.
- **BEYOND, 1 input a laser** (seen in pictures): a MIDI controller and an on-screen panel with a fader and a colour knob per zone. The screen shows the MIDI going through scripts, so someone wrote this beforehand; the lesson doesn't show how or how long it took. `n_zXhG94hCk` 0:12 to 0:36, 2014
- **Here:** no brightness per laser. The On box switches one off (from the Grid: the tab, the box). Dimming one takes about 8 inputs: Projectors tab, card, RGB Curves, then pull down red, green and blue on three tabs, and that changes its calibration. In one cue, an item per laser can follow a MIDI CC each.
- **Verdict:** can't here for whatever is playing.
- **How often:** often
- **A walk could try it:** yes, as "turn the left laser down to half, leave the others"
- **Already tracked:** no

### B7. Turn what is playing now into one button
- **Job:** two cues on two lasers look good together; keep the pair as one cue.
- **BEYOND, 5 inputs** (counted from pictures): the Quick Capture tab, its menu, New, Capture, drag the result to an empty cell. Each part keeps its laser. `_u86OuNApnQ` 0:25 to 1:05, 2016
- **Here, about 15 inputs** (read, not run): copy the first cell to an empty one (4), open the second cue, click its item, copy, close (4), open the new cue, click its item, paste (3), then set both items' targets (4), since a target set on the cue doesn't travel with a copied item.
- **Verdict:** much easier there. Capture here is for the timeline's armed tracks only.
- **How often:** often
- **A walk could try it:** yes, with two lasers in the rig
- **Already tracked:** no

### B8. Lay two lasers exactly on each other
- **Job:** two lasers draw the same logo on the same spot, for brightness.
- **BEYOND, about 12 inputs for a first fit** (counted from narration): Settings, Projection Zones, show it now, tick both zones' patterns, pick the second, Geometric Correction, free-form mesh, drag four corners. Then finer grids up to 9 by 9, with arrow keys. `qKnbCVrgxy4` 1:35, `jIQ-oqNMI_k`, `1KKkQQBexdA`, `X5RXIhTBjKY`, 2017; `bLpaT-u27MA` 11:01 to 17:41, 2018
- **Here, about 8 inputs** (read, not run): play a square on All, Projectors tab, the second card, click the Corner Pin every laser already has, drag four corners. Arrow keys nudge. Grid Warp goes finer, 4 by 4 at most.
- **Verdict:** much easier there, by what you must know and not by count; its count is from narration, so take this one as the least certain of its kind. Show test pattern turns off the other laser's pattern (`events/handlers/projector.clj:741`) and nothing says to play a cue instead.
- **How often:** seldom
- **A walk could try it:** no, it needs two real beams on a wall
- **Already tracked:** no

### B9. Aim beams at mirrors, and re-aim them all at the next venue
- **Job:** four beams hit four bounce mirrors, singly and as a chase. Next week the mirrors are elsewhere.
- **BEYOND, about 35 inputs for four targets and a chase** (counted from pictures): Settings, Quick Targets; per beam select, enable, output, zone (2), drag; OK; then a grid of steps by beams, and drag the result to a cell. Re-aiming is 3 inputs plus a click and a drag per target. `LFnR8Inhu_M` 0:48 to 2:47 and 4:00 to 4:46, 2020
- **Here, about 28 inputs** (read, not run): a Circle scaled to nothing, a Translate with a keyframe per target set to Step. Re-aiming repeats the drags in every cue that hits the mirrors.
- **Verdict:** much easier there, for re-aiming and for what you must know. Making one chase costs about the same. No preset here is a single beam or dot (the smallest Circle radius is 0.1, `animation/presets.clj:37`), and targets aren't shared between cues.
- **How often:** often, for beam shows
- **A walk could try it:** yes
- **Already tracked:** no

### B10. Draw along the edges of a building
- **Job:** trace windows and roof lines so the laser lands on them.
- **BEYOND** (narration, not counted): a new frame with the laser cursor on, so the beam shows on the wall where the mouse is; click the corners, then drag points into place. `bLpaT-u27MA` 18:09 to 20:16, 2018
- **Here:** no frame editor and no laser cursor. An SVG drawn in another program can be imported, then bent to fit with Corner Pin or Warp.
- **Verdict:** can't here.
- **How often:** seldom, but it is the whole job in mapping
- **A walk could try it:** no, it needs a surface and a beam
- **Already tracked:** `plans/2026-12-15-own-content/00-plan.md` P3, Future; I found no plan for the laser cursor

### B11. Share one heavy picture among lasers automatically
- **Job:** a detailed logo flickers on one laser; six draw a part each on the same spot.
- **BEYOND, about 11 inputs after aligning them** (pictures and narration): Settings, Projection Zones, the first zone, Distribution, add the other five, enable, OK. FB4 only. `RkmSTHC0lTE` 5:13 to 6:31, 2018
- **Here:** nothing divides a frame's points between lasers. The Fit guard draws fewer points instead.
- **Verdict:** can't here.
- **How often:** seldom
- **A walk could try it:** no, whether it flickers needs lasers
- **Already tracked:** listed as niche in `plans/2026-12-15-beyond-gaps/00-overview.md` §3

### B12. Dim the light in part of the area
- **Job:** 40 % where the crowd is, full above.
- **BEYOND, about 9 inputs** (counted from narration; YouTube refused the pictures): Settings, Projection Zones, the attenuation tab, the notice, enable, a percentage, a tool, draw, OK. `89xLGkicUjI` 1:37 to 2:44, 2014
- **Here:** a blocked area is fully dark. Up to 8 rectangles, no percentage, no freehand.
- **Verdict:** can't here. It belongs to the safety stage, so it is the owner's call, and the README says the app has no audience-scanning safety.
- **How often:** seldom
- **A walk could try it:** no
- **Already tracked:** left out on purpose in `plans/2026-12-15-beyond-gaps/00-overview.md` §3

### B13. Try a four-laser rig with no lasers
- **Job:** learn the program, or write a show at home.
- **BEYOND, about 23 inputs** (pictures for the hardware window, narration for the rest): Settings, the hardware window, add a demo projector four times (8), close; then give three zones their projector (12). `E7eL4onv4IM` 0:26 to 0:50, 2020
- **Here, about 21 inputs** (read, not run): Projectors tab; four times Add Manual, type an address, Add, tick On, confirm the safety zone question.
- **Verdict:** much easier there, by what you must know. The empty tab offers Scan or an address (`status/words.clj:144`); nothing says a made-up address will do. The README's way is a second program.
- **How often:** seldom, but it is a new user's first hour
- **A walk could try it:** yes
- **Already tracked:** no

### B14. Resize or recolour one of two looks while both play
- **Job:** the beams fit, the logo is too big.
- **BEYOND, 2 inputs** (counted from pictures, in QuickShow): choose Cue in Live Control, drag the size slider. `4I-hWbi7E5E` 9:02 to 9:52, 2014
- **Here, 5 inputs** (read, not run): Alt-click the cell, click the item, Scale, drag, close. It changes the saved cue, so putting it back is another step.
- **Verdict:** much easier there.
- **How often:** every show
- **A walk could try it:** yes
- **Already tracked:** no

### B15. See the rig in 3D before the show
- **Job:** see how the beams cross in the room before the lasers are hung.
- **BEYOND** (narration, not counted): View, 3D Preview, place the lasers by hand or with a typed line. `HhYWmvkEop4` 2:42, 2024
- **Here:** flat panes only.
- **Verdict:** can't here, on purpose: a README non-goal.
- **How often:** often
- **A walk could try it:** no
- **Already tracked:** README, Non-Goals

### B16. Send a cue to a second laser as well
- **Job:** the same picture on two lasers.
- **BEYOND, 5 inputs** (narration): right-click, Cue Properties, the zone, the arrow, close. `1OjDRpIlfM0` 5:39, 2014
- **Here, about 6 inputs** (read, not run): Alt-click, the Target chip, Combine, tick two, close. One group that holds both is 4.
- **Verdict:** about the same.
- **How often:** every show
- **A walk could try it:** yes
- **Already tracked:** no

### B17. Chase a look from laser to laser
- **Job:** the look jumps along the row, a laser a beat.
- **BEYOND, about 13 inputs** (partly from pictures): right-click, New Destination, add three steps, four ticks, a rate, OK, with groups set up first. `6-kEb8vFqj4` 3:28, 2020
- **Here, about 14 inputs** (read, not run): Alt-click, Target, Steps…, + Row four times, remove the Left and Right rows (4), Chase, two closes. `views/components/step_grid.clj`
- **Verdict:** about the same. Alternating Left and Right is 3 inputs here.
- **How often:** every show
- **A walk could try it:** yes
- **Already tracked:** built (target steps)

### B18. Find out which laser is which
- **Job:** match the lasers in the program to the ones on the truss.
- **BEYOND, about 11 inputs for eight** (narration): Settings, Projection Zones, show it now, tick each; every pattern carries its number at once. `JQnQYPq5WzU` 0:44, 2020; `1OjDRpIlfM0` 3:45, 2014
- **Here, about 17 for eight** (read, not run): the Projectors tab, then right-click each card and Identify; it flashes for 3 seconds. Then drag the cards into order.
- **Verdict:** about the same. The patterns here carry no number and show one after another.
- **How often:** every show
- **A walk could try it:** no, it needs lasers
- **Already tracked:** no

### B19. Give each column of cues its own lasers
- **Job:** play the lasers like channels: a column each.
- **BEYOND, about 28 inputs for eight columns** (from pictures and narration): Groups, Default Group Destinations, then a tab, a zone and an arrow for each group. `6-kEb8vFqj4` 1:00 to 2:43, 2020
- **Here, 16 inputs** (read, not run): click a column's number, pick a target. `views/components/target_control.clj:197`
- **Verdict:** easier here, and Left, Center, Right, Odd and Even need no making.
- **How often:** often
- **A walk could try it:** yes
- **Already tracked:** built

### B20. Send a track, or one clip, to other lasers in a show
- **Job:** the melody on the sides, the kick in the middle.
- **BEYOND, about 8 for a track** (narration): right-click, properties, the tab, Edit, a zone, the arrow, OK twice. `1OjDRpIlfM0` 7:23 to 8:32, 2014
- **Here, 2 for a track, 3 for a clip** (read, not run): right-click its header and pick under Target; or click the clip, its Target chip, the group. `views/components/visual_editors/timeline/header.clj:140`
- **Verdict:** easier here.
- **How often:** every timeline show
- **A walk could try it:** yes
- **Already tracked:** built

### B21. Fit every logo to a smaller screen at once
- **Job:** at the venue the screen is smaller than planned, and the show's logos are on two tracks.
- **BEYOND, 20 inputs or more** (narration): add two buses, set each up in its properties, open every track to both, add an effect to each. `_u86OuNApnQ` 3:49 to 7:59, 2016
- **Here, about 7** (read, not run): select the tracks, group them in a folder, click it, add Scale from the browser, drag. `views/components/visual_editors/timeline/device_chain.clj:294`
- **Verdict:** easier here. The mapping lesson lays its wipe over the whole building with the same kind of bus (`bLpaT-u27MA` 42:45), so a folder serves there too.
- **How often:** often
- **A walk could try it:** yes
- **Already tracked:** built

### B22. Keep the beam off one spot
- **Job:** no light on the video projector.
- **BEYOND, about 9** (narration): the attenuation map, as in B12. `JQnQYPq5WzU` 3:02, 2020
- **Here, about 5** (read, not run): Projectors tab, the card, + Add blocked area, drag it, drag an edge. Copy to… gives it to other lasers. `views/components/safety_editor.clj:291`
- **Verdict:** easier here for a rectangle that must be dark.
- **How often:** every show
- **A walk could try it:** yes
- **Already tracked:** built

### B23. Find out why a picture flickers
- **Job:** learn whether a picture is too heavy, and what makes it so.
- **BEYOND, about 3** (narration): Tools, Frame Analyzer, pick the hardware, then read graphs of points. `KlcD7y9E7QE` 0:10, 2020
- **Here, 0 to 1 inputs** (read, not run): the cell's tooltip names the laser and its fps; the editor names the heaviest item. `views/components/load_warning.clj:88`
- **Verdict:** easier here. BEYOND shows far more to someone drawing frames.
- **How often:** often
- **A walk could try it:** yes
- **Already tracked:** built

## Worth walking

All of these need lasers in the rig but no hardware. Give each laser a preview pane.

1. **B1, the ripple.** With one circling cue on four lasers, make each laser follow the one before by a beat.
2. **B5, move it while it plays.** Start a look everywhere, then put it on the even lasers, then on the left half, without stopping it.
3. **B7, keep this pair.** With two cues playing on two lasers, make one cell that plays both.
4. **B6, turn one down.** While one cue plays on four lasers, bring the left one to about half and leave the rest.
5. **B9, aim and re-aim.** Put a single beam on each of four marks in turn, in two cues, then move one mark and fix both.

B13, a rig without lasers, is the best sixth, since a new user meets it first. B3 is common but already waits on the owner's decision, so a walk would add little.

**For B6:** the preview may not show a laser's calibration, so a walker who dims a laser through RGB Curves might see no change. Check what the pane draws before writing the card.

## What I couldn't settle

- Whether pressing one destination in BEYOND always releases the last. The pictures show two lit at once, which may be one per channel. If it doesn't, B5 is 2 inputs a change there.
- Whether four copies of a cue, pressed a beat apart, would stay offset here. The clock pulls a cue's phase towards a target, so I didn't offer it as a way round for B1.
- B2's way round and B9's scaled-down circle come from reading the code. Try both before a walk relies on them.
- YouTube refused the pictures for `89xLGkicUjI`, so B12 is from narration.

## Lessons with nothing to compare

- `VKJngaPCfcw`: licences, and which controller is the master.
- `OxdeiIogHZI`: getting the free licence, moving QuickShow files.
- `uw1YWdgP06c`: settings of Pangolin hardware. Its colour shift is in `plans/2026-12-15-scanner-tuning`, and needs a laser to judge.
- `NVcluZmMQvw`: network and CPU monitors, and tuning for a slow computer.
- `3EZF7SJrSxI`: the same lesson as `1OjDRpIlfM0`.
- `iz8RB_G9VHM`: the four stacking parts in one (B8).
