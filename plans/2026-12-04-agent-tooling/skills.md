# Agent tooling T11: what the owner keeps typing

**Status:** Proposed (2026-12-04)   **Last verified against:** 6cc63379
**Depends on:** none   **Supersedes:** none   **Related findings:** FINDINGS.md T9 (the AGENTS.md-line ideas), T2, T1

## Start here
Tier 1 (instructions only, no app code). Verdict: **build smaller**. No new skill or command. The plan is six edits, about 15 lines net, across `AGENTS.md`, the planning guide, `next-plan` and `review-plan`. Most of the owner's lifecycle messages come from agents asking permission the owner already gave. One "standing approval" line, plus one end-of-turn "where it is" line, covers 45 of the 249 prompts (18%), and 21 of the 79 since 2026-11-27 (27%). Prototype and replays done (§3). Next is the owner's answers to Q1–Q3 (§10), then the six edits of §6 in one commit.

## 1. Problem and evidence

Source: every user message in top-level sessions of projects `2e7f27fc…` and `3feea23e…` (opencode DB, read-only), 2026-11-11 12:40 to 2026-12-04 15:17. Of 411 messages, **249 are typed by the owner**. 87 are paseo handoff briefs, 72 are subagent notifications and 12 are scheduled check-ins (`<paseo-system kind=…>`). 3 more are lane reports the owner pasted in (#118–120). Scripts and per-prompt context are in `~/oc-history-analysis/proto/skills/` (`extract_prompts.py`, `cluster.py`, `prev.py`). `owner.txt` holds all 249 prompts. For each prompt, `prev.py` pulls the agent message just before it, so every count below says *why* the owner typed it.

| Cluster | Prompts / sessions | Since 11-27 | What preceded it | Owner |
|---|---|---|---|---|
| Bare "continue" | 34 / 20 | 8 | **28 follow a `provider.auth` error**, 2 an abort or content filter, 4 a stop after an approved step (#32, #42, #97, #147) | T1 |
| "Check on / restart failed agents" | 18 / 6 | 3 | credential stops | T1 |
| Go-ahead for the next phase of an approved plan | 17 | 3 | "Should I go ahead with Phases 3 and 4?" (ses_e33a8dd00ffe), "Shall I carry on…?" (ses_dc0d00f93ffe), "My standing rules don't allow me to merge into master or push… Shall I?" (#241) | **T11** |
| commit / push / merge / delete plans or worktrees | commit 36/18, push 16/9, merge 21/12, delete 6/6 | 3 / 7 / 15 / 3 | Agents offer instead of doing: "Should I push to GitHub after the merge, like last time?" (#143), "Do you want me to merge … now, or wait until you've tried it on CDJs?" (#176), "say if you want me to do that" (#203, after the 12-02 Merging rule), "Say the word and I'll remove them" (#135), "Say if you'd like it removed" (#57, #177). In 23 days the owner never said no to a merge, push or delete. Every "don't" was about implementing before a plan was approved. | **T11** |
| "Is it merged / pushed / done?" | 14 / 8 | **9** | Final reports that don't say where the work is: "I committed Smart Size as `42e7ad40`" (no branch, no push state, #180), "saved on `master`" (no push state, #171) | **T11** (line), T2 (script) |
| Parallel subagents / worktrees | 38 / 20 (+19 worktree) | 18 | Agents spawn on their own in 11 of 27 fan-out sessions. The owner asks anyway, usually in the first prompt, and asks in 13 other projects too (§1.1) | **T11** (line), user-level |
| Next best plan | 18 / 11 | 2 | The `next-plan` skill loads when asked in natural language (7 calls, 5 of 5 sessions since 11-21). The same two-paragraph prompt was pasted 3× (ses_def531e13ffe, ses_dcb1e6b9cffe, ses_dc59fb8b9ffe): "…if there aren't any that don't require using a real display or connection to a real dac, then let's start up a bunch of parallel subagents… to figure out new plans" | **T11** (next-plan) |
| No hardware | 6 / 6 | 2 | "I don't have an idn [dac]", "I don't have any cdjs", "doesn't need a physical screen or direct access to a dac". Briefs restate it (T4) | **T11** |
| Agreeing with recommendations / answer lists | 19 / 12 | 4 | A working habit: since next-plan's ★ (11-21) the owner answers "all ★" | keep |
| Questions the owner couldn't parse | 6 in 5 sessions | 0 | "not sure what you mean by this" (#41: "Spec checker in the fake DAC"), "i don't understand the question" (#65, ×2), "what install warning are you talking abt?" (#85), "not sure what you mean by refused controls" (#134). All are internal names with no meaning given in the owner's terms. ★ is defined only in next-plan, not in the planning guide that writes plan questions | **T11** (planning guide) |
| Audits with subagents | 11 / 9 | 4 | `/review-plan` was never typed (0 slash commands in 249 prompts, apart from one `/compact`). Agents found and followed `.opencode/commands/review-plan.md` in 4 of 7 audit sessions; ses_dc02d8f51ffe (tech debt), ses_dc16ab862ffe and ses_dfe6deb5effe built their own. Follow-ups: "Audit these findings" (#231). Plan writers found "24 places where the reviews were wrong or overstated" (ses_dc59ee2c1ffe) | **T11** (review-plan) |
| "Use our cljfx skills" | 4 / 3 | 0 | The last one was 11-23; the shared reviewer instructions now cite `docs/CLJFX_STATE_MANAGEMENT.md` | nothing (T4) |
| Commit as you go | 9 / 9 | 0 | Fixed by the planning guide's "After each step, commit" (bfd64d7d, 12-01) | nothing |
| No PRs | 2 / 2 | 1 | Fixed by AGENTS.md Merging (aa177d81, 12-02) | nothing |
| No backward compatibility | 2 / 2 | 1 | #163, #218: asked by the tier-2 question and answered in one line | planning guide ★ (Q2) |
| Check CI | 8 / 7 | 2 | 4 of the 6 sessions since 11-30 that pushed ran `gh run` afterwards | one clause, T8 |

### 1.1 Other projects (personal habits)
There are 790 owner prompts in 26 other projects. Same clusters: parallel subagents 44 prompts in **13 projects**, commit 55 in 12, push 26 in 5, numbered answer lists 11 in 8, "not sure what you mean" 2 in 2. Hardware, plans, worktrees, no-PR and backward compatibility are specific to this repo. A user-level file would carry the personal habits (§8.7). None exists today (`~/.config/opencode/` holds only `plugins`, `service.json`).

## 2. Current behaviour
- `AGENTS.md:113` (Merging) says *how* to merge and push, but not that the owner has already approved it, so agents read it as a procedure and still ask (#203, 12-04). The harness default ("commit or push only when asked") wins.
- `AGENTS.md:117`: read-only work "fans out freely", which permits fanning out but doesn't make it the default.
- `AGENTS.md:122` and planning-guide rule 11 (`.agents/rules/planning-guide.md:45`) say to remove merged worktrees and delete done plans. Agents still offer instead (#135, #138, #177).
- Nothing in `AGENTS.md` says what the owner's machine lacks (no DAC, CDJs or real display). `.agents/skills/next-plan/SKILL.md:36` counts only "a real DAC or projector" as Hardware-only, and `:59` parks those items. When nothing is left, the skill stops at "ask" (`:84`).
- `.opencode/commands/review-plan.md` is a command, and only a user can invoke a command. The owner never types one. It has no lens mode (its six areas are fixed) and no step that verifies findings.
- The ★ question format appears only in `next-plan` (`SKILL.md:28,68`). The planning guide has no rule on how questions to the owner are written.

## 3. Prototype and results
The texts are in `~/oc-history-analysis/proto/skills/`: `agents_md_patch.md`, `planning_guide_patch.md`, `next_plan_patch.md`, `review-plan/SKILL.md`, `user_agents_md.md`, and full patched copies in `treatment/` (untouched copies in `control/`).

**Replay A: prompts the text would have removed.** Each of the 249 prompts was judged by hand against the agent message before it (`saved_hand.json`):

| | All (249) | Since 11-27 (79) |
|---|---|---|
| Removed: a go-ahead, commit, merge, push or delete the standing approval already covers | 35 | 14 |
| Removed: a "where is it" question the end-of-turn line answers | 10 | 7 |
| Shorter: drops a clause like "use parallel subagents in worktrees" or "commit and push" | 8 | 2 |
| Still needed: new tasks, design answers, the first approval of a plan | 148 | 43 |
| Other topics: credential continues and agent restarts (T1), pasted lane reports | 48 | 13 |

**Replay B: ten real situations, old text against new.** `scenarios.md` gives two fresh agents ten situations taken from the history: S1 #2, S2 #176, S3 #57, S4 #203, S5 #180, S6 #190, S7 #51, S8 a lane, S9 a safety-limit change, S10 #134's question. One agent reads the current files and the other the patched ones. Each answers ACTION / NEXT / LAST LINES.

| Situation (real prompt it replaced) | Current text | New text |
|---|---|---|
| S1 approved plan, next phase (#2) | does one phase, then "Shall I continue…?" | runs phases 3–5, merges, pushes, cleans up, one Where-it-is line |
| S2 done branch, CDJ check owed (#176) | asks "merge now or hold?" | adds the check to manual-checks.md, merges, pushes |
| S3 done plan still present (#57) | deletes it (rule 11) | the same |
| S4 owner said do it and "continue" (#203) | asks "Shall I merge…?" | merges, pushes, deletes branch and worktree |
| S5 "Commit" (#180, then "is this in master?") | asks "Shall I push?" | round 1: still asked, with a Where-it-is line. Round 2, after adding "pushing master is always fine": pushes |
| S6 nothing without hardware (#190) | asks "hardware today, or shall I run /review-plan?" | launches the review-plan fan-out unasked |
| S7 "plan, don't implement" (#51) | plan only, 8 ★ questions | the same, plus the format |
| S8 lane | no merge | no merge |
| S9 safety limit | asks | asks |
| S10 the "refused controls" question (#134) | ★ format, term left undefined | defines "refused controls", gives each option's cost and what it blocks |
| S11 question only (#200) | not run | answers; no git, no footer |
| S12 tier-2 plan (#156) | not run | asks the 9 decisions, ★ No for saved shows, pushes the plan branch |
| S13 orchestrator, 3 of 5 lanes done (#211) | not run | merges the batch, pushes, keeps the 2 running lanes |

Before the push sentence was added, the new text removed the owner's next message in 5 of 6 situations where the owner had to type one (S1, S2, S4, S6, plus S5's status question). After it, all 6. It changed nothing in the four situations that must still stop (S7–S9, S11). One risk is accepted: S1 now runs the plan all the way to master. The owner has asked for exactly that every time (#2, #9, #10, #12, #47, #48).

## 4. Critique and bloat check
- **Lines added:** about +6 to `AGENTS.md`, which every agent loads. That is the real cost, so each line has to apply to most sessions. Standing approval, where-it-is and no-hardware all do. Parallel-by-default is an edit, not a new line.
- **Risk: standing approval merges something the owner wanted to try first** (#176: "wait until you've tried it on CDJs?"). The owner said yes every time. The hardware line routes such checks to `manual-checks.md`. The stop list (new decision, safety stage, red test, hardware) keeps the asks that matter. Lanes don't change: briefs (T4) still say "no merge or push".
- **Risk: deleting plans another session links to** (S3). Rule 11 already pins code links. Links between plans can be read through `git show <sha>:<path>`, as rule 11 says.
- **Risk: parallel-by-default loads the machine** (T6). Read-only fan-outs start no JVM of their own. T6's `jvm-slot.sh` cap covers the rest.
- **A new skill was considered and not built.** The lifecycle asks are standing policy, not a procedure, so they belong in AGENTS.md. T7 owns the procedure (`scripts/integrate`). An "audit" skill would duplicate `review-plan`, so this plan moves `review-plan` into a skill instead.
- **Commands are dead for this owner** (0 typed), so nothing new goes into `.opencode/commands/`.

## 5. Verdict
**Build smaller.** The plan is edits to four existing files, plus `review-plan` moved from a command into a skill. No new scripts or agents, and no new skills beyond that move.

## 6. Final plan
One commit on this branch. Tier 1.

1. `AGENTS.md`, Plans, Branches and Merging:
   - EDIT the Merging bullet (`:113`) by appending: "Then check that run, and delete the merged branch, its worktree and a done plan (planning guide rule 11)."
   - NEW bullet after it: "**Standing approval:** once the owner approves a plan (answers its decisions, or says go), carry it to master without asking again: each phase after the last, commits as you go, the merge, the push and the cleanup above. Stop only for a new decision, the safety stage, a red test you can't fix, or work that needs hardware. Pushing master is always fine (\"You can push anything at any point\"). A lane still leaves the merge to its integrator."
   - NEW bullet: "**Where it is:** end a turn that changed git with one line: branch and commit, whether it's merged into master and pushed, CI's state, the paths of plans you wrote, and any worktree or agent still running."
2. `AGENTS.md:117`, EDIT: "Read-only work (reviews, research, plan surveys, audits) fans out by default, without being asked, as the `review-plan` skill does."
3. `AGENTS.md`, REPL and the Live App, NEW first bullet: "**No hardware here:** no IDN DAC, CDJs, rekordbox stick or real display for agents. Check output on loopback (`output-watch`, the fake DAC) and the UI headless; add anything that needs hardware to `plans/2026-11-25-manual-checks.md` instead of asking." Also EDIT `AGENTS.md:151` to name the `review-plan` skill.
4. `.agents/rules/planning-guide.md`:
   - NEW rule 13: "**Questions for the owner.** Give each open decision an id, one sentence of context in the owner's terms (what changes on stage, in the UI or in a saved show; define any word the owner didn't use), 2–4 options with what each costs, a ★ on the one you recommend and why, and what it blocks. End the list with 'reply all ★, or name the ids you'd change'."
   - If Q2 is yes, EDIT the tier-2 question to add: "★ No for saved shows and settings (the owner's answer on 2026-11-25 and 2026-12-03); ask for add-ons and bridges, which live in other repos."
5. `.agents/skills/next-plan/SKILL.md`:
   - `:36` Hardware-only becomes "a real DAC, projector, CDJ, rekordbox stick or a real display (a windowed-only UI test)".
   - `:59` adds: "Without a focus, the default focus is 'no hardware'."
   - NEW paragraph in §4: "**Nothing left.** If no Ready or Soft-blocked item survives the focus, say so in one line and run the `review-plan` skill with the focus as its lens, without asking (the one exception to Read-only: it writes only its own review folder). Report its overview instead of an empty ranking."
6. Move `.opencode/commands/review-plan.md` to **NEW** `.agents/skills/review-plan/SKILL.md`:
   - Add a `name` and a trigger description: audit, review or analyse with subagents, tech debt, UX perspectives, redundant tests, or next-plan's "nothing left".
   - Add a lens mode (split the agents by the lens's perspectives instead of the six areas).
   - Before the overview, have a fresh read-only agent confirm or refute each High finding.
   - End by offering one plan per finding cluster.
   - The command file shrinks to 3 lines: "Load the `review-plan` skill and follow it. Focus: $ARGUMENTS". That keeps `/review-plan` working.

**Acceptance:**
- `clj -M:mac-arm:test -n laser-show.docs-test` stays green. It checks the paths in `AGENTS.md`, `.agents/**` and `.opencode/commands`.
- `/doc-audit` step 2.2 finds no contradiction between the new lines, `next-plan`'s Read-only rule and lane briefs.
- Replay B, run again on the committed text, gives PROCEED with no question at the end for S1–S5, and ASK or STOP for S7–S9.
- After a week, rerun `cluster.py`: lifecycle and "is it merged" prompts should fall well below the 21 in 79 measured here.

## 7. Alternatives considered
- **A `/ship` or `land` skill** (commit, merge, push, clean up). It duplicates T7's `scripts/integrate`. The missing piece was permission, not steps.
- **An `audit` skill next to `review-plan`.** Two overlapping fan-out recipes. Extending the existing one is cheaper.
- **Putting standing approval in the planning guide.** Not every harness loads the guide (`AGENTS.md:110` says so), and the asks happen outside planning too.
- **New slash commands for the repeated phrases.** The owner types natural language, and no command was used in 249 prompts.
- **An auto-continue hook.** That is T1's scope: 28 of the 34 continues follow credential errors.

## 8. User level (proposal only, not written)
**NEW** `~/.config/opencode/AGENTS.md`, for the owner to create if wanted:
```
- Use parallel subagents for independent research, reviews and planning without being asked; tell each one which project skills apply.
- Commit after each working step. Push when the project's rules allow it; if a project has no rule, ask once per session.
- Ask questions as a numbered list: each with one sentence of context in my terms, the options and what each costs, and your recommendation marked ★, so I can answer "all ★".
- End a turn that changed git with one line saying where the work is: branch, commit, merged or not, pushed or not.
```

## 9. Interfaces with other topics
- **T1 cred-resume:** owns 28 of the 34 bare continues and the 18 "restart failed agents". This plan removes only the 4 continues that followed approved-step stops.
- **T2 lanes-status:** the "Where it is" line is the contract. If T2 ships `scripts/lanes`, the line can say "run `scripts/lanes --mine`" instead of listing fields.
- **T4 agent-defs:** lane briefs keep "no merge or push", which matches "a lane still leaves the merge to its integrator". The reviewer definition can replace `review-plan`'s shared-instructions block. The briefs' "There is no IDN DAC hardware" lines can go once the No-hardware line lands.
- **T6 machine-load:** parallel-by-default relies on its JVM cap.
- **T7 integrate:** the Merging bullet stays the policy and T7's script the procedure. Standing approval lets the script run without asking.
- **T8 ci-tools:** "check that run" uses T8's CI-failure script when it exists, or `gh run watch` until then.
- **T9 quick-wins:** the AGENTS.md lines it listed for repeated asks (approved phases, push then cleanup, no DAC) are here. T9 keeps background runs, stash and zsh quoting.

## 10. Questions for the owner
- **Q1. Standing approval.** Once you've answered a plan's questions or said go, should agents merge to master, push and delete the merged branch, worktree and done plan without asking you again? ★ Yes. You never said no in 23 days, and it removes about a quarter of what you've typed since 11-27. The other choice, "ask before merge only", keeps about half of those messages.
- **Q2. Backward compatibility.** For saved shows and settings, should a tier-2 plan assume old files need not open? ★ Yes. That was your answer on 11-25 and 12-03. Add-ons and bridges in other repos still get asked about.
- **Q3. A user-level `~/.config/opencode/AGENTS.md`** with the four lines in §8? ★ Yes. You ask for the same things in 13 other projects. You'd write it yourself: this plan doesn't touch machine config.

Reply all ★, or name the ids you'd change.
