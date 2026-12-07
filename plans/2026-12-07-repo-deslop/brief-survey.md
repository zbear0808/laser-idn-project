# Repo deslop: survey brief (shared by the six area reviewers)

**Worktree:** `/Users/zubair/Documents/github/laser-idn-worktrees/repo-deslop-plan`, branch `repo-deslop/plan`, based on origin/master `39169412`. Read only; write only your report.

**Goal.** The `deslop` skill (`.agents/skills/deslop/SKILL.md`) cleans one branch's diff. The owner wants the same pass over the **whole tree**. This survey tells the plan how big each category is per area, which sites are real slop and which the repo requires (the skill's **Keep** list, and `quality-review`'s don't-flag list), and where a copy hides a bug. Read both skills first.

**Already done or owned elsewhere. Don't report these:**
- `;` comments, private docstrings, `(comment …)` blocks: done on master (`laser-show.comments-test` enforces them).
- kondo `:unused-binding` (55 sites): owned by `plans/2026-12-07-survey-followups.md` Q2. Report only dead private fns, unused requires and unused arguments kondo doesn't catch.
- Alias renames: `plans/2026-12-07-alias-drift.md`.
- Splitting files over 1,000 lines, `recording.clj`'s `boundary`, the loop-rule copy, chain paths: survey-followups items 1–4. Tech-debt items: `plans/2026-12-04-tech-debt/` (grep it for your files before you report a structural item).
- The safety stage (AGENTS.md § Safety Stage) and the outside oracles: report what you'd change there, marked **SAFETY** or **ORACLE**; the plan will put them to the owner.

**Categories** (the skill's Remove list, numbered as there): 2 public docstrings that restate the name or speak of a fix-for-now; 3 `or` defaults (`(or x literal)` and `:or {}`); 4 literals for named values; 5 dead code kondo misses; 6 nesting six or more deep, or `(if a (if b …))`; 7 copies (same check, refusal or reader in 2+ places); 8 hand-made finite checks (`Double/isFinite`, `isNaN`, `number?`/`pos?` on a file or device value); 9 pass-throughs; 10 test slop (`(is true)`, assertions that restate setup, a sleep where `ui/wait-for!` or a latch belongs, private helpers copied between test namespaces).

**For each `or` default, classify it:**
- **SLOP-REQUIRE:** every caller passes the value; make it required.
- **SLOP-MOVE:** the default belongs where the data is made (`state/domains.clj`, a constructor, a migration). Name that place, with file:line.
- **KEEP-READER:** the one reader where a value enters from a file, device or UI text.
- **KEEP-CHAIN:** a real fallback chain (cue, then show, then app). Say whether the public fn's docstring names it; if not, that's a nit.
- **KEEP-NIL:** a nil that the data legitimately holds (an optional key with no single home), e.g. `(or (:name x) "Untitled")` on a display label. Be strict: most "optional" keys have a home in `domains.clj` or a constructor.
- **BUG:** two sites default the same value differently.

Sample enough of each kind to give honest counts. A table of every site is not needed if a category is uniform: give the count, three examples with file:line and the rule. List each BUG and each site that isn't a clear call.

**Checks you may run:** grep, kondo on your paths. No tests, no REPL, no app.

**Report** to `test-results/repo-deslop-review/<NN>-<area>.md` in the worktree, sections:
1. Counts per category: total, slop, keep (by kind), bug.
2. Bugs (copies that disagree, defaults that differ): file:line, both values, what the user would see.
3. Slop per category: the rule, examples with file:line, the fix (where a moved default goes).
4. Keep: what looks like slop but stays, and why.
5. Batching: how you'd split your area into commits of at most ~25 files, each focused-test-checkable, with the test namespaces that cover each batch.
6. SAFETY / ORACLE items.

**Reply** under 3,500 characters: counts, bugs, the batching, then `VERDICT: <n> slop sites, <n> bugs, <n> safety items` and the report path.
