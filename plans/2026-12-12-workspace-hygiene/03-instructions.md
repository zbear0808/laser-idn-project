# 03: Where workspace rules must live, and what they say

Researcher 03 (instructions), 2026-12-12, read-only. *Read* = from a file, doc or tool description; *Ran* = a command or a read-only Paseo call.

## 1. Summary

No instruction that any agent here reads tells it when to make a Paseo workspace, or to archive one. The only user-level instruction file on the machine is opencode's (`~/.config/opencode/AGENTS.md`); pi, Claude Code and Codex have none, and most agents here run on pi. In the repo, the `integrate` skill tells a session to make a workspace per lane and then to "archive the paseo workspaces [`scripts/lanes`] names". But `scripts/lanes` names only worktrees under `~/.paseo/`, and every lane lives in `laser-idn-worktrees/`, so it never names one. All 26 lane workspaces for this repo point at folders that are gone. The fix has three parts. Put one short rule in a canonical user-level file that every harness's global path links to. Have `scripts/lanes` find the stale workspaces itself and print (or run) the exact archive commands. Tell the lane and reviewer agent files to make no workspaces.

## 2. Every instruction file an agent here reads

| File | Read by | Exists | Says anything about workspaces |
|---|---|---|---|
| `AGENTS.md` (repo) | every harness (pi, opencode, Codex, Copilot) in this repo | yes | no. §Parallel Agents (l.133) and the integrate skill say *start* lanes with paseo; nothing says to archive them (*Read*) |
| `.github/copilot-instructions.md` | Copilot | yes, 3 lines pointing to AGENTS.md | no (*Read*) |
| `.claude/skills` → `.agents/skills` | Claude Code | a link; there's no `CLAUDE.md` | integrate skill only (*Read*) |
| `.agents/skills/integrate/SKILL.md` | the integrator | yes | l.17 start lanes with `create_workspace`; l.78 "Archive the paseo workspaces it names" (*Read*) |
| `.agents/skills/review-plan/SKILL.md` | the review fan-out | yes | l.18 `git worktree add` for the review; l.22 "launch reviewer agents in the background"; says nothing about where they run (*Read*) |
| `.opencode/agent/lane.md`, `reviewer.md` | opencode modes; their bodies are pasted into briefs elsewhere | yes | no. `subagent: deny` covers opencode's own subagents only, not Paseo MCP (*Read*) |
| `scripts/lanes` | everyone, before cleanup | yes | l.252/267 print "paseo still lists…" only for paths under `$HOME/.paseo/` (*Read*) |
| `~/.config/opencode/AGENTS.md` | opencode, every repo | yes, 4 bullets (fan-out, commits, questions, the where-it-is line) | no (*Read*) |
| `~/.pi/agent/AGENTS.md` / `SYSTEM.md` / `APPEND_SYSTEM.md` | pi, every repo (pi docs `configuration.md` §Agent directory) | **no** (*Ran* ls) |
| `~/.claude/CLAUDE.md` | Claude Code, every repo | **no** (*Ran*) |
| `~/.codex/AGENTS.md` | Codex, every repo | **no** (*Ran*) |
| `~/.gemini/GEMINI.md` | Gemini/Antigravity (*unverified* that Antigravity reads it) | **no** (*Ran*) |
| `~/AGENTS.md`, `~/Documents/github/AGENTS.md` | pi and Claude walk parent dirs (pi `configuration.md` §Context files); Codex stops at the repo root | **no** (*Ran*) |
| `~/.agents/skills/paseo*/`, `~/.claude/skills/paseo*/` | every harness's skills list | yes; the two copies are identical (*Ran* `diff -rq`), both Nov 9 18:47, so likely Paseo-installed and replaced on update (*unverified*) | the reference only: `archive_workspace` "removes an owned worktree only after its final active workspace reference is archived" (l.55). No *when* (*Read*) |
| Paseo agent profiles (8) | only an agent that copies a profile into `create_agent` | yes; none has `systemPrompt` or `notes` (*Ran* `list_profiles`) | no |
| pi-paseo-subagent (`subagent_run`) | pi sessions | yes | its `create_agent` call passes no `workspaceId`, `modeId` or profile `systemPrompt` (`index.ts:429-435`, *Read*), so it makes no workspace, and a profile's prompt never reaches the agent. Its README l.75: children are archived with their parent (*Read*) |

Findings that follow from the table:

