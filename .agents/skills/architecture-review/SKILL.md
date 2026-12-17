---
name: architecture-review
description: Find deepening opportunities - shallow modules, pass-throughs, one concept spread over several namespaces, pure code reaching into handlers, god namespaces - using the deletion test and churn-first scoping, as a lens of review-plan that writes findings and owner questions, never code. Use when the user asks about architecture, module structure, coupling, or which refactors would pay off.
---

# Architecture review

Adapted from mattpocock/skills `improve-codebase-architecture`. It runs as a **lens of the `review-plan` skill**: follow review-plan's Setup, Check the High findings and Overview as written, with `SLUG` set to `architecture-review`, and the changes below. It proposes no code. Its output is findings in review-plan's shape, plus the owner's decisions as planning-guide rule-13 questions, not an interview.

The skill always finds candidates. A review whose findings are all Speculative found nothing, and says so.

## Words

Use these in every finding:
- **Module:** a namespace, a cluster of namespaces, or a family of fns with one job.
- **Interface:** everything a caller must know. That covers the public vars and their argument shapes, plus the state paths they read, the invariants, the thread they run on, the per-tick cost and the effects they return.
- **Deep / shallow:** a deep module puts much behaviour behind a small interface. A shallow module has an interface nearly as wide as what it hides.
- **Seam:** where behaviour changes without editing the caller, such as a kondo ns-group edge, the effects map, the output driver contract or a registry.
- **Adapter:** what fills a seam: an effect fn, a driver, the fake DAC.
- **Leverage:** what a caller gets per var it learns.
- **Locality:** whether a change or a bug stays in one file.

## Tests

- **Deletion test:** imagine deleting the module. If its complexity vanishes, it's a pass-through: delete it. If the complexity reappears in N callers, it earns its keep.
- **One adapter is a hypothetical seam; two make it real.** Don't propose a protocol, multimethod or registry with one implementation.
- **The interface is the test surface:** a test that reaches past it (a `defn-` through `#'`, a state path the module doesn't own) marks the wrong shape.

## Scope first

1. Use the user's area if they give one. Otherwise rank `src/` files by commits in the last two months, and by merges that changed them on both sides:

   ```sh
   git log --since="2 months ago" --name-only --format= -- src | sort | uniq -c | sort -rn | head -30
   ```

   Look there first.
2. Each agent measures its files: lines, public vars, requires in and out, and cross-directory edges. The var call graph gives these without reading every file: `clj -M:callgraph callers|callees '<ns/var>' --depth n`, `ns-single` for namespaces with one user, `dead` for what the app can't reach, and `graph` for the whole graph as EDN (`scripts/callgraph.clj`). Check the edges against AGENTS.md's dependency rule and the ns-groups in `.clj-kondo/config.edn`. An edge the rule implies but kondo doesn't enforce is a finding, with a kondo rule as its fix.
3. Look for:
   - one concept spread over several namespaces;
   - a pure dir or `subs.clj`/`subs/**` requiring `events.handlers.*`;
   - a fn public only so a test or another dir can reach it;
   - a module that can't be tested through its own interface.

## The call graph

`scripts/callgraph.clj` builds it from clj-kondo's analysis. A node is a var (`ns/name`) or a namespace's top-level forms (`ns/<load>`), each with its file, line and origin (`:src`, `:dev` or `:test`). An edge says its from node uses its to node: `:call`, `:ref`, `:quoted` (a quoted symbol, as `requiring-resolve` takes), `:require` (a namespace loads another), `:in-ns` (a var needs its namespace loaded, so its top-level forms run) or `:constructs` (a `deftype` or `defrecord`'s constructor reaches the type, to which kondo gives its methods' uses; a `reify`'s uses are its holder's). Recursion makes cycles.

The app's roots are `scripts/callgraph.edn`'s `:roots` and `:keep` vars, the public vars a `:keep-regex` matches, the top-level forms of its `:root-namespaces`, the defs a `:root-macros` call makes, and the public vars of its `:api-namespaces`; every dev or test node is a root of its origin. `dead` lists the src vars no app root reaches (`none`, or `dev-only`/`test-only` when only that origin's roots do; `direct` when no src code uses it, `transitive` when only dead src code does), then the internal ones: public fns and macros only their own namespace uses, less what `:keep-public` names (a var a macro or an `:inline` expansion calls, which the graph doesn't see). Code built before its caller is named in `:staged`, each pattern with the plan step that wires it: `dead` leaves it out and says how many it left out. `callgraph-test/the-repo-has-no-src-var-without-a-caller` fails on any `none` row. Every command but `graph` builds the graph afresh, or reads one `graph` wrote with `--graph target/callgraph/callgraph.edn`.

## Agents

Use three `reviewer` agents, not review-plan's six. Give each one this file and its perspective:

| # | Perspective | File | Scope |
|---|---|---|---|
| 01 | UI read side | `OUT/01-ui-read-side.md` | `subs.clj`, `subs/**`, `views/**`, `css/**` |
| 02 | Events and state | `OUT/02-events-state.md` | `events/**`, `state/**`, `app.clj`, `common/**` |
| 03 | Pure dirs and their edges | `OUT/03-pure-dirs.md` | `animation/`, `routing/`, `timeline/`, `vibes/`, `triggers/`, `djlink/`, and what they require |

The output path (`idn/`, `output/`, `backend/`, `services/`) is left out unless the user names it. See Limits.

## Limits here

- cljfx subscriptions are fine-grained on purpose. Never propose coarser subs for depth; the most a sub module gets is a split by file.
- The 60 Hz path needs evidence (planning guide rule 9) for any change of shape: `services/`, `backend/`, `idn/` and the render fns in `animation/`. The safety stage moves only with the owner's yes: report it, don't propose the move.
- Tests are kept or moved, never deleted for a new shape, unless the owner agrees. Safety and oracle tests: never.
- Views and registries are refactored in place (planning guide rule 12).

## Each finding adds

- A badge:
  - **Strong:** it passes the deletion test, or there's real churn or a real dependency leak;
  - **Worth exploring:** it pays only if the area keeps changing;
  - **Speculative.**
- The interface before and after (vars and state paths), the callers with file:line, and the tests that become its surface.
- A **Rejected** list at the end of each file: candidates the deletion test kept, each with its reason, so the next run doesn't suggest them again. The overview carries the list forward, as it carries "Since last review".
