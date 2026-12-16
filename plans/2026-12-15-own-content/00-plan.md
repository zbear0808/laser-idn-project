# Own content: SVG logos, more fonts, and a frame editor

**Status:** In progress (P0 660dc232; P1 8484f3cc–00f0f523; P2 f6e65f93–6f8238be; P3 Future)   **Last verified against:** 03659721
**Depends on:** none   **Supersedes:** none   **Related findings:** beyond-gaps BG-6; alpha-readiness 04 F9 (`plans/2026-12-13-alpha-readiness-review/04-missing-features.md:63-65`); halve-review Q04-9 (`plans/2026-12-12-halve-review/04-pure-domain.md:113`, open, its ★ deletes the Text preset)

Tier 2: P2 adds a saved param (`:font`) to a Text item and changes what its saved `:text` holds (planning guide, saved files). P1 changes no saved format. The contract is [`01-contract.md`](01-contract.md). Paths are under `src/laser_show/` unless they start with `test/`, `resources/`, `test-resources/`, `scripts/` or `plans/`. NEW marks anything that doesn't exist yet.

## Start here

**Answered (owner, 2026-12-15):** "let's implement each of these": every ★ is taken, so Text stays (halve-review Q04-9's ★ isn't taken here). Build P0–P2; P3 stays Future. Lane: `own-content/p0-p2`, worktree `../laser-idn-worktrees/own-content-p0p2`.

**Built on `own-content/p0-p2`** (as built: [`as-built-p0-p2.md`](as-built-p0-p2.md)):
- P0: `660dc232` (the Hershey acknowledgements in `THIRD-PARTY-NOTICES.md`).
- P1: `8484f3cc` (the Text golden), `c6d05f68` (`draw` moves to `animation/strokes.clj`), `af1f2d97` and `affec863` (`animation/svg.clj`, `svg_path.clj`), `993ae23e` (read-file, the chooser, the notes warning), `00f0f523` (the cue browser, the drop, the button).
- P2: `f6e65f93` (`scripts/stroke_fonts.clj`, the four font namespaces, `animation/fonts.clj`, CC0 and the notices), `966b92ce` (the Font choice, `typed-text`, folding at draw time), `3c0e105a` (deslop); the content review's fixes `6d705db9` (the box edits the typed text), `eea56846` (NewStroke decoded at load), `6f8238be` (a long text cut before caching).

**Next is** the integrator's merge and gate (the lane ran focused tests only). P3 stays Future (Q5).

The owner asked (2026-12-15) what BEYOND can do that this app can't. One answer is making your own content: you can't bring in a logo, the Text preset has one font that drops accents and every non-Latin letter, and there's no way to draw or fix a frame by hand.

The plan in one paragraph: **an imported SVG becomes an ILDA file in the store the app already has.** The import converts the logo to points once, off the show clock, and adds an ILDA clip that plays it. Save, Open, cue files, the cue browser, ILDA export and the preview already handle that clip, so the show file doesn't change. A second font, NewStroke (CC0), gives Text accents, Greek and Cyrillic. A frame editor comes later, and it edits the same stored frames.

Phases. Each ships alone.
- **P0** (Tier 0, docs): give the Hershey font the acknowledgement its terms require in `THIRD-PARTY-NOTICES.md`.
- **P1** SVG import: "Import ILDA or SVG…" in the ILDA tab, and `.svg` files in the cue browser, dragged onto a cell (Q1, Q2, Q3).
- **P2** Fonts: a Font choice on Text, with NewStroke, Simplex and two more Hershey faces. The saved text keeps what you typed (Q4).
- **P3** Frame editor: **Future** (design only, Q5). §4 P3 gives the smallest useful one.

Read first: `animation/ilda.clj`, `state/ilda_files.clj`, `animation/text.clj`, then §1.

**Work in flight.** P1 drops an SVG onto a cell through the existing `:grid/ilda-dropped` (`events/handlers/grid.clj:184`), so when grid-addressing (`plans/2026-12-13-grid-addressing`) moves cells to ids, this follows it with no extra change. No new saved reference to a cue is added. file-format-versions (`plans/2026-12-13-file-format-versions`, P1 not built): P1 changes no saved file, and P2's `:font` is a key a build before it can ignore (contract §3). scanner-tuning (BG-1, `plans/2026-12-15-scanner-tuning`) would add corner dwell on output. Imported logos would gain it with no change here, as Text would.

**Is the gap reproducible today?** Only outside the app: convert the SVG to `.ild` in another tool, then import it. Text can't draw accents or Greek or Cyrillic at all, and the fold runs when you type (`events/handlers/chain/params.clj:184`), so what you typed is lost.

### What BEYOND does (proj-beyond-fb, read-only)

