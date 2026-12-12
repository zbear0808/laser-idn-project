# Brief: Paseo workspace bloat (2026-12-12)

Shared context for three read-only researchers. The owner sees too many Paseo workspaces in the app's sidebar: groups named `test-pyramid…`, `consolidation…`, `timeline-ui…`, `shrink-review…`, `legacy…` and more. The owner wants to know why they pile up, and wants general agent instructions that prevent the bloat, and/or make agents delete a workspace when they're done with its worktree or task.

## Where

- Repo: `/Users/zubair/Documents/github/laser-idn-project` (main checkout: read only; never edit or switch it). Worktrees live in `/Users/zubair/Documents/github/laser-idn-worktrees/`.
- Your report goes in `/Users/zubair/Documents/github/laser-idn-worktrees/workspace-hygiene/plans/2026-12-12-workspace-hygiene/` (branch `workspace-hygiene/review`). Your brief names the file.
- Paseo's home is `~/.paseo` (`config.json`, `agents/`, `creations/`, daemon logs). The Paseo skills are in `~/.agents/skills/paseo*/`. The app's CLI is `/Applications/Paseo.app/Contents/Resources/bin/paseo` (`$PASEO_CLI`). The Paseo MCP tools are available in codemode as `tools.mcp__paseo__*` (`list_workspaces`, `list_agents`, `archive_workspace`, …): use only the read ones (`list_*`, `get_*`, `inspect_*`).

## What we know (2026-12-12)

- `list_workspaces` shows 226 workspaces, 70 of them for this repo:
  - 44 are `local_checkout` workspaces on the main checkout, one per conversation. Each is titled by its first prompt.
  - 26 are `worktree` workspaces in `laser-idn-worktrees/`, each with a `parentWorkspaceId`. Most of their directories **no longer exist**: the branch was merged and `scripts/lanes --prune` removed the worktree, but the workspace stayed. Their parents are three top-level sessions: performance-recording, consolidation (which made 18), and timeline-ui.
  - `test-pyramid…`, `shrink-review…` and `legacy…` don't appear in `list_workspaces` today. Find out whether they were archived, are hidden, are listed elsewhere (agents? projects? the sidebar's own grouping?), or come from something else.
- This session (`PASEO_WORKSPACE_ID=wks_e92e1b8294d2f4ca`) made `legacy-removal` workspaces with `create_workspace {isolation: "local", path: <worktree>}` for its lanes, and archived them after the land. `subagent_run` (the `reviewer` agents) runs in the caller's workspace and makes none.
- The repo's `integrate` skill (`.agents/skills/integrate/SKILL.md`) tells a top-level session to start lanes with `create_workspace` (`isolation: worktree`, or `local` with a path), then "Archive the paseo workspaces it names" after `scripts/lanes --prune`. `scripts/lanes:267` prints "paseo still lists <w>: archive it".

## Rules

- Read-only. Don't archive, delete, create or rename any workspace, agent or worktree. Don't edit any repo file except your report. Don't commit. Scratch files go in `/tmp`.
- Say for each claim whether you **read** it (code, docs, logs, data) or **ran** something.
- Keep the report under about 200 lines. End it with **Proposed instructions**: exact text, each with where it goes (a repo file such as AGENTS.md, a skill, `scripts/lanes`; or a user-level file every agent reads, such as `~/.agents/…`, `~/.pi/agent/…`, `~/.claude/…`, a Paseo setting or a Paseo agent profile's system prompt), and why there.

Reply in under 3,500 characters: the causes you found, with evidence; your proposed instructions, short form; and the report path.
