# Abstract preset P1: as built

Branch `abstract-preset/p1`, worktree `../laser-idn-worktrees/abstract-preset-p1`, from `beyond-gaps/plans` (`03659721`). Q1 (b) and Q2 (a), as the owner answered.

## Commits
- `d8030cff` feat(presets): Abstract: `gen/abstract-frame` and `gen/abstract-ranges` (since the fix round `gen/abstract-parameters`, the one table) (`animation/generators.clj`), `preset-abstract` in `animation/presets.clj`, the four `abstract-preset-test` vars, and `effects_pin.edn`'s `[:preset :abstract]` group (the only line `p2-record-golden!` changed).
- `6dc22e7c` feat(preset-bank): the Abstract tab (`views/components/preset_bank.clj`), and `preset-param-editor-test/abstract-preset-edit-test` (NEW).
- `aea49966` test(open-sweep): an Abstract cue at cell [6 6]; `:phase-speed` and `:x2-freq` in the swept-kinds list. README lists Abstract.
- `3fc82df1` refactor: deslop (abstract-frame's docstring to 3 lines, as comments-test requires; a test reads the preset's defaults).
- `8de35cac` refactor(presets): fix round (quality review item 2): one table, `gen/abstract-parameters`, for the preset's params and the generator's ranges.

## Tests run (focused, mac-arm)
- `laser-show.animation.abstract-preset-test`: red first (4 tests, 11 failures, 13 errors: no `:abstract` preset), then 4 tests, 136 assertions, green.
- `abstract-preset-edit-test` (headless TestFX): red first (timed out waiting for `#abstract-tab`), then green; the whole `laser-show.ui-test.preset-param-editor-test`: 6 tests, 32 assertions, green.
- Green: `effects-pin-test` (5/118), `registry-property-test` (8/485, its default seeds), `generators-test`, `text-test`, `open-sweep-test` (3/15), `comments-test`, `or-defaults-test`, `docs-test`.
- kondo `src test scripts` at warning: 0/0. Reflection check: passed, the baseline unchanged.
- By mistake, `clj -A:mac-arm:test -M -e …` (meant to record the golden) ran the `:test` alias's main-opts: the whole unit suite, once. Its report wasn't kept, and it isn't evidence for the gate. The golden was then recorded with `java -cp $(clj -Spath -A:mac-arm:test) clojure.main`.

## Deviations
- **The figure table's n.** `:num-points` is 16..512, as the plan says, so n 5, 9 and 13 clamp to 16. `figures-match-their-closed-form-test` draws each figure at n' = 1 + m·(n−1) points (m the smallest that makes n' ≥ 16) and checks every m-th lit point: the same s = i/(n−1), so the table's values, to 1e-4.
- Whole-number params (the four frequencies, `:num-points`) are rounded (`Math/rint`) after clamping, so 3.7 from a file draws as 4 and the figure still closes.
- A colour reads like Text's: clamped to 0..1, a bad one as 1.0.
- The blanked first point is point 0 computed once more (one point's sines), not a copy of the lit vector.

## Contact sheet
`debug-output/abstract-figures.png` (gitignored; rebuild with `sheet!` from the five rows below): the five figures of the plan's table at 256 points, beats 0, 2 and 4. Each row takes the preset's other defaults, so all but the edge-on row drift at 0.0625 turns per beat: the circle closes to a diagonal line by beat 4, the eight to an arch, the rose and the decaying harmonograph spiral flatten. The edge-on row (0.25 turns per beat) is a circle at the whole turns 2 and 4, and a line at beat 1 (the table's row 2). No before sheet: the preset didn't exist, and no existing frame changed (the effects golden's other groups are as recorded).

## What's left
- The integrator's gate: the full unit and headless UI suites, and any sweeps.
- Speed is still *unverified* (256 points, about 1,000 sines per tick on the show-clock thread); no scorecard metric was added.
- Needs hardware: how the figures look on a real scanner at 256 to 512 points (for the manual-checks list, which scanner-tuning owns).
