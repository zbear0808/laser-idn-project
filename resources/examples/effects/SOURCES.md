# Example effects

The file browser's EXAMPLE EFFECTS list these (`laser-show.state.examples/effect-banks`): a folder per bank, an effect file per effect (`laser-show.state.cell-file`), in the bank's grid order (`index.edn`). Dragged onto an effects cell, one loads off. The default show's effects grid is a subset (`laser-show.quickfx-import/default-effects`).

## Source

Each folder is one layer of the QuickFX effects bank of the stock **BEYOND Workspace Version 5.8** that Pangolin BEYOND 5.8.0.2193 ships (the same workspace as the example shows, `resources/examples/SOURCES.md`). They were converted by `proj-beyond-fb`'s `convert-quickfx-idn`, a project per layer with an `.import-report.json` giving each cell's fidelity, and written here by `(laser-show.quickfx-import/import! dir)`, which reads those projects with this app's project reader and skips every cell the report calls blocked (the converter writes nothing for one).

Fidelity, from the reports: **editable**, the effect as BEYOND plays it, in this app's own effects and settings; **sampled**, a BEYOND wave this app has no shape for, sampled into keyframes; **approximate**, close, with the difference the report gives; **blocked**, not converted.

### Color 1

Layer 0 of `BEYOND Workspace Version 5.8.BeyondWorkspace` (sha256 `2dd854928b7e58475b4f55987357d421bf27be855df8d835a6fa980b38855196`); the converted project's sha256 `a40493f1ba0c9875300c27a0b002ea5d2d9765d060a1d2b20dcf19c9bd679d38`.

| Cell | Name | Fidelity | File | Why |
|---|---|---|---|---|
| `[0 0]` | Red | editable | `Red.edn` |  |
| `[1 0]` | Orange | editable | `Orange.edn` |  |
| `[2 0]` | Yellow | editable | `Yellow.edn` |  |
| `[3 0]` | Lime | editable | `Lime.edn` |  |
| `[4 0]` | Green | editable | `Green.edn` |  |
| `[5 0]` | Teal | editable | `Teal.edn` |  |
| `[6 0]` | Cyan | editable | `Cyan.edn` |  |
| `[7 0]` | Aqua | editable | `Aqua.edn` |  |
| `[0 1]` | Blue | editable | `Blue.edn` |  |
| `[1 1]` | Purple | editable | `Purple.edn` |  |
| `[2 1]` | Magenta | editable | `Magenta.edn` |  |
| `[3 1]` | Pink | editable | `Pink.edn` |  |
| `[4 1]` | White | editable | `White.edn` |  |
| `[5 1]` | R Y | approximate | `R Y.edn` | BEYOND indexes point i of N at (i + 1) / N; the target at i / (N - 1) |
| `[6 1]` | Y G | approximate | `Y G.edn` | BEYOND indexes point i of N at (i + 1) / N; the target at i / (N - 1) |
| `[7 1]` | G B | approximate | `G B.edn` | BEYOND indexes point i of N at (i + 1) / N; the target at i / (N - 1) |
| `[0 2]` | B V | approximate | `B V.edn` | BEYOND indexes point i of N at (i + 1) / N; the target at i / (N - 1) |
| `[1 2]` | V M | approximate | `V M.edn` | BEYOND indexes point i of N at (i + 1) / N; the target at i / (N - 1) |
| `[2 2]` | RC | approximate | `RC.edn` | BEYOND indexes point i of N at (i + 1) / N; the target at i / (N - 1) |
| `[3 2]` | GM | approximate | `GM.edn` | BEYOND indexes point i of N at (i + 1) / N; the target at i / (N - 1) |
| `[4 2]` | BY | approximate | `BY.edn` | BEYOND indexes point i of N at (i + 1) / N; the target at i / (N - 1) |
| `[5 2]` | Red Green | approximate | `Red Green.edn` | The palette scrolls 0.5 cycles per beat. A Laser IDN without spatial keyframe scroll holds it still; BEYOND indexes point i of N at (i + 1) / N; the target at i / (N - 1) |
| `[6 2]` | Green Blue | approximate | `Green Blue.edn` | The palette scrolls 0.5 cycles per beat. A Laser IDN without spatial keyframe scroll holds it still; BEYOND indexes point i of N at (i + 1) / N; the target at i / (N - 1) |
| `[7 2]` | Blue Red | approximate | `Blue Red.edn` | The palette scrolls 0.5 cycles per beat. A Laser IDN without spatial keyframe scroll holds it still; BEYOND indexes point i of N at (i + 1) / N; the target at i / (N - 1) |

