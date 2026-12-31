# Effects and colour: jobs in BEYOND's tutorials, and here

**Status:** Review (2026-12-30)   **Last verified against:** 3a7208f7a

## The short version

Five jobs are much easier there: making one cue pulse or sway, sending a wave through a shape you already have, repeating a shape around a circle, drawing a shape with any number of sides, and changing a colour that several cues share. In the first two the engine here is as capable, but the screen hides it. Translate and Scale open on a picture with no ∿ on it (it is behind **Numeric**), and ∿ starts at the parameter's whole range, so a size runs from −5 to 5. BEYOND's effects start moving, at a sensible size, on the click that adds them.

Seven jobs can't be done here: swapping one colour in a picture for another, random sparkle, a shape following a path drawn by hand, particles, live drawing, colour from a video, and animating DMX lights.

This app is easier for mirrored abstracts (a strip of looks against a dozen sliders). It is level for gradients, drawing a shape on, cropping and bending. What surprised me most is that it has 99 of BEYOND's stock effects ready in the Browser, but they act on every playing cue, not on one.

**How I counted.** A field is two inputs (click, type); a menu or dropdown is two (open, pick). "Add an effect to a cue" is 4 in BEYOND: click the cue, the Effect tab, Add, pick. Here it is 2: Alt-click the cell, pick from the bank (the Shape tab is open; Color costs one more). The bare Alt-click selects the item only when the cue has one. Closing the editor is counted here. Nothing here was run.

## Jobs

### C1. One cue pulses, or sways, on the beat
- **Job:** this one ring should breathe between half and full size every beat, while the other cues stay as they are
- **BEYOND, 4 inputs; 6 for exactly half to full** (counted from pictures): click the cue, Effect tab, Add, Oscillating effect > Zoom. It moves at once, 10 to 100 % in one beat. Then type Start. `zu0kUnsX3Mk 0:14`, 2015; the Effect tab beside the grid: `4V4qRK6aso4 4:24`, 2015
- **Here, 10 inputs** (read, not run): Alt-click, Scale, **Numeric**, Uniform Scale, ∿ on X Scale, Min (2), Max (2), close. `views/components/effect_param_ui.clj:46` and `:89` (the visual editor has no ∿), `animation/modulator_defs.clj:9` (the range), `animation/effects/shape.clj:73` (−5 to 5)
- **Verdict:** much easier there. At BEYOND's own default it is 4 against 10, and nothing in the visual editor says a size can move. For *every* playing cue it is 2 here (Effects tab, **Throb** or **Zoom**)
- **How often:** every show
- **A walk could try it:** yes
- **Already tracked:** the whole-range default is BL-12 in `plans/2026-12-03-ux-review/02-building-looks.md`, open. The ∿ hidden behind Numeric: no

### C2. A wave runs through a shape I already have
- **Job:** the flat line in this cue should ripple like water, or the ring should turn into a moving flower
- **BEYOND, 4 inputs, 6 with height and number of waves set** (counted from pictures): Add > Oscillating effect > Wave X to Y. It ripples at once; drag Amplitude and Waves. `zu0kUnsX3Mk 8:36`, 2015. For the ring, the inward-wave modulator: `24-syu1yoaw 5:43`, 2015
- **Here, 11 inputs** (read, not run): Alt-click, Translate, Numeric, ∿ on Y, Min (2), Max (2), **Spread** (2), close. The ring: Scale, Uniform, ∿, Spread 5, **Across: Angle**. README § What You Can Build a Cue From; `animation/modulators.clj:53`
- **Verdict:** much easier there. Without Spread the whole line bobs, and the control has a bare name with no tooltip; Across doesn't show until Spread isn't 0. From an empty cell it is level: Abstract tab, Layered Waves, the **Ribbon** look (about 5)
- **How often:** often
- **A walk could try it:** yes
- **Already tracked:** no (S2 of `plans/2026-12-15-space-time-modulation` built the function; nothing tracks finding it)

