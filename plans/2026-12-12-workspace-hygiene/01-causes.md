# 01 Causes: why laser-idn workspaces pile up

Researcher 01 (causes), 2026-12-12. Read-only. **Read** = I read code, docs, logs or data; **ran** = I ran a command or tool.
Sources: `~/.paseo/projects/workspaces.json` and `projects.json` (read); `~/.paseo/agents/**` (read); pi sessions `~/.pi/agent/sessions/--…-laser-idn-project--/*.jsonl` and Claude Code logs `~/.claude/projects/-…-laser-idn-project/*.jsonl` (read, parsed for `create_workspace` / `archive_workspace` / `archive_agent` calls); `list_workspaces` and `paseo project ls --json` (ran); repo at `workspace-hygiene/review` (read). The opencode DB in `~/.local/share/opencode` has no sessions left and the daemon logs start 2026-12-11, so the archives before 12-07 can't be attributed.

## 1. Every laser-idn workspace, by group

`workspaces.json` holds 131 laser-idn workspaces ever made (read): 71 live when I started, 75 by the end (the 4 new ones are this session's `tech-debt-*` lanes), and 60 archived.

| Group | Live | Archived | Made by (session, how) | Archived by |
|---|---|---|---|---|
| Main checkout, `local_checkout` | 45 | 23 | **The owner**: one per new chat (see §3) | Not attributable: 17 at 12-04 23:15 in one batch, the rest 11-13 to 12-07 |
| `consolidation/*` (7), `consolidation2/*` (6), `gate-policy/docs`, `learn-menus/*` (2), `punch-overrun/fix`, `controls-wording/fix` | **18** | 0 | pi session `01a25472` (workspace `wks_e0bdbbfa…`, "Find consolidation opportunities", 12-08): `create_workspace {isolation:"local", path:<worktree>}` ×18 (read) | Nobody. It called `archive_agent` 6 times, `archive_workspace` never (read) |
| `performance-recording-*` (2 lanes, 3 review worktrees) | **5** | 0 | Claude Code session `3030bfc0` (agent `c56aca8a`, in `wks_dbd5b0…`, 12-05): `create_workspace {isolation:"local", path}` ×5 (read) | Nobody. Its 8 agents aren't archived either (read) |
| `timeline-ui/*` | **3** | 0 | pi session `01a259f9` (`wks_663eb8…`, 12-09): `create_workspace {isolation:"local", path}` (read) | Nobody. It archived 3 agents (read) |
| `tech-debt-*` | 4 | 0 | pi session `01a259f0` (`wks_e92e…`, this one, 12-12): directories exist | Not yet: it says it will archive them after the land |
| `repo-deslop/*` (8), `alias-drift/sweep` | 0 | 9 | Claude Code `c60d3615` ("Plan to deslop the whole repo") | Same session, 12-08 07:04, `archive_workspace` ×9 (read) |
| `test-pyramid*` (review 2, lanes 7, followups 6) | 0 | 15 | pi `01a2576e` (`wks_86279c…`, 12-08/09) | Same session, without being asked ("I'll archive the finished agents and their workspaces", 01:13) (read) |
| `shrink-review/*` | 0 | 5 | pi `01a259f2` (`wks_cfffe8…`) | Same session, 12-11 22:05 / 23:46 (read) |
| `legacy-removal/*` | 0 | 6 | pi `01a259f0` (this session) | Same session, 12-11 22:57 (read) |
| `param-automation/p1`, `p2` | 0 | 2 | pi `01a2676e` (`wks_4e444e…`) | Same session (read) |
| `~/.paseo/worktrees/10kfsslo/*` (Paseo-owned, 11-20 to 12-04) | 0 | 39 | opencode/claude sessions with `isolation: worktree` | Not attributable, except `frame-copying` (Claude `dd3d4d9d`) |

All 26 live lane workspaces point at directories that no longer exist, and none of their branches exists locally or on origin: all were merged, and `git branch -a` lists none of them (ran). So archiving them loses nothing.

**The `test-pyramid…`, `shrink-review…` and `legacy…` groups are Paseo projects, not workspaces.** Each `create_workspace {isolation:"local", path:<laser-idn-worktrees/x>}` registered a new git **project** with `rootPath` set to that worktree, `displayName` set to the folder name, and the same `projectKey` (`remote:github.com/zbear0808/laser-idn-project`) as the main checkout (read). All 63 such projects in `projects.json`, 67 in `paseo project ls` by now, have `archivedAt: null`, including the ones whose workspaces were all archived (read, ran). The earlier Paseo-owned worktrees (`isolation: worktree`) went into the main project `prj_8d9f…` and left no project behind (read). The MCP has no project tool (ran `describeNamespace`). The CLI has `paseo project delete <id>`, which per `~/.agents/skills/paseo/SKILL.md:41` "archives its active workspaces and removes the project … without deleting the project directory" (read). Whether the sidebar draws an empty project as a group is for 02 to confirm.

## 2. Causes, ranked by how many workspaces each explains

1. **Each owner chat makes a workspace, and finished chats stay (45 live, 64 % of the 70).** See §3.
2. **Lane workspaces: the agents get archived and the workspace never does (26 live: 18 + 5 + 3).** The sessions that made them landed the work, ran `scripts/lanes --prune --yes <slug>` (consolidation at 12-08 20:55, 12-09 07:02; timeline-ui at 12-11 22:34; read), and some called `archive_agent`. No assistant text in the consolidation or timeline-ui sessions even mentions a workspace (read). `archive_agent` leaves the workspace: 21 archived agents still sit in the 26 live lane workspaces (read). Why nothing prompted them:
   - `scripts/lanes:252` adds a removed worktree to `PASEO` only when its path is under `$HOME/.paseo/`, and line 267 only **prints** `paseo still lists <w>: archive it (paseo_archive_workspace)` for those (read). Every lane since 12-05 lives in `laser-idn-worktrees/`, so `--prune` names none of them and archives nothing.
   - `integrate` step 2 (`SKILL.md:78`) says "Archive the paseo workspaces **it names**" (read), and it names none. Starting lanes (`SKILL.md:17`) offers `isolation: local` with a path, but no step keeps the `workspaceId` for later.
   - This began when commits `c8e1814c`/`1c9cce38` (12-04) moved lanes to `../laser-idn-worktrees/` (read, git log). Before that, Paseo-owned worktrees were removed by `archive_workspace` itself (paseo SKILL.md:55), so archiving *was* the cleanup. Since then, git cleanup and Paseo cleanup are two steps, and only the git step is scripted.
   - Archiving happens only when an agent decides on its own: test-pyramid, shrink-review, legacy and param-automation did; consolidation, timeline-ui and performance-recording didn't. No owner prompt asked for it in any of these sessions (read).
3. **One project per lane, never archived (63 → 67 projects; this explains the named groups).** It comes from the `isolation: local` + `path` path in cause 2. Even a correct `archive_workspace` leaves the project (test-pyramid and the others).
4. **Worktrees removed by another session (9 of the 26).** The owner's chat "can we cleanup any finished plans and worktrees?" (`wks_a1b136…`, pi `01a259f0-830c`, 12-09 08:35) ran `scripts/lanes --prune --yes` and `git branch -d` on consolidation2, gate-policy and learn-menus (read). It wasn't their creator, wasn't told about Paseo, and lanes named nothing. So directories vanished while the workspaces stayed. This isn't a separate count, but it's why "the directory is gone" isn't a signal anyone acts on.
5. **Workspaces made just for reviewers (3 of the 26: `performance-recording-*-review*`).** In the Claude Code session of 12-05, the reviewers got their own worktree and workspace. Today's `subagent_run` runs in the caller's workspace (brief), so this cause has stopped. At the seam: `subagent_run` agents pile up as unarchived agents inside the caller's workspace instead (32 in `wks_e0bdbbfa`, 20 in `wks_cfffe8`; read).

## 3. Main-checkout workspaces: the owner's own doing

- All 68 `local_checkout` workspaces on the main checkout were each created 0.03–4.5 s (median 0.07 s) before their first agent (read). Each of the 45 live ones has exactly one top-level agent with no `paseo.parent-agent-id` label and a `lastUserMessageAt` (read). Lane and subagent agents carry that label (read). So **no agent made any of them**: each is a new chat the owner started in the app, titled by its first prompt. Paseo making a workspace per chat is 02's topic.
- Their top agents' `lastStatus` is 36 `closed`, 8 `idle` and 1 `running`. Their last activity runs from 11-12 to 12-12, with 14 last active on 12-04 (read). The 23 archived earlier went in batches (12-04 23:15: 17 at once). No agent log has those archive calls, so they were most likely the owner in the app (unverified).
- An agent can't archive its own chat's workspace mid-turn without archiving itself, so this group needs the owner's habit or an owner-run sweep, not an agent rule (see P5).

## 4. Remaining risks

- Archiving the 26 lane workspaces doesn't remove their 26+ projects. Whether `paseo project delete` on a lane project could touch the main project (they share a `projectKey`) is unverified: 02 should check it before anyone runs it.
- The 4 live `tech-debt-*` lanes repeat cause 3 even if they're archived as promised.
- I couldn't attribute the archives before 12-07 (opencode history is gone, and the daemon logs start 12-11).

## Proposed instructions

**P1: `.agents/skills/integrate/SKILL.md`, § Start the lanes, after line 17.** Why there: the skill is what makes lane workspaces, so it should keep their ids.
> Record each lane's `workspaceId` (what `create_workspace` returned) in the plan's §10 lanes table. Whoever creates a paseo workspace archives it.

**P2: same skill, § After, replace step 2's last sentence.** Why: the current sentence points at lanes output that never names a `laser-idn-worktrees/` lane.
> Then, for every lane worktree removed (by you or earlier), `archive_workspace` its `workspaceId` from §10, and remove its project with `paseo project delete <projectId>` (`paseo project ls --json`, match `path`). `archive_agent` alone leaves the workspace in the sidebar. Check that `list_workspaces` shows no workspace whose `cwd` is under `laser-idn-worktrees/` and no longer exists.

**P3: `scripts/lanes`, lines 252 and 267.** Why: the script is the one step every cleanup runs, including an owner-asked cleanup in another session (cause 4). Flag every removed worktree, not just `~/.paseo/` ones. When `$PASEO_CLI`/`paseo` is available, look up the workspace and project by `cwd`/`path` and print the exact commands: `paseo still lists <path>: archive_workspace <wks_id>; paseo project delete <prj_id>`. Also list, in the plain listing, live paseo workspaces whose `cwd` is missing. (Running the archive from `--yes` is an option for the owner to decide.)

**P4: `AGENTS.md` § Parallel Agents, one line after "Starting a lane".** Why: every agent loads it, including one that cleans worktrees it didn't make.
> **Paseo workspaces:** a session that calls `create_workspace` archives each one once its branch lands or its task ends, together with its project (`integrate` § After); removing a worktree doesn't remove its workspace, and archiving agents doesn't either. A cleanup of worktrees you didn't make also archives their workspaces.

**P5: user-level `~/.agents/AGENTS.md` (or `~/.pi/agent/AGENTS.md` and `~/.claude/CLAUDE.md`: whichever every harness loads; 03 to pick).** Why: the same habit applies in every repo the owner uses Paseo with (226 workspaces overall).
> When you create a Paseo workspace (`create_workspace`), you own it: before your final report on that work, `archive_workspace` it once its worktree is removed or its task is done, and delete a project Paseo registered just for that worktree. `archive_agent` does not archive a workspace. Never archive the workspace you are running in. Prefer `subagent_run` (no workspace) for read-only helpers.

**P6 (owner habit, not an agent rule):** archive a chat from the sidebar when it's done, or run a periodic sweep that lists `local_checkout` workspaces whose agents are all `closed` for more than N days and archives the ones the owner ticks. This is the only lever on the biggest group (45).
