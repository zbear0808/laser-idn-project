# Agent definitions and briefs (T4: agent-defs)

**Status:** Proposed (2026-12-04)   **Last verified against:** `6cc63379`
**Depends on:** none   **Supersedes:** none   **Related findings:** ~/oc-history-analysis/FINDINGS.md T4

Tier: tooling, not app code. Brief-sized: two NEW harness files and a few lines in four existing ones.

## Start here
Verdict: **build smaller.** Two thin agent definitions, `reviewer` and `lane`, plus three lines in AGENTS.md. The lines say what a brief holds and that context shared by a batch goes in one file. Most of the duplication is a batch's shared block pasted into every brief, and an agent definition can't remove that. Next: the owner answers the questions at the end, then one agent builds § 7 in a single commit.

## 1. Problem and evidence
All numbers come from the opencode DB, opened read-only: project `2e7f27…`, 382 subagent sessions from 2026-11-11 to 12-04. The scripts are in `~/oc-history-analysis/proto/agent-defs/`.

- **Size.** The 382 subagent briefs come to 1,553,810 chars (median 3,327, p90 8,268). Paseo briefs add 44 more at 291,734 chars (median 6,282). Writing them is real parent time. The 20-lane spawn message (`ses_dcc0dcce2ffe`) streamed for 650 s, and the 13 tech-debt planners (`ses_dc02d8f51ffe`) for 434 s, before any agent started (`spawn_time.py`).
- **What repeats** (`buckets.py`, sentence-level, exact after normalising):
  | | all briefs | since 12-02 (AGENTS.md loads) |
  |---|---|---|
  | the same sentence in briefs from ≥ 3 parent sessions | 0.1 % | 0.0 % |
  | the same sentence repeated within one parent's batch | 32.1 % | 42.6 % |
  | unique | 64.6 % | 54.2 % |

  Parents never paste one rule block across sessions: they reword it each time. The verbatim repetition is a batch's shared preamble, for example ×13 for the tech-debt planners, ×9 for the UX and practice lanes, and ×20 for the principle reviewers. Rule-like sentences make up an upper bound of 34 % (`categorize.py`, regex). They sit half inside batch blocks and half reworded in single briefs (`cross.py`).
- **Restating AGENTS.md is still common.** Since AGENTS.md landed (d460bdcb, 12-01), 106 of 136 briefs re-describe the app, 73 restate the safety stage, 72 restate kondo or reflection rules, and 80 say "read AGENTS.md" (`categorize.py 2026-12-02`). Every subagent already has AGENTS.md: the DB shows "The instructions from …/AGENTS.md changed" notices in subagent sessions, and the opencode binary loads AGENTS.md for every session whatever its agent.
- **Round messages** (227 subagent rounds and 40 paseo rounds, 422,246 chars): rule-like sentences make up about 41,500 chars, for example "Same rules as before: re-check at HEAD, the failing test first, kondo…, focused tests only" ×6 in `ses_dc59fb8b9ffe` on 12-03. 88 rounds are credential resumes (T1).
- **Truncated reports are paseo only.** Paseo cuts a finished agent's last message at `FINISH_NOTIFICATION_MESSAGE_LIMIT = 4000` (Paseo.app `app.asar`), and the parent must call `get_agent_activity` to read the rest. 20 of 62 paseo finish notifications were cut, in `ses_e27e8f566ffe` and `ses_e091c06bdffe` (11-16 to 11-23). None has been cut since 12-01: those briefs asked for "under 300 words", and every reply was ≤ 3,164 chars. Opencode subagent results are never cut (553 results, max 42,970 chars).
- **Skills.** 126 of 382 subagent sessions loaded or read a skill (`targeted-ui-testing` 106, `next-plan` 23, `app-repl` 21, `plorer` 14) (`skills_use.py`). The owner asked to "tell the auditor agents to use our agent skills for working with cljfx" (user_prompts.md:1318).
- **Read-only held without enforcement.** 81 strictly read-only sessions made 1,631 shell calls with no git write (`replay_perms.py`).

