# As built: Phase 2, lane defaults

Branch `tech-debt-p2/defaults`, base `tech-debt-p2/integration` (0a5a4067). 03 rec 2–3 (M1–M3) for the files in the brief's row.

## Commits

- ab124e1f generators: one `shape-defaults` map (per shape, over a shared `white`) merged in by one `frame-generator`, in place of nine `:or` blocks. The kwargs `& {}` generators take a map; `wave-frame`, `beam-fan-frame` and `horizontal-line-frame` are built the same way as the other five. 55 baseline entries gone.
- b4a96926 replay: `look-ctx` reads its four clock fields without `(or … 0.0)`: its one caller (`frame_service/apply-show-look`) passes the cue's ctx from `cue-timing/get-cue-timing-context`, which always makes them. 4 baseline entries gone.
- 1995982a keyframes: `calculate-spatial-position` reads only the driver's own fields; a context with no point (a base context's nil `:x`) reads as the origin, said once in its docstring. 4 baseline entries gone.
- b1858279 rig-file: dropped `{}` fallbacks on `(:projectors hardware)`, `(:projectors state)` and `(:virtual-projectors hardware)`, where nil reads the same as `{}`; the group copy's default comes from `domains` through `domains/loaded-value`.
- 76e2a4b3 projector: `make-projector-config` sets `:zone-groups [] :tags #{} :enabled? false` itself, and IDN's `stream/DEFAULT_SCAN_RATE` in the IDN branch. No caller passed groups or tags, and every caller passed `:enabled? false` (those args are gone). Driver projectors still pass their descriptor's scan rate.
- 8988d8a8 zone-groups: `domains/new-zone-group` `{:description "" :color "#808080"}` is now read by the editor dialog's initial state, Add, Create (in place of `:or`) and Edit, which replaces four copies.
- d88150c8 chains: `create-group` takes only items. Its opts arity had no src caller, only a test, so the `:or` went with it. 3 baseline entries gone.
- d6a1c7f2 deslop: `generate-horizontal-line` passes its params on with `:start`/`:end`.

## Tests (focused, all green)

`animation.generators-test`, `or-defaults-test`, `timeline.replay-test`, `services.frame-service-test`, `services.show-clock-replay-test`, `animation.keyframes-test`, `animation.modulation-test`, `state.rig-file-test`, `state.rig-load-test`, `state.audience-rig-test`, `state.rig-store-test`, `state.persistent-test`, `events.projector-handlers-test`, `events.zone-groups-handlers-test`, `events.rig-autosave-test`, `animation.chains-test`, `services.reproduction-test`, and the headless UI tests matching `zone-group` (8 tests, 31 assertions). kondo `src test scripts` at warning level: 0. Reflection check: passed (24, at baseline).

New pins: each shape's no-params frame equals its preset's defaults frame; look-ctx of a just-started cue's clock; the spatial no-point answers; a show with no lasers (nil, `{}`, order only) matches nothing; a rig file with no groups gives an empty copy; a found and a manual IDN projector's fixed fields.

Red runs: none. Every step is a refactor that keeps behaviour, so each pin was written first and ran green on the old code, then green after the change.

## Contact sheets

`debug-output/generators-before.png` (made before the edit) and `debug-output/generators-after.png` (made after the deslop) show the eight shape generators, each with `{}`, a colour, n=5, size and misc params, drawn with `contact-sheet/sheet!` by `debug-output/gen_sheet.clj`. The two PNGs are byte-identical, and so are the frames' EDN dumps (`generators-{before,after}.edn`). Nothing changed.

## Deviations

- keyframes: `:radial` with only one of x or y now reads 0.0, where it used to read as if the missing one were 0. `with-point-context` always sets both, so no real context gets there.
- rig-file `(or …)` lines aren't in a ratcheted dir. The ones I removed are the five `{}` sites the audit named.
- `zone_group_editor.clj:64,73` `(or selected-color "#808080")` is a view outside my row and is left as it was (see the request below).

## Left

- Other `:or` sites from 03 §4 (cue_chains, modulation, modulator_registry, the API option maps) were not in this row.
