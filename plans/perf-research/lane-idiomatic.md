# Lane idiomatic: as built

Items 1, 2, 6 and 5 of `plans/perf-research/20-idiomatic.md` (lane items 1–4), on perf/idiomatic from perf/warn-on-boxed. The plan file lives untracked in the main checkout; its citations were re-checked at this branch's HEAD.

## Commits
1. `b375ba41` Delete `kernel/dark?`: its seven callers (effects/color ×5, calibration, shape) use the identical `frame/dark-at?`.
2. `799344df` `frame/do-points [i at from to]`: a primitive long loop with `at` = 5i. Adopted in `kernel_run` (`sweep!`, `keep-unwritten!`, `zero-rgb!`), `routing/compose` `fit-packed`, `fit_guard` `dim-packed`, `effects/shape` `reveal-packed` ×2 and `clip-packed`. A kondo hook (`.clj-kondo/hooks/laser_show/animation/frame.clj`) lints it as a `let`. Not adopted: loops with extra `recur` state or an early exit (`shape` `packed-center`, `warp` subdivide), the per-element `bits-hash`, and the safety-stage files.
3. `6e346425` `idn/stream` writer macro writes the whole frame (`(fn [buf frame])`, `do-points` inside); `write-message!` makes one call per message; `IFn$OOLO` and the per-point `frame/slot` bounds check are gone. The test that a writer refused an out-of-frame `i` became `a-point-writer-writes-only-its-frames-points-test` (a taken frame writes only its n samples; `[]` writes none).
4. `6d63ac64` Preview: `frame/array` (read-only accessor, empty array for `[]`) and the `frame/drawn?` macro over x y r g b (`drawn-at?` now calls it). `draw-lines!` and `draw-dots!` read the array once per point instead of ten checked channel calls.

## Checks
- kondo `src test` 0/0; reflection check passes (it also fails on any boxed-math warning).
- Unit: frame, frame-array, types, effects (bits, pin, kernel, static, effects, shape, frame-ops, calibration, points), fit-guard, compose, rig-shows, chains, idn stream/reference/encoder-wire/wire-property/driver/output-config, sent-frames golden, preview, output-thumbnail, contact-sheet, comments: green. UI: `laser-show.ui-test.preview-test` green.
- Contact sheets: `debug-output/{before,item2,after}-{starter,item-zones}-<c>-0.png` (12 cues, stages render/calibrated/sent): byte-identical before, after item 2, and after all four.
- Preview pixels: `debug-output/preview-probe.clj` drew 282 frames (the fixture shows' render and sent frames plus a NaN/Inf/dim edge frame) through `draw-preview` onto a headless Canvas; SHA-256 of every snapshot identical before and after item 4.
- Scorecard (`clj -M:mac-arm:test scorecard`) before and after: every row equal within ±30 bytes of noise (e.g. tick 445,126 → 445,128, encode 130 → 130, reveal 53,210 → 53,210, clip 44,194 → 44,194). No baseline changed. Speed of item 3 and 4: unverified (no timing probe).
