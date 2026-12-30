# Test audit 08: older tests of animation and routing

**Status:** Review (2026-12-30)   **Last verified against:** 120e3daba

## 1. Summary

The area holds 16,895 lines of Clojure, 789 tests and 48.9 s of CI's unit run. **About 440 lines (2.6 %) and 23 tests could go**, with about 1.3 s and a 38 KB fixture. Most of the area is sound. Most of its seconds are safety tests, walks and `effects_pin`, which stay.

Two findings matter more than the lines:
1. **The compose tests check a copy of the code, not the code that runs** (F1). The app builds each laser's pictures with `compose/fan-out`. The tests of the side rule call `compose/contributions`, an older copy that only tests reach. I broke the side rule in `fan-out`: only the refactor pin went red. A one-line change to `src/` points all those tests at the real path.
2. **The `ROUTING_FUZZ` walk can't fail** (F2). It compares a function with itself.

**Read in full:** everything in `routing/`; and in `animation/`: `show_time`, `cue_timing`, `pulses`, `effects_pin`, `effects_bits`, `effects_kernel`, `effects_static`, `effects_coverage`, `effects`, `registry_property`, `frame_ops`, `points`, `intensity`, `shape`, `scanner_tuning`, `ilda*`, `svg*`, `chains`, `item_tree`, `warp`, `text`, `abstraction`, `abstract_preset`, `spread`, `modulation`, `keyframes`, `spatial_keyframes`, `interpolation`, `param_curves`, `colors`, `frame*`, `strokes`, `fonts`, `place`, `point_budget`, `generators`, `cue_chains`, `idle_keys` and the small ones. **By name or in part:** `fit_guard` (first half), and the safety-stage files (`safety*`, `calibration`, `test_pattern*`), which I don't judge.

**How it was proved:** a scratch copy of HEAD, 24 breaks in 5 rounds, unit namespaces only. The baseline of 19 namespaces was 367 tests, 0 failures. "Red" below names the tests that failed on the break.

## 2. Findings, largest first

Paths are under `test/laser_show/`. Lines are what goes, net of what stays or replaces it.

### F1. `compose_test`: a second implementation that only tests call. 137 lines. High, *Ran*
`compose/contributions`, `cue-plan`, `cue-points` and `split-sides?` have no caller in `src/` outside each other. The show uses `cue-pictures` (which is `fan-out` then `merge-pictures`), then the 4-arity `projector-frame`.

| What | Lines | Kind | Stays | Proof |
|---|---|---|---|---|
| `routing/compose_test.clj:661` `fan-out-is-contributions-for-every-laser-test` | 34 | pin of a refactor that landed (`36d03dceb`) | `side-is-kept-only-when-every-entry-agrees-test`, `both-middle-stays-whole-test` | see below |
| `:571-659` `fold-tables-test`, `example-a-alternate-on-one-laser-test`, `copy-is-drawn-once-per-laser-test`, and their helpers `every-laser`, `stage`, `where-drawn`, `fold-alternate`, `fold-lanes` | 89 | one rule at several layers. `stage` is a test-side copy of the render's step stage | `auto-groups-table-test`, `fold-holds-from-1-to-100-lasers-test`, `target_steps_test/fill-test` and `lit-set-test`, `example-d`, `-f`, `-j`, `frame_service_test/target-steps-move-only-inheriting-items-test` | halves of the split middle swapped and Alternate's places swapped: all three red, and so were the two fold tests, `fill-test`, `lit-set-test`, `example-f` and `-j`. A laser that keeps only its last picture: `copy-is-drawn-…` and `example-d` red. The render test is *Read* |
| `:332` `plan-points-equal-the-drawn-frame-test` | 14 | tests the test-only path | `composition-holds-from-1-to-100-lasers-test` (counts the points itself), `cue-warnings-name-the-worst-laser-test` | *Read*: a lost picture turned it red with `example-d` |

