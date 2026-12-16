# Formal verification fix round: the TLC runner, as built

**Branch:** `formal-verification/fix-runner`, from `formal-verification/integration` at 9f2340ee. Not merged, not pushed. This round fixes the runner findings in `review-quality.md`: #1–#7 and the Windows launcher.

## Commits

| Commit | Subject |
|---|---|
| 6c7ce7cd | fix(tlc): a pass needs exit 0 and TLC's banner, a break exit 12 and a whole trace (#3) |
| 1e98f42b | fix(tlc): the first run gets the .cfg as written, a rerun cuts only the name that broke (#2) |
| e4218ab5 | fix(tlc): a break that isn't an unchecked INVARIANT stops with exit 2, never reruns (#1) |
| 387c961b | fix(tlc): an I/O failure or an interrupt is exit 2, its cause printed (#4) |
| eb7b4c96 | fix(tlc): a download goes to a temp file of its own, verified, then moved atomically (#5) |
| e8b1c19d | fix(tlc): stale lists untracked files under covered paths, and a failed git is exit 2 (#6) |
| 2dc2e334 | feat(tlc): the invariant table's Recorded column, each result compared with it, exit 3 (#7) |
| 7c70c0ea | fix(tlc): the launcher is bin\java.exe on Windows |
| d74324ba | docs(tlc): the Recorded column, exit 3, and the gate that reads it |
| ea7e0625 | refactor: deslop formal-verification/fix-runner |

## What changed

- **Seams for offline tests.** `check-spec spec cfg-text run-tlc!` holds the rerun loop; `run-spec` wires it to a TLC child. `jar-file dir fetch!`, `stale skill-dir git`, `java-bin java-home os-name` and `main-code args` take the outside world as an argument, so `scripts/tlc_test.clj` starts no Java child, no git and no download.
- **#3** `read-output {:exit :out :err}`: a pass needs exit 0 and "Model checking completed. No error has been found."; a violation needs exit 12 (TLC's VIOLATION_SAFETY), states numbered 1..N from `Initial predicate`, every state's variables read, and TLC's "states generated" or "Finished in" line after the trace. Anything else is `:error`: TLC's lines from its first `Error:`, stderr's last 10 lines, and `TLC exited N`.
- **#2** The config reader walks the words outside strings and nested `(* *)` and `\*` comments. Run 0 gets the spec's own `.cfg`, copied into the temp folder byte for byte; rerun n gets `rerun-n.cfg`, the previous config with only the failed name cut out (and its keyword when nothing is left in its clause).
- **#1** A violation must name a configured invariant that no earlier run reported; otherwise exit 2 with the reason and TLC's lines. An invariant never checked is `:holds? nil` ("not checked").
- **#4** `main-code` catches every `Exception` and prints each cause as `Class: message`; an `InterruptedException` sets the interrupt flag again first.
- **#5** `download!`: `Files/createTempFile` beside the jar, fetch, sha256, `ATOMIC_MOVE` (falling back to `REPLACE_EXISTING`), `deleteIfExists` in `finally`. `ofFile` now truncates too.
- **#6** `stale` adds `git ls-files --others --exclude-standard -- <covers>` to `:files`. A non-zero exit from `log`, `diff` or `ls-files` gives `{:sync :error}`, so the runner exits 2.
- **#7** The shared contract: `invariant-rows` reads `| Invariant | Property | Recorded |` (the Recorded column is found by its header, and other columns are free). `record` gives `holds` or `BREAKS in N steps, trace XXXXXXXX`, and `trace-id` is the first 8 hex digits of the SHA-256 of steps 1..N's action names joined by a space (an initial-state break is `BREAKS in 0 steps, trace e3b0c442`). Each row of the report ends `as recorded` or `CHANGED (…)`, and a count line follows. A row no `.cfg` checks counts as CHANGED. Exit codes: 2 beats 3, and 3 beats 1.
- **Windows** `java-bin` gives `<java.home>/bin/java.exe` when `os.name` starts with "Windows".
- **Docs:** the create skill's record grammar and exit codes; the maintain skill's rule for moving a Recorded cell (only with the replay behind it); the integrate skill's gate line; `docs/FORMAL_VERIFICATION.md` outside "Models in this repo" (four records, exit codes, the example report, "How you find out").

## Tests run

Red runs, each recorded in its commit body:
- #3: 22 tests, 27 errors (`read-output` took text).
- #2: 24 tests, 4 failures (the literal reached TLC as `" "`, and the first run got a rewritten cfg).
- #1: 25 tests, 1 failure and 2 errors (a PROPERTY alone gave no error; a PROPERTY beside an INVARIANT asked for a third run).
- #4: 26 tests, 1 error (the FileSystemException escaped).
- #5: 27 tests, 4 failures (the shared `.part`, left behind).
- #6: 29 tests, 7 failures.
- #7: the suite didn't compile (no `tlc/invariant-rows`).
- Windows: 34 tests, 3 failures.

Green at ea7e0625:
- `clj -X:tlc tlc-test/run`: 34 tests, 125 assertions, 0 failures.
- kondo `src test scripts` at `--fail-level warning`: 0 errors, 0 warnings.
- `laser-show.docs-test` and `laser-show.comments-test`: 18 tests, 0 failures.

Real runs (Mac, Apple silicon, Java 25.0.5):
- `clj -M:tlc test-resources/tlc-fixture`: exit 1, both rows as recorded.
- Scratch skills under `~/scratch/fv-runner/`: Lit (the `"(*stage*)"` constant) breaks both invariants as TLC does on the original config, and the same holds with a clause emptied. Prop and PropInv exit 2 after one TLC child each.
- `-J-Djava.io.tmpdir=/etc/hosts`: exit 2, `Tool error: FileSystemException`.
- `--jar` with an empty `user.home`: a 2 s download, with nothing else left in the folder.
- An untracked file under a covered path was listed.
- `clj -M:tlc .agents/skills/verify-output-lifecycle`: **exit 3**, 9 rows "no Recorded cell", as expected until the other fix lane writes them. The trace ids were the same over three runs: P1 and P1b `450cac26` (14 steps), P2a `f67ffa53` (10), P2b `7f485a30` (14), P2c `4ff474b8` (9), P2d `42626563` (9), P2e holds, P3a `6dad5881` (9), P3b `4d825e2f` (10).

## Deviations, and why

- **`Spec.Invariant` rows.** The fixture's StopRace and StopRaceFixed both check `NoSendAfterClose`, with different results, and one Recorded cell can't hold both. A first cell `Spec.Invariant` is that spec's row; a bare name serves every spec, so the other lane's unqualified rows work unchanged.
- **A row no `.cfg` checks is exit 3**, beside the contract's "no row" and "no Recorded cell": a renamed or deleted invariant shouldn't pass silently.
- **A Recorded cell that isn't one of the two forms** is CHANGED, with the grammar printed. Cells are matched exactly after trimming, with no backtick stripping.
- **Fixtures:** `out/exits.edn` holds TLC 2.19's real exit statuses. `out/Prop*`, `out/PropInv*` and `out/Lit*` (Lit-1 and Lit-2 are run 1 and the rerun) were made by the pinned TLC with the runner's flags, with paths and pid replaced as before.
- **#5's concurrency** (two processes fetching at once) is covered by unique temp names and the atomic move, not by a test.

## Left

- The other fix lane writes `verify-output-lifecycle`'s Recorded cells and drops its "Result at sync" table. Until then that skill exits 3.
- No Windows process was run: the `java.exe` choice is unit-tested only, and CI's lint job is Ubuntu.
- `delete-tree!`'s unchecked `File.delete` (review-quality's cleanup note) is unchanged.
