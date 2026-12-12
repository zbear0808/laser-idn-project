# 02 Paseo mechanics: what makes, keeps and removes a workspace

Angle: what Paseo itself offers. Daemon and CLI **0.20.2** (ran `paseo --version`; `daemonVersion` in `~/.paseo/daemon.log`). Sources: `~/.agents/skills/paseo*/SKILL.md`, `paseo --help` and its `workspace`, `project`, `run`, `ls`, `archive`, `schedule create` subcommands (ran), the MCP tool declarations (`describeNamespace('mcp__paseo')`, `describeTool` × 11, ran), `~/.paseo/config.json` (read), public docs `paseo.sh/docs/{workspaces,worktrees,parallel-development,orchestration,mcp,cli,schedules,sdk/*}.md` (fetched), and the daemon's own code, unpacked read-only from `/Applications/Paseo.app/Contents/Resources/app.asar` into `/tmp/paseo-asar` (read; paths below are under `@getpaseo/server/dist/server/server/`). The public docs are a little newer than 0.20.2 (they list `inspect_workspace` and `list_workspaces {query, limit}`, which the local MCP lacks), so where they differ the code wins.

## 1. The finding that explains the sidebar groups

- **`create_workspace {isolation:"local", path:<worktree>}` with no `projectId` makes a new project rooted at the worktree** (read: `session/workspace-provisioning/workspace-provisioning-service.js` `createWorkspaceForDirectory`: no `projectId` → `findOrCreateProjectForDirectory(cwd)` → `projectRegistry.getOrCreateActiveByRoot({rootPath: cwd, displayName: basename(cwd)})`). With a `projectId` it uses that project for any path (`refreshProjectKind` only refreshes `kind`/`projectKey`; it doesn't check that the root matches). `isolation:"worktree"` (Paseo-owned) always goes in the source checkout's project (`resolveSourceProjectForWorktree`).
- **Archiving never archives a project.** `workspace-archive-service.js:278`: "Archiving the last workspace of a project leaves the project record active. The user removes the project explicitly, so we never archive the parent here." `workspace-reconciliation-service.js`: "Projects persist until explicitly removed, even when they currently have zero active workspaces." So `test-pyramid…`, `shrink-review…` and `legacy…` are **empty projects** (0 active workspaces, `archivedAt: null`; read `~/.paseo/projects/projects.json`). That they still show in the sidebar is the owner's report; I found no client code that hides an empty project. 01 found this too: this section adds the code behind it.
- **That same project-per-worktree is also what keeps the 26 dead workspaces alive.** Every 5 minutes the daemon's full rescan (`runOnce`, `DEFAULT_RESCAN_INTERVAL_MS = 5 * 60000`, also run at boot) **auto-archives every active workspace whose directory is missing, but only if its project's root still exists** ("a missing project root means the whole location is unavailable … absence there proves nothing"). For our lanes the project root *is* the pruned worktree, so the guard always holds them back. If a lane workspace belonged to the main project `prj_8d9f2227adf044f3` (root `/Users/zubair/Documents/github/laser-idn-project`, always present), `scripts/lanes --prune` alone would get it archived within 5 minutes. I read this in the code; the daemon logs had no `directory_missing` line to confirm it (ran a grep; no lane belonged to the main project).
- Counts (read `workspaces.json`/`projects.json`, ran `paseo project ls --json`): 67 active projects rooted in `laser-idn-worktrees/`. 63 have no directory left; 26 of those still hold one active workspace each, the 26 orphans. The 4 live ones (`tech-debt-04-p1p2`, `-09-p1`, `-11-p1`, `-13-lint`) were made today by the running tech-debt session, the same way. The 39 Paseo-owned worktrees (`isolation: worktree`, in `~/.paseo/worktrees/`) are all archived, their directories removed, and they left no project behind.

## 2. What makes a workspace

| Action | Result (source) |
|---|---|
| `create_workspace {isolation:"local", path}` | Always a **new** workspace, even if one is already active on that path; a new project too, unless you pass `projectId` (code above). `parentWorkspaceId` = the caller's workspace. |
| `create_workspace {isolation:"worktree", …}` | A new Paseo-owned worktree (by default under `~/.paseo/worktrees/`, or wherever a `worktree.create.before` plugin puts it, e.g. the `worktree-placement` example, "next to the source checkout": docs/worktrees) plus a workspace in the source checkout's project. |
| `create_agent` without `workspaceId`, **agent-scoped** | No workspace: a subagent in the caller's workspace (tool description; docs/mcp "Mental model"). |
| `create_agent` without `workspaceId`, top-level (the app or an outside MCP client) | A new local workspace (tool description; `resolveOrCreateWorkspaceIdForCreateAgent`). |
| A new chat from the app's New workspace screen, or a bare `paseo run` from a human shell | A new local workspace at the project directory, titled by its first prompt (`workspaceAutoName`, docs/workspaces, docs/cli). This is how the 45 `local_checkout` workspaces on the main checkout were made, one per conversation. Whether to start a chat as a tab in an existing workspace is the owner's habit (01, 03). |
| Opening a folder (`open_project`) | Reuses the oldest active workspace at that path, or **unarchives** an archived one there (`findOrCreateWorkspaceForDirectory`: "Opening a directory explicitly recovers an archived workspace"). It makes a new one only if neither exists. |
| `subagent_run` (pi-paseo-subagent) | `create_agent` agent-scoped, no `workspaceId` → the caller's workspace, no workspace or project (read `~/.pi/agent/npm/node_modules/pi-paseo-subagent/index.ts:429`, README). `subagent_stop terminate` = `archive_agent`. |
| Schedules | Each run makes a workspace; `archiveOnFinish` (default **true**) archives it and its agent when the run ends (docs/schedules, tool schema). |

## 3. What archiving does

- **`archive_workspace {workspaceId, force?}`** (read `archiveByScope`, `paseo-tools.js:1283`): stops setup, archives **that workspace's** agents (live and stored) and kills its terminals, then archives the record. It removes the directory only if it is a **Paseo-owned** worktree and no other active workspace uses it (`git worktree remove`; `force` for a dirty one). It never deletes a branch (`git branch -D` runs only to roll back a failed create). Our lane workspaces are `isPaseoOwnedWorktree: false`, so the directory is never touched: archive before or after `scripts/lanes --prune`, either is safe. It doesn't cascade to **child workspaces** (`parentWorkspaceId` is only display data: 5 references, none in archive code) and **doesn't touch the project**. It returns `{archivedAgentIds, removedDirectory, directoryLeftBehind?}`.
- **`archive_agent`**: archives the agent and **cascades to its child agents** (label `paseo.parent-agent-id`; `agent-manager.js` `cascadeArchiveChildren`, "so subagent fleets don't outlive their orchestrator"), wherever they sit. It **never archives a workspace**, so archiving a top-level chat archives its lane agents and leaves their workspaces and projects. `kill_agent` closes the runtime; `cancel_agent` stops the turn.
- **`paseo project delete <projectId>`** (CLI only; no MCP tool): archives that project's active workspaces (their agents and terminals too), then removes the project record. It doesn't touch directories or teardown (read `session.js` `handleProjectRemoveRequest`). It filters by `projectId` only; the lane projects share the main checkout's `projectKey`, but removal never looks at `projectKey`, so deleting a lane project can't touch `prj_8d9f2227adf044f3` (this answers 01's open risk). **Never run it on `prj_8d9f2227adf044f3`:** that would archive all 45 main-checkout workspaces.

## 4. The other levers

- **Unarchive:** no tool or command. Opening the directory again restores an archived workspace, along with the agents archived with it (`ensureWorkspaceRecordUnarchived` → `unarchiveWorkspaceAgents`). Reading or prompting an archived agent resumes it (`get_agent_activity` clears `archivedAt`: pi-paseo-subagent design.md §4). So a stray `get_agent_activity` on an archived lane agent brings it back into the lists: read archived agents with `list_agents {includeArchived}` only.
- **Auto-archive:** (a) the missing-directory rescan (§1), only when the project root exists; (b) `daemon.autoArchiveAfterMerge` (config, default false), which acts only on a forge PR seen open and then merged, so it never applies here (no PRs); (c) SDK `agents.create({autoArchive:true})` archives the agent when it finishes, and its workspace only if the same call created a Paseo-owned worktree (`create-agent-lifecycle-dispatch.js`). It is not in MCP `create_agent`; (d) schedules' `archiveOnFinish`.
- **`background: true`** on `create_workspace`/`create_agent` hides the workspace from the sidebar and default lists but keeps everything (docs/sdk/workspaces). It hides the clutter without removing it, and a lane the owner may want to watch disappears too; the skill says to omit it unless the user asks.
- **Per-project setting:** `paseo.json` `worktree.setup/teardown` runs only for Paseo-owned worktrees. No setting ties a workspace's lifetime to a branch merge without a PR.
- **Reusing one workspace:** several agents per workspace is the intended model ("Workspaces contain sessions", docs/workspaces), but every agent in a workspace runs in its `cwd`. A lane in another directory needs either its own workspace or the hidden `create_agent {relationship:{kind:"subagent"}, workspace:{kind:"current", cwd:<worktree>}}`. That is `COMPAT(nestedCreateAgentPlacement)`, "remove after 2027-01-17" (`paseo-tools.js:1416`), so don't build on it.
- **Heartbeat/schedule cleanup:** possible (a schedule runs a fresh agent with `archiveOnFinish` defaulting true; it could run `paseo project delete`), but a cron agent with archive rights is a big tool for a deterministic job: put the check in `scripts/lanes` instead (seam with 03).
- **A user-level prompt every Paseo agent gets:** `daemon.appendSystemPrompt` in `~/.paseo/config.json` (read `persisted-config.js:280`, `bootstrap.js:288`, `agent-manager.js:5894`; not set today). It reaches every agent the daemon launches, on any provider and in any repo, so it fits a Paseo hygiene rule better than a repo file does. `paseo reload` picks it up for new agents.

## 5. The cheapest pattern for parallel lanes that leaves nothing behind

1. Read-only fan-out: `subagent_run` (no workspace, no project). Archive with `subagent_stop terminate` when done, or leave it: the parent's archive cascades.
2. A lane in `../laser-idn-worktrees/<slug>-<lane>` (made with `git worktree add -b`): `create_workspace {isolation:"local", path:<worktree>, projectId:"prj_8d9f2227adf044f3", title:"<slug>/<lane>"}` → `create_agent {workspaceId, …}`. Look up the main project's id with `paseo project ls --json` (the entry whose `path` is the main checkout) instead of hard-coding it in shared docs. This makes no project, and the 5-minute rescan becomes a backstop: once the worktree is pruned, Paseo archives the workspace by itself.
3. At land: `archive_workspace` each lane workspace (dir untouched), then `scripts/lanes --prune`. Check with `list_workspaces`: no `cwd` under `laser-idn-worktrees/` that no longer exists.
4. Alternative: `isolation:"worktree"` with the `worktree-placement` plugin, so archive removes the directory itself. That's more machinery and duplicates `scripts/lanes`; not worth it.

## 6. Cleanup recipe (for the owner or a session the owner approves; I ran none of it)

```bash
P=/Applications/Paseo.app/Contents/Resources/bin/paseo
# 1. Dry run: lane projects whose root is gone (expect 63; none is the main checkout)
$P project ls --json | python3 -c '
import json,sys,os
for p in json.load(sys.stdin):
    r=p["path"]
    if r.startswith("/Users/zubair/Documents/github/laser-idn-worktrees/") and not os.path.isdir(r):
        print(p["projectId"], r)' > /tmp/dead-lane-projects.txt
wc -l /tmp/dead-lane-projects.txt; grep -c prj_8d9f2227adf044f3 /tmp/dead-lane-projects.txt   # must print 0
# 2. Delete them: this archives the 26 orphan workspaces (and their agents) and removes all 63 empty groups
cut -d' ' -f1 /tmp/dead-lane-projects.txt | xargs -n1 $P project delete
# 3. Check
$P workspace ls --json | python3 -c '
import json,sys,os
print([w["workspaceId"] for w in json.load(sys.stdin) if "laser-idn-worktrees" in w["cwd"] and not os.path.isdir(w["cwd"])])'   # []
```

Stale chats (45 `local_checkout` workspaces on the main checkout): list the candidates and let the owner pick. Archiving one keeps the checkout and archives its agents; opening the folder again does **not** bring back a particular chat, because it picks the oldest active workspace there.

```bash
$P ls -g --json > /tmp/agents.json
$P workspace ls --json | python3 -c '
import json,sys
ag=json.load(open("/tmp/agents.json"))
for w in json.load(sys.stdin):
    if w["cwd"]!="/Users/zubair/Documents/github/laser-idn-project": continue
    a=[x for x in ag if x.get("workspaceId")==w["workspaceId"]]
    busy=any(x["status"] in ("running","initializing") for x in a)
    last=max([x["updatedAt"] for x in a] or ["-"])
    print("BUSY" if busy else "idle", last[:10], w["workspaceId"], w["name"][:60])' | sort -k2
# then, for each id the owner picks (never $PASEO_WORKSPACE_ID or a BUSY one):
$P workspace archive <workspaceId>
```

## 7. Remaining risks

- Version drift: schemas move (the nested placement shape expires 2027-01-17; the public docs already differ from 0.20.2). An instruction should name the tool and its purpose, not an internal shape.
- I didn't create a workspace with `projectId` set to check it; I read it in the code (`createWorkspaceForDirectory`). The first lane made that way should confirm with `paseo project ls` that no new project appeared.
- The rescan backstop depends on the 5-minute timer and on the main checkout existing; an explicit `archive_workspace` stays the rule.
- `project delete` archives every agent in those workspaces. All 26 directories are gone and their lanes landed (01), so nothing live should be lost; still, run the dry run first.

## Proposed instructions

**I1, `.agents/skills/integrate/SKILL.md` line 17 (the "With paseo" lane start).** Why there: it is the one recipe every top-level session follows to start lanes; the bloat comes from its `isolation: local` branch.
> …or `isolation: local`, the `path` of a worktree you made with `git worktree add -b`, **and `projectId` set to the main checkout's project** (`paseo project ls --json`, the entry whose `path` is the main checkout). Without `projectId` Paseo registers the worktree as a project of its own, which outlives the workspace as an empty sidebar group.

**I2, `integrate` § After, item 2.** Why there: the land is when the lane's workspace stops mattering.
> Before `scripts/lanes --prune`, `archive_workspace` every lane workspace from §10 (it never touches a worktree Paseo didn't create). For a lane started without `projectId`, also run `paseo project delete <projectId>`, never on the main checkout's project.

**I3, `scripts/lanes` (`--prune` and the listing, near line 267).** Why there: it runs at every cleanup, in any session, and needs no model to remember. For each removed or missing worktree, find a Paseo project whose `path` is that worktree and an active workspace whose `cwd` is that worktree (`$PASEO_CLI project ls --json`, `workspace ls --json`), and print `paseo workspace archive <wks>` / `paseo project delete <prj>`; whether `--yes` should run them is for the owner to decide.

**I4, `~/.paseo/config.json` `daemon.appendSystemPrompt`** (every Paseo agent, any repo or provider), or `~/.pi/agent/AGENTS.md` if the owner wants it for pi only. Why there: workspace hygiene is a Paseo rule, not a laser-show rule.
> Paseo: for read-only helpers use `subagent_run` or `create_agent` without `workspaceId` (no workspace). If you call `create_workspace`, you own it: pass `projectId` of the repo's main checkout for `isolation: local`, and `archive_workspace` it before your final report once its task is done or its worktree is removed. `archive_agent` never archives a workspace. Never archive the workspace you run in.