### Color 2

Layer 1 of `BEYOND Workspace Version 5.8.BeyondWorkspace` (sha256 `2dd854928b7e58475b4f55987357d421bf27be855df8d835a6fa980b38855196`); the converted project's sha256 `40db5b31264e7b450066902cf21b028edd6af01c48e0d2c2882b01e08ff8b21e`.

| Cell | Name | Fidelity | File | Why |
|---|---|---|---|---|
| `[0 0]` | Red White | approximate | `Red White.edn` | The palette scrolls 0.5 cycles per beat. A Laser IDN without spatial keyframe scroll holds it still; BEYOND indexes point i of N at (i + 1) / N; the target at i / (N - 1) |
| `[1 0]` | Orange White | approximate | `Orange White.edn` | The palette scrolls 0.5 cycles per beat. A Laser IDN without spatial keyframe scroll holds it still; BEYOND indexes point i of N at (i + 1) / N; the target at i / (N - 1) |
| `[2 0]` | Yellow White | approximate | `Yellow White.edn` | The palette scrolls 0.5 cycles per beat. A Laser IDN without spatial keyframe scroll holds it still; BEYOND indexes point i of N at (i + 1) / N; the target at i / (N - 1) |
| `[3 0]` | Lime White | approximate | `Lime White.edn` | The palette scrolls 0.5 cycles per beat. A Laser IDN without spatial keyframe scroll holds it still; BEYOND indexes point i of N at (i + 1) / N; the target at i / (N - 1) |
| `[4 0]` | Green White | approximate | `Green White.edn` | The palette scrolls 0.5 cycles per beat. A Laser IDN without spatial keyframe scroll holds it still; BEYOND indexes point i of N at (i + 1) / N; the target at i / (N - 1) |
| `[5 0]` | Teal White | approximate | `Teal White.edn` | The palette scrolls 0.5 cycles per beat. A Laser IDN without spatial keyframe scroll holds it still; BEYOND indexes point i of N at (i + 1) / N; the target at i / (N - 1) |
| `[6 0]` | Cyan White | approximate | `Cyan White.edn` | The palette scrolls 0.5 cycles per beat. A Laser IDN without spatial keyframe scroll holds it still; BEYOND indexes point i of N at (i + 1) / N; the target at i / (N - 1) |
| `[7 0]` | Azure White | approximate | `Azure White.edn` | The palette scrolls 0.5 cycles per beat. A Laser IDN without spatial keyframe scroll holds it still; BEYOND indexes point i of N at (i + 1) / N; the target at i / (N - 1) |
| `[0 1]` | Blue White | approximate | `Blue White.edn` | The palette scrolls 0.5 cycles per beat. A Laser IDN without spatial keyframe scroll holds it still; BEYOND indexes point i of N at (i + 1) / N; the target at i / (N - 1) |
| `[1 1]` | Violet White | approximate | `Violet White.edn` | The palette scrolls 0.5 cycles per beat. A Laser IDN without spatial keyframe scroll holds it still; BEYOND indexes point i of N at (i + 1) / N; the target at i / (N - 1) |
| `[2 1]` | Magenta White | approximate | `Magenta White.edn` | The palette scrolls 0.5 cycles per beat. A Laser IDN without spatial keyframe scroll holds it still; BEYOND indexes point i of N at (i + 1) / N; the target at i / (N - 1) |
| `[3 1]` | Pink White | approximate | `Pink White.edn` | The palette scrolls 0.5 cycles per beat. A Laser IDN without spatial keyframe scroll holds it still; BEYOND indexes point i of N at (i + 1) / N; the target at i / (N - 1) |
| `[4 1]` | Black White | approximate | `Black White.edn` | The palette scrolls 0.5 cycles per beat. A Laser IDN without spatial keyframe scroll holds it still; BEYOND indexes point i of N at (i + 1) / N; the target at i / (N - 1) |
| `[5 1]` | RGB | approximate | `RGB.edn` | The palette scrolls 0.1 cycles per beat. A Laser IDN without spatial keyframe scroll holds it still; BEYOND indexes point i of N at (i + 1) / N; the target at i / (N - 1) |
| `[6 1]` | RGB FAST | approximate | `RGB FAST.edn` | The palette scrolls 0.75 cycles per beat. A Laser IDN without spatial keyframe scroll holds it still; BEYOND indexes point i of N at (i + 1) / N; the target at i / (N - 1) |
| `[7 1]` | Pastel | approximate | `Pastel.edn` | The palette scrolls 0.1 cycles per beat. A Laser IDN without spatial keyframe scroll holds it still; BEYOND indexes point i of N at (i + 1) / N; the target at i / (N - 1) |
| `[0 2]` | Pastel FAST | approximate | `Pastel FAST.edn` | The palette scrolls 0.75 cycles per beat. A Laser IDN without spatial keyframe scroll holds it still; BEYOND indexes point i of N at (i + 1) / N; the target at i / (N - 1) |
| `[1 2]` | RGB Cycle | editable | `RGB Cycle.edn` |  |
| `[2 2]` | RC | approximate | `RC.edn` | The palette scrolls 0.5 cycles per beat. A Laser IDN without spatial keyframe scroll holds it still; BEYOND indexes point i of N at (i + 1) / N; the target at i / (N - 1) |
| `[3 2]` | GM | approximate | `GM.edn` | The palette scrolls 0.5 cycles per beat. A Laser IDN without spatial keyframe scroll holds it still; BEYOND indexes point i of N at (i + 1) / N; the target at i / (N - 1) |
| `[4 2]` | BY | approximate | `BY.edn` | The palette scrolls 0.5 cycles per beat. A Laser IDN without spatial keyframe scroll holds it still; BEYOND indexes point i of N at (i + 1) / N; the target at i / (N - 1) |
| `[5 2]` | Teal Violet | approximate | `Teal Violet.edn` | The palette scrolls 0.5 cycles per beat. A Laser IDN without spatial keyframe scroll holds it still; BEYOND indexes point i of N at (i + 1) / N; the target at i / (N - 1) |
| `[6 2]` | Orange Violet | approximate | `Orange Violet.edn` | The palette scrolls 0.5 cycles per beat. A Laser IDN without spatial keyframe scroll holds it still; BEYOND indexes point i of N at (i + 1) / N; the target at i / (N - 1) |
| `[7 2]` | Azure Violet | approximate | `Azure Violet.edn` | The palette scrolls 0.5 cycles per beat. A Laser IDN without spatial keyframe scroll holds it still; BEYOND indexes point i of N at (i + 1) / N; the target at i / (N - 1) |