**Do this first, in the same commit:** define `contributions` as `(get (fan-out zone-frames routing) pid [])`. I ran it:
- With today's code, taking the first entry's side in `fan-out` turned **only** the pin red.
- With `contributions` reading `fan-out`, the same break turned `side-is-kept-…` and `both-middle-stays-whole-test` red.

So the pin must not go before that change. About 15 lines of `src/` go too. The `deslop-repo` lanes are removing dead vars: tell them, since deleting these vars outright breaks three walks that read `cue-plan`.

### F2. `rig_test/groups-of-is-refs-for-test`: a walk that can't fail. 20 lines. High, *Ran*
- `routing/rig_test.clj:750-770`. `refs-for` is `(groups-of (rig-inputs state))`, and the routing's `:groups-of` is `(groups-of inputs)`. The loop and the `ROUTING_FUZZ` walk compare the two.
- **Break:** `groups-of` left out every automatic group. The two literal maps above the loop went red (2 failures). The walk over 100 random rigs reported none.
- It was so from its first commit (`ae67a3c38`), which made both read `groups-of`.
- Keep the two literal maps. This is a walk, so it needs a yes, but it guards nothing. `fold-properties-test` is the walk that does.

### F3. `show_time_test`: the clock's rules again. 35 lines. High, *Ran*
| Test | Lines | Stays | Break, both red |
|---|---|---|---|
| `:919` `restart-request-keeps-pulses-test` | 16 | `pulses_test/pulse-clock-ignores-restart-align-and-shift-test` | a restart also resets the pulse clock |
| `:708` `timeline-cue-stops-at-end-test` | 13 | `timeline-end-reports-until-the-intent-goes-test`, `show-key-runs-and-ends-test`, `cue_timing_test/timeline-update-examples-test` (its loop case too) | a timeline never ends |
| `:722` `locked-tempo-ignores-global-bpm-test` | 6 | `show-key-runs-and-ends-test`, `playback_test/cue-bpm-locked-vs-follow-test` | the locked tempo ignored |

The other 64 tests in this file hold rules of the pure step that nothing lower sees. It is long because the episodes are.

### F4. `chains_test/deep-copy-item-test`. 28 lines. High, *Ran*
- `animation/chains_test.clj:60`, from January. Since then `deep-copy-item` became `fresh-ids`, which has its own tests.
- **Stays:** `deep-copy-item-regenerates-nested-effect-ids-test`, `fresh-ids-renames-every-inner-id-test`. **Break, both red:** only the top id renewed.

### F5. `rig_test/middle-policy-test`: the two tables. 22 lines. Med, *Ran*
- `routing/rig_test.clj:62-84`. The five policies at 3 and 5 lasers, and at an even count.
- **Stays:** `scale_test/fold-holds-from-1-to-100-lasers-test` (every policy at 1, 2, 3, 8, 24 and 100), `fold-properties-test`. **Break, both red:** Left gives the middle laser to Right.
- Keep the last block: the default and the clamped width.

### F6. Labels, lists and absent things. About 40 lines. Med, *Read*
| Where | Lines | What |
|---|---|---|
| `routing/targets_test.clj:227` `no-zone-refs-in-src-test` | 10 with two requires | greps `src/` for a thing removed on 2026-12-11 |
| `animation/effects_kernel_test.clj:191` `with-params-takes-params-and-ctx-only-test` | 7 | an argument list factories "had before". The macro's own assert fails at compile time |
| `animation/ilda_test.clj:261` `ilda-preset-choices-test` | 7 | restates choices and labels |
| `animation/modulation_test.clj:694` `macro-is-registered-and-listed-test` | 8 | restates the registration |
| `animation/modulation_test.clj:703` `zone-step-is-a-source-test` | 8 of 12 | restates two lists. Keep the last block, which plays a Step |

