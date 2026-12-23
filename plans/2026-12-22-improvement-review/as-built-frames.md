# As built: the frames lane (1.1, 1.10, 1.15)

**Status:** Done (2026-12-23)   **Branch:** `improvement-review/frames`, from `35b3104f`

| Item | Commit | What changed |
|---|---|---|
| 1.1 | `1a1b446d` | `frame_service.clj`: `faders/master-only?` cells end the effects grid's point chain, on the live grid and under a show's own look. The safety stage is untouched and still runs later, in the engine |
| 1.10 | `2ea88ca0` | The preset memo gives each slot after the first its own Frame over a cached picture's points (`frame/twin`, NEW), kept from tick to tick |
| 1.15 | `74aa4eb5` | `:modulator/retrigger` restarts one run: `cue-timing/request-restart` and `restart`, `chain-paths/play-key-of-edit` (all NEW). The button says "Restart all" on an effect cell |

## Red runs
- 1.1: `a-master-cell-runs-last-test`, 6 of 7 failed.
- 1.10: `equal-items-of-a-cached-preset-each-draw-test` failed for Text, ILDA and one item id used twice.
- 1.15: `a-modulators-retrigger-restarts-its-own-cue-test`, 9 of 16 failed. The UI test was red before the change too, but only because the button had no id.

## Checks
- Unit, focused: the namespaces of each touched file, plus recording, history, show lock, dark contract, one-at-a-time, docs and comments (511 tests; one failure, a docstring over its limit, fixed and re-run green).
- UI, headless: `laser-show.ui-test.modulator-editor-test`, 28 tests, green.
- kondo on `src test`: 0 warnings. Reflection check: passed, baseline unchanged. That check ran before a last docstring-only edit.
- Not run, as lanes don't: the full suites, sweeps, timing tests.

## Allocation scorecard (bytes per call, macOS arm64)

| Metric | Before | After 1.1 | After 1.10 |
|---|---|---|---|
| tick | 436,910 | 437,383 | 437,702 |
| tick-show | 167,896 | 168,832 | 169,151 |
| tick-recording | 180,579 | 181,051 | 181,372 |
| tick-ilda | 36,790 | 36,791 | 37,182 |
| tick-show-plain | 142,431 | 142,430 | 142,750 |
| tick-static-200 | 435,477 | 435,477 | 435,797 |
| text-still-hit | 2,738 | 2,738 | 2,738 |

All within their baselines, which stay as they are. 1.1's cost grows with the number of lit effect cells. Not re-run after 1.15, which only changes a run's restart. No timing was measured.

## Contact sheets
In this worktree's `debug-output/` (gitignored), made by the scripts beside them:
- `master-set-color-before.png` and `-after.png`: the Master at 25 % at [0 3], a white Set Color after it. Full white before, a quarter as bright after, in every render and sent row that draws.
- `master-hue-shift-before.png` and `-after.png`: the same file, byte for byte.
- `equal-text-before.png` and `-after.png`: two equal texts, one to everyone and one to the left half. Laser 2 gains the second picture; no other row changes.

## Decisions and limits
- A cell that holds a Master and another effect keeps its place, as 03 Q1 says, so a colour lit after it still escapes the fader.
- A recorded fader 1 curve dims in the show's look, before the live grid. By reading, a live Set Color cell still undoes that dim. Not tested, not changed.
- The restart travels as the intent's `:seek` (`:restart? true`), not a new key, so the end fence (`position-ids`) and the recorder's jump detection need no change.
- A restarted grid cue glides onto the global beat, as a press's start does.
- Retrigger does nothing for a cue that isn't playing or that follows timecode.
- Calibration effects run on the global clock with no cue of their own, so their button says "Restart all" too. D3 names only the effects grid.
- `git stash` was used once, for the 1.10 "before" sheet, before the integrator's note. The stash is empty and both earlier commits were checked: only this lane's files.

## Requests for other lanes
- **state**, `state/domains.clj`, the `:active-cues` doc: `:seek {:id uuid :beat double}` becomes `:seek {:id uuid :beat double :restart? bool}`.
- **views**, `views/tabs/effects.clj`, `:empty-hint`: "Effect cells change every playing cue. The Master always runs last. Double-click one to start" (fit it to 1.13's new gesture).
- **integrator**, `README.md:90`, after "wired to the intensity fader": ", which dims whatever the other cells do".