### C3. Repeat a shape around a circle
- **Job:** six small triangles in a ring, made from one; then try eight
- **BEYOND, 7 inputs; one more drag for another number** (counted from pictures): Add > Key effect > Roto Clone, drag Copies, type the angle step (2). The clones start off-centre by themselves. `MjacYPdWZmc 2:50`, 2015. Kaleidoscope mirrors the same way: `MjacYPdWZmc 4:44`
- **Here, about 27 inputs** (read, not run): Alt-click, Translate, drag it off-centre, Rotation, click the item, copy, paste 5 times, then for each copy click the item, click Rotation, drag its dial (15), close. Another number means redoing every angle. `events/handlers/list.clj:154` and `:191`
- **Verdict:** much easier there. No effect here makes copies; only the Layered Waves preset has mirrors (`animation/abstraction.clj:103`)
- **How often:** often
- **A walk could try it:** yes
- **Already tracked:** no

### C4. A shape with eight sides
- **Job:** an octagon for a stop sign, or a pentagon
- **BEYOND, 7 inputs** (counted from pictures): right-click a cell, New Parametric Image, scroll the shapes, Polygon, Corners (2), OK. `qi7JjP7F77M 2:44`, 2020
- **Here, 5 inputs** (read, not run): double-click an empty cell, **Circle**, Point Count **9** (2), close. `animation/generators.clj:48` draws one side fewer than it has points
- **Verdict:** much easier there, on knowledge and not on count: nothing says a Circle with 9 points is an octagon, and 8 gives seven sides. The default grid's own Hexagon is a six-spike Star with its inner radius tuned to straighten the sides
- **How often:** seldom
- **A walk could try it:** yes
- **Already tracked:** no

### C5. Change the show's colours in one place
- **Job:** five cues each use white and an accent red. The client wants orange, then teal
- **BEYOND, 1 drag a change** once the colour panel is open (counted from pictures): drag on the wheel and every bound cue and effect follows. Before that, each colour key is bound once: right-click it, choose the colour channel, pick, OK (about 5 each, so 25 for five cues). `U8nAHCE0Jdo 3:38`, 2023; `0Vx-Hj5lAMI 0:32`, 2026
- **Here, about 25 inputs a change** (read, not run): for each cue Alt-click, click its colour effect, open the picker, pick, close. One **Set Color** effect cell recolours everything, but flattens white and accent into one colour
- **Verdict:** much easier there from the second change on; the first costs the same. With a MIDI or OSC controller, a Set Hue in each cue can follow one knob, which gives a shared hue here too. With only a mouse there is no shared colour
- **How often:** often
- **A walk could try it:** yes, with five prepared cues
- **Already tracked:** no

### C6. Swap one colour in a picture for another
- **Job:** the imported logo's red should be pink; its other colours stay
- **BEYOND, 8 inputs** (counted from pictures): Add > Key effect > Replace Color, pick the original (2), pick the new one (2). `24-syu1yoaw 3:17`, 2015
- **Here:** can't. The colour effects set, turn or scale every point alike (`animation/effects/color.clj`). Searched for replace, recolour and swap, read every registered colour effect, and looked for a condition on a point's colour: only Threshold has one, on brightness. In a cue built from separate items, change that item's colour (Alt-click, item, picker 2, close: 5)
- **Verdict:** can't here for imported or many-coloured pictures
- **How often:** often for logos
- **A walk could try it:** yes, with a two-colour `.svg` ready
- **Already tracked:** no

### C7. Random sparkle along a line
- **Job:** the line should crackle like static for a noise hit
- **BEYOND, 6 inputs** (counted from pictures): Add > Key effect > Color Noise, drag the number of points, drag the colour. `24-syu1yoaw 3:43`, 2015
- **Here:** can't. Random gives the whole shape one value at a time, and has no Spread (`animation/modulators.clj`, `animation/modulator_evaluators.clj:171`). Nearest: **Block Heavy** from the Browser's Intensity bank, regular dashes that run along the shape
- **Verdict:** can't here. `resources/examples/effects/SOURCES.md` lists BEYOND's Noise 1 to 5 as not converted for this reason
- **How often:** often
- **A walk could try it:** yes, though it would show only what people settle for
- **Already tracked:** no