### Recolor

Layer 2 of `BEYOND Workspace Version 5.8.BeyondWorkspace` (sha256 `2dd854928b7e58475b4f55987357d421bf27be855df8d835a6fa980b38855196`); the converted project's sha256 `fadd554ff9bd46c6e00410c8b4572797930b4ae39dfe53792925a3d33222afa7`.

| Cell | Name | Fidelity | File | Why |
|---|---|---|---|---|
| `[0 0]` | R>Red | editable | `R Red.edn` |  |
| `[1 0]` | R>Orange | editable | `R Orange.edn` |  |
| `[2 0]` | R>Yellow | editable | `R Yellow.edn` |  |
| `[3 0]` | R>Lime | editable | `R Lime.edn` |  |
| `[4 0]` | R>Green | editable | `R Green.edn` |  |
| `[5 0]` | R>Teal | editable | `R Teal.edn` |  |
| `[6 0]` | R>Cyan | editable | `R Cyan.edn` |  |
| `[7 0]` | R>Aqua | editable | `R Aqua.edn` |  |
| `[0 1]` | R>Blue | editable | `R Blue.edn` |  |
| `[1 1]` | R>Purple | editable | `R Purple.edn` |  |
| `[2 1]` | R>Magenta | editable | `R Magenta.edn` |  |
| `[3 1]` | R>Pink | editable | `R Pink.edn` |  |
| `[4 1]` | Hue Scroll | editable | `Hue Scroll.edn` |  |
| `[5 1]` | Tint | blocked | not shipped | the palette mixes 50% of the input color; the target sets or scales colors |
| `[6 1]` | Dark | approximate | `Dark.edn` | The palette scrolls 0.5 cycles per beat. A Laser IDN without spatial keyframe scroll holds it still; BEYOND indexes point i of N at (i + 1) / N; the target at i / (N - 1) |
| `[7 1]` | Orange Teal Azure | approximate | `Orange Teal Azure.edn` | The palette scrolls 0.2 cycles per beat. A Laser IDN without spatial keyframe scroll holds it still; BEYOND indexes point i of N at (i + 1) / N; the target at i / (N - 1) |
| `[0 2]` | Magenta White Orange | approximate | `Magenta White Orange.edn` | BEYOND indexes point i of N at (i + 1) / N; the target at i / (N - 1) |
| `[1 2]` | Teal White Violet | approximate | `Teal White Violet.edn` | BEYOND indexes point i of N at (i + 1) / N; the target at i / (N - 1) |
| `[2 2]` | Yellow Magenta | approximate | `Yellow Magenta.edn` | The palette scrolls 0.5 cycles per beat. A Laser IDN without spatial keyframe scroll holds it still; BEYOND indexes point i of N at (i + 1) / N; the target at i / (N - 1) |
| `[3 2]` | Cyan Magenta | approximate | `Cyan Magenta.edn` | The palette scrolls 0.5 cycles per beat. A Laser IDN without spatial keyframe scroll holds it still; BEYOND indexes point i of N at (i + 1) / N; the target at i / (N - 1) |
| `[4 2]` | Yellow Cyan | approximate | `Yellow Cyan.edn` | The palette scrolls 0.5 cycles per beat. A Laser IDN without spatial keyframe scroll holds it still; BEYOND indexes point i of N at (i + 1) / N; the target at i / (N - 1) |
| `[5 2]` | Cyan Violet | approximate | `Cyan Violet.edn` | The palette scrolls 0.6289 cycles per beat. A Laser IDN without spatial keyframe scroll holds it still; BEYOND indexes point i of N at (i + 1) / N; the target at i / (N - 1) |
| `[6 2]` | Blue Violet | approximate | `Blue Violet.edn` | The palette scrolls 0.6289 cycles per beat. A Laser IDN without spatial keyframe scroll holds it still; BEYOND indexes point i of N at (i + 1) / N; the target at i / (N - 1) |
| `[7 2]` | Yellow Azure | approximate | `Yellow Azure.edn` | The palette scrolls 0.6289 cycles per beat. A Laser IDN without spatial keyframe scroll holds it still; BEYOND indexes point i of N at (i + 1) / N; the target at i / (N - 1) |

