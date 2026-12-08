# Consolidation review: shared brief

**Worktree:** `/Users/zubair/Documents/github/laser-idn-worktrees/consolidation-review`, branch `consolidation-review/review`, based on `repo-deslop/integration` at `998732ea` (the deslop pass is done there; master gets it next). Read the code **in this worktree**, not in the main checkout.

**Output folder:** `plans/2026-12-07-consolidation-review/` in this worktree. Write only your own file there.

## The owner's goal

Make the repo **smaller**: consolidate repeated logic, delete redundant checks, and simplify infrastructure or code organization that is more complicated than what it does. Net lines deleted is the measure. Behaviour stays the same unless a finding says otherwise and names the owner decision it needs.

## What to look for (in your scope)

1. **Repeated logic:** two or more fns, blocks or `let` shapes doing the same job (copied readers, copied validators, copied view builders, copied handler bodies, copied test setup). Name every copy with file:line, and the one home it should move to (prefer an existing helper over a new one; grep `common/util.clj`, `animation/cue_timing.clj`, `state/extractors.clj`, `test_support/` first).
2. **Redundant checks:** a value checked again after the layer that makes it already guarantees it (a guard behind a constructor, a migration or `normalize-*`; `finite` re-applied; nil checks on a value never nil; `try` around code that can't throw a caught type; spec/validation duplicated between handler and domain fn). Show the guarantee's file:line.
3. **Over-complicated infrastructure / organization:** pass-through namespaces or fns (the deletion test: delete it; does complexity vanish or reappear in callers?), registries/multimethods/protocols with one implementation, wrapper layers, namespaces split so finely that one concept lives in many files, or a god namespace that should split. Configuration or indirection that nobody varies. Dead code: public vars with no caller outside their own tests (check with `rg`), feature flags always on, unused keys in state.
4. **Size hot spots:** the largest files in your scope and what in them is boilerplate that a data table, a helper or a macro-free higher-order fn would cut.

## Don't propose

- Anything already covered by `plans/2026-12-07-repo-deslop/` (the `or` defaults and slop it swept) or an open plan in `plans/2026-12-04-tech-debt/` — reference the plan item instead, and say if it's stale.
- Coarser cljfx subscriptions (fine-grained on purpose), moving the safety stage (report only), deleting safety or oracle tests, removing type hints, `cue-timing/finite` reads of file/device numbers, per-tick catches. A change of shape on the 60 Hz path (`services/`, `backend/`, `idn/`, render fns in `animation/`) needs a note that it needs evidence.
- A protocol/registry/macro with one user. A helper that saves fewer lines than it costs.

## Each finding

- Title, **badge** (Strong: passes the deletion test or ≥ 3 real copies; Worth exploring; Speculative), **est. lines saved** (rough, src and test separately), effort S/M/L, risk.
- Every site with `file:line` at `998732ea`, what's repeated or redundant, the proposed one home or deletion, and the tests that pin the behaviour.
- *Read* or *Ran* (what you ran).
- End your file with a **Rejected** list: candidates you looked at and kept, with the reason, so the next run doesn't re-suggest them.

## Report shape

`plans/2026-12-07-consolidation-review/<NN>-<area>.md`:
1. Summary (3–5 sentences, with total est. lines saved).
2. Findings, numbered, ranked by lines saved × confidence.
3. Proposed work: Quick wins / Medium / Larger, each with steps, files, effort, risk.
4. Order and dependencies on other areas (01 views, 02 events/state, 03 animation/routing, 04 timeline/vibes/input, 05 output/tooling, 06 tests A, 07 tests B, 08 cross-cutting).
5. Rejected.

Write the file early and add to it as you go.

## Reviewer rules (from `.opencode/agent/reviewer.md`)

- Change no repo file but your report file; scratch probes go outside the repo (e.g. `/tmp`). Git: read-only commands only (no commit, checkout, stash, reset, etc.).
- Read and grep first. Run only what a claim needs: kondo on your paths, or one focused test namespace (`clj -M:mac-arm:test -n <ns>`). Never the full suites, UI suites, `^:timing` tests, seed sweeps, the scorecard, a benchmark or the app: other agents share this machine.
- Reply when done: the top findings by lines saved (summary under 3,500 characters), then the line `VERDICT: <N findings, ~X src lines / ~Y test lines saved>`, then the report path.