### F7. `colors_test` and `interpolation_test`: near-copies. About 44 lines. Med, *Read*
- `colors_test.clj:15-51`: 24 assertions with a sentence each. One table of 5 colours read both ways is about 12 lines. Net 24.
- `interpolation_test.clj:122` `interpolate-params-default-mode-test` (6) makes the same call as the first block of `interpolate-params-test`. The negative and same-value blocks of `interpolate-value-test` (10) and the "all modes" block of `apply-interpolation-test` (4) repeat the rows above them.

### F8. Examples and copies that `effects_pin` or the registry walk covers. 52 lines. High, *Ran*
| Test | Lines | Stays | Break, both red |
|---|---|---|---|
| `effects_coverage_test.clj:30-36, 72` `all-expected-effects-registered-test` and its list | 9 | `effects_pin_test` ("the same effects, parameters and presets") | Threshold's id changed |
| `effects_coverage_test.clj:75` `every-effect-runs-with-defaults-test` | 6 | `effects_pin_test`, `every-effect-keeps-its-output-in-range-test` | Threshold writes a NaN |
| `generators_test.clj:31` `a-shape-builds-a-frame-test` | 8 | `effects_pin_test` (its red 1.5, green -0.2 case), `every-preset-draws-in-range-test` for the Frame | a shape's colours not clamped |
| `abstraction_test.clj:78` `abstraction-builds-a-frame-test` | 5 | the same | the same, in `abstraction.clj` |
| `effects/shape_test.clj:225` `reveal-never-lights-a-dark-point-test` | 12 | `every-effect-keeps-its-output-in-range-test` | Reveal lights a dark first point |
| `spread_test.clj:75-86`, the last block of `spreadable-waves-have-compilers-test` | 12 | `every-modulator-stays-in-its-range-test`; `spread-sine-travels-along-the-points-test` holds the direction | the compiled spread's sign turned |

`reveal-never-lights…` is 300 random frames from one fixed seed, with no seed variable. The walk asks the same thing of every effect, and the nightly sweeps it.

### F9. Small ones
| Where | Net lines | Why it can go | Proof |
|---|---|---|---|
| `animation/keyframes_test.clj:191` `calculate-spatial-position-test`, all but its last two blocks | 16 | `get-keyframe-position-spatial-drivers-test` and `place_test/every-reader-reads-the-one-place-test` | *Ran*: Position Y upside down, all red. High |
| `routing/zone_routing_integration_test.clj:96` `projector-multi-zone-concatenation-test` | 14 with requires | `compose_test/example-d-two-keys-two-pictures-overlay-test` | *Ran*: a laser keeps only its last picture, both red. High |
| `routing/scale_test.clj:183` `stress-200-lasers-frames-match-three-arity-test` | 10 | can't fail: the 3-arity calls `cue-pictures` and then the 4-arity, which is what the test compares it with | *Read*. High |
| `routing/step_grid_test.clj:149` `from-style-test`: keep one style, the length and "no rows" | 9 | `from-style` calls `target-steps/fill`; `fill-test` has the same six strings | *Ran*: Center-out shifted, both red. High |
| `routing/refs_test.clj:104` `replace-refs-rewrites-a-cells-target-test` | 7 | `replace-refs-rewrites-every-place-test`, `replace-refs-to-nil-inherits-test` assert the same cells | *Ran*: cells not re-pointed, all red. High |
| `routing/rig_test.clj:734` `ref-entries-unchanged-test` and `test-resources/routing/ref-entries-golden.edn` (38 KB) | 5 | pin recorded for the routing index (`905ba8a5d`), landed. `ref-entries-test`, `routing-has-every-ref-the-rig-knows-test`, `middle-policy-test` or `fold-holds-…` | *Ran* three times: a laser that is off kept in its group, Left's middle, the split halves. High |
| `routing/target_steps_test.clj:225` `scatter-never-repeats-test`: shrink | 0, saves about 0.9 s | its forwards half is `pulses_test/scatter-never-repeats-test`, since `scatter-sequence-test` shows the two are one function. Keep backwards, over 1,000 steps | *Read*. Med |

