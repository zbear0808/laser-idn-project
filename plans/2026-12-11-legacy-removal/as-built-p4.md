# As built: Lane D, P4 (`legacy-removal/p4`)

Base `538588ca` (legacy-removal/plan). Owner answers: Q6 A, Q7 A, Q8 A.

## Commits

| Commit | Subject |
|---|---|
| `98348200` | test: delete the encoder and sample-format as-before pins (Q7 A) |
| `7a1f115d` | refactor(output): drop the add-on :api marker (Q6 A) |
| (this file) | docs(plans): legacy removal P4 as built |

## What changed

- **Q6 A, the `:api` marker (items 1–6 of `02-output-addons.md`).** `output/addons.clj` loses `app-api`, `supported-apis` and the descriptor's two `:api` checks; `output/driver.clj` loses `:api` from `required-keys` and its value check; `output/api.clj` loses `api-version` and "(API 1)"; the `:idn` and `:lsps` drivers lose `:api 1`. `test-resources/addons/api2/` is deleted, and every fixture descriptor and driver map loses `:api 1`. `docs/OUTPUT_DRIVERS.md`: the intro says the API has no version number and changes outright; the `:api` rows go from §1.2's table, the §1.13 example, §4.2's descriptor and its bullet, §4.4's list, §4.5's install text, and §4.6's "Another API" row; §4.6 gets a row "Built against an older output API" with the two errors such a jar gets.
- **The stale-jar pin:** `addons-test/stale-jar-fails-with-its-problem-test` replaces `api-mismatch-is-not-loaded-test`. A sample jar whose driver namespace reads `laser-show.output.api/api-version` fails with `Could not load <ns>: No such var: laser-show.output.api/api-version`; one whose driver lacks `:fields` fails with `Driver :test/sample-stream: missing :fields`; a descriptor and driver that still carry `:api 1` load (the key is ignored).
- **Tests moved off api2:** the hidden and sub-folder jars in `hidden-and-appledouble-files-are-ignored-test` build `"sample"` (a stray load would still show up as a status); `install-writes-a-pending-jar-test`'s refusal row and `core-test/install-effect-dispatches-failed-for-a-bad-jar-test` use `bundles-clojure`; `addons-handlers-test/install-failed-shows-error-test` uses "Unknown platform :beos" as its text. `driver-test`, `api-test`, `recording_driver.clj`, `ui_test/projector_drivers_test.clj`, `views/applied_controls_test.clj`, `jar_builder.clj`'s docstring and the fixtures' README lose their `:api` and api2 mentions.
- **Q7 A:** `idn/encode_as_before_test.clj` and `output/sample_format_as_before_test.clj` are deleted. Kept: `frame_rules_as_before_test`, `safety_as_before*`, and the LSPS version byte (Q8 A).

## Deviation

- `output/driver.clj` required `laser-show.output.api` only for `api-version`. Removing that require would leave nothing in the app loading the facade, so the uberjar (AOT from `laser-show.app`) would compile it at runtime, under the first add-on's classloader, when that add-on requires it. `output/addons.clj` now requires `laser-show.output.api` (no alias), and its ns docstring says why: the app loads the facade with its own classloader, so every add-on uses that one copy.
- The overview's "add the step to `output-runtime-walk-test` (removing `:api` from the C-list)": no C-rule and no walk step names `:api`, so the walk test is unchanged.

## Tests run (mac-arm)

- `addons-test`, `driver-test`, `api-test`: 51 tests, 379 assertions, 0 failures.
- `addons-handlers-test`, `events.core-test`, `encoder-wire-test`, `wire-property-test`, `reference-test`, `sample-format-test`, `lsps-test`, `docs-test`, `comments-test`, `views.applied-controls-test`: 109 tests, 13,239 assertions, 0 failures.
- `output-runtime-walk-test` (default seed) and `output-lifecycle-test`: 42 tests, 0 failures.
- Headless `ui-test.projector-drivers-test` (19 tests) and `ui-test.addons-settings-test` (6 tests): 0 failures.
- kondo (`src test scripts`): 0 errors, 0 warnings. Reflection check passed. `callgraph dead`: no new dead var (`idn.output-config/compact-config` was test-only before, one test caller fewer now).

## What's left

- AGENTS.md:8 still says "`api-version` or LSPS version bumps". The var is gone; P5 (or the integrator) could make it "an add-on API version number, or LSPS version bumps". Not in this lane's files.
- The integrator runs `OUTPUT_WALK_SEEDS=200 clj -M:mac-arm:test -n laser-show.backend.output-runtime-walk-test`.
