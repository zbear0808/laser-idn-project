# As built: own-content P0–P2

Branch `own-content/p0-p2`, from `beyond-gaps/plans` (`03659721`). Plan: [`00-plan.md`](00-plan.md), contract [`01-contract.md`](01-contract.md).

## P0: the Hershey acknowledgements

- `660dc232` docs(notices): a Bundled files row for `hershey_simplex.clj` (`futural.jhf`, kamalmostafa/hershey-fonts) and the two acknowledgements word for word, from `hershey-fonts.notes`.
- Tests: `laser-show.docs-test` green.

## P1: SVG import

- `8484f3cc` test(text): `text-test/frames-golden-test`, four param maps still and scrolling, in Simplex, recorded before the move.
- `c6d05f68` refactor(text): `draw` moves to `animation/strokes.clj` (it now takes the strokes, not a layout), with `stroke-count` and `point-count`. The golden stayed green.
- `af1f2d97`, `affec863` feat(svg): `animation/svg_path.clj` (path data, transforms, lengths) and `animation/svg.clj` (the parser settings of contract §1.6, styles, colours, shapes, `<use>`, the fit, flattening, the budget, the order, refusals and notes), with fixtures in `test-resources/svg/`.
- `993ae23e` feat(ilda): `ilda-files/read-file` sends a `.svg` to `svg-imported`; the chooser is "Import an ILDA or SVG file" with the `.ild`/`.svg` filter; `:ilda/imported` warns with `svg/notes-text`.
- `00f0f523` feat(cue-browser): `.svg` rows (`:svg`, glyph ✎), dragged onto a cell through `:ilda`'s branch; the button says "Import ILDA or SVG…"; README's preset line.

Red runs: `import-opens-a-chooser-for-ild-and-svg-files-test` and `svg-notes-make-a-warning-test` (old title and filter, no notice), `list-folder-test` (no `Ring.SVG` row) and `svg-drop-loads-a-clip-test` (no dispatch for `:svg`) failed before their fixes.

Contact sheet: `debug-output/own-content-p1-svg.png` (rect, paths, club, groups, styles: each as the clip plays it, read back from its `.ild`). There is no "before" for an SVG: nothing read one. The Text frames are pinned unchanged by the golden.
