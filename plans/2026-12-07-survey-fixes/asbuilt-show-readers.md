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

## Fix round 1 (after CI run 47874941511 and the quality and correctness reviews)

Merged `survey-fixes/integration` at `ef1c2b31`, then again at `0e6d42dd`. Neither merge had a conflict.

**Commits**
- `a544e6b1` test(zone pads): a state BPM of 0 waits for the next beat in the handlers too
- `0582d9ab` tempo: one reader of a usable BPM, cue-timing/tempo
- `b469ebc2` loop: the clock, Play, now-playing and Record read model/loop-of
- `6d48ca1c` timeline: one empty-loop def, model/empty-loop
- `2f416b7f` test(frame-service): a loop that doesn't play doesn't wrap the windows
- `69ff339d` timeline: loop-brace refuses a loop whose end overflows
- `0fe90769` docs(zone maps): the tempo is ex/bpm; no tempo comes only from a direct caller

**What changed**
- **CI red:** the "no tempo" case of `zone-maps-handlers-test` and `zone-patterns-handlers-test` now expects the switch to wait for beat 17, for a state BPM of 0 and of ##NaN. `switch-at`'s own no-tempo guard keeps its pure cases in `zone-maps-test` (:211 and :287). A grep of `test/` for "no tempo" and `:bpm 0` found no other case that reads the state's BPM.
- **Locked tempo:** **NEW** `cue-timing/tempo`, finite and positive, else nil. These call it:
  - the readers `ex/bpm`, `persistent/opened-bpm` and `playback/cue-bpm`;
  - in `shows.clj`, `locked-bpm` (now above `tc-range`, and used by `tc-range`, `problem-against` and the CDJ problem) and `usable-bpm`. `fallback-bpm` and its stale docstring are gone;
  - `subs` (the CDJ problem, align and now-playing), `tc/show-seconds`, the editor's readout and tempo label (the label prints `cue-bpm`, which the ruler uses too), the inspector, and `handlers/shows`' `bpm-text`;
  - recording's two refusals, which now share `off-tempo`.
- **Loop:** these now read `model/loop-of` instead of the raw `:enabled?` flag: `show-time/recorded-key`, the Play handler's `start-beat`, now-playing's `:loop?`, and recording's `loop-on?` and `record-reads-position?`.
- **`model/empty-loop`:** one def. Model's `edit-loop`, show-time (its `no-loop` is gone) and the inspector's fields use it. The inspector reads the show's loop when `loop-brace` says it is usable.
- **`loop-brace`:** returns nil unless the end `(+ s d)` is finite too.

**Red first**
- tempo: 9 failures and 1 error in cue-timing-, shows-, timecode-, subs- and recording-test. The UI test `timeline-tempo-readout-agrees-with-the-ruler-on-a-bad-lock` timed out on "Infinity BPM".
- loop: 6 failures, in `show-time-test`'s recorded-show case and `timeline-handlers-test`'s started-past-its-end case.
- loop-brace: 1 failure on `{:start 1e308 :duration 1e308}`.
- The new frame-service case passes at HEAD. With the old `wrap-into-loop` put back locally it fails: 1 failure (an on loop without `:start` wrapped from 0) and 1 error (a ClassCastException on a text `:start`). It goes through `generate-frames-by-zone`'s `:window-beats`. The replay `window` call in `cue-render` uses the same fn.

**Green at the end of the round**
- 30 unit namespaces: 830 tests, 0 failures. They are the zone pads (handlers and pure), cue-timing, show-time, extractors, persistent, the timeline namespaces (shows, timecode, playback, model, layout, replay, recording ×3, transport-walk), subs, the timeline, shows and recording handlers, frame-service, open-sweep, show-clock, the inspector, gesture and show-table tests, vibes.engine and link. The walks ran at their default seeds.
- UI, headless: timeline-editor, now-playing, shows-tab and shows-cdj-views (68 tests).
- kondo on `src test` at warning level: clean. Reflection check passed at the baseline.

**Deviations**
- `handlers/shows`' `bpm-text` also moved to `tempo` (the review didn't list it). It was another `number?`/`pos?` copy that printed "Infinity".
- The inspector's loop fields now show `empty-loop`'s 0 and 4 for an unusable loop, not the raw ##NaN.
- I didn't change `frame_service`'s nit (it hands `pulses-at` the raw `:loop`, which `pulses-at` wraps back into a show). It's harmless, and `pulses-at`'s options are the boundary.

## Left

- `cue_timing/update-cue-timing` (:197-199) has a third copy of `loop-brace`'s rule; it agrees. `loop-brace` could move down into `cue-timing`, as `default-bpm` did, with `model` and the clock both calling it. That's a later plan.
- The inspector reads the raw loop flag for its Loop toggle, as the editor's does: the toggle is the saved value.
- `modulation_diagnostics`' `bpm 120.0` is a REPL tool's sample value.
