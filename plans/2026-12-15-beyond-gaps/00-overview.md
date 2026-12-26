# BEYOND 5.8 feature gaps: what the app can't do, and the plan for each

**Status:** Review (2026-12-15): wave 1 landed (`7755af57`); BG-1 P2 needs ST-1's safety yes, BG-3 P5–P6 need Q6 and Q7, BG-4 S5 is unblocked, BG-7 is unblocked (grid-addressing landed, `6770f13d`)   **Last verified against:** 5ad5a88d
**Depends on:** none   **Supersedes:** none   **Related findings:** alpha-readiness 04 F1, F4, F9, F10, F11, F12; ux-review 04 (no exclusive cells, `plans/2026-12-03-ux-review/04-live-operation.md:187`); improvement-review 03 #17 (Corner Pin is bilinear)

**Deleted once finished (2026-12-24):** `brief-lanes.md`, `brief-plans.md`, `review-content.md`, `review-modulation.md`, `review-output-path.md`, `review-quality.md`. Read one with `git show 3feab830:plans/2026-12-15-beyond-gaps/<file>`.

## Start here

The owner asked (2026-12-15) what BEYOND can do that this app can't, leaving out anything the app's existing features can reproduce without much effort. This report has the answer and links one plan per gap. Each plan is Proposed and has its own owner questions, each with a ★. **Landed** (2026-12-15, `beyond-gaps/integration`, CI run 49704638772): BG-5 (done, plan deleted), BG-1 P0–P1, BG-3 P1–P4, BG-4 S1–S4 and BG-6 P0–P2. Target-steps P1 is on master (`3ef376a3`). **Next is:** BG-4 S5 (unblocked); BG-1 P2 once the owner says yes to ST-1; BG-3 P5–P6 once the owner says yes to Q6 and Q7; BG-7 after grid-addressing P1. The four reviews of the merged diff are in this folder (`review-*.md`). Gaps 8–10 already have plans, so this report only points at them. The planners' shared brief is `plans/2026-12-15-beyond-gaps/brief-plans.md@3feab830`.

