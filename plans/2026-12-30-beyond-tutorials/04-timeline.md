# Timeline shows and timecode: jobs in BEYOND's tutorials, and here

**Status:** Review (2026-12-30)   **Last verified against:** 3a7208f7a

## The short version

- **The best find is the plainest: fading a clip in and out.** In BEYOND you drag a handle in each top corner of the clip. Here it takes an effect, a curve and four points. Nobody has this tracked.
- **A look used many times is changed once there.** Its clips point at one entry in a cue list. Here every clip is a copy. Setting several clips together is built on `timeline-panel/integration` and narrows this a lot, but you still have to find and select every copy.
- **BEYOND has marks on the timeline; here there are none.** You tap them in by ear or import them, and clips snap to them.
- **Ten jobs can't be done here.** Three follow from decisions already made (no sound or video playback, no timecode out, no scanning shared between lasers).
- **Easier here:** sending a whole show to one place, a left and right answer, and stretching a clip without disturbing its curves.
- **The surprise:** the narrator only hints at the fade handle ("a little slider"). It shows in the pictures and in BEYOND's own status line.

**How I counted.** From the main window, with a show that already has its clips. Opening it costs 1 in BEYOND (Timeline) and 3 here (Shows, right-click, Open in Editor), included below. Everything here was read, not run. `tl/` is `src/laser_show/views/components/visual_editors/timeline/`. "The branch" is `timeline-panel/integration` at `9abd77993`, not merged.

## Jobs

### D1. Fade a look in and out
- **Job:** a clip should come up over a beat and die away over the last two, not snap on and off.
- **BEYOND, 3 inputs** (counted from pictures): Timeline · drag the handle in the clip's top left corner · drag the one in the top right. The clip draws the slope and the preview dims. `vJrxj9VURbM 8:09-8:14`, 2015 (the end handle); both handles on a picture clip in `ic_--sLh06k 1:37-1:58`, 2013. BEYOND's longer way, four brightness keys, is at `vJrxj9VURbM 15:53-16:17`.
- **Here, 11 inputs** (read, not run): open 3 · select the clip's effects: Effects in the browser, double-click Intensity (2) · **+ Automation**, **Curve for Amount** (2) · click the line twice for the two full points (2) · double-click low at the start (1) · drag the last point to the floor (1). `tl/add_automation.clj:53`, `tl/gesture.clj` `lane-start`. This assumes the clip is selected and the cursor is at its end, as it is just after adding it; otherwise add 1 or 2.
- **Verdict:** **much easier there.** Also a trap: Amount goes to 3 (`animation/effects/intensity.clj:23`), so the lane's top is 300 %, and a fade drawn corner to corner reaches full a third of the way up. Six clips cost about 13 there, and 30 or more here even with one curve on the track.
- **How often:** every show
- **A walk could try it:** yes
- **Already tracked:** no. Walk E3 has one fade in it, but no plan has fade handles.

### D2. Change a look everywhere it's used
- **Job:** the chorus look is in eight places among other clips, and the client wants it red.
- **BEYOND, 6 inputs** (counted from pictures): Timeline · Cue List · right-click the look, Edit Shape, a colour, OK. All its clips turn red. `bZPQmnIX5Y0 6:54-7:08`, 2020. Needs the clips to have come from the cue list; dragging from it costs the same as from anywhere else. Clips dragged from the main grid are linked too, but the 2015 lesson says only until the show is saved (`vJrxj9VURbM 4:51-5:08`).
- **Here, 27 inputs** (read, not run): open 3, then for each clip select it, open Color, pick (24). On the branch **13**: open 3, select eight, open Color, pick. A look from the grid takes about 20: edit the cue, open the show, pick the cue in the browser, select eight clips, **Replace 8 Clips with**. Clips hold copies (`events/handlers/timeline/common.clj:194`), and Replace keeps each clip's old colour when both looks have one (`timeline/model.clj:1135`), so it can't do the recolouring of a preset.
- **Verdict:** **much easier there**, and it grows with every copy. If the look has a track to itself, a Set Color on the track does it here in about 8.
- **How often:** often
- **A walk could try it:** yes
- **Already tracked:** partly: `plans/2026-12-29-edit-many-clips` phase 1, built on the branch. Finding all the copies, or linking them, is not tracked.

