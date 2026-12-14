# As built: tech-debt Phase 2, lane timeline

Branch `tech-debt-p2/timeline`, base `tech-debt-p2/integration` (0a5a4067). Plan: `04-architecture.md` MR2, LE1, MR3. Not merged, not pushed.

## Commits

| Commit | What |
|---|---|
| 6e7f9457 | MR2: `recording/boundary` splits into `boundary-kind`, a classifier that returns `{:kind :close [end end-ms ended] :open {:start :start-ms :at-loop-start?} :stopped?}` or nil, and `apply-boundary`, the one apply step. `punch-opens` became `punch-open`, which returns an open spec. |
| 5d69affd | LE1, step 1: one fold. `fold-start`, `fold-entry`, `fold-close` and `fold-carry` say what an entry does to the open voices, presses, blackout and look. `pass-takes` turns each closed piece into a take (`take-piece`), and the overlay turns it into a span (`span-piece`). `sp-voice`, `sp-close-voice`, `sp-close-press` and `sp-carry` are deleted, along with sp-start's `or` baseline entry. |
| 9640b978 | LE1, step 2: `recording.clj` (1,672 lines) splits three ways. `timeline.recording` (789) keeps the session, its settings, the clock side and `boundary-kind`. `timeline.recording-capture` (221) has `capture`, `capture-step` and `capture-clock`. `timeline.recording-takes` (706) has the fold, `write-pass`, `capture-plan` and the overlay. Callers change only their requires. Fourteen session helpers are now public with a docstring each. |
| 91e0ebd4 | MR3: take editing moves to `timeline/takes.clj`, which edits one track's takes as `{:items :track}`. `model`'s `edit-takes` finds the leaf track and writes back what comes out, and `apply-op` normalizes. `clip-to`, `with-offset`, `mark?`, `min-clip-length`, `normalize-take-list`, `normalize-take-keys` and `backed?` move with it. `model/add-take` is gone: callers use `{:op :add-take …}` through `model/apply-op`. model_test's take tests move to `take_edits_test.clj`. `docs/RECORDED_SHOWS.md` C-3 is updated. |
| f33704f1 | deslop: `copy-source` and `normalize-spans` became private, because the callgraph showed they're used only inside their own namespace. |

## Allocation scorecard (MR2, rule 9)

Run with `clj -M:mac-arm:test scorecard`: JDK 25, Apple silicon, escape analysis off. The outputs are in `test-results/scorecard-*.txt`, which git ignores.

| | tick-recording | tick-capture |
|---|---|---|
| before (0a5a4067) | 477,677 | 221,380 |
| after MR2 | 477,750 | n/a |
| after all four commits | 477,750 | 221,380 |

The baseline is 476,911. A quiet tick's classifier returns nil and allocates nothing. The +73 bytes is inside the run-to-run spread.

## Tests

- **Red runs.** MR2: `recording-boundary-test` failed to load with "No such var: recording/boundary-kind", then passed. LE1 and MR3 are refactors pinned by existing tests that passed before and after: `consecutive-passes-agree-with-their-writes-test`, `spans-agree-with-pass-takes-test` and the rest of `recording-spans-test` (also with `RECORD_SPANS_FUZZ_SEEDS=30`), plus model, takes, takes-walk and takes-pin tests.
- **Green on the last tree.** Unit: recording, boundary, spans, walk, property, count-in, recording handlers, transport walk, show-clock, the overlay view, model, take-edits, takes, takes-walk, takes-pin, timeline handlers, replay, automation, frame-service, inspector, shows handlers, or-defaults, comments, docs and scorecard. Headless UI: `timeline-record-test`, `takes-test` and `timeline-editor-test`.
- **Lint.** kondo on `src test scripts` and on `dev`: 0 warnings. The reflection check passes.

## Deviations

- **Capture's write path.** `capture-plan` and its helpers went to `recording-takes`, not `recording-capture`. They write takes through `pass-takes` and `lay-takes`, and this keeps the layering acyclic: session ← capture ← takes.
- **Lowering the take helpers.** MR3 says to move "shared track and clip primitives down". Instead, take editing gets the items and the track from model, so it needs no track-tree code. Only the clip arithmetic moved down (`clip-to`, `with-offset`, `min-clip-length`), with one alias change in each of 10 caller files. The track-tree walks stay in model: `normalize-track-takes`, `takes-by-track` and `widen-spans`.
- **`lay-takes`** now calls `model/apply-op` with `:add-take`. It used to call `model/add-take`, which normalized on its own.
- **Files outside the row.** The split touched callers' requires and aliases in `animation/show_time.clj`, `events/core.clj`, `events/handlers/recording.clj` and `events/handlers/timeline.clj`, the views `timeline/recording.clj`, `gesture.clj` and `inspector.clj`, and their tests. It also changed one docstring in `state/domains.clj` that names `capture-mark`.
- **The boundary-kind docstring** was cut to three lines in 9640b978, because comments-test caught MR2's longer one.

## What's left

- `recording_test.clj` still tests all three recording namespaces. Finding 9 suggests splitting it to match. Not done.
- `recording/leaf-tracks` copies model's private `every-track` walk. This was already there before this lane.
