# Review: own-content P0–P2 and abstract-preset P1

Diff `origin/master...HEAD` on `beyond-gaps/integration`. Ran: `laser-show.animation.svg-test` (17 tests, 100 assertions, green). Everything else is Read.

## Findings

1. **should-fix**: `src/laser_show/views/components/parameter_controls.clj:423`. The Text box shows `text/shown-text`, which is folded to the font, and commits whatever is in the box. With Simplex/Script/Duplex picked, "Café Москва" shows as "Cafe ". Any edit, even adding one letter, then saves the folded text, so the Cyrillic and the accent are gone for good, and switching back to NewStroke doesn't bring them back. This undoes the P2 promise that "`:text` keeps what was typed" (as-built deviation; `param-value` now uses `typed-text`). The same box is used for timeline clips, so clip text loses characters the same way. Fix: show `typed-text` in the box, and show the folded form in a hint or label next to it, or in the clip/cell label (that already happens through `item-label`). Add a test: Simplex, edit, then switch to NewStroke, and the Cyrillic is still there. (Read)
2. **nit**: `src/laser_show/animation/fonts/newstroke.clj:46`. `glyphs` is a delay that decodes 2,567 glyphs. The first thing to force it is `fold-text`/`layout` inside `text-frame` on the show-clock thread, so the first Text cue costs one decode inside a 60 Hz tick. That cost was not measured (*unverified*). Fix: force the delay at startup or off the render thread. (Read)
3. **nit**: `src/laser_show/animation/text.clj:143`. `shown-text` caches by the raw `:text`. A huge string from a file is NFC-normalized in full before it is cut to 64 characters, and stays as a cache key. Fix: cut the raw string first (`typed-text` with a bound), or bound it where the file is read. (Read)

## Checked, no finding
- **XML**: `svg.clj:66-89` turns on FEATURE_SECURE_PROCESSING. External DTD and schema access are set to "", external general and parameter entities are off, load-external-dtd is off, XInclude is off, and an EntityResolver returns "". Internal-subset DOCTYPEs (Illustrator) still parse. Depth is capped at 256 (JAXP00010006 → `:too-deep`). Entity limits (JAXP00010001-5) → `:entities`. Elements are capped at 50k, outline points at 1M and `use` nesting at 8. Files over 4 MiB are refused before they are read (`ilda_files.clj:112`) and again on the bytes (`:91`). The svg-test vars for XXE, laughs and deep files pass (Ran).
- **Render thread**: SVG parsing runs only in the `:ilda/read` effect through `async/submit!` (`events/core.clj:612`), and the result is an `.ild` in the store. Nothing new parses XML on the render thread.
- **Licences**: `scripts/stroke_fonts.clj` builds from `font.lib`, `symbol.lib` and `charlist.txt`, and its docstring says it never reads the GPL-headed `newstroke_font.cpp`. The NOTICES rows cite the tarball's README for CC0, and `licenses/CC0-1.0.txt` is added. The two Hershey acknowledgements are reproduced, and `build.clj:22` ships both NOTICES and `licenses/`. I did not re-fetch the upstream tarball to confirm the CC0 quote or its sha.
- **resources/**: none of the eight examples or `default-show/content.edn` contains a Text preset (grep for `:preset-id :text` finds 0). Changing the default font to NewStroke changes nothing shipped, so nothing needs re-exporting. Saved user shows without `:font` will look different, which is allowed (no users).
- **Cue browser / drop**: `:svg` is draggable, `file-payload?` accepts it, and the grid drop shares `:ilda`'s branch (`grid.clj:179`).
- **Abstract P1**: every number goes through `cue-timing/finite-in` with the effect's range, beats through `finite-or`, and n is clamped to at least 16, so `(dec n)` is never 0. Bad saved values can't throw.

VERDICT: fix first (finding 1)
