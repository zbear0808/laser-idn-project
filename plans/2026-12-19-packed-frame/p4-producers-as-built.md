# P4-producers lane: as built

Branch `packed-frame/producers`, from `packed-frame/integration` 0ab42c4b (master 2c67805b + the P4 contract).

## Commits

| Commit | What |
|---|---|
| `29d12dce` | generators: every shape and the Abstract preset build a Frame through `frame/builder`; colours `clamp-unit`ed once a frame, x and y `clamp-coord`ed a point, as `point-boxed` and `blanked-point` did. The `generate-*` fns are the public `*-frame` fns now (`frame-generator` gone) |
| `d2e3abef` | abstract-preset-test reads through `frame/->vectors` |
| `d95262dc` | abstraction: plain and mirrored frames built through one Builder |
| `97d0b700` | strokes: `draw-into!` (public) adds a stroke set to a Builder; `draw` is a Builder, `draw-into!`, `build`. Text draws Frames through it, and its still cache keeps Frames |
| `298e656e` | svg: `frame-of` draws every run into one Builder sized by `total-points` |
| `8cf8caad` | ilda: `decode-frame` decodes into a Frame, so the store caches Frames; the store's budget docstring says 40 B a point |
| `f6921166`, `f2f55dbe` | docstrings (generators ns, `draw` to 3 lines) |
| `63563e08` | effects-pin-test digests a preset's Frame through `->vectors` |
| `46fd889e` | deslop: `corners-frame` draws its own segments |

`fonts.clj` and `presets.clj` needed no change: fonts makes no points, and presets hands on what a generator returns.

## Tests and results

- NEW, red first, then green: `generators-test/a-shape-builds-a-frame-test`, `abstraction-test/abstraction-builds-a-frame-test`, `strokes-test/colours-clamp-once-a-frame-test` and `nothing-to-draw-is-empty-test` (a pin: green before too), `svg-test/an-svg-draws-a-frame-test`; the Frame checks added to `strokes-test/a-run-opens-blanked-test`, `text-test/still-cache-returns-same-frame-test`, `ilda-store-test/frame-hit-is-identical-test`.
- `generators-test/a-frames-colours-are-boxed-once-test` became `a-frames-colours-are-as-given-test`: a Frame has no boxes to share.
- Ported to `frame/->vectors` / `frame/point`: generators, abstraction, abstract-preset, text, strokes, svg, ilda, ilda-oracle, ilda-export, ilda-store, effects-pin tests. The ILDA files are untouched.
- `frame-test/packed-producers-draw-as-before-test`: every producer case (presets, rig-show params, text, ILDA through the store and decoded, SVG, strokes) green at every commit. Its 96 `:stage` cases fail: the stress tick throws at `frame_service.clj:267` (`seq` on a Frame), so `:tick`/`:frames` are `:none`; the joins and engine lanes own that path.
- Focused run, 14 namespaces, 131 tests: 96 failures (the stage cases above), 1 error (`ilda-test/a-hold-cue-exports-its-last-frame-test`, the same `frame_service.clj:267`). Everything else green.
- kondo src test scripts: 0 warnings. Reflection check passed. No boxed-math warnings in the touched files.
- `callgraph-test/run`: 1 failure. `t/point-boxed` and `u/sliding` have no caller now (see Requests).

## Deviations

- `lit!`/`dark!` (clamp x y, then `.add`) are private macros, copied in `generators.clj` and `strokes.clj`, with a third form in `abstraction.clj`. They're macros because a fn of more than four primitive args boxes. The shared helper belongs in `frame.clj`, which this lane doesn't own.
- The ILDA store's `decoded-point-budget` is still 1,000,000 points, now about 40 MB rather than 160 MB. Raising it to keep the memory the same is a choice left open.
- No allocation or timing numbers: none claimed.

## What's left

- Delete `types/point-boxed` and `util/sliding` (callgraph), or the P6 lane does.
- Tests outside this area that read producer output as vectors (seen by grep, not run): scanner-tuning, registry-property, multi-engine, examples, reactions, starter, compose, zone-routing-integration, ilda-handlers (`count` only, likely fine), scorecard (`decode-frame`), recording-property, takes-walk, offline-render (`mapcat decode-frame`), chain-cache, chain-cache-walk, show-clock, reproduction, frame-service.
