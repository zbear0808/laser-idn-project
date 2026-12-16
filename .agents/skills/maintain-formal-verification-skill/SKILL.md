---
name: maintain-formal-verification-skill
description: Bring a verify skill's model back in line with the code after the code changed without it - find the commits since its sync commit that touched covered code, update the model, step table or invariants to describe the code as it is now, rerun clj -M:tlc, and say whether each failure is drift in the model or a bug in the code. Use when clj -M:tlc lists covered code changed since sync, when asked whether a model is still true to the code, or after merges and refactors that touched covered code without rechecking it.
---

# Maintain a formal verification skill

Adapted from cursor/plugins `maintain-formal-verification-skill`. A formal check proves a property of what it describes. When the code changes and the model doesn't, the check can keep passing while it describes code that no longer exists. That pass is the dangerous case, because it looks like a proof. This skill is the upkeep loop for a verify skill that the `create-formal-verification-skill` skill generated. The verify skill handles a change an agent makes while it uses that skill; this one handles the changes that skipped it: merges, edits made without the skill, and drift that built up across many commits. `docs/FORMAL_VERIFICATION.md` lists the seven kinds of change that need a model change, and the ones that don't.

## Outcomes

Give each check one outcome, and say which:

- **in sync**: no change since the sync commit alters what the check describes, and the check passes.
- **updated**: the code changed, the model now describes the new code, and the check passes.
- **bug**: the model describes the current code, and the code breaks the property. This is a finding about the code, not drift.
- **blocked**: the check couldn't be brought back in line or couldn't run. Say exactly why.

A check can be both updated and bug: the update makes the model describe the code again, and then the property fails on it.

## Edit scope

Edit only the verification: the `.tla` and `.cfg` files, the step table, invariant table (its Recorded column included) and coverage list, and the verify skill itself, plus its section of `docs/FORMAL_VERIFICATION.md`. Never edit product code during a run unless the owner asks, and never the safety stage (AGENTS.md § Safety Stage). When a property fails on the current code, don't weaken the property or the model to make it pass: report the failure.

## Pass

1. **Find the checks.** The verify skills are `.agents/skills/verify-*/`, and any other skill that runs `clj -M:tlc`. Read each one, or the one the owner named. For each check, collect the invariant, the code it covers, the bounds and assumptions, and the sync commit. If no verify skill exists, stop and point at the `create-formal-verification-skill` skill. If a skill has no `Sync:` line, use the last commit that changed its spec files (`git log -1 --format=%h -- <skill dir>`), and say that you did.

2. **Run it as it is.** Run `clj -M:tlc <skill dir>` once before you change anything, and record the result. Exit 0 or 1 says every result matches the invariant table's Recorded column (1: the known findings still break); exit 3 says a row is `CHANGED` (its result, step count or trace id differs from the record, or a record is missing); exit 2 is a tool error, which you fix or report as blocked before anything else. A pass or "as recorded" here doesn't say the code is correct: it says the old description still holds. A change here can be drift or a bug: don't decide which until step 5. The report's last lines list the covered files changed since the sync commit, with the commits (and untracked files under a covered path).