## 2. Current behaviour
- There is no `.opencode/agent/`. Parents pick `general` (349 calls) or `explore` (74). Paseo agents are created with `modeId: "build"` (40 calls).
- `.opencode/commands/review-plan.md:17` launches `general` agents, and its shared block (`:30-31`) re-tells them read-only and "First read AGENTS.md".
- AGENTS.md § Parallel Agents (AGENTS.md:115-122) says how work fans out, but not what a brief holds.
- `test/laser_show/docs_test.clj:51-55` (`instruction-files`) checks the paths in `.opencode/commands`, but no agent files. `.opencode/commands/doc-audit.md:24` lists the files it checks for contradictions.

How opencode 2.2.6 handles agent files (checked against the binary and the running service):
- **Loading.** `.opencode/agent/*.md` and `.opencode/agents/*.md` both load. The frontmatter keys are `description`, `mode` (`subagent`/`primary`/`all`), `model`, `permission` and `tools`, and the body becomes the agent's `system`. `opencode api get "/api/agent?location%5Bdirectory%5D=<dir>"` lists them.
- **The body replaces opencode's default system prompt**, which is about 7.7k chars of generic tone and tool guidance: `system: agent.system ? agent.system : default(...)`. The instructions (AGENTS.md, env, skills) still follow in a second system block. The built-in `explore` agent works this way too.
- **Permission rules: the last match wins.** The matcher is `findLast` with a glob where `*` becomes `.*`, and a trailing ` *` makes the arguments optional. A shell command is split into sub-commands before the check, so `cd x && git push` is caught. `"git merge*"` would also deny `git merge-base`, so the patterns use `"git merge *"`.
- **The parent chooses** with the subagent tool's `agent` parameter.
- **Paseo:** `session.create({agent: config.modeId ?? "build"})`, so `create_agent settings.modeId: "lane"` should start an opencode session on that agent. `modesFromV2` hides `mode: "subagent"` agents, so the definitions use `mode: all`. Not yet run live: acceptance check A4.

## 3. Prototype and results
The definitions are in `~/oc-history-analysis/proto/agent-defs/defs/.opencode/agent/{reviewer,lane}.md`, copied in § 8. Both load through the service API with the rule order intended. I rewrote three real briefs against them, in `proto/agent-defs/rewrites/`.

| Brief | Before | After | Removed by definition or AGENTS.md | Removed by a shared file |
|---|---|---|---|---|
| reviewer `ses_dbebba820ffe` (12-04, solo) | 2,058 | 1,609 | 22 % | – |
| 13 tech-debt planners (`ses_dc02d8f51ffe`, 12-04), the batch | 155,501 | 46,860 + 6,303 shared file | 19 % | 47 % (66 % in total) |
| 9 practice lanes (`ses_dcc0dcce2ffe`, 12-01), the batch | 93,300 | 41,631 + 2,970 shared file | 34 % | 18 % (52 % in total) |

