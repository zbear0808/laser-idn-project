# As built: lane `del-pure-views` (consolidation D1)

**Branch:** `consolidation/del-pure-views`, from `7d1bb437`. **Net:** src −376 lines (35 added, 411 deleted), test −121 (72 added, 193 deleted).

## Commits

| Commit | What |
|---|---|
| `7c5ccf50` | refactor(animation,routing,vibes): delete `can-add-group-at-path?`, `effects/effect?`, `targets/badge-text`, `rotation/settings` and `zone-remap/run-stage`. `zone-reaction?` becomes a private helper in `reactions-test` |
| `b48b2f09` | refactor(routing): delete the re-exports `rig/normalize-target` and `zone-maps/pin`. `pin-test` moves to `targets-test` |
| `90869347` | refactor(animation): 03 F9. `ms->beats`, `bpm->ms-per-beat`, `square-wave-normalized`, `oscillate`'s 3-arity and its `:square`/default branches go. The five wave helpers that only `oscillate` used become its `case` arms |
| `236320b0` | refactor(animation): delete `apply-effects-one-by-one`. Its two tests reach the fallback through `apply-effect-chain`, with `compose-pairs` made to throw |
| `5a110bb3` | refactor(timeline): delete `recording?` and `replay/sources`. `takes/subtract` moves into `takes-walk-test` as `spans-minus` |
| `4e8c668c` | refactor(timeline): delete `model/parent-track`, `flatten-visible-tracks` and `quantize-items`. Also fixes the quantize ns docstring and `plans/2026-12-04-param-automation/00-overview.md:84` |
| `f748f12c` | refactor(views): delete `gesture/cancel`, `driver-fields` (its props list moves to `grid-cells`' docstring), `cycle-rows`, the `fold-text` alias, and `parse-payload`/`encode-payload` |
| `360f4cb6` | chore: delete `experiments/`, its reflection-baseline line, its AGENTS.md row and the two skill mentions |
| `7501eed6` | docs: README:81 (Zone Selector) and :124 (Gamepad), QUICKSTART:45 (Scan), and the `preset_bank.clj` docstring (Abstract) |
| `04c14e85` | refactor: deslop (`pin-test` uses `left-right` directly) |

## Tests run (all green)

- Unit tests:
  - `animation.chains-test`, `effects-test`, `routing.targets-test`, `zone-remap-test`, `vibes.reactions-test`, `rotation-test`: 117 tests.
  - `routing.rig-test`, `zone-maps-test`, `compose-test`, `targets-test`: 106 tests.
  - `animation.effects-pin-test`, `modulation-test`, `time-test`: 81 tests.
  - `animation.effects-test`, `effects.points-test`: 39 tests.
  - `timeline.takes-test`, `takes-walk-test` (default seed), `recording-test`, `replay-test`: 80 tests.
  - `timeline.model-test`, `layout-test`, `quantize-test`: 93 tests.
  - `gesture-test`, `zone-pattern-editor-test`, `drag-drop-cell-test`, `routing.zone-patterns-test`: 34 tests.
  - `docs-test`, `comments-test`: 14 tests.
- UI tests, headless:
  - `hidden-cell-drop-requires-its-live-source-test` and `timeline-escape-cancels-drag`: 2 tests.
  - `ui-test.projector-drivers-test` and `ui-test.setup-dialogs-test`: 37 tests.
- kondo `src test` at warning: 0 errors, 0 warnings. `clj -M:mac-arm:reflection` passed with 43 warnings, each file at its count.
- **Frames.** No contact sheet was made. This branch only deletes code, except the `oscillate` inline. For that one, the old and new `oscillate` agree bit for bit (`doubleToRawLongBits`) on 200,012 phases per waveform: 0, −0, 1, −1e-20, −1e-17, Inf, NaN, 1e300, and random values in −10..10. The effects pin, which covers `:sine` modulators, is green.

## Deviations

- **`period->frequency` is kept.** The D1 table lists it, but `time/calculate-loop-phase` calls it, so it isn't dead. 03 F9 doesn't list it.
- **03 F9 is done only in `time.clj`,** as the brief says. Its "Also" items are in `modulator_evaluators.clj` (`calculate-loop-mode-phase`, and `eval-sine`/`-triangle`/`-sawtooth`) and are left alone.
- **The sawtooth arm keeps its second `u/fmod`.** `fmod` of a tiny negative phase gives 1.0, and dropping the second `fmod` would change that edge case.
- **Two skill files were edited, though this lane doesn't own them:** `.agents/skills/clojure-practice/SKILL.md:54` and `review-plan/SKILL.md:32`. `docs-test` (`instruction-paths-exist`) fails once `experiments/` is gone. 05 F2 prescribes the same edits.
- **README:124 names Settings → Gamepad.** That card comes from `consolidation/gamepad-switch`, which is on `consolidation/integration` but not in this branch's base.
- **`rig-test`'s `normalize-target-test` is deleted, not moved.** Every assertion in it repeats `targets-test/normal-form-test`. Its two `key-refs` assertions stay, as `key-refs-test`.

## Left

- The colour wrappers wait for overview Q1. `pass-spans` and `invariant-violations` are kept. `modulation_diagnostics` belongs to tech-debt/05 P3.
- 03 F10's other three re-exports (`rig/key-refs`, `rig/zone-index`, `zone-maps/zone-lane`) still have src callers.
- The callgraph prototype wasn't run. Callers were re-checked with `rg` at HEAD. Nothing under this lane's src changed since `998732ea`.
