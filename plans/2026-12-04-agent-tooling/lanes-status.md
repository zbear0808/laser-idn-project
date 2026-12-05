# Lanes status: where is my work (T2)

**Status:** Proposed (2026-12-04)   **Last verified against:** 6cc63379
**Depends on:** none   **Supersedes:** none   **Related findings:** ~/oc-history-analysis/FINDINGS.md T2

## Start here
Verdict: **build smaller.** One read-only bash script, `scripts/lanes` (**NEW**, ~90 lines), with a `--prune --yes` that only runs git's non-forcing deletes; one sandbox test for the prune guarantees; two AGENTS.md lines. No per-plan tracking, no paseo or Claude coupling, no plan deletion. The prototype is `~/oc-history-analysis/proto/lanes-status/lanes`, and it was run against this machine's real state. Next is the owner's answers to the open questions at the end, then a tier-1 build.

## 1. Problem and evidence
Re-counted from `user_prompts.md` (human prompts only, paseo notifications and briefs dropped). The FINDINGS figure of "~25+" was too high:
- **10 status questions** in 8 sessions, from 11-21 to 12-04. Examples: "just making sure, is this in master rn?" (ses_ded506bc, 11-25), "Is everything pushed" (ses_ded66f44, 12-01), "So is it all done merged and pushed?" (ses_dcc0dcce, 12-02), "can you just make sure rn that my local and remote are both fully up to date?" (ses_dcc0dcce), "Can you give me the full path to the plans that you made?" (ses_dc59ee2c, 12-03), "Is the fix merged?" (ses_dc59d6c3, 12-04), and "so is this stuff done yet, is it merged, is any agent working on it?" (ses_dc0d00f9, 12-04 13:36). It still happens: three of them came in the last 36 h.
- **5 cleanup requests:** "Delete any old branches or worktrees or plans that have been merged" (ses_dcb1e6b9, 12-02), "delete any completed work trees or plans" (ses_dc16ab86, 12-04), "delete this work tree", and "delete the finished plans" twice.
- **What the answers cost**, counting tool calls from the question to the next user turn. Pure status questions took 0–5 calls: ded506bc 2, ded66f44 1, dc0d00f9 5 (`paseo_list_agents`, `paseo_list_workspaces`, three git calls). Cleanups took more: ses_e091c06b took 4 calls (squash-merged lanes showed as unmerged, so it did a hand content check), ses_dc16ab86 took 6 (plus a scratch `planrefs.sh`), and ses_dcb1e6b9 took 26 (a hand loop over `merge-tree` and `is-ancestor`, a dirty loop over the worktrees, and 7 `paseo_archive_workspace` calls). Roughly 55 calls over 15 days went to rebuilding this view.
- **Risk:** 11 sessions used `git worktree remove --force` or `git branch -D` (mostly `$TMPDIR` scratch trees, plus `dsw-*` in ses_dfe6fe0d). I found no confirmed lost work. ses_dc59d6c3 copied lanes' ignored `debug-output/` into the main checkout before removing them, so ignored files can be real results.
- **Machine today:** 17 worktrees in 3 roots (`~/.local/share/opencode/worktree/2e7f27`, `~/.paseo/worktrees/10kfsslo`, `../laser-idn-worktrees`), 29 local branches (11 of them merged and deletable), 5 remote branches 97–318 days old and unmerged (the owner's old experiments), and `ci-macos-timing` (8 commits, 11 days old, content landed another way).

## 2. Current behaviour
- AGENTS.md:113 requires `git merge --no-ff`. AGENTS.md:122 says "remove them once their branch is merged" but gives no command.
- `.agents/skills/next-plan/plans_check.clj:299` (`unmerged-branches`) already lists the unmerged branches named after each plan, and `:310` (`local-files`) lists untracked plan files. That is a JVM run, scoped to plans; it doesn't cover worktrees.
- Nothing lists worktrees with their dirty, merged, pushed and active state. Each agent rebuilds that with ad-hoc loops.

## 3. How "merged" is detected (measured)
- **Ancestor of `origin/master`** (`%(ahead-behind:origin/master)` from one `git for-each-ref`, 0.04 s for all branches). This covers `--no-ff` merges. Of 33 branch tips that agents deleted in the history, which are still in the object store, 30 are ancestors. Since 11-23, every first-parent commit on master that brings in a lane is a merge.
- **Squash or rebase merges (before 11-23) can't be detected reliably now.** I tried two checks. Tree equality (`git merge-tree --write-tree origin/master <tip>` equals master's tree) matched 0 of the 3 non-ancestor tips: master has moved since, so the merge conflicts. `git cherry` showed 5/5, 13/15 and 1/3 patches as unique, because a squash is not any one lane commit. `ci-macos-timing` is the same case today: 8 unique patches, conflicts, and its content is in master another way. **Decision:** non-ancestors show as `ahead:N` and are never pruned. A person decides (fail closed). No squash heuristic gets shipped.
- **`empty` vs `merged`:** a lane created at master and never committed on is also an ancestor. If its reflog file `.git/logs/refs/heads/<b>` has a single line, it shows as `empty` and is never pruned (the 10 fresh agent-tooling lanes are this case today).