### C8. A shape follows a path I draw
- **Job:** a star flies along a curve drawn by hand and leaves a fading trail
- **BEYOND, 2 inputs for the built-in curve, about 7 for your own** (counted from pictures): right-click a cell, New WriteOut / Path Following: a star already follows a curve with a trail. Then Edit, clear, draw, OK, OK. `4XnevVx5y2M 0:27` and `1:00`, 2020
- **Here:** can't draw the path or the trail. Nearest, about 17 inputs: Star, Translate, keyframes on, then a double-click and a drag for each of seven poses, joined by straight lines
- **Verdict:** can't here as asked. A dash running round a shape's own outline does work (Reveal, with Offset on a wave)
- **How often:** seldom in beam shows, often in graphics
- **A walk could try it:** yes
- **Already tracked:** no (the frame editor in `plans/2026-12-15-own-content` P3 is Future, and has no path following)

### C9. My own colours along a shape, repeating and moving
- **Job:** red, white and blue along the ring, four times round, turning
- **BEYOND, about 15 inputs** (counted from pictures): Add > Color effect (4; it starts red, green, blue), change three keys (about 3 each), Repeats, Speed. Right-click spaces the colours evenly. `c2qEs1AZ6mE 1:06`, 2015
- **Here, about 19 inputs** (read, not run): Alt-click, Color tab, Set Color, Enable, Driver: Point Index (2), first colour (2), double-click for the middle one and its colour (3), select the last and its colour (3), Repeats (2), Scroll (2), close. `keyframe_modulator_panel.clj:209`. By position in the room: Driver: Position X
- **Verdict:** about the same. The way in is harder to guess: a gradient is found under KEYFRAME ANIMATION and "Point Index". Ready-made ones are 2 inputs (Effects tab, **RGB**)
- **How often:** every show
- **A walk could try it:** yes
- **Already tracked:** no

### C10. Several moves stacked on one cue
- **Job:** hop to four places on the beat, rock slowly, sway a little and change colour
- **BEYOND, about 33 inputs** (counted from narration): four oscillating effects, each with start, finish, time and a curve; "four discrete steps" is one of the curves. `4V4qRK6aso4 0:41`, 2015
- **Here, about 35 inputs** (read, not run): Translate with four keyframes set to Step, Rotation on a sine, a second Translate on a sine, Hue Shift on a sawtooth
- **Verdict:** about the same; each step hides behind C1's two traps. The Step modulator looks right for the hop, but moves on a press, not on the beat
- **How often:** often
- **A walk could try it:** yes, but long
- **Already tracked:** BL-12, as C1

### C11. A shape draws itself in and out
- **Job:** the logo writes itself on, then off
- **BEYOND, 4 inputs** (counted from narration): Add > Oscillating effect > Ease In. `zu0kUnsX3Mk 7:33`, 2015
- **Here, 4 inputs** (read, not run): Alt-click, Reveal, ∿ on End, close. The default sine draws it in and out
- **Verdict:** about the same. For drawing on only, the README says Sawtooth, but that runs downwards and rubs the shape out (`animation/time.clj:16`); **Ease In-Out** is the one that draws
- **How often:** often
- **A walk could try it:** yes
- **Already tracked:** the direction is noted in `plans/2026-12-15-space-time-modulation/as-built-s1-s4.md`; the README still says Sawtooth

### C12. Crop a picture, or wipe it away from one side
- **Job:** keep the picture off a doorway, or wipe it in from the left
- **BEYOND, about 6 inputs** (counted from narration): Add > Key effect > Window Clip, drag the limits. `4GOw0HBw9pE 0:33`, 2015
- **Here, 4 or 5 inputs** (read, not run): Alt-click, Clip, drag one or two corners, close. Keep outside is a choice too. `animation/effects/shape.clj:565`
- **Verdict:** about the same. BEYOND can also squash the picture against the limit or fold it back; nothing here does
- **How often:** often
- **A walk could try it:** yes
- **Already tracked:** no

### C13. Bend a picture to fit an odd surface
- **Job:** pull the corners and middle of a graphic until it sits on the set piece
- **BEYOND, 4 inputs and a drag per handle** (counted from narration). `4GOw0HBw9pE 3:22`, 2015
- **Here, 3 inputs and a drag per handle** (read, not run): Alt-click, Warp or Corner Pin, drag, close
- **Verdict:** about the same
- **How often:** seldom
- **A walk could try it:** yes
- **Already tracked:** no

