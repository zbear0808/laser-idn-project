# Test review 03: animation, timeline, routing, vibes, services

**Status:** Review (2026-12-26)   **Last verified against:** 1bee69153

## 1. Summary

The area holds 36,073 lines of Clojure and 5,213 lines of `.edn` in the test folders: 41,286 lines, 1,535 tests, 55.1 s in CI's unit run.

| | Lines | CI seconds |
|---|---|---|
| Could go, net of what replaces it | **about 2,940 (7 %)** | **about 5 of 55** |
| of that, golden and fixture data | about 1,520 | |
| of that, Clojure | about 1,420 | |
| Owner question, not counted (§ 3) | up to about 1,850, golden data of a safety test | 0 |

**What I read:** every pin, golden and "as before" test in full; `modulation`, `keyframes`, `effects`, `fit_guard`, `frame`, `replay`, `zone_routing_integration`, `reproduction`, `rig_shows` and `chain_cache` nearly whole; large parts of `model`, `recording`, `show_clock`, `frame_service`, `show_time`, `engine`, `compose`, `shows`, `layout` and `item_tree`. That is roughly half of the lines. For the rest I read the test names and sizes only, so this is a floor for the redundancy pass.

**Two things explain most of it.**
1. Pins recorded for the packed-frame refactor (2026-12-20 and 21) are still here after it landed. Four of them, and the test pattern's golden, say `:arch "aarch64"` and **check nothing in CI**, whose unit run is on x64 Linux: they print "not checked" and pass in 0 to 7 ms. They only run on the owner's Mac.
2. January to October tests of keyframes, modulators and zone routing were kept when tables for the same rules were added next to them.

The newer timeline, vibes and recording tests are mostly good: small worlds, one rule each, few copies. The top rows of `tests.edn` gave no convert or shrink (§ 3).

**How I checked:** in a scratch copy of HEAD I deleted the tests below, then broke src in 8 rounds (25 breaks) and ran the tests that stay. Rows marked *Ran* name the break. Clean baseline after the first batch of deletions: 231 tests, 0 failures.

## 2. Findings, largest first

Lines include the helpers and golden data only that test uses. Paths are under `test/laser_show/`.

### F1. `packed-producers-draw-as-before-test` and its golden: convert. High, *Ran*
- `animation/frame_test.clj:197-384` (188 lines) and `animation/frame_packed_golden.edn` (1,116). 0.00 s in CI, because it is skipped there. Kind: refactor pin that has landed.
- Recorded in `8614271de` "so the Frame lanes compare to it". Those lanes are merged.
- **What stays:** `effects_pin_test/effects-as-recorded-test` (every preset, on every CPU, to 1/65536), `strokes_test`, `text_test/frames-golden-test`, `ilda_test` and `ilda_oracle_test`, `svg_test`, `rig_shows_test`.
- **Breaks they caught:** stroke spacing × 1.1, a star's angle, a wave that ignores Amplitude, the ILDA coordinate scale.
- **One break they missed:** a spiral that ignores Turns. `effects_pin` varies only colours and point count, so nothing on Linux notices a preset param that is never read. Before deleting, add the preset version of `effects_coverage_test/every-param-changes-output-test`: about 15 lines.
- The stage cases also run `projector-frame` and `sanitize-frame` on the stress rig. It isn't in AGENTS.md's safety list, but say so in the commit.
- Net: **about 1,290 lines**.

### F2. `zone_routing_integration_test.clj`: shrink to a table. Med, *Ran* in part
- `routing/zone_routing_integration_test.clj:1-280`, plus `services/frame_service_test.clj:50-86` (`test-generate-frames-by-zone-inherits-default`, `-empty-zones-excluded`, 37 lines). Kinds: same rule at two layers; setup far longer than the check.
- 11 tests with whole cue maps check "own target, else track's, else group's, else the cue's". The rule is `targets/resolve-item`, tabled in `targets_test/resolve-levels-test`. The render's use of it is in `frame_service_test`: `union-target-is-one-key-test`, `column-and-show-defaults-reach-items-test`, `target-steps-move-only-inheriting-items-test`.
- **Breaks caught with the whole file gone:** the render ignoring a track's target; a disabled item drawn (by one incidental assertion only, so keep a row for it).
- **Break missed:** a group's effects reaching only its first zone. **Keep `group-effects-applied-across-multiple-zones-test`.**
- Keep that test and one table of about 6 rows. Net: **about 215 lines**.

