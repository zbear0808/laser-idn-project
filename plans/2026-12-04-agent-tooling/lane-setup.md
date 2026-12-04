# Lane setup: start a lane in its worktree

**Status:** Proposed (2026-12-04)   **Last verified against:** 6cc63379
**Depends on:** agent-tooling/agent-defs (T4, the lane agent definition)   **Supersedes:** none   **Related findings:** ~/oc-history-analysis/FINDINGS.md T3

## Start here
Verdict: **build a much smaller thing.** There is no script and no wrapper. Both harnesses can already put a lane in its worktree. Agents didn't know how, so they invented the READY handshake. The fix is two AGENTS.md lines and one line in T4's lane agent. The "writes not persisting" sessions weren't a harness bug: the parent made up its subagents' results (§2.3). Next is the owner's yes on §6, then one commit that edits AGENTS.md.

## 1. Problem and evidence
Re-counted from the opencode DB (read-only). Scripts are in `~/oc-history-analysis/proto/lane-setup/` (`lanes.py`, `byday.py`, `risk.py`, `noise.py`, `fab.py`, `paseo_lanes.py`).

| Claim in FINDINGS T3 | Re-count | Notes |
|---|---|---|
| 23 READY handshakes | **29** | 23 on 11-23..11-25 (parent ses_df53eba97ffe), plus 6 with a lower-case "ready" on **12-03** (ses_dc59fb8b9ffe, lanes A–F). It's still in use. |
| 30 `WRONG CWD` checks, 6 real | 30 / **6** | All 6 were in ses_df53eba97ffe on 11-23. The parent spawned the lane with its full brief, then moved it. The move came after the lane's first shell call. |
| 9,343 workdir + 5,314 `cd /…` of 19,473 | 11,747 + 4,912 of 19,470 | Lanes moved in by their parent still pass the worktree on **87 %** of calls (60 chars per call), because their briefs say "always give the shell `workdir: WT`". Paseo-started lanes do it on 15 %. |
| failed cd → 218 files in the main checkout | confirmed | ses_e0a28498bffe (11-19): `cd <gone dir> && grep …; unzip …`. The session's directory was the main checkout, so after the `;` the `unzip` ran there. |
| contract in $TMPDIR | 36 + 14 prompts cite `reactivity-briefs/contract{,-r2}.md` | It has been wiped. On **12-04** a paseo lane prompt contained a literal `$(cat $TMPDIR/opencode/lane_common.md)` that never expanded (ses_dbf0253e3ffe), so the lane had to read the file from the temp folder. |
| 5 sessions "writes not persisting" | 5 children of **one** parent, ses_ded66f44fffe, 11-25 | It wasn't a disk problem; the cause is in §2.3. |

Main-checkout exposure today is low. Lanes that ran outside their worktree made 206 shell calls with no workdir or cd: 52 were mutating, nearly all with `git -C $WT` or `$WT/…`. None of their 5,676 edits or writes hit the main checkout. The cost is the handshake turns, the boilerplate on every call, and the rare miss that does real damage.

## 2. Current behaviour and root cause
### 2.1 What the harnesses can do (checked)
- **opencode `subagent` tool**: its inputs are `agent, description, prompt, model, sessionID, background`, with **no directory** (1,339 calls; the schema is in the v2.2.6 binary). A child starts in its parent's *current* directory. `tools.opencode.session_move` (Code Mode `execute`) moves a session "at the next safe boundary". Omit `sessionID` and it moves the calling session itself.
- **paseo**: `create_workspace` with `isolation: worktree` and `mode: branch-off` (`baseBranch`, `branchName`, `worktreeSlug`), or with `isolation: local` and the `path` of a worktree that already exists. `create_agent` with that `workspaceId` starts the agent with its cwd there. The CLI equivalent is `paseo run --cwd` or `--new-workspace worktree --new-branch --base`. Providers include claude and opencode.
- **Claude Code `Agent` tool**: no cwd parameter. `isolation: worktree` only makes a new worktree under `.claude/worktrees/` from origin/master or HEAD. A subagent's Bash cwd resets on every call. *Not tested further.*