**How the comparison was made:**
- **BEYOND:** the 630 menu captions of BEYOND 5.8's main window and its 632 form resources (proj-beyond-fb `_temp/calib/dfm58/`), the 18 cue kinds and 26 image classes (proj-beyond-fb `beyond58/docs/cue-types.md`), and Pangolin's tier table (https://pangolin.com/pages/compare).
- **This app:** the README and `src/` at `6f7df0f4`, re-checked at `113fbdec`.
- A BEYOND feature counts as a gap only when no combination of today's presets, effects, modulators, targets, shows and vibes gives the same look or control without a lot of hand work.

## 1. The gaps and their plans

| Id | Gap | Plan | Tier |
|---|---|---|---|
| BG-1 | **Scanner tuning**: colour shift (blanking delay), corner and end dwell, blank-jump interpolation scaled to the scan rate. Nothing on the output path changes point timing, so real galvos show tails and rounded corners. | [`2026-12-15-scanner-tuning`](../2026-12-15-scanner-tuning/00-plan.md) | 2 |
| BG-2 | **FlashBack output on real hardware** (BEYOND drives only Pangolin hardware). The private add-on `laser-show-pangolin-addon` has FB3/FB4 drivers, not yet run on a device. | none here: Hardware-only, tracked in that repo's `docs/hardware-test-checklist.md` and `docs/flashback-missing-features.md` | – |
| BG-3 | **Projection geometry**: no radial (barrel or pincushion) correction since Lens Distortion went (`6ef250a3`), no multi-point warp (BEYOND's free-form mesh and UGC terms), Corner Pin is bilinear, and there's no way to have several projection zones per projector (`:virtual-projectors` exists, `state/domains.clj:503`, but nothing makes one). | [`2026-12-15-projection-geometry`](../2026-12-15-projection-geometry/00-plan.md) | 2 |
| BG-4 | **Space-time modulation**: a parameter follows either time or a point's place on the shape, never both (`animation/effects.clj:412-433`), and a modulator's own settings are plain numbers. That rules out brightness, position and size waves that travel along a shape, write-on of any path but a straight line, an offset per laser (BEYOND's MultiEffect), and a knob that scales how far or how fast a modulated parameter moves. A hue chase along a path already works (Set Hue on Point Index, then Hue Shift on a Sawtooth), and so does a brightness comet (Trace Fade). | [`2026-12-15-space-time-modulation`](../2026-12-15-space-time-modulation/00-plan.md) | 2 |
| BG-5 | **Oscillator abstracts** (BEYOND's LD2000-style Abstract and Abstraction editors: Lissajous and harmonograph figures). | `2026-12-15-abstract-preset@bd98dd76` (done) | 1 |
| BG-6 | **Making your own content**: no frame editor, no SVG or logo import, and one Hershey font (accents stripped, no non-Latin scripts). | [`2026-12-15-own-content`](../2026-12-15-own-content/00-plan.md) | 2 |
| BG-7 | **Exclusive cue triggering**: every grid cue adds a layer. BEYOND's auto-stop modes (one cue per grid, per page or per projection zone; "N per grid") have no counterpart. | done in `cfce720e` ([`2026-12-15-one-at-a-time`](../2026-12-15-one-at-a-time/00-plan.md@61a2c229)) | 2 |
| BG-8 | **DMX, Art-Net and sACN input**: the codecs exist and nothing listens. | existing: `plans/2026-12-09-protocols/03-phase-p3-dmx-artnet-sacn.md` P3a-4, P3a-5, P3a-9 | 2 |
| BG-9 | **DMX output** (fixtures, hazers, a DMX laser head's blanking). | existing: `plans/2026-12-09-protocols/03-phase-p3-dmx-artnet-sacn.md` P3c | 2 |
| BG-10 | **MIDI and OSC feedback** (pad LEDs, labels, the app's state for outside scripts). | existing: `plans/2026-12-09-protocols/01-phase-p1-midi-osc-ilda.md` `p1-feedback` | 2 |

BG-8 to BG-10 wait on `2026-12-04-tech-debt/08-device-sessions` (Proposed), `2026-12-04-tech-debt/03-input-mapper` (Proposed) and `2026-12-03-controls-map` (Ready). `plans_check.clj` at `113fbdec` shows those three edges. Dark-means-dark, the fourth dependency, is Done.

### Where the new plans meet

Each plan has its own owner questions. These are the places where two of them, or one and an in-flight plan, touch the same code:

- **`compose/projector-frame`** (`routing/compose.clj:178-194`): BG-3 P5 (zones) and BG-4 S5 (Laser delay) both change it, and both wait for target-steps P1. Build them one after the other. Whichever lands second makes a zone's pictures read its parent laser's own frames (BG-4's NEW `frames-for`).
- **The point budget:** BG-1 has the fit guard reserve room for the points scanner tuning adds. BG-3's bending warps add points along lit lines inside the calibration chain, after the fit guard (BG-3 Q3). Whichever lands second makes the reserve count those points too, or says why not.
- **The calibration chain, then the safety zone:** BG-1's stage runs after the chain, so it tunes BG-3's warped frame. Neither plan moves `guard-safety`, and they share no function.
- **`animation/effects/shape.clj`:** BG-4 S1 adds Reveal and BG-3 P2 changes Corner Pin. They touch different functions.
- **`views/components/preset_bank.clj`:** BG-5 adds an Abstract tab and BG-6 P1 renames the ILDA import button. Trivial merge.
- **Modulator configs:** BG-4 S3 puts knobs in a modulator's Min and Max. param-automation P8's planned `modulated-config` skips a config whose `:min` and `:max` aren't both numbers, so whichever lands second fixes it.
- **Grid cues:** BG-7's prerequisites, grid-addressing P1 (cue ids, `6770f13d`) and estop-and-blackout S2 (`dce04a40`), are on master.
- **Text:** BG-6 P2 adds fonts. halve-review Q04-9, still open, would delete the Text preset, and taking its ★ removes BG-6 P2.

### A suggested order

1. **BG-7 One at a time,** once grid-addressing and estop land. It's small, and it changes busking the most.
2. **BG-1 Scanner tuning.** Every show on a real galvo looks better. Its P0 golden and P1 pure stage need no answers about hardware.
3. **BG-3 P1–P2** (Lens; Corner Pin as a perspective map). Each ships alone.
4. **BG-4 S1 Reveal** and **BG-5 Abstract preset.** Cheap, self-contained new looks.
5. **BG-6 P1 SVG import.** It reuses the ILDA store and leaves the saved show as it is.
6. Then the rest: BG-4 S2–S5, BG-3 P3–P6, BG-6 P2–P3.

## 2. Not gaps: what today's features already reproduce

| BEYOND | How to do it in this app |
|---|---|
| Chain, Bank, VARI, Snapshot and Capture cues | Timeline shows, vibe pools, a cue chain with several items |
| Destination cues, zone chases, Also-To, Groups Grid mode | Zone patterns (target steps once that plan lands), Reroute, Combine, column targets |
| Pages, secondary grid | The grid grows to 26 rows (208 cues), plus the cue browser |
| Live Control and Channels tabs, ProTracks, Object Animator, drop effects | MIDI CC, OSC and Fader modulators on any parameter, keyframes, parameter automation, tap reactions. TouchOSC gives on-screen sliders |
| Parametric, Synth and Node images, polar figures, palettes and gradients | Presets and chains with per-point modulators (Point Index, Angle, Position), Set Hue then Hue Shift on a Sawtooth, the Step modulator's palette |
| 3D spins and flips | Scale X or Y on a sine (no perspective); 3D content comes in through ILDA import |
| PangoScript, the HTTP server, Mobolaser, the Universe custom UI | OSC from TouchOSC, Companion or TouchDesigner. What's missing is state coming back out (BG-10) |
| Kinect, BlackTrax | An OSC bridge feeding OSC modulators on Translate |
| TC2000, Art-Net timecode in, REAPER and VirtualDJ sync, playlists, media tracks | LTC or MTC from a DAW, shows back to back on timecode (media playback is a README non-goal) |
| Soft or master pause, admin and user modes | The Master fader, BLACKOUT (E-STOP once that plan lands), Show Lock |

**Possible, but tedious:** a per-laser offset done by hand (one copy of the item per laser, each with its own phase), and an unattended random show (a looping timeline plays in a fixed order). BG-4's Laser delay replaces the first. A write-on of a one-colour shape made from an Intensity gradient and a swept Threshold doesn't count: it leaves the gradient on the shape (BG-4 §1). BG-4's Reveal is the real one.

## 3. Left out as niche

Particles, the clock image, NDI colour channels, CITP thumbnails (protocols P5c), sending timecode out (MTC or Art-Net), translations, standalone FB4 SD-card playback, distributed scanning, EmuLaser (a video projector as a laser), BeamBrush, content security, and the 3D preview and audio-reactive work (both README non-goals). BAM (BEYOND's per-area brightness map for audience scanning) matters only if the app ever takes on audience scanning. The README says it doesn't.
