# C2: spatial keyframes' Repeats

**Status:** In progress (2026-12-16)   **Last verified against:** a203f1b3
Lane `beyond-import/repeats`; overview row C2 ([00-overview.md](00-overview.md)), rules in [brief-lanes.md](brief-lanes.md).

## Current behaviour
A spatial animation reads its point's place p in 0..1 (`kf/calculate-spatial-position`, `animation/keyframes.clj:79-95`) and `:moves` scrolls it (`kf/moving-position`, `:105-113`) in three readers: `kf/get-keyframe-position` (`:115-121`, used by `eval-keyframe` `:175-187`), `eval-unified-keyframe-param` (`animation/modulator_evaluators.clj:220-234`) and the compiled per-point fn `compile-unified-keyframe-param` (`:282-339`). The profile spans the shape once: BEYOND's palette, `q = frac(R·s + S·τ + φ/100)` (proj-beyond-fb `beyond58/docs/laser-idn-quickfx.md` "Palettes", `_temp/converter-new-effects/waves.md` #1), only converts for whole R, by writing the copies out; 99 items have R = 0.5, 0.3, 0.4 ….

## Design
- `:repeats` in `kf/default-config` (`:19-28`) = 1.0; `setting-valid?` (`:30-36`) takes a finite number with 0 < r ≤ 64 (★ 64, the Period spinner's max; the census's largest is 20). `kf/filled` gives a missing or bad one 1.0 on open.
- **NEW** `kf/repeated-position ^double [^double repeats ^double p]`: p itself when r = 1.0 (so every saved show draws as before, p outside 0..1 included); else x = r·p and frac(x), except a copy's end (x > 0, frac 0) reads 1.0 ★ (each copy runs first to last keyframe as one copy does; BEYOND shows the last band at the line's end, quickfx.md "Approximations").
- **NEW** `kf/spatial-position [config context]`: `moving-position` of `repeated-position` of the place; `get-keyframe-position` and `eval-unified-keyframe-param` read it, the compiled fn applies the same per point (r read once, skipped at 1.0). Time drivers ignore it.
- Panel (`keyframe_modulator_panel.clj:220-242`): a Repeats spinner (`#keyframe-repeats`, 0.01–64, step 0.1) beside Moves for every spatial driver, through `:keyframe/update-setting` (`handlers/keyframe.clj:106-111`, `:290-293`), which now refuses a value `kf/valid-setting?` (**NEW**, public of `setting-valid?`) rejects for a setting in default-config.
- **Converter shape:** keyframes = one palette cycle, its stops rotated by φ/100; `:repeats R`; `:moves :back` for S > 0, `:forward` for S < 0, `:still` for 0; `:period 1/|S|` in S's `:time-unit`. Then position = frac(frac(R·s) + τ/T) = frac(R·s + S·τ), exact for any R, no written-out copies.

| repeats | p | moves, t | position |
|---|---|---|---|
| 1.0 | 0.7 / 1.0 / 1.2 | still | 0.7 / 1.0 / 1.2 |
| 2.0 | 0.25 / 0.5 / 0.75 / 1.0 / 0.0 | still | 0.5 / 1.0 / 0.5 / 1.0 / 0.0 |
| 2.5 | 0.5 | still | 0.25 |
| 0.5 | 1.0 | still | 0.5 |
| 2.0 | 0.25 | back, 0.25 | 0.75 |

Invariants: r = 1.0 is the identity in all three readers; the compiled fn equals the interpreted one at every point; a bad saved :repeats opens as 1.0.

## Tests
`keyframes-test/repeats-scales-the-place-test`, `…/repeats-then-moves-test`, `…/compiled-repeats-as-interpreted-test`, `filled-replaces-settings-no-edit-makes-test` (gains :repeats); `keyframe-handlers-test/handle-update-setting-refuses-bad-values-test`; `ui-test.modulator-editor-test/repeats-shows-for-a-spatial-driver-test`; `open-sweep-test` fixture gains a spatial animation with :repeats.

## As built