### Intensity

Layer 3 of `BEYOND Workspace Version 5.8.BeyondWorkspace` (sha256 `2dd854928b7e58475b4f55987357d421bf27be855df8d835a6fa980b38855196`); the converted project's sha256 `1f0a62b1c2464a7afd08ccd55fc01f9685d8e82f6ac629e374608bdb24beac77`.

| Cell | Name | Fidelity | File | Why |
|---|---|---|---|---|
| `[0 0]` | Pulse | sampled | `Pulse.edn` |  |
| `[1 0]` | Flash | editable | `Flash.edn` |  |
| `[2 0]` | Strobe | editable | `Strobe.edn` |  |
| `[3 0]` | Trace | blocked | not shipped | wave kind EraseOut has no target effect |
| `[4 0]` | Chop | approximate | `Chop.edn` | The palette scrolls 0.5 cycles per second. A Laser IDN without spatial keyframe scroll holds it still; BEYOND indexes point i of N at (i + 1) / N; the target at i / (N - 1) |
| `[5 0]` | Ripple | approximate | `Ripple.edn` | The palette scrolls 1 cycles per second. A Laser IDN without spatial keyframe scroll holds it still; BEYOND colors each segment by its midpoint; the target by its end point |
| `[6 0]` | Wipe X | blocked | not shipped | window clip keys have no target effect |
| `[7 0]` | Wipe Y | blocked | not shipped | window clip keys have no target effect |
| `[0 1]` | Black FX | approximate | `Black FX.edn` | The palette scrolls 0.6 cycles per beat. A Laser IDN without spatial keyframe scroll holds it still; BEYOND indexes point i of N at (i + 1) / N; the target at i / (N - 1) |
| `[1 1]` | Noise 1 | blocked | not shipped | color noise keys have no target effect |
| `[2 1]` | Noise 2 | blocked | not shipped | color noise keys have no target effect |
| `[3 1]` | Noise 3 | blocked | not shipped | color noise keys have no target effect |
| `[4 1]` | Noise 4 | blocked | not shipped | color noise keys have no target effect |
| `[5 1]` | Noise 5 | blocked | not shipped | color noise keys have no target effect |
| `[6 1]` | Wipe Sm 1 | approximate | `Wipe Sm 1.edn` | The palette scrolls 0.5 cycles per beat. A Laser IDN without spatial keyframe scroll holds it still; BEYOND indexes point i of N at (i + 1) / N; the target at i / (N - 1) |
| `[7 1]` | Wipe Sm 4 | approximate | `Wipe Sm 4.edn` | The palette scrolls 0.5 cycles per beat. A Laser IDN without spatial keyframe scroll holds it still; BEYOND indexes point i of N at (i + 1) / N; the target at i / (N - 1) |
| `[0 2]` | Block Light | approximate | `Block Light.edn` | The palette scrolls 1 cycles per beat. A Laser IDN without spatial keyframe scroll holds it still; BEYOND indexes point i of N at (i + 1) / N; the target at i / (N - 1) |
| `[1 2]` | Block Heavy | approximate | `Block Heavy.edn` | The palette scrolls 1 cycles per beat. A Laser IDN without spatial keyframe scroll holds it still; BEYOND indexes point i of N at (i + 1) / N; the target at i / (N - 1) |
| `[2 2]` | Strong Crs 1 | approximate | `Strong Crs 1.edn` | The palette scrolls -0.5 cycles per beat. A Laser IDN without spatial keyframe scroll holds it still; BEYOND indexes point i of N at (i + 1) / N; the target at i / (N - 1) |
| `[3 2]` | Strong Crs 4 | approximate | `Strong Crs 4.edn` | The palette scrolls -0.5 cycles per beat. A Laser IDN without spatial keyframe scroll holds it still; BEYOND indexes point i of N at (i + 1) / N; the target at i / (N - 1) |
| `[4 2]` | Rad Waves | approximate | `Rad Waves.edn` | The palette scrolls 1 cycles per beat. A Laser IDN without spatial keyframe scroll holds it still; BEYOND colors each segment by its midpoint; the target by its end point |
| `[5 2]` | Lighten | blocked | not shipped | the palette mixes 50% of the input color; the target sets or scales colors |
| `[6 2]` | WarmTemp | blocked | not shipped | the palette mixes 80% of the input color; the target sets or scales colors |
| `[7 2]` | CoolTemp | blocked | not shipped | the palette mixes 80% of the input color; the target sets or scales colors |

