# Check D: findings 1, 3 and 4 of report 06

**Status:** Review (2026-12-22)   **Last verified against:** 853fac6b

"Read" is code or a diff at `853fac6b`; "Ran" is a read-only `git` or `gh` call. No suite, TLC run, model edit or commit.

## Verdicts

| Item | Verdict | Report's severity | Mine |
|---|---|---|---|
| 1. Trailer and docs checks run after the land, and `ci-failures` doesn't read them | **Confirmed for the trailers, overstated for the docs test** | High | **Med** (should-fix) |
| 2a. Safety-stage model behind the code | **Confirmed as an unmoved sync commit; refuted as a wrong model**: 0 of 14 commits change anything it describes | Med | **Low** |
| 2b. Output-lifecycle model behind the code | Same: 0 of 3 commits | Med | **Low** |
| 3. `57fe8c25` and `1449efc2` have no trailer | **Confirmed as a fact, no breach of the owner's-yes list**: no expected value, tolerance or seed count changed, no assertion deleted | (evidence for a Med) | **Low** for the two commits and for the CI list |

## 1. The trailer and docs checks

### What holds

- **It can't run on a branch before a land.** `commit-trailers.yml:14-18` has only `push` to master and `pull_request` to master, with no `workflow_dispatch`. AGENTS.md's process has no PRs. *Read*
- **`ci-failures` never looks at it.** `scripts/ci-failures:27` fixes `WORKFLOW=build-and-test.yml`; `latest` and a SHA both list only that workflow. Only a run id given by hand reaches another workflow. *Read*
- **Three red master pushes, as listed.** *Ran* (`gh run list`, `gh run view --log-failed`): 3 of 138 push runs since 2026-12-02, none in the 23 pushes after 12-17. Each failed for the reason the report gives.
- **The two trailer reds were harmless.** `fe86dfbe` deletes the `:test-all` copy of the pin. It also lowers `one-receiver-in-every-alias-test` from 5 aliases to 4, which follows from that deletion. `36643f7b` and `949917cb` cancel out: the push's net diff in `deps.edn`, `dev`, `src` and `test` is empty. No remaining test alias's pin moved. *Read, Ran*

### What is overstated

- **"Can say green while it is red" happened once, not three times.** Only `7edc4a30` had both a green Build and Test run (49363734233) and a red Commit trailers run (49363734210). `9a901d44` and `1fed3076` had no Build and Test run, so the script would exit 2 with "no build-and-test.yml run", not say green (`scripts/ci-failures`, the SHA branch). The real hole there is the skill's "skip this step" (`integrate/SKILL.md:78`). *Ran, Read*
- **The docs test does run before most lands.** `test/laser_show/docs_test.clj` is in the `:test` suite, which the gate runs locally and on the branch in CI, and it is named again in the dev-mode step. What misses it is a docs-only land and the plan-deletion commit made after the gate (`integrate/SKILL.md:63`). 49938994633 was the second case. So the title is right for trailers only. *Read*
- **The oracle has other guards, before the land.** `idn/reference_test.clj:34-62` checks every IDN fixture's SHA-256, and `one-receiver-in-every-alias-test` fails when the aliases' pins differ. Neither stops a deliberate edit of both sides, which is what the trailer is for. The workflow says of itself that it "can't stop one" (`:11-12`). *Read*

### Missed by the report

- **A wrapped trailer isn't read.** `ac477179` and `79102fb9` both end in a `Safety-reviewed:` paragraph of several unindented lines. `git log --format='%(trailers)'` gives nothing for `ac477179`, and the key lookup is empty for both, so the check treats them as having none. On the land `2929d1fc` (run 50801892475) it warned about four commits that touch `safety.clj` or `frame_rules.clj`, `ac477179` among them, and the run was green. An `Oracle-change:` wrapped the same way would turn master red. *Ran*
- **The skill puts the trailer where the check doesn't look.** `integrate/SKILL.md:63` says to carry it in the merge message; the check lists `--no-merges` commits (`:84`). `2929d1fc` carries a full `Safety-reviewed:` trailer and still got the four warnings. *Read, Ran*

### Severity: Med, not High

The report says itself that it is High "because it is a gate that doesn't gate, not because of damage done". No oracle was loosened, no output or safety behaviour depends on it, a red is about one push and doesn't persist, and it is a record rather than a barrier. It is still worth fixing first among the tooling items, because the fix is small: run the same script before the land. That fix (Q1) should also say that a trailer goes on the commit itself, on one line or with indented continuation lines.

## 2a. The safety-stage model, sync `ba03c275`

**The sync commit is behind: confirmed.** 14 non-merge commits touched covered files. The report names 7, with "at least". `integrate/SKILL.md:49` asks for a TLC run and a moved sync commit on each such branch, and no merge message or commit since `ba03c275` records either for this skill. `6599fdc0` did it for the output model only, though `bf5f03c3` touches two of this skill's files too. *Ran*

**The model is wrong: refuted.** I read each diff on the covered files. No merge commit has a conflict resolution in them (`git show --cc` is empty). `multi_engine.clj`, `safety.clj`, `frame_rules.clj` and `test_pattern.clj` have not changed at all since the sync. *Read, Ran*