- Its main window's menus (`_temp/calib/dfm58/TMAINFORM.dfm`, printed by `_temp/features/dfm_captions.py`) have "Import laser frame/animation into cue…", "Simple Frame editor…", "Advanced Frame editor…", "Text editor…" and "Picture Tracer…".
- The advanced frame editor (`_temp/calib/dfm58/TSGMAINFORM.dfm`) has point editing (add, delete, move, recolour, mark blanked), transforms (rotate, flip, resize, 3D wraps), blanking tools ("Rebuild blanking path", "Optimize blanking jumps"), point filters, snap and grid, a background picture to trace over, and multi-frame tools (morph, duplicate, reverse). It imports vector art only as Windows metafiles: `*.emf;*.wmf` (`TSGMAINFORM.dfm:630`). The tracer reads bitmaps (`TLXTRACEIMGFORM.dfm:142`).
- Text uses stroke fonts stored in the cue, and falls back to an installed Windows font for a missing character (`beyond58/docs/cue-image-bodies.md:136-155`).
- The BEYOND converter plan proposed a `{:type :frames}` item with packed points (`int16 x, y; u8 r, g, b`) inline in the show (`beyond58/docs/laser-idn-conversion-plan.md:18`, `:61-64`, `:109`). §9 says why this plan uses the ILDA store instead. ILDA format 5 is the same packing.

This plan reads SVG rather than EMF, because every current vector editor (Illustrator, Inkscape, Affinity, Figma) writes it.

## 1. Current behaviour (file:line)

**How ILDA content is stored and played.**
- The `:ilda` preset (`animation/presets.clj:101-112`) has one param that names a file, `:file {:sha :name :frames}` (type `:ilda-file`), plus `:playback`, `:timing`, `:fps` and `:beats`. Its generator is `ilda/ilda-frame` (`animation/ilda.clj:423-434`). The generator reads the store and returns `[]` when the file isn't there, so a missing file goes dark and nothing throws.
- The store (`animation/ilda_store.clj`) is a session atom of files by the SHA-256 of their bytes (`sha-256` `:21`, `put!` `:27`, `entry` `:41`, `bytes-of` `:47`). It decodes frames lazily under a 1,000,000-point budget (`decoded-point-budget` `:13`, `remember!` `:71`). The same bytes always get the same sha, so undo and paste always find a file.
- Reading a file: `ilda-files/read-file` (`state/ilda_files.clj:82-94`) refuses a file over 64 MiB (`max-bytes` `:18`). Then `imported` (`:36-43`) calls `admit!` (`:26-34`), which runs `ilda/index` (`ilda.clj:101-132`) and `store/put!`, and returns `{:file {:sha :name :frames} :projector :skipped-projectors}`, or `{:error text}` (`ilda/refusal-text` `ilda.clj:444-455`).
- Import events (`events/handlers/ilda.clj`): `:ilda/import` (`:15-22`) opens a chooser with the filter `[{:description "ILDA files (.ild)" :extensions ["*.ild" "*.ILD"]}]`. `:ilda/chosen` (`:24-29`) returns the `:ilda/read` effect (`events/core.clj:608-619`, registered `:861`). That effect runs `read-file` on the pool through `async/submit!` (`events/effects/async.clj:61`). `:ilda/imported` (`:42-48`) shows the error, or dispatches the bank's add event with `{:item-id :ilda :params (ilda/clip-params file)}` (`ilda.clj:408-411`). It adds a warning when the file has other projectors' frames.
- The bank (`views/components/preset_bank.clj`): the ILDA tab's header has "Import ILDA file…" (id `ilda-import`) and the two test patterns (`ilda-header-buttons` `:32-47`), plus one button per file in use (`ilda-file-items` `:22-30`, `subs/ilda-files-in-use` `subs.clj:135-140`). The clip's editor shows the file as a label, "GHOST.ild · 916 frames" (`param-ilda-file` `views/components/parameter_controls.clj:414-419`, `ilda/file-text` `ilda.clj:457-466`). A cell names the clip after its file (`presets/item-label` `presets.clj:185-193`).

**Is the .ild in the project zip, or a path?** The bytes. `persistent/referenced-ilda` (`state/persistent.clj:375-378`, through `ilda/files-in` `ilda.clj:468-474`) finds every file a clip plays. `write-project!` (`:453-489`) writes each one as the zip member `ilda/<sha>.ild` (`ilda-files/zip-member` `ilda_files.clj:118-121`). It refuses to save a clip whose bytes this session hasn't read (`save-problem` `:424-434`). `read-project-and-ilda` (`:386-399`) reads each member back and checks its hash (`read-members` `ilda_files.clj:123-137`), and `open-project` (`:408-422`) admits them. Pinned by `persistent-test/ilda-show-round-trip-test` (`test/laser_show/state/persistent_test.clj:1018`) and `tampered-or-missing-ilda-member-refuses-open-test` (`:1066`).