### D3. Mark where things happen in the song
- **Job:** before placing anything, put a mark on each hit and each new part, then line the clips up with the marks.
- **BEYOND, 5 inputs and one key a mark** (counted from pictures): Timeline · the marks button · OK on the box that explains it · Play · tap keys, each giving its own colour · Play again to pause. Clips snap to the marks. `bZPQmnIX5Y0 4:56-5:24`, 2020
- **Here:** no marks, locators or named parts (searched `marker`, `locator`, `cue point`, `section`, and the ruler's menu and keys in `tl/canvas_input.clj`). Snapping knows only the grid (`timeline/model.clj:176`). The nearest thing is recording: open 3 · **Record ▸ Add performance tracks** (2) · lock the tempo, or HIT moves it (1) · learn a key for HIT on Perform (4) · ● and again to stop (2), so 12 and the taps. That gives lit clips, not marks. Clips can't be renamed on screen either (`:rename-clip` in `timeline/model.clj:1178` has no control).
- **Verdict:** **can't here.** Recording is a good answer to "place hits by ear", not to "show me where the drop is".
- **How often:** every show
- **A walk could try it:** yes, as a map of named parts at given bars. Tapping by ear needs sound.
- **Already tracked:** `plans/2026-12-03-ux-review/03-timeline-and-sync.md:211`, one line in a sketch, never planned.

### D4. Bring in the marks someone made in their audio program
- **Job:** the producer sends a list of cue points from Reaper or CuePoints, with names and colours.
- **BEYOND, 6 inputs** (counted from pictures): Timeline · File · Import markers · double-click the file · OK · OK on the note that some lie past the end. An offset can be set on the way. `sxtyWUkx4HI 0:45-1:33`, 2024. It writes them out again too.
- **Here:** a marker list can't be read. If they send a MIDI file instead, 6 inputs: open 3 · the folder button · **Import MIDI Notes…** · double-click the file (README, Timeline Shows). Notes land by beat, the file's tempo is ignored, and they can be turned into looks, which BEYOND's marks can't.
- **Verdict:** **can't here** for the file they'd normally send; as quick, and more useful, with MIDI.
- **How often:** often, for people who build to a finished track
- **A walk could try it:** no, it needs a prepared file in the sandbox and nothing here opens it
- **Already tracked:** no

### D5. Build a show against the song or the video
- **Job:** see the waveform, hear the beat while dragging, and play picture and light from one place.
- **BEYOND, 3 inputs** (counted from pictures and narration): Timeline · double-click the media track · double-click the file. `1qmUZC1DkVI 0:20-1:20`, 2015; `ic_--sLh06k 0:50-1:05`, 2013
- **Here:** can't. Play the song in another program that sends timecode, and follow it.
- **Verdict:** **can't here**, on purpose (README, Non-Goals). Three of my lessons build on this step, so expect newcomers from BEYOND to ask first for it.
- **How often:** every show
- **A walk could try it:** no, it needs sound
- **Already tracked:** `plans/2026-12-13-alpha-readiness-review/04-missing-features.md` F13 asks for a how-to in the README; there is none yet.

### D6. Send the client a video of the show
- **Job:** they want to see it on a phone before saying yes.
- **BEYOND, 7 inputs** (menu from narration, dialog from pictures): Timeline · File · Export show, multimedia mixdown · Laser only · Start · a name · Save. It can also take just a stretch of the show. `8VM4nbU6D_E 0:58-5:15`, 2017
- **Here:** can't. A show exports as `.ild` (the row's menu, `src/laser_show/views/components/show_table.clj:465`) or through an add-on's exporter, neither of which a client can open. Searched `video`, `mp4`, `gif`.
- **Verdict:** **can't here.** A screen recorder is the way round.
- **How often:** often, for paid work
- **A walk could try it:** no, there is nothing to find
- **Already tracked:** no. `plans/2026-12-09-protocols/05-phase-p5-raster-ndi-citp.md` plans an off-clock rasterizer, which is the hard half of it.