| Commit | What it does to covered files | Step, order, guard or status? |
|---|---|---|
| `e397b071` | Long casts and `:warn-on-boxed` in `output_errors`, `output_runtime`, `streaming_engine`, `show_clock`. `record`'s `cond` becomes two `if`s with the same three branches; `projector-status` only gains `(long frames-sent)` | **No.** Same keys reported and cleared, same status order |
| `ec595062` | `show_clock` reads a constant directly | **No** |
| `e177082f` | Takes the unchecked math back out of `streaming_engine` | **No** |
| `b375ba41` | Deletes the macro `kernel/dark?` | **No.** `frame/dark-at?` is the same rule |
| `799344df` | `frame/do-points` replaces three loops in `kernel_run` | **No.** Same points in the same order: the array length is a multiple of 5. `finite-at?` is untouched |
| `6d63ac64` | `frame/drawn?` and `frame/array`, for the preview and the add-on API | **No.** Neither the zone nor the sanitizer calls them; `drawn-at?` keeps its rule |
| `94e61f28` | Deletes the interpreted fallback in `make-param-resolver` | **No.** Every type the branch lets in has a compiler (`modulators.clj:139-143`, `modulation.clj:88-113`). If one hadn't, the effect would throw, which `EditChain`'s throwing effect already covers |
| `f398a33e` | A base context shared per thread, keyed by the timing context's identity and the point count | **No.** New shared state, but a `ThreadLocal`: no other thread sees it, and it is built from the immutable map it is keyed by |
| `bf5f03c3` | The k-th projector's first open waits k × 100 ms | **No.** It comes before any session or frame. The wait reads as `:starting`, never OK, and a safety error still comes first in `projector-status` |
| `45be46cf` | One long cast | **No** |
| `a984ac77` | `on-points`, `with-params`, `kernel` macros; `zero-rgb!` through a macro | **No.** `make-effect-stage` and `apply-effect-chain`, with the unknown-effect `[]` and the one-by-one skip, are untouched |
| `b2038cf2` | Those macros evaluate arguments once and assert their options | **No.** The asserts run when the macro expands |
| `b42371e8` | `send-provided!` takes one more clock reading and records the send in a ring; `tick!` reads the clock first and records the tick after its publish | **No.** Sanitize, `prepare`, `@running?`, `:send-frame!` keep their order. `tick!` still reads app state once and publishes once |
| `4b793139` | `tick!` works out the frame stats after the publish, not before | **No.** Stats only; `stats-step` reads no app state and catches its own throw |

**One stale citation, not a model error.** `SendSanitized`'s row cites `streaming_engine.clj:389-394`. The sanitize call is now at 393 and the send at 398. Fix it when the sync commit moves.

**Severity: Low.** These branches also changed none of the files or call lines on AGENTS.md § Safety Stage's list, so they didn't break the owner's "model-check before it lands" rule. What they skipped is the integrate skill's line 49.

**For the report's M1 (CI fails until the sync commit moves):** in this sample it would have fired on 14 commits and been noise on all 14. That favours a warning, or one check by the integrator at the land, over a failing CI job. The sample is about two days, so it says nothing about how often a real drift would come.

## 2b. The output-lifecycle model, sync `bf5f03c3`

**Behind: confirmed. Wrong: refuted.** The report's own reading is right. *Read*

- `45be46cf`: a long cast on the stagger's slot. No.
- `b42371e8`: a clock reading between the frame provider and `send-provided!`, and a ring write after `:send-frame!` returned, where another profiler write already was. No read or write of `:running?`, `:session` or `:stop-deadline`, no driver call, and no guard or wait moved. A throw from that write would set `last-threw` after a lit send, as the old one's would have; its arguments are clock longs, so I see no way for it to throw.
- `83bde21a`: `docs/OUTPUT_DRIVERS.md` only. Its §1.7 edit is in C-1's list of accessors. C-3, C-4, C-8, C-9, C-10 and C-13, §1.4 and §1.6a are unchanged.

**Severity: Low.** Move the sync commit after `output-start/q4` lands, as the report suggests.

## 3. `57fe8c25` and `1449efc2`

**Neither commit has the trailer: confirmed.** Neither touches a file on the workflow's list, so there was no warning. *Ran*

| | `57fe8c25` | `1449efc2` |
|---|---|---|
| Files | Four safety tests and `test_support/points.clj` | Four new files: two tests, two goldens |
| Expected value changed | No | No. It records two goldens for the first time; none existed to change |
| Tolerance changed | No | No |
| Seed or case count changed | No | No. New tests, 20,000 cases each |
| Assertion deleted | No: no `is`, floor or `deftest` is in the diff | No: additions only |

- `57fe8c25` replaces four copies of one helper with `points/holdable-points`. The shared one also accepts double arrays, which the two `safety_*` copies didn't. That changes no case: `safety_as_before_test`'s generators make vectors, lists, `vector-of` and odd values, never a double array. The two `frame_rules_*` copies accepted them already. *Read*
- Both goldens are byte-identical from `1449efc2` to `853fac6b`, and Build and Test was green on `9deaf82d` and `853fac6b`. *Ran*

**Did they need the owner's yes? No.** AGENTS.md § Safety Stage lists "new tests, and refactors that leave the safety assertions alone" as free. The yes is for an expected value, a tolerance, a seed count or a deleted test. The trailer belongs to "an approved change". Both also landed under merges whose trailers say the owner approved them and reviewers read them: `2929d1fc` for `1449efc2`, `9deaf82d` for `57fe8c25`.

The report doesn't claim a breach. But "added two with their goldens" beside "changing a golden's expected values is on the owner's yes list" reads like one, and should say that none was changed.

**The gap in the CI list is real, and Low rather than Med.** A later edit to these goldens would pass without a warning. But the check only warns, its run stays green, and the four warnings on `safety.clj` and `frame_rules.clj` in run 50801892475 show that a warning by itself gets no attention. Adding the files (Q3) is cheap and right. It matters only together with Q1, where someone reads the output before the land.
