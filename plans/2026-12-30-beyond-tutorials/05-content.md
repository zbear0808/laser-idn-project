# Making content: jobs in BEYOND's tutorials, and here

**Status:** Review (2026-12-30)   **Last verified against:** 3a7208f7a

## The short version

Of 19 jobs, 7 are much easier in BEYOND, 4 can't be done here, 6 cost about the same and 2 are easier here. BEYOND wins where a cue starts from a picture, a hand drawing or separate beams: here a PNG can't be traced, nothing can be drawn, and only a straight fan can be made of beams. It also wins on small everyday things: its editor shows the cue while you build it, a pulse is one menu pick, and what is playing becomes a cue in three inputs. This app is easier for text that moves, and for a picture that flickers.

What surprised me: the four long beam-cue lessons (2017) come out level. Keyframes with the Point Index or Position X driver, Repeats, Scroll and Step make every one of them in about as many inputs. But an operator has to work out that dashes and running accents are made under "Enable" in a keyframe panel. BEYOND's colour effect has repeats and speed on it, so the counts hide a difference in how easy each is to find.

**How I counted.** A menu's submenus open on hover, so a pick from a nested menu is a click to open it and one to pick. A number is two inputs: click the field, type. A new project here has its 32 cells full (`resources/default-show/`), so every new cue costs one scroll to the empty fifth row; BEYOND's lessons start on an empty page. "Here" is read from the code, not run. Streaming is taken as already on, on both sides.

## Jobs

### E1. A ring (or triangle, or square) of separate beams
- **Job:** eight red beams in a ring, for haze, instead of a drawn circle. The basic beam-show look.
- **BEYOND, 7 inputs** (counted from pictures): right-click a cell, New Shape (a circle is already there), the beam-mode button, the points menu, a number, a colour swatch, OK. Another shape is one more click; points per beam sets how hot each beam is. `vfgIJJxtyDc 1:20`, 2020; `95yGZyu7zP4 1:03` and `VN_2CDVSZjk 0:43`, 2017
- **Here, 19 inputs, and not the same thing** (read, not run): scroll, double-click the empty cell, Circle, colour (2), Point Count 128 (2), Intensity tab, Intensity, Enable, Driver to Point Index (2), double-click low in the lane at about 10%, Shift-click the first keyframe, Interp to Step (2), Repeats 8 (2), Close. That gives eight short arcs, with no extra dwell on them. Only **Beam Fan** makes real beams, and it is a straight line (`src/laser_show/animation/generators.clj:169`); Circle, Square, Triangle and Star have no beam setting (`src/laser_show/animation/presets.clj`). About 4 inputs if a stock cue will do: Browser, the Cones 1 example, scroll, drag one of its beam rings. Its number of beams and their places are fixed in an `.ild` (`resources/examples/SOURCES.md`, "The keyboard workspace")
- **Verdict:** much easier there. One button turns any shape into beams; here you need a trick, or a stock cue you can't change
- **How often:** every show
- **A walk could try it:** yes
- **Already tracked:** no. The gaps plan doesn't list it

### E2. A shape that pulses on the beat
- **Job:** a green triangle that grows and shrinks once a beat.
- **BEYOND, 8 inputs** (counted from pictures): right-click, New Shape, triangle, swatch, Add, Zoom, its beat button, OK. The zoom starts with a usable range (10 to 100%). The move alone is 3. `vfgIJJxtyDc 2:26–2:47`, 2020
- **Here, 14 inputs** (read, not run): scroll, double-click, Triangle, colour (2), Scale, Uniform Scale, **Numeric**, ∿ on X Scale, Min (2), Max (2), Close. The move alone is 8. Period starts at 1 beat, so that is free
- **Verdict:** much easier there. Scale and Translate open in Visual mode, which has no ∿; it only appears under Numeric (`src/laser_show/views/components/effect_param_ui.clj:43-58`), while Rotation and the hue effects have it in both. The new wave then runs the whole range of the parameter, −5 to 5 for Scale and −2 to 2 for Translate (`src/laser_show/animation/modulator_defs.clj`), so the shape flips inside out or leaves the picture until both ends are typed. The Effects tab's stock Zoom and Throb cells do it in a click, but to every cue that plays; copying one onto a cue's own item is 7 inputs (Copy Effects, then paste into Item Effects) and nothing on screen says it can be done
- **How often:** every show
- **A walk could try it:** yes
- **Already tracked:** the wild starting range, `plans/2026-12-03-ux-review/02-building-looks.md` BL-12 and F3. The ∿ missing from Visual mode: no

