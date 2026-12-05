---
description: Audit the instructions and plan headers against the repo; report what's stale and change nothing
---

Audit whether what agents read still matches the repo. Run it when a plan's last phase merges, or when an agent was misled by an instruction. Read-only: report, and change nothing unless the user asks.

Optional focus from the user: $ARGUMENTS
(If empty, do all of the steps below. Otherwise do steps 1 and 2 and the parts of step 3 it names.)

## 1. Run the checks a script can make

From the repo root, with your platform alias (`:win`, `:mac`, `:mac-arm` or `:linux`):

```bash
clj -M:<platform>:test -n laser-show.docs-test
clj -M .agents/skills/next-plan/plans_check.clj
```

The docs test (`test/laser_show/docs_test.clj`) lists each problem as `file:line: what`: a backticked or linked path that's gone, a `clj -M:`/`-T:` alias that isn't in `deps.edn`, an `(alias/fn` in a Clojure block of `AGENTS.md` or `docs/*.md` that doesn't resolve, and a `plans/` link in `src/`, `test/` or `dev/` to a deleted plan with no `@<sha>`. For those links the fix is `clj -M .agents/skills/next-plan/plan_links.clj --check`, then the same without `--check`. plans_check prints one row per plan doc and its warnings. Copy both lists into the report as they are.

## 2. Check what the scripts can't

1. **Directories.** Compare the Key Directories table in `AGENTS.md` with `ls src/laser_show`: rows for folders that are gone, folders with no row, and descriptions that no longer fit (read the folder's namespace docstrings).
2. **Contradictions.** Read `AGENTS.md`, `.github/copilot-instructions.md`, `.agents/rules/planning-guide.md`, every `SKILL.md` under `.agents/skills/`, the commands in `.opencode/commands/`, the agents in `.opencode/agent/` and the prompts in `prompts/`. List each place where two of them tell an agent different things (how to start a REPL, which tests run before a merge, who writes app state, where a plan's live copy lives), with both `file:line`s and which one the code agrees with.
3. **Status headers.** For each doc plans_check flags, and each entry doc: does its Status word match what git and its own Start here say? Is a plan done but not deleted (rule 11 of the planning guide)? Is a superseded doc marked Superseded?
4. **Names in prose.** Check five claims in `AGENTS.md` and the skills that name a function, event key or file outside a code block, against the code.

## 3. Report

```markdown
## Doc audit at <commit>
### Scripts
docs test: <n> problems (list) · plans_check: <n> warnings (list)
### Directories
| Folder | In the table? | What it holds now |
### Contradictions
| One file says (file:line) | Another says (file:line) | The code agrees with |
### Status headers
| Doc | Status says | What's true (evidence) |
### Fixes
One line each, smallest first: the file to change and the change.
```

End by asking which fixes to make.
