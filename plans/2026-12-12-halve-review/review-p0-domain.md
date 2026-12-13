# Review: halve review P0, domain lane (merge 7f236db5)

Reviewer, read-only. Diff `git diff daee4a3f 7f236db5^2`, 110 files. Checked against `p0-plan.md` § 1 and `as-built-p0-domain.md`.

## Method

- **Ran:** an edamame form diff of every changed src file, with docstrings taken out, from 7becad71 (the last src code commit) to the lane's head. It found no code change in any docstring commit, only `ns` forms whose single difference is the docstring.
- **Read:** the code commits d63550bf, d8eb7a87, 04fc4556 and 7becad71. I also read the old and new docstrings of the 82 public vars whose body holds an `or`, the deleted and merged tests (6ab9c9d8, 00529f33, 2f26bb5f, 77626a9b, aa035e7d) and the `test_pattern.clj` hunk.
- **Ran:** `clj -M:strip-comments --check` on the owned paths, which printed nothing; and `modulation-test`, `keyframes-test` and `watchdog-test`: 85 tests, 0 failures.

## Findings

### should-fix

1. **`test/laser_show/test_support/contact_sheet.clj:125` (`cue-sheet!`):** the docstring lost its how-to: the before/after steps (master, then branch, into debug-output/), the REPL `require` and example calls, the no-app `{:state (rig-shows/open-show "item-zones")}`, and the `(System/exit 0)` note (JavaFX keeps the JVM alive). `.agents/skills/targeted-ui-testing/SKILL.md:70` still says "(its docstring says how)", which is now false. Rule 1 says a contract that must survive moves to its doc. **Fix:** move those lines into the skill's § Frames (tooling or the integrator owns `.agents/`). Read.

### nit

2. **`src/laser_show/animation/modulator_evaluators.clj:379` (`at-point`):** this is new code with `(or point-count 1)`, `(or x 0.0)`, `(or y 0.0)` and `(or point-index 0)` as defaults. They copy `kf/calculate-spatial-position` and change no value. **Fix:** leave as is, or note it for the deslop pass. Read.
3. **Deleted `compiled-modulators-as-before-test` (6ab9c9d8):** these cases are no longer pinned anywhere:
   - `compile-point-index` and `compile-unified-keyframe-param` at point counts 0, 1 and 2 (effects-as-recorded uses 120-point frames);
   - two keyframes at one position, with `:step`;
   - an unknown driver.

   Also, `registry-property-test`'s interpreted-versus-compiled check is now always true for pos-x, pos-y, radial, angle and point-index, because 7becad71 makes the interpreted path call the compiler. The owner approved the deletion (Q07-1 a). **Fix:** optionally add a small table in `modulation_test` with those edge cases. Read.
4. **`animation/cue_timing.clj` (`update-cue-timing`):** the new docstring says a timeline cue "ends at (:length timeline-cfg)". That holds only without an enabled loop. It also lost two rules: a loop whose start or length isn't finite counts as off, and `:decay-beats` ends the cue once `:hold?` is false. Read.
5. **`animation/fit_guard.clj:198` (`guard`):** lost the record's key list (`:points-in :points :budget :min-fps :scan-rate :est-fps :guard-fps :reduced-pct :dim-pct`, with fps nil when there are no points), which the load meter reads. `smooth` lost its note on `:samples`. Read.
6. **`vibes/watchdog.clj:1` (ns docstring):** lost the pulse clock's two limits: a press held across a clock restart is never timed, and a gap of over 1 s between ticks doesn't count toward a stuck key's age. Read.
7. **`djlink/decks.clj` (`driving`):** "else the deck on air that started playing last" dropped "of the decks that can drive". Read.
8. **`test/laser_show/services/frame_service_test.clj:548`:** `:timing :bpm` is still on a fake effect, and nothing reads it now. a8053fd1 removed only multi_engine_test's copy. Devices lane. Ran (rg).

## Clean (no finding)

- **d8eb7a87:** nothing reads `:timing`, `timing-modes`, `:ui-hints :params` or `:corners`. Every `:default-mode` removed was `:visual`, which is the reader's default (`effect_param_ui.clj:93`), and every effect keeps a truthy `:ui-hints`.
- **04fc4556:** the row order is unchanged, and the description strings are byte-equal. A missing `:retrigger?` falls to `register-modulator!`'s `:or` false. `per-point?` equals having a compiler.
- **7becad71:** the old and new evaluators give the same value and the same nil guards. The clamped neighbours keep `calculate-interp-factor`'s wrap branches from running. The interpreted path isn't on the 60 Hz path: `make-param-resolver` uses it only for types without a compiler.
- The `janitor` fold, `role-option?` made private, and the `set!` lines are fine. The 46 old assertions from the modulation tests all appear, with equal tolerances, in `waves-at-a-beat-test`.
- **Safety stage:** only `test_pattern.clj`'s ns docstring changed. No safety var or file was touched.
- **Or-chain docstrings:** `show-seconds`, `djlink-beat`, `static-value`, `get-static-value` and `resolve-item` keep their named fallback chains.

VERDICT: land. Fix #1 before or with the integrator's docs pass; the nits are optional.
