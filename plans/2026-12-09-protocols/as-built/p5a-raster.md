# As built: p5a-raster (protocols P5a steps 1–3)

Branch `protocols/p5a-raster`, from `protocols/plan` 89d2dd63. Plan: `05-phase-p5-raster-ndi-citp.md` §4, §7, §8 P5a.

## Commits

- `ede3489c` feat(services): rasterizer, the one Java2D drawer of frames (step 1)
- `a2b12b58` refactor(test-support): the contact sheet draws with services.rasterizer (step 2)
- `4d51d0c8` docs(plans): this note, with step 3's probe result

## What was built

`src/laser_show/services/rasterizer.clj` (**NEW**, zero reflection):
- `canvas [width height]` → `{:image :pixels :rgb}`: a `TYPE_INT_ARGB` image, its own `int[]` (`DataBufferInt`), and an alpha-less `DirectColorModel` view over the same raster (bands 0–2), which `jpeg` encodes: ImageIO's JPEG writer refuses an ARGB image.
- `draw! [canvas frame]` clears `:pixels` to `0xFF000000` (`Arrays/fill`) and draws by the preview's rules: a segment between two drawn points in the first one's colour, then a dot on each drawn point; a point is drawn when x, y, r, g, b are finite numbers and a channel is ≥ 1e-6; channels clamped to 0..1; antialiased, `STROKE_PURE`, line `max(1.5, min(w,h)/40)`, dot 1.5× that. One `Line2D` and one `Ellipse2D` per call. Returns the canvas.
- `jpeg [canvas quality]` → `byte[]` through `javax.imageio`, explicit compression quality.

`test/laser_show/test_support/contact_sheet.clj`: `sheet!` draws every cell on one `cell × cell` canvas and blits `:image` into the sheet. Its `value`, `drawn?`, `clamp01`, `color-of`, `px-x`, `px-y` and `draw-frame!` are gone, with the two frame-only rendering hints.

## Tests run (all focused, `clj -M:mac-arm:test -n …`)

- Step 1 red: `laser-show.services.rasterizer-test` could not load (no `laser-show.services.rasterizer`). Green after: 6 tests, 45 assertions.
- Step 2: `contact-sheet-test`, `rasterizer-test`, `routing.rig-shows-test`: 21 tests, 439 assertions, 0 failures. `timeline.takes-pin-test`, `comments-test`: 11 tests, 103 assertions, 0 failures.
- kondo `--lint src test --parallel --fail-level warning`: 0 errors, 0 warnings. Unused-binding lint on the three files: clean. `clj -M:mac-arm:reflection`: passed (24 warnings outside the output path, each at its baseline; none in `services/`).

## Frames: contact sheets before and after (step 2)

