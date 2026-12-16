# Example shows

File > Open Example opens these (`laser-show.state.examples`), the way File > New opens the default show: no file, so Save asks where. Each folder holds a show's three members, as `laser-show.default-show/export-example!` writes them. The default show (`resources/default-show/`) is 32 cues picked from them.

## Source

Each folder is one page of the stock **BEYOND Workspace Version 5.8** that Pangolin BEYOND 5.8.0.2193 ships. The owner chose to ship them (2026-12-13); whether Pangolin's licence for its stock content allows that isn't settled here. They were converted by `proj-beyond-fb` (`851124c`):

```bash
./.venv/bin/python -m beyond58.formats.cli convert-workspace-idn _temp/extracted-workspace-2193 OUT --base-shapes --target ../laser-idn-project
```

Then each project was opened in this app, its cues' BEYOND zone targets and the groups made for them removed (a cue follows its column and the show, then All, as the default show's cues do), its 10-column BEYOND page laid out on the app's 8 columns in BEYOND's slot order (slot `row × 10 + col` goes to `[slot mod 8, slot div 8]`), and exported. The converter since `218d95a` lays the page out that way itself. Of the workspace's 78 pages and 2,785 populated cues, the converter wrote 142 cues on these eight pages; the other 2,643 use content it can't map (images, inline frames, text, unsupported playback settings). Every converted cue is an approximation: `--base-shapes` keeps a cue's base geometry, colours and the motion it can map, and drops the rest (wave and colour-sequence effects, live controls). The converter's per-page `*.import-report.json` lists what each cue lost.

Two cues were rewritten after the conversion. `851124c` wrote BEYOND's Bend surface warp as chords: Sheets 1's `[1 2]` (the default show's Bend) as 25 short lines and Classic Statics' Cave `[0 4]` as 32, each with a keyframed Corner Pin. Each is now one line (the BEYOND line's length and points) with one Bend effect, as the converter writes it since `218d95a`, with each value rounded to four places, from the warp's keys: x handles −1, −h₁, h₂, 1 and y handles 0, a, a, 0 (in field units) are Amount 0.75·a and Squareness (3·(h₁ + h₂)/2 − 1)/2. That is the warp's symmetric part: unequal handles also slide points sideways by (3/8)(h₂ − h₁)(1 − x²), which Bend drops; here Bend's keys at 0.1 and 0.9 have them, where the line is flat. Each point the chords drew is within 0.006 of one the new line draws, less than its points' spacing.

| Folder | BEYOND page | Cues |
|---|---|---:|
| `sheets-1` | Sheets 1 | 40 |
| `waves-1` | Waves 1 | 10 |
| `cones-1` | Cones 1 | 30 |
| `boxes-1` | Boxes 1 | 14 |
| `fans-of-beams-1` | Fans of Beams 1 | 1 |
| `mixed-2` | Mixed 2 | 1 |
| `classic-statics` | Classic Statics | 44 |
| `abstracts-2` | Abstracts 2 | 2 |

## The default show's cues

Cells are `[col row]`. Each default-show cue is the example's cue with a new name.

| Cell | Name | From (the BEYOND page's `[col row]`) |
|---|---|---|
| `[0 0]`–`[7 0]` | Box, Diamond, Triangle, Hexagon, Cone, Bullseye, X, Diagonal | `classic-statics` `[4 0]` `[5 0]` `[0 1]` `[1 1]` `[0 3]` `[6 3]` `[9 1]` `[2 0]` (their BEYOND names) |
| `[0 1]`–`[6 1]` | Spinning Triangle, Turning Square, Tumbling Triangle, Little Triangle, Wobbling Square, Square and Triangle, RGB Triangles | `boxes-1` `[0 0]` `[2 0]` `[3 0]` `[4 0]` `[3 2]` `[2 3]` `[6 1]` |
| `[7 1]` | Triangle and Dot | `mixed-2` `[9 0]` |
| `[0 2]`–`[7 2]` | Ring in Ring, Small Bullseye, Yellow Ring, Orange Ring, Pink Ring, Pink and Purple, Three Rings, Rings in a Ring | `cones-1` `[3 0]` `[4 0]` `[2 1]` `[7 2]` `[9 3]` `[5 3]` `[8 1]` `[3 2]` |
| `[0 3]`–`[7 3]` | Sweeping Line, Green Sweep, Half Sweep, Growing Line, Bend, Colour Bars, Ember Lines, Flip | `sheets-1` `[0 0]` `[4 0]` `[4 1]` `[6 1]` `[7 1]` `[0 2]` `[1 2]` `[4 3]` |

Its vibes: Shapes (HIT row 1's first four, ACCENT Square and Triangle, FLASH Bullseye), Lines (HIT Sweeping Line, Green Sweep, Half Sweep and Flip, ACCENT Bend, FLASH Ember Lines) and Rings (HIT row 2's first four, ACCENT Three Rings, FLASH Rings in a Ring). The Master effect at `[0 3]` of the effects grid is the one the previous default show had.