### Movements

Layer 5 of `BEYOND Workspace Version 5.8.BeyondWorkspace` (sha256 `2dd854928b7e58475b4f55987357d421bf27be855df8d835a6fa980b38855196`); the converted project's sha256 `19c1a571f5ba9842ff160ff26d08041c824139f7b60971f38f9524a0b1813cab`.

| Cell | Name | Fidelity | File | Why |
|---|---|---|---|---|
| `[0 0]` | L / R | editable | `L   R.edn` |  |
| `[1 0]` | Up / down | editable | `Up   down.edn` |  |
| `[2 0]` | Rock | editable | `Rock.edn` |  |
| `[3 0]` | Throb | sampled | `Throb.edn` |  |
| `[4 0]` | Zoom | editable | `Zoom.edn` |  |
| `[5 0]` | Bounce | sampled | `Bounce.edn` |  |
| `[6 0]` | Shake | blocked | not shipped | wave algorithm SpeedRandom is random, custom or unmeasured |
| `[7 0]` | Zoom Thru | sampled | `Zoom Thru.edn` |  |
| `[0 1]` | Circle | editable | `Circle.edn` |  |
| `[1 1]` | Jump | editable | `Jump.edn` |  |
| `[2 1]` | Diagonal | editable | `Diagonal.edn` | Disabled item (mode 2) is not converted. |
| `[3 1]` | Random | blocked | not shipped | wave algorithm RandStep4 is random, custom or unmeasured; SizeZ scales depth only |
| `[4 1]` | Beat Bounce | editable | `Beat Bounce.edn` |  |
| `[5 1]` | Hopping | sampled | `Hopping.edn` |  |
| `[6 1]` | Beat Bumpin | blocked | not shipped | the wave follows a custom drawn curve (TlaWave) |
| `[7 1]` | Up We Go | blocked | not shipped | size keys change depth, which a flat frame does not show; the wave follows a custom drawn curve (TlaWave); visible points keys have no target effect |
| `[0 2]` | Shake it low | editable | `Shake it low.edn` |  |
| `[1 2]` | Bounce Down | blocked | not shipped | the wave follows a custom drawn curve (TlaWave) |
| `[2 2]` | Kick Back | blocked | not shipped | the wave follows a custom drawn curve (TlaWave) |
| `[3 2]` | Round Back | editable | `Round Back.edn` |  |
| `[4 2]` | Stomp Down | blocked | not shipped | the wave follows a custom drawn curve (TlaWave) |
| `[5 2]` | Side Fall | sampled | `Side Fall.edn` |  |
| `[6 2]` | Flip Forth | blocked | not shipped | the wave follows a custom drawn curve (TlaWave) |
