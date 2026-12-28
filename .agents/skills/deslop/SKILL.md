---
name: deslop
description: Clean agent slop out of a branch's own diff before it is reviewed or landed - comments, private docstrings, `or` defaults, literals for named values, unused bindings, needless nesting, copied checks - without changing behaviour, and without touching what this repo's rules require (type hints, finite reads, per-tick catches, the safety stage). Use when a lane finishes, before integrating, or when the user says deslop or clean up the diff.
---

# Deslop a branch's diff

Adapted from cursor/plugins `deslop`. The diff should read as if someone who knows this code wrote it. Several things that look like slop elsewhere are required here: read **Keep** before you remove anything.

## Scope

- Only what the branch added: `git diff $(git merge-base origin/master HEAD)..HEAD -- src test dev`. Older code in the same file is a review finding, not part of this pass.
- Behaviour stays the same. A real bug you find gets its own commit with a failing test first (AGENTS.md Testing), or goes in your reply.
- Never the safety-stage files (AGENTS.md Safety Stage) or the outside oracles: report what you'd change there.

## Remove

1. **Comments and private docstrings:** every `;` comment but a spec citation on a value, every docstring on a private var, and every `(comment …)` block outside `dev/user.clj` (AGENTS.md Comments). `clj -M:strip-comments <files>` does it, and leaves alone a file whose code would read differently after.
2. **Public docstrings** that restate the name and arguments, or that speak of a workaround, a TODO or a fix for now. Keep units, ranges, the thread, the per-tick cost and invariants.
3. **`or` defaults** (AGENTS.md Conventions): `(or x 0.0)` in a `let`, or `:or {}` in an argument map, where every caller passes the value or the default belongs where the data is made. Make the argument required, or give the default once: in the reader where the value enters from a file, device or the UI, in `state/domains.clj` or in a constructor. A value from outside that can be bad is read once as `(or (cue-timing/finite x) default)` in that reader.
4. **Literals for named values:** `120.0` where `domains/default-bpm` exists, a repeated magic number that deserves a `def`.
5. **Dead code:** unused bindings, arguments, requires and private fns. kondo leaves `:unused-binding` off, so turn it on for your files:
   `clj -M:kondo --lint <files> --config '{:linters {:unused-binding {:level :warning :exclude-destructured-keys-in-fn-args true :exclude-destructured-as true}}}'`.
   A cljfx component's unread `:keys` are fine.
   For public vars, `clj -M:callgraph dead` lists the src vars the app's roots don't reach (none, test-only or dev-only), then the internal ones (public fns only their own namespace calls, which could be private), and `clj -M:callgraph callers '<ns/var>'` shows who still uses one before you delete it (`scripts/callgraph.clj`).
6. **Nesting:** `(if a (if b …))` that `cond`, `when-let`, `some->` or `cond->` flattens. Clojure has no early return, so a form six or more levels deep gets a named helper.
7. **Copies:** the same check, refusal or reader pasted into two or more places in the diff becomes one helper in the namespace that owns the data. If the copies disagree, that's a bug (see Scope).
8. **Hand-made finite checks:** `Double/isFinite`, `Double/isNaN`, or `number?` or `pos?` guarding a value from a file or device become `cue-timing/finite`.
9. **Pass-throughs:** a fn that only calls one other fn with the same arguments, or a namespace that only re-exports one.
10. **Tests:** `(is true)`, assertions that restate the setup, a sleep where `ui/wait-for!` belongs, and private helpers copied from another test namespace. A `deftest` **this branch added** goes, or becomes a row, when another test fails on the same `src/` change: name that test in the commit, and prove it by breaking the code. In this pass, never delete or loosen an older test, or any test of the safety stage, an oracle, a walk or a bad value.

## Keep

These look like slop, but this repo requires them:
- Type hints, `(double x)` and `(long x)`, primitive arrays and index loops in the type-hinted dirs (AGENTS.md Type hints). Dropping one raises the reflection count.
- `cue-timing/finite` reads, and `try`/`catch` per tick, per cue or per stage in `services/`, `backend/` and `animation/`. A bad value must not end the tick (AGENTS.md Bad values).
- A catch that returns nil or sends a laser dark in the safety stage, routing or a driver. A failure goes dark.
- A spec citation on a value (`; IDN-Stream §2.1: …`), and the `Safety-reviewed:` and `Oracle-change:` trailers.
- Event maps in views where a closure looks shorter (`docs/STALE_CLOSURES.md`), and fine-grained subscriptions.
- `or` as a real fallback chain, where the value may come from more than one source, such as a per-cue value, then the show's, then the app's. Name the chain in the docstring of the public fn it serves.

## Then

1. kondo as CI runs it (`clj -M:kondo --lint src test scripts --parallel --fail-level warning`, and `--lint dev` and `--lint .agents/skills` each in a run of its own), the focused tests of each touched namespace (UI code: the `targeted-ui-testing` skill), and the reflection check if hints moved.
2. One commit, `refactor: deslop <branch>`, with no behaviour change.
3. Reply with what you changed, by kind, and what you left alone and why.
