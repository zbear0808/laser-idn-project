# As built: own-content P0–P2

Branch `own-content/p0-p2`, from `beyond-gaps/plans` (`03659721`). Plan: [`00-plan.md`](00-plan.md), contract [`01-contract.md`](01-contract.md). Every ★ was taken (Q1 a, Q2 a, Q3 a, Q4 b, Q5 a: P3 stays Future).

## Commits

| Phase | Commit | What |
|---|---|---|
| P0 | `660dc232` | `THIRD-PARTY-NOTICES.md`: a Bundled files row for the Hershey data and its two acknowledgements, word for word from `hershey-fonts.notes` |
| P1 | `8484f3cc` | `text-test/frames-golden-test`: four param maps, still and scrolling, in Simplex, recorded before the move |
| P1 | `c6d05f68` | `text/draw` moves to NEW `animation/strokes.clj` (it takes the strokes, not a layout), with `stroke-count` and `point-count` |
| P1 | `af1f2d97`, `affec863` | NEW `animation/svg_path.clj` (path data, transforms, lengths) and `animation/svg.clj` (contract §1), fixtures in `test-resources/svg/` |
| P1 | `993ae23e` | `ilda-files/read-file` sends a `.svg` to NEW `svg-imported`; the chooser offers `.svg`; `:ilda/imported` warns with the notes |
| P1 | `00f0f523` | `.svg` in the cue browser (`:svg`, glyph ✎), dropped on a cell by `:ilda`'s branch; "Import ILDA or SVG…"; README |
| — | `882fc5e9` | plan and this note |
| P2 | `f6e65f93` | NEW `scripts/stroke_fonts.clj`; NEW `fonts/newstroke.clj`, `hershey_script.clj`, `hershey_duplex.clj`, `hershey_simplex.clj` regenerated; NEW `animation/fonts.clj`; `licenses/CC0-1.0.txt`; the notices' NewStroke row |
| P2 | `966b92ce` | the Font choice on Text; `text/typed-text`; `fold-text` per font at draw time; the text box and the cell label show what the font draws |
| — | `3c0e105a` | deslop: one buffer helper for flattening, `strokes/point-count` for the budget, `cue-timing/finite` checks, docstring lengths |
| fix | `6d705db9` | the Text box shows and edits the typed text (`text/box-text`); `#param-text-drawn` says what the font draws when that differs (content review should-fix 1) |
| fix | `eea56846` | NewStroke's glyphs are a map decoded as the namespace loads, not a delay the first Text tick forced (nit 2) |
| fix | `6f8238be` | `shown-text` and the still-frame cache take `box-text` first, so a long `:text` is cut to 64 code points before folding or caching (nit 3) |
| fix | (this commit) | a cache hit cuts nothing: only a `:text` over 64 chars is cut, so `text-still-hit` is back to 4,594 B/call (5,178 after `6f8238be`; baseline 4,138, limit 4,759; escape analysis off, this Mac) |

## Tests run (focused only, as the brief says)

All green at `3c0e105a`, on this Mac with other agents' JVMs busy (so no timing claims):
- Unit: `strokes-test`, `svg-path-test`, `svg-test`, `fonts-test`, `text-test`, `ilda-handlers-test`, `cue-file-test`, `grid-handlers-test`, `persistent-test`, `chain-params-handlers-test`, `cue-chain-handlers-test`, `cue-chains-test`, `grid-tab-test`, `effects-pin-test`, `effects-coverage-test`, `registry-property-test`, `open-sweep-test`, `subs-test`, `jar-smoke-test`, `comments-test`, `or-defaults-test`, `docs-test`.
- UI, headless: `preset-param-editor-test` (all, with NEW `svg-import-test` and the changed `ilda-import-test`, `text-preset-edit-test`), `cue-browser-test` (all, with NEW `^:os-specific drag-svg-onto-cell-test`), `timeline-editor-test/text-clip-edit-test` and `ilda-timeline-import-test`.
- kondo (`src test scripts`, and `dev`) at `--fail-level warning`: 0 errors, 0 warnings. The reflection check passed, at the baseline.
- `svg-test/budget-property-test` ran its default seed only; `SVG_FUZZ_SEEDS=200` is the integrator's.

