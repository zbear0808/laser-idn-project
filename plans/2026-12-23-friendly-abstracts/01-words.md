# Words and looks

The wording for P1 and the starting looks for P2 of [00-plan.md](00-plan.md). Param keys don't change; only what the editor says does.

## How to describe each one

- **Loops** (was Abstract): *one pen drawing a closed loop. Choose how many times it swings across and up, then let it twist with the beat.*
- **Layered Waves** (was Abstraction): *one line, moved by up to three layers of waves. Each layer pushes it side to side, up and down, or pinches it. Then tilt it in 3D and add mirror copies.*

## Loops

| Now | New label | Hint |
|---|---|---|
| X Frequency | Swings across | How many times the pen goes side to side in one loop |
| Y Frequency | Swings up | How many times it goes up and down in one loop |
| Phase | Twist | Opens and flattens the shape |
| Phase Speed | Twist speed (per beat) | Turns it by itself; below zero goes backwards |
| Mix | Second loop | Blends in a second loop: petals, stars and curls. 0 is off |
| X2, Y2 Frequency | Second swings across, up | Below zero, it goes round the other way |
| Phase 2, Phase 2 Speed | Second twist, Second twist speed (per beat) | With petals or a star, this spins the figure |
| Decay | Spiral in | Shrinks the line towards the middle as it's drawn |
| Size | Size | |
| Point Count | Smoothness (points) | More is smoother, but slower for the laser to draw |

Sections: **Shape**, **Second loop**, **Finish**.

## Layered Waves

"Bank 1, 2, 3" become **Layer 1, 2, 3**. In a layer, X, Y, Z and M become the headings **Side to side**, **Up and down**, **Depth** and **Pinch**. Rows are in this order:

| Now | New label | Hint |
|---|---|---|
| Mode | How it joins | What this layer does to the layers before it |
| Amplitude | Width, Height, Depth or Pinch amount | How far it moves the line. 0 is off. Pinch: 0.5 squeezes it to nothing at the narrowest point |
| Wave | Wave | The shape of the movement |
| Periods | Waves | How many waves fit along the line |
| Phase | Start | Where in the wave the line begins |
| Speed/s | Drift (per second) | Makes the waves travel; below zero goes the other way |
| Offset | Position (for Pinch: Always pinch) | Moves this layer without waving it |
| Blank | Gaps | Leaves parts of the line dark |

| Choice | Now | New label |
|---|---|---|
| Wave | Sine · Single-phase sawtooth · Sawtooth · Triangle · Square · Step | Smooth · Straight sweep · Ramp · Zigzag · Soft square · Jump |
| How it joins | Off · Add · Fixed multiplier · Multiplier · Modulator | Off · Adds to it · Scales it all together · Shapes it along the line · Only pinches it |
| Gaps | None · Where MOD rises · Where MOD falls | None · Dark where it widens · Dark where it narrows |

| Section | Now | New label |
|---|---|---|
| 3D | Z oscillators | Use depth waves |
| 3D | Rotation X, Y, Z ° | Tip, Swing, Spin (°) |
| 3D | Rotation X, Y, Z °/s | Tip speed, Swing speed, Spin speed (° per second) |
| Copies | Mirror −X · −Y · −X −Y | Mirror left and right · Mirror top and bottom · Upside-down copy |
| Copies | Copy X↔Z · Y↔Z · X↔Y | Side view · Top view · Diagonal mirror |
| Finish | Point Count | Smoothness (points) |

### What is hidden, and when

| Condition | Hidden |
|---|---|
| How it joins is Off or Only pinches it | the direction's other rows |
| Adds to it, with amount 0 | Wave, Waves, Start, Drift |
| Scales it all together, Shapes it along the line | the amount, which those modes ignore; Position while it is 0 |
| Wave is Straight sweep | Waves, Start, Drift |
| Pinch amount 0 | Pinch's Wave, Waves, Start, Drift |
| Use depth waves is off | every Depth row |

## Looks

Drawn by the current generators at 120 BPM, columns in beats, by a one-off probe at the plan's commit. Params not listed are the preset's defaults.

![Loops](looks-loops.png)

| Loops look | Params |
|---|---|
| Circle | `{:x-freq 1 :y-freq 1 :phase-speed 0.0}` |
| Figure eight | `{:x-freq 1 :y-freq 2 :phase 0.0}` |
| Pretzel | `{}` |
| Basket | `{:x-freq 5 :y-freq 4}` |
| Clover | `{:x-freq 4 :y-freq 4 :x2-freq -2 :y2-freq -2 :mix 0.5 :phase-speed 0.0 :phase-2-speed 0.125}` |
| Flower | `{:x-freq 4 :y-freq 4 :x2-freq -1 :y2-freq -1 :mix 0.5 :phase-speed 0.0 :phase-2-speed 0.125}` |
| Star | `{:x-freq 2 :y-freq 2 :x2-freq -3 :y2-freq -3 :mix 0.4 :phase-speed 0.0 :phase-2-speed 0.125}` |
| Spiral | `{:x-freq 8 :y-freq 8 :decay 2.5 :phase-speed 0.0 :size 0.8}` |

![Layered Waves](looks-layered-waves.png)

`ring` is `{:b1-x-per 1.01 :b1-y-per 1.01 :b1-x-amp 0.6 :b1-y-amp 0.6 :b1-x-speed 0.0 :b1-y-speed 0.0}` and `line` is `{:b1-x-wave :single-saw :b1-x-amp 0.9 :b1-y-phase 0.0}`.

| Layered Waves look | Params |
|---|---|
| Loop | `{}` |
| Ribbon | `line` + `{:b1-y-per 2.0 :b1-y-amp 0.4 :b1-y-speed 0.3}` |
| Zigzag | `line` + `{:b1-y-wave :triangle :b1-y-per 6.0 :b1-y-amp 0.4 :b1-y-speed 0.3 :num-points 200}` |
| Pulse | `line` + `{:b1-y-amp 0.0 :b2-y-amp 0.6 :b2-y-per 12.0 :b2-y-speed 0.5 :b2-m-amp 0.5 :b2-m-per 1.0 :b2-m-phase 0.25 :num-points 250}` |
| Spring | `{:b1-x-per 8.0 :b1-y-per 8.0 :b1-x-amp 0.25 :b1-y-amp 0.4 :b1-x-speed 0.3 :b1-y-speed 0.3 :b2-x-wave :single-saw :b2-x-amp 0.7 :num-points 250}` |
| Ringlets | `ring` + `{:b2-x-per 8.0 :b2-y-per 8.0 :b2-x-amp 0.2 :b2-y-amp 0.2 :b2-x-speed 0.2 :b2-y-speed 0.2 :num-points 300}` |
| Tumbling ring | `ring` + `{:rot-x-speed 60.0 :rot-y-speed 40.0}` |
| Broken ring | `ring` + `{:b1-m-amp 0.05 :b1-m-per 8.0 :b1-m-speed 0.2 :b1-blank :falling :num-points 200}` |
| Braid (the sheet says Butterfly) | `line` + `{:b1-x-amp 0.8 :b1-y-per 1.5 :b1-y-amp 0.6 :b1-y-speed 0.2 :mirror-x? true :mirror-y? true :mirror-xy? true}` |
