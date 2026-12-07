# As built: lane B, one reader each for BPM and the show's loop

Branch `survey-fixes/show-readers`, based on `4da6a4b5` (`survey-fixes/integration`).

## Commits

- `eb03b791` bpm: one reader, ex/bpm, finite and positive, else domains/default-bpm
- `8790ac46` timeline: one loop reader, model/loop-brace and model/loop-of
- `edb0dc6c` timeline: cue-timing/finite for the hand-made finite checks
- `dcaa99e3` refactor: deslop survey-fixes/show-readers

## What changed

- **BPM:** `ex/bpm` (`state/extractors.clj`) is the reader: `[:timing :bpm]` when it is finite and positive, else `domains/default-bpm`, hinted `^double`. These now call it: `show_time` (2), `show_clock` (3), `link`, `vibes/engine` (`bpm-of` is gone), `recording` (4), `shows/visible-ids`, `frame_service`'s global context, `zone_patterns/schedule-style`, `zone_maps`' map switch, and the contact sheet's own tick timing. Fns that take a bpm lost their `or`: `recording/clock-step`, `replay/pulses-at` and `look-ctx`, layout's time ticks, `time/elapsed`'s hand-built fallback, `tc/show-seconds` (`(or locked global-bpm)`, the named chain), the inspector, the tempo label, the now-playing bar, the Shows table's approx cells and `subs/now-playing-show`. `djlink-beat`'s 3-arity, which passed a nil global BPM, is gone. `cue-bpm` stays the named chain.
- **Loop:** `model/loop-brace` and `model/loop-of` are public now, moved from `recording.clj`. They're used by recording, replay (`loop-span` is gone), layout (`content-beats`, `end-beat`, `hit-test`), `model/loop-inside`, `frame_service`'s window wrap, and the editor (the lane tint, the ruler band, the drag gesture and the inspector's "loops" summary).
- **Finite checks:** model's `finite?` (gone), `valid-pass?`, `finite-span` and `finite-numbers?`; replay's `finite-point?`; recording's `finite-sample?`; quantize's `positive?` and `:amount`. The checks on primitive doubles in recording (the fader fold and the zoom) stay.

## Tests

Red first (commit bodies have the details):
- BPM: `extractors-test` (new), `show-time-test`, `engine-test`, `recording-test` and the new bad-BPM case in `open-sweep-test` gave 20 failures and 5 errors. In the sweep, ##NaN and ##Inf failed `[:show-clock-status]`, and text threw in `show-time/step`.
- Loop: `replay-test`'s loop-seam case had 3 failures (a ##NaN or ##-Inf start, or an ##Inf duration, still looped). `layout-test`'s new bad-loop case had 7 failures and 2 errors.

Green at `dcaa99e3`:
- **Unit:** state.extractors, animation.show-time, animation.time, vibes.engine, vibes.rotation, timeline.{recording, recording-count-in, recording-spans, recording-property, recording-walk, transport-walk, playback, replay, layout, timecode, shows, model, quantize, takes, takes-walk, takes-pin}, input.link, subs, state.core, services.{show-clock, show-clock-replay, frame-service, cdj-follow, reproduction, open-sweep}, routing.{zone-maps, zone-patterns, legacy-shows, zone-shows}, events.{recording, shows, timeline}-handlers, the visual-editor timeline gesture and inspector tests, show-table, test-support.contact-sheet. The walks ran at their default seeds.
- **UI, headless:** ui-test.timeline-editor-test (44 tests), now-playing-test and shows-tab-test (17).
- kondo on `src test` at warning level: 0 errors, 0 warnings. Reflection check passed at the baseline.

## Contact sheets

These are in `debug-output/` (gitignored). Script: `debug-output/sheets.clj`, which plays the "timeline" fixture show's cell [0 0] as a grid cue and as a library show.
- `timeline-cell-before.png` and `-after.png`, `timeline-show-before.png` and `-after.png`: byte-identical. At a good BPM the frames don't change.
- `timeline-show-nan-bpm-before.png` is dark in every row and column. `timeline-show-nan-bpm-after.png` is byte-identical to `timeline-show-before.png`: at ##NaN the show plays at 120 BPM. The sheet's own tick timing read the BPM the old way before, so the dark "before" sheet is the NaN reaching the tick, not only the render.

## Deviations

- The reader also treats 0 and negative values as bad (finite **and positive**), as `persistent/opened-bpm` already does: a 0 BPM divides by zero in ms-per-beat.
- `zone-patterns-test`'s "no tempo: at once" case for a state BPM of 0.0 now expects the next beat: 0 reads as the default. `zone-maps/switch-at`'s own "no tempo" guard and its test stay.
- `state.extractors` now requires `state.domains`, which requires `state.core`. So `timeline/` and `routing/` load `state.core` transitively, as `vibes/library` already did. kondo's pure-code rule checks direct requires only, so it passes. The other choice was a second home for the 120.0.
- `frame_service`'s window wrap takes the loop's length as `end - start` from `loop-of`. For a loop whose numbers aren't binary fractions this can differ from the raw `:duration` by an ulp.
- Small behaviour changes: an on loop with bad numbers now gets the end marker drawn (it plays to its end). `loop-inside` leaves a loop with a non-positive duration alone.

## Left

- `shows.clj`'s `fallback-bpm` and `usable-bpm`: `row` asks `duration-s` with a nil BPM on purpose, and the seconds of the approximate case are thrown away. Making the argument required needs `row` reshaped.
- `subs/now-playing-show`'s and `tc/show-seconds`' locked-tempo checks (`number?` and `pos?`, or none). `playback/cue-bpm` is the finite one; `timecode` can't require it (cycle), and `subs` would need a require that lane C's `ns` edit owns.
- The inspector's loop fields keep `:or {start 0.0 duration 4.0}`. `cue_timing/update-cue-timing` reads the loop itself, because `animation/` can't require `timeline/`.
- `persistent/opened-bpm` has the reader's rule written out a second time; it could share one fn with `ex/bpm`.
- `modulation_diagnostics`' `bpm 120.0` is a REPL tool's sample value.