### F3. Keyframe evaluation tested in two files: delete. High, *Ran*
- `animation/modulation_test.clj`: `interpolate-params-test` (:501) and `eval-keyframe-{basic,multiple-keyframes,period,loop-mode,empty-keyframes,interpolation-modes,backward-compatibility}-test` (:532-689), 176 lines.
- `animation/keyframes_test.clj`: `eval-keyframe-with-drivers-test` (:139), `-full-pipeline-test` (:276), `-interpolation-modes-test` (:296), 109 lines.
- `modulation_test.clj`: `sine-`, `triangle-` and `random-mod-range-test` (:54, :98, :162), 24 lines, which the walk `registry_property_test/every-modulator-stays-in-its-range-test` covers.
- Kinds: same rule at several layers; near-copies; an example a walk covers.
- **What stays:** `interpolation_test` (the curves), the position table and edge tests in `keyframes_test`, `find-surrounding-keyframes-test`, `calculate-interp-factor-test` and the two wrap-around tests.
- **Breaks caught:** once mode never taken, period ignored, clamp and wrap swapped, the curve ignored, a missing key read as 0, a triangle 20 % too tall.
- Keep the two "no keyframes gives nil" lines. Net: **about 306 lines**.

### F4. `effects_bits.edn`: delete. High, *Ran*
- `animation/effects_bits.edn` (275 lines) and `animation/effects_bits_test.clj:347-354`. Kind: refactor pin that has landed.
- It is the vector code's golden, kept beside the Frame golden. The test first checks today's hash against `effects_bits_frames.edn`, then the same hash against this file for the groups whose case count matches.
- I compared the files: of its 271 groups, **101 are compared, all 101 equal the Frame golden's value, and the other 170 (every calibration group among them) are compared with nothing.** So the second check can't fail unless the first does.
- What stays: `effects_bits_frames.edn` and its check. **283 lines**.

### F5. Position modulators tested through `set-color`: delete. High, *Ran*
- `animation/effects_test.clj:39-183`, 8 tests, 145 lines, from January (`d88bfc139`). Kind: one rule tested once per caller.
- **What stays:** `modulation_test/position-{x,y,radial}-mod-test`, `point-index-mod-test`, `angle-mod-test`, and `effects_pin`, which runs a pos-x, radial, index and angle modulator on every numeric param of every effect.
- **Breaks caught:** `:pos-y` reading x; `:radial` reading x.

### F6. The fit guard's old copy: delete. High, *Ran*
- `animation/fit_guard_test.clj`: `thin-takes-out-the-points-it-did-test` with `mask-as-before` and `thinned-as-before` (:365-443), `guard-invariants-test` (:352) and `guard-as-recorded-test` with its recorder and `fit_guard_golden.edn`. 124 lines, **4.6 s: nearly all the time this report saves**.
- Kinds: refactor pin; a walk's twin. `a-frame-guards-into-a-frame-test` runs the same `guard-holds` on the same random frames, with a seed variable the nightly sweeps, plus `thin-holds`.
- **What stays:** that walk and the `thinning-*` examples.
- **Breaks caught:** points taken from the start of a run instead of spread, the corner limit moved, the remainder given to the wrong run.

### F7. Pin of a show with no takes: delete. High, *Ran*
- `timeline/takes_pin_test.clj` (27) and `timeline/pre_takes/show.edn` (63). Kind: refactor pin, and a legacy fixture, which AGENTS.md § No Users Yet says not to keep. Its frame golden is already gone.
- **What stays:** `model_test/normalize-takes-examples-test` ("a show with no takes: the same map", and the recorded show) and `normalize-timeline-cue-idempotent-test`.
- **Break caught:** `normalize-timeline-cue` always returning new vectors. **90 lines**.

### F8. `reproduction_test.clj`: delete. High, *Read*
- `services/reproduction_test.clj`, 90 lines, from February. It renders a spiral and a star, checks every number is finite, then **prints** the star's points. It asserts nothing about the bug it names.
- **What stays:** `registry_property_test/every-preset-draws-in-range-test` and `frame_concatenation_test/frames-join-into-one-frame-test`. A NaN from either preset or from the join fails them.

