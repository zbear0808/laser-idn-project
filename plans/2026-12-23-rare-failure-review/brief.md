# Brief: the rare-failure audit's reviewers

**Tree:** `/Users/zubair/Documents/github/laser-idn-worktrees/rare-failure-review`, branch `rare-failure-review/review`, code at `5ee1aba6`. Read the code there, not in the main checkout, which is behind.

**Role:** `.opencode/agent/reviewer.md`: read-only, no commits, and you write only your report. Never run a suite, a sweep, a timing test or the app: other lanes are using this machine. Reading, grep, `git log` and `clj -M:callgraph callers` answer nearly everything here.

**Method:** `.agents/skills/rare-failure-audit/SKILL.md`, all of § 2 to § 4. Its table decides the verdict.

**The question, from the owner:** "test cases that are trying for really, really rare failure cases, like multiple things need to be messed up at once in order for this case to actually happen. I suspect that we have a lot of these and they cause a lot of bloat." So look for what can go. But a cut that turns out to guard something likely costs more than it saves: don't stretch a verdict to have more to report. An area with few finds is a fine result.

**Steps**
1. Your rows are in `/Users/zubair/Documents/github/laser-idn-project/test-results/rare-rows/<your file>.txt` (score, lines, CI seconds, file:line, test, signals). Judge from the top down to score 3, and below that whichever names join two conditions.
2. The script is blind to rare states built as plain data. List the deftest names of every file in your area and open the ones that need two things to coincide. Also look for long tests of a likely case with rare branches bolted on (**shrink**).
3. For each **cut both**, name the src lines that go, and check who else uses them.
4. Write the report early and add to it as you go.

**Report**, at `plans/2026-12-23-rare-failure-review/@a00c551b<your file>.md`:
1. Summary: how many tests you opened, and tests, lines and seconds by verdict.
2. Findings that change something (cut both, cut test, fold, shrink), the most lines saved first. Group the tests of one mechanism. Each: test var, file:line, lines, seconds; conditions with classes; harm; origin (commit, and seen or found by reading); what else covers it; verdict; src lines removed; your confidence (high, medium, low) and what would refute it.
3. Keeps scoring 5 or more, and any other close call: one line each with the reason.
4. Where the script misled you: high scores that were plainly keeps, and finds it scored under 3. Suggest a signal if one would help.

Reply with the counts by verdict, your five largest finds, and the report path.