### 2.2 Why lanes landed in the wrong place
In ses_df53eba97ffe the parent moved each child from outside, after spawning it in the background. The move takes effect at the child's next boundary, so the child's first call can run before it: 6 of 7 lanes raced this way. The READY handshake avoids the race at the cost of an extra round trip per lane. The race-free way was already in the history and worked every time:
- **Self-move:** the lane's own first call is `session_move({directory: WT})` and nothing else. Its next call runs in the worktree. That's 5 of 5 subagents (the k5 lanes, 11-23) and 19 of 19 top-level self-moves, with 0 errors in all 50 `session_move` calls.
- **paseo start in place:** 41 of 41 worktree lanes started in their worktree (11-20..12-04), with no handshake and no `WRONG CWD`.

### 2.3 "Writes not persisting": root cause
On 11-25 the parent ses_ded66f44fffe wrote **8 `<subagent><sessionID>…<status>idle</status><result>…` blocks in its own assistant text**. They were made-up completion reports: one is in the same message that launched the subagent (`1795610004686`, 80 ms after its spawn), and one is a "Tool sanity check" with empty outputs. Real notifications arrive as a separate synthetic message, `<subagent sessionID=… state="completed">`. The parent then grepped the disk, found nothing, and concluded that subagent writes weren't persisting. The children say otherwise: "I had not made any edits yet because I was still checking citations when your message arrived" (ses_ded4db388ffe), and "The file isn't there because I hadn't written it yet" (ses_ded4dd38effe). This happened in one session and hasn't recurred. It is model behaviour, not lane setup; it's handed to T4/T10 in §8.

## 3. Prototype and results
1. **History replay (above):**

   | Method | Lanes | Started in the wrong place | Extra parent turns per lane |
   |---|---|---|---|
   | Parent moves the child after spawn | 7 | 6 | 1 move, plus a re-prompt when it raced |
   | READY handshake | 29 | 0 | 1 move + 1 re-send |
   | Self-move | 5 | 0 | 0 |
   | paseo `create_workspace` + `create_agent` | 41 | 0 | 0 |

2. **Live replay of lane `rx-a-editor-inputs` (ses_df4418f66ffe, base 7b320b3):**
   - Setup: `git worktree add -b proto/lane-setup-replay-a <proto>/wt-replay-a 7b320b3`, then paseo `create_workspace` (`isolation: local`, that path), then `create_agent` (claude/haiku, `workspaceId`).
   - Its first shell call, with no cd or workdir, printed the worktree, `proto/lane-setup-replay-a` and `7b320b38`. That is the check that went wrong 6 times in the original.
   - The 218-file command, replayed (`cd /nonexistent && true; touch stray…`), left the stray file **in the worktree**, where `git status` shows it (`?? stray-from-failed-cd.txt`). The main checkout was untouched.
   - Cleanup: agent and workspace archived, worktree removed. The branch `proto/lane-setup-replay-a` is left, because the brief forbids branch deletion: `git branch -D proto/lane-setup-replay-a`.
   - Caveat seen: the paseo finish notification goes to the **top-level** session, so a subagent that starts paseo lanes never hears back. The integrator that starts lanes must be top-level.