### F9. The replay's own golden: delete. Med, *Ran* in part
- `timeline/replay_test.clj:438-459` and `test-resources/recorded-shows/replay-golden.edn` (65). **87 lines**. Its text says "the hand-worked tables above are the oracle".
- **What stays:** those tables, the `REPLAY_FUZZ` walk against live stamps, and `frame_service_test/replay-show-frames-golden-test`, which plays the same show to frames.
- **Break caught:** a press held 0.3 beats too long (`loop-seam-test` and the walk). I didn't break the look or the fader part.

### F10. Old formulas kept beside the new ones: delete. Med, *Ran*
- `animation/effects/shape_test.clj:426-475` (`rotation-hoist-matches-per-point-trig-test`, 50 lines). Stays: `effects_pin`. Breaks caught: the sign of the sine, on the constant path and on the per-point path.
- `animation/warp_test.clj:198-221` (`a-finite-point-goes-through-a-mesh-as-it-did-test`, 24 lines). Stays: `mesh-xy-test`, `resample-mesh-keeps-the-warp-test`, `grid-warp-moves-points-by-its-mesh-test`. Break caught: a wrong corner in the blend. Grid Warp is a calibration effect, so say so in the commit.

### F11. Compose: the old join and the arm64 golden: delete. High, *Ran*
- `routing/compose_test.clj`: `old-show-draws-the-same-points-test` with `old-frame` (:350-373), and `pictures-compose-as-recorded-test` with its digest and recorder (:768-805), 58 lines, plus `compose_golden.edn` (2).
- **What stays:** `pictures-compose-into-frames-test`, a walk on the same cases with an expected value worked out in the test, on every CPU, and the `example-*` tests.
- **Break caught:** a half's y not scaled.

### F12. The "from packed presets" runs: delete. High, *Ran*
- `routing/rig_shows_test.clj:137` (13 lines, 0.30 s), `services/frame_service_test.clj:1074` and `:1217` (13 lines, 0.03 s), and `with-packed-presets` in `test_support/rig_shows.clj:87` (12). **About 38 lines**.
- They replay three goldens with every preset's frame passed through `frame/from-vectors`. Presets now return Frames, and `from-vectors` returns a Frame as it is: for all 12 presets the result was `identical?`. So each repeats the test above it.

### F13. Small ones. Low, *Read*

| Where | What | Net lines |
|---|---|---|
| `animation/chains_test.clj:141-237` | `collect-descendant-ids-test`: 6 trees for one recursion. Keep not a group, an empty group, one mixed nested tree | 65 |
| `animation/item_tree_test.clj:421-447` | `calculate-selection` again through each argument form | 20 |
| `routing/rig_shows_test.clj:120-136` | tests the helper that draws a mismatch sheet | 17 |
| `timeline/model_test.clj:105-117` | `insert-track-resolves-folders-and-fallbacks-test` repeats `insert-track-test` (:37). Move its `[]` row | 12 |
| `animation/effects_test.clj:833-839` | `envelope-outside-a-clip-chain-is-inert-test` repeats `no-automation-leaves-the-params-as-they-are-test` | 7 |
| `routing/target_steps_test.clj:108-115` | `rest-is-rest-test` repeats `targets_test/cue-steps-fallback-test` | 8 |

About 130 lines.

## 3. Keeps

**Owner question, not a proposal.** `animation/test_pattern_pin.edn` is 1,895 lines, a line or two per case, and CI never compares it (arm64 again). On every CPU, `layers-as-the-vector-builder-drew-them-test` and `projector-frame-as-drawn-from-the-vector-builder-test` check the layers and over 1,000 projector frames. It is a safety test, so its golden changes only with the owner's yes. Hashing it per group, as `effects_bits_frames.edn` does, would take about 40 lines and compare the same cases.

