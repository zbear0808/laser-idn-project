# Tooling lane, wave 2: as built

**Status:** Built (2026-12-23), not merged   **Branch:** `improvement-review/w2-tooling`

Items 0.4 and 0.5 (D14 A). Both findings still held at the base, `34dec829`.

## Commits

| Commit | Item | What |
|---|---|---|
| `c105dc8f` | 0.4 | The safety model's one stale citation; FS4 and FS5 as fixed in `docs/FORMAL_VERIFICATION.md` |
| `e14e8e6b` | 0.4 | The safety model's sync commit, `ba03c275` to `c105dc8f`, alone |
| `656113e6` | 0.4 | The trailer check warns of a model behind its code |
| `fe7f3256` | 0.5 | `nightly.yml`, `scripts/sweep-walks` |

## 0.4: the warning

- `clj -M:tlc --stale` reads git alone and prints one line for each verify skill whose covered files differ from its sync commit's. It exits 0. `scripts/check-trailers`, the gate's first step, runs it on the checkout being landed and passes whatever it says.
- **What it warns about** (from verify-d): a net change, once for each model. A line for each commit would have been 14 lines of noise for the safety model; edits that cancel out say nothing. It can't tell a constant from a new step, so someone still reads the diff.
- It doesn't run on CI: a warning in a green run goes unread (verify-d §3), and the trailers job has no Clojure.
- Today it prints one line: `verify-output-lifecycle`, one commit to `docs/OUTPUT_DRIVERS.md` since `411be0e9`. That skill is another session's.
- `stale` threw a NullPointerException for a sync commit that isn't in the clone; it now says so.

## 0.4: the safety model

**Outcome: in sync.** No model, invariant or Recorded cell changed, and no safety-stage code or test was touched.

`clj -M:tlc` listed 19 commits since `ba03c275`. verify-d judged the 14 non-merge ones up to `853fac6b`. The other five:

| Commit | What it does to covered files | Step, order, guard or status? |
|---|---|---|
| `411be0e9` | The opens' stagger, 100 to 50 ms | **No.** A constant, before any session or frame |
| `c76a3529` | The show clock sends its status again while the BPM isn't the MIDI clock's | **No.** `status-step` runs after the tick's publish, on the state the tick already read, inside its own catch |
| `2ea88ca0` | `frame/twin`: a second Frame over the same points | **No.** Only the preset memo calls it, before a picture is composed. The zone and the sanitizer don't |
| `fb853472`, `8f6429ad` | Merges | **No.** `git show --cc` is empty: nothing was settled in them |

TLC: exit 0, 586,848 states, all eight invariants `holds: as recorded`, before the move and again at `c105dc8f`. `replay.clj` gives what the skill says for FS1 to FS5.

## 0.5: the nightly