### D7. One picture passes behind another
- **Job:** a ball crosses in front of a line, and the line must disappear where the ball covers it.
- **BEYOND, 6 inputs** (from pictures; both clips were already set, so the ticks are counted from the panel): Timeline · click the front clip · the Event tab · tick that it makes a mask · click the back clip · tick that it hides inside masks. `vJrxj9VURbM 32:56-33:50`, 2015
- **Here:** can't. The Clip effect hides what is inside a fixed rectangle (`animation/effects/shape.clj:1156`); no clip's outline can hide another's. Searched `mask`, `occlu`, `inside`.
- **Verdict:** **can't here.** A box-shaped front picture can be faked by animating Clip's four edges.
- **How often:** seldom for beams, often for graphics shows
- **A walk could try it:** yes
- **Already tracked:** no

### D8. Run the lighting desk from the laser show
- **Job:** the laser show is the master, and the desk follows its time.
- **BEYOND, about 15 inputs** (from narration): the timecode output and its universe in Configuration, a check of the DMX settings, then the show's own output box. `Q7-rxTes0-g 2:36-3:49`, 2016; over MIDI, `w1jY0zx-5AE 1:17-1:43`, 2019
- **Here:** can't; timecode only comes in. Searched `timecode out`, `send`, `ArtTimeCode`.
- **Verdict:** **can't here.** A third program must feed both.
- **How often:** seldom; the sound desk or the playback usually leads
- **A walk could try it:** no, it needs a network
- **Already tracked:** left out as niche, `plans/2026-12-15-beyond-gaps/00-overview.md` §3

### D9. Make a show follow timecode
- **Job:** the song starts at 01:00:00:00 on their timecode, and the lasers go with it.
- **BEYOND, about 15 inputs** (from narration): choose the MIDI device and turn MIDI timecode on (8), then Timeline · right-click the show's tab · Show properties · the timecode input tab · enable · OK · TC-IN. `w1jY0zx-5AE 0:22-1:13`, 2019; `-rmGb6Cja5k 2:08-2:24`, 2020. TC-IN must be on as well as the box.
- **Here, about 10 inputs** (read, not run): Settings, Connect the MIDI input (2; MTC from any input is the default), then open 3 · **Lock** the tempo · type **Starts at** and Enter (3) · **MTC**. `tl/inspector.clj` `timeline-section`; README, Timeline Shows.
- **Verdict:** **about the same.** Here it stays set, warns when two shows overlap, and a whole playlist can be laid out an hour apart by the rekordbox import. BEYOND doesn't ask for a tempo first. Art-Net timecode isn't connected here yet.
- **How often:** every show, for touring work
- **A walk could try it:** the show's half only; P3 did, and went well
- **Already tracked:** Art-Net in, `plans/2026-12-09-protocols`

### D10. See the timecode from across the room
- **Job:** during the show, be sure from a distance that the clock is running.
- **BEYOND, 2 inputs** (counted from pictures): View · Show Big Timecode Window, then stretch it. `sxtyWUkx4HI 2:14-2:30`, 2024
- **Here:** can't. The incoming time is a small chip on Shows and in the editor's toolbar, and a line in Settings. Searched `clock`, `fullscreen`, `readout`.
- **Verdict:** **can't here.** Small to build, since the app already has the number.
- **How often:** every timecode show
- **A walk could try it:** no, it needs timecode
- **Already tracked:** no

### D11. Show only the tracks I'm working on
- **Job:** thirty tracks, and I want just the centre lasers'.
- **BEYOND, 3 inputs** (counted from pictures): Timeline · the box under the track names · type "center". The other tracks go away until it's cleared. `sxtyWUkx4HI 1:50-2:06`, 2024
- **Here:** can't filter. Tracks fold in folders, one click each, if someone sorted them so beforehand; S solos a track but still shows the rest. The only search in the editor is the browser's (`tl/header.clj`, `tl/browser.clj`).
- **Verdict:** **can't here.** Folders are the better habit; a search needs none.
- **How often:** often in big shows, never in small ones
- **A walk could try it:** yes, with a saved project of 20 or more tracks
- **Already tracked:** no

