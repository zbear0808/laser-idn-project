---
name: rare-failure-audit
description: Find tests for failures so rare that several independent things must go wrong at once (an interrupted thread during a slow close, a driver that throws in the milliseconds after Stop, a second fault while the first is handled, a state no caller can build), and the guards in src that exist only for them. A script ranks candidates; each is then judged by how many conditions must coincide, what it costs on stage if it happens, and where the test came from. Use when the user asks about over-testing, paranoid or far-fetched tests, test bloat, edge cases not worth having, or defensive code nobody needs.
---

# Rare-failure audit

A test earns its place by likelihood × harm. This audit finds the ones where both are small. It is read-only: it writes a report, and the owner decides what goes. For tests that are slow or run too much machinery, use `test-pyramid` instead.

The cost of these tests is mostly not seconds. It is lines to read, helpers and gates built to stage the coincidence, tests that break on every refactor because they reach into private state, and the guard in src that the test keeps alive. Count all four.

## 1. List the candidates

```sh
gh run download <latest green master run> -p 'test-times-*' -D test-results/ci-times
clj -M .agents/skills/rare-failure-audit/candidates.clj --times test-results/ci-times            # score 5 and up
clj -M .agents/skills/rare-failure-audit/candidates.clj --min 2 --files 'laser_show/events/'     # one area, deeper
```

The score adds what the test does to stage a coincidence (interrupts, throws, gates, `with-redefs`, two inputs in one FX turn, a second app in one JVM, private vars, threads, words like "late" and "retired"; its helpers' signals count half) and the joining words in its name and `testing` strings ("while", "after", "behind"). `lines` includes the helpers only that test uses, and `secs` is its slowest OS in CI. It reads `test/` and `scripts/*_test.clj`.

**It misses rare states built as plain data**: a pure handler test that hands in a state no user reaches scores 0 to 3. In the first audit (`git show a00c551b:plans/2026-12-23-rare-failure-review/00-overview.md`) nearly half of the tests named in the findings scored under 3, and a sixth under 1. So also read the test names of every file in the area, and open the ones that join two conditions.

## 2. Judge each one

Read the test, then the src it protects. Answer in this order.

**a. What has to coincide?** Write the conditions as a list, each independent of the others, and class each:

| Class | Means | Examples here |
|---|---|---|
| ordinary | a user or healthy hardware does it in a normal night | a double click, a cable pulled, a projector off, Stop pressed mid-show, New while a save runs |
| uncommon | some user meets it in a season | disk full, a driver call that throws, a crash mid-save, a MIDI system that hangs |
| rare | needs a window of milliseconds that is seldom entered, or a fault nobody has seen | a throw between Stop and the join's end, a fault inside the handling of another fault |
| unreachable | no caller, thread or file can produce it | an interrupt of a thread nothing interrupts, an event the UI cannot send in that state |

- **Multiply by how often the window opens.** A 1 ms window that opens 60 times a second, or on every fader move, is not rare. One that opens once per Quit is.
- **Two conditions with one cause count once.** A pulled cable gives a throw and a failed reopen: that is one condition.
- **Prove "unreachable"** with a grep of the callers (`clj -M:callgraph callers '<ns/var>'`) and name what you searched. Add-ons, OSC, MIDI and files are callers too.

**b. What happens if it does?** Follow the code without the guard:

| Harm | Means |
|---|---|
| light | light where or when it must not be, or output that doesn't go dark |
| loss | a show, rig or setting lost or corrupted |
| stuck | output or UI stops until a restart |
| minor | a wrong label, a log line, a leaked port at Quit, or it mends itself on the next click or tick |

**c. Where did it come from?** `git log --reverse --format='%h %ad %s' --date=short -S'<test-name>' -- test | head -1`, then that commit's message. A bug that was seen (a CI failure, a sweep's seed, the owner, the live app) is evidence that it happens. One that a review or a model found by reading is not.

**d. Is it covered anyway?** By a more general test, a seeded walk, a TLA+ model (`verify-*`), or a sibling that differs in one condition.

## 3. The verdict

| | light or loss | stuck | minor |
|---|---|---|---|
| **seen happening**, or at most one uncommon condition | keep | keep | keep, or shrink |
| **two or more uncommon, or one rare** | fold | fold or cut | cut |
| **rare with anything else uncommon or rare** | fold; cut only if (d) covers it | cut | cut |
| **unreachable** | cut, with the proof | cut | cut |