`debug-output/p5a-sheets.clj` (gitignored) sheets cell `[0 0]` of the `starter`, `item-zones` and `preview` fixture shows with `:stages [:render :calibrated :sent]`, and a hand-drawn row (a line past the cell's edge, a blanked travel, a NaN point, clamped colours), at 89d2dd63 (`debug-output/p5a-*-before.png`) and on this branch (`-after.png`). All four pairs are **byte for byte the same PNG** (`cmp`), so nothing changed in what a sheet shows. (The `golden` fixture has no content.edn and was skipped.)

## Step 3: Java2D beside JavaFX on macOS

One-shot probe, **not headless**: `clj -M:mac-arm:dev:probe debug-output/probe-p5a-raster.clj` (the probe alias without `:test-ui-headless`, so the native glass platform, a real main window, and `java.awt.headless` unset; `GraphicsEnvironment/isHeadless` false). A daemon thread drew 10,000 frames of 1280 × 720 (a 600-point figure, a fifth of it blanked) and then 100 JPEGs at quality 0.8, while the main thread pinged the FX thread with `Platform/runLater` every 50 ms.

- No hang, no throw; exit 0. The main window was showing after.
- No AWT window: `Window/getWindows` and `Frame/getFrames` both 0. The only new threads were `Java2D Disposer` and `Java2D Queue Flusher`.
- FX thread: 1,746 pings, 0 timeouts, median 0.1 ms, max 195 ms (one ping; not traced to the drawing: start-up rendering or GC are as likely).
- Draw 9.3 ms a frame, JPEG 18 ms each (~47 KB). Machine: Mac mini M1 (Macmini9,1), 8 cores, shared with other agents' JVMs (load average 16 at the end): these times are *unverified* as a measure of the code, only a sign that 30 fps at 1280 × 720 fits on one thread.

So the §9 fallback (filling `:pixels` by hand) isn't needed.

## Deviations and why

- `draw!` takes `[canvas frame]`, not `[canvas frame opts]`: no option exists yet, and an unused argument is slop. P5b/P5c add one if they need it.
- `drawn?` stayed private in the first round; the fix round moved it to `animation.types/drawn?`, shared with the preview.
- The canvas map carries `:rgb` too (the JPEG view; see above).
- §7's table, checked as it really draws: §7 says "the off-canvas point is skipped, as `preview.clj:51` skips it", but at HEAD `preview.clj:51` (`on-canvas?`) only checks that x and y are finite; the preview and the old contact sheet draw a segment to an off-canvas point, clipped at the edge. The rasterizer keeps that rule (it is the one the sheets and the preview share), and the test is `off-canvas-points-are-clipped-test` instead of `non-finite-and-off-canvas-points-are-skipped-test`; the non-finite half is `non-finite-points-are-skipped-test`. Also, the exact pixels §7 gives for the 4 × 4 canvas (`0xFFFF0000` at the segment's centre, column 0 black) don't hold under antialiasing (the centre pixel is ~75 % covered; the dot's edge bleeds a little into column 0): the tests check the dominant channel and keep the bleed under a threshold.
- `jpeg` makes a new `ImageWriter` and stream per call; the plan's P5c step 11a reuses them, measured with the scorecard.
- Nothing in `src/` calls the rasterizer yet (`clj -M:callgraph dead` lists `canvas`, `draw!`, `jpeg` as test-only); P5b and P5c are its callers.

## Fix round (integrator's review: `review/wave1-rasterizer.md`, `review/wave1-quality.md` 8, 9)

Commits:
- `ba948fb1` test(services): rasterizer draws no segment from a lit point to a blanked one (rasterizer 1). Red-checked: with the 1e-6 lit test removed from `drawn?`, rasterizer-test failed twice (the midpoint and the row above); restored, 6 tests, 48 assertions green.
- `e1c085b9` refactor(animation): one drawn? rule for the preview and the rasterizer (quality 8, 9; rasterizer 4). `animation.types` gains `channel` (a point's value as a double, NaN for no number) and `drawn?`; `views/components/preview.clj` and `services/rasterizer.clj` call them in place of their own copies (`animation/` is pure and both may require it; kondo clean). The rasterizer clamps with `t/clamp-unit` and calls `setColor` only when the colour differs from the last one set, so a `Color` per colour change. Red first: types-test couldn't load (no `t/channel`); green after.
- `380f68c4` docs(services): the rasterizer's docstring names `animation.types/drawn?` and says its widths aren't the preview's (rasterizer 3).
- `ebfa9006` docs(plans): §1 and §7 say a point past the edge is clipped, as the preview does; §7's allocation line says the JPEG writer is made per call today; new P5c step 11a reuses it, measured with the scorecard; a P5b note scales the preview's fixed widths by (canvas height / preview cell height), confirmed in P5b's contact sheets.

Tests: types-test, rasterizer-test, contact-sheet-test, views.components.preview-test, backend.output-thumbnail-test (29 tests, 328 assertions, 0 failures); headless `ui-test.preview-test` (9 tests, 21 assertions, 0 failures); docs-test green. kondo `src test` at warning: 0/0; reflection check passed. The four p5a contact sheets, redrawn after the colour reuse, are still byte for byte the PNGs of 89d2dd63. Allocation saved by the colour reuse: *unverified* (no scorecard run; the machine is shared).

Preview behaviour is unchanged by construction (the same predicate, read through `t/channel`, which is the old `value`); the preview's own colour caching and `Math/clamp` are untouched.

## What's left

- P5b (NDI) and P5c (CITP) call `canvas`/`draw!`/`jpeg`.
- No request to other lanes; no AGENTS.md row is needed for `services/rasterizer.clj` (`services/` is already a type-hinted, core-code dir).