### D12. One movement on many clips, changed later in one place
- **Job:** six clips get the same colour chase, then all six should go twice as fast.
- **BEYOND, about 12 inputs** (partly from pictures): make it on one clip, then right-click it and move it to the effect list (2), open that list (1), drag it onto the other five (5), and later click it and change the speed (2). `bZPQmnIX5Y0 7:09-7:30`, 2020
- **Here, about 33 inputs** (read, not run): the effect goes on each clip by itself, and each is changed by itself. On the branch **about 13**: select six, double-click the effect, set it, change it.
- **Verdict:** **much easier there** at this commit, about the same once the branch lands. The tie differs: there it lasts, here it holds while the clips are selected together (the owner's choice, D1 in that plan).
- **How often:** often
- **A walk could try it:** yes, it is card P1
- **Already tracked:** `plans/2026-12-29-edit-many-clips` phases 3 and 4, built on the branch

### D13. One sweep across a row of clips
- **Job:** three clips in a row turn as one long move, not three short ones.
- **BEYOND, about 13 inputs** (counted from pictures): right-click the track, add an effect line, double-click in it, drag both ends to fit, add the effect, set its start and end keys. `vJrxj9VURbM 20:48-21:57`, 2015
- **Here, about 11 inputs** (read, not run): open 3 · click the track's name · Effects · double-click Rotation · **+ Automation**, **Curve for Angle** · three clicks and drags for the two ends. README, Timeline Shows; `tl/device_chain.clj`.
- **Verdict:** **about the same.** There an effect clip shows its reach; here the curve runs the length of the track.
- **How often:** often
- **A walk could try it:** yes
- **Already tracked:** no need

### D14. A shape grows, turns or draws itself in
- **Job:** one clip that starts from nothing and opens up over four bars.
- **BEYOND, 11 inputs** (from narration, checked against pictures of the brightness lane): unfold the track, double-click the clip's Size line, type 0, click away, drag the key to the start, then the same for full size at the end. Seven such lines are there on every clip. `vJrxj9VURbM 10:37-12:11`, 2015
- **Here, about 15 inputs** (read, not run): open 3 · Effects, double-click Scale, tick Uniform (3) · click the start, turn on **◆**, type 0 (5) · click the end, type 1 (4).
- **Verdict:** **about the same.** The ready-made lines save the four inputs that every effect costs here, and nothing has to be known to find them.
- **How often:** every show
- **A walk could try it:** yes; E3 and P2 come close
- **Already tracked:** walks E3 and P2, `plans/2026-12-28-timeline-user-walks/01-report.md`

### D15. Make a clip longer without moving what happens in it
- **Job:** its flashes are timed to the notes, and it must run on two more beats.
- **BEYOND, 5 inputs** (counted from pictures): Timeline · right-click an effect line · High resolution mode · Yes · drag the end. Without the first three, every key slides. `vJrxj9VURbM 28:52-29:16` and `29:52-30:04`, 2015
- **Here, 4 inputs** (read, not run): open 3 · drag the end. Curves are kept in beats from the clip's start (`timeline/automation.clj:274`).
- **Verdict:** **easier here.** One input instead of four, and no mode to know about.
- **How often:** often
- **A walk could try it:** yes
- **Already tracked:** no need

### D16. Send a whole show to one place
- **Job:** tonight everything goes on the graphics laser.
- **BEYOND, 11 inputs** (counted from pictures): Timeline · right-click a track · Track Properties · Projection Zones · Edit · pick the zone · the arrow · OK · Assign to all tracks · OK · OK. `vJrxj9VURbM 3:20-3:42`, 2015
- **Here, 5 inputs** (read, not run): open 3 · **Target** at the bottom of the editor · the group. `views/dialogs/timeline_cue_editor.clj:113`. Tracks and clips with a target of their own keep it.
- **Verdict:** **easier here.** And a new show already plays on every laser.
- **How often:** every show
- **A walk could try it:** yes
- **Already tracked:** no need

### D17. Left and right answer each other
- **Job:** one shape, left on the beat, right on the next.
- **BEYOND, 20 or more inputs** (from narration): make zones for left and right, a track for each and its zones, then a clip for every beat. `vJrxj9VURbM 23:48-28:01`, 2015. It has newer ways (multi-zone effects, `e1M8WyTnHoo 3:26`), which this area's lessons don't count out.
- **Here, about 7 inputs** (read, not run): open 3 · **Target** at the bottom · **Steps…** · set one step a beat (2). It starts as Alternate (`routing/step_grid.clj:189`), and Left and Right exist from the start.
- **Verdict:** **easier here** for one look. With a different picture on each side it is clip by clip in both (card E4, 33 inputs).
- **How often:** every show
- **A walk could try it:** yes
- **Already tracked:** no need

### D18. Go round one passage while I work on it
- **Job:** hear and see bars 9 to 12 over and over.
- **BEYOND, 6 inputs** (from narration): Timeline · click the start · From · click the end · To · Play. `bZPQmnIX5Y0 1:01`, 2020
- **Here, 6 inputs** (read, not run): open 3 · drag across the bars · Ctrl+L · Space. README, Timeline Shows.
- **Verdict:** **about the same**; here it is half as many once the show is open.
- **How often:** every show
- **A walk could try it:** yes; B3 and L2 do
- **Already tracked:** `plans/2026-12-29-loop-that-fits`

### D19. Make lines sparkle, or taper at their ends
- **Job:** a finishing touch on a logo.
- **BEYOND, about 6 inputs** (from narration): add Color Noise or Soft Line Endings to the clip and set two or three numbers. `_ZtA4MdGWTY 17:38` and `26:56`, 2015
- **Here:** can't as shown. Random moves the whole picture at once: it has no Spread (`animation/modulators.clj:117`). Intensity over Point Index softens the ends of the whole path, not of each line. Searched `noise`, `sparkle`, `stroke`.
- **Verdict:** **can't here.** The effects reader should have the last word on this one.
- **How often:** seldom for beams, often for graphics
- **A walk could try it:** yes
- **Already tracked:** no

### D20. Two lasers share one heavy logo
- **Job:** a logo flickers on one laser, so two draw half each on the same spot.
- **BEYOND** (from narration, not counted): line up two zones, then enable distribution. `e1M8WyTnHoo 0:32-2:23`, 2017. It needs their own hardware.
- **Here:** can't. Two lasers can draw the same picture, not half each.
- **Verdict:** **can't here**
- **How often:** seldom
- **A walk could try it:** no, flicker needs real lasers
- **Already tracked:** left out as niche, `plans/2026-12-15-beyond-gaps/00-overview.md` §3

## Worth walking

Wait for `timeline-panel/integration` to land first: it changes D2 and D12.

1. **D1, fades.** Six looks, one after another over 16 bars, each coming up over a beat and dying over its last two. They'd have to find Intensity, then its curve, then make 24 points without going past 100 %.
2. **D2, one look in many places.** A saved show has the same look in eight places among others, on three tracks. Make it red and smaller everywhere, touching nothing else. They'd have to find all eight.
3. **D3, a map of the song.** Given a list (intro 1, verse 9, drop 25, break 41, drop 49), write it on the timeline so someone else can read it, then place a look at each drop. They'd have to invent a way.
4. **D7, in front and behind.** A circle crosses a line and hides it. They'd have to find that nothing does this, or fake it with Clip.
5. **D12, one chase on six clips.** Card P1 again, on the branch: does the new way hold up against BEYOND's lasting link?

D11 is the reserve; it needs a saved project with many tracks.

## Lessons with nothing to compare

- `4RllP3HaXG8` (2015): opens shows from Pangolin's older program.
- `xHz-_vH_X_I` (2020): turns old shows stored as sound files into frames. This app can't, and few have such files.
- `QM3VEFFqUvs` (2016): a show reel with no steps. Text only; I didn't look at its pictures.
- `_NdSE_p01uE` (2016): the same job as D9 with an older reader; its device half is only for that box.
- `e1M8WyTnHoo` (2017), most of it: feature news. Cue groups belong to the live reader; the rest is their hardware's settings.

## Not settled

- **BEYOND's transitions between clips.** The panel has a choice for overlaps and one for "next event" (`vJrxj9VURbM 8:02`). No lesson uses them, so I didn't count a crossfade. Here one is two fades on two tracks.
- **Whether fade handles stay put when a clip is stretched** in BEYOND. Here the closing fade stays where it was and has to be moved.
- **Which of the older clicks have changed.** The foundations lesson is from 2015, version 1.95. The cue list, effect list and marks were seen again in 2020.
- **The README doesn't mention the Clip effect** in its list of Shape effects.
