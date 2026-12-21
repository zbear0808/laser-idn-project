# Lane backend: :warn-on-boxed in backend/, output/, services/

All 15 namespaces (backend: dark_latch, output_errors, output_runtime, streaming_engine; output: all 8; services: all 3) now set `*warn-on-reflection*` and `*unchecked-math* :warn-on-boxed`. multi_engine.clj untouched (safety stage).

| file | boxed before | after |
|---|---|---|
| backend/output_errors | 9 | 0 |
| backend/output_runtime | 1 | 0 |
| backend/streaming_engine | 4 | 0 |
| output/discovery | 6 | 0 |
| output/driver | 2 | 0 |
| output/fields | 4 | 0 |
| output/lsps | 1 | 0 |
| output/scan_rate | 3 | 0 |
| services/offline_render | 4 | 0 |
| services/show_clock | 2 | 0 |
| dark_latch, api, addons, sample_format, frame_service | 0 | 0 |

Reflection: 0 before and after in these files; baseline unchanged.

## How
- Values that may come from a driver or file keep exact generic semantics via `compare` instead of a coercion: `transfers?` (integer, may be BigInt), `fields/int-in` bounds (any number), `driver` IDN output number.
- Counts and ms we create are coerced with `long`; `def`s used in math got `^:const` (lsps `sent-kept`, show_clock `waiting-log-ms`).
- `streaming_engine` `:fps` now `(long fps)`: it was already logged with `%d`, so a non-integer fps threw before.
- `discovery/no-answer-text` uses `rem` (same zero test as `mod`) and a `^long` arg; every caller passes integer ms.
- `show_clock`: `show-time/report-interval-ms` is a plain `def` of `250.0`, so read with `(.doubleValue ^Double …)` (kondo flags `(double …)` as redundant).

## Notes / requests
- Animation lane: making `show-time/report-interval-ms` `^:const` would let show_clock drop the `.doubleValue` read.
- `streaming_engine` holds the sanitize call (safety stage). The only edits there are the `set!` lines, fps, `transfers?`, `duration?` and the `seen` vswap!; the sanitize call is untouched. The owner may want to review the `*unchecked-math*` opt-in for that file.
- No contact sheet: no frame math changed.
