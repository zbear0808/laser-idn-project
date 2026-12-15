# Target steps: lane brief

Shared context for every phase's lane. The plan is `plans/2026-12-15-target-steps/00-plan.md` (owner: all ★ in § 11, 2026-12-15). The surveys in this folder hold the delete lists with `file:line` at `6f7df0f4`; re-check each citation at your HEAD before editing.

## Rules every phase keeps
- The plan's § 7 invariants are the spec. A test per invariant you touch, written red first.
- Platform alias: `mac-arm`. Focused namespaces only (AGENTS.md § Parallel Agents); the integrator runs the full suites, sweeps and timing tests.
- Kondo on `src test` at `--fail-level warning`, and `clj -M:mac-arm:reflection` (frame_service, routing and views/components are type-hinted dirs) before your reply.
- No comments, no private docstrings, no `or` defaults (AGENTS.md § Conventions). A new file in a pure dir (`routing/`) adds no `or`: `laser-show.or-defaults-test` holds it to `test-resources/or-default-baseline.edn`, which only shrinks. Moving `pattern-t` drops its two `or`s.
- Safety stage files are not touched. Audience gating follows § 7 invariant 6 exactly (owner's yes: Q11 ★). Any audience test you rewrite keeps its expected value; if one can't, stop and report.
- Delete old readers outright; no migration (AGENTS.md § No Users Yet).
- Commit small, one topic each. As-built notes go in `plans/2026-12-15-target-steps/as-built-<phase>.md`.

## The model (Q1, Q6, Q9, Q10 ★)
A cue (a grid cue `[:chains :cue-chains [col row]]`, or a show through `shows/cue-path`) may hold `:target-steps`:
```clojure
{:rows [:auto/left :auto/right]
 :steps [[:auto/left] [:auto/right] [] [:auto/left :auto/right]]
 :rate 2.0 :offset 0.0 :step-on :clock :clock :cue :restart-on :own}
```
At most one of `:target` and `:target-steps` (invariant 1). Each tick the cue's own target is the normal target of the lit rows at its step; `[]` is a rest (dark for everything that inherits the cue's target, no fall-through to column or show). Only the cue's own target steps: items, groups and tracks with their own target never move.
