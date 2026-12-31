# Example shows

File > Open Example opens these (`laser-show.state.examples`), the way File > New opens the default show: no file, so Save asks where. Each folder holds a show's three members, as `laser-show.default-show/export-example!` writes them. The default show (`resources/default-show/`) is 32 cues picked from them. The example effects, BEYOND's QuickFX bank, are in `effects/` (`effects/SOURCES.md`).

## Source

Each folder is one page of the stock **BEYOND Workspace Version 5.8** that Pangolin BEYOND 5.8.0.2193 ships. The owner chose to ship them (2026-12-13); whether Pangolin's licence for its stock content allows that isn't settled here. They were converted by `proj-beyond-fb` at `17e0ea3`, targeting this app's build that reads `:repeats` and `:scroll`:

```bash
./.venv/bin/python -m beyond58.formats.cli convert-workspace-idn _temp/extracted-workspace-2193 OUT --base-shapes --target <this checkout>
```

Ten more pages, and more cues on four of these eight, came later from another workspace (§ The keyboard workspace).

Then `(laser-show.example-import/import! OUT)` (`dev/laser_show/example_import.clj`, in a `:dev` REPL) read each page's project, removed its cues' BEYOND zone targets and the zone groups made for them (a cue follows its column and the show, then All, as the default show's cues do), named each cue (`names`, below), and exported it with `export-example!`; `(laser-show.example-import/default-show!)` then wrote the default show's cues from them. The converter lays a 10-column BEYOND page out on the app's 8 columns in BEYOND's slot order (slot `row × 10 + col` goes to `[slot mod 8, slot div 8]`). Of the workspace's 78 pages and 2,785 populated cues, the converter wrote 145 cues on these eight pages; the other 2,640 use content it can't map (images, inline frames, text, unsupported playback settings). Every converted cue is an approximation: `--base-shapes` keeps a cue's base geometry, and the converter now keeps the waves, palettes and keys of a cue's layers and Shapes as well as its own (a palette as a spatial colour keyframe with Repeats and Scroll); it drops what it can't map (some wave kinds and settings, live controls). Checked natively in `proj-beyond-fb`, every fully converted layer or Shape list on these pages renders within 1e-5 of BEYOND. The converter's per-page `*.import-report.json` lists what each cue lost: `layer-effect` and `shape-effect` are effects still omitted.

BEYOND's Bend surface warp used to come out as chords, so two cues were rewritten by hand as one line with one effect: Sheets 1's `[1 2]` (the default show's Bend) and Classic Statics' Cave `[0 4]`. The converter now writes the warp as a Bend itself, which the importer turns into the app's Warp, handle for handle (`bend->warp`; it draws the same line), and both new conversions are one line with Warp (Sheets 1's now with its palette too), so they ship as converted; the importer would keep the shipped cue at either cell (`bend-cues`) if a conversion weren't.

| Folder | BEYOND page | Cues |
|---|---|---:|
| `sheets-1` | Sheets 1 | 40 |
| `waves-1` | Waves 1 | 10 |
| `cones-1` | Cones 1 | 30 |
| `boxes-1` | Boxes 1 | 14 |
| `fans-of-beams-1` | Fans of Beams 1 | 1 |
| `mixed-2` | Mixed 2 | 1 |
| `classic-statics` | Classic Statics | 47 |
| `abstracts-2` | Abstracts 2 | 2 |

## The keyboard workspace

The owner's `keyboardworkspace.BeyondWorkspace` (SHA-256 `d05b2810965d8e33b95780ad5dbc7c3b48c2db9e84b1f728368c7cd822a4098e`, added 2026-12-29) has 17 pages and 688 cues: eleven stock Atmospherics pages and six of the owner's own. `proj-beyond-fb` at `8c02cfb` converted 590 of them, on 16 pages:

```bash
./.venv/bin/python -m beyond58.formats.cli extract-workspace keyboardworkspace.BeyondWorkspace EXTRACTED
./.venv/bin/python -m beyond58.formats.cli convert-workspace-idn EXTRACTED OUT --base-shapes --target <this checkout>
```

`(laser-show.example-import/add-keyboard! OUT)` then added the 446 that no example had, each once; the other 144 are the examples' own cues or copies of another cue on these pages. A cue counts as one an example had when the same converter draws the stock workspace's cue at that example's cell the same way. The cues already in an example weren't touched. The four examples that grew kept their cells: a page's new cues take the empty ones.

| Folder | BEYOND page | Cues added |
|---|---|---:|
| `boxes-1` | Boxes 1 | 20 |
| `waves-1` | Waves 1 | 28 |
| `cones-1` | Cones 1 | 7 |
| `fans-of-beams-1` | Fans of Beams 1 | 36 |
| `sheets-2` | Sheets 2 | 28 |
| `waves-2` | Waves 2 | 31 |
| `boxes-2` | Boxes 2 | 27 |
| `fans-of-beams-2` | Fans of Beams 2 | 30 |
| `hot-beams-1` | Hot Beams 1 | 37 |
| `hot-beams-2` | Hot Beams 2 | 37 |
| `nice-lasers` | nice laser page | 48 |
| `vox` | vox page | 45 |
| `keyboard` | keyboard page | 40 |
| `live-control` | live control page mar 2025 | 29 |
| `auto-cues` | auto cues | 3 |

Their names are in `laser-show.example-import/keyboard-names`. The stock pages' cues are named from their contact sheets, as below. The owner's own pages keep the owner's names, except placeholders (`Cue 35`, `25`), two spellings, and cues that shared a name on one page.

Beams (BEYOND's Shape in beam mode), Parametric Images and stored frames play as ILDA clips, in the example's `ilda/<sha-256>.ild`: reading an example puts them in the ILDA store. A beam's place, colour and count are in its file; effects still move and colour it. Every cue is an approximation, and none was compared with BEYOND's output as a whole cue.

The 82 cues with a Parametric Image are stand-ins drawn from its settings: one that follows a live channel stays at its saved value, random dots have places of their own, and on a few an effect is left out. `Fake Blackout` is a black beam, so it draws nothing. The 98 cues that didn't convert use what the converter can't map: key values that follow live channels, 3-D turns and twists, scrolling text, a clock. The converter's `cues.csv` names each one's reasons.

## Split across zones

`split/` holds 47 more examples, under File > Open Example > Split Across Zones and in the file browser (`laser-show.state.examples/split-examples`). Each has the cues of one BEYOND page whose repeated parts (one part shifted, mirrored, turned, recoloured, delayed or moving differently from another) go to zones of their own: 491 cues. Two parts draw on Left and Right. More draw on the groups Zone 1 to Zone 8, which hold no laser until you add one. Each zone's parts are in a group whose only effect, a Translate, centres them; turned off, they are where BEYOND drew them. Parts with no copy follow the cue's target.

`proj-beyond-fb` at `ba1e519` made them from both workspaces above:

```bash
./.venv/bin/python -m beyond58.formats.cli convert-workspace-idn _temp/extracted-workspace-2193 "OUT/Stock workspace (split)" --base-shapes --split copies --target <this checkout>
./.venv/bin/python -m beyond58.formats.cli convert-workspace-idn _temp/extracted-keyboard "OUT/Keyboard workspace (split)" --base-shapes --split copies --target <this checkout>
```

`(laser-show.example-import/add-split! OUT)` then exported each page's split cues, at their cells, leaving out the cues that weren't split. The last five pages are the owner's own; the stock pages come from the stock workspace, which splits the same cues as the keyboard workspace's copies of them. A cue has its unsplit example's name where that example has a cue at the cell, else BEYOND's (`Cue 48`), with a number after a name used twice.

| Folder | BEYOND page | Cues |
|---|---|---:|
| `split/sheets-1` | Sheets 1 | 27 |
| `split/sheets-2` | Sheets 2 | 7 |
| `split/waves-1` | Waves 1 | 14 |
| `split/waves-2` | Waves 2 | 2 |
| `split/cones-1` | Cones 1 | 18 |
| `split/cones-2` | Cones 2 | 7 |
| `split/boxes-1` | Boxes 1 | 20 |
| `split/boxes-2` | Boxes 2 | 7 |
| `split/fans-of-beams-1` | Fans of Beams 1 | 20 |
| `split/fans-of-beams-2` | Fans of Beams 2 | 6 |
| `split/hot-beams-1` | Hot Beams 1 | 20 |
| `split/hot-beams-2` | Hot Beams 2 | 11 |
| `split/keys-2` | Keys 2 | 8 |
| `split/keys-3` | Keys 3 | 8 |
| `split/mixed-1` | Mixed 1 | 32 |
| `split/mixed-2` | Mixed 2 | 26 |
| `split/classic-statics` | Classic Statics | 19 |
| `split/simples` | Simples | 10 |
| `split/simples-texture` | Simples Texture | 10 |
| `split/simples-lined-points` | Simples Lined Points | 10 |
| `split/simples-point` | Simples Point | 10 |
| `split/waves-bcp-1` | Waves BCP 1 | 1 |
| `split/sheets-bcp-1` | Sheets BCP 1 | 12 |
| `split/sheets-bcp-2` | Sheets BCP 2 | 8 |
| `split/sheets-bcp-3` | Sheets BCP 3 | 4 |
| `split/waves-bcp-2` | Waves BCP 2 | 2 |
| `split/spokes-bcp-1` | Spokes BCP 1 | 9 |
| `split/spokes-bcp-2` | Spokes BCP 2 | 6 |
| `split/points-bcp-1` | Points BCP 1 | 4 |
| `split/points-bcp-2` | Points BCP 2 | 6 |
| `split/points-bcp-3` | Points BCP 3 | 2 |
| `split/mixed-3-bcp` | Mixed 3 (BCP) | 17 |
| `split/brush-beams` | Brush Beams | 6 |
| `split/brush-beams-2` | Brush Beams 2 | 9 |
| `split/brush-gobos` | Brush Gobos | 13 |
| `split/bckgrnds-3` | Bckgrnds 3 | 2 |
| `split/abstracts-2` | Abstracts 2 | 2 |
| `split/abstracts-3` | Abstracts 3 | 17 |
| `split/brush-abstracts-1` | Brush Abstracts 1 | 8 |
| `split/brush-abstracts-2` | Brush Abstracts 2 | 4 |
| `split/brush-abstracts-3` | Brush Abstracts 3 | 4 |
| `split/brush-abstracts-bonus` | Brush Abstracts Bonus | 1 |
| `split/nice-lasers` | Nice Lasers | 5 |
| `split/vox` | Vox | 20 |
| `split/keyboard` | Keyboard | 9 |
| `split/live-control` | Live Control | 17 |
| `split/auto-cues` | Auto Cues | 11 |

## Cue names

BEYOND's own names for these cues are placeholders: its cue number (`Cue 01`, `Cue 09`, …), or `28` and `36` on Abstracts 2. The names they have here were given from what each cue draws in this app, from a contact sheet of the converted cue over its first eight beats (`laser-show.test-support.contact-sheet`), and are kept in `laser-show.example-import/names`; each example's names are unique. The first conversion dropped the waves and palettes of a cue's layers and Shapes, so many cues drew the same still line or ring and had names made up to tell them apart; with their motion and colour back, those were named again from what they now do (below). The default show keeps its names, except three whose cue no longer draws what the name says. Classic Statics keeps BEYOND's names, which are real ones, except seven: the second Diagonal, Rectangle and Squiggle get a word that tells them apart, `4  Boxes` loses its doubled space, and the three cues this conversion added draw a plain square, the same square, and a diagonal (the waves that made BEYOND's Flower 2, Soft Star and Lazy Curve are still omitted), so they are named for that. Cells are the example's `[col row]`, on the app's 8 columns.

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
| `[7 0]` | Bobbing Line | Cue 08 |
| `[0 1]` | Blue Green Slide | Cue 09 |
| `[1 1]` | Red Corner | Cue 10 |
| `[2 1]` | Rainbow Wave | Cue 11 |
| `[3 1]` | Magenta Slide | Cue 12 |
| `[4 1]` | Green Dashes | Cue 13 |
| `[5 1]` | Red Spin | Cue 14 |
| `[6 1]` | Half Sweep | Cue 15 |
| `[7 1]` | Turning Dash | Cue 16 |
| `[0 2]` | Growing Line | Cue 17 |
| `[1 2]` | Bend | Cue 18 |
| `[2 2]` | Blinking Dash | Cue 19 |
| `[3 2]` | Low Line | Cue 20 |
| `[4 2]` | Colour Bars | Cue 21 |
| `[5 2]` | Ember Lines | Cue 22 |
| `[6 2]` | Yellow Dashes | Cue 23 |
| `[7 2]` | Vertical Line | Cue 24 |
| `[0 3]` | Descending Line | Cue 25 |
| `[1 3]` | Hexagon | Cue 26 |
| `[2 3]` | Colour Chain | Cue 27 |
| `[3 3]` | Spinning Dash | Cue 28 |
| `[4 3]` | Dotted Upright | Cue 29 |
| `[5 3]` | Double Half Line | Cue 30 |
| `[6 3]` | Split Dash | Cue 31 |
| `[7 3]` | Seesaw | Cue 32 |
| `[0 4]` | Falling Dashes | Cue 33 |
| `[1 4]` | Upright Dash | Cue 34 |
| `[2 4]` | Flip | Cue 35 |
| `[3 4]` | Running Dashes | Cue 36 |
| `[4 4]` | Rising Rainbow | Cue 37 |
| `[5 4]` | Diagonal Wipe | Cue 38 |
| `[6 4]` | Upright Line | Cue 39 |
| `[7 4]` | Cross | Cue 40 |

### `waves-1`

| Cell | Name | BEYOND's name |
|---|---|---|
| `[0 0]` | Top and Bottom | Cue 01 |
| `[1 0]` | Blue Fade | Cue 02 |
| `[2 0]` | Purple and Green | Cue 03 |
| `[3 0]` | Dashed Circle | Cue 04 |
| `[4 0]` | Changing Bar | Cue 05 |
| `[7 0]` | Sinking Line | Cue 08 |
| `[0 1]` | Orange Corner | Cue 09 |
| `[2 1]` | Rainbow Line | Cue 11 |
| `[3 1]` | Ring Snake | Cue 12 |
| `[4 1]` | Opening Eye | Cue 13 |

### `cones-1`

| Cell | Name | BEYOND's name |
|---|---|---|
| `[0 0]` | Flashing Ring | Cue 01 |
| `[1 0]` | Orbiting Ring | Cue 02 |
| `[3 0]` | Ring in Ring | Cue 04 |
| `[4 0]` | Twirling Rings | Cue 05 |
| `[5 0]` | Popping Rings | Cue 06 |
| `[6 0]` | Sliding Ring | Cue 07 |
| `[7 0]` | Rolling Ring | Cue 08 |
| `[0 1]` | Dashed Rings | Cue 09 |
| `[1 1]` | Fire Ring | Cue 10 |
| `[2 1]` | Leaping Ring | Cue 11 |
| `[4 1]` | Circling Ring | Cue 13 |
| `[5 1]` | Smallest Ring | Cue 14 |
| `[6 1]` | Flipping Ring | Cue 15 |
| `[7 1]` | Fading Ring | Cue 16 |
| `[0 2]` | Growing Rainbow | Cue 17 |
| `[2 2]` | Three Rings | Cue 19 |
| `[3 2]` | Drifting Ring | Cue 20 |
| `[5 2]` | Pin Ring | Cue 22 |
| `[6 2]` | Confetti Ring | Cue 23 |
| `[7 2]` | Rings in a Ring | Cue 24 |
| `[3 3]` | Orange Ring | Cue 28 |
| `[4 3]` | Full Ring | Cue 29 |
| `[5 3]` | Opening Ring | Cue 30 |
| `[6 3]` | Rainbow Rise | Cue 31 |
| `[0 4]` | Shifting Ring | Cue 33 |
| `[2 4]` | Yellow and Green | Cue 35 |
| `[3 4]` | Pink and Purple | Cue 36 |
| `[5 4]` | Rainbow Train | Cue 38 |
| `[6 4]` | Breathing Ring | Cue 39 |
| `[7 4]` | Pink Ring | Cue 40 |

### `boxes-1`

| Cell | Name | BEYOND's name |
|---|---|---|
| `[0 0]` | Spinning Triangle | Cue 01 |
| `[1 0]` | Twirling Square | Cue 02 |
| `[2 0]` | Turning Square | Cue 03 |
| `[3 0]` | Tumbling Triangle | Cue 04 |
| `[4 0]` | Little Triangle | Cue 05 |
| `[5 0]` | Stretching Box | Cue 06 |
| `[6 0]` | Rocking Square | Cue 07 |
| `[7 0]` | Corner Trace | Cue 08 |
| `[0 1]` | Red to White | Cue 09 |
| `[1 1]` | Purple Line | Cue 10 |
| `[0 2]` | RGB Triangles | Cue 17 |
| `[7 2]` | Wobbling Square | Cue 24 |
| `[0 3]` | Rainbow Scatter | Cue 25 |
| `[0 4]` | Square and Triangle | Cue 33 |

### `fans-of-beams-1`

| Cell | Name | BEYOND's name |
|---|---|---|
| `[6 3]` | Spinning Dash | Cue 31 |

### `mixed-2`

| Cell | Name | BEYOND's name |
|---|---|---|
| `[1 1]` | Triangle and Rainbow | Cue 10 |

### `classic-statics`

| Cell | Name | BEYOND's name |
|---|---|---|
| `[3 0]` | Falling Diagonal | Diagonal |
| `[7 0]` | Tall Rectangle | Rectangle |
| `[7 2]` | 4 Boxes | `4  Boxes` (two spaces) |
| `[7 5]` | Square | Flower 2 |
| `[1 6]` | Square 2 | Soft Star |
| `[7 6]` | Steep Diagonal | Lazy Curve |
| `[1 7]` | Small Squiggle | Squiggle |

### `abstracts-2`

| Cell | Name | BEYOND's name |
|---|---|---|
| `[3 3]` | Twilight Ring | 28 |
| `[3 4]` | Colour Dots | 36 |

### Renamed in this conversion

Each was named again from its new contact sheet; the three default-show cues among them (`cones-1` `[4 0]` and `[4 1]`, `mixed-2` `[1 1]`) are renamed in the default show too.

| Example | Cell | Was | Now |
|---|---|---|---|
| `sheets-1` | `[7 0]` | Long Line | Bobbing Line |
| `sheets-1` | `[0 1]` | Flat Line | Blue Green Slide |
| `sheets-1` | `[1 1]` | Wide Line | Red Corner |
| `sheets-1` | `[2 1]` | Top Rainbow | Rainbow Wave |
| `sheets-1` | `[3 1]` | Plain Line | Magenta Slide |
| `sheets-1` | `[4 1]` | Cyan Dash | Green Dashes |
| `sheets-1` | `[5 1]` | Still Line | Red Spin |
| `sheets-1` | `[2 2]` | Middle Line | Blinking Dash |
| `sheets-1` | `[6 2]` | Level Line | Yellow Dashes |
| `sheets-1` | `[0 3]` | Centre Line | Descending Line |
| `sheets-1` | `[2 3]` | Half Line | Colour Chain |
| `sheets-1` | `[4 3]` | Yellow Dots | Dotted Upright |
| `sheets-1` | `[6 3]` | Short Dash | Split Dash |
| `sheets-1` | `[7 3]` | Long Dash | Seesaw |
| `sheets-1` | `[3 4]` | Floor Dash | Running Dashes |
| `sheets-1` | `[4 4]` | Full Line | Rising Rainbow |
| `sheets-1` | `[5 4]` | Diagonal | Diagonal Wipe |
| `waves-1` | `[0 0]` | Short Line | Top and Bottom |
| `waves-1` | `[1 0]` | Yellow Line | Blue Fade |
| `waves-1` | `[2 0]` | Yellow Dots | Purple and Green |
| `waves-1` | `[3 0]` | Full Circle | Dashed Circle |
| `waves-1` | `[4 0]` | Yellow Bar | Changing Bar |
| `waves-1` | `[7 0]` | Green Line | Sinking Line |
| `waves-1` | `[0 1]` | Wide Green | Orange Corner |
| `waves-1` | `[2 1]` | White Line | Rainbow Line |
| `waves-1` | `[3 1]` | Little Ring | Ring Snake |
| `waves-1` | `[4 1]` | Edge Square | Opening Eye |
| `cones-1` | `[0 0]` | Big Ring | Flashing Ring |
| `cones-1` | `[1 0]` | Small Ring | Orbiting Ring |
| `cones-1` | `[4 0]` | Small Bullseye | Twirling Rings |
| `cones-1` | `[5 0]` | Plain Ring | Popping Rings |
| `cones-1` | `[6 0]` | Centre Ring | Sliding Ring |
| `cones-1` | `[7 0]` | Low Ring | Rolling Ring |
| `cones-1` | `[0 1]` | Bright Ring | Dashed Rings |
| `cones-1` | `[1 1]` | Middle Ring | Fire Ring |
| `cones-1` | `[2 1]` | Tiny Ring | Leaping Ring |
| `cones-1` | `[4 1]` | Yellow Ring | Circling Ring |
| `cones-1` | `[6 1]` | Wide Ring | Flipping Ring |
| `cones-1` | `[7 1]` | Large Ring | Fading Ring |
| `cones-1` | `[0 2]` | Edge Ring | Growing Rainbow |
| `cones-1` | `[3 2]` | High Ring | Drifting Ring |
| `cones-1` | `[6 2]` | Little Ring | Confetti Ring |
| `cones-1` | `[5 3]` | Outer Ring | Opening Ring |
| `cones-1` | `[6 3]` | Broad Ring | Rainbow Rise |
| `cones-1` | `[0 4]` | Bright Little Ring | Shifting Ring |
| `cones-1` | `[2 4]` | Bright Small Ring | Yellow and Green |
| `cones-1` | `[5 4]` | Bright Dot | Rainbow Train |
| `cones-1` | `[6 4]` | Medium Ring | Breathing Ring |
| `boxes-1` | `[5 0]` | Big Square | Stretching Box |
| `boxes-1` | `[6 0]` | Yellow Square | Rocking Square |
| `boxes-1` | `[7 0]` | Square | Corner Trace |
| `boxes-1` | `[0 1]` | Bright Square | Red to White |
| `boxes-1` | `[1 1]` | Line | Purple Line |
| `boxes-1` | `[0 3]` | Rainbow Row | Rainbow Scatter |
| `mixed-2` | `[1 1]` | Triangle and Dot | Triangle and Rainbow |
| `abstracts-2` | `[3 3]` | White Ring | Twilight Ring |
| `abstracts-2` | `[3 4]` | Yellow Dots | Colour Dots |

## The default show's cues

Cells are `[col row]`. Each default-show cue is the example's cue, under the same name (`laser-show.example-import/default-cues`).

| Cell | Name | From (the BEYOND page's `[col row]`) |
|---|---|---|
| `[0 0]`–`[7 0]` | Box, Diamond, Triangle, Hexagon, Cone, Bullseye, X, Diagonal | `classic-statics` `[4 0]` `[5 0]` `[0 1]` `[1 1]` `[0 3]` `[6 3]` `[9 1]` `[2 0]` (their BEYOND names) |
| `[0 1]`–`[6 1]` | Spinning Triangle, Turning Square, Tumbling Triangle, Little Triangle, Wobbling Square, Square and Triangle, RGB Triangles | `boxes-1` `[0 0]` `[2 0]` `[3 0]` `[4 0]` `[3 2]` `[2 3]` `[6 1]` |
| `[7 1]` | Triangle and Rainbow | `mixed-2` `[9 0]` |
| `[0 2]`–`[7 2]` | Ring in Ring, Twirling Rings, Circling Ring, Orange Ring, Pink Ring, Pink and Purple, Three Rings, Rings in a Ring | `cones-1` `[3 0]` `[4 0]` `[2 1]` `[7 2]` `[9 3]` `[5 3]` `[8 1]` `[3 2]` |
| `[0 3]`–`[7 3]` | Sweeping Line, Green Sweep, Half Sweep, Growing Line, Bend, Colour Bars, Ember Lines, Flip | `sheets-1` `[0 0]` `[4 0]` `[4 1]` `[6 1]` `[7 1]` `[0 2]` `[1 2]` `[4 3]` |

Its vibes: Shapes (HIT row 1's first four, ACCENT Square and Triangle, FLASH Bullseye), Lines (HIT Sweeping Line, Green Sweep, Half Sweep and Flip, ACCENT Bend, FLASH Ember Lines) and Rings (HIT row 2's first four, ACCENT Three Rings, FLASH Rings in a Ring). Its effects grid is a subset of the example effects, off, beside the Master at `[0 3]` (`laser-show.quickfx-import/default-effects`, `effects/SOURCES.md`).
