# Contract: SVG import, Text fonts

**Status:** Ready (owner: all ★, 2026-12-15)   **Last verified against:** 113fbdec

This goes with [`00-plan.md`](00-plan.md). It holds the examples the tests are written from. All coordinates are output units (−1..1, y up), and a point is `[x y r g b]` (AGENTS.md § Conventions).

## 1. SVG → one frame (P1)

### 1.1 What is read

| SVG | Drawn as |
|---|---|
| `path` (`d`, SVG 1.1 §8.3: `M L H V C S Q T A Z`, absolute and relative) | each subpath is one run; `Z` closes it back to its start |
| `rect` (`x y width height rx ry`, rounded corners as quarter ellipses, §9.2) | one closed run |
| `circle`, `ellipse` | one closed run |
| `line` | one open run |
| `polyline`, `polygon` | one open or closed run |
| `svg` (the root), `g`, `a`, `switch` | walked; their `transform` composes onto the children (`switch` draws every child) |
| `use` with `href` or `xlink:href` = `#id` in the same file, plus `x y` | the referenced element (a `symbol` too), at most 8 deep; a cycle stops |
| `text`, `image`, `foreignObject`, `use` of another file | not drawn, counted (§1.7) |
| `defs`, `symbol` (unless used), `clipPath`, `mask`, `pattern`, `marker`, gradients, `filter`, `style`, `metadata`, `title`, `desc`, `script` (never run), elements outside the SVG namespace | not drawn, not counted |
| `display="none"`, `visibility="hidden"` or `collapse` | not drawn |

The root's `width`, `height` and `viewBox` are ignored, and so is a nested `svg`'s `viewBox`: the fit (§1.3) uses what is drawn. `stroke-width`, `opacity` and `fill-rule` are ignored too: the beam draws the centre line of a stroke, and the outline of a fill.

Lengths are plain numbers (user units = px), or numbers with `px`, `pt` (4/3 px), `pc` (16), `mm` (96/25.4), `cm` (96/2.54) or `in` (96). A shape with a length in `%`, `em`, `ex` or `vw` isn't drawn, and is counted.

### 1.2 Styles and colour

For each shape and each of `fill`, `stroke`, `color`, `display` and `visibility`, the value comes from the first of these that sets it:
1. the `style` attribute (`"fill:#f00; stroke:none"`);
2. `<style>` rules, the highest specificity first (`#id`, then `.class`, then a type), and among equals the later one. Selectors read are `*`, `type`, `.class`, `#id` and `type.class`, in comma lists. A rule with any other selector (combinators, attributes, pseudo-classes) or inside an `@` block is skipped. `!important` is ignored;
3. the presentation attribute (`fill="red"`);
4. the parent's value (all but `display` inherit);
5. SVG's initial value: `fill` black, `stroke` none, `color` black.

**A shape's colour** is its stroke if the stroke isn't `none`, else its fill. If both are `none`, it isn't drawn and isn't counted.

| Value | Colour |
|---|---|
| `#rgb`, `#rrggbb`, `#rgba`, `#rrggbbaa` | the RGB channels (alpha ignored) |
| `rgb(255, 0, 0)`, `rgb(100%, 0%, 0%)`, `rgba(…)` | the same |
| a CSS named colour (CSS Color 4 §6.1, 148 names) | the same; `transparent` counts as `none` |
| `currentColor` | the element's `color` |
| `url(#g)` or `url(#g) red` | the first `<stop>`'s `stop-color` of gradient `g`, else the fallback, else white |
| anything else | white, counted (`:colour-not-read`) |

**Dark is drawn white (Q3 ★a):** a colour whose brightest channel is under 0.2 becomes `[1.0 1.0 1.0]`, counted (`:dark-drawn-white`).

| Markup | Colour |
|---|---|
| `<style>.a{fill:#0f0}</style><g fill="red"><path class="a" style="fill:blue" d="…"/></g>` | blue (`style` beats the rule, and the rule beats what the group passes down) |
| `<path class="a" d="…"/>` with the same `<style>` | green |
| `<path stroke="#fff" fill="#f00" d="…"/>` | white (the stroke wins) |
| `<path d="…"/>` with nothing set | black, drawn white |
| `<path fill="none" d="…"/>` | not drawn |

### 1.3 Geometry and the fit

1. Each shape becomes a `java.awt.geom.Path2D$Double` in its element's coordinates. An arc becomes cubic Béziers (SVG 1.1 F.6.5; radii too small are scaled up, F.6.6; a zero radius is a line). Bad path data draws up to the error (SVG 1.1 F.2), counted (`:path-error`).
2. The path is transformed by its whole chain of `transform`s (§7.6: `matrix translate scale rotate(a [cx cy]) skewX skewY`, composed parent first). A shape with a non-finite number after this isn't drawn, counted (`:non-finite`).
3. The **fit** is computed from the bounds of every drawn path (`Path2D.getBounds2D`, tight on JDK 19 and later). The scale is `s = 1.9 / max(w, h)`, so the longer side spans −0.95..0.95, the same width as Text's fitted text (`text/max-width` `text.clj:32`). The centre goes to (0, 0), and y is flipped: `x' = (x − cx)·s`, `y' = −(y − cy)·s`.
4. Each path is flattened through `getPathIterator` with the fit transform, at a flatness of 0.001 output units. Each subpath is one run: a polyline, closed or open.
5. A run with no length (`<circle r="0">`, `M10 10 Z`) isn't drawn: a dot on a laser is a still beam. If nothing is left, the file is refused (`:empty`).

