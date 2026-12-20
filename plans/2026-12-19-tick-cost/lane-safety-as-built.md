# Lane E, safety: as built

**Branch:** `tick-cost/safety`, from `tick-cost/integration` at `06ef2524`. **Scope:** review 05 F1, F3 and F4 (owner's D2(a)), nothing else in the safety stage.

## Commits

| Commit | Subject |
|---|---|
| `a9e693af` | Pin good-point?'s answers over every point shape and value (test only, on the old code) |
| `f0f9567e` | Read a PersistentVector point with .nth in good-point? (F1) |
| `3ed2a990` | Give default-safety back as it is from normalize (F3, option (a)) |
| `f6d29feb` | Read the error map once, uncopied, in report-skips! (F4) |
| `24001ef1` | Move verify-safety-stage's sync to f6d29feb |
| `fdf439b7` | refactor: deslop tick-cost/safety (report-chain! extracted) |
| `3bfa8fde` | Move verify-safety-stage's sync to fdf439b7 |

Each commit that changes `src/` has a `Safety-reviewed:` trailer.

## What changed

- **F1** `idn/frame_rules.clj`: `good-point?` reads a `clojure.lang.PersistentVector` of 5 or more values with `.nth`. Each value must be a `Double` that `isFinite`, or else pass `cue-timing/finite`. Every other point type keeps the old body as it was, so an ArrayChunk, a list, a seq or a record is still dropped. The file now sets `*warn-on-reflection*`.
- **F3** `animation/safety.clj`: `normalize` gives back `default-safety` itself when it is passed `default-safety`. guard-safety turns a nil zone into `default-safety`, so the second normalize in `apply-safety` and its default check cost nothing. Any other zone is read in full, as before.
- **F4** `backend/output_errors.clj`: new `failures`, which returns the error map as it is. `backend/multi_engine.clj`: `report-skips!` reads that map once and flattens the chain once. On an empty chain it goes straight to the two `ok!`s (FS3). `unknown-in` now takes a chain that is already flattened. The per-chain reports moved into `report-chain!`.

## Tests

- **NEW** `laser-show.idn.frame-rules-test/fast-path-accepts-what-the-general-path-accepts-test`: 17 point shapes × 29 values in each of the 5 slots, against a copy of the old body. It also pins the old answer for 10 shapes of good values. On the old code: green (5 tests, 19,627 assertions). Red check: the same fast path written on `clojure.lang.Indexed` failed 85 times, once per ArrayChunk it would have lit. With `PersistentVector`: green.
- **NEW** `laser-show.animation.safety-test/default-zone-is-not-rebuilt-in-apply-safety-test`: red on the old `normalize` (3 failures: a new map, then 1 and 2 `rect` reads), green after.
- **NEW** `laser-show.backend.multi-engine-test/report-skips-does-not-copy-the-error-map-test`: red on the old code (4 copies with 50 keys failing), green after.
- Final run, all green: frame-rules-test, frame-rules-as-before-test, safety-test, safety-as-before-test, multi-engine-test, test-pattern-test, output-errors-test, calibration-dark-test, idn reference-test, output api-test, streaming-engine-test, comments-test and or-defaults-test. 167 tests, 446,815 assertions, 0 failures.
- `clj -M:tlc .agents/skills/verify-safety-stage`: exit 0, 305,735 states, every invariant as recorded. `replay.clj` prints FS1–FS5 as the skill describes.
- kondo `src test` at `--fail-level warning`: 0 errors, 0 warnings. The reflection check passes, with no change to the baseline.
- No safety test's expected value, tolerance or seed count was changed, and none was deleted.

## Deviations and why

- **F3 uses option (a), not (b).** Option (b), a public apply step that trusts a zone already normalized, would be a footgun in the safety API: a raw zone passed to it would skip validation. It would also move the seam that `multi-engine-test/failing-safety-sends-an-empty-frame-test`, `calibration-dark-test/a-chase-that-reaches-the-laser-on-some-ticks-keeps-its-safety-error-test` and `replay.clj`'s FS5 redef (`#'safety/apply-safety`). Moving it would leave those safety tests passing without checking anything. Option (a) removes the whole measured cost: the stress rig's lasers have no zone. A laser whose zone is not the default still normalizes twice a frame, a few microseconds. The test pins exactly what (a) does, so it is named `default-zone-is-not-rebuilt-in-apply-safety-test`, not the plan's `zone-is-normalized-once-a-frame-test`.
- On the test-pattern path, `test-pattern/safety-layer` normalizes a third time (`test_pattern.clj:70`). That file isn't this lane's, and the path only runs while a laser calibrates or is identified. Left as is.
- The skill's `multi_engine.clj` line cites moved with the code, in the sync commits. No step, order, branch, failure path or key changed, so the model did not change.

- **`output-errors/failures`, not the review's `failing-key?`.** `report-skips!` asks about several keys a frame, and one read of the map serves them all with one consistent picture; a `failing-key?` would deref once per key. `failures` hands out the live map, which never changes, so its docstring says its entries are internal and are read through `snapshot` (integrator's fix after the safety review).

## Safety review (integrator, 2026-12-19)

Five `reviewer` agents, one lens each (correctness, light reaching somewhere new, fail-dark, concurrency, structure), all `VERDICT: land`. One lens checked 2,642 point shapes × values against the old `good-point?` with 0 mismatches. The integrator applied their nits on `tick-cost/integration`: the `failures` and `*reporting?*` docstrings, `report-chain!` named in `verify-safety-stage`'s trigger list, and `frame-rules-test/a-vector-of-doubles-skips-the-general-finite-read-test`, which fails if the fast path stops being taken.

## Left

- For the integrator: the full safety gate in AGENTS.md § Safety Stage, which this lane does not run. That means several reviewer lenses, the `:sanitize-stress` scorecard case, and a timing probe on a quiet machine.