1. **There is no user-level home for a general rule that pi, Claude and Codex read.** Most top-level sessions here run on pi (`~/.pi/agent/settings.json` uses pi as the default, and 4 of the 8 profiles are pi). The owner's general habits exist only in opencode's file, so pi agents never see them, including the "end with one line saying where the work is" rule.
2. **Profiles can't carry the rule.** `subagent_run` ignores a profile's `systemPrompt`, and `create_agent` callers copy it only if they remember to (the `list_profiles` description, *Read*).
3. **The repo's archive step can't fire.** `scripts/lanes` collects into `PASEO` only paths matching `"$HOME/.paseo/"*` (l.252). The 26 lane workspaces have their `cwd` under `laser-idn-worktrees/`, and every one of those folders is gone (*Ran*: `paseo workspace ls --json --background` lists 231 workspaces, and 26 of the `laser-idn-worktrees` ones have a `cwd` where `os.path.isdir` is false). The tool name in the message, `paseo_archive_workspace`, isn't a callable name either: it's `archive_workspace` over MCP, `mcp__paseo__archive_workspace` in codemode, and `paseo workspace archive <id>` on the CLI.
4. **Nothing says reviewers don't need a workspace.** perf-recording made worktree workspaces for its reviewers (`performance-recording-r1-ui-review`, `-review2`, `-gaps-review`; *Ran* list_workspaces). review-plan's "in the background" doesn't say "in your workspace".
5. **Nothing records which workspaces an agent made.** After a compaction or a handoff, the integrator can't tell its lanes from other workspaces. `create_workspace` takes `metadata`, and `list_workspaces` returns it (tool description, *Read*), but nothing asks for it. `PASEO_AGENT_ID` and `PASEO_WORKSPACE_ID` are in every Paseo agent's env (*Ran* `env`).
6. **Seam (02's angle, named once):** a Paseo plugin's `agent.open.before` hook can `appendSystemPrompt` for every Paseo agent of any provider (paseo-plugin skill l.491-525, *Read*), and `pluginsEnabled` is `true` (*Ran*). It's the only single place that reaches Antigravity, Copilot and any later provider. But it's trusted code to keep up, and it misses agents run outside Paseo. I list it as the fallback.

## 3. Where each rule goes, and why

- **General rule → one canonical file, linked from each harness's user-level path.** Write `~/.agents/AGENTS.md` (`~/.agents/` already holds the shared skills). Move the 4 opencode bullets into it, then symlink `~/.config/opencode/AGENTS.md`, `~/.pi/agent/AGENTS.md`, `~/.claude/CLAUDE.md` and `~/.codex/AGENTS.md` to it. Add `~/.gemini/GEMINI.md` only after checking that Antigravity reads it. One copy, every harness, every repo (all 226 workspaces). Don't edit the paseo skills, which Paseo probably replaces on update. Profile prompts don't reach `subagent_run`.
- **Repo rules → AGENTS.md (one line each), the integrate skill (the steps), and `scripts/lanes` (the exact commands).** An agent follows a printed command more reliably than a prose step, and the script already knows which folders it removed.
- **Agent files → one bullet each.** Lanes and reviewers get the Paseo MCP tools (`daemon.mcp.injectIntoAgents: true` in `~/.paseo/config.json`, *Ran*), so `subagent: deny` doesn't stop them making a workspace.

## Proposed instructions

### (a) User-level: `~/.agents/AGENTS.md`, symlinked from `~/.config/opencode/AGENTS.md`, `~/.pi/agent/AGENTS.md`, `~/.claude/CLAUDE.md` and `~/.codex/AGENTS.md`

Keep the 4 existing opencode bullets, and add this section in their voice:

```markdown
## Paseo workspaces
- Make a Paseo workspace only for an agent that commits on a branch of its own (a lane): one per lane, with `create_workspace` and `metadata: {"createdBy": "<your PASEO_AGENT_ID>", "branch": "<branch>"}`. Write its id where the lane is tracked (the plan, or your reply).
- Reviewers, researchers and planners run in your own workspace: `subagent_run`, or `create_agent` with `workspaceId: <your PASEO_WORKSPACE_ID>`. To read another branch, read its worktree by path.
- When a branch lands or a task ends, archive each workspace and agent you made (`archive_workspace`, `archive_agent` or `subagent_stop terminate`), and name them in that turn's last line. Never pass `force`.
- Never archive a workspace you didn't make (the owner's conversations among them), or one whose folder holds uncommitted or unmerged work, or that has an agent still running.
```

Why there: it's the only spot that pi, Claude, Codex and opencode all read in every repo. The rule is about Paseo, not about this repo.

Also extend the existing last bullet so that it reads: "End a turn that changed git with one line saying where the work is: branch, commit, merged or not, pushed or not, **and the Paseo workspaces and agents you made, still open or archived**."

### (b) Repo-specific

**`AGENTS.md` § Parallel Agents, the "Starting a lane" bullet (l.133), appended:**
> Only a lane gets a paseo workspace of its own, and its id goes in the plan's §10 lanes table; a reviewer runs in your workspace (`subagent_run`).

**`AGENTS.md` § Plans, Branches and Merging, "Merging" (l.124), the last sentence becomes:**
> Then delete the merged branch and its worktree (`scripts/lanes --prune`, below), archive the paseo workspaces and agents made for it (the archive lines `--prune` prints), and delete a done plan (planning guide rule 11).

**`AGENTS.md` "Where it is" (l.126), the end becomes:**
> …the paths of plans you wrote, and any worktree, paseo workspace or agent still open, or archived this turn.

**`AGENTS.md` l.137, the end becomes:**
> …removes its worktree and branch, and prints a `paseo workspace archive <id>` line for each paseo workspace left on a folder it removed or found gone.

**`.agents/skills/integrate/SKILL.md`, Start the lanes, With paseo (l.17), appended:**
> Pass `metadata: {"branch": "<slug>/<lane>", "createdBy": "<your PASEO_AGENT_ID>"}`, and write each workspace id into the plan's §10. A lane's reviewers run in your workspace with `subagent_run`, never in a workspace or worktree of their own.

**`.agents/skills/integrate/SKILL.md`, After, step 2's last sentence becomes:**
> Then run the `paseo workspace archive <id>` lines it prints (or add `--paseo` to the `--yes` run), and archive any lane or reviewer agent you made that is still listed (`archive_agent`, or `subagent_stop terminate`). Never archive with `--force`.

**`.agents/skills/review-plan/SKILL.md` l.22, appended:** "…in parallel, in your own workspace (`subagent_run`): they read the review worktree by path and need no workspace of their own."

**`scripts/lanes` (behaviour, for whoever implements it):**
1. If `${PASEO_CLI:-paseo}` runs, read `workspace ls --json --background` once. Find the stale ones: workspaces whose `cwd` is under `${MAIN%/*}/laser-idn-worktrees/` and whose folder doesn't exist, or whose `cwd` is a worktree this run removed. Skip any with an agent whose status is `running` (`paseo ls --json --background`, matched by cwd), and say why.
2. Without `--prune`: list them under "paseo workspaces on folders that are gone", with id, title and cwd, and count them in "N things are prunable".
3. With `--prune`: print each one as a ready command, `paseo workspace archive <id>   # <cwd> (folder gone)`. With `--prune --yes --paseo`: run those archives after the git deletes (never `--force`), report each one, and set `REFUSED` when one fails.
4. Replace l.252/267 (the `$HOME/.paseo/` match and the `paseo_archive_workspace` name) with the above. Never touch a workspace whose `cwd` exists or is the main checkout: an owner's conversation always sits there, so the folder-gone test is what keeps the owner's own workspaces safe.
5. Document `--paseo` in `usage()`.

### (c) Agent files: one bullet each

**`.opencode/agent/lane.md`**, after the "Work and commit only in your worktree" bullet:
> - Make no paseo workspace, worktree or agent, and archive none: your integrator made your workspace and archives it after the land; a review you need goes in your reply as a request.

**`.opencode/agent/reviewer.md`**, after the "Change no repo file…" bullet:
> - Make no paseo workspace, worktree or agent, and archive none: you run in your caller's workspace and read any other branch's worktree by path.

Why there: these bodies are pasted into briefs for every harness (AGENTS.md l.132), and both roles get the Paseo MCP tools whatever their opencode permissions say.

## Remaining risks

- The symlinks depend on each harness following a symlinked global file. The docs say nothing on this (*unverified*); a copy kept in sync by `~/.agents/sync.sh` is the fallback.
- Antigravity's and Copilot CLI's global instruction paths are *unverified*. If they matter, the Paseo plugin hook (finding 6) covers them.
- The 26 stale workspaces and the 44 `local_checkout` conversations on the main checkout are a one-time cleanup that the owner decides on (02's and 01's angles). The rules above only stop new ones piling up.
