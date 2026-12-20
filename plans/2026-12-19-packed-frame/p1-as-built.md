# P1 as built: `packed-frame/accessors`

Branch `packed-frame/accessors` from `packed-frame/plan` at `a90b103b`. All three P1 rows of §10 (contract, out, render) as one lane.

## Commits

- `3992b568` frame: accessors and Builder over today's vectors, with their pins (NEW `src/laser_show/animation/frame.clj`, `test/laser_show/animation/frame_test.clj`)
- `05d8b3a2` output, idn: the add-on API, the sample encoder and the IDN writers read points through frame
- `66dd7078` preview: draw a frame through frame's accessors, by index, with no vec
- `c820dd35` fit-guard, compose, frames: read points by index through frame
- `a7a40e66` ilda export, offline render: read and make frames through frame
- `e558b303` frame: builder takes n unhinted, so its Builder hint reaches callers (a prim `^long` arg dropped the return hint at call sites; the reflection check caught it in offline_render)
- `4eb8284c` frame: ->vectors, a frame as a vector of its points (Q1 (b): no vector view in P4); test red without it, green with it
- `39c60327` preview: test a frame for points with frame/n, not seq (`any-points?`: the cell's empty test, its drawn key, the accessible text, `thumbnail-presentation`'s `:frame` kind); preview and thumbnail tests green before and after

## What was built

- `laser-show.animation.frame`: `n`, `x` `y` `r` `g` `b` (`^double`, `i ^long`), `channel` (t/channel's rule), `blanked-at?`, `drawn-at?`, `point`, `->vectors` (public, for Q1 (b)), `Builder` (definterface, `add` of five primitive doubles, `build`), `builder`. Point i is read by `.nth` on an Indexed frame, else `nth`; a channel by `.nth` on an Indexed point, `get` on a `java.util.Map`, else `nth` (arrays, lists). So every point sanitize keeps reads, including a `double-array` point (old `stream/indexed` threw on it) and an int-keyed map point (old `api/x` and `sf` threw; old `stream` read it).
- `Builder` over vectors: a transient; `box` shares `t/unit-box`'s `0.0`/`1.0` objects for every channel (x and y too: harmless, `=` and bit-equal to `make-point`), `-0.0` boxed fresh; `build` of none is `[]`.
- `stream.clj`: `indexed` is gone; each writer is `[buf frame ^long i]` (an `IFn$OOLO`), `write-message!` loops by index with `.invokePrim` (no boxed index). `limit-points` stays a `subvec`.
- `sample_format.clj`, `api.clj`: one-line reads through `frame/`. `api.clj`'s "opaque" docstring kept.
- `preview.clj`: `as-vector` deleted; `draw-lines!`/`draw-dots!` read `frame/channel`/`frame/drawn-at?` by index; empty test is `(pos? (frame/n points))`.
- `fit_guard.clj`: `scan` is two index passes (lit, then kept) over `frame/x`/`frame/y`/`frame/blanked-at?`; `guard`'s dark test is an index loop (`any-lit?`), no `not-any?` seq. `dim`, `thin-with`'s output loop and `keep-mask`'s `vec` unchanged (P4).
- `compose/fit-region`: an index loop over `frame/x`/`frame/y` and `frame/point`, the `assoc` branch for odd points kept.
- `frames/blank-at`: `frame/x`/`frame/y` of the last and first point.
- `ilda.clj`: `check-frame` via `frame/point` (shape check kept), `put-point!`/`no-brighter-index` by index through `frame/r…b`, `frame-section` a `dotimes`. Decode unchanged (P4).
- `offline_render.clj`: `dark-frame` made with `frame/builder`; `sent-frame`'s empty test `frame/n`.

## Tests and results

- Before any edit: the pins (reference, stream, sample-format, encoder-wire, wire-property, addons, api, lsps, fit-guard, compose, preview, ilda ×3, output-watch, contact-sheet, frame-concatenation, frame-rules-as-before, zone-remap, scale): 206 tests, 237,271 assertions, green.
- `frame-test` first, red (namespace missing), then green: `accessors-read-as-each-old-reader-test` (FRAME_FUZZ seeds, default 20261219; 4000 frames of `frame_rules_as_before_test`'s domain after `sanitize-frame`; against private copies of old `api`, `stream/indexed` and `sf` reads and the value sanitize checked, by `doubleToLongBits`, plus `channel`, `blanked-at?`, `drawn-at?`), `accessors-read-odd-points-test`, `builder-builds-what-the-makers-made-test` (E1, `[]`).
- After: the same pins plus frame-test, offline-render, output-thumbnail, comments, or-defaults: 237 tests, 241,582 assertions, green. Also multi-engine, frame-service, show-clock, shape: green. UI: `ui-test.preview-test`, `ui-test.rig-card-test` (19 tests) green.
- kondo `src test scripts` at warning: 0. `clj -M:mac-arm:reflection`: passed, baseline unchanged.

## Deviations

- `ilda_export.clj`, `dev/laser_show/output_watch.clj`, `test_support/contact_sheet.clj`: nothing in them reads a point (output-watch counts decoded wire samples; the contact sheet hands frames to `test_support/rasterizer.clj`), so unchanged. The rasterizer is the reader; it isn't this lane's file (Requests).
- `frames/blank-at` now boxes a fresh `(double x)`: the same value for doubles; a Long x in a hand-made frame would become a double. No test has one.
- `ilda/check-frame` reads `frame/point`: a non-vector point (array) is now checked as its five numbers and may export, where it was refused. Vector points as before.
- Scorecard and timing not run (lane rule); no gain claimed. `:encode` should be unchanged in bytes (no allocation per point either way): *unverified*.

## Left

- Q1 (b): src code in this lane's files that still treats a frame as a collection, all pre-existing and P4's: `frames/concatenate-frames` (`empty?`, `vec`, `reduce conj!` over the frame), `fit_guard` (`keep-mask`/`thin-with`'s `vec` and iterator, `dim`'s `mapv`), `stream/limit-points` (`subvec (vec frame)`), `ilda/encode`'s frames (a collection of frames, fine).

- Port `test/laser_show/test_support/rasterizer.clj` to `frame/` (Requests in the reply).
- P4 flips `frame.clj`; `dim`, `thin-with`, `fit-region`'s colours and the producers still build vectors.

## Integration review (2026-12-20)

A reviewer found two should-fixes, both fixed on this branch:
- `frame/channel`, `blanked-at?` and `drawn-at?` read a point by the same rule as `x` … `b` (`.nth` on an Indexed point, `get` on a map, else `nth`), with NaN where there is no number. Before, they went through `t/*`, which threw on map, array and list points. Pinned by `frame-test/every-point-read-reads-a-channel-the-same-way-test`, which threw on the old fns.
- `frames/blank-at` reads the raw value again, so a nil or Long x at a join passes through as before (sanitize drops a nil), instead of throwing or becoming a Double.

Left for P4:
- `ilda/five-finite?` now accepts an array or map point with five finite channels. The old code refused anything that wasn't a 5-vector. Export runs after sanitize, and producers make vectors.
- `test_support/rasterizer.clj` still reads points as vectors. P4 ports it with the rest of the tests (Q1 (b)).