**Cue files and the browser** (`plans/2026-12-13-cue-browser/00-plan.md` P2–P3, built). `cue-file/write!` (`state/cue_file.clj:136-163`) writes `<cue>.edn`, with each `.ild` the cue plays beside it (`place-ilda!` `:118-125`). A file whose name doesn't end in `.ild` gets `.ild` added (`ilda-stem` `:45-48`). `read-file` (`:181-199`) reads each `.ild` back through `ilda-files/read-file` and checks its sha (`read-ilda` `:165-174`). `list-folder` (`:218-235`) lists folders, cues, `.ild` and `.zip` files (`kind-of` `:201-209`). The browser drags `:cue`, `:ilda` and `:example-cue` rows (`views/components/cue_browser.clj:79`, `file-payload?` `views/components/drag_drop_cell.clj:44-53`). A drop on a cell is `:grid/drop-file` (`events/handlers/grid.clj:172-182`, dispatched `views/components/grid_cell.clj:68`). For `:ilda` it dispatches `:ilda/chosen` with `:then :grid/ilda-dropped` (`grid.clj:184-189`, undo label "Load ILDA File" `events/handlers/history.clj:214`, show-locked `events/show_lock.clj:19`).

**Vector import:** none. `fxsvgimage` (BSD-3-Clause, `THIRD-PARTY-NOTICES.md`) arrives through `cljfx-svg` (`deps.edn:26`). The toolbar uses it for one icon (`views/toolbar.clj:16`, `:258`). It builds JavaFX nodes, not points.

**Text.** `text/text-frame` (`animation/text.clj:194-201`) draws `:text` in one font, `fonts.hershey-simplex` (`animation/fonts/hershey_simplex.clj`, 95 printable ASCII glyphs `:13`, `cap-height` 21 `:8`).
- `fold-text` (`text.clj:48-63`) decomposes the string (NFD), keeps the code points the font has (`in-font?` `:45`), maps a few others (`folds` `:36-43`: quotes, dashes, ß → ss, æ → ae…) and drops the rest. So "Café" draws "Cafe", and "Москва" draws nothing.
- The fold also runs when you edit: `params/param-value` (`events/handlers/chain/params.clj:177-185`) folds a Text item's text before `handle-update-param` (`:107`, reached from `:cue-chain/update-preset-param` `events/handlers/cue_chain.clj:85-88`, `:166`) saves it. What you typed is lost.
- `shown-text` (`text.clj:160-165`) is the one reader for the text box (`param-text` `parameter_controls.clj:421-430`) and the cell label (`presets.clj:193`).
- `draw` (`text.clj:105-151`, private) turns strokes (double arrays) into points. Each stroke starts with a blanked point, and each segment gets `ceil(length / spacing)` steps, clipped to a window.
- Tests: `test/laser_show/animation/text_test.clj` (`fold-text-test` `:31`, `characters-past-the-font-never-throw-test` `:98`) and `test/laser_show/animation/fonts/hershey_simplex_test.clj`.

**Licences.** `THIRD-PARTY-NOTICES.md` lists libraries and the ILDA test files, but not the Hershey font. The font's terms say its acknowledgements "must be distributed with the font data" (`hershey-fonts.notes`, github.com/kamalmostafa/hershey-fonts). Today they're only in the namespace docstring (`hershey_simplex.clj:1-6`). `licenses/` has no CC0 text.

**Frame editing:** none. The drawn editors share `interactive-canvas` (`views/components/visual_editors/canvas_interaction.clj:393`, `docs/VISUAL_EDITORS.md`).

## 2. Root cause

All content comes from code (presets) or from a finished `.ild`. Nothing turns a drawing into points. Text has one ASCII font, and its fold runs when you type, so even a better font couldn't get your accents back. The store is ready for content you make: it's content-addressed, it's saved in the zip, and it travels with cue files. What's missing is something that writes into it.

## 3. Reuse / extend

| Existing thing (file:line) | How it's reused |
|---|---|
| `ilda/encode` (`ilda.clj:332-346`), format 5 | An imported SVG frame becomes `.ild` bytes: int16 x and y, 8-bit RGB. |
| `ilda-files/admit!` (`ilda_files.clj:26`), `ilda-store/put!` (`ilda_store.clj:27`) | Those bytes go into the store under their sha, as an imported `.ild` does. |
| The `:ilda` preset and `ilda-frame` (`presets.clj:101`, `ilda.clj:423`) | It plays the logo. Loop, once, bounce, fps and beats come free. |
| `:ilda/import`, `:ilda/chosen`, `:ilda/read`, `:ilda/imported` (`handlers/ilda.clj:15-48`, `core.clj:608`) | Same flow: the chooser offers `.svg` too, and `read-file` sends it to the converter. No new event or effect. |
| Zip, open and save (`persistent.clj:375-489`), cue files (`cue_file.clj:118-199`) | Unchanged. An SVG clip is an ILDA clip. |
| `:grid/drop-file` `:ilda` branch (`grid.clj:179-181`) | A dragged `.svg` takes the same branch. |
| `text/draw` (`text.clj:105`) | Moves to NEW `animation/strokes.clj` so the SVG import draws its runs exactly as text draws strokes. |
| `fonts.hershey-simplex/glyphs` shape `{:advance :strokes}` (`hershey_simplex.clj:13`) | Every new font uses the same shape. |
| `:choice` params (`presets.clj:106`) | The Font control. |
| `java.awt.geom` (`Path2D`, `AffineTransform`, `FlatteningPathIterator`) and `javax.xml.parsers`, in the JDK | Paths, transforms, curve flattening and XML, with no new dependency (Q2). The shipped runtime has `java.desktop`: the app already calls `java.awt.Desktop` (`events/core.clj:58`). |

