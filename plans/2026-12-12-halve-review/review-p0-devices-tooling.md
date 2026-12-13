# Review: P0 devices + tooling lanes

**Reviewer:** read-only, at `halve-review/integration` HEAD a8053fd1.
**Diffs:** `git diff daee4a3f 7beda724^2` (tooling), `git diff daee4a3f 56da5efa^2` (devices).

## How it was checked (Ran)

- I wrote a form-level comparator (`/tmp/rvw/cmp.clj`). It reads each changed `.clj` at both revisions with `*reader-resolver*`, removes the docstrings, normalizes gensyms and compares the forms. Only the commits that say they change code changed any forms: `idn/{hello,stream,driver}`, `output/{addons,lsps}`, `input/{djlink,djlink_sim,gamepad}`, `profiling/jfr_profiler`, the eight device tests plus the new `devices_kit.clj`, `plan_links.clj`, `plans_check.clj`, `rig_shows_test.clj` and `replay_test.clj`. In `dev/`, `scripts/callgraph.clj`, `scripts/test_pyramid.clj`, `build.clj`, `multi_engine.clj`, `streaming_engine.clj`, `output_runtime.clj` and every other device src file, only docstrings changed.
- Both goldens, old and new, are `=` after `edn/read-string`.
- kondo `src test scripts --fail-level warning`: 0 errors, 0 warnings.
- grep: no remaining reference to any deleted var (the JFR fns, `djlink-sim/*`, `djlink/simulated?`, `gamepad/running?`, the 30 IDN constants, `descriptor-problem`, the old test helpers) in src, test, dev, scripts, docs or skills. The one exception is finding 1.

## Findings

### should-fix

1. **QUICKSTART.md:117-122.** Step 4 still shows `(jfr/start-recording!)` and `(jfr/dump-recording! …)` and says the recording goes to `profiling-results/jfr/`. Commit 68c45ca6 deleted both fns and that folder. `docs-test` doesn't catch it because the calls are inside a code fence. Fix: delete step 4, or replace it with "or start one with `jcmd <pid> JFR.start`", as `docs/PROFILING.md` now says. (Ran grep, Read)

### nit

2. **scripts/callgraph.edn:17.** `:keep` still keeps `laser-show.idn.hello/service-type-name` "kept with the constants (consolidation 12 § 10b)". The tooling lane deleted that keep-regex rationale because P0 dropped the unused constants, and nothing in src, test or dev calls `service-type-name`. Fix: delete the fn and `service-type-names` (it has no caller, so plan rule 3 allows it) along with the entry, or reword the reason. (Ran grep)
3. **Capped docstrings that lost a fact a caller uses.** Each fits back within the cap:
   - `backend/output_runtime.clj:243` `status`: `:fps` is the draw fps (frames drawn per second, not sent), and the `:kind :safety|:stuck` and `:busy?` entries were lost.
   - `output_runtime.clj:1` (ns): an engine enters the registry before its thread starts and leaves only after its close pair is sent; a stop drops any queued sync.
   - `input/timecode_hub.clj:57` `resolve-position`: the offset's sign (+ runs the show earlier, never below 0).
   - `input/midi.clj:146` `create-midi-handler`: the get-state keys `:mtc-input`, `:clock-input` and `:mmc-device-id` are now hidden behind "…".

   (Read)
4. **test/laser_show/backend/output_lifecycle_test.clj:642.** The `:during` interrupt now comes 10 ms into the call, not 50 ms, and the timeout is 15 s, not 10 s. The as-built note records the change, and the 150 ms slowed start still contains the interrupt. No guarantee is lost. (Read)

## Not findings (verified)

- **addons `jar-problem`:** it runs the old checks in the same order (descriptor checks, then the platform, then `bundles-problem`) and gives the same messages. `resolve-drivers` through `driver/with-loader` sets and restores the loader exactly as the inline code did.
- **`scan-rate-capabilities`:** the value is identical to the old IDN and LSPS literal.
- **`devices-kit/on-interrupted-thread`:** it keeps each old copy's `:before` and `:during` semantics. The walk's nil-on-timeout became `:timed-out`, and its caller was updated to match.
- **Tests:** none were deleted. The `gamepad/running?` and `djlink/simulated?` assertions now read the atoms directly.
- **New tooling code:** `stray-file?` and the `plan_links` scope are small and copy no existing code. The golden writers write the same values in the new layout.
- **Safety stage:** none of its vars changed. `multi_engine.clj` and `streaming_engine.clj` changed only in their ns and public-var docstrings (not `guard-safety`, `projector-frame`, `engine-inputs` or the sanitize call). The IDN oracles are untouched.
- **rekordbox `library` ns docstring:** it now says `"x:"` + Location for XML keys. That is correct per `xml.clj:49`; the old text said `"t:"`, which was wrong.

VERDICT: land (fix 1 at integration, a one-line docs edit)