### E3. A line that hops in steps on the beat
- **Job:** a line with bright spots that jumps between heights and widths on the beat, not smoothly.
- **BEYOND, about 40 inputs** (counted from pictures; a drag or two may be missed): a line in beam mode with its beams joined, then three oscillating effects, each with start, finish, beats and "discrete steps" picked from a menu. The up-and-down hop alone is about 11. `VN_2CDVSZjk 0:22–4:06`, 2017
- **Here, about 49 inputs** (read, not run): Horizontal Line and Beam Fan in a group; on the group, Translate, Scale and Scale, each with Enable, keyframes placed in the lane, a sweep to select them, and Interp to Step. The hop alone is also 11: Translate, Enable, show Y (2), drag the first keyframe, double-click three more, sweep, Interp (2)
- **Verdict:** about the same. Here the steps can be any heights, not evenly spaced ones; there you type exact ends
- **How often:** often
- **A walk could try it:** yes
- **Already tracked:** no

### E4. A dotted line that runs
- **Job:** red dashes moving along a line.
- **BEYOND, 24 inputs** (counted from pictures): new line, size and points from menus, a colour effect with red and black, gradient to discrete, repeats 20, speed 60. `ZpqSPlYxH7k 0:14–2:16`, 2017
- **Here, 24 inputs** (read, not run): scroll, double-click, Beam tab, Horizontal Line, colour (2), Length (2), Point Count (2), Intensity tab, Intensity, Enable, Driver to Point Index (2), double-click low at the lane's middle, Shift-click, Interp to Step (2), Repeats (2), Scroll (2), Close. Or drag Running Dashes from the Sheets 1 example, about 4
- **Verdict:** about the same, once you know that dashes are made with keyframes across the points
- **How often:** often
- **A walk could try it:** yes
- **Already tracked:** no

### E5. A red ring with twelve white accents running round it
- **Job:** a layered ring with bright spots chasing round.
- **BEYOND, 19 inputs** (counted from pictures): a synthesized image with a red circle, duplicated, the copy in beam mode with 12 points, white, and a beam speed. `95yGZyu7zP4 0:21–2:06`, 2017
- **Here, 23 inputs** (read, not run): one Circle (radius, points), then Set Color with Enable, Point Index, a red keyframe after the white one, Interp to Step, Repeats 12, Scroll, Close
- **Verdict:** about the same in inputs. BEYOND's accents dwell, so on a laser they are hotter; ours are only painted white
- **How often:** often
- **A walk could try it:** yes
- **Already tracked:** no

### E6. A line that seems to fall towards the crowd but stays put
- **Job:** a high beam that looks as if it is coming down, while it stays at a safe height.
- **BEYOND, about 37 inputs** (counted from pictures): turn 0 to 90°, turn back 0 to −90°, and a banded brightness effect moved between the two. `xWz1heeGcWM 0:34–5:03`, 2017
- **Here, about 35 inputs** (read, not run): Rotation with ∿ Sawtooth 0 to 90, copy and paste it with −90, Intensity with Position X keyframes and Repeats dragged between them. Order matters here in the same way
- **Verdict:** about the same
- **How often:** seldom
- **A walk could try it:** yes, but it tests whether the walker knows the trick, not the app
- **Already tracked:** no

### E7. A wavy ring that zooms and cycles through colours
- **Job:** a gear or flower tunnel, moving and multicoloured.
- **BEYOND, about 28 inputs** (counted from pictures; filmed in QuickShow, same editor): a circle, a modulator with 6 square waves, a zoom, a colour effect with repeats. `637lW5W3Q9k 3:04–5:46`, 2016
- **Here, about 35 inputs** (read, not run): Circle; Scale, Uniform, Numeric, ∿ Square with Spread 6; a second Scale for the zoom; Set Hue on a Sawtooth with Spread
- **Verdict:** about the same. If any figure of the kind will do, this app is easier: the Abstract tab's looks are moving pictures one click each, with the figure drawn beside the sliders
- **How often:** often
- **A walk could try it:** yes
- **Already tracked:** `plans/2026-12-23-friendly-abstracts/` for the looks

