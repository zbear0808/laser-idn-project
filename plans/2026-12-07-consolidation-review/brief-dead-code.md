# Dead and test-only code: shared brief

**Worktree:** `/Users/zubair/Documents/github/laser-idn-worktrees/consolidation-review`, branch `consolidation-review/review`, code at `998732ea` (repo-deslop/integration). Read the code here.

**The list:** `dead-vars.tsv` in this folder: 208 public vars under `src/` that no `src/` or `dev/` namespace uses, not even their own (`none`: 95, no use anywhere; `test-only`: 113, only tests use them; the last column counts test uses). It was made by `dead-vars.clj` (clj-kondo analysis of `src dev test`; re-run: `clj -Sdeps '{:deps {clj-kondo/clj-kondo {:mvn/version "2026.10.26"}}}' -M plans/2026-12-07-consolidation-review/dead-vars.clj@0a8f7d78`). Vars used only inside their own namespace are **not** in it.

**The owner's question:** for each var (or cluster of vars that belong together), is it
- **(A) an incomplete feature**: built partway, nothing wires it in yet. Name what's missing to finish it, and whether a plan, UX review or manual-check asks for it (`rg` in `plans/`, `docs/`);
- **(B) superseded**: replaced by something else. Name the replacement with file:line, and when (`git log -S'<name>' --oneline -- src`, `git log -L`);
- **(C) a test seam**: tests need it to reset, observe or build state the app keeps (an atom reset, a counter read). Say whether it belongs in `test/laser_show/test_support/` instead, or should stay public in src;
- **(D) a spec constant or a public API** for code outside this repo: IDN spec values (`docs/` holds the spec PDFs; AGENTS.md allows a spec constant with a section comment), the add-on API in `output/api.clj` (add-on jars, `test-resources/addons/`, `docs/OUTPUT_DRIVERS.md`);
- **(E) a false positive**: used through a macro (`defstate`, `defeffect` …), a keyword or registry lookup, a cljfx `:fx/type` fn value, `requiring-resolve`/`resolve`, a string, the REPL docs or a skill (`.agents/skills/`), `dev/user.clj`;
- **(F) a dead leftover**: nothing needs it.

**Recommend** one of: **delete** (with which tests go, and whether anything they pin is still pinned elsewhere), **finish** (what to build, effort S/M/L, and whether it's worth it or should be deleted instead; that call is the owner's, so state the trade-off), **keep public** (why), **make private**, **move to test-support**.

**Don't:** recommend deleting safety-stage code or tests (AGENTS.md § Safety Stage: `animation/safety.clj` and the rest) or oracle files: report them as kept, with the reason. A test-only fn in the safety stage stays unless the owner says otherwise.

## Report

`plans/2026-12-07-consolidation-review/10-dead-<area>.md`:
1. Summary: counts per class A–F, lines that delete (src / test), features worth finishing.
2. A table, one row per var or cluster: `file:line`, var(s), class, evidence (*Read*/*Ran*, the commit or plan that shows it), recommendation, src/test lines.
3. **Clusters to decide**: each incomplete or superseded feature as one paragraph the owner can answer: what it was for, what replaced it or what's missing, finish vs delete with the cost of each, your ★.
4. Order: what deletes first, what depends on another area or an open plan (`plans/2026-12-04-tech-debt/`, `00-overview.md` here).

## Rules (reviewer)

- Change no repo file but your report; scratch goes in `/tmp`. Git: read-only commands only.
- Read, grep and `git log` first. Run at most kondo on a path or one focused test namespace (`clj -M:mac-arm:test -n <ns>`). Never the full suites, UI suites, timing tests, sweeps or the app.
- Reply: a summary under 3,500 characters, the line `VERDICT: <A n, B n, C n, D n, E n, F n; ~X src / ~Y test lines delete>`, and the report path.
