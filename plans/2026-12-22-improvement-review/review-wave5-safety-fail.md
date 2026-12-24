# Wave 5 review: the safety part, failure and structure

**Read at:** `6f612fd9` · **Under review:** `c583331d`, with `bd27721a` (which it builds on) and the replay's stub in `6f612fd9`
**Verdict:** LAND AFTER FIXES. No code has to change: both should-fixes are steps the land still owes.

## Findings

### 1. should-fix: the model's sync commit is two covered commits behind (*Read*)

`.agents/skills/verify-safety-stage/SKILL.md:84` still says `Sync: 9f410456`. `bd27721a` and `c583331d` both change `src/laser_show/animation/effects.clj`, which the skill covers. `docs/FORMAL_VERIFICATION.md` and the `integrate` skill want the sync commit moved, in a commit of its own, even when no step changes.

I read both commits against the step table and the seven triggers. **The model's actions are still true:**
- No step, order, guard, shared state, wait or promise moves. `SafetyStage.tla` and `.cfg` are unchanged since `9f410456`.
- "An effect that fails (as it's made, or at a point)" still ends in `failed-to-build` or a throw, so `:clean?` is false. A factory of the wrong arity is one more way to fail as it's made.
- The per-thread cache `bd27721a` removes was a `ThreadLocal`, so no other thread's step could see it.
- `multi_engine.clj`, `safety.clj`, `frame_rules.clj`, `kernel_run.clj`, `streaming_engine.clj` and `output_runtime.clj` don't change in the wave.

**Fix:** move `Sync:` to a commit that has both, in its own commit.

### 2. should-fix: what the land still owes a safety stage change (*Ran* `check-trailers`; *Read* the rest)

- **Trailer.** `scripts/check-trailers 082331d8 HEAD` warns that `c583331d` has no `Safety-reviewed:`. Put it in the merge message, which speaks for the commits it brings in.
- **Cost.** AGENTS.md asks for the scorecard and a timing probe on a quiet machine. The as-built note says all metrics were green, but its table has no `:calibration` or `:projector-frame*` row, the ones this code runs in, and no timing was measured.

**Fix:** quote those rows, before and after, and time the probe once no lane is running.

### 3. nit: most stubs that must fail would pass with the wrong arity (*Ran*)

With every test stub forced back to four arguments, only 4 tests fail across the three files. These stay green, because an arity error also reads "failed at <name>":
- `calibration_dark_test.clj`: `a-calibration-effect-that-fails-darkens-the-laser-test`, `a-failing-effect-without-a-name-is-named-by-its-id-test`
- `multi_engine_test.clj`: every test on `failing-calibration-effects`

The replay's stub had this same problem until `6f612fd9`, and `replays-load-test` can't see it: it loads the file and never runs `-main`, where the stub is registered. All of them are right today, and the weakness is older than this commit.

**Fix, optional:** in those tests, also check the `[:effect id]` error's text ("test: can't be made", "test: a point"). That tightens a safety test, which AGENTS.md calls free.

### 4. nit: indentation (*Read*)

The stubs' `(run …)` lines kept their old column when `[_ _ _ _]` became `[_ _]`, so they sit four columns too far right, for example `calibration_dark_test.clj:188` and `multi_engine_test.clj:480`.

## What I checked

### The three safety tests still fail for what they guard (*Ran*)

One JVM, scratch script outside the repo. It redefined one function at a time and ran the three namespaces. Cells are failing tests. The baseline, and a last run with everything restored, passed 3,974, 47 and 283 assertions with none failing.

| Change to the code | calibration-dark | ceiling | multi-engine |
|---|---|---|---|
| A. `make-effect-stage`'s catch gives nil | 1 | 0 | 1 |
| B. an unknown effect gives nil | 3 | 0 | 1 |
| C. a bad return gives nil, no throw | 1 | 0 | 0 |
| D. the call passes four arguments again | 7 | 4 | 16 |
| E. `params` and `ctx` swapped | 2 | 2 | 9 |
| F. `:clamp-after?` never passed | 0 | 0 | 0 |
| G. `built-step` always true | 1 | 0 | 1 |
| H. `:clean?` always true | 8 | 1 | 5 |
| I. catches `Exception`, not `Throwable` | 0 | 0 | 0 |

- **F** isn't a safety promise. `effects_kernel_test.clj` checks it: a resting effect with `:clamp-after? false` makes no stage (*Read*).
- **I** stays dark: `multi-engine/run-chain` catches `Throwable` around the whole run (*Read*). This commit doesn't touch that catch.

### No assertion or tolerance changed (*Read*)

The commit's diff of the three files is 13 stub signatures and nothing else. Nothing after it in the wave touches them.

### `make-effect-stage` at the new arity (*Read*, and *Ran* where said)

- The factory call, `setup-params` and `stage-of` are all still inside the `try`. The unknown branch and `chain-run` don't change.
- **Nil stage:** still "nothing to do", and clean. The frame comes back as it was.
- **An add-on left at four arguments** (*Ran*): `:clean?` false, named in `:failed`, with an `ArityException` under its `[:effect id]`. So it darkens a laser in a calibration, and is skipped with its error in a cue.
- No factory or stub with four arguments is left in `src/`, `test/`, `dev/`, `scripts/`, `.agents/` or `test-resources/`.

### Caches and live edits (*Read*, and *Ran* where said)

- **Chain memo** (`frame_service.clj`): its key is the slot, the very input frame, the effects bit for bit and the registry. It has never held the context, so a smaller context changes no key. An edit, or an effect registered again, misses.
- **What a kept chain may read** (*Ran*): every built-in effect with `:reads-time? false`, at its defaults and at other values, drew the same bits at two timing contexts and at none. Only Trace Fade differed, and it says it reads time.
- **Setup cache:** keyed by the instance's and the definition's identity. An edit makes a new instance. Values that are automated or on timed keyframes are still worked out each tick, and kernels are never cached.
- **Modulation context:** one per timing context, by identity, per thread. Dropping the point count from it is safe: compilers take the count as an argument, and nothing reads `:time-ms` or `:bpm` from it.
- **Calibration** uses no chain memo. It runs on every frame from the snapshot's chain.

### The replay's stub (*Ran*)

The skill's command exits 0 and every result line matches what SKILL.md says it prints. With the stub at four arguments, FS6's two readable-chain lines change to "Its calibration failed at Not a frame": dark, but for the wrong reason. `6f612fd9` puts back the case FS6 is about, a chain that throws as a whole.

## Not run

TLC (the spec is unchanged and exit 0 is recorded), the scorecard, timings, the full suites, seed sweeps. The views lane isn't in this tree.