### C14. Correct a picture's colour
- **Job:** the frame is too pale, or has too much red
- **BEYOND, about 5 inputs** (counted from narration): a saturation, contrast or colour-level key effect. `24-syu1yoaw 1:13`, 2015
- **Here, 5 inputs** (read, not run): Alt-click, Color tab, Saturation or Color Filter, drag, close
- **Verdict:** about the same. Contrast and lightness have no match here
- **How often:** seldom
- **A walk could try it:** yes
- **Already tracked:** no

### C15. Build an effect to throw over whatever plays
- **Job:** a button that makes everything pulse
- **BEYOND, 4 inputs** (counted from pictures): click an empty QuickFX cell, Effect tab, Add, pick. The cues stay on screen above it. `4V4qRK6aso4 4:22`, 2015
- **Here, 2 inputs for one that ships; about 12 to build** (read, not run): Effects tab, click **Throb**; or double-click an empty cell and do as in C1
- **Verdict:** about the same when a stock effect will do; building one is C1 again. Cues and effects are on separate tabs here, so mixing both with a mouse costs a click each way
- **How often:** every show
- **A walk could try it:** yes
- **Already tracked:** no

### C16. A slider on screen for size, or anything else
- **Job:** ease everything smaller by hand as the music drops
- **BEYOND, about 12 inputs once, then 1 drag** (counted from pictures): on a size effect, open the input of X and of Y and choose a channel, then drag the channels. `U8nAHCE0Jdo 2:50`, 2023
- **Here, 5 inputs, then 1 drag** (read, not run): Effects tab, double-click an empty cell, Scale, Uniform Scale, Active; leave the window open and drag its handle. A MIDI or OSC fader takes over with ∿. Perform's Intensity and Morph meters only show a value (`views/components/slider_meters.clj:54`)
- **Verdict:** about the same, though an editor window is an odd place to perform from
- **How often:** every show
- **A walk could try it:** yes
- **Already tracked:** `plans/2026-12-03-ux-review/09-task-analysis-ia.md` sketches dragging the Intensity meter

### C17. A mirrored, two-colour abstract that turns
- **Job:** something hypnotic for a slow song
- **BEYOND, 20 or more inputs** (counted from pictures): set periods, speeds and amplitudes for each axis, remove and pick colours, add a mirror. `L_tJMJUtGEM 1:00` to `2:28`, 2015; `yy-GYLp4roE 1:12`, 2020
- **Here, about 14 inputs** (read, not run): double-click an empty cell, Abstract tab, Layered Waves, the **Braid** look (4; it moves and is mirrored), then a second colour as in C9 (about 10)
- **Verdict:** easier here. The looks strip gives a finished figure in 4 inputs. BEYOND goes further once you know it: three axes of oscillators, colour brushes, any effect before or after
- **How often:** often
- **A walk could try it:** yes
- **Already tracked:** `plans/2026-12-23-friendly-abstracts`

### C18. Fountain, sparks or a drifting starfield
- **Job:** particles that spray, fall and bounce
- **BEYOND, about 8 inputs** (counted from narration; the pictures are too dark to count): right-click, New Particle Image, then count, direction, speed, gravity, colour. `7bRyuRnXodE 0:34`, 2024
- **Here:** can't. No generator has particles; an `.ild` made elsewhere can be imported
- **Verdict:** can't here
- **How often:** seldom
- **A walk could try it:** no, there is nothing to find
- **Already tracked:** left out as niche in `plans/2026-12-15-beyond-gaps/00-overview.md` §3

### C19. Draw live with the mouse or a pad
- **Job:** a visitor's finger leaves a glowing, fading, mirrored trail
- **BEYOND, 2 inputs, then draw** (counted from narration): right-click, New FIFO Image. `se38Z_suxkc 0:19`, 2024; `HnOFBc9cJiA 0:18`, 2024
- **Here:** can't. OSC or MIDI can move a dot (Translate), with no trail: nothing keeps a point's past places
- **Verdict:** can't here
- **How often:** seldom
- **A walk could try it:** no, there is nothing to find
- **Already tracked:** no