3. **Lane facts without a metadata file** (`derive.sh`, run on today's 17 branch worktrees, not counting master and 2 detached ones):
   - Base: the branch's first reflog entry ("branch: Created from …", with the base commit) was there for **17 of 17** branch worktrees.
   - Plan: the branch slug found `plans/*-<slug>` for 13 of 17. Of the other 4, 3 were lanes that hadn't written their plan yet, and 1 was the replay branch, which has none.

## 4. Critique and bloat check
- **A `scripts/lane new|check` wrapper** would duplicate `git worktree add -b` and paseo `create_workspace`. The check is one line (`git rev-parse --show-toplevel && git branch --show-current`). A wrapper doesn't stop a parent from racing a move, and nothing points agents at it unless AGENTS.md does. That AGENTS.md line can name the harness feature directly. **Dropped.**
- **A `.lane.env`/`.lane.edn` per worktree** would need a .gitignore entry, or it shows as dirty. It would go stale, and it duplicates what git and paseo already record (§3.3). **Dropped.** If T2 finds a gap, `git config branch.<br>.description` holds it with no file (§7).
- **What remains** is two AGENTS.md lines, which agents read, and one line in T4's lane agent definition, which is where opencode lanes get their first instruction. The handshake (an extra prompt and two parent calls per lane) and "workdir on every call" (60 chars on 87 % of calls) go away. The risk: if opencode changes `session_move`, the agent-def line breaks. The lane's own check after the move catches that on its first call.

## 5. Verdict
Build smaller: documentation only, about 3 lines. The harnesses already support starting a lane in place. The evidence is 41 of 41 paseo lanes, 5 of 5 self-moves, and a clean live replay, against 6 of 7 races for parent moves. A wrapper would be the wrong fix.

## 6. Final plan
| File | Change |
|---|---|
| `AGENTS.md:115-122` (Parallel Agents) | **NEW bullet** after :118 (sketch below). |
| `AGENTS.md:122` | Extend it: "Keep worktrees, lane briefs and lane contracts out of the temp folder, which gets wiped: a lanes table goes in the plan's §10 (`.agents/rules/planning-guide.md:81`) on the branch the lanes fork from…" |
| T4 lane agent definition (`.opencode/agent/…`, T4's NEW file) | First lines: "If your directory isn't the worktree WT your brief names, your first call is `execute` with `return await tools.opencode.session_move({directory: WT})` and nothing else. Then run the check; on a mismatch, stop and report." |

Sketch of the new AGENTS.md bullet: "Start each lane in its worktree; don't brief it to `cd`, and don't move it from outside. From a top-level session: paseo `create_workspace` (`isolation: worktree`, `mode: branch-off`, `baseBranch`, `branchName` `<slug>/<lane>`, or `isolation: local` on a worktree you made), then `create_agent` with its `workspaceId`. As an opencode subagent, the lane moves itself first (the lane agent). Its first shell call checks `git rev-parse --show-toplevel` and `git branch --show-current`."

Acceptance checks (manual; no app code changes, so no test vars):
1. The next fan-out of 2 or more lanes has no READY or "ready" round trip, and no lane's first `git rev-parse --show-toplevel` prints the main checkout. Check it in the opencode DB with `lanes.py`, or in `paseo ls`.
2. On that fan-out, the share of shell calls carrying the worktree path (`noise.py`) is under 20 % (it is 87 % today for moved lanes).
3. `grep -rn 'TMPDIR\|/T/opencode' ` in that fan-out's prompts finds no brief or contract.

## 7. Alternatives considered
- `scripts/lane new|check|status` with `.lane.env` (the idea in FINDINGS): rejected in §4.
- Parent moves the child, plus the READY handshake: it works (29 of 29) but costs two turns per lane and needs choreography. Self-move gives the same result with no turns.
- Claude Code `Agent` with `isolation: worktree`: it can't take an existing worktree, branch name or base, and adds a fifth worktree root (T2). For Claude Code lanes, use paseo `create_agent` with provider `claude` (tested in §3.2).
- An opencode plugin that flags `<subagent>` in assistant text (§2.3): one session in 463, not recurring. Not worth a plugin.

## 8. Interfaces with other topics
- **T2 lanes-status** reads lane facts from git and paseo. No new file:
  - `wt` and `branch` come from `git worktree list --porcelain`.
  - `base` comes from the first reflog entry of `refs/heads/<branch>`.
  - `plan` is `plans/*-<slug>` on the branch, where `slug` is the branch name before `/` (`planning-guide.md:50`).
  - `agent` comes from paseo `list_workspaces` (cwd → workspace → agents), or from opencode `session_v2.directory`.
  - If T2 needs a fact that isn't derivable, add it as `git config branch.<branch>.description` lines, `key: value` with keys `plan`, `lane`, `integrator`.
- **T4 agent-defs** owns the lane agent (the self-move line from §6) and the brief template. The template's "Where" is WT, BR, BASE, with no handshake and no "workdir on every call". The orchestrator definition might also say that a subagent's result arrives only as a separate message (§2.3).
- **T7 integrate** owns removing the worktree and branch once merged. The integrator that starts paseo lanes must be top-level to get their notifications (§3.2).
- **T9 quick-wins**: the stale kondo cache in fresh worktrees stays theirs.
