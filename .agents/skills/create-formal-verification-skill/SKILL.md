---
name: create-formal-verification-skill
description: Generate a project-local verify skill (.agents/skills/verify-<area>/) that model-checks the part of this app where a bug costs the most and tests reach the least - a race between threads, a stop or close ordering, a state machine - with TLA+ and TLC through clj -M:tlc, or another tool when the question needs one. Use only when the user asks to create a formal verification skill, to model-check a race, or to prove an invariant that seeded walks only reach by chance.
---

# Create a formal verification skill

Adapted from cursor/plugins `create-formal-verification-skill`. A test checks the cases someone thought to write. Formal verification checks every case in a stated scope: every order of steps in a model, every input up to a bound, or every input. This skill finds the part of the repo where that matters most, verifies one property of it, and leaves a verify skill that lets the next agent check a change against that property. Write that skill for an agent who reads it cold, mid-change, and has never seen your work. The owner must be able to trust the result and act on it without learning TLA+. `docs/FORMAL_VERIFICATION.md` is the plain account of what a model is here and when it changes: read it first.

## Choose the target from the code

Answer from the codebase, and ask the owner only what you can't observe. If the owner named an area or a bug, start there.

A good target is a promise the code makes, where a break harms a show or a person and tests rarely reach the case that breaks it. Choose the strongest such target in the repo, not the one that is easiest to verify. Where to look here:
- the planning guide's tier-2 list (`.agents/rules/planning-guide.md`): lifecycle code, the output drivers' contract, the safety stage;
- open findings in the latest `*-improvement-review/` and `*-tech-debt*` plans under `plans/`;
- a seeded walk that fails 1 seed in 100 and passes alone (`laser-show.backend.output-runtime-walk-test` is one): a race the walk samples but can't name.

Fan the survey out to `reviewer` agents, by area, as the `review-plan` skill does; one agent alone writes the model (AGENTS.md § Parallel Agents). A model may read the safety stage (AGENTS.md § Safety Stage); a fix to it, or a changed limit, is the owner's.

## Let the question choose the tool

Pick the tool that answers the question at the lowest cost. Whether threads can take their steps in a bad order suits a model checker over a small model of the design, and TLA+ with TLC is the default here: `clj -M:tlc <skill dir>` runs it on the JDK every machine and CI job already has, from one pinned jar. Whether a pure fn behaves for every input suits a table test or a seeded property over the real fn (`laser-show.test-support.walk/shrink`), not a hand model of it. A property that must hold at every size, where a bound isn't enough, can need a proof. A tool that needs a new dependency or install needs the owner's yes. Tell the owner why you chose the tool.

## What makes it good

- **True to the code.** Every action in the model points to a step in the code that a reviewer can open. What the model treats as one indivisible step is one atom operation, one lock's body or one driver call in the code. Names come from the code: the spec files hold no comments, and the step table is the one place that ties each action to its code.
- **Able to fail.** A check you have never seen fail proves nothing. Show each invariant failing on a broken variant of the code it guards, such as a removed check or a reordered step.
- **Findings stay findings.** When the current code breaks the property, report it with the counterexample in the code's words. Don't weaken the property or the model until it passes, and don't change product code unless the owner asks.
- **Honest about scope.** Say what is verified, under which bounds and assumptions, and what is left out. A pass covers the model and its bounds, not the whole app.
- **Readable without the tool.** State the property and the harm in one plain sentence each. Tell a counterexample as a short numbered list of steps in the code's words.
- **Cheap to rerun.** One command, `clj -M:tlc .agents/skills/verify-<area>`, and a run short enough that the next agent uses it on every change to covered code: seconds, not minutes.
- **Kept in step with the code.** Record which files each check covers, and the commit at which you last confirmed that the model describes them. When covered code changes after that commit, the runner says so.

## Generate the verify skill