### E8. Repeat a figure round the centre
- **Job:** take one line and make a symmetrical star or snowflake of eight.
- **BEYOND, 3 inputs on a finished line** (counted from pictures, 5 s apart; the lesson has no sound I could read): Add, Kaleidoscope under the key effects, drag Copies. Moving effects put before it are copied too, and the count itself can move. `MBZqeWP1x7U 38:50–39:10`, 2013
- **Here, about 29 inputs on a finished line** (read, not run): copy the item, then seven times paste, Rotation, drag the dial, and click back in the list. No effect makes copies (`src/laser_show/animation/effects/`). Only Layered Waves has mirror boxes, for its own line (`src/laser_show/animation/abstraction.clj:103`)
- **Verdict:** much easier there. Changing the number of copies later means doing it again
- **How often:** often
- **A walk could try it:** yes
- **Already tracked:** no

### E9. See the cue while you build it
- **Job:** watch each change as you make it, without lighting the room.
- **BEYOND, 0 inputs** (counted from pictures): a large moving picture of the cue is in every editor from the start. "Show it now" puts it on the lasers in one click, when you want that. `vfgIJJxtyDc 1:04`, 2020
- **Here, 2 inputs, and it plays for real** (read, not run): move the editor off the grid, click the cue's cell, and watch the Preview Grid. The editor has no picture of the cue (`src/laser_show/views/dialogs/cue_chain_editor.clj`); only the two Abstract presets draw their figure, before its effects (`src/laser_show/views/components/figure_view.clj`). The cell has a still picture, usually behind the editor
- **Verdict:** much easier there. Nothing says you must play the cue to see it, and with Stream on that lights the lasers
- **How often:** every show
- **A walk could try it:** yes. Give it with E1 or E2 and watch what the walker does to see their work
- **Already tracked:** `plans/2026-12-03-ux-review/02-building-looks.md` F2; still open

### E10. Turn a client's logo picture into a cue
- **Job:** a PNG or JPG arrives by e-mail and must be on the wall tonight.
- **BEYOND, 4 inputs** (counted from pictures): the QuickTrace tab, Open image, the file, drag the result to a cell. Adjusting the trace is two or three more. `l9TJ4UmweQ0 0:10–0:26`, 2026; `637lW5W3Q9k 0:22–0:46`, 2016. With more control in the Media Tracer: 7 (right-click, New Media Trace, Open, file, a trace preset, a points preset, Export). `Bh-h7RraFi8 1:20–2:50`, 2026
- **Here:** can't (read, not run). **Import ILDA or SVG…** takes only `.ild` and `.svg` (`src/laser_show/events/handlers/ilda.clj:23`), and the browser lists only those. With an SVG it is 6: scroll, double-click, ILDA tab, Import, the file, Close
- **Verdict:** can't here. The way round is to trace it in Inkscape first, which the app doesn't mention
- **How often:** often
- **A walk could try it:** yes, with a PNG in the folder. Worth seeing whether the walker finds out why it isn't listed
- **Already tracked:** `plans/2026-12-15-own-content/00-plan.md` §9, as Future

### E11. Draw a video or a camera in laser
- **Job:** outline a clip, or trace a live feed over a video wall.
- **BEYOND, 7 inputs for a clip** (counted from pictures): as the Media Tracer in E10; Export makes every frame. A camera or a network feed goes in the same way. `Bh-h7RraFi8 1:47–2:59`, 2026
- **Here:** can't (read, not run). Nothing in `src/` reads video, a camera or NDI
- **Verdict:** can't here
- **How often:** seldom
- **A walk could try it:** no, it needs video files or a camera, and there is nothing to find
- **Already tracked:** `plans/2026-12-09-protocols/05-phase-p5-raster-ndi-citp.md` Q-PR-5-a, left for a plan of its own