| SVG | Runs after the fit |
|---|---|
| `viewBox="0 0 100 50"`, `<rect width="100" height="50" stroke="#f00" fill="none"/>` | one closed red run: (−0.95, 0.475) → (0.95, 0.475) → (0.95, −0.475) → (−0.95, −0.475) → back |
| `<g transform="translate(10,0) scale(2)"><line x2="5" stroke="blue"/></g>` | (−0.95, 0) → (0.95, 0), blue |
| `<circle r="10"/>` | a closed white run of radius 0.95 (about 68 segments at flatness 0.001) |
| `<path d="M0 0 L10 0 M0 5 L10 5" stroke="#fff"/>` | two open runs, y = 0.475 and 0.475 − 0.95 = −0.475 |

### 1.4 Order, points and the budget

**Order.** Start with the first run in document order. The next run is the one whose start is nearest the last run's end. An open run's end counts too, and then it's drawn reversed. Ties go in document order. A closed run keeps its start. Example: A (0, 0)→(1, 0), B (5, 0)→(2, 0) open, C closed from (10, 0). The order is A, then B reversed ((2, 0)→(5, 0)), then C.

**Points.** Each run is drawn by `strokes/draw` (moved from `text.clj:105`) in its colour, with no window. That gives a blanked point at the start, a lit point there, then `max(1, ceil(length / spacing))` evenly spaced points per segment. So `strokes/point-count` for a run is `2 + Σ max(1, ceil(len / spacing))`.