**Look like bloat, but aren't:**
- `effects_pin_test`: the one effects golden that runs on every CPU. F1, F3, F5 and F10 lean on it.
- `effects_bits_frames.edn`: the only record of the multi-effect chains and calibration chains, though on arm64 only.
- `frame_ops_test` and its golden: runs on every CPU, on random params the pin doesn't have.
- `safety_as_before*`, `safety_frame_test`, `safety_test`: safety stage.
- `rig_shows/golden.edn`, `steps-golden.edn` and the six shows: the one check from a saved file to every laser and preview cell.
- `chain_cache_test` beside `chain_cache_walk_test`: the examples check that a hit happens; the walk only that a hit draws the same.
- `recording_test` beside `recording_walk_test`: the examples name exact spans; the walk checks invariants.
- `engine_test` beside `engine_fuzz_test`: the same reason.
- `rgb-curves-read-their-luts-as-before-test`: calibration, and the interpolation between levels is only there.
- The three "leaves the live error status alone" tests (export, offline render, audition): each path binds its own errors.

**Top 25 of `tests.edn`:** all keep.
- `open_sweep_test` × 4 (10.9 s): bad-value sweeps.
- `effects_pin`, `safety_frame`, `test_pattern_pin`, `frame_ops`: pins, above.
- `takes_walk`, `recording_walk`, `transport_walk`, `registry_property` × 2, `scanner_tuning` × 5: walks and seeded properties.
- `ilda_export_test/oracle-reencode-test`: outside files.
- `show_clock_test` × 6: the clock's thread, reload, New and Open, MIDI clock glide, JFR.
- `rig_shows_test/the-contact-sheet-plays-a-cue-as-the-show-clock-does-test`: two render paths compared. The packed run is F12.

The leads behind these rows are private helpers that `modulation_test`, `abstraction_test`, `text_test` and `refs_test` reach through their public fns.

**Rare failures added since `ecb965d73`:** about 100 new or renamed tests, none that stages a rare coincidence.

**Earlier findings** (`2026-12-13-tech-debt-review/05-test-debt.md`): F3 fixed (`takes_test/normalize-spans-test`, `automation_test/crossed-points-test`). F4 closed: `text_test` went red when I broke stroke spacing. F8 open: `show_clock_test` still sleeps in about 10 places. M2 open for `take-op`'s ids: the recording walk still redefines `random-uuid`.

## 4. Causes

Shares are of the 2,940 removable lines.

| Kind | Share | Where it came from | A rule that would have stopped it |
|---|---|---|---|
| Pin or golden for a refactor that landed (F1, F4, F6, F7, F9 to F12) | **70 %**, about 2,050 lines | `af8a7e2dc`, `8614271de`, `3315312c3`, `98477a08e` for packed frames; `0f8b80d81` for takes. **Our rules asked for them:** the planning guide's tier-2 contract wants "a pin committed before the change", and rule 12 (b) wants golden data that passes on the old code first. AGENTS.md calls such a golden "still a good pin". Nothing says when it goes | "A pin recorded for a refactor names the commit that deletes it: the refactor's last phase removes the pin, the old copy and the recorder, and first moves any case no other test catches into a lasting test." |
| Same rule at two or more layers, or once per caller (F2, F3, F5, small ones) | **26 %**, about 770 lines | `d88bfc139` (January), `4d39221a4` and `85506e54b` (January), `35bf5371e` (October). No rule asked for them. They were written while fixing a bug, before the pure fns had tables | "Before adding a test, find the one that already fails when the rule breaks, and add a row there; a caller gets one wiring row." |
| A debugging session committed as a test (F8) | **3 %**, 90 lines | `2cc2abfe1` (February) | "A test prints nothing, and its name says the rule, not the bug hunt." The rule on test output already covers it; this file is older |
| Test of a test helper (F13) | under 1 % | it came with the contact sheet | No rule needed |

**A second rule, for the arm64 goldens:** "A golden that is skipped on CI's CPU isn't a test: round it (1/65536, as `effects_pin` does) so that it runs everywhere." All four packed-frame goldens and the test pattern's would have been caught by it.

**Goldens a line per case:** 1,116 and 1,895 lines came from printing every case. `effects_bits_frames.edn` holds thousands of cases in 176 lines by hashing per group, and a REPL fn finds the case. "A golden is a line per group, at most about 200 lines" would have saved about 2,800 lines, whatever else was decided.

**Where no rule would have helped:** F6's old copy was added in `3c3aebe4a` as an "independent oracle" after a review asked for one, and it was right at the time. Only a deletion date would have removed it.
