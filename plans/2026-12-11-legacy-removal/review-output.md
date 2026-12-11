# Review: output and add-on API (legacy removal)

Reviewer, read-only. Worktree `legacy-removal-integration`, diff `origin/master...c8d6e365` over `src/laser_show/{output,idn,backend}/**`, `docs/OUTPUT_DRIVERS.md`, `test-resources/addons/**`, `test/laser_show/{output,idn}/**` (25 files, +50/−413).

**Ran:** `clj -M:mac-arm:test -n laser-show.output.addons-test -n laser-show.output.driver-test -n laser-show.output.api-test -n laser-show.idn.output-config-test -n laser-show.output.lsps-test`: 69 tests, 790 assertions, 0 failures. `clj -M:kondo --lint` on the area's src, test and fixture paths: 0 errors, 0 warnings.

## Verified (no finding)

- **`:api` gone everywhere (Q6 A).** A grep of `src test test-resources docs dev scripts AGENTS.md .agents .opencode` for `:api`, `api-version`, `API 1/2`, `api2`, `supported-apis` finds nothing outside `addons_test.clj:132-149` (the stale-jar test) and the unrelated callgraph `:api-namespaces`. `driver/required-keys`, `descriptor-problem`, `api/api-version`, both built-ins, all 8 fixture descriptors and 3 fixture drivers, `recording_driver`, `driver_test`, `api_test`, `jar_builder`'s docstring and the fixtures' README are all updated, and so is the contract doc (§1.2 table, §1.13 example, §4.2 descriptor and bullet, §4.4 list, §4.5 install text, §4.6 table). No C-rule names `:api`, so the walk test needs no change (as-built-p4 says the same).
- **A stale jar still fails with a clear error.** `stale-jar-fails-with-its-problem-test` pins `Could not load <ns>: No such var: laser-show.output.api/api-version` and `Driver :test/sample-stream: missing :fields`. The test passes, so the loader unwraps the CompilerException to its cause. Both blocks check themselves: if a `:replace` didn't match, the jar would load and the assertion would fail.
- **Facade load order in the built app.** `build.clj` AOT-compiles only `laser-show.app`. `app.clj:32` requires `output.addons` (so does `events/core.clj:86`), and `addons.clj:24` requires `laser-show.output.api`. So the facade is compiled into the uberjar and loaded by the app's classloader before `load-all!` gives an add-on its loader. Before this change it came through `driver.clj`'s require. The new ns docstring says why the require is there.
- **Bytes stay pinned without the as-before tests (Q7 A).** `wire_property_test` round-trips all four configs (`default`, `standard`, `compact`, `make-config 16 8`) with out-of-range coordinates and colours. `encoder_wire_test` checks against idn-mock-receiver, and `reference_test` against the outside oracle. `output_config_test` pins the endpoints, clamping and the 8-bit half-tie (±0.5 → ±64). `sample_format_test` pins rounding, clamping and finite extremes. `clamp-coord` and `clamp-unit` on NaN and −0.0 are still pinned through `effects_pin_test/point-makers-as-before-test`. The only things dropped on purpose are the old throws on depths the app can't make (nil, 12, a keyword). Nothing else references the deleted files outside plans.
- **Safety stage untouched.** The diff has nothing in `animation/safety.clj`, `idn/frame_rules.clj`, `events/safety_guard.clj`, `backend/**` or `animation/test_pattern.clj`, and `frame_rules_as_before_test` and `frame_rules_test` are unchanged.
- **LSPS version byte untouched (Q8 A).** `lsps.clj` loses only `:api 1` and "(API 1)" in a docstring. The §3.3 header row, the receiver rule and the Python sample's `version != 1` are all still there.
- **What stays, stayed.** `driver/idn-config`'s `:port` and bit-depth defaults, `stored-config`'s non-map read, "no `:driver` means IDN", and the missing-`:platforms` default are all unchanged.
- **No legacy left in src.** A grep of the area for legacy/older/migrat/compat/deprecat/as-before finds only the kept safety-stage as-before test.

## Findings

### should-fix

1. **`test/laser_show/output/addons_test.clj:145-150`: the third block, "a descriptor or driver that still names an API number loads", pins that jars from older builds keep loading.** That is a promise to the past (AGENTS.md § No Users Yet) and a test that names the deleted marker. Its driver-map half can also pass vacuously: `jar_builder/build!` (`:80`) applies `:replace` with `str/replace` and never checks that it matched. If the sample's `   :transport :other` line ever changes, only the descriptor half is exercised. **Fix:** delete the block. If a pin for "unknown descriptor and driver keys are ignored" is wanted, write it with a neutral key (`:homepage`), and make `build!` throw when a `:replace` key isn't found.
2. **`src/laser_show/idn/output_config.clj:73`, `:86`: "NaN gives 0" lost its only test.** `encode_as_before_test/conversions-as-before-test` checked the not-a-number path (floor 350). No other test calls `normalized->output-xy` or `-color` with NaN, and `output_config_test` has no NaN case. Sanitize keeps NaN off the wire path (C-1), but these are public functions with that behaviour in their docstrings. **Fix:** add four asserts to `output_config_test`: xy and colour, at 8 and 16 bits, `##NaN` → 0.

### nit

3. **`docs/OUTPUT_DRIVERS.md:12` overclaims.** It says "an add-on built against an older one fails to load with what no longer fits". Load only catches a removed var or a newly required or ill-typed key. A change in a call's arity or meaning (`:send-frame!`'s return, the ctx keys) shows up at run time, or not at all. Suggest: "…usually fails to load with what no longer fits (§4.6); a change in what a call means is not caught". Also, the new §4.6 row (`:673`) points back at two other rows, but the table is introduced as "in the order they are checked". A sentence under the table would fit better than a row.
4. **Nothing pins the facade require.** The bare `[laser-show.output.api]` in `addons.clj:24` matters only in the uberjar: every test JVM loads the facade through test namespaces anyway. A later cleanup could drop it as unused, and the only guard is the ns docstring. Optional pin: a test that reads `addons.clj`'s `ns` form and asserts the require is there. Or accept the docstring as the guard.
5. **Outside this area, for the integrator: open plans still name the deleted var or tests, and docs-test doesn't scan plans.**
   - `plans/2026-12-03-safe-by-default/01-contract.md:12`: rewritten 2026-12-11, but still has "`api-version` (`output/api.clj:24`) … untouched".
   - `plans/2026-12-04-tech-debt/06-streaming-loop.md:31`: P5 edited this file but left `laser-show.output.api/api-version`.
   - `plans/2026-12-03-dark-means-dark/01-contract.md:204`.
   - `plans/2026-12-07-consolidation-review/05-output-tooling.md:164`, `:184`: F11 and F13 are now moot.
   - `plans/2026-12-07-consolidation-review/05-output-tooling.md:223` and `00-overview.md:100`: F10's pins still name `encode_as_before_test`.

## Remaining risks

- The 200-seed output walk (`OUTPUT_WALK_SEEDS=200`) is the integrator's, and I didn't run it. The driver contract changed only by dropping a required key, so I expect no effect.
- The uberjar facade path was checked by reading the require chain and `build.clj`, not by building the jar and loading a real add-on from it.

Verdict: land (no blockers; the two should-fixes are small test fixes)
Report: /Users/zubair/Documents/github/laser-idn-worktrees/legacy-removal-integration/plans/2026-12-11-legacy-removal/review-output.md