**Budget: at most 1,000 points** (`svg/point-budget`). At 30 kpps that's 30 fps. On a slower laser, the fit guard (`animation/fit_guard.clj:13-17`, 20 fps minimum) trims it as it does any frame.
1. Spacing 0.02 (Text's default Detail). If the count fits, stop.
2. Else find the smallest spacing in [0.02, 0.2] that fits, by bisection (the count only falls as the spacing grows).
3. Else simplify every run (Ramer–Douglas–Peucker) at ε = 0.002, 0.004, … 0.032, and go back to step 2 each time.
4. Else, at ε = 0.032 and spacing 0.2, leave out the shortest runs until it fits, counted (`:left-out`).

| Input | Result |
|---|---|
| the red rect above | spacing 0.02, 2 + 95 + 48 + 95 + 48 = 288 points |
| the blue line | 2 + 95 = 97 points |
| 3,000 circles of radius 1 spread over 1000 × 1000 | ≤ 1,000 points; most circles left out, and the note says how many |

### 1.5 Refusals (`ex-info {:reason …}`, `svg/refusal-text`)

| Reason | When | Notice (`:error`) |
|---|---|---|
| `:too-big` | file over 4 MiB, checked before reading | "club.svg is larger than 4 MB, more than an SVG this app reads." |
| `:compressed` | starts with gzip's 1F 8B | "club.svg is compressed (SVGZ): save it as plain SVG." |
| `:not-svg` | the XML doesn't parse, or the root isn't `svg` in the SVG namespace | "club.svg isn't an SVG file this app can read: <the parser's first sentence>." |
| `:entities` | the parser's entity-expansion limit is hit | "club.svg isn't an SVG file this app can read: it expands entities past the parser's limit." |
| `:too-deep` | elements nested more than 256 deep | "club.svg nests more than 256 levels of groups." |
| `:too-detailed` | more than 50,000 elements, or more than 1,000,000 flattened points | "club.svg is too detailed: more than 50,000 elements or 1,000,000 outline points." |
| `:empty` | no run left | "club.svg draws nothing this app can read." plus the not-drawn counts: "1 text element and 1 image aren't drawn." |

A refusal comes back as `{:error text}` from `ilda-files/read-file`, and `:ilda/imported` shows it (`handlers/ilda.clj:44-45`). No clip is added. Any other throw in the pool task becomes `read-failure`'s sentence (`ilda_files.clj:76`) through the effect's `:failed` (`core.clj:617`).

### 1.6 The XML parser

These are the settings of `javax.xml.parsers.DocumentBuilderFactory`, following OWASP's XML External Entity Prevention Cheat Sheet (Java):
- namespace aware; `XMLConstants/FEATURE_SECURE_PROCESSING` true; `ACCESS_EXTERNAL_DTD` and `ACCESS_EXTERNAL_SCHEMA` "".
- `http://xml.org/sax/features/external-general-entities` and `…/external-parameter-entities` false; `http://apache.org/xml/features/nonvalidating/load-external-dtd` false; XInclude off.
- Internal entities expand (Illustrator's DOCTYPE declares `<!ENTITY ns_svg "http://www.w3.org/2000/svg">`) within secure processing's limits.
- The builder's entity resolver returns an empty source for any id, and its error handler throws without printing.

A DOCTYPE is allowed, because Illustrator's SVG 1.1 exports carry one. Nothing outside the chosen file is ever read.

### 1.7 Notes (`:notes`, `svg/notes-text`, one `:warning` notice)

```clojure
[{:note :not-drawn :element "text" :count 1}
 {:note :not-drawn :element "image" :count 2}
 {:note :dark-drawn-white :count 4}
 {:note :left-out :count 14}
 {:note :path-error :count 1}
 {:note :non-finite :count 1}
 {:note :length-not-read :count 3}
 {:note :colour-not-read :count 2}]
```

"club.svg: 1 text element and 2 images aren't drawn (convert text to paths in your drawing app). Black parts are drawn white: black is no light on a laser. 14 small shapes were left out to stay under 1,000 points. 1 path stops early at data this app can't read. 1 shape with numbers out of range isn't drawn. 3 shapes use lengths in % or em and aren't drawn. 2 colours this app can't read are drawn white."

There's no notice when `:notes` is empty.

## 2. What is saved (P1): nothing new

```clojure
;; ilda-files/read-file "/Users/me/Logos/club.svg"
{:file {:sha "9f2c…" :name "club.svg" :frames 1}
 :projector 0 :skipped-projectors #{}
 :notes […]}

;; the clip (content.edn, as any ILDA clip)
{:type :preset :id #uuid "…" :preset-id :ilda :enabled? true :effects []
 :params {:file {:sha "9f2c…" :name "club.svg" :frames 1}}}

;; the zip: ilda/9f2c….ild, an ILDA format 5 file of 1 frame, header name "club"
;; a cue file: Club.edn with :ilda-files {"9f2c…" "club.svg.ild"} (cue_file.clj:45 ilda-stem), and club.svg.ild beside it
```

**Would a build before it misread it?** No (file-format-versions §9.1, `plans/2026-12-13-file-format-versions/00-plan.md@6770f13d:166-167`). It's an ILDA clip and an `ilda/` member, exactly as today.

## 3. Text fonts (P2)

```clojure
{:type :preset :preset-id :text
 :params {:text "Café Москва" :font :newstroke :size 0.3 …}}
```

- `:font` is one of `:newstroke :simplex :script :duplex`. Anything else, missing or bad, reads as `:newstroke` (`fonts/font-of`).
- `:text` holds what was typed (`text/typed-text`): at most 64 code points, with tabs and newlines as spaces, and nil for a non-string, which changes nothing (`params.clj:116`).

| Typed | `typed-text` | drawn, `:newstroke` | drawn, `:simplex` (and `:script`, `:duplex`) |
|---|---|---|---|
| `"Café"` | `"Café"` | `"Café"` | `"Cafe"` |
| `"straße"` | `"straße"` | `"straße"` | `"strasse"` |
| `"Phở"` | `"Phở"` | `"Phở"` | `"Pho"` |
| `"Москва"` | `"Москва"` | `"Москва"` | `""` (draws nothing) |
| `"Ελλάδα"` | `"Ελλάδα"` | `"Ελλάδα"` | `""` |
| `"日本"` | `"日本"` | `""` | `""` |
| `"A😀B"` | `"A😀B"` | `"AB"` | `"AB"` |
| `"A\tB"` | `"A B"` | `"A B"` | `"A B"` |
| 70 × `"A"` | 64 × `"A"` | 64 × `"A"` | 64 × `"A"` |
| `42`, `nil` | nil | the default, `"LASER"` | `"LASER"` |

`fold-text [s n font]` goes character by character: after NFC, a character the font has is kept. Else its NFD base letter is kept if the font has it. Else `folds` (`text.clj:36`). Else it's dropped.

**Would a build before it misread it?** No. `:font` is a new key that a build before it ignores, so it draws the text in Simplex (§9.1, `00-plan.md:167`). A build before it also folds `:text` when drawing (`text-of` `text.clj:167`), so the typed text draws as it always did.

One more case: with no `:font`, a show saved before P2 draws its Text in NewStroke after P2. Before the alpha's tag, that's allowed (§9.1 `:170`, format 1 may still change). If P2 lands after the tag, an absent `:font` must read as `:simplex` instead, and new items get `:font :newstroke` when they're made.

## 4. Pins

Committed before the change:
- `persistent-test/ilda-show-round-trip-test` (`test/laser_show/state/persistent_test.clj:1018`) and `cue-file-test/round-trip-test` (`test/laser_show/state/cue_file_test.clj:31`): unchanged, they pin the zip and cue-file paths an SVG clip rides.
- NEW `text-test/frames-golden-test`: still and scroll frames for four param maps in Simplex, recorded at 113fbdec before P1 moves `draw`. P2 keeps those rows (`:font :simplex`) and adds NewStroke rows.

Changed on purpose in the same commit:
- `ilda-handlers-test/import-opens-a-chooser-for-ild-files-test` (`ilda_handlers_test.clj:30`) and the filter assertion in `preset-param-editor-test/ilda-import-test` (`preset_param_editor_test.clj:98`) (P1).
- `text-test/fold-text-test` (`text_test.clj:31`) (P2).