Write `.agents/skills/verify-<area>/SKILL.md`, with frontmatter (`name` and `description` only; the description names the area, the promises, and when to use it: before changing or reviewing which files, when which test fails a seed, when asked whether which ordering is safe). Without frontmatter the skill never registers. Beside it go the specs: each `Name.tla` with its `Name.cfg`. From the skill alone, the next agent must be able to tell whether a change touches the verified code, run the check, tell a real bug from a modelling error, and update the model when a change is intended. Use this repo's real commands, paths and nouns, and leave no placeholders. Then:
- add the skill's section to `docs/FORMAL_VERIFICATION.md` under "Models in this repo": what it models, each invariant in a plain sentence, and a worked example of each of the seven triggers from its own code;
- add one line for it to AGENTS.md § Skills and Commands;
- tell the next agent to move the sync commit forward only after it confirms that the model describes the code at the new commit, and to do it in a commit of its own.

### The record `clj -M:tlc` reads

`scripts/tlc.clj` reads these from the verify skill's folder. Its test (`scripts/tlc_test.clj`) and a working example (`test-resources/tlc-fixture/SKILL.md`) pin this grammar.

1. **Specs.** Every `Name.tla` in the folder with a `Name.cfg` beside it is run; a `.tla` with no `.cfg` is a module the others may `EXTEND` (it's copied into the run too). TLC runs with one worker and no deadlock check, so a state with no step out is a valid end, with no stutter action needed. Check promises as `INVARIANT` or `INVARIANTS` in the `.cfg`: each invariant gets its own result. The first run gets the `.cfg` as written; when an invariant breaks, TLC runs again on a copy with only that name cut from its clause (strings, comments and the other clauses kept). A broken `PROPERTY` (a temporal one), or any break that doesn't name an invariant the `.cfg` lists and no earlier run reported, is a TLC error, exit 2: TLC calls a broken `[]x` "Invariant x".
2. **The step table.** The first Markdown table whose header row starts `| Action | Step in the code |` (more columns after these are free, such as `Covers`), then its separator row, then one row per action, up to the first line that doesn't start with `|`. The first cell holds the action's TLA+ name in backticks; one row can name several, as `` `JoinEnds` / `JoinTimesOut` ``. The second cell is what the report prints for that step, with its backticks dropped: write it in the code's words, and backtick the fn it names in full (`laser-show.backend.streaming-engine/stop-all!`), so the docs test fails when the fn is renamed or moved. Every action in `Next` needs a row: a trace step with none prints "(no row in the step table: a modelling error)".
3. **The invariant table.** A table whose header row is `| Invariant | Property | Recorded |`, then free columns (the finding, the plain sentence, the harm). The first cell is the invariant's name as the `.cfg` has it, in backticks; write `Spec.Invariant` (`` `StopRace.NoSendAfterClose` ``) when two specs check one name, since a bare name serves every spec. The second is a short id (P1), printed beside the name. The **Recorded** cell is the result at the sync commit, exactly one of:
   - `holds`
   - `BREAKS in N steps, trace XXXXXXXX`: N the trace's steps after the start state (0 for a break in the initial state), XXXXXXXX the first 8 lowercase hex digits of the SHA-256 of the UTF-8 string made of steps 1..N's action names, in order, joined by a single space. Copy it from the report, which prints it beside every break.

   Each invariant has one row and one table: the Recorded column is the skill's only copy of today's results, findings included (their names go in a free column). A row a `.cfg` no longer checks is a change too.
4. **The sync line.** The first line that starts `Sync:`, then the commit (7 to 40 hex digits, backticks allowed). The rest of the line is free.
5. **The coverage list.** A line that starts `Covers:`, and the indented lines right under it: comma-separated items, each one's first word a path from the repo's root, in backticks so the docs test fails when the file moves. Words after the path (a section mark, `§1.7`) are free, but a comma always starts a new item, and one like `§1.7` reads as a file with an extension (`gone:` in the report): write `§1.4 and §1.7`. An item with no `/` and no extension is skipped. Write these two lines outside a code fence: the docs test skips fenced lines.

Other lines (`Bounds:`, `Time:`, `Left out:`) are for the reader; the runner ignores them. It runs git in the current folder, so run it from the repo's root. Its report, for each spec: the state count, each invariant's `holds` or `BREAKS in N steps, trace XXXXXXXX` with the trace, then `as recorded` or `CHANGED (recorded: …)` against its Recorded cell; a count of the CHANGED rows; then `Covered code changed since sync <commit>:` with each file and commit (untracked files under a covered path too), or `none`. Exit codes, where 2 wins over 3 and 3 over 1:
- **0**: every invariant holds, as recorded.
- **1**: at least one breaks, and every result is as recorded: the known findings only.
- **3**: a result differs from its Recorded cell (a hold that breaks, a break that holds, another step count or trace id), or an invariant has no row or no Recorded cell, or a row has no result. This is what the integrator reads.
- **2**: a tool error: a parse error, a TLC crash or a non-zero exit without TLC's completion banner or a whole trace, a cut-short or malformed trace, a break that isn't an unchecked configured invariant, a sync commit git doesn't know or a git that fails, a jar whose sha256 is wrong, any I/O failure.

If pstack's `statechart` skill is installed (in Claude Code, the pstack plugin), it can draw a passing model as a chart: give it the jar `clj -M:tlc --jar` prints as `TLA2TOOLS`. Name it only that way: its commands and paths change between releases, so copy none of them into the verify skill.

## Prove it before you hand off

Follow the generated skill once, as the next agent would, on a scratch change that breaks the property in the real code: a scratch worktree, `../laser-idn-worktrees/<slug>-breaks`, never committed, removed after (`scripts/lanes` names it; keep it out of the temp folder), or, for a lane that may not make a worktree, an uncommitted change in its own worktree after the specs are committed, so `git restore` takes back both the break and its model change. The model doesn't read `src/`, so "catching the break" means: `clj -M:tlc` lists the changed file, you find the changed step in the step table, change that action to say what the code now does, and TLC goes red. Then drop the scratch change and confirm the check is back where it started: passing, or failing only on the findings you will report. A verify skill that was never run is a draft. If the skill misses the break or a step doesn't run, fix the skill or the model, not the scratch change.

Replay each counterexample against the real code, one step per action, in the order TLC printed. For the output lifecycle, that is the recording driver (`laser-show.output.recording-driver/recording-driver`) with its hooks holding each thread where the trace says, from a one-shot probe under `~/scratch/` or a scratch namespace outside `test/` (the `clojure-practice` skill: a loop before a theory). The recorder's hooks hold a thread inside a driver call; to hold one between two of the app's own steps, use a hold point that is the app's: the frame provider, a validator on one of the engine's atoms, or `with-redefs-fn` at the entry of a private fn (the verify skill lists the ones that work). Never hold inside the recorder's own check, which would move the call it records. Steps that commute (neither reads what the other writes) may be replayed in either order. A step the code can't take means the model is wrong: fix it and say what was wrong. Time, too, is part of the model: a trace whose deadline passes while a thread runs straight-line code needs a stall no driver causes, so say where time may pass. Nothing here needs hardware; anything that would goes in `plans/2026-11-25-manual-checks.md`.

## Findings

A counterexample that replays against the real code is a finding about the code. Write each invariant's Recorded cell from the last run's report, with the finding's name beside it, so the next run exits 0 or 1 and any change to a result shows as exit 3. Report it with its trace and its replay; each one becomes a tier-2 plan of its own (its own contract, the 200-seed walk), with the replay as its red-first test. A finding in the safety stage goes to the owner, and its fix carries a `Safety-reviewed:` trailer (AGENTS.md § Safety Stage).

## Hand off

Tell the owner what you verified, with TLC (or which tool) and why, the bounds, what the check found in plain words, how to run it, and what it doesn't cover. Suggest a second target only if you found a close one. Point at the `maintain-formal-verification-skill` skill for bringing the model back in line after changes that didn't recheck it. End with AGENTS.md's Where it is line: branch and commit, merged and pushed, CI, the plan paths.
