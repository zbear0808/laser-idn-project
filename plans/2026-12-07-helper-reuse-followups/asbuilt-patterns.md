# As built: the patterns lane (QH1, QH9)

Branch `helper-followups/patterns`, forked from `helper-followups/integration` at f6bf833e.

## Commits

| Commit | Item | What |
|---|---|---|
| 51d0ff96 | QH1 | `zone-remap/pattern-rate`, `cycle-rate` and `offset` read through `cue-timing/finite` (the private `number-or` is gone). A NaN rate froze a pattern at step 0, and ±Inf threw in `step-index` each tick. `describe` and `describe-cycle` threw, or said "0 bars each", for those values. They all take the default now. |
| 4bb20b20 | QH1, found by the sweep | A Random pattern's `:seed` read through `cue-timing/finite`, with `pattern-defaults`' `:seed`. Before, `(or seed 0)` then `long` threw for ±Inf (out of range) and for text (ClassCastException). |
| dc5daad3 | QH1 | The open-sweep fixture gains a cue at [0 1] with a Random zone pattern, and an effect cell at [1 3] with a Map cycle. `trouble` now fails on their error keys (`[:zone-patterns :cue <id>]`, `[:zone-map-cycle]`) as well as on the darkening ones. The coverage assertion names the pattern's `:rate`, `:offset`, `:width` and `:seed` and the cycle's `:rate` and `:offset`. |
| 7d7dc74a | QH9 | Every `:default` in `pattern-parameters` reads `zone-remap/pattern-defaults`. So do the Map cycle's `:offset`, `:path` and `:step-on`; its `:rate` still reads `cycle-default-rate`. `pattern-defaults`' `:zones` goes from `[]` to `[:zone/a :zone/b]` (see Deviations). A test pins the two tables to `pattern-defaults`. |
| a0105b6c | deslop | `lit-set`'s docstring rewrapped, and the seed read bound in a `let`. |

## Tests (red, then green)

- **51d0ff96.** Red: `zone-remap-test` and `zone-patterns-test` gave 18 failures and 16 errors, all in the new `a-rate-or-offset-that-isnt-a-finite-number-is-the-default-test`, `cycle-pick-test` (new testing block) and `describe-a-rate-that-isnt-a-finite-number-as-the-default-test`. Green: 46 tests, 0 failures.
- **4bb20b20.** Red: `zone-remap-test` gave 18 errors in `a-seed-that-isnt-a-finite-number-is-the-default-test`. Green: 36 tests with `open-sweep-test`, 0 failures.
- **dc5daad3.** Red against the readers before 51d0ff96 (`zone_remap.clj` checked out from f6bf833e for the run): 6 failing paths. They were `##Inf` `:rate` and `:offset` of the pattern and of the cycle, plus the seed's `##Inf` and `"7"`. With 51d0ff96 alone, only the seed's two were left. Green after 4bb20b20.
- **7d7dc74a.** Red: `zone-patterns-test` gave 1 failure (`:zones`) in `the-tables-defaults-are-the-stages-test`. Green: 224 tests, 0 failures. The namespaces were zone-remap, zone-patterns, step-grid, open-sweep, zone-shows (its golden routes unchanged), legacy-shows, zone-routing-integration, zone-effects, compose, effects, zone-patterns-handlers and frame-service.
- **Last run** (after the deslop): zone-remap, zone-patterns, step-grid and open-sweep, 71 tests, 0 failures. kondo `--fail-level warning` on `src test` gave 0 errors and 0 warnings. `clj -M:mac-arm:reflection` passed: baseline unchanged, no hint removed.

## Contact sheets

`test-results/hf-patterns/` (the script is `sheets.clj` there). It sheets `zone-shows-test`'s fixture show on the legacy rig: cell [2 0] (Shift), [3 0] (Steps), and [2 0] with `:rate ##NaN :offset ##Inf`.
- `before-cell-2-0.png` and `after-cell-2-0.png`, `before-cell-3-0.png` and `after-cell-3-0.png`: byte-identical. Frames of good values are the same.
- `before-cell-2-0-nan-rate-inf-offset.png`: frozen on step 0, with Lasers 1 and 2 lit on every beat. `after-cell-2-0-nan-rate-inf-offset.png`: byte-identical to `after-cell-2-0.png`, so the bad values step as the defaults do (rate 1, offset 0).

## Deviations

- **The seed (4bb20b20).** This is outside QH1's text (rate and offset). The new sweep fixture found it, and the sweep could not go green without it. It is the same kind of fix: a non-finite value takes the default, and a fraction still takes its whole part.
- **`pattern-defaults :zones` is now `[:zone/a :zone/b]` (7d7dc74a).** QH9 says the tables read `pattern-defaults`, but the two disagreed on `:zones`. In the app the table's value is the one that runs: `effects/resolve-effect-params` fills a missing parameter from the table before `zone-remap/run-pattern`. So moving `pattern-defaults` to the table's value changes no saved show or new pattern. The zone-shows golden routes and the contact sheets are unchanged. Only a direct call of the stage with no `:zones` changes, and nothing in `src` makes one. The other way, the table taking `[]`, would have made a saved pattern with no `:zones` stop moving.
- **The sweep fails on zone-stage errors.** The fixture alone could not show QH1: a failing pattern is caught and skipped, and that isn't a darkening key. So `trouble` also counts the fixture's pattern and cycle keys.

## Left as is

- A finite but huge `:rate` or `:offset` (past the long range once multiplied by the beats, e.g. 1e19) or `:seed` (past a long) still throws in `step-index` or `scatter-index`. The per-pattern catch still skips it. QH1's answer covers values that aren't finite numbers. Bounding them would be a new limit: see the owner's question below.

## Requests for other lanes

None.

## Questions for the owner

- Should a finite rate, offset or seed past the long range also take its default? The tables' ranges are -8..8, -64..64 and 0..99. That would be `cue-timing/finite-in` with those bounds, which also clamps a hand-edited value outside the range, such as a seed of 150.