### C20. Colour the lines from a video
- **Job:** the traced building takes its colours from the video behind it
- **BEYOND** (from narration; the lesson shows the result and not the steps): a recolour effect on timeline events, each scaled to its part of the picture. `LZSiVvUJsrg 0:15`, 2022
- **Here:** can't. There is no video input. A gradient across the room is C9 with Position X
- **Verdict:** can't here
- **How often:** seldom
- **A walk could try it:** no, it needs a video
- **Already tracked:** raster input is in `plans/2026-12-09-protocols/05-phase-p5-raster-ndi-citp.md`

### C21. A chase across a row of DMX lights
- **Job:** a hundred lamps rise and fall, each a little after the last
- **BEYOND, about 9 inputs** (counted from pictures): right-click, New Object Animator, DMX, select the channels, move them over, OK, pick a waveform, type the shift between items. `hUzmT1gAKho 0:18`, 2020; `du-PslfYOnA 0:25`, 2016
- **Here:** can't. The app sends no DMX. For lasers, a cue's **Steps…** makes a chase
- **Verdict:** can't here
- **How often:** often, in rooms with lights on DMX
- **A walk could try it:** no, it needs DMX
- **Already tracked:** `plans/2026-12-09-protocols/03-phase-p3-dmx-artnet-sacn.md` P3c, waiting on the owner; a delay per laser is S5 of `plans/2026-12-15-space-time-modulation`

### C22. Make a laser's white look white
- **Job:** white comes out blue; balance the three diodes
- **BEYOND, 30 or more inputs** (counted from narration): projector settings, colour settings, Advanced, a test pattern, then five points for each colour. A cue can then choose between five saved balances. `EEmBM25YovM 0:35` to `6:06`, 2017
- **Here, about 10 inputs** (read, not run): Projectors tab, select the card, add RGB Curves to its calibration, drag the curves. README § Projectors
- **Verdict:** easier here for one balance. Several balances chosen per cue can't be done
- **How often:** seldom
- **A walk could try it:** no, judging it needs a laser
- **Already tracked:** no

### C23. One control drives several things at once
- **Job:** one knob makes the picture bigger, faster and redder, each over its own range
- **BEYOND, about 12 inputs** (counted from narration): chips on a board, joined by drags. `wr4Y0UkzQD4 3:44`, 2024
- **Here, about 4 inputs for each parameter** (read, not run): ∿, the type MIDI CC or OSC (2), its number; each has its own Min and Max
- **Verdict:** about the same
- **How often:** seldom
- **A walk could try it:** no, it needs MIDI or OSC
- **Already tracked:** no

## Worth walking

1. **C1, one cue breathes on the beat.** Find that size can move at all (Numeric, then ∿), then tame a swing of −5 to 5. The commonest job of these, and its cause is behind C2, C10 and C15 too.
2. **C3, six triangles in a ring, then eight.** Copy, paste and turn each by hand, then face doing it again. The largest gap in inputs, about 27 to 7.
3. **C2, make this line ripple.** Work out that **Spread** is what turns a bobbing line into a wave.
4. **C5, five cues go from red to orange, then teal, and white stays white.** Edit each cue twice, or find a way round it.
5. **C4, an octagon.** Think of giving a Circle nine points. Short, so it could share a walk with C3.

C6 (red to pink in a logo) is next: it shows what someone tries, and how long they look, when the answer is that it can't be done.

## Lessons with nothing to compare

- `UfbV2HOOcBY`: an introduction to where effects can go; putting one on a single zone belongs to the zones area.
- `3ZKxb-r818g`: how keyframes work; its moves are in C1, C10 and C11.
- `Sduyes9_K6w`: looking up a parameter's name for scripts.
- `oJlxkw3S7kI`: C5's colour channels run from a lighting console; needs DMX in, which nothing here listens for yet.
- `6NT8JJ6gs7g`: C18 again.
- In `MjacYPdWZmc`: skipping dark stretches to save scan time is scanner tuning (`plans/2026-12-15-scanner-tuning`), and low resolution is this app's Decimate.
