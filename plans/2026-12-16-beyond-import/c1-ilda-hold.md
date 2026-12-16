# C1: ILDA "Once, then hold" and 256-beat loops

**Status:** In progress (2026-12-16)   **Last verified against:** a203f1b3
Lane C1 of [00-overview.md](00-overview.md); lane rules in [brief-lanes.md](brief-lanes.md).

## Current behaviour
- `frame-index` (`animation/ilda.clj:361-375`) picks the frame: `:once` is nil from step n on (`:371`), and `ilda-frame` (`:423-433`) draws `[]` for nil, so a once clip goes dark at its end. Any other `:playback` loops (`:375`); a one-frame file is special-cased (`:368-369`).
- `beats-range` (`ilda.clj:66-67`) is `[0.25 64.0]`; `beats-of` (`:352-354`) clamps `:beats` into it, and the preset's Beats-per-loop slider takes its ends (`animation/presets.clj:111`).
- The `:ilda` preset's Playback choice is `[:loop :once :bounce]` with no `:labels` (`presets.clj:107`), so its combo shows `loop`, `once`, `bounce` (`views/components/parameter_controls.clj:136-138`).
- Where playback is read: only `frame-index`. The .ild export (`services/offline_render.clj:152-167`) and the timeline render the cue through it, and `clip-beats` (`ilda.clj:436-441`) is one play whatever the playback. Tests: `ilda-test/frame-index-test` (`test/laser_show/animation/ilda_test.clj:182-196`), `ilda-frame-plays-from-the-store-test` (`:209-215`), `registry-property-test/every-preset-draws-in-range-test` (`test/laser_show/animation/registry_property_test.clj:396-413`, which excuses a nil frame-index).

## Design
- `frame-index`: `:hold` is `:once` until step n, then n − 1 for ever after; before the start (step < 0) nil, as `:once`. A one-frame file: 0 for any step ≥ 0.
- Preset: choices `[:loop :once :hold :bounce]`, `:labels {:loop "Loop" :once "Once" :hold "Once, then hold" :bounce "Bounce"}`. ★ `:hold` sits after `:once`, the choice it extends.
- `beats-range` `[0.25 256.0]` (BEYOND's longest stock metronome loop is 150 beats).
- ★ A timeline clip of `:hold` is still one play long (`clip-beats` unchanged): the hold lasts until the clip or cue stops, as BEYOND's freeze lasts until the cue stops.
- Converter shape: `:playback :hold` (a keyword), `:beats` a finite number in 0.25..256. No new saved field; a show saved without `:hold` draws as before.

| Input (120 frames) | Output |
|---|---|
| `:hold :fps 30`, t 1000 ms | 30 |
| `:hold :fps 30`, t 4100 ms or 1e7 ms | 119 (`:once`: nil) |
| `:hold :fps 30`, t −1 ms | nil |
| `:hold`, one frame, t 1000 ms | 0 (`:once`: nil) |
| `:loop :timing :beats :beats 150`, 75 beats | 60; `:beats 300` reads as 256 |

Invariants: `:hold` and `:once` agree for every step < n; an unknown `:playback` still loops; the safety stage is untouched.

## Tests
`laser-show.animation.ilda-test/frame-index-test`, `/hold-draws-the-last-frame-test` (**NEW**: the store's last frame, and the .ild export of a hold cue lit past its end where once is dark), `/ilda-preset-choices-test` (**NEW**); `laser-show.ui-test.preset-param-editor-test/ilda-import-test` (the combo lists Once, then hold and sets it); `effects-pin-test`, `open-sweep-test` (the CDJ show's clip plays `:hold`), `registry-property-test`.

## As built
