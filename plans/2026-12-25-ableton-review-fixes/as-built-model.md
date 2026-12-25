# As built: the `model` lane

Branch `ableton-timeline/fix-model`, from df9e9071d.

| Commit | What | Items |
|---|---|---|
| 9fabaa35c | time commands and region edits carry automation | rulings 1, 2; M1, M11, S1, UI-B2 |
| 0435d7cbf | a fader pass reaches its end, holds its last value, keeps a still fader | rulings 3, 4, 5, 9; M2, M3, M4, M8, S6, UI-S1 |
| a0d494993 | `:simplify` | ruling 8 (the edit); M7, S2 |
| cb8b2b445 | Master curves play as drawn; nothing reads the old curve items | rulings 6, 7, 13; M5, M6, M10, M12, M13, S3, S5, S7, S8, S9 |
| a48f64e73 | `docs/RECORDED_SHOWS.md` | M9, S11 |

## How each works

- **Ruling 1, 2.** New `timeline/envelope_ranges.clj` (pure). A region clip has `:envelopes {track-id {effect-id {key [run]}}}`, a time clip `:master {slot [run]}` too. A stretch with only automation gets a row with no items, so `clipboard/region-clip` keeps it. `valid-clipboard-region?` checks both, and `:paste-time` now asks it.
  - Inserted silence holds the value it was put in at, so what plays before and after is unchanged. M1's table has `[0 12 20]` for Hue after Insert Silence; it is `[0 4 8 12 20]`, the two new points holding the split segment's value.
  - A clear or a Delete Time no longer drops the last value: a fade to dark inside a deleted stretch leaves what follows dark, where it used to come back bright.
  - Neighbouring clips moved together read all their stretches before any is written; one used to overwrite the next one's.
  - Found and fixed: Duplicate and Paste Time put clips on the first track when that track had none in the span.
- **Ruling 4** is `:hold-end? true` on `:replace`, sent only by a fader pass. A parameter touch keeps the old values at its edges (C-4.6).
- **Ruling 5** is literal: "points in the span". See the question below.
- **Ruling 8.** `thin` and `thin-epsilon` moved to `param-curves`; `replay/thin` and `replay/thin-epsilon` are one-line names for them until the editor lane's two callers change.
- **Ruling 13.** Normal form drops items of type `:automation`. `param-index` is `{effect {key points}}`, from `automation/track-envelopes`, which `param-value-at` reads too (S3).

## Goldens and fixtures

- `replay-golden.edn`: 15 rows, 4.25 to 7.75, `:slider-2` only (ruling 7). It now equals master's golden at 4.0 to 11.75; the other rows differ from master's only by the hold rule.
- `automated-frames-golden.edn`: unchanged, green.
- `recorded-show.edn`: the Faders track's empty Take 1 is gone.

## Scorecard (macOS arm64, other JVMs busy; it counts bytes, not time)

`tick-show`'s fixture still kept its fader curves in items that play nothing, so its 145,116 measured no dimmer: the "lowered by Q-A1/Q-A3" note was wrong. I moved them to the Master first, then measured both readers.

| Metric | Before | After |
|---|---|---|
| tick-show, old fixture | 145,116 | - |
| tick-show, curves on the Master | 191,444 | 191,469 |
| tick-show-param-curves | 230,766 | 230,766 |
| tick-show-plain | 136,583 | 136,583 |
| tick-recording | 175,276 | 175,244 |

The baseline is raised to 191,469 for the fixture. No speed claim.

Contact sheets (`debug-output/`, not committed): `master-shapes-before.png` and `master-shapes-after.png`, a circle under Intensity `[[0 1 0.9] [8 0] [8 0.2 :step] [12 1]]`. Before, straight fades; after, the bend falls fast and the step holds 0.2 to beat 12.

## Tests

Red runs: 133 failures (region), 7 (recording, model), 9 (automation), 8 and an error (replay, automation, model). Two of the 9 were `automation-test` run alone missing the colour effects; it requires them now.

Green, focused:
- Every `timeline.*` namespace.
- `services.{show-clock-replay,frame-service,open-sweep,offline-render,show-clock}`, `animation.show-time`, `state.persistent`, `routing.targets`, `subs.timeline`.
- `events.{timeline,recording,shows}-handlers`.
- `comments`, `docs`, `or-defaults`, the reflection check.
- Headless UI: `timeline-automation`, `timeline-record`, `timeline-editor` (83 tests).

Red until the merge: `inspector-test`, 5 failures in 3 tests (below). kondo has one warning, in the editor lane's `gesture.clj:100` (`hit`), there at the base.

Not run: the full suites, 200-seed sweeps, timing tests.

## Outside my files

`test/laser_show/events/recording_handlers_test.clj`: one test used an `:automation` item, which normal form drops. It checks the Master's curve instead. No lane owned the file.

## Not done

- S5's own type for the overlay's spans: ruling 13 keeps `:automation`.
- S19: `recording-takes/pass-spans` is still test-only; its tests need private folds.
- The overlay (`fader-spans`) doesn't draw a still fader that will be written: it isn't given the show's points.
- Read, not run, older than this branch: the time commands shift a take lane's clips but not the take's `:spans`, and don't split a lane clip that crosses the edge.
- A tension segment cut in the middle keeps its tension after the cut, so its bend there is close, not exact. Both edges are exact.

## For the editor lane and the integrator

1. `inspector_test.clj`: drop `:c` from `take-cue` (lines 63, 70; line 81 then expects 3 clips) and delete `param-curve-keeps-its-owners-card-test`.
2. `gesture.clj:378`: `(curves/thin (mapv vec samples) curves/thin-epsilon)` with `laser-show.animation.param-curves` as `curves`; the Simplify handler sends `:simplify`. Then delete `thin` and `thin-epsilon` from `replay.clj`.
3. `handle-paste-region` (`events/handlers/timeline/region.clj`) does nothing when `pasted-ids` is empty, so pasting a stretch with only an envelope is ignored. Test `(seq lanes)` instead.
4. After the merge: drop `automation/driving`'s `_k`.

## Question for the owner

A fader held still while a fade crosses the pass with no point inside it (`[[0 1] [32 0]]`, pass 8 to 16): the held value is heard but not written, by ruling 5's words. Write it there too?