- **When:** 07:17 UTC on master, or `gh workflow run nightly.yml --ref <branch>`.
- **Which walks:** `scripts/sweep-walks PART` finds every test namespace that reads `<AREA>_SEEDS`, 42 of them, and runs each whole at 200 seeds. A new walk is swept without an edit. `sweep_walks_test.sh` (CI's lint job) fails if a walk is in no part, or if the workflow's parts aren't the script's.
- **Time limits:** 60 min a job. Estimates are each walk's CI time at its default seeds (run 51107854739) scaled to 200; no 200-seed run was made here.

| Part | Namespaces | Estimate |
|---|---|---|
| `output` | the output walk | 15 min |
| `safety` | `safety-test` | 17 min |
| `safety-pins` | `safety-as-before`, `safety-frame` | 14 min |
| `frames` | the rest of `animation/`, `idn/` | 23 min |
| `rest` | everything else | 11 min |

- **Timing:** `:test-timing`, headless, `continue-on-error`. What it printed goes on the run's summary page.
- **Skip:** a scheduled run skips a commit that already has a green nightly. A red one runs again, so the newest run stays red until its seed is fixed; skipping on "master hasn't moved" alone would show green over a red.
- **`ci-failures`** asks for runs by workflow, so it never took the nightly for the push's. Its test now pins that. `scripts/ci-failures <run id>` reads a nightly.

## Red, then green

| | Red | Green |
|---|---|---|
| `tlc-test` | no `stale-warnings`; then the NullPointerException | 37 tests |
| `check_trailers_test.sh` | 3 failed | passes |
| `sweep_walks_test.sh` | 7 failed without the script | passes |
| `ci_failures_test.sh` | none: the three new cases pin what already held | passes |

Also: actionlint on every workflow; kondo on `src test scripts`; `docs-test` and `comments-test`. Every part at `--seeds 1`: `output`, `safety`, `safety-pins` and `frames` pass, `rest` fails on the finding below.

## Found: `RECORD_FUZZ_SEED=1` fails

`laser-show.timeline.recording-walk-test`, three runs of three, with no product code changed on this branch. The first nightly will be red until it's fixed. Not looked into: the timeline is the clips lane's.

```text
RECORD_FUZZ_SEED=1: {:invariant :ledger, :why "a press item no press played", :item [:flash 0.3999999999999984], :presses [[:flash 0.3282051282050298]], :step 8}
steps: [[:record] [:pause] [:tick 26] [:record] [:tap] [:tick 26] [:tap] [:press :flash :input 300]]
```

Two taps change the tempo between Record and the press, so the walk's beat and the pass's may differ over which tempo counts. That is a guess from the steps. The three other failures in a one-seed run are the walk's "enough passes" floors, which follow from the first.

## Deviations

- `docs/FORMAL_VERIFICATION.md` isn't on this lane's list. Its safety section still said P4c breaks, and the maintain skill puts that section in scope.
- The skip needs a green run, not only an unmoved master (above).

## For the integrator to watch

Nothing here has run on GitHub.

1. **Branch run, `lint`:** the new `sweep-walks test` step, and the longer `check-trailers` test, on Ubuntu.
2. **A dispatched nightly,** once `nightly.yml` is on master: GitHub dispatches only a workflow its default branch has. Read each part's time against the table. A part over 40 min wants splitting, in `part_of` and the matrix.
3. **`rest` will be red** on seed 1 of `RECORD_FUZZ`. Other walks may have bad seeds in 1 to 200 too, and the walk races' `0x11` (seeds 59 and 86) may show in `output`.
4. **The timing job** is green whatever its tests do; its summary page has their numbers. Its 30 min limit is a guess: no CI run of those tests exists.
5. **The second scheduled night with master unmoved and the first green:** `check` says which run passed, and the other jobs are skipped.
6. **After merging the other lanes:** if clips changes `show_clock.clj`, the trailer check will warn that `verify-safety-stage` is behind. Read that diff against the step table and move its sync commit again.

## Requests

- **`test/laser_show/routing/rig_test.clj`** (no lane's): `ROUTING_FUZZ` is the one walk whose failure doesn't print its seed. In its last assertion, replace `(is (= (rig/refs-for s p) (get g p)))` under `(doseq [p (conj (keys (:projectors s)) :unknown)]` with `(is (= (rig/refs-for s p) (get g p)) (str "ROUTING_FUZZ_SEED=" seed " " p))`.
- **`AGENTS.md`**, § Testing, at the end of "Seeded walks and properties": "`nightly.yml` sweeps every walk at 200 seeds on master (`scripts/sweep-walks`): read a red one with `scripts/ci-failures <run id>`."
- **`.agents/skills/integrate/SKILL.md`**, the gate's step 1, at the end: "It also warns of each formal model behind its code: when the branch caused it, read the change and move the sync commit before the land (step 3's `clj -M:tlc`)."

## Fix round (review-wave2-r2-rest, 2 and 7 to 9)

| Commit | Finding | What |
|---|---|---|
| `2480a96f` | 2 | `sweep_walks_test.sh` lists every file under `test/laser_show` that mentions a walk's seeds, a looser search than the script's, and fails on one in no part. `sweep-walks` reads a call split over lines, or by another alias; a walk whose area it can't read is an error |
| `2480a96f` | 7 | A part with no walks is an error, with `--list` too |
| `9142c42e` | 8 | `--stale`: "Model not checked: … no Sync: line in its SKILL.md" |
| `9142c42e` | 9 | `check-trailers` stops the models' check, and the processes it started, after 60 s (`CHECK_TRAILERS_MODELS_SECS`), warns and goes on |

Red first: 9 checks in `sweep_walks_test.sh`, 2 in `check_trailers_test.sh`, 1 in `tlc-test`; all pass now, with shellcheck at warning level, actionlint and kondo on `scripts`. The parts still hold the same 42 namespaces.

`RECORD_FUZZ_SEED=1` passes on this base: the clips lane fixed the walk's ledger, so the finding above is closed and `rest` has no known bad seed.

## Left

Nothing in these two items.
