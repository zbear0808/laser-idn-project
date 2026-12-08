# As built: lane `callgraph` (D0 of `12-dead-code-plan.md`)

Branch `consolidation/callgraph`, base `950c4b1b`. Not merged.

## Commits

- `bc46c7e1` feat(scripts): callgraph, a var call graph of the repo from clj-kondo's analysis
- `f3b00b2c` test(scripts): the callgraph fixture project
- `c41c399e` ci: lint and comment-check scripts/ and the callgraph fixture
- `89e82c5e` docs: point AGENTS.md, deslop and architecture-review at the call graph
- `2845c056` refactor: deslop consolidation/callgraph
- `58e1f0b6` feat(scripts): callgraph why searches from -main first
- `c3b95a82` ci: run the callgraph script's test in the lint job
- `73651aca` docs(skills): integrate lints scripts as CI does
- this note

## Round 2 (the owner's answers, 2026-12-08)

- **`why` searches from `-main` first.** The graph's `:roots` has a new `:main` class: the config's `:roots`, which today is just `-main`. `why` searches `:main`, then `:app` (keep vars, the API, root macros), then `:dev`, then `:test`. It prints the class it used: `main root laser-show.app/-main -> …`.
  - In the fixture, `lib/kept` now calls `helper` and a new `kept-helper`.
  - Red first: `helper` came back as `[:app [kept helper]]`, which gave 2 failures.
  - Green after. `kept-helper` is `[:app [kept kept-helper]]`.
  - `dead` on the repo is the same as before (271 rows).
- **CI:** the lint job has a new step, `clojure -X:callgraph callgraph-test/run`.
- **`integrate` skill:** step 2 now lints `src test scripts`.
- **Checks:**
  - `clj -X:callgraph callgraph-test/run`: 11 tests, 34 assertions, green.
  - kondo on `src test scripts`: 0 errors, 0 warnings.
  - docs-test and comments-test: green.

## What it is

- `scripts/callgraph.clj` (ns `callgraph`), `scripts/callgraph.edn` (paths and origins, roots, root macros, API namespaces, the keep list with a reason for each var), `scripts/callgraph_test.clj`, and `test-resources/callgraph-fixture/`.
- The alias is `:callgraph`. It uses `:replace-deps` with clj-kondo 2026.10.26, the same pin as `:kondo`, and `:replace-paths ["scripts"]`. Nothing is added to the app's classpath or the test classpath.
- **The graph** (`clj -M:callgraph graph [--out DIR] [--dot]`, default `target/callgraph/`) is written as EDN, one node or edge per line, so it greps.
  - Nodes are vars (`ns/name`) plus each namespace's top-level forms (`ns/<load>`). Each node has `:kind :ns :name :file :line :origin` (`:src`/`:dev`/`:test`), plus `:defined-by` and `:private`.
  - Edges are `{:from :to :kinds #{:call :ref :quoted :require :in-ns} :origin :sites [[file line] …]}`, with one edge per from/to pair.
  - `:roots` holds `:app`, `:dev` and `:test`.
  - On this repo: 14,028 nodes and 55,408 edges, a 17 MB EDN file. One run takes about 14 s.
  - It is a directed graph, not a DAG: recursion makes cycles, and the analyses don't need it to be acyclic. Self-edges are dropped.
- **Analyses:** `dead`, `why`, `callers` and `callees` (each with `--depth n` and `--dot`), and `ns-single`. Each is a few lines over `adjacency`/`reach`/`walk`/`path`. `--graph FILE` reads a saved graph instead of running kondo again.
- **Roots:**
  - `laser-show.app/-main`.
  - The top-level forms of `laser-show.app`, and through `:require` and `:in-ns` edges, every namespace a reached one loads. That covers the registries.
  - The `defstate` defs, found two ways:
    - `:defined-by` or `:defined-by->lint-as` names a root macro. This is what kondo-defstate's `c574d792` produces.
    - Or the def sits inside a root macro call's rows. This is how today's hook output looks.
  - The public vars of `laser-show.output.api`.
  - Quoted symbols (kondo `:symbols`), which become `:quoted` edges from the enclosing def.
  - The keep list: `start!`, `start-test!`, `stop!`, `test-mode?`, `write-state!`, `flush!` and `show-clock/start!`. These are the src vars AGENTS.md documents for tests and the REPL.

## Tools looked at (online, 2026-12-08)

Plan 11 still holds. New since then:
- clj-kondo 2026.12.07. I stayed on the repo's pin so the hooks run the same as in lint.
- clojure-atlas and hive-agi/clj-kondo-mcp: MCP servers on kondo with find-callers/find-calls. No roots or reachability.
- borkdude's 2026-06 post "Finding transitive var usages with clj-kondo": the same approach in bb.
- yagni: lein only, and it loads the code.

None of them has roots, so I reused the prototype's kondo approach. kondo is the only dependency, and only in the alias.

## Tests

- `clj -X:callgraph callgraph-test/run`: 11 tests, 32 assertions, green.
  - They cover the graph build on the fixture (nodes, edges, kinds, sites, origins), roots, `dead`, `why`, callers and callees with depth, `ns-single`, a round trip of the EDN, dot, and the two defstate root paths. Those use the fixture's two hooks (one returns `:defined-by`, one doesn't) and synthetic analyses.
  - The red runs:
    - With the hook file misplaced: 3 failures.
    - With the row-range rooting removed: 1 failure.
    - With `:private` dropped: 4 failures.
  - `-X` is used because `-M:callgraph` fixes `-m callgraph`.
- `clj -M:mac-arm:test -n laser-show.docs-test -n laser-show.comments-test`: green.
- `clj -M:kondo --lint src test scripts --parallel --fail-level warning`: 0 errors, 0 warnings.

## `dead` on the repo vs `callgraph/dead.tsv`

There are 271 rows, against the prototype's 274. The same vars are listed, except:
- `start-test!`, `test-mode?` and `write-state!` are gone. They are on the keep list now.
- 7 rows go from transitive to direct: `output-runtime/registry`, `show-clock/running?`, `persistent/default-show-files`, and 4 `jfr-profiler` vars. "Direct" now means that no **src** code uses the var. A dev caller no longer makes it transitive, because deleting it touches only dev/test.
- `experiments.check-max-chroma/check-max-chroma` goes from direct to transitive. Its caller is the namespace's own top-level form, which is a dead src node now that top-level forms are nodes.

Totals: none 68 direct / 25 transitive, test-only 105 / 28, dev-only 13 / 32.

## Deviations

- AGENTS.md: besides the one new line, I added `scripts` to the lint line marked "as CI runs it", to keep it true. I made the same change to deslop's step 1.
- `test-resources/callgraph-fixture` is in comments-test's roots too, because its files are Clojure code.

## Requests for other lanes / the integrator

- The plan's D0 line "Fix clojure-lsp's defstate exemption" belongs to kondo-defstate (`.clj-kondo/config.edn`).

## Left

- The keyword pass for unsent events (plan § 6) is not built.