## 3. Broken or missing tests
1. **`ROUTING_FUZZ` can't fail** (F2, *Ran*).
2. **`stress-200-lasers-frames-match-three-arity-test` can't fail** (F9, *Read*).
3. **No lasting test holds the side rule on the path the show uses** (F1, *Ran*). The change: `fan-out` takes the first entry's side for a key on both Left and Right. Every other test stays green. `contributions` reading `fan-out` gives the rule to `side-is-kept-only-when-every-entry-agrees-test`, with no new test.

## 4. Keeps that look like bloat
- `effects_pin_test`: the one effects golden that runs on every CPU. F8 leans on it.
- `effects_bits_test` (346 lines, 176 of golden): still the only record of effect chains and calibration chains, and still skipped on CI's x64. The last review kept it. AGENTS.md now says a golden must run on x64, so rounding it as `effects_pin` does is still open.
- `effects_kernel_test`, `effects_static_test`: not pins. They hold the kernel contract (what a kernel may write, the rerun after a throw, `:clean?`).
- `compare-keys-is-key-order-test`: both sides are live. `zone_remap` sorts by `key-order`, the render by `compare-keys`.
- `rig_shows_test/digest-is-the-same-on-every-platform-test`: tests a helper, but a wrong digest would make two goldens pass wrongly.
- `mod-double-is-core-mod-test`, `frame_array_test`, `idle_keys_test`, `looks_test`: each is the only holder of its rule.
- `shape_test/corner-pin-never-draws-a-non-finite-point-test` (34): two shrunk walk failures. `warp_test/homography-without-a-finite-image-blends-test` went red on the same break (*Ran*), but Corner Pin is a calibration effect, so I leave it.
- `text_test/frames-golden-test`: the letter shapes at sizes the pin doesn't draw.

**Walks that overlap (not proposed, for the owner):**
- `composition-invariants-test` (43 lines, 1.8 s, the slowest routing test) checks what `composition-holds-from-1-to-100-lasers-test` and `pictures-compose-into-frames-test` check. It has one fixed seed that no sweep changes.
- `point_budget_test/fill-adds-no-new-points-test` (16) is implied by `a-frame-fills-whole-copies-test`, which works out the exact copies (*Ran*: one copy too many, both red). Only its empty frame is extra.

**Scanner tuning:** `scanner_tuning_test` (326 lines, 2.4 s) tests a stage nothing in the app calls. Its plan (`plans/2026-12-15-scanner-tuning/`) left it unwired. If the plan is still wanted, the tests stay. `a-frame-tunes-as-its-vectors-test` looks like a pin, but it is the only test that gives `tune` a Frame.

## 5. Why it was written

| Kind | Lines | Where it came from |
|---|---|---|
| One rule at several layers, or an older test left beside a newer one (F3, F4, F5, most of F1, F8 and F9) | about 270 | January and February (`2205d84a4`, `4d39221a4`, `a2043c272`), before the pure fns had tables; and November's features (`d0646eff8`, `4e9797943`, `527e18a54`), each with tests at every layer it touched |
| Pin of a refactor that landed, or a comparison left by one (F1's pin, F2, `stress-200`, the `ref-entries` golden) | about 70 | the routing index, 2026-12-18 (`905ba8a5d`, `ae67a3c38`, `36d03dceb`). The planning guide then asked for a pin and didn't say when it goes |
| Near-copies (F7) | about 44 | January |
| Labels, lists, absent things (F6) | about 40 | November and December. `no-zone-refs-in-src-test` came with the removal it checks (`96f35a836`) |

**Since `f389dcbe6`:** none of these came after the rules landed. The commits here since then are the keyframe curves, the colour lane and the scrub, whose new tests other reports judge.

**What wording would have stopped the rest:**
- The rules that landed cover the pins, the layers and the lists.
- They don't cover F1 and F2: a comparison of two paths that later become one, or an old path that lives on only as the test's reference. Suggested, after the sentence on pins: *"A test that compares two implementations names both callers in `src/`. When one has no caller left, delete it and the comparison, and point its tests at the other."*