### E12. Draw something by hand, and animate it frame by frame
- **Job:** a face that winks; or a sketch traced over a photo.
- **BEYOND, about 25 inputs for the face** (counted from pictures) and some 40 more for the wink: circle and freehand tools, a palette, copy, paste and move, then duplicated frames with the eye squeezed a little in each. A faded picture can lie behind the drawing. `637lW5W3Q9k 9:04–11:55`, 2016; `zsaNsuNYJU0 6:20–7:04`, 2020; `pNwgtBOH-Do 0:16`, 2026
- **Here:** can't (read, not run). There is no pencil, polygon or point editor. A face can be put together from circles and a wave, each moved with Translate. The wink is then easier here: one Scale with a keyframe, not a stack of frames
- **Verdict:** can't here
- **How often:** seldom for beam shows, often for graphics
- **A walk could try it:** yes, as "make a smiling face that winks"
- **Already tracked:** `plans/2026-12-15-own-content/00-plan.md` P3, Future. Its sketch has points and lines, but leaves out tracing over a picture

### E13. Outline part of a building or a set
- **Job:** a five-sided gable end, its lines on the real edges, drawn while looking at the wall.
- **BEYOND, about 13 inputs** (from narration; the pictures show the finished drawing and one shape selected): right-click, New Frames, its zone (2), Show it now, the laser cursor, the line tool, one click a corner, OK. The laser shows where the mouse is, so you click on the real corner. `zsaNsuNYJU0 7:10–7:46`, 2020; `bdYVP2i7ibc 2:56`, 2020
- **Here, about 36 inputs** (read, not run): five Horizontal Line items, each with Length, Rotation and Translate dragged until it fits, with the cue playing. A four-sided shape is easy: a Square with Corner Pin, whose four corners you drag. A fifth corner isn't
- **Verdict:** much easier there, for anything but a four-sided shape
- **How often:** often for mapping, seldom otherwise
- **A walk could try it:** yes, with a drawing of the gable to match in the preview
- **Already tracked:** the frame editor, `plans/2026-12-15-own-content/00-plan.md` P3. The laser cursor: no

### E14. Change the colour of one part of a picture
- **Job:** the client wants the whale white and the water blue.
- **BEYOND, 6 inputs** (counted from pictures, the last two from narration): right-click, Edit Frame, the select tool, click the part, a palette colour, OK. `637lW5W3Q9k 0:39–1:10` and `1:49`, 2016
- **Here, about 18 inputs, and only when a box fits round the part** (read, not run): copy the item, a Clip on each copy (one inside, one outside), Set Color on one. An imported picture is one item, all or nothing. Clip isn't in the README's list of effects
- **Verdict:** much easier there. With the SVG at hand, it's quicker to recolour it in the drawing program and import again
- **How often:** seldom
- **A walk could try it:** yes, with an `.svg` or `.ild` ready
- **Already tracked:** `plans/2026-12-15-own-content/00-plan.md` P3 has recolouring

### E15. Stop a detailed picture from flickering
- **Job:** a traced logo has too many points and flickers.
- **BEYOND, 6 inputs and then one for each point** (counted from pictures): Edit Frames, show the points, Show it now, the delete tool, then click points away by hand, and OK. The lesson went from 24 to 30 pictures a second. `u-sSiY-T8Hg 0:44–1:06`, 2026
- **Here, 0 to 4 inputs** (read, not run): the fit guard is on from the start and draws fewer points below 20 pictures a second (`src/laser_show/animation/fit_guard.clj`). For 30: Projectors, the laser's card, Minimum fps (2). An imported SVG is held to 1,000 points anyway
- **Verdict:** easier here. You can't choose which points go
- **How often:** often
- **A walk could try it:** no, flicker needs a real laser. A walk could still look for the setting
- **Already tracked:** no

### E16. Words that fly in and stop
- **Job:** a name slides in from the corner and stays.
- **BEYOND, about 25 inputs** (counted from pictures): Frames (Advanced), the text tool, type, OK, place it, duplicate the frame, move the copy, then six settings in Playback Settings, OK twice. `zsaNsuNYJU0 7:53–8:26`, 2020
- **Here, 14 inputs** (read, not run): scroll, double-click, Text tab, Text, type the words (2), Translate, Enable, drag the start, click the last keyframe, drag the end, Loop to once (2), Close. Easing is 2 more
- **Verdict:** easier here. The words also stay editable; in the older lesson they are fixed once you press OK (`637lW5W3Q9k 6:46`)
- **How often:** often
- **A walk could try it:** yes
- **Already tracked:** no