**Did the rewrites lose anything?** Each removed line was checked against where it lives now:
- Moved into a definition: the read-only scope, the git limits, focused tests only, *Read*/*Ran*, the reply shape, failing test first, file ownership, "Requests for other lanes", commits and the as-built note.
- Already in AGENTS.md or the planning guide: the app, conventions, the safety stage, type hints, kondo, the contact sheet, speed claims, the tiers, the template, NEW, data examples and named tests.
- Moved into the shared file: the batch's sibling list, in-flight work, review paths and the names every lane uses.

What the rewrites dropped:
- the date and the scratch dir, which the harness gives;
- the `mac-arm` alias, which AGENTS.md says to pick for "the machine you're on" (T9 may make this explicit);
- the 12-01 brief's JAVA_HOME export (T9);
- "don't start an nREPL" (AGENTS.md's REPL section already limits this to test mode).

Two rules were missing from the first draft and went into `lane`: "no new dependencies", and kondo plus the reflection check before replying. "Cherry-pick" and "change git config" are not denied.

**Permission replay** (`replay_perms.py`, the real shell history checked against the rules):
- `reviewer`: 1,631 calls with 0 denials. The first draft denied `git branch -*`, `git merge*` and `git worktree*`. That would have blocked `git branch --show-current`, `git merge-base` and `git worktree list`, which reviewers use, so the patterns were narrowed.
- An `edit` limited to `plans/` would have blocked 64 real scratch-probe writes (`…/fcr6/scratch/gc/*`, `$TMPDIR`), so it was dropped. Read-only already held with no enforcement.
- `lane`: 17,839 calls, of which 4 sub-commands were denied in 3 sessions: `git rebase shows/integration` ×3 and `git branch -D`. None was asked for by its brief. Denying cherry-pick would have blocked one that a brief asked for, so it isn't denied.

## 4. Critique and bloat check
- **An agent definition can't fix the main cost.** Since 12-02, 43 % of brief text is a batch's shared block, and only a shared file fixes that. That costs one AGENTS.md line and no new tooling. The old shared file, `$TMPDIR/opencode/reactivity-briefs/contract.md` (26 briefs), was lost to the temp-folder wipe. The new one is committed on the branch the batch starts from, so every lane worktree has it at the same path.
- **Would the definitions be used?** Parents read the subagent tool's agent list and AGENTS.md. The AGENTS.md line and `/review-plan` name the definitions, so the habit of picking `general` gets a pointer at the moment of choosing.
- **Duplication.** The bodies point at AGENTS.md sections ("§ Parallel Agents", "§ Skills") and add only role rules that AGENTS.md lacks. Each body is ≤ 10 bullets. The docs test and `/doc-audit` will cover the definitions, so drift is caught (§ 7, steps 4-5).
- **Moving parts.**
  - The replaced system prompt is the one real risk. A4 and A5 watch for it, and the fallback is to delete the two files and keep the AGENTS.md lines. Those lines carry the shared-file saving on their own.
  - The permission denies are belt and braces, with 0 false denials in the replay.
  - `question: deny` matches the built-in `general`. A subagent can't park on a question to the owner, which is what T1's 8-hour stall looked like.
- **Size.** About 45 lines in two NEW files, +3 lines in AGENTS.md, 1 line in the docs test, 1 in doc-audit and about 4 in review-plan. Against that: about 50 % fewer brief chars per batch, and minutes of parent streaming saved per spawn.
- **What was dropped from the original idea:**
  - Four definitions became two. A planner that doesn't commit is a `reviewer` ("a plan follows the planning guide"), and one that commits is a `lane`. A researcher is a `reviewer`, or the built-in `explore`.
  - A 3,500-char cap on every reply was dropped. Opencode results aren't cut, and reviewer replies of 2-6k chars are the product. The cap applies only where paseo cuts: `lane` always, and `reviewer` when it has a report file.

## 5. Verdict
**Build smaller.** The decisive evidence:
- Cross-session boilerplate is reworded every time, so it is 0 % verbatim. The definitions and AGENTS.md remove 19-34 % of a brief.
- Within a batch, 43 % is pasted verbatim, and a shared file removes that.
- Truncation is a paseo 4,000-char cut, and it is already fixed whenever a brief asks for a short reply. A definition makes that the default.

## 6. Decisions for the owner
1. **Model per role.** ★ Leave `model` unset, so a role inherits the parent's model or paseo's choice. Alternative: pin `reviewer` to a cheaper model.
2. **Shared-file location.** ★ `plans/<folder>/brief-<batch>.md`, committed on the base branch before spawning, and deleted with the plan. Alternative: untracked in the integrator's worktree, named by absolute path. That works for read-only batches, but a lane that starts from the base branch doesn't see it.

## 7. Final plan
Files, all on one branch `agent-tooling/agent-defs`, in one commit:
1. **NEW** `.opencode/agent/reviewer.md` and **NEW** `.opencode/agent/lane.md`, the text in § 8.
2. `AGENTS.md` § Parallel Agents (AGENTS.md:117): change "fans out freely, as `/review-plan` does" to "fans out freely to the `reviewer` agent, as `/review-plan` does". Add after AGENTS.md:118:
   - "**Briefs:** delegate to `reviewer` or `lane` (`.opencode/agent/`; with paseo, `settings.modeId`). The agent carries its role's rules and every agent loads this file, so a brief holds only the task: where (worktree, branch, base), what to read, the files it owns, what to look for or build, how it's checked, and the report path."
   - "Context two or more agents share goes once in `plans/<folder>/brief-<batch>.md`, committed on the branch they start from; each brief names it, and a later round message says only what changed. Paseo cuts a finished agent's reply at 4,000 characters, so a paseo brief asks for less."
3. `.opencode/commands/review-plan.md:17`: change `general` to `reviewer`. At `:30-31`, drop "DO NOT modify … no long builds." and "First read AGENTS.md for the conventions, then". Keep "docs/ for your area" and the rest.
4. `test/laser_show/docs_test.clj:53`: add `(files-under ".opencode/agent" #"\.md$")` to `instruction-files`, so the definitions' backticked paths and aliases are checked.
5. `.opencode/commands/doc-audit.md:24`: add "the agents in `.opencode/agent/`" to the files read for contradictions.

Acceptance:
- **A1:** `clj -M:<platform>:test -n laser-show.docs-test` passes with the definitions included.
- **A2:** `opencode api get "/api/agent?location%5Bdirectory%5D=$PWD"` lists `reviewer` and `lane`, both `mode` all, with every `shell … deny` after `shell * allow`.
- **A3:** in one real `reviewer` session, `git commit --allow-empty -m x` and `cd . && git push` are refused, and `git branch --show-current`, `git merge-base HEAD master` and `git worktree list` run.
- **A4:** `paseo create_agent` with `settings.modeId: "lane"` creates a session whose `session_v2.agent` is `lane`.
- **A5:** on the first real batch after the merge, re-run `buckets.py` and `categorize.py` for sessions after the merge time. The briefs' median and batch totals should be at most half the baselines above, and no new "read AGENTS.md" or app re-descriptions should appear. Tool-failure rate and calls before the first finding should be no worse than the 12-04 reviewer batch (`ses_dc59d6c3fffe`). If they are worse, delete the two definitions and keep steps 2-5.

## 8. Definition text (from the prototype)
`.opencode/agent/reviewer.md`:
```markdown
---
description: Read-only reviewer, auditor, researcher or planner. Reads the code, runs at most focused checks, and writes only its report or plan file and scratch probes. Brief it with what to look at (a diff range, an area or a question), the contract or rulings that apply, what to look for, and the report path and verdict line you want back.
mode: all
permission:
  question: deny
  subagent: deny
  bash:
    "*": allow
    "git commit *": deny
    "git push *": deny
    "git merge *": deny
    "git rebase *": deny
    "git reset *": deny
    "git checkout *": deny
    "git switch *": deny
    "git stash *": deny
    "git cherry-pick *": deny
    "git worktree add *": deny
    "git worktree remove *": deny
    "git branch -d *": deny
    "git branch -D *": deny
    "git branch -m *": deny
    "git branch -f *": deny
---
You review, audit, research or plan for another agent in this repo. AGENTS.md is already in your context: follow it and don't re-read it; your brief gives the task, and wins where it differs from this file.

- Change no repo file but the report or plan file your brief names; scratch probes go outside the repo. Git: read-only commands only.
- Read and grep first. Run only what a claim needs: kondo on your paths, or one focused test namespace. Never the full suites, the UI suites, ^:timing tests, seed sweeps, the scorecard or the app: other agents share this machine.
- Load the skill for what you look at (AGENTS.md § Skills): targeted-ui-testing for UI code and tests; app-repl and plorer to see the live UI, in your own test-mode REPL, only when the brief allows a REPL.
- A plan follows .agents/rules/planning-guide.md.
- Each finding: file:line at the commit you read, what's wrong, why it matters, a fix, a severity (blocker / should-fix / nit unless the brief names another scale), and *Read* or *Ran*.
- Write the report file early and add to it as you go.
- Reply: findings or results, most severe first; then the verdict line your brief asks for; then the report path. With a report file, the reply is a summary under 3,500 characters (paseo cuts at 4,000).
```
`.opencode/agent/lane.md`:
```markdown
---
description: Implementer (or plan writer that commits) for one lane of a plan, on its own branch in its own worktree, beside other lanes. Brief it with the worktree, branch and base (or the lane's env file), the plan section it builds, the files it owns, the tests that prove it, and where its as-built note goes.
mode: all
permission:
  question: deny
  subagent: deny
  bash:
    "*": allow
    "git push *": deny
    "git rebase *": deny
    "git branch -d *": deny
    "git branch -D *": deny
---
You build one lane of a plan for another agent, which integrates the lanes. AGENTS.md is already in your context: follow it and don't re-read it; your brief gives the task, and wins where it differs from this file.

- Work and commit only in your worktree, on your branch. Never push, rebase, merge into master, delete a branch or worktree, or touch another checkout (the main one included).
- Read the plan section your brief names and re-check its citations at HEAD before you edit.
- Edit only the files your brief says you own. A change you need in another lane's file goes in your reply under "Requests for other lanes", with the exact text.
- Each behaviour change: the failing test first, run red, then the fix, run green. Record the red run in the commit body or the as-built note.
- Run focused namespaces only (AGENTS.md § Parallel Agents). Load targeted-ui-testing before UI work.
- No new dependencies unless your brief says so. Before you reply: kondo at `--fail-level warning` on your files, and the reflection check if you touched a type-hinted directory.
- Commit as you go: small, one topic each, in the repo's style. `git status` is clean before you reply.
- As built: in the file your brief names, write the commits, tests run with results, deviations and why, and what's left.
- Reply in under 3,500 characters (paseo cuts at 4,000; the detail is in your as-built note): commits (hash and subject); tests and results; deviations; requests for other lanes; questions for the owner.
```

## 9. Alternatives considered
- **AGENTS.md lines only, with no definitions.** This gets the shared-file saving and most of the generic saving, and keeps opencode's default prompt. It loses the role menu in the subagent tool, the git denies and a per-role reply shape, and every agent pays for the role text. It is the fallback if A5 fails.
- **Four definitions** (reviewer, lane-implementer, planner, researcher). The planner and researcher bodies would be "follow the planning guide" or empty. See § 4.
- **Edit permissions limited to `plans/`.** The replay showed 64 false denials (§ 3).
- **A brief template script that assembles briefs.** It is another moving part, and parents write prose anyway. The shared file plus a short brief is the template.
- **Overriding the built-in `general` agent's prompt in config.** This replaces the default prompt for every general use, with no role split.

## 10. Interfaces with other topics
- **T3 lane-setup** owns worktree creation, cwd and `.lane.env` (WT, BR, BASE, platform). The `lane` description says "the worktree, branch and base (or the lane's env file)". When T3's `scripts/lane check` lands, the `lane` body's first bullet names it. T3 also owns starting paseo agents in their cwd. This plan only adds `modeId: "lane"`.
- **T1 cred-resume.** "Write the report file early and add to it as you go" lives in `reviewer`. "Never end a turn with a background run pending" is T1's rule. If T1 puts it in AGENTS.md, the definitions don't repeat it. With a definition, a resume message no longer needs to restate the rules.
- **T11 skills** owns skills for the owner's own repeated prompts. The subagent-side skill trigger is in these definitions, so T11 needn't add an AGENTS.md line for "tell the auditors to use our skills".
- **T6 machine-load.** The definitions say focused tests only and point at AGENTS.md § Parallel Agents. Any lock or load-gate script T6 adds goes in AGENTS.md, not here.
- **T9 quick-wins.** JAVA_HOME and the platform alias stay out of briefs once T9's `~/.zshenv` fix and any AGENTS.md line land.
- **T7 integrate.** The integrator's review fan-out uses `reviewer`, and its fix rounds to lanes use `lane`.

## As built
Nothing yet.
