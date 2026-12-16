# Example shows

File > Open Example opens these (`laser-show.state.examples`), the way File > New opens the default show: no file, so Save asks where. Each folder holds a show's three members, as `laser-show.default-show/export-example!` writes them. The default show (`resources/default-show/`) is 32 cues picked from them. The example effects, BEYOND's QuickFX bank, are in `effects/` (`effects/SOURCES.md`).

## Source

Each folder is one page of the stock **BEYOND Workspace Version 5.8** that Pangolin BEYOND 5.8.0.2193 ships. The owner chose to ship them (2026-12-13); whether Pangolin's licence for its stock content allows that isn't settled here. They were converted by `proj-beyond-fb` (`851124c`):

```bash
./.venv/bin/python -m beyond58.formats.cli convert-workspace-idn _temp/extracted-workspace-2193 OUT --base-shapes --target ../laser-idn-project
```

Then each project was opened in this app, its cues' BEYOND zone targets and the groups made for them removed, its 10-column BEYOND page laid out on the app's 8 columns in BEYOND's slot order (slot `row × 10 + col` goes to `[slot mod 8, slot div 8]`) (a cue follows its column and the show, then All, as the default show's cues do), and exported. Of the workspace's 78 pages and 2,785 populated cues, the converter wrote 142 cues on these eight pages; the other 2,643 use content it can't map (images, inline frames, text, unsupported playback settings). Every converted cue is an approximation: `--base-shapes` keeps a cue's base geometry, colours and the motion it can map, and drops the rest (wave and colour-sequence effects, live controls). The converter's per-page `*.import-report.json` lists what each cue lost.

