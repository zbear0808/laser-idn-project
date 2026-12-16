# Formal verification, Phase 1: as built

**Branch:** `formal-verification/p1`, from `formal-verification/plan` at 8bc04d9c. Not merged, not pushed.

## Commits

| Commit | Subject |
|---|---|
| 16f8bec2 | feat(tlc): clj -M:tlc <skill dir>, the one TLC runner every verify skill uses |
| 782de5ce | fix(tlc): its docstrings within the comment rule's caps, the grammar in the create skill |
| e7ae1a90 | docs: formal verification, and the two pstack skills ported |
| 94f46d28 | test(tlc): the fixture's Sync: and Covers: outside a fence, in backticks, as the create skill asks |
| d752c83d | docs(agents): clj -M:tlc, the two formal verification skills, the doc, and the integrator's verify-skill gate line |
| 4f276d59 | fix(tlc): each rerun gets a metadir of its own, and a crash prints its last lines |
| 93c815e4 | plan: formal verification Phase 1 as built |
| a9727334 | plan: formal verification's Status starts with In progress |
| 8a668364 | refactor: deslop formal-verification/p1 (the test's temp-folder helpers, once) |

## What's there

- `scripts/tlc.clj` (ns `tlc`) and the `:tlc` alias in `deps.edn` (`:replace-deps {}`, `:replace-paths ["scripts"]`, the JDK only). `clj -M:tlc <skill dir>` runs every `Name.tla` with a `Name.cfg`; `clj -M:tlc --jar` prints the jar's path. The jar is `~/.cache/laser-show/tla2tools-1.7.4.jar`, fetched over `java.net.http` (GitHub's redirect followed) and checked against sha256 `936a2620…0e88` on every run.
- `scripts/tlc_test.clj` (`clj -X:tlc tlc-test/run`), 17 tests, 44 assertions, over `test-resources/tlc-fixture/`; the lint job runs it after the callgraph test.
- `.agents/skills/create-formal-verification-skill/SKILL.md` and `.agents/skills/maintain-formal-verification-skill/SKILL.md`, the ports (§9.2). The create skill's "The record `clj -M:tlc` reads" is the contract Phase 2 writes to.
- `docs/FORMAL_VERIFICATION.md` (§4.1's general part, StopRace as the example, an empty "Models in this repo"), one sentence after C-13 in `docs/OUTPUT_DRIVERS.md` §1.7, AGENTS.md (Development Commands, Skills and Commands, Key Documentation), and the gate line in `.agents/skills/integrate/SKILL.md`.

## Tests run

- Red first: `tlc-test/run` with no `tlc.clj`: the namespace didn't load. With the first `tlc.clj`: 1 fail (an initial-state break has no state count), 1 error (a test's temp folder not made). Mutations: dropping the sha mismatch's delete and the wrapped-line join turned 2 tests red. The initial-state, gone-path and "to the last break" lines were 3 fails before the report printed them; `reads-a-crash-with-no-error-line` was red before the fallback.
- The metadir bug (4f276d59) was found by real runs: a two-invariant spec whose first break is in the initial state reported "Few not checked" in 2 of 5 runs (TLC names its metadir subfolder by the second, and the rerun came within it). After: 8 of 8.
- Green at 4f276d59: `clj -X:tlc tlc-test/run` 17/44/0; `clj -M:kondo --lint src test scripts --parallel --fail-level warning` 0/0; `laser-show.docs-test` 7 tests, 0 failures; `laser-show.comments-test` 11 tests, 0 failures. Reflection: `clj -M:<platform>:reflection` reads only `src/`, so `tlc.clj` and its test were loaded with `*warn-on-reflection*` on: no warnings.
- Real runs, `clj -M:tlc` on the Mac (Apple silicon, Java 25.0.5): `test-resources/tlc-fixture` (StopRace breaks in 4 steps, StopRaceFixed holds), exit 1; a scratch skill with StopRaceFixed only and `Sync: 7db3c13f`, exit 0, the stale line listing `docs/OUTPUT_DRIVERS.md` and 406cb4b5; a scratch skill with Par (two invariants, one broken in the initial state) and `Sync: 6f7df0f4`, exit 1, listing 02f2f6e1, 8bc04d9c and e7ae1a90, a working-tree edit, and a `gone:` path; a parse error, exit 2; no argument, exit 2. A fresh download took 1.4 s and matched the pin.

## Deviations, and why

- **More public fns than §4 lists:** `read-output`, `cfg-invariants`, `without-invariants`, `properties`, `coverage`, `report`, `exit-code`, so the test reads TLC's output, the records and the report without a Java child. `jar-file` takes an optional folder, for the sha test.
- **An invariant table** (`| Invariant | Property |`) joins the grammar: §7.2's report prints `DarkBeforeClose (P1)`, and nothing in §7.1's record held the P1.
- **The report's shape:** a `start` line with the first state, each step's changed variables under it, "BREAKS in the initial state", and "N states to the last break" when the search ended on a break. No `exit 1` line: that is the shell's.
- **Specs run in a temp copy of their folder,** every `.tla` in it copied: TLC 2.19 finds `-config` only beside the spec (a probe: an absolute `/tmp` path gave "File not found"), and the reruns need a config of their own. Nothing is written in the skill's folder. TLC runs with `-XX:+UseParallelGC`, which silences its GC warning.
- **Stale:** `:files` compares the working tree with the sync commit, so an edit not yet committed shows; covered paths that no longer exist print as `gone:`. A sync commit git doesn't know is exit 2. Exit 2 wins over 1 when a spec errors and another breaks: some invariant went unchecked.
- **Fixtures:** `test-resources/tlc-fixture/`, beside `callgraph-fixture` and `test-pyramid-fixture`: test input to a script, and a runnable example the doc cites. `out/` holds TLC 2.19's real output for StopRace, StopRaceFixed and three small specs made for the edge cases (Par, Bad, Wide, their specs beside them), with the temp paths and pid replaced. The fixture's SKILL.md isn't under `.agents/`, so it never registers.
- **The doc** uses a `text` fence for the TLA+ example (docs-test reads fence languages only for Clojure).

## Left

- Phase 2: `verify-output-lifecycle`, its section in `docs/FORMAL_VERIFICATION.md`, its AGENTS.md line.
- The integrator: CI's lint job with the new step, on the branch.
