# Review, wave 3: the output path and the safety stage

Range `086de549..2cde1f6f` on `consolidation2/integration`. Reviewer: read-only.

## Ran

- `clj -M:mac-arm:test` with `-n` frame-rules-test, output.driver-test, output.api-test, output.lsps-test, idn.hello-test: 48 tests, 17,778 assertions, 0 failures. Then idn-stream-test and streaming-engine-test: 49 tests, 0 failures.
- kondo on `src/laser_show/{idn,output,backend}`, `test/laser_show/{idn,output}` and `scripts`: 0 errors, 0 warnings.
- The commit-trailers workflow's script run locally over the range (`BASE_SHA=086de549 HEAD_SHA=2cde1f6f`): no Oracle-change error. One Safety-reviewed **warning**, on `11d68932` (D-2's `se/stop!` → `test-engines/stop!` rename, in streaming_engine_test hunks whose headers name safety tests).
- A diff of ccb66525's deleted lines against 62734ffc's added lines: the 28 values match byte for byte. The only extra lines are the `§7.2` comment and the two section headers. §7.2's "SHALL time out after 1 second" checked against `docs/IDN-Hello-2022-03-27-draft.pdf`.

## Verified (Read)

- **Safety zone is still the last stage.** `cut-frame` keeps a prefix of the sanitized frame and adds dark points at that prefix's last position, so it adds no lit segment and no new position. The cut runs in `sanitize-frame`'s 2-arity, inside the streaming loop's `try` (streaming_engine.clj:367), so a throw goes to `:on-error` and then `[]`. Every driver gets the cut frame: `:max-points` is set in `create-driver-engine`.
- **It ends dark in every case:**
  - An empty frame is returned as it is.
  - A limit of 1 or 2 becomes 2, giving `[d, dark copy of d]`.
  - NaN points are dropped before the cut.
  - A frame whose last kept point is already dark is kept as it is.
  - The new frame still starts dark, because n−1 ≥ 1 keeps its first point.
- **No new allocation when the frame fits:** `edge-dwell` is `^:const`, so `(max (long n) 2)` is primitive, `count` is O(1), and the vector comes back `identical?`. This is from reading the code; no scorecard was run.
- **Add-on compatibility (decision 4):** nil, 0, −3, NaN, Inf and `"4096"` all mean no limit; 1e30 is capped at `Integer/MAX_VALUE`. `frame-limit-test` and `driver-max-points-is-honoured-test` cover these.
- **The limit stays current:** `output-runtime/wanted` keys on `:output-config`/`:driver-config`, so a new bit depth builds a new engine with a new limit.
- **No safety test's expected value changed.**
  - `frame_rules_test` only gained tests, and `safety_test` is untouched.
  - In `multi_engine_test`, only the `create-engines` tests were rebuilt, keeping every assertion.
  - The only changed expectation is `lsps_test:210`, an LSPS wire pin that MR1 planned.
- **The idn lane's deletions and the oracle:**
  - No callers are left anywhere of the deleted Hello registry, ping, close and abort, `fragment-count` or `fragmentation-stats`.
  - The integration suite is gone with no leftover references in deps.edn, CI, the docs or AGENTS.md.
  - The idn-mock-receiver pin is unchanged (5 lines, the same sha), and reference_test and idn-reference are untouched. **No Oracle-change trailer is needed.**
- **The global counter:** every `wrap-channel-message` caller passes `:sequence`.
- **The regexes:** the lint regex and the call graph's `:keep-regex` match only public `laser-show.idn.<ns>/UPPER` vars, and there are no nested idn namespaces.

## Findings

1. **nit, Read.** frame_rules.clj:39: the "already dark" shortcut checks only the last kept point. Today `edge-dwell` is 1, so this is equivalent. If the hardware check raises it, a cut ending `[… lit A, dark B]` would get one dark sample before the jump, while a lit-ending cut gets `edge-dwell`. B is also reached by a dark move, not held still, yet C-12 says "held still" (OUTPUT_DRIVERS.md:151). The table test's `(= 1 edge-dwell)` guard would flag a change. A possible fix is to require the last `edge-dwell` kept points to be dark. It is a safety-stage change, so it is the owner's call.
2. **nit, Read.** output/driver.clj:236: `frame-limit` special-cases `:idn`, while idn/driver.clj:193 declares `:max-points-per-frame nil` even though IDN frames are cut at 6,524. The limit is also computed twice (idn/driver.clj:37). Fix: have the IDN driver own one `frame-limit [config]` and make its descriptor say so.
3. **nit, Read.** idn/stream.clj:294: `limit-points` still takes the first n points, which can end lit. The app no longer reaches it, and the as-built says so. Delete it or route it through `cut-frame` in tech-debt/07 (the idn lane's file).
4. **nit, Read.** hello.clj:118–134: the docstring still says "opts: Optional map", but `:sequence` is now required. A missing one fails later in `create-packet-header`, and `:or {client-group 0}` is still there (Defaults rule). Fix: make `sequence` a positional argument.
5. **nit, Read.**
   - output/api.clj:82: `api/cut-frame` doesn't say n must be a count; nil throws an NPE.
   - C-12 says LSPS uses `api/cut-frame`, but it calls `frame-rules/cut-frame`, the same function.
6. **nit, Ran.** `11d68932` gets a Safety-reviewed CI warning. It's only a rename, so expect the warning and ignore it, or say so in the merge message.
7. **nit, Read.** streaming_engine.clj:7: the docstring line is 131 characters long; reflow it.

VERDICT: 0 blockers, 0 should-fix, 7 nits