Two cues were rewritten after the conversion. BEYOND's Bend surface warp came out as chords: Sheets 1's `[1 2]` (the default show's Bend) as 25 short lines and Classic Statics' Cave `[0 4]` as 32, each with a keyframed Corner Pin. Each is now one line (the BEYOND line's length and points) with one Bend effect, from the warp's keys: x handles −1, −h₁, h₂, 1 and y handles 0, a, a, 0 (in field units) are Amount 0.75·a and Squareness (3·(h₁ + h₂)/2 − 1)/2, rounded to four places. That is the warp's symmetric part: unequal handles also slide points sideways by (3/8)(h₂ − h₁)(1 − x²), which Bend drops; here Bend's keys at 0.1 and 0.9 have them, where the line is flat. Each point the chords drew is within 0.006 of one the new line draws, less than its points' spacing.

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

## Cue names

BEYOND's own names for these cues are placeholders: its cue number (`Cue 01`, `Cue 09`, …), or `28` and `36` on Abstracts 2. The names they have here were given after the conversion, from what each cue draws in this app: the 32 the default show uses keep its names (each default-show cue is the example's cue with that name), and the rest were named from a contact sheet of the converted cue over its first eight beats (`laser-show.test-support.contact-sheet`). Many BEYOND cues differed only in effects the converter dropped, so several here draw the same thing under different names. Classic Statics keeps BEYOND's names, which are real ones, except four: the second Diagonal, Rectangle and Squiggle get a word that tells them apart, and `4  Boxes` loses its doubled space. Cells are the example's `[col row]`, on the app's 8 columns.

### `sheets-1`

| Cell | Name | BEYOND's name |
|---|---|---|
| `[0 0]` | Sweeping Line | Cue 01 |
| `[1 0]` | Dotted Line | Cue 02 |
| `[2 0]` | Green and White | Cue 03 |
| `[3 0]` | Rocking Line | Cue 04 |
| `[4 0]` | Green Sweep | Cue 05 |
| `[5 0]` | Green Divider | Cue 06 |
| `[6 0]` | Double Line | Cue 07 |
| `[7 0]` | Long Line | Cue 08 |
| `[0 1]` | Flat Line | Cue 09 |
| `[1 1]` | Wide Line | Cue 10 |
| `[2 1]` | Top Rainbow | Cue 11 |
| `[3 1]` | Plain Line | Cue 12 |
| `[4 1]` | Cyan Dash | Cue 13 |
| `[5 1]` | Still Line | Cue 14 |
| `[6 1]` | Half Sweep | Cue 15 |
| `[7 1]` | Turning Dash | Cue 16 |
| `[0 2]` | Growing Line | Cue 17 |
| `[1 2]` | Bend | Cue 18 |
| `[2 2]` | Middle Line | Cue 19 |
| `[3 2]` | Low Line | Cue 20 |
| `[4 2]` | Colour Bars | Cue 21 |
| `[5 2]` | Ember Lines | Cue 22 |
| `[6 2]` | Level Line | Cue 23 |
| `[7 2]` | Vertical Line | Cue 24 |
| `[0 3]` | Centre Line | Cue 25 |
| `[1 3]` | Hexagon | Cue 26 |
| `[2 3]` | Half Line | Cue 27 |
| `[3 3]` | Spinning Dash | Cue 28 |
| `[4 3]` | Yellow Dots | Cue 29 |
| `[5 3]` | Double Half Line | Cue 30 |
| `[6 3]` | Short Dash | Cue 31 |
| `[7 3]` | Long Dash | Cue 32 |
| `[0 4]` | Falling Dashes | Cue 33 |
| `[1 4]` | Upright Dash | Cue 34 |
| `[2 4]` | Flip | Cue 35 |
| `[3 4]` | Floor Dash | Cue 36 |
| `[4 4]` | Full Line | Cue 37 |
| `[5 4]` | Diagonal | Cue 38 |
| `[6 4]` | Upright Line | Cue 39 |
| `[7 4]` | Cross | Cue 40 |

### `waves-1`

| Cell | Name | BEYOND's name |
|---|---|---|
| `[0 0]` | Short Line | Cue 01 |
| `[1 0]` | Yellow Line | Cue 02 |
| `[2 0]` | Yellow Dots | Cue 03 |
| `[3 0]` | Full Circle | Cue 04 |
| `[4 0]` | Yellow Bar | Cue 05 |
| `[7 0]` | Green Line | Cue 08 |
| `[0 1]` | Wide Green | Cue 09 |
| `[2 1]` | White Line | Cue 11 |
| `[3 1]` | Little Ring | Cue 12 |
| `[4 1]` | Edge Square | Cue 13 |

### `cones-1`

| Cell | Name | BEYOND's name |
|---|---|---|
| `[0 0]` | Big Ring | Cue 01 |
| `[1 0]` | Small Ring | Cue 02 |
| `[3 0]` | Ring in Ring | Cue 04 |
| `[4 0]` | Small Bullseye | Cue 05 |
| `[5 0]` | Plain Ring | Cue 06 |
| `[6 0]` | Centre Ring | Cue 07 |
| `[7 0]` | Low Ring | Cue 08 |
| `[0 1]` | Bright Ring | Cue 09 |
| `[1 1]` | Middle Ring | Cue 10 |
| `[2 1]` | Tiny Ring | Cue 11 |
| `[4 1]` | Yellow Ring | Cue 13 |
| `[5 1]` | Smallest Ring | Cue 14 |
| `[6 1]` | Wide Ring | Cue 15 |
| `[7 1]` | Large Ring | Cue 16 |
| `[0 2]` | Edge Ring | Cue 17 |
| `[2 2]` | Three Rings | Cue 19 |
| `[3 2]` | High Ring | Cue 20 |
| `[5 2]` | Pin Ring | Cue 22 |
| `[6 2]` | Little Ring | Cue 23 |
| `[7 2]` | Rings in a Ring | Cue 24 |
| `[3 3]` | Orange Ring | Cue 28 |
| `[4 3]` | Full Ring | Cue 29 |
| `[5 3]` | Outer Ring | Cue 30 |
| `[6 3]` | Broad Ring | Cue 31 |
| `[0 4]` | Bright Little Ring | Cue 33 |
| `[2 4]` | Bright Small Ring | Cue 35 |
| `[3 4]` | Pink and Purple | Cue 36 |
| `[5 4]` | Bright Dot | Cue 38 |
| `[6 4]` | Medium Ring | Cue 39 |
| `[7 4]` | Pink Ring | Cue 40 |

### `boxes-1`

| Cell | Name | BEYOND's name |
|---|---|---|
| `[0 0]` | Spinning Triangle | Cue 01 |
| `[1 0]` | Twirling Square | Cue 02 |
| `[2 0]` | Turning Square | Cue 03 |
| `[3 0]` | Tumbling Triangle | Cue 04 |
| `[4 0]` | Little Triangle | Cue 05 |
| `[5 0]` | Big Square | Cue 06 |
| `[6 0]` | Yellow Square | Cue 07 |
| `[7 0]` | Square | Cue 08 |
| `[0 1]` | Bright Square | Cue 09 |
| `[1 1]` | Line | Cue 10 |
| `[0 2]` | RGB Triangles | Cue 17 |
| `[7 2]` | Wobbling Square | Cue 24 |
| `[0 3]` | Rainbow Row | Cue 25 |
| `[0 4]` | Square and Triangle | Cue 33 |

### `fans-of-beams-1`

| Cell | Name | BEYOND's name |
|---|---|---|
| `[6 3]` | Spinning Dash | Cue 31 |

### `mixed-2`

| Cell | Name | BEYOND's name |
|---|---|---|
| `[1 1]` | Triangle and Dot | Cue 10 |

### `classic-statics`

| Cell | Name | BEYOND's name |
|---|---|---|
| `[3 0]` | Falling Diagonal | Diagonal |
| `[7 0]` | Tall Rectangle | Rectangle |
| `[7 2]` | 4 Boxes | `4  Boxes` (two spaces) |
| `[1 7]` | Small Squiggle | Squiggle |

### `abstracts-2`

| Cell | Name | BEYOND's name |
|---|---|---|
| `[3 3]` | White Ring | 28 |
| `[3 4]` | Yellow Dots | 36 |

## The default show's cues

Cells are `[col row]`. Each default-show cue is the example's cue, under the same name.

| Cell | Name | From (the BEYOND page's `[col row]`) |
|---|---|---|
| `[0 0]`–`[7 0]` | Box, Diamond, Triangle, Hexagon, Cone, Bullseye, X, Diagonal | `classic-statics` `[4 0]` `[5 0]` `[0 1]` `[1 1]` `[0 3]` `[6 3]` `[9 1]` `[2 0]` (their BEYOND names) |
| `[0 1]`–`[6 1]` | Spinning Triangle, Turning Square, Tumbling Triangle, Little Triangle, Wobbling Square, Square and Triangle, RGB Triangles | `boxes-1` `[0 0]` `[2 0]` `[3 0]` `[4 0]` `[3 2]` `[2 3]` `[6 1]` |
| `[7 1]` | Triangle and Dot | `mixed-2` `[9 0]` |
| `[0 2]`–`[7 2]` | Ring in Ring, Small Bullseye, Yellow Ring, Orange Ring, Pink Ring, Pink and Purple, Three Rings, Rings in a Ring | `cones-1` `[3 0]` `[4 0]` `[2 1]` `[7 2]` `[9 3]` `[5 3]` `[8 1]` `[3 2]` |
| `[0 3]`–`[7 3]` | Sweeping Line, Green Sweep, Half Sweep, Growing Line, Bend, Colour Bars, Ember Lines, Flip | `sheets-1` `[0 0]` `[4 0]` `[4 1]` `[6 1]` `[7 1]` `[0 2]` `[1 2]` `[4 3]` |

Its vibes: Shapes (HIT row 1's first four, ACCENT Square and Triangle, FLASH Bullseye), Lines (HIT Sweeping Line, Green Sweep, Half Sweep and Flip, ACCENT Bend, FLASH Ember Lines) and Rings (HIT row 2's first four, ACCENT Three Rings, FLASH Rings in a Ring). The Master effect at `[0 3]` of the effects grid is the one the previous default show had.
