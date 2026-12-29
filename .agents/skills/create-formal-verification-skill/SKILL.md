---
name: create-formal-verification-skill
description: Generate a verify-<area> skill that model-checks (TLA+/TLC via clj -M:tlc) a race, shutdown ordering or state machine. Use only when asked to create one, to model-check a race, or to prove an invariant seeded walks reach only by chance.
---

# Create a formal verification skill

Verify one property of the part of the repo where it matters most, and leave a verify skill that lets the next agent, reading it cold mid-change, check against that property. The owner must be able to act on the result without learning TLA+. Read `docs/FORMAL_VERIFICATION.md` first.

## Choose the target from the code

Answer from the codebase, and ask the owner only what you can't observe. If the owner named an area or a bug, start there.

A good target is a promise whose break harms a show or a person and that tests rarely reach: take the strongest, not the easiest to verify. Where to look:
- the planning guide's tier-2 list (`.agents/rules/planning-guide.md`): lifecycle code, the output drivers' contract, the safety stage;
- open findings in the latest `*-improvement-review/` and `*-tech-debt*` plans under `plans/`;
- a seeded walk that fails 1 seed in 100 and passes alone (`laser-show.backend.output-runtime-walk-test` is one): a race the walk samples but can't name.

Fan the survey out to `reviewer` agents, by area, as the `review-plan` skill does; one agent alone writes the model (AGENTS.md § Parallel Agents). A model may read the safety stage (AGENTS.md § Safety Stage); a fix to it, or a changed limit, is the owner's.

## Let the question choose the tool

Default to TLA+ with TLC for bad thread orderings (`clj -M:tlc <skill dir>`, one pinned jar, on the JDK every machine and CI job has). For a pure fn's behaviour on every input, use a table test or seeded property over the real fn (`laser-show.test-support.walk/shrink`), not a hand model. A property needing every size can need a proof. A new dependency or install needs the owner's yes. Tell the owner why you chose the tool.

## What makes it good

- **True to the code.** Every action in the model points to a step in the code that a reviewer can open. What the model treats as one indivisible step is one atom operation, one lock's body or one driver call in the code. Names come from the code: the spec files hold no comments, and the step table is the one place that ties each action to its code.
- **Able to fail.** A check you have never seen fail proves nothing. Show each invariant failing on a broken variant of the code it guards, such as a removed check or a reordered step.
- **Findings stay findings.** When the current code breaks the property, report it with the counterexample in the code's words. Don't weaken the property or the model until it passes, and don't change product code unless the owner asks.
- **Honest about scope.** Say what is verified, under which bounds and assumptions, and what is left out. A pass covers the model and its bounds, not the whole app.
- **Readable without the tool.** The property and the harm in one plain sentence each; a counterexample as numbered steps in the code's words.
- **Cheap to rerun.** One command, `clj -M:tlc .agents/skills/verify-<area>`, and a run short enough that the next agent uses it on every change to covered code: seconds, not minutes.
- **Kept in step with the code.** Record which files each check covers, and the commit at which you last confirmed that the model describes them. When covered code changes after that commit, the runner says so.

## Generate the verify skill

Write `.agents/skills/verify-<area>/SKILL.md`, with frontmatter (`name` and `description` only; the description names the area, the promises, and when to use it: before changing or reviewing which files, when which test fails a seed, when asked whether which ordering is safe). Without frontmatter the skill never registers. Beside it go the specs: each `Name.tla` with its `Name.cfg`. From the skill alone, the next agent must be able to tell whether a change touches the verified code, run the check, tell a real bug from a modelling error, and update the model when a change is intended. Use this repo's real commands, paths and nouns, and leave no placeholders. Then:
- add the skill's section to `docs/FORMAL_VERIFICATION.md` under "Models in this repo": what it models, each invariant in a plain sentence, and a worked example of each of the seven triggers from its own code;
- add one line for it to AGENTS.md § Skills and Commands;
- tell the next agent to move the sync commit forward only after it confirms that the model describes the code at the new commit, and to do it in a commit of its own.

Read [references/tlc-record.md](references/tlc-record.md) before writing the specs or the tables, and when a run exits 2 or 3: it is the grammar `clj -M:tlc` reads and what its report and exit codes mean.

## Prove it before you hand off

Follow the generated skill once, as the next agent would, on a scratch change that breaks the property in the real code: a scratch worktree, `../laser-idn-worktrees/<slug>-breaks`, never committed, removed after (`scripts/lanes` names it; keep it out of the temp folder), or, for a lane that may not make a worktree, an uncommitted change in its own worktree after the specs are committed, so `git restore` takes back both the break and its model change. The model doesn't read `src/`, so "catching the break" means: `clj -M:tlc` lists the changed file, you find the changed step in the step table, change that action to say what the code now does, and TLC goes red. Then drop the scratch change and confirm the check is back where it started: passing, or failing only on the findings you will report. A verify skill that was never run is a draft. If the skill misses the break or a step doesn't run, fix the skill or the model, not the scratch change.

Replay each counterexample against the real code, one step per action, in the order TLC printed. For the output lifecycle, that is the recording driver (`laser-show.output.recording-driver/recording-driver`) with its hooks holding each thread where the trace says, from a one-shot probe under `~/scratch/` or a scratch namespace outside `test/` (the `clojure-practice` skill: a loop before a theory). The recorder's hooks hold a thread inside a driver call; to hold one between two of the app's own steps, use a hold point that is the app's: the frame provider, a validator on one of the engine's atoms, or `with-redefs-fn` at the entry of a private fn (the verify skill lists the ones that work). Never hold inside the recorder's own check, which would move the call it records. Steps that commute (neither reads what the other writes) may be replayed in either order. A step the code can't take means the model is wrong: fix it and say what was wrong. Time, too, is part of the model: a trace whose deadline passes while a thread runs straight-line code needs a stall no driver causes, so say where time may pass. Nothing here needs hardware; anything that would goes in `plans/2026-11-25-manual-checks.md`.

## Findings

A counterexample that replays against the real code is a finding about the code. Write each invariant's Recorded cell from the last run's report, with the finding's name beside it, so the next run exits 0 or 1 and any change to a result shows as exit 3. Report it with its trace and its replay; each one becomes a tier-2 plan of its own (its own contract, the 200-seed walk), with the replay as its red-first test. A finding in the safety stage goes to the owner, and its fix carries a `Safety-reviewed:` trailer (AGENTS.md § Safety Stage).

## Hand off

Tell the owner what you verified, with TLC (or which tool) and why, the bounds, what the check found in plain words, how to run it, and what it doesn't cover. Suggest a second target only if you found a close one. Point at the `maintain-formal-verification-skill` skill for bringing the model back in line after changes that didn't recheck it. End with AGENTS.md's Where it is line: branch and commit, merged and pushed, CI, the plan paths.
