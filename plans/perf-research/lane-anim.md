# Lane anim: :warn-on-boxed for animation/ and preview

Opted in (`*warn-on-reflection*` + `*unchecked-math* :warn-on-boxed`): chain_paths, chains, cue_chains, cue_timing, fonts, fonts/{hershey_duplex,hershey_script,hershey_simplex,newstroke}, ilda_store, item_tree, modulator_defs, modulator_registry, modulators, presets, registries, show_time, views/components/preview.

Boxed-math warnings before -> after (`clj -M:mac-arm:reflection`):

| file | before | after |
|---|---|---|
| animation/cue_timing.clj | 16 | 0 |
| animation/chains.clj | 3 | 0 |
| animation/fonts/newstroke.clj | 3 | 0 |
| animation/show_time.clj | 2 | 0 |
| animation/cue_chains.clj | 1 | 0 |
| views/components/preview.clj | 29 | 0 |
| the other opted-in files | 0 | 0 |

Fixes: `double`/`long` coercions at the arithmetic sites; `show-time/report-interval-ms` is now `^:const` (250.0). `cue_timing` computes `delta-ms` as a double (accumulated-ms already starts 0.0, so results are equal). `preview/canvas-side` divides in doubles instead of ratios; floor of a correctly rounded integer quotient is the same, canvas-side tests pass. Reflection baseline unchanged (these files had no entries).

Not touched (safety stage, ask first): animation/safety.clj, animation/test_pattern.clj.

Tests: cue-timing, chains, cue-chains, fonts, show-time, preview tests: 118 tests, 0 failures. kondo src test: 0 warnings.