### E17. A clock, or a countdown to midnight
- **Job:** New Year's Eve: the seconds to twelve, on the wall.
- **BEYOND, about 7 inputs** (counted from pictures): right-click, New Clock, Digital Count Down, the time or date (about 3), OK. Also a clock face, the time, the date, and a count from when the cue starts. `Hpm0hSIGJT4 0:26–2:02`, 2020
- **Here:** can't (read, not run). Text is fixed words. A last-ten-seconds count can be laid out as ten Text clips in a show, at about five inputs each, but it can't follow the time of day
- **Verdict:** can't here
- **How often:** seldom, but nothing else will do on the night
- **A walk could try it:** yes, as "count down the last ten seconds"
- **Already tracked:** `plans/2026-12-15-beyond-gaps/00-overview.md` §3, left out as niche

### E18. Keep what is playing now as one cue
- **Job:** three cues and an effect look good together. Save them as one button.
- **BEYOND, 3 inputs however many are playing** (counted from pictures): the QuickCapture tab, Capture, drag the result to a cell. It keeps timing, effects and where each part goes. `YIvID9vxM2M 0:14–0:42`, 2020
- **Here, about 23 inputs for three cues and one effect cell** (read, not run): open an empty cell; for each cue, right-click, Copy Cue, click the list, paste; then Copy Effects on the effect cell, group everything, and paste into Item Effects. That a copied cell pastes into the editor's list (`src/laser_show/state/clipboard.clj:192`) is said nowhere on screen. Each cue's own Target and Speed are lost, since only its items are pasted
- **Verdict:** much easier there. Here it grows with every cue, and a cue aimed at one group comes out aimed at everything until you set it again. Recording's **Capture** is something else: it keeps vibe presses, for a show
- **How often:** every show
- **A walk could try it:** yes
- **Already tracked:** no. The gaps plan calls it covered, "a cue chain with several items"

### E19. Step through three looks, one a beat
- **Job:** three finished looks that change on every beat, from one button.
- **BEYOND, 16 inputs** (counted from pictures): QuickCapture, its menu, new sequence, OK; play and capture each look (8); change by beat, every 1 (3); drag to a cell. `YIvID9vxM2M 0:45–1:12`, 2020
- **Here, about 16 inputs** (read, not run): Shows, New Show, open it, add the three grid cues from its browser, trim each to a beat, loop. The result is a show, not a cell on the grid; **Learn Control…** can put it on a key
- **Verdict:** about the same. But the grid cell's **Steps…** steps through places, not looks, and its name could send people the wrong way
- **How often:** often
- **A walk could try it:** yes
- **Already tracked:** no

## Worth walking

1. **E18, keep what is playing as one cue.** Three cues and an effect cell are on; make one empty cell play the same, each part still on its own lasers. Tests copy and paste between windows, and whether the lost targets are noticed.
2. **E1, a ring of eight separate beams.** Say "eight beams, dark between them", then ask for twelve. Tests whether anyone gets past Circle and Beam Fan.
3. **E2 with E9, a triangle that pulses once a beat, watched as it is built.** Tests finding ∿ behind Numeric, the wild starting range, and how the walker gets to see their work.
4. **E8, one line turned into an eight-pointed star,** then six points instead. Tests how tedious copies are, and changing your mind.
5. **E10, a PNG logo that must be a cue.** Tests what the app says to someone holding the wrong kind of file. A walker who gives up is a fair result here.

## Lessons with nothing to compare

- `dowSSdnRi4s`: an advert for the Media Tracer; the same job as E10 and E11.
- `MBZqeWP1x7U`: no captions, so I only looked at pictures, one every two minutes and closer from 33:20 to 43:20. E8 comes from it. From its description and pictures, the rest (sound-driven looks, channels, playlists, video on the timeline, custom panels, colour tables, mesh correction, zone chases) belongs to other areas. **What is said in it is unread.**
- Parts of others: publishing to the cloud and content locks (Pangolin owners only), 3D drawing (`zsaNsuNYJU0 3:44`; no lesson does a job with it), and turning a preview's height (`VN_2CDVSZjk 4:21`; BEYOND's 3D view, a non-goal here).