## 4. Changes per namespace

### P0: notices (Tier 0)
- `THIRD-PARTY-NOTICES.md` § Bundled files: a row for `src/laser_show/animation/fonts/hershey_simplex.clj`, with the two acknowledgements word for word (Dr. A. V. Hershey, U. S. National Bureau of Standards; James Hurt, Cognition, Inc.), the source (kamalmostafa/hershey-fonts `futural.jhf`), and its terms (any use, any format except NTIS's).

### P1: SVG import (Q1 ★a, Q2 ★a, Q3 ★a)
- `laser-show.animation.strokes` (NEW, pure): `draw [strokes scale dx lo hi spacing rgb]`, moved unchanged from `text.clj:105` (rule 12: a move, one caller). Also `point-count [strokes spacing]`: the number of points `draw` makes with no window. The SVG budget search uses it.
- `laser-show.animation.text` (existing): calls `strokes/draw`. No change in behaviour, and the golden `text-test/frames-golden-test` is recorded before the move (§8).
- `laser-show.animation.svg-path` (NEW, pure): reads path data (SVG 1.1 §8.3, all of `M L H V C S Q T A Z`, absolute and relative, with packed flags and numbers like `1.5.5`), `transform` lists (§7.6: `matrix translate scale rotate skewX skewY`), and lengths with units. It builds `java.awt.geom.Path2D$Double`. An arc becomes Béziers by the endpoint-to-centre conversion (SVG 1.1 Appendix F.6.5–F.6.6). Fns: `path [d]` → `{:path Path2D :error? bool}`, `transform [s]` → `AffineTransform` or nil, `length [s]` → double or nil.
- `laser-show.animation.svg` (NEW, pure): `frame-of [^bytes data]` → `{:frame [LaserPoint …] :notes […]}`, or it throws `ex-info {:reason …}`. `refusal-text [file-name ex-data]` and `notes-text [file-name notes]` give the notice sentences. Constants: `max-bytes` (4 MiB), `point-budget` (1,000), `fit-width` (1.9, the same as `text/max-width` `text.clj:32`), `spacing` (0.02, Text's default Detail), `flatness` (0.001). The subset it reads, the colour rules, the fit, the budget and the refusals are in `01-contract.md` §1. The XML parser never fetches anything: DTDs and external entities are off, and secure processing is on (contract §1.6).
- `laser-show.state.ilda-files` (existing): `read-file` (`:82`) sends a path whose name ends in `.svg` (any case) to NEW `svg-imported [file-name data]`. That checks `svg/max-bytes`, runs `svg/frame-of`, encodes `[frame]` with `{:format 5 :name <stem>}`, and `admit!`s the bytes under the SVG's own name ("club.svg"). It returns `read-file`'s map plus `:notes`. A refusal is `{:error (svg/refusal-text …)}`. The namespace docstring names the SVG path.
- `laser-show.events.handlers.ilda` (existing): `handle-import` (`:15`) titles the chooser "Import an ILDA or SVG file", with the filter `{:description "ILDA or SVG files (.ild, .svg)" :extensions ["*.ild" "*.ILD" "*.svg" "*.SVG"]}`. `handle-imported` (`:42`) adds a `:warning` notice from `:notes` when there are any (contract §1.7).
- `laser-show.views.components.preset-bank` (existing): the import button's text becomes "Import ILDA or SVG…" (same id).
- `laser-show.state.cue-file` (existing): `kind-of` (`:201`) lists `.svg` as `:svg`.
- `laser-show.views.components.drag-drop-cell` (existing): `file-payload?` (`:44`) accepts `:svg`. `laser-show.views.components.cue-browser` (existing): `:svg` rows are draggable (`:79`) and get a glyph (`glyph` `:46`).
- `laser-show.events.handlers.grid` (existing): `handle-grid-drop-file` (`:172`) sends `:svg` down the `:ilda` branch.
- `test-resources/svg/` (NEW): fixtures, §8.

### P2: fonts (Q4 ★b)
- `scripts/stroke_fonts.clj` (NEW): writes a font namespace once, from NewStroke's CC0 sources (`font.lib`, `symbol.lib`, `charlist.txt` in `newstroke-font.tgz`, vovanium.ru/sledy/newstroke). It composes accented letters by `charlist.txt`'s rules (`fontconv.awk`, same archive). It also reads Hershey `.jhf` files. It never reads KiCad's `newstroke_font.cpp`, which carries a GPL header. Committed with its output, so the data can be made again.
- `laser-show.animation.fonts.newstroke` (NEW, generated): `cap-height`, `glyphs` (char → `{:advance :strokes}`). A probe of `newstroke-font.tgz` (dated 2015-11-18, run 2026-12-15 in `/tmp`) counted 2,529 glyphs: Basic Latin, Latin-1, Latin Extended A, B and Additional (so Vietnamese too), IPA, Greek and Greek Extended, Cyrillic and Cyrillic Supplement, punctuation, arrows and maths. It has no Hebrew, Arabic, Indic or CJK. About 82 KB of Hershey-style encoded strings, split by Unicode block so no method passes the JVM's 64 KB limit, and decoded once into a `delay`.
- `laser-show.animation.fonts.hershey-script`, `fonts.hershey-duplex` (NEW, generated from `scripts.jhf` and `futuram.jhf`, printable ASCII).
- `laser-show.animation.fonts` (NEW, pure): `fonts` `{:newstroke {:name "NewStroke" :font ns-data} :simplex … :script … :duplex …}`, `default-font` `:newstroke`, and `font-of [id]`, which gives the default for any id it doesn't know (so a bad `:font` from a file can't throw).
- `laser-show.animation.text` (existing):
  - `fold-text [s n font]`: per character, keep it if the font has it (after NFC). Else decompose it and keep its base letter. Else `folds`. Else drop it.
  - NEW `typed-text [s n]`: s cut to n code points, never splitting a pair, with tabs and newlines as spaces. nil for a non-string.
  - `layout [font text size letter-spacing]`: unit = size / the font's cap height.
  - `shown-text [raw font-id]`. Cache keys gain the font id.
  - `text-frame` reads `:font` through `fonts/font-of`.
- `laser-show.animation.presets` (existing): `preset-text` (`:118`) gains `{:key :font :label "Font" :type :choice :choices [:newstroke :simplex :script :duplex] :labels {…} :default :newstroke}`. `item-label` (`:185`) passes the font.
- `laser-show.events.handlers.chain.params` (existing): `param-value` (`:177`) keeps the typed text (`text/typed-text`) rather than folding it. The docstrings of `handle-update-param` (`:108-110`) and `param-value` change with it.
- `laser-show.views.components.parameter-controls` (existing): `param-text` (`:421`) gets the item's `:font` from `preset-param-rows` (`:485`) and `param-controls-list` (`:505`) through a NEW prop, `:current-params`. The box shows what the chosen font draws.
- `THIRD-PARTY-NOTICES.md`, `licenses/CC0-1.0.txt` (NEW): NewStroke (CC0-1.0, Vladimir Uryvaev). Script and Duplex go on P0's Hershey row.

### P3: frame editor (Future, design only, Q5)
The smallest useful one: **one frame, fixed by hand, saved as a new file.**
- Open it from an ILDA clip's File row ("Edit frames…"), or from the ILDA tab ("New drawing", an empty frame). It's a dialog with a square `interactive-canvas`. It shows lit segments in their colour and blank moves dashed, with frame n of N and arrows for an animation.
- Tools:
  - Click to select a point, Shift-click to add one, drag a box to select several.
  - Drag to move. Delete removes.
  - Draw: each click adds a lit point after the selection. Alt-click adds a blank move. Esc ends the stroke.
  - Recolour the selection from a colour picker.
  - B toggles lit or blank on the segments into the selection.
  - Shortcut-Z undoes inside the dialog.
- Apply encodes the frames (`ilda/encode` format 5), admits them, and sets the clip's `:file` to the new `{:sha :name "club (edited).ild" :frames n}`. That's one undo step ("Edit Frames"). The old bytes stay in the store, so undo brings the old frames back. The saved format doesn't change.
- Left out: 3D, morphs, tracing a background, snap and grid, shape tools, re-optimising blanking (BG-1's job, `plans/2026-12-15-scanner-tuning`).
- It would need NEW `views/dialogs/frame_editor.clj`, NEW `events/handlers/frame_editor.clj` (`:frame-editor/open`, `…/apply`), UI state `[:ui :dialogs :frame-editor]` (the working frames), and a TestFX test per tool. That's about the size of the keyframe editor (*unverified estimate*).

## 5. State placement

| Key / path | Lives in | Written by | Undo/dirty? |
|---|---|---|---|
| ILDA store entry for an imported SVG (`ilda_store.clj:19` `files`) | runtime atom (session) | `ilda-files/admit!` inside the `:ilda/read` effect's pool task (`core.clj:608`) | no (content-addressed: undo never needs to remove one) |
| `[:chains :cue-chains [col row] :items i :params :file]`, `[:chains :shows …]` clips (unchanged shape: `{:sha :name "club.svg" :frames 1}`) | document | the bank's add event via `:ilda/imported` (`handlers/ilda.clj:47`), or `:grid/ilda-dropped` (`grid.clj:184`) | yes, one step (as today) |
| Text item `:params :font` (NEW) | document | `:cue-chain/update-preset-param` → `params/handle-update-param` (`params.clj:107`); the timeline clip editor's param event, likewise | yes |
| Text item `:params :text` (now what you typed) | document | the same handler; `param-value` (`params.clj:177`) keeps it | yes |
| P3 `[:ui :dialogs :frame-editor]` (Future) | UI state | `events/handlers/frame_editor.clj` (NEW) | no, until Apply |

No new async request id is needed: `:ilda/imported` carries its `:then` (the bank's event or `h/for-document` for a drop, `grid.clj:181`), as it does today.

## 6. Events and effects

| Event / effect key | Exists? | Dispatched from (file:line) | Pure? |
|---|---|---|---|
| `:ilda/import` | yes (`handlers/ilda.clj:15`) | bank button (`preset_bank.clj:39`) | yes; chooser filter changes |
| `:ilda/chosen` | yes (`:24`) | chooser result; `:grid/drop-file` (`grid.clj:180`) | yes |
| `:ilda/read` effect | yes (`core.clj:608`, `:861`) | `:ilda/chosen` | effect on the pool; `read-file` now converts `.svg` |
| `:ilda/imported` | yes (`:42`) | `:ilda/read`'s result | yes; adds the `:notes` warning |
| `:grid/drop-file` | yes (`grid.clj:172`) | `grid_cell.clj:68` | yes; `:svg` kind |
| `:cue-chain/update-preset-param` | yes (`cue_chain.clj:166`) | the Font choice and text box (`parameter_controls.clj`) | yes |
| `:frame-editor/open`, `:frame-editor/apply` | NEW (P3, Future) | the clip's File row; the ILDA tab | yes; Apply returns the existing `:ilda/read`-style pool effect, which encodes and admits |

No new effect key in P1 or P2.

## 7. Data examples and invariants

Full tables are in `01-contract.md`. In short:

```clojure
;; P1: importing club.svg (a black wordmark and a red ring, one <text> element)
(ilda-files/read-file "/Users/me/Logos/club.svg")
;; => {:file {:sha "9f2c…" :name "club.svg" :frames 1}
;;     :projector 0 :skipped-projectors #{}
;;     :notes [{:note :not-drawn :element "text" :count 1}
;;             {:note :dark-drawn-white :count 4}]}
;; The clip added, and saved as it is today (zip member ilda/9f2c….ild):
{:type :preset :preset-id :ilda :params {:file {:sha "9f2c…" :name "club.svg" :frames 1}}}
;; Notice (warning): "club.svg: 1 text element isn't drawn (convert text to paths in your
;; drawing app). Black parts are drawn white: black is no light on a laser."

;; P2: a Text item
{:type :preset :preset-id :text :params {:text "Café Москва" :font :newstroke}}
;; draws "Café Москва"; with :font :simplex it draws "Cafe " (Cyrillic dropped)
```

| SVG input | Frame |
|---|---|
| `viewBox="0 0 100 50"`, `<rect width="100" height="50" stroke="#f00" fill="none"/>` | one closed red run, corners (−0.95, 0.475) (0.95, 0.475) (0.95, −0.475) (−0.95, −0.475); 2 + 95 + 48 + 95 + 48 = 288 points |
| `<g transform="translate(10,0) scale(2)"><line x2="5" stroke="blue"/></g>` | (−0.95, 0) → (0.95, 0), blue |
| `<circle r="10"/>` (no fill set: SVG's default fill is black) | a white circle of radius 0.95 (Q3 ★a) |
| only `<text>` and `<image>` | refused: "club.svg draws nothing this app can read: 1 text element and 1 image aren't drawn." |
| 3,000 tiny circles | ≤ 1,000 points: the spacing widens, then the outlines are simplified, then the smallest shapes are left out, with a note saying how many |

Invariants (the tests):
- Every point is finite, with |x| and |y| ≤ 0.95 and colours in 0..1. A blanked point is black.
- An import's frame has at most `svg/point-budget` points, and at least 2.
- The same bytes give the same `.ild` bytes, and so the same sha.
- The show clock never parses or converts. The render only reads the store (`ilda-frame` `ilda.clj:423`), so a bad file goes dark at import, never on stage.
- The import reads only the chosen file: no DTD, entity, `href` or URL is ever fetched.
- A refusal adds no clip and changes nothing in the show.
- P2: `fold-text` never returns a character outside the font, and `text-frame` never throws for any `:font` value (unknown ids read as NewStroke).

## 8. Tests (named test vars + fixtures)

Pins before any change: `persistent-test/ilda-show-round-trip-test` (`persistent_test.clj:1018`) and `cue-file-test/round-trip-test` (`cue_file_test.clj:31`) stay green, unchanged. NEW `text-test/frames-golden-test` (still and scroll frames of 4 param maps, Simplex) is committed before P1 moves `draw`.

**P1.** Fixtures in `test-resources/svg/` (NEW, hand-written): `rect.svg`, `paths.svg` (every command, absolute and relative), `arcs.svg`, `groups.svg` (nested transforms, `<use>`), `styles.svg` (a `<style>` class, a style attribute, an inherited attribute), `illustrator-doctype.svg` (DOCTYPE with an internal entity), `xxe.svg` (an external entity naming a temp file), `laughs.svg` (nested entity expansion), `deep.svg` (300 nested `<g>`), `bad-numbers.svg` (`1e999`, `NaN`), `text-only.svg`, `not-svg.svg`.
- `svg-path-test/commands-test`, `arc-endpoint-to-centre-test`, `bad-path-data-stops-at-the-error-test`, `transform-list-test`
- `svg-test/rect-is-one-closed-run-test`, `fit-centres-and-flips-y-test`, `colour-precedence-test`, `dark-draws-white-test`, `hidden-and-defs-are-not-drawn-test`, `use-follows-same-document-refs-test` (a cycle stops), `not-drawn-elements-are-counted-test`, `non-finite-shapes-are-skipped-test`, `doctype-with-internal-entity-reads-test`, `external-entities-are-never-read-test` (the temp file's text is in no output), `entity-expansion-is-refused-test`, `deep-nesting-is-refused-test`, `same-bytes-same-frame-test`
- `svg-test/budget-property-test`: seeded random shapes, `SVG_FUZZ_SEED` and `SVG_FUZZ_SEEDS` as AGENTS.md § Testing says. Each result is ≤ budget, finite and inside ±0.95.
- `strokes-test/point-count-matches-draw-test`
- `ilda-handlers-test/read-svg-file-admits-an-ild-test`, `svg-refusals-test`, `svg-notes-make-a-warning-test`, `import-opens-a-chooser-for-ild-and-svg-files-test` (changed from `import-opens-a-chooser-for-ild-files-test` `ilda_handlers_test.clj:30`)
- `persistent-test/svg-clip-round-trips-test`: import, save, open, same frame
- `cue-file-test/svg-clip-cue-round-trip-test` (writes `club.svg.ild`), `list-folder-lists-svg-test`
- `grid-handlers-test/svg-drop-loads-a-clip-test`
- UI, headless: `preset-param-editor-test/ilda-import-test` (changed: the filter, `preset_param_editor_test.clj:98`), NEW `preset-param-editor-test/svg-import-test` ("club.svg · 1 frame" on `#ilda-file-label`), NEW `^:os-specific cue-browser-test/drag-svg-onto-cell-test`
- A frame contact sheet of `rect.svg`, `paths.svg` and a Text cue, before and after (AGENTS.md § Testing, Frames).

**P2.**
- `fonts-test/every-font-has-printable-ascii-test`, `strokes-are-finite-test`, `capitals-are-cap-height-tall-test` (this generalises `hershey_simplex_test.clj`, which goes)
- `fonts-test/newstroke-covers-latin-greek-cyrillic-test`: U+00C0–00FF letters, U+0100–017F, U+0391–03C9, U+0410–044F
- `fonts-test/unknown-font-reads-as-default-test`
- `text-test/fold-text-test` (changed: per font), `accents-draw-in-newstroke-test`, `typed-text-test`, `characters-past-the-font-never-throw-test` (changed: every font), `frames-golden-test` (Simplex rows unchanged; NewStroke rows added)
- `chain-params-handlers-test/text-keeps-what-was-typed-test`
- `registry-property-test` (`test/laser_show/animation/registry_property_test.clj:63`) adds `:font` to the Text preset's random params
- UI: `preset-param-editor-test/text-preset-edit-test` (changed: types "Café", sees "Café" with NewStroke and "Cafe" after picking Simplex)
- A contact sheet of each font.

## 9. Out of scope / alternatives considered

- **A `{:type :frames}` item with points inline in `content.edn`** (the BEYOND converter's proposal). Rejected: every point would sit in the document, undo history and each save, where the converter's own patch needed a compact writer for a 9 MB save (23.4 s before it, `laser-idn-conversion-plan.md:110`). The store already keeps points out of the document, by hash. **For the converter:** its stored frames can be `.ild` files in this store (format 5 is its int16 and u8 packing). Its `:end :hold` has no counterpart: `:once` goes dark at the end (`ilda.clj:361-375`).
- **A live "Vector" preset that keeps the SVG** (Q1 b). It would allow Detail and colour changes after import, but needs a second kind of zip member, cue-file sidecar, save check and store. Re-importing gives the same result.
- **JSVG or Batik** (Q2 b, c). Notes on each are in Q2.
- **fxsvgimage** (already shipped). It builds JavaFX nodes, which aren't allowed in a pure directory, and it can't flatten curves into points.
- **Fills drawn as hatching.** Out: it's dense, bright, slow to scan, and over any point budget. A filled shape draws its outline.
- **SVG text, images, filters, masks, clip paths, gradients as gradients, `.svgz`, nested `viewBox` scaling.** Out. The notice says what wasn't drawn.
- **DXF, EMF and AI import, and bitmap tracing** (BEYOND's metafile import and Picture Tracer): Future. Inkscape converts them to SVG.
- **Text from the computer's own fonts** (`java.awt.Font` outlines, which also shape Arabic and CJK), baked to an `.ild` like a logo. Every script, but letters are hollow outlines drawn twice, and a show drawn on another machine looks different. Future.
- **CJK, Arabic, Hebrew, Indic.** Out. Arabic and Indic scripts need shaping that a glyph-per-character stroke font can't do. The Hershey-style CJK data (github.com/LingDong-/chinese-hershey-font) is derived from Source Han Sans and others, and states no licence for the data.
- **Replace or refactor (rule 12):** refactor in place. `text/draw` moves to `strokes.clj`: one caller, pinned first by the golden. The import path is extended: `read-file` has one caller for the user's files (`core.clj:615`), plus `cue_file.clj:169`. `hershey_simplex_test` is generalised into `fonts-test` in the same phase.

## 10. Lanes and merge order (optional)

| Lane | Branch | Owns (files, interfaces) | Focused tests | Merges after |
|---|---|---|---|---|
| P0 | `own-content/p0` | `THIRD-PARTY-NOTICES.md` | `docs-test` | any time |
| P1 | `own-content/p1` | `animation/strokes.clj`, `svg.clj`, `svg_path.clj`, the `.svg` branch of `ilda_files.clj`, `handlers/ilda.clj`, `preset_bank.clj`, `cue_file.clj` `kind-of`, `drag_drop_cell.clj`, `cue_browser.clj`, `grid.clj` drop | §8 P1 namespaces | P0 |
| P2 | `own-content/p2` | `animation/fonts*`, `text.clj` (after P1's `draw` move), `presets.clj` Text, `params.clj`, `parameter_controls.clj` text, `scripts/stroke_fonts.clj`, `licenses/CC0-1.0.txt` | §8 P2 namespaces | P1's first commit (the move); can merge before P1's last |

## 11. Questions for the owner

**Q1. Where an imported logo lives.** After import, is the logo stored as points (an ILDA file inside the show), or as the SVG itself?
- *a* ★ **Points, in the ILDA store.** It's converted once and played by the ILDA preset. Save, Open, cue files, the browser and ILDA export work with no change, and the show file doesn't change. The cost is that detail and point count are fixed at import, so to change them you import again. Colour, size and position change with effects as usual.
- *b* A new Vector preset keeps the `.svg` in the zip and draws it live, with Detail and Colour controls. It needs a second kind of zip member, cue-file sidecar and save check (about 40 % more work, *unverified estimate*), and a build before it would drop the SVG on save.
- *c* The converter plan's `{:type :frames}` item, with points inside `content.edn`. Big saves, and undo holds every point.

★ a: it ships the logo-on-a-cell with the least new code, and P3's editor edits the same stored frames. Blocks P1.

**Q2. What reads the SVG.** New dependencies need your yes (AGENTS.md).
- *a* ★ **Our own reader on the JDK:** `javax.xml` and `java.awt.geom`, already in the shipped runtime. No new dependency or notice. About 550 lines over `svg` and `svg-path`, plus tests (*unverified estimate*), covering contract §1's subset: paths, basic shapes, transforms, `<use>`, simple `<style>` rules. Not covered: text, filters, masks, full CSS.
- *b* **JSVG** (MIT, © Jannis Weis, github.com/weisJ/jsvg): one jar, no runtime dependencies, fuller CSS. Its `computeShape` merges everything into one filled area. That loses each shape's colour and turns a stroke into its two edges. So we'd implement its renderer `Output` interface to collect shapes, which ties us to its internals. It needs a notices row.
- *c* **Apache Batik** (Apache-2.0): complete SVG 1.1, including CSS and text as outlines. About a dozen jars and several MB, with notices rows.

★ a: logo exports use the subset a reads, and it adds nothing to ship or license. Blocks P1.

**Q3. A black logo.** Black is no light on a laser, and most logos are black on white.
- *a* ★ **Anything darker than 20 % draws white, and the notice says so.** Other colours are kept.
- *b* Keep the file's colours exactly: a black logo imports dark, and you recolour it with an effect.
- *c* Always import white, ignoring the file's colours.

★ a: the logo shows on the first try, and colour logos keep their colours. Blocks P1.

**Q4. Fonts for Text.**
- *a* **Replace Simplex with NewStroke.** One font gains accents, Greek and Cyrillic. There's no Font control and no new saved param, and existing Text cues look slightly different.
- *b* ★ **A Font choice:** NewStroke (the default for new Text items: accents, Greek, Cyrillic), Simplex (today's), and Hershey Script and Duplex (ASCII only, for show text). There's one new saved param, `:font`, which a build before it ignores (contract §3). Simplex keeps the Hershey terms. NewStroke is CC0.
- *c* Only NewStroke and Simplex.

★ b: you asked for more fonts, and the choice row costs the same for two fonts or four. Both Hershey faces share Simplex's terms and converter. Blocks P2. If you take halve-review Q04-9's ★ (delete Text), P2 goes.

**Q5. The frame editor.** This decides when §4 P3 gets built.
- *a* ★ **Future:** build it after P1 and P2 ship and you've imported real logos. Its first job is fixing imports: deleting a stray box, recolouring, re-blanking.
- *b* Build the smallest one now (§4 P3: one frame, select, move, delete, draw, recolour and blank, applied as a new file). About the keyframe editor's size (*unverified*).
- *c* No frame editor. Draw in Inkscape and import SVG.

★ a: P1's notes will show what imports actually get wrong, and the editor saves through the same store either way. Blocks P3.

Reply all ★, or name the ids you'd change.