- **cut both**: delete the test and the guard it protects. The best result: name the src lines that go, and check no other test or caller needs them.
- **cut test**: delete the test, keep the guard, because the guard is a line or two or serves likelier cases too. Say which.
- **fold**: several tests of one mechanism become one table or one representative. Name the one that stays and the rows it takes.
- **shrink**: a likely case with rare branches bolted on. Keep the case and drop the branches, by line range.
- **keep**: say in a few words why.

When you can't decide between two, take the milder one and say what would settle it.

**Worked examples** (at `5ee1aba6`):

| Test | Conditions | Harm | Verdict |
|---|---|---|---|
| `streaming-engine-stop-test/a-reopen-throw-after-the-stop-gave-up-is-closed-once-test` | a send outlasts Stop's join (uncommon) + it then throws (rare) + the throw asks to reopen (rare) | minor: a double close | cut |
| `streaming-engine-stop-test/a-*-throws-after-stop-gets-the-tail-test`, one per driver call | Stop (ordinary) + a throw in its last milliseconds (rare) | light: no dark frame before the close | fold into one table |
| `app-lifecycle-test/a-midi-system-that-hangs-or-throws-does-not-stop-the-start-test` | a bad MIDI driver (uncommon) | stuck: the app doesn't start | keep |

## 4. Never propose

- cutting or loosening the safety stage's tests or the IDN oracles (AGENTS.md § Safety Stage, § Outside Oracles). The script leaves them out;
- cutting seeded walks: one walk replaces many hand-staged races, and is often the reason a test can go;
- cutting the bad-value checks on saved numbers (`open-sweep-test`; AGENTS.md § Testing). Several tests of the same reader can fold;
- cutting a guard in `backend/streaming_engine.clj` or `backend/output_runtime.clj` without noting that it needs `clj -M:tlc .agents/skills/verify-output-lifecycle` and the output walk's sweep.

The owner has already accepted two such races as too rare for code (FV4 and FV11 in the `verify-output-lifecycle` skill): that is the bar.

## 5. Fan out and report

For the whole tree, run it as a lens of the `review-plan` skill (its Setup with `SLUG` `rare-failure-review`, its check of findings and its Overview), with these changes:

1. Save the script's `--min 2` output as each agent's rows. Split by area, one `reviewer` each: `backend/`; `output/`, `idn/`, `dmx/` and `input/`; `events/` (two agents); `state/`, `rekordbox/` and `timeline/`; `services/`, `animation/`, `routing/` and `vibes/`; `ui_test/`, `views/` and `subs/`; the tests of test support and tooling. Each judges its rows from the top, then reads the names of the rest.
2. Each finding: the test var and file:line, its lines and seconds, conditions with their classes, harm, origin commit, what else covers it, the verdict, and the src lines a **cut both** removes. Group the tests of one mechanism into one finding. List the high-scoring keeps in one line each, so the next audit doesn't judge them again.
3. **Check the cuts, not only the High findings.** Fresh `reviewer` agents try to refute each one: a likelier way into the state, a harm that was understated, a caller that was missed, cover that isn't there. Group them by mechanism, not by area, since one mechanism's tests are spread over several reports.
   - **"Covered by X" is the claim that fails most.** In a scratch copy (`git archive HEAD`), remove the guard and run X: it must go red. A TLA+ invariant checks the model, not the code. A walk counts only at seeds that CI or the nightly runs.
   - **Check that no cut leans on a test another report cuts.** The first audit's checks missed a pair (UI tests cut for their handler tests, which were folded for the UI tests), and a lane caught it: after the merge, look up every test named as cover at HEAD.
   - Run named namespaces only, and look at the printed test count: the first audit started the whole suite by accident, twice, from a wrong alias call. Stop only a process whose pid you started, never by `pkill` with a pattern.
   - A refuted cut becomes a keep; a milder one takes the checker's verdict.
4. The overview totals tests, lines and seconds by verdict, and the src lines that go. Put each group of cuts to the owner as one decision (planning guide rule 13). Guards that touch light or saved files get a decision of their own.