## 4. Prototype and results
`proto/lanes-status/lanes`: one row per local branch (STATE merged/empty/ahead:N, DIRTY, PUSHED, ACTIVE, JVMS, WORKTREE path). An unmerged row also lists its plan folders, each with its absolute path in the worktree and its `**Status:**` word. The output also has a header (local master vs `origin/master`, the main checkout's change count, stashes), the unmerged remote branches, and the prune list with the reason for each worktree it keeps.
- **Time:** 4.7–5.6 s for the full view at load 8–9 on the 8-core M1 (17 worktrees, 29 branches); 1.1 s with a filter (`lanes frame-copying`). `git status` costs ~0.17 s a worktree here, so the statuses run in parallel (2.9 s serially). The bare `for-each-ref` one-liner takes 0.06 s.
- **Replay of the real questions:**

| Question (session) | Answered by one `lanes` call? |
|---|---|
| "is this in master rn?" (ded506bc), "Is the fix merged?" (dc59d6c3) | Yes: the STATE column. For a single sha, `git branch -a --contains` is as good |
| "Is everything pushed" / "local and remote fully up to date" (ded66f44, dcc0dcce) | Yes: the header and the PUSHED column. Committing the work is still the agent's job |
| "is it merged, is any agent working on it?" (dc0d00f9) | Mostly: "frame-copying/* merged; its worktree is clean, touched 18 m ago, 0 JVMs". The ACTIVE time is a proxy, not an agent id (see §8, T3) |
| "full path to the plans you made" (dc59ee2c) | Yes: the plan rows give absolute paths and Status |
| "Check the work trees too, anything missing?" (e091c06b) | Today yes. On 11-21 no: the lanes were squash-merged and would have shown `ahead:N` |
| "Delete old branches or worktrees … merged" (dcb1e6b9, dc16ab86) | Branches, worktrees and remote branches yes. Plans no (planning-guide rule 11, `plan_links.clj`). Paseo workspace records no |

- **ACTIVE signal:** the newest of the branch's last commit, the worktree's index mtime, the mtimes of its dirty files, and the opencode DB's `max(time_updated)` for that directory (one read-only query). Without the DB, 2 of 17 rows changed (frame-copying went from 18 m to 1 h). That one would have become a prune candidate while an agent was still in it. The DB query stays, optional (if the DB or its schema is missing, the script skips it). Claude Code sessions all record the main checkout as their cwd (`~/.claude/projects/` has one entry for this repo), and paseo agents' cwd is the main checkout for all but one. So neither can be joined to a worktree.
- **Prune sandbox** (`proto/lanes-status/sandbox`, 10 cases). It removed only merged-clean and merged-with-only-`test-results/`. It kept merged-dirty, merged-untracked, merged-with-`gate.log`, unmerged, empty and no-worktree-unmerged. git refused the locked worktree (the final script skips locked ones up front). After the run, git's own refusals held: `worktree remove` on a dirty tree gives "contains modified or untracked files", and `branch -d` on an unmerged branch gives "not fully merged".
- On the real state, a dry run lists 11 merged branches with no worktree. It keeps `frame-copying/p2-effects` (active 18 m ago) and `performance-recording/build` (ignored `debug-output/`).

## 5. How `--prune` never deletes unmerged or dirty work
1. Only these commands run: `git worktree remove <wt>` (no `--force`), `git worktree prune`, `git branch -d` (never `-D`), and `git push origin --delete <b>` only for a remote branch that is an ancestor of `origin/master`. The worktree and the branch are re-checked when git runs, so a commit or an edit made after the listing makes git refuse.
2. Candidates must be ancestors of `origin/master` (pushed, so not just local master) and not `empty`. Before each `branch -d`, `merge-base --is-ancestor` is re-run, because `-d` also accepts "merged into its upstream", and that upstream could be the lane's own pushed branch.
3. A worktree is skipped if it has any `git status --porcelain` line, any ignored file outside `.cpcache/ .clj-kondo/.cache/ test-results/ .nrepl-port .lsp/ .DS_Store`, a JVM whose cwd is inside it, ACTIVE within 30 min, a lock, or if it is the main checkout or the caller's cwd.
4. It is a dry run without `--yes`. Status reads use `git --no-optional-locks`, so reading never writes an index. The main checkout is reported, never touched.
5. Plans are never deleted (rule 11 needs `plan_links.clj` pinning first), and paseo workspace records aren't touched: the script prints `paseo_archive_workspace` as the follow-up for `~/.paseo/` paths.

## 6. Critique and bloat check
- **Is a script warranted over one-liners?** For the status questions, mostly no: `git for-each-ref --format='%(refname:short) %(ahead-behind:origin/master) %(worktreepath)' refs/heads` answers merged, ahead and where, in 0.06 s. Agents already answer those in 1–5 calls. The script earns its 90 lines on the cleanups (26 and 6 calls, with hand-written safety logic each time and 11 sessions of `--force` or `-D`) and on the composite "merged, dirty, active, where's the plan" question. Without the prune it would not be worth adding.
- **Cut from the FINDINGS idea:** the paseo agent join (no reliable cwd), squash detection (doesn't work now, see §3), plan Status for merged branches (`plans_check.clj` owns plans), per-lane JSON output, and Babashka (not installed; a JVM-backed clj script would add ~2 s and a slot).
- **Moving parts that can break:** the opencode DB schema (optional, degrades to mtimes) and git ≥ 2.41 for `%(ahead-behind:)` (2.54 here; ubuntu-latest has 2.43+). BSD vs GNU `stat`: read mtimes with `perl -e '…(stat)[9]…'` so the CI test runs on Linux.
- **Will agents use it?** Only if AGENTS.md names it where the questions come up (§7 step 3). The owner can also run it in a terminal.

## 7. Final plan (tier 1)
Files: `scripts/lanes` (**NEW**), `scripts/lanes_test.sh` (**NEW**), `AGENTS.md`, `.github/workflows/build-and-test.yml` (one step).
1. `scripts/lanes [--fetch] [--prune [--yes]] [filter]`: the prototype, plus three things it lacks. It lists detached worktrees as `detached` (never pruned), reads mtimes with perl, and makes the re-check of rule 2 in §5. It reads the optional `<wt>/.lane.env` keys `PLAN`, `AGENT` and `BASE` (§9). If a lane's `BASE` isn't master, the STATE column is still measured against `origin/master`, and the row shows the base.
2. `scripts/lanes_test.sh`: builds the sandbox of §4 in `mktemp -d` (a bare origin and 10 cases), runs `lanes --prune --yes` with `LANES_QUIET_MIN=0`, and asserts the surviving worktrees and branches. Acceptance:
   - merged-clean and merged-with-`test-results/` are gone;
   - dirty, untracked, ignored `*.log`, unmerged, empty, locked, detached, no-worktree-unmerged and the main checkout all survive;
   - a branch given a commit after the listing survives `branch -d`;
   - the output of a plain `lanes` lists every case's state.
   CI runs it as one step in the ubuntu lint job: `bash scripts/lanes_test.sh`.
3. AGENTS.md:
   - Replace the tail of line 122 with: "… and remove them once their branch is merged: `scripts/lanes --prune` (dry run, then `--yes`). It never deletes unmerged or dirty work. Never `worktree remove --force` or `branch -D` a lane."
   - Add a line under Plans, Branches and Merging: "**Where work is:** `scripts/lanes [filter]` lists every branch and worktree: merged into origin/master, dirty, pushed, last activity, JVMs, and its plan paths. Run it before you answer 'is it merged, pushed, still running, where are the plans', and before any cleanup."
4. Acceptance on this machine: `scripts/lanes` in under 6 s at load ≤ 10; `scripts/lanes --prune` lists the 11 merged branches of §4 and keeps the two worktrees with their reasons.

## 8. Alternatives considered
- **AGENTS.md one-liners only:** that handles the 10 status questions (about 1 call each instead of 1–5), but every cleanup would still rebuild the safety logic. I keep the one-liner in mind as the fallback if the owner rejects a script.
- **Extend `plans_check.clj`:** it is a plans tool, it costs a JVM per run, and its owner is the next-plan skill. Mixing in worktree cleanup would blur both.
- **A skill (`.agents/skills/lanes/`):** a skill is only read when it matches. The question comes in a dozen phrasings, and the owner also wants to run the tool himself. A script plus one AGENTS.md line is less.
- **Auto-prune after every merge (a hook):** that deletes things at a moment nobody chose. The integrator (T7) can call `lanes --prune --yes` as its last step instead.

## 9. Interfaces with other topics
- **lane-setup (T3)** owns creating lanes and the per-lane metadata file. `lanes` reads `<wt>/.lane.env` as plain `KEY=VALUE` lines, grepped and never sourced, and never writes it. It uses `PLAN` (the plan path, shown in place of the diff-derived rows), `AGENT` (a paseo agent id or opencode session id, shown so "is an agent working on it" has an exact answer) and `BASE`. If T3 picks another name or format, only `lanes`' reader changes.
- **integrate (T7):** after `merge --no-ff` and push, it runs `scripts/lanes --prune --yes <slug>`.
- **cred-resume (T1):** a resume step that needs a lane's git state can run `scripts/lanes <branch>` (1 s) instead of hand lookups.
- **skills (T11):** owns the AGENTS.md lines for "delete merged branches, worktrees and done plans after a merge". Those lines should name `scripts/lanes --prune` for the branches and worktrees, and planning-guide rule 11 for the plans.
- **machine-load (T6):** if T6 ships a helper that lists the JVMs per directory, `lanes` calls it instead of its own `pgrep` and `lsof` lines.

## 10. Open questions for the owner
1. Should `--prune --yes` also delete remote branches merged into `origin/master` (a push)? ★ Yes: you did it by hand in ses_dcb1e6b9. None exist today.
2. Is `debug-output/` disposable? Today a worktree that has one is kept. ★ Keep it: ses_dc59d6c3 copied one out before removing a worktree.
3. Should the 5 old remote branches and `ci-macos-timing` be deleted? The script only reports them.