3. **Read every change to covered code.** Read each commit the runner listed, its message and its diff (`git diff <sync>..HEAD -- <covered paths>`). Also look for code that moved: a covered fn renamed, split or moved to another file is still covered code (the docs test fails on a name a step table backticks; `clj -M:callgraph callers '<ns/fn>'` finds who calls it now). And look for new code that touches the state a check guards, such as a new fn that writes the same atom field (`rg` for the field's keyword under `src/`). For each change, decide which of these it is:
   - **No effect.** The change alters nothing the model describes: formatting, logging, status words, a constant's value, code paths the model leaves out. Check this against the model and its step table, not against the commit message.
   - **The model no longer describes the code.** One of `docs/FORMAL_VERIFICATION.md`'s seven triggers: a step that was one indivisible action is now two, two steps swapped, a guard added, removed or moved, new shared state or a new thread, a wait or timeout's outcome changed, or a case outside the bounds. The model must change.
   - **The promise changed on purpose.** The change alters what the code promises, and evidence in the change says that is intended: the docstring, a test, the doc (a C-n clause in `docs/OUTPUT_DRIVERS.md` §1.7), the plan, or the commit message. The invariant must change, and you must cite that evidence.
   - **The promise may be broken.** The code changed, and no evidence says the promise changed. Treat a failure that follows as a bug candidate.

4. **Update from the code, not from the result.** Change the model so each changed action again points to code a reviewer can open, keep one indivisible step in the code as one action, and update its row in the step table (the spec files hold no comments; the table is the one record). Write the update from the code before you rerun, and don't shape it by what makes the check pass. Change an invariant only for a promise that changed on purpose: write down the old wording, the new wording and the evidence. Keep the bounds unless the change makes them wrong; if you must reduce one, say so in the report.

5. **Rerun and judge each result.**
   - **Pass:** the check may now pass on a description that has lost the ability to fail. In a scratch worktree (`../laser-idn-worktrees/<slug>-breaks`, never committed), or uncommitted in your own worktree once the model update is committed, break the new code the way the invariant guards against, such as removing a new guard or reordering a new step, change the model to match, and confirm TLC goes red. Then drop the break and the worktree (or `git restore` both).
   - **Fail:** replay the counterexample against the real code, one step per action, in TLC's order. For the output lifecycle, use the recording driver (`laser-show.output.recording-driver/recording-driver`) and its hooks, from a one-shot probe under `~/scratch/`. If a step can't happen in the code, the model is wrong: fix it, and say what was wrong. If every step can happen, it's a bug: name the commit that introduced it (`git log -S` or a bisect over the listed commits), tell the counterexample as steps in the code's words, and state the harm in one sentence. A replay that reproduces is the finding's evidence: put it in the report and the as-built note, not in product code or `test/`.

6. **Update the verify skill.** Update the coverage list, the step table, the bounds, the assumptions, the Recorded cells, and the sync commit: set it to the commit you checked.

   **Moving a Recorded cell.** A Recorded cell is the result at the sync commit: `holds` or `BREAKS in N steps, trace XXXXXXXX`, copied from the report (the `create-formal-verification-skill` skill has the grammar). Change one only with the replay that explains the change, never to make the run exit 0 or 1 again:
   - a break that now holds: the commit whose fix closes it, and the break shown again by undoing that fix in a scratch change (step 5's pass check);
   - a hold that now breaks: the replay of its trace against the real code, a bug or a model fix (step 5's fail check);
   - the same result with another step count or trace id: the replay of the new trace, or the model change that moved the shortest path (TLC prints only the shortest trace, so a new path can hide behind an old count).

   Write the reason in the commit that moves the cell, and in the report. A row a `.cfg` no longer checks goes with the invariant's removal, which is a promise changed on purpose (step 3). Don't move the sync commit for a blocked check, and say so in the report. Then follow the verify skill once as the next agent would, so you know its steps still run, and run `laser-show.docs-test` (`clj -M:<platform>:test -n laser-show.docs-test`): the step table's backticked names must resolve.

## Report

Tell the owner, for each check:

- the outcome, and the commits you read;
- what changed in the model and why, with a short reason for each change: which trigger the code change was, or the promise changed on purpose (with the evidence);
- the rerun result and its exit code, each Recorded cell you moved with the replay behind it, and the break you used to show the updated check can still fail;
- each bug, in plain words: the counterexample as steps in the code's words, the harm, and the commit that introduced it; each becomes a tier-2 plan of its own, and one in the safety stage goes to the owner;
- what the model still doesn't cover, including new code it should cover and doesn't.

Say outright which failures were drift in the model and which were bugs in the code. For a check that passed before you updated it and fails after, say that the old pass was on a stale description.

Put the model updates in a commit of their own, on the branch, separate from any product fix, with the plan's as-built note naming the sync commit you moved to. End with AGENTS.md's Where it is line.