The review round's red runs: `preset-param-editor-test/text-edited-in-simplex-keeps-what-it-cant-draw-test` saved "Cafe !" (an edit in Simplex lost "Москва"); `fonts-test/newstroke-is-decoded-as-it-loads-test` found a delay; `text-test/a-long-text-is-cut-before-it-is-kept-test` found a 5,005-character cache key. All green after, with `preset-param-editor-test` (7 tests), `text-clip-edit-test`, `text-test`, `fonts-test`, `effects-pin-test`, `cue-chains-test`, `open-sweep-test`, `registry-property-test`, `comments-test`, `or-defaults-test`, kondo and the reflection check. The decode costs 11–19 ms a run on this Mac (Apple silicon, other agents' JVMs busy: not a timing claim), now paid as `text.clj` loads.

Red runs before the fixes: `import-opens-a-chooser-for-ild-and-svg-files-test` and `svg-notes-make-a-warning-test` (old title and filter, no notice); `list-folder-test` (no `Ring.SVG` row) and `svg-drop-loads-a-clip-test` (no dispatch for `:svg`); `text-keeps-what-was-typed-test` (the fold ran at edit time) and `text-test` (no `fold-text/3`, no `typed-text`).

## Contact sheets (`debug-output/`, gitignored)

- `own-content-p1-svg.png`: rect, paths, club, groups and styles, each as its clip plays it, read back from the `.ild`. No "before": nothing read an SVG.
- `own-content-text-before.png` (at `882fc5e9`, Simplex the only font) and `own-content-text-after.png` (at `966b92ce`): "HELLO", "Café Москва" and "Wg@" go from Simplex to NewStroke (the default now); after also shows Greek and Vietnamese, Latin accents, Simplex folding "Café Москва" to "Cafe", Script and Duplex. In Simplex the frames are as before: `frames-golden-test`'s Simplex rows didn't move.

## Deviations

- **`xxe.svg` is made by the test**, not a fixture: it has to name a temp file's absolute URI. `external-entities-are-never-read-test` tries a general entity, an external DTD and a parameter entity, and checks the secret is in no output or refusal.
- **Depth is the JDK's check:** JDK 25's secure processing already caps elements at 100 deep (`jdk.xml.maxElementDepth`). The parser is set to 256 (contract §1.5), and its JAXP00010006 refusal is `:too-deep`.
- **A drawing too dense even with everything but one shape left out** is refused `:too-detailed` rather than drawn over budget (contract §1.4 step 4 leaves it open).
- **Bad `use` x or y** counts `:length-not-read` and draws nothing, as a shape with a bad length does. **A bad `transform`** is ignored (the element draws untransformed), not counted: the contract names no note for it.
- **`:empty`'s sentence** is "club.svg draws nothing this app can read: 1 text element and 1 image aren't drawn." (plan §7's form), or ends at "read." when nothing was counted.
- **NewStroke has 2,567 glyphs** (the plan's probe said 2,529); 27 code points in `charlist.txt` (tiny superscript letters around U+1D9x) name glyphs neither library has and are left out, where `fontconv.awk` would draw its DEL box. The converter keeps the archive's own geometry rules (transform prefixes, anchors, `+w`, `+p`, ligatures) but drops a stroke's repeated points per stroke rather than across strokes.
- **The encoding** is two characters a point, x + 60 and 85 − y, with " R" between strokes: NewStroke's glyphs reach past what Hershey's ±R offsets can hold.
- **The text box shows the typed text** (review fix `6d705db9`, replacing §4's "shows what the chosen font draws", which let an edit save the folded text): a label under it, `#param-text-drawn`, reads "Simplex draws “Cafe ”" when the font draws less.
- `hershey_simplex.clj` is now the script's output: the same glyph data byte for byte, with a shorter docstring.

## Sources (for `scripts/stroke_fonts.clj`)

- `newstroke-font.tgz` from http://vovanium.ru/_media/sledy/newstroke/newstroke-font.tgz, sha-256 `dba1c334834e21bdbd15395dc610ecc2bf2eb6675ba0c4585597b375b7bd099e`; its README: "Now released under CC0 licence".
- `futural.jhf` `4958a1d0…`, `scripts.jhf` `6b391b2e…`, `futuram.jhf` `621893f5…` from kamalmostafa/hershey-fonts.

## What's left

- The integrator's gate: every suite, `SVG_FUZZ_SEEDS=200`, CI.
- Hardware: an imported logo and NewStroke text on a real laser (a request to scanner-tuning, which owns `plans/2026-11-25-manual-checks.md`).
- P3, the frame editor: Future (Q5).
