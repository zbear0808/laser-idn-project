# Diff review 08: animation, timeline, routing, vibes, services

**Status:** Review (2026-12-28)   **Last verified against:** a81e778e8

**Verdict: fix first**, for finding 1 only (about 10 lines in one test). The safety parts are sound.

## The two questions

**1. The regrouped `test_pattern_pin.edn` (D3): as strict as the old one, and stable.** *Ran*
- The new golden equals the group hashes worked out from the **old file's** 1,090 cases. Today's code also equals the old file case by case. So nothing was re-recorded from changed output.
- I changed each of the 1,090 old entries one field at a time (point count, bits hash, metadata, reports, an extra element). Every change altered its group's value: 0 missed. A dropped or added case changes the group's count.
- Two separate JVMs, and two runs inside each, gave the same hashes. The entries hold only numbers, strings, keywords, UUIDs, nil and collections of them, whose hashes don't depend on the run.
- Unchanged: the comparison is skipped off arm64, as before. The two tests that run on every CPU are untouched.

**2. `packed-producers-draw-as-before-test` and its stress rig: no safety check was lost.** *Ran*
- The stress rig has no `:safety` zone and no calibration, and its frames are already clean. I put the old test and its golden back and broke `src/` three ways: `guard-safety` without `apply-safety`, calibration skipped, `sanitize-frame` returning its input. **The old test stayed green on all three.**
- The tests that stay go red on each: `multi_engine_test` (`safety-runs-after-projector-effects-test`, `failing-safety-sends-an-empty-frame-test`, `budget-fill-runs-before-safety-zone-test`), and `frame_rules_test` with `frame_rules_frame_test` (which also holds the packet bytes, on every CPU).
- What it did hold alone is finding 1.

## Findings

### 1. The new preset test leaves out Layered Waves without saying so. Should-fix, *Ran*
- `test/laser_show/animation/effects_coverage_test.clj`, `every-preset-param-changes-output-test`: `:when (not= :abstraction preset-id)`. The name and the namespace docstring say every preset. F1 asked for this test before the deletion, and `:abstraction` has 99 params, 350 lines of the deleted golden.
- **What now goes unnoticed**, each red in the old test and green in `abstraction_test`, `effects_coverage_test`, `effects_pin_test`, `idle_keys_test` and `registry_property_test`:
  - `animation/abstraction.clj` `blank-keys`: `[1 2 3]` to `[1 2 2]` (layer 3's Gaps never read);
  - `animation/abstraction.clj` `angle`: the Y turn's speed ignored (`:rot-y-speed` never read).
- **Fix:** drop the `:when`, and give the preset a base where every param matters. I ran this: baseline green, and both breaks red.

```clojure
(def ^:private busy-abstraction
  (into {:use-z? true :rot-x 30.0 :rot-y 20.0}
        (for [bank [1 2 3] axis ["x" "y" "z" "m"]]
          [(keyword (str "b" bank "-" axis "-amp")) 0.2])))
;; in preset-base's case:
    [:abstraction :use-z?] (dissoc busy-abstraction :use-z?)
    (if (= :abstraction preset-id) busy-abstraction {})
```

(Leave the comment line out of the code.)

### 2. A red test-pattern group doesn't name the case. Nit, *Read*
- `test/laser_show/animation/test_pattern_pin_test.clj`, `test-pattern-as-recorded-test`: a failure gives two hashes for up to 144 cases. When both the layers and their old builder go through the same broken chain, `projector-frame-as-drawn-from-the-vector-builder-test` stays green and doesn't name it either.
- **Fix:** say in the failure message that the per-case golden is `test_pattern_pin.edn` at `b011aba79`, or leave it. Nothing goes unnoticed.

### 3. Small leftovers. Nit, *Read*
- `keyframes_test.clj` `eval-keyframe-no-keyframes-test` repeats `modulation_test.clj` `eval-keyframe-empty-keyframes-test`, which F3 listed for deletion. Delete the second.
- `effects_coverage_test.clj` `preset-candidates` destructures `default min max choices` and uses none of them. Keep `type`.
- The same test puts `GHOST.ild` in the shared ILDA store and leaves it there. Add `(use-fixtures :each ilda-support/with-empty-store)`, as `sent_frames_golden_test` does.
- `plans/2026-12-23-friendly-abstracts/00-plan.md:48` (In progress, P3 to come) uses the deleted `frame_packed_golden.edn` as its check that Layered Waves draws the same. Name `effects_pin.edn` and finding 1's test there.

### 4. Trailers, for the integrator. Nit, *Ran*
- `scripts/check-trailers b011aba79 a81e778e8` warns about `0666c1877` (events lane: `projector_handlers_test`, `show_lock_test`), which has no `Safety-reviewed:`. Put one in the landing merge's message. `e1ddc1acf` gets no warning, and its message names the stress-rig stages and Grid Warp, as the report asked.

## The cuts I checked

| Cut | How | Result |
|---|---|---|
| F1 | above | finding 1; the rest held |
| F2 | *Read* | the table has a row per level and the disabled item; the group-effects test stays |
| F3 | *Ran*: `:driver` ignored by `eval-keyframe` | red in `keyframes_test` |
| F4 | *Ran*: compared both files | as reported: 101 of 229 effect groups compared, all equal; 0 of 42 calibration groups |
| F5, F6, F8, F11, F12 | *Read* | what the report says stays is there, `COMPOSE_FUZZ` and the fit guard's walk included |
| F7 | *Read* | `normalize-takes-examples-test` holds both `identical?` checks |
| F9 | *Ran*, the look, BLACKOUT, fader and pulse parts the report hadn't broken: 7 breaks | all red in `replay_test` |
| F10 | *Ran*: rotation's clamp dropped on each of its 3 paths; a mesh point outside the field held at the edge, both axes and y alone | all red (`effects_pin`, `warp_test`) |
| F13 | *Read* | rows moved as asked; `rest-is-rest-test`'s cases are in `target-at-test` and `cue-steps-fallback-test` |
| Moved from events | *Read* | `:curve`, `:insert-shape`, `:clear` and `:set-clip-modulation` have their tests in `automation_test` and `model_test` |

kondo on `src test`: 0 errors, 0 warnings. No name of a deleted test or file is left in `src/`, `docs/`, `.agents/`, `scripts/` or `test-resources/`. `vibes/` has no change.

**Not lost, but uncovered before and after** (no action asked): a Fixed Multiplier with a wave other than sine in `abstraction.clj`, and `eval-keyframe` sorting its keyframes. The old tests stayed green on the first, and the deleted keyframe tests only used sorted ones.
